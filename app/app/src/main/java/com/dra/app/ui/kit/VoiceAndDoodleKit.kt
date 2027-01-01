package com.dra.app.ui.kit

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dra.app.harness.VoiceAudioCodec
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sin

/**
 * Wraps raw 16-bit signed little-endian PCM bytes in a standard 44-byte RIFF/WAVE header.
 */
internal fun pcm16ToWavBytes(pcm: ByteArray, sampleRate: Int = 16_000, channels: Int = 1): ByteArray {
    val byteRate = sampleRate * channels * 2
    val blockAlign = (channels * 2).toShort()
    val dataSize = pcm.size
    val totalSize = 36 + dataSize
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray(Charsets.US_ASCII))
        putInt(totalSize)
        put("WAVE".toByteArray(Charsets.US_ASCII))
        put("fmt ".toByteArray(Charsets.US_ASCII))
        putInt(16)
        putShort(1)
        putShort(channels.toShort())
        putInt(sampleRate)
        putInt(byteRate)
        putShort(blockAlign)
        putShort(16)
        put("data".toByteArray(Charsets.US_ASCII))
        putInt(dataSize)
    }.array()
    return ByteArray(44 + dataSize).also { out ->
        System.arraycopy(header, 0, out, 0, 44)
        System.arraycopy(pcm, 0, out, 44, dataSize)
    }
}

data class RecordedVoiceClip(
    val wavBytes: ByteArray,
    val durationSec: Int,
    val durationMs: Long,
    val waveform: List<Float>
)

/**
 * Lightweight self-contained Android `AudioRecord` 16kHz mono PCM16 -> WAV recorder
 * emitting live RMS amplitude + elapsed seconds for the hold-to-talk HUD.
 * Works on 100% of domestic Chinese Android phones with zero Google Speech Services dependency.
 */
private class BuiltinWavRecorder(
    private val sampleRate: Int = 16_000,
    private val maxSeconds: Int = 60
) {
    private val recLock = Any()
    private val recording = AtomicBoolean(false)
    private val generation = java.util.concurrent.atomic.AtomicLong(0L)
    private var audioRecord: AudioRecord? = null
    private var worker: Thread? = null
    private val pcmOut = ByteArrayOutputStream()
    private var startedAtMs: Long = 0L

    data class StopClipResult(
        val clip: RecordedVoiceClip? = null,
        val alreadyClaimed: Boolean = false
    )

    @SuppressLint("MissingPermission")
    fun start(
        onAmplitude: (Float) -> Unit,
        onElapsedSec: (Int) -> Unit,
        onAutoFinished: (Long, RecordedVoiceClip) -> Unit
    ): Long {
        synchronized(recLock) {
            if (recording.get()) return generation.get()
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val rec = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: return 0L
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { rec.release() }
                return 0L
            }
            synchronized(pcmOut) { pcmOut.reset() }
            audioRecord = rec
            startedAtMs = System.currentTimeMillis()
            val myGen = generation.incrementAndGet()
            recording.set(true)
            runCatching { rec.startRecording() }.onFailure {
                recording.set(false)
                audioRecord = null
                runCatching { rec.release() }
                return 0L
            }
            val maxBytes = sampleRate * 2 * maxSeconds
            worker = Thread {
                val buf = ByteArray(minBuf)
                var autoHitLimit = false
                var lastUiEmit = 0L
                var lastSec = -1
                try {
                    while (recording.get() && generation.get() == myGen) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n > 0) {
                            var stale = false
                            var totalBytes = 0
                            synchronized(pcmOut) {
                                if (generation.get() != myGen) {
                                    stale = true
                                } else {
                                    pcmOut.write(buf, 0, n)
                                    totalBytes = pcmOut.size()
                                    if (totalBytes >= maxBytes) {
                                        autoHitLimit = true
                                        recording.set(false)
                                    }
                                }
                            }
                            if (stale) break
                            val now = System.currentTimeMillis()
                            if (now - lastUiEmit >= 50L) {
                                lastUiEmit = now
                                onAmplitude(VoiceAudioCodec.chunkRmsLevel(buf, n))
                                val sec = ((totalBytes.toLong() * 1000L) / (sampleRate * 2L) / 1000L).toInt()
                                if (sec != lastSec) {
                                    lastSec = sec
                                    onElapsedSec(sec)
                                }
                            }
                        } else if (n < 0) {
                            break
                        }
                    }
                } catch (e: Exception) {
                    com.dra.app.harness.DraLog.w("VoiceRecorder", "AudioRecord loop ended with exception", e)
                } finally {
                    // Detach references under recLock BEFORE releasing native AudioRecord to prevent stop()/release() races
                    synchronized(recLock) {
                        if (audioRecord === rec) audioRecord = null
                        if (worker === Thread.currentThread()) worker = null
                    }
                    runCatching { rec.stop() }
                    runCatching { rec.release() }
                    if (autoHitLimit && generation.compareAndSet(myGen, myGen + 1L)) {
                        val pcm = synchronized(pcmOut) { pcmOut.toByteArray() }
                        buildClipFromPcm(pcm)?.let { clip -> onAutoFinished(myGen, clip) }
                    }
                }
            }.apply {
                name = "dra-voice-rec-$myGen"
                isDaemon = true
                start()
            }
            return myGen
        }
    }

    private fun buildClipFromPcm(pcm: ByteArray): RecordedVoiceClip? {
        val durationMs = (pcm.size.toLong() * 1000L) / (sampleRate * 2L)
        if (durationMs < 450L) return null
        val durationSec = ((durationMs + 500L) / 1000L).toInt().coerceAtLeast(1)
        val wav = pcm16ToWavBytes(pcm, sampleRate, 1)
        val peaks = VoiceAudioCodec.extractWaveformPeaks(pcm, bars = 18)
        return RecordedVoiceClip(
            wavBytes = wav,
            durationSec = durationSec,
            durationMs = durationMs,
            waveform = peaks
        )
    }

    fun stopAndBuildClip(expectedGen: Long = -1L): StopClipResult {
        if (expectedGen > 0L && !generation.compareAndSet(expectedGen, expectedGen + 1L)) {
            return StopClipResult(clip = null, alreadyClaimed = true)
        }
        val w: Thread?
        synchronized(recLock) {
            recording.set(false)
            runCatching { audioRecord?.stop() }
            w = worker
        }
        runCatching { w?.join(1200) }
        val pcm = synchronized(pcmOut) { pcmOut.toByteArray() }
        return StopClipResult(clip = buildClipFromPcm(pcm), alreadyClaimed = false)
    }

    fun cancelAsync(expectedGen: Long = -1L) {
        synchronized(recLock) {
            if (expectedGen > 0L && generation.get() != expectedGen) return
            generation.incrementAndGet()
            recording.set(false)
            runCatching { audioRecord?.stop() }
        }
        synchronized(pcmOut) { pcmOut.reset() }
    }

    fun cancel(expectedGen: Long = -1L) {
        val w: Thread?
        synchronized(recLock) {
            if (expectedGen > 0L && generation.get() != expectedGen) return
            generation.incrementAndGet()
            recording.set(false)
            runCatching { audioRecord?.stop() }
            w = worker
        }
        runCatching { w?.join(600) }
        synchronized(pcmOut) { pcmOut.reset() }
    }
}

