package com.dra.app.harness

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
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
 * Direct-from-device HTTP transport with optional PC-tunneled HTTP proxy routing for overseas
 * social platforms (`TikTok` / `Instagram` / `YouTube` / `X`), plus web tools (`web_search`,
 * `web_fetch`, `page_recipes`, `tech_hot`, `download_job`).
 */
object PhoneHttp {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private val openConns = ConcurrentHashMap<HttpURLConnection, String>()
    private val OVERSEAS_HOST_RX = Regex(
        """(?:youtube\.com|youtu\.be|googlevideo\.com|tiktok\.com|tikwm\.com|instagram\.com|instagr\.am|cdninstagram\.com|x\.com|twitter\.com|publish\.twitter\.com|noembed\.com|piped[^/]+|invidious[^/]+|duckduckgo\.com|google\.com|news\.google\.com|googleapis\.com)""",
        RegexOption.IGNORE_CASE
    )
    private val AUTO_PORTS = listOf(7890, 7897, 10809, 10808, 1080)

    @Volatile var proxyConfigProvider: () -> PhoneProxyConfig = { PhoneProxyConfig() }
    @Volatile private var cachedAutoHostPort: Pair<String, Long>? = null

    fun invalidateProxyCache() {
        cachedAutoHostPort = null
    }

    private fun portReachable(host: String, port: Int, timeoutMs: Int = 140): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveProxyConfig(): Pair<Proxy, String>? {
        val cfg = runCatching { proxyConfigProvider() }.getOrDefault(PhoneProxyConfig())
        when (cfg.mode.lowercase()) {
            "direct" -> return null
            "manual" -> {
                val h = cfg.host.trim()
                val p = cfg.port
                if (h.isNotBlank() && p in 1..65535) {
                    return Proxy(Proxy.Type.HTTP, InetSocketAddress(h, p)) to "$h:$p"
                }
                return null
            }
            else -> {
                val h = cfg.host.trim()
                if (h.isNotBlank() && cfg.port in 1..65535 && portReachable(h, cfg.port, 160)) {
                    return Proxy(Proxy.Type.HTTP, InetSocketAddress(h, cfg.port)) to "$h:${cfg.port}"
                }
                val now = System.currentTimeMillis()
                val cached = cachedAutoHostPort
                if (cached != null && now - cached.second < 20_000L) {
                    val hp = cached.first
                    if (hp.isBlank()) return null
                    val p = hp.substringAfter(':').toIntOrNull() ?: return null
                    val host = hp.substringBefore(':')
                    return Proxy(Proxy.Type.HTTP, InetSocketAddress(host, p)) to hp
                }
                for (port in AUTO_PORTS) {
                    if (portReachable("127.0.0.1", port, 120)) {
                        val hp = "127.0.0.1:$port"
                        cachedAutoHostPort = hp to now
                        return Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)) to hp
                    }
                }
                cachedAutoHostPort = "" to now
                return null
            }
        }
    }

    fun detectedProxyLabel(): String = resolveProxyConfig()?.second.orEmpty()

    fun isOverseasUrl(url: String): Boolean {
        val host = try { URI(url).host?.lowercase().orEmpty() } catch (_: Exception) { "" }
        return host.isNotBlank() && OVERSEAS_HOST_RX.containsMatchIn(host)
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

    fun cancelAll() {
        val list = openConns.keys.toList()
        openConns.clear()
        for (c in list) runCatching { c.disconnect() }
    }

    fun cancelTag(tag: String) {
        if (tag.isBlank()) return
        val targets = openConns.entries.filter { it.value == tag }.map { it.key }
        for (c in targets) {
            openConns.remove(c)
            runCatching { c.disconnect() }
        }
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
        cancelTag: String = ""
    ): Resp {
        var url = HarnessCore.safeUrl(rawUrl) ?: return Resp(0, ByteArray(0), emptyMap(), "", "invalid or blocked URL")
        if (isAvoided(url, avoidHosts)) return Resp(0, ByteArray(0), emptyMap(), url, "refused relay/internal host")
        val m = method.trim().uppercase().ifBlank { "GET" }
        val hopped = HashSet<String>().apply { add(url) }
        val origUri = runCatching { URI(url) }.getOrNull()
        var curHeaders = extraHeaders
        var curBody = body
        var curMethod = if (body == null) m else if (m == "GET") "POST" else m
        val sensitiveHdrs = setOf("authorization", "x-api-key", "cookie", "proxy-authorization")

        while (true) {
            var conn: HttpURLConnection? = null
            try {
                val proxyPair = if (isOverseasUrl(url)) resolveProxyConfig() else null
                val uObj = URL(url)
                conn = (if (proxyPair != null) uObj.openConnection(proxyPair.first) else uObj.openConnection()) as HttpURLConnection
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
                        val nextUrl = HarnessCore.safeUrl(nextRaw)
                            ?: return Resp(code, ByteArray(0), hs, url, "redirect target blocked or invalid")
                        if (isAvoided(nextUrl, avoidHosts)) return Resp(code, ByteArray(0), hs, nextUrl, "redirect to avoided host")
                        if (!hopped.add(nextUrl)) return Resp(code, ByteArray(0), hs, nextUrl, "redirect loop detected")
                        val nextUri = runCatching { URI(nextUrl) }.getOrNull()
                        val crossOrigin = origUri == null || nextUri == null ||
                            !origUri.host.equals(nextUri.host, ignoreCase = true) ||
                            origUri.port != nextUri.port ||
                            (origUri.scheme.equals("https", true) && !nextUri.scheme.equals("https", true))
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
