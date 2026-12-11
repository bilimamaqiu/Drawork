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

/**
 * Navigation routes for Drawork Open (pure on-device AI Agent + BYOK models).
 */
sealed class Route {
    data class Home(val tab: Int = 0) : Route() // 0=Sessions, 1=Panel(任务面板), 2=Caps, 3=Profile(个人)
    object Tasks : Route()
    data class Thread(val sessionId: String) : Route()
    object Approval : Route()
    object Process : Route()
    object Files : Route()
    object Preview : Route()
    object Jobs : Route()
    object Agents : Route()
    object ToolList : Route()
    object Market : Route()
    object Skills : Route()
    object Mcp : Route()
    object Memory : Route()
    object Tier : Route()
    object Settings : Route()
    object About : Route()
    object Models : Route()
    object Workspaces : Route()
    object Diag : Route()
    data class GitManager(val initialSessionId: String? = null) : Route()
}

data class SessionLiveState(
    val running: Boolean = false,
    val pausedByStop: Boolean = false,
    val runStartedAt: Long = 0L,
    val streamingText: String = "",
    val streamingReasoning: String = "",
    val currentTurnId: String = "",
    val currentTurnSteps: List<ProcessStep> = emptyList(),
    val videoFastLook: VideoAnalysisResult? = null,
    val videoProgress: VideoProgressState? = null,
    val pendingApproval: PendingApproval? = null,
    val pendingQuestion: String? = null,
    val missingPermission: String? = null,
    val pendingSteers: List<String> = emptyList(),
    val streamFirstTokAt: Long = 0L,
    val streamEstTokens: Int = 0
)

data class MarketInstallState(
    val entryId: String,
    val title: String,
    val phase: String, // "resolve" | "download" | "extract" | "uninstall" | "done" | "error"
    val progress: Float?,
    val note: String,
    val error: String = ""
)

data class ComposerChip(
    val kind: String, // "goal" | "plan" | "compact" | "models" | "session" | "turn"
    val label: String,
    val value: String = ""
)

data class QueuedComposerTurn(
    val text: String,
    val goalMode: Boolean = false,
    val multiModels: List<Pair<String, String>> = emptyList()
)

class AppState(context: Context) {
    private val ctx: Context = context.applicationContext
    val app = DraApp.instance
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val uiPrefs = ctx.getSharedPreferences("dra_app_prefs", Context.MODE_PRIVATE)
    private val videoUriNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val videoUriSizes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val videoStoryboardCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>() // pathOrUri -> (storyboardRel, metaNote)
    private val undoLock = Any()

    // Navigation backstack
    val backStack = mutableStateListOf<Route>()
    val currentRoute: Route get() = backStack.lastOrNull() ?: initialRoute()
    var drawerOpen by mutableStateOf(false)
    var toastMessage by mutableStateOf<String?>(null)

    // Local BYOK model state
    var byokProviders by mutableStateOf(app.byok.listProviders())
    private val initSel = run {
        val (pid, mid) = app.byok.activeSelection()
        val matched = byokProviders.firstOrNull { it.id == pid }
        when {
            matched != null -> pid to mid.ifBlank { matched.models.firstOrNull().orEmpty() }
            else -> {
                val firstReady = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
                if (firstReady != null) {
                    firstReady.id to firstReady.models.first()
                } else {
                    "" to ""
                }
            }
        }
    }
    var activeProviderId by mutableStateOf(initSel.first)
    var activeModelId by mutableStateOf(initSel.second)
    var effortLevel by mutableStateOf(app.byok.effortLevel())
    var maxTokensOverride by mutableIntStateOf(app.byok.maxTokensOverride())
    var maxContextOverride by mutableIntStateOf(app.byok.maxContextOverride())

    // Global kernel & reply style (persisted & injected across Cloud, BYOK, Desktop-BYOK, and all Subagents)
    var replyStylePreset by mutableStateOf(app.kernelConfig.current().replyStylePreset)
        private set
    var conciseActionFirst by mutableStateOf(app.kernelConfig.current().conciseActionFirst)
        private set
    var customGlobalDirective by mutableStateOf(app.kernelConfig.current().customGlobalDirective)
        private set

    // Non-colliding right-side inspector drawers (independent of left DrawerPanel & FloatingMiniBrowserOverlay)
    var inspectingSubagentId by mutableStateOf<String?>(null)
    var inspectingJobId by mutableStateOf<String?>(null)

    // Crash recovery, WorkManager scheduled tasks, @Role templates, image doodle & share intake
    var pendingCrash by mutableStateOf<CrashSnapshot?>(CrashGuard.loadPendingCrash(ctx))
    var scheduledTasks by mutableStateOf(app.scheduler.list())
    var subagentTemplates by mutableStateOf(app.subagentTemplates.list())
    var doodleImagePath by mutableStateOf<String?>(null)
    var composerDraftOverride by mutableStateOf<String?>(null)

    // Modular isolated controllers (reduces Compose recomposition fanout & keeps AppState lean)
    val voiceState = VoiceStateController(
        app = app,
        scope = scope,
        onToast = { showToast(it) },
        onModelReadyAutoTranscribe = { autoTranscribePendingVoiceIfAny() }
    )
    val updateQuotaState = UpdateAndQuotaController(ctx = ctx, app = app, scope = scope)

    var asrModelReady: Boolean
        get() = voiceState.asrModelReady
        set(v) { voiceState.asrModelReady = v }
    val asrDownloading: Boolean get() = voiceState.asrDownloading
    val asrDownloadFraction: Float get() = voiceState.asrDownloadFraction
    val asrDownloadDoneMb: Float get() = voiceState.asrDownloadDoneMb
    val asrDownloadTotalMb: Float get() = voiceState.asrDownloadTotalMb
    val asrDownloadPhase: String get() = voiceState.asrDownloadPhase
    val asrDownloadMirror: String get() = voiceState.asrDownloadMirror
    val asrDownloadError: String get() = voiceState.asrDownloadError
    var showAsrDownloadDialog: Boolean
        get() = voiceState.showAsrDownloadDialog
        set(v) { voiceState.showAsrDownloadDialog = v }
    val playingVoiceMsgId: String? get() = voiceState.playingVoiceMsgId
    val playingVoiceProgress: Float get() = voiceState.playingVoiceProgress
    val speakingMsgId: String? get() = voiceState.speakingMsgId
    val dailyUsageBars: List<com.dra.app.harness.DailyUsageBar> get() = updateQuotaState.dailyUsageBars
    val usageTrendLoading: Boolean get() = updateQuotaState.usageTrendLoading
    private var pendingVoiceAutoTranscribe: Pair<String, String>? = null

    fun dismissPendingCrash() {
        CrashGuard.dismissPendingCrash(ctx)
        pendingCrash = null
    }

