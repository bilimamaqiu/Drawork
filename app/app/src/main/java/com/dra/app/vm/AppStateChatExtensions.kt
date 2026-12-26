package com.dra.app.vm

import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import com.dra.app.DraApp
import com.dra.app.data.local.AgentSpace
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.ModelUsageBucket
import com.dra.app.data.local.CrashGuard
import com.dra.app.data.local.CrashSnapshot
import com.dra.app.data.local.IslandOverlayService
import com.dra.app.data.local.LocalRunService
import com.dra.app.data.local.SessionEntry
import com.dra.app.data.local.SessionStats
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

fun AppState.sendMessage(
    sessionId: String,
    rawText: String,
    goalMode: Boolean = false,
    multiModels: List<Pair<String, String>> = emptyList(),
    existingUserMsgId: String? = null,
    resumeTask: KernelTask? = null,
    explicitAttachments: List<String>? = null
) {
    val text = rawText.trim()
    val attaches = when {
        existingUserMsgId != null -> emptyList()
        explicitAttachments != null -> explicitAttachments
        else -> pendingAttachmentsFor(sessionId)
    }
    if ((text.isBlank() && attaches.isEmpty()) || isSessionRunning(sessionId)) return

    val sid = sessionId
    EmergencyStopOverlay.resetFlag()
    VirtualScreenOverlay.resetSessionFlags()
    rememberLastSession(sid)
    val sessCur = app.sessions.get(sid)
    val reservesList = sessCur?.reserves.orEmpty()
    val targetWsId = if (sessCur != null && sessCur.messages.isEmpty()) {
        activeWorkspace.id
    } else {
        sessCur?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    }
    if (existingUserMsgId == null && explicitAttachments == null) takePendingAttachments(sid)

    val zh = isZh()
    val displayBody = text.ifBlank {
        if (attaches.all { isImageAttachment(it) }) {
            if (zh) "请查看并分析我发送的图片" else "Please analyze the attached image(s)"
        } else {
            if (zh) "请处理我发送的附件" else "Please process the attached file(s)"
        }
    }
    val existingMsg = existingUserMsgId?.let { id -> sessCur?.messages?.firstOrNull { it.id == id } }
    val finalPrompt = existingMsg?.content ?: buildString {
        append(displayBody)
        if (attaches.isNotEmpty()) {
            append("\n\n[Attached files: ").append(attaches.joinToString(", ")).append("]")
        }
        if (reservesList.isNotEmpty()) {
            append("\n[Working reserves in workspace: ").append(reservesList.joinToString(", ")).append("]")
        }
    }
    val userMsg = existingMsg ?: ChatMessage("m_${System.currentTimeMillis()}", "user", finalPrompt)
    val isMuseTarget = sessCur?.mode == "muse"
    val isMultiTurn = multiModels.size >= 2

    // Resolve session backend client (supports slash /codex, /dsh, /agy or session-pinned client)
    val slashCodex = displayBody.startsWith("/codex ", true) || displayBody.equals("/codex", true)
    val slashDsh = displayBody.startsWith("/dsh ", true) || displayBody.equals("/dsh", true)
    val slashAgy = displayBody.startsWith("/agy ", true) || displayBody.equals("/agy", true)
    val slashOverride = slashCodex || slashDsh || slashAgy
    val effectiveBackend = when {
        slashCodex -> OfficialBackendId.CODEX
        slashDsh -> OfficialBackendId.DSH
        slashAgy -> OfficialBackendId.ANTIGRAVITY
        else -> activeBackendForSession(sid)
    }
    val effectiveBackendModel = when {
        effectiveBackend == OfficialBackendId.DRAWORK -> ""
        slashOverride -> backendStates[effectiveBackend]?.selectedModelId
            ?.ifBlank { app.backends.stateOf(effectiveBackend).selectedModelId }
            .orEmpty()
        else -> activeBackendModelForSession(sid)
            .ifBlank { backendStates[effectiveBackend]?.selectedModelId.orEmpty() }
            .ifBlank { app.backends.stateOf(effectiveBackend).selectedModelId }
    }
    val effectiveModelLabel = when {
        isMultiTurn -> if (zh) "多模型 (${multiModels.size})" else "Multi-model (${multiModels.size})"
        effectiveBackend == OfficialBackendId.DRAWORK -> activeModelDisplayLabel()
        else -> effectiveBackendModel
            .ifBlank { backendStates[effectiveBackend]?.selectedModelId.orEmpty() }
            .ifBlank { app.backends.stateOf(effectiveBackend).selectedModelId }
    }
    val cleanUserPrompt = when {
        slashCodex -> displayBody.removePrefix("/codex").trim().ifBlank { displayBody }
        slashDsh -> displayBody.removePrefix("/dsh").trim().ifBlank { displayBody }
        slashAgy -> displayBody.removePrefix("/agy").trim().ifBlank { displayBody }
        else -> finalPrompt
    }

    if (existingMsg == null) {
        app.sessions.update(sid) { cur ->
            val newTitle = if (cur.messages.isEmpty()) cleanImmediateTitle(displayBody) else cur.title
            val wsId = if (cur.messages.isEmpty()) activeWorkspace.id else cur.workspaceId
            val nextMode = if (cur.mode == "muse" || isMuseTarget) "muse" else "local"
            cur.copy(title = newTitle, mode = nextMode, workspaceId = wsId, messages = cur.messages + userMsg)
        }
        refreshSessions()
    }

    val useDirectExternalCli = !isMultiTurn && (
        effectiveBackend == OfficialBackendId.CODEX ||
            effectiveBackend == OfficialBackendId.ANTIGRAVITY ||
            (effectiveBackend == OfficialBackendId.DSH && !app.backends.isDshOnDeviceApiMode())
        )
    val useDshOnDeviceHarness = !isMultiTurn && effectiveBackend == OfficialBackendId.DSH && app.backends.isDshOnDeviceApiMode()

    // When an external official backend (Codex / DSH / agy) is active but NOT signed in yet:
    // NEVER tell the user to enter an API Key — directly launch headless official login & post the login URL into this chat!
    if (!isMultiTurn && effectiveBackend != OfficialBackendId.DRAWORK) {
        val extState = backendStates[effectiveBackend] ?: app.backends.stateOf(effectiveBackend)
        if (!extState.signedIn) {
            triggerChatBackendLoginMessage(effectiveBackend, sid)
            return
        }
    }

    val epRes = when {
        isMultiTurn || useDirectExternalCli -> null
        useDshOnDeviceHarness -> {
            val dshEp = app.backends.dshEndpointForTurn(effectiveBackendModel, effortLevel)
            if (dshEp != null) Result.success(dshEp)
            else {
                triggerChatBackendLoginMessage(OfficialBackendId.DSH, sid)
                return
            }
        }
        else -> resolveEndpointConfig()
    }
    if (epRes != null && epRes.isFailure) {
        val errTxt = epRes.exceptionOrNull()?.message ?: if (zh) "请先导入个人 API Key 后再发起对话。" else "Please add a BYOK API Key first."
        val botMsg = ChatMessage(
            id = "e_${System.currentTimeMillis()}",
            role = "assistant",
            content = errTxt,
            backendId = effectiveBackend.wireId,
            modelLabel = effectiveModelLabel
        )
        app.sessions.update(sid) { it.copy(messages = it.messages + botMsg) }
        refreshSessions()
        return
    }
    val endpoint = epRes?.getOrNull() ?: multiModels.firstOrNull()?.let { (pid, mid) ->
        resolveEndpointConfigFor(pid, mid).getOrNull()
    } ?: LlmEndpointConfig(
        url = "",
        fallbackUrl = "",
        apiKeyOrBearer = "",
        protocol = "openai-completions",
        modelId = effectiveBackendModel,
        effort = effortLevel,
        maxTokens = 8192,
        deviceId = ""
    )
    val turnId = resumeTask?.turnId?.ifBlank { null } ?: "turn_${System.currentTimeMillis()}_${(Math.random() * 9000 + 1000).toInt()}"
    val turnGen = nextTurnGeneration(sid)
    val activeKernelTask = if (resumeTask != null) {
        app.kernelTasks.transition(resumeTask.id, KernelTaskState.RUNNING, sandboxMode = tier) ?: resumeTask
    } else {
        app.kernelTasks.createTask(
            sessionId = sid,
            workspaceId = targetWsId,
            turnId = turnId,
            prompt = displayBody,
            goalMode = goalMode,
            sandboxMode = tier
        )
    }
    // Supersede any older FAILED / INTERRUPTED / PAUSED tasks in this session so stale failure banners never linger.
    app.kernelTasks.supersedePriorRecoverable(sid, exceptTaskId = activeKernelTask.id)
    refreshKernelTasks()
    val detectedVideos = HarnessCore.extractVideoUrls(text)
    val hasLocalVideoAttachment = Regex("""\.(?:mp4|mov|mkv|webm|m4v|3gp|avi|flv)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
        com.dra.app.ui.kit.parseUserPromptParts(text).attachedFiles.any { isVideoAttachment(it) }
    val initialVideoProgress = if (detectedVideos.isNotEmpty()) {
        val vUrl = detectedVideos.first()
        val plat = HarnessCore.detectVideoPlatform(vUrl)
        VideoProgressState(vUrl, plat, if (zh) "正在识别链接并直连抓取…" else "Resolving link & fetching metadata…", 14, emptyList(), "running", System.currentTimeMillis())
    } else null
    updateLive(sid) {
        SessionLiveState(
            running = true,
            pausedByStop = false,
            runStartedAt = System.currentTimeMillis(),
            streamingText = "",
            streamingReasoning = "",
            currentTurnId = turnId,
            currentTurnSteps = emptyList(),
            videoFastLook = null,
            videoProgress = initialVideoProgress,
            turnBackendId = effectiveBackend.wireId,
            turnModelLabel = effectiveModelLabel
        )
    }

    if (detectedVideos.isNotEmpty()) {
        val vUrl = detectedVideos.first()
        scope.launch {
            val fl = withContext(Dispatchers.IO) { app.net.fastLookVideo(vUrl) }
            if (fl.ok && currentTurnGeneration(sid) == turnGen) {
                updateLive(sid) { cur ->
                    if (cur.currentTurnId != turnId || currentTurnGeneration(sid) != turnGen) return@updateLive cur
                    val nextVp = if (cur.videoProgress?.state == "running" && cur.videoProgress.pct < 35) {
                        cur.videoProgress.copy(
                            stageLabel = if (zh) "已获得快速看，正在提取字幕并本地拆解…" else "Fast-look ready; extracting captions & local frames…",
                            pct = 32,
                            stagesDone = listOf(if (zh) "识别链接与提取快速看" else "Resolved link & fast preview")
                        )
                    } else cur.videoProgress
                    cur.copy(videoFastLook = fl, videoProgress = nextVp)
                }
                if (fl.title.isNotBlank()) {
                    val cur = app.sessions.get(sid)
                    if (cur != null && (cur.title.startsWith("拆解 ·") || cur.title.startsWith("Analyze ") || cur.title.startsWith("http"))) {
                        app.sessions.update(sid) { it.copy(title = fl.title.take(28)) }
                        refreshSessions()
                    }
                }
            }
        }
    }
    LocalRunService.start(
        ctx = ctx,
        title = if (zh) "Drawork · 任务进行中" else "Drawork · Running",
        body = displayBody.take(40),
        sessionId = sid
    )

    scope.launch {
        var completedNormally = false
        try {
            val baseEffectiveEp = endpoint
            val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "en" else "zh"
            app.workspaces.beginTurnChanges(sid)
        val res = if (multiModels.size >= 2) {
            val sessSnapshot = app.sessions.get(sid)
            val kernelBlock = app.kernelConfig.buildKernelPromptBlock(lang, isSubagent = false)
            val sysMsg = mapOf(
                "role" to "system",
                "content" to "$kernelBlock\n\nYou are Drawork running natively on Android. Answer the user's request clearly and concisely."
            )
            val partialLock = Any()
            val partials = LinkedHashMap<String, String>()
            val resolvedTargets = multiModels.map { (provId, mId) ->
                val label = modelDisplayNameFor(provId, mId)
                synchronized(partialLock) { partials[label] = "" }
                Triple(provId, mId, label)
            }
            fun formatMultiPreview(): String = synchronized(partialLock) {
                partials.entries.joinToString("\n\n---\n\n") { (lbl, txt) ->
                    val body = txt.ifBlank { if (zh) "⏳ 生成中…" else "⏳ Generating…" }
                    "### $lbl\n\n$body"
                }
            }
            withContext(Dispatchers.IO) {
                val linkedRef = if (isMuseTarget) buildLinkedSessionContextMessage(sid) else null
                val baseHistory = buildMultimodalHistory(sessSnapshot?.messages ?: listOf(userMsg), targetWsId)
                val chatMsgs = listOfNotNull(sysMsg, linkedRef) + baseHistory
                val deferreds = resolvedTargets.map { (provId, mId, label) ->
                    async {
                        val mEpRes = resolveEndpointConfigFor(provId, mId)
                        if (mEpRes.isFailure) {
                            val err = mEpRes.exceptionOrNull()?.message ?: "Configuration error"
                            synchronized(partialLock) { partials[label] = "Error: $err" }
                            scope.launch {
                                updateLive(sid) { cur ->
                                    if (cur.currentTurnId != turnId || currentTurnGeneration(sid) != turnGen) cur
                                    else cur.copy(streamingText = formatMultiPreview())
                                }
                            }
                            return@async label to LlmTurnResponse(content = "", reasoning = "", toolCalls = emptyList(), error = err)
                        }
                        val mEp = mEpRes.getOrThrow()
                        val sb = StringBuilder()
                        var lastPush = 0L
                        val r = app.gateway.streamChat(
                            endpointUrl = mEp.url,
                            bearerOrKey = mEp.apiKeyOrBearer,
                            protocol = mEp.protocol,
                            modelId = mEp.modelId,
                            messages = chatMsgs,
                            tools = emptyList(),
                            effort = mEp.effort,
                            maxTokens = mEp.maxTokens,
                            deviceId = mEp.deviceId,
                            onTextDelta = { chunk ->
                                sb.append(chunk)
                                val now = System.currentTimeMillis()
                                if (now - lastPush >= 80L) {
                                    lastPush = now
                                    synchronized(partialLock) { partials[label] = sb.toString() }
                                    val snap = formatMultiPreview()
                                    scope.launch {
                                        updateLive(sid) { cur ->
                                            if (cur.currentTurnId != turnId || currentTurnGeneration(sid) != turnGen) cur
                                            else cur.copy(streamingText = snap)
                                        }
                                    }
                                }
                            },
                            onReasoningDelta = {},
                            fallbackUrl = mEp.fallbackUrl,
                            reasoningEffortMap = mEp.reasoningEffortMap,
                            cancelKey = "${sid}::multi_${provId}_${mId}"
                        )
                        if (r.usage.promptTokens > 0 || r.usage.completionTokens > 0 || r.usage.totalTokens > 0) {
                            app.budget.recordRoundSpend(activeKernelTask.id, targetWsId, mEp.modelId, r.usage)
                        }
                        val finalText = r.content.ifBlank { sb.toString() }.ifBlank {
                            if (r.error.isNotBlank()) "Error: ${r.error}" else "(Empty)"
                        }
                        synchronized(partialLock) { partials[label] = finalText }
                        val snap = formatMultiPreview()
                        scope.launch {
                            updateLive(sid) { cur ->
                                if (cur.currentTurnId != turnId || currentTurnGeneration(sid) != turnGen) cur
                                else cur.copy(streamingText = snap)
                            }
                        }
                        label to r.copy(content = finalText)
                    }
                }
                val outputs = deferreds.awaitAll()
                val combined = outputs.joinToString("\n\n---\n\n") { (lbl, out) ->
                    val body = out.content.ifBlank { if (out.error.isNotBlank()) "Error: ${out.error}" else "(Empty)" }
                    "### $lbl\n\n$body"
                }
                val totalPrompt = outputs.sumOf { it.second.usage.promptTokens }
                val totalComp = outputs.sumOf { it.second.usage.completionTokens }
                val totalCached = outputs.sumOf { it.second.usage.cachedTokens }
                val maxElapsed = outputs.maxOfOrNull { it.second.usage.elapsedMs } ?: 0L
                val minTtft = outputs.mapNotNull { it.second.usage.ttftMs.takeIf { t -> t > 0 } }.minOrNull() ?: 0L
                LlmTurnResponse(
                    content = combined,
                    reasoning = "",
                    toolCalls = emptyList(),
                    usage = LlmUsage(
                        promptTokens = totalPrompt,
                        completionTokens = totalComp,
                        cachedTokens = totalCached,
                        totalTokens = totalPrompt + totalComp,
                        ttftMs = minTtft,
                        elapsedMs = maxElapsed
                    )
                )
            }
        } else withContext(Dispatchers.IO) {
            val sess = app.sessions.get(sid)
            val history = buildMultimodalHistory(sess?.messages ?: listOf(userMsg), targetWsId)
            val effectiveEp = baseEffectiveEp
            val turnCallbacks = object : HarnessCallbacks {
                override fun currentTier() = tier
                override fun isDesktopPaired() = false
                override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) =
                    ToolOutput(false, "Desktop relay disabled", "On-device execution only.")

                override fun requestApproval(req: PendingApproval): ApprovalOutcome =
                    requestApprovalSync(sid, req)

                override fun askUserQuestion(question: String): String =
                    askUserQuestionSync(sid, question)

                override fun askUserQuestionRequest(req: com.dra.app.harness.UserQuestionRequest): com.dra.app.harness.UserQuestionResponse =
                    askUserQuestionRequestSync(sid, req)

                override fun isFreeRiskPromptEnabled(): Boolean = freeRiskPromptEnabled

                override fun ensurePreActionBackup(sessionId: String, reason: String) {
                    val root = workspaceDirForSession(sessionId)
                    app.checkpoints.savePreActionWorkspaceSnapshot(
                        snapshotId = "pre_${System.currentTimeMillis()}",
                        sessionId = sessionId,
                        workspaceId = targetWsId,
                        workspaceRoot = root
                    )
                }

                override fun onTodosUpdated(todos: List<SessionTodo>) {
                    app.sessions.update(sid) { it.copy(todos = todos) }
                    val done = todos.count { it.status == "done" }
                    val activeText = todos.firstOrNull { it.status == "doing" }?.text ?: displayBody.take(36)
                    val snapSteps = app.sessions.get(sid)?.steps.orEmpty().map { IslandStepSummary(it.title, it.done, it.ok) }
                    LocalRunService.updateProgress(
                        ctx = ctx,
                        title = if (isZh()) "Drawork · 待办 $done/${todos.size}" else "Drawork · Todos $done/${todos.size}",
                        body = activeText,
                        done = done,
                        total = todos.size,
                        badgeCount = unreadBadgeCount,
                        sessionId = sid,
                        steps = snapSteps
                    )
                    scope.launch {
                        refreshSessions()
                    }
                }

                override fun onSubagentUpdated(records: List<SubagentRecord>) {
                    scope.launch {
                        subagents = records
                        persistSubagentsToSessions(records)
                    }
                }

                override fun onProcessStep(step: ProcessStep) {
                    if (currentTurnGeneration(sid) != turnGen) return
                    val tagged = if (step.turnId.isBlank()) step.copy(turnId = turnId) else step
                    app.sessions.update(sid) { cur ->
                        val idx = cur.steps.indexOfFirst { it.id == tagged.id }
                        val next = cur.steps.toMutableList()
                        if (idx >= 0) next[idx] = tagged else next.add(tagged)
                        cur.copy(steps = next)
                    }
                    scope.launch {
                        updateLive(sid) { cur ->
                            if (cur.currentTurnId != turnId || currentTurnGeneration(sid) != turnGen) return@updateLive cur
                            val nextTurn = cur.currentTurnSteps.toMutableList()
                            val i = nextTurn.indexOfFirst { it.id == tagged.id }
                            if (i >= 0) nextTurn[i] = tagged else nextTurn.add(tagged)
                            cur.copy(currentTurnSteps = nextTurn)
                        }
                    }
                    val snapSess = app.sessions.get(sid)
                    val todos = snapSess?.todos.orEmpty()
                    val doneTodos = todos.count { it.status == "done" }
                    val turnOnlySteps = snapSess?.steps.orEmpty()
                        .filter { it.turnId == turnId }
                        .map { IslandStepSummary(it.title, it.done, it.ok) }
                    val stepCount = turnOnlySteps.size.coerceAtLeast(1)
                    val zhRun = isZh()
                    val statusTitle = if (todos.isNotEmpty()) {
                        if (zhRun) "Drawork · 待办 $doneTodos/${todos.size}" else "Drawork · Todos $doneTodos/${todos.size}"
                    } else {
                        if (zhRun) "Drawork · 本轮 ${turnOnlySteps.count { it.done }}/$stepCount" else "Drawork · Step ${turnOnlySteps.count { it.done }}/$stepCount"
                    }
                    LocalRunService.updateProgress(
                        ctx = ctx,
                        title = statusTitle,
                        body = tagged.title,
                        done = if (todos.isNotEmpty()) doneTodos else turnOnlySteps.count { it.done },
                        total = if (todos.isNotEmpty()) todos.size else stepCount,
                        badgeCount = unreadBadgeCount,
                        sessionId = sid,
                        steps = turnOnlySteps
                    )
                    scope.launch {
                        refreshSessions()
                        refreshKernelTasks()
                        gateAudits = TurnsLedger.recentGates(12)
                        refreshSandboxAudits()
                        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                        jobs = app.runtimes.listJobs()
                    }
                }

                override fun onWorkspaceFileWritten(path: String) {
                    val cleanWritten = path.trim().trimStart('/')
                    if (cleanWritten.isBlank()) return
                    scope.launch {
                        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                        if (miniBrowserOpen) {
                            val cleanTarget = miniBrowserTarget.trim().removePrefix("file://").trimStart('/')
                            val isLocalPreview = !cleanTarget.startsWith("http://", true) && !cleanTarget.startsWith("https://", true)
                            val ext = cleanWritten.substringAfterLast('.', "").lowercase()
                            val sameOrWebAsset = cleanTarget.endsWith(cleanWritten, true) ||
                                cleanWritten.endsWith(cleanTarget, true) ||
                                (isLocalPreview && ext in setOf("html", "htm", "css", "js", "svg"))
                            if (sameOrWebAsset) {
                                miniBrowserHotReloadNonce++
                            }
                        }
                    }
                }

                private val streamFlushLock = Any()
                private val pendingTextBuf = StringBuilder()
                private val pendingReasonBuf = StringBuilder()
                private val accTextBuf = StringBuilder()
                private val accReasonBuf = StringBuilder()
                private var accEstTokens = 0
                private var emittedFirstToken = false
                @Volatile
                private var flushScheduled = false
                @Volatile
                private var lastChunkClockMs = 0L
                @Volatile
                private var activeStreamGenMs = 0L

                private fun scheduleStreamFlush() {
                    val immediate: Boolean
                    synchronized(streamFlushLock) {
                        if (flushScheduled) return
                        flushScheduled = true
                        immediate = !emittedFirstToken
                    }
                    scope.launch {
                        if (!immediate) kotlinx.coroutines.delay(24)
                        val nextTxt: String?
                        val nextRsn: String?
                        val estTokSnapshot: Int
                        val genMsSnapshot: Long
                        val nowMs = System.currentTimeMillis()
                        synchronized(streamFlushLock) {
                            val txtDelta = pendingTextBuf.toString()
                            pendingTextBuf.clear()
                            val rsnDelta = pendingReasonBuf.toString()
                            pendingReasonBuf.clear()
                            flushScheduled = false
                            if (txtDelta.isNotEmpty() || rsnDelta.isNotEmpty()) {
                                emittedFirstToken = true
                                val added = if (lastChunkClockMs > 0L) (nowMs - lastChunkClockMs).coerceIn(1L, 2_500L) else 0L
                                lastChunkClockMs = nowMs
                                activeStreamGenMs += added
                                if (txtDelta.isNotEmpty()) {
                                    accTextBuf.append(txtDelta)
                                    accEstTokens += LlmGateway.estimateTokens(txtDelta)
                                }
                                if (rsnDelta.isNotEmpty()) {
                                    accReasonBuf.append(rsnDelta)
                                    accEstTokens += LlmGateway.estimateTokens(rsnDelta)
                                }
                                nextTxt = if (txtDelta.isNotEmpty()) accTextBuf.toString() else null
                                nextRsn = if (rsnDelta.isNotEmpty()) accReasonBuf.toString() else null
                                estTokSnapshot = accEstTokens
                                genMsSnapshot = activeStreamGenMs
                            } else {
                                nextTxt = null
                                nextRsn = null
                                estTokSnapshot = 0
                                genMsSnapshot = 0L
                            }
                        }
                        if (nextTxt != null || nextRsn != null) {
                            updateLive(sid) {
                                if (!it.running || it.currentTurnId != turnId || currentTurnGeneration(sid) != turnGen) {
                                    it
                                } else {
                                    val firstAt = if (it.streamFirstTokAt > 0L) it.streamFirstTokAt else nowMs
                                    it.copy(
                                        streamingText = nextTxt ?: it.streamingText,
                                        streamingReasoning = nextRsn ?: it.streamingReasoning,
                                        streamFirstTokAt = firstAt,
                                        streamEstTokens = estTokSnapshot,
                                        streamGenMs = genMsSnapshot
                                    )
                                }
                            }
                        }
                    }
                }

                override fun onStreamDelta(textChunk: String) {
                    if (textChunk.isEmpty() || currentTurnGeneration(sid) != turnGen) return
                    synchronized(streamFlushLock) { pendingTextBuf.append(textChunk) }
                    scheduleStreamFlush()
                }

                override fun onReasoningDelta(reasonChunk: String) {
                    if (reasonChunk.isEmpty() || currentTurnGeneration(sid) != turnGen) return
                    synchronized(streamFlushLock) { pendingReasonBuf.append(reasonChunk) }
                    scheduleStreamFlush()
                }

                override fun onVideoFastLook(res: VideoAnalysisResult) {
                    if (currentTurnGeneration(sid) != turnGen) return
                    scope.launch {
                        updateLive(sid) { if (it.currentTurnId == turnId && currentTurnGeneration(sid) == turnGen) it.copy(videoFastLook = res) else it }
                        if (res.ok && res.title.isNotBlank()) {
                            val cur = app.sessions.get(sid)
                            if (cur != null && (cur.title.startsWith("拆解 ·") || cur.title.startsWith("Analyze ") || cur.title.startsWith("http"))) {
                                app.sessions.update(sid) { it.copy(title = res.title.take(28)) }
                                refreshSessions()
                            }
                        }
                    }
                }

                override fun onVideoProgress(progress: VideoProgressState?) {
                    if (currentTurnGeneration(sid) != turnGen) return
                    scope.launch {
                        updateLive(sid) { if (it.currentTurnId == turnId && currentTurnGeneration(sid) == turnGen) it.copy(videoProgress = progress) else it }
                    }
                }

                override fun onMissingPermission(kind: String) {
                    if (currentTurnGeneration(sid) != turnGen) return
                    scope.launch {
                        updateLive(sid) { if (it.currentTurnId == turnId && currentTurnGeneration(sid) == turnGen) it.copy(missingPermission = kind) else it }
                    }
                }
            }
            val factLedger = ContextCompactor.buildSessionFactLedger(
                messages = sess?.messages.orEmpty(),
                fileChanges = app.workspaces.getChanges(targetWsId),
                todos = sess?.todos.orEmpty(),
                subagents = app.harness.allSubagents().filter { it.sessionId == sid }
            )
            if (useDirectExternalCli) {
                app.harness.resetAbort(sid)
                val bridge = buildBackendConversationBridge(sess?.messages.orEmpty())
                val bRes = app.backends.runTurn(
                    backendId = effectiveBackend,
                    modelId = effectiveBackendModel,
                    prompt = cleanUserPrompt,
                    conversationBridge = bridge,
                    accessTier = tier,
                    sessionId = sid,
                    turnId = turnId,
                    workspaceId = targetWsId,
                    effortLevel = effortLevel,
                    onTextDelta = { chunk -> turnCallbacks.onStreamDelta(chunk) },
                    onReasoningDelta = { rc -> turnCallbacks.onReasoningDelta(rc) },
                    onStep = { step -> turnCallbacks.onProcessStep(step) },
                    onAskUserQuestion = { req -> askUserQuestionRequestSync(sid, req) },
                    onApprovalRequest = { req -> requestApprovalSync(sid, req) }
                )
                LlmTurnResponse(
                    content = bRes.content,
                    reasoning = bRes.reasoning,
                    toolCalls = emptyList(),
                    error = bRes.error,
                    usage = if (bRes.usage.usageReported) bRes.usage.copy(elapsedMs = bRes.elapsedMs) else LlmUsage(elapsedMs = bRes.elapsedMs)
                )
            } else {
                val ctxCharBudget = (effectiveContextWindow().coerceIn(8_000, 1_000_000).toLong() * 3L)
                    .coerceIn(24_000L, 1_500_000L).toInt()
                val turnOut = app.harness.runTurn(
                    endpoint = effectiveEp,
                    history = history,
                    lang = lang,
                    cb = turnCallbacks,
                    sessionId = sid,
                    workspaceId = targetWsId,
                    goalMode = goalMode,
                    turnId = turnId,
                    sessionFactLedger = factLedger,
                    contextCharBudget = ctxCharBudget,
                    taskId = activeKernelTask.id,
                    resumeFromTask = resumeTask
                )
                turnOut
            }
        }

        // 严格校验当前会话仍属于本轮 turnId + turnGen，避免 stopTurn 后用户立刻发新轮次时旧轮次覆盖状态或抢走文件改动
        val stillCurrentTurn = liveOf(sid).currentTurnId == turnId && currentTurnGeneration(sid) == turnGen
        if (!stillCurrentTurn) {
            completedNormally = true
            refreshKernelTasks()
            return@launch
        }

        if (res.error == AgentHarness.TURN_PAUSED_SENTINEL) {
            completedNormally = true
            updateLive(sid) { cur ->
                if (cur.currentTurnId != turnId) cur
                else cur.copy(
                    running = false,
                    pausedByStop = false,
                    streamingText = "",
                    streamingReasoning = "",
                    currentTurnId = "",
                    currentTurnSteps = emptyList(),
                    pendingSteers = emptyList(),
                    streamFirstTokAt = 0L,
                    streamEstTokens = 0,
                    turnBackendId = "",
                    turnModelLabel = ""
                )
            }
            if (!anyRunning) {
                LocalRunService.stop(ctx)
                IslandOverlayService.hide(ctx)
            } else {
                LocalRunService.stopSession(ctx, sid)
            }
            refreshKernelTasks()
            drainNextQueuedSlot(sid, drainSameSession = false, drainWaitQueue = true)
            return@launch
        }

        val wasPaused = liveOf(sid).pausedByStop
        val turnStepsSnapshot = app.sessions.get(sid)?.steps.orEmpty()
            .filter { it.turnId == turnId }
            .ifEmpty { liveOf(sid).currentTurnSteps }
        val rawTurnChanges = app.workspaces.takeTurnChanges(sid)
        val savedCheckpoint = if (rawTurnChanges.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                app.checkpoints.saveFromTrackedChanges(turnId, sid, targetWsId, rawTurnChanges)
            }
        } else null
        val turnChangedFiles = rawTurnChanges.map { tc ->
            TurnFileChange(
                path = tc.path,
                op = when (tc.status) {
                    "A" -> "create"
                    "D" -> "delete"
                    else -> "modify"
                },
                adds = tc.additions,
                dels = tc.deletions,
                diffText = tc.diffText
            )
        }
        val replyText = AppState.buildFinalReplyText(
            content = res.content,
            reasoning = res.reasoning,
            error = res.error,
            wasPaused = wasPaused,
            steps = turnStepsSnapshot,
            zh = isZh()
        )
        val assistantMsg = ChatMessage(
            id = "a_${System.currentTimeMillis()}",
            role = "assistant",
            content = replyText,
            reasoning = res.reasoning,
            fileChanges = turnChangedFiles,
            steps = turnStepsSnapshot,
            checkpointId = savedCheckpoint?.id.orEmpty(),
            backendId = effectiveBackend.wireId,
            modelLabel = effectiveModelLabel
        )
        val ptsDelta = 0.0
        // Persist the finalized message BEFORE clearing streamingText so ThreadScreen swaps atomically without blank flash.
        withContext(Dispatchers.IO) {
            var ledgerTurnTokens = 0
            app.sessions.update(sid) { cur ->
                val estPrompt = res.usage.promptTokens.takeIf { it > 0 }
                    ?: LlmGateway.estimateTokens(cur.messages.joinToString("\n") { it.content })
                val ctxPrompt = res.usage.contextPromptTokens.takeIf { it > 0 } ?: estPrompt
                val estComp = res.usage.completionTokens.takeIf { it > 0 }
                    ?: (LlmGateway.estimateTokens(replyText) + LlmGateway.estimateTokens(res.reasoning)).coerceAtLeast(1)
                val turnCached = res.usage.cachedTokens.coerceIn(0, estPrompt)
                val turnGenMs = res.usage.genMs.takeIf { it > 0L }
                    ?: (res.usage.elapsedMs - res.usage.ttftMs).coerceAtLeast(1L)
                val subTok = res.usage.subagentTokens.coerceAtLeast(0)
                val nextTotalPrompt = cur.stats.totalPromptTokens + estPrompt
                val nextTotalComp = cur.stats.completionTokens + estComp
                val nextTotalCached = cur.stats.totalCachedTokens + turnCached
                val nextSubTok = cur.stats.subagentTokens + subTok
                val bucketKeyLabel = effectiveModelLabel.ifBlank { effectiveBackend.titleEn }
                val prevBuckets = cur.stats.modelBuckets.toMutableList()
                val bIdx = prevBuckets.indexOfFirst { it.modelLabel == bucketKeyLabel && it.backendId == effectiveBackend.wireId }
                val updatedBucket = if (bIdx >= 0) {
                    val b = prevBuckets[bIdx]
                    b.copy(
                        turnsCount = b.turnsCount + 1,
                        promptTokens = b.promptTokens + estPrompt,
                        completionTokens = b.completionTokens + estComp,
                        cachedTokens = b.cachedTokens + turnCached,
                        totalTokens = b.totalTokens + estPrompt + estComp,
                        lastTtftMs = res.usage.ttftMs,
                        lastGenMs = turnGenMs,
                        lastCompletionTokens = estComp,
                        usageReported = b.usageReported || res.usage.usageReported
                    )
                } else {
                    ModelUsageBucket(
                        modelLabel = bucketKeyLabel,
                        backendId = effectiveBackend.wireId,
                        turnsCount = 1,
                        promptTokens = estPrompt,
                        completionTokens = estComp,
                        cachedTokens = turnCached,
                        totalTokens = estPrompt + estComp,
                        lastTtftMs = res.usage.ttftMs,
                        lastGenMs = turnGenMs,
                        lastCompletionTokens = estComp,
                        usageReported = res.usage.usageReported
                    )
                }
                if (bIdx >= 0) prevBuckets[bIdx] = updatedBucket else prevBuckets.add(updatedBucket)
                ledgerTurnTokens = maxOf(res.usage.totalTokens, estPrompt + estComp + subTok)
                cur.copy(
                    messages = cur.messages + assistantMsg,
                    stats = cur.stats.copy(
                        promptTokens = ctxPrompt,
                        completionTokens = nextTotalComp,
                        cachedTokens = turnCached,
                        totalTokens = nextTotalPrompt + nextTotalComp + nextSubTok,
                        ttftMs = res.usage.ttftMs,
                        elapsedMs = res.usage.elapsedMs,
                        lastPointsDelta = ptsDelta,
                        turnsCount = cur.stats.turnsCount + 1,
                        lastCompletionTokens = estComp,
                        lastGenMs = turnGenMs,
                        totalPromptTokens = nextTotalPrompt,
                        totalCachedTokens = nextTotalCached,
                        lastUsageReported = res.usage.usageReported,
                        subagentTokens = nextSubTok,
                        lastBackendId = effectiveBackend.wireId,
                        lastModelLabel = bucketKeyLabel,
                        modelBuckets = prevBuckets
                    )
                )
            }
            val activityWeight = (1 + turnStepsSnapshot.size + (replyText.length / 600)).coerceIn(1, 20)
            TurnsLedger.recordDailyUsage(turnsDelta = 1, weightUnits = activityWeight, tokensDelta = ledgerTurnTokens)
            app.sessions.flushNow()
        }
        updateQuotaState.refreshLocalTrendSnapshot()
        // Atomic UI commit on Main thread: append message to snapshot + end streaming in the same frame.
        if (multiModels.size >= 2 || useDirectExternalCli) {
            app.kernelTasks.transition(
                activeKernelTask.id,
                if (res.error.isBlank()) KernelTaskState.COMPLETED else KernelTaskState.FAILED,
                error = res.error
            )
        }
        if (res.error.isBlank()) {
            app.kernelTasks.supersedePriorRecoverable(sid, exceptTaskId = activeKernelTask.id)
        }
        completedNormally = true
        refreshSessions()
        refreshKernelTasks()
        updateLive(sid) { cur ->
            if (cur.currentTurnId != turnId) cur
            else cur.copy(
                running = false,
                streamingText = "",
                streamingReasoning = "",
                currentTurnId = "",
                currentTurnSteps = emptyList(),
                pendingSteers = emptyList(),
                streamFirstTokAt = 0L,
                streamEstTokens = 0,
                streamGenMs = 0L,
                turnBackendId = "",
                turnModelLabel = ""
            )
        }
        EmergencyStopOverlay.resetFlag()
        EmergencyStopOverlay.hide(force = true)
        // Silent cross-session user profile & project memory distillation
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                MemoryAutoDistiller.distillTurn(
                    memory = app.memory,
                    userText = displayBody,
                    assistantReply = replyText,
                    changedFiles = turnChangedFiles.map { it.path },
                    workspaceName = activeWorkspace.name,
                    workspaceId = targetWsId,
                    sessionId = sid
                )
            }
            if (added > 0) memories = app.memory.all()
        }
        if (miniBrowserOpen && miniBrowserLiveSessionId == sid) {
            val touchedPreview = turnChangedFiles.any { fc ->
                val ext = fc.path.substringAfterLast('.', "").lowercase()
                ext in setOf("html", "htm", "css", "js", "svg")
            }
            if (touchedPreview) {
                miniBrowserHotReloadNonce++
            }
        }
        if (!anyRunning) {
            LocalRunService.stop(ctx)
            IslandOverlayService.hide(ctx)
        } else {
            LocalRunService.stopSession(ctx, sid)
        }
        val inCurrentChat = (currentRoute is Route.Home && currentSessionId == sid) ||
            (currentRoute as? Route.Thread)?.sessionId == sid
        val inDifferentView = !appInForeground || !inCurrentChat
        if (!wasPaused) {
            if (inDifferentView) {
                if (badgeEnabled && !appInForeground) {
                    val b = incrementUnreadBadgeSafe()
                    DynamicIslandBridge.updateLauncherBadge(ctx, b)
                }
                val isErr = res.error.isNotBlank() && res.content.isBlank()
                val title = if (isErr) (if (zh) "Drawork 任务遇到问题" else "Drawork Task Error") else (if (zh) "Drawork 任务已完成" else "Drawork Task Done")
                DynamicIslandBridge.notifyEventWithSound(
                    ctx = ctx,
                    title = title,
                    body = replyText.replace('\n', ' ').take(96),
                    sessionId = sid,
                    badgeCount = unreadBadgeCount,
                    withSound = notifSoundEnabled,
                    withBadge = badgeEnabled,
                    openTaskPanel = false,
                    notificationKey = "chat_$sid",
                    soundStyle = notifSoundStyle
                )
            } else if (notifSoundEnabled) {
                MessageSoundEngine.playChime(ctx, notifSoundStyle)
            }
        }
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        workspaceArtifacts = app.artifacts.listArtifacts(activeWorkspace.id)
        memories = app.memory.all()
        jobs = app.runtimes.listJobs()
        if (baseEffectiveEp.url.isNotBlank()) {
            upgradeTitleWithLlmIfNeeded(sid, baseEffectiveEp, text, replyText)
        }

        if (!wasPaused) {
            drainNextQueuedSlot(sid)
        }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val errDetail = t.message?.take(200)?.ifBlank { t.javaClass.simpleName } ?: t.javaClass.simpleName
            runCatching {
                app.kernelTasks.transition(activeKernelTask.id, KernelTaskState.FAILED, error = errDetail)
                refreshKernelTasks()
            }
            val errMsg = ChatMessage(
                id = "e_${System.currentTimeMillis()}",
                role = "assistant",
                content = if (zh) "⚠️ 任务中断（$errDetail），已自动释放会话状态，可点击下方「继续执行」或重试。" else "⚠️ Turn interrupted ($errDetail). Session released cleanly; tap Continue or retry.",
                backendId = effectiveBackend.wireId,
                modelLabel = effectiveModelLabel
            )
            runCatching {
                withContext(Dispatchers.IO) {
                    app.sessions.update(sid) { cur -> cur.copy(messages = cur.messages + errMsg) }
                    app.sessions.flushNow()
                }
            }
            refreshSessions()
            if (!appInForeground) {
                if (badgeEnabled) {
                    val b = incrementUnreadBadgeSafe()
                    DynamicIslandBridge.updateLauncherBadge(ctx, b)
                }
                DynamicIslandBridge.notifyEventWithSound(
                    ctx = ctx,
                    title = if (zh) "Drawork 任务异常中断" else "Drawork Task Interrupted",
                    body = errDetail.take(90),
                    sessionId = sid,
                    badgeCount = unreadBadgeCount,
                    withSound = notifSoundEnabled,
                    withBadge = badgeEnabled,
                    openTaskPanel = false,
                    notificationKey = "err_$sid",
                    soundStyle = notifSoundStyle
                )
            } else if (notifSoundEnabled) {
                MessageSoundEngine.playChime(ctx, notifSoundStyle)
            }
        } finally {
            if (currentTurnGeneration(sid) == turnGen && (!completedNormally || liveOf(sid).currentTurnId == turnId)) {
                updateLive(sid) {
                    if (it.currentTurnId == turnId || (!completedNormally && it.running)) {
                        it.copy(running = false, streamingText = "", streamingReasoning = "", currentTurnId = "", currentTurnSteps = emptyList(), turnBackendId = "", turnModelLabel = "")
                    } else it
                }
                EmergencyStopOverlay.resetFlag()
                EmergencyStopOverlay.hide()
                if (!anyRunning) {
                    LocalRunService.stop(ctx)
                    IslandOverlayService.hide(ctx)
                } else {
                    LocalRunService.stopSession(ctx, sid)
                }
                drainNextQueuedSlot(sid)
            }
        }
    }
}

internal fun AppState.drainNextQueuedSlot(
    completedSid: String,
    drainSameSession: Boolean = true,
    drainWaitQueue: Boolean = true
) {
    fun popQueuedTurn(targetSid: String): QueuedComposerTurn? {
        val turns = sessionQueuedTurns[targetSid].orEmpty()
        if (turns.isNotEmpty()) {
            val first = turns.first()
            val rest = turns.drop(1)
            if (rest.isEmpty()) {
                sessionQueuedTurns.remove(targetSid)
                sessionQueues.remove(targetSid)
            } else {
                sessionQueuedTurns[targetSid] = rest
                sessionQueues[targetSid] = rest.map { it.text.ifBlank { "[${it.attachments.size} attachment(s)]" } }
            }
            return first
        }
        val curQueue = sessionQueues[targetSid].orEmpty()
        if (curQueue.isNotEmpty()) {
            val first = curQueue.first()
            val rest = curQueue.drop(1)
            if (rest.isEmpty()) sessionQueues.remove(targetSid) else sessionQueues[targetSid] = rest
            return QueuedComposerTurn(first)
        }
        return null
    }
    if (drainSameSession && runningSessionIds.size < maxConcurrentTurns && !isSessionRunning(completedSid)) {
        val nextTurn = popQueuedTurn(completedSid)
        if (nextTurn != null) {
            sendMessage(
                completedSid,
                nextTurn.text,
                goalMode = nextTurn.goalMode,
                multiModels = nextTurn.multiModels,
                explicitAttachments = nextTurn.attachments
            )
            return
        }
    }
    if (drainWaitQueue) {
        while (runningSessionIds.size < maxConcurrentTurns && slotWaitQueue.isNotEmpty()) {
            val nextSid = slotWaitQueue.removeFirst()
            if (isSessionRunning(nextSid)) continue
            val qTurn = popQueuedTurn(nextSid)
            if (qTurn != null) {
                sendMessage(
                    nextSid,
                    qTurn.text,
                    goalMode = qTurn.goalMode,
                    multiModels = qTurn.multiModels,
                    explicitAttachments = qTurn.attachments
                )
            }
        }
    }
}
