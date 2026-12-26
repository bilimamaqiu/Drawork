package com.dra.app.harness

import android.content.Context
import java.io.File

data class CheckpointFileEntry(
    val path: String,
    val existedBefore: Boolean,
    val beforeContent: String,
    val isBinaryBase64: Boolean = false
)

data class TurnCheckpoint(
    val id: String,
    val sessionId: String,
    val workspaceId: String,
    val ts: Long,
    val files: List<CheckpointFileEntry>,
    val rolledBack: Boolean = false,
    val skippedLargeFiles: List<String> = emptyList(),
    val isPreAction: Boolean = false
)

/**
 * Persists pre-turn workspace file snapshots under `<filesDir>/checkpoints/turn_cp/`
 * and FREE-mode pre-action backups separately under `<filesDir>/checkpoints/pre_action/` (P1-11),
 * explicitly recording any `> 512 KB` files skipped from snapshotting (P1-10).
 */
class TurnCheckpointStore internal constructor(private val dir: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "checkpoints"))

    private val lock = Any()
    private val turnDir: File get() = File(dir, "turn_cp")
    private val preActionDir: File get() = File(dir, "pre_action")

    init {
        dir.mkdirs()
        turnDir.mkdirs()
        preActionDir.mkdirs()
    }

    private fun fileFor(id: String, isPreAction: Boolean): File {
        val safe = id.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "cp" }
        val base = if (isPreAction) preActionDir else turnDir
        return File(base, "cp_$safe.json")
    }

    private fun findExistingFile(id: String): File? {
        val safe = id.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "cp" }
        val fname = "cp_$safe.json"
        return listOf(File(turnDir, fname), File(preActionDir, fname), File(dir, fname))
            .firstOrNull { it.isFile }
    }

    fun saveFromTrackedChanges(
        turnId: String,
        sessionId: String,
        workspaceId: String,
        tracked: List<TrackedFileChange>
    ): TurnCheckpoint? = synchronized(lock) {
        if (turnId.isBlank() || tracked.isEmpty()) return null
        val entries = ArrayList<CheckpointFileEntry>()
        val skipped = ArrayList<String>()
        for (tc in tracked) {
            val p = tc.path.trim()
            if (p.isBlank()) continue
            val before = tc.beforeContent
            if (before != null && before.length > 512_000) {
                skipped.add(p)
                continue
            }
            entries.add(
                CheckpointFileEntry(
                    path = p,
                    existedBefore = before != null,
                    beforeContent = before.orEmpty()
                )
            )
        }
        if (entries.isEmpty() && skipped.isEmpty()) return null
        val cp = TurnCheckpoint(
            id = turnId,
            sessionId = sessionId,
            workspaceId = workspaceId.ifBlank { "default" },
            ts = System.currentTimeMillis(),
            files = entries,
            rolledBack = false,
            skippedLargeFiles = skipped.distinct(),
            isPreAction = false
        )
        writeCheckpoint(cp)
        pruneDirLocked(turnDir, maxKeep = 40)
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
        val skipped = ArrayList<String>()
        val rootPathLen = workspaceRoot.absolutePath.length + 1
        workspaceRoot.walkTopDown()
            .onEnter { d -> d.name !in skipDirs }
            .filter { it.isFile }
            .take(80)
            .forEach { f ->
                val rel = f.absolutePath.drop(rootPathLen).replace('\\', '/')
                if (rel.isBlank()) return@forEach
                if (f.length() > 256_000L) {
                    skipped.add(rel)
                    return@forEach
                }
                if (entries.size < 60) {
                    val rawBytes = runCatching { f.readBytes() }.getOrNull() ?: return@forEach
                    val isBin = rawBytes.any { b -> b == 0.toByte() } ||
                        f.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "pdf", "xlsx", "docx", "pptx", "zip", "gz", "xz", "tgz", "mp3", "wav", "mp4", "so", "apk", "jar")
                    if (isBin) {
                        val b64 = java.util.Base64.getEncoder().encodeToString(rawBytes)
                        entries.add(CheckpointFileEntry(path = rel, existedBefore = true, beforeContent = b64, isBinaryBase64 = true))
                    } else {
                        entries.add(CheckpointFileEntry(path = rel, existedBefore = true, beforeContent = String(rawBytes, Charsets.UTF_8), isBinaryBase64 = false))
                    }
                }
            }
        if (entries.isEmpty()) return null
        val cp = TurnCheckpoint(
            id = snapshotId,
            sessionId = sessionId,
            workspaceId = workspaceId.ifBlank { "default" },
            ts = System.currentTimeMillis(),
            files = entries,
            rolledBack = false,
            skippedLargeFiles = skipped.distinct(),
            isPreAction = true
        )
        writeCheckpoint(cp)
        pruneDirLocked(preActionDir, maxKeep = 20)
        cp
    }

    private fun writeCheckpoint(cp: TurnCheckpoint) {
        val targetDir = if (cp.isPreAction) preActionDir else turnDir
        targetDir.mkdirs()
        val payload = linkedMapOf<String, Any?>(
            "id" to cp.id,
            "sessionId" to cp.sessionId,
            "workspaceId" to cp.workspaceId,
            "ts" to cp.ts,
            "rolledBack" to cp.rolledBack,
            "isPreAction" to cp.isPreAction,
            "skippedLargeFiles" to cp.skippedLargeFiles,
            "files" to cp.files.map { f ->
                linkedMapOf(
                    "path" to f.path,
                    "existedBefore" to f.existedBefore,
                    "beforeContent" to f.beforeContent,
                    "isBinaryBase64" to f.isBinaryBase64
                )
            }
        )
        val target = fileFor(cp.id, cp.isPreAction)
        HarnessCore.writeTextAtomic(target, JsonCodec.write(payload))
    }

    private fun pruneDirLocked(targetDir: File, maxKeep: Int) {
        val all = targetDir.listFiles()?.filter { it.isFile && it.name.startsWith("cp_") && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (all.size > maxKeep) {
            all.drop(maxKeep).forEach { f ->
                runCatching { f.delete() }
                runCatching { File(f.parentFile, "${f.name}.bak").delete() }
            }
        }
    }

    fun get(id: String): TurnCheckpoint? = synchronized(lock) {
        if (id.isBlank()) return null
        val f = findExistingFile(id) ?: return null
        val m = runCatching { JsonCodec.parseMap(f.readText()) }.getOrNull() ?: return null
        val files = (m["files"] as? List<*>)?.mapNotNull { raw ->
            val fm = raw as? Map<*, *> ?: return@mapNotNull null
            val path = HarnessCore.mapStr(fm, "path")
            if (path.isBlank()) return@mapNotNull null
            CheckpointFileEntry(
                path = path,
                existedBefore = HarnessCore.mapBool(fm, "existedBefore", false),
                beforeContent = HarnessCore.mapStr(fm, "beforeContent"),
                isBinaryBase64 = HarnessCore.mapBool(fm, "isBinaryBase64", false)
            )
        } ?: emptyList()
        val skipped = (m["skippedLargeFiles"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }.orEmpty()
        if (files.isEmpty() && skipped.isEmpty()) return null
        TurnCheckpoint(
            id = HarnessCore.mapStr(m, "id", id),
            sessionId = HarnessCore.mapStr(m, "sessionId"),
            workspaceId = HarnessCore.mapStr(m, "workspaceId", "default"),
            ts = (m["ts"] as? Number)?.toLong() ?: f.lastModified(),
            files = files,
            rolledBack = HarnessCore.mapBool(m, "rolledBack", false),
            skippedLargeFiles = skipped,
            isPreAction = HarnessCore.mapBool(m, "isPreAction", f.parentFile?.name == "pre_action")
        )
    }

    fun hasActive(id: String): Boolean {
        val cp = get(id) ?: return false
        return !cp.rolledBack && (cp.files.isNotEmpty() || cp.skippedLargeFiles.isNotEmpty())
    }

    /**
     * Reverts every snapshotted file in the checkpoint back to its pre-turn state inside its workspace.
     * Fails honestly if any files were skipped (> 512 KB) or could not be restored (P1-10).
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
                } else if (entry.isBinaryBase64) {
                    val decoded = runCatching { java.util.Base64.getDecoder().decode(entry.beforeContent) }.getOrNull()
                    if (decoded != null) node.putBytes(decoded, append = false) else false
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
        if (cp.skippedLargeFiles.isNotEmpty()) {
            val skipTxt = cp.skippedLargeFiles.joinToString(", ")
            val msg = if (zh) "已恢复 $restored 个文件；以下超大文件 (>512KB) 未纳入快照，请手动核查：$skipTxt"
            else "Restored $restored file(s), but large file(s) >512KB were skipped from snapshot: $skipTxt"
            return Result.failure(IllegalStateException(msg))
        }
        Result.success(restored)
    }
}
