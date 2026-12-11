package com.dra.app.harness

import java.io.File

/**
 * Single source of truth for access tiers (`guarded` vs `free`), tool action classes,
 * internal exempt state tools, pending approval coordination, and audit ledger (`files/turns/`).
 */
object AccessTier {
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
        "screen", "info", "windows", "apps", "clip", "inspect", "read", "status", "list", "get", "query", "snapshot"
    )

    /** Whether a device/browser control call is purely read-only (safe without interactive approval in GUARDED mode). */
    fun isReadOnlyControlCall(toolName: String, args: Map<String, Any?>): Boolean {
        if (toolName == "desktop_ground") return true
        if (toolName !in setOf("computer_control", "browser_control")) return false
        val act = HarnessCore.mapStr(args, "action").ifBlank { HarnessCore.mapStr(args, "op") }.trim().lowercase()
        return act in READONLY_CONTROL_ACTIONS
    }

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        FREE, "full", "auto" -> FREE
        else -> GUARDED
    }

    /** Whether [act] requires interactive confirmation in [tier]. Fail-closed for unknown actions. */
    fun confirm(tier: String, act: String): Boolean {
        if (act !in ALL_ACTS) return true
        return when (normalize(tier)) {
            FREE -> false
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
}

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
    val previewDiff: String = ""
)

data class GateAuditEntry(
    val tool: String,
    val act: String,
    val tier: String,
    val asked: Boolean,
    val ok: Boolean,
    val ts: Long
)

data class DailyUsageBar(
    val dayKey: String,     // "2026-11-26"
    val label: String,      // "11/26"
    val turns: Int,
    val activityPct: Int    // normalized 0..100 relative bar height (never exposes raw token counts)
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

    fun recordGate(tool: String, act: String, tier: String, asked: Boolean, ok: Boolean) {
        line(linkedMapOf(
            "k" to "gate",
            "tool" to tool,
            "act" to act,
            "tier" to tier,
            "asked" to asked,
            "ok" to ok
        ))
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
                    ts = (m["t"] as? Number)?.toLong() ?: 0L
                )
            )
        }
        return out
    }

    fun recordDailyUsage(turnsDelta: Int = 1, weightUnits: Int = 1, nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val d = dir ?: return
        val f = File(d, "daily_usage.json")
        val dayKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(nowMs))
        val cur = runCatching { JsonCodec.parseMap(f.readText()) }.getOrDefault(emptyMap()).toMutableMap()
        val existing = (cur[dayKey] as? Map<*, *>).orEmpty()
        val nextTurns = HarnessCore.mapInt(existing, "turns", 0) + turnsDelta.coerceAtLeast(0)
        val nextWeight = HarnessCore.mapInt(existing, "weight", 0) + weightUnits.coerceAtLeast(1)
        cur[dayKey] = linkedMapOf("turns" to nextTurns, "weight" to nextWeight)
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
        val entries = ArrayList<Triple<String, String, Pair<Int, Int>>>(7)
        var maxWeight = 0
        for (offset in 6 downTo 0) {
            val c = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -offset) }
            val dt = c.time
            val dk = keyFmt.format(dt)
            val lbl = lblFmt.format(dt)
            val rec = (rawMap[dk] as? Map<*, *>).orEmpty()
            val turns = HarnessCore.mapInt(rec, "turns", 0)
            val weight = HarnessCore.mapInt(rec, "weight", turns)
            if (weight > maxWeight) maxWeight = weight
            entries.add(Triple(dk, lbl, turns to weight))
        }
        val denom = maxWeight.coerceAtLeast(1)
        entries.map { (dk, lbl, tw) ->
            val pct = if (tw.second <= 0) 0 else ((tw.second * 100.0) / denom).toInt().coerceIn(8, 100)
            DailyUsageBar(dayKey = dk, label = lbl, turns = tw.first, activityPct = pct)
        }
    }

    fun wipe() = synchronized(lock) {
        try { dir?.listFiles()?.forEach { it.delete() } } catch (_: Exception) { }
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
        } catch (_: Exception) { }
    }
}
