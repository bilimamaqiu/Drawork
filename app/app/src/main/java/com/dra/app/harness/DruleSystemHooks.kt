package com.dra.app.harness

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.dra.app.DraApp
import com.dra.app.vm.executeApprovedDruleSentinel
import com.dra.app.vm.refreshDrule
import com.dra.app.vm.resolveDruleSentinelSync
import com.dra.app.vm.showToast

/**
 * Handles `拒绝` / `允许一次` buttons pressed directly inside Drule's Sentinel
 * Dynamic Island / OS notification — strictly one-shot, never blanket allow.
 */
class DruleSentinelActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SENTINEL_DECISION = "com.dra.app.open.ACTION_DRULE_SENTINEL"
        const val EXTRA_SENTINEL_ID = "sentinel_id"
        const val EXTRA_ALLOW_ONCE = "allow_once"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SENTINEL_DECISION) return
        val sid = intent.getStringExtra(EXTRA_SENTINEL_ID).orEmpty()
        val allowOnce = intent.getBooleanExtra(EXTRA_ALLOW_ONCE, false)
        if (sid.isBlank()) return
        val pending = goAsync()
        val appCtx = context.applicationContext
        SENTINEL_EXEC.execute {
            val zh = com.dra.app.ui.S.isZh(appCtx)
            var toastMsg = if (allowOnce) (if (zh) "无法执行单次审批动作" else "Action could not be executed")
            else (if (zh) "已拒绝该后台操作" else "Denied")
            var toastOk = !allowOnce
            try {
                val app = DraApp.instance
                DynamicIslandBridge.clearDruleSentinelNotification(appCtx, sid)
                val (resolvedCard, _) = app.appState.resolveDruleSentinelSync(sid, allowOnce)
                if (resolvedCard == null) {
                    toastMsg = if (zh) "该审批已处理或已失效" else "Approval already handled or expired"
                } else if (allowOnce) {
                    val tool = resolvedCard.actionTool.ifBlank { resolvedCard.toolName }.trim().lowercase().removePrefix("drule_")
                    if (!DruleSentinelGate.isKnownExecutableAction(tool)) {
                        toastMsg = if (zh) "拒绝执行：未知或空的审批动作 ($tool)" else "Refused unknown Sentinel action ($tool)"
                        app.drule.updateSentinelResult(sid, toastMsg)
                    } else {
                        val result = app.appState.executeApprovedDruleSentinel(resolvedCard)
                        app.drule.updateSentinelResult(sid, result)
                        toastOk = !result.startsWith("ERROR:") && !result.contains("失败") && !result.contains("越界") && !result.contains("不存在")
                        toastMsg = result.take(120)
                    }
                }
            } catch (t: Throwable) {
                DraLog.w("DruleSentinel", "action failed: ${t.message}")
                toastOk = false
                toastMsg = if (zh) "审批执行异常：${t.message.orEmpty().take(80)}" else "Sentinel error: ${t.message.orEmpty().take(80)}"
            } finally {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    runCatching {
                        DraApp.instance.appState.refreshDrule()
                        DraApp.instance.appState.showToast(if (toastOk || !allowOnce) toastMsg else "⚠ $toastMsg")
                    }
                }
                runCatching { pending.finish() }
            }
        }
    }
}

private val SENTINEL_EXEC = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
    Thread(r, "dra-sentinel-action").apply { isDaemon = true }
}

private val NOTIF_INGEST_EXEC = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
    Thread(r, "dra-notif-ingest").apply { isDaemon = true }
}

/**
 * Notification Listener for Drule (opt-in: `sourceNotifEnabled` defaults to `false`).
 * Honors `notifWhitelistPackages` when configured, drops `VISIBILITY_SECRET/PRIVATE`,
 * group summaries, OTPs, and sensitive finance/auth packages.
 */
class DruleNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        liveInstance = java.lang.ref.WeakReference(this)
        NOTIF_INGEST_EXEC.execute { runCatching { pullFromService(this) } }
    }

    override fun onListenerDisconnected() {
        if (liveInstance?.get() === this) liveInstance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        NOTIF_INGEST_EXEC.execute {
            runCatching { ingestSbn(this, item, triggerUrgent = true) }
        }
    }

    companion object {
        @Volatile
        private var liveInstance: java.lang.ref.WeakReference<DruleNotificationListenerService>? = null

        private fun ingestSbn(ctx: Context, item: StatusBarNotification, triggerUrgent: Boolean): Boolean {
            val pkg = item.packageName.orEmpty()
            val app = DraApp.instance
            val cfg = app.drule.snapshot().config
            if (!cfg.sourceNotifEnabled) return false
            val notif = item.notification ?: return false
            val extras = notif.extras ?: return false
            val title = extras.getCharSequence("android.title")?.toString().orEmpty().trim()
            val bigText = extras.getCharSequence("android.bigText")?.toString().orEmpty().trim()
            val lineText = extras.getCharSequenceArray("android.textLines")
                ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                ?.takeLast(5)?.joinToString(" / ").orEmpty()
            val msgText = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                runCatching {
                    extras.getParcelableArray("android.messages")
                        ?.mapNotNull { it as? android.os.Bundle }
                        ?.takeLast(3)
                        ?.mapNotNull { b -> b.getCharSequence("text")?.toString()?.trim()?.takeIf(String::isNotBlank) }
                        ?.joinToString(" / ").orEmpty()
                }.getOrDefault("")
            } else ""
            val text = when {
                bigText.isNotBlank() -> bigText
                msgText.isNotBlank() -> msgText
                lineText.isNotBlank() -> lineText
                else -> extras.getCharSequence("android.text")?.toString().orEmpty().trim()
            }
            val isOngoing = (notif.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0
            val isGroupSummary = (notif.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0
            val category = notif.category.orEmpty()
            if (DruleInboxHelper.shouldIgnoreNotification(
                    pkg = pkg,
                    selfPkg = ctx.packageName,
                    title = title,
                    text = text,
                    isOngoing = isOngoing,
                    whitelist = cfg.notifWhitelistPackages,
                    visibility = notif.visibility,
                    isGroupSummary = isGroupSummary,
                    category = category
                )
            ) return false

            val appLabel = runCatching {
                val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
                ctx.packageManager.getApplicationLabel(ai).toString()
            }.getOrDefault(pkg.substringAfterLast('.'))
            val safeTitle = DruleInboxHelper.redactSensitiveText(title.ifBlank { appLabel })
            val safeText = DruleInboxHelper.redactSensitiveText(text.take(500))
            val zh = com.dra.app.ui.S.isZh(ctx)
            val cat = DruleInboxHelper.classifyFallback(appLabel, safeTitle, safeText, zh)
            val urgent = DruleInboxHelper.isLikelyUrgent(safeTitle, safeText)
            val record = DruleNotificationItem(
                id = "ni_${item.postTime.toString(36)}_${(pkg + safeTitle + safeText).hashCode().toUInt()}",
                ts = if (item.postTime > 0L) item.postTime else System.currentTimeMillis(),
                packageName = pkg,
                appLabel = appLabel,
                title = safeTitle,
                text = safeText,
                category = cat,
                urgent = urgent,
                summarized = false
            )
            var added = false
            app.drule.update { cur ->
                val dup = cur.inboxNotifications.any {
                    it.id == record.id || (it.packageName == record.packageName && it.title == record.title && it.text == record.text && kotlin.math.abs(record.ts - it.ts) < 60_000L)
                }
                if (dup) cur
                else {
                    added = true
                    cur.copy(inboxNotifications = (cur.inboxNotifications + record).takeLast(200))
                }
            }
            if (added) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    runCatching { app.appState.refreshDrule() }
                }
                if (triggerUrgent && urgent && cfg.notifUrgentPushEnabled && cfg.eventProactiveEnabled) {
                    runCatching {
                        DruleBrainDocs.appendJournal(DruleBrainDocs.brainDir(ctx.filesDir), "urgent_notif", "[${record.appLabel}] ${record.title}: ${record.text.take(80)}")
                    }
                    DruleProactiveScheduler.onUrgentNotification(ctx, record)
                }
            }
            return added
        }

        private fun pullFromService(svc: DruleNotificationListenerService): Int {
            val active = runCatching { svc.activeNotifications }.getOrNull() ?: return 0
            var newlyAdded = 0
            active.forEach { sbn ->
                if (runCatching { ingestSbn(svc, sbn, triggerUrgent = false) }.getOrDefault(false)) {
                    newlyAdded++
                }
            }
            return newlyAdded
        }

        /**
         * Pulls live notifications currently sitting in the Android shade.
         * Never blocks the main thread when waiting for OS binder rebind.
         */
        fun pullActiveNotificationsNow(ctx: Context): Pair<Int, Int> {
            val svc = liveInstance?.get()
            val onMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
            if (svc == null && isAccessGranted(ctx) && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                runCatching {
                    requestRebind(android.content.ComponentName(ctx, DruleNotificationListenerService::class.java))
                }
                if (!onMain) {
                    val deadline = System.currentTimeMillis() + 1800L
                    while (liveInstance?.get() == null && System.currentTimeMillis() < deadline) {
                        runCatching { Thread.sleep(100L) }
                    }
                }
            }
            val live = liveInstance?.get()
            val added = if (live != null && !onMain) pullFromService(live) else 0
            val total = runCatching { DraApp.instance.drule.snapshot().inboxNotifications.size }.getOrDefault(0)
            return added to total
        }

        fun isAccessGranted(ctx: Context): Boolean {
            val byCompat = runCatching {
                androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
            }.getOrDefault(false)
            if (byCompat) return true
            val flat = runCatching {
                Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
            }.getOrDefault("")
            if (flat.isBlank()) return false
            val targetCn = android.content.ComponentName(ctx, DruleNotificationListenerService::class.java)
            return flat.split(':').any { entry ->
                val cn = android.content.ComponentName.unflattenFromString(entry.trim())
                cn != null && (cn == targetCn || cn.packageName == ctx.packageName)
            }
        }
    }
}

