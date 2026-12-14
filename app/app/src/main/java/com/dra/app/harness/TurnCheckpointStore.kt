package com.dra.app.harness

import android.content.Context
import java.io.File

data class CheckpointFileEntry(
    val path: String,
    val existedBefore: Boolean,
    val beforeContent: String
)

data class TurnCheckpoint(
    val id: String,
    val sessionId: String,
    val workspaceId: String,
    val ts: Long,
    val files: List<CheckpointFileEntry>,
    val rolledBack: Boolean = false
)

/**
 * Persists pre-turn workspace file snapshots under `<filesDir>/checkpoints/`
 * so any AI turn's file creations, edits, or deletions can be rolled back in one tap.
 */
class TurnCheckpointStore internal constructor(private val dir: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "checkpoints"))

    private val lock = Any()

    init {
        dir.mkdirs()
    }

    private fun fileFor(id: String): File {
        val safe = id.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "cp" }
        return File(dir, "cp_$safe.json")
    }

    fun saveFromTrackedChanges(
        turnId: String,
        sessionId: String,
        workspaceId: String,
        tracked: List<TrackedFileChange>
    ): TurnCheckpoint? = synchronized(lock) {
        if (turnId.isBlank() || tracked.isEmpty()) return null
        val entries = tracked.mapNotNull { tc ->
            val p = tc.path.trim()
            if (p.isBlank()) return@mapNotNull null
            // Bound snapshot content to 512 KB per file so checkpoints stay nimble
            val before = tc.beforeContent
            if (before != null && before.length > 512_000) return@mapNotNull null
            CheckpointFileEntry(
                path = p,
                existedBefore = before != null,
                beforeContent = before.orEmpty()
            )
        }
        if (entries.isEmpty()) return null
        val cp = TurnCheckpoint(
            id = turnId,
            sessionId = sessionId,
            workspaceId = workspaceId.ifBlank { "default" },
            ts = System.currentTimeMillis(),
            files = entries,
            rolledBack = false
        )
        writeCheckpoint(cp)
        pruneOldLocked()
        cp
    }

    /** Pre-execution workspace snapshot used when FREE mode executes potentially destructive/untrusted actions. */
    fun savePreActionWorkspaceSnapshot(
        snapshotId: String,
        sessionId: String,
        workspaceId: String,
        workspaceRoot: File
    ): TurnCheckpoint? = synchronized(lock) {
        if (!workspaceRoot.isDirectory) return null
        val skipDirs = setOf(".git", ".drawork", "node_modules", "__pycache__", ".venv", "build")
        val entries = ArrayList<CheckpointFileEntry>()
        val rootPathLen = workspaceRoot.absolutePath.length + 1
        workspaceRoot.walkTopDown()
            .onEnter { d -> d.name !in skipDirs }
            .filter { it.isFile && it.length() in 0..256_000L }
            .take(60)
            .forEach { f ->
                val rel = f.absolutePath.drop(rootPathLen).replace('\\', '/')
                if (rel.isNotBlank()) {
                    val content = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
                    entries.add(CheckpointFileEntry(path = rel, existedBefore = true, beforeContent = content))
                }
            }
        if (entries.isEmpty()) return null
        val cp = TurnCheckpoint(
            id = snapshotId,
            sessionId = sessionId,
            workspaceId = workspaceId.ifBlank { "default" },
            ts = System.currentTimeMillis(),
            files = entries,
            rolledBack = false
        )
        writeCheckpoint(cp)
        pruneOldLocked()
        cp
    }

    private fun writeCheckpoint(cp: TurnCheckpoint) {
        dir.mkdirs()
        val payload = linkedMapOf<String, Any?>(
            "id" to cp.id,
            "sessionId" to cp.sessionId,
            "workspaceId" to cp.workspaceId,
            "ts" to cp.ts,
            "rolledBack" to cp.rolledBack,
            "files" to cp.files.map { f ->
                linkedMapOf(
                    "path" to f.path,
                    "existedBefore" to f.existedBefore,
                    "beforeContent" to f.beforeContent
                )
            }
        )
        val target = fileFor(cp.id)
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeText(JsonCodec.write(payload), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(JsonCodec.write(payload), Charsets.UTF_8)
            runCatching { tmp.delete() }
        }
    }

    private fun pruneOldLocked(maxKeep: Int = 40) {
        val all = dir.listFiles()?.filter { it.isFile && it.name.startsWith("cp_") && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (all.size > maxKeep) {
            all.drop(maxKeep).forEach { runCatching { it.delete() } }
        }
    }

    fun get(id: String): TurnCheckpoint? = synchronized(lock) {
        if (id.isBlank()) return null
        val f = fileFor(id)
        if (!f.isFile) return null
        val m = runCatching { JsonCodec.parseMap(f.readText()) }.getOrNull() ?: return null
        val files = (m["files"] as? List<*>)?.mapNotNull { raw ->
            val fm = raw as? Map<*, *> ?: return@mapNotNull null
            val path = HarnessCore.mapStr(fm, "path")
            if (path.isBlank()) return@mapNotNull null
            CheckpointFileEntry(
                path = path,
                existedBefore = HarnessCore.mapBool(fm, "existedBefore", false),
                beforeContent = HarnessCore.mapStr(fm, "beforeContent")
            )
        } ?: emptyList()
        if (files.isEmpty()) return null
        TurnCheckpoint(
            id = HarnessCore.mapStr(m, "id", id),
            sessionId = HarnessCore.mapStr(m, "sessionId"),
            workspaceId = HarnessCore.mapStr(m, "workspaceId", "default"),
            ts = (m["ts"] as? Number)?.toLong() ?: f.lastModified(),
            files = files,
            rolledBack = HarnessCore.mapBool(m, "rolledBack", false)
        )
    }

    fun hasActive(id: String): Boolean {
        val cp = get(id) ?: return false
        return !cp.rolledBack && cp.files.isNotEmpty()
    }

    /**
     * Reverts every file in the checkpoint back to its pre-turn state inside its workspace.
     * Newly created files are deleted; modified or deleted files are restored to exact `beforeContent`.
     */
    fun rollback(id: String, workspaces: WorkspaceManager): Result<Int> = synchronized(lock) {
        val zh = com.dra.app.ui.S.isZh()
        val cp = get(id) ?: return Result.failure(IllegalStateException(if (zh) "未找到该轮次的文件检查点快照" else "Turn checkpoint snapshot not found"))
        if (cp.rolledBack) return Result.failure(IllegalStateException(if (zh) "该轮文件改动已回滚过" else "This turn checkpoint was already rolled back"))
        var restored = 0
        val errs = ArrayList<String>()
        workspaces.withScope(cp.workspaceId, cp.sessionId) {
            for (entry in cp.files) {
                val node = workspaces.nodeFor(entry.path)
                if (node == null) {
                    errs.add(entry.path)
                    continue
                }
                val ok = if (!entry.existedBefore) {
                    if (!node.exists()) true else node.delete()
                } else {
                    node.put(entry.beforeContent, append = false)
                }
                if (ok) {
                    restored++
                } else {
                    errs.add(entry.path)
                }
            }
        }
        if (errs.isNotEmpty()) {
            val msg = if (zh) "部分或全部文件回滚失败（已恢复 $restored 个，失败：${errs.joinToString(", ")}）"
            else "Rollback incomplete ($restored restored, failed: ${errs.joinToString(", ")})"
            return Result.failure(IllegalStateException(msg))
        }
        writeCheckpoint(cp.copy(rolledBack = true))
        Result.success(restored)
    }
}
