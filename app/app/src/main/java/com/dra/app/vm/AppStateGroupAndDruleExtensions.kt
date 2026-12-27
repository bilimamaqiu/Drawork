package com.dra.app.vm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionEntry
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

const val DRULE_ATTACH_TARGET = "__drule__"

// ── Group Chat ViewModel Orchestration ────────────────────────────────────

fun AppState.openGroupOrSession(session: SessionEntry) {
    if (session.mode == "group") {
        rememberLastSession(session.id, syncWorkspace = true)
        drawerOpen = false
        navigate(Route.GroupChat(session.id))
    } else {
        openSession(session.id)
    }
}

fun AppState.availableGroupBackendIds(): List<String> = listOf("codex", "dsh", "agy", "drawork", "drule")

fun AppState.defaultModelIdForGroupBackend(backendId: String): String = when (backendId) {
    "codex" -> backendStates[OfficialBackendId.CODEX]?.selectedModelId?.ifBlank { app.backends.stateOf(OfficialBackendId.CODEX).selectedModelId }.orEmpty()
    "dsh" -> backendStates[OfficialBackendId.DSH]?.selectedModelId?.ifBlank { app.backends.stateOf(OfficialBackendId.DSH).selectedModelId }.orEmpty()
    "agy" -> backendStates[OfficialBackendId.ANTIGRAVITY]?.selectedModelId?.ifBlank { app.backends.stateOf(OfficialBackendId.ANTIGRAVITY).selectedModelId }.orEmpty()
    "drule" -> druleState.config.patrolModelId.ifBlank { activeModelId }
    else -> activeModelId
}

fun AppState.createGroupSession(
    title: String,
    memberIds: List<String>,
    writerId: String,
    mode: GroupMode = GroupMode.PARALLEL,
    druleAuthorized: Boolean = false,
    openNow: Boolean = true
): SessionEntry {
    val cleanMembers = memberIds.distinct().ifEmpty { listOf("codex", "dsh") }
    val effMembers = if (druleAuthorized && "drule" !in cleanMembers) cleanMembers + "drule" else cleanMembers
    val effWriter = writerId.takeIf { it in effMembers && it != "drule" }
        ?: effMembers.firstOrNull { it != "drule" }
        ?: effMembers.first()
    val gState = GroupChatState(
        mode = mode,
        maxRelayRounds = 2,
        sandboxMode = sandboxMode.wireId,
        writerBackendId = effWriter,
        druleBridgeAuthorized = druleAuthorized || "drule" in effMembers,
        nextSeq = 1,
        ledger = emptyList(),
        members = effMembers.map { bid ->
            GroupMemberSlot(
                backendId = bid,
                modelId = defaultModelIdForGroupBackend(bid),
                role = if (bid == effWriter) GroupMemberRole.WRITER else GroupMemberRole.REVIEWER,
                accessTier = "", // inherit group sandboxMode so everyone can be changed cleanly
                lastDeliveredSeq = 0,
                warmState = initialWarmStateForBackend(bid)
            )
        }
    )
    val label = title.trim().ifBlank { if (isZh()) "多模型评审群" else "Model Group" }
    val created = app.sessions.create(title = label, mode = "group", workspaceId = activeWorkspace.id)
    val updated = app.sessions.update(created.id) { cur -> cur.copy(groupState = gState) } ?: created.copy(groupState = gState)
    refreshSessions()
    if (openNow) {
        rememberLastSession(updated.id, syncWorkspace = true)
        drawerOpen = false
        navigate(Route.GroupChat(updated.id))
        prewarmGroupMembers(updated.id)
    }
    return updated
}

fun AppState.upgradeSessionToGroup(
    sourceSessionId: String,
    memberIds: List<String>,
    writerId: String,
    druleAuthorized: Boolean = false
): SessionEntry? {
    val src = app.sessions.get(sourceSessionId) ?: return null
    val legacyPairs = src.messages.map { m ->
        val spk = if (m.role == "user") "user" else m.backendId.ifBlank { src.backendId.ifBlank { "drawork" } }
        spk to m.content
    }
    val finalIds = if (druleAuthorized && "drule" !in memberIds) memberIds + "drule" else memberIds
    val seeded = GroupContextSynchronizer.seedFromLegacyMessages(
        existingMessages = legacyPairs,
        memberIds = finalIds,
        writerId = writerId,
        modelLookup = { bid -> defaultModelIdForGroupBackend(bid) }
    ).copy(
        sandboxMode = sandboxMode.wireId,
        druleBridgeAuthorized = druleAuthorized || "drule" in finalIds
    )
    val seededMembers = seeded.members.map { it.copy(warmState = initialWarmStateForBackend(it.backendId)) }
    val gTitle = if (src.title.startsWith("群") || src.title.contains("Group", true)) src.title else "${src.title.take(18)} · ${if (isZh()) "群聊" else "Group"}"
    val updated = app.sessions.update(sourceSessionId) { cur ->
        cur.copy(title = gTitle, mode = "group", groupState = seeded.copy(members = seededMembers))
    } ?: return null
    refreshSessions()
    navigate(Route.GroupChat(updated.id))
    prewarmGroupMembers(updated.id)
    showToast(if (isZh()) "已升级为群聊，历史消息已写入共享账本 #1–#${seeded.ledger.size}" else "Upgraded to group chat with #1–#${seeded.ledger.size} synced")
    return updated
}

fun AppState.updateGroupConfig(
    sessionId: String,
    title: String? = null,
    mode: GroupMode? = null,
    sandboxTier: String? = null,
    writerId: String? = null,
    memberIds: List<String>? = null,
    druleAuthorized: Boolean? = null
) {
    app.sessions.update(sessionId) { cur ->
        val gs = cur.groupState ?: return@update cur
        val requestedIds = (memberIds ?: gs.members.map { it.backendId }).distinct()
        val nextAuth = druleAuthorized ?: (gs.druleBridgeAuthorized || "drule" in requestedIds)
        val nextMemberIds = requestedIds.let { ids ->
            val withDrule = if (nextAuth && "drule" !in ids && memberIds == null) ids + "drule" else ids
            val filtered = if (druleAuthorized == false) withDrule.filter { it != "drule" } else withDrule
            filtered.ifEmpty { listOf("drawork") }
        }
        val nextWriter = (writerId ?: gs.writerBackendId).takeIf { it in nextMemberIds && it != "drule" }
            ?: nextMemberIds.firstOrNull { it != "drule" }
            ?: nextMemberIds.first()
        val oldMap = gs.members.associateBy { it.backendId }
        val nextMembers = nextMemberIds.map { bid ->
            val prev = oldMap[bid]
            if (prev != null) {
                prev.copy(role = if (bid == nextWriter) GroupMemberRole.WRITER else GroupMemberRole.REVIEWER)
            } else {
                GroupMemberSlot(
                    backendId = bid,
                    modelId = defaultModelIdForGroupBackend(bid),
                    role = if (bid == nextWriter) GroupMemberRole.WRITER else GroupMemberRole.REVIEWER,
                    accessTier = "",
                    lastDeliveredSeq = 0, // Must replay full shared timeline before first turn!
                    warmState = initialWarmStateForBackend(bid)
                )
            }
        }
        val nextSandbox = sandboxTier?.takeIf { it == "read_only" || it == "workspace_write" || it == "full_access" } ?: gs.sandboxMode
        cur.copy(
            title = title?.trim()?.takeIf(String::isNotBlank) ?: cur.title,
            groupState = gs.copy(
                mode = mode ?: gs.mode,
                sandboxMode = nextSandbox,
                writerBackendId = nextWriter,
                druleBridgeAuthorized = nextAuth || "drule" in nextMemberIds,
                members = nextMembers
            )
        )
    }
    refreshSessions()
}

fun AppState.addGroupMember(sessionId: String, backendId: String) {
    val gs = app.sessions.get(sessionId)?.groupState ?: return
    val ids = (gs.members.map { it.backendId } + backendId).distinct()
    val druleAuth = if (backendId == "drule") true else gs.druleBridgeAuthorized
    updateGroupConfig(sessionId, memberIds = ids, druleAuthorized = druleAuth)
    prewarmGroupMembers(sessionId)
    val label = GroupMemberSlot(backendId).displayName(isZh())
    showToast(if (isZh()) "已加入 $label（下次发言自动同步完整上下文）" else "Added $label (will sync full context)")
}

fun AppState.removeGroupMember(sessionId: String, backendId: String) {
    val gs = app.sessions.get(sessionId)?.groupState ?: return
    if (gs.members.size <= 1) {
        showToast(if (isZh()) "群聊至少保留 1 位成员" else "Keep at least 1 member")
        return
    }
    val ids = gs.members.map { it.backendId }.filterNot { it == backendId }
    val druleAuth = if (backendId == "drule") false else gs.druleBridgeAuthorized
    updateGroupConfig(sessionId, memberIds = ids, druleAuthorized = druleAuth)
    val label = GroupMemberSlot(backendId).displayName(isZh())
    showToast(if (isZh()) "已移出 $label" else "Removed $label")
}

fun AppState.setGroupSandboxMode(sessionId: String, mode: SandboxMode) {
    updateGroupConfig(sessionId, sandboxTier = mode.wireId)
    val lbl = if (isZh()) mode.labelZh else mode.labelEn
    showToast(if (isZh()) "群权限已设为：$lbl" else "Group access set to: $lbl")
}

fun AppState.setGroupMemberAccessTier(sessionId: String, backendId: String, tier: String) {
    val clean = tier.takeIf { it == "read_only" || it == "workspace_write" || it == "full_access" }.orEmpty()
    app.sessions.update(sessionId) { cur ->
        val gs = cur.groupState ?: return@update cur
        cur.copy(
            groupState = gs.copy(
                members = gs.members.map { m ->
                    if (m.backendId == backendId) m.copy(accessTier = clean) else m
                }
            )
        )
    }
    refreshSessions()
}

fun AppState.setGroupMemberModel(sessionId: String, backendId: String, modelId: String) {
    val clean = modelId.trim()
    app.sessions.update(sessionId) { cur ->
        val gs = cur.groupState ?: return@update cur
        cur.copy(
            groupState = gs.copy(
                members = gs.members.map { m ->
                    if (m.backendId == backendId) m.copy(modelId = clean) else m
                }
            )
        )
    }
    refreshSessions()
    if (backendId == "drule") {
        updateDruleConfig { it.copy(patrolModelId = clean) }
    }
    val lbl = if (backendId == "drule") druleState.config.assistantName else GroupMemberSlot(backendId).displayName(isZh())
    showToast(if (isZh()) "$lbl 模型已切换为 $clean" else "$lbl model set to $clean")
}