/**
 * WeChat-style Hold-to-Talk state controller for `InputDock`:
 * - Tap Mic icon -> switches the input bar into Voice Mode ("按住 说话"), icon flips to Keyboard.
 * - Hold -> records 16kHz WAV with live RMS meter & timer; slide up -> enters red cancel zone;
 * - Release -> either cancels cleanly or delivers a `RecordedVoiceClip` to send as a playable voice bubble.
 */
class VoiceHoldController(
    val voiceMode: Boolean,
    val recording: Boolean,
    val cancelZone: Boolean,
    val elapsedSec: Int,
    val amplitude: Float,
    val toggleVoiceMode: () -> Unit,
    val exitVoiceMode: () -> Unit,
    val onHoldStart: () -> Unit,
    val onCancelZoneChange: (Boolean) -> Unit,
    val onHoldRelease: (cancelled: Boolean) -> Unit,
    val onHoldCancel: () -> Unit
)

@Composable
fun rememberVoiceHoldController(
    onVoiceClipReady: (RecordedVoiceClip) -> Unit,
    onToast: (String) -> Unit
): VoiceHoldController {
    val ctx = LocalContext.current
    val zh = LocalLang.current != "en"
    var voiceMode by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var cancelZone by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var activeRecordGen by remember { mutableLongStateOf(0L) }
    var lastCancelledGen by remember { mutableLongStateOf(0L) }

    val wavRecorder = remember { BuiltinWavRecorder() }
    val voiceScope = rememberCoroutineScope()
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val latestOnClip by rememberUpdatedState(onVoiceClipReady)
    val latestOnToast by rememberUpdatedState(onToast)

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            voiceMode = true
        } else {
            latestOnToast(if (zh) "需要麦克风权限才能发送语音消息" else "Microphone permission required for voice messages")
        }
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startRecording() {
        if (recording) return
        if (!hasMicPermission()) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        cancelZone = false
        elapsedSec = 0
        amplitude = 0.08f
        val gen = wavRecorder.start(
            onAmplitude = { amp ->
                mainHandler.post {
                    if (recording) amplitude = (amplitude * 0.45f + amp * 0.55f).coerceIn(0f, 1f)
                }
            },
            onElapsedSec = { sec ->
                mainHandler.post {
                    if (recording) elapsedSec = sec
                }
            },
            onAutoFinished = { finishedGen, clip ->
                mainHandler.post {
                    if (finishedGen == lastCancelledGen) return@post
                    val wasStillActive = recording && activeRecordGen == finishedGen
                    val wasCancelled = wasStillActive && cancelZone
                    if (wasStillActive) {
                        activeRecordGen = 0L
                        recording = false
                        cancelZone = false
                        amplitude = 0f
                        elapsedSec = 0
                    }
                    if (wasCancelled) {
                        latestOnToast(if (zh) "已取消发送语音" else "Voice message cancelled")
                    } else {
                        latestOnClip(clip)
                    }
                }
            }
        )
        if (gen > 0L) {
            activeRecordGen = gen
            recording = true
        } else {
            activeRecordGen = 0L
            recording = false
            latestOnToast(if (zh) "无法打开麦克风，请检查录音权限" else "Unable to open microphone")
        }
    }

    fun finishRecording(cancelled: Boolean) {
        if (!recording) return
        val genToFinish = activeRecordGen
        activeRecordGen = 0L
        recording = false
        val wasCancelled = cancelled || cancelZone
        cancelZone = false
        amplitude = 0f
        elapsedSec = 0
        if (wasCancelled) {
            lastCancelledGen = genToFinish
            voiceScope.launch(Dispatchers.IO) { wavRecorder.cancel(genToFinish) }
            latestOnToast(if (zh) "已取消发送语音" else "Voice message cancelled")
            return
        }
        voiceScope.launch {
            val res = withContext(Dispatchers.IO) { wavRecorder.stopAndBuildClip(genToFinish) }
            if (res.alreadyClaimed) return@launch
            if (res.clip == null) {
                latestOnToast(if (zh) "说话时间太短" else "Recording too short")
            } else {
                latestOnClip(res.clip)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            wavRecorder.cancelAsync()
        }
    }

    return VoiceHoldController(
        voiceMode = voiceMode,
        recording = recording,
        cancelZone = cancelZone,
        elapsedSec = elapsedSec,
        amplitude = amplitude,
        toggleVoiceMode = {
            if (recording) {
                wavRecorder.cancelAsync()
                recording = false
                cancelZone = false
                amplitude = 0f
                elapsedSec = 0
            }
            val next = !voiceMode
            voiceMode = next
            if (next && !hasMicPermission()) {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        exitVoiceMode = {
            if (recording) {
                wavRecorder.cancelAsync()
                recording = false
                cancelZone = false
                amplitude = 0f
                elapsedSec = 0
            }
            voiceMode = false
        },
        onHoldStart = { startRecording() },
        onCancelZoneChange = { inCancel ->
            if (recording) cancelZone = inCancel
        },
        onHoldRelease = { cancelled -> finishRecording(cancelled) },
        onHoldCancel = { finishRecording(cancelled = true) }
    )
}

/**
 * Floating Warm Paper recording HUD displayed directly above the composer while holding to talk.
 * Driven by live microphone RMS amplitude with instant red slide-up cancel feedback.
 */
@Composable
fun VoiceRecordingOverlay(
    visible: Boolean,
    cancelZone: Boolean,
    elapsedSec: Int,
    amplitude: Float,
    asrReady: Boolean,
    zh: Boolean,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(130)) + expandVertically(expandFrom = Alignment.Bottom),
        exit = fadeOut(tween(110)) + shrinkVertically(shrinkTowards = Alignment.Bottom),
        modifier = modifier
    ) {
        val inf = rememberInfiniteTransition(label = "voice_hud_wave")
        val phase by inf.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing), RepeatMode.Restart),
            label = "wave_phase"
        )
        val cardBg by animateColorAsState(
            targetValue = if (cancelZone) skin.bad.copy(alpha = if (skin.dark) 0.24f else 0.12f) else skin.card,
            animationSpec = tween(140),
            label = "hud_bg"
        )
        val borderCol by animateColorAsState(
            targetValue = if (cancelZone) skin.bad.copy(alpha = 0.65f) else skin.accent.copy(alpha = 0.45f),
            animationSpec = tween(140),
            label = "hud_border"
        )
        val barCol by animateColorAsState(
            targetValue = if (cancelZone) skin.bad else skin.accent,
            animationSpec = tween(140),
            label = "hud_bar"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = cardBg,
                shadowElevation = if (skin.dark) 4.dp else 12.dp,
                border = BorderStroke(1.dp, borderCol)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 240.dp, max = 320.dp)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Live 18-bar symmetric microphone visualizer
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        val count = 18
                        val gap = 4.dp.toPx()
                        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(3.dp.toPx())
                        val centerIdx = (count - 1) / 2f
                        val effectiveAmp = if (cancelZone) 0.12f else amplitude.coerceIn(0.08f, 1f)
                        for (i in 0 until count) {
                            val dist = kotlin.math.abs(i - centerIdx) / centerIdx
                            val envelope = (1f - dist * 0.58f).coerceAtLeast(0.28f)
                            val ripple = 0.55f + 0.45f * sin(phase + i * 0.55f)
                            val hFrac = (0.18f + effectiveAmp * envelope * ripple * 0.82f).coerceIn(0.16f, 1f)
                            val barH = size.height * hFrac
                            val x = i * (barW + gap)
                            val y = (size.height - barH) / 2f
                            drawRoundRect(
                                color = barCol.copy(alpha = 0.45f + 0.55f * hFrac),
                                topLeft = Offset(x, y),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    }

                    // Duration timer or final-10s countdown
                    val remaining = (60 - elapsedSec).coerceAtLeast(0)
                    val timeLabel = if (elapsedSec >= 50) {
                        if (zh) "还可说 $remaining 秒" else "${remaining}s left"
                    } else {
                        String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)
                    }
                    Txt(
                        value = timeLabel,
                        style = T.h3.copy(fontWeight = FontWeight.Bold),
                        color = if (cancelZone || elapsedSec >= 50) skin.bad else skin.ink
                    )

                    // Instruction / Cancel pill
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (cancelZone) skin.bad else skin.card2)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (cancelZone) Lu.X else Lu.Mic,
                            contentDescription = null,
                            tint = if (cancelZone) Color.White else skin.accent,
                            modifier = Modifier.size(13.dp)
                        )
                        Txt(
                            value = when {
                                cancelZone -> if (zh) "松开手指，取消发送" else "Release to cancel"
                                else -> if (zh) "松开发送 · 上滑取消" else "Release to send · Slide up to cancel"
                            },
                            style = T.microBold,
                            color = if (cancelZone) Color.White else skin.sub
                        )
                    }

                    if (!asrReady && !cancelZone) {
                        Txt(
                            value = if (zh) "发送后可一键下载 SenseVoice 离线转文字" else "Download offline SenseVoice after sending",
                            style = T.micro.copy(fontSize = 10.sp),
                            color = skin.faint
                        )
                    }
                }
            }
        }
    }
}

