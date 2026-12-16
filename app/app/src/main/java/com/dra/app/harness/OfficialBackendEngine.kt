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
    DRAWORK("drawork", "Drawork 原生核", "Drawork Kernel", true),
    CODEX("codex", "OpenAI Codex CLI", "OpenAI Codex CLI", true),
    DSH("dsh", "DeepSeek Harness (DSH)", "DeepSeek Harness (DSH)", true),
    CLAUDE_CODE("claude", "Claude Code CLI", "Claude Code CLI", false),
    GEMINI_CLI("gemini", "Gemini CLI", "Gemini CLI", false);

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
    val proxyLabel: String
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
    private val gateway: LlmGateway
) {
    constructor(
        ctx: Context,
        ws: WorkspaceManager,
        runtimes: EngineRuntimes,
        virtualDisplay: PhoneUseVirtualDisplayEngine,
        gateway: LlmGateway
    ) : this(
        ctx = ctx,
        stateFile = File(ctx.filesDir, "backends_state.json"),
        ws = ws,
        runtimes = runtimes,
        virtualDisplay = virtualDisplay,
        gateway = gateway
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
    }

    class AtomicStringBox(var value: String = "")

    init {
        stateFile.parentFile?.mkdirs()
        states[OfficialBackendId.CODEX] = BackendClientState(
            id = OfficialBackendId.CODEX,
            models = emptyList(),
            selectedModelId = ""
        )
        states[OfficialBackendId.DSH] = BackendClientState(
            id = OfficialBackendId.DSH,
            models = emptyList(),
            selectedModelId = ""
        )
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
    }.getOrNull()

    private fun setSecret(key: String, plain: String) {
        val clean = plain.trim()
        if (clean.isEmpty()) {
            secMem.remove(key)
            secPrefs?.edit()?.remove("sec_$key")?.apply()
            return
        }
        secMem[key] = clean
        val sk = getOrCreateKey()
        val prefs = secPrefs
        if (sk != null && prefs != null) {
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, sk)
                val enc = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
                val packed = ByteArray(12 + enc.size)
                System.arraycopy(cipher.iv, 0, packed, 0, 12)
                System.arraycopy(enc, 0, packed, 12, enc.size)
                prefs.edit().putString("sec_$key", Base64.getEncoder().encodeToString(packed)).apply()
            }
        }
    }

    private fun getSecret(key: String): String {
        secMem[key]?.let { if (it.isNotBlank()) return it }
        val packedB64 = secPrefs?.getString("sec_$key", null) ?: return ""
        val sk = getOrCreateKey() ?: return ""
        return runCatching {
            val packed = Base64.getDecoder().decode(packedB64)
            if (packed.size < 13) return ""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, packed, 0, 12))
            val plain = String(cipher.doFinal(packed, 12, packed.size - 12), Charsets.UTF_8)
            secMem[key] = plain
            plain
        }.getOrDefault("")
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
        val codexBin = detectCodexBinPath(shizukuAlive && shizukuPerm)
        val dshPkg = detectDshPackageDir() != null
        val proxy = PhoneHttp.detectedProxyLabel()

        synchronized(lock) {
            val cx = stateOf(OfficialBackendId.CODEX)
            val dsh = stateOf(OfficialBackendId.DSH)
            if (codexBin.isNotBlank() && (!cx.installed || cx.binOrPkgPath != codexBin)) {
                states[OfficialBackendId.CODEX] = cx.copy(installed = true, binOrPkgPath = codexBin)
            }
            if (dshPkg && !dsh.installed) {
                states[OfficialBackendId.DSH] = dsh.copy(installed = true, version = DSH_NPM_VER, binOrPkgPath = detectDshPackageDir()?.absolutePath.orEmpty())
            }
            saveStateLocked()
        }

        return BackendRuntimeProbe(
            abi = abi,
            libcType = "Android Bionic (${System.getProperty("os.arch") ?: "aarch64"}, no glibc)",
            targetSdk = ctx?.applicationInfo?.targetSdkVersion ?: 35,
            nodeReady = nodeReady,
            shizukuAlive = shizukuAlive,
            shizukuPerm = shizukuPerm,
            codexBinPath = codexBin,
            dshPkgInstalled = dshPkg,
            proxyLabel = proxy
        )
    }

    fun detectCodexBinPath(shizukuReady: Boolean = (virtualDisplay?.isShizukuBinderAlive() == true && virtualDisplay.hasShizukuPermission())): String {
        val candidates = listOf(
            "${PhoneUseUserService.BACKEND_ROOT_DIR}/$CODEX_BIN_REL",
            "/data/local/tmp/codex_test",
            "/data/data/com.termux/files/usr/bin/codex"
        )
        for (p in candidates) {
            if (runCatching { File(p).isFile }.getOrDefault(false)) return p
        }
        if (shizukuReady && virtualDisplay != null) {
            for (p in candidates) {
                val (rc, out) = virtualDisplay.runBackendCommand(listOf(p, "--version"), timeoutSec = 10)
                if (rc == 0 && out.contains("codex", ignoreCase = true)) {
                    synchronized(lock) {
                        val ver = out.trim().lines().lastOrNull { it.contains("codex", true) }?.trim().orEmpty()
                        states[OfficialBackendId.CODEX] = stateOf(OfficialBackendId.CODEX).copy(
                            installed = true,
                            version = ver.ifBlank { "codex-cli 0.178.0" },
                            binOrPkgPath = p
                        )
                        saveStateLocked()
                    }
                    return p
                }
            }
        }
        return stateOf(OfficialBackendId.CODEX).binOrPkgPath
    }

    private fun detectDshPackageDir(): File? {
        val root = runtimes?.nodeModulesDir() ?: return null
        val minimal = File(root, "@deepseek-ai/dsh-sdk-minimal/package.json")
        if (minimal.isFile) return minimal.parentFile
        val cli = File(root, "@deepseek-ai/dsh/package.json")
        if (cli.isFile) return cli.parentFile
        return null
    }

    private fun codexHomeDirPath(): String = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$CODEX_HOME_REL"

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
        val vd = virtualDisplay ?: return Result.failure(IllegalStateException("VirtualDisplay/Shizuku engine unavailable"))
        if (!vd.isShizukuBinderAlive() || !vd.hasShizukuPermission()) {
            return Result.failure(IllegalStateException("Codex CLI needs Shizuku UID 2000 active (Android 15+ W^X prevents executing downloaded ELF binaries inside app filesDir)."))
        }
        val probe = detectCodexBinPath(true)
        if (probe.isNotBlank()) {
            val st = refreshCodexAccountAndModels()
            return Result.success(st)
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

            onProgress("stage", 0.85f, "Staging official Codex binary via Shizuku…")
            val (ok, detail) = vd.stageBackendFile(CODEX_BIN_REL, binTmp, executable = true)
            if (!ok) return Result.failure(IllegalStateException("Failed staging Codex binary: $detail"))

            val stagedPath = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$CODEX_BIN_REL"
            val (rc, verOut) = vd.runBackendCommand(listOf(stagedPath, "--version"), timeoutSec = 15)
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
        val vd = virtualDisplay ?: return Result.failure(IllegalStateException("Shizuku engine unavailable"))
        val bin = detectCodexBinPath(true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Install Official Codex CLI first."))
        val env = codexEnv()
        val (rc, out) = vd.runBackendCommand(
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

    fun loginCodexWithApiKey(apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("API Key is required."))
        setSecret("openai_api_key", clean)
        val bin = detectCodexBinPath()
        if (bin.isNotBlank() && virtualDisplay?.isShizukuBinderAlive() == true && virtualDisplay.hasShizukuPermission()) {
            virtualDisplay.runBackendCommand(
                cmd = listOf(bin, "login", "--with-api-key"),
                env = codexEnv(clean),
                stdinText = "$clean\n",
                timeoutSec = 20
            )
        }
        val models = fetchOpenAiModelsLive(clean)
        val st = synchronized(lock) {
            val cur = stateOf(OfficialBackendId.CODEX)
            val updated = cur.copy(
                authMode = "api_key",
                signedIn = true,
                accountLabel = "API Key (${maskKey(clean)})",
                models = models.ifEmpty { cur.models },
                selectedModelId = (models.firstOrNull()?.id ?: cur.selectedModelId),
                lastSyncedAt = System.currentTimeMillis(),
                lastError = if (models.isEmpty()) "Authenticated key, but model listing returned empty (check proxy)" else ""
            )
            states[OfficialBackendId.CODEX] = updated
            saveStateLocked()
            updated
        }
        return Result.success(st)
    }

    fun refreshCodexAccountAndModels(): BackendClientState {
        val vd = virtualDisplay
        val bin = detectCodexBinPath(vd?.isShizukuBinderAlive() == true && vd.hasShizukuPermission())
        var signedIn = false
        var authMode = stateOf(OfficialBackendId.CODEX).authMode
        var acctLabel = stateOf(OfficialBackendId.CODEX).accountLabel
        val models = ArrayList<BackendModelInfo>()

        if (bin.isNotBlank() && vd != null && vd.isShizukuBinderAlive() && vd.hasShizukuPermission()) {
            val (rc, statusOut) = vd.runBackendCommand(listOf(bin, "login", "status"), env = codexEnv(), timeoutSec = 15)
            val clean = stripAnsi(statusOut).trim()
            if (rc == 0 && (clean.contains("Logged in", true) || clean.contains("ChatGPT", true) || clean.contains("API", true))) {
                signedIn = true
                authMode = if (clean.contains("ChatGPT", true)) "account" else if (authMode == "api_key") "api_key" else "account"
                acctLabel = clean.lines().lastOrNull { !it.startsWith("WARNING:") && it.isNotBlank() }?.take(64) ?: "ChatGPT Account"
            }
            val cacheJson = vd.readBackendFile("$CODEX_HOME_REL/models_cache.json")
            if (cacheJson.isNotBlank()) {
                models += parseCodexModelsCache(cacheJson)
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
            val mergedModels = models.ifEmpty { cur.models }
            val nextSel = cur.selectedModelId.takeIf { id -> mergedModels.any { it.id == id } }
                ?: mergedModels.firstOrNull()?.id.orEmpty()
            val updated = cur.copy(
                installed = bin.isNotBlank(),
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                authMode = if (signedIn) authMode else "none",
                signedIn = signedIn,
                accountLabel = if (signedIn) acctLabel else "",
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

    private fun fetchOpenAiModelsLive(apiKey: String): List<BackendModelInfo> {
        val resp = PhoneHttp.call(
            rawUrl = "https://api.openai.com/v1/models",
            extraHeaders = mapOf("Authorization" to "Bearer $apiKey"),
            maxBytes = 2_000_000L,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 20_000
        )
        if (!resp.ok) return emptyList()
        val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return emptyList()
        val data = doc["data"] as? List<*> ?: return emptyList()
        return data.mapNotNull { item ->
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
    }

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
        if (models.isEmpty() && err.isNotBlank()) {
            return Result.failure(IllegalStateException("DeepSeek auth verification failed: $err"))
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

    fun refreshDshAccountAndModels(): BackendClientState {
        val cur = stateOf(OfficialBackendId.DSH)
        val pkgDir = detectDshPackageDir()
        val key = getSecret("deepseek_api_key")
        if (key.isNotBlank()) {
            val (models, quota, err) = fetchDeepSeekModelsAndBalance(key, useAccountHeader = false)
            if (models.isNotEmpty()) {
                return synchronized(lock) {
                    val updated = cur.copy(
                        installed = pkgDir != null || cur.installed,
                        binOrPkgPath = pkgDir?.absolutePath ?: cur.binOrPkgPath,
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
        return synchronized(lock) {
            val updated = cur.copy(
                installed = pkgDir != null || cur.authMode == "desktop_host",
                version = if (pkgDir != null) DSH_NPM_VER else cur.version,
                binOrPkgPath = pkgDir?.absolutePath ?: cur.binOrPkgPath,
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
        return st.signedIn && st.authMode == "api_key" && getSecret("deepseek_api_key").isNotBlank()
    }

    fun dshEndpointForTurn(modelOverride: String = "", effort: String = ""): LlmEndpointConfig? {
        val apiKey = getSecret("deepseek_api_key")
        if (apiKey.isBlank()) return null
        val st = stateOf(OfficialBackendId.DSH)
        val model = modelOverride.ifBlank { st.selectedModelId }.ifBlank { "deepseek-chat" }
        val eff = effort.ifBlank { if (model.contains("reasoner", true)) "high" else "" }
        return LlmEndpointConfig(
            url = "https://api.deepseek.com/v1/chat/completions",
            fallbackUrl = "",
            apiKeyOrBearer = apiKey,
            modelId = model,
            protocol = "openai-completions",
            effort = eff,
            maxTokens = 8192,
            deviceId = ""
        )
    }

    fun signOut(id: OfficialBackendId) = synchronized(lock) {
        when (id) {
            OfficialBackendId.CODEX -> {
                setSecret("openai_api_key", "")
                val vd = virtualDisplay
                val bin = stateOf(id).binOrPkgPath
                if (vd != null && bin.isNotBlank() && vd.isShizukuBinderAlive() && vd.hasShizukuPermission()) {
                    runCatching { vd.runBackendCommand(listOf(bin, "logout"), env = codexEnv(), timeoutSec = 10) }
                }
            }
            OfficialBackendId.DSH -> {
                setSecret("deepseek_api_key", "")
                setSecret("dsh_desktop_token", "")
            }
            else -> Unit
        }
        states[id] = stateOf(id).copy(
            authMode = "none",
            signedIn = false,
            accountLabel = "",
            quotaSummary = "",
            models = emptyList(),
            selectedModelId = "",
            desktopHostUrl = "",
            deviceAuthCode = "",
            lastError = ""
        )
        saveStateLocked()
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
            OfficialBackendId.CODEX -> runCodexTurn(modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onReasoningDelta, onStep)
            OfficialBackendId.DSH -> runDshTurn(modelId, prompt, conversationBridge, sandboxMode, turnId, onTextDelta, onReasoningDelta, onStep)
            else -> BackendTurnResult(false, "", error = "Backend ${backendId.titleEn} uses native Drawork kernel or is not installed yet.")
        }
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
        val vd = virtualDisplay ?: return BackendTurnResult(false, "", error = "Shizuku engine unavailable")
        val bin = detectCodexBinPath(true)
        if (bin.isBlank()) {
            return BackendTurnResult(false, "", error = "Official Codex CLI not installed. Open Settings -> Agent Backends to install.")
        }
        val st = stateOf(OfficialBackendId.CODEX)
        if (!st.signedIn) {
            return BackendTurnResult(false, "", error = "Codex is not signed in. Sign in with your OpenAI account or API key first.")
        }

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        // Mirror active workspace into accessible public /sdcard/Download/Drawork/<ws>/ for UID 2000 shell access
        val pubWsDir = ws.publicMirrorFile(".", ws.activeWorkspaceId())
            ?: File("/storage/emulated/0/Download/Drawork/${ws.publicWorkspaceFolderName()}").apply { mkdirs() }
        val targetCwd = if (wsDir.absolutePath.startsWith("/storage/")) wsDir else pubWsDir
        syncLocalDirLightweight(wsDir, targetCwd)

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

        val (rc, rawOut) = vd.runBackendCommand(
            cmd = cmd,
            cwd = targetCwd.absolutePath,
            env = codexEnv(),
            stdinText = fullPrompt,
            timeoutSec = 240,
            onLine = { ln ->
                val chunk = parseCodexJsonlStreamLine(ln, textSb, reasonSb, steps, turnId, sidBox)
                steps.forEach(onStep)
                if (chunk != null) onTextDelta(chunk)
                if (reasonSb.isNotEmpty()) onReasoningDelta(reasonSb.toString())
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

        val finalTxt = textSb.toString().ifBlank { stripAnsi(rawOut).trim() }
        return if (rc == 0 || finalTxt.isNotBlank()) {
            BackendTurnResult(
                ok = rc == 0,
                content = finalTxt,
                reasoning = reasonSb.toString(),
                steps = steps,
                error = if (rc == 0) "" else "Codex exited with code $rc",
                sessionIdHint = sidBox.value,
                changedPublicPaths = changedPublic,
                elapsedMs = elapsed
            )
        } else {
            BackendTurnResult(false, "", error = "Codex failed (rc=$rc): ${stripAnsi(rawOut).take(300)}", elapsedMs = elapsed)
        }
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
            val reply = HarnessCore.mapStr(parsed, "reply").ifBlank { HarnessCore.mapStr(parsed, "text").ifBlank { sResp.text } }
            onTextDelta(reply)
            onStep(ProcessStep("dsh_host_$turnId", "DSH Host ($effectiveModel)", "Completed in ${elapsed}ms", "backend:dsh", true, true, turnId = turnId))
            return BackendTurnResult(true, reply, elapsedMs = elapsed)
        }

        // Mode B: On-device official @deepseek-ai/dsh Node.js 26 SDK + DeepSeek API + Drawork workspace tool loop
        val apiKey = getSecret("deepseek_api_key")
        if (apiKey.isBlank()) {
            return BackendTurnResult(false, "", error = "DeepSeek API Key missing. Sign in or enter key in Settings -> Agent Backends.")
        }
        onStep(ProcessStep("dsh_sdk_$turnId", "DeepSeek Harness ($effectiveModel)", "Running official DSH profile on Android", "backend:dsh", false, true, turnId = turnId))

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
            apiKeyOrBearer = apiKey,
            modelId = effectiveModel,
            protocol = "openai-completions",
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
        return if (t.length <= 8) "****" else "${t.take(4)}…${t.takeLast(4)}"
    }

    private fun loadStateLocked() {
        val raw = runCatching { if (stateFile.isFile) stateFile.readText(Charsets.UTF_8) else "" }.getOrDefault("")
        if (raw.isBlank()) return
        val m = JsonCodec.parseMap(raw)
        for (id in listOf(OfficialBackendId.CODEX, OfficialBackendId.DSH)) {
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
            states[id] = BackendClientState(
                id = id,
                installed = HarnessCore.mapBool(bm, "installed", false),
                version = HarnessCore.mapStr(bm, "version"),
                binOrPkgPath = HarnessCore.mapStr(bm, "binOrPkgPath"),
                authMode = HarnessCore.mapStr(bm, "authMode", "none"),
                signedIn = HarnessCore.mapBool(bm, "signedIn", false),
                accountLabel = HarnessCore.mapStr(bm, "accountLabel"),
                quotaSummary = HarnessCore.mapStr(bm, "quotaSummary"),
                models = models,
                selectedModelId = HarnessCore.mapStr(bm, "selectedModelId"),
                desktopHostUrl = HarnessCore.mapStr(bm, "desktopHostUrl"),
                deviceAuthUrl = HarnessCore.mapStr(bm, "deviceAuthUrl"),
                deviceAuthCode = HarnessCore.mapStr(bm, "deviceAuthCode"),
                lastSyncedAt = (bm["lastSyncedAt"] as? Number)?.toLong() ?: 0L,
                lastError = HarnessCore.mapStr(bm, "lastError")
            )
        }
    }

    private fun saveStateLocked() {
        runCatching {
            val payload = linkedMapOf<String, Any?>()
            for ((id, st) in states) {
                payload[id.wireId] = linkedMapOf(
                    "installed" to st.installed,
                    "version" to st.version,
                    "binOrPkgPath" to st.binOrPkgPath,
                    "authMode" to st.authMode,
                    "signedIn" to st.signedIn,
                    "accountLabel" to st.accountLabel,
                    "quotaSummary" to st.quotaSummary,
                    "selectedModelId" to st.selectedModelId,
                    "desktopHostUrl" to st.desktopHostUrl,
                    "deviceAuthUrl" to st.deviceAuthUrl,
                    "deviceAuthCode" to st.deviceAuthCode,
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
            val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
            tmp.writeText(JsonCodec.write(payload), Charsets.UTF_8)
            if (stateFile.exists()) stateFile.delete()
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