/** Returns real discovered (modelId, displayLabel) pairs for a backend without changing global defaults. */
fun AppState.availableModelsForBackend(backendId: String): List<Pair<String, String>> = when (backendId) {
    "drawork" -> app.byok.listProviders()
        .filter { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
        .flatMap { p -> p.models.map { m -> m to "${p.displayName} · $m" } }
        .distinctBy { it.first }
    "drule" -> {
        val (prefB, _) = resolveDruleBackendTarget()
        if (prefB.isNotBlank()) availableModelsForBackend(prefB) else emptyList()
    }
    else -> {
        val oid = OfficialBackendId.fromWireId(backendId)
        val st = backendStates[oid] ?: app.backends.stateOf(oid)
        st.models.map { it.id to it.displayName.ifBlank { it.id } }.distinctBy { it.first }
    }
}

fun AppState.updateGroupMemory(sessionId: String, memoryText: String) {
    app.sessions.update(sessionId) { cur ->
        val gs = cur.groupState ?: return@update cur
        cur.copy(groupState = gs.copy(groupMemory = memoryText.trim().take(4000)))
    }
    refreshSessions()
    showToast(if (isZh()) "已更新群共享记忆" else "Updated shared group memory")
}

fun AppState.clearGroupMemory(sessionId: String) {
    app.sessions.update(sessionId) { cur ->
        val gs = cur.groupState ?: return@update cur
        cur.copy(groupState = gs.copy(groupMemory = ""))
    }
    refreshSessions()
    showToast(if (isZh()) "已清空群共享记忆" else "Cleared shared group memory")
}

private fun AppState.initialWarmStateForBackend(backendId: String): GroupWarmState = when (backendId) {
    "drule" -> GroupWarmState.READY
    "drawork" -> if (activeByokProvider() != null) GroupWarmState.READY else GroupWarmState.NOT_SIGNED_IN
    else -> {
        val bid = OfficialBackendId.fromWireId(backendId)
        val st = backendStates[bid] ?: app.backends.stateOf(bid)
        when {
            !st.signedIn -> GroupWarmState.NOT_SIGNED_IN
            app.backends.warmPool.isWarmReady(bid) -> GroupWarmState.READY
            else -> GroupWarmState.SLEEPING
        }
    }
}

fun AppState.prewarmGroupMembers(sessionId: String) {
    val gs = app.sessions.get(sessionId)?.groupState ?: return
    gs.members.forEach { m ->
        if (m.backendId != "drule" && m.backendId != "drawork") {
            val bid = OfficialBackendId.fromWireId(m.backendId)
            val ext = backendStates[bid] ?: app.backends.stateOf(bid)
            if (ext.signedIn && !app.backends.warmPool.isWarmReady(bid)) {
                updateGroupMemberWarmState(sessionId, m.backendId, GroupWarmState.WARMING)
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        app.backends.warmPool.prewarm(
                            backendId = bid,
                            modelId = m.modelId.ifBlank { ext.selectedModelId },
                            effortLevel = effortLevel,
                            sandboxMode = SandboxMode.fromRaw(gs.effectiveAccessTier(m)),
                            wsDir = app.backends.activeWorkspaceDir()
                        )
                    }
                    val ready = app.backends.warmPool.isWarmReady(bid)
                    withContext(Dispatchers.Main) {
                        updateGroupMemberWarmState(sessionId, m.backendId, if (ready) GroupWarmState.READY else GroupWarmState.SLEEPING)
                    }
                }
            }
        }
    }
}

private fun AppState.updateGroupMemberWarmState(sessionId: String, backendId: String, warm: GroupWarmState) {
    app.sessions.update(sessionId) { cur ->
        val gs = cur.groupState ?: return@update cur
        cur.copy(groupState = gs.copy(members = gs.members.map { m -> if (m.backendId == backendId) m.copy(warmState = warm) else m }))
    }
    refreshSessions()
}

fun AppState.wakeGroupMember(sessionId: String, backendId: String) {
    groupWakingMember[sessionId] = backendId
    updateGroupMemberWarmState(sessionId, backendId, GroupWarmState.WARMING)
    scope.launch(Dispatchers.IO) {
        if (backendId != "drawork" && backendId != "drule") {
            val bid = OfficialBackendId.fromWireId(backendId)
            val ext = app.backends.stateOf(bid)
            if (ext.signedIn) {
                runCatching {
                    app.backends.warmPool.prewarm(
                        backendId = bid,
                        modelId = ext.selectedModelId,
                        effortLevel = effortLevel,
                        sandboxMode = sandboxMode,
                        wsDir = app.backends.activeWorkspaceDir()
                    )
                }
            }
        }
        delay(550L)
        withContext(Dispatchers.Main) {
            app.sessions.update(sessionId) { cur ->
                val gs = cur.groupState ?: return@update cur
                val targetWarm = initialWarmStateForBackend(backendId).let { if (it == GroupWarmState.SLEEPING) GroupWarmState.READY else it }
                val bumped = gs.members.map { m ->
                    if (m.backendId == backendId) m.copy(warmState = targetWarm, lastActiveAt = System.currentTimeMillis()) else m
                }
                val lru = GroupContextSynchronizer.applyLruSleep(bumped, maxActiveWarm = 2, protectedBackendIds = setOf(backendId))
                cur.copy(groupState = gs.copy(members = lru))
            }
            refreshSessions()
            val gs = app.sessions.get(sessionId)?.groupState
            val targetSeq = gs?.latestCommittedSeq() ?: 0
            val memberSeq = gs?.member(backendId)?.lastDeliveredSeq ?: 0
            showToast(
                if (isZh()) "已唤醒 $backendId（将在下次发言补齐 #${memberSeq + 1}–#$targetSeq）"
                else "Woke $backendId (will replay #${memberSeq + 1}–#$targetSeq)"
            )
            delay(1000L)
            if (groupWakingMember[sessionId] == backendId) groupWakingMember.remove(sessionId)
        }
    }
}

fun AppState.pauseGroupRelay(sessionId: String) {
    groupRelayCancelFlags[sessionId]?.set(true)
    groupRelayActive[sessionId] = false
    showToast(if (isZh()) "已暂停接力讨论" else "Relay paused")
}

private fun AppState.buildAttachmentContextSuffix(attachments: List<String>): String {
    if (attachments.isEmpty()) return ""
    return buildString {
        appendLine("\n[Attached files / images in workspace]")
        attachments.forEach { raw ->
            val f = runCatching { File(app.workspaces.activeDir(), raw) }.getOrNull()
            val sizeNote = if (f != null && f.isFile) " (${f.length()} bytes)" else ""
            appendLine("- $raw$sizeNote")
        }
    }
}

private fun AppState.snapshotWorkspaceFileMap(wsId: String): Map<String, Pair<Long, Long>> = runCatching {
    val root = app.workspaces.dirForWorkspace(wsId)
    if (!root.isDirectory) return emptyMap()
    val out = HashMap<String, Pair<Long, Long>>()
    root.walkTopDown()
        .maxDepth(4)
        .filter { f ->
            f.isFile &&
                !f.path.contains("${File.separator}.git${File.separator}") &&
                !f.path.contains("${File.separator}.dra_") &&
                !f.path.contains("${File.separator}node_modules${File.separator}")
        }
        .take(400)
        .forEach { f ->
            val rel = f.relativeTo(root).path.replace('\\', '/')
            out[rel] = f.length() to f.lastModified()
        }
    out
}.getOrDefault(emptyMap())

private fun AppState.diffWorkspaceSnapshots(
    before: Map<String, Pair<Long, Long>>,
    after: Map<String, Pair<Long, Long>>
): List<TurnFileChange> {
    val out = ArrayList<TurnFileChange>()
    for ((rel, meta) in after) {
        val prev = before[rel]
        if (prev == null) {
            out.add(TurnFileChange(path = rel, op = "create", adds = 0, dels = 0))
        } else if (prev.first != meta.first || prev.second != meta.second) {
            out.add(TurnFileChange(path = rel, op = "modify", adds = 0, dels = 0))
        }
    }
    return out.take(20)
}

/** Extracts workspace file paths explicitly mentioned in a reply when a tool/CLI wrote or linked them. */
internal fun AppState.extractMentionedWorkspaceFiles(wsId: String, replyText: String): List<TurnFileChange> {
    if (replyText.isBlank()) return emptyList()
    val root = runCatching { app.workspaces.dirForWorkspace(wsId) }.getOrNull() ?: return emptyList()
    if (!root.isDirectory) return emptyList()
    val rx = Regex("""(?:workspace/|/workspace/)?([A-Za-z0-9_\u4e00-\u9fa5./-]+\.(?:html|htm|svg|md|txt|pdf|docx|xlsx|csv|json|py|js|ts|kt|png|jpg|jpeg|webp|zip|mp4))""")
    val seen = LinkedHashSet<String>()
    val out = ArrayList<TurnFileChange>()
    for (m in rx.findAll(replyText)) {
        val candidate = m.groupValues[1].trimStart('/', '.')
        if (candidate.isBlank() || candidate in seen) continue
        val f = File(root, candidate)
        if (f.isFile && !candidate.startsWith(".dra_")) {
            seen.add(candidate)
            out.add(TurnFileChange(path = candidate, op = "modify"))
        }
        if (out.size >= 8) break
    }
    return out
}

