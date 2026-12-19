package com.dra.app.harness

import android.content.Context
import android.os.Build
import android.system.Os
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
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
            runCatching { process.destroy() }
            runCatching {
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
            }
        }
    }
}

data class LinuxContainerStatus(
    val supportedAbi: Boolean = false,
    val prootAvailable: Boolean = false,
    val rootfsInstalled: Boolean = false,
    val nodeInstalled: Boolean = false,
    val debianVersion: String = "",
    val hasBundledRootfs: Boolean = false,
    val installedTools: Map<String, Boolean> = emptyMap(),
    val diskUsageMb: Int = 0,
    val lastError: String = ""
)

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
            killProcessTree(process)
            runCatching { process.destroy() }
            runCatching {
                if (!process.waitFor(450, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
            }
        }
    }

    private fun killProcessTree(proc: Process) {
        val rootPid = runCatching {
            val f = proc.javaClass.getDeclaredField("pid").apply { isAccessible = true }
            (f.get(proc) as? Number)?.toInt() ?: -1
        }.getOrDefault(-1)
        if (rootPid <= 1) return
        // Collect all descendant PIDs of this PRoot launcher inside our own app UID and SIGKILL them
        runCatching {
            val childrenByParent = HashMap<Int, MutableList<Int>>()
            File("/proc").listFiles()?.forEach { dir ->
                val pid = dir.name.toIntOrNull() ?: return@forEach
                val stat = runCatching { File(dir, "stat").readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
                val rp = stat.lastIndexOf(')')
                if (rp <= 0 || rp + 2 >= stat.length) return@forEach
                val parts = stat.substring(rp + 2).trim().split(' ')
                val ppid = parts.getOrNull(1)?.toIntOrNull() ?: return@forEach
                childrenByParent.getOrPut(ppid) { ArrayList() }.add(pid)
            }
            val toKill = ArrayList<Int>()
            val queue = ArrayDeque<Int>()
            queue.add(rootPid)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                childrenByParent[cur]?.forEach { child ->
                    toKill.add(child)
                    queue.add(child)
                }
            }
            toKill.asReversed().forEach { pid ->
                runCatching { android.os.Process.killProcess(pid) }
            }
        }
    }
}

