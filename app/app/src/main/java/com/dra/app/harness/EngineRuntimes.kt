package com.dra.app.harness

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.caoccao.javet.interop.NodeRuntime
import com.caoccao.javet.interop.V8Host
import com.caoccao.javet.interop.V8Runtime
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import top.blmmq.drawork.phone.Pyx
import top.blmmq.drawork.phone.selftestExtras
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates all embedded local runtimes on Android:
 * 1. CPython 3.13 (`top.blmmq.drawork.phone.Pyx`)
 * 2. Node.js v26 (`com.caoccao.javet:javet-node-android`)
 * 3. JGit (`org.eclipse.jgit`)
 * 4. `/system/bin/sh` + persistent background Jobs (`job_start`/`job_list`/`job_output`/`job_kill`)
 * 5. Whitelisted npm library installer (`install_tool` / `remove_tool`)
 */

class EngineRuntimes(internal val ctx: Context, internal val ws: WorkspaceManager) {

    data class DeviceProfile(
        val manufacturer: String,
        val model: String,
        val brand: String,
        val androidRelease: String,
        val sdkInt: Int,
        val abi: String,
        val is64Bit: Boolean,
        val cpuCores: Int,
        val totalRamMb: Long,
        val availRamMb: Long,
        val storageMode: String,
        val availableBinaries: Map<String, Boolean>
    )

    data class AdaptiveEnvProfile(
        val tier: String, // "high" | "balanced" | "compact"
        val recommendedConcurrency: Int,
        val shellTimeoutMs: Long,
        val scriptTimeoutMs: Long,
        val networkTimeoutMs: Long,
        val toolTimeoutMs: Long,
        val preferBuiltinTools: Boolean,
        val summary: String
    )