fun AppState.sendGroupMessage(
    sessionId: String,
    rawText: String,
    explicitTargetIds: List<String> = emptyList()
) {
    val attachments = takePendingAttachments(sessionId)
    val text = rawText.trim()
    if (text.isBlank() && attachments.isEmpty()) return
    val runningNow = groupRunningMembers[sessionId].orEmpty()
    if (runningNow.isNotEmpty()) {
        showToast(if (isZh()) "当前群聊仍有成员正在回复中…" else "Members are still responding…")
        return
    }

    val sessInit = app.sessions.get(sessionId) ?: return
    val gs0 = sessInit.groupState ?: return
    val displayText = if (text.isNotBlank()) text else if (isZh()) "请查看我上传的附件并协同处理。" else "Please inspect the attached files."
    val targets = GroupContextSynchronizer.resolveTargets(gs0, displayText, explicitTargetIds)
    if (targets.isEmpty()) {
        showToast(if (isZh()) "请先选择或 @ 至少一位成员" else "Select or @mention at least one member")
        return
    }

    val (gsWithUser, userEntry) = GroupContextSynchronizer.appendEntry(
        state = gs0,
        speakerId = "user",
        speakerLabel = if (isZh()) "我" else "You",
        content = displayText,
        attachments = attachments,
        status = "ok"
    )
    val snapshotSeq = userEntry.seq
    app.sessions.update(sessionId) { cur ->
        cur.copy(
            groupState = gsWithUser,
            messages = cur.messages + ChatMessage(id = userEntry.id, role = "user", content = displayText)
        )
    }
    refreshSessions()

    val cancelFlag = AtomicBoolean(false)
    groupRelayCancelFlags[sessionId] = cancelFlag

    scope.launch {
        runGroupWave(sessionId, targets, displayText, attachments, snapshotSeq, roundIndex = 0, cancelFlag = cancelFlag)

        // Relay critique rounds (max 2 rounds, strictly collapsible, human Pause button respected!)
        val afterPrimary = app.sessions.get(sessionId)?.groupState ?: return@launch
        if (afterPrimary.mode == GroupMode.RELAY && targets.size >= 2 && !cancelFlag.get()) {
            groupRelayActive[sessionId] = true
            try {
                for (round in 1..afterPrimary.maxRelayRounds.coerceIn(1, 2)) {
                    if (cancelFlag.get()) break
                    val curGs = app.sessions.get(sessionId)?.groupState ?: break
                    val rSnap = curGs.latestCommittedSeq()
                    val critiquePrompt = if (isZh()) {
                        "请阅读上面所有成员的最新 #seq 发言，补充遗漏边界、指出冲突或给出简洁收敛结论（不要复述已有内容）。"
                    } else {
                        "Review the latest peer #seq entries above. Add missing edge cases, flag conflicts, or converge concisely without repeating."
                    }
                    runGroupWave(sessionId, targets, critiquePrompt, emptyList(), rSnap, roundIndex = round, cancelFlag = cancelFlag)
                }
            } finally {
                groupRelayActive[sessionId] = false
            }
        }

        // Unified automatic shared-memory consolidation after every wave
        consolidateGroupMemoryAfterWave(sessionId, fromSeq = snapshotSeq)
    }
}

private suspend fun AppState.consolidateGroupMemoryAfterWave(sessionId: String, fromSeq: Int) {
    val sess = app.sessions.get(sessionId) ?: return
    val gs = sess.groupState ?: return
    val fresh = gs.ledger.filter { it.status == "ok" && it.seq >= fromSeq }
    if (fresh.isEmpty()) return
    withContext(Dispatchers.IO) {
        var nextMem = gs.groupMemory
        fresh.forEach { e ->
            val summaryLine = "[#${e.seq} ${e.speakerLabel}] ${e.content.replace('\n', ' ').trim().take(160)}"
            val filesNote = if (e.fileChanges.isNotEmpty()) " (files: ${e.fileChanges.joinToString(",") { it.path }})" else ""
            nextMem = GroupContextSynchronizer.appendMemoryBullet(nextMem, summaryLine + filesNote)
        }
        app.sessions.update(sessionId) { cur ->
            val cgs = cur.groupState ?: return@update cur
            cur.copy(groupState = cgs.copy(groupMemory = nextMem))
        }
    }
    refreshSessions()
}

private suspend fun AppState.runGroupWave(
    sessionId: String,
    targets: List<String>,
    userPrompt: String,
    attachments: List<String>,
    snapshotSeq: Int,
    roundIndex: Int,
    cancelFlag: AtomicBoolean
) {
    val sess = app.sessions.get(sessionId) ?: return
    val gsSnapshot = sess.groupState ?: return
    val wsId = sess.workspaceId.ifBlank { activeWorkspace.id }
    val writeMutex = groupWriteLocks.getOrPut(sessionId) { Mutex() }

    groupRunningMembers[sessionId] = targets.toSet()
    targets.forEach { bid ->
        groupStreaming["$sessionId:$bid"] = ""
        groupStreamingReasoning["$sessionId:$bid"] = ""
    }

    try {
        coroutineScope {
            targets.map { backendId ->
                async(Dispatchers.IO) {
                    val member = gsSnapshot.member(backendId) ?: return@async
                    val slotKey = member.slotKey(sessionId)
                    val startedAt = System.currentTimeMillis()
                    val firstTokAt = AtomicLong(0L)
                    val streamLock = Any()
                    val streamBuf = StringBuilder()
                    val reasonBuf = StringBuilder()
                    val lastTextPushMs = AtomicLong(0L)
                    val lastReasonPushMs = AtomicLong(0L)

                    fun emitLiveText(delta: String, force: Boolean = false) {
                        if (delta.isEmpty()) return
                        val now = System.currentTimeMillis()
                        val isFirst = firstTokAt.compareAndSet(0L, now)
                        val snapTxt = synchronized(streamLock) {
                            streamBuf.append(delta)
                            streamBuf.toString()
                        }
                        val prev = lastTextPushMs.get()
                        if (force || isFirst || (now - prev) >= 36L) {
                            lastTextPushMs.set(now)
                            scope.launch(Dispatchers.Main.immediate) {
                                if (backendId in groupRunningMembers[sessionId].orEmpty()) {
                                    groupStreaming[slotKey] = snapTxt
                                }
                            }
                        }
                    }

                    fun emitLiveReason(delta: String) {
                        if (delta.isEmpty()) return
                        val now = System.currentTimeMillis()
                        val snapRsn = synchronized(streamLock) {
                            reasonBuf.append(delta)
                            reasonBuf.toString()
                        }
                        val prev = lastReasonPushMs.get()
                        if (prev == 0L || (now - prev) >= 60L) {
                            lastReasonPushMs.set(now)
                            scope.launch(Dispatchers.Main.immediate) {
                                if (backendId in groupRunningMembers[sessionId].orEmpty()) {
                                    groupStreamingReasoning[slotKey] = snapRsn
                                }
                            }
                        }
                    }

                    if (member.isCircuitOpen) {
                        val msg = if (isZh()) "熔断保护中（请稍后重试，不影响其他成员）" else "Circuit breaker open (retry shortly)"
                        commitGroupMemberResult(sessionId, member, snapshotSeq, roundIndex, "", "", 0L, 0L, 0, false, false, msg, emptyList(), "")
                        return@async
                    }

                    val effectiveTier = gsSnapshot.effectiveAccessTier(member)
                    val isWritable = effectiveTier != SandboxMode.READ_ONLY.wireId && backendId != "drule"
                    val forceReplay = member.lastDeliveredSeq <= 0 || member.warmState == GroupWarmState.SLEEPING
                    val promptBase = GroupContextSynchronizer.buildDeltaPrompt(
                        state = gsSnapshot,
                        member = member,
                        currentUserPrompt = userPrompt,
                        snapshotSeq = snapshotSeq,
                        groupTitle = sess.title,
                        forceFullReplay = forceReplay,
                        roundIndex = roundIndex
                    ) + buildAttachmentContextSuffix(attachments)

                    suspend fun executeMember(): Result<Triple<String, String, Triple<Long, Int, Boolean>>> {
                        return runCatching {
                            when (backendId) {
                                "drule" -> {
                                    val (dBackend, dModel) = resolveDruleBackendTarget()
                                    if (dBackend.isBlank()) {
                                        throw IllegalStateException(if (isZh()) "Drule 尚未绑定可用模型，请先在设置连接 AI" else "Drule has no connected model yet")
                                    }
                                    val druleCtx = buildDruleConnectedContext(isZh())
                                    val dPrompt = """
You are ${druleState.config.assistantName}, Drawork's personal assistant participating actively in this group chat.
Bring relevant context from the user's personal memory, notification inbox, calendar, and other sessions below, AND stay strictly aligned with every #seq in the group timeline.
Be concise, proactive, and useful — never dump raw templates.

[Drule Connected Context]
$druleCtx

$promptBase
""".trim()
                                    if (dBackend == "drawork") {
                                        val prov = activeByokProvider() ?: throw IllegalStateException(if (isZh()) "未配置 API Key" else "No API Key")
                                        val effModel = dModel.ifBlank { prov.models.firstOrNull().orEmpty() }
                                        val url = ByokStore.normBase(prov.baseUrl) + when (prov.apiProtocol) {
                                            "anthropic-messages", "openai-responses" -> ""
                                            else -> "/chat/completions"
                                        }
                                        val cfg = prov.configFor(effModel)
                                        val r = app.gateway.streamChat(
                                            endpointUrl = url,
                                            bearerOrKey = prov.apiKey,
                                            protocol = prov.apiProtocol,
                                            modelId = effModel,
                                            messages = listOf(mapOf("role" to "user", "content" to dPrompt)),
                                            tools = emptyList(),
                                            effort = effortLevel,
                                            maxTokens = 1024,
                                            deviceId = "open",
                                            onTextDelta = { d -> emitLiveText(d) },
                                            onReasoningDelta = { r -> emitLiveReason(r) },
                                            fallbackUrl = "",
                                            reasoningEffortMap = if (cfg.reasoningOn) cfg.reasoningEfforts else emptyMap(),
                                            cancelKey = slotKey
                                        )
                                        if (r.error.isNotBlank() && r.content.isBlank()) throw IllegalStateException(r.error)
                                        Triple(r.content, r.reasoning, Triple(0L, r.usage.completionTokens, r.usage.completionTokens > 0))
                                    } else {
                                        val oid = OfficialBackendId.fromWireId(dBackend)
                                        val ext = app.backends.stateOf(oid)
                                        val effModel = dModel.ifBlank { ext.selectedModelId }
                                        val res = app.backends.runTurn(
                                            backendId = oid,
                                            modelId = effModel,
                                            prompt = dPrompt,
                                            conversationBridge = "",
                                            accessTier = SandboxMode.READ_ONLY.wireId,
                                            sessionId = slotKey,
                                            turnId = "gd_${roundIndex}_${snapshotSeq}",
                                            onTextDelta = { d -> emitLiveText(d) },
                                            onReasoningDelta = { r -> emitLiveReason(r) },
                                            onStep = {},
                                            workspaceId = wsId,
                                            effortLevel = effortLevel
                                        )
                                        if (!res.ok && res.content.isBlank()) throw IllegalStateException(res.error.ifBlank { "Drule turn failed" })
                                        Triple(res.content, res.reasoning, Triple(res.usage.ttftMs, res.usage.completionTokens, res.usage.completionTokens > 0))
                                    }
                                }
                                "drawork" -> {
                                    val prov = activeByokProvider()
                                        ?: throw IllegalStateException(if (isZh()) "尚未配置 API Key 模型" else "No API Key provider configured")
                                    val model = member.modelId.ifBlank { activeModelId.ifBlank { prov.models.firstOrNull().orEmpty() } }
                                    val url = ByokStore.normBase(prov.baseUrl) + when (prov.apiProtocol) {
                                        "anthropic-messages", "openai-responses" -> ""
                                        else -> "/chat/completions"
                                    }
                                    val cfg = prov.configFor(model)
                                    val (_, effMax) = prov.effectiveLimits(model)
                                    val msgs = listOf<Map<String, Any?>>(
                                        mapOf("role" to "system", "content" to "You are participating in a Drawork multi-backend group chat. Be concise, accurate, and reference peer #seq numbers directly."),
                                        mapOf("role" to "user", "content" to promptBase)
                                    )
                                    val r = app.gateway.streamChat(
                                        endpointUrl = url,
                                        bearerOrKey = prov.apiKey,
                                        protocol = prov.apiProtocol,
                                        modelId = model,
                                        messages = msgs,
                                        tools = emptyList(),
                                        effort = effortLevel,
                                        maxTokens = if (effMax < 0) 0 else effMax,
                                        deviceId = "open",
                                        onTextDelta = { d -> emitLiveText(d) },
                                        onReasoningDelta = { r -> emitLiveReason(r) },
                                        fallbackUrl = "",
                                        reasoningEffortMap = if (cfg.reasoningOn) cfg.reasoningEfforts else emptyMap(),
                                        cancelKey = slotKey
                                    )
                                    if (r.error.isNotBlank() && r.content.isBlank()) throw IllegalStateException(r.error)
                                    Triple(r.content, r.reasoning, Triple(0L, r.usage.completionTokens, r.usage.completionTokens > 0))
                                }
                                else -> {
                                    val bid = OfficialBackendId.fromWireId(backendId)
                                    val ext = app.backends.stateOf(bid)
                                    if (!ext.signedIn) {
                                        throw IllegalStateException(if (isZh()) "${bid.titleZh} 未登录" else "${bid.titleEn} not signed in")
                                    }
                                    val model = member.modelId.ifBlank { ext.selectedModelId }
                                    val res = app.backends.runTurn(
                                        backendId = bid,
                                        modelId = model,
                                        prompt = promptBase,
                                        conversationBridge = "",
                                        accessTier = effectiveTier,
                                        sessionId = slotKey,
                                        turnId = "g_${roundIndex}_${snapshotSeq}",
                                        onTextDelta = { d -> emitLiveText(d) },
                                        onReasoningDelta = { r -> emitLiveReason(r) },
                                        onStep = {},
                                        workspaceId = wsId,
                                        effortLevel = effortLevel
                                    )
                                    if (!res.ok && res.content.isBlank()) {
                                        throw IllegalStateException(res.error.ifBlank { "Backend turn failed" })
                                    }
                                    Triple(res.content, res.reasoning, Triple(res.usage.ttftMs, res.usage.completionTokens, res.usage.completionTokens > 0))
                                }
                            }
                        }
                    }

                    // Writable members serialize through a per-group Mutex to prevent overlapping file corruption!
                    var detectedChanges: List<TurnFileChange> = emptyList()
                    val outcome = if (isWritable) {
                        writeMutex.withLock {
                            val before = snapshotWorkspaceFileMap(wsId)
                            val r = executeMember()
                            val after = snapshotWorkspaceFileMap(wsId)
                            detectedChanges = diffWorkspaceSnapshots(before, after)
                            r
                        }
                    } else {
                        executeMember()
                    }

                    val now = System.currentTimeMillis()
                    val first = firstTokAt.get()
                    val measuredTtft = if (first > startedAt) (first - startedAt) else 0L
                    val measuredGen = if (first > 0L) (now - first).coerceAtLeast(1L) else (now - startedAt).coerceAtLeast(1L)

                    outcome.onSuccess { (txt, reas, usageTriple) ->
                        val (uTtft, uTok, uRep) = usageTriple
                        val estTok = if (uTok > 0) uTok else (txt.length / 4).coerceAtLeast(1)
                        val effTtft = if (uTtft > 0L) uTtft else measuredTtft
                        // Strictly commit real workspace snapshot diffs — never hallucinate file modifications from mentioned names!
                        commitGroupMemberResult(
                            sessionId, member, snapshotSeq, roundIndex,
                            txt.trim(), reas, effTtft, measuredGen, estTok, uRep,
                            succeeded = !cancelFlag.get(), error = if (cancelFlag.get()) "Cancelled" else "",
                            fileChanges = detectedChanges, accessTierUsed = effectiveTier
                        )
                    }.onFailure { err ->
                        commitGroupMemberResult(
                            sessionId, member, snapshotSeq, roundIndex,
                            synchronized(streamLock) { streamBuf.toString().trim() },
                            synchronized(streamLock) { reasonBuf.toString() },
                            measuredTtft, measuredGen, 0, false,
                            succeeded = false, error = err.message ?: "Error",
                            fileChanges = detectedChanges, accessTierUsed = effectiveTier
                        )
                    }
                }
            }.awaitAll()
        }
    } finally {
        targets.forEach { bid ->
            groupStreaming.remove("$sessionId:$bid")
            groupStreamingReasoning.remove("$sessionId:$bid")
        }
        groupRunningMembers.remove(sessionId)
    }
}

