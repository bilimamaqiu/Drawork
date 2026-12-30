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



internal data class RichVideoContext(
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

data class IgMeta(
    val likes: Long = 0L,
    val comments: Long = 0L,
    val author: String = "",
    val caption: String = ""
)

internal object VideoNetHelpers {
            val PIPED_HOSTS = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.reallyaweso.me"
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

            fun parseCompactMetric(raw: String): Long {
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
            val s = EngineNet.cleanEntities(ogDesc)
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

            fun extractMetaTag(html: String, propOrName: String): String {
            val rx = Regex(
                """<meta[^>]+(?:property|name)\s*=\s*["']${Regex.escape(propOrName)}["'][^>]+content\s*=\s*["']([^"']+)["']|<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+(?:property|name)\s*=\s*["']${Regex.escape(propOrName)}["']""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val m = rx.find(html) ?: return ""
            return EngineNet.cleanEntities((m.groupValues[1] + m.groupValues[2]).trim())
        }

            fun extractHtmlTitle(html: String): String {
            val m = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
                ?: return ""
            return EngineNet.cleanEntities(m.groupValues[1])
        }

            fun deriveProsCons(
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

internal fun EngineNet.resolveShortUrlIfNeeded(rawUrl: String): String {
        val safeInitial = HarnessCore.safeUrl(rawUrl) ?: return rawUrl
        val host = runCatching { java.net.URI(safeInitial).host?.lowercase().orEmpty() }.getOrDefault("")
        val shortHosts = setOf("b23.tv", "v.douyin.com", "xhslink.com", "vm.tiktok.com", "vt.tiktok.com", "t.co", "youtu.be")
        val isShort = shortHosts.any { host == it || host.endsWith(".$it") }
        if (!isShort) return safeInitial
        return runCatching {
            var current = safeInitial
            repeat(4) {
                val u = java.net.URL(current)
                val conn = PhoneHttp.openConnection(current).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                }
                val (code, loc) = try {
                    conn.responseCode to conn.getHeaderField("Location")?.trim().orEmpty()
                } finally {
                    runCatching { conn.disconnect() }
                }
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
internal fun EngineNet.fastLookVideoImpl(rawUrl: String): VideoAnalysisResult =
        extractRichVideoImpl(rawUrl, fetchTranscript = false, cancelTag = "").fast

private fun EngineNet.extractRichVideoImpl(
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
            val r = PhoneHttp.call("https://api.bilibili.com/x/web-interface/view?bvid=$bvid", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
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
                            avoidHosts = avoidHostsInternal(),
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
            val tw = PhoneHttp.call("https://www.tikwm.com/api/?url=$enc", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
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
                val r = PhoneHttp.call("https://www.tiktok.com/oembed?url=$enc", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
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
                avoidHosts = avoidHostsInternal(),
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
                    title = VideoNetHelpers.extractMetaTag(html, "og:title").ifBlank { VideoNetHelpers.extractHtmlTitle(html) }
                    desc = VideoNetHelpers.extractMetaTag(html, "og:description")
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
                avoidHosts = avoidHostsInternal(),
                cancelTag = cancelTag
            )
            if (xr.ok && xr.text.isNotBlank()) {
                val html = xr.text
                title = VideoNetHelpers.extractMetaTag(html, "og:title").ifBlank { VideoNetHelpers.extractHtmlTitle(html) }
                desc = VideoNetHelpers.extractMetaTag(html, "og:description").ifBlank { VideoNetHelpers.extractMetaTag(html, "description") }
                coverUrl = VideoNetHelpers.extractMetaTag(html, "og:image")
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
            val oembed = PhoneHttp.call("https://www.youtube.com/oembed?url=$enc&format=json", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
                .let { if (it.ok) it else PhoneHttp.call("https://noembed.com/embed?url=$enc", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag) }
            if (oembed.ok) {
                val m = JsonCodec.parseMap(oembed.text)
                val oeTitle = HarnessCore.mapStr(m, "title")
                if (oeTitle.isNotBlank()) {
                    title = oeTitle
                    author = HarnessCore.mapStr(m, "author_name")
                    src = "youtube-oembed"
                }
            }
            val vid = VideoNetHelpers.extractYoutubeVideoId(u)
            if (vid.isNotBlank()) {
                for (host in VideoNetHelpers.PIPED_HOSTS) {
                    val pr = PhoneHttp.call("$host/streams/$vid", maxBytes = 750_000L, avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
                    if (pr.ok && pr.text.trimStart().startsWith("{")) {
                        val m = JsonCodec.parseMap(pr.text)
                        val pt = HarnessCore.mapStr(m, "title")
                        if (pt.isNotBlank()) {
                            if (title.isBlank()) title = pt
                            if (author.isBlank()) author = HarnessCore.mapStr(m, "uploader")
                            if (durSec <= 0L) durSec = (m["duration"] as? Number)?.toLong() ?: 0L
                            if (views <= 0L) views = (m["views"] as? Number)?.toLong() ?: 0L
                            if (likes <= 0L) likes = (m["likes"] as? Number)?.toLong() ?: 0L
                            if (desc.isBlank()) desc = EngineNet.cleanEntities(EngineNet.stripHtml(HarnessCore.mapStr(m, "description")))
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
                        val sr = PhoneHttp.call(chosenSubUrl, maxBytes = 900_000L, avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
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
            val r = PhoneHttp.call(u, maxBytes = 650_000L, avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
            if (r.ok) {
                val html = r.text
                val ogTitle = VideoNetHelpers.extractMetaTag(html, "og:title")
                val ogDesc = VideoNetHelpers.extractMetaTag(html, "og:description")
                val ig = VideoNetHelpers.parseInstagramOgCounts(ogDesc)
                likes = ig.likes
                comments = ig.comments
                if (ig.author.isNotBlank()) author = ig.author
                desc = ig.caption.ifBlank { ogDesc }
                title = ig.caption.take(120).ifBlank { ogTitle }.ifBlank { VideoNetHelpers.extractHtmlTitle(html) }
                if (title.isNotBlank()) src = "instagram-meta"
            }
        }

        // 5. X / Twitter: fxtwitter JSON -> publish.twitter.com/oembed
        if (title.isBlank() && (platform == "X/Twitter" || platform == "X")) {
            val statusMatch = Regex("""(?:twitter\.com|x\.com)/([^/?#]+)/status/(\d+)""", RegexOption.IGNORE_CASE).find(u)
            if (statusMatch != null) {
                val user = statusMatch.groupValues[1]
                val sid = statusMatch.groupValues[2]
                val fx = PhoneHttp.call("https://api.fxtwitter.com/$user/status/$sid", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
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
                val oe = PhoneHttp.call("https://publish.twitter.com/oembed?url=$enc", avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
                if (oe.ok) {
                    val m = JsonCodec.parseMap(oe.text)
                    author = HarnessCore.mapStr(m, "author_name")
                    val txt = EngineNet.stripHtml(HarnessCore.mapStr(m, "html"))
                    title = txt.take(120)
                    desc = txt
                    if (title.isNotBlank()) src = "x-oembed"
                }
            }
        }

        // 6. Generic public page HTML meta (expands short links like b23.tv / v.douyin.com / xhslink.com)
        if (title.isBlank()) {
            val r = PhoneHttp.call(u, maxBytes = 650_000L, avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
            if (r.ok) {
                val html = r.text
                title = VideoNetHelpers.extractMetaTag(html, "og:title").ifBlank { VideoNetHelpers.extractHtmlTitle(html) }
                desc = VideoNetHelpers.extractMetaTag(html, "og:description")
                author = VideoNetHelpers.extractMetaTag(html, "author")
                if (coverUrl.isBlank()) coverUrl = VideoNetHelpers.extractMetaTag(html, "og:image")
                if (playUrl.isBlank()) {
                    val vMeta = VideoNetHelpers.extractMetaTag(html, "og:video:url").ifBlank { VideoNetHelpers.extractMetaTag(html, "og:video") }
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
        val zh = com.dra.app.ui.S.isZh()
        if (title.isBlank() && playUrl.isBlank()) {
            val proxyLabel = PhoneHttp.detectedProxyLabel()
            val errMsg = if (PhoneHttp.isOverseasUrl(u) && proxyLabel.isBlank()) {
                if (zh) "外部平台 ($finalPlat) 当前手机直连不可达。请在【设置 → 网络与代理设置】开启手机/系统代理或填入代理地址。"
                else "External host ($finalPlat) unreachable directly. Enable a phone/VPN proxy or configure Settings -> Network & Proxy."
            } else if (PhoneHttp.isOverseasUrl(u)) {
                if (zh) "已走代理 ($proxyLabel) 仍未取到公开预览，可能该作品受风控/私密或需登录查看。"
                else "Public preview unavailable via proxy ($proxyLabel); post may be private or gated."
            } else {
                if (zh) "暂未获取到公开预览（可能需要登录或受风控）。" else "Public preview unavailable (may require login)."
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
        if (title.isBlank()) title = if (zh) "$finalPlat 视频" else "$finalPlat Video"

        tags.addAll(VideoDeconEngine.extractHashtags("$title\n$desc"))
        val durTxt = if (durSec > 0) "${durSec / 60}:${(durSec % 60).toString().padStart(2, '0')}" else ""
        val missing = ArrayList<String>().apply {
            if (author.isBlank()) add(if (zh) "作者" else "Author")
            if (durSec <= 0) add(if (zh) "时长" else "Duration")
            if (views <= 0) add(if (zh) "播放量" else "Views")
        }
        val (pros, cons) = VideoNetHelpers.deriveProsCons(title, durSec, views, likes, comments, finalPlat)
        val md = buildString {
            append("### ").append(title).append('\n')
            append(if (zh) "- 平台: " else "- Platform: ").append(finalPlat)
            if (author.isNotBlank()) append(if (zh) " · 作者: " else " · Author: ").append(author)
            if (durTxt.isNotBlank()) append(if (zh) " · 时长: " else " · Duration: ").append(durTxt)
            append('\n')
            if (views > 0) {
                append(if (zh) "- 互动: $views 播放 / $likes 赞 / $comments 评论\n" else "- Engagement: $views views / $likes likes / $comments comments\n")
            }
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

private fun EngineNet.unescapeJsonStr(raw: String): String {
        val parsed = JsonCodec.parseOrNull("{\"v\":\"$raw\"}") as? Map<*, *>
        return parsed?.get("v")?.toString() ?: raw.replace("\\u002F", "/").replace("\\/", "/").replace("\\u0026", "&")
    }

private fun EngineNet.pickBestSubtitleUrl(subList: List<Map<*, *>>): String {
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

private fun EngineNet.fetchYoutubeWatchCaptions(vid: String, cancelTag: String): String {
        val page = PhoneHttp.call(
            "https://www.youtube.com/watch?v=$vid&hl=en&bpctr=9999999999",
            maxBytes = 750_000L,
            avoidHosts = avoidHostsInternal(),
            cancelTag = cancelTag
        )
        if (!page.ok || page.text.isBlank()) return ""
        val idx = page.text.indexOf("\"captionTracks\":[")
        if (idx < 0) return ""
        val sub = page.text.substring(idx + "\"captionTracks\":".length)
        var depth = 0
        var end = -1
        var inString = false
        var escaped = false
        for (i in sub.indices) {
            val ch = sub[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) {
                        end = i + 1
                        break
                    }
                }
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
        val cap = PhoneHttp.call(capUrl, maxBytes = 900_000L, avoidHosts = avoidHostsInternal(), cancelTag = cancelTag)
        if (!cap.ok || cap.text.isBlank()) return ""
        return VideoDeconEngine.vttToText(cap.text)
    }

internal fun EngineNet.videoAnalyzeToolImpl(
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
        val ctx = extractRichVideoImpl(url, fetchTranscript = true, cancelTag = cancelTag)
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
