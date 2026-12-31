package com.dra.app.harness

import java.io.File

/**
 * Single source of truth for access tiers (`guarded` vs `free`), tool action classes,
 * internal exempt state tools, pending approval coordination, and audit ledger (`files/turns/`).
 */
object AccessTier {
    const val READ_ONLY = "read_only"
    const val GUARDED = "guarded"
    const val FREE = "free"

    const val ACT_FS_READ = "fs.read"
    const val ACT_FS_WRITE = "fs.write"
    const val ACT_NET = "net"
    const val ACT_SHELL = "shell"
    const val ACT_SYSTEM = "system"

    val ALL_ACTS = setOf(ACT_FS_READ, ACT_FS_WRITE, ACT_NET, ACT_SHELL, ACT_SYSTEM)

    /** Internal state tools that never mutate user workspace files or external apps silently. */
    val ASK_EXEMPT = setOf(
        "todo_write", "score_options", "expert_panel",
        "subagent_start", "subagent_send", "ask_user", "list_tools"
    )

    private val READONLY_CONTROL_ACTIONS = setOf(
        "screen", "info", "windows", "apps", "clip", "inspect", "read", "status", "list", "get", "query", "snapshot",
        "observe", "zoom", "close_virtual"
    )

    /** Whether a device/browser control call is purely read-only (safe without interactive approval in GUARDED mode). */
    fun isReadOnlyControlCall(toolName: String, args: Map<String, Any?>): Boolean {
        if (toolName == "desktop_ground") return true
        if (toolName !in setOf("computer_control", "browser_control", "phone_use")) return false
        val act = HarnessCore.mapStr(args, "action").ifBlank { HarnessCore.mapStr(args, "op") }.trim().lowercase()
        return act in READONLY_CONTROL_ACTIONS
    }

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        READ_ONLY, "readonly", "ro", "strict" -> READ_ONLY
        FREE, "full", "full_access", "auto", "privileged" -> FREE
        else -> GUARDED
    }

    /** Whether [act] requires interactive confirmation in [tier]. Fail-closed for unknown actions. */
    fun confirm(tier: String, act: String): Boolean {
        if (act !in ALL_ACTS) return true
        return when (normalize(tier)) {
            FREE -> false
            READ_ONLY -> act != ACT_FS_READ
            else -> act == ACT_FS_WRITE || act == ACT_SHELL || act == ACT_SYSTEM
        }
    }

    /** Final gate decision. If confirmation is required and [asked] is null (UI unavailable/cancelled), deny. */
    fun allowed(tier: String, act: String, asked: Boolean?): Boolean =
        if (!confirm(tier, act)) true else asked == true

    fun mustAsk(
        toolName: String,
        act: String,
        tier: String,
        toolKnown: Boolean,
        args: Map<String, Any?> = emptyMap()
    ): Boolean {
        if (!toolKnown || act !in ALL_ACTS) return true
        if (!confirm(tier, act)) return false
        if (toolName in ASK_EXEMPT) return false
        if (isReadOnlyControlCall(toolName, args)) return false
        return true
    }

    /** External untrusted-source tools whose output can carry prompt injections. */
    private val UNTRUSTED_NETWORK_TOOLS = setOf(
        "web_search", "web_fetch", "page_recipes", "tech_hot",
        "video_analyze", "video_fastlook", "download_job", "mcp_call"
    )

    private val UNTRUSTED_DOC_EXTS = setOf(
        ".html", ".htm", ".pdf", ".docx", ".doc", ".eml", ".ics", ".txt", ".csv"
    )

    /** Returns a human-readable untrusted source label if calling [toolName] ingests external/untrusted content. */
    fun untrustedSourceTag(toolName: String, args: Map<String, Any?> = emptyMap()): String? {
        if (toolName in UNTRUSTED_NETWORK_TOOLS) return toolName
        if (toolName.startsWith("mcp__")) return toolName
        if (toolName == "read_file" || toolName == "read_table") {
            val path = HarnessCore.mapStr(args, "path").trim().lowercase()
            if (path.contains("/download") || path.contains("shared_inbox") || path.startsWith("/sdcard")) {
                return "$toolName(${HarnessCore.mapStr(args, "path").substringAfterLast('/')})"
            }
            if (UNTRUSTED_DOC_EXTS.any { path.endsWith(it) }) {
                return "$toolName(${HarnessCore.mapStr(args, "path").substringAfterLast('/')})"
            }
        }
        return null
    }

    private val IRREVERSIBLE_KEYWORDS = listOf(
        "付款", "支付", "转账", "买单", "结账", "下单", "提现", "充值", "退款", "确认支付", "免密",
        "发送", "群发", "发布", "发表", "寄出", "提交订单",
        "删除", "清空", "销毁", "移除", "注销", "退群", "解绑",
        "卸载", "格式化", "恢复出厂",
        "pay", "payment", "checkout", "transfer", "withdraw", "purchase", "order", "refund",
        "send", "publish", "post", "submit", "broadcast",
        "delete", "remove", "erase", "wipe", "uninstall", "destroy", "drop table"
    )

    private val PAYMENT_OR_SYSTEM_PACKAGES = setOf(
        "com.eg.android.alipaygphone", "com.tencent.mm", "com.unionpay",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.miui.packageinstaller"
    )

    private val DESTRUCTIVE_SHELL_RX = Regex(
        """(^|\s|;|&|\|)(rm\s+-[a-z]*[rf]|rmdir|unlink|shred|mkfs|dd\s+if=|pm\s+uninstall|am\s+force-stop|curl\s+.*-X\s*(POST|DELETE|PUT)|wget\s+--post)""",
        RegexOption.IGNORE_CASE
    )

    /** Evaluates whether a tool call executes an irreversible action or is influenced by untrusted external data. */
    fun evaluateRisk(
        toolName: String,
        act: String,
        args: Map<String, Any?>,
        taintedSource: String?
    ): RiskEvaluation {
        if (isReadOnlyControlCall(toolName, args) || toolName in ASK_EXEMPT || act == ACT_FS_READ) {
            return RiskEvaluation(RiskClass.SAFE, emptyList(), false, false)
        }
        val reasons = ArrayList<String>()
        var irreversible = false
        val argBlob = JsonCodec.write(args)
        val argLower = argBlob.lowercase()

        when (toolName) {
            "delete_file", "remove_tool", "memory_delete", "job_kill" -> {
                irreversible = true
                reasons += "Destructive/removal operation ($toolName)"
            }
            "shell", "run_python", "run_js", "job_start" -> {
                if (DESTRUCTIVE_SHELL_RX.containsMatchIn(argBlob) ||
                    argLower.contains("os.remove") || argLower.contains("shutil.rmtree") ||
                    argLower.contains("unlink(") || argLower.contains("fs.rm")
                ) {
                    irreversible = true
                    reasons += "Potentially destructive command/script"
                }
            }
            "computer_control", "browser_control", "quick_app_action", "desktop_recover", "phone_use" -> {
                val ctrlAct = HarnessCore.mapStr(args, "action").ifBlank { HarnessCore.mapStr(args, "op") }.lowercase()
                val textBlob = listOf(
                    HarnessCore.mapStr(args, "text"),
                    HarnessCore.mapStr(args, "target"),
                    HarnessCore.mapStr(args, "label"),
                    HarnessCore.mapStr(args, "app"),
                    HarnessCore.mapStr(args, "package"),
                    HarnessCore.mapStr(args, "url"),
                    argBlob
                ).joinToString(" ").lowercase()
                val isMutatingUi = ctrlAct in setOf("click", "tap", "long_click", "type", "input", "paste", "press", "submit", "eval", "js", "script", "batch") ||
                    toolName == "quick_app_action"
                if (isMutatingUi && IRREVERSIBLE_KEYWORDS.any { textBlob.contains(it) }) {
                    irreversible = true
                    reasons += "Irreversible UI/app action (pay/send/delete/uninstall)"
                }
                if (isMutatingUi && PAYMENT_OR_SYSTEM_PACKAGES.any { textBlob.contains(it) }) {
                    irreversible = true
                    reasons += "Sensitive payment/system package interaction"
                }
            }
        }

        val untrustedDrivingControlOrShell = !taintedSource.isNullOrBlank() &&
            (act == ACT_SHELL || act == ACT_SYSTEM || toolName == "delete_file" || toolName == "remove_tool")
        if (untrustedDrivingControlOrShell) {
            reasons += "External untrusted source active ($taintedSource)"
        }

        val riskClass = when {
            irreversible -> RiskClass.IRREVERSIBLE
            untrustedDrivingControlOrShell || act == ACT_SHELL || act == ACT_SYSTEM || act == ACT_FS_WRITE -> RiskClass.MUTATING
            else -> RiskClass.SAFE
        }
        return RiskEvaluation(
            riskClass = riskClass,
            reasons = reasons,
            taintedByUntrustedInput = untrustedDrivingControlOrShell,
            forceHardConfirmInGuarded = irreversible || untrustedDrivingControlOrShell
        )
    }
}

