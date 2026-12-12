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
class EngineRuntimes(private val ctx: Context, private val ws: WorkspaceManager) {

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
            val ramTxt = if (ram > 0) "${(ram / 1024.0).let { "%.1f".format(it) }}GB" else "未知内存"
            val summary = "${device.manufacturer} ${device.model} · Android ${device.androidRelease} · ${cores}核 / $ramTxt → 推荐 ${tier.uppercase()} 档 (并发=$concurrency, Shell=${shellMs / 1000}s, 脚本=${scriptMs / 1000}s)"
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

        internal fun parseShellTokens(raw: String): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var quote: Char? = null
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                when {
                    quote != null -> {
                        if (c == '\\' && quote == '"' && i + 1 < raw.length) {
                            cur.append(raw[i + 1])
                            i += 2
                            continue
                        } else if (c == quote) {
                            quote = null
                        } else {
                            cur.append(c)
                        }
                    }
                    c == '\'' || c == '"' -> quote = c
                    c == '\\' && i + 1 < raw.length -> {
                        cur.append(raw[i + 1])
                        i += 2
                        continue
                    }
                    c.isWhitespace() -> {
                        if (cur.isNotEmpty()) {
                            out.add(cur.toString())
                            cur.clear()
                        }
                    }
                    else -> cur.append(c)
                }
                i++
            }
            if (cur.isNotEmpty()) out.add(cur.toString())
            return out
        }

        private val SAFE_REDIRECT_OR_FALLBACK = Regex("""\s*(?:\|\|\s*true|2>&1|1>&2|2>/dev/null|>/dev/null)+\s*""")

        private data class CmdSegment(val text: String, val stopOnFail: Boolean)

        private fun splitSimpleChainedCmds(raw: String): List<CmdSegment>? {
            // Reject pipes, subshells, input redirects, or real file output redirects (allow 2>&1 / /dev/null)
            val cleanedProbe = raw.replace("2>&1", "").replace("1>&2", "").replace("2>/dev/null", "").replace(">/dev/null", "").replace("|| true", "")
            var quote: Char? = null
            for (ch in cleanedProbe) {
                if (quote != null) {
                    if (ch == quote) quote = null
                    continue
                }
                if (ch == '\'' || ch == '"') quote = ch
                else if (ch == '|' || ch == '>' || ch == '<' || ch == '`') return null
            }
            if (cleanedProbe.contains("$(")) return null
            val parts = ArrayList<CmdSegment>()
            val cur = StringBuilder()
            var q: Char? = null
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (q != null) {
                    cur.append(ch)
                    if (ch == q) q = null
                    i++
                } else if (ch == '\'' || ch == '"') {
                    q = ch
                    cur.append(ch)
                    i++
                } else if (ch == ';' || ch == '\n') {
                    cur.toString().trim().takeIf { it.isNotEmpty() }?.let { parts.add(CmdSegment(it, false)) }
                    cur.clear()
                    i++
                } else if (ch == '&' && i + 1 < raw.length && raw[i + 1] == '&') {
                    cur.toString().trim().takeIf { it.isNotEmpty() }?.let { parts.add(CmdSegment(it, true)) }
                    cur.clear()
                    i += 2
                } else {
                    cur.append(ch)
                    i++
                }
            }
            cur.toString().trim().takeIf { it.isNotEmpty() }?.let { parts.add(CmdSegment(it, false)) }
            return if (parts.isEmpty()) null else parts
        }

        private fun stripSafeSuffixes(seg: String): String =
            seg.replace(SAFE_REDIRECT_OR_FALLBACK, " ").trim()

        private fun openOrInitGit(dir: File): Git =
            if (File(dir, ".git").isDirectory) Git.open(dir) else Git.init().setDirectory(dir).call()

        internal fun executeGitOp(dir: File, sub: String, args: Map<String, Any?> = emptyMap()): ToolOutput {
            return try {
                when (sub) {
                    "git_status" -> openOrInitGit(dir).use { g ->
                        val st = g.status().call()
                        val sb = StringBuilder()
                        if (st.isClean) sb.append("working tree clean")
                        else {
                            if (st.untracked.isNotEmpty()) sb.append("untracked: ${st.untracked.joinToString(", ")}\n")
                            if (st.modified.isNotEmpty()) sb.append("modified: ${st.modified.joinToString(", ")}\n")
                            if (st.added.isNotEmpty()) sb.append("added: ${st.added.joinToString(", ")}\n")
                            if (st.removed.isNotEmpty()) sb.append("removed: ${st.removed.joinToString(", ")}\n")
                        }
                        ToolOutput(true, "git status", sb.toString().trim())
                    }
                    "git_diff" -> openOrInitGit(dir).use { g ->
                        val baos = ByteArrayOutputStream()
                        g.diff().setOutputStream(baos).call()
                        val txt = baos.toString("UTF-8").ifBlank { "(no unstaged git diff; check Files diff for session changes)" }
                        ToolOutput(true, "git diff", txt)
                    }
                    "git_log" -> openOrInitGit(dir).use { g ->
                        val limit = HarnessCore.mapInt(args, "limit", 15).coerceIn(1, 100)
                        val logs = runCatching { g.log().setMaxCount(limit).call().toList() }.getOrDefault(emptyList())
                        val txt = if (logs.isEmpty()) "(no commits yet)" else logs.joinToString("\n") { c ->
                            "${c.name.take(7)} ${c.shortMessage} (${c.authorIdent.name})"
                        }
                        ToolOutput(true, "git log (${logs.size})", txt)
                    }
                    "git_commit" -> openOrInitGit(dir).use { g ->
                        val msg = HarnessCore.mapStr(args, "message", "Drawork checkpoint")
                        g.add().addFilepattern(".").call()
                        val rev = g.commit().setMessage(msg).setAuthor("Drawork Mobile", "drawork@local").call()
                        ToolOutput(true, "committed ${rev.name.take(7)}", "Committed ${rev.name.take(7)}: ${rev.shortMessage}")
                    }
                    else -> ToolOutput(false, "git unknown", "Unsupported git subcommand: $sub")
                }
            } catch (e: Exception) {
                ToolOutput(false, "$sub failed", "Git error: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        private fun handleGitTokens(tokens: List<String>, baseDir: File): ToolOutput {
            var repoDir = baseDir
            var idx = 1
            if (idx + 1 < tokens.size && tokens[idx] == "-C") {
                val target = tokens[idx + 1]
                repoDir = HarnessCore.inside(baseDir, target)
                    ?: return ToolOutput(false, "git -C error", "Invalid or outside-workspace path: $target")
                idx += 2
            }
            val rest = tokens.drop(idx)
            val sub = rest.firstOrNull()?.lowercase().orEmpty()
            return try {
                when (sub) {
                    "", "--version", "-v", "version" ->
                        ToolOutput(true, "git version", "git version 2.40.0 (embedded JGit)")
                    "--help", "help" ->
                        ToolOutput(true, "git help", "Embedded JGit supports: init, status, diff, log, add, commit, branch, checkout, clone, remote, rev-parse")
                    "init" -> {
                        val targetArg = rest.drop(1).firstOrNull { !it.startsWith("-") }
                        val dir = if (targetArg != null) {
                            HarnessCore.inside(repoDir, targetArg)
                                ?: return ToolOutput(false, "git init error", "Invalid or outside-workspace path: $targetArg")
                        } else repoDir
                        dir.mkdirs()
                        Git.init().setDirectory(dir).call().close()
                        ToolOutput(true, "git init", "Initialized empty Git repository in ${dir.absolutePath}/.git/")
                    }
                    "status" -> executeGitOp(repoDir, "git_status")
                    "diff" -> executeGitOp(repoDir, "git_diff")
                    "log" -> {
                        var limit = 15
                        var j = 1
                        while (j < rest.size) {
                            val a = rest[j]
                            when {
                                a == "-n" && j + 1 < rest.size -> {
                                    limit = rest[j + 1].toIntOrNull() ?: limit; j++
                                }
                                a.startsWith("-n") && a.length > 2 -> limit = a.drop(2).toIntOrNull() ?: limit
                                a.startsWith("-") && a.drop(1).all { it.isDigit() } -> limit = a.drop(1).toIntOrNull() ?: limit
                                a.startsWith("--max-count=") -> limit = a.substringAfter('=').toIntOrNull() ?: limit
                            }
                            j++
                        }
                        executeGitOp(repoDir, "git_log", mapOf("limit" to limit))
                    }
                    "add" -> openOrInitGit(repoDir).use { g ->
                        val pats = rest.drop(1).filter { !it.startsWith("-") }.ifEmpty { listOf(".") }
                        val cmd = g.add()
                        pats.forEach { cmd.addFilepattern(it) }
                        cmd.call()
                        ToolOutput(true, "git add", "Staged: ${pats.joinToString(", ")}")
                    }
                    "commit" -> {
                        var msg = ""
                        var j = 1
                        while (j < rest.size) {
                            val a = rest[j]
                            when {
                                (a == "-m" || a == "-am" || a == "--message") && j + 1 < rest.size -> {
                                    msg = rest[j + 1]; j++
                                }
                                a.startsWith("--message=") -> msg = a.substringAfter('=')
                            }
                            j++
                        }
                        executeGitOp(repoDir, "git_commit", mapOf("message" to msg.ifBlank { "Drawork checkpoint" }))
                    }
                    "branch" -> openOrInitGit(repoDir).use { g ->
                        val args = rest.drop(1)
                        val deleteFlag = args.any { it == "-d" || it == "-D" || it == "--delete" }
                        val target = args.firstOrNull { !it.startsWith("-") }
                        when {
                            deleteFlag && target != null -> {
                                g.branchDelete().setBranchNames(target).setForce(args.contains("-D")).call()
                                ToolOutput(true, "git branch -d", "Deleted branch $target")
                            }
                            target != null -> {
                                g.branchCreate().setName(target).call()
                                ToolOutput(true, "git branch", "Created branch $target")
                            }
                            else -> {
                                val cur = runCatching { g.repository.branch }.getOrNull()
                                val list = g.branchList().call().map { ref ->
                                    val short = ref.name.removePrefix("refs/heads/")
                                    if (short == cur) "* $short" else "  $short"
                                }
                                ToolOutput(true, "git branch", if (list.isEmpty()) "(no branches yet; initial commit needed)" else list.joinToString("\n"))
                            }
                        }
                    }
                    "checkout", "switch" -> openOrInitGit(repoDir).use { g ->
                        val args = rest.drop(1)
                        val create = args.contains("-b") || args.contains("-c")
                        val target = args.lastOrNull { !it.startsWith("-") }
                            ?: return ToolOutput(false, "git $sub", "Branch name required.")
                        g.checkout().setCreateBranch(create).setName(target).call()
                        ToolOutput(true, "git $sub", "Switched to ${if (create) "new branch " else ""}$target")
                    }
                    "rev-parse" -> openOrInitGit(repoDir).use { g ->
                        val args = rest.drop(1)
                        when {
                            args.contains("--is-inside-work-tree") -> ToolOutput(true, "git rev-parse", "true")
                            args.contains("--show-toplevel") -> ToolOutput(true, "git rev-parse", repoDir.absolutePath)
                            args.contains("--abbrev-ref") -> ToolOutput(true, "git rev-parse", runCatching { g.repository.branch }.getOrDefault("HEAD"))
                            else -> {
                                val id = runCatching { g.repository.resolve("HEAD")?.name }.getOrNull() ?: "(unborn HEAD)"
                                ToolOutput(true, "git rev-parse", id)
                            }
                        }
                    }
                    "remote" -> openOrInitGit(repoDir).use { g ->
                        val remotes = g.remoteList().call()
                        val txt = if (remotes.isEmpty()) "(no remotes configured)" else remotes.joinToString("\n") { r ->
                            val uri = r.urIs.firstOrNull()?.toString().orEmpty()
                            "${r.name}\t$uri (fetch/push)"
                        }
                        ToolOutput(true, "git remote", txt)
                    }
                    "clone" -> {
                        val args = rest.drop(1).filter { !it.startsWith("-") }
                        val uri = args.getOrNull(0) ?: return ToolOutput(false, "git clone", "Repository URL required.")
                        val folderName = args.getOrNull(1) ?: uri.trimEnd('/').substringAfterLast('/').removeSuffix(".git").ifBlank { "repo" }
                        val dest = HarnessCore.inside(repoDir, folderName)
                            ?: return ToolOutput(false, "git clone", "Invalid destination path: $folderName")
                        Git.cloneRepository().setURI(uri).setDirectory(dest).call().close()
                        ToolOutput(true, "git clone", "Cloned $uri into $folderName")
                    }
                    else -> ToolOutput(
                        false,
                        "git $sub unsupported",
                        "git '$sub' is not supported by embedded JGit shim (supported: init, status, diff, log, add, commit, branch, checkout, clone, remote, rev-parse)."
                    )
                }
            } catch (e: Exception) {
                ToolOutput(false, "git $sub failed", "Git error: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        internal fun handleSingleBuiltinTokens(tokens: List<String>, dir: File): ToolOutput? {
            if (tokens.isEmpty()) return null
            val cmd0 = tokens[0].substringAfterLast('/')
            val arg1 = tokens.getOrNull(1)
            return when {
                cmd0 == "git" -> handleGitTokens(tokens, dir)
                cmd0 == "java" -> {
                    if (arg1 == null || arg1 == "-version" || arg1 == "--version" || arg1 == "-fullversion") {
                        ToolOutput(true, "java version", javaVersionSummary())
                    } else {
                        ToolOutput(
                            false,
                            "java CLI unavailable",
                            "Android runs Java bytecode in-process via ART JVM (Java ${javaShortVersion()}), so standalone `java <main>` CLI is not present in /system/bin. Use `run_python`, `run_js`, or embedded JGit (`git_*`)."
                        )
                    }
                }
                cmd0 == "javac" -> {
                    ToolOutput(
                        false,
                        "javac CLI unavailable",
                        "Android ART JVM (Java ${javaShortVersion()}) does not include the desktop `javac` compiler binary in /system/bin."
                    )
                }
                cmd0 in setOf("python", "python3", "py") && (arg1 == "-V" || arg1 == "--version") -> {
                    ToolOutput(true, "python version", "Python 3.13.x (Drawork embedded CPython runtime; use tool `run_python`)")
                }
                cmd0 in setOf("node", "nodejs") && (arg1 == "-v" || arg1 == "--version") -> {
                    ToolOutput(true, "node version", "v26.x.x (Drawork embedded Javet Node.js runtime; use tool `run_js`)")
                }
                cmd0 in setOf("npm", "npx") && (arg1 == "-v" || arg1 == "--version") -> {
                    ToolOutput(true, "$cmd0 version", "$cmd0 10.x (embedded registry; use tool `install_tool` / `run_js`)")
                }
                cmd0 in setOf("pip", "pip3") && (arg1 == "-V" || arg1 == "--version") -> {
                    ToolOutput(true, "$cmd0 version", "pip (embedded CPython 3.13 stdlib environment; no external pip daemon)")
                }
                cmd0 == "pwd" -> {
                    ToolOutput(true, "pwd", dir.absolutePath)
                }
                cmd0 == "uname" -> {
                    val arch = System.getProperty("os.arch") ?: Build.SUPPORTED_ABIS?.firstOrNull() ?: "aarch64"
                    val out = when (arg1) {
                        "-m" -> arch
                        "-s" -> "Linux"
                        "-r" -> System.getProperty("os.version") ?: "Android"
                        else -> "Linux localhost ${System.getProperty("os.version") ?: "Android"} $arch Android"
                    }
                    ToolOutput(true, "uname", out)
                }
                cmd0 == "echo" && tokens.drop(1).none { it.contains('$') } -> {
                    val args = if (arg1 == "-n") tokens.drop(2) else tokens.drop(1)
                    ToolOutput(true, "echo", args.joinToString(" "))
                }
                cmd0 == "which" || (cmd0 == "command" && arg1 == "-v") -> {
                    val targets = if (cmd0 == "command") tokens.drop(2) else tokens.drop(1).filter { !it.startsWith("-") }
                    if (targets.isEmpty()) return null
                    val builtins = mapOf(
                        "git" to "/embedded/jgit (Drawork built-in JGit)",
                        "java" to "/system/bin/app_process (Android ART JVM ${javaShortVersion()})",
                        "python" to "/embedded/cpython3.13 (Drawork built-in CPython)",
                        "python3" to "/embedded/cpython3.13 (Drawork built-in CPython)",
                        "node" to "/embedded/javet-node (Drawork built-in Node.js v26)",
                        "npm" to "/embedded/drawork-install (Drawork built-in npm installer)"
                    )
                    if (targets.all { it in builtins }) {
                        val lines = targets.mapNotNull { builtins[it] }
                        ToolOutput(true, "$cmd0 ${targets.joinToString(" ")}", lines.joinToString("\n"))
                    } else null
                }
                else -> null
            }
        }

        internal fun runBuiltinShellOrProcess(
            cmd: String,
            rootDir: File,
            timeoutMs: Long = activeShellTimeoutMs,
            pyInlineExec: ((String) -> ToolOutput)? = null,
            jsInlineExec: ((String) -> ToolOutput)? = null
        ): ToolOutput {
            fun resolveBuiltin(tok: List<String>, dir: File): ToolOutput? {
                if (tok.isEmpty()) return null
                val c0 = tok[0].substringAfterLast('/')
                if (c0 in setOf("python", "python3", "py") && tok.getOrNull(1) == "-c" && pyInlineExec != null) {
                    val code = tok.drop(2).joinToString(" ")
                    if (code.isNotBlank()) return pyInlineExec(code)
                }
                if (c0 in setOf("node", "nodejs") && (tok.getOrNull(1) == "-e" || tok.getOrNull(1) == "--eval") && jsInlineExec != null) {
                    val code = tok.drop(2).joinToString(" ")
                    if (code.isNotBlank()) return jsInlineExec(code)
                }
                return handleSingleBuiltinTokens(tok, dir)
            }

            val parts = splitSimpleChainedCmds(cmd.trim())
            if (parts != null) {
                if (parts.size == 1) {
                    val cleanTokens = parseShellTokens(stripSafeSuffixes(parts[0].text))
                    resolveBuiltin(cleanTokens, rootDir)?.let { return it }
                } else {
                    val builtinNames = setOf("git", "java", "javac", "python", "python3", "py", "node", "nodejs", "npm", "npx", "pip", "pip3", "pwd", "uname", "echo")
                    val hasBuiltin = parts.any { seg ->
                        val t = parseShellTokens(stripSafeSuffixes(seg.text))
                        val c0 = t.firstOrNull()?.substringAfterLast('/')
                        c0 in builtinNames || ((c0 == "which" || c0 == "command") && t.any { it in builtinNames })
                    }
                    if (hasBuiltin) {
                        var curDir = rootDir
                        val sb = StringBuilder()
                        var allOk = true
                        var lastStep = "shell (exit 0)"
                        for (seg in parts) {
                            val tok = parseShellTokens(stripSafeSuffixes(seg.text))
                            if (tok.isEmpty()) continue
                            if (tok[0] == "cd") {
                                val target = tok.getOrNull(1) ?: ""
                                if (target.isNotEmpty() && target != ".") {
                                    val next = HarnessCore.inside(curDir, target)
                                        ?: return ToolOutput(false, "cd failed", "Invalid or outside-workspace directory: $target")
                                    if (!next.isDirectory) return ToolOutput(false, "cd failed", "No such directory: $target")
                                    curDir = next
                                }
                                continue
                            }
                            val built = resolveBuiltin(tok, curDir)
                            val out = built ?: execSystemShell(seg.text, curDir, timeoutMs)
                            if (out.body.isNotBlank()) {
                                if (sb.isNotEmpty()) sb.append('\n')
                                sb.append(out.body)
                            }
                            if (!out.ok) {
                                allOk = false
                                lastStep = out.step
                                if (seg.stopOnFail) {
                                    return ToolOutput(false, out.step, sb.toString().ifBlank { out.body })
                                }
                            }
                        }
                        return ToolOutput(allOk, if (allOk) "shell (exit 0)" else lastStep, sb.toString().ifBlank { "(exit 0, no output)" })
                    }
                }
            }
            return execSystemShell(cmd, rootDir, timeoutMs)
        }

        private val BLOCKED_SHELL_FRAGMENTS = listOf(
            "/shared_prefs", "/databases/", "mcp_servers.json", "dra_auth_sec", "dra_e2ee_pair",
            "/data/data/com.dra.app", "/data/user/0/com.dra.app"
        )

        internal fun checkShellSandbox(cmd: String): String? {
            val low = cmd.lowercase()
            for (frag in BLOCKED_SHELL_FRAGMENTS) {
                if (frag in low) return "Shell command blocked: access to private app storage ($frag) is not permitted."
            }
            return null
        }

        internal fun execSystemShell(cmd: String, dir: File, timeoutMs: Long = activeShellTimeoutMs): ToolOutput {
            checkShellSandbox(cmd)?.let { return ToolOutput(false, "shell sandbox blocked", it) }
            return try {
                val safeTimeout = timeoutMs.coerceIn(2_000L, 120_000L)
                val pb = ProcessBuilder("/system/bin/sh", "-c", cmd).apply {
                    directory(dir)
                    redirectErrorStream(true)
                }
                val p = pb.start()
                runCatching { p.outputStream.close() }
                val outBuf = StringBuilder()
                val readerThread = Thread {
                    runCatching {
                        p.inputStream.bufferedReader().use { br ->
                            val buf = CharArray(2048)
                            var n: Int
                            while (br.read(buf).also { n = it } != -1) {
                                synchronized(outBuf) {
                                    if (outBuf.length < 512_000) {
                                        outBuf.append(buf, 0, minOf(n, 512_000 - outBuf.length))
                                    }
                                }
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }

                val finished = p.waitFor(safeTimeout, TimeUnit.MILLISECONDS)
                if (!finished) {
                    runCatching { p.destroyForcibly() }
                    runCatching { readerThread.join(300L) }
                    val partial = synchronized(outBuf) { outBuf.toString().trim() }
                    val msg = buildString {
                        append("Shell command timed out after ${safeTimeout / 1000}s and was terminated.")
                        if (partial.isNotBlank()) append("\nPartial output:\n").append(partial.takeLast(4000))
                    }
                    return ToolOutput(false, "shell timeout (${safeTimeout / 1000}s)", msg)
                }
                runCatching { readerThread.join(500L) }
                val code = p.exitValue()
                val out = synchronized(outBuf) { outBuf.toString() }
                ToolOutput(code == 0, "shell (exit $code)", out.ifBlank { "(exit $code, no output)" })
            } catch (e: Exception) {
                ToolOutput(false, "shell failed", "Shell error: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        internal fun buildWrappedJsScript(
            code: String,
            modsDir: String,
            wsPath: String,
            textArg: String,
            rowsArg: Any?
        ): String {
            return """
                (() => {
                  globalThis.__draLastJsDone = false;
                  globalThis.__draLastJsOut = '';
                  const __logs = [];
                  const __oldLog = console.log;
                  const __oldWarn = console.warn;
                  const __oldErr = console.error;
                  const __safeStr = (v) => {
                    if (typeof v === 'string') return v;
                    if (v === undefined) return 'undefined';
                    if (v === null) return 'null';
                    if (typeof v === 'bigint') return v.toString() + 'n';
                    if (v instanceof Error) return v.stack || (v.name + ': ' + v.message);
                    if (typeof v === 'function') return '[Function ' + (v.name || 'anonymous') + ']';
                    try {
                      const seen = new WeakSet();
                      return JSON.stringify(v, (k, val) => {
                        if (typeof val === 'bigint') return val.toString() + 'n';
                        if (typeof val === 'object' && val !== null) {
                          if (seen.has(val)) return '[Circular]';
                          seen.add(val);
                        }
                        return val;
                      });
                    } catch (_) {
                      return String(v);
                    }
                  };
                  try {
                    if (typeof module !== 'undefined' && module) {
                      const __mp = module.paths || (module.paths = []);
                      if (!__mp.includes(${JsonCodec.write(modsDir)})) __mp.unshift(${JsonCodec.write(modsDir)});
                    }
                  } catch (_) {}
                  const ws_dir = ${JsonCodec.write(wsPath)};
                  try { if (typeof process !== 'undefined' && process.chdir) process.chdir(ws_dir); } catch (_) {}
                  const text = ${JsonCodec.write(textArg)};
                  const rows = ${JsonCodec.write(rowsArg ?: emptyList<Any>())};
                  console.log = (...a) => __logs.push(a.map(__safeStr).join(' '));
                  console.warn = (...a) => __logs.push('[warn] ' + a.map(__safeStr).join(' '));
                  console.error = (...a) => __logs.push('[err] ' + a.map(__safeStr).join(' '));
                  const __src = ${JsonCodec.write(code)};
                  try { delete globalThis.result; } catch (_) {}
                  const AsyncFunction = Object.getPrototypeOf(async function(){}).constructor;
                  let __fn = null;
                  try {
                    __fn = new AsyncFunction('ws_dir', 'text', 'rows', 'return (\n' + __src + '\n)');
                  } catch (_exprErr) {
                    try {
                      __fn = new AsyncFunction(
                        'ws_dir',
                        'text',
                        'rows',
                        __src + '\n;return (typeof result !== "undefined") ? result : undefined;'
                      );
                    } catch (_blockErr) {
                      console.log = __oldLog; console.warn = __oldWarn; console.error = __oldErr;
                      globalThis.__draLastJsOut = 'ERROR: ' + (_blockErr && (_blockErr.message || String(_blockErr)));
                      globalThis.__draLastJsDone = true;
                      return globalThis.__draLastJsOut;
                    }
                  }
                  Promise.resolve()
                    .then(() => __fn(ws_dir, text, rows))
                    .then((__res) => {
                      if (__res !== undefined) __logs.push(__safeStr(__res));
                      const joined = __logs.join('\n');
                      globalThis.__draLastJsOut = joined.length > 0 ? joined : '(ok)';
                    })
                    .catch((__e) => {
                      const msg = __safeStr(__e);
                      if (__logs.length > 0) {
                        globalThis.__draLastJsOut = 'ERROR: ' + msg + '\n--- Logs ---\n' + __logs.join('\n');
                      } else {
                        globalThis.__draLastJsOut = 'ERROR: ' + msg;
                      }
                    })
                    .finally(() => {
                      console.log = __oldLog; console.warn = __oldWarn; console.error = __oldErr;
                      globalThis.__draLastJsDone = true;
                    });
                  return globalThis.__draLastJsDone ? globalThis.__draLastJsOut : '__DRA_PENDING__';
                })()
            """.trimIndent()
        }

        fun inspectGitRepo(dir: File, commitLimit: Int = 20): GitRepoSnapshot {
            val gitDir = File(dir, ".git")
            if (!gitDir.exists()) {
                return GitRepoSnapshot(isRepo = false, repoPath = dir.absolutePath)
            }
            return runCatching {
                Git.open(dir).use { g ->
                    val branch = runCatching { g.repository.branch.orEmpty() }.getOrDefault("")
                    val branches = runCatching {
                        g.branchList().call().map { it.name.removePrefix("refs/heads/") }
                    }.getOrDefault(emptyList())
                    val st = runCatching { g.status().call() }.getOrNull()
                    val added = st?.added?.sorted().orEmpty()
                    val modified = (st?.modified.orEmpty() + st?.changed.orEmpty()).distinct().sorted()
                    val untracked = st?.untracked?.sorted().orEmpty()
                    val removed = (st?.removed.orEmpty() + st?.missing.orEmpty()).distinct().sorted()
                    val commits = runCatching {
                        g.log().setMaxCount(commitLimit.coerceIn(1, 50)).call().map { rev ->
                            GitCommitInfo(
                                sha = rev.name.take(7),
                                message = rev.shortMessage,
                                author = rev.authorIdent?.name.orEmpty(),
                                timeMs = rev.commitTime.toLong() * 1000L
                            )
                        }
                    }.getOrDefault(emptyList())
                    val diff = computeGitDiffText(g, dir, untracked, commits.isNotEmpty())
                    GitRepoSnapshot(
                        isRepo = true,
                        repoPath = dir.absolutePath,
                        branch = branch,
                        branches = branches,
                        added = added,
                        modified = modified,
                        untracked = untracked,
                        removed = removed,
                        commits = commits,
                        diffText = diff
                    )
                }
            }.getOrElse { e ->
                GitRepoSnapshot(isRepo = true, repoPath = dir.absolutePath, error = e.message ?: e.javaClass.simpleName)
            }
        }

        private fun computeGitDiffText(g: Git, repoDir: File, untracked: List<String>, hasCommits: Boolean): String {
            val parts = ArrayList<String>()
            val repo = g.repository
            runCatching {
                repo.newObjectReader().use { reader ->
                    val headTreeId = repo.resolve("HEAD^{tree}")
                    val oldIter = if (headTreeId != null) {
                        CanonicalTreeParser().apply { reset(reader, headTreeId) }
                    } else {
                        EmptyTreeIterator()
                    }
                    val baos = ByteArrayOutputStream()
                    g.diff().setCached(true).setOldTree(oldIter).setOutputStream(baos).call()
                    val staged = baos.toString("UTF-8").trim()
                    if (staged.isNotBlank()) parts.add("# === 已暂存 (Staged) ===\n$staged")
                }
            }
            runCatching {
                val baos = ByteArrayOutputStream()
                g.diff().setOutputStream(baos).call()
                val unstaged = baos.toString("UTF-8").trim()
                if (unstaged.isNotBlank()) parts.add("# === 工作区修改 (Unstaged) ===\n$unstaged")
            }
            if (untracked.isNotEmpty()) {
                val sb = StringBuilder()
                var count = 0
                for (rel in untracked) {
                    if (count >= 16 || sb.length > 24_000) break
                    val f = File(repoDir, rel)
                    if (!f.isFile || f.length() > 64_000L) continue
                    val bytes = runCatching { f.readBytes() }.getOrNull() ?: continue
                    if (bytes.any { it == 0.toByte() }) continue
                    val txt = String(bytes, Charsets.UTF_8)
                    val lineList = if (txt.isEmpty()) emptyList() else txt.lines()
                    sb.append("--- /dev/null\n+++ b/").append(rel).append("\n@@ -0,0 +1,").append(lineList.size).append(" @@\n")
                    lineList.take(80).forEach { line -> sb.append("+").append(line).append('\n') }
                    if (lineList.size > 80) sb.append("+... (+").append(lineList.size - 80).append(" lines)\n")
                    count++
                }
                if (sb.isNotBlank()) parts.add("# === 新增未跟踪文件 (Untracked) ===\n${sb.toString().trimEnd()}")
            }
            if (parts.isEmpty() && hasCommits) {
                runCatching {
                    repo.newObjectReader().use { reader ->
                        RevWalk(repo).use { rw ->
                            val headCommit = repo.resolve("HEAD")?.let { rw.parseCommit(it) }
                            if (headCommit != null) {
                                val newTree = CanonicalTreeParser().apply { reset(reader, headCommit.tree.id) }
                                val oldIter = if (headCommit.parentCount > 0) {
                                    val parent = rw.parseCommit(headCommit.getParent(0).id)
                                    CanonicalTreeParser().apply { reset(reader, parent.tree.id) }
                                } else {
                                    EmptyTreeIterator()
                                }
                                val baos = ByteArrayOutputStream()
                                g.diff().setOldTree(oldIter).setNewTree(newTree).setOutputStream(baos).call()
                                val commitDiff = baos.toString("UTF-8").trim()
                                if (commitDiff.isNotBlank()) {
                                    parts.add("# === 最近一次提交 (${headCommit.name.take(7)}: ${headCommit.shortMessage}) ===\n$commitDiff")
                                }
                            }
                        }
                    }
                }
            }
            return parts.joinToString("\n\n").take(48_000)
        }

        internal val NPM_TARBALL_PREFIXES = listOf(
            "https://registry.npmjs.org/",
            "https://registry.npmmirror.com/",
            "https://cdn.npmmirror.com/"
        )

        fun isTrustedNpmTarball(url: String): Boolean =
            NPM_TARBALL_PREFIXES.any { url.startsWith(it) }

        fun buildDraInstallExecJs(scriptPath: String, jobJson: String): String =
            "require(${JsonCodec.write(scriptPath)}).install(JSON.parse(${JsonCodec.write(jobJson)}))"

        fun resolveNpmMetaUrls(pkgName: String, wantVer: String = "", preferMirror: Boolean = true): List<String> {
            val clean = pkgName.trim().lowercase()
            val encoded = clean.replace("/", "%2f")
            val trimmedVer = wantVer.trim()
            val exactSemver = Regex("^v?(\\d+\\.\\d+\\.\\d+(?:[-+][A-Za-z0-9._-]+)?)$")
                .find(trimmedVer)?.groupValues?.get(1)
            val isLatestOnly = trimmedVer.isBlank() || trimmedVer.equals("latest", true) || trimmedVer == "*"

            val out = ArrayList<String>(4)
            fun addMirror() {
                if (isLatestOnly) out.add("https://registry.npmmirror.com/$clean/latest")
                else if (exactSemver != null) out.add("https://registry.npmmirror.com/$clean/$exactSemver")
                out.add("https://registry.npmmirror.com/$clean")
            }
            fun addUpstream() {
                if (isLatestOnly) out.add("https://registry.npmjs.org/$encoded/latest")
                else if (exactSemver != null) out.add("https://registry.npmjs.org/$encoded/$exactSemver")
                out.add("https://registry.npmjs.org/$encoded")
            }
            if (preferMirror) {
                addMirror()
                addUpstream()
            } else {
                addUpstream()
                addMirror()
            }
            return out.distinct()
        }

        private fun parseSemverTuple(raw: String): IntArray? {
            val clean = raw.trim().removePrefix("v").substringBefore('-').substringBefore('+')
            val parts = clean.split('.')
            if (parts.isEmpty()) return null
            val nums = IntArray(3)
            for (i in 0..2) {
                val p = parts.getOrNull(i) ?: return if (i > 0) nums else null
                nums[i] = p.toIntOrNull() ?: return null
            }
            return nums
        }

        private fun cmpSemver(a: IntArray, b: IntArray): Int {
            for (i in 0..2) {
                if (a[i] != b[i]) return a[i].compareTo(b[i])
            }
            return 0
        }

        private fun matchesSemverClause(ver: String, clause: String): Boolean {
            val c = clause.trim()
            if (c.isEmpty() || c == "*" || c.equals("x", true) || c.equals("latest", true)) return true
            val isPre = ver.contains('-')
            val v = parseSemverTuple(ver) ?: return ver == c
            if (c.startsWith("^")) {
                if (isPre) return false
                val b = parseSemverTuple(c.drop(1)) ?: return false
                if (cmpSemver(v, b) < 0) return false
                val upper = when {
                    b[0] > 0 -> intArrayOf(b[0] + 1, 0, 0)
                    b[1] > 0 -> intArrayOf(0, b[1] + 1, 0)
                    else -> intArrayOf(0, 0, b[2] + 1)
                }
                return cmpSemver(v, upper) < 0
            }
            if (c.startsWith("~")) {
                if (isPre) return false
                val b = parseSemverTuple(c.drop(1)) ?: return false
                if (cmpSemver(v, b) < 0) return false
                val upper = intArrayOf(b[0], b[1] + 1, 0)
                return cmpSemver(v, upper) < 0
            }
            if (c.startsWith(">=")) {
                val b = parseSemverTuple(c.drop(2)) ?: return false
                return !isPre && cmpSemver(v, b) >= 0
            }
            if (c.startsWith("<=")) {
                val b = parseSemverTuple(c.drop(2)) ?: return false
                return !isPre && cmpSemver(v, b) <= 0
            }
            if (c.startsWith(">")) {
                val b = parseSemverTuple(c.drop(1)) ?: return false
                return !isPre && cmpSemver(v, b) > 0
            }
            if (c.startsWith("<")) {
                val b = parseSemverTuple(c.drop(1)) ?: return false
                return !isPre && cmpSemver(v, b) < 0
            }
            if (c.contains("x", true) || c.endsWith(".*")) {
                val parts = c.lowercase().split('.')
                val p0 = parts.getOrNull(0)?.toIntOrNull() ?: return true
                if (v[0] != p0) return false
                val p1 = parts.getOrNull(1)
                if (p1 == null || p1 == "x" || p1 == "*") return !isPre
                val m1 = p1.toIntOrNull() ?: return true
                return !isPre && v[1] == m1
            }
            val eq = parseSemverTuple(c.removePrefix("=").trim())
            return if (eq != null) cmpSemver(v, eq) == 0 && !isPre else ver == c
        }

        private fun satisfiesSemverRange(ver: String, rangeExpr: String): Boolean {
            val orBranches = rangeExpr.split("||").map { it.trim() }.filter { it.isNotEmpty() }
            if (orBranches.isEmpty()) return true
            return orBranches.any { rawBranch ->
                val normalized = rawBranch.replace(Regex("([<>]=?|=|~|\\^)\\s+"), "$1")
                val tokens = normalized.split(Regex("\\s+")).filter { it.isNotEmpty() }
                tokens.all { tok -> matchesSemverClause(ver, tok) }
            }
        }

        fun extractNpmVersionObject(doc: Map<*, *>, wantVer: String = ""): Pair<String, Map<*, *>>? {
            val versions = doc["versions"] as? Map<*, *>
            val req = wantVer.trim().removePrefix("v")
            if (versions == null) {
                val singleVer = HarnessCore.mapStr(doc, "version")
                val hasDist = doc["dist"] is Map<*, *>
                if (singleVer.isNotBlank() && hasDist) {
                    if (req.isBlank() || req.equals("latest", true) || req == "*" || satisfiesSemverRange(singleVer, req)) {
                        return singleVer to doc
                    }
                }
                return null
            }
            val distTags = doc["dist-tags"] as? Map<*, *>
            val latestTag = HarnessCore.mapStr(distTags, "latest")
            if (req.isBlank() || req.equals("latest", true) || req == "*") {
                val hit = (versions[latestTag] as? Map<*, *>)
                    ?: versions.entries.lastOrNull { it.value is Map<*, *> }?.value as? Map<*, *>
                val verStr = latestTag.ifBlank { hit?.let { HarnessCore.mapStr(it, "version") }.orEmpty() }
                return if (hit != null && verStr.isNotBlank()) verStr to hit else null
            }
            distTags?.get(req)?.toString()?.let { tagVer ->
                (versions[tagVer] as? Map<*, *>)?.let { return tagVer to it }
            }
            (versions[req] as? Map<*, *>)?.let { return req to it }
            if (latestTag.isNotBlank() && satisfiesSemverRange(latestTag, req)) {
                (versions[latestTag] as? Map<*, *>)?.let { return latestTag to it }
            }
            val matching = versions.entries.mapNotNull { (k, v) ->
                val verKey = k?.toString().orEmpty()
                val obj = v as? Map<*, *> ?: return@mapNotNull null
                val tuple = parseSemverTuple(verKey) ?: return@mapNotNull null
                if (!satisfiesSemverRange(verKey, req)) return@mapNotNull null
                Triple(verKey, tuple, obj)
            }.sortedWith { a, b -> cmpSemver(b.second, a.second) }
            val best = matching.firstOrNull() ?: return null
            return best.first to best.third
        }

        fun initGitRepo(dir: File): ToolOutput = runCatching {
            dir.mkdirs()
            Git.init().setDirectory(dir).call().close()
            ToolOutput(true, "git init", "Initialized Git repository in ${dir.name}")
        }.getOrElse { e ->
            ToolOutput(false, "git init failed", e.message ?: e.javaClass.simpleName)
        }

        fun commitGitRepo(dir: File, message: String): ToolOutput =
            executeGitOp(dir, "git_commit", mapOf("message" to message.ifBlank { "Drawork snapshot" }))

        fun checkoutGitBranch(dir: File, branch: String, create: Boolean = false): ToolOutput = runCatching {
            openOrInitGit(dir).use { g ->
                g.checkout().setCreateBranch(create).setName(branch.trim()).call()
                ToolOutput(true, "git checkout", "Switched to $branch")
            }
        }.getOrElse { e ->
            ToolOutput(false, "git checkout failed", e.message ?: e.javaClass.simpleName)
        }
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
            Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
    }

    // ── Python 3.13 (Single-thread 4MB-stack executor) ─────────────────────────
    @Volatile private var pyCached: Pyx? = null
    @Volatile private var pyFailed = false
    private val pyStuck = AtomicBoolean(false)
    private val pyPool = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "drawork-py", 4L * 1024 * 1024).apply { isDaemon = true }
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
        if (pyStuck.get()) return ToolOutput(false, "run_python stuck", "Python interpreter is blocked by an earlier interrupted script.")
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
        val activePath = ws.activeDir().apply { if (!isDirectory) mkdirs() }.absolutePath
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
            val timeoutMs = activeScriptTimeoutMs.coerceIn(5_000L, 180_000L)
            val fut = pyPool.submit(Callable<String> {
                val py = ensurePy() ?: return@Callable "ERROR: CPython 3.13 failed to start."
                py.exec(script)
            })
            val out = try {
                fut.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                fut.cancel(true)
                return ToolOutput(false, "run_python timeout (${timeoutMs / 1000}s)", "Python execution timed out after ${timeoutMs / 1000}s.")
            }
            ws.syncMirrorToSafSince(t0)
            if (out.startsWith("ERROR:")) ToolOutput(false, "run_python error", out)
            else ToolOutput(true, "run_python finished", out.ifBlank { "(no output)" })
        } catch (e: InterruptedException) {
            pyStuck.set(true)
            ToolOutput(false, "run_python interrupted", "Python execution interrupted.")
        } catch (e: Exception) {
            ToolOutput(false, "run_python failed", "ERROR: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    // ── Node.js (Javet v6.0.2 single-thread isolate) ──────────────────────────
    @Volatile private var v8Rt: V8Runtime? = null
    @Volatile private var nodeStarted = false
    @Volatile private var nodePool: ExecutorService = newNodeExecutor()

    private fun newNodeExecutor(): ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "drawork-node", 4L * 1024 * 1024).apply { isDaemon = true }
    }

    @Synchronized
    private fun resetNodeExecutor() {
        val oldRt = v8Rt
        val oldPool = nodePool
        v8Rt = null
        nodeStarted = false
        runCatching { oldRt?.terminateExecution() }
        runCatching {
            oldPool.submit { runCatching { oldRt?.close() } }
            oldPool.shutdown()
            if (!oldPool.awaitTermination(600, TimeUnit.MILLISECONDS)) {
                oldPool.shutdownNow()
            }
        }
        nodePool = newNodeExecutor()
    }

    fun nodeAvailableShallow(): Boolean = is64Bit() && findLib(NODE_SO) != null

    private fun prepareJavet() {
        val vm = System.getProperty("java.vm.name") ?: ""
        if (vm == "Dalvik") {
            System.setProperty("javet.lib.loading.type", "system")
        }
    }

    @Synchronized
    private fun ensureNode(): Boolean {
        if (nodeStarted && v8Rt != null) return true
        if (!is64Bit()) return false
        prepareJavet()
        return try {
            val rt = nodePool.submit(Callable<V8Runtime> {
                V8Host.getNodeInstance().createV8Runtime<V8Runtime>().also { created ->
                    // Enable eval / new Function / AsyncFunction in Node.js V8 context.
                    runCatching { created.allowEval(true) }
                }
            }).get(15_000L, TimeUnit.MILLISECONDS)
            v8Rt = rt
            nodeStarted = true
            true
        } catch (_: Throwable) {
            resetNodeExecutor()
            false
        }
    }

    fun runJsEval(code: String): String {
        if (!ensureNode()) return "ERROR: Node.js (Javet) runtime unavailable on this ABI."
        val timeoutMs = activeScriptTimeoutMs.coerceIn(5_000L, 180_000L)
        val fut = try {
            nodePool.submit(Callable<String> {
                val r = v8Rt ?: return@Callable "ERROR: isolate missing"
                r.getExecutor(code).executeObject<Any?>()?.toString() ?: "undefined"
            })
        } catch (e: Exception) {
            return "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
        return try {
            fut.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            fut.cancel(true)
            resetNodeExecutor()
            "ERROR: JavaScript timed out after ${timeoutMs / 1000}s (isolate recycled)"
        } catch (e: Exception) {
            val msg = e.cause?.message ?: e.message ?: e.javaClass.simpleName
            if (msg.contains("V8", true) && msg.contains("closed", true)) resetNodeExecutor()
            "ERROR: $msg"
        }
    }

    fun runJs(args: Map<String, Any?>): ToolOutput {
        val code = HarnessCore.mapStr(args, "code")
        if (code.isBlank()) return ToolOutput(false, "run_js empty code", "Error: 'code' is required.")
        if (!ensureNode()) return ToolOutput(false, "run_js unavailable", "ERROR: Node.js (Javet) runtime unavailable on this ABI.")
        ws.pullSafToMirrorIfNeeded()
        val t0 = System.currentTimeMillis()
        val modsDir = nodeModulesDir().absolutePath
        val wsPath = ws.activeDir().apply { if (!isDirectory) mkdirs() }.absolutePath
        val wrapped = buildWrappedJsScript(
            code = code,
            modsDir = modsDir,
            wsPath = wsPath,
            textArg = HarnessCore.mapStr(args, "text"),
            rowsArg = args["rows"] ?: emptyList<Any>()
        )
        val timeoutMs = activeScriptTimeoutMs.coerceIn(5_000L, 180_000L)
        val out = try {
            val fut = nodePool.submit(Callable<String> {
                val r = v8Rt ?: return@Callable "ERROR: isolate missing"
                runCatching { r.allowEval(true) }
                val initial = r.getExecutor(wrapped).executeString() ?: ""
                if (initial != "__DRA_PENDING__") return@Callable initial
                // Pump Node.js microtasks / timers / promises until async wrapper completes.
                (r as? NodeRuntime)?.await()
                val done = runCatching { r.getExecutor("globalThis.__draLastJsDone === true").executeBoolean() }.getOrDefault(false)
                if (done) {
                    r.getExecutor("String(globalThis.__draLastJsOut || '')").executeString() ?: "(ok)"
                } else {
                    "ERROR: Async JavaScript promise did not settle."
                }
            })
            fut.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            resetNodeExecutor()
            "ERROR: run_js timed out after ${timeoutMs / 1000}s (V8 isolate reset)"
        } catch (e: Exception) {
            "ERROR: ${e.cause?.message ?: e.message ?: e.javaClass.simpleName}"
        }
        ws.syncMirrorToSafSince(t0)
        return if (out.startsWith("ERROR:")) ToolOutput(false, "run_js error", out)
        else ToolOutput(true, "run_js finished", out)
    }

    // ── JGit (pure JVM, confined to active workspace) ─────────────────────────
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
        return runBuiltinShellOrProcess(
            cmd = cmd,
            rootDir = ws.activeDir(),
            timeoutMs = timeoutMs,
            pyInlineExec = { code -> runPython(mapOf("code" to code)) },
            jsInlineExec = { code -> runJs(mapOf("code" to code)) }
        ).also { ws.syncMirrorToSafSince(t0) }
    }

    fun startJob(args: Map<String, Any?>, sessionId: String = ws.currentSessionScope()): ToolOutput {
        val cmd = HarnessCore.mapStr(args, "cmd").ifEmpty { HarnessCore.mapStr(args, "command") }
        if (cmd.isBlank()) return ToolOutput(false, "job_start empty command", "Error: 'cmd' is required.")
        checkShellSandbox(cmd)?.let { return ToolOutput(false, "job_start sandbox blocked", it) }
        val id = "job_${jobSeq.getAndIncrement()}"
        val workDir = ws.activeDir()
        val job = BgJob(id, cmd, System.currentTimeMillis(), sessionId = sessionId)
        jobs[id] = job
        Thread {
            try {
                val pb = ProcessBuilder("/system/bin/sh", "-c", cmd).apply {
                    directory(workDir)
                    redirectErrorStream(true)
                }
                val p = pb.start()
                runCatching { p.outputStream.close() }
                job.proc = p
                if (job.status == "killed") {
                    runCatching { p.destroyForcibly() }
                    return@Thread
                }
                p.inputStream.bufferedReader().use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        synchronized(job.output) {
                            if (job.output.length < 500_000) job.output.append(line).append('\n')
                        }
                    }
                }
                val finished = p.waitFor(10, TimeUnit.MINUTES)
                if (!finished) {
                    runCatching { p.destroyForcibly() }
                    job.finishedAt = System.currentTimeMillis()
                    if (job.status == "running") job.status = "failed"
                    return@Thread
                }
                val rc = p.exitValue()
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

    fun listJobs(): List<BgJob> = jobs.values.sortedByDescending { it.startedAt }

    fun jobListTool(): ToolOutput {
        val list = listJobs()
        if (list.isEmpty()) return ToolOutput(true, "job_list (none)", "No background jobs in this session.")
        val text = list.joinToString("\n") { "${it.id} [${it.status}] exit=${it.exitCode ?: "-"} | ${it.cmd}" }
        return ToolOutput(true, "job_list (${list.size})", text)
    }

    fun jobOutputTool(args: Map<String, Any?>): ToolOutput {
        val id = HarnessCore.mapStr(args, "id")
        val job = jobs[id] ?: return ToolOutput(false, "job_output missing", "Job not found: $id")
        val text = synchronized(job.output) { job.output.toString() }
        return ToolOutput(true, "job_output $id (${job.status})", "status=${job.status} exit=${job.exitCode}\n$text")
    }

    fun jobKillTool(args: Map<String, Any?>): ToolOutput {
        val id = HarnessCore.mapStr(args, "id")
        val job = jobs[id] ?: return ToolOutput(false, "job_kill missing", "Job not found: $id")
        job.status = "killed"
        job.finishedAt = System.currentTimeMillis()
        runCatching { job.proc?.destroyForcibly() }
        return ToolOutput(true, "killed $id", "Stopped background job $id.")
    }

    // ── Whitelisted NPM package installer (`install_tool` / `remove_tool`) ────
    fun toolsRoot(): File = File(ctx.filesDir, "tools").apply { if (!isDirectory) mkdirs() }
    fun nodeModulesDir(): File = File(toolsRoot(), "node_modules").apply { if (!isDirectory) mkdirs() }
    private fun registryFile(): File = File(toolsRoot(), "registry.json")

    fun listInstalledPackages(): List<Map<String, Any?>> {
        val f = registryFile()
        if (!f.isFile) return emptyList()
        return JsonCodec.parseList(f.readText()).mapNotNull { it as? Map<*, *> }.map { m ->
            m.entries.associate { (k, v) -> k.toString() to v }
        }
    }

    fun installTool(args: Map<String, Any?>): ToolOutput = installTool(args) { _, _, _ -> }

    fun installTool(
        args: Map<String, Any?>,
        onProgress: (phase: String, progress: Float, note: String) -> Unit
    ): ToolOutput {
        val rawName = HarnessCore.mapStr(args, "pkg").ifEmpty { HarnessCore.mapStr(args, "name") }
        val wantVer = HarnessCore.mapStr(args, "version")
        val clean = rawName.trim().lowercase()
        if (!Regex("^@?[a-z0-9._-]+(?:/[a-z0-9._-]+)?$").matches(clean) || clean.contains("..")) {
            return ToolOutput(false, "包名不合法：$rawName", "Error: invalid npm package name '$rawName'.")
        }

        val scriptFile = File(ctx.filesDir, "node/drawork-install.js").apply {
            parentFile?.mkdirs()
            ctx.assets.open(ASSET_INSTALL_JS).use { i -> outputStream().use { o -> i.copyTo(o) } }
        }
        val nmRoot = nodeModulesDir().apply { mkdirs() }
        val metaHeaders = mapOf("Accept" to "application/vnd.npm.install-v1+json, application/json")
        val preferMirror = PhoneHttp.resolveProxyConfig() == null

        data class NpmResolvedPkg(
            val name: String,
            val version: String,
            val tarball: String,
            val integrity: String,
            val shasum: String,
            val deps: Map<String, String>
        )

        fun fetchNpmVersion(pkg: String, reqVer: String): Pair<NpmResolvedPkg?, String> {
            val urls = resolveNpmMetaUrls(pkg, reqVer, preferMirror)
            var lastErr = "network unreachable"
            for (u in urls) {
                val resp = PhoneHttp.call(
                    rawUrl = u,
                    extraHeaders = metaHeaders,
                    maxBytes = 20_000_000L,
                    connectTimeoutMs = 12_000,
                    readTimeoutMs = 25_000
                )
                if (!resp.ok) {
                    lastErr = "HTTP ${resp.code} ${resp.err}".trim()
                    continue
                }
                val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
                if (doc == null) {
                    lastErr = "invalid JSON from $u"
                    continue
                }
                val resolved = extractNpmVersionObject(doc, reqVer)
                if (resolved == null) {
                    lastErr = "version '$reqVer' not found in $u"
                    continue
                }
                val (ver, one) = resolved
                val dist = one["dist"] as? Map<*, *>
                if (dist == null) {
                    lastErr = "missing dist for $pkg@$ver"
                    continue
                }
                val tarball = HarnessCore.mapStr(dist, "tarball")
                if (!isTrustedNpmTarball(tarball)) {
                    lastErr = "untrusted tarball: $tarball"
                    continue
                }
                val deps = LinkedHashMap<String, String>()
                (one["dependencies"] as? Map<*, *>)?.forEach { (k, v) ->
                    val dk = k?.toString()?.trim()?.lowercase().orEmpty()
                    val dv = v?.toString()?.trim().orEmpty()
                    if (dk.isNotBlank() && dv.isNotBlank()) deps[dk] = dv
                }
                return NpmResolvedPkg(
                    name = pkg,
                    version = ver,
                    tarball = tarball,
                    integrity = HarnessCore.mapStr(dist, "integrity"),
                    shasum = HarnessCore.mapStr(dist, "shasum"),
                    deps = deps
                ) to ""
            }
            return null to lastErr
        }

        fun unpackResolvedPkg(item: NpmResolvedPkg, verifyRequire: Boolean): Pair<Boolean, String> {
            val tgzResp = PhoneHttp.call(
                rawUrl = item.tarball,
                maxBytes = 32_000_000L,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 45_000
            )
            if (!tgzResp.ok || tgzResp.bytes.isEmpty()) {
                return false to "下载 ${item.name}@${item.version} 失败：HTTP ${tgzResp.code} ${tgzResp.err}".trim()
            }
            val safeFileName = "${item.name.replace('/', '_')}-${item.version}.tgz"
            val incoming = File(toolsRoot(), "incoming/$safeFileName").apply {
                parentFile?.mkdirs()
                writeBytes(tgzResp.bytes)
            }
            val jobJson = JsonCodec.write(
                linkedMapOf(
                    "tarball" to incoming.absolutePath,
                    "dest" to nmRoot.absolutePath,
                    "pkg" to item.name,
                    "version" to item.version,
                    "integrity" to item.integrity,
                    "shasum" to item.shasum,
                    "lib" to true,
                    "verifyRequire" to verifyRequire,
                    "entry" to ""
                )
            )
            val resStr = runJsEval(buildDraInstallExecJs(scriptFile.absolutePath, jobJson))
            runCatching { incoming.delete() }
            val resMap = JsonCodec.parseOrNull(resStr) as? Map<*, *>
            if (resMap == null || !HarnessCore.mapBool(resMap, "ok", false)) {
                val err = resMap?.let { HarnessCore.mapStr(it, "error") }?.ifBlank { resStr } ?: resStr
                return false to "解包 ${item.name}@${item.version} 失败：$err"
            }
            return true to HarnessCore.mapStr(resMap, "entry")
        }

        onProgress("resolve", 0.14f, "正在解析 $clean 版本与依赖…")
        val (rootPkg, rootErr) = fetchNpmVersion(clean, wantVer)
        if (rootPkg == null) {
            val msg = "解析 $clean 失败：$rootErr"
            onProgress("error", 0f, msg)
            return ToolOutput(false, msg, "Failed fetching npm metadata for $clean: $rootErr")
        }

        // Resolve transitive pure-JS dependencies in BFS order so libraries like tesseract.js load completely.
        val resolvedOrder = ArrayList<NpmResolvedPkg>()
        val queuedNames = HashSet<String>().apply { add(rootPkg.name) }
        val queue = ArrayDeque<Pair<String, String>>()
        rootPkg.deps.forEach { (k, v) -> if (queuedNames.add(k)) queue.addLast(k to v) }

        val maxDeps = 48
        while (queue.isNotEmpty() && resolvedOrder.size < maxDeps) {
            val (depName, depRange) = queue.removeFirst()
            val depPkgJson = File(nmRoot, "$depName/package.json")
            if (depPkgJson.isFile) continue
            onProgress(
                "resolve",
                (0.18f + 0.16f * (resolvedOrder.size.coerceAtMost(10) / 10f)).coerceAtMost(0.35f),
                "正在解析依赖 $depName ($depRange)…"
            )
            val (depResolved, depErr) = fetchNpmVersion(depName, depRange)
            if (depResolved == null) {
                val msg = "依赖 $depName 解析失败：$depErr"
                onProgress("error", 0f, msg)
                return ToolOutput(false, msg, "Failed resolving dependency $depName@$depRange: $depErr")
            }
            resolvedOrder.add(depResolved)
            depResolved.deps.forEach { (subK, subV) ->
                if (queuedNames.add(subK) && resolvedOrder.size + queue.size < maxDeps) {
                    queue.addLast(subK to subV)
                }
            }
        }

        val totalSteps = resolvedOrder.size + 1
        resolvedOrder.forEachIndexed { idx, dep ->
            val pct = 0.36f + 0.46f * ((idx + 1).toFloat() / totalSteps.toFloat())
            onProgress("download", pct, "正在安装依赖 (${idx + 1}/$totalSteps)：${dep.name}@${dep.version}")
            val (ok, err) = unpackResolvedPkg(dep, verifyRequire = false)
            if (!ok) {
                onProgress("error", 0f, err)
                return ToolOutput(false, err, err)
            }
        }

        onProgress("extract", 0.86f, "正在安装并校验主模块 ${rootPkg.name}@${rootPkg.version}…")
        val (rootOk, rootResultOrErr) = unpackResolvedPkg(rootPkg, verifyRequire = true)
        if (!rootOk) {
            onProgress("error", 0f, rootResultOrErr)
            return ToolOutput(false, rootResultOrErr, rootResultOrErr)
        }

        val rootDir = File(nmRoot, clean)
        val list = listInstalledPackages().filter { it["pkg"] != clean }.toMutableList()
        list.add(linkedMapOf("pkg" to clean, "version" to rootPkg.version, "installedAt" to System.currentTimeMillis()))
        registryFile().writeText(JsonCodec.write(list))
        onProgress("done", 1f, "已安装 ${rootPkg.name}@${rootPkg.version}")
        return ToolOutput(
            true,
            "已安装 ${rootPkg.name}@${rootPkg.version}",
            "Installed pure JS library ${rootPkg.name}@${rootPkg.version} into ${rootDir.absolutePath} (deps=${resolvedOrder.size}, entry=$rootResultOrErr)."
        )
    }

    private val npmPkgRx = Regex("""^(@[a-z0-9._-]+/)?[a-z0-9._-]+$""")

    fun isValidNpmPkgName(pkg: String): Boolean {
        if (pkg.isBlank() || pkg.contains("..") || pkg.contains("\\") || pkg.startsWith(".")) return false
        return npmPkgRx.matches(pkg)
    }

    fun removeTool(args: Map<String, Any?>): ToolOutput {
        val pkg = HarnessCore.mapStr(args, "pkg").ifEmpty { HarnessCore.mapStr(args, "name") }.trim().lowercase()
        if (!isValidNpmPkgName(pkg)) {
            return ToolOutput(false, "remove_tool invalid pkg", "Error: invalid package name '$pkg'.")
        }
        val target = HarnessCore.inside(nodeModulesDir(), pkg)
            ?: return ToolOutput(false, "remove_tool blocked", "Error: package path escapes node_modules.")
        target.deleteRecursively()
        val list = listInstalledPackages().filter { it["pkg"] != pkg }
        registryFile().writeText(JsonCodec.write(list))
        return ToolOutput(true, "removed $pkg", "Removed $pkg from local node_modules.")
    }

    // ── Live Diagnostics & Self-Check ─────────────────────────────────────────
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
        val storageMode = if (activeInfo?.safUri?.isNotBlank() == true) "SAF 外部目录" else "App 私有工作区"
        return DeviceProfile(
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" },
            model = Build.MODEL.orEmpty().ifBlank { "Device" },
            brand = Build.BRAND.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            abi = System.getProperty("os.arch") ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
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