/**
 * Right-aligned playable Voice Message Bubble with live waveform playback progress,
 * duration readout, and attached offline SenseVoice transcript card.
 */
@Composable
fun VoiceMessageBubble(
    durationSec: Int,
    waveform: List<Float>,
    transcript: String,
    audioStatus: String,
    isPlaying: Boolean,
    playProgress: Float,
    asrDownloading: Boolean,
    asrDownloadFraction: Float,
    zh: Boolean,
    onTogglePlay: () -> Unit,
    onCopyTranscript: () -> Unit,
    onRetranscribe: () -> Unit,
    onDownloadAsr: () -> Unit,
    onRecallEdit: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    var showTranscript by remember(transcript.isNotBlank()) { mutableStateOf(true) }
    val bars = remember(waveform) {
        if (waveform.size >= 6) waveform else listOf(
            0.28f, 0.52f, 0.78f, 0.44f, 0.90f, 0.65f, 0.35f, 0.72f, 0.86f,
            0.50f, 0.40f, 0.76f, 0.92f, 0.60f, 0.38f, 0.64f, 0.48f, 0.26f
        )
    }
    val bubbleWidth = VoiceAudioCodec.voiceBubbleWidthDp(durationSec).dp
    val bubbleBorder = if (isPlaying) skin.accent.copy(alpha = 0.6f) else skin.hair

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Primary playable audio capsule
        Surface(
            modifier = Modifier.width(bubbleWidth),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            color = if (isPlaying) skin.accentSoft else skin.quote,
            border = BorderStroke(if (isPlaying) 1.1.dp else 0.75.dp, bubbleBorder),
            shadowElevation = if (skin.dark) 0.dp else 1.5.dp,
            onClick = onTogglePlay
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isPlaying) skin.accent else skin.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Lu.Square else Lu.Play,
                        contentDescription = if (isPlaying) "Stop" else "Play",
                        tint = if (isPlaying) skin.on else skin.accent,
                        modifier = Modifier.size(if (isPlaying) 11.dp else 13.dp)
                    )
                }

                // Waveform progress meter
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                ) {
                    val count = bars.size
                    val gap = 2.5.dp.toPx()
                    val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
                    val activeCutoff = if (isPlaying) (playProgress.coerceIn(0f, 1f) * count) else 0f
                    for (i in 0 until count) {
                        val hFrac = bars[i].coerceIn(0.18f, 1f)
                        val barH = size.height * hFrac
                        val x = i * (barW + gap)
                        val y = (size.height - barH) / 2f
                        val played = isPlaying && i <= activeCutoff
                        drawRoundRect(
                            color = if (played) skin.accent else skin.sub.copy(alpha = if (isPlaying) 0.34f else 0.42f),
                            topLeft = Offset(x, y),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }

                Txt(
                    value = "${durationSec.coerceAtLeast(1)}″",
                    style = T.capBold,
                    color = if (isPlaying) skin.accent else skin.ink
                )
            }
        }

        // Attached SenseVoice offline transcript / status strip
        when {
            audioStatus == "transcribing" -> {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(skin.card)
                        .border(0.7.dp, skin.hair, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DraSpinRing(size = 11.dp, color = skin.accent, strokeWidth = 1.6.dp)
                    Txt(
                        value = if (zh) "SenseVoice 离线识别中…" else "Transcribing offline…",
                        style = T.micro,
                        color = skin.sub
                    )
                }
            }
            transcript.isNotBlank() -> {
                Surface(
                    modifier = Modifier.widthIn(max = 316.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = skin.card,
                    border = BorderStroke(0.7.dp, skin.hair)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (showTranscript) {
                            Txt(
                                value = transcript,
                                style = T.cap.copy(lineHeight = 19.sp),
                                color = skin.ink2
                            )
                        }
                        Row(
                            modifier = Modifier.align(Alignment.End),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                value = if (showTranscript) (if (zh) "收起文字" else "Hide") else (if (zh) "展开文字" else "Text"),
                                style = T.micro.copy(fontSize = 10.sp),
                                color = skin.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable { showTranscript = !showTranscript }
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                            if (onRecallEdit != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable(onClick = onRecallEdit)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Lu.Pencil, contentDescription = "Edit", tint = skin.faint, modifier = Modifier.size(10.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Txt(value = if (zh) "改字重发" else "Edit", style = T.micro.copy(fontSize = 10.sp), color = skin.faint)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable(onClick = onCopyTranscript)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Lu.Copy, contentDescription = "Copy", tint = skin.faint, modifier = Modifier.size(10.dp))
                                Spacer(Modifier.width(3.dp))
                                Txt(value = if (zh) "复制" else "Copy", style = T.micro.copy(fontSize = 10.sp), color = skin.faint)
                            }
                        }
                    }
                }
            }
            audioStatus == "need_model" -> {
                Surface(
                    modifier = Modifier.widthIn(max = 316.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = skin.card,
                    border = BorderStroke(0.75.dp, skin.accent.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (asrDownloading) {
                            Txt(
                                value = if (zh) "正在下载 SenseVoice 离线语音包 ${(asrDownloadFraction * 100).toInt()}%…" else "Downloading SenseVoice ${(asrDownloadFraction * 100).toInt()}%…",
                                style = T.microBold,
                                color = skin.accent
                            )
                            LinearProgressIndicator(
                                progress = { asrDownloadFraction.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(99.dp)),
                                color = skin.accent,
                                trackColor = skin.card2
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Txt(
                                    value = if (zh) "离线识别引擎未安装" else "Offline ASR missing",
                                    style = T.micro,
                                    color = skin.sub
                                )
                                Pill(
                                    text = if (zh) "下载并转文字" else "Download ASR",
                                    bg = skin.accentSoft,
                                    fg = skin.accent,
                                    border = skin.accent.copy(alpha = 0.35f),
                                    onClick = onDownloadAsr
                                )
                            }
                        }
                    }
                }
            }
            audioStatus == "empty" || audioStatus == "error" -> {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(skin.card)
                        .border(0.7.dp, skin.hair, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Txt(
                        value = if (audioStatus == "empty") {
                            if (zh) "未检测到清晰人声" else "No clear speech detected"
                        } else {
                            if (zh) "离线识别失败" else "Recognition failed"
                        },
                        style = T.micro,
                        color = skin.sub
                    )
                    Txt(
                        value = if (zh) "重新识别" else "Retry",
                        style = T.microBold,
                        color = skin.accent,
                        modifier = Modifier.clickable(onClick = onRetranscribe)
                    )
                }
            }
        }
    }
}