private suspend fun AppState.commitGroupMemberResult(
    sessionId: String,
    member: GroupMemberSlot,
    snapshotSeq: Int,
    roundIndex: Int,
    content: String,
    reasoning: String,
    ttftMs: Long,
    genMs: Long,
    completionTokens: Int,
    usageReported: Boolean,
    succeeded: Boolean,
    error: String,
    fileChanges: List<TurnFileChange>,
    accessTierUsed: String
) {
    withContext(Dispatchers.Main.immediate) {
        groupStreaming.remove("$sessionId:${member.backendId}")
        groupStreamingReasoning.remove("$sessionId:${member.backendId}")
        val curRun = groupRunningMembers[sessionId].orEmpty() - member.backendId
        if (curRun.isEmpty()) groupRunningMembers.remove(sessionId)
        else groupRunningMembers[sessionId] = curRun

        val zh = isZh()
        val spkLabel = if (member.backendId == "drule") druleState.config.assistantName else member.displayName(zh)
        val modelLbl = if (member.backendId == "drule") {
            resolveDruleBackendTarget().second.ifBlank { defaultModelIdForGroupBackend("drule") }
        } else {
            member.modelId.ifBlank { defaultModelIdForGroupBackend(member.backendId) }
        }
        app.sessions.update(sessionId) { cur ->
            val gs = cur.groupState ?: return@update cur
            val (gsLed, entry) = GroupContextSynchronizer.appendEntry(
                state = gs,
                speakerId = member.backendId,
                speakerLabel = spkLabel,
                modelLabel = modelLbl,
                content = if (content.isNotBlank()) content else error,
                reasoning = reasoning,
                diffSummaries = fileChanges.map { "${it.op}:${it.path}" },
                fileChanges = fileChanges,
                accessTierUsed = accessTierUsed,
                roundIndex = roundIndex,
                snapshotSeq = snapshotSeq,
                ttftMs = ttftMs,
                genMs = genMs,
                completionTokens = completionTokens,
                usageReported = usageReported,
                status = if (succeeded) "ok" else "error",
                error = error
            )
            val gsNext = GroupContextSynchronizer.recordTurnOutcome(
                state = gsLed,
                backendId = member.backendId,
                snapshotSeq = snapshotSeq,
                succeeded = succeeded,
                error = error,
                ttftMs = ttftMs,
                genMs = genMs,
                completionTokens = completionTokens
            )
            val lruMembers = GroupContextSynchronizer.applyLruSleep(
                gsNext.members,
                maxActiveWarm = 2,
                protectedBackendIds = setOf(member.backendId)
            )
            val chatMirror = if (roundIndex == 0) {
                cur.messages + ChatMessage(
                    id = entry.id,
                    role = "assistant",
                    content = entry.content,
                    reasoning = reasoning,
                    backendId = member.backendId,
                    modelLabel = modelLbl,
                    fileChanges = fileChanges
                )
            } else cur.messages
            cur.copy(groupState = gsNext.copy(members = lruMembers), messages = chatMirror)
        }
        refreshSessions()
    }
}

fun AppState.retryGroupMember(sessionId: String, backendId: String) {
    val gs = app.sessions.get(sessionId)?.groupState ?: return
    val lastUser = gs.ledger.lastOrNull { it.speakerId == "user" } ?: return
    val cancelFlag = AtomicBoolean(false)
    groupRelayCancelFlags[sessionId] = cancelFlag
    scope.launch {
        runGroupWave(sessionId, listOf(backendId), lastUser.content, lastUser.attachments, gs.latestCommittedSeq(), roundIndex = 0, cancelFlag = cancelFlag)
    }
}

// ── Drule Personal Assistant ViewModel Orchestration ──────────────────────

fun AppState.refreshDrule() {
    druleState = app.drule.snapshot()
}

fun AppState.setLaunchHome(mode: String) {
    val clean = if (mode == "drule") "drule" else "chat"
    app.drule.update { it.copy(config = it.config.copy(launchHome = clean)) }
    refreshDrule()
    showToast(
        if (isZh()) {
            if (clean == "drule") "启动首屏已设为 Drule" else "启动首屏已设为普通对话"
        } else {
            if (clean == "drule") "Launch home set to Drule" else "Launch home set to Chat"
        }
    )
}

fun AppState.updateDruleConfig(transform: (DruleConfig) -> DruleConfig) {
    app.drule.update { cur -> cur.copy(config = DruleBudgetGuard.normalized(transform(cur.config))) }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    refreshDrule()
}

