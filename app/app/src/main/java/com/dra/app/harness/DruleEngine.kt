package com.dra.app.harness

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Drule — Drawork's local-first proactive personal assistant core.
 *
 * Design pillars:
 * - Zero-Token local pre-check ([DruleDiffEngine]) before waking any LLM.
 * - Daily wake budget cap ([DruleBudgetGuard]) preventing silent quota drain.
 * - Sentinel hard gate ([DruleSentinelGate]) freezing mutating/irreversible background actions
 *   with ONLY `Deny` / `Allow once`.
 * - Typed Intelligent-UI cards ([DruleCard]) rendered natively in Porcelain/Obsidian Liquid Glass v3.
 * - Reserved [ProactiveHostBridge] interface for optional user-hosted 24/7 desktop/cloud nodes.
 */
enum class DruleSourceType(val wireId: String) {
    SCHEDULE("schedule"),
    WATCH("watch"),
    SHARED_LINK("shared_link"),
    CALENDAR("calendar"),
    NOTIF_LISTENER("notif_listener"),
    USER_CHAT("user_chat"),
    MANUAL_SIM("manual_sim");

    companion object {
        fun fromWireId(raw: String?): DruleSourceType =
            entries.firstOrNull { it.wireId == raw?.trim()?.lowercase() } ?: WATCH
    }
}

data class DruleTodoItem(
    val id: String,
    val text: String,
    val done: Boolean = false
)

data class DruleNotifCategory(
    val name: String,
    val count: Int,
    val highlights: List<String> = emptyList()
)

data class DruleNotificationItem(
    val id: String,
    val ts: Long = System.currentTimeMillis(),
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val category: String = "",
    val urgent: Boolean = false,
    val summarized: Boolean = false
)

sealed class DruleCard {
    abstract val id: String

    data class SparklineCard(
        override val id: String,
        val kicker: String,
        val title: String,
        val currentValue: String,
        val deltaLabel: String,
        val points: List<Float>,
        val leftCaption: String,
        val rightCaption: String,
        val primaryLabel: String,
        val primaryUrl: String = "",
        val secondaryLabel: String = "",
        val delegateGroupId: String = ""
    ) : DruleCard()

    data class CalendarRibbonCard(
        override val id: String,
        val title: String,
        val subtitle: String,
        val timeRange: String = "",
        val dismissed: Boolean = false
    ) : DruleCard()

    data class TodoListCard(
        override val id: String,
        val title: String,
        val items: List<DruleTodoItem>
    ) : DruleCard()

    data class DigestCard(
        override val id: String,
        val sourceTitle: String,
        val sourceUrl: String = "",
        val summary: String,
        val bullets: List<String> = emptyList()
    ) : DruleCard()

    data class NotifSummaryCard(
        override val id: String,
        val title: String,
        val totalCount: Int = 0,
        val categories: List<DruleNotifCategory> = emptyList(),
        val note: String = ""
    ) : DruleCard()

    data class DataTableCard(
        override val id: String,
        val title: String,
        val headers: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList(),
        val footnote: String = ""
    ) : DruleCard()

    data class SentinelGateCard(
        override val id: String,
        val taskTitle: String,
        val toolName: String,
        val targetSummary: String,
        val status: String = "pending", // "pending" | "denied" | "allowed_once"
        val createdAt: Long = System.currentTimeMillis(),
        val actionTool: String = "",
        val actionArgsJson: String = "",
        val resultNote: String = "",
        val workspaceId: String = ""
    ) : DruleCard()

    /** Free-form assistant-authored SVG or HTML/Canvas mini-card (never locked to rigid templates). */
    data class CustomViewCard(
        override val id: String,
        val title: String = "",
        val kind: String = "html", // "svg" | "html"
        val code: String = "",
        val heightDp: Int = 220
    ) : DruleCard()
}

data class DruleDoodleSketch(
    val id: String,
    val mood: String = "idle",
    val caption: String = "",
    val svgMarkup: String = "",
    val ts: Long = System.currentTimeMillis()
)

data class DruleFeedItem(
    val id: String,
    val ts: Long = System.currentTimeMillis(),
    val role: String = "drule", // "drule" | "user"
    val source: DruleSourceType = DruleSourceType.WATCH,
    val leadText: String,
    val tokensUsed: Int = 0,
    val cards: List<DruleCard> = emptyList(),
    val attachments: List<String> = emptyList(),
    val fileChanges: List<com.dra.app.data.local.TurnFileChange> = emptyList(),
    val read: Boolean = false
)

data class DruleWatcher(
    val id: String,
    val title: String,
    val kind: String = "price", // "price" | "rss" | "web" | "schedule"
    val url: String = "",
    val keyword: String = "",
    val thresholdValue: Double = 0.0,
    val intervalMinutes: Int = 60,
    val enabled: Boolean = true,
    val lastCheckAt: Long = 0L,
    val lastHash: String = "",
    val lastNumericValue: Double? = null,
    val lastSummary: String = ""
)