    companion object {
        const val PY_BRIDGE_SO = "libdraworkpy.so"
        const val PY_LIB_SO = "libpython3.13.so"
        const val NODE_SO = "libjavet-node-android.v.6.0.2.so"
        const val ASSET_STDLIB = "python/stdlib.zip"
        const val ASSET_INSTALL_JS = "node/drawork-install.js"

        @Volatile var activeShellTimeoutMs: Long = 20_000L
        @Volatile var activeScriptTimeoutMs: Long = 35_000L
        @Volatile var activeNetworkTimeoutMs: Long = 30_000L
        @Volatile var activeToolTimeoutMs: Long = 60_000L

        fun computeAdaptiveEnvProfile(device: DeviceProfile): AdaptiveEnvProfile {
            val ram = device.totalRamMb
            val cores = device.cpuCores.coerceAtLeast(1)
            val tier = when {
                !device.is64Bit || (ram in 1L..3600L) || cores <= 4 -> "compact"
                ram >= 9500L && cores >= 8 -> "high"
                else -> "balanced"
            }
            val concurrency = when (tier) {
                "high" -> 5
                "balanced" -> 3
                else -> 2
            }
            val shellMs = when (tier) {
                "high" -> 25_000L
                "balanced" -> 20_000L
                else -> 15_000L
            }
            val scriptMs = when (tier) {
                "high" -> 45_000L
                "balanced" -> 35_000L
                else -> 25_000L
            }
            val netMs = when (tier) {
                "high" -> 30_000L
                "balanced" -> 28_000L
                else -> 22_000L
            }
            val toolMs = when (tier) {
                "high" -> 75_000L
                "balanced" -> 60_000L
                else -> 45_000L
            }
            val preferBuiltin = device.availableBinaries["curl"] != true || device.availableBinaries["toybox"] != true
            val zh = com.dra.app.ui.S.lang() != "en"
            val ramTxt = if (ram > 0) "${(ram / 1024.0).let { "%.1f".format(it) }}GB" else (if (zh) "未知内存" else "Unknown RAM")
            val summary = if (zh) {
                "${device.manufacturer} ${device.model} · Android ${device.androidRelease} · ${cores}核 / $ramTxt → 推荐 ${tier.uppercase()} 档 (并发=$concurrency, Shell=${shellMs / 1000}s, 脚本=${scriptMs / 1000}s)"
            } else {
                "${device.manufacturer} ${device.model} · Android ${device.androidRelease} · ${cores} cores / $ramTxt → ${tier.uppercase()} preset (Conc=$concurrency, Shell=${shellMs / 1000}s, Script=${scriptMs / 1000}s)"
            }
            return AdaptiveEnvProfile(tier, concurrency, shellMs, scriptMs, netMs, toolMs, preferBuiltin, summary)
        }

        fun applyAdaptiveEnv(profile: AdaptiveEnvProfile) {
            activeShellTimeoutMs = profile.shellTimeoutMs
            activeScriptTimeoutMs = profile.scriptTimeoutMs
            activeNetworkTimeoutMs = profile.networkTimeoutMs
            activeToolTimeoutMs = profile.toolTimeoutMs
        }

        internal fun javaShortVersion(): String {
            val raw = System.getProperty("java.specification.version") ?: System.getProperty("java.version") ?: ""
            return if (raw.isBlank() || raw == "0.9") "17 (Android ART)" else raw
        }

        internal fun javaVersionSummary(): String {
            val jvmName = System.getProperty("java.vm.name") ?: "ART JVM"
            val jvmVer = System.getProperty("java.vm.version") ?: ""
            val specVer = javaShortVersion()
            val vendor = System.getProperty("java.vendor") ?: "Android"
            return "java version \"$specVer\" ($vendor)\n$jvmName (build $jvmVer, embedded JVM runtime)"
        }

        internal fun parseShellTokens(raw: String): List<String> = EngineGitShell.parseShellTokens(raw)
        internal fun executeGitOp(dir: File, sub: String, args: Map<String, Any?> = emptyMap()): ToolOutput = EngineGitShell.executeGitOp(dir, sub, args)
        internal fun handleSingleBuiltinTokens(tokens: List<String>, dir: File): ToolOutput? = EngineGitShell.handleSingleBuiltinTokens(tokens, dir)
        internal fun runBuiltinShellOrProcess(
            cmd: String,
            rootDir: File,
            timeoutMs: Long = activeShellTimeoutMs,
            pyInlineExec: ((String) -> ToolOutput)? = null,
            jsInlineExec: ((String) -> ToolOutput)? = null,
            fullAccess: Boolean = SandboxPolicy.isCurrentThreadFullAccess()
        ): ToolOutput = EngineGitShell.runBuiltinShellOrProcess(cmd, rootDir, timeoutMs, pyInlineExec, jsInlineExec, fullAccess)
        internal fun checkShellSandbox(cmd: String, fullAccess: Boolean = SandboxPolicy.isCurrentThreadFullAccess(), workspaceRoot: File? = null): String? =
            EngineGitShell.checkShellSandbox(cmd, fullAccess, workspaceRoot)
        internal fun execSystemShell(
            cmd: String,
            dir: File,
            timeoutMs: Long = activeShellTimeoutMs,
            fullAccess: Boolean = SandboxPolicy.isCurrentThreadFullAccess()
        ): ToolOutput = EngineGitShell.execSystemShell(cmd, dir, timeoutMs, fullAccess)
        internal fun buildWrappedJsScript(code: String, modsDir: String, wsPath: String, textArg: String, rowsArg: Any?): String = EngineNodeNpmHelpers.buildWrappedJsScript(code, modsDir, wsPath, textArg, rowsArg)
        fun inspectGitRepo(dir: File, commitLimit: Int = 20): GitRepoSnapshot = EngineGitShell.inspectGitRepo(dir, commitLimit)
        val NPM_TARBALL_PREFIXES: List<String> get() = EngineNodeNpmHelpers.NPM_TARBALL_PREFIXES
        fun isTrustedNpmTarball(url: String): Boolean = EngineNodeNpmHelpers.isTrustedNpmTarball(url)
        fun buildDraInstallExecJs(scriptPath: String, jobJson: String): String = EngineNodeNpmHelpers.buildDraInstallExecJs(scriptPath, jobJson)
        fun resolveNpmMetaUrls(pkgName: String, wantVer: String = "", preferMirror: Boolean = true): List<String> = EngineNodeNpmHelpers.resolveNpmMetaUrls(pkgName, wantVer, preferMirror)
        fun extractNpmVersionObject(doc: Map<*, *>, wantVer: String = ""): Pair<String, Map<*, *>>? = EngineNodeNpmHelpers.extractNpmVersionObject(doc, wantVer)
        fun initGitRepo(dir: File): ToolOutput = EngineGitShell.initGitRepo(dir)
        fun commitGitRepo(dir: File, message: String): ToolOutput = EngineGitShell.commitGitRepo(dir, message)
        fun checkoutGitBranch(dir: File, branch: String, create: Boolean = false): ToolOutput = EngineGitShell.checkoutGitBranch(dir, branch, create)
    }

