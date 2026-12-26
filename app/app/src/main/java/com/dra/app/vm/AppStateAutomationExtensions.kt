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

fun AppState.addScheduledTask(
    title: String,
    kind: String,
    prompt: String,
    watchUrl: String = "",
    intervalMinutes: Int = 720,
    notifyAlways: Boolean = false
) {
    app.scheduler.addOrUpdate(title, kind, prompt, watchUrl, intervalMinutes, notifyAlways = notifyAlways)
    scheduledTasks = app.scheduler.list()
    showToast(if (isZh()) "已创建定时任务：$title（已启用 Alarm + 后台双通道保活）" else "Scheduled task created: $title")
}

fun AppState.canScheduleExactAlarms(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    return runCatching {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
        am?.canScheduleExactAlarms() == true
    }.getOrDefault(false)
}

fun AppState.openExactAlarmSettings() {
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

fun AppState.toggleScheduledTask(id: String, enabled: Boolean) {
    app.scheduler.toggle(id, enabled)
    scheduledTasks = app.scheduler.list()
}

fun AppState.deleteScheduledTask(id: String) {
    app.scheduler.delete(id)
    scheduledTasks = app.scheduler.list()
}

fun AppState.runScheduledTaskNow(id: String) {
    scope.launch {
        showToast(if (isZh()) "正在立即执行定时任务…" else "Running scheduled task…")
        val (ok, msg) = withContext(Dispatchers.IO) { app.scheduler.executeTaskSync(id, manual = true) }
        scheduledTasks = app.scheduler.list()
        refreshSessions()
        showToast(if (ok) (if (isZh()) "执行完成：${msg.take(36)}" else "Done: ${msg.take(36)}") else msg.take(48))
    }
}

fun AppState.addSubagentTemplate(name: String, role: String, defaultPrompt: String) {
    app.subagentTemplates.addCustom(name, role, defaultPrompt)
    subagentTemplates = app.subagentTemplates.list()
    showToast(if (isZh()) "已保存子智能体模板 @$name" else "Saved subagent template @$name")
}

fun AppState.deleteSubagentTemplate(id: String) {
    app.subagentTemplates.deleteCustom(id)
    subagentTemplates = app.subagentTemplates.list()
}

fun AppState.spawnTemplateSubagent(tpl: SubagentTemplate, userFocus: String = "", sessionId: String = currentSessionId) {
    val zh = com.dra.app.ui.S.lang(app) != "en"
    val dPrompt = tpl.displayPrompt(zh)
    val fullPrompt = buildString {
        if (dPrompt.isNotBlank()) append(dPrompt).append('\n')
        if (userFocus.isNotBlank()) append(if (zh) "本次任务重点：" else "Focus: ").append(userFocus.trim())
    }.trim().ifBlank {
        if (zh) "请基于当前会话与工作区开展专项分析。" else "Analyze the current session and workspace carefully."
    }
    spawnManualSubagent(role = tpl.displayRole(zh), prompt = fullPrompt, sessionId = sessionId, name = tpl.displayName(zh))
}

fun AppState.persistSubagentsToSessions(records: List<SubagentRecord>) {
    val bySession = records.groupBy { it.sessionId.ifBlank { currentSessionId } }
    bySession.forEach { (sid, list) ->
        if (app.sessions.get(sid) != null) {
            app.sessions.update(sid) { cur -> cur.copy(subagents = list) }
        }
    }
    val runningSubs = records.filter { it.status == "running" }
    if (runningSubs.isNotEmpty()) {
        val lead = runningSubs.first()
        val zh = isZh()
        val stepSummary = runningSubs.take(3).map { s ->
            IslandStepSummary(
                if (zh) "${s.displayName} (${s.steps.size}步)" else "${s.displayName} (${s.steps.size} steps)",
                done = false, ok = true
            )
        }
        LocalRunService.updateProgress(
            ctx = ctx,
            title = if (zh) "Drawork · ${runningSubs.size} 个子智能体执行中" else "Drawork · ${runningSubs.size} Subagent(s) Running",
            body = "${lead.displayName}: ${lead.steps.lastOrNull()?.title ?: lead.prompt.take(36)}",
            done = records.count { it.status == "done" },
            total = records.size.coerceAtLeast(1),
            badgeCount = unreadBadgeCount,
            sessionId = lead.sessionId.ifBlank { currentSessionId },
            steps = stepSummary
        )
    }
}

fun AppState.adoptSubagentToThread(subId: String, continueWithAi: Boolean = false) {
    val sub = app.harness.getSubagent(subId) ?: subagents.firstOrNull { it.id == subId } ?: return
    val zh = isZh()
    if (sub.output.isBlank()) {
        showToast(if (zh) "该子智能体暂无可采纳的输出" else "No output to adopt from this subagent")
        return
    }
    val sid = sub.sessionId.takeIf { it.isNotBlank() && app.sessions.get(it) != null } ?: currentSessionId
    val adoptedContent = buildString {
        append(if (zh) "### 已采纳子智能体「" else "### Adopted Subagent '")
            .append(sub.displayName)
            .append(if (zh) "」结论\n\n" else "' Result\n\n")
        append(sub.output.trim())
    }
    if (continueWithAi) {
        closeInspectorDrawers()
        val followUp = if (zh) "请基于子智能体「${sub.displayName}」的以下调研/执行结果继续推进下一步：\n\n${sub.output.take(3500)}"
            else "Continue from subagent '${sub.displayName}' findings below:\n\n${sub.output.take(3500)}"
        queueOrSendMessage(sid, followUp)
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
        showToast(if (isZh()) "已将「${sub.displayName}」结论采纳到主对话" else "Adopted '${sub.displayName}' output into thread")
    }
}

fun AppState.recallAndEditUserMessage(sessionId: String, msgIdx: Int): String? {
    if (isSessionRunning(sessionId)) {
        showToast(if (isZh()) "请先停止当前回复后再撤回重编" else "Stop active reply before editing message")
        return null
    }
    val s = app.sessions.get(sessionId) ?: return null
    if (msgIdx !in s.messages.indices || s.messages[msgIdx].role != "user") return null
    val original = s.messages[msgIdx].content
    val cleanText = com.dra.app.ui.kit.parseUserPromptParts(original).body.ifBlank { original }
    app.sessions.update(sessionId) { cur -> cur.copy(messages = cur.messages.take(msgIdx)) }
    refreshSessions()
    composerDraftOverride = cleanText
    showToast(if (isZh()) "已撤回到输入框，修改后可直接重发" else "Restored to composer for editing")
    return cleanText
}

fun AppState.saveDoodledBitmap(relPath: String, bmp: Bitmap) {
    scope.launch {
        val ok = withContext(Dispatchers.IO) {
            try {
                val bos = java.io.ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                app.workspaces.nodeFor(relPath)?.putBytes(bos.toByteArray(), append = false) == true
            } finally {
                runCatching { if (!bmp.isRecycled) bmp.recycle() }
            }
        }
        doodleImagePath = null
        if (ok) {
            showToast(if (isZh()) "已保存圈选标注，发送即可让 AI 精准识别" else "Saved annotation; send to let AI inspect region")
        } else {
            showToast(if (isZh()) "保存标注失败" else "Failed to save annotation")
        }
    }
}

fun AppState.handleIncomingShare(sharedText: String?, sharedUris: List<Uri>) {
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
            val prompt = if (isZh()) {
                "请深度拆解我分享过来的这条视频（提取画面与核心干货）：\n${videoUrls.first()}"
            } else {
                "Analyze this shared video link thoroughly (frames, hook & takeaways):\n${videoUrls.first()}"
            }
            showToast(if (isZh()) "已接收视频分享，正在自动拆解…" else "Video link received, analyzing…")
            queueOrSendMessage(s.id, prompt)
        }
        hasHttp -> {
            val prompt = if (isZh()) {
                "请抓取并总结我分享的网页核心内容：\n$text"
            } else {
                "Fetch and summarize the key content of this shared webpage:\n$text"
            }
            composerDraftOverride = prompt
            showToast(if (isZh()) "已接收网页分享，点击发送或直接补充要求" else "Web link ready—tap Send or refine prompt")
        }
        text.isNotBlank() -> {
            composerDraftOverride = text
            showToast(if (isZh()) "已接收文本分享到新会话" else "Shared text loaded into new session")
        }
        else -> {
            showToast(if (isZh()) "已导入 ${sharedUris.size} 个分享文件到待发附件" else "Attached ${sharedUris.size} shared file(s)")
        }
    }
}

