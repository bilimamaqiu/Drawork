package com.dra.app.ui.kit

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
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
import com.dra.app.vm.Route
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Direct DOM automation bridge for Drawork's built-in mini-browser WebView (`FloatingMiniBrowser` & `MiniBrowserActivity`).
 * Avoids fragile screen-coordinate taps by executing deterministic DOM inspection, clicks, React-safe input, and scroll via `evaluateJavascript`.
 */
object FloatingBrowserBridge {
    @Volatile
    private var activeWebViewRef: WeakReference<WebView> = WeakReference(null)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun register(wv: WebView) {
        activeWebViewRef = WeakReference(wv)
    }

    fun unregister(wv: WebView) {
        if (activeWebViewRef.get() === wv) {
            activeWebViewRef = WeakReference(null)
        }
    }

    fun hasActiveWebView(): Boolean {
        val wv = activeWebViewRef.get() ?: return false
        return wv.isAttachedToWindow
    }

    private fun evalSync(js: String, timeoutMs: Long = 3500L): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return """{"ok":false,"error":"Cannot block main thread for WebView JS eval"}"""
        }
        val wv = activeWebViewRef.get()
            ?: return """{"ok":false,"error":"No active built-in mini-browser WebView"}"""
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<String>("")
        val runnable = Runnable {
            runCatching {
                wv.evaluateJavascript(js) { raw ->
                    resultRef.set(decodeEvalResult(raw))
                    latch.countDown()
                }
            }.onFailure { err ->
                resultRef.set("""{"ok":false,"error":${org.json.JSONObject.quote(err.message ?: "eval failed")}}""")
                latch.countDown()
            }
        }
        mainHandler.post(runnable)
        runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
        return resultRef.get().ifBlank { """{"ok":false,"error":"WebView JS timeout"}""" }
    }

    private fun decodeEvalResult(raw: String?): String {
        if (raw == null || raw == "null") return ""
        val trimmed = raw.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            val parsed = JsonCodec.parseOrNull("{\"v\":$trimmed}") as? Map<*, *>
            val v = parsed?.get("v")?.toString()
            if (v != null) return v
        }
        return trimmed
    }

    fun inspectDom(maxItems: Int = 55): String {
        val cap = maxItems.coerceIn(10, 120)
        val js = """
            (function(){
              try {
                var nodes = Array.from(document.querySelectorAll('a,button,input,textarea,select,[role="button"],[role="link"],[onclick],[tabindex]'));
                var out = [];
                window.__draDomTargets = [];
                for (var i = 0; i < nodes.length && out.length < $cap; i++) {
                  var el = nodes[i];
                  var rect = el.getBoundingClientRect();
                  var st = window.getComputedStyle(el);
                  if (!rect || rect.width < 2 || rect.height < 2 || st.visibility === 'hidden' || st.display === 'none') continue;
                  var idx = window.__draDomTargets.length;
                  window.__draDomTargets.push(el);
                  var tag = (el.tagName || '').toLowerCase();
                  var elType = String(el.type || '').toLowerCase();
                  var ac = String(el.getAttribute('autocomplete') || '').toLowerCase();
                  var nm = String((el.name || '') + ' ' + (el.id || '')).toLowerCase();
                  var isSecretField = elType === 'password' || ac.indexOf('one-time') >= 0 || ac.indexOf('cc-') >= 0 || /(password|passwd|otp|verification|cvv|cardnumber|card-number|pin)/.test(nm);
                  var rawVal = isSecretField ? '' : (el.value || '');
                  var txt = (isSecretField ? ('[REDACTED len=' + String((el.value || '').length) + ']') : (el.innerText || rawVal || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('title') || '')).replace(/\s+/g,' ').trim().slice(0, 80);
                  var sel = el.id ? ('#' + el.id) : (tag + (el.className && typeof el.className === 'string' ? '.' + el.className.trim().split(/\s+/).slice(0,2).join('.') : ''));
                  out.push({
                    idx: idx,
                    tag: tag,
                    type: el.type || '',
                    id: el.id || '',
                    name: el.name || '',
                    text: txt,
                    selector: sel,
                    x: Math.round(rect.left + rect.width / 2),
                    y: Math.round(rect.top + rect.height / 2),
                    w: Math.round(rect.width),
                    h: Math.round(rect.height)
                  });
                }
                return JSON.stringify({
                  ok: true,
                  title: document.title || '',
                  url: location.href || '',
                  scrollY: Math.round(window.scrollY || 0),
                  scrollHeight: Math.round(document.documentElement.scrollHeight || 0),
                  count: out.length,
                  elements: out
                });
              } catch (e) {
                return JSON.stringify({ok:false, error: String(e)});
              }
            })();
        """.trimIndent()
        return evalSync(js)
    }

    fun clickElement(target: String): String {
        val qJson = org.json.JSONObject.quote(target.trim())
        val js = """
            (function(){
              try {
                var q = $qJson;
                var el = null;
                var idxMatch = /^(?:#|node:)(\d+)$/i.exec(q);
                if (idxMatch && Array.isArray(window.__draDomTargets)) {
                  el = window.__draDomTargets[parseInt(idxMatch[1], 10)] || null;
                }
                if (!el && q) {
                  try { el = document.querySelector(q); } catch(_) {}
                }
                if (!el && q) {
                  var ql = q.toLowerCase();
                  var all = Array.from(document.querySelectorAll('a,button,input,textarea,select,[role="button"],[role="link"],[onclick],span,div,li,label'));
                  var exact = null, partial = null;
                  for (var i = 0; i < all.length; i++) {
                    var n = all[i];
                    var r = n.getBoundingClientRect();
                    if (!r || r.width < 2 || r.height < 2) continue;
                    var t = (n.innerText || n.value || n.getAttribute('aria-label') || n.getAttribute('placeholder') || '').replace(/\s+/g,' ').trim();
                    if (!t) continue;
                    if (t.toLowerCase() === ql) { exact = n; break; }
                    if (!partial && t.toLowerCase().indexOf(ql) >= 0) partial = n;
                  }
                  el = exact || partial;
                }
                if (!el) return JSON.stringify({ok:false, error:'DOM element not found: ' + q});
                el.scrollIntoView({block:'center', inline:'center', behavior:'instant'});
                if (typeof el.focus === 'function') el.focus();
                ['mousedown','mouseup','click'].forEach(function(ev){
                  el.dispatchEvent(new MouseEvent(ev, {bubbles:true, cancelable:true, view:window}));
                });
                if (typeof el.click === 'function') el.click();
                var lbl = (el.innerText || el.value || el.getAttribute('aria-label') || el.tagName || '').replace(/\s+/g,' ').trim().slice(0, 80);
                return JSON.stringify({ok:true, tag:(el.tagName||'').toLowerCase(), label:lbl, url:location.href||''});
              } catch (e) {
                return JSON.stringify({ok:false, error:String(e)});
              }
            })();
        """.trimIndent()
        return evalSync(js)
    }

    fun typeElement(target: String, text: String, submit: Boolean = false): String {
        val qJson = org.json.JSONObject.quote(target.trim())
        val vJson = org.json.JSONObject.quote(text)
        val subFlag = if (submit) "true" else "false"
        val js = """
            (function(){
              try {
                var q = $qJson, val = $vJson;
                var el = null;
                var idxMatch = /^(?:#|node:)(\d+)$/i.exec(q);
                if (idxMatch && Array.isArray(window.__draDomTargets)) {
                  el = window.__draDomTargets[parseInt(idxMatch[1], 10)] || null;
                }
                if (!el && q) {
                  try { el = document.querySelector(q); } catch(_) {}
                }
                if (!el && q) {
                  var ql = q.toLowerCase();
                  var inputs = Array.from(document.querySelectorAll('input:not([type=hidden]),textarea,[contenteditable="true"]'));
                  for (var i = 0; i < inputs.length; i++) {
                    var n = inputs[i];
                    var hint = ((n.getAttribute('placeholder')||'') + ' ' + (n.getAttribute('aria-label')||'') + ' ' + (n.name||'') + ' ' + (n.id||'')).toLowerCase();
                    if (hint.indexOf(ql) >= 0) { el = n; break; }
                  }
                }
                if (!el) {
                  var ae = document.activeElement;
                  if (ae && (/^(INPUT|TEXTAREA)$/.test(ae.tagName) || ae.isContentEditable)) el = ae;
                }
                if (!el) el = document.querySelector('input:not([type=hidden]):not([disabled]),textarea:not([disabled]),[contenteditable="true"]');
                if (!el) return JSON.stringify({ok:false, error:'No editable input/textarea matched'});
                el.scrollIntoView({block:'center', behavior:'instant'});
                el.focus();
                if (el.isContentEditable) {
                  el.innerText = val;
                } else {
                  var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                  var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                  if (setter && setter.set) setter.set.call(el, val); else el.value = val;
                }
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
                if ($subFlag) {
                  if (el.form && typeof el.form.requestSubmit === 'function') el.form.requestSubmit();
                  else if (el.form) el.form.submit();
                  else el.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true}));
                }
                return JSON.stringify({ok:true, tag:(el.tagName||'').toLowerCase(), length:val.length, submitted:$subFlag});
              } catch (e) {
                return JSON.stringify({ok:false, error:String(e)});
              }
            })();
        """.trimIndent()
        return evalSync(js)
    }

    fun scrollPage(direction: String, px: Int = 480): String {
        val dir = direction.trim().lowercase()
        val dy = when (dir) {
            "up", "top" -> -px.coerceIn(100, 3000)
            else -> px.coerceIn(100, 3000)
        }
        val js = """
            (function(){
              if (${if (dir == "top") "true" else "false"}) window.scrollTo(0, 0);
              else if (${if (dir == "bottom") "true" else "false"}) window.scrollTo(0, document.documentElement.scrollHeight || 999999);
              else window.scrollBy(0, $dy);
              return JSON.stringify({ok:true, scrollY:Math.round(window.scrollY||0), height:Math.round(document.documentElement.scrollHeight||0)});
            })();
        """.trimIndent()
        return evalSync(js)
    }

    fun evalCustomJs(script: String): String {
        val wrapped = """
            (function(){
              try {
                var __r = (function(){ $script })();
                return JSON.stringify({ok:true, result: __r === undefined ? null : __r});
              } catch (e) {
                return JSON.stringify({ok:false, error: String(e)});
              }
            })();
        """.trimIndent()
        return evalSync(wrapped)
    }
}

