package com.dra.app.harness

import java.io.File
import java.util.Locale

data class PortableImportPreview(
    val assistantName: String,
    val userCallName: String,
    val soulMarkdown: String,
    val userMarkdown: String,
    val memories: List<DruleMemoryItem>,
    val goalsMarkdown: String,
    val journalMarkdown: String,
    val routines: List<DruleRoutine>,
    val conflictCount: Int,
    val redactedSecrets: Int,
    val sourceFormat: String
)

/**
 * Portable assistant import/export between Drawork, Muse, and other personal assistants.
 *
 * Pure JVM (no Android imports). All exported and imported text fields are redacted via
 * [DruleInboxHelper.redactForCloudPrompt] (plus a tight short-prefix guard for synthetic
 * `sk-` / `ghp_` tokens) so credentials are never persisted or shared accidentally.
 */
object DrulePortability {
    const val SCHEMA_PORTABLE_V1 = "drawork.assistant.portable.v1"
    const val SCHEMA_MEMORIES_V2 = "drawork.drule.memories.v2"

    private val REDACT_MARKER_RX = Regex("""\[(?:REDACTED|CARD|AMOUNT)\]""")
    private val EXTRA_SHORT_TOKEN_RX = Regex("""\b(?:sk-|gh[pousr]_)(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9_-]{12,}\b""")

