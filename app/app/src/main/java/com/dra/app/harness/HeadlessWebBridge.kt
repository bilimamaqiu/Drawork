package com.dra.app.harness

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class HeadlessVideoExtract(
    val ok: Boolean,
    val finalUrl: String = "",
    val title: String = "",
    val author: String = "",
    val desc: String = "",
    val videoUrl: String = "",
    val coverUrl: String = "",
    val durationSec: Long = 0L,
    val error: String = ""
)

/**
 * Offscreen headless WebView automation & extraction engine.
 * Runs pure JS/DOM actions (`load`, `inspect`, `click`, `type`, `scroll`, `eval`)
 * without needing any visible window or screen-coordinate taps — works even while
 * the user minimizes small windows or switches to other apps.
 */
object HeadlessWebBridge {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val opLock = ReentrantLock()
    @Volatile
    private var appCtx: Context? = null
    @Volatile
    private var webView: WebView? = null
    @Volatile
    private var currentUrl: String = ""
    private val idleCleanupRunnable = Runnable {
        if (opLock.tryLock()) {
            try {
                val wv = webView
                webView = null
                currentUrl = ""
                if (wv != null) {
                    runCatching {
                        wv.stopLoading()
                        wv.loadUrl("about:blank")
                        wv.destroy()
                    }
                }
            } finally {
                opLock.unlock()
            }
        }
    }

