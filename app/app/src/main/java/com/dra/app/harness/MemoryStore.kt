package com.dra.app.harness

import android.content.Context
import java.io.File
import kotlin.math.ln

data class MemoryItem(
    val id: String,
    val title: String,
    val content: String,
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false,
    val source: String = "manual", // manual, auto, kb
    val updatedAt: Long = System.currentTimeMillis(),
    val scope: String = SCOPE_GLOBAL, // global | project | session
    val workspaceId: String = "",
    val sessionId: String = ""
) {
    companion object {
        const val SCOPE_GLOBAL = "global"
        const val SCOPE_PROJECT = "project"
        const val SCOPE_SESSION = "session"
    }
}

data class KbDoc(
    val id: String,
    val name: String,
    val chars: Int,
    val chunks: Int,
    val importedAt: Long = System.currentTimeMillis()
)

/**
 * Local long-term knowledge & memory store with 3-tier isolation:
 * - `global`: explicit user preferences only (never project paths or secrets)
 * - `project`: workspace-scoped rules, tech stack & distilled project facts (`workspaceId`)
 * - `session`: session-scoped task summaries (`sessionId`)
 * Includes BM25 lexical ranking, `[[wikilink]]` graph extraction, and pre-write secret filtering.
 */
class MemoryStore(private val rootDir: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "memory"))

    private val memFile = File(rootDir, "memories.json")
    private val kbFile = File(rootDir, "kb_docs.json")
    private val lock = Any()
    private val items = ArrayList<MemoryItem>()
    private val kbDocs = ArrayList<KbDoc>()

    init {
        rootDir.mkdirs()
        load()
    }

    private fun load() = synchronized(lock) {
        items.clear()
        kbDocs.clear()
        val memRaw = HarnessCore.readTextWithBackup(memFile)
        if (memRaw.isNotBlank()) {
            val raw = JsonCodec.parseList(memRaw)
            for (r in raw) {
                val m = r as? Map<*, *> ?: continue
                val tags = (m["tags"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                val wsId = HarnessCore.mapStr(m, "workspaceId")
                val sid = HarnessCore.mapStr(m, "sessionId")
                val rawScope = HarnessCore.mapStr(m, "scope").ifBlank {
                    when {
                        sid.isNotBlank() -> MemoryItem.SCOPE_SESSION
                        wsId.isNotBlank() || tags.contains("project") -> MemoryItem.SCOPE_PROJECT
                        else -> MemoryItem.SCOPE_GLOBAL
                    }
                }
                items.add(
                    MemoryItem(
                        id = HarnessCore.mapStr(m, "id"),
                        title = HarnessCore.mapStr(m, "title"),
                        content = HarnessCore.mapStr(m, "content"),
                        tags = tags,
                        pinned = HarnessCore.mapBool(m, "pinned"),
                        source = HarnessCore.mapStr(m, "source", "manual"),
                        updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        scope = rawScope,
                        workspaceId = wsId,
                        sessionId = sid
                    )
                )
            }
        }
        val kbRaw = HarnessCore.readTextWithBackup(kbFile)
        if (kbRaw.isNotBlank()) {
            val raw = JsonCodec.parseList(kbRaw)
            for (r in raw) {
                val m = r as? Map<*, *> ?: continue
                kbDocs.add(
                    KbDoc(
                        id = HarnessCore.mapStr(m, "id"),
                        name = HarnessCore.mapStr(m, "name"),
                        chars = HarnessCore.mapInt(m, "chars"),
                        chunks = HarnessCore.mapInt(m, "chunks"),
                        importedAt = (m["importedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private fun save() {
        val serialized = items.map {
            linkedMapOf(
                "id" to it.id,
                "title" to it.title,
                "content" to it.content,
                "tags" to it.tags,
                "pinned" to it.pinned,
                "source" to it.source,
                "updatedAt" to it.updatedAt,
                "scope" to it.scope,
                "workspaceId" to it.workspaceId,
                "sessionId" to it.sessionId
            )
        }
        HarnessCore.writeTextAtomic(memFile, JsonCodec.write(serialized))
        val kbs = kbDocs.map {
            linkedMapOf("id" to it.id, "name" to it.name, "chars" to it.chars, "chunks" to it.chunks, "importedAt" to it.importedAt)
        }
        HarnessCore.writeTextAtomic(kbFile, JsonCodec.write(kbs))
    }

    fun all(): List<MemoryItem> = synchronized(lock) {
        items.sortedWith(compareByDescending<MemoryItem> { it.pinned }.thenByDescending { it.updatedAt })
    }

    /**
     * Returns only memories visible to [workspaceId] (and optional [sessionId]):
     * global preferences + same-workspace project memories + same-session summaries.
     */
    fun visibleFor(workspaceId: String, sessionId: String = ""): List<MemoryItem> = synchronized(lock) {
        val ws = workspaceId.trim()
        val sid = sessionId.trim()
        items.filter { m ->
            when (m.scope) {
                MemoryItem.SCOPE_SESSION -> sid.isNotBlank() && m.sessionId == sid
                MemoryItem.SCOPE_PROJECT -> ws.isNotBlank() && m.workspaceId == ws
                else -> true
            }
        }.sortedWith(compareByDescending<MemoryItem> { it.pinned }.thenByDescending { it.updatedAt })
    }

    fun allKbDocs(): List<KbDoc> = synchronized(lock) { kbDocs.toList() }

    fun saveMemory(
        title: String,
        content: String,
        tags: List<String> = emptyList(),
        pinned: Boolean = false,
        source: String = "manual",
        id: String? = null,
        scope: String = MemoryItem.SCOPE_GLOBAL,
        workspaceId: String = "",
        sessionId: String = ""
    ): MemoryItem = synchronized(lock) {
        val sanitizedTitle = redactSensitiveText(title.trim())
        val sanitizedContent = redactSensitiveText(content.trim())
        val sanitizedTags = tags.map { redactSensitiveText(it.trim()) }.filter { it.isNotBlank() }
        val normScope = when {
            scope == MemoryItem.SCOPE_SESSION && sessionId.isNotBlank() -> MemoryItem.SCOPE_SESSION
            scope == MemoryItem.SCOPE_PROJECT && workspaceId.isNotBlank() -> MemoryItem.SCOPE_PROJECT
            else -> MemoryItem.SCOPE_GLOBAL
        }
        val existingIdx = if (!id.isNullOrBlank()) {
            items.indexOfFirst { it.id == id }
        } else {
            items.indexOfFirst {
                it.title.equals(sanitizedTitle, ignoreCase = true) &&
                    it.scope == normScope &&
                    it.workspaceId == workspaceId.trim() &&
                    it.sessionId == sessionId.trim()
            }
        }
        val item = if (existingIdx >= 0) {
            val old = items[existingIdx]
            old.copy(
                title = sanitizedTitle.ifBlank { old.title },
                content = sanitizedContent,
                tags = if (sanitizedTags.isNotEmpty()) sanitizedTags else old.tags,
                pinned = pinned || old.pinned,
                updatedAt = System.currentTimeMillis(),
                scope = normScope,
                workspaceId = workspaceId.trim().ifBlank { old.workspaceId },
                sessionId = sessionId.trim().ifBlank { old.sessionId }
            ).also { items[existingIdx] = it }
        } else {
            MemoryItem(
                id = "mem_" + System.currentTimeMillis().toString(36) + "_" + (items.size + 1),
                title = sanitizedTitle.ifBlank { sanitizedContent.take(28) },
                content = sanitizedContent,
                tags = sanitizedTags,
                pinned = pinned,
                source = source,
                scope = normScope,
                workspaceId = workspaceId.trim(),
                sessionId = sessionId.trim()
            ).also { items.add(it) }
        }
        save()
        item
    }

    fun deleteMemory(id: String): Boolean = synchronized(lock) {
        val removed = items.removeAll { it.id == id }
        if (removed) save()
        removed
    }

    fun deleteWorkspaceMemories(workspaceId: String): Int = synchronized(lock) {
        val ws = workspaceId.trim()
        if (ws.isBlank()) return 0
        val before = items.size
        items.removeAll { it.scope != MemoryItem.SCOPE_GLOBAL && it.workspaceId == ws }
        val diff = before - items.size
        if (diff > 0) save()
        diff
    }

    fun togglePin(id: String): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        items[idx] = items[idx].copy(pinned = !items[idx].pinned, updatedAt = System.currentTimeMillis())
        save()
        true
    }

    fun graphEdges(): List<Triple<String, String, String>> = synchronized(lock) {
        val edges = ArrayList<Triple<String, String, String>>()
        val re = Regex("\\[\\[([^\\]]+)\\]\\]")
        for (item in items) {
            for (m in re.findAll(item.content)) {
                val targetName = m.groupValues[1].trim()
                val target = items.firstOrNull { it.title.equals(targetName, true) || it.id == targetName }
                edges.add(Triple(item.title, target?.title ?: targetName, if (target != null) "linked" else "dangling"))
            }
        }
        edges
    }

    /** BM25 scoring across title + content + tags, strictly respecting optional workspace/session scope. */
    fun searchBm25(
        query: String,
        limit: Int = 8,
        workspaceId: String? = null,
        sessionId: String? = null
    ): List<Pair<MemoryItem, Double>> = synchronized(lock) {
        val qTokens = tokenize(query)
        val pool = if (workspaceId.isNullOrBlank() && sessionId.isNullOrBlank()) {
            items
        } else {
            visibleFor(workspaceId.orEmpty(), sessionId.orEmpty())
        }
        if (qTokens.isEmpty() || pool.isEmpty()) return emptyList()
        val docsTokens = pool.map { tokenize("${it.title} ${it.title} ${it.tags.joinToString(" ")} ${it.content}") }
        val avgDl = docsTokens.map { it.size }.average().coerceAtLeast(1.0)
        val nDocs = docsTokens.size
        val k1 = 1.5
        val b = 0.75

        val df = HashMap<String, Int>()
        for (qt in qTokens.distinct()) {
            df[qt] = docsTokens.count { qt in it }
        }

        pool.mapIndexed { idx, item ->
            val dt = docsTokens[idx]
            val dl = dt.size.toDouble()
            var score = 0.0
            for (qt in qTokens) {
                val f = dt.count { it == qt }.toDouble()
                if (f <= 0.0) continue
                val nqi = df[qt] ?: 0
                val idf = ln(((nDocs - nqi + 0.5) / (nqi + 0.5)) + 1.0)
                score += idf * ((f * (k1 + 1.0)) / (f + k1 * (1.0 - b + b * (dl / avgDl))))
            }
            if (item.pinned && score > 0.0) score *= 1.25
            item to score
        }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
    }

    fun ingestDocument(name: String, rawText: String, workspaceId: String = ""): KbDoc {
        val clean = rawText.trim()
        val chunks = clean.chunked(1800)
        val scope = if (workspaceId.isNotBlank()) MemoryItem.SCOPE_PROJECT else MemoryItem.SCOPE_GLOBAL
        chunks.forEachIndexed { idx, chunk ->
            saveMemory(
                title = if (chunks.size == 1) "KB: $name" else "KB: $name (${idx + 1}/${chunks.size})",
                content = chunk,
                tags = listOf("kb", name.substringAfterLast('.', "doc")),
                source = "kb",
                scope = scope,
                workspaceId = workspaceId
            )
        }
        return synchronized(lock) {
            val doc = KbDoc("kb_" + System.currentTimeMillis().toString(36), name, clean.length, chunks.size)
            kbDocs.add(doc)
            save()
            doc
        }
    }

    fun clearAll() = synchronized(lock) {
        items.clear()
        kbDocs.clear()
        save()
    }

    companion object {
        private val SECRET_PATTERNS = listOf(
            Regex("""-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----"""),
            Regex("""-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[^\r\n]*(?:\r?\n[A-Za-z0-9+/=\s]{16,})*"""),
            Regex("""\bsk-[A-Za-z0-9_-]{16,}\b"""),
            Regex("""\bAIza[0-9A-Za-z_-]{28,}\b"""),
            Regex("""\b(?:gh[pousr]_[A-Za-z0-9_]{24,}|github_pat_[A-Za-z0-9_]{20,}|glpat-[A-Za-z0-9_-]{16,}|xox[baprs]-[A-Za-z0-9-]{16,}|AKIA[0-9A-Z]{16})\b"""),
            Regex("""\beyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b"""),
            Regex("""(?i)\b(?:Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{16,}\b"""),
            Regex("""(?i)\b(?:authorization|cookie|set-cookie)\s*:\s*[^\r\n]{8,}"""),
            Regex("""(?i)([?&](?:token|key|api_key|access_token|secret|auth)=)[^&\s"'<>]+"""),
            Regex("""(?i)["']?(?:api[_-]?key|apiKey|secret[_-]?key|secretKey|access[_-]?token|accessToken|password|passwd|x-dsh-auth-token)["']?\s*[:=]\s*['"]?[A-Za-z0-9._~+/=-]{8,}['"]?""")
        )

        fun containsSensitiveSecret(raw: String): Boolean =
            raw.isNotEmpty() && SECRET_PATTERNS.any { it.containsMatchIn(raw) }

        fun redactSecrets(raw: String): String = redactSensitiveText(raw)

        fun redactSensitiveText(raw: String): String {
            var cur = raw
            for (rx in SECRET_PATTERNS) {
                cur = rx.replace(cur, "[REDACTED]")
            }
            return cur
        }

        fun tokenize(raw: String): List<String> {
            val s = raw.lowercase()
            val out = ArrayList<String>()
            Regex("[a-z0-9_]+").findAll(s).forEach { out.add(it.value) }
            val cjk = Regex("[\\u4e00-\\u9fff]+").findAll(s).map { it.value }.toList()
            for (seg in cjk) {
                if (seg.length == 1) out.add(seg)
                else {
                    for (i in 0 until seg.length - 1) out.add(seg.substring(i, i + 2))
                }
            }
            return out
        }
    }
}