/**
 * Clean modal dialog for downloading/monitoring the on-device sherpa-onnx SenseVoice-Small int8 model.
 */
@Composable
fun OfflineAsrDownloadModal(st: AppState) {
    if (!st.showAsrDownloadDialog) return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"

    DraAlertDialog(
        onDismissRequest = { st.showAsrDownloadDialog = false },
        containerColor = skin.sheetBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Lu.AudioLines, contentDescription = null, tint = skin.accent, modifier = Modifier.size(20.dp))
                Txt(
                    value = if (zh) "离线语音识别引擎 (SenseVoice)" else "Offline Voice Engine (SenseVoice)",
                    style = T.h3,
                    color = skin.ink
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(
                    value = if (zh) {
                        "基于开源 sherpa-onnx + SenseVoice-Small (int8)，约 226 MB。一次下载永久本地离线运行，不依赖谷歌语音服务，支持中/英/粤/日/韩混说与自动标点，实测 ~0.3 秒出字。"
                    } else {
                        "Powered by open-source sherpa-onnx + SenseVoice-Small (int8, ~226 MB). Runs 100% offline on-device with zh/en/yue/ja/ko mixed speech & automatic punctuation in ~300ms."
                    },
                    style = T.cap,
                    color = skin.sub
                )
                if (st.asrDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { st.asrDownloadFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = skin.accent,
                            trackColor = skin.card2
                        )
                        val pct = (st.asrDownloadFraction * 100f).toInt().coerceIn(0, 100)
                        Txt(
                            value = String.format(
                                Locale.US,
                                "%s · %.1f / %.1f MB (%d%%)",
                                st.asrDownloadPhase.ifBlank { if (zh) "下载中" else "Downloading" },
                                st.asrDownloadDoneMb,
                                st.asrDownloadTotalMb.coerceAtLeast(226.4f),
                                pct
                            ),
                            style = T.microBold,
                            color = skin.accent
                        )
                        if (st.asrDownloadMirror.isNotBlank()) {
                            Txt(
                                value = if (zh) "线路：${st.asrDownloadMirror}（支持断点续传）" else "Mirror: ${st.asrDownloadMirror}",
                                style = T.micro,
                                color = skin.faint
                            )
                        }
                    }
                } else if (st.asrDownloadError.isNotBlank()) {
                    Txt(value = st.asrDownloadError, style = T.micro, color = skin.bad)
                } else if (st.asrModelReady) {
                    Txt(
                        value = if (zh) "已就绪，按住说话即可秒级离线识别并回复。" else "Ready! Hold to talk for instant offline transcription.",
                        style = T.capBold,
                        color = skin.ok
                    )
                }
            }
        },
        confirmButton = {
            when {
                st.asrDownloading -> {
                    OutlineBtn(if (zh) "后台下载" else "Hide") {
                        st.showAsrDownloadDialog = false
                    }
                }
                st.asrModelReady -> {
                    SolidBtn(if (zh) "知道了" else "Done") {
                        st.showAsrDownloadDialog = false
                    }
                }
                else -> {
                    SolidBtn(if (zh) "立即下载 (226 MB)" else "Download (226 MB)") {
                        st.startOfflineAsrDownload()
                    }
                }
            }
        },
        dismissButton = {
            when {
                st.asrDownloading -> {
                    OutlineBtn(if (zh) "取消下载" else "Cancel", fg = skin.bad) {
                        st.cancelOfflineAsrDownload()
                    }
                }
                st.asrModelReady -> {
                    OutlineBtn(if (zh) "清理缓存" else "Clear Cache", fg = skin.bad) {
                        st.clearOfflineAsrModel()
                        st.showAsrDownloadDialog = false
                    }
                }
                else -> {
                    OutlineBtn(if (zh) "稍后" else "Later") {
                        st.showAsrDownloadDialog = false
                    }
                }
            }
        }
    )
}

