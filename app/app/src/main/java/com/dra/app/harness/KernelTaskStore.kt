package com.dra.app.harness

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class KernelTaskState {
    PENDING,
    RUNNING,
    PAUSED,
    WAITING_APPROVAL,
    RETRYING,
    INTERRUPTED,
    FAILED,
    COMPLETED,
    CANCELLED;

    val isTerminal: Boolean get() = this == COMPLETED || this == CANCELLED || this == FAILED
    val isActive: Boolean get() = this == PENDING || this == RUNNING || this == WAITING_APPROVAL || this == RETRYING
    val isRecoverable: Boolean get() = this == PAUSED || this == INTERRUPTED || this == FAILED
}

data class KernelStepSnapshot(
    val stepIndex: Int,
    val round: Int,
    val toolName: String,
    val ok: Boolean,
    val summary: String,
    val verificationStatus: String = "", // "", "verified", "failed", "retried"
    val ts: Long = System.currentTimeMillis()
)

data class KernelTask(
    val id: String,
    val sessionId: String,
    val workspaceId: String,
    val turnId: String,
    val prompt: String,
    val state: KernelTaskState = KernelTaskState.PENDING,
    val goalMode: Boolean = false,
    val sandboxMode: String = "workspace_write",
    val currentRound: Int = 0,
    val maxRounds: Int = 24,
    val retryCount: Int = 0,
    val lastError: String = "",
    val convoSnapshotJson: String = "[]",
    val partialContent: String = "",
    val partialReasoning: String = "",
    val steps: List<KernelStepSnapshot> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long = 0L,
    val spentUsd: Double = 0.0
)

/**
 * Persistent dual-layer Kernel Task State Machine (`<filesDir>/tasks/`).
 * Records ReAct round & tool-boundary checkpoints atomically so tasks support
 * Pause, zero-loss Resume, Retry, Cancel, and cold-boot OS-kill recovery (`INTERRUPTED`).
 */
