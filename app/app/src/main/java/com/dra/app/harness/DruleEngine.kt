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

data class DruleChoiceOption(
    val id: String,
    val label: String,
    val reply: String = label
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

    /** Muse-style inline dashed-outline decision buttons inside a chat bubble (1-tap reply + optional approval log). */
    data class ChoiceCard(
        override val id: String,
        val prompt: String = "",
        val options: List<DruleChoiceOption> = emptyList(),
        val selectedOptionId: String = "",
        val recordApproval: Boolean = true
    ) : DruleCard()
}

data class DruleDoodleSketch(
    val id: String,
    val mood: String = "idle",
    val caption: String = "",
    val svgMarkup: String = "",
    val ts: Long = System.currentTimeMillis()
)

data class DruleActionReceipt(
    val id: String,
    val tool: String,
    val target: String = "",
    val before: String = "",
    val after: String = "",
    val ok: Boolean = true,
    val error: String = "",
    val ts: Long = System.currentTimeMillis(),
    val undoKind: String = "",
    val undoPayloadJson: String = "",
    val undone: Boolean = false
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
    val receipts: List<DruleActionReceipt> = emptyList(),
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
    val lastSummary: String = "",
    val retryAfterAtMs: Long = 0L
)

data class DruleMemoryItem(
    val id: String,
    val kind: String = "goal", // "profile" | "goal" | "preference" | "fact" | "relationship" | "routine"
    val title: String,
    val detail: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val source: String = "manual", // "user_chat" | "notif" | "calendar" | "web" | "import" | "manual"
    val confidence: Float = 1.0f,
    val lastUsedAt: Long = 0L,
    val expiresAt: Long = 0L,
    val pinned: Boolean = false,
    val workspaceId: String = "",
    val tags: List<String> = emptyList()
)

