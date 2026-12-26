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


class EngineNet(
    private val ws: WorkspaceManager,
    internal val fs: EngineFs,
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

        val hasProxy = PhoneHttp.hasOverseasRouting()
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
            val overallDeadlineMs = System.currentTimeMillis() + 7_500L
            futures.map { (spec, fut) ->
                try {
                    val remainingMs = (overallDeadlineMs - System.currentTimeMillis()).coerceAtLeast(80L)
                    val list = fut.get(remainingMs, TimeUnit.MILLISECONDS)
                    if (list.isNotEmpty()) {
                        diagnostics.add("${spec.label}:${list.size}")
                    }
                    spec.label to list
                } catch (e: Exception) {
                    runCatching { fut.cancel(true) }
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

    internal fun avoidHostsInternal(): List<String> = avoidHosts()

    fun fastLookVideo(rawUrl: String): VideoAnalysisResult = fastLookVideoImpl(rawUrl)

    fun videoAnalyzeTool(
        args: Map<String, Any?>,
        lang: String = "zh",
        onFastLook: (VideoAnalysisResult) -> Unit = {},
        onProgress: (stage: String, pct: Int) -> Unit = { _, _ -> },
        cancelTag: String = ""
    ): ToolOutput = videoAnalyzeToolImpl(args, lang, onFastLook, onProgress, cancelTag)

    companion object {
        fun extractYoutubeVideoId(url: String): String = VideoNetHelpers.extractYoutubeVideoId(url)
        fun parseInstagramOgCounts(ogDesc: String): IgMeta = VideoNetHelpers.parseInstagramOgCounts(ogDesc)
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

        fun stripHtml(html: String): String {
            val withNewlines = html
                .replace(Regex("(?is)<(script|style|noscript|svg)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("</?(p|div|li|br|h[1-6]|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("<[^>]+>"), " ")
            return withNewlines
                .lineSequence()
                .map { cleanEntities(it) }
                .joinToString("\n")
                .replace(Regex("\n{3,}"), "\n\n")
                .trim()
        }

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

    }
}