enum class RiskClass { SAFE, MUTATING, IRREVERSIBLE }

data class RiskEvaluation(
    val riskClass: RiskClass,
    val reasons: List<String>,
    val taintedByUntrustedInput: Boolean,
    val forceHardConfirmInGuarded: Boolean
)

enum class ApprovalOutcome {
    ALLOW_ONCE,
    ALLOW_TOOL_SESSION,
    DENY
}

data class PendingApproval(
    val id: String,
    val tool: String,
    val act: String,
    val title: String,
    val detail: String,
    val paths: List<String> = emptyList(),
    val previewDiff: String = "",
    val riskClass: RiskClass = RiskClass.MUTATING,
    val riskReasons: List<String> = emptyList(),
    val taintSource: String = "",
    val allowSessionBypass: Boolean = true,
    val countdownAutoAllowSec: Int = 0
)

data class GateAuditEntry(
    val tool: String,
    val act: String,
    val tier: String,
    val asked: Boolean,
    val ok: Boolean,
    val ts: Long,
    val risk: String = "safe",
    val note: String = ""
)

data class DailyUsageBar(
    val dayKey: String,     // "2026-11-26"
    val label: String,      // "11/26"
    val turns: Int,
    val activityPct: Int,   // normalized 0..100 relative bar height
    val tokens: Int = 0
)

