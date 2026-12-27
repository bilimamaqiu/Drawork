package com.dra.app.harness

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.dra.app.MainActivity
import com.dra.app.R
import org.json.JSONArray
import org.json.JSONObject

data class IslandStepSummary(
    val title: String,
    val done: Boolean,
    val ok: Boolean = true
)

/**
 * Cross-OEM System Dynamic Island & Live Updates bridge:
 * - Android 16+ (API 36+): Native Promoted Ongoing + `Notification.ProgressStyle` segmented by real execution steps.
 * - Android 8–15: Native system notification card with step timeline (`✓` / `●` / `○`) +
 *   Xiaomi HyperOS 1/2/3 Focus Notification (`miui.focus.param` v2 + `param_island`),
 *   OPPO/OnePlus/Realme ColorOS FluidCloud, vivo/iQOO OriginOS Atomic Island,
 *   Huawei HarmonyOS / Honor MagicOS Live Capsule, Samsung OneUI Now Bar, and Meizu Flyme.
 * - Clicking any island opens & expands directly into the active Drawork Task Panel (`Route.Home(1)`).
 */
object DynamicIslandBridge {
    const val CH_LIVE = "dra_local_run"
    const val CH_ALERT = MessageSoundEngine.CH_ALERT_CHIME
    const val CH_ALERT_SILENT = "dra_events_alert_silent"
    const val NOTIF_LIVE_ID = 1001
    const val NOTIF_EVENT_ID = 1002
    const val NOTIF_AUTO_WORK_ID = 1003
    const val ACTION_STOP_FROM_ISLAND = "com.dra.app.ACTION_STOP_FROM_ISLAND"
    const val EXTRA_TARGET_SESSION = "target_session_id"
    const val EXTRA_TARGET_TAB = "target_tab"
    const val EXTRA_EXPAND_PANEL = "expand_panel_steps"
    const val EXTRA_OPEN_DRULE = "open_drule_screen"
    const val NOTIF_DRULE_SENTINEL_ID = 1088

    private val postedEventNotifIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    fun resolveEventNotificationId(notificationKey: String = "", sessionId: String? = null): Int {
        val k = notificationKey.trim().ifBlank { sessionId?.trim().orEmpty() }
        if (k.isBlank()) return NOTIF_EVENT_ID
        return 2000 + (k.hashCode() and 0x7FFF)
    }

    @Volatile
    var onStopCallback: (() -> Unit)? = null

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val zh = com.dra.app.ui.S.lang(ctx) != "en"

        if (nm.getNotificationChannel(CH_LIVE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CH_LIVE,
                    if (zh) "Drawork 系统实况与灵动岛" else "Drawork Live Progress",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = if (zh) "在系统灵动岛、锁屏与通知栏展示实时步骤进度"
                    else "Shows live task steps on lockscreen, status bar, and OS Live Updates"
                    setShowBadge(true)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }

        // Clean up legacy channel whose OS-cached sound could have been muted on upgraded installs.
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

    /** Crisp geometric Drawork brand emblem (cached once, never leaks intermediate Bitmaps). */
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

    private fun formatStepLines(
        steps: List<IslandStepSummary>,
        fallbackBody: String
    ): List<String> {
        if (steps.isEmpty()) {
            val defTxt = if (com.dra.app.ui.S.isZh()) "正在执行本机任务…" else "Running local task…"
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
        val stepLines = formatStepLines(steps, cleanBody)

        val badgeText = when {
            ctrlLabel != null -> (if (zh) "小窗 · $ctrlLabel" else "Float · $ctrlLabel").take(14)
            effectiveTotal > 0 -> if (zh) "$effectiveDone/$effectiveTotal 步" else "Step $effectiveDone/$effectiveTotal"
            else -> if (zh) "实时执行" else "Live"
        }
        val stepChainSummary = stepLines.joinToString("  ·  ")
        val pct = if (effectiveTotal > 0) {
            ((effectiveDone * 100) / effectiveTotal.coerceAtLeast(1)).coerceIn(10, 100)
        } else 36
        val brandMark = resolveBrandMark(ctx)
        val expandPi = mainExpandPendingIntent(ctx, sessionId = sessionId, openTaskPanel = false)
        val stopPi = stopPendingIntent(ctx)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, CH_LIVE)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx)
        }