fun AppState.completeDruleOnboarding(
    assistantName: String,
    userCallName: String,
    toneStyle: String,
    patrolBackendId: String,
    patrolModelId: String,
    morningHour: Int,
    morningMin: Int,
    notifSummaryHour: Int,
    notifSummaryMin: Int,
    firstGoal: String
) {
    val cleanName = assistantName.trim().ifBlank { "Drule" }
    val zh = isZh()
    val hm = DruleSchedulePlanner.formatHm(morningHour, morningMin)
    val sumHm = DruleSchedulePlanner.formatHm(notifSummaryHour, notifSummaryMin)
    val greetText = if (zh) {
        "你好${if (userCallName.isNotBlank()) "，$userCallName" else ""}，我是 **$cleanName**。\n\n" +
            "- 每天 **$hm** 推送真实简报；每天 **$sumHm** 自动为你把收集到的通知分类汇总。\n" +
            "- 你随时可以对我说「做成卡片 / 做成表格 / 整理成清单」，也能直接上传图片或文件。\n" +
            "- 已打通你的记忆库、日历、工作区与群聊（全部记忆 100% 存本机，可随时查看与清空）。"
    } else {
        "Hi${if (userCallName.isNotBlank()) " $userCallName" else ""}, I'm **$cleanName**.\n\n" +
            "- Daily check-in at **$hm** and notification category digest at **$sumHm**.\n" +
            "- Ask me anytime to turn anything into cards, tables, or checklists — attachments welcome.\n" +
            "- Connected to your Memory Vault, Calendar, Workspace, and Group Chats (100% local)."
    }
    app.drule.update { cur ->
        val nextMems = if (firstGoal.isNotBlank()) {
            listOf(DruleMemoryItem("dm_init_${System.currentTimeMillis().toString(36)}", "goal", if (zh) "初始目标" else "Initial goal", firstGoal.trim())) + cur.memories
        } else cur.memories
        val introItem = DruleFeedItem(
            id = "dintro_${System.currentTimeMillis().toString(36)}",
            role = "drule",
            source = DruleSourceType.SCHEDULE,
            leadText = greetText,
            tokensUsed = 0
        )
        cur.copy(
            config = cur.config.copy(
                onboardingDone = true,
                introShown = true,
                assistantName = cleanName,
                userCallName = userCallName.trim(),
                toneStyle = toneStyle,
                patrolBackendId = patrolBackendId.ifBlank { cur.config.patrolBackendId },
                patrolModelId = patrolModelId,
                morningBriefHour = morningHour.coerceIn(0, 23),
                morningBriefMinute = morningMin.coerceIn(0, 59),
                notifSummaryHour = notifSummaryHour.coerceIn(0, 23),
                notifSummaryMinute = notifSummaryMin.coerceIn(0, 59),
                notifSummaryEnabled = true,
                sourceNotifEnabled = true
            ),
            memories = nextMems,
            feed = if (cur.feed.any { it.id.startsWith("dintro_") }) cur.feed else listOf(introItem) + cur.feed
        )
    }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    refreshDrule()
}

fun AppState.resetDruleOnboarding() {
    updateDruleConfig { it.copy(onboardingDone = false) }
}

fun AppState.ensureDruleIntroIfNeeded() {
    val cur = app.drule.snapshot()
    if (!cur.config.onboardingDone || cur.config.introShown) return
    val zh = isZh()
    val hm = DruleSchedulePlanner.formatHm(cur.config.morningBriefHour, cur.config.morningBriefMinute)
    val introItem = DruleFeedItem(
        id = "dintro_${System.currentTimeMillis().toString(36)}",
        role = "drule",
        source = DruleSourceType.SCHEDULE,
        leadText = DruleSchedulePlanner.buildHonestIntroText(zh, hm),
        tokensUsed = 0
    )
    app.drule.update { st ->
        if (st.config.introShown) st
        else st.copy(
            config = st.config.copy(introShown = true),
            feed = listOf(introItem) + st.feed
        )
    }
    refreshDrule()
}

fun AppState.setDruleSchedule(
    morningHour: Int? = null,
    morningMinute: Int? = null,
    eveningEnabled: Boolean? = null,
    notifSummaryHour: Int? = null,
    notifSummaryMinute: Int? = null,
    notifSummaryEnabled: Boolean? = null
) {
    updateDruleConfig { cfg ->
        cfg.copy(
            morningBriefHour = (morningHour ?: cfg.morningBriefHour).coerceIn(0, 23),
            morningBriefMinute = (morningMinute ?: cfg.morningBriefMinute).coerceIn(0, 59),
            eveningReviewEnabled = eveningEnabled ?: cfg.eveningReviewEnabled,
            notifSummaryHour = (notifSummaryHour ?: cfg.notifSummaryHour).coerceIn(0, 23),
            notifSummaryMinute = (notifSummaryMinute ?: cfg.notifSummaryMinute).coerceIn(0, 59),
            notifSummaryEnabled = notifSummaryEnabled ?: cfg.notifSummaryEnabled
        )
    }
}

fun AppState.runDrulePatrolNow(forceBrief: Boolean) {
    val zh = isZh()
    if (!forceBrief) showToast(if (zh) "正在执行本地巡检…" else "Running local patrol…")
    scope.launch(Dispatchers.IO) {
        val summary = DruleProactiveScheduler.runPatrolSync(ctx, source = "manual", forceBrief = forceBrief)
        withContext(Dispatchers.Main) {
            refreshDrule()
            if (summary == "already_running") {
                showToast(if (zh) "巡检已在运行中" else "Patrol already running")
            } else if (!forceBrief) {
                showToast(if (zh) "巡检完成，已同步下次定时唤醒" else "Patrol done & next wakeup scheduled")
            } else {
                toastMessage = null
            }
        }
    }
}

fun AppState.summarizeDruleNotificationsNow() {
    val zh = isZh()
    val count = app.drule.snapshot().inboxNotifications.size
    if (count == 0) {
        showToast(if (zh) "通知收件箱暂时为空（开启通知读取权限后自动收集）" else "Notification inbox is empty")
        return
    }
    showToast(if (zh) "正在按类别汇总通知…" else "Classifying notifications…")
    scope.launch(Dispatchers.IO) {
        val ok = DruleProactiveScheduler.summarizeNotificationsSync(ctx, force = true)
        withContext(Dispatchers.Main) {
            refreshDrule()
            if (ok) toastMessage = null
            else showToast(if (zh) "暂无可汇总通知" else "Nothing to summarize")
        }
    }
}

fun AppState.clearDruleInbox() {
    app.drule.update { it.copy(inboxNotifications = emptyList()) }
    refreshDrule()
    showToast(if (isZh()) "已清空通知收件箱" else "Cleared notification inbox")
}

fun AppState.showDruleInAppToast(title: String, subtitle: String) {
    druleToast = title to subtitle
    scope.launch {
        delay(3200L)
        if (druleToast?.first == title) druleToast = null
    }
}

fun AppState.simulateDruleSentinelGate() {
    val zh = isZh()
    val card = DruleSentinelGate.freezeAction(
        taskTitle = if (zh) "周报清理" else "Weekly cleanup",
        toolName = "delete_file",
        targetSummary = "old_draft.md"
    )
    val item = DruleFeedItem(
        id = "df_sent_${System.currentTimeMillis().toString(36)}",
        source = DruleSourceType.SCHEDULE,
        leadText = if (zh) "后台任务遇到不可逆删除操作，已冻结等待你单次确认：" else "Background task paused before an irreversible delete:",
        cards = listOf(card)
    )
    app.drule.update { cur ->
        cur.copy(
            feed = cur.feed + item,
            audit = (listOf(
                DruleAuditEntry(id = "aud_${System.nanoTime()}", watcherTitle = "Sentinel", result = "sentinel_frozen", note = "delete_file(old_draft.md)")
            ) + cur.audit).take(120)
        )
    }
    refreshDrule()
    DynamicIslandBridge.notifyDruleSentinelGate(ctx, card.id, card.taskTitle, card.toolName, card.targetSummary)
}

fun AppState.toggleDruleTodo(feedId: String, cardId: String, todoId: String) {
    app.drule.toggleTodo(feedId, cardId, todoId)
    refreshDrule()
}

fun AppState.resolveDruleSentinel(sentinelId: String, allowOnce: Boolean) {
    val (resolvedCard, _) = app.drule.resolveSentinel(sentinelId, allowOnce)
    DynamicIslandBridge.clearDruleSentinelNotification(ctx)
    refreshDrule()
    val zh = isZh()
    if (!allowOnce) {
        recordDruleActivity(
            title = if (zh) "已拒绝敏感操作" else "Denied action",
            summary = resolvedCard?.targetSummary.orEmpty(),
            status = "done",
            iconKind = "sentinel"
        )
        showToast(if (zh) "已拒绝该后台操作" else "Denied")
        return
    }
    if (resolvedCard != null && (resolvedCard.actionTool.isNotBlank() || resolvedCard.toolName.isNotBlank())) {
        scope.launch(Dispatchers.IO) {
            val result = executeApprovedDruleSentinel(resolvedCard)
            app.drule.updateSentinelResult(sentinelId, result)
            withContext(Dispatchers.Main) {
                refreshDrule()
                showToast(result)
            }
        }
    } else {
        showToast(if (zh) "已允许本次操作一次" else "Allowed once")
    }
}

fun AppState.dismissDruleCalendarRibbon(feedId: String, cardId: String) {
    app.drule.update { cur ->
        cur.copy(
            feed = cur.feed.map { item ->
                if (item.id != feedId) item
                else item.copy(cards = item.cards.map { c ->
                    if (c is DruleCard.CalendarRibbonCard && c.id == cardId) c.copy(dismissed = true) else c
                })
            }
        )
    }
    refreshDrule()
}

fun AppState.delegateDruleCardToGroup(title: String, summary: String) {
    val authGroup = sessions.firstOrNull { it.mode == "group" && it.groupState?.druleBridgeAuthorized == true }
    if (authGroup != null) {
        navigate(Route.GroupChat(authGroup.id))
        sendGroupMessage(authGroup.id, "${if (isZh()) "【来自 Drule】" else "[From Drule]"} $title\n$summary")
    } else {
        val g = createGroupSession(
            title = if (isZh()) "Drule 评审群" else "Drule Review",
            memberIds = listOf("codex", "dsh", "drule"),
            writerId = "codex",
            mode = GroupMode.PARALLEL,
            druleAuthorized = true,
            openNow = true
        )
        sendGroupMessage(g.id, "${if (isZh()) "【来自 Drule】" else "[From Drule]"} $title\n$summary")
    }
}