/**
 * Clean modal dialog for downloading/monitoring the on-device sherpa-onnx MeloTTS (zh+en, ~71 MB)
 * offline speech synthesis engine so AI replies can be read aloud on 100% of domestic phones.
 */
@Composable
fun OfflineTtsDownloadModal(st: AppState) {
    val vs = st.voiceState
    if (!vs.showTtsDownloadDialog) return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"

    DraAlertDialog(
        onDismissRequest = { vs.showTtsDownloadDialog = false },
        containerColor = skin.sheetBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Lu.Volume2, contentDescription = null, tint = skin.accent, modifier = Modifier.size(20.dp))
                Txt(
                    value = if (zh) "离线语音朗读引擎 (MeloTTS)" else "Offline Speech Synthesis (MeloTTS)",
                    style = T.h3,
                    color = skin.ink
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(
                    value = if (zh) {
                        "本机未启用系统文字转语音服务。下载内置开源 MeloTTS (int8，约 71 MB) 后即可永久本地离线朗读 AI 回复，支持中英自然混读、不依赖谷歌语音。"
                    } else {
                        "No system TTS engine detected. Download built-in open-source MeloTTS (int8, ~71 MB) for 100% offline natural Chinese/English reply playback."
                    },
                    style = T.cap,
                    color = skin.sub
                )
                if (vs.ttsDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { vs.ttsDownloadFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = skin.accent,
                            trackColor = skin.card2
                        )
                        val pct = (vs.ttsDownloadFraction * 100f).toInt().coerceIn(0, 100)
                        Txt(
                            value = String.format(
                                Locale.US,
                                "%s · %.1f / %.1f MB (%d%%)",
                                vs.ttsDownloadPhase.ifBlank { if (zh) "下载中" else "Downloading" },
                                vs.ttsDownloadDoneMb,
                                vs.ttsDownloadTotalMb.coerceAtLeast(71.0f),
                                pct
                            ),
                            style = T.microBold,
                            color = skin.accent
                        )
                        if (vs.ttsDownloadMirror.isNotBlank()) {
                            Txt(
                                value = if (zh) "线路：${vs.ttsDownloadMirror}（支持断点续传）" else "Mirror: ${vs.ttsDownloadMirror}",
                                style = T.micro,
                                color = skin.faint
                            )
                        }
                    }
                } else if (vs.ttsDownloadError.isNotBlank()) {
                    Txt(value = vs.ttsDownloadError, style = T.micro, color = skin.bad)
                } else if (vs.ttsModelReady) {
                    Txt(
                        value = if (zh) "已就绪，点击任意 AI 回复下方的「朗读」即可自然播报。" else "Ready! Tap Speak under any AI reply to listen.",
                        style = T.capBold,
                        color = skin.ok
                    )
                }
            }
        },
        confirmButton = {
            when {
                vs.ttsDownloading -> {
                    OutlineBtn(if (zh) "后台下载" else "Hide") {
                        vs.showTtsDownloadDialog = false
                    }
                }
                vs.ttsModelReady -> {
                    SolidBtn(if (zh) "知道了" else "Done") {
                        vs.showTtsDownloadDialog = false
                    }
                }
                else -> {
                    SolidBtn(if (zh) "立即下载 (71 MB)" else "Download (71 MB)") {
                        vs.startTtsDownload()
                    }
                }
            }
        },
        dismissButton = {
            when {
                vs.ttsDownloading -> {
                    OutlineBtn(if (zh) "取消下载" else "Cancel", fg = skin.bad) {
                        vs.cancelTtsDownload()
                    }
                }
                vs.ttsModelReady -> {
                    OutlineBtn(if (zh) "清理缓存" else "Clear Cache", fg = skin.bad) {
                        vs.clearTtsModel()
                        vs.showTtsDownloadDialog = false
                    }
                }
                else -> {
                    OutlineBtn(if (zh) "稍后" else "Later") {
                        vs.showTtsDownloadDialog = false
                    }
                }
            }
        }
    )
}

