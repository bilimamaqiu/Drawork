package com.dra.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dra.app.harness.*
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BACKEND_LEAK_RX = Regex(
    """\b(codex|dsh|antigravity|agy|gemini|gpt|deepseek|openai|claude|byok|sonnet|opus|haiku|qwen|llama|minimax|kimi|glm|grok)\b""",
    RegexOption.IGNORE_CASE
)

private fun sanitizePublicStatusLabel(raw: String, mood: String, zh: Boolean, tick: Int): String {
    val clean = raw.trim()
    if (clean.isBlank() || BACKEND_LEAK_RX.containsMatchIn(clean)) {
        return DrulePlayfulCopy.pickWorkingPhrase(zh, mood, tick)
    }
    return clean
}

/**
 * Drule Personal Assistant screen (v1.6 Muse-grade):
 * - Truly dead-centered floating HD live 3D Lantern-Bot header (`Menu` | HD 3D `DraBot3DWebStage` + Pill | `SideChat` + `Settings`)
 * - Zero bottom quick-strip clutter above `InputDock`
 * - Crisp front-facing `DraworkLanternBot3D` message avatars + softer layered glass reply bubbles
 * - Top status pill never leaks backend/model names
 * - Spring-animated modals, standalone Side-Chats sheet, full bilingual parity
 */
