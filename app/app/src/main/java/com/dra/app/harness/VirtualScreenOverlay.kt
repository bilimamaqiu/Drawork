package com.dra.app.harness

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Compact draggable floating preview window for Tier 2 VirtualDisplay execution.
 * Renders the live background virtual-screen Bitmap thumbnail alongside Pause, Stop, and Takeover buttons.
 */
object VirtualScreenOverlay {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null

    @Volatile
    private var rootView: View? = null
    private var titleView: TextView? = null
    private var pauseBtn: TextView? = null
    private var previewImage: ImageView? = null
    private var currentPreviewBitmap: Bitmap? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    val pausedFlag = AtomicBoolean(false)
    val stoppedFlag = AtomicBoolean(false)
    val handoffRequestedFlag = AtomicBoolean(false)

    @Volatile
    var onPauseToggle: ((Boolean) -> Unit)? = null

    @Volatile
    var onStop: (() -> Unit)? = null

    @Volatile
    var onHandoff: (() -> Unit)? = null

    fun resetSessionFlags() {
        pausedFlag.set(false)
        stoppedFlag.set(false)
        handoffRequestedFlag.set(false)
    }

    fun isShowing(): Boolean = rootView != null

    fun show(ctx: Context, title: String, initialFrame: Bitmap? = null) {
        val appCtx = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(appCtx)) {
            runCatching { if (initialFrame != null && !initialFrame.isRecycled) initialFrame.recycle() }
            return
        }
        mainHandler.post {
            runCatching {
                if (rootView != null) {
                    titleView?.text = title
                    if (initialFrame != null) {
                        val prev = currentPreviewBitmap
                        currentPreviewBitmap = initialFrame
                        previewImage?.setImageBitmap(initialFrame)
                        if (prev != null && prev !== initialFrame && !prev.isRecycled) runCatching { prev.recycle() }
                    }
                    return@runCatching
                }
                val manager = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@runCatching
                val density = appCtx.resources.displayMetrics.density
                fun dp(v: Int): Int = (v * density).toInt()

                val card = LinearLayout(appCtx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#F018181B"))
                        cornerRadius = dp(14).toFloat()
                        setStroke(dp(1), Color.parseColor("#66FFFFFF"))
                    }
                    elevation = dp(10).toFloat()
                }

                val tvTitle = TextView(appCtx).apply {
                    text = title
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    maxLines = 1
                }
                titleView = tvTitle
                card.addView(tvTitle)

                val img = ImageView(appCtx).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(132), dp(220)).apply {
                        topMargin = dp(6)
                        bottomMargin = dp(6)
                    }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(Color.parseColor("#FF27272A"))
                    if (initialFrame != null) {
                        val prev = currentPreviewBitmap
                        currentPreviewBitmap = initialFrame
                        setImageBitmap(initialFrame)
                        if (prev != null && prev !== initialFrame && !prev.isRecycled) runCatching { prev.recycle() }
                    }
                }
                previewImage = img
                card.addView(img)

                fun actionPill(label: String, bgHex: String, onTap: () -> Unit): TextView = TextView(appCtx).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(5), dp(6), dp(5))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(bgHex))
                        cornerRadius = dp(8).toFloat()
                    }
                    setOnClickListener { onTap() }
                }

                val zh = com.dra.app.ui.S.isZh(appCtx)
                val controls = LinearLayout(appCtx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val btnPause = actionPill(if (pausedFlag.get()) (if (zh) "继续" else "Resume") else (if (zh) "暂停" else "Pause"), "#FF3F3F46") {
                    val next = !pausedFlag.get()
                    pausedFlag.set(next)
                    pauseBtn?.text = if (next) (if (zh) "继续" else "Resume") else (if (zh) "暂停" else "Pause")
                    onPauseToggle?.invoke(next)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(4)
                    }
                }
                pauseBtn = btnPause

                val btnHandoff = actionPill(if (zh) "接管" else "Takeover", "#FFD97706") {
                    handoffRequestedFlag.set(true)
                    onHandoff?.invoke()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(4)
                    }
                }

                val btnStop = actionPill(if (zh) "停止" else "Stop", "#FFDC2626") {
                    stoppedFlag.set(true)
                    hide()
                    onStop?.invoke()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                controls.addView(btnPause)
                controls.addView(btnHandoff)
                controls.addView(btnStop)
                card.addView(controls)

                val lpType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    lpType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    x = dp(12)
                    y = dp(110)
                }

                var downRawX = 0f
                var downRawY = 0f
                var origX = lp.x
                var origY = lp.y
                var dragged = false
                card.setOnTouchListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downRawX = ev.rawX; downRawY = ev.rawY
                            origX = lp.x; origY = lp.y; dragged = false
                            false
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = ev.rawX - downRawX
                            val dy = ev.rawY - downRawY
                            if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                                dragged = true
                                lp.x = (origX - dx.toInt()).coerceAtLeast(0)
                                lp.y = (origY + dy.toInt()).coerceAtLeast(dp(40))
                                runCatching { wm?.updateViewLayout(card, lp) }
                            }
                            dragged
                        }
                        else -> dragged
                    }
                }

                manager.addView(card, lp)
                wm = manager
                rootView = card
                layoutParams = lp
            }
        }
    }

    fun updateFrame(frame: Bitmap, statusTitle: String? = null) {
        mainHandler.post {
            runCatching {
                val img = previewImage
                if (img == null) {
                    if (!frame.isRecycled) runCatching { frame.recycle() }
                    return@runCatching
                }
                val prev = currentPreviewBitmap
                currentPreviewBitmap = frame
                img.setImageBitmap(frame)
                if (prev != null && prev !== frame && !prev.isRecycled) runCatching { prev.recycle() }
                if (!statusTitle.isNullOrBlank()) titleView?.text = statusTitle
            }
        }
    }

    fun hide() {
        mainHandler.post {
            runCatching {
                val v = rootView
                if (v != null) wm?.removeViewImmediate(v)
                rootView = null
                titleView = null
                pauseBtn = null
                previewImage?.setImageDrawable(null)
                previewImage = null
                currentPreviewBitmap?.let { bmp -> if (!bmp.isRecycled) runCatching { bmp.recycle() } }
                currentPreviewBitmap = null
                layoutParams = null
            }
        }
    }
}