/**
 * Named `@Keep` JavaScript bridge for Mini-Browser & Workspace Preview WebViews.
 * Preserved cleanly across R8 minification (see `proguard-rules.pro`).
 */
@Keep
class DraWebJsBridge(
    private val onPayloadCb: ((String) -> Unit)? = null,
    private val onElementPickedCb: ((String) -> Unit)? = null,
    private val onOpenPopupUrlCb: ((String) -> Unit)? = null
) {
    @JavascriptInterface
    fun onPayload(jsonStr: String) {
        onPayloadCb?.invoke(jsonStr)
    }

    @JavascriptInterface
    fun onElementPicked(info: String) {
        onElementPickedCb?.invoke(info)
    }

    @JavascriptInterface
    fun openPopupUrl(rawUrl: String) {
        onOpenPopupUrlCb?.invoke(rawUrl)
    }
}

internal fun isAllowedMiniBrowserPickOrigin(currentUrl: String?): Boolean {
    val u = currentUrl?.trim().orEmpty()
    if (u.isEmpty() || u.startsWith("about:", ignoreCase = true) || u.startsWith("file://", ignoreCase = true)) {
        return false
    }
    return u.startsWith("https://", ignoreCase = true) || isTrustedMiniBrowserBridgeOrigin(u)
}

