package com.dra.app.ui.kit

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dra.app.DraApp
import com.dra.app.harness.HarnessCore
import com.dra.app.harness.JsonCodec
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.tr
import com.dra.app.vm.*
import kotlin.math.hypot
import kotlin.math.roundToInt

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FloatingMiniBrowserOverlay(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    if (!st.miniBrowserOpen) return

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var showConsole by remember { mutableStateOf(false) }
    var urlInput by remember(st.miniBrowserTarget, st.miniBrowserNonce) { mutableStateOf(st.miniBrowserTarget) }
    var activeTarget by remember(st.miniBrowserTarget, st.miniBrowserNonce) { mutableStateOf(st.miniBrowserTarget) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var pageTitle by remember(st.miniBrowserTarget) { mutableStateOf(st.miniBrowserTitle.ifBlank { "Browser" }) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var popupUrl by remember(st.miniBrowserTarget, st.miniBrowserNonce) { mutableStateOf<String?>(null) }
    var popupCurrentUrl by remember { mutableStateOf("") }
    val pendingChildWebViews = remember { mutableListOf<WebView>() }
    val consoleLogs = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            pendingChildWebViews.toList().forEach { cw ->
                runCatching { cw.stopLoading(); cw.destroy() }
            }
            pendingChildWebViews.clear()
        }
    }

    // Mode: "browse" | "click" | "box"
    var interactMode by remember { mutableStateOf("browse") }
    val latestInteractMode by rememberUpdatedState(interactMode)
    var picked by remember { mutableStateOf<MiniPickedPayload?>(null) }
    var confirmedBox by remember { mutableStateOf<NormalizedBox?>(null) }
    var activeDragBox by remember { mutableStateOf<NormalizedBox?>(null) }
    var editorTab by remember { mutableStateOf("ai") } // "direct" | "ai"
    var editTextVal by remember { mutableStateOf("") }
    var editColorHex by remember { mutableStateOf("") }
    var editBgHex by remember { mutableStateOf("") }
    var editFontPx by remember { mutableIntStateOf(14) }
    var editHidden by remember { mutableStateOf(false) }
    var aiInstruction by remember { mutableStateOf("") }
    var pendingRestoreScrollY by remember { mutableIntStateOf(0) }
    var pendingPulseOnReload by remember { mutableStateOf(false) }
    val latestHighlightSelector by rememberUpdatedState(st.miniBrowserHighlightSelector)

    val liveEditSid = st.miniBrowserLiveSessionId.ifBlank { st.currentSessionId }
    val liveEditState = if (liveEditSid.isNotBlank()) st.liveOf(liveEditSid) else null
    val aiEditingNow = st.miniBrowserLiveEditActive && liveEditState?.running == true
    val canUndoLocal = remember(activeTarget, st.miniBrowserUndoVersion) {
        st.canUndoMiniBrowserEdit(activeTarget)
    }

    LaunchedEffect(st.miniBrowserHotReloadNonce) {
        if (st.miniBrowserHotReloadNonce <= 0) return@LaunchedEffect
        val wv = webViewRef
        pendingPulseOnReload = true
        if (wv != null) {
            wv.evaluateJavascript("Math.round(window.scrollY || document.documentElement.scrollTop || 0)") { raw ->
                val y = raw?.trim()?.trim('"')?.toIntOrNull() ?: 0
                mainHandler.post {
                    pendingRestoreScrollY = y
                    reloadNonce++
                }
            }
        } else {
            reloadNonce++
        }
    }

    fun applyPickedPayload(p: MiniPickedPayload) {
        picked = p
        editTextVal = p.originalText
        editColorHex = ""
        editBgHex = ""
        editFontPx = p.fontSizePx
        editHidden = p.hidden
        editorTab = if (p.kind == "element") "direct" else "ai"
        st.previewPickedElement = "${p.selector}: ${p.originalText.take(60)}"
    }

    LaunchedEffect(interactMode, activeTarget, reloadNonce) {
        if (interactMode != "box") {
            confirmedBox = null
            activeDragBox = null
        }
    }

    val cfg = LocalConfiguration.current
    val density = LocalDensity.current
    var liveWidthFrac by remember(st.miniBrowserWidthFrac) { mutableFloatStateOf(st.miniBrowserWidthFrac) }
    var liveHeightDp by remember(st.miniBrowserHeightDp) { mutableFloatStateOf(st.miniBrowserHeightDp) }
    var isDraggingSize by remember { mutableStateOf(false) }

    val maxH = (cfg.screenHeightDp * 0.86f).coerceAtLeast(320f)
    val winWidthDp by animateDpAsState(
        targetValue = (cfg.screenWidthDp * liveWidthFrac.coerceIn(0.55f, 1.0f)).dp,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = if (isDraggingSize) Spring.StiffnessHigh else Spring.StiffnessMediumLow),
        label = "mini_browser_w"
    )
    val winHeightDp by animateDpAsState(
        targetValue = liveHeightDp.coerceIn(240f, maxH).dp,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = if (isDraggingSize) Spring.StiffnessHigh else Spring.StiffnessMediumLow),
        label = "mini_browser_h"
    )

    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val maxDragX = with(density) { 120.dp.toPx() }
    val maxDragY = with(density) { 260.dp.toPx() }

    LaunchedEffect(interactMode, webViewRef, reloadNonce) {
        val wv = webViewRef ?: return@LaunchedEffect
        wv.evaluateJavascript(DRA_INSPECTOR_JS, null)
        wv.evaluateJavascript("window.__draSetMode && window.__draSetMode(${JsonCodec.write(interactMode)}, ${JsonCodec.write(if (zh) "zh" else "en")});", null)
    }

    BackHandler(enabled = !st.miniBrowserMinimized) {
        when {
            !popupUrl.isNullOrBlank() -> {
                popupUrl = null
                st.recheckHeadlessAuthNow()
            }
            picked != null -> {
                picked = null
                confirmedBox = null
                webViewRef?.evaluateJavascript("window.__draClearSelection && window.__draClearSelection();", null)
            }
            else -> st.miniBrowserMinimized = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Keep WebView mounted & live in composition even when minimized so FloatingBrowserBridge DOM tasks never break!
        val windowContainerModifier = if (st.miniBrowserMinimized) {
            Modifier
                .align(Alignment.TopStart)
                .size(1.dp)
                .alpha(0f)
        } else {
            Modifier
                .align(Alignment.Center)
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .width(winWidthDp)
                .height(winHeightDp)
                .padding(horizontal = if (liveWidthFrac >= 0.99f) 4.dp else 0.dp)
        }

        Box(modifier = windowContainerModifier) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(20.dp),
                color = skin.paper,
                border = BorderStroke(1.1.dp, skin.hair2),
                shadowElevation = if (st.miniBrowserMinimized) 0.dp else 14.dp
            ) {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        // Draggable title bar + size presets + mode switch
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.band)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        offsetX = (offsetX + dragAmount.x).coerceIn(-maxDragX, maxDragX)
                                        offsetY = (offsetY + dragAmount.y).coerceIn(-maxDragY, maxDragY)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Lu.Globe, contentDescription = null, tint = skin.bandInk, modifier = Modifier.size(14.dp))
                            Txt(
                                value = pageTitle.ifBlank { if (zh) "调试小窗" else "Mini Browser" },
                                style = T.capBold,
                                color = skin.bandInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            MiniHeaderBtn(
                                label = if (zh) "小" else "S",
                                active = st.miniBrowserPreset == "compact",
                                onClick = {
                                    offsetX = 0f; offsetY = 0f
                                    st.setMiniBrowserSizePreset("compact")
                                }
                            )
                            MiniHeaderBtn(
                                label = if (zh) "中" else "M",
                                active = st.miniBrowserPreset == "medium",
                                onClick = {
                                    offsetX = 0f; offsetY = 0f
                                    st.setMiniBrowserSizePreset("medium")
                                }
                            )
                            MiniHeaderBtn(
                                label = if (zh) "大" else "L",
                                active = st.miniBrowserPreset == "large",
                                onClick = {
                                    offsetX = 0f; offsetY = 0f
                                    st.setMiniBrowserSizePreset("large")
                                }
                            )
                            MiniHeaderBtn(
                                label = if (zh) "全" else "Full",
                                active = st.miniBrowserPreset == "full",
                                onClick = {
                                    offsetX = 0f; offsetY = 0f
                                    st.setMiniBrowserSizePreset("full")
                                }
                            )
                            Icon(
                                imageVector = Lu.ChevronDown,
                                contentDescription = "Minimize",
                                tint = skin.bandInk,
                                modifier = Modifier
                                    .size(17.dp)
                                    .clickable { st.miniBrowserMinimized = true }
                            )
                            Icon(
                                imageVector = Lu.X,
                                contentDescription = "Close",
                                tint = skin.bandInk,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { st.closeMiniBrowser() }
                            )
                        }

                        MiniBrowserAddressAndModeBars(
                            zh = zh,
                            urlInput = urlInput,
                            onUrlInputChange = { urlInput = it },
                            activeTarget = activeTarget,
                            webViewRef = webViewRef,
                            onNavigate = { tgt ->
                                val same = tgt == activeTarget
                                activeTarget = tgt
                                st.miniBrowserTarget = tgt
                                if (same) reloadNonce++
                            },
                            onReload = { reloadNonce++ },
                            onPopout = { st.launchSystemSmallBrowser(activeTarget) },
                            onOpenInBrowser = { st.openInUserBrowser(activeTarget) },
                            interactMode = interactMode,
                            onSetBrowse = { interactMode = "browse"; picked = null; confirmedBox = null },
                            onSetPickEdit = { interactMode = "click"; st.showToast(if (zh) "点选模式：点元素即在上方弹出 AI 修改窗" else "Tap any element to edit") },
                            onSetBoxSelect = { interactMode = "box"; st.showToast(if (zh) "框选模式：拖动框出区域，松手在上方直接调用 AI 修改" else "Drag rectangle on page") },
                            canUndoLocal = canUndoLocal,
                            onUndo = { st.undoMiniBrowserEdit(activeTarget) },
                            consoleCount = consoleLogs.size,
                            showConsole = showConsole,
                            onToggleConsole = { showConsole = !showConsole }
                        )

                        // WebView viewport (constant height! Popups overlay on top instead of squeezing WebView)
                        var viewportSizePx by remember { mutableStateOf(IntSize.Zero) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .onSizeChanged { viewportSizePx = it }
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        webViewRef = this
                                        FloatingBrowserBridge.register(this)
                                        settings.javaScriptEnabled = true
                                        settings.javaScriptCanOpenWindowsAutomatically = true
                                        settings.setSupportMultipleWindows(true)
                                        settings.domStorageEnabled = true
                                        settings.databaseEnabled = true
                                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                        settings.allowFileAccess = false
                                        settings.allowFileAccessFromFileURLs = false
                                        settings.allowUniversalAccessFromFileURLs = false
                                        settings.useWideViewPort = true
                                        settings.loadWithOverviewMode = true
                                        settings.builtInZoomControls = true
                                        settings.displayZoomControls = false
                                        runCatching {
                                            CookieManager.getInstance().setAcceptCookie(true)
                                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                        }
                                        addJavascriptInterface(
                                            DraWebJsBridge(
                                                onPayloadCb = { jsonStr ->
                                                    mainHandler.post {
                                                        val curUrl = this@apply.url.orEmpty().ifBlank { url }
                                                        if (!isAllowedMiniBrowserPickOrigin(curUrl)) return@post
                                                        if (latestInteractMode == "browse") return@post
                                                        val p = parsePickedPayload(jsonStr.take(64_000)) ?: return@post
                                                        applyPickedPayload(p)
                                                    }
                                                },
                                                onElementPickedCb = { info ->
                                                    mainHandler.post {
                                                        val curUrl = this@apply.url.orEmpty().ifBlank { url }
                                                        if (!isAllowedMiniBrowserPickOrigin(curUrl)) return@post
                                                        if (latestInteractMode == "browse") return@post
                                                        st.previewPickedElement = info.take(240)
                                                    }
                                                },
                                                onOpenPopupUrlCb = { rawUrl ->
                                                    val u = rawUrl.trim()
                                                    if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return@DraWebJsBridge
                                                    mainHandler.post {
                                                        val curUrl = this@apply.url.orEmpty().ifBlank { url }
                                                        if (!isTrustedMiniBrowserBridgeOrigin(curUrl)) return@post
                                                        popupUrl = u
                                                        popupCurrentUrl = u
                                                    }
                                                }
                                            ),
                                            "DraBridge"
                                        )
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                                if (!title.isNullOrBlank()) pageTitle = title
                                            }

                                            override fun onCreateWindow(
                                                view: WebView?,
                                                isDialog: Boolean,
                                                isUserGesture: Boolean,
                                                resultMsg: android.os.Message?
                                            ): Boolean {
                                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                                fun scheduleChildDestroy(cw: WebView?, renderGone: Boolean = false) {
                                                    if (cw == null) return
                                                    mainHandler.post {
                                                        if (!pendingChildWebViews.remove(cw)) return@post
                                                        runCatching {
                                                            if (!renderGone) {
                                                                cw.stopLoading()
                                                                cw.loadUrl("about:blank")
                                                            }
                                                            cw.destroy()
                                                        }
                                                    }
                                                }
                                                val child = WebView(ctx).apply {
                                                    settings.javaScriptEnabled = true
                                                    settings.allowFileAccess = false
                                                    settings.allowContentAccess = false
                                                    settings.allowFileAccessFromFileURLs = false
                                                    settings.allowUniversalAccessFromFileURLs = false
                                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                                    webViewClient = object : WebViewClient() {
                                                        override fun onRenderProcessGone(v: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                                            scheduleChildDestroy(v, renderGone = true)
                                                            return true
                                                        }

                                                        override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                                            val u = req?.url?.toString().orEmpty()
                                                            if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                                                mainHandler.post {
                                                                    popupUrl = u
                                                                    popupCurrentUrl = u
                                                                }
                                                                scheduleChildDestroy(v)
                                                                return true
                                                            }
                                                            return true
                                                        }

                                                        override fun onPageStarted(v: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                                            val u = url.orEmpty()
                                                            if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                                                mainHandler.post {
                                                                    popupUrl = u
                                                                    popupCurrentUrl = u
                                                                }
                                                                scheduleChildDestroy(v)
                                                            }
                                                        }
                                                    }
                                                }
                                                pendingChildWebViews.add(child)
                                                mainHandler.postDelayed({ scheduleChildDestroy(child) }, 12_000L)
                                                transport.webView = child
                                                resultMsg.sendToTarget()
                                                return true
                                            }

                                            override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                                                cm ?: return super.onConsoleMessage(null)
                                                consoleLogs.add("[${cm.messageLevel()}] L${cm.lineNumber()}: ${cm.message()}")
                                                if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                                return true
                                            }
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                                com.dra.app.harness.DraLog.w(
                                                    "MiniBrowser",
                                                    "WebView render process gone (didCrash=${detail?.didCrash()})"
                                                )
                                                mainHandler.post {
                                                    FloatingBrowserBridge.unregister(this@apply)
                                                    st.closeMiniBrowser()
                                                    st.showToast(if (zh) "内置浏览器渲染进程已重启，请重新打开" else "Browser renderer recycled; please reopen")
                                                }
                                                return true
                                            }

                                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                                val u = request?.url?.toString().orEmpty()
                                                if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                                    view?.settings?.allowFileAccess = false
                                                    view?.settings?.allowFileAccessFromFileURLs = false
                                                    view?.settings?.allowUniversalAccessFromFileURLs = false
                                                    urlInput = u
                                                    return false
                                                }
                                                return !u.startsWith("about:", true)
                                            }

                                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                                if (url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                                                    view?.settings?.allowFileAccess = false
                                                }
                                                if (!url.isNullOrBlank()) urlInput = url
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                val safeUrl = url.orEmpty()
                                                if (safeUrl.isNotBlank()) {
                                                    urlInput = safeUrl
                                                }
                                                val injectInspector = safeUrl.startsWith("http://127.0.0.1:", true) ||
                                                    safeUrl.startsWith("http://localhost:", true) ||
                                                    (safeUrl.startsWith("file://", true) && !safeUrl.contains("/.dra_preview/"))
                                                if (injectInspector) {
                                                    view?.evaluateJavascript(DRA_INSPECTOR_JS, null)
                                                    view?.evaluateJavascript(
                                                        "window.__draSetMode && window.__draSetMode(${JsonCodec.write(latestInteractMode)}, ${JsonCodec.write(if (zh) "zh" else "en")});",
                                                        null
                                                    )
                                                }
                                                if (pendingRestoreScrollY > 0) {
                                                    val sy = pendingRestoreScrollY
                                                    pendingRestoreScrollY = 0
                                                    view?.evaluateJavascript("window.scrollTo(0, $sy);", null)
                                                }
                                                if (pendingPulseOnReload) {
                                                    pendingPulseOnReload = false
                                                    val selJson = JsonCodec.write(latestHighlightSelector)
                                                    view?.evaluateJavascript("window.__draPulseSelector && window.__draPulseSelector($selJson);", null)
                                                }
                                            }
                                        }
                                    }
                                },
                                update = { wv ->
                                    webViewRef = wv
                                    FloatingBrowserBridge.register(wv)
                                    val key = "$activeTarget#$reloadNonce#${st.miniBrowserNonce}#${st.miniBrowserWorkspaceId}"
                                    if (wv.tag != key) {
                                        wv.tag = key
                                        loadPreviewTargetIntoWebView(wv, activeTarget, st.app, st.miniBrowserWorkspaceId)
                                    }
                                },
                                onRelease = { wv ->
                                    FloatingBrowserBridge.unregister(wv)
                                    runCatching {
                                        wv.stopLoading()
                                        wv.removeJavascriptInterface("DraBridge")
                                        wv.loadUrl("about:blank")
                                        wv.destroy()
                                    }
                                    if (webViewRef === wv) webViewRef = null
                                }
                            )

                            // Stacked OAuth / Popup WebView (keeps parent SPA such as DSH 100% alive underneath!)
                            val activePopup = popupUrl
                            if (!activePopup.isNullOrBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(skin.card)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(skin.card2)
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            onClick = {
                                                popupUrl = null
                                                st.recheckHeadlessAuthNow()
                                            },
                                            shape = RoundedCornerShape(99.dp),
                                            color = skin.card,
                                            border = BorderStroke(0.7.dp, skin.hair)
                                        ) {
                                            Txt(
                                                value = if (zh) "← 返回" else "← Back",
                                                style = T.microBold,
                                                color = skin.ink,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        Txt(
                                            value = popupCurrentUrl.removePrefix("https://").removePrefix("http://").take(42),
                                            style = T.mono,
                                            color = skin.sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            onClick = {
                                                val ext = popupCurrentUrl.ifBlank { activePopup }
                                                st.openExternalUrl(ext)
                                            },
                                            shape = RoundedCornerShape(99.dp),
                                            color = skin.accentSoft,
                                            border = BorderStroke(0.7.dp, skin.accent.copy(alpha = 0.35f))
                                        ) {
                                            Txt(
                                                value = if (zh) "系统浏览器" else "Browser",
                                                style = T.microBold,
                                                color = skin.accent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        Surface(
                                            onClick = {
                                                popupUrl = null
                                                st.recheckHeadlessAuthNow()
                                            },
                                            shape = CircleShape,
                                            color = skin.card
                                        ) {
                                            Box(Modifier.padding(5.dp)) {
                                                Icon(Lu.X, contentDescription = "Close", tint = skin.sub, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }
                                    AndroidView(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        factory = { pCtx ->
                                            WebView(pCtx).apply {
                                                tag = activePopup
                                                isFocusable = true
                                                isFocusableInTouchMode = true
                                                settings.javaScriptEnabled = true
                                                settings.domStorageEnabled = true
                                                settings.databaseEnabled = true
                                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                                settings.allowFileAccess = false
                                                settings.allowContentAccess = false
                                                settings.allowFileAccessFromFileURLs = false
                                                settings.allowUniversalAccessFromFileURLs = false
                                                settings.builtInZoomControls = true
                                                settings.displayZoomControls = false
                                                runCatching {
                                                    CookieManager.getInstance().setAcceptCookie(true)
                                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                                }
                                                setOnTouchListener { v, _ ->
                                                    if (!v.hasFocus()) v.requestFocus()
                                                    false
                                                }
                                                webChromeClient = object : WebChromeClient() {
                                                    override fun onCloseWindow(window: WebView?) {
                                                        mainHandler.post {
                                                            popupUrl = null
                                                            st.recheckHeadlessAuthNow()
                                                        }
                                                    }
                                                }
                                                webViewClient = object : WebViewClient() {
                                                    override fun onRenderProcessGone(v: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                                        mainHandler.post { popupUrl = null }
                                                        return true
                                                    }

                                                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                                        val u = req?.url?.toString().orEmpty()
                                                        if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                                            mainHandler.post { popupCurrentUrl = u }
                                                            return false
                                                        }
                                                        return true
                                                    }

                                                    override fun onPageFinished(v: WebView?, url: String?) {
                                                        val u = url.orEmpty()
                                                        if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                                            mainHandler.post { popupCurrentUrl = u }
                                                            // Fix Android WebView + Chinese IME caret jumping back to index 0 on React controlled inputs
                                                            v?.evaluateJavascript(
                                                                """
                                                                (function(){
                                                                  if (window.__draCaretFixInstalled) return;
                                                                  window.__draCaretFixInstalled = true;
                                                                  var lastLenMap = new WeakMap();
                                                                  document.addEventListener('input', function(e){
                                                                    var el = e.target;
                                                                    if (!el || (el.tagName !== 'INPUT' && el.tagName !== 'TEXTAREA')) return;
                                                                    var val = el.value || '';
                                                                    var prev = lastLenMap.get(el) || 0;
                                                                    lastLenMap.set(el, val.length);
                                                                    if (val.length > prev) {
                                                                      var fix = function(){
                                                                        try {
                                                                          if (document.activeElement === el && el.selectionStart === 0 && el.selectionEnd === 0 && (el.value || '').length > 0) {
                                                                            var end = el.value.length;
                                                                            el.setSelectionRange(end, end);
                                                                          }
                                                                        } catch(_) {}
                                                                      };
                                                                      Promise.resolve().then(fix);
                                                                      setTimeout(fix, 0);
                                                                      requestAnimationFrame(fix);
                                                                    }
                                                                  }, true);
                                                                })();
                                                                """.trimIndent(),
                                                                null
                                                            )
                                                            if (u.contains("127.0.0.1:${com.dra.app.harness.LinuxContainerEngine.DSH_LOCAL_PORT}") ||
                                                                u.contains("localhost:${com.dra.app.harness.LinuxContainerEngine.DSH_LOCAL_PORT}")
                                                            ) {
                                                                mainHandler.postDelayed({
                                                                    st.recheckHeadlessAuthNow()
                                                                }, 700L)
                                                            }
                                                        }
                                                    }
                                                }
                                                loadUrl(activePopup)
                                            }
                                        },
                                        update = { pwv ->
                                            if (pwv.tag != activePopup) {
                                                pwv.tag = activePopup
                                                pwv.loadUrl(activePopup)
                                            }
                                        },
                                        onRelease = { pwv ->
                                            runCatching {
                                                pwv.stopLoading()
                                                pwv.loadUrl("about:blank")
                                                pwv.destroy()
                                            }
                                        }
                                    )
                                }
                            }

                            if (interactMode == "box") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(if (picked == null) Color(0x0AE05A47) else Color.Transparent)
                                        .pointerInput(webViewRef, viewportSizePx) {
                                            val tapSlopPx = with(density) { 10.dp.toPx() }
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                down.consume()
                                                val start = down.position
                                                var end = start
                                                var moved = false
                                                picked = null
                                                confirmedBox = null
                                                webViewRef?.evaluateJavascript("window.__draClearSelection && window.__draClearSelection();", null)
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                                    if (change == null || !change.pressed) {
                                                        change?.consume()
                                                        break
                                                    }
                                                    change.consume()
                                                    end = change.position
                                                    if (hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble()) > tapSlopPx) {
                                                        moved = true
                                                    }
                                                    if (viewportSizePx.width > 0 && viewportSizePx.height > 0) {
                                                        activeDragBox = computeNormalizedBox(
                                                            start = start,
                                                            end = end,
                                                            widthPx = viewportSizePx.width.toFloat(),
                                                            heightPx = viewportSizePx.height.toFloat()
                                                        )
                                                    }
                                                }
                                                activeDragBox = null
                                                val vw = viewportSizePx.width.toFloat().coerceAtLeast(1f)
                                                val vh = viewportSizePx.height.toFloat().coerceAtLeast(1f)
                                                val finalized = if (moved) {
                                                    computeNormalizedBox(start, end, vw, vh)
                                                } else {
                                                    val pad = with(density) { 18.dp.toPx() }
                                                    computeNormalizedBox(
                                                        Offset(start.x - pad, start.y - pad),
                                                        Offset(start.x + pad, start.y + pad),
                                                        vw,
                                                        vh
                                                    )
                                                }
                                                confirmedBox = finalized
                                                val wv = webViewRef
                                                if (wv == null) {
                                                    applyPickedPayload(mergeBoxPayloadWithRegion(null, finalized))
                                                } else {
                                                    wv.evaluateJavascript(DRA_INSPECTOR_JS, null)
                                                    val callJs = "window.__draInspectRegion ? window.__draInspectRegion(${finalized.leftRatio}, ${finalized.topRatio}, ${finalized.rightRatio}, ${finalized.bottomRatio}) : null;"
                                                    wv.evaluateJavascript(callJs) { rawResult ->
                                                        mainHandler.post {
                                                            applyPickedPayload(mergeBoxPayloadWithRegion(rawResult, finalized))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                ) {
                                    val boxToDraw = activeDragBox ?: if (picked?.domAnchored == true) null else confirmedBox
                                    if (boxToDraw != null && viewportSizePx.width > 0 && viewportSizePx.height > 0) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val left = boxToDraw.leftRatio * size.width
                                            val top = boxToDraw.topRatio * size.height
                                            val w = (boxToDraw.widthFrac * size.width).coerceAtLeast(8f)
                                            val h = (boxToDraw.heightFrac * size.height).coerceAtLeast(8f)
                                            val corner = CornerRadius(12f, 12f)
                                            drawRoundRect(color = Color(0x24E05A47), topLeft = Offset(left, top), size = Size(w, h), cornerRadius = corner)
                                            drawRoundRect(
                                                color = Color(0xFFE05A47),
                                                topLeft = Offset(left, top),
                                                size = Size(w, h),
                                                cornerRadius = corner,
                                                style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f))
                                            )
                                            val dotR = 6f
                                            listOf(
                                                Offset(left, top),
                                                Offset(left + w, top),
                                                Offset(left, top + h),
                                                Offset(left + w, top + h)
                                            ).forEach { pt ->
                                                drawCircle(color = Color.White, radius = dotR + 2f, center = pt)
                                                drawCircle(color = Color(0xFFE05A47), radius = dotR, center = pt)
                                            }
                                        }
                                    } else if (picked == null && activeDragBox == null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .padding(top = 10.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Color(0xD9111111))
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Txt(
                                                value = if (zh) "拖动圈选区域，松手即在选区上方弹出 AI 修改窗" else "Drag to select region — AI bar pops above",
                                                style = T.microBold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }

                            picked?.let { sel ->
                                val anchor = sel.anchorBox ?: confirmedBox ?: NormalizedBox(0.1f, 0.35f, 0.9f, 0.55f)
                                val vhPx = viewportSizePx.height.toFloat().coerceAtLeast(1f)
                                var popupHeightPx by remember { mutableIntStateOf(with(density) { 148.dp.roundToPx() }) }
                                val marginPx = with(density) { 8.dp.roundToPx() }
                                val selTopPx = (anchor.topRatio * vhPx).roundToInt()
                                val selBottomPx = (anchor.bottomRatio * vhPx).roundToInt()
                                val aboveY = selTopPx - popupHeightPx - marginPx
                                val belowY = selBottomPx + marginPx
                                val targetY = when {
                                    aboveY >= marginPx -> aboveY
                                    belowY + popupHeightPx <= vhPx.toInt() - marginPx -> belowY
                                    else -> marginPx
                                }.coerceIn(marginPx, (vhPx.toInt() - popupHeightPx - marginPx).coerceAtLeast(marginPx))

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .offset { IntOffset(0, targetY) }
                                        .onSizeChanged { popupHeightPx = it.height }
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = skin.card.copy(alpha = 0.97f),
                                        border = BorderStroke(1.dp, skin.accent.copy(alpha = 0.45f)),
                                        shadowElevation = 10.dp
                                    ) {
                                        MiniBrowserSelectionDrawer(
                                            sel = sel,
                                            zh = zh,
                                            activeTab = editorTab,
                                            onTabChange = { editorTab = it },
                                            editText = editTextVal,
                                            onEditTextChange = { editTextVal = it },
                                            editColorHex = editColorHex,
                                            onColorChange = { editColorHex = it },
                                            editBgHex = editBgHex,
                                            onBgChange = { editBgHex = it },
                                            editFontPx = editFontPx,
                                            onFontPxChange = { editFontPx = it.coerceIn(10, 48) },
                                            editHidden = editHidden,
                                            onHiddenToggle = { editHidden = !editHidden },
                                            aiInstruction = aiInstruction,
                                            onAiInstructionChange = { aiInstruction = it },
                                            onPreviewDom = {
                                                webViewRef?.evaluateJavascript(
                                                    "window.__draApplyEdit && window.__draApplyEdit(${JsonCodec.write(editTextVal)}, ${JsonCodec.write(editColorHex)}, ${JsonCodec.write(editBgHex)}, $editFontPx, $editHidden);",
                                                    null
                                                )
                                            },
                                            onSaveToSource = {
                                                webViewRef?.evaluateJavascript(
                                                    "window.__draApplyEdit && window.__draApplyEdit(${JsonCodec.write(editTextVal)}, ${JsonCodec.write(editColorHex)}, ${JsonCodec.write(editBgHex)}, $editFontPx, $editHidden);",
                                                    null
                                                )
                                                val patch = LinkedHashMap<String, String>()
                                                if (editColorHex.isNotBlank()) patch["color"] = editColorHex
                                                if (editBgHex.isNotBlank()) patch["background-color"] = editBgHex
                                                if (editFontPx != sel.fontSizePx) patch["font-size"] = "${editFontPx}px"
                                                if (editHidden) patch["display"] = "none"
                                                st.applyMiniBrowserDomEdit(
                                                    targetPath = activeTarget,
                                                    tag = sel.tag,
                                                    oldText = sel.originalText,
                                                    newText = editTextVal,
                                                    stylePatch = patch
                                                )
                                            },
                                            onSendToAi = { promptTxt ->
                                                st.sendMiniBrowserAiInstruction(
                                                    target = activeTarget,
                                                    selector = sel.selector,
                                                    selectedText = sel.originalText,
                                                    htmlSnippet = sel.htmlSnippet,
                                                    instruction = promptTxt
                                                )
                                                aiInstruction = ""
                                                picked = null
                                                confirmedBox = null
                                                webViewRef?.evaluateJavascript("window.__draClearSelection && window.__draClearSelection();", null)
                                            },
                                            onDismiss = {
                                                picked = null
                                                confirmedBox = null
                                                webViewRef?.evaluateJavascript("window.__draClearSelection && window.__draClearSelection();", null)
                                            }
                                        )
                                    }
                                }
                            }

                            if (st.miniBrowserLiveEditActive && picked == null) {
                                val latestStepTitle = liveEditState?.currentTurnSteps?.lastOrNull()?.title.orEmpty()
                                val stepCnt = liveEditState?.currentTurnSteps?.size ?: 0
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 10.dp, vertical = 10.dp)
                                        .fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = skin.band.copy(alpha = 0.96f),
                                    border = BorderStroke(1.dp, if (aiEditingNow) skin.accent else skin.hair2),
                                    shadowElevation = 8.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (aiEditingNow) {
                                            DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                                        } else {
                                            DraPulseDot(color = skin.ok, size = 7.dp, active = false)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Txt(
                                                value = if (aiEditingNow) {
                                                    if (zh) "AI 实时修改中" + (if (stepCnt > 0) " · 第 $stepCnt 步" else "…") else "AI editing live…"
                                                } else {
                                                    if (zh) "修改已完成并实时热更新" else "Updated live"
                                                },
                                                style = T.microBold,
                                                color = skin.bandInk
                                            )
                                            val subTxt = if (aiEditingNow) {
                                                latestStepTitle.ifBlank {
                                                    liveEditState?.streamingText?.takeLast(44)?.replace('\n', ' ').orEmpty()
                                                        .ifBlank { if (zh) "正在分析选区并写入源码…" else "Analyzing & patching source…" }
                                                }
                                            } else {
                                                if (zh) "已保留滚动位置并高亮改动区域" else "Hot-reloaded with highlight pulse"
                                            }
                                            Txt(
                                                value = subTxt,
                                                style = T.micro,
                                                color = skin.bandInk.copy(alpha = 0.78f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (aiEditingNow) {
                                            MiniHeaderBtn(label = if (zh) "停止" else "Stop", active = true) {
                                                st.stopTurn(liveEditSid)
                                            }
                                        } else {
                                            if (canUndoLocal) {
                                                MiniHeaderBtn(label = if (zh) "撤销" else "Undo", active = true) {
                                                    st.undoMiniBrowserEdit(activeTarget)
                                                }
                                            }
                                            MiniHeaderBtn(label = if (zh) "对话" else "Chat") {
                                                st.miniBrowserMinimized = true
                                                if (liveEditSid.isNotBlank()) st.navigate(Route.Thread(liveEditSid))
                                            }
                                            Icon(
                                                Lu.X,
                                                contentDescription = "Dismiss",
                                                tint = skin.bandInk.copy(0.7f),
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clickable { st.miniBrowserLiveEditActive = false }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        MiniBrowserConsoleDrawer(visible = showConsole, consoleLogs = consoleLogs, zh = zh)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.card2)
                                .pointerInput(cfg.screenWidthDp, maxH) {
                                    detectDragGestures(
                                        onDragStart = { isDraggingSize = true },
                                        onDragEnd = {
                                            isDraggingSize = false
                                            st.updateMiniBrowserSize(liveWidthFrac, liveHeightDp, "custom")
                                        },
                                        onDragCancel = { isDraggingSize = false }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        val dh = with(density) { dragAmount.y.toDp().value }
                                        liveHeightDp = (liveHeightDp + dh).coerceIn(240f, maxH)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Txt(
                                value = if (zh) {
                                    "${(liveWidthFrac * 100).roundToInt()}% × ${liveHeightDp.roundToInt()}dp · 拖动底边/右下角调节大小"
                                } else {
                                    "${(liveWidthFrac * 100).roundToInt()}% × ${liveHeightDp.roundToInt()}dp · Drag edge/corner to resize"
                                },
                                style = T.micro,
                                color = skin.faint
                            )
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(skin.card2)
                                    .pointerInput(cfg.screenWidthDp, maxH) {
                                        detectDragGestures(
                                            onDragStart = { isDraggingSize = true },
                                            onDragEnd = {
                                                isDraggingSize = false
                                                st.updateMiniBrowserSize(liveWidthFrac, liveHeightDp, "custom")
                                            },
                                            onDragCancel = { isDraggingSize = false }
                                        ) { change, dragAmount ->
                                            change.consume()
                                            val screenPxW = with(density) { cfg.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
                                            val dw = (dragAmount.x * 2f) / screenPxW
                                            val dh = with(density) { dragAmount.y.toDp().value }
                                            liveWidthFrac = (liveWidthFrac + dw).coerceIn(0.55f, 1.0f)
                                            liveHeightDp = (liveHeightDp + dh).coerceIn(240f, maxH)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.Maximize2, contentDescription = "Resize Corner", tint = skin.sub, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                }
            }
        }

        if (st.miniBrowserMinimized) {
            MiniBrowserMinimizedPill(
                zh = zh,
                aiEditingNow = aiEditingNow,
                pageTitle = pageTitle,
                onExpand = { st.miniBrowserMinimized = false },
                onClose = { st.closeMiniBrowser() }
            )
        }
    }
}
