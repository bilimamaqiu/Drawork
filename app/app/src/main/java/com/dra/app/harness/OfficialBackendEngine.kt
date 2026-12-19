package com.dra.app.harness

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class OfficialBackendId(
    val wireId: String,
    val titleZh: String,
    val titleEn: String,
    val implemented: Boolean
) {
    DRAWORK("drawork", "Drawork 原生核", "Drawork", true),
    CODEX("codex", "Codex CLI", "Codex", true),
    DSH("dsh", "DeepSeek DSH", "DeepSeek DSH", true),
    ANTIGRAVITY("agy", "Antigravity (agy)", "Antigravity", true),
    CLAUDE_CODE("claude", "Claude Code", "Claude Code", true);

    companion object {
        fun fromWireId(raw: String?): OfficialBackendId {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireId == clean } ?: DRAWORK
        }
    }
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
    val claudeBinPath: String = "",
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
    val elapsedMs: Long = 0L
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

/**
 * Multi-Backend Official Agent Engine for Drawork:
 * - Zero ban risk: executes unmodified official clients & official auth endpoints.
 * - Credentials isolated per client in AndroidKeyStore AES-256 + private client homes (`$CODEX_HOME`, `$DSH_HOME`).
 * - Auto-discovers account-specific models right after login & keeps Drawork workspace/sandbox/mirror unified.
 */