private data class DoodleStroke(
    val color: Color,
    val isRect: Boolean,
    val points: List<Offset>
)

/**
 * Full-screen image doodle / circle annotator modal so users can circle or box key areas
 * on a pending photo before sending it to the vision LLM.
 */
@Composable
fun ImageDoodleOverlay(st: AppState) {
    val relPath = st.doodleImagePath ?: return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"

    androidx.activity.compose.BackHandler {
        st.doodleImagePath = null
    }

    var bitmap by remember(relPath) { mutableStateOf<Bitmap?>(null) }
    var strokes by remember(relPath) { mutableStateOf<List<DoodleStroke>>(emptyList()) }
    val activePoints = remember(relPath) { mutableStateListOf<Offset>() }
    val doodleScope = rememberCoroutineScope()
    var savingDoodle by remember(relPath) { mutableStateOf(false) }
    var selectedColor by remember(relPath) { mutableStateOf(Color(0xFFEF4444)) }
    var rectMode by remember(relPath) { mutableStateOf(false) }
    var canvasSize by remember(relPath) { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(relPath) {
        bitmap = withContext(Dispatchers.IO) {
            val bytes = st.loadAttachmentThumbnailBytes(relPath)
            if (bytes != null && bytes.isNotEmpty()) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
                val sample = (maxDim / 2048).coerceAtLeast(1)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            } else null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { st.doodleImagePath = null },
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White.copy(alpha = 0.14f)
                ) {
                    Txt(
                        value = if (zh) "取消" else "Cancel",
                        style = T.capBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
                Txt(
                    value = if (zh) "圈选标注图片重点" else "Annotate Image",
                    style = T.bodyBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = {
                        val src = bitmap ?: return@Surface
                        if (savingDoodle) return@Surface
                        savingDoodle = true
                        val snapshotStrokes = strokes.toList()
                        val snapshotSize = canvasSize
                        doodleScope.launch {
                            val out = withContext(Dispatchers.IO) { renderDoodledBitmap(src, snapshotSize, snapshotStrokes) }
                            savingDoodle = false
                            st.saveDoodledBitmap(relPath, out)
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = skin.accent
                ) {
                    Txt(
                        value = if (savingDoodle) (if (zh) "保存中…" else "Saving…") else (if (zh) "保存标注" else "Save"),
                        style = T.capBold,
                        color = skin.on,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }

            // Drawing area (fits both width and height constraints cleanly for tall/wide images)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                if (bmp == null) {
                    Txt(value = if (zh) "正在加载图片…" else "Loading image…", style = T.cap, color = Color.White.copy(0.7f))
                } else {
                    val imgBmp = remember(bmp) { bmp.asImageBitmap() }
                    val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.25f, 3.5f)
                    val boxAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else aspect
                    val matchHeight = aspect < boxAspect
                    Box(
                        modifier = Modifier
                            .let { m -> if (matchHeight) m.fillMaxHeight() else m.fillMaxWidth() }
                            .aspectRatio(aspect, matchHeightConstraintsFirst = matchHeight)
                            .clip(RoundedCornerShape(12.dp))
                            .onSizeChanged { canvasSize = it }
                    ) {
                        Image(
                            bitmap = imgBmp,
                            contentDescription = "Doodle target",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(selectedColor, rectMode) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            activePoints.clear()
                                            activePoints.add(start)
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            activePoints.add(change.position)
                                        },
                                        onDragEnd = {
                                            if (activePoints.size >= 2) {
                                                strokes = strokes + DoodleStroke(selectedColor, rectMode, activePoints.toList())
                                            }
                                            activePoints.clear()
                                        },
                                        onDragCancel = { activePoints.clear() }
                                    )
                                }
                        ) {
                            fun drawOne(s: DoodleStroke) {
                                if (s.points.size < 2) return
                                if (s.isRect) {
                                    val p0 = s.points.first()
                                    val p1 = s.points.last()
                                    val left = minOf(p0.x, p1.x)
                                    val top = minOf(p0.y, p1.y)
                                    drawRect(
                                        color = s.color,
                                        topLeft = Offset(left, top),
                                        size = Size(kotlin.math.abs(p1.x - p0.x), kotlin.math.abs(p1.y - p0.y)),
                                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                } else {
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(s.points.first().x, s.points.first().y)
                                        for (i in 1 until s.points.size) {
                                            lineTo(s.points[i].x, s.points[i].y)
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = s.color,
                                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                            strokes.forEach(::drawOne)
                            if (activePoints.size >= 2) {
                                drawOne(DoodleStroke(selectedColor, rectMode, activePoints.toList()))
                            }
                        }
                    }
                }
            }

            // Bottom tool strip: colors + brush/rect + undo/clear
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF18181B))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val palette = listOf(Color(0xFFEF4444), Color(0xFFFACC15), Color(0xFF22C55E), Color(0xFF3B82F6))
                palette.forEach { col ->
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(col)
                            .border(if (selectedColor == col) 2.5.dp else 1.dp, Color.White, CircleShape)
                            .clickable { selectedColor = col }
                    )
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = { rectMode = !rectMode },
                    shape = RoundedCornerShape(8.dp),
                    color = if (rectMode) skin.accent else Color.White.copy(0.14f)
                ) {
                    Txt(
                        value = if (rectMode) (if (zh) "方框" else "Box") else (if (zh) "画笔" else "Pen"),
                        style = T.microBold,
                        color = if (rectMode) skin.on else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Surface(
                    onClick = { if (strokes.isNotEmpty()) strokes = strokes.dropLast(1) },
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(0.14f)
                ) {
                    Txt(
                        value = if (zh) "撤销" else "Undo",
                        style = T.microBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Surface(
                    onClick = { strokes = emptyList() },
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(0.14f)
                ) {
                    Txt(
                        value = if (zh) "清空" else "Clear",
                        style = T.microBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

private fun renderDoodledBitmap(src: Bitmap, canvasSize: IntSize, strokes: List<DoodleStroke>): Bitmap {
    val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: Bitmap.createBitmap(
        src.width.coerceAtLeast(1),
        src.height.coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
    ).also {
        android.graphics.Canvas(it).drawBitmap(src, 0f, 0f, null)
    }
    if (strokes.isEmpty() || canvasSize.width <= 0 || canvasSize.height <= 0) return out
    val canvas = android.graphics.Canvas(out)
    val sx = out.width.toFloat() / canvasSize.width.toFloat()
    val sy = out.height.toFloat() / canvasSize.height.toFloat()
    val strokePx = ((sx + sy) * 0.5f * 10f).coerceIn(6f, 24f)

    for (s in strokes) {
        if (s.points.size < 2) continue
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = s.color.toArgb()
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (s.isRect) {
            val p0 = s.points.first()
            val p1 = s.points.last()
            canvas.drawRect(
                minOf(p0.x, p1.x) * sx,
                minOf(p0.y, p1.y) * sy,
                maxOf(p0.x, p1.x) * sx,
                maxOf(p0.y, p1.y) * sy,
                paint
            )
        } else {
            val path = Path().apply {
                moveTo(s.points.first().x * sx, s.points.first().y * sy)
                for (i in 1 until s.points.size) {
                    lineTo(s.points[i].x * sx, s.points[i].y * sy)
                }
            }
            canvas.drawPath(path, paint)
        }
    }
    return out
}

/**
 * Shown automatically on next app launch if `CrashGuard` captured an uncaught exception.
 */
@Composable
fun CrashRecoveryModal(st: AppState) {
    val crash = st.pendingCrash ?: return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val timeStr = remember(crash.ts) {
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(crash.ts))
    }

    DraAlertDialog(
        onDismissRequest = { st.dismissPendingCrash() },
        containerColor = skin.sheetBg,
        title = {
            Txt(
                value = if (zh) "检测到上次意外闪退" else "Previous Crash Captured",
                style = T.h2,
                color = skin.bad
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(
                    value = if (zh) "时间：$timeStr · 版本 ${crash.versionName} (${crash.threadName})" else "$timeStr · v${crash.versionName}",
                    style = T.micro,
                    color = skin.sub
                )
                Txt(
                    value = crash.exceptionSummary,
                    style = T.capBold,
                    color = skin.ink
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(skin.card2)
                        .verticalScroll(rememberScrollState())
                        .padding(9.dp)
                ) {
                    Txt(value = crash.stackTrace.take(3000), style = T.mono, color = skin.sub)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineBtn(if (zh) "GitHub 反馈" else "Report Issue") {
                    st.openGitHubFeedbackIssue(crash)
                }
                SolidBtn(if (zh) "复制诊断包" else "Copy") {
                    st.copyCrashDiagnostics(crash)
                    st.dismissPendingCrash()
                }
            }
        },
        dismissButton = {
            OutlineBtn(if (zh) "知道了" else "Dismiss") {
                st.dismissPendingCrash()
            }
        }
    )
}
