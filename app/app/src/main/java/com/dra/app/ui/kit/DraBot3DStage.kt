package com.dra.app.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * True real-time 360-degree transparent WebGL Three.js stage for Drawork's official
 * Matte Ceramic Desk Lantern-Bot ("哑光陶瓷小灯灵").
 *
 * - Zero card box or opaque frame: floats cleanly over Porcelain Light and Obsidian Dark themes.
 * - Full drag-to-orbit with inertia + pinch-to-zoom (in `stage` mode) + blinking/waving/ribbon physics.
 * - Live device tilt parallax via `TYPE_GRAVITY` / `TYPE_ACCELEROMETER` throttled to ~20Hz.
 * - Graceful fallback to [DraworkLanternBot3D] WebP studio tiles if a custom photo/mascot is active
 *   or if WebView/WebGL fails to boot on older hardware.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun DraBot3DWebStage(
    mood: String = "idle",
    size: Dp = 112.dp,
    mode: String = "hero", // "badge" | "hero" | "stage"
    autoSpin: Boolean = false,
    active: Boolean = true,
    customMascotDir: String = "",
    customPhotoPath: String = "",
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val hasCustomAsset = customMascotDir.isNotBlank() || customPhotoPath.isNotBlank()
    var webFailed by remember { mutableStateOf(false) }
    if (hasCustomAsset || webFailed) {
        Box(
            modifier = modifier
                .size(size)
                .clickable(enabled = onTap != null) { onTap?.invoke() },
            contentAlignment = Alignment.Center
        ) {
            DraworkLanternBot3D(
                mood = mood,
                size = size,
                customMascotDir = customMascotDir,
                customPhotoPath = customPhotoPath,
                showShadow = mode != "badge"
            )
        }
        return
    }

    val isDark = skin.dark
    val latestOnTap by rememberUpdatedState(onTap)
    val latestMood by rememberUpdatedState(mood)
    val latestMode by rememberUpdatedState(mode)
    val latestDark by rememberUpdatedState(isDark)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }
    var liveBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    val decodeExec = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }

    val initUrl = remember {
        val m = latestMood.ifBlank { "idle" }
        val dk = if (latestDark) "1" else "0"
        val sp = if (autoSpin) "1" else "0"
        "file:///android_asset/mascot/lantern_bot_3d.html?mood=$m&dark=$dk&mode=$latestMode&autospin=$sp"
    }

    // Push live mood/theme/mode changes into running Three.js scene without reloading WebGL.
    LaunchedEffect(pageLoaded, mood, isDark, mode) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageLoaded) return@LaunchedEffect
        val safeMood = mood.replace("'", "").ifBlank { "idle" }
        val safeMode = mode.replace("'", "").ifBlank { "hero" }
        wv.evaluateJavascript(
            "window.setMood && window.setMood('$safeMood'); window.setTheme && window.setTheme($isDark); window.setMode && window.setMode('$safeMode');",
            null
        )
    }

    // Pause/resume WebGL animation when overlaid, hidden, or app is backgrounded so GPU/battery stay cool.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var lifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            lifecycleResumed = when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP,
                androidx.lifecycle.Lifecycle.Event.ON_DESTROY -> false
                else -> lifecycleResumed
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val effectivelyActive = active && lifecycleResumed
    LaunchedEffect(effectivelyActive, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (effectivelyActive) {
            runCatching { wv.onResume() }
            runCatching { wv.resumeTimers() }
        } else {
            runCatching { wv.onPause() }
        }
    }

    // Device tilt gyroscope/gravity parallax (~20Hz throttle).
    DisposableEffect(effectivelyActive, pageLoaded, webViewRef) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var lastEmitAt = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val e = event ?: return
                val now = System.currentTimeMillis()
                if (now - lastEmitAt < 50L) return
                lastEmitAt = now
                val wv = webViewRef ?: return
                if (!pageLoaded || !effectivelyActive) return
                // Map lateral/vertical gravity (-9.8..9.8) gently into (-1..1) gaze/head tilt
                val gx = (-e.values[0] / 6.5f).coerceIn(-1f, 1f)
                val gy = ((e.values[1] - 6.0f) / 6.5f).coerceIn(-1f, 1f)
                val js = String.format(java.util.Locale.US, "window.setDeviceTilt && window.setDeviceTilt(%.3f,%.3f);", gx, gy)
                wv.post { runCatching { wv.evaluateJavascript(js, null) } }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (effectivelyActive && sensor != null) {
            runCatching { sm?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME) }
        }
        onDispose {
            runCatching { sm?.unregisterListener(listener) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            decodeExec.shutdownNow()
            webViewRef?.let { wv ->
                runCatching { wv.removeJavascriptInterface("DraBotBridge") }
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
            }
            webViewRef = null
        }
    }

    val boxMod = if (mode == "stage") modifier.fillMaxSize() else modifier.size(size)
    val densityPx = LocalDensity.current.density
    val renderPx = remember(size, mode, densityPx) {
        val safeDensity = densityPx.coerceAtLeast(1f)
        when (mode) {
            // Keep stage near 960–1080px, hero/badge supersampled for razor-sharp high-DPI rendering.
            "stage" -> maxOf(360f, 1020f / safeDensity).coerceAtMost(480f).dp
            "hero" -> maxOf(size.value * 1.5f, 480f / safeDensity).coerceAtMost(320f).dp
            else -> maxOf(size.value * 1.5f, 256f / safeDensity).coerceAtMost(216f).dp
        }
    }
    Box(
        modifier = boxMod.clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        // Headless-composited Three.js WebGL engine (touches explicitly pass through to Compose gesture overlay!)
        // Use requiredSize so parent slot constraints never clamp the backing WebView viewport below HD density.
        AndroidView(
            modifier = Modifier.requiredSize(renderPx).alpha(0.01f),
            factory = { context ->
                runCatching {
                    object : WebView(context) {
                        override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean = false
                    }.apply {
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false
                        overScrollMode = android.view.View.OVER_SCROLL_NEVER
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = false
                        settings.allowFileAccess = true
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.useWideViewPort = false
                        val decoding = java.util.concurrent.atomic.AtomicBoolean(false)
                        val lastEmitAt = java.util.concurrent.atomic.AtomicLong(0L)
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onBotTap() {
                                post { latestOnTap?.invoke() }
                            }
                            @JavascriptInterface
                            fun onFrame(dataUrl: String?) {
                                if (dataUrl.isNullOrBlank() || !dataUrl.startsWith("data:image/")) return
                                val nowMs = System.currentTimeMillis()
                                // Cap 3D frame decode to ~30 fps for fluid HD animation without excess churn.
                                if (nowMs - lastEmitAt.get() < 32L) return
                                if (!decoding.compareAndSet(false, true)) return
                                lastEmitAt.set(nowMs)
                                val submitted = runCatching {
                                    decodeExec.execute {
                                        try {
                                            val comma = dataUrl.indexOf(',')
                                            if (comma > 0) {
                                                val raw = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
                                                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size)
                                                if (bmp != null) {
                                                    val img = bmp.asImageBitmap()
                                                    post {
                                                        val prev = liveBitmap
                                                        liveBitmap = img
                                                        if (prev != null && prev !== img) {
                                                            // Release previous frame buffer promptly after RenderThread finishes drawing.
                                                            postDelayed({
                                                                runCatching {
                                                                    if (liveBitmap !== prev) prev.asAndroidBitmap().recycle()
                                                                }
                                                            }, 160L)
                                                        }
                                                    }
                                                }
                                            }
                                        } catch (_: Throwable) {
                                        } finally {
                                            decoding.set(false)
                                        }
                                    }
                                }.isSuccess
                                if (!submitted) decoding.set(false)
                            }
                        }, "DraBotBridge")
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(cm: android.webkit.ConsoleMessage?): Boolean {
                                val msg = cm?.message().orEmpty()
                                android.util.Log.w("DraBot3D", "${cm?.messageLevel()}: $msg")
                                if (msg.contains("THREE_MISSING") || msg.contains("WEBGL_FAIL")) {
                                    post { webFailed = true }
                                }
                                return true
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                                webFailed = true
                                return true
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                pageLoaded = true
                                view?.postDelayed({
                                    view.evaluateJavascript("window.__draBotDiag ? window.__draBotDiag() : 'NO_DIAG'") { res ->
                                        android.util.Log.i("DraBot3D", "diag=$res url=$url")
                                        if (res == null || res == "null" || res.contains("NO_DIAG")) {
                                            webFailed = true
                                        }
                                    }
                                }, 1200L)
                            }
                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) webFailed = true
                            }
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString().orEmpty()
                                return !target.startsWith("file:///android_asset/mascot/")
                            }
                        }
                        loadUrl(initUrl)
                        webViewRef = this
                    }
                }.getOrElse {
                    webFailed = true
                    android.view.View(context)
                }
            }
        )

        // Guaranteed true-alpha native Jetpack Compose display layer!
        val frame = liveBitmap
        if (frame != null) {
            Image(
                bitmap = frame,
                contentDescription = "Drawork 3D Companion",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High
            )
        } else {
            DraworkLanternBot3D(
                mood = mood,
                size = if (mode == "stage") 180.dp else size * 0.72f,
                showShadow = false
            )
        }

        // Single unified Compose gesture overlay: tap opens Stage / bounces, drag orbits 360°, pinch zooms (`stage`)!
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(mode) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTime = System.currentTimeMillis()
                        var totalMove = 0f
                        var dragged = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.any { it.pressed }
                            if (!pressed) break
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            totalMove += pan.getDistance()
                            if (totalMove > slop || (mode == "stage" && event.changes.size >= 2 && kotlin.math.abs(zoom - 1f) > 0.01f)) {
                                dragged = true
                                event.changes.forEach { it.consume() }
                                val wv = webViewRef ?: continue
                                val dx = pan.x / densityPx
                                val dy = pan.y / densityPx
                                val js = if (mode == "stage" && event.changes.size >= 2 && kotlin.math.abs(zoom - 1f) > 0.005f) {
                                    String.format(java.util.Locale.US, "window.orbitBy && window.orbitBy(%.2f,%.2f); window.zoomBy && window.zoomBy(%.3f);", dx, dy, zoom)
                                } else {
                                    String.format(java.util.Locale.US, "window.orbitBy && window.orbitBy(%.2f,%.2f);", dx, dy)
                                }
                                wv.post { runCatching { wv.evaluateJavascript(js, null) } }
                            }
                        }
                        if (!dragged && (System.currentTimeMillis() - downTime) < 350L) {
                            android.util.Log.i("DraBot3D", "unified onTap mode=$mode")
                            webViewRef?.evaluateJavascript("window.triggerTap && window.triggerTap();", null)
                            latestOnTap?.invoke()
                        }
                    }
                }
        )
    }
}

