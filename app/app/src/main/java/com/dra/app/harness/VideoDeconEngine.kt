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
            Regex("""(ai|llm|gpt|gemini|deepseek|agent|coding|python|react|app|tech|tutorial|教程|开发|软件|评测|数码)""").containsMatchIn(blob) ->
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

        val zh = lang != "en"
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
                    0 -> if (zh) "01 钩子开场" else "01 Hook Opening"
                    targetBeats - 1 -> if (zh) "0${b + 1} 收口与互动引导" else "0${b + 1} Wrap & CTA"
                    else -> if (zh) "0${b + 1} 核心推进" else "0${b + 1} Core Beat"
                }
                beats.add("- `$ts` **$roleLabel**${if (zh) "：" else ": "}${sentences[idx].take(110)}")
            }
        } else if (zh) {
            beats.add("- `00:00` **开场抓手（元数据推导）**：围绕「${hookLine.take(64)}」建立前3秒主题预期")
            beats.add("- `${fmtSec(effectiveDur / 3)}` **信息展开**：" + if (desc.isNotBlank()) desc.take(100) else "结合${meta.platform}常规叙事推进核心卖点")
            beats.add("- `${fmtSec((effectiveDur * 2) / 3)}` **情绪/干货峰值**：通过节奏切换、字幕/B-roll 或对比强化停留")
            beats.add("- `${fmtSec(effectiveDur)}` **结尾留存**：引导点赞、收藏或评论区讨论（注：原平台未暴露公开字幕轨，以上骨架基于公开标题/简介推导）")
        } else {
            beats.add("- `00:00` **Opening Hook (metadata-derived)**: Set expectations around '${hookLine.take(64)}'")
            beats.add("- `${fmtSec(effectiveDur / 3)}` **Value Setup**: " + if (desc.isNotBlank()) desc.take(100) else "Develop core selling point following ${meta.platform} pacing")
            beats.add("- `${fmtSec((effectiveDur * 2) / 3)}` **Peak / Payoff**: Use pacing shifts, captions/B-roll, or contrast to hold retention")
            beats.add("- `${fmtSec(effectiveDur)}` **Retention CTA**: Prompt likes, saves, or comments (note: no public caption track was exposed)")
        }

        val rhythmNote = if (hasTranscript) {
            val charCount = transcript.length
            val wpm = if (durSec > 0) (charCount * 60.0 / durSec).toInt() else 0
            val avgSent = if (sentences.isNotEmpty()) charCount / sentences.size else charCount
            if (zh) {
                if (wpm > 0) "信息密度约 $wpm 字/分钟，平均句长 $avgSent 字，共切分 ${sentences.size} 个意群句。"
                else "共提取 ${sentences.size} 个字幕句（$charCount 字），句式密度清晰。"
            } else {
                if (wpm > 0) "Density ~${wpm} chars/min, avg sentence ${avgSent} chars across ${sentences.size} segments."
                else "Extracted ${sentences.size} caption segments ($charCount chars)."
            }
        } else if (zh) {
            "平台暂未返回公开字幕/口播轨（${meta.platform}），节奏与段落基于标题、简介及互动数据诚实推演，未编造口播原话。"
        } else {
            "No public caption track returned by ${meta.platform}; structure is inferred honestly from title, description, and engagement metadata."
        }

        val pros = meta.pros.toMutableList()
        if (hasTranscript && pros.size < 3) {
            pros.add(if (zh) ("字幕完整" to "已提取 ${transcript.length} 字原声/字幕文本用于精准拆解") else ("Captions available" to "Extracted ${transcript.length} chars of transcript"))
        }
        val cons = meta.cons.toMutableList()
        if (!hasTranscript && cons.none { it.first.contains("字幕") || it.first.contains("caption", true) }) {
            cons.add(if (zh) ("缺少公开字幕" to "${meta.platform} 未暴露公开 VTT/XML 字幕轨，口播逐字分析受限") else ("No public captions" to "${meta.platform} did not expose a public VTT/XML caption track"))
        }

        val missing = meta.missing.toMutableList()
        val missingCapLabel = if (zh) "原声字幕轨" else "caption track"
        if (!hasTranscript && missingCapLabel !in missing) missing.add(missingCapLabel)

        val reportMd = buildString {
            append("## ").append(meta.title).append('\n')
            if (zh) {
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
            } else {
                append("- **Platform**: ").append(meta.platform)
                if (meta.channel.isNotBlank()) append(" · **Creator**: ").append(meta.channel)
                if (meta.durationText.isNotBlank()) append(" · **Duration**: ").append(meta.durationText)
                append(" · **Pipeline**: `").append(meta.source).append("+local-decon`\n")
                if (meta.views > 0 || meta.likes > 0) {
                    append("- **Engagement**: ").append(meta.views).append(" views / ").append(meta.likes)
                        .append(" likes / ").append(meta.comments).append(" comments\n")
                }
                if (musicInfo.isNotBlank()) append("- **Audio / BGM**: ").append(musicInfo).append('\n')
                if (tags.isNotEmpty()) append("- **Tags**: ").append(tags.joinToString(" ")).append('\n')
                append("\n### 1. Niche & Hook Breakdown\n")
                append("- **Niche**: ").append(track).append('\n')
                append("- **Audience**: ").append(audience).append('\n')
                append("- **First 3s Hook**: [").append(hookType).append("] ").append(hookLine).append('\n')
                append("- **Pacing**: ").append(rhythmNote).append('\n')
                append("\n### 2. Structure Timeline (${beats.size} beats)\n")
                beats.forEach { append(it).append('\n') }
                if (pros.isNotEmpty() || cons.isNotEmpty()) {
                    append("\n### 3. Strengths & Opportunities\n")
                    pros.forEach { append("- **Strength · ${it.first}**: ${it.second}\n") }
                    cons.forEach { append("- **Improve · ${it.first}**: ${it.second}\n") }
                }
                append("\n### 4. Remake Checklist\n")
                append("- Open the first 3s with a '$hookType' contrast or payoff statement;\n")
                append("- Keep sentences tight and introduce a visual cut or pivot every 15-20s;\n")
                append("- Seed one discussion question in the comments to lift replay and comment ratio.\n")
            }
        }

        val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L) + meta.ms
        val engRatio = if (meta.views > 0) {
            val fmt = "%.1f%%".format(java.util.Locale.US, meta.likes * 100.0 / meta.views)
            if (zh) "$fmt 点赞率" else "$fmt like ratio"
        } else {
            if (zh) "公开预览" else "public preview"
        }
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