fun AppState.addOrUpdateDruleWatcher(watcher: DruleWatcher) {
    app.drule.update { cur ->
        val idx = cur.watchers.indexOfFirst { it.id == watcher.id }
        val next = if (idx >= 0) cur.watchers.toMutableList().apply { set(idx, watcher) } else listOf(watcher) + cur.watchers
        cur.copy(watchers = next)
    }
    refreshDrule()
}

fun AppState.toggleDruleWatcher(id: String, enabled: Boolean) {
    app.drule.update { cur -> cur.copy(watchers = cur.watchers.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    refreshDrule()
}

fun AppState.deleteDruleWatcher(id: String) {
    app.drule.update { cur -> cur.copy(watchers = cur.watchers.filterNot { it.id == id }) }
    refreshDrule()
}

fun AppState.runDruleWatcherPrecheck(watcherId: String) {
    val watcher = app.drule.snapshot().watchers.firstOrNull { it.id == watcherId } ?: return
    val zh = isZh()
    scope.launch(Dispatchers.IO) {
        val body = if (watcher.url.isNotBlank()) {
            runCatching { PhoneHttp.call(rawUrl = watcher.url, method = "GET", maxBytes = 512_000L, cancelTag = "drule_watch_${watcher.id}").text }.getOrDefault("")
        } else ""
        val decision = DruleDiffEngine.evaluate(watcher, body)
        val now = System.currentTimeMillis()
        if (!decision.shouldWake) {
            app.drule.update { cur ->
                cur.copy(
                    watchers = cur.watchers.map {
                        if (it.id == watcher.id) it.copy(
                            lastCheckAt = now,
                            lastHash = decision.newHash.ifBlank { it.lastHash },
                            lastNumericValue = decision.extractedNumeric ?: it.lastNumericValue,
                            lastSummary = decision.reason
                        ) else it
                    },
                    audit = (listOf(DruleAuditEntry("aud_${System.nanoTime()}", watcherTitle = watcher.title, result = "skipped_0tok", note = "${decision.reason} (0 tok)")) + cur.audit).take(120)
                )
            }
            withContext(Dispatchers.Main) {
                refreshDrule()
                showToast(if (zh) "预检完成：无变化（0 tok）" else "Precheck done: unchanged (0 tok)")
            }
        } else {
            val lead = if (zh) "盯防「${watcher.title}」检测到变化：" else "Change detected on \"${watcher.title}\":"
            val item = DruleFeedItem(
                id = "df_w_${now.toString(36)}",
                source = DruleSourceType.WATCH,
                leadText = lead,
                cards = listOf(
                    DruleCard.DigestCard(
                        id = "dig_${System.nanoTime()}",
                        sourceTitle = watcher.title,
                        sourceUrl = watcher.url,
                        summary = decision.deltaNumeric?.let { d ->
                            if (zh) "数值变动 ${"%.2f".format(d)}（当前 ${"%.2f".format(decision.extractedNumeric ?: 0.0)}）"
                            else "Delta ${"%.2f".format(d)} (now ${"%.2f".format(decision.extractedNumeric ?: 0.0)})"
                        } ?: body.take(220)
                    )
                )
            )
            app.drule.update { cur ->
                cur.copy(
                    config = DruleBudgetGuard.consumeWake(cur.config),
                    watchers = cur.watchers.map {
                        if (it.id == watcher.id) it.copy(
                            lastCheckAt = now,
                            lastHash = decision.newHash,
                            lastNumericValue = decision.extractedNumeric ?: it.lastNumericValue,
                            lastSummary = decision.reason
                        ) else it
                    },
                    feed = cur.feed + item,
                    audit = (listOf(DruleAuditEntry("aud_${System.nanoTime()}", watcherTitle = watcher.title, result = "triggered_woken", note = decision.reason)) + cur.audit).take(120)
                )
            }
            withContext(Dispatchers.Main) {
                refreshDrule()
                showDruleInAppToast(watcher.title, lead)
                DynamicIslandBridge.notifyDruleProactive(ctx, watcher.title, lead, "Drule", notifSoundEnabled, notifSoundStyle)
            }
        }
    }
}

fun AppState.prewarmDruleBackend() {
    val (backendKey, modelId) = resolveDruleBackendTarget()
    if (backendKey.isBlank() || backendKey == "drawork") return
    val oid = OfficialBackendId.fromWireId(backendKey)
    if (app.backends.warmPool.isWarmReady(oid)) return
    scope.launch(Dispatchers.IO) {
        val ext = app.backends.stateOf(oid)
        if (!ext.signedIn) return@launch
        runCatching {
            app.backends.warmPool.prewarm(
                backendId = oid,
                modelId = modelId.ifBlank { ext.selectedModelId },
                effortLevel = effortLevel,
                sandboxMode = SandboxMode.READ_ONLY,
                wsDir = app.backends.activeWorkspaceDir()
            )
        }
    }
}

fun AppState.stopDruleStream() {
    druleCancelFlag.set(true)
    app.gateway.cancelSession("drule_chat")
    app.backends.abortTurn("drule_chat")
    druleRunning = false
    druleStreamingText = ""
    druleStreamingReasoning = ""
}

internal fun AppState.resolveDruleBackendTarget(): Pair<String, String> {
    val pref = druleState.config.patrolBackendId.ifBlank { "drawork" }
    fun isReady(bid: String): Boolean = when (bid) {
        "drawork" -> activeByokProvider() != null
        else -> {
            val oid = OfficialBackendId.fromWireId(bid)
            (backendStates[oid] ?: app.backends.stateOf(oid)).signedIn
        }
    }
    val chosen = when {
        isReady(pref) -> pref
        isReady("drawork") -> "drawork"
        isReady("dsh") -> "dsh"
        isReady("codex") -> "codex"
        isReady("agy") -> "agy"
        else -> ""
    }
    val model = if (chosen.isBlank()) "" else {
        druleState.config.patrolModelId.takeIf { chosen == pref && it.isNotBlank() }
            ?: defaultModelIdForGroupBackend(chosen)
    }
    return chosen to model
}

/** Full cross-app context unifying Memory Vault, Notification Inbox, Calendar, Watchers, Chats, Groups & Workspace files. */
internal fun AppState.buildDruleConnectedContext(zh: Boolean): String {
    val dSnap = app.drule.snapshot()
    val mems = dSnap.memories.take(30).joinToString("\n") { "- [${it.kind}] ${it.title}: ${it.detail}" }
    val notifs = dSnap.inboxNotifications.takeLast(25).joinToString("\n") { "- [${it.appLabel}${if (it.urgent) "·URGENT" else ""}] ${it.title}: ${it.text.take(120)}" }
    val watchers = dSnap.watchers.filter { it.enabled }.joinToString("\n") { "- ${it.title} (${it.kind}) ${it.url}" }
    val recentChats = sessions.filter { !it.archived }.take(8).joinToString("\n") { s ->
        val kind = if (s.mode == "group") "GROUP" else "CHAT"
        "- [$kind] ${s.title}: ${s.lastLine.take(100)}"
    }
    val wsFiles = runCatching {
        app.workspaces.dirForWorkspace(activeWorkspace.id)
            .listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.take(15)?.joinToString(", ") { it.name }.orEmpty()
    }.getOrDefault("")
    val calStr = if (dSnap.config.sourceCalendarEnabled && DruleCalendarReader.hasPermission(ctx)) {
        DruleCalendarReader.upcomingEvents(ctx, 24).take(10).joinToString("\n") { "- ${it.title}" }
    } else ""
    return buildString {
        if (mems.isNotBlank()) appendLine("Memories:\n$mems")
        if (notifs.isNotBlank()) appendLine("Recent notifications (${dSnap.inboxNotifications.count { !it.summarized }} unsummarized):\n$notifs")
        if (calStr.isNotBlank()) appendLine("Upcoming calendar (24h):\n$calStr")
        if (watchers.isNotBlank()) appendLine("Active watchers:\n$watchers")
        if (recentChats.isNotBlank()) appendLine("Recent chats & group rooms:\n$recentChats")
        if (wsFiles.isNotBlank()) appendLine("Workspace files: $wsFiles")
        if (isBlank()) appendLine(if (zh) "（暂无本地上下文）" else "(No local context yet)")
    }
}

fun AppState.sendDruleChatMessage(rawText: String) {
    val attachments = takePendingAttachments(DRULE_ATTACH_TARGET)
    val text = rawText.trim()
    if ((text.isBlank() && attachments.isEmpty()) || druleRunning) return
    val userDisplay = if (text.isNotBlank()) text else if (isZh()) "请查看我上传的附件并给出整理或建议。" else "Please review these attachments."
    val userItem = DruleFeedItem(
        id = "du_${System.currentTimeMillis().toString(36)}",
        role = "user",
        source = DruleSourceType.USER_CHAT,
        leadText = userDisplay,
        attachments = attachments
    )
    app.drule.update { cur -> cur.copy(feed = cur.feed + userItem) }
    refreshDrule()

    val (backendKey, modelId) = resolveDruleBackendTarget()
    val zh = isZh()
    val cancel = AtomicBoolean(false)
    druleCancelFlag = cancel
    druleRunning = true
    druleStreamingText = ""
    druleStreamingReasoning = ""

    scope.launch(Dispatchers.IO) {
        val streamLock = Any()
        val streamBuf = StringBuilder()
        val reasonBuf = StringBuilder()
        val lastTextPush = AtomicLong(0L)
        val lastReasonPush = AtomicLong(0L)
        val startedAt = System.currentTimeMillis()

        fun pushText(delta: String) {
            if (delta.isEmpty() || cancel.get()) return
            val now = System.currentTimeMillis()
            val clean = synchronized(streamLock) {
                streamBuf.append(delta)
                DruleCardCodec.stripPartialCardFence(streamBuf.toString())
            }
            val prev = lastTextPush.get()
            if (prev == 0L || (now - prev) >= 36L) {
                lastTextPush.set(now)
                scope.launch(Dispatchers.Main.immediate) {
                    if (druleRunning && !cancel.get()) druleStreamingText = clean
                }
            }
        }

        fun pushReason(delta: String) {
            if (delta.isEmpty() || cancel.get()) return
            val now = System.currentTimeMillis()
            val snap = synchronized(streamLock) {
                reasonBuf.append(delta)
                reasonBuf.toString()
            }
            val prev = lastReasonPush.get()
            if (prev == 0L || (now - prev) >= 60L) {
                lastReasonPush.set(now)
                scope.launch(Dispatchers.Main.immediate) {
                    if (druleRunning && !cancel.get()) druleStreamingReasoning = snap
                }
            }
        }

        val cfgNow = app.drule.snapshot().config
        val wsId = activeWorkspace.id
        val connectedCtx = buildDruleConnectedContext(zh)
        val quotaCtx = formatAllQuotasSummary(zh)
        val attachCtx = buildAttachmentContextSuffix(attachments)
        val nowStamp = rememberNowStamp()
        val sys = """
You are ${cfgNow.assistantName}, Drawork's unrestricted local-first personal AI agent.
Current local time: $nowStamp
Address user as: ${cfgNow.userCallName.ifBlank { "you" }}. Tone: ${cfgNow.toneStyle}.
${if (cfgNow.customPersona.isNotBlank()) "Custom persona instructions:\n${cfgNow.customPersona}" else ""}
Access tier: ${cfgNow.sandboxMode.uppercase()}.
- READ_ONLY: reads files, notifications, web, quotas, routine lists. Any write/edit/delete/routine mutation is paused by Sentinel for user one-shot approval.
- WORKSPACE_WRITE: reads + creates/edits workspace files + manages routines/memory/identity. Deletions are paused by Sentinel for user one-shot approval.
- FULL_ACCESS: full execution inside user-granted workspace scope with zero unnecessary friction.

You have REAL executable actions! Whenever the user asks you to DO something (change your name/persona, read notifications RIGHT NOW, summarize notifications, list/read/write/edit/delete workspace files, fetch a URL/API, create/run/delete a scheduled routine, save/delete memory, check account quotas, or message a group chat), output ONE ```drule-actions JSON array first! Do NOT say "I cannot". I execute it immediately and send the real results back.

Available actions in ```drule-actions:
- {"tool":"rename_self","name":"新名字","callName":"称呼","tone":"calm|crisp|warm","persona":"人设说明"}
- {"tool":"read_notifications","limit":40,"includeSummarized":true}
- {"tool":"summarize_notifications"}
- {"tool":"list_workspace_files","subpath":""}
- {"tool":"read_workspace_file","path":"相对路径"}
- {"tool":"write_workspace_file","path":"相对路径","content":"完整内容"}
- {"tool":"edit_workspace_file","path":"相对路径","target":"原文","replacement":"新内容"}
- {"tool":"delete_workspace_file","path":"相对路径"}
- {"tool":"web_fetch","url":"https://..."}
- {"tool":"add_routine","title":"任务名","hour":23,"minute":0,"intervalMinutes":0,"oneShot":false,"prompt":"要执行的指令"} (set oneShot:true for one-time reminders like "5分钟后"; compute exact hour/minute from Current local time!)
- {"tool":"list_routines"}
- {"tool":"toggle_routine","id":"...","enabled":true}
- {"tool":"delete_routine","id":"..."}
- {"tool":"save_memory","kind":"goal|preference|fact","title":"标题","detail":"详情"}
- {"tool":"delete_memory","id":"..."}
- {"tool":"check_quotas"}
- {"tool":"delegate_to_group","title":"群聊标题","message":"内容"}

Expressive visual freedom (no rigid templates, zero length caps!):
1. Prefer custom bespoke UI via ```drule-view html (or ```drule-view svg) whenever a visual summary, comparison, chart, status board, or mini-widget makes your reply clearer and livelier! You may include `<!-- title: ... -->` and `<!-- height: 220 -->`. Use a crisp monochrome Liquid Glass style (subtle hairlines, generous whitespace, rounded 14px cards, single restrained teal-cyan #1A7F8A or amber #D97706 for warnings — NEVER bright green #16a34a or neon slop, avoid heavy stacked borders). Support light & dark via CSS variables (`var(--bg)`, `var(--fg)`, `var(--sub)`, `var(--line)`, `var(--inset)`, `var(--accent)`).
2. Or use ```drule-cards JSON array when structured interaction helps — exact schemas:
   - {"type":"notif_summary","title":"...","totalCount":36,"note":"...","categories":[{"name":"分类","count":3,"highlights":["要点"]}]}
   - {"type":"sparkline","kicker":"...","title":"...","currentValue":"...","deltaLabel":"...","points":[1,2,3],"primaryLabel":"打开","primaryUrl":"https://..."}
   - {"type":"todo","title":"...","items":[{"text":"待办","done":false}]}
   - {"type":"digest","sourceTitle":"...","sourceUrl":"...","summary":"...","bullets":["要点"]}
   - {"type":"table","title":"...","headers":["列1","列2"],"rows":[["a","b"]],"footnote":"..."}
   - {"type":"calendar","title":"...","subtitle":"...","timeRange":"..."}
   ALWAYS close every fenced block with ```. Never print raw ```drule-cards JSON as plain explanation.
3. Optionally include one mood tag `<!-- drule-mood: idle|thinking|sip_tea|reading|coding|happy|alert|sleepy|inspecting -->` so your hand-drawn mascot mirrors your state.
4. Occasionally (when a moment feels memorable or playful), include a tiny single-color hand-drawn SVG sketch inside ```drule-doodle with `data-mood="..." data-caption="..."` — Drawork saves and randomly rotates it!

[Connected Context]
$connectedCtx

[Live Account Quotas]
$quotaCtx
$attachCtx
""".trim()

        val turnFileChanges = ArrayList<TurnFileChange>()
        val extraCards = ArrayList<DruleCard>()
        var totalTok = 0
        var finalLead = ""

        val loopOutcome = runCatching {
            if (backendKey.isBlank()) {
                finalLead = if (zh) "尚未连接可用模型。请先在设置或 ${cfgNow.assistantName} 控制中心绑定 DeepSeek DSH / OpenAI Codex / Antigravity 或 API Key。" else "No connected model yet."
            } else {
                var convMessages = mutableListOf<Map<String, Any?>>(
                    mapOf("role" to "system", "content" to sys),
                    mapOf("role" to "user", "content" to userDisplay)
                )
                var cliPromptAcc = buildString {
                    appendLine(sys)
                    appendLine("\n[Recent thread]")
                    app.drule.snapshot().feed.takeLast(8).forEach { f ->
                        appendLine("${if (f.role == "user") "User" else cfgNow.assistantName}: ${f.leadText.take(350)}")
                    }
                    appendLine("\n[Current user request]\n$userDisplay")
                }

                val seenActionSigs = LinkedHashSet<String>()
                val executedActions = ArrayList<Pair<DruleActionCall, String>>()
                for (round in 0..3) {
                    if (cancel.get()) break
                    val rawOut: Pair<String, Int> = if (backendKey == "drawork") {
                        val prov = activeByokProvider() ?: throw IllegalStateException(if (zh) "未配置 API Key" else "No API Key")
                        val effModel = modelId.ifBlank { prov.models.firstOrNull().orEmpty() }
                        val url = ByokStore.normBase(prov.baseUrl) + when (prov.apiProtocol) {
                            "anthropic-messages", "openai-responses" -> ""
                            else -> "/chat/completions"
                        }
                        val cfg = prov.configFor(effModel)
                        val res = app.gateway.streamChat(
                            endpointUrl = url,
                            bearerOrKey = prov.apiKey,
                            protocol = prov.apiProtocol,
                            modelId = effModel,
                            messages = convMessages,
                            tools = emptyList(),
                            effort = effortLevel,
                            maxTokens = 0,
                            deviceId = "open",
                            onTextDelta = { d -> pushText(d) },
                            onReasoningDelta = { r -> pushReason(r) },
                            fallbackUrl = "",
                            reasoningEffortMap = if (cfg.reasoningOn) cfg.reasoningEfforts else emptyMap(),
                            cancelKey = "drule_chat"
                        )
                        if (res.error.isNotBlank() && res.content.isBlank()) throw IllegalStateException(res.error)
                        res.content to res.usage.totalTokens
                    } else {
                        val oid = OfficialBackendId.fromWireId(backendKey)
                        val ext = app.backends.stateOf(oid)
                        val effModel = modelId.ifBlank { ext.selectedModelId }
                        val res = app.backends.runTurn(
                            backendId = oid,
                            modelId = effModel,
                            prompt = cliPromptAcc,
                            conversationBridge = "",
                            accessTier = app.drule.snapshot().config.sandboxMode,
                            sessionId = "drule_chat",
                            turnId = "dr_${startedAt}_$round",
                            onTextDelta = { d -> pushText(d) },
                            onReasoningDelta = { r -> pushReason(r) },
                            onStep = {},
                            workspaceId = wsId,
                            effortLevel = effortLevel
                        )
                        if (!res.ok && res.content.isBlank()) throw IllegalStateException(res.error.ifBlank { "Backend turn failed" })
                        res.content to res.usage.totalTokens
                    }
                    totalTok += rawOut.second
                    val (withoutActions, actions) = DruleCardCodec.extractActions(rawOut.first)
                    if (actions.isEmpty()) {
                        val moodTag = DruleCardCodec.extractMood(withoutActions)
                        if (moodTag != null) druleCurrentMood = moodTag
                        val sketches = DruleCardCodec.extractDoodleSketches(withoutActions)
                        if (sketches.isNotEmpty()) {
                            app.drule.update { cur -> cur.copy(doodles = (cur.doodles + sketches).takeLast(24)) }
                        }
                        val (lead, cards) = DruleCardCodec.extractFromAssistantText(withoutActions)
                        finalLead = DruleCardCodec.stripPartialCardFence(lead.ifBlank { withoutActions }).trim()
                        extraCards.addAll(cards)
                        break
                    }
                    // Execute real Drule actions (deduplicated per turn so LLMs cannot double-schedule!)
                    val actionResults = ArrayList<String>(actions.size)
                    for (act in actions) {
                        val sig = "${act.tool}:${JsonCodec.write(act.args)}"
                        if (!seenActionSigs.add(sig)) {
                            actionResults.add("[${act.tool}] -> SKIPPED (already executed earlier in this turn)")
                            continue
                        }
                        val exec = executeDruleAction(act, wsId, zh, turnFileChanges, extraCards)
                        executedActions.add(act to exec)
                        actionResults.add("[${act.tool}] -> $exec")
                    }
                    synchronized(streamLock) { streamBuf.clear() }
                    scope.launch(Dispatchers.Main.immediate) {
                        if (druleRunning && !cancel.get()) druleStreamingText = ""
                    }
                    val resultBlock = if (zh) {
                        "[工具已执行完成 — 禁止重复调用同一工具；现在请用 1–2 句自然口语直接回复用户，严禁输出 [tool] -> OK 等内部调试格式]\n" + actionResults.joinToString("\n")
                    } else {
                        "[Tool executed — ALREADY DONE, do NOT repeat the same tool call. Reply naturally in 1–2 warm sentences; NEVER output '[tool] -> OK' debug strings]\n" + actionResults.joinToString("\n")
                    }
                    convMessages.add(mapOf("role" to "assistant", "content" to rawOut.first))
                    convMessages.add(mapOf("role" to "user", "content" to resultBlock))
                    cliPromptAcc += "\n\n[Assistant actions]\n${rawOut.first}\n\n$resultBlock"
                    if (round == 3) {
                        finalLead = humanizeDruleActions(executedActions, zh)
                    }
                }
            }
        }

        loopOutcome.onFailure { err ->
            val partial = synchronized(streamLock) { DruleCardCodec.stripPartialCardFence(streamBuf.toString()).trim() }
            finalLead = if (partial.isNotBlank()) partial else if (zh) "执行中断：${err.message.orEmpty().take(160)}" else "Interrupted: ${err.message.orEmpty().take(160)}"
        }
        finalLead = DruleCardCodec.stripPartialCardFence(finalLead).trim()
        // Never allow raw internal `[tool] -> OK:` debug strings to appear in chat!
        if (Regex("""^\s*\[[a-z_]+\]\s*->""", RegexOption.IGNORE_CASE).containsMatchIn(finalLead)) {
            finalLead = if (zh) "已经帮你处理好了～" else "All set!"
        }
        val realChanges = turnFileChanges.distinctBy { it.path }
        if (!cancel.get()) {
            val item = DruleFeedItem(
                id = "da_${System.currentTimeMillis().toString(36)}",
                source = DruleSourceType.USER_CHAT,
                leadText = finalLead.ifBlank { if (extraCards.isNotEmpty()) "" else if (zh) "已完成。" else "Done." },
                tokensUsed = totalTok,
                cards = extraCards.toList(),
                fileChanges = realChanges
            )
            val memRx = Regex("""^(?:记住|帮我记住|remember)\s*[:：]?\s*(.+)$""", RegexOption.IGNORE_CASE)
            val memMatch = memRx.find(userDisplay)
            app.drule.update { cur ->
                val nextMems = if (memMatch != null) {
                    val mTxt = memMatch.groupValues[1].trim()
                    listOf(DruleMemoryItem("dm_${System.currentTimeMillis().toString(36)}", "fact", mTxt.take(24), mTxt)) + cur.memories
                } else cur.memories
                cur.copy(feed = cur.feed + item, memories = nextMems)
            }
        }
        DynamicIslandBridge.updateDruleLiveIsland(ctx, cfgNow.assistantName, "", false)
        withContext(Dispatchers.Main.immediate) {
            refreshDrule()
            druleRunning = false
            druleLiveToolKind = ""
            druleStreamingText = ""
            druleStreamingReasoning = ""
        }
    }
}

fun AppState.checkDruleCalendarConflicts() {
    val zh = isZh()
    if (!DruleCalendarReader.hasPermission(ctx)) {
        onRequestCalendarPerm?.invoke()
        return
    }
    scope.launch(Dispatchers.IO) {
        val evs = DruleCalendarReader.upcomingEvents(ctx, 24)
        val overlap = DruleCalendarReader.detectFirstOverlap(evs)
        withContext(Dispatchers.Main) {
            if (overlap == null) {
                showToast(if (zh) "未来 24 小时日程无冲突（共 ${evs.size} 项）" else "No conflicts in next 24h (${evs.size} events)")
            } else {
                val item = DruleFeedItem(
                    id = "dcal_${System.currentTimeMillis().toString(36)}",
                    source = DruleSourceType.CALENDAR,
                    leadText = if (zh) "检测到日历重叠，请确认是否调整：" else "Detected overlapping calendar events:",
                    cards = listOf(DruleCard.CalendarRibbonCard("cal_${System.nanoTime()}", "${overlap.first.title} × ${overlap.second.title}", if (zh) "已起草提醒草稿，未自动发送" else "Draft note ready"))
                )
                app.drule.update { it.copy(feed = it.feed + item) }
                refreshDrule()
            }
        }
    }
}

fun AppState.addOrUpdateDruleMemory(item: DruleMemoryItem) {
    app.drule.update { cur ->
        val idx = cur.memories.indexOfFirst { it.id == item.id }
        val next = if (idx >= 0) cur.memories.toMutableList().apply { set(idx, item) } else listOf(item) + cur.memories
        cur.copy(memories = next)
    }
    refreshDrule()
}

fun AppState.deleteDruleMemory(id: String) {
    app.drule.update { cur -> cur.copy(memories = cur.memories.filterNot { it.id == id }) }
    refreshDrule()
}

fun AppState.clearAllDruleMemories() {
    app.drule.update { cur -> cur.copy(memories = emptyList()) }
    refreshDrule()
    showToast(if (isZh()) "已清空全部 Drule 本地记忆" else "Purged all local memories")
}

fun AppState.importDruleMemories(rawText: String) {
    val lines = rawText.lines().map { it.trim().trimStart('-', '*', '·').trim() }.filter { it.isNotBlank() }.take(40)
    if (lines.isEmpty()) return
    val added = lines.mapIndexed { idx, line ->
        DruleMemoryItem(
            id = "dm_imp_${System.currentTimeMillis().toString(36)}_$idx",
            kind = "fact",
            title = line.take(24),
            detail = line
        )
    }
    app.drule.update { cur -> cur.copy(memories = added + cur.memories) }
    refreshDrule()
    showToast(if (isZh()) "已导入 ${added.size} 条记忆" else "Imported ${added.size} memories")
}

fun AppState.exportDruleMemoryToClipboard() {
    val json = app.drule.exportJson()
    runCatching {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("drule_export", json))
    }
    showToast(if (isZh()) "已导出 Drule 全部本地数据到剪贴板" else "Exported Drule local JSON to clipboard")
}

fun AppState.ingestSharedTextToDrule(text: String) {
    if (!app.drule.snapshot().config.sourceShareEnabled) return
    val clean = text.trim()
    if (clean.isBlank()) return
    val zh = isZh()
    val url = Regex("""https?://\S+""").find(clean)?.value.orEmpty()
    val item = DruleFeedItem(
        id = "dsh_${System.currentTimeMillis().toString(36)}",
        source = DruleSourceType.SHARED_LINK,
        leadText = if (zh) "收到你分享的内容，已本地暂存并整理：" else "Saved your shared item locally:",
        cards = listOf(
            DruleCard.DigestCard(
                id = "dig_${System.nanoTime()}",
                sourceTitle = if (url.isNotBlank()) url.removePrefix("https://").removePrefix("http://").take(40) else (if (zh) "分享内容" else "Shared note"),
                sourceUrl = url,
                summary = clean.take(280)
            )
        )
    )
    app.drule.update { cur -> cur.copy(feed = cur.feed + item) }
    refreshDrule()
}

private fun rememberNowStamp(): String {
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm (EEE)", java.util.Locale.getDefault())
    return fmt.format(java.util.Date())
}

internal fun humanizeDruleActions(executed: List<Pair<DruleActionCall, String>>, zh: Boolean): String {
    if (executed.isEmpty()) return if (zh) "已经帮你处理好了～" else "All set!"
    val parts = executed.mapNotNull { (act, raw) ->
        if (raw.startsWith("PAUSED_SENTINEL")) return@mapNotNull if (zh) "已按守卫策略先暂停等你确认～" else "Paused for your one-tap approval."
        if (raw.startsWith("ERROR:")) return@mapNotNull if (zh) "这一步没成功：${raw.removePrefix("ERROR:").trim().take(80)}" else raw
        when (act.tool) {
            "add_routine" -> {
                val title = act.args["title"]?.toString()?.trim().orEmpty().ifBlank { if (zh) "提醒" else "reminder" }
                val iv = (act.args["intervalMinutes"] as? Number)?.toInt() ?: 0
                val h = (act.args["hour"] as? Number)?.toInt() ?: 9
                val m = (act.args["minute"] as? Number)?.toInt() ?: 0
                if (zh) {
                    if (iv > 0) "记下啦，每 $iv 分钟我会提醒你「$title」～"
                    else "记下啦，「$title」将在 ${DruleSchedulePlanner.formatHm(h, m)} 准时叫你～"
                } else {
                    if (iv > 0) "Got it — I'll check in every ${iv}m for \"$title\"."
                    else "Got it — scheduled \"$title\" for ${DruleSchedulePlanner.formatHm(h, m)}."
                }
            }
            "rename_self" -> {
                val nm = act.args["name"]?.toString()?.trim().orEmpty()
                if (zh) "好嘞，以后我就叫「$nm」啦～" else "Renamed to $nm!"
            }
            "save_memory" -> if (zh) "记住啦，已存进记忆本。" else "Saved to memory."
            "delete_routine" -> if (zh) "已经帮你删掉这条日程啦。" else "Routine deleted."
            "toggle_routine" -> if (zh) "已更新这条日程开关。" else "Routine updated."
            "write_workspace_file", "edit_workspace_file" -> {
                val p = act.args["path"]?.toString()?.trim().orEmpty()
                if (zh) "文件「$p」已经改好啦。" else "Updated $p."
            }
            "delete_workspace_file" -> {
                val p = act.args["path"]?.toString()?.trim().orEmpty()
                if (zh) "已删除「$p」。" else "Deleted $p."
            }
            "read_notifications", "summarize_notifications" -> if (zh) "通知已经帮你捋好啦。" else "Notifications reviewed."
            else -> null
        }
    }.distinct()
    return parts.joinToString("\n").ifBlank { if (zh) "已经帮你处理好了～" else "All set!" }
}
