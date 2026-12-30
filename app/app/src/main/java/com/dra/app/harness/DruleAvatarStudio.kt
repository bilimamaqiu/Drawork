package com.dra.app.harness

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.dra.app.DraApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class MascotGenerationResult(
    val ok: Boolean,
    val mascotDir: String = "",
    val fallbackPhotoPath: String = "",
    val usedProvider: String = "",
    val message: String = ""
)

/**
 * AI Companion Avatar & Reference-Image Remix Studio (pure `HttpURLConnection`, zero extra deps):
 * - Text prompt -> generates a cohesive 2x2 3D character sheet (idle / thinking / guard / sleep)
 *   via user's configured OpenAI (`gpt-image-1`) or Gemini (`gemini-2.0-flash-exp-image-generation`).
 * - Reference photo upload -> remixes via OpenAI `/images/edits` or Gemini multimodal generation;
 *   if no image-gen API key is configured yet, honestly falls back to a crisp 3D-tilted ceramic medallion
 *   using the user's photo without failing silently or faking an AI redraw.
 */
object DruleAvatarStudio {
    fun resolveImageKeys(app: DraApp): Pair<String, String> {
        val openAiKey = app.backends.getSecret("openai_api_key").ifBlank {
            app.byok.listProviders().firstOrNull {
                it.hasKey && it.baseUrl.contains("api.openai.com", ignoreCase = true)
            }?.apiKey.orEmpty()
        }
        val geminiKey = app.backends.getSecret("gemini_api_key").ifBlank {
            app.byok.listProviders().firstOrNull {
                it.hasKey && it.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)
            }?.apiKey.orEmpty()
        }
        return openAiKey to geminiKey
    }

    fun generateOrRemix(
        ctx: Context,
        app: DraApp,
        userPrompt: String,
        referenceUri: Uri? = null,
        zh: Boolean = true
    ): MascotGenerationResult {
        val (openAiKey, geminiKey) = resolveImageKeys(app)
        val refBytes: ByteArray? = referenceUri?.let { readScaledJpeg(ctx, it) }
        val cleanPrompt = userPrompt.trim().ifBlank {
            if (refBytes != null) "Cute minimalist 3D matte ceramic desk companion inspired by the uploaded reference"
            else "Minimalist pearl-white matte ceramic 3D desk companion with expressive visor eyes"
        }
        val sheetPrompt = buildString {
            append("Create a clean 1:1 2x2 studio 3D character sheet (4 poses, zero text, zero labels, zero watermark) ")
            append("on a soft uniform light porcelain backdrop (#F3F4F6). Subject: $cleanPrompt. ")
            append("Keep exact same 3D material, proportions, and lighting in all 4 cells: ")
            append("top-left waving greeting, top-right thinking with tiny floating dots, ")
            append("bottom-left holding a sleek dark shield guard pose, bottom-right peacefully sleeping.")
        }

        // 1. Try OpenAI `gpt-image-1` (text-to-image OR reference-image remix)
        if (openAiKey.isNotBlank()) {
            val bytes = runCatching {
                if (refBytes != null) callOpenAiEdit(openAiKey, sheetPrompt, refBytes)
                else callOpenAiGenerate(openAiKey, sheetPrompt)
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val savedDir = sliceAndSaveSheet(ctx, bytes)
                if (savedDir != null) {
                    return MascotGenerationResult(
                        ok = true,
                        mascotDir = savedDir,
                        usedProvider = "OpenAI gpt-image-1",
                        message = if (zh) "已生成专属 3D 四态形象" else "Generated custom 3D 4-pose mascot"
                    )
                }
            }
        }

        // 2. Try Google Gemini multimodal image generation
        if (geminiKey.isNotBlank()) {
            val bytes = runCatching { callGeminiImageGen(geminiKey, sheetPrompt, refBytes) }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val savedDir = sliceAndSaveSheet(ctx, bytes)
                if (savedDir != null) {
                    return MascotGenerationResult(
                        ok = true,
                        mascotDir = savedDir,
                        usedProvider = "Gemini Image",
                        message = if (zh) "已生成专属 3D 四态形象" else "Generated custom 3D 4-pose mascot"
                    )
                }
            }
        }

        // 3. Honest fallback: apply uploaded photo cleanly as a live 3D-tilted medallion
        if (refBytes != null) {
            val dir = File(ctx.filesDir, "drule").apply { mkdirs() }
            val dst = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
            runCatching { dst.writeBytes(refBytes) }
            if (dst.isFile && dst.length() > 0L) {
                return MascotGenerationResult(
                    ok = true,
                    fallbackPhotoPath = dst.absolutePath,
                    usedProvider = "local_photo",
                    message = if (zh) "未检测到 OpenAI/Gemini 生图 Key，已将上传图设为 3D 动态头像；填 Key 后可二创四态形象" else "No OpenAI/Gemini image key found — applied uploaded photo with live 3D motion"
                )
            }
        }

        return MascotGenerationResult(
            ok = false,
            message = if (zh) "请先在「模型 / 后端」配置 OpenAI 或 Gemini API Key 以启用 AI 生成 3D 形象（也可直接上传照片使用）" else "Add an OpenAI or Gemini API Key first to generate a custom 3D mascot"
        )
    }

    private fun openPostConn(rawUrl: String, contentType: String, bearer: String = "", extraHeaders: Map<String, String> = emptyMap()): HttpURLConnection {
        val safe = HarnessCore.safeUrl(rawUrl) ?: throw SecurityException("Blocked unsafe image-gen URL")
        val conn = PhoneHttp.openConnection(safe).apply {
            instanceFollowRedirects = false
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", contentType)
            if (bearer.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearer")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return conn
    }

    private fun readBody(conn: HttpURLConnection): String? {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else return null
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun callOpenAiGenerate(apiKey: String, prompt: String): ByteArray? {
        val bodyJson = JSONObject()
            .put("model", "gpt-image-1")
            .put("prompt", prompt)
            .put("size", "1024x1024")
            .toString()
        val conn = openPostConn("https://api.openai.com/v1/images/generations", "application/json; charset=utf-8", apiKey)
        return try {
            conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            val text = readBody(conn) ?: return null
            val b64 = JSONObject(text).optJSONArray("data")?.optJSONObject(0)?.optString("b64_json").orEmpty()
            if (b64.isNotBlank()) Base64.decode(b64, Base64.DEFAULT) else null
        } finally {
            conn.disconnect()
        }
    }

    private fun callOpenAiEdit(apiKey: String, prompt: String, refJpeg: ByteArray): ByteArray? {
        val boundary = "----DraworkMascot${System.nanoTime()}"
        val conn = openPostConn("https://api.openai.com/v1/images/edits", "multipart/form-data; boundary=$boundary", apiKey)
        return try {
            DataOutputStream(conn.outputStream).use { out ->
                fun field(name: String, value: String) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n")
                }
                field("model", "gpt-image-1")
                field("prompt", prompt)
                field("size", "1024x1024")
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"image\"; filename=\"ref.jpg\"\r\n")
                out.writeBytes("Content-Type: image/jpeg\r\n\r\n")
                out.write(refJpeg)
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }
            val text = readBody(conn) ?: return null
            val b64 = JSONObject(text).optJSONArray("data")?.optJSONObject(0)?.optString("b64_json").orEmpty()
            if (b64.isNotBlank()) Base64.decode(b64, Base64.DEFAULT) else null
        } finally {
            conn.disconnect()
        }
    }

    private fun callGeminiImageGen(apiKey: String, prompt: String, refJpeg: ByteArray?): ByteArray? {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (refJpeg != null) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", Base64.encodeToString(refJpeg, Base64.NO_WRAP))
                )
            )
        }
        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("IMAGE").put("TEXT")))
            .toString()
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash-exp-image-generation:generateContent"
        val conn = openPostConn(url, "application/json; charset=utf-8", extraHeaders = mapOf("x-goog-api-key" to apiKey))
        return try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val text = readBody(conn) ?: return null
            val respParts = JSONObject(text).optJSONArray("candidates")
                ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return null
            for (i in 0 until respParts.length()) {
                val data = respParts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data").orEmpty()
                if (data.isNotBlank()) return Base64.decode(data, Base64.DEFAULT)
            }
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun computeInSampleSize(rawW: Int, rawH: Int, maxDim: Int): Int {
        var sample = 1
        while (rawW / sample > maxDim * 2 || rawH / sample > maxDim * 2) sample *= 2
        return sample.coerceAtLeast(1)
    }

    private fun readScaledJpeg(ctx: Context, uri: Uri): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val opts = BitmapFactory.Options().apply { inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, 768) }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
        val maxSide = 768
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        out.toByteArray()
    }.getOrNull()

    private fun sliceAndSaveSheet(ctx: Context, bytes: ByteArray): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val opts = BitmapFactory.Options().apply { inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, 1024) }
        val sheet = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@runCatching null
        val dir = File(ctx.filesDir, "drule/mascot_${System.currentTimeMillis()}").apply { mkdirs() }
        dir.parentFile?.listFiles()?.filter { it.isDirectory && it.name.startsWith("mascot_") && it != dir }
            ?.forEach { runCatching { it.deleteRecursively() } }

        val hw = sheet.width / 2
        val hh = sheet.height / 2
        val names = listOf(
            Triple(0, 0, "idle.webp"),
            Triple(1, 0, "thinking.webp"),
            Triple(0, 1, "sentinel.webp"),
            Triple(1, 1, "sleepy.webp")
        )
        names.forEach { (gx, gy, fname) ->
            val pad = 8
            val sx = (gx * hw + pad).coerceAtMost(sheet.width - 16)
            val sy = (gy * hh + pad).coerceAtMost(sheet.height - 16)
            val sw = (hw - pad * 2).coerceAtLeast(16).coerceAtMost(sheet.width - sx)
            val sh = (hh - pad * 2).coerceAtLeast(16).coerceAtMost(sheet.height - sy)
            val crop = Bitmap.createBitmap(sheet, sx, sy, sw, sh)
            val resized = Bitmap.createScaledBitmap(crop, 384, 384, true)
            FileOutputStream(File(dir, fname)).use { fos ->
                @Suppress("DEPRECATION")
                resized.compress(Bitmap.CompressFormat.WEBP, 90, fos)
            }
            if (resized !== crop) resized.recycle()
            crop.recycle()
        }
        sheet.recycle()
        dir.absolutePath
    }.getOrNull()
}
