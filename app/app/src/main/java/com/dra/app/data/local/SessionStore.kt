package com.dra.app.data.local

import android.content.Context
import com.dra.app.harness.HarnessCore
import com.dra.app.harness.JsonCodec
import com.dra.app.harness.ProcessStep
import com.dra.app.harness.SessionTodo
import com.dra.app.harness.SubagentRecord
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class TurnFileChange(
    val path: String,
    val op: String, // "create" | "modify" | "delete"
    val adds: Int = 0,
    val dels: Int = 0,
    val diffText: String = ""
)

data class ChatMessage(
    val id: String,
    val role: String, // "user" | "assistant" | "system"
    val content: String,
    val reasoning: String = "",
    val ts: Long = System.currentTimeMillis(),
    val fileChanges: List<TurnFileChange> = emptyList(),
    val steps: List<ProcessStep> = emptyList(),
    val audioPath: String = "",
    val audioDurationSec: Int = 0,
    val audioTranscript: String = "",
    val audioWaveform: List<Float> = emptyList(),
    val audioStatus: String = "", // "" | "transcribing" | "ready" | "need_model" | "empty" | "error"
    val checkpointId: String = "",
    val checkpointRolledBack: Boolean = false,
    val backendId: String = "", // "" (legacy) | "drawork" | "codex" | "dsh" | "agy"
    val modelLabel: String = ""
) {
    val isVoiceMessage: Boolean get() = audioPath.isNotBlank()
}

data class ModelUsageBucket(
    val modelLabel: String = "",
    val backendId: String = "",
    val turnsCount: Int = 0,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0,
    val totalTokens: Int = 0,
    val lastTtftMs: Long = 0L,
    val lastGenMs: Long = 0L,
    val lastCompletionTokens: Int = 0,
    val usageReported: Boolean = false
)

data class SessionStats(
    val promptTokens: Int = 0,          // 最近一轮上下文 Prompt Token（用于计算上下文窗口占比）
    val completionTokens: Int = 0,      // 全会话累计生成 Token（兼容旧字段名）
    val cachedTokens: Int = 0,          // 最近一轮缓存命中 Token（与 promptTokens 同口径）
    val totalTokens: Int = 0,           // 全会话累计总 Token（totalPromptTokens + completionTokens）
    val ttftMs: Long = 0,               // 最近一轮首字耗时
    val elapsedMs: Long = 0,            // 最近一轮总耗时（含工具执行）
    val lastPointsDelta: Double = 0.0,
    val turnsCount: Int = 0,
    val lastCompletionTokens: Int = 0,  // 最近一轮输出 Token（用于精准计算本轮 tok/s）
    val lastGenMs: Long = 0L,           // 最近一轮纯生成耗时（已扣除 TTFT 与工具/审批等待）
    val totalPromptTokens: Int = 0,     // 全会话累计输入 Token
    val totalCachedTokens: Int = 0,     // 全会话累计缓存命中 Token
    val lastUsageReported: Boolean = false,
    val subagentTokens: Int = 0,
    val lastBackendId: String = "",
    val lastModelLabel: String = "",
    val modelBuckets: List<ModelUsageBucket> = emptyList()
)

data class SessionEntry(
    val id: String,
    val title: String,
    val mode: String = "local", // "local" | "desktop"
    val workspaceId: String = "default",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val unread: Boolean = false,
    val previewPath: String = "",
    val backendId: String = "drawork", // "drawork" | "codex" | "dsh"
    val backendModelId: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
    val steps: List<ProcessStep> = emptyList(),
    val todos: List<SessionTodo> = emptyList(),
    val reserves: List<String> = emptyList(),
    val subagents: List<SubagentRecord> = emptyList(),
    val stats: SessionStats = SessionStats(),
    val groupState: com.dra.app.harness.GroupChatState? = null
) {
    val lastLine: String
        get() {
            val last = messages.lastOrNull() ?: return ""
            if (last.isVoiceMessage) {
                val sec = last.audioDurationSec.coerceAtLeast(1)
                val tr = last.audioTranscript.replace('\n', ' ').trim()
                val zh = com.dra.app.ui.S.isZh()
                return (if (tr.isNotBlank()) {
                    if (zh) "[语音 ${sec}″] $tr" else "[Voice ${sec}s] $tr"
                } else {
                    if (zh) "[语音消息 ${sec}″]" else "[Voice message ${sec}s]"
                }).take(90)
            }
            return last.content.replace('\n', ' ').trim().take(90)
        }
}

