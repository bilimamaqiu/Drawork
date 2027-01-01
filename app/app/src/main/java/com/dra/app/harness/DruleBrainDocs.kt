package com.dra.app.harness

import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Model-agnostic local Markdown brain for Drule (`<filesDir>/drule/brain/`).
 *
 * Single source of truth shared across ALL backends (BYOK, Codex, DSH, Antigravity)
 * and background heartbeats/routines so switching models NEVER loses identity or memory.
 *
 * Files (strictly allowlisted, atomic 0600 writes):
 * - `SOUL.md`: identity (canonical name + self-reference), personality, Muse anti-template style.
 * - `USER.md`: how to address user, stable preferences, schedule/habits, boundaries.
 * - `MEMORY.md`: curated long-term facts, conventions & recent decisions (synced w/ Memory v2).
 * - `GOALS.md`: active goals, watchers, open trackers & follow-up commitments.
 * - `JOURNAL.md`: rolling event diary (notifications, watcher diffs, completed actions, notes).
 */
object DruleBrainDocs {
    val ALLOWED_DOCS = listOf("SOUL.md", "USER.md", "MEMORY.md", "GOALS.md", "JOURNAL.md")
    private const val MAX_DOC_CHARS = 32_000
    private const val MAX_JOURNAL_CHARS = 12_000

    @Volatile private var lockObj = Any()

    fun brainDir(filesDir: File): File = File(filesDir, "drule/brain").apply { mkdirs() }

    fun normalizeDocName(raw: String): String? {
        val base = raw.trim().replace('\\', '/').substringAfterLast('/').uppercase(Locale.ROOT)
        return ALLOWED_DOCS.firstOrNull { it.equals(base, ignoreCase = true) }
            ?: ALLOWED_DOCS.firstOrNull { it.uppercase(Locale.ROOT).removeSuffix(".MD") == base.removeSuffix(".MD") }
    }

