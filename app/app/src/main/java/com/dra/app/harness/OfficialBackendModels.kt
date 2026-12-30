package com.dra.app.harness

import java.io.File

/**
 * Supported engines in Drawork v0.3.4 (1 native kernel + 3 official backends).
 */
enum class OfficialBackendId(
    val wireId: String,
    val titleZh: String,
    val titleEn: String,
    val implemented: Boolean
) {
    DRAWORK("drawork", "API Key", "API Key", true),
    CODEX("codex", "OpenAI Codex", "OpenAI Codex", true),
    DSH("dsh", "DeepSeek DSH", "DeepSeek DSH", true),
    ANTIGRAVITY("agy", "Antigravity", "Antigravity", true);

    companion object {
        fun fromWireId(raw: String?): OfficialBackendId {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireId == clean } ?: DRAWORK
        }
    }
}

/**
 * Single source of truth for pinned runtime versions and cryptographic digests,
 * kept strictly aligned with `scripts/full-backends-lock.json`.
 */
object PinnedBackendLock {
    const val CODEX_PACKAGE = "@openai/codex"
    const val CODEX_VERSION = "0.178.0-linux-arm64"
    const val CODEX_TARBALL = "https://registry.npmjs.org/@openai/codex/-/codex-0.178.0-linux-arm64.tgz"
    const val CODEX_CN_TARBALL = "https://registry.npmmirror.com/@openai/codex/-/codex-0.178.0-linux-arm64.tgz"
    const val CODEX_INTEGRITY = "sha512-gWK0bE5DGVbjihSwp/gC60ihEdEx+Sdyth1mR8xojzFkLIjG24qP+5wKHPCm18/yYvudQKiey0z9KxC+ZsY5kQ=="

    const val AGY_VERSION = "1.6.0"
    const val AGY_TARBALL = "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.6.0-6289397793030144/linux-arm/cli_linux_arm64.tar.gz"
    const val AGY_SHA512 = "ca6f71b519e4d00c010dc15895c49eddf51cd7701cd2a8c2629b2fa29d5e5f383600988d18f240531cf4318561315e2f133e51cb92d6e7b28043a152de8a4564"

    const val DSH_PACKAGE = "@deepseek-ai/dsh"
    const val DSH_VERSION = "0.3.0-rc.4"
    const val DSH_TARBALL = "https://registry.npmjs.org/@deepseek-ai/dsh/-/dsh-0.3.0-rc.4.tgz"
    const val DSH_CN_TARBALL = "https://registry.npmmirror.com/@deepseek-ai/dsh/-/dsh-0.3.0-rc.4.tgz"
    const val DSH_INTEGRITY = "sha512-oFCpk2UMNSwwVECCq7HIbOD7zwg7z9CXkaDKXhUd00AdsE7fG6WFd4P32AN+qmO+uwvloK5QqHMReu1823p37Q=="

    const val NODE_VERSION = "v26.15.0"
    const val NODE_TARBALL = "https://nodejs.org/dist/v26.15.0/node-v26.15.0-linux-arm64.tar.gz"
    const val NODE_SHA256 = "7fee839b2ac4e5f1ed4cf56c2e484b317e9ca8e06b7829fa10ba465a98251e67"
}

/**
 * Translates host workspace paths into PRoot guest `/workspace` paths so official CLIs
 * (Codex `-C`, agy `--add-dir`, DSH cwd) never receive unreachable `/data/...` host paths (F-05).
 */
object BackendPathMapper {
    const val GUEST_WORKSPACE = "/workspace"

    fun toGuestPath(hostPath: String, hostWorkspaceDir: File): String {
        val raw = hostPath.trim()
        if (raw.isEmpty()) return GUEST_WORKSPACE
        val wsCanon = runCatching { hostWorkspaceDir.canonicalPath }.getOrDefault(hostWorkspaceDir.absolutePath).trimEnd('/', '\\')
        val wsAbs = hostWorkspaceDir.absolutePath.trimEnd('/', '\\')
        val norm = runCatching { File(raw).canonicalPath }.getOrDefault(raw).trimEnd('/', '\\')
        return when {
            norm == wsCanon || raw.trimEnd('/', '\\') == wsAbs -> GUEST_WORKSPACE
            norm.startsWith("$wsCanon/") -> "$GUEST_WORKSPACE/${norm.removePrefix("$wsCanon/")}"
            norm.startsWith("$wsCanon\\") -> "$GUEST_WORKSPACE/${norm.removePrefix("$wsCanon\\").replace('\\', '/')}"
            else -> raw
        }
    }

    fun mapCommandArgsForLinux(cmd: List<String>, hostWorkspaceDir: File): List<String> =
        cmd.map { arg -> if (arg.isBlank()) arg else toGuestPath(arg, hostWorkspaceDir) }
}

data class BackendModelInfo(
    val id: String,
    val displayName: String,
    val contextWindow: Int = 128_000,
    val supportsReasoning: Boolean = true,
    val source: String = "account_live", // "account_live" | "cli_cache" | "official_catalog"
    val supportedEfforts: List<String> = emptyList(),
    val effortModelIds: Map<String, String> = emptyMap()
)

data class BackendQuotaSnapshot(
    val plan: String = "",
    val fiveHourLeftPct: Int = -1,
    val fiveHourResetText: String = "",
    val weeklyLeftPct: Int = -1,
    val weeklyResetText: String = "",
    val summaryText: String = ""
) {
    val hasWindows: Boolean get() = fiveHourLeftPct >= 0 || weeklyLeftPct >= 0

    fun formattedSummary(): String {
        if (summaryText.isNotBlank() && !hasWindows) return summaryText
        val parts = ArrayList<String>(3)
        if (plan.isNotBlank()) parts.add(plan)
        if (fiveHourLeftPct >= 0) {
            val tail = if (fiveHourResetText.isNotBlank()) " ($fiveHourResetText)" else ""
            parts.add("5h ${fiveHourLeftPct}%$tail")
        }
        if (weeklyLeftPct >= 0) {
            val tail = if (weeklyResetText.isNotBlank()) " ($weeklyResetText)" else ""
            parts.add("7d ${weeklyLeftPct}%$tail")
        }
        return parts.joinToString(" · ").ifBlank { summaryText }
    }
}

data class BackendClientState(
    val id: OfficialBackendId,
    val installed: Boolean = false,
    val version: String = "",
    val binOrPkgPath: String = "",
    val packagedBuiltin: Boolean = false,
    val authMode: String = "none", // "none" | "account" | "api_key" | "desktop_host"
    val signedIn: Boolean = false,
    val accountLabel: String = "",
    val quotaSummary: String = "",
    val quotaPlan: String = "",
    val quota5hLeftPct: Int = -1,
    val quota5hReset: String = "",
    val quota7dLeftPct: Int = -1,
    val quota7dReset: String = "",
    val models: List<BackendModelInfo> = emptyList(),
    val selectedModelId: String = "",
    val desktopHostUrl: String = "",
    val deviceAuthUrl: String = "",
    val deviceAuthCode: String = "",
    val lastSyncedAt: Long = 0L,
    val lastError: String = ""
)

data class BackendRuntimeProbe(
    val abi: String,
    val libcType: String,
    val targetSdk: Int,
    val nodeReady: Boolean,
    val shizukuAlive: Boolean,
    val shizukuPerm: Boolean,
    val codexBinPath: String,
    val dshPkgInstalled: Boolean,
    val proxyLabel: String,
    val wirelessAdbReady: Boolean = false,
    val agyBinPath: String = "",
    val editionTag: String = "lite"
)

data class BackendTurnResult(
    val ok: Boolean,
    val content: String,
    val reasoning: String = "",
    val steps: List<ProcessStep> = emptyList(),
    val error: String = "",
    val sessionIdHint: String = "",
    val changedPublicPaths: List<String> = emptyList(),
    val elapsedMs: Long = 0L,
    val cancelled: Boolean = false,
    val usage: LlmUsage = LlmUsage()
)

data class HeadlessAuthSession(
    val backendId: OfficialBackendId,
    val authUrl: String = "",
    val deviceCode: String = "",
    val preferMiniBrowser: Boolean = false,
    val acceptsPasteCode: Boolean = false,
    val statusText: String = "",
    val alreadySignedIn: Boolean = false
)

enum class BackendWarmupPhase {
    IDLE,
    LINUX_INSTALLING,
    BOOTING_RUNTIME,
    HANDSHAKING,
    READY,
    FAILED
}

data class BackendWarmupState(
    val backendId: OfficialBackendId = OfficialBackendId.DRAWORK,
    val phase: BackendWarmupPhase = BackendWarmupPhase.IDLE,
    val progress: Float? = null,
    val messageZh: String = "",
    val messageEn: String = "",
    val startedAtMs: Long = 0L,
    val readyAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val error: String = ""
) {
    val isActive: Boolean
        get() = phase == BackendWarmupPhase.LINUX_INSTALLING ||
            phase == BackendWarmupPhase.BOOTING_RUNTIME ||
            phase == BackendWarmupPhase.HANDSHAKING
}

internal data class ModelProbeOutcome(
    val ok: Boolean,
    val httpCode: Int = 0,
    val models: List<BackendModelInfo> = emptyList(),
    val error: String = ""
)

object OfficialBackendModels {
    const val CODEX_DEVICE_URL = "https://auth.openai.com/codex/device"
    private val ANSI_RX = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")

    fun stripAnsi(raw: String): String = ANSI_RX.replace(raw, "")

