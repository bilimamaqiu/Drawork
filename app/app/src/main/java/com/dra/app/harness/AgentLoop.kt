package com.dra.app.harness

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ProcessStep(
    val id: String,
    val title: String,
    val detail: String,
    val toolName: String = "",
    val done: Boolean = true,
    val ok: Boolean = true,
    val ts: Long = System.currentTimeMillis(),
    val turnId: String = "",
    val verificationStatus: String = "" // "", "verified", "failed"
)

data class SessionTodo(
    val id: String,
    val text: String,
    val status: String // "pending", "doing", "done"
)

data class SubagentRecord(
    val id: String,
    val role: String,
    val prompt: String,
    val status: String, // "running", "done", "error"
    val output: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val sessionId: String = "main",
    val name: String = "",
    val steps: List<ProcessStep> = emptyList(),
    val reasoning: String = "",
    val finishedAt: Long = 0L
) {
    val displayName: String get() = name.ifBlank { role }.ifBlank { id }
}

data class VideoProgressState(
    val url: String = "",
    val platform: String = "",
    val stageLabel: String = "",
    val pct: Int = 0,
    val stagesDone: List<String> = emptyList(),
    val state: String = "running", // "running" | "done" | "error"
    val startedAt: Long = System.currentTimeMillis(),
    val detail: String = ""
)

interface HarnessCallbacks {
    fun currentTier(): String
    fun isDesktopPaired(): Boolean
    fun forwardDesktopTool(toolName: String, args: Map<String, Any?>): ToolOutput
    fun requestApproval(req: PendingApproval): ApprovalOutcome
    fun askUserQuestion(question: String): String
    fun askUserQuestionRequest(req: UserQuestionRequest): UserQuestionResponse {
        val ans = askUserQuestion(req.summaryText)
        val cancelled = ans.equals("Cancelled", ignoreCase = true)
        val answersById = if (!cancelled && req.questions.isNotEmpty()) {
            mapOf(req.questions.first().id to listOf(ans))
        } else emptyMap()
        return UserQuestionResponse(cancelled = cancelled, answersById = answersById, plainSummary = ans)
    }
    fun onTodosUpdated(todos: List<SessionTodo>)
    fun onSubagentUpdated(records: List<SubagentRecord>)
    fun onProcessStep(step: ProcessStep)
    fun onStreamDelta(textChunk: String)
    fun onReasoningDelta(reasonChunk: String)
    fun onVideoFastLook(res: VideoAnalysisResult) {}
    fun onVideoProgress(progress: VideoProgressState?) {}
    fun onMissingPermission(kind: String) {}
    fun onWorkspaceFileWritten(path: String) {}
    fun isFreeRiskPromptEnabled(): Boolean = false
    fun ensurePreActionBackup(sessionId: String, reason: String) {}
}

data class HarnessTurnOptions(
    val systemPromptOverride: String? = null,
    val toolSchemaFilter: ((String) -> Boolean)? = null,
    val extraToolSchemas: List<Map<String, Any>> = emptyList(),
    val extraToolHandler: ((name: String, args: Map<String, Any?>) -> ToolOutput?)? = null,
    val allowedToolNamesOverride: Set<String>? = null,
    val disableMainLedgerAndTasks: Boolean = false,
    val disableOverlay: Boolean = false,
    val maxRoundsOverride: Int? = null
)

data class LlmEndpointConfig(
    val url: String,
    val fallbackUrl: String = "",
    val apiKeyOrBearer: String,
    val protocol: String,
    val modelId: String,
    val effort: String,
    val maxTokens: Int,
    val deviceId: String,
    val reasoningEffortMap: Map<String, String> = emptyMap()
)

/**
 * Full local Drawork ReAct agent harness: executes the 52-tool roster, enforces
 * `AccessTier`, tracks file changes, runs subagents & workflows, and streams live UI updates.
 */