/**
 * Self-contained user-opt-in Debian 12 (Bookworm) ARM64 PRoot Linux container inside Drawork:
 * - Zero root / zero Shizuku / zero external Termux required.
 * - Bundled ~360 KB Termux PRoot runtime in jniLibs (both Lite & Full) + Debian musl loader.
 * - Lite edition downloads Debian ARM64 rootfs on demand (TUNA China mirror -> LXC official fallback).
 * - Full edition unpacks pre-bundled Debian ARM64 rootfs + Node.js v22 + Codex/agy/Claude completely offline.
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

        private const val TUNA_DEBIAN_BASE = "https://mirrors.tuna.tsinghua.edu.cn/lxc-images/images/debian/bookworm/arm64/default/"
        private const val LXC_DEBIAN_BASE = "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/"
        private const val NODE_VER = "v26.15.0"
        private const val NODE_MIRROR_URL = "https://npmmirror.com/mirrors/node/$NODE_VER/node-$NODE_VER-linux-arm64.tar.gz"
        private const val NODE_OFFICIAL_URL = "https://nodejs.org/dist/$NODE_VER/node-$NODE_VER-linux-arm64.tar.gz"
        const val MIRROR_AUTO = "auto"
        const val MIRROR_CN = "cn"
        const val MIRROR_GLOBAL = "global"
        const val DSH_LOCAL_PORT = 17391
        const val BACKEND_IDLE_SLEEP_MS = 10L * 60_000L

        private val SNAPSHOT_RX = Regex("""202[0-9]{5}_[0-9]{2}:[0-9]{2}""")

        internal fun extractOAuthUrls(chunk: String): List<String> {
            val clean = OfficialBackendEngine.stripAnsi(chunk)
            return Regex("""https?://[^\s\)\]"'<>]+""", RegexOption.IGNORE_CASE)
                .findAll(clean)
                .map { it.value.trimEnd('.', ',', ';') }
                .filter { u ->
                    u.contains("openai.com", true) ||
                        u.contains("accounts.google.com", true) ||
                        u.contains("anthropic.com", true) ||
                        u.contains("claude.ai", true) ||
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
                    urls.firstOrNull { it.contains("openai.com", true) || it.contains("chatgpt.com", true) }
                OfficialBackendId.ANTIGRAVITY ->
                    urls.firstOrNull { it.contains("accounts.google.com", true) }
                OfficialBackendId.CLAUDE_CODE ->
                    urls.firstOrNull { it.contains("claude.ai", true) || it.contains("anthropic.com", true) }
                OfficialBackendId.DRAWORK -> null
            }.orEmpty()
        }

        internal fun extractDeviceCode(chunk: String): String {
            val clean = OfficialBackendEngine.stripAnsi(chunk)
            return Regex("""\b([A-Z0-9]{4,5}-[A-Z0-9]{4,5})\b""").find(clean)?.groupValues?.getOrNull(1).orEmpty()
        }
    }

    private val baseDir: File get() = File(ctx?.filesDir ?: ws?.baseDir ?: fallbackBaseDir ?: File("."), "linux_container")
    val rootfsDir: File get() = File(baseDir, "debian_arm64")
    private val prootLibDir: File get() = File(baseDir, "proot_lib")
    private val prootTmpDir: File get() = File(baseDir, "tmp")
    private val readyMarker: File get() = File(baseDir, ".debian_ready_v1")
    private val isolatedSlots = ConcurrentHashMap<OfficialBackendId, BackgroundBackendProcess>()
    private val backendLogBuffers = ConcurrentHashMap<OfficialBackendId, ArrayDeque<String>>()
    private val logLock = Any()

    fun guestBackendRoot(id: OfficialBackendId): String = "/var/drawork/backends/${id.wireId}"
    fun guestBackendHome(id: OfficialBackendId): String = "/var/drawork/backends/${id.wireId}/home"
    fun hostBackendHome(id: OfficialBackendId): File = File(rootfsDir, "var/drawork/backends/${id.wireId}/home")

    fun ensureIsolatedBackendDirs(id: OfficialBackendId): File {
        val base = File(rootfsDir, "var/drawork/backends/${id.wireId}")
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
            }
            OfficialBackendId.ANTIGRAVITY -> File(home, ".agy").mkdirs()
            OfficialBackendId.CLAUDE_CODE -> File(home, ".claude").mkdirs()
            OfficialBackendId.DRAWORK -> Unit
        }
        val useCn = preferChinaMirrors()
        val npmReg = if (useCn) "https://registry.npmmirror.com" else "https://registry.npmjs.org"
        runCatching { File(home, ".npmrc").writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }
        val pipUrl = if (useCn) "https://mirrors.aliyun.com/pypi/simple/" else "https://pypi.org/simple/"
        runCatching { File(home, ".config/pip/pip.conf").writeText("[global]\nindex-url = $pipUrl\n", Charsets.UTF_8) }
        return home
    }

    fun isolatedEnvFor(id: OfficialBackendId): Map<String, String> {
        ensureIsolatedBackendDirs(id)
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
            OfficialBackendId.ANTIGRAVITY -> env["AGY_HOME"] = "$gHome/.agy"
            OfficialBackendId.CLAUDE_CODE -> env["CLAUDE_CONFIG_DIR"] = "$gHome/.claude"
            OfficialBackendId.DRAWORK -> Unit
        }
        return env
    }

    fun appendBackendLog(id: OfficialBackendId, line: String) {
        val clean = OfficialBackendEngine.stripAnsi(line).trim()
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
            OfficialBackendId.ANTIGRAVITY,
            OfficialBackendId.CLAUDE_CODE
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
        isolatedSlots.remove(id)?.close()
        appendBackendLog(id, "Stopped isolated background slot.")
    }

    fun stopAllBackgroundSlots() {
        isolatedSlots.keys.toList().forEach { stopBackgroundSlot(it) }
    }

    fun sweepIdleBackgroundSlots() {
        val now = System.currentTimeMillis()
        isolatedSlots.entries.toList().forEach { (id, slot) ->
            if (!slot.isAlive) {
                isolatedSlots.remove(id, slot)
            } else if (slot.kind == "daemon" && (now - slot.lastActiveAtMs.get()) > BACKEND_IDLE_SLEEP_MS) {
                appendBackendLog(id, "Auto-sleeping idle daemon to save battery/RAM.")
                isolatedSlots.remove(id, slot)
                slot.close()
            }
        }
    }

    fun startIsolatedBackgroundProcess(
        id: OfficialBackendId,
        kind: String,
        bashScript: String,
        port: Int = 0,
        guestWorkDir: String = "/workspace",
        extraEnv: Map<String, String> = emptyMap(),
        onLine: (String) -> Unit = {},
        onExit: (Int) -> Unit = {}
    ): Result<BackgroundBackendProcess> {
        if (!isRootfsReady()) {
            return Result.failure(IllegalStateException("Debian Linux container is not installed yet."))
        }
        stopBackgroundSlot(id)
        val isoEnv = LinkedHashMap(isolatedEnvFor(id))
        isoEnv.putAll(extraEnv)
        val built = buildProotCommand(listOf("/bin/bash", "-c", bashScript), guestWorkDir)
            ?: return Result.failure(IllegalStateException("PRoot runtime unavailable"))
        return runCatching {
            val pb = ProcessBuilder(built.first)
            pb.redirectErrorStream(true)
            val pe = pb.environment()
            pe.clear()
            built.second.forEach { (k, v) -> pe[k] = v }
            isoEnv.forEach { (k, v) -> pe[k] = v }
            appendBackendLog(id, "Spawning isolated $kind slot in ${guestBackendHome(id)}")
            val proc = pb.start()
            val slot = BackgroundBackendProcess(proc, id, kind, guestBackendHome(id), port)
            isolatedSlots[id] = slot
            Thread({
                runCatching {
                    val buf = ByteArray(2048)
                    val inp = proc.inputStream
                    val lineCarry = StringBuilder()
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        slot.touch()
                        val chunk = String(buf, 0, n, Charsets.UTF_8)
                        lineCarry.append(chunk)
                        while (true) {
                            val nl = lineCarry.indexOf('\n')
                            if (nl < 0) break
                            val ln = lineCarry.substring(0, nl).trimEnd('\r')
                            lineCarry.delete(0, nl + 1)
                            if (ln.isNotBlank()) {
                                val picked = pickBackendAuthUrl(id, ln)
                                if (picked.isNotBlank() && slot.detectedUrl.isBlank()) slot.detectedUrl = picked
                                val code = extractDeviceCode(ln)
                                if (code.isNotBlank() && slot.detectedDeviceCode.isBlank()) slot.detectedDeviceCode = code
                                appendBackendLog(id, ln)
                                onLine(ln)
                            }
                        }
                    }
                    if (lineCarry.isNotEmpty()) {
                        val tail = lineCarry.toString().trimEnd('\r')
                        if (tail.isNotBlank()) {
                            val picked = pickBackendAuthUrl(id, tail)
                            if (picked.isNotBlank() && slot.detectedUrl.isBlank()) slot.detectedUrl = picked
                            val code = extractDeviceCode(tail)
                            if (code.isNotBlank() && slot.detectedDeviceCode.isBlank()) slot.detectedDeviceCode = code
                            appendBackendLog(id, tail)
                            onLine(tail)
                        }
                    }
                }
                val rc = runCatching { proc.waitFor() }.getOrDefault(-1)
                appendBackendLog(id, "Isolated $kind exited (rc=$rc)")
                isolatedSlots.remove(id, slot)
                onExit(rc)
            }, "dra-iso-${id.wireId}").apply { isDaemon = true; start() }
            slot
        }
    }

    fun execForBackend(
        id: OfficialBackendId,
        bashScript: String,
        guestWorkDir: String = "/workspace",
        extraEnv: Map<String, String> = emptyMap(),
        stdinText: String = "",
        timeoutSec: Int = 180,
        quiet: Boolean = false,
        onLine: ((String) -> Unit)? = null
    ): Pair<Int, String> {
        val merged = LinkedHashMap(isolatedEnvFor(id))
        merged.putAll(extraEnv)
        return execInLinux(
            bashScript = bashScript,
            guestWorkDir = guestWorkDir,
            extraEnv = merged,
            stdinText = stdinText,
            timeoutSec = timeoutSec,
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

    fun hasBundledAsset(assetPath: String): Boolean {
        val am = ctx?.assets ?: return false
        return runCatching { am.open(assetPath).use { true } }.getOrDefault(false)
    }

    fun isArm64Device(): Boolean {
        val abis = runCatching { Build.SUPPORTED_ABIS.toList() }.getOrDefault(emptyList())
        return abis.any { it.contains("arm64", true) } || (System.getProperty("os.arch") ?: "").contains("aarch64", true)
    }

    fun isRootfsReady(): Boolean =
        readyMarker.isFile && File(rootfsDir, "usr/bin/bash").isFile && prootBin() != null

    fun quickStatus(): LinuxContainerStatus {
        val abiOk = isArm64Device()
        val prootOk = prootBin() != null && prootLoader() != null && prootTalloc() != null
        val ready = isRootfsReady()
        val debVer = if (ready) {
            runCatching { File(rootfsDir, "etc/debian_version").readText().trim() }.getOrDefault("12")
        } else ""
        val nodeOk = ready && File(rootfsDir, "usr/local/bin/node").exists()
        val tools = linkedMapOf(
            "codex" to (ready && (File(rootfsDir, "usr/local/bin/codex").exists() || nativeLibDir()?.let { File(it, "libcodex_cli.so").isFile } == true)),
            "dsh" to (ready && File(rootfsDir, "usr/local/bin/dsh").exists()),
            "agy" to (ready && (File(rootfsDir, "usr/local/bin/agy").exists() || nativeLibDir()?.let { File(it, "libagy_cli.so").isFile } == true)),
            "claude" to (ready && (File(rootfsDir, "usr/local/bin/claude").exists() || nativeLibDir()?.let { File(it, "libclaude_cli.so").isFile } == true))
        )
        return LinuxContainerStatus(
            supportedAbi = abiOk,
            prootAvailable = prootOk,
            rootfsInstalled = ready,
            nodeInstalled = nodeOk,
            debianVersion = debVer,
            hasBundledRootfs = hasBundledAsset(ASSET_FULL_DEBIAN),
            installedTools = tools
        )
    }

    private fun ensureProotSupportLibs(): Boolean {
        val talloc = prootTalloc() ?: return false
        val shmem = prootShmem()
        prootLibDir.mkdirs()
        prootTmpDir.mkdirs()
        createSymlinkForce(talloc.absolutePath, File(prootLibDir, "libtalloc.so.2"))
        createSymlinkForce(talloc.absolutePath, File(prootLibDir, "libtalloc.so"))
        if (shmem != null) {
            createSymlinkForce(shmem.absolutePath, File(prootLibDir, "libandroid-shmem.so"))
        }
        return true
    }

    private fun createSymlinkForce(target: String, linkFile: File) {
        linkFile.parentFile?.mkdirs()
        runCatching { if (linkFile.exists() || isSymlink(linkFile)) linkFile.delete() }
        runCatching { Os.symlink(target, linkFile.absolutePath) }
    }

    private fun isSymlink(f: File): Boolean = runCatching {
        val st = Os.lstat(f.absolutePath)
        (st.st_mode and 0xF000) == 0xA000
    }.getOrDefault(false)

    private fun buildProotCommand(
        guestCmd: List<String>,
        guestWorkDir: String = "/workspace",
        extraBinds: List<String> = emptyList()
    ): Pair<List<String>, Map<String, String>>? {
        val proot = prootBin() ?: return null
        val loader = prootLoader() ?: return null
        if (!ensureProotSupportLibs()) return null
        val nDir = nativeLibDir()?.absolutePath.orEmpty()
        val wsDir = (ws?.activeDir() ?: fallbackBaseDir ?: baseDir).apply { if (!isDirectory) mkdirs() }.absolutePath

        val args = ArrayList<String>().apply {
            add(proot.absolutePath)
            add("--link2symlink")
            add("-0")
            add("-r")
            add(rootfsDir.absolutePath)
            add("-b"); add("/dev")
            add("-b"); add("/proc")
            add("-b"); add("/sys")
            add("-b"); add("$wsDir:/workspace")
            if (nDir.isNotBlank()) {
                add("-b"); add("$nDir:/dra_libs")
            }
            val pubDl = File("/storage/emulated/0/Download")
            if (pubDl.isDirectory && pubDl.canRead()) {
                add("-b"); add("${pubDl.absolutePath}:/downloads")
            }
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
        extraEnv: Map<String, String> = emptyMap(),
        stdinText: String = "",
        timeoutSec: Int = 180,
        onLine: ((String) -> Unit)? = null
    ): Pair<Int, String> {
        if (!isRootfsReady()) {
            return -1 to "Debian Linux container is not installed yet."
        }
        val built = buildProotCommand(listOf("/bin/bash", "-c", bashScript), guestWorkDir)
            ?: return -1 to "PRoot runtime unavailable on this device."
        return runCatching {
            val pb = ProcessBuilder(built.first)
            pb.redirectErrorStream(true)
            val pe = pb.environment()
            pe.clear()
            built.second.forEach { (k, v) -> pe[k] = v }
            extraEnv.forEach { (k, v) -> pe[k] = v }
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
            val finished = proc.waitFor(timeoutSec.toLong().coerceIn(5L, 600L), TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                readerThread.join(1000)
                -2 to "${synchronized(sb) { sb.toString() }}\n[Timeout after ${timeoutSec}s]"
            } else {
                readerThread.join(2000)
                proc.exitValue() to synchronized(sb) { sb.toString() }
            }
        }.getOrElse { e ->
            -1 to (e.message ?: e::class.java.simpleName)
        }
    }

    @Volatile var mirrorMode: String = MIRROR_AUTO

    fun preferChinaMirrors(): Boolean = when (mirrorMode) {
        MIRROR_CN -> true
        MIRROR_GLOBAL -> false
        else -> !PhoneHttp.hasOverseasRouting()
    }

    fun applyMirrorsInsideRootfs(useCn: Boolean = preferChinaMirrors()) {
        if (!rootfsDir.isDirectory) return
        val aptFile = File(rootfsDir, "etc/apt/sources.list").apply { parentFile?.mkdirs() }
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

        val npmrc = File(rootfsDir, "root/.npmrc").apply { parentFile?.mkdirs() }
        val npmReg = if (useCn) "https://registry.npmmirror.com" else "https://registry.npmjs.org"
        runCatching { npmrc.writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }
        runCatching { File(rootfsDir, "etc/npmrc").writeText("registry=$npmReg\nfund=false\naudit=false\n", Charsets.UTF_8) }

        val pipConf = File(rootfsDir, "root/.config/pip/pip.conf").apply { parentFile?.mkdirs() }
        val pipUrl = if (useCn) "https://mirrors.aliyun.com/pypi/simple/" else "https://pypi.org/simple/"
        runCatching { pipConf.writeText("[global]\nindex-url = $pipUrl\n", Charsets.UTF_8) }

        listOf(
            OfficialBackendId.CODEX,
            OfficialBackendId.DSH,
            OfficialBackendId.ANTIGRAVITY,
            OfficialBackendId.CLAUDE_CODE
        ).forEach { bid ->
            val bh = hostBackendHome(bid)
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
            "echo 'Debian 12 (ARM64) ready · Type codex / dsh / agy / claude or any Linux command:'; exec /bin/bash"
        }
        val hasScriptPty = File(rootfsDir, "usr/bin/script").isFile
        val guestCmd = if (hasScriptPty) {
            listOf("/usr/bin/script", "-qefc", innerScript, "/dev/null")
        } else {
            listOf("/bin/bash", "-lc", innerScript)
        }
        val built = buildProotCommand(guestCmd, guestWorkDir)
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
                val buf = ByteArray(2048)
                val inp = proc.inputStream
                runCatching {
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        onChunk(String(buf, 0, n, Charsets.UTF_8))
                    }
                }
                val code = runCatching { proc.waitFor() }.getOrDefault(-1)
                onExit(code)
            }, "dra-linux-tty").apply { isDaemon = true; start() }
            session
        }
    }

    fun installDebianLinux(
        onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }
    ): Result<LinuxContainerStatus> {
        if (!isArm64Device()) {
            return Result.failure(IllegalStateException("内置 PRoot Linux 目前仅支持 arm64-v8a 真机设备。"))
        }
        if (prootBin() == null || prootLoader() == null || prootTalloc() == null) {
            return Result.failure(IllegalStateException("当前安装包缺少 PRoot 原生运行库。"))
        }
        val cacheDir = ctx?.cacheDir ?: baseDir
        cacheDir.mkdirs()
        val tmpTarXz = File(cacheDir, "dra_debian_arm64.tar.xz")
        return try {
            onProgress(0.03f, "准备 Debian 12 (ARM64) 容器环境…")
            val hasBundled = hasBundledAsset(ASSET_FULL_DEBIAN)
            if (hasBundled) {
                onProgress(0.12f, "检测到 Full 离线内置 Debian 根文件系统，正在高速解压…")
                if (rootfsDir.exists()) rootfsDir.deleteRecursively()
                rootfsDir.mkdirs()
                ctx!!.assets.open(ASSET_FULL_DEBIAN).use { raw ->
                    unpackTarStream(XZInputStream(BufferedInputStream(raw, 65536)), rootfsDir) { filesDone ->
                        val f = (0.12f + (filesDone / 18000f).coerceAtMost(0.56f))
                        if (filesDone % 400 == 0) onProgress(f, "离线解压 Debian 系统中 ($filesDone 文件)…")
                    }
                }
            } else {
                onProgress(0.06f, "正在解析最新 Debian 12 ARM64 镜像源（优先国内清华镜像）…")
                val dlUrl = resolveDebianRootfsUrl()
                    ?: return Result.failure(IllegalStateException("未能连接到 Debian ARM64 镜像源，请检查网络或代理。"))
                downloadStreaming(dlUrl, tmpTarXz) { got, total ->
                    val pct = if (total > 0) (got.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.3f
                    val mb = "%.1f".format(got / 1048576.0)
                    val totMb = if (total > 0) "/%.1f MB".format(total / 1048576.0) else " MB"
                    onProgress(0.08f + pct * 0.44f, "下载 Debian 12 ARM64 ($mb$totMb)…")
                }
                onProgress(0.54f, "正在解压 Debian 12 ARM64 根文件系统…")
                if (rootfsDir.exists()) rootfsDir.deleteRecursively()
                rootfsDir.mkdirs()
                FileInputStream(tmpTarXz).use { fis ->
                    unpackTarStream(XZInputStream(BufferedInputStream(fis, 65536)), rootfsDir) { filesDone ->
                        val f = (0.54f + (filesDone / 18000f).coerceAtMost(0.24f))
                        if (filesDone % 400 == 0) onProgress(f, "解压 Debian 文件 ($filesDone)…")
                    }
                }
            }

            onProgress(0.80f, "配置 musl 兼容层、DNS、国内/海外镜像源与工作区挂载…")
            configureGuestRootfs()
            applyMirrorsInsideRootfs()

            onProgress(0.85f, "配置 Linux Node.js $NODE_VER 与 4 路隔离官方后端…")
            installNodeIntoLinux { p, m -> onProgress(0.85f + p * 0.07f, m) }
            unpackBundledDshCliIntoLinux { p, m -> onProgress(0.92f + p * 0.04f, m) }
            linkPackagedFullBackendsIntoLinux()
            listOf(
                OfficialBackendId.CODEX,
                OfficialBackendId.DSH,
                OfficialBackendId.ANTIGRAVITY,
                OfficialBackendId.CLAUDE_CODE
            ).forEach { ensureIsolatedBackendDirs(it) }

            onProgress(0.96f, "正在启动 Debian PRoot 实机自检…")
            readyMarker.writeText("debian-bookworm-arm64:${System.currentTimeMillis()}", Charsets.UTF_8)
            val (rc, out) = execInLinux("cat /etc/debian_version && uname -m", timeoutSec = 25)
            if (rc != 0) {
                readyMarker.delete()
                return Result.failure(IllegalStateException("Debian PRoot 自检失败 (rc=$rc): ${out.take(260)}"))
            }
            onProgress(1.0f, "Debian ${out.lines().firstOrNull()?.trim().orEmpty()} 就绪！")
            Result.success(quickStatus())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tmpTarXz.delete() }
        }
    }

    fun uninstallDebianLinux() {
        stopAllBackgroundSlots()
        runCatching { readyMarker.delete() }
        runCatching { rootfsDir.deleteRecursively() }
    }

    private fun configureGuestRootfs() {
        // Guarantee Debian usrmerge symlink `lib -> usr/lib`
        val libPath = File(rootfsDir, "lib")
        val usrLib = File(rootfsDir, "usr/lib").apply { mkdirs() }
        if (!isSymlink(libPath)) {
            if (libPath.isDirectory) {
                libPath.listFiles()?.forEach { f -> runCatching { f.copyRecursively(File(usrLib, f.name), overwrite = true) } }
                libPath.deleteRecursively()
            }
            createSymlinkForce("usr/lib", libPath)
        }
        // Inject Debian arm64 musl dynamic loader so musl CLIs (Claude Code, Codex) execute cleanly!
        val muslDst = File(usrLib, "ld-musl-aarch64.so.1")
        val atomicDst = File(rootfsDir, "usr/lib/aarch64-linux-gnu/libatomic.so.1").apply { parentFile?.mkdirs() }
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
        // Standard directories & writable /etc/resolv.conf
        File(rootfsDir, "root").mkdirs()
        File(rootfsDir, "tmp").apply { mkdirs(); setWritable(true, false); setReadable(true, false); setExecutable(true, false) }
        File(rootfsDir, "workspace").mkdirs()
        File(rootfsDir, "dra_libs").mkdirs()
        File(rootfsDir, "downloads").mkdirs()
        val resolv = File(rootfsDir, "etc/resolv.conf")
        runCatching { resolv.delete() }
        resolv.parentFile?.mkdirs()
        resolv.writeText("nameserver 223.5.5.5\nnameserver 8.8.8.8\nnameserver 1.1.1.1\n", Charsets.UTF_8)
        val hosts = File(rootfsDir, "etc/hosts")
        if (!hosts.isFile) {
            hosts.writeText("127.0.0.1 localhost\n::1 localhost\n", Charsets.UTF_8)
        }
        File(rootfsDir, "root/.bashrc").writeText(
            """
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            export TERM=xterm-256color
            export LANG=C.UTF-8
            export TMPDIR=/tmp
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
    }

    fun installNodeIntoLinux(onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }): Boolean {
        val nodeBin = File(rootfsDir, "usr/local/bin/node")
        if (nodeBin.isFile && nodeBin.length() > 10_000_000L) return true
        val cacheDir = ctx?.cacheDir ?: baseDir
        val tmpNode = File(cacheDir, "node_arm64.tar.gz")
        val usrLocal = File(rootfsDir, "usr/local").apply { mkdirs() }
        return try {
            if (hasBundledAsset(ASSET_FULL_NODE)) {
                onProgress(0.25f, "离线解压内置 Node.js $NODE_VER (Linux ARM64)…")
                ctx!!.assets.open(ASSET_FULL_NODE).use { raw ->
                    unpackTarStream(GZIPInputStream(BufferedInputStream(raw, 65536)), usrLocal, stripComponents = 1)
                }
            } else {
                val useCn = preferChinaMirrors()
                val firstUrl = if (useCn) NODE_MIRROR_URL else NODE_OFFICIAL_URL
                val secondUrl = if (useCn) NODE_OFFICIAL_URL else NODE_MIRROR_URL
                onProgress(0.15f, if (useCn) "正在从国内镜像拉取 Node.js $NODE_VER…" else "Downloading Node.js $NODE_VER…")
                val okFirst = runCatching {
                    downloadStreaming(firstUrl, tmpNode) { g, t ->
                        val p = if (t > 0) (g.toFloat() / t).coerceIn(0f, 1f) else 0.5f
                        onProgress(0.15f + p * 0.55f, "下载 Node.js $NODE_VER (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    true
                }.getOrDefault(false)
                if (!okFirst) {
                    downloadStreaming(secondUrl, tmpNode) { g, t ->
                        val p = if (t > 0) (g.toFloat() / t).coerceIn(0f, 1f) else 0.5f
                        onProgress(0.15f + p * 0.55f, "切换备用源下载 Node.js $NODE_VER (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                }
                onProgress(0.75f, "解压 Node.js 到 Debian /usr/local…")
                FileInputStream(tmpNode).use { fis ->
                    unpackTarStream(GZIPInputStream(BufferedInputStream(fis, 65536)), usrLocal, stripComponents = 1)
                }
            }
            nodeBin.setExecutable(true, false)
            File(rootfsDir, "usr/local/bin/npm").setExecutable(true, false)
            File(rootfsDir, "usr/local/bin/npx").setExecutable(true, false)
            onProgress(1.0f, "Node.js $NODE_VER 就绪")
            nodeBin.isFile
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { tmpNode.delete() }
        }
    }

    fun unpackBundledDshCliIntoLinux(onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }): Boolean {
        val dshBin = File(rootfsDir, "usr/local/bin/dsh")
        val dshEntry = File(rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js")
        if (dshBin.isFile && dshEntry.isFile) return true
        if (!hasBundledAsset(ASSET_FULL_DSH)) return false
        return runCatching {
            onProgress(0.25f, "离线解压内置官方 @deepseek-ai/dsh CLI…")
            val dest = File(rootfsDir, "usr/local/lib/drawork_dsh").apply { mkdirs() }
            ctx!!.assets.open(ASSET_FULL_DSH).use { raw ->
                unpackTarStream(GZIPInputStream(BufferedInputStream(raw, 65536)), dest)
            }
            if (dshEntry.isFile) {
                dshBin.parentFile?.mkdirs()
                dshBin.writeText("#!/bin/sh\nexec /usr/local/bin/node /usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js \"\$@\"\n", Charsets.UTF_8)
                dshBin.setExecutable(true, false)
                ensureDshWebEs2024Compat()
                onProgress(1.0f, "官方 DSH 离线就绪")
                true
            } else false
        }.onFailure {
            appendBackendLog(OfficialBackendId.DSH, "Offline DSH unpack error: ${it.message}")
        }.getOrDefault(false)
    }

    fun linkPackagedFullBackendsIntoLinux() {
        val nDir = nativeLibDir() ?: return
        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        val pairs = listOf(
            "libcodex_cli.so" to "codex",
            "libagy_cli.so" to "agy",
            "libclaude_cli.so" to "claude"
        )
        for ((soName, guestCmd) in pairs) {
            val f = File(nDir, soName)
            if (f.isFile && f.length() > 1_000_000L) {
                val wrapper = File(binDir, guestCmd)
                wrapper.writeText("#!/bin/sh\nexec /dra_libs/$soName \"\$@\"\n", Charsets.UTF_8)
                wrapper.setExecutable(true, false)
            }
        }
    }

    fun installBackendInLinux(
        id: OfficialBackendId,
        onProgress: (frac: Float, msg: String) -> Unit = { _, _ -> }
    ): Result<String> {
        if (!isRootfsReady()) {
            val initRes = installDebianLinux { f, m -> onProgress(f * 0.55f, m) }
            if (initRes.isFailure) return Result.failure(initRes.exceptionOrNull()!!)
        }
        linkPackagedFullBackendsIntoLinux()
        val binName = when (id) {
            OfficialBackendId.CODEX -> "codex"
            OfficialBackendId.DSH -> "dsh"
            OfficialBackendId.ANTIGRAVITY -> "agy"
            OfficialBackendId.CLAUDE_CODE -> "claude"
            OfficialBackendId.DRAWORK -> return Result.success("drawork")
        }
        val existingBin = File(rootfsDir, "usr/local/bin/$binName")
        if (existingBin.exists()) {
            val (rc, out) = execInLinux("$binName --version 2>&1", timeoutSec = 20)
            if (rc == 0 && out.isNotBlank()) return Result.success(out.trim().lines().lastOrNull().orEmpty())
        }

        val cacheDir = ctx?.cacheDir ?: baseDir
        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        return when (id) {
            OfficialBackendId.CODEX -> {
                onProgress(0.60f, "下载官方 OpenAI Codex CLI (linux-arm64-musl)…")
                val metaUrls = EngineNodeNpmHelpers.resolveNpmMetaUrls(OfficialBackendEngine.CODEX_NPM_PKG, OfficialBackendEngine.CODEX_NPM_VER_ARM64, preferMirror = true)
                val tbUrl = resolveFirstNpmTarball(metaUrls, OfficialBackendEngine.CODEX_NPM_VER_ARM64)
                    ?: return Result.failure(IllegalStateException("无法获取 @openai/codex 下载地址，请检查网络/代理"))
                val tmp = File(cacheDir, "codex_linux.tgz")
                try {
                    downloadStreaming(tbUrl, tmp) { g, t ->
                        val p = if (t > 0) g.toFloat() / t else 0.5f
                        onProgress(0.62f + p * 0.28f, "下载 Codex (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    onProgress(0.92f, "解压 Codex 到 Debian /usr/local/bin/codex…")
                    val dst = File(binDir, "codex")
                    val got = OfficialBackendEngine.extractTarGzMembers(tmp, mapOf("vendor/aarch64-unknown-linux-musl/bin/codex" to dst))
                    if (got.isEmpty() || !dst.isFile) return Result.failure(IllegalStateException("Codex 压缩包内缺少二进制"))
                    dst.setExecutable(true, false)
                    val (rc, v) = execInLinux("codex --version 2>&1", timeoutSec = 15)
                    if (rc != 0) {
                        runCatching { dst.delete() }
                        return Result.failure(IllegalStateException("Codex 自检失败 (rc=$rc): ${v.trim().take(200)}"))
                    }
                    Result.success(v.trim().ifBlank { "codex ready" })
                } finally {
                    runCatching { tmp.delete() }
                }
            }

            OfficialBackendId.ANTIGRAVITY -> {
                onProgress(0.60f, "获取 Google Antigravity (linux_arm64) 官方清单元数据…")
                val man = PhoneHttp.call("https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/linux_arm64.json", maxBytes = 128_000L, connectTimeoutMs = 15_000, readTimeoutMs = 20_000)
                if (!man.ok) return Result.failure(IllegalStateException("无法连接 Antigravity 官方更新源 (HTTP ${man.code})"))
                val doc = JsonCodec.parseOrNull(man.text) as? Map<*, *> ?: return Result.failure(IllegalStateException("Antigravity 清单格式无效"))
                val url = HarnessCore.mapStr(doc, "url")
                if (!url.startsWith("https://")) return Result.failure(IllegalStateException("Antigravity 下载地址缺失"))
                val tmp = File(cacheDir, "agy_linux.tar.gz")
                try {
                    downloadStreaming(url, tmp) { g, t ->
                        val p = if (t > 0) g.toFloat() / t else 0.5f
                        onProgress(0.64f + p * 0.26f, "下载 Antigravity agy (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    onProgress(0.92f, "解压 Antigravity 到 Debian /usr/local/bin/agy…")
                    val dst = File(binDir, "agy")
                    val got = OfficialBackendEngine.extractTarGzMembers(tmp, mapOf("antigravity" to dst))
                    if (got.isEmpty() || !dst.isFile) return Result.failure(IllegalStateException("antigravity 二进制缺失"))
                    dst.setExecutable(true, false)
                    val (rc, v) = execInLinux("agy --version 2>&1", timeoutSec = 15)
                    if (rc != 0) {
                        runCatching { dst.delete() }
                        return Result.failure(IllegalStateException("Antigravity agy 自检失败 (rc=$rc): ${v.trim().take(200)}"))
                    }
                    Result.success(v.trim().ifBlank { HarnessCore.mapStr(doc, "version", "1.6.0") })
                } finally {
                    runCatching { tmp.delete() }
                }
            }

            OfficialBackendId.CLAUDE_CODE -> {
                onProgress(0.60f, "下载官方 Claude Code (linux-arm64-musl)…")
                val metaUrls = EngineNodeNpmHelpers.resolveNpmMetaUrls(OfficialBackendEngine.CLAUDE_NPM_PKG_ARM64, "latest", preferMirror = true)
                val tbUrl = resolveFirstNpmTarball(metaUrls, "latest")
                    ?: return Result.failure(IllegalStateException("无法获取 Claude Code 官方包地址"))
                val tmp = File(cacheDir, "claude_linux.tgz")
                try {
                    downloadStreaming(tbUrl, tmp) { g, t ->
                        val p = if (t > 0) g.toFloat() / t else 0.5f
                        onProgress(0.62f + p * 0.28f, "下载 Claude Code (${"%.1f".format(g / 1048576.0)} MB)…")
                    }
                    onProgress(0.92f, "解压 Claude Code 到 Debian /usr/local/bin/claude…")
                    val dst = File(binDir, "claude")
                    val got = OfficialBackendEngine.extractTarGzMembers(tmp, mapOf("claude" to dst))
                    if (got.isEmpty() || !dst.isFile) return Result.failure(IllegalStateException("claude 二进制缺失"))
                    dst.setExecutable(true, false)
                    val (rc, v) = execInLinux("claude --version 2>&1", timeoutSec = 15)
                    if (rc != 0) {
                        runCatching { dst.delete() }
                        return Result.failure(IllegalStateException("Claude Code 自检失败 (rc=$rc): ${v.trim().take(200)}"))
                    }
                    Result.success(v.trim().ifBlank { "claude ready" })
                } finally {
                    runCatching { tmp.delete() }
                }
            }

            OfficialBackendId.DSH -> {
                if (unpackBundledDshCliIntoLinux { p, m -> onProgress(0.60f + p * 0.35f, m) }) {
                    onProgress(1.0f, "官方 DeepSeek DSH CLI 已离线就绪")
                    return Result.success("@deepseek-ai/dsh ready")
                }
                onProgress(0.60f, "确保 Linux Node.js $NODE_VER 就绪…")
                if (!installNodeIntoLinux { p, m -> onProgress(0.60f + p * 0.15f, m) }) {
                    return Result.failure(IllegalStateException("Linux Node.js 安装失败"))
                }
                val npmReg = if (preferChinaMirrors()) "https://registry.npmmirror.com" else "https://registry.npmjs.org"
                onProgress(0.76f, "正在 Debian 中安装官方 @deepseek-ai/dsh CLI…")
                val (rc, out) = execForBackend(
                    OfficialBackendId.DSH,
                    "npm config set registry $npmReg && npm install -g @deepseek-ai/dsh@latest --ignore-scripts --no-audit --no-fund",
                    timeoutSec = 240
                ) { ln ->
                    if (ln.isNotBlank()) onProgress(0.86f, "npm: ${ln.take(64)}")
                }
                if (rc != 0 && !File(rootfsDir, "usr/local/bin/dsh").exists()) {
                    return Result.failure(IllegalStateException("安装 @deepseek-ai/dsh 失败 (rc=$rc): ${out.takeLast(220)}"))
                }
                ensureDshWebEs2024Compat()
                onProgress(1.0f, "官方 DeepSeek DSH CLI 已安装就绪")
                Result.success("@deepseek-ai/dsh ready")
            }

            OfficialBackendId.DRAWORK -> Result.success("drawork")
        }
    }

    /**
     * Inject a tiny same-origin ES2024 polyfill (`Promise.withResolvers`, `AbortSignal.any`, etc.)
     * into DSH's static web dist so older Android 8-13 WebViews & MIUI browsers render DSH cleanly
     * under DSH's strict `script-src 'self'` CSP without touching any DSH protocol/auth code.
     */
    fun ensureDshWebEs2024Compat() {
        val candidates = listOf(
            File(rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist"),
            File(rootfsDir, "usr/local/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist"),
            File(rootfsDir, "usr/local/lib/node_modules/@deepseek-ai/dsh-web-frontend/dist")
        )
        for (dist in candidates) {
            val idx = File(dist, "index.html")
            if (!idx.isFile) continue
            runCatching {
                val polyFile = File(dist, "es2024-compat.js")
                polyFile.writeText(DSH_ES2024_COMPAT_JS, Charsets.UTF_8)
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

    private fun resolveFirstNpmTarball(metaUrls: List<String>, wantedVer: String): String? {
        for (u in metaUrls) {
            val resp = PhoneHttp.call(u, maxBytes = 8_000_000L, connectTimeoutMs = 15_000, readTimeoutMs = 25_000)
            if (!resp.ok) continue
            val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: continue
            val verObj = EngineNodeNpmHelpers.extractNpmVersionObject(doc, wantedVer) ?: continue
            val dist = verObj.second["dist"] as? Map<*, *> ?: continue
            val tb = HarnessCore.mapStr(dist, "tarball")
            if (EngineNodeNpmHelpers.isTrustedNpmTarball(tb)) return tb
        }
        return null
    }

    private fun resolveDebianRootfsUrl(): String? {
        val bases = if (preferChinaMirrors()) listOf(TUNA_DEBIAN_BASE, LXC_DEBIAN_BASE) else listOf(LXC_DEBIAN_BASE, TUNA_DEBIAN_BASE)
        for (base in bases) {
            val resp = PhoneHttp.call(base, maxBytes = 256_000L, connectTimeoutMs = 10_000, readTimeoutMs = 15_000)
            if (!resp.ok) continue
            val latest = SNAPSHOT_RX.findAll(resp.text).map { it.value }.distinct().sorted().lastOrNull()
            if (!latest.isNullOrBlank()) return "${base}${latest}/rootfs.tar.xz"
        }
        return null
    }

    private fun downloadStreaming(urlStr: String, dest: File, onProgress: (Long, Long) -> Unit) {
        dest.parentFile?.mkdirs()
        val conn = PhoneHttp.openConnection(urlStr).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Drawork/0.3.3 (Android)")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("Download HTTP $code for $urlStr")
        }
        val total = conn.contentLengthLong
        var done = 0L
        var lastReport = 0L
        BufferedInputStream(conn.inputStream, 65536).use { inp ->
            BufferedOutputStream(FileOutputStream(dest), 65536).use { out ->
                val buf = ByteArray(32768)
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 200L) {
                        lastReport = now
                        onProgress(done, total)
                    }
                }
            }
        }
        conn.disconnect()
        onProgress(done, total)
    }

    /**
     * Pure-JVM streaming POSIX/GNU tar extractor preserving symlinks, hardlinks, and executable mode bits.
     */
    internal fun unpackTarStream(
        tarStream: InputStream,
        destRoot: File,
        stripComponents: Int = 0,
        onFileCount: (Int) -> Unit = {}
    ) {
        val canonicalRoot = destRoot.canonicalPath
        val header = ByteArray(512)
        val scratch = ByteArray(65536)
        var longName: String? = null
        var longLink: String? = null
        var fileCount = 0
        val pendingHardLinks = ArrayList<Pair<File, File>>()

        while (true) {
            if (readFully(tarStream, header) < 512) break
            if (header.all { it == 0.toByte() }) break
            val rawName = parseTarStr(header, 0, 100)
            val mode = parseTarOctal(header, 100, 8).toInt()
            val size = parseTarOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val rawLink = parseTarStr(header, 157, 100)
            val prefix = parseTarStr(header, 345, 155)

            if (typeFlag == 'L' || typeFlag == 'K') {
                val len = size.toInt().coerceIn(0, 16384)
                val b = ByteArray(len)
                readFully(tarStream, b)
                val s = String(b, Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                if (typeFlag == 'L') longName = s else longLink = s
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }
            if (typeFlag == 'x') {
                val len = size.toInt().coerceIn(0, 32768)
                val b = ByteArray(len)
                readFully(tarStream, b)
                val pax = String(b, Charsets.UTF_8)
                var pos = 0
                while (pos < pax.length) {
                    val sp = pax.indexOf(' ', pos)
                    if (sp <= pos) break
                    val recLen = pax.substring(pos, sp).trim().toIntOrNull() ?: break
                    val nextPos = (pos + recLen).coerceAtMost(pax.length)
                    val kv = pax.substring(sp + 1, nextPos).trimEnd('\n', '\r')
                    val eq = kv.indexOf('=')
                    if (eq > 0) {
                        val k = kv.substring(0, eq)
                        val v = kv.substring(eq + 1)
                        if (k == "path" && v.isNotBlank()) longName = v
                        else if (k == "linkpath" && v.isNotBlank()) longLink = v
                    }
                    if (nextPos <= pos) break
                    pos = nextPos
                }
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }

            var fullName = longName?.also { longName = null }
                ?: if (prefix.isNotBlank()) "$prefix/$rawName" else rawName
            val linkTarget = longLink?.also { longLink = null } ?: rawLink

            fullName = fullName.removePrefix("./").trimStart('/')
            if (stripComponents > 0) {
                val parts = fullName.split('/').filter { it.isNotEmpty() }
                if (parts.size <= stripComponents) {
                    if (size > 0L) skipFully(tarStream, size, scratch)
                    val pad = ((512 - (size % 512)) % 512)
                    if (pad > 0) skipFully(tarStream, pad, scratch)
                    continue
                }
                fullName = parts.drop(stripComponents).joinToString("/")
            }

            // Skip /dev/* special device nodes & PAX extended headers
            val skipEntry = fullName.isBlank() ||
                fullName.startsWith("dev/") ||
                typeFlag == 'x' || typeFlag == 'g' || typeFlag == 'c' || typeFlag == 'b' || typeFlag == '6'

            if (skipEntry) {
                if (size > 0L) skipFully(tarStream, size, scratch)
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }

            val outFile = File(destRoot, fullName)
            val safeCheck = runCatching { outFile.parentFile?.canonicalPath }.getOrNull().orEmpty()
            val insideRoot = safeCheck.isEmpty() || safeCheck == canonicalRoot || safeCheck.startsWith(canonicalRoot + File.separator) || outFile.absolutePath.startsWith(destRoot.absolutePath)

            if (insideRoot) {
                when (typeFlag) {
                    '5' -> {
                        if (!isSymlink(outFile)) outFile.mkdirs()
                    }
                    '2' -> {
                        createSymlinkForce(linkTarget, outFile)
                    }
                    '1' -> {
                        val cleanLink = linkTarget.removePrefix("./").trimStart('/')
                        val strippedLink = if (stripComponents > 0) cleanLink.split('/').drop(stripComponents).joinToString("/") else cleanLink
                        val targetFile = File(destRoot, strippedLink)
                        pendingHardLinks += (targetFile to outFile)
                    }
                    '0', '\u0000' -> {
                        outFile.parentFile?.mkdirs()
                        if (isSymlink(outFile)) outFile.delete()
                        FileOutputStream(outFile).use { fos ->
                            var rem = size
                            while (rem > 0L) {
                                val chunk = tarStream.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
                                if (chunk <= 0) break
                                fos.write(scratch, 0, chunk)
                                rem -= chunk
                            }
                        }
                        if ((mode and 0x49) != 0) outFile.setExecutable(true, false)
                        fileCount++
                        onFileCount(fileCount)
                    }
                    else -> {
                        if (size > 0L) skipFully(tarStream, size, scratch)
                    }
                }
            } else if (size > 0L) {
                skipFully(tarStream, size, scratch)
            }
            val pad = ((512 - (size % 512)) % 512)
            if (pad > 0) skipFully(tarStream, pad, scratch)
        }

        for ((target, link) in pendingHardLinks) {
            if (target.isFile) {
                link.parentFile?.mkdirs()
                runCatching { Os.link(target.absolutePath, link.absolutePath) }.onFailure {
                    runCatching { target.copyTo(link, overwrite = true); if (target.canExecute()) link.setExecutable(true, false) }
                }
            }
        }
    }

    private fun readFully(inp: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n <= 0) break
            off += n
        }
        return off
    }

    private fun skipFully(inp: InputStream, bytes: Long, scratch: ByteArray) {
        var rem = bytes
        while (rem > 0L) {
            val n = inp.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
            if (n <= 0) break
            rem -= n
        }
    }

    private fun parseTarStr(hdr: ByteArray, off: Int, len: Int): String {
        var end = off
        val max = (off + len).coerceAtMost(hdr.size)
        while (end < max && hdr[end] != 0.toByte()) end++
        return String(hdr, off, end - off, Charsets.UTF_8).trim()
    }

    private fun parseTarOctal(hdr: ByteArray, off: Int, len: Int): Long {
        val s = parseTarStr(hdr, off, len).trim()
        return if (s.isBlank()) 0L else (s.toLongOrNull(8) ?: 0L)
    }
}

