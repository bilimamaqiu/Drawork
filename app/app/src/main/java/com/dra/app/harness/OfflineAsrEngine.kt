package com.dra.app.harness

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class DecodedWavAudio(
    val samples: FloatArray,
    val sampleRate: Int,
    val durationMs: Long
)

data class AsrDownloadProgress(
    val doneBytes: Long,
    val totalBytes: Long,
    val phase: String,
    val mirrorLabel: String = ""
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (doneBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Pure JVM helpers for WAV parsing, waveform extraction, and SenseVoice output cleanup.
 * Separated as an object so JVM unit tests run without Android runtime dependencies.
 */
object VoiceAudioCodec {
    private val SENSEVOICE_TAG_RE = Regex("""<\|[^|>]*\|>""")

    /**
     * Parses a 16-bit PCM RIFF/WAVE payload into normalized `FloatArray` samples in `[-1f, 1f]`.
     * Scans RIFF sub-chunks instead of assuming a fixed 44-byte header (safe with LIST/INFO chunks).
     */
    fun decodeWavPcm16(wavBytes: ByteArray): DecodedWavAudio {
        if (wavBytes.size < 44) throw IllegalArgumentException("WAV payload too short (${wavBytes.size} bytes)")
        val riff = String(wavBytes, 0, 4, Charsets.US_ASCII)
        val wave = String(wavBytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") {
            throw IllegalArgumentException("Invalid WAV header: $riff/$wave")
        }
        val bb = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        var off = 12
        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOff = -1
        var dataLen = 0
        while (off + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, off, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(off + 4).toLong() and 0xFFFFFFFFL
            val body = off + 8
            if (chunkId == "fmt " && body + 16 <= wavBytes.size) {
                audioFormat = bb.getShort(body).toInt() and 0xFFFF
                channels = bb.getShort(body + 2).toInt() and 0xFFFF
                sampleRate = bb.getInt(body + 4)
                bitsPerSample = bb.getShort(body + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOff = body
                dataLen = min(chunkSize, (wavBytes.size - body).toLong()).toInt().coerceAtLeast(0)
                break
            }
            val next = body.toLong() + chunkSize + (chunkSize and 1L)
            if (next <= off || next > wavBytes.size) break
            off = next.toInt()
        }
        if (sampleRate <= 0 || channels <= 0) throw IllegalArgumentException("Missing fmt chunk in WAV")
        if (dataOff < 0 || dataLen <= 1) throw IllegalArgumentException("Missing data chunk in WAV")
        if (audioFormat != 1) throw IllegalArgumentException("Unsupported WAV format (expected PCM=1): $audioFormat")
        if (bitsPerSample != 16) throw IllegalArgumentException("Unsupported WAV bit depth: $bitsPerSample")

        val bytesPerFrame = channels * 2
        val frameCount = dataLen / bytesPerFrame
        val samples = FloatArray(frameCount)
        for (i in 0 until frameCount) {
            val framePos = dataOff + i * bytesPerFrame
            if (channels == 1) {
                samples[i] = bb.getShort(framePos).toFloat() / 32768f
            } else {
                var sum = 0f
                for (ch in 0 until channels) {
                    sum += bb.getShort(framePos + ch * 2).toFloat() / 32768f
                }
                samples[i] = sum / channels.toFloat()
            }
        }
        val durationMs = if (sampleRate > 0) (frameCount.toLong() * 1000L) / sampleRate.toLong() else 0L
        return DecodedWavAudio(samples = samples, sampleRate = sampleRate, durationMs = durationMs)
    }

    /**
     * Computes `bars` normalized RMS amplitude peaks in `[0.14f, 1f]` from 16-bit signed LE PCM bytes
     * for rendering crisp WeChat/Telegram-style waveform bars inside voice message bubbles.
     */
    fun extractWaveformPeaks(pcm16Le: ByteArray, bars: Int = 18): List<Float> {
        val count = bars.coerceIn(6, 48)
        val totalSamples = pcm16Le.size / 2
        if (totalSamples <= 0) return List(count) { 0.22f }
        val bb = ByteBuffer.wrap(pcm16Le).order(ByteOrder.LITTLE_ENDIAN)
        val raw = FloatArray(count)
        var maxRms = 0.001f
        for (b in 0 until count) {
            val start = (b.toLong() * totalSamples / count).toInt()
            val end = max(start + 1, ((b + 1).toLong() * totalSamples / count).toInt().coerceAtMost(totalSamples))
            var sumSq = 0.0
            val stride = max(1, (end - start) / 160)
            var n = 0
            var i = start
            while (i < end) {
                val v = bb.getShort(i * 2).toFloat() / 32768f
                sumSq += (v * v).toDouble()
                n++
                i += stride
            }
            val rms = if (n > 0) sqrt(sumSq / n).toFloat() else 0f
            raw[b] = rms
            if (rms > maxRms) maxRms = rms
        }
        val floor = max(maxRms, 0.04f)
        return raw.map { v ->
            val norm = (v / floor).coerceIn(0f, 1f)
            (0.16f + norm * 0.84f).coerceIn(0.16f, 1f)
        }
    }

    /**
     * Computes instantaneous normalized RMS level in `[0f, 1f]` from a live `AudioRecord` PCM16 chunk.
     */
    fun chunkRmsLevel(pcm16Le: ByteArray, lengthBytes: Int): Float {
        val sampleCount = (lengthBytes.coerceAtMost(pcm16Le.size)) / 2
        if (sampleCount <= 0) return 0f
        val bb = ByteBuffer.wrap(pcm16Le).order(ByteOrder.LITTLE_ENDIAN)
        var sumSq = 0.0
        var i = 0
        val stride = max(1, sampleCount / 128)
        var n = 0
        while (i < sampleCount) {
            val v = bb.getShort(i * 2).toFloat() / 32768f
            sumSq += (v * v).toDouble()
            n++
            i += stride
        }
        val rms = if (n > 0) sqrt(sumSq / n).toFloat() else 0f
        // Perceptual boost so normal conversational speech fills ~40-85% of the waveform meter
        return (rms * 4.2f).coerceIn(0f, 1f)
    }

    /**
     * Strips SenseVoice inline metadata tags (e.g. `<|zh|><|NEUTRAL|><|Speech|><|withitn|>`)
     * and cleans extra whitespace.
     */
    fun cleanSenseVoiceText(raw: String): String {
        if (raw.isBlank()) return ""
        return SENSEVOICE_TAG_RE.replace(raw, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /**
     * Dynamic bubble width (in dp) scaling naturally with voice message duration (1s..30s).
     */
    fun voiceBubbleWidthDp(durationSec: Int): Float {
        val sec = durationSec.coerceIn(1, 30)
        return (136f + (sec - 1) * (128f / 29f)).coerceIn(136f, 264f)
    }
}

/**
 * Manages persisted user voice clips under `<filesDir>/voice/v_<ts>_<rand>.wav`.
 */
class VoiceMessageStorage(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "voice").apply { mkdirs() }

    fun saveWav(wavBytes: ByteArray): String {
        dir.mkdirs()
        val rand = (Math.random() * 9000 + 1000).toInt()
        val name = "v_${System.currentTimeMillis()}_$rand.wav"
        val out = File(dir, name)
        out.writeBytes(wavBytes)
        return "voice/$name"
    }

    fun resolve(relPath: String): File? {
        val clean = relPath.trim().replace('\\', '/')
        if (clean.isBlank() || clean.startsWith("/") || clean.contains('\u0000') || clean.contains("..")) return null
        val sub = if (clean.startsWith("voice/")) clean.removePrefix("voice/") else clean
        if (sub.isBlank() || sub.contains('/')) return null
        val rootCanon = runCatching { dir.canonicalFile }.getOrNull() ?: return null
        val cand = File(rootCanon, sub)
        val candCanon = runCatching { cand.canonicalFile }.getOrNull() ?: return null
        if (candCanon.parentFile != rootCanon) return null
        return candCanon.takeIf { it.isFile && it.length() > 44L }
    }

    fun readBytes(relPath: String): ByteArray? = resolve(relPath)?.let { runCatching { it.readBytes() }.getOrNull() }

    fun delete(relPath: String) {
        resolve(relPath)?.let { runCatching { it.delete() } }
    }
}

/**
 * Manages on-device `sherpa-onnx` SenseVoice-Small (int8, zh/en/yue/ja/ko mixed + auto punctuation + ITN)
 * model download (domestic `hf-mirror.com` primary + `huggingface.co` fallback, resumable `.part`) and
 * lazy singleton `OfflineRecognizer` execution.
 */
class OfflineAsrEngine(private val ctx: Context) {
    private val modelDir = File(ctx.filesDir, "asr/sensevoice")
    private val modelFile = File(modelDir, "model.int8.onnx")
    private val tokensFile = File(modelDir, "tokens.txt")

    private val engineLock = Any()
    private val downloadLock = Any()
    private val downloadCancelled = AtomicBoolean(false)
    @Volatile
    private var activeDownloadConn: HttpURLConnection? = null
    @Volatile
    private var recognizer: OfflineRecognizer? = null

    fun isModelReady(): Boolean {
        return modelFile.isFile && modelFile.length() >= MIN_MODEL_BYTES &&
            tokensFile.isFile && tokensFile.length() >= MIN_TOKENS_BYTES
    }

    fun installedSizeBytes(): Long {
        if (!modelDir.isDirectory) return 0L
        return modelDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun cancelDownload() {
        downloadCancelled.set(true)
        val c = activeDownloadConn
        activeDownloadConn = null
        if (c != null) {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                Thread({ runCatching { c.disconnect() } }, "dra-asr-cancel").apply { isDaemon = true; start() }
            } else {
                runCatching { c.disconnect() }
            }
        }
    }

    fun clearModel() {
        synchronized(engineLock) {
            runCatching { recognizer?.release() }
            recognizer = null
        }
        runCatching { modelDir.deleteRecursively() }
    }

    /**
     * Downloads `tokens.txt` (~316 KB) and `model.int8.onnx` (~226 MB) with HTTP Range resume.
     * Tries Mainland China `hf-mirror.com` first, then falls back to `huggingface.co`.
     */
    fun downloadModel(onProgress: (AsrDownloadProgress) -> Unit): Result<Unit> = synchronized(downloadLock) {
        if (isModelReady()) return@synchronized Result.success(Unit)
        downloadCancelled.set(false)
        modelDir.mkdirs()

        val targets = listOf(
            Triple("tokens.txt", tokensFile, MIN_TOKENS_BYTES),
            Triple("model.int8.onnx", modelFile, MIN_MODEL_BYTES)
        )
        val mirrors = listOf(
            "国内镜像 (hf-mirror)" to "https://hf-mirror.com/$REPO_ID/resolve/main/",
            "HuggingFace 官方源" to "https://huggingface.co/$REPO_ID/resolve/main/"
        )

        val expectedTotal = 315_894L + 237_115_547L
        var completedBytesBase = 0L

        for ((remoteName, dstFile, minBytes) in targets) {
            if (dstFile.isFile && dstFile.length() >= minBytes) {
                completedBytesBase += dstFile.length()
                continue
            }
            var downloaded = false
            var lastErr = "下载失败"
            for ((mirrorLabel, baseUrl) in mirrors) {
                if (downloadCancelled.get()) {
                    return Result.failure(IllegalStateException("已取消下载"))
                }
                val partFile = File(modelDir, "$remoteName.part")
                val res = downloadSingleFile(
                    urlStr = baseUrl + remoteName,
                    partFile = partFile,
                    dstFile = dstFile,
                    minBytes = minBytes
                ) { fileDone, fileTotal ->
                    val tot = if (remoteName == "model.int8.onnx" && fileTotal > 0L) {
                        completedBytesBase + fileTotal
                    } else {
                        expectedTotal
                    }
                    onProgress(
                        AsrDownloadProgress(
                            doneBytes = completedBytesBase + fileDone,
                            totalBytes = max(tot, completedBytesBase + fileDone),
                            phase = if (remoteName == "tokens.txt") "下载词表…" else "下载 SenseVoice 离线语音模型…",
                            mirrorLabel = mirrorLabel
                        )
                    )
                }
                if (res.isSuccess) {
                    completedBytesBase += dstFile.length()
                    downloaded = true
                    break
                } else {
                    lastErr = res.exceptionOrNull()?.message ?: "网络异常"
                    if (downloadCancelled.get()) {
                        return Result.failure(IllegalStateException("已取消下载"))
                    }
                }
            }
            if (!downloaded) {
                return Result.failure(IllegalStateException("语音模型下载失败：$lastErr"))
            }
        }
        return if (isModelReady()) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("下载的模型文件校验未通过，请重试"))
        }
    }

    private fun downloadSingleFile(
        urlStr: String,
        partFile: File,
        dstFile: File,
        minBytes: Long,
        onTick: (done: Long, total: Long) -> Unit
    ): Result<Unit> {
        var conn: HttpURLConnection? = null
        return try {
            var currentUrl = urlStr
            var resumeOffset = if (partFile.isFile) partFile.length() else 0L
            var redirects = 0
            while (redirects < 6) {
                conn?.disconnect()
                val c = PhoneHttp.openConnection(currentUrl).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 18_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "Drawork-Mobile/0.1.6")
                    if (resumeOffset > 0L) {
                        setRequestProperty("Range", "bytes=$resumeOffset-")
                    }
                }
                conn = c
                activeDownloadConn = c
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location").orEmpty()
                    if (loc.isBlank()) return Result.failure(IllegalStateException("HTTP $code 无跳转地址"))
                    val nextUrl = URL(URL(currentUrl), loc).toString()
                    currentUrl = HarnessCore.safeUrl(nextUrl) ?: return Result.failure(IllegalStateException("不安全的重定向地址"))
                    redirects++
                    continue
                }
                if (code == 416) {
                    // Existing .part is larger than server content — reset and retry cleanly
                    partFile.delete()
                    resumeOffset = 0L
                    redirects++
                    continue
                }
                if (code != 200 && code != 206) {
                    return Result.failure(IllegalStateException("HTTP $code"))
                }
                val contentRange = c.getHeaderField("Content-Range").orEmpty().trim()
                val isPartial = code == 206 && resumeOffset > 0L && contentRange.startsWith("bytes $resumeOffset-")
                if (!isPartial) resumeOffset = 0L
                val contentLen = c.contentLengthLong
                val totalExpected = if (contentLen > 0L) resumeOffset + contentLen else -1L

                var done = resumeOffset
                var lastReportAt = 0L
                val buf = ByteArray(64 * 1024)
                c.inputStream.use { input ->
                    if (isPartial) {
                        RandomAccessFile(partFile, "rw").use { raf ->
                            raf.seek(resumeOffset)
                            while (true) {
                                if (downloadCancelled.get()) {
                                    return Result.failure(IllegalStateException("已取消下载"))
                                }
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) {
                                    raf.write(buf, 0, n)
                                    done += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastReportAt >= 120L) {
                                        lastReportAt = now
                                        onTick(done, totalExpected)
                                    }
                                }
                            }
                        }
                    } else {
                        FileOutputStream(partFile, false).use { out ->
                            while (true) {
                                if (downloadCancelled.get()) {
                                    return Result.failure(IllegalStateException("已取消下载"))
                                }
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) {
                                    out.write(buf, 0, n)
                                    done += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastReportAt >= 120L) {
                                        lastReportAt = now
                                        onTick(done, totalExpected)
                                    }
                                }
                            }
                        }
                    }
                }
                onTick(done, max(totalExpected, done))
                if (totalExpected > 0L && abs(partFile.length() - totalExpected) > 64L) {
                    return Result.failure(IllegalStateException("连接中断，已缓存 ${partFile.length() / (1024 * 1024)} MB，请点重试断点续传"))
                }
                val actualLen = partFile.length()
                if (actualLen < minBytes) {
                    partFile.delete()
                    return Result.failure(IllegalStateException("文件内容不完整 ($actualLen bytes)"))
                }
                if (dstFile.exists()) dstFile.delete()
                if (!partFile.renameTo(dstFile)) {
                    partFile.copyTo(dstFile, overwrite = true)
                    partFile.delete()
                }
                return Result.success(Unit)
            }
            Result.failure(IllegalStateException("重定向次数过多"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "下载异常"))
        } finally {
            if (activeDownloadConn === conn) activeDownloadConn = null
            runCatching { conn?.disconnect() }
        }
    }

    private fun getOrCreateRecognizer(): OfflineRecognizer {
        recognizer?.let { return it }
        synchronized(engineLock) {
            recognizer?.let { return it }
            if (!isModelReady()) {
                throw IllegalStateException("SenseVoice 离线语音模型尚未下载")
            }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val senseVoiceCfg = OfflineSenseVoiceModelConfig(
                model = modelFile.absolutePath,
                language = "auto",
                useInverseTextNormalization = true
            )
            val modelCfg = OfflineModelConfig(
                senseVoice = senseVoiceCfg,
                tokens = tokensFile.absolutePath,
                numThreads = threads,
                debug = false,
                provider = "cpu"
            )
            val recCfg = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
                modelConfig = modelCfg,
                decodingMethod = "greedy_search"
            )
            val created = OfflineRecognizer(assetManager = null, config = recCfg)
            recognizer = created
            return created
        }
    }

    /**
     * Transcribes a 16kHz PCM16 WAV byte array offline on-device using sherpa-onnx SenseVoice.
     * Thread-safe and reusable across concurrent callers.
     */
    fun transcribeWavBytes(wavBytes: ByteArray): Result<String> {
        return runCatching {
            val decoded = VoiceAudioCodec.decodeWavPcm16(wavBytes)
            if (decoded.samples.isEmpty()) return@runCatching ""
            synchronized(engineLock) {
                val rec = getOrCreateRecognizer()
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(decoded.samples, decoded.sampleRate)
                    rec.decode(stream)
                    val res = rec.getResult(stream)
                    VoiceAudioCodec.cleanSenseVoiceText(res.text)
                } finally {
                    runCatching { stream.release() }
                }
            }
        }
    }

    fun transcribeWavFile(file: File): Result<String> {
        if (!file.isFile || file.length() <= 44L) {
            return Result.failure(IllegalArgumentException("语音文件不存在或已损坏"))
        }
        return transcribeWavBytes(file.readBytes())
    }

    companion object {
        const val REPO_ID = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09"
        private const val MIN_MODEL_BYTES = 180_000_000L
        private const val MIN_TOKENS_BYTES = 50_000L
    }
}

