package com.dra.app.data.local

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.dra.app.harness.DraLog
import com.dra.app.harness.DynamicIslandBridge
import com.dra.app.harness.IslandStepSummary

/**
 * Foreground service keeping long-running AI turns & background tasks alive on Android,
 * publishing real system Live Island / Live Updates metadata & visual step pipelines.
 */
class LocalRunService : Service() {

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_DONE = "done"
        const val EXTRA_TOTAL = "total"
        const val EXTRA_CONTROL_APP = "controlling_app"
        const val EXTRA_BADGE = "badge_count"
        const val EXTRA_SESSION_ID = "session_id"

        internal data class SessionNoticeState(
            val sessionId: String,
            val title: String,
            val body: String,
            val done: Int,
            val total: Int,
            val controllingApp: String?,
            val badgeCount: Int,
            val steps: List<IslandStepSummary>,
            val updatedAt: Long = System.currentTimeMillis()
        )

        // Per-session isolated run notices prevent concurrent sessions from cross-talking on Dynamic Island / notifications.
        private val sessionNotices = java.util.concurrent.ConcurrentHashMap<String, SessionNoticeState>()

        @Volatile
        private var activeFocusSessionId: String = ""

        internal fun snapshotSessionNotice(sessionId: String): SessionNoticeState? = sessionNotices[sessionId]
        internal fun activeSessionIds(): Set<String> = sessionNotices.keys.toSet()

        private fun resolveDisplayNotice(preferredSid: String = ""): SessionNoticeState? {
            val key = preferredSid.ifBlank { activeFocusSessionId }
            sessionNotices[key]?.let { return it }
            return sessionNotices.values.maxByOrNull { it.updatedAt }
        }

        fun start(
            ctx: Context,
            title: String,
            body: String,
            done: Int = 0,
            total: Int = 0,
            controllingApp: String? = null,
            badgeCount: Int = 0,
            sessionId: String = "",
            steps: List<IslandStepSummary> = emptyList()
        ) {
            val key = sessionId.ifBlank { "_default" }
            sessionNotices[key] = SessionNoticeState(
                sessionId = sessionId,
                title = title,
                body = body,
                done = done,
                total = total,
                controllingApp = controllingApp,
                badgeCount = badgeCount,
                steps = steps
            )
            if (sessionId.isNotBlank()) activeFocusSessionId = sessionId
            val i = Intent(ctx, LocalRunService::class.java).apply {
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
                putExtra(EXTRA_DONE, done)
                putExtra(EXTRA_TOTAL, total)
                putExtra(EXTRA_CONTROL_APP, controllingApp.orEmpty())
                putExtra(EXTRA_BADGE, badgeCount)
                putExtra(EXTRA_SESSION_ID, sessionId.ifBlank { activeFocusSessionId })
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                else ctx.startService(i)
            }.onFailure { e ->
                DraLog.w("LocalRunService", "startForegroundService failed (background FGS restriction or system policy)", e)
            }
        }

        fun updateProgress(
            ctx: Context,
            title: String,
            body: String,
            done: Int = 0,
            total: Int = 0,
            controllingApp: String? = null,
            badgeCount: Int = 0,
            sessionId: String = "",
            steps: List<IslandStepSummary> = emptyList()
        ) {
            val key = sessionId.ifBlank { activeFocusSessionId.ifBlank { "_default" } }
            val prev = sessionNotices[key]
            val mergedSteps = if (steps.isNotEmpty()) steps else prev?.steps.orEmpty()
            val updated = SessionNoticeState(
                sessionId = sessionId.ifBlank { prev?.sessionId.orEmpty() },
                title = title,
                body = body,
                done = done,
                total = total,
                controllingApp = controllingApp ?: prev?.controllingApp,
                badgeCount = badgeCount,
                steps = mergedSteps
            )
            sessionNotices[key] = updated
            if (updated.sessionId.isNotBlank()) activeFocusSessionId = updated.sessionId
            if (!DynamicIslandBridge.canPostNotifications(ctx)) return
            val concurrentCount = sessionNotices.size
            val finalTitle = if (concurrentCount > 1 && !title.contains("(+")) {
                "$title (+${concurrentCount - 1})"
            } else title
            runCatching {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = DynamicIslandBridge.buildLiveIslandNotification(
                    ctx = ctx,
                    title = finalTitle,
                    body = updated.body,
                    done = updated.done,
                    total = updated.total,
                    controllingApp = updated.controllingApp,
                    badgeCount = updated.badgeCount,
                    sessionId = updated.sessionId,
                    steps = updated.steps
                )
                nm.notify(DynamicIslandBridge.NOTIF_LIVE_ID, notif)
            }.onFailure { e ->
                DraLog.w("LocalRunService", "updateProgress notify failed", e)
            }
        }