internal fun isTrustedMiniBrowserBridgeOrigin(currentUrl: String?): Boolean {
    val u = currentUrl?.trim().orEmpty()
    if (u.isEmpty() || u.startsWith("about:", ignoreCase = true) || u.startsWith("file://", ignoreCase = true)) {
        return false
    }
    val uri = runCatching { java.net.URI(u) }.getOrNull() ?: return false
    val host = uri.host?.lowercase().orEmpty()
    if (host.isBlank()) return false
    if (host == "localhost" || host == "127.0.0.1" || host == "::1") {
        // Only trust the isolated DSH local UI port — never arbitrary preview servers
        return uri.port == com.dra.app.harness.LinuxContainerEngine.DSH_LOCAL_PORT
    }
    val allowedDomains = listOf(
        "deepseek.com",
        "openai.com",
        "chatgpt.com",
        "accounts.google.com",
        "google.com"
    )
    return allowedDomains.any { host == it || host.endsWith(".$it") }
}

/**
 * Safely resolves local workspace paths — including PRoot `file:///workspace/...`,
 * `file://localhost/workspace/...`, `sandbox:///workspace/...`, percent-encoded UTF-8/spaces,
 * `#L12` fragments, `?query` params, and host active-workspace absolute prefixes — into a
 * normalized relative workspace path. Returns `null` for remote URLs, dangerous schemes, or `..`.
 */
internal fun resolveLocalWorkspacePreviewPath(rawTarget: String, activeWsAbsPath: String = ""): String? {
    var s = rawTarget.trim()
    if (s.isBlank()) return null
    val low = s.lowercase()
    if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("about:") ||
        low.startsWith("javascript:") || low.startsWith("data:") || low.startsWith("content:") || low.startsWith("intent:")
    ) {
        return null
    }
    var hadFileScheme = false
    when {
        low.startsWith("file://localhost/") -> {
            hadFileScheme = true
            s = "/" + s.substring("file://localhost/".length)
        }
        low.startsWith("file:///") -> {
            hadFileScheme = true
            s = "/" + s.substring("file:///".length)
        }
        low.startsWith("file://") -> {
            hadFileScheme = true
            s = s.substring("file://".length)
        }
        low.startsWith("sandbox:///") -> {
            hadFileScheme = true
            s = "/" + s.substring("sandbox:///".length)
        }
    }
    s = s.substringBefore('#').substringBefore('?')
    if (s.contains('%')) {
        s = runCatching {
            java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(s)
    }
    s = s.replace('\\', '/').trim()
    val normWs = activeWsAbsPath.replace('\\', '/').trimEnd('/')
    if (normWs.isNotBlank() && s.startsWith("$normWs/")) {
        s = s.removePrefix("$normWs/")
    }
    val rel = when {
        s.startsWith("/workspace/") -> s.removePrefix("/workspace/")
        s == "/workspace" -> ""
        s.startsWith("workspace/") -> s.removePrefix("workspace/")
        hadFileScheme -> s.trimStart('/')
        else -> s.trimStart('/')
    }
    if (rel.isBlank() || rel.split('/').any { it == ".." }) return null
    return rel
}