@Composable
fun DruleScreen(st: AppState, onPickAvatar: () -> Unit = {}) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val zh = LocalLang.current != "en"
    val scope = rememberCoroutineScope()
    val ds = st.druleState
    val cfg = ds.config
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var inputCursor by remember { mutableIntStateOf(0) }
    var showTierSheet by remember { mutableStateOf(false) }
    var confirmFullAccess by remember { mutableStateOf(false) }
    var showAddWatcher by remember { mutableStateOf(false) }
    var showAddMemory by remember { mutableStateOf(false) }
    var showImportMemory by remember { mutableStateOf(false) }
    var showSideChatsSheet by remember { mutableStateOf(false) }
    var newSideChatDraft by remember { mutableStateOf("") }
    var notifGranted by remember { mutableStateOf(DruleNotificationListenerService.isAccessGranted(ctx)) }
    var health by remember { mutableStateOf(DruleProactiveScheduler.probeHealth(ctx)) }
    var statusTick by remember { mutableIntStateOf(0) }
    var sendTrigger by remember { mutableIntStateOf(0) }
    val curTier = remember(cfg.sandboxMode) { SandboxMode.fromRaw(cfg.sandboxMode) }
    val pendingSentinelCount = remember(ds.feed) {
        ds.feed.flatMap { it.cards }.filterIsInstance<DruleCard.SentinelGateCard>().count { it.status == "pending" }
    }

    var expandedCard by remember { mutableStateOf<DruleCard.CustomViewCard?>(null) }
    var lastExpandedCard by remember { mutableStateOf<DruleCard.CustomViewCard?>(null) }
    LaunchedEffect(expandedCard) { if (expandedCard != null) lastExpandedCard = expandedCard }

    var ccTabIdx by remember { mutableIntStateOf(0) }

    // Unified Side Chat rendered directly inside DruleScreen (same 3D hero, cards, streaming, attachments, Stop).
    val activeSideChat = remember(st.activeDruleSideChatId, ds.sideChats) {
        st.activeDruleSideChatId?.let { id -> ds.sideChats.firstOrNull { it.id == id } }
    }
    LaunchedEffect(st.activeDruleSideChatId, activeSideChat) {
        if (st.activeDruleSideChatId != null && activeSideChat == null) {
            st.activeDruleSideChatId = null
        }
    }
    val inSideChat = activeSideChat != null
    val activeThreadKey = activeSideChat?.id ?: "__main__"
    val curAttachTarget = activeSideChat?.let { "drule_side_${it.id}" } ?: DRULE_ATTACH_TARGET
    val pendingAttaches = st.pendingAttachmentsFor(curAttachTarget)
    val draftsByThread = remember { mutableStateMapOf<String, String>() }
    val pendingSideQuotes = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(activeThreadKey) {
        val restored = draftsByThread[activeThreadKey].orEmpty()
        input = restored
        inputCursor = restored.length
    }

    val isCurRunning = activeSideChat?.let { it.id in st.druleSideRunningIds } ?: st.druleRunning
    val curStreamText = activeSideChat?.let { st.druleSideStreamingText[it.id].orEmpty() } ?: st.druleStreamingText
    val curStepLabel = activeSideChat?.let { st.druleSideLiveStepLabel[it.id].orEmpty() } ?: st.druleLiveStepLabel
    val curToolKind = activeSideChat?.let { st.druleSideLiveToolKind[it.id].orEmpty() } ?: st.druleLiveToolKind

    val displayItems: List<DruleFeedItem> = remember(inSideChat, ds.feed, activeSideChat?.messages) {
        val sc = activeSideChat
        if (sc == null) ds.feed
        else sc.messages.map { m ->
            DruleFeedItem(
                id = m.id,
                ts = m.ts,
                role = if (m.role == "user") "user" else "drule",
                source = DruleSourceType.USER_CHAT,
                leadText = m.text,
                tokensUsed = m.tokensUsed,
                cards = m.cards,
                attachments = m.attachments,
                receipts = m.receipts
            )
        }
    }

    // Consume routine "Edit in chat" prefill drafts cleanly onto main Drule.
    val prefillDraft = drulePrefillInput
    LaunchedEffect(prefillDraft) {
        if (prefillDraft.isNotBlank()) {
            val consumed = consumeDrulePrefillInput()
            if (consumed.isNotBlank()) {
                st.activeDruleSideChatId = null
                draftsByThread["__main__"] = consumed
                input = consumed
                inputCursor = consumed.length
            }
        }
    }

    val showAnySubSheet = expandedCard != null || showSideChatsSheet ||
        showImportMemory || showAddMemory || showAddWatcher || confirmFullAccess || showTierSheet

    BackHandler(enabled = showAnySubSheet || st.showDruleFullStage || st.showDruleControlCenter || inSideChat) {
        when {
            showSideChatsSheet -> showSideChatsSheet = false
            expandedCard != null -> expandedCard = null
            showImportMemory -> showImportMemory = false
            showAddMemory -> showAddMemory = false
            showAddWatcher -> showAddWatcher = false
            confirmFullAccess -> confirmFullAccess = false
            showTierSheet -> showTierSheet = false
            st.showDruleFullStage -> st.showDruleFullStage = false
            st.showDruleControlCenter -> st.showDruleControlCenter = false
            inSideChat -> st.activeDruleSideChatId = null
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                notifGranted = DruleNotificationListenerService.isAccessGranted(ctx)
                health = DruleProactiveScheduler.probeHealth(ctx)
                if (notifGranted) st.pullDruleNotificationsNow(silent = true)
                st.refreshAllBackendQuotas(manual = false)
                DruleProactiveScheduler.checkAndRunDueRoutinesAsync(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        st.refreshDrule()
        st.ensureDruleIntroIfNeeded()
        st.prewarmDruleBackend()
        st.refreshAllBackendQuotas(manual = false)
        if (notifGranted) st.pullDruleNotificationsNow(silent = true)
        DruleProactiveScheduler.checkAndRunDueRoutinesAsync(ctx)
        val tick = if (st.druleRunning) 6000L else 30_000L
        while (true) {
            kotlinx.coroutines.delay(tick)
            statusTick++
            if (statusTick % 2 == 0) {
                DruleProactiveScheduler.checkAndRunDueRoutinesAsync(ctx)
            }
            // Auto-refresh backend quotas smoothly without requiring manual taps.
            if (statusTick % 3 == 0 && !st.quotaRefreshing) {
                st.refreshAllBackendQuotas(manual = false)
            }
            // Organic probabilistic companion wake loop (zero metronomic timer, zero mood UI meters).
            val liveCfg = st.druleState.config
            val liveMind = st.druleState.mind
            val nowMs = System.currentTimeMillis()
            if (liveCfg.heartbeatEnabled && !st.druleRunning && !DruleProactivePolicy.isQuietNow(liveCfg, nowMs)) {
                if (liveMind.nextRandomWakeAt <= 0L) {
                    val seeded = DruleMindEngine.computeNextRandomWakeAt(liveMind, liveCfg.heartbeatIntervalMinutes, nowMs)
                    st.app.drule.update { cur -> cur.copy(mind = cur.mind.copy(nextRandomWakeAt = seeded)) }
                    st.refreshDrule()
                } else {
                    val minPostMutexMs = if (liveCfg.heartbeatIntervalMinutes <= 0) 15_000L else 60_000L
                    if (nowMs >= liveMind.nextRandomWakeAt && (nowMs - liveCfg.lastHeartbeatAt) >= minPostMutexMs) {
                        DruleProactiveScheduler.triggerNow(ctx, source = "heartbeat", forceBrief = false)
                    }
                }
            }
        }
    }

    if (!cfg.onboardingDone) {
        DruleOnboardingWizard(
            st = st,
            zh = zh,
            notifGranted = notifGranted,
            health = health,
            onRefreshPerms = {
                notifGranted = DruleNotificationListenerService.isAccessGranted(ctx)
                health = DruleProactiveScheduler.probeHealth(ctx)
            }
        )
        return
    }

    val liveStreamLen = curStreamText.length + (if (!inSideChat) st.druleStreamingReasoning.length else 0)
    val (showScrollToBottom, jumpToBottom) = rememberDraChatFollowState(
        listState = listState,
        sessionKey = activeSideChat?.let { "drule_side_${it.id}" } ?: "drule_main",
        followTrigger = Triple(displayItems.size, isCurRunning, liveStreamLen / 32),
        sendTrigger = sendTrigger
    )

    val liveMood = when {
        !inSideChat && pendingSentinelCount > 0 -> "alert"
        isCurRunning && curToolKind.isNotBlank() -> curToolKind
        isCurRunning -> st.druleCurrentMood.ifBlank { "thinking" }
        else -> {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            if (h in 0..5 || h >= 23) "sleepy" else st.druleCurrentMood.ifBlank { "idle" }
        }
    }
    val statusText = when {
        !inSideChat && pendingSentinelCount > 0 -> DrulePlayfulCopy.pickWorkingPhrase(zh, "sentinel", statusTick)
        isCurRunning && curStepLabel.isNotBlank() -> sanitizePublicStatusLabel(curStepLabel, liveMood, zh, statusTick)
        isCurRunning -> DrulePlayfulCopy.pickWorkingPhrase(zh, liveMood, statusTick)
        inSideChat -> if (zh) "旁聊" else "Side chat"
        else -> DrulePlayfulCopy.pickIdlePhrase(zh, statusTick)
    }

    val anyAuthGroup = remember(st.sessions) { st.sessions.any { it.mode == "group" && it.groupState?.druleBridgeAuthorized == true } }
    val showV130PrivacyNotice = cfg.onboardingDone && !cfg.privacyNoticeSeenV130 && (cfg.sourceNotifEnabled || anyAuthGroup)
    val sortedSideChats = remember(ds.sideChats) {
        ds.sideChats.sortedWith(compareByDescending<DruleSideChat> { it.pinned }.thenByDescending { it.updatedAt })
    }

    Box(Modifier.fillMaxSize().statusBarsPadding().windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))) {
        Column(Modifier.fillMaxSize()) {
            // Feed spans behind centered floating HD 3D Lantern-Bot header with soft translucent top scrim
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 178.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!inSideChat && showV130PrivacyNotice) {
                        item("drule_privacy_migration_notice") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = skin.surfaceSolid,
                                border = BorderStroke(0.85.dp, skin.warn.copy(alpha = 0.45f))
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Txt(if (zh) "隐私开关核对" else "Privacy check", style = T.capBold, color = skin.ink)
                                    Txt(
                                        value = buildString {
                                            if (cfg.sourceNotifEnabled) append(if (zh) "• 通知收件箱读取当前为「开启」\n" else "• Notification inbox read is currently ON\n")
                                            if (anyAuthGroup) append(if (zh) "• 存在已开启「跨应用隐私桥接」的群聊\n" else "• Some group chats have privacy bridge ON\n")
                                            append(if (zh) "静默开启问题已修复；你可保留或一键关闭。" else "Silent opt-ins are now fixed; keep or turn off below.")
                                        },
                                        style = T.micro,
                                        color = skin.sub
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (cfg.sourceNotifEnabled) {
                                            Surface(
                                                onClick = { st.updateDruleConfig { it.copy(sourceNotifEnabled = false, notifSummaryEnabled = false) } },
                                                shape = RoundedCornerShape(99.dp),
                                                color = skin.glassInset
                                            ) {
                                                Txt(if (zh) "关闭通知读取" else "Disable notifs", style = T.nano, color = skin.ink, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                            }
                                        }
                                        Surface(
                                            onClick = { st.updateDruleConfig { it.copy(privacyNoticeSeenV130 = true) } },
                                            shape = RoundedCornerShape(99.dp),
                                            color = skin.btn
                                        ) {
                                            Txt(if (zh) "知道了" else "Got it", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (displayItems.isEmpty() && !isCurRunning) {
                        item("drule_empty_atelier") {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Txt(
                                    value = if (inSideChat) {
                                        if (zh) "独立旁聊，和主 ${cfg.assistantName} 共享全部能力、记忆与权限。"
                                        else "Focused thread sharing the same tools, memory, and permissions as ${cfg.assistantName}."
                                    } else {
                                        if (zh) "直接发消息聊聊，或点上方形象打开工作台。" else "Say hello below, or tap the companion above."
                                    },
                                    style = T.micro,
                                    color = skin.sub
                                )
                            }
                        }
                    }
                    items(displayItems, key = { it.id }) { item ->
                        if (item.role == "user") {
                            Column(Modifier.fillMaxWidth().staggeredEntrance(0), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (item.attachments.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                        item.attachments.forEach { att ->
                                            Surface(onClick = { st.openMiniBrowser(att, att.substringAfterLast('/')) }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                                                Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Icon(Lu.FileText, contentDescription = null, tint = skin.ink, modifier = Modifier.size(12.dp))
                                                    Txt(att.substringAfterLast('/').take(22), style = T.nano, color = skin.ink)
                                                }
                                            }
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 285.dp)
                                        .shadow(if (skin.dark) 3.dp else 2.dp, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp), ambientColor = skin.shadowTint, spotColor = skin.shadowTint)
                                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp))
                                        .background(skin.userBubble)
                                        .padding(horizontal = 15.dp, vertical = 11.dp)
                                ) {
                                    Txt(item.leadText, style = T.body.copy(fontSize = 13.sp), color = skin.userInk)
                                }
                            }
                        } else {
                            val rawLead = remember(item.leadText) { DruleCardCodec.stripPartialCardFence(item.leadText).trim() }
                            val safeLead = remember(rawLead, zh) {
                                val rx = Regex("""^\[add_routine\]\s*->\s*OK:\s*added routine\s*'([^']*)'\s*\(([^)]*)\)$""", RegexOption.IGNORE_CASE)
                                val m = rx.matchEntire(rawLead)
                                when {
                                    m != null && zh -> "记下啦，「${m.groupValues[1]}」会在 ${m.groupValues[2]} 准时提醒你～"
                                    m != null -> "Got it — scheduled \"${m.groupValues[1]}\" for ${m.groupValues[2]}."
                                    Regex("""^\[[a-z_]+\]\s*->""", RegexOption.IGNORE_CASE).containsMatchIn(rawLead) ->
                                        if (zh) "已经帮你处理好了～" else "All set!"
                                    else -> rawLead
                                }
                            }
                            Column(Modifier.staggeredEntrance(1), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (safeLead.isNotBlank()) {
                                    val bubbleShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                                    Surface(
                                        modifier = Modifier
                                            .widthIn(max = 344.dp)
                                            .shadow(if (skin.dark) 4.dp else 2.dp, bubbleShape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
                                        shape = bubbleShape,
                                        color = skin.surfaceSolid.copy(alpha = if (skin.dark) 0.96f else 0.98f),
                                        border = BorderStroke(0.8.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                    ) {
                                        Box(Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                                            MarkdownBody(
                                                text = safeLead,
                                                stylePreset = st.replyStylePreset,
                                                onCopied = { st.showToast(if (zh) "已复制" else "Copied") },
                                                onOpenUrl = { url -> st.openMiniBrowser(url, workspaceId = st.activeWorkspace.id) },
                                                onOpenCodePreview = { lang, code ->
                                                    val ext = if (lang == "svg") "svg" else "html"
                                                    val previewFile = ".dra_preview/drule_${System.currentTimeMillis() % 10000}.$ext"
                                                    scope.launch(Dispatchers.IO) {
                                                        val content = when (lang) {
                                                            "mermaid" -> buildOfflineMermaidPreviewHtml(code, skin.dark)
                                                            "chart", "echarts", "plot" -> buildOfflineChartPreviewHtml(code, skin.dark, zh)
                                                            else -> code
                                                        }
                                                        st.app.workspaces.nodeFor(previewFile)?.put(content, append = false)
                                                        withContext(Dispatchers.Main) { st.openMiniBrowser(previewFile, if (zh) "预览.$ext" else "Preview.$ext") }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                                item.cards.forEach { card ->
                                    when (card) {
                                        is DruleCard.CustomViewCard -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            DruleCustomViewCard(
                                                card = card,
                                                zh = zh,
                                                onOpenFull = { expandedCard = card }
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Surface(onClick = { st.pinCardAsSavedBoard(card.title, card.kind, card.code) }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                                                    Txt(if (zh) "保存为看板" else "Save board", style = T.nano, color = skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                                }
                                                if (!inSideChat) {
                                                    Surface(
                                                        onClick = {
                                                            val created = st.getOrCreateSideChat("board", card.id, card.title.ifBlank { if (zh) "卡片" else "Card" })
                                                            if (created.messages.isEmpty() && safeLead.isNotBlank()) pendingSideQuotes[created.id] = safeLead.take(400)
                                                            st.activeDruleSideChatId = created.id
                                                        },
                                                        shape = RoundedCornerShape(99.dp),
                                                        color = skin.glassInset
                                                    ) {
                                                        Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                            Icon(Lu.SideChat, contentDescription = null, tint = skin.sub, modifier = Modifier.size(11.dp))
                                                            Txt(if (zh) "支线对话" else "Side chat", style = T.nano, color = skin.sub)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        is DruleCard.SparklineCard -> DruleSparklineCard(
                                            card = card,
                                            onPrimary = { if (card.primaryUrl.isNotBlank()) st.openExternalUrl(card.primaryUrl) }
                                        )
                                        is DruleCard.CalendarRibbonCard -> if (!card.dismissed) {
                                            DruleCalendarRibbon(card = card, onDismiss = { st.dismissDruleCalendarRibbon(item.id, card.id) })
                                        }
                                        is DruleCard.TodoListCard -> DruleTodoChecklistCard(card = card, onToggle = { tid -> st.toggleDruleTodo(item.id, card.id, tid) })
                                        is DruleCard.DigestCard -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            DruleDigestCard(
                                                card = card,
                                                zh = zh,
                                                onOpenUrl = if (card.sourceUrl.isNotBlank()) { u -> st.openExternalUrl(u) } else null
                                            )
                                            if (!inSideChat) {
                                                Surface(
                                                    onClick = {
                                                        val created = st.getOrCreateSideChat("card", card.id, card.sourceTitle.ifBlank { if (zh) "摘要" else "Digest" })
                                                        if (created.messages.isEmpty()) pendingSideQuotes[created.id] = "${card.sourceTitle}\n${card.summary}".take(400)
                                                        st.activeDruleSideChatId = created.id
                                                    },
                                                    shape = RoundedCornerShape(99.dp),
                                                    color = skin.glassInset
                                                ) {
                                                    Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Icon(Lu.SideChat, contentDescription = null, tint = skin.sub, modifier = Modifier.size(11.dp))
                                                        Txt(if (zh) "支线对话" else "Side chat", style = T.nano, color = skin.sub)
                                                    }
                                                }
                                            }
                                        }
                                        is DruleCard.NotifSummaryCard -> DruleNotifSummaryCard(card = card, zh = zh)
                                        is DruleCard.DataTableCard -> DruleDataTableCard(card = card)
                                        is DruleCard.SentinelGateCard -> DruleSentinelCard(
                                            card = card,
                                            zh = zh,
                                            onDeny = { st.resolveDruleSentinel(card.id, false) },
                                            onAllowOnce = { st.resolveDruleSentinel(card.id, true) }
                                        )
                                        is DruleCard.ChoiceCard -> DruleChoiceCard(
                                            card = card,
                                            onSelect = { opt -> st.selectDruleChoice(item.id, card.id, opt) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isCurRunning) {
                        item("drule_live_stream") {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val cleanStream = remember(curStreamText) { DruleCardCodec.stripPartialCardFence(curStreamText) }
                                if (cleanStream.isBlank()) {
                                    DrulePlayfulThinkingBubble(mood = liveMood, seed = statusTick + displayItems.size, zh = zh)
                                } else {
                                    val bubbleShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                                    Surface(
                                        modifier = Modifier
                                            .widthIn(max = 344.dp)
                                            .shadow(if (skin.dark) 4.dp else 2.dp, bubbleShape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
                                        shape = bubbleShape,
                                        color = skin.surfaceSolid.copy(alpha = if (skin.dark) 0.96f else 0.98f),
                                        border = BorderStroke(0.8.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                    ) {
                                        Box(Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Box(Modifier.weight(1f, fill = false)) { MarkdownBody(cleanStream) }
                                                DraStreamingCursor()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item("drule_bottom_anchor") {
                        Spacer(Modifier.height(2.dp))
                    }
                }

                // Soft frosted top gradient scrim behind floating HD 3D Lantern-Bot & pill
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(176.dp)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to skin.paper,
                                    0.72f to skin.paper,
                                    0.88f to skin.paper.copy(alpha = 0.76f),
                                    1.0f to Color.Transparent
                                )
                            )
                        )
                )

                // Symmetric floating header: Menu (left) | dead-center HD live 3D Companion + Pill | SideChat + Settings (right)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .height(148.dp)
                ) {
                    Surface(
                        onClick = {
                            if (inSideChat) st.activeDruleSideChatId = null
                            else st.drawerOpen = true
                        },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 8.dp)
                            .size(40.dp)
                            .pressDetent(targetScale = 0.92f)
                            .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(14.dp), ambientColor = skin.shadowTint),
                        shape = RoundedCornerShape(14.dp),
                        color = skin.surfaceSolid.copy(alpha = 0.94f),
                        border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (inSideChat) Lu.ArrowLeft else Lu.Menu,
                                contentDescription = if (inSideChat) (if (zh) "返回" else "Back") else (if (zh) "菜单" else "Menu"),
                                tint = skin.ink,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Always-on HD live 3D WebGL stage, mathematically dead-center
                    Box(
                        modifier = Modifier.align(Alignment.TopCenter).height(148.dp),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        DraBot3DWebStage(
                            mood = liveMood,
                            size = 122.dp,
                            mode = "hero",
                            active = !st.showDruleControlCenter && !st.showDruleFullStage && !showSideChatsSheet,
                            customMascotDir = cfg.customMascotDir,
                            customPhotoPath = cfg.avatarPath,
                            onTap = { st.showDruleFullStage = true },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                        // Overlapping frosted pill badge (tap opens Control Center)
                        Surface(
                            onClick = {
                                notifGranted = DruleNotificationListenerService.isAccessGranted(ctx)
                                health = DruleProactiveScheduler.probeHealth(ctx)
                                ccTabIdx = if (pendingSentinelCount > 0) 1 else 0
                                st.showDruleControlCenter = true
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .pressDetent(targetScale = 0.95f)
                                .shadow(if (skin.dark) 10.dp else 6.dp, RoundedCornerShape(99.dp), ambientColor = skin.shadowTint),
                            shape = RoundedCornerShape(99.dp),
                            color = skin.surfaceSolid.copy(alpha = 0.94f),
                            border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Txt(
                                    value = activeSideChat?.title ?: cfg.assistantName,
                                    style = T.microBold.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = if (inSideChat) Modifier.widthIn(max = 112.dp) else Modifier
                                )
                                if (!inSideChat) BetaTag()
                                Box(
                                    Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                !inSideChat && pendingSentinelCount > 0 -> skin.warn
                                                isCurRunning -> skin.ok
                                                else -> skin.faint
                                            }
                                        )
                                )
                                AnimatedContent(
                                    targetState = statusText,
                                    transitionSpec = { fadeIn(tween(180, delayMillis = 90)) togetherWith fadeOut(tween(80)) },
                                    label = "drule_pill_status"
                                ) { stLabel ->
                                    Txt(
                                        value = stLabel,
                                        style = T.nano.copy(fontWeight = FontWeight.Medium),
                                        color = skin.sub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 120.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Sleek compact top-right pair: Side-Chats + Settings (main) OR Post + Pin (in Side Chat)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val uiCtx = LocalContext.current
                        val sideSeenPrefs = remember(uiCtx) { uiCtx.getSharedPreferences("dra_ui_prefs", android.content.Context.MODE_PRIVATE) }
                        var lastSeenSideChatsAt by remember { mutableLongStateOf(sideSeenPrefs.getLong("drule_side_chats_seen_at", 0L)) }
                        val latestSideChatAt = remember(sortedSideChats) {
                            sortedSideChats.maxOfOrNull { sc ->
                                sc.messages.lastOrNull { it.role == "drule" }?.ts ?: 0L
                            } ?: 0L
                        }
                        val hasUnreadSideChat = latestSideChatAt > lastSeenSideChatsAt && !showSideChatsSheet && !inSideChat
                        fun markSideChatsSeen() {
                            val ts = maxOf(System.currentTimeMillis(), latestSideChatAt)
                            lastSeenSideChatsAt = ts
                            sideSeenPrefs.edit().putLong("drule_side_chats_seen_at", ts).apply()
                        }
                        LaunchedEffect(showSideChatsSheet, inSideChat, latestSideChatAt) {
                            if ((showSideChatsSheet || inSideChat) && latestSideChatAt > lastSeenSideChatsAt) {
                                markSideChatsSeen()
                            }
                        }
                        val curSc = activeSideChat
                        if (curSc != null) {
                            if (curSc.messages.any { it.role == "drule" }) {
                                Surface(
                                    onClick = { st.postDruleSideChatSummaryToMain(curSc.id) },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .pressDetent(targetScale = 0.92f)
                                        .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(13.dp), ambientColor = skin.shadowTint),
                                    shape = RoundedCornerShape(13.dp),
                                    color = skin.surfaceSolid.copy(alpha = 0.94f),
                                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Lu.ExportBundle,
                                            contentDescription = if (zh) "发回主线" else "Post summary",
                                            tint = skin.ink,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            Surface(
                                onClick = { st.togglePinDruleSideChat(curSc.id) },
                                modifier = Modifier
                                    .size(38.dp)
                                    .pressDetent(targetScale = 0.92f)
                                    .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(13.dp), ambientColor = skin.shadowTint),
                                shape = RoundedCornerShape(13.dp),
                                color = if (curSc.pinned) skin.btn else skin.surfaceSolid.copy(alpha = 0.94f),
                                border = BorderStroke(0.9.dp, if (curSc.pinned) Brush.verticalGradient(listOf(skin.btn, skin.btn)) else Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Lu.Pin,
                                        contentDescription = if (curSc.pinned) (if (zh) "取消置顶" else "Unpin") else (if (zh) "置顶" else "Pin"),
                                        tint = if (curSc.pinned) skin.on else skin.ink,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else {
                            Box {
                                Surface(
                                    onClick = {
                                        markSideChatsSeen()
                                        showSideChatsSheet = true
                                    },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .pressDetent(targetScale = 0.92f)
                                        .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(13.dp), ambientColor = skin.shadowTint),
                                    shape = RoundedCornerShape(13.dp),
                                    color = skin.surfaceSolid.copy(alpha = 0.94f),
                                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Lu.SideChat,
                                            contentDescription = if (zh) "支线对话" else "Side chats",
                                            tint = skin.ink,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                                if (hasUnreadSideChat) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 6.dp, end = 6.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(skin.ink)
                                    )
                                }
                            }
                            Surface(
                                onClick = { st.navigate(Route.Settings) },
                                modifier = Modifier
                                    .size(38.dp)
                                    .pressDetent(targetScale = 0.92f)
                                    .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(13.dp), ambientColor = skin.shadowTint),
                                shape = RoundedCornerShape(13.dp),
                                color = skin.surfaceSolid.copy(alpha = 0.94f),
                                border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Lu.Settings, contentDescription = if (zh) "设置" else "Settings", tint = skin.ink, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }

                ScrollToBottomPill(
                    visible = showScrollToBottom,
                    label = if (zh) "回到底部" else "Latest",
                    onClick = jumpToBottom,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 10.dp)
                )
            }

            // Clean bottom area: pending attachments (if any) + InputDock + 18.dp breathing margin
            if (pendingAttaches.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pendingAttaches.forEach { att ->
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(skin.glassInset).padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Lu.FileText, contentDescription = null, tint = skin.ink, modifier = Modifier.size(12.dp))
                            Txt(att.substringAfterLast('/').take(20), style = T.nano, color = skin.ink)
                            Icon(
                                Lu.X,
                                contentDescription = if (zh) "移除附件" else "Remove attachment",
                                tint = skin.faint,
                                modifier = Modifier.size(12.dp).clickable { st.removePendingAttachment(att, curAttachTarget) }
                            )
                        }
                    }
                }
            }

            InputDock(
                text = input,
                onTextChange = {
                    input = it
                    inputCursor = it.length
                    draftsByThread[activeThreadKey] = it
                },
                placeholder = if (inSideChat) {
                    if (zh) "在「${activeSideChat?.title.orEmpty().take(12)}」中对 ${cfg.assistantName} 说…" else "Message ${cfg.assistantName} in this side chat…"
                } else {
                    if (zh) "对 ${cfg.assistantName} 说：改名、抓通知、改文件、定任务…" else "Tell ${cfg.assistantName} to rename, fetch, edit, schedule…"
                },
                running = isCurRunning && input.isBlank() && pendingAttaches.isEmpty(),
                attachCount = pendingAttaches.size,
                selectionIndex = inputCursor,
                onCursorChange = { inputCursor = it },
                onAttach = {
                    st.activeAttachmentTargetId = curAttachTarget
                    st.showAttachmentSheet = true
                },
                onSendOrStop = {
                    val sc = activeSideChat
                    if (isCurRunning && input.isBlank() && pendingAttaches.isEmpty()) {
                        if (sc != null) st.stopDruleSideChat(sc.id) else st.stopDruleStream()
                    } else if (input.isNotBlank() || pendingAttaches.isNotEmpty()) {
                        val txt = input
                        if (sc != null) {
                            val quote = pendingSideQuotes.remove(sc.id).orEmpty()
                            st.sendDruleSideChatMessage(
                                chatId = sc.id,
                                text = txt,
                                quotePrefix = quote,
                                attachTargetId = curAttachTarget
                            )
                            input = ""; inputCursor = 0
                            draftsByThread.remove(activeThreadKey)
                            sendTrigger++
                        } else if (st.sendDruleChatMessage(txt)) {
                            input = ""; inputCursor = 0
                            draftsByThread.remove(activeThreadKey)
                            sendTrigger++
                        }
                    }
                }
            )
            Spacer(Modifier.height(18.dp))
        }

        // Full-screen Muse-inspired Control Center (5-icon floating capsule bar)
        DruleControlCenterOverlay(
            visible = st.showDruleControlCenter,
            st = st,
            zh = zh,
            notifGranted = notifGranted,
            health = health,
            onPickAvatar = onPickAvatar,
            onAddMemory = { showAddMemory = true },
            onImportMemory = { showImportMemory = true },
            onAddWatcher = { showAddWatcher = true },
            onOpenNotifAccess = { runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            onDismiss = { st.showDruleControlCenter = false },
            initialTab = ccTabIdx,
            subModalOpen = showAnySubSheet
        )

        // Standalone Side-Chats drawer sheet (Porcelain & Obsidian cohesive polish)
        DraSpringSheet(
            visible = showSideChatsSheet,
            onDismiss = { showSideChatsSheet = false },
            title = if (zh) "支线对话" else "Side chats"
        ) {
            Txt(
                value = if (zh) "独立小话题共享人设与记忆，不打扰主动态流。" else "Focused threads share identity and memory without cluttering the main feed.",
                style = T.micro,
                color = skin.sub
            )
            // Sleek full-pill rounded composer matching main InputDock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(99.dp))
                    .background(skin.glassInset)
                    .border(0.6.dp, skin.hair, RoundedCornerShape(99.dp))
                    .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (newSideChatDraft.isEmpty()) {
                        Txt(
                            value = if (zh) "输入新支线标题…" else "New side chat title…",
                            style = T.cap,
                            color = skin.faint
                        )
                    }
                    BasicTextField(
                        value = newSideChatDraft,
                        onValueChange = { newSideChatDraft = it },
                        textStyle = T.cap.copy(color = skin.ink),
                        cursorBrush = SolidColor(skin.ink),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Surface(
                    onClick = {
                        val created = st.createDruleSideChat(newSideChatDraft.trim())
                        newSideChatDraft = ""
                        showSideChatsSheet = false
                        st.activeDruleSideChatId = created.id
                    },
                    modifier = Modifier.size(36.dp).pressDetent(targetScale = 0.92f),
                    shape = CircleShape,
                    color = skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Lu.Plus, contentDescription = if (zh) "新建支线" else "New side chat", tint = skin.on, modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (sortedSideChats.isEmpty()) {
                val quickTopics = if (zh) listOf("账单复盘", "代码排查", "随便聊聊") else listOf("Bill review", "Debug notes", "Quick chat")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(skin.glassInset)
                        .padding(horizontal = 18.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(skin.surfaceSolid),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.SideChat, contentDescription = null, tint = skin.sub, modifier = Modifier.size(21.dp))
                    }
                    Txt(if (zh) "还没有支线对话" else "No side chats yet", style = T.capBold, color = skin.ink)
                    Txt(
                        value = if (zh) "适合把账单、代码排查或某张卡片单独拉出来聊。" else "Keep bills, debugging, or card follow-ups in clean isolated threads.",
                        style = T.nano,
                        color = skin.sub
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)
                    ) {
                        quickTopics.forEach { topic ->
                            Surface(
                                onClick = {
                                    val created = st.createDruleSideChat(topic)
                                    showSideChatsSheet = false
                                    st.activeDruleSideChatId = created.id
                                },
                                shape = RoundedCornerShape(99.dp),
                                color = skin.surfaceSolid,
                                border = BorderStroke(0.6.dp, skin.hair)
                            ) {
                                Txt(
                                    value = topic,
                                    style = T.nano.copy(fontWeight = FontWeight.Medium),
                                    color = skin.ink,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(skin.glassInset)
                ) {
                    sortedSideChats.forEachIndexed { idx, sc ->
                        if (idx > 0) Box(Modifier.fillMaxWidth().padding(start = 62.dp, end = 14.dp).height(0.5.dp).background(skin.hair))
                        DraAnimatedRowEnter(index = idx.coerceAtMost(8)) {
                            val kindBadge = when (sc.targetKind) {
                                "board" -> if (zh) "看板" else "Board"
                                "card" -> if (zh) "卡片" else "Card"
                                "tracker" -> if (zh) "追踪" else "Tracker"
                                else -> if (zh) "独立" else "Thread"
                            }
                            val lastPreview = sc.messages.lastOrNull()?.text?.replace('\n', ' ')?.take(56)
                                ?: (if (zh) "暂无消息，点此开始对话" else "No messages yet — tap to start")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSideChatsSheet = false
                                        st.activeDruleSideChatId = sc.id
                                    }
                                    .padding(horizontal = 13.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                Box(Modifier.size(38.dp).clip(CircleShape).background(skin.surfaceSolid), contentAlignment = Alignment.Center) {
                                    Icon(Lu.SideChat, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Txt(sc.title, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                        Box(Modifier.clip(RoundedCornerShape(99.dp)).background(skin.surfaceSolid).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                            Txt(kindBadge, style = T.nano.copy(fontSize = 10.sp), color = skin.sub)
                                        }
                                        if (sc.pinned) {
                                            Box(Modifier.clip(RoundedCornerShape(99.dp)).background(skin.btn.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                                Txt(if (zh) "置顶" else "Pin", style = T.nano.copy(fontSize = 10.sp), color = skin.ink)
                                            }
                                        }
                                    }
                                    Txt(lastPreview, style = T.nano, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(
                                    onClick = { st.togglePinDruleSideChat(sc.id) },
                                    shape = RoundedCornerShape(99.dp),
                                    color = if (sc.pinned) skin.btn else skin.surfaceSolid
                                ) {
                                    Txt(if (sc.pinned) (if (zh) "取消" else "Unpin") else (if (zh) "置顶" else "Pin"), style = T.nano, color = if (sc.pinned) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                }
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).clickable { st.deleteDruleSideChat(sc.id) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Lu.Trash2, contentDescription = if (zh) "删除支线" else "Delete side chat", tint = skin.faint, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Animated Permission Shield tier picker (calm grouped surface, zero thick borders)
        DraSpringSheet(
            visible = showTierSheet,
            onDismiss = { showTierSheet = false },
            title = if (zh) "${cfg.assistantName} 执行权限" else "Execution tier"
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(skin.glassInset)
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SandboxMode.entries.forEachIndexed { idx, mode ->
                    val sel = curTier == mode
                    val tierIcon = when (mode) {
                        SandboxMode.READ_ONLY -> Lu.TierReadOnly
                        SandboxMode.WORKSPACE_WRITE -> Lu.TierWorkspace
                        SandboxMode.FULL_ACCESS -> Lu.TierFullAccess
                    }
                    val desc = when (mode) {
                        SandboxMode.READ_ONLY -> if (zh) "查询与读取直接放行；写入与删除须确认" else "Reads freely; writes and deletes require approval"
                        SandboxMode.WORKSPACE_WRITE -> if (zh) "可修改工作区；删除仍须确认" else "Edits workspace; deletes still confirm"
                        SandboxMode.FULL_ACCESS -> if (zh) "授权范围内直接执行（删除仍须确认）" else "Full scope (deletes still confirm)"
                    }
                    if (idx > 0 && !sel && SandboxMode.entries[idx - 1] != curTier) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(0.5.dp).background(skin.hair))
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(if (sel) skin.activeRow else Color.Transparent)
                            .clickable {
                                if (mode == SandboxMode.FULL_ACCESS && curTier != SandboxMode.FULL_ACCESS) {
                                    showTierSheet = false
                                    confirmFullAccess = true
                                } else {
                                    st.setDruleSandboxMode(mode)
                                    showTierSheet = false
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(if (sel) skin.glassInset else skin.surfaceSolid), contentAlignment = Alignment.Center) {
                            Icon(tierIcon, contentDescription = null, tint = if (mode == SandboxMode.FULL_ACCESS) skin.warn else skin.ink, modifier = Modifier.size(17.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Txt(if (zh) mode.labelZh else mode.labelEn, style = T.capBold, color = skin.ink)
                            Txt(desc, style = T.nano, color = skin.sub)
                        }
                        if (sel) Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Animated Full Access confirmation dialog (replaces jarring hard-cut AlertDialog)
        DraSpringDialog(visible = confirmFullAccess, onDismiss = { confirmFullAccess = false }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(skin.warn.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(Lu.TierFullAccess, contentDescription = null, tint = skin.warn, modifier = Modifier.size(18.dp))
                }
                Txt(if (zh) "开启完全访问？" else "Enable full access?", style = T.h2, color = skin.ink)
            }
            Txt(
                value = if (zh) "开启后，助理可在授权范围内直接执行命令与修改文件；不可逆删除与群聊转发仍会弹出确认卡片。" else "The assistant can execute commands and edit files within granted scope. Irreversible deletes and group forwards still require confirmation.",
                style = T.micro,
                color = skin.sub
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = { confirmFullAccess = false },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = skin.glassInset
                ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) } }
                Surface(
                    onClick = { confirmFullAccess = false; st.setDruleSandboxMode(SandboxMode.FULL_ACCESS) },
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = skin.warn
                ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "确认开启" else "Enable", style = T.microBold, color = if (skin.dark) skin.paper else Color.White) } }
            }
        }

        // Animated Add Watcher / Add Memory / Import Memory sheets
        DruleAddWatcherSheet(visible = showAddWatcher, st = st, zh = zh, onDismiss = { showAddWatcher = false })
        DruleAddMemorySheet(visible = showAddMemory, st = st, zh = zh, onDismiss = { showAddMemory = false })
        DruleImportMemorySheet(visible = showImportMemory, st = st, zh = zh, onDismiss = { showImportMemory = false })

        // Animated sandboxed full-screen viewer for `drule-view` cards
        AnimatedVisibility(
            visible = expandedCard != null && lastExpandedCard != null,
            enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 6 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 5 }
        ) {
            val card = expandedCard ?: lastExpandedCard ?: return@AnimatedVisibility
            Box(Modifier.fillMaxSize().background(skin.paper).statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Txt(card.title.ifBlank { if (zh) "可视化视图" else "Card view" }, style = T.h2, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Surface(onClick = { expandedCard = null }, shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                            Icon(Lu.X, contentDescription = if (zh) "关闭" else "Close", tint = skin.ink, modifier = Modifier.padding(8.dp).size(18.dp))
                        }
                    }
                    val safeHtml = remember(card.code, card.kind, skin.dark) {
                        val bg = if (skin.dark) "#141820" else "#FFFFFF"
                        val fg = if (skin.dark) "#EEF2F7" else "#11151B"
                        val csp = if (card.kind == "svg") {
                            """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:;">"""
                        } else {
                            """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:;">"""
                        }
                        val body = if (card.kind == "svg") {
                            card.code.replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
                                .replace(Regex("""\bon\w+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""", RegexOption.IGNORE_CASE), "")
                        } else card.code
                        """<!doctype html><html><head><meta charset="utf-8">$csp<meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body{margin:0;padding:16px;background:$bg;color:$fg;font-family:-apple-system,sans-serif;}svg{max-width:100%;height:auto;}</style></head><body>$body</body></html>"""
                    }
                    androidx.compose.ui.viewinterop.AndroidView(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        factory = { c ->
                            android.webkit.WebView(c).apply {
                                settings.javaScriptEnabled = card.kind != "svg"
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.allowFileAccessFromFileURLs = false
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                                webViewClient = object : android.webkit.WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): Boolean = true
                                    override fun shouldInterceptRequest(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? =
                                        android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                                    override fun onRenderProcessGone(view: android.webkit.WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
                                }
                                loadDataWithBaseURL(null, safeHtml, "text/html", "utf-8", null)
                            }
                        },
                        onRelease = { wv -> runCatching { wv.stopLoading(); wv.loadUrl("about:blank"); wv.destroy() } }
                    )
                }
            }
        }
    }
}

/** 4-step Muse-style Drule Onboarding Wizard shown on first open. */
@Composable
private fun DruleOnboardingWizard(
    st: AppState,
    zh: Boolean,
    notifGranted: Boolean,
    health: DruleDeliveryHealth,
    onRefreshPerms: () -> Unit
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var pickedBackend by remember { mutableStateOf(st.resolveDruleBackendTarget().first.ifBlank { "drawork" }) }
    var assistantName by remember { mutableStateOf(st.druleState.config.assistantName.ifBlank { "Drule" }) }
    var callName by remember { mutableStateOf(st.druleState.config.userCallName) }
    var tone by remember { mutableStateOf(st.druleState.config.toneStyle) }
    val morningHm = remember { 8 to 30 }
    var notifSumHm by remember { mutableStateOf(21 to 0) }
    var firstGoal by remember { mutableStateOf("") }
    var optInNotifs by remember { mutableStateOf(false) }
    var optInSummary by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt("${step + 1} / 4", style = T.microBold.copy(fontFeatureSettings = "tnum"), color = skin.sub)
            Txt(if (zh) "跳过" else "Skip", style = T.microBold, color = skin.sub, modifier = Modifier.clickable {
                st.completeDruleOnboarding(assistantName, callName, tone, pickedBackend, "", morningHm.first, morningHm.second, notifSumHm.first, notifSumHm.second, firstGoal, enableNotifications = false, enableSummary = false)
            }.padding(10.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { i ->
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(99.dp)).background(if (i <= step) skin.ink else skin.glassInset))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (step) {
                0 -> {
                    Spacer(Modifier.height(10.dp))
                    Txt(if (zh) "认识你的全能助理\n${assistantName.ifBlank { "Drule" }}" else "Meet ${assistantName.ifBlank { "Drule" }}", style = T.display, color = skin.ink)
                    Txt(if (zh) "随时改名换形象、抓取通知、读写工作区文件、联网查数据、建定时例程，并保持跨后端一致记忆。" else "Custom name and avatar, live notification pulls, workspace edits, routines, and shared memory across backends.", style = T.body, color = skin.sub)
                    listOf(
                        (if (zh) "全量抓通知与定时分类汇总" else "Live notification pulls & digest") to (if (zh) "无需白名单，当前通知栏也能一键抓取" else "No whitelist, pulls active shade live"),
                        (if (zh) "真实工具执行与动态时间线" else "Real tools & activity timeline") to (if (zh) "读写文件直接出卡片，每一步实时可追溯" else "Structured cards with full traceability"),
                        (if (zh) "自定义名字、形象与定时例程" else "Custom name, avatar & routines") to (if (zh) "聊天一句话就能改名和设每天的任务" else "Rename or schedule in one sentence")
                    ).forEach { (t, d) ->
                        DraGlassCard(radius = 18.dp) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Txt(t, style = T.capBold, color = skin.ink)
                                Txt(d, style = T.micro, color = skin.sub)
                            }
                        }
                    }
                }
                1 -> {
                    Txt(if (zh) "选择默认推理通道" else "Pick default model backend", style = T.title, color = skin.ink)
                    listOf("drawork", "dsh", "codex", "agy").forEach { bid ->
                        val ready = if (bid == "drawork") st.activeByokProvider() != null else (st.backendStates[OfficialBackendId.fromWireId(bid)]?.signedIn == true)
                        val sel = pickedBackend == bid
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(if (sel) skin.activeRow else skin.glassInset).clickable { pickedBackend = bid }.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GroupMemberLogo(bid, size = 24.dp)
                            Column(Modifier.weight(1f)) {
                                Txt(GroupMemberSlot(bid).displayName(zh), style = T.capBold, color = skin.ink)
                                Txt(st.backendQuotaLabel(bid, zh), style = T.nano, color = if (ready) skin.sub else skin.faint)
                            }
                            if (sel) Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(17.dp))
                        }
                    }
                }
                2 -> {
                    Txt(if (zh) "权限与隐私（默认关闭）" else "Permissions & privacy (OFF by default)", style = T.title, color = skin.ink)
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(skin.glassInset).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { optInNotifs = !optInNotifs; if (!optInNotifs) optInSummary = false },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Txt(if (zh) "启用通知收件箱读取（可选）" else "Opt in to notification inbox (optional)", style = T.capBold, color = skin.ink)
                                Txt(if (zh) "开启后本地过滤验证码与私密通知；仅汇总时脱敏上传" else "Filters OTPs locally; sends redacted text only on digest", style = T.nano, color = skin.sub)
                            }
                            DraSoftSwitch(checked = optInNotifs, onCheckedChange = { optInNotifs = it; if (!it) optInSummary = false })
                        }
                        if (optInNotifs) {
                            Row(
                                Modifier.fillMaxWidth().clickable { optInSummary = !optInSummary },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Txt(if (zh) "启用每日通知分类汇总" else "Enable daily digest", style = T.cap, color = skin.ink, modifier = Modifier.weight(1f))
                                DraSoftSwitch(checked = optInSummary, onCheckedChange = { optInSummary = it })
                            }
                        }
                        DeliveryHealthRow(if (zh) "系统通知读取权限" else "Notification listener", notifGranted, if (zh) "已授权" else "OK", if (zh) "去开启" else "Allow") { runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                        DeliveryHealthRow(if (zh) "通知弹窗与灵动岛" else "Post notifications", health.notifAllowed, if (zh) "已开启" else "OK", if (zh) "去开启" else "Allow") { DruleProactiveScheduler.openNotificationSettings(ctx) }
                        DeliveryHealthRow(if (zh) "系统日历冲突提醒" else "Calendar read", DruleCalendarReader.hasPermission(ctx), if (zh) "已授权" else "OK", if (zh) "去授权" else "Allow") { st.onRequestCalendarPerm?.invoke() }
                        DeliveryHealthRow(if (zh) "电池无限制（防杀后台）" else "Battery unrestricted", health.batteryUnrestricted, if (zh) "无限制" else "OK", if (zh) "去放行" else "Allow") { DruleProactiveScheduler.openBatteryOptimizationSettings(ctx) }
                        Row(Modifier.fillMaxWidth().clickable { DruleProactiveScheduler.openMiuiAutostartSettings(ctx) }, horizontalArrangement = Arrangement.SpaceBetween) {
                            Txt(if (zh) "系统自启动管理" else "ROM autostart", style = T.cap, color = skin.ink)
                            Txt(if (zh) "去检查 ›" else "Check ›", style = T.microBold, color = skin.sub)
                        }
                    }
                    Surface(onClick = onRefreshPerms, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Lu.RefreshCw, contentDescription = null, tint = skin.ink, modifier = Modifier.size(13.dp))
                            Txt(if (zh) "刷新权限状态" else "Refresh status", style = T.microBold, color = skin.ink)
                        }
                    }
                }
                3 -> {
                    Txt(if (zh) "名字、风格与汇总时间" else "Name, tone & digest time", style = T.title, color = skin.ink)
                    WarmInput(value = assistantName, onValueChange = { assistantName = it }, placeholder = if (zh) "助理名字" else "Assistant name")
                    WarmInput(value = callName, onValueChange = { callName = it }, placeholder = if (zh) "希望怎么称呼你（可选）" else "How to call you (optional)")
                    DraGlidingSegmentedBar(options = listOf("calm" to (if (zh) "克制沉稳" else "Calm"), "crisp" to (if (zh) "干练直接" else "Crisp"), "warm" to (if (zh) "温暖贴心" else "Warm")), selectedKey = tone, onSelect = { tone = it })
                    Txt(if (zh) "每日通知分类汇总时间" else "Daily notification digest", style = T.microBold, color = skin.sub)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(12 to 0, 18 to 0, 21 to 0, 22 to 30).forEach { (h, m) ->
                            val on = notifSumHm == (h to m)
                            Surface(onClick = { notifSumHm = h to m }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                                Txt(DruleSchedulePlanner.formatHm(h, m), style = T.microBold, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                            }
                        }
                    }
                    WarmInput(value = firstGoal, onValueChange = { firstGoal = it }, placeholder = if (zh) "近期目标（可选）" else "Optional goal")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) {
                Surface(onClick = { step-- }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(15.dp), color = skin.glassInset) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "上一步" else "Back", style = T.capBold, color = skin.ink) } }
            }
            Surface(onClick = {
                if (step < 3) step++
                else st.completeDruleOnboarding(assistantName, callName, tone, pickedBackend, "", morningHm.first, morningHm.second, notifSumHm.first, notifSumHm.second, firstGoal, enableNotifications = optInNotifs, enableSummary = optInSummary)
            }, modifier = Modifier.weight(2f).height(46.dp), shape = RoundedCornerShape(15.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (step < 3) (if (zh) "下一步" else "Next") else (if (zh) "开始使用 ${assistantName.ifBlank { "Drule" }}" else "Start"), style = T.capBold, color = skin.on) }
            }
        }
    }
}

@Composable
private fun DeliveryHealthRow(label: String, ok: Boolean, okText: String, fixText: String, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Txt(label, style = T.cap, color = skin.ink, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(if (ok) okText else fixText, style = T.microBold, color = if (ok) skin.sub else skin.warn)
            Icon(if (ok) Lu.Check else Lu.ChevronRight, contentDescription = null, tint = if (ok) skin.sub else skin.warn, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun DruleAddWatcherSheet(visible: Boolean, st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("price") }
    var threshold by remember { mutableStateOf("50") }
    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "新增本地盯防" else "New watcher") {
        DraGlidingSegmentedBar(options = listOf("price" to (if (zh) "价格" else "Price"), "web" to (if (zh) "网页" else "Web"), "rss" to "RSS"), selectedKey = kind, onSelect = { kind = it })
        WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "名称" else "Title")
        WarmInput(value = url, onValueChange = { url = it }, placeholder = "https://...")
        if (kind == "price") WarmInput(value = threshold, onValueChange = { threshold = it }, placeholder = if (zh) "波动阈值（元）" else "Price threshold")
        Surface(
            onClick = {
                if (title.isNotBlank()) {
                    st.addOrUpdateDruleWatcher(DruleWatcher("dw_${System.currentTimeMillis().toString(36)}", title.trim(), kind, url.trim(), thresholdValue = threshold.toDoubleOrNull() ?: 0.0))
                    title = ""; url = ""
                    onDismiss()
                }
            },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(99.dp),
            color = skin.btn
        ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存盯防" else "Save watcher", style = T.capBold, color = skin.on) } }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DruleAddMemorySheet(visible: Boolean, st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("goal") }
    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "新增本地记忆" else "New memory") {
        DraGlidingSegmentedBar(options = listOf("goal" to (if (zh) "目标" else "Goal"), "preference" to (if (zh) "偏好" else "Pref"), "fact" to (if (zh) "事实" else "Fact")), selectedKey = kind, onSelect = { kind = it })
        WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "标题" else "Title")
        WarmInput(value = detail, onValueChange = { detail = it }, placeholder = if (zh) "详情" else "Details", singleLine = false)
        Surface(
            onClick = {
                if (title.isNotBlank()) {
                    st.addOrUpdateDruleMemory(DruleMemoryItem("dm_${System.currentTimeMillis().toString(36)}", kind, title.trim(), detail.trim()))
                    title = ""; detail = ""
                    onDismiss()
                }
            },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(99.dp),
            color = skin.btn
        ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.capBold, color = skin.on) } }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DruleImportMemorySheet(visible: Boolean, st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var raw by remember { mutableStateOf("") }
    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "批量导入记忆" else "Import memories") {
        WarmInput(value = raw, onValueChange = { raw = it }, placeholder = if (zh) "每行一条记忆…" else "One memory per line…", singleLine = false)
        Surface(
            onClick = {
                if (raw.isNotBlank()) {
                    st.importDruleMemories(raw)
                    raw = ""
                    onDismiss()
                }
            },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(99.dp),
            color = skin.btn
        ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "立即导入" else "Import", style = T.capBold, color = skin.on) } }
        Spacer(Modifier.height(12.dp))
    }
}
