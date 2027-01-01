package com.dra.app.vm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** One-shot prefill holder for Drule chat input (e.g. "Edit in chat" from Routine Detail Sheet). */
var drulePrefillInput by mutableStateOf("")

fun consumeDrulePrefillInput(): String {
    val value = drulePrefillInput
    if (value.isNotEmpty()) drulePrefillInput = ""
    return value
}

fun AppState.prefillDruleChatEdit(routine: DruleRoutine) {
    val zh = isZh()
    val sched = when {
        routine.intervalMinutes > 0 -> if (zh) "每 ${routine.intervalMinutes} 分钟" else "every ${routine.intervalMinutes}m"
        routine.oneShot -> if (zh) "${DruleSchedulePlanner.formatHm(routine.hour, routine.minute)}（单次）" else "${DruleSchedulePlanner.formatHm(routine.hour, routine.minute)} (once)"
        else -> DruleSchedulePlanner.formatHm(routine.hour, routine.minute)
    }
    val draft = if (zh) {
        "帮我修改例程「${routine.title}」（当前：$sched，id=${routine.id}）："
    } else {
        "Help me edit routine \"${routine.title}\" (currently: $sched, id=${routine.id}): "
    }
    drulePrefillInput = draft
    runCatching {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("drule_routine_edit", draft))
    }
    showToast(if (zh) "已填入聊天草稿，可直接继续补充" else "Edit prompt ready in chat")
}

/** Handles a 1-tap selection on an inline Muse-style dashed decision card inside Drule's chat feed. */
fun AppState.selectDruleChoice(
    feedItemId: String,
    cardId: String,
    option: com.dra.app.harness.DruleChoiceOption
) {
    var shouldLog = false
    var cardPrompt = ""
    var alreadySelected = false
    app.drule.update { cur ->
        cur.copy(
            feed = cur.feed.map { item ->
                if (item.id != feedItemId) item else item.copy(
                    cards = item.cards.map { c ->
                        if (c is DruleCard.ChoiceCard && c.id == cardId) {
                            if (c.selectedOptionId.isNotBlank()) {
                                alreadySelected = true
                                c
                            } else {
                                shouldLog = c.recordApproval
                                cardPrompt = c.prompt
                                c.copy(selectedOptionId = option.id)
                            }
                        } else c
                    }
                )
            },
            sideChats = cur.sideChats.map { sc ->
                if (sc.messages.none { it.id == feedItemId }) sc else sc.copy(
                    messages = sc.messages.map { m ->
                        if (m.id != feedItemId) m else m.copy(
                            cards = m.cards.map { c ->
                                if (c is DruleCard.ChoiceCard && c.id == cardId) {
                                    if (c.selectedOptionId.isNotBlank()) {
                                        alreadySelected = true
                                        c
                                    } else {
                                        shouldLog = c.recordApproval
                                        cardPrompt = c.prompt
                                        c.copy(selectedOptionId = option.id)
                                    }
                                } else c
                            }
                        )
                    }
                )
            }
        )
    }
    if (alreadySelected) return
    val zh = isZh()
    // Handle inline local memory decision chips without sending a fake user message
    when {
        option.id == "mem_skip" -> {
            refreshDrule()
            showToast(if (zh) "已忽略" else "Ignored")
            return
        }
        option.id.startsWith("mem_replace|") || option.id.startsWith("mem_add|") -> {
            val parts = option.id.split("|", limit = 5)
            val isReplace = parts[0] == "mem_replace"
            val kind = DruleMemoryV2.normalizeKind(runCatching { java.net.URLDecoder.decode(parts.getOrElse(1) { "fact" }, "UTF-8") }.getOrDefault("fact"))
            val conflictId = runCatching { java.net.URLDecoder.decode(parts.getOrElse(2) { "" }, "UTF-8") }.getOrDefault("")
            val title = runCatching { java.net.URLDecoder.decode(parts.getOrElse(3) { "" }, "UTF-8") }.getOrDefault("")
            val detail = runCatching { java.net.URLDecoder.decode(parts.getOrElse(4) { "" }, "UTF-8") }.getOrDefault("")
            val now = System.currentTimeMillis()
            if (title.isNotBlank()) {
                val targetId = if (isReplace && conflictId.isNotBlank()) conflictId else "dm_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}"
                val existing = app.drule.snapshot().memories.firstOrNull { it.id == targetId }
                val saved = DruleMemoryItem(
                    id = targetId,
                    kind = kind,
                    title = title.take(120),
                    detail = detail.take(1200),
                    updatedAt = now,
                    source = "user_chat",
                    confidence = 0.95f,
                    lastUsedAt = now,
                    pinned = existing?.pinned ?: false,
                    workspaceId = existing?.workspaceId ?: activeWorkspace.id,
                    tags = existing?.tags.orEmpty()
                )
                app.drule.update { cur ->
                    val nextMems = listOf(saved) + cur.memories.filterNot { it.id == targetId }
                    cur.copy(memories = nextMems)
                }
                runCatching { syncDruleBrainMemoriesAndGoals() }
                showToast(
                    if (isReplace) (if (zh) "已覆盖旧记忆：$title" else "Replaced memory: $title")
                    else (if (zh) "已记住：$title" else "Saved memory: $title")
                )
            }
            refreshDrule()
            return
        }
    }
    refreshDrule()
    if (shouldLog) {
        recordDruleApproval(
            title = option.label.take(64),
            detail = cardPrompt.ifBlank { option.reply }.take(180),
            scope = "once",
            decision = "allowed",
            toolName = "user_decision",
            targetKey = cardId
        )
    }
    if (option.reply.isNotBlank()) sendDruleChatMessage(option.reply)
}

/**
 * Full real tool-execution engine for Drule (Muse-grade assistant) plus Muse Control Center
 * helpers (activity timeline, custom routines, live notification pull, identity & avatar).
 */
internal fun AppState.recordDruleActivity(
    title: String,
    summary: String,
    status: String = "running",
    iconKind: String = "task",
    initialStep: String = ""
): String {
    val id = "act_${System.currentTimeMillis().toString(36)}_${(Math.random() * 9999).toInt()}"
    val now = System.currentTimeMillis()
    val seedSteps = if (initialStep.isNotBlank() || status == "running") {
        listOf(
            DruleActivityStep(
                id = "st_${now.toString(36)}_0",
                label = initialStep.ifBlank { summary }.ifBlank { title }.take(80),
                status = status,
                ts = now
            )
        )
    } else emptyList()
    app.drule.update { cur ->
        cur.copy(activities = (listOf(DruleActivityEntry(id, now, title.take(80), summary.take(280), status, iconKind, seedSteps)) + cur.activities).take(150))
    }
    scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
    return id
}

internal fun AppState.appendDruleActivityStep(
    actId: String,
    label: String,
    detail: String = "",
    status: String = "running",
    completePrevious: Boolean = true
) {
    if (actId.isBlank()) return
    val now = System.currentTimeMillis()
    val step = DruleActivityStep(
        id = "st_${now.toString(36)}_${(Math.random() * 999).toInt()}",
        label = label.take(80),
        detail = detail.take(180),
        status = status,
        ts = now
    )
    app.drule.update { cur ->
        cur.copy(activities = cur.activities.map { a ->
            if (a.id != actId) a else {
                val prev = if (completePrevious) {
                    a.steps.map { if (it.status == "running") it.copy(status = "done") else it }
                } else a.steps
                a.copy(
                    summary = if (status == "running") label.take(120) else a.summary,
                    steps = (prev + step).takeLast(16)
                )
            }
        })
    }
    scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
}

internal fun AppState.finishDruleActivity(id: String, summary: String, ok: Boolean = true) {
    if (id.isBlank()) return
    val now = System.currentTimeMillis()
    app.drule.update { cur ->
        cur.copy(activities = cur.activities.map { a ->
            if (a.id != id) a else {
                val settled = a.steps.mapIndexed { idx, st ->
                    if (st.status == "running") {
                        val isLast = idx == a.steps.lastIndex
                        st.copy(
                            status = if (ok) "done" else "error",
                            detail = if (isLast && st.detail.isBlank()) summary.take(120) else st.detail
                        )
                    } else st
                }
                val finalSteps = if (settled.isEmpty() && summary.isNotBlank()) {
                    listOf(DruleActivityStep("st_${now.toString(36)}_f", summary.take(80), status = if (ok) "done" else "error", ts = now))
                } else settled
                a.copy(summary = summary.take(280), status = if (ok) "done" else "error", steps = finalSteps)
            }
        })
    }
    scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
}

fun AppState.setDruleSandboxMode(mode: SandboxMode) {
    updateDruleConfig { it.copy(sandboxMode = mode.wireId) }
    val lbl = if (isZh()) mode.labelZh else mode.labelEn
    showToast(if (isZh()) "${druleState.config.assistantName} 权限已设为：$lbl" else "Access set to: $lbl")
}

fun AppState.druleBrainDir(): File = DruleBrainDocs.brainDir(ctx.filesDir)

internal fun AppState.buildSpacesSummaryForDocs(): String {
    val activeId = app.drule.snapshot().config.activeSpaceId
    val spaces = runCatching { app.spaces.list() }.getOrDefault(emptyList())
    if (spaces.isEmpty()) return ""
    return spaces.take(6).joinToString("\n") { sp ->
        val mark = if (sp.id == activeId) "★" else "•"
        val open = sp.items.count { !it.done }
        "$mark ${sp.title} — ${sp.subtitle.take(60)}（未完成 $open 项）"
    }
}

fun AppState.ensureDruleBrainDocsSeeded() {
    val zh = isZh()
    val snap = app.drule.snapshot()
    val cfg = snap.config
    // Self-heal stale pre-v1.5.0 self-references inside customPersona (e.g. `自称奶龙` after rename to `Drule`).
    val legacyNames = if (!cfg.assistantName.equals("奶龙", ignoreCase = true)) setOf("奶龙") else emptySet()
    val healedPersona = DruleBrainDocs.rewriteSelfReferences(cfg.customPersona, legacyNames, cfg.assistantName)
    if (healedPersona != cfg.customPersona) {
        updateDruleConfig { it.copy(customPersona = healedPersona) }
        runCatching {
            DruleBrainDocs.syncIdentityIntoSoul(
                dir = druleBrainDir(),
                oldName = "奶龙",
                newName = cfg.assistantName,
                userCallName = cfg.userCallName,
                toneStyle = cfg.toneStyle,
                customPersona = healedPersona,
                zh = zh
            )
        }
    }
    DruleBrainDocs.ensureSeeded(druleBrainDir(), app.drule.snapshot(), buildSpacesSummaryForDocs(), zh = zh)
}

fun AppState.syncDruleBrainMemoriesAndGoals() {
    val zh = isZh()
    val snap = app.drule.snapshot()
    val dir = druleBrainDir()
    DruleBrainDocs.syncMemoriesIntoDoc(dir, snap.memories, zh = zh)
    DruleBrainDocs.syncGoalsIntoDoc(dir, snap.watchers, snap.routines, buildSpacesSummaryForDocs(), zh = zh)
}

fun AppState.updateDruleIdentity(assistantName: String? = null, userCallName: String? = null, toneStyle: String? = null, customPersona: String? = null) {
    val zh = isZh()
    val beforeCfg = app.drule.snapshot().config
    val nextName = assistantName?.trim()?.takeIf(String::isNotBlank) ?: beforeCfg.assistantName
    val nextCall = userCallName?.trim() ?: beforeCfg.userCallName
    val nextTone = toneStyle?.takeIf { it in setOf("calm", "crisp", "warm") } ?: beforeCfg.toneStyle
    val rawPersona = customPersona?.trim() ?: beforeCfg.customPersona
    // Atomically sync SOUL.md & rewrite conflicting self-references (`自称奶龙` -> `自称DD`) so renaming never splits identity!
    val cleanedPersona = runCatching {
        DruleBrainDocs.syncIdentityIntoSoul(
            dir = druleBrainDir(),
            oldName = beforeCfg.assistantName,
            newName = nextName,
            userCallName = nextCall,
            toneStyle = nextTone,
            customPersona = rawPersona,
            zh = zh
        )
    }.getOrDefault(rawPersona)
    updateDruleConfig { cfg ->
        cfg.copy(
            assistantName = nextName,
            userCallName = nextCall,
            toneStyle = nextTone,
            customPersona = cleanedPersona
        )
    }
}

fun AppState.recordDruleApproval(
    title: String,
    detail: String,
    scope: String,
    decision: String,
    toolName: String = "",
    targetKey: String = ""
) {
    val now = System.currentTimeMillis()
    val rec = DruleApprovalRecord(
        id = "apr_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
        ts = now,
        title = title.trim().ifBlank { toolName.ifBlank { if (isZh()) "权限审批" else "Approval" } }.take(80),
        detail = detail.trim().take(280),
        scope = scope.trim().ifBlank { "once" }.take(24),
        decision = decision.trim().ifBlank { "allowed" }.take(24),
        toolName = toolName.trim().take(64),
        targetKey = targetKey.trim().take(160)
    )
    app.drule.update { cur ->
        cur.copy(approvals = (listOf(rec) + cur.approvals).take(120))
    }
    this.scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
}

fun AppState.revokeDruleApproval(id: String) {
    val cleanId = id.trim()
    if (cleanId.isBlank()) return
    var removed: DruleApprovalRecord? = null
    app.drule.update { cur ->
        val hit = cur.approvals.firstOrNull { it.id == cleanId } ?: return@update cur
        removed = hit
        cur.copy(approvals = cur.approvals.filterNot { it.id == cleanId })
    }
    val hit = removed ?: return
    val zh = isZh()
    recordDruleActivity(
        title = if (zh) "已撤销授权" else "Revoked approval",
        summary = hit.title.ifBlank { hit.toolName }.take(120),
        status = "done",
        iconKind = "sentinel"
    )
    refreshDrule()
    showToast(if (zh) "已撤销该条授权记录" else "Approval revoked")
}

// ── Standalone Side-Chats (shared Brain Docs + KernelCapabilityRegistry tools) ──

fun AppState.createDruleSideChat(title: String = ""): DruleSideChat {
    val now = System.currentTimeMillis()
    val id = "sc_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}"
    val created = DruleSideChat(
        id = id,
        targetKind = "standalone",
        targetId = id,
        title = title.trim().ifBlank { if (isZh()) "新支线对话" else "New side chat" }.take(80),
        messages = emptyList(),
        updatedAt = now,
        pinned = false
    )
    app.drule.update { cur ->
        val combined = (listOf(created) + cur.sideChats)
            .sortedWith(compareByDescending<DruleSideChat> { it.pinned }.thenByDescending { it.updatedAt })
            .take(40)
        cur.copy(sideChats = combined)
    }
    refreshDrule()
    return created
}