/**
 * Writes lightweight runtime audit logs under `<filesDir>/turns/turns.jsonl`
 * so tool dispatch, tier gate decisions, and sent tool rosters are verifiable on-device.
 */
object TurnsLedger {
    private val lock = Any()
    private var dir: File? = null
    private const val MAX_BYTES = 400_000L
    private const val KEEP_LINES = 240

    fun open(root: File) = synchronized(lock) {
        try {
            val d = File(root, "turns")
            if (!d.exists()) d.mkdirs()
            dir = d
        } catch (_: Exception) { dir = null }
    }

    fun recordTurn(lane: String, model: String, tier: String, round: Int, toolNames: List<String>) {
        line(linkedMapOf(
            "k" to "turn",
            "lane" to lane,
            "model" to model,
            "tier" to tier,
            "round" to round,
            "n" to toolNames.size,
            "tools" to toolNames
        ))
    }

    fun recordCall(lane: String, tool: String, step: String) {
        line(linkedMapOf(
            "k" to "call",
            "lane" to lane,
            "tool" to tool,
            "step" to step.replace("\n", " ").take(80)
        ))
    }

    fun recordGate(
        tool: String,
        act: String,
        tier: String,
        asked: Boolean,
        ok: Boolean,
        risk: String = "mutating",
        note: String = ""
    ) {
        val m = linkedMapOf<String, Any?>(
            "k" to "gate",
            "tool" to tool,
            "act" to act,
            "tier" to tier,
            "asked" to asked,
            "ok" to ok,
            "risk" to risk
        )
        if (note.isNotBlank()) m["note"] = note.take(180)
        line(m)
    }

    fun recentGates(limit: Int = 12): List<GateAuditEntry> = synchronized(lock) {
        val d = dir ?: return emptyList()
        val f = File(d, "turns.jsonl")
        if (!f.isFile) return emptyList()
        val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
        val out = ArrayList<GateAuditEntry>(limit)
        for (raw in lines.asReversed()) {
            if (out.size >= limit) break
            val m = JsonCodec.parseMap(raw)
            if (HarnessCore.mapStr(m, "k") != "gate") continue
            out.add(
                GateAuditEntry(
                    tool = HarnessCore.mapStr(m, "tool"),
                    act = HarnessCore.mapStr(m, "act"),
                    tier = HarnessCore.mapStr(m, "tier", AccessTier.GUARDED),
                    asked = HarnessCore.mapBool(m, "asked", false),
                    ok = HarnessCore.mapBool(m, "ok", true),
                    ts = (m["t"] as? Number)?.toLong() ?: 0L,
                    risk = HarnessCore.mapStr(m, "risk", "safe"),
                    note = HarnessCore.mapStr(m, "note")
                )
            )
        }
        return out
    }

