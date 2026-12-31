package com.dra.app.harness

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class VideoAnalysisResult(
    val ok: Boolean,
    val platform: String = "",
    val title: String = "",
    val channel: String = "",
    val durationText: String = "",
    val views: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val hookType: String = "",
    val hookLine: String = "",
    val track: String = "",
    val audience: String = "",
    val reportMarkdown: String = "",
    val timelineCount: Int = 0,
    val pros: List<Pair<String, String>> = emptyList(),
    val cons: List<Pair<String, String>> = emptyList(),
    val verdict: String = "",
    val missing: List<String> = emptyList(),
    val source: String = "",
    val ms: Long = 0L,
    val isFastLook: Boolean = false,
    val error: String = ""
)

data class PhoneProxyConfig(
    val mode: String = "auto", // "auto" | "manual" | "direct"
    val host: String = "",
    val port: Int = 7890
)

/**
 * Direct-from-device HTTP transport with multi-layer auto-proxy detection (Android system Wi-Fi/VPN
 * ProxyInfo -> ProxySelector/JVM properties -> local HTTP/SOCKS proxy ports -> direct auto-fallback)
 * for all overseas platforms (GitHub, HuggingFace, search/docs, video, and overseas AI providers).
 */
object PhoneHttp {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private val openConns = ConcurrentHashMap<HttpURLConnection, String>()
    private val OVERSEAS_HOST_RX = Regex(
        """(?:^|\.)(?:youtube\.com|youtu\.be|googlevideo\.com|tiktok\.com|tikwm\.com|instagram\.com|instagr\.am|cdninstagram\.com|x\.com|twitter\.com|t\.co|publish\.twitter\.com|noembed\.com|vimeo\.com|twitch\.tv|duckduckgo\.com|google\.com|google\.co\.[^/]+|news\.google\.com|googleapis\.com|run\.app|nodejs\.org|linuxcontainers\.org|github\.com|githubusercontent\.com|github\.io|gist\.github\.com|gitlab\.com|bitbucket\.org|huggingface\.co|hf\.co|arxiv\.org|wikipedia\.org|wikimedia\.org|stackoverflow\.com|stackexchange\.com|reddit\.com|medium\.com|substack\.com|archive\.org|news\.ycombinator\.com|hacker-news\.firebaseio\.com|pypi\.org|pythonhosted\.org|npmjs\.org|npmjs\.com|repo\.maven\.apache\.org|openai\.com|chatgpt\.com|x\.ai|openrouter\.ai|groq\.com|together\.xyz|perplexity\.ai|mistral\.ai|ollama\.com)$|^piped[^.]*\.|^invidious[^.]*\.""",
        RegexOption.IGNORE_CASE
    )
    private val DOMESTIC_DIRECT_RX = Regex(
        """(?:^|\.)(?:cn\.bing\.com|bing\.com|baidu\.com|so\.com|sogou\.com|hf-mirror\.com|npmmirror\.com|taobao\.org|bilibili\.com|b23\.tv|douyin\.com|iesdouyin\.com|xiaohongshu\.com|xhslink\.com|zhihu\.com|jd\.com|meituan\.com|deepseek\.com|moonshot\.cn|bigmodel\.cn|aliyuncs\.com|minimaxi\.com|volces\.com)$""",
        RegexOption.IGNORE_CASE
    )
    private val AUTO_HTTP_PORTS = listOf(7890, 7897, 10809, 10808, 20171, 2080, 1080, 8888, 9090)
    private val AUTO_SOCKS_PORTS = listOf(7891, 1081, 20170)

    @Volatile private var appCtx: Context? = null
    @Volatile var allowLanCleartextModels: Boolean = false
    @Volatile var proxyConfigProvider: () -> PhoneProxyConfig = { PhoneProxyConfig() }
    @Volatile var systemProxyResolver: (String) -> Pair<Proxy, String>? = { url -> detectSystemProxyInternal(url) }
    @Volatile var vpnStateResolver: () -> Boolean = { isVpnTransportActiveInternal() }
    @Volatile var localPortProbe: (String, Int, Int) -> Boolean = { h, p, ms -> portReachableInternal(h, p, ms) }
    @Volatile private var cachedAutoProxy: Triple<Proxy, String, Long>? = null
    @Volatile private var cachedAutoMissAt: Long = 0L

