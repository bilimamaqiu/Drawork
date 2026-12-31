package com.dra.app.harness

import android.content.Context
import android.os.Build
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

data class IsolatedSlotSnapshot(
    val backendId: OfficialBackendId,
    val running: Boolean,
    val kind: String, // "idle" | "auth" | "daemon"
    val guestHome: String,
    val port: Int = 0,
    val lastActiveAtMs: Long = 0L,
    val recentLogCount: Int = 0
)

class BackgroundBackendProcess(
    private val process: Process,
    val backendId: OfficialBackendId,
    val kind: String,
    val guestHome: String,
    val port: Int = 0
) {
    private val closed = AtomicBoolean(false)
    val startedAtMs: Long = System.currentTimeMillis()
    val lastActiveAtMs = AtomicLong(startedAtMs)
    @Volatile var detectedUrl: String = ""
    @Volatile var detectedDeviceCode: String = ""
    val isAlive: Boolean get() = !closed.get() && runCatching { process.isAlive }.getOrDefault(false)

    fun touch() { lastActiveAtMs.set(System.currentTimeMillis()) }

    fun sendLine(line: String): Boolean {
        if (!isAlive) return false
        touch()
        return runCatching {
            val os = process.outputStream
            os.write("$line\n".toByteArray(Charsets.UTF_8))
            os.flush()
            true
        }.getOrDefault(false)
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { process.outputStream.close() }
            LinuxContainerArchives.killProcessTree(process)
        }
    }
}

data class LinuxContainerStatus(
    val supportedAbi: Boolean = false,
    val abiUnsupportedReason: String = "",
    val prootAvailable: Boolean = false,
    val rootfsInstalled: Boolean = false,
    val nodeInstalled: Boolean = false,
    val debianVersion: String = "",
    val hasBundledRootfs: Boolean = false,
    val installedTools: Map<String, Boolean> = emptyMap(),
    val componentStatuses: Map<String, String> = emptyMap(), // "ready" | "missing" | "failed" | "unsupported"
    val diskUsageMb: Int = 0,
    val lastError: String = ""
) {
    val abiSupported: Boolean get() = supportedAbi
}

class LinuxInteractiveSession(
    private val process: Process,
    val title: String,
    val backendId: OfficialBackendId?
) {
    private val closed = AtomicBoolean(false)
    val isAlive: Boolean get() = !closed.get() && runCatching { process.isAlive }.getOrDefault(false)

    fun writeInput(text: String) {
        if (!isAlive) return
        runCatching {
            val os = process.outputStream
            os.write(text.toByteArray(Charsets.UTF_8))
            os.flush()
        }
    }

    fun sendLine(line: String) = writeInput("$line\n")
    fun sendCtrlC() = writeInput("\u0003")
    fun sendCtrlD() = writeInput("\u0004")

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { process.outputStream.close() }
            LinuxContainerArchives.killProcessTree(process)
        }
    }
}

/**
 * Rootless userspace Debian 12 (Bookworm) ARM64 PRoot runtime inside Drawork:
 * - Separates per-backend config/home directories (`/var/drawork/backends/{codex,dsh,agy}/home`).
 * - NOTE: PRoot is a userspace chroot/filesystem translation layer, NOT kernel-level container isolation.
 * - Atomic staging -> self-test -> backup/swap installation with fail-closed ready marker (schema v2).
 * - Digest-verified downloads for Node.js, official CLIs, and Debian rootfs (`SHA256SUMS`).
 */