fun AppState.togglePinDruleSideChat(chatId: String) {
    val cleanId = chatId.trim()
    if (cleanId.isBlank()) return
    var matched = false
    app.drule.update { cur ->
        if (cur.sideChats.none { it.id == cleanId }) cur
        else {
            matched = true
            cur.copy(
                sideChats = cur.sideChats.map {
                    if (it.id == cleanId) it.copy(pinned = !it.pinned) else it
                }.sortedWith(compareByDescending<DruleSideChat> { it.pinned }.thenByDescending { it.updatedAt })
            )
        }
    }
    if (matched) refreshDrule()
}

fun AppState.stopDruleSideChat(chatId: String) {
    val cleanId = chatId.trim()
    if (cleanId.isBlank()) return
    druleSideCancelFlags[cleanId]?.set(true)
    druleSideRunGens.computeIfAbsent(cleanId) { AtomicLong(0L) }.incrementAndGet()
    app.gateway.cancelSession("drule_side_$cleanId")
    app.backends.abortTurn("drule_side_$cleanId")
    druleSideRunningIds = druleSideRunningIds - cleanId
    druleSideStreamingText = druleSideStreamingText - cleanId
    druleSideLiveStepLabel = druleSideLiveStepLabel - cleanId
    druleSideLiveToolKind = druleSideLiveToolKind - cleanId
}

fun AppState.deleteDruleSideChat(chatId: String) {
    val cleanId = chatId.trim()
    if (cleanId.isBlank()) return
    var matched = false
    app.drule.update { cur ->
        val next = cur.sideChats.filterNot { it.id == cleanId }
        if (next.size == cur.sideChats.size) cur
        else {
            matched = true
            cur.copy(sideChats = next)
        }
    }
    if (matched) {
        stopDruleSideChat(cleanId)
        if (activeDruleSideChatId == cleanId) activeDruleSideChatId = null
        refreshDrule()
        showToast(if (isZh()) "已删除支线对话" else "Side chat deleted")
    }
}

fun AppState.postDruleSideChatSummaryToMain(chatId: String) {
    val cleanId = chatId.trim()
    val sc = app.drule.snapshot().sideChats.firstOrNull { it.id == cleanId } ?: return
    val last = sc.messages.lastOrNull { it.role == "drule" } ?: sc.messages.lastOrNull() ?: return
    val zh = isZh()
    val item = DruleFeedItem(
        id = "df_sc_${System.currentTimeMillis().toString(36)}",
        source = DruleSourceType.USER_CHAT,
        leadText = if (zh) "来自支线对话「${sc.title}」的结论：\n\n${last.text}" else "Summary from side chat \"${sc.title}\":\n\n${last.text}"
    )
    app.drule.update { cur -> cur.copy(feed = cur.feed + item) }
    refreshDrule()
    showToast(if (zh) "已回填到主对话" else "Posted summary to main chat")
}

fun AppState.sendDruleSideChatMessage(
    chatId: String,
    text: String,
    quotePrefix: String = "",
    attachTargetId: String = "",
    onDone: () -> Unit = {}
) {
    val sc = app.drule.snapshot().sideChats.firstOrNull { it.id == chatId.trim() }
    val pendingNow = if (attachTargetId.isNotBlank()) pendingAttachmentsFor(attachTargetId) else emptyList()
    val clean = text.trim()
    if ((clean.isBlank() && pendingNow.isEmpty()) || sc == null || sc.id in druleSideRunningIds) {
        onDone()
        return
    }
    val attachments = if (attachTargetId.isNotBlank()) takePendingAttachments(attachTargetId) else emptyList()
    val zh = isZh()
    val userDisplay = if (clean.isNotBlank()) clean else if (zh) "请查看我上传的附件并给出整理或建议。" else "Please review these attachments."
    val effectivePrompt = if (quotePrefix.isNotBlank() && sc.messages.isEmpty()) {
        "[引用内容]\n${quotePrefix.take(400)}\n\n$userDisplay"
    } else userDisplay
    val userNow = System.currentTimeMillis()
    val userMsg = DruleSideChatMessage(
        id = "scm_${userNow.toString(36)}_u",
        role = "user",
        text = userDisplay,
        ts = userNow,
        attachments = attachments
    )
    val shouldAutoTitle = sc.targetKind == "standalone" &&
        sc.messages.isEmpty() &&
        sc.title in setOf("新支线对话", "New side chat", sc.id)
    app.drule.update { cur ->
        cur.copy(
            sideChats = cur.sideChats.map {
                if (it.id == sc.id) {
                    it.copy(
                        title = if (shouldAutoTitle) userDisplay.take(24) else it.title,
                        messages = (it.messages + userMsg).takeLast(60),
                        updatedAt = userNow
                    )
                } else it
            }.sortedWith(compareByDescending<DruleSideChat> { it.pinned }.thenByDescending { it.updatedAt })
        )
    }

    val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
    val runGen = druleSideRunGens.computeIfAbsent(sc.id) { AtomicLong(0L) }.incrementAndGet()
    druleSideCancelFlags[sc.id] = cancel
    druleSideRunningIds = druleSideRunningIds + sc.id
    druleSideStreamingText = druleSideStreamingText - sc.id
    druleSideLiveStepLabel = druleSideLiveStepLabel - sc.id
    druleSideLiveToolKind = druleSideLiveToolKind - sc.id
    refreshDrule()

    scope.launch(Dispatchers.IO) {
        val sessionTag = "drule_side_${sc.id}"
        val wsId = activeWorkspace.id
        val cfgNow = app.drule.snapshot().config
        val streamLock = Any()
        val streamBuf = StringBuilder()
        val lastTextPush = AtomicLong(0L)
        var replyText = ""
        var usedTok = 0
        val turnFileChanges = ArrayList<TurnFileChange>()
        val extraCards = ArrayList<DruleCard>()
        val turnReceipts = ArrayList<DruleActionReceipt>()

        fun isAlive(): Boolean =
            !cancel.get() && druleSideRunGens[sc.id]?.get() == runGen && sc.id in druleSideRunningIds

        fun pushText(delta: String) {
            if (delta.isEmpty() || cancel.get()) return
            val now = System.currentTimeMillis()
            val cleanStream = synchronized(streamLock) {
                streamBuf.append(delta)
                val noMind = DruleMindEngine.extractMindPatch(streamBuf.toString()).first
                DruleCardCodec.stripPartialCardFence(noMind)
            }
            val prev = lastTextPush.get()
            if (prev == 0L || (now - prev) >= 36L) {
                lastTextPush.set(now)
                scope.launch(Dispatchers.Main.immediate) {
                    if (isAlive()) druleSideStreamingText = druleSideStreamingText + (sc.id to cleanStream)
                }
            }
        }

        fun pushStep(toolName: String, title: String, done: Boolean) {
            val kind = druleLiveStepKindFor(toolName)
            val label = druleFriendlyStepLabel(toolName, title, zh)
            scope.launch(Dispatchers.Main.immediate) {
                if (isAlive()) {
                    druleSideLiveToolKind = druleSideLiveToolKind + (sc.id to kind)
                    druleSideLiveStepLabel = if (done) druleSideLiveStepLabel - sc.id else druleSideLiveStepLabel + (sc.id to label)
                }
            }
        }

        try {
            ensureDruleBrainDocsSeeded()
            val brainBundle = DruleBrainDocs.buildPromptBundle(druleBrainDir())
            val connectedCtx = buildDruleConnectedContext(zh, query = effectivePrompt)
            val quotaCtx = formatAllQuotasSummary(zh)
            val attachCtx = buildAttachmentContextSuffix(attachments, wsId)
            val (bKey, pId, mId) = resolveDruleBackendTargetTriple()
            val sideTitle = app.drule.snapshot().sideChats.firstOrNull { it.id == sc.id }?.title ?: sc.title
            val sideHistoryMsgs = app.drule.snapshot().sideChats.firstOrNull { it.id == sc.id }?.messages.orEmpty()
            val isByok = bKey == "drawork"
            val toolInstructions = if (isByok) {
                "Side chat \"$sideTitle\" shares the full 52 built-in Drawork tools + all `drule_*`, `github_*`, `calendar_*`, `space_*`, `connector_*` tools. Call tools directly before claiming any mutation succeeded."
            } else {
                "Side chat \"$sideTitle\" shares Brain Docs and all native Drawork MCP tools (`drule_*`, `github_*`, `calendar_*`, `space_*`, `connector_*`, `get_location`, `web_*`). Or output ONE ```drule-actions JSON array first. Never claim a mutation succeeded without OK:."
            }
            val sys = DruleMuseBrain.buildMuseSystemPrompt(
                assistantName = cfgNow.assistantName,
                userCallName = cfgNow.userCallName,
                toneStyle = cfgNow.toneStyle,
                nowStamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm (EEE)", java.util.Locale.getDefault()).format(java.util.Date()),
                sandboxMode = cfgNow.sandboxMode,
                brainBundle = brainBundle,
                connectedCtx = connectedCtx,
                quotaCtx = quotaCtx,
                attachCtx = buildString {
                    append("Focused standalone side chat: \"$sideTitle\". History is isolated from the main feed while Brain Docs, tools, and permissions remain identical.")
                    if (attachCtx.isNotBlank()) append("\n").append(attachCtx)
                },
                toolInstructions = toolInstructions
            )

            if (bKey.isBlank()) {
                replyText = if (zh) "尚未连接可用模型。" else "No connected model yet."
            } else if (isByok) {
                val prov = resolveByokProviderFor(pId, mId)
                if (prov == null) {
                    replyText = if (zh) "未配置 API Key。" else "No API Key configured."
                } else {
                    val effModel = mId.takeIf { it.isNotBlank() && it in prov.models } ?: prov.models.firstOrNull().orEmpty()
                    val url = ByokStore.normBase(prov.baseUrl) + when (prov.apiProtocol) {
                        "anthropic-messages", "openai-responses" -> ""
                        else -> "/chat/completions"
                    }
                    val mCfg = prov.configFor(effModel)
                    val (_, effMax) = prov.effectiveLimits(effModel)
                    val ep = LlmEndpointConfig(
                        url = url,
                        fallbackUrl = "",
                        apiKeyOrBearer = prov.apiKey,
                        protocol = prov.apiProtocol,
                        modelId = effModel,
                        effort = effectiveCloudEffort(),
                        maxTokens = if (effMax > 0) effMax else 4096,
                        deviceId = "open",
                        reasoningEffortMap = if (mCfg.reasoningOn) mCfg.reasoningEfforts else emptyMap()
                    )
                    val priorMsgs = sideHistoryMsgs.dropLast(1).takeLast(14)
                    val fullHistory = ArrayList<Map<String, Any?>>()
                    priorMsgs.forEach { m ->
                        fullHistory.add(mapOf("role" to if (m.role == "user") "user" else "assistant", "content" to m.text.take(2000)))
                    }
                    val userMsgContent: Any = if (attachments.isNotEmpty()) {
                        val parts = ArrayList<Map<String, Any?>>()
                        parts.add(mapOf("type" to "text", "text" to effectivePrompt))
                        attachments.forEach { rel ->
                            val ext = rel.substringAfterLast('.', "").lowercase()
                            if (ext in setOf("png", "jpg", "jpeg", "webp", "gif")) {
                                encodeWorkspaceImageDataUrl(rel, wsId)?.let { dataUrl ->
                                    parts.add(mapOf("type" to "image_url", "image_url" to mapOf("url" to dataUrl)))
                                }
                            }
                        }
                        if (parts.size > 1) parts else effectivePrompt
                    } else effectivePrompt
                    fullHistory.add(mapOf("role" to "user", "content" to userMsgContent))
                    val druleSchemas = buildDruleCustomToolSchemas(zh)
                    val druleToolNames = druleSchemas.mapNotNull { (it["function"] as? Map<*, *>)?.get("name")?.toString() }.toSet()
                    val sideCb = object : HarnessCallbacks {
                        override fun currentTier() = app.drule.snapshot().config.sandboxMode
                        override fun isDesktopPaired() = false
                        override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "unsupported", "Desktop bridge unavailable in Drule")
                        override fun requestApproval(req: PendingApproval): ApprovalOutcome {
                            val argsMap = runCatching { JsonCodec.parseMap(req.detail) }.getOrDefault(emptyMap())
                            val mappedTool = when (req.tool) {
                                "delete_file" -> "delete_workspace_file"
                                "write_file" -> "write_workspace_file"
                                "edit_file" -> "edit_workspace_file"
                                else -> req.tool
                            }
                            freezeAndNotifySentinel(
                                taskTitle = req.title.ifBlank { req.tool },
                                toolName = mappedTool,
                                targetSummary = req.paths.firstOrNull().orEmpty().ifBlank { req.detail.take(120) },
                                args = argsMap,
                                workspaceId = wsId,
                                cardsOut = extraCards
                            )
                            return ApprovalOutcome.DENY
                        }
                        override fun askUserQuestion(question: String) = "Skipped in side chat"
                        override fun onTodosUpdated(todos: List<SessionTodo>) {}
                        override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                        override fun onProcessStep(step: ProcessStep) {
                            pushStep(step.toolName, step.title, step.done)
                        }
                        override fun onStreamDelta(textChunk: String) = pushText(textChunk)
                        override fun onReasoningDelta(reasonChunk: String) {}
                        override fun onWorkspaceFileWritten(path: String) {
                            turnFileChanges.add(TurnFileChange(path = path, op = "modify"))
                        }
                    }
                    val opts = HarnessTurnOptions(
                        systemPromptOverride = sys,
                        toolSchemaFilter = null,
                        extraToolSchemas = druleSchemas,
                        extraToolHandler = { name, args ->
                            if (name in druleToolNames) {
                                val rawAct = name.removePrefix("drule_")
                                val out = executeDruleAction(DruleActionCall(rawAct, args), wsId, zh, turnFileChanges, extraCards, turnReceipts)
                                ToolOutput(ok = !out.startsWith("ERROR:"), step = rawAct, body = out)
                            } else null
                        },
                        allowedToolNamesOverride = null,
                        disableMainLedgerAndTasks = true,
                        disableOverlay = true,
                        maxRoundsOverride = 10
                    )
                    val res = app.harness.runTurn(
                        endpoint = ep,
                        history = fullHistory,
                        lang = if (zh) "zh" else "en",
                        cb = sideCb,
                        sessionId = sessionTag,
                        workspaceId = wsId,
                        turnId = "sc_$userNow",
                        contextCharBudget = effectiveContextWindow().coerceIn(24_000, 120_000),
                        turnOptions = opts
                    )
                    usedTok += res.usage.totalTokens
                    if (res.error.isNotBlank() && res.content.isBlank()) {
                        replyText = res.error.take(240)
                    } else {
                        val (contentNoAct, fallbackActs) = DruleCardCodec.extractActions(res.content)
                        val fallbackExecuted = ArrayList<Pair<DruleActionCall, String>>()
                        if (!cancel.get()) {
                            for (act in fallbackActs) {
                                fallbackExecuted.add(act to executeDruleAction(act, wsId, zh, turnFileChanges, extraCards, turnReceipts))
                            }
                        }
                        val workText = if (fallbackActs.isNotEmpty()) contentNoAct else res.content
                        val moodTag = DruleCardCodec.extractMood(workText)
                        if (moodTag != null) druleCurrentMood = moodTag
                        val (leadPart, cardsPart) = DruleCardCodec.extractFromAssistantText(workText)
                        extraCards.addAll(cardsPart)
                        val stripped = DruleCardCodec.stripPartialCardFence(leadPart.ifBlank { workText }).trim()
                        replyText = if (fallbackExecuted.isNotEmpty() && stripped.isBlank()) {
                            humanizeDruleActions(fallbackExecuted, zh)
                        } else stripped
                    }
                }
            } else {
                val oid = OfficialBackendId.fromWireId(bKey)
                val ext = app.backends.stateOf(oid)
                val effModel = mId.ifBlank { ext.selectedModelId }
                val transcript = sideHistoryMsgs.dropLast(1).takeLast(12).joinToString("\n") { m ->
                    "${if (m.role == "user") "User" else cfgNow.assistantName}: ${m.text.take(800)}"
                }
                var cliPrompt = "$sys\n\n[Side chat transcript]\n$transcript\n\n[Current request]\n$effectivePrompt"
                val executed = ArrayList<Pair<DruleActionCall, String>>()
                val approveBridge: (PendingApproval) -> ApprovalOutcome = { req ->
                    runBlocking { requestApprovalSync(sessionTag, req) }
                }
                val mcpBucket = DruleMcpTurnCollector.begin(sessionTag, wsId)
                try {
                    for (round in 0..5) {
                        if (cancel.get()) break
                        val r = app.backends.runTurn(
                            backendId = oid,
                            modelId = effModel,
                            prompt = cliPrompt,
                            conversationBridge = "",
                            accessTier = app.drule.snapshot().config.sandboxMode,
                            sessionId = sessionTag,
                            turnId = "sc_${userNow}_$round",
                            onTextDelta = { d -> pushText(d) },
                            onReasoningDelta = {},
                            onStep = { step -> pushStep(step.toolName, step.title, step.done) },
                            workspaceId = wsId,
                            effortLevel = effectiveCloudEffort(),
                            onApprovalRequest = approveBridge
                        )
                        usedTok += r.usage.totalTokens
                        if (!r.ok && r.content.isBlank()) {
                            replyText = if (executed.isNotEmpty() || mcpBucket.executed.isNotEmpty()) {
                                humanizeDruleActions(executed + mcpBucket.executed, zh)
                            } else r.error.ifBlank { if (zh) "执行失败" else "Backend failed" }
                            break
                        }
                        val (noAct, acts) = DruleCardCodec.extractActions(r.content)
                        val moodTag = DruleCardCodec.extractMood(noAct)
                        if (moodTag != null) druleCurrentMood = moodTag
                        val (leadPart, cardsPart) = DruleCardCodec.extractFromAssistantText(noAct)
                        extraCards.addAll(cardsPart)
                        if (acts.isEmpty()) {
                            replyText = DruleCardCodec.stripPartialCardFence(leadPart.ifBlank { noAct }).trim()
                            break
                        }
                        val results = ArrayList<String>()
                        for (act in acts) {
                            val execOut = executeDruleAction(act, wsId, zh, turnFileChanges, extraCards, turnReceipts)
                            executed.add(act to execOut)
                            results.add("[${act.tool}] -> $execOut")
                        }
                        synchronized(streamLock) { streamBuf.clear() }
                        scope.launch(Dispatchers.Main.immediate) {
                            if (isAlive()) druleSideStreamingText = druleSideStreamingText - sc.id
                        }
                        cliPrompt = "Actions finished. Summarize the real results clearly without '[tool] ->' debug text.\n" + results.joinToString("\n")
                        if (round == 5) {
                            replyText = DruleCardCodec.stripPartialCardFence(leadPart).trim().ifBlank {
                                humanizeDruleActions(executed + mcpBucket.executed, zh)
                            }
                        }
                    }
                } finally {
                    DruleMcpTurnCollector.end(sessionTag)?.let { b ->
                        turnFileChanges.addAll(b.fileChanges)
                        extraCards.addAll(b.cards)
                        turnReceipts.addAll(b.receipts)
                    }
                }
            }
        } catch (t: Throwable) {
            val partial = synchronized(streamLock) { DruleCardCodec.stripPartialCardFence(streamBuf.toString()).trim() }
            replyText = partial.ifBlank {
                if (zh) "支线执行失败：${t.message.orEmpty().take(160)}" else "Side chat error: ${t.message.orEmpty().take(160)}"
            }
        }

        try {
            if (!cancel.get() && druleSideRunGens[sc.id]?.get() == runGen) {
                val (mindStripped, _) = DruleMindEngine.extractMindPatch(replyText)
                val safeReply = DruleCardCodec.stripPartialCardFence(mindStripped).trim()
                    .ifBlank { if (extraCards.isNotEmpty()) "" else if (zh) "已完成。" else "Done." }
                val botNow = System.currentTimeMillis()
                val botMsg = DruleSideChatMessage(
                    id = "scm_${botNow.toString(36)}_a",
                    role = "drule",
                    text = safeReply,
                    ts = botNow,
                    tokensUsed = usedTok,
                    cards = extraCards.toList(),
                    receipts = turnReceipts.toList()
                )
                app.drule.update { cur ->
                    var nextFeed = cur.feed
                    val sentinelCards = extraCards.filterIsInstance<DruleCard.SentinelGateCard>()
                    if (sentinelCards.isNotEmpty()) {
                        nextFeed = nextFeed + DruleFeedItem(
                            id = "df_sc_sent_${botNow.toString(36)}",
                            source = DruleSourceType.USER_CHAT,
                            leadText = if (zh) "支线「${sc.title}」请求敏感操作确认：" else "Side chat \"${sc.title}\" paused for approval:",
                            cards = sentinelCards,
                            fileChanges = turnFileChanges.distinctBy { it.path },
                            receipts = turnReceipts.toList()
                        )
                    }
                    cur.copy(
                        feed = nextFeed,
                        sideChats = cur.sideChats.map {
                            if (it.id == sc.id) it.copy(messages = (it.messages + botMsg).takeLast(60), updatedAt = botNow) else it
                        }.sortedWith(compareByDescending<DruleSideChat> { it.pinned }.thenByDescending { it.updatedAt })
                    )
                }
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                if (druleSideRunGens[sc.id]?.get() == runGen) {
                    druleSideRunningIds = druleSideRunningIds - sc.id
                    druleSideStreamingText = druleSideStreamingText - sc.id
                    druleSideLiveStepLabel = druleSideLiveStepLabel - sc.id
                    druleSideLiveToolKind = druleSideLiveToolKind - sc.id
                    refreshDrule()
                }
                onDone()
            }
        }
    }
}