data class DruleMemoryDraft(
    val id: String,
    val kind: String = "fact",
    val title: String,
    val detail: String,
    val source: String = "user_chat",
    val confidence: Float = 0.85f,
    val conflictId: String = "",
    val conflictTitle: String = "",
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

data class DruleSideChatMessage(
    val id: String,
    val role: String = "user", // "user" | "drule"
    val text: String,
    val ts: Long = System.currentTimeMillis(),
    val tokensUsed: Int = 0,
    val attachments: List<String> = emptyList(),
    val cards: List<DruleCard> = emptyList(),
    val receipts: List<DruleActionReceipt> = emptyList()
)

data class DruleSideChat(
    val id: String,
    val targetKind: String = "card", // "standalone" | "tracker" | "board" | "card"
    val targetId: String,
    val title: String,
    val messages: List<DruleSideChatMessage> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pinned: Boolean = false
)

data class DruleSavedBoard(
    val id: String,
    val title: String,
    val kind: String = "html", // "html" | "svg" | "table" | "markdown"
    val code: String = "",
    val spaceId: String = "",
    val sourceUrl: String = "",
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

data class DruleActivityStep(
    val id: String,
    val label: String,
    val detail: String = "",
    val status: String = "running", // "running" | "done" | "error"
    val ts: Long = System.currentTimeMillis()
)

data class DruleActivityEntry(
    val id: String,
    val ts: Long = System.currentTimeMillis(),
    val title: String,
    val summary: String = "",
    val status: String = "done", // "running" | "done" | "error"
    val iconKind: String = "task", // "notif" | "file" | "web" | "routine" | "memory" | "quota" | "persona" | "group" | "task"
    val steps: List<DruleActivityStep> = emptyList()
)

data class DruleRoutineRun(
    val id: String,
    val ts: Long,
    val ok: Boolean,
    val durationMs: Long = 0L,
    val note: String = ""
)

data class DruleApprovalRecord(
    val id: String,
    val ts: Long,
    val title: String,
    val detail: String = "",
    val scope: String = "once",
    val decision: String = "allowed",
    val toolName: String = "",
    val targetKey: String = ""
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
    val lastSummary: String = "",
    val runHistory: List<DruleRoutineRun> = emptyList()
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
    val sourceShareEnabled: Boolean = false,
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
    val introShown: Boolean = false,
    val privacyNoticeSeenV130: Boolean = false,
    val live3dEnabled: Boolean = true,
    val activeSpaceId: String = "",
    val memoryDraftReviewEnabled: Boolean = false,
    val watcherLlmSummaryEnabled: Boolean = false,
    val localOnlyNoCloudNotif: Boolean = false,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val maxProactiveNotifsPerDay: Int = 0,
    val proactiveNotifsSentToday: Int = 0,
    val proactiveNotifDayKey: String = "",
    val heartbeatEnabled: Boolean = true,
    val heartbeatIntervalMinutes: Int = 0, // 0 = unrestricted / organic proactive companionship
    val lastHeartbeatAt: Long = 0L,
    val autoMemoryEnabled: Boolean = true,
    val eventProactiveEnabled: Boolean = true,
    val fastBackendId: String = "",
    val fastProviderId: String = "",
    val fastModelId: String = ""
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
    val doodles: List<DruleDoodleSketch> = emptyList(),
    val memoryDrafts: List<DruleMemoryDraft> = emptyList(),
    val sideChats: List<DruleSideChat> = emptyList(),
    val savedBoards: List<DruleSavedBoard> = emptyList(),
    val approvals: List<DruleApprovalRecord> = emptyList(),
    val mind: DruleMindState = DruleMindState()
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
    // Match full ungrouped integers (e.g. ¥1234.56) or properly comma-grouped numbers (e.g. ¥12,345.00)
    // without letting a 1-3 digit prefix truncate 4+ digit prices.
    private val PRICE_RX = Regex("""(?:[¥￥$]\s*|CNY\s*|RMB\s*)(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""")

    fun sha256Short(text: String): String {
        val norm = text.replace(Regex("""\s+"""), " ").trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun extractFirstPrice(text: String): Double? {
        val m = PRICE_RX.find(text) ?: return null
        return m.groupValues[1].replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    }

    fun evaluate(watcher: DruleWatcher, fetchedBody: String): PrecheckDecision {
        val clean = fetchedBody.trim()
        if (clean.isEmpty()) return PrecheckDecision(false, "empty_body", watcher.lastHash)
        val newHash = sha256Short(clean)
        val keywordMatches = watcher.keyword.isBlank() || clean.contains(watcher.keyword, ignoreCase = true)
        val num = if (watcher.kind == "price") extractFirstPrice(clean) else null
        if (watcher.lastHash.isBlank()) {
            // Always record initial baseline even when keyword is not yet present so later appearances wake cleanly.
            return PrecheckDecision(
                shouldWake = false,
                reason = if (keywordMatches) "baseline_recorded" else "baseline_keyword_absent",
                newHash = newHash,
                extractedNumeric = num
            )
        }
        if (!keywordMatches) {
            return PrecheckDecision(false, "keyword_not_found", newHash, extractedNumeric = num)
        }
        if (newHash == watcher.lastHash) {
            return PrecheckDecision(false, "unchanged_hash", newHash, extractedNumeric = num)
        }
        if (watcher.kind == "price" && num != null && watcher.lastNumericValue != null) {
            val delta = num - watcher.lastNumericValue
            if (watcher.thresholdValue.isFinite() && watcher.thresholdValue > 0.0 && kotlin.math.abs(delta) < watcher.thresholdValue) {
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
    private val OTP_RX = Regex(
        """验证码|校验码|动态密码|verification\s*code|your\s+code\s+(?:is|:)|one[-\s]*time(?:\s+code|\s+password)?|\botp\b|passcode|2fa|security\s*code""",
        RegexOption.IGNORE_CASE
    )
    private val CODE_DIGIT_REDACT_RX = Regex("""((?:验证码|校验码|取件码|code|otp|pin|passcode)\s*(?:is|为|是|:|：)?\s*)[A-Za-z0-9]{4,8}""", RegexOption.IGNORE_CASE)
    private val CARD_DIGIT_REDACT_RX = Regex("""\b(?:\d[ -]*?){13,19}\b""")
    private val AMOUNT_REDACT_RX = Regex("""(?:[¥￥$]|CNY|RMB)\s*\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?|(?:[¥￥$]|CNY|RMB)\s*\d+(?:\.\d{1,2})?""")
    private val URGENT_RX = Regex("""支付成功|扣款|入账|转账|退款|消费|付款|待支付|航班|延误|登机|火车|高铁|改签|会议.*(取消|变更|开始)|面试|紧急|快递已(送达|放)|已发货|派送中|已签收|取件码|外卖.*(送达|即将)|账单|到期|\b(?:payment|charged|invoice|bill\s*due|delivered|out\s*for\s*delivery|flight\s*(?:delay|cancel|change)|boarding|urgent)\b""", RegexOption.IGNORE_CASE)

    fun redactSensitiveText(text: String): String {
        if (text.isBlank()) return text
        var out = MemoryStore.redactSecrets(text)
        out = CODE_DIGIT_REDACT_RX.replace(out) { "${it.groupValues[1]}[REDACTED]" }
        out = CARD_DIGIT_REDACT_RX.replace(out, "[CARD]")
        return out
    }

    fun redactForCloudPrompt(text: String): String {
        if (text.isBlank()) return text
        return AMOUNT_REDACT_RX.replace(redactSensitiveText(text), "[AMOUNT]")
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
        if (pkg in IGNORED_PKGS) return true
        if (SENSITIVE_PKG_RX.containsMatchIn(pkg)) return true
        val combined = "$title $text"
        if (OTP_RX.containsMatchIn(combined)) return true
        val isUrgent = URGENT_RX.containsMatchIn(combined)
        // Allow urgent travel/flight/rail notifications even when tagged transport/service by the OS.
        if (category == "progress" || ((category == "transport" || category == "service") && !isUrgent)) return true
        if (isOngoing && !isUrgent) return true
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
            Regex("""wechat|微信|qq|telegram|whatsapp|slack|discord|钉钉|飞书|lark|消息|短信|\bsms\b|mail|邮件""").containsMatchIn(s) ->
                if (zh) "消息与邮件" else "Messages & Mail"
            Regex("""支付|银行|账单|扣款|入账|转账|退款|alipay|支付宝|wallet|bank|\bpay\b""").containsMatchIn(s) ->
                if (zh) "财务与账单" else "Finance"
            Regex("""快递|菜鸟|丰巢|取件|外卖|美团|饿了么|订单|物流|delivery|order""").containsMatchIn(s) ->
                if (zh) "订单与物流" else "Orders & Delivery"
            Regex("""日历|日程|会议|提醒|闹钟|calendar|meeting|remind""").containsMatchIn(s) ->
                if (zh) "日程与提醒" else "Schedule"
            Regex("""github|gitlab|jira|linear|vercel|\bci\b|\bbuild\b|\bpr\b|\bissue\b""").containsMatchIn(s) ->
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
        if (r.oneShot) {
            // Never re-fire a one-shot routine that has already succeeded once.
            if (r.lastRunAt > 0L) return false
            if (r.triggerAtMs > 0L) return nowMs >= r.triggerAtMs
        }
        if (r.triggerAtMs > 0L && nowMs < r.triggerAtMs) return false
        if (r.triggerAtMs > 0L && r.intervalMinutes > 0 && r.lastRunAt <= 0L) {
            return nowMs >= r.triggerAtMs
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

    fun nextAlarmAtMs(
        config: DruleConfig,
        routines: List<DruleRoutine> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        mind: DruleMindState = DruleMindState()
    ): Long {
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
                val baseTarget = if (r.lastRunAt > 0L) {
                    r.lastRunAt + r.intervalMinutes.coerceAtLeast(1) * 60_000L
                } else if (r.triggerAtMs > 0L) {
                    r.triggerAtMs
                } else {
                    nowMs + 5_000L
                }
                val target = if (r.triggerAtMs > nowMs) maxOf(baseTarget, r.triggerAtMs) else baseTarget
                candidates.add(target.coerceAtLeast(nowMs + 5_000L))
            } else {
                addSlot(r.hour, r.minute)
            }
        }
        if (config.heartbeatEnabled) {
            val target = if (mind.nextRandomWakeAt > nowMs + 15_000L) {
                mind.nextRandomWakeAt
            } else {
                DruleMindEngine.computeNextRandomWakeAt(mind, config.heartbeatIntervalMinutes, nowMs)
            }
            candidates.add(target.coerceAtLeast(nowMs + 15_000L))
        }
        return candidates.minOrNull() ?: (nowMs + 15L * 60_000L)
    }

    /** Authentic, honest self-introduction shown on first open (zero fake prices or demo cards). */
    fun buildHonestIntroText(zh: Boolean, morningHm: String): String = if (zh) {
        "你好，我是 **Drule**，你的本地优先个人助理。\n\n" +
            "- 平时以 **0 Token** 在本机安静巡检网页/价格/RSS 盯防与日历（通知与隐私桥默认关闭，可随时开启）。\n" +
            "- 每天 **$morningHm** 会主动向你发一条真实简报；不可逆删除与群聊外发在**所有权限档位**都会先冻结等你单次确认。\n" +
            "- 记忆与日志仅存本机，仅在调用模型时发送必要上下文（可按需脱敏）。"
    } else {
        "Hi, I'm **Drule**, your local-first personal assistant.\n\n" +
            "- I check watchers (web, price, RSS) and calendar locally at **0 Token** when unchanged (notification & bridge opt-ins start OFF).\n" +
            "- I send a real daily check-in at **$morningHm**, and pause irreversible deletions and external forwards for one-tap approval across **all** access tiers.\n" +
            "- Memories and logs stay stored locally; only required context is sent to your chosen model."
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

/** Policy-table Sentinel v2 gate for irreversible/external/mutating actions. */
object DruleSentinelGate {
    enum class RiskClass { READ, WRITE, DESTRUCTIVE, EXTERNAL, IDENTITY, CONFIG }

    private val DESTRUCTIVE_TOOLS = setOf(
        "delete_file", "delete_workspace_file", "remove_file", "rm",
        "delete_memory", "delete_routine", "delete_watcher", "git_reset"
    )
    private val EXTERNAL_TOOLS = setOf(
        "delegate_to_group", "send_message", "send_email", "pay", "purchase",
        "git_push", "phone_tap", "phone_input", "phone_swipe", "phone_use",
        "quick_app_action", "browser_control", "mcp_call"
    )
    private val WRITE_OR_EXEC_TOOLS = setOf(
        "write_file", "write_workspace_file", "edit_file", "edit_workspace_file", "patch_file",
        "move_file", "shell", "run_shell", "exec", "run_python", "run_js"
    )
    private val IDENTITY_TOOLS = setOf("rename_self")
    private val CONFIG_TOOLS = setOf("add_routine", "toggle_routine", "add_watcher", "save_memory", "summarize_notifications")

    fun riskOf(toolName: String): RiskClass {
        val norm = toolName.trim().lowercase().removePrefix("drule_")
        return when {
            norm in DESTRUCTIVE_TOOLS || norm.contains("delete") || norm.contains("remove_file") -> RiskClass.DESTRUCTIVE
            norm in EXTERNAL_TOOLS || norm.contains("pay") || norm.contains("purchase") || norm.contains("send_email") || norm.contains("send_message") -> RiskClass.EXTERNAL
            norm in WRITE_OR_EXEC_TOOLS -> RiskClass.WRITE
            norm in IDENTITY_TOOLS -> RiskClass.IDENTITY
            norm in CONFIG_TOOLS -> RiskClass.CONFIG
            else -> RiskClass.READ
        }
    }

    /**
     * Hard gate that applies across ALL tiers (including FULL_ACCESS) for irreversible deletions
     * and external side effects; READ_ONLY freezes all mutating risk classes separately.
     */
    fun requiresHardGate(toolName: String, targetSummary: String = ""): Boolean {
        val norm = toolName.trim().lowercase().removePrefix("drule_")
        val risk = riskOf(norm)
        if (risk == RiskClass.DESTRUCTIVE || risk == RiskClass.EXTERNAL) return true
        if (norm in setOf("shell", "run_shell", "exec", "run_python", "run_js")) return true
        val tLow = targetSummary.lowercase()
        return tLow.contains("rm -") || tLow.contains("drop table") || tLow.contains("checkout")
    }

    fun shouldFreezeForTier(toolName: String, sandboxModeWire: String, targetSummary: String = ""): Boolean {
        val risk = riskOf(toolName)
        if (risk == RiskClass.DESTRUCTIVE || risk == RiskClass.EXTERNAL) return true
        if (sandboxModeWire == SandboxMode.READ_ONLY.wireId && risk != RiskClass.READ) return true
        val tLow = targetSummary.lowercase()
        return tLow.contains("rm -") || tLow.contains("drop table")
    }

    fun isKnownExecutableAction(toolName: String): Boolean {
        val norm = toolName.trim().lowercase().removePrefix("drule_")
        return norm in setOf(
            "noop_simulate", "delete_workspace_file", "delete_file", "write_workspace_file",
            "edit_workspace_file", "rename_self", "add_routine", "toggle_routine",
            "delete_routine", "add_watcher", "delete_watcher", "save_memory",
            "delete_memory", "delegate_to_group", "summarize_notifications"
        )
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
    private val PARTIAL_FENCE_RX = Regex("""```drule-(?:cards|actions?|view|doodle)[\s\S]*$""", RegexOption.IGNORE_CASE)
    private val ACTION_FENCE_RX = Regex("""```drule-actions?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    /** Hides closed OR unclosed internal `drule-*` JSON/code fences during live streaming AND final render. */
    fun stripPartialCardFence(raw: String): String =
        raw.replace(FENCE_RX, "")
            .replace(ACTION_FENCE_RX, "")
            .replace(VIEW_FENCE_RX, "")
            .replace(DOODLE_FENCE_RX, "")
            .replace(MOODLE_EMPTY_RX, "")
            .replace(MOOD_RX, "")
            .replace(PARTIAL_FENCE_RX, "")
            .let(DruleMindEngine::stripPartialMindTag)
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

    private val JSON_TOOL_FENCE_RX = Regex("""```json\s*(\[[\s\S]*?"(?:tool|action)"\s*:[\s\S]*?\]|\{[\s\S]*?"(?:tool|action)"\s*:[\s\S]*?\})\s*```""", RegexOption.IGNORE_CASE)

    fun extractActions(raw: String): Pair<String, List<DruleActionCall>> {
        val actionMatches = ACTION_FENCE_RX.findAll(raw).toList()
        val jsonToolMatches = if (actionMatches.isEmpty()) JSON_TOOL_FENCE_RX.findAll(raw).toList() else emptyList()
        val matches = actionMatches + jsonToolMatches
        if (matches.isEmpty()) return raw.trim() to emptyList()
        var cleaned = raw.replace(ACTION_FENCE_RX, "")
        if (jsonToolMatches.isNotEmpty()) cleaned = cleaned.replace(JSON_TOOL_FENCE_RX, "")
        cleaned = cleaned.trim()
        val allCalls = ArrayList<DruleActionCall>()
        for (m in matches) {
            val rawBody = m.groupValues[1].trim()
            val candidateBodies = listOf(
                rawBody,
                rawBody.replace(Regex(""",\s*([}\]])"""), "$1")
            ).distinct()
            var parsed: List<DruleActionCall> = emptyList()
            for (body in candidateBodies) {
                val items: List<Any?> = runCatching {
                    when {
                        body.startsWith("[") -> JsonCodec.parseList(body)
                        body.startsWith("{") -> listOf(JsonCodec.parseMap(body))
                        else -> emptyList()
                    }
                }.getOrDefault(emptyList())
                if (items.isNotEmpty()) {
                    parsed = items.mapNotNull { item ->
                        val mm = item as? Map<*, *> ?: return@mapNotNull null
                        val toolField = HarnessCore.mapStr(mm, "tool")
                        val actionField = HarnessCore.mapStr(mm, "action")
                        val nameField = HarnessCore.mapStr(mm, "name")
                        val tool = toolField.ifBlank { actionField }.ifBlank { nameField }
                        if (tool.isBlank()) return@mapNotNull null
                        val argsMap = linkedMapOf<String, Any?>()
                        val rawArgs = mm["args"] as? Map<*, *> ?: mm["arguments"] as? Map<*, *> ?: mm
                        val toolIsFromName = toolField.isBlank() && actionField.isBlank()
                        for ((k, v) in rawArgs) {
                            val ks = k?.toString() ?: continue
                            if (ks == "tool" || ks == "action" || ks == "args" || ks == "arguments" || (ks == "name" && rawArgs === mm && toolIsFromName)) continue
                            argsMap[ks] = v
                        }
                        DruleActionCall(tool.trim().lowercase().removePrefix("drule_"), argsMap)
                    }
                    if (parsed.isNotEmpty()) break
                }
            }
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
        is DruleCard.ChoiceCard -> linkedMapOf(
            "type" to "choices", "id" to card.id, "prompt" to card.prompt,
            "selectedOptionId" to card.selectedOptionId,
            "recordApproval" to card.recordApproval,
            "options" to card.options.take(6).map { opt ->
                linkedMapOf("id" to opt.id, "label" to opt.label, "reply" to opt.reply)
            }
        )
    }

    private fun sanitizeCardUrl(raw: String): String {
        val u = raw.trim()
        if (u.isBlank()) return ""
        val low = u.lowercase()
        return if (low.startsWith("https://") || low.startsWith("http://") || low.startsWith("github://")) u.take(1024) else ""
    }

    fun fromMap(m: Map<*, *>?, allowSentinelAction: Boolean = false): DruleCard? {
        if (m == null) return null
        val id = HarnessCore.mapStr(m, "id").ifBlank { "dc_${System.nanoTime()}" }.take(96)
        return when (HarnessCore.mapStr(m, "type").lowercase()) {
            "sparkline" -> {
                val pts = ((m["points"] as? List<*>) ?: (m["values"] as? List<*>) ?: (m["data"] as? List<*>))
                    ?.mapNotNull { (it as? Number)?.toFloat()?.takeIf(Float::isFinite) }?.take(200).orEmpty()
                DruleCard.SparklineCard(
                    id = id,
                    kicker = HarnessCore.mapStr(m, "kicker").take(80),
                    title = HarnessCore.mapStr(m, "title").take(120),
                    currentValue = HarnessCore.mapStr(m, "currentValue").take(64),
                    deltaLabel = HarnessCore.mapStr(m, "deltaLabel").take(64),
                    points = if (pts.size >= 2) pts else listOf(0.5f, 0.5f),
                    leftCaption = HarnessCore.mapStr(m, "leftCaption").take(64),
                    rightCaption = HarnessCore.mapStr(m, "rightCaption").take(64),
                    primaryLabel = HarnessCore.mapStr(m, "primaryLabel", "查看详情").take(40),
                    primaryUrl = sanitizeCardUrl(HarnessCore.mapStr(m, "primaryUrl")),
                    secondaryLabel = HarnessCore.mapStr(m, "secondaryLabel").take(40),
                    delegateGroupId = HarnessCore.mapStr(m, "delegateGroupId").take(80)
                )
            }
            "calendar" -> DruleCard.CalendarRibbonCard(
                id = id,
                title = HarnessCore.mapStr(m, "title").take(120),
                subtitle = HarnessCore.mapStr(m, "subtitle").take(200),
                timeRange = HarnessCore.mapStr(m, "timeRange").take(80),
                dismissed = HarnessCore.mapBool(m, "dismissed", false)
            )
            "todo" -> {
                val items = (m["items"] as? List<*>)?.take(100)?.mapNotNull { raw ->
                    val im = raw as? Map<*, *> ?: return@mapNotNull null
                    DruleTodoItem(
                        id = HarnessCore.mapStr(im, "id").ifBlank { "td_${System.nanoTime()}" }.take(64),
                        text = HarnessCore.mapStr(im, "text").take(240),
                        done = HarnessCore.mapBool(im, "done", false)
                    )
                }.orEmpty()
                DruleCard.TodoListCard(id = id, title = HarnessCore.mapStr(m, "title").take(120), items = items)
            }
            "digest" -> DruleCard.DigestCard(
                id = id,
                sourceTitle = HarnessCore.mapStr(m, "sourceTitle").take(120),
                sourceUrl = sanitizeCardUrl(HarnessCore.mapStr(m, "sourceUrl")),
                summary = HarnessCore.mapStr(m, "summary").take(1200),
                bullets = (m["bullets"] as? List<*>)?.take(20)?.mapNotNull { it?.toString()?.take(240) }.orEmpty()
            )
            "notif_summary" -> {
                val rawList = (m["categories"] as? List<*>) ?: (m["sources"] as? List<*>) ?: (m["groups"] as? List<*>)
                val cats = rawList?.take(30)?.mapNotNull { raw ->
                    val cm = raw as? Map<*, *> ?: return@mapNotNull null
                    val hl = ((cm["highlights"] as? List<*>) ?: (cm["items"] as? List<*>) ?: (cm["samples"] as? List<*>))
                        ?.take(12)
                        ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank)?.take(200) }
                        ?.toMutableList() ?: mutableListOf()
                    val stText = HarnessCore.mapStr(cm, "state").ifBlank { HarnessCore.mapStr(cm, "reason") }
                    if (stText.isNotBlank() && hl.isEmpty()) hl.add(stText.take(200))
                    val nm = HarnessCore.mapStr(cm, "name").ifBlank { HarnessCore.mapStr(cm, "title") }.take(60)
                    if (nm.isBlank()) return@mapNotNull null
                    DruleNotifCategory(
                        name = nm,
                        count = HarnessCore.mapInt(cm, "count", hl.size).coerceAtLeast(0),
                        highlights = hl
                    )
                }.orEmpty()
                val kept = HarnessCore.mapInt(m, "kept", -1)
                val dropped = HarnessCore.mapInt(m, "dropped", -1)
                val autoNote = HarnessCore.mapStr(m, "note").ifBlank {
                    if (kept >= 0 || dropped >= 0) "保留 ${kept.coerceAtLeast(0)} · 过滤 ${dropped.coerceAtLeast(0)}" else ""
                }.take(200)
                DruleCard.NotifSummaryCard(
                    id = id,
                    title = HarnessCore.mapStr(m, "title", "通知分类汇总").take(120),
                    totalCount = HarnessCore.mapInt(m, "totalCount", HarnessCore.mapInt(m, "total", cats.sumOf { it.count })).coerceAtLeast(0),
                    categories = cats,
                    note = autoNote
                )
            }
            "table" -> {
                val headers = ((m["headers"] as? List<*>) ?: (m["columns"] as? List<*>))?.take(24)?.mapNotNull { it?.toString()?.take(80) }.orEmpty()
                val rows = (m["rows"] as? List<*>)?.take(120)?.mapNotNull { row ->
                    (row as? List<*>)?.take(24)?.map { it?.toString().orEmpty().take(240) }
                }.orEmpty()
                DruleCard.DataTableCard(
                    id = id,
                    title = HarnessCore.mapStr(m, "title").take(120),
                    headers = headers,
                    rows = rows,
                    footnote = HarnessCore.mapStr(m, "footnote").take(240)
                )
            }
            "sentinel" -> {
                if (!allowSentinelAction) null
                else DruleCard.SentinelGateCard(
                    id = id,
                    taskTitle = HarnessCore.mapStr(m, "taskTitle").take(120),
                    toolName = HarnessCore.mapStr(m, "toolName").take(64),
                    targetSummary = HarnessCore.mapStr(m, "targetSummary").take(240),
                    status = HarnessCore.mapStr(m, "status", "pending").let { if (it in setOf("pending", "allowed_once", "denied")) it else "pending" },
                    createdAt = (m["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    actionTool = HarnessCore.mapStr(m, "actionTool").take(64),
                    actionArgsJson = HarnessCore.mapStr(m, "actionArgsJson").take(65_536),
                    resultNote = HarnessCore.mapStr(m, "resultNote").take(240),
                    workspaceId = HarnessCore.mapStr(m, "workspaceId").take(96)
                )
            }
            "custom_view" -> DruleCard.CustomViewCard(
                id = id,
                title = HarnessCore.mapStr(m, "title").take(80),
                kind = HarnessCore.mapStr(m, "kind", "html").let { if (it == "svg") "svg" else "html" },
                code = HarnessCore.mapStr(m, "code").take(65_536),
                heightDp = HarnessCore.mapInt(m, "heightDp", 220).coerceIn(100, 720)
            )
            "choices" -> {
                val opts = (m["options"] as? List<*>)?.take(6)?.mapIndexedNotNull { idx, raw ->
                    when (raw) {
                        is String -> raw.trim().takeIf { it.isNotBlank() }?.let {
                            DruleChoiceOption(id = "opt_$idx", label = it.take(60), reply = it.take(200))
                        }
                        is Map<*, *> -> {
                            val lbl = HarnessCore.mapStr(raw, "label").ifBlank { HarnessCore.mapStr(raw, "text") }.take(60)
                            if (lbl.isBlank()) null else DruleChoiceOption(
                                id = HarnessCore.mapStr(raw, "id").ifBlank { "opt_$idx" }.take(40),
                                label = lbl,
                                reply = HarnessCore.mapStr(raw, "reply").ifBlank { lbl }.take(200)
                            )
                        }
                        else -> null
                    }
                }.orEmpty()
                if (opts.isEmpty()) null else DruleCard.ChoiceCard(
                    id = id,
                    prompt = HarnessCore.mapStr(m, "prompt").take(160),
                    options = opts,
                    selectedOptionId = HarnessCore.mapStr(m, "selectedOptionId").take(40),
                    recordApproval = HarnessCore.mapBool(m, "recordApproval", true)
                )
            }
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

    @Volatile var lastSaveError: String = ""

    fun update(transform: (DruleState) -> DruleState): DruleState = synchronized(lock) {
        val prev = state
        val next = transform(prev)
        if (save(next)) {
            state = next
            lastSaveError = ""
            next
        } else {
            // Keep memory and disk aligned when persistence fails (no phantom "saved" UI).
            state = prev
            prev
        }
    }

    fun updateChecked(transform: (DruleState) -> DruleState): Result<DruleState> = synchronized(lock) {
        val prev = state
        val next = transform(prev)
        if (save(next)) {
            state = next
            lastSaveError = ""
            Result.success(next)
        } else {
            state = prev
            Result.failure(java.io.IOException(lastSaveError.ifBlank { "DruleStore persistence failed" }))
        }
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
            },
            sideChats = cur.sideChats.map { sc ->
                if (sc.messages.none { it.id == feedId }) sc
                else sc.copy(
                    messages = sc.messages.map { m ->
                        if (m.id != feedId) m
                        else m.copy(
                            cards = m.cards.map { c ->
                                if (c is DruleCard.TodoListCard && c.id == cardId) {
                                    c.copy(items = c.items.map { ti -> if (ti.id == todoId) ti.copy(done = !ti.done) else ti })
                                } else c
                            }
                        )
                    }
                )
            }
        )
    }

    fun resolveSentinel(sentinelId: String, allowOnce: Boolean, resultNote: String = ""): Pair<DruleCard.SentinelGateCard?, DruleState> {
        var resolved: DruleCard.SentinelGateCard? = null
        val next = update { cur ->
            val nextStatus = if (allowOnce) "allowed_once" else "denied"
            fun patchCard(c: DruleCard): DruleCard {
                return if (c is DruleCard.SentinelGateCard && c.id == sentinelId && c.status == "pending") {
                    val updated = c.copy(status = nextStatus, resultNote = resultNote.ifBlank { c.resultNote })
                    resolved = updated
                    updated
                } else c
            }
            cur.copy(
                feed = cur.feed.map { item ->
                    item.copy(cards = item.cards.map(::patchCard))
                },
                sideChats = cur.sideChats.map { sc ->
                    if (sc.messages.none { m -> m.cards.any { it is DruleCard.SentinelGateCard && it.id == sentinelId } }) sc
                    else sc.copy(messages = sc.messages.map { m -> m.copy(cards = m.cards.map(::patchCard)) })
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
        fun patchCard(c: DruleCard): DruleCard =
            if (c is DruleCard.SentinelGateCard && c.id == sentinelId) c.copy(resultNote = resultNote.take(240)) else c
        cur.copy(
            feed = cur.feed.map { item ->
                item.copy(cards = item.cards.map(::patchCard))
            },
            sideChats = cur.sideChats.map { sc ->
                if (sc.messages.none { m -> m.cards.any { it is DruleCard.SentinelGateCard && it.id == sentinelId } }) sc
                else sc.copy(messages = sc.messages.map { m -> m.copy(cards = m.cards.map(::patchCard)) })
            }
        )
    }

    fun exportJson(redactSensitive: Boolean = true): String = synchronized(lock) {
        val raw = serialize(state).toMutableMap()
        val cfg = (raw["config"] as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }?.toMutableMap()
        if (cfg != null) {
            if ((cfg["remoteNodeToken"] as? String).orEmpty().isNotBlank()) cfg["remoteNodeToken"] = "[REDACTED]"
            val rUrl = (cfg["remoteNodeUrl"] as? String).orEmpty()
            if (rUrl.contains("://") && rUrl.contains("@")) {
                cfg["remoteNodeUrl"] = rUrl.replace(Regex("""(https?://)[^/@]+@"""), "$1[REDACTED]@")
            }
            raw["config"] = cfg
        }
        if (redactSensitive) {
            raw["inboxNotifications"] = (raw["inboxNotifications"] as? List<*>)?.map { item ->
                val m = (item as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }?.toMutableMap() ?: return@map item
                m["title"] = "[REDACTED]"
                m["text"] = "[REDACTED]"
                m
            } ?: emptyList<Any?>()
            raw["memories"] = (raw["memories"] as? List<*>)?.map { item ->
                val m = (item as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }?.toMutableMap() ?: return@map item
                m["detail"] = DruleInboxHelper.redactForCloudPrompt((m["detail"] as? String).orEmpty())
                m
            } ?: emptyList<Any?>()
            raw["approvals"] = (raw["approvals"] as? List<*>)?.map { item ->
                val m = (item as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v }?.toMutableMap() ?: return@map item
                m["detail"] = DruleInboxHelper.redactForCloudPrompt((m["detail"] as? String).orEmpty())
                m
            } ?: emptyList<Any?>()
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

    private fun isValidStateFile(f: File): Boolean = runCatching {
        f.isFile && JsonCodec.parseOrNull(f.readText(Charsets.UTF_8)) is Map<*, *>
    }.getOrDefault(false)

    private fun save(s: DruleState): Boolean {
        synchronized(lock) {
            file.parentFile?.mkdirs()
            val payload = JsonCodec.write(serialize(s)).toByteArray(Charsets.UTF_8)
            val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
            val bak = File(file.parentFile, "${file.name}.bak")
            return try {
                java.io.FileOutputStream(tmp).use { fos ->
                    fos.write(payload)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                enforceOwnerOnly(tmp)
                // Only rotate current main file into .bak when the current main file is valid JSON.
                if (isValidStateFile(file)) {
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
                    if (!tmp.exists()) throw java.io.IOException("Temp file vanished before rename")
                    runCatching {
                        java.nio.file.Files.move(
                            tmp.toPath(),
                            file.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE
                        )
                    }.onFailure {
                        java.nio.file.Files.move(
                            tmp.toPath(),
                            file.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING
                        )
                    }
                }
                enforceOwnerOnly(file)
                // Also seed .bak on very first valid write so a single-save device still has backup protection.
                if (!bak.isFile) {
                    runCatching {
                        file.copyTo(bak, overwrite = true)
                        enforceOwnerOnly(bak)
                    }
                }
                true
            } catch (t: Throwable) {
                lastSaveError = t.message ?: t.javaClass.simpleName
                DraLog.w("DruleStore", "save failed: $lastSaveError")
                false
            } finally {
                if (tmp.exists()) runCatching { tmp.delete() }
            }
        }
    }

    private fun load() = synchronized(lock) {
        val bak = File(file.parentFile, "${file.name}.bak")
        var recoveredFromBak = false
        val target = when {
            file.isFile -> file
            bak.isFile -> {
                recoveredFromBak = true
                bak
            }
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
                    recoveredFromBak = true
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
                sourceShareEnabled = HarnessCore.mapBool(cm, "sourceShareEnabled", false),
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
                introShown = HarnessCore.mapBool(cm, "introShown", false),
                privacyNoticeSeenV130 = HarnessCore.mapBool(cm, "privacyNoticeSeenV130", false),
                live3dEnabled = true,
                activeSpaceId = HarnessCore.mapStr(cm, "activeSpaceId").take(64),
                memoryDraftReviewEnabled = HarnessCore.mapBool(cm, "memoryDraftReviewEnabled", false),
                watcherLlmSummaryEnabled = HarnessCore.mapBool(cm, "watcherLlmSummaryEnabled", false),
                localOnlyNoCloudNotif = HarnessCore.mapBool(cm, "localOnlyNoCloudNotif", false),
                quietHoursEnabled = HarnessCore.mapBool(cm, "quietHoursEnabled", false),
                quietStartHour = HarnessCore.mapInt(cm, "quietStartHour", 23).coerceIn(0, 23),
                quietEndHour = HarnessCore.mapInt(cm, "quietEndHour", 7).coerceIn(0, 23),
                maxProactiveNotifsPerDay = HarnessCore.mapInt(cm, "maxProactiveNotifsPerDay", 0).coerceIn(0, 200),
                proactiveNotifsSentToday = HarnessCore.mapInt(cm, "proactiveNotifsSentToday", 0).coerceAtLeast(0),
                proactiveNotifDayKey = HarnessCore.mapStr(cm, "proactiveNotifDayKey").take(16),
                heartbeatEnabled = HarnessCore.mapBool(cm, "heartbeatEnabled", true),
                heartbeatIntervalMinutes = HarnessCore.mapInt(cm, "heartbeatIntervalMinutes", 0).coerceIn(0, 360),
                lastHeartbeatAt = (cm["lastHeartbeatAt"] as? Number)?.toLong() ?: 0L,
                autoMemoryEnabled = HarnessCore.mapBool(cm, "autoMemoryEnabled", true),
                eventProactiveEnabled = HarnessCore.mapBool(cm, "eventProactiveEnabled", true),
                fastBackendId = HarnessCore.mapStr(cm, "fastBackendId").take(32),
                fastProviderId = HarnessCore.mapStr(cm, "fastProviderId").take(64),
                fastModelId = HarnessCore.mapStr(cm, "fastModelId").take(128)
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
                receipts = (fm["receipts"] as? List<*>)?.take(24)?.mapNotNull { rawRc ->
                    val rm = rawRc as? Map<*, *> ?: return@mapNotNull null
                    val tool = HarnessCore.mapStr(rm, "tool")
                    if (tool.isBlank()) return@mapNotNull null
                    DruleActionReceipt(
                        id = HarnessCore.mapStr(rm, "id").ifBlank { "rc_${System.nanoTime()}" },
                        tool = tool.take(64),
                        target = HarnessCore.mapStr(rm, "target").take(160),
                        before = HarnessCore.mapStr(rm, "before").take(160),
                        after = HarnessCore.mapStr(rm, "after").take(160),
                        ok = HarnessCore.mapBool(rm, "ok", true),
                        error = HarnessCore.mapStr(rm, "error").take(200),
                        ts = (rm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        undoKind = HarnessCore.mapStr(rm, "undoKind").take(40),
                        undoPayloadJson = HarnessCore.mapStr(rm, "undoPayloadJson").take(16_384),
                        undone = HarnessCore.mapBool(rm, "undone", false)
                    )
                }.orEmpty(),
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
                lastSummary = HarnessCore.mapStr(wm, "lastSummary"),
                retryAfterAtMs = (wm["retryAfterAtMs"] as? Number)?.toLong() ?: 0L
            )
        }.orEmpty()

        val memories = (m["memories"] as? List<*>)?.mapNotNull { raw ->
            val mm = raw as? Map<*, *> ?: return@mapNotNull null
            DruleMemoryItem(
                id = HarnessCore.mapStr(mm, "id"),
                kind = DruleMemoryV2.normalizeKind(HarnessCore.mapStr(mm, "kind", "goal")),
                title = HarnessCore.mapStr(mm, "title"),
                detail = HarnessCore.mapStr(mm, "detail"),
                updatedAt = (mm["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                source = HarnessCore.mapStr(mm, "source", "manual").ifBlank { "manual" }.take(24),
                confidence = ((mm["confidence"] as? Number)?.toFloat() ?: 1.0f).coerceIn(0.1f, 1.0f),
                lastUsedAt = (mm["lastUsedAt"] as? Number)?.toLong() ?: 0L,
                expiresAt = (mm["expiresAt"] as? Number)?.toLong() ?: 0L,
                pinned = HarnessCore.mapBool(mm, "pinned", false),
                workspaceId = HarnessCore.mapStr(mm, "workspaceId").take(64),
                tags = (mm["tags"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank)?.take(24) }?.distinct()?.take(8).orEmpty()
            )
        }.orEmpty()

        // Retired pending draft queue: conflicting/extracted memories now use inline ChoiceCards under chat messages.
        val memoryDrafts = emptyList<DruleMemoryDraft>()

        val sideChats = (m["sideChats"] as? List<*>)?.take(40)?.mapNotNull { raw ->
            val sm = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(sm, "id")
            val tid = HarnessCore.mapStr(sm, "targetId")
            if (id.isBlank() || tid.isBlank()) return@mapNotNull null
            val msgs = (sm["messages"] as? List<*>)?.takeLast(60)?.mapNotNull { mr ->
                val mm = mr as? Map<*, *> ?: return@mapNotNull null
                val text = HarnessCore.mapStr(mm, "text")
                if (text.isBlank()) return@mapNotNull null
                val mCards = (mm["cards"] as? List<*>)?.mapNotNull { cr ->
                    (cr as? Map<*, *>)?.let { DruleCardCodec.fromMap(it, allowSentinelAction = false) }
                }.orEmpty()
                val mReceipts = (mm["receipts"] as? List<*>)?.mapNotNull { rr ->
                    val rm = rr as? Map<*, *> ?: return@mapNotNull null
                    DruleActionReceipt(
                        id = HarnessCore.mapStr(rm, "id").ifBlank { "rc_${System.nanoTime()}" },
                        tool = HarnessCore.mapStr(rm, "tool").take(64),
                        target = HarnessCore.mapStr(rm, "target").take(160),
                        before = HarnessCore.mapStr(rm, "before").take(160),
                        after = HarnessCore.mapStr(rm, "after").take(160),
                        ok = HarnessCore.mapBool(rm, "ok", true),
                        error = HarnessCore.mapStr(rm, "error").take(200),
                        ts = (rm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        undoKind = HarnessCore.mapStr(rm, "undoKind").take(40),
                        undoPayloadJson = HarnessCore.mapStr(rm, "undoPayloadJson").take(16_384),
                        undone = HarnessCore.mapBool(rm, "undone", false)
                    )
                }.orEmpty()
                DruleSideChatMessage(
                    id = HarnessCore.mapStr(mm, "id", "scm_${System.nanoTime()}"),
                    role = HarnessCore.mapStr(mm, "role", "user"),
                    text = text.take(16_000),
                    ts = (mm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    tokensUsed = HarnessCore.mapInt(mm, "tokensUsed", 0),
                    attachments = (mm["attachments"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }?.take(12).orEmpty(),
                    cards = mCards,
                    receipts = mReceipts
                )
            }.orEmpty()
            DruleSideChat(
                id = id,
                targetKind = HarnessCore.mapStr(sm, "targetKind", "card"),
                targetId = tid,
                title = HarnessCore.mapStr(sm, "title").take(80),
                messages = msgs,
                updatedAt = (sm["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                pinned = HarnessCore.mapBool(sm, "pinned", false)
            )
        }.orEmpty()

        val savedBoards = (m["savedBoards"] as? List<*>)?.take(60)?.mapNotNull { raw ->
            val bm = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(bm, "id")
            val code = HarnessCore.mapStr(bm, "code")
            if (id.isBlank() || code.isBlank()) return@mapNotNull null
            DruleSavedBoard(
                id = id,
                title = HarnessCore.mapStr(bm, "title", "Board").take(80),
                kind = HarnessCore.mapStr(bm, "kind", "html"),
                code = code.take(64_000),
                spaceId = HarnessCore.mapStr(bm, "spaceId").take(64),
                sourceUrl = HarnessCore.mapStr(bm, "sourceUrl").take(240),
                updatedAt = (bm["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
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

        val nowLoadMs = System.currentTimeMillis()
        val staleRunningMsg = "上次执行被中断或超时"
        val activities = (m["activities"] as? List<*>)?.mapNotNull { raw ->
            val am = raw as? Map<*, *> ?: return@mapNotNull null
            val rawTs = (am["ts"] as? Number)?.toLong() ?: nowLoadMs
            val rawStatus = HarnessCore.mapStr(am, "status", "done")
            val isOrphaned = rawStatus == "running" && (nowLoadMs - rawTs) > 5 * 60_000L
            val steps = (am["steps"] as? List<*>)?.take(16)?.mapNotNull { rawStep ->
                val sm = rawStep as? Map<*, *> ?: return@mapNotNull null
                val lbl = HarnessCore.mapStr(sm, "label")
                if (lbl.isBlank()) return@mapNotNull null
                val stStatus = HarnessCore.mapStr(sm, "status", "done")
                DruleActivityStep(
                    id = HarnessCore.mapStr(sm, "id", "st_${System.nanoTime()}").take(64),
                    label = lbl.take(80),
                    detail = HarnessCore.mapStr(sm, "detail").take(180).let { d -> if (isOrphaned && stStatus == "running" && d.isBlank()) staleRunningMsg else d },
                    status = if (isOrphaned && stStatus == "running") "error" else stStatus,
                    ts = (sm["ts"] as? Number)?.toLong() ?: nowLoadMs
                )
            }.orEmpty()
            DruleActivityEntry(
                id = HarnessCore.mapStr(am, "id", "act_${System.nanoTime()}"),
                ts = rawTs,
                title = HarnessCore.mapStr(am, "title"),
                summary = if (isOrphaned) staleRunningMsg else HarnessCore.mapStr(am, "summary"),
                status = if (isOrphaned) "error" else rawStatus,
                iconKind = HarnessCore.mapStr(am, "iconKind", "task"),
                steps = steps
            )
        }.orEmpty()

        val routines = (m["routines"] as? List<*>)?.mapNotNull { raw ->
            val rm = raw as? Map<*, *> ?: return@mapNotNull null
            val runHistory = (rm["runHistory"] as? List<*>)?.takeLast(20)?.mapNotNull { rr ->
                val rrm = rr as? Map<*, *> ?: return@mapNotNull null
                val rId = HarnessCore.mapStr(rrm, "id").ifBlank { "rr_${System.nanoTime()}" }
                DruleRoutineRun(
                    id = rId.take(64),
                    ts = (rrm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    ok = HarnessCore.mapBool(rrm, "ok", true),
                    durationMs = ((rrm["durationMs"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                    note = HarnessCore.mapStr(rrm, "note").take(240)
                )
            }.orEmpty()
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
                lastSummary = HarnessCore.mapStr(rm, "lastSummary"),
                runHistory = runHistory
            )
        }.orEmpty()

        val approvals = (m["approvals"] as? List<*>)?.take(120)?.mapNotNull { raw ->
            val am = raw as? Map<*, *> ?: return@mapNotNull null
            val title = HarnessCore.mapStr(am, "title")
            val id = HarnessCore.mapStr(am, "id")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            DruleApprovalRecord(
                id = id.take(64),
                ts = (am["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                title = title.take(120),
                detail = HarnessCore.mapStr(am, "detail").take(360),
                scope = HarnessCore.mapStr(am, "scope", "once").take(24),
                decision = HarnessCore.mapStr(am, "decision", "allowed").take(24),
                toolName = HarnessCore.mapStr(am, "toolName").take(64),
                targetKey = HarnessCore.mapStr(am, "targetKey").take(160)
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

        val mindLoaded = DruleMindEngine.applyDecay(DruleMindEngine.fromMap(m["mind"] as? Map<*, *>), System.currentTimeMillis())

        synchronized(lock) {
            state = DruleState(
                config = DruleProactivePolicy.normalizeDailyNotifs(DruleBudgetGuard.normalized(cfg)),
                feed = feed,
                watchers = watchers,
                memories = memories,
                audit = audit,
                inboxNotifications = inbox,
                activities = activities,
                routines = routines,
                doodles = doodles,
                memoryDrafts = memoryDrafts,
                sideChats = sideChats,
                savedBoards = savedBoards,
                approvals = approvals,
                mind = mindLoaded
            )
            // Restore main file immediately when recovering from .bak so future saves never overwrite a good backup with corruption.
            if (recoveredFromBak) {
                runCatching { save(state) }
            }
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
            "introShown" to s.config.introShown,
            "privacyNoticeSeenV130" to s.config.privacyNoticeSeenV130,
            "live3dEnabled" to s.config.live3dEnabled,
            "activeSpaceId" to s.config.activeSpaceId,
            "memoryDraftReviewEnabled" to s.config.memoryDraftReviewEnabled,
            "watcherLlmSummaryEnabled" to s.config.watcherLlmSummaryEnabled,
            "localOnlyNoCloudNotif" to s.config.localOnlyNoCloudNotif,
            "quietHoursEnabled" to s.config.quietHoursEnabled,
            "quietStartHour" to s.config.quietStartHour,
            "quietEndHour" to s.config.quietEndHour,
            "maxProactiveNotifsPerDay" to s.config.maxProactiveNotifsPerDay,
            "proactiveNotifsSentToday" to s.config.proactiveNotifsSentToday,
            "proactiveNotifDayKey" to s.config.proactiveNotifDayKey,
            "heartbeatEnabled" to s.config.heartbeatEnabled,
            "heartbeatIntervalMinutes" to s.config.heartbeatIntervalMinutes,
            "lastHeartbeatAt" to s.config.lastHeartbeatAt,
            "autoMemoryEnabled" to s.config.autoMemoryEnabled,
            "eventProactiveEnabled" to s.config.eventProactiveEnabled,
            "fastBackendId" to s.config.fastBackendId,
            "fastProviderId" to s.config.fastProviderId,
            "fastModelId" to s.config.fastModelId
        ),
        "feed" to s.feed.takeLast(120).map { f ->
            linkedMapOf(
                "id" to f.id, "ts" to f.ts, "role" to f.role, "source" to f.source.wireId,
                "leadText" to f.leadText.take(200_000), "tokensUsed" to f.tokensUsed,
                "read" to f.read, "cards" to f.cards.map { DruleCardCodec.toMap(it) },
                "attachments" to f.attachments.take(12),
                "fileChanges" to f.fileChanges.take(20).map { fc ->
                    linkedMapOf("path" to fc.path, "op" to fc.op, "adds" to fc.adds, "dels" to fc.dels, "diffText" to fc.diffText.take(2400))
                },
                "receipts" to f.receipts.take(24).map { rc ->
                    linkedMapOf(
                        "id" to rc.id, "tool" to rc.tool, "target" to rc.target,
                        "before" to rc.before, "after" to rc.after, "ok" to rc.ok,
                        "error" to rc.error, "ts" to rc.ts, "undoKind" to rc.undoKind,
                        "undoPayloadJson" to rc.undoPayloadJson.take(16_384), "undone" to rc.undone
                    )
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
                "summary" to a.summary.take(360), "status" to a.status, "iconKind" to a.iconKind,
                "steps" to a.steps.take(16).map { st ->
                    linkedMapOf(
                        "id" to st.id,
                        "label" to st.label.take(80),
                        "detail" to st.detail.take(180),
                        "status" to st.status,
                        "ts" to st.ts
                    )
                }
            )
        },
        "routines" to s.routines.map { r ->
            linkedMapOf(
                "id" to r.id, "title" to r.title.take(120), "prompt" to r.prompt.take(1600),
                "hour" to r.hour, "minute" to r.minute, "intervalMinutes" to r.intervalMinutes,
                "oneShot" to r.oneShot, "triggerAtMs" to r.triggerAtMs, "enabled" to r.enabled, "lastRunAt" to r.lastRunAt,
                "lastRunDayKey" to r.lastRunDayKey, "lastSummary" to r.lastSummary.take(360),
                "runHistory" to r.runHistory.takeLast(20).map { rr ->
                    linkedMapOf(
                        "id" to rr.id.take(64), "ts" to rr.ts, "ok" to rr.ok,
                        "durationMs" to rr.durationMs.coerceAtLeast(0L), "note" to rr.note.take(240)
                    )
                }
            )
        },
        "watchers" to s.watchers.map { w ->
            linkedMapOf(
                "id" to w.id, "title" to w.title, "kind" to w.kind, "url" to w.url,
                "keyword" to w.keyword, "thresholdValue" to w.thresholdValue,
                "intervalMinutes" to w.intervalMinutes, "enabled" to w.enabled,
                "lastCheckAt" to w.lastCheckAt, "lastHash" to w.lastHash,
                "lastNumericValue" to w.lastNumericValue, "lastSummary" to w.lastSummary.take(400),
                "retryAfterAtMs" to w.retryAfterAtMs
            )
        },
        "memories" to s.memories.map { m ->
            linkedMapOf(
                "id" to m.id, "kind" to m.kind, "title" to m.title, "detail" to m.detail.take(1200),
                "updatedAt" to m.updatedAt, "source" to m.source, "confidence" to m.confidence,
                "lastUsedAt" to m.lastUsedAt, "expiresAt" to m.expiresAt, "pinned" to m.pinned,
                "workspaceId" to m.workspaceId, "tags" to m.tags.take(8)
            )
        },
        "memoryDrafts" to s.memoryDrafts.take(40).map { d ->
            linkedMapOf(
                "id" to d.id, "kind" to d.kind, "title" to d.title.take(120), "detail" to d.detail.take(1200),
                "source" to d.source, "confidence" to d.confidence, "conflictId" to d.conflictId,
                "conflictTitle" to d.conflictTitle, "tags" to d.tags.take(8), "createdAt" to d.createdAt
            )
        },
        "sideChats" to s.sideChats.take(40).map { sc ->
            linkedMapOf(
                "id" to sc.id, "targetKind" to sc.targetKind, "targetId" to sc.targetId,
                "title" to sc.title.take(80), "updatedAt" to sc.updatedAt, "pinned" to sc.pinned,
                "messages" to sc.messages.takeLast(60).map { msg ->
                    linkedMapOf(
                        "id" to msg.id,
                        "role" to msg.role,
                        "text" to msg.text.take(16_000),
                        "ts" to msg.ts,
                        "tokensUsed" to msg.tokensUsed,
                        "attachments" to msg.attachments.take(12),
                        "cards" to msg.cards.map { DruleCardCodec.toMap(it) },
                        "receipts" to msg.receipts.map { r ->
                            linkedMapOf(
                                "id" to r.id, "tool" to r.tool.take(64), "target" to r.target.take(160),
                                "before" to r.before.take(160), "after" to r.after.take(160),
                                "ok" to r.ok, "error" to r.error.take(200), "ts" to r.ts,
                                "undoKind" to r.undoKind.take(40), "undoPayloadJson" to r.undoPayloadJson.take(16_384),
                                "undone" to r.undone
                            )
                        }
                    )
                }
            )
        },
        "approvals" to s.approvals.take(120).map { ap ->
            linkedMapOf(
                "id" to ap.id.take(64), "ts" to ap.ts, "title" to ap.title.take(120),
                "detail" to ap.detail.take(360), "scope" to ap.scope.take(24),
                "decision" to ap.decision.take(24), "toolName" to ap.toolName.take(64),
                "targetKey" to ap.targetKey.take(160)
            )
        },
        "savedBoards" to s.savedBoards.take(60).map { b ->
            linkedMapOf(
                "id" to b.id, "title" to b.title.take(80), "kind" to b.kind,
                "code" to b.code.take(64_000), "spaceId" to b.spaceId,
                "sourceUrl" to b.sourceUrl.take(240), "updatedAt" to b.updatedAt
            )
        },
        "mind" to DruleMindEngine.toMap(s.mind),
        "audit" to s.audit.take(120).map { a ->
            linkedMapOf("id" to a.id, "ts" to a.ts, "watcherTitle" to a.watcherTitle, "result" to a.result, "tokensUsed" to a.tokensUsed, "note" to a.note.take(400))
        }
    )
}