internal fun normalizeMiniBrowserUrlOrLocal(rawTarget: String, hasLocalWorkspaceNode: Boolean): String {
    val clean = rawTarget.trim()
    if (clean.isBlank()) return "about:blank"
    val low = clean.lowercase()
    if (low.startsWith("javascript:") || low.startsWith("data:") || low.startsWith("content:") || low.startsWith("intent:")) {
        return "about:blank"
    }
    if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("about:")) {
        return clean
    }
    if (hasLocalWorkspaceNode || low.startsWith("file://") || low.startsWith("sandbox://")) {
        return clean
    }
    // Bare domain / localhost auto-upgrade (U-16)
    val bareHost = clean.substringBefore('/').substringBefore('?').substringBefore('#')
    if (bareHost.equals("localhost", true) || bareHost.startsWith("localhost:", true) || bareHost.startsWith("127.0.0.1")) {
        return "http://$clean"
    }
    val looksLikeDomain = Regex("""^[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+(?::\d+)?(?:/.*)?$""").matches(clean)
    val knownLocalExt = setOf("html", "htm", "md", "txt", "json", "js", "ts", "kt", "py", "css", "svg", "png", "jpg", "jpeg", "webp", "gif", "csv", "xml", "yml", "yaml", "xlsx", "docx", "pdf")
    val lastDotExt = clean.substringAfterLast('.', "").lowercase()
    if (looksLikeDomain && (!clean.contains('/') && lastDotExt in knownLocalExt).not()) {
        return "https://$clean"
    }
    return clean
}

private fun resolveWorkspaceNodeForPreview(
    app: DraApp,
    rawClean: String,
    preferredWorkspaceId: String
): Pair<com.dra.app.harness.FsNode, String>? {
    val activeWsPath = runCatching { app.workspaces.activeDir().absolutePath }.getOrDefault("")
    val rel = resolveLocalWorkspacePreviewPath(rawClean, activeWsPath) ?: rawClean
    val candidates = LinkedHashSet<String>()
    if (preferredWorkspaceId.isNotBlank()) {
        candidates.add("ws/$preferredWorkspaceId/$rel")
    }
    candidates.add(rel)
    if (rawClean != rel) candidates.add(rawClean)
    for (c in candidates) {
        val n = app.workspaces.nodeFor(c)
        if (n != null && n.exists() && !n.isDir()) return n to c
    }
    // Safe read-only fallback across user workspaces (never escapes workspaces container)
    runCatching {
        for (ws in app.workspaces.listWorkspaces()) {
            if (ws.id == preferredWorkspaceId) continue
            val scoped = "ws/${ws.id}/$rel"
            val n = app.workspaces.nodeFor(scoped)
            if (n != null && n.exists() && !n.isDir()) return n to scoped
        }
    }
    return null
}

/**
 * Shared smart content loader for Drawork's built-in debugging browser:
 * supports remote URLs, localhost dev servers, workspace HTML, images, Markdown, Office docs, and source files.
 */
fun loadPreviewTargetIntoWebView(
    wv: WebView,
    rawTarget: String,
    app: DraApp,
    preferredWorkspaceId: String = ""
) {
    val rawClean = rawTarget.trim()
    val isExplicitRemote = rawClean.startsWith("http://", true) || rawClean.startsWith("https://", true) || rawClean.startsWith("about:", true)
    val resolvedHit = if (!isExplicitRemote) resolveWorkspaceNodeForPreview(app, rawClean, preferredWorkspaceId) else null
    val clean = normalizeMiniBrowserUrlOrLocal(resolvedHit?.second ?: rawClean, resolvedHit != null)
    val isRemoteOrAbout = clean.startsWith("http://", true) || clean.startsWith("https://", true) || clean.startsWith("about:", true)
    wv.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
    wv.settings.allowFileAccess = !isRemoteOrAbout
    wv.settings.allowFileAccessFromFileURLs = false
    wv.settings.allowUniversalAccessFromFileURLs = false
    if (isRemoteOrAbout) {
        wv.loadUrl(clean)
        return
    }
    val node = resolvedHit?.first ?: app.workspaces.nodeFor(clean)
    val baseDir = app.workspaces.activeDir()
    val base = "file://${baseDir.absolutePath}/"
    val ext = clean.substringBefore('#').substringBefore('?').substringAfterLast('.', "").lowercase()
    if (node == null || !node.exists()) {
        val esc = escapeHtml(clean)
        val notFoundMsg = if (com.dra.app.ui.S.lang(app) != "en") "文件不存在" else "File not found"
        val hintMsg = if (com.dra.app.ui.S.lang(app) != "en") {
            "请确认该文件已生成于当前工作区，或从本轮「产出文件」卡片直接打开。"
        } else {
            "Verify the file exists in this workspace, or open it from the Turn outputs card."
        }
        wv.loadDataWithBaseURL(
            base,
            "<html><body style='font-family:sans-serif;padding:24px;color:#333'><h3>$notFoundMsg</h3><p><code>$esc</code></p><p style='color:#666;font-size:13px'>$hintMsg</p></body></html>",
            "text/html",
            "utf-8",
            null
        )
        return
    }
    when (ext) {
        "html", "htm", "svg", "png", "jpg", "jpeg", "webp", "gif", "pdf" -> {
            // Serve via on-demand loopback HTTP server so relative CSS/JS/ES modules/SVG/images/fonts render completely!
            val loopbackUrl = com.dra.app.harness.LocalWorkspaceHttpServer.urlFor(app, clean)
            if (loopbackUrl != null) {
                wv.settings.useWideViewPort = true
                wv.settings.loadWithOverviewMode = true
                wv.settings.allowFileAccess = false
                wv.loadUrl(loopbackUrl)
                return
            }
            if (ext == "html" || ext == "htm" || ext == "svg") {
                val html = node.text().orEmpty()
                wv.loadDataWithBaseURL(base, html, if (ext == "svg") "image/svg+xml" else "text/html", "utf-8", null)
            } else {
                val bytes = node.bytes() ?: ByteArray(0)
                val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                val mime = if (ext == "jpg") "jpeg" else ext
                wv.loadDataWithBaseURL(
                    base,
                    "<html><body style='margin:0;background:#111;display:flex;align-items:center;justify-content:center;min-height:100vh'><img src='data:image/$mime;base64,$b64' style='max-width:100%;max-height:100vh;object-fit:contain'/></body></html>",
                    "text/html",
                    "utf-8",
                    null
                )
            }
        }
        "xlsx", "docx" -> {
            val bytes = node.bytes() ?: ByteArray(0)
            val parsed = runCatching {
                if (ext == "xlsx") com.dra.app.harness.DocParserEngine.parseXlsxStructured(bytes)
                else com.dra.app.harness.DocParserEngine.parseDocxStructured(bytes)
            }.getOrElse { "(unable to parse .$ext: ${it.message})" }
            val html = """
                <!doctype html>
                <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>
                  body{margin:0;padding:14px 16px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;background:#fff;color:#111;font-size:13px;line-height:1.55;}
                  .hdr{font-size:12px;color:#666;border-bottom:1px solid #eee;padding-bottom:8px;margin-bottom:10px;word-break:break-all;}
                  pre{margin:0;white-space:pre-wrap;word-break:break-word;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:12px;background:#f7f8fa;padding:12px;border-radius:10px;border:1px solid #eceef2;}
                </style></head>
                <body>
                  <div class="hdr">${escapeHtml(node.label)} · ${node.size()} B · ${ext.uppercase()}</div>
                  <pre>${escapeHtml(parsed)}</pre>
                </body></html>
            """.trimIndent()
            wv.loadDataWithBaseURL(base, html, "text/html", "utf-8", null)
        }
        else -> {
            val txt = node.text() ?: "(binary ${node.size()} bytes)"
            val escaped = escapeHtml(txt)
            val html = """
                <!doctype html>
                <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>
                  body{margin:0;padding:14px 16px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;background:#fff;color:#111;font-size:13px;line-height:1.55;}
                  .hdr{font-size:12px;color:#666;border-bottom:1px solid #eee;padding-bottom:8px;margin-bottom:10px;word-break:break-all;}
                  pre{margin:0;white-space:pre-wrap;word-break:break-word;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:12px;background:#f7f8fa;padding:12px;border-radius:10px;border:1px solid #eceef2;}
                </style></head>
                <body>
                  <div class="hdr">${escapeHtml(node.label)} · ${node.size()} B</div>
                  <pre>$escaped</pre>
                </body></html>
            """.trimIndent()
            wv.loadDataWithBaseURL(base, html, "text/html", "utf-8", null)
        }
    }
}

