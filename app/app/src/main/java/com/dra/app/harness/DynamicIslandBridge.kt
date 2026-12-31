package com.dra.app.harness

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.dra.app.DraApp
import com.dra.app.MainActivity
import com.dra.app.R
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class IslandStepSummary(
    val title: String,
    val done: Boolean = false,
    val ok: Boolean = true
)

/**
 * OS Live Updates / Dynamic Island Bridge.
 *
 * Honest platform coverage (zero fabricated vendor Bundle keys):
 * - Android 16+ (API 36+, full status-bar chip on 16 QPR1+): Native Promoted Ongoing +
 *   `Notification.ProgressStyle` segmented by real steps, checked via
 *   `NotificationManager.canPostPromotedNotifications()` & `Notification.hasPromotableCharacteristics()`.
 * - Android 8–15: `DecoratedCustomViewStyle` step timeline (`✓` / `●` / `○`) with Stop action.
 * - Xiaomi HyperOS: Optional Focus Notification (`miui.focus.param`) attached ONLY when `ongoing == true`
 *   (requires vendor app whitelist approval on retail HyperOS builds; never suppresses alert sounds).
 */
object DynamicIslandBridge {
    private const val LEGACY_CH_LIVE = "dra_local_run"
    const val CH_LIVE = "dra_local_run_v2"
    const val CH_ALERT = MessageSoundEngine.CH_ALERT_CHIME
    const val CH_ALERT_SILENT = "dra_events_alert_silent"
    const val NOTIF_LIVE_ID = 1001
    const val NOTIF_EVENT_ID = 1002
    const val NOTIF_AUTO_WORK_ID = 1003
    const val NOTIF_TEST_LIVE_ID = 1093
    const val NOTIF_GROUP_LIVE_ID = 1091
    const val NOTIF_DRULE_LIVE_ID = 1092
    const val NOTIF_DRULE_SENTINEL_ID = 1088 // legacy single ID, still cancelled on cleanup
    const val ACTION_STOP_FROM_ISLAND = "com.dra.app.open.ACTION_STOP_FROM_ISLAND"
    const val ACTION_DISMISS_LIVE = "com.dra.app.open.ACTION_DISMISS_LIVE"
    const val EXTRA_TARGET_SESSION = "target_session_id"
    const val EXTRA_TARGET_TAB = "target_tab"
    const val EXTRA_EXPAND_PANEL = "expand_panel_steps"
    const val EXTRA_OPEN_DRULE = "open_drule_screen"

    private val postedEventNotifIds = ConcurrentHashMap.newKeySet<Int>()
    private val sentinelNotifIds = ConcurrentHashMap<String, Int>()
    private val turnStartMsByKey = ConcurrentHashMap<String, Long>()
    private val notifiedLowQuotaKeys = ConcurrentHashMap.newKeySet<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastTestPromotable: Boolean? = null

    fun resolveEventNotificationId(notificationKey: String = "", sessionId: String? = null): Int {
        val k = notificationKey.trim().ifBlank { sessionId?.trim().orEmpty() }
        if (k.isBlank()) return NOTIF_EVENT_ID
        // Disjoint ranges: events 2000..18383, Drule proactive 19000..27191, Sentinel 30000..46383
        if (k.startsWith("drule_proactive_")) return 19000 + (k.hashCode() and 0x1FFF)
        return 2000 + (k.hashCode() and 0x3FFF)
    }

    fun resolveSentinelNotificationId(sentinelId: String): Int {
        if (sentinelId.isBlank()) return NOTIF_DRULE_SENTINEL_ID
        return sentinelNotifIds.getOrPut(sentinelId) {
            30000 + (sentinelId.hashCode() and 0x3FFF)
        }
    }

    @Volatile
    var onStopCallback: (() -> Unit)? = null

    private fun isLiveIslandEnabled(ctx: Context): Boolean =
        runCatching { DraApp.instance.avatarStore.floatingIslandEnabled() }.getOrDefault(true)