    fun recordDailyUsage(
        turnsDelta: Int = 1,
        weightUnits: Int = 1,
        tokensDelta: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): Unit = synchronized(lock) {
        val d = dir ?: return
        val f = File(d, "daily_usage.json")
        val dayKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(nowMs))
        val cur = runCatching { JsonCodec.parseMap(f.readText()) }.getOrDefault(emptyMap()).toMutableMap()
        val existing = (cur[dayKey] as? Map<*, *>).orEmpty()
        val nextTurns = HarnessCore.mapInt(existing, "turns", 0) + turnsDelta.coerceAtLeast(0)
        val nextWeight = HarnessCore.mapInt(existing, "weight", 0) + weightUnits.coerceAtLeast(1)
        val nextTokens = HarnessCore.mapInt(existing, "tokens", 0) + tokensDelta.coerceAtLeast(0)
        cur[dayKey] = linkedMapOf("turns" to nextTurns, "weight" to nextWeight, "tokens" to nextTokens)
        // Retain latest 21 days only
        val sortedKeys = cur.keys.sorted()
        if (sortedKeys.size > 21) {
            sortedKeys.dropLast(21).forEach { cur.remove(it) }
        }
        runCatching { f.writeText(JsonCodec.write(cur), Charsets.UTF_8) }
    }

    fun last7DaysActivity(nowMs: Long = System.currentTimeMillis()): List<DailyUsageBar> = synchronized(lock) {
        val d = dir
        val rawMap = if (d != null) {
            val f = File(d, "daily_usage.json")
            if (f.isFile) runCatching { JsonCodec.parseMap(f.readText()) }.getOrDefault(emptyMap()) else emptyMap()
        } else emptyMap()
        val keyFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val lblFmt = java.text.SimpleDateFormat("MM/dd", java.util.Locale.US)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        data class DayRaw(val dk: String, val lbl: String, val turns: Int, val weight: Int, val tokens: Int)
        val entries = ArrayList<DayRaw>(7)
        var maxMetric = 0L
        var useTokenScale = false
        for (offset in 6 downTo 0) {
            val c = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -offset) }
            val dt = c.time
            val dk = keyFmt.format(dt)
            val lbl = lblFmt.format(dt)
            val rec = (rawMap[dk] as? Map<*, *>).orEmpty()
            val turns = HarnessCore.mapInt(rec, "turns", 0)
            val weight = HarnessCore.mapInt(rec, "weight", turns)
            val tokens = HarnessCore.mapInt(rec, "tokens", 0)
            if (tokens > 0) useTokenScale = true
            entries.add(DayRaw(dk, lbl, turns, weight, tokens))
        }
        for (e in entries) {
            val m = if (useTokenScale) e.tokens.toLong().coerceAtLeast(if (e.turns > 0) e.weight.toLong() * 120L else 0L) else e.weight.toLong()
            if (m > maxMetric) maxMetric = m
        }
        val denom = maxMetric.coerceAtLeast(1L)
        entries.map { e ->
            val metric = if (useTokenScale) e.tokens.toLong().coerceAtLeast(if (e.turns > 0) e.weight.toLong() * 120L else 0L) else e.weight.toLong()
            val pct = if (metric <= 0L) 0 else ((metric * 100.0) / denom).toInt().coerceIn(8, 100)
            DailyUsageBar(dayKey = e.dk, label = e.lbl, turns = e.turns, activityPct = pct, tokens = e.tokens)
        }
    }

    fun wipe() = synchronized(lock) {
        try {
            dir?.listFiles()?.forEach { it.delete() }
        } catch (e: Exception) {
            DraLog.w("TurnsLedger", "Failed to wipe audit dir", e)
        }
    }

    private fun line(map: LinkedHashMap<String, Any?>) = synchronized(lock) {
        val d = dir ?: return
        val f = File(d, "turns.jsonl")
        try {
            map["t"] = System.currentTimeMillis()
            f.appendText(JsonCodec.write(map) + "\n")
            if (f.length() > MAX_BYTES) {
                val keep = f.readLines().takeLast(KEEP_LINES)
                f.writeText(keep.joinToString("\n") + "\n")
            }
        } catch (e: Exception) {
            DraLog.w("TurnsLedger", "Failed to append audit record", e)
        }
    }
}

/**
 * JVM-safe warning logger that routes to Android `Log.w` on device and `System.err` in host unit tests.
 */
object DraLog {
    fun w(tag: String, msg: String, err: Throwable? = null) {
        val line = if (err != null) "$msg: ${err.javaClass.simpleName}: ${err.message}" else msg
        try {
            android.util.Log.w(tag, line, err)
        } catch (_: Throwable) {
            // Host JVM unit tests throw "Method w in android.util.Log not mocked"; mirror to stderr.
            System.err.println("W/$tag: $line")
        }
    }
}