private fun escapeHtml(s: String): String = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

/**
 * In-app draggable, collapsible floating debug mini-browser overlay.
 * Allows inspecting live localhost / HTML / files / console logs without leaving the active chat.
 */
internal data class MiniPickedPayload(
    val kind: String, // "element" | "box" | "text"
    val selector: String,
    val tag: String,
    val originalText: String,
    val htmlSnippet: String,
    val color: String,
    val bgColor: String,
    val fontSizePx: Int,
    val hidden: Boolean,
    val summary: String,
    val anchorBox: NormalizedBox? = null,
    val domAnchored: Boolean = false
)

internal data class NormalizedBox(
    val leftRatio: Float,
    val topRatio: Float,
    val rightRatio: Float,
    val bottomRatio: Float
) {
    val widthFrac: Float get() = (rightRatio - leftRatio).coerceIn(0f, 1f)
    val heightFrac: Float get() = (bottomRatio - topRatio).coerceIn(0f, 1f)

    fun regionTag(zh: Boolean = com.dra.app.ui.S.lang() != "en"): String {
        val x1 = (leftRatio * 100f).roundToInt()
        val y1 = (topRatio * 100f).roundToInt()
        val w = (widthFrac * 100f).roundToInt().coerceAtLeast(1)
        val h = (heightFrac * 100f).roundToInt().coerceAtLeast(1)
        val prefix = if (zh) "视口区域" else "Region"
        return "$prefix($x1%,$y1% · ${w}%×${h}%)"
    }
}

internal fun computeNormalizedBox(
    start: Offset,
    end: Offset,
    widthPx: Float,
    heightPx: Float
): NormalizedBox {
    val safeW = widthPx.coerceAtLeast(1f)
    val safeH = heightPx.coerceAtLeast(1f)
    val l = (min(start.x, end.x) / safeW).coerceIn(0f, 1f)
    val t = (min(start.y, end.y) / safeH).coerceIn(0f, 1f)
    val r = (max(start.x, end.x) / safeW).coerceIn(0f, 1f)
    val b = (max(start.y, end.y) / safeH).coerceIn(0f, 1f)
    return NormalizedBox(l, t, r, b)
}

internal fun unwrapJsEvalString(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
    if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2) {
        return (JsonCodec.parseOrNull(trimmed) as? String) ?: trimmed
    }
    return trimmed
}

