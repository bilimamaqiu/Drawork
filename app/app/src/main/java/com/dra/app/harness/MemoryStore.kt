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
    val updatedAt: Long = System.currentTimeMillis()
)

data class KbDoc(
    val id: String,
    val name: String,
    val chars: Int,
    val chunks: Int,
    val importedAt: Long = System.currentTimeMillis()
)

/**
 * Local long-term knowledge & memory store with BM25 lexical ranking
 * and `[[wikilink]]` graph edge extraction, matching desktop `memory.js` + `kb.js`.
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
        if (memFile.isFile) {
            val raw = JsonCodec.parseList(runCatching { memFile.readText() }.getOrDefault("[]"))
            for (r in raw) {
                val m = r as? Map<*, *> ?: continue
                val tags = (m["tags"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
                items.add(MemoryItem(
                    id = HarnessCore.mapStr(m, "id"),
                    title = HarnessCore.mapStr(m, "title"),
                    content = HarnessCore.mapStr(m, "content"),
                    tags = tags,
                    pinned = HarnessCore.mapBool(m, "pinned"),
                    source = HarnessCore.mapStr(m, "source", "manual"),
                    updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                ))
            }
        }
        if (kbFile.isFile) {
            val raw = JsonCodec.parseList(runCatching { kbFile.readText() }.getOrDefault("[]"))
            for (r in raw) {
                val m = r as? Map<*, *> ?: continue
                kbDocs.add(KbDoc(
                    id = HarnessCore.mapStr(m, "id"),
                    name = HarnessCore.mapStr(m, "name"),
                    chars = HarnessCore.mapInt(m, "chars"),
                    chunks = HarnessCore.mapInt(m, "chunks"),
                    importedAt = (m["importedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
                ))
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
                "updatedAt" to it.updatedAt
            )
        }
        memFile.writeText(JsonCodec.write(serialized))
        val kbs = kbDocs.map {
            linkedMapOf("id" to it.id, "name" to it.name, "chars" to it.chars, "chunks" to it.chunks, "importedAt" to it.importedAt)
        }
        kbFile.writeText(JsonCodec.write(kbs))
    }

    fun all(): List<MemoryItem> = synchronized(lock) {
        items.sortedWith(compareByDescending<MemoryItem> { it.pinned }.thenByDescending { it.updatedAt })
    }

    fun allKbDocs(): List<KbDoc> = synchronized(lock) { kbDocs.toList() }

    fun saveMemory(title: String, content: String, tags: List<String> = emptyList(), pinned: Boolean = false, source: String = "manual", id: String? = null): MemoryItem =
        synchronized(lock) {
            val existingIdx = if (!id.isNullOrBlank()) items.indexOfFirst { it.id == id }
            else items.indexOfFirst { it.title.equals(title.trim(), ignoreCase = true) }
            val item = if (existingIdx >= 0) {
                val old = items[existingIdx]
                old.copy(title = title.trim().ifBlank { old.title }, content = content.trim(), tags = if (tags.isNotEmpty()) tags else old.tags, pinned = pinned || old.pinned, updatedAt = System.currentTimeMillis()).also { items[existingIdx] = it }
            } else {
                MemoryItem(
                    id = "mem_" + System.currentTimeMillis().toString(36) + "_" + (items.size + 1),
                    title = title.trim().ifBlank { content.trim().take(28) },
                    content = content.trim(),
                    tags = tags,
                    pinned = pinned,
                    source = source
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

    fun togglePin(id: String): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        items[idx] = items[idx].copy(pinned = !items[idx].pinned, updatedAt = System.currentTimeMillis())
        save()
        true
    }

    /** Extract `[[wikilink]]` graph edges between memory items. */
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

    /** BM25 scoring across title + content + tags (supports CJK bi-grams + whitespace words). */
    fun searchBm25(query: String, limit: Int = 8): List<Pair<MemoryItem, Double>> = synchronized(lock) {
        val qTokens = tokenize(query)
        if (qTokens.isEmpty() || items.isEmpty()) return emptyList()
        val docsTokens = items.map { tokenize("${it.title} ${it.title} ${it.tags.joinToString(" ")} ${it.content}") }
        val avgDl = docsTokens.map { it.size }.average().coerceAtLeast(1.0)
        val nDocs = docsTokens.size
        val k1 = 1.5
        val b = 0.75

        val df = HashMap<String, Int>()
        for (qt in qTokens.distinct()) {
            df[qt] = docsTokens.count { qt in it }
        }

        val scored = items.mapIndexed { idx, item ->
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
        scored
    }

    fun ingestDocument(name: String, rawText: String): KbDoc {
        val clean = rawText.trim()
        val chunks = clean.chunked(1800)
        chunks.forEachIndexed { idx, chunk ->
            saveMemory(
                title = if (chunks.size == 1) "KB: $name" else "KB: $name (${idx + 1}/${chunks.size})",
                content = chunk,
                tags = listOf("kb", name.substringAfterLast('.', "doc")),
                source = "kb"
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
        fun tokenize(raw: String): List<String> {
            val s = raw.lowercase()
            val out = ArrayList<String>()
            // Word tokens (Latin/numbers)
            Regex("[a-z0-9_]+").findAll(s).forEach { out.add(it.value) }
            // CJK character & bi-gram tokens for accurate Chinese BM25 recall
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
