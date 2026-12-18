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

        @Volatile
        private var latestSteps: List<IslandStepSummary> = emptyList()

        @Volatile
        private var latestSessionId: String = ""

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
            latestSteps = steps
            if (sessionId.isNotBlank()) latestSessionId = sessionId
            val i = Intent(ctx, LocalRunService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_BODY, body)
                .putExtra(EXTRA_DONE, done)
                .putExtra(EXTRA_TOTAL, total)
                .putExtra(EXTRA_CONTROL_APP, controllingApp.orEmpty())
                .putExtra(EXTRA_BADGE, badgeCount)
                .putExtra(EXTRA_SESSION_ID, sessionId.ifBlank { latestSessionId })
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
            if (steps.isNotEmpty()) latestSteps = steps
            if (sessionId.isNotBlank()) latestSessionId = sessionId
            if (!DynamicIslandBridge.canPostNotifications(ctx)) return
            runCatching {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = DynamicIslandBridge.buildLiveIslandNotification(
                    ctx = ctx,
                    title = title,
                    body = body,
                    done = done,
                    total = total,
                    controllingApp = controllingApp,
                    badgeCount = badgeCount,
                    sessionId = sessionId.ifBlank { latestSessionId },
                    steps = latestSteps
                )
                nm.notify(DynamicIslandBridge.NOTIF_LIVE_ID, notif)
            }
        }

        fun stop(ctx: Context) {
            latestSteps = emptyList()
            latestSessionId = ""
            activeInstance?.releaseRunLocks()
            runCatching { ctx.stopService(Intent(ctx, LocalRunService::class.java)) }
                .onFailure { e -> DraLog.w("LocalRunService", "stopService failed", e) }
        }

        @Volatile
        private var activeInstance: LocalRunService? = null
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireRunLocks() {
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

    private fun releaseRunLocks() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
            .onFailure { e -> DraLog.w("LocalRunService", "release wakeLock failed", e) }
        wakeLock = null
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
            .onFailure { e -> DraLog.w("LocalRunService", "release wifiLock failed", e) }
        wifiLock = null
    }

    private fun promoteForegroundSafe(notif: android.app.Notification) {
        runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else 0
            ServiceCompat.startForeground(this, DynamicIslandBridge.NOTIF_LIVE_ID, notif, type)
        }.onFailure { e ->
            DraLog.w("LocalRunService", "startForeground failed", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        val zh = com.dra.app.ui.S.isZh(this)
        if (intent?.action == DynamicIslandBridge.ACTION_STOP_FROM_ISLAND) {
            // Android 8+ requires startForeground before stopSelf to avoid ForegroundServiceDidNotStartInTimeException.
            val stopNotif = DynamicIslandBridge.buildLiveIslandNotification(
                ctx = this,
                title = "Drawork",
                body = if (zh) "正在停止当前任务…" else "Stopping current task…",
                done = 0,
                total = 0,
                sessionId = latestSessionId
            )
            promoteForegroundSafe(stopNotif)
            releaseRunLocks()
            DynamicIslandBridge.onStopCallback?.invoke()
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        acquireRunLocks()
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Drawork"
        val body = intent?.getStringExtra(EXTRA_BODY) ?: if (zh) "正在处理本机任务…" else "Running local task…"
        val done = intent?.getIntExtra(EXTRA_DONE, 0) ?: 0
        val total = intent?.getIntExtra(EXTRA_TOTAL, 0) ?: 0
        val ctrl = intent?.getStringExtra(EXTRA_CONTROL_APP)?.takeIf { it.isNotBlank() }
        val badge = intent?.getIntExtra(EXTRA_BADGE, 0) ?: 0
        val sid = intent?.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() } ?: latestSessionId
        val notif = DynamicIslandBridge.buildLiveIslandNotification(
            ctx = this,
            title = title,
            body = body,
            done = done,
            total = total,
            controllingApp = ctrl,
            badgeCount = badge,
            sessionId = sid,
            steps = latestSteps
        )
        promoteForegroundSafe(notif)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        releaseRunLocks()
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
