package com.dra.app.vm

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dra.app.DraApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Isolated reactive state controller for voice input, offline SenseVoice ASR downloads,
 * playable voice message clips, and AI reply TTS (system + built-in sherpa-onnx MeloTTS).
 * Keeps audio progress ticks (55ms) isolated from unrelated Compose screens.
 */
class VoiceStateController(
    private val app: DraApp,
    private val scope: CoroutineScope,
    private val onToast: (String) -> Unit,
    private val onModelReadyAutoTranscribe: () -> Unit
) {
    var asrModelReady by mutableStateOf(app.offlineAsr.isModelReady())
    var asrDownloading by mutableStateOf(false)
    var asrDownloadFraction by mutableStateOf(0f)
    var asrDownloadDoneMb by mutableStateOf(0f)
    var asrDownloadTotalMb by mutableStateOf(226.4f)
    var asrDownloadPhase by mutableStateOf("")
    var asrDownloadMirror by mutableStateOf("")
    var asrDownloadError by mutableStateOf("")
    var showAsrDownloadDialog by mutableStateOf(false)

    // Offline neural MeloTTS (bilingual zh+en, ~71 MB) state
    var ttsModelReady by mutableStateOf(app.voiceTts.isOfflineModelReady())
    var ttsDownloading by mutableStateOf(false)
    var ttsDownloadFraction by mutableStateOf(0f)
    var ttsDownloadDoneMb by mutableStateOf(0f)
    var ttsDownloadTotalMb by mutableStateOf(71.0f)
    var ttsDownloadPhase by mutableStateOf("")
    var ttsDownloadMirror by mutableStateOf("")
    var ttsDownloadError by mutableStateOf("")
    var showTtsDownloadDialog by mutableStateOf(false)
    private var pendingAutoSpeak: Triple<String, String, Boolean>? = null

    var asrInstalledMb by mutableStateOf(0.0)
    var ttsInstalledMb by mutableStateOf(0.0)
    var playingVoiceMsgId by mutableStateOf<String?>(null)
    var playingVoiceProgress by mutableStateOf(0f)
    var speakingMsgId by mutableStateOf<String?>(null)

    fun refreshAsrState() {
        asrModelReady = app.offlineAsr.isModelReady()
        ttsModelReady = app.voiceTts.isOfflineModelReady()
        asrInstalledMb = app.offlineAsr.installedSizeBytes() / (1024.0 * 1024.0)
        ttsInstalledMb = app.voiceTts.installedSizeBytes() / (1024.0 * 1024.0)
    }

    fun startAsrDownload() {
        if (asrDownloading) return
        if (app.offlineAsr.isModelReady()) {
            asrModelReady = true
            asrDownloadError = ""
            onToast("SenseVoice 离线语音引擎已就绪")
            onModelReadyAutoTranscribe()
            return
        }
        asrDownloading = true
        asrDownloadError = ""
        asrDownloadFraction = 0f
        asrDownloadDoneMb = 0f
        asrDownloadTotalMb = 226.4f
        asrDownloadPhase = "正在连接国内高速镜像…"
        asrDownloadMirror = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                app.offlineAsr.downloadModel { prog ->
                    scope.launch {
                        asrDownloadFraction = prog.fraction
                        asrDownloadDoneMb = prog.doneBytes / (1024f * 1024f)
                        if (prog.totalBytes > 0L) {
                            asrDownloadTotalMb = prog.totalBytes / (1024f * 1024f)
                        }
                        asrDownloadPhase = prog.phase
                        asrDownloadMirror = prog.mirrorLabel
                    }
                }
            }
            asrDownloading = false
            asrModelReady = app.offlineAsr.isModelReady()
            asrInstalledMb = app.offlineAsr.installedSizeBytes() / (1024.0 * 1024.0)
            if (res.isSuccess && asrModelReady) {
                asrDownloadFraction = 1f
                asrDownloadError = ""
                showAsrDownloadDialog = false
                onToast("SenseVoice 离线语音引擎下载完成！")
                onModelReadyAutoTranscribe()
            } else {
                val msg = res.exceptionOrNull()?.message ?: "离线语音模型下载失败"
                asrDownloadError = msg
                onToast(msg)
            }
        }
    }

    fun cancelAsrDownload() {
        app.offlineAsr.cancelDownload()
        asrDownloading = false
        asrDownloadPhase = ""
        onToast("已取消下载，下次可断点续传")
    }

    fun clearAsrModel() {
        if (asrDownloading) cancelAsrDownload()
        scope.launch {
            withContext(Dispatchers.IO) { app.offlineAsr.clearModel() }
            asrModelReady = false
            asrInstalledMb = 0.0
            onToast("已清理离线语音识别模型缓存")
        }
    }

    fun startTtsDownload() {
        if (ttsDownloading) return
        if (app.voiceTts.isOfflineModelReady()) {
            ttsModelReady = true
            ttsDownloadError = ""
            showTtsDownloadDialog = false
            resumePendingAutoSpeak()
            return
        }
        ttsDownloading = true
        ttsDownloadError = ""
        ttsDownloadFraction = 0f
        ttsDownloadDoneMb = 0f
        ttsDownloadTotalMb = 71.0f
        ttsDownloadPhase = "正在连接国内高速镜像…"
        ttsDownloadMirror = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                app.voiceTts.downloadOfflineModel { prog ->
                    scope.launch {
                        ttsDownloadFraction = prog.fraction
                        ttsDownloadDoneMb = prog.doneBytes / (1024f * 1024f)
                        if (prog.totalBytes > 0L) {
                            ttsDownloadTotalMb = prog.totalBytes / (1024f * 1024f)
                        }
                        ttsDownloadPhase = prog.phase
                        ttsDownloadMirror = prog.mirrorLabel
                    }
                }
            }
            ttsDownloading = false
            ttsModelReady = app.voiceTts.isOfflineModelReady()
            ttsInstalledMb = app.voiceTts.installedSizeBytes() / (1024.0 * 1024.0)
            if (res.isSuccess && ttsModelReady) {
                ttsDownloadFraction = 1f
                ttsDownloadError = ""
                showTtsDownloadDialog = false
                onToast("MeloTTS 离线朗读引擎已就绪！")
                resumePendingAutoSpeak()
            } else {
                val msg = res.exceptionOrNull()?.message ?: "离线朗读引擎下载失败"
                ttsDownloadError = msg
                onToast(msg)
            }
        }
    }

    fun cancelTtsDownload() {
        app.voiceTts.cancelDownload()
        ttsDownloading = false
        ttsDownloadPhase = ""
        onToast("已取消下载，下次可断点续传")
    }

    fun clearTtsModel() {
        if (ttsDownloading) cancelTtsDownload()
        scope.launch {
            withContext(Dispatchers.IO) { app.voiceTts.clearOfflineModel() }
            ttsModelReady = false
            ttsInstalledMb = 0.0
            onToast("已清理离线朗读引擎缓存")
        }
    }

    private fun resumePendingAutoSpeak() {
        val pending = pendingAutoSpeak ?: return
        pendingAutoSpeak = null
        toggleSpeakMessage(pending.first, pending.second, pending.third)
    }

    fun togglePlayVoiceMessage(msgId: String, audioPath: String) {
        if (speakingMsgId != null) {
            app.voiceTts.stop()
            speakingMsgId = null
        }
        val file = app.voiceStorage.resolve(audioPath)
        if (file == null) {
            onToast("该语音文件不存在或已被清理")
            return
        }
        app.voicePlayer.toggle(
            msgId = msgId,
            wavFile = file,
            onState = { activeId, prog ->
                playingVoiceMsgId = activeId
                playingVoiceProgress = prog
            },
            onError = { err -> onToast(err) }
        )
    }

    fun toggleSpeakMessage(msgId: String, rawText: String, zh: Boolean) {
        if (playingVoiceMsgId != null) {
            app.voicePlayer.stop { id, p ->
                playingVoiceMsgId = id
                playingVoiceProgress = p
            }
        }
        app.voiceTts.toggle(
            msgId = msgId,
            rawText = rawText,
            zh = zh,
            onState = { activeId -> speakingMsgId = activeId },
            onNeedOfflineDownload = {
                pendingAutoSpeak = Triple(msgId, rawText, zh)
                showTtsDownloadDialog = true
            },
            onError = { err -> onToast(err) }
        )
    }

    fun stopAllAudio() {
        app.voicePlayer.stop { id, p ->
            playingVoiceMsgId = id
            playingVoiceProgress = p
        }
        app.voiceTts.stop()
        speakingMsgId = null
    }
}