// ── Portable Import / Export (Muse & cross-assistant compatible) ─────────

fun AppState.importExternalAssistantText(raw: String, overwrite: Boolean): String {
    val zh = isZh()
    val snap = app.drule.snapshot()
    val preview = DrulePortability.parseExternalAssistantBundle(raw, snap.memories)
    val hasAnything = preview.sourceFormat != "empty" && (
        preview.assistantName.isNotBlank() ||
            preview.userCallName.isNotBlank() ||
            preview.soulMarkdown.isNotBlank() ||
            preview.userMarkdown.isNotBlank() ||
            preview.goalsMarkdown.isNotBlank() ||
            preview.journalMarkdown.isNotBlank() ||
            preview.memories.isNotEmpty() ||
            preview.routines.isNotEmpty()
        )
    if (!hasAnything) {
        val msg = if (zh) "未识别到可导入的助理设定、记忆或例程" else "No importable persona, memories, or routines found"
        showToast(msg)
        return msg
    }

    ensureDruleBrainDocsSeeded()
    DruleBrainDocs.mergeImportedDocs(druleBrainDir(), preview, overwrite)

    var addedMemories = 0
    var skippedMemories = 0
    var addedRoutines = 0
    var skippedRoutines = 0
    var renamedFrom = ""
    var renamedTo = ""

    app.drule.update { cur ->
        var nextCfg = cur.config
        if (preview.assistantName.isNotBlank() && (overwrite || cur.config.assistantName.equals("Drule", ignoreCase = true))) {
            renamedFrom = cur.config.assistantName
            renamedTo = sanitizeAssistantName(preview.assistantName).ifBlank { cur.config.assistantName }
            nextCfg = nextCfg.copy(assistantName = renamedTo)
        }
        if (preview.userCallName.isNotBlank() && (overwrite || cur.config.userCallName.isBlank())) {
            nextCfg = nextCfg.copy(userCallName = preview.userCallName.take(32))
        }

        val memList = cur.memories.toMutableList()
        for (cand in preview.memories) {
            val conflict = DruleMemoryV2.findConflict(memList, cand.kind, cand.title, cand.detail)
            if (conflict == null) {
                memList.add(0, cand)
                addedMemories++
            } else if (overwrite) {
                val idx = memList.indexOfFirst { it.id == conflict.id }
                if (idx >= 0) memList[idx] = cand.copy(id = conflict.id)
                addedMemories++
            } else {
                skippedMemories++
            }
        }

        val rtList = cur.routines.toMutableList()
        for (rt in preview.routines) {
            val existingIdx = rtList.indexOfFirst {
                it.id == rt.id || it.title.equals(rt.title, ignoreCase = true)
            }
            if (existingIdx < 0) {
                rtList.add(0, rt)
                addedRoutines++
            } else if (overwrite) {
                rtList[existingIdx] = rt.copy(id = rtList[existingIdx].id)
                addedRoutines++
            } else {
                skippedRoutines++
            }
        }

        cur.copy(
            config = nextCfg,
            memories = memList,
            routines = rtList
        )
    }

    if (renamedTo.isNotBlank() && renamedTo != renamedFrom) {
        val afterCfg = app.drule.snapshot().config
        runCatching {
            DruleBrainDocs.syncIdentityIntoSoul(
                dir = druleBrainDir(),
                oldName = renamedFrom,
                newName = renamedTo,
                userCallName = afterCfg.userCallName,
                toneStyle = afterCfg.toneStyle,
                customPersona = afterCfg.customPersona,
                zh = zh
            )
        }
    }
    runCatching { syncDruleBrainMemoriesAndGoals() }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    refreshDrule()

    val msg = if (zh) {
        buildString {
            append("导入完成（记忆 +$addedMemories")
            if (skippedMemories > 0) append(" / 跳过冲突 $skippedMemories")
            if (addedRoutines > 0 || skippedRoutines > 0) {
                append("，例程 +$addedRoutines")
                if (skippedRoutines > 0) append(" / 跳过 $skippedRoutines")
            }
            if (preview.redactedSecrets > 0) append("，已脱敏密钥 ${preview.redactedSecrets} 处")
            append("）")
        }
    } else {
        buildString {
            append("Imported (+$addedMemories memories")
            if (skippedMemories > 0) append(", $skippedMemories skipped")
            if (addedRoutines > 0 || skippedRoutines > 0) {
                append(", +$addedRoutines routines")
                if (skippedRoutines > 0) append(" / $skippedRoutines skipped")
            }
            if (preview.redactedSecrets > 0) append(", ${preview.redactedSecrets} secret(s) redacted")
            append(")")
        }
    }
    recordDruleActivity(
        title = if (zh) "导入外部助理资料" else "Imported assistant bundle",
        summary = msg,
        status = "done",
        iconKind = "memory"
    )
    showToast(msg)
    return msg
}

fun AppState.exportAssistantPortable(format: String = "markdown"): String {
    val zh = isZh()
    ensureDruleBrainDocsSeeded()
    val snap = app.drule.snapshot()
    val isJson = format.trim().lowercase().startsWith("json")
    val out = if (isJson) {
        DrulePortability.exportJsonBundle(druleBrainDir(), snap)
    } else {
        DrulePortability.exportMarkdownBundle(druleBrainDir(), snap, zh)
    }
    runCatching {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = ClipData.newPlainText(if (isJson) "drawork_assistant_json" else "drawork_assistant_md", out)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean(
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        android.content.ClipDescription.EXTRA_IS_SENSITIVE
                    } else "android.content.extra.IS_SENSITIVE",
                    true
                )
            }
        }
        cm?.setPrimaryClip(clip)
    }
    showToast(
        if (zh) {
            if (isJson) "已复制脱敏 JSON 迁移包到剪贴板" else "已复制脱敏 Markdown 迁移包到剪贴板"
        } else {
            if (isJson) "Copied redacted JSON bundle to clipboard" else "Copied redacted Markdown bundle to clipboard"
        }
    )
    return out
}

fun AppState.setDruleAvatarFromUri(uri: Uri) {
    val zh = isZh()
    scope.launch(Dispatchers.IO) {
        val dir = File(ctx.filesDir, "drule").apply { mkdirs() }
        val dst = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        val ok = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { inp ->
                dst.outputStream().use { out -> inp.copyTo(out) }
            } != null && dst.length() > 0L
        }.getOrDefault(false)
        if (ok) {
            app.drule.update { cur ->
                // Clean previous custom avatar file
                cur.config.avatarPath.takeIf { it.isNotBlank() && it != dst.absolutePath }?.let { runCatching { File(it).delete() } }
                cur.copy(config = cur.config.copy(avatarPath = dst.absolutePath))
            }
            recordDruleActivity(if (zh) "更新头像" else "Updated avatar", if (zh) "已更换助理头像" else "Custom avatar saved", "done", "persona")
            withContext(Dispatchers.Main) {
                refreshDrule()
                showToast(if (zh) "已更换头像" else "Avatar updated")
            }
        }
    }
}

fun AppState.generateCustomDruleMascot(prompt: String, referenceUri: Uri? = null) {
    if (druleAvatarGenerating) return
    val zh = isZh()
    druleAvatarGenerating = true
    scope.launch(Dispatchers.IO) {
        val res = DruleAvatarStudio.generateOrRemix(
            ctx = ctx,
            app = app,
            userPrompt = prompt,
            referenceUri = referenceUri,
            zh = zh
        )
        if (res.ok) {
            app.drule.update { cur ->
                val nextCfg = when {
                    res.mascotDir.isNotBlank() -> cur.config.copy(customMascotDir = res.mascotDir, avatarPath = "")
                    res.fallbackPhotoPath.isNotBlank() -> cur.config.copy(avatarPath = res.fallbackPhotoPath, customMascotDir = "")
                    else -> cur.config
                }
                cur.copy(config = nextCfg)
            }
            recordDruleActivity(
                title = if (zh) "定制专属形象" else "Custom companion",
                summary = res.message,
                status = "done",
                iconKind = "persona"
            )
        }
        withContext(Dispatchers.Main) {
            druleAvatarGenerating = false
            if (res.ok) {
                druleMascotRefUri = null
                showDruleAvatarStudio = false
                refreshDrule()
            }
            showToast(res.message)
        }
    }
}

