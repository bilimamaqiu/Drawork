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

fun AppState.isImageAttachment(relPath: String): Boolean {
    val ext = relPath.substringAfterLast('.', "").lowercase()
    return ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic")
}

internal fun AppState.encodeWorkspaceImageDataUrl(relPath: String, targetWsId: String? = null): String? {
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

fun AppState.isVideoAttachment(pathOrUri: String): Boolean {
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

fun AppState.attachmentDisplayName(pathOrUri: String): String {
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
fun AppState.attachLocalVideoUri(uri: Uri) {
    val targetSid = activeAttachmentTargetId.ifBlank { currentSessionId }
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
                return@withContext Triple("", "", if (isZh()) "视频超过 500MB 上限（当前 ${sizeBytes / (1024 * 1024)}MB），请选择较小视频" else "Video exceeds 500MB limit (${sizeBytes / (1024 * 1024)}MB); choose a smaller clip")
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
                                throw IllegalStateException(if (isZh()) "视频超过 500MB 上限" else "Video exceeds 500MB limit")
                            }
                            out.write(buf, 0, n)
                        }
                    }
                } != null
            }.getOrElse { e ->
                runCatching { outFile.delete() }
                return@withContext Triple("", "", e.message ?: if (isZh()) "视频导入失败" else "Video import failed")
            }
            if (!ok) {
                runCatching { outFile.delete() }
                return@withContext Triple("", "", if (isZh()) "无法读取选中的视频文件" else "Cannot read selected video file")
            }
            Triple(name, name, "")
        }
        val (attachRef, label, err) = outcome
        if (err.isNotBlank()) {
            showToast(err)
            return@launch
        }
        if (attachRef.isNotBlank()) {
            addPendingAttachment(attachRef, targetSid)
        }
        showToast(if (isZh()) "已添加视频：$label" else "Added video: $label")
    }
}

internal fun isTransientAuthOrNoticeMessage(msg: ChatMessage): Boolean {
    if (msg.role != "assistant") return false
    if (msg.id.startsWith("auth_") || msg.id.startsWith("e_")) return true
    val c = msg.content
    return c.contains("尚未登录账号") ||
        c.contains("尚未登录，请点击") ||
        c.contains("is not signed in yet", ignoreCase = true) ||
        c.contains("后端仍未登录") ||
        (c.contains("未能获取") && c.contains("官方登录链接")) ||
        c.contains("请先在「设置 -> 模型与 API")
}

internal fun AppState.buildMultimodalHistory(rawMessages: List<ChatMessage>, targetWsId: String? = null): List<Map<String, Any?>> {
    // Strip transient UI-only auth/error notices (and the orphan user retry right before them)
    // so the LLM never gets poisoned into thinking the backend is still unsigned!
    val messages = ArrayList<ChatMessage>(rawMessages.size)
    for (idx in rawMessages.indices) {
        val m = rawMessages[idx]
        if (isTransientAuthOrNoticeMessage(m)) continue
        val next = rawMessages.getOrNull(idx + 1)
        if (m.role == "user" && idx < rawMessages.lastIndex && next != null && isTransientAuthOrNoticeMessage(next)) {
            continue
        }
        messages.add(m)
    }
    if (messages.isEmpty() && rawMessages.isNotEmpty()) messages.add(rawMessages.last())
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
                        val metaNote = if (isZh()) {
                            "[本地视频已自动抽取 ${res.frames.size} 帧分镜图：$disp · 时长 $dur · ${res.meta.width}x${res.meta.height} · 如需精抽指定秒数帧可调 video_extract_frames(path=\"$att\")]"
                        } else {
                            "[Auto-extracted ${res.frames.size} frames from $disp · duration $dur · ${res.meta.width}x${res.meta.height} · call video_extract_frames(path=\"$att\") for exact timestamps]"
                        }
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

fun AppState.attachmentSizeBytes(relPath: String): Long {
    if (relPath.startsWith("content://", ignoreCase = true)) {
        return videoUriSizes[relPath] ?: app.videoFrames.queryLocalVideoSizeBytes(relPath).also {
            if (it > 0L) videoUriSizes[relPath] = it
        }
    }
    return app.workspaces.nodeFor(relPath)?.size() ?: -1L
}

fun AppState.loadAttachmentThumbnailBytes(relPath: String): ByteArray? =
    app.workspaces.nodeFor(relPath)?.bytes()

fun AppState.attachWorkspaceFile(relPath: String) {
    val clean = relPath.trim().trimStart('/')
    if (clean.isNotBlank()) {
        addPendingAttachment(clean, currentSessionId)
    }
}

fun AppState.attachCapturedBitmap(bmp: android.graphics.Bitmap) {
    val targetSid = activeAttachmentTargetId.ifBlank { currentSessionId }
    scope.launch {
        val fileName = "capture_${System.currentTimeMillis()}.jpg"
        withContext(Dispatchers.IO) {
            val bos = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, bos)
            app.workspaces.nodeFor(fileName)?.putBytes(bos.toByteArray(), append = false)
        }
        addPendingAttachment(fileName, targetSid)
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        showToast(if (isZh()) "已拍摄并添加到发送栏" else "Captured & attached")
    }
}

internal fun AppState.resolveDisplayName(uri: Uri): String {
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

fun AppState.importFileToWorkspaceAndKb(uri: Uri, attachToComposer: Boolean = true) {
    val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
    val extGuess = resolveDisplayName(uri).substringAfterLast('.', "").lowercase()
    if (mime.startsWith("video/") || extGuess in setOf("mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi", "flv")) {
        attachLocalVideoUri(uri)
        return
    }
    val targetSid = activeAttachmentTargetId.ifBlank { currentSessionId }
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
                            if (copied > maxImportBytes) throw IllegalStateException(if (isZh()) "单文件导入上限 50MB（视频请走「视频」入口，支持 500MB）" else "File import limit is 50MB (use Video attachment for up to 500MB)")
                            out.write(buf, 0, n)
                        }
                    }
                } != null
            }.getOrElse { e ->
                runCatching { outFile.delete() }
                errMsg = e.message ?: if (isZh()) "导入失败" else "Import failed"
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
        if (attachToComposer && importedName.isNotBlank()) {
            addPendingAttachment(importedName, targetSid)
        }
        memories = app.memory.all()
        kbDocs = app.memory.allKbDocs()
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        showToast(if (isZh()) "已导入至 ${activeWorkspace.name}" else "Imported into ${activeWorkspace.name}")
    }
}