    fun bindContext(ctx: Context) {
        appCtx = ctx.applicationContext ?: ctx
    }

    fun invalidateProxyCache() {
        cachedAutoProxy = null
        cachedAutoMissAt = 0L
    }

    fun isVpnActive(): Boolean = runCatching { vpnStateResolver() }.getOrDefault(false)

    private fun isVpnTransportActiveInternal(): Boolean {
        val ctx = appCtx ?: return false
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun detectSystemProxyInternal(targetUrl: String): Pair<Proxy, String>? {
        // 1. Android ConnectivityManager global/Wi-Fi HTTP proxy
        val ctx = appCtx
        if (ctx != null) {
            val cm = runCatching { ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }.getOrNull()
            val dp = runCatching { cm?.defaultProxy }.getOrNull()
            val h = dp?.host?.trim().orEmpty()
            val p = dp?.port ?: -1
            if (h.isNotBlank() && p in 1..65535) {
                return Proxy(Proxy.Type.HTTP, InetSocketAddress(h, p)) to "$h:$p (System)"
            }
        }
        // 2. JVM system proxy properties
        val httpH = (System.getProperty("https.proxyHost") ?: System.getProperty("http.proxyHost"))?.trim().orEmpty()
        val httpP = (System.getProperty("https.proxyPort") ?: System.getProperty("http.proxyPort"))?.toIntOrNull() ?: -1
        if (httpH.isNotBlank() && httpP in 1..65535) {
            return Proxy(Proxy.Type.HTTP, InetSocketAddress(httpH, httpP)) to "$httpH:$httpP (Env)"
        }
        val socksH = System.getProperty("socksProxyHost")?.trim().orEmpty()
        val socksP = System.getProperty("socksProxyPort")?.toIntOrNull() ?: -1
        if (socksH.isNotBlank() && socksP in 1..65535) {
            return Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksH, socksP)) to "$socksH:$socksP (SOCKS)"
        }
        // 3. Java ProxySelector fallback
        val uri = runCatching { URI(targetUrl.ifBlank { "https://github.com" }) }.getOrNull() ?: return null
        val selected = runCatching { ProxySelector.getDefault()?.select(uri) }.getOrNull().orEmpty()
        for (pr in selected) {
            if (pr.type() == Proxy.Type.DIRECT) continue
            val addr = pr.address() as? InetSocketAddress ?: continue
            if (addr.port in 1..65535) {
                val tag = if (pr.type() == Proxy.Type.SOCKS) "SOCKS" else "System"
                return pr to "${addr.hostString}:${addr.port} ($tag)"
            }
        }
        return null
    }

    private fun portReachableInternal(host: String, port: Int, timeoutMs: Int = 110): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun portReachable(host: String, port: Int, timeoutMs: Int = 110): Boolean =
        runCatching { localPortProbe(host, port, timeoutMs) }.getOrDefault(false)

    fun resolveProxyConfig(targetUrl: String = "https://github.com"): Pair<Proxy, String>? {
        val cfg = runCatching { proxyConfigProvider() }.getOrDefault(PhoneProxyConfig())
        when (cfg.mode.lowercase()) {
            "direct" -> return null
            "manual" -> {
                val h = cfg.host.trim()
                val p = cfg.port
                if (h.isNotBlank() && p in 1..65535) {
                    return Proxy(Proxy.Type.HTTP, InetSocketAddress(h, p)) to "$h:$p (Manual)"
                }
                return null
            }
            else -> {
                val h = cfg.host.trim()
                if (h.isNotBlank() && cfg.port in 1..65535 && portReachable(h, cfg.port, 140)) {
                    return Proxy(Proxy.Type.HTTP, InetSocketAddress(h, cfg.port)) to "$h:${cfg.port}"
                }
                val sys = runCatching { systemProxyResolver(targetUrl) }.getOrNull()
                if (sys != null) return sys

                val now = System.currentTimeMillis()
                val hit = cachedAutoProxy
                if (hit != null && now - hit.third < 15_000L) {
                    return hit.first to hit.second
                }
                if (cachedAutoMissAt > 0L && now - cachedAutoMissAt < 10_000L) {
                    return null
                }
                for (port in AUTO_HTTP_PORTS) {
                    if (portReachable("127.0.0.1", port, 95)) {
                        val pr = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))
                        val label = "127.0.0.1:$port"
                        cachedAutoProxy = Triple(pr, label, now)
                        return pr to label
                    }
                }
                for (port in AUTO_SOCKS_PORTS) {
                    if (portReachable("127.0.0.1", port, 95)) {
                        val pr = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
                        val label = "127.0.0.1:$port (SOCKS)"
                        cachedAutoProxy = Triple(pr, label, now)
                        return pr to label
                    }
                }
                cachedAutoMissAt = now
                return null
            }
        }
    }

    fun detectedProxyLabel(): String {
        val cfg = resolveProxyConfig()
        if (cfg != null) return cfg.second
        return if (isVpnActive()) "Android VPN" else ""
    }

    /** Returns HTTP_PROXY/HTTPS_PROXY map for child CLI processes when a local HTTP proxy is active. */
    fun resolveProxyEnvMap(): Map<String, String> {
        val pair = resolveProxyConfig("https://api.openai.com/v1/models") ?: return emptyMap()
        val sa = pair.first.address() as? InetSocketAddress ?: return emptyMap()
        val scheme = if (pair.first.type() == Proxy.Type.SOCKS) "socks5h" else "http"
        val host = sa.hostString ?: "127.0.0.1"
        val url = "$scheme://$host:${sa.port}"
        return mapOf(
            "HTTP_PROXY" to url,
            "HTTPS_PROXY" to url,
            "http_proxy" to url,
            "https_proxy" to url,
            "ALL_PROXY" to url,
            "NO_PROXY" to "127.0.0.1,localhost,::1",
            "no_proxy" to "127.0.0.1,localhost,::1"
        )
    }

    fun hasOverseasRouting(): Boolean = resolveProxyConfig() != null || isVpnActive()

    private fun isPrivateIpLiteral(host: String): Boolean {
        val h = host.trim('[', ']').lowercase()
        if (h == "localhost" || h == "::1" || h == "::") return true
        if (h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("::ffff:")) return true
        val v4 = h.split('.')
        if (v4.size == 4 && v4.all { it.toIntOrNull() in 0..255 }) {
            val a = v4[0].toInt()
            val b = v4[1].toInt()
            return a == 10 || a == 127 || a == 0 ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254) ||
                (a == 172 && b in 16..31)
        }
        return false
    }

    fun isOverseasUrl(url: String): Boolean {
        val host = try { URI(url).host?.lowercase().orEmpty() } catch (_: Exception) { "" }
        if (host.isBlank()) return false
        if (isPrivateIpLiteral(host)) return false
        if (DOMESTIC_DIRECT_RX.containsMatchIn(host)) return false
        return OVERSEAS_HOST_RX.containsMatchIn(host)
    }

    /**
     * Opens an [HttpURLConnection] that automatically routes overseas URLs through any detected
     * system/Wi-Fi/local proxy while keeping domestic/LAN traffic direct.
     */
    fun openConnection(rawUrl: String, bypassProxy: Boolean = false): HttpURLConnection {
        val uObj = URL(rawUrl)
        val cfgMode = runCatching { proxyConfigProvider().mode.trim().lowercase() }.getOrDefault("auto")
        val host = uObj.host.orEmpty().lowercase()
        val shouldProxy = !bypassProxy && !isPrivateIpLiteral(host) && (cfgMode == "manual" || isOverseasUrl(rawUrl))
        val proxyPair = if (shouldProxy) resolveProxyConfig(rawUrl) else null
        return (if (proxyPair != null) uObj.openConnection(proxyPair.first) else uObj.openConnection()) as HttpURLConnection
    }

    class Resp(
        val code: Int,
        val bytes: ByteArray,
        val headers: Map<String, String>,
        val finalUrl: String,
        val err: String = "",
        val truncated: Boolean = false
    ) {
        val ok: Boolean get() = err.isEmpty() && code in 200..299
        val text: String
            get() = try { String(bytes, charsetOf()) } catch (_: Exception) { String(bytes, Charsets.UTF_8) }

        fun header(k: String): String = headers.entries.firstOrNull { it.key.equals(k, true) }?.value.orEmpty()

        fun charsetOf(): Charset {
            val ct = header("content-type")
            val m = Regex("(?i)charset\\s*=\\s*\"?([A-Za-z0-9_\\-]+)").find(ct)?.groupValues?.get(1)
            return try { if (m.isNullOrBlank()) Charsets.UTF_8 else Charset.forName(m.uppercase()) } catch (_: Exception) { Charsets.UTF_8 }
        }
    }

    private fun disconnectOffMain(conns: List<HttpURLConnection>) {
        if (conns.isEmpty()) return
        val onMain = runCatching { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() }.getOrDefault(false)
        if (onMain) {
            Thread({ for (c in conns) runCatching { c.disconnect() } }, "dra-http-cancel").apply { isDaemon = true; start() }
        } else {
            for (c in conns) runCatching { c.disconnect() }
        }
    }

    fun cancelAll() {
        val list = openConns.keys.toList()
        openConns.clear()
        disconnectOffMain(list)
    }

    fun cancelTag(tag: String) {
        if (tag.isBlank()) return
        val targets = openConns.entries.filter { it.value == tag }.map { it.key }
        for (c in targets) openConns.remove(c)
        disconnectOffMain(targets)
    }

    fun cancelTagPrefix(prefix: String) {
        if (prefix.isBlank()) return
        val targets = openConns.entries.filter { it.value.startsWith(prefix) }.map { it.key }
        for (c in targets) openConns.remove(c)
        disconnectOffMain(targets)
    }

    private fun isAvoided(url: String, avoidHosts: List<String>): Boolean {
        val host = try { URI(url).host?.lowercase().orEmpty() } catch (_: Exception) { return true }
        return avoidHosts.any { a ->
            val ah = try { URI(a).host?.lowercase().orEmpty() } catch (_: Exception) { a.lowercase() }
            ah.isNotBlank() && host == ah
        }
    }

    fun call(
        rawUrl: String,
        method: String = "GET",
        body: ByteArray? = null,
        contentType: String = "application/json",
        extraHeaders: Map<String, String> = emptyMap(),
        maxBytes: Long = 4_000_000L,
        avoidHosts: List<String> = emptyList(),
        rangeFrom: Long = 0L,
        connectTimeoutMs: Int = 0,
        readTimeoutMs: Int = 0,
        cancelTag: String = "",
        allowLoopbackPort: Int = -1,
        allowPrivateLan: Boolean = false
    ): Resp {
        val lanPermitted = allowPrivateLan && allowLanCleartextModels
        var url = HarnessCore.safeUrlWithPolicy(
            raw = rawUrl,
            allowLoopbackPort = allowLoopbackPort,
            allowPrivateLan = lanPermitted,
            requireHttpsForPublic = true
        ) ?: return Resp(0, ByteArray(0), emptyMap(), "", "invalid or blocked URL")
        if (isAvoided(url, avoidHosts)) return Resp(0, ByteArray(0), emptyMap(), url, "refused relay/internal host")
        val m = method.trim().uppercase().ifBlank { "GET" }
        val hopped = HashSet<String>().apply { add(url) }
        val origUri = runCatching { URI(url) }.getOrNull()
        var curHeaders = extraHeaders
        var curBody = body
        var curMethod = if (body == null) m else if (m == "GET") "POST" else m
        val sensitiveHdrs = setOf(
            "authorization",
            "x-api-key",
            "x-dsh-auth-token",
            "x-goog-api-key",
            "cookie",
            "proxy-authorization"
        )

        var bypassProxyNext = false
        while (true) {
            var conn: HttpURLConnection? = null
            val usedProxy = !bypassProxyNext && isOverseasUrl(url) && resolveProxyConfig(url) != null
            try {
                conn = openConnection(url, bypassProxy = bypassProxyNext)
                bypassProxyNext = false
                openConns[conn] = cancelTag
                conn.requestMethod = curMethod
                val netTimeout = EngineRuntimes.activeNetworkTimeoutMs.toInt().coerceIn(8_000, 120_000)
                conn.connectTimeout = if (connectTimeoutMs > 0) connectTimeoutMs else if (isOverseasUrl(url)) 6500 else minOf(15_000, netTimeout)
                conn.readTimeout = if (readTimeoutMs > 0) readTimeoutMs else if (isOverseasUrl(url)) 15_000 else netTimeout
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                conn.setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                curHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (rangeFrom > 0L) conn.setRequestProperty("Range", "bytes=$rangeFrom-")
                if (curBody != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", contentType)
                    conn.outputStream.use { it.write(curBody) }
                }
                val code = conn.responseCode
                val hs = LinkedHashMap<String, String>()
                conn.headerFields.forEach { (k, v) -> if (k != null && v != null) hs[k] = v.joinToString(",") }

                if (code in 300..399) {
                    val loc = hs.entries.firstOrNull { it.key.equals("location", true) }?.value?.trim().orEmpty()
                    if (loc.isNotBlank()) {
                        if (hopped.size >= 8) return Resp(code, ByteArray(0), hs, url, "too many redirects")
                        val nextRaw = try { URI(url).resolve(loc).toString() } catch (_: Exception) { "" }
                        val nextUrl = HarnessCore.safeUrlWithPolicy(
                            raw = nextRaw,
                            allowLoopbackPort = allowLoopbackPort,
                            allowPrivateLan = lanPermitted,
                            requireHttpsForPublic = true
                        )
                            ?: return Resp(code, ByteArray(0), hs, url, "redirect target blocked or invalid")
                        if (isAvoided(nextUrl, avoidHosts)) return Resp(code, ByteArray(0), hs, nextUrl, "redirect to avoided host")
                        if (!hopped.add(nextUrl)) return Resp(code, ByteArray(0), hs, nextUrl, "redirect loop detected")
                        val nextUri = runCatching { URI(nextUrl) }.getOrNull()
                        fun effectivePort(u: URI?): Int = when {
                            u == null -> -1
                            u.port > 0 -> u.port
                            u.scheme.equals("https", true) -> 443
                            u.scheme.equals("http", true) -> 80
                            else -> -1
                        }
                        val crossOrigin = origUri == null || nextUri == null ||
                            !origUri.host.equals(nextUri.host, ignoreCase = true) ||
                            effectivePort(origUri) != effectivePort(nextUri) ||
                            !origUri.scheme.equals(nextUri.scheme, ignoreCase = true)
                        if (crossOrigin) {
                            curHeaders = curHeaders.filterKeys { it.lowercase() !in sensitiveHdrs }
                        }
                        if (code in setOf(301, 302, 303) && curMethod == "POST") {
                            curMethod = "GET"
                            curBody = null
                        }
                        url = nextUrl
                        continue
                    }
                }

                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val got = ByteArrayOutputStream()
                var total = 0L
                var truncated = false
                if (stream != null) {
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        if (total + n > maxBytes) {
                            val remain = (maxBytes - total).toInt().coerceAtLeast(0)
                            if (remain > 0) got.write(buf, 0, remain)
                            truncated = true
                            break
                        }
                        got.write(buf, 0, n)
                        total += n
                    }
                    runCatching { stream.close() }
                }
                return Resp(code, got.toByteArray(), hs, url, "", truncated)
            } catch (e: Exception) {
                if (usedProxy && curBody == null && !hopped.contains("${url}#direct")) {
                    // Proxy may have died or device switched to transparent VPN; retry once direct
                    hopped.add("${url}#direct")
                    invalidateProxyCache()
                    bypassProxyNext = true
                    continue
                }
                return Resp(0, ByteArray(0), emptyMap(), url, e.message ?: e.javaClass.simpleName)
            } finally {
                conn?.let {
                    openConns.remove(it)
                    runCatching { it.disconnect() }
                }
            }
        }
    }
}