/** Local read-only Calendar conflict checker (strictly requires opt-in READ_CALENDAR). */
object DruleCalendarReader {
    data class CalEvent(val title: String, val startMs: Long, val endMs: Long)

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun upcomingEvents(ctx: Context, hoursAhead: Int = 24): List<CalEvent> {
        if (!hasPermission(ctx)) return emptyList()
        val now = System.currentTimeMillis()
        val end = now + hoursAhead * 3600_000L
        val out = ArrayList<CalEvent>()
        runCatching {
            // Query CalendarContract.Instances so recurring RRULE events expand and in-progress events are included.
            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            android.content.ContentUris.appendId(builder, now)
            android.content.ContentUris.appendId(builder, end)
            val proj = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY
            )
            ctx.contentResolver.query(
                builder.build(),
                proj,
                "${CalendarContract.Events.DELETED} = 0",
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { c ->
                while (c.moveToNext() && out.size < 40) {
                    val allDay = c.getInt(3) == 1
                    if (allDay) continue
                    val t = c.getString(0).orEmpty().ifBlank { "Untitled" }
                    val s = c.getLong(1)
                    val e = c.getLong(2).let { if (it <= s) s + 3600_000L else it }
                    out.add(CalEvent(t, s, e))
                }
            }
        }
        return out
    }

    fun detectFirstOverlap(events: List<CalEvent>): Pair<CalEvent, CalEvent>? {
        val sorted = events.sortedBy { it.startMs }
        for (i in 0 until sorted.size - 1) {
            if (sorted[i].endMs > sorted[i + 1].startMs) {
                return sorted[i] to sorted[i + 1]
            }
        }
        return null
    }
}

/** Opt-in system Calendar writer (requires WRITE_CALENDAR + single-shot Sentinel confirmation). */
object DruleCalendarWriter {
    fun hasWritePermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun findWritableCalendarId(ctx: Context): Long? = runCatching {
        val proj = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY)
        ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            proj,
            "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${CalendarContract.Calendars.IS_PRIMARY} DESC"
        )?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }
    }.getOrNull()

    fun insertEvent(ctx: Context, title: String, description: String, startMs: Long, endMs: Long): Result<Long> {
        if (!hasWritePermission(ctx)) {
            return Result.failure(SecurityException("WRITE_CALENDAR permission not granted"))
        }
        val calId = findWritableCalendarId(ctx)
            ?: return Result.failure(IllegalStateException("No writable calendar account found"))
        val safeStart = startMs.coerceAtLeast(System.currentTimeMillis() - 60_000L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 15 * 60_000L)
        return runCatching {
            val values = android.content.ContentValues().apply {
                put(CalendarContract.Events.DTSTART, safeStart)
                put(CalendarContract.Events.DTEND, safeEnd)
                put(CalendarContract.Events.TITLE, title.trim().take(120).ifBlank { "Drule Reminder" })
                put(CalendarContract.Events.DESCRIPTION, description.trim().take(600))
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
            }
            val uri = ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: throw IllegalStateException("Calendar provider returned null URI")
            uri.lastPathSegment?.toLongOrNull() ?: 1L
        }
    }
}
