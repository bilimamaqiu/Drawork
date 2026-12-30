package com.dra.app.harness

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.net.HttpURLConnection
import java.security.KeyStore
import java.util.LinkedHashMap
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class ByokStore(ctx: Context) {
    private val vaultPrefs: SharedPreferences = ctx.getSharedPreferences("dra_byok_v2", Context.MODE_PRIVATE)
    private val fallbackPrefs: SharedPreferences = ctx.getSharedPreferences("dra_byok_fallback", Context.MODE_PRIVATE)
    private val keystoreKey: SecretKey? = runCatching { getOrCreateAesKey() }.getOrNull()
    private val ephemeralKeys = java.util.concurrent.ConcurrentHashMap<String, String>()
    val usingHardwareKeystore: Boolean get() = keystoreKey != null

    init {
        migrateLegacyFallbackIfNeeded()
        // Fail closed when hardware AndroidKeyStore is unavailable: never retain plaintext API keys on disk.
        if (keystoreKey == null) {
            val ed = fallbackPrefs.edit()
            var removedAny = false
            fallbackPrefs.all.keys.forEach { k ->
                if (k.startsWith("key_")) {
                    ed.remove(k)
                    removedAny = true
                }
            }
            if (removedAny) ed.apply()
        }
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
            runCatching {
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
            }.onFailure { e ->
                DraLog.w("ByokStore", "Legacy KeyStore migration failed; keeping fallback safely", e)
            }
        }
    }

    private val prefs: SharedPreferences
        get() = if (keystoreKey != null) vaultPrefs else fallbackPrefs

    @Volatile
    private var providersDecryptFailed: Boolean = false

    private fun readProvidersJson(): String {
        val key = keystoreKey
        if (key == null) return fallbackPrefs.getString("providers_v1", "[]") ?: "[]"
        val enc = vaultPrefs.getString("providers_v1_enc", "").orEmpty()
        if (enc.isBlank()) return fallbackPrefs.getString("providers_v1", "[]") ?: "[]"
        val dec = runCatching { ByokVaultCrypto.decrypt(key, enc) }.getOrNull()
        if (dec == null) {
            providersDecryptFailed = true
            DraLog.w("ByokStore", "KeyStore decrypt failed for providers_v1_enc; refusing to clobber stored blob")
            return "[]"
        }
        providersDecryptFailed = false
        return dec
    }

    private fun writeProvidersJson(rawJson: String) {
        if (providersDecryptFailed && rawJson == "[]") {
            DraLog.w("ByokStore", "Skipping empty overwrite after decrypt failure to preserve existing vault")
            return
        }
        val key = keystoreKey
        if (key != null) {
            val enc = runCatching { ByokVaultCrypto.encrypt(key, rawJson) }.getOrNull()
            if (enc != null) {
                if (providersDecryptFailed) {
                    vaultPrefs.getString("providers_v1_enc", "")?.takeIf { it.isNotBlank() }?.let { prev ->
                        vaultPrefs.edit().putString("providers_v1_enc_bak", prev).apply()
                    }
                    providersDecryptFailed = false
                }
                vaultPrefs.edit().putString("providers_v1_enc", enc).apply()
                return
            }
            DraLog.w("ByokStore", "KeyStore encrypt failed for providers; keeping previous vault intact")
            return
        }
        fallbackPrefs.edit().putString("providers_v1", rawJson).apply()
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
                    reasoningOn = true,
                    reasoningEfforts = mapOf("low" to "low", "medium" to "medium", "high" to "high")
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
            models = listOf("openrouter/auto", "deepseek/deepseek-chat", "openai/gpt-6.2-sol"),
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
        ephemeralKeys[id]?.takeIf { it.isNotBlank() }?.let { return it }
        val key = keystoreKey ?: return ""
        val enc = vaultPrefs.getString("key_enc_$id", "").orEmpty()
        return if (enc.isNotBlank()) runCatching { ByokVaultCrypto.decrypt(key, enc) }.getOrNull().orEmpty() else ""
    }

    private fun writeProviderKey(id: String, apiKey: String) {
        val key = keystoreKey
        if (key != null) {
            val enc = runCatching { ByokVaultCrypto.encrypt(key, apiKey) }.getOrNull()
            if (enc != null) {
                if (apiKey.isBlank()) ephemeralKeys.remove(id) else ephemeralKeys[id] = apiKey
                vaultPrefs.edit().putString("key_enc_$id", enc).apply()
                return
            }
            DraLog.w("ByokStore", "KeyStore encrypt failed for provider '$id'; keeping API key in memory only")
        }
        // Hardware KeyStore unavailable -> keep API key in process memory only (never persist plaintext to SharedPreferences).
        if (apiKey.isBlank()) ephemeralKeys.remove(id) else ephemeralKeys[id] = apiKey
        fallbackPrefs.edit().remove("key_$id").apply()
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
        ephemeralKeys.remove(id)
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
        val resp = PhoneHttp.call(
            "$base/models",
            extraHeaders = hdrs,
            maxBytes = 2_000_000L,
            allowPrivateLan = true
        )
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
            "messages", "messages-api", "anthropic-messages", "anthropic" -> "anthropic-messages"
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
            val zh = com.dra.app.ui.S.isZh()
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return Result.failure(IllegalArgumentException(if (zh) "JSON 内容不能为空" else "JSON input cannot be empty"))
            val parsed = JsonCodec.parseOrNull(trimmed)
                ?: return Result.failure(IllegalArgumentException(if (zh) "JSON 格式无效，请检查括号与引号" else "Invalid JSON syntax; check brackets and quotes"))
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
                Result.failure(IllegalArgumentException(if (zh) "未解析到有效的提供商配置（需包含 http/https 的 baseUrl 或 baseURL）" else "No valid provider entries found (http/https baseUrl required)"))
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

// ── Streaming LLM Gateway (BYOK OpenAI / Responses / Messages-compatible) ─────
