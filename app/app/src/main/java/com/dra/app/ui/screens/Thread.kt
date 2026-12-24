package com.dra.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.core.content.FileProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.ApprovalOutcome
import com.dra.app.harness.ModelCap
import com.dra.app.harness.WorkspaceManager
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 03 Thread — On-device Agent Harness conversation screen with:
 * - Inline composer Effort/Tier/Workspace/Process controls (`ComposerControlBar`)
 * - Quick-start welcome prompts, structured `MarkdownBody` (code blocks + styled tables)
 * - Live inline process steps, waiting timer, stopped `"接着做"` banner, queued follow-ups
 * - Extracted quick-reply option chips, Retry / Fork / Save-Memory actions, Turn Navigator
 * - Centered `UsageBar` pill strip below `InputDock` + breakdown sheet
 */
@Composable
fun ThreadScreen(
    st: AppState,
    sessionId: String,
    isHomeTab: Boolean = false,
    onPickAttach: () -> Unit
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val zh = LocalLang.current != "en"
    val sess = st.sessions.firstOrNull { it.id == sessionId } ?: st.currentSession()
    val live = st.liveOf(sess.id)
    var input by remember { mutableStateOf("") }
    var inputCursor by remember { mutableIntStateOf(0) }
    var visibleMessageLimit by remember(sess.id) { mutableIntStateOf(30) }
    var autoFollow by remember(sess.id) { mutableStateOf(true) }
    val voiceCtrl = rememberVoiceHoldController(
        onVoiceClipReady = { clip ->
            autoFollow = true
            st.sendVoiceMessage(sess.id, clip)
        },
        onToast = { st.showToast(it) }
    )
    LaunchedEffect(st.composerDraftOverride) {
        val draft = st.composerDraftOverride
        if (draft != null) {
            voiceCtrl.exitVoiceMode()
            input = draft
            inputCursor = draft.length
            st.composerDraftOverride = null
        }
    }
    var askReply by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(sess.title) }
    var showTurnNav by remember { mutableStateOf(false) }
    var showUsageSheet by remember { mutableStateOf(false) }
    var processExpanded by remember { mutableStateOf(false) }
    var jobsAgentsExpanded by remember { mutableStateOf(true) }
    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    var showAllSessionTasks by remember { mutableStateOf(false) }
    var liveElapsedSec by remember { mutableIntStateOf(0) }
    var taskPulseTick by remember { mutableIntStateOf(0) }

    val sessionJobs = remember(st.jobs, sess.id, showAllSessionTasks, taskPulseTick) {
        if (showAllSessionTasks) st.jobs
        else st.jobs.filter {
            it.sessionId == sess.id || it.sessionId.isBlank() ||
                (sess.id == st.currentSessionId && it.sessionId == "main")
        }.ifEmpty { st.jobs.filter { it.status == "running" } }
    }
    val sessionSubs = remember(st.subagents, sess.id, showAllSessionTasks, taskPulseTick) {
        if (showAllSessionTasks) st.subagents
        else st.subagents.filter {
            it.sessionId == sess.id || it.sessionId.isBlank() ||
                (sess.id == st.currentSessionId && it.sessionId == "main")
        }.ifEmpty { st.subagents.filter { it.status == "running" } }
    }
    val hasActiveBgWork = sessionJobs.any { it.status == "running" } || sessionSubs.any { it.status == "running" }
    LaunchedEffect(hasActiveBgWork) {
        while (hasActiveBgWork) {
            delay(1000)
            st.refreshBgJobs()
            taskPulseTick++
        }
    }

    val listState = rememberLazyListState()
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val userTurns = remember(sess.messages, zh) {
        sess.messages.mapIndexedNotNull { idx, msg ->
            if (msg.role == "user") {
                val label = if (msg.isVoiceMessage) {
                    val tr = msg.audioTranscript.replace('\n', ' ').trim()
                    val sec = msg.audioDurationSec.coerceAtLeast(1)
                    if (tr.isNotBlank()) (if (zh) "[语音 ${sec}″] $tr" else "[Voice ${sec}s] $tr").take(44)
                    else (if (zh) "[语音消息 ${sec}″]" else "[Voice message ${sec}s]")
                } else {
                    msg.content.replace('\n', ' ').take(44)
                }
                idx to label
            } else null
        }
    }

    var programmaticScrolling by remember { mutableStateOf(false) }

    val showScrollToBottom by remember {
        derivedStateOf {
            !autoFollow && listState.canScrollForward && listState.layoutInfo.totalItemsCount > 2
        }
    }

    var userDragging by remember(sess.id) { mutableStateOf(false) }

    LaunchedEffect(listState, sess.id) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    userDragging = true
                    autoFollow = false
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    userDragging = false
                    if (!listState.canScrollForward) {
                        autoFollow = true
                    }
                }
            }
        }
    }

    LaunchedEffect(listState, sess.id) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, canFwd) ->
                if (!programmaticScrolling && !userDragging) {
                    if (scrolling && canFwd) {
                        autoFollow = false
                    } else if (!scrolling && !canFwd) {
                        autoFollow = true
                    }
                }
            }
    }

    LaunchedEffect(live.running, live.runStartedAt) {
        if (!live.running) {
            liveElapsedSec = 0
        } else {
            while (live.running) {
                liveElapsedSec = (((System.currentTimeMillis() - live.runStartedAt).coerceAtLeast(0L)) / 1000L).toInt()
                delay(500)
            }
        }
    }

    LaunchedEffect(
        sess.id,
        sess.messages.size,
        live.running,
        live.streamingText.length / 48,
        live.streamingReasoning.length / 64,
        sess.steps.size,
        live.pendingQuestion,
        live.videoFastLook,
        live.videoProgress?.pct,
        st.activeHeadlessAuth?.backendId,
        st.activeHeadlessAuth?.authUrl,
        st.backendBusyId,
        st.linuxInstalling,
        autoFollow
    ) {
        val authForThisSession = st.headlessAuthTargetSessionId.isBlank() || st.headlessAuthTargetSessionId == sess.id
        val hasInlineCard = authForThisSession && (st.activeHeadlessAuth != null || st.backendBusyId != null || st.linuxInstalling)
        if (autoFollow && !userDragging && !listState.isScrollInProgress && (sess.messages.isNotEmpty() || live.running || hasInlineCard)) {
            delay(32)
            if (autoFollow && !userDragging && !listState.isScrollInProgress) {
                val targetIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                programmaticScrolling = true
                try {
                    runCatching { listState.scrollToItem(targetIdx) }
                } finally {
                    programmaticScrolling = false
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .let { if (isHomeTab) it else it.statusBarsPadding() }
            .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
    ) {
        TopBar(
            title = sess.title,
            leftIcon = if (isHomeTab) Lu.Menu else Lu.ArrowLeft,
            onLeft = { if (isHomeTab) st.drawerOpen = true else st.popBack() },
            secondRightIcon = if (isHomeTab) Lu.Plus else null,
            onSecondRight = if (isHomeTab) ({ st.createNewSession(openThread = true) }) else null,
            rightIcon = Lu.Ellipsis,
            onRight = { showMenu = true },
            onTitleClick = {
                renameText = sess.title
                showRename = true
            }
        )

        // Live chips strip: show active external backend badge + actionable items
        val curSessionBackend = st.activeBackendForSession(sess.id)
        val otherRunningIds = st.runningSessionIds.filter { it != sess.id }
        val showChipStrip = curSessionBackend != com.dra.app.harness.OfficialBackendId.DRAWORK ||
            live.pendingApproval != null || live.running || st.runningSessionIds.isNotEmpty() ||
            sess.steps.isNotEmpty() || st.fileChanges.isNotEmpty() || sess.todos.isNotEmpty() ||
            userTurns.size >= 3 || sessionJobs.isNotEmpty() || sessionSubs.isNotEmpty()
        if (showChipStrip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (curSessionBackend != com.dra.app.harness.OfficialBackendId.DRAWORK) {
                    val activeModelTag = st.activeBackendModelForSession(sess.id)
                        .ifBlank { st.backendStates[curSessionBackend]?.selectedModelId.orEmpty() }
                    Surface(
                        onClick = { st.navigate(Route.Backends) },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.accentSoft,
                        border = BorderStroke(0.8.dp, skin.accent.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 5.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            BackendBrandLogo(id = curSessionBackend, size = 16.dp)
                            Txt(
                                value = if (activeModelTag.isNotBlank()) "${curSessionBackend.wireId} · $activeModelTag" else curSessionBackend.titleEn,
                                style = T.microBold,
                                color = skin.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (st.runningSessionIds.isNotEmpty()) {
                    Pill(
                        text = if (zh) "并发 ${st.runningSessionIds.size}/${st.maxConcurrentTurns}" else "Active ${st.runningSessionIds.size}/${st.maxConcurrentTurns}",
                        bg = skin.btn,
                        fg = skin.on
                    ) { st.drawerOpen = true }
                }
                otherRunningIds.forEach { rId ->
                    val rSess = st.sessions.firstOrNull { it.id == rId }
                    if (rSess != null) {
                        Pill(
                            text = "● ${rSess.title.take(10)}",
                            bg = skin.accentSoft,
                            fg = skin.accent,
                            border = skin.accent.copy(0.28f)
                        ) { st.openSession(rSess.id) }
                    }
                }
                if (live.pendingApproval != null) {
                    Pill(
                        text = "${tr("approval_needed")} (1)",
                        bg = skin.accent,
                        fg = skin.on
                    ) { st.navigate(Route.Approval) }
                }
                if (live.running || sess.steps.isNotEmpty()) {
                    val stepPillLabel = if (live.running) {
                        if (zh) "本轮过程 · ${live.currentTurnSteps.size}" else "Turn · ${live.currentTurnSteps.size}"
                    } else {
                        if (zh) "过程记录" else "Process"
                    }
                    Pill(
                        text = stepPillLabel,
                        bg = if (live.running) skin.accentSoft else skin.card,
                        fg = if (live.running) skin.accent else skin.sub,
                        border = skin.hair
                    ) { st.navigate(Route.Process) }
                }
                if (st.fileChanges.isNotEmpty()) {
                    Pill(
                        text = "${tr("changes")} (${st.fileChanges.size})",
                        bg = skin.card,
                        fg = skin.sub,
                        border = skin.hair
                    ) { st.navigate(Route.Files) }
                }
                if (sess.todos.isNotEmpty()) {
                    Pill(
                        text = "${tr("todos")} (${sess.todos.size})",
                        bg = skin.card,
                        fg = skin.sub,
                        border = skin.hair
                    ) { st.navigate(Route.Tasks) }
                }
                if (userTurns.size >= 3) {
                    Pill(
                        text = "${tr("turn_nav")} (${userTurns.size})",
                        bg = skin.accentSoft,
                        fg = skin.accent
                    ) { showTurnNav = true }
                }
            }
        }

        // Live Linux / Official Backend cold-start & warmup status card (auto-collapses once ready)
        ThreadRuntimeWarmupCard(st = st, sessionId = sess.id, zh = zh)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (sess.messages.isEmpty() && !live.running) {
                    item("welcome_card") {
                        ThreadWelcomeCard(st = st, sessionId = sess.id, zh = zh)
                    }
                }

                val totalMsgs = sess.messages.size
                val startIdx = (totalMsgs - visibleMessageLimit).coerceAtLeast(0)
                val visibleMessages = if (startIdx > 0) sess.messages.subList(startIdx, totalMsgs) else sess.messages

                if (startIdx > 0) {
                    item("load_earlier_msgs") {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                onClick = { visibleMessageLimit += 30 },
                                shape = RoundedCornerShape(99.dp),
                                color = skin.card2,
                                border = BorderStroke(0.7.dp, skin.hair)
                            ) {
                                Txt(
                                    value = if (zh) "加载更早的 $startIdx 条消息" else "Load $startIdx earlier messages",
                                    style = T.microBold,
                                    color = skin.accent,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                itemsIndexed(visibleMessages, key = { _, m -> m.id }) { localIdx, m ->
                    val idx = startIdx + localIdx
                    if (m.role == "user") {
                        ThreadUserMessageBubble(st = st, sess = sess, idx = idx, m = m, ctx = ctx, clip = clip, zh = zh)
                    } else {
                        ThreadAssistantMessageBubble(st = st, sess = sess, idx = idx, m = m, liveRunning = live.running, livePausedByStop = live.pausedByStop, ctx = ctx, scope = scope, clip = clip, zh = zh)
                    }
                }

                if (sessionJobs.isNotEmpty() || sessionSubs.isNotEmpty()) {
                    item("inline_jobs_agents") {
                        ThreadInlineJobsAgentsCard(
                            st = st,
                            sessionJobs = sessionJobs,
                            sessionSubs = sessionSubs,
                            jobsAgentsExpanded = jobsAgentsExpanded,
                            onToggleJobsAgentsExpanded = { jobsAgentsExpanded = !jobsAgentsExpanded },
                            showAllSessionTasks = showAllSessionTasks,
                            onToggleShowAllTasks = { showAllSessionTasks = !showAllSessionTasks },
                            zh = zh
                        )
                    }
                }

                val videoRunningInThisSession = live.videoProgress?.state == "running"
                live.videoFastLook?.let { fl ->
                    item("video_fastlook") {
                        VideoFastLookCard(res = fl, zh = zh)
                    }
                }
                live.videoProgress?.let { vp ->
                    item("video_progress") {
                        VideoProgressCard(
                            progress = vp,
                            zh = zh,
                            onStop = if (live.running && vp.state == "running") ({ st.stopTurn(sess.id) }) else null
                        )
                    }
                }

                // Live visual Official Backend Sign-In & Isolation Progress Card (zero terminal!)
                val showInlineAuthCard = (st.activeHeadlessAuth != null && (st.headlessAuthTargetSessionId.isBlank() || st.headlessAuthTargetSessionId == sess.id)) ||
                    ((st.backendBusyId != null || st.linuxInstalling) && st.headlessAuthTargetSessionId == sess.id)
                if (showInlineAuthCard) {
                    item("inline_backend_auth_card") {
                        InlineBackendAuthCard(st = st, sessionId = sess.id)
                    }
                }

                // Streaming active assistant reply + per-turn live process card
                if (live.running && !showInlineAuthCard) {
                    item("streaming_turn") {
                        ThreadStreamingTurnCard(
                            st = st,
                            sess = sess,
                            live = live,
                            videoRunningInThisSession = videoRunningInThisSession,
                            liveElapsedSec = liveElapsedSec,
                            processExpanded = processExpanded,
                            onToggleProcessExpanded = { processExpanded = !processExpanded; if (processExpanded) autoFollow = false },
                            zh = zh
                        )
                    }
                }

                // Missing device permission linkage banner
                live.missingPermission?.let { permKind ->
                    item("missing_perm_banner") {
                        WarmCard(accentBorder = true) {
                            Txt(
                                value = when (permKind) {
                                    "accessibility" -> if (zh) "需要无障碍权限来操控手机界面" else "Accessibility permission needed for phone control"
                                    "location" -> if (zh) "需要定位权限才能获取当前位置" else "Location permission needed to read device position"
                                    "storage" -> if (zh) "需要所有文件权限才能访问目标目录" else "All-files storage permission needed for this folder"
                                    else -> if (zh) "需要手机系统权限才能继续" else "Device permission needed to continue"
                                },
                                style = T.bodyBold,
                                color = skin.ink
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SolidBtn(if (zh) "立即去授权" else "Grant now", Modifier.weight(1f), height = 36.dp) {
                                    st.onMissingPermissionAction(permKind, sess.id)
                                }
                                OutlineBtn(if (zh) "忽略" else "Dismiss", height = 36.dp) {
                                    st.clearMissingPermission(sess.id)
                                }
                            }
                        }
                    }
                }

                // Stopped / Interrupted "接着做" banner matching Desktop Stream.jsx
                if (live.pausedByStop && !live.running) {
                    item("paused_continue") {
                        WarmCard(accentBorder = true) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Txt(value = tr("stopped_hint"), style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                                SolidBtn(tr("continue_work"), height = 34.dp) {
                                    st.continuePausedTurn(sess.id)
                                }
                            }
                        }
                    }
                }

                // Interactive `ask_user` suspension card + clickable options
                live.pendingQuestion?.let { q ->
                    item("ask_user_card") {
                        val opts = extractQuickOptions(q)
                        WarmCard(accentBorder = true) {
                            Txt(value = q, style = T.bodyBold, color = skin.ink)
                            if (opts.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    opts.forEach { opt ->
                                        Pill(opt, skin.accentSoft, skin.accent) { st.resolveQuestion(opt, sess.id) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            WarmInput(value = askReply, onValueChange = { askReply = it }, placeholder = if (zh) "输入回复…" else "Reply…")
                            Spacer(Modifier.height(8.dp))
                            SolidBtn(tr("send_to_chat"), Modifier.fillMaxWidth()) {
                                val ans = askReply.ifBlank { "OK" }
                                askReply = ""
                                st.resolveQuestion(ans, sess.id)
                            }
                        }
                    }
                }
                item("bottom_anchor") {
                    Spacer(Modifier.height(4.dp))
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 10.dp)
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn() + scaleIn(initialScale = 0.88f, animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)),
                    exit = fadeOut() + scaleOut(targetScale = 0.88f)
                ) {
                    Surface(
                        modifier = Modifier
                            .pressDetent(targetScale = 0.94f, haptic = true)
                            .clip(RoundedCornerShape(99.dp))
                            .clickable {
                                autoFollow = true
                                scope.launch {
                                    programmaticScrolling = true
                                    try {
                                        runCatching { listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
                                    } finally {
                                        programmaticScrolling = false
                                    }
                                }
                            },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.band,
                        shadowElevation = 4.dp
                    ) {
                        Txt(
                            value = "↓ ${tr("scroll_bottom")}",
                            style = T.microBold,
                            color = skin.bandInk,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Queued follow-up messages for this specific session
        val sessQueue = st.queuedFor(sess.id)
        if (sessQueue.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sessQueue.forEachIndexed { qIdx, qText ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(skin.card2)
                            .border(0.75.dp, skin.hair, RoundedCornerShape(99.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(
                            value = "${tr("queue_hint")} ${qText.take(22)}",
                            style = T.micro,
                            color = skin.sub
                        )
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            Lu.X,
                            contentDescription = "Remove",
                            tint = skin.faint,
                            modifier = Modifier.size(12.dp).clickable { st.removeQueuedPrompt(sess.id, qIdx) }
                        )
                    }
                }
            }
        }

        // Live mid-turn steering strip when user interjects during a running local turn
        if (live.running && live.pendingSteers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                live.pendingSteers.forEach { steer ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(skin.accentSoft)
                            .border(0.75.dp, skin.accent.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Lu.Zap, contentDescription = null, tint = skin.accent, modifier = Modifier.size(11.dp))
                        Txt(
                            value = (if (zh) "中途插话 · " else "Steering · ") + steer.take(28),
                            style = T.microBold,
                            color = skin.accent,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        val recTask = st.recoverableKernelTaskFor(sess.id)
        if (!live.running && recTask != null) {
            val isPaused = recTask.state == com.dra.app.harness.KernelTaskState.PAUSED
            val isFailed = recTask.state == com.dra.app.harness.KernelTaskState.FAILED
            val badgeTint = if (isPaused) skin.warn else skin.bad
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeTint.copy(alpha = 0.09f))
                    .border(0.75.dp, badgeTint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    val hasStep = recTask.currentRound > 0
                    val stateTxt = when {
                        isPaused -> if (zh) {
                            if (hasStep) "任务已暂停 · 第 ${recTask.currentRound} 步" else "任务已暂停"
                        } else {
                            if (hasStep) "Task paused · Step ${recTask.currentRound}" else "Task paused"
                        }
                        isFailed -> if (zh) {
                            if (hasStep) "任务失败 · 第 ${recTask.currentRound} 步" else "任务失败"
                        } else {
                            if (hasStep) "Task failed · Step ${recTask.currentRound}" else "Task failed"
                        }
                        else -> if (zh) {
                            if (hasStep) "上次任务意外中断 · 第 ${recTask.currentRound} 步" else "上次任务意外中断"
                        } else {
                            if (hasStep) "Task interrupted · Step ${recTask.currentRound}" else "Task interrupted"
                        }
                    }
                    Txt(value = stateTxt, style = T.microBold, color = badgeTint, maxLines = 1)
                    val detailLine = when {
                        isFailed && recTask.lastError.isNotBlank() -> recTask.lastError.replace('\n', ' ').trim()
                        recTask.prompt.isNotBlank() -> recTask.prompt.replace('\n', ' ').trim()
                        else -> ""
                    }
                    if (detailLine.isNotBlank()) {
                        Txt(
                            value = detailLine,
                            style = T.micro,
                            color = skin.sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Pill(if (zh) "继续" else "Resume", skin.accent, skin.on) { st.resumeKernelTask(recTask.id) }
                Pill(if (zh) "重试" else "Retry", skin.card2, skin.ink) { st.retryKernelTask(recTask.id) }
                Icon(
                    Lu.X,
                    contentDescription = if (zh) "取消任务" else "Cancel task",
                    tint = skin.sub,
                    modifier = Modifier.size(16.dp).clickable { st.cancelKernelTask(recTask.id) }
                )
            }
        }

        VoiceRecordingOverlay(
            visible = voiceCtrl.recording,
            cancelZone = voiceCtrl.cancelZone,
            elapsedSec = voiceCtrl.elapsedSec,
            amplitude = voiceCtrl.amplitude,
            asrReady = st.asrModelReady,
            zh = zh
        )

        val hasThreadChips = st.composerChipsFor(sess.id).isNotEmpty()
        ComposerControlBar(
            st = st,
            showProcessToggle = true,
            sessionId = sess.id,
            draftText = input,
            cursorIndex = inputCursor,
            onUpdateDraft = { nextText, nextCur ->
                voiceCtrl.exitVoiceMode()
                input = nextText
                inputCursor = nextCur
            },
            onOpenAttach = onPickAttach,
            onInsertSlash = { cmd ->
                voiceCtrl.exitVoiceMode()
                input = if (input.isBlank()) cmd else "$input $cmd"
                inputCursor = input.length
            }
        )

        val showStopAction = live.running && (voiceCtrl.voiceMode || (input.isBlank() && st.pendingAttachments.isEmpty() && !hasThreadChips))
        InputDock(
            text = input,
            onTextChange = { input = it },
            placeholder = tr("dock_hint"),
            running = showStopAction,
            attachCount = st.pendingAttachments.size,
            extraCanSend = hasThreadChips,
            selectionIndex = inputCursor,
            onCursorChange = { inputCursor = it },
            voiceMode = voiceCtrl.voiceMode,
            voiceRecording = voiceCtrl.recording,
            voiceCancelZone = voiceCtrl.cancelZone,
            voiceElapsedSec = voiceCtrl.elapsedSec,
            onVoiceModeToggle = voiceCtrl.toggleVoiceMode,
            onVoiceHoldStart = voiceCtrl.onHoldStart,
            onVoiceCancelZoneChange = voiceCtrl.onCancelZoneChange,
            onVoiceHoldRelease = voiceCtrl.onHoldRelease,
            onVoiceHoldCancel = voiceCtrl.onHoldCancel,
            onAttach = onPickAttach,
            onSendOrStop = {
                if (showStopAction) st.stopTurn(sess.id)
                else if ((!voiceCtrl.voiceMode && input.isNotBlank()) || st.pendingAttachments.isNotEmpty() || hasThreadChips) {
                    val msg = if (voiceCtrl.voiceMode) "" else input
                    input = ""
                    inputCursor = 0
                    autoFollow = true
                    st.queueOrSendMessage(sess.id, msg)
                }
            }
        )

        // Centered Desktop UsageBar pill directly below InputDock
        UsageBarStrip(st = st, live = live, sessSteps = sess.steps.size, stats = sess.stats) {
            showUsageSheet = true
        }
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (isHomeTab && !imeOpen) {
            Spacer(Modifier.height(74.dp))
        }
    }

    ThreadDialogsHost(
        st = st,
        sess = sess,
        userTurns = userTurns,
        visibleMessageLimit = visibleMessageLimit,
        onUpdateVisibleLimit = { visibleMessageLimit = it },
        onDisableAutoFollow = { autoFollow = false },
        listState = listState,
        scope = scope,
        onSetProgrammaticScrolling = { programmaticScrolling = it },
        showMenu = showMenu,
        onDismissMenu = { showMenu = false },
        onOpenRename = { renameText = it; showRename = true },
        showRename = showRename,
        renameText = renameText,
        onRenameTextChange = { renameText = it },
        onDismissRename = { showRename = false },
        showTurnNav = showTurnNav,
        onDismissTurnNav = { showTurnNav = false },
        showUsageSheet = showUsageSheet,
        onDismissUsageSheet = { showUsageSheet = false },
        zh = zh
    )
}
