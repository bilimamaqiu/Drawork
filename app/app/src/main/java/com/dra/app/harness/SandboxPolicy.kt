package com.dra.app.harness

import java.io.File
import java.util.concurrent.ConcurrentLinkedDeque

enum class SandboxMode(
    val wireId: String,
    val labelZh: String,
    val labelEn: String
) {
    READ_ONLY("read_only", "只读", "Read-Only"),
    WORKSPACE_WRITE("workspace_write", "工作区内可修改", "Workspace Write"),
    FULL_ACCESS("full_access", "完全访问", "Full Access");

    companion object {
        fun fromRaw(raw: String?): SandboxMode = when (raw?.trim()?.lowercase()) {
            "read_only", "readonly", "ro", "strict" -> READ_ONLY
            "full_access", "full", "free", "auto", "privileged" -> FULL_ACCESS
            else -> WORKSPACE_WRITE
        }
    }
}

data class SandboxDecision(
    val allowed: Boolean,
    val mode: SandboxMode,
    val reasonZh: String = "",
    val reasonEn: String = ""
)

data class SandboxAuditEntry(
    val id: String,
    val ts: Long,
    val sessionId: String,
    val toolName: String,
    val mode: SandboxMode,
    val allowed: Boolean,
    val target: String,
    val reason: String
)

/**
 * Enforces the 3-tier execution sandbox (`READ_ONLY`, `WORKSPACE_WRITE`, `FULL_ACCESS`):
 * - Prevents workspace escape and blocks private keystore/prefs paths
 * - Strips API keys / secret tokens from subprocess environments
 * - Records live audit entries for the GUI Execution Control Center
 */
object SandboxPolicy {

    private val auditRing = ConcurrentLinkedDeque<SandboxAuditEntry>()

        private val SENSITIVE_KEYSTORE_FRAGMENTS = listOf(
            "/shared_prefs", "/databases/", "mcp_servers.json", "mcp_memory.json",
            "dra_auth_sec", "dra_e2ee_pair", "dra_byok", "dra_backends_sec",
            "backends_state.json", ".credentials.yaml", "/.dsh/", "/.codex/",
            "/.agy/", "/.claude/", "claude_config", "codex_home/auth.json",
            "drule/state.json", "phoneuse_config.json", "/skills_sdk/",
            "/linux_container/", "/checkpoints/", "budget_ledger.json",
            "dra_net_proxy", "dra_kernel_v1", "dra_mcp_meta", "dra_profile_prefs",
            "dra_workspaces", "dra_adb_rsa"
        )

    private val DESTRUCTIVE_SHELL_RX = Regex("""(?:^|[;&|\s])(?:rm|unlink|shred|truncate|mv\s+.*>/dev/null|>\s*['"]?/)""", RegexOption.IGNORE_CASE)

    private val APP_DATA_PATH_RX = Regex("""(?:/data/data/|/data/user/\d+/)com\.dra\.app[^\s'"`;|&><]*""", RegexOption.IGNORE_CASE)