private const val DSH_ES2024_COMPAT_JS = """
(function(){
  if (typeof Promise !== 'undefined' && !Promise.withResolvers) {
    Promise.withResolvers = function() {
      var resolve, reject;
      var promise = new Promise(function(res, rej) { resolve = res; reject = rej; });
      return { promise: promise, resolve: resolve, reject: reject };
    };
  }
  if (typeof AbortSignal !== 'undefined' && !AbortSignal.any) {
    AbortSignal.any = function(signals) {
      var ctrl = new AbortController();
      var list = Array.from(signals || []);
      for (var i = 0; i < list.length; i++) {
        var s = list[i];
        if (!s) continue;
        if (s.aborted) { ctrl.abort(s.reason); return ctrl.signal; }
        (function(sig){
          sig.addEventListener('abort', function(){ if (!ctrl.signal.aborted) ctrl.abort(sig.reason); }, { once: true });
        })(s);
      }
      return ctrl.signal;
    };
  }
  if (typeof AbortSignal !== 'undefined' && !AbortSignal.timeout) {
    AbortSignal.timeout = function(ms) {
      var ctrl = new AbortController();
      setTimeout(function(){ ctrl.abort(new DOMException('TimeoutError', 'TimeoutError')); }, ms);
      return ctrl.signal;
    };
  }
  if (typeof Object.groupBy !== 'function') {
    Object.groupBy = function(items, fn) {
      var out = Object.create(null);
      var idx = 0;
      for (var item of items) { var k = fn(item, idx++); if (!out[k]) out[k] = []; out[k].push(item); }
      return out;
    };
  }
  if (!Array.prototype.toSorted) { Array.prototype.toSorted = function(cmp) { return this.slice().sort(cmp); }; }
  if (!Array.prototype.toReversed) { Array.prototype.toReversed = function() { return this.slice().reverse(); }; }
  if (!Array.prototype.findLast) { Array.prototype.findLast = function(fn, t) { for (var i = this.length - 1; i >= 0; i--) { if (fn.call(t, this[i], i, this)) return this[i]; } }; }
  if (!Array.prototype.findLastIndex) { Array.prototype.findLastIndex = function(fn, t) { for (var i = this.length - 1; i >= 0; i--) { if (fn.call(t, this[i], i, this)) return i; } return -1; }; }
  if (typeof Set !== 'undefined' && !Set.prototype.union) {
    Set.prototype.union = function(o) { var r = new Set(this); o.forEach(function(v){ r.add(v); }); return r; };
  }
  if (typeof window !== 'undefined' && window.DraBridge && typeof window.DraBridge.openPopupUrl === 'function') {
    var __draOrigOpen = window.open ? window.open.bind(window) : null;
    var __draDispatchPopup = function(u) {
      var s = u == null ? '' : String(u).trim();
      if (!s || s === 'about:blank') return;
      try { window.DraBridge.openPopupUrl(s); } catch (e) { if (__draOrigOpen) __draOrigOpen(s, '_blank'); }
    };
    window.open = function(url, target, features) {
      var u = url == null ? '' : String(url).trim();
      var proxy = {
        closed: false,
        opener: null,
        focus: function() {},
        close: function() { this.closed = true; },
        location: {
          _href: u,
          get href() { return this._href; },
          set href(v) { this._href = String(v || ''); __draDispatchPopup(this._href); },
          replace: function(v) { this._href = String(v || ''); __draDispatchPopup(this._href); },
          assign: function(v) { this._href = String(v || ''); __draDispatchPopup(this._href); }
        }
      };
      if (u && u !== 'about:blank') {
        __draDispatchPopup(u);
      }
      return proxy;
    };
  }
})();
"""