internal fun mergeBoxPayloadWithRegion(
    rawEvalResult: String?,
    box: NormalizedBox,
    zh: Boolean = com.dra.app.ui.S.lang() != "en"
): MiniPickedPayload {
    val unwrapped = unwrapJsEvalString(rawEvalResult)
    val parsed = unwrapped?.let { parsePickedPayload(it) }
    val regionTag = box.regionTag(zh = zh)
    if (parsed != null) {
        if (parsed.kind == "element") return parsed.copy(anchorBox = parsed.anchorBox ?: box)
        val mergedSelector = if (parsed.selector.isBlank() || parsed.selector == "viewport-region") {
            regionTag
        } else {
            "${parsed.selector} · $regionTag"
        }
        val mergedSummary = if (parsed.summary.isBlank()) regionTag else "${parsed.summary} · $regionTag"
        return parsed.copy(
            kind = "box",
            selector = mergedSelector,
            summary = mergedSummary,
            anchorBox = parsed.anchorBox ?: box
        )
    }
    return MiniPickedPayload(
        kind = "box",
        selector = regionTag,
        tag = "region",
        originalText = "",
        htmlSnippet = "",
        color = "",
        bgColor = "",
        fontSizePx = 14,
        hidden = false,
        summary = if (zh) "已框选 $regionTag" else "Selected $regionTag",
        anchorBox = box,
        domAnchored = false
    )
}