data class DruleMemoryItem(
    val id: String,
    val kind: String = "goal", // "goal" | "preference" | "fact"
    val title: String,
    val detail: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class DruleAuditEntry(
    val id: String,
    val ts: Long = System.currentTimeMillis(),
    val watcherTitle: String,
    val result: String, // "skipped_0tok" | "triggered_woken" | "budget_capped" | "sentinel_frozen" | "error"
    val tokensUsed: Int = 0,
    val note: String = ""
)

data class DruleActivityEntry(
    val id: String,
    val ts: Long = System.currentTimeMillis(),
    val title: String,
    val summary: String = "",
    val status: String = "done", // "running" | "done" | "error"
    val iconKind: String = "task" // "notif" | "file" | "web" | "routine" | "memory" | "quota" | "persona" | "group" | "task"
)

data class DruleRoutine(
    val id: String,
    val title: String,
    val prompt: String,
    val hour: Int = 9,
    val minute: Int = 0,
    val intervalMinutes: Int = 0, // 0 = daily/oneShot at hour:minute; >0 = repeating interval
    val oneShot: Boolean = false,
    val triggerAtMs: Long = 0L, // epoch ms for oneShot / first interval fire (avoids cross-midnight premature trigger)
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val lastRunDayKey: String = "",
    val lastSummary: String = ""
)

data class DruleActionCall(
    val tool: String,
    val args: Map<String, Any?>
)

data class DruleConfig(
    val launchHome: String = "chat", // "chat" | "drule"
    val onboardingDone: Boolean = false,
    val assistantName: String = "Drule",
    val avatarPath: String = "",
    val customMascotDir: String = "",
    val userCallName: String = "",
    val toneStyle: String = "calm", // "calm" | "crisp" | "warm"
    val customPersona: String = "",
    val sandboxMode: String = "workspace_write", // Drule's own Permission Shield tier
    val dailyWakeBudget: Int = 0, // deprecated; unlimited per user spec
    val wakesUsedToday: Int = 0,
    val budgetDayKey: String = "",
    val patrolBackendId: String = "drawork",
    val patrolProviderId: String = "",
    val patrolModelId: String = "",
    val assistantBackendId: String = "",
    val assistantProviderId: String = "",
    val assistantModelId: String = "",
    val sourceScheduleEnabled: Boolean = true,
    val sourceWatchEnabled: Boolean = true,
    val sourceShareEnabled: Boolean = true,
    val sourceCalendarEnabled: Boolean = false,
    val sourceNotifEnabled: Boolean = false,
    val notifUrgentPushEnabled: Boolean = true,
    val notifSummaryEnabled: Boolean = true,
    val notifSummaryHour: Int = 21,
    val notifSummaryMinute: Int = 0,
    val lastNotifSummaryDayKey: String = "",
    val notifWhitelistPackages: Set<String> = emptySet(),
    val remoteNodeUrl: String = "",
    val remoteNodeToken: String = "",
    val morningBriefHour: Int = 8,
    val morningBriefMinute: Int = 30,
    val eveningReviewEnabled: Boolean = false,
    val eveningReviewHour: Int = 21,
    val eveningReviewMinute: Int = 0,
    val lastPatrolAt: Long = 0L,
    val lastBriefSlotKey: String = "",
    val lastMorningBriefDayKey: String = "",
    val lastEveningBriefDayKey: String = "",
    val lastCalendarAlertKey: String = "",
    val introShown: Boolean = false
)

data class DruleState(
    val config: DruleConfig = DruleConfig(),
    val feed: List<DruleFeedItem> = emptyList(),
    val watchers: List<DruleWatcher> = emptyList(),
    val memories: List<DruleMemoryItem> = emptyList(),
    val audit: List<DruleAuditEntry> = emptyList(),
    val inboxNotifications: List<DruleNotificationItem> = emptyList(),
    val activities: List<DruleActivityEntry> = emptyList(),
    val routines: List<DruleRoutine> = emptyList(),
    val doodles: List<DruleDoodleSketch> = emptyList()
)

data class PrecheckDecision(
    val shouldWake: Boolean,
    val reason: String,
    val newHash: String,
    val extractedNumeric: Double? = null,
    val deltaNumeric: Double? = null
)

/** Pure zero-Token pre-checker so unchanged pages/RSS/prices NEVER spend LLM quota. */
object DruleDiffEngine {
    private val PRICE_RX = Regex("""(?:[¥￥$]\s*|CNY\s*|RMB\s*)([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""")

    fun sha256Short(text: String): String {
        val norm = text.replace(Regex("""\s+"""), " ").trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun extractFirstPrice(text: String): Double? {
        val m = PRICE_RX.find(text) ?: return null
        return m.groupValues[1].replace(",", "").toDoubleOrNull()
    }

    fun evaluate(watcher: DruleWatcher, fetchedBody: String): PrecheckDecision {
        val clean = fetchedBody.trim()
        if (clean.isEmpty()) return PrecheckDecision(false, "empty_body", watcher.lastHash)
        val newHash = sha256Short(clean)
        if (watcher.keyword.isNotBlank() && !clean.contains(watcher.keyword, ignoreCase = true)) {
            return PrecheckDecision(false, "keyword_not_found", newHash)
        }
        val num = if (watcher.kind == "price") extractFirstPrice(clean) else null
        if (watcher.lastHash.isBlank()) {
            return PrecheckDecision(
                shouldWake = false,
                reason = "baseline_recorded",
                newHash = newHash,
                extractedNumeric = num
            )
        }
        if (newHash == watcher.lastHash) {
            return PrecheckDecision(false, "unchanged_hash", newHash, extractedNumeric = num)
        }
        if (watcher.kind == "price" && num != null && watcher.lastNumericValue != null) {
            val delta = num - watcher.lastNumericValue
            if (watcher.thresholdValue > 0.0 && kotlin.math.abs(delta) < watcher.thresholdValue) {
                return PrecheckDecision(
                    shouldWake = false,
                    reason = "delta_below_threshold",
                    newHash = watcher.lastHash,
                    extractedNumeric = watcher.lastNumericValue,
                    deltaNumeric = delta
                )
            }
            return PrecheckDecision(
                shouldWake = true,
                reason = "price_changed",
                newHash = newHash,
                extractedNumeric = num,
                deltaNumeric = delta
            )
        }
        return PrecheckDecision(true, "content_changed", newHash, extractedNumeric = num)
    }
}

/** Unlimited proactive activity counter with calendar-day rollover (no wake cap). */
object DruleBudgetGuard {
    fun todayKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun normalized(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): DruleConfig {
        val tk = todayKey(nowMs)
        return if (config.budgetDayKey == tk) config else config.copy(budgetDayKey = tk, wakesUsedToday = 0)
    }

    /** Proactive wakes are always unlimited per user specification. */
    @Suppress("UNUSED_PARAMETER")
    fun canWake(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): Boolean = true

    fun consumeWake(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): DruleConfig {
        val norm = normalized(config, nowMs)
        return norm.copy(wakesUsedToday = norm.wakesUsedToday + 1)
    }
}

/** Smart local noise filter, categorizer, and urgency detector for all-apps Notification Inbox. */
object DruleInboxHelper {
    private val IGNORED_PKGS = setOf(
        "com.android.systemui",
        "android",
        "com.android.providers.downloads",
        "com.google.android.gms"
    )
    private val SENSITIVE_PKG_RX = Regex(
        """(bank|wallet|alipay|unionpay|cmb|icbc|ccb|abc|boc|paypal|venmo|chase|authenticator|authy|bitwarden|1password|keepass|lastpass|keychain|vault|token)""",
        RegexOption.IGNORE_CASE
    )
    private val OTP_RX = Regex("""验证码|verification\s*code|one[-\s]*time|\botp\b|校验码|动态密码|passcode|2fa|security\s*code""", RegexOption.IGNORE_CASE)
    private val URGENT_RX = Regex("""支付成功|扣款|入账|转账|退款|航班|延误|登机|火车|高铁|改签|会议.*(取消|变更|开始)|面试|紧急|快递已(送达|放)|取件码|外卖.*(送达|即将)|账单|到期""", RegexOption.IGNORE_CASE)

    fun redactSensitiveText(text: String): String {
        if (text.isBlank()) return text
        return MemoryStore.redactSecrets(text)
    }

    fun shouldIgnoreNotification(
        pkg: String,
        selfPkg: String,
        title: String,
        text: String,
        isOngoing: Boolean = false,
        whitelist: Set<String> = emptySet(),
        visibility: Int = 1, // Notification.VISIBILITY_PUBLIC = 1, PRIVATE = 0, SECRET = -1
        isGroupSummary: Boolean = false,
        category: String = ""
    ): Boolean {
        if (pkg.isBlank() || pkg == selfPkg) return true
        if (whitelist.isNotEmpty() && pkg !in whitelist) return true
        if (visibility == -1 || visibility == 0) return true // Never capture VISIBILITY_SECRET or VISIBILITY_PRIVATE
        if (isGroupSummary) return true
        if (category == "progress" || category == "transport" || category == "service") return true
        if (pkg in IGNORED_PKGS) return true
        if (SENSITIVE_PKG_RX.containsMatchIn(pkg)) return true
        val combined = "$title $text"
        if (OTP_RX.containsMatchIn(combined)) return true
        if (isOngoing && !URGENT_RX.containsMatchIn(combined)) return true
        if (title.isBlank() && text.isBlank()) return true
        return false
    }

    fun isLikelyUrgent(title: String, text: String): Boolean {
        val combined = "$title $text"
        if (OTP_RX.containsMatchIn(combined)) return false
        return URGENT_RX.containsMatchIn(combined)
    }

    fun classifyFallback(appLabel: String, title: String, text: String, zh: Boolean): String {
        val s = "$appLabel $title $text".lowercase()
        return when {
            Regex("""wechat|微信|qq|telegram|whatsapp|slack|discord|钉钉|飞书|lark|消息|短信|sms|mail|邮件""").containsMatchIn(s) ->
                if (zh) "消息与邮件" else "Messages & Mail"
            Regex("""支付|银行|账单|扣款|入账|转账|退款|alipay|支付宝|wallet|bank|pay""").containsMatchIn(s) ->
                if (zh) "财务与账单" else "Finance"
            Regex("""快递|菜鸟|丰巢|取件|外卖|美团|饿了么|订单|物流|delivery|order""").containsMatchIn(s) ->
                if (zh) "订单与物流" else "Orders & Delivery"
            Regex("""日历|日程|会议|提醒|闹钟|calendar|meeting|remind""").containsMatchIn(s) ->
                if (zh) "日程与提醒" else "Schedule"
            Regex("""github|gitlab|jira|linear|vercel|ci|build|pr|issue""").containsMatchIn(s) ->
                if (zh) "研发与工作" else "Work & Dev"
            else -> if (zh) "其他动态" else "Other"
        }
    }

    fun buildFallbackSummaryCard(items: List<DruleNotificationItem>, zh: Boolean): DruleCard.NotifSummaryCard {
        val grouped = items.groupBy { it.category.ifBlank { classifyFallback(it.appLabel, it.title, it.text, zh) } }
            .entries.sortedByDescending { it.value.size }
            .map { (cat, list) ->
                DruleNotifCategory(
                    name = cat,
                    count = list.size,
                    highlights = list.takeLast(3).reversed().map { n ->
                        val head = n.title.ifBlank { n.appLabel }
                        if (n.text.isNotBlank()) "$head：${n.text.take(42)}" else head
                    }
                )
            }
        return DruleCard.NotifSummaryCard(
            id = "ns_${System.currentTimeMillis().toString(36)}",
            title = if (zh) "今日通知分类汇总" else "Today's Notification Digest",
            totalCount = items.size,
            categories = grouped,
            note = if (zh) "共收集 ${items.size} 条（已自动跳过系统噪音）" else "${items.size} captured (noise skipped)"
        )
    }
}

/**
 * Pure-JVM scheduler planner for Drule's proactive daily check-ins (morning brief & optional evening review).
 * Fires at most ONCE per slot per local calendar day; catches up gracefully if the phone slept past the target minute.
 */
object DruleSchedulePlanner {
    fun slotKeyFor(dayKey: String, slot: String): String = "$dayKey:$slot"

    fun formatHm(hour: Int, minute: Int): String =
        "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun dueBriefSlot(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): Pair<String, String>? {
        if (!config.sourceScheduleEnabled) return null
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val dayKey = DruleBudgetGuard.todayKey(nowMs)
        val curMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val morningMin = config.morningBriefHour.coerceIn(0, 23) * 60 + config.morningBriefMinute.coerceIn(0, 59)
        val eveningMin = config.eveningReviewHour.coerceIn(0, 23) * 60 + config.eveningReviewMinute.coerceIn(0, 59)

        val amDone = config.lastMorningBriefDayKey == dayKey || config.lastBriefSlotKey == slotKeyFor(dayKey, "morning")
        val pmDone = config.lastEveningBriefDayKey == dayKey || config.lastBriefSlotKey == slotKeyFor(dayKey, "evening")

        if (config.eveningReviewEnabled && curMin >= eveningMin && !pmDone) {
            return "evening" to slotKeyFor(dayKey, "evening")
        }
        // Catch-up window: fire morning brief any time after morningBriefHour:Minute (up to 18:00) if not sent today
        if (curMin in morningMin until 18 * 60 && !amDone) {
            return "morning" to slotKeyFor(dayKey, "morning")
        }
        return null
    }

    fun isNotifSummaryDue(config: DruleConfig, hasUnsummarized: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!config.sourceNotifEnabled || !config.notifSummaryEnabled || !hasUnsummarized) return false
        val dayKey = DruleBudgetGuard.todayKey(nowMs)
        if (config.lastNotifSummaryDayKey == dayKey) return false
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val curMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val sumMin = config.notifSummaryHour.coerceIn(0, 23) * 60 + config.notifSummaryMinute.coerceIn(0, 59)
        return curMin >= sumMin
    }

    fun isRoutineDue(r: DruleRoutine, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!r.enabled) return false
        if (r.triggerAtMs > 0L) {
            if (r.oneShot) return nowMs >= r.triggerAtMs
            if (r.intervalMinutes > 0 && r.lastRunAt <= 0L) return nowMs >= r.triggerAtMs
        }
        if (r.intervalMinutes > 0) {
            if (r.lastRunAt <= 0L) return true
            return (nowMs - r.lastRunAt) >= r.intervalMinutes.coerceAtLeast(1) * 60_000L
        }
        val dayKey = DruleBudgetGuard.todayKey(nowMs)
        if (r.lastRunDayKey == dayKey) return false
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val curMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val targetMin = r.hour.coerceIn(0, 23) * 60 + r.minute.coerceIn(0, 59)
        return curMin >= targetMin
    }

    fun nextAlarmAtMs(config: DruleConfig, routines: List<DruleRoutine> = emptyList(), nowMs: Long = System.currentTimeMillis()): Long {
        val candidates = ArrayList<Long>(8)
        fun addSlot(hour: Int, minute: Int) {
            val c = java.util.Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(java.util.Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (timeInMillis <= nowMs + 15_000L) {
                    add(java.util.Calendar.DAY_OF_YEAR, 1)
                }
            }
            candidates.add(c.timeInMillis)
        }
        if (config.sourceScheduleEnabled) {
            addSlot(config.morningBriefHour, config.morningBriefMinute)
            if (config.eveningReviewEnabled) {
                addSlot(config.eveningReviewHour, config.eveningReviewMinute)
            }
        }
        if (config.sourceNotifEnabled && config.notifSummaryEnabled) {
            addSlot(config.notifSummaryHour, config.notifSummaryMinute)
        }
        routines.filter { it.enabled }.forEach { r ->
            if (r.oneShot && r.triggerAtMs > 0L) {
                candidates.add(r.triggerAtMs.coerceAtLeast(nowMs + 5_000L))
            } else if (r.intervalMinutes > 0) {
                val target = if (r.lastRunAt > 0L) {
                    r.lastRunAt + r.intervalMinutes.coerceAtLeast(1) * 60_000L
                } else if (r.triggerAtMs > 0L) {
                    r.triggerAtMs
                } else {
                    nowMs + 5_000L
                }
                candidates.add(target.coerceAtLeast(nowMs + 5_000L))
            } else {
                addSlot(r.hour, r.minute)
            }
        }
        return candidates.minOrNull() ?: (nowMs + 30L * 60_000L)
    }

    /** Authentic, honest self-introduction shown on first open (zero fake prices or demo cards). */
    fun buildHonestIntroText(zh: Boolean, morningHm: String): String = if (zh) {
        "你好，我是 **Drule**，你的本地主动助理。\n\n" +
            "- 平时以 **0 Token** 在本机安静巡检网页/价格/RSS 盯防与日历（隐私项默认关闭）。\n" +
            "- 每天 **$morningHm** 会主动向你发一条真实简报；遇到删除/写文件/外发等敏感操作会先冻结等你单次确认。\n" +
            "- 全部记忆与日志仅存本机，零广告画像。"
    } else {
        "Hi, I'm **Drule**, your local-first proactive assistant.\n\n" +
            "- I watch your rules (web, price, RSS) and calendar locally at **0 Token** when nothing changes.\n" +
            "- I send a real daily check-in at **$morningHm**, and pause sensitive background actions for one-tap approval.\n" +
            "- Everything stays strictly on-device with zero ads."
    }

    /** Honest 0-Token fallback brief citing ONLY real local state (never fabricates fake data). */
    fun buildLocalBriefSummary(
        state: DruleState,
        slot: String,
        calendarEventCount: Int,
        zh: Boolean
    ): String {
        val enabledWatchers = state.watchers.count { it.enabled }
        val openTodos = state.feed.flatMap { it.cards }
            .filterIsInstance<DruleCard.TodoListCard>()
            .flatMap { it.items }
            .count { !it.done }
        val goalsCount = state.memories.count { it.kind == "goal" }
        val greet = if (slot == "evening") {
            if (zh) "晚上好，这是今天的本地回顾：" else "Good evening — here is your local recap:"
        } else {
            if (zh) "早安，这是你的今日真实简报：" else "Good morning — here is your local check-in:"
        }
        val lines = buildList {
            add(greet)
            add(
                if (zh) "- 启用盯防：**$enabledWatchers** 项（未变动均 0 Token 跳过）"
                else "- Active watchers: **$enabledWatchers** (0 Token when unchanged)"
            )
            add(
                if (zh) "- 未完成清单：**$openTodos** 项 · 已保存目标：**$goalsCount** 条"
                else "- Open todos: **$openTodos** · Saved goals: **$goalsCount**"
            )
            if (calendarEventCount > 0) {
                add(
                    if (zh) "- 未来 24h 日程：**$calendarEventCount** 项"
                    else "- Calendar events (next 24h): **$calendarEventCount**"
                )
            }
            if (enabledWatchers == 0 && goalsCount == 0 && openTodos == 0) {
                add(
                    if (zh) "\n目前还没有盯防项或目标，你可以直接发一句话告诉我最近想盯着什么。"
                    else "\nYou have no watchers or goals yet — tell me what you'd like me to keep an eye on."
                )
            }
        }
        return lines.joinToString("\n")
    }
}