fun AppState.resetOfficialLanternBot() {
    val zh = isZh()
    app.drule.update { cur ->
        cur.config.customMascotDir.takeIf { it.isNotBlank() }?.let { runCatching { File(it).deleteRecursively() } }
        cur.config.avatarPath.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
        cur.copy(config = cur.config.copy(customMascotDir = "", avatarPath = ""))
    }
    refreshDrule()
    showToast(if (zh) "已切回官方 3D 哑光陶瓷小灯灵" else "Restored official 3D Lantern-Bot")
}

/**
 * Silently pulls OS notifications into Drule's local inbox when `silent = true`
 * (zero toast spam, zero noisy activity row on every open).
 */
fun AppState.pullDruleNotificationsNow(silent: Boolean = false) {
    val zh = isZh()
    scope.launch(Dispatchers.IO) {
        if (!DruleNotificationListenerService.isAccessGranted(ctx)) {
            if (!silent) {
                val actId = recordDruleActivity(if (zh) "抓取当前通知栏" else "Fetch notifications", if (zh) "尚未开启系统通知读取权限" else "OS notification access not enabled", "error", "notif")
                finishDruleActivity(actId, if (zh) "尚未开启系统通知读取权限" else "OS notification access not enabled", false)
                withContext(Dispatchers.Main) { showToast(if (zh) "请先开启系统通知读取权限" else "Enable OS notification access first") }
            }
            return@launch
        }
        val actId = if (!silent) recordDruleActivity(if (zh) "抓取当前通知栏" else "Fetch notifications", if (zh) "正在读取系统通知…" else "Reading active shade…", "running", "notif") else ""
        val (added, total) = DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
        if (!silent) {
            finishDruleActivity(actId, if (zh) "新增 $added 条，收件箱共 $total 条" else "Added $added, total $total", true)
        } else if (added > 0) {
            recordDruleActivity(if (zh) "静默同步通知" else "Synced notifications", if (zh) "悄悄收下 $added 条新通知（共 $total 条）" else "+$added quiet ($total total)", "done", "notif")
        }
        withContext(Dispatchers.Main) {
            refreshDrule()
            if (!silent) showToast(if (zh) "已抓取通知：新增 $added 条（共 $total 条）" else "Fetched: +$added ($total total)")
        }
    }
}

/**
 * Thread-safe per-turn collector so native MCP `drule_*` calls executed during a CLI
 * `drule_chat` turn record their receipts, Sentinel cards, file changes, and action traces
 * identically to BYOK native tool calls.
 */
internal object DruleMcpTurnCollector {
    class Bucket(val workspaceId: String, val taskTitle: String = "") {
        val fileChanges = java.util.concurrent.CopyOnWriteArrayList<TurnFileChange>()
        val cards = java.util.concurrent.CopyOnWriteArrayList<DruleCard>()
        val receipts = java.util.concurrent.CopyOnWriteArrayList<DruleActionReceipt>()
        val executed = java.util.concurrent.CopyOnWriteArrayList<Pair<DruleActionCall, String>>()
        @Volatile var activityId: String = ""
        val actLock = Any()
    }

    private val active = java.util.concurrent.ConcurrentHashMap<String, Bucket>()

    fun begin(sessionId: String, workspaceId: String, taskTitle: String = ""): Bucket {
        val b = Bucket(workspaceId, taskTitle.take(42))
        active[sessionId] = b
        return b
    }

    fun get(sessionId: String): Bucket? = active[sessionId]

    fun end(sessionId: String): Bucket? = active.remove(sessionId)
}

internal fun druleReadableToolStep(toolName: String, rawDetail: String, zh: Boolean): Pair<String, String> {
    val norm = toolName.trim().lowercase().removePrefix("drule_").removePrefix("mcp_")
    val cleanTitle = rawDetail.replace('\n', ' ').trim().take(90)
    val label = when {
        norm == "github_repo" -> if (zh) "查询 GitHub 仓库信息" else "Fetch GitHub repo"
        norm == "github_releases" -> if (zh) "拉取 GitHub 发布版本" else "Fetch GitHub releases"
        norm == "github_issues" -> if (zh) "查询 GitHub Issues" else "Fetch GitHub issues"
        norm == "github_prs" -> if (zh) "查询 GitHub PR" else "Fetch GitHub PRs"
        norm == "github_ci" -> if (zh) "查询 GitHub CI 状态" else "Fetch GitHub CI"
        norm == "github_read_file" -> if (zh) "读取 GitHub 仓库文件" else "Read GitHub file"
        norm == "github_search" -> if (zh) "搜索 GitHub" else "Search GitHub"
        norm == "github_notifications" -> if (zh) "读取 GitHub 通知" else "Fetch GitHub notifications"
        norm.contains("github") -> if (zh) "查询 GitHub 数据" else "Query GitHub"
        norm == "read_notifications" -> if (zh) "读取系统通知收件箱" else "Read notifications"
        norm == "summarize_notifications" -> if (zh) "分类汇总并归档通知" else "Classify & archive notifications"
        norm == "rename_self" -> if (zh) "更新助理身份设定" else "Update identity"
        norm == "save_memory" -> if (zh) "保存记忆偏好" else "Save memory"
        norm == "list_memories" -> if (zh) "查阅本地记忆" else "List memories"
        norm == "delete_memory" -> if (zh) "删除记忆" else "Delete memory"
        norm == "add_routine" -> if (zh) "创建定时例程" else "Create routine"
        norm == "toggle_routine" -> if (zh) "启停定时例程" else "Toggle routine"
        norm == "delete_routine" -> if (zh) "删除定时例程" else "Delete routine"
        norm == "routine_list" || norm == "list_routines" -> if (zh) "查看定时例程" else "List routines"
        norm == "add_watcher" -> if (zh) "新增盯防任务" else "Add watcher"
        norm == "delete_watcher" -> if (zh) "删除盯防任务" else "Delete watcher"
        norm == "watcher_list" || norm == "list_watchers" -> if (zh) "查看盯防列表" else "List watchers"
        norm == "list_docs" -> if (zh) "浏览共享大脑文档" else "List brain docs"
        norm == "read_doc" -> if (zh) "读取共享大脑文档" else "Read brain doc"
        norm == "update_doc" -> if (zh) "更新共享大脑文档" else "Update brain doc"
        norm == "append_journal" -> if (zh) "写入手账日志" else "Append journal"
        norm == "check_quotas" -> if (zh) "查询算力额度" else "Check quotas"
        norm == "web_search" || norm == "search" -> if (zh) "联网搜索资料" else "Web search"
        norm == "web_fetch" || norm == "fetch_url" -> if (zh) "抓取网页/接口数据" else "Fetch URL"
        norm == "tech_hot" -> if (zh) "拉取科技热点" else "Fetch tech trends"
        norm == "read_file" || norm == "read_workspace_file" -> if (zh) "读取工作区文件" else "Read file"
        norm == "write_file" || norm == "write_workspace_file" -> if (zh) "写入工作区文件" else "Write file"
        norm == "edit_file" || norm == "edit_workspace_file" -> if (zh) "修改工作区文件" else "Edit file"
        norm == "delete_file" || norm == "delete_workspace_file" -> if (zh) "删除工作区文件" else "Delete file"
        norm == "list_dir" || norm == "list_workspace_files" -> if (zh) "浏览工作区目录" else "List directory"
        norm == "git_status" -> if (zh) "检查 Git 状态" else "Git status"
        norm == "git_log" -> if (zh) "查看 Git 提交记录" else "Git log"
        norm == "calendar_list" -> if (zh) "读取系统日程" else "Read calendar"
        norm == "calendar_create" -> if (zh) "创建系统日程" else "Create calendar event"
        norm == "space_list" -> if (zh) "查看空间与看板" else "List spaces"
        norm == "space_create" -> if (zh) "创建空间看板" else "Create space"
        norm == "space_toggle_item" -> if (zh) "更新看板待办" else "Toggle tracker item"
        norm == "connector_list" -> if (zh) "查看自定义连接器" else "List connectors"
        norm == "connector_run" -> if (zh) "调用自定义连接器" else "Run connector"
        norm == "shell" || norm == "run_command" || norm == "bash" -> if (zh) "执行终端命令" else "Run command"
        norm == "run_python" -> if (zh) "运行 Python 脚本" else "Run Python"
        norm == "run_js" -> if (zh) "运行 JS 脚本" else "Run JS"
        norm == "phone_use" -> if (zh) "操控手机界面" else "Phone control"
        norm == "delegate_to_group" -> if (zh) "转发到群聊" else "Forward to group"
        norm.contains("think") || norm.contains("reason") || norm == "plan" -> if (zh) "思考与规划" else "Thinking & planning"
        norm.isNotBlank() && norm !in setOf("tool", "mcp", "step", "call", "task") -> {
            if (zh) "执行工具：$norm" else "Tool: $norm"
        }
        cleanTitle.isNotBlank() && !DRULE_BACKEND_NAME_RX.containsMatchIn(cleanTitle) -> cleanTitle.take(40)
        else -> if (zh) "执行回复与推理" else "Generating reply"
    }
    val detail = if (cleanTitle.equals(label, ignoreCase = true)) "" else cleanTitle
    return label to detail
}

internal fun AppState.recordDruleTurnToolStep(
    sessionId: String,
    toolName: String,
    detail: String = "",
    status: String = "running"
) {
    val bucket = DruleMcpTurnCollector.get(sessionId) ?: return
    val zh = isZh()
    val norm = toolName.trim().lowercase().removePrefix("drule_")
    // Skip vague status-only pseudo-steps with no tool name so pure replies stay clean and meaningful.
    if (norm.isBlank() && detail.isBlank()) return
    val iconKind = when {
        norm.contains("github") || norm.contains("web") || norm.contains("search") || norm.contains("fetch") || norm.contains("tech") -> "web"
        norm.contains("notif") -> "notif"
        norm.contains("file") || norm.contains("dir") || norm.contains("git") -> "file"
        norm.contains("mem") || norm.contains("doc") -> "memory"
        norm.contains("routine") || norm.contains("watch") || norm.contains("calendar") -> "routine"
        else -> "task"
    }
    val (stepLabel, cleanDetail) = druleReadableToolStep(toolName, detail, zh)
    val now = System.currentTimeMillis()
    val actId: String
    synchronized(bucket.actLock) {
        if (bucket.activityId.isBlank()) {
            val title = bucket.taskTitle.ifBlank { stepLabel }
            val step = DruleActivityStep(
                id = "st_${now.toString(36)}_0",
                label = stepLabel.take(80),
                detail = cleanDetail.take(180),
                status = status,
                ts = now
            )
            val id = "act_${now.toString(36)}_${(Math.random() * 9999).toInt()}"
            bucket.activityId = id
            app.drule.update { cur ->
                cur.copy(activities = (listOf(DruleActivityEntry(id, now, title.take(80), stepLabel.take(120), "running", iconKind, listOf(step))) + cur.activities).take(150))
            }
            scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
            return
        }
        actId = bucket.activityId
    }
    // Update the latest step in place when it matches the same label (deduplicates start + done rows!).
    var updatedInPlace = false
    app.drule.update { cur ->
        cur.copy(activities = cur.activities.map { a ->
            if (a.id != actId) a else {
                val last = a.steps.lastOrNull()
                if (last != null && last.label == stepLabel && (last.status == "running" || status == "done" || status == "error")) {
                    updatedInPlace = true
                    val merged = last.copy(
                        status = status,
                        detail = cleanDetail.ifBlank { last.detail }.take(180),
                        ts = now
                    )
                    a.copy(steps = a.steps.dropLast(1) + merged)
                } else {
                    val prev = if (status == "running") a.steps.map { if (it.status == "running") it.copy(status = "done") else it } else a.steps
                    val step = DruleActivityStep(
                        id = "st_${now.toString(36)}_${(Math.random() * 999).toInt()}",
                        label = stepLabel.take(80),
                        detail = cleanDetail.take(180),
                        status = status,
                        ts = now
                    )
                    a.copy(
                        summary = if (status == "running") stepLabel.take(120) else a.summary,
                        steps = (prev + step).takeLast(16)
                    )
                }
            }
        })
    }
    if (updatedInPlace || status != "") {
        scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
    }
}

fun AppState.addDruleRoutine(
    title: String,
    prompt: String,
    hour: Int,
    minute: Int,
    intervalMinutes: Int = 0,
    oneShot: Boolean = false,
    triggerAtMs: Long = 0L
) {
    addDruleRoutineReturning(title, prompt, hour, minute, intervalMinutes, oneShot, triggerAtMs)
}