/**
 * Single-instance voice message playback controller with smooth progress updates.
 * Tapping a new voice message stops any currently playing message cleanly.
 */
class VoiceAudioPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: MediaPlayer? = null
    private var tickerJob: Job? = null
    private var activeId: String? = null

    fun toggle(
        msgId: String,
        wavFile: File,
        onState: (playingId: String?, progress: Float) -> Unit,
        onError: (String) -> Unit
    ) {
        if (activeId == msgId && player != null) {
            stop(onState)
            return
        }
        stop(onState)
        if (!wavFile.isFile || wavFile.length() <= 44L) {
            onError("语音文件不存在或已被清理")
            return
        }
        var createdMp: MediaPlayer? = null
        try {
            val mp = MediaPlayer().also { createdMp = it }.apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(wavFile.absolutePath)
                setOnCompletionListener {
                    stop(onState)
                }
                setOnErrorListener { _, _, _ ->
                    stop(onState)
                    onError("语音播放失败")
                    true
                }
                prepare()
                start()
            }
            player = mp
            activeId = msgId
            onState(msgId, 0.02f)
            tickerJob = scope.launch {
                while (isActive && player === mp) {
                    val dur = runCatching { mp.duration }.getOrDefault(0)
                    val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                    if (dur > 0) {
                        onState(msgId, (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f))
                    }
                    delay(55)
                }
            }
        } catch (e: Exception) {
            if (player == null) {
                runCatching { createdMp?.release() }
            }
            stop(onState)
            onError("无法播放语音：${e.message ?: "音频异常"}")
        }
    }

    fun stop(onState: ((playingId: String?, progress: Float) -> Unit)? = null) {
        tickerJob?.cancel()
        tickerJob = null
        val prev = player
        player = null
        activeId = null
        if (prev != null) {
            runCatching { if (prev.isPlaying) prev.stop() }
            runCatching { prev.release() }
        }
        onState?.invoke(null, 0f)
    }
}