    fun cancelAllLiveNotifications(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_LIVE_ID)
            nm.cancel(NOTIF_GROUP_LIVE_ID)
            nm.cancel(NOTIF_DRULE_LIVE_ID)
            nm.cancel(NOTIF_TEST_LIVE_ID)
        }
        turnStartMsByKey.clear()
    }

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val zh = com.dra.app.ui.S.isZh(ctx)

        // Remove legacy IMPORTANCE_LOW channel so upgraded installs move to IMPORTANCE_DEFAULT (muted, promotable).
        runCatching {
            if (nm.getNotificationChannel(LEGACY_CH_LIVE) != null) {
                nm.deleteNotificationChannel(LEGACY_CH_LIVE)
            }
        }
        if (nm.getNotificationChannel(CH_LIVE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CH_LIVE,
                    if (zh) "Drawork 系统实况与灵动岛" else "Drawork Live Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = if (zh) "在系统实况通知、状态栏胶囊与锁屏展示实时任务步骤（静音）"
                    else "Shows live task progress on lock screen, status bar chip, and Live Updates (muted)"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }

        // Clean up legacy alert channel whose OS-cached sound could have been muted.
        runCatching {
            if (nm.getNotificationChannel(MessageSoundEngine.LEGACY_CH_ALERT) != null) {
                nm.deleteNotificationChannel(MessageSoundEngine.LEGACY_CH_ALERT)
            }
        }

        val audioAttr = MessageSoundEngine.buildAudioAttributes(useMediaForPreview = false)
        for (style in MessageSoundEngine.allAlertStyles()) {
            val chId = MessageSoundEngine.channelIdForStyle(style)
            if (nm.getNotificationChannel(chId) == null) {
                val soundUri = MessageSoundEngine.resolveSoundUri(ctx, style)
                nm.createNotificationChannel(
                    NotificationChannel(chId, MessageSoundEngine.channelTitleForStyle(style), NotificationManager.IMPORTANCE_HIGH).apply {
                        description = if (zh) "收到新消息、任务完成、定时提醒或需确认时发出提醒音与桌面角标"
                        else "Alerts with sound and launcher badge on task completion, approvals, or schedules"
                        setShowBadge(true)
                        setSound(soundUri, audioAttr)
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0L, 90L, 60L, 110L)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
                )
            }
        }

        if (nm.getNotificationChannel(CH_ALERT_SILENT) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CH_ALERT_SILENT,
                    if (zh) "Drawork 静音横幅提醒" else "Drawork Silent Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = if (zh) "关闭提示音时仍弹出任务完成与定时任务横幅提醒"
                    else "Shows completion and scheduled banners when notification sound is muted"
                    setShowBadge(true)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }

    @Volatile
    private var cachedBrandMark: Bitmap? = null

    fun canPostNotifications(ctx: Context): Boolean {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
        }
        return true
    }

    /** True if the OS allows promoted Live Updates (Android 16+ API 36+). Always false below API 36. */
    fun canPostPromotedNotifications(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return runCatching { nm.canPostPromotedNotifications() }.getOrDefault(false)
    }

    fun openPromotionSettings(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 36) {
            val ok = runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
            if (ok) return
        }
        DruleProactiveScheduler.openNotificationSettings(ctx)
    }

    fun isLiveChannelEnabled(ctx: Context): Boolean {
        if (!canPostNotifications(ctx)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val ch = nm.getNotificationChannel(CH_LIVE) ?: return true
        return ch.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun lastTestWasPromotable(): Boolean? = lastTestPromotable

    private fun resolveBrandMark(ctx: Context): Bitmap {
        cachedBrandMark?.takeIf { !it.isRecycled }?.let { return it }
        val size = 128
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF141518.toInt() }
        val r = size * 0.24f
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, bgPaint)
        val logo = runCatching { BitmapFactory.decodeResource(ctx.resources, R.drawable.brand) }.getOrNull()
        if (logo != null) {
            val pad = (size * 0.14f).toInt()
            val scaled = Bitmap.createScaledBitmap(logo, size - pad * 2, size - pad * 2, true)
            canvas.drawBitmap(scaled, pad.toFloat(), pad.toFloat(), null)
            if (scaled !== logo) scaled.recycle()
            logo.recycle()
        }
        cachedBrandMark = out
        return out
    }

    private fun mainExpandPendingIntent(
        ctx: Context,
        sessionId: String? = null,
        openTaskPanel: Boolean = false
    ): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_EXPAND_PANEL, openTaskPanel)
            if (openTaskPanel) putExtra(EXTRA_TARGET_TAB, 1)
            if (!sessionId.isNullOrBlank()) putExtra(EXTRA_TARGET_SESSION, sessionId)
        }
        val reqCode = 100 + ((sessionId.orEmpty() + if (openTaskPanel) "_panel" else "_chat").hashCode() and 0xFFFF)
        return PendingIntent.getActivity(
            ctx,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, com.dra.app.data.local.LocalRunStopReceiver::class.java).apply {
            action = ACTION_STOP_FROM_ISLAND
        }
        return PendingIntent.getBroadcast(
            ctx,
            19,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun dismissPendingIntent(ctx: Context, notifKey: String): PendingIntent {
        val intent = Intent(ctx, com.dra.app.data.local.LocalRunStopReceiver::class.java).apply {
            action = ACTION_DISMISS_LIVE
            putExtra("notif_key", notifKey)
        }
        return PendingIntent.getBroadcast(
            ctx,
            200 + (notifKey.hashCode() and 0xFFF),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatStepLines(
        steps: List<IslandStepSummary>,
        fallbackBody: String,
        zh: Boolean
    ): List<String> {
        if (steps.isEmpty()) {
            val defTxt = if (zh) "正在执行本机任务…" else "Running local task…"
            return listOf("● ${fallbackBody.ifBlank { defTxt }}")
        }
        val activeIdx = steps.indexOfLast { !it.done }.let { if (it >= 0) it else steps.lastIndex }
        val start = (activeIdx - 1).coerceAtLeast(0)
        val end = (start + 3).coerceAtMost(steps.size)
        return steps.subList(start, end).mapIndexed { i, st ->
            val mark = when {
                !st.done -> "●"
                st.ok -> "✓"
                else -> "✕"
            }
            val clean = st.title.replace('\n', ' ').trim().take(28)
            "$mark ${start + i + 1}. $clean"
        }
    }

    private fun shortChipText(done: Int, total: Int, ctrlLabel: String?, zh: Boolean): String = when {
        ctrlLabel != null -> ctrlLabel.take(6)
        total > 0 -> "$done/$total"
        else -> if (zh) "执行中" else "Live"
    }

    private fun startTimeFor(key: String): Long =
        turnStartMsByKey.getOrPut(key.ifBlank { "_default" }) { System.currentTimeMillis() }

    fun clearStartTime(key: String) {
        turnStartMsByKey.remove(key.ifBlank { "_default" })
    }

    fun buildLiveIslandNotification(
        ctx: Context,
        title: String,
        body: String,
        done: Int = 0,
        total: Int = 0,
        controllingApp: String? = null,
        badgeCount: Int = 0,
        sessionId: String = "",
        steps: List<IslandStepSummary> = emptyList()
    ): Notification {
        ensureChannels(ctx)
        val zh = com.dra.app.ui.S.isZh(ctx)
        val cleanTitle = title.ifBlank { if (zh) "Drawork · 任务进行中" else "Drawork · Task running" }
        val cleanBody = body.ifBlank { if (zh) "正在执行任务…" else "Running task…" }
        val ctrlLabel = controllingApp?.takeIf { it.isNotBlank() }

        val effectiveDone = if (steps.isNotEmpty()) steps.count { it.done } else done
        val effectiveTotal = if (steps.isNotEmpty()) steps.size else total
        val activeStepTitle = steps.lastOrNull { !it.done }?.title ?: steps.lastOrNull()?.title ?: cleanBody
        val stepLines = formatStepLines(steps, cleanBody, zh)
        val chipText = shortChipText(effectiveDone, effectiveTotal, ctrlLabel, zh)
        val subText = ctrlLabel?.let { if (zh) "小窗 · $it" else "Float · $it" }
            ?: if (effectiveTotal > 0) (if (zh) "$effectiveDone/$effectiveTotal 步" else "Step $effectiveDone/$effectiveTotal")
            else (if (zh) "Drawork · 实时执行" else "Drawork · Live")
        val stepChainSummary = stepLines.joinToString("  ·  ")
        val isIndeterminate = effectiveTotal <= 0 && steps.isEmpty()
        val pct = if (effectiveTotal > 0) {
            ((effectiveDone * 100) / effectiveTotal.coerceAtLeast(1)).coerceIn(0, 100)
        } else 0
        val brandMark = resolveBrandMark(ctx)
        val expandPi = mainExpandPendingIntent(ctx, sessionId = sessionId, openTaskPanel = true)
        val stopPi = stopPendingIntent(ctx)
        val startedAt = startTimeFor(sessionId)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, CH_LIVE)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx)
        }

        builder
            .setContentTitle(cleanTitle)
            .setContentText(activeStepTitle.take(60))
            .setSubText(subText)
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(brandMark)
            .setColor(0xFF12161C.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(startedAt)
            .setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(expandPi)
            .setDeleteIntent(dismissPendingIntent(ctx, sessionId.ifBlank { "live" }))
            .addAction(Notification.Action.Builder(null, if (zh) "打开面板" else "Open", expandPi).build())
            .addAction(Notification.Action.Builder(null, if (zh) "停止" else "Stop", stopPi).build())

        if (badgeCount > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setNumber(badgeCount)
        }

        if (Build.VERSION.SDK_INT >= 36) {
            // Native Android 16+ Live Updates (zero reflection, zero custom RemoteViews)
            applyAndroid16NativeProgress(builder, pct, isIndeterminate, steps, chipText, ctx)
        } else {
            val activeStepLine = stepLines.firstOrNull { it.startsWith("●") } ?: stepLines.lastOrNull() ?: cleanBody
            val collapsedClean = activeStepLine.removePrefix("● ").removePrefix("✓ ").removePrefix("✕ ")
            val collapsedDot = when {
                activeStepLine.startsWith("✓") -> R.drawable.bg_island_dot_done
                activeStepLine.startsWith("✕") -> R.drawable.bg_island_dot_bad
                else -> R.drawable.bg_island_dot_active
            }
            val collapsed = RemoteViews(ctx.packageName, R.layout.notif_live_island).apply {
                setImageViewBitmap(R.id.island_avatar, brandMark)
                setImageViewResource(R.id.island_live_dot, collapsedDot)
                setTextViewText(R.id.island_title, cleanTitle)
                setTextViewText(R.id.island_body, collapsedClean)
                setTextViewText(R.id.island_badge, chipText)
                setOnClickPendingIntent(R.id.island_root, expandPi)
            }
            fun applyStepRow(rv: RemoteViews, rowId: Int, dotId: Int, textId: Int, rawLine: String?) {
                if (rawLine.isNullOrBlank()) {
                    rv.setViewVisibility(rowId, View.GONE)
                    return
                }
                rv.setViewVisibility(rowId, View.VISIBLE)
                val dotRes = when {
                    rawLine.startsWith("✓") -> R.drawable.bg_island_dot_done
                    rawLine.startsWith("✕") -> R.drawable.bg_island_dot_bad
                    rawLine.startsWith("●") -> R.drawable.bg_island_dot_active
                    else -> R.drawable.bg_island_dot_pending
                }
                rv.setImageViewResource(dotId, dotRes)
                rv.setTextViewText(textId, rawLine.removePrefix("✓ ").removePrefix("● ").removePrefix("✕ "))
            }
            val expanded = RemoteViews(ctx.packageName, R.layout.notif_live_island_big).apply {
                setImageViewBitmap(R.id.island_avatar, brandMark)
                setTextViewText(R.id.island_eyebrow, if (ctrlLabel != null) (if (zh) "Drawork · 小窗操控 ($ctrlLabel)" else "Drawork · Control ($ctrlLabel)") else (if (zh) "Drawork · 实时步骤" else "Drawork · Live steps"))
                setTextViewText(R.id.island_title, cleanTitle)
                setTextViewText(R.id.island_badge, subText)
                applyStepRow(this, R.id.island_step_row_1, R.id.island_step_dot_1, R.id.island_step_1, stepLines.getOrNull(0))
                applyStepRow(this, R.id.island_step_row_2, R.id.island_step_dot_2, R.id.island_step_2, stepLines.getOrNull(1))
                applyStepRow(this, R.id.island_step_row_3, R.id.island_step_dot_3, R.id.island_step_3, stepLines.getOrNull(2))
                setTextViewText(R.id.island_body, cleanBody)
                setTextViewText(R.id.island_step_hint, if (zh) "点击打开对应任务面板" else "Tap to open task panel")
                setTextViewText(R.id.island_action_open, if (zh) "打开面板" else "Open")
                setTextViewText(R.id.island_action_stop, if (zh) "停止" else "Stop")
                setViewVisibility(R.id.island_progress, View.VISIBLE)
                setProgressBar(R.id.island_progress, 100, pct, isIndeterminate)
                setOnClickPendingIntent(R.id.island_root_big, expandPi)
                setOnClickPendingIntent(R.id.island_action_open, expandPi)
                setOnClickPendingIntent(R.id.island_action_stop, stopPi)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                builder.setStyle(Notification.DecoratedCustomViewStyle())
                builder.setCustomContentView(collapsed)
                builder.setCustomBigContentView(expanded)
            } else {
                @Suppress("DEPRECATION")
                builder.setContent(collapsed)
            }
            builder.setProgress(100, pct, isIndeterminate)
        }

        val extras = buildHonestIslandExtras(
            title = cleanTitle,
            body = stepChainSummary.ifBlank { cleanBody },
            capsuleText = chipText,
            pct = pct,
            ongoing = true,
            enableFloatPopup = true
        )
        builder.addExtras(extras)
        return builder.build()
    }

    /**
     * Sends a REAL `ongoing = true` + `ProgressStyle` + `setRequestPromotedOngoing(true)` Live Update
     * test notification (steps forward automatically across 12s, then clears cleanly).
     */
    fun sendLiveIslandTest(ctx: Context): Pair<Boolean, Boolean> {
        val zh = com.dra.app.ui.S.isZh(ctx)
        if (!canPostNotifications(ctx)) return false to false
        if (!isLiveIslandEnabled(ctx)) return false to false
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val testKey = "__island_test__"
        turnStartMsByKey[testKey] = System.currentTimeMillis()
        val notif1 = buildLiveIslandNotification(
            ctx = ctx,
            title = if (zh) "Drawork · 实况通知测试" else "Drawork · Live Update Test",
            body = if (zh) "正在验证状态栏胶囊与进度条…" else "Testing Live Update chip & progress…",
            done = 1,
            total = 3,
            sessionId = testKey,
            steps = listOf(
                IslandStepSummary(if (zh) "连接通知通道" else "Channel ready", done = true, ok = true),
                IslandStepSummary(if (zh) "发送实况胶囊" else "Sending live chip", done = false, ok = true),
                IslandStepSummary(if (zh) "完成自动清理" else "Auto clean up", done = false, ok = true)
            )
        )
        val promotable = if (Build.VERSION.SDK_INT >= 36) {
            runCatching { notif1.hasPromotableCharacteristics() }.getOrDefault(false)
        } else false
        lastTestPromotable = promotable
        val posted = runCatching { nm.notify(NOTIF_TEST_LIVE_ID, notif1); true }.getOrDefault(false)
        if (posted) {
            val appCtx = ctx.applicationContext
            mainHandler.postDelayed({
                runCatching {
                    val notif2 = buildLiveIslandNotification(
                        ctx = appCtx,
                        title = if (zh) "Drawork · 实况通知测试" else "Drawork · Live Update Test",
                        body = if (zh) "第 2/3 步：进度推进正常" else "Step 2/3: Progress advancing",
                        done = 2,
                        total = 3,
                        sessionId = testKey,
                        steps = listOf(
                            IslandStepSummary(if (zh) "连接通知通道" else "Channel ready", done = true, ok = true),
                            IslandStepSummary(if (zh) "发送实况胶囊" else "Sending live chip", done = true, ok = true),
                            IslandStepSummary(if (zh) "完成自动清理" else "Auto clean up", done = false, ok = true)
                        )
                    )
                    nm.notify(NOTIF_TEST_LIVE_ID, notif2)
                }
            }, 3500L)
            mainHandler.postDelayed({
                runCatching {
                    nm.cancel(NOTIF_TEST_LIVE_ID)
                    clearStartTime(testKey)
                }
            }, 12_000L)
        }
        return posted to promotable
    }

    fun notifyEventWithSound(
        ctx: Context,
        title: String,
        body: String,
        sessionId: String? = null,
        badgeCount: Int = 1,
        withSound: Boolean = true,
        withBadge: Boolean = true,
        openTaskPanel: Boolean = false,
        notificationKey: String = "",
        soundStyle: String = MessageSoundEngine.STYLE_CHIME
    ) {
        val normStyle = MessageSoundEngine.normalizeStyle(soundStyle)
        if (!canPostNotifications(ctx)) {
            if (withSound) MessageSoundEngine.playChime(ctx, normStyle)
            return
        }
        ensureChannels(ctx)
        val zh = com.dra.app.ui.S.isZh(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val brandMark = resolveBrandMark(ctx)
        val effectiveOpenPanel = openTaskPanel || sessionId.isNullOrBlank()
        val openPi = mainExpandPendingIntent(ctx, sessionId = sessionId, openTaskPanel = effectiveOpenPanel)
        val channelId = if (withSound) MessageSoundEngine.channelIdForStyle(normStyle) else CH_ALERT_SILENT
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)
        }
        builder
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(
                if (effectiveOpenPanel) (if (zh) "Drawork · 点击查看任务" else "Drawork · Tap to view task")
                else (if (zh) "Drawork · 点击查看对话" else "Drawork · Tap to open chat")
            )
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(brandMark)
            .setColor(0xFF12161C.toInt())
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openPi)
        if (withBadge && badgeCount > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setNumber(badgeCount)
        }
        if (withSound && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            builder.setSound(MessageSoundEngine.resolveSoundUri(ctx, normStyle))
            @Suppress("DEPRECATION")
            builder.setDefaults(Notification.DEFAULT_VIBRATE)
        }
        // Float heads-up without attaching HyperOS Focus Island (which suppresses alert sounds!)
        builder.addExtras(Bundle().apply {
            putBoolean("miui.enableFloat", true)
            putInt("miui.floatTime", 6000)
        })
        val notifId = resolveEventNotificationId(notificationKey, sessionId)
        postedEventNotifIds.add(notifId)
        val posted = runCatching { nm.notify(notifId, builder.build()); true }.getOrDefault(false)
        val channelSoundReady = MessageSoundEngine.isChannelSoundReady(ctx, normStyle)
        if (MessageSoundEngine.shouldPlayInAppAudio(withSound, posted, channelSoundReady)) {
            MessageSoundEngine.playChime(ctx, normStyle)
        }
        if (withBadge) updateLauncherBadge(ctx, badgeCount)
    }

    fun clearEventNotification(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_EVENT_ID)
            val ids = postedEventNotifIds.toList()
            postedEventNotifIds.clear()
            ids.forEach { id -> runCatching { nm.cancel(id) } }
        }
    }

    /** Cancels a specific Sentinel approval alert (or legacy single ID if blank). */
    fun clearDruleSentinelNotification(ctx: Context, sentinelId: String = "") {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (sentinelId.isNotBlank()) {
                val id = sentinelNotifIds.remove(sentinelId) ?: resolveSentinelNotificationId(sentinelId)
                nm.cancel(id)
            } else {
                nm.cancel(NOTIF_DRULE_SENTINEL_ID)
                val ids = sentinelNotifIds.values.toList()
                sentinelNotifIds.clear()
                ids.forEach { nm.cancel(it) }
            }
        }
    }

    /** Posts a Drule proactive message notification (never attaches HyperOS Focus mode so sound works). */
    fun notifyDruleProactive(
        ctx: Context,
        title: String,
        body: String,
        capsuleText: String = "Drule",
        withSound: Boolean = true,
        soundStyle: String = MessageSoundEngine.STYLE_CHIME
    ) {
        val normStyle = MessageSoundEngine.normalizeStyle(soundStyle)
        if (!canPostNotifications(ctx)) {
            if (withSound) MessageSoundEngine.playChime(ctx, normStyle)
            return
        }
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_DRULE, true)
        }
        val reqCode = 8801 + ((title + body).hashCode() and 0x3FF)
        val openPi = PendingIntent.getActivity(
            ctx,
            reqCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val channelId = if (withSound) MessageSoundEngine.channelIdForStyle(normStyle) else CH_ALERT_SILENT
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)
        }
        val zh = com.dra.app.ui.S.isZh(ctx)
        val publicStub = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, channelId) else @Suppress("DEPRECATION") Notification.Builder(ctx))
            .setContentTitle(if (zh) "Drule · 新动态" else "Drule · New update")
            .setContentText(if (zh) "解锁设备后查看详情" else "Unlock to view details")
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .build()
        val brandMark = resolveBrandMark(ctx)
        val druleCard = RemoteViews(ctx.packageName, R.layout.notif_drule_card).apply {
            setImageViewBitmap(R.id.drule_notif_avatar, brandMark)
            setTextViewText(R.id.drule_notif_title, title.ifBlank { "Drule" })
            setTextViewText(R.id.drule_notif_body, body)
            setTextViewText(R.id.drule_notif_badge, capsuleText.take(10).ifBlank { "Drule" })
            setOnClickPendingIntent(R.id.drule_notif_root, openPi)
        }
        builder
            .setContentTitle(title.ifBlank { "Drule" })
            .setContentText(body)
            .setSubText(capsuleText.take(12).ifBlank { "Drule" })
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(brandMark)
            .setColor(0xFF12161C.toInt())
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicStub)
            .setContentIntent(openPi)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && Build.VERSION.SDK_INT < 36) {
            builder.setCustomContentView(druleCard)
                .setCustomBigContentView(druleCard)
                .setStyle(Notification.DecoratedCustomViewStyle())
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(body))
        }
        if (withSound && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            builder.setSound(MessageSoundEngine.resolveSoundUri(ctx, normStyle))
        }
        builder.addExtras(Bundle().apply {
            putBoolean("miui.enableFloat", true)
            putInt("miui.floatTime", 6000)
        })
        val notifId = resolveEventNotificationId("drule_proactive_${title}_${body.hashCode()}")
        postedEventNotifIds.add(notifId)
        val posted = runCatching { nm.notify(notifId, builder.build()); true }.getOrDefault(false)
        val channelSoundReady = MessageSoundEngine.isChannelSoundReady(ctx, normStyle)
        if (MessageSoundEngine.shouldPlayInAppAudio(withSound, posted, channelSoundReady)) {
            MessageSoundEngine.playChime(ctx, normStyle)
        }
    }

    /**
     * Posts a Drule Sentinel hard-gate approval with:
     * - Unique notification ID per `sentinelId` (never overwrites concurrent approvals!)
     * - Strictly DISJOINT request codes for Deny vs Allow-Once (zero 156-slot collision!)
     * - `VISIBILITY_PRIVATE` + `setAuthenticationRequired(true)` on API 31+ (lockscreen-safe!)
     */
    fun notifyDruleSentinelGate(
        ctx: Context,
        sentinelId: String,
        taskTitle: String,
        toolName: String,
        targetSummary: String
    ) {
        if (!canPostNotifications(ctx)) return
        ensureChannels(ctx)
        val zh = com.dra.app.ui.S.isZh(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val baseReq = 40000 + ((sentinelId.hashCode() and 0x3FFF) * 3)
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_DRULE, true)
        }
        val openPi = PendingIntent.getActivity(ctx, baseReq, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val denyPi = PendingIntent.getBroadcast(
            ctx,
            baseReq + 1,
            Intent(ctx, DruleSentinelActionReceiver::class.java).apply {
                action = DruleSentinelActionReceiver.ACTION_SENTINEL_DECISION
                data = Uri.parse("drawork://sentinel/$sentinelId/deny")
                putExtra(DruleSentinelActionReceiver.EXTRA_SENTINEL_ID, sentinelId)
                putExtra(DruleSentinelActionReceiver.EXTRA_ALLOW_ONCE, false)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val allowPi = PendingIntent.getBroadcast(
            ctx,
            baseReq + 2,
            Intent(ctx, DruleSentinelActionReceiver::class.java).apply {
                action = DruleSentinelActionReceiver.ACTION_SENTINEL_DECISION
                data = Uri.parse("drawork://sentinel/$sentinelId/allow")
                putExtra(DruleSentinelActionReceiver.EXTRA_SENTINEL_ID, sentinelId)
                putExtra(DruleSentinelActionReceiver.EXTRA_ALLOW_ONCE, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = if (zh) {
            "「$taskTitle」请求执行 $toolName($targetSummary)。不可逆操作已冻结。"
        } else {
            "\"$taskTitle\" paused before $toolName($targetSummary)."
        }
        val denyAction = Notification.Action.Builder(null, if (zh) "拒绝" else "Deny", denyPi).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAuthenticationRequired(true)
        }.build()
        val allowAction = Notification.Action.Builder(null, if (zh) "允许一次" else "Allow once", allowPi).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAuthenticationRequired(true)
        }.build()
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, MessageSoundEngine.channelIdForStyle(MessageSoundEngine.STYLE_CHIME))
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)
        }
        val sentinelCard = RemoteViews(ctx.packageName, R.layout.notif_sentinel_gate).apply {
            setTextViewText(R.id.sentinel_notif_title, if (zh) "Sentinel 守卫 · 操作已冻结" else "Sentinel · Action paused")
            setTextViewText(R.id.sentinel_notif_badge, if (zh) "等待你的单次确认" else "One-tap approval required")
            setTextViewText(R.id.sentinel_notif_body, body)
            setTextViewText(R.id.sentinel_action_deny, if (zh) "拒绝" else "Deny")
            setTextViewText(R.id.sentinel_action_allow, if (zh) "允许一次" else "Allow once")
            setOnClickPendingIntent(R.id.sentinel_notif_root, openPi)
            setOnClickPendingIntent(R.id.sentinel_action_deny, denyPi)
            setOnClickPendingIntent(R.id.sentinel_action_allow, allowPi)
        }
        builder
            .setContentTitle(if (zh) "Sentinel 守卫 · 后台冻结" else "Sentinel · Action paused")
            .setContentText(body)
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(resolveBrandMark(ctx))
            .setColor(0xFF12161C.toInt())
            .setAutoCancel(false)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(openPi)
            .addAction(denyAction)
            .addAction(allowAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && Build.VERSION.SDK_INT < 36) {
            builder.setCustomBigContentView(sentinelCard)
                .setStyle(Notification.DecoratedCustomViewStyle())
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(body))
        }
        builder.addExtras(
            buildHonestIslandExtras(
                title = if (zh) "Sentinel 守卫" else "Sentinel",
                body = body,
                capsuleText = if (zh) "需确认" else "Gate",
                pct = 50,
                ongoing = true,
                enableFloatPopup = true
            )
        )
        runCatching { nm.notify(resolveSentinelNotificationId(sentinelId), builder.build()) }
    }

    /** Posts a deduplicated low-quota warning on the notification bar. */
    fun notifyLowQuota(
        ctx: Context,
        dedupKey: String,
        backendLabel: String,
        windowLabel: String,
        leftPct: Int
    ) {
        if (!notifiedLowQuotaKeys.add(dedupKey)) return
        val zh = com.dra.app.ui.S.isZh(ctx)
        val title = if (zh) "$backendLabel · 额度偏低" else "$backendLabel · Low quota"
        val body = if (zh) "$windowLabel 窗口仅剩 ${leftPct}%，请留意重置时间。" else "$windowLabel window is down to ${leftPct}%."
        notifyEventWithSound(
            ctx = ctx,
            title = title,
            body = body,
            notificationKey = "low_quota_$dedupKey",
            withSound = false,
            withBadge = false
        )
    }

    /** Updates the live notification during multi-member Group Chat streaming. */
    fun updateGroupLiveIsland(
        ctx: Context,
        sessionId: String,
        groupTitle: String,
        runningCount: Int,
        totalMembers: Int,
        latestSeq: Int
    ) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (runningCount <= 0 || !isLiveIslandEnabled(ctx)) {
            runCatching { nm.cancel(NOTIF_GROUP_LIVE_ID) }
            clearStartTime("grp_$sessionId")
            return
        }
        if (!canPostNotifications(ctx)) return
        ensureChannels(ctx)
        val zh = com.dra.app.ui.S.isZh(ctx)
        val capsule = if (zh) "${runningCount}人" else "$runningCount live"
        val body = if (zh) "$runningCount/$totalMembers 位成员并行思考中 · #$latestSeq" else "$runningCount/$totalMembers responding · #$latestSeq"
        val openPi = mainExpandPendingIntent(ctx, sessionId = sessionId, openTaskPanel = false)
        val stopPi = stopPendingIntent(ctx)
        val completed = (totalMembers - runningCount).coerceAtLeast(0)
        val pct = if (totalMembers > 0) ((completed * 100) / totalMembers).coerceIn(0, 100) else 0
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CH_LIVE) else @Suppress("DEPRECATION") Notification.Builder(ctx)
        builder
            .setContentTitle(groupTitle.ifBlank { if (zh) "Drawork 群聊" else "Group Chat" })
            .setContentText(body)
            .setSubText("Drawork · $capsule")
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(resolveBrandMark(ctx))
            .setColor(0xFF12161C.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(startTimeFor("grp_$sessionId"))
            .setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, if (zh) "停止" else "Stop", stopPi).build())
        if (Build.VERSION.SDK_INT >= 36) {
            applyAndroid16NativeProgress(builder, pct, completed == 0, emptyList(), capsule, ctx)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val gCard = RemoteViews(ctx.packageName, R.layout.notif_group_live).apply {
                setTextViewText(R.id.group_notif_title, groupTitle.ifBlank { if (zh) "Drawork 群聊" else "Group Chat" })
                setTextViewText(R.id.group_notif_sub, body)
                setTextViewText(R.id.group_notif_badge, capsule)
                setTextViewText(R.id.group_notif_members, if (zh) "已完成 $completed/$totalMembers · 并行推理中" else "$completed/$totalMembers complete · parallel")
                setImageViewResource(R.id.group_dot_1, if (completed >= 1) R.drawable.bg_island_dot_done else R.drawable.bg_island_dot_active)
                setImageViewResource(R.id.group_dot_2, if (completed >= 2) R.drawable.bg_island_dot_done else if (runningCount >= 2) R.drawable.bg_island_dot_active else R.drawable.bg_island_dot_pending)
                setImageViewResource(R.id.group_dot_3, if (completed >= 3) R.drawable.bg_island_dot_done else if (runningCount >= 3) R.drawable.bg_island_dot_active else R.drawable.bg_island_dot_pending)
                setProgressBar(R.id.group_notif_progress, 100, pct, completed == 0)
                setTextViewText(R.id.group_action_open, if (zh) "查看群聊" else "Open")
                setTextViewText(R.id.group_action_stop, if (zh) "停止" else "Stop")
                setOnClickPendingIntent(R.id.group_notif_root, openPi)
                setOnClickPendingIntent(R.id.group_action_open, openPi)
                setOnClickPendingIntent(R.id.group_action_stop, stopPi)
            }
            builder.setCustomBigContentView(gCard)
                .setStyle(Notification.DecoratedCustomViewStyle())
        } else {
            builder.setProgress(100, pct, completed == 0)
        }
        builder.addExtras(
            buildHonestIslandExtras(
                title = groupTitle.ifBlank { "Drawork" },
                body = body,
                capsuleText = capsule,
                pct = pct,
                ongoing = true
            )
        )
        runCatching { nm.notify(NOTIF_GROUP_LIVE_ID, builder.build()) }
    }

    /** Updates the live notification while Drule runs background tasks, routines, or live tool calls. */
    fun updateDruleLiveIsland(
        ctx: Context,
        assistantName: String,
        taskLabel: String,
        active: Boolean
    ) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (!active || !isLiveIslandEnabled(ctx)) {
            runCatching { nm.cancel(NOTIF_DRULE_LIVE_ID) }
            clearStartTime("drule_live")
            return
        }
        if (!canPostNotifications(ctx)) return
        ensureChannels(ctx)
        val zh = com.dra.app.ui.S.isZh(ctx)
        val name = assistantName.ifBlank { "Drule" }
        val capsule = name.take(6)
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_DRULE, true)
        }
        val openPi = PendingIntent.getActivity(ctx, 8809, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopPi = stopPendingIntent(ctx)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CH_LIVE) else @Suppress("DEPRECATION") Notification.Builder(ctx)
        builder
            .setContentTitle(name)
            .setContentText(taskLabel.ifBlank { if (zh) "正在忙碌中…" else "Working…" })
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(resolveBrandMark(ctx))
            .setColor(0xFF12161C.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(startTimeFor("drule_live"))
            .setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, if (zh) "停止" else "Stop", stopPi).build())
        if (Build.VERSION.SDK_INT >= 36) {
            applyAndroid16NativeProgress(builder, 0, true, emptyList(), capsule, ctx)
        } else {
            builder.setProgress(100, 0, true)
        }
        builder.addExtras(
            buildHonestIslandExtras(
                title = name,
                body = taskLabel.ifBlank { if (zh) "正在执行任务…" else "Running…" },
                capsuleText = capsule,
                pct = 0,
                ongoing = true
            )
        )
        runCatching { nm.notify(NOTIF_DRULE_LIVE_ID, builder.build()) }
    }

    /**
     * Native Android 16+ (API 36+) Promoted Ongoing & `Notification.ProgressStyle` — zero reflection.
     */
    private fun applyAndroid16NativeProgress(
        builder: Notification.Builder,
        pct: Int,
        indeterminate: Boolean,
        steps: List<IslandStepSummary>,
        shortText: String,
        ctx: Context
    ) {
        if (Build.VERSION.SDK_INT < 36) return
        val isNight = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val doneColor = if (isNight) Color.parseColor("#FFF3F5F8") else Color.parseColor("#FF12161C")
        val pendingColor = if (isNight) Color.parseColor("#FF4B5563") else Color.parseColor("#FFD1D5DB")
        val failColor = Color.parseColor("#FFC43131")

        val style = Notification.ProgressStyle()
            .setProgressIndeterminate(indeterminate)
        if (!indeterminate) {
            style.setProgress(pct.coerceIn(0, 100))
        }
        if (steps.isNotEmpty()) {
            val count = steps.size.coerceAtMost(8)
            val segLen = (100 / count).coerceAtLeast(1)
            val segList = ArrayList<Notification.ProgressStyle.Segment>(count)
            for (i in 0 until count) {
                val s = steps[i]
                val len = if (i == count - 1) (100 - segLen * (count - 1)).coerceAtLeast(1) else segLen
                val segColor = when {
                    s.done && s.ok -> doneColor
                    s.done && !s.ok -> failColor
                    else -> pendingColor
                }
                segList.add(Notification.ProgressStyle.Segment(len).setColor(segColor))
            }
            style.setProgressSegments(segList)
        }
        builder.setStyle(style)
        builder.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        builder.setShortCriticalText(shortText.take(7))
    }

    /**
     * Honest platform extras only (all fabricated OPPO/vivo/Huawei/Honor/Meizu Bundle keys removed).
     * HyperOS `miui.focus.param` is attached ONLY when `ongoing == true` (retail Focus Island requires
     * Xiaomi open-platform app whitelist approval).
     */
    private fun buildHonestIslandExtras(
        title: String,
        body: String,
        capsuleText: String,
        pct: Int,
        ongoing: Boolean,
        enableFloatPopup: Boolean = ongoing
    ): Bundle = Bundle().apply {
        val shortCapsule = capsuleText.take(7)
        if (ongoing && Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) {
            val hyperJson = runCatching {
                val baseInfo = JSONObject()
                    .put("type", 1)
                    .put("title", title.take(36))
                    .put("content", body.take(88))
                    .put("subTitle", "Drawork")
                val progressInfo = JSONObject()
                    .put("progress", pct.coerceIn(0, 100))
                val paramV2 = JSONObject()
                    .put("protocol", 1)
                    .put("business", "drawork_task")
                    .put("ticker", shortCapsule)
                    .put("enableFloat", enableFloatPopup)
                    .put("updatable", true)
                    .put("timeout", 10)
                    .put("baseInfo", baseInfo)
                    .put("progressInfo", progressInfo)
                JSONObject().put("param_v2", paramV2).toString()
            }.getOrDefault("")
            if (hyperJson.isNotBlank()) {
                putString("miui.focus.param", hyperJson)
                putBoolean("miui.focus.enable", true)
                putBoolean("miui.focus.updatable", true)
            }
        }
        if (enableFloatPopup) {
            putBoolean("miui.enableFloat", true)
            putInt("miui.floatTime", if (ongoing) 8000 else 6000)
        }
    }

    fun updateLauncherBadge(ctx: Context, count: Int) {
        val c = count.coerceAtLeast(0)
        runCatching {
            val cls = Class.forName("me.leolin.shortcutbadger.ShortcutBadger")
            cls.getMethod("applyCount", Context::class.java, Int::class.javaPrimitiveType).invoke(null, ctx, c)
        }
        val launcherClass = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component?.className
            ?: return
        runCatching {
            ctx.sendBroadcast(Intent("android.intent.action.BADGE_COUNT_UPDATE").apply {
                putExtra("badge_count", c)
                putExtra("badge_count_package_name", ctx.packageName)
                putExtra("badge_count_class_name", launcherClass)
            })
        }
    }
}
