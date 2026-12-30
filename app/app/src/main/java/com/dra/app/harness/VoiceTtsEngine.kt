package com.dra.app.harness

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure JVM Markdown-to-speech sanitizer & sentence splitter so AI replies sound natural
 * when read aloud (no raw `#`, `**`, code fences, URLs, or Markdown table pipes).
 */
object TtsMarkdownCleaner {
    private val CODE_BLOCK_RE = Regex("""```[\s\S]*?```""")
    private val INLINE_CODE_RE = Regex("""`([^`]+)`""")
    private val MD_LINK_RE = Regex("""\[([^\]]+)]\(([^)]+)\)""")
    private val RAW_URL_RE = Regex("""https?://\S+""")
    private val HTML_TAG_RE = Regex("""<[^>]+>""")
    private val TABLE_SEP_RE = Regex("""(?m)^\s*\|?[\s:-]+\|[\s|:-]*$""")
    private val HEADING_RE = Regex("""(?m)^\s{0,3}#{1,6}\s+""")
    private val QUOTE_LIST_RE = Regex("""(?m)^\s*(?:>\s*|[-*+]\s+)""")
    private val MULTI_SPACE_RE = Regex("""[ \t]+""")
    private val MULTI_NL_RE = Regex("""\n{2,}""")

    fun isMostlyChinese(text: String): Boolean {
        var cjk = 0
        var latin = 0
        for (ch in text) {
            when {
                ch in '\u4E00'..'\u9FFF' -> cjk++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            }
        }
        return cjk >= 2 || cjk * 3 >= latin
    }

    fun cleanForSpeech(rawMarkdown: String, zhFallback: Boolean = true): String {
        if (rawMarkdown.isBlank()) return ""
        val zh = isMostlyChinese(rawMarkdown) || zhFallback
        var s = rawMarkdown.replace("\r\n", "\n")
        s = CODE_BLOCK_RE.replace(s, if (zh) "，这里有一段代码，" else ", code snippet, ")
        s = TABLE_SEP_RE.replace(s, "")
        s = MD_LINK_RE.replace(s) { it.groupValues[1] }
        s = RAW_URL_RE.replace(s, if (zh) "链接" else "link")
        s = INLINE_CODE_RE.replace(s) { it.groupValues[1] }
        s = HTML_TAG_RE.replace(s, " ")
        s = HEADING_RE.replace(s, "")
        s = QUOTE_LIST_RE.replace(s, "")
        s = s.replace("**", "")
            .replace("__", "")
            .replace("~~", "")
            .replace("|", "，")
            .replace("*", "")
        s = MULTI_SPACE_RE.replace(s, " ")
        s = MULTI_NL_RE.replace(s, "\n")
        return s.trim()
    }

