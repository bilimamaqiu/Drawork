package com.dra.app.harness

import android.content.Context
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
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Minimal edge floating "急停/接管" (Emergency Stop / Takeover) capsule shown via WindowManager
 * whenever cross-app Accessibility automation is actively running.
 * Allows instant 1-tap halt of all AI phone control without colliding with other apps.
 */
object EmergencyStopOverlay {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    @Volatile
    private var rootView: View? = null
    private var labelView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val activeRefs = AtomicInteger(0)
    val emergencyFlag = AtomicBoolean(false)

    @Volatile
    var onEmergencyStop: (() -> Unit)? = null

    fun resetFlag() {
        emergencyFlag.set(false)
    }

    fun isShowing(): Boolean = rootView != null

    fun show(ctx: Context, statusText: String = if (com.dra.app.ui.S.isZh(ctx)) "AI 控机中 · 点此急停" else "AI Controlling · Tap to Stop") {
        val appCtx = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(appCtx)) {
            return
        }
        activeRefs.incrementAndGet()
        mainHandler.post {
            runCatching {
                if (rootView != null) {
                    labelView?.text = statusText
                    return@runCatching
                }
                val manager = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@runCatching
                val density = appCtx.resources.displayMetrics.density
                fun dp(v: Int): Int = (v * density).toInt()

                val pill = object : LinearLayout(appCtx) {
                    override fun performClick(): Boolean {
                        super.performClick()
                        emergencyFlag.set(true)
                        hide(force = true)
                        onEmergencyStop?.invoke()
                        return true
                    }
                }.apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(48)
                    contentDescription = "紧急停止 AI 控机操作"
                    setPadding(dp(14), dp(10), dp(16), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#E6DC2626"))
                        cornerRadius = dp(99).toFloat()
                        setStroke(dp(1), Color.parseColor("#80FFFFFF"))
                    }
                    elevation = dp(8).toFloat()
                }

                val dot = View(appCtx).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                        marginEnd = dp(7)
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.WHITE)
                    }
                }
                val tv = TextView(appCtx).apply {
                    text = statusText
                    setTextColor(Color.WHITE)
                    textSize = 12.5f
                    paint.isFakeBoldText = true
                }
                pill.addView(dot)
                pill.addView(tv)

                val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    x = dp(10)
                    y = dp(240)
                }

                var downY = 0f
                var startY = 0
                var moved = false
                pill.setOnTouchListener { _, ev ->
                    when (ev.action) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = ev.rawY
                            startY = params.y
                            moved = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dy = (ev.rawY - downY).toInt()
                            if (abs(dy) > dp(6)) moved = true
                            params.y = (startY + dy).coerceIn(dp(60), appCtx.resources.displayMetrics.heightPixels - dp(120))
                            runCatching { manager.updateViewLayout(pill, params) }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!moved) {
                                pill.performClick()
                            }
                            true
                        }
                        else -> false
                    }
                }

                manager.addView(pill, params)
                wm = manager
                rootView = pill
                labelView = tv
                layoutParams = params
            }
        }
    }

    fun hide(force: Boolean = false) {
        if (force) {
            activeRefs.set(0)
        } else {
            val left = activeRefs.decrementAndGet()
            if (left > 0) return
            if (left < 0) activeRefs.set(0)
        }
        mainHandler.post {
            runCatching {
                val v = rootView ?: return@runCatching
                wm?.removeViewImmediate(v)
            }
            rootView = null
            labelView = null
            layoutParams = null
        }
    }
}