    private val HEADING_RX = Regex("""^#{1,3}\s*(?:\d+[.)、]?\s*)?(.+?)\s*$""")
    private val MEMORY_RICH_RX = Regex(
        """^[-*•]\s*\[([A-Za-z]+)\]\s*(?:\[(?:置顶|pinned)\]\s*)?\*\*(.+?)\*\*\s*\(([\s\S]*?)\)(?:\s+((?:#[^\s#]+\s*)+))?(?:\s*<!--\s*id:([^>\s]+)\s*-->)?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val MEMORY_TYPED_RX = Regex("""^[-*•]\s*\[([A-Za-z]+)\]\s*(?:\[(?:置顶|pinned)\]\s*)?([^:：]+)[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val MEMORY_BOLD_KV_RX = Regex("""^[-*•]\s*\*\*(.+?)\*\*\s*[:：\-—]\s*(.+)$""")
    private val MEMORY_KV_RX = Regex("""^[-*•]\s*([^:：]{1,40})[:：]\s*(.+)$""")
    private val BULLET_RX = Regex("""^(?:[-*•]|\d+[.)、])\s+(.+)$""")
    private val ROUTINE_RICH_RX = Regex(
        """^[-*•]\s*\[(ON|OFF)\]\s*(.+?)\s*\(([^)]+)\)(?:\s*[—\-–]\s*(.+))?$""",
        RegexOption.IGNORE_CASE
    )
    private val HM_RX = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val INTERVAL_RX = Regex("""(?:每|every)\s*(\d{1,5})\s*(?:m|min|分钟)""", RegexOption.IGNORE_CASE)

    private val META_ASSISTANT_RX = Regex("""^[-*•]?\s*(?:assistant|assistant\s*name|name|名字|助理名|助理)\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val META_USER_RX = Regex("""^[-*•]?\s*(?:user|user\s*call\s*name|call\s*name|称呼|用户|用户名)\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val PLACEHOLDER_MEMORY_RX = Regex("""^[（(]?(?:暂无长期记忆|no long-term memories yet|暂无|无|none)[)）]?$""", RegexOption.IGNORE_CASE)

    private data class RedactCounter(var count: Int = 0) {
        fun redact(raw: String): String {
            if (raw.isEmpty()) return raw
            val before = REDACT_MARKER_RX.findAll(raw).count()
            var out = DruleInboxHelper.redactForCloudPrompt(raw)
            out = EXTRA_SHORT_TOKEN_RX.replace(out, "[REDACTED]")
            val after = REDACT_MARKER_RX.findAll(out).count()
            if (after > before) count += (after - before)
            return out
        }
    }

    private fun redactOnly(raw: String): String = RedactCounter().redact(raw)

    fun parseExternalAssistantBundle(
        rawText: String,
        existingMemories: List<DruleMemoryItem> = emptyList()
    ): PortableImportPreview {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return PortableImportPreview("", "", "", "", emptyList(), "", "", emptyList(), 0, 0, "empty")
        }
        val counter = RedactCounter()
        val parsedJson = if (trimmed.startsWith("{")) JsonCodec.parseOrNull(trimmed) as? Map<*, *> else null
        val preview = when {
            parsedJson != null -> parseJsonMap(parsedJson, counter)
            hasKnownMarkdownHeading(trimmed) -> parseMarkdownSections(trimmed, counter)
            else -> parseFreeformText(trimmed, counter)
        }
        val conflicts = preview.memories.count { m ->
            DruleMemoryV2.findConflict(existingMemories, m.kind, m.title, m.detail) != null
        }
        return preview.copy(
            conflictCount = conflicts,
            redactedSecrets = counter.count
        )
    }

    private fun parseJsonMap(root: Map<*, *>, counter: RedactCounter): PortableImportPreview {
        val now = System.currentTimeMillis()
        val schema = HarnessCore.mapStr(root, "schema").trim()
        val docsMap = root["docs"] as? Map<*, *>
        val cfgMap = root["config"] as? Map<*, *>

        val format = when {
            schema == SCHEMA_PORTABLE_V1 -> SCHEMA_PORTABLE_V1
            schema == SCHEMA_MEMORIES_V2 -> SCHEMA_MEMORIES_V2
            root.containsKey("memories") &&
                !root.containsKey("soul") &&
                !root.containsKey("soulMarkdown") &&
                !root.containsKey("persona") &&
                !root.containsKey("routines") &&
                docsMap == null &&
                cfgMap == null -> SCHEMA_MEMORIES_V2
            else -> "json.generic"
        }

        val assistantName = counter.redact(
            HarnessCore.mapStr(root, "assistantName")
                .ifBlank { HarnessCore.mapStr(root, "name") }
                .ifBlank { HarnessCore.mapStr(root, "botName") }
                .ifBlank { HarnessCore.mapStr(cfgMap, "assistantName") }
                .trim()
                .take(40)
        )
        val userCallName = counter.redact(
            HarnessCore.mapStr(root, "userCallName")
                .ifBlank { HarnessCore.mapStr(root, "userName") }
                .ifBlank { HarnessCore.mapStr(root, "callUser") }
                .ifBlank { HarnessCore.mapStr(cfgMap, "userCallName") }
                .trim()
                .take(40)
        )
        val soulRaw = HarnessCore.mapStr(root, "soulMarkdown")
            .ifBlank { HarnessCore.mapStr(root, "soul") }
            .ifBlank { HarnessCore.mapStr(root, "persona") }
            .ifBlank { HarnessCore.mapStr(root, "systemPrompt") }
            .ifBlank { HarnessCore.mapStr(root, "instructions") }
            .ifBlank { HarnessCore.mapStr(docsMap, "SOUL.md") }
            .ifBlank { HarnessCore.mapStr(cfgMap, "customPersona") }
        val userRaw = HarnessCore.mapStr(root, "userMarkdown")
            .ifBlank { HarnessCore.mapStr(root, "user") }
            .ifBlank { HarnessCore.mapStr(root, "profile") }
            .ifBlank { HarnessCore.mapStr(docsMap, "USER.md") }
        val goalsRaw = HarnessCore.mapStr(root, "goalsMarkdown")
            .ifBlank { HarnessCore.mapStr(root, "goals") }
            .ifBlank { HarnessCore.mapStr(docsMap, "GOALS.md") }
        val journalRaw = HarnessCore.mapStr(root, "journalMarkdown")
            .ifBlank { HarnessCore.mapStr(root, "journal") }
            .ifBlank { HarnessCore.mapStr(docsMap, "JOURNAL.md") }

        val memories = parseJsonMemories(root["memories"], now, counter).ifEmpty {
            val memDoc = HarnessCore.mapStr(docsMap, "MEMORY.md")
            if (memDoc.isNotBlank()) parseMemoryLines(memDoc, now, counter) else emptyList()
        }
        val routines = parseJsonRoutines(root["routines"], now, counter)

        return PortableImportPreview(
            assistantName = assistantName,
            userCallName = userCallName,
            soulMarkdown = counter.redact(soulRaw.trim()),
            userMarkdown = counter.redact(userRaw.trim()),
            memories = memories,
            goalsMarkdown = counter.redact(goalsRaw.trim()),
            journalMarkdown = counter.redact(journalRaw.trim()),
            routines = routines,
            conflictCount = 0,
            redactedSecrets = 0,
            sourceFormat = format
        )
    }

    private fun parseJsonMemories(rawArr: Any?, nowMs: Long, counter: RedactCounter): List<DruleMemoryItem> {
        val list = rawArr as? List<*> ?: return emptyList()
        val out = ArrayList<DruleMemoryItem>()
        list.take(500).forEachIndexed { idx, entry ->
            when (entry) {
                is Map<*, *> -> {
                    val rawTitle = HarnessCore.mapStr(entry, "title").trim()
                    val rawDetail = HarnessCore.mapStr(entry, "detail")
                        .ifBlank { HarnessCore.mapStr(entry, "content") }
                        .ifBlank { HarnessCore.mapStr(entry, "text") }
                        .trim()
                    if (rawTitle.isBlank() && rawDetail.isBlank()) return@forEachIndexed
                    val title = counter.redact(rawTitle).take(120)
                    val detail = counter.redact(rawDetail).take(1200)
                    val tags = (entry["tags"] as? List<*>)
                        ?.mapNotNull { counter.redact(it?.toString()?.trim().orEmpty()).takeIf(String::isNotBlank)?.take(24) }
                        ?.distinct()?.take(8).orEmpty()
                    out.add(
                        DruleMemoryItem(
                            id = HarnessCore.mapStr(entry, "id").ifBlank { "dm_imp_${nowMs.toString(36)}_$idx" }.take(64),
                            kind = DruleMemoryV2.normalizeKind(HarnessCore.mapStr(entry, "kind", "fact")),
                            title = title.ifBlank { detail.take(36) },
                            detail = detail.ifBlank { title },
                            updatedAt = (entry["updatedAt"] as? Number)?.toLong() ?: nowMs,
                            source = HarnessCore.mapStr(entry, "source", "import").ifBlank { "import" }.take(24),
                            confidence = ((entry["confidence"] as? Number)?.toFloat() ?: 0.9f).coerceIn(0.1f, 1.0f),
                            lastUsedAt = (entry["lastUsedAt"] as? Number)?.toLong() ?: 0L,
                            expiresAt = (entry["expiresAt"] as? Number)?.toLong() ?: 0L,
                            pinned = HarnessCore.mapBool(entry, "pinned", false),
                            workspaceId = HarnessCore.mapStr(entry, "workspaceId").take(64),
                            tags = tags
                        )
                    )
                }
                is String -> {
                    val clean = counter.redact(entry.trim())
                    if (clean.isNotBlank() && !PLACEHOLDER_MEMORY_RX.matches(clean)) {
                        out.add(
                            DruleMemoryItem(
                                id = "dm_imp_${nowMs.toString(36)}_$idx",
                                kind = "fact",
                                title = clean.take(36),
                                detail = clean.take(1200),
                                updatedAt = nowMs,
                                source = "import",
                                confidence = 0.85f
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun parseJsonRoutines(rawArr: Any?, nowMs: Long, counter: RedactCounter): List<DruleRoutine> {
        val list = rawArr as? List<*> ?: return emptyList()
        val out = ArrayList<DruleRoutine>()
        list.take(100).forEachIndexed { idx, entry ->
            when (entry) {
                is Map<*, *> -> {
                    val title = counter.redact(
                        HarnessCore.mapStr(entry, "title").ifBlank { HarnessCore.mapStr(entry, "name") }.trim()
                    ).take(120)
                    val prompt = counter.redact(
                        HarnessCore.mapStr(entry, "prompt").ifBlank { HarnessCore.mapStr(entry, "instruction") }.trim()
                    ).take(1600)
                    if (title.isBlank() && prompt.isBlank()) return@forEachIndexed
                    out.add(
                        DruleRoutine(
                            id = HarnessCore.mapStr(entry, "id").ifBlank { "rt_imp_${nowMs.toString(36)}_$idx" }.take(64),
                            title = title.ifBlank { prompt.take(40) },
                            prompt = prompt.ifBlank { title },
                            hour = HarnessCore.mapInt(entry, "hour", 9).coerceIn(0, 23),
                            minute = HarnessCore.mapInt(entry, "minute", 0).coerceIn(0, 59),
                            intervalMinutes = HarnessCore.mapInt(entry, "intervalMinutes", 0).coerceAtLeast(0),
                            oneShot = HarnessCore.mapBool(entry, "oneShot", false),
                            triggerAtMs = (entry["triggerAtMs"] as? Number)?.toLong() ?: 0L,
                            enabled = HarnessCore.mapBool(entry, "enabled", true),
                            lastRunAt = (entry["lastRunAt"] as? Number)?.toLong() ?: 0L,
                            lastRunDayKey = HarnessCore.mapStr(entry, "lastRunDayKey"),
                            lastSummary = counter.redact(HarnessCore.mapStr(entry, "lastSummary")).take(360)
                        )
                    )
                }
                is String -> {
                    parseRoutineLine(entry, idx, nowMs, counter)?.let { out.add(it) }
                }
            }
        }
        return out
    }

    private fun classifySectionHeading(headingText: String): String? {
        val norm = headingText.trim()
            .removeSuffix(".md").removeSuffix(".MD")
            .substringBefore('/').substringBefore('／').substringBefore('(').substringBefore('（')
            .trim()
            .uppercase(Locale.ROOT)
        return when (norm) {
            "SOUL", "人设", "灵魂", "IDENTITY", "PERSONA" -> "soul"
            "USER", "用户", "偏好", "PROFILE" -> "user"
            "MEMORY", "MEMORIES", "记忆" -> "memory"
            "GOALS", "GOAL", "目标" -> "goals"
            "JOURNAL", "日志", "日记" -> "journal"
            "ROUTINES", "ROUTINE", "例程", "定时任务", "SCHEDULE" -> "routines"
            else -> null
        }
    }

    private fun hasKnownMarkdownHeading(text: String): Boolean =
        text.lineSequence().any { line ->
            val m = HEADING_RX.matchEntire(line.trim()) ?: return@any false
            classifySectionHeading(m.groupValues[1]) != null
        }

    private fun parseMarkdownSections(raw: String, counter: RedactCounter): PortableImportPreview {
        val now = System.currentTimeMillis()
        val sections = linkedMapOf<String, MutableList<String>>()
        var currentKey: String? = null
        var assistantName = ""
        var userCallName = ""

        for (line in raw.lines()) {
            val trimmed = line.trim()
            val hm = HEADING_RX.matchEntire(trimmed)
            val sec = hm?.let { classifySectionHeading(it.groupValues[1]) }
            if (sec != null) {
                currentKey = sec
                sections.getOrPut(sec) { ArrayList() }
                continue
            }
            if (currentKey == null) {
                META_ASSISTANT_RX.matchEntire(trimmed)?.let {
                    if (assistantName.isBlank()) assistantName = it.groupValues[1].trim().take(40)
                }
                META_USER_RX.matchEntire(trimmed)?.let {
                    if (userCallName.isBlank()) userCallName = it.groupValues[1].trim().take(40)
                }
            } else {
                sections.getOrPut(currentKey) { ArrayList() }.add(line)
            }
        }

        val soulText = sections["soul"]?.joinToString("\n")?.trim().orEmpty()
        val userText = sections["user"]?.joinToString("\n")?.trim().orEmpty()
        val memText = sections["memory"]?.joinToString("\n")?.trim().orEmpty()
        val goalsText = sections["goals"]?.joinToString("\n")?.trim().orEmpty()
        val journalText = sections["journal"]?.joinToString("\n")?.trim().orEmpty()
        val routinesText = sections["routines"]?.joinToString("\n")?.trim().orEmpty()

        if (assistantName.isBlank() && soulText.isNotBlank()) {
            for (l in soulText.lines()) {
                val m = META_ASSISTANT_RX.matchEntire(l.trim())
                if (m != null) {
                    assistantName = m.groupValues[1].trim().take(40)
                    break
                }
            }
        }
        if (userCallName.isBlank() && userText.isNotBlank()) {
            for (l in userText.lines()) {
                val m = META_USER_RX.matchEntire(l.trim())
                if (m != null) {
                    userCallName = m.groupValues[1].trim().take(40)
                    break
                }
            }
        }

        val safeAssistant = counter.redact(assistantName)
        val safeUserCall = counter.redact(userCallName)
        val safeSoul = counter.redact(soulText)
        val safeUser = counter.redact(userText)
        val safeGoals = counter.redact(goalsText)
        val safeJournal = counter.redact(journalText)
        val memories = parseMemoryLines(memText, now, counter)
        val routines = parseRoutineLines(routinesText, now, counter)

        return PortableImportPreview(
            assistantName = safeAssistant,
            userCallName = safeUserCall,
            soulMarkdown = safeSoul,
            userMarkdown = safeUser,
            memories = memories,
            goalsMarkdown = safeGoals,
            journalMarkdown = safeJournal,
            routines = routines,
            conflictCount = 0,
            redactedSecrets = 0,
            sourceFormat = "markdown.sections"
        )
    }

    private fun parseFreeformText(raw: String, counter: RedactCounter): PortableImportPreview {
        val now = System.currentTimeMillis()
        val bullets = ArrayList<String>()
        val prose = ArrayList<String>()
        for (line in raw.lines()) {
            val t = line.trim()
            if (t.isBlank()) continue
            val bm = BULLET_RX.matchEntire(t)
            if (bm != null) bullets.add(t) else prose.add(t)
        }
        val memSource = if (bullets.isNotEmpty()) bullets.joinToString("\n") else ""
        val memories = if (memSource.isNotBlank()) {
            parseMemoryLines(memSource, now, counter)
        } else {
            prose.filter { it.length >= 6 }.take(40).mapIndexed { idx, line ->
                val safe = counter.redact(line)
                DruleMemoryItem(
                    id = "dm_imp_${now.toString(36)}_$idx",
                    kind = "fact",
                    title = safe.take(36),
                    detail = safe.take(1200),
                    updatedAt = now,
                    source = "import",
                    confidence = 0.75f
                )
            }
        }
        val soulMarkdown = if (prose.isNotEmpty()) counter.redact(prose.joinToString("\n")) else ""
        return PortableImportPreview(
            assistantName = "",
            userCallName = "",
            soulMarkdown = soulMarkdown,
            userMarkdown = "",
            memories = memories,
            goalsMarkdown = "",
            journalMarkdown = "",
            routines = emptyList(),
            conflictCount = 0,
            redactedSecrets = 0,
            sourceFormat = "text.freeform"
        )
    }

    private fun parseMemoryLines(text: String, nowMs: Long, counter: RedactCounter): List<DruleMemoryItem> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<DruleMemoryItem>()
        val seen = HashSet<String>()
        text.lines().forEachIndexed { idx, rawLine ->
            val t = rawLine.trim()
            if (t.isBlank() || PLACEHOLDER_MEMORY_RX.matches(t) || t.startsWith("#")) return@forEachIndexed
            val rich = MEMORY_RICH_RX.matchEntire(t)
            if (rich != null) {
                val pinned = t.contains("[置顶]") || t.contains("[pinned]", ignoreCase = true)
                val kind = DruleMemoryV2.normalizeKind(rich.groupValues[1])
                val title = counter.redact(rich.groupValues[2].trim()).take(120)
                val detail = counter.redact(rich.groupValues[3].trim()).take(1200)
                val tags = rich.groupValues[4].split(Regex("""\s+"""))
                    .mapNotNull { it.removePrefix("#").trim().takeIf(String::isNotBlank) }
                    .map { counter.redact(it).take(24) }
                    .distinct().take(8)
                val id = rich.groupValues[5].trim().ifBlank { "dm_imp_${nowMs.toString(36)}_$idx" }.take(64)
                if (title.isNotBlank() && seen.add("$kind|$title|$detail")) {
                    out.add(DruleMemoryItem(id, kind, title, detail.ifBlank { title }, nowMs, "import", 0.9f, pinned = pinned, tags = tags))
                }
                return@forEachIndexed
            }
            val typed = MEMORY_TYPED_RX.matchEntire(t)
            if (typed != null) {
                val pinned = t.contains("[置顶]") || t.contains("[pinned]", ignoreCase = true)
                val kind = DruleMemoryV2.normalizeKind(typed.groupValues[1])
                val title = counter.redact(typed.groupValues[2].trim()).take(120)
                val detail = counter.redact(typed.groupValues[3].trim()).take(1200)
                if (title.isNotBlank() && seen.add("$kind|$title|$detail")) {
                    out.add(DruleMemoryItem("dm_imp_${nowMs.toString(36)}_$idx", kind, title, detail, nowMs, "import", 0.85f, pinned = pinned))
                }
                return@forEachIndexed
            }
            val boldKv = MEMORY_BOLD_KV_RX.matchEntire(t)
            if (boldKv != null) {
                val title = counter.redact(boldKv.groupValues[1].trim()).take(120)
                val detail = counter.redact(boldKv.groupValues[2].trim()).take(1200)
                if (title.isNotBlank() && seen.add("fact|$title|$detail")) {
                    out.add(DruleMemoryItem("dm_imp_${nowMs.toString(36)}_$idx", "fact", title, detail, nowMs, "import", 0.85f))
                }
                return@forEachIndexed
            }
            val kv = MEMORY_KV_RX.matchEntire(t)
            if (kv != null) {
                val title = counter.redact(kv.groupValues[1].trim()).take(120)
                val detail = counter.redact(kv.groupValues[2].trim()).take(1200)
                if (title.isNotBlank() && seen.add("fact|$title|$detail")) {
                    out.add(DruleMemoryItem("dm_imp_${nowMs.toString(36)}_$idx", "fact", title, detail, nowMs, "import", 0.85f))
                }
                return@forEachIndexed
            }
            val bullet = BULLET_RX.matchEntire(t)
            val body = counter.redact((bullet?.groupValues?.get(1) ?: t).trim())
            if (body.length >= 2 && !PLACEHOLDER_MEMORY_RX.matches(body) && seen.add("fact|$body")) {
                out.add(DruleMemoryItem("dm_imp_${nowMs.toString(36)}_$idx", "fact", body.take(36), body.take(1200), nowMs, "import", 0.8f))
            }
        }
        return out
    }

    private fun parseRoutineLines(text: String, nowMs: Long, counter: RedactCounter): List<DruleRoutine> {
        if (text.isBlank()) return emptyList()
        return text.lines().mapNotNullIndexed { idx, line ->
            parseRoutineLine(line, idx, nowMs, counter)
        }.take(100)
    }

    private inline fun <T, R> List<T>.mapNotNullIndexed(transform: (Int, T) -> R?): List<R> {
        val out = ArrayList<R>()
        forEachIndexed { i, v -> transform(i, v)?.let { out.add(it) } }
        return out
    }

    private fun parseRoutineLine(rawLine: String, idx: Int, nowMs: Long, counter: RedactCounter): DruleRoutine? {
        val t = rawLine.trim()
        if (t.isBlank() || PLACEHOLDER_MEMORY_RX.matches(t) || t.startsWith("#")) return null
        val rich = ROUTINE_RICH_RX.matchEntire(t)
        if (rich != null) {
            val enabled = rich.groupValues[1].equals("ON", ignoreCase = true)
            val title = counter.redact(rich.groupValues[2].trim()).take(120)
            val sched = rich.groupValues[3].trim()
            val prompt = counter.redact(rich.groupValues[4].trim().ifBlank { title }).take(1600)
            val interval = INTERVAL_RX.find(sched)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val hm = HM_RX.find(sched)
            val hour = hm?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
            val minute = hm?.groupValues?.get(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            return DruleRoutine(
                id = "rt_imp_${nowMs.toString(36)}_$idx",
                title = title,
                prompt = prompt,
                hour = hour,
                minute = minute,
                intervalMinutes = interval.coerceAtLeast(0),
                enabled = enabled
            )
        }
        val bullet = BULLET_RX.matchEntire(t)?.groupValues?.get(1)?.trim() ?: return null
        val title = counter.redact(bullet.substringBefore(':').substringBefore('：').trim()).take(120)
        val prompt = counter.redact(bullet.substringAfter(':', bullet.substringAfter('：', bullet)).trim()).take(1600)
        if (title.isBlank()) return null
        val interval = INTERVAL_RX.find(bullet)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val hm = HM_RX.find(bullet)
        return DruleRoutine(
            id = "rt_imp_${nowMs.toString(36)}_$idx",
            title = title,
            prompt = prompt.ifBlank { title },
            hour = hm?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 9,
            minute = hm?.groupValues?.get(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0,
            intervalMinutes = interval.coerceAtLeast(0),
            enabled = true
        )
    }

    private fun stripTopDocHeading(md: String): String {
        val lines = md.trim().lines()
        if (lines.isEmpty()) return ""
        val first = lines.first().trim()
        val hm = HEADING_RX.matchEntire(first)
        return if (hm != null && classifySectionHeading(hm.groupValues[1]) != null) {
            lines.drop(1).joinToString("\n").trim()
        } else md.trim()
    }

    fun exportMarkdownBundle(brainDir: File, state: DruleState, zh: Boolean): String {
        val docs = DruleBrainDocs.readAllDocs(brainDir)
        val soulBody = redactOnly(stripTopDocHeading(docs["SOUL.md"].orEmpty().ifBlank { DruleBrainDocs.defaultSoul(state.config, zh) }))
        val userBody = redactOnly(stripTopDocHeading(docs["USER.md"].orEmpty().ifBlank { DruleBrainDocs.defaultUser(state.config, zh) }))
        val memoryBody = redactOnly(
            stripTopDocHeading(
                if (state.memories.isNotEmpty()) DruleBrainDocs.defaultMemory(state.memories, zh)
                else docs["MEMORY.md"].orEmpty().ifBlank { DruleBrainDocs.defaultMemory(emptyList(), zh) }
            )
        )
        val goalsBody = redactOnly(
            stripTopDocHeading(docs["GOALS.md"].orEmpty().ifBlank { DruleBrainDocs.defaultGoals(state.watchers, state.routines, "", zh) })
        )
        val journalBody = redactOnly(stripTopDocHeading(docs["JOURNAL.md"].orEmpty()))
        val safeAssistant = redactOnly(state.config.assistantName)
        val safeUser = redactOnly(state.config.userCallName)

        return buildString {
            if (zh) {
                appendLine("# Drawork 助理迁移包")
                appendLine("- 助理名：$safeAssistant")
                if (safeUser.isNotBlank()) appendLine("- 称呼：$safeUser")
                appendLine()
                appendLine("# 人设")
                appendLine(soulBody)
                appendLine()
                appendLine("# 用户")
                appendLine(userBody)
                appendLine()
                appendLine("# 记忆")
                appendLine(memoryBody)
                appendLine()
                appendLine("# 目标")
                appendLine(goalsBody)
                appendLine()
                appendLine("# 日志")
                appendLine(journalBody.ifBlank { "（暂无）" })
                appendLine()
                appendLine("# 例程")
                if (state.routines.isEmpty()) {
                    appendLine("（暂无）")
                } else {
                    state.routines.forEach { r ->
                        val sched = if (r.intervalMinutes > 0) "每 ${r.intervalMinutes}m" else DruleSchedulePlanner.formatHm(r.hour, r.minute)
                        val flag = if (r.enabled) "ON" else "OFF"
                        appendLine("- [$flag] ${redactOnly(r.title)} ($sched) — ${redactOnly(r.prompt.replace('\n', ' '))}")
                    }
                }
            } else {
                appendLine("# Drawork Assistant Bundle")
                appendLine("- Assistant: $safeAssistant")
                if (safeUser.isNotBlank()) appendLine("- User: $safeUser")
                appendLine()
                appendLine("# SOUL")
                appendLine(soulBody)
                appendLine()
                appendLine("# USER")
                appendLine(userBody)
                appendLine()
                appendLine("# MEMORY")
                appendLine(memoryBody)
                appendLine()
                appendLine("# GOALS")
                appendLine(goalsBody)
                appendLine()
                appendLine("# JOURNAL")
                appendLine(journalBody.ifBlank { "(None)" })
                appendLine()
                appendLine("# ROUTINES")
                if (state.routines.isEmpty()) {
                    appendLine("(None)")
                } else {
                    state.routines.forEach { r ->
                        val sched = if (r.intervalMinutes > 0) "every ${r.intervalMinutes}m" else DruleSchedulePlanner.formatHm(r.hour, r.minute)
                        val flag = if (r.enabled) "ON" else "OFF"
                        appendLine("- [$flag] ${redactOnly(r.title)} ($sched) — ${redactOnly(r.prompt.replace('\n', ' '))}")
                    }
                }
            }
        }.trimEnd() + "\n"
    }

    fun exportJsonBundle(brainDir: File, state: DruleState): String {
        val docs = DruleBrainDocs.readAllDocs(brainDir)
        val redactedDocs = linkedMapOf<String, String>()
        for (name in DruleBrainDocs.ALLOWED_DOCS) {
            redactedDocs[name] = redactOnly(docs[name].orEmpty())
        }
        val payload = linkedMapOf<String, Any?>(
            "schema" to SCHEMA_PORTABLE_V1,
            "exportedAt" to System.currentTimeMillis(),
            "assistantName" to redactOnly(state.config.assistantName),
            "userCallName" to redactOnly(state.config.userCallName),
            "toneStyle" to state.config.toneStyle,
            "docs" to redactedDocs,
            "memories" to state.memories.map { m ->
                linkedMapOf<String, Any?>(
                    "id" to m.id,
                    "kind" to DruleMemoryV2.normalizeKind(m.kind),
                    "title" to redactOnly(m.title),
                    "detail" to redactOnly(m.detail),
                    "source" to m.source,
                    "confidence" to m.confidence,
                    "updatedAt" to m.updatedAt,
                    "lastUsedAt" to m.lastUsedAt,
                    "expiresAt" to m.expiresAt,
                    "pinned" to m.pinned,
                    "workspaceId" to m.workspaceId,
                    "tags" to m.tags.map { redactOnly(it) }
                )
            },
            "routines" to state.routines.map { r ->
                linkedMapOf<String, Any?>(
                    "id" to r.id,
                    "title" to redactOnly(r.title),
                    "prompt" to redactOnly(r.prompt),
                    "hour" to r.hour,
                    "minute" to r.minute,
                    "intervalMinutes" to r.intervalMinutes,
                    "oneShot" to r.oneShot,
                    "triggerAtMs" to r.triggerAtMs,
                    "enabled" to r.enabled,
                    "lastRunAt" to r.lastRunAt,
                    "lastRunDayKey" to r.lastRunDayKey,
                    "lastSummary" to redactOnly(r.lastSummary)
                )
            },
            "watchers" to state.watchers.map { w ->
                linkedMapOf<String, Any?>(
                    "id" to w.id,
                    "title" to redactOnly(w.title),
                    "kind" to w.kind,
                    "url" to w.url,
                    "keyword" to redactOnly(w.keyword),
                    "thresholdValue" to w.thresholdValue,
                    "intervalMinutes" to w.intervalMinutes,
                    "enabled" to w.enabled,
                    "lastSummary" to redactOnly(w.lastSummary)
                )
            }
        )
        return JsonCodec.write(payload)
    }
}