    fun copyCrashDiagnostics(snap: CrashSnapshot? = pendingCrash) {
        val text = CrashGuard.buildDiagnosticBundle(ctx, snap)
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("drawork_diag", text))
        }
        showToast("已复制完整诊断与崩溃堆栈")
    }

    fun addScheduledTask(
        title: String,
        kind: String,
        prompt: String,
        watchUrl: String = "",
        intervalMinutes: Int = 720,
        notifyAlways: Boolean = false
    ) {
        app.scheduler.addOrUpdate(title, kind, prompt, watchUrl, intervalMinutes, notifyAlways = notifyAlways)
        scheduledTasks = app.scheduler.list()
        showToast("已创建定时任务：$title（已启用 Alarm + 后台双通道保活）")
    }

    fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
            am?.canScheduleExactAlarms() == true
        }.getOrDefault(false)
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { openAppDetailsSettings() }
        } else {
            openBatteryOptimizationSettings()
        }
    }

    fun toggleScheduledTask(id: String, enabled: Boolean) {
        app.scheduler.toggle(id, enabled)
        scheduledTasks = app.scheduler.list()
    }

    fun deleteScheduledTask(id: String) {
        app.scheduler.delete(id)
        scheduledTasks = app.scheduler.list()
    }

    fun runScheduledTaskNow(id: String) {
        scope.launch {
            showToast("正在立即执行定时任务…")
            val (ok, msg) = withContext(Dispatchers.IO) { app.scheduler.executeTaskSync(id, manual = true) }
            scheduledTasks = app.scheduler.list()
            refreshSessions()
            showToast(if (ok) "执行完成：${msg.take(36)}" else msg.take(48))
        }
    }

    fun addSubagentTemplate(name: String, role: String, defaultPrompt: String) {
        app.subagentTemplates.addCustom(name, role, defaultPrompt)
        subagentTemplates = app.subagentTemplates.list()
        showToast("已保存子智能体模板 @$name")
    }

    fun deleteSubagentTemplate(id: String) {
        app.subagentTemplates.deleteCustom(id)
        subagentTemplates = app.subagentTemplates.list()
    }

    fun spawnTemplateSubagent(tpl: SubagentTemplate, userFocus: String = "", sessionId: String = currentSessionId) {
        val fullPrompt = buildString {
            if (tpl.defaultPrompt.isNotBlank()) append(tpl.defaultPrompt).append('\n')
            if (userFocus.isNotBlank()) append("本次任务重点：").append(userFocus.trim())
        }.trim().ifBlank { "请基于当前会话与工作区开展专项分析。" }
        spawnManualSubagent(role = tpl.role, prompt = fullPrompt, sessionId = sessionId, name = tpl.name)
    }

    fun persistSubagentsToSessions(records: List<SubagentRecord>) {
        val bySession = records.groupBy { it.sessionId.ifBlank { currentSessionId } }
        bySession.forEach { (sid, list) ->
            if (app.sessions.get(sid) != null) {
                app.sessions.update(sid) { cur -> cur.copy(subagents = list) }
            }
        }
        val runningSubs = records.filter { it.status == "running" }
        if (runningSubs.isNotEmpty()) {
            val lead = runningSubs.first()
            val stepSummary = runningSubs.take(3).map { s ->
                IslandStepSummary("${s.displayName} (${s.steps.size}步)", done = false, ok = true)
            }
            LocalRunService.updateProgress(
                ctx = ctx,
                title = "Drawork · ${runningSubs.size} 个子智能体执行中",
                body = "${lead.displayName}: ${lead.steps.lastOrNull()?.title ?: lead.prompt.take(36)}",
                done = records.count { it.status == "done" },
                total = records.size.coerceAtLeast(1),
                badgeCount = unreadBadgeCount,
                sessionId = lead.sessionId.ifBlank { currentSessionId },
                steps = stepSummary
            )
        }
    }

    fun adoptSubagentToThread(subId: String, continueWithAi: Boolean = false) {
        val sub = app.harness.getSubagent(subId) ?: subagents.firstOrNull { it.id == subId } ?: return
        if (sub.output.isBlank()) {
            showToast("该子智能体暂无可采纳的输出")
            return
        }
        val sid = sub.sessionId.takeIf { it.isNotBlank() && app.sessions.get(it) != null } ?: currentSessionId
        val adoptedContent = buildString {
            append("### 已采纳子智能体「").append(sub.displayName).append("」结论\n\n")
            append(sub.output.trim())
        }
        if (continueWithAi) {
            closeInspectorDrawers()
            queueOrSendMessage(sid, "请基于子智能体「${sub.displayName}」的以下调研/执行结果继续推进下一步：\n\n${sub.output.take(3500)}")
        } else {
            val msg = ChatMessage(
                id = "sub_adopt_${System.currentTimeMillis()}",
                role = "assistant",
                content = adoptedContent,
                steps = sub.steps
            )
            app.sessions.update(sid) { cur -> cur.copy(messages = cur.messages + msg) }
            refreshSessions()
            closeInspectorDrawers()
            showToast("已将「${sub.displayName}」结论采纳到主对话")
        }
    }

    fun recallAndEditUserMessage(sessionId: String, msgIdx: Int): String? {
        if (isSessionRunning(sessionId)) {
            showToast("请先停止当前回复后再撤回重编")
            return null
        }
        val s = app.sessions.get(sessionId) ?: return null
        if (msgIdx !in s.messages.indices || s.messages[msgIdx].role != "user") return null
        val original = s.messages[msgIdx].content
        val cleanText = com.dra.app.ui.kit.parseUserPromptParts(original).body.ifBlank { original }
        app.sessions.update(sessionId) { cur -> cur.copy(messages = cur.messages.take(msgIdx)) }
        refreshSessions()
        composerDraftOverride = cleanText
        showToast("已撤回到输入框，修改后可直接重发")
        return cleanText
    }

    fun saveDoodledBitmap(relPath: String, bmp: Bitmap) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val bos = java.io.ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                app.workspaces.nodeFor(relPath)?.putBytes(bos.toByteArray(), append = false) == true
            }
            doodleImagePath = null
            if (ok) {
                showToast("已保存圈选标注，发送即可让 AI 精准识别")
            } else {
                showToast("保存标注失败")
            }
        }
    }

    fun handleIncomingShare(sharedText: String?, sharedUris: List<Uri>) {
        val text = sharedText?.trim().orEmpty()
        if (text.isBlank() && sharedUris.isEmpty()) return
        val s = createNewSession(openThread = true)
        if (sharedUris.isNotEmpty()) {
            sharedUris.take(6).forEach { uri -> importFileToWorkspaceAndKb(uri, attachToComposer = true) }
        }
        val videoUrls = HarnessCore.extractVideoUrls(text)
        val hasHttp = text.contains("http://", true) || text.contains("https://", true)
        when {
            videoUrls.isNotEmpty() -> {
                val prompt = "请深度拆解我分享过来的这条视频（提取画面与核心干货）：\n${videoUrls.first()}"
                showToast("已接收视频分享，正在自动拆解…")
                queueOrSendMessage(s.id, prompt)
            }
            hasHttp -> {
                val prompt = "请抓取并总结我分享的网页核心内容：\n$text"
                composerDraftOverride = prompt
                showToast("已接收网页分享，点击发送或直接补充要求")
            }
            text.isNotBlank() -> {
                composerDraftOverride = text
                showToast("已接收文本分享到新会话")
            }
            else -> {
                showToast("已导入 ${sharedUris.size} 个分享文件到待发附件")
            }
        }
    }

    fun emergencyStopAllAutomation() {
        EmergencyStopOverlay.emergencyFlag.set(true)
        EmergencyStopOverlay.hide()
        runningSessionIds.toList().forEach { stopTurn(it) }
        subagents.filter { it.status == "running" }.forEach { app.harness.abortSubagent(it.id) }
        app.harness.abort(null)
        subagents = app.harness.allSubagents()
        showToast("已触发急停：停止全部 AI 手机操控与执行")
    }

    fun refreshOfflineAsrState() = voiceState.refreshAsrState()
    fun startOfflineAsrDownload() = voiceState.startAsrDownload()
    fun cancelOfflineAsrDownload() = voiceState.cancelAsrDownload()
    fun clearOfflineAsrModel() = voiceState.clearAsrModel()
    fun togglePlayVoiceMessage(msgId: String, audioPath: String) = voiceState.togglePlayVoiceMessage(msgId, audioPath)
    fun toggleSpeakMessage(msgId: String, rawText: String, zh: Boolean) = voiceState.toggleSpeakMessage(msgId, rawText, zh)
    fun refresh7DayUsageTrend() = updateQuotaState.refresh7DayTrend()

    fun fuzzySearchWorkspaceFiles(query: String, limit: Int = 10): List<String> {
        val all = app.workspaces.listRelativeFiles(activeWorkspace.id, maxFiles = 200)
        return WorkspaceManager.fuzzyFilterFiles(all, query, limit)
    }

    fun hasTurnCheckpoint(checkpointId: String): Boolean = app.checkpoints.hasActive(checkpointId)

    fun rollbackTurnCheckpoint(sessionId: String, msgId: String, checkpointId: String) {
        if (isSessionRunning(sessionId)) {
            showToast("请先停止当前轮次后再回滚文件")
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                app.checkpoints.rollback(checkpointId, app.workspaces)
            }
            res.onSuccess { count ->
                app.sessions.update(sessionId) { cur ->
                    cur.copy(messages = cur.messages.map { m ->
                        if (m.id == msgId) m.copy(checkpointRolledBack = true) else m
                    })
                }
                refreshSessions()
                fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                showToast("已回滚本轮 $count 个文件改动")
            }.onFailure { err ->
                showToast(err.message ?: "回滚文件失败")
            }
        }
    }

    fun steerActiveTurn(sessionId: String, rawInstruction: String): Boolean {
        val clean = rawInstruction.trim()
        if (clean.isBlank() || !isSessionRunning(sessionId)) return false
        val ok = app.harness.steerSession(sessionId, clean)
        if (ok) {
            updateLive(sessionId) { cur ->
                cur.copy(pendingSteers = (cur.pendingSteers + clean).takeLast(4))
            }
            showToast("⚡ 已中途插话，本步完成后立即切入调整")
        }
        return ok
    }

    /**
     * Persists a recorded voice clip as an immediately playable voice message bubble,
     * runs offline on-device sherpa-onnx SenseVoice transcription, and dispatches the AI reply.
     */
    fun sendVoiceMessage(sessionId: String, clip: com.dra.app.ui.kit.RecordedVoiceClip) {
        if (clip.wavBytes.size <= 44) {
            showToast("说话时间太短，请按住说话后再松开")
            return
        }
        val sid = sessionId
        EmergencyStopOverlay.resetFlag()
        rememberLastSession(sid)

        val attaches = pendingAttachments.toList()
        pendingAttachments.clear()
        val sessCur = app.sessions.get(sid)
        val reservesList = sessCur?.reserves.orEmpty()
        val relPath = app.voiceStorage.saveWav(clip.wavBytes)
        val ready = app.offlineAsr.isModelReady()
        asrModelReady = ready

        val msgId = "m_${System.currentTimeMillis()}"
        val placeholderBody = "[语音消息 ${clip.durationSec}″]"
        val initialContent = buildString {
            append(placeholderBody)
            if (attaches.isNotEmpty()) {
                append("\n\n[Attached files: ").append(attaches.joinToString(", ")).append("]")
            }
            if (reservesList.isNotEmpty()) {
                append("\n[Working reserves in workspace: ").append(reservesList.joinToString(", ")).append("]")
            }
        }
        val userMsg = ChatMessage(
            id = msgId,
            role = "user",
            content = initialContent,
            audioPath = relPath,
            audioDurationSec = clip.durationSec,
            audioTranscript = "",
            audioWaveform = clip.waveform,
            audioStatus = if (ready) "transcribing" else "need_model"
        )
        app.sessions.update(sid) { cur ->
            val newTitle = if (cur.messages.isEmpty()) "语音对话" else cur.title
            val wsId = if (cur.messages.isEmpty()) activeWorkspace.id else cur.workspaceId
            val nextMode = if (cur.mode == "muse") "muse" else "local"
            cur.copy(title = newTitle, mode = nextMode, workspaceId = wsId, messages = cur.messages + userMsg)
        }
        refreshSessions()

        if (!ready) {
            pendingVoiceAutoTranscribe = sid to msgId
            if (!asrDownloading) {
                showAsrDownloadDialog = true
            } else {
                showToast("语音已发出并可播放，模型下载完成后将自动转文字回复")
            }
            return
        }

        transcribeVoiceMessageAndDispatch(sid, msgId, clip.wavBytes, attaches, reservesList)
    }

    fun retranscribeVoiceMessage(sessionId: String, msgId: String) {
        val sess = app.sessions.get(sessionId) ?: return
        val msg = sess.messages.firstOrNull { it.id == msgId } ?: return
        if (!msg.isVoiceMessage) return
        val ready = app.offlineAsr.isModelReady()
        asrModelReady = ready
        if (!ready) {
            pendingVoiceAutoTranscribe = sessionId to msgId
            showAsrDownloadDialog = true
            return
        }
        val wavBytes = app.voiceStorage.readBytes(msg.audioPath)
        if (wavBytes == null || wavBytes.size <= 44) {
            showToast("语音文件不存在，无法重新识别")
            return
        }
        val parsed = com.dra.app.ui.kit.parseUserPromptParts(msg.content)
        app.sessions.update(sessionId) { cur ->
            cur.copy(messages = cur.messages.map { m ->
                if (m.id == msgId) m.copy(audioStatus = "transcribing") else m
            })
        }
        refreshSessions()
        transcribeVoiceMessageAndDispatch(sessionId, msgId, wavBytes, parsed.attachedFiles, parsed.reserves)
    }

    private fun autoTranscribePendingVoiceIfAny() {
        val pending = pendingVoiceAutoTranscribe ?: return
        pendingVoiceAutoTranscribe = null
        retranscribeVoiceMessage(pending.first, pending.second)
    }

    private fun transcribeVoiceMessageAndDispatch(
        sid: String,
        msgId: String,
        wavBytes: ByteArray,
        attaches: List<String>,
        reservesList: List<String>
    ) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                app.offlineAsr.transcribeWavBytes(wavBytes)
            }
            res.onSuccess { spoken ->
                val clean = spoken.trim()
                if (clean.isBlank()) {
                    app.sessions.update(sid) { cur ->
                        cur.copy(messages = cur.messages.map { m ->
                            if (m.id == msgId) m.copy(audioStatus = "empty") else m
                        })
                    }
                    refreshSessions()
                    showToast("未检测到清晰人声，可点语音重放或重新识别")
                    return@onSuccess
                }
                val finalPrompt = buildString {
                    append(clean)
                    if (attaches.isNotEmpty()) {
                        append("\n\n[Attached files: ").append(attaches.joinToString(", ")).append("]")
                    }
                    if (reservesList.isNotEmpty()) {
                        append("\n[Working reserves in workspace: ").append(reservesList.joinToString(", ")).append("]")
                    }
                }
                var isLatestUserTurn = false
                app.sessions.update(sid) { cur ->
                    val nextMsgs = cur.messages.map { m ->
                        if (m.id == msgId) {
                            m.copy(content = finalPrompt, audioTranscript = clean, audioStatus = "ready")
                        } else m
                    }
                    isLatestUserTurn = nextMsgs.lastOrNull()?.id == msgId
                    val nextTitle = if (cur.title == "语音对话" || cur.title == "New Session" || cur.title == "New Local Session") {
                        cleanImmediateTitle(clean)
                    } else cur.title
                    cur.copy(title = nextTitle, messages = nextMsgs)
                }
                refreshSessions()
                if (isLatestUserTurn) {
                    if (isSessionRunning(sid) || runningSessionIds.size >= maxConcurrentTurns) {
                        val curTurns = sessionQueuedTurns[sid].orEmpty() + QueuedComposerTurn(clean)
                        sessionQueuedTurns[sid] = curTurns
                        sessionQueues[sid] = curTurns.map { it.text }
                        if (runningSessionIds.size >= maxConcurrentTurns && !slotWaitQueue.contains(sid)) {
                            slotWaitQueue.addLast(sid)
                        }
                        showToast("语音已转写，已排入下一轮回复")
                    } else {
                        sendMessage(sid, rawText = finalPrompt, existingUserMsgId = msgId)
                    }
                }
            }.onFailure { err ->
                app.sessions.update(sid) { cur ->
                    cur.copy(messages = cur.messages.map { m ->
                        if (m.id == msgId) m.copy(audioStatus = "error") else m
                    })
                }
                refreshSessions()
                showToast("离线语音识别失败：${err.message ?: "请重试"}")
            }
        }
    }

    fun updateReplyStylePreset(preset: String) {
        val norm = GlobalKernelSettings.normalizeStyle(preset)
        replyStylePreset = norm
        app.kernelConfig.setReplyStylePreset(norm)
    }

    fun updateConciseActionFirst(enabled: Boolean) {
        conciseActionFirst = enabled
        app.kernelConfig.setConciseActionFirst(enabled)
    }

    fun updateCustomGlobalDirective(text: String) {
        customGlobalDirective = text.trim()
        app.kernelConfig.setCustomGlobalDirective(text)
    }

    fun openSubagentDrawer(id: String) {
        inspectingJobId = null
        inspectingSubagentId = id
        subagents = app.harness.allSubagents()
    }

    fun openBgJobDrawer(id: String) {
        inspectingSubagentId = null
        inspectingJobId = id
        jobs = app.runtimes.listJobs()
    }

    fun closeInspectorDrawers() {
        inspectingSubagentId = null
        inspectingJobId = null
    }

    fun readBgJobOutput(id: String): String {
        val job = app.runtimes.listJobs().firstOrNull { it.id == id } ?: return ""
        return synchronized(job.output) { job.output.toString() }
    }

    // Sessions & per-session concurrent streaming state
    var sessions by mutableStateOf(app.sessions.all())
    var currentSessionId by mutableStateOf(sessions.firstOrNull { it.mode != "muse" }?.id ?: sessions.firstOrNull()?.id ?: "sess_welcome")
    var activeMuseSessionId by mutableStateOf(uiPrefs.getString("last_muse_session_id", "").orEmpty())
    val museLinkedSourceMap = mutableStateMapOf<String, String>()
    var museOnboardingDone by mutableStateOf(uiPrefs.getBoolean("muse_onboarding_done", false))
    var sessionWorkspaceScope by mutableStateOf(uiPrefs.getString("sess_ws_scope", "all") ?: "all") // "current" | "all"
    var sessionSortBy by mutableStateOf(uiPrefs.getString("sess_sort", "smart") ?: "smart") // "smart" | "recent" | "title"
    val liveStates = mutableStateMapOf<String, SessionLiveState>()
    private val approvalDeferreds = ConcurrentHashMap<String, CompletableDeferred<ApprovalOutcome>>()
    private val questionDeferreds = ConcurrentHashMap<String, CompletableDeferred<String>>()

    fun liveOf(sessionId: String): SessionLiveState = liveStates[sessionId] ?: SessionLiveState()
    fun isSessionRunning(sessionId: String): Boolean = liveStates[sessionId]?.running == true
    val runningSessionIds: Set<String> get() = liveStates.filterValues { it.running }.keys
    val anyRunning: Boolean get() = liveStates.values.any { it.running }

    private fun updateLive(sessionId: String, fn: (SessionLiveState) -> SessionLiveState) {
        liveStates[sessionId] = fn(liveStates[sessionId] ?: SessionLiveState())
    }

    val running: Boolean get() = isSessionRunning(currentSessionId)
    val pausedByStop: Boolean get() = liveOf(currentSessionId).pausedByStop
    val runStartedAt: Long get() = liveOf(currentSessionId).runStartedAt
    val streamingText: String get() = liveOf(currentSessionId).streamingText
    val streamingReasoning: String get() = liveOf(currentSessionId).streamingReasoning
    var showProcessInline by mutableStateOf(uiPrefs.getBoolean("show_process_inline", true))
    var showThinkingInline by mutableStateOf(uiPrefs.getBoolean("show_thinking_inline", false))
    val pendingAttachments = mutableStateListOf<String>()
    val composerChipsMap = mutableStateMapOf<String, List<ComposerChip>>()
    val sessionQueues = mutableStateMapOf<String, List<String>>()
    private val sessionQueuedTurns = mutableStateMapOf<String, List<QueuedComposerTurn>>()
    private val slotWaitQueue = ArrayDeque<String>()
    var maxConcurrentTurns by mutableIntStateOf(uiPrefs.getInt("max_conc_turns", 4).coerceIn(1, 6))

    fun queuedFor(sessionId: String = currentSessionId): List<String> = sessionQueues[sessionId].orEmpty()

    fun setMaxConcurrentTurnsLimit(limit: Int) {
        val clamped = limit.coerceIn(1, 6)
        maxConcurrentTurns = clamped
        uiPrefs.edit().putInt("max_conc_turns", clamped).apply()
    }
    var devicePerms by mutableStateOf(app.phoneControl.permissionStatus())
    val activeVideoFastLook: VideoAnalysisResult? get() = liveOf(currentSessionId).videoFastLook
    val activeVideoProgress: VideoProgressState? get() = liveOf(currentSessionId).videoProgress
    val pendingApproval: PendingApproval?
        get() = liveOf(currentSessionId).pendingApproval ?: liveStates.values.firstNotNullOfOrNull { it.pendingApproval }
    val pendingApprovalSessionId: String?
        get() = liveStates.entries.firstOrNull { it.value.pendingApproval != null }?.key
    val pendingQuestion: String?
        get() = liveOf(currentSessionId).pendingQuestion ?: liveStates.values.firstNotNullOfOrNull { it.pendingQuestion }
    val pendingQuestionSessionId: String?
        get() = liveStates.entries.firstOrNull { it.value.pendingQuestion != null }?.key

    // Local Harness live states
    var tier by mutableStateOf(AccessTier.normalize(uiPrefs.getString("tier", AccessTier.GUARDED)))
    var workspaces by mutableStateOf(app.workspaces.listWorkspaces())
    var activeWorkspace by mutableStateOf(app.workspaces.activeInfo())
    var fileChanges by mutableStateOf(app.workspaces.getChanges(activeWorkspace.id))
    var jobs by mutableStateOf(app.runtimes.listJobs())
    var subagents by mutableStateOf(app.harness.allSubagents())
    var skills by mutableStateOf(app.skills.list())
    var mcpServers by mutableStateOf(app.mcp.allStates())
    var memories by mutableStateOf(app.memory.all())
    var kbDocs by mutableStateOf(app.memory.allKbDocs())
    var spaces by mutableStateOf(app.spaces.list())
    var gateAudits by mutableStateOf(TurnsLedger.recentGates(12))
    var avatarMode by mutableStateOf(app.avatarStore.avatarMode())
    var effectiveAvatarMode by mutableStateOf(app.avatarStore.effectiveMode())
    var avatarBitmap by mutableStateOf<Bitmap?>(app.avatarStore.loadCustomBitmap())
    var hasCustomAvatar by mutableStateOf(app.avatarStore.hasCustomAvatar())
    var notifSoundEnabled by mutableStateOf(app.avatarStore.soundEnabled())
    var notifSoundStyle by mutableStateOf(app.avatarStore.soundStyle())
    var badgeEnabled by mutableStateOf(app.avatarStore.badgeEnabled())
    var floatingIslandEnabled by mutableStateOf(app.avatarStore.floatingIslandEnabled())
    var agentName by mutableStateOf(app.avatarStore.agentName())
    var agentRole by mutableStateOf(app.avatarStore.agentRole())
    var agentTone by mutableStateOf(app.avatarStore.agentTone())
    var agentCustomPersona by mutableStateOf(app.avatarStore.agentCustomPersona())
    var unreadBadgeCount by mutableIntStateOf(0)
    var appInForeground by mutableStateOf(true)
    var diagReport by mutableStateOf<EngineRuntimes.DiagReport?>(null)
    private val proxyPrefs = app.getSharedPreferences("dra_net_proxy", Context.MODE_PRIVATE)
    var proxyMode by mutableStateOf(proxyPrefs.getString("mode", "auto").orEmpty().ifBlank { "auto" })
    var proxyHost by mutableStateOf(proxyPrefs.getString("host", "").orEmpty())
    var proxyPort by mutableIntStateOf(proxyPrefs.getInt("port", 7890))
    var activeProxyLabel by mutableStateOf("")
    var diagBusy by mutableStateOf(false)

    // Preview WebView target
    var previewTarget by mutableStateOf("")
    var previewPickedElement by mutableStateOf("")
    var filesInitialTab by mutableStateOf("changes")
    var filesInitialRelPath by mutableStateOf("")
    var miniBrowserOpen by mutableStateOf(false)
    var miniBrowserMinimized by mutableStateOf(false)
    var miniBrowserTarget by mutableStateOf("")
    var miniBrowserTitle by mutableStateOf("")
    var miniBrowserNonce by mutableIntStateOf(0)
    var miniBrowserWidthFrac by mutableStateOf(uiPrefs.getFloat("mini_w_frac", 0.94f).coerceIn(0.55f, 1.0f))
    var miniBrowserHeightDp by mutableStateOf(uiPrefs.getFloat("mini_h_dp", 440f).coerceIn(240f, 820f))
    var miniBrowserPreset by mutableStateOf(uiPrefs.getString("mini_preset", "medium").orEmpty().ifBlank { "medium" })
    var miniBrowserInspectMode by mutableStateOf(false)
    var miniBrowserLiveSessionId by mutableStateOf("")
    var miniBrowserLiveEditActive by mutableStateOf(false)
    var miniBrowserHotReloadNonce by mutableIntStateOf(0)
    var miniBrowserHighlightSelector by mutableStateOf("")
    var miniBrowserUndoVersion by mutableIntStateOf(0)
    private val miniBrowserUndoStacks = LinkedHashMap<String, ArrayDeque<String>>()

    var autoAdaptEnv by mutableStateOf(uiPrefs.getBoolean("auto_adapt_env", true))
    var adaptiveShellTimeoutSec by mutableIntStateOf(uiPrefs.getInt("adapt_shell_sec", 20).coerceIn(5, 120))
    var adaptiveScriptTimeoutSec by mutableIntStateOf(uiPrefs.getInt("adapt_script_sec", 35).coerceIn(10, 180))
    var showPermPipelineModal by mutableStateOf(false)
    var permPipelineActive by mutableStateOf(false)
    private var permPipelineLastKey: String = ""
    var marketNonce by mutableIntStateOf(0)
    val marketInstalling = mutableStateMapOf<String, MarketInstallState>()
    var showAttachmentSheet by mutableStateOf(false)
    var imagePreviewPath by mutableStateOf<String?>(null)

    init {
        val landingId = resolveLandingSessionId()
        rememberLastSession(landingId, syncWorkspace = true)
        backStack.add(Route.Home(0))
        DraAccessibilityService.onConnectionChanged = {
            scope.launch { refreshDevicePerms() }
        }
        DynamicIslandBridge.onStopCallback = {
            scope.launch {
                runningSessionIds.toList().forEach { stopTurn(it) }
                IslandOverlayService.hide(ctx)
            }
        }
        EmergencyStopOverlay.onEmergencyStop = {
            scope.launch { emergencyStopAllAutomation() }
        }
        app.phoneControl.onOpenFloatingBrowser = { url, title ->
            scope.launch(Dispatchers.Main) {
                openMiniBrowser(url, title)
            }
        }
        scope.launch {
            val recOut = withContext(Dispatchers.IO) {
                EngineRuntimes.activeShellTimeoutMs = adaptiveShellTimeoutSec * 1000L
                EngineRuntimes.activeScriptTimeoutMs = adaptiveScriptTimeoutSec * 1000L
                val dev = app.runtimes.probeDeviceProfile()
                val rec = EngineRuntimes.computeAdaptiveEnvProfile(dev)
                if (autoAdaptEnv) {
                    EngineRuntimes.applyAdaptiveEnv(rec)
                }
                app.mcp.connectEnabledServers()
                rec
            }
            if (autoAdaptEnv) {
                maxConcurrentTurns = recOut.recommendedConcurrency.coerceIn(1, 6)
                adaptiveShellTimeoutSec = (recOut.shellTimeoutMs / 1000L).toInt()
                adaptiveScriptTimeoutSec = (recOut.scriptTimeoutMs / 1000L).toInt()
            }
            mcpServers = app.mcp.allStates()
        }
    }

    private fun initialRoute(): Route = Route.Thread(resolveLandingSessionId())

    private fun resolveLandingSessionId(): String {
        val activeSessions = filterChatTabSessions(sessions)
        val savedId = uiPrefs.getString("last_session_id", "").orEmpty()
        if (savedId.isNotBlank() && activeSessions.any { it.id == savedId }) return savedId
        return activeSessions.maxByOrNull { it.updatedAt }?.id
            ?: sessions.firstOrNull { it.mode != "muse" }?.id
            ?: "sess_welcome"
    }

    private fun rememberLastSession(id: String, syncWorkspace: Boolean = false) {
        val sess = app.sessions.get(id)
        if (sess?.mode == "muse") {
            activeMuseSessionId = id
            uiPrefs.edit().putString("last_muse_session_id", id).apply()
            return
        }
        currentSessionId = id
        uiPrefs.edit().putString("last_session_id", id).apply()
        if (syncWorkspace) {
            if (sess != null && sess.messages.isNotEmpty() && sess.workspaceId.isNotBlank()) {
                val exists = app.workspaces.listWorkspaces().any { it.id == sess.workspaceId }
                if (exists && sess.workspaceId != activeWorkspace.id) {
                    app.workspaces.setActiveWorkspace(sess.workspaceId)
                    activeWorkspace = app.workspaces.activeInfo()
                    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                }
            }
        }
    }

    private fun landOnLastSession() {
        val landingId = resolveLandingSessionId()
        rememberLastSession(landingId, syncWorkspace = true)
        drawerOpen = false
        backStack.clear()
        backStack.add(Route.Home(0))
    }

    fun showToast(msg: String) {
        toastMessage = msg
    }

    fun navigate(r: Route) {
        drawerOpen = false
        if (r is Route.Home) {
            backStack.clear()
            backStack.add(r)
        } else if (backStack.lastOrNull() != r) {
            backStack.add(r)
        }
    }

    fun popBack(): Boolean {
        if (drawerOpen) { drawerOpen = false; return true }
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
            return true
        }
        return false
    }

    // ── Local Model Effort & Version Info ─────────────────────────────────────
    fun effectiveCloudEffort(): String {
        val prov = activeByokProvider()
        val cfg = prov?.configFor(activeModelId)
        val cur = effortLevel.trim().lowercase()
        if (cfg != null && cfg.reasoningOn && cfg.reasoningEfforts.isNotEmpty()) {
            return if (cur in cfg.reasoningEfforts.keys) cur
            else cfg.reasoningEfforts.keys.firstOrNull { it != "off" } ?: "off"
        }
        return if (cur in setOf("off", "minimal", "low", "medium", "high", "xhigh", "max")) cur else "off"
    }

    fun activeEffortOptions(): List<String> {
        val cfg = activeByokProvider()?.configFor(activeModelId)
        if (cfg != null && cfg.reasoningOn && cfg.reasoningEfforts.isNotEmpty()) {
            return ModelCap.BYOK_EFFORT_KEYS.filter { it in cfg.reasoningEfforts.keys }
        }
        return listOf("off", "low", "medium", "high")
    }

    fun cycleMobileEffort(): String {
        val opts = activeEffortOptions().ifEmpty { listOf("off", "low", "medium", "high") }
        val cur = effectiveCloudEffort()
        val idx = opts.indexOf(cur)
        val next = opts[(idx + 1) % opts.size]
        saveEffort(next)
        return next
    }

    fun localVersionName(): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
            .getOrNull()
            .orEmpty()
            .ifBlank { "0.2.1" }

    // ── Sessions ──────────────────────────────────────────────────────────────
    fun currentSession(): SessionEntry =
        sessions.firstOrNull { it.id == currentSessionId }
            ?: sessions.firstOrNull()
            ?: createNewSession(openThread = false)

    fun refreshSessions() {
        sessions = app.sessions.all()
    }

    fun openSession(id: String) {
        rememberLastSession(id, syncWorkspace = true)
        navigate(Route.Home(0))
    }

    fun updateSessionWorkspaceScope(scopeVal: String) {
        sessionWorkspaceScope = if (scopeVal == "current") "current" else "all"
        uiPrefs.edit().putString("sess_ws_scope", sessionWorkspaceScope).apply()
    }

    fun updateSessionSortMode(sortVal: String) {
        sessionSortBy = sortVal
        uiPrefs.edit().putString("sess_sort", sortVal).apply()
    }

    fun createNewSession(openThread: Boolean = true): SessionEntry {
        val defTitle = if (com.dra.app.ui.S.lang(ctx) == "en") "New Session" else "新会话"
        val s = app.sessions.create(
            title = defTitle,
            mode = "local",
            workspaceId = activeWorkspace.id
        )
        refreshSessions()
        rememberLastSession(s.id)
        if (openThread) navigate(Route.Home(0))
        return s
    }

    fun togglePinSession(id: String) {
        app.sessions.update(id) { it.copy(pinned = !it.pinned) }
        refreshSessions()
    }

    fun renameSession(id: String, title: String) {
        if (title.isBlank()) return
        app.sessions.update(id) { it.copy(title = title.trim()) }
        refreshSessions()
    }

    fun forkSession(id: String) {
        val forked = app.sessions.fork(id) ?: return
        refreshSessions()
        rememberLastSession(forked.id)
        navigate(Route.Home(0))
    }

    fun archiveSession(id: String) {
        app.sessions.update(id) { it.copy(archived = true) }
        refreshSessions()
        if (sessions.isEmpty()) {
            createNewSession(openThread = false)
        } else if (currentSessionId == id) {
            rememberLastSession(sessions.first().id)
        }
    }

    fun deleteSession(id: String) {
        app.sessions.deleteIds(setOf(id))
        refreshSessions()
        if (sessions.isEmpty()) {
            createNewSession(openThread = false)
        } else if (currentSessionId == id) {
            rememberLastSession(sessions.first().id)
        }
    }

    // ── Local Agent Harness Turn Execution (BYOK Only) ───────────────────────
    private fun resolveEndpointConfig(): Result<LlmEndpointConfig> {
        val pid = activeProviderId.trim()
        val mid = activeModelId.trim()
        val primary = resolveEndpointConfigFor(pid, mid)
        if (primary.isSuccess) return primary
        // Fallback cleanly to first ready BYOK provider if saved provider was removed
        val fallbackProv = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
        if (fallbackProv != null) {
            return resolveEndpointConfigFor(fallbackProv.id, fallbackProv.models.first())
        }
        return primary
    }

    private fun resolveEndpointConfigFor(providerId: String, modelId: String): Result<LlmEndpointConfig> {
        val pid = providerId.trim()
        if (pid.isBlank()) {
            val firstReady = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
                ?: return Result.failure(IllegalStateException("请先在「设置 -> 模型与 API 导入」中添加你的 API Key 与模型。"))
            return resolveEndpointConfigFor(firstReady.id, modelId.ifBlank { firstReady.models.first() })
        }
        val p = byokProviders.firstOrNull { it.id == pid }
            ?: return Result.failure(IllegalStateException("未找到已配置的模型提供商 '$pid'，请重新选择或导入 API。"))
        val model = modelId.ifBlank { p.models.firstOrNull().orEmpty() }
        if (model.isBlank()) return Result.failure(IllegalStateException("请为 ${p.displayName} 选择或添加至少一个模型 ID。"))
        val url = ByokStore.normBase(p.baseUrl) + when (p.apiProtocol) {
            "anthropic-messages" -> ""
            "openai-responses" -> ""
            else -> "/chat/completions"
        }
        val cfg = p.configFor(model)
        val (_, effMaxTok) = p.effectiveLimits(model)
        val finalMaxTok = when {
            maxTokensOverride > 0 -> maxTokensOverride
            effMaxTok < 0 -> 0
            else -> effMaxTok
        }
        return Result.success(LlmEndpointConfig(
            url = url,
            fallbackUrl = "",
            apiKeyOrBearer = p.apiKey,
            protocol = p.apiProtocol,
            modelId = model,
            effort = effectiveCloudEffort(),
            maxTokens = finalMaxTok,
            deviceId = "open",
            reasoningEffortMap = if (cfg.reasoningOn) cfg.reasoningEfforts else emptyMap()
        ))
    }

    fun modelDisplayNameFor(providerId: String, modelId: String): String {
        val p = byokProviders.firstOrNull { it.id == providerId }
        val cfg = p?.configFor(modelId)
        return cfg?.name?.takeIf { it.isNotBlank() } ?: modelId.ifBlank { p?.displayName ?: providerId }
    }

    fun effectiveContextWindow(): Int {
        if (maxContextOverride > 0) return maxContextOverride
        val p = activeByokProvider()
        if (p != null) {
            val m = activeModelId.ifBlank { p.models.firstOrNull().orEmpty() }
            val (ctxWin, _) = p.effectiveLimits(m)
            if (ctxWin > 0) return ctxWin
        }
        return 128_000
    }

    fun activeModelSupportsVision(): Boolean {
        val p = activeByokProvider()
        val mId = activeModelId.ifBlank { p?.models?.firstOrNull().orEmpty() }
        if (mId.isBlank()) return true
        return p?.supportsVision(mId) ?: ModelCap.inferVisionSupport(mId, explicitVision = null)
    }

    fun hasReadyByokProvider(): Boolean =
        byokProviders.any { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }

    fun isUsingPersonalByok(): Boolean =
        activeProviderId.isNotBlank() && byokProviders.any { it.id == activeProviderId }

    fun activeByokProvider(): ByokProvider? =
        byokProviders.firstOrNull { it.id == activeProviderId }
            ?: byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }

    fun selectByokModel(providerId: String, modelId: String) {
        val pid = providerId.trim()
        val mid = modelId.trim()
        if (pid.isBlank() || mid.isBlank()) return
        activeProviderId = pid
        activeModelId = mid
        app.byok.setActiveSelection(pid, mid)
    }

    fun importByokProvidersJson(rawJson: String): Result<Int> {
        val parsed = ByokStore.parseProvidersJson(rawJson)
        return parsed.map { list ->
            var count = 0
            for (p in list) {
                app.byok.upsertProvider(p, keepExistingKeyIfBlank = true)
                count++
            }
            byokProviders = app.byok.listProviders()
            if (activeProviderId.isBlank() || activeModelId.isBlank()) {
                val firstReady = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
                if (firstReady != null) selectByokModel(firstReady.id, firstReady.models.first())
            }
            count
        }
    }

    fun exportByokProvidersJson(includeKeys: Boolean = false): String =
        ByokStore.exportProvidersJson(byokProviders, includeKeys = includeKeys)

    suspend fun probeByokProviderModels(
        baseUrl: String,
        apiKey: String,
        protocol: String,
        existingProviderId: String = ""
    ): Result<List<ProbedModel>> = withContext(Dispatchers.IO) {
        val effKey = apiKey.trim().ifBlank {
            if (existingProviderId.isNotBlank()) {
                byokProviders.firstOrNull { it.id == existingProviderId }?.apiKey.orEmpty()
            } else ""
        }
        app.byok.probeModelsRich(baseUrl, effKey, protocol)
    }

    fun activeModelDisplayLabel(): String {
        val p = activeByokProvider()
        if (p == null) {
            return if (com.dra.app.ui.S.lang(ctx) == "en") "Add API Key" else "请导入 API"
        }
        val mId = activeModelId.ifBlank { p.models.firstOrNull().orEmpty() }
        return modelDisplayNameFor(p.id, mId)
    }

    fun composerKey(sessionId: String?): String = sessionId?.takeIf { it.isNotBlank() } ?: "__draft__"

    fun composerChipsFor(sessionId: String?): List<ComposerChip> =
        composerChipsMap[composerKey(sessionId)].orEmpty()

    fun hasComposerChip(sessionId: String?, kind: String): Boolean =
        composerChipsFor(sessionId).any { it.kind == kind }

    fun addComposerChip(sessionId: String?, chip: ComposerChip) {
        val k = composerKey(sessionId)
        val cur = composerChipsMap[k].orEmpty().toMutableList()
        if (chip.kind in setOf("goal", "plan", "compact", "models")) {
            cur.removeAll { it.kind == chip.kind }
            cur.add(chip)
        } else {
            val dup = cur.any { it.kind == chip.kind && it.value == chip.value && it.label == chip.label }
            if (!dup) cur.add(chip)
        }
        composerChipsMap[k] = cur
    }

    fun removeComposerChip(sessionId: String?, chip: ComposerChip) {
        val k = composerKey(sessionId)
        val next = composerChipsMap[k].orEmpty().filterNot { it == chip }
        if (next.isEmpty()) composerChipsMap.remove(k) else composerChipsMap[k] = next
    }

    fun toggleComposerChip(sessionId: String?, chip: ComposerChip): Boolean {
        val exists = hasComposerChip(sessionId, chip.kind)
        if (exists) {
            val k = composerKey(sessionId)
            val next = composerChipsMap[k].orEmpty().filterNot { it.kind == chip.kind }
            if (next.isEmpty()) composerChipsMap.remove(k) else composerChipsMap[k] = next
        } else {
            addComposerChip(sessionId, chip)
        }
        return !exists
    }

    fun clearComposerChips(sessionId: String?) {
        composerChipsMap.remove(composerKey(sessionId))
    }

    private fun consumeComposerTurnSpec(sessionId: String?, rawPrompt: String): Triple<String, Boolean, List<Pair<String, String>>> {
        val k = composerKey(sessionId)
        val chips = composerChipsMap.remove(k).orEmpty()
        val goalMode = chips.any { it.kind == "goal" }
        val modelsChip = chips.firstOrNull { it.kind == "models" }
        val multiModels = parseMultiModelPairs(modelsChip?.value.orEmpty())

        val prefixes = ArrayList<String>()
        chips.forEach { chip ->
            when (chip.kind) {
                "file" -> if (chip.value.isNotBlank()) {
                    if (!pendingAttachments.contains(chip.value)) pendingAttachments.add(chip.value)
                    prefixes.add("【引用工作区文件：${chip.value}】")
                }
                "session" -> if (chip.value.isNotBlank()) prefixes.add("【引用了会话：${chip.value}】")
                "turn" -> if (chip.value.isNotBlank()) prefixes.add("【引用了某一轮：${chip.value}】")
                "plan" -> prefixes.add("先列一份计划，等我确认再动手。")
                "compact" -> prefixes.add(
                    chip.value.ifBlank { "压缩一下当前上下文，把较早的内容收拢成摘要，保留结论与关键事实。" }
                )
            }
        }
        val cleanBody = rawPrompt.trim().removePrefix("/").trimStart()
            .takeIf { rawPrompt.trim().startsWith("/") } ?: rawPrompt.trim()
        val merged = (prefixes + listOfNotNull(cleanBody.takeIf { it.isNotBlank() })).joinToString("\n")
        return Triple(merged, goalMode, multiModels)
    }

    fun createWorktreeBranchForComposer(sessionId: String?) {
        val sid = sessionId ?: currentSessionId
        scope.launch {
            val wsInfo = workspaceInfoForSession(sid)
            val dir = app.workspaces.dirForWorkspace(wsInfo.id)
            val snap = withContext(Dispatchers.IO) {
                app.workspaces.withScope(wsInfo.id, sid) { app.workspaces.pullSafToMirrorIfNeeded() }
                app.runtimes.inspectGitRepo(dir)
            }
            if (!snap.isRepo) {
                val initOut = gitInitForSession(sid)
                if (!initOut.ok) {
                    showToast("没能建隔离副本：${initOut.body.take(80)}")
                    return@launch
                }
            }
            val branchName = "wt-${(System.currentTimeMillis() / 1000).toString(36)}"
            val out = gitCheckoutForSession(sid, branchName, create = true)
            if (out.ok) {
                showToast("已建好隔离副本分支：$branchName")
            } else {
                showToast("没能建隔离副本：${out.body.take(80)}")
            }
        }
    }

    fun exportTurnMarkdownForComposer(sessionId: String?) {
        val sid = sessionId ?: currentSessionId
        val sess = app.sessions.get(sid)
        if (sess == null || sess.messages.isEmpty()) {
            showToast("当前会话还没有可导出的对话")
            return
        }
        val lastAssistantIdx = sess.messages.indexOfLast { it.role == "assistant" }
        val userBefore = if (lastAssistantIdx > 0) {
            sess.messages.subList(0, lastAssistantIdx).lastOrNull { it.role == "user" }
        } else null
        val lastAssistant = if (lastAssistantIdx >= 0) sess.messages[lastAssistantIdx] else null
        val md = buildString {
            append("# ").append(sess.title.ifBlank { "Drawork 对话导出" }).append("\n\n")
            if (userBefore != null && lastAssistant != null) {
                append("## 提问\n\n").append(userBefore.content).append("\n\n")
                append("## 回答\n\n").append(lastAssistant.content).append("\n")
            } else {
                sess.messages.forEach { m ->
                    val roleLabel = if (m.role == "user") "用户" else "助手"
                    append("## ").append(roleLabel).append("\n\n").append(m.content).append("\n\n")
                }
            }
        }
        scope.launch {
            val relPath = withContext(Dispatchers.IO) {
                val wsId = sess.workspaceId.ifBlank { activeWorkspace.id }
                val slug = HarnessCore.safeName(sess.title, "session")
                val rel = "exports/${slug}_${System.currentTimeMillis() / 1000}.md"
                app.workspaces.withScope(wsId, sid) {
                    app.workspaces.pullSafToMirrorIfNeeded()
                    val f = java.io.File(app.workspaces.dirForWorkspace(wsId), rel)
                    f.parentFile?.mkdirs()
                    f.writeText(md, Charsets.UTF_8)
                    app.workspaces.syncMirrorToSafSince(System.currentTimeMillis() - 2000)
                }
                rel
            }
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Drawork Markdown", md))
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            showToast("已导出到工作区 $relPath 并复制到剪贴板")
        }
    }

    fun sendPromptFromSessions(rawPrompt: String) {
        val (merged, goalMode, multiModels) = consumeComposerTurnSpec(null, rawPrompt)
        if (merged.isBlank() && pendingAttachments.isEmpty()) return
        val s = createNewSession(openThread = true)
        sendMessage(s.id, merged, goalMode = goalMode, multiModels = multiModels)
    }

    fun queueOrSendMessage(sessionId: String, rawText: String) {
        val (merged, goalMode, multiModels) = consumeComposerTurnSpec(sessionId, rawText)
        if (merged.isBlank() && pendingAttachments.isEmpty()) return
        if (isSessionRunning(sessionId)) {
            if (merged.isNotBlank() && steerActiveTurn(sessionId, merged)) {
                return
            }
            val curTurns = sessionQueuedTurns[sessionId].orEmpty() + QueuedComposerTurn(merged, goalMode, multiModels)
            sessionQueuedTurns[sessionId] = curTurns
            sessionQueues[sessionId] = curTurns.map { it.text }
            showToast("Queued (${curTurns.size})")
        } else if (runningSessionIds.size >= maxConcurrentTurns) {
            val curTurns = sessionQueuedTurns[sessionId].orEmpty() + QueuedComposerTurn(merged, goalMode, multiModels)
            sessionQueuedTurns[sessionId] = curTurns
            sessionQueues[sessionId] = curTurns.map { it.text }
            if (!slotWaitQueue.contains(sessionId)) slotWaitQueue.addLast(sessionId)
            showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Concurrency limit (${runningSessionIds.size}/$maxConcurrentTurns) — queued" else "当前并发已满 (${runningSessionIds.size}/$maxConcurrentTurns)，已自动排队")
        } else {
            sendMessage(sessionId, merged, goalMode = goalMode, multiModels = multiModels)
        }
    }

    fun removeQueuedPrompt(sessionId: String, idx: Int) {
        val curTurns = sessionQueuedTurns[sessionId].orEmpty().toMutableList()
        if (idx in curTurns.indices) {
            curTurns.removeAt(idx)
            if (curTurns.isEmpty()) {
                sessionQueuedTurns.remove(sessionId)
                sessionQueues.remove(sessionId)
                slotWaitQueue.remove(sessionId)
            } else {
                sessionQueuedTurns[sessionId] = curTurns
                sessionQueues[sessionId] = curTurns.map { it.text }
            }
        }
    }

    private fun cleanImmediateTitle(raw: String): String {
        val vids = HarnessCore.extractVideoUrls(raw)
        val withoutUrls = raw.replace(Regex("""https?://\S+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (withoutUrls.length >= 4) return withoutUrls.take(26)
        if (vids.isNotEmpty()) {
            val plat = HarnessCore.detectVideoPlatform(vids.first()).ifBlank { "视频" }
            return if (com.dra.app.ui.S.lang(ctx) == "en") "Analyze $plat video" else "拆解 · $plat"
        }
        return raw.trim().take(26).ifBlank { if (com.dra.app.ui.S.lang(ctx) == "en") "New Session" else "新会话" }
    }

    private fun upgradeTitleWithLlmIfNeeded(
        sid: String,
        endpoint: LlmEndpointConfig,
        userText: String,
        assistantText: String
    ) {
        val cur = app.sessions.get(sid) ?: return
        val userTurns = cur.messages.count { it.role == "user" }
        if (userTurns != 1 || assistantText.startsWith("Error:")) return
        val genericPrefix = cur.title.startsWith("拆解 ·") || cur.title.startsWith("Analyze ") ||
            cur.title == "新会话" || cur.title == "New Session" || cur.title == cleanImmediateTitle(userText)
        if (!genericPrefix) return
        val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "English" else "简体中文"
        scope.launch(Dispatchers.IO) {
            val promptMsgs = listOf(
                mapOf("role" to "system", "content" to "Generate a concise 6-14 character conversation title in $lang summarizing the user's intent. Output ONLY the title, no quotes, no punctuation."),
                mapOf("role" to "user", "content" to "User: ${userText.take(220)}\nAssistant: ${assistantText.take(220)}")
            )
            val titleResp = app.gateway.streamChat(
                endpointUrl = endpoint.url,
                bearerOrKey = endpoint.apiKeyOrBearer,
                protocol = endpoint.protocol,
                modelId = endpoint.modelId,
                messages = promptMsgs,
                tools = emptyList(),
                maxTokens = 32,
                deviceId = endpoint.deviceId,
                onTextDelta = {},
                onReasoningDelta = {},
                fallbackUrl = endpoint.fallbackUrl,
                cancelKey = "title_$sid"
            )
            val cleaned = titleResp.content.trim()
                .replace(Regex("""["'“”《》【】「」`#\n\r]"""), "")
                .trim()
                .take(24)
            if (cleaned.length >= 2) {
                app.sessions.update(sid) { s ->
                    val stillGeneric = s.title == cur.title
                    if (stillGeneric) s.copy(title = cleaned) else s
                }
                scope.launch { refreshSessions() }
            }
        }
    }

    fun sendMessage(
        sessionId: String,
        rawText: String,
        goalMode: Boolean = false,
        multiModels: List<Pair<String, String>> = emptyList(),
        existingUserMsgId: String? = null
    ) {
        val text = rawText.trim()
        val attaches = if (existingUserMsgId == null) pendingAttachments.toList() else emptyList()
        if ((text.isBlank() && attaches.isEmpty()) || isSessionRunning(sessionId)) return

        val sid = sessionId
        EmergencyStopOverlay.resetFlag()
        rememberLastSession(sid)
        val sessCur = app.sessions.get(sid)
        val reservesList = sessCur?.reserves.orEmpty()
        val targetWsId = sessCur?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
        if (existingUserMsgId == null) pendingAttachments.clear()

        val displayBody = text.ifBlank {
            if (attaches.all { isImageAttachment(it) }) "请查看并分析我发送的图片" else "请处理我发送的附件"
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
        if (existingMsg == null) {
            app.sessions.update(sid) { cur ->
                val newTitle = if (cur.messages.isEmpty()) cleanImmediateTitle(displayBody) else cur.title
                val wsId = if (cur.messages.isEmpty()) activeWorkspace.id else cur.workspaceId
                val nextMode = if (cur.mode == "muse" || isMuseTarget) "muse" else "local"
                cur.copy(title = newTitle, mode = nextMode, workspaceId = wsId, messages = cur.messages + userMsg)
            }
            refreshSessions()
        }

        val epRes = if (isMultiTurn) null else resolveEndpointConfig()
        if (epRes != null && epRes.isFailure) {
            val errTxt = epRes.exceptionOrNull()?.message ?: "请先导入个人 API Key 后再发起对话。"
            val botMsg = ChatMessage("e_${System.currentTimeMillis()}", "assistant", errTxt)
            app.sessions.update(sid) { it.copy(messages = it.messages + botMsg) }
            refreshSessions()
            return
        }
        val endpoint = epRes?.getOrNull() ?: resolveEndpointConfigFor(
            multiModels.first().first,
            multiModels.first().second
        ).getOrElse {
            LlmEndpointConfig(
                url = "",
                fallbackUrl = "",
                apiKeyOrBearer = "",
                protocol = "openai-completions",
                modelId = "",
                effort = effortLevel,
                maxTokens = 8192,
                deviceId = ""
            )
        }
        val turnId = "turn_${System.currentTimeMillis()}_${(Math.random() * 9000 + 1000).toInt()}"
        val detectedVideos = HarnessCore.extractVideoUrls(text)
        val hasLocalVideoAttachment = Regex("""\.(?:mp4|mov|mkv|webm|m4v|3gp|avi|flv)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
            com.dra.app.ui.kit.parseUserPromptParts(text).attachedFiles.any { isVideoAttachment(it) }
        val initialVideoProgress = if (detectedVideos.isNotEmpty()) {
            val vUrl = detectedVideos.first()
            val plat = HarnessCore.detectVideoPlatform(vUrl)
            VideoProgressState(vUrl, plat, "正在识别链接并直连抓取…", 14, emptyList(), "running", System.currentTimeMillis())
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
                videoProgress = initialVideoProgress
            )
        }

        if (detectedVideos.isNotEmpty()) {
            val vUrl = detectedVideos.first()
            scope.launch {
                val fl = withContext(Dispatchers.IO) { app.net.fastLookVideo(vUrl) }
                if (fl.ok) {
                    updateLive(sid) { cur ->
                        val nextVp = if (cur.videoProgress?.state == "running" && cur.videoProgress.pct < 35) {
                            cur.videoProgress.copy(
                                stageLabel = "已获得快速看，正在提取字幕并本地拆解…",
                                pct = 32,
                                stagesDone = listOf("识别链接与提取快速看")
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
            title = "Drawork · 任务进行中",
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
                    "content" to "$kernelBlock\n\nYou are Drawork Open running natively on Android. Answer the user's request clearly and concisely."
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
                        val body = txt.ifBlank { "⏳ 生成中…" }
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
                                scope.launch { updateLive(sid) { it.copy(streamingText = formatMultiPreview()) } }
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
                                        scope.launch { updateLive(sid) { it.copy(streamingText = snap) } }
                                    }
                                },
                                onReasoningDelta = {},
                                fallbackUrl = mEp.fallbackUrl,
                                reasoningEffortMap = mEp.reasoningEffortMap,
                                cancelKey = "${sid}_multi_${provId}_${mId}"
                            )
                            val finalText = r.content.ifBlank { sb.toString() }.ifBlank {
                                if (r.error.isNotBlank()) "Error: ${r.error}" else "(Empty)"
                            }
                            synchronized(partialLock) { partials[label] = finalText }
                            val snap = formatMultiPreview()
                            scope.launch { updateLive(sid) { it.copy(streamingText = snap) } }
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
                        ToolOutput(false, "Desktop relay disabled in Open edition", "Desktop relay is removed in Drawork Open.")

                    override fun requestApproval(req: PendingApproval): ApprovalOutcome =
                        requestApprovalSync(sid, req)

                    override fun askUserQuestion(question: String): String =
                        askUserQuestionSync(sid, question)

                    override fun onTodosUpdated(todos: List<SessionTodo>) {
                        app.sessions.update(sid) { it.copy(todos = todos) }
                        val done = todos.count { it.status == "done" }
                        val activeText = todos.firstOrNull { it.status == "doing" }?.text ?: displayBody.take(36)
                        val snapSteps = app.sessions.get(sid)?.steps.orEmpty().map { IslandStepSummary(it.title, it.done, it.ok) }
                        LocalRunService.updateProgress(
                            ctx = ctx,
                            title = "Drawork · 待办 $done/${todos.size}",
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
                        val tagged = if (step.turnId.isBlank()) step.copy(turnId = turnId) else step
                        app.sessions.update(sid) { cur ->
                            val idx = cur.steps.indexOfFirst { it.id == tagged.id }
                            val next = cur.steps.toMutableList()
                            if (idx >= 0) next[idx] = tagged else next.add(tagged)
                            cur.copy(steps = next)
                        }
                        scope.launch {
                            updateLive(sid) { cur ->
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
                        val statusTitle = if (todos.isNotEmpty()) {
                            "Drawork · 待办 $doneTodos/${todos.size}"
                        } else {
                            "Drawork · 本轮 ${turnOnlySteps.count { it.done }}/$stepCount"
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
                            gateAudits = TurnsLedger.recentGates(12)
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
                    @Volatile
                    private var flushScheduled = false

                    private fun scheduleStreamFlush() {
                        synchronized(streamFlushLock) {
                            if (flushScheduled) return
                            flushScheduled = true
                        }
                        scope.launch {
                            kotlinx.coroutines.delay(50)
                            val txtDelta: String
                            val rsnDelta: String
                            synchronized(streamFlushLock) {
                                txtDelta = pendingTextBuf.toString()
                                pendingTextBuf.clear()
                                rsnDelta = pendingReasonBuf.toString()
                                pendingReasonBuf.clear()
                                flushScheduled = false
                            }
                            if (txtDelta.isNotEmpty() || rsnDelta.isNotEmpty()) {
                                var applied = false
                                updateLive(sid) {
                                    if (!it.running || it.currentTurnId != turnId) {
                                        it
                                    } else {
                                        applied = true
                                        val nextTxt = if (txtDelta.isNotEmpty()) it.streamingText + txtDelta else it.streamingText
                                        val nextRsn = if (rsnDelta.isNotEmpty()) it.streamingReasoning + rsnDelta else it.streamingReasoning
                                        val firstAt = if (it.streamFirstTokAt > 0L) it.streamFirstTokAt else System.currentTimeMillis()
                                        val estTok = LlmGateway.estimateTokens(nextTxt) + LlmGateway.estimateTokens(nextRsn)
                                        it.copy(
                                            streamingText = nextTxt,
                                            streamingReasoning = nextRsn,
                                            streamFirstTokAt = firstAt,
                                            streamEstTokens = estTok
                                        )
                                    }
                                }
                                if (applied && txtDelta.isNotEmpty()) {
                                    // Local stream updated
                                }
                            }
                        }
                    }

                    override fun onStreamDelta(textChunk: String) {
                        if (textChunk.isEmpty()) return
                        synchronized(streamFlushLock) { pendingTextBuf.append(textChunk) }
                        scheduleStreamFlush()
                    }

                    override fun onReasoningDelta(reasonChunk: String) {
                        if (reasonChunk.isEmpty()) return
                        synchronized(streamFlushLock) { pendingReasonBuf.append(reasonChunk) }
                        scheduleStreamFlush()
                    }

                    override fun onVideoFastLook(res: VideoAnalysisResult) {
                        scope.launch {
                            updateLive(sid) { it.copy(videoFastLook = res) }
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
                        scope.launch {
                            updateLive(sid) { it.copy(videoProgress = progress) }
                        }
                    }

                    override fun onMissingPermission(kind: String) {
                        scope.launch {
                            updateLive(sid) { it.copy(missingPermission = kind) }
                        }
                    }
                }
                val factLedger = ContextCompactor.buildSessionFactLedger(
                    messages = sess?.messages.orEmpty(),
                    fileChanges = app.workspaces.getChanges(targetWsId),
                    todos = sess?.todos.orEmpty(),
                    subagents = app.harness.allSubagents().filter { it.sessionId == sid }
                )
                val ctxCharBudget = (effectiveContextWindow().coerceIn(8_000, 200_000) * 2).coerceIn(24_000, 140_000)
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
                    contextCharBudget = ctxCharBudget
                )
                turnOut
            }

            // 严格校验当前会话仍属于本轮 turnId，避免 stopTurn 后用户立刻发新轮次时旧轮次覆盖状态或抢走文件改动
            val stillCurrentTurn = liveOf(sid).currentTurnId == turnId
            if (!stillCurrentTurn) {
                completedNormally = true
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
            val replyText = buildFinalReplyText(
                content = res.content,
                reasoning = res.reasoning,
                error = res.error,
                wasPaused = wasPaused,
                steps = turnStepsSnapshot
            )
            val assistantMsg = ChatMessage(
                id = "a_${System.currentTimeMillis()}",
                role = "assistant",
                content = replyText,
                reasoning = res.reasoning,
                fileChanges = turnChangedFiles,
                steps = turnStepsSnapshot,
                checkpointId = savedCheckpoint?.id.orEmpty()
            )
            val ptsDelta = 0.0
            // Persist the finalized message BEFORE clearing streamingText so ThreadScreen swaps atomically without blank flash.
            withContext(Dispatchers.IO) {
                app.sessions.update(sid) { cur ->
                    val estPrompt = res.usage.promptTokens.takeIf { it > 0 }
                        ?: LlmGateway.estimateTokens(cur.messages.joinToString("\n") { it.content })
                    val estComp = res.usage.completionTokens.takeIf { it > 0 }
                        ?: (LlmGateway.estimateTokens(replyText) + LlmGateway.estimateTokens(res.reasoning)).coerceAtLeast(1)
                    val turnCached = res.usage.cachedTokens.coerceIn(0, estPrompt)
                    val turnGenMs = res.usage.genMs.takeIf { it > 0L }
                        ?: (res.usage.elapsedMs - res.usage.ttftMs).coerceAtLeast(1L)
                    val nextTotalPrompt = cur.stats.totalPromptTokens + estPrompt
                    val nextTotalComp = cur.stats.completionTokens + estComp
                    val nextTotalCached = cur.stats.totalCachedTokens + turnCached
                    cur.copy(
                        messages = cur.messages + assistantMsg,
                        stats = cur.stats.copy(
                            promptTokens = estPrompt,
                            completionTokens = nextTotalComp,
                            cachedTokens = turnCached,
                            totalTokens = nextTotalPrompt + nextTotalComp,
                            ttftMs = res.usage.ttftMs,
                            elapsedMs = res.usage.elapsedMs,
                            lastPointsDelta = ptsDelta,
                            turnsCount = cur.stats.turnsCount + 1,
                            lastCompletionTokens = estComp,
                            lastGenMs = turnGenMs,
                            totalPromptTokens = nextTotalPrompt,
                            totalCachedTokens = nextTotalCached
                        )
                    )
                }
                val activityWeight = (1 + turnStepsSnapshot.size + (replyText.length / 600)).coerceIn(1, 20)
                TurnsLedger.recordDailyUsage(turnsDelta = 1, weightUnits = activityWeight)
                app.sessions.flushNow()
            }
            updateQuotaState.refreshLocalTrendSnapshot()
            // Atomic UI commit on Main thread: append message to snapshot + end streaming in the same frame.
            completedNormally = true
            refreshSessions()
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
                    streamEstTokens = 0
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
                        workspaceName = activeWorkspace.name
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
            }
            val inCurrentChat = (currentRoute is Route.Home && (currentRoute as Route.Home).tab == 0 && currentSessionId == sid) ||
                (currentRoute as? Route.Thread)?.sessionId == sid ||
                (currentRoute as? Route.Home)?.tab == 1
            val inDifferentView = !appInForeground || !inCurrentChat
            if (!wasPaused) {
                if (inDifferentView) {
                    if (badgeEnabled && !appInForeground) {
                        unreadBadgeCount += 1
                        DynamicIslandBridge.updateLauncherBadge(ctx, unreadBadgeCount)
                    }
                    val isErr = res.error.isNotBlank() && res.content.isBlank()
                    val title = if (isErr) "Drawork Open 任务遇到问题" else "Drawork Open 任务已完成"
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
            memories = app.memory.all()
            jobs = app.runtimes.listJobs()
            if (baseEffectiveEp.url.isNotBlank()) {
                upgradeTitleWithLlmIfNeeded(sid, baseEffectiveEp, text, replyText)
            }

            if (!wasPaused) {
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
                            sessionQueues[targetSid] = rest.map { it.text }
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
                if (runningSessionIds.size < maxConcurrentTurns) {
                    val nextTurn = popQueuedTurn(sid)
                    if (nextTurn != null) {
                        sendMessage(sid, nextTurn.text, goalMode = nextTurn.goalMode, multiModels = nextTurn.multiModels)
                    } else {
                        while (runningSessionIds.size < maxConcurrentTurns && slotWaitQueue.isNotEmpty()) {
                            val nextSid = slotWaitQueue.removeFirst()
                            if (isSessionRunning(nextSid)) continue
                            val qTurn = popQueuedTurn(nextSid)
                            if (qTurn != null) {
                                sendMessage(nextSid, qTurn.text, goalMode = qTurn.goalMode, multiModels = qTurn.multiModels)
                            }
                        }
                    }
                }
            }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val errDetail = t.message?.take(200)?.ifBlank { t.javaClass.simpleName } ?: t.javaClass.simpleName
                val errMsg = ChatMessage(
                    id = "e_${System.currentTimeMillis()}",
                    role = "assistant",
                    content = "⚠️ 任务中断（$errDetail），已自动释放会话状态，可点击下方「继续执行」或重试。"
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
                        unreadBadgeCount += 1
                        DynamicIslandBridge.updateLauncherBadge(ctx, unreadBadgeCount)
                    }
                    DynamicIslandBridge.notifyEventWithSound(
                        ctx = ctx,
                        title = "Drawork 任务异常中断",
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
                if (!completedNormally || liveOf(sid).currentTurnId == turnId) {
                    updateLive(sid) {
                        if (it.currentTurnId == turnId || (!completedNormally && it.running)) {
                            it.copy(running = false, streamingText = "", streamingReasoning = "", currentTurnId = "", currentTurnSteps = emptyList())
                        } else it
                    }
                    EmergencyStopOverlay.resetFlag()
                    EmergencyStopOverlay.hide()
                    if (!anyRunning) {
                        LocalRunService.stop(ctx)
                        IslandOverlayService.hide(ctx)
                    }
                }
            }
        }
    }

    fun stopTurn(sessionId: String = currentSessionId) {
        updateLive(sessionId) { cur ->
            val vp = cur.videoProgress
            val nextVp = if (vp?.state == "running") {
                vp.copy(state = "error", stageLabel = if (com.dra.app.ui.S.lang(ctx) == "en") "Stopped" else "已停止")
            } else vp
            cur.copy(pausedByStop = true, running = false, videoProgress = nextVp)
        }
        app.harness.abort(sessionId)
        if (!anyRunning) {
            LocalRunService.stop(ctx)
            IslandOverlayService.hide(ctx)
        }
        resolveApproval(ApprovalOutcome.DENY, sessionId)
        resolveQuestion("Cancelled", sessionId)
    }

    fun continuePausedTurn(sessionId: String) {
        updateLive(sessionId) { it.copy(pausedByStop = false) }
        val prompt = if (com.dra.app.ui.S.lang(ctx) == "en") "Please continue from where you stopped." else "请继续完成刚才中断的任务。"
        sendMessage(sessionId, prompt)
    }

    fun retryFromMessage(sessionId: String, msgIdx: Int) {
        if (isSessionRunning(sessionId)) return
        val s = app.sessions.get(sessionId) ?: return
        if (msgIdx !in s.messages.indices) return
        var targetUserIdx = msgIdx
        while (targetUserIdx >= 0 && s.messages[targetUserIdx].role != "user") targetUserIdx--
        if (targetUserIdx < 0) return
        val promptText = s.messages[targetUserIdx].content
        app.sessions.update(sessionId) { cur ->
            cur.copy(messages = cur.messages.take(targetUserIdx))
        }
        refreshSessions()
        sendMessage(sessionId, promptText)
    }

    fun forkAtMessage(sessionId: String, msgIdx: Int) {
        val s = app.sessions.get(sessionId) ?: return
        val sliced = s.messages.take((msgIdx + 1).coerceAtMost(s.messages.size))
        val forked = app.sessions.create("${s.title.take(28)} (Fork)", s.mode)
        app.sessions.update(forked.id) { it.copy(messages = sliced, reserves = s.reserves) }
        refreshSessions()
        currentSessionId = forked.id
        navigate(Route.Thread(forked.id))
    }

    fun toggleProcessInline() {
        showProcessInline = !showProcessInline
        uiPrefs.edit().putBoolean("show_process_inline", showProcessInline).apply()
    }

    fun toggleThinkingInline() {
        showThinkingInline = !showThinkingInline
        uiPrefs.edit().putBoolean("show_thinking_inline", showThinkingInline).apply()
    }

    fun addReserveFile(sessionId: String, name: String) {
        app.sessions.update(sessionId) { cur ->
            if (name in cur.reserves) cur else cur.copy(reserves = cur.reserves + name)
        }
        refreshSessions()
    }

    fun removeReserveFile(sessionId: String, name: String) {
        app.sessions.update(sessionId) { cur -> cur.copy(reserves = cur.reserves - name) }
        refreshSessions()
    }

    var onRequestRuntimePerms: ((List<String>, String) -> Unit)? = null
    var onOpenSafPicker: (() -> Unit)? = null
    private var promptedRuntimePerms = false
    private var runtimePermSilentBlocked = false

    fun refreshDevicePerms() {
        devicePerms = app.phoneControl.permissionStatus()
        if (devicePerms.accessibilityReady) {
            liveStates.keys.forEach { sid ->
                if (liveOf(sid).missingPermission == "accessibility") {
                    updateLive(sid) { it.copy(missingPermission = null) }
                }
            }
        }
        if (devicePerms.locationReady) {
            liveStates.keys.forEach { sid ->
                if (liveOf(sid).missingPermission == "location") {
                    updateLive(sid) { it.copy(missingPermission = null) }
                }
            }
        }
        if (devicePerms.allFilesReady) {
            liveStates.keys.forEach { sid ->
                if (liveOf(sid).missingPermission == "storage") {
                    updateLive(sid) { it.copy(missingPermission = null) }
                }
            }
        }
        if (app.phoneControl.missingRuntimePermissions().isEmpty()) {
            runtimePermSilentBlocked = false
        }
    }

    fun clearMissingPermission(sessionId: String = currentSessionId) {
        updateLive(sessionId) { it.copy(missingPermission = null) }
    }

    fun requestBasicPhonePermissions() {
        val missing = app.phoneControl.missingRuntimePermissions()
        when {
            missing.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null ->
                onRequestRuntimePerms?.invoke(missing, "basic")
            !devicePerms.notificationsReady -> {
                showToast("正在打开通知设置页，请允许 Drawork 发送实时通知")
                app.phoneControl.openNotificationSettings()
            }
            missing.isNotEmpty() -> {
                showToast("系统限制重复弹窗，已打开应用权限页请手动授权")
                app.phoneControl.openAppDetailsSettings()
            }
            else -> app.phoneControl.openAppDetailsSettings()
        }
    }

    fun requestLocationPermission() {
        val locPerms = listOf(
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (!devicePerms.locationReady && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
            onRequestRuntimePerms?.invoke(locPerms, "location")
        } else {
            showToast("请前往「权限管理 -> 位置信息」开启定位权限")
            app.phoneControl.openAppDetailsSettings()
        }
    }

    fun promptNotificationsOnFirstLaunchIfNeeded() {
        if (promptedRuntimePerms || uiPrefs.getBoolean("asked_runtime_perms_v2", false)) return
        promptedRuntimePerms = true
        uiPrefs.edit().putBoolean("asked_runtime_perms_v2", true).apply()
        val missing = app.phoneControl.missingRuntimePermissions()
        if (missing.isNotEmpty()) {
            onRequestRuntimePerms?.invoke(missing, "init")
        }
    }

    fun requestStorageOrAllFilesPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            if (!app.phoneControl.openAllFilesAccessSettings()) {
                showToast("未能拉起文件授权页，请在应用详情中开启")
            }
        } else {
            val missing = app.phoneControl.missingRuntimePermissions()
                .filter { it == android.Manifest.permission.READ_EXTERNAL_STORAGE || it == android.Manifest.permission.WRITE_EXTERNAL_STORAGE }
            if (missing.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
                onRequestRuntimePerms?.invoke(missing, "storage")
            } else {
                showToast("请前往应用权限页手动开启存储权限")
                app.phoneControl.openAppDetailsSettings()
            }
        }
    }

    fun startPermissionPipeline() {
        refreshDevicePerms()
        showPermPipelineModal = true
        val missingRuntime = app.phoneControl.missingRuntimePermissions()
        if (missingRuntime.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
            permPipelineActive = true
            permPipelineLastKey = "runtime"
            onRequestRuntimePerms?.invoke(missingRuntime, "pipeline")
        }
    }

    fun executePermissionStep(key: String) {
        if (key == "runtime") {
            val missing = app.phoneControl.missingRuntimePermissions()
            if (missing.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
                permPipelineActive = true
                permPipelineLastKey = "runtime"
                onRequestRuntimePerms?.invoke(missing, "pipeline")
            } else {
                permPipelineLastKey = "runtime"
                app.phoneControl.openAppDetailsSettings()
            }
            return
        }
        permPipelineActive = true
        permPipelineLastKey = key
        if (!app.phoneControl.openPermissionStep(key)) {
            showToast("未能拉起对应系统页面，已跳转应用详情手动开启")
            app.phoneControl.openAppDetailsSettings()
        }
    }

    fun advancePermissionPipeline() {
        refreshDevicePerms()
        val steps = app.phoneControl.permissionPipelineSteps()
        val next = steps.firstOrNull { !it.granted }
        if (next == null) {
            permPipelineActive = false
            permPipelineLastKey = ""
            showToast("核心手机权限已全部就绪 (${devicePerms.grantedCount}/${devicePerms.totalCount})")
            return
        }
        executePermissionStep(next.key)
    }

    fun onActivityResumed() {
        refreshDevicePerms()
        if (permPipelineActive && permPipelineLastKey.isNotBlank()) {
            val steps = app.phoneControl.permissionPipelineSteps()
            val prevDone = steps.firstOrNull { it.key == permPipelineLastKey }?.granted == true
            if (prevDone) {
                val next = steps.firstOrNull { !it.granted }
                if (next == null) {
                    permPipelineActive = false
                    permPipelineLastKey = ""
                    showToast("权限流水线已完成：全部核心权限就绪")
                } else if (next.key != "accessibility") {
                    // Auto-advance for single-tap system APIs (battery/overlay/files) once previous was granted
                    executePermissionStep(next.key)
                } else {
                    permPipelineLastKey = ""
                }
            }
        }
    }

    fun requestAllMissingDevicePermsSmart() {
        startPermissionPipeline()
        val steps = app.phoneControl.permissionPipelineSteps()
        val firstSpecial = steps.firstOrNull { !it.granted && it.key != "runtime" }
        val missingRuntime = app.phoneControl.missingRuntimePermissions()
        if (missingRuntime.isEmpty() && firstSpecial != null) {
            executePermissionStep(firstSpecial.key)
        } else if (missingRuntime.isEmpty() && firstSpecial == null) {
            permPipelineActive = false
            showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "All key phone permissions granted" else "核心手机权限已全部就绪")
        }
    }

    fun onRuntimePermsSilentOrDenied(mode: String, denied: List<String>) {
        refreshDevicePerms()
        if (mode == "pipeline") {
            runtimePermSilentBlocked = denied.isNotEmpty()
            val next = app.phoneControl.permissionPipelineSteps().firstOrNull { !it.granted && it.key != "runtime" }
            if (next != null) {
                executePermissionStep(next.key)
            }
            return
        }
        if (denied.isEmpty() || mode == "init") return
        runtimePermSilentBlocked = true
        when (mode) {
            "smart" -> {
                when {
                    !devicePerms.notificationsReady -> {
                        showToast("系统已拦截通知弹窗，正在前往通知设置页")
                        app.phoneControl.openNotificationSettings()
                    }
                    !devicePerms.allFilesReady -> {
                        showToast("正在前往「所有文件访问权限」")
                        requestStorageOrAllFilesPermission()
                    }
                    !devicePerms.accessibilityReady -> {
                        showToast("正在前往无障碍设置")
                        app.phoneControl.openAccessibilitySettings()
                    }
                    !devicePerms.batteryUnrestrictedReady -> {
                        showToast("正在前往电池无限制设置")
                        app.phoneControl.openBatteryOptimizationSettings()
                    }
                    !devicePerms.overlayReady -> {
                        showToast("正在前往悬浮窗权限设置")
                        app.phoneControl.openOverlaySettings()
                    }
                    else -> {
                        showToast("部分权限曾被拒绝，已打开应用权限页手动开启")
                        app.phoneControl.openAppDetailsSettings()
                    }
                }
            }
            "basic" -> {
                if (android.Manifest.permission.POST_NOTIFICATIONS in denied) {
                    showToast("系统未弹出授权框，已打开系统通知设置")
                    app.phoneControl.openNotificationSettings()
                } else {
                    showToast("系统未弹出授权框，已跳转应用权限页")
                    app.phoneControl.openAppDetailsSettings()
                }
            }
            else -> {
                showToast("系统未弹出授权框，已跳转应用权限页手动开启")
                app.phoneControl.openAppDetailsSettings()
            }
        }
    }

    fun onMissingPermissionAction(kind: String, sessionId: String = currentSessionId) {
        when (kind) {
            "accessibility" -> openAccessibilitySettings()
            "location" -> requestLocationPermission()
            "storage" -> requestStorageOrAllFilesPermission()
            "overlay" -> openOverlaySettings()
            "battery" -> openBatteryOptimizationSettings()
            else -> requestBasicPhonePermissions()
        }
        clearMissingPermission(sessionId)
    }

    fun openSafPicker() {
        onOpenSafPicker?.invoke()
    }

    fun openAccessibilitySettings() {
        showToast("请在无障碍列表中开启 Drawork；若开关灰显，点「应用详情」右上角⋮允许受限制的设置")
        if (!app.phoneControl.openAccessibilitySettings()) {
            showToast("未能直接拉起无障碍页，请前往系统设置 -> 辅助功能")
        }
    }

    fun openOverlaySettings() {
        if (!app.phoneControl.openOverlaySettings()) {
            showToast("未能打开悬浮窗设置，请在应用详情中授权")
        }
    }

    fun openBatteryOptimizationSettings() {
        if (!app.phoneControl.openBatteryOptimizationSettings()) {
            showToast("未能打开电池策略页面，请在系统设置中设为无限制")
        }
    }

    fun openAutoStartSettings() {
        if (!app.phoneControl.openAutoStartSettings()) {
            showToast("未能定位自启动页，请在系统管家允许自启动")
        }
    }

    fun openAppDetailsSettings() {
        if (!app.phoneControl.openAppDetailsSettings()) {
            showToast("无法打开应用详情页")
        }
    }

    fun openAllFilesAccessSettings() {
        if (!app.phoneControl.openAllFilesAccessSettings()) {
            showToast("无法打开所有文件权限页")
        }
    }

    fun resolveApproval(outcome: ApprovalOutcome, sessionId: String? = null) {
        val sid = sessionId ?: pendingApprovalSessionId ?: currentSessionId
        updateLive(sid) { it.copy(pendingApproval = null) }
        approvalDeferreds.remove(sid)?.complete(outcome)
        gateAudits = TurnsLedger.recentGates(12)
        if (currentRoute is Route.Approval && pendingApproval == null) popBack()
    }

    fun refreshSpaces() {
        spaces = app.spaces.list()
    }

    fun updateUserAvatar(uri: Uri) {
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { app.avatarStore.encodeAvatarBytesFromUri(uri) }
            if (bytes == null) {
                showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Failed to load image" else "头像裁剪失败，请换一张图片")
                return@launch
            }
            val savedLocal = withContext(Dispatchers.IO) { app.avatarStore.saveCustomAvatarBytes(bytes) }
            if (savedLocal) {
                avatarBitmap = withContext(Dispatchers.IO) { app.avatarStore.loadCustomBitmap() }
                hasCustomAvatar = app.avatarStore.hasCustomAvatar()
                avatarMode = app.avatarStore.avatarMode()
                effectiveAvatarMode = app.avatarStore.effectiveMode()
            }
            showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Avatar updated locally" else "头像已更新")
        }
    }

    fun clearUserAvatar() {
        app.avatarStore.clearCustomAvatar()
        avatarBitmap = null
        hasCustomAvatar = false
        avatarMode = app.avatarStore.avatarMode()
        effectiveAvatarMode = app.avatarStore.effectiveMode()
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Reverted to default avatar" else "已恢复默认头像")
    }

    fun setAvatarStyle(mode: String) {
        app.avatarStore.setAvatarMode(mode)
        avatarMode = app.avatarStore.avatarMode()
        effectiveAvatarMode = app.avatarStore.effectiveMode()
    }

    fun updateAgentPersona(
        name: String = agentName,
        role: String = agentRole,
        tone: String = agentTone,
        customPrompt: String = agentCustomPersona,
        styleMode: String? = null
    ) {
        app.avatarStore.setAgentName(name)
        app.avatarStore.setAgentRole(role)
        app.avatarStore.setAgentTone(tone)
        app.avatarStore.setAgentCustomPersona(customPrompt)
        if (!styleMode.isNullOrBlank()) {
            app.avatarStore.setAvatarMode(styleMode)
        }
        agentName = app.avatarStore.agentName()
        agentRole = app.avatarStore.agentRole()
        agentTone = app.avatarStore.agentTone()
        agentCustomPersona = app.avatarStore.agentCustomPersona()
        avatarMode = app.avatarStore.avatarMode()
        effectiveAvatarMode = app.avatarStore.effectiveMode()
    }

    private fun buildAgentPersonaSystemMessage(): Map<String, Any> {
        val roleDesc = when (agentRole) {
            "executor" -> "高效手机行动派智体：擅长第一时间调度工具、以小窗直接打开应用/网页、精炼完成待办与桌面跨端任务。"
            "creative" -> "灵感创意搭子：温柔细腻、善于头脑风暴、生活美学与方案梳理，同时也能顺手帮你操作手机完成琐事。"
            "custom" -> "用户自定义的专属随身智体。"
            else -> "贴心个人生活管家（类似 Muse）：有温度、主动体贴、像真实随身助理一样协助安排日常、提醒事项、查资料并用小窗操控手机应用。"
        }
        val toneDesc = when (agentTone) {
            "concise" -> "回复风格：简明扼要、结论先行、少客套、不啰嗦。"
            "playful" -> "回复风格：轻快俏皮有灵气、温暖亲和、偶带轻松生活感（但避免堆砌表情符号）。"
            "pro" -> "回复风格：条理清晰、专业稳重、逻辑分明。"
            else -> "回复风格：温和体贴、自然口语、像贴心生活伙伴一样交流，先共情再给清晰可执行的帮助。"
        }
        val customNote = agentCustomPersona.trim().takeIf { it.isNotBlank() }?.let { "\n用户补充设定：$it" }.orEmpty()
        val prompt = """
你是 Drawork 的随身智能体「$agentName」。
你的核心身份与「普通会话」不同：普通会话聚焦单次问答与技术开发，而你是用户的「全天候个人生活与任务助手」，负责记住用户需求、持续跟进进度并在获得授权时通过手机小窗直接代办。
角色定位：$roleDesc
$toneDesc$customNote
行为准则：当用户要求打开 App 或网页时，默认使用小窗模式（freeform）直接打开，不要反问或拉起系统弹窗确认。
""".trim()
        return mapOf("role" to "system", "content" to prompt)
    }

    fun toggleNotifSound() {
        notifSoundEnabled = !notifSoundEnabled
        app.avatarStore.setSoundEnabled(notifSoundEnabled)
        if (notifSoundEnabled) {
            previewNotifSound(silentIfOk = true)
        }
    }

    fun updateNotifSoundStyle(style: String) {
        val norm = MessageSoundEngine.normalizeStyle(style)
        notifSoundStyle = norm
        app.avatarStore.setSoundStyle(norm)
        DynamicIslandBridge.ensureChannels(ctx)
        if (notifSoundEnabled) {
            previewNotifSound(silentIfOk = true)
        }
    }

    fun previewNotifSound(silentIfOk: Boolean = false) {
        val hint = MessageSoundEngine.playChime(ctx, notifSoundStyle, forcePreview = true)
        if (!hint.isNullOrBlank()) {
            showToast(hint)
        } else if (!silentIfOk) {
            val label = when (notifSoundStyle) {
                MessageSoundEngine.STYLE_SOFT -> "柔和叮咚"
                MessageSoundEngine.STYLE_SYSTEM -> "系统默认"
                else -> "清脆双音"
            }
            showToast("已试听消息提示音：$label")
        }
    }

    fun openNotifChannelSettings() {
        val ok = MessageSoundEngine.openChannelSoundSettings(ctx, notifSoundStyle)
        if (!ok) showToast("无法直接跳转，请到系统设置 → 应用通知中检查响铃权限")
    }

    fun isNotifChannelSoundReady(): Boolean = MessageSoundEngine.isChannelSoundReady(ctx, notifSoundStyle)

    fun notifStreamVolume(): Int = MessageSoundEngine.notificationStreamVolume(ctx)

    fun toggleBadgeCount() {
        badgeEnabled = !badgeEnabled
        app.avatarStore.setBadgeEnabled(badgeEnabled)
        if (!badgeEnabled) {
            unreadBadgeCount = 0
            DynamicIslandBridge.updateLauncherBadge(ctx, 0)
        }
    }

    fun toggleFloatingIsland() {
        floatingIslandEnabled = !floatingIslandEnabled
        app.avatarStore.setFloatingIslandEnabled(floatingIslandEnabled)
        if (!floatingIslandEnabled) {
            IslandOverlayService.hide(ctx)
        }
    }

    fun onAppForegroundChanged(foreground: Boolean) {
        appInForeground = foreground
        if (foreground) {
            unreadBadgeCount = 0
            DynamicIslandBridge.updateLauncherBadge(ctx, 0)
            DynamicIslandBridge.clearEventNotification(ctx)
        } else {
            scope.launch(Dispatchers.IO) {
                app.sessions.flushNow()
            }
        }
        IslandOverlayService.hide(ctx)
    }

    fun openSessionFromIsland(sessionId: String = "", openPanel: Boolean = true) {
        if (openPanel) {
            if (sessionId.isNotBlank() && sessions.any { it.id == sessionId && it.mode != "muse" }) {
                currentSessionId = sessionId
            }
            navigate(Route.Home(1))
        } else {
            val target = sessions.firstOrNull { it.id == sessionId }
            if (target != null) {
                openSession(target.id)
            } else {
                navigate(Route.Home(0))
            }
        }
        onAppForegroundChanged(true)
    }

    fun completeMuseOnboarding(done: Boolean = true) {
        museOnboardingDone = done
        uiPrefs.edit().putBoolean("muse_onboarding_done", done).apply()
    }

    fun availableLinkableChatSessions(): List<SessionEntry> =
        filterChatTabSessions(sessions).sortedByDescending { it.updatedAt }

    fun linkedChatSessionIdFor(museSid: String): String {
        if (museSid.isBlank()) return ""
        val inMem = museLinkedSourceMap[museSid]
        if (!inMem.isNullOrBlank()) return inMem
        val persisted = uiPrefs.getString("muse_link_$museSid", "").orEmpty()
        if (persisted.isNotBlank()) museLinkedSourceMap[museSid] = persisted
        return persisted
    }

    fun linkedChatSessionFor(museSid: String): SessionEntry? {
        val targetId = linkedChatSessionIdFor(museSid)
        if (targetId.isBlank()) return null
        return sessions.firstOrNull { it.id == targetId && it.mode != "muse" }
    }

    fun linkChatSessionToMuse(museSid: String, chatSid: String?) {
        if (museSid.isBlank()) return
        if (chatSid.isNullOrBlank()) {
            museLinkedSourceMap.remove(museSid)
            uiPrefs.edit().remove("muse_link_$museSid").apply()
        } else {
            museLinkedSourceMap[museSid] = chatSid
            uiPrefs.edit().putString("muse_link_$museSid", chatSid).apply()
        }
    }

    private fun buildLinkedSessionContextMessage(museSid: String): Map<String, Any>? {
        val linked = linkedChatSessionFor(museSid) ?: return null
        val recent = linked.messages.takeLast(6)
        val body = buildString {
            append("[已链接参考会话（只读上下文，禁止篡改或串写到原会话）]\n")
            append("原会话标题：").append(linked.title.ifBlank { linked.id }).append('\n')
            if (recent.isEmpty()) {
                append("（该会话暂无历史消息）")
            } else {
                recent.forEach { m ->
                    val roleLbl = if (m.role == "user") "用户" else "助手"
                    val clean = m.content.replace(Regex("""\[Attached files:.*?]"""), "").trim().take(280)
                    if (clean.isNotBlank()) {
                        append("- ").append(roleLbl).append("：").append(clean).append('\n')
                    }
                }
            }
        }
        return mapOf("role" to "system", "content" to body)
    }

    fun ensureMuseSession(space: AgentSpace? = null, createNew: Boolean = false): String {
        if (!createNew) {
            val fromSpace = space?.linkedSessionId?.takeIf { id ->
                id.isNotBlank() && sessions.any { it.id == id && it.mode == "muse" && !it.archived }
            }
            val fromActive = activeMuseSessionId.takeIf { id ->
                id.isNotBlank() && sessions.any { it.id == id && it.mode == "muse" && !it.archived }
            }
            val fromAny = sessions.firstOrNull { !it.archived && it.mode == "muse" }?.id
            val resolved = fromSpace ?: fromActive ?: fromAny
            if (!resolved.isNullOrBlank()) {
                if (activeMuseSessionId != resolved) {
                    activeMuseSessionId = resolved
                    uiPrefs.edit().putString("last_muse_session_id", resolved).apply()
                }
                return resolved
            }
        }
        val title = if (space != null) "智体 · ${space.title.take(18)}" else "智体对话"
        val created = app.sessions.create(title, "muse")
        app.sessions.update(created.id) { it.copy(workspaceId = activeWorkspace.id) }
        if (space != null) {
            spaces = app.spaces.bindSession(space.id, created.id)
        }
        activeMuseSessionId = created.id
        uiPrefs.edit().putString("last_muse_session_id", created.id).apply()
        refreshSessions()
        return created.id
    }

    fun createNewMuseSession(space: AgentSpace? = null): String =
        ensureMuseSession(space = space, createNew = true)

    fun selectMuseSession(museSid: String) {
        if (museSid.isBlank()) return
        activeMuseSessionId = museSid
        uiPrefs.edit().putString("last_muse_session_id", museSid).apply()
    }

    fun createSpace(title: String, subtitle: String, kind: String = "tracker", itemLines: String = ""): AgentSpace {
        val items = itemLines.lines().map { it.trim().removePrefix("- ").removePrefix("* ") }.filter { it.isNotBlank() }
        val badge = when (kind) {
            "research" -> "调研空间"
            "workflow" -> "自动化"
            else -> "看板"
        }
        val sp = app.spaces.create(title, subtitle, kind, badge, items)
        spaces = app.spaces.list()
        return sp
    }

    fun toggleSpaceItem(spaceId: String, itemId: String) {
        spaces = app.spaces.toggleItem(spaceId, itemId)
    }

    fun addSpaceItem(spaceId: String, title: String) {
        spaces = app.spaces.addItem(spaceId, title)
    }

    fun deleteSpace(spaceId: String) {
        spaces = app.spaces.delete(spaceId)
    }

    fun launchSpacePrompt(
        space: AgentSpace,
        extraInstruction: String,
        goalMode: Boolean = false,
        stayInMuse: Boolean = true,
        targetMuseSessionId: String? = null
    ) {
        val sid = targetMuseSessionId?.takeIf { id ->
            id.isNotBlank() && sessions.any { it.id == id && it.mode == "muse" }
        } ?: ensureMuseSession(space)
        val prompt = buildString {
            append("[Space: ").append(space.title).append("]\n")
            if (space.subtitle.isNotBlank()) append("目标背景：").append(space.subtitle).append("\n")
            val openItems = space.items.filter { !it.done }.map { it.title }
            if (openItems.isNotEmpty()) {
                append("当前待推进条目：\n")
                openItems.forEach { append("- ").append(it).append("\n") }
            }
            append("\n").append(extraInstruction.trim().ifBlank { "请帮我梳理并执行本空间的待推进事项，如需产出看板或报告可写入工作区。" })
        }
        if (!stayInMuse) {
            navigate(Route.Thread(sid))
        }
        sendMessage(sid, prompt, goalMode = goalMode)
    }

    fun resolveQuestion(answer: String, sessionId: String? = null) {
        val sid = sessionId ?: pendingQuestionSessionId ?: currentSessionId
        updateLive(sid) { it.copy(pendingQuestion = null) }
        questionDeferreds.remove(sid)?.complete(answer)
    }

    // ── Todos, Files, Workspaces, SAF ─────────────────────────────────────────
    fun deleteTodo(todoId: String, sessionId: String = currentSessionId) {
        app.sessions.update(sessionId) { cur ->
            cur.copy(todos = cur.todos.filterNot { it.id == todoId })
        }
        refreshSessions()
    }

    fun clearDoneTodos(sessionId: String = currentSessionId) {
        app.sessions.update(sessionId) { cur ->
            cur.copy(todos = cur.todos.filterNot { it.status == "done" })
        }
        refreshSessions()
    }

    fun addManualTodo(text: String) {
        if (text.isBlank()) return
        val cur = currentSession()
        val next = cur.todos + SessionTodo("td_${System.currentTimeMillis()}", text.trim(), "pending")
        app.sessions.update(cur.id) { it.copy(todos = next) }
        refreshSessions()
    }

    fun cycleTodoStatus(todoId: String) {
        val cur = currentSession()
        val next = cur.todos.map { t ->
            if (t.id != todoId) t else {
                val st = when (t.status) {
                    "pending" -> "doing"
                    "doing" -> "done"
                    else -> "pending"
                }
                t.copy(status = st)
            }
        }
        app.sessions.update(cur.id) { it.copy(todos = next) }
        refreshSessions()
    }

    fun acceptFileChange(path: String) {
        app.workspaces.acceptChange(path)
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    }

    fun revertFileChange(path: String) {
        app.workspaces.revertChange(path)
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    }

    fun setAccessTier(newTier: String) {
        val n = AccessTier.normalize(newTier)
        tier = n
        uiPrefs.edit().putString("tier", n).apply()
        if (n == AccessTier.FREE) {
            val missing = app.phoneControl.missingRuntimePermissions()
            if (missing.isNotEmpty()) {
                onRequestRuntimePerms?.invoke(missing, "smart")
            } else if (!devicePerms.allFilesReady && !devicePerms.accessibilityReady) {
                showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Free Mode enabled — grant file & accessibility permissions below" else "已切到自由模式，建议开启下方文件与无障碍权限")
            }
        }
    }

    private fun bindActiveWorkspaceToCurrentDraftSession(wsId: String) {
        val cur = app.sessions.get(currentSessionId)
        val inThread = currentRoute is Route.Thread || backStack.any { it is Route.Thread && it.sessionId == currentSessionId }
        if (cur != null && (cur.messages.isEmpty() || inThread)) {
            app.sessions.update(cur.id) { it.copy(workspaceId = wsId) }
            refreshSessions()
        }
    }

    fun onSafTreeSelected(uri: Uri) {
        runCatching {
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ctx.contentResolver.takePersistableUriPermission(uri, flags)
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val name = docId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Authorized Folder" }
            val bound = app.workspaces.bindSafFolder(uri.toString(), name)
            workspaces = app.workspaces.listWorkspaces()
            activeWorkspace = app.workspaces.activeInfo()
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            bindActiveWorkspaceToCurrentDraftSession(bound.id)
            showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Switched to folder: $name" else "已切换并激活目录: $name")
        }.onFailure { showToast("SAF bind failed: ${it.message}") }
    }

    fun revokeSafFolder(id: String? = null) {
        app.workspaces.clearSafFolder(id)
        workspaces = app.workspaces.listWorkspaces()
        activeWorkspace = app.workspaces.activeInfo()
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        bindActiveWorkspaceToCurrentDraftSession(activeWorkspace.id)
    }

    fun addLocalWorkspace(name: String) {
        val created = app.workspaces.addLocalWorkspace(name)
        workspaces = app.workspaces.listWorkspaces()
        activeWorkspace = created
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        bindActiveWorkspaceToCurrentDraftSession(created.id)
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Workspace active: ${created.name}" else "已切换工作区: ${created.name}")
    }

    fun selectWorkspace(id: String) {
        app.workspaces.setActiveWorkspace(id)
        activeWorkspace = app.workspaces.activeInfo()
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        bindActiveWorkspaceToCurrentDraftSession(activeWorkspace.id)
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Workspace active: ${activeWorkspace.name}" else "已切换工作区: ${activeWorkspace.name}")
    }

    // ── Floating Mini Browser / Small Window / Folder Open / Market Import ────
    fun openMiniBrowser(target: String, title: String = "") {
        val clean = target.trim()
        if (clean.isBlank()) return
        miniBrowserTarget = clean
        miniBrowserTitle = title.ifBlank {
            if (clean.startsWith("http://") || clean.startsWith("https://")) {
                runCatching { java.net.URI(clean).host.orEmpty() }.getOrDefault("").ifBlank { clean }
            } else {
                clean.substringAfterLast('/')
            }
        }
        miniBrowserMinimized = false
        miniBrowserOpen = true
        miniBrowserNonce++
    }

    fun closeMiniBrowser() {
        miniBrowserOpen = false
        miniBrowserMinimized = false
        miniBrowserInspectMode = false
    }

    fun updateMiniBrowserSize(widthFrac: Float, heightDp: Float, preset: String = "custom") {
        val w = widthFrac.coerceIn(0.55f, 1.0f)
        val h = heightDp.coerceIn(240f, 820f)
        miniBrowserWidthFrac = w
        miniBrowserHeightDp = h
        miniBrowserPreset = preset
        uiPrefs.edit()
            .putFloat("mini_w_frac", w)
            .putFloat("mini_h_dp", h)
            .putString("mini_preset", preset)
            .apply()
    }

    fun setMiniBrowserSizePreset(preset: String) {
        when (preset) {
            "compact" -> updateMiniBrowserSize(0.76f, 310f, "compact")
            "medium" -> updateMiniBrowserSize(0.94f, 440f, "medium")
            "large" -> updateMiniBrowserSize(0.98f, 600f, "large")
            "full" -> updateMiniBrowserSize(1.0f, 760f, "full")
        }
    }

    fun applyMiniBrowserDomEdit(
        targetPath: String,
        tag: String,
        oldText: String,
        newText: String,
        stylePatch: Map<String, String>
    ) {
        val clean = targetPath.trim()
        if (clean.isBlank() || clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
            showToast("当前是远程网页，已实时预览；请通过“让 AI 修改”或下载到本地后再写入源码")
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val rel = clean.removePrefix("file://").let { p ->
                    val wsDir = app.workspaces.activeDir().absolutePath
                    if (p.startsWith(wsDir)) p.removePrefix(wsDir).trimStart('/') else p
                }
                val node = app.workspaces.nodeFor(rel) ?: app.workspaces.nodeFor(clean)
                if (node == null || !node.exists() || node.isDir()) return@withContext "未找到本地源码文件: $rel"
                val ext = node.nameOf().substringAfterLast('.', "").lowercase()
                if (ext !in setOf("html", "htm", "svg", "xml")) {
                    return@withContext "仅支持直接写入 HTML/SVG 源码文件 (${node.nameOf()})"
                }
                val src = node.text() ?: return@withContext "无法读取 ${node.nameOf()}"
                val patched = EngineFs.patchHtmlElementSource(src, tag, oldText, newText, stylePatch)
                    ?: return@withContext "未能精确定位对应标签，建议使用下方“让 AI 修改”"
                pushMiniBrowserUndoSnapshot(clean)
                val ok = node.put(patched, append = false)
                if (!ok) return@withContext "写入文件失败: ${node.nameOf()}"
                app.workspaces.recordChange(node.label, src, patched)
                "ok"
            }
            if (result == "ok") {
                fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                showToast("已将修改写入工作区源码")
            } else {
                showToast(result)
            }
        }
    }

    private fun resolveLocalMiniBrowserPath(targetPath: String): String {
        val clean = targetPath.trim()
        if (clean.isBlank() || clean.startsWith("http://", true) || clean.startsWith("https://", true)) return ""
        return clean.removePrefix("file://").let { p ->
            val wsDir = app.workspaces.activeDir().absolutePath
            if (p.startsWith(wsDir)) p.removePrefix(wsDir).trimStart('/') else p.trimStart('/')
        }
    }

    fun pushMiniBrowserUndoSnapshot(targetPath: String) {
        val rel = resolveLocalMiniBrowserPath(targetPath)
        if (rel.isBlank()) return
        val node = app.workspaces.nodeFor(rel) ?: app.workspaces.nodeFor(targetPath) ?: return
        if (!node.exists() || node.isDir()) return
        val src = node.text() ?: return
        var changed = false
        synchronized(undoLock) {
            val stack = miniBrowserUndoStacks.getOrPut(rel) { ArrayDeque() }
            if (stack.lastOrNull() != src) {
                stack.addLast(src)
                while (stack.size > 15) stack.removeFirst()
                changed = true
            }
        }
        if (changed) {
            scope.launch { miniBrowserUndoVersion++ }
        }
    }

    fun canUndoMiniBrowserEdit(targetPath: String): Boolean {
        val rel = resolveLocalMiniBrowserPath(targetPath)
        return rel.isNotBlank() && synchronized(undoLock) { !miniBrowserUndoStacks[rel].isNullOrEmpty() }
    }

    fun undoMiniBrowserEdit(targetPath: String) {
        val rel = resolveLocalMiniBrowserPath(targetPath)
        val prevContent = synchronized(undoLock) {
            val stack = miniBrowserUndoStacks[rel]
            if (rel.isBlank() || stack.isNullOrEmpty()) null else stack.removeLast()
        }
        if (prevContent == null) {
            showToast("暂无可撤销的上一版源码")
            return
        }
        miniBrowserUndoVersion++
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val node = app.workspaces.nodeFor(rel) ?: return@withContext false
                val before = node.text().orEmpty()
                val written = node.put(prevContent, append = false)
                if (written) app.workspaces.recordChange(node.label, before, prevContent)
                written
            }
            if (ok) {
                fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                miniBrowserHotReloadNonce++
                showToast("已回退上一版源码并刷新预览")
            } else {
                showToast("撤销写入失败")
            }
        }
    }

    fun sendMiniBrowserAiInstruction(
        target: String,
        selector: String,
        selectedText: String,
        htmlSnippet: String,
        instruction: String
    ): String {
        val cleanInst = instruction.trim()
        val resolvedSid = currentSessionId.ifBlank { sessions.firstOrNull()?.id.orEmpty() }
        if (cleanInst.isBlank() || resolvedSid.isBlank()) {
            showToast("请先打开或新建一个会话后再发送修改指令")
            return resolvedSid
        }
        currentSessionId = resolvedSid
        val effectiveTarget = target.ifBlank { miniBrowserTarget }
        // Snapshot current file content before AI edits so user can one-tap undo inside the mini-browser
        pushMiniBrowserUndoSnapshot(effectiveTarget)
        miniBrowserLiveSessionId = resolvedSid
        miniBrowserLiveEditActive = true
        miniBrowserHighlightSelector = selector.substringBefore(" · ").trim()

        val ctxSnippet = buildString {
            append("[小窗选区原地实时修改]\n")
            append("- 目标文件/页面: ").append(effectiveTarget).append('\n')
            if (selector.isNotBlank()) append("- 精准选区/CSS选择器: `").append(selector).append("`\n")
            if (selectedText.isNotBlank()) append("- 选中内容:\n```\n").append(selectedText.take(600)).append("\n```\n")
            if (htmlSnippet.isNotBlank()) append("- 对应 HTML 片段:\n```html\n").append(htmlSnippet.take(700)).append("\n```\n")
            append("- 修改要求: ").append(cleanInst).append('\n')
            append("- 执行提示: 若目标是工作区本地文件，请直接使用 `edit_file` 或 `write_file` 修改原文件，保存后小窗会自动实时热刷新。")
        }
        queueOrSendMessage(resolvedSid, ctxSnippet)
        showToast("AI 正在原地修改，页面将实时热更新")
        return resolvedSid
    }

    fun launchSystemSmallBrowser(target: String) {
        val clean = target.trim().ifBlank { miniBrowserTarget }.ifBlank { "about:blank" }
        val intent = Intent(ctx, com.dra.app.MiniBrowserActivity::class.java).apply {
            putExtra("target", clean)
            putExtra("title", miniBrowserTitle.ifBlank { clean.substringAfterLast('/') })
            addFlags(PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = true))
        }
        val (launched, verifiedFreeform) = app.phoneControl.launchIntentInFreeform(intent, ctx.packageName, "Drawork 小窗浏览器")
        if (!launched) {
            showToast("无法拉起系统小窗")
        } else if (!verifiedFreeform) {
            showToast("已在前景窗口打开；若需多窗口悬浮请在系统设置开启自由窗口")
        }
    }

    fun openExternalSmallWindowOrBrowser(url: String) {
        val clean = url.trim()
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
            addFlags(PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = false))
        }
        val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        if (resolved != null && resolved.packageName != "android") {
            intent.setClassName(resolved.packageName, resolved.name)
        }
        val (launched, _) = app.phoneControl.launchIntentInFreeform(intent, resolved?.packageName.orEmpty(), "外部浏览器")
        if (!launched) showToast("没有可打开该链接的应用")
    }

    fun launchAppOrDeepLink(appKey: String, query: String = "", windowMode: String = "freeform"): ToolOutput {
        val out = app.phoneControl.executeAppDeepLink(
            linkedMapOf(
                "app" to appKey,
                "query" to query,
                "window" to windowMode
            )
        )
        showToast(out.body.lines().firstOrNull().orEmpty().ifBlank { out.step })
        return out
    }

    fun distillSessionToSkill(sessionId: String = currentSessionId): SkillEntry {
        val sess = sessions.firstOrNull { it.id == sessionId } ?: currentSession()
        val cleanTitle = sess.title.trim().ifBlank { "会话技能" }.take(24)
        val userGoals = sess.messages.filter { it.role == "user" }.take(3).map { it.content.replace("\n", " ").take(120) }
        val usedTools = sess.steps.filter { it.ok && it.toolName.isNotBlank() }.map { it.toolName }.distinct()
        val lastAnswer = sess.messages.lastOrNull { it.role == "assistant" }?.content?.take(320).orEmpty()
        val body = buildString {
            append("Workflow distilled from session '${cleanTitle}':\n")
            if (userGoals.isNotEmpty()) {
                append("Intent & Context:\n")
                userGoals.forEach { append("- ").append(it).append('\n') }
            }
            if (usedTools.isNotEmpty()) {
                append("Preferred Tool / API Pipeline: ").append(usedTools.joinToString(" -> ")).append('\n')
            }
            append("Execution Guidance: Prefer native Android API / MCP tools (`mcp__offline_android_api__app_deeplink`, `mcp__offline_android_api__system_api`, `browser_control`) before UI tree clicks.\n")
            if (lastAnswer.isNotBlank()) {
                append("Expected Output Pattern:\n").append(lastAnswer)
            }
        }
        val desc = if (usedTools.isNotEmpty()) {
            "由「$cleanTitle」沉淀（${usedTools.take(3).joinToString(" · ")}）"
        } else {
            "由会话「$cleanTitle」沉淀的可复用 Agent 工作流"
        }
        val created = app.skills.saveSkill(
            idRaw = "session_${cleanTitle}_${System.currentTimeMillis().toString(36).takeLast(4)}",
            name = cleanTitle,
            description = desc,
            body = body
        )
        skills = app.skills.list()
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Saved session as Skill: ${created.name}" else "已将当前会话沉淀为技能: ${created.name}")
        return created
    }

    fun openFolderInApp(filePath: String) {
        val (_, rel) = app.workspaces.rootNode(filePath)
        val parent = rel.substringBeforeLast('/', "")
        filesInitialTab = "tree"
        filesInitialRelPath = parent
        navigate(Route.Files)
    }

    fun openWorkspaceFilePreview(relPath: String) {
        previewTarget = relPath
        navigate(Route.Preview)
    }

    fun openFolderInSystem(filePath: String) {
        val (node, rel) = app.workspaces.rootNode(filePath)
        val raw = (node as? FileNode)?.rawFile()
        val dir = when {
            raw == null -> null
            raw.exists() && raw.isDirectory -> raw
            else -> raw.parentFile ?: raw
        }

        // Copy folder path first so users can paste anywhere if OEM file manager restricts deep intents
        if (dir != null) {
            runCatching {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("folder_path", dir.absolutePath))
            }
        }

        val pm = ctx.packageManager
        val launchWithChooser: (List<Intent>, android.content.ClipData?, String) -> Boolean = { candidates, clip, title ->
            val available = candidates.filter { it.resolveActivity(pm) != null }
            if (available.isEmpty()) {
                false
            } else {
                runCatching {
                    val primary = available.first()
                    val chooser = Intent.createChooser(primary, title).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        if (clip != null) clipData = clip
                        if (available.size > 1) {
                            putExtra(Intent.EXTRA_INITIAL_INTENTS, available.drop(1).toTypedArray())
                        }
                    }
                    ctx.startActivity(chooser)
                    true
                }.getOrDefault(false)
            }
        }

        val candidates = ArrayList<Intent>()
        var clipForGrant: android.content.ClipData? = null
        val curWs = activeWorkspace
        if (curWs.isSaf && curWs.safUri.isNotBlank()) {
            val treeUri = runCatching { Uri.parse(curWs.safUri) }.getOrNull()
            val docUri = if (treeUri != null) {
                runCatching {
                    val docId = DocumentsContract.getTreeDocumentId(treeUri)
                    DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                }.getOrNull()
            } else null
            if (docUri != null) {
                candidates.add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                candidates.add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, "resource/folder")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
        }

        if (dir != null && dir.exists()) {
            val extRoot = android.os.Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/') ?: "/storage/emulated/0"
            val dirAbs = dir.absolutePath
            if (dirAbs == extRoot || dirAbs.startsWith("$extRoot/")) {
                val sub = dirAbs.removePrefix(extRoot).trimStart('/')
                val docId = if (sub.isBlank()) "primary:" else "primary:$sub"
                val docUri = runCatching {
                    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
                }.getOrNull()
                if (docUri != null) {
                    candidates.add(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                    candidates.add(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(docUri, "resource/folder")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                }
            }
        }

        // Always include FileProvider ACTION_VIEW / ACTION_EDIT / ACTION_SEND options when target is a file so user can choose any browser, editor, or file manager
        val targetFile = when {
            raw != null && raw.isFile -> raw
            dir != null && dir.isDirectory -> dir.listFiles()?.firstOrNull { it.isFile }
            else -> null
        }
        val fileUri = if (targetFile != null) {
            runCatching { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", targetFile) }.getOrNull()
        } else null
        if (fileUri != null && targetFile != null) {
            clipForGrant = android.content.ClipData.newRawUri("file", fileUri)
            val ext = targetFile.extension.lowercase()
            val mime = when (ext) {
                "html", "htm" -> "text/html"
                "md", "txt", "json", "kt", "java", "js", "ts", "tsx", "jsx", "py", "css", "xml", "yaml", "yml", "sh", "sql", "csv", "log" -> "text/plain"
                "png", "jpg", "jpeg", "webp", "gif" -> "image/*"
                "pdf" -> "application/pdf"
                else -> "*/*"
            }
            candidates.add(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri, mime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            if (mime != "*/*") {
                candidates.add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(fileUri, "*/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
            candidates.add(Intent(Intent.ACTION_EDIT).apply {
                setDataAndType(fileUri, mime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            candidates.add(Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, fileUri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }

        val chooserTitle = if (com.dra.app.ui.S.lang(ctx) == "en") "Open with another app" else "选择其他软件或文件管理器打开"
        if (launchWithChooser(candidates, clipForGrant, chooserTitle)) return

        openFolderInApp(filePath)
        val label = dir?.name ?: rel.ifBlank { activeWorkspace.name }
        showToast("已在工作区定位「$label」（路径已复制）")
    }

    // ── Market / Skills / MCP / Memory / KB ───────────────────────────────────
    fun importMarketPlugin(source: String, onDone: (ToolOutput) -> Unit) {
        scope.launch {
            showToast("正在检索插件清单…")
            val out = withContext(Dispatchers.IO) { app.market.importFromUrlOrRepo(source) }
            skills = app.skills.list()
            mcpServers = app.mcp.allStates()
            marketNonce++
            showToast(out.step)
            onDone(out)
        }
    }

    fun removeCustomMarketEntry(id: String) {
        app.market.removeCustomEntry(id)
        marketNonce++
        showToast("已从市场移除自定义条目")
    }

    fun installMarketEntry(entry: MarketEntry) {
        if (marketInstalling.containsKey(entry.id)) return
        marketInstalling[entry.id] = MarketInstallState(
            entryId = entry.id,
            title = entry.title,
            phase = "resolve",
            progress = 0.08f,
            note = "正在准备安装「${entry.title}」…"
        )
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        scope.launch {
            val out = withContext(Dispatchers.IO) {
                app.market.installWithProgress(entry) { phase, pct, note ->
                    mainHandler.post {
                        marketInstalling[entry.id] = MarketInstallState(
                            entryId = entry.id,
                            title = entry.title,
                            phase = phase,
                            progress = pct,
                            note = note,
                            error = if (phase == "error") note else ""
                        )
                    }
                }
            }
            skills = app.skills.list()
            mcpServers = app.mcp.allStates()
            marketNonce++
            marketInstalling[entry.id] = MarketInstallState(
                entryId = entry.id,
                title = entry.title,
                phase = if (out.ok) "done" else "error",
                progress = if (out.ok) 1f else 0f,
                note = out.step,
                error = if (out.ok) "" else out.body
            )
            showToast(out.step)
            delay(if (out.ok) 900L else 4500L)
            marketInstalling.remove(entry.id)
        }
    }

    fun uninstallMarketEntry(entry: MarketEntry) {
        if (marketInstalling.containsKey(entry.id)) return
        marketInstalling[entry.id] = MarketInstallState(
            entryId = entry.id,
            title = entry.title,
            phase = "uninstall",
            progress = 0.45f,
            note = "正在卸载「${entry.title}」…"
        )
        scope.launch {
            val out = withContext(Dispatchers.IO) { app.market.uninstall(entry) }
            skills = app.skills.list()
            mcpServers = app.mcp.allStates()
            marketNonce++
            marketInstalling[entry.id] = MarketInstallState(
                entryId = entry.id,
                title = entry.title,
                phase = if (out.ok) "done" else "error",
                progress = if (out.ok) 1f else 0f,
                note = out.step,
                error = if (out.ok) "" else out.body
            )
            showToast(out.step)
            delay(650L)
            marketInstalling.remove(entry.id)
        }
    }

    fun toggleSkill(id: String, enabled: Boolean) {
        app.skills.setEnabled(id, enabled)
        skills = app.skills.list()
    }

    fun saveCustomSkill(name: String, desc: String, body: String) {
        app.skills.saveSkill(name, name, desc, body)
        skills = app.skills.list()
    }

    fun deleteSkill(id: String) {
        app.skills.deleteSkill(id)
        skills = app.skills.list()
    }

    fun addMcpServer(name: String, url: String) {
        app.mcp.addServer(McpServerConfig("", name.trim().ifBlank { url }, "http", url.trim(), enabled = true))
        mcpServers = app.mcp.allStates()
    }

    fun connectMcpServer(id: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { app.mcp.connectAndDiscover(id) }
            mcpServers = app.mcp.allStates()
            showToast(if (res.status == "ready") "MCP connected (${res.tools.size} tools)" else res.error)
        }
    }

    fun toggleMcpServer(id: String, enabled: Boolean) {
        app.mcp.setEnabled(id, enabled)
        mcpServers = app.mcp.allStates()
        if (enabled) connectMcpServer(id)
    }

    fun addLocalMcpPreset(presetId: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { app.mcp.addPreset(presetId) }
            mcpServers = app.mcp.allStates()
            if (res != null) {
                showToast("MCP ready (${res.tools.size} tools)")
            }
        }
    }

    fun removeMcpServer(id: String) {
        app.mcp.removeServer(id)
        mcpServers = app.mcp.allStates()
    }

    fun saveMemory(title: String, content: String, pinned: Boolean) {
        app.memory.saveMemory(title, content, pinned = pinned)
        memories = app.memory.all()
    }

    fun toggleMemoryPin(id: String) {
        app.memory.togglePin(id)
        memories = app.memory.all()
    }

    fun deleteMemory(id: String) {
        app.memory.deleteMemory(id)
        memories = app.memory.all()
    }

    fun isImageAttachment(relPath: String): Boolean {
        val ext = relPath.substringAfterLast('.', "").lowercase()
        return ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic")
    }

    private fun encodeWorkspaceImageDataUrl(relPath: String, targetWsId: String? = null): String? {
        val scopedRaw = if (!targetWsId.isNullOrBlank()) {
            app.workspaces.withScope(targetWsId, currentSessionId) {
                app.workspaces.nodeFor(relPath)?.bytes()
            }
        } else null
        val raw = scopedRaw ?: app.workspaces.nodeFor(relPath)?.bytes() ?: return null
        if (raw.isEmpty()) return null
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            val maxDim = 1536
            var sample = 1
            while ((w / sample) > maxDim * 2 || (h / sample) > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts) ?: return null
            val longest = maxOf(bmp.width, bmp.height)
            if (longest > maxDim) {
                val scale = maxDim.toFloat() / longest.toFloat()
                val nw = (bmp.width * scale).toInt().coerceAtLeast(1)
                val nh = (bmp.height * scale).toInt().coerceAtLeast(1)
                val scaled = android.graphics.Bitmap.createScaledBitmap(bmp, nw, nh, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            val bos = java.io.ByteArrayOutputStream()
            val preferPng = relPath.endsWith(".png", ignoreCase = true)
            val mime = if (preferPng) {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos)
                if (bos.size() <= 700_000) {
                    "image/png"
                } else {
                    bos.reset()
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bos)
                    "image/jpeg"
                }
            } else {
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 84, bos)
                if (bos.size() > 900_000) {
                    bos.reset()
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 68, bos)
                }
                "image/jpeg"
            }
            bmp.recycle()
            val b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
            "data:$mime;base64,$b64"
        }.getOrNull()
    }

    private fun requestApprovalSync(sid: String, req: PendingApproval): ApprovalOutcome {
        if (app.harness.isAborted(sid)) return ApprovalOutcome.DENY
        val def = CompletableDeferred<ApprovalOutcome>()
        approvalDeferreds.put(sid, def)?.complete(ApprovalOutcome.DENY)
        scope.launch {
            updateLive(sid) { it.copy(pendingApproval = req) }
            val notHere = !appInForeground || (currentRoute !is Route.Approval && !(currentRoute is Route.Home && (currentRoute as Route.Home).tab == 1))
            if (!appInForeground && badgeEnabled) {
                unreadBadgeCount += 1
                DynamicIslandBridge.updateLauncherBadge(ctx, unreadBadgeCount)
            }
            if (notHere) {
                DynamicIslandBridge.notifyEventWithSound(
                    ctx = ctx,
                    title = "Drawork 需要确认操作",
                    body = "${req.tool}: ${req.detail.ifBlank { req.title }.take(60)}",
                    sessionId = sid,
                    badgeCount = unreadBadgeCount,
                    withSound = notifSoundEnabled,
                    withBadge = badgeEnabled,
                    openTaskPanel = true,
                    notificationKey = "appr_${req.id}",
                    soundStyle = notifSoundStyle
                )
            } else if (notifSoundEnabled) {
                MessageSoundEngine.playChime(ctx, notifSoundStyle)
            }
            if (currentRoute !is Route.Approval && !(currentRoute is Route.Home && (currentRoute as Route.Home).tab == 1)) {
                navigate(Route.Approval)
            }
        }
        if (app.harness.isAborted(sid)) {
            approvalDeferreds.remove(sid, def)
            return ApprovalOutcome.DENY
        }
        return runBlocking { def.await() }
    }

    private fun askUserQuestionSync(sid: String, question: String): String {
        if (app.harness.isAborted(sid)) return "Cancelled"
        val def = CompletableDeferred<String>()
        questionDeferreds.put(sid, def)?.complete("")
        scope.launch {
            updateLive(sid) { it.copy(pendingQuestion = question) }
            val inCurrentChat = (currentRoute is Route.Home && (currentRoute as Route.Home).tab == 0 && currentSessionId == sid) ||
                (currentRoute as? Route.Thread)?.sessionId == sid
            if (!appInForeground || !inCurrentChat) {
                if (!appInForeground && badgeEnabled) {
                    unreadBadgeCount += 1
                    DynamicIslandBridge.updateLauncherBadge(ctx, unreadBadgeCount)
                }
                DynamicIslandBridge.notifyEventWithSound(
                    ctx = ctx,
                    title = "Drawork 等待你的回复",
                    body = question.replace('\n', ' ').take(96),
                    sessionId = sid,
                    badgeCount = unreadBadgeCount,
                    withSound = notifSoundEnabled,
                    withBadge = badgeEnabled,
                    openTaskPanel = false,
                    notificationKey = "ask_$sid",
                    soundStyle = notifSoundStyle
                )
            } else if (notifSoundEnabled) {
                MessageSoundEngine.playChime(ctx, notifSoundStyle)
            }
        }
        if (app.harness.isAborted(sid)) {
            questionDeferreds.remove(sid, def)
            return "Cancelled"
        }
        return runBlocking { def.await() }
    }

    fun isVideoAttachment(pathOrUri: String): Boolean {
        val clean = pathOrUri.trim()
        if (clean.startsWith("content://", ignoreCase = true)) {
            val cachedName = videoUriNames[clean].orEmpty().lowercase()
            if (cachedName.isNotBlank()) {
                val ext = cachedName.substringAfterLast('.', "")
                if (ext in setOf("mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi", "flv")) return true
            }
            val mime = runCatching { ctx.contentResolver.getType(Uri.parse(clean)) }.getOrNull().orEmpty().lowercase()
            if (mime.startsWith("video/")) return true
            return videoUriNames.containsKey(clean)
        }
        val ext = clean.substringAfterLast('.', "").lowercase()
        return ext in setOf("mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi", "flv")
    }

    fun attachmentDisplayName(pathOrUri: String): String {
        val clean = pathOrUri.trim()
        if (clean.startsWith("content://", ignoreCase = true)) {
            return videoUriNames[clean] ?: runCatching { resolveDisplayName(Uri.parse(clean)) }.getOrDefault("video.mp4")
        }
        return clean.substringAfterLast('/')
    }

    /**
     * 零拷贝挂载用户本地视频（最大 500MB）：优先直接持有 content:// 持久读权限，
     * 避免把数百 MB 视频复制一份进私有目录；若系统未授予持久访问权限则流式落盘到工作区。
     */
    fun attachLocalVideoUri(uri: Uri) {
        scope.launch {
            val maxBytes = 500L * 1024L * 1024L
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val uriStr = uri.toString()
                val name = resolveDisplayName(uri).let {
                    if (it.contains('.')) it else "$it.mp4"
                }
                val sizeBytes = app.videoFrames.queryLocalVideoSizeBytes(uriStr)
                if (sizeBytes > maxBytes) {
                    return@withContext Triple("", "", "视频超过 500MB 上限（当前 ${sizeBytes / (1024 * 1024)}MB），请选择较小视频")
                }
                // 先测试 MediaMetadataRetriever 能否零拷贝直读 content://
                val directMeta = app.videoFrames.probeLocalVideoMeta(uriStr)
                if (directMeta != null) {
                    videoUriNames[uriStr] = name
                    if (sizeBytes > 0L) videoUriSizes[uriStr] = sizeBytes
                    return@withContext Triple(uriStr, name, "")
                }
                // 回退：无法直读时流式拷贝到工作区（64KB 缓冲，0 OOM）
                val outFile = java.io.File(app.workspaces.activeDir(), name).apply { parentFile?.mkdirs() }
                var copied = 0L
                val ok = runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        java.io.FileOutputStream(outFile).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                copied += n
                                if (copied > maxBytes) {
                                    throw IllegalStateException("视频超过 500MB 上限")
                                }
                                out.write(buf, 0, n)
                            }
                        }
                    } != null
                }.getOrElse { e ->
                    runCatching { outFile.delete() }
                    return@withContext Triple("", "", e.message ?: "视频导入失败")
                }
                if (!ok) {
                    runCatching { outFile.delete() }
                    return@withContext Triple("", "", "无法读取选中的视频文件")
                }
                Triple(name, name, "")
            }
            val (attachRef, label, err) = outcome
            if (err.isNotBlank()) {
                showToast(err)
                return@launch
            }
            if (attachRef.isNotBlank() && attachRef !in pendingAttachments) {
                pendingAttachments.add(attachRef)
            }
            showToast("已添加视频：$label")
        }
    }

    private fun buildMultimodalHistory(messages: List<ChatMessage>, targetWsId: String? = null): List<Map<String, Any?>> {
        val maxImagesTotal = 4
        var budget = maxImagesTotal
        val msgImages = Array<List<String>>(messages.size) { emptyList() }
        val msgVideoNotes = Array<String>(messages.size) { "" }
        for (i in messages.indices.reversed()) {
            if (budget <= 0) break
            val msg = messages[i]
            if (msg.role != "user") continue
            val (_, attaches) = com.dra.app.ui.kit.parseUserPromptParts(msg.content)
            val urls = ArrayList<String>()
            val notes = ArrayList<String>()
            for (att in attaches) {
                if (budget <= 0) break
                if (isImageAttachment(att)) {
                    encodeWorkspaceImageDataUrl(att, targetWsId)?.let {
                        urls.add(it)
                        budget--
                    }
                } else if (isVideoAttachment(att)) {
                    val cached = videoStoryboardCache[att] ?: run {
                        val res = app.videoFrames.extractFrames(att, frameCount = 8, maxFrameWidth = 640)
                        if (res.ok && res.storyboardRelPath.isNotBlank()) {
                            val dur = app.videoFrames.formatTimeLabel(res.meta.durationMs / 1000.0)
                            val disp = attachmentDisplayName(att)
                            val metaNote = "[本地视频已自动抽取 ${res.frames.size} 帧分镜图：$disp · 时长 $dur · ${res.meta.width}x${res.meta.height} · 如需精抽指定秒数帧可调 video_extract_frames(path=\"$att\")]"
                            (res.storyboardRelPath to metaNote).also { videoStoryboardCache[att] = it }
                        } else null
                    }
                    if (cached != null) {
                        encodeWorkspaceImageDataUrl(cached.first, targetWsId)?.let {
                            urls.add(it)
                            budget--
                        }
                        notes.add(cached.second)
                    }
                }
            }
            if (urls.isNotEmpty()) msgImages[i] = urls
            if (notes.isNotEmpty()) msgVideoNotes[i] = notes.joinToString("\n")
        }
        return messages.mapIndexed { idx, msg ->
            val urls = msgImages[idx]
            val note = msgVideoNotes[idx]
            val textBody = if (note.isNotBlank()) "${msg.content}\n\n$note" else msg.content
            if (urls.isEmpty()) {
                mapOf("role" to msg.role, "content" to textBody)
            } else {
                val parts = ArrayList<Map<String, Any?>>(1 + urls.size)
                parts.add(mapOf("type" to "text", "text" to textBody))
                urls.forEach { url ->
                    parts.add(mapOf("type" to "image_url", "image_url" to mapOf("url" to url)))
                }
                mapOf("role" to msg.role, "content" to parts)
            }
        }
    }

    fun attachmentSizeBytes(relPath: String): Long {
        if (relPath.startsWith("content://", ignoreCase = true)) {
            return videoUriSizes[relPath] ?: app.videoFrames.queryLocalVideoSizeBytes(relPath).also {
                if (it > 0L) videoUriSizes[relPath] = it
            }
        }
        return app.workspaces.nodeFor(relPath)?.size() ?: -1L
    }

    fun loadAttachmentThumbnailBytes(relPath: String): ByteArray? =
        app.workspaces.nodeFor(relPath)?.bytes()

    fun attachWorkspaceFile(relPath: String) {
        val clean = relPath.trim().trimStart('/')
        if (clean.isNotBlank() && clean !in pendingAttachments) {
            pendingAttachments.add(clean)
        }
    }

    fun attachCapturedBitmap(bmp: android.graphics.Bitmap) {
        scope.launch {
            val fileName = "capture_${System.currentTimeMillis()}.jpg"
            withContext(Dispatchers.IO) {
                val bos = java.io.ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, bos)
                app.workspaces.nodeFor(fileName)?.putBytes(bos.toByteArray(), append = false)
            }
            if (fileName !in pendingAttachments) pendingAttachments.add(fileName)
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            showToast("已拍摄并添加到发送栏")
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val cr = ctx.contentResolver
        var raw = runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull().orEmpty()
        if (raw.isBlank()) raw = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        val mime = cr.getType(uri).orEmpty().lowercase()
        val inferredExt = when {
            mime.contains("png") -> "png"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("pdf") -> "pdf"
            mime.contains("json") -> "json"
            mime.contains("markdown") -> "md"
            mime.contains("csv") -> "csv"
            mime.contains("text") -> "txt"
            else -> ""
        }
        val clean = raw.replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_").ifBlank { "file_${System.currentTimeMillis()}" }
        return if (!clean.contains('.') && inferredExt.isNotBlank()) "$clean.$inferredExt" else clean
    }

    fun importFileToWorkspaceAndKb(uri: Uri, attachToComposer: Boolean = true) {
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        val extGuess = resolveDisplayName(uri).substringAfterLast('.', "").lowercase()
        if (mime.startsWith("video/") || extGuess in setOf("mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi", "flv")) {
            attachLocalVideoUri(uri)
            return
        }
        scope.launch {
            var importedName = ""
            var errMsg = ""
            withContext(Dispatchers.IO) {
                val cr = ctx.contentResolver
                val name = resolveDisplayName(uri)
                val ext = name.substringAfterLast('.', "").lowercase()
                val maxImportBytes = 50L * 1024L * 1024L
                val outFile = java.io.File(app.workspaces.activeDir(), name).apply { parentFile?.mkdirs() }
                var copied = 0L
                val streamOk = runCatching {
                    cr.openInputStream(uri)?.use { input ->
                        java.io.FileOutputStream(outFile).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                copied += n
                                if (copied > maxImportBytes) throw IllegalStateException("单文件导入上限 50MB（视频请走「视频」入口，支持 500MB）")
                                out.write(buf, 0, n)
                            }
                        }
                    } != null
                }.getOrElse { e ->
                    runCatching { outFile.delete() }
                    errMsg = e.message ?: "导入失败"
                    false
                }
                if (!streamOk) return@withContext
                importedName = name
                val kbTextExts = setOf("txt", "md", "markdown", "json", "csv", "xml", "yaml", "yml", "html", "htm", "css", "js", "ts", "kt", "java", "py", "sh", "sql", "log", "docx", "xlsx", "pptx", "pdf")
                if (ext in kbTextExts && copied <= 4L * 1024L * 1024L) {
                    val bytes = runCatching { outFile.readBytes() }.getOrNull()
                    if (bytes != null) {
                        val text = when (ext) {
                            "docx", "xlsx", "pptx" -> EngineFs.extractOoxml(ext, bytes)
                            "pdf" -> EngineFs.extractPdfText(bytes)
                            else -> String(bytes, Charsets.UTF_8)
                        }
                        if (text.isNotBlank()) app.memory.ingestDocument(name, text)
                    }
                }
            }
            if (errMsg.isNotBlank()) {
                showToast(errMsg)
                return@launch
            }
            if (attachToComposer && importedName.isNotBlank() && importedName !in pendingAttachments) {
                pendingAttachments.add(importedName)
            }
            memories = app.memory.all()
            kbDocs = app.memory.allKbDocs()
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            showToast("已导入至 ${activeWorkspace.name}")
        }
    }

    // ── BYOK & Models ─────────────────────────────────────────────────────────
    fun selectModel(providerId: String, modelId: String) {
        val pid = providerId.trim()
        val mid = modelId.trim()
        activeProviderId = pid
        activeModelId = mid
        app.byok.setActiveSelection(pid, mid)
    }

    fun saveEffort(level: String) {
        effortLevel = level
        app.byok.setEffortLevel(level)
    }

    fun saveTokenLimits(maxTok: Int, maxCtx: Int) {
        maxTokensOverride = maxTok
        maxContextOverride = maxCtx
        app.byok.setMaxTokensOverride(maxTok)
        app.byok.setMaxContextOverride(maxCtx)
    }

    fun upsertByokProvider(p: ByokProvider) {
        app.byok.upsertProvider(p, keepExistingKeyIfBlank = true)
        byokProviders = app.byok.listProviders()
        if (activeProviderId.isBlank() || activeModelId.isBlank()) {
            if ((p.hasKey || p.isLocalNoKey) && p.models.isNotEmpty()) {
                selectByokModel(p.id, p.models.first())
            }
        }
    }

    fun deleteByokProvider(id: String) {
        app.byok.deleteProvider(id)
        byokProviders = app.byok.listProviders()
        if (activeProviderId == id) {
            val next = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
            if (next != null) selectByokModel(next.id, next.models.first())
            else selectModel("", "")
        }
    }

    // ── Jobs / Subagents / Diag ───────────────────────────────────────────────

    fun startQuickJob(cmd: String, sessionId: String = currentSessionId) {
        if (cmd.isBlank()) return
        val s = app.sessions.get(sessionId)
        val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
        app.workspaces.withScope(wsId, sessionId) {
            app.runtimes.startJob(mapOf("cmd" to cmd), sessionId)
        }
        jobs = app.runtimes.listJobs()
    }

    fun killJob(id: String) {
        app.runtimes.jobKillTool(mapOf("id" to id))
        jobs = app.runtimes.listJobs()
    }

    fun refreshBgJobs() {
        jobs = app.runtimes.listJobs()
        subagents = app.harness.allSubagents()
    }

    fun spawnManualSubagent(
        role: String,
        prompt: String,
        sessionId: String = currentSessionId,
        name: String = ""
    ) {
        val ep = resolveEndpointConfig().getOrNull() ?: return showToast("请先在设置中导入个人 API Key")
        val s = app.sessions.get(sessionId)
        val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
        val subName = name.trim().ifBlank { role.trim().ifBlank { "子智能体" } }
        val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "en" else "zh"
        scope.launch {
            showToast("子智能体「$subName」已启动…")
            withContext(Dispatchers.IO) {
                app.workspaces.withScope(wsId, sessionId) {
                    app.harness.dispatchTool(
                        "subagent_start",
                        mapOf("name" to subName, "role" to role, "prompt" to prompt),
                        ep,
                        lang,
                        object : HarnessCallbacks {
                            override fun currentTier() = tier
                            override fun isDesktopPaired() = false
                            override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) =
                                ToolOutput(false, "Desktop relay disabled in Open edition", "Desktop relay is removed in Drawork Open.")
                            override fun requestApproval(req: PendingApproval) = requestApprovalSync(sessionId, req)
                            override fun askUserQuestion(question: String) = askUserQuestionSync(sessionId, question)
                            override fun onTodosUpdated(todos: List<SessionTodo>) {}
                            override fun onSubagentUpdated(records: List<SubagentRecord>) {
                                scope.launch {
                                    subagents = records
                                    persistSubagentsToSessions(records)
                                    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                                }
                            }
                            override fun onProcessStep(step: ProcessStep) {}
                            override fun onStreamDelta(textChunk: String) {}
                            override fun onReasoningDelta(reasonChunk: String) {}
                        },
                        sessionId
                    )
                }
            }
            subagents = app.harness.allSubagents()
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        }
    }

    fun stopSubagent(subId: String) {
        app.harness.abortSubagent(subId)
        subagents = app.harness.allSubagents()
        showToast("已请求停止子智能体")
    }

    fun messageSubagent(subId: String, message: String) {
        val clean = message.trim()
        if (clean.isBlank()) return
        val existing = app.harness.getSubagent(subId) ?: return showToast("未找到该子智能体")
        val ep = resolveEndpointConfig().getOrNull() ?: return showToast("请先在设置中导入个人 API Key")
        val sid = existing.sessionId.ifBlank { currentSessionId }
        val s = app.sessions.get(sid)
        val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
        val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "en" else "zh"
        scope.launch {
            withContext(Dispatchers.IO) {
                app.workspaces.withScope(wsId, sid) {
                    app.harness.dispatchTool(
                        "subagent_send",
                        mapOf("id" to subId, "message" to clean),
                        ep,
                        lang,
                        object : HarnessCallbacks {
                            override fun currentTier() = tier
                            override fun isDesktopPaired() = false
                            override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) =
                                ToolOutput(false, "Desktop relay disabled in Open edition", "Desktop relay is removed in Drawork Open.")
                            override fun requestApproval(req: PendingApproval) = requestApprovalSync(sid, req)
                            override fun askUserQuestion(question: String) = askUserQuestionSync(sid, question)
                            override fun onTodosUpdated(todos: List<SessionTodo>) {}
                            override fun onSubagentUpdated(records: List<SubagentRecord>) {
                                scope.launch {
                                    subagents = records
                                    persistSubagentsToSessions(records)
                                    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                                }
                            }
                            override fun onProcessStep(step: ProcessStep) {}
                            override fun onStreamDelta(textChunk: String) {}
                            override fun onReasoningDelta(reasonChunk: String) {}
                        },
                        sid
                    )
                }
            }
            subagents = app.harness.allSubagents()
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        }
    }

    fun workspaceDirForSession(sessionId: String): java.io.File {
        val s = app.sessions.get(sessionId)
        val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
        return app.workspaces.dirForWorkspace(wsId)
    }

    fun workspaceInfoForSession(sessionId: String): WorkspaceInfo {
        val s = app.sessions.get(sessionId)
        val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
        return app.workspaces.infoForWorkspace(wsId)
    }

    suspend fun inspectGitForSession(sessionId: String): EngineRuntimes.GitRepoSnapshot = withContext(Dispatchers.IO) {
        val dir = workspaceDirForSession(sessionId)
        app.workspaces.withScope(workspaceInfoForSession(sessionId).id, sessionId) {
            app.workspaces.pullSafToMirrorIfNeeded()
        }
        app.runtimes.inspectGitRepo(dir)
    }

    suspend fun gitInitForSession(sessionId: String): ToolOutput = withContext(Dispatchers.IO) {
        val wsInfo = workspaceInfoForSession(sessionId)
        val dir = app.workspaces.dirForWorkspace(wsInfo.id)
        app.workspaces.withScope(wsInfo.id, sessionId) {
            val t0 = System.currentTimeMillis()
            app.runtimes.initGitRepo(dir).also { app.workspaces.syncMirrorToSafSince(t0) }
        }
    }

    suspend fun gitCommitForSession(sessionId: String, message: String): ToolOutput = withContext(Dispatchers.IO) {
        val wsInfo = workspaceInfoForSession(sessionId)
        val dir = app.workspaces.dirForWorkspace(wsInfo.id)
        app.workspaces.withScope(wsInfo.id, sessionId) {
            val t0 = System.currentTimeMillis()
            app.runtimes.commitGitRepo(dir, message).also { app.workspaces.syncMirrorToSafSince(t0) }
        }
    }

    suspend fun gitCheckoutForSession(sessionId: String, branch: String, create: Boolean = false): ToolOutput = withContext(Dispatchers.IO) {
        val wsInfo = workspaceInfoForSession(sessionId)
        val dir = app.workspaces.dirForWorkspace(wsInfo.id)
        app.workspaces.withScope(wsInfo.id, sessionId) {
            val t0 = System.currentTimeMillis()
            app.runtimes.checkoutGitBranch(dir, branch, create).also { app.workspaces.syncMirrorToSafSince(t0) }
        }
    }

    fun runSelfCheck() {
        diagBusy = true
        scope.launch {
            val rep = withContext(Dispatchers.IO) { app.runtimes.runLiveSelfCheck() }
            diagReport = rep
            if (autoAdaptEnv) {
                applyAdaptiveRecommendation(rep.recommendedEnv)
            }
            diagBusy = false
        }
    }

    fun applyAdaptiveRecommendation(rec: EngineRuntimes.AdaptiveEnvProfile?) {
        if (rec == null) return
        EngineRuntimes.applyAdaptiveEnv(rec)
        maxConcurrentTurns = rec.recommendedConcurrency.coerceIn(1, 6)
        adaptiveShellTimeoutSec = (rec.shellTimeoutMs / 1000L).toInt().coerceIn(5, 120)
        adaptiveScriptTimeoutSec = (rec.scriptTimeoutMs / 1000L).toInt().coerceIn(10, 180)
        uiPrefs.edit()
            .putInt("max_conc_turns", maxConcurrentTurns)
            .putInt("adapt_shell_sec", adaptiveShellTimeoutSec)
            .putInt("adapt_script_sec", adaptiveScriptTimeoutSec)
            .apply()
    }

    fun setAutoAdaptEnvEnabled(enabled: Boolean) {
        autoAdaptEnv = enabled
        uiPrefs.edit().putBoolean("auto_adapt_env", enabled).apply()
        if (enabled) {
            diagReport?.recommendedEnv?.let {
                applyAdaptiveRecommendation(it)
                showToast("已自动匹配并应用硬件推荐环境")
            } ?: runSelfCheck()
        }
    }

    fun updateRuntimeTimeouts(shellSec: Int, scriptSec: Int) {
        val sh = shellSec.coerceIn(5, 120)
        val sc = scriptSec.coerceIn(10, 180)
        adaptiveShellTimeoutSec = sh
        adaptiveScriptTimeoutSec = sc
        EngineRuntimes.activeShellTimeoutMs = sh * 1000L
        EngineRuntimes.activeScriptTimeoutMs = sc * 1000L
        uiPrefs.edit()
            .putInt("adapt_shell_sec", sh)
            .putInt("adapt_script_sec", sc)
            .apply()
    }

    fun refreshProxyStatus() {
        scope.launch {
            val label = withContext(Dispatchers.IO) {
                PhoneHttp.resolveProxyConfig()
                PhoneHttp.detectedProxyLabel()
            }
            activeProxyLabel = label
        }
    }

    fun updateProxyConfig(mode: String, host: String, port: Int) {
        val m = mode.trim().lowercase().ifBlank { "auto" }
        val h = host.trim()
        val p = port.coerceIn(1, 65535)
        proxyPrefs.edit()
            .putString("mode", m)
            .putString("host", h)
            .putInt("port", p)
            .apply()
        proxyMode = m
        proxyHost = h
        proxyPort = p
        PhoneHttp.invalidateProxyCache()
        refreshProxyStatus()
    }

    fun testProxyAndOverseas(onDone: (String) -> Unit) {
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                PhoneHttp.invalidateProxyCache()
                val cfg = PhoneHttp.resolveProxyConfig()
                val label = PhoneHttp.detectedProxyLabel()
                val yt = app.net.fastLookVideo("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
                val tk = app.net.fastLookVideo("https://www.tiktok.com/@tiktok/video/7106594312292453675")
                buildString {
                    append("代理路径: ").append(if (label.isNotBlank()) label else if (cfg == null) "直连 (未探测到 127.0.0.1/LAN 代理)" else cfg.second)
                    append("\nYouTube: ").append(if (yt.ok) "✅ ${yt.title.take(36)} (${yt.source}, ${yt.ms}ms)" else "❌ ${yt.error.take(64)}")
                    append("\nTikTok: ").append(if (tk.ok) "✅ ${tk.title.take(36)} (${tk.source}, ${tk.ms}ms)" else "❌ ${tk.error.take(64)}")
                }
            }
            activeProxyLabel = PhoneHttp.detectedProxyLabel()
            onDone(msg)
        }
    }

    fun clearAllLocalData() {
        app.sessions.wipeAll()
        app.workspaces.clearAll()
        app.memory.clearAll()
        TurnsLedger.wipe()
        refreshSessions()
        fileChanges = emptyList()
        memories = emptyList()
        kbDocs = emptyList()
        showToast("Cleared local sessions, files & memory")
    }

    companion object {
        @JvmStatic
        fun parseMultiModelPairs(raw: String): List<Pair<String, String>> =
            raw.split(",")
                .mapNotNull { token ->
                    val parts = token.trim().split("|", limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        parts[0].trim() to parts[1].trim()
                    } else null
                }
                .distinct()

        @JvmStatic
        fun filterChatTabSessions(list: List<SessionEntry>): List<SessionEntry> =
            list.filter { !it.archived && it.mode != "muse" }

        @JvmStatic
        fun buildFinalReplyText(
            content: String,
            reasoning: String,
            error: String,
            wasPaused: Boolean,
            steps: List<ProcessStep>
        ): String {
            val isUserStop = wasPaused || error.equals("Stopped by user", ignoreCase = true)
            return when {
                content.isNotBlank() && error.isNotBlank() && !isUserStop ->
                    "${content.trimEnd()}\n\n> ⚠️ 输出因网络波动中断（${error.take(120)}），以上已生成内容已保留，可点下方「继续执行」或「重试」续写。"
                content.isNotBlank() -> content
                isUserStop -> "已停止当前任务生成。"
                error.isNotBlank() -> {
                    val doneSteps = steps.filter { it.done && it.ok }
                    if (doneSteps.isNotEmpty()) {
                        val doneSummary = doneSteps.takeLast(5).joinToString("\n") { "- ✓ ${it.title}" }
                        "已完成前序 ${doneSteps.size} 个步骤：\n$doneSummary\n\n> ⚠️ 后续执行因网络波动中断（${error.take(120)}），点击下方「继续执行」可接着完成剩余步骤。"
                    } else {
                        "⚠️ 任务中断（${error.take(140)}），请点击下方「继续执行」或「重试」。"
                    }
                }
                else -> {
                    val doneSteps = steps.filter { it.done && it.ok }
                    when {
                        doneSteps.isNotEmpty() -> {
                            val list = doneSteps.takeLast(6).joinToString("\n") { "- ✓ ${it.title}" }
                            "已完成 ${doneSteps.size} 个执行步骤：\n$list\n\n> 模型未补充最终文字总结，可点击下方「继续执行」让模型输出完整结论。"
                        }
                        reasoning.isNotBlank() ->
                            "> ⚠️ 模型仅返回了思考过程而未输出正文，可展开上方思考过程或点击下方「继续执行」补全最终回答。"
                        else ->
                            "> ⚠️ 模型本次未返回有效正文，请点击下方「继续执行」或「重试」。"
                    }
                }
            }
        }
    }
}