    fun parseCodexDeviceAuth(rawOutput: String): Pair<String, String>? {
        val clean = stripAnsi(rawOutput)
        val url = Regex("""https://[a-zA-Z0-9._/-]+openai\.com[^\s\)\]]*""", RegexOption.IGNORE_CASE)
            .find(clean)?.value ?: CODEX_DEVICE_URL
        val code = Regex("""\b([A-Z0-9]{4,5}-[A-Z0-9]{4,5})\b""").find(clean)?.groupValues?.getOrNull(1)
            ?: Regex("""(?:code|码)[:：\s]+([A-Z0-9-]{6,12})""", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.getOrNull(1)
            ?: return null
        return url to code
    }

    fun parseCodexModelsCache(jsonText: String): List<BackendModelInfo> {
        val doc = JsonCodec.parseOrNull(jsonText) as? Map<*, *> ?: return emptyList()
        return parseCodexModelItems(doc, defaultSource = "cli_cache")
    }

    fun parseCodexModelListResult(result: Map<*, *>): List<BackendModelInfo> =
        parseCodexModelItems(result, defaultSource = "account_live")

    private fun parseCodexModelItems(doc: Map<*, *>, defaultSource: String): List<BackendModelInfo> {
        val arr = (doc["data"] as? List<*>) ?: (doc["models"] as? List<*>) ?: return emptyList()
        val out = ArrayList<Pair<Boolean, BackendModelInfo>>()
        for (item in arr) {
            val m = item as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "slug")
                .ifBlank { HarnessCore.mapStr(m, "model") }
                .ifBlank { HarnessCore.mapStr(m, "id") }
            if (id.isBlank()) continue
            val vis = HarnessCore.mapStr(m, "visibility", "list").lowercase()
            if (vis == "hide" || vis == "hidden" || HarnessCore.mapBool(m, "hidden", false)) continue
            val name = HarnessCore.mapStr(m, "displayName")
                .ifBlank { HarnessCore.mapStr(m, "display_name") }
                .ifBlank { id }
            val ctxWin = HarnessCore.mapInt(m, "contextWindow", 0)
                .takeIf { it > 0 }
                ?: HarnessCore.mapInt(m, "context_window", 200_000)
            val rawEfforts = (m["supportedReasoningEfforts"] as? List<*>)
                ?: (m["supported_reasoning_levels"] as? List<*>)
                ?: (m["supported_efforts"] as? List<*>)
            val parsedEfforts = extractCanonicalEfforts(rawEfforts)
            val explicitlyNoReasoning = m.containsKey("supports_reasoning") && !HarnessCore.mapBool(m, "supports_reasoning", true) && parsedEfforts.isEmpty()
            val isDefault = HarnessCore.mapBool(m, "isDefault", false) || HarnessCore.mapBool(m, "is_default", false)
            out += isDefault to BackendModelInfo(
                id = id,
                displayName = name,
                contextWindow = ctxWin,
                supportsReasoning = !explicitlyNoReasoning,
                source = defaultSource,
                supportedEfforts = parsedEfforts
            )
        }
        return out
            .sortedByDescending { it.first }
            .map { it.second }
            .distinctBy { it.id }
    }