fun AppState.emergencyStopAllAutomation() {
    EmergencyStopOverlay.emergencyFlag.set(true)
    EmergencyStopOverlay.hide()
    runningSessionIds.toList().forEach { stopTurn(it, drainSlot = false) }
    subagents.filter { it.status == "running" }.forEach { app.harness.abortSubagent(it.id) }
    app.harness.abort(null)
    subagents = app.harness.allSubagents()
    showToast(if (isZh()) "已触发急停：停止全部 AI 手机操控与执行" else "Emergency Stop: aborted all active agent tasks")
}

fun AppState.refreshOfflineAsrState() = voiceState.refreshAsrState()
fun AppState.startOfflineAsrDownload() = voiceState.startAsrDownload()
fun AppState.cancelOfflineAsrDownload() = voiceState.cancelAsrDownload()
fun AppState.clearOfflineAsrModel() = voiceState.clearAsrModel()
fun AppState.togglePlayVoiceMessage(msgId: String, audioPath: String) = voiceState.togglePlayVoiceMessage(msgId, audioPath)
fun AppState.toggleSpeakMessage(msgId: String, rawText: String, zh: Boolean) = voiceState.toggleSpeakMessage(msgId, rawText, zh)
fun AppState.refresh7DayUsageTrend() = updateQuotaState.refresh7DayTrend()

fun AppState.fuzzySearchWorkspaceFiles(query: String, limit: Int = 10): List<String> {
    val all = app.workspaces.listRelativeFiles(activeWorkspace.id, maxFiles = 200)
    return WorkspaceManager.fuzzyFilterFiles(all, query, limit)
}