    private fun libDir(): File = File(ctx.applicationInfo.nativeLibraryDir)
    private fun findLib(name: String): File? {
        val d = libDir()
        val f = File(d, name)
        if (f.isFile) return f
        return d.listFiles()?.firstOrNull { it.name.contains(name.removeSuffix(".so")) }
    }

    fun is64Bit(): Boolean {
        val a = (System.getProperty("os.arch") ?: "").lowercase()
        return a.contains("aarch64") || a.contains("arm64") || a.contains("x86_64") || a.contains("amd64") ||
            Build.SUPPORTED_64_BIT_ABIS?.isNotEmpty() == true
    }

    // ── Python 3.13 (Single-GIL-safe 4MB-stack executor — never double-init native CPython) ──
    @Volatile private var pyCached: Pyx? = null
    @Volatile private var pyFailed = false
    @Volatile private var pyBusyStuck = false
    @Volatile private var pyWorkerThread: Thread? = null
    @Volatile private var pyPool: ExecutorService = newPyExecutor()

    private fun newPyExecutor(): ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "drawork-py-${System.nanoTime()}", 4L * 1024 * 1024).apply { isDaemon = true }
    }

    @Synchronized
    private fun handlePyTimeoutOrInterrupt() {
        // NEVER spawn a second OS thread calling `nativeInit` while the original thread still holds CPython's GIL
        // (doing so triggers native SIGSEGV / GIL corruption inside libpython3.13.so).
        val t = pyWorkerThread
        if (t != null && t.isAlive) {
            t.interrupt()
            runCatching { t.join(350L) }
            if (t.isAlive) {
                pyBusyStuck = true
                return
            }
        }
        pyBusyStuck = false
    }

    private fun stdlibZipFile(): File? {
        val out = File(ctx.filesDir, "python/stdlib.zip")
        return try {
            val want = ctx.assets.open(ASSET_STDLIB).use { it.available().toLong() }
            if (out.isFile && (want <= 0L || out.length() == want)) return out
            out.parentFile?.mkdirs()
            ctx.assets.open(ASSET_STDLIB).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            if (out.isFile && out.length() > 0L) out else null
        } catch (_: Exception) { null }
    }

    @Synchronized
    private fun ensurePy(): Pyx? {
        pyCached?.let { return it }
        if (pyFailed || !Pyx.supported()) return null
        val bridge = findLib(PY_BRIDGE_SO)
        val cpy = findLib(PY_LIB_SO)
        val zip = stdlibZipFile()
        if (bridge == null || cpy == null || zip == null) { pyFailed = true; return null }
        val dir = File(ctx.filesDir, "python/stdlib").apply { Pyx.unpackStdlibDir(zip, this) }
        val p = Pyx(bridge, cpy, zip, libDir(), "drawork-phone", dir.absolutePath)
        return if (p.start()) {
            // Android PackageManager only extracts lib*.so from jniLibs into nativeLibraryDir;
            // C-extension modules are packaged as libpyext_<name>.cpython-313-*.so so we register a finder for them.
            val libPath = pyStr(libDir().absolutePath)
            p.exec(
                """
                import os, sys, importlib.machinery, importlib.util
                _dw_lib = $libPath
                _dw_exts = {}
                for _fn in os.listdir(_dw_lib):
                    if _fn.startswith('libpyext_') and '.cpython-' in _fn and _fn.endswith('.so'):
                        _mod = _fn[len('libpyext_'):_fn.index('.cpython-')]
                        _dw_exts[_mod] = os.path.join(_dw_lib, _fn)
                class _DraworkExtFinder:
                    @classmethod
                    def find_spec(cls, fullname, path=None, target=None):
                        so = _dw_exts.get(fullname)
                        if not so:
                            return None
                        return importlib.util.spec_from_file_location(
                            fullname, so, loader=importlib.machinery.ExtensionFileLoader(fullname, so)
                        )
                if _DraworkExtFinder not in sys.meta_path:
                    sys.meta_path.append(_DraworkExtFinder)
                """.trimIndent() + "\n"
            )
            pyCached = p; p
        } else { pyFailed = true; null }
    }

    fun pythonAvailableShallow(): Boolean =
        Pyx.supported() && findLib(PY_BRIDGE_SO) != null && findLib(PY_LIB_SO) != null &&
            runCatching { ctx.assets.open(ASSET_STDLIB).use { it.available() > 0 } }.getOrDefault(false)

    private fun pyStr(raw: String): String {
        val sb = StringBuilder("'")
        for (c in raw) when (c) {
            '\\' -> sb.append("\\\\")
            '\'' -> sb.append("\\'")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c.code < 0x20 || c.code == 0x7f) sb.append("\\x%02x".format(c.code)) else sb.append(c)
        }
        sb.append('\'')
        return sb.toString()
    }

    fun runPython(args: Map<String, Any?>): ToolOutput {
        val code = HarnessCore.mapStr(args, "code")
        if (code.isBlank()) return ToolOutput(false, "run_python empty code", "Error: 'code' is required.")
        val tablePath = HarnessCore.mapStr(args, "path")
        val rawRowsJson = if (tablePath.isNotBlank()) {
            val n = ws.nodeFor(tablePath)
            val txt = n?.text() ?: "[]"
            if (tablePath.endsWith(".json", true)) txt
            else JsonCodec.write(EngineFs.parseCsvRows(txt))
        } else {
            args["rows"]?.let { JsonCodec.write(it) } ?: "[]"
        }
        val textArg = HarnessCore.mapStr(args, "text")
        ws.pullSafToMirrorIfNeeded()
        val t0 = System.currentTimeMillis()
        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val activePath = wsDir.absolutePath
        val beforeSnap = snapshotDirForChangeTracking(wsDir)
        val script = buildString {
            append("import json, os\n")
            append("_dra_ns = {\n")
            append("  'json': json, 'os': os,\n")
            append("  'rows': json.loads(").append(pyStr(rawRowsJson)).append("),\n")
            append("  'text': ").append(pyStr(textArg)).append(",\n")
            append("  'ws_dir': ").append(pyStr(activePath)).append(",\n")
            append("}\n")
            append("os.chdir(_dra_ns['ws_dir'])\n")
            append("exec(").append(pyStr(code.trimEnd())).append(", _dra_ns)\n")
            append("if 'result' in _dra_ns: print(json.dumps(_dra_ns['result'], ensure_ascii=False, default=str))\n")
        }
        return try {
            if (pyBusyStuck) {
                val stuckThread = pyWorkerThread
                if (stuckThread == null || !stuckThread.isAlive) {
                    pyBusyStuck = false
                } else {
                    return ToolOutput(
                        false,
                        "run_python busy (previous script still unwinding)",
                        "ERROR: Embedded CPython is still finishing a timed-out script on its single GIL thread. Use `run_js` or `shell`, or retry once the prior script exits."
                    )
                }
            }
            val timeoutMs = activeScriptTimeoutMs.coerceIn(5_000L, 180_000L)
            val fut = pyPool.submit(Callable<String> {
                pyWorkerThread = Thread.currentThread()
                try {
                    val py = ensurePy() ?: return@Callable "ERROR: CPython 3.13 failed to start."
                    py.exec(script)
                } finally {
                    pyBusyStuck = false
                    pyWorkerThread = null
                }
            })
            val out = try {
                fut.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                fut.cancel(true)
                handlePyTimeoutOrInterrupt()
                recordTrackedDirMutations(wsDir, beforeSnap, t0)
                return ToolOutput(false, "run_python timeout (${timeoutMs / 1000}s)", "Python execution timed out after ${timeoutMs / 1000}s.")
            }
            recordTrackedDirMutations(wsDir, beforeSnap, t0)
            ws.syncMirrorToSafSince(t0)
            val mirrored = ws.syncDeliverablesToPublicSince(t0)
            if (out.startsWith("ERROR:")) ToolOutput(false, "run_python error", out)
            else {
                val baseBody = out.ifBlank { "(no output)" }
                val suffix = if (mirrored.isNotEmpty()) "\n[已同步公开下载目录: ${mirrored.joinToString(", ")}]" else ""
                ToolOutput(true, "run_python finished", "$baseBody$suffix")
            }
        } catch (e: InterruptedException) {
            handlePyTimeoutOrInterrupt()
            ToolOutput(false, "run_python interrupted", "Python execution interrupted.")
        } catch (e: Exception) {
            ToolOutput(false, "run_python failed", "ERROR: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    internal fun snapshotDirForChangeTracking(root: File): Map<String, Pair<Long, String?>> {
        val snap = LinkedHashMap<String, Pair<Long, String?>>()
        val skip = setOf(".git", ".drawork", "node_modules", "__pycache__", "build", "checkpoints")
        var totalBytesRead = 0L
        var filesRead = 0
        val maxTotalBytes = 4L * 1024L * 1024L // 4 MB safety cap (prevents 200 MB RAM OOM spikes)
        val maxFileBytes = 64L * 1024L
        val maxTextFiles = 60
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 4 || snap.size >= 200) return
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.name in skip || f.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) walk(f, rel, depth + 1)
                else if (f.isFile) {
                    val len = f.length()
                    val txt = if (len <= maxFileBytes && filesRead < maxTextFiles && totalBytesRead + len <= maxTotalBytes) {
                        runCatching { f.readText(Charsets.UTF_8) }.getOrNull()?.also {
                            totalBytesRead += len
                            filesRead++
                        }
                    } else null
                    snap[rel] = f.lastModified() to txt
                }
            }
        }
        if (root.isDirectory) walk(root, "", 0)
        return snap
    }

    internal fun recordTrackedDirMutations(root: File, before: Map<String, Pair<Long, String?>>, sinceMs: Long) {
        val after = snapshotDirForChangeTracking(root)
        for ((rel, pair) in after) {
            val prev = before[rel]
            if (prev == null || pair.first >= sinceMs - 1_000L || prev.second != pair.second) {
                ws.recordChange(ws.nodeFor(rel)?.label ?: rel, prev?.second, pair.second)
            }
        }
        for ((rel, prev) in before) {
            if (rel !in after) {
                ws.recordChange(ws.nodeFor(rel)?.label ?: rel, prev.second, null)
            }
        }
    }

    // ── Node.js (Javet v6.0.2 single-thread isolate) ──────────────────────────
    internal fun findLibInternal(name: String): File? = findLib(name)
    @Volatile internal var v8Rt: V8Runtime? = null
    @Volatile internal var nodeStarted: Boolean = false
    @Volatile internal var nodePool: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "drawork-node", 4L * 1024 * 1024).apply { isDaemon = true }
    }

    fun nodeAvailableShallow(): Boolean = nodeAvailableShallowImpl()
    fun runJsEval(code: String): String = runJsEvalImpl(code)
    fun runJs(args: Map<String, Any?>): ToolOutput = runJsImpl(args)
    fun toolsRoot(): File = toolsRootImpl()
    fun nodeModulesDir(): File = nodeModulesDirImpl()
    fun listInstalledPackages(): List<Map<String, Any?>> = listInstalledPackagesImpl()
    fun installTool(args: Map<String, Any?>): ToolOutput = installToolImpl(args)
    fun installTool(args: Map<String, Any?>, onProgress: (stage: String, frac: Float, msg: String) -> Unit): ToolOutput = installToolImpl(args, onProgress)
    fun isValidNpmPkgName(pkg: String): Boolean = isValidNpmPkgNameImpl(pkg)
    fun removeTool(args: Map<String, Any?>): ToolOutput = removeToolImpl(args)

    data class GitCommitInfo(
        val sha: String,
        val message: String,
        val author: String,
        val timeMs: Long
    )

    data class GitRepoSnapshot(
        val isRepo: Boolean,
        val repoPath: String,
        val branch: String = "",
        val branches: List<String> = emptyList(),
        val added: List<String> = emptyList(),
        val modified: List<String> = emptyList(),
        val untracked: List<String> = emptyList(),
        val removed: List<String> = emptyList(),
        val commits: List<GitCommitInfo> = emptyList(),
        val diffText: String = "",
        val error: String = ""
    ) {
        val dirtyCount: Int get() = added.size + modified.size + untracked.size + removed.size
    }

    fun inspectGitRepo(dir: File, commitLimit: Int = 20): GitRepoSnapshot =
        Companion.inspectGitRepo(dir, commitLimit)

    fun initGitRepo(dir: File): ToolOutput = Companion.initGitRepo(dir)

    fun commitGitRepo(dir: File, message: String): ToolOutput = Companion.commitGitRepo(dir, message)

    fun checkoutGitBranch(dir: File, branch: String, create: Boolean = false): ToolOutput =
        Companion.checkoutGitBranch(dir, branch, create)

    fun runGit(sub: String, args: Map<String, Any?>): ToolOutput {
        ws.pullSafToMirrorIfNeeded()
        val t0 = System.currentTimeMillis()
        return executeGitOp(ws.activeDir(), sub, args).also { ws.syncMirrorToSafSince(t0) }
    }

    // ── Shell + Background Job Registry ───────────────────────────────────────
    data class BgJob(
        val id: String,
        val cmd: String,
        val startedAt: Long,
        @Volatile var finishedAt: Long = 0L,
        @Volatile var exitCode: Int? = null,
        @Volatile var status: String = "running", // running, done, failed, killed
        val output: StringBuilder = StringBuilder(),
        @Volatile var proc: Process? = null,
        val sessionId: String = "main"
    )

    private val jobs = ConcurrentHashMap<String, BgJob>()
    private val jobSeq = AtomicLong(1L)

    fun runShell(args: Map<String, Any?>): ToolOutput {
        val cmd = HarnessCore.mapStr(args, "cmd").ifEmpty { HarnessCore.mapStr(args, "command") }
        if (cmd.isBlank()) return ToolOutput(false, "shell empty command", "Error: 'cmd' is required.")
        ws.pullSafToMirrorIfNeeded()
        val t0 = System.currentTimeMillis()
        val timeoutSec = HarnessCore.mapInt(args, "timeout_sec", 0)
        val timeoutMs = if (timeoutSec > 0) (timeoutSec * 1000L).coerceIn(2_000L, 120_000L) else activeShellTimeoutMs
        val fullAccess = SandboxPolicy.isCurrentThreadFullAccess()
        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val beforeSnap = snapshotDirForChangeTracking(wsDir)
        return runBuiltinShellOrProcess(
            cmd = cmd,
            rootDir = wsDir,
            timeoutMs = timeoutMs,
            pyInlineExec = { code -> runPython(mapOf("code" to code)) },
            jsInlineExec = { code -> runJs(mapOf("code" to code)) },
            fullAccess = fullAccess
        ).also { _ ->
            recordTrackedDirMutations(wsDir, beforeSnap, t0)
            ws.syncMirrorToSafSince(t0)
            ws.syncDeliverablesToPublicSince(t0)
        }
    }

    fun startJob(args: Map<String, Any?>, sessionId: String = ws.currentSessionScope()): ToolOutput {
        val cmd = HarnessCore.mapStr(args, "cmd").ifEmpty { HarnessCore.mapStr(args, "command") }
        if (cmd.isBlank()) return ToolOutput(false, "job_start empty command", "Error: 'cmd' is required.")
        val workDir = ws.activeDir()
        checkShellSandbox(cmd, SandboxPolicy.isCurrentThreadFullAccess(), workDir)?.let {
            return ToolOutput(false, "job_start sandbox blocked", it)
        }
        val id = "job_${jobSeq.getAndIncrement()}"
        val job = BgJob(id, cmd, System.currentTimeMillis(), sessionId = sessionId)
        jobs[id] = job
        Thread {
            try {
                val pb = ProcessBuilder("/system/bin/sh", "-c", cmd).apply {
                    directory(workDir)
                    redirectErrorStream(true)
                    SandboxPolicy.sanitizeEnv(environment())
                }
                val p = pb.start()
                runCatching { p.outputStream.close() }
                job.proc = p
                if (job.status == "killed") {
                    LinuxContainerArchives.killProcessTree(p)
                    return@Thread
                }
                val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
                val watchdog = Thread({
                    try {
                        if (!p.waitFor(10, TimeUnit.MINUTES)) {
                            timedOut.set(true)
                            synchronized(job.output) { job.output.append("\n[timeout after 10m]\n") }
                            LinuxContainerArchives.killProcessTree(p)
                        }
                    } catch (_: InterruptedException) {
                        // process finished before timeout
                    }
                }, "dra-job-wd-$id").apply { isDaemon = true; start() }
                try {
                    p.inputStream.bufferedReader().use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            synchronized(job.output) {
                                if (job.output.length < 500_000) job.output.append(line).append('\n')
                            }
                        }
                    }
                    p.waitFor(5, TimeUnit.SECONDS)
                } finally {
                    watchdog.interrupt()
                }
                if (timedOut.get()) {
                    job.finishedAt = System.currentTimeMillis()
                    if (job.status == "running") job.status = "failed"
                    return@Thread
                }
                val rc = runCatching { p.exitValue() }.getOrDefault(-1)
                job.exitCode = rc
                job.finishedAt = System.currentTimeMillis()
                if (job.status == "running") job.status = if (rc == 0) "done" else "failed"
            } catch (e: Exception) {
                synchronized(job.output) { job.output.append("\n[error] ${e.message}") }
                job.finishedAt = System.currentTimeMillis()
                if (job.status == "running") job.status = "failed"
            }
        }.apply { isDaemon = true; start() }
        return ToolOutput(true, "started background job $id", JsonCodec.write(mapOf("id" to id, "cmd" to cmd, "status" to "running")))
    }

    fun listJobs(sessionId: String = ""): List<BgJob> = jobs.values
        .filter { sessionId.isBlank() || it.sessionId == sessionId }
        .sortedByDescending { it.startedAt }

    fun jobListTool(sessionId: String = ""): ToolOutput {
        val list = listJobs(sessionId)
        if (list.isEmpty()) return ToolOutput(true, "job_list (none)", "No background jobs in this session.")
        val text = list.joinToString("\n") { "${it.id} [${it.status}] exit=${it.exitCode ?: "-"} | ${it.cmd}" }
        return ToolOutput(true, "job_list (${list.size})", text)
    }

    fun jobOutputTool(args: Map<String, Any?>, sessionId: String = ""): ToolOutput {
        val id = HarnessCore.mapStr(args, "id")
        val job = jobs[id] ?: return ToolOutput(false, "job_output missing", "Job not found: $id")
        if (sessionId.isNotBlank() && job.sessionId != sessionId) {
            return ToolOutput(false, "job_output denied", "DENY: Job '$id' belongs to another session.")
        }
        val text = synchronized(job.output) { job.output.toString() }
        return ToolOutput(true, "job_output $id (${job.status})", "status=${job.status} exit=${job.exitCode}\n$text")
    }

    fun jobKillTool(args: Map<String, Any?>, sessionId: String = ""): ToolOutput {
        val id = HarnessCore.mapStr(args, "id")
        val job = jobs[id] ?: return ToolOutput(false, "job_kill missing", "Job not found: $id")
        if (sessionId.isNotBlank() && job.sessionId != sessionId) {
            return ToolOutput(false, "job_kill denied", "DENY: Job '$id' belongs to another session.")
        }
        job.status = "killed"
        job.finishedAt = System.currentTimeMillis()
        runCatching { job.proc?.let { LinuxContainerArchives.killProcessTree(it) } }
        return ToolOutput(true, "killed $id", "Stopped background job $id.")
    }

    // ── Whitelisted NPM package installer (`install_tool` / `remove_tool`) ────

    data class DiagReport(
        val abi: String,
        val is64Bit: Boolean,
        val pythonReady: Boolean,
        val pythonVersion: String,
        val pythonDetails: Map<String, String>,
        val nodeReady: Boolean,
        val nodeVersion: String,
        val nodeDetails: Map<String, String>,
        val jgitReady: Boolean,
        val shellReady: Boolean,
        val shellOutput: String,
        val device: DeviceProfile? = null,
        val recommendedEnv: AdaptiveEnvProfile? = null
    )

    fun probeDeviceProfile(): DeviceProfile {
        val am = runCatching { ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
        val memInfo = ActivityManager.MemoryInfo()
        val hasMem = runCatching { am?.getMemoryInfo(memInfo); memInfo.totalMem > 0L }.getOrDefault(false)
        val totalRamMb = if (hasMem) memInfo.totalMem / (1024L * 1024L) else 0L
        val availRamMb = if (hasMem) memInfo.availMem / (1024L * 1024L) else 0L
        val bins = listOf("sh", "toybox", "curl", "tar", "sqlite3").associateWith { bin ->
            File("/system/bin/$bin").isFile || File("/system/xbin/$bin").isFile ||
                runCatching { execSystemShell("command -v $bin >/dev/null 2>&1", ctx.filesDir, 3_000L).ok }.getOrDefault(false)
        }
        val activeInfo = runCatching { ws.activeInfo() }.getOrNull()
        val zh = com.dra.app.ui.S.lang() != "en"
        val storageMode = if (activeInfo?.safUri?.isNotBlank() == true) {
            if (zh) "SAF 外部目录" else "SAF External Dir"
        } else {
            if (zh) "App 私有工作区" else "App Private Workspace"
        }
        return DeviceProfile(
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" },
            model = Build.MODEL.orEmpty().ifBlank { "Device" },
            brand = Build.BRAND.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            abi = System.getProperty("os.arch") ?: Build.SUPPORTED_ABIS?.firstOrNull().orEmpty(),
            is64Bit = is64Bit(),
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            totalRamMb = totalRamMb,
            availRamMb = availRamMb,
            storageMode = storageMode,
            availableBinaries = bins
        )
    }

    fun runLiveSelfCheck(): DiagReport {
        val device = probeDeviceProfile()
        val envRec = computeAdaptiveEnvProfile(device)

        // Run CPython init + version + selftestExtras strictly on pyPool (same OS thread owns the GIL).
        val (pyOk, pyVer, pyMap) = runCatching {
            pyPool.submit(Callable<Triple<Boolean, String, Map<String, String>>> {
                val py = ensurePy()
                if (py == null) {
                    Triple(false, "", mapOf("error" to "python unavailable"))
                } else {
                    val ver = py.version()
                    val map = runCatching { py.selftestExtras() }.getOrElse { mapOf("error" to (it.message ?: "selftest failed")) }
                    Triple(true, ver, map)
                }
            }).get(20_000L, TimeUnit.MILLISECONDS)
        }.getOrElse { Triple(false, "", mapOf("error" to (it.message ?: "pyPool error"))) }

        val nodeOk = ensureNode()
        val nodeVer = if (nodeOk) runJsEval("process.versions.node") else ""
        val nodeMap = if (nodeOk) mapOf(
            "node" to nodeVer,
            "v8" to runJsEval("process.versions.v8"),
            "typeof_require" to runJsEval("typeof require"),
            "code_gen" to runJsEval("new Function('return 40+2')()"),
            "1+1" to runJsEval("1+1")
        ) else mapOf("error" to "Javet Node unavailable")

        val gitOk = runCatching {
            val tmp = File(ws.activeDir(), ".git_probe_check")
            tmp.mkdirs()
            Git.init().setDirectory(tmp).call().close()
            tmp.deleteRecursively()
            true
        }.getOrDefault(false)

        val shRes = runShell(mapOf("cmd" to "uname -m && toybox --version"))
        return DiagReport(
            abi = device.abi,
            is64Bit = device.is64Bit,
            pythonReady = pyOk,
            pythonVersion = pyVer,
            pythonDetails = pyMap,
            nodeReady = nodeOk,
            nodeVersion = nodeVer,
            nodeDetails = nodeMap,
            jgitReady = gitOk,
            shellReady = shRes.ok,
            shellOutput = shRes.body,
            device = device,
            recommendedEnv = envRec
        )
    }
}