class AgentHarness(
    val ws: WorkspaceManager,
    val fs: EngineFs,
    val net: EngineNet,
    val runtimes: EngineRuntimes,
    val memory: MemoryStore,
    val skills: SkillStore,
    val mcp: McpManager,
    val market: PluginMarket,
    val gateway: LlmGateway,
    val phoneControl: PhoneControlEngine? = null,
    val videoFrames: VideoFrameEngine? = null,
    val globalKernel: GlobalKernelConfig? = null,
    val scheduler: AutomationScheduler? = null,
    val appCtx: android.content.Context? = null,
    val tasks: KernelTaskStore? = null,
    val artifacts: WorkspaceArtifactEngine? = null,
    val skillSdk: SkillSdkEngine? = null,
    val budget: BudgetLedgerStore? = null,
    val phoneUse: PhoneUseEngine? = null
) {
    companion object {
        const val TURN_PAUSED_SENTINEL = "__DRA_TASK_PAUSED__"
    }

    private val abortedSessions = ConcurrentHashMap<String, Boolean>()
    private val abortedSubagents = ConcurrentHashMap<String, Boolean>()
    private val pauseRequestedSessions = ConcurrentHashMap<String, Boolean>()
    private val activeSessionTaskIds = ConcurrentHashMap<String, String>()
    private val activeSessionSubagentTokens = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val steeringQueues = ConcurrentHashMap<String, java.util.concurrent.ConcurrentLinkedQueue<String>>()
    private val subagents = ConcurrentHashMap<String, SubagentRecord>()
    private val subSeq = AtomicInteger(1)
    private val sessionAllowedTools = ConcurrentHashMap<String, MutableSet<String>>()
    private val sessionUntrustedSources = ConcurrentHashMap<String, String>()
    private val sessionApprovalLocks = ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>()

    private fun <T> withSessionApprovalLock(sessionId: String, onAborted: () -> T, block: () -> T): T {
        val lock = sessionApprovalLocks.computeIfAbsent(sessionId) { java.util.concurrent.locks.ReentrantLock() }
        return try {
            lock.lockInterruptibly()
            try {
                if (isAborted(sessionId)) onAborted() else block()
            } finally {
                lock.unlock()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            onAborted()
        }
    }

    fun requestPause(sessionId: String) {
        if (sessionId.isNotBlank()) pauseRequestedSessions[sessionId] = true
    }

    fun isPauseRequested(sessionId: String): Boolean = pauseRequestedSessions[sessionId] == true

    fun clearPause(sessionId: String) {
        pauseRequestedSessions.remove(sessionId)
    }

    fun steerSession(sessionId: String, instruction: String): Boolean {
        val clean = instruction.trim()
        if (sessionId.isBlank() || clean.isBlank()) return false
        steeringQueues.computeIfAbsent(sessionId) { java.util.concurrent.ConcurrentLinkedQueue() }.add(clean)
        return true
    }

    fun drainSteering(sessionId: String): List<String> {
        val q = steeringQueues[sessionId] ?: return emptyList()
        val out = ArrayList<String>()
        while (true) {
            val item = q.poll() ?: break
            if (item.isNotBlank()) out.add(item)
        }
        return out
    }

    fun clearSteering(sessionId: String) {
        steeringQueues.remove(sessionId)
    }

    fun isAborted(sessionId: String = "main"): Boolean = abortedSessions[sessionId] == true

    fun isSubagentAborted(subId: String): Boolean = abortedSubagents[subId] == true

    fun abortSubagent(subId: String) {
        if (subId.isBlank()) return
        abortedSubagents[subId] = true
        gateway.cancelSession("sub::$subId")
        PhoneHttp.cancelTag("sub::$subId")
        subagents.computeIfPresent(subId) { _, cur ->
            if (cur.status == "running") {
                cur.copy(
                    status = "error",
                    output = cur.output.ifBlank { if (com.dra.app.ui.S.isZh()) "已手动停止该子智能体" else "Subagent stopped by user" },
                    finishedAt = System.currentTimeMillis()
                )
            } else cur
        }
    }

    fun abort(sessionId: String? = null) {
        if (sessionId.isNullOrBlank()) {
            for (k in abortedSessions.keys) abortedSessions[k] = true
            abortedSessions["main"] = true
            for ((subId, rec) in subagents) {
                if (rec.status == "running") abortSubagent(subId)
            }
            gateway.cancelActive()
            PhoneHttp.cancelAll()
        } else {
            abortedSessions[sessionId] = true
            for ((subId, rec) in subagents) {
                if (rec.sessionId == sessionId && rec.status == "running") {
                    abortSubagent(subId)
                }
            }
            gateway.cancelSession(sessionId)
            gateway.cancelPrefix("${sessionId}::")
            PhoneHttp.cancelTag(sessionId)
            PhoneHttp.cancelTagPrefix("${sessionId}::")
        }
    }

    fun resetAbort(sessionId: String = "main") {
        abortedSessions[sessionId] = false
    }

    fun allSubagents(): List<SubagentRecord> = subagents.values.sortedByDescending { it.createdAt }

    fun getSubagent(id: String): SubagentRecord? = subagents[id]

    fun restoreSubagents(records: List<SubagentRecord>) {
        var maxNum = subSeq.get()
        for (r in records) {
            if (r.id.isBlank()) continue
            val normalized = if (r.status == "running") {
                r.copy(status = "stopped", finishedAt = r.finishedAt.takeIf { it > 0L } ?: System.currentTimeMillis())
            } else r
            subagents[normalized.id] = normalized
            val tailNum = Regex("\\d+$").find(normalized.id)?.value?.toIntOrNull()
            if (tailNum != null && tailNum >= maxNum) maxNum = tailNum + 1
        }
        subSeq.set(maxNum)
    }

    fun runTurn(
        endpoint: LlmEndpointConfig,
        history: List<Map<String, Any?>>,
        lang: String,
        cb: HarnessCallbacks,
        sessionId: String = "main",
        workspaceId: String = "",
        goalMode: Boolean = false,
        turnId: String = "",
        sessionFactLedger: String = "",
        contextCharBudget: Int = 36_000,
        taskId: String = "",
        resumeFromTask: KernelTask? = null,
        turnOptions: HarnessTurnOptions? = null
    ): LlmTurnResponse {
        val targetWs = workspaceId.ifBlank { ws.activeWorkspaceId() }
        val resolvedTurnId = turnId.ifBlank { resumeFromTask?.turnId?.ifBlank { null } ?: "turn_${System.currentTimeMillis()}" }
        return ws.withScope(targetWs, sessionId) {
            runTurnScoped(
                endpoint, history, lang, cb, sessionId, targetWs, goalMode,
                resolvedTurnId, sessionFactLedger, contextCharBudget, taskId, resumeFromTask, turnOptions
            )
        }
    }

    private fun runTurnScoped(
        endpoint: LlmEndpointConfig,
        history: List<Map<String, Any?>>,
        lang: String,
        cb: HarnessCallbacks,
        sessionId: String,
        targetWs: String,
        goalMode: Boolean = false,
        turnId: String = "",
        sessionFactLedger: String = "",
        contextCharBudget: Int = 36_000,
        taskId: String = "",
        resumeFromTask: KernelTask? = null,
        turnOptions: HarnessTurnOptions? = null
    ): LlmTurnResponse {
        resetAbort(sessionId)
        clearPause(sessionId)
        val effectiveTaskId = if (turnOptions?.disableMainLedgerAndTasks == true) "" else taskId.ifBlank { resumeFromTask?.id.orEmpty() }
        if (effectiveTaskId.isNotBlank()) {
            activeSessionTaskIds[sessionId] = effectiveTaskId
            tasks?.transition(effectiveTaskId, KernelTaskState.RUNNING)
        }
        val mcpTools = mcp.activeTools()
        val sdkSchemas = skillSdk?.activeToolSchemas().orEmpty()
        val baseSchemas = ToolsCatalog.toOpenAiSchemas(cb.isDesktopPaired(), mcpTools) + sdkSchemas
        val filteredSchemas = if (turnOptions?.toolSchemaFilter != null) {
            baseSchemas.filter { s ->
                val fn = s["function"] as? Map<*, *>
                val tName = fn?.get("name")?.toString().orEmpty()
                turnOptions.toolSchemaFilter.invoke(tName)
            }
        } else baseSchemas
        val schemas = filteredSchemas + turnOptions?.extraToolSchemas.orEmpty()
        val compactedHistory = ContextCompactor.compactHistoryMessages(history, maxCharsBudget = contextCharBudget)

        val lastUserText = ModelCap.extractPlainTextContent(compactedHistory.lastOrNull { it["role"] == "user" }?.get("content"))
        val detectedVideos = HarnessCore.extractVideoUrls(lastUserText)
        val detectedLocalVideos = extractLocalVideoPaths(lastUserText)
        val hasVisionImages = ModelCap.hasImageContent(compactedHistory)

        val pinnedList = memory.visibleFor(targetWs, sessionId).filter { it.pinned }.take(5)
        val pinnedIds = pinnedList.map { it.id }.toHashSet()
        val memHints = pinnedList.joinToString("\n") { "- ${it.title}: ${it.content.take(180)}" }
        val autoProfileHints = MemoryAutoDistiller.buildCrossSessionProfileBlock(
            memory = memory,
            workspaceId = targetWs,
            sessionId = sessionId
        )
        val autoRecalled = if (lastUserText.isNotBlank()) {
            memory.searchBm25(lastUserText, 4, workspaceId = targetWs, sessionId = sessionId)
                .filter { (m, _) -> m.id !in pinnedIds }
                .joinToString("\n") { (m, sc) ->
                    "- [relevance=${"%.2f".format(java.util.Locale.US, sc)}] ${m.title}: ${m.content.take(200)}"
                }
        } else ""
        val kernelBlock = globalKernel?.buildKernelPromptBlock(lang, isSubagent = false)
            ?: GlobalKernelConfig.buildKernelPromptFromSettings(GlobalKernelSettings(), lang, isSubagent = false)
        val sysPrompt = turnOptions?.systemPromptOverride ?: buildString {
            append(kernelBlock).append('\n')
            if (autoProfileHints.isNotBlank()) {
                append("[CROSS-SESSION USER & PROJECT MEMORY]\n").append(autoProfileHints).append("\n\n")
            }
            append("You are Drawork running natively on Android as a high-efficiency local AI execution engine.\n")
            val curWs = ws.activeInfo()
            append("Active storage directory: ").append(curWs.name).append(" (id=").append(curWs.id)
                .append(", type=").append(if (curWs.isSaf) "SAF/phone folder" else "app directory")
                .append(", prefix=").append(curWs.pathPrefix)
                .append("). Always use relative paths inside this active directory.\n")
            append("Access tier: ").append(cb.currentTier()).append("\n")
            val langLabel = if (lang == "en") "English" else "Simplified Chinese (简体中文)"
            append("Locale preference: ").append(langLabel).append(". Always respond in ").append(langLabel).append(", including reasoning and summaries.\n")
            append("Runtimes: CPython 3.13=").append(runtimes.pythonAvailableShallow())
                .append(", Node.js=").append(runtimes.nodeAvailableShallow())
                .append(", JGit=true (both `git_*` tools and `shell_exec` `git ...` use embedded JGit), Java=").append(EngineRuntimes.javaShortVersion())
                .append(" (ART JVM; no standalone javac CLI), PairedDesktop=").append(cb.isDesktopPaired())
                .append(", PhoneAccessibility=").append(DraAccessibilityService.isRunning()).append("\n")
            append("Truthfulness rule: Never fabricate tool results, file contents, URLs, video transcripts, or execution outputs. Call the appropriate tool.\n")
            append("API & MCP FIRST RULE: For launching apps, searching in third-party apps (Douyin/Bilibili/Xiaohongshu/Taobao/JD/Amap/Zhihu/etc.), alarms, calendar events, sharing, system settings, or reading device status, ALWAYS prefer native protocol/API MCP tools (`mcp__offline_android_api__app_deeplink`, `mcp__offline_android_api__system_api`, `mcp__offline_android_api__device_status`, `browser_control`, `web_fetch`) FIRST! When opening a webpage for interactive browsing/automation, call `browser_control(action='open', url='...')` so the visible floating mini-browser opens on screen (if the user later minimizes it, DOM automation automatically keeps running in background).\n")
            append("Phone UI fallback rule: Only use `computer_control` when no API/DeepLink exists. Always call `computer_control(action='screen')` or `desktop_ground` first, and click/type by node `#index` or exact text/viewId (resize-safe semantic Accessibility ACTION_CLICK). Never guess x,y image coordinates or retry failed coordinate taps when a small window is shrunk/minimized.\n")
            if (phoneUse?.config?.isEnabled() == true) {
                append("PHONE-USE v2 ACTIVE (${phoneUse.effectiveRuntimeTier().labelEn}): For multi-step app UI workflows, prefer `phone_use(op='observe')` -> output structured `PhoneActionBatch` JSON (max 5 actions bound strictly to `observation_id`, zero free-text clicks) -> `phone_use(op='batch', batch_json=...)`. Use `zoom` for small visual targets and `handoff` on payment/send/delete/CAPTCHA/FLAG_SECURE.\n")
            }
            append("VIDEO FRAME TOOL AVAILABLE: You HAVE a built-in native Android frame extractor `video_extract_frames` (powered by MediaMetadataRetriever, no external ffmpeg needed). Never claim there is no frame extraction tool!\n")
            if (hasVisionImages) {
                append("VISION INPUT: One or more images are directly attached in the user message payload. Inspect the images directly with your multimodal vision and do NOT say you cannot view images.\n")
            }
            if (detectedLocalVideos.isNotEmpty()) {
                append("IMPORTANT LOCAL VIDEO RULE: The user attached local video file(s): ").append(detectedLocalVideos.joinToString(", "))
                append(". Immediately call `video_extract_frames(path=...)` to extract keyframes and storyboard visual context, then analyze the actual frames.\n")
            }
            if (detectedVideos.isNotEmpty()) {
                append("IMPORTANT VIDEO RULE: The user just sent video URL(s): ").append(detectedVideos.joinToString(", "))
                append(". Immediately call `video_analyze` on each URL in parallel (default depth='deep' unless user asked quick/ultra). Do NOT tell the user to open another screen and do NOT use generic web_fetch to guess video contents. Only quote spoken transcript lines if `Transcript available: YES`; describe visual scenes accurately if storyboard keyframes are attached.\n")
            }
            if (goalMode) {
                append("GOAL MODE ACTIVE: Work persistently until the user's goal is completely achieved and verified. Break tasks down with `todo_write`, execute and verify every deliverable, and do not stop early with incomplete work unless genuinely blocked.\n")
            }
            if (sessionFactLedger.isNotBlank()) {
                append("\n[SESSION WORKING MEMORY — DO NOT FORGET PRIOR FACTS/FILES]\n")
                append(sessionFactLedger).append('\n')
            }
            if (memHints.isNotBlank()) append("\nPinned Memories:\n").append(memHints).append('\n')
            if (autoRecalled.isNotBlank()) append("\nAuto-Recalled Session Context Memories:\n").append(autoRecalled).append('\n')
            append(skills.activePromptSection())
            append(skillSdk?.activePromptSection(lang).orEmpty())
        }

        val convo = ArrayList<Map<String, Any?>>()
        convo.add(mapOf("role" to "system", "content" to sysPrompt))
        val resumedMsgs = resumeFromTask?.let { KernelTaskStore.decodeConvoSnapshot(it) }.orEmpty()
        if (resumedMsgs.isNotEmpty()) {
            convo.addAll(resumedMsgs)
            val resumeHint = if (lang == "en") {
                "[Kernel Task Resume] Resuming paused/interrupted task from step ${resumeFromTask?.currentRound ?: 0}. Continue directly from the previous state without repeating already completed steps."
            } else {
                "[内核恢复续跑] 从第 ${resumeFromTask?.currentRound ?: 0} 步检查点恢复任务，请直接衔接已有进度继续执行，无需重复已完成的步骤。"
            }
            if (resumedMsgs.lastOrNull()?.get("role") == "assistant") {
                convo.add(mapOf("role" to "user", "content" to resumeHint))
            }
        } else {
            convo.addAll(compactedHistory)
        }

        var round = resumeFromTask?.currentRound ?: 0
        val finalContent = StringBuilder(resumeFromTask?.partialContent.orEmpty())
        val finalReasoning = StringBuilder(resumeFromTask?.partialReasoning.orEmpty())
        var stepSeq = resumeFromTask?.steps?.size ?: 0
        var consecutiveFailedRounds = 0
        var repeatedSameErrorRounds = 0
        var lastFailedRoundSig = ""
        var lastFailureDetail = ""
        var roundTransientRetries = 0
        var emptyRecoveryCount = 0
        var executedAnyTool = false
        val toolFailCounts = HashMap<String, Int>()
        var sumPromptTok = 0
        var latestContextPromptTok = 0
        var sumCompTok = 0
        var sumCacheTok = 0
        var sumTotalTok = 0
        var anyUsageReported = false
        var firstTtft = 0L
        var sumGenMs = 0L
        val turnT0 = System.currentTimeMillis()
        activeSessionSubagentTokens[sessionId] = java.util.concurrent.atomic.AtomicInteger(0)
        val maxRounds = turnOptions?.maxRoundsOverride ?: if (goalMode) 48 else 24

        fun sleepInterruptibly(totalMs: Long): Boolean {
            var left = totalMs
            while (left > 0L) {
                if (isAborted(sessionId)) return false
                val chunk = minOf(left, 250L)
                runCatching { Thread.sleep(chunk) }
                left -= chunk
            }
            return !isAborted(sessionId)
        }

        fun totalUsage(): LlmUsage {
            val subTok = activeSessionSubagentTokens[sessionId]?.get() ?: 0
            return LlmUsage(
                promptTokens = sumPromptTok,
                completionTokens = sumCompTok,
                cachedTokens = sumCacheTok,
                totalTokens = maxOf(sumTotalTok, sumPromptTok + sumCompTok) + subTok,
                ttftMs = firstTtft,
                elapsedMs = (System.currentTimeMillis() - turnT0).coerceAtLeast(1L),
                genMs = sumGenMs.coerceAtLeast(if (sumCompTok > 0) 1L else 0L),
                contextPromptTokens = latestContextPromptTok.takeIf { it > 0 } ?: sumPromptTok,
                usageReported = anyUsageReported,
                subagentTokens = subTok
            )
        }

        fun checkpointTask(
            stateOverride: KernelTaskState? = null,
            addedSteps: List<KernelStepSnapshot> = emptyList(),
            err: String? = null
        ) {
            if (effectiveTaskId.isBlank()) return
            tasks?.checkpointTurnState(
                taskId = effectiveTaskId,
                round = round,
                convoMessages = convo,
                partialContent = finalContent.toString(),
                partialReasoning = finalReasoning.toString(),
                addedSteps = addedSteps,
                stateOverride = stateOverride,
                error = err,
                spentUsd = budget?.taskSpentUsd(effectiveTaskId)
            )
        }

        fun returnTaskTurn(
            contentStr: String,
            reasonStr: String,
            errorStr: String,
            finalState: KernelTaskState
        ): LlmTurnResponse {
            checkpointTask(stateOverride = finalState, err = errorStr.takeIf { it.isNotBlank() && finalState != KernelTaskState.COMPLETED })
            activeSessionTaskIds.remove(sessionId)
            return LlmTurnResponse(contentStr, reasonStr, emptyList(), errorStr, totalUsage())
        }

        while (!isAborted(sessionId) && round < maxRounds) {
            if (isPauseRequested(sessionId)) {
                cb.onProcessStep(
                    ProcessStep(
                        id = "pause_${System.currentTimeMillis()}",
                        title = if (lang == "en") "Task paused at step $round" else "任务已在第 $round 步挂起暂停",
                        detail = if (lang == "en") "Checkpoint saved; ready to resume." else "上下文与工具状态已落盘，可随时无损恢复。",
                        toolName = "kernel_pause",
                        done = true,
                        ok = true,
                        turnId = turnId
                    )
                )
                return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), TURN_PAUSED_SENTINEL, KernelTaskState.PAUSED)
            }
            val bCheck = budget?.checkBeforeRound(
                taskId = effectiveTaskId,
                modelId = endpoint.modelId,
                estContextTokens = latestContextPromptTok,
                roundNumber = round + 1
            )
            if (bCheck != null && bCheck.exceeded) {
                cb.onProcessStep(
                    ProcessStep(
                        id = "budget_pause_${System.currentTimeMillis()}",
                        title = if (lang == "en") "Paused: budget limit reached" else "已暂停：触发预算上限保护",
                        detail = if (lang == "en") bCheck.messageEn else bCheck.messageZh,
                        toolName = "budget_guard",
                        done = true,
                        ok = false,
                        turnId = turnId
                    )
                )
                return returnTaskTurn(
                    finalContent.toString(),
                    finalReasoning.toString(),
                    "${BudgetLedgerStore.BUDGET_EXCEEDED_PREFIX}${bCheck.reason}",
                    KernelTaskState.PAUSED
                )
            }
            round++
            checkpointTask(stateOverride = KernelTaskState.RUNNING)
            if (round > 2) {
                ContextCompactor.pruneStaleToolMessagesInPlace(convo, keepLastToolMessages = 4, staleMaxChars = 750)
            }
            if (turnOptions?.disableMainLedgerAndTasks != true) {
                TurnsLedger.recordTurn(sessionId, endpoint.modelId, cb.currentTier(), round, ToolsCatalog.ALL.map { it.name })
            }

            val resp = gateway.streamChat(
                endpointUrl = endpoint.url,
                fallbackUrl = endpoint.fallbackUrl,
                bearerOrKey = endpoint.apiKeyOrBearer,
                protocol = endpoint.protocol,
                modelId = endpoint.modelId,
                messages = convo,
                tools = schemas,
                effort = endpoint.effort,
                maxTokens = endpoint.maxTokens,
                deviceId = endpoint.deviceId,
                onTextDelta = { chunk ->
                    finalContent.append(chunk)
                    cb.onStreamDelta(chunk)
                },
                onReasoningDelta = { rc ->
                    finalReasoning.append(rc)
                    cb.onReasoningDelta(rc)
                },
                reasoningEffortMap = endpoint.reasoningEffortMap,
                cancelKey = sessionId
            )
            if (resp.usage.promptTokens > 0) sumPromptTok += resp.usage.promptTokens
            if (resp.usage.contextPromptTokens > 0) latestContextPromptTok = resp.usage.contextPromptTokens
            sumCompTok += resp.usage.completionTokens
            if (resp.usage.cachedTokens > 0) sumCacheTok += resp.usage.cachedTokens
            val roundTotal = maxOf(resp.usage.totalTokens, resp.usage.promptTokens + resp.usage.completionTokens)
            if (roundTotal > 0) sumTotalTok += roundTotal
            if (resp.usage.usageReported) anyUsageReported = true
            budget?.recordRoundSpend(effectiveTaskId, targetWs, endpoint.modelId, resp.usage)
            if (firstTtft == 0L && resp.usage.ttftMs > 0L) firstTtft = resp.usage.ttftMs
            if (resp.usage.genMs > 0L) {
                sumGenMs += resp.usage.genMs
            } else if (resp.usage.completionTokens > 0 && resp.usage.elapsedMs > 0L) {
                sumGenMs += (resp.usage.elapsedMs - resp.usage.ttftMs).coerceAtLeast(1L)
            }

            if (isAborted(sessionId)) {
                return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), "Stopped by user", KernelTaskState.CANCELLED)
            }

            if (resp.error.isNotBlank() && resp.toolCalls.isEmpty() && resp.content.isBlank()) {
                val canRetryRound = LlmGateway.isTransientStreamError(resp.error) && roundTransientRetries < 2 && !isAborted(sessionId)
                if (canRetryRound) {
                    roundTransientRetries++
                    checkpointTask(stateOverride = KernelTaskState.RETRYING, err = resp.error)
                    val retryStepId = "retry_${System.currentTimeMillis()}_$roundTransientRetries"
                    cb.onProcessStep(
                        ProcessStep(
                            id = retryStepId,
                            title = if (lang == "en") "Network hiccup, auto-retrying ($roundTransientRetries/2)…" else "网络波动，自动重连续跑 ($roundTransientRetries/2)…",
                            detail = resp.error.take(120),
                            toolName = "stream_retry",
                            done = false,
                            ok = true,
                            turnId = turnId
                        )
                    )
                    val okWait = sleepInterruptibly(2_000L * roundTransientRetries)
                    cb.onProcessStep(
                        ProcessStep(
                            id = retryStepId,
                            title = if (lang == "en") "Retrying request ($roundTransientRetries/2)" else "已发起第 $roundTransientRetries 次自动续跑",
                            detail = resp.error.take(120),
                            toolName = "stream_retry",
                            done = true,
                            ok = okWait,
                            turnId = turnId
                        )
                    )
                    if (!okWait) {
                        return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), "Stopped by user", KernelTaskState.CANCELLED)
                    }
                    round = (round - 1).coerceAtLeast(0)
                    continue
                }
                return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), resp.error, KernelTaskState.FAILED)
            }
            roundTransientRetries = 0

            if (resp.toolCalls.isEmpty()) {
                val lateSteers = drainSteering(sessionId)
                if (lateSteers.isNotEmpty() && round < maxRounds && !isAborted(sessionId)) {
                    val steerCombined = lateSteers.joinToString("\n")
                    cb.onProcessStep(
                        ProcessStep(
                            id = "steer_${System.currentTimeMillis()}",
                            title = if (lang == "en") "Mid-turn steering received" else "收到中途插话",
                            detail = steerCombined.take(120),
                            toolName = "mid_turn_steer",
                            done = true,
                            ok = true,
                            turnId = turnId
                        )
                    )
                    if (resp.content.isNotBlank()) {
                        convo.add(mapOf("role" to "assistant", "content" to resp.content))
                        finalContent.append("\n\n---\n\n")
                        cb.onStreamDelta("\n\n---\n\n")
                    }
                    convo.add(
                        mapOf(
                            "role" to "user",
                            "content" to "[用户中途插话补充指令 — 请立即按此最新要求继续并调整输出]:\n$steerCombined"
                        )
                    )
                    continue
                }
                // Prevent silent "(Done)" when upstream finishes with empty text / reasoning-only / truncated turn
                if (resp.content.isBlank() && resp.error.isBlank() && !isAborted(sessionId) && emptyRecoveryCount < 2) {
                    emptyRecoveryCount++
                    val nudge = when {
                        executedAnyTool -> if (lang == "en") {
                            "[System] You executed tools but returned an empty message. Continue any remaining steps or provide the full final answer clearly."
                        } else {
                            "[系统续跑提示] 你刚才执行了工具但未输出最终正文回复。若任务尚未完成请继续调用工具，若已完成请直接输出完整清晰的结果总结。"
                        }
                        resp.reasoning.isNotBlank() -> if (lang == "en") {
                            "[System] You only returned reasoning without a visible answer. Please output the final answer now."
                        } else {
                            "[系统续跑提示] 你刚才仅输出了思考过程而未输出正文回复。请直接把最终答复写出来。"
                        }
                        else -> if (lang == "en") {
                            "[System] Received an empty reply. Please continue and provide a complete response."
                        } else {
                            "[系统续跑提示] 刚才上游返回了空回复，请继续完成用户请求并输出完整正文。"
                        }
                    }
                    cb.onProcessStep(
                        ProcessStep(
                            id = "recover_empty_${System.currentTimeMillis()}_$emptyRecoveryCount",
                            title = if (lang == "en") "Empty reply recovered ($emptyRecoveryCount/2)" else "检测到空回复，自动续写 ($emptyRecoveryCount/2)",
                            detail = if (executedAnyTool) "已基于前置工具结果提示模型补全正文" else "自动重试补全最终答复",
                            toolName = "empty_recovery",
                            done = true,
                            ok = true,
                            turnId = turnId
                        )
                    )
                    convo.add(mapOf("role" to "user", "content" to nudge))
                    continue
                }
                return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), resp.error, if (resp.error.isBlank()) KernelTaskState.COMPLETED else KernelTaskState.FAILED)
            }
            executedAnyTool = true

            // Append assistant tool_calls turn
            val assistantMsg = LinkedHashMap<String, Any?>()
            assistantMsg["role"] = "assistant"
            assistantMsg["content"] = resp.content.ifEmpty { null }
            assistantMsg["tool_calls"] = resp.toolCalls.map { tc ->
                mapOf(
                    "id" to tc.id,
                    "type" to "function",
                    "function" to mapOf("name" to tc.name, "arguments" to tc.argumentsJson)
                )
            }
            convo.add(assistantMsg)

            val runInParallel = resp.toolCalls.size > 1 && resp.toolCalls.none { it.name == "ask_user" }
            val outputs: List<Pair<ToolCallPart, ToolOutput>> = if (runInParallel) {
                val pool = Executors.newFixedThreadPool(minOf(4, resp.toolCalls.size))
                try {
                    val futures = resp.toolCalls.map { tc ->
                        tc to pool.submit(Callable {
                            ws.withScope(targetWs, sessionId) {
                                if (isAborted(sessionId)) {
                                    tc to ToolOutput(false, "cancelled", "Stopped by user")
                                } else {
                                    val argsMap = JsonCodec.parseMap(tc.argumentsJson)
                                    tc to dispatchTool(
                        rawName = tc.name,
                        args = argsMap,
                        endpoint = endpoint,
                        lang = lang,
                        cb = cb,
                        sessionId = sessionId,
                        turnId = turnId,
                        allowedToolNamesOverride = turnOptions?.allowedToolNamesOverride,
                        extraToolHandler = turnOptions?.extraToolHandler,
                        disableOverlay = turnOptions?.disableOverlay == true
                    )
                                }
                            }
                        })
                    }
                    futures.map { (tc, fut) ->
                        runCatching { fut.get() }.getOrElse { e ->
                            tc to ToolOutput(false, "${tc.name} failed", "Tool error: ${e.message ?: e.javaClass.simpleName}")
                        }
                    }
                } finally {
                    if (isAborted(sessionId)) pool.shutdownNow() else pool.shutdown()
                }
            } else {
                resp.toolCalls.mapNotNull { tc ->
                    if (isAborted(sessionId)) return@mapNotNull null
                    val argsMap = JsonCodec.parseMap(tc.argumentsJson)
                    tc to dispatchTool(
                        rawName = tc.name,
                        args = argsMap,
                        endpoint = endpoint,
                        lang = lang,
                        cb = cb,
                        sessionId = sessionId,
                        turnId = turnId,
                        allowedToolNamesOverride = turnOptions?.allowedToolNamesOverride,
                        extraToolHandler = turnOptions?.extraToolHandler,
                        disableOverlay = turnOptions?.disableOverlay == true
                    )
                }
            }

            val pendingVisionImages = ArrayList<String>()
            val roundSnapshots = ArrayList<KernelStepSnapshot>()
            var roundSucceededCount = 0
            var roundFailedCount = 0
            val roundFailureSigs = ArrayList<String>()
            val roundFailureHints = ArrayList<String>()
            for ((tc, out) in outputs) {
                stepSeq++
                roundSnapshots.add(
                    KernelStepSnapshot(
                        stepIndex = stepSeq,
                        round = round,
                        toolName = tc.name,
                        ok = out.ok,
                        summary = out.step.take(120),
                        verificationStatus = out.meta["verification_status"]?.toString().orEmpty()
                    )
                )
                val toolBody = if (out.ok) {
                    roundSucceededCount++
                    toolFailCounts[tc.name] = 0
                    val imgs = (out.meta["vision_images"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf { p -> p.isNotBlank() } }.orEmpty()
                    pendingVisionImages.addAll(imgs)
                    out.body
                } else {
                    roundFailedCount++
                    val normStep = out.step.trim().lowercase().replace(Regex("\\d+"), "#").take(64)
                    roundFailureSigs.add("${tc.name}:$normStep")
                    val conciseErr = out.step.ifBlank { out.body }.replace('\n', ' ').trim().take(90)
                    roundFailureHints.add("${tc.name}: $conciseErr")
                    val failCount = (toolFailCounts[tc.name] ?: 0) + 1
                    toolFailCounts[tc.name] = failCount
                    val reflection = when {
                        tc.name in setOf("computer_control", "desktop_ground") ->
                            "\n[HARNESS REFLECTION #$failCount] UI node action failed. Switch to deterministic APIs/DeepLinks (`mcp__offline_android_api__app_deeplink`, `mcp__offline_android_api__system_api`, or `browser_control` with headless=true) instead of retrying screen clicks."
                        failCount >= 2 ->
                            "\n[HARNESS REFLECTION #$failCount] Repeated failures on '${tc.name}'. Pause and pick an alternative tool/approach or call `ask_user` rather than repeating identical parameters."
                        else -> ""
                    }
                    out.body + reflection
                }
                convo.add(mapOf(
                    "role" to "tool",
                    "tool_call_id" to tc.id,
                    "content" to toolBody
                ))
            }
            if (roundSucceededCount > 0) {
                consecutiveFailedRounds = 0
                repeatedSameErrorRounds = 0
                lastFailedRoundSig = ""
            } else if (roundFailedCount > 0) {
                consecutiveFailedRounds++
                val roundSig = roundFailureSigs.distinct().sorted().joinToString("|")
                if (roundSig.isNotBlank() && roundSig == lastFailedRoundSig) {
                    repeatedSameErrorRounds++
                } else {
                    lastFailedRoundSig = roundSig
                    repeatedSameErrorRounds = 1
                }
                lastFailureDetail = roundFailureHints.distinct().take(2).joinToString(if (lang == "en") "; " else "；")
            }

            // Inject extracted video storyboard frames into multimodal context so the model sees real video frames
            if (pendingVisionImages.isNotEmpty() && videoFrames != null) {
                val imgParts = ArrayList<Map<String, Any?>>()
                imgParts.add(mapOf(
                    "type" to "text",
                    "text" to "[视频原生抽帧视觉上下文] 以下是刚抽取的视频分镜宫格图（每格左上角标注真实时间戳）。请直接结合这些真实画面分析视频内容、镜头切换、画面文字与节奏："
                ))
                var attachedCount = 0
                for (imgPath in pendingVisionImages.distinct().take(2)) {
                    val dataUrl = videoFrames.encodeImageToDataUrl(imgPath) ?: continue
                    imgParts.add(mapOf(
                        "type" to "image_url",
                        "image_url" to mapOf("url" to dataUrl)
                    ))
                    attachedCount++
                }
                if (attachedCount > 0) {
                    convo.add(mapOf("role" to "user", "content" to imgParts))
                }
            }

            // Mid-turn steering: immediately inject any user interjection before next LLM round
            val midSteers = drainSteering(sessionId)
            if (midSteers.isNotEmpty() && !isAborted(sessionId)) {
                val steerCombined = midSteers.joinToString("\n")
                cb.onProcessStep(
                    ProcessStep(
                        id = "steer_${System.currentTimeMillis()}",
                        title = if (lang == "en") "Mid-turn steering received" else "收到中途插话",
                        detail = steerCombined.take(120),
                        toolName = "mid_turn_steer",
                        done = true,
                        ok = true,
                        turnId = turnId
                    )
                )
                convo.add(
                    mapOf(
                        "role" to "user",
                        "content" to "[用户中途插话补充指令 — 请立即按此最新要求调整后续步骤]:\n$steerCombined"
                    )
                )
            }

            val breakerTripped = consecutiveFailedRounds >= 5 || repeatedSameErrorRounds >= 3
            if (breakerTripped) {
                val detailSummary = lastFailureDetail.ifBlank { if (lang == "en") "repeated tool errors" else "工具连续返回错误" }
                cb.onProcessStep(
                    ProcessStep(
                        id = "breaker_${System.currentTimeMillis()}",
                        title = if (lang == "en") {
                            "Tool retry guard ($consecutiveFailedRounds failed rounds)"
                        } else {
                            "连续工具失败保护（已连续 $consecutiveFailedRounds 轮未成功）"
                        },
                        detail = detailSummary.take(160),
                        toolName = "circuit_breaker",
                        done = true,
                        ok = false,
                        turnId = turnId
                    )
                )
                checkpointTask(stateOverride = KernelTaskState.RUNNING, addedSteps = roundSnapshots)
                convo.add(
                    mapOf(
                        "role" to "user",
                        "content" to if (lang == "en") {
                            "[System] Tool calls failed for $consecutiveFailedRounds consecutive rounds (latest: $detailSummary). Stop calling tools now and write a clear final reply summarizing what succeeded, the exact reason the tool failed, and concrete next steps for the user."
                        } else {
                            "[系统提示] 连续 $consecutiveFailedRounds 轮工具执行均失败（最近失败：$detailSummary）。已暂停继续调用工具，请不要再调用任何工具，直接向用户清晰说明已完成的进展、具体失败原因及建议的下一步操作。"
                        }
                    )
                )
                val breakerWrap = gateway.streamChat(
                    endpointUrl = endpoint.url,
                    fallbackUrl = endpoint.fallbackUrl,
                    bearerOrKey = endpoint.apiKeyOrBearer,
                    protocol = endpoint.protocol,
                    modelId = endpoint.modelId,
                    messages = convo,
                    tools = emptyList(),
                    effort = endpoint.effort,
                    maxTokens = endpoint.maxTokens,
                    deviceId = endpoint.deviceId,
                    onTextDelta = { chunk ->
                        finalContent.append(chunk)
                        cb.onStreamDelta(chunk)
                    },
                    onReasoningDelta = { rc ->
                        finalReasoning.append(rc)
                        cb.onReasoningDelta(rc)
                    },
                    reasoningEffortMap = endpoint.reasoningEffortMap,
                    cancelKey = sessionId
                )
                if (breakerWrap.usage.promptTokens > 0) sumPromptTok += breakerWrap.usage.promptTokens
                if (breakerWrap.usage.contextPromptTokens > 0) latestContextPromptTok = breakerWrap.usage.contextPromptTokens
                sumCompTok += breakerWrap.usage.completionTokens
                if (breakerWrap.usage.cachedTokens > 0) sumCacheTok += breakerWrap.usage.cachedTokens
                val bwTotal = maxOf(breakerWrap.usage.totalTokens, breakerWrap.usage.promptTokens + breakerWrap.usage.completionTokens)
                if (bwTotal > 0) sumTotalTok += bwTotal
                if (breakerWrap.usage.usageReported) anyUsageReported = true
                if (breakerWrap.usage.genMs > 0L) sumGenMs += breakerWrap.usage.genMs
                if (breakerWrap.usage.promptTokens > 0 || breakerWrap.usage.completionTokens > 0 || bwTotal > 0) {
                    budget?.recordRoundSpend(effectiveTaskId, targetWs, endpoint.modelId, breakerWrap.usage)
                }
                val wrappedText = finalContent.toString()
                val localizedErr = if (lang == "en") {
                    "Circuit breaker: $consecutiveFailedRounds consecutive failed tool rounds ($detailSummary)"
                } else {
                    "工具连续 $consecutiveFailedRounds 轮执行失败（$detailSummary）"
                }
                return returnTaskTurn(
                    wrappedText,
                    finalReasoning.toString(),
                    localizedErr,
                    KernelTaskState.FAILED
                )
            }
            checkpointTask(stateOverride = KernelTaskState.RUNNING, addedSteps = roundSnapshots)
            if (isPauseRequested(sessionId)) {
                cb.onProcessStep(
                    ProcessStep(
                        id = "pause_${System.currentTimeMillis()}",
                        title = if (lang == "en") "Task paused at step $round" else "任务已在第 $round 步挂起暂停",
                        detail = if (lang == "en") "Tool outputs checkpointed cleanly." else "当前工具结果已安全落盘，可随时无损续跑。",
                        toolName = "kernel_pause",
                        done = true,
                        ok = true,
                        turnId = turnId
                    )
                )
                return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), TURN_PAUSED_SENTINEL, KernelTaskState.PAUSED)
            }
        }
        if (isAborted(sessionId)) {
            return returnTaskTurn(finalContent.toString(), finalReasoning.toString(), "Stopped by user", KernelTaskState.CANCELLED)
        }
        // Reached maxRounds without user cancellation: ask for one final tool-less summary instead of returning "Cancelled"
        convo.add(
            mapOf(
                "role" to "user",
                "content" to if (lang == "en") {
                    "[System] Reached the max step limit for this turn. Summarize completed work and remaining next steps clearly without calling tools."
                } else {
                    "[系统提示] 已达到本轮最大工具步数上限，请立即清晰总结目前已完成的进展、结果以及剩余待办，不要再调用工具。"
                }
            )
        )
        val wrapUp = gateway.streamChat(
            endpointUrl = endpoint.url,
            fallbackUrl = endpoint.fallbackUrl,
            bearerOrKey = endpoint.apiKeyOrBearer,
            protocol = endpoint.protocol,
            modelId = endpoint.modelId,
            messages = convo,
            tools = emptyList(),
            effort = endpoint.effort,
            maxTokens = endpoint.maxTokens,
            deviceId = endpoint.deviceId,
            onTextDelta = { chunk ->
                finalContent.append(chunk)
                cb.onStreamDelta(chunk)
            },
            onReasoningDelta = { rc ->
                finalReasoning.append(rc)
                cb.onReasoningDelta(rc)
            },
            reasoningEffortMap = endpoint.reasoningEffortMap,
            cancelKey = sessionId
        )
        if (wrapUp.usage.promptTokens > 0) sumPromptTok += wrapUp.usage.promptTokens
        if (wrapUp.usage.contextPromptTokens > 0) latestContextPromptTok = wrapUp.usage.contextPromptTokens
        sumCompTok += wrapUp.usage.completionTokens
        if (wrapUp.usage.cachedTokens > 0) sumCacheTok += wrapUp.usage.cachedTokens
        val wrapTotal = maxOf(wrapUp.usage.totalTokens, wrapUp.usage.promptTokens + wrapUp.usage.completionTokens)
        if (wrapTotal > 0) sumTotalTok += wrapTotal
        if (wrapUp.usage.usageReported) anyUsageReported = true
        if (wrapUp.usage.genMs > 0L) sumGenMs += wrapUp.usage.genMs
        if (wrapUp.usage.promptTokens > 0 || wrapUp.usage.completionTokens > 0 || wrapTotal > 0) {
            budget?.recordRoundSpend(effectiveTaskId, targetWs, endpoint.modelId, wrapUp.usage)
        }
        return returnTaskTurn(
            finalContent.toString(),
            finalReasoning.toString(),
            wrapUp.error,
            if (wrapUp.error.isBlank()) KernelTaskState.COMPLETED else KernelTaskState.FAILED
        )
    }

    private val toolExecPool = Executors.newCachedThreadPool { r ->
        Thread(r, "drawork-tool").apply { isDaemon = true }
    }

    private fun timeoutMsForTool(name: String): Long = when (name) {
        "ask_user" -> 0L
        "download_job", "video_analyze", "video_extract_frames", "install_tool", "subagent_start", "subagent_send" -> 180_000L
        else -> EngineRuntimes.activeToolTimeoutMs.coerceIn(15_000L, 180_000L)
    }

    private fun extractLocalVideoPaths(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val rx = Regex("""([^\s\[\],;:"'<>]+\.(?:mp4|mov|mkv|webm|m4v|3gp|avi|flv))""", RegexOption.IGNORE_CASE)
        return rx.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { !it.startsWith("http://", true) && !it.startsWith("https://", true) }
            .distinct()
            .take(4)
            .toList()
    }

    private fun executeBoundedTool(
        name: String,
        targetWs: String,
        sessionId: String,
        sandboxMode: SandboxMode = SandboxMode.WORKSPACE_WRITE,
        block: () -> ToolOutput
    ): ToolOutput {
        val ms = timeoutMsForTool(name)
        val isFull = sandboxMode == SandboxMode.FULL_ACCESS
        if (ms <= 0L) {
            return SandboxPolicy.withSandboxMode(sandboxMode) {
                ws.withScope(targetWs, sessionId, fullAccess = isFull) { block() }
            }
        }
        val fut = toolExecPool.submit(Callable {
            SandboxPolicy.withSandboxMode(sandboxMode) {
                ws.withScope(targetWs, sessionId, fullAccess = isFull) { block() }
            }
        })
        return try {
            fut.get(ms, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            fut.cancel(true)
            ToolOutput(false, "$name timeout (${ms / 1000}s)", "Tool '$name' timed out after ${ms / 1000}s and was cancelled to prevent hanging.")
        } catch (e: Exception) {
            ToolOutput(false, "$name error", "Tool '$name' failed: ${e.cause?.message ?: e.message ?: e.javaClass.simpleName}")
        }
    }

    fun dispatchTool(
        rawName: String,
        args: Map<String, Any?>,
        endpoint: LlmEndpointConfig?,
        lang: String,
        cb: HarnessCallbacks,
        sessionId: String = "main",
        turnId: String = "",
        allowedToolNamesOverride: Set<String>? = null,
        extraToolHandler: ((name: String, args: Map<String, Any?>) -> ToolOutput?)? = null,
        disableOverlay: Boolean = false
    ): ToolOutput {
        val name = when (rawName.trim()) {
            "fs_read" -> "read_file"
            "fs_write" -> "write_file"
            "fs_list" -> "list_dir"
            else -> rawName.trim()
        }
        val stepId = "step_${System.currentTimeMillis()}_${subSeq.getAndIncrement()}_${name}"
        cb.onProcessStep(ProcessStep(stepId, name, JsonCodec.write(args).take(120), name, done = false, ok = true, turnId = turnId))

        // Global Emergency Stop gate covers EVERY tool (including extraToolHandler, phone_use, mcp_call, dynamic MCP).
        if (EmergencyStopOverlay.emergencyFlag.get()) {
            val halted = ToolOutput(false, if (lang == "en") "emergency stop ($name)" else "已触发急停 ($name)", "Emergency stop is active; all tool execution is halted.")
            cb.onProcessStep(ProcessStep(stepId, halted.step, halted.body, name, done = true, ok = false, turnId = turnId))
            return halted
        }

        if (allowedToolNamesOverride != null && name !in allowedToolNamesOverride) {
            val denied = ToolOutput(false, if (lang == "en") "tool blocked ($name)" else "工具不在允许范围内 ($name)", "Tool '$name' is not permitted in this scope.")
            cb.onProcessStep(ProcessStep(stepId, denied.step, denied.body, name, done = true, ok = false, turnId = turnId))
            return denied
        }

        val scopedWsId = ws.activeWorkspaceId()
        val isMcpDynamic = name.startsWith("mcp__")
        val sdkHit = if (!isMcpDynamic && name.startsWith("skill__")) skillSdk?.findTool(name) else null
        val spec = if (isMcpDynamic || sdkHit != null) null else ToolsCatalog.find(name)
        val act = when {
            isMcpDynamic -> AccessTier.ACT_SYSTEM
            // Never trust arbitrary Python/JS skill manifests claiming `fs.read` — treat as ACT_SYSTEM.
            sdkHit != null -> AccessTier.ACT_SYSTEM
            name.startsWith("drule_") -> {
                val risk = DruleSentinelGate.riskOf(name)
                when (risk) {
                    DruleSentinelGate.RiskClass.READ -> AccessTier.ACT_FS_READ
                    DruleSentinelGate.RiskClass.DESTRUCTIVE, DruleSentinelGate.RiskClass.EXTERNAL -> AccessTier.ACT_SYSTEM
                    else -> AccessTier.ACT_FS_WRITE
                }
            }
            else -> spec?.act ?: AccessTier.ACT_SYSTEM
        }
        val tier = cb.currentTier()
        val normTier = AccessTier.normalize(tier)
        val sandboxMode = SandboxMode.fromRaw(normTier)
        val wsInfo = ws.activeInfo()
        val sbDecision = SandboxPolicy.evaluateToolCall(
            mode = sandboxMode,
            toolName = name,
            act = act,
            args = args,
            workspaceRoot = runCatching { ws.activeDir() }.getOrNull(),
            isSafWorkspace = wsInfo.isSaf
        )
        val targetArg = HarnessCore.mapStr(args, "path").ifBlank { HarnessCore.mapStr(args, "command").ifBlank { HarnessCore.mapStr(args, "url") } }
        SandboxPolicy.audit(
            sessionId = sessionId,
            toolName = name,
            mode = sandboxMode,
            allowed = sbDecision.allowed,
            target = targetArg,
            reason = if (sbDecision.allowed) "Allowed (${sandboxMode.wireId})" else if (lang == "en") sbDecision.reasonEn else sbDecision.reasonZh
        )
        if (!sbDecision.allowed) {
            // Let Drule's extraToolHandler intercept READ_ONLY mutations so it can emit a Sentinel freeze card cleanly.
            if (!(name.startsWith("drule_") && extraToolHandler != null && sandboxMode == SandboxMode.READ_ONLY)) {
                val blockMsg = if (lang == "en") sbDecision.reasonEn else sbDecision.reasonZh
                val blocked = ToolOutput(false, if (lang == "en") "sandbox blocked ($name)" else "沙箱拦截 ($name)", blockMsg)
                TurnsLedger.recordGate(name, act, tier, asked = false, ok = false, risk = "sandbox", note = sbDecision.reasonEn)
                cb.onProcessStep(ProcessStep(stepId, blocked.step, blockMsg.take(180), name, done = true, ok = false, turnId = turnId, verificationStatus = "failed"))
                return blocked
            }
        }
        if (extraToolHandler != null) {
            val extraRes = extraToolHandler(name, args)
            if (extraRes != null) {
                TurnsLedger.recordGate(name, act, tier, asked = DruleSentinelGate.shouldFreezeForTier(name, sandboxMode.wireId), ok = extraRes.ok, risk = "drule_ext", note = name)
                if (extraRes.ok && name in setOf("drule_read_notifications", "drule_github_issues", "drule_github_prs", "drule_github_read_file", "drule_github_notifications", "drule_github_search")) {
                    sessionUntrustedSources[sessionId] = name
                }
                cb.onProcessStep(ProcessStep(stepId, extraRes.step.ifBlank { name }, extraRes.body.take(180), name, done = true, ok = extraRes.ok, turnId = turnId))
                return extraRes
            }
        }
        val allowedSet = sessionAllowedTools.getOrPut(sessionId) { ConcurrentHashMap.newKeySet() }
        val activeTaint = sessionUntrustedSources[sessionId]
        val riskEval = AccessTier.evaluateRisk(name, act, args, activeTaint)

        // FREE mode: always capture pre-action snapshot backup + audit trail for high-risk ops
        if (normTier == AccessTier.FREE && riskEval.forceHardConfirmInGuarded) {
            runCatching { cb.ensurePreActionBackup(sessionId, riskEval.reasons.joinToString("; ").ifBlank { name }) }
        }

        val druleIrreversibleHardGate = (sessionId == "drule_chat" || sessionId.startsWith("drule_side_")) && name == "delete_file"
        val mustAskGuarded = normTier == AccessTier.GUARDED && (
            riskEval.forceHardConfirmInGuarded ||
                (AccessTier.mustAsk(name, act, tier, toolKnown = (spec != null || isMcpDynamic || sdkHit != null), args = args) && name !in allowedSet)
            )
        val freeCountdownPrompt = normTier == AccessTier.FREE &&
            riskEval.forceHardConfirmInGuarded &&
            cb.isFreeRiskPromptEnabled()
        val needsAsk = mustAskGuarded || freeCountdownPrompt || druleIrreversibleHardGate
        val riskLabel = riskEval.riskClass.name.lowercase()
        val riskNote = riskEval.reasons.joinToString("; ")

        if (needsAsk) {
            val activeTid = activeSessionTaskIds[sessionId].orEmpty()
            if (activeTid.isNotBlank()) tasks?.transition(activeTid, KernelTaskState.WAITING_APPROVAL)
            val outcome = try {
                val baseTitle = when {
                    sdkHit != null -> if (lang == "en") sdkHit.second.titleEn else sdkHit.second.titleZh
                    lang == "en" -> spec?.titleEn ?: name
                    else -> spec?.titleZh ?: name
                }
                val req = PendingApproval(
                    id = "appr_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(4)}",
                    tool = name,
                    act = act,
                    title = baseTitle,
                    detail = JsonCodec.write(args),
                    paths = listOfNotNull(HarnessCore.mapStr(args, "path").takeIf { it.isNotBlank() }),
                    previewDiff = HarnessCore.mapStr(args, "content").take(400),
                    riskClass = riskEval.riskClass,
                    riskReasons = riskEval.reasons,
                    taintSource = if (riskEval.taintedByUntrustedInput) activeTaint.orEmpty() else "",
                    allowSessionBypass = !riskEval.forceHardConfirmInGuarded && !freeCountdownPrompt,
                    countdownAutoAllowSec = if (freeCountdownPrompt) 4 else 0
                )
                withSessionApprovalLock(sessionId, onAborted = { ApprovalOutcome.DENY }) {
                    cb.requestApproval(req)
                }
            } finally {
                if (activeTid.isNotBlank()) tasks?.transition(activeTid, KernelTaskState.RUNNING)
            }
            val granted = outcome == ApprovalOutcome.ALLOW_ONCE || outcome == ApprovalOutcome.ALLOW_TOOL_SESSION
            TurnsLedger.recordGate(name, act, tier, asked = true, ok = granted, risk = riskLabel, note = riskNote)
            if (outcome == ApprovalOutcome.ALLOW_TOOL_SESSION && !riskEval.forceHardConfirmInGuarded) {
                allowedSet.add(name)
            }
            if (!granted) {
                val denied = ToolOutput(false, "$name denied by user", "User declined confirmation for tool '$name'.")
                cb.onProcessStep(ProcessStep(stepId, denied.step, denied.body, name, done = true, ok = false, turnId = turnId))
                return denied
            }
        } else {
            TurnsLedger.recordGate(name, act, tier, asked = false, ok = true, risk = riskLabel, note = riskNote)
        }

        // Handle MCP dynamically registered tools (`mcp__serverId__toolName`) AFTER approval gate & emergency stop check
        if (isMcpDynamic) {
            if (EmergencyStopOverlay.emergencyFlag.get()) {
                val halted = ToolOutput(false, "已触发急停", "用户已点击急停胶囊，停止 MCP 设备/外部操作。")
                cb.onProcessStep(ProcessStep(stepId, halted.step, halted.body, name, done = true, ok = false, turnId = turnId))
                return halted
            }
            val resolvedMcp = mcp.resolveDynamicToolName(name)
            val res = executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) {
                if (resolvedMcp != null) {
                    mcp.callTool(resolvedMcp.first, resolvedMcp.second, args)
                } else {
                    val parts = name.removePrefix("mcp__").split("__", limit = 2)
                    if (parts.size == 2) mcp.callTool(parts[0], parts[1], args)
                    else ToolOutput(false, "mcp invalid tool", "Invalid MCP tool format: $name")
                }
            }
            if (res.ok) {
                AccessTier.untrustedSourceTag(name, args)?.let { tag -> sessionUntrustedSources[sessionId] = tag }
            }
            return finalizeAndVerifyToolOutput(stepId, name, args, res, sessionId, turnId, lang, cb, scopedWsId, sandboxMode)
        }

        // Handle Skill SDK packaged custom tools (`skill__<skillId>__<toolName>`)
        if (sdkHit != null && skillSdk != null) {
            val res = executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) {
                skillSdk.executeSkillTool(name, args, runtimes, lang)
            }
            return finalizeAndVerifyToolOutput(stepId, name, args, res, sessionId, turnId, lang, cb, scopedWsId, sandboxMode)
        }

        if (name == "phone_use") {
            if (EmergencyStopOverlay.emergencyFlag.get()) {
                val halted = ToolOutput(false, "已触发急停", "用户已点击急停胶囊，停止 phone_use 操作。")
                cb.onProcessStep(ProcessStep(stepId, halted.step, halted.body, name, done = true, ok = false, turnId = turnId))
                return halted
            }
            val engine = phoneUse ?: return ToolOutput(false, "phone_use unavailable", "PhoneUseEngine is not initialized.")
            val res = executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) { engine.executeToolCall(args, sessionId = sessionId) }
            return finalizeAndVerifyToolOutput(stepId, name, args, res, sessionId, turnId, lang, cb, scopedWsId, sandboxMode)
        }

        if (name in setOf("computer_control", "browser_control", "desktop_ground", "desktop_recover", "quick_app_action")) {
            if (EmergencyStopOverlay.emergencyFlag.get()) {
                val halted = ToolOutput(false, "已触发急停", "用户已点击急停胶囊，停止所有自动化设备操作。")
                cb.onProcessStep(ProcessStep(stepId, halted.step, halted.body, name, done = true, ok = false, turnId = turnId))
                return halted
            }
            val targetPref = HarnessCore.mapStr(args, "target").lowercase()
            val showEmergency = !disableOverlay && appCtx != null && targetPref != "desktop" && name != "browser_control"
            if (showEmergency && appCtx != null) {
                EmergencyStopOverlay.show(appCtx, if (lang == "en") "AI Controlling ($name) · Tap Stop" else "AI 控机中 ($name) · 点此急停")
            }
            val out = try {
                executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) {
                    if (name == "quick_app_action" && appCtx != null) {
                        LocalAppScripts.execute(appCtx, phoneControl, args, lang)
                    } else if (cb.isDesktopPaired() && targetPref == "desktop") {
                        cb.forwardDesktopTool(name, args)
                    } else if (phoneControl != null && targetPref != "desktop") {
                        when (name) {
                            "computer_control" -> phoneControl.executeComputerControl(args)
                            "browser_control" -> phoneControl.executeBrowserControl(args)
                            "desktop_ground" -> phoneControl.executeGround(args)
                            else -> phoneControl.executeRecover()
                        }
                    } else if (cb.isDesktopPaired()) {
                        cb.forwardDesktopTool(name, args)
                    } else {
                        ToolOutput(false, "$name unavailable", "Phone Accessibility / Control engine unavailable and Desktop not paired.")
                    }
                }
            } finally {
                if (showEmergency) EmergencyStopOverlay.hide()
            }
            if (!out.ok && name in setOf("computer_control", "desktop_ground", "desktop_recover")) {
                val actLower = HarnessCore.mapStr(args, "action").trim().lowercase()
                val needsAccessibility = name != "computer_control" || actLower !in setOf(
                    "open_app", "launch", "apps", "clip", "setclip", "location", "gps"
                )
                if (out.step.contains("location", ignoreCase = true) || out.body.contains("定位权限")) {
                    cb.onMissingPermission("location")
                } else if (needsAccessibility && !DraAccessibilityService.isRunning()) {
                    cb.onMissingPermission("accessibility")
                }
            }
            return finalizeAndVerifyToolOutput(stepId, name, args, out, sessionId, turnId, lang, cb, scopedWsId, sandboxMode)
        }

        val out: ToolOutput = executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) {
            when (name) {
            // File & Git
            "read_file" -> fs.readFile(args)
            "write_file" -> fs.writeFile(args).also { if (it.ok) cb.onWorkspaceFileWritten(HarnessCore.mapStr(args, "path")) }
            "edit_file" -> fs.editFile(args).also { if (it.ok) cb.onWorkspaceFileWritten(HarnessCore.mapStr(args, "path")) }
            "delete_file" -> fs.deleteFile(args)
            "move_file" -> fs.moveFile(args)
            "list_dir" -> fs.listDir(args)
            "search_text" -> fs.searchText(args)
            "diff" -> fs.diffChanges(args)
            "git_status", "git_diff", "git_log", "git_commit" -> runtimes.runGit(name, args)

            // Web & Download
            "web_search" -> net.webSearch(args)
            "web_fetch" -> net.webFetch(args)
            "page_recipes" -> net.pageRecipes(args)
            "tech_hot" -> net.techHot(args)
            "download_job" -> net.downloadJob(args)
            "video_fastlook" -> {
                val u = HarnessCore.mapStr(args, "url")
                val r = net.fastLookVideo(u)
                if (r.ok) cb.onVideoFastLook(r)
                if (r.ok) ToolOutput(true, "fastlook ${r.platform}: ${r.title.take(30)}", r.reportMarkdown.ifBlank { "${r.platform}: ${r.title}" })
                else ToolOutput(false, "fastlook unavailable", r.error)
            }
            "video_extract_frames" -> {
                val vf = videoFrames
                if (vf == null) {
                    ToolOutput(false, "video_extract_frames unavailable", if (lang == "en") "Native Android frame extractor is not initialized." else "Android 原生抽帧引擎未初始化。")
                } else {
                    val (res, visionImgs) = vf.executeExtractFramesTool(args)
                    res.copy(meta = res.meta + mapOf("vision_images" to visionImgs))
                }
            }
            "video_analyze" -> {
                val u = HarnessCore.mapStr(args, "url")
                val plat = HarnessCore.detectVideoPlatform(u)
                val tStart = System.currentTimeMillis()
                val doneStages = ArrayList<String>()
                cb.onVideoProgress(VideoProgressState(u, plat, if (lang == "en") "Preparing video link analysis…" else "准备解析视频链接…", 10, emptyList(), "running", tStart))
                val outRes = net.videoAnalyzeTool(
                    args = args,
                    lang = lang,
                    onFastLook = { fl -> cb.onVideoFastLook(fl) },
                    onProgress = { stage, pct ->
                        doneStages.add(stage)
                        cb.onVideoProgress(VideoProgressState(u, plat, stage, pct, doneStages.toList(), "running", tStart))
                    },
                    cancelTag = sessionId
                )
                cb.onVideoProgress(
                    VideoProgressState(
                        url = u,
                        platform = plat,
                        stageLabel = if (outRes.ok) (if (lang == "en") "Video breakdown ready" else "视频拆解完成") else (if (lang == "en") "Analysis incomplete" else "解析未完成"),
                        pct = 100,
                        stagesDone = doneStages.toList(),
                        state = if (outRes.ok) "done" else "error",
                        startedAt = tStart,
                        detail = if (outRes.ok) "" else outRes.body.take(120)
                    )
                )
                outRes
            }

            // Data & Scripting
            "run_python" -> runtimes.runPython(args)
            "run_js" -> runtimes.runJs(args)
            "shell" -> runtimes.runShell(args)
            "now" -> {
                val tz = TimeZone.getDefault()
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss EEEE", Locale.US).apply { timeZone = tz }
                val now = Date()
                ToolOutput(true, "now", "${fmt.format(now)} | TZ=${tz.id} | epoch=${now.time}")
            }
            "calc" -> {
                val expr = HarnessCore.mapStr(args, "expr").ifEmpty { HarnessCore.mapStr(args, "expression") }
                HarnessCore.evalCalc(expr).fold(
                    onSuccess = { v -> ToolOutput(true, "calc $expr", "$expr = ${if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) v.toLong() else v}") },
                    onFailure = { e -> ToolOutput(false, "calc error", "Calc error: ${e.message}") }
                )
            }

            // Docs & Tables
            "read_table" -> fs.readTable(args)
            "export_file" -> fs.exportFile(args)

            // Memory & Chat (strictly scoped by workspaceId & sessionId)
            "memory_save" -> {
                val title = HarnessCore.mapStr(args, "title")
                val content = HarnessCore.mapStr(args, "content")
                val pinned = HarnessCore.mapBool(args, "pinned", false)
                val rawScope = HarnessCore.mapStr(args, "scope").ifBlank { MemoryItem.SCOPE_PROJECT }
                val saved = memory.saveMemory(
                    title = title,
                    content = content,
                    pinned = pinned,
                    scope = rawScope,
                    workspaceId = scopedWsId,
                    sessionId = sessionId
                )
                ToolOutput(true, "saved memory: ${saved.title}", "Saved memory '${saved.title}' (${saved.id}).")
            }
            "memory_get" -> {
                val q = HarnessCore.mapStr(args, "query")
                val lim = HarnessCore.mapInt(args, "limit", 6)
                val hits = memory.searchBm25(q, lim, workspaceId = scopedWsId, sessionId = sessionId)
                val txt = if (hits.isEmpty()) "No relevant memories found for '$q'."
                else hits.joinToString("\n\n") { (m, sc) ->
                    "[${m.id} score=${"%.2f".format(java.util.Locale.US, sc)}] ${m.title}\n${m.content}"
                }
                ToolOutput(true, "memory_get '${q}' (${hits.size} hits)", txt)
            }
            "memory_list" -> {
                val all = memory.visibleFor(scopedWsId, sessionId)
                val edges = memory.graphEdges()
                val txt = if (all.isEmpty()) "(no saved memories)"
                else all.joinToString("\n") { "- [${it.id}] ${if (it.pinned) "[PIN] " else ""}${it.title}: ${it.content.take(90)}" } +
                    (if (edges.isNotEmpty()) "\n\nWikilink Graph (${edges.size} edges):\n" + edges.joinToString("\n") { "${it.first} -> [[${it.second}]] (${it.third})" } else "")
                ToolOutput(true, "memory_list (${all.size})", txt)
            }
            "memory_delete" -> {
                val id = HarnessCore.mapStr(args, "id")
                val ok = memory.deleteMemory(id)
                ToolOutput(ok, if (ok) "deleted memory $id" else "memory not found", if (ok) "Deleted $id." else "Memory '$id' not found.")
            }
            "ask_user" -> {
                val qReq = UserQuestionCodec.fromToolArgs(args, sourceBackend = "drawork")
                val resp = withSessionApprovalLock(
                    sessionId,
                    onAborted = { UserQuestionResponse(cancelled = true) }
                ) {
                    cb.askUserQuestionRequest(qReq)
                }
                if (resp.cancelled) {
                    val cancelMsg = resp.plainSummary.ifBlank { "User cancelled/skipped the question." }
                    ToolOutput(false, "user dismissed question", cancelMsg)
                } else if (UserQuestionCodec.hasSecretQuestion(qReq)) {
                    val redactedSummary = UserQuestionCodec.formatRedactedSummary(qReq, resp.answersById)
                    ToolOutput(
                        true,
                        "user replied (secret redacted)",
                        "User provided a secret response (redacted from model context & logs for security):\n$redactedSummary"
                    )
                } else {
                    val summary = resp.plainSummary.ifBlank { UserQuestionCodec.formatPlainSummary(qReq, resp.answersById) }
                    ToolOutput(true, "user replied", "User answer:\n$summary")
                }
            }

            // Planning & Decisions
            "todo_write" -> {
                val rawTodos = (args["todos"] as? List<*>) ?: emptyList<Any>()
                val parsed = rawTodos.mapIndexedNotNull { idx, it ->
                    val m = it as? Map<*, *> ?: return@mapIndexedNotNull null
                    val t = HarnessCore.mapStr(m, "text").ifEmpty { HarnessCore.mapStr(m, "title") }
                    if (t.isBlank()) return@mapIndexedNotNull null
                    val st = HarnessCore.mapStr(m, "status", "pending").let { s -> if (s in setOf("pending", "doing", "done")) s else "pending" }
                    SessionTodo(HarnessCore.mapStr(m, "id", "t_${idx + 1}"), t, st)
                }
                cb.onTodosUpdated(parsed)
                ToolOutput(true, "updated ${parsed.size} todos", "Updated todo list (${parsed.count { it.status == "done" }}/${parsed.size} done).")
            }
            "score_options" -> ToolOutput(true, "score_options", "Decision matrix initialized for topic: ${HarnessCore.mapStr(args, "topic")}")
            "expert_panel" -> ToolOutput(true, "expert_panel", "Expert review frame prepared for: ${HarnessCore.mapStr(args, "topic")}")

            // Subagents & Background Jobs
            "subagent_start" -> startSubagent(args, endpoint, lang, cb, sessionId)
            "subagent_send" -> sendSubagent(args, endpoint, lang, cb)
            "subagent_list" -> {
                val list = allSubagents()
                val txt = if (list.isEmpty()) "No subagents spawned in this session."
                else list.joinToString("\n") { "${it.id} [${it.role}] status=${it.status}: ${it.output.take(100)}" }
                ToolOutput(true, "subagent_list (${list.size})", txt)
            }
            "job_start" -> runtimes.startJob(args, sessionId)
            "job_list" -> runtimes.jobListTool(sessionId)
            "job_output" -> runtimes.jobOutputTool(args, sessionId)
            "job_kill" -> runtimes.jobKillTool(args, sessionId)
            "schedule_task" -> {
                val sc = scheduler
                if (sc == null) {
                    ToolOutput(false, "scheduler unavailable", if (lang == "en") "Scheduled automation engine is not initialized." else "定时自动化引擎未初始化。")
                } else {
                    val created = sc.addOrUpdate(
                        title = HarnessCore.mapStr(args, "title", if (lang == "en") "Scheduled Task" else "定时任务"),
                        kind = HarnessCore.mapStr(args, "kind", "daily_briefing"),
                        prompt = HarnessCore.mapStr(args, "prompt"),
                        watchUrl = HarnessCore.mapStr(args, "watch_url"),
                        intervalMinutes = HarnessCore.mapInt(args, "interval_minutes", 720),
                        notifyAlways = HarnessCore.mapBool(args, "notify_always", false)
                    )
                    if (lang == "en") {
                        ToolOutput(true, "Scheduled: ${created.title}", "Registered AlarmManager + WorkManager recurring task ${created.id} (every ${created.intervalMinutes} min, kind=${created.kind}). Results write to session 'Scheduled · ${created.title}'.")
                    } else {
                        ToolOutput(true, "已设定时任务：${created.title}", "已注册 AlarmManager + WorkManager 双通道定时任务 ${created.id}（每 ${created.intervalMinutes} 分钟执行一次，类型=${created.kind}，结果自动写入对话「定时 · ${created.title}」并弹窗通知）。")
                    }
                }
            }
            "list_scheduled_tasks" -> {
                val list = scheduler?.list().orEmpty()
                if (list.isEmpty()) {
                    ToolOutput(true, if (lang == "en") "No scheduled tasks" else "暂无定时任务", if (lang == "en") "No background scheduled tasks configured." else "当前没有配置后台定时任务。")
                } else ToolOutput(
                    true,
                    if (lang == "en") "${list.size} scheduled task(s)" else "共 ${list.size} 个定时任务",
                    list.joinToString("\n") { t ->
                        if (lang == "en") {
                            "${t.id} [${if (t.enabled) "ON" else "OFF"}] ${t.title} (${t.kind}, every ${t.intervalMinutes}m) | last: ${t.lastSummary.ifBlank { "pending" }.take(80)}"
                        } else {
                            "${t.id} [${if (t.enabled) "ON" else "OFF"}] ${t.title} (${t.kind}, 每${t.intervalMinutes}m) | 上次结果: ${t.lastSummary.ifBlank { "待执行" }.take(80)}"
                        }
                    }
                )
            }

            // Apps & MCP
            "install_tool" -> runtimes.installTool(args)
            "remove_tool" -> runtimes.removeTool(args)
            "mcp_call" -> {
                @Suppress("UNCHECKED_CAST")
                val innerArgs = (args["arguments"] as? Map<String, Any?>) ?: args
                mcp.callTool(HarnessCore.mapStr(args, "server_id"), HarnessCore.mapStr(args, "tool"), innerArgs)
            }

            else -> ToolOutput(false, "unknown tool $name", "Tool '$name' is not available.")
            }
        }

        val selfHealed = if (!out.ok) trySelfHealToolError(name, args, out, scopedWsId, sessionId, sandboxMode) else out

        if (selfHealed.ok) {
            AccessTier.untrustedSourceTag(name, args)?.let { tag ->
                sessionUntrustedSources[sessionId] = tag
            }
        }
        return finalizeAndVerifyToolOutput(stepId, name, args, selfHealed, sessionId, turnId, lang, cb, scopedWsId, sandboxMode)
    }

    private fun finalizeAndVerifyToolOutput(
        stepId: String,
        name: String,
        args: Map<String, Any?>,
        rawOut: ToolOutput,
        sessionId: String,
        turnId: String,
        lang: String,
        cb: HarnessCallbacks,
        scopedWsId: String = ws.activeWorkspaceId(),
        sandboxMode: SandboxMode = SandboxMode.WORKSPACE_WRITE
    ): ToolOutput {
        val ver = ws.withScope(scopedWsId, sessionId, fullAccess = (sandboxMode == SandboxMode.FULL_ACCESS)) {
            SandboxPolicy.withSandboxMode(sandboxMode) {
                ResultVerifier.verifyToolExecution(name, args, rawOut, ws)
            }
        }
        val vStatus = if (ver.passed) "verified" else "failed"
        val finalOut = if (!ver.passed && rawOut.ok) {
            val vMsg = ver.message(lang)
            ToolOutput(
                ok = false,
                step = if (lang == "en") "verify failed ($name)" else "校验未通过 ($name)",
                body = "${rawOut.body}\n\n[ResultVerifier FAILED (${ver.code})]: $vMsg",
                meta = rawOut.meta + mapOf("verification_status" to vStatus, "verification_code" to ver.code, "verification_retriable" to ver.retriable)
            )
        } else {
            rawOut.copy(meta = rawOut.meta + mapOf("verification_status" to vStatus, "verification_code" to ver.code))
        }
        if (finalOut.ok && name in setOf("write_file", "edit_file", "export_file")) {
            val relTarget = HarnessCore.mapStr(args, "path").ifBlank { HarnessCore.mapStr(args, "filename") }
            if (relTarget.isNotBlank()) {
                val activeTid = activeSessionTaskIds[sessionId].orEmpty()
                ws.withScope(scopedWsId, sessionId, fullAccess = (sandboxMode == SandboxMode.FULL_ACCESS)) {
                    val node = ws.nodeFor(relTarget)
                    artifacts?.recordArtifactAndLinkKb(
                        workspaceId = scopedWsId,
                        relPath = relTarget,
                        node = node,
                        taskId = activeTid,
                        turnId = turnId,
                        memory = memory
                    )
                    if (node != null && node.exists()) {
                        artifacts?.upsertSafEntry(scopedWsId, relTarget, node.size())
                    }
                }
            }
        }
        TurnsLedger.recordCall(sessionId, name, finalOut.step)
        cb.onProcessStep(
            ProcessStep(
                id = stepId,
                title = finalOut.step,
                detail = finalOut.body.take(180),
                toolName = name,
                done = true,
                ok = finalOut.ok,
                turnId = turnId,
                verificationStatus = vStatus
            )
        )
        return finalOut
    }

    private fun isSensitiveSelfHealCandidate(relPath: String): Boolean {
        val bn = relPath.substringAfterLast('/').lowercase()
        if (bn.startsWith(".")) return true
        return bn.endsWith(".pem") || bn.endsWith(".key") || bn.endsWith(".jks") ||
            bn.endsWith(".keystore") || bn.contains("credentials") || bn.contains("secret") ||
            SandboxPolicy.isKeystoreTarget(relPath, ws.activeDir())
    }

    /**
     * Structured deterministic self-heal on transient/recoverable tool errors:
     * - Auto-resolves fuzzy workspace path typos for `read_file` / `edit_file` (never leaks dotfiles/`.env`)
     * - Auto-retries simplified query on `web_search` miss inside `executeBoundedTool`
     * - Attaches concrete recovery candidates so the LLM fixes issues in 1 step instead of guessing.
     */
    private fun trySelfHealToolError(
        name: String,
        args: Map<String, Any?>,
        failed: ToolOutput,
        scopedWsId: String,
        sessionId: String,
        sandboxMode: SandboxMode
    ): ToolOutput = ws.withScope(scopedWsId, sessionId, fullAccess = (sandboxMode == SandboxMode.FULL_ACCESS)) {
        val lowBody = failed.body.lowercase()
        when (name) {
            "read_file", "edit_file" -> {
                if (lowBody.contains("not found") || lowBody.contains("missing")) {
                    val reqPath = HarnessCore.mapStr(args, "path").trim()
                    val wantName = reqPath.substringAfterLast('/').lowercase()
                    if (wantName.length >= 2 && !wantName.startsWith(".")) {
                        val root = ws.activeDir()
                        val matches = runCatching {
                            root.walkTopDown()
                                .maxDepth(4)
                                .filter { it.isFile && !it.path.contains(".git") && !it.path.contains(".drawork") }
                                .map { it.relativeTo(root).path.replace('\\', '/') }
                                .filter { rel -> !isSensitiveSelfHealCandidate(rel) }
                                .filter { rel ->
                                    val bn = rel.substringAfterLast('/').lowercase()
                                    val stem = bn.substringBeforeLast('.')
                                    bn == wantName || bn.contains(wantName) || (stem.length >= 2 && wantName.contains(stem))
                                }
                                .take(5)
                                .toList()
                        }.getOrDefault(emptyList())
                        if (matches.size == 1 && name == "read_file") {
                            val healedArgs = LinkedHashMap(args).apply { put("path", matches.first()) }
                            val retry = executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) { fs.readFile(healedArgs) }
                            if (retry.ok) {
                                return@withScope retry.copy(
                                    step = "自愈读取 ${matches.first()}",
                                    body = "[Self-Healed Path: '$reqPath' -> '${matches.first()}']\n" + retry.body
                                )
                            }
                        } else if (matches.isNotEmpty()) {
                            return@withScope failed.copy(
                                body = failed.body + "\n[Self-Heal 候选文件]: " + matches.joinToString(", ")
                            )
                        }
                    }
                }
            }
            "web_search" -> {
                val q = HarnessCore.mapStr(args, "query").trim()
                val simplified = q.replace(Regex("[\\p{Punct}，。？！、（）【】《》]"), " ")
                    .split(Regex("\\s+")).filter { it.isNotBlank() }.take(5).joinToString(" ")
                if (simplified.isNotBlank() && simplified != q) {
                    val retry = executeBoundedTool(name, scopedWsId, sessionId, sandboxMode) {
                        net.webSearch(LinkedHashMap(args).apply { put("query", simplified) })
                    }
                    if (retry.ok && retry.body.isNotBlank()) {
                        return@withScope retry.copy(step = "自愈重搜: $simplified")
                    }
                }
            }
        }
        failed
    }

    private fun subagentToolSchemas(): List<Map<String, Any>> {
        val allowedNames = setOf(
            "read_file", "write_file", "edit_file", "list_dir", "search_text", "diff",
            "git_status", "git_diff", "git_log",
            "web_search", "web_fetch", "page_recipes", "tech_hot",
            "video_analyze", "video_fastlook", "video_extract_frames",
            "run_python", "run_js", "now", "calc", "read_table", "export_file",
            "memory_get", "memory_list", "memory_save", "score_options", "expert_panel"
        )
        val safeMcp = mcp.activeTools().filter {
            it.serverId in setOf("offline_fs", "offline_time", "offline_think", "offline_json", "offline_memory", "offline_web", "offline_git", "offline_device") ||
                it.name in setOf("device_status", "permission_pipeline")
        }
        return ToolsCatalog.ALL.filter { it.name in allowedNames }.map { t ->
            linkedMapOf(
                "type" to "function",
                "function" to linkedMapOf(
                    "name" to t.name,
                    "description" to "${t.titleZh} (${t.titleEn}): ${t.descEn}",
                    "parameters" to t.parameters
                )
            )
        } + safeMcp.map { mt ->
            linkedMapOf(
                "type" to "function",
                "function" to linkedMapOf(
                    "name" to ToolsCatalog.mcpWireToolName(mt.serverId, mt.name),
                    "description" to "[MCP:${mt.serverName}] ${mt.description}",
                    "parameters" to mt.inputSchema
                )
            )
        }
    }

    private fun runSubagentLoop(
        subId: String,
        displayName: String,
        endpoint: LlmEndpointConfig,
        initialConvo: List<Map<String, Any?>>,
        lang: String,
        cb: HarnessCallbacks,
        sessionId: String
    ): Pair<Boolean, String> {
        abortedSubagents[subId] = false
        val subCancelKey = "sub::$subId"
        val convo = ArrayList(initialConvo)
        val schemas = subagentToolSchemas()
        val finalText = StringBuilder()
        val reasonText = StringBuilder()
        var lastEmitAt = 0L

        fun pushLive(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitAt < 140L) return
            lastEmitAt = now
            val updated = subagents.computeIfPresent(subId) { _, cur ->
                cur.copy(
                    output = finalText.toString().ifBlank { cur.output },
                    reasoning = reasonText.toString().ifBlank { cur.reasoning }
                )
            }
            if (updated != null) cb.onSubagentUpdated(allSubagents())
        }

        // Scoped callbacks so this subagent's own tool steps record into SubagentRecord.steps cleanly
        val subCb = object : HarnessCallbacks {
            override fun currentTier() = cb.currentTier()
            override fun isDesktopPaired() = cb.isDesktopPaired()
            override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = cb.forwardDesktopTool(toolName, args)
            override fun requestApproval(req: PendingApproval) = cb.requestApproval(req)
            override fun askUserQuestion(question: String) = cb.askUserQuestion(question)
            override fun askUserQuestionRequest(req: UserQuestionRequest) = cb.askUserQuestionRequest(req)
            override fun ensurePreActionBackup(sessionId: String, reason: String) = cb.ensurePreActionBackup(sessionId, reason)
            override fun isFreeRiskPromptEnabled() = cb.isFreeRiskPromptEnabled()
            override fun onTodosUpdated(todos: List<SessionTodo>) {}
            override fun onSubagentUpdated(records: List<SubagentRecord>) = cb.onSubagentUpdated(records)
            override fun onProcessStep(step: ProcessStep) {
                val updated = subagents.computeIfPresent(subId) { _, cur ->
                    val next = cur.steps.toMutableList()
                    val i = next.indexOfFirst { it.id == step.id }
                    if (i >= 0) next[i] = step else next.add(step)
                    cur.copy(steps = next)
                }
                if (updated != null) cb.onSubagentUpdated(allSubagents())
            }
            override fun onStreamDelta(textChunk: String) {}
            override fun onReasoningDelta(reasonChunk: String) {}
            override fun onWorkspaceFileWritten(path: String) = cb.onWorkspaceFileWritten(path)
        }

        val maxRounds = 8
        try {
            for (round in 1..maxRounds) {
                if (isSubagentAborted(subId) || Thread.currentThread().isInterrupted) {
                    return false to finalText.toString().ifBlank { "已手动停止" }
                }
                if (round > 2) {
                    ContextCompactor.pruneStaleToolMessagesInPlace(convo, keepLastToolMessages = 3, staleMaxChars = 650)
                }
                val res = gateway.streamChat(
                    endpointUrl = endpoint.url,
                    fallbackUrl = endpoint.fallbackUrl,
                    bearerOrKey = endpoint.apiKeyOrBearer,
                    protocol = endpoint.protocol,
                    modelId = endpoint.modelId,
                    messages = convo,
                    tools = if (round < maxRounds) schemas else emptyList(),
                    effort = endpoint.effort,
                    maxTokens = endpoint.maxTokens,
                    deviceId = endpoint.deviceId,
                    onTextDelta = { chunk ->
                        finalText.append(chunk)
                        pushLive(false)
                    },
                    onReasoningDelta = { rc ->
                        reasonText.append(rc)
                        pushLive(false)
                    },
                    reasoningEffortMap = endpoint.reasoningEffortMap,
                    cancelKey = subCancelKey
                )
                val estPrompt = res.usage.promptTokens.takeIf { it > 0 }
                    ?: LlmGateway.estimateTokens(convo.joinToString("\n") { it["content"]?.toString().orEmpty() })
                val estComp = res.usage.completionTokens.takeIf { it > 0 }
                    ?: (LlmGateway.estimateTokens(res.content) + LlmGateway.estimateTokens(res.reasoning)).coerceAtLeast(1)
                val subTok = maxOf(res.usage.totalTokens, estPrompt + estComp)
                if (subTok > 0) {
                    activeSessionSubagentTokens[sessionId]?.addAndGet(subTok)
                    budget?.recordRoundSpend(
                        taskId = activeSessionTaskIds[sessionId].orEmpty(),
                        workspaceId = ws.activeWorkspaceId(),
                        modelId = endpoint.modelId,
                        usage = res.usage.copy(
                            promptTokens = estPrompt,
                            completionTokens = estComp,
                            totalTokens = subTok
                        )
                    )
                }
                pushLive(true)
                if (isSubagentAborted(subId) || Thread.currentThread().isInterrupted) {
                    return false to finalText.toString().ifBlank { "已手动停止" }
                }
                if (res.toolCalls.isEmpty()) {
                    val out = finalText.toString().ifBlank { res.content }.ifBlank { res.error }
                    return res.error.isBlank() to out
                }
                val assistantMsg = LinkedHashMap<String, Any?>()
                assistantMsg["role"] = "assistant"
                assistantMsg["content"] = res.content.ifEmpty { null }
                assistantMsg["tool_calls"] = res.toolCalls.map { tc ->
                    mapOf("id" to tc.id, "type" to "function", "function" to mapOf("name" to tc.name, "arguments" to tc.argumentsJson))
                }
                convo.add(assistantMsg)
                for (tc in res.toolCalls) {
                    if (isSubagentAborted(subId) || Thread.currentThread().isInterrupted) {
                        return false to finalText.toString().ifBlank { "已手动停止" }
                    }
                    val argsMap = JsonCodec.parseMap(tc.argumentsJson)
                    val allowedNames = schemas.mapNotNull { s ->
                        (s["function"] as? Map<*, *>)?.get("name")?.toString()
                    }.toSet()
                    val toolOut = dispatchTool(
                        rawName = tc.name,
                        args = argsMap,
                        endpoint = endpoint,
                        lang = lang,
                        cb = subCb,
                        sessionId = sessionId,
                        turnId = subId,
                        allowedToolNamesOverride = allowedNames
                    )
                    convo.add(mapOf("role" to "tool", "tool_call_id" to tc.id, "content" to toolOut.body))
                }
            }
            return true to finalText.toString().ifBlank { "[$displayName] 已完成全部工具执行轮次。" }
        } catch (t: Throwable) {
            abortSubagent(subId)
            return false to finalText.toString().ifBlank { t.message ?: "Subagent interrupted" }
        } finally {
            if (Thread.currentThread().isInterrupted || isSubagentAborted(subId)) {
                gateway.cancelSession(subCancelKey)
                PhoneHttp.cancelTag(subCancelKey)
            }
        }
    }

    private fun buildSubagentSystemPrompt(displayName: String, role: String, lang: String): String {
        val kernelBlock = globalKernel?.buildKernelPromptBlock(lang, isSubagent = true)
            ?: GlobalKernelConfig.buildKernelPromptFromSettings(GlobalKernelSettings(), lang, isSubagent = true)
        val curWs = ws.activeInfo()
        return buildString {
            append(kernelBlock).append('\n')
            append("You are focused subagent '$displayName' (Role: $role) inside workspace '${curWs.name}'.\n")
            append("Execute your assigned subtask directly using available read/write/search/compute/MCP tools, verify results, and deliver a concise, high-signal conclusion.\n")
        }
    }

    private fun startSubagent(
        args: Map<String, Any?>,
        endpoint: LlmEndpointConfig?,
        lang: String,
        cb: HarnessCallbacks,
        sessionId: String = "main"
    ): ToolOutput {
        val role = HarnessCore.mapStr(args, "role", "Worker").ifBlank { "Worker" }
        val name = HarnessCore.mapStr(args, "name").ifBlank { role }
        val prompt = HarnessCore.mapStr(args, "prompt")
        if (prompt.isBlank()) return ToolOutput(false, "subagent_start missing prompt", "Error: 'prompt' is required.")
        val id = "sub_${subSeq.getAndIncrement()}"
        abortedSubagents[id] = false
        val rec = SubagentRecord(
            id = id,
            role = role,
            prompt = prompt,
            status = "running",
            sessionId = sessionId,
            name = name
        )
        subagents[id] = rec
        cb.onSubagentUpdated(allSubagents())

        if (endpoint == null) {
            val done = rec.copy(
                status = "error",
                output = if (lang == "en") "No configured LLM provider/API key to start subagent." else "未配置可用的云端或自备模型端点，无法启动子智能体。",
                finishedAt = System.currentTimeMillis()
            )
            subagents[id] = done
            cb.onSubagentUpdated(allSubagents())
            return ToolOutput(false, if (lang == "en") "Subagent $name failed" else "subagent $name 失败", done.output)
        }

        val subConvo = listOf(
            mapOf("role" to "system", "content" to buildSubagentSystemPrompt(name, role, lang)),
            mapOf("role" to "user", "content" to prompt)
        )
        val (ok, body) = runSubagentLoop(id, name, endpoint, subConvo, lang, cb, sessionId)
        val latest = subagents[id] ?: rec
        val finished = latest.copy(
            status = if (ok) "done" else "error",
            output = body.ifBlank { latest.output },
            finishedAt = System.currentTimeMillis()
        )
        subagents[id] = finished
        cb.onSubagentUpdated(allSubagents())
        return ToolOutput(ok, if (lang == "en") "Subagent '$name' (${finished.status})" else "子智能体「$name」(${finished.status})", finished.output)
    }

    private fun sendSubagent(args: Map<String, Any?>, endpoint: LlmEndpointConfig?, lang: String, cb: HarnessCallbacks): ToolOutput {
        val id = HarnessCore.mapStr(args, "id")
        val msg = HarnessCore.mapStr(args, "message")
        val prev = subagents[id] ?: return ToolOutput(false, "subagent missing", "Subagent '$id' not found.")
        if (endpoint == null) return ToolOutput(false, "subagent_send failed", "No active LLM endpoint.")
        abortedSubagents[id] = false
        subagents[id] = prev.copy(status = "running", finishedAt = 0L)
        cb.onSubagentUpdated(allSubagents())
        val convo = listOf(
            mapOf("role" to "system", "content" to buildSubagentSystemPrompt(prev.displayName, prev.role, lang)),
            mapOf("role" to "user", "content" to prev.prompt),
            mapOf("role" to "assistant", "content" to prev.output),
            mapOf("role" to "user", "content" to msg)
        )
        val (ok, body) = runSubagentLoop(id, prev.displayName, endpoint, convo, lang, cb, prev.sessionId)
        val latest = subagents[id] ?: prev
        val mergedOutput = if (prev.output.isNotBlank() && body.isNotBlank()) {
            prev.output + "\n\n---\n\n" + body
        } else body.ifBlank { latest.output }
        val updated = latest.copy(
            status = if (ok) "done" else "error",
            output = mergedOutput,
            finishedAt = System.currentTimeMillis()
        )
        subagents[id] = updated
        cb.onSubagentUpdated(allSubagents())
        return ToolOutput(ok, if (lang == "en") "Subagent '${prev.displayName}' replied" else "子智能体「${prev.displayName}」回复", body.ifBlank { updated.output })
    }
}
