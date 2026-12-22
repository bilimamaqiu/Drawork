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
    DRAWORK("drawork", "Drawork 原生核", "Drawork", true),
    CODEX("codex", "Codex CLI", "Codex", true),
    DSH("dsh", "DeepSeek DSH", "DeepSeek DSH", true),
    ANTIGRAVITY("agy", "Antigravity (agy)", "Antigravity", true);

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
        cmd.map { arg -> toGuestPath(arg, hostWorkspaceDir) }
}

data class BackendModelInfo(
    val id: String,
    val displayName: String,
    val contextWindow: Int = 128_000,
    val supportsReasoning: Boolean = true,
    val source: String = "account_live" // "account_live" | "cli_cache" | "official_catalog"
)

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
        val arr = doc["models"] as? List<*> ?: return emptyList()
        val out = ArrayList<BackendModelInfo>()
        for (item in arr) {
            val m = item as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "slug").ifBlank { HarnessCore.mapStr(m, "id") }
            if (id.isBlank()) continue
            val vis = HarnessCore.mapStr(m, "visibility", "list").lowercase()
            if (vis == "hide" || vis == "hidden") continue
            val name = HarnessCore.mapStr(m, "display_name").ifBlank { id }
            val ctxWin = HarnessCore.mapInt(m, "context_window", 200_000)
            val efforts = m["supported_reasoning_levels"] as? List<*>
            out += BackendModelInfo(
                id = id,
                displayName = name,
                contextWindow = ctxWin,
                supportsReasoning = !efforts.isNullOrEmpty() || HarnessCore.mapBool(m, "supports_reasoning", true),
                source = "cli_cache"
            )
        }
        return out.distinctBy { it.id }
    }

    fun parseCodexJsonlStreamLine(
        line: String,
        textOut: StringBuilder,
        reasoningOut: StringBuilder,
        steps: MutableList<ProcessStep>,
        turnId: String,
        sessionIdOut: OfficialBackendEngine.AtomicStringBox,
        errorOut: OfficialBackendEngine.AtomicStringBox? = null
    ): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *> ?: return null
        val type = HarnessCore.mapStr(doc, "type").lowercase()
        when (type) {
            "error", "turn.failed" -> {
                val errMsg = extractNestedErrorMessage(doc["error"])
                    .ifBlank { HarnessCore.mapStr(doc, "message") }
                if (errMsg.isNotBlank() && errorOut != null) errorOut.value = errMsg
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

        fun addFromMap(u: Map<*, *>) {
            val inp = HarnessCore.mapInt(u, "inputTokens", HarnessCore.mapInt(u, "prompt_tokens", 0))
            val out = HarnessCore.mapInt(u, "outputTokens", HarnessCore.mapInt(u, "completion_tokens", 0))
            val cached = HarnessCore.mapInt(u, "cacheReadTokens", HarnessCore.mapInt(u, "cached_tokens", 0))
            val tot = HarnessCore.mapInt(u, "totalTokens", HarnessCore.mapInt(u, "total_tokens", inp + out))
            if (inp > 0 || out > 0 || tot > 0) {
                promptTokens += inp
                completionTokens += out
                cachedTokens += cached
                totalTokens += if (tot > 0) tot else (inp + out)
                reported = true
            }
        }

        fun toLlmUsage(elapsedMs: Long): LlmUsage = LlmUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            cachedTokens = cachedTokens,
            totalTokens = if (totalTokens > 0) totalTokens else (promptTokens + completionTokens),
            elapsedMs = elapsedMs,
            usageReported = reported
        )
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
                val th = HarnessCore.mapStr(doc, "delta")
                    .ifBlank { HarnessCore.mapStr(doc, "text") }
                    .ifBlank { HarnessCore.mapStr(doc, "thinking") }
                if (th.isNotBlank()) {
                    if (reasoningOut.isNotEmpty()) reasoningOut.append("\n")
                    reasoningOut.append(th)
                }
                null
            }
            "text" -> {
                val txt = HarnessCore.mapStr(doc, "delta").ifBlank { HarnessCore.mapStr(doc, "text") }
                if (txt.isNotBlank()) {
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
        clean.lines().forEach { line ->
            val t = line.trim().trimStart('-', '*', '•', ' ')
            if (t.isBlank() || t.startsWith("ERROR:", true) || t.startsWith("Usage:", true) || t.startsWith("Available", true)) return@forEach
            val idToken = Regex("""([a-zA-Z0-9][a-zA-Z0-9._/-]{2,60})""").find(t)?.groupValues?.getOrNull(1).orEmpty()
            if (idToken.isNotBlank() && (idToken.contains("gemini", true) || idToken.contains("neon", true) || idToken.contains("carbon", true) || idToken.contains("hydrogen", true) || idToken.contains("gpt", true) || idToken.contains("orchestrator", true))) {
                found += BackendModelInfo(
                    id = idToken,
                    displayName = t.take(48),
                    contextWindow = 1_000_000,
                    supportsReasoning = true,
                    source = "account_live"
                )
            }
        }
        return found.distinctBy { it.id }
    }

    fun parseUnifiedStreamJsonLine(
        line: String,
        textOut: StringBuilder,
        reasoningOut: StringBuilder,
        steps: MutableList<ProcessStep>,
        turnId: String,
        backendTag: String
    ): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *> ?: return null
        val type = HarnessCore.mapStr(doc, "type").lowercase()
        var emitted: String? = null
        when (type) {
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
            "content_block_delta", "delta" -> {
                val dObj = (doc["delta"] as? Map<*, *>) ?: doc
                val deltaType = HarnessCore.mapStr(dObj, "type").lowercase()
                val txt = if (deltaType == "input_json_delta") "" else HarnessCore.mapStr(dObj, "text")
                val thought = HarnessCore.mapStr(dObj, "thinking")
                if (thought.isNotBlank()) reasoningOut.append(thought)
                if (txt.isNotBlank()) {
                    textOut.append(txt)
                    emitted = txt
                }
            }
            "result" -> {
                val resTxt = HarnessCore.mapStr(doc, "result")
                if (resTxt.isNotBlank() && textOut.isEmpty()) {
                    textOut.append(resTxt)
                    emitted = resTxt
                }
                steps.replaceAll { if (!it.done) it.copy(done = true, ok = !HarnessCore.mapBool(doc, "is_error", false)) else it }
            }
        }
        return emitted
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
        usage: LlmUsage = LlmUsage(elapsedMs = elapsedMs)
    ): BackendTurnResult {
        val cleanParsed = parsedText.trim()
        val cleanRaw = stripAnsi(rawOut).trim()
        val finalizedSteps = steps.map { if (!it.done) it.copy(done = true, ok = rc == 0 && explicitError.isBlank()) else it }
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
        if (rc == 0 && explicitError.isBlank()) {
            return BackendTurnResult(
                ok = true,
                content = cleanParsed.ifBlank { cleanRaw },
                reasoning = reasoning,
                steps = finalizedSteps,
                error = "",
                sessionIdHint = sessionIdHint,
                changedPublicPaths = changedPublic,
                elapsedMs = elapsedMs,
                usage = usage
            )
        }
        val errSnippet = explicitError.ifBlank { cleanRaw.take(260).ifBlank { "exit code $rc" } }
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
            val models = (bm["models"] as? List<*>)?.mapNotNull { rm ->
                val mm = rm as? Map<*, *> ?: return@mapNotNull null
                val mid = HarnessCore.mapStr(mm, "id")
                if (mid.isBlank()) return@mapNotNull null
                BackendModelInfo(
                    id = mid,
                    displayName = HarnessCore.mapStr(mm, "displayName", mid),
                    contextWindow = HarnessCore.mapInt(mm, "contextWindow", 128_000),
                    supportsReasoning = HarnessCore.mapBool(mm, "supportsReasoning", true),
                    source = HarnessCore.mapStr(mm, "source", "account")
                )
            }.orEmpty()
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
                        "source" to mm.source
                    )
                }
            )
        }
        return JsonCodec.write(payload)
    }
}