internal fun AppState.addDruleRoutineReturning(
    title: String,
    prompt: String,
    hour: Int,
    minute: Int,
    intervalMinutes: Int = 0,
    oneShot: Boolean = false,
    triggerAtMs: Long = 0L
): DruleRoutine {
    val cleanTitle = title.trim().ifBlank { if (isZh()) "自定义例程" else "Custom routine" }
    val cleanPrompt = prompt.trim().ifBlank { cleanTitle }
    val now = System.currentTimeMillis()
    val hasPeriodicPhrase = Regex("""(每|daily|every|每天|每周|hourly)""", RegexOption.IGNORE_CASE).containsMatchIn("$cleanTitle $cleanPrompt")
    val inferredOneShot = oneShot || (intervalMinutes <= 0 && !hasPeriodicPhrase &&
        Regex("""(\d+\s*分钟后|\d+\s*小时后|in\s+\d+\s*(min|hour))""", RegexOption.IGNORE_CASE).containsMatchIn("$cleanTitle $cleanPrompt"))
    val computedTriggerAt = when {
        triggerAtMs > 0L -> triggerAtMs
        inferredOneShot -> {
            val c = java.util.Calendar.getInstance().apply {
                timeInMillis = now
                set(java.util.Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (timeInMillis <= now + 5_000L) add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
            c.timeInMillis
        }
        intervalMinutes > 0 -> now + intervalMinutes.coerceAtLeast(1) * 60_000L
        else -> 0L
    }
    val rt = DruleRoutine(
        id = "rt_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
        title = cleanTitle,
        prompt = cleanPrompt,
        hour = hour.coerceIn(0, 23),
        minute = minute.coerceIn(0, 59),
        intervalMinutes = intervalMinutes.coerceAtLeast(0),
        oneShot = inferredOneShot,
        triggerAtMs = computedTriggerAt,
        enabled = true,
        lastRunAt = if (intervalMinutes > 0) now else 0L
    )
    app.drule.update { cur -> cur.copy(routines = listOf(rt) + cur.routines) }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    val schedDesc = when {
        rt.intervalMinutes > 0 -> if (isZh()) "每 ${rt.intervalMinutes} 分钟" else "every ${rt.intervalMinutes}m"
        rt.oneShot -> if (isZh()) "${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}（单次）" else "${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)} (once)"
        else -> DruleSchedulePlanner.formatHm(rt.hour, rt.minute)
    }
    recordDruleActivity(if (isZh()) "创建定时例程" else "Created routine", "$cleanTitle ($schedDesc)", "done", "routine")
    refreshDrule()
    return rt
}

fun AppState.toggleDruleRoutine(id: String, enabled: Boolean): Boolean {
    val cleanId = id.trim()
    if (cleanId.isBlank()) return false
    var matched = false
    app.drule.update { cur ->
        if (cur.routines.none { it.id == cleanId }) cur
        else {
            matched = true
            cur.copy(routines = cur.routines.map { if (it.id == cleanId) it.copy(enabled = enabled) else it })
        }
    }
    if (matched) {
        runCatching { DruleProactiveScheduler.sync(ctx) }
        refreshDrule()
    }
    return matched
}

fun AppState.deleteDruleRoutine(id: String): Boolean {
    val cleanId = id.trim()
    if (cleanId.isBlank()) return false
    var matched = false
    app.drule.update { cur ->
        val next = cur.routines.filterNot { it.id == cleanId }
        if (next.size == cur.routines.size) cur
        else {
            matched = true
            cur.copy(routines = next)
        }
    }
    if (matched) {
        runCatching { DruleProactiveScheduler.sync(ctx) }
        refreshDrule()
    }
    return matched
}

fun AppState.runDruleRoutineNow(id: String) {
    val zh = isZh()
    showToast(if (zh) "正在执行例程…" else "Running routine…")
    scope.launch(Dispatchers.IO) {
        DruleProactiveScheduler.runRoutineSync(ctx, id, manual = true)
        withContext(Dispatchers.Main) {
            refreshDrule()
            toastMessage = null
        }
    }
}

private fun safeWorkspaceTarget(root: File, relPath: String, allowRoot: Boolean = false): File? {
    val clean = relPath.trim().removePrefix("/workspace/").removePrefix("workspace/").trimStart('/', '\\')
    if (clean.isBlank()) return if (allowRoot) root.canonicalFile else null
    if (clean == "." || clean == "./") return if (allowRoot) root.canonicalFile else null
    val f = File(root, clean).canonicalFile
    val rootCan = root.canonicalFile
    if (f.path == rootCan.path) return if (allowRoot) f else null
    return if (f.path.startsWith(rootCan.path + File.separator)) f else null
}

internal fun AppState.freezeAndNotifySentinel(
    taskTitle: String,
    toolName: String,
    targetSummary: String,
    args: Map<String, Any?>,
    workspaceId: String,
    cardsOut: MutableList<DruleCard>
): DruleCard.SentinelGateCard {
    val card = DruleSentinelGate.freezeAction(
        taskTitle = taskTitle,
        toolName = toolName,
        targetSummary = targetSummary,
        actionTool = toolName,
        actionArgsJson = JsonCodec.write(args),
        workspaceId = workspaceId
    )
    cardsOut.add(card)
    // Also immediately surface on OS Dynamic Island / Live notification so approval works from anywhere
    DynamicIslandBridge.notifyDruleSentinelGate(
        ctx = ctx,
        sentinelId = card.id,
        taskTitle = card.taskTitle,
        toolName = card.toolName,
        targetSummary = card.targetSummary
    )
    val zh = isZh()
    recordDruleActivity(
        title = if (zh) "守卫拦截 · $toolName" else "Sentinel paused · $toolName",
        summary = targetSummary.take(120),
        status = "running",
        iconKind = "sentinel"
    )
    return card
}

private fun argFirstStr(args: Map<String, Any?>, vararg keys: String): String =
    keys.firstNotNullOfOrNull { k -> args[k]?.toString()?.trim()?.takeIf { it.isNotEmpty() } }.orEmpty()

private fun argFirstPresent(args: Map<String, Any?>, vararg keys: String): String? =
    keys.firstNotNullOfOrNull { k -> if (args.containsKey(k) && args[k] != null) args[k].toString().trim() else null }

private fun argBool(args: Map<String, Any?>, key: String, default: Boolean): Boolean =
    when (val v = args[key]) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> when (v.trim().lowercase()) {
            "true", "1", "yes", "on" -> true
            "false", "0", "no", "off" -> false
            else -> default
        }
        else -> default
    }

private fun sanitizeAssistantName(raw: String): String =
    raw.replace(Regex("[\\p{Cntrl}]"), "").take(24).trim()

private fun makeReceipt(
    tool: String,
    target: String = "",
    before: String = "",
    after: String = "",
    ok: Boolean = true,
    error: String = "",
    undoKind: String = "",
    undoPayload: Map<String, Any?> = emptyMap()
): DruleActionReceipt = DruleActionReceipt(
    id = "rc_${System.currentTimeMillis().toString(36)}_${(Math.random() * 9999).toInt()}",
    tool = tool,
    target = target.take(160),
    before = before.take(160),
    after = after.take(160),
    ok = ok,
    error = error.take(200),
    undoKind = undoKind,
    undoPayloadJson = if (undoPayload.isEmpty()) "" else JsonCodec.write(undoPayload).take(16_384)
)

fun AppState.undoDruleReceipt(feedId: String, receiptId: String) {
    val zh = isZh()
    val snap = app.drule.snapshot()
    val rc = snap.feed.firstOrNull { it.id == feedId }?.receipts?.firstOrNull { it.id == receiptId } ?: return
    if (rc.undone || rc.undoKind.isBlank()) return
    val payload = runCatching {
        if (rc.undoPayloadJson.isNotBlank()) JsonCodec.parseMap(rc.undoPayloadJson) else emptyMap<String, Any?>()
    }.getOrDefault(emptyMap())
    val wsId = payload["workspaceId"]?.toString()?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    val wsRoot = app.workspaces.dirForWorkspace(wsId)
    val ok = when (rc.undoKind) {
        "rename" -> {
            val prevName = payload["name"]?.toString().orEmpty()
            val prevCall = payload["callName"]?.toString()
            val prevTone = payload["tone"]?.toString()
            val prevPersona = payload["persona"]?.toString()
            if (prevName.isNotBlank()) {
                updateDruleIdentity(assistantName = prevName, userCallName = prevCall, toneStyle = prevTone, customPersona = prevPersona)
                app.drule.snapshot().config.assistantName == prevName
            } else false
        }
        "toggle_routine" -> {
            val id = payload["id"]?.toString().orEmpty()
            val prevEn = (payload["enabled"] as? Boolean) ?: false
            toggleDruleRoutine(id, prevEn)
        }
        "add_routine" -> deleteDruleRoutine(payload["id"]?.toString().orEmpty())
        "add_watcher" -> deleteDruleWatcher(payload["id"]?.toString().orEmpty())
        "save_memory" -> deleteDruleMemory(payload["id"]?.toString().orEmpty())
        "restore_memory" -> {
            val item = DruleMemoryItem(
                id = payload["id"]?.toString().orEmpty().ifBlank { "dm_${System.currentTimeMillis().toString(36)}" },
                kind = payload["kind"]?.toString().orEmpty().ifBlank { "fact" },
                title = payload["title"]?.toString().orEmpty(),
                detail = payload["detail"]?.toString().orEmpty()
            )
            addOrUpdateDruleMemory(item)
            true
        }
        "restore_file" -> {
            val path = payload["path"]?.toString().orEmpty()
            val existed = (payload["existed"] as? Boolean) ?: false
            val f = safeWorkspaceTarget(wsRoot, path, allowRoot = false)
            if (f == null) false
            else runCatching {
                if (existed) {
                    f.parentFile?.mkdirs()
                    f.writeText(payload["content"]?.toString().orEmpty(), Charsets.UTF_8)
                } else {
                    if (f.isFile) f.delete()
                }
                true
            }.getOrDefault(false)
        }
        else -> false
    }
    if (ok) {
        app.drule.update { cur ->
            cur.copy(
                feed = cur.feed.map { fi ->
                    if (fi.id != feedId) fi
                    else fi.copy(receipts = fi.receipts.map { if (it.id == receiptId) it.copy(undone = true) else it })
                }
            )
        }
        refreshDrule()
        showToast(if (zh) "已撤销该操作" else "Action undone")
    } else {
        showToast(if (zh) "撤销失败：原状态可能已变化或超限" else "Undo failed")
    }
}

/**
 * Executes a previously frozen Sentinel action once the user explicitly approves it (`允许一次`).
 * Strictly uses the `workspaceId` captured at freeze time (never today's switched workspace).
 */
internal fun AppState.executeApprovedDruleSentinel(card: DruleCard.SentinelGateCard): String {
    val zh = isZh()
    val tool = card.actionTool.ifBlank { card.toolName }.trim().lowercase().removePrefix("drule_")
    if (!DruleSentinelGate.isKnownExecutableAction(tool)) {
        return "ERROR: unknown Sentinel action '$tool'"
    }
    val parsedArgs = runCatching {
        if (card.actionArgsJson.isNotBlank()) JsonCodec.parseMap(card.actionArgsJson) else emptyMap<String, Any?>()
    }.getOrDefault(emptyMap())
    val targetWsId = card.workspaceId.ifBlank { activeWorkspace.id }
    val wsRoot = app.workspaces.dirForWorkspace(targetWsId)
    val out = when (tool) {
        "noop_simulate" -> {
            if (zh) "演示审批已通过（未修改或删除任何真实文件）" else "Demo approval passed (no real files touched)"
        }
        "delete_workspace_file", "delete_file" -> {
            val p = argFirstStr(parsedArgs, "path").ifBlank { card.targetSummary.trim() }
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: " + (if (zh) "路径越界或指向根目录，已中止" else "Path outside workspace or root")
            if (!f.exists()) return "ERROR: " + (if (zh) "文件已不存在：$p" else "File not found: $p")
            if (f.isDirectory) return "ERROR: " + (if (zh) "拒绝删除目录：$p" else "Refused to delete directory: $p")
            val ok = f.delete() && !f.exists()
            if (ok) {
                if (zh) "已按单次授权删除：$p" else "Deleted once: $p"
            } else {
                "ERROR: " + (if (zh) "删除失败：$p" else "Failed to delete: $p")
            }
        }
        "write_workspace_file" -> {
            val p = argFirstStr(parsedArgs, "path")
            val content = parsedArgs["content"]?.toString().orEmpty()
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: " + (if (zh) "路径越界，已中止" else "Path outside workspace")
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                if (!f.isFile) throw IllegalStateException("file missing after write")
                if (zh) "已按单次授权写入：$p (${content.length} 字符)" else "Wrote once: $p"
            }.getOrElse { "ERROR: " + (if (zh) "写入失败：${it.message}" else "Write failed: ${it.message}") }
        }
        "edit_workspace_file" -> {
            val p = argFirstStr(parsedArgs, "path")
            val target = parsedArgs["target"]?.toString().orEmpty()
            val repl = parsedArgs["replacement"]?.toString().orEmpty()
            if (target.isEmpty()) return "ERROR: " + (if (zh) "原文片段为空，已中止" else "Empty target snippet")
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: " + (if (zh) "路径越界，已中止" else "Path outside workspace")
            if (!f.isFile) return "ERROR: " + (if (zh) "文件不存在：$p" else "File not found: $p")
            runCatching {
                val raw = f.readText(Charsets.UTF_8)
                val idx = raw.indexOf(target)
                if (idx < 0) return@runCatching "ERROR: " + (if (zh) "未找到原文片段：$p" else "Target snippet not found")
                val updated = raw.substring(0, idx) + repl + raw.substring(idx + target.length)
                f.writeText(updated, Charsets.UTF_8)
                if (zh) "已按单次授权编辑：$p" else "Edited once: $p"
            }.getOrElse { "ERROR: " + (if (zh) "编辑失败：${it.message}" else "Edit failed: ${it.message}") }
        }
        "rename_self" -> {
            val rawName = argFirstStr(parsedArgs, "name", "newName", "new_name", "assistantName", "assistant_name", "to")
            val newCall = argFirstPresent(parsedArgs, "callName", "call_name", "userCallName", "user_call_name")
            val newTone = argFirstStr(parsedArgs, "tone", "toneStyle", "tone_style").lowercase().takeIf { it in setOf("calm", "crisp", "warm") }
            val newPersona = argFirstPresent(parsedArgs, "persona", "customPersona", "custom_persona")
            val clean = if (rawName.isNotBlank()) sanitizeAssistantName(rawName) else ""
            if (clean.isBlank() && newCall == null && newTone == null && newPersona == null) {
                return "ERROR: rename_self requires at least one of name, callName, tone, or persona"
            }
            val before = druleState.config.assistantName
            updateDruleIdentity(
                assistantName = clean.ifBlank { null },
                userCallName = newCall,
                toneStyle = newTone,
                customPersona = newPersona
            )
            val afterCfg = app.drule.snapshot().config
            if (clean.isNotBlank() && afterCfg.assistantName != clean) {
                return "ERROR: rename did not persist (still '${afterCfg.assistantName}')"
            }
            if (newCall != null && afterCfg.userCallName != newCall) return "ERROR: callName did not persist"
            if (newTone != null && afterCfg.toneStyle != newTone) return "ERROR: tone did not persist"
            if (newPersona != null && afterCfg.customPersona != newPersona) return "ERROR: persona did not persist"
            if (zh) "已按单次授权更新设定：$before → ${afterCfg.assistantName}" else "Updated identity once: $before -> ${afterCfg.assistantName}"
        }
        "add_routine" -> {
            val title = argFirstStr(parsedArgs, "title")
            if (title.isBlank()) return "ERROR: add_routine requires a non-empty 'title'"
            val prompt = parsedArgs["prompt"]?.toString().orEmpty().ifBlank { title }
            val h = (parsedArgs["hour"] as? Number)?.toInt() ?: parsedArgs["hour"]?.toString()?.toIntOrNull() ?: 9
            val m = (parsedArgs["minute"] as? Number)?.toInt() ?: parsedArgs["minute"]?.toString()?.toIntOrNull() ?: 0
            val iv = (parsedArgs["intervalMinutes"] as? Number)?.toInt() ?: parsedArgs["intervalMinutes"]?.toString()?.toIntOrNull() ?: 0
            val once = argBool(parsedArgs, "oneShot", false)
            val trig = (parsedArgs["triggerAtMs"] as? Number)?.toLong() ?: parsedArgs["triggerAtMs"]?.toString()?.toLongOrNull() ?: 0L
            addDruleRoutineReturning(title, prompt, h, m, iv, once, trig)
            if (zh) "已按单次授权创建例程：$title" else "Created routine once: $title"
        }
        "toggle_routine" -> {
            val id = argFirstStr(parsedArgs, "id")
            val en = argBool(parsedArgs, "enabled", true)
            val ok = toggleDruleRoutine(id, en)
            if (ok) (if (zh) "已按单次授权更新例程状态" else "Toggled routine once")
            else "ERROR: " + (if (zh) "未找到例程：$id" else "Routine not found: $id")
        }
        "delete_routine" -> {
            val id = argFirstStr(parsedArgs, "id")
            val ok = deleteDruleRoutine(id)
            if (ok) (if (zh) "已按单次授权删除例程" else "Deleted routine once")
            else "ERROR: " + (if (zh) "未找到例程：$id" else "Routine not found: $id")
        }
        "add_watcher" -> {
            val url = argFirstStr(parsedArgs, "url")
            if (url.isBlank()) return "ERROR: watcher url is required"
            val title = argFirstStr(parsedArgs, "title").ifBlank { url.take(36) }
            val kind = argFirstStr(parsedArgs, "kind").ifBlank { if (url.startsWith("github://", true) || url.contains("github.com/", true)) "github" else "web" }
            val w = DruleWatcher(
                id = "dw_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                title = title,
                kind = kind,
                url = url,
                keyword = argFirstStr(parsedArgs, "keyword"),
                intervalMinutes = ((parsedArgs["intervalMinutes"] as? Number)?.toInt() ?: parsedArgs["intervalMinutes"]?.toString()?.toIntOrNull() ?: 60).coerceIn(15, 1440),
                enabled = true
            )
            addOrUpdateDruleWatcher(w)
            if (zh) "已按单次授权新增盯防：$title" else "Added watcher once: $title"
        }
        "delete_watcher" -> {
            val id = argFirstStr(parsedArgs, "id")
            val ok = deleteDruleWatcher(id)
            if (ok) (if (zh) "已按单次授权删除盯防：$id" else "Deleted watcher once: $id")
            else "ERROR: " + (if (zh) "未找到盯防项：$id" else "Watcher not found: $id")
        }
        "save_memory" -> {
            val kind = DruleMemoryV2.normalizeKind(argFirstStr(parsedArgs, "kind").ifBlank { "fact" })
            val title = argFirstStr(parsedArgs, "title")
            val detail = argFirstStr(parsedArgs, "detail").ifBlank { title }
            if (detail.isBlank()) return "ERROR: save_memory requires non-empty 'detail' or 'title'"
            val mem = DruleMemoryItem(
                id = "dm_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                kind = kind,
                title = title.ifBlank { detail.take(24) },
                detail = detail,
                pinned = argBool(parsedArgs, "pinned", false)
            )
            addOrUpdateDruleMemory(mem)
            if (zh) "已按单次授权保存记忆" else "Saved memory once"
        }
        "delete_memory" -> {
            val id = argFirstStr(parsedArgs, "id")
            val ok = deleteDruleMemory(id)
            if (ok) (if (zh) "已按单次授权删除记忆" else "Deleted memory once")
            else "ERROR: " + (if (zh) "未找到记忆：$id" else "Memory not found: $id")
        }
        "delegate_to_group" -> {
            val t = argFirstStr(parsedArgs, "title")
            val msg = argFirstStr(parsedArgs, "message")
            val sent = delegateDruleCardToGroup(t, msg)
            if (sent) (if (zh) "已按单次授权转发群聊：$t" else "Forwarded to group once: $t")
            else "ERROR: " + (if (zh) "目标群聊正忙或未授权桥接，未发送" else "Target group busy or unauthorized")
        }
        "summarize_notifications" -> {
            val ok = DruleProactiveScheduler.summarizeNotificationsSync(ctx, force = true)
            if (ok) (if (zh) "已按单次授权汇总通知" else "Summarized notifications once")
            else (if (zh) "暂无可汇总通知" else "Inbox empty")
        }
        else -> "ERROR: unknown Sentinel action '$tool'"
    }
    recordDruleActivity(
        title = if (out.startsWith("ERROR:")) (if (zh) "单次授权失败" else "Approved action failed") else (if (zh) "单次授权已执行" else "Approved action executed"),
        summary = out,
        status = if (out.startsWith("ERROR:")) "error" else "done",
        iconKind = "sentinel"
    )
    return out
}