/** Hard gate for irreversible/mutating background actions. Never auto-allows! */
object DruleSentinelGate {
    private val SENSITIVE_TOOLS = setOf(
        "delete_file", "remove_file", "rm", "write_file", "edit_file", "patch_file",
        "shell", "run_shell", "exec", "send_message", "send_email", "pay", "purchase",
        "phone_tap", "phone_input", "phone_swipe", "git_push", "git_reset"
    )

    fun requiresHardGate(toolName: String, targetSummary: String = ""): Boolean {
        val norm = toolName.trim().lowercase()
        if (norm in SENSITIVE_TOOLS) return true
        if (norm.contains("delete") || norm.contains("write") || norm.contains("pay") || norm.contains("send")) return true
        val tLow = targetSummary.lowercase()
        return tLow.contains("rm -") || tLow.contains("drop table") || tLow.contains("checkout")
    }

    fun freezeAction(
        taskTitle: String,
        toolName: String,
        targetSummary: String,
        actionTool: String = "",
        actionArgsJson: String = "",
        workspaceId: String = ""
    ): DruleCard.SentinelGateCard =
        DruleCard.SentinelGateCard(
            id = "sent_${System.currentTimeMillis().toString(36)}_${(Math.random() * 999).toInt()}",
            taskTitle = taskTitle.ifBlank { "后台任务" },
            toolName = toolName,
            targetSummary = targetSummary.take(240),
            status = "pending",
            actionTool = actionTool,
            actionArgsJson = actionArgsJson,
            workspaceId = workspaceId
        )
}

