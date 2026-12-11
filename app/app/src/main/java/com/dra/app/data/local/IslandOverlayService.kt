package com.dra.app.data.local

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Retired floating overlay banner service kept only as a safe clean-up stub.
 * Drawork now dispatches Live Island / Dynamic Island progress exclusively through native OS
 * system channels (Android 16 Promoted Ongoing ProgressStyle, HyperOS Focus Notification,
 * ColorOS FluidCloud, OriginOS Atomic Island, HarmonyOS/MagicOS Live Window, OneUI Now Bar).
 */
class IslandOverlayService : Service() {

    companion object {
        const val ACTION_SHOW = "com.dra.app.ISLAND_SHOW"
        const val ACTION_HIDE = "com.dra.app.ISLAND_HIDE"

        @Suppress("UNUSED_PARAMETER")
        fun show(ctx: Context, label: String, badge: String = "") {
            // Do NOT render a custom fake floating window ("弹幕"); system OS islands handle display natively.
        }

        fun hide(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, IslandOverlayService::class.java)) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf()
        return START_NOT_STICKY
    }
}
