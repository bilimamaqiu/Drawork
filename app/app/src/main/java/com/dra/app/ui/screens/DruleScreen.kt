package com.dra.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dra.app.harness.*
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drule Personal Assistant screen (v1.2 Muse-grade):
 * - Strictly centered TopBar (`Menu` | centered Avatar + editable Name + Status | `Control Center`) — ZERO off-center drift!
 * - Tapping centered Avatar/Name OR top-right button opens full-screen Muse Control Center (5-icon floating pill bar)
 * - Full real tool execution (rename self, pull shade notifications live, workspace edits w/ `TurnFileChangesCard`,
 *   web fetch, custom scheduled routines, live multi-backend quotas, Memory Vault, group delegation)
 * - Permission Shield pill + full-width `InputDock` (`+` attachments + generous bottom margin)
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
    var notifGranted by remember { mutableStateOf(DruleNotificationListenerService.isAccessGranted(ctx)) }
    var health by remember { mutableStateOf(DruleProactiveScheduler.probeHealth(ctx)) }
    var statusTick by remember { mutableIntStateOf(0) }
    var sendTrigger by remember { mutableIntStateOf(0) }
    val pendingAttaches = st.pendingAttachmentsFor(DRULE_ATTACH_TARGET)
    val curTier = remember(cfg.sandboxMode) { SandboxMode.fromRaw(cfg.sandboxMode) }
    val pendingSentinelCount = remember(ds.feed) {
        ds.feed.flatMap { it.cards }.filterIsInstance<DruleCard.SentinelGateCard>().count { it.status == "pending" }
    }

    var expandedCard by remember { mutableStateOf<DruleCard.CustomViewCard?>(null) }
    var ccTabIdx by remember { mutableIntStateOf(0) }
    var expandedReceiptId by remember { mutableStateOf<String?>(null) }
    var sideChatTarget by remember { mutableStateOf<List<String>?>(null) } // [kind, id, title, ctx]
    val showAnySubSheet = expandedCard != null || sideChatTarget != null || showImportMemory || showAddMemory || showAddWatcher || confirmFullAccess || showTierSheet
    // Close any active Drule modal/sheet/control center BEFORE Android Back escapes the route!
    BackHandler(enabled = showAnySubSheet || st.showDruleFullStage || st.showDruleControlCenter) {
        when {
            sideChatTarget != null -> sideChatTarget = null
            expandedCard != null -> expandedCard = null
            showImportMemory -> showImportMemory = false
            showAddMemory -> showAddMemory = false
            showAddWatcher -> showAddWatcher = false
            confirmFullAccess -> confirmFullAccess = false
            showTierSheet -> showTierSheet = false
            st.showDruleFullStage -> st.showDruleFullStage = false
            st.showDruleControlCenter -> st.showDruleControlCenter = false
        }
    }

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                notifGranted = DruleNotificationListenerService.isAccessGranted(ctx)
                health = DruleProactiveScheduler.probeHealth(ctx)
                if (notifGranted) st.pullDruleNotificationsNow(silent = true)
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
        // Silent background notification sync — ZERO toast spam, ZERO noisy log row!
        if (notifGranted) st.pullDruleNotificationsNow(silent = true)
        DruleProactiveScheduler.checkAndRunDueRoutinesAsync(ctx)
        val tick = if (st.druleRunning) 6000L else 30_000L
        while (true) {
            kotlinx.coroutines.delay(tick)
            statusTick++
            if (statusTick % 2 == 0) {
                DruleProactiveScheduler.checkAndRunDueRoutinesAsync(ctx)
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

    val liveStreamLen = st.druleStreamingText.length + st.druleStreamingReasoning.length
    val (showScrollToBottom, jumpToBottom) = rememberDraChatFollowState(
        listState = listState,
        sessionKey = "drule_main",
        followTrigger = Triple(ds.feed.size, st.druleRunning, liveStreamLen / 32),
        sendTrigger = sendTrigger
    )

    val liveMood = when {
        pendingSentinelCount > 0 -> "alert"
        st.druleRunning && st.druleLiveToolKind.isNotBlank() -> st.druleLiveToolKind
        st.druleRunning -> st.druleCurrentMood.ifBlank { "thinking" }
        else -> {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            if (h in 0..5 || h >= 23) "sleepy" else st.druleCurrentMood.ifBlank { "idle" }
        }
    }
    val statusText = when {
        pendingSentinelCount > 0 -> DrulePlayfulCopy.pickWorkingPhrase(zh, "sentinel", statusTick)
        st.druleRunning && st.druleLiveStepLabel.isNotBlank() -> st.druleLiveStepLabel
        st.druleRunning -> DrulePlayfulCopy.pickWorkingPhrase(zh, liveMood, statusTick)
        else -> DrulePlayfulCopy.pickIdlePhrase(zh, statusTick)
    }

    val anyAuthGroup = remember(st.sessions) { st.sessions.any { it.mode == "group" && it.groupState?.druleBridgeAuthorized == true } }
    val showV130PrivacyNotice = cfg.onboardingDone && !cfg.privacyNoticeSeenV130 && (cfg.sourceNotifEnabled || anyAuthGroup)

    Box(Modifier.fillMaxSize().statusBarsPadding().windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))) {
        Column(Modifier.fillMaxSize()) {
            // Feed spans behind centered floating 3D Lantern-Bot header with soft translucent top scrim (restored v1.2.0 layout)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 178.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                if (showV130PrivacyNotice) {
                    item("drule_privacy_migration_notice") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = skin.surfaceSolid,
                            border = BorderStroke(0.85.dp, skin.warn.copy(alpha = 0.45f))
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Txt(if (zh) "v1.3.0 隐私开关核对" else "v1.3.0 Privacy check", style = T.capBold, color = skin.ink)
                                Txt(
                                    value = buildString {
                                        if (cfg.sourceNotifEnabled) append(if (zh) "• 通知收件箱读取当前为「开启」\n" else "• Notification inbox read is currently ON\n")
                                        if (anyAuthGroup) append(if (zh) "• 存在已开启「跨应用隐私桥接」的群聊\n" else "• Some group chats have privacy bridge ON\n")
                                        append(if (zh) "新版本已修复静默开启问题；你可保留或一键关闭。" else "Silent opt-ins are now fixed; keep or turn off below.")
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

                if (ds.feed.isEmpty() && !st.druleRunning) {
                    item("drule_empty_atelier") {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Txt(
                                value = if (zh) "直接发消息聊聊，或点上方建议开始。" else "Say hello below, or tap an idea above.",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                    }
                }
                items(ds.feed, key = { it.id }) { item ->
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
                            // Humanize any legacy persisted `[tool] -> OK:` debug line cleanly.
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
                                Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    DraworkLanternBot3D(
                                        mood = liveMood,
                                        size = 28.dp,
                                        seed = item.id.hashCode(),
                                        customMascotDir = cfg.customMascotDir,
                                        customPhotoPath = cfg.avatarPath,
                                        showShadow = false,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .clickable { st.showDruleFullStage = true }
                                    )
                                    val bubbleShape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                                    Surface(
                                        modifier = Modifier.weight(1f, fill = false).widthIn(max = 320.dp),
                                        shape = bubbleShape,
                                        color = skin.surfaceSolid,
                                        border = BorderStroke(0.75.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                    ) {
                                        Box(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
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
                                                        withContext(Dispatchers.Main) { st.openMiniBrowser(previewFile, "Preview.$ext") }
                                                    }
                                                }
                                            )
                                        }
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
                                            Surface(onClick = { sideChatTarget = listOf("board", card.id, card.title.ifBlank { "Card" }, safeLead.take(400)) }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                                                Txt(if (zh) "支线对话" else "Side chat", style = T.nano, color = skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                            }
                                        }
                                    }
                                    is DruleCard.SparklineCard -> DruleSparklineCard(
                                        card = card,
                                        onPrimary = { if (card.primaryUrl.isNotBlank()) st.openExternalUrl(card.primaryUrl) },
                                        onSecondary = { st.delegateDruleCardToGroup(card.title, "${card.currentValue} (${card.deltaLabel}) · $safeLead") }
                                    )
                                    is DruleCard.CalendarRibbonCard -> if (!card.dismissed) {
                                        DruleCalendarRibbon(card = card, onDismiss = { st.dismissDruleCalendarRibbon(item.id, card.id) })
                                    }
                                    is DruleCard.TodoListCard -> DruleTodoChecklistCard(card = card, onToggle = { tid -> st.toggleDruleTodo(item.id, card.id, tid) })
                                    is DruleCard.DigestCard -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        DruleDigestCard(
                                            card = card,
                                            zh = zh,
                                            onOpenUrl = if (card.sourceUrl.isNotBlank()) { u -> st.openExternalUrl(u) } else null,
                                            onDelegateGroup = { st.delegateDruleCardToGroup(card.sourceTitle, card.summary) }
                                        )
                                        Surface(onClick = { sideChatTarget = listOf("card", card.id, card.sourceTitle.ifBlank { "Digest" }, "${card.sourceTitle}\n${card.summary}") }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                                            Txt(if (zh) "支线对话" else "Side chat", style = T.nano, color = skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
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
                                }
                            }
                            if (item.receipts.isNotEmpty()) {
                                Column(Modifier.padding(start = 36.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    item.receipts.forEach { rc ->
                                        val isExp = expandedReceiptId == rc.id
                                        Surface(
                                            onClick = { expandedReceiptId = if (isExp) null else rc.id },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (!rc.ok) skin.bad.copy(0.10f) else skin.glassInset,
                                            border = BorderStroke(0.6.dp, if (!rc.ok) skin.bad.copy(0.35f) else skin.hair)
                                        ) {
                                            Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Icon(
                                                        if (!rc.ok) Lu.CircleAlert else Lu.Check,
                                                        contentDescription = null,
                                                        tint = if (!rc.ok) skin.bad else skin.sub,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Txt(
                                                        value = when {
                                                            rc.undone -> if (zh) "已撤销：${rc.tool}" else "Undone: ${rc.tool}"
                                                            !rc.ok -> if (zh) "${rc.tool} 未生效：${rc.error.take(40)}" else "${rc.tool} failed: ${rc.error.take(40)}"
                                                            rc.before.isNotBlank() && rc.after.isNotBlank() -> "${rc.tool}: ${rc.before} → ${rc.after}"
                                                            else -> "${rc.tool}: ${rc.after.ifBlank { rc.target }.take(36)}"
                                                        },
                                                        style = T.nano,
                                                        color = if (!rc.ok) skin.bad else skin.sub,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (rc.ok && !rc.undone && rc.undoKind.isNotBlank()) {
                                                        Txt(
                                                            value = if (zh) "撤销" else "Undo",
                                                            style = T.nano.copy(fontWeight = FontWeight.Bold),
                                                            color = skin.ink,
                                                            modifier = Modifier.clickable { st.undoDruleReceipt(item.id, rc.id) }.padding(horizontal = 4.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                if (isExp) {
                                                    Txt(
                                                        value = "target=${rc.target}  before=${rc.before.ifBlank { "-" }}  after=${rc.after.ifBlank { "-" }}",
                                                        style = T.nano.copy(fontWeight = FontWeight.Normal),
                                                        color = skin.faint
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // Intentionally omitted `TurnFileChangesCard` (`本轮产出文件`) from Drule feed per user spec.
                        }
                    }
                }

                if (st.druleRunning) {
                    item("drule_live_stream") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            DraworkLanternBot3D(
                                mood = liveMood,
                                size = 28.dp,
                                seed = statusTick + ds.feed.size,
                                customMascotDir = cfg.customMascotDir,
                                customPhotoPath = cfg.avatarPath,
                                showShadow = false,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val cleanStream = remember(st.druleStreamingText) { DruleCardCodec.stripPartialCardFence(st.druleStreamingText) }
                                if (cleanStream.isBlank()) {
                                    DrulePlayfulThinkingBubble(mood = liveMood, seed = statusTick + ds.feed.size, zh = zh)
                                } else {
                                    val bubbleShape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                                    Surface(
                                        shape = bubbleShape,
                                        color = skin.surfaceSolid,
                                        border = BorderStroke(0.75.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                    ) {
                                        Box(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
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
                }
                item("drule_bottom_anchor") {
                    Spacer(Modifier.height(2.dp))
                }
            }

            // Rich frosted top gradient scrim: cleanly clears text BEFORE the centered Lantern-Bot & Drule pill!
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

            // Restored v1.2.0 floating header: Menu (left) | Frameless centered Lantern-Bot + overlapping Name Pill (center) | Settings (right)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(148.dp)
            ) {
                Surface(
                    onClick = { st.drawerOpen = true },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 8.dp)
                        .size(40.dp)
                        .pressDetent(targetScale = 0.92f)
                        .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(14.dp), ambientColor = skin.shadowTint),
                    shape = RoundedCornerShape(14.dp),
                    color = skin.surfaceSolid.copy(alpha = 0.92f),
                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Lu.Menu, contentDescription = if (zh) "菜单" else "Menu", tint = skin.ink, modifier = Modifier.size(18.dp))
                    }
                }

                // Dead-center frameless Lantern-Bot (live 3D WebView only when opted in; crisp WebP default)
                Box(
                    modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 56.dp).height(148.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (cfg.live3dEnabled) {
                        DraBot3DWebStage(
                            mood = liveMood,
                            size = 122.dp,
                            mode = "hero",
                            active = !st.showDruleControlCenter && !st.showDruleFullStage,
                            customMascotDir = cfg.customMascotDir,
                            customPhotoPath = cfg.avatarPath,
                            onTap = { st.showDruleFullStage = true },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    } else {
                        DraworkLanternBot3D(
                            mood = liveMood,
                            size = 114.dp,
                            seed = statusTick,
                            customMascotDir = cfg.customMascotDir,
                            customPhotoPath = cfg.avatarPath,
                            showShadow = false,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { st.showDruleFullStage = true }
                        )
                    }
                    // Overlapping frosted pill badge (tap opens Atelier Workbench)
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
                        color = skin.surfaceSolid.copy(alpha = 0.92f),
                        border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Txt(
                                value = cfg.assistantName,
                                style = T.microBold.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                                color = skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            BetaTag()
                            Box(
                                Modifier
                                    .size(5.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(if (pendingSentinelCount > 0) skin.warn else if (st.druleRunning) skin.ok else skin.faint)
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

                // Clean top-right Settings gear button
                Surface(
                    onClick = { st.navigate(Route.Settings) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp)
                        .size(40.dp)
                        .pressDetent(targetScale = 0.92f)
                        .shadow(if (skin.dark) 8.dp else 5.dp, RoundedCornerShape(14.dp), ambientColor = skin.shadowTint),
                    shape = RoundedCornerShape(14.dp),
                    color = skin.surfaceSolid.copy(alpha = 0.92f),
                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Lu.Settings, contentDescription = if (zh) "设置" else "Settings", tint = skin.ink, modifier = Modifier.size(18.dp))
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

            // Minimal bottom quick strip (restored v1.2.0 layout): Permission Shield + Atelier Workbench pill
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val shieldTint = if (curTier == SandboxMode.FULL_ACCESS) skin.warn else skin.ink
                Surface(
                    onClick = { showTierSheet = true },
                    shape = RoundedCornerShape(99.dp),
                    color = if (curTier == SandboxMode.FULL_ACCESS) skin.warn.copy(0.14f) else skin.surfaceSolid,
                    border = BorderStroke(0.75.dp, if (curTier == SandboxMode.FULL_ACCESS) skin.warn.copy(0.45f) else skin.hair)
                ) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Lu.ShieldCheck, contentDescription = null, tint = shieldTint, modifier = Modifier.size(13.dp))
                        Txt(if (zh) curTier.labelZh else curTier.labelEn, style = T.nano, color = shieldTint)
                    }
                }
                Surface(
                    onClick = {
                        notifGranted = DruleNotificationListenerService.isAccessGranted(ctx)
                        health = DruleProactiveScheduler.probeHealth(ctx)
                        ccTabIdx = if (pendingSentinelCount > 0) 1 else 0
                        st.showDruleControlCenter = true
                    },
                    shape = RoundedCornerShape(99.dp),
                    color = if (pendingSentinelCount > 0) skin.warn.copy(0.14f) else skin.glassInset,
                    border = if (pendingSentinelCount > 0) BorderStroke(0.75.dp, skin.warn.copy(0.45f)) else null
                ) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Lu.Layers, contentDescription = null, tint = if (pendingSentinelCount > 0) skin.warn else skin.sub, modifier = Modifier.size(12.dp))
                        val wbLabel = if (zh) {
                            if (pendingSentinelCount > 0) "手账工作台 · $pendingSentinelCount" else "手账工作台"
                        } else {
                            if (pendingSentinelCount > 0) "Workbench · $pendingSentinelCount" else "Workbench"
                        }
                        Txt(wbLabel, style = T.nano.copy(fontWeight = FontWeight.Medium), color = if (pendingSentinelCount > 0) skin.warn else skin.sub)
                    }
                }
            }

            if (pendingAttaches.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 3.dp),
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
                            Icon(Lu.X, contentDescription = "Remove", tint = skin.faint, modifier = Modifier.size(12.dp).clickable { st.removePendingAttachment(att, DRULE_ATTACH_TARGET) })
                        }
                    }
                }
            }

            InputDock(
                text = input,
                onTextChange = { input = it; inputCursor = it.length },
                placeholder = if (zh) "对 ${cfg.assistantName} 说：改名、抓通知、改文件、定任务…" else "Tell ${cfg.assistantName} to rename, fetch, edit, schedule…",
                running = st.druleRunning && input.isBlank() && pendingAttaches.isEmpty(),
                attachCount = pendingAttaches.size,
                selectionIndex = inputCursor,
                onCursorChange = { inputCursor = it },
                onAttach = {
                    st.activeAttachmentTargetId = DRULE_ATTACH_TARGET
                    st.showAttachmentSheet = true
                },
                onSendOrStop = {
                    if (st.druleRunning && input.isBlank() && pendingAttaches.isEmpty()) st.stopDruleStream()
                    else if (input.isNotBlank() || pendingAttaches.isNotEmpty()) {
                        val txt = input
                        if (st.sendDruleChatMessage(txt)) {
                            input = ""; inputCursor = 0
                            sendTrigger++
                        }
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
        }

        // Permission Shield picker
        if (showTierSheet) {
            Box(Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showTierSheet = false }, contentAlignment = Alignment.BottomCenter) {
                Surface(modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = skin.sheetBg, shadowElevation = 24.dp) {
                    Column(Modifier.padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Txt(if (zh) "${cfg.assistantName} 执行权限" else "Execution tier", style = T.h2, color = skin.ink)
                        SandboxMode.entries.forEach { mode ->
                            val sel = curTier == mode
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(if (sel) skin.activeRow else skin.glassInset)
                                    .clickable {
                                        if (mode == SandboxMode.FULL_ACCESS && curTier != SandboxMode.FULL_ACCESS) { showTierSheet = false; confirmFullAccess = true }
                                        else { st.setDruleSandboxMode(mode); showTierSheet = false }
                                    }.padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Txt(if (zh) mode.labelZh else mode.labelEn, style = T.capBold, color = if (sel) skin.ink else skin.sub)
                                if (sel) Txt(if (zh) "生效中" else "Active", style = T.microBold, color = skin.ink)
                            }
                        }
                    }
                }
            }
        }
        if (confirmFullAccess) {
            FullAccessRiskDialog(onDismiss = { confirmFullAccess = false }, onConfirm = { confirmFullAccess = false; st.setDruleSandboxMode(SandboxMode.FULL_ACCESS) })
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

        if (showAddWatcher) DruleAddWatcherSheet(st = st, zh = zh, onDismiss = { showAddWatcher = false })
        if (showAddMemory) DruleAddMemorySheet(st = st, zh = zh, onDismiss = { showAddMemory = false })
        if (showImportMemory) DruleImportMemorySheet(st = st, zh = zh, onDismiss = { showImportMemory = false })

        // Sandboxed full-screen modal viewer for `drule-view` cards (never touches 127.0.0.1 + DraBridge!)
        sideChatTarget?.let { t ->
            DruleSideChatSheet(
                st = st,
                targetKind = t[0],
                targetId = t[1],
                title = t[2],
                contextText = t[3],
                zh = zh,
                onDismiss = { sideChatTarget = null }
            )
        }
        expandedCard?.let { card ->
            Box(
                Modifier.fillMaxSize().background(skin.paper).statusBarsPadding().navigationBarsPadding()
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Txt(card.title.ifBlank { if (zh) "可视化视图" else "Card view" }, style = T.h2, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Surface(onClick = { expandedCard = null }, shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                            Icon(Lu.X, contentDescription = "Close", tint = skin.ink, modifier = Modifier.padding(8.dp).size(18.dp))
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
    var morningHm by remember { mutableStateOf(8 to 30) }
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
                    Txt(if (zh) "你让他干啥就干啥：随时改名换头像、立刻抓通知、读写工作区文件、联网查数据、建定时例程、管多后端额度。" else "True agentic assistant: custom name/avatar, live notification pulls, workspace edits, routines, and live quotas.", style = T.body, color = skin.sub)
                    listOf(
                        (if (zh) "全量抓通知 & 定时分类汇总" else "Live notification pulls & digest") to (if (zh) "无需白名单，当前通知栏也能一键抓取" else "No whitelist, pulls active shade live"),
                        (if (zh) "真实工具执行 + 动态时间线" else "Real tools + Muse activity log") to (if (zh) "读写文件直接出卡片，每一步实时可追溯" else "Full file cards and live task log"),
                        (if (zh) "自定义名字、头像与定时例程" else "Custom name, avatar & routines") to (if (zh) "聊天一句话就能改名和设每天的任务" else "Rename or schedule in one sentence")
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
                    Txt(if (zh) "选择默认大脑模型" else "Pick default brain", style = T.title, color = skin.ink)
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
                                Txt(if (zh) "开启后本地过滤 OTP/支付/私密通知；仅汇总时发给所选模型" else "Filters OTPs/payments locally; sends redacted text only on digest", style = T.nano, color = skin.sub)
                            }
                            androidx.compose.material3.Switch(checked = optInNotifs, onCheckedChange = { optInNotifs = it; if (!it) optInSummary = false })
                        }
                        if (optInNotifs) {
                            Row(
                                Modifier.fillMaxWidth().clickable { optInSummary = !optInSummary },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Txt(if (zh) "启用每日通知分类汇总" else "Enable daily digest", style = T.cap, color = skin.ink, modifier = Modifier.weight(1f))
                                androidx.compose.material3.Switch(checked = optInSummary, onCheckedChange = { optInSummary = it })
                            }
                        }
                        DeliveryHealthRow(if (zh) "系统通知读取权限" else "Notification listener", notifGranted, if (zh) "已授权" else "OK", if (zh) "去开启" else "Allow") { runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                        DeliveryHealthRow(if (zh) "通知弹窗与灵动岛" else "Post notifications", health.notifAllowed, if (zh) "已开启" else "OK", if (zh) "去开启" else "Allow") { DruleProactiveScheduler.openNotificationSettings(ctx) }
                        DeliveryHealthRow(if (zh) "系统日历冲突提醒" else "Calendar read", DruleCalendarReader.hasPermission(ctx), if (zh) "已授权" else "OK", if (zh) "去授权" else "Allow") { st.onRequestCalendarPerm?.invoke() }
                        DeliveryHealthRow(if (zh) "电池无限制（防杀后台）" else "Battery unrestricted", health.batteryUnrestricted, if (zh) "无限制" else "OK", if (zh) "去放行" else "Allow") { DruleProactiveScheduler.openBatteryOptimizationSettings(ctx) }
                        Row(Modifier.fillMaxWidth().clickable { DruleProactiveScheduler.openMiuiAutostartSettings(ctx) }, horizontalArrangement = Arrangement.SpaceBetween) {
                            Txt(if (zh) "系统自启动（ColorOS / MIUI）" else "ROM autostart", style = T.cap, color = skin.ink)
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
                    WarmInput(value = assistantName, onValueChange = { assistantName = it }, placeholder = if (zh) "助理名字（如：麻麻球）" else "Assistant name")
                    WarmInput(value = callName, onValueChange = { callName = it }, placeholder = if (zh) "希望怎么称呼你（可选）" else "Call name")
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
private fun DruleAddWatcherSheet(st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("price") }
    var threshold by remember { mutableStateOf("50") }
    Box(Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }, contentAlignment = Alignment.BottomCenter) {
        Surface(modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = skin.sheetBg) {
            Column(Modifier.padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(if (zh) "新增本地盯防" else "New watcher", style = T.h2, color = skin.ink)
                DraGlidingSegmentedBar(options = listOf("price" to (if (zh) "价格" else "Price"), "web" to (if (zh) "网页" else "Web"), "rss" to "RSS"), selectedKey = kind, onSelect = { kind = it })
                WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "名称" else "Title")
                WarmInput(value = url, onValueChange = { url = it }, placeholder = "https://...")
                if (kind == "price") WarmInput(value = threshold, onValueChange = { threshold = it }, placeholder = if (zh) "波动阈值（元）" else "Threshold")
                Surface(onClick = {
                    if (title.isNotBlank()) { st.addOrUpdateDruleWatcher(DruleWatcher("dw_${System.currentTimeMillis().toString(36)}", title.trim(), kind, url.trim(), thresholdValue = threshold.toDoubleOrNull() ?: 0.0)); onDismiss() }
                }, modifier = Modifier.fillMaxWidth().height(42.dp), shape = RoundedCornerShape(14.dp), color = skin.btn) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存盯防" else "Save", style = T.capBold, color = skin.on) } }
            }
        }
    }
}

@Composable
private fun DruleAddMemorySheet(st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("goal") }
    Box(Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }, contentAlignment = Alignment.BottomCenter) {
        Surface(modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = skin.sheetBg) {
            Column(Modifier.padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(if (zh) "新增本地记忆" else "New memory", style = T.h2, color = skin.ink)
                DraGlidingSegmentedBar(options = listOf("goal" to (if (zh) "目标" else "Goal"), "preference" to (if (zh) "偏好" else "Pref"), "fact" to (if (zh) "事实" else "Fact")), selectedKey = kind, onSelect = { kind = it })
                WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "标题" else "Title")
                WarmInput(value = detail, onValueChange = { detail = it }, placeholder = if (zh) "详情" else "Details", singleLine = false)
                Surface(onClick = {
                    if (title.isNotBlank()) { st.addOrUpdateDruleMemory(DruleMemoryItem("dm_${System.currentTimeMillis().toString(36)}", kind, title.trim(), detail.trim())); onDismiss() }
                }, modifier = Modifier.fillMaxWidth().height(42.dp), shape = RoundedCornerShape(14.dp), color = skin.btn) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.capBold, color = skin.on) } }
            }
        }
    }
}

@Composable
private fun DruleImportMemorySheet(st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var raw by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }, contentAlignment = Alignment.BottomCenter) {
        Surface(modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = skin.sheetBg) {
            Column(Modifier.padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(if (zh) "批量导入记忆" else "Import memories", style = T.h2, color = skin.ink)
                WarmInput(value = raw, onValueChange = { raw = it }, placeholder = if (zh) "每行一条记忆…" else "One per line…", singleLine = false)
                Surface(onClick = {
                    if (raw.isNotBlank()) { st.importDruleMemories(raw); onDismiss() }
                }, modifier = Modifier.fillMaxWidth().height(42.dp), shape = RoundedCornerShape(14.dp), color = skin.btn) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "立即导入" else "Import", style = T.capBold, color = skin.on) } }
            }
        }
    }
}