fun AppState.hasTurnCheckpoint(checkpointId: String): Boolean = app.checkpoints.hasActive(checkpointId)

fun AppState.rollbackTurnCheckpoint(sessionId: String, msgId: String, checkpointId: String) {
    if (isSessionRunning(sessionId)) {
        showToast(if (isZh()) "请先停止当前轮次后再回滚文件" else "Stop active generation before rolling back")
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
            showToast(if (isZh()) "已回滚本轮 $count 个文件改动" else "Rolled back $count file change(s)")
        }.onFailure { err ->
            showToast(err.message ?: if (isZh()) "回滚文件失败" else "Rollback failed")
        }
    }
}

fun AppState.steerActiveTurn(sessionId: String, rawInstruction: String): Boolean {
    val clean = rawInstruction.trim()
    if (clean.isBlank() || !isSessionRunning(sessionId)) return false
    val ok = app.harness.steerSession(sessionId, clean)
    if (ok) {
        updateLive(sessionId) { cur ->
            cur.copy(pendingSteers = (cur.pendingSteers + clean).takeLast(4))
        }
        showToast(if (isZh()) "⚡ 已中途插话，本步完成后立即切入调整" else "⚡ Steer queued—applying after current step")
    }
    return ok
}

/**
 * Persists a recorded voice clip as an immediately playable voice message bubble,
 * runs offline on-device sherpa-onnx SenseVoice transcription, and dispatches the AI reply.
 */
fun AppState.sendVoiceMessage(sessionId: String, clip: com.dra.app.ui.kit.RecordedVoiceClip) {
    if (clip.wavBytes.size <= 44) {
        showToast(if (isZh()) "说话时间太短，请按住说话后再松开" else "Hold the mic button longer to record")
        return
    }
    val sid = sessionId
    EmergencyStopOverlay.resetFlag()
    rememberLastSession(sid)

    val attaches = takePendingAttachments(sid)
    val sessCur = app.sessions.get(sid)
    val reservesList = sessCur?.reserves.orEmpty()
    val relPath = app.voiceStorage.saveWav(clip.wavBytes)
    val ready = app.offlineAsr.isModelReady()
    asrModelReady = ready

    val msgId = "m_${System.currentTimeMillis()}"
    val zh = isZh()
    val placeholderBody = if (zh) "[语音消息 ${clip.durationSec}″]" else "[Voice message ${clip.durationSec}s]"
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
        val newTitle = if (cur.messages.isEmpty()) (if (zh) "语音对话" else "Voice Chat") else cur.title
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
            showToast(if (zh) "语音已发出并可播放，模型下载完成后将自动转文字回复" else "Voice clip saved; will transcribe once ASR finishes downloading")
        }
        return
    }

    transcribeVoiceMessageAndDispatch(sid, msgId, clip.wavBytes, attaches, reservesList)
}

fun AppState.retranscribeVoiceMessage(sessionId: String, msgId: String) {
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
        showToast(if (isZh()) "语音文件不存在，无法重新识别" else "Audio clip not found")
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

internal fun AppState.autoTranscribePendingVoiceIfAny() {
    val pending = pendingVoiceAutoTranscribe ?: return
    pendingVoiceAutoTranscribe = null
    retranscribeVoiceMessage(pending.first, pending.second)
}

internal fun AppState.transcribeVoiceMessageAndDispatch(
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
                showToast(if (isZh()) "未检测到清晰人声，可点语音重放或重新识别" else "No clear speech detected; tap clip to replay or retry")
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
                val nextTitle = if (cur.title == "语音对话" || cur.title == "Voice Chat" || cur.title == "New Session" || cur.title == "New Local Session") {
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
                    showToast(if (isZh()) "语音已转写，已排入下一轮回复" else "Voice transcribed & queued for next turn")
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
            showToast(if (isZh()) "离线语音识别失败：${err.message ?: "请重试"}" else "ASR failed: ${err.message ?: "please retry"}")
        }
    }
}

fun AppState.updateReplyStylePreset(preset: String) {
    val norm = GlobalKernelSettings.normalizeStyle(preset)
    replyStylePreset = norm
    app.kernelConfig.setReplyStylePreset(norm)
}

fun AppState.updateConciseActionFirst(enabled: Boolean) {
    conciseActionFirst = enabled
    app.kernelConfig.setConciseActionFirst(enabled)
}

fun AppState.updateCustomGlobalDirective(text: String) {
    customGlobalDirective = text.trim()
    app.kernelConfig.setCustomGlobalDirective(text)
}

fun AppState.openSubagentDrawer(id: String) {
    inspectingJobId = null
    inspectingSubagentId = id
    subagents = app.harness.allSubagents()
}

fun AppState.openBgJobDrawer(id: String) {
    inspectingSubagentId = null
    inspectingJobId = id
    jobs = app.runtimes.listJobs()
}

fun AppState.closeInspectorDrawers() {
    inspectingSubagentId = null
    inspectingJobId = null
}

fun AppState.readBgJobOutput(id: String): String {
    val job = app.runtimes.listJobs().firstOrNull { it.id == id } ?: return ""
    return synchronized(job.output) { job.output.toString() }
}