internal fun AppState.executeDruleAction(
    act: DruleActionCall,
    wsId: String,
    zh: Boolean,
    fileChangesOut: MutableList<TurnFileChange>,
    cardsOut: MutableList<DruleCard>,
    receiptsOut: MutableList<DruleActionReceipt>? = null,
    invokedFromMcp: Boolean = false
): String {
    val normTool = act.tool.trim().lowercase().removePrefix("drule_")
    val args = act.args
    val wsRoot = app.workspaces.dirForWorkspace(wsId)
    val cfg = app.drule.snapshot().config
    val registryCap = KernelCapabilityRegistry.find(act.tool)
        ?: KernelCapabilityRegistry.find("drule_$normTool")
        ?: when (normTool) {
            "write_workspace_file" -> KernelCapabilityRegistry.find("write_file")
            "edit_workspace_file" -> KernelCapabilityRegistry.find("edit_file")
            "delete_workspace_file" -> KernelCapabilityRegistry.find("delete_file")
            "read_workspace_file" -> KernelCapabilityRegistry.find("read_file")
            "list_workspace_files" -> KernelCapabilityRegistry.find("list_dir")
            else -> null
        }
    val sandboxEnum = SandboxMode.fromRaw(cfg.sandboxMode)
    val policyDecision = registryCap?.let {
        KernelDispatcher.evaluatePolicy(
            cap = it,
            tier = sandboxEnum,
            isDruleChat = true,
            druleBridgeAuthorized = true,
            emergencyActive = EmergencyStopOverlay.emergencyFlag.get()
        )
    }
    if (policyDecision != null && !policyDecision.first && EmergencyStopOverlay.emergencyFlag.get()) {
        return "ERROR: ${policyDecision.second}"
    }
    fun argStr(k: String): String = args[k]?.toString()?.trim().orEmpty()
    fun argInt(k: String, def: Int): Int = (args[k] as? Number)?.toInt() ?: args[k]?.toString()?.toIntOrNull() ?: def
    val liveKind = when (normTool) {
        "read_notifications", "summarize_notifications" -> "notif"
        "list_workspace_files", "read_workspace_file", "write_workspace_file", "edit_workspace_file" -> "file"
        "delete_workspace_file", "delete_file", "delete_memory", "delete_routine", "delete_watcher" -> "sentinel"
        "web_fetch" -> "web"
        "check_quotas" -> "quota"
        "add_routine", "toggle_routine", "delete_routine", "list_routines", "routine_list", "calendar_list", "calendar_create" -> "routine"
        "save_memory", "delete_memory", "list_memories" -> "memory"
        "list_docs", "read_doc", "update_doc", "append_journal" -> "memory"
        "delegate_to_group" -> "group"
        "rename_self" -> "persona"
        else -> "thinking"
    }
    scope.launch(Dispatchers.Main.immediate) { druleLiveToolKind = liveKind }
    DynamicIslandBridge.updateDruleLiveIsland(ctx, cfg.assistantName, druleFriendlyStepLabel(normTool, "", zh), true)

    fun emitReceipt(r: DruleActionReceipt) {
        receiptsOut?.add(r)
    }

    return when (normTool) {
        "rename_self" -> {
            val before = cfg.assistantName
            val rawName = argFirstStr(args, "name", "newName", "new_name", "assistantName", "assistant_name", "to")
            val newCall = argFirstPresent(args, "callName", "call_name", "userCallName", "user_call_name")
            val newToneRaw = argFirstPresent(args, "tone", "toneStyle", "tone_style")?.lowercase()
            val newTone = newToneRaw?.takeIf { it in setOf("calm", "crisp", "warm") }
            val newPersona = argFirstPresent(args, "persona", "customPersona", "custom_persona")
            val clean = if (rawName.isNotBlank()) sanitizeAssistantName(rawName) else ""
            if (clean.isBlank() && newCall == null && newTone == null && newPersona == null) {
                val err = if (newToneRaw != null) {
                    "ERROR: tone must be one of calm, crisp, warm (got '$newToneRaw')"
                } else {
                    "ERROR: rename_self requires at least one of 'name', 'callName', 'tone', or 'persona'."
                }
                emitReceipt(makeReceipt("rename_self", before, before, before, ok = false, error = err))
                return err
            }
            val summaryTarget = if (clean.isNotBlank()) "$before → $clean" else "$before (profile update)"
            if (DruleSentinelGate.shouldFreezeForTier("rename_self", cfg.sandboxMode)) {
                val freezeArgs = linkedMapOf<String, Any?>().apply {
                    putAll(args)
                    if (clean.isNotBlank()) put("name", clean)
                    if (newCall != null) put("callName", newCall)
                    if (newTone != null) put("tone", newTone)
                    if (newPersona != null) put("persona", newPersona)
                }
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "修改助手设定" else "Update identity",
                    toolName = "rename_self",
                    targetSummary = summaryTarget,
                    args = freezeArgs,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused updating assistant identity ($summaryTarget)."
            }
            val actId = recordDruleActivity(if (zh) "修改自身设定" else "Update identity", summaryTarget, "running", "persona")
            updateDruleIdentity(
                assistantName = clean.ifBlank { null },
                userCallName = newCall,
                toneStyle = newTone,
                customPersona = newPersona
            )
            val actualCfg = app.drule.snapshot().config
            val actual = actualCfg.assistantName
            val persistError = when {
                clean.isNotBlank() && actual != clean -> app.drule.lastSaveError.ifBlank { "rename did not persist (still '$actual')" }
                newCall != null && actualCfg.userCallName != newCall -> app.drule.lastSaveError.ifBlank { "userCallName did not persist" }
                newTone != null && actualCfg.toneStyle != newTone -> app.drule.lastSaveError.ifBlank { "toneStyle did not persist" }
                newPersona != null && actualCfg.customPersona != newPersona -> app.drule.lastSaveError.ifBlank { "customPersona did not persist" }
                else -> ""
            }
            if (persistError.isNotBlank()) {
                finishDruleActivity(actId, if (zh) "设定未生效：$persistError" else "Identity failed: $persistError", false)
                emitReceipt(makeReceipt("rename_self", clean.ifBlank { before }, before, actual, ok = false, error = persistError))
                return "ERROR: $persistError"
            }
            finishDruleActivity(actId, if (zh) "已更新设定：$actual" else "Updated identity: $actual", true)
            emitReceipt(
                makeReceipt(
                    tool = "rename_self",
                    target = actual,
                    before = before,
                    after = actual,
                    ok = true,
                    undoKind = "rename",
                    undoPayload = linkedMapOf("name" to before, "callName" to cfg.userCallName, "tone" to cfg.toneStyle, "persona" to cfg.customPersona)
                )
            )
            "OK: assistantName '$before' -> '$actual', userCallName='${actualCfg.userCallName}', tone=${actualCfg.toneStyle}"
        }
        "read_notifications" -> {
            val actId = recordDruleActivity(if (zh) "读取当前通知" else "Read notifications", if (zh) "静默扫描通知栏与本地收件箱" else "Scanning shade & inbox", "running", "notif")
            if (!DruleNotificationListenerService.isAccessGranted(ctx)) {
                finishDruleActivity(actId, if (zh) "未开启系统通知读取权限" else "Notification access missing", false)
                return "ERROR: OS Notification Listener permission is not enabled yet. Tell the user to open Drule Control Center -> 守卫 -> enable Notification Listener."
            }
            val (added, total) = DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
            val limit = argInt("limit", 40).coerceIn(1, 200)
            val incSum = argBool(args, "includeSummarized", true)
            val list = app.drule.snapshot().inboxNotifications
                .filter { incSum || !it.summarized }
                .takeLast(limit)
                .reversed()
            finishDruleActivity(actId, if (zh) "静默同步新增 $added 条，共 $total 条" else "+$added new, $total total", true)
            if (list.isEmpty()) "OK: pulled now (+$added new), inbox currently has 0 non-noise notifications."
            else {
                val nowRead = System.currentTimeMillis()
                "OK (+$added newly pulled, $total total):\n" + list.joinToString("\n") { n ->
                    val stamp = DruleProactiveScheduler.formatAgeStamp(n.ts, nowRead, zh)
                    val archived = if (n.summarized) (if (zh) "·已归档" else "·archived") else ""
                    "- [${n.appLabel}${if (n.urgent) "·URGENT" else ""}$archived | $stamp] ${n.title}: ${n.text.take(220)}"
                }
            }
        }
        "summarize_notifications" -> {
            if (policyDecision?.first == false || DruleSentinelGate.shouldFreezeForTier("summarize_notifications", cfg.sandboxMode)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "汇总分类通知" else "Classify notifications",
                    toolName = "summarize_notifications",
                    targetSummary = if (zh) "将未汇总通知发送至模型分类" else "Send inbox notifications to model for digest",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused summarizing notifications."
            }
            val actId = recordDruleActivity(
                title = if (zh) "汇总分类通知" else "Classify notifications",
                summary = if (zh) "正在读取系统通知栏…" else "Reading active notifications…",
                status = "running",
                iconKind = "notif",
                initialStep = if (zh) "读取系统通知栏" else "Reading active notifications"
            )
            DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
            val inboxNow = app.drule.snapshot().inboxNotifications.size
            appendDruleActivityStep(
                actId,
                label = if (zh) "已同步收件箱（共 $inboxNow 条）" else "Synced inbox ($inboxNow items)",
                status = "done"
            )
            val ok = DruleProactiveScheduler.summarizeNotificationsSync(
                ctx,
                force = true,
                activityId = actId,
                skipNestedModel = invokedFromMcp
            )
            val snapAfter = app.drule.snapshot()
            val archivedCount = snapAfter.inboxNotifications.count { it.summarized }
            val pendingCount = snapAfter.inboxNotifications.count { !it.summarized }
            finishDruleActivity(
                actId,
                if (ok) (if (zh) "已完成分类并归档（已归档 $archivedCount 条）" else "Digest created & archived ($archivedCount archived)")
                else (if (zh) "暂无可汇总通知" else "Inbox empty"),
                ok
            )
            if (ok) "OK: notifications classified and marked as archived in-app (archived=$archivedCount, pending=$pendingCount). A summary card has been posted."
            else "EMPTY: no notifications in inbox yet."
        }
        "list_workspace_files" -> {
            val sub = argStr("subpath")
            val dir = if (sub.isBlank()) wsRoot else safeWorkspaceTarget(wsRoot, sub, allowRoot = true) ?: return "ERROR: path outside workspace"
            val actId = recordDruleActivity(if (zh) "查看工作区文件" else "List workspace", sub.ifBlank { "/" }, "running", "file")
            val files = dir.listFiles()?.sortedBy { it.name }?.take(120)?.joinToString("\n") { f ->
                "${if (f.isDirectory) "[DIR]" else "[FILE]"} ${f.name} (${f.length()}B)"
            }.orEmpty()
            finishDruleActivity(actId, if (zh) "列出 ${dir.listFiles()?.size ?: 0} 项" else "Listed", true)
            files.ifBlank { "(empty workspace)" }
        }
        "read_workspace_file" -> {
            val p = argStr("path")
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: invalid path $p"
            if (!f.isFile) return "ERROR: file not found: $p"
            val actId = recordDruleActivity(if (zh) "读取文件" else "Read file", p, "running", "file")
            val maxBytes = 256_000L
            val txt = runCatching {
                f.inputStream().use { inp ->
                    val buf = ByteArray(maxBytes.toInt())
                    val n = inp.read(buf)
                    if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
                }
            }.getOrDefault("")
            finishDruleActivity(actId, "$p (${f.length()}B)", true)
            if (f.length() > maxBytes) "$txt\n\n[Truncated at 256KB]" else txt
        }
        "write_workspace_file" -> {
            val p = argStr("path")
            if (DruleSentinelGate.shouldFreezeForTier("write_workspace_file", cfg.sandboxMode, p)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "写入工作区文件" else "Write workspace file",
                    toolName = "write_workspace_file",
                    targetSummary = p,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Drule is in READ_ONLY mode. Created Sentinel approval card + Dynamic Island alert for writing $p."
            }
            val content = args["content"]?.toString().orEmpty()
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: invalid path $p"
            val existed = f.isFile
            val prevContent = if (existed && f.length() <= 12_000L) runCatching { f.readText(Charsets.UTF_8) }.getOrNull() else null
            val actId = recordDruleActivity(if (existed) (if (zh) "更新文件" else "Update file") else (if (zh) "创建文件" else "Create file"), p, "running", "file")
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                val rel = f.relativeTo(wsRoot).path.replace('\\', '/')
                fileChangesOut.add(TurnFileChange(path = rel, op = if (existed) "modify" else "create", adds = content.lines().size, dels = 0))
                finishDruleActivity(actId, "$rel (${content.length} chars)", true)
                val canUndo = (!existed || prevContent != null) && content.length <= 12_000
                emitReceipt(
                    makeReceipt(
                        tool = "write_workspace_file",
                        target = rel,
                        before = if (existed) "exists" else "new",
                        after = "${content.length} chars",
                        ok = true,
                        undoKind = if (canUndo) "restore_file" else "",
                        undoPayload = if (canUndo) linkedMapOf("workspaceId" to wsId, "path" to rel, "existed" to existed, "content" to prevContent.orEmpty()) else emptyMap()
                    )
                )
                "OK: wrote $rel (${content.length} chars)"
            }.getOrElse {
                finishDruleActivity(actId, it.message.orEmpty(), false)
                emitReceipt(makeReceipt("write_workspace_file", p, ok = false, error = it.message.orEmpty()))
                "ERROR: ${it.message}"
            }
        }
        "edit_workspace_file" -> {
            val p = argStr("path")
            if (DruleSentinelGate.shouldFreezeForTier("edit_workspace_file", cfg.sandboxMode, p)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "编辑工作区文件" else "Edit workspace file",
                    toolName = "edit_workspace_file",
                    targetSummary = p,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Drule is in READ_ONLY mode. Created Sentinel approval card + Dynamic Island alert for editing $p."
            }
            val target = args["target"]?.toString().orEmpty()
            val repl = args["replacement"]?.toString().orEmpty()
            if (target.isEmpty()) return "ERROR: target snippet cannot be empty"
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: invalid path $p"
            if (!f.isFile) return "ERROR: file not found: $p"
            val actId = recordDruleActivity(if (zh) "编辑文件" else "Edit file", p, "running", "file")
            val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
            val idx = raw.indexOf(target)
            if (idx < 0) {
                finishDruleActivity(actId, "target not found", false)
                emitReceipt(makeReceipt("edit_workspace_file", p, ok = false, error = "target not found"))
                return "ERROR: target snippet not found in $p"
            }
            val updated = raw.substring(0, idx) + repl + raw.substring(idx + target.length)
            f.writeText(updated, Charsets.UTF_8)
            val rel = f.relativeTo(wsRoot).path.replace('\\', '/')
            fileChangesOut.add(TurnFileChange(path = rel, op = "modify", adds = repl.lines().size, dels = target.lines().size))
            finishDruleActivity(actId, "$rel 已更新", true)
            val canUndo = raw.length <= 12_000
            emitReceipt(
                makeReceipt(
                    tool = "edit_workspace_file",
                    target = rel,
                    before = target.take(40),
                    after = repl.take(40),
                    ok = true,
                    undoKind = if (canUndo) "restore_file" else "",
                    undoPayload = if (canUndo) linkedMapOf("workspaceId" to wsId, "path" to rel, "existed" to true, "content" to raw) else emptyMap()
                )
            )
            "OK: edited $rel"
        }
        "delete_workspace_file", "delete_file" -> {
            val p = argStr("path")
            if (p.isBlank()) return "ERROR: delete_workspace_file requires a non-empty 'path'"
            if (safeWorkspaceTarget(wsRoot, p, allowRoot = false) == null) return "ERROR: invalid or out-of-workspace path '$p'"
            // Always require Sentinel approval for irreversible file deletion across all tiers
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除工作区文件" else "Delete file",
                toolName = "delete_workspace_file",
                targetSummary = p,
                args = args,
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card + Dynamic Island notification for deleting $p. Wait for user Deny or Allow once."
        }
        "web_fetch" -> {
            val url = argStr("url")
            val actId = recordDruleActivity(if (zh) "联网查询" else "Fetch URL", url.take(64), "running", "web")
            val resp = PhoneHttp.call(url, method = "GET", maxBytes = 256_000L, connectTimeoutMs = 10_000, readTimeoutMs = 15_000, cancelTag = "drule_fetch")
            finishDruleActivity(actId, if (resp.ok) "HTTP ${resp.code} (${resp.text.length}B)" else "HTTP ${resp.code} ${resp.err}", resp.ok)
            if (resp.ok) resp.text else "ERROR: HTTP ${resp.code} ${resp.err}"
        }
        "web_search" -> {
            val q = argStr("query")
            if (q.isBlank()) return "ERROR: empty query"
            val actId = recordDruleActivity(if (zh) "联网搜索" else "Web search", q.take(64), "running", "web")
            val out = runCatching {
                val res = app.harness.net.webSearch(mapOf("query" to q, "max_results" to argInt("limit", 6)))
                if (res.ok) res.body else "ERROR: ${res.body}"
            }.getOrElse { "ERROR: ${it.message}" }
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else (if (zh) "搜索完成" else "Search done"), !out.startsWith("ERROR:"))
            out
        }
        "tech_hot" -> {
            val actId = recordDruleActivity(if (zh) "科技热点" else "Tech trends", "HN / GitHub", "running", "web")
            val out = runCatching {
                val res = app.harness.net.techHot(mapOf("source" to argStr("source").ifBlank { "all" }, "limit" to argInt("limit", 10)))
                if (res.ok) res.body else "ERROR: ${res.body}"
            }.getOrElse { "ERROR: ${it.message}" }
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else (if (zh) "热点已拉取" else "Loaded"), !out.startsWith("ERROR:"))
            out
        }
        "git_status" -> runCatching {
            app.workspaces.withScope(wsId) { app.harness.runtimes.runGit("git_status", emptyMap()).body }
        }.getOrElse { "ERROR: ${it.message}" }
        "git_log" -> runCatching {
            app.workspaces.withScope(wsId) { app.harness.runtimes.runGit("git_log", mapOf("limit" to argInt("limit", 10))).body }
        }.getOrElse { "ERROR: ${it.message}" }
        "github_repo" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Repo", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.repoInfo(ctx, repo)
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else (if (zh) "仓库信息已读取" else "Repo fetched"), !out.startsWith("ERROR:"))
            out
        }
        "github_issues" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Issues", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listIssues(ctx, repo, argStr("state").ifBlank { "open" }, argInt("limit", 10))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Issues loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_prs" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub PRs", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listPrs(ctx, repo, argStr("state").ifBlank { "open" }, argInt("limit", 10))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "PRs loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_releases" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Releases", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listReleases(ctx, repo, argInt("limit", 6))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Releases loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_ci" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Actions", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listCiRuns(ctx, repo, argInt("limit", 8))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "CI runs loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_read_file" -> {
            val repo = argStr("repo")
            val path = argStr("path")
            val actId = recordDruleActivity("GitHub File", "$repo:$path".take(64), "running", "file")
            val out = GitHubConnectorEngine.readFile(ctx, repo, path, argStr("ref"))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "File read", !out.startsWith("ERROR:"))
            out
        }
        "github_search" -> {
            val q = argStr("query")
            val actId = recordDruleActivity("GitHub Search", q.take(64), "running", "web")
            val out = GitHubConnectorEngine.search(ctx, q, argStr("type").ifBlank { "repositories" }, argInt("limit", 8))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Search done", !out.startsWith("ERROR:"))
            out
        }
        "github_notifications" -> {
            val actId = recordDruleActivity("GitHub Notifs", if (zh) "未读通知" else "Unread", "running", "notif")
            val out = GitHubConnectorEngine.notifications(ctx, argInt("limit", 10))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Loaded", !out.startsWith("ERROR:"))
            out
        }
        "add_watcher" -> {
            val url = argStr("url")
            val title = argStr("title").ifBlank { url.take(36) }
            val kind = argStr("kind").ifBlank { if (url.startsWith("github://", true) || url.contains("github.com/", true)) "github" else "web" }
            if (url.isBlank()) return "ERROR: watcher url is required (e.g. github://owner/repo/releases or https://...)"
            if (DruleSentinelGate.shouldFreezeForTier("add_watcher", cfg.sandboxMode, url)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "新增盯防项" else "Add watcher",
                    toolName = "add_watcher",
                    targetSummary = "$title ($url)",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused adding watcher '$title'."
            }
            val w = DruleWatcher(
                id = "dw_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                title = title,
                kind = kind,
                url = url,
                keyword = argStr("keyword"),
                intervalMinutes = argInt("intervalMinutes", 60).coerceIn(15, 1440),
                enabled = true
            )
            addOrUpdateDruleWatcher(w)
            val saved = app.drule.snapshot().watchers.any { it.id == w.id }
            if (!saved) {
                val err = app.drule.lastSaveError.ifBlank { "watcher did not persist" }
                emitReceipt(makeReceipt("add_watcher", title, ok = false, error = err))
                return "ERROR: $err"
            }
            recordDruleActivity(if (zh) "新增盯防" else "Added watcher", title, "done", "routine")
            emitReceipt(makeReceipt("add_watcher", title, before = "", after = url, ok = true, undoKind = "add_watcher", undoPayload = mapOf("id" to w.id)))
            "OK: added watcher id=${w.id} title='$title' url=$url kind=$kind"
        }
        "list_watchers", "watcher_list" -> {
            val list = app.drule.snapshot().watchers
            if (list.isEmpty()) "No watchers configured yet."
            else list.joinToString("\n") { "- id=${it.id} title=${it.title} kind=${it.kind} url=${it.url} enabled=${it.enabled} last=${it.lastSummary}" }
        }
        "delete_watcher" -> {
            val id = argStr("id")
            if (id.isBlank()) return "ERROR: delete_watcher requires 'id'"
            val targetWatcher = app.drule.snapshot().watchers.firstOrNull { it.id == id }
                ?: return "ERROR: watcher not found (id=$id)".also {
                    emitReceipt(makeReceipt("delete_watcher", id, ok = false, error = it))
                }
            // Irreversible deletion requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除盯防项" else "Delete watcher",
                toolName = "delete_watcher",
                targetSummary = "${targetWatcher.title} ($id)",
                args = mapOf("id" to id),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for deleting watcher '${targetWatcher.title}' ($id)."
        }
        "add_routine" -> {
            val title = argStr("title")
            if (title.isBlank()) return "ERROR: add_routine requires a non-empty 'title'"
            if (DruleSentinelGate.shouldFreezeForTier("add_routine", cfg.sandboxMode, title)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "创建定时例程" else "Create routine",
                    toolName = "add_routine",
                    targetSummary = title,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused creating routine '$title'. Waiting for user Allow once."
            }
            val prompt = argStr("prompt").ifBlank { title }
            val h = argInt("hour", 9)
            val m = argInt("minute", 0)
            val iv = argInt("intervalMinutes", 0)
            val once = argBool(args, "oneShot", false)
            val trig = (args["triggerAtMs"] as? Number)?.toLong() ?: args["triggerAtMs"]?.toString()?.toLongOrNull() ?: 0L
            val created = addDruleRoutineReturning(title, prompt, h, m, iv, once, trig)
            val added = app.drule.snapshot().routines.firstOrNull { it.id == created.id }
            if (added == null) {
                val err = app.drule.lastSaveError.ifBlank { "routine did not persist" }
                emitReceipt(makeReceipt("add_routine", title, ok = false, error = err))
                return "ERROR: $err"
            }
            emitReceipt(makeReceipt("add_routine", title, after = if (iv > 0) "every ${iv}m" else DruleSchedulePlanner.formatHm(h, m), ok = true, undoKind = "add_routine", undoPayload = mapOf("id" to added.id)))
            "OK: added routine id=${added.id} title='$title' (${if (iv > 0) "every ${iv}m" else DruleSchedulePlanner.formatHm(h, m)}${if (once) " once" else ""})"
        }
        "list_routines", "routine_list" -> {
            val list = app.drule.snapshot().routines
            if (list.isEmpty()) "No custom routines yet."
            else list.joinToString("\n") { "- id=${it.id} title=${it.title} enabled=${it.enabled} time=${if (it.intervalMinutes > 0) "${it.intervalMinutes}m" else DruleSchedulePlanner.formatHm(it.hour, it.minute)} last=${it.lastSummary}" }
        }
        "toggle_routine" -> {
            val id = argStr("id")
            val en = argBool(args, "enabled", true)
            val existing = app.drule.snapshot().routines.firstOrNull { it.id == id }
                ?: return "ERROR: routine not found (id=$id)".also {
                    emitReceipt(makeReceipt("toggle_routine", id, ok = false, error = it))
                }
            if (DruleSentinelGate.shouldFreezeForTier("toggle_routine", cfg.sandboxMode, id)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "开关定时例程" else "Toggle routine",
                    toolName = "toggle_routine",
                    targetSummary = "${existing.title} -> $en",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused toggling routine '$id'."
            }
            val ok = toggleDruleRoutine(id, en)
            if (!ok) {
                val err = "ERROR: routine not found or failed to save (id=$id)"
                emitReceipt(makeReceipt("toggle_routine", existing.title, ok = false, error = err))
                return err
            }
            emitReceipt(
                makeReceipt(
                    tool = "toggle_routine",
                    target = existing.title,
                    before = if (existing.enabled) "on" else "off",
                    after = if (en) "on" else "off",
                    ok = true,
                    undoKind = "toggle_routine",
                    undoPayload = mapOf("id" to id, "enabled" to existing.enabled)
                )
            )
            "OK: routine $id enabled=$en"
        }
        "delete_routine" -> {
            val id = argStr("id")
            if (id.isBlank()) return "ERROR: delete_routine requires 'id'"
            val targetRt = app.drule.snapshot().routines.firstOrNull { it.id == id }
                ?: return "ERROR: routine not found (id=$id)".also {
                    emitReceipt(makeReceipt("delete_routine", id, ok = false, error = it))
                }
            // Irreversible deletion requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除定时例程" else "Delete routine",
                toolName = "delete_routine",
                targetSummary = "${targetRt.title} ($id)",
                args = mapOf("id" to id),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for deleting routine '${targetRt.title}' ($id)."
        }
        "list_memories" -> {
            val list = app.drule.snapshot().memories
            if (list.isEmpty()) "No Drule memories saved yet."
            else list.joinToString("\n") { m ->
                "- id=${m.id} kind=${m.kind} pinned=${m.pinned} title=${m.title} detail=${m.detail.take(180)}"
            }
        }
        "save_memory" -> {
            val kind = DruleMemoryV2.normalizeKind(argStr("kind").ifBlank { "fact" })
            val title = argStr("title")
            val detail = argStr("detail").ifBlank { title }
            val pinned = argBool(args, "pinned", false)
            val tags = (args["tags"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank)?.take(24) }
                ?: argStr("tags").split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }.take(8)
            if (detail.isBlank()) return "ERROR: save_memory requires non-empty 'detail' or 'title'"
            if (DruleSentinelGate.shouldFreezeForTier("save_memory", cfg.sandboxMode, title)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "保存个人记忆" else "Save memory",
                    toolName = "save_memory",
                    targetSummary = title.ifBlank { detail.take(48) },
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused saving memory."
            }
            val memTitle = title.ifBlank { detail.take(24) }
            val existing = app.drule.snapshot().memories
            val conflict = DruleMemoryV2.findConflict(existing, kind, memTitle, detail)
            // Only hold explicit chat save_memory calls in draft review when the user explicitly turned on draft mode.
            // Otherwise save/update immediately (with full 1-tap Undo receipt if replacing a conflicting entry!).
            if (cfg.memoryDraftReviewEnabled) {
                val draft = DruleMemoryDraft(
                    id = "dmd_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                    kind = kind,
                    title = memTitle,
                    detail = detail,
                    source = "user_chat",
                    confidence = 0.85f,
                    conflictId = conflict?.id.orEmpty(),
                    conflictTitle = conflict?.title.orEmpty(),
                    tags = tags
                )
                app.drule.update { cur -> cur.copy(memoryDrafts = (listOf(draft) + cur.memoryDrafts).take(40)) }
                refreshDrule()
                emitReceipt(makeReceipt("save_memory", memTitle, before = conflict?.title.orEmpty(), after = if (zh) "待审核草稿" else "Pending draft", ok = true))
                return "PENDING_DRAFT: Queued memory draft '${draft.title}' (${draft.id})${if (conflict != null) " — conflicts with '${conflict.title}'" else ""}. Ask user to confirm or edit in Memory tab."
            }
            val now = System.currentTimeMillis()
            val item = DruleMemoryItem(
                id = conflict?.id ?: "dm_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                kind = kind,
                title = memTitle,
                detail = detail,
                updatedAt = now,
                source = "user_chat",
                confidence = 0.95f,
                lastUsedAt = now,
                pinned = pinned || (conflict?.pinned == true),
                workspaceId = wsId,
                tags = (conflict?.tags.orEmpty() + tags).distinct()
            )
            addOrUpdateDruleMemory(item)
            val saved = app.drule.snapshot().memories.any { it.id == item.id }
            if (!saved) {
                val err = app.drule.lastSaveError.ifBlank { "memory did not persist" }
                emitReceipt(makeReceipt("save_memory", item.title, ok = false, error = err))
                return "ERROR: $err"
            }
            recordDruleActivity(
                if (conflict != null) (if (zh) "更新记忆偏好" else "Updated memory") else (if (zh) "记住新信息" else "Saved memory"),
                item.title,
                "done",
                "memory"
            )
            emitReceipt(
                if (conflict != null) {
                    makeReceipt(
                        tool = "save_memory",
                        target = item.title,
                        before = conflict.detail.take(40),
                        after = detail.take(60),
                        ok = true,
                        undoKind = "restore_memory",
                        undoPayload = mapOf("id" to conflict.id, "kind" to conflict.kind, "title" to conflict.title, "detail" to conflict.detail)
                    )
                } else {
                    makeReceipt("save_memory", item.title, after = detail.take(60), ok = true, undoKind = "save_memory", undoPayload = mapOf("id" to item.id))
                }
            )
            if (conflict != null) "OK: updated existing memory id=${item.id} title='${item.title}' immediately (reversible)."
            else "OK: saved memory id=${item.id} title='${item.title}' immediately (reversible)."
        }
        "delete_memory" -> {
            val id = argStr("id")
            if (id.isBlank()) return "ERROR: delete_memory requires 'id'"
            val targetMem = app.drule.snapshot().memories.firstOrNull { it.id == id }
                ?: return "ERROR: memory not found (id=$id)".also {
                    emitReceipt(makeReceipt("delete_memory", id, ok = false, error = it))
                }
            // Irreversible deletion requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除个人记忆" else "Delete memory",
                toolName = "delete_memory",
                targetSummary = "${targetMem.title} ($id)",
                args = mapOf("id" to id),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for deleting memory '${targetMem.title}' ($id)."
        }
        "check_quotas" -> {
            val actId = recordDruleActivity(if (zh) "查询各后端额度" else "Check quotas", if (zh) "读取 DSH/Codex/Agy/API 余额" else "Probing accounts", "running", "quota")
            val q = formatAllQuotasSummary(zh)
            finishDruleActivity(actId, if (zh) "已读取最新额度" else "Quotas read", true)
            q
        }
        "delegate_to_group" -> {
            val t = argStr("title")
            val msg = argStr("message")
            if (t.isBlank() && msg.isBlank()) return "ERROR: delegate_to_group requires 'title' or 'message'"
            // External cross-chat dispatch always requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "转发到群聊" else "Delegate to group",
                toolName = "delegate_to_group",
                targetSummary = t.ifBlank { msg.take(60) },
                args = mapOf("title" to t, "message" to msg),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for forwarding '$t' to group chat."
        }
        "list_docs" -> {
            ensureDruleBrainDocsSeeded()
            val list = DruleBrainDocs.listDocs(druleBrainDir())
            "Shared Brain Docs (model-agnostic single source of truth):\n" + list.joinToString("\n") { (n, sz, _) -> "- $n (${sz}B)" }
        }
        "read_doc" -> {
            ensureDruleBrainDocsSeeded()
            val name = argFirstStr(args, "name", "doc", "file")
            val (ok, body) = DruleBrainDocs.readDoc(druleBrainDir(), name)
            if (!ok) body else body.ifBlank { "(empty $name)" }
        }
        "update_doc" -> {
            ensureDruleBrainDocsSeeded()
            val name = argFirstStr(args, "name", "doc", "file")
            val content = args["content"]?.toString().orEmpty()
            if (name.isBlank() || content.isBlank()) return "ERROR: update_doc requires non-empty 'name' and 'content'"
            if (DruleSentinelGate.shouldFreezeForTier("save_memory", cfg.sandboxMode, name)) {
                return "PAUSED_SENTINEL: Read-only mode paused updating brain doc '$name'."
            }
            val (ok, msg) = DruleBrainDocs.writeDoc(druleBrainDir(), name, content)
            if (ok) {
                emitReceipt(makeReceipt("update_doc", name, after = "${content.length} chars", ok = true))
                // If user/assistant manually updated SOUL.md name line (zh or en), keep DruleConfig.assistantName in sync!
                if (DruleBrainDocs.normalizeDocName(name) == "SOUL.md") {
                    Regex("""^- (?:名字|Name)[：:]\s*(.+)$""", RegexOption.MULTILINE).find(content)?.groupValues?.getOrNull(1)?.trim()
                        ?.takeIf { it.isNotBlank() && it != cfg.assistantName }?.let { newNm ->
                            updateDruleConfig { it.copy(assistantName = sanitizeAssistantName(newNm)) }
                        }
                }
            } else {
                emitReceipt(makeReceipt("update_doc", name, ok = false, error = msg))
            }
            msg
        }
        "append_journal" -> {
            ensureDruleBrainDocsSeeded()
            val tag = argFirstStr(args, "tag").ifBlank { "note" }.take(24)
            val text = argFirstStr(args, "text", "entry", "note", "detail")
            if (text.isBlank()) return "ERROR: append_journal requires non-empty 'text'"
            DruleBrainDocs.appendJournal(druleBrainDir(), tag, text)
            emitReceipt(makeReceipt("append_journal", tag, after = text.take(60), ok = true))
            "OK: appended to JOURNAL.md"
        }
        "calendar_list" -> {
            if (!DruleCalendarReader.hasPermission(ctx)) {
                return "ERROR: READ_CALENDAR permission not granted."
            }
            val hours = argInt("hoursAhead", 24).coerceIn(1, 336)
            val events = DruleCalendarReader.upcomingEvents(ctx, hours)
            val overlap = DruleCalendarReader.detectFirstOverlap(events)
            val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
            buildString {
                if (events.isEmpty()) append("No upcoming calendar events in next ${hours}h.")
                else events.forEach { ev -> appendLine("- ${fmt.format(java.util.Date(ev.startMs))}–${fmt.format(java.util.Date(ev.endMs))} ${ev.title}") }
                if (overlap != null) appendLine("OVERLAP: ${overlap.first.title} x ${overlap.second.title}")
            }.trim()
        }
        "calendar_create" -> {
            if (policyDecision?.first == false) return "PAUSED_SENTINEL: ${policyDecision.second}"
            val title = argStr("title")
            val startMs = (args["startMs"] as? Number)?.toLong() ?: args["startMs"]?.toString()?.toLongOrNull() ?: 0L
            val endMs = (args["endMs"] as? Number)?.toLong() ?: args["endMs"]?.toString()?.toLongOrNull() ?: (startMs + 3_600_000L)
            if (title.isBlank() || startMs <= 0L) return "ERROR: calendar_create requires 'title' and 'startMs'."
            val res = DruleCalendarWriter.insertEvent(ctx, title, argStr("description"), startMs, endMs)
            res.fold(
                onSuccess = { evId ->
                    emitReceipt(makeReceipt("calendar_create", title, after = "event#$evId", ok = true))
                    "OK: created calendar event id=$evId title='$title'"
                },
                onFailure = { err ->
                    emitReceipt(makeReceipt("calendar_create", title, ok = false, error = err.message.orEmpty()))
                    "ERROR: ${err.message}"
                }
            )
        }
        "space_list" -> {
            val list = runCatching { app.spaces.list() }.getOrDefault(emptyList())
            if (list.isEmpty()) "No Agent Spaces created yet."
            else list.joinToString("\n") { sp ->
                val done = sp.items.count { it.done }
                "- id=${sp.id} title='${sp.title}' kind=${sp.kind} progress=$done/${sp.items.size}"
            }
        }
        "space_create" -> {
            if (policyDecision?.first == false) return "PAUSED_SENTINEL: ${policyDecision.second}"
            val title = argStr("title")
            if (title.isBlank()) return "ERROR: space_create requires 'title'."
            val items = (args["items"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }.orEmpty()
            val created = app.spaces.create(
                title = title,
                subtitle = argStr("subtitle"),
                kind = argStr("kind").ifBlank { "tracker" },
                badge = argStr("badge").ifBlank { "Drule" },
                itemTitles = items,
                linkedSessionId = "drule_chat"
            )
            scope.launch(Dispatchers.Main.immediate) { refreshSpaces() }
            emitReceipt(makeReceipt("space_create", title, after = created.id, ok = true))
            "OK: created space id=${created.id} title='${created.title}'"
        }
        "space_toggle_item" -> {
            if (policyDecision?.first == false) return "PAUSED_SENTINEL: ${policyDecision.second}"
            val spId = argStr("spaceId")
            val itemId = argStr("itemId")
            if (spId.isBlank() || itemId.isBlank()) return "ERROR: space_toggle_item requires 'spaceId' and 'itemId'."
            app.spaces.toggleItem(spId, itemId)
            scope.launch(Dispatchers.Main.immediate) { refreshSpaces() }
            emitReceipt(makeReceipt("space_toggle_item", "$spId/$itemId", ok = true))
            "OK: toggled item $itemId in space $spId"
        }
        "side_chat_create" -> {
            if (policyDecision?.first == false) return "PAUSED_SENTINEL: ${policyDecision.second}"
            val sc = createDruleSideChat(argStr("title"))
            emitReceipt(makeReceipt("side_chat_create", sc.title, after = sc.id, ok = true))
            "OK: created side chat id=${sc.id} title='${sc.title}'"
        }
        "side_chat_post_summary" -> {
            if (policyDecision?.first == false) return "PAUSED_SENTINEL: ${policyDecision.second}"
            val cid = argFirstStr(args, "chatId", "id")
            if (cid.isBlank()) return "ERROR: side_chat_post_summary requires 'chatId'."
            val sc = app.drule.snapshot().sideChats.firstOrNull { it.id == cid }
                ?: return "ERROR: side chat not found ($cid)."
            val explicit = argStr("summary")
            if (explicit.isNotBlank()) {
                app.drule.update { cur ->
                    cur.copy(
                        feed = cur.feed + DruleFeedItem(
                            id = "df_sc_${System.currentTimeMillis().toString(36)}",
                            source = DruleSourceType.USER_CHAT,
                            leadText = if (zh) "来自支线对话「${sc.title}」的结论：\n\n$explicit" else "Summary from side chat \"${sc.title}\":\n\n$explicit"
                        )
                    )
                }
                scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
            } else {
                postDruleSideChatSummaryToMain(cid)
            }
            emitReceipt(makeReceipt("side_chat_post_summary", sc.title, ok = true))
            "OK: posted summary from '${sc.title}' to main chat"
        }
        "connector_list" -> {
            val conns = CustomConnectorEngine.list(ctx)
            if (conns.isEmpty()) "No custom HTTPS connectors configured yet."
            else conns.joinToString("\n") { c ->
                "- id=${c.id} name='${c.name}' method=${c.method} enabled=${c.enabled}"
            }
        }
        "connector_run" -> {
            if (policyDecision?.first == false) return "PAUSED_SENTINEL: ${policyDecision.second}"
            val cid = argFirstStr(args, "id", "connectorId", "name")
            if (cid.isBlank()) return "ERROR: connector_run requires 'id'."
            val params = (args["params"] as? Map<*, *>)?.entries
                ?.mapNotNull { (k, v) -> k?.toString()?.let { it to (v?.toString().orEmpty()) } }
                ?.toMap().orEmpty()
            val (ok, body) = CustomConnectorEngine.execute(ctx, cid, params, confirmedByUser = false)
            if (ok) body else if (body.startsWith("CONFIRM_REQUIRED:")) "PAUSED_SENTINEL: $body" else body
        }
        else -> "ERROR: unknown action '$normTool'"
    }
}