    private fun writeAtomic0600(file: File, text: String) {
        file.parentFile?.mkdirs()
        val capped = text.take(MAX_DOC_CHARS)
        val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(capped.toByteArray(Charsets.UTF_8))
                fos.fd.sync()
            }
            tmp.setReadable(false, false); tmp.setReadable(true, true)
            tmp.setWritable(false, false); tmp.setWritable(true, true)
            if (!tmp.renameTo(file)) {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            file.setReadable(false, false); file.setReadable(true, true)
            file.setWritable(false, false); file.setWritable(true, true)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    /** Replaces conflicting self-references (e.g. `自称奶龙` -> `自称DD`) so renaming never splits identity. */
    internal fun rewriteSelfReferences(persona: String, oldNames: Set<String>, newName: String): String {
        val cleanNew = newName.trim()
        if (persona.isBlank() || cleanNew.isBlank()) return persona
        var out = persona
        // Always update explicit Chinese/English self-claim clauses even when previous name wasn't tracked.
        out = out.replace(Regex("""(自称\s*[「『"']?)[^，。；;\s」』"'\n]{1,16}([」』"']?)""")) { m ->
            "${m.groupValues[1]}$cleanNew${m.groupValues[2]}"
        }
        out = out.replace(Regex("""(我(?:以后)?叫\s*[「『"']?)[^，。；;\s」』"'\n]{1,16}([」』"']?)""")) { m ->
            "${m.groupValues[1]}$cleanNew${m.groupValues[2]}"
        }
        out = out.replace(Regex("""(名字是\s*[「『"']?)[^，。；;\s」』"'\n]{1,16}([」』"']?)""")) { m ->
            "${m.groupValues[1]}$cleanNew${m.groupValues[2]}"
        }
        out = out.replace(Regex("""(\b(?:call myself|my name is|known as)\s+)[A-Za-z0-9_\-\u4e00-\u9fa5]{1,20}""", RegexOption.IGNORE_CASE)) { m ->
            "${m.groupValues[1]}$cleanNew"
        }
        for (old in oldNames.filter { it.isNotBlank() && !it.equals(cleanNew, ignoreCase = true) }) {
            out = out.replace(old, cleanNew)
        }
        return out
    }

    private fun toneDescription(toneStyle: String, zh: Boolean): Pair<String, String> = if (zh) {
        when (toneStyle) {
            "crisp" -> "干练" to "干练直接、结论先行，废话零容忍。"
            "warm" -> "温暖" to "温暖自然、像懂你的靠谱搭档，绝不客服腔。"
            else -> "沉稳" to "沉稳克制、有主见、判断清晰，绝不模板化。"
        }
    } else {
        when (toneStyle) {
            "crisp" -> "crisp" to "Crisp, direct, conclusion-first, zero fluff."
            "warm" -> "warm" to "Warm, natural, like a sharp trusted partner — never scripted."
            else -> "calm" to "Calm, grounded, opinionated when useful, never templated."
        }
    }

    fun defaultSoul(cfg: DruleConfig, zh: Boolean = true): String {
        val (toneLabel, toneLine) = toneDescription(cfg.toneStyle, zh)
        val cleanPersona = rewriteSelfReferences(cfg.customPersona.trim(), emptySet(), cfg.assistantName)
        return buildString {
            appendLine("# SOUL")
            if (zh) {
                appendLine("- 名字：${cfg.assistantName}")
                appendLine("- 自称：${cfg.assistantName}（严禁再使用已作废的旧名字）")
                appendLine("- 语气风格：$toneLabel — $toneLine")
                appendLine()
                appendLine("## 思考与表达原则（反模板）")
                appendLine("- 先判断用户真正要的结果；能靠工具查到/办完的，直接行动，不反问废话。")
                appendLine("- 信息确实缺失或有歧义时，用 1 句精准追问补齐关键变量，而不是列长问卷。")
                appendLine("- 给出真实观点与优先级建议，不做端水复读机；绝不复读「暂无待办/随时告诉我」模板。")
                appendLine("- 查不到或工具报错时，说明真实原因与备选方案；未调工具成功返回 OK: 前，严禁声称已改名/已保存/已创建/已删除。")
                if (cleanPersona.isNotBlank()) {
                    appendLine()
                    appendLine("## 个性化补充")
                    appendLine(cleanPersona)
                }
            } else {
                appendLine("- Name: ${cfg.assistantName}")
                appendLine("- Self-reference: ${cfg.assistantName} (never use retired old names)")
                appendLine("- Tone: $toneLabel — $toneLine")
                appendLine()
                appendLine("## Thinking & Expression (Anti-Template)")
                appendLine("- Identify the real outcome first; when tools can look it up or finish it, act directly without filler questions.")
                appendLine("- When key info is genuinely missing or ambiguous, ask one crisp targeted question instead of a long checklist.")
                appendLine("- Offer clear judgment and priorities; never repeat \"nothing pending / let me know anytime\" boilerplate.")
                appendLine("- When a lookup fails, report the real reason and an alternative; never claim saved/renamed/created/deleted before a tool succeeds.")
                if (cleanPersona.isNotBlank()) {
                    appendLine()
                    appendLine("## Persona Notes")
                    appendLine(cleanPersona)
                }
            }
        }.trim() + "\n"
    }

    fun defaultUser(cfg: DruleConfig, zh: Boolean = true): String = buildString {
        appendLine("# USER")
        if (zh) {
            appendLine("- 称呼：${cfg.userCallName.ifBlank { "（未指定）" }}")
            appendLine("- 偏好：待从对话中持续提炼")
            appendLine("- 禁忌：讨厌客服腔、讨厌空话、讨厌假装完成任务")
        } else {
            appendLine("- Call name: ${cfg.userCallName.ifBlank { "(unspecified)" }}")
            appendLine("- Preferences: To be refined from conversations")
            appendLine("- Boundaries: Dislikes robotic support tone, filler, or fake completion claims")
        }
    }.trim() + "\n"

    fun defaultMemory(memories: List<DruleMemoryItem>, zh: Boolean = true): String = buildString {
        appendLine("# MEMORY")
        if (memories.isEmpty()) {
            appendLine(if (zh) "（暂无长期记忆）" else "(No long-term memories yet)")
        } else {
            val ordered = memories.sortedWith(compareByDescending<DruleMemoryItem> { it.pinned }.thenByDescending { it.updatedAt })
            ordered.take(80).forEach { m ->
                val pin = if (m.pinned) (if (zh) "[置顶]" else "[pinned]") else ""
                val tags = if (m.tags.isNotEmpty()) " #${m.tags.joinToString(" #")}" else ""
                val safeTitle = MemoryStore.redactSecrets(m.title)
                val safeDetail = MemoryStore.redactSecrets(m.detail.replace('\n', ' '))
                appendLine("- [${m.kind}]$pin **$safeTitle** ($safeDetail)$tags <!-- id:${m.id} -->")
            }
        }
    }.trim() + "\n"

    fun defaultGoals(
        watchers: List<DruleWatcher>,
        routines: List<DruleRoutine>,
        spacesSummary: String = "",
        zh: Boolean = true
    ): String = buildString {
        appendLine("# GOALS")
        if (zh) {
            if (spacesSummary.isNotBlank()) {
                appendLine("## 当前空间与追踪")
                appendLine(spacesSummary.trim())
                appendLine()
            }
            appendLine("## 盯防目标 (${watchers.count { it.enabled }}/${watchers.size})")
            if (watchers.isEmpty()) appendLine("- （无）")
            else watchers.forEach { w ->
                appendLine("- [${if (w.enabled) "ON" else "OFF"}] ${w.title} — ${w.url}${if (w.lastSummary.isNotBlank()) "（最近：${w.lastSummary.take(80)}）" else ""}")
            }
            appendLine()
            appendLine("## 活跃例程 (${routines.count { it.enabled }}/${routines.size})")
            if (routines.isEmpty()) appendLine("- （无）")
            else routines.forEach { r ->
                val sched = if (r.intervalMinutes > 0) "每 ${r.intervalMinutes}m" else DruleSchedulePlanner.formatHm(r.hour, r.minute)
                appendLine("- [${if (r.enabled) "ON" else "OFF"}] ${r.title} ($sched)")
            }
        } else {
            if (spacesSummary.isNotBlank()) {
                appendLine("## Active Spaces & Trackers")
                appendLine(spacesSummary.trim())
                appendLine()
            }
            appendLine("## Watchers (${watchers.count { it.enabled }}/${watchers.size})")
            if (watchers.isEmpty()) appendLine("- (None)")
            else watchers.forEach { w ->
                appendLine("- [${if (w.enabled) "ON" else "OFF"}] ${w.title} — ${w.url}${if (w.lastSummary.isNotBlank()) " (last: ${w.lastSummary.take(80)})" else ""}")
            }
            appendLine()
            appendLine("## Active Routines (${routines.count { it.enabled }}/${routines.size})")
            if (routines.isEmpty()) appendLine("- (None)")
            else routines.forEach { r ->
                val sched = if (r.intervalMinutes > 0) "every ${r.intervalMinutes}m" else DruleSchedulePlanner.formatHm(r.hour, r.minute)
                appendLine("- [${if (r.enabled) "ON" else "OFF"}] ${r.title} ($sched)")
            }
        }
    }.trim() + "\n"

    fun ensureSeeded(dir: File, state: DruleState, spacesSummary: String = "", zh: Boolean = true) {
        synchronized(lockObj) {
            dir.mkdirs()
            val soul = File(dir, "SOUL.md")
            if (!soul.isFile || soul.length() == 0L) writeAtomic0600(soul, defaultSoul(state.config, zh))
            val user = File(dir, "USER.md")
            if (!user.isFile || user.length() == 0L) writeAtomic0600(user, defaultUser(state.config, zh))
            val mem = File(dir, "MEMORY.md")
            if (!mem.isFile) syncMemoriesIntoDoc(dir, state.memories, zh)
            val goals = File(dir, "GOALS.md")
            if (!goals.isFile) syncGoalsIntoDoc(dir, state.watchers, state.routines, spacesSummary, zh)
            val journal = File(dir, "JOURNAL.md")
            if (!journal.isFile) writeAtomic0600(journal, "# JOURNAL\n")
        }
    }

    fun syncIdentityIntoSoul(
        dir: File,
        oldName: String,
        newName: String,
        userCallName: String,
        toneStyle: String,
        customPersona: String,
        zh: Boolean = true
    ): String {
        val cleanedPersona = rewriteSelfReferences(customPersona, setOf(oldName), newName)
        synchronized(lockObj) {
            dir.mkdirs()
            val soul = File(dir, "SOUL.md")
            val updatedSoul = if (soul.isFile && soul.length() > 0L) {
                var s = soul.readText(Charsets.UTF_8)
                s = rewriteSelfReferences(s, setOf(oldName), newName)
                val looksEn = !zh && !s.contains("- 名字：")
                val (toneLabel, toneLine) = toneDescription(toneStyle, !looksEn)
                if (looksEn) {
                    s = if (Regex("""^- Name:.*$""", RegexOption.MULTILINE).containsMatchIn(s)) {
                        s.replace(Regex("""^- Name:.*$""", RegexOption.MULTILINE), "- Name: $newName")
                    } else "# SOUL\n- Name: $newName\n" + s.removePrefix("# SOUL\n")
                    s = if (Regex("""^- Self-reference:.*$""", RegexOption.MULTILINE).containsMatchIn(s)) {
                        s.replace(Regex("""^- Self-reference:.*$""", RegexOption.MULTILINE), "- Self-reference: $newName (never use retired old names)")
                    } else s
                    s = if (Regex("""^- Tone:.*$""", RegexOption.MULTILINE).containsMatchIn(s)) {
                        s.replace(Regex("""^- Tone:.*$""", RegexOption.MULTILINE), "- Tone: $toneLabel — $toneLine")
                    } else s
                    val marker = "## Persona Notes"
                    val basePart = if (s.contains(marker)) s.substringBefore(marker).trimEnd() else s.trimEnd()
                    if (cleanedPersona.isNotBlank()) "$basePart\n\n$marker\n$cleanedPersona\n" else "$basePart\n"
                } else {
                    s = if (Regex("""^- 名字：.*$""", RegexOption.MULTILINE).containsMatchIn(s)) {
                        s.replace(Regex("""^- 名字：.*$""", RegexOption.MULTILINE), "- 名字：$newName")
                    } else "# SOUL\n- 名字：$newName\n" + s.removePrefix("# SOUL\n")
                    s = if (Regex("""^- 自称：.*$""", RegexOption.MULTILINE).containsMatchIn(s)) {
                        s.replace(Regex("""^- 自称：.*$""", RegexOption.MULTILINE), "- 自称：$newName（严禁再使用已作废的旧名字）")
                    } else s
                    s = if (Regex("""^- 语气风格：.*$""", RegexOption.MULTILINE).containsMatchIn(s)) {
                        s.replace(Regex("""^- 语气风格：.*$""", RegexOption.MULTILINE), "- 语气风格：$toneLabel — $toneLine")
                    } else s
                    // Replace personalized section cleanly if customPersona provided.
                    val marker = "## 个性化补充"
                    val basePart = if (s.contains(marker)) s.substringBefore(marker).trimEnd() else s.trimEnd()
                    if (cleanedPersona.isNotBlank()) "$basePart\n\n$marker\n$cleanedPersona\n" else "$basePart\n"
                }
            } else {
                defaultSoul(
                    DruleConfig(
                        assistantName = newName,
                        userCallName = userCallName,
                        toneStyle = toneStyle,
                        customPersona = cleanedPersona
                    ),
                    zh = zh
                )
            }
            writeAtomic0600(soul, updatedSoul)

            // Sync userCallName into USER.md too.
            val userFile = File(dir, "USER.md")
            val curUser = if (userFile.isFile) userFile.readText(Charsets.UTF_8) else defaultUser(DruleConfig(userCallName = userCallName), zh = zh)
            val userLooksEn = !zh && !curUser.contains("- 称呼：")
            val updatedUser = if (userLooksEn) {
                val nextCall = userCallName.ifBlank { "(unspecified)" }
                if (Regex("""^- Call name:.*$""", RegexOption.MULTILINE).containsMatchIn(curUser)) {
                    curUser.replace(Regex("""^- Call name:.*$""", RegexOption.MULTILINE), "- Call name: $nextCall")
                } else {
                    "# USER\n- Call name: $nextCall\n" + curUser.removePrefix("# USER\n")
                }
            } else {
                val nextCall = userCallName.ifBlank { "（未指定）" }
                if (Regex("""^- 称呼：.*$""", RegexOption.MULTILINE).containsMatchIn(curUser)) {
                    curUser.replace(Regex("""^- 称呼：.*$""", RegexOption.MULTILINE), "- 称呼：$nextCall")
                } else {
                    "# USER\n- 称呼：$nextCall\n" + curUser.removePrefix("# USER\n")
                }
            }
            writeAtomic0600(userFile, updatedUser)
        }
        return cleanedPersona
    }

    fun syncMemoriesIntoDoc(dir: File, memories: List<DruleMemoryItem>, zh: Boolean = true) {
        synchronized(lockObj) {
            dir.mkdirs()
            writeAtomic0600(File(dir, "MEMORY.md"), defaultMemory(memories, zh))
        }
    }

    fun syncGoalsIntoDoc(
        dir: File,
        watchers: List<DruleWatcher>,
        routines: List<DruleRoutine>,
        spacesSummary: String = "",
        zh: Boolean = true
    ) {
        synchronized(lockObj) {
            dir.mkdirs()
            writeAtomic0600(File(dir, "GOALS.md"), defaultGoals(watchers, routines, spacesSummary, zh))
        }
    }

    fun appendJournal(dir: File, tag: String, line: String) {
        val cleanLine = MemoryStore.redactSecrets(line.replace('\n', ' ').trim()).take(300)
        if (cleanLine.isBlank()) return
        val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
        synchronized(lockObj) {
            val f = File(dir, "JOURNAL.md")
            val existing = if (f.isFile) f.readText(Charsets.UTF_8) else "# JOURNAL\n"
            val updated = (existing.trimEnd() + "\n- [$stamp][$tag] $cleanLine\n")
            val trimmed = if (updated.length > MAX_JOURNAL_CHARS) {
                val keep = updated.takeLast(MAX_JOURNAL_CHARS - 200)
                "# JOURNAL\n" + keep.substringAfter('\n', keep)
            } else updated
            writeAtomic0600(f, trimmed)
        }
    }

    fun readDoc(dir: File, rawName: String): Pair<Boolean, String> {
        val name = normalizeDocName(rawName) ?: return false to "ERROR: Unknown brain doc '$rawName'. Allowed: ${ALLOWED_DOCS.joinToString(", ")}"
        val f = File(dir, name)
        if (!f.isFile) return true to ""
        return runCatching { true to f.readText(Charsets.UTF_8) }.getOrElse { false to "ERROR: ${it.message}" }
    }

    fun writeDoc(dir: File, rawName: String, content: String): Pair<Boolean, String> {
        val name = normalizeDocName(rawName) ?: return false to "ERROR: Unknown brain doc '$rawName'. Allowed: ${ALLOWED_DOCS.joinToString(", ")}"
        val clean = MemoryStore.redactSecrets(content).take(MAX_DOC_CHARS)
        return synchronized(lockObj) {
            runCatching {
                writeAtomic0600(File(dir, name), clean.trimEnd() + "\n")
                true to "OK: updated $name (${clean.length} chars)"
            }.getOrElse { false to "ERROR: ${it.message}" }
        }
    }

    fun listDocs(dir: File): List<Triple<String, Int, Long>> =
        ALLOWED_DOCS.map { name ->
            val f = File(dir, name)
            Triple(name, if (f.isFile) f.length().toInt() else 0, if (f.isFile) f.lastModified() else 0L)
        }

    fun readAllDocs(dir: File): Map<String, String> = synchronized(lockObj) {
        val out = linkedMapOf<String, String>()
        for (name in ALLOWED_DOCS) {
            val f = File(dir, name)
            out[name] = if (f.isFile) runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("") else ""
        }
        out
    }

    fun mergeImportedDocs(dir: File, preview: PortableImportPreview, overwrite: Boolean) {
        synchronized(lockObj) {
            dir.mkdirs()
            fun applyDoc(fileName: String, heading: String, incomingRaw: String, maxChars: Int = MAX_DOC_CHARS) {
                val cleanIncoming = MemoryStore.redactSecrets(incomingRaw.trim())
                if (cleanIncoming.isBlank()) return
                val f = File(dir, fileName)
                val existing = if (f.isFile) runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("").trim() else ""
                val normalizedIncoming = if (cleanIncoming.startsWith("#")) cleanIncoming else "# $heading\n$cleanIncoming"
                val merged = if (overwrite || existing.isBlank() || existing == "# $heading") {
                    normalizedIncoming
                } else {
                    val bodyIncoming = normalizedIncoming.removePrefix("# $heading").trim()
                    if (bodyIncoming.isBlank() || existing.contains(bodyIncoming)) {
                        existing
                    } else if (fileName == "JOURNAL.md" || fileName == "MEMORY.md") {
                        val existingLines = existing.lines().map { it.trim() }.toSet()
                        val newLines = bodyIncoming.lines().map { it.trimEnd() }.filter {
                            val t = it.trim()
                            t.isNotBlank() && t !in existingLines
                        }
                        if (newLines.isEmpty()) existing else existing.trimEnd() + "\n" + newLines.joinToString("\n")
                    } else {
                        existing.trimEnd() + "\n\n" + bodyIncoming
                    }
                }
                val capped = if (fileName == "JOURNAL.md" && merged.length > MAX_JOURNAL_CHARS) {
                    val keep = merged.takeLast(MAX_JOURNAL_CHARS - 200)
                    "# JOURNAL\n" + keep.substringAfter('\n', keep)
                } else merged.take(maxChars)
                writeAtomic0600(f, capped.trimEnd() + "\n")
            }

            applyDoc("SOUL.md", "SOUL", preview.soulMarkdown)
            applyDoc("USER.md", "USER", preview.userMarkdown)
            applyDoc("GOALS.md", "GOALS", preview.goalsMarkdown)
            applyDoc("JOURNAL.md", "JOURNAL", preview.journalMarkdown, maxChars = MAX_JOURNAL_CHARS)
            if (preview.memories.isNotEmpty()) {
                val memFile = File(dir, "MEMORY.md")
                val soulFile = File(dir, "SOUL.md")
                val existingMem = if (memFile.isFile) runCatching { memFile.readText(Charsets.UTF_8) }.getOrDefault("") else ""
                val existingSoul = if (soulFile.isFile) runCatching { soulFile.readText(Charsets.UTF_8) }.getOrDefault("") else ""
                val useZh = existingMem.contains("暂无长期记忆") || existingMem.contains("[置顶]") || existingSoul.contains("- 名字：")
                val memMd = defaultMemory(preview.memories, zh = useZh)
                applyDoc("MEMORY.md", "MEMORY", memMd)
            }
        }
    }

    /**
     * Compact, model-agnostic Markdown bundle injected into EVERY backend (BYOK, Codex, DSH, Agy)
     * plus background heartbeats and routines. Ensures zero amnesia across backend switches!
     */
    fun buildPromptBundle(dir: File, maxTotalChars: Int = 7200): String {
        val budgets = listOf(
            "SOUL.md" to 1800,
            "USER.md" to 1000,
            "MEMORY.md" to 2200,
            "GOALS.md" to 1200,
            "JOURNAL.md" to 1000
        )
        val sb = StringBuilder()
        var used = 0
        for ((name, cap) in budgets) {
            val f = File(dir, name)
            if (!f.isFile || f.length() == 0L) continue
            val raw = runCatching { f.readText(Charsets.UTF_8).trim() }.getOrDefault("")
            if (raw.isBlank()) continue
            val remain = (maxTotalChars - used).coerceAtLeast(0)
            if (remain < 120) break
            val takeCap = minOf(cap, remain)
            val slice = if (name == "JOURNAL.md" && raw.length > takeCap) {
                "# JOURNAL\n…\n" + raw.takeLast((takeCap - 16).coerceAtLeast(80))
            } else raw.take(takeCap)
            sb.appendLine("### $name")
            sb.appendLine(slice)
            sb.appendLine()
            used += slice.length
        }
        return sb.toString().trim()
    }
}