    private fun scheduleIdleCleanup() {
        mainHandler.removeCallbacks(idleCleanupRunnable)
        mainHandler.postDelayed(idleCleanupRunnable, 60_000L)
    }

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun hasSession(): Boolean = webView != null && currentUrl.isNotBlank()

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebViewOnMain(): WebView? {
        webView?.let { return it }
        val ctx = appCtx ?: return null
        val wv = WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.allowFileAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            // Lay out a realistic mobile viewport offscreen so responsive DOM & getBoundingClientRect work accurately
            layout(0, 0, 1080, 1920)
        }
        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }
        webView = wv
        return wv
    }

    fun loadUrlSync(url: String, timeoutMs: Long = 9000L, settleDelayMs: Long = 800L): Pair<Boolean, String> {
        if (Looper.myLooper() == Looper.getMainLooper()) return false to "Cannot block main thread"
        val target = HarnessCore.safeUrl(url.trim()) ?: return false to "Invalid or blocked URL"
        return opLock.withLock {
            mainHandler.removeCallbacks(idleCleanupRunnable)
            val latch = CountDownLatch(1)
            val finished = AtomicBoolean(false)
            val finalUrlRef = AtomicReference(target)
            val errRef = AtomicReference("")

            mainHandler.post {
                val wv = ensureWebViewOnMain()
                if (wv == null) {
                    errRef.set("Headless WebView context not initialized")
                    latch.countDown()
                    return@post
                }
                wv.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val u = request?.url?.toString().orEmpty()
                        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
                            return true
                        }
                        if (HarnessCore.safeUrl(u) == null) return true
                        return false
                    }

                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                        if (!loadedUrl.isNullOrBlank()) {
                            finalUrlRef.set(loadedUrl)
                            currentUrl = loadedUrl
                        }
                        if (finished.compareAndSet(false, true)) {
                            mainHandler.postDelayed({ latch.countDown() }, settleDelayMs)
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: android.webkit.RenderProcessGoneDetail?
                    ): Boolean {
                        if (webView === view) webView = null
                        runCatching { view?.destroy() }
                        errRef.set("WebView renderer process terminated")
                        if (finished.compareAndSet(false, true)) latch.countDown()
                        return true
                    }
                }
                currentUrl = target
                runCatching { wv.loadUrl(target) }.onFailure { e ->
                    errRef.set(e.message ?: "loadUrl failed")
                    latch.countDown()
                }
            }
            runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
            scheduleIdleCleanup()
            val err = errRef.get()
            if (err.isNotBlank()) false to err else true to finalUrlRef.get()
        }
    }

    fun evalSync(js: String, timeoutMs: Long = 4000L): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return """{"ok":false,"error":"Cannot block main thread"}"""
        }
        return opLock.withLock {
            mainHandler.removeCallbacks(idleCleanupRunnable)
            val latch = CountDownLatch(1)
            val resRef = AtomicReference("")
            mainHandler.post {
                val wv = webView
                if (wv == null) {
                    resRef.set("""{"ok":false,"error":"No active headless WebView session"}""")
                    latch.countDown()
                    return@post
                }
                runCatching {
                    wv.evaluateJavascript(js) { raw ->
                        resRef.set(decodeEval(raw))
                        latch.countDown()
                    }
                }.onFailure { err ->
                    resRef.set("""{"ok":false,"error":${org.json.JSONObject.quote(err.message ?: "eval failed")}}""")
                    latch.countDown()
                }
            }
            runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
            scheduleIdleCleanup()
            resRef.get().ifBlank { """{"ok":false,"error":"Headless JS timeout"}""" }
        }
    }

    private fun decodeEval(raw: String?): String {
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
        return evalSync(
            """
            (function(){
              try {
                var nodes = Array.from(document.querySelectorAll('a,button,input,textarea,select,[role="button"],[role="link"],[onclick]'));
                var out = [];
                window.__draDomTargets = [];
                for (var i = 0; i < nodes.length && out.length < $cap; i++) {
                  var el = nodes[i];
                  var st = window.getComputedStyle(el);
                  if (st.visibility === 'hidden' || st.display === 'none') continue;
                  var txt = (el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('title') || '').replace(/\s+/g,' ').trim().slice(0, 80);
                  if (!txt && el.tagName !== 'INPUT' && el.tagName !== 'TEXTAREA') continue;
                  var idx = window.__draDomTargets.length;
                  window.__draDomTargets.push(el);
                  out.push({idx:idx, tag:(el.tagName||'').toLowerCase(), id:el.id||'', text:txt});
                }
                return JSON.stringify({ok:true, headless:true, title:document.title||'', url:location.href||'', count:out.length, elements:out});
              } catch (e) {
                return JSON.stringify({ok:false, error:String(e)});
              }
            })();
            """.trimIndent()
        )
    }

    fun clickElement(target: String): String {
        val qJson = org.json.JSONObject.quote(target.trim())
        return evalSync(
            """
            (function(){
              try {
                var q = $qJson, el = null;
                var m = /^(?:#|node:)(\d+)$/i.exec(q);
                if (m && Array.isArray(window.__draDomTargets)) el = window.__draDomTargets[parseInt(m[1], 10)] || null;
                if (!el && q) { try { el = document.querySelector(q); } catch(_){} }
                if (!el && q) {
                  var ql = q.toLowerCase();
                  var all = Array.from(document.querySelectorAll('a,button,input,[role="button"],[role="link"],span,div,li'));
                  for (var i = 0; i < all.length; i++) {
                    var t = (all[i].innerText || all[i].value || all[i].getAttribute('aria-label') || '').replace(/\s+/g,' ').trim().toLowerCase();
                    if (t === ql || (t && t.indexOf(ql) >= 0)) { el = all[i]; break; }
                  }
                }
                if (!el) return JSON.stringify({ok:false, error:'Headless DOM element not found: ' + q});
                if (typeof el.focus === 'function') el.focus();
                ['mousedown','mouseup','click'].forEach(function(ev){ el.dispatchEvent(new MouseEvent(ev,{bubbles:true,cancelable:true,view:window})); });
                if (typeof el.click === 'function') el.click();
                return JSON.stringify({ok:true, headless:true, tag:(el.tagName||'').toLowerCase(), url:location.href||''});
              } catch (e) { return JSON.stringify({ok:false, error:String(e)}); }
            })();
            """.trimIndent()
        )
    }

    fun typeElement(target: String, text: String, submit: Boolean = false): String {
        val qJson = org.json.JSONObject.quote(target.trim())
        val vJson = org.json.JSONObject.quote(text)
        val subFlag = if (submit) "true" else "false"
        return evalSync(
            """
            (function(){
              try {
                var q = $qJson, val = $vJson, el = null;
                var m = /^(?:#|node:)(\d+)$/i.exec(q);
                if (m && Array.isArray(window.__draDomTargets)) el = window.__draDomTargets[parseInt(m[1], 10)] || null;
                if (!el && q) { try { el = document.querySelector(q); } catch(_){} }
                if (!el) el = document.querySelector('input:not([type=hidden]):not([disabled]),textarea:not([disabled]),[contenteditable="true"]');
                if (!el) return JSON.stringify({ok:false, error:'No editable input in headless DOM'});
                el.focus();
                if (el.isContentEditable) el.innerText = val;
                else {
                  var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                  var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                  if (setter && setter.set) setter.set.call(el, val); else el.value = val;
                }
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
                if ($subFlag) {
                  if (el.form && typeof el.form.requestSubmit === 'function') el.form.requestSubmit();
                  else el.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', keyCode:13, bubbles:true}));
                }
                return JSON.stringify({ok:true, headless:true, length:val.length});
              } catch (e) { return JSON.stringify({ok:false, error:String(e)}); }
            })();
            """.trimIndent()
        )
    }

    fun scrollPage(direction: String, px: Int = 480): String {
        val dir = direction.trim().lowercase()
        val dy = if (dir == "up" || dir == "top") -px.coerceIn(100, 3000) else px.coerceIn(100, 3000)
        return evalSync(
            """
            (function(){
              if (${if (dir == "top") "true" else "false"}) window.scrollTo(0, 0);
              else if (${if (dir == "bottom") "true" else "false"}) window.scrollTo(0, document.documentElement.scrollHeight || 999999);
              else window.scrollBy(0, $dy);
              return JSON.stringify({ok:true, headless:true, scrollY:Math.round(window.scrollY||0)});
            })();
            """.trimIndent()
        )
    }

    /**
     * Loads a JS-heavy social video page (Douyin / Xiaohongshu / Bilibili / TikTok) in the
     * offscreen WebView and extracts rendered title, author, description, cover, and <video> src URL.
     */
    fun extractVideoPageMeta(url: String): HeadlessVideoExtract {
        val (loaded, finalUrl) = loadUrlSync(url, timeoutMs = 10_000L, settleDelayMs = 1300L)
        if (!loaded) return HeadlessVideoExtract(false, error = finalUrl)
        val raw = evalSync(
            """
            (function(){
              try {
                function meta(n){
                  var el = document.querySelector('meta[property="'+n+'"],meta[name="'+n+'"]');
                  return el ? (el.getAttribute('content') || '').trim() : '';
                }
                var vid = document.querySelector('video');
                var vSrc = '';
                var dur = 0;
                if (vid) {
                  vSrc = vid.currentSrc || vid.src || '';
                  if (!vSrc) {
                    var s = vid.querySelector('source');
                    if (s) vSrc = s.src || '';
                  }
                  if (vid.duration && isFinite(vid.duration)) dur = Math.round(vid.duration);
                }
                if (!vSrc || vSrc.indexOf('blob:') === 0) {
                  // Scan inline hydration state JSON for playable mp4/m3u8 URLs
                  var html = document.documentElement ? document.documentElement.innerHTML : '';
                  var m = html.match(/https?:\/\/[^"'\\\s<>]+(?:\.mp4|playwm|play\/|aweme\/v1\/play)[^"'\\\s<>]*/i);
                  if (m) vSrc = m[0].replace(/\\u002F/gi, '/').replace(/\\u0026/gi, '&');
                }
                if (vSrc && vSrc.indexOf('blob:') === 0) vSrc = '';
                var title = meta('og:title') || document.title || '';
                var desc = meta('og:description') || meta('description') || '';
                var author = meta('author') || '';
                var cover = meta('og:image') || (vid ? (vid.poster || '') : '');
                return JSON.stringify({
                  ok: Boolean(title || vSrc || desc),
                  finalUrl: location.href || '',
                  title: title.slice(0, 220),
                  author: author.slice(0, 80),
                  desc: desc.slice(0, 600),
                  videoUrl: vSrc.slice(0, 1200),
                  coverUrl: cover.slice(0, 600),
                  durationSec: dur
                });
              } catch (e) {
                return JSON.stringify({ok:false, error:String(e)});
              }
            })();
            """.trimIndent(),
            timeoutMs = 4500L
        )
        val map = JsonCodec.parseMap(raw)
        val ok = HarnessCore.mapBool(map, "ok", false)
        return HeadlessVideoExtract(
            ok = ok,
            finalUrl = HarnessCore.mapStr(map, "finalUrl", finalUrl),
            title = HarnessCore.mapStr(map, "title"),
            author = HarnessCore.mapStr(map, "author"),
            desc = HarnessCore.mapStr(map, "desc"),
            videoUrl = HarnessCore.mapStr(map, "videoUrl"),
            coverUrl = HarnessCore.mapStr(map, "coverUrl"),
            durationSec = (map["durationSec"] as? Number)?.toLong() ?: 0L,
            error = HarnessCore.mapStr(map, "error")
        )
    }
}