        /** Removes a single finished session without clobbering other concurrently running sessions. */
        fun stopSession(ctx: Context, sessionId: String) {
            val key = sessionId.ifBlank { "_default" }
            sessionNotices.remove(key)
            DynamicIslandBridge.clearStartTime(key)
            val next = resolveDisplayNotice()
            if (next == null) {
                stop(ctx)
            } else {
                activeFocusSessionId = next.sessionId
                updateProgress(
                    ctx = ctx,
                    title = next.title,
                    body = next.body,
                    done = next.done,
                    total = next.total,
                    controllingApp = next.controllingApp,
                    badgeCount = next.badgeCount,
                    sessionId = next.sessionId,
                    steps = next.steps
                )
            }
        }

        fun stop(ctx: Context) {
            sessionNotices.keys.forEach { DynamicIslandBridge.clearStartTime(it) }
            sessionNotices.clear()
            activeFocusSessionId = ""
            activeInstance?.releaseRunLocks()
            runCatching { ctx.stopService(Intent(ctx, LocalRunService::class.java)) }
                .onFailure { e -> DraLog.w("LocalRunService", "stopService failed", e) }
        }

        @Volatile
        private var activeInstance: LocalRunService? = null
    }

    private val lockGuard = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireRunLocks() = synchronized(lockGuard) {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "drawork:LocalRunWakeLock").apply {
                    setReferenceCounted(false)
                }.also { wakeLock = it }
                // Renew for 30 minutes per active progress event; released immediately on finish/destroy.
                wl.acquire(30L * 60L * 1000L)
            }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                val wl = wifiLock ?: wm.createWifiLock(lockMode, "drawork:LocalRunWifiLock").apply {
                    setReferenceCounted(false)
                }.also { wifiLock = it }
                if (!wl.isHeld) wl.acquire()
            }
        }
    }

    private fun releaseRunLocks() = synchronized(lockGuard) {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
            .onFailure { e -> DraLog.w("LocalRunService", "release wakeLock failed", e) }
        wakeLock = null
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
            .onFailure { e -> DraLog.w("LocalRunService", "release wifiLock failed", e) }
        wifiLock = null
    }

    private fun promoteForegroundSafe(notif: android.app.Notification): Boolean {
        return runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else 0
            ServiceCompat.startForeground(this, DynamicIslandBridge.NOTIF_LIVE_ID, notif, type)
            true
        }.onFailure { e ->
            DraLog.w("LocalRunService", "startForeground failed", e)
        }.getOrDefault(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        val zh = com.dra.app.ui.S.isZh(this)
        if (intent?.action == DynamicIslandBridge.ACTION_STOP_FROM_ISLAND) {
            val stopNotif = DynamicIslandBridge.buildLiveIslandNotification(
                ctx = this,
                title = "Drawork",
                body = if (zh) "正在停止当前任务…" else "Stopping current task…",
                done = 0,
                total = 0,
                sessionId = activeFocusSessionId
            )
            promoteForegroundSafe(stopNotif)
            releaseRunLocks()
            sessionNotices.clear()
            activeFocusSessionId = ""
            DynamicIslandBridge.onStopCallback?.invoke()
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Drawork"
        val body = intent?.getStringExtra(EXTRA_BODY) ?: if (zh) "正在处理本机任务…" else "Running local task…"
        val done = intent?.getIntExtra(EXTRA_DONE, 0) ?: 0
        val total = intent?.getIntExtra(EXTRA_TOTAL, 0) ?: 0
        val ctrl = intent?.getStringExtra(EXTRA_CONTROL_APP)?.takeIf { it.isNotBlank() }
        val badge = intent?.getIntExtra(EXTRA_BADGE, 0) ?: 0
        val sid = intent?.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() } ?: activeFocusSessionId
        val stepsForSid = sessionNotices[sid]?.steps ?: resolveDisplayNotice(sid)?.steps.orEmpty()
        val notif = DynamicIslandBridge.buildLiveIslandNotification(
            ctx = this,
            title = title,
            body = body,
            done = done,
            total = total,
            controllingApp = ctrl,
            badgeCount = badge,
            sessionId = sid,
            steps = stepsForSid
        )
        if (!promoteForegroundSafe(notif)) {
            releaseRunLocks()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        acquireRunLocks()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        sessionNotices.keys.forEach { DynamicIslandBridge.clearStartTime(it) }
        sessionNotices.clear()
        activeFocusSessionId = ""
        releaseRunLocks()
        DynamicIslandBridge.onStopCallback?.invoke()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        releaseRunLocks()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        }
        super.onDestroy()
    }
}

/**
 * BroadcastReceiver for notification "Stop" action so stopping tasks never triggers a
 * background `startForegroundService()` call (which fails on Android 12–15 when FGS quota expires).
 */
class LocalRunStopReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            DynamicIslandBridge.ACTION_DISMISS_LIVE -> {
                val k = intent.getStringExtra("notif_key").orEmpty()
                if (k.isNotBlank()) DynamicIslandBridge.clearStartTime(k)
            }
            DynamicIslandBridge.ACTION_STOP_FROM_ISLAND -> {
                LocalRunService.stop(context)
                DynamicIslandBridge.cancelAllLiveNotifications(context)
                DynamicIslandBridge.onStopCallback?.invoke()
            }
        }
    }
}