class KernelTaskStore internal constructor(private val dir: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "tasks"))

    private val lock = Any()
    private val cache = ConcurrentHashMap<String, KernelTask>()

    init {
        dir.mkdirs()
        loadAllFromDisk()
    }

    private fun fileFor(id: String): File {
        val safe = id.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "task" }
        return File(dir, "task_$safe.json")
    }

    private fun loadAllFromDisk() = synchronized(lock) {
        cache.clear()
        val files = dir.listFiles().orEmpty()
        val candidates = LinkedHashSet<String>()
        files.forEach { f ->
            if (!f.isFile || !f.name.startsWith("task_")) return@forEach
            when {
                f.name.endsWith(".json") -> candidates.add(f.name)
                f.name.endsWith(".json.bak") -> candidates.add(f.name.removeSuffix(".bak"))
            }
        }
        candidates.forEach { baseName ->
            val primary = File(dir, baseName)
            val raw = HarnessCore.readTextWithBackup(primary)
            if (raw.isBlank()) return@forEach
            val parsed = parseTask(JsonCodec.parseMap(raw))
                ?: run {
                    val bak = File(dir, "$baseName.bak")
                    val bakRaw = runCatching { if (bak.isFile) bak.readText(Charsets.UTF_8) else "" }.getOrDefault("")
                    if (bakRaw.isNotBlank()) parseTask(JsonCodec.parseMap(bakRaw)) else null
                }
            parsed?.let { cache[it.id] = it }
        }
    }

    fun createTask(
        sessionId: String,
        workspaceId: String,
        turnId: String,
        prompt: String,
        goalMode: Boolean,
        sandboxMode: String,
        maxRounds: Int = if (goalMode) 48 else 24,
        taskId: String = "kt_${System.currentTimeMillis()}_${(Math.random() * 900 + 100).toInt()}"
    ): KernelTask = synchronized(lock) {
        val now = System.currentTimeMillis()
        val task = KernelTask(
            id = taskId,
            sessionId = sessionId,
            workspaceId = workspaceId.ifBlank { "default" },
            turnId = turnId,
            prompt = prompt.take(600),
            state = KernelTaskState.RUNNING,
            goalMode = goalMode,
            sandboxMode = sandboxMode,
            maxRounds = maxRounds,
            createdAt = now,
            updatedAt = now
        )
        cache[task.id] = task
        writeAtomic(task)
        pruneOldLocked()
        task
    }

    fun get(taskId: String): KernelTask? = cache[taskId]

    fun listAll(): List<KernelTask> = cache.values.sortedByDescending { it.updatedAt }

    fun listBySession(sessionId: String): List<KernelTask> =
        cache.values.filter { it.sessionId == sessionId }.sortedByDescending { it.updatedAt }

    fun latestForSession(sessionId: String): KernelTask? =
        cache.values
            .filter { it.sessionId == sessionId }
            .maxWithOrNull(compareBy<KernelTask> { it.createdAt }.thenBy { it.updatedAt })

    fun latestRecoverable(sessionId: String? = null): KernelTask? =
        if (sessionId != null) {
            latestForSession(sessionId)?.takeIf { it.state.isRecoverable }
        } else {
            cache.values
                .groupBy { it.sessionId }
                .values
                .mapNotNull { tasks ->
                    tasks.maxWithOrNull(compareBy<KernelTask> { it.createdAt }.thenBy { it.updatedAt })
                        ?.takeIf { it.state.isRecoverable }
                }
                .maxByOrNull { it.updatedAt }
        }

    /**
     * Marks older PAUSED / INTERRUPTED / FAILED tasks in the same session as superseded (`CANCELLED`)
     * once a newer turn starts or completes, preventing stale failure banners from lingering across turns.
     */
    fun supersedePriorRecoverable(sessionId: String, exceptTaskId: String = ""): Int = synchronized(lock) {
        val now = System.currentTimeMillis()
        var count = 0
        for ((id, task) in cache) {
            if (task.sessionId == sessionId && id != exceptTaskId && task.state.isRecoverable) {
                val updated = task.copy(
                    state = KernelTaskState.CANCELLED,
                    updatedAt = now,
                    finishedAt = now
                )
                cache[id] = updated
                writeAtomic(updated)
                count++
            }
        }
        count
    }

    fun transition(
        taskId: String,
        newState: KernelTaskState,
        error: String? = null,
        sandboxMode: String? = null
    ): KernelTask? = synchronized(lock) {
        val cur = cache[taskId] ?: return null
        val now = System.currentTimeMillis()
        val next = cur.copy(
            state = newState,
            lastError = error ?: cur.lastError,
            sandboxMode = sandboxMode ?: cur.sandboxMode,
            updatedAt = now,
            finishedAt = if (newState.isTerminal) now else cur.finishedAt
        )
        cache[taskId] = next
        writeAtomic(next)
        next
    }

    fun incrementRetry(taskId: String, errorNote: String = ""): KernelTask? = synchronized(lock) {
        val cur = cache[taskId] ?: return null
        val next = cur.copy(
            state = KernelTaskState.RETRYING,
            retryCount = cur.retryCount + 1,
            lastError = errorNote.ifBlank { cur.lastError },
            updatedAt = System.currentTimeMillis(),
            finishedAt = 0L
        )
        cache[taskId] = next
        writeAtomic(next)
        next
    }

    fun checkpointTurnState(
        taskId: String,
        round: Int,
        convoMessages: List<Map<String, Any?>>,
        partialContent: String,
        partialReasoning: String,
        addedSteps: List<KernelStepSnapshot> = emptyList(),
        stateOverride: KernelTaskState? = null,
        error: String? = null,
        spentUsd: Double? = null
    ): KernelTask? = synchronized(lock) {
        val cur = cache[taskId] ?: return null
        val sanitized = sanitizeConvoForStorage(convoMessages)
        val mergedSteps = if (addedSteps.isEmpty()) cur.steps else (cur.steps + addedSteps).takeLast(120)
        val nextState = stateOverride ?: cur.state
        val now = System.currentTimeMillis()
        val next = cur.copy(
            state = nextState,
            currentRound = round.coerceAtLeast(cur.currentRound),
            convoSnapshotJson = JsonCodec.write(sanitized),
            partialContent = partialContent.takeLast(64_000),
            partialReasoning = partialReasoning.takeLast(32_000),
            steps = mergedSteps,
            lastError = error ?: cur.lastError,
            updatedAt = now,
            finishedAt = if (nextState.isTerminal) now else cur.finishedAt,
            spentUsd = spentUsd?.coerceAtLeast(cur.spentUsd) ?: cur.spentUsd
        )
        cache[taskId] = next
        writeAtomic(next)
        next
    }

    /**
     * Cold-boot reconciliation: any task left in an active in-memory state when Android
     * terminated the process is moved to `INTERRUPTED` so the user can Resume safely without surprise billing.
     */
    fun markInterruptedOnColdBoot(reason: String = "Interrupted by OS process kill or restart"): List<KernelTask> = synchronized(lock) {
        val touched = ArrayList<KernelTask>()
        val now = System.currentTimeMillis()
        for ((id, task) in cache) {
            if (task.state.isActive) {
                val updated = task.copy(
                    state = KernelTaskState.INTERRUPTED,
                    lastError = task.lastError.ifBlank { reason },
                    updatedAt = now
                )
                cache[id] = updated
                writeAtomic(updated)
                touched.add(updated)
            }
        }
        touched.sortedByDescending { it.updatedAt }
    }

    private fun deleteTaskFilesLocked(taskId: String): Boolean {
        val f = fileFor(taskId)
        val bak = File(f.parentFile, "${f.name}.bak")
        val okMain = !f.exists() || f.delete()
        runCatching { if (bak.exists()) bak.delete() }
        return okMain
    }

    fun deleteTask(taskId: String): Boolean = synchronized(lock) {
        cache.remove(taskId)
        deleteTaskFilesLocked(taskId)
    }

    fun clearSessionTasks(sessionId: String): Int = synchronized(lock) {
        val ids = cache.values.filter { it.sessionId == sessionId }.map { it.id }
        var removed = 0
        for (id in ids) {
            cache.remove(id)
            if (deleteTaskFilesLocked(id)) removed++
        }
        removed
    }

    companion object {
        fun decodeConvoSnapshot(task: KernelTask): List<Map<String, Any?>> {
            if (task.convoSnapshotJson.isBlank()) return emptyList()
            return JsonCodec.parseList(task.convoSnapshotJson).mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                (item as? Map<String, Any?>)
            }
        }

        private fun sanitizeConvoForStorage(convo: List<Map<String, Any?>>): List<Map<String, Any?>> {
            return convo.mapNotNull { msg ->
                val role = msg["role"]?.toString()?.trim().orEmpty()
                if (role == "system" || role.isBlank()) return@mapNotNull null
                val clean = LinkedHashMap<String, Any?>(msg)
                val content = msg["content"]
                if (content is List<*>) {
                    val parts = content.mapNotNull { p ->
                        val pm = p as? Map<*, *> ?: return@mapNotNull null
                        if (pm["type"] == "image_url") {
                            mapOf("type" to "text", "text" to "[Image attachment inspected earlier]")
                        } else pm
                    }
                    clean["content"] = parts
                } else if (content is String && content.length > 24_000) {
                    clean["content"] = content.take(24_000) + "\n...[truncated in task checkpoint]"
                }
                clean
            }
        }
    }

    private fun writeAtomic(task: KernelTask) {
        runCatching {
            val payload = linkedMapOf<String, Any?>(
                "id" to task.id,
                "sessionId" to task.sessionId,
                "workspaceId" to task.workspaceId,
                "turnId" to task.turnId,
                "prompt" to task.prompt,
                "state" to task.state.name,
                "goalMode" to task.goalMode,
                "sandboxMode" to task.sandboxMode,
                "currentRound" to task.currentRound,
                "maxRounds" to task.maxRounds,
                "retryCount" to task.retryCount,
                "lastError" to task.lastError,
                "convoSnapshotJson" to task.convoSnapshotJson,
                "partialContent" to task.partialContent,
                "partialReasoning" to task.partialReasoning,
                "steps" to task.steps.map { s ->
                    linkedMapOf(
                        "stepIndex" to s.stepIndex,
                        "round" to s.round,
                        "toolName" to s.toolName,
                        "ok" to s.ok,
                        "summary" to s.summary,
                        "verificationStatus" to s.verificationStatus,
                        "ts" to s.ts
                    )
                },
                "createdAt" to task.createdAt,
                "updatedAt" to task.updatedAt,
                "finishedAt" to task.finishedAt,
                "spentUsd" to task.spentUsd
            )
            val dst = fileFor(task.id)
            HarnessCore.writeTextAtomic(dst, JsonCodec.write(payload))
        }
    }

    private fun pruneOldLocked(maxKeep: Int = 50) {
        if (cache.size <= maxKeep) return
        val victims = cache.values
            .filter { it.state.isTerminal }
            .sortedBy { it.updatedAt }
            .take((cache.size - maxKeep).coerceAtLeast(0))
        for (v in victims) {
            cache.remove(v.id)
            deleteTaskFilesLocked(v.id)
        }
    }

    private fun parseTask(m: Map<String, Any?>): KernelTask? {
        val id = HarnessCore.mapStr(m, "id")
        if (id.isBlank()) return null
        val stateName = HarnessCore.mapStr(m, "state", "PENDING")
        val state = runCatching { KernelTaskState.valueOf(stateName) }.getOrDefault(KernelTaskState.INTERRUPTED)
        val stepsRaw = (m["steps"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val steps = stepsRaw.map { sm ->
            KernelStepSnapshot(
                stepIndex = HarnessCore.mapInt(sm, "stepIndex"),
                round = HarnessCore.mapInt(sm, "round"),
                toolName = HarnessCore.mapStr(sm, "toolName"),
                ok = HarnessCore.mapBool(sm, "ok", true),
                summary = HarnessCore.mapStr(sm, "summary"),
                verificationStatus = HarnessCore.mapStr(sm, "verificationStatus"),
                ts = (sm["ts"] as? Number)?.toLong() ?: 0L
            )
        }
        return KernelTask(
            id = id,
            sessionId = HarnessCore.mapStr(m, "sessionId", "main"),
            workspaceId = HarnessCore.mapStr(m, "workspaceId", "default"),
            turnId = HarnessCore.mapStr(m, "turnId"),
            prompt = HarnessCore.mapStr(m, "prompt"),
            state = state,
            goalMode = HarnessCore.mapBool(m, "goalMode"),
            sandboxMode = HarnessCore.mapStr(m, "sandboxMode", "workspace_write"),
            currentRound = HarnessCore.mapInt(m, "currentRound"),
            maxRounds = HarnessCore.mapInt(m, "maxRounds", 24).coerceAtLeast(1),
            retryCount = HarnessCore.mapInt(m, "retryCount"),
            lastError = HarnessCore.mapStr(m, "lastError"),
            convoSnapshotJson = HarnessCore.mapStr(m, "convoSnapshotJson", "[]"),
            partialContent = HarnessCore.mapStr(m, "partialContent"),
            partialReasoning = HarnessCore.mapStr(m, "partialReasoning"),
            steps = steps,
            createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L,
            updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L,
            finishedAt = (m["finishedAt"] as? Number)?.toLong() ?: 0L,
            spentUsd = (m["spentUsd"] as? Number)?.toDouble() ?: 0.0
        )
    }
}