/**
 * Reserved bridge interface allowing optional 24/7 execution on a user-hosted
 * desktop or cloud Drawork node when the phone sleeps or powers off.
 */
interface ProactiveHostBridge {
    val isRemoteConfigured: Boolean
    val modeLabel: String
    fun healthSummary(zh: Boolean): String
}

class LocalProactiveHostBridge(private val remoteUrl: String) : ProactiveHostBridge {
    override val isRemoteConfigured: Boolean get() = remoteUrl.isNotBlank() && (remoteUrl.startsWith("https://") || remoteUrl.startsWith("http://"))
    override val modeLabel: String get() = if (isRemoteConfigured) "remote_reserved" else "local_device"
    override fun healthSummary(zh: Boolean): String = if (isRemoteConfigured) {
        if (zh) "已配置远端节点接口（本地优先值守）" else "Remote node reserved (local-first patrol)"
    } else {
        if (zh) "纯本机运行（受 Doze/ROM 后台策略影响）" else "On-device local patrol (Doze/ROM applies)"
    }
}

/** Safe parser & serializer for Drule Intelligent-UI cards (never leaks raw JSON fences). */
object DruleCardCodec {
    private val FENCE_RX = Regex("""```drule-cards\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)
    private val VIEW_FENCE_RX = Regex("""```drule-view(?:\s+(svg|html))?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)
    private val MOOD_RX = Regex("""<!--\s*drule-mood\s*:\s*([a-z_]+)\s*-->""", RegexOption.IGNORE_CASE)
    private val DOODLE_FENCE_RX = Regex("""```drule-doodle\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)
    private val PARTIAL_FENCE_RX = Regex("""```drule-(?:cards|actions|view|doodle)[\s\S]*$""", RegexOption.IGNORE_CASE)
    private val ACTION_FENCE_RX = Regex("""```drule-actions\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    /** Hides closed OR unclosed internal `drule-*` JSON/code fences during live streaming AND final render. */
    fun stripPartialCardFence(raw: String): String =
        raw.replace(FENCE_RX, "")
            .replace(ACTION_FENCE_RX, "")
            .replace(VIEW_FENCE_RX, "")
            .replace(DOODLE_FENCE_RX, "")
            .replace(MOODLE_EMPTY_RX, "")
            .replace(MOOD_RX, "")
            .replace(PARTIAL_FENCE_RX, "")
            .trimEnd()

    private val MOODLE_EMPTY_RX = Regex("""```(?:json)?\s*\[\s*\{\s*"type"\s*:\s*"(?:notif_summary|sparkline|calendar|todo|digest|table|sentinel)"[\s\S]*?(?:```|$)""", RegexOption.IGNORE_CASE)

    fun extractMood(raw: String): String? = MOOD_RX.find(raw)?.groupValues?.getOrNull(1)?.lowercase()

    fun extractDoodleSketches(raw: String): List<DruleDoodleSketch> {
        return DOODLE_FENCE_RX.findAll(raw).mapNotNull { m ->
            val body = m.groupValues[1].trim()
            if (!body.contains("<svg", ignoreCase = true)) return@mapNotNull null
            val mood = Regex("""data-mood\s*=\s*"([a-z_]+)"""").find(body)?.groupValues?.getOrNull(1) ?: "idle"
            val cap = Regex("""data-caption\s*=\s*"([^"]+)"""").find(body)?.groupValues?.getOrNull(1).orEmpty().take(48)
            DruleDoodleSketch(
                id = "ddl_${System.currentTimeMillis().toString(36)}_${(Math.random() * 9999).toInt()}",
                mood = mood,
                caption = cap,
                svgMarkup = body
            )
        }.toList()
    }

    fun extractActions(raw: String): Pair<String, List<DruleActionCall>> {
        val matches = ACTION_FENCE_RX.findAll(raw).toList()
        if (matches.isEmpty()) return raw.trim() to emptyList()
        val cleaned = raw.replace(ACTION_FENCE_RX, "").trim()
        val allCalls = ArrayList<DruleActionCall>()
        for (m in matches) {
            val body = m.groupValues[1].trim()
            val parsed = runCatching {
                val arr = JsonCodec.parseList(body)
                arr.mapNotNull { item ->
                    val mm = item as? Map<*, *> ?: return@mapNotNull null
                    val tool = HarnessCore.mapStr(mm, "tool").ifBlank { HarnessCore.mapStr(mm, "name") }
                    if (tool.isBlank()) return@mapNotNull null
                    val argsMap = linkedMapOf<String, Any?>()
                    val rawArgs = mm["args"] as? Map<*, *> ?: mm
                    val toolIsFromName = HarnessCore.mapStr(mm, "tool").isBlank()
                    for ((k, v) in rawArgs) {
                        val ks = k?.toString() ?: continue
                        if (ks == "tool" || ks == "args" || (ks == "name" && rawArgs === mm && toolIsFromName)) continue
                        argsMap[ks] = v
                    }
                    DruleActionCall(tool.trim().lowercase(), argsMap)
                }
            }.getOrDefault(emptyList())
            allCalls.addAll(parsed)
        }
        return cleaned to allCalls
    }

    fun extractFromAssistantText(raw: String): Pair<String, List<DruleCard>> {
        val noAct = raw.replace(ACTION_FENCE_RX, "").replace(DOODLE_FENCE_RX, "").replace(MOOD_RX, "").trim()
        val parsedCards = ArrayList<DruleCard>()

        // 1. Free-form assistant-authored SVG / HTML cards (` ```drule-view `)
        var work = VIEW_FENCE_RX.replace(noAct) { m ->
            val explicitKind = m.groupValues[1].trim().lowercase()
            val body = m.groupValues[2].trim()
            if (body.isNotBlank()) {
                val inferredKind = when {
                    explicitKind == "svg" || explicitKind == "html" -> explicitKind
                    body.startsWith("<svg", ignoreCase = true) -> "svg"
                    else -> "html"
                }
                val title = Regex("""<!--\s*title\s*:\s*([^>]+?)\s*-->""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty().take(48)
                val h = Regex("""<!--\s*height\s*:\s*(\d{2,4})\s*-->""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(120, 640) ?: if (inferredKind == "svg") 180 else 280
                parsedCards.add(
                    DruleCard.CustomViewCard(
                        id = "dv_${System.currentTimeMillis().toString(36)}_${parsedCards.size}",
                        title = title,
                        kind = inferredKind,
                        code = body,
                        heightDp = h
                    )
                )
            }
            ""
        }

        // 2. Structured cards (` ```drule-cards ` — supports multiple blocks; NEVER trust LLM-emitted executable sentinel cards)
        work = FENCE_RX.replace(work) { m ->
            val jsonBody = m.groupValues[1].trim()
            runCatching {
                val parsed = JsonCodec.parseOrNull(jsonBody)
                when (parsed) {
                    is List<*> -> parsed.mapNotNull { fromMap(it as? Map<*, *>, allowSentinelAction = false) }.forEach { parsedCards.add(it) }
                    is Map<*, *> -> fromMap(parsed, allowSentinelAction = false)?.let { parsedCards.add(it) }
                }
            }
            ""
        }

        // 3. Hard zero-leak gate: strip ANY unclosed or malformed drule-* / bare card JSON fences
        work = stripPartialCardFence(work).trim()
        return work to parsedCards
    }

    fun toMap(card: DruleCard): Map<String, Any?> = when (card) {
        is DruleCard.SparklineCard -> linkedMapOf(
            "type" to "sparkline", "id" to card.id, "kicker" to card.kicker,
            "title" to card.title, "currentValue" to card.currentValue, "deltaLabel" to card.deltaLabel,
            "points" to card.points, "leftCaption" to card.leftCaption, "rightCaption" to card.rightCaption,
            "primaryLabel" to card.primaryLabel, "primaryUrl" to card.primaryUrl,
            "secondaryLabel" to card.secondaryLabel, "delegateGroupId" to card.delegateGroupId
        )
        is DruleCard.CalendarRibbonCard -> linkedMapOf(
            "type" to "calendar", "id" to card.id, "title" to card.title,
            "subtitle" to card.subtitle, "timeRange" to card.timeRange, "dismissed" to card.dismissed
        )
        is DruleCard.TodoListCard -> linkedMapOf(
            "type" to "todo", "id" to card.id, "title" to card.title,
            "items" to card.items.map { linkedMapOf("id" to it.id, "text" to it.text, "done" to it.done) }
        )
        is DruleCard.DigestCard -> linkedMapOf(
            "type" to "digest", "id" to card.id, "sourceTitle" to card.sourceTitle,
            "sourceUrl" to card.sourceUrl, "summary" to card.summary, "bullets" to card.bullets
        )
        is DruleCard.NotifSummaryCard -> linkedMapOf(
            "type" to "notif_summary", "id" to card.id, "title" to card.title,
            "totalCount" to card.totalCount, "note" to card.note,
            "categories" to card.categories.map { c ->
                linkedMapOf("name" to c.name, "count" to c.count, "highlights" to c.highlights)
            }
        )
        is DruleCard.DataTableCard -> linkedMapOf(
            "type" to "table", "id" to card.id, "title" to card.title,
            "headers" to card.headers, "rows" to card.rows, "footnote" to card.footnote
        )
        is DruleCard.SentinelGateCard -> linkedMapOf(
            "type" to "sentinel", "id" to card.id, "taskTitle" to card.taskTitle,
            "toolName" to card.toolName, "targetSummary" to card.targetSummary,
            "status" to card.status, "createdAt" to card.createdAt,
            "actionTool" to card.actionTool, "actionArgsJson" to card.actionArgsJson,
            "resultNote" to card.resultNote, "workspaceId" to card.workspaceId
        )
        is DruleCard.CustomViewCard -> linkedMapOf(
            "type" to "custom_view", "id" to card.id, "title" to card.title,
            "kind" to card.kind, "code" to card.code, "heightDp" to card.heightDp
        )
    }

    fun fromMap(m: Map<*, *>?, allowSentinelAction: Boolean = false): DruleCard? {
        if (m == null) return null
        val id = HarnessCore.mapStr(m, "id", "dc_${System.nanoTime()}")
        return when (HarnessCore.mapStr(m, "type").lowercase()) {
            "sparkline" -> {
                val pts = ((m["points"] as? List<*>) ?: (m["values"] as? List<*>) ?: (m["data"] as? List<*>))
                    ?.mapNotNull { (it as? Number)?.toFloat() }.orEmpty()
                DruleCard.SparklineCard(
                    id = id,
                    kicker = HarnessCore.mapStr(m, "kicker"),
                    title = HarnessCore.mapStr(m, "title"),
                    currentValue = HarnessCore.mapStr(m, "currentValue"),
                    deltaLabel = HarnessCore.mapStr(m, "deltaLabel"),
                    points = if (pts.size >= 2) pts else listOf(0.5f, 0.5f),
                    leftCaption = HarnessCore.mapStr(m, "leftCaption"),
                    rightCaption = HarnessCore.mapStr(m, "rightCaption"),
                    primaryLabel = HarnessCore.mapStr(m, "primaryLabel", "查看详情"),
                    primaryUrl = HarnessCore.mapStr(m, "primaryUrl"),
                    secondaryLabel = HarnessCore.mapStr(m, "secondaryLabel"),
                    delegateGroupId = HarnessCore.mapStr(m, "delegateGroupId")
                )
            }
            "calendar" -> DruleCard.CalendarRibbonCard(
                id = id,
                title = HarnessCore.mapStr(m, "title"),
                subtitle = HarnessCore.mapStr(m, "subtitle"),
                timeRange = HarnessCore.mapStr(m, "timeRange"),
                dismissed = HarnessCore.mapBool(m, "dismissed", false)
            )
            "todo" -> {
                val items = (m["items"] as? List<*>)?.mapNotNull { raw ->
                    val im = raw as? Map<*, *> ?: return@mapNotNull null
                    DruleTodoItem(
                        id = HarnessCore.mapStr(im, "id", "td_${System.nanoTime()}"),
                        text = HarnessCore.mapStr(im, "text"),
                        done = HarnessCore.mapBool(im, "done", false)
                    )
                }.orEmpty()
                DruleCard.TodoListCard(id = id, title = HarnessCore.mapStr(m, "title"), items = items)
            }
            "digest" -> DruleCard.DigestCard(
                id = id,
                sourceTitle = HarnessCore.mapStr(m, "sourceTitle"),
                sourceUrl = HarnessCore.mapStr(m, "sourceUrl"),
                summary = HarnessCore.mapStr(m, "summary"),
                bullets = (m["bullets"] as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
            )
            "notif_summary" -> {
                val rawList = (m["categories"] as? List<*>) ?: (m["sources"] as? List<*>) ?: (m["groups"] as? List<*>)
                val cats = rawList?.mapNotNull { raw ->
                    val cm = raw as? Map<*, *> ?: return@mapNotNull null
                    val hl = ((cm["highlights"] as? List<*>) ?: (cm["items"] as? List<*>) ?: (cm["samples"] as? List<*>))
                        ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                        ?.toMutableList() ?: mutableListOf()
                    val stText = HarnessCore.mapStr(cm, "state").ifBlank { HarnessCore.mapStr(cm, "reason") }
                    if (stText.isNotBlank() && hl.isEmpty()) hl.add(stText)
                    val nm = HarnessCore.mapStr(cm, "name").ifBlank { HarnessCore.mapStr(cm, "title") }
                    if (nm.isBlank()) return@mapNotNull null
                    DruleNotifCategory(
                        name = nm,
                        count = HarnessCore.mapInt(cm, "count", hl.size),
                        highlights = hl
                    )
                }.orEmpty()
                val kept = HarnessCore.mapInt(m, "kept", -1)
                val dropped = HarnessCore.mapInt(m, "dropped", -1)
                val autoNote = HarnessCore.mapStr(m, "note").ifBlank {
                    if (kept >= 0 || dropped >= 0) "保留 ${kept.coerceAtLeast(0)} · 过滤 ${dropped.coerceAtLeast(0)}" else ""
                }
                DruleCard.NotifSummaryCard(
                    id = id,
                    title = HarnessCore.mapStr(m, "title", "通知分类汇总"),
                    totalCount = HarnessCore.mapInt(m, "totalCount", HarnessCore.mapInt(m, "total", cats.sumOf { it.count })),
                    categories = cats,
                    note = autoNote
                )
            }
            "table" -> {
                val headers = ((m["headers"] as? List<*>) ?: (m["columns"] as? List<*>))?.mapNotNull { it?.toString() }.orEmpty()
                val rows = (m["rows"] as? List<*>)?.mapNotNull { row ->
                    (row as? List<*>)?.map { it?.toString().orEmpty() }
                }.orEmpty()
                DruleCard.DataTableCard(
                    id = id,
                    title = HarnessCore.mapStr(m, "title"),
                    headers = headers,
                    rows = rows,
                    footnote = HarnessCore.mapStr(m, "footnote")
                )
            }
            "sentinel" -> {
                if (!allowSentinelAction) null
                else DruleCard.SentinelGateCard(
                    id = id,
                    taskTitle = HarnessCore.mapStr(m, "taskTitle"),
                    toolName = HarnessCore.mapStr(m, "toolName"),
                    targetSummary = HarnessCore.mapStr(m, "targetSummary"),
                    status = HarnessCore.mapStr(m, "status", "pending"),
                    createdAt = (m["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    actionTool = HarnessCore.mapStr(m, "actionTool"),
                    actionArgsJson = HarnessCore.mapStr(m, "actionArgsJson"),
                    resultNote = HarnessCore.mapStr(m, "resultNote"),
                    workspaceId = HarnessCore.mapStr(m, "workspaceId")
                )
            }
            "custom_view" -> DruleCard.CustomViewCard(
                id = id,
                title = HarnessCore.mapStr(m, "title"),
                kind = HarnessCore.mapStr(m, "kind", "html"),
                code = HarnessCore.mapStr(m, "code"),
                heightDp = HarnessCore.mapInt(m, "heightDp", 220).coerceIn(100, 720)
            )
            else -> null
        }
    }
}

/** Atomic local store under `<filesDir>/drule/state.json`. Zero cloud lock-in, zero ads. */
class DruleStore internal constructor(private val file: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "drule/state.json"))

    private val lock = Any()
    private var state = DruleState()

    init {
        file.parentFile?.mkdirs()
        load()
    }

    fun snapshot(): DruleState = synchronized(lock) { state }

    fun update(transform: (DruleState) -> DruleState): DruleState = synchronized(lock) {
        val next = transform(state)
        state = next
        save(next)
        next
    }

    fun toggleTodo(feedId: String, cardId: String, todoId: String): DruleState = update { cur ->
        cur.copy(
            feed = cur.feed.map { item ->
                if (item.id != feedId) item
                else item.copy(
                    cards = item.cards.map { c ->
                        if (c is DruleCard.TodoListCard && c.id == cardId) {
                            c.copy(items = c.items.map { ti -> if (ti.id == todoId) ti.copy(done = !ti.done) else ti })
                        } else c
                    }
                )
            }
        )
    }

    fun resolveSentinel(sentinelId: String, allowOnce: Boolean, resultNote: String = ""): Pair<DruleCard.SentinelGateCard?, DruleState> {
        var resolved: DruleCard.SentinelGateCard? = null
        val next = update { cur ->
            val nextStatus = if (allowOnce) "allowed_once" else "denied"
            cur.copy(
                feed = cur.feed.map { item ->
                    item.copy(
                        cards = item.cards.map { c ->
                            if (c is DruleCard.SentinelGateCard && c.id == sentinelId && c.status == "pending") {
                                val updated = c.copy(status = nextStatus, resultNote = resultNote.ifBlank { c.resultNote })
                                resolved = updated
                                updated
                            } else c
                        }
                    )
                },
                audit = (listOf(
                    DruleAuditEntry(
                        id = "aud_${System.currentTimeMillis().toString(36)}",
                        watcherTitle = "Sentinel",
                        result = if (allowOnce) "triggered_woken" else "sentinel_frozen",
                        note = if (allowOnce) "User approved once ($sentinelId)${if (resultNote.isNotBlank()) " · $resultNote" else ""}" else "User denied ($sentinelId)"
                    )
                ) + cur.audit).take(120)
            )
        }
        return resolved to next
    }

    fun updateSentinelResult(sentinelId: String, resultNote: String): DruleState = update { cur ->
        cur.copy(
            feed = cur.feed.map { item ->
                item.copy(
                    cards = item.cards.map { c ->
                        if (c is DruleCard.SentinelGateCard && c.id == sentinelId) c.copy(resultNote = resultNote.take(240)) else c
                    }
                )
            }
        )
    }

    fun exportJson(): String = synchronized(lock) {
        val raw = serialize(state).toMutableMap()
        val cfg = (raw["config"] as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }?.toMutableMap()
        if (cfg != null) {
            if ((cfg["remoteNodeToken"] as? String).orEmpty().isNotBlank()) cfg["remoteNodeToken"] = "[REDACTED]"
            raw["config"] = cfg
        }
        JsonCodec.write(raw)
    }

    private fun enforceOwnerOnly(target: File) {
        runCatching {
            target.setReadable(false, false)
            target.setWritable(false, false)
            target.setReadable(true, true)
            target.setWritable(true, true)
        }
    }

    private fun save(s: DruleState) {
        synchronized(lock) {
            file.parentFile?.mkdirs()
            val payload = JsonCodec.write(serialize(s)).toByteArray(Charsets.UTF_8)
            val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
            val bak = File(file.parentFile, "${file.name}.bak")
            try {
                java.io.FileOutputStream(tmp).use { fos ->
                    fos.write(payload)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                enforceOwnerOnly(tmp)
                if (file.isFile) {
                    runCatching {
                        java.io.FileInputStream(file).use { inp ->
                            java.io.FileOutputStream(bak).use { out ->
                                inp.copyTo(out)
                                out.flush()
                                runCatching { out.fd.sync() }
                            }
                        }
                        enforceOwnerOnly(bak)
                    }
                }
                if (!tmp.renameTo(file)) {
                    // Preserve atomicity via copy-replace fallback on rare filesystems without clobbering .bak
                    val destErr = !tmp.exists()
                    if (destErr) throw java.io.IOException("Temp file vanished before rename")
                    java.nio.file.Files.move(
                        tmp.toPath(),
                        file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE
                    )
                }
                enforceOwnerOnly(file)
            } catch (_: Throwable) {
                if (tmp.exists() && !file.isFile) runCatching { tmp.renameTo(file) }
            } finally {
                if (tmp.exists()) runCatching { tmp.delete() }
            }
        }
    }

    private fun load() = synchronized(lock) {
        val bak = File(file.parentFile, "${file.name}.bak")
        val target = when {
            file.isFile -> file
            bak.isFile -> bak
            else -> return@synchronized
        }
        val m = runCatching {
            val raw = target.readText(Charsets.UTF_8)
            JsonCodec.parseOrNull(raw) as? Map<*, *>
        }.getOrNull() ?: run {
            if (target === file) {
                runCatching {
                    val bad = File(file.parentFile, "${file.name}.corrupt.${System.currentTimeMillis()}")
                    file.copyTo(bad, overwrite = true)
                    enforceOwnerOnly(bad)
                }
                if (bak.isFile) {
                    runCatching { JsonCodec.parseOrNull(bak.readText(Charsets.UTF_8)) as? Map<*, *> }.getOrNull()
                } else null
            } else null
        } ?: return@synchronized
        val cm = m["config"] as? Map<*, *>
        val cfg = if (cm != null) {
            DruleConfig(
                launchHome = HarnessCore.mapStr(cm, "launchHome", "chat").let { if (it == "drule") "drule" else "chat" },
                onboardingDone = HarnessCore.mapBool(cm, "onboardingDone", false),
                assistantName = HarnessCore.mapStr(cm, "assistantName", "Drule").ifBlank { "Drule" },
                avatarPath = HarnessCore.mapStr(cm, "avatarPath"),
                customMascotDir = HarnessCore.mapStr(cm, "customMascotDir"),
                userCallName = HarnessCore.mapStr(cm, "userCallName"),
                toneStyle = HarnessCore.mapStr(cm, "toneStyle", "calm"),
                customPersona = HarnessCore.mapStr(cm, "customPersona"),
                sandboxMode = HarnessCore.mapStr(cm, "sandboxMode", "workspace_write"),
                dailyWakeBudget = HarnessCore.mapInt(cm, "dailyWakeBudget", 0),
                wakesUsedToday = HarnessCore.mapInt(cm, "wakesUsedToday", 0),
                budgetDayKey = HarnessCore.mapStr(cm, "budgetDayKey"),
                patrolBackendId = HarnessCore.mapStr(cm, "patrolBackendId", "drawork"),
                patrolProviderId = HarnessCore.mapStr(cm, "patrolProviderId"),
                patrolModelId = HarnessCore.mapStr(cm, "patrolModelId"),
                assistantBackendId = HarnessCore.mapStr(cm, "assistantBackendId"),
                assistantProviderId = HarnessCore.mapStr(cm, "assistantProviderId"),
                assistantModelId = HarnessCore.mapStr(cm, "assistantModelId"),
                sourceScheduleEnabled = HarnessCore.mapBool(cm, "sourceScheduleEnabled", true),
                sourceWatchEnabled = HarnessCore.mapBool(cm, "sourceWatchEnabled", true),
                sourceShareEnabled = HarnessCore.mapBool(cm, "sourceShareEnabled", true),
                sourceCalendarEnabled = HarnessCore.mapBool(cm, "sourceCalendarEnabled", false),
                sourceNotifEnabled = HarnessCore.mapBool(cm, "sourceNotifEnabled", false),
                notifUrgentPushEnabled = HarnessCore.mapBool(cm, "notifUrgentPushEnabled", true),
                notifSummaryEnabled = HarnessCore.mapBool(cm, "notifSummaryEnabled", true),
                notifSummaryHour = HarnessCore.mapInt(cm, "notifSummaryHour", 21).coerceIn(0, 23),
                notifSummaryMinute = HarnessCore.mapInt(cm, "notifSummaryMinute", 0).coerceIn(0, 59),
                lastNotifSummaryDayKey = HarnessCore.mapStr(cm, "lastNotifSummaryDayKey"),
                notifWhitelistPackages = (cm["notifWhitelistPackages"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }?.toSet().orEmpty(),
                remoteNodeUrl = HarnessCore.mapStr(cm, "remoteNodeUrl"),
                remoteNodeToken = HarnessCore.mapStr(cm, "remoteNodeToken"),
                morningBriefHour = HarnessCore.mapInt(cm, "morningBriefHour", 8).coerceIn(0, 23),
                morningBriefMinute = HarnessCore.mapInt(cm, "morningBriefMinute", 30).coerceIn(0, 59),
                eveningReviewEnabled = HarnessCore.mapBool(cm, "eveningReviewEnabled", false),
                eveningReviewHour = HarnessCore.mapInt(cm, "eveningReviewHour", 21).coerceIn(0, 23),
                eveningReviewMinute = HarnessCore.mapInt(cm, "eveningReviewMinute", 0).coerceIn(0, 59),
                lastPatrolAt = (cm["lastPatrolAt"] as? Number)?.toLong() ?: 0L,
                lastBriefSlotKey = HarnessCore.mapStr(cm, "lastBriefSlotKey"),
                lastMorningBriefDayKey = HarnessCore.mapStr(cm, "lastMorningBriefDayKey"),
                lastEveningBriefDayKey = HarnessCore.mapStr(cm, "lastEveningBriefDayKey"),
                lastCalendarAlertKey = HarnessCore.mapStr(cm, "lastCalendarAlertKey"),
                introShown = HarnessCore.mapBool(cm, "introShown", false)
            )
        } else DruleConfig()

        val feed = (m["feed"] as? List<*>)?.mapNotNull { raw ->
            val fm = raw as? Map<*, *> ?: return@mapNotNull null
            val fcs = (fm["fileChanges"] as? List<*>)?.mapNotNull { rawFc ->
                val fcm = rawFc as? Map<*, *> ?: return@mapNotNull null
                val p = HarnessCore.mapStr(fcm, "path")
                if (p.isBlank()) return@mapNotNull null
                com.dra.app.data.local.TurnFileChange(
                    path = p,
                    op = HarnessCore.mapStr(fcm, "op", "modify"),
                    adds = HarnessCore.mapInt(fcm, "adds", 0),
                    dels = HarnessCore.mapInt(fcm, "dels", 0),
                    diffText = HarnessCore.mapStr(fcm, "diffText")
                )
            }.orEmpty()
            DruleFeedItem(
                id = HarnessCore.mapStr(fm, "id", "df_${System.nanoTime()}"),
                ts = (fm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                role = HarnessCore.mapStr(fm, "role", "drule"),
                source = DruleSourceType.fromWireId(HarnessCore.mapStr(fm, "source")),
                leadText = HarnessCore.mapStr(fm, "leadText"),
                tokensUsed = HarnessCore.mapInt(fm, "tokensUsed", 0),
                cards = (fm["cards"] as? List<*>)?.mapNotNull { DruleCardCodec.fromMap(it as? Map<*, *>, allowSentinelAction = true) }.orEmpty(),
                attachments = (fm["attachments"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }.orEmpty(),
                fileChanges = fcs,
                read = HarnessCore.mapBool(fm, "read", false)
            )
        }.orEmpty()

        val inbox = (m["inboxNotifications"] as? List<*>)?.mapNotNull { raw ->
            val nm = raw as? Map<*, *> ?: return@mapNotNull null
            DruleNotificationItem(
                id = HarnessCore.mapStr(nm, "id", "ni_${System.nanoTime()}"),
                ts = (nm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                packageName = HarnessCore.mapStr(nm, "packageName"),
                appLabel = HarnessCore.mapStr(nm, "appLabel"),
                title = HarnessCore.mapStr(nm, "title"),
                text = HarnessCore.mapStr(nm, "text"),
                category = HarnessCore.mapStr(nm, "category"),
                urgent = HarnessCore.mapBool(nm, "urgent", false),
                summarized = HarnessCore.mapBool(nm, "summarized", false)
            )
        }.orEmpty()

        val watchers = (m["watchers"] as? List<*>)?.mapNotNull { raw ->
            val wm = raw as? Map<*, *> ?: return@mapNotNull null
            DruleWatcher(
                id = HarnessCore.mapStr(wm, "id"),
                title = HarnessCore.mapStr(wm, "title"),
                kind = HarnessCore.mapStr(wm, "kind", "price"),
                url = HarnessCore.mapStr(wm, "url"),
                keyword = HarnessCore.mapStr(wm, "keyword"),
                thresholdValue = (wm["thresholdValue"] as? Number)?.toDouble() ?: 0.0,
                intervalMinutes = HarnessCore.mapInt(wm, "intervalMinutes", 60).coerceIn(15, 10080),
                enabled = HarnessCore.mapBool(wm, "enabled", true),
                lastCheckAt = (wm["lastCheckAt"] as? Number)?.toLong() ?: 0L,
                lastHash = HarnessCore.mapStr(wm, "lastHash"),
                lastNumericValue = (wm["lastNumericValue"] as? Number)?.toDouble(),
                lastSummary = HarnessCore.mapStr(wm, "lastSummary")
            )
        }.orEmpty()

        val memories = (m["memories"] as? List<*>)?.mapNotNull { raw ->
            val mm = raw as? Map<*, *> ?: return@mapNotNull null
            DruleMemoryItem(
                id = HarnessCore.mapStr(mm, "id"),
                kind = HarnessCore.mapStr(mm, "kind", "goal"),
                title = HarnessCore.mapStr(mm, "title"),
                detail = HarnessCore.mapStr(mm, "detail"),
                updatedAt = (mm["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            )
        }.orEmpty()

        val audit = (m["audit"] as? List<*>)?.mapNotNull { raw ->
            val am = raw as? Map<*, *> ?: return@mapNotNull null
            DruleAuditEntry(
                id = HarnessCore.mapStr(am, "id"),
                ts = (am["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                watcherTitle = HarnessCore.mapStr(am, "watcherTitle"),
                result = HarnessCore.mapStr(am, "result", "skipped_0tok"),
                tokensUsed = HarnessCore.mapInt(am, "tokensUsed", 0),
                note = HarnessCore.mapStr(am, "note")
            )
        }.orEmpty()

        val activities = (m["activities"] as? List<*>)?.mapNotNull { raw ->
            val am = raw as? Map<*, *> ?: return@mapNotNull null
            DruleActivityEntry(
                id = HarnessCore.mapStr(am, "id", "act_${System.nanoTime()}"),
                ts = (am["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                title = HarnessCore.mapStr(am, "title"),
                summary = HarnessCore.mapStr(am, "summary"),
                status = HarnessCore.mapStr(am, "status", "done"),
                iconKind = HarnessCore.mapStr(am, "iconKind", "task")
            )
        }.orEmpty()

        val routines = (m["routines"] as? List<*>)?.mapNotNull { raw ->
            val rm = raw as? Map<*, *> ?: return@mapNotNull null
            DruleRoutine(
                id = HarnessCore.mapStr(rm, "id", "rt_${System.nanoTime()}"),
                title = HarnessCore.mapStr(rm, "title"),
                prompt = HarnessCore.mapStr(rm, "prompt"),
                hour = HarnessCore.mapInt(rm, "hour", 9).coerceIn(0, 23),
                minute = HarnessCore.mapInt(rm, "minute", 0).coerceIn(0, 59),
                intervalMinutes = HarnessCore.mapInt(rm, "intervalMinutes", 0).coerceAtLeast(0),
                oneShot = HarnessCore.mapBool(rm, "oneShot", false),
                triggerAtMs = (rm["triggerAtMs"] as? Number)?.toLong() ?: 0L,
                enabled = HarnessCore.mapBool(rm, "enabled", true),
                lastRunAt = (rm["lastRunAt"] as? Number)?.toLong() ?: 0L,
                lastRunDayKey = HarnessCore.mapStr(rm, "lastRunDayKey"),
                lastSummary = HarnessCore.mapStr(rm, "lastSummary")
            )
        }.orEmpty()

        val doodles = (m["doodles"] as? List<*>)?.mapNotNull { raw ->
            val dm = raw as? Map<*, *> ?: return@mapNotNull null
            val svg = HarnessCore.mapStr(dm, "svgMarkup")
            if (!svg.contains("<svg", ignoreCase = true)) return@mapNotNull null
            DruleDoodleSketch(
                id = HarnessCore.mapStr(dm, "id", "ddl_${System.nanoTime()}"),
                mood = HarnessCore.mapStr(dm, "mood", "idle"),
                caption = HarnessCore.mapStr(dm, "caption"),
                svgMarkup = svg,
                ts = (dm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis()
            )
        }.orEmpty()

        synchronized(lock) {
            state = DruleState(
                config = DruleBudgetGuard.normalized(cfg),
                feed = feed,
                watchers = watchers,
                memories = memories,
                audit = audit,
                inboxNotifications = inbox,
                activities = activities,
                routines = routines,
                doodles = doodles
            )
        }
    }

    private fun serialize(s: DruleState): Map<String, Any?> = linkedMapOf(
        "config" to linkedMapOf(
            "launchHome" to s.config.launchHome,
            "onboardingDone" to s.config.onboardingDone,
            "assistantName" to s.config.assistantName,
            "avatarPath" to s.config.avatarPath,
            "customMascotDir" to s.config.customMascotDir,
            "userCallName" to s.config.userCallName,
            "toneStyle" to s.config.toneStyle,
            "customPersona" to s.config.customPersona.take(2000),
            "sandboxMode" to s.config.sandboxMode,
            "dailyWakeBudget" to s.config.dailyWakeBudget,
            "wakesUsedToday" to s.config.wakesUsedToday,
            "budgetDayKey" to s.config.budgetDayKey,
            "patrolBackendId" to s.config.patrolBackendId,
            "patrolProviderId" to s.config.patrolProviderId,
            "patrolModelId" to s.config.patrolModelId,
            "assistantBackendId" to s.config.assistantBackendId,
            "assistantProviderId" to s.config.assistantProviderId,
            "assistantModelId" to s.config.assistantModelId,
            "sourceScheduleEnabled" to s.config.sourceScheduleEnabled,
            "sourceWatchEnabled" to s.config.sourceWatchEnabled,
            "sourceShareEnabled" to s.config.sourceShareEnabled,
            "sourceCalendarEnabled" to s.config.sourceCalendarEnabled,
            "sourceNotifEnabled" to s.config.sourceNotifEnabled,
            "notifUrgentPushEnabled" to s.config.notifUrgentPushEnabled,
            "notifSummaryEnabled" to s.config.notifSummaryEnabled,
            "notifSummaryHour" to s.config.notifSummaryHour,
            "notifSummaryMinute" to s.config.notifSummaryMinute,
            "lastNotifSummaryDayKey" to s.config.lastNotifSummaryDayKey,
            "notifWhitelistPackages" to s.config.notifWhitelistPackages.toList(),
            "remoteNodeUrl" to s.config.remoteNodeUrl,
            "remoteNodeToken" to s.config.remoteNodeToken,
            "morningBriefHour" to s.config.morningBriefHour,
            "morningBriefMinute" to s.config.morningBriefMinute,
            "eveningReviewEnabled" to s.config.eveningReviewEnabled,
            "eveningReviewHour" to s.config.eveningReviewHour,
            "eveningReviewMinute" to s.config.eveningReviewMinute,
            "lastPatrolAt" to s.config.lastPatrolAt,
            "lastBriefSlotKey" to s.config.lastBriefSlotKey,
            "lastMorningBriefDayKey" to s.config.lastMorningBriefDayKey,
            "lastEveningBriefDayKey" to s.config.lastEveningBriefDayKey,
            "lastCalendarAlertKey" to s.config.lastCalendarAlertKey,
            "introShown" to s.config.introShown
        ),
        "feed" to s.feed.takeLast(120).map { f ->
            linkedMapOf(
                "id" to f.id, "ts" to f.ts, "role" to f.role, "source" to f.source.wireId,
                "leadText" to f.leadText.take(200_000), "tokensUsed" to f.tokensUsed,
                "read" to f.read, "cards" to f.cards.map { DruleCardCodec.toMap(it) },
                "attachments" to f.attachments.take(12),
                "fileChanges" to f.fileChanges.take(20).map { fc ->
                    linkedMapOf("path" to fc.path, "op" to fc.op, "adds" to fc.adds, "dels" to fc.dels, "diffText" to fc.diffText.take(2400))
                }
            )
        },
        "doodles" to s.doodles.takeLast(24).map { d ->
            linkedMapOf("id" to d.id, "mood" to d.mood, "caption" to d.caption, "svgMarkup" to d.svgMarkup, "ts" to d.ts)
        },
        "inboxNotifications" to s.inboxNotifications.takeLast(200).map { n ->
            linkedMapOf(
                "id" to n.id, "ts" to n.ts, "packageName" to n.packageName, "appLabel" to n.appLabel,
                "title" to n.title.take(200), "text" to n.text.take(600), "category" to n.category,
                "urgent" to n.urgent, "summarized" to n.summarized
            )
        },
        "activities" to s.activities.take(150).map { a ->
            linkedMapOf(
                "id" to a.id, "ts" to a.ts, "title" to a.title.take(120),
                "summary" to a.summary.take(360), "status" to a.status, "iconKind" to a.iconKind
            )
        },
        "routines" to s.routines.map { r ->
            linkedMapOf(
                "id" to r.id, "title" to r.title.take(120), "prompt" to r.prompt.take(1600),
                "hour" to r.hour, "minute" to r.minute, "intervalMinutes" to r.intervalMinutes,
                "oneShot" to r.oneShot, "triggerAtMs" to r.triggerAtMs, "enabled" to r.enabled, "lastRunAt" to r.lastRunAt,
                "lastRunDayKey" to r.lastRunDayKey, "lastSummary" to r.lastSummary.take(360)
            )
        },
        "watchers" to s.watchers.map { w ->
            linkedMapOf(
                "id" to w.id, "title" to w.title, "kind" to w.kind, "url" to w.url,
                "keyword" to w.keyword, "thresholdValue" to w.thresholdValue,
                "intervalMinutes" to w.intervalMinutes, "enabled" to w.enabled,
                "lastCheckAt" to w.lastCheckAt, "lastHash" to w.lastHash,
                "lastNumericValue" to w.lastNumericValue, "lastSummary" to w.lastSummary.take(400)
            )
        },
        "memories" to s.memories.map { m ->
            linkedMapOf("id" to m.id, "kind" to m.kind, "title" to m.title, "detail" to m.detail.take(1200), "updatedAt" to m.updatedAt)
        },
        "audit" to s.audit.take(120).map { a ->
            linkedMapOf("id" to a.id, "ts" to a.ts, "watcherTitle" to a.watcherTitle, "result" to a.result, "tokensUsed" to a.tokensUsed, "note" to a.note.take(400))
        }
    )
}