/**
 * Per-session local persistence under `<filesDir>/sessions/`:
 * - `index.json`: ordered session ID index
 * - `s_<safeId>.json`: individual session payloads (only dirty sessions written)
 * - Automatic lossless one-time migration from legacy monolithic `sessions.json`
 * - 300ms debounced background I/O flush + atomic temp-rename writes + explicit `flushNow()`.
 */
class SessionStore internal constructor(
    private val sessionsDir: File,
    private val debounceMs: Long = 300L,
    private val encryptFn: ((String) -> String?)? = null,
    private val decryptFn: ((String) -> String?)? = null,
    private val encryptionEnabledProvider: (() -> Boolean)? = null
) {
    constructor(ctx: Context) : this(
        sessionsDir = File(ctx.filesDir, "sessions"),
        debounceMs = 300L,
        encryptFn = Companion::encryptWithKeystore,
        decryptFn = Companion::decryptWithKeystore,
        encryptionEnabledProvider = {
            ctx.getSharedPreferences("dra_ui_prefs", Context.MODE_PRIVATE)
                .getBoolean("session_enc_enabled", false)
        }
    )

    @Volatile var unreadableEncryptedCount: Int = 0
        private set

    fun isEncryptionEnabled(): Boolean = encryptionEnabledProvider?.invoke() == true && encryptFn != null

    private fun readJsonMapSafe(file: File): Map<String, Any?>? {
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val jsonText = if (raw.startsWith("v1:")) {
            val dec = decryptFn?.invoke(raw)
            if (dec.isNullOrBlank()) {
                unreadableEncryptedCount++
                com.dra.app.harness.DraLog.w("SessionStore", "Failed decrypting ${file.name}; preserving ciphertext untouched")
                return null
            }
            dec
        } else raw
        return runCatching { JsonCodec.parseMap(jsonText) }.getOrNull()
    }

    private fun encodeForDisk(jsonText: String): String {
        if (!isEncryptionEnabled()) return jsonText
        val enc = encryptFn?.invoke(jsonText)
        return if (!enc.isNullOrBlank() && enc.startsWith("v1:")) enc else jsonText
    }

    /** Migrates live session files (and .bak) between plaintext JSON and AES-256-GCM `v1:` envelopes. */
    fun migrateEncryption(enable: Boolean): Pair<Int, Int> {
        flushNow()
        var ok = 0
        var fail = 0
        synchronized(ioLock) {
            val targets = sessionsDir.listFiles()?.filter {
                it.isFile && it.name.startsWith("s_") && (it.name.endsWith(".json") || it.name.endsWith(".json.bak"))
            }.orEmpty()
            for (f in targets) {
                val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()?.trim().orEmpty()
                if (raw.isEmpty()) continue
                val alreadyEnc = raw.startsWith("v1:")
                if (enable && alreadyEnc) { ok++; continue }
                if (!enable && !alreadyEnc) { ok++; continue }
                val nextPayload = if (enable) {
                    encryptFn?.invoke(raw)?.takeIf { it.startsWith("v1:") }
                } else {
                    decryptFn?.invoke(raw)?.takeIf { it.trimStart().startsWith("{") }
                }
                if (nextPayload == null) {
                    fail++
                    continue
                }
                val wrote = runCatching { atomicWrite(f, nextPayload); true }.getOrDefault(false)
                if (wrote) ok++ else fail++
            }
        }
        return ok to fail
    }

    companion object {
        private const val SESSION_KEY_ALIAS = "dra_sessions_aes256_v1"

        internal fun encryptWithKeystore(plain: String): String? {
            val key = getOrCreateSessionAesKey() ?: return null
            return runCatching { com.dra.app.harness.ByokVaultCrypto.encrypt(key, plain) }.getOrNull()
        }

        internal fun decryptWithKeystore(enc: String): String? {
            val key = getOrCreateSessionAesKey() ?: return null
            return runCatching { com.dra.app.harness.ByokVaultCrypto.decrypt(key, enc) }.getOrNull()
        }

        private fun getOrCreateSessionAesKey(): javax.crypto.SecretKey? = runCatching {
            val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = (ks.getEntry(SESSION_KEY_ALIAS, null) as? java.security.KeyStore.SecretKeyEntry)?.secretKey
            if (existing != null) return@runCatching existing
            val gen = javax.crypto.KeyGenerator.getInstance(
                android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            gen.init(
                android.security.keystore.KeyGenParameterSpec.Builder(
                    SESSION_KEY_ALIAS,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }.getOrNull()
    }

    private val legacyFile = File(sessionsDir, "sessions.json")
    private val indexFile = File(sessionsDir, "index.json")
    private val lock = Any()
    private val ioLock = Any()
    private val list = ArrayList<SessionEntry>()
    private val dirtyIds = LinkedHashSet<String>()
    private val deletedIds = LinkedHashSet<String>()
    private var indexDirty = false
    private var pendingFlush: ScheduledFuture<*>? = null

    private val ioExec = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "dra-session-store-io").apply { isDaemon = true }
    }

    init {
        sessionsDir.mkdirs()
        load()
    }

    private fun safeFileFor(id: String): File {
        val safe = id.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "sess" }
        return File(sessionsDir, "s_$safe.json")
    }

    private fun atomicWrite(target: File, text: String) {
        synchronized(ioLock) {
            sessionsDir.mkdirs()
            val payload = text.toByteArray(Charsets.UTF_8)
            val tmp = File(sessionsDir, "${target.name}.${System.nanoTime()}.tmp")
            val bak = File(sessionsDir, "${target.name}.bak")
            try {
                java.io.FileOutputStream(tmp).use { fos ->
                    fos.write(payload)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                runCatching {
                    tmp.setReadable(false, false); tmp.setReadable(true, true)
                    tmp.setWritable(false, false); tmp.setWritable(true, true)
                }
                if (target.isFile) {
                    runCatching {
                        target.copyTo(bak, overwrite = true)
                        bak.setReadable(false, false); bak.setReadable(true, true)
                        bak.setWritable(false, false); bak.setWritable(true, true)
                    }
                }
                if (!tmp.renameTo(target)) {
                    runCatching {
                        java.nio.file.Files.move(
                            tmp.toPath(),
                            target.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE
                        )
                    }
                }
                runCatching {
                    target.setReadable(false, false); target.setReadable(true, true)
                    target.setWritable(false, false); target.setWritable(true, true)
                }
            } finally {
                if (tmp.exists()) runCatching { tmp.delete() }
            }
        }
    }

    private fun load() {
        var shouldFlush = false
        var migratedLegacy = false
        synchronized(lock) {
            list.clear()
            val loadedIds = HashSet<String>()
            if (indexFile.isFile) {
                val rawIds = JsonCodec.parseList(runCatching { indexFile.readText() }.getOrDefault("[]"))
                    .mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                for (sid in rawIds) {
                    val sf = safeFileFor(sid)
                    if (!sf.isFile) continue
                    val map = readJsonMapSafe(sf) ?: continue
                    parseSession(map)?.let {
                        list.add(it)
                        loadedIds.add(it.id)
                    }
                }
            } else if (legacyFile.isFile) {
                // One-time lossless migration from monolithic sessions.json
                val arr = JsonCodec.parseList(runCatching { legacyFile.readText() }.getOrDefault("[]"))
                for (raw in arr) {
                    val m = raw as? Map<*, *> ?: continue
                    parseSession(m)?.let {
                        list.add(it)
                        loadedIds.add(it.id)
                    }
                }
                if (list.isNotEmpty()) {
                    list.forEach { dirtyIds.add(it.id) }
                    indexDirty = true
                    shouldFlush = true
                    migratedLegacy = true
                }
            }

            // P0-2: ALWAYS scan sessionsDir for s_*.json files even when index.json is missing or corrupted
            sessionsDir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { f ->
                if (f.isFile && f.name.startsWith("s_") && f.name.endsWith(".json")) {
                    val map = readJsonMapSafe(f) ?: return@forEach
                    val parsed = parseSession(map) ?: return@forEach
                    if (parsed.id.isNotBlank() && parsed.id !in loadedIds) {
                        list.add(parsed)
                        loadedIds.add(parsed.id)
                        indexDirty = true
                    }
                }
            }

            if (list.isEmpty()) {
                list.add(
                    SessionEntry(
                        id = "sess_welcome",
                        title = "New Local Session",
                        mode = "local",
                        messages = emptyList(),
                        todos = emptyList()
                    )
                )
                dirtyIds.add("sess_welcome")
                indexDirty = true
                shouldFlush = true
            } else if (indexDirty || !indexFile.isFile) {
                indexDirty = true
                shouldFlush = true
            }
        }
        if (shouldFlush) {
            flushNow()
            if (migratedLegacy) {
                val backup = File(sessionsDir, "sessions.legacy.bak")
                if (backup.exists()) backup.delete()
                runCatching { legacyFile.renameTo(backup) }
            }
        }
    }

    private fun parseSession(m: Map<*, *>): SessionEntry? {
        val sid = HarnessCore.mapStr(m, "id")
        if (sid.isBlank()) return null
        val msgs = (m["messages"] as? List<*>)?.mapNotNull { mr ->
            val mm = mr as? Map<*, *> ?: return@mapNotNull null
            val fcs = (mm["fileChanges"] as? List<*>)?.mapNotNull { fr ->
                val fm = fr as? Map<*, *> ?: return@mapNotNull null
                val p = HarnessCore.mapStr(fm, "path")
                if (p.isBlank()) return@mapNotNull null
                TurnFileChange(
                    path = p,
                    op = HarnessCore.mapStr(fm, "op", "modify"),
                    adds = HarnessCore.mapInt(fm, "adds", 0),
                    dels = HarnessCore.mapInt(fm, "dels", 0),
                    diffText = HarnessCore.mapStr(fm, "diffText")
                )
            } ?: emptyList()
            val msgSteps = (mm["steps"] as? List<*>)?.mapNotNull { sr ->
                val sm = sr as? Map<*, *> ?: return@mapNotNull null
                ProcessStep(
                    id = HarnessCore.mapStr(sm, "id"),
                    title = HarnessCore.mapStr(sm, "title"),
                    detail = HarnessCore.mapStr(sm, "detail"),
                    toolName = HarnessCore.mapStr(sm, "toolName"),
                    done = HarnessCore.mapBool(sm, "done", true),
                    ok = HarnessCore.mapBool(sm, "ok", true),
                    ts = (sm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    turnId = HarnessCore.mapStr(sm, "turnId")
                )
            } ?: emptyList()
            val rawWave = (mm["audioWaveform"] as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() } ?: emptyList()
            val rawAudioStatus = HarnessCore.mapStr(mm, "audioStatus").let { st ->
                if (st == "transcribing") "need_model" else st
            }
            ChatMessage(
                id = HarnessCore.mapStr(mm, "id"),
                role = HarnessCore.mapStr(mm, "role", "user"),
                content = HarnessCore.mapStr(mm, "content"),
                reasoning = HarnessCore.mapStr(mm, "reasoning"),
                ts = (mm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                fileChanges = fcs,
                steps = msgSteps,
                audioPath = HarnessCore.mapStr(mm, "audioPath"),
                audioDurationSec = HarnessCore.mapInt(mm, "audioDurationSec", 0),
                audioTranscript = HarnessCore.mapStr(mm, "audioTranscript"),
                audioWaveform = rawWave,
                audioStatus = rawAudioStatus,
                checkpointId = HarnessCore.mapStr(mm, "checkpointId"),
                checkpointRolledBack = HarnessCore.mapBool(mm, "checkpointRolledBack", false),
                backendId = HarnessCore.mapStr(mm, "backendId"),
                modelLabel = HarnessCore.mapStr(mm, "modelLabel")
            )
        } ?: emptyList()
        val todos = (m["todos"] as? List<*>)?.mapNotNull { tr ->
            val tm = tr as? Map<*, *> ?: return@mapNotNull null
            SessionTodo(HarnessCore.mapStr(tm, "id"), HarnessCore.mapStr(tm, "text"), HarnessCore.mapStr(tm, "status", "pending"))
        } ?: emptyList()
        val steps = (m["steps"] as? List<*>)?.mapNotNull { sr ->
            val sm = sr as? Map<*, *> ?: return@mapNotNull null
            ProcessStep(
                id = HarnessCore.mapStr(sm, "id"),
                title = HarnessCore.mapStr(sm, "title"),
                detail = HarnessCore.mapStr(sm, "detail"),
                toolName = HarnessCore.mapStr(sm, "toolName"),
                done = HarnessCore.mapBool(sm, "done", true),
                ok = HarnessCore.mapBool(sm, "ok", true),
                ts = (sm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                turnId = HarnessCore.mapStr(sm, "turnId")
            )
        } ?: emptyList()
        val reserves = (m["reserves"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
        val subs = (m["subagents"] as? List<*>)?.mapNotNull { sr ->
            val sm = sr as? Map<*, *> ?: return@mapNotNull null
            val subId = HarnessCore.mapStr(sm, "id")
            if (subId.isBlank()) return@mapNotNull null
            val sSteps = (sm["steps"] as? List<*>)?.mapNotNull { str ->
                val stm = str as? Map<*, *> ?: return@mapNotNull null
                ProcessStep(
                    id = HarnessCore.mapStr(stm, "id"),
                    title = HarnessCore.mapStr(stm, "title"),
                    detail = HarnessCore.mapStr(stm, "detail"),
                    toolName = HarnessCore.mapStr(stm, "toolName"),
                    done = HarnessCore.mapBool(stm, "done", true),
                    ok = HarnessCore.mapBool(stm, "ok", true),
                    ts = (stm["ts"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    turnId = HarnessCore.mapStr(stm, "turnId")
                )
            } ?: emptyList()
            SubagentRecord(
                id = subId,
                role = HarnessCore.mapStr(sm, "role", "Worker"),
                prompt = HarnessCore.mapStr(sm, "prompt"),
                status = HarnessCore.mapStr(sm, "status", "done"),
                output = HarnessCore.mapStr(sm, "output"),
                createdAt = (sm["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                sessionId = HarnessCore.mapStr(sm, "sessionId", sid),
                name = HarnessCore.mapStr(sm, "name"),
                steps = sSteps,
                reasoning = HarnessCore.mapStr(sm, "reasoning"),
                finishedAt = (sm["finishedAt"] as? Number)?.toLong() ?: 0L
            )
        } ?: emptyList()
        val sm = m["stats"] as? Map<*, *>
        val stats = if (sm != null) {
            val pt = HarnessCore.mapInt(sm, "promptTokens", 0)
            val ct = HarnessCore.mapInt(sm, "completionTokens", 0)
            val cache = HarnessCore.mapInt(sm, "cachedTokens", 0)
            SessionStats(
                promptTokens = pt,
                completionTokens = ct,
                cachedTokens = cache,
                totalTokens = HarnessCore.mapInt(sm, "totalTokens", pt + ct),
                ttftMs = (sm["ttftMs"] as? Number)?.toLong() ?: 0L,
                elapsedMs = (sm["elapsedMs"] as? Number)?.toLong() ?: 0L,
                lastPointsDelta = (sm["lastPointsDelta"] as? Number)?.toDouble() ?: 0.0,
                turnsCount = HarnessCore.mapInt(sm, "turnsCount", 0),
                lastCompletionTokens = HarnessCore.mapInt(sm, "lastCompletionTokens", 0),
                lastGenMs = (sm["lastGenMs"] as? Number)?.toLong() ?: 0L,
                totalPromptTokens = HarnessCore.mapInt(sm, "totalPromptTokens", pt),
                totalCachedTokens = HarnessCore.mapInt(sm, "totalCachedTokens", cache),
                lastUsageReported = HarnessCore.mapBool(sm, "lastUsageReported", false),
                subagentTokens = HarnessCore.mapInt(sm, "subagentTokens", 0),
                lastBackendId = HarnessCore.mapStr(sm, "lastBackendId", ""),
                lastModelLabel = HarnessCore.mapStr(sm, "lastModelLabel", ""),
                modelBuckets = (sm["modelBuckets"] as? List<*>)?.mapNotNull { rawB ->
                    val bm = rawB as? Map<*, *> ?: return@mapNotNull null
                    val lbl = HarnessCore.mapStr(bm, "modelLabel", "")
                    if (lbl.isBlank()) return@mapNotNull null
                    ModelUsageBucket(
                        modelLabel = lbl,
                        backendId = HarnessCore.mapStr(bm, "backendId", ""),
                        turnsCount = HarnessCore.mapInt(bm, "turnsCount", 0),
                        promptTokens = HarnessCore.mapInt(bm, "promptTokens", 0),
                        completionTokens = HarnessCore.mapInt(bm, "completionTokens", 0),
                        cachedTokens = HarnessCore.mapInt(bm, "cachedTokens", 0),
                        totalTokens = HarnessCore.mapInt(bm, "totalTokens", 0),
                        lastTtftMs = (bm["lastTtftMs"] as? Number)?.toLong() ?: 0L,
                        lastGenMs = (bm["lastGenMs"] as? Number)?.toLong() ?: 0L,
                        lastCompletionTokens = HarnessCore.mapInt(bm, "lastCompletionTokens", 0),
                        usageReported = HarnessCore.mapBool(bm, "usageReported", false)
                    )
                }.orEmpty()
            )
        } else SessionStats()
        return SessionEntry(
            id = sid,
            title = HarnessCore.mapStr(m, "title", "Session"),
            mode = HarnessCore.mapStr(m, "mode", "local"),
            workspaceId = HarnessCore.mapStr(m, "workspaceId", "default"),
            pinned = HarnessCore.mapBool(m, "pinned"),
            archived = HarnessCore.mapBool(m, "archived"),
            unread = HarnessCore.mapBool(m, "unread"),
            previewPath = HarnessCore.mapStr(m, "previewPath"),
            backendId = HarnessCore.mapStr(m, "backendId", "drawork"),
            backendModelId = HarnessCore.mapStr(m, "backendModelId"),
            updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            messages = msgs,
            steps = steps,
            todos = todos,
            reserves = reserves,
            subagents = subs,
            stats = stats,
            groupState = com.dra.app.harness.GroupContextSynchronizer.fromMap(m["groupState"] as? Map<*, *>)
        )
    }

    private fun serializeSession(s: SessionEntry): Map<String, Any?> = linkedMapOf(
        "id" to s.id,
        "title" to s.title,
        "mode" to s.mode,
        "workspaceId" to s.workspaceId,
        "pinned" to s.pinned,
        "archived" to s.archived,
        "unread" to s.unread,
        "previewPath" to s.previewPath,
        "backendId" to s.backendId,
        "backendModelId" to s.backendModelId,
        "updatedAt" to s.updatedAt,
        "messages" to s.messages.map { m ->
            val base = linkedMapOf<String, Any?>(
                "id" to m.id,
                "role" to m.role,
                "content" to m.content,
                "reasoning" to m.reasoning,
                "ts" to m.ts
            )
            if (m.fileChanges.isNotEmpty()) {
                base["fileChanges"] = m.fileChanges.map { fc ->
                    linkedMapOf(
                        "path" to fc.path,
                        "op" to fc.op,
                        "adds" to fc.adds,
                        "dels" to fc.dels,
                        "diffText" to fc.diffText.take(4000)
                    )
                }
            }
            if (m.steps.isNotEmpty()) {
                base["steps"] = m.steps.takeLast(60).map { st ->
                    linkedMapOf("id" to st.id, "title" to st.title, "detail" to st.detail, "toolName" to st.toolName, "done" to st.done, "ok" to st.ok, "ts" to st.ts, "turnId" to st.turnId)
                }
            }
            if (m.audioPath.isNotBlank()) {
                base["audioPath"] = m.audioPath
                base["audioDurationSec"] = m.audioDurationSec
                if (m.audioTranscript.isNotBlank()) base["audioTranscript"] = m.audioTranscript
                if (m.audioWaveform.isNotEmpty()) base["audioWaveform"] = m.audioWaveform
                if (m.audioStatus.isNotBlank()) base["audioStatus"] = m.audioStatus
            }
            if (m.checkpointId.isNotBlank()) {
                base["checkpointId"] = m.checkpointId
                if (m.checkpointRolledBack) base["checkpointRolledBack"] = true
            }
            if (m.backendId.isNotBlank()) base["backendId"] = m.backendId
            if (m.modelLabel.isNotBlank()) base["modelLabel"] = m.modelLabel
            base
        },
        "steps" to s.steps.takeLast(80).map { st ->
            linkedMapOf("id" to st.id, "title" to st.title, "detail" to st.detail, "toolName" to st.toolName, "done" to st.done, "ok" to st.ok, "ts" to st.ts, "turnId" to st.turnId)
        },
        "todos" to s.todos.map { t ->
            linkedMapOf("id" to t.id, "text" to t.text, "status" to t.status)
        },
        "reserves" to s.reserves,
        "subagents" to s.subagents.takeLast(24).map { sub ->
            linkedMapOf(
                "id" to sub.id,
                "name" to sub.name,
                "role" to sub.role,
                "prompt" to sub.prompt.take(1200),
                "status" to sub.status,
                "output" to sub.output.take(12000),
                "reasoning" to sub.reasoning.take(3000),
                "sessionId" to sub.sessionId,
                "createdAt" to sub.createdAt,
                "finishedAt" to sub.finishedAt,
                "steps" to sub.steps.takeLast(40).map { st ->
                    linkedMapOf("id" to st.id, "title" to st.title, "detail" to st.detail.take(600), "toolName" to st.toolName, "done" to st.done, "ok" to st.ok, "ts" to st.ts, "turnId" to st.turnId)
                }
            )
        },
        "stats" to linkedMapOf(
            "promptTokens" to s.stats.promptTokens,
            "completionTokens" to s.stats.completionTokens,
            "cachedTokens" to s.stats.cachedTokens,
            "totalTokens" to s.stats.totalTokens,
            "ttftMs" to s.stats.ttftMs,
            "elapsedMs" to s.stats.elapsedMs,
            "lastPointsDelta" to s.stats.lastPointsDelta,
            "turnsCount" to s.stats.turnsCount,
            "lastCompletionTokens" to s.stats.lastCompletionTokens,
            "lastGenMs" to s.stats.lastGenMs,
            "totalPromptTokens" to s.stats.totalPromptTokens,
            "totalCachedTokens" to s.stats.totalCachedTokens,
            "lastUsageReported" to s.stats.lastUsageReported,
            "subagentTokens" to s.stats.subagentTokens,
            "lastBackendId" to s.stats.lastBackendId,
            "lastModelLabel" to s.stats.lastModelLabel,
            "modelBuckets" to s.stats.modelBuckets.map { b ->
                linkedMapOf(
                    "modelLabel" to b.modelLabel,
                    "backendId" to b.backendId,
                    "turnsCount" to b.turnsCount,
                    "promptTokens" to b.promptTokens,
                    "completionTokens" to b.completionTokens,
                    "cachedTokens" to b.cachedTokens,
                    "totalTokens" to b.totalTokens,
                    "lastTtftMs" to b.lastTtftMs,
                    "lastGenMs" to b.lastGenMs,
                    "lastCompletionTokens" to b.lastCompletionTokens,
                    "usageReported" to b.usageReported
                )
            }
        ),
        "groupState" to s.groupState?.let { com.dra.app.harness.GroupContextSynchronizer.toMap(it) }
    )

    private fun scheduleAsyncFlushLocked(): Boolean {
        if (debounceMs <= 0L) return true
        pendingFlush?.cancel(false)
        pendingFlush = ioExec.schedule({ flushNow() }, debounceMs, TimeUnit.MILLISECONDS)
        return false
    }

    /** Immediately writes all pending dirty session files to disk (safe to call on app backgrounding). */
    fun flushNow() {
        val dirtySnap: List<String>
        val deleteSnap: List<String>
        val writeIdx: Boolean
        synchronized(lock) {
            pendingFlush?.cancel(false)
            pendingFlush = null
            if (dirtyIds.isEmpty() && deletedIds.isEmpty() && !indexDirty) return
            dirtySnap = dirtyIds.toList()
            deleteSnap = deletedIds.toList()
            writeIdx = indexDirty
            dirtyIds.clear()
            deletedIds.clear()
            indexDirty = false
        }
        // Serialize disk writes with ioLock outside memory lock so UI reads never stall and files never corrupt.
        // Always re-fetch the freshest live SessionEntry inside ioLock so a slower thread can never overwrite newer edits.
        synchronized(ioLock) {
            for (sid in dirtySnap) {
                val latest = synchronized(lock) {
                    if (sid in deletedIds) null else list.firstOrNull { it.id == sid }
                }
                if (latest != null) {
                    runCatching { atomicWrite(safeFileFor(latest.id), encodeForDisk(JsonCodec.write(serializeSession(latest)))) }
                }
            }
            for (delId in deleteSnap) {
                val stillGone = synchronized(lock) { list.none { it.id == delId } }
                if (stillGone) {
                    runCatching { safeFileFor(delId).delete() }
                }
            }
            if (writeIdx) {
                val latestOrder = synchronized(lock) { list.map { it.id } }
                runCatching { atomicWrite(indexFile, JsonCodec.write(latestOrder)) }
            }
        }
    }

    fun all(includeArchived: Boolean = false, workspaceId: String? = null): List<SessionEntry> = synchronized(lock) {
        list.filter { (includeArchived || !it.archived) && (workspaceId.isNullOrBlank() || it.workspaceId == workspaceId) }
            .sortedWith(compareByDescending<SessionEntry> { it.pinned }.thenByDescending { it.updatedAt })
    }

    fun get(id: String): SessionEntry? = synchronized(lock) { list.firstOrNull { it.id == id } }

    private val idSeq = java.util.concurrent.atomic.AtomicInteger(0)

    private fun nextSessionId(): String =
        "sess_${System.currentTimeMillis().toString(36)}_${idSeq.incrementAndGet().toString(36)}"

    fun create(title: String = "New Session", mode: String = "local", workspaceId: String = "default"): SessionEntry {
        var flushSync = false
        val s = synchronized(lock) {
            val created = SessionEntry(nextSessionId(), title, mode, workspaceId = workspaceId.ifBlank { "default" })
            list.add(0, created)
            deletedIds.remove(created.id)
            dirtyIds.add(created.id)
            indexDirty = true
            flushSync = scheduleAsyncFlushLocked()
            created
        }
        if (flushSync) flushNow()
        return s
    }

    /** Upserts a synced Desktop/remote session without clobbering existing messages unless explicitly provided. */
    fun upsertExternal(entry: SessionEntry): SessionEntry {
        var flushSync = false
        synchronized(lock) {
            val idx = list.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                list[idx] = entry
            } else {
                list.add(0, entry)
                indexDirty = true
            }
            deletedIds.remove(entry.id)
            dirtyIds.add(entry.id)
            flushSync = scheduleAsyncFlushLocked()
        }
        if (flushSync) flushNow()
        return entry
    }

    fun update(id: String, transform: (SessionEntry) -> SessionEntry): SessionEntry? {
        var flushSync = false
        val updated = synchronized(lock) {
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return null
            val next = transform(list[idx]).copy(updatedAt = System.currentTimeMillis())
            list[idx] = next
            dirtyIds.add(id)
            flushSync = scheduleAsyncFlushLocked()
            next
        }
        if (flushSync) flushNow()
        return updated
    }

    fun fork(id: String, newTitleSuffix: String = " (Fork)"): SessionEntry? {
        var flushSync = false
        val copy = synchronized(lock) {
            val src = list.firstOrNull { it.id == id } ?: return null
            val forked = src.copy(
                id = nextSessionId(),
                title = src.title.take(36) + newTitleSuffix,
                pinned = false,
                archived = false,
                updatedAt = System.currentTimeMillis()
            )
            list.add(0, forked)
            dirtyIds.add(forked.id)
            indexDirty = true
            flushSync = scheduleAsyncFlushLocked()
            forked
        }
        if (flushSync) flushNow()
        return copy
    }

    fun deleteIds(ids: Set<String>) {
        synchronized(lock) {
            list.removeAll { it.id in ids }
            ids.forEach { id ->
                dirtyIds.remove(id)
                deletedIds.add(id)
                runCatching {
                    val sf = safeFileFor(id)
                    if (sf.isFile) sf.delete()
                    val bak = File(sf.parentFile, "${sf.name}.bak")
                    if (bak.isFile) bak.delete()
                }
            }
            if (list.isEmpty()) {
                val w = SessionEntry("sess_welcome", "New Local Session")
                list.add(w)
                deletedIds.remove(w.id)
                dirtyIds.add(w.id)
            }
            indexDirty = true
        }
        flushNow()
    }

    fun wipeAll() {
        synchronized(lock) {
            list.forEach { deletedIds.add(it.id) }
            dirtyIds.clear()
            list.clear()
            runCatching {
                sessionsDir.listFiles()?.forEach { f ->
                    if (f.isFile && (f.name.startsWith("s_") || f.name.endsWith(".bak") || f.name.contains(".corrupt."))) {
                        f.delete()
                    }
                }
                if (legacyFile.isFile) legacyFile.delete()
                File(sessionsDir, "${legacyFile.name}.bak").takeIf { it.isFile }?.delete()
            }
            val w = SessionEntry("sess_welcome", "New Local Session")
            list.add(w)
            deletedIds.remove(w.id)
            dirtyIds.add(w.id)
            indexDirty = true
        }
        flushNow()
    }
}