class OfficialBackendEngine internal constructor(
    private val ctx: Context?,
    private val stateFile: File,
    private val ws: WorkspaceManager,
    private val runtimes: EngineRuntimes?,
    private val virtualDisplay: PhoneUseVirtualDisplayEngine?,
    private val gateway: LlmGateway,
    private val wirelessAdb: WirelessAdbEngine? = null,
    private val linux: LinuxContainerEngine? = null
) {
    constructor(
        ctx: Context,
        ws: WorkspaceManager,
        runtimes: EngineRuntimes,
        virtualDisplay: PhoneUseVirtualDisplayEngine,
        gateway: LlmGateway,
        wirelessAdb: WirelessAdbEngine? = null,
        linux: LinuxContainerEngine? = null
    ) : this(
        ctx = ctx,
        stateFile = File(ctx.filesDir, "backends_state.json"),
        ws = ws,
        runtimes = runtimes,
        virtualDisplay = virtualDisplay,
        gateway = gateway,
        wirelessAdb = wirelessAdb,
        linux = linux
    )

    private val lock = Any()
    private val secMem = ConcurrentHashMap<String, String>()
    private val secPrefs: SharedPreferences? = runCatching {
        ctx?.getSharedPreferences("dra_backends_sec", Context.MODE_PRIVATE)
    }.getOrNull()

    private val states = LinkedHashMap<OfficialBackendId, BackendClientState>()

    companion object {
        const val CODEX_NPM_PKG = "@openai/codex"
        const val CODEX_NPM_VER_ARM64 = "0.178.0-linux-arm64"
        const val CODEX_HOME_REL = "codex_home"
        const val CODEX_BIN_REL = "codex/bin/codex"
        const val DSH_NPM_PKG = "@deepseek-ai/dsh-sdk-minimal"
        const val DSH_NPM_VER = "0.3.0-rc.3"
        const val DSH_BUNDLE_ASSET = "node/dsh_minimal.zip"
        const val AGY_MANIFEST_URL = "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json"
        const val AGY_HOME_REL = "agy_home"
        const val AGY_BIN_REL = "agy/bin/agy"
        const val CLAUDE_NPM_PKG_ARM64 = "@anthropic-ai/claude-code-linux-arm64-musl"
        const val CLAUDE_HOME_REL = "claude_home"
        const val CLAUDE_BIN_REL = "claude/bin/claude"
        const val CODEX_DEVICE_URL = "https://auth.openai.com/codex/device"

        private val ANSI_RX = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")

        internal fun stripAnsi(raw: String): String = ANSI_RX.replace(raw, "")

        internal fun parseCodexDeviceAuth(rawOutput: String): Pair<String, String>? {
            val clean = stripAnsi(rawOutput)
            val url = Regex("""https://[a-zA-Z0-9._/-]+openai\.com[^\s\)\]]*""", RegexOption.IGNORE_CASE)
                .find(clean)?.value ?: CODEX_DEVICE_URL
            val code = Regex("""\b([A-Z0-9]{4,5}-[A-Z0-9]{4,5})\b""").find(clean)?.groupValues?.getOrNull(1)
                ?: Regex("""(?:code|码)[:：\s]+([A-Z0-9-]{6,12})""", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.getOrNull(1)
                ?: return null
            return url to code
        }

        internal fun parseCodexModelsCache(jsonText: String): List<BackendModelInfo> {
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

        internal fun parseCodexJsonlStreamLine(
            line: String,
            textOut: StringBuilder,
            reasoningOut: StringBuilder,
            steps: MutableList<ProcessStep>,
            turnId: String,
            sessionIdOut: AtomicStringBox
        ): String? {
            val trimmed = line.trim()
            if (!trimmed.startsWith("{")) return null
            val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *> ?: return null
            val type = HarnessCore.mapStr(doc, "type").lowercase()
            when (type) {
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
                            val st = ProcessStep(
                                id = "codex_$itId",
                                title = "Codex shell: ${cmd.take(40)}",
                                detail = agg.ifBlank { cmd },
                                toolName = "codex_shell",
                                done = done,
                                ok = !done || exit == 0,
                                turnId = turnId
                            )
                            upsertStep(steps, st)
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

        private fun upsertStep(list: MutableList<ProcessStep>, st: ProcessStep) {
            val idx = list.indexOfFirst { it.id == st.id }
            if (idx >= 0) list[idx] = st else list.add(st)
        }

        internal fun parseAntigravityAuthUrl(rawOutput: String): String {
            val clean = stripAnsi(rawOutput)
            return Regex("""https://accounts\.google\.com/[^\s\)\]"']+""", RegexOption.IGNORE_CASE)
                .find(clean)?.value
                ?: Regex("""https://[a-zA-Z0-9._/-]*google[a-zA-Z0-9._/-]*auth[^\s\)\]"']*""", RegexOption.IGNORE_CASE)
                    .find(clean)?.value
                ?: ""
        }

        internal fun parseAntigravityModelsOutput(rawOutput: String): List<BackendModelInfo> {
            val clean = stripAnsi(rawOutput)
            val found = ArrayList<BackendModelInfo>()
            clean.lines().forEach { line ->
                val t = line.trim().trimStart('-', '*', '•', ' ')
                if (t.isBlank() || t.startsWith("ERROR:", true) || t.startsWith("Usage:", true) || t.startsWith("Available", true)) return@forEach
                val idToken = Regex("""([a-zA-Z0-9][a-zA-Z0-9._/-]{2,60})""").find(t)?.groupValues?.getOrNull(1).orEmpty()
                if (idToken.isNotBlank() && (idToken.contains("gemini", true) || idToken.contains("neon", true) || idToken.contains("carbon", true) || idToken.contains("hydrogen", true) || idToken.contains("claude", true) || idToken.contains("gpt", true) || idToken.contains("orchestrator", true))) {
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

        internal fun parseUnifiedStreamJsonLine(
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
                    // C-26: never leak tool input_json_delta / partial_json fragments into visible assistant text.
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

        /**
         * C-26: Detects error payloads even when a bridge or desktop relay returns HTTP 200.
         * Returns a human-readable error message when `ok == false` or `error` is present, else `null`.
         */
        internal fun extractBridgePayloadError(parsed: Map<*, *>?): String? {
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

        /**
         * Emits only the newly appended reasoning slice since [prevLen], eliminating O(N^2) cumulative duplication.
         */
        internal fun emitReasoningIncrement(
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

        /**
         * Normalizes external CLI turn exit outcomes so non-zero exit codes NEVER masquerade raw stderr as assistant content.
         */
        internal fun finalizeCliTurnResult(
            backendLabel: String,
            rc: Int,
            parsedText: String,
            rawOut: String,
            reasoning: String,
            steps: List<ProcessStep>,
            changedPublic: List<String>,
            elapsedMs: Long,
            sessionIdHint: String = ""
        ): BackendTurnResult {
            val cleanParsed = parsedText.trim()
            val cleanRaw = stripAnsi(rawOut).trim()
            if (rc == 0) {
                return BackendTurnResult(
                    ok = true,
                    content = cleanParsed.ifBlank { cleanRaw },
                    reasoning = reasoning,
                    steps = steps,
                    error = "",
                    sessionIdHint = sessionIdHint,
                    changedPublicPaths = changedPublic,
                    elapsedMs = elapsedMs
                )
            }
            val errSnippet = cleanRaw.take(260).ifBlank { "exit code $rc" }
            return BackendTurnResult(
                ok = false,
                content = cleanParsed, // ONLY real parsed assistant text; never raw stderr!
                reasoning = reasoning,
                steps = steps,
                error = "$backendLabel failed (rc=$rc): $errSnippet",
                sessionIdHint = sessionIdHint,
                changedPublicPaths = changedPublic,
                elapsedMs = elapsedMs
            )
        }

        /** Pure JVM streaming .tar.gz extractor for extracting a specific member without heavy RAM usage. */
        internal fun extractTarGzMembers(
            tgzFile: File,
            targetSuffixes: Map<String, File>
        ): List<String> {
            val extracted = ArrayList<String>()
            GZIPInputStream(BufferedInputStream(FileInputStream(tgzFile), 32768)).use { gz ->
                val header = ByteArray(512)
                val skipBuf = ByteArray(32768)
                var longName: String? = null
                while (true) {
                    val readHdr = readFullyCount(gz, header)
                    if (readHdr < 512) break
                    if (header.all { it == 0.toByte() }) break
                    val rawName = parseTarAscii(header, 0, 100)
                    val prefix = parseTarAscii(header, 345, 155)
                    val fullName = longName?.also { longName = null }
                        ?: if (prefix.isNotBlank()) "$prefix/$rawName" else rawName
                    val size = parseTarOctal(header, 124, 12)
                    val typeFlag = header[156].toInt().toChar()

                    if (typeFlag == 'L') {
                        val nameBytes = ByteArray(size.toInt().coerceIn(0, 8192))
                        readFullyCount(gz, nameBytes)
                        longName = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                        val pad = ((512 - (size % 512)) % 512).toInt()
                        if (pad > 0) skipFullyCount(gz, pad.toLong(), skipBuf)
                        continue
                    }

                    val match = if (typeFlag == '0' || typeFlag == '\u0000') {
                        targetSuffixes.entries.firstOrNull { (suf, _) ->
                            fullName == suf || fullName.endsWith("/$suf")
                        }
                    } else null

                    if (match != null && size > 0L) {
                        val dest = match.value
                        dest.parentFile?.mkdirs()
                        FileOutputStream(dest).use { fos ->
                            var rem = size
                            while (rem > 0L) {
                                val chunk = gz.read(skipBuf, 0, minOf(rem, skipBuf.size.toLong()).toInt())
                                if (chunk <= 0) break
                                fos.write(skipBuf, 0, chunk)
                                rem -= chunk
                            }
                        }
                        extracted += fullName
                    } else if (size > 0L) {
                        skipFullyCount(gz, size, skipBuf)
                    }
                    val pad = ((512 - (size % 512)) % 512).toInt()
                    if (pad > 0) skipFullyCount(gz, pad.toLong(), skipBuf)
                }
            }
            return extracted
        }

        private fun readFullyCount(inp: java.io.InputStream, buf: ByteArray): Int {
            var off = 0
            while (off < buf.size) {
                val n = inp.read(buf, off, buf.size - off)
                if (n <= 0) break
                off += n
            }
            return off
        }

        private fun skipFullyCount(inp: java.io.InputStream, bytes: Long, scratch: ByteArray) {
            var rem = bytes
            while (rem > 0L) {
                val n = inp.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
                if (n <= 0) break
                rem -= n
            }
        }

        private fun parseTarAscii(hdr: ByteArray, off: Int, len: Int): String {
            var end = off
            val max = (off + len).coerceAtMost(hdr.size)
            while (end < max && hdr[end] != 0.toByte()) end++
            return String(hdr, off, end - off, Charsets.UTF_8).trim()
        }

        private fun parseTarOctal(hdr: ByteArray, off: Int, len: Int): Long {
            val s = parseTarAscii(hdr, off, len).trim()
            if (s.isBlank()) return 0L
            return s.toLongOrNull(8) ?: 0L
        }

        private const val KS_ALIAS = "dra_backend_aes_key"

        internal fun parseStatesPayload(m: Map<String, Any?>): Map<OfficialBackendId, BackendClientState> {
            val out = LinkedHashMap<OfficialBackendId, BackendClientState>()
            for (id in listOf(
                OfficialBackendId.CODEX,
                OfficialBackendId.DSH,
                OfficialBackendId.ANTIGRAVITY,
                OfficialBackendId.CLAUDE_CODE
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
                    // Transient OAuth URLs/tokens are intentionally never restored from plaintext state file.
                    deviceAuthUrl = "",
                    deviceAuthCode = "",
                    lastSyncedAt = (bm["lastSyncedAt"] as? Number)?.toLong() ?: 0L,
                    lastError = HarnessCore.mapStr(bm, "lastError")
                )
            }
            return out
        }

        internal fun serializeStatesPayload(states: Map<OfficialBackendId, BackendClientState>): String {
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
                    // Never persist ephemeral login URLs (e.g. local DSH ?token=...) or PKCE codes to plaintext JSON on disk.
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

    class AtomicStringBox(var value: String = "")

    init {
        stateFile.parentFile?.mkdirs()
        for (id in listOf(
            OfficialBackendId.CODEX,
            OfficialBackendId.DSH,
            OfficialBackendId.ANTIGRAVITY,
            OfficialBackendId.CLAUDE_CODE
        )) {
            states[id] = BackendClientState(id = id)
        }
        loadStateLocked()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        gen.generateKey()
    }.onFailure { e ->
        DraLog.w("OfficialBackends", "AndroidKeyStore unavailable; backend secrets stay memory-only", e)
    }.getOrNull()

    /**
     * Stores backend credentials (`deepseek_api_key`, `dsh_desktop_token`, `openai_api_key`, etc.)
     * encrypted via hardware-backed AndroidKeyStore AES-256-GCM (`ByokVaultCrypto` `v1:` envelope).
     * Fail-closed: if AndroidKeyStore is unavailable or encryption fails, keeps the secret in process
     * memory only and removes any disk entry so plaintext keys are NEVER persisted to SharedPreferences.
     */
    internal fun setSecret(key: String, plain: String) {
        val clean = plain.trim()
        if (clean.isEmpty()) {
            secMem.remove(key)
            secPrefs?.edit()?.remove("sec_$key")?.remove(key)?.apply()
            return
        }
        secMem[key] = clean
        val sk = getOrCreateKey()
        val prefs = secPrefs ?: return
        if (sk == null) {
            // Fail-closed: never write plaintext or leave stale disk secrets when KeyStore is unavailable
            prefs.edit().remove("sec_$key").remove(key).apply()
            return
        }
        val encrypted = runCatching { ByokVaultCrypto.encrypt(sk, clean) }.getOrNull()
        if (encrypted != null) {
            prefs.edit().putString("sec_$key", encrypted).remove(key).apply()
        } else {
            DraLog.w("OfficialBackends", "Failed encrypting secret '$key'; keeping memory-only")
            prefs.edit().remove("sec_$key").remove(key).apply()
        }
    }

    internal fun getSecret(key: String): String {
        secMem[key]?.let { if (it.isNotBlank()) return it }
        val prefs = secPrefs ?: return ""
        val stored = prefs.getString("sec_$key", null) ?: return ""
        val sk = getOrCreateKey() ?: return ""
        // 1) Current versioned AES-256-GCM envelope (`v1:<iv>:<ct>`)
        if (stored.startsWith("v1:")) {
            val plain = ByokVaultCrypto.decrypt(sk, stored).orEmpty()
            if (plain.isNotBlank()) secMem[key] = plain
            return plain
        }
        // 2) One-time migration from legacy raw Base64(12B IV + AES-GCM ciphertext)
        val migrated = runCatching {
            val packed = Base64.getDecoder().decode(stored)
            if (packed.size < 29) return@runCatching ""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, packed, 0, 12))
            String(cipher.doFinal(packed, 12, packed.size - 12), Charsets.UTF_8)
        }.getOrDefault("")
        if (migrated.isNotBlank()) {
            secMem[key] = migrated
            runCatching {
                prefs.edit().putString("sec_$key", ByokVaultCrypto.encrypt(sk, migrated)).apply()
            }
            return migrated
        }
        // Reject & purge any unrecognized/plaintext entry on disk
        prefs.edit().remove("sec_$key").apply()
        return ""
    }

    fun snapshotAll(): Map<OfficialBackendId, BackendClientState> = synchronized(lock) {
        LinkedHashMap(states)
    }

    fun stateOf(id: OfficialBackendId): BackendClientState = synchronized(lock) {
        states[id] ?: BackendClientState(id = id)
    }

    fun selectBackendModel(id: OfficialBackendId, modelId: String) = synchronized(lock) {
        val cur = stateOf(id)
        if (modelId.isNotBlank()) {
            states[id] = cur.copy(selectedModelId = modelId)
            saveStateLocked()
        }
    }

    fun probeEnvironment(): BackendRuntimeProbe {
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { System.getProperty("os.arch") ?: "arm64-v8a" }
        val nodeReady = runtimes?.nodeAvailableShallow() == true
        val shizukuAlive = virtualDisplay?.isShizukuBinderAlive() == true
        val shizukuPerm = virtualDisplay?.hasShizukuPermission() == true
        val wirelessStatus = wirelessAdb?.probeLocalLoopback() ?: WirelessAdbEngine.WirelessAdbStatus()
        val hasShellRunner = (shizukuAlive && shizukuPerm) || wirelessStatus.connected

        ensureBundledDshUnpacked()
        val codexBin = detectBackendBinPath(OfficialBackendId.CODEX, CODEX_BIN_REL, "libcodex_cli.so", hasShellRunner)
        val agyBin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", hasShellRunner)
        val claudeBin = detectBackendBinPath(OfficialBackendId.CLAUDE_CODE, CLAUDE_BIN_REL, "libclaude_cli.so", hasShellRunner)
        val dshPkg = detectDshPackageDir() != null
        val proxy = PhoneHttp.detectedProxyLabel()
        val edition = runCatching { com.dra.app.BuildConfig.EDITION_NAME }.getOrDefault("lite")

        synchronized(lock) {
            fun markBin(id: OfficialBackendId, path: String) {
                if (path.isBlank()) return
                val cur = stateOf(id)
                val isBuiltin = path.contains("/lib/") || path.endsWith(".so")
                states[id] = cur.copy(installed = true, binOrPkgPath = path, packagedBuiltin = isBuiltin)
            }
            markBin(OfficialBackendId.CODEX, codexBin)
            markBin(OfficialBackendId.ANTIGRAVITY, agyBin)
            markBin(OfficialBackendId.CLAUDE_CODE, claudeBin)
            val dsh = stateOf(OfficialBackendId.DSH)
            if (dshPkg) {
                states[OfficialBackendId.DSH] = dsh.copy(
                    installed = true,
                    version = DSH_NPM_VER,
                    binOrPkgPath = detectDshPackageDir()?.absolutePath.orEmpty(),
                    packagedBuiltin = true
                )
            }
            saveStateLocked()
        }

        return BackendRuntimeProbe(
            abi = abi,
            libcType = "Android Bionic (${System.getProperty("os.arch") ?: "aarch64"})",
            targetSdk = ctx?.applicationInfo?.targetSdkVersion ?: 35,
            nodeReady = nodeReady,
            shizukuAlive = shizukuAlive,
            shizukuPerm = shizukuPerm,
            codexBinPath = codexBin,
            dshPkgInstalled = dshPkg,
            proxyLabel = proxy,
            wirelessAdbReady = wirelessStatus.connected,
            agyBinPath = agyBin,
            claudeBinPath = claudeBin,
            editionTag = edition
        )
    }

    private fun isAnyShellRunnerReady(): Boolean {
        if (linux?.isRootfsReady() == true) return true
        val shi = virtualDisplay?.isShizukuBinderAlive() == true && virtualDisplay.hasShizukuPermission()
        if (shi) return true
        return wirelessAdb?.isConnected() == true
    }

    fun linuxLaunchLoginCommand(id: OfficialBackendId): String = when (id) {
        OfficialBackendId.CODEX -> "codex login"
        OfficialBackendId.DSH -> "dsh web --host 127.0.0.1 --port ${LinuxContainerEngine.DSH_LOCAL_PORT} --no-open"
        OfficialBackendId.ANTIGRAVITY -> "agy login --no-browser"
        OfficialBackendId.CLAUDE_CODE -> "claude auth login"
        OfficialBackendId.DRAWORK -> "bash"
    }

    /**
     * Launch the official Linux CLI login silently inside its own isolated PRoot slot
     * (`/var/drawork/backends/<wireId>/home`), capture the live OAuth / local web URL
     * without ever showing a raw terminal, and keep the background listener alive.
     */
    fun startHeadlessAuth(id: OfficialBackendId): Result<HeadlessAuthSession> {
        val lx = linux ?: return Result.failure(IllegalStateException("Linux runtime unavailable"))
        if (!lx.isRootfsReady()) return Result.failure(IllegalStateException("请先启用内置 Debian Linux 容器"))
        lx.linkPackagedFullBackendsIntoLinux()
        if (id == OfficialBackendId.DSH) {
            lx.ensureDshWebEs2024Compat()
            val existing = lx.getBackgroundSlot(OfficialBackendId.DSH)
            if (existing != null && existing.isAlive && existing.detectedUrl.isNotBlank()) {
                val probe = PhoneHttp.call(
                    "http://127.0.0.1:${LinuxContainerEngine.DSH_LOCAL_PORT}/",
                    maxBytes = 4096L,
                    connectTimeoutMs = 800,
                    readTimeoutMs = 1000
                )
                if (probe.code in 200..499 && probe.code != 0) {
                    return Result.success(
                        HeadlessAuthSession(
                            backendId = OfficialBackendId.DSH,
                            authUrl = existing.detectedUrl,
                            preferMiniBrowser = true,
                            acceptsPasteCode = false,
                            statusText = "官方 DeepSeek DSH 本地服务已就绪，请在小窗或浏览器中登录账号"
                        )
                    )
                }
            }
        }

        val cmd = linuxLaunchLoginCommand(id)
        val preferMini = (id == OfficialBackendId.DSH)
        val acceptsCode = (id == OfficialBackendId.ANTIGRAVITY || id == OfficialBackendId.CLAUDE_CODE)
        val port = when (id) {
            OfficialBackendId.DSH -> LinuxContainerEngine.DSH_LOCAL_PORT
            OfficialBackendId.CODEX -> 1455
            else -> 0
        }
        val kind = if (id == OfficialBackendId.DSH) "daemon" else "auth"

        val outBuf = StringBuilder()
        val foundLatch = java.util.concurrent.CountDownLatch(1)
        val urlBox = AtomicStringBox()
        val codeBox = AtomicStringBox()
        val alreadyBox = java.util.concurrent.atomic.AtomicBoolean(false)

        val extraEnv = when (id) {
            OfficialBackendId.CODEX -> codexEnv()
            OfficialBackendId.ANTIGRAVITY -> agyEnv()
            OfficialBackendId.CLAUDE_CODE -> claudeEnv()
            else -> emptyMap()
        }.filterKeys { it != "HOME" && it != "CODEX_HOME" && it != "TERM" && it != "PATH" }

        val started = lx.startIsolatedBackgroundProcess(
            id = id,
            kind = kind,
            bashScript = cmd,
            port = port,
            extraEnv = extraEnv,
            onLine = { line ->
                synchronized(outBuf) { outBuf.append(line).append('\n') }
                val clean = stripAnsi(line)
                if (clean.contains("Already logged in", true) || clean.contains("already signed in", true)) {
                    alreadyBox.set(true)
                    foundLatch.countDown()
                }
                val pickedUrl = LinuxContainerEngine.pickBackendAuthUrl(id, clean)
                if (pickedUrl.isNotBlank() && urlBox.value.isBlank()) {
                    urlBox.value = pickedUrl
                }
                val devCode = LinuxContainerEngine.extractDeviceCode(clean)
                if (devCode.isNotBlank() && codeBox.value.isBlank()) {
                    codeBox.value = devCode
                }
                val readyNow = urlBox.value.isNotBlank()
                if (readyNow) foundLatch.countDown()
            },
            onExit = { _ -> foundLatch.countDown() }
        )
        if (started.isFailure) return Result.failure(started.exceptionOrNull()!!)

        val waitSec = if (id == OfficialBackendId.DSH) 55L else 20L
        val deadline = System.currentTimeMillis() + waitSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (foundLatch.await(450, java.util.concurrent.TimeUnit.MILLISECONDS)) break
            val slot = lx.getBackgroundSlot(id)
            if (slot == null) break
        }
        if (id == OfficialBackendId.DSH && urlBox.value.isBlank()) {
            val probe = PhoneHttp.call(
                "http://127.0.0.1:${LinuxContainerEngine.DSH_LOCAL_PORT}/",
                maxBytes = 4096L,
                connectTimeoutMs = 800,
                readTimeoutMs = 1000
            )
            if (probe.code in 200..499 && probe.code != 0) {
                urlBox.value = "http://127.0.0.1:${LinuxContainerEngine.DSH_LOCAL_PORT}"
            }
        }

        if (alreadyBox.get()) {
            refreshBackendById(id)
            return Result.success(
                HeadlessAuthSession(
                    backendId = id,
                    alreadySignedIn = true,
                    statusText = "Already signed in"
                )
            )
        }

        val rawAll = synchronized(outBuf) { outBuf.toString() }
        if (id == OfficialBackendId.CODEX && (urlBox.value.isBlank() || codeBox.value.isBlank())) {
            parseCodexDeviceAuth(rawAll)?.let { (u, c) ->
                if (urlBox.value.isBlank()) urlBox.value = u
                if (codeBox.value.isBlank()) codeBox.value = c
            }
        }
        if (id == OfficialBackendId.ANTIGRAVITY && urlBox.value.isBlank()) {
            val u = parseAntigravityAuthUrl(rawAll)
            if (u.isNotBlank()) urlBox.value = u
        }
        if (urlBox.value.isBlank()) {
            val strictPicked = LinuxContainerEngine.pickBackendAuthUrl(id, rawAll)
            if (strictPicked.isNotBlank()) urlBox.value = strictPicked
        }
        if (urlBox.value.isBlank()) {
            LinuxContainerEngine.extractOAuthUrls(rawAll).firstOrNull()?.let { urlBox.value = it }
        }
        if (urlBox.value.isBlank()) {
            return Result.failure(
                IllegalStateException("未能捕获 ${id.titleEn} 登录链接：${stripAnsi(rawAll).takeLast(240).ifBlank { "进程未输出登录地址" }}")
            )
        }

        synchronized(lock) {
            states[id] = stateOf(id).copy(
                installed = true,
                deviceAuthUrl = urlBox.value,
                deviceAuthCode = codeBox.value,
                lastError = ""
            )
            saveStateLocked()
        }

        return Result.success(
            HeadlessAuthSession(
                backendId = id,
                authUrl = urlBox.value,
                deviceCode = codeBox.value,
                preferMiniBrowser = preferMini,
                acceptsPasteCode = acceptsCode,
                statusText = when (id) {
                    OfficialBackendId.DSH -> "官方 DeepSeek DSH 本地服务已启动，请在小窗或浏览器中登录账号"
                    OfficialBackendId.CODEX -> "已在本地 1455 端口启动 OpenAI 授权回调，请在浏览器登录 ChatGPT 账号"
                    OfficialBackendId.ANTIGRAVITY -> "请在系统浏览器完成 Google 授权，并将授权码/回调链接粘贴回下方"
                    OfficialBackendId.CLAUDE_CODE -> "请在浏览器完成 Anthropic 授权登录，完成后自动同步模型"
                    else -> ""
                }
            )
        )
    }

    fun submitHeadlessAuthCode(id: OfficialBackendId, codeOrUrl: String): Result<BackendClientState> {
        val clean = codeOrUrl.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("授权码不能为空"))
        val lx = linux ?: return Result.failure(IllegalStateException("Linux container unavailable"))
        val slot = lx.getBackgroundSlot(id)
        if (slot != null && slot.sendLine(clean)) {
            val waitUntil = System.currentTimeMillis() + 14_000L
            while (System.currentTimeMillis() < waitUntil) {
                Thread.sleep(600L)
                if (!slot.isAlive) break
            }
            val st = refreshBackendById(id)
            return if (st.signedIn) Result.success(st)
            else Result.failure(IllegalStateException("已提交授权码但尚未检测到登录态，请检查网络代理或重试。"))
        }
        return if (id == OfficialBackendId.ANTIGRAVITY) {
            completeAntigravityWebCode(clean)
        } else {
            Result.failure(IllegalStateException("${id.titleEn} 后台登录会话已结束，请重新点击登录。"))
        }
    }

    fun cancelHeadlessAuth(id: OfficialBackendId) {
        linux?.stopBackgroundSlot(id)
        synchronized(lock) {
            states[id] = stateOf(id).copy(deviceAuthUrl = "", deviceAuthCode = "")
            saveStateLocked()
        }
    }

    fun refreshBackendById(id: OfficialBackendId): BackendClientState = when (id) {
        OfficialBackendId.CODEX -> refreshCodexAccountAndModels()
        OfficialBackendId.DSH -> refreshDshAccountAndModels()
        OfficialBackendId.ANTIGRAVITY -> refreshAntigravityAccountAndModels()
        OfficialBackendId.CLAUDE_CODE -> refreshClaudeAccountAndModels()
        OfficialBackendId.DRAWORK -> stateOf(id)
    }

    private fun detectLinuxGuestBin(id: OfficialBackendId): String {
        val lx = linux ?: return ""
        if (!lx.isRootfsReady()) return ""
        lx.linkPackagedFullBackendsIntoLinux()
        val guestName = when (id) {
            OfficialBackendId.CODEX -> "codex"
            OfficialBackendId.DSH -> "dsh"
            OfficialBackendId.ANTIGRAVITY -> "agy"
            OfficialBackendId.CLAUDE_CODE -> "claude"
            OfficialBackendId.DRAWORK -> return ""
        }
        val f = File(lx.rootfsDir, "usr/local/bin/$guestName")
        return if (f.exists()) "linux:/usr/local/bin/$guestName" else ""
    }

    private fun detectNativeLibFile(libFileName: String): File? {
        val nDir = ctx?.applicationInfo?.nativeLibraryDir ?: return null
        val f = File(nDir, libFileName)
        return if (f.isFile && f.length() > 1_000_000L) f else null
    }

    private fun detectBackendBinPath(
        id: OfficialBackendId,
        relBin: String,
        nativeLibName: String,
        checkShell: Boolean = isAnyShellRunnerReady()
    ): String {
        detectLinuxGuestBin(id).takeIf { it.isNotBlank() }?.let { return it }
        detectNativeLibFile(nativeLibName)?.let { return it.absolutePath }
        val candidates = ArrayList<String>()
        candidates += "${PhoneUseUserService.BACKEND_ROOT_DIR}/$relBin"
        if (id == OfficialBackendId.CODEX) {
            candidates += "/data/local/tmp/codex_test"
            candidates += "/data/data/com.termux/files/usr/bin/codex"
        } else if (id == OfficialBackendId.ANTIGRAVITY) {
            candidates += "/data/data/com.termux/files/usr/bin/agy"
        } else if (id == OfficialBackendId.CLAUDE_CODE) {
            candidates += "/data/data/com.termux/files/usr/bin/claude"
        }
        for (p in candidates) {
            if (runCatching { File(p).isFile }.getOrDefault(false)) return p
        }
        if (checkShell) {
            for (p in candidates) {
                val (rc, out) = runCommandAcrossRunners(listOf(p, "--version"), timeoutSec = 10, backendId = id)
                if (rc == 0 && out.isNotBlank()) return p
            }
        }
        return stateOf(id).binOrPkgPath.takeIf { it.isNotBlank() && stateOf(id).installed }.orEmpty()
    }

    fun detectCodexBinPath(shizukuReady: Boolean = isAnyShellRunnerReady()): String =
        detectBackendBinPath(OfficialBackendId.CODEX, CODEX_BIN_REL, "libcodex_cli.so", shizukuReady)

    private fun runCommandAcrossRunners(
        cmd: List<String>,
        cwd: String = "",
        env: Map<String, String> = emptyMap(),
        stdinText: String = "",
        timeoutSec: Int = 60,
        backendId: OfficialBackendId? = null,
        onLine: ((String) -> Unit)? = null
    ): Pair<Int, String> {
        val exe = cmd.firstOrNull().orEmpty()
        val nativeDir = ctx?.applicationInfo?.nativeLibraryDir.orEmpty()
        val isPackagedLib = nativeDir.isNotBlank() && exe.startsWith(nativeDir) && File(exe).isFile

        // 0. Built-in Debian ARM64 PRoot Linux container (isolated per-backend HOME/tmp/config!)
        val lx = linux
        if (lx != null && lx.isRootfsReady() && (exe.startsWith("linux:") || isPackagedLib)) {
            val guestExe = when {
                exe.startsWith("linux:") -> exe.removePrefix("linux:")
                isPackagedLib -> "/dra_libs/${File(exe).name}"
                else -> exe
            }
            val guestCmd = listOf(guestExe) + cmd.drop(1)
            val script = guestCmd.joinToString(" ") { shellSq(it) }
            val guestCwd = "/workspace"
            val guestEnv = LinkedHashMap<String, String>()
            env.forEach { (k, v) ->
                if (k != "HOME" && k != "CODEX_HOME" && k != "TERM" && k != "PATH" && k != "LD_LIBRARY_PATH") {
                    guestEnv[k] = v
                }
            }
            val resolvedId = backendId ?: when {
                guestExe.contains("codex", true) -> OfficialBackendId.CODEX
                guestExe.contains("dsh", true) -> OfficialBackendId.DSH
                guestExe.contains("agy", true) -> OfficialBackendId.ANTIGRAVITY
                guestExe.contains("claude", true) -> OfficialBackendId.CLAUDE_CODE
                else -> null
            }
            return if (resolvedId != null) {
                val isStatusPoll = script.contains("login status") || script.contains("auth status")
                lx.execForBackend(
                    id = resolvedId,
                    bashScript = script,
                    guestWorkDir = guestCwd,
                    extraEnv = guestEnv,
                    stdinText = stdinText,
                    timeoutSec = timeoutSec,
                    quiet = isStatusPoll,
                    onLine = onLine
                )
            } else {
                lx.execInLinux(
                    bashScript = script,
                    guestWorkDir = guestCwd,
                    extraEnv = guestEnv,
                    stdinText = stdinText,
                    timeoutSec = timeoutSec,
                    onLine = onLine
                )
            }
        }

        // 1. Direct in-app execution when packaged inside nativeLibraryDir (Full edition apk_data_file)
        if (isPackagedLib) {
            val direct = runCatching {
                val pb = ProcessBuilder(cmd)
                if (cwd.isNotBlank() && File(cwd).isDirectory) pb.directory(File(cwd))
                pb.redirectErrorStream(true)
                val pe = pb.environment()
                env.forEach { (k, v) -> pe[k] = v }
                val proc = pb.start()
                if (stdinText.isNotEmpty()) {
                    proc.outputStream.use { os ->
                        os.write(stdinText.toByteArray(Charsets.UTF_8))
                        os.flush()
                    }
                } else {
                    runCatching { proc.outputStream.close() }
                }
                val sb = StringBuilder()
                proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                    seq.forEach { ln ->
                        sb.append(ln).append('\n')
                        onLine?.invoke(ln)
                    }
                }
                val finished = proc.waitFor(timeoutSec.toLong().coerceIn(5L, 300L), java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    -2 to "${sb}\n[Timeout after ${timeoutSec}s]"
                } else {
                    proc.exitValue() to sb.toString()
                }
            }
            if (direct.isSuccess) return direct.getOrThrow()
            val errMsg = direct.exceptionOrNull()?.message.orEmpty()
            // Fall through to Shizuku/Wireless ADB only if OS SELinux denied exec
            if (!errMsg.contains("Permission denied", true) && !errMsg.contains("error=13", true)) {
                return -1 to errMsg
            }
        }

        // 2. Shizuku Binder shell UID 2000
        if (virtualDisplay != null && virtualDisplay.isShizukuBinderAlive() && virtualDisplay.hasShizukuPermission()) {
            return virtualDisplay.runBackendCommand(cmd, cwd, env, stdinText, timeoutSec, onLine ?: {})
        }

        // 3. Built-in Wireless ADB Loopback (no PC, no external Shizuku app)
        val wad = wirelessAdb
        if (wad != null && wad.isConnected()) {
            val baseCmd = buildString {
                if (cwd.isNotBlank()) append("cd ").append(shellSq(cwd)).append(" && ")
                env.forEach { (k, v) ->
                    if (k.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                        append(k).append('=').append(shellSq(v)).append(' ')
                    }
                }
                append(cmd.joinToString(" ") { shellSq(it) })
            }
            val shellScript = if (stdinText.isNotBlank()) {
                val b64 = Base64.getEncoder().encodeToString(stdinText.toByteArray(Charsets.UTF_8))
                "printf '%s' '$b64' | base64 -d | ($baseCmd)"
            } else baseCmd
            val (rc, out) = wad.runShell(shellScript, timeoutMs = timeoutSec * 1000)
            if (onLine != null && out.isNotBlank()) {
                out.lines().forEach { onLine(it) }
            }
            return rc to out
        }

        return -1 to "No active native executor (enable Full edition direct exec, Built-in Wireless ADB, or Shizuku)."
    }

    private fun stageBinaryAcrossRunners(relBin: String, localBin: File): Pair<Boolean, String> {
        if (virtualDisplay != null && virtualDisplay.isShizukuBinderAlive() && virtualDisplay.hasShizukuPermission()) {
            return virtualDisplay.stageBackendFile(relBin, localBin, executable = true)
        }
        val wad = wirelessAdb
        if (wad != null && wad.isConnected()) {
            val tmpPub = File("/storage/emulated/0/Download/Drawork/.stage_${localBin.name}")
            return runCatching {
                tmpPub.parentFile?.mkdirs()
                localBin.copyTo(tmpPub, overwrite = true)
                val dst = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$relBin"
                val dstDir = File(dst).parentFile?.absolutePath ?: PhoneUseUserService.BACKEND_ROOT_DIR
                val cmd = "mkdir -p ${shellSq(dstDir)} && cp ${shellSq(tmpPub.absolutePath)} ${shellSq(dst)} && chmod 755 ${shellSq(dst)} && rm -f ${shellSq(tmpPub.absolutePath)}"
                val (rc, out) = wad.runShell(cmd, timeoutMs = 20_000)
                if (rc == 0) true to dst else false to "Wireless ADB stage rc=$rc: $out"
            }.getOrElse { e ->
                false to (e.message ?: "Wireless ADB stage failed")
            }
        }
        return false to "Wireless ADB / Shizuku required to stage runtime binary."
    }

    private fun shellSq(raw: String): String = "'" + raw.replace("'", "'\"'\"'") + "'"

    private fun backendHomeDir(rel: String): File {
        val shellBase = File("${PhoneUseUserService.BACKEND_ROOT_DIR}/$rel")
        return if (isAnyShellRunnerReady() && !detectNativeLibFile("libcodex_cli.so")?.let { true }.let { it == true }) {
            shellBase
        } else {
            val localBase = File(ctx?.filesDir ?: ws.baseDir, "official_backends/$rel")
            localBase.mkdirs()
            localBase
        }
    }

    private fun ensureBundledDshUnpacked(): Boolean {
        val root = runtimes?.nodeModulesDir() ?: return false
        val targetCheck = File(root, "@deepseek-ai/dsh-sdk-minimal/package.json")
        if (targetCheck.isFile) return true
        val am = ctx?.assets ?: return false
        return runCatching {
            val destParent = root.parentFile ?: return false
            destParent.mkdirs()
            am.open(DSH_BUNDLE_ASSET).use { assetStream ->
                java.util.zip.ZipInputStream(BufferedInputStream(assetStream, 32768)).use { zis ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val outFile = File(destParent, entry.name)
                        if (!outFile.canonicalPath.startsWith(destParent.canonicalPath + File.separator)) continue
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val n = zis.read(buf)
                                    if (n <= 0) break
                                    fos.write(buf, 0, n)
                                }
                            }
                        }
                    }
                }
            }
            targetCheck.isFile
        }.getOrDefault(false)
    }

    private fun detectDshPackageDir(): File? {
        ensureBundledDshUnpacked()
        val root = runtimes?.nodeModulesDir() ?: return null
        val minimal = File(root, "@deepseek-ai/dsh-sdk-minimal/package.json")
        if (minimal.isFile) return minimal.parentFile
        val cli = File(root, "@deepseek-ai/dsh/package.json")
        if (cli.isFile) return cli.parentFile
        return null
    }

    private fun codexHomeDirPath(): String = backendHomeDir(CODEX_HOME_REL).absolutePath

    private fun codexEnv(apiKeyOverride: String = ""): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        env["HOME"] = codexHomeDirPath()
        env["CODEX_HOME"] = codexHomeDirPath()
        env["TERM"] = "dumb"
        val key = apiKeyOverride.ifBlank { getSecret("openai_api_key") }
        if (key.isNotBlank()) env["OPENAI_API_KEY"] = key
        env.putAll(PhoneHttp.resolveProxyEnvMap())
        return env
    }

    // ── Codex Install + Official Account Auth + Auto Model Sync ───────────────

    fun installOfficialCodex(
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val existing = detectCodexBinPath(true)
        if (existing.isNotBlank()) {
            val st = refreshCodexAccountAndModels()
            return Result.success(st)
        }
        if (!isAnyShellRunnerReady()) {
            return Result.failure(IllegalStateException("Codex CLI needs Full Edition or Built-in Wireless ADB / Shizuku active to stage downloaded binaries."))
        }

        onProgress("resolve", 0.08f, "Fetching @openai/codex@$CODEX_NPM_VER_ARM64 metadata…")
        val metaUrls = EngineNodeNpmHelpers.resolveNpmMetaUrls(CODEX_NPM_PKG, CODEX_NPM_VER_ARM64, preferMirror = true)
        var tarballUrl = ""
        var resolvedVer = CODEX_NPM_VER_ARM64
        for (u in metaUrls) {
            val resp = PhoneHttp.call(u, maxBytes = 10_000_000L, connectTimeoutMs = 15_000, readTimeoutMs = 30_000)
            if (!resp.ok) continue
            val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: continue
            val verObj = EngineNodeNpmHelpers.extractNpmVersionObject(doc, CODEX_NPM_VER_ARM64) ?: continue
            resolvedVer = verObj.first
            val dist = verObj.second["dist"] as? Map<*, *> ?: continue
            val tb = HarnessCore.mapStr(dist, "tarball")
            if (EngineNodeNpmHelpers.isTrustedNpmTarball(tb)) {
                tarballUrl = tb
                break
            }
        }
        if (tarballUrl.isBlank()) {
            return Result.failure(IllegalStateException("Could not resolve official @openai/codex tarball URL. Check network/proxy."))
        }

        val cacheDir = ctx?.cacheDir ?: ws.baseDir
        val tgzTmp = File(cacheDir, "codex_official.tgz")
        val binTmp = File(cacheDir, "codex_bin_extracted")
        return try {
            onProgress("download", 0.25f, "Downloading official @openai/codex ($resolvedVer)…")
            val dl = PhoneHttp.call(tarballUrl, maxBytes = 250_000_000L, connectTimeoutMs = 20_000, readTimeoutMs = 180_000)
            if (!dl.ok || dl.bytes.isEmpty()) {
                return Result.failure(IllegalStateException("Download failed: HTTP ${dl.code} ${dl.err}"))
            }
            tgzTmp.writeBytes(dl.bytes)

            onProgress("extract", 0.68f, "Extracting static musl arm64 binary…")
            val got = extractTarGzMembers(
                tgzTmp,
                mapOf("vendor/aarch64-unknown-linux-musl/bin/codex" to binTmp)
            )
            if (got.isEmpty() || !binTmp.isFile || binTmp.length() < 1_000_000L) {
                return Result.failure(IllegalStateException("Codex binary missing inside npm archive"))
            }

            onProgress("stage", 0.85f, "Staging official Codex binary…")
            val (ok, detail) = stageBinaryAcrossRunners(CODEX_BIN_REL, binTmp)
            if (!ok) return Result.failure(IllegalStateException("Failed staging Codex binary: $detail"))

            val stagedPath = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$CODEX_BIN_REL"
            val (rc, verOut) = runCommandAcrossRunners(listOf(stagedPath, "--version"), timeoutSec = 15)
            if (rc != 0) {
                return Result.failure(IllegalStateException("Codex self-test failed (rc=$rc): $verOut"))
            }
            val verLabel = verOut.trim().lines().lastOrNull { it.contains("codex", true) }?.trim().orEmpty()
            synchronized(lock) {
                states[OfficialBackendId.CODEX] = stateOf(OfficialBackendId.CODEX).copy(
                    installed = true,
                    version = verLabel.ifBlank { "codex-cli $resolvedVer" },
                    binOrPkgPath = stagedPath,
                    lastError = ""
                )
                saveStateLocked()
            }
            onProgress("done", 1.0f, "Official Codex ready ($verLabel)")
            Result.success(refreshCodexAccountAndModels())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tgzTmp.delete() }
            runCatching { binTmp.delete() }
        }
    }

    fun startCodexDeviceLogin(): Result<Pair<String, String>> {
        val bin = detectCodexBinPath(true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Install Official Codex CLI or use Full Edition first."))
        val env = codexEnv()
        val (rc, out) = runCommandAcrossRunners(
            cmd = listOf(bin, "login", "--device-auth"),
            env = env,
            timeoutSec = 25
        )
        val parsed = parseCodexDeviceAuth(out)
        if (parsed != null) {
            synchronized(lock) {
                states[OfficialBackendId.CODEX] = stateOf(OfficialBackendId.CODEX).copy(
                    installed = true,
                    binOrPkgPath = bin,
                    deviceAuthUrl = parsed.first,
                    deviceAuthCode = parsed.second,
                    lastError = ""
                )
                saveStateLocked()
            }
            return Result.success(parsed)
        }
        return if (rc == 0 && out.contains("Logged in", ignoreCase = true)) {
            refreshCodexAccountAndModels()
            Result.success(CODEX_DEVICE_URL to "ALREADY_LOGGED_IN")
        } else {
            Result.failure(IllegalStateException("Unable to read Codex device code: ${stripAnsi(out).take(220)}"))
        }
    }

    internal data class ModelProbeOutcome(
        val ok: Boolean,
        val httpCode: Int = 0,
        val models: List<BackendModelInfo> = emptyList(),
        val error: String = ""
    )

    private fun formatApiKeyVerifyFailure(providerName: String, probe: ModelProbeOutcome): String = when {
        probe.httpCode == 401 || probe.httpCode == 403 ->
            "$providerName API Key 无效或无权限 (HTTP ${probe.httpCode})，请检查 Key 是否填写正确。"
        probe.httpCode == 400 ->
            "$providerName API Key 格式被官方拒绝 (HTTP 400): ${probe.error.take(160)}"
        probe.httpCode > 0 ->
            "$providerName 鉴权校验失败 (HTTP ${probe.httpCode}): ${probe.error.take(160)}"
        else ->
            "无法连接 $providerName 官方接口完成验真，请检查网络或代理设置 (${probe.error.take(160)})。"
    }

    fun loginCodexWithApiKey(apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("API Key is required."))
        // Fail-closed online verification: never store key or mark signedIn before OpenAI accepts it
        val probe = probeOpenAiModelsLive(clean)
        if (!probe.ok) {
            return Result.failure(IllegalStateException(formatApiKeyVerifyFailure("OpenAI", probe)))
        }
        val models = probe.models
        setSecret("openai_api_key", clean)
        val bin = detectCodexBinPath()
        if (bin.isNotBlank()) {
            runCommandAcrossRunners(
                cmd = listOf(bin, "login", "--with-api-key"),
                env = codexEnv(clean),
                stdinText = "$clean\n",
                timeoutSec = 20
            )
        }
        val st = synchronized(lock) {
            val cur = stateOf(OfficialBackendId.CODEX)
            val updated = cur.copy(
                authMode = "api_key",
                signedIn = true,
                accountLabel = "API Key (${maskKey(clean)})",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
            states[OfficialBackendId.CODEX] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    fun refreshCodexAccountAndModels(): BackendClientState {
        val bin = detectCodexBinPath(true)
        var signedIn = false
        var authMode = stateOf(OfficialBackendId.CODEX).authMode
        var acctLabel = stateOf(OfficialBackendId.CODEX).accountLabel
        val models = ArrayList<BackendModelInfo>()

        if (bin.isNotBlank()) {
            val (rc, statusOut) = runCommandAcrossRunners(listOf(bin, "login", "status"), env = codexEnv(), timeoutSec = 15)
            val clean = stripAnsi(statusOut).trim()
            if (rc == 0 && (clean.contains("Logged in", true) || clean.contains("ChatGPT", true) || clean.contains("API", true))) {
                signedIn = true
                authMode = if (clean.contains("ChatGPT", true)) "account" else if (authMode == "api_key") "api_key" else "account"
                acctLabel = clean.lines().lastOrNull { !it.startsWith("WARNING:") && it.isNotBlank() }?.take(64) ?: "ChatGPT Account"
            }
            val isoCodexCache = linux?.let { File(it.hostBackendHome(OfficialBackendId.CODEX), ".codex/models_cache.json") }
            val cacheFile = listOfNotNull(isoCodexCache, File(codexHomeDirPath(), "models_cache.json"))
                .firstOrNull { it.isFile }
            val cacheJson = if (cacheFile != null) runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrDefault("")
            else virtualDisplay?.readBackendFile("$CODEX_HOME_REL/models_cache.json").orEmpty()
            if (cacheJson.isNotBlank()) {
                models += parseCodexModelsCache(cacheJson)
            }
            if (signedIn && models.isEmpty()) {
                models += listOf(
                    BackendModelInfo("gpt-5.4", "GPT-5.4 (Codex)", 400_000, true, "official_catalog"),
                    BackendModelInfo("gpt-5.3-codex", "GPT-5.3 Codex", 256_000, true, "official_catalog"),
                    BackendModelInfo("o4-mini", "o4-mini", 200_000, true, "official_catalog")
                )
            }
        }

        val apiKey = getSecret("openai_api_key")
        if (apiKey.isNotBlank()) {
            val live = fetchOpenAiModelsLive(apiKey)
            if (live.isNotEmpty()) {
                signedIn = true
                if (authMode == "none") authMode = "api_key"
                if (acctLabel.isBlank()) acctLabel = "API Key (${maskKey(apiKey)})"
                live.forEach { lm -> if (models.none { it.id == lm.id }) models += lm }
            }
        }

        return synchronized(lock) {
            val cur = stateOf(OfficialBackendId.CODEX)
            val mergedModels = if (signedIn) models.ifEmpty { cur.models } else emptyList()
            val nextSel = if (signedIn) {
                cur.selectedModelId.takeIf { id -> mergedModels.any { it.id == id } }
                    ?: mergedModels.firstOrNull()?.id.orEmpty()
            } else ""
            val updated = cur.copy(
                installed = bin.isNotBlank(),
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                authMode = if (signedIn) authMode else "none",
                signedIn = signedIn,
                accountLabel = if (signedIn) acctLabel else "",
                quotaSummary = if (signedIn) cur.quotaSummary else "",
                models = mergedModels,
                selectedModelId = nextSel,
                deviceAuthCode = if (signedIn) "" else cur.deviceAuthCode,
                lastSyncedAt = System.currentTimeMillis()
            )
            states[OfficialBackendId.CODEX] = updated
            saveStateLocked()
            updated
        }
    }

    private fun probeOpenAiModelsLive(apiKey: String): ModelProbeOutcome {
        val resp = PhoneHttp.call(
            rawUrl = "https://api.openai.com/v1/models",
            extraHeaders = mapOf("Authorization" to "Bearer $apiKey"),
            maxBytes = 2_000_000L,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 20_000
        )
        if (!resp.ok) {
            val errTxt = extractBridgePayloadError(JsonCodec.parseOrNull(resp.text) as? Map<*, *>)
                ?: resp.err.ifBlank { resp.text.take(180) }
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = errTxt)
        }
        val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Invalid JSON response")
        val payloadErr = extractBridgePayloadError(doc)
        if (payloadErr != null) {
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = payloadErr)
        }
        val data = doc["data"] as? List<*>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Missing models array")
        val list = data.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) return@mapNotNull null
            val low = id.lowercase()
            if (low.contains("gpt") || low.contains("codex") || low.startsWith("o1") || low.startsWith("o3") || low.startsWith("o4")) {
                BackendModelInfo(
                    id = id,
                    displayName = id,
                    contextWindow = if (low.contains("codex") || low.contains("gpt-5") || low.contains("o3") || low.contains("o4")) 200_000 else 128_000,
                    supportsReasoning = low.contains("o1") || low.contains("o3") || low.contains("o4") || low.contains("codex") || low.contains("gpt-5"),
                    source = "account_live"
                )
            } else null
        }.sortedWith(compareByDescending<BackendModelInfo> { it.id.contains("codex") || it.id.contains("gpt-5") }.thenBy { it.id })
        return if (list.isEmpty()) {
            ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Account returned 0 eligible OpenAI models")
        } else {
            ModelProbeOutcome(ok = true, httpCode = resp.code, models = list)
        }
    }

    private fun fetchOpenAiModelsLive(apiKey: String): List<BackendModelInfo> = probeOpenAiModelsLive(apiKey).models

    // ── DSH (@deepseek-ai/dsh) Install + Official Auth + Auto Model Sync ────

    fun installOfficialDsh(
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val rt = runtimes ?: return Result.failure(IllegalStateException("Node.js runtime manager unavailable"))
        onProgress("install", 0.2f, "Installing official $DSH_NPM_PKG@$DSH_NPM_VER…")
        val out = rt.installTool(
            mapOf("package" to DSH_NPM_PKG, "version" to DSH_NPM_VER),
            onProgress = onProgress
        )
        if (!out.ok) {
            synchronized(lock) {
                states[OfficialBackendId.DSH] = stateOf(OfficialBackendId.DSH).copy(lastError = out.body)
                saveStateLocked()
            }
            return Result.failure(IllegalStateException(out.body))
        }
        val pkgDir = detectDshPackageDir()
        synchronized(lock) {
            states[OfficialBackendId.DSH] = stateOf(OfficialBackendId.DSH).copy(
                installed = pkgDir != null,
                version = DSH_NPM_VER,
                binOrPkgPath = pkgDir?.absolutePath.orEmpty(),
                lastError = ""
            )
            saveStateLocked()
        }
        return Result.success(refreshDshAccountAndModels())
    }

    fun connectDshWithApiKey(apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("DeepSeek API Key is required."))
        val (models, quota, err) = fetchDeepSeekModelsAndBalance(clean, useAccountHeader = false)
        if (models.isEmpty() || err.isNotBlank()) {
            return Result.failure(IllegalStateException("DeepSeek 鉴权校验失败: ${err.ifBlank { "未返回可用模型列表，请检查 Key 或网络" }}"))
        }
        setSecret("deepseek_api_key", clean)
        val pkgDir = detectDshPackageDir()
        val st = synchronized(lock) {
            val cur = stateOf(OfficialBackendId.DSH)
            val nextSel = cur.selectedModelId.takeIf { id -> models.any { it.id == id } }
                ?: models.firstOrNull()?.id ?: "deepseek-chat"
            val updated = cur.copy(
                installed = pkgDir != null || cur.installed,
                version = if (pkgDir != null) DSH_NPM_VER else cur.version,
                binOrPkgPath = pkgDir?.absolutePath ?: cur.binOrPkgPath,
                authMode = "api_key",
                signedIn = true,
                accountLabel = "DeepSeek API (${maskKey(clean)})",
                quotaSummary = quota,
                models = models,
                selectedModelId = nextSel,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
            states[OfficialBackendId.DSH] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    fun connectDshDesktopHost(hostUrl: String, token: String): Result<BackendClientState> {
        val base = hostUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Host URL must start with http:// or https://"))
        }
        val headers = if (token.isNotBlank()) mapOf("Authorization" to "Bearer ${token.trim()}") else emptyMap()
        val resp = PhoneHttp.call(
            rawUrl = "$base/health",
            extraHeaders = headers,
            maxBytes = 256_000L,
            connectTimeoutMs = 6_000,
            readTimeoutMs = 8_000
        )
        if (!resp.ok) {
            return Result.failure(IllegalStateException("Cannot reach Official DSH Host at $base: HTTP ${resp.code} ${resp.err}"))
        }
        if (token.isNotBlank()) setSecret("dsh_desktop_token", token.trim())
        val models = listOf(
            BackendModelInfo("deepseek-chat", "DeepSeek V3 (DSH Host)", 128_000, false, "account_live"),
            BackendModelInfo("deepseek-reasoner", "DeepSeek R1 (DSH Host)", 128_000, true, "account_live")
        )
        val st = synchronized(lock) {
            val cur = stateOf(OfficialBackendId.DSH)
            val updated = cur.copy(
                installed = true,
                authMode = "desktop_host",
                signedIn = true,
                accountLabel = "DSH Host (${base.removePrefix("http://").removePrefix("https://")})",
                quotaSummary = "Official Desktop DSH Connected",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: "deepseek-chat",
                desktopHostUrl = base,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
            states[OfficialBackendId.DSH] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    private fun extractDshAccountTokenFromIsolatedHome(): String {
        val lx = linux ?: return ""
        if (!lx.isRootfsReady()) return ""
        val candidates = listOf(
            File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/.credentials.yaml"),
            File(lx.rootfsDir, "root/.dsh/.credentials.yaml")
        )
        for (f in candidates) {
            if (!f.isFile) continue
            val text = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
            if (text.isBlank()) continue
            // Official DSH stores account login under `deepseek-account-platform/default` with `token: <value>`
            val idx = text.indexOf("deepseek-account-platform/default")
            if (idx >= 0) {
                val section = text.substring(idx, minOf(text.length, idx + 800))
                val tok = Regex("""(?m)^\s*token\s*:\s*['"]?([A-Za-z0-9._~+/=-]{12,})['"]?""")
                    .find(section)?.groupValues?.getOrNull(1).orEmpty()
                if (tok.isNotBlank()) return tok
            }
            val fallbackTok = Regex("""(?i)(?:auth_token|account_token)\s*:\s*['"]?([A-Za-z0-9._~+/=-]{16,})['"]?""")
                .find(text)?.groupValues?.getOrNull(1).orEmpty()
            if (fallbackTok.isNotBlank()) return fallbackTok
        }
        return ""
    }

    fun refreshDshAccountAndModels(): BackendClientState {
        val cur = stateOf(OfficialBackendId.DSH)
        val pkgDir = detectDshPackageDir()
        val linuxDshBin = detectLinuxGuestBin(OfficialBackendId.DSH)
        val dshAccountToken = extractDshAccountTokenFromIsolatedHome()
        val linuxDshSignedIn = dshAccountToken.isNotBlank()
        if (dshAccountToken.isNotBlank()) {
            val (acctModels, acctQuota, _) = fetchDeepSeekModelsAndBalance(dshAccountToken, useAccountHeader = true)
            if (acctModels.isNotEmpty()) {
                return synchronized(lock) {
                    val updated = cur.copy(
                        installed = pkgDir != null || linuxDshBin.isNotBlank() || cur.installed,
                        version = DSH_NPM_VER,
                        binOrPkgPath = linuxDshBin.ifBlank { pkgDir?.absolutePath ?: cur.binOrPkgPath },
                        authMode = "account",
                        signedIn = true,
                        accountLabel = "DeepSeek Account (DSH)",
                        quotaSummary = acctQuota,
                        models = acctModels,
                        selectedModelId = cur.selectedModelId.takeIf { id -> acctModels.any { it.id == id } } ?: acctModels.first().id,
                        lastSyncedAt = System.currentTimeMillis(),
                        lastError = ""
                    )
                    states[OfficialBackendId.DSH] = updated
                    saveStateLocked()
                    updated
                }
            }
        }
        val key = getSecret("deepseek_api_key")
        if (key.isNotBlank()) {
            val (models, quota, err) = fetchDeepSeekModelsAndBalance(key, useAccountHeader = false)
            if (models.isNotEmpty()) {
                return synchronized(lock) {
                    val updated = cur.copy(
                        installed = pkgDir != null || linuxDshBin.isNotBlank() || cur.installed,
                        binOrPkgPath = linuxDshBin.ifBlank { pkgDir?.absolutePath ?: cur.binOrPkgPath },
                        authMode = "api_key",
                        signedIn = true,
                        accountLabel = "DeepSeek API (${maskKey(key)})",
                        quotaSummary = quota,
                        models = models,
                        selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                        lastSyncedAt = System.currentTimeMillis(),
                        lastError = err
                    )
                    states[OfficialBackendId.DSH] = updated
                    saveStateLocked()
                    updated
                }
            }
        }
        val dshDefaultModels = listOf(
            BackendModelInfo("deepseek-chat", "DeepSeek V3 (DSH)", 128_000, false, "official_catalog"),
            BackendModelInfo("deepseek-reasoner", "DeepSeek R1 (DSH)", 128_000, true, "official_catalog")
        )
        return synchronized(lock) {
            val effectiveSignedIn = linuxDshSignedIn || (cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank())
            val mergedModels = if (effectiveSignedIn) cur.models.ifEmpty { dshDefaultModels } else emptyList()
            val updated = cur.copy(
                installed = pkgDir != null || linuxDshBin.isNotBlank() || (cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank()),
                version = if (pkgDir != null || linuxDshBin.isNotBlank()) DSH_NPM_VER else cur.version,
                binOrPkgPath = linuxDshBin.ifBlank { pkgDir?.absolutePath ?: cur.binOrPkgPath },
                authMode = when {
                    linuxDshSignedIn -> "account"
                    cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank() -> "desktop_host"
                    else -> "none"
                },
                signedIn = effectiveSignedIn,
                accountLabel = when {
                    linuxDshSignedIn -> cur.accountLabel.ifBlank { "DeepSeek Account (DSH)" }
                    effectiveSignedIn -> cur.accountLabel
                    else -> ""
                },
                quotaSummary = if (effectiveSignedIn) cur.quotaSummary else "",
                models = mergedModels,
                selectedModelId = if (effectiveSignedIn) {
                    cur.selectedModelId.takeIf { id -> mergedModels.any { it.id == id } } ?: mergedModels.firstOrNull()?.id.orEmpty()
                } else "",
                lastSyncedAt = System.currentTimeMillis()
            )
            states[OfficialBackendId.DSH] = updated
            saveStateLocked()
            updated
        }
    }

    private fun fetchDeepSeekModelsAndBalance(
        tokenOrKey: String,
        useAccountHeader: Boolean
    ): Triple<List<BackendModelInfo>, String, String> {
        val hdrs = if (useAccountHeader) mapOf("x-dsh-auth-token" to tokenOrKey)
        else mapOf("Authorization" to "Bearer $tokenOrKey")
        val mResp = PhoneHttp.call(
            rawUrl = "https://api.deepseek.com/models",
            extraHeaders = hdrs,
            maxBytes = 512_000L,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000
        )
        if (!mResp.ok) {
            return Triple(emptyList(), "", "HTTP ${mResp.code} ${mResp.err}".trim())
        }
        val doc = JsonCodec.parseOrNull(mResp.text) as? Map<*, *> ?: return Triple(emptyList(), "", "Invalid response")
        val data = doc["data"] as? List<*> ?: emptyList<Any>()
        val models = data.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) return@mapNotNull null
            val reason = id.contains("reasoner", ignoreCase = true) || id.contains("r1", ignoreCase = true)
            BackendModelInfo(
                id = id,
                displayName = if (reason) "$id (Thinking)" else id,
                contextWindow = 128_000,
                supportsReasoning = reason,
                source = "account_live"
            )
        }

        var quotaText = ""
        val bResp = PhoneHttp.call(
            rawUrl = "https://api.deepseek.com/user/balance",
            extraHeaders = hdrs,
            maxBytes = 64_000L,
            connectTimeoutMs = 8_000,
            readTimeoutMs = 10_000
        )
        if (bResp.ok) {
            val bDoc = JsonCodec.parseOrNull(bResp.text) as? Map<*, *>
            val infos = bDoc?.get("balance_infos") as? List<*>
            val first = infos?.firstOrNull() as? Map<*, *>
            if (first != null) {
                val cur = HarnessCore.mapStr(first, "currency", "CNY")
                val tot = HarnessCore.mapStr(first, "total_balance")
                if (tot.isNotBlank()) quotaText = "$tot $cur"
            }
        }
        return Triple(models, quotaText, "")
    }

    fun isDshOnDeviceApiMode(): Boolean {
        val st = stateOf(OfficialBackendId.DSH)
        if (!st.signedIn) return false
        if (st.authMode == "api_key" && getSecret("deepseek_api_key").isNotBlank()) return true
        if (st.authMode == "account" && extractDshAccountTokenFromIsolatedHome().isNotBlank()) return true
        return false
    }

    fun dshEndpointForTurn(modelOverride: String = "", effort: String = ""): LlmEndpointConfig? {
        val apiKey = getSecret("deepseek_api_key")
        val acctToken = if (apiKey.isBlank()) extractDshAccountTokenFromIsolatedHome() else ""
        val token = apiKey.ifBlank { acctToken }
        if (token.isBlank()) return null
        val st = stateOf(OfficialBackendId.DSH)
        val model = modelOverride.ifBlank { st.selectedModelId }.ifBlank { st.models.firstOrNull()?.id ?: "deepseek-chat" }
        val eff = effort.ifBlank { if (model.contains("reasoner", true)) "high" else "" }
        return LlmEndpointConfig(
            url = "https://api.deepseek.com/v1/chat/completions",
            fallbackUrl = "",
            apiKeyOrBearer = token,
            modelId = model,
            protocol = if (apiKey.isNotBlank()) "openai-completions" else "dsh-account",
            effort = eff,
            maxTokens = 8192,
            deviceId = ""
        )
    }

    // ── Antigravity (agy Android ARM64) & Claude Code CLI & Universal Desktop Bridge ──

    private fun agyEnv(apiKeyOverride: String = ""): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        env["HOME"] = backendHomeDir(AGY_HOME_REL).absolutePath
        env["TERM"] = "dumb"
        val key = apiKeyOverride.ifBlank { getSecret("gemini_api_key") }
        if (key.isNotBlank()) env["GEMINI_API_KEY"] = key
        env.putAll(PhoneHttp.resolveProxyEnvMap())
        return env
    }

    private fun claudeEnv(apiKeyOverride: String = ""): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        env["HOME"] = backendHomeDir(CLAUDE_HOME_REL).absolutePath
        env["TERM"] = "dumb"
        val key = apiKeyOverride.ifBlank { getSecret("anthropic_api_key") }
        if (key.isNotBlank()) env["ANTHROPIC_API_KEY"] = key
        env.putAll(PhoneHttp.resolveProxyEnvMap())
        return env
    }

    fun installOfficialAntigravity(
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val existing = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", true)
        if (existing.isNotBlank()) {
            return Result.success(refreshAntigravityAccountAndModels())
        }
        if (!isAnyShellRunnerReady()) {
            return Result.failure(IllegalStateException("Antigravity CLI needs Full Edition or Built-in Wireless ADB / Shizuku active to run native binary."))
        }
        onProgress("resolve", 0.08f, "Fetching official Antigravity (android_arm64) manifest…")
        val man = PhoneHttp.call(AGY_MANIFEST_URL, maxBytes = 128_000L, connectTimeoutMs = 15_000, readTimeoutMs = 20_000)
        if (!man.ok) return Result.failure(IllegalStateException("Failed to fetch Antigravity manifest: HTTP ${man.code} ${man.err}"))
        val doc = JsonCodec.parseOrNull(man.text) as? Map<*, *> ?: return Result.failure(IllegalStateException("Invalid Antigravity manifest JSON"))
        val ver = HarnessCore.mapStr(doc, "version", "1.5.32")
        val url = HarnessCore.mapStr(doc, "url")
        if (!url.startsWith("https://")) return Result.failure(IllegalStateException("Missing Antigravity download URL"))

        val cacheDir = ctx?.cacheDir ?: ws.baseDir
        val tgzTmp = File(cacheDir, "agy_android.tar.gz")
        val binTmp = File(cacheDir, "agy_bin_extracted")
        return try {
            onProgress("download", 0.25f, "Downloading Antigravity $ver (android_arm64)…")
            val dl = PhoneHttp.call(url, maxBytes = 250_000_000L, connectTimeoutMs = 20_000, readTimeoutMs = 180_000)
            if (!dl.ok || dl.bytes.isEmpty()) {
                return Result.failure(IllegalStateException("Download failed: HTTP ${dl.code} ${dl.err}"))
            }
            tgzTmp.writeBytes(dl.bytes)
            onProgress("extract", 0.68f, "Extracting Antigravity Android ARM64 binary…")
            val got = extractTarGzMembers(tgzTmp, mapOf("antigravity" to binTmp))
            if (got.isEmpty() || !binTmp.isFile || binTmp.length() < 1_000_000L) {
                return Result.failure(IllegalStateException("antigravity binary missing in tarball"))
            }
            onProgress("stage", 0.85f, "Staging Antigravity binary…")
            val (ok, detail) = stageBinaryAcrossRunners(AGY_BIN_REL, binTmp)
            if (!ok) return Result.failure(IllegalStateException("Stage failed: $detail"))
            val stagedPath = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$AGY_BIN_REL"
            val (rc, verOut) = runCommandAcrossRunners(listOf(stagedPath, "--version"), env = agyEnv(), timeoutSec = 15)
            if (rc != 0) {
                return Result.failure(IllegalStateException("Antigravity self-test failed (rc=$rc): ${stripAnsi(verOut).take(220)}"))
            }
            val parsedVer = stripAnsi(verOut).lines().lastOrNull { it.contains(".") }?.trim().orEmpty().ifBlank { ver }
            synchronized(lock) {
                states[OfficialBackendId.ANTIGRAVITY] = stateOf(OfficialBackendId.ANTIGRAVITY).copy(
                    installed = true,
                    version = parsedVer,
                    binOrPkgPath = stagedPath,
                    lastError = ""
                )
                saveStateLocked()
            }
            onProgress("done", 1.0f, "Antigravity $parsedVer ready")
            Result.success(refreshAntigravityAccountAndModels())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tgzTmp.delete() }
            runCatching { binTmp.delete() }
        }
    }

    fun startAntigravityWebLogin(): Result<String> {
        val bin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Install Antigravity CLI or use Full Edition first."))
        val (rc, out) = runCommandAcrossRunners(
            cmd = listOf(bin, "login", "--no-browser"),
            env = agyEnv(),
            stdinText = "\n",
            timeoutSec = 20
        )
        val url = parseAntigravityAuthUrl(out)
        if (url.isNotBlank()) {
            synchronized(lock) {
                states[OfficialBackendId.ANTIGRAVITY] = stateOf(OfficialBackendId.ANTIGRAVITY).copy(
                    installed = true,
                    binOrPkgPath = bin,
                    deviceAuthUrl = url,
                    lastError = ""
                )
                saveStateLocked()
            }
            return Result.success(url)
        }
        val (_, stOut) = runCommandAcrossRunners(listOf(bin, "login", "--status"), env = agyEnv(), timeoutSec = 10)
        if (rc == 0 || stOut.contains("signed in", true) || stOut.contains("@")) {
            refreshAntigravityAccountAndModels()
            return Result.success("ALREADY_SIGNED_IN")
        }
        return Result.failure(IllegalStateException("Unable to read Antigravity OAuth URL: ${stripAnsi(out).take(220)}"))
    }

    fun completeAntigravityWebCode(codeOrUrl: String): Result<BackendClientState> {
        val clean = codeOrUrl.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Authorization code is required."))
        val bin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Antigravity CLI not installed."))
        val (rc, out) = runCommandAcrossRunners(
            cmd = listOf(bin, "login", "--no-browser"),
            env = agyEnv(),
            stdinText = "$clean\n",
            timeoutSec = 25
        )
        val st = refreshAntigravityAccountAndModels()
        return if (st.signedIn) {
            Result.success(st)
        } else {
            Result.failure(IllegalStateException("Antigravity OAuth verification failed (rc=$rc): ${stripAnsi(out).take(220)}"))
        }
    }

    fun loginAntigravityWithApiKey(apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Gemini API Key is required."))
        // Fail-closed online verification: reject invalid keys or offline failures without marking signedIn
        val probe = probeGeminiModelsLive(clean)
        if (!probe.ok) {
            return Result.failure(IllegalStateException(formatApiKeyVerifyFailure("Google Gemini", probe)))
        }
        val models = probe.models
        setSecret("gemini_api_key", clean)
        val bin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so")
        val st = synchronized(lock) {
            val cur = stateOf(OfficialBackendId.ANTIGRAVITY)
            val updated = cur.copy(
                installed = bin.isNotBlank() || cur.installed,
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                authMode = "api_key",
                signedIn = true,
                accountLabel = "Gemini Key (${maskKey(clean)})",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
            states[OfficialBackendId.ANTIGRAVITY] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    fun refreshAntigravityAccountAndModels(): BackendClientState {
        val bin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", true)
        var signedIn = false
        var authMode = stateOf(OfficialBackendId.ANTIGRAVITY).authMode
        var acct = stateOf(OfficialBackendId.ANTIGRAVITY).accountLabel
        var quota = stateOf(OfficialBackendId.ANTIGRAVITY).quotaSummary
        val models = ArrayList<BackendModelInfo>()

        if (bin.isNotBlank()) {
            val (rc, stOut) = runCommandAcrossRunners(listOf(bin, "login", "--status"), env = agyEnv(), timeoutSec = 10)
            val cleanSt = stripAnsi(stOut).trim()
            if (rc == 0 && cleanSt.isNotBlank() && !cleanSt.contains("not signed in", true) && !cleanSt.contains("not logged in", true) && !cleanSt.contains("logged out", true)) {
                signedIn = true
                authMode = "account"
                acct = cleanSt.lines().lastOrNull { it.isNotBlank() && !it.startsWith("ERROR:") }?.take(64) ?: "Google Account"
                val (mrc, mOut) = runCommandAcrossRunners(listOf(bin, "models"), env = agyEnv(), timeoutSec = 15)
                if (mrc == 0) models += parseAntigravityModelsOutput(mOut)
                val (urc, uOut) = runCommandAcrossRunners(listOf(bin, "usage"), env = agyEnv(), timeoutSec = 12)
                if (urc == 0) quota = stripAnsi(uOut).lines().filter { it.isNotBlank() && !it.startsWith("ERROR:") }.take(2).joinToString(" · ").take(64)
            }
        }
        val key = getSecret("gemini_api_key")
        if (key.isNotBlank()) {
            val live = fetchGeminiModelsLive(key)
            if (live.isNotEmpty()) {
                signedIn = true
                if (authMode == "none") authMode = "api_key"
                if (acct.isBlank()) acct = "Gemini Key (${maskKey(key)})"
                live.forEach { lm -> if (models.none { it.id == lm.id }) models += lm }
            }
        }
        if (signedIn && models.isEmpty()) models += defaultAntigravityCatalog()
        return synchronized(lock) {
            val cur = stateOf(OfficialBackendId.ANTIGRAVITY)
            val desktopOk = cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank()
            val effectiveSignedIn = signedIn || desktopOk
            val merged = if (effectiveSignedIn) models.ifEmpty { cur.models } else emptyList()
            val updated = cur.copy(
                installed = bin.isNotBlank() || desktopOk,
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                packagedBuiltin = bin.contains("/lib/") || bin.endsWith(".so"),
                authMode = if (signedIn) authMode else if (desktopOk) "desktop_host" else "none",
                signedIn = effectiveSignedIn,
                accountLabel = if (signedIn) acct else if (desktopOk) cur.accountLabel else "",
                quotaSummary = if (effectiveSignedIn) quota else "",
                models = merged,
                selectedModelId = if (effectiveSignedIn) {
                    cur.selectedModelId.takeIf { id -> merged.any { it.id == id } } ?: merged.firstOrNull()?.id.orEmpty()
                } else "",
                lastSyncedAt = System.currentTimeMillis()
            )
            states[OfficialBackendId.ANTIGRAVITY] = updated
            saveStateLocked()
            updated
        }
    }

    private fun defaultAntigravityCatalog(): List<BackendModelInfo> = listOf(
        BackendModelInfo("gemini-4-neon", "Gemini 4 Neon", 1_000_000, true, "official_catalog"),
        BackendModelInfo("gemini-4-carbon", "Gemini 4 Carbon", 1_000_000, true, "official_catalog"),
        BackendModelInfo("gemini-4-hydrogen", "Gemini 4 Hydrogen", 1_000_000, false, "official_catalog")
    )

    private fun probeGeminiModelsLive(apiKey: String): ModelProbeOutcome {
        val resp = PhoneHttp.call(
            rawUrl = "https://generativelanguage.googleapis.com/v1beta/models?key=${java.net.URLEncoder.encode(apiKey, "UTF-8")}",
            maxBytes = 1_500_000L,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 18_000
        )
        if (!resp.ok) {
            val errTxt = extractBridgePayloadError(JsonCodec.parseOrNull(resp.text) as? Map<*, *>)
                ?: resp.err.ifBlank { resp.text.take(180) }
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = errTxt)
        }
        val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Invalid JSON response")
        val payloadErr = extractBridgePayloadError(doc)
        if (payloadErr != null) {
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = payloadErr)
        }
        val arr = doc["models"] as? List<*>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Missing models array")
        val list = arr.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "name").removePrefix("models/")
            if (id.isBlank() || !id.contains("gemini", true)) return@mapNotNull null
            val dn = HarnessCore.mapStr(m, "displayName").ifBlank { id }
            val inLimit = HarnessCore.mapInt(m, "inputTokenLimit", 1_000_000)
            BackendModelInfo(id, dn, inLimit, id.contains("pro", true) || id.contains("think", true), "account_live")
        }.distinctBy { it.id }
        return if (list.isEmpty()) {
            ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Account returned 0 Gemini models")
        } else {
            ModelProbeOutcome(ok = true, httpCode = resp.code, models = list)
        }
    }

    private fun fetchGeminiModelsLive(apiKey: String): List<BackendModelInfo> = probeGeminiModelsLive(apiKey).models

    fun installOfficialClaude(
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val existing = detectBackendBinPath(OfficialBackendId.CLAUDE_CODE, CLAUDE_BIN_REL, "libclaude_cli.so", true)
        if (existing.isNotBlank()) return Result.success(refreshClaudeAccountAndModels())
        if (!isAnyShellRunnerReady()) {
            return Result.failure(IllegalStateException("Claude Code CLI needs Full Edition or Built-in Wireless ADB / Shizuku active."))
        }
        onProgress("resolve", 0.08f, "Fetching $CLAUDE_NPM_PKG_ARM64 metadata…")
        val metaUrls = EngineNodeNpmHelpers.resolveNpmMetaUrls(CLAUDE_NPM_PKG_ARM64, "latest", preferMirror = true)
        var tarballUrl = ""
        var resolvedVer = "latest"
        for (u in metaUrls) {
            val resp = PhoneHttp.call(u, maxBytes = 8_000_000L, connectTimeoutMs = 15_000, readTimeoutMs = 25_000)
            if (!resp.ok) continue
            val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: continue
            val verObj = EngineNodeNpmHelpers.extractNpmVersionObject(doc, "latest") ?: continue
            resolvedVer = verObj.first
            val dist = verObj.second["dist"] as? Map<*, *> ?: continue
            val tb = HarnessCore.mapStr(dist, "tarball")
            if (EngineNodeNpmHelpers.isTrustedNpmTarball(tb)) {
                tarballUrl = tb
                break
            }
        }
        if (tarballUrl.isBlank()) return Result.failure(IllegalStateException("Unable to resolve Claude Code tarball URL."))
        val cacheDir = ctx?.cacheDir ?: ws.baseDir
        val tgzTmp = File(cacheDir, "claude_arm64.tgz")
        val binTmp = File(cacheDir, "claude_bin_extracted")
        return try {
            onProgress("download", 0.25f, "Downloading Claude Code ($resolvedVer)…")
            val dl = PhoneHttp.call(tarballUrl, maxBytes = 250_000_000L, connectTimeoutMs = 20_000, readTimeoutMs = 180_000)
            if (!dl.ok || dl.bytes.isEmpty()) return Result.failure(IllegalStateException("Download failed: HTTP ${dl.code} ${dl.err}"))
            tgzTmp.writeBytes(dl.bytes)
            onProgress("extract", 0.68f, "Extracting Claude Code musl arm64 binary…")
            val got = extractTarGzMembers(tgzTmp, mapOf("claude" to binTmp))
            if (got.isEmpty() || !binTmp.isFile || binTmp.length() < 1_000_000L) {
                return Result.failure(IllegalStateException("Claude Code binary missing in archive"))
            }
            onProgress("stage", 0.85f, "Staging Claude Code binary…")
            val (ok, detail) = stageBinaryAcrossRunners(CLAUDE_BIN_REL, binTmp)
            if (!ok) return Result.failure(IllegalStateException("Stage failed: $detail"))
            val stagedPath = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$CLAUDE_BIN_REL"
            val (rc, vOut) = runCommandAcrossRunners(listOf(stagedPath, "--version"), env = claudeEnv(), timeoutSec = 15)
            if (rc != 0) {
                return Result.failure(IllegalStateException("Claude Code self-test failed (rc=$rc): ${stripAnsi(vOut).take(220)}"))
            }
            synchronized(lock) {
                states[OfficialBackendId.CLAUDE_CODE] = stateOf(OfficialBackendId.CLAUDE_CODE).copy(
                    installed = true,
                    version = stripAnsi(vOut).trim().ifBlank { resolvedVer },
                    binOrPkgPath = stagedPath,
                    lastError = ""
                )
                saveStateLocked()
            }
            onProgress("done", 1.0f, "Claude Code ready")
            Result.success(refreshClaudeAccountAndModels())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tgzTmp.delete() }
            runCatching { binTmp.delete() }
        }
    }

    fun loginClaudeWithApiKey(apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Anthropic API Key is required."))
        // Fail-closed online verification: reject invalid keys or offline failures without marking signedIn
        val probe = probeAnthropicModelsLive(clean)
        if (!probe.ok) {
            return Result.failure(IllegalStateException(formatApiKeyVerifyFailure("Anthropic Claude", probe)))
        }
        val models = probe.models
        setSecret("anthropic_api_key", clean)
        val bin = detectBackendBinPath(OfficialBackendId.CLAUDE_CODE, CLAUDE_BIN_REL, "libclaude_cli.so")
        val st = synchronized(lock) {
            val cur = stateOf(OfficialBackendId.CLAUDE_CODE)
            val updated = cur.copy(
                installed = bin.isNotBlank() || cur.installed,
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                authMode = "api_key",
                signedIn = true,
                accountLabel = "Anthropic Key (${maskKey(clean)})",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
            states[OfficialBackendId.CLAUDE_CODE] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    fun refreshClaudeAccountAndModels(): BackendClientState {
        val bin = detectBackendBinPath(OfficialBackendId.CLAUDE_CODE, CLAUDE_BIN_REL, "libclaude_cli.so", true)
        val key = getSecret("anthropic_api_key")
        var cliLoggedIn = false
        var cliLabel = ""
        if (bin.isNotBlank()) {
            val (rc, stOut) = runCommandAcrossRunners(
                cmd = listOf(bin, "auth", "status"),
                env = claudeEnv(),
                timeoutSec = 10,
                backendId = OfficialBackendId.CLAUDE_CODE
            )
            val parsed = JsonCodec.parseOrNull(stripAnsi(stOut).trim()) as? Map<*, *>
            if (rc == 0 && parsed != null && HarnessCore.mapBool(parsed, "loggedIn", false)) {
                cliLoggedIn = true
                val email = HarnessCore.mapStr(parsed, "email")
                val method = HarnessCore.mapStr(parsed, "authMethod")
                cliLabel = email.ifBlank { if (method.isNotBlank()) "Claude ($method)" else "Claude Account" }
            }
        }
        val linuxOAuthSignedIn = cliLoggedIn || linux?.let { lx ->
            lx.isRootfsReady() && listOf(
                File(lx.hostBackendHome(OfficialBackendId.CLAUDE_CODE), ".claude"),
                File(lx.rootfsDir, "root/.claude")
            ).any { dir ->
                File(dir, ".credentials.json").isFile ||
                    File(dir.parentFile, ".claude.json").let {
                        it.isFile && runCatching {
                            val txt = it.readText()
                            txt.contains("oauthAccount", true) || txt.contains("primaryApiKey", true)
                        }.getOrDefault(false)
                    }
            }
        } == true
        val models = when {
            key.isNotBlank() -> fetchAnthropicModelsLive(key).ifEmpty { defaultClaudeCatalog() }
            linuxOAuthSignedIn -> defaultClaudeCatalog()
            else -> emptyList()
        }
        return synchronized(lock) {
            val cur = stateOf(OfficialBackendId.CLAUDE_CODE)
            val desktopOk = cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank()
            val signedIn = key.isNotBlank() || linuxOAuthSignedIn || desktopOk
            val merged = if (signedIn) models.ifEmpty { cur.models } else emptyList()
            val updated = cur.copy(
                installed = bin.isNotBlank() || desktopOk,
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                packagedBuiltin = bin.contains("/lib/") || bin.endsWith(".so"),
                authMode = when {
                    linuxOAuthSignedIn -> "account"
                    key.isNotBlank() -> "api_key"
                    desktopOk -> "desktop_host"
                    else -> "none"
                },
                signedIn = signedIn,
                accountLabel = when {
                    linuxOAuthSignedIn -> cliLabel.ifBlank { "Claude Account" }
                    key.isNotBlank() -> "Anthropic Key (${maskKey(key)})"
                    desktopOk -> cur.accountLabel
                    else -> ""
                },
                quotaSummary = if (signedIn) cur.quotaSummary else "",
                models = merged,
                selectedModelId = if (signedIn) {
                    cur.selectedModelId.takeIf { id -> merged.any { it.id == id } } ?: merged.firstOrNull()?.id.orEmpty()
                } else "",
                lastSyncedAt = System.currentTimeMillis()
            )
            states[OfficialBackendId.CLAUDE_CODE] = updated
            saveStateLocked()
            updated
        }
    }

    private fun defaultClaudeCatalog(): List<BackendModelInfo> = listOf(
        BackendModelInfo("claude-sonnet-4-6", "Claude Sonnet 4.6", 200_000, true, "official_catalog"),
        BackendModelInfo("claude-opus-4-6", "Claude Opus 4.6", 200_000, true, "official_catalog"),
        BackendModelInfo("claude-haiku-4-5", "Claude Haiku 4.5", 200_000, false, "official_catalog")
    )

    private fun probeAnthropicModelsLive(apiKey: String): ModelProbeOutcome {
        val resp = PhoneHttp.call(
            rawUrl = "https://api.anthropic.com/v1/models",
            extraHeaders = mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"),
            maxBytes = 512_000L,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000
        )
        if (!resp.ok) {
            val errTxt = extractBridgePayloadError(JsonCodec.parseOrNull(resp.text) as? Map<*, *>)
                ?: resp.err.ifBlank { resp.text.take(180) }
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = errTxt)
        }
        val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Invalid JSON response")
        val payloadErr = extractBridgePayloadError(doc)
        if (payloadErr != null) {
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = payloadErr)
        }
        val arr = doc["data"] as? List<*>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Missing models array")
        val list = arr.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) return@mapNotNull null
            val dn = HarnessCore.mapStr(m, "display_name").ifBlank { id }
            BackendModelInfo(id, dn, 200_000, true, "account_live")
        }.distinctBy { it.id }
        return if (list.isEmpty()) {
            ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Account returned 0 Anthropic models")
        } else {
            ModelProbeOutcome(ok = true, httpCode = resp.code, models = list)
        }
    }

    private fun fetchAnthropicModelsLive(apiKey: String): List<BackendModelInfo> = probeAnthropicModelsLive(apiKey).models

    fun connectBackendDesktopBridge(id: OfficialBackendId, hostUrl: String, token: String): Result<BackendClientState> {
        if (id == OfficialBackendId.DSH) return connectDshDesktopHost(hostUrl, token)
        val base = hostUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Host URL must start with http:// or https://"))
        }
        val headers = if (token.isNotBlank()) mapOf("Authorization" to "Bearer ${token.trim()}") else emptyMap()
        val resp = PhoneHttp.call(
            rawUrl = "$base/health",
            extraHeaders = headers,
            maxBytes = 256_000L,
            connectTimeoutMs = 6_000,
            readTimeoutMs = 8_000
        )
        if (!resp.ok) {
            return Result.failure(IllegalStateException("Cannot reach ${id.titleEn} Bridge at $base: HTTP ${resp.code} ${resp.err}"))
        }
        if (token.isNotBlank()) setSecret("bridge_token_${id.wireId}", token.trim())
        val defaultModels = when (id) {
            OfficialBackendId.ANTIGRAVITY -> defaultAntigravityCatalog()
            OfficialBackendId.CLAUDE_CODE -> defaultClaudeCatalog()
            OfficialBackendId.CODEX -> listOf(
                BackendModelInfo("gpt-5.4", "GPT-5.4 (Bridge)", 400_000, true, "official_catalog"),
                BackendModelInfo("gpt-5.3-codex", "GPT-5.3 Codex (Bridge)", 256_000, true, "official_catalog")
            )
            else -> emptyList()
        }
        val st = synchronized(lock) {
            val cur = stateOf(id)
            val models = cur.models.ifEmpty { defaultModels }
            val updated = cur.copy(
                installed = true,
                authMode = "desktop_host",
                signedIn = true,
                accountLabel = "PC Bridge (${base.removePrefix("http://").removePrefix("https://")})",
                quotaSummary = "Official Software Bridge Connected",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { sel -> models.any { it.id == sel } } ?: models.firstOrNull()?.id.orEmpty(),
                desktopHostUrl = base,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
            states[id] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    fun signOut(id: OfficialBackendId) {
        val binPath = stateOf(id).binOrPkgPath
        linux?.stopBackgroundSlot(id)
        when (id) {
            OfficialBackendId.CODEX -> {
                setSecret("openai_api_key", "")
                setSecret("bridge_token_${id.wireId}", "")
                if (binPath.isNotBlank() && isAnyShellRunnerReady()) {
                    runCatching { runCommandAcrossRunners(listOf(binPath, "logout"), env = codexEnv(), timeoutSec = 10, backendId = id) }
                }
                linux?.let { lx -> runCatching { File(lx.hostBackendHome(id), ".codex/auth.json").delete() } }
            }
            OfficialBackendId.DSH -> {
                setSecret("deepseek_api_key", "")
                setSecret("dsh_desktop_token", "")
                linux?.let { lx ->
                    runCatching { File(lx.hostBackendHome(id), ".dsh/.credentials.yaml").delete() }
                    runCatching { File(lx.rootfsDir, "root/.dsh").deleteRecursively() }
                }
            }
            OfficialBackendId.ANTIGRAVITY -> {
                setSecret("gemini_api_key", "")
                setSecret("bridge_token_${id.wireId}", "")
                if (binPath.isNotBlank()) {
                    runCatching { runCommandAcrossRunners(listOf(binPath, "logout"), env = agyEnv(), timeoutSec = 10, backendId = id) }
                }
            }
            OfficialBackendId.CLAUDE_CODE -> {
                setSecret("anthropic_api_key", "")
                setSecret("bridge_token_${id.wireId}", "")
                if (binPath.isNotBlank()) {
                    runCatching { runCommandAcrossRunners(listOf(binPath, "auth", "logout"), env = claudeEnv(), timeoutSec = 10, backendId = id) }
                }
                linux?.let { lx ->
                    runCatching { File(lx.hostBackendHome(id), ".claude/.credentials.json").delete() }
                    runCatching { File(lx.rootfsDir, "root/.claude/.credentials.json").delete() }
                }
            }
            else -> Unit
        }
        synchronized(lock) {
            states[id] = stateOf(id).copy(
                authMode = "none",
                signedIn = false,
                accountLabel = "",
                quotaSummary = "",
                models = emptyList(),
                selectedModelId = "",
                desktopHostUrl = "",
                deviceAuthCode = "",
                deviceAuthUrl = "",
                lastError = ""
            )
            saveStateLocked()
        }
    }

    // ── Turn Execution (Codex CLI & DSH) ──────────────────────────────────────

    fun runTurn(
        backendId: OfficialBackendId,
        modelId: String,
        prompt: String,
        conversationBridge: String,
        accessTier: String,
        sessionId: String,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val sandboxMode = SandboxMode.fromRaw(AccessTier.normalize(accessTier))
        SandboxPolicy.audit(
            sessionId = sessionId,
            toolName = "backend:${backendId.wireId}",
            mode = sandboxMode,
            allowed = true,
            target = modelId.ifBlank { stateOf(backendId).selectedModelId },
            reason = "Official backend dispatch (${sandboxMode.wireId})"
        )
        return when (backendId) {
            OfficialBackendId.CODEX -> if (stateOf(backendId).authMode == "desktop_host") {
                runDesktopBridgeTurn(backendId, modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onStep)
            } else {
                runCodexTurn(modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onReasoningDelta, onStep)
            }
            OfficialBackendId.DSH -> runDshTurn(modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onReasoningDelta, onStep)
            OfficialBackendId.ANTIGRAVITY -> if (stateOf(backendId).authMode == "desktop_host") {
                runDesktopBridgeTurn(backendId, modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onStep)
            } else {
                runAntigravityTurn(modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onReasoningDelta, onStep)
            }
            OfficialBackendId.CLAUDE_CODE -> if (stateOf(backendId).authMode == "desktop_host") {
                runDesktopBridgeTurn(backendId, modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onStep)
            } else {
                runClaudeTurn(modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onReasoningDelta, onStep)
            }
            else -> BackendTurnResult(false, "", error = "Backend ${backendId.titleEn} uses native Drawork kernel or is not installed yet.")
        }
    }

    private fun runDesktopBridgeTurn(
        backendId: OfficialBackendId,
        modelId: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val st = stateOf(backendId)
        val base = st.desktopHostUrl
        if (base.isBlank()) return BackendTurnResult(false, "", error = "Desktop software bridge URL not set.")
        val token = getSecret("bridge_token_${backendId.wireId}")
        val hdrs = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
        val effectiveModel = modelId.ifBlank { st.selectedModelId }
        onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "Forwarding to $base", "backend:${backendId.wireId}", false, true, turnId = turnId))
        val body = JsonCodec.write(
            linkedMapOf(
                "backend" to backendId.wireId,
                "model" to effectiveModel,
                "prompt" to (if (bridge.isNotBlank()) "$bridge\n\n$prompt" else prompt),
                "workDir" to ws.activeDir().absolutePath,
                "permissionMode" to sandboxMode.wireId
            )
        )
        val resp = PhoneHttp.call(
            rawUrl = "$base/send",
            method = "POST",
            body = body.toByteArray(Charsets.UTF_8),
            extraHeaders = hdrs,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 240_000
        )
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        if (!resp.ok) {
            onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "HTTP ${resp.code} ${resp.err}", "backend:${backendId.wireId}", true, false, turnId = turnId))
            return BackendTurnResult(false, "", error = "PC Bridge error: HTTP ${resp.code} ${resp.err}", elapsedMs = elapsed)
        }
        val parsed = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
        val payloadErr = extractBridgePayloadError(parsed)
        if (payloadErr != null) {
            onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", payloadErr.take(96), "backend:${backendId.wireId}", true, false, turnId = turnId))
            return BackendTurnResult(false, "", error = "PC Bridge error: $payloadErr", elapsedMs = elapsed)
        }
        val reply = HarnessCore.mapStr(parsed, "reply").ifBlank { HarnessCore.mapStr(parsed, "text").ifBlank { resp.text } }
        onTextDelta(reply)
        onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "Done (${elapsed}ms)", "backend:${backendId.wireId}", true, true, turnId = turnId))
        return BackendTurnResult(true, reply, elapsedMs = elapsed)
    }

    private fun runAntigravityTurn(
        modelId: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val bin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", true)
        if (bin.isBlank()) return BackendTurnResult(false, "", error = "Antigravity CLI (agy) is not installed.")
        val st = stateOf(OfficialBackendId.ANTIGRAVITY)
        if (!st.signedIn) return BackendTurnResult(false, "", error = "Sign in to Antigravity (agy) with Google or Gemini API Key first.")

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val useAppOwned = bin.startsWith("linux:") || bin.contains("/lib/") || bin.endsWith(".so")
        val targetCwd = if (useAppOwned || wsDir.absolutePath.startsWith("/storage/")) wsDir
        else (ws.publicMirrorFile(".", ws.activeWorkspaceId()) ?: File("/storage/emulated/0/Download/Drawork/${ws.publicWorkspaceFolderName()}").apply { mkdirs() }).also { syncLocalDirLightweight(wsDir, it) }

        val effectiveModel = modelId.ifBlank { st.selectedModelId }
        val cmd = ArrayList<String>().apply {
            add(bin)
            add("-p")
            add("-")
            add("--output-format")
            add("stream-json")
            add("--add-dir")
            add(targetCwd.absolutePath)
            if (effectiveModel.isNotBlank()) {
                add("--model")
                add(effectiveModel)
            }
            when (sandboxMode) {
                SandboxMode.READ_ONLY -> add("--sandbox")
                SandboxMode.WORKSPACE_WRITE -> { add("--mode"); add("accept-edits") }
                SandboxMode.FULL_ACCESS -> { add("--mode"); add("auto"); add("--dangerously-skip-permissions") }
            }
        }
        val fullPrompt = buildString {
            if (bridge.isNotBlank()) append(bridge).append("\n\n")
            append("[Drawork Workspace: ").append(targetCwd.absolutePath).append("]\n").append(prompt)
        }
        onStep(ProcessStep("agy_boot_$turnId", "Antigravity (${effectiveModel.ifBlank { "auto" }})", "agy -p --output-format stream-json", "backend:agy", false, true, turnId = turnId))

        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        var prevReasonLen = 0
        val emittedSteps = HashMap<String, ProcessStep>()
        val (rc, rawOut) = runCommandAcrossRunners(
            cmd = cmd,
            cwd = targetCwd.absolutePath,
            env = agyEnv(),
            stdinText = fullPrompt,
            timeoutSec = 240,
            onLine = { ln ->
                val chunk = parseUnifiedStreamJsonLine(ln, textSb, reasonSb, steps, turnId, "agy")
                for (stItem in steps) {
                    if (emittedSteps[stItem.id] != stItem) {
                        emittedSteps[stItem.id] = stItem
                        onStep(stItem)
                    }
                }
                if (chunk != null) onTextDelta(chunk)
                prevReasonLen = emitReasoningIncrement(reasonSb, prevReasonLen, onReasoningDelta)
            }
        )
        val changedPublic = ArrayList<String>()
        if (targetCwd != wsDir && targetCwd.isDirectory) syncBackChangesAfterTurn(targetCwd, wsDir, t0, changedPublic)
        else changedPublic += ws.syncDeliverablesToPublicSince(t0)

        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        onStep(ProcessStep("agy_boot_$turnId", "Antigravity (${effectiveModel.ifBlank { "auto" }})", if (rc == 0) "Completed (${elapsed}ms)" else "Exit $rc", "backend:agy", true, rc == 0, turnId = turnId))
        return finalizeCliTurnResult(
            backendLabel = "Antigravity",
            rc = rc,
            parsedText = textSb.toString(),
            rawOut = rawOut,
            reasoning = reasonSb.toString(),
            steps = steps,
            changedPublic = changedPublic,
            elapsedMs = elapsed
        )
    }

    private fun runClaudeTurn(
        modelId: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val bin = detectBackendBinPath(OfficialBackendId.CLAUDE_CODE, CLAUDE_BIN_REL, "libclaude_cli.so", true)
        if (bin.isBlank()) return BackendTurnResult(false, "", error = "Claude Code CLI is not installed.")
        val st = stateOf(OfficialBackendId.CLAUDE_CODE)
        if (!st.signedIn) return BackendTurnResult(false, "", error = "Enter your Anthropic API Key or connect PC Bridge first.")

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val useAppOwned = bin.startsWith("linux:") || bin.contains("/lib/") || bin.endsWith(".so")
        val targetCwd = if (useAppOwned || wsDir.absolutePath.startsWith("/storage/")) wsDir
        else (ws.publicMirrorFile(".", ws.activeWorkspaceId()) ?: File("/storage/emulated/0/Download/Drawork/${ws.publicWorkspaceFolderName()}").apply { mkdirs() }).also { syncLocalDirLightweight(wsDir, it) }

        val effectiveModel = modelId.ifBlank { st.selectedModelId }
        val cmd = ArrayList<String>().apply {
            add(bin)
            add("-p")
            add("-")
            add("--output-format")
            add("stream-json")
            add("--verbose")
            if (effectiveModel.isNotBlank()) {
                add("--model")
                add(effectiveModel)
            }
            if (sandboxMode == SandboxMode.FULL_ACCESS) {
                add("--permission-mode")
                add("bypassPermissions")
            }
        }
        val fullPrompt = buildString {
            if (bridge.isNotBlank()) append(bridge).append("\n\n")
            append("[Drawork Workspace: ").append(targetCwd.absolutePath).append("]\n").append(prompt)
        }
        onStep(ProcessStep("claude_boot_$turnId", "Claude Code (${effectiveModel.ifBlank { "default" }})", "claude -p --output-format stream-json", "backend:claude", false, true, turnId = turnId))

        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        var prevReasonLen = 0
        val emittedSteps = HashMap<String, ProcessStep>()
        val (rc, rawOut) = runCommandAcrossRunners(
            cmd = cmd,
            cwd = targetCwd.absolutePath,
            env = claudeEnv(),
            stdinText = fullPrompt,
            timeoutSec = 240,
            onLine = { ln ->
                val chunk = parseUnifiedStreamJsonLine(ln, textSb, reasonSb, steps, turnId, "claude")
                for (stItem in steps) {
                    if (emittedSteps[stItem.id] != stItem) {
                        emittedSteps[stItem.id] = stItem
                        onStep(stItem)
                    }
                }
                if (chunk != null) onTextDelta(chunk)
                prevReasonLen = emitReasoningIncrement(reasonSb, prevReasonLen, onReasoningDelta)
            }
        )
        val changedPublic = ArrayList<String>()
        if (targetCwd != wsDir && targetCwd.isDirectory) syncBackChangesAfterTurn(targetCwd, wsDir, t0, changedPublic)
        else changedPublic += ws.syncDeliverablesToPublicSince(t0)

        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        onStep(ProcessStep("claude_boot_$turnId", "Claude Code (${effectiveModel.ifBlank { "default" }})", if (rc == 0) "Completed (${elapsed}ms)" else "Exit $rc", "backend:claude", true, rc == 0, turnId = turnId))
        return finalizeCliTurnResult(
            backendLabel = "Claude Code",
            rc = rc,
            parsedText = textSb.toString(),
            rawOut = rawOut,
            reasoning = reasonSb.toString(),
            steps = steps,
            changedPublic = changedPublic,
            elapsedMs = elapsed
        )
    }

    private fun runCodexTurn(
        modelId: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val bin = detectCodexBinPath(true)
        if (bin.isBlank()) {
            return BackendTurnResult(false, "", error = "Official Codex CLI not installed. Tap Codex in Profile tab to install.")
        }
        val st = stateOf(OfficialBackendId.CODEX)
        if (!st.signedIn) {
            return BackendTurnResult(false, "", error = "Codex is not signed in. Sign in with your OpenAI account or API key first.")
        }

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val useAppOwned = bin.startsWith("linux:") || bin.contains("/lib/") || bin.endsWith(".so")
        val targetCwd = if (useAppOwned || wsDir.absolutePath.startsWith("/storage/")) wsDir else {
            val pubWsDir = ws.publicMirrorFile(".", ws.activeWorkspaceId())
                ?: File("/storage/emulated/0/Download/Drawork/${ws.publicWorkspaceFolderName()}").apply { mkdirs() }
            syncLocalDirLightweight(wsDir, pubWsDir)
            pubWsDir
        }

        val sandboxFlag = when (sandboxMode) {
            SandboxMode.READ_ONLY -> "read-only"
            SandboxMode.WORKSPACE_WRITE -> "workspace-write"
            SandboxMode.FULL_ACCESS -> "danger-full-access"
        }
        val effectiveModel = modelId.ifBlank { st.selectedModelId }
        val cmd = ArrayList<String>().apply {
            add(bin)
            add("exec")
            add("--json")
            add("--skip-git-repo-check")
            add("-C")
            add(targetCwd.absolutePath)
            add("-s")
            add(sandboxFlag)
            if (effectiveModel.isNotBlank()) {
                add("-m")
                add(effectiveModel)
            }
            add("-")
        }

        val fullPrompt = buildString {
            if (bridge.isNotBlank()) append(bridge).append("\n\n")
            append("[Drawork Workspace: ").append(targetCwd.absolutePath).append(" | Sandbox: ").append(sandboxFlag).append("]\n")
            append(prompt)
        }

        onStep(
            ProcessStep(
                id = "codex_boot_$turnId",
                title = "Codex CLI (${effectiveModel.ifBlank { "default" }})",
                detail = "codex exec --json -s $sandboxFlag",
                toolName = "backend:codex",
                done = false,
                ok = true,
                turnId = turnId
            )
        )

        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        val sidBox = AtomicStringBox()
        var prevReasonLen = 0
        val emittedSteps = HashMap<String, ProcessStep>()

        val (rc, rawOut) = runCommandAcrossRunners(
            cmd = cmd,
            cwd = targetCwd.absolutePath,
            env = codexEnv(),
            stdinText = fullPrompt,
            timeoutSec = 240,
            onLine = { ln ->
                val chunk = parseCodexJsonlStreamLine(ln, textSb, reasonSb, steps, turnId, sidBox)
                for (stItem in steps) {
                    if (emittedSteps[stItem.id] != stItem) {
                        emittedSteps[stItem.id] = stItem
                        onStep(stItem)
                    }
                }
                if (chunk != null) onTextDelta(chunk)
                prevReasonLen = emitReasoningIncrement(reasonSb, prevReasonLen, onReasoningDelta)
            }
        )

        // Sync any generated/edited files back into internal workspace & track diffs + Downloads mirror
        val changedPublic = ArrayList<String>()
        if (targetCwd != wsDir && targetCwd.isDirectory) {
            syncBackChangesAfterTurn(targetCwd, wsDir, t0, changedPublic)
        } else {
            changedPublic += ws.syncDeliverablesToPublicSince(t0)
        }

        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        onStep(
            ProcessStep(
                id = "codex_boot_$turnId",
                title = "Codex CLI (${effectiveModel.ifBlank { "default" }})",
                detail = if (rc == 0) "Completed in ${elapsed}ms" else "Exit $rc",
                toolName = "backend:codex",
                done = true,
                ok = rc == 0,
                turnId = turnId
            )
        )

        return finalizeCliTurnResult(
            backendLabel = "Codex",
            rc = rc,
            parsedText = textSb.toString(),
            rawOut = rawOut,
            reasoning = reasonSb.toString(),
            steps = steps,
            changedPublic = changedPublic,
            elapsedMs = elapsed,
            sessionIdHint = sidBox.value
        )
    }

    private fun runDshTurn(
        modelId: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val st = stateOf(OfficialBackendId.DSH)
        if (!st.signedIn) {
            return BackendTurnResult(false, "", error = "DeepSeek Harness is not connected. Configure it in Settings -> Agent Backends.")
        }
        val effectiveModel = modelId.ifBlank { st.selectedModelId }.ifBlank { "deepseek-chat" }

        // Mode A: Official Desktop DSH Host Relay when connected
        if (st.authMode == "desktop_host" && st.desktopHostUrl.isNotBlank()) {
            val base = st.desktopHostUrl
            val token = getSecret("dsh_desktop_token")
            val hdrs = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
            onStep(ProcessStep("dsh_host_$turnId", "DSH Host ($effectiveModel)", "Dispatching to $base", "backend:dsh", false, true, turnId = turnId))
            val sendBody = JsonCodec.write(
                linkedMapOf(
                    "prompt" to (if (bridge.isNotBlank()) "$bridge\n\n$prompt" else prompt),
                    "workDir" to ws.activeDir().absolutePath,
                    "permissionMode" to when (sandboxMode) {
                        SandboxMode.READ_ONLY -> "read-only"
                        SandboxMode.WORKSPACE_WRITE -> "workspace-write"
                        SandboxMode.FULL_ACCESS -> "danger-full-access"
                    }
                )
            )
            val sResp = PhoneHttp.call(
                rawUrl = "$base/send",
                method = "POST",
                body = sendBody.toByteArray(Charsets.UTF_8),
                extraHeaders = hdrs,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 240_000
            )
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            if (!sResp.ok) {
                onStep(ProcessStep("dsh_host_$turnId", "DSH Host ($effectiveModel)", "HTTP ${sResp.code} ${sResp.err}", "backend:dsh", true, false, turnId = turnId))
                return BackendTurnResult(false, "", error = "DSH Host error: HTTP ${sResp.code} ${sResp.err}", elapsedMs = elapsed)
            }
            val parsed = JsonCodec.parseOrNull(sResp.text) as? Map<*, *>
            val payloadErr = extractBridgePayloadError(parsed)
            if (payloadErr != null) {
                onStep(ProcessStep("dsh_host_$turnId", "DSH Host ($effectiveModel)", payloadErr.take(96), "backend:dsh", true, false, turnId = turnId))
                return BackendTurnResult(false, "", error = "DSH Host error: $payloadErr", elapsedMs = elapsed)
            }
            val reply = HarnessCore.mapStr(parsed, "reply").ifBlank { HarnessCore.mapStr(parsed, "text").ifBlank { sResp.text } }
            onTextDelta(reply)
            onStep(ProcessStep("dsh_host_$turnId", "DSH Host ($effectiveModel)", "Completed in ${elapsed}ms", "backend:dsh", true, true, turnId = turnId))
            return BackendTurnResult(true, reply, elapsedMs = elapsed)
        }

        // Mode B: On-device official @deepseek-ai/dsh Account Token OR API Key + Drawork workspace
        val acctToken = extractDshAccountTokenFromIsolatedHome()
        val apiKey = getSecret("deepseek_api_key")
        val bearerOrToken = apiKey.ifBlank { acctToken }
        if (bearerOrToken.isBlank()) {
            return BackendTurnResult(false, "", error = "DeepSeek DSH 尚未登录，请点击「个人 → DSH」完成官方登录或填入 API Key。")
        }
        onStep(ProcessStep("dsh_sdk_$turnId", "DeepSeek Harness ($effectiveModel)", "Running isolated official DSH backend", "backend:dsh", false, true, turnId = turnId))

        // Verify installed DSH SDK package inside embedded Node 26 V8 when available
        val dshDir = detectDshPackageDir()
        val rt = runtimes
        if (dshDir != null && rt?.nodeAvailableShallow() == true) {
            runCatching {
                rt.runJsEval("(() => { try { const fs=require('fs'); const p=JSON.parse(fs.readFileSync(${JsonCodec.write(File(dshDir, "package.json").absolutePath)},'utf8')); return p.name+'@'+p.version; } catch(e) { return String(e); } })()")
            }
        }

        val sysPrompt = buildString {
            append("You are DeepSeek Harness (dsh) running inside Drawork on Android.\n")
            append("Workspace root: ").append(ws.activeDir().absolutePath).append(" | Sandbox: ").append(sandboxMode.wireId).append("\n")
            if (bridge.isNotBlank()) append("\n").append(bridge)
        }
        val ep = LlmEndpointConfig(
            url = "https://api.deepseek.com/v1/chat/completions",
            fallbackUrl = "",
            apiKeyOrBearer = bearerOrToken,
            modelId = effectiveModel,
            protocol = if (apiKey.isNotBlank()) "openai-completions" else "dsh-account",
            effort = if (effectiveModel.contains("reasoner", true)) "high" else "",
            maxTokens = 8192,
            deviceId = ""
        )
        val resp = gateway.streamChat(
            endpointUrl = ep.url,
            bearerOrKey = ep.apiKeyOrBearer,
            protocol = ep.protocol,
            modelId = ep.modelId,
            messages = listOf(
                mapOf("role" to "system", "content" to sysPrompt),
                mapOf("role" to "user", "content" to prompt)
            ),
            tools = emptyList(),
            effort = ep.effort,
            maxTokens = ep.maxTokens,
            onTextDelta = onTextDelta,
            onReasoningDelta = onReasoningDelta
        )
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        val ok = resp.error.isBlank()
        onStep(
            ProcessStep(
                id = "dsh_sdk_$turnId",
                title = "DeepSeek Harness ($effectiveModel)",
                detail = if (ok) "Completed (${resp.usage.completionTokens} tok · ${elapsed}ms)" else resp.error,
                toolName = "backend:dsh",
                done = true,
                ok = ok,
                turnId = turnId
            )
        )
        return BackendTurnResult(
            ok = ok,
            content = resp.content,
            reasoning = resp.reasoning,
            error = resp.error,
            elapsedMs = elapsed
        )
    }

    private fun syncLocalDirLightweight(srcDir: File, dstDir: File) {
        if (!srcDir.isDirectory || srcDir.canonicalPath == dstDir.canonicalPath) return
        dstDir.mkdirs()
        val skip = setOf(".git", ".drawork", "node_modules", "__pycache__", "build", "checkpoints")
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 4) return
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.name in skip || f.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                val target = File(dstDir, rel)
                if (f.isDirectory) walk(f, rel, depth + 1)
                else if (f.isFile && f.length() <= 10 * 1024 * 1024L && (!target.exists() || f.lastModified() > target.lastModified())) {
                    runCatching {
                        target.parentFile?.mkdirs()
                        f.copyTo(target, overwrite = true)
                    }
                }
            }
        }
        walk(srcDir, "", 0)
    }

    private fun syncBackChangesAfterTurn(srcPublicDir: File, wsDir: File, sinceMs: Long, changedOut: MutableList<String>) {
        val skip = setOf(".git", ".drawork", "node_modules", "__pycache__", "build", "checkpoints")
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 4) return
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.name in skip || f.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) walk(f, rel, depth + 1)
                else if (f.isFile && f.lastModified() >= sinceMs - 1_500L && f.length() <= 25 * 1024 * 1024L) {
                    val dst = File(wsDir, rel)
                    val before = if (dst.isFile) runCatching { dst.readText(Charsets.UTF_8) }.getOrNull() else null
                    runCatching {
                        dst.parentFile?.mkdirs()
                        f.copyTo(dst, overwrite = true)
                    }
                    val after = runCatching { dst.readText(Charsets.UTF_8) }.getOrNull()
                    ws.recordChange(ws.nodeFor(rel)?.label ?: rel, before, after)
                    ws.publicRelativePathFor(rel)?.let { changedOut += it }
                }
            }
        }
        walk(srcPublicDir, "", 0)
    }

    private fun maskKey(key: String): String {
        val t = key.trim()
        return if (t.length <= 6) "••••" else "••••${t.takeLast(4)}"
    }

    private fun loadStateLocked() {
        val raw = HarnessCore.readTextWithBackup(stateFile)
        if (raw.isBlank()) return
        val m = JsonCodec.parseMap(raw).ifEmpty {
            val bak = File(stateFile.parentFile ?: File("."), "${stateFile.name}.bak")
            val bakRaw = runCatching { if (bak.isFile) bak.readText(Charsets.UTF_8) else "" }.getOrDefault("")
            if (bakRaw.isNotBlank()) JsonCodec.parseMap(bakRaw) else emptyMap()
        }
        if (m.isEmpty()) return
        states.putAll(parseStatesPayload(m))
        // Immediately scrub any legacy plaintext ephemeral deviceAuthUrl/deviceAuthCode left on disk by earlier versions.
        val hadLegacyTokenOnDisk = m.values.any { v ->
            val bm = v as? Map<*, *> ?: return@any false
            HarnessCore.mapStr(bm, "deviceAuthUrl").isNotBlank() || HarnessCore.mapStr(bm, "deviceAuthCode").isNotBlank()
        }
        if (hadLegacyTokenOnDisk) {
            saveStateLocked()
        }
    }

    private fun saveStateLocked() {
        runCatching {
            HarnessCore.writeTextAtomic(stateFile, serializeStatesPayload(states))
            runCatching {
                stateFile.setReadable(false, false)
                stateFile.setReadable(true, true)
                stateFile.setWritable(false, false)
                stateFile.setWritable(true, true)
            }
        }
    }
}