    private fun normalizePathLexical(raw: String): String {
        val stripped = raw.trim().removePrefix("file://").replace('\\', '/')
        val collapsed = stripped.replace(Regex("""/+"""), "/")
        val isAbs = collapsed.startsWith("/")
        val out = ArrayDeque<String>()
        for (seg in collapsed.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> if (out.isNotEmpty() && out.last() != "..") out.removeLast() else if (!isAbs) out.addLast("..")
                else -> out.addLast(seg)
            }
        }
        val joined = out.joinToString("/")
        return if (isAbs) "/$joined" else joined
    }

    /** True if path/cmd targets an internal keystore or encrypted pref file outside normal workspaces. */
    fun isKeystoreTarget(raw: String, workspaceRoot: File? = null): Boolean {
        val low = raw.trim().lowercase().replace('\\', '/').replace(Regex("""/+"""), "/")
        if (low.isBlank()) return false
        if (SENSITIVE_KEYSTORE_FRAGMENTS.any { it in low }) return true
        val wsCanon = workspaceRoot?.let { runCatching { normalizePathLexical(it.canonicalPath.lowercase()) }.getOrNull() }.orEmpty()
        // Inspect every matched app-data path independently after lexical normalization so `workshop/../` cannot evade checks.
        for (m in APP_DATA_PATH_RX.findAll(low)) {
            val seg = normalizePathLexical(m.value.trimEnd('/', '.', ',', ')')).lowercase()
            if (SENSITIVE_KEYSTORE_FRAGMENTS.any { it in seg }) return true
            val inWs = (wsCanon.isNotBlank() && (seg == wsCanon || seg.startsWith("$wsCanon/"))) ||
                seg.contains("/files/workshop/") || seg.endsWith("/files/workshop") ||
                seg.contains("/files/workspaces/") || seg.endsWith("/files/workspaces")
            if (!inWs) return true
        }
        return false
    }

    private val EXTERNAL_SYSTEM_PREFIXES = listOf(
        "/sdcard", "/storage/emulated", "/storage/self", "/data/local/tmp",
        "/data/data", "/data/user", "/system/", "/vendor/", "/proc/", "/sys/", "/dev/", "/etc/"
    )

    private val SENSITIVE_ENV_FRAGMENTS = listOf(
        "API_KEY", "SECRET", "TOKEN", "PASSWORD", "PASSWD", "AUTH", "CREDENTIAL", "COOKIE", "KEYSTORE"
    )

    private val WRITE_OR_MUTATE_TOOLS = setOf(
        "write_file", "edit_file", "delete_file", "move_file", "export_file",
        "git_commit", "run_python", "run_js", "shell",
        "job_start", "job_kill", "install_tool", "remove_tool",
        "memory_save", "memory_delete", "schedule_task",
        "computer_control", "browser_control", "quick_app_action", "desktop_recover"
    )

    private val EXTERNAL_PATH_ESCAPE_SHELL_RX = Regex(
        """(?:/sdcard|/storage/emulated|/storage/self|/data/local/tmp|/data/data|/data/user|/etc/|/system/|/vendor/|/proc/|(?:^|[\s'"=/])\.\./|\${'$'}HOME\b|~/|file://)""",
        RegexOption.IGNORE_CASE
    )

    private val SCRIPT_SENSITIVE_ESCAPE_RX = Regex(
        """(?:/shared_prefs|/databases/|/data/data/|/data/user/|dra_byok|dra_adb_rsa|dra_backends_sec|mcp_servers\.json|mcp_memory\.json|drule/state\.json)""",
        RegexOption.IGNORE_CASE
    )

    fun audit(
        sessionId: String,
        toolName: String,
        mode: SandboxMode,
        allowed: Boolean,
        target: String,
        reason: String
    ) {
        val entry = SandboxAuditEntry(
            id = "sb_${System.currentTimeMillis()}_${(Math.random() * 900 + 100).toInt()}",
            ts = System.currentTimeMillis(),
            sessionId = sessionId,
            toolName = toolName,
            mode = mode,
            allowed = allowed,
            target = target.take(100),
            reason = reason.take(180)
        )
        auditRing.addFirst(entry)
        while (auditRing.size > 120) {
            auditRing.pollLast()
        }
    }

    fun recentAudits(limit: Int = 40): List<SandboxAuditEntry> =
        auditRing.take(limit.coerceIn(1, 120))

    private val scopedMode = ThreadLocal<SandboxMode?>()

    fun <T> withSandboxMode(mode: SandboxMode, block: () -> T): T {
        val prev = scopedMode.get()
        scopedMode.set(mode)
        return try {
            block()
        } finally {
            if (prev == null) scopedMode.remove() else scopedMode.set(prev)
        }
    }

    fun isCurrentThreadFullAccess(): Boolean = scopedMode.get() == SandboxMode.FULL_ACCESS

    fun clearAudits() {
        auditRing.clear()
    }

    /** Strips sensitive credentials from child process environments. */
    fun sanitizeEnv(env: MutableMap<String, String>) {
        val keys = env.keys.toList()
        for (k in keys) {
            val upper = k.uppercase()
            if (SENSITIVE_ENV_FRAGMENTS.any { upper.contains(it) }) {
                env.remove(k)
            }
        }
    }

    private fun checkScriptPolicy(mode: SandboxMode, toolName: String, args: Map<String, Any?>): SandboxDecision? {
        if (toolName != "run_python" && toolName != "run_js") return null
        val codeRaw = HarnessCore.mapStr(args, "code").ifBlank { HarnessCore.mapStr(args, "script") }
        val folded = codeRaw.replace("+", "").replace("'", "").replace("\"", "")
        if (SCRIPT_SENSITIVE_ESCAPE_RX.containsMatchIn(folded)) {
            return SandboxDecision(
                allowed = false,
                mode = mode,
                reasonZh = "应用层策略拦截：脚本代码疑似访问应用私有密钥或状态目录（非 OS 沙箱）。",
                reasonEn = "App-level policy blocked script referencing private keystore or app state paths (not an OS sandbox)."
            )
        }
        if (mode == SandboxMode.WORKSPACE_WRITE && EXTERNAL_PATH_ESCAPE_SHELL_RX.containsMatchIn(codeRaw)) {
            return SandboxDecision(
                allowed = false,
                mode = mode,
                reasonZh = "「工作区内可修改」策略拦截脚本中的工作区外路径（注：非 OS 级隔离）。",
                reasonEn = "Workspace-Write policy blocked out-of-workspace path in script (app-level policy, not OS sandbox)."
            )
        }
        return null
    }

    fun evaluateToolCall(
        mode: SandboxMode,
        toolName: String,
        act: String,
        args: Map<String, Any?>,
        workspaceRoot: File?,
        isSafWorkspace: Boolean = false
    ): SandboxDecision {
        // 1. Keystore protection & Full-Access pass-through
        val pathArg = HarnessCore.mapStr(args, "path").ifBlank { HarnessCore.mapStr(args, "target") }
        val cmdOrCode = listOf(
            HarnessCore.mapStr(args, "command"),
            HarnessCore.mapStr(args, "cmd"),
            HarnessCore.mapStr(args, "code"),
            HarnessCore.mapStr(args, "script"),
            HarnessCore.mapStr(args, "url"),
            HarnessCore.mapStr(args, "cwd"),
            HarnessCore.mapStr(args, "dir"),
            HarnessCore.mapStr(args, "file"),
            pathArg,
            HarnessCore.mapStr(args, "src"),
            HarnessCore.mapStr(args, "dst"),
            HarnessCore.mapStr(args, "source"),
            HarnessCore.mapStr(args, "dest"),
            HarnessCore.mapStr(args, "from"),
            HarnessCore.mapStr(args, "to")
        ).joinToString(" ").lowercase()

        if (isKeystoreTarget(cmdOrCode, workspaceRoot)) {
            return SandboxDecision(
                allowed = false,
                mode = mode,
                reasonZh = "沙箱保护：禁止访问或修改应用私有密钥/数据库文件，请通过设置面板操作。",
                reasonEn = "Sandbox protection: access to private keystore/database files is not permitted."
            )
        }

        if (mode == SandboxMode.FULL_ACCESS) {
            checkScriptPolicy(mode, toolName, args)?.let { return it }
            return SandboxDecision(allowed = true, mode = mode)
        }

        // 2. READ_ONLY blocks all mutating, runtime, shell, arbitrary skill scripts, and UI control tools
        if (mode == SandboxMode.READ_ONLY) {
            val isRoControl = AccessTier.isReadOnlyControlCall(toolName, args)
            val isSkillExec = toolName.startsWith("skill__")
            val isAllowedRo = !isSkillExec && (
                toolName in AccessTier.ASK_EXEMPT ||
                    (!isRoControl && act == AccessTier.ACT_FS_READ) ||
                    isRoControl ||
                    toolName in setOf("read_file", "read_table", "list_dir", "search_text", "diff", "git_status", "git_diff", "git_log", "memory_get", "memory_list", "list_scheduled_tasks", "now", "calc", "web_search", "web_fetch", "page_recipes", "tech_hot", "video_fastlook", "video_analyze")
                )
            if (!isAllowedRo && (isSkillExec || toolName in WRITE_OR_MUTATE_TOOLS || act != AccessTier.ACT_FS_READ)) {
                return SandboxDecision(
                    allowed = false,
                    mode = mode,
                    reasonZh = "当前处于「只读」沙箱模式，已拦截写入或系统执行工具 `$toolName`。",
                    reasonEn = "Sandbox is in Read-Only mode; mutating/execution tool '$toolName' is blocked."
                )
            }
        }

        // 3. WORKSPACE_WRITE prevents path escapes outside workspace and external raw /sdcard mutation
        if (mode == SandboxMode.WORKSPACE_WRITE) {
            val pathsToCheck = listOf(
                pathArg,
                HarnessCore.mapStr(args, "src"),
                HarnessCore.mapStr(args, "dst"),
                HarnessCore.mapStr(args, "source"),
                HarnessCore.mapStr(args, "dest"),
                HarnessCore.mapStr(args, "file"),
                HarnessCore.mapStr(args, "dir"),
                HarnessCore.mapStr(args, "cwd"),
                HarnessCore.mapStr(args, "from"),
                HarnessCore.mapStr(args, "to")
            ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (toolName in setOf("read_file", "write_file", "edit_file", "delete_file", "move_file", "read_table", "export_file", "list_dir", "search_text", "diff", "git_status", "git_diff", "git_log", "run_python", "run_js") && pathsToCheck.isNotEmpty()) {
                for (p in pathsToCheck) {
                    val pNorm = normalizePathLexical(p).lowercase()
                    val isSysBlocked = EXTERNAL_SYSTEM_PREFIXES.any { pNorm == it.trimEnd('/') || pNorm.startsWith(it) }
                    if (isSysBlocked) {
                        return SandboxDecision(
                            allowed = false,
                            mode = mode,
                            reasonZh = "「工作区内可修改」沙箱限制访问工作区外系统路径 ($p)，如需跨目录操作请切换「完全访问」。",
                            reasonEn = "Workspace-Write sandbox blocks paths outside active workspace ($p). Switch to Full Access if needed."
                        )
                    }
                    if (workspaceRoot != null && !isSafWorkspace) {
                        val candidate = if (pNorm.startsWith("/")) File(pNorm) else File(workspaceRoot, p)
                        val resolved = runCatching { candidate.canonicalPath }.getOrNull().orEmpty()
                        val rootCanon = runCatching { workspaceRoot.canonicalPath }.getOrNull().orEmpty()
                        if (resolved.isNotBlank() && rootCanon.isNotBlank() &&
                            resolved != rootCanon && !resolved.startsWith(rootCanon + File.separator)
                        ) {
                            return SandboxDecision(
                                allowed = false,
                                mode = mode,
                                reasonZh = "沙箱拦截越界路径跳转：$p",
                                reasonEn = "Sandbox blocked directory escape traversal: $p"
                            )
                        }
                    }
                }
            }
            if (toolName == "shell" || toolName == "job_start") {
                val rawCmd = HarnessCore.mapStr(args, "command").ifBlank { HarnessCore.mapStr(args, "cmd") }
                val wsPath = workspaceRoot?.path?.replace('\\', '/')?.trimEnd('/').orEmpty()
                val cmdForEscapeCheck = if (wsPath.isNotBlank() && !rawCmd.contains("..")) {
                    rawCmd.replace('\\', '/').replace(wsPath, ".")
                } else rawCmd
                if (EXTERNAL_PATH_ESCAPE_SHELL_RX.containsMatchIn(cmdForEscapeCheck)) {
                    return SandboxDecision(
                        allowed = false,
                        mode = mode,
                        reasonZh = "「工作区内可修改」沙箱拦截越界 Shell 路径访问，请限定在当前工作区相对路径或切换「完全访问」。",
                        reasonEn = "Workspace-Write sandbox blocked out-of-workspace shell path access. Use relative paths or Full Access."
                    )
                }
            }
        }

        checkScriptPolicy(mode, toolName, args)?.let { return it }

        return SandboxDecision(allowed = true, mode = mode)
    }
}
