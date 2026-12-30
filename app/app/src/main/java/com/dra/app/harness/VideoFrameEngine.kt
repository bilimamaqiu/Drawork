package com.dra.app.harness

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class VideoMetaInfo(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val rotation: Int = 0,
    val bitrate: Long = 0L,
    val mimeType: String = "",
    val hasAudio: Boolean = false
)

data class ExtractedFrameItem(
    val index: Int,
    val timeSec: Double,
    val timeLabel: String,
    val relPath: String,
    val width: Int,
    val height: Int
)

data class VideoFrameExtractResult(
    val ok: Boolean,
    val sourceLabel: String = "",
    val meta: VideoMetaInfo = VideoMetaInfo(),
    val frames: List<ExtractedFrameItem> = emptyList(),
    val storyboardRelPath: String = "",
    val error: String = ""
)

/**
 * Pure on-device Android video frame extractor powered by `MediaMetadataRetriever`.
 * Supports both local workspace videos (mp4/mov/mkv/webm) and remote direct video streams,
 * generating individual frame JPEGs plus a timestamped storyboard contact-sheet grid
 * suitable for multimodal vision LLM inspection without requiring external ffmpeg binaries.
 */
class VideoFrameEngine(
    private val ctx: Context,
    private val ws: WorkspaceManager
) {
    fun isVideoFileName(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in VIDEO_EXTENSIONS
    }

    fun formatTimeLabel(sec: Double): String {
        val total = sec.coerceAtLeast(0.0).roundToInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    private val thumbCache = object : LruCache<String, Bitmap>(16) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    /**
     * Queries byte size of a `content://` URI or local workspace video.
     */
    fun queryLocalVideoSizeBytes(pathOrUri: String): Long {
        val clean = pathOrUri.trim()
        if (clean.startsWith("content://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return -1L
            runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx)
                    }
                }
            }
            return runCatching {
                ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
        }
        val f = resolveReadableLocalFile(clean)
        return if (f != null && f.isFile) f.length() else -1L
    }

    /**
     * Extracts a single lightweight thumbnail (LRU cached) for chat cards & composer preview.
     * Supports both workspace relative paths and zero-copy `content://` URIs.
     */
    fun extractThumbnailBitmap(relPath: String, maxDim: Int = 360): Bitmap? {
        val clean = relPath.trim()
        if (clean.isBlank()) return null
        val cacheKey = "$clean#$maxDim"
        thumbCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }
        val retriever = MediaMetadataRetriever()
        return try {
            if (clean.startsWith("content://", ignoreCase = true)) {
                retriever.setDataSource(ctx, Uri.parse(clean))
            } else {
                val file = resolveReadableLocalFile(clean) ?: return null
                retriever.setDataSource(file.absolutePath)
            }
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val targetUs = if (durMs > 1500L) 800_000L else 0L
            val raw = retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            val scaled = scaleDownBitmap(raw, maxDim)
            if (scaled !== raw) runCatching { raw.recycle() }
            thumbCache.put(cacheKey, scaled)
            scaled
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun probeLocalVideoMeta(relPath: String): VideoMetaInfo? {
        val clean = relPath.trim()
        if (clean.isBlank()) return null
        val retriever = MediaMetadataRetriever()
        return try {
            if (clean.startsWith("content://", ignoreCase = true)) {
                retriever.setDataSource(ctx, Uri.parse(clean))
            } else {
                val file = resolveReadableLocalFile(clean) ?: return null
                retriever.setDataSource(file.absolutePath)
            }
            readMeta(retriever)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Extracts frames from either a local workspace video path, zero-copy `content://` URI, or a safe remote direct media URL.
     */
    fun extractFrames(
        pathOrUrl: String,
        frameCount: Int = 8,
        timestampsSec: List<Double> = emptyList(),
        headers: Map<String, String> = emptyMap(),
        maxFrameWidth: Int = 640
    ): VideoFrameExtractResult {
        val clean = pathOrUrl.trim()
        if (clean.isBlank()) {
            return VideoFrameExtractResult(false, error = "缺少视频路径或直链 (path / url)")
        }
        val count = frameCount.coerceIn(1, 16)
        var tempDownloaded: File? = null
        val bitmapsForGrid = ArrayList<Pair<String, Bitmap>>()
        val retriever = MediaMetadataRetriever()
        try {
            val isRemote = clean.startsWith("http://", true) || clean.startsWith("https://", true)
            val isContentUri = clean.startsWith("content://", true)
            val sourceLabel: String
            if (isRemote) {
                val safeRemote = HarnessCore.safeUrl(clean)
                    ?: return VideoFrameExtractResult(false, clean, error = "远程视频地址不合法或被安全边界拦截")
                sourceLabel = safeRemote
                val dl = downloadMediaToTemp(safeRemote, headers, maxBytes = 28L * 1024L * 1024L)
                if (dl != null && dl.isFile && dl.length() > 4096L) {
                    tempDownloaded = dl
                    retriever.setDataSource(dl.absolutePath)
                } else {
                    val hdr = LinkedHashMap<String, String>()
                    hdr["User-Agent"] = DEFAULT_MOBILE_UA
                    hdr.putAll(headers)
                    retriever.setDataSource(safeRemote, hdr)
                }
            } else if (isContentUri) {
                sourceLabel = clean
                retriever.setDataSource(ctx, Uri.parse(clean))
            } else {
                val localFile = resolveReadableLocalFile(clean)
                    ?: return VideoFrameExtractResult(false, clean, error = "未找到工作区内可读的本地视频文件: $clean")
                sourceLabel = clean
                retriever.setDataSource(localFile.absolutePath)
            }

            val meta = readMeta(retriever)
            val durSec = (meta.durationMs / 1000.0).coerceAtLeast(0.5)
            val targetsSec: List<Double> = if (timestampsSec.isNotEmpty()) {
                timestampsSec.map { it.coerceIn(0.0, durSec) }.distinct().take(16)
            } else {
                buildSampleTimestamps(durSec, count)
            }

            val jobKey = "vf_" + Integer.toHexString(sourceLabel.hashCode()).takeLast(6) + "_" + (System.currentTimeMillis() % 100_000L)
            val outDirRel = ".dra_video_frames/$jobKey"
            val outDirAbs = File(ws.activeDir(), outDirRel).apply { mkdirs() }

            val extractedItems = ArrayList<ExtractedFrameItem>()

            for ((idx, sec) in targetsSec.withIndex()) {
                val us = (sec * 1_000_000.0).toLong().coerceAtLeast(0L)
                val raw = runCatching {
                    retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: runCatching {
                    retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                }.getOrNull() ?: continue

                val scaled = scaleDownBitmap(raw, maxFrameWidth)
                if (scaled !== raw) runCatching { raw.recycle() }
                var addedToGrid = false
                try {
                    val numStr = (idx + 1).toString().padStart(2, '0')
                    val fileName = "frame_$numStr.jpg"
                    val relPath = "$outDirRel/$fileName"
                    val outFile = File(outDirAbs, fileName)
                    FileOutputStream(outFile).use { fos ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                    }
                    val label = formatTimeLabel(sec)
                    extractedItems.add(
                        ExtractedFrameItem(
                            index = idx + 1,
                            timeSec = sec,
                            timeLabel = label,
                            relPath = relPath,
                            width = scaled.width,
                            height = scaled.height
                        )
                    )
                    bitmapsForGrid.add(label to scaled)
                    addedToGrid = true
                } finally {
                    if (!addedToGrid) runCatching { if (!scaled.isRecycled) scaled.recycle() }
                }
            }

            if (extractedItems.isEmpty()) {
                return VideoFrameExtractResult(
                    ok = false,
                    sourceLabel = sourceLabel,
                    meta = meta,
                    error = "视频无法解码抽帧（可能是加密流、非视频链接或格式不支持）"
                )
            }

            val storyboardRel = "$outDirRel/storyboard.jpg"
            val storyboardFile = File(outDirAbs, "storyboard.jpg")
            val gridOk = buildStoryboardGrid(bitmapsForGrid, storyboardFile)

            return VideoFrameExtractResult(
                ok = true,
                sourceLabel = sourceLabel,
                meta = meta,
                frames = extractedItems,
                storyboardRelPath = if (gridOk) storyboardRel else extractedItems.first().relPath
            )
        } catch (t: Throwable) {
            return VideoFrameExtractResult(
                ok = false,
                sourceLabel = clean,
                error = "视频抽帧失败: ${t.message ?: t.javaClass.simpleName}"
            )
        } finally {
            bitmapsForGrid.forEach { (_, bmp) -> runCatching { if (!bmp.isRecycled) bmp.recycle() } }
            runCatching { retriever.release() }
            runCatching { tempDownloaded?.delete() }
        }
    }

    fun executeExtractFramesTool(args: Map<String, Any?>): Pair<ToolOutput, List<String>> {
        val rawPath = HarnessCore.mapStr(args, "path").ifBlank { HarnessCore.mapStr(args, "file") }.trim()
        val rawUrl = HarnessCore.mapStr(args, "url").trim()
        val target = rawPath.ifBlank { rawUrl }
        if (target.isBlank()) {
            return ToolOutput(false, "video_extract_frames missing target", "请提供本地视频路径 `path` 或在线视频直链 `url`。") to emptyList()
        }
        val count = HarnessCore.mapInt(args, "count", 8).coerceIn(1, 16)
        val rawTs = args["timestamps"]
        val timestamps = when (rawTs) {
            is List<*> -> rawTs.mapNotNull { (it as? Number)?.toDouble() ?: it?.toString()?.toDoubleOrNull() }
            is String -> rawTs.split(',', ' ', '，').mapNotNull { it.trim().toDoubleOrNull() }
            else -> emptyList()
        }
        val headers = LinkedHashMap<String, String>()
        val ref = HarnessCore.mapStr(args, "referer")
        if (ref.isNotBlank()) headers["Referer"] = ref

        val res = extractFrames(
            pathOrUrl = target,
            frameCount = count,
            timestampsSec = timestamps,
            headers = headers
        )
        if (!res.ok) {
            return ToolOutput(false, "视频抽帧失败", res.error) to emptyList()
        }

        val durStr = formatTimeLabel(res.meta.durationMs / 1000.0)
        val body = buildString {
            append("视频抽帧完成（Android 原生 MediaMetadataRetriever）\n")
            append("- 来源: ").append(res.sourceLabel).append('\n')
            append("- 时长: ").append(durStr)
            if (res.meta.width > 0 && res.meta.height > 0) {
                append(" · 分辨率: ").append(res.meta.width).append('x').append(res.meta.height)
            }
            append(" · 音轨: ").append(if (res.meta.hasAudio) "有" else "无/未知").append('\n')
            append("- 分镜宫格总览图: ").append(res.storyboardRelPath).append('\n')
            append("- 已抽取关键帧 (").append(res.frames.size).append(" 帧):\n")
            res.frames.forEach { f ->
                append("  #").append(f.index).append(" [").append(f.timeLabel).append("] -> ").append(f.relPath)
                    .append(" (").append(f.width).append('x').append(f.height).append(")\n")
            }
            append("\n提示: 分镜宫格图已自动附带进多模态视觉上下文，可直接基于真实画面逐镜头分析，切勿编造未出现的画面细节。")
        }
        val visionImgs = buildList {
            if (res.storyboardRelPath.isNotBlank()) add(res.storyboardRelPath)
        }
        return ToolOutput(true, "已抽取 ${res.frames.size} 帧 ($durStr)", body) to visionImgs
    }

    /**
     * Encodes an extracted workspace image into a compact base64 JPEG data URL for multimodal LLMs.
     */
    fun encodeImageToDataUrl(relPath: String, maxDim: Int = 1280, quality: Int = 82): String? {
        val f = resolveReadableLocalFile(relPath) ?: return null
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts)
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while ((w / sample) > maxDim * 2 || (h / sample) > maxDim * 2) sample *= 2
        val decOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath, decOpts) ?: return null
        val scaled = scaleDownBitmap(bmp, maxDim)
        if (scaled !== bmp) runCatching { bmp.recycle() }
        return try {
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, bos)
            val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
            "data:image/jpeg;base64,$b64"
        } finally {
            runCatching { scaled.recycle() }
        }
    }

    private fun resolveReadableLocalFile(path: String): File? {
        val clean = path.trim().removePrefix("file://")
        if (clean.isBlank()) return null
        val wsRoot = ws.activeDir()
        val safeInside = HarnessCore.inside(wsRoot, clean.trimStart('/'))
        if (safeInside != null && safeInside.isFile && safeInside.canRead()) return safeInside
        val wsCanonical = runCatching { wsRoot.canonicalPath }.getOrNull()
        val direct = File(clean)
        if (wsCanonical != null && direct.isAbsolute && direct.isFile && direct.canRead()) {
            val dc = runCatching { direct.canonicalPath }.getOrNull().orEmpty()
            val traceCanonical = runCatching { File(ctx.filesDir, "trace").canonicalPath }.getOrNull()
            if (dc == wsCanonical || dc.startsWith(wsCanonical + File.separator)) return direct
            if (traceCanonical != null && (dc == traceCanonical || dc.startsWith(traceCanonical + File.separator))) return direct
        }
        val node = ws.nodeFor(clean) ?: return null
        if (!node.exists() || node.isDir()) return null
        val raw = (node as? FileNode)?.rawFile()
        if (raw != null && raw.isFile && raw.canRead()) return raw
        return null
    }

    private fun downloadMediaToTemp(urlStr: String, extraHeaders: Map<String, String>, maxBytes: Long): File? {
        var conn: HttpURLConnection? = null
        var tmp: File? = null
        var partFile: File? = null
        return try {
            var current = HarnessCore.safeUrl(urlStr) ?: return null
            val origUri = runCatching { java.net.URI(current) }.getOrNull()
            var curHeaders = extraHeaders
            val sensitiveHdrs = setOf("authorization", "x-api-key", "x-dsh-auth-token", "cookie", "proxy-authorization")
            var redirects = 0
            while (redirects < 5) {
                val u = URL(current)
                conn = PhoneHttp.openConnection(current).apply {
                    connectTimeout = 12_000
                    readTimeout = 25_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", DEFAULT_MOBILE_UA)
                    setRequestProperty("Accept", "*/*")
                    for ((k, v) in curHeaders) setRequestProperty(k, v)
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                    conn.disconnect()
                    if (loc.isBlank()) return null
                    val nextUrl = URL(u, loc).toString()
                    val safeNext = HarnessCore.safeUrl(nextUrl) ?: return null
                    val nextUri = runCatching { java.net.URI(safeNext) }.getOrNull()
                    if (origUri == null || nextUri == null ||
                        !origUri.host.equals(nextUri.host, ignoreCase = true) ||
                        !origUri.scheme.equals(nextUri.scheme, ignoreCase = true)
                    ) {
                        curHeaders = curHeaders.filterKeys { it.lowercase() !in sensitiveHdrs }
                    }
                    current = safeNext
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    conn.disconnect()
                    return null
                }
                val contentType = conn.contentType?.lowercase().orEmpty()
                if (contentType.startsWith("text/html") || contentType.startsWith("application/json")) {
                    conn.disconnect()
                    return null
                }
                // C-25: reject oversized remote media before writing to disk
                val declaredLen = conn.contentLengthLong
                if (declaredLen > maxBytes) {
                    DraLog.w("VideoFrameEngine", "Rejected oversized remote media ($declaredLen > $maxBytes bytes)")
                    conn.disconnect()
                    return null
                }
                val stamp = "${System.currentTimeMillis()}_${System.nanoTime()}"
                val outPart = File(ctx.cacheDir, "dra_dl_$stamp.mp4.part")
                val outTmp = File(ctx.cacheDir, "dra_dl_$stamp.mp4")
                partFile = outPart
                tmp = outTmp
                var overflow = false
                conn.inputStream.use { input ->
                    FileOutputStream(outPart).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            if (total + n > maxBytes) {
                                overflow = true
                                break
                            }
                            output.write(buf, 0, n)
                            total += n
                        }
                    }
                }
                conn.disconnect()
                if (overflow) {
                    DraLog.w("VideoFrameEngine", "Aborted remote media download exceeding $maxBytes bytes cap")
                    runCatching { outPart.delete() }
                    return null
                }
                if (!outPart.renameTo(outTmp)) {
                    runCatching { outPart.copyTo(outTmp, overwrite = true) }
                    runCatching { outPart.delete() }
                }
                partFile = null
                return outTmp
            }
            null
        } catch (t: Throwable) {
            DraLog.w("VideoFrameEngine", "downloadMediaToTemp failed", t)
            runCatching { conn?.disconnect() }
            runCatching { partFile?.delete() }
            runCatching { tmp?.delete() }
            null
        }
    }

    private fun readMeta(retriever: MediaMetadataRetriever): VideoMetaInfo {
        val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
        val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
        val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO).equals("yes", true)
        val (w, h) = if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH
        return VideoMetaInfo(dur, w, h, rot, br, mime, hasAudio)
    }

    private fun buildStoryboardGrid(items: List<Pair<String, Bitmap>>, outFile: File): Boolean {
        if (items.isEmpty()) return false
        val cols = when {
            items.size <= 2 -> items.size
            items.size <= 6 -> 2
            items.size <= 9 -> 3
            else -> 4
        }
        val rows = ceil(items.size.toDouble() / cols.toDouble()).toInt().coerceAtLeast(1)
        val sample = items.first().second
        val aspect = (sample.height.toFloat() / sample.width.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 1.9f)
        val cellW = (1200 / cols).coerceIn(260, 440)
        val cellH = (cellW * aspect).roundToInt().coerceIn(160, 560)
        val pad = 8
        val totalW = cols * cellW + (cols + 1) * pad
        val totalH = rows * cellH + (rows + 1) * pad

        val canvasBmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(canvasBmp)
            canvas.drawColor(Color.parseColor("#121214"))

            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(190, 14, 14, 18)
                style = Paint.Style.FILL
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (cellW * 0.068f).coerceIn(18f, 26f)
                isFakeBoldText = true
            }
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            items.forEachIndexed { i, (tsLabel, bmp) ->
                val r = i / cols
                val c = i % cols
                val left = pad + c * (cellW + pad)
                val top = pad + r * (cellH + pad)
                val dst = Rect(left, top, left + cellW, top + cellH)
                canvas.drawBitmap(bmp, null, dst, bmpPaint)

                val label = "#${i + 1} $tsLabel"
                val tw = textPaint.measureText(label)
                val th = textPaint.textSize
                val badgeRect = RectF(left + 8f, top + 8f, left + 22f + tw, top + 18f + th)
                canvas.drawRoundRect(badgeRect, 8f, 8f, badgePaint)
                canvas.drawText(label, left + 15f, top + 12f + th * 0.85f, textPaint)
            }

            FileOutputStream(outFile).use { fos ->
                canvasBmp.compress(Bitmap.CompressFormat.JPEG, 84, fos)
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { if (!canvasBmp.isRecycled) canvasBmp.recycle() }
        }
    }

    private fun scaleDownBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        val nw = (w * ratio).roundToInt().coerceAtLeast(1)
        val nh = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }

    companion object {
        val VIDEO_EXTENSIONS = setOf("mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi", "flv", "ts")
        private const val DEFAULT_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        fun buildSampleTimestamps(durationSec: Double, count: Int): List<Double> {
            val safeDur = durationSec.coerceAtLeast(0.5)
            val n = count.coerceIn(1, 16)
            if (n == 1) return listOf((safeDur * 0.15).coerceIn(0.0, safeDur))
            val start = (safeDur * 0.04).coerceAtMost(1.5)
            val end = (safeDur * 0.94).coerceAtLeast(start + 0.1)
            val step = (end - start) / (n - 1).coerceAtLeast(1)
            return List(n) { i ->
                val v = start + step * i
                (v * 10.0).roundToInt() / 10.0
            }
        }
    }
}
