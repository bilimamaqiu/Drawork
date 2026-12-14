package com.dra.app.harness

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec


object ByokVaultCrypto {
    private const val PREFIX = "v1:"
    private const val GCM_TAG_BITS = 128

    fun encrypt(key: SecretKey, plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ivB64 = Base64.getEncoder().encodeToString(cipher.iv)
        val ctB64 = Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        return "$PREFIX$ivB64:$ctB64"
    }

    fun decrypt(key: SecretKey, payload: String): String? = runCatching {
        if (!payload.startsWith(PREFIX)) return null
        val rest = payload.removePrefix(PREFIX)
        val parts = rest.split(':', limit = 2)
        if (parts.size != 2) return null
        val iv = Base64.getDecoder().decode(parts[0])
        val ct = Base64.getDecoder().decode(parts[1])
        if (iv.size != 12 || ct.size < 16) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()
}

// ── Model capabilities & parsing (parity with ModelProviders.jsx + ModelPicker.jsx) ─
object ModelCap {
    // Empty string = auto (let server/model decide reasoning effort); matches Desktop ModelPicker
    val EFFORT_LEVELS = listOf("", "off", "minimal", "low", "medium", "high", "xhigh", "max")
    val BYOK_EFFORT_KEYS = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max")
    val CTX_PRESETS = listOf(128 * 1024, 200 * 1024, 1024 * 1024)
    val MAX_OUT_PRESETS = listOf(4096, 8192, 32768)

    fun parseCapacity(raw: String): Int {
        val s = raw.trim().replace(",", "").replace("_", "").replace(" ", "")
        if (s.isEmpty()) return 0
        if (s == "-1" || s.equals("unlimited", true) || s == "不限制") return -1
        val m = Regex("^(\\d+(?:\\.\\d+)?)([kKmMgG]?)$").matchEntire(s) ?: return 0
        val n = m.groupValues[1].toDoubleOrNull() ?: return 0
        if (!n.isFinite() || n <= 0) return 0
        val mul = when (m.groupValues[2].lowercase()) {
            "k" -> 1024.0
            "m" -> 1048576.0
            "g" -> 1073741824.0
            else -> 1.0
        }
        return (n * mul).toInt()
    }

    fun capPretty(n: Int): String {
        if (n < 0) return "∞"
        if (n == 0) return ""
        if (n % 1048576 == 0) return "${n / 1048576}M"
        if (n % 1024 == 0) return "${n / 1024}K"
        if (n >= 100_000 && n % 1000 == 0) return "${n / 1000}K"
        return n.toString()
    }

    fun computeGenTps(completionTokens: Int, genMs: Long, elapsedMs: Long = 0L): Double {
        if (completionTokens <= 0) return 0.0
        val denomMs = when {
            genMs >= 120L -> genMs
            elapsedMs >= 120L -> elapsedMs
            else -> return 0.0
        }
        return (completionTokens * 1000.0 / denomMs).coerceAtMost(999.9)
    }

    fun formatTok(n: Int): String = when {
        n <= 0 -> "0"
        n >= 1_000_000 -> "%.1f".format(java.util.Locale.US, n / 1_000_000.0).removeSuffix(".0") + "M"
        n >= 1000 -> "%.1f".format(java.util.Locale.US, n / 1000.0).removeSuffix(".0") + "K"
        else -> n.toString()
    }

    fun ratePretty(mult: Double): String {
        if (mult <= 0.0) return ""
        return java.math.BigDecimal.valueOf(mult).stripTrailingZeros().toPlainString() + "x"
    }

    private val NON_VISION_MODEL_PATTERNS = listOf(
        "embedding", "rerank", "whisper", "tts", "bge-", "speech", "transcribe", "moderation"
    )

