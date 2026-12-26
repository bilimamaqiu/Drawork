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

internal object EngineGitShell {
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
                        val stageAll = HarnessCore.mapBool(args, "all", false)
                        val st = g.status().call()
                        if (stageAll || (st.added.isEmpty() && st.changed.isEmpty() && st.removed.isEmpty())) {
                            // Only auto-stage tracked/modified files unless `all=true` explicitly requested
                            if (stageAll || (st.modified.isEmpty() && st.missing.isEmpty())) {
                                g.add().addFilepattern(".").call()
                            } else {
                                g.add().setUpdate(true).addFilepattern(".").call()
                            }
                        }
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
                        val safeUri = HarnessCore.safeUrlWithPolicy(uri.trim(), allowPrivateLan = false, requireHttpsForPublic = true)
                            ?: return ToolOutput(false, "git clone blocked", "Blocked or unsafe Git repository URL (HTTPS public URLs only): $uri")
                        val folderName = args.getOrNull(1) ?: safeUri.trimEnd('/').substringAfterLast('/').removeSuffix(".git").ifBlank { "repo" }
                        val dest = HarnessCore.inside(repoDir, folderName)
                            ?: return ToolOutput(false, "git clone", "Invalid destination path: $folderName")
                        Git.cloneRepository().setURI(safeUri).setDirectory(dest).call().close()
                        ToolOutput(true, "git clone", "Cloned $safeUri into $folderName")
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
                        ToolOutput(true, "java version", EngineRuntimes.javaVersionSummary())
                    } else {
                        ToolOutput(
                            false,
                            "java CLI unavailable",
                            "Android runs Java bytecode in-process via ART JVM (Java ${EngineRuntimes.javaShortVersion()}), so standalone `java <main>` CLI is not present in /system/bin. Use `run_python`, `run_js`, or embedded JGit (`git_*`)."
                        )
                    }
                }
                cmd0 == "javac" -> {
                    ToolOutput(
                        false,
                        "javac CLI unavailable",
                        "Android ART JVM (Java ${EngineRuntimes.javaShortVersion()}) does not include the desktop `javac` compiler binary in /system/bin."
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
                        "java" to "/system/bin/app_process (Android ART JVM ${EngineRuntimes.javaShortVersion()})",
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
            timeoutMs: Long = EngineRuntimes.activeShellTimeoutMs,
            pyInlineExec: ((String) -> ToolOutput)? = null,
            jsInlineExec: ((String) -> ToolOutput)? = null,
            fullAccess: Boolean = SandboxPolicy.isCurrentThreadFullAccess()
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
                                    val next = if (fullAccess) {
                                        val f = File(target)
                                        if (f.isAbsolute) f.canonicalFile else File(curDir, target).canonicalFile
                                    } else {
                                        // Allow `cd sub && cd ..` as long as canonical destination stays within workspace `rootDir`.
                                        val cand = File(curDir, target).canonicalFile
                                        val rootCanon = rootDir.canonicalFile
                                        val rootPath = rootCanon.path
                                        if (cand.path == rootPath || cand.path.startsWith(rootPath + File.separator)) cand else null
                                    }
                                    if (next == null) return ToolOutput(false, "cd failed", "Invalid or outside-workspace directory: $target")
                                    if (!next.isDirectory) return ToolOutput(false, "cd failed", "No such directory: $target")
                                    curDir = next
                                }
                                continue
                            }
                            val built = resolveBuiltin(tok, curDir)
                            val out = built ?: execSystemShell(seg.text, curDir, timeoutMs, fullAccess = fullAccess)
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
            return execSystemShell(cmd, rootDir, timeoutMs, fullAccess = fullAccess)
        }

        private val DESTRUCTIVE_SHELL_FRAG = Regex("""(?:^|[;&|\s])(?:rm|unlink|shred|truncate)\b""", RegexOption.IGNORE_CASE)

        internal fun checkShellSandbox(cmd: String, fullAccess: Boolean = false, workspaceRoot: File? = null): String? {
            if (!SandboxPolicy.isKeystoreTarget(cmd, workspaceRoot)) return null
            return "Shell command blocked: access to private keystore/database files is not permitted."
        }

        internal fun execSystemShell(
            cmd: String,
            dir: File,
            timeoutMs: Long = EngineRuntimes.activeShellTimeoutMs,
            fullAccess: Boolean = false
        ): ToolOutput {
            checkShellSandbox(cmd, fullAccess = fullAccess, workspaceRoot = dir)?.let {
                return ToolOutput(false, "shell sandbox blocked", it)
            }
            return try {
                val safeTimeout = timeoutMs.coerceIn(2_000L, 120_000L)
                val pb = ProcessBuilder("/system/bin/sh", "-c", cmd).apply {
                    directory(dir)
                    redirectErrorStream(true)
                    SandboxPolicy.sanitizeEnv(environment())
                }
                val p = pb.start()
                try {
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
                        LinuxContainerArchives.killProcessTree(p)
                        runCatching { p.inputStream.close() }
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
                } catch (ie: InterruptedException) {
                    LinuxContainerArchives.killProcessTree(p)
                    runCatching { p.inputStream.close() }
                    Thread.currentThread().interrupt()
                    ToolOutput(false, "shell interrupted", "Shell command interrupted and terminated.")
                }
            } catch (e: Exception) {
                ToolOutput(false, "shell failed", "Shell error: ${e.message ?: e.javaClass.simpleName}")
            }
        }


        fun inspectGitRepo(dir: File, commitLimit: Int = 20): EngineRuntimes.GitRepoSnapshot {
            val gitDir = File(dir, ".git")
            if (!gitDir.exists()) {
                return EngineRuntimes.GitRepoSnapshot(isRepo = false, repoPath = dir.absolutePath)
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
                            EngineRuntimes.GitCommitInfo(
                                sha = rev.name.take(7),
                                message = rev.shortMessage,
                                author = rev.authorIdent?.name.orEmpty(),
                                timeMs = rev.commitTime.toLong() * 1000L
                            )
                        }
                    }.getOrDefault(emptyList())
                    val diff = computeGitDiffText(g, dir, untracked, commits.isNotEmpty())
                    EngineRuntimes.GitRepoSnapshot(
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
                EngineRuntimes.GitRepoSnapshot(isRepo = true, repoPath = dir.absolutePath, error = e.message ?: e.javaClass.simpleName)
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