        builder
            .setContentTitle(cleanTitle)
            .setContentText(activeStepTitle.take(60))
            .setSubText(ctrlLabel?.let { "小窗 · $it" } ?: "Drawork · $badgeText")
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(brandMark)
            .setColor(0xFF12161C.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(expandPi)
            .addAction(Notification.Action.Builder(null, if (zh) "打开会话" else "Open chat", expandPi).build())
            .addAction(Notification.Action.Builder(null, if (zh) "停止" else "Stop", stopPi).build())

        if (badgeCount > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setNumber(badgeCount)
        }

        val isAndroid16Plus = Build.VERSION.SDK_INT >= 36
        if (isAndroid16Plus) {
            // Android 16 Live Updates MUST use Notification.ProgressStyle (with step Segments) and NO custom RemoteViews.
            val appliedProgressStyle = applyAndroid16ProgressStyle(builder, pct, steps)
            if (!appliedProgressStyle) {
                if (effectiveTotal > 0) builder.setProgress(effectiveTotal.coerceAtLeast(1), effectiveDone.coerceIn(0, effectiveTotal), false)
                else builder.setProgress(100, pct, true)
                builder.setStyle(Notification.BigTextStyle().bigText(stepChainSummary).setSummaryText(badgeText))
            }
            applyAndroid16PromotedOngoing(builder, badgeText)
        } else {
            val collapsed = RemoteViews(ctx.packageName, R.layout.notif_live_island).apply {
                setImageViewBitmap(R.id.island_avatar, brandMark)
                setTextViewText(R.id.island_title, cleanTitle)
                setTextViewText(R.id.island_body, stepLines.lastOrNull() ?: cleanBody)
                setTextViewText(R.id.island_badge, badgeText)
                setOnClickPendingIntent(R.id.island_root, expandPi)
            }
            val expanded = RemoteViews(ctx.packageName, R.layout.notif_live_island_big).apply {
                setImageViewBitmap(R.id.island_avatar, brandMark)
                setTextViewText(R.id.island_eyebrow, if (ctrlLabel != null) (if (zh) "Drawork · 小窗操控 ($ctrlLabel)" else "Drawork · Control ($ctrlLabel)") else (if (zh) "Drawork · 实时步骤" else "Drawork · Live steps"))
                setTextViewText(R.id.island_title, cleanTitle)
                setTextViewText(R.id.island_badge, badgeText)
                setTextViewText(R.id.island_step_1, stepLines.getOrElse(0) { "" })
                setViewVisibility(R.id.island_step_1, if (stepLines.isNotEmpty()) View.VISIBLE else View.GONE)
                setTextViewText(R.id.island_step_2, stepLines.getOrElse(1) { "" })
                setViewVisibility(R.id.island_step_2, if (stepLines.size > 1) View.VISIBLE else View.GONE)
                setTextViewText(R.id.island_step_3, stepLines.getOrElse(2) { "" })
                setViewVisibility(R.id.island_step_3, if (stepLines.size > 2) View.VISIBLE else View.GONE)
                setTextViewText(R.id.island_body, cleanBody)
                setTextViewText(R.id.island_step_hint, if (zh) "点击打开对应会话" else "Tap to open chat")
                setTextViewText(R.id.island_action_open, if (zh) "打开会话" else "Open")
                setTextViewText(R.id.island_action_stop, if (zh) "停止" else "Stop")
                setViewVisibility(R.id.island_progress, View.VISIBLE)
                setProgressBar(R.id.island_progress, 100, pct, effectiveTotal <= 0 && steps.isEmpty())
                setOnClickPendingIntent(R.id.island_root_big, expandPi)
                setOnClickPendingIntent(R.id.island_action_open, expandPi)
                setOnClickPendingIntent(R.id.island_action_stop, stopPi)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                builder.setCustomContentView(collapsed)
                builder.setCustomBigContentView(expanded)
            } else {
                @Suppress("DEPRECATION")
                builder.setContent(collapsed)
            }
            if (effectiveTotal > 0) builder.setProgress(effectiveTotal.coerceAtLeast(1), effectiveDone.coerceIn(0, effectiveTotal), false)
            else builder.setProgress(100, pct, true)
        }

        val extras = buildOemIslandExtras(
            ctx = ctx,
            title = cleanTitle,
            body = stepChainSummary.ifBlank { cleanBody },
            capsuleText = badgeText,
            pct = pct,
            ongoing = true,
            steps = steps
        )
        builder.addExtras(extras)
        return builder.build()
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
            .setSubText(if (effectiveOpenPanel) "Drawork · 点击查看任务" else "Drawork · 点击查看对话")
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
        // Keep standard message heads-up float without attaching HyperOS `miui.focus.enable = true`
        // (Focus Island mode on Xiaomi HyperOS/MIUI suppresses standard notification alert sounds).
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

    /** Only cancels a Sentinel approval alert once the user explicitly taps Deny or Allow once. */
    fun clearDruleSentinelNotification(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_DRULE_SENTINEL_ID)
        }
    }

    /** Posts a Drule proactive push notification (opens directly into Drule screen). */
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
        val openPi = PendingIntent.getActivity(
            ctx,
            8801,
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
        builder
            .setContentTitle(title.ifBlank { "Drule" })
            .setContentText(body)
            .setSubText("Drule")
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(resolveBrandMark(ctx))
            .setColor(0xFF12161C.toInt())
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openPi)
        builder.addExtras(
            buildOemIslandExtras(
                ctx = ctx,
                title = title.ifBlank { "Drule" },
                body = body,
                capsuleText = capsuleText,
                pct = 100,
                ongoing = false,
                enableFloatPopup = true
            )
        )
        val notifId = resolveEventNotificationId("drule_proactive_${title.hashCode()}")
        postedEventNotifIds.add(notifId)
        runCatching { nm.notify(notifId, builder.build()) }
    }

    /** Posts a Drule Sentinel hard-gate approval with strictly ONLY Deny / Allow once. */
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
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_DRULE, true)
        }
        val openPi = PendingIntent.getActivity(ctx, 8802, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val denyPi = PendingIntent.getBroadcast(
            ctx,
            8803 + (sentinelId.hashCode() and 0xFF),
            Intent(ctx, DruleSentinelActionReceiver::class.java).apply {
                action = DruleSentinelActionReceiver.ACTION_SENTINEL_DECISION
                putExtra(DruleSentinelActionReceiver.EXTRA_SENTINEL_ID, sentinelId)
                putExtra(DruleSentinelActionReceiver.EXTRA_ALLOW_ONCE, false)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val allowPi = PendingIntent.getBroadcast(
            ctx,
            8903 + (sentinelId.hashCode() and 0xFF),
            Intent(ctx, DruleSentinelActionReceiver::class.java).apply {
                action = DruleSentinelActionReceiver.ACTION_SENTINEL_DECISION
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
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, MessageSoundEngine.channelIdForStyle(MessageSoundEngine.STYLE_CHIME))
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH)
        }
        builder
            .setContentTitle(if (zh) "Sentinel 守卫 · 后台冻结" else "Sentinel · Action paused")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(resolveBrandMark(ctx))
            .setColor(0xFF12161C.toInt())
            .setAutoCancel(false)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, if (zh) "拒绝" else "Deny", denyPi).build())
            .addAction(Notification.Action.Builder(null, if (zh) "允许一次" else "Allow once", allowPi).build())
        builder.addExtras(
            buildOemIslandExtras(
                ctx = ctx,
                title = if (zh) "Sentinel 守卫" else "Sentinel",
                body = body,
                capsuleText = if (zh) "需确认" else "Approval",
                pct = 50,
                ongoing = true,
                enableFloatPopup = true
            )
        )
        runCatching { nm.notify(NOTIF_DRULE_SENTINEL_ID, builder.build()) }
    }

    private val notifiedLowQuotaKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private const val NOTIF_GROUP_LIVE_ID = 1091
    private const val NOTIF_DRULE_LIVE_ID = 1092

    /** Posts a deduplicated low-quota warning on the system island / notification bar. */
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

    /** Updates the system live island during multi-member Group Chat streaming. */
    fun updateGroupLiveIsland(
        ctx: Context,
        sessionId: String,
        groupTitle: String,
        runningCount: Int,
        totalMembers: Int,
        latestSeq: Int
    ) {
        if (!canPostNotifications(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (runningCount <= 0) {
            runCatching { nm.cancel(NOTIF_GROUP_LIVE_ID) }
            return
        }
        val zh = com.dra.app.ui.S.isZh(ctx)
        val capsule = if (zh) "${runningCount}人回复" else "$runningCount live"
        val body = if (zh) "$runningCount/$totalMembers 位成员并行思考中 · #$latestSeq" else "$runningCount/$totalMembers responding · #$latestSeq"
        val openPi = mainExpandPendingIntent(ctx, sessionId = sessionId, openTaskPanel = false)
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
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openPi)
        if (Build.VERSION.SDK_INT >= 36) applyAndroid16PromotedOngoing(builder, capsule)
        builder.addExtras(
            buildOemIslandExtras(
                ctx = ctx,
                title = groupTitle.ifBlank { "Drawork" },
                body = body,
                capsuleText = capsule,
                pct = ((totalMembers - runningCount).coerceAtLeast(1) * 100 / totalMembers.coerceAtLeast(1)).coerceIn(20, 95),
                ongoing = true
            )
        )
        runCatching { nm.notify(NOTIF_GROUP_LIVE_ID, builder.build()) }
    }

    /** Updates the system live island while Drule runs background tasks, routines, or live tool calls. */
    fun updateDruleLiveIsland(
        ctx: Context,
        assistantName: String,
        taskLabel: String,
        active: Boolean
    ) {
        if (!canPostNotifications(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!active) {
            runCatching { nm.cancel(NOTIF_DRULE_LIVE_ID) }
            return
        }
        val zh = com.dra.app.ui.S.isZh(ctx)
        val name = assistantName.ifBlank { "Drule" }
        val capsule = name.take(8)
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_DRULE, true)
        }
        val openPi = PendingIntent.getActivity(ctx, 8809, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CH_LIVE) else @Suppress("DEPRECATION") Notification.Builder(ctx)
        builder
            .setContentTitle(name)
            .setContentText(taskLabel.ifBlank { if (zh) "正在忙碌中…" else "Working…" })
            .setSmallIcon(R.drawable.ic_stat_drawork)
            .setLargeIcon(resolveBrandMark(ctx))
            .setColor(0xFF12161C.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openPi)
        if (Build.VERSION.SDK_INT >= 36) applyAndroid16PromotedOngoing(builder, capsule)
        builder.addExtras(
            buildOemIslandExtras(
                ctx = ctx,
                title = name,
                body = taskLabel.ifBlank { if (zh) "正在执行任务…" else "Running…" },
                capsuleText = capsule,
                pct = 62,
                ongoing = true
            )
        )
        runCatching { nm.notify(NOTIF_DRULE_LIVE_ID, builder.build()) }
    }

    private fun buildOemIslandExtras(
        ctx: Context,
        title: String,
        body: String,
        capsuleText: String,
        pct: Int,
        ongoing: Boolean,
        steps: List<IslandStepSummary> = emptyList(),
        enableFloatPopup: Boolean = ongoing
    ): Bundle = Bundle().apply {
        val shortCapsule = capsuleText.take(12)
        // Android 16+ system Live Updates flags
        putBoolean("android.requestPromotedOngoing", ongoing)
        putString("android.shortCriticalText", shortCapsule)

        // Xiaomi HyperOS 1/2/3 Focus Notification JSON v2 (`param_v2` + `param_island`)
        val zh = com.dra.app.ui.S.isZh(ctx)
        val hyperJson = runCatching {
            val baseInfo = JSONObject()
                .put("type", 1)
                .put("title", title.take(36))
                .put("content", body.take(88))
                .put("subTitle", "Drawork")
                .put("colorTitle", "#FF11151B")
                .put("colorTitleDark", "#FFF3F5F8")
            val progressInfo = JSONObject()
                .put("progress", pct.coerceIn(0, 100))
                .put("colorProgress", "#FF12161C")
                .put("colorProgressEnd", "#FF6B7280")
            val paramV2 = JSONObject()
                .put("protocol", 1)
                .put("business", "drawork_task")
                .put("ticker", shortCapsule)
                .put("enableFloat", enableFloatPopup)
                .put("updatable", true)
                .put("timeout", if (ongoing) 10 else 6)
                .put("baseInfo", baseInfo)
                .put("progressInfo", progressInfo)
            if (steps.isNotEmpty()) {
                val pts = JSONArray()
                steps.take(5).forEach { st ->
                    pts.put(JSONObject().put("text", st.title.take(18)).put("done", st.done))
                }
                paramV2.put("stepNodes", pts)
            }
            val islandFirst = JSONObject()
                .put("type", 1)
                .put("title", shortCapsule)
            val islandSecond = JSONObject()
                .put("type", 1)
                .put("title", if (ongoing) "${pct}%" else (if (zh) "已完成" else "Done"))
            val paramIsland = JSONObject()
                .put("islandProperty", 1)
                .put("bigIslandArea", JSONObject()
                    .put("imageTextInfoLeft", islandFirst)
                    .put("imageTextInfoRight", islandSecond))
                .put("smallIslandArea", JSONObject()
                    .put("combinePicInfo", JSONObject().put("title", shortCapsule)))
            paramV2.put("param_island", paramIsland)
            JSONObject().put("param_v2", paramV2).toString()
        }.getOrDefault("")
        if (hyperJson.isNotBlank()) {
            putString("miui.focus.param", hyperJson)
        }
        putBoolean("miui.focus.enable", true)
        putBoolean("miui.focus.updatable", true)
        putString("miui.focus.ticker", shortCapsule)
        putString("miui.focus.title", title.take(36))
        putString("miui.focus.content", body.take(88))
        putBoolean("miui.enableFloat", enableFloatPopup)
        putInt("miui.floatTime", if (ongoing) 8000 else 6000)

        // OPPO / OnePlus / Realme ColorOS 14–16 FluidCloud
        putBoolean("oplus_live_notification_enable", ongoing)
        putInt("oplus_live_notification_type", 1)
        putString("oplus_live_capsule_text", shortCapsule)
        putString("oplus_live_capsule_sub_text", body.take(48))
        putInt("oplus_live_progress", pct.coerceIn(0, 100))
        putString("oplus_live_capsule_bg_color", "#FF141518")

        // vivo / iQOO OriginOS 4–6 Atomic Island
        putBoolean("origin_island_enable", ongoing)
        putInt("origin_island_type", 1)
        putString("origin_island_text", shortCapsule)
        putString("origin_island_sub", body.take(48))
        putInt("origin_island_progress", pct.coerceIn(0, 100))

        // Huawei HarmonyOS / Honor MagicOS Live Capsule
        putBoolean("magic_capsule_enable", ongoing)
        putString("magic_capsule_text", shortCapsule)
        putString("magic_capsule_pkg", ctx.packageName)
        putBoolean("hw_live_view_enable", ongoing)
        putString("com.huawei.ohos.notification.capsuleText", shortCapsule)

        // Meizu Flyme Live
        putBoolean("meizu_live_enable", ongoing)
        putString("meizu_live_title", shortCapsule)
    }

    private fun applyAndroid16PromotedOngoing(builder: Notification.Builder, shortText: String) {
        runCatching {
            val mReq = Notification.Builder::class.java.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
            mReq.invoke(builder, true)
        }
        runCatching {
            val mShort = Notification.Builder::class.java.getMethod("setShortCriticalText", String::class.java)
            mShort.invoke(builder, shortText.take(12))
        }
    }

    /**
     * Reflects Android 16 (API 36+) `Notification.ProgressStyle` + `ProgressStyle.Segment`s
     * so each execution step renders directly inside the system Live Updates progress track.
     */
    private fun applyAndroid16ProgressStyle(
        builder: Notification.Builder,
        pct: Int,
        steps: List<IslandStepSummary>
    ): Boolean {
        return runCatching {
            val cls = Class.forName("android.app.Notification\$ProgressStyle")
            val style = cls.getDeclaredConstructor().newInstance()
            val clampedPct = pct.coerceIn(0, 100)
            runCatching {
                cls.getMethod("setProgress", Int::class.javaPrimitiveType).invoke(style, clampedPct)
            }
            runCatching {
                cls.getMethod("setProgressIndeterminate", Boolean::class.javaPrimitiveType)
                    .invoke(style, steps.isEmpty() && pct <= 15)
            }
            if (steps.isNotEmpty()) {
                runCatching {
                    val segCls = Class.forName("android.app.Notification\$ProgressStyle\$Segment")
                    val ctor = segCls.getDeclaredConstructor(Int::class.javaPrimitiveType)
                    val totalWeight = 100
                    val count = steps.size.coerceAtMost(8)
                    val segLen = (totalWeight / count).coerceAtLeast(1)
                    val segList = ArrayList<Any>(count)
                    for (i in 0 until count) {
                        val s = steps[i]
                        val len = if (i == count - 1) (totalWeight - segLen * (count - 1)).coerceAtLeast(1) else segLen
                        val seg = ctor.newInstance(len)
                        val segColor = when {
                            s.done && s.ok -> 0xFF12161C.toInt()
                            s.done && !s.ok -> 0xFFC43131.toInt()
                            else -> 0xFF6B7280.toInt()
                        }
                        runCatching { segCls.getMethod("setColor", Int::class.javaPrimitiveType).invoke(seg, segColor) }
                        segList.add(seg)
                    }
                    cls.getMethod("setProgressSegments", List::class.java).invoke(style, segList)
                }
            }
            builder.setStyle(style as Notification.Style)
            true
        }.getOrDefault(false)
    }

    fun updateLauncherBadge(ctx: Context, count: Int) {
        val c = count.coerceAtLeast(0)
        runCatching {
            val cls = Class.forName("me.leolin.shortcutbadger.ShortcutBadger")
            cls.getMethod("applyCount", Context::class.java, Int::class.javaPrimitiveType).invoke(null, ctx, c)
        }
        val launcherClass = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component?.className
            ?: "com.dra.app.MainActivity"
        runCatching {
            val bundle = Bundle().apply {
                putString("package", ctx.packageName)
                putString("class", launcherClass)
                putInt("badgenumber", c)
            }
            ctx.contentResolver.call(
                Uri.parse("content://com.huawei.android.launcher.settings/badge/"),
                "change_badge",
                null,
                bundle
            )
        }
        runCatching {
            ctx.contentResolver.call(
                Uri.parse("content://com.hihonor.android.launcher.settings/badge/"),
                "change_badge",
                null,
                Bundle().apply {
                    putString("package", ctx.packageName)
                    putString("class", launcherClass)
                    putInt("badgenumber", c)
                }
            )
        }
        runCatching {
            ctx.sendBroadcast(Intent("com.vivo.notification.badge.action.APPLICATION_MESSAGE_UPDATE").apply {
                putExtra("packageName", ctx.packageName)
                putExtra("className", launcherClass)
                putExtra("notificationNum", c)
            })
        }
        runCatching {
            val extra = Bundle().apply { putInt("app_badge_count", c) }
            ctx.contentResolver.call(Uri.parse("content://com.android.badge/badge"), "setAppBadgeCount", null, extra)
        }
        runCatching {
            ctx.sendBroadcast(Intent("android.intent.action.BADGE_COUNT_UPDATE").apply {
                putExtra("badge_count_package_name", ctx.packageName)
                putExtra("badge_count_class_name", launcherClass)
                putExtra("badge_count", c)
            })
        }
    }
}
