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
                  var txt = (el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('title') || '').replace(/\s+/g,' ').trim().slice(0, 80);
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
 * Shared smart content loader for Drawork's built-in debugging browser:
 * supports remote URLs, localhost dev servers, workspace HTML, images, Markdown, and source files.
 */
fun loadPreviewTargetIntoWebView(wv: WebView, rawTarget: String, app: DraApp) {
    val clean = rawTarget.trim()
    val isRemoteOrAbout = clean.startsWith("http://", true) || clean.startsWith("https://", true) || clean.startsWith("about:")
    wv.settings.allowFileAccess = !isRemoteOrAbout
    wv.settings.allowFileAccessFromFileURLs = false
    wv.settings.allowUniversalAccessFromFileURLs = false
    if (isRemoteOrAbout) {
        wv.loadUrl(clean)
        return
    }
    val node = app.workspaces.nodeFor(clean)
    val baseDir = app.workspaces.activeDir()
    val base = "file://${baseDir.absolutePath}/"
    val ext = clean.substringAfterLast('.', "").lowercase()
    if (node == null || !node.exists()) {
        val esc = escapeHtml(clean)
        val notFoundMsg = if (com.dra.app.ui.S.lang(app) != "en") "文件不存在" else "File not found"
        wv.loadDataWithBaseURL(
            base,
            "<html><body style='font-family:sans-serif;padding:24px;color:#333'><h3>$notFoundMsg</h3><p><code>$esc</code></p></body></html>",
            "text/html",
            "utf-8",
            null
        )
        return
    }
    when (ext) {
        "html", "htm", "svg" -> {
            val html = node.text().orEmpty()
            wv.loadDataWithBaseURL(base, html, if (ext == "svg") "image/svg+xml" else "text/html", "utf-8", null)
        }
        "png", "jpg", "jpeg", "webp", "gif" -> {
            val raw = (node as? com.dra.app.harness.FileNode)?.rawFile()
            if (raw != null && raw.isFile) {
                val imgUrl = Uri.fromFile(raw).toString()
                wv.loadDataWithBaseURL(
                    base,
                    "<html><body style='margin:0;background:#111;display:flex;align-items:center;justify-content:center;min-height:100vh'><img src='$imgUrl' style='max-width:100%;max-height:100vh;object-fit:contain'/></body></html>",
                    "text/html",
                    "utf-8",
                    null
                )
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

private val DRA_INSPECTOR_JS = """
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
      return {
        kind: 'element',
        selector: getCssPath(el),
        tag: (el.tagName || '').toLowerCase(),
        originalText: (el.innerText || el.value || el.alt || '').trim().slice(0, 500),
        htmlSnippet: (clone.outerHTML || '').slice(0, 600),
        color: cs.color || '',
        bgColor: cs.backgroundColor || '',
        fontSizePx: fs,
        hidden: cs.display === 'none' || el.style.display === 'none',
        summary: '<' + (el.tagName || '').toLowerCase() + '> ' + (el.innerText || el.value || el.alt || '').trim().slice(0, 48),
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
        summary: pickedEls.length ? ('框选 ' + pickedEls.length + ' 个元素') : '视口选区',
        leftRatio: Math.min(x1Ratio, x2Ratio),
        topRatio: Math.min(y1Ratio, y2Ratio),
        rightRatio: Math.max(x1Ratio, x2Ratio),
        bottomRatio: Math.max(y1Ratio, y2Ratio),
        domAnchored: true
      });
    };

    window.__draSetMode = function(mode) {
      window.__draMode = mode || 'browse';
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
            summary: '选中文字: ' + txt.slice(0, 42)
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
    val consoleLogs = remember { mutableStateListOf<String>() }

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
        wv.evaluateJavascript("window.__draSetMode && window.__draSetMode(${JsonCodec.write(interactMode)});", null)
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

                        // Secondary tools bar: URL + Reload + Popout
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.card2)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Lu.ArrowLeft,
                                contentDescription = "Back",
                                tint = skin.ink,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { webViewRef?.takeIf { it.canGoBack() }?.goBack() }
                            )
                            Icon(
                                Lu.RefreshCw,
                                contentDescription = "Reload",
                                tint = skin.ink,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable {
                                        if (activeTarget.startsWith("http", true)) webViewRef?.reload() else reloadNonce++
                                    }
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(skin.paper)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(9.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                BasicTextField(
                                    value = urlInput,
                                    onValueChange = { urlInput = it },
                                    singleLine = true,
                                    textStyle = T.micro.copy(color = skin.ink),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = {
                                        activeTarget = urlInput.trim()
                                        st.miniBrowserTarget = activeTarget
                                        reloadNonce++
                                    }),
                                    cursorBrush = SolidColor(skin.btn),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Surface(
                                onClick = {
                                    activeTarget = urlInput.trim()
                                    st.miniBrowserTarget = activeTarget
                                    reloadNonce++
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = skin.btn
                            ) {
                                Txt(
                                    value = "Go",
                                    style = T.microBold,
                                    color = skin.on,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Icon(
                                Lu.ExternalLink,
                                contentDescription = "Popout",
                                tint = skin.sub,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { st.launchSystemSmallBrowser(activeTarget) }
                            )
                        }

                        // Inspect / Edit / Free-Select Mode Switcher Strip + Undo
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.card2)
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MiniModeChip(
                                label = if (zh) "浏览" else "Browse",
                                active = interactMode == "browse",
                                onClick = {
                                    interactMode = "browse"
                                    picked = null
                                    confirmedBox = null
                                }
                            )
                            MiniModeChip(
                                label = if (zh) "点选编辑" else "Pick Edit",
                                active = interactMode == "click",
                                onClick = {
                                    interactMode = "click"
                                    st.showToast(if (zh) "点选模式：点元素即在上方弹出 AI 修改窗" else "Tap any element to edit")
                                }
                            )
                            MiniModeChip(
                                label = if (zh) "自由框选" else "Box Select",
                                active = interactMode == "box",
                                onClick = {
                                    interactMode = "box"
                                    st.showToast(if (zh) "框选模式：拖动框出区域，松手在上方直接调用 AI 修改" else "Drag rectangle on page")
                                }
                            )
                            if (canUndoLocal) {
                                MiniModeChip(
                                    label = if (zh) "↶ 撤销修改" else "↶ Undo",
                                    active = false,
                                    onClick = { st.undoMiniBrowserEdit(activeTarget) }
                                )
                            }
                            MiniModeChip(
                                label = "Console(${consoleLogs.size})",
                                active = showConsole,
                                onClick = { showConsole = !showConsole }
                            )
                        }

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
                                        settings.domStorageEnabled = true
                                        settings.allowFileAccess = false
                                        settings.allowFileAccessFromFileURLs = false
                                        settings.allowUniversalAccessFromFileURLs = false
                                        settings.builtInZoomControls = true
                                        settings.displayZoomControls = false
                                        addJavascriptInterface(object {
                                            @JavascriptInterface
                                            fun onPayload(jsonStr: String) {
                                                mainHandler.post {
                                                    // 仅在用户主动处于点选/框选交互态或本地工作区页面时接受回调，防外站伪造
                                                    if (latestInteractMode == "browse") return@post
                                                    val p = parsePickedPayload(jsonStr.take(64_000)) ?: return@post
                                                    applyPickedPayload(p)
                                                }
                                            }

                                            @JavascriptInterface
                                            fun onElementPicked(info: String) {
                                                mainHandler.post {
                                                    if (latestInteractMode == "browse") return@post
                                                    st.previewPickedElement = info.take(240)
                                                }
                                            }
                                        }, "DraBridge")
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
                                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                                val u = request?.url?.toString().orEmpty()
                                                if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                                    view?.settings?.allowFileAccess = false
                                                    view?.settings?.allowFileAccessFromFileURLs = false
                                                    view?.settings?.allowUniversalAccessFromFileURLs = false
                                                    urlInput = u
                                                    return false
                                                }
                                                return !u.startsWith("about:", true) && !u.startsWith("file://", true)
                                            }

                                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                                if (url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                                                    view?.settings?.allowFileAccess = false
                                                }
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                if (!url.isNullOrBlank() && !url.startsWith("data:") && !url.startsWith("file://")) {
                                                    urlInput = url
                                                }
                                                view?.evaluateJavascript(DRA_INSPECTOR_JS, null)
                                                view?.evaluateJavascript(
                                                    "window.__draSetMode && window.__draSetMode(${JsonCodec.write(latestInteractMode)});",
                                                    null
                                                )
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
                                    val key = "$activeTarget#$reloadNonce#${st.miniBrowserNonce}"
                                    if (wv.tag != key) {
                                        wv.tag = key
                                        loadPreviewTargetIntoWebView(wv, activeTarget, st.app)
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
                                    // Draw live drag box; after release, prefer DOM-anchored overlay (immune to scroll/resize), fall back to Compose box if cross-origin
                                    val boxToDraw = activeDragBox ?: if (picked?.domAnchored == true) null else confirmedBox
                                    if (boxToDraw != null && viewportSizePx.width > 0 && viewportSizePx.height > 0) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val left = boxToDraw.leftRatio * size.width
                                            val top = boxToDraw.topRatio * size.height
                                            val w = (boxToDraw.widthFrac * size.width).coerceAtLeast(8f)
                                            val h = (boxToDraw.heightFrac * size.height).coerceAtLeast(8f)
                                            val corner = CornerRadius(12f, 12f)
                                            drawRoundRect(
                                                color = Color(0x24E05A47),
                                                topLeft = Offset(left, top),
                                                size = Size(w, h),
                                                cornerRadius = corner
                                            )
                                            drawRoundRect(
                                                color = Color(0xFFE05A47),
                                                topLeft = Offset(left, top),
                                                size = Size(w, h),
                                                cornerRadius = corner,
                                                style = Stroke(
                                                    width = 3.5f,
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                                )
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

                            // Floating interactive AI edit popup anchored directly ABOVE the selection (zero WebView height shift!)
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
                                                val wv = webViewRef
                                                wv?.evaluateJavascript(
                                                    "window.__draApplyEdit && window.__draApplyEdit(${JsonCodec.write(editTextVal)}, ${JsonCodec.write(editColorHex)}, ${JsonCodec.write(editBgHex)}, $editFontPx, $editHidden);",
                                                    null
                                                )
                                            },
                                            onSaveToSource = {
                                                val wv = webViewRef
                                                wv?.evaluateJavascript(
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

                            // Floating Live AI Edit Progress & One-Tap Undo Pill at bottom of viewport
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

                        // Collapsible live Console log panel
                        AnimatedVisibility(visible = showConsole) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 128.dp)
                                    .background(skin.band)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Txt(
                                        value = "Console (${consoleLogs.size})",
                                        style = T.microBold,
                                        color = skin.bandInk,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Txt(
                                        value = if (zh) "清空" else "Clear",
                                        style = T.micro,
                                        color = skin.bandInk.copy(0.75f),
                                        modifier = Modifier.clickable { consoleLogs.clear() }
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                if (consoleLogs.isEmpty()) {
                                    Txt(
                                        value = if (zh) "暂无前端 console 输出" else "No console output yet",
                                        style = T.micro,
                                        color = skin.bandInk.copy(0.65f)
                                    )
                                } else {
                                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 90.dp)) {
                                        items(consoleLogs) { logLine ->
                                            Txt(
                                                value = logLine,
                                                style = T.mono,
                                                color = skin.bandInk.copy(0.9f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom free-resize bar with size indicator & corner grip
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
            Surface(
                onClick = { st.miniBrowserMinimized = false },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 152.dp)
                    .pressDetent(targetScale = 0.94f),
                shape = RoundedCornerShape(999.dp),
                color = skin.band,
                border = BorderStroke(1.dp, if (aiEditingNow) skin.accent else skin.hair2),
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (aiEditingNow) {
                        DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                    } else {
                        Icon(Lu.Globe, contentDescription = null, tint = skin.bandInk, modifier = Modifier.size(15.dp))
                    }
                    Txt(
                        value = if (aiEditingNow) {
                            if (zh) "小窗后台执行中" else "Running in bg"
                        } else {
                            pageTitle.take(18).ifBlank { if (zh) "调试小窗" else "Browser" }
                        },
                        style = T.microBold,
                        color = skin.bandInk
                    )
                    Icon(
                        Lu.X,
                        contentDescription = "Close",
                        tint = skin.bandInk.copy(0.75f),
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { st.closeMiniBrowser() }
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniModeChip(label: String, active: Boolean, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) skin.accent else skin.card)
            .border(0.75.dp, if (active) skin.accent else skin.hair, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Txt(value = label, style = T.microBold, color = if (active) skin.on else skin.ink)
    }
}

@Composable
private fun MiniBrowserSelectionDrawer(
    sel: MiniPickedPayload,
    zh: Boolean,
    activeTab: String,
    onTabChange: (String) -> Unit,
    editText: String,
    onEditTextChange: (String) -> Unit,
    editColorHex: String,
    onColorChange: (String) -> Unit,
    editBgHex: String,
    onBgChange: (String) -> Unit,
    editFontPx: Int,
    onFontPxChange: (Int) -> Unit,
    editHidden: Boolean,
    onHiddenToggle: () -> Unit,
    aiInstruction: String,
    onAiInstructionChange: (String) -> Unit,
    onPreviewDom: () -> Unit,
    onSaveToSource: () -> Unit,
    onSendToAi: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(skin.card)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(
                value = sel.summary.ifBlank { sel.selector },
                style = T.microBold,
                color = skin.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (sel.kind == "element") {
                MiniModeChip(label = if (zh) "直改" else "Edit", active = activeTab == "direct") { onTabChange("direct") }
            }
            MiniModeChip(label = if (zh) "让 AI 改" else "Ask AI", active = activeTab == "ai") { onTabChange("ai") }
            Icon(Lu.X, contentDescription = "Clear", tint = skin.sub, modifier = Modifier.size(15.dp).clickable(onClick = onDismiss))
        }

        if (activeTab == "direct" && sel.kind == "element") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(skin.paper)
                        .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    BasicTextField(
                        value = editText,
                        onValueChange = {
                            onEditTextChange(it)
                            onPreviewDom()
                        },
                        singleLine = true,
                        textStyle = T.micro.copy(color = skin.ink),
                        cursorBrush = SolidColor(skin.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                MiniModeChip(label = if (editHidden) "已隐藏" else "隐藏", active = editHidden) {
                    onHiddenToggle()
                    onPreviewDom()
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Txt(value = if (zh) "字号:${editFontPx}px" else "Size:${editFontPx}px", style = T.micro, color = skin.sub)
                MiniModeChip(label = "A-", active = false) { onFontPxChange(editFontPx - 2); onPreviewDom() }
                MiniModeChip(label = "A+", active = false) { onFontPxChange(editFontPx + 2); onPreviewDom() }
                listOf("#18181B", "#E05A47", "#2563EB", "#16A34A", "#FFFFFF").forEach { hex ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .border(if (editColorHex == hex) 2.dp else 1.dp, if (editColorHex == hex) skin.accent else skin.hair, CircleShape)
                            .clickable { onColorChange(hex); onPreviewDom() }
                    )
                }
                MiniModeChip(label = if (zh) "蓝底" else "Blue", active = editBgHex == "#DBEAFE") {
                    onBgChange(if (editBgHex == "#DBEAFE") "" else "#DBEAFE"); onPreviewDom()
                }
                Spacer(Modifier.width(4.dp))
                Surface(onClick = onSaveToSource, shape = RoundedCornerShape(8.dp), color = skin.btn) {
                    Txt(value = if (zh) "写入源码" else "Write Code", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val quickList = if (zh) {
                    listOf("修改这里文案", "优化排版与配色", "改成更醒目的按钮/卡片", "删掉这一块")
                } else {
                    listOf("Update copy here", "Refine layout & colors", "Highlight as CTA card", "Remove block")
                }
                quickList.forEach { quick ->
                    MiniModeChip(label = quick, active = false) {
                        onAiInstructionChange(quick)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(skin.paper)
                        .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    if (aiInstruction.isEmpty()) {
                        Txt(value = if (zh) "输入希望 AI 如何修改此处…" else "Tell AI what to change here...", style = T.micro, color = skin.faint)
                    }
                    BasicTextField(
                        value = aiInstruction,
                        onValueChange = onAiInstructionChange,
                        singleLine = true,
                        textStyle = T.micro.copy(color = skin.ink),
                        cursorBrush = SolidColor(skin.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Surface(
                    onClick = {
                        val fallback = if (zh) "请根据上下文优化此处内容与样式" else "Refine the content and styling of this selected region"
                        onSendToAi(aiInstruction.ifBlank { fallback })
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = skin.btn
                ) {
                    Txt(
                        value = if (zh) "发给 AI" else "Send AI",
                        style = T.microBold,
                        color = skin.on,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniHeaderBtn(label: String, active: Boolean = false, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) skin.bandInk.copy(0.24f) else skin.bandInk.copy(0.13f))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Txt(value = label, style = T.microBold, color = skin.bandInk)
    }
}