internal val DRA_INSPECTOR_JS = """
(() => {
  if (!window.__draInspectorInit) {
    window.__draInspectorInit = true;
    window.__draMode = 'browse';

    function getCssPath(el) {
      if (!el || el.nodeType !== 1) return '';
      if (el.id) return '#' + el.id;
      const parts = [];
      let cur = el;
      while (cur && cur.nodeType === 1 && parts.length < 5) {
        let s = cur.tagName.toLowerCase();
        if (cur.id) { parts.unshift('#' + cur.id); break; }
        const cls = (typeof cur.className === 'string' ? cur.className : '').trim().split(/\s+/).filter(Boolean).slice(0, 2);
        if (cls.length) s += '.' + cls.join('.');
        else if (cur.parentElement) {
          const siblings = Array.from(cur.parentElement.children).filter(c => c.tagName === cur.tagName);
          if (siblings.length > 1) s += ':nth-of-type(' + (siblings.indexOf(cur) + 1) + ')';
        }
        parts.unshift(s);
        cur = cur.parentElement;
      }
      return parts.join(' > ');
    }

    function clearHighlight() {
      document.querySelectorAll('[data-dra-target]').forEach(n => {
        n.style.outline = n.getAttribute('data-dra-prev-outline') || '';
        n.style.outlineOffset = '';
        n.removeAttribute('data-dra-target');
        n.removeAttribute('data-dra-prev-outline');
      });
      const ov = document.getElementById('__dra_sel_overlay');
      if (ov && ov.parentNode) ov.parentNode.removeChild(ov);
    }

    function showDocOverlay(docLeft, docTop, w, h) {
      let ov = document.getElementById('__dra_sel_overlay');
      if (!ov) {
        ov = document.createElement('div');
        ov.id = '__dra_sel_overlay';
        ov.style.position = 'absolute';
        ov.style.pointerEvents = 'none';
        ov.style.zIndex = '2147483645';
        ov.style.border = '2px dashed #E05A47';
        ov.style.background = 'rgba(224,90,71,0.14)';
        ov.style.borderRadius = '8px';
        ov.style.boxSizing = 'border-box';
        ov.style.boxShadow = '0 0 0 1px rgba(255,255,255,0.65)';
        document.body && document.body.appendChild(ov);
      }
      ov.style.left = Math.max(0, docLeft) + 'px';
      ov.style.top = Math.max(0, docTop) + 'px';
      ov.style.width = Math.max(10, w) + 'px';
      ov.style.height = Math.max(10, h) + 'px';
    }

    window.__draClearSelection = function() { clearHighlight(); };

    window.__draPulseSelector = function(sel) {
      try {
        if (!document.getElementById('__dra_pulse_css')) {
          const st = document.createElement('style');
          st.id = '__dra_pulse_css';
          st.textContent = '@keyframes __draPulse{0%{box-shadow:0 0 0 0 rgba(224,90,71,0.75);outline:2px solid #E05A47;}60%{box-shadow:0 0 0 10px rgba(224,90,71,0.0);outline:2px solid #E05A47;}100%{box-shadow:0 0 0 0 rgba(224,90,71,0);outline:none;}}';
          document.head && document.head.appendChild(st);
        }
        let target = null;
        if (sel) {
          const firstSel = String(sel).split('|')[0].trim();
          try { target = document.querySelector(firstSel); } catch(_) {}
        }
        if (!target) target = document.body;
        if (target && target.style) {
          const prevAnim = target.style.animation || '';
          target.style.animation = '__draPulse 1.6s ease-out 1';
          setTimeout(function() { target.style.animation = prevAnim; }, 1700);
        }
      } catch(_) {}
    };

    function markElement(el) {
      clearHighlight();
      if (!el || el.nodeType !== 1) return;
      el.setAttribute('data-dra-prev-outline', el.style.outline || '');
      el.setAttribute('data-dra-target', '1');
      el.style.outline = '2px dashed #E05A47';
      el.style.outlineOffset = '2px';
    }

    function buildElementPayload(el) {
      markElement(el);
      const cs = window.getComputedStyle(el);
      const fs = parseInt(cs.fontSize || '14', 10) || 14;
      const clone = el.cloneNode(true);
      clone.removeAttribute('data-dra-target');
      clone.removeAttribute('data-dra-prev-outline');
      const r = el.getBoundingClientRect();
      const vw = Math.max(window.innerWidth || document.documentElement.clientWidth || 1, 1);
      const vh = Math.max(window.innerHeight || document.documentElement.clientHeight || 1, 1);
      const elType = String(el.type || '').toLowerCase();
      const ac = String(el.getAttribute('autocomplete') || '').toLowerCase();
      const nm = String((el.name || '') + ' ' + (el.id || '')).toLowerCase();
      const isSecretField = elType === 'password' || ac.indexOf('one-time') >= 0 || ac.indexOf('cc-') >= 0 || /(password|passwd|otp|verification|cvv|cardnumber|card-number|pin)/.test(nm);
      const safeText = isSecretField
        ? ('[REDACTED len=' + String((el.value || '').length) + ']')
        : (el.innerText || el.value || el.alt || '').trim().slice(0, 500);
      if (isSecretField && clone.removeAttribute) { clone.removeAttribute('value'); }
      return {
        kind: 'element',
        selector: getCssPath(el),
        tag: (el.tagName || '').toLowerCase(),
        originalText: safeText,
        htmlSnippet: isSecretField ? ('<' + (el.tagName || '').toLowerCase() + ' type="' + elType + '" value="[REDACTED]" />') : (clone.outerHTML || '').slice(0, 600),
        color: cs.color || '',
        bgColor: cs.backgroundColor || '',
        fontSizePx: fs,
        hidden: cs.display === 'none' || el.style.display === 'none',
        summary: '<' + (el.tagName || '').toLowerCase() + '> ' + safeText.slice(0, 48),
        leftRatio: Math.max(0, Math.min(1, r.left / vw)),
        topRatio: Math.max(0, Math.min(1, r.top / vh)),
        rightRatio: Math.max(0, Math.min(1, r.right / vw)),
        bottomRatio: Math.max(0, Math.min(1, r.bottom / vh)),
        domAnchored: true
      };
    }

    function emitElement(el) {
      DraBridge.onPayload(JSON.stringify(buildElementPayload(el)));
    }

    window.__draInspectRegion = function(x1Ratio, y1Ratio, x2Ratio, y2Ratio) {
      const vw = Math.max(window.innerWidth || document.documentElement.clientWidth || 1, 1);
      const vh = Math.max(window.innerHeight || document.documentElement.clientHeight || 1, 1);
      const minX = Math.max(0, Math.min(x1Ratio, x2Ratio) * vw);
      const maxX = Math.min(vw, Math.max(x1Ratio, x2Ratio) * vw);
      const minY = Math.max(0, Math.min(y1Ratio, y2Ratio) * vh);
      const maxY = Math.min(vh, Math.max(y1Ratio, y2Ratio) * vh);
      if ((maxX - minX) < 12 && (maxY - minY) < 12) {
        const cx = (minX + maxX) / 2;
        const cy = (minY + maxY) / 2;
        const hitEl = document.elementFromPoint(cx, cy);
        if (hitEl) return JSON.stringify(buildElementPayload(hitEl));
      }
      // Anchor selection box into document coordinates so scrolling/resizing never detaches it from page content
      const scrollX = window.scrollX || document.documentElement.scrollLeft || 0;
      const scrollY = window.scrollY || document.documentElement.scrollTop || 0;
      showDocOverlay(minX + scrollX, minY + scrollY, maxX - minX, maxY - minY);

      const candidates = [];
      const all = document.body ? document.body.querySelectorAll('*') : [];
      for (const el of all) {
        if (el.id === '__dra_sel_overlay') continue;
        const tag = (el.tagName || '').toUpperCase();
        if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'META' || tag === 'LINK') continue;
        const r = el.getBoundingClientRect();
        if (r.width <= 1 || r.height <= 1) continue;
        if (r.width >= vw * 0.96 && r.height >= vh * 0.96) continue;
        const cs = window.getComputedStyle(el);
        if (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
        const inter = !(r.right < minX || r.left > maxX || r.bottom < minY || r.top > maxY);
        if (!inter) continue;
        const ownText = Array.from(el.childNodes).filter(n => n.nodeType === 3).map(n => n.textContent.trim()).join(' ').trim();
        const isSemantic = /^(IMG|SVG|CANVAS|VIDEO|BUTTON|INPUT|TEXTAREA|SELECT|A|H[1-6]|P|SPAN|LI|CODE|PRE|LABEL)$/i.test(tag);
        const hasVisibleBox = (cs.backgroundColor && cs.backgroundColor !== 'rgba(0, 0, 0, 0)' && cs.backgroundColor !== 'transparent') || parseFloat(cs.borderTopWidth || '0') > 0;
        if (ownText || isSemantic || (el.children.length <= 2 && hasVisibleBox)) {
          candidates.push(el);
        }
      }
      const compact = candidates.filter(el => !candidates.some(other => other !== el && el.contains(other) && other.children.length === 0 && candidates.length > 3));
      const pickedEls = (compact.length ? compact : candidates).slice(0, 12);
      const texts = pickedEls.map(e => (e.innerText || e.value || e.alt || e.getAttribute('aria-label') || '').trim()).filter(Boolean);
      const selectors = pickedEls.map(getCssPath).filter(Boolean);
      const snippet = pickedEls.slice(0, 4).map(e => {
        const c = e.cloneNode(true);
        c.removeAttribute('data-dra-target');
        c.removeAttribute('data-dra-prev-outline');
        return c.outerHTML;
      }).join('\n').slice(0, 700);
      return JSON.stringify({
        kind: 'box',
        selector: Array.from(new Set(selectors)).slice(0, 3).join(' | ') || 'viewport-region',
        tag: 'region',
        originalText: Array.from(new Set(texts)).join('\n').slice(0, 500),
        htmlSnippet: snippet,
        color: '',
        bgColor: '',
        fontSizePx: 14,
        hidden: false,
        summary: pickedEls.length
          ? (window.__draLang === 'en' ? ('Selected ' + pickedEls.length + ' elements') : ('框选 ' + pickedEls.length + ' 个元素'))
          : (window.__draLang === 'en' ? 'Viewport selection' : '视口选区'),
        leftRatio: Math.min(x1Ratio, x2Ratio),
        topRatio: Math.min(y1Ratio, y2Ratio),
        rightRatio: Math.max(x1Ratio, x2Ratio),
        bottomRatio: Math.max(y1Ratio, y2Ratio),
        domAnchored: true
      });
    };

    window.__draSetMode = function(mode, lang) {
      window.__draMode = mode || 'browse';
      if (lang) window.__draLang = lang;
      if (mode === 'browse') clearHighlight();
    };

    window.__draApplyEdit = function(newText, colorHex, bgHex, fontSizePx, hidden) {
      const el = document.querySelector('[data-dra-target="1"]');
      if (!el) return false;
      if (typeof newText === 'string' && el.children.length === 0) {
        el.textContent = newText;
      } else if (typeof newText === 'string' && newText !== (el.innerText || '').trim()) {
        el.innerText = newText;
      }
      if (colorHex) el.style.color = colorHex;
      if (bgHex) el.style.backgroundColor = bgHex;
      if (fontSizePx && fontSizePx > 0) el.style.fontSize = fontSizePx + 'px';
      el.style.display = hidden ? 'none' : '';
      return true;
    };

    document.addEventListener('click', function(e) {
      if (window.__draMode !== 'click') return;
      e.preventDefault();
      e.stopPropagation();
      emitElement(e.target);
    }, true);

    let selTimer = null;
    document.addEventListener('selectionchange', function() {
      if (window.__draMode === 'box') return;
      clearTimeout(selTimer);
      selTimer = setTimeout(function() {
        const sel = window.getSelection ? window.getSelection() : null;
        const txt = sel ? sel.toString().trim() : '';
        if (txt.length >= 2) {
          let el = sel.anchorNode ? (sel.anchorNode.nodeType === 1 ? sel.anchorNode : sel.anchorNode.parentElement) : null;
          DraBridge.onPayload(JSON.stringify({
            kind: 'text',
            selector: el ? getCssPath(el) : '',
            tag: el && el.tagName ? el.tagName.toLowerCase() : 'text',
            originalText: txt.slice(0, 500),
            htmlSnippet: el ? (el.outerHTML || '').slice(0, 500) : '',
            color: '',
            bgColor: '',
            fontSizePx: 14,
            hidden: false,
            summary: (window.__draLang === 'en' ? 'Selected text: ' : '选中文字: ') + txt.slice(0, 42)
          }));
        }
      }, 320);
    }, false);
  }
})();
""".trimIndent()

