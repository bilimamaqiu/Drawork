package com.dra.app.harness

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class WorkspaceArtifact(
    val id: String,
    val workspaceId: String,
    val path: String,
    val fileName: String,
    val kind: String, // "spreadsheet" | "document" | "web" | "image" | "code" | "video" | "other"
    val sizeBytes: Long,
    val sha256Short: String,
    val taskId: String = "",
    val turnId: String = "",
    val kbNoteTitle: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class SafFileIndexEntry(
    val relPath: String,
    val sizeBytes: Long,
    val indexedAt: Long
)

/**
 * Android Workspace Engine:
 * 1. Persists a task-linked Workspace Artifact Registry (`<filesDir>/artifacts/`).
 * 2. Cross-links produced spreadsheets, PDFs, web pages, and code into `MemoryStore` via `[[wikilink]]`.
 * 3. Maintains a lightweight metadata index (`SafFileIndexEntry`) to speed up SAF & local `@file` lookups.
 */
class WorkspaceArtifactEngine internal constructor(private val dir: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "artifacts"))

    private val lock = Any()
    private val safIndexCache = ConcurrentHashMap<String, List<SafFileIndexEntry>>()

    init {
        dir.mkdirs()
    }

    private fun artifactFile(wsId: String): File {
        val safe = wsId.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(64).ifBlank { "default" }
        return File(dir, "ws_$safe.json")
    }

    private fun safIndexFile(wsId: String): File {
        val safe = wsId.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(64).ifBlank { "default" }
        return File(dir, "saf_idx_$safe.json")
    }

    fun listArtifacts(workspaceId: String): List<WorkspaceArtifact> = synchronized(lock) {
        val f = artifactFile(workspaceId)
        if (!f.isFile) return emptyList()
        val arr = JsonCodec.parseList(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("[]"))
        arr.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val path = HarnessCore.mapStr(m, "path")
            if (path.isBlank()) return@mapNotNull null
            WorkspaceArtifact(
                id = HarnessCore.mapStr(m, "id", path),
                workspaceId = HarnessCore.mapStr(m, "workspaceId", workspaceId),
                path = path,
                fileName = HarnessCore.mapStr(m, "fileName", path.substringAfterLast('/')),
                kind = HarnessCore.mapStr(m, "kind", classifyKind(path)),
                sizeBytes = (m["sizeBytes"] as? Number)?.toLong() ?: 0L,
                sha256Short = HarnessCore.mapStr(m, "sha256Short"),
                taskId = HarnessCore.mapStr(m, "taskId"),
                turnId = HarnessCore.mapStr(m, "turnId"),
                kbNoteTitle = HarnessCore.mapStr(m, "kbNoteTitle"),
                createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L,
                updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L
            )
        }.sortedByDescending { it.updatedAt }
    }

    fun searchArtifacts(workspaceId: String, query: String = "", kind: String = ""): List<WorkspaceArtifact> {
        val q = query.trim().lowercase()
        val k = kind.trim().lowercase()
        return listArtifacts(workspaceId).filter { a ->
            (k.isEmpty() || a.kind.equals(k, true)) &&
                (q.isEmpty() || a.fileName.lowercase().contains(q) || a.path.lowercase().contains(q) || a.kbNoteTitle.lowercase().contains(q))
        }
    }

    fun recordArtifactAndLinkKb(
        workspaceId: String,
        relPath: String,
        node: FsNode?,
        taskId: String = "",
        turnId: String = "",
        memory: MemoryStore? = null
    ): WorkspaceArtifact? = synchronized(lock) {
        val clean = relPath.trim().trimStart('/')
        if (clean.isBlank() || node == null || !node.exists() || node.isDir()) return null
        val bytes = node.bytes() ?: ByteArray(0)
        val shaShort = sha256Hex(bytes).take(12)
        val now = System.currentTimeMillis()
        val fileName = clean.substringAfterLast('/')
        val kind = classifyKind(fileName)
        val noteTitle = "Artifact: $fileName"

        val existing = listArtifacts(workspaceId).toMutableList()
        val oldIdx = existing.indexOfFirst { it.path == clean }
        val createdAt = if (oldIdx >= 0) existing[oldIdx].createdAt else now
        val entry = WorkspaceArtifact(
            id = if (oldIdx >= 0) existing[oldIdx].id else "art_${now}_${(Math.random() * 900 + 100).toInt()}",
            workspaceId = workspaceId,
            path = clean,
            fileName = fileName,
            kind = kind,
            sizeBytes = bytes.size.toLong().coerceAtLeast(node.size()),
            sha256Short = shaShort,
            taskId = taskId.ifBlank { if (oldIdx >= 0) existing[oldIdx].taskId else "" },
            turnId = turnId.ifBlank { if (oldIdx >= 0) existing[oldIdx].turnId else "" },
            kbNoteTitle = noteTitle,
            createdAt = createdAt,
            updatedAt = now
        )
        if (oldIdx >= 0) existing[oldIdx] = entry else existing.add(0, entry)
        val trimmed = existing.sortedByDescending { it.updatedAt }.take(150)
        saveArtifactsLocked(workspaceId, trimmed)

        if (memory != null) {
            val content = buildString {
                append("[[${workspaceId}]] generated/updated `$clean` ($kind, ${entry.sizeBytes} B, sha=$shaShort).")
                if (entry.taskId.isNotBlank()) append(" Linked [[Task:${entry.taskId}]].")
            }
            memory.saveMemory(
                title = noteTitle,
                content = content,
                tags = listOf("artifact", kind, workspaceId),
                source = "artifact",
                scope = MemoryItem.SCOPE_PROJECT,
                workspaceId = workspaceId
            )
        }
        entry
    }

    fun updateSafIndex(workspaceId: String, entries: List<SafFileIndexEntry>) {
        synchronized(lock) {
            val cleaned = entries.take(500)
            safIndexCache[workspaceId] = cleaned
            val arr = cleaned.map { e ->
                linkedMapOf("relPath" to e.relPath, "sizeBytes" to e.sizeBytes, "indexedAt" to e.indexedAt)
            }
            runCatching { safIndexFile(workspaceId).writeText(JsonCodec.write(arr), Charsets.UTF_8) }
        }
    }

    fun upsertSafEntry(workspaceId: String, relPath: String, sizeBytes: Long) = synchronized(lock) {
        val clean = relPath.trim().trimStart('/')
        if (clean.isBlank()) return
        val cur = cachedSafPaths(workspaceId).toMutableList()
        val now = System.currentTimeMillis()
        val idx = cur.indexOfFirst { it.relPath == clean }
        val next = SafFileIndexEntry(clean, sizeBytes, now)
        if (idx >= 0) cur[idx] = next else cur.add(0, next)
        updateSafIndex(workspaceId, cur)
    }

    fun refreshSafIndexFromNode(workspaceId: String, rootNode: FsNode, maxEntries: Int = 250): List<SafFileIndexEntry> {
        val now = System.currentTimeMillis()
        val rootPrefix = rootNode.label.trimEnd('/')
        val files = runCatching { rootNode.walkFiles() }.getOrDefault(emptyList())
            .take(maxEntries)
            .mapNotNull { n ->
                val rawLbl = n.label.replace('\\', '/')
                val rel = when {
                    rawLbl.contains(":/") -> rawLbl.substringAfter(":/").trimStart('/')
                    rootPrefix.isNotBlank() && rawLbl.startsWith("$rootPrefix/") -> rawLbl.removePrefix("$rootPrefix/")
                    rawLbl.contains('/') -> rawLbl.substringAfter('/').trimStart('/')
                    else -> n.nameOf()
                }
                if (rel.isBlank()) null else SafFileIndexEntry(rel, n.size(), now)
            }
        updateSafIndex(workspaceId, files)
        return files
    }

    fun cachedSafPaths(workspaceId: String): List<SafFileIndexEntry> {
        safIndexCache[workspaceId]?.let { return it }
        return synchronized(lock) {
            val f = safIndexFile(workspaceId)
            if (!f.isFile) return emptyList()
            val arr = JsonCodec.parseList(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("[]"))
            val parsed = arr.mapNotNull { raw ->
                val m = raw as? Map<*, *> ?: return@mapNotNull null
                val rel = HarnessCore.mapStr(m, "relPath")
                if (rel.isBlank()) return@mapNotNull null
                SafFileIndexEntry(
                    relPath = rel,
                    sizeBytes = (m["sizeBytes"] as? Number)?.toLong() ?: 0L,
                    indexedAt = (m["indexedAt"] as? Number)?.toLong() ?: 0L
                )
            }
            safIndexCache[workspaceId] = parsed
            parsed
        }
    }

    private fun saveArtifactsLocked(wsId: String, items: List<WorkspaceArtifact>) {
        val arr = items.map { a ->
            linkedMapOf<String, Any?>(
                "id" to a.id,
                "workspaceId" to a.workspaceId,
                "path" to a.path,
                "fileName" to a.fileName,
                "kind" to a.kind,
                "sizeBytes" to a.sizeBytes,
                "sha256Short" to a.sha256Short,
                "taskId" to a.taskId,
                "turnId" to a.turnId,
                "kbNoteTitle" to a.kbNoteTitle,
                "createdAt" to a.createdAt,
                "updatedAt" to a.updatedAt
            )
        }
        runCatching { artifactFile(wsId).writeText(JsonCodec.write(arr), Charsets.UTF_8) }
    }

    companion object {
        fun classifyKind(path: String): String {
            return when (path.substringAfterLast('.', "").lowercase()) {
                "xlsx", "csv", "tsv" -> "spreadsheet"
                "pdf", "docx", "doc", "md", "txt", "pptx" -> "document"
                "html", "htm", "css", "svg" -> "web"
                "png", "jpg", "jpeg", "webp", "gif" -> "image"
                "py", "js", "ts", "kt", "java", "json", "yaml", "yml", "sh" -> "code"
                "mp4", "mov", "mkv", "webm" -> "video"
                else -> "other"
            }
        }

        private fun sha256Hex(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256").digest(bytes)
            return md.joinToString("") { "%02x".format(it) }
        }
    }
}
