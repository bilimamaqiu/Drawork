package com.dra.app

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dra.app.ui.DraTheme
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.S
import com.dra.app.ui.T
import com.dra.app.ui.kit.FloatingBrowserBridge
import com.dra.app.ui.kit.Lu
import com.dra.app.ui.kit.Txt
import com.dra.app.ui.kit.loadPreviewTargetIntoWebView
import com.dra.app.ui.skinOf

/**
 * Standalone resizeable Freeform / Multi-window Activity for Drawork's built-in debugging browser.
 * Launched when the user taps "系统小窗" inside FloatingMiniBrowser or opens links in freeform mode.
 */
class MiniBrowserActivity : ComponentActivity() {
    private var currentTarget by mutableStateOf("about:blank")
    private var currentTitle by mutableStateOf("Drawork Browser")
    private var incomingNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        currentTarget = intent?.getStringExtra("target") ?: "about:blank"
        currentTitle = intent?.getStringExtra("title") ?: "Drawork Browser"
        val lang = S.lang(this)

        setContent {
            val skin = skinOf(S.appear(this))
            DraTheme(skin = skin, lang = lang, textScale = S.scaleFactor(S.scaleKey(this))) {
                MiniBrowserWindowScreen(
                    initialTarget = currentTarget,
                    initialTitle = currentTitle,
                    incomingNonce = incomingNonce,
                    onClose = { finish() },
                    onOpenExternal = { u ->
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val nextTarget = intent.getStringExtra("target")?.takeIf { it.isNotBlank() }
        val nextTitle = intent.getStringExtra("title")?.takeIf { it.isNotBlank() }
        if (nextTarget != null) currentTarget = nextTarget
        if (nextTitle != null) currentTitle = nextTitle
        incomingNonce++
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MiniBrowserWindowScreen(
    initialTarget: String,
    initialTitle: String,
    incomingNonce: Int,
    onClose: () -> Unit,
    onOpenExternal: (String) -> Unit
) {
    val skin = LocalSkin.current
    var urlInput by remember { mutableStateOf(initialTarget) }
    var activeTarget by remember { mutableStateOf(initialTarget) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var pageTitle by remember { mutableStateOf(initialTitle) }
    var showConsole by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webViewEpoch by remember { mutableIntStateOf(0) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val consoleLogs = remember { mutableStateListOf<String>() }

    LaunchedEffect(initialTarget, initialTitle, incomingNonce) {
        if (incomingNonce > 0) {
            urlInput = initialTarget
            activeTarget = initialTarget
            pageTitle = initialTitle
            reloadNonce++
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(skin.band)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Lu.Globe, contentDescription = null, tint = skin.bandInk, modifier = Modifier.size(16.dp))
            Txt(
                value = pageTitle,
                style = T.capBold,
                color = skin.bandInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = { showConsole = !showConsole },
                shape = RoundedCornerShape(7.dp),
                color = skin.bandInk.copy(alpha = if (showConsole) 0.25f else 0.14f)
            ) {
                Txt(
                    value = "Console(${consoleLogs.size})",
                    style = T.microBold,
                    color = skin.bandInk,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            if (activeTarget.startsWith("http", true)) {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).clickable { onOpenExternal(activeTarget) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Lu.ExternalLink, contentDescription = "Open external", tint = skin.bandInk, modifier = Modifier.size(16.dp))
                }
            }
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Lu.X, contentDescription = "Close", tint = skin.bandInk, modifier = Modifier.size(17.dp))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(skin.card2)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable { webViewRef?.takeIf { it.canGoBack() }?.goBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Lu.ArrowLeft, contentDescription = "Back", tint = skin.ink, modifier = Modifier.size(17.dp))
            }
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable {
                    if (activeTarget.startsWith("http", true)) webViewRef?.reload() else reloadNonce++
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(Lu.RefreshCw, contentDescription = "Reload", tint = skin.ink, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(skin.paper)
                    .border(BorderStroke(0.75.dp, skin.hair), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                BasicTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    textStyle = T.micro.copy(color = skin.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { activeTarget = urlInput.trim(); reloadNonce++ }),
                    cursorBrush = SolidColor(skin.btn),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Surface(
                onClick = { activeTarget = urlInput.trim(); reloadNonce++ },
                shape = RoundedCornerShape(8.dp),
                color = skin.btn
            ) {
                Txt("Go", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(webViewEpoch) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            FloatingBrowserBridge.register(this)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.allowFileAccessFromFileURLs = false
                            settings.allowUniversalAccessFromFileURLs = false
                            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) pageTitle = title
                                }

                                override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                                    cm ?: return super.onConsoleMessage(null)
                                    consoleLogs.add("[${cm.messageLevel()}] L${cm.lineNumber()}: ${cm.message()}")
                                    if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                    return true
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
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
                                    if (!url.isNullOrBlank()) {
                                        urlInput = url
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: android.webkit.RenderProcessGoneDetail?
                                ): Boolean {
                                    if (view != null) {
                                        FloatingBrowserBridge.unregister(view)
                                        runCatching { (view.parent as? android.view.ViewGroup)?.removeView(view) }
                                        runCatching { view.destroy() }
                                    }
                                    if (webViewRef === view) webViewRef = null
                                    mainHandler.post { webViewEpoch++ }
                                    return true
                                }
                            }
                        }
                    },
                    update = { wv ->
                        webViewRef = wv
                        FloatingBrowserBridge.register(wv)
                        val key = "$activeTarget#$reloadNonce#$webViewEpoch"
                        if (wv.tag != key) {
                            wv.tag = key
                            loadPreviewTargetIntoWebView(wv, activeTarget, DraApp.instance)
                        }
                    },
                    onRelease = { wv ->
                        FloatingBrowserBridge.unregister(wv)
                        runCatching {
                            wv.stopLoading()
                            wv.loadUrl("about:blank")
                            wv.destroy()
                        }
                        if (webViewRef === wv) webViewRef = null
                    }
                )
            }
        }

        if (showConsole) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(skin.band)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                items(consoleLogs) { l ->
                    Txt(value = l, style = T.mono, color = skin.bandInk)
                }
            }
        }
    }
}