internal fun parsePickedPayload(rawJson: String): MiniPickedPayload? {
    val m = JsonCodec.parseMap(rawJson)
    val kind = HarnessCore.mapStr(m, "kind")
    if (kind.isBlank()) return null
    val l = (m["leftRatio"] as? Number)?.toFloat()
    val t = (m["topRatio"] as? Number)?.toFloat()
    val r = (m["rightRatio"] as? Number)?.toFloat()
    val b = (m["bottomRatio"] as? Number)?.toFloat()
    val anchor = if (l != null && t != null && r != null && b != null) {
        NormalizedBox(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    } else null
    return MiniPickedPayload(
        kind = kind,
        selector = HarnessCore.mapStr(m, "selector"),
        tag = HarnessCore.mapStr(m, "tag"),
        originalText = HarnessCore.mapStr(m, "originalText"),
        htmlSnippet = HarnessCore.mapStr(m, "htmlSnippet"),
        color = HarnessCore.mapStr(m, "color"),
        bgColor = HarnessCore.mapStr(m, "bgColor"),
        fontSizePx = HarnessCore.mapInt(m, "fontSizePx", 14).coerceIn(8, 72),
        hidden = HarnessCore.mapBool(m, "hidden", false),
        summary = HarnessCore.mapStr(m, "summary"),
        anchorBox = anchor,
        domAnchored = HarnessCore.mapBool(m, "domAnchored", false)
    )
}