    private val MULTIMODAL_MODEL_PATTERNS = listOf(
        "gpt-6", "gpt-5", "gpt-4o", "chatgpt-4o", "gpt-4.1", "gpt-4.5", "gpt-4-turbo", "gpt-4-vision",
        "o1", "o3", "o4",
        "claude-fable-5", "claude-opus-5", "claude-sonnet-5", "claude-haiku-5",
        "claude-3", "claude-4", "claude-5", "claude-sonnet-4", "claude-opus-4", "claude-haiku-4",
        "claude-fable",
        "gemini-4", "gemini",
        "deepseek-flash",
        "qwen3.8", "qwen4", "qwen-vl", "qwen2-vl", "qwen2.5-vl", "qwen3-vl", "qvq", "qwen-omni",
        "glm-5.3-flash", "glm-5v", "glm-4v", "glm-4.1v", "glm-4.5v", "glm-4.6v", "glm-4-vision", "glm-5",
        "doubao-seed-2", "doubao-1.5-vision", "doubao-vision", "doubao-seed", "seed-1.6", "seed-1-6", "seed-2",
        "kimi-k3", "kimi-k2.5", "kimi-latest", "moonshot-v1-8k-vision", "moonshot-v1-32k-vision", "moonshot-v1-128k-vision",
        "hunyuan-hy4", "minimax-m4", "minimax-m3",
        "grok-4.7", "grok-2-vision", "grok-3", "grok-4",
        "llama-4", "llama-3.2-11b-vision", "llama-3.2-90b-vision",
        "pixtral", "internvl", "minicpm-v", "step-1v", "yi-vision", "deepseek-vl",
        "vision", "multimodal", "-vl", "_vl", "vl-"
    )

    fun inferVisionSupport(
        modelId: String,
        explicitVision: Boolean? = null,
        capsOrInputs: Collection<String> = emptyList()
    ): Boolean {
        if (explicitVision == true) return true
        if (capsOrInputs.any { c ->
                val lc = c.trim().lowercase()
                lc == "vision" || lc == "image" || lc == "multimodal" || lc.contains("vision") || lc.contains("image")
            }
        ) return true
        val norm = modelId.trim().lowercase()
        if (norm.isBlank()) return false
        if (NON_VISION_MODEL_PATTERNS.any { it in norm }) return false
        if (norm == "o1-mini") return false
        return MULTIMODAL_MODEL_PATTERNS.any { pat ->
            if (pat == "o1" || pat == "o3" || pat == "o4") {
                Regex("""(^|[^a-z0-9])$pat([^a-z0-9]|$)""").containsMatchIn(norm)
            } else {
                pat in norm
            }
        }
    }

    fun extractPlainTextContent(content: Any?): String {
        if (content == null) return ""
        if (content is String) return content
        if (content is List<*>) {
            return content.mapNotNull { item ->
                val m = item as? Map<*, *> ?: return@mapNotNull null
                if (m["type"]?.toString() == "text") m["text"]?.toString() else null
            }.joinToString("\n")
        }
        return content.toString()
    }

    fun hasImageContent(messages: List<Map<String, Any?>>): Boolean = messages.any { m ->
        val parts = m["content"] as? List<*> ?: return@any false
        parts.any { p ->
            val t = (p as? Map<*, *>)?.get("type")?.toString()
            t == "image_url" || t == "image" || t == "input_image"
        }
    }

    private fun extractImageUrl(part: Map<*, *>): String {
        val direct = part["url"]?.toString().orEmpty()
        if (direct.isNotBlank()) return direct
        val nested = (part["image_url"] as? Map<*, *>)?.get("url")?.toString().orEmpty()
        if (nested.isNotBlank()) return nested
        return part["image_url"]?.toString().orEmpty()
    }

    private fun parseBase64DataUrl(url: String): Pair<String, String>? {
        if (!url.startsWith("data:")) return null
        val commaIdx = url.indexOf(',')
        if (commaIdx <= 5) return null
        val meta = url.substring(5, commaIdx)
        if (!meta.endsWith(";base64")) return null
        val mediaType = meta.removeSuffix(";base64").ifBlank { "image/jpeg" }
        val data = url.substring(commaIdx + 1)
        if (data.isBlank()) return null
        return mediaType to data
    }

    fun toAnthropicContent(content: Any?): Any {
        if (content !is List<*>) return extractPlainTextContent(content)
        val out = content.mapNotNull { raw ->
            val part = raw as? Map<*, *> ?: return@mapNotNull null
            when (part["type"]?.toString()) {
                "text" -> mapOf("type" to "text", "text" to part["text"]?.toString().orEmpty())
                "image_url", "input_image" -> {
                    val url = extractImageUrl(part)
                    val parsed = parseBase64DataUrl(url)
                    when {
                        parsed != null -> mapOf(
                            "type" to "image",
                            "source" to mapOf(
                                "type" to "base64",
                                "media_type" to parsed.first,
                                "data" to parsed.second
                            )
                        )
                        url.startsWith("http://") || url.startsWith("https://") -> mapOf(
                            "type" to "image",
                            "source" to mapOf("type" to "url", "url" to url)
                        )
                        else -> null
                    }
                }
                "image" -> part
                else -> null
            }
        }
        return if (out.isNotEmpty()) out else extractPlainTextContent(content)
    }