    fun splitChunks(cleanText: String, maxChunkChars: Int = 260): List<String> {
        val text = cleanText.trim()
        if (text.isEmpty()) return emptyList()
        val limit = maxChunkChars.coerceIn(80, 1200)
        if (text.length <= limit) return listOf(text)
        val sentences = Regex("""[^。！？.!?\n]+[。！？.!?\n]*""").findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (sent in sentences) {
            if (sent.length > limit) {
                if (cur.isNotEmpty()) {
                    out.add(cur.toString().trim())
                    cur.clear()
                }
                var i = 0
                while (i < sent.length) {
                    val end = (i + limit).coerceAtMost(sent.length)
                    out.add(sent.substring(i, end).trim())
                    i = end
                }
            } else if (cur.length + sent.length + 1 > limit && cur.isNotEmpty()) {
                out.add(cur.toString().trim())
                cur.clear()
                cur.append(sent)
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(sent)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString().trim())
        return out
    }
}

/**
 * Hybrid Android speech engine:
 * 1. Uses native `sherpa-onnx` `OfflineTts` (`vits-melo-tts-zh_en` int8, ~71 MB bilingual zh+en)
 *    when installed, OR whenever a domestic Chinese ROM (e.g. HyperOS/MIUI) has no system `TTS_SERVICE`.
 * 2. Uses Android system `TextToSpeech` automatically if the device has a working system TTS service
 *    and the user hasn't downloaded MeloTTS.
 */
class VoiceTtsEngine(private val ctx: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val seqGen = AtomicLong(0L)
    private val synthExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "dra-offline-tts").apply { isDaemon = true }
    }

    // System Android TTS state
    private var sysTts: TextToSpeech? = null
    @Volatile
    private var sysInitialized = false

    // Offline sherpa-onnx MeloTTS state
    private val ttsDir = File(ctx.filesDir, "tts/melo_zh_en")
    private val modelFile = File(ttsDir, "model.int8.onnx")
    private val lexiconFile = File(ttsDir, "lexicon.txt")
    private val tokensFile = File(ttsDir, "tokens.txt")
    private val dictDir = File(ttsDir, "dict")
    private val offlineLock = Any()
    @Volatile
    private var offlineTts: OfflineTts? = null
    @Volatile
    private var activeTrack: AudioTrack? = null
    private val downloadCancelled = AtomicBoolean(false)

    // Playback tracking
    @Volatile
    private var activeMsgId: String? = null
    @Volatile
    private var activeRunToken: Long = 0L
    private var pendingSysSpeak: (() -> Unit)? = null
    private var lastStateCallback: ((String?) -> Unit)? = null

    fun hasSystemTtsService(): Boolean {
        val list = runCatching {
            ctx.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
        }.getOrDefault(emptyList())
        return list.isNotEmpty()
    }

    fun isOfflineModelReady(): Boolean {
        return modelFile.isFile && modelFile.length() >= MIN_MODEL_BYTES &&
            lexiconFile.isFile && lexiconFile.length() >= MIN_LEXICON_BYTES &&
            tokensFile.isFile && tokensFile.length() >= 100L &&
            File(dictDir, "jieba.dict.utf8").isFile &&
            File(dictDir, "hmm_model.utf8").isFile
    }

    fun installedSizeBytes(): Long {
        if (!ttsDir.exists()) return 0L
        return ttsDir.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".part") }
            .sumOf { it.length() }
    }

    private val downloadLock = Any()
    @Volatile
    private var activeDownloadConn: HttpURLConnection? = null

    fun cancelDownload() {
        downloadCancelled.set(true)
        val c = activeDownloadConn
        activeDownloadConn = null
        if (c != null) {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                Thread({ runCatching { c.disconnect() } }, "dra-tts-cancel").apply { isDaemon = true; start() }
            } else {
                runCatching { c.disconnect() }
            }
        }
    }

    fun clearOfflineModel() {
        cancelDownload()
        stop()
        synchronized(offlineLock) {
            runCatching { offlineTts?.release() }
            offlineTts = null
        }
        runCatching { ttsDir.deleteRecursively() }
    }

    /**
     * Downloads compact quantized bilingual MeloTTS (`vits-melo-tts-zh_en` int8, ~71 MB total)
     * from Mainland China `hf-mirror.com` (fallback `huggingface.co`) with HTTP Range resume.
     */
    fun downloadOfflineModel(onProgress: (AsrDownloadProgress) -> Unit): Result<Unit> = synchronized(downloadLock) {
        if (isOfflineModelReady()) return@synchronized Result.success(Unit)
        downloadCancelled.set(false)
        ttsDir.mkdirs()
        File(dictDir, "pos_dict").mkdirs()

        val filesSpec = listOf(
            Triple("tokens.txt", 100L, 655L),
            Triple("date.fst", 1_000L, 59_154L),
            Triple("number.fst", 1_000L, 64_482L),
            Triple("phone.fst", 1_000L, 88_630L),
            Triple("new_heteronym.fst", 1_000L, 21_974L),
            Triple("dict/user.dict.utf8", 10L, 49L),
            Triple("dict/stop_words.utf8", 500L, 8_974L),
            Triple("dict/hmm_model.utf8", 50_000L, 519_739L),
            Triple("dict/idf.utf8", 500_000L, 5_998_717L),
            Triple("dict/jieba.dict.utf8", 500_000L, 5_071_204L),
            Triple("dict/pos_dict/prob_start.utf8", 100L, 4_347L),
            Triple("dict/pos_dict/prob_trans.utf8", 10_000L, 124_159L),
            Triple("dict/pos_dict/char_state_tab.utf8", 50_000L, 327_139L),
            Triple("dict/pos_dict/prob_emit.utf8", 200_000L, 1_687_686L),
            Triple("lexicon.txt", 1_000_000L, 6_837_671L),
            Triple("model.int8.onnx", MIN_MODEL_BYTES, 53_517_430L)
        )
        val totalExpected = filesSpec.sumOf { it.third }
        val mirrors = listOf(
            "国内镜像 (hf-mirror)" to "https://hf-mirror.com/$TTS_REPO_ID/resolve/main/",
            "HuggingFace 官方源" to "https://huggingface.co/$TTS_REPO_ID/resolve/main/"
        )

        var doneBase = 0L
        for ((relPath, minBytes, estBytes) in filesSpec) {
            val dst = File(ttsDir, relPath)
            dst.parentFile?.mkdirs()
            if (dst.isFile && dst.length() >= minBytes) {
                doneBase += dst.length()
                continue
            }
            var ok = false
            var lastErr = "下载失败"
            for ((mirrorLbl, baseUrl) in mirrors) {
                if (downloadCancelled.get()) return Result.failure(IllegalStateException("已取消下载"))
                val part = File(dst.parentFile, "${dst.name}.part")
                val res = downloadSingleFile(
                    urlStr = baseUrl + relPath,
                    partFile = part,
                    dstFile = dst,
                    minBytes = minBytes
                ) { fDone, _ ->
                    val phase = when {
                        relPath == "model.int8.onnx" -> "下载 MeloTTS 语音模型…"
                        relPath == "lexicon.txt" -> "下载中英双语词典…"
                        else -> "下载中文分词与韵律词表…"
                    }
                    onProgress(
                        AsrDownloadProgress(
                            doneBytes = doneBase + fDone,
                            totalBytes = max(totalExpected, doneBase + fDone),
                            phase = phase,
                            mirrorLabel = mirrorLbl
                        )
                    )
                }
                if (res.isSuccess) {
                    doneBase += dst.length().coerceAtLeast(estBytes)
                    ok = true
                    break
                } else {
                    lastErr = res.exceptionOrNull()?.message ?: "网络异常"
                    if (downloadCancelled.get()) return Result.failure(IllegalStateException("已取消下载"))
                }
            }
            if (!ok) return Result.failure(IllegalStateException("朗读引擎下载失败：$lastErr"))
        }
        return if (isOfflineModelReady()) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("语音模型校验未通过，请重试"))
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
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "Drawork-Mobile/0.1.6")
                    if (resumeOffset > 0L) setRequestProperty("Range", "bytes=$resumeOffset-")
                }
                conn = c
                activeDownloadConn = c
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location").orEmpty()
                    if (loc.isBlank()) return Result.failure(IllegalStateException("HTTP $code"))
                    val nextUrl = URL(URL(currentUrl), loc).toString()
                    currentUrl = HarnessCore.safeUrl(nextUrl) ?: return Result.failure(IllegalStateException("不安全的重定向地址"))
                    redirects++
                    continue
                }
                if (code == 416) {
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
                val cLen = c.contentLengthLong
                val totalExpected = if (cLen > 0L) resumeOffset + cLen else -1L
                var done = resumeOffset
                var lastReport = 0L
                val buf = ByteArray(64 * 1024)
                c.inputStream.use { input ->
                    if (isPartial) {
                        RandomAccessFile(partFile, "rw").use { raf ->
                            raf.seek(resumeOffset)
                            while (true) {
                                if (downloadCancelled.get()) return Result.failure(IllegalStateException("已取消下载"))
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) {
                                    raf.write(buf, 0, n)
                                    done += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastReport >= 120L) {
                                        lastReport = now
                                        onTick(done, totalExpected)
                                    }
                                }
                            }
                        }
                    } else {
                        FileOutputStream(partFile, false).use { out ->
                            while (true) {
                                if (downloadCancelled.get()) return Result.failure(IllegalStateException("已取消下载"))
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) {
                                    out.write(buf, 0, n)
                                    done += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastReport >= 120L) {
                                        lastReport = now
                                        onTick(done, totalExpected)
                                    }
                                }
                            }
                        }
                    }
                }
                onTick(done, max(totalExpected, done))
                if (totalExpected > 0L && abs(partFile.length() - totalExpected) > 64L) {
                    return Result.failure(IllegalStateException("连接中断，请重试断点续传"))
                }
                val actualLen = partFile.length()
                if (actualLen < minBytes) {
                    partFile.delete()
                    return Result.failure(IllegalStateException("文件不完整 ($actualLen bytes)"))
                }
                if (dstFile.exists()) dstFile.delete()
                if (!partFile.renameTo(dstFile)) {
                    partFile.copyTo(dstFile, overwrite = true)
                    partFile.delete()
                }
                return Result.success(Unit)
            }
            Result.failure(IllegalStateException("重定向过多"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "下载异常"))
        } finally {
            if (activeDownloadConn === conn) activeDownloadConn = null
            runCatching { conn?.disconnect() }
        }
    }

    private fun getOrCreateOfflineTts(): OfflineTts {
        offlineTts?.let { return it }
        synchronized(offlineLock) {
            offlineTts?.let { return it }
            if (!isOfflineModelReady()) throw IllegalStateException("MeloTTS 离线朗读模型尚未下载")
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val vits = OfflineTtsVitsModelConfig(
                model = modelFile.absolutePath,
                lexicon = lexiconFile.absolutePath,
                tokens = tokensFile.absolutePath,
                dictDir = dictDir.absolutePath,
                noiseScale = 0.667f,
                noiseScaleW = 0.8f,
                lengthScale = 1.0f
            )
            val ruleFsts = listOf("phone.fst", "date.fst", "number.fst", "new_heteronym.fst")
                .map { File(ttsDir, it) }
                .filter { it.isFile && it.length() > 100L }
                .joinToString(",") { it.absolutePath }
            val cfg = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = vits,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                ),
                ruleFsts = ruleFsts,
                maxNumSentences = 1,
                silenceScale = 0.2f
            )
            val created = OfflineTts(assetManager = null, config = cfg)
            offlineTts = created
            return created
        }
    }

    fun toggle(
        msgId: String,
        rawText: String,
        zh: Boolean,
        onState: (speakingMsgId: String?) -> Unit,
        onNeedOfflineDownload: () -> Unit,
        onError: (String) -> Unit
    ) {
        lastStateCallback = onState
        if (activeMsgId == msgId) {
            stop()
            return
        }
        val clean = TtsMarkdownCleaner.cleanForSpeech(rawText, zhFallback = zh)
        if (clean.isBlank()) {
            onError(if (zh) "该回复暂无可朗读的正文内容" else "No readable text in this reply")
            return
        }
        val chunks = TtsMarkdownCleaner.splitChunks(clean)
        if (chunks.isEmpty()) return

        // Prefer built-in neural sherpa-onnx MeloTTS whenever ready!
        if (isOfflineModelReady()) {
            speakWithOfflineMeloTts(msgId, chunks, zh, onError)
            return
        }

        // If device has a real system TTS service, use it with zero download; otherwise prompt MeloTTS download
        if (hasSystemTtsService()) {
            speakWithSystemTts(msgId, clean, chunks, zh, onNeedOfflineDownload, onError)
        } else {
            onNeedOfflineDownload()
        }
    }

    private fun speakWithOfflineMeloTts(
        msgId: String,
        chunks: List<String>,
        zh: Boolean,
        onError: (String) -> Unit
    ) {
        stopInternal(notify = false)
        val runToken = seqGen.incrementAndGet()
        activeMsgId = msgId
        activeRunToken = runToken
        emitState(msgId)

        synthExec.submit {
            var track: AudioTrack? = null
            try {
                val sr = synchronized(offlineLock) {
                    val engine = getOrCreateOfflineTts()
                    engine.sampleRate().coerceAtLeast(16_000)
                }
                if (activeRunToken != runToken) return@submit
                val minBuf = AudioTrack.getMinBufferSize(
                    sr,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(8192)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                activeTrack = track
                track.play()

                val ttsSentences = TtsMarkdownCleaner.splitChunks(chunks.joinToString("\n"), maxChunkChars = 90)
                for (sentence in ttsSentences) {
                    if (activeRunToken != runToken) break
                    val samples = synchronized(offlineLock) {
                        val engine = getOrCreateOfflineTts()
                        engine.generate(text = sentence, sid = 0, speed = 1.05f).samples
                    }
                    if (activeRunToken != runToken) break
                    if (samples.isNotEmpty()) {
                        var offset = 0
                        val frameStep = 2048
                        while (offset < samples.size && activeRunToken == runToken) {
                            val n = (samples.size - offset).coerceAtMost(frameStep)
                            val pcm = ShortArray(n) { i ->
                                (samples[offset + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                            }
                            runCatching { track?.write(pcm, 0, pcm.size) }
                            offset += n
                        }
                    }
                }
            } catch (e: Exception) {
                if (activeRunToken == runToken) {
                    mainHandler.post { onError(if (zh) "离线朗读失败：${e.message ?: "引擎异常"}" else "Offline TTS error: ${e.message}") }
                }
            } finally {
                if (activeTrack === track) activeTrack = null
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
                if (activeRunToken == runToken) {
                    activeMsgId = null
                    emitState(null)
                }
            }
        }
    }

    private fun speakWithSystemTts(
        msgId: String,
        clean: String,
        chunks: List<String>,
        zh: Boolean,
        onNeedOfflineDownload: () -> Unit,
        onError: (String) -> Unit
    ) {
        stopInternal(notify = false)
        val runToken = seqGen.incrementAndGet()
        activeMsgId = msgId
        activeRunToken = runToken
        emitState(msgId)

        val speakBlock: () -> Unit = {
            val engine = sysTts
            if (engine == null || !sysInitialized) {
                activeMsgId = null
                emitState(null)
                mainHandler.post { onNeedOfflineDownload() }
            } else {
                val preferZh = TtsMarkdownCleaner.isMostlyChinese(clean)
                val targetLocale = if (preferZh) Locale.SIMPLIFIED_CHINESE else Locale.US
                val langRes = runCatching { engine.setLanguage(targetLocale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    runCatching { engine.setLanguage(Locale.getDefault()) }
                }
                runCatching { engine.setSpeechRate(1.06f) }
                val lastUttId = "dra_tts_${runToken}_${chunks.lastIndex}"
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == lastUttId && activeRunToken == runToken) {
                            activeMsgId = null
                            emitState(null)
                        }
                    }
                    @Deprecated("Deprecated in Android API")
                    override fun onError(utteranceId: String?) {
                        if (activeRunToken == runToken) {
                            activeMsgId = null
                            emitState(null)
                            mainHandler.post { onError(if (zh) "语音朗读中断" else "Speech playback interrupted") }
                        }
                    }
                })
                for ((idx, chunk) in chunks.withIndex()) {
                    val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    val uttId = "dra_tts_${runToken}_$idx"
                    val params = Bundle().apply {
                        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, uttId)
                    }
                    val status = runCatching { engine.speak(chunk, mode, params, uttId) }.getOrDefault(TextToSpeech.ERROR)
                    if (status == TextToSpeech.ERROR) {
                        if (idx == 0) {
                            activeMsgId = null
                            emitState(null)
                            mainHandler.post { onNeedOfflineDownload() }
                        }
                        break
                    }
                }
            }
        }

        if (sysInitialized && sysTts != null) {
            speakBlock()
        } else {
            pendingSysSpeak = speakBlock
            if (sysTts == null) {
                sysTts = TextToSpeech(ctx.applicationContext) { status ->
                    val ok = (status == TextToSpeech.SUCCESS)
                    sysInitialized = ok
                    val task = pendingSysSpeak
                    pendingSysSpeak = null
                    if (ok) {
                        task?.invoke()
                    } else {
                        runCatching { sysTts?.shutdown() }
                        sysTts = null
                        sysInitialized = false
                        if (task != null || activeMsgId != null || activeRunToken == runToken) {
                            activeMsgId = null
                            emitState(null)
                            mainHandler.post { onNeedOfflineDownload() }
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        stopInternal(notify = true)
    }

    private fun stopInternal(notify: Boolean) {
        activeRunToken = seqGen.incrementAndGet()
        activeMsgId = null
        pendingSysSpeak = null
        runCatching { sysTts?.stop() }
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        }
        if (notify) emitState(null)
    }

    private fun emitState(id: String?) {
        val cb = lastStateCallback ?: return
        mainHandler.post { cb(id) }
    }

    companion object {
        const val TTS_REPO_ID = "csukuangfj/vits-melo-tts-zh_en"
        private const val MIN_MODEL_BYTES = 45_000_000L
        private const val MIN_LEXICON_BYTES = 1_000_000L
    }
}
