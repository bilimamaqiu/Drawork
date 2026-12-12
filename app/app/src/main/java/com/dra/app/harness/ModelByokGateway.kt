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

class ByokStore(ctx: Context) {
    private val vaultPrefs: SharedPreferences = ctx.getSharedPreferences("dra_byok_v2", Context.MODE_PRIVATE)
    private val fallbackPrefs: SharedPreferences = ctx.getSharedPreferences("dra_byok_fallback", Context.MODE_PRIVATE)
    private val keystoreKey: SecretKey? = runCatching { getOrCreateAesKey() }.getOrNull()
    val usingHardwareKeystore: Boolean get() = keystoreKey != null

    init {
        migrateLegacyFallbackIfNeeded()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "dra_byok_aes256_v1"
        val existing = (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun migrateLegacyFallbackIfNeeded() {
        val key = keystoreKey ?: return
        val hasNew = vaultPrefs.contains("providers_v1_enc")
        if (!hasNew && fallbackPrefs.contains("providers_v1")) {
            val rawProv = fallbackPrefs.getString("providers_v1", "[]").orEmpty()
            val ed = vaultPrefs.edit()
                .putString("providers_v1_enc", ByokVaultCrypto.encrypt(key, rawProv))
                .putString("active_provider", fallbackPrefs.getString("active_provider", "") ?: "")
                .putString("active_model", fallbackPrefs.getString("active_model", "") ?: "")
                .putString("effort", fallbackPrefs.getString("effort", "") ?: "")
                .putInt("max_tokens", fallbackPrefs.getInt("max_tokens", 0))
                .putInt("max_context", fallbackPrefs.getInt("max_context", 0))
            fallbackPrefs.all.forEach { (k, v) ->
                if (k.startsWith("key_") && v is String && v.isNotBlank()) {
                    ed.putString("key_enc_${k.removePrefix("key_")}", ByokVaultCrypto.encrypt(key, v))
                }
            }
            ed.apply()
            fallbackPrefs.edit().clear().apply()
        }
    }

    private val prefs: SharedPreferences
        get() = if (keystoreKey != null) vaultPrefs else fallbackPrefs

    private fun readProvidersJson(): String {
        val key = keystoreKey
        if (key == null) return fallbackPrefs.getString("providers_v1", "[]") ?: "[]"
        val enc = vaultPrefs.getString("providers_v1_enc", "").orEmpty()
        if (enc.isBlank()) return "[]"
        return ByokVaultCrypto.decrypt(key, enc) ?: "[]"
    }

    private fun writeProvidersJson(rawJson: String) {
        val key = keystoreKey
        if (key != null) {
            vaultPrefs.edit().putString("providers_v1_enc", ByokVaultCrypto.encrypt(key, rawJson)).apply()
        } else {
            fallbackPrefs.edit().putString("providers_v1", rawJson).apply()
        }
    }

    val presetProviders = listOf(
        ByokProvider(
            id = "deepseek",
            displayName = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            apiProtocol = "openai-completions",
            hint = "deepseek-flash (1M 视觉+思考) / deepseek-v4-pro",
            models = listOf("deepseek-flash", "deepseek-v4-pro"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 16_384,
            modelConfigs = mapOf(
                "deepseek-flash" to ByokModelConfig(
                    id = "deepseek-flash",
                    name = "DeepSeek V4.1 Flash",
                    contextWindow = 1_048_576,
                    maxTokens = 16_384,
                    inputTypes = listOf("text", "image"),
                    reasoningOn = true,
                    reasoningEfforts = mapOf("off" to "", "low" to "low", "medium" to "medium", "high" to "high")
                ),
                "deepseek-v4-pro" to ByokModelConfig(
                    id = "deepseek-v4-pro",
                    name = "DeepSeek V4 Pro",
                    contextWindow = 1_048_576,
                    maxTokens = 32_768,
                    inputTypes = listOf("text"),
                    reasoningOn = true
                )
            )
        ),
        ByokProvider(
            id = "openai",
            displayName = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            apiProtocol = "openai-responses",
            hint = "gpt-6.3-astra / gpt-6.2-sol / gpt-6.1-terra / gpt-6-luna",
            models = listOf("gpt-6.2-sol", "gpt-6.3-astra", "gpt-6.1-terra", "gpt-6-luna"),
            defaultContextWindow = 400_000,
            defaultMaxTokens = 32_768
        ),
        ByokProvider(
            id = "anthropic",
            displayName = "Anthropic Claude",
            baseUrl = "https://api.anthropic.com/v1",
            apiProtocol = "anthropic-messages",
            hint = "claude-opus-5-5 / sonnet-5-5 / haiku-5-5 / fable-5-2",
            models = listOf("claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5", "claude-fable-5-2"),
            defaultContextWindow = 200_000,
            defaultMaxTokens = 32_768
        ),
        ByokProvider(
            id = "gemini",
            displayName = "Google Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            apiProtocol = "openai-completions",
            hint = "gemini-4-neon / gemini-4-carbon / gemini-4-hydrogen / gemini-3.8-flash",
            models = listOf("gemini-4-neon", "gemini-4-carbon", "gemini-4-hydrogen", "gemini-3.8-flash"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 32_768
        ),
        ByokProvider(
            id = "moonshot",
            displayName = "Moonshot Kimi 月之暗面",
            baseUrl = "https://api.moonshot.cn/v1",
            apiProtocol = "openai-completions",
            hint = "kimi-k3.1-pro / kimi-k3.1-pro-highspeed / kimi-k3",
            models = listOf("kimi-k3.1-pro", "kimi-k3.1-pro-highspeed", "kimi-k3"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 16_384
        ),
        ByokProvider(
            id = "zhipu",
            displayName = "智谱 GLM",
            baseUrl = "https://open.bigmodel.cn/api/paas/v4",
            apiProtocol = "openai-completions",
            hint = "glm-5.3 / glm-5.3-flash / glm-5.3-flashx / glm-5v-turbo",
            models = listOf("glm-5.3", "glm-5.3-flash", "glm-5.3-flashx", "glm-5v-turbo"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 16_384
        ),
        ByokProvider(
            id = "qwen",
            displayName = "阿里云百炼 Qwen",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            apiProtocol = "openai-completions",
            hint = "qwen3.8-max / qwen3.8-flash / qwen3-vl-plus / qwen4-35b-a3b",
            models = listOf("qwen3.8-max", "qwen3.8-flash", "qwen3-vl-plus", "qwen4-35b-a3b"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 16_384
        ),
        ByokProvider(
            id = "minimax",
            displayName = "MiniMax",
            baseUrl = "https://api.minimax.chat/v1",
            apiProtocol = "openai-completions",
            hint = "MiniMax-M4 / MiniMax-M3.1-Flash / MiniMax-M3",
            models = listOf("MiniMax-M4", "MiniMax-M3.1-Flash", "MiniMax-M3"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 16_384
        ),
        ByokProvider(
            id = "grok",
            displayName = "xAI Grok",
            baseUrl = "https://api.x.ai/v1",
            apiProtocol = "openai-completions",
            hint = "grok-4.7 / grok-4.20-0309-reasoning / grok-4.6",
            models = listOf("grok-4.7", "grok-4.20-0309-reasoning", "grok-4.6"),
            defaultContextWindow = 512_000,
            defaultMaxTokens = 32_768
        ),
        ByokProvider(
            id = "doubao",
            displayName = "火山方舟 豆包",
            baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            apiProtocol = "openai-completions",
            hint = "doubao-seed-2-1-pro-260915 / turbo / lite 或 Endpoint ID",
            models = listOf("doubao-seed-2-1-pro-260915", "doubao-seed-2.1-turbo", "doubao-seed-2.1-lite"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 16_384
        ),
        ByokProvider(
            id = "siliconflow",
            displayName = "硅基流动 SiliconFlow",
            baseUrl = "https://api.siliconflow.cn/v1",
            apiProtocol = "openai-completions",
            hint = "DeepSeek / Qwen / GLM 聚合端点",
            models = listOf("deepseek-ai/DeepSeek-V4.1-Flash", "Qwen/Qwen3.8-Max"),
            defaultContextWindow = 128_000,
            defaultMaxTokens = 8192
        ),
        ByokProvider(
            id = "openrouter",
            displayName = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            apiProtocol = "openai-completions",
            hint = "Multi-provider router (openrouter/auto)",
            models = listOf("openrouter/auto", "anthropic/claude-sonnet-5.5", "openai/gpt-6.2-sol"),
            defaultContextWindow = 200_000,
            defaultMaxTokens = 16_384
        ),
        ByokProvider(
            id = "ollama",
            displayName = "Ollama (本机/局域网)",
            baseUrl = "http://127.0.0.1:11434/v1",
            apiProtocol = "openai-completions",
            hint = "本地模型，免 Key（点击探测器自动拉取已安装模型）"
        ),
        ByokProvider(
            id = "lmstudio",
            displayName = "LM Studio",
            baseUrl = "http://127.0.0.1:1234/v1",
            apiProtocol = "openai-completions",
            hint = "本地模型，免 Key"
        )
    )

    fun listProviders(): List<ByokProvider> {
        val raw = JsonCodec.parseList(readProvidersJson())
        val saved = raw.mapNotNull { r ->
            val m = r as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) return@mapNotNull null
            val models = (m["models"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            val cfgs = LinkedHashMap<String, ByokModelConfig>()
            val rawCfgs = m["modelConfigs"] as? Map<*, *>
            rawCfgs?.forEach { (k, v) ->
                val kid = k?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                val cm = v as? Map<*, *> ?: return@forEach
                val inputs = (cm["inputTypes"] as? List<*>)?.mapNotNull { it?.toString() }
                    ?.ifEmpty { listOf("text") } ?: listOf("text")
                val effMap = LinkedHashMap<String, String>()
                (cm["reasoningEfforts"] as? Map<*, *>)?.forEach { (ek, ev) ->
                    val eks = ek?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                    effMap[eks] = ev?.toString() ?: ""
                }
                cfgs[kid] = ByokModelConfig(
                    id = kid,
                    name = HarnessCore.mapStr(cm, "name"),
                    contextWindow = HarnessCore.mapInt(cm, "contextWindow", 0),
                    maxTokens = HarnessCore.mapInt(cm, "maxTokens", 0),
                    inputTypes = inputs,
                    reasoningOn = HarnessCore.mapBool(cm, "reasoningOn", false),
                    reasoningEfforts = effMap
                )
            }
            ByokProvider(
                id = id,
                displayName = HarnessCore.mapStr(m, "displayName", id),
                baseUrl = HarnessCore.mapStr(m, "baseUrl"),
                apiProtocol = HarnessCore.mapStr(m, "apiProtocol", "openai-completions"),
                hint = HarnessCore.mapStr(m, "hint"),
                apiKey = readProviderKey(id),
                models = models,
                defaultContextWindow = HarnessCore.mapInt(m, "defaultContextWindow", 128_000),
                defaultMaxTokens = HarnessCore.mapInt(m, "defaultMaxTokens", 8192),
                modelConfigs = cfgs
            )
        }
        return saved
    }

    private fun serializeProvider(it: ByokProvider): Map<String, Any?> {
        val cfgsOut = LinkedHashMap<String, Any?>()
        it.modelConfigs.forEach { (mid, c) ->
            cfgsOut[mid] = linkedMapOf(
                "id" to c.id,
                "name" to c.name,
                "contextWindow" to c.contextWindow,
                "maxTokens" to c.maxTokens,
                "inputTypes" to c.inputTypes,
                "reasoningOn" to c.reasoningOn,
                "reasoningEfforts" to c.reasoningEfforts
            )
        }
        return linkedMapOf(
            "id" to it.id,
            "displayName" to it.displayName,
            "baseUrl" to normBase(it.baseUrl),
            "apiProtocol" to it.apiProtocol,
            "hint" to it.hint,
            "models" to it.models,
            "defaultContextWindow" to it.defaultContextWindow,
            "defaultMaxTokens" to it.defaultMaxTokens,
            "modelConfigs" to cfgsOut
        )
    }

    private fun readProviderKey(id: String): String {
        val key = keystoreKey
        if (key == null) return fallbackPrefs.getString("key_$id", "") ?: ""
        val enc = vaultPrefs.getString("key_enc_$id", "").orEmpty()
        return if (enc.isNotBlank()) ByokVaultCrypto.decrypt(key, enc).orEmpty() else ""
    }

    private fun writeProviderKey(id: String, apiKey: String) {
        val key = keystoreKey
        if (key != null) {
            vaultPrefs.edit().putString("key_enc_$id", ByokVaultCrypto.encrypt(key, apiKey)).apply()
        } else {
            fallbackPrefs.edit().putString("key_$id", apiKey).apply()
        }
    }

    fun upsertProvider(p: ByokProvider, keepExistingKeyIfBlank: Boolean = true) {
        val current = listProviders().filter { it.id != p.id }.toMutableList()
        val finalKey = if (p.apiKey.isBlank() && keepExistingKeyIfBlank) readProviderKey(p.id) else p.apiKey.trim()
        current.add(p.copy(apiKey = finalKey))
        val serialized = current.map { serializeProvider(it) }
        writeProvidersJson(JsonCodec.write(serialized))
        writeProviderKey(p.id, finalKey)
    }

    fun deleteProvider(id: String) {
        val remain = listProviders().filter { it.id != id }.map { serializeProvider(it) }
        writeProvidersJson(JsonCodec.write(remain))
        vaultPrefs.edit().remove("key_enc_$id").apply()
        fallbackPrefs.edit().remove("key_$id").apply()
    }

    fun serverCaps(): Map<String, ServerModelCap> {
        val doc = JsonCodec.parseMap(prefs.getString("server_caps_v1", "{}"))
        val out = LinkedHashMap<String, ServerModelCap>()
        doc.forEach { (k, v) ->
            val mid = k.takeIf { it.isNotBlank() } ?: return@forEach
            val m = v as? Map<*, *> ?: return@forEach
            val cw = (m["contextWindow"] as? Number)?.toInt()
            val mt = (m["maxTokens"] as? Number)?.toInt()
            if (cw != null || mt != null) out[mid] = ServerModelCap(cw, mt)
        }
        return out
    }

    fun setServerCap(modelId: String, cap: ServerModelCap?) {
        val cur = serverCaps().toMutableMap()
        if (cap == null || (cap.contextWindow == null && cap.maxTokens == null)) cur.remove(modelId)
        else cur[modelId] = cap
        val serialized = LinkedHashMap<String, Any?>()
        cur.forEach { (mid, c) ->
            serialized[mid] = linkedMapOf("contextWindow" to c.contextWindow, "maxTokens" to c.maxTokens)
        }
        prefs.edit().putString("server_caps_v1", JsonCodec.write(serialized)).apply()
    }

    fun effectiveCloudCaps(m: CloudModel): Pair<Int, Int> {
        val ov = serverCaps()[m.id]
        val ctx = ov?.contextWindow ?: m.contextWindow
        val maxTok = ov?.maxTokens ?: m.maxTokens
        return ctx to maxTok
    }

    fun activeSelection(): Pair<String, String> { // (providerId, modelId)
        val pid = prefs.getString("active_provider", "") ?: ""
        val mid = prefs.getString("active_model", "") ?: ""
        return normalizeOpenSelection(pid, mid)
    }

    fun setActiveSelection(providerId: String, modelId: String) {
        prefs.edit().putString("active_provider", providerId).putString("active_model", modelId).apply()
    }

    fun effortLevel(): String = prefs.getString("effort", "") ?: ""
    fun setEffortLevel(level: String) { prefs.edit().putString("effort", level).apply() }

    fun maxTokensOverride(): Int = prefs.getInt("max_tokens", 0)
    fun setMaxTokensOverride(v: Int) { prefs.edit().putInt("max_tokens", v.coerceAtLeast(0)).apply() }

    fun maxContextOverride(): Int = prefs.getInt("max_context", 0)
    fun setMaxContextOverride(v: Int) { prefs.edit().putInt("max_context", v.coerceAtLeast(0)).apply() }

    fun probeModels(baseUrl: String, apiKey: String): Result<List<String>> =
        probeModelsRich(baseUrl, apiKey).map { list -> list.map { it.id } }

    fun probeModelsRich(baseUrl: String, apiKey: String, protocol: String = "openai-completions"): Result<List<ProbedModel>> {
        val base = normBase(baseUrl)
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Base URL must start with http:// or https://"))
        }
        val hdrs = LinkedHashMap<String, String>()
        if (apiKey.isNotBlank()) {
            if (protocol == "anthropic-messages") {
                hdrs["x-api-key"] = apiKey.trim()
                hdrs["anthropic-version"] = "2023-06-01"
            } else {
                hdrs["Authorization"] = "Bearer ${apiKey.trim()}"
            }
        }
        val resp = PhoneHttp.call("$base/models", extraHeaders = hdrs, maxBytes = 2_000_000L)
        if (!resp.ok) {
            return Result.failure(IllegalStateException(resp.err.ifBlank { "HTTP ${resp.code}: ${resp.text.take(200)}" }))
        }
        val doc = JsonCodec.parseMap(resp.text)
        val arr = (doc["data"] as? List<*>) ?: (doc["models"] as? List<*>) ?: emptyList<Any>()
        val list = arr.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id").ifBlank { HarnessCore.mapStr(m, "name") }.trim()
            if (id.isBlank()) return@mapNotNull null
            val disp = HarnessCore.mapStr(m, "display_name").ifBlank { HarnessCore.mapStr(m, "name", id) }
            val cw = HarnessCore.mapInt(m, "context_length", HarnessCore.mapInt(m, "context_window", 0))
            val mt = HarnessCore.mapInt(m, "max_tokens", HarnessCore.mapInt(m, "max_output_tokens", 0))
            ProbedModel(id = id, name = disp, contextWindow = cw, maxTokens = mt)
        }.distinctBy { it.id }.sortedBy { it.id }
        return if (list.isEmpty()) Result.failure(IllegalStateException("Endpoint returned 0 models.")) else Result.success(list)
    }

    companion object {
        @JvmStatic
        fun normalizeOpenSelection(providerId: String, modelId: String): Pair<String, String> =
            if (providerId == "cloud" || providerId.startsWith("desk_byok:")) "" to "" else providerId to modelId

        fun normBase(b: String): String = b.trim().trimEnd('/').replace(Regex("/(chat/completions|responses|messages|models)$", RegexOption.IGNORE_CASE), "")

        fun normalizeProtocol(raw: String): String = when (raw.trim().lowercase()) {
            "anthropic", "anthropic-messages", "claude" -> "anthropic-messages"
            "openai-responses", "responses" -> "openai-responses"
            else -> "openai-completions"
        }

        fun sanitizeProviderId(raw: String, fallback: String = "custom"): String {
            val clean = raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
            val base = when {
                clean.isEmpty() -> fallback
                clean.first() !in 'a'..'z' -> "p_$clean"
                else -> clean
            }
            return base.take(32)
        }

        /**
         * Parses a provider entry from either Drawork Desktop (`ModelProviders.jsx` / `byok_bundle`),
         * mobile `ByokStore` export JSON, or common third-party provider JSON.
         */
        fun parseProviderMap(
            pm: Map<*, *>,
            fallbackId: String = "custom",
            suffixLabel: String = ""
        ): ByokProvider? {
            val base = HarnessCore.mapStr(pm, "baseUrl")
                .ifBlank { HarnessCore.mapStr(pm, "baseURL") }
                .ifBlank { HarnessCore.mapStr(pm, "base_url") }
                .ifBlank { HarnessCore.mapStr(pm, "url") }
                .trim()
            if (base.isBlank() || (!base.startsWith("http://", true) && !base.startsWith("https://", true))) {
                return null
            }
            val rawId = HarnessCore.mapStr(pm, "id").ifBlank { HarnessCore.mapStr(pm, "providerId") }
            val id = sanitizeProviderId(rawId, fallbackId)
            val rawName = HarnessCore.mapStr(pm, "displayName")
                .ifBlank { HarnessCore.mapStr(pm, "name") }
                .ifBlank { id }
            val displayName = if (suffixLabel.isNotBlank() && !rawName.contains(suffixLabel)) "$rawName $suffixLabel" else rawName
            val proto = normalizeProtocol(
                HarnessCore.mapStr(pm, "apiProtocol")
                    .ifBlank { HarnessCore.mapStr(pm, "api") }
                    .ifBlank { HarnessCore.mapStr(pm, "protocol", "openai-completions") }
            )
            val key = HarnessCore.mapStr(pm, "apiKey")
                .ifBlank { HarnessCore.mapStr(pm, "api_key") }
                .ifBlank { HarnessCore.mapStr(pm, "key") }
                .trim()
            val hint = HarnessCore.mapStr(pm, "hint")
            val defCtx = parseCapacityField(pm["defaultContextWindow"] ?: pm["default_context_window"], 128_000)
            val defMax = parseCapacityField(pm["defaultMaxTokens"] ?: pm["default_max_tokens"], 8192)

            val modelIds = LinkedHashSet<String>()
            val cfgs = LinkedHashMap<String, ByokModelConfig>()

            // 1) Parse explicit `modelConfigs` map if present (Mobile export format)
            (pm["modelConfigs"] as? Map<*, *>)?.forEach { (k, v) ->
                val mid = k?.toString()?.trim().orEmpty()
                val cm = v as? Map<*, *> ?: return@forEach
                if (mid.isBlank()) return@forEach
                modelIds.add(mid)
                cfgs[mid] = parseModelConfigMap(mid, cm)
            }

            // 2) Parse `models` list (supports both plain strings and Desktop model config objects)
            (pm["models"] as? List<*>)?.forEach { entry ->
                when (entry) {
                    is String -> {
                        val mid = entry.trim()
                        if (mid.isNotBlank()) modelIds.add(mid)
                    }
                    is Map<*, *> -> {
                        val mid = HarnessCore.mapStr(entry, "id")
                            .ifBlank { HarnessCore.mapStr(entry, "model_id") }
                            .ifBlank { HarnessCore.mapStr(entry, "name") }
                            .trim()
                        if (mid.isNotBlank()) {
                            modelIds.add(mid)
                            cfgs[mid] = parseModelConfigMap(mid, entry)
                        }
                    }
                }
            }

            return ByokProvider(
                id = id,
                displayName = displayName,
                baseUrl = normBase(base),
                apiProtocol = proto,
                hint = hint,
                apiKey = key,
                models = modelIds.toList(),
                defaultContextWindow = if (defCtx > 0 || defCtx == -1) defCtx else 128_000,
                defaultMaxTokens = if (defMax > 0 || defMax == -1) defMax else 8192,
                modelConfigs = cfgs
            )
        }

        private fun parseCapacityField(raw: Any?, fallback: Int): Int = when (raw) {
            is Number -> raw.toInt()
            is String -> {
                val p = ModelCap.parseCapacity(raw)
                if (p != 0) p else fallback
            }
            else -> fallback
        }

        private fun parseModelConfigMap(mid: String, cm: Map<*, *>): ByokModelConfig {
            val name = HarnessCore.mapStr(cm, "name").ifBlank { HarnessCore.mapStr(cm, "displayName") }
            val cw = parseCapacityField(cm["contextWindow"] ?: cm["context_window"] ?: cm["context_length"], 0)
            val mt = parseCapacityField(cm["maxTokens"] ?: cm["max_tokens"] ?: cm["max_output_tokens"], 0)
            val rawInputs = (cm["inputTypes"] as? List<*>) ?: (cm["input"] as? List<*>)
            val inputs = rawInputs?.mapNotNull { it?.toString()?.trim()?.lowercase()?.takeIf { s -> s.isNotEmpty() } }
                ?.distinct()
                ?.ifEmpty { null }
                ?: if (ModelCap.inferVisionSupport(mid)) listOf("text", "image") else listOf("text")
            val effMap = LinkedHashMap<String, String>()
            val rawEff = cm["reasoningEfforts"] ?: cm["reasoning_efforts"]
            when (rawEff) {
                is Map<*, *> -> rawEff.forEach { (ek, ev) ->
                    val eks = ek?.toString()?.trim().orEmpty()
                    if (eks.isNotBlank()) effMap[eks] = ev?.toString()?.trim().orEmpty()
                }
                is List<*> -> rawEff.forEach { item ->
                    val eks = item?.toString()?.trim().orEmpty()
                    if (eks.isNotBlank()) effMap[eks] = if (eks == "off") "" else eks
                }
            }
            val reasoningOn = HarnessCore.mapBool(cm, "reasoningOn", effMap.keys.any { it != "off" })
            return ByokModelConfig(
                id = mid,
                name = if (name == mid) "" else name,
                contextWindow = cw,
                maxTokens = mt,
                inputTypes = inputs,
                reasoningOn = reasoningOn,
                reasoningEfforts = effMap
            )
        }

        /**
         * Imports one or more providers from JSON text. Accepts:
         * - `{"providers": [...]}` (Desktop/Mobile bundle export)
         * - `[...]` (JSON array of provider objects)
         * - `{ "id": ..., "baseUrl": ..., ... }` (single provider object)
         */
        fun parseProvidersJson(rawJson: String): Result<List<ByokProvider>> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return Result.failure(IllegalArgumentException("JSON 内容不能为空"))
            val parsed = JsonCodec.parseOrNull(trimmed)
                ?: return Result.failure(IllegalArgumentException("JSON 格式无效，请检查括号与引号"))
            val rawItems: List<Map<*, *>> = when (parsed) {
                is List<*> -> parsed.mapNotNull { it as? Map<*, *> }
                is Map<*, *> -> {
                    val arr = (parsed["providers"] as? List<*>)?.mapNotNull { it as? Map<*, *> }
                    val singleProv = parsed["provider"] as? Map<*, *>
                    when {
                        !arr.isNullOrEmpty() -> arr
                        singleProv != null -> listOf(singleProv)
                        else -> listOf(parsed)
                    }
                }
                else -> emptyList()
            }
            val out = rawItems.mapIndexedNotNull { idx, m ->
                parseProviderMap(m, fallbackId = "imported_${idx + 1}")
            }
            return if (out.isEmpty()) {
                Result.failure(IllegalArgumentException("未解析到有效的提供商配置（需包含 http/https 的 baseUrl 或 baseURL）"))
            } else {
                Result.success(out)
            }
        }

        /** Exports providers in Desktop-compatible JSON format (optionally redacting API keys). */
        fun exportProvidersJson(providers: List<ByokProvider>, includeKeys: Boolean = false): String {
            val list = providers.map { p ->
                val modelsArr = p.models.map { mid ->
                    val cfg = p.configFor(mid)
                    linkedMapOf<String, Any?>(
                        "id" to mid,
                        "name" to cfg.name.ifBlank { mid },
                        "input" to cfg.inputTypes,
                        "reasoningOn" to cfg.reasoningOn,
                        "reasoningEfforts" to cfg.reasoningEfforts
                    ).apply {
                        if (cfg.contextWindow != 0) put("contextWindow", cfg.contextWindow)
                        if (cfg.maxTokens != 0) put("maxTokens", cfg.maxTokens)
                    }
                }
                linkedMapOf<String, Any?>(
                    "id" to p.id,
                    "displayName" to p.displayName,
                    "baseURL" to normBase(p.baseUrl),
                    "api" to p.apiProtocol,
                    "defaultContextWindow" to p.defaultContextWindow,
                    "defaultMaxTokens" to p.defaultMaxTokens,
                    "models" to modelsArr
                ).apply {
                    if (includeKeys && p.apiKey.isNotBlank()) put("apiKey", p.apiKey)
                }
            }
            return JsonCodec.write(linkedMapOf("version" to 1, "providers" to list))
        }
    }
}

// ── Streaming LLM Gateway (Drawork Cloud AI + BYOK OpenAI & Anthropic) ────────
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
    val genMs: Long = 0
)

data class LlmTurnResponse(
    val content: String,
    val reasoning: String,
    val toolCalls: List<ToolCallPart>,
    val error: String = "",
    val usage: LlmUsage = LlmUsage()
)

class LlmGateway {
    private val activeConns = ConcurrentHashMap<String, HttpURLConnection>()
    private val activeStreams = ConcurrentHashMap<String, java.io.Closeable>()
    private val manuallyCancelledKeys = ConcurrentHashMap.newKeySet<String>()

    companion object {
        fun openaiChatUrl(rawBase: String): String {
            val b = rawBase.trim().trimEnd('/')
            return when {
                b.endsWith("/chat/completions", ignoreCase = true) -> b
                b.endsWith("/api/v1", ignoreCase = true) || b.endsWith("/v1", ignoreCase = true) -> "$b/chat/completions"
                else -> "$b/api/v1/chat/completions"
            }
        }

        fun estimateTokens(text: String): Int {
            if (text.isBlank()) return 0
            var cjk = 0
            var nonCjk = 0
            for (ch in text) {
                val code = ch.code
                if ((code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF) || (code in 0x3000..0x303F) || (code in 0xFF00..0xFFEF)) {
                    cjk++
                } else if (!ch.isWhitespace()) {
                    nonCjk++
                }
            }
            // CJK ≈ 0.65 tok/char，英文/代码 ≈ 0.27 tok/char
            return kotlin.math.ceil(cjk * 0.65 + nonCjk * 0.27).toInt().coerceAtLeast(1)
        }

        fun resolveEffortParam(effort: String, customMap: Map<String, String> = emptyMap()): String {
            val e = effort.trim()
            if (e.isEmpty()) return ""
            if (customMap.containsKey(e)) return customMap[e]?.trim().orEmpty()
            return if (e == "off") "" else e
        }

        internal fun shouldRetryStreamAttempt(
            attempt: Int,
            hasPartialContent: Boolean,
            hasToolCalls: Boolean,
            error: String,
            manuallyCancelled: Boolean
        ): Boolean {
            if (manuallyCancelled || error.isBlank() || hasToolCalls) return false
            if (!isTransientStreamError(error)) return false
            // Before any token arrives, cap retries to 1 so an unreachable/hung upstream never traps the UI
            // silently on "正在思考…" for 2–4 minutes; mid-stream drops get up to 2 resume attempts.
            val allowedRetries = if (hasPartialContent) 2 else 1
            return attempt < allowedRetries
        }

        internal fun isTransientStreamError(err: String): Boolean {
            if (err.isBlank()) return false
            val low = err.lowercase()
            if (low.startsWith("http 400") || low.startsWith("http 401") || low.startsWith("http 403") || low.startsWith("http 404") || low.startsWith("http 405") || low.startsWith("http 422")) {
                return false
            }
            return low.startsWith("http 5") ||
                low.startsWith("http 429") ||
                low.contains("timeout") ||
                low.contains("timed out") ||
                low.contains("stalled") ||
                low.contains("premature") ||
                low.contains("truncated") ||
                low.contains("interrupted") ||
                low.contains("unexpected end") ||
                low.contains("aborted") ||
                low.contains("reset") ||
                low.contains("econnreset") ||
                low.contains("enetunreach") ||
                low.contains("ehostunreach") ||
                low.contains("recvfrom") ||
                low.contains("ssl") ||
                low.contains("handshake") ||
                low.contains("protocol") ||
                low.contains("eof") ||
                low.contains("broken pipe") ||
                low.contains("unable to resolve host") ||
                low.contains("network") ||
                low.contains("socket") ||
                low.contains("closed") ||
                low.contains("connect") ||
                low.contains("上游流中断") ||
                low.contains("上游连接失败") ||
                low.contains("流中断") ||
                low.contains("连接断开") ||
                low.contains("超时")
        }
    }

    private fun closeAsync(conn: HttpURLConnection?, stream: java.io.Closeable? = null) {
        if (conn == null && stream == null) return
        Thread {
            runCatching { stream?.close() }
            runCatching { conn?.disconnect() }
        }.apply {
            name = "dra-conn-close"
            isDaemon = true
            start()
        }
    }

    fun cancelSession(cancelKey: String) {
        if (cancelKey.isBlank()) return
        manuallyCancelledKeys.add(cancelKey)
        val conn = activeConns.remove(cancelKey)
        val st = activeStreams.remove(cancelKey)
        closeAsync(conn, st)
    }

    fun cancelActive() {
        val keys = activeConns.keys.toList()
        val conns = activeConns.values.toList()
        val streams = activeStreams.values.toList()
        manuallyCancelledKeys.addAll(keys)
        activeConns.clear()
        activeStreams.clear()
        for (st in streams) closeAsync(null, st)
        for (c in conns) closeAsync(c, null)
    }

    fun streamChat(
        endpointUrl: String,
        bearerOrKey: String,
        protocol: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        effort: String = "",
        maxTokens: Int = 0,
        deviceId: String = "",
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        fallbackUrl: String = "",
        reasoningEffortMap: Map<String, String> = emptyMap(),
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val cKey = cancelKey.ifBlank { "default" }
        manuallyCancelledKeys.remove(cKey)
        val mappedEffort = resolveEffortParam(effort, reasoningEffortMap)

        val mergedContent = StringBuilder()
        val mergedReasoning = StringBuilder()
        var mergedPromptTok = 0
        var mergedCompTok = 0
        var mergedCachedTok = 0
        var firstTtft = 0L
        var totalElapsed = 0L
        var totalGenMs = 0L

        fun runWithFallback(
            reqMsgs: List<Map<String, Any?>>,
            textSink: (String) -> Unit,
            reasonSink: (String) -> Unit
        ): LlmTurnResponse {
            val first = streamChatOnce(
                endpointUrl, bearerOrKey, protocol, modelId, reqMsgs, tools,
                mappedEffort, maxTokens, deviceId, textSink, reasonSink, cKey
            )
            val fb = fallbackUrl.trim()
            val canFallback = fb.isNotBlank() && fb != endpointUrl.trim() &&
                first.content.isBlank() && first.toolCalls.isEmpty() && first.error.isNotBlank() &&
                (first.error.startsWith("HTTP 404") || first.error.startsWith("HTTP 405") || !first.error.startsWith("HTTP "))
            if (!canFallback) return first
            val second = streamChatOnce(
                fb, bearerOrKey, protocol, modelId, reqMsgs, tools,
                mappedEffort, maxTokens, deviceId, textSink, reasonSink, cKey
            )
            val firstWasHttp404Or405 = first.error.startsWith("HTTP 404") || first.error.startsWith("HTTP 405")
            val secondIs404Or405 = second.error.startsWith("HTTP 404") || second.error.startsWith("HTTP 405")
            return if (!firstWasHttp404Or405 && second.content.isBlank() && second.toolCalls.isEmpty() && secondIs404Or405) {
                first
            } else {
                second
            }
        }

        // Stream with automatic network-switch (Wi-Fi <-> 5G) / background-drop resume up to 2 retries
        val maxRetries = 2
        var curMsgs = messages
        var lastResp = LlmTurnResponse("", "", emptyList())
        for (attempt in 0..maxRetries) {
            if (cKey in manuallyCancelledKeys) break
            val turnBuf = StringBuilder()
            val resp = runWithFallback(
                reqMsgs = curMsgs,
                textSink = { chunk ->
                    turnBuf.append(chunk)
                    onTextDelta(chunk)
                },
                reasonSink = { rChunk ->
                    mergedReasoning.append(rChunk)
                    onReasoningDelta(rChunk)
                }
            )
            val addedText = if (resp.content.isNotEmpty()) resp.content else turnBuf.toString()
            if (addedText.isNotEmpty()) mergedContent.append(addedText)
            if (resp.reasoning.isNotEmpty() && mergedReasoning.isEmpty()) mergedReasoning.append(resp.reasoning)
            mergedPromptTok = maxOf(mergedPromptTok, resp.usage.promptTokens)
            mergedCompTok += resp.usage.completionTokens
            mergedCachedTok = maxOf(mergedCachedTok, resp.usage.cachedTokens)
            if (firstTtft == 0L && resp.usage.ttftMs > 0L) firstTtft = resp.usage.ttftMs
            totalElapsed += resp.usage.elapsedMs
            totalGenMs += if (resp.usage.genMs > 0L) resp.usage.genMs else (resp.usage.elapsedMs - resp.usage.ttftMs).coerceAtLeast(0L)
            lastResp = resp

            val needsResume = shouldRetryStreamAttempt(
                attempt = attempt,
                hasPartialContent = mergedContent.isNotBlank(),
                hasToolCalls = resp.toolCalls.isNotEmpty(),
                error = resp.error,
                manuallyCancelled = cKey in manuallyCancelledKeys
            )
            if (!needsResume) break

            runCatching { Thread.sleep(1000L * (attempt + 1)) }
            if (cKey in manuallyCancelledKeys) break
            if (mergedContent.isNotBlank()) {
                // Mid-stream network disconnect: preserve streamed prefix and ask model to continue seamlessly
                curMsgs = messages + listOf(
                    mapOf("role" to "assistant", "content" to mergedContent.toString()),
                    mapOf("role" to "user", "content" to "刚才网络切换导致输出中断，请紧接上面最后一字继续输出剩余内容，严禁重复已写部分。")
                )
            }
        }

        return LlmTurnResponse(
            content = mergedContent.toString(),
            reasoning = mergedReasoning.toString(),
            toolCalls = lastResp.toolCalls,
            error = if (cKey in manuallyCancelledKeys) "" else lastResp.error,
            usage = LlmUsage(
                promptTokens = mergedPromptTok,
                completionTokens = mergedCompTok,
                cachedTokens = mergedCachedTok,
                totalTokens = mergedPromptTok + mergedCompTok,
                ttftMs = firstTtft,
                elapsedMs = totalElapsed,
                genMs = totalGenMs.coerceAtLeast(if (mergedCompTok > 0) 1L else 0L)
            )
        )
    }

    private fun streamChatOnce(
        endpointUrl: String,
        bearerOrKey: String,
        protocol: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        effort: String,
        maxTokens: Int,
        deviceId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val url = endpointUrl.trim()
        if (url.isBlank()) return LlmTurnResponse("", "", emptyList(), "Missing LLM endpoint URL.")

        if (protocol == "anthropic-messages") {
            return streamAnthropic(url, bearerOrKey, modelId, messages, tools, maxTokens, onTextDelta, onReasoningDelta, cancelKey)
        }
        if (protocol == "openai-responses") {
            return callOpenAiResponses(url, bearerOrKey, modelId, messages, tools, effort, maxTokens, onTextDelta, onReasoningDelta, cancelKey)
        }

        val t0 = System.currentTimeMillis()
        var firstTokAt = 0L
        val payload = LinkedHashMap<String, Any?>()
        payload["model"] = modelId.ifBlank { "auto" }
        payload["messages"] = messages
        payload["stream"] = true
        payload["stream_options"] = mapOf("include_usage" to true)
        if (tools.isNotEmpty()) payload["tools"] = tools
        if (maxTokens > 0) payload["max_tokens"] = maxTokens
        if (effort.isNotBlank() && effort != "off") payload["reasoning_effort"] = effort

        var conn: HttpURLConnection? = null
        val activeStreamRef = AtomicReference<java.io.Closeable?>(null)
        val contentSb = StringBuilder()
        val reasonSb = StringBuilder()
        val lastDataAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val sawAnyToken = java.util.concurrent.atomic.AtomicBoolean(false)
        val streamFinished = java.util.concurrent.atomic.AtomicBoolean(false)
        val stalledByWatchdog = java.util.concurrent.atomic.AtomicBoolean(false)
        val cKey = cancelKey.ifBlank { "default" }
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            val activeConn = conn
            activeConns[cKey] = activeConn
            activeConn.requestMethod = "POST"
            activeConn.connectTimeout = 25_000
            activeConn.readTimeout = 95_000
            activeConn.doOutput = true
            activeConn.setRequestProperty("Content-Type", "application/json")
            activeConn.setRequestProperty("Accept", "text/event-stream, application/json")
            if (bearerOrKey.isNotBlank()) activeConn.setRequestProperty("Authorization", "Bearer ${bearerOrKey.trim()}")
            if (deviceId.isNotBlank()) {
                activeConn.setRequestProperty("x-dw-device", deviceId)
                if (deviceId.startsWith("and_", ignoreCase = true)) {
                    activeConn.setRequestProperty("x-dw-client", "mobile")
                }
            }

            // Start active idle watchdog BEFORE sending/awaiting responseCode so even a stalled
            // pre-header handshake or empty keepalive SSE loop can NEVER hang "正在思考…" forever:
            // 90s limit before first token (accommodates deep reasoning / large prompts), 45s mid-stream.
            lastDataAt.set(System.currentTimeMillis())
            Thread {
                while (!streamFinished.get()) {
                    try { Thread.sleep(2_000L) } catch (_: InterruptedException) { break }
                    if (streamFinished.get()) break
                    val idleMs = System.currentTimeMillis() - lastDataAt.get()
                    val limitMs = if (sawAnyToken.get()) 45_000L else 90_000L
                    if (idleMs >= limitMs) {
                        stalledByWatchdog.set(true)
                        runCatching { activeStreamRef.get()?.close() }
                        runCatching { activeConn.disconnect() }
                        break
                    }
                }
            }.apply {
                name = "dra-stream-watchdog"
                isDaemon = true
                start()
            }

            activeConn.outputStream.use { it.write(JsonCodec.write(payload).toByteArray(Charsets.UTF_8)) }

            val code = activeConn.responseCode
            val stream = if (code in 200..299) activeConn.inputStream else activeConn.errorStream
            if (stream != null) {
                activeStreamRef.set(stream)
                activeStreams[cKey] = stream
            }
            if (code !in 200..299) {
                val errBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val msg = JsonCodec.parseMap(errBody).let { m ->
                    val nested = (m["detail"] as? Map<*, *>)?.let { d -> HarnessCore.mapStr(d, "message") }.orEmpty()
                    nested
                        .ifBlank { HarnessCore.mapStr(m, "detail") }
                        .ifBlank { HarnessCore.mapStr(m["error"] as? Map<*, *>, "message") }
                        .ifBlank { errBody.take(300) }
                }
                return LlmTurnResponse("", "", emptyList(), "HTTP $code: $msg")
            }

            val rawNonSse = StringBuilder()
            var sawSse = false
            var sawDone = false
            var finishReason = ""
            val tcAccum = LinkedHashMap<Int, Triple<StringBuilder, StringBuilder, StringBuilder>>() // idx -> (id, name, args)
            var streamErr = ""
            var usageOut = LlmUsage()

            fun extractUsage(doc: Map<*, *>) {
                val u = doc["usage"] as? Map<*, *> ?: return
                val pt = HarnessCore.mapInt(u, "prompt_tokens", HarnessCore.mapInt(u, "input_tokens", 0))
                val ct = HarnessCore.mapInt(u, "completion_tokens", HarnessCore.mapInt(u, "output_tokens", 0))
                val pd = u["prompt_tokens_details"] as? Map<*, *>
                val cached = HarnessCore.mapInt(pd, "cached_tokens", HarnessCore.mapInt(u, "cache_read_input_tokens", 0))
                val tot = HarnessCore.mapInt(u, "total_tokens", pt + ct)
                if (pt > 0 || ct > 0 || tot > 0) {
                    lastDataAt.set(System.currentTimeMillis())
                    usageOut = usageOut.copy(promptTokens = pt, completionTokens = ct, cachedTokens = cached, totalTokens = tot)
                }
            }

            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                var line: String?
                while (br.readLine().also { line = it } != null) {
                    val l = line!!.trim()
                    if (!l.startsWith("data:")) {
                        if (!sawSse && l.isNotEmpty() && rawNonSse.length < 262_144) rawNonSse.append(l).append('\n')
                        continue
                    }
                    sawSse = true
                    val data = l.removePrefix("data:").trim()
                    if (data == "[DONE]") {
                        lastDataAt.set(System.currentTimeMillis())
                        sawDone = true
                        break
                    }
                    val doc = JsonCodec.parseOrNull(data) as? Map<*, *> ?: continue
                    val err = doc["error"] as? Map<*, *>
                    if (err != null) {
                        lastDataAt.set(System.currentTimeMillis())
                        streamErr = HarnessCore.mapStr(err, "message", data)
                        continue
                    }
                    extractUsage(doc)
                    val choices = doc["choices"] as? List<*> ?: continue
                    val c0 = choices.firstOrNull() as? Map<*, *> ?: continue
                    val fr = HarnessCore.mapStr(c0, "finish_reason")
                    if (fr.isNotBlank()) {
                        lastDataAt.set(System.currentTimeMillis())
                        finishReason = fr
                    }
                    val delta = (c0["delta"] as? Map<*, *>) ?: (c0["message"] as? Map<*, *>) ?: continue

                    val rChunk = HarnessCore.mapStr(delta, "reasoning_content").ifEmpty { HarnessCore.mapStr(delta, "reasoning") }
                    if (rChunk.isNotEmpty()) {
                        val nowTok = System.currentTimeMillis()
                        if (firstTokAt == 0L) firstTokAt = nowTok
                        lastDataAt.set(nowTok)
                        sawAnyToken.set(true)
                        reasonSb.append(rChunk)
                        onReasoningDelta(rChunk)
                    }
                    val cChunk = HarnessCore.mapStr(delta, "content")
                    if (cChunk.isNotEmpty()) {
                        val nowTok = System.currentTimeMillis()
                        if (firstTokAt == 0L) firstTokAt = nowTok
                        lastDataAt.set(nowTok)
                        sawAnyToken.set(true)
                        contentSb.append(cChunk)
                        onTextDelta(cChunk)
                    }
                    val tcs = delta["tool_calls"] as? List<*>
                    if (tcs != null && tcs.isNotEmpty()) {
                        lastDataAt.set(System.currentTimeMillis())
                        sawAnyToken.set(true)
                        for (rawTc in tcs) {
                            val tm = rawTc as? Map<*, *> ?: continue
                            val idx = HarnessCore.mapInt(tm, "index", 0)
                            val entry = tcAccum.getOrPut(idx) { Triple(StringBuilder(), StringBuilder(), StringBuilder()) }
                            val id = HarnessCore.mapStr(tm, "id")
                            if (id.isNotEmpty() && entry.first.isEmpty()) entry.first.append(id)
                            val fn = tm["function"] as? Map<*, *>
                            if (fn != null) {
                                val nm = HarnessCore.mapStr(fn, "name")
                                if (nm.isNotEmpty() && entry.second.toString() != nm) {
                                    if (entry.second.isEmpty() || !nm.startsWith(entry.second.toString())) {
                                        entry.second.append(nm)
                                    } else {
                                        entry.second.clear()
                                        entry.second.append(nm)
                                    }
                                }
                                val arg = HarnessCore.mapStr(fn, "arguments")
                                if (arg.isNotEmpty()) entry.third.append(arg)
                            }
                        }
                    }
                }
            }
            if (!sawSse && rawNonSse.isNotEmpty()) {
                val doc = JsonCodec.parseOrNull(rawNonSse.toString().trim()) as? Map<*, *>
                if (doc != null) {
                    val err = doc["error"] as? Map<*, *>
                    if (err != null) streamErr = HarnessCore.mapStr(err, "message", rawNonSse.toString().take(300))
                    extractUsage(doc)
                    val c0 = (doc["choices"] as? List<*>)?.firstOrNull() as? Map<*, *>
                    val msg = (c0?.get("message") as? Map<*, *>) ?: (c0?.get("delta") as? Map<*, *>)
                    if (msg != null) {
                        val rc = HarnessCore.mapStr(msg, "reasoning_content").ifEmpty { HarnessCore.mapStr(msg, "reasoning") }
                        if (rc.isNotEmpty()) { reasonSb.append(rc); onReasoningDelta(rc) }
                        val cc = HarnessCore.mapStr(msg, "content")
                        if (cc.isNotEmpty()) { contentSb.append(cc); onTextDelta(cc) }
                        val tcs = msg["tool_calls"] as? List<*>
                        if (tcs != null) {
                            tcs.forEachIndexed { idx, rawTc ->
                                val tm = rawTc as? Map<*, *> ?: return@forEachIndexed
                                val entry = tcAccum.getOrPut(idx) { Triple(StringBuilder(), StringBuilder(), StringBuilder()) }
                                entry.first.append(HarnessCore.mapStr(tm, "id"))
                                val fn = tm["function"] as? Map<*, *>
                                if (fn != null) {
                                    entry.second.append(HarnessCore.mapStr(fn, "name"))
                                    entry.third.append(HarnessCore.mapStr(fn, "arguments"))
                                }
                            }
                        }
                    }
                }
            }
            val now = System.currentTimeMillis()
            val ttftCalc = if (firstTokAt > 0L) (firstTokAt - t0).coerceAtLeast(1L) else (now - t0).coerceAtLeast(1L)
            val elapsedCalc = (now - t0).coerceAtLeast(1L)
            val genCalc = if (firstTokAt > 0L) (now - firstTokAt).coerceAtLeast(1L) else elapsedCalc
            val finalUsage = usageOut.copy(
                ttftMs = ttftCalc,
                elapsedMs = elapsedCalc,
                genMs = genCalc
            )
            // Detect premature mid-stream EOF (including truncated tool_calls or empty role-only streams)
            if (stalledByWatchdog.get() && streamErr.isBlank()) {
                streamErr = if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            } else if (sawSse && !sawDone && finishReason.isBlank() && streamErr.isBlank()) {
                streamErr = "Stream ended prematurely before [DONE]"
            }
            var hadTruncatedToolCall = false
            val parsedCalls = tcAccum.entries.sortedBy { it.key }.mapIndexedNotNull { i, e ->
                val rawArgs = e.value.third.toString().ifBlank { "{}" }
                val tcName = e.value.second.toString().trim()
                val argsValid = JsonCodec.parseOrNull(rawArgs) is Map<*, *>
                if (tcName.isBlank() || !argsValid) {
                    hadTruncatedToolCall = true
                    return@mapIndexedNotNull null
                }
                ToolCallPart(
                    id = e.value.first.toString().ifBlank { "call_$i" },
                    name = tcName,
                    argumentsJson = rawArgs
                )
            }
            if ((hadTruncatedToolCall || (finishReason == "tool_calls" && parsedCalls.isEmpty())) && streamErr.isBlank()) {
                streamErr = "Tool call arguments truncated mid-stream"
            }
            if (streamErr.isNotBlank() && contentSb.isEmpty() && parsedCalls.isEmpty()) {
                return LlmTurnResponse("", reasonSb.toString(), emptyList(), streamErr, finalUsage)
            }
            LlmTurnResponse(contentSb.toString(), reasonSb.toString(), parsedCalls, streamErr, finalUsage)
        } catch (e: Exception) {
            val errMsg = if (stalledByWatchdog.get()) {
                if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            } else {
                e.message ?: e.javaClass.simpleName
            }
            LlmTurnResponse(contentSb.toString(), reasonSb.toString(), emptyList(), errMsg)
        } finally {
            streamFinished.set(true)
            activeStreamRef.getAndSet(null)?.let { st ->
                activeStreams.remove(cKey, st)
                runCatching { st.close() }
            }
            if (conn != null) activeConns.remove(cKey, conn)
            runCatching { conn?.disconnect() }
        }
    }

    private fun callOpenAiResponses(
        endpointUrl: String,
        apiKey: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        effort: String,
        maxTokens: Int,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val url = ByokStore.normBase(endpointUrl) + "/responses"
        val sys = messages.filter { it["role"] == "system" }.joinToString("\n\n") { ModelCap.extractPlainTextContent(it["content"]) }
        val inputMsgs = ArrayList<Map<String, Any?>>()
        for (m in messages) {
            val rawRole = m["role"]?.toString().orEmpty()
            if (rawRole == "system") continue
            if (rawRole == "tool") {
                inputMsgs.add(mapOf(
                    "type" to "function_call_output",
                    "call_id" to HarnessCore.mapStr(m, "tool_call_id", "call_0"),
                    "output" to ModelCap.extractPlainTextContent(m["content"])
                ))
                continue
            }
            val role = if (rawRole == "assistant") "assistant" else "user"
            val tcs = m["tool_calls"] as? List<*>
            val contentVal = ModelCap.toResponsesContent(m["content"], role)
            if (contentVal !is String || contentVal.isNotBlank()) {
                inputMsgs.add(mapOf("role" to role, "content" to contentVal))
            }
            if (role == "assistant" && !tcs.isNullOrEmpty()) {
                for (rawTc in tcs) {
                    val tm = rawTc as? Map<*, *> ?: continue
                    val fn = tm["function"] as? Map<*, *> ?: continue
                    inputMsgs.add(mapOf(
                        "type" to "function_call",
                        "call_id" to HarnessCore.mapStr(tm, "id", "call_0"),
                        "name" to HarnessCore.mapStr(fn, "name"),
                        "arguments" to HarnessCore.mapStr(fn, "arguments", "{}")
                    ))
                }
            }
        }
        val payload = LinkedHashMap<String, Any?>()
        payload["model"] = modelId
        payload["input"] = inputMsgs
        if (sys.isNotBlank()) payload["instructions"] = sys
        if (maxTokens > 0) payload["max_output_tokens"] = maxTokens
        if (effort.isNotBlank() && effort != "off") payload["reasoning"] = mapOf("effort" to effort)
        val respTools = tools.mapNotNull { t ->
            val fn = t["function"] as? Map<*, *> ?: return@mapNotNull null
            mapOf("type" to "function", "name" to fn["name"], "description" to fn["description"], "parameters" to fn["parameters"])
        }
        if (respTools.isNotEmpty()) payload["tools"] = respTools
        val t0 = System.currentTimeMillis()
        val hdrs = if (apiKey.isNotBlank()) mapOf("Authorization" to "Bearer ${apiKey.trim()}") else emptyMap()
        val r = PhoneHttp.call(
            url,
            "POST",
            JsonCodec.write(payload).toByteArray(Charsets.UTF_8),
            "application/json",
            hdrs,
            connectTimeoutMs = 25_000,
            readTimeoutMs = 120_000,
            cancelTag = cancelKey
        )
        if (!r.ok) return LlmTurnResponse("", "", emptyList(), "HTTP ${r.code}: ${r.err.ifBlank { r.text.take(250) }}")
        val doc = JsonCodec.parseMap(r.text)
        val outSb = StringBuilder()
        val reasonSb = StringBuilder()
        val tcs = ArrayList<ToolCallPart>()
        val outputs = doc["output"] as? List<*> ?: emptyList<Any>()
        for (item in outputs) {
            val om = item as? Map<*, *> ?: continue
            when (HarnessCore.mapStr(om, "type")) {
                "reasoning" -> {
                    val s = HarnessCore.mapStr(om, "summary")
                    if (s.isNotBlank()) { reasonSb.append(s); onReasoningDelta(s) }
                }
                "message" -> {
                    val parts = om["content"] as? List<*> ?: emptyList<Any>()
                    for (p in parts) {
                        val pm = p as? Map<*, *> ?: continue
                        val txt = HarnessCore.mapStr(pm, "text")
                        if (txt.isNotEmpty()) { outSb.append(txt); onTextDelta(txt) }
                    }
                }
                "function_call" -> {
                    tcs.add(ToolCallPart(
                        id = HarnessCore.mapStr(om, "call_id", HarnessCore.mapStr(om, "id", "call_${tcs.size}")),
                        name = HarnessCore.mapStr(om, "name"),
                        argumentsJson = HarnessCore.mapStr(om, "arguments", "{}")
                    ))
                }
            }
        }
        val u = doc["usage"] as? Map<*, *>
        val pt = HarnessCore.mapInt(u, "input_tokens", 0)
        val ct = HarnessCore.mapInt(u, "output_tokens", 0)
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        return LlmTurnResponse(
            outSb.toString(), reasonSb.toString(), tcs,
            usage = LlmUsage(pt, ct, 0, pt + ct, elapsed, elapsed, elapsed)
        )
    }

    private fun toAnthropicBlocks(content: Any?): List<Map<String, Any?>> = when (content) {
        is List<*> -> content.mapNotNull { it as? Map<String, Any?> }
        is String -> if (content.isNotBlank()) listOf(mapOf("type" to "text", "text" to content)) else emptyList()
        else -> emptyList()
    }

    private fun streamAnthropic(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        maxTokens: Int,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val t0 = System.currentTimeMillis()
        val url = ByokStore.normBase(baseUrl) + "/messages"
        val sysMsgs = messages.filter { it["role"] == "system" }.joinToString("\n\n") { ModelCap.extractPlainTextContent(it["content"]) }
        val nonSys = ArrayList<Map<String, Any?>>()
        for (m in messages) {
            val rawRole = m["role"]?.toString().orEmpty()
            if (rawRole == "system") continue
            val role: String
            val blocks = ArrayList<Map<String, Any?>>()
            if (rawRole == "tool") {
                role = "user"
                blocks.add(mapOf(
                    "type" to "tool_result",
                    "tool_use_id" to HarnessCore.mapStr(m, "tool_call_id", "call_0"),
                    "content" to ModelCap.extractPlainTextContent(m["content"])
                ))
            } else if (rawRole == "assistant") {
                role = "assistant"
                blocks.addAll(toAnthropicBlocks(ModelCap.toAnthropicContent(m["content"])))
                val tcs = m["tool_calls"] as? List<*>
                if (!tcs.isNullOrEmpty()) {
                    for (rawTc in tcs) {
                        val tm = rawTc as? Map<*, *> ?: continue
                        val fn = tm["function"] as? Map<*, *> ?: continue
                        val parsedInput = JsonCodec.parseMap(HarnessCore.mapStr(fn, "arguments", "{}"))
                        blocks.add(mapOf(
                            "type" to "tool_use",
                            "id" to HarnessCore.mapStr(tm, "id", "call_0"),
                            "name" to HarnessCore.mapStr(fn, "name"),
                            "input" to parsedInput
                        ))
                    }
                }
            } else {
                role = "user"
                blocks.addAll(toAnthropicBlocks(ModelCap.toAnthropicContent(m["content"])))
            }
            if (blocks.isEmpty()) continue
            val prev = nonSys.lastOrNull()
            if (prev != null && prev["role"] == role) {
                val merged = ArrayList<Map<String, Any?>>()
                merged.addAll(toAnthropicBlocks(prev["content"]))
                merged.addAll(blocks)
                nonSys[nonSys.lastIndex] = mapOf("role" to role, "content" to merged)
            } else {
                nonSys.add(mapOf("role" to role, "content" to blocks))
            }
        }
        val anthTools = tools.mapNotNull { t ->
            val fn = t["function"] as? Map<*, *> ?: return@mapNotNull null
            mapOf("name" to fn["name"], "description" to fn["description"], "input_schema" to fn["parameters"])
        }
        val payload = LinkedHashMap<String, Any?>()
        payload["model"] = modelId
        payload["max_tokens"] = if (maxTokens > 0) maxTokens else 4096
        if (sysMsgs.isNotBlank()) payload["system"] = sysMsgs
        payload["messages"] = nonSys
        if (anthTools.isNotEmpty()) payload["tools"] = anthTools

        val hdrs = mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01")
        val r = PhoneHttp.call(
            url,
            "POST",
            JsonCodec.write(payload).toByteArray(Charsets.UTF_8),
            "application/json",
            hdrs,
            connectTimeoutMs = 25_000,
            readTimeoutMs = 120_000,
            cancelTag = cancelKey
        )
        if (!r.ok) return LlmTurnResponse("", "", emptyList(), "HTTP ${r.code}: ${r.err.ifBlank { r.text.take(250) }}")
        val doc = JsonCodec.parseMap(r.text)
        val blocks = doc["content"] as? List<*> ?: emptyList<Any>()
        val contentSb = StringBuilder()
        val reasonSb = StringBuilder()
        val tcs = ArrayList<ToolCallPart>()
        for (b in blocks) {
            val bm = b as? Map<*, *> ?: continue
            when (HarnessCore.mapStr(bm, "type")) {
                "thinking" -> {
                    val t = HarnessCore.mapStr(bm, "thinking")
                    reasonSb.append(t)
                    onReasoningDelta(t)
                }
                "text" -> {
                    val t = HarnessCore.mapStr(bm, "text")
                    contentSb.append(t)
                    onTextDelta(t)
                }
                "tool_use" -> {
                    tcs.add(ToolCallPart(
                        id = HarnessCore.mapStr(bm, "id", "call_${tcs.size}"),
                        name = HarnessCore.mapStr(bm, "name"),
                        argumentsJson = JsonCodec.write(bm["input"] ?: emptyMap<String, Any>())
                    ))
                }
            }
        }
        val u = doc["usage"] as? Map<*, *>
        val pt = HarnessCore.mapInt(u, "input_tokens", 0)
        val ct = HarnessCore.mapInt(u, "output_tokens", 0)
        val cached = HarnessCore.mapInt(u, "cache_read_input_tokens", 0)
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        return LlmTurnResponse(
            contentSb.toString(), reasonSb.toString(), tcs,
            usage = LlmUsage(pt, ct, cached, pt + ct, elapsed, elapsed, elapsed)
        )
    }
}
