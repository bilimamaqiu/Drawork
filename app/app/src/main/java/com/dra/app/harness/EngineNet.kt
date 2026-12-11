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

class EngineNet(
    private val ws: WorkspaceManager,
    private val fs: EngineFs,
    private val avoidBaseProvider: () -> String,
    var cloudFastLook: ((String) -> VideoAnalysisResult?)? = null,
    var cloudAnalyzeVideo: ((String, String, String) -> VideoAnalysisResult)? = null,
    var videoFrames: VideoFrameEngine? = null
) {

    private fun avoidHosts(): List<String> = avoidBaseProvider().takeIf { it.isNotBlank() }?.let { listOf(it) } ?: emptyList()

    fun webSearch(args: Map<String, Any?>): ToolOutput {
        val q = HarnessCore.mapStr(args, "query").ifEmpty { HarnessCore.mapStr(args, "q") }
        if (q.isBlank()) return ToolOutput(false, "web_search empty query", "Error: 'query' is required.")
        val limit = HarnessCore.mapInt(args, "limit", 10).coerceIn(1, 20)
        val encoded = URLEncoder.encode(q, "UTF-8")
        val avoids = avoidHosts()

        data class EngineSpec(
            val label: String,
            val url: String,
            val headers: Map<String, String> = emptyMap(),
            val overseasOnly: Boolean = false,
            val parser: (String, Int) -> List<SearchHit>
        )

        val hasProxy = PhoneHttp.resolveProxyConfig() != null
        val specs = buildList {
            // Domestic + global-via-cn.bing.com work directly in mainland China without VPN
            add(
                EngineSpec(
                    label = "必应国内",
                    url = "https://cn.bing.com/search?q=$encoded&ensearch=0",
                    headers = mapOf("Accept-Language" to "zh-CN,zh;q=0.9"),
                    parser = { html, n -> parseBingHtml(html, n, "必应国内") }
                )
            )
            add(
                EngineSpec(
                    label = "必应国际",
                    url = "https://cn.bing.com/search?q=$encoded&ensearch=1",
                    headers = mapOf("Accept-Language" to "en-US,en;q=0.9,zh-CN;q=0.7"),
                    parser = { html, n -> parseBingHtml(html, n, "必应国际") }
                )
            )
            add(
                EngineSpec(
                    label = "360搜索",
                    url = "https://www.so.com/s?q=$encoded",
                    headers = mapOf("Accept-Language" to "zh-CN,zh;q=0.9"),
                    parser = { html, n -> parseSo360Html(html, n) }
                )
            )
            add(
                EngineSpec(
                    label = "百度",
                    url = "https://www.baidu.com/s?wd=$encoded&rn=8",
                    headers = mapOf("Accept-Language" to "zh-CN,zh;q=0.9"),
                    parser = { html, n -> parseBaiduHtml(html, n) }
                )
            )
            add(
                EngineSpec(
                    label = "DDG",
                    url = "https://html.duckduckgo.com/html/?q=$encoded",
                    overseasOnly = !hasProxy,
                    parser = { html, n ->
                        parseDdgHtml(html, n).map { SearchHit("DDG", it.first, it.second, it.third) }
                    }
                )
            )
            if (hasProxy) {
                add(
                    EngineSpec(
                        label = "谷歌资讯",
                        url = "https://news.google.com/rss/search?q=$encoded&hl=zh-CN&gl=CN&ceid=CN:zh-Hans",
                        parser = { xml, n -> parseGoogleRssXml(xml, n) }
                    )
                )
            }
        }

        val pool = Executors.newFixedThreadPool(specs.size.coerceIn(1, 6))
        val diagnostics = ArrayList<String>()
        val perEngineHits = try {
            val futures = specs.map { spec ->
                spec to pool.submit<List<SearchHit>> {
                    val timeoutC = if (spec.overseasOnly) 2200 else 4500
                    val timeoutR = if (spec.overseasOnly) 3200 else 6500
                    val r = PhoneHttp.call(
                        rawUrl = spec.url,
                        extraHeaders = spec.headers,
                        avoidHosts = avoids,
                        connectTimeoutMs = timeoutC,
                        readTimeoutMs = timeoutR
                    )
                    if (!r.ok) throw IllegalStateException("HTTP ${r.code} ${r.err}".trim())
                    spec.parser(r.text, maxOf(4, limit))
                }
            }
            futures.map { (spec, fut) ->
                try {
                    val list = fut.get(6800, TimeUnit.MILLISECONDS)
                    if (list.isNotEmpty()) {
                        diagnostics.add("${spec.label}:${list.size}")
                    }
                    spec.label to list
                } catch (e: Exception) {
                    val msg = e.cause?.message ?: e.message ?: "timeout"
                    diagnostics.add("${spec.label}:err(${msg.take(24)})")
                    spec.label to emptyList<SearchHit>()
                }
            }
        } finally {
            pool.shutdownNow()
        }

        // Interleave round-robin across responsive engines so Bing/CN/Overseas complement each other, then dedupe URLs
        val merged = ArrayList<SearchHit>(limit)
        val seenUrls = HashSet<String>()
        val maxLen = perEngineHits.maxOfOrNull { it.second.size } ?: 0
        outer@ for (idx in 0 until maxLen) {
            for ((_, list) in perEngineHits) {
                val hit = list.getOrNull(idx) ?: continue
                val normUrl = hit.url.trim().substringBefore('#').trimEnd('/')
                if (hit.title.isBlank() || normUrl.isBlank()) continue
                if (seenUrls.add(normUrl.lowercase())) {
                    merged.add(hit)
                    if (merged.size >= limit) break@outer
                }
            }
        }

        if (merged.isEmpty()) {
            return ToolOutput(
                false,
                "web_search failed",
                "Network search returned no usable results (${diagnostics.joinToString(", ")})."
            )
        }

        val engineSummary = perEngineHits.filter { it.second.isNotEmpty() }.joinToString(" / ") { "${it.first}(${it.second.size})" }
        val body = merged.mapIndexed { i, h ->
            buildString {
                append("${i + 1}. [${h.engine}] ${h.title}\n   ${h.url}")
                if (h.snippet.isNotBlank()) append("\n   ${h.snippet}")
            }
        }.joinToString("\n\n")
        return ToolOutput(
            true,
            "web_search '$q' (${merged.size} results: $engineSummary)",
            fs.spillIfHuge("Query: $q\nEngines: $engineSummary\n\n$body", "search_web")
        )
    }

    fun webFetch(args: Map<String, Any?>): ToolOutput {
        val url = HarnessCore.mapStr(args, "url")
        if (url.isBlank()) return ToolOutput(false, "web_fetch missing url", "Error: 'url' is required.")
        val resp = PhoneHttp.call(url, avoidHosts = avoidHosts())
        if (!resp.ok) {
            return ToolOutput(false, "web_fetch HTTP ${resp.code}", "Error fetching $url: ${resp.err.ifBlank { "HTTP ${resp.code}" }}")
        }
        val ct = resp.header("content-type").lowercase()
        val body = if ("json" in ct || "text/plain" in ct || "markdown" in ct) resp.text else stripHtml(resp.text)
        return ToolOutput(true, "fetched ${resp.finalUrl}", fs.spillIfHuge("URL: ${resp.finalUrl}\nHTTP: ${resp.code}\n\n$body", "fetch"))
    }

    fun pageRecipes(args: Map<String, Any?>): ToolOutput {
        val url = HarnessCore.mapStr(args, "url")
        if (url.isBlank()) return ToolOutput(false, "page_recipes missing url", "Error: 'url' is required.")
        val resp = PhoneHttp.call(url, avoidHosts = avoidHosts())
        if (!resp.ok) return ToolOutput(false, "page_recipes failed", "Error fetching $url: ${resp.err.ifBlank { "HTTP ${resp.code}" }}")
        val html = resp.text
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1)?.let { cleanEntities(it.trim()) }.orEmpty()
        val links = Regex("<a\\s+[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(html)
            .map { m -> cleanEntities(m.groupValues[2].replace(Regex("<[^>]+>"), "").trim()) to m.groupValues[1] }
            .filter { it.first.isNotBlank() && !it.second.startsWith("javascript:") }
            .take(40)
            .joinToString("\n") { "- [${it.first.take(60)}](${it.second})" }
        val structured = "Title: $title\nURL: ${resp.finalUrl}\n\nLinks:\n$links\n\nMain Text:\n${stripHtml(html)}"
        return ToolOutput(true, "extracted recipes from $url", fs.spillIfHuge(structured, "recipe"))
    }

    fun techHot(args: Map<String, Any?>): ToolOutput {
        val source = HarnessCore.mapStr(args, "source", "hn").lowercase()
        val limit = HarnessCore.mapInt(args, "limit", 10).coerceIn(1, 25)
        if (source == "github" || source == "gh") {
            val resp = PhoneHttp.call("https://api.github.com/search/repositories?q=stars:>5000&sort=updated&per_page=$limit", avoidHosts = avoidHosts())
            if (!resp.ok) return ToolOutput(false, "tech_hot github failed", "Error querying GitHub: ${resp.err.ifBlank { "HTTP ${resp.code}" }}")
            val doc = JsonCodec.parseMap(resp.text)
            val items = (doc["items"] as? List<*>)?.take(limit).orEmpty()
            val lines = items.mapIndexedNotNull { idx, raw ->
                val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
                "${idx + 1}. ${HarnessCore.mapStr(m, "full_name")} ★${HarnessCore.mapInt(m, "stargazers_count")}\n   ${HarnessCore.mapStr(m, "description")}\n   ${HarnessCore.mapStr(m, "html_url")}"
            }.joinToString("\n\n")
            return ToolOutput(true, "tech_hot github (${items.size})", lines.ifBlank { "No repositories returned." })
        }
        // Default: Hacker News top stories via official Firebase API
        val idsResp = PhoneHttp.call("https://hacker-news.firebaseio.com/v0/topstories.json", avoidHosts = avoidHosts())
        if (!idsResp.ok) return ToolOutput(false, "tech_hot hn failed", "Error fetching HN top stories: ${idsResp.err}")
        val ids = JsonCodec.parseList(idsResp.text).take(limit)
        val out = ArrayList<String>()
        for ((idx, id) in ids.withIndex()) {
            val itemR = PhoneHttp.call("https://hacker-news.firebaseio.com/v0/item/$id.json", avoidHosts = avoidHosts())
            if (itemR.ok) {
                val m = JsonCodec.parseMap(itemR.text)
                val t = HarnessCore.mapStr(m, "title")
                val u = HarnessCore.mapStr(m, "url", "https://news.ycombinator.com/item?id=$id")
                val score = HarnessCore.mapInt(m, "score")
                out.add("${idx + 1}. $t ($score pts)\n   $u")
            }
        }
        return ToolOutput(true, "tech_hot hackernews (${out.size})", out.joinToString("\n\n").ifBlank { "No items fetched." })
    }

    fun downloadJob(args: Map<String, Any?>): ToolOutput {
        val url = HarnessCore.mapStr(args, "url")
        val path = HarnessCore.mapStr(args, "path").ifBlank {
            url.substringAfterLast('/').substringBefore('?').ifBlank { "download_${System.currentTimeMillis()}.bin" }
        }
        if (url.isBlank()) return ToolOutput(false, "download_job missing url", "Error: 'url' is required.")
        val node = ws.nodeFor(path) ?: return ToolOutput(false, "download_job denied", "Error: invalid destination path '$path'.")
        val resp = PhoneHttp.call(url, maxBytes = 24_000_000L, avoidHosts = avoidHosts())
        if (!resp.ok) return ToolOutput(false, "download_job failed", "Download failed for $url: ${resp.err.ifBlank { "HTTP ${resp.code}" }}")
        if (resp.truncated) {
            return ToolOutput(false, "download_job too large", "File exceeds the 24 MB inline download limit and was aborted to avoid saving a truncated file.")
        }
        val ok = node.putBytes(resp.bytes, append = false)
        if (!ok) return ToolOutput(false, "download_job write failed", "Failed writing downloaded bytes to ${node.label}")
        return ToolOutput(true, "downloaded -> ${node.label} (${resp.bytes.size} B)", "Downloaded ${resp.bytes.size} bytes from ${resp.finalUrl} into ${node.label}.")
    }

    private data class RichVideoContext(
        val fast: VideoAnalysisResult,
        val durSec: Long = 0L,
        val desc: String = "",
        val subtitleUrl: String = "",
        val transcript: String = "",
        val tags: List<String> = emptyList(),
        val musicInfo: String = "",
        val playUrl: String = "",
        val coverUrl: String = "",
        val finalUrl: String = ""
    )

    private fun resolveShortUrlIfNeeded(rawUrl: String): String {
        val safeInitial = HarnessCore.safeUrl(rawUrl) ?: return rawUrl
        val host = runCatching { java.net.URI(safeInitial).host?.lowercase().orEmpty() }.getOrDefault("")
        val shortHosts = setOf("b23.tv", "v.douyin.com", "xhslink.com", "vm.tiktok.com", "vt.tiktok.com", "t.co", "youtu.be")
        val isShort = shortHosts.any { host == it || host.endsWith(".$it") }
        if (!isShort) return safeInitial
        return runCatching {
            var current = safeInitial
            repeat(4) {
                val u = java.net.URL(current)
                val conn = (u.openConnection() as java.net.HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                }
                val code = conn.responseCode
                val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                conn.disconnect()
                if (code in 300..399 && loc.isNotBlank()) {
                    val nextRaw = java.net.URL(u, loc).toString()
                    current = HarnessCore.safeUrl(nextRaw) ?: return@runCatching current
                } else {
                    return@runCatching current
                }
            }
            current
        }.getOrDefault(safeInitial)
    }

    /**
     * Direct-from-device fast video preview (`fastLook`):
     * Never downloads full video media; fetches Bilibili/YouTube/TikTok/Douyin/Xiaohongshu/IG/X public metadata
     * via PhoneHttp (automatically routed over PC proxy tunnel for overseas sites).
     */
    fun fastLookVideo(rawUrl: String): VideoAnalysisResult =
        extractRichVideo(rawUrl, fetchTranscript = false, cancelTag = "").fast

    private fun extractRichVideo(
        rawUrl: String,
        fetchTranscript: Boolean,
        cancelTag: String
    ): RichVideoContext {
        val t0 = System.currentTimeMillis()
        val initialUrl = rawUrl.trim()
        if (initialUrl.isBlank()) return RichVideoContext(VideoAnalysisResult(false, error = "Empty video URL"))

        val u = resolveShortUrlIfNeeded(initialUrl)
        val platform = HarnessCore.detectVideoPlatform(u).ifBlank { HarnessCore.detectVideoPlatform(initialUrl) }
        var title = ""
        var author = ""
        var durSec = 0L
        var views = 0L
        var likes = 0L
        var comments = 0L
        var desc = ""
        var src = "phone-direct"
        var chosenSubUrl = ""
        var transcript = ""
        var musicInfo = ""
        var playUrl = ""
        var coverUrl = ""
        val tags = LinkedHashSet<String>()

        // 1. Bilibili direct API (works cleanly on mobile IP without login, incl. html5 mp4 stream for frame extraction)
        val bvid = Regex("""BV[0-9A-Za-z]{8,12}""").find(u)?.value
        if (bvid != null) {
            val r = PhoneHttp.call("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", avoidHosts = avoidHosts(), cancelTag = cancelTag)
            if (r.ok) {
                val root = JsonCodec.parseMap(r.text)
                val data = root["data"] as? Map<*, *>
                if (data != null) {
                    title = HarnessCore.mapStr(data, "title")
                    desc = HarnessCore.mapStr(data, "desc")
                    durSec = (data["duration"] as? Number)?.toLong() ?: 0L
                    coverUrl = HarnessCore.mapStr(data, "pic")
                    val cid = (data["cid"] as? Number)?.toLong() ?: 0L
                    val tname = HarnessCore.mapStr(data, "tname")
                    if (tname.isNotBlank()) tags.add(tname)
                    val owner = data["owner"] as? Map<*, *>
                    author = HarnessCore.mapStr(owner, "name")
                    val stat = data["stat"] as? Map<*, *>
                    views = (stat?.get("view") as? Number)?.toLong() ?: 0L
                    likes = (stat?.get("like") as? Number)?.toLong() ?: 0L
                    comments = (stat?.get("reply") as? Number)?.toLong() ?: 0L
                    src = "bilibili-api"
                    if (fetchTranscript && cid > 0L) {
                        val pr = PhoneHttp.call(
                            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=32&fnval=1&platform=html5&high_quality=0",
                            extraHeaders = mapOf("Referer" to "https://www.bilibili.com/video/$bvid"),
                            avoidHosts = avoidHosts(),
                            cancelTag = cancelTag
                        )
                        if (pr.ok) {
                            val pData = JsonCodec.parseMap(pr.text)["data"] as? Map<*, *>
                            val durl = (pData?.get("durl") as? List<*>)?.firstOrNull() as? Map<*, *>
                            val directMp4 = HarnessCore.mapStr(durl, "url")
                            if (directMp4.startsWith("http", true)) playUrl = directMp4
                        }
                    }
                }
            }
        }

        // 2. TikTok: TikWM API (rich stats + duration + BGM + direct play URL) -> TikTok oEmbed
        if (title.isBlank() && platform == "TikTok") {
            val enc = URLEncoder.encode(u, "UTF-8")
            val tw = PhoneHttp.call("https://www.tikwm.com/api/?url=$enc", avoidHosts = avoidHosts(), cancelTag = cancelTag)
            if (tw.ok) {
                val root = JsonCodec.parseMap(tw.text)
                val code = (root["code"] as? Number)?.toInt() ?: -1
                val data = root["data"] as? Map<*, *>
                if (code == 0 && data != null) {
                    title = HarnessCore.mapStr(data, "title")
                    desc = title
                    durSec = (data["duration"] as? Number)?.toLong() ?: 0L
                    views = (data["play_count"] as? Number)?.toLong() ?: 0L
                    likes = (data["digg_count"] as? Number)?.toLong() ?: 0L
                    comments = (data["comment_count"] as? Number)?.toLong() ?: 0L
                    playUrl = HarnessCore.mapStr(data, "play").ifBlank { HarnessCore.mapStr(data, "wmplay") }
                    coverUrl = HarnessCore.mapStr(data, "cover")
                    val authMap = data["author"] as? Map<*, *>
                    author = HarnessCore.mapStr(authMap, "nickname")
                        .ifBlank { HarnessCore.mapStr(authMap, "unique_id") }
                    val musicMap = data["music_info"] as? Map<*, *>
                    val mTitle = HarnessCore.mapStr(musicMap, "title")
                    val mAuth = HarnessCore.mapStr(musicMap, "author")
                    if (mTitle.isNotBlank()) musicInfo = if (mAuth.isNotBlank()) "$mTitle - $mAuth" else mTitle
                    src = "tikwm-api"
                }
            }
            if (title.isBlank()) {
                val r = PhoneHttp.call("https://www.tiktok.com/oembed?url=$enc", avoidHosts = avoidHosts(), cancelTag = cancelTag)
                if (r.ok) {
                    val m = JsonCodec.parseMap(r.text)
                    title = HarnessCore.mapStr(m, "title")
                    author = HarnessCore.mapStr(m, "author_name")
                    src = "tiktok-oembed"
                }
            }
        }

        // 2.5 Douyin mobile share page / _ROUTER_DATA / RENDER_DATA parser
        if (title.isBlank() && (platform.equals("Douyin", ignoreCase = true) || platform == "抖音")) {
            val itemId = Regex("""(?:video|note)/(\d{10,24})""").find(u)?.groupValues?.getOrNull(1).orEmpty()
            val shareUrl = if (itemId.isNotBlank()) "https://www.iesdouyin.com/share/video/$itemId/" else u
            val dr = PhoneHttp.call(
                shareUrl,
                extraHeaders = mapOf(
                    "User-Agent" to "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
                    "Referer" to "https://www.iesdouyin.com/"
                ),
                maxBytes = 900_000L,
                avoidHosts = avoidHosts(),
                cancelTag = cancelTag
            )
            if (dr.ok && dr.text.isNotBlank()) {
                val html = dr.text
                val routerMatch = Regex("""window\._ROUTER_DATA\s*=\s*(\{.*?\})</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                if (routerMatch != null) {
                    val rawJson = routerMatch.groupValues[1]
                    val descM = Regex(""""desc"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(rawJson)
                    val nickM = Regex(""""nickname"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(rawJson)
                    val playM = Regex(""""url_list"\s*:\s*\[\s*"(https?:[^"]+)"""").find(rawJson)
                    val durM = Regex(""""duration"\s*:\s*(\d+)""").find(rawJson)
                    val parsedDesc = descM?.groupValues?.getOrNull(1)?.let { unescapeJsonStr(it) }.orEmpty()
                    val parsedNick = nickM?.groupValues?.getOrNull(1)?.let { unescapeJsonStr(it) }.orEmpty()
                    val parsedPlay = playM?.groupValues?.getOrNull(1)?.let { unescapeJsonStr(it) }
                        ?.replace("playwm", "play").orEmpty()
                    val rawDur = durM?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    if (parsedDesc.isNotBlank()) {
                        title = parsedDesc.take(120)
                        desc = parsedDesc
                        author = parsedNick
                        if (rawDur > 0L) durSec = if (rawDur > 10_000L) rawDur / 1000L else rawDur
                        if (parsedPlay.startsWith("http", true)) playUrl = parsedPlay
                        src = "douyin-router"
                    }
                }
                if (title.isBlank()) {
                    title = extractMetaTag(html, "og:title").ifBlank { extractHtmlTitle(html) }
                    desc = extractMetaTag(html, "og:description")
                    if (title.isNotBlank()) src = "douyin-meta"
                }
            }
        }

        // 2.6 Xiaohongshu __INITIAL_STATE__ / meta parser
        if (title.isBlank() && (platform.equals("Xiaohongshu", ignoreCase = true) || platform == "小红书")) {
            val xr = PhoneHttp.call(
                u,
                extraHeaders = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                    "Referer" to "https://www.xiaohongshu.com/"
                ),
                maxBytes = 900_000L,
                avoidHosts = avoidHosts(),
                cancelTag = cancelTag
            )
            if (xr.ok && xr.text.isNotBlank()) {
                val html = xr.text
                title = extractMetaTag(html, "og:title").ifBlank { extractHtmlTitle(html) }
                desc = extractMetaTag(html, "og:description").ifBlank { extractMetaTag(html, "description") }
                coverUrl = extractMetaTag(html, "og:image")
                val mp4M = Regex("""https?:\\?/\\?/[^"'\\\s<>]+?\.mp4[^"'\\\s<>]*""", RegexOption.IGNORE_CASE).find(html)
                if (mp4M != null) {
                    playUrl = mp4M.value.replace("\\u002F", "/").replace("\\/", "/").replace("\\u0026", "&")
                }
                if (title.isNotBlank() || playUrl.isNotBlank()) src = "xhs-page"
            }
        }

        // 3. YouTube: oEmbed/noembed + Piped streams API (views/likes/duration/subtitles) + watch captionTracks fallback
        if (platform == "YouTube") {
            val enc = URLEncoder.encode(u, "UTF-8")
            val oembed = PhoneHttp.call("https://www.youtube.com/oembed?url=$enc&format=json", avoidHosts = avoidHosts(), cancelTag = cancelTag)
                .let { if (it.ok) it else PhoneHttp.call("https://noembed.com/embed?url=$enc", avoidHosts = avoidHosts(), cancelTag = cancelTag) }
            if (oembed.ok) {
                val m = JsonCodec.parseMap(oembed.text)
                val oeTitle = HarnessCore.mapStr(m, "title")
                if (oeTitle.isNotBlank()) {
                    title = oeTitle
                    author = HarnessCore.mapStr(m, "author_name")
                    src = "youtube-oembed"
                }
            }
            val vid = extractYoutubeVideoId(u)
            if (vid.isNotBlank()) {
                for (host in PIPED_HOSTS) {
                    val pr = PhoneHttp.call("$host/streams/$vid", maxBytes = 750_000L, avoidHosts = avoidHosts(), cancelTag = cancelTag)
                    if (pr.ok && pr.text.trimStart().startsWith("{")) {
                        val m = JsonCodec.parseMap(pr.text)
                        val pt = HarnessCore.mapStr(m, "title")
                        if (pt.isNotBlank()) {
                            if (title.isBlank()) title = pt
                            if (author.isBlank()) author = HarnessCore.mapStr(m, "uploader")
                            if (durSec <= 0L) durSec = (m["duration"] as? Number)?.toLong() ?: 0L
                            if (views <= 0L) views = (m["views"] as? Number)?.toLong() ?: 0L
                            if (likes <= 0L) likes = (m["likes"] as? Number)?.toLong() ?: 0L
                            if (desc.isBlank()) desc = cleanEntities(stripHtml(HarnessCore.mapStr(m, "description")))
                            val cat = HarnessCore.mapStr(m, "category")
                            if (cat.isNotBlank()) tags.add(cat)
                            val subList = (m["subtitles"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
                            chosenSubUrl = pickBestSubtitleUrl(subList)
                            src = if (src == "youtube-oembed") "youtube+piped" else "piped-api"
                            break
                        }
                    }
                }
                if (fetchTranscript) {
                    if (chosenSubUrl.isNotBlank()) {
                        val sr = PhoneHttp.call(chosenSubUrl, maxBytes = 900_000L, avoidHosts = avoidHosts(), cancelTag = cancelTag)
                        if (sr.ok && sr.text.isNotBlank()) {
                            transcript = VideoDeconEngine.vttToText(sr.text)
                        }
                    }
                    if (transcript.isBlank()) {
                        transcript = fetchYoutubeWatchCaptions(vid, cancelTag)
                    }
                }
            }
        }

        // 4. Instagram: public HTML meta + og:description counts parser
        if (title.isBlank() && platform == "Instagram") {
            val r = PhoneHttp.call(u, maxBytes = 650_000L, avoidHosts = avoidHosts(), cancelTag = cancelTag)
            if (r.ok) {
                val html = r.text
                val ogTitle = extractMetaTag(html, "og:title")
                val ogDesc = extractMetaTag(html, "og:description")
                val ig = parseInstagramOgCounts(ogDesc)
                likes = ig.likes
                comments = ig.comments
                if (ig.author.isNotBlank()) author = ig.author
                desc = ig.caption.ifBlank { ogDesc }
                title = ig.caption.take(120).ifBlank { ogTitle }.ifBlank { extractHtmlTitle(html) }
                if (title.isNotBlank()) src = "instagram-meta"
            }
        }

        // 5. X / Twitter: fxtwitter JSON -> publish.twitter.com/oembed
        if (title.isBlank() && platform.startsWith("X")) {
            val statusMatch = Regex("""(?:twitter\.com|x\.com)/([^/?#]+)/status/(\d+)""", RegexOption.IGNORE_CASE).find(u)
            if (statusMatch != null) {
                val user = statusMatch.groupValues[1]
                val sid = statusMatch.groupValues[2]
                val fx = PhoneHttp.call("https://api.fxtwitter.com/$user/status/$sid", avoidHosts = avoidHosts(), cancelTag = cancelTag)
                if (fx.ok) {
                    val tw = JsonCodec.parseMap(fx.text)["tweet"] as? Map<*, *>
                    if (tw != null) {
                        val text = HarnessCore.mapStr(tw, "text")
                        val aMap = tw["author"] as? Map<*, *>
                        author = HarnessCore.mapStr(aMap, "name").ifBlank { "@$user" }
                        likes = (tw["likes"] as? Number)?.toLong() ?: 0L
                        views = (tw["views"] as? Number)?.toLong() ?: 0L
                        comments = (tw["replies"] as? Number)?.toLong() ?: 0L
                        title = text.lineSequence().firstOrNull()?.take(120).orEmpty().ifBlank { "@$user post" }
                        desc = text
                        src = "fxtwitter-api"
                    }
                }
            }
            if (title.isBlank()) {
                val enc = URLEncoder.encode(u.replace("x.com/", "twitter.com/"), "UTF-8")
                val oe = PhoneHttp.call("https://publish.twitter.com/oembed?url=$enc", avoidHosts = avoidHosts(), cancelTag = cancelTag)
                if (oe.ok) {
                    val m = JsonCodec.parseMap(oe.text)
                    author = HarnessCore.mapStr(m, "author_name")
                    val txt = stripHtml(HarnessCore.mapStr(m, "html"))
                    title = txt.take(120)
                    desc = txt
                    if (title.isNotBlank()) src = "x-oembed"
                }
            }
        }

        // 6. Generic public page HTML meta (expands short links like b23.tv / v.douyin.com / xhslink.com)
        if (title.isBlank()) {
            val r = PhoneHttp.call(u, maxBytes = 650_000L, avoidHosts = avoidHosts(), cancelTag = cancelTag)
            if (r.ok) {
                val html = r.text
                title = extractMetaTag(html, "og:title").ifBlank { extractHtmlTitle(html) }
                desc = extractMetaTag(html, "og:description")
                author = extractMetaTag(html, "author")
                if (coverUrl.isBlank()) coverUrl = extractMetaTag(html, "og:image")
                if (playUrl.isBlank()) {
                    val vMeta = extractMetaTag(html, "og:video:url").ifBlank { extractMetaTag(html, "og:video") }
                    if (vMeta.startsWith("http", true)) playUrl = vMeta
                }
                if (title.isNotBlank()) src = "html-meta"
            }
        }

        // 7. Offscreen Headless WebView fallback when JS-rendered social platforms block raw HTTP or hide <video src>
        if ((title.isBlank() || (fetchTranscript && playUrl.isBlank() && transcript.isBlank())) &&
            (u.startsWith("http://", true) || u.startsWith("https://", true))
        ) {
            val hw = runCatching { HeadlessWebBridge.extractVideoPageMeta(u) }.getOrNull()
            if (hw != null && hw.ok) {
                if (title.isBlank() && hw.title.isNotBlank()) title = hw.title
                if (author.isBlank() && hw.author.isNotBlank()) author = hw.author
                if (desc.isBlank() && hw.desc.isNotBlank()) desc = hw.desc
                if (playUrl.isBlank() && hw.videoUrl.startsWith("http", true)) playUrl = hw.videoUrl
                if (coverUrl.isBlank() && hw.coverUrl.startsWith("http", true)) coverUrl = hw.coverUrl
                if (durSec <= 0L && hw.durationSec > 0L) durSec = hw.durationSec
                if (src == "phone-direct") src = "headless-webview"
            }
        }

        val finalPlat = platform.ifBlank { HarnessCore.detectVideoPlatform(u) }.ifBlank { "Video" }
        val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        if (title.isBlank() && playUrl.isBlank()) {
            val proxyLabel = PhoneHttp.detectedProxyLabel()
            val errMsg = if (PhoneHttp.isOverseasUrl(u) && proxyLabel.isBlank()) {
                "海外平台 ($finalPlat) 当前手机直连不可达。请在【设置 → 网络与海外社媒代理】开启电脑 USB 隧道 (adb reverse tcp:7890 tcp:7890) 或填入电脑局域网代理 IP:端口。"
            } else if (PhoneHttp.isOverseasUrl(u)) {
                "已走代理 ($proxyLabel) 仍未取到公开预览，可能该作品受风控/私密或需登录查看。"
            } else {
                "Public preview unavailable (may require login)."
            }
            return RichVideoContext(
                VideoAnalysisResult(
                    ok = false,
                    platform = finalPlat,
                    ms = ms,
                    isFastLook = true,
                    error = errMsg
                )
            )
        }
        if (title.isBlank()) title = "$finalPlat 视频"

        tags.addAll(VideoDeconEngine.extractHashtags("$title\n$desc"))
        val durTxt = if (durSec > 0) "${durSec / 60}:${(durSec % 60).toString().padStart(2, '0')}" else ""
        val missing = ArrayList<String>().apply {
            if (author.isBlank()) add("作者")
            if (durSec <= 0) add("时长")
            if (views <= 0) add("播放量")
        }
        val (pros, cons) = deriveProsCons(title, durSec, views, likes, comments, finalPlat)
        val md = buildString {
            append("### ").append(title).append('\n')
            append("- 平台: ").append(finalPlat)
            if (author.isNotBlank()) append(" · 作者: ").append(author)
            if (durTxt.isNotBlank()) append(" · 时长: ").append(durTxt)
            append('\n')
            if (views > 0) append("- 互动: ").append(views).append(" 播放 / ").append(likes).append(" 赞 / ").append(comments).append(" 评论\n")
            if (musicInfo.isNotBlank()) append("- BGM: ").append(musicInfo).append('\n')
            if (desc.isNotBlank()) append("\n> ").append(desc.take(260)).append('\n')
        }
        val fastRes = VideoAnalysisResult(
            ok = true,
            platform = finalPlat,
            title = title.take(200),
            channel = author.take(80),
            durationText = durTxt,
            views = views,
            likes = likes,
            comments = comments,
            reportMarkdown = md,
            pros = pros,
            cons = cons,
            missing = missing,
            source = src,
            ms = ms,
            isFastLook = true
        )
        return RichVideoContext(
            fast = fastRes,
            durSec = durSec,
            desc = desc,
            subtitleUrl = chosenSubUrl,
            transcript = transcript,
            tags = tags.toList(),
            musicInfo = musicInfo,
            playUrl = playUrl,
            coverUrl = coverUrl,
            finalUrl = u
        )
    }

    private fun unescapeJsonStr(raw: String): String {
        val parsed = JsonCodec.parseOrNull("{\"v\":\"$raw\"}") as? Map<*, *>
        return parsed?.get("v")?.toString() ?: raw.replace("\\u002F", "/").replace("\\/", "/").replace("\\u0026", "&")
    }

    private fun pickBestSubtitleUrl(subList: List<Map<*, *>>): String {
        if (subList.isEmpty()) return ""
        val scored = subList.mapNotNull { s ->
            val u = HarnessCore.mapStr(s, "url")
            if (u.isBlank()) return@mapNotNull null
            val code = HarnessCore.mapStr(s, "code").lowercase()
            val auto = (s["autoGenerated"] as? Boolean) ?: false
            var sc = 0
            if (!auto) sc += 30
            if (code.startsWith("zh")) sc += 25
            else if (code.startsWith("en")) sc += 15
            u to sc
        }.sortedByDescending { it.second }
        return scored.firstOrNull()?.first.orEmpty()
    }

    private fun fetchYoutubeWatchCaptions(vid: String, cancelTag: String): String {
        val page = PhoneHttp.call(
            "https://www.youtube.com/watch?v=$vid&hl=en&bpctr=9999999999",
            maxBytes = 750_000L,
            avoidHosts = avoidHosts(),
            cancelTag = cancelTag
        )
        if (!page.ok || page.text.isBlank()) return ""
        val idx = page.text.indexOf("\"captionTracks\":[")
        if (idx < 0) return ""
        val sub = page.text.substring(idx + "\"captionTracks\":".length)
        var depth = 0
        var end = -1
        for (i in sub.indices) {
            val ch = sub[i]
            if (ch == '[') depth++
            else if (ch == ']') {
                depth--
                if (depth == 0) { end = i + 1; break }
            }
        }
        if (end <= 1) return ""
        val tracks = (JsonCodec.parseOrNull(sub.substring(0, end)) as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val picked = tracks.sortedByDescending { t ->
            val lc = HarnessCore.mapStr(t, "languageCode").lowercase()
            val kind = HarnessCore.mapStr(t, "kind").lowercase()
            (if (kind != "asr") 30 else 0) + (if (lc.startsWith("zh")) 25 else if (lc.startsWith("en")) 15 else 5)
        }.firstOrNull() ?: return ""
        val rawBase = HarnessCore.mapStr(picked, "baseUrl")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
        if (rawBase.isBlank()) return ""
        val capUrl = if ("fmt=" in rawBase) rawBase else "$rawBase&fmt=vtt"
        val cap = PhoneHttp.call(capUrl, maxBytes = 900_000L, avoidHosts = avoidHosts(), cancelTag = cancelTag)
        if (!cap.ok || cap.text.isBlank()) return ""
        return VideoDeconEngine.vttToText(cap.text)
    }

    fun videoAnalyzeTool(
        args: Map<String, Any?>,
        lang: String,
        onFastLook: (VideoAnalysisResult) -> Unit = {},
        onProgress: (stage: String, pct: Int) -> Unit = { _, _ -> },
        cancelTag: String = ""
    ): ToolOutput {
        val url = HarnessCore.mapStr(args, "url").ifBlank { HarnessCore.mapStr(args, "path") }.trim()
        if (url.isBlank()) return ToolOutput(false, "video_analyze missing url", "Error: 'url' or local video 'path' is required.")
        val depth = HarnessCore.mapStr(args, "depth", "deep").lowercase().let {
            if (it in setOf("quick", "medium", "deep", "ultra")) it else "deep"
        }

        // Support direct local video file analysis via native Android MediaMetadataRetriever frame extraction
        val isHttp = url.startsWith("http://", true) || url.startsWith("https://", true)
        if (!isHttp) {
            val vf = videoFrames
            if (vf == null) {
                return ToolOutput(false, "video_extract_frames unavailable", "本地视频抽帧引擎未初始化。")
            }
            onProgress("使用 Android 原生引擎解析本地视频并抽帧…", 35)
            val (out, visionImgs) = vf.executeExtractFramesTool(mapOf("path" to url, "count" to if (depth == "ultra") 12 else 8))
            onProgress(if (out.ok) "本地视频抽帧完成，已送入视觉分析" else "本地视频抽帧失败", 96)
            return out.copy(meta = out.meta + mapOf("vision_images" to visionImgs))
        }

        onProgress("识别链接并抓取视频元数据/播放流…", 20)
        val ctx = extractRichVideo(url, fetchTranscript = true, cancelTag = cancelTag)
        val fast = ctx.fast
        if (fast.ok) {
            onFastLook(fast)
            val visionImages = ArrayList<String>()
            var frameReport = ""
            val vf = videoFrames
            if (vf != null && ctx.playUrl.isNotBlank() && depth != "quick") {
                onProgress("正在调用本机 MediaMetadataRetriever 抽取视频关键帧…", 48)
                val refHdr = when (fast.platform.lowercase()) {
                    "bilibili", "b站" -> mapOf("Referer" to "https://www.bilibili.com/")
                    "douyin", "抖音" -> mapOf("Referer" to "https://www.douyin.com/")
                    "xiaohongshu", "小红书" -> mapOf("Referer" to "https://www.xiaohongshu.com/")
                    else -> emptyMap()
                }
                val fRes = vf.extractFrames(
                    pathOrUrl = ctx.playUrl,
                    frameCount = if (depth == "ultra") 12 else 8,
                    headers = refHdr
                )
                if (fRes.ok) {
                    if (fRes.storyboardRelPath.isNotBlank()) visionImages.add(fRes.storyboardRelPath)
                    frameReport = buildString {
                        append("\n### 原生抽帧与分镜宫格图 (").append(fRes.frames.size).append(" 帧)\n")
                        append("- 分镜宫格图: ").append(fRes.storyboardRelPath).append('\n')
                        fRes.frames.forEach { f ->
                            append("- #").append(f.index).append(" [").append(f.timeLabel).append("] ").append(f.relPath).append('\n')
                        }
                    }
                }
            }
            onProgress(
                when {
                    visionImages.isNotEmpty() && ctx.transcript.isNotBlank() -> "已提取字幕 + 关键帧分镜，生成多模态拆解…"
                    visionImages.isNotEmpty() -> "已抽取视频关键帧分镜图，结合视觉画面深度拆解…"
                    ctx.transcript.isNotBlank() -> "已提取原声字幕 (${ctx.transcript.length} 字)，本地结构化拆解…"
                    else -> "无公开字幕轨，基于公开元数据本地结构拆解…"
                },
                72
            )
            val decon = VideoDeconEngine.buildLocalDeconstruction(
                meta = fast,
                durSec = ctx.durSec,
                desc = ctx.desc,
                transcript = ctx.transcript,
                tags = ctx.tags,
                musicInfo = ctx.musicInfo,
                depth = depth,
                lang = lang
            )
            onProgress("已生成本地深度拆解报告 (${decon.ms}ms)", 96)
            val summary = buildString {
                append("Local On-Device Video Breakdown Completed (${decon.platform}, ${decon.source}): ${decon.title}\n")
                if (decon.channel.isNotBlank()) append("Channel/Author: ${decon.channel}\n")
                if (decon.durationText.isNotBlank()) append("Duration: ${decon.durationText}\n")
                if (decon.views > 0) append("Views: ${decon.views} | Likes: ${decon.likes} | Comments: ${decon.comments}\n")
                append("Transcript available: ").append(if (ctx.transcript.isNotBlank()) "YES (${ctx.transcript.length} chars, real subtitle track)" else "NO (platform exposes no public subtitle track; do NOT invent spoken quotes)").append('\n')
                append("Visual keyframes extracted: ").append(if (visionImages.isNotEmpty()) "YES (attached storyboard image in visual context — describe real scenes from the frames!)" else "NO (platform stream protected; use `video_extract_frames` if user uploads the video file)").append('\n')
                if (decon.hookType.isNotBlank()) append("Hook: ${decon.hookType} — ${decon.hookLine}\n")
                if (decon.track.isNotBlank()) append("Track: ${decon.track} | Audience: ${decon.audience}\n")
                append("Timeline beats: ${decon.timelineCount}\n\n")
                append(decon.reportMarkdown)
                if (frameReport.isNotBlank()) append(frameReport)
                if (ctx.transcript.isNotBlank()) {
                    append("\n\n### 原始口播/字幕摘录\n").append(ctx.transcript.take(6000))
                }
            }
            return ToolOutput(
                ok = true,
                step = "video analyzed (${if (visionImages.isNotEmpty()) "含抽帧" else "${decon.ms}ms"}): ${decon.title.take(28)}",
                body = fs.spillIfHuge(summary, "video_report"),
                meta = if (visionImages.isNotEmpty()) mapOf("vision_images" to visionImages) else emptyMap()
            )
        }

        // Cloud fallback if signed in and local direct + headless extraction both failed
        onProgress("直连受限，尝试云端视频解析兜底…", 65)
        val cloudFn = cloudAnalyzeVideo
        val deep = if (cloudFn != null) runCatching { cloudFn(url, depth, lang) }.getOrNull() else null
        if (deep != null && deep.ok) {
            onProgress("云端视频拆解报告已生成", 96)
            return ToolOutput(true, "video analyzed (cloud): ${deep.title.take(32)}", fs.spillIfHuge(deep.reportMarkdown, "video_report"))
        }

        val errReason = deep?.error?.ifBlank { fast.error } ?: fast.error.ifBlank { "Unable to extract video info." }
        return ToolOutput(
            false,
            "video_analyze failed",
            "Video breakdown could not retrieve public content for $url. Reason: $errReason\n提示：若是本地视频文件，请直接附带发送或调用 `video_extract_frames(path=...)` 抽帧分析。"
        )
    }

    companion object {
        private val PIPED_HOSTS = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.reallyaweso.me"
        )

        data class IgMeta(
            val likes: Long = 0L,
            val comments: Long = 0L,
            val author: String = "",
            val caption: String = ""
        )

        fun extractYoutubeVideoId(url: String): String {
            val u = url.trim()
            Regex("""youtu\.be/([A-Za-z0-9_-]{6,20})""", RegexOption.IGNORE_CASE).find(u)?.let {
                return it.groupValues[1]
            }
            Regex("""[?&]v=([A-Za-z0-9_-]{6,20})""", RegexOption.IGNORE_CASE).find(u)?.let {
                return it.groupValues[1]
            }
            Regex("""youtube\.com/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{6,20})""", RegexOption.IGNORE_CASE).find(u)?.let {
                return it.groupValues[1]
            }
            return ""
        }

        private fun parseCompactMetric(raw: String): Long {
            val s = raw.trim().replace(",", "").uppercase()
            val num = Regex("""([0-9]+(?:\.[0-9]+)?)""").find(s)?.groupValues?.get(1)?.toDoubleOrNull() ?: return 0L
            return when {
                s.endsWith("M") -> (num * 1_000_000.0).toLong()
                s.endsWith("K") -> (num * 1_000.0).toLong()
                s.endsWith("B") -> (num * 1_000_000_000.0).toLong()
                else -> num.toLong()
            }
        }

        fun parseInstagramOgCounts(ogDesc: String): IgMeta {
            val s = cleanEntities(ogDesc)
            if (s.isBlank()) return IgMeta()
            val likesRaw = Regex("""([0-9.,]+[KMBkmb]?)\s+likes?""", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1).orEmpty()
            val comRaw = Regex("""([0-9.,]+[KMBkmb]?)\s+comments?""", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1).orEmpty()
            val author = Regex("""comments?\s*-\s*([^\s:]+)\s+on\s+""", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1).orEmpty()
            val cap = Regex(""":\s*"(.+)"\.?$""").find(s)?.groupValues?.get(1)
                ?: s.substringAfter(" - ", "").trim()
            return IgMeta(
                likes = if (likesRaw.isNotBlank()) parseCompactMetric(likesRaw) else 0L,
                comments = if (comRaw.isNotBlank()) parseCompactMetric(comRaw) else 0L,
                author = author,
                caption = cap.trim()
            )
        }

        data class SearchHit(
            val engine: String,
            val title: String,
            val url: String,
            val snippet: String
        )

        fun cleanEntities(s: String): String = s
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
            .replace("&ensp;", " ").replace("&#183;", "·").replace("&#0183;", "·")
            .replace("&hellip;", "...")
            .replace(Regex("\\s+"), " ").trim()

        fun stripHtml(html: String): String = cleanEntities(
            html.replace(Regex("(?is)<(script|style|noscript|svg)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("</?(p|div|li|br|h[1-6]|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("<[^>]+>"), " ")
        ).replace(Regex("\n{3,}"), "\n\n").trim()

        fun decodeBingRedirect(rawHref: String): String {
            val cleaned = cleanEntities(rawHref).replace("&amp;", "&")
            if ("bing.com/ck/a" !in cleaned.lowercase()) return cleaned
            val uParam = Regex("[?&]u=([^&]+)").find(cleaned)?.groupValues?.get(1) ?: return cleaned
            val token = runCatching { java.net.URLDecoder.decode(uParam, "UTF-8") }.getOrDefault(uParam)
            if (!token.startsWith("a1") || token.length <= 2) return cleaned
            return runCatching {
                val b64 = token.substring(2)
                val pad = (4 - b64.length % 4) % 4
                val decoded = String(Base64.getUrlDecoder().decode(b64 + "=".repeat(pad)), Charsets.UTF_8)
                if (decoded.startsWith("http://") || decoded.startsWith("https://")) decoded else cleaned
            }.getOrDefault(cleaned)
        }

        fun parseBingHtml(html: String, limit: Int, engineLabel: String = "必应"): List<SearchHit> {
            val blocks = Regex(
                "<li[^>]+class=\"[^\"]*\\bb_algo\\b[^\"]*\"[^>]*>(.*?)</li>",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            ).findAll(html)
            val linkRx = Regex("<h2[^>]*>.*?<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val capRx = Regex("<(?:div[^>]+class=\"[^\"]*b_caption[^\"]*\"[^>]*>.*?<p[^>]*|p[^>]+class=\"[^\"]*b_lineclamp[^\"]*\"[^>]*)>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val out = ArrayList<SearchHit>()
            for (m in blocks) {
                if (out.size >= limit) break
                val block = m.groupValues[1]
                val lm = linkRx.find(block) ?: continue
                val url = decodeBingRedirect(lm.groupValues[1])
                val title = cleanEntities(lm.groupValues[2].replace(Regex("<[^>]+>"), ""))
                val snipRaw = capRx.find(block)?.groupValues?.get(1).orEmpty()
                val snip = cleanEntities(snipRaw.replace(Regex("<[^>]+>"), ""))
                if (title.isNotBlank() && url.startsWith("http")) {
                    out.add(SearchHit(engineLabel, title, url, snip))
                }
            }
            return out
        }

        fun parseSo360Html(html: String, limit: Int): List<SearchHit> {
            val blocks = Regex(
                "<li[^>]+class=\"[^\"]*\\bres-list\\b[^\"]*\"[^>]*>(.*?)</li>",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            ).findAll(html)
            val h3Rx = Regex("<h3[^>]*>.*?<a([^>]*)>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val mdurlRx = Regex("data-mdurl=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            val hrefRx = Regex("href=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            val descRx = Regex("<p[^>]+class=\"[^\"]*res-desc[^\"]*\"[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val out = ArrayList<SearchHit>()
            for (m in blocks) {
                if (out.size >= limit) break
                val block = m.groupValues[1]
                val hm = h3Rx.find(block) ?: continue
                val attrs = hm.groupValues[1]
                val title = cleanEntities(hm.groupValues[2].replace(Regex("<[^>]+>"), ""))
                val url = cleanEntities(
                    mdurlRx.find(attrs)?.groupValues?.get(1)
                        ?: hrefRx.find(attrs)?.groupValues?.get(1)
                        ?: ""
                )
                val snip = cleanEntities(descRx.find(block)?.groupValues?.get(1).orEmpty().replace(Regex("<[^>]+>"), ""))
                if (title.isNotBlank() && url.startsWith("http")) {
                    out.add(SearchHit("360搜索", title, url, snip))
                }
            }
            return out
        }

        fun parseBaiduHtml(html: String, limit: Int): List<SearchHit> {
            if ("百度安全验证" in html || "wappass.baidu.com" in html) return emptyList()
            val blocks = Regex(
                "<div[^>]+class=\"[^\"]*\\bresult\\s+c-container\\b[^\"]*\"[\\s\\S]{0,2600}?(?=<div[^>]+class=\"[^\"]*\\bresult\\s+c-container|<div[^>]+id=\"page\"|$)",
                RegexOption.IGNORE_CASE
            ).findAll(html)
            val h3Rx = Regex("<h3[^>]*>.*?<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val snipRx = Regex("class=\"[^\"]*(?:c-abstract|content-right[^\"]*)[^\"]*\"[^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val out = ArrayList<SearchHit>()
            for (m in blocks) {
                if (out.size >= limit) break
                val block = m.value
                val hm = h3Rx.find(block) ?: continue
                val url = cleanEntities(hm.groupValues[1])
                val title = cleanEntities(hm.groupValues[2].replace(Regex("<[^>]+>"), ""))
                val snip = cleanEntities(snipRx.find(block)?.groupValues?.get(1).orEmpty().replace(Regex("<[^>]+>"), ""))
                if (title.isNotBlank() && url.startsWith("http")) {
                    out.add(SearchHit("百度", title, url, snip))
                }
            }
            return out
        }

        fun parseGoogleRssXml(xml: String, limit: Int): List<SearchHit> {
            val items = Regex("<item>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(xml)
            val titleRx = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val linkRx = Regex("<link>(.*?)</link>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val out = ArrayList<SearchHit>()
            for (m in items) {
                if (out.size >= limit) break
                val block = m.groupValues[1]
                val title = cleanEntities(titleRx.find(block)?.groupValues?.get(1).orEmpty())
                val url = cleanEntities(linkRx.find(block)?.groupValues?.get(1).orEmpty())
                if (title.isNotBlank() && url.startsWith("http")) {
                    out.add(SearchHit("谷歌资讯", title, url, ""))
                }
            }
            return out
        }

        fun parseDdgHtml(html: String, limit: Int): List<Triple<String, String, String>> {
            val titles = Regex("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .findAll(html).toList()
            val snippets = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>|class=\"result__snippet\"[^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .findAll(html).toList()
            val out = ArrayList<Triple<String, String, String>>()
            for (i in 0 until minOf(titles.size, limit)) {
                val rawHref = titles[i].groupValues[1]
                val cleanUrl = if ("uddg=" in rawHref) {
                    runCatching { java.net.URLDecoder.decode(rawHref.substringAfter("uddg=").substringBefore('&'), "UTF-8") }.getOrDefault(rawHref)
                } else rawHref
                val title = cleanEntities(titles[i].groupValues[2].replace(Regex("<[^>]+>"), ""))
                val snip = if (i < snippets.size) cleanEntities((snippets[i].groupValues[1] + snippets[i].groupValues[2]).replace(Regex("<[^>]+>"), "")) else ""
                out.add(Triple(title, cleanUrl, snip))
            }
            return out
        }

        private fun extractMetaTag(html: String, propOrName: String): String {
            val rx = Regex(
                """<meta[^>]+(?:property|name)\s*=\s*["']${Regex.escape(propOrName)}["'][^>]+content\s*=\s*["']([^"']+)["']|<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+(?:property|name)\s*=\s*["']${Regex.escape(propOrName)}["']""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val m = rx.find(html) ?: return ""
            return cleanEntities((m.groupValues[1] + m.groupValues[2]).trim())
        }

        private fun extractHtmlTitle(html: String): String {
            val m = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
                ?: return ""
            return cleanEntities(m.groupValues[1])
        }

        private fun deriveProsCons(
            title: String,
            durSec: Long,
            views: Long,
            likes: Long,
            comments: Long,
            platform: String
        ): Pair<List<Pair<String, String>>, List<Pair<String, String>>> {
            val pros = ArrayList<Pair<String, String>>()
            val cons = ArrayList<Pair<String, String>>()
            if (views > 0 && likes > 0) {
                val rate = (likes.toDouble() / views.toDouble()) * 100.0
                if (rate >= 3.0) {
                    pros.add("高赞播比" to "%.1f%% 点赞率，内容吸引力强".format(rate))
                } else {
                    cons.add("赞播比偏低" to "%.2f%%，可强化前5秒钩子或情绪共鸣".format(rate))
                }
            }
            if (views > 0 && comments > 0) {
                val cRate = (comments.toDouble() / views.toDouble()) * 1000.0
                if (cRate >= 1.5) pros.add("讨论度高" to "%.1f‰ 评播比，评论区互动活跃".format(cRate))
            }
            if (durSec in 15..90) {
                pros.add("时长紧凑" to "${durSec}s 适配${platform.ifBlank { "短视频" }}完播节奏")
            } else if (durSec > 300) {
                pros.add("长视频深度" to "${durSec / 60} 分钟体量适合信息沉淀与章节拆解")
            }
            if (title.length in 10..36) {
                pros.add("标题信息清晰" to "${title.length} 字便于信息流快速识别重点")
            } else if (title.length > 48) {
                cons.add("标题偏长" to "${title.length} 字，移动端首屏易折叠")
            }
            return pros.take(3) to cons.take(3)
        }
    }
}

/**
 * Pure on-device social video rule-based deconstruction engine ported from Desktop
 * `social-engine/social-decon.js` (`vttToText`, `detectHook`, `rhythmStats`,
 * timeline beat segmentation, track/audience classification, and honest provenance).
 */
object VideoDeconEngine {

    fun vttToText(raw: String): String {
        val text = raw.trim()
        if (text.isBlank()) return ""
        // Handle YouTube timedtext XML (<text start="..." dur="...">...</text>)
        if (text.startsWith("<?xml") || text.contains("<transcript") || text.contains("<text ")) {
            val parts = Regex("""<text\b[^>]*>(.*?)</text>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .findAll(text)
                .map { cleanCaptionLine(it.groupValues[1]) }
                .filter { it.isNotBlank() }
                .toList()
            if (parts.isNotEmpty()) return dedupRollingLines(parts).joinToString(" ")
        }
        // Handle WebVTT / SRT
        val lines = ArrayList<String>()
        for (rawLine in text.lineSequence()) {
            val l = rawLine.trim()
            if (l.isEmpty()) continue
            if (l.startsWith("WEBVTT", ignoreCase = true) || l.startsWith("Kind:", ignoreCase = true) || l.startsWith("Language:", ignoreCase = true)) continue
            if (l.startsWith("NOTE") || Regex("""^\d+$""").matches(l)) continue
            if (Regex("""^\d{1,2}:\d{2}(?::\d{2})?[.,]\d{3}\s*-->\s*\d{1,2}:""").containsMatchIn(l)) continue
            val clean = cleanCaptionLine(l)
            if (clean.isNotBlank()) lines.add(clean)
        }
        return dedupRollingLines(lines).joinToString(" ")
    }

    private fun cleanCaptionLine(s: String): String = s
        .replace(Regex("""<\d{2}:\d{2}:\d{2}[.,]\d{3}>"""), " ")
        .replace(Regex("""</?c[^>]*>""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""<[^>]+>"""), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun dedupRollingLines(lines: List<String>): List<String> {
        val out = ArrayList<String>(lines.size)
        for (line in lines) {
            val prev = out.lastOrNull()
            if (prev == null) {
                out.add(line)
            } else if (line == prev) {
                continue
            } else if (line.startsWith(prev) && line.length > prev.length) {
                out[out.lastIndex] = line
            } else if (!prev.endsWith(line)) {
                out.add(line)
            }
        }
        return out
    }

    fun extractHashtags(text: String): List<String> =
        Regex("""#([A-Za-z0-9_\u4e00-\u9fa5]{2,24})""")
            .findAll(text)
            .map { "#" + it.groupValues[1] }
            .distinct()
            .take(8)
            .toList()

    fun splitSentences(text: String): List<String> =
        text.split(Regex("""[。！？!?.\n]+"""))
            .map { it.trim() }
            .filter { it.length >= 6 }

    fun detectHook(opening: String, title: String): Pair<String, String> {
        val src = opening.ifBlank { title }.take(120)
        val type = when {
            Regex("""(\?|？|为什么|怎么|如何|how to|why |what if)""", RegexOption.IGNORE_CASE).containsMatchIn(src) ->
                "痛点/悬念提问"
            Regex("""(\d+%|\d+倍|\d+天|\d+分钟|\d+个|\$\d+|\d+k)""", RegexOption.IGNORE_CASE).containsMatchIn(src) ->
                "数字量化/清单"
            Regex("""(不要|千万别|居然|竟然|真相|颠覆|never|stop |secret|truth|nobody)""", RegexOption.IGNORE_CASE).containsMatchIn(src) ->
                "强观点/反常识"
            Regex("""(免费|白嫖|一键|搞定|神器|保姆级|tutorial|guide|workflow)""", RegexOption.IGNORE_CASE).containsMatchIn(src) ->
                "利益/结果前置"
            else -> "场景直切开场"
        }
        return type to src
    }

    fun classifyTrackAndAudience(
        platform: String,
        title: String,
        desc: String,
        transcript: String,
        tags: List<String>
    ): Pair<String, String> {
        val blob = "$title $desc ${tags.joinToString(" ")} ${transcript.take(600)}".lowercase()
        return when {
            Regex("""(ai|llm|gpt|claude|agent|coding|python|react|app|tech|tutorial|教程|开发|软件|评测|数码)""").containsMatchIn(blob) ->
                "科技 / AI工具与效率" to "关注技术提效、AI应用与实操工具的人群"
            Regex("""(finance|invest|stock|crypto|money|创业|商业|副业|赚钱|认知)""").containsMatchIn(blob) ->
                "商业洞察 / 副业成长" to "关注个人变现、商业拆解与财富认知的受众"
            Regex("""(vlog|travel|food|daily|routine|美食|探店|旅行|生活|日常)""").containsMatchIn(blob) ->
                "生活方式 / Vlog纪实" to "${platform.ifBlank { "平台" }}泛生活与兴趣消费用户"
            Regex("""(fitness|workout|health|skin|beauty|穿搭|健身|减脂|护肤)""").containsMatchIn(blob) ->
                "健康美学 / 种草测评" to "高决策转化率的泛消费与垂直人群"
            else -> "泛知识 / 观点表达 ($platform)" to "对${platform.ifBlank { "短视频" }}热门议题感兴趣的泛受众"
        }
    }

    private fun fmtSec(sec: Long): String {
        val s = sec.coerceAtLeast(0L)
        return "${(s / 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}"
    }

    fun buildLocalDeconstruction(
        meta: VideoAnalysisResult,
        durSec: Long,
        desc: String,
        transcript: String,
        tags: List<String> = emptyList(),
        musicInfo: String = "",
        depth: String = "deep",
        lang: String = "zh"
    ): VideoAnalysisResult {
        val t0 = System.currentTimeMillis()
        val hasTranscript = transcript.isNotBlank()
        val sentences = if (hasTranscript) splitSentences(transcript) else splitSentences(desc)
        val (hookType, hookLine) = detectHook(sentences.firstOrNull().orEmpty(), meta.title)
        val (track, audience) = classifyTrackAndAudience(meta.platform, meta.title, desc, transcript, tags)

        val beats = ArrayList<String>()
        val targetBeats = when (depth) {
            "quick" -> 3
            "ultra" -> 6
            else -> 4
        }
        val effectiveDur = if (durSec > 0L) durSec else 60L
        if (hasTranscript && sentences.size >= 3) {
            val step = (sentences.size.toDouble() / targetBeats).coerceAtLeast(1.0)
            for (b in 0 until targetBeats) {
                val idx = (b * step).toInt().coerceAtMost(sentences.lastIndex)
                val ts = fmtSec((effectiveDur * idx) / sentences.size.coerceAtLeast(1))
                val roleLabel = when (b) {
                    0 -> "01 钩子开场"
                    targetBeats - 1 -> "0${b + 1} 收口与互动引导"
                    else -> "0${b + 1} 核心推进"
                }
                beats.add("- `$ts` **$roleLabel**：${sentences[idx].take(110)}")
            }
        } else {
            beats.add("- `00:00` **开场抓手（元数据推导）**：围绕「${hookLine.take(64)}」建立前3秒主题预期")
            beats.add("- `${fmtSec(effectiveDur / 3)}` **信息展开**：" + if (desc.isNotBlank()) desc.take(100) else "结合${meta.platform}常规叙事推进核心卖点")
            beats.add("- `${fmtSec((effectiveDur * 2) / 3)}` **情绪/干货峰值**：通过节奏切换、字幕/B-roll 或对比强化停留")
            beats.add("- `${fmtSec(effectiveDur)}` **结尾留存**：引导点赞、收藏或评论区讨论（注：原平台未暴露公开字幕轨，以上骨架基于公开标题/简介推导）")
        }

        val rhythmNote = if (hasTranscript) {
            val charCount = transcript.length
            val wpm = if (durSec > 0) (charCount * 60.0 / durSec).toInt() else 0
            val avgSent = if (sentences.isNotEmpty()) charCount / sentences.size else charCount
            if (wpm > 0) "信息密度约 $wpm 字/分钟，平均句长 $avgSent 字，共切分 ${sentences.size} 个意群句。"
            else "共提取 ${sentences.size} 个字幕句（$charCount 字），句式密度清晰。"
        } else {
            "平台暂未返回公开字幕/口播轨（${meta.platform}），节奏与段落基于标题、简介及互动数据诚实推演，未编造口播原话。"
        }

        val pros = meta.pros.toMutableList()
        if (hasTranscript && pros.size < 3) {
            pros.add("字幕完整" to "已提取 ${transcript.length} 字原声/字幕文本用于精准拆解")
        }
        val cons = meta.cons.toMutableList()
        if (!hasTranscript && cons.none { it.first.contains("字幕") }) {
            cons.add("缺少公开字幕" to "${meta.platform} 未暴露公开 VTT/XML 字幕轨，口播逐字分析受限")
        }

        val missing = meta.missing.toMutableList()
        if (!hasTranscript && "原声字幕轨" !in missing) missing.add("原声字幕轨")

        val reportMd = buildString {
            append("## ").append(meta.title).append('\n')
            append("- **平台**：").append(meta.platform)
            if (meta.channel.isNotBlank()) append(" · **作者**：").append(meta.channel)
            if (meta.durationText.isNotBlank()) append(" · **时长**：").append(meta.durationText)
            append(" · **采集链路**：`").append(meta.source).append("+local-decon`\n")
            if (meta.views > 0 || meta.likes > 0) {
                append("- **公开互动**：").append(meta.views).append(" 播放 / ").append(meta.likes)
                    .append(" 赞 / ").append(meta.comments).append(" 评论\n")
            }
            if (musicInfo.isNotBlank()) append("- **BGM / 原声**：").append(musicInfo).append('\n')
            if (tags.isNotEmpty()) append("- **标签/话题**：").append(tags.joinToString(" ")).append('\n')
            append("\n### 1. 赛道与 Hook 拆解\n")
            append("- **所属赛道**：").append(track).append('\n')
            append("- **目标受众**：").append(audience).append('\n')
            append("- **前 3 秒钩子**：【").append(hookType).append("】").append(hookLine).append('\n')
            append("- **节奏统计**：").append(rhythmNote).append('\n')
            append("\n### 2. 结构时间线（${beats.size} 幕）\n")
            beats.forEach { append(it).append('\n') }
            if (pros.isNotEmpty() || cons.isNotEmpty()) {
                append("\n### 3. 爆款要素与优化空间\n")
                pros.forEach { append("- **优势 · ${it.first}**：${it.second}\n") }
                cons.forEach { append("- **待优化 · ${it.first}**：${it.second}\n") }
            }
            append("\n### 4. 同款复刻清单\n")
            append("- 前 3 秒直接采用「$hookType」句式抛出核心反差或收益；\n")
            append("- 控制单句长度，每 15-20 秒设置一次视觉切换或观点转折；\n")
            append("- 评论区提前预埋 1 个高讨论度问题，撬动评播比与二次完播。\n")
        }

        val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L) + meta.ms
        val engRatio = if (meta.views > 0) "%.1f%% 点赞率".format(meta.likes * 100.0 / meta.views) else "公开预览"
        return meta.copy(
            hookType = hookType,
            hookLine = hookLine,
            track = track,
            audience = audience,
            timelineCount = beats.size,
            pros = pros.take(4),
            cons = cons.take(4),
            missing = missing,
            verdict = "$track · $hookType（$engRatio）",
            reportMarkdown = reportMd,
            source = "${meta.source}+local-decon",
            ms = ms,
            isFastLook = false
        )
    }
}