    fun parseCodexJsonlStreamLine(
        line: String,
        textOut: StringBuilder,
        reasoningOut: StringBuilder,
        steps: MutableList<ProcessStep>,
        turnId: String,
        sessionIdOut: OfficialBackendEngine.AtomicStringBox,
        errorOut: OfficialBackendEngine.AtomicStringBox? = null,
        usageOut: UsageAccumulator? = null,
        completedOut: OfficialBackendEngine.AtomicBooleanBox? = null
    ): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *> ?: return null
        val type = HarnessCore.mapStr(doc, "type").lowercase()
        when (type) {
            "error" -> {
                val errMsg = extractNestedErrorMessage(doc["error"])
                    .ifBlank { HarnessCore.mapStr(doc, "message") }
                // Ignore transient reconnect/transport fallback notices that Codex recovers from mid-turn.
                val isTransient = errMsg.startsWith("Reconnecting", ignoreCase = true) ||
                    errMsg.contains("Falling back from WebSockets", ignoreCase = true)
                if (errMsg.isNotBlank() && !isTransient && errorOut != null) {
                    errorOut.value = errMsg
                }
            }
            "turn.failed" -> {
                val errMsg = extractNestedErrorMessage(doc["error"])
                    .ifBlank { HarnessCore.mapStr(doc, "message") }
                if (errMsg.isNotBlank() && errorOut != null) errorOut.value = errMsg
                completedOut?.value = false
            }
            "turn.completed" -> {
                (doc["usage"] as? Map<*, *>)?.let { usageOut?.addFromMap(it) }
                // Turn explicitly completed cleanly; clear any earlier transient warning/error.
                if (errorOut != null) errorOut.value = ""
                completedOut?.value = true
                steps.replaceAll { if (!it.done) it.copy(done = true, ok = true) else it }
            }
            "thread.started" -> {
                val tid = HarnessCore.mapStr(doc, "thread_id")
                if (tid.isNotBlank()) sessionIdOut.value = tid
            }
            "item.started", "item.completed" -> {
                val item = doc["item"] as? Map<*, *> ?: return null
                val itType = HarnessCore.mapStr(item, "type").lowercase()
                val itId = HarnessCore.mapStr(item, "id").ifBlank { "cx_${steps.size + 1}" }
                when (itType) {
                    "agent_message" -> {
                        val txt = HarnessCore.mapStr(item, "text")
                        if (txt.isNotBlank() && type == "item.completed") {
                            if (textOut.isNotEmpty()) textOut.append("\n\n")
                            textOut.append(txt)
                            return txt
                        }
                    }
                    "reasoning" -> {
                        val r = HarnessCore.mapStr(item, "text")
                        if (r.isNotBlank() && type == "item.completed") {
                            if (reasoningOut.isNotEmpty()) reasoningOut.append("\n")
                            reasoningOut.append(r)
                        }
                    }
                    "command_execution" -> {
                        val cmd = HarnessCore.mapStr(item, "command")
                        val done = type == "item.completed"
                        val exit = (item["exit_code"] as? Number)?.toInt() ?: 0
                        val agg = HarnessCore.mapStr(item, "aggregated_output").take(160)
                        upsertStep(
                            steps,
                            ProcessStep(
                                id = "codex_$itId",
                                title = "Codex shell: ${cmd.take(40)}",
                                detail = agg.ifBlank { cmd },
                                toolName = "codex_shell",
                                done = done,
                                ok = !done || exit == 0,
                                turnId = turnId
                            )
                        )
                    }
                    "file_change" -> {
                        val changes = (item["changes"] as? List<*>)?.mapNotNull { c ->
                            (c as? Map<*, *>)?.let { cm -> HarnessCore.mapStr(cm, "path") }
                        }.orEmpty()
                        upsertStep(
                            steps,
                            ProcessStep(
                                id = "codex_fc_$itId",
                                title = "Codex files: ${changes.size}",
                                detail = changes.joinToString(", ").take(160),
                                toolName = "codex_files",
                                done = type == "item.completed",
                                ok = true,
                                turnId = turnId
                            )
                        )
                    }
                    "mcp_tool_call" -> {
                        val t = HarnessCore.mapStr(item, "tool").ifBlank { HarnessCore.mapStr(item, "name") }
                        upsertStep(
                            steps,
                            ProcessStep(
                                id = "codex_mcp_$itId",
                                title = "Codex MCP: $t",
                                detail = t,
                                toolName = "codex_mcp",
                                done = type == "item.completed",
                                ok = type != "item.completed" || HarnessCore.mapStr(item, "status") != "failed",
                                turnId = turnId
                            )
                        )
                    }
                }
            }
        }
        return null
    }

    class UsageAccumulator {
        var promptTokens: Int = 0
        var completionTokens: Int = 0
        var cachedTokens: Int = 0
        var totalTokens: Int = 0
        var reported: Boolean = false
        var turnStartedAtMs: Long = 0L
        var firstVisibleAtMs: Long = 0L
        var lastVisibleAtMs: Long = 0L
        var firstVisibleWasReasoning: Boolean = false

        fun markTurnStart(nowMs: Long = System.currentTimeMillis()) {
            turnStartedAtMs = nowMs
        }

        fun markFirstVisible(isReasoning: Boolean, nowMs: Long = System.currentTimeMillis()) {
            if (firstVisibleAtMs == 0L) {
                firstVisibleAtMs = nowMs
                firstVisibleWasReasoning = isReasoning
            }
            lastVisibleAtMs = nowMs
        }

        fun markVisibleActivity(nowMs: Long = System.currentTimeMillis()) {
            if (firstVisibleAtMs > 0L) lastVisibleAtMs = nowMs
        }

        fun addFromMap(u: Map<*, *>) {
            val inp = HarnessCore.mapInt(
                u,
                "inputTokens",
                HarnessCore.mapInt(u, "input_tokens", HarnessCore.mapInt(u, "prompt_tokens", 0))
            )
            val out = HarnessCore.mapInt(
                u,
                "outputTokens",
                HarnessCore.mapInt(u, "output_tokens", HarnessCore.mapInt(u, "completion_tokens", 0))
            )
            val cached = HarnessCore.mapInt(
                u,
                "cacheReadTokens",
                HarnessCore.mapInt(
                    u,
                    "cache_read_tokens",
                    HarnessCore.mapInt(u, "cached_input_tokens", HarnessCore.mapInt(u, "cached_tokens", 0))
                )
            )
            val tot = HarnessCore.mapInt(u, "totalTokens", HarnessCore.mapInt(u, "total_tokens", inp + out))
            if (inp > 0 || out > 0 || tot > 0) {
                promptTokens += inp
                completionTokens += out
                cachedTokens += cached
                totalTokens += if (tot > 0) tot else (inp + out)
                reported = true
            }
        }

        fun toLlmUsage(elapsedMs: Long): LlmUsage {
            val ttft = if (turnStartedAtMs > 0L && firstVisibleAtMs >= turnStartedAtMs) {
                (firstVisibleAtMs - turnStartedAtMs).coerceAtLeast(1L)
            } else 0L
            val gen = if (firstVisibleAtMs > 0L && lastVisibleAtMs >= firstVisibleAtMs) {
                (lastVisibleAtMs - firstVisibleAtMs).coerceAtLeast(0L)
            } else if (ttft > 0L && elapsedMs > ttft) {
                (elapsedMs - ttft).coerceAtLeast(0L)
            } else 0L
            return LlmUsage(
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                cachedTokens = cachedTokens,
                totalTokens = if (totalTokens > 0) totalTokens else (promptTokens + completionTokens),
                ttftMs = ttft,
                elapsedMs = elapsedMs,
                genMs = gen,
                contextPromptTokens = promptTokens,
                usageReported = reported
            )
        }
    }

    internal fun extractNestedErrorMessage(obj: Any?): String = when (obj) {
        is String -> obj.trim()
        is Map<*, *> -> {
            val direct = HarnessCore.mapStr(obj, "message").trim()
            if (direct.isNotBlank()) direct
            else extractNestedErrorMessage(obj["error"])
        }
        else -> ""
    }

    /**
     * Parses newline-delimited JSON events emitted by official `dsh --profile headless --json`:
     * `session`, `status`, `text`, `thinking`, `tool_call`, `tool_result`, `error`, `final`.
     */
    fun parseDshJsonlStreamLine(
        line: String,
        textOut: StringBuilder,
        reasoningOut: StringBuilder,
        steps: MutableList<ProcessStep>,
        turnId: String,
        sessionIdOut: OfficialBackendEngine.AtomicStringBox,
        errorOut: OfficialBackendEngine.AtomicStringBox,
        usageOut: UsageAccumulator? = null
    ): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *> ?: return null
        val type = HarnessCore.mapStr(doc, "type").lowercase()
        return when (type) {
            "session" -> {
                val sid = HarnessCore.mapStr(doc, "sessionId")
                    .ifBlank { HarnessCore.mapStr(doc, "session_id") }
                    .ifBlank { HarnessCore.mapStr(doc, "id") }
                if (sid.isNotBlank()) sessionIdOut.value = sid
                null
            }
            "status" -> {
                (doc["usage"] as? Map<*, *>)?.let { usageOut?.addFromMap(it) }
                val reason = doc["reason"] as? Map<*, *>
                val kind = HarnessCore.mapStr(reason, "kind").lowercase()
                if (kind.isNotBlank() && kind != "completed" && errorOut.value.isBlank()) {
                    val rMsg = extractNestedErrorMessage(reason?.get("error"))
                        .ifBlank { HarnessCore.mapStr(reason, "message") }
                    if (rMsg.isNotBlank()) errorOut.value = rMsg
                }
                null
            }
            "thinking" -> {
                val rawDelta = HarnessCore.mapStr(doc, "delta")
                if (rawDelta.isNotEmpty()) {
                    reasoningOut.append(rawDelta)
                } else {
                    val th = HarnessCore.mapStr(doc, "text")
                        .ifEmpty { HarnessCore.mapStr(doc, "thinking") }
                    if (th.isNotEmpty()) {
                        if (reasoningOut.isNotEmpty() && !reasoningOut.endsWith("\n")) reasoningOut.append("\n")
                        reasoningOut.append(th)
                    }
                }
                null
            }
            "text" -> {
                val txt = HarnessCore.mapStr(doc, "delta").ifEmpty { HarnessCore.mapStr(doc, "text") }
                if (txt.isNotEmpty()) {
                    textOut.append(txt)
                    txt
                } else null
            }
            "tool_call" -> {
                val name = HarnessCore.mapStr(doc, "name").ifBlank { HarnessCore.mapStr(doc, "tool", "tool") }
                val id = HarnessCore.mapStr(doc, "id").ifBlank { "dsh_tc_${steps.size + 1}" }
                val argsTxt = doc["arguments"]?.let { if (it is String) it else JsonCodec.write(it) }.orEmpty().take(160)
                upsertStep(
                    steps,
                    ProcessStep(
                        id = "dsh_$id",
                        title = "DSH: $name",
                        detail = argsTxt,
                        toolName = "dsh_$name",
                        done = false,
                        ok = true,
                        turnId = turnId
                    )
                )
                null
            }
            "tool_result" -> {
                val id = HarnessCore.mapStr(doc, "id").ifBlank { HarnessCore.mapStr(doc, "toolCallId") }
                val name = HarnessCore.mapStr(doc, "name").ifBlank { "tool" }
                val status = HarnessCore.mapStr(doc, "status", "completed").lowercase()
                val errObj = doc["error"]
                val ok = errObj == null && status != "failed" && status != "denied"
                val key = if (id.isNotBlank()) "dsh_$id" else (steps.lastOrNull { !it.done }?.id ?: "dsh_tr_${steps.size + 1}")
                val existing = steps.firstOrNull { it.id == key }
                upsertStep(
                    steps,
                    ProcessStep(
                        id = key,
                        title = existing?.title ?: "DSH: $name",
                        detail = HarnessCore.mapStr(doc, "output").ifBlank { existing?.detail.orEmpty() }.take(160),
                        toolName = existing?.toolName ?: "dsh_$name",
                        done = true,
                        ok = ok,
                        turnId = turnId
                    )
                )
                null
            }
            "error" -> {
                val msg = extractNestedErrorMessage(doc["error"])
                    .ifBlank { HarnessCore.mapStr(doc, "message") }
                if (msg.isNotBlank()) errorOut.value = msg
                null
            }
            "final" -> {
                val sid = HarnessCore.mapStr(doc, "sessionId")
                if (sid.isNotBlank()) sessionIdOut.value = sid
                (doc["usage"] as? Map<*, *>)?.let { usageOut?.addFromMap(it) }
                val answer = HarnessCore.mapStr(doc, "text").ifBlank { HarnessCore.mapStr(doc, "answer") }
                val reason = doc["reason"] as? Map<*, *>
                val kind = HarnessCore.mapStr(reason, "kind").lowercase()
                if (kind.isNotBlank() && kind != "completed" && errorOut.value.isBlank()) {
                    val rMsg = extractNestedErrorMessage(reason?.get("error"))
                        .ifBlank { HarnessCore.mapStr(reason, "message") }
                        .ifBlank { "DSH turn ended: $kind" }
                    errorOut.value = rMsg
                }
                steps.replaceAll { if (!it.done) it.copy(done = true, ok = errorOut.value.isBlank()) else it }
                if (answer.isNotBlank()) {
                    val cur = textOut.toString()
                    when {
                        cur.isEmpty() -> {
                            textOut.append(answer)
                            answer
                        }
                        answer.startsWith(cur) && answer.length > cur.length -> {
                            val tail = answer.substring(cur.length)
                            textOut.append(tail)
                            tail
                        }
                        else -> null
                    }
                } else null
            }
            else -> null
        }
    }

    private fun upsertStep(list: MutableList<ProcessStep>, st: ProcessStep) {
        val idx = list.indexOfFirst { it.id == st.id }
        if (idx >= 0) list[idx] = st else list.add(st)
    }

    fun parseAntigravityAuthUrl(rawOutput: String): String {
        val clean = stripAnsi(rawOutput)
        return Regex("""https://accounts\.google\.com/[^\s\)\]"']+""", RegexOption.IGNORE_CASE)
            .find(clean)?.value
            ?: Regex("""https://[a-zA-Z0-9._/-]*google[a-zA-Z0-9._/-]*auth[^\s\)\]"']*""", RegexOption.IGNORE_CASE)
                .find(clean)?.value
            ?: ""
    }

    fun parseAntigravityModelsOutput(rawOutput: String): List<BackendModelInfo> {
        val clean = stripAnsi(rawOutput)
        val found = ArrayList<BackendModelInfo>()
        val slugRx = Regex("""^[a-zA-Z0-9][a-zA-Z0-9._:/-]{1,80}$""")
        val glogRx = Regex("""^[IWEF]\d{4}\s+\d{2}:\d{2}:\d{2}\.""")
        clean.lines().forEach { line ->
            val rawLine = line.trim()
            if (rawLine.isBlank()) return@forEach
            val wasBulleted = rawLine.startsWith("- ") || rawLine.startsWith("* ") || rawLine.startsWith("• ")
            val t = rawLine.trimStart('-', '*', '•', ' ')
            if (
                t.isBlank() ||
                t.startsWith("ERROR:", true) ||
                t.startsWith("WARNING:", true) ||
                t.startsWith("Usage:", true) ||
                t.startsWith("Available", true) ||
                t.startsWith("Fetching", true) ||
                t.startsWith("Flags:", true) ||
                t.startsWith("Error:", true) ||
                t.startsWith("http://", true) ||
                t.startsWith("https://", true) ||
                glogRx.containsMatchIn(t)
            ) return@forEach

            // Official `agy models` outputs tab-separated `<model_id>\t<Display Name>` (or 2+ spaces).
            val tabParts = t.split('\t').map { it.trim() }.filter { it.isNotEmpty() }
            val cols = when {
                tabParts.size >= 2 -> tabParts
                else -> t.split(Regex("""\s{2,}""")).map { it.trim() }.filter { it.isNotEmpty() }
            }
            val idToken: String
            val displayLabel: String
            if (cols.size >= 2 && slugRx.matches(cols[0]) && cols[0].any { it.isLetter() } && !cols[0].endsWith(":")) {
                idToken = cols[0]
                displayLabel = cols[1].take(64)
            } else {
                // Single-column fallback (e.g. bulleted model IDs without tab descriptions)
                val firstTok = t.split(Regex("""\s+""")).firstOrNull().orEmpty()
                val looksLikeModelSlug = slugRx.matches(firstTok) &&
                    firstTok.any { it.isLetter() } &&
                    (wasBulleted || firstTok.contains('-') || firstTok.contains('_') || firstTok.contains('/')) &&
                    !firstTok.endsWith(":") &&
                    !firstTok.startsWith("--")
                if (!looksLikeModelSlug) return@forEach
                idToken = firstTok
                val rest = t.removePrefix(firstTok).trim().trimStart('-', ':', '—', ' ')
                displayLabel = rest.ifBlank { firstTok }.take(64)
            }
            val lowId = idToken.lowercase()
            val supportsReasoning = !lowId.endsWith("-none") && !lowId.endsWith("_none")
            found += BackendModelInfo(
                id = idToken,
                displayName = displayLabel,
                contextWindow = 1_000_000,
                supportsReasoning = supportsReasoning,
                source = "account_live"
            )
        }
        return foldEffortModelVariants(found.distinctBy { it.id })
    }

    private val EFFORT_ORDER = listOf("off", "none", "minimal", "low", "medium", "high", "xhigh", "max")
    private val ID_EFFORT_SUFFIX_RX = Regex("""^(.+?)[-_](none|off|minimal|low|medium|med|high|xhigh|max)$""", RegexOption.IGNORE_CASE)
    private val NAME_EFFORT_PAREN_RX = Regex("""^(.+?)\s*[\(\[（]\s*(none|off|minimal|low|medium|med|high|xhigh|max|无|关闭|极低|低|中|高|很高|极高)\s*[\)\]）]\s*$""", RegexOption.IGNORE_CASE)

    internal fun normalizeEffortKey(raw: String): String = when (raw.trim().lowercase()) {
        "none", "off", "无", "关闭" -> "off"
        "minimal", "极低" -> "minimal"
        "low", "低" -> "low"
        "medium", "med", "中" -> "medium"
        "high", "高" -> "high"
        "xhigh", "x-high", "very_high", "very-high", "很高" -> "xhigh"
        "max", "极高" -> "max"
        else -> ""
    }

    internal fun sortCanonicalEfforts(keys: Collection<String>): List<String> =
        keys.map { normalizeEffortKey(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedBy { EFFORT_ORDER.indexOf(it).let { idx -> if (idx >= 0) idx else 999 } }

    internal fun extractCanonicalEfforts(rawList: List<*>?): List<String> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val found = ArrayList<String>()
        for (item in rawList) {
            val s = when (item) {
                is String -> item
                is Map<*, *> -> HarnessCore.mapStr(item, "effort")
                    .ifBlank { HarnessCore.mapStr(item, "level") }
                    .ifBlank { HarnessCore.mapStr(item, "value") }
                    .ifBlank { HarnessCore.mapStr(item, "id") }
                else -> ""
            }
            val norm = normalizeEffortKey(s)
            if (norm.isNotEmpty()) found += norm
        }
        return sortCanonicalEfforts(found)
    }

    /**
     * Groups CLI model variants that differ only by trailing reasoning effort
     * (e.g. `gemini-2.5-pro-low` / `Gemini 2.5 Pro (Low)` + `gemini-2.5-pro-high` / `Gemini 2.5 Pro (High)`)
     * into a single clean model entry with `supportedEfforts` and `effortModelIds`.
     * Single standalone models ending in `-max` (e.g. `qwen-max`) are left untouched unless
     * they carry an explicit parenthetical effort label or share a base with siblings.
     */
    fun foldEffortModelVariants(models: List<BackendModelInfo>): List<BackendModelInfo> {
        if (models.size < 2 && models.none { NAME_EFFORT_PAREN_RX.containsMatchIn(it.displayName.trim()) }) {
            return models
        }
        data class ParsedVariant(
            val model: BackendModelInfo,
            val baseId: String,
            val baseName: String,
            val effort: String,
            val fromParen: Boolean
        )
        val parsed = models.map { m ->
            if (m.effortModelIds.isNotEmpty()) {
                ParsedVariant(m, m.id, m.displayName, "", false)
            } else {
                val nmMatch = NAME_EFFORT_PAREN_RX.find(m.displayName.trim())
                val idMatch = ID_EFFORT_SUFFIX_RX.find(m.id.trim())
                val idEff = idMatch?.groupValues?.getOrNull(2)?.let(::normalizeEffortKey).orEmpty()
                val nmEff = nmMatch?.groupValues?.getOrNull(2)?.let(::normalizeEffortKey).orEmpty()
                val eff = nmEff.ifBlank { idEff }
                if (eff.isNotEmpty()) {
                    val bId = if (idMatch != null && idEff == eff) idMatch.groupValues[1].trimEnd('-', '_') else m.id
                    val bName = if (nmMatch != null && nmEff == eff) nmMatch.groupValues[1].trim() else m.displayName
                    ParsedVariant(m, bId, bName, eff, nmMatch != null)
                } else {
                    ParsedVariant(m, m.id, m.displayName, "", false)
                }
            }
        }
        val groupCounts = parsed.groupingBy { it.baseId.lowercase() }.eachCount()
        val orderedKeys = LinkedHashSet<String>()
        val buckets = LinkedHashMap<String, MutableList<ParsedVariant>>()
        for (pv in parsed) {
            val gKey = pv.baseId.lowercase()
            val shouldGroup = pv.effort.isNotEmpty() && ((groupCounts[gKey] ?: 0) >= 2 || pv.fromParen)
            val finalKey = if (shouldGroup) gKey else "__solo__${pv.model.id}"
            orderedKeys.add(finalKey)
            buckets.getOrPut(finalKey) { ArrayList() }.add(pv)
        }
        val out = ArrayList<BackendModelInfo>(orderedKeys.size)
        for (k in orderedKeys) {
            val bucket = buckets[k] ?: continue
            if (k.startsWith("__solo__") || bucket.all { it.effort.isEmpty() }) {
                bucket.forEach { out += it.model }
                continue
            }
            val effMap = LinkedHashMap<String, String>()
            var baseModel: BackendModelInfo? = null
            var cleanName = ""
            var maxCtx = 0
            var src = bucket.first().model.source
            for (pv in bucket) {
                if (pv.model.contextWindow > maxCtx) maxCtx = pv.model.contextWindow
                if (pv.effort.isEmpty()) {
                    baseModel = pv.model
                    if (cleanName.isBlank()) cleanName = pv.model.displayName
                } else {
                    effMap[pv.effort] = pv.model.id
                    if (cleanName.isBlank()) cleanName = pv.baseName
                }
                if (pv.model.source == "account_live") src = "account_live"
            }
            val sortedEffs = sortCanonicalEfforts(effMap.keys)
            val canonicalId = baseModel?.id ?: bucket.first().baseId.ifBlank { bucket.first().model.id }
            out += BackendModelInfo(
                id = canonicalId,
                displayName = cleanName.ifBlank { canonicalId },
                contextWindow = maxCtx.coerceAtLeast(128_000),
                supportsReasoning = sortedEffs.any { it != "off" } || sortedEffs.isEmpty(),
                source = src,
                supportedEfforts = sortedEffs,
                effortModelIds = sortedEffs.mapNotNull { e -> effMap[e]?.let { e to it } }.toMap()
            )
        }
        return out.distinctBy { it.id }
    }

    /**
     * Resolves the concrete CLI model ID and `--effort` flag for a logical model + requested effort.
     * When the logical model folds `agy` variants (`effortModelIds`), returns the exact variant ID
     * and clears `--effort` so CLI flags never conflict with the variant slug.
     */
    fun resolveEffectiveModelAndEffort(
        state: BackendClientState,
        modelId: String,
        requestedEffort: String
    ): Pair<String, String> {
        val logicalId = modelId.ifBlank { state.selectedModelId }
        val bm = state.models.firstOrNull { it.id == logicalId }
            ?: state.models.firstOrNull { it.effortModelIds.values.contains(logicalId) }
        val normReq = normalizeEffortKey(requestedEffort)
        if (bm != null && bm.effortModelIds.isNotEmpty()) {
            val exact = if (normReq.isNotEmpty()) bm.effortModelIds[normReq] else null
            if (!exact.isNullOrBlank()) return exact to ""
            val fallbackOrder = listOf("medium", "high", "low", "xhigh", "minimal", "max", "off")
            val picked = fallbackOrder.firstNotNullOfOrNull { bm.effortModelIds[it] }
                ?: bm.effortModelIds.values.first()
            return picked to ""
        }
        return logicalId to if (requestedEffort.trim().isEmpty()) "" else normReq
    }

    /**
     * Tracks cumulative per-step snapshots from `agy --output-format stream-json` (`step_update`)
     * so repeated updates for the same `step_index` only append new deltas without duplicating text.
     */
    class AgyStreamState {
        val lastResponseByStep = HashMap<Int, String>()
        val lastThinkingByStep = HashMap<Int, String>()
        var sawTextDelta: Boolean = false
        var completedCleanly: Boolean = false

        fun resetForRetry() {
            lastResponseByStep.clear()
            lastThinkingByStep.clear()
            sawTextDelta = false
            completedCleanly = false
        }
    }

    private fun appendIncrementalSnapshot(
        target: StringBuilder,
        prevSnapshot: String,
        nextSnapshot: String
    ): String? {
        if (nextSnapshot.isBlank()) return null
        val delta = when {
            prevSnapshot.isEmpty() -> nextSnapshot
            nextSnapshot == prevSnapshot -> ""
            nextSnapshot.startsWith(prevSnapshot) -> nextSnapshot.substring(prevSnapshot.length)
            else -> nextSnapshot
        }
        if (delta.isEmpty()) return null
        if (target.isNotEmpty() && prevSnapshot.isEmpty() && !target.endsWith("\n")) {
            target.append("\n")
        }
        target.append(delta)
        return delta
    }

    fun parseUnifiedStreamJsonLine(
        line: String,
        textOut: StringBuilder,
        reasoningOut: StringBuilder,
        steps: MutableList<ProcessStep>,
        turnId: String,
        backendTag: String,
        sessionIdOut: OfficialBackendEngine.AtomicStringBox? = null,
        errorOut: OfficialBackendEngine.AtomicStringBox? = null,
        usageOut: UsageAccumulator? = null,
        agyState: AgyStreamState? = null
    ): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *> ?: return null
        val convId = HarnessCore.mapStr(doc, "conversation_id").ifBlank { HarnessCore.mapStr(doc, "session_id") }
        if (convId.isNotBlank() && sessionIdOut != null) sessionIdOut.value = convId

        // Antigravity CLI (v1.6+) uses `"event"` (`init`, `text_delta`, `thinking_delta`, `step_update`, `result`, `error`),
        // whereas legacy stream-json uses `"type"`. Support both schemas seamlessly.
        val eventKind = HarnessCore.mapStr(doc, "event").lowercase()
        val type = eventKind.ifBlank { HarnessCore.mapStr(doc, "type").lowercase() }
        var emitted: String? = null
        when (type) {
            "init" -> {
                // Metadata-only event (`init: {model, cwd, tools}`) — never surface as reply text.
                return null
            }
            "text_delta" -> {
                val td = when (val raw = doc["text_delta"]) {
                    is String -> raw
                    is Map<*, *> -> HarnessCore.mapStr(raw, "text").ifEmpty { HarnessCore.mapStr(raw, "delta") }
                    else -> ""
                }.ifEmpty { HarnessCore.mapStr(doc, "delta").ifEmpty { HarnessCore.mapStr(doc, "text") } }
                if (td.isNotEmpty()) {
                    agyState?.sawTextDelta = true
                    textOut.append(td)
                    emitted = td
                }
            }
            "thinking_delta", "thought_delta" -> {
                val th = when (val raw = doc["thinking_delta"] ?: doc["thought_delta"]) {
                    is String -> raw
                    is Map<*, *> -> HarnessCore.mapStr(raw, "thinking").ifEmpty { HarnessCore.mapStr(raw, "text").ifEmpty { HarnessCore.mapStr(raw, "delta") } }
                    else -> ""
                }.ifEmpty { HarnessCore.mapStr(doc, "thinking").ifEmpty { HarnessCore.mapStr(doc, "delta") } }
                if (th.isNotEmpty()) {
                    reasoningOut.append(th)
                }
            }
            "step_update", "step" -> {
                val su = (doc["step_update"] as? Map<*, *>) ?: (doc["step"] as? Map<*, *>) ?: doc
                val stepIdx = HarnessCore.mapInt(su, "step_index", steps.size + 1)
                val status = HarnessCore.mapStr(su, "status")
                    .ifBlank { HarnessCore.mapStr(su, "state") }
                    .lowercase()
                val stepErr = extractNestedErrorMessage(su["error"])
                val isDone = status in setOf("done", "completed", "complete", "success", "succeeded", "error", "failed", "cancelled", "canceled")
                val isErr = stepErr.isNotBlank() || status in setOf("error", "failed")
                (su["usage"] as? Map<*, *>)?.let { usageOut?.addFromMap(it) }

                val thoughtDelta = HarnessCore.mapStr(su, "thinking_delta").ifEmpty { HarnessCore.mapStr(su, "thought_delta") }
                if (thoughtDelta.isNotEmpty()) {
                    reasoningOut.append(thoughtDelta)
                }
                val thought = HarnessCore.mapStr(su, "thinking").ifBlank { HarnessCore.mapStr(su, "thought") }
                if (thought.isNotBlank()) {
                    val prev = agyState?.lastThinkingByStep?.get(stepIdx).orEmpty()
                    if (thought != prev) {
                        appendIncrementalSnapshot(reasoningOut, prev, thought)
                        agyState?.lastThinkingByStep?.put(stepIdx, thought)
                    }
                }

                val inlineDelta = when (val raw = su["text_delta"] ?: su["response_delta"] ?: su["delta"]) {
                    is String -> raw
                    is Map<*, *> -> HarnessCore.mapStr(raw, "text").ifEmpty { HarnessCore.mapStr(raw, "delta") }
                    else -> ""
                }
                if (inlineDelta.isNotEmpty()) {
                    agyState?.sawTextDelta = true
                    textOut.append(inlineDelta)
                    emitted = inlineDelta
                }

                val toolName = HarnessCore.mapStr(su, "tool_name").ifBlank { HarnessCore.mapStr(su, "name") }
                val stepType = HarnessCore.mapStr(su, "step_type").ifBlank { HarnessCore.mapStr(su, "kind") }
                val toolCalls = su["tool_calls"] as? List<*>
                if (toolName.isNotBlank()) {
                    val detail = HarnessCore.mapStr(su, "summary")
                        .ifBlank { HarnessCore.mapStr(su, "detail") }
                        .ifBlank { stepErr }
                        .ifBlank { su["input"]?.let { if (it is String) it else JsonCodec.write(it) }.orEmpty() }
                        .take(160)
                    upsertStep(
                        steps,
                        ProcessStep(
                            id = "${backendTag}_step_$stepIdx",
                            title = "$backendTag: $toolName",
                            detail = detail,
                            toolName = "${backendTag}_$toolName",
                            done = isDone,
                            ok = !isErr,
                            turnId = turnId
                        )
                    )
                } else if (!toolCalls.isNullOrEmpty()) {
                    toolCalls.forEachIndexed { i, tc ->
                        val tm = tc as? Map<*, *> ?: return@forEachIndexed
                        val tn = HarnessCore.mapStr(tm, "name").ifBlank { HarnessCore.mapStr(tm, "tool_name", "tool") }
                        val tid = HarnessCore.mapStr(tm, "id").ifBlank { HarnessCore.mapStr(tm, "call_id") }
                            .ifBlank { "${backendTag}_tc_${stepIdx}_$i" }
                        val argsStr = (tm["arguments"] ?: tm["input"])?.let { if (it is String) it else JsonCodec.write(it) }.orEmpty().take(160)
                        upsertStep(
                            steps,
                            ProcessStep(
                                id = tid,
                                title = "$backendTag: $tn",
                                detail = argsStr,
                                toolName = "${backendTag}_$tn",
                                done = isDone,
                                ok = !isErr,
                                turnId = turnId
                            )
                        )
                    }
                } else if (stepType.isNotBlank() && !stepType.contains("planner", true) && !stepType.contains("user", true) && !stepType.contains("response", true)) {
                    val summary = HarnessCore.mapStr(su, "summary").ifBlank { HarnessCore.mapStr(su, "detail") }.take(160)
                    if (summary.isNotBlank()) {
                        upsertStep(
                            steps,
                            ProcessStep(
                                id = "${backendTag}_step_$stepIdx",
                                title = "$backendTag: $stepType",
                                detail = summary,
                                toolName = "${backendTag}_$stepType",
                                done = isDone,
                                ok = !isErr,
                                turnId = turnId
                            )
                        )
                    }
                }

                // Stream text from step_update only when `text_delta` hasn't already streamed it
                val resp = HarnessCore.mapStr(su, "response")
                    .ifBlank { HarnessCore.mapStr(su, "text") }
                    .ifBlank { (su["content"] as? String).orEmpty() }
                if (resp.isNotBlank() && agyState?.sawTextDelta != true) {
                    val prev = agyState?.lastResponseByStep?.get(stepIdx).orEmpty()
                    if (resp != prev) {
                        val delta = appendIncrementalSnapshot(textOut, prev, resp)
                        agyState?.lastResponseByStep?.put(stepIdx, resp)
                        if (delta != null) emitted = delta
                    }
                }
                if (stepErr.isNotBlank() && errorOut != null && errorOut.value.isBlank()) {
                    errorOut.value = stepErr
                }
            }
            "error" -> {
                val msg = extractNestedErrorMessage(doc["error"])
                    .ifBlank { HarnessCore.mapStr(doc, "message") }
                    .ifBlank { HarnessCore.mapStr(doc, "detail") }
                    .ifBlank { HarnessCore.mapStr(doc, "text") }
                    .ifBlank { "Antigravity stream error" }
                agyState?.completedCleanly = false
                if (errorOut != null) {
                    errorOut.value = msg
                }
            }
            "assistant", "message" -> {
                val msgObj = (doc["message"] as? Map<*, *>) ?: doc
                val content = msgObj["content"]
                if (content is List<*>) {
                    for (blk in content) {
                        val bm = blk as? Map<*, *> ?: continue
                        val bt = HarnessCore.mapStr(bm, "type").lowercase()
                        if (bt == "text") {
                            val t = HarnessCore.mapStr(bm, "text")
                            if (t.isNotBlank()) {
                                if (textOut.isNotEmpty() && !textOut.endsWith("\n")) textOut.append("\n")
                                textOut.append(t)
                                emitted = (emitted.orEmpty() + t)
                            }
                        } else if (bt == "thinking" || bt == "thought") {
                            val th = HarnessCore.mapStr(bm, "thinking").ifBlank { HarnessCore.mapStr(bm, "text") }
                            if (th.isNotBlank()) {
                                if (reasoningOut.isNotEmpty()) reasoningOut.append("\n")
                                reasoningOut.append(th)
                            }
                        } else if (bt == "tool_use") {
                            val toolName = HarnessCore.mapStr(bm, "name").ifBlank { "tool" }
                            val id = HarnessCore.mapStr(bm, "id").ifBlank { "${backendTag}_${steps.size + 1}" }
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = id,
                                    title = "$backendTag: $toolName",
                                    detail = JsonCodec.write(bm["input"] ?: emptyMap<String, Any>()).take(160),
                                    toolName = "${backendTag}_$toolName",
                                    done = false,
                                    ok = true,
                                    turnId = turnId
                                )
                            )
                        }
                    }
                } else {
                    val txt = HarnessCore.mapStr(msgObj, "text").ifBlank { HarnessCore.mapStr(doc, "text") }
                    if (txt.isNotBlank()) {
                        if (textOut.isNotEmpty()) textOut.append("\n")
                        textOut.append(txt)
                        emitted = txt
                    }
                }
            }
            "content_block_delta", "delta", "message_delta", "response_delta", "content_delta" -> {
                val dObj = (doc["delta"] as? Map<*, *>) ?: doc
                val deltaType = HarnessCore.mapStr(dObj, "type").lowercase()
                val txt = if (deltaType == "input_json_delta") "" else when (val raw = dObj["text"] ?: dObj["text_delta"] ?: dObj["delta"]) {
                    is String -> raw
                    is Map<*, *> -> HarnessCore.mapStr(raw, "text").ifEmpty { HarnessCore.mapStr(raw, "delta") }
                    else -> ""
                }
                val thought = HarnessCore.mapStr(dObj, "thinking").ifEmpty { HarnessCore.mapStr(dObj, "thinking_delta") }
                if (thought.isNotEmpty()) reasoningOut.append(thought)
                if (txt.isNotEmpty()) {
                    agyState?.sawTextDelta = true
                    textOut.append(txt)
                    emitted = txt
                }
            }
            "result", "final" -> {
                val resObj = doc["result"] as? Map<*, *>
                if (resObj != null) {
                    val resConvId = HarnessCore.mapStr(resObj, "conversation_id")
                    if (resConvId.isNotBlank() && sessionIdOut != null) sessionIdOut.value = resConvId
                    (resObj["usage"] as? Map<*, *>)?.let { usageOut?.addFromMap(it) }
                    val resThinking = HarnessCore.mapStr(resObj, "thinking").ifBlank { HarnessCore.mapStr(resObj, "thought") }
                    if (resThinking.isNotBlank() && reasoningOut.isEmpty()) {
                        reasoningOut.append(resThinking)
                    }
                    val resErr = extractNestedErrorMessage(resObj["error"])
                    val resStatus = HarnessCore.mapStr(resObj, "status").lowercase()
                    val finishedReason = HarnessCore.mapStr(resObj, "finished_reason").lowercase()
                    val isErr = HarnessCore.mapBool(resObj, "is_error", false) ||
                        HarnessCore.mapBool(doc, "is_error", false) ||
                        resErr.isNotBlank() ||
                        resStatus in setOf("error", "failed") ||
                        finishedReason in setOf("error", "failed")
                    if (isErr) {
                        if (errorOut != null) errorOut.value = resErr.ifBlank { "Antigravity returned error result ($resStatus)" }
                        agyState?.completedCleanly = false
                    } else {
                        if (errorOut != null) errorOut.value = ""
                        agyState?.completedCleanly = true
                    }
                    val resTxt = HarnessCore.mapStr(resObj, "response")
                        .ifBlank { HarnessCore.mapStr(resObj, "text") }
                        .ifBlank { HarnessCore.mapStr(resObj, "answer") }
                        .ifBlank { HarnessCore.mapStr(resObj, "output") }
                        .ifBlank {
                            resObj["structured_output"]?.let { so ->
                                if (so is String) so else JsonCodec.write(so)
                            }.orEmpty()
                        }
                    if (resTxt.isNotBlank()) {
                        val cur = textOut.toString()
                        when {
                            cur.isEmpty() -> {
                                textOut.append(resTxt)
                                emitted = resTxt
                            }
                            resTxt.startsWith(cur) && resTxt.length > cur.length -> {
                                val tail = resTxt.substring(cur.length)
                                textOut.append(tail)
                                emitted = tail
                            }
                        }
                    }
                    steps.replaceAll { if (!it.done) it.copy(done = true, ok = !isErr) else it }
                } else {
                    (doc["usage"] as? Map<*, *>)?.let { usageOut?.addFromMap(it) }
                    val docErr = extractNestedErrorMessage(doc["error"])
                    val isErr = HarnessCore.mapBool(doc, "is_error", false) || docErr.isNotBlank()
                    val resTxt = HarnessCore.mapStr(doc, "result").ifBlank { HarnessCore.mapStr(doc, "response") }
                    if (isErr) {
                        if (errorOut != null) {
                            errorOut.value = docErr.ifBlank { resTxt }.ifBlank { "Antigravity returned error result" }
                        }
                        agyState?.completedCleanly = false
                    } else {
                        if (resTxt.isNotBlank() && textOut.isEmpty()) {
                            textOut.append(resTxt)
                            emitted = resTxt
                        }
                        if (errorOut != null) errorOut.value = ""
                        agyState?.completedCleanly = true
                    }
                    steps.replaceAll { if (!it.done) it.copy(done = true, ok = !isErr) else it }
                }
            }
        }
        return emitted
    }

    internal fun sanitizeFallbackRawCliOutput(raw: String): String {
        val clean = stripAnsi(raw).trim()
        if (clean.isEmpty()) return ""
        val kept = ArrayList<String>()
        for (ln in clean.lines()) {
            val t = ln.trim()
            if (t.isEmpty()) continue
            // Never dump NDJSON protocol frames or known benign Android/PRoot CLI startup warnings into chat bubbles.
            if (t.startsWith("{") && t.endsWith("}")) {
                val parsed = JsonCodec.parseOrNull(t) as? Map<*, *>
                if (parsed != null && (parsed.containsKey("event") || parsed.containsKey("type") || parsed.containsKey("conversation_id"))) {
                    continue
                }
            }
            if (t.startsWith("warning: --mode auto is not available", ignoreCase = true)) continue
            if (t.startsWith("WARNING: proceeding, even though we could not create PATH aliases", ignoreCase = true)) continue
            if (t.startsWith("ERROR: logging before google.Init:", ignoreCase = true)) continue
            kept += ln
        }
        return kept.joinToString("\n").trim()
    }

    private fun extractParenModelFromStepTitle(title: String): String {
        val m = Regex("""\(([^()]{2,80})\)\s*$""").find(title.trim())?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return if (m.equals("auto", true) || m.equals("default", true)) "" else m
    }

    /**
     * Resolves the immutable `(backendId, modelLabel)` for a rendered assistant [com.dra.app.data.local.ChatMessage].
     * New messages carry explicit `backendId`/`modelLabel`; legacy messages saved before per-message tracking
     * infer their original backend from persisted [ProcessStep] metadata (falling back to [OfficialBackendId.DRAWORK])
     * so switching the session's active backend NEVER rewrites older bubbles' icons.
     */
    fun resolveMessageBackendAndModel(
        backendId: String,
        modelLabel: String,
        steps: List<ProcessStep> = emptyList(),
        msgId: String = "",
        content: String = ""
    ): Pair<OfficialBackendId, String> {
        val cleanBid = backendId.trim().lowercase()
        if (cleanBid.isNotBlank()) {
            return OfficialBackendId.fromWireId(cleanBid) to modelLabel.trim()
        }
        for (step in steps) {
            val tn = step.toolName.lowercase()
            val sid = step.id.lowercase()
            val inferred = when {
                tn == "backend:codex" || tn.startsWith("codex_") || sid.startsWith("codex_") || sid.startsWith("bridge_codex_") ->
                    OfficialBackendId.CODEX
                tn == "backend:dsh" || tn.startsWith("dsh_") || sid.startsWith("dsh_") || sid.startsWith("bridge_dsh_") ->
                    OfficialBackendId.DSH
                tn == "backend:agy" || tn.startsWith("agy_") || sid.startsWith("agy_") || sid.startsWith("bridge_agy_") ->
                    OfficialBackendId.ANTIGRAVITY
                else -> null
            }
            if (inferred != null) {
                return inferred to modelLabel.trim().ifBlank { extractParenModelFromStepTitle(step.title) }
            }
        }
        if (msgId.startsWith("auth_")) {
            val inferred = when {
                content.contains("Codex", ignoreCase = true) -> OfficialBackendId.CODEX
                content.contains("DeepSeek DSH", ignoreCase = true) -> OfficialBackendId.DSH
                content.contains("Antigravity", ignoreCase = true) -> OfficialBackendId.ANTIGRAVITY
                else -> OfficialBackendId.DRAWORK
            }
            return inferred to modelLabel.trim()
        }
        return OfficialBackendId.DRAWORK to modelLabel.trim()
    }

    fun extractBridgePayloadError(parsed: Map<*, *>?): String? {
        if (parsed == null) return null
        val okRaw = parsed["ok"]
        val explicitlyNotOk = (okRaw is Boolean && !okRaw) ||
            (okRaw is String && okRaw.equals("false", ignoreCase = true))
        val errObj = parsed["error"]
        val errStr = when (errObj) {
            is String -> errObj.trim()
            is Map<*, *> -> HarnessCore.mapStr(errObj, "message").ifBlank { JsonCodec.write(errObj) }.trim()
            null -> ""
            else -> errObj.toString().trim()
        }
        if (errStr.isNotBlank()) return errStr
        if (explicitlyNotOk) {
            val msg = HarnessCore.mapStr(parsed, "message").ifBlank { HarnessCore.mapStr(parsed, "detail") }.trim()
            return msg.ifBlank { "Bridge returned ok=false" }
        }
        return null
    }

    fun emitReasoningIncrement(
        reasonSb: StringBuilder,
        prevLen: Int,
        onReasoningDelta: (String) -> Unit
    ): Int {
        val curLen = reasonSb.length
        if (curLen > prevLen) {
            onReasoningDelta(reasonSb.substring(prevLen, curLen))
        }
        return curLen
    }

    fun finalizeCliTurnResult(
        backendLabel: String,
        rc: Int,
        parsedText: String,
        rawOut: String,
        reasoning: String,
        steps: List<ProcessStep>,
        changedPublic: List<String>,
        elapsedMs: Long,
        sessionIdHint: String = "",
        explicitError: String = "",
        usage: LlmUsage = LlmUsage(elapsedMs = elapsedMs),
        protocolCompletedCleanly: Boolean = false
    ): BackendTurnResult {
        val cleanParsed = parsedText.trim()
        val cleanRaw = stripAnsi(rawOut).trim()
        val sanitizedFallback = sanitizeFallbackRawCliOutput(rawOut)
        // Fail-closed: non-zero exit code or explicit error MUST never report ok = true (even if partial text exists).
        val succeeded = rc == 0 && explicitError.isBlank()
        val finalizedSteps = steps.map { if (!it.done) it.copy(done = true, ok = succeeded) else it }
        if (rc == -3) {
            return BackendTurnResult(
                ok = false,
                content = cleanParsed,
                reasoning = reasoning,
                steps = finalizedSteps,
                error = "Cancelled",
                sessionIdHint = sessionIdHint,
                changedPublicPaths = changedPublic,
                elapsedMs = elapsedMs,
                cancelled = true,
                usage = usage
            )
        }
        if (succeeded) {
            return BackendTurnResult(
                ok = true,
                content = cleanParsed.ifBlank { sanitizedFallback },
                reasoning = reasoning,
                steps = finalizedSteps,
                error = "",
                sessionIdHint = sessionIdHint,
                changedPublicPaths = changedPublic,
                elapsedMs = elapsedMs,
                usage = usage
            )
        }
        val errSnippet = explicitError.ifBlank { sanitizedFallback.ifBlank { cleanRaw }.take(260).ifBlank { "exit code $rc" } }
        return BackendTurnResult(
            ok = false,
            content = cleanParsed,
            reasoning = reasoning,
            steps = finalizedSteps,
            error = "$backendLabel failed (rc=$rc): $errSnippet",
            sessionIdHint = sessionIdHint,
            changedPublicPaths = changedPublic,
            elapsedMs = elapsedMs,
            usage = usage
        )
    }

    fun parseStatesPayload(m: Map<String, Any?>): Map<OfficialBackendId, BackendClientState> {
        val out = LinkedHashMap<OfficialBackendId, BackendClientState>()
        for (id in listOf(
            OfficialBackendId.CODEX,
            OfficialBackendId.DSH,
            OfficialBackendId.ANTIGRAVITY
        )) {
            val bm = m[id.wireId] as? Map<*, *> ?: continue
            val rawModels = (bm["models"] as? List<*>)?.mapNotNull { rm ->
                val mm = rm as? Map<*, *> ?: return@mapNotNull null
                val mid = HarnessCore.mapStr(mm, "id")
                if (mid.isBlank()) return@mapNotNull null
                val effList = extractCanonicalEfforts(mm["supportedEfforts"] as? List<*>)
                val effMapRaw = mm["effortModelIds"] as? Map<*, *>
                val effMap = LinkedHashMap<String, String>()
                effMapRaw?.forEach { (k, v) ->
                    val ek = normalizeEffortKey(k?.toString().orEmpty())
                    val ev = v?.toString()?.trim().orEmpty()
                    if (ek.isNotEmpty() && ev.isNotEmpty()) effMap[ek] = ev
                }
                val rawSupports = HarnessCore.mapBool(mm, "supportsReasoning", true)
                val normLow = mid.lowercase()
                val explicitOff = normLow.endsWith("-none") || normLow.endsWith("_none")
                val effectiveSupports = if (effList.isNotEmpty() || effMap.isNotEmpty()) true
                else if (id == OfficialBackendId.DSH && !explicitOff) true
                else rawSupports
                BackendModelInfo(
                    id = mid,
                    displayName = HarnessCore.mapStr(mm, "displayName", mid),
                    contextWindow = HarnessCore.mapInt(mm, "contextWindow", 128_000),
                    supportsReasoning = effectiveSupports,
                    source = HarnessCore.mapStr(mm, "source", "account"),
                    supportedEfforts = effList,
                    effortModelIds = effMap
                )
            }.orEmpty()
            val models = if (id == OfficialBackendId.ANTIGRAVITY) foldEffortModelVariants(rawModels) else rawModels
            out[id] = BackendClientState(
                id = id,
                installed = HarnessCore.mapBool(bm, "installed", false),
                version = HarnessCore.mapStr(bm, "version"),
                binOrPkgPath = HarnessCore.mapStr(bm, "binOrPkgPath"),
                packagedBuiltin = HarnessCore.mapBool(bm, "packagedBuiltin", false),
                authMode = HarnessCore.mapStr(bm, "authMode", "none"),
                signedIn = HarnessCore.mapBool(bm, "signedIn", false),
                accountLabel = HarnessCore.mapStr(bm, "accountLabel"),
                quotaSummary = HarnessCore.mapStr(bm, "quotaSummary"),
                quotaPlan = HarnessCore.mapStr(bm, "quotaPlan"),
                quota5hLeftPct = HarnessCore.mapInt(bm, "quota5hLeftPct", -1),
                quota5hReset = HarnessCore.mapStr(bm, "quota5hReset"),
                quota7dLeftPct = HarnessCore.mapInt(bm, "quota7dLeftPct", -1),
                quota7dReset = HarnessCore.mapStr(bm, "quota7dReset"),
                models = models,
                selectedModelId = HarnessCore.mapStr(bm, "selectedModelId"),
                desktopHostUrl = HarnessCore.mapStr(bm, "desktopHostUrl"),
                deviceAuthUrl = "",
                deviceAuthCode = "",
                lastSyncedAt = (bm["lastSyncedAt"] as? Number)?.toLong() ?: 0L,
                lastError = HarnessCore.mapStr(bm, "lastError")
            )
        }
        return out
    }

    fun serializeStatesPayload(states: Map<OfficialBackendId, BackendClientState>): String {
        val payload = linkedMapOf<String, Any?>()
        for ((id, st) in states) {
            payload[id.wireId] = linkedMapOf(
                "installed" to st.installed,
                "version" to st.version,
                "binOrPkgPath" to st.binOrPkgPath,
                "packagedBuiltin" to st.packagedBuiltin,
                "authMode" to st.authMode,
                "signedIn" to st.signedIn,
                "accountLabel" to st.accountLabel,
                "quotaSummary" to st.quotaSummary,
                "quotaPlan" to st.quotaPlan,
                "quota5hLeftPct" to st.quota5hLeftPct,
                "quota5hReset" to st.quota5hReset,
                "quota7dLeftPct" to st.quota7dLeftPct,
                "quota7dReset" to st.quota7dReset,
                "selectedModelId" to st.selectedModelId,
                "desktopHostUrl" to st.desktopHostUrl,
                "deviceAuthUrl" to "",
                "deviceAuthCode" to "",
                "lastSyncedAt" to st.lastSyncedAt,
                "lastError" to st.lastError,
                "models" to st.models.map { mm ->
                    linkedMapOf(
                        "id" to mm.id,
                        "displayName" to mm.displayName,
                        "contextWindow" to mm.contextWindow,
                        "supportsReasoning" to mm.supportsReasoning,
                        "source" to mm.source,
                        "supportedEfforts" to mm.supportedEfforts,
                        "effortModelIds" to mm.effortModelIds
                    )
                }
            )
        }
        return JsonCodec.write(payload)
    }

    /** Formats a Unix epoch (sec or ms) or ISO-8601 reset timestamp into compact countdown (`2h14m`, `3d5h`). */
    fun formatResetCountdown(raw: Any?, nowMs: Long = System.currentTimeMillis()): String {
        val targetMs: Long = when (raw) {
            is Number -> {
                val v = raw.toLong()
                when {
                    v <= 0L -> return ""
                    v < 10_000_000_000L -> v * 1000L
                    else -> v
                }
            }
            is String -> {
                val s = raw.trim()
                if (s.isEmpty()) return ""
                s.toLongOrNull()?.let { num ->
                    return formatResetCountdown(num, nowMs)
                }
                if (Regex("""^\d+[dhm](\s*\d+[hm])?$""", RegexOption.IGNORE_CASE).matches(s)) {
                    return s.lowercase().replace(" ", "")
                }
                runCatching { java.time.Instant.parse(s).toEpochMilli() }
                    .recoverCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }
                    .getOrDefault(0L)
            }
            else -> return ""
        }
        val diffMin = ((targetMs - nowMs) / 60_000L)
        if (diffMin <= 0L) return ""
        val days = diffMin / (60L * 24L)
        val hrs = (diffMin % (60L * 24L)) / 60L
        val mins = diffMin % 60L
        return when {
            days > 0 -> "${days}d${hrs}h"
            hrs > 0 -> "${hrs}h${mins}m"
            else -> "${mins}m"
        }
    }

    /**
     * Parses Codex `account/rateLimits/read` or `chatgpt.com/backend-api/wham/usage` JSON payload
     * into structured 5-hour & 7-day remaining quota windows.
     */
    fun parseCodexRateLimitsMap(doc: Map<*, *>, nowMs: Long = System.currentTimeMillis()): BackendQuotaSnapshot? {
        val rl = (doc["rateLimits"] as? Map<*, *>)
            ?: (doc["rate_limit"] as? Map<*, *>)
            ?: ((doc["rateLimitsByLimitId"] as? Map<*, *>)?.values?.firstOrNull() as? Map<*, *>)
            ?: doc
        val plan = HarnessCore.mapStr(rl, "planType")
            .ifBlank { HarnessCore.mapStr(doc, "planType") }
            .ifBlank { HarnessCore.mapStr(doc, "plan_type") }
            .replaceFirstChar { it.uppercase() }

        fun parseWin(raw: Any?): Pair<Int, String> {
            val wm = raw as? Map<*, *> ?: return -1 to ""
            val pctVal = (wm["usedPercent"] as? Number)?.toDouble()
                ?: (wm["used_percent"] as? Number)?.toDouble()
                ?: (wm["used_percentage"] as? Number)?.toDouble()
            val fracVal = (wm["used_fraction"] as? Number)?.toDouble()
                ?: (wm["usedFraction"] as? Number)?.toDouble()
            val normUsed = when {
                pctVal != null -> if (pctVal in 0.0..1.0 && pctVal > 0.0 && (wm.containsKey("used_fraction") || wm.containsKey("usedFraction"))) pctVal * 100.0 else pctVal
                fracVal != null -> if (fracVal in 0.0..1.0) fracVal * 100.0 else fracVal
                else -> return -1 to ""
            }
            val left = (100.0 - normUsed).toInt().coerceIn(0, 100)
            val reset = wm["resetsAt"] ?: wm["resets_at"] ?: wm["reset_at"] ?: wm["resetAt"]
            return left to formatResetCountdown(reset, nowMs)
        }

        val pObj = rl["primary"] ?: rl["primary_window"]
        val sObj = rl["secondary"] ?: rl["secondary_window"]
        val (pLeft, pReset) = parseWin(pObj)
        val (sLeft, sReset) = parseWin(sObj)
        // Determine whether primary is 5h vs 7d (Pro tiers omit 5h window and expose only 7d in primary)
        val pDur = (pObj as? Map<*, *>)?.let {
            (it["windowDurationMins"] as? Number)?.toInt()
                ?: ((it["limit_window_seconds"] as? Number)?.toInt()?.div(60))
                ?: 300
        } ?: 300
        val (h5Left, h5Reset, d7Left, d7Reset) = if (sLeft < 0 && pLeft >= 0 && pDur >= 1440) {
            listOf(-1, "", pLeft, pReset)
        } else {
            listOf(pLeft, pReset, sLeft, sReset)
        }
        val h5 = h5Left as Int
        val d7 = d7Left as Int
        if (h5 < 0 && d7 < 0 && plan.isBlank()) return null
        val snap = BackendQuotaSnapshot(
            plan = plan,
            fiveHourLeftPct = h5,
            fiveHourResetText = h5Reset as String,
            weeklyLeftPct = d7,
            weeklyResetText = d7Reset as String
        )
        return snap.copy(summaryText = snap.formattedSummary())
    }

    /**
     * Parses `agy usage --json` or plain-text `agy usage` into structured 5h & weekly quota windows.
     */
    fun parseAgyUsageOutput(raw: String, nowMs: Long = System.currentTimeMillis()): BackendQuotaSnapshot? {
        val clean = stripAnsi(raw).lines()
            .filter { ln ->
                val t = ln.trim()
                t.isNotEmpty() &&
                    !t.startsWith("ERROR:", true) &&
                    !Regex("""^[IWEF]\d{4}\s+\d{2}:\d{2}:\d{2}\.""").containsMatchIn(t)
            }
            .joinToString("\n")
            .trim()
        if (clean.isEmpty()) return null

        // 1. Try JSON payload first (`agy usage --json`)
        val jsonStart = clean.indexOfFirst { it == '{' || it == '[' }
        if (jsonStart >= 0) {
            val parsed = JsonCodec.parseOrNull(clean.substring(jsonStart))
            val snapFromJson = parsed?.let { parseAgyUsageJson(it, nowMs) }
            if (snapFromJson != null && (snapFromJson.hasWindows || snapFromJson.summaryText.isNotBlank())) {
                return snapFromJson
            }
        }

        // 2. Plain text fallback (`5h / 5-hour / weekly / 7d` remaining or used %)
        var plan = ""
        var h5Left = -1
        var h5Reset = ""
        var d7Left = -1
        var d7Reset = ""
        val resetRx = Regex("""(?:reset(?:s)?\s*(?:in|at)?[:\s]+)(\d+[dhm](?:\s*\d+[hm])?|\d{4}-\d{2}-\d{2}T[\d:Z.+-]+)""", RegexOption.IGNORE_CASE)
        val pctRx = Regex("""(\d{1,3})\s*%""")
        for (line in clean.lines()) {
            val low = line.lowercase()
            if (plan.isBlank() && (low.contains("plan") || low.contains("tier"))) {
                plan = line.substringAfter(':', "").trim().take(24)
            }
            val pctM = pctRx.find(line)
            if (pctM != null) {
                val n = pctM.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: continue
                val isUsed = low.contains("used") || low.contains("已用")
                val left = if (isUsed && !low.contains("remain") && !low.contains("left") && !low.contains("剩余")) (100 - n) else n
                val rst = resetRx.find(line)?.groupValues?.getOrNull(1)?.let { formatResetCountdown(it, nowMs) }.orEmpty()
                when {
                    low.contains("5h") || low.contains("5-hour") || low.contains("5 hour") || low.contains("five hour") || low.contains("5小时") -> {
                        if (h5Left < 0 || left < h5Left) { h5Left = left; if (rst.isNotBlank()) h5Reset = rst }
                    }
                    low.contains("week") || low.contains("7d") || low.contains("7-day") || low.contains("周") -> {
                        if (d7Left < 0 || left < d7Left) { d7Left = left; if (rst.isNotBlank()) d7Reset = rst }
                    }
                }
            }
        }
        val fallbackSummary = clean.lines().filter { it.isNotBlank() }.take(2).joinToString(" · ").take(72)
        val snap = BackendQuotaSnapshot(
            plan = plan,
            fiveHourLeftPct = h5Left,
            fiveHourResetText = h5Reset,
            weeklyLeftPct = d7Left,
            weeklyResetText = d7Reset,
            summaryText = fallbackSummary
        )
        return snap.copy(summaryText = snap.formattedSummary())
    }

    private fun parseAgyUsageJson(root: Any, nowMs: Long): BackendQuotaSnapshot? {
        var plan = ""
        var h5Left = -1
        var h5Reset = ""
        var d7Left = -1
        var d7Reset = ""

        fun visit(node: Any?, hint: String) {
            when (node) {
                is Map<*, *> -> {
                    if (plan.isBlank()) {
                        val p = HarnessCore.mapStr(node, "plan")
                            .ifBlank { HarnessCore.mapStr(node, "planName") }
                            .ifBlank { HarnessCore.mapStr(node, "tier") }
                        if (p.isNotBlank()) plan = p.take(24)
                    }
                    val label = listOf(
                        hint,
                        HarnessCore.mapStr(node, "window"),
                        HarnessCore.mapStr(node, "name"),
                        HarnessCore.mapStr(node, "label"),
                        HarnessCore.mapStr(node, "type"),
                        HarnessCore.mapStr(node, "id"),
                        HarnessCore.mapStr(node, "period")
                    ).joinToString(" ").lowercase()

                    val remPct: Int? = when {
                        node["remainingPercent"] is Number -> (node["remainingPercent"] as Number).toDouble().toInt()
                        node["remaining_percent"] is Number -> (node["remaining_percent"] as Number).toDouble().toInt()
                        node["remainingFraction"] is Number -> ((node["remainingFraction"] as Number).toDouble() * 100.0).toInt()
                        node["remaining_fraction"] is Number -> ((node["remaining_fraction"] as Number).toDouble() * 100.0).toInt()
                        node["usedPercent"] is Number -> 100 - (node["usedPercent"] as Number).toDouble().toInt()
                        node["used_percent"] is Number -> 100 - (node["used_percent"] as Number).toDouble().toInt()
                        node["usedFraction"] is Number -> 100 - ((node["usedFraction"] as Number).toDouble() * 100.0).toInt()
                        node["used_fraction"] is Number -> 100 - ((node["used_fraction"] as Number).toDouble() * 100.0).toInt()
                        else -> null
                    }?.coerceIn(0, 100)
                    val rst = formatResetCountdown(
                        node["resetAt"] ?: node["reset_at"] ?: node["resetsAt"] ?: node["resets_at"] ?: node["resetTime"] ?: node["reset_time"] ?: node["resetIn"],
                        nowMs
                    )
                    if (remPct != null) {
                        val is5h = label.contains("5h") || label.contains("5_hour") || label.contains("5-hour") || label.contains("five") || label.contains("primary") || label.contains("short")
                        val is7d = label.contains("week") || label.contains("7d") || label.contains("7_day") || label.contains("7-day") || label.contains("secondary")
                        if (is5h && (h5Left < 0 || remPct < h5Left)) {
                            h5Left = remPct
                            if (rst.isNotBlank()) h5Reset = rst
                        } else if (is7d && (d7Left < 0 || remPct < d7Left)) {
                            d7Left = remPct
                            if (rst.isNotBlank()) d7Reset = rst
                        }
                    }
                    for ((k, v) in node) {
                        visit(v, "$hint ${k?.toString().orEmpty()}")
                    }
                }
                is List<*> -> node.forEach { visit(it, hint) }
            }
        }
        visit(root, "")
        if (h5Left < 0 && d7Left < 0 && plan.isBlank()) return null
        val snap = BackendQuotaSnapshot(
            plan = plan,
            fiveHourLeftPct = h5Left,
            fiveHourResetText = h5Reset,
            weeklyLeftPct = d7Left,
            weeklyResetText = d7Reset
        )
        return snap.copy(summaryText = snap.formattedSummary())
    }
}