    fun toResponsesContent(content: Any?, role: String): Any {
        if (content !is List<*>) return extractPlainTextContent(content)
        val textType = if (role == "assistant") "output_text" else "input_text"
        val out = content.mapNotNull { raw ->
            val part = raw as? Map<*, *> ?: return@mapNotNull null
            when (part["type"]?.toString()) {
                "text" -> mapOf("type" to textType, "text" to part["text"]?.toString().orEmpty())
                "image_url", "input_image" -> {
                    val url = extractImageUrl(part)
                    if (url.isNotBlank()) mapOf("type" to "input_image", "image_url" to url) else null
                }
                else -> null
            }
        }
        return if (out.isNotEmpty()) out else extractPlainTextContent(content)
    }
}

data class CloudModel(
    val id: String,
    val displayName: String,
    val vision: Boolean = false,
    val contextWindow: Int = 128_000,
    val maxTokens: Int = 16_384,
    val reasoningLevels: List<String> = emptyList(),
    val providerId: String = "cloud",
    val isFreeTier: Boolean = false,
    val multiplier: Double = 1.0,
    val vendor: String = "",
    val promo: String = ""
)

data class ServerModelCap(
    val contextWindow: Int? = null, // -1 = unlimited, >0 = custom, null = server default
    val maxTokens: Int? = null
)

data class ByokModelConfig(
    val id: String,
    val name: String = "",
    val contextWindow: Int = 0, // 0 = follow provider default, -1 = unlimited
    val maxTokens: Int = 0,     // 0 = server default, -1 = unlimited
    val inputTypes: List<String> = listOf("text"), // "text", "image"
    val reasoningOn: Boolean = false,
    val reasoningEfforts: Map<String, String> = emptyMap() // level -> API param value
)

data class ProbedModel(
    val id: String,
    val name: String = id,
    val contextWindow: Int = 0,
    val maxTokens: Int = 0
)

data class ByokProvider(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val apiProtocol: String = "openai-completions", // openai-completions | openai-responses | anthropic-messages
    val hint: String = "",
    val apiKey: String = "", // kept only in encrypted storage
    val models: List<String> = emptyList(),
    val defaultContextWindow: Int = 128_000,
    val defaultMaxTokens: Int = 8192,
    val modelConfigs: Map<String, ByokModelConfig> = emptyMap()
) {
    val hasKey: Boolean get() = apiKey.isNotBlank()
    val isLocalNoKey: Boolean get() = id == "ollama" || id == "lmstudio" || baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost")
    val maskedKey: String
        get() = when {
            apiKey.isBlank() -> ""
            apiKey.length <= 8 -> "****"
            else -> apiKey.take(4) + "****" + apiKey.takeLast(2)
        }

    fun configFor(modelId: String): ByokModelConfig {
        val existing = modelConfigs[modelId]
        if (existing != null) return existing
        val defaultInputs = if (ModelCap.inferVisionSupport(modelId)) listOf("text", "image") else listOf("text")
        return ByokModelConfig(id = modelId, inputTypes = defaultInputs)
    }

    fun effectiveLimits(modelId: String): Pair<Int, Int> {
        val c = configFor(modelId)
        val ctx = when {
            c.contextWindow < 0 -> -1
            c.contextWindow > 0 -> c.contextWindow
            else -> defaultContextWindow
        }
        val maxTok = when {
            c.maxTokens < 0 -> -1
            c.maxTokens > 0 -> c.maxTokens
            else -> defaultMaxTokens
        }
        return ctx to maxTok
    }

    fun supportsVision(modelId: String): Boolean =
        ModelCap.inferVisionSupport(modelId, capsOrInputs = configFor(modelId).inputTypes)
}


data class ToolCallPart(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class LlmUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0,
    val totalTokens: Int = 0,
    val ttftMs: Long = 0,
    val elapsedMs: Long = 0,
    val genMs: Long = 0,
    val contextPromptTokens: Int = promptTokens,
    val usageReported: Boolean = false,
    val subagentTokens: Int = 0
)

data class LlmTurnResponse(
    val content: String,
    val reasoning: String,
    val toolCalls: List<ToolCallPart>,
    val error: String = "",
    val usage: LlmUsage = LlmUsage()
)