class LinuxContainerEngine(
    private val ctx: Context?,
    private val ws: WorkspaceManager?,
    private val fallbackBaseDir: File? = null
) {
    companion object {
        const val ASSET_MUSL_LOADER = "linux/ld-musl-aarch64.so.1"
        const val ASSET_LIBATOMIC = "linux/libatomic.so.1"
        const val ASSET_FULL_DEBIAN = "linux/debian-bookworm-arm64-rootfs.tar.xz"
        const val ASSET_FULL_NODE = "linux/node-linux-arm64.tgz"
        const val ASSET_FULL_DSH = "linux/dsh-cli-linux.tgz"
        internal const val DSH_LIVE_STREAM_MARKER = "/* drawork-live-stream-v1 */"

        /**
         * Injects a `ctx.on("agent/assistant-stream", ...)` listener right after `session.event`
         * forwarding inside `dsh-sdk-jsonrpc-server/lib/index.js`. Returns original text if already
         * patched, or null if the expected anchor is absent (so unknown future DSH versions stay intact).
         */
        internal fun patchDshSdkServerJsSource(source: String): String? {
            if (source.contains(DSH_LIVE_STREAM_MARKER)) return source
            val anchor = "this.transport.notify(\"session.event\", payload);\n\t\t}));"
            val anchorCrLf = "this.transport.notify(\"session.event\", payload);\r\n\t\t}));"
            val chosen = when {
                source.contains(anchorCrLf) -> anchorCrLf
                source.contains(anchor) -> anchor
                else -> return null
            }
            val nl = if (chosen == anchorCrLf) "\r\n" else "\n"
            val injection = listOf(
                chosen,
                "\t\t$DSH_LIVE_STREAM_MARKER",
                "\t\tthis.disposers.push(ctx.on(\"agent/assistant-stream\", ({ agent, frame }) => {",
                "\t\t\tif (!agent || !agent.session || !frame || frame.type !== \"chunk\") return;",
                "\t\t\tconst c = frame.chunk;",
                "\t\t\tif (!c || (c.type !== \"text-delta\" && c.type !== \"reasoning-delta\")) return;",
                "\t\t\tif (typeof c.text !== \"string\" || c.text.length === 0) return;",
                "\t\t\tthis.transport.notify(\"session.stream\", {",
                "\t\t\t\tsessionId: String(agent.session.id),",
                "\t\t\t\tattemptId: String(frame.attemptId ?? \"\"),",
                "\t\t\t\tturn: frame.turn,",
                "\t\t\t\tstep: frame.step,",
                "\t\t\t\tchunkType: c.type,",
                "\t\t\t\tindex: c.index,",
                "\t\t\t\ttext: c.text",
                "\t\t\t});",
                "\t\t}));"
            ).joinToString(nl)
            return source.replaceFirst(chosen, injection)
        }

        private const val TUNA_DEBIAN_BASE = "https://mirrors.tuna.tsinghua.edu.cn/lxc-images/images/debian/bookworm/arm64/default/"
        private const val LXC_DEBIAN_BASE = "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/"
        private const val NODE_VER = PinnedBackendLock.NODE_VERSION
        private const val NODE_SHA256 = PinnedBackendLock.NODE_SHA256
        private const val NODE_MIRROR_URL = "https://npmmirror.com/mirrors/node/$NODE_VER/node-$NODE_VER-linux-arm64.tar.gz"
        private const val NODE_OFFICIAL_URL = PinnedBackendLock.NODE_TARBALL
        const val MIRROR_AUTO = "auto"
        const val MIRROR_CN = "cn"
        const val MIRROR_GLOBAL = "global"
        const val DSH_LOCAL_PORT = 17391
        const val BACKEND_IDLE_SLEEP_MS = 10L * 60_000L
        internal const val MIN_INSTALL_FREE_BYTES = 550L * 1024L * 1024L // 550 MB safety margin
        internal const val CODEX_PACKAGE_MANIFEST_JSON =
            """{"layoutVersion":1,"version":"${PinnedBackendLock.CODEX_VERSION}","target":"aarch64-unknown-linux-musl","variant":"codex","entrypoint":"bin/codex","resourcesDir":"codex-resources","pathDir":"codex-path"}""" + "\n"

        private val SNAPSHOT_RX = Regex("""202[0-9]{5}_[0-9]{2}:[0-9]{2}""")
        private val SHA256_LINE_RX = Regex("""(?m)^\s*([0-9a-fA-F]{64})\s+\*?\.?/?rootfs\.tar\.xz\s*$""")

        internal fun parseDebianRootfsSha256(sumsText: String): String =
            SHA256_LINE_RX.find(sumsText)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()

        internal fun extractOAuthUrls(chunk: String): List<String> {
            val clean = OfficialBackendModels.stripAnsi(chunk)
            return Regex("""https?://[^\s\)\]"'<>]+""", RegexOption.IGNORE_CASE)
                .findAll(clean)
                .map { it.value.trimEnd('.', ',', ';') }
                .filter { u ->
                    u.contains("openai.com", true) ||
                        u.contains("chatgpt.com", true) ||
                        u.contains("accounts.google.com", true) ||
                        u.contains("deepseek.com", true) ||
                        u.contains("127.0.0.1:", true) ||
                        u.contains("localhost:", true) ||
                        u.contains("auth", true) ||
                        u.contains("login", true) ||
                        u.contains("oauth", true)
                }
                .distinct()
                .toList()
        }

        internal fun pickBackendAuthUrl(id: OfficialBackendId, text: String): String {
            val urls = extractOAuthUrls(text)
            if (urls.isEmpty()) return ""
            return when (id) {
                OfficialBackendId.DSH ->
                    urls.firstOrNull { (it.contains("127.0.0.1") || it.contains("localhost")) && it.contains("token=", true) }
                        ?: urls.firstOrNull { it.contains("127.0.0.1:") || it.contains("localhost:") }
                OfficialBackendId.CODEX ->
                    urls.firstOrNull { it.contains("auth.openai.com", true) }
                        ?: urls.firstOrNull { (it.contains("openai.com", true) || it.contains("chatgpt.com", true)) && (it.contains("oauth", true) || it.contains("device", true) || it.contains("auth", true) || it.contains("login", true)) }
                        ?: urls.firstOrNull { it.contains("openai.com", true) || it.contains("chatgpt.com", true) }
                OfficialBackendId.ANTIGRAVITY ->
                    urls.firstOrNull { it.contains("accounts.google.com", true) }
                OfficialBackendId.DRAWORK -> null
            }.orEmpty()
        }

        internal fun extractDeviceCode(chunk: String): String {
            val clean = OfficialBackendModels.stripAnsi(chunk)
            return Regex("""\b([A-Z0-9]{4,5}-[A-Z0-9]{4,5})\b""").find(clean)?.groupValues?.getOrNull(1).orEmpty()
        }
    }

    private val baseDir: File get() = File(ctx?.filesDir ?: ws?.baseDir ?: fallbackBaseDir ?: File("."), "linux_container")
    val rootfsDir: File get() = File(baseDir, "debian_arm64")
    private val backupRootfsDir: File get() = File(baseDir, "debian_arm64.backup")
    private val prootLibDir: File get() = File(baseDir, "proot_lib")
    private val prootTmpDir: File get() = File(baseDir, "tmp")
    private val readyMarker: File get() = File(baseDir, ".debian_ready_v2")
    private val legacyReadyMarker: File get() = File(baseDir, ".debian_ready_v1")
    private val lastErrorFile: File get() = File(baseDir, "last_error.txt")

    private val installMutex = Any()
    private val prootSetupLock = Any()
    private val slotLock = Any()
    private val isolatedSlots = ConcurrentHashMap<OfficialBackendId, BackgroundBackendProcess>()
    private val activeTurnProcesses = ConcurrentHashMap<String, Process>()
    private val cancelledKeys = ConcurrentHashMap.newKeySet<String>()
    private val backendLogBuffers = ConcurrentHashMap<OfficialBackendId, ArrayDeque<String>>()
    private val logLock = Any()
    @Volatile private var cachedDiskUsageMb: Int = 0
    @Volatile private var cachedDiskUsageAtMs: Long = 0L
    @Volatile var onBeforeRootfsChange: (() -> Unit)? = null

    // Test hooks for unit testing without real PRoot hardware
    internal var abiOverrideForTest: Boolean? = null
    internal var minFreeBytesForTest: Long? = null
    internal var selfTestOverrideForTest: ((File) -> Pair<Int, String>)? = null

    fun guestBackendRoot(id: OfficialBackendId): String = "/var/drawork/backends/${id.wireId}"
    fun guestBackendHome(id: OfficialBackendId): String = "/var/drawork/backends/${id.wireId}/home"
    fun hostBackendHome(id: OfficialBackendId, root: File = rootfsDir): File =
        File(root, "var/drawork/backends/${id.wireId}/home")

    private fun persistLastError(msg: String) {
        runCatching {
            baseDir.mkdirs()
            if (msg.isBlank()) lastErrorFile.delete()
            else HarnessCore.writeTextAtomic(lastErrorFile, msg.take(600))
        }
    }

    private fun readLastError(): String =
        runCatching { if (lastErrorFile.isFile) lastErrorFile.readText(Charsets.UTF_8).trim() else "" }.getOrDefault("")

    fun ensureIsolatedBackendDirs(id: OfficialBackendId, root: File = rootfsDir): File {
        val base = File(root, "var/drawork/backends/${id.wireId}")
        val home = File(base, "home").apply { mkdirs() }
        File(base, "tmp").apply {
            mkdirs()
            setWritable(true, false); setReadable(true, false); setExecutable(true, false)
        }
        File(home, ".config/pip").mkdirs()
        File(home, ".local/share").mkdirs()
        File(home, ".cache").mkdirs()
        when (id) {
            OfficialBackendId.CODEX -> File(home, ".codex").mkdirs()
            OfficialBackendId.DSH -> {
                File(home, ".dsh").mkdirs()
                File(home, "Documents").mkdirs()
                File(home, "Desktop").mkdirs()
                File(home, "workspace").mkdirs()
                ensureDshHeadlessAuthPatch(home)
            }
            OfficialBackendId.ANTIGRAVITY -> File(home, ".agy").mkdirs()
            OfficialBackendId.DRAWORK -> Unit
        }
        val useCn = preferChinaMirrors()
        val npmReg = if (useCn) "https://registry.npmmirror.com" else "https://registry.npmjs.org"
        runCatching { File(home, ".npmrc").writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }
        val pipUrl = if (useCn) "https://mirrors.aliyun.com/pypi/simple/" else "https://pypi.org/simple/"
        runCatching { File(home, ".config/pip/pip.conf").writeText("[global]\nindex-url = $pipUrl\n", Charsets.UTF_8) }
        return home
    }

    /**
     * Official `@deepseek-ai/dsh-headless` and `@deepseek-ai/dsh-sdk-app` disable saved credential
     * store by default unless `$DSH_HOME/profiles/{headless,sdk}/cordis.patch.yml` explicitly re-enables
     * `credentials` / `deepseek-account` / `llm-deepseek-account`.
     */
    fun ensureDshHeadlessAuthPatch(dshHomeHost: File = hostBackendHome(OfficialBackendId.DSH)) {
        runCatching {
            val headlessDir = File(dshHomeHost, ".dsh/profiles/headless").apply { mkdirs() }
            val headlessPatch = File(headlessDir, "cordis.patch.yml")
            val headlessRequired = """
                - id: credentials
                  disabled: false
                - id: authorization
                  disabled: false
                - id: deepseek-account
                  disabled: false
            """.trimIndent() + "\n"
            mergeDshCordisPatchAtomic(
                file = headlessPatch,
                markerKeys = listOf("deepseek-account", "credentials"),
                requiredBlock = headlessRequired
            )

            val sdkDir = File(dshHomeHost, ".dsh/profiles/sdk").apply { mkdirs() }
            val sdkPatch = File(sdkDir, "cordis.patch.yml")
            val sdkRequired = """
                - id: credentials
                  config:
                    disabled: false
                - id: llm-deepseek-account
                  config:
                    disabled: false
                - id: deepseek-account
                  config:
                    disabled: false
                - id: sandbox-policy
                  config:
                    mode: !!js process.env.DSH_PERMISSION_MODE ?? 'workspace-write'
                    workspaceRoot: !!js process.cwd()
                - id: sdk-jsonrpc-server
                  config:
                    startupWaitMs: 600
            """.trimIndent() + "\n"
            mergeDshCordisPatchAtomic(
                file = sdkPatch,
                markerKeys = listOf("llm-deepseek-account", "sandbox-policy", "startupWaitMs"),
                requiredBlock = sdkRequired
            )
        }
        ensureDshSdkLiveStreamPatch()
    }

    private fun mergeDshCordisPatchAtomic(file: File, markerKeys: List<String>, requiredBlock: String) {
        synchronized(prootSetupLock) {
            val begin = "# >>> drawork-dsh-defaults"
            val end = "# <<< drawork-dsh-defaults"
            val cur = if (file.isFile) file.readText(Charsets.UTF_8) else ""
            if (cur.isNotBlank() && markerKeys.all { cur.contains(it) }) return
            val marked = "$begin\n${requiredBlock.trimEnd()}\n$end\n"
            val next = when {
                cur.isBlank() -> marked
                cur.contains(begin) && cur.contains(end) -> {
                    val s = cur.indexOf(begin)
                    val e = cur.indexOf(end) + end.length
                    (cur.substring(0, s).trimEnd() + "\n\n" + marked + "\n" + cur.substring(e).trimStart()).trim() + "\n"
                }
                else -> cur.trimEnd() + "\n\n" + marked
            }
            val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
            try {
                tmp.writeText(next, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                if (tmp.exists()) runCatching { tmp.delete() }
            }
        }
    }

    /**
     * Patches `@deepseek-ai/dsh-sdk-jsonrpc-server/lib/index.js` idempotently so `dsh --profile sdk`
     * forwards live `agent/assistant-stream` text/reasoning deltas as `session.stream` JSON-RPC
     * notifications instead of waiting until the settled `assistant/message` completes.
     */
    fun ensureDshSdkLiveStreamPatch(root: File = rootfsDir) {
        val candidates = listOf(
            File(root, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-sdk-jsonrpc-server/lib/index.js"),
            File(root, "usr/local/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-sdk-jsonrpc-server/lib/index.js"),
            File(root, "usr/local/lib/node_modules/@deepseek-ai/dsh-sdk-jsonrpc-server/lib/index.js")
        )
        for (file in candidates) {
            if (!file.isFile) continue
            runCatching {
                val src = file.readText(Charsets.UTF_8)
                val patched = patchDshSdkServerJsSource(src)
                if (patched != null && patched != src) {
                    file.writeText(patched, Charsets.UTF_8)
                }
            }
        }
    }

    fun isolatedEnvFor(id: OfficialBackendId, root: File = rootfsDir): Map<String, String> {
        ensureIsolatedBackendDirs(id, root)
        val gHome = guestBackendHome(id)
        val gTmp = "${guestBackendRoot(id)}/tmp"
        val env = LinkedHashMap<String, String>()
        env["HOME"] = gHome
        env["TMPDIR"] = gTmp
        env["XDG_CONFIG_HOME"] = "$gHome/.config"
        env["XDG_DATA_HOME"] = "$gHome/.local/share"
        env["XDG_CACHE_HOME"] = "$gHome/.cache"
        env["BROWSER"] = "echo"
        when (id) {
            OfficialBackendId.CODEX -> env["CODEX_HOME"] = "$gHome/.codex"
            OfficialBackendId.DSH -> {
                env["DSH_HOME"] = "$gHome/.dsh"
                env["DSH_AGENTS_HOME"] = "$gHome/.agents"
            }
            OfficialBackendId.ANTIGRAVITY -> {
                env["AGY_HOME"] = "$gHome/.agy"
                env["DBUS_SESSION_BUS_ADDRESS"] = ""
            }
            OfficialBackendId.DRAWORK -> Unit
        }
        return env
    }

    fun appendBackendLog(id: OfficialBackendId, line: String) {
        val clean = OfficialBackendModels.stripAnsi(line).trim()
        if (clean.isBlank()) return
        synchronized(logLock) {
            val q = backendLogBuffers.getOrPut(id) { ArrayDeque(128) }
            val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            q.addLast("[$ts] ${clean.take(260)}")
            while (q.size > 120) q.removeFirst()
        }
    }

    fun snapshotBackendLogs(id: OfficialBackendId): List<String> = synchronized(logLock) {
        backendLogBuffers[id]?.toList().orEmpty()
    }

    fun clearBackendLogs(id: OfficialBackendId) = synchronized(logLock) {
        backendLogBuffers[id]?.clear()
    }

    fun snapshotAllSlotStates(): List<IsolatedSlotSnapshot> =
        listOf(
            OfficialBackendId.CODEX,
            OfficialBackendId.DSH,
            OfficialBackendId.ANTIGRAVITY
        ).map { id ->
            val slot = isolatedSlots[id]
            val alive = slot?.isAlive == true
            IsolatedSlotSnapshot(
                backendId = id,
                running = alive,
                kind = if (alive) slot!!.kind else "idle",
                guestHome = guestBackendHome(id),
                port = if (alive) slot!!.port else 0,
                lastActiveAtMs = slot?.lastActiveAtMs?.get() ?: 0L,
                recentLogCount = synchronized(logLock) { backendLogBuffers[id]?.size ?: 0 }
            )
        }

    fun getBackgroundSlot(id: OfficialBackendId): BackgroundBackendProcess? =
        isolatedSlots[id]?.takeIf { it.isAlive }

    fun stopBackgroundSlot(id: OfficialBackendId) {
        val removed = synchronized(slotLock) { isolatedSlots.remove(id) }
        removed?.close()
        appendBackendLog(id, "Stopped background slot.")
    }

    fun stopAllBackgroundSlots() {
        isolatedSlots.keys.toList().forEach { stopBackgroundSlot(it) }
    }

    /**
     * Immediately kills any active PRoot turn process tree matching [cancelKeyOrSessionPrefix].
     */
    fun cancelTurnProcesses(cancelKeyOrSessionPrefix: String) {
        if (cancelKeyOrSessionPrefix.isBlank()) return
        cancelledKeys.add(cancelKeyOrSessionPrefix)
        val matched = activeTurnProcesses.entries.filter { (k, _) ->
            k == cancelKeyOrSessionPrefix || k.startsWith("$cancelKeyOrSessionPrefix::")
        }
        for ((k, proc) in matched) {
            cancelledKeys.add(k)
            activeTurnProcesses.remove(k, proc)
            LinuxContainerArchives.killProcessTree(proc)
        }
    }

    fun clearCancelledKey(cancelKey: String) {
        if (cancelKey.isBlank()) return
        cancelledKeys.remove(cancelKey)
        cancelledKeys.removeIf { it.startsWith("$cancelKey::") }
    }

    fun clearExactCancelledKey(key: String) {
        if (key.isBlank()) return
        cancelledKeys.remove(key)
    }

    internal fun isKeyCancelled(cancelKey: String): Boolean {
        if (cancelKey.isBlank()) return false
        if (cancelledKeys.contains(cancelKey)) return true
        val prefix = cancelKey.substringBefore("::")
        return prefix.isNotBlank() && cancelledKeys.contains(prefix)
    }

    fun sweepIdleBackgroundSlots() {
        val now = System.currentTimeMillis()
        val toClose = ArrayList<Pair<OfficialBackendId, BackgroundBackendProcess>>()
        synchronized(slotLock) {
            isolatedSlots.entries.toList().forEach { (id, slot) ->
                if (!slot.isAlive) {
                    isolatedSlots.remove(id, slot)
                } else if (slot.kind == "daemon" && (now - slot.lastActiveAtMs.get()) > BACKEND_IDLE_SLEEP_MS) {
                    isolatedSlots.remove(id, slot)
                    toClose += id to slot
                }
            }
        }
        toClose.forEach { (id, slot) ->
            appendBackendLog(id, "Auto-sleeping idle daemon to save battery/RAM.")
            slot.close()
        }
    }

    fun startIsolatedBackgroundProcess(
        id: OfficialBackendId,
        kind: String,
        bashScript: String,
        port: Int = 0,
        guestWorkDir: String = "/workspace",
        hostWorkspaceDir: File? = null,
        extraEnv: Map<String, String> = emptyMap(),
        onLine: (String) -> Unit = {},
        onExit: (Int) -> Unit = {}
    ): Result<BackgroundBackendProcess> {
        if (!isRootfsReady()) {
            return Result.failure(IllegalStateException("Debian Linux runtime is not installed yet."))
        }
        val isoEnv = LinkedHashMap(isolatedEnvFor(id))
        isoEnv.putAll(extraEnv)
        val built = buildProotCommand(listOf("/bin/bash", "-c", bashScript), guestWorkDir, hostWorkspaceDir = hostWorkspaceDir)
            ?: return Result.failure(IllegalStateException("PRoot runtime unavailable"))
        return runCatching {
            val (proc, slot) = synchronized(slotLock) {
                isolatedSlots.remove(id)?.close()
                val pb = ProcessBuilder(built.first)
                pb.redirectErrorStream(true)
                val pe = pb.environment()
                pe.clear()
                built.second.forEach { (k, v) -> pe[k] = v }
                isoEnv.forEach { (k, v) -> pe[k] = v }
                appendBackendLog(id, "Spawning $kind slot in ${guestBackendHome(id)}")
                val p = pb.start()
                val created = BackgroundBackendProcess(p, id, kind, guestBackendHome(id), port)
                isolatedSlots.put(id, created)?.close()
                p to created
            }
            Thread({
                runCatching {
                    val buf = CharArray(2048)
                    val reader = java.io.InputStreamReader(proc.inputStream, Charsets.UTF_8)
                    val lineCarry = StringBuilder()
                    fun handleLine(ln: String) {
                        val picked = pickBackendAuthUrl(id, ln)
                        if (picked.isNotBlank()) {
                            val cur = slot.detectedUrl
                            if (cur.isBlank() || (picked.contains("token=", true) && !cur.contains("token=", true))) {
                                slot.detectedUrl = picked
                            }
                        }
                        val code = extractDeviceCode(ln)
                        if (code.isNotBlank() && slot.detectedDeviceCode.isBlank()) slot.detectedDeviceCode = code
                        appendBackendLog(id, ln)
                        onLine(ln)
                    }
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        slot.touch()
                        lineCarry.append(buf, 0, n)
                        while (true) {
                            val nl = lineCarry.indexOf('\n')
                            if (nl < 0) break
                            val ln = lineCarry.substring(0, nl).trimEnd('\r')
                            lineCarry.delete(0, nl + 1)
                            if (ln.isNotBlank()) handleLine(ln)
                        }
                    }
                    if (lineCarry.isNotEmpty()) {
                        val tail = lineCarry.toString().trimEnd('\r')
                        if (tail.isNotBlank()) handleLine(tail)
                    }
                }
                val rc = runCatching { proc.waitFor() }.getOrDefault(-1)
                appendBackendLog(id, "Slot $kind exited (rc=$rc)")
                isolatedSlots.remove(id, slot)
                onExit(rc)
            }, "dra-iso-${id.wireId}").apply { isDaemon = true; start() }
            slot
        }
    }

    /**
     * Spawns a long-lived isolated backend process inside Debian PRoot with separate stdout (pure JSON/JSON-RPC)
     * and stderr (drained to backend logs so warnings never corrupt structured protocol frames).
     */
    internal fun spawnBackendProcess(
        id: OfficialBackendId,
        guestCmd: List<String>,
        guestWorkDir: String = "/workspace",
        hostWorkspaceDir: File? = null,
        extraEnv: Map<String, String> = emptyMap()
    ): Result<Process> {
        if (!isRootfsReady()) return Result.failure(IllegalStateException("Debian Linux runtime is not installed yet."))
        val built = buildProotCommand(
            guestCmd = guestCmd,
            guestWorkDir = guestWorkDir,
            hostWorkspaceDir = hostWorkspaceDir
        ) ?: return Result.failure(IllegalStateException("PRoot runtime unavailable on this device."))
        val mergedEnv = LinkedHashMap<String, String>(built.second)
        mergedEnv.putAll(isolatedEnvFor(id))
        mergedEnv.putAll(extraEnv)
        return runCatching {
            val pb = ProcessBuilder(built.first)
            pb.redirectErrorStream(false)
            val pe = pb.environment()
            pe.clear()
            mergedEnv.forEach { (k, v) -> pe[k] = v }
            pb.start()
        }
    }

    fun execForBackend(
        id: OfficialBackendId,
        bashScript: String,
        guestWorkDir: String = "/workspace",
        hostWorkspaceDir: File? = null,
        extraEnv: Map<String, String> = emptyMap(),
        stdinText: String = "",
        timeoutSec: Int = 180,
        quiet: Boolean = false,
        cancelKey: String = "",
        onLine: ((String) -> Unit)? = null
    ): Pair<Int, String> {
        val merged = LinkedHashMap(isolatedEnvFor(id))
        merged.putAll(extraEnv)
        return execInLinux(
            bashScript = bashScript,
            guestWorkDir = guestWorkDir,
            hostWorkspaceDir = hostWorkspaceDir,
            extraEnv = merged,
            stdinText = stdinText,
            timeoutSec = timeoutSec,
            cancelKey = cancelKey,
            onLine = { ln ->
                if (!quiet) appendBackendLog(id, ln)
                onLine?.invoke(ln)
            }
        )
    }

    private fun nativeLibDir(): File? = ctx?.applicationInfo?.nativeLibraryDir?.let { File(it) }
    private fun prootBin(): File? = nativeLibDir()?.let { File(it, "libproot.so") }?.takeIf { it.isFile }
    private fun prootLoader(): File? = nativeLibDir()?.let { File(it, "libproot_loader.so") }?.takeIf { it.isFile }
    private fun prootTalloc(): File? = nativeLibDir()?.let { File(it, "libproot_talloc.so") }?.takeIf { it.isFile }
    private fun prootShmem(): File? = nativeLibDir()?.let { File(it, "libandroid-shmem.so") }?.takeIf { it.isFile }

    fun hasPackagedFullCodex(): Boolean =
        nativeLibDir()?.let { File(it, "libcodex_cli.so").let { f -> f.isFile && f.length() > 1_000_000L } } == true

    fun isCodexCodeModeHostReady(root: File = rootfsDir): Boolean {
        val fullCmh = nativeLibDir()?.let { File(it, "libcodex_code_mode_host.so").let { f -> f.isFile && f.length() > 1_000_000L } } == true
        if (fullCmh) return true
        val pkgCmh = File(root, "usr/local/lib/codex/bin/codex-code-mode-host")
        if (pkgCmh.isFile && pkgCmh.length() > 1_000_000L) return true
        val legacyCmh = File(root, "usr/local/bin/codex-code-mode-host")
        return legacyCmh.isFile && legacyCmh.length() > 1_000_000L
    }

    fun hasBundledAsset(assetPath: String): Boolean {
        val am = ctx?.assets ?: return false
        return runCatching { am.open(assetPath).use { true } }.getOrDefault(false)
    }

    fun isArm64Device(): Boolean {
        abiOverrideForTest?.let { return it }
        val abis = runCatching { Build.SUPPORTED_ABIS.toList() }.getOrDefault(emptyList())
        return abis.any { it.contains("arm64", true) } || (System.getProperty("os.arch") ?: "").contains("aarch64", true)
    }

    fun isRootfsReady(): Boolean {
        val markerOk = readyMarker.isFile || legacyReadyMarker.isFile
        val prootOk = prootBin() != null && prootLoader() != null && prootTalloc() != null
        val bashOk = File(rootfsDir, "usr/bin/bash").isFile
        return markerOk && prootOk && bashOk
    }

    private fun isValidGuestBinaryOrWrapper(guestBin: File, packagedLibName: String, requireCodexHost: Boolean = false): Boolean {
        val nDir = nativeLibDir()
        val hasPackaged = nDir != null && File(nDir, packagedLibName).let { it.isFile && it.length() > 1_000_000L }
        if (hasPackaged) {
            return if (requireCodexHost) isCodexCodeModeHostReady() else true
        }
        if (!guestBin.exists()) return false
        if (guestBin.isFile && guestBin.length() == 0L) return false
        if (guestBin.isFile && guestBin.length() < 512L) {
            val txt = runCatching { guestBin.readText(Charsets.UTF_8) }.getOrDefault("")
            val soMatch = Regex("""/dra_libs/(lib[a-zA-Z0-9_]+\.so)""").find(txt)?.groupValues?.getOrNull(1)
            if (!soMatch.isNullOrBlank()) {
                val targetLib = nDir?.let { File(it, soMatch) }
                if (targetLib == null || !targetLib.isFile || targetLib.length() <= 1_000_000L) return false
            }
            if (txt.contains("/usr/local/lib/codex/bin/codex")) {
                val realBin = File(rootfsDir, "usr/local/lib/codex/bin/codex")
                if (!realBin.isFile || realBin.length() <= 1_000_000L) return false
            }
        }
        return if (requireCodexHost) isCodexCodeModeHostReady() else true
    }

    fun quickStatus(includeDiskUsage: Boolean = true): LinuxContainerStatus {
        val abiOk = isArm64Device()
        val abiReason = if (abiOk) "" else {
            val primary = runCatching { Build.SUPPORTED_ABIS.firstOrNull().orEmpty() }.getOrDefault("")
            primary.ifBlank { System.getProperty("os.arch") ?: "non-arm64" }
        }
        val prootOk = prootBin() != null && prootLoader() != null && prootTalloc() != null
        val ready = isRootfsReady()
        val debVer = if (ready) {
            runCatching { File(rootfsDir, "etc/debian_version").readText().trim() }.getOrDefault("12")
        } else ""
        val nodeOk = ready && File(rootfsDir, "usr/local/bin/node").let { it.isFile && it.length() > 10_000_000L }
        val codexOk = ready && isValidGuestBinaryOrWrapper(File(rootfsDir, "usr/local/bin/codex"), "libcodex_cli.so", requireCodexHost = true)
        val dshOk = ready && File(rootfsDir, "usr/local/bin/dsh").isFile &&
            (File(rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js").isFile ||
                File(rootfsDir, "usr/local/lib/node_modules/@deepseek-ai/dsh/lib/bin.js").isFile)
        val agyOk = ready && isValidGuestBinaryOrWrapper(File(rootfsDir, "usr/local/bin/agy"), "libagy_cli.so")
        val tools = linkedMapOf(
            "codex" to codexOk,
            "dsh" to dshOk,
            "agy" to agyOk
        )
        val comp = linkedMapOf(
            "rootfs" to when {
                !abiOk -> "unsupported"
                ready -> "ready"
                else -> "missing"
            },
            "node" to if (!abiOk) "unsupported" else if (nodeOk) "ready" else "missing",
            "codex" to if (!abiOk) "unsupported" else if (codexOk) "ready" else "missing",
            "dsh" to if (!abiOk) "unsupported" else if (dshOk) "ready" else "missing",
            "agy" to if (!abiOk) "unsupported" else if (agyOk) "ready" else "missing"
        )
        val now = System.currentTimeMillis()
        val diskMb = when {
            !rootfsDir.isDirectory -> {
                cachedDiskUsageMb = 0
                cachedDiskUsageAtMs = 0L
                0
            }
            !includeDiskUsage -> cachedDiskUsageMb
            cachedDiskUsageMb > 0 && cachedDiskUsageAtMs > 0L && (now - cachedDiskUsageAtMs < 30_000L) -> cachedDiskUsageMb
            else -> LinuxContainerArchives.computeDirSizeMb(rootfsDir).also {
                cachedDiskUsageMb = it
                cachedDiskUsageAtMs = now
            }
        }
        return LinuxContainerStatus(
            supportedAbi = abiOk,
            abiUnsupportedReason = abiReason,
            prootAvailable = prootOk,
            rootfsInstalled = ready,
            nodeInstalled = nodeOk,
            debianVersion = debVer,
            hasBundledRootfs = hasBundledAsset(ASSET_FULL_DEBIAN),
            installedTools = tools,
            componentStatuses = comp,
            diskUsageMb = diskMb,
            lastError = readLastError()
        )
    }

    private fun ensureProotSupportLibs(): Boolean = synchronized(prootSetupLock) {
        val talloc = prootTalloc() ?: return false
        val shmem = prootShmem()
        prootLibDir.mkdirs()
        prootTmpDir.mkdirs()
        LinuxContainerArchives.createSymlinkForce(talloc.absolutePath, File(prootLibDir, "libtalloc.so.2"))
        LinuxContainerArchives.createSymlinkForce(talloc.absolutePath, File(prootLibDir, "libtalloc.so"))
        if (shmem != null) {
            LinuxContainerArchives.createSymlinkForce(shmem.absolutePath, File(prootLibDir, "libandroid-shmem.so"))
        }
        true
    }

    internal fun buildProotCommand(
        guestCmd: List<String>,
        guestWorkDir: String = "/workspace",
        extraBinds: List<String> = emptyList(),
        hostWorkspaceDir: File? = null,
        targetRootfs: File = rootfsDir
    ): Pair<List<String>, Map<String, String>>? {
        val proot = prootBin() ?: return null
        val loader = prootLoader() ?: return null
        if (!ensureProotSupportLibs()) return null
        val nDir = nativeLibDir()?.absolutePath.orEmpty()
        val wsDir = (hostWorkspaceDir ?: ws?.activeDir() ?: fallbackBaseDir ?: baseDir)
            .apply { if (!isDirectory) mkdirs() }.absolutePath

        val args = ArrayList<String>().apply {
            add(proot.absolutePath)
            add("--link2symlink")
            add("-0")
            add("-r")
            add(targetRootfs.absolutePath)
            add("-b"); add("/dev")
            add("-b"); add("/proc")
            add("-b"); add("/sys")
            add("-b"); add("$wsDir:/workspace")
            if (nDir.isNotBlank()) {
                add("-b"); add("$nDir:/dra_libs")
                // Zero-copy Full Edition Codex package layout so `codex` resolves sibling `codex-code-mode-host`
                // and `codex-path/rg` via `/proc/self/exe` + `codex-package.json` without duplicating 370MB on disk.
                val libCodex = File(nDir, "libcodex_cli.so")
                if (libCodex.isFile && libCodex.length() > 1_000_000L) {
                    val pkgRoot = File(targetRootfs, "usr/local/lib/codex")
                    val pkgBin = File(pkgRoot, "bin").apply { mkdirs() }
                    val pkgPath = File(pkgRoot, "codex-path").apply { mkdirs() }
                    val codexStub = File(pkgBin, "codex").apply { if (!exists()) runCatching { createNewFile() } }
                    add("-b"); add("${libCodex.absolutePath}:/usr/local/lib/codex/bin/codex")
                    val libCmh = File(nDir, "libcodex_code_mode_host.so")
                    if (libCmh.isFile && libCmh.length() > 1_000_000L) {
                        File(pkgBin, "codex-code-mode-host").apply { if (!exists()) runCatching { createNewFile() } }
                        add("-b"); add("${libCmh.absolutePath}:/usr/local/lib/codex/bin/codex-code-mode-host")
                    }
                    val libRg = File(nDir, "libcodex_rg.so")
                    if (libRg.isFile && libRg.length() > 100_000L) {
                        File(pkgPath, "rg").apply { if (!exists()) runCatching { createNewFile() } }
                        add("-b"); add("${libRg.absolutePath}:/usr/local/lib/codex/codex-path/rg")
                    }
                    val pkgManifest = File(pkgRoot, "codex-package.json")
                    if (!pkgManifest.isFile) {
                        runCatching { pkgManifest.writeText(CODEX_PACKAGE_MANIFEST_JSON, Charsets.UTF_8) }
                    }
                    codexStub.setExecutable(true, false)
                }
            }
            // Security (F-06a): NEVER bind host /storage/emulated/0/Download into PRoot.
            // Public deliverables are exported explicitly by the main-process broker with secret scanning.
            extraBinds.forEach { b ->
                add("-b"); add(b)
            }
            add("-w")
            add(guestWorkDir)
            addAll(guestCmd)
        }

        val env = LinkedHashMap<String, String>()
        env["LD_LIBRARY_PATH"] = listOfNotNull(prootLibDir.absolutePath, nDir.takeIf { it.isNotBlank() }).joinToString(":")
        env["PROOT_LOADER"] = loader.absolutePath
        env["PROOT_TMP_DIR"] = prootTmpDir.absolutePath
        env["PROOT_NO_SECCOMP"] = "1"
        env["HOME"] = "/root"
        env["USER"] = "root"
        env["SHELL"] = "/bin/bash"
        env["LANG"] = "C.UTF-8"
        env["TERM"] = "xterm-256color"
        env["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        env["TMPDIR"] = "/tmp"
        env["SSL_CERT_FILE"] = "/etc/ssl/certs/ca-certificates.crt"
        env["NODE_OPTIONS"] = "--max-old-space-size=1024"
        env.putAll(PhoneHttp.resolveProxyEnvMap())
        return args to env
    }

    fun execInLinux(
        bashScript: String,
        guestWorkDir: String = "/workspace",
        hostWorkspaceDir: File? = null,
        extraEnv: Map<String, String> = emptyMap(),
        stdinText: String = "",
        timeoutSec: Int = 180,
        cancelKey: String = "",
        targetRootfs: File = rootfsDir,
        skipReadyCheck: Boolean = false,
        onLine: ((String) -> Unit)? = null
    ): Pair<Int, String> {
        if (!skipReadyCheck && !isRootfsReady()) {
            return -1 to "Debian Linux runtime is not installed yet."
        }
        if (cancelKey.isNotBlank() && isCancelKeyTriggered(cancelKey)) {
            return -3 to "[Cancelled]"
        }
        val built = buildProotCommand(
            guestCmd = listOf("/bin/bash", "-c", bashScript),
            guestWorkDir = guestWorkDir,
            hostWorkspaceDir = hostWorkspaceDir,
            targetRootfs = targetRootfs
        ) ?: return -1 to "PRoot runtime unavailable on this device."
        return runCatching {
            val pb = ProcessBuilder(built.first)
            pb.redirectErrorStream(true)
            val pe = pb.environment()
            pe.clear()
            built.second.forEach { (k, v) -> pe[k] = v }
            extraEnv.forEach { (k, v) -> pe[k] = v }
            val proc = pb.start()
            if (cancelKey.isNotBlank()) {
                activeTurnProcesses[cancelKey] = proc
                if (isCancelKeyTriggered(cancelKey)) {
                    LinuxContainerArchives.killProcessTree(proc)
                    activeTurnProcesses.remove(cancelKey, proc)
                    return -3 to "[Cancelled]"
                }
            }
            try {
                val sb = StringBuilder()
                val readerThread = Thread {
                    runCatching {
                        proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                            seq.forEach { ln ->
                                synchronized(sb) { sb.append(ln).append('\n') }
                                onLine?.invoke(ln)
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }

                if (stdinText.isNotEmpty()) {
                    Thread({
                        runCatching {
                            proc.outputStream.use { os ->
                                os.write(stdinText.toByteArray(Charsets.UTF_8))
                                os.flush()
                            }
                        }
                    }, "dra-proot-stdin").apply { isDaemon = true; start() }
                } else {
                    runCatching { proc.outputStream.close() }
                }

                val deadlineMs = System.currentTimeMillis() + timeoutSec.toLong().coerceIn(5L, 600L) * 1000L
                var timedOut = false
                var cancelled = false
                while (true) {
                    if (proc.waitFor(150L, TimeUnit.MILLISECONDS)) break
                    if (cancelKey.isNotBlank() && isCancelKeyTriggered(cancelKey)) {
                        cancelled = true
                        LinuxContainerArchives.killProcessTree(proc)
                        break
                    }
                    if (System.currentTimeMillis() >= deadlineMs) {
                        timedOut = true
                        LinuxContainerArchives.killProcessTree(proc)
                        break
                    }
                }
                if (!cancelled && cancelKey.isNotBlank() && isCancelKeyTriggered(cancelKey)) {
                    cancelled = true
                }
                if (cancelled || timedOut) {
                    runCatching { proc.inputStream.close() }
                }
                readerThread.join(1200)
                when {
                    cancelled -> -3 to "${synchronized(sb) { sb.toString() }}\n[Cancelled]"
                    timedOut -> -2 to "${synchronized(sb) { sb.toString() }}\n[Timeout after ${timeoutSec}s]"
                    else -> proc.exitValue() to synchronized(sb) { sb.toString() }
                }
            } finally {
                if (cancelKey.isNotBlank()) activeTurnProcesses.remove(cancelKey, proc)
            }
        }.getOrElse { e ->
            -1 to (e.message ?: e::class.java.simpleName)
        }
    }

    private fun isCancelKeyTriggered(cancelKey: String): Boolean {
        if (cancelledKeys.contains(cancelKey)) return true
        val prefix = cancelKey.substringBefore("::")
        return prefix.isNotBlank() && cancelledKeys.contains(prefix)
    }

    @Volatile var mirrorMode: String = MIRROR_AUTO

    fun preferChinaMirrors(): Boolean = when (mirrorMode) {
        MIRROR_CN -> true
        MIRROR_GLOBAL -> false
        else -> !PhoneHttp.hasOverseasRouting()
    }

    fun applyMirrorsInsideRootfs(useCn: Boolean = preferChinaMirrors(), root: File = rootfsDir) {
        if (!root.isDirectory) return
        val aptFile = File(root, "etc/apt/sources.list").apply { parentFile?.mkdirs() }
        val sources = if (useCn) {
            """
            deb https://mirrors.tuna.tsinghua.edu.cn/debian/ bookworm main contrib non-free non-free-firmware
            deb https://mirrors.tuna.tsinghua.edu.cn/debian/ bookworm-updates main contrib non-free non-free-firmware
            deb https://mirrors.tuna.tsinghua.edu.cn/debian-security bookworm-security main contrib non-free non-free-firmware
            """.trimIndent() + "\n"
        } else {
            """
            deb https://deb.debian.org/debian/ bookworm main contrib non-free non-free-firmware
            deb https://deb.debian.org/debian/ bookworm-updates main contrib non-free non-free-firmware
            deb https://deb.debian.org/debian-security bookworm-security main contrib non-free non-free-firmware
            """.trimIndent() + "\n"
        }
        runCatching { aptFile.writeText(sources, Charsets.UTF_8) }

        val npmrc = File(root, "root/.npmrc").apply { parentFile?.mkdirs() }
        val npmReg = if (useCn) "https://registry.npmmirror.com" else "https://registry.npmjs.org"
        runCatching { npmrc.writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }
        runCatching { File(root, "etc/npmrc").writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }

        val pipConf = File(root, "root/.config/pip/pip.conf").apply { parentFile?.mkdirs() }
        val pipUrl = if (useCn) "https://mirrors.aliyun.com/pypi/simple/" else "https://pypi.org/simple/"
        runCatching { pipConf.writeText("[global]\nindex-url = $pipUrl\n", Charsets.UTF_8) }

        listOf(
            OfficialBackendId.CODEX,
            OfficialBackendId.DSH,
            OfficialBackendId.ANTIGRAVITY
        ).forEach { bid ->
            val bh = hostBackendHome(bid, root)
            if (bh.isDirectory) {
                runCatching { File(bh, ".npmrc").writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }
                runCatching { File(bh, ".config/pip/pip.conf").apply { parentFile?.mkdirs() }.writeText("[global]\nindex-url = $pipUrl\n", Charsets.UTF_8) }
            }
        }
    }

    fun startInteractiveSession(
        initialCommand: String = "",
        title: String = "Debian Linux",
        backendId: OfficialBackendId? = null,
        guestWorkDir: String = "/workspace",
        hostWorkspaceDir: File? = null,
        extraEnv: Map<String, String> = emptyMap(),
        onChunk: (String) -> Unit,
        onExit: (Int) -> Unit
    ): Result<LinuxInteractiveSession> {
        if (!isRootfsReady()) {
            return Result.failure(IllegalStateException("请先安装内置 Debian Linux 环境"))
        }
        val innerScript = if (initialCommand.isNotBlank()) {
            "$initialCommand; exec /bin/bash"
        } else {
            "echo 'Debian 12 (ARM64) ready · Type codex / dsh / agy or any Linux command:'; exec /bin/bash"
        }
        val hasScriptPty = File(rootfsDir, "usr/bin/script").isFile
        val guestCmd = if (hasScriptPty) {
            listOf("/usr/bin/script", "-qefc", innerScript, "/dev/null")
        } else {
            listOf("/bin/bash", "-lc", innerScript)
        }
        val built = buildProotCommand(guestCmd, guestWorkDir, hostWorkspaceDir = hostWorkspaceDir)
            ?: return Result.failure(IllegalStateException("PRoot runtime unavailable"))
        return runCatching {
            val pb = ProcessBuilder(built.first)
            pb.redirectErrorStream(true)
            val pe = pb.environment()
            pe.clear()
            built.second.forEach { (k, v) -> pe[k] = v }
            extraEnv.forEach { (k, v) -> pe[k] = v }
            val proc = pb.start()
            val session = LinuxInteractiveSession(proc, title, backendId)
            Thread({
                val buf = CharArray(2048)
                val reader = java.io.InputStreamReader(proc.inputStream, Charsets.UTF_8)
                runCatching {
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        onChunk(String(buf, 0, n))
                    }
                }
                val code = runCatching { proc.waitFor() }.getOrDefault(-1)
                onExit(code)
            }, "dra-linux-tty").apply { isDaemon = true; start() }
            session
        }
    }

    /**
     * Fail-closed atomic installation (F-01 / F-02 / F-03 / F-15 / U-18):
     * 1. Pre-check ABI, PRoot libraries, and disk space (`usableSpace`).
     * 2. Unpack into sibling staging directory `debian_arm64.stage.<ts>`.
     * 3. Configure guest rootfs, mirrors, Node.js (checked!), DSH (checked for Full!), and full backend wrappers.
     * 4. Run real self-test (`cat /etc/debian_version && uname -m && /usr/local/bin/node --version`) against staging.
     * 5. Atomically rotate `current -> backup`, `stage -> current`, and write schema-2 ready marker ONLY on pass.
     * On ANY failure: delete staging, preserve existing working `current`, and persist `lastError`.
     */
    fun installDebianLinux(
        onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }
    ): Result<LinuxContainerStatus> = synchronized(installMutex) {
        if (!isArm64Device()) {
            val msg = "INSUFFICIENT_ABI: 内置 PRoot Linux 仅支持 arm64-v8a 真机设备（当前设备仅可使用 API Key 直连模式）。"
            persistLastError(msg)
            return Result.failure(IllegalStateException(msg))
        }
        if (prootBin() == null || prootLoader() == null || prootTalloc() == null) {
            val msg = "PROOT_MISSING: 当前安装包缺少 PRoot 原生运行库。"
            persistLastError(msg)
            return Result.failure(IllegalStateException(msg))
        }
        baseDir.mkdirs()
        val requiredBytes = minFreeBytesForTest ?: MIN_INSTALL_FREE_BYTES
        val usable = baseDir.usableSpace
        if (usable < requiredBytes) {
            val needMb = requiredBytes / (1024 * 1024)
            val haveMb = usable / (1024 * 1024)
            val msg = "INSUFFICIENT_STORAGE: 剩余存储空间不足（需至少 ${needMb} MB，当前可用 ${haveMb} MB）。"
            persistLastError(msg)
            return Result.failure(IllegalStateException(msg))
        }

        val isFullEdition = runCatching { com.dra.app.BuildConfig.IS_FULL_EDITION }.getOrDefault(false)
        val hasBundledRootfs = hasBundledAsset(ASSET_FULL_DEBIAN)
        if (isFullEdition && (!hasBundledRootfs || !hasBundledAsset(ASSET_FULL_NODE) || !hasBundledAsset(ASSET_FULL_DSH))) {
            val msg = "FULL_ASSETS_MISSING: Full 离线版缺少内置资产（rootfs/Node/DSH），已拒绝静默联网降级。"
            persistLastError(msg)
            return Result.failure(IllegalStateException(msg))
        }

        val cacheDir = ctx?.cacheDir ?: baseDir
        cacheDir.mkdirs()
        val tmpTarXz = File(cacheDir, "dra_debian_arm64.tar.xz")
        val stageDir = File(baseDir, "debian_arm64.stage.${System.currentTimeMillis()}")
        var rootfsSha = "bundled"
        return try {
            stageDir.mkdirs()
            onProgress(0.03f, "准备 Debian 12 (ARM64) 用户态运行环境…")
            if (hasBundledRootfs) {
                onProgress(0.12f, "检测到 Full 离线内置 Debian 根文件系统，正在解压至暂存区…")
                ctx!!.assets.open(ASSET_FULL_DEBIAN).use { raw ->
                    LinuxContainerArchives.unpackTarStream(XZInputStream(BufferedInputStream(raw, 65536)), stageDir) { filesDone ->
                        val f = (0.12f + (filesDone / 18000f).coerceAtMost(0.54f))
                        if (filesDone % 400 == 0) onProgress(f, "离线解压 Debian 系统中 ($filesDone 文件)…")
                    }
                }
            } else {
                onProgress(0.06f, "正在解析 Debian 12 ARM64 镜像与官方 SHA256SUMS…")
                val resolved = resolveDebianRootfsWithSha256()
                    ?: throw IllegalStateException("未能连接到 Debian ARM64 镜像源或获取官方 SHA256SUMS，请检查网络或代理。")
                rootfsSha = resolved.second
                LinuxContainerArchives.downloadStreamingVerified(
                    urlStr = resolved.first,
                    dest = tmpTarXz,
                    expectedSha256Hex = resolved.second,
                    maxBytes = 220_000_000L
                ) { got, total ->
                    val pct = if (total > 0) (got.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.3f
                    val mb = "%.1f".format(got / 1048576.0)
                    val totMb = if (total > 0) "/%.1f MB".format(total / 1048576.0) else " MB"
                    onProgress(0.08f + pct * 0.44f, "下载并校验 Debian 12 ARM64 ($mb$totMb)…")
                }
                onProgress(0.54f, "SHA-256 校验通过，正在解压至暂存区…")
                FileInputStream(tmpTarXz).use { fis ->
                    LinuxContainerArchives.unpackTarStream(XZInputStream(BufferedInputStream(fis, 65536)), stageDir) { filesDone ->
                        val f = (0.54f + (filesDone / 18000f).coerceAtMost(0.24f))
                        if (filesDone % 400 == 0) onProgress(f, "解压 Debian 文件 ($filesDone)…")
                    }
                }
            }

            onProgress(0.78f, "配置 musl 兼容层、DNS 与镜像源…")
            configureGuestRootfs(stageDir)
            applyMirrorsInsideRootfs(root = stageDir)

            onProgress(0.84f, "安装并校验 Linux Node.js $NODE_VER…")
            val nodeOk = installNodeIntoLinux(root = stageDir) { p, m -> onProgress(0.84f + p * 0.06f, m) }
            if (!nodeOk) {
                throw IllegalStateException("NODE_INSTALL_FAILED: Node.js $NODE_VER 安装或校验失败。")
            }

            val dshBundled = hasBundledAsset(ASSET_FULL_DSH)
            if (dshBundled) {
                val dshOk = unpackBundledDshCliIntoLinux(root = stageDir) { p, m -> onProgress(0.90f + p * 0.04f, m) }
                if (!dshOk) {
                    throw IllegalStateException("DSH_UNPACK_FAILED: 内置官方 @deepseek-ai/dsh 解压失败。")
                }
            }
            linkPackagedFullBackendsIntoLinux(root = stageDir)
            listOf(
                OfficialBackendId.CODEX,
                OfficialBackendId.DSH,
                OfficialBackendId.ANTIGRAVITY
            ).forEach { ensureIsolatedBackendDirs(it, root = stageDir) }

            onProgress(0.95f, "正在执行 Debian + Node 实机自检…")
            val selfTestCmd = if (dshBundled) {
                "cat /etc/debian_version && uname -m && /usr/local/bin/node --version && /usr/local/bin/dsh --version"
            } else {
                "cat /etc/debian_version && uname -m && /usr/local/bin/node --version"
            }
            val (rc, out) = selfTestOverrideForTest?.invoke(stageDir)
                ?: execInLinux(selfTestCmd, timeoutSec = 30, targetRootfs = stageDir, skipReadyCheck = true)
            val expectedNodeMajor = NODE_VER.substringBefore('.') + "."
            if (rc != 0 || (!out.contains(expectedNodeMajor, ignoreCase = true) && selfTestOverrideForTest == null)) {
                throw IllegalStateException("SELF_TEST_FAILED (rc=$rc): ${out.take(260)}")
            }

            // Preserve existing user backend homes (OAuth logins) across upgrades without dereferencing guest symlinks
            if (rootfsDir.isDirectory) {
                val oldBackends = File(rootfsDir, "var/drawork/backends")
                if (oldBackends.isDirectory) {
                    runCatching {
                        LinuxContainerArchives.copyTreePreservingSymlinks(oldBackends, File(stageDir, "var/drawork/backends"))
                    }
                }
            }

            // Atomic swap: shut down warm workers & background slots before rotating rootfs
            runCatching { onBeforeRootfsChange?.invoke() }
            stopAllBackgroundSlots()
            if (backupRootfsDir.exists()) backupRootfsDir.deleteRecursively()
            if (rootfsDir.exists() && !rootfsDir.renameTo(backupRootfsDir)) {
                rootfsDir.deleteRecursively()
            }
            if (!stageDir.renameTo(rootfsDir)) {
                // Roll back backup if swap failed
                if (backupRootfsDir.exists() && !rootfsDir.exists()) backupRootfsDir.renameTo(rootfsDir)
                throw IllegalStateException("ATOMIC_SWAP_FAILED: 无法将暂存区切换为正式 rootfs。")
            }

            val markerJson = JsonCodec.write(
                linkedMapOf(
                    "schema" to 2,
                    "abi" to "arm64-v8a",
                    "rootfsSha256" to rootfsSha,
                    "nodeVersion" to NODE_VER,
                    "nodeSha256" to NODE_SHA256,
                    "installedAt" to System.currentTimeMillis(),
                    "components" to linkedMapOf(
                        "dsh" to dshBundled,
                        "codex" to File(rootfsDir, "usr/local/bin/codex").exists(),
                        "agy" to File(rootfsDir, "usr/local/bin/agy").exists()
                    )
                )
            )
            HarnessCore.writeTextAtomic(readyMarker, markerJson)
            runCatching { legacyReadyMarker.delete() }
            runCatching { if (backupRootfsDir.exists()) backupRootfsDir.deleteRecursively() }
            cachedDiskUsageAtMs = 0L
            persistLastError("")
            onProgress(1.0f, "Debian ${out.lines().firstOrNull()?.trim().orEmpty()} + Node $NODE_VER 就绪！")
            Result.success(quickStatus())
        } catch (t: Throwable) {
            runCatching { stageDir.deleteRecursively() }
            val msg = t.message ?: t::class.java.simpleName
            persistLastError(msg)
            Result.failure(t)
        } finally {
            runCatching { tmpTarXz.delete() }
        }
    }

    fun uninstallDebianLinux() = synchronized(installMutex) {
        runCatching { onBeforeRootfsChange?.invoke() }
        stopAllBackgroundSlots()
        runCatching { readyMarker.delete() }
        runCatching { legacyReadyMarker.delete() }
        runCatching { rootfsDir.deleteRecursively() }
        runCatching { backupRootfsDir.deleteRecursively() }
        cachedDiskUsageMb = 0
        cachedDiskUsageAtMs = 0L
        persistLastError("")
    }

    private fun configureGuestRootfs(root: File = rootfsDir) {
        val libPath = File(root, "lib")
        val usrLib = File(root, "usr/lib").apply { mkdirs() }
        if (!LinuxContainerArchives.isSymlink(libPath)) {
            if (libPath.isDirectory) {
                libPath.listFiles()?.forEach { f -> runCatching { f.copyRecursively(File(usrLib, f.name), overwrite = true) } }
                libPath.deleteRecursively()
            }
            LinuxContainerArchives.createSymlinkForce("usr/lib", libPath)
        }
        val muslDst = File(usrLib, "ld-musl-aarch64.so.1")
        val atomicDst = File(root, "usr/lib/aarch64-linux-gnu/libatomic.so.1").apply { parentFile?.mkdirs() }
        ctx?.assets?.let { am ->
            runCatching {
                am.open(ASSET_MUSL_LOADER).use { inp ->
                    FileOutputStream(muslDst).use { out -> inp.copyTo(out) }
                }
                muslDst.setExecutable(true, false)
                muslDst.setReadable(true, false)
            }
            runCatching {
                am.open(ASSET_LIBATOMIC).use { inp ->
                    FileOutputStream(atomicDst).use { out -> inp.copyTo(out) }
                }
                atomicDst.setExecutable(true, false)
                atomicDst.setReadable(true, false)
            }
        }
        File(root, "root").mkdirs()
        File(root, "tmp").apply { mkdirs(); setWritable(true, false); setReadable(true, false); setExecutable(true, false) }
        File(root, "workspace").mkdirs()
        File(root, "dra_libs").mkdirs()
        val resolv = File(root, "etc/resolv.conf")
        runCatching { resolv.delete() }
        resolv.parentFile?.mkdirs()
        resolv.writeText("nameserver 223.5.5.5\nnameserver 8.8.8.8\nnameserver 1.1.1.1\n", Charsets.UTF_8)
        val hosts = File(root, "etc/hosts")
        if (!hosts.isFile) {
            hosts.writeText("127.0.0.1 localhost\n::1 localhost\n", Charsets.UTF_8)
        }
        File(root, "root/.bashrc").writeText(
            """
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            export TERM=xterm-256color
            export LANG=C.UTF-8
            export TMPDIR=/tmp
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
    }

    fun installNodeIntoLinux(
        root: File = rootfsDir,
        onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }
    ): Boolean {
        val nodeBin = File(root, "usr/local/bin/node")
        if (nodeBin.isFile && nodeBin.length() > 10_000_000L) return true
        val cacheDir = ctx?.cacheDir ?: baseDir
        val tmpNode = File(cacheDir, "node_arm64.tar.gz")
        val usrLocal = File(root, "usr/local").apply { mkdirs() }
        return try {
            if (hasBundledAsset(ASSET_FULL_NODE)) {
                onProgress(0.25f, "离线解压内置 Node.js $NODE_VER (Linux ARM64)…")
                ctx!!.assets.open(ASSET_FULL_NODE).use { raw ->
                    LinuxContainerArchives.unpackTarStream(GZIPInputStream(BufferedInputStream(raw, 65536)), usrLocal, stripComponents = 1)
                }
            } else {
                val useCn = preferChinaMirrors()
                val firstUrl = if (useCn) NODE_MIRROR_URL else NODE_OFFICIAL_URL
                val secondUrl = if (useCn) NODE_OFFICIAL_URL else NODE_MIRROR_URL
                onProgress(0.15f, if (useCn) "正在从国内镜像拉取并校验 Node.js $NODE_VER…" else "Downloading & verifying Node.js $NODE_VER…")
                val okFirst = runCatching {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = firstUrl,
                        dest = tmpNode,
                        expectedSha256Hex = NODE_SHA256,
                        maxBytes = 120_000_000L
                    ) { g, t ->
                        val p = if (t > 0) (g.toFloat() / t).coerceIn(0f, 1f) else 0.5f
                        onProgress(0.15f + p * 0.55f, "下载 Node.js $NODE_VER (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    true
                }.getOrDefault(false)
                if (!okFirst) {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = secondUrl,
                        dest = tmpNode,
                        expectedSha256Hex = NODE_SHA256,
                        maxBytes = 120_000_000L
                    ) { g, t ->
                        val p = if (t > 0) (g.toFloat() / t).coerceIn(0f, 1f) else 0.5f
                        onProgress(0.15f + p * 0.55f, "切换备用源下载 Node.js $NODE_VER (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                }
                onProgress(0.75f, "SHA-256 校验通过，解压 Node.js 到 /usr/local…")
                FileInputStream(tmpNode).use { fis ->
                    LinuxContainerArchives.unpackTarStream(GZIPInputStream(BufferedInputStream(fis, 65536)), usrLocal, stripComponents = 1)
                }
            }
            nodeBin.setExecutable(true, false)
            File(root, "usr/local/bin/npm").setExecutable(true, false)
            File(root, "usr/local/bin/npx").setExecutable(true, false)
            onProgress(1.0f, "Node.js $NODE_VER 就绪")
            nodeBin.isFile && nodeBin.length() > 10_000_000L
        } catch (t: Throwable) {
            appendBackendLog(OfficialBackendId.DSH, "Node install failed: ${t.message}")
            false
        } finally {
            runCatching { tmpNode.delete() }
        }
    }

    fun unpackBundledDshCliIntoLinux(
        root: File = rootfsDir,
        onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }
    ): Boolean {
        val dshBin = File(root, "usr/local/bin/dsh")
        val dshEntry = File(root, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js")
        if (dshBin.isFile && dshEntry.isFile) {
            ensureDshWebEs2024Compat(root)
            return true
        }
        if (!hasBundledAsset(ASSET_FULL_DSH)) return false
        return runCatching {
            onProgress(0.25f, "离线解压内置官方 @deepseek-ai/dsh CLI…")
            val dest = File(root, "usr/local/lib/drawork_dsh").apply { mkdirs() }
            ctx!!.assets.open(ASSET_FULL_DSH).use { raw ->
                LinuxContainerArchives.unpackTarStream(GZIPInputStream(BufferedInputStream(raw, 65536)), dest)
            }
            if (dshEntry.isFile) {
                dshBin.parentFile?.mkdirs()
                dshBin.writeText("#!/bin/sh\nexec /usr/local/bin/node /usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js \"\$@\"\n", Charsets.UTF_8)
                dshBin.setExecutable(true, false)
                ensureDshWebEs2024Compat(root)
                onProgress(1.0f, "官方 DSH 离线就绪")
                true
            } else false
        }.onFailure {
            appendBackendLog(OfficialBackendId.DSH, "Offline DSH unpack error: ${it.message}")
        }.getOrDefault(false)
    }

    private fun writeFileAtomicIfChanged(target: File, content: String, executable: Boolean = false) {
        val unchanged = target.isFile &&
            (!executable || target.canExecute()) &&
            runCatching { target.readText(Charsets.UTF_8) == content }.getOrDefault(false)
        if (unchanged) return
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.tmp.${Thread.currentThread().id}.${System.nanoTime()}")
        runCatching {
            tmp.writeText(content, Charsets.UTF_8)
            if (executable) tmp.setExecutable(true, false)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                if (executable) target.setExecutable(true, false)
                tmp.delete()
            }
        }.onFailure {
            runCatching { tmp.delete() }
        }
    }

    fun linkPackagedFullBackendsIntoLinux(root: File = rootfsDir) = synchronized(prootSetupLock) {
        val nDir = nativeLibDir() ?: return
        val binDir = File(root, "usr/local/bin").apply { mkdirs() }
        // Remove legacy v0.3.3 Claude wrapper if migrating an existing rootfs to v0.3.4+.
        runCatching { File(binDir, "claude").takeIf { it.exists() }?.delete() }

        // 1. OpenAI Codex package layout (`/usr/local/lib/codex/`) — required for GPT-6 Code Mode (`codex-code-mode-host`)
        val codexSo = File(nDir, "libcodex_cli.so")
        val codexCmhSo = File(nDir, "libcodex_code_mode_host.so")
        val codexRgSo = File(nDir, "libcodex_rg.so")
        val codexPkgRoot = File(root, "usr/local/lib/codex")
        val codexPkgBin = File(codexPkgRoot, "bin")
        val codexPkgPath = File(codexPkgRoot, "codex-path")
        val codexWrapper = File(binDir, "codex")
        val cmhWrapper = File(binDir, "codex-code-mode-host")
        val rgWrapper = File(binDir, "rg")
        if (codexSo.isFile && codexSo.length() > 1_000_000L) {
            codexPkgBin.mkdirs()
            codexPkgPath.mkdirs()
            File(codexPkgBin, "codex").apply { if (!exists()) runCatching { createNewFile() } }
            writeFileAtomicIfChanged(File(codexPkgRoot, "codex-package.json"), CODEX_PACKAGE_MANIFEST_JSON, executable = false)
            writeFileAtomicIfChanged(codexWrapper, "#!/bin/sh\nexec /usr/local/lib/codex/bin/codex \"\$@\"\n", executable = true)
            if (codexCmhSo.isFile && codexCmhSo.length() > 1_000_000L) {
                File(codexPkgBin, "codex-code-mode-host").apply { if (!exists()) runCatching { createNewFile() } }
                writeFileAtomicIfChanged(cmhWrapper, "#!/bin/sh\nexec /usr/local/lib/codex/bin/codex-code-mode-host \"\$@\"\n", executable = true)
            }
            if (codexRgSo.isFile && codexRgSo.length() > 100_000L) {
                File(codexPkgPath, "rg").apply { if (!exists()) runCatching { createNewFile() } }
                writeFileAtomicIfChanged(rgWrapper, "#!/bin/sh\nexec /usr/local/lib/codex/codex-path/rg \"\$@\"\n", executable = true)
            }
        } else if (codexWrapper.isFile && codexWrapper.length() < 512L) {
            val txt = runCatching { codexWrapper.readText(Charsets.UTF_8) }.getOrDefault("")
            val pointsToDraLibs = txt.contains("/dra_libs/libcodex_cli.so")
            val pointsToEmptyStub = txt.contains("/usr/local/lib/codex/bin/codex") &&
                File(codexPkgBin, "codex").let { !it.isFile || it.length() < 1_000_000L }
            if (pointsToDraLibs || pointsToEmptyStub) {
                runCatching { codexWrapper.delete() }
                runCatching { cmhWrapper.takeIf { it.length() < 512L }?.delete() }
                runCatching { rgWrapper.takeIf { it.length() < 512L }?.delete() }
            }
        }

        // 2. Google Antigravity (`agy`)
        val agySo = File(nDir, "libagy_cli.so")
        val agyWrapper = File(binDir, "agy")
        if (agySo.isFile && agySo.length() > 1_000_000L) {
            writeFileAtomicIfChanged(agyWrapper, "#!/bin/sh\nexec /dra_libs/libagy_cli.so \"\$@\"\n", executable = true)
        } else if (agyWrapper.isFile && agyWrapper.length() < 512L) {
            val txt = runCatching { agyWrapper.readText(Charsets.UTF_8) }.getOrDefault("")
            if (txt.contains("/dra_libs/libagy_cli.so")) {
                runCatching { agyWrapper.delete() }
            }
        }
    }

    fun installBackendInLinux(
        id: OfficialBackendId,
        onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }
    ): Result<String> = synchronized(installMutex) {
        if (!isArm64Device()) {
            return Result.failure(IllegalStateException("当前架构不支持 Linux PRoot 官方后端（仅支持 arm64-v8a 真机）。"))
        }
        if (!isRootfsReady()) {
            val initRes = installDebianLinux { f, m -> onProgress(f * 0.55f, m) }
            if (initRes.isFailure) return Result.failure(initRes.exceptionOrNull()!!)
        }
        linkPackagedFullBackendsIntoLinux()
        val binName = when (id) {
            OfficialBackendId.CODEX -> "codex"
            OfficialBackendId.DSH -> "dsh"
            OfficialBackendId.ANTIGRAVITY -> "agy"
            OfficialBackendId.DRAWORK -> return Result.success("drawork")
        }
        val existingBin = File(rootfsDir, "usr/local/bin/$binName")
        val codexLayoutComplete = id != OfficialBackendId.CODEX || isCodexCodeModeHostReady()
        if (existingBin.exists() && codexLayoutComplete) {
            val (rc, out) = execInLinux("$binName --version 2>&1", timeoutSec = 20)
            if (rc == 0 && out.isNotBlank()) return Result.success(out.trim().lines().lastOrNull().orEmpty())
        }

        val cacheDir = ctx?.cacheDir ?: baseDir
        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        return when (id) {
            OfficialBackendId.CODEX -> {
                onProgress(0.60f, "下载并校验官方 Codex CLI + 代码执行宿主 (${PinnedBackendLock.CODEX_VERSION})…")
                val urls = if (preferChinaMirrors()) {
                    listOf(PinnedBackendLock.CODEX_CN_TARBALL, PinnedBackendLock.CODEX_TARBALL)
                } else {
                    listOf(PinnedBackendLock.CODEX_TARBALL, PinnedBackendLock.CODEX_CN_TARBALL)
                }
                val tmp = File(cacheDir, "codex_linux.tgz")
                try {
                    downloadFromMirrorsVerified(urls, tmp, expectedSriSha512 = PinnedBackendLock.CODEX_INTEGRITY, maxBytes = 180_000_000L) { g, t ->
                        val p = if (t > 0) g.toFloat() / t else 0.5f
                        onProgress(0.62f + p * 0.28f, "下载 Codex 与代码执行宿主 (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    onProgress(0.92f, "SRI 校验通过，解压 Codex + code-mode-host + rg 到 /usr/local/lib/codex…")
                    val pkgRoot = File(rootfsDir, "usr/local/lib/codex")
                    val dstCodex = File(pkgRoot, "bin/codex")
                    val dstCmh = File(pkgRoot, "bin/codex-code-mode-host")
                    val dstRg = File(pkgRoot, "codex-path/rg")
                    val dstManifest = File(pkgRoot, "codex-package.json")
                    val got = OfficialBackendInstallers.extractTarGzMembers(
                        tmp,
                        mapOf(
                            "vendor/aarch64-unknown-linux-musl/bin/codex" to dstCodex,
                            "vendor/aarch64-unknown-linux-musl/bin/codex-code-mode-host" to dstCmh,
                            "vendor/aarch64-unknown-linux-musl/codex-path/rg" to dstRg,
                            "vendor/aarch64-unknown-linux-musl/codex-package.json" to dstManifest
                        )
                    )
                    if (got.isEmpty() || !dstCodex.isFile) return Result.failure(IllegalStateException("Codex 压缩包内缺少二进制"))
                    dstCodex.setExecutable(true, false)
                    if (dstCmh.isFile) dstCmh.setExecutable(true, false)
                    if (dstRg.isFile) dstRg.setExecutable(true, false)
                    if (!dstManifest.isFile) {
                        runCatching { dstManifest.writeText(CODEX_PACKAGE_MANIFEST_JSON, Charsets.UTF_8) }
                    }
                    val codexWrap = File(binDir, "codex")
                    codexWrap.writeText("#!/bin/sh\nexec /usr/local/lib/codex/bin/codex \"\$@\"\n", Charsets.UTF_8)
                    codexWrap.setExecutable(true, false)
                    if (dstCmh.isFile) {
                        val cmhWrap = File(binDir, "codex-code-mode-host")
                        cmhWrap.writeText("#!/bin/sh\nexec /usr/local/lib/codex/bin/codex-code-mode-host \"\$@\"\n", Charsets.UTF_8)
                        cmhWrap.setExecutable(true, false)
                    }
                    if (dstRg.isFile) {
                        val rgWrap = File(binDir, "rg")
                        rgWrap.writeText("#!/bin/sh\nexec /usr/local/lib/codex/codex-path/rg \"\$@\"\n", Charsets.UTF_8)
                        rgWrap.setExecutable(true, false)
                    }
                    val (rc, v) = execInLinux("codex --version 2>&1", timeoutSec = 20)
                    if (rc != 0) {
                        runCatching { codexWrap.delete() }
                        return Result.failure(IllegalStateException("Codex 自检失败 (rc=$rc): ${v.trim().take(200)}"))
                    }
                    cachedDiskUsageAtMs = 0L
                    Result.success(v.trim().ifBlank { "codex ${PinnedBackendLock.CODEX_VERSION}" })
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    runCatching { tmp.delete() }
                }
            }

            OfficialBackendId.ANTIGRAVITY -> {
                onProgress(0.60f, "下载并校验 Google Antigravity CLI (v${PinnedBackendLock.AGY_VERSION})…")
                val tmp = File(cacheDir, "agy_linux.tar.gz")
                try {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = PinnedBackendLock.AGY_TARBALL,
                        dest = tmp,
                        expectedSha512Hex = PinnedBackendLock.AGY_SHA512,
                        maxBytes = 200_000_000L
                    ) { g, t ->
                        val p = if (t > 0) g.toFloat() / t else 0.5f
                        onProgress(0.64f + p * 0.26f, "下载 Antigravity agy (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    onProgress(0.92f, "SHA-512 校验通过，解压 Antigravity 到 /usr/local/bin/agy…")
                    val dst = File(binDir, "agy")
                    val got = OfficialBackendInstallers.extractTarGzMembers(tmp, mapOf("antigravity" to dst))
                    if (got.isEmpty() || !dst.isFile) return Result.failure(IllegalStateException("antigravity 二进制缺失"))
                    dst.setExecutable(true, false)
                    val (rc, v) = execInLinux("agy --version 2>&1", timeoutSec = 15)
                    if (rc != 0) {
                        runCatching { dst.delete() }
                        return Result.failure(IllegalStateException("Antigravity agy 自检失败 (rc=$rc): ${v.trim().take(200)}"))
                    }
                    cachedDiskUsageAtMs = 0L
                    Result.success(v.trim().ifBlank { PinnedBackendLock.AGY_VERSION })
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    runCatching { tmp.delete() }
                }
            }

            OfficialBackendId.DSH -> {
                if (unpackBundledDshCliIntoLinux { p, m -> onProgress(0.60f + p * 0.35f, m) }) {
                    val (rc, ver) = execInLinux("dsh --version 2>&1", timeoutSec = 20)
                    if (rc != 0) return Result.failure(IllegalStateException("DSH 离线自检失败 (rc=$rc): ${ver.take(200)}"))
                    cachedDiskUsageAtMs = 0L
                    onProgress(1.0f, "官方 DeepSeek DSH CLI 已离线就绪")
                    return Result.success(ver.trim().ifBlank { "@deepseek-ai/dsh@${PinnedBackendLock.DSH_VERSION}" })
                }
                onProgress(0.60f, "确保 Linux Node.js $NODE_VER 就绪…")
                if (!installNodeIntoLinux { p, m -> onProgress(0.60f + p * 0.15f, m) }) {
                    return Result.failure(IllegalStateException("Linux Node.js 安装失败"))
                }
                val dshVer = PinnedBackendLock.DSH_VERSION
                val dshTgz = File(cacheDir, "dsh_pkg.tgz")
                val urls = if (preferChinaMirrors()) {
                    listOf(PinnedBackendLock.DSH_CN_TARBALL, PinnedBackendLock.DSH_TARBALL)
                } else {
                    listOf(PinnedBackendLock.DSH_TARBALL, PinnedBackendLock.DSH_CN_TARBALL)
                }
                try {
                    onProgress(0.70f, "下载并校验官方 @deepseek-ai/dsh@$dshVer…")
                    downloadFromMirrorsVerified(urls, dshTgz, expectedSriSha512 = PinnedBackendLock.DSH_INTEGRITY, maxBytes = 80_000_000L)
                    val guestTgz = File(rootfsDir, "tmp/dsh_pkg.tgz")
                    dshTgz.copyTo(guestTgz, overwrite = true)
                    val npmReg = if (preferChinaMirrors()) "https://registry.npmmirror.com" else "https://registry.npmjs.org"
                    onProgress(0.80f, "正在 Debian 中安装固定版本 @deepseek-ai/dsh@$dshVer…")
                    val (rc, out) = execForBackend(
                        OfficialBackendId.DSH,
                        "npm config set registry $npmReg && npm install -g /tmp/dsh_pkg.tgz --ignore-scripts --no-audit --no-fund && rm -f /tmp/dsh_pkg.tgz",
                        timeoutSec = 240
                    ) { ln ->
                        if (ln.isNotBlank()) onProgress(0.88f, "npm: ${ln.take(64)}")
                    }
                    runCatching { guestTgz.delete() }
                    if (rc != 0) {
                        return Result.failure(IllegalStateException("安装 @deepseek-ai/dsh@$dshVer 失败 (rc=$rc): ${out.takeLast(220)}"))
                    }
                    ensureDshWebEs2024Compat()
                    ensureDshHeadlessAuthPatch()
                    val (vrc, vout) = execInLinux("dsh --version 2>&1", timeoutSec = 20)
                    if (vrc != 0) {
                        return Result.failure(IllegalStateException("DSH 自检失败 (rc=$vrc): ${vout.take(200)}"))
                    }
                    cachedDiskUsageAtMs = 0L
                    onProgress(1.0f, "官方 DeepSeek DSH CLI 已安装就绪")
                    Result.success(vout.trim().ifBlank { "@deepseek-ai/dsh@$dshVer" })
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    runCatching { dshTgz.delete() }
                }
            }

            OfficialBackendId.DRAWORK -> Result.success("drawork")
        }
    }

    private fun downloadFromMirrorsVerified(
        urls: List<String>,
        dest: File,
        expectedSha256Hex: String = "",
        expectedSha512Hex: String = "",
        expectedSriSha512: String = "",
        maxBytes: Long = 200_000_000L,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        var lastErr: Throwable? = null
        for (u in urls) {
            try {
                LinuxContainerArchives.downloadStreamingVerified(
                    urlStr = u,
                    dest = dest,
                    expectedSha256Hex = expectedSha256Hex,
                    expectedSha512Hex = expectedSha512Hex,
                    expectedSriSha512 = expectedSriSha512,
                    maxBytes = maxBytes,
                    onProgress = onProgress
                )
                return
            } catch (t: Throwable) {
                lastErr = t
            }
        }
        throw lastErr ?: IllegalStateException("All download mirrors failed")
    }

    fun ensureDshWebEs2024Compat(root: File = rootfsDir) {
        val candidates = listOf(
            File(root, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist"),
            File(root, "usr/local/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist"),
            File(root, "usr/local/lib/node_modules/@deepseek-ai/dsh-web-frontend/dist")
        )
        for (dist in candidates) {
            val idx = File(dist, "index.html")
            if (!idx.isFile) continue
            runCatching {
                val polyFile = File(dist, "es2024-compat.js")
                polyFile.writeText(LinuxContainerArchives.DSH_ES2024_COMPAT_JS, Charsets.UTF_8)
                val html = idx.readText(Charsets.UTF_8)
                if (!html.contains("es2024-compat.js")) {
                    val headPos = html.indexOf("<head", ignoreCase = true)
                    val headEnd = if (headPos >= 0) html.indexOf('>', headPos) else -1
                    val patched = if (headEnd >= 0) {
                        html.substring(0, headEnd + 1) + "<script src=\"./es2024-compat.js\"></script>" + html.substring(headEnd + 1)
                    } else {
                        "<script src=\"./es2024-compat.js\"></script>$html"
                    }
                    idx.writeText(patched, Charsets.UTF_8)
                }
            }
        }
    }

    private fun resolveDebianRootfsWithSha256(): Pair<String, String>? {
        val bases = if (preferChinaMirrors()) listOf(TUNA_DEBIAN_BASE, LXC_DEBIAN_BASE) else listOf(LXC_DEBIAN_BASE, TUNA_DEBIAN_BASE)
        for (base in bases) {
            val resp = PhoneHttp.call(base, maxBytes = 256_000L, connectTimeoutMs = 10_000, readTimeoutMs = 15_000)
            if (!resp.ok) continue
            val latest = SNAPSHOT_RX.findAll(resp.text).map { it.value }.distinct().sorted().lastOrNull()
            if (latest.isNullOrBlank()) continue
            val sumsResp = PhoneHttp.call("${base}${latest}/SHA256SUMS", maxBytes = 64_000L, connectTimeoutMs = 10_000, readTimeoutMs = 15_000)
            if (!sumsResp.ok) continue
            val sha = parseDebianRootfsSha256(sumsResp.text)
            if (sha.length == 64) {
                return "${base}${latest}/rootfs.tar.xz" to sha
            }
        }
        return null
    }

    internal fun unpackTarStream(
        tarStream: InputStream,
        destRoot: File,
        stripComponents: Int = 0,
        onFileCount: (Int) -> Unit = {}
    ) = LinuxContainerArchives.unpackTarStream(tarStream, destRoot, stripComponents, onFileCount)
}