/**
 * Full-screen immersive 3D Companion Stage overlay:
 * - Drag anywhere for 360-degree inertia orbit, pinch to zoom up close.
 * - Live switcher pills to inspect all 8 3D poses & props (`idle / thinking / sentinel / coding / notif / web / happy / sleepy`).
 * - Quick shortcut to open the AI 3D Avatar Studio.
 */
@Composable
fun DraBotFullScreenStage(
    visible: Boolean,
    assistantName: String,
    initialMood: String,
    zh: Boolean,
    customMascotDir: String = "",
    customPhotoPath: String = "",
    onOpenStudio: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    var selectedMood by remember(visible, initialMood) {
        mutableStateOf(
            when (initialMood.lowercase()) {
                "alert" -> "sentinel"
                "file" -> "coding"
                "reading" -> "notif"
                "inspecting" -> "web"
                "busy" -> "thinking"
                else -> initialMood.lowercase().ifBlank { "idle" }
            }
        )
    }
    var phraseTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(visible) {
        if (visible) {
            while (true) {
                delay(5200L)
                phraseTick++
            }
        }
    }

    BackHandler(enabled = visible) { onDismiss() }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.86f, stiffness = 320f), initialScale = 0.96f),
        exit = fadeOut(tween(180)) + scaleOut(tween(160), targetScale = 0.96f)
    ) {
        val bgGradient = if (skin.dark) {
            Brush.verticalGradient(listOf(Color(0xFF0A0D12), Color(0xFF131822), Color(0xFF0A0D12)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFFF3F6F9), Color(0xFFE7EDF2), Color(0xFFF2F5F8)))
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgGradient)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Live full-screen 360-degree Three.js stage behind subtle floating controls
            DraBot3DWebStage(
                mood = selectedMood,
                size = 360.dp,
                mode = "stage",
                autoSpin = false,
                active = visible,
                customMascotDir = customMascotDir,
                customPhotoPath = customPhotoPath,
                modifier = Modifier.fillMaxSize().padding(top = 56.dp, bottom = 152.dp)
            )

            // Top chrome bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp).pressDetent(targetScale = 0.92f),
                    shape = CircleShape,
                    color = skin.surfaceSolid.copy(alpha = 0.86f),
                    border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Lu.X, contentDescription = "Close", tint = skin.ink, modifier = Modifier.size(18.dp))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Txt(assistantName, style = T.h2.copy(fontSize = 16.5.sp, fontWeight = FontWeight.ExtraBold), color = skin.ink)
                    Txt(if (zh) "拖动 360° 旋转 · 双指缩放" else "Drag 360° · Pinch to zoom", style = T.nano, color = skin.sub)
                }
                Surface(
                    onClick = {
                        onDismiss()
                        onOpenStudio()
                    },
                    modifier = Modifier.height(38.dp).pressDetent(targetScale = 0.93f),
                    shape = RoundedCornerShape(99.dp),
                    color = skin.surfaceSolid.copy(alpha = 0.86f),
                    border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Lu.Sparkles, contentDescription = null, tint = skin.ink, modifier = Modifier.size(13.dp))
                        Txt(if (zh) "换形象" else "Studio", style = T.nano.copy(fontWeight = FontWeight.SemiBold), color = skin.ink)
                    }
                }
            }

            // Bottom floating mood & caption dock
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val caption = remember(selectedMood, phraseTick, zh) {
                    if (selectedMood == "idle") DrulePlayfulCopy.pickIdlePhrase(zh, phraseTick)
                    else DrulePlayfulCopy.pickWorkingPhrase(zh, selectedMood, phraseTick)
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = skin.surfaceSolid.copy(alpha = 0.78f),
                    border = BorderStroke(0.75.dp, skin.hair)
                ) {
                    AnimatedContent(
                        targetState = caption,
                        transitionSpec = { fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(80)) },
                        label = "stage_caption"
                    ) { txt ->
                        Txt(
                            value = txt,
                            style = T.micro.copy(fontWeight = FontWeight.Medium),
                            color = skin.sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                val moodOptions = if (zh) {
                    listOf(
                        "idle" to "招手", "thinking" to "琢磨", "coding" to "写码", "notif" to "看信",
                        "web" to "查资料", "sentinel" to "守卫", "happy" to "开心", "sleepy" to "小憩"
                    )
                } else {
                    listOf(
                        "idle" to "Wave", "thinking" to "Think", "coding" to "Code", "notif" to "Mail",
                        "web" to "Browse", "sentinel" to "Guard", "happy" to "Happy", "sleepy" to "Rest"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    moodOptions.forEach { (id, label) ->
                        val sel = selectedMood == id
                        Surface(
                            onClick = { selectedMood = id; phraseTick++ },
                            shape = RoundedCornerShape(99.dp),
                            color = if (sel) skin.btn else skin.surfaceSolid.copy(alpha = 0.85f),
                            border = BorderStroke(0.75.dp, if (sel) skin.btn else skin.hair)
                        ) {
                            Txt(
                                value = label,
                                style = T.nano.copy(fontSize = 11.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium),
                                color = if (sel) skin.on else skin.ink,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared global auto-scroll controller for chat feeds (`Thread`, `GroupChatScreen`, `DruleScreen`).
 *
 * Rules:
 * - Soft keyboard opening (`imeBottom` increases > 0) ALWAYS enables `autoFollow` & pulls feed to bottom.
 * - Sending a message (`sendTrigger` increments) ALWAYS enables `autoFollow` & pulls feed to bottom.
 * - Streaming / incoming updates follow ONLY while `autoFollow && !userDragging`.
 * - Scrolling up to read history pauses auto-follow immediately and reveals [ScrollToBottomPill].
 */
@Composable
fun rememberDraChatFollowState(
    listState: LazyListState,
    sessionKey: String,
    followTrigger: Any?,
    sendTrigger: Int,
    onProgrammaticScrollChange: ((Boolean) -> Unit)? = null
): Pair<Boolean, () -> Unit> {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    var prevImeBottom by remember(sessionKey) { mutableIntStateOf(imeBottom) }
    var autoFollow by remember(sessionKey) { mutableStateOf(true) }
    var userDragging by remember(sessionKey) { mutableStateOf(false) }
    var programmatic by remember(sessionKey) { mutableStateOf(false) }
    var jumpNonce by remember(sessionKey) { mutableIntStateOf(0) }

    LaunchedEffect(listState, sessionKey) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    userDragging = true
                    autoFollow = false
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    userDragging = false
                    if (!listState.canScrollForward) autoFollow = true
                }
            }
        }
    }

    LaunchedEffect(listState, sessionKey) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .distinctUntilChanged()
            .collect { (scrolling, canFwd) ->
                if (!programmatic && !userDragging) {
                    if (scrolling && canFwd) autoFollow = false
                    else if (!scrolling && !canFwd) autoFollow = true
                }
            }
    }

    // Soft keyboard slide-up: pull latest message right above keyboard globally!
    LaunchedEffect(imeBottom, sessionKey) {
        val growing = imeBottom > prevImeBottom && imeBottom > 0
        prevImeBottom = imeBottom
        if (growing) {
            autoFollow = true
            val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            if (listState.layoutInfo.totalItemsCount > 0) {
                programmatic = true
                onProgrammaticScrollChange?.invoke(true)
                try {
                    delay(48)
                    runCatching { listState.scrollToItem(target) }
                } finally {
                    programmatic = false
                    onProgrammaticScrollChange?.invoke(false)
                }
            }
        }
    }

    // Explicit send / manual jump button
    LaunchedEffect(sendTrigger, jumpNonce, sessionKey) {
        if (sendTrigger == 0 && jumpNonce == 0) return@LaunchedEffect
        autoFollow = true
        val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
        if (listState.layoutInfo.totalItemsCount > 0) {
            programmatic = true
            onProgrammaticScrollChange?.invoke(true)
            try {
                delay(24)
                runCatching { listState.animateScrollToItem(target) }
            } finally {
                programmatic = false
                onProgrammaticScrollChange?.invoke(false)
            }
        }
    }

    // Stream / message growth follow ONLY when `followTrigger` itself changes (never yanks user away from history,
    // and never fires a duplicate snap-back when `autoFollow` toggles back to true!).
    LaunchedEffect(sessionKey, followTrigger) {
        if (!autoFollow || userDragging || listState.isScrollInProgress) return@LaunchedEffect
        val total = listState.layoutInfo.totalItemsCount
        if (total <= 0) return@LaunchedEffect
        delay(32)
        if (autoFollow && !userDragging && !listState.isScrollInProgress) {
            programmatic = true
            onProgrammaticScrollChange?.invoke(true)
            try {
                runCatching { listState.scrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
            } finally {
                programmatic = false
                onProgrammaticScrollChange?.invoke(false)
            }
        }
    }

    val showPill by remember(listState, autoFollow) {
        derivedStateOf { !autoFollow && listState.canScrollForward && listState.layoutInfo.totalItemsCount > 2 }
    }
    return showPill to { jumpNonce++ }
}

/** Floating glass "Back to latest" pill shared across all chat screens (pure SVG icon!). */
@Composable
fun ScrollToBottomPill(
    visible: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = 0.88f, animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)),
        exit = fadeOut() + scaleOut(targetScale = 0.88f)
    ) {
        Surface(
            modifier = Modifier
                .pressDetent(targetScale = 0.94f, haptic = true)
                .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(99.dp), ambientColor = skin.shadowTint)
                .clip(RoundedCornerShape(99.dp))
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(99.dp),
            color = skin.btn,
            border = BorderStroke(0.75.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Lu.ChevronDown, contentDescription = null, tint = skin.on, modifier = Modifier.size(13.dp))
                Txt(value = label, style = T.microBold, color = skin.on)
            }
        }
    }
}
