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
import com.dra.app.vm.AppState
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

    val userTurns = remember(sess.messages) {
        sess.messages.mapIndexedNotNull { idx, msg ->
            if (msg.role == "user") {
                val label = if (msg.isVoiceMessage) {
                    val tr = msg.audioTranscript.replace('\n', ' ').trim()
                    if (tr.isNotBlank()) "[语音 ${msg.audioDurationSec.coerceAtLeast(1)}″] $tr".take(44)
                    else "[语音消息 ${msg.audioDurationSec.coerceAtLeast(1)}″]"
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
        autoFollow
    ) {
        if (autoFollow && !userDragging && !listState.isScrollInProgress && (sess.messages.isNotEmpty() || live.running)) {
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

        // Live chips strip: show only actionable or non-zero items to avoid visual clutter
        val otherRunningIds = st.runningSessionIds.filter { it != sess.id }
        val showChipStrip = live.pendingApproval != null || live.running || st.runningSessionIds.isNotEmpty() ||
            sess.steps.isNotEmpty() || st.fileChanges.isNotEmpty() || sess.todos.isNotEmpty() ||
            userTurns.size >= 3 || sessionJobs.isNotEmpty() || sessionSubs.isNotEmpty()
        if (showChipStrip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                        val starters = if (zh) listOf(
                            "列一下这个工作区里有什么",
                            "把这段内容整理成表格",
                            "帮我查看手机当前界面并给出操作建议",
                            "解析我贴的视频链接"
                        ) else listOf(
                            "List files in this workspace",
                            "Organize this content into a clean table",
                            "Inspect the current phone screen via Accessibility",
                            "Analyze my video URL in depth"
                        )
                        if (!st.hasReadyByokProvider()) {
                            WarmCard(accentBorder = true, onClick = { st.navigate(Route.Models) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SoftIconBadge(Lu.Brain, tint = skin.accent, bg = skin.accentSoft)
                                    Column(Modifier.weight(1f)) {
                                        Txt(
                                            value = if (zh) "欢迎使用 Drawork Open" else "Welcome to Drawork Open",
                                            style = T.bodyBold,
                                            color = skin.ink
                                        )
                                        Txt(
                                            value = if (zh) "开源本地版仅使用你自己的 API Key，点击导入模型配置（支持 OpenAI / DeepSeek / Anthropic / Ollama 等）"
                                            else "Tap to import your own API key (OpenAI, DeepSeek, Anthropic, Ollama, etc.)",
                                            style = T.micro,
                                            color = skin.sub
                                        )
                                    }
                                    Pill(if (zh) "导入 API →" else "Add API →", skin.accent, skin.on)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        WarmCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Txt(value = tr("app_name"), style = T.h3, color = skin.ink, modifier = Modifier.weight(1f))
                                Pill(
                                    text = if (st.devicePerms.accessibilityReady) tr("acc_enabled") else tr("perm_tier"),
                                    bg = if (st.devicePerms.accessibilityReady) skin.ok.copy(0.14f) else skin.card2,
                                    fg = if (st.devicePerms.accessibilityReady) skin.ok else skin.sub
                                ) { st.navigate(Route.Tier) }
                            }
                            Spacer(Modifier.height(4.dp))
                            Txt(
                                value = "${tr("harness_ready_desc")} (${st.activeWorkspace.name})",
                                style = T.cap,
                                color = skin.sub
                            )
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                starters.forEach { sample ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(skin.card2)
                                            .clickable { st.sendMessage(sess.id, sample) }
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Txt(value = sample, style = T.capBold, color = skin.ink2, modifier = Modifier.weight(1f))
                                        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.accent, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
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
                        val parsedUser = remember(m.id, m.content) { parseUserPromptParts(m.content) }
                        val imageAttaches = remember(parsedUser.attachedFiles) {
                            parsedUser.attachedFiles.filter { st.isImageAttachment(it) }
                        }
                        val videoAttaches = remember(parsedUser.attachedFiles) {
                            parsedUser.attachedFiles.filter { st.isVideoAttachment(it) }
                        }
                        val docAttaches = remember(parsedUser.attachedFiles) {
                            parsedUser.attachedFiles.filter { !st.isImageAttachment(it) && !st.isVideoAttachment(it) }
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (imageAttaches.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val thumbSize = if (imageAttaches.size == 1) 156.dp else 94.dp
                                    imageAttaches.forEach { imgPath ->
                                        WorkspaceImageThumbnail(
                                            st = st,
                                            relPath = imgPath,
                                            modifier = Modifier
                                                .size(thumbSize)
                                                .clip(RoundedCornerShape(16.dp))
                                                .border(0.8.dp, skin.hair, RoundedCornerShape(16.dp))
                                        ) { st.imagePreviewPath = imgPath }
                                    }
                                }
                            }
                            if (videoAttaches.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    videoAttaches.forEach { vidPath ->
                                        val vidName = remember(vidPath) { st.attachmentDisplayName(vidPath) }
                                        val vidSz by produceState(initialValue = "", vidPath, st.activeWorkspace.id) {
                                            value = withContext(Dispatchers.IO) {
                                                formatFileSizeLabel(st.attachmentSizeBytes(vidPath))
                                            }
                                        }
                                        Column(
                                            modifier = Modifier
                                                .width(172.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(skin.card)
                                                .border(0.8.dp, skin.hair, RoundedCornerShape(14.dp))
                                                .clickable {
                                                    runCatching {
                                                        val playUri = if (vidPath.startsWith("content://", true)) {
                                                            Uri.parse(vidPath)
                                                        } else {
                                                            val f = com.dra.app.harness.HarnessCore.inside(st.app.workspaces.activeDir(), vidPath)
                                                                ?: throw IllegalStateException("File not found")
                                                            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                                                        }
                                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                                            setDataAndType(playUri, "video/*")
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        ctx.startActivity(intent)
                                                    }.onFailure {
                                                        st.showToast(if (zh) "无法打开本地视频播放器" else "Unable to open video player")
                                                    }
                                                }
                                        ) {
                                            WorkspaceVideoThumbnail(
                                                st = st,
                                                pathOrUri = vidPath,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(100.dp)
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Txt(
                                                    value = vidName,
                                                    style = T.microBold,
                                                    color = skin.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (vidSz.isNotBlank()) {
                                                    Txt(value = vidSz, style = T.nano, color = skin.faint)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (m.isVoiceMessage) {
                                VoiceMessageBubble(
                                    durationSec = m.audioDurationSec,
                                    waveform = m.audioWaveform,
                                    transcript = m.audioTranscript,
                                    audioStatus = m.audioStatus,
                                    isPlaying = st.playingVoiceMsgId == m.id,
                                    playProgress = if (st.playingVoiceMsgId == m.id) st.playingVoiceProgress else 0f,
                                    asrDownloading = st.asrDownloading,
                                    asrDownloadFraction = st.asrDownloadFraction,
                                    zh = zh,
                                    onTogglePlay = { st.togglePlayVoiceMessage(m.id, m.audioPath) },
                                    onCopyTranscript = {
                                        val txt = m.audioTranscript.ifBlank { parsedUser.body.ifBlank { m.content } }
                                        clip.setText(AnnotatedString(txt))
                                        st.showToast(if (zh) "已复制语音转写文字" else "Transcript copied")
                                    },
                                    onRetranscribe = { st.retranscribeVoiceMessage(sess.id, m.id) },
                                    onDownloadAsr = { st.retranscribeVoiceMessage(sess.id, m.id) },
                                    onRecallEdit = if (m.audioTranscript.isNotBlank()) ({ st.recallAndEditUserMessage(sess.id, idx) }) else null
                                )
                            } else if (parsedUser.body.isNotBlank() || docAttaches.isNotEmpty() || parsedUser.reserves.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier.widthIn(max = 316.dp),
                                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                                    color = skin.quote,
                                    border = BorderStroke(0.75.dp, skin.hair),
                                    shadowElevation = if (skin.dark) 0.dp else 1.5.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (parsedUser.body.isNotBlank()) {
                                            Txt(
                                                value = parsedUser.body,
                                                style = T.body.copy(lineHeight = 22.sp),
                                                color = skin.ink
                                            )
                                        }
                                        if (docAttaches.isNotEmpty()) {
                                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                docAttaches.forEach { docPath ->
                                                    val docName = remember(docPath) { st.attachmentDisplayName(docPath) }
                                                    val ext = docName.substringAfterLast('.', "FILE").uppercase().take(4)
                                                    val sz by produceState(initialValue = "", docPath, st.activeWorkspace.id) {
                                                        value = withContext(Dispatchers.IO) {
                                                            formatFileSizeLabel(st.attachmentSizeBytes(docPath))
                                                        }
                                                    }
                                                    Row(
                                                        modifier = Modifier
                                                            .widthIn(min = 170.dp, max = 280.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(skin.card)
                                                            .border(0.65.dp, skin.hair, RoundedCornerShape(10.dp))
                                                            .clickable { st.openWorkspaceFilePreview(docPath) }
                                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(5.dp))
                                                                .background(skin.accentSoft)
                                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                                        ) {
                                                            Txt(value = ext, style = T.nano.copy(fontWeight = FontWeight.Bold), color = skin.accent)
                                                        }
                                                        Spacer(Modifier.width(7.dp))
                                                        Txt(
                                                            value = docName,
                                                            style = T.microBold,
                                                            color = skin.ink,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (sz.isNotBlank()) {
                                                            Spacer(Modifier.width(6.dp))
                                                            Txt(value = sz, style = T.micro, color = skin.faint)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (parsedUser.reserves.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                parsedUser.reserves.forEach { res ->
                                                    Pill(
                                                        text = "📌 ${res.substringAfterLast('/')}",
                                                        bg = skin.card,
                                                        fg = skin.sub,
                                                        border = skin.hair
                                                    )
                                                }
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.align(Alignment.End),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .clickable { st.recallAndEditUserMessage(sess.id, idx) }
                                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Lu.Pencil, contentDescription = "Edit", tint = skin.faint, modifier = Modifier.size(11.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Txt(value = if (zh) "撤回重编" else "Edit", style = T.micro.copy(fontSize = 10.sp), color = skin.faint)
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .clickable {
                                                        clip.setText(AnnotatedString(parsedUser.body.ifBlank { m.content }))
                                                        st.showToast(if (zh) "已复制问题" else "Question copied")
                                                    }
                                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Lu.Copy, contentDescription = "Copy", tint = skin.faint, modifier = Modifier.size(11.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Txt(value = if (zh) "复制" else "Copy", style = T.micro.copy(fontSize = 10.sp), color = skin.faint)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        var showTurnProcess by remember(m.id, st.showThinkingInline) {
                            mutableStateOf(st.showThinkingInline && m.reasoning.isNotBlank())
                        }
                        val isLastAssistant = idx == sess.messages.lastIndex && !live.running && !live.pausedByStop
                        val quickOpts = remember(m.id, isLastAssistant) {
                            if (isLastAssistant) extractQuickOptions(m.content) else emptyList()
                        }

                        Column(Modifier.fillMaxWidth()) {
                            // Dedicated per-turn process card (strictly scoped to THIS turn only — never accumulated across turns)
                            if (m.reasoning.isNotBlank() || m.steps.isNotEmpty()) {
                                val stepErrs = m.steps.count { it.done && !it.ok }
                                val headerTitle = buildString {
                                    if (m.steps.isNotEmpty()) {
                                        append(if (zh) "本轮过程 · ${m.steps.size} 步" else "Turn process · ${m.steps.size} steps")
                                    }
                                    if (m.reasoning.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(if (zh) "思考 ${m.reasoning.length} 字" else "Thought ${m.reasoning.length}")
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(skin.card)
                                        .border(0.7.dp, skin.hair, RoundedCornerShape(12.dp))
                                        .clickable { showTurnProcess = !showTurnProcess }
                                        .padding(horizontal = 11.dp, vertical = 8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        DraPulseDot(
                                            color = if (stepErrs > 0) skin.warn else skin.ok,
                                            size = 6.5.dp,
                                            active = false
                                        )
                                        Txt(
                                            value = headerTitle,
                                            style = T.microBold,
                                            color = skin.sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = if (showTurnProcess) Lu.ChevronDown else Lu.ChevronRight,
                                            contentDescription = null,
                                            tint = skin.faint,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = showTurnProcess) {
                                        Column(
                                            modifier = Modifier.padding(top = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (m.reasoning.isNotBlank()) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(skin.card2)
                                                        .padding(horizontal = 9.dp, vertical = 7.dp)
                                                ) {
                                                    Txt(value = m.reasoning, style = T.micro, color = skin.sub)
                                                }
                                            }
                                            if (m.steps.isNotEmpty()) {
                                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    m.steps.forEach { step ->
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            DraPulseDot(
                                                                color = if (!step.done) skin.accent else if (step.ok) skin.ok else skin.bad,
                                                                size = 5.5.dp,
                                                                active = !step.done
                                                            )
                                                            Spacer(Modifier.width(7.dp))
                                                            Txt(
                                                                value = step.title,
                                                                style = T.microBold,
                                                                color = skin.ink,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            if (step.toolName.isNotBlank()) {
                                                                Txt(
                                                                    value = step.toolName.substringAfterLast("__"),
                                                                    style = T.micro.copy(fontSize = 10.sp),
                                                                    color = skin.faint
                                                                )
                                                            }
                                                        }
                                                        if (step.detail.isNotBlank()) {
                                                            Txt(
                                                                value = step.detail.take(180),
                                                                style = T.micro,
                                                                color = skin.sub,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.padding(start = 13.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }

                            MarkdownBody(
                                text = m.content,
                                stylePreset = st.replyStylePreset,
                                onCopied = { st.showToast(if (zh) "已复制" else "Copied") },
                                onOpenUrl = { url -> st.openMiniBrowser(url) },
                                onOpenCodePreview = { lang, code ->
                                    val ext = if (lang == "svg") "svg" else "html"
                                    val previewFile = ".dra_preview/snippet_${System.currentTimeMillis() % 10000}.$ext"
                                    scope.launch(Dispatchers.IO) {
                                        val content = when (lang) {
                                            "mermaid" -> buildOfflineMermaidPreviewHtml(code, skin.dark)
                                            "chart", "echarts", "plot" -> buildOfflineChartPreviewHtml(code, skin.dark, zh)
                                            else -> code
                                        }
                                        st.app.workspaces.nodeFor(previewFile)?.put(content, append = false)
                                        withContext(Dispatchers.Main) {
                                            st.openMiniBrowser(previewFile, if (zh) "代码预览.$ext" else "Preview.$ext")
                                        }
                                    }
                                }
                            )

                            val urlsInReply = remember(m.id, m.content) { extractMessageUrls(m.content) }
                            if (urlsInReply.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    urlsInReply.forEach { link ->
                                        Pill(
                                            text = "🌐 ${link.removePrefix("https://").removePrefix("http://").take(28)}",
                                            bg = skin.card2,
                                            fg = skin.ink,
                                            border = skin.hair
                                        ) {
                                            st.openMiniBrowser(link)
                                        }
                                    }
                                }
                            }

                            if (m.fileChanges.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                val canRollbackTurn by produceState(
                                    initialValue = false,
                                    m.checkpointId,
                                    m.checkpointRolledBack,
                                    st.fileChanges.size
                                ) {
                                    value = if (m.checkpointId.isNotBlank() && !m.checkpointRolledBack) {
                                        withContext(Dispatchers.IO) { st.hasTurnCheckpoint(m.checkpointId) }
                                    } else false
                                }
                                TurnFileChangesCard(
                                    st = st,
                                    changes = m.fileChanges,
                                    zh = zh,
                                    defaultExpanded = isLastAssistant,
                                    canRollback = canRollbackTurn,
                                    rolledBack = m.checkpointRolledBack,
                                    onRollback = {
                                        st.rollbackTurnCheckpoint(sess.id, m.id, m.checkpointId)
                                    },
                                    onPreview = { fc -> st.openMiniBrowser(fc.path, fc.path.substringAfterLast('/')) },
                                    onOpenAppFolder = { fc -> st.openFolderInApp(fc.path) },
                                    onOpenSystemFolder = { fc -> st.openFolderInSystem(fc.path) }
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            val isSpeakingThis = st.speakingMsgId == m.id
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (isSpeakingThis) skin.accentSoft else Color.Transparent)
                                        .clickable { st.toggleSpeakMessage(m.id, m.content, zh) }
                                        .padding(horizontal = if (isSpeakingThis) 7.dp else 2.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSpeakingThis) Lu.Square else Lu.Volume2,
                                        contentDescription = if (isSpeakingThis) "Stop reading" else "Read aloud",
                                        tint = if (isSpeakingThis) skin.accent else skin.sub,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Txt(
                                        value = if (isSpeakingThis) (if (zh) "停读" else "Stop") else (if (zh) "朗读" else "Speak"),
                                        style = T.microBold,
                                        color = if (isSpeakingThis) skin.accent else skin.sub
                                    )
                                }
                                SubtleTurnAction(if (zh) "复制" else "Copy") {
                                    clip.setText(AnnotatedString(m.content))
                                    st.showToast(if (zh) "已复制回复" else "Copied reply")
                                }
                                SubtleTurnAction(if (zh) "导长图" else "Image") {
                                    scope.launch(Dispatchers.IO) {
                                        val res = ShareExportEngine.exportReplyLongImageAndShare(ctx, sess.title, m.content, st.replyStylePreset, skin.dark)
                                        withContext(Dispatchers.Main) {
                                            res.onSuccess { st.showToast(if (zh) "已保存相册并打开分享" else "Saved & sharing image") }
                                                .onFailure { st.showToast(it.message ?: if (zh) "导出失败" else "Export failed") }
                                        }
                                    }
                                }
                                SubtleTurnAction(if (zh) "导 PDF" else "PDF") {
                                    scope.launch(Dispatchers.IO) {
                                        val res = ShareExportEngine.exportReplyPdfAndShare(ctx, sess.title, m.content)
                                        withContext(Dispatchers.Main) {
                                            res.onFailure { st.showToast(it.message ?: if (zh) "PDF 导出失败" else "PDF export failed") }
                                        }
                                    }
                                }
                                val isInterrupted = m.content.contains("输出因网络波动中断") ||
                                    m.content.contains("任务中断（") ||
                                    m.content.contains("未返回有效正文") ||
                                    m.content.contains("未输出正文") ||
                                    m.content.contains("未补充最终文字总结") ||
                                    m.content.startsWith("Error:")
                                if (isInterrupted && !live.running) {
                                    Pill(
                                        text = if (zh) "继续执行" else "Continue",
                                        bg = skin.accentSoft,
                                        fg = skin.accent
                                    ) {
                                        st.sendMessage(
                                            sess.id,
                                            if (zh) "请紧接上一轮已完成的内容继续执行并补全剩余结果，不要重复已经输出的部分。"
                                            else "Please continue seamlessly from where the previous response was interrupted without repeating completed parts."
                                        )
                                    }
                                }
                                SubtleTurnAction(tr("retry")) {
                                    st.retryFromMessage(sess.id, idx)
                                }
                                SubtleTurnAction(tr("fork")) {
                                    st.forkAtMessage(sess.id, idx)
                                }
                                SubtleTurnAction(tr("save_memory")) {
                                    st.saveMemory(sess.title, m.content.take(500), pinned = false)
                                    st.showToast(if (zh) "已存入记忆" else "Saved to memory")
                                }
                            }

                            if (quickOpts.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    quickOpts.forEach { opt ->
                                        Pill(
                                            text = opt,
                                            bg = skin.accentSoft,
                                            fg = skin.accent,
                                            border = skin.accent.copy(0.28f)
                                        ) { st.sendMessage(sess.id, opt) }
                                    }
                                }
                            }
                        }
                    }
                }

                // Inline Background Jobs & Subagents directly inside conversation
                if (sessionJobs.isNotEmpty() || sessionSubs.isNotEmpty()) {
                    item("inline_jobs_agents") {
                        val runningCnt = sessionJobs.count { it.status == "running" } + sessionSubs.count { it.status == "running" }
                        if (!st.hasReadyByokProvider()) {
                            WarmCard(accentBorder = true, onClick = { st.navigate(Route.Models) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SoftIconBadge(Lu.Brain, tint = skin.accent, bg = skin.accentSoft)
                                    Column(Modifier.weight(1f)) {
                                        Txt(
                                            value = if (zh) "欢迎使用 Drawork Open" else "Welcome to Drawork Open",
                                            style = T.bodyBold,
                                            color = skin.ink
                                        )
                                        Txt(
                                            value = if (zh) "开源本地版仅使用你自己的 API Key，点击导入模型配置（支持 OpenAI / DeepSeek / Anthropic / Ollama 等）"
                                            else "Tap to import your own API key (OpenAI, DeepSeek, Anthropic, Ollama, etc.)",
                                            style = T.micro,
                                            color = skin.sub
                                        )
                                    }
                                    Pill(if (zh) "导入 API →" else "Add API →", skin.accent, skin.on)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        WarmCard {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { jobsAgentsExpanded = !jobsAgentsExpanded },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (runningCnt > 0) {
                                    DraSpinRing(size = 12.dp, color = skin.accent, strokeWidth = 1.8.dp)
                                } else {
                                    DraPulseDot(color = skin.ok, size = 7.dp, active = false)
                                }
                                Spacer(Modifier.width(7.dp))
                                Txt(
                                    value = if (zh) "后台任务 (${sessionJobs.size}) · 子代理 (${sessionSubs.size})" else "Jobs (${sessionJobs.size}) · Subagents (${sessionSubs.size})",
                                    style = T.capBold,
                                    color = skin.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                Pill(
                                    text = if (showAllSessionTasks) (if (zh) "全部" else "All") else (if (zh) "本会话" else "Session"),
                                    bg = skin.card2,
                                    fg = skin.sub
                                ) { showAllSessionTasks = !showAllSessionTasks }
                                Spacer(Modifier.width(6.dp))
                                Txt(
                                    value = if (jobsAgentsExpanded) (if (zh) "收起" else "Collapse") else (if (zh) "展开" else "Expand"),
                                    style = T.micro,
                                    color = skin.accent
                                )
                            }

                            if (jobsAgentsExpanded) {
                                Spacer(Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    sessionSubs.take(8).forEach { sub ->
                                        val statusColor = when (sub.status) {
                                            "running" -> skin.accent
                                            "done" -> skin.ok
                                            "stopped" -> skin.warn
                                            else -> skin.bad
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(skin.card2)
                                                .border(0.75.dp, skin.hair, RoundedCornerShape(10.dp))
                                                .clickable { st.openSubagentDrawer(sub.id) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                DraPulseDot(color = statusColor, size = 6.dp, active = sub.status == "running")
                                                Txt(
                                                    value = sub.displayName,
                                                    style = T.microBold,
                                                    color = skin.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (sub.steps.isNotEmpty()) {
                                                    Txt(
                                                        value = if (zh) "${sub.steps.size}步" else "${sub.steps.size}s",
                                                        style = T.micro,
                                                        color = skin.faint
                                                    )
                                                }
                                                Pill(
                                                    text = when (sub.status) {
                                                        "running" -> if (zh) "执行中" else "Running"
                                                        "done" -> if (zh) "完成" else "Done"
                                                        "stopped" -> if (zh) "已停" else "Stopped"
                                                        else -> if (zh) "异常" else "Error"
                                                    },
                                                    bg = statusColor.copy(0.14f),
                                                    fg = statusColor
                                                )
                                                Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(13.dp))
                                            }
                                            if (sub.prompt.isNotBlank()) {
                                                Spacer(Modifier.height(3.dp))
                                                Txt(
                                                    value = sub.prompt,
                                                    style = T.micro,
                                                    color = skin.sub,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    sessionJobs.take(8).forEach { job ->
                                        val stColor = when (job.status) {
                                            "running" -> skin.accent
                                            "done" -> skin.ok
                                            else -> skin.bad
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(skin.card2)
                                                .border(0.75.dp, skin.hair, RoundedCornerShape(10.dp))
                                                .clickable { st.openBgJobDrawer(job.id) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                DraPulseDot(color = stColor, size = 6.dp, active = job.status == "running")
                                                Txt(
                                                    value = "${if (zh) "后台任务" else "Job"} · ${job.cmd}",
                                                    style = T.microBold,
                                                    color = skin.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (job.status == "running") {
                                                    Pill(
                                                        text = if (zh) "终止" else "Stop",
                                                        bg = skin.bad.copy(0.14f),
                                                        fg = skin.bad
                                                    ) { st.killJob(job.id) }
                                                }
                                                Pill(
                                                    text = job.exitCode?.let { "${job.status} ($it)" } ?: job.status,
                                                    bg = stColor.copy(0.14f),
                                                    fg = stColor
                                                )
                                                Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(13.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Inline Video FastLook & Progress Cards (Desktop Stream.jsx + VideoProgress.jsx parity)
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

                // Streaming active assistant reply + per-turn live process card
                if (live.running) {
                    item("streaming_turn") {
                        Column(Modifier.fillMaxWidth()) {
                            if (!videoRunningInThisSession) {
                                val turnSteps = live.currentTurnSteps
                                val activeStepLabel = turnSteps.lastOrNull()?.title.orEmpty()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(skin.card)
                                        .border(0.75.dp, skin.accent.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                        .clickable {
                                            processExpanded = !processExpanded
                                            if (processExpanded) autoFollow = false
                                        }
                                        .padding(horizontal = 11.dp, vertical = 9.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                                        Column(Modifier.weight(1f)) {
                                            Txt(
                                                value = if (turnSteps.isNotEmpty()) {
                                                    (if (zh) "本轮执行中 · ${turnSteps.size} 步" else "Turn running · ${turnSteps.size} steps") + " · ${formatHms(liveElapsedSec, zh)}"
                                                } else if (live.streamingText.isBlank()) {
                                                    (if (zh) "正在思考…" else "Thinking…") + " ${formatHms(liveElapsedSec, zh)}"
                                                } else {
                                                    "${tr("working")} · ${formatHms(liveElapsedSec, zh)}"
                                                },
                                                style = T.microBold,
                                                color = skin.accent
                                            )
                                            if (activeStepLabel.isNotBlank()) {
                                                Txt(
                                                    value = activeStepLabel,
                                                    style = T.micro,
                                                    color = skin.sub,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Pill(tr("stop"), skin.bad.copy(0.12f), skin.bad) { st.stopTurn(sess.id) }
                                    }
                                    if (turnSteps.isNotEmpty() && (processExpanded || st.showProcessInline)) {
                                        Spacer(Modifier.height(7.dp))
                                        val visibleTurnSteps = if (processExpanded) turnSteps else turnSteps.takeLast(3)
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            visibleTurnSteps.forEach { step ->
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    DraPulseDot(
                                                        color = if (!step.done) skin.accent else if (step.ok) skin.ok else skin.bad,
                                                        size = 5.5.dp,
                                                        active = !step.done
                                                    )
                                                    Spacer(Modifier.width(7.dp))
                                                    Txt(
                                                        value = step.title,
                                                        style = T.micro,
                                                        color = skin.ink2,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (live.streamingReasoning.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Pill(
                                    text = if (st.showThinkingInline) tr("hide_thought") else "${tr("thought_label")} (${live.streamingReasoning.length})",
                                    bg = skin.card2,
                                    fg = skin.sub
                                ) { st.toggleThinkingInline() }
                                AnimatedVisibility(
                                    visible = st.showThinkingInline,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column {
                                        Spacer(Modifier.height(6.dp))
                                        QuoteCard { Txt(value = live.streamingReasoning.takeLast(800), style = T.cap, color = skin.sub) }
                                    }
                                }
                            }
                            if (live.streamingText.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                MarkdownBody(
                                    text = live.streamingText,
                                    stylePreset = st.replyStylePreset,
                                    selectable = false,
                                    onOpenUrl = { url -> st.openMiniBrowser(url) }
                                )
                                if (live.running) {
                                    Spacer(Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        DraStreamingCursor()
                                        Txt(
                                            value = if (zh) "生成中…" else "Generating…",
                                            style = T.nano,
                                            color = skin.faint
                                        )
                                    }
                                }
                            } else if (!videoRunningInThisSession) {
                                Spacer(Modifier.height(10.dp))
                                DraSessionSkeleton()
                            }
                        }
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

    if (showMenu) {
        AlertDialog(
            onDismissRequest = { showMenu = false },
            containerColor = skin.card,
            title = { Txt(value = sess.title, style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(tr("rename"), Modifier.fillMaxWidth()) {
                        showMenu = false; renameText = sess.title; showRename = true
                    }
                    OutlineBtn(if (zh) "打开任务看板" else "Open Task Board", Modifier.fillMaxWidth()) {
                        showMenu = false; st.navigate(Route.Home(1))
                    }
                    OutlineBtn(tr("working"), Modifier.fillMaxWidth()) { showMenu = false; st.navigate(Route.Process) }
                    OutlineBtn(tr("changes"), Modifier.fillMaxWidth()) { showMenu = false; st.navigate(Route.Files) }
                    OutlineBtn(if (zh) "Git 管理器（本会话）" else "Git Manager (Session)", Modifier.fillMaxWidth()) {
                        showMenu = false
                        st.navigate(Route.GitManager(sess.id))
                    }
                    OutlineBtn(if (zh) "内置调试小窗浏览器" else "Floating Mini Browser", Modifier.fillMaxWidth()) {
                        showMenu = false
                        val htmlCandidate = st.fileChanges.firstOrNull {
                            it.status != "D" && (it.path.endsWith(".html", true) || it.path.endsWith(".htm", true))
                        }?.path ?: "about:blank"
                        st.openMiniBrowser(htmlCandidate)
                    }
                    OutlineBtn(tr("preview"), Modifier.fillMaxWidth()) { showMenu = false; st.navigate(Route.Preview) }
                    OutlineBtn(tr("fork"), Modifier.fillMaxWidth()) { showMenu = false; st.forkSession(sess.id) }
                    OutlineBtn(tr("perm_tier"), Modifier.fillMaxWidth()) { showMenu = false; st.navigate(Route.Tier) }
                }
            },
            confirmButton = { OutlineBtn(tr("cancel")) { showMenu = false } }
        )
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = skin.card,
            title = { Txt(value = tr("rename"), style = T.h2, color = skin.ink) },
            text = { WarmInput(value = renameText, onValueChange = { renameText = it }, placeholder = sess.title) },
            confirmButton = {
                SolidBtn(tr("save")) {
                    st.renameSession(sess.id, renameText)
                    showRename = false
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showRename = false } }
        )
    }

    if (showTurnNav) {
        AlertDialog(
            onDismissRequest = { showTurnNav = false },
            containerColor = skin.card,
            title = { Txt(value = tr("turn_nav"), style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    userTurns.forEachIndexed { turnNo, (msgIdx, preview) ->
                        WarmCard(onClick = {
                            showTurnNav = false
                            autoFollow = false
                            val totalMsgs = sess.messages.size
                            val neededLimit = (totalMsgs - msgIdx + 4).coerceAtLeast(visibleMessageLimit)
                            val expanded = neededLimit > visibleMessageLimit
                            if (expanded) visibleMessageLimit = neededLimit
                            val newStartIdx = (totalMsgs - neededLimit).coerceAtLeast(0)
                            val headerOffset = if (newStartIdx > 0) 1 else 0
                            val targetListIdx = (msgIdx - newStartIdx + headerOffset).coerceAtLeast(0)
                            scope.launch {
                                if (expanded) delay(36)
                                programmaticScrolling = true
                                try {
                                    runCatching { listState.animateScrollToItem(targetListIdx) }
                                } finally {
                                    programmaticScrolling = false
                                }
                            }
                        }) {
                            Txt(value = "#${turnNo + 1} · $preview", style = T.capBold, color = skin.ink)
                        }
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("cancel")) { showTurnNav = false } }
        )
    }

    if (showUsageSheet) {
        LaunchedEffect(Unit) {
            st.refresh7DayUsageTrend()
        }
        val effCtx = st.effectiveContextWindow()
        val ctxDisplay = if (effCtx <= 0) tr("unlimited") else ModelCap.capPretty(effCtx)
        val cacheBasePrompt = if (sess.stats.totalPromptTokens > 0) sess.stats.totalPromptTokens else sess.stats.promptTokens
        val cacheHits = if (sess.stats.totalCachedTokens > 0) sess.stats.totalCachedTokens else sess.stats.cachedTokens
        val cachePct = if (cacheBasePrompt > 0 && cacheHits > 0) {
            ((cacheHits * 100.0) / cacheBasePrompt).toInt().coerceIn(0, 100)
        } else 0
        val lastOut = if (sess.stats.lastCompletionTokens > 0) sess.stats.lastCompletionTokens else sess.stats.completionTokens
        val speedDenomMs = when {
            sess.stats.lastGenMs > 0L && lastOut > 0 -> sess.stats.lastGenMs
            sess.stats.elapsedMs > 0L && lastOut > 0 -> sess.stats.elapsedMs
            else -> 0L
        }
        val pureTps = if (speedDenomMs > 0L) (lastOut * 1000.0 / speedDenomMs) else 0.0
        AlertDialog(
            onDismissRequest = { showUsageSheet = false },
            containerColor = skin.card,
            title = { Txt(value = tr("usage_detail"), style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Txt(
                        value = "${tr("model_label")}: ${st.activeModelDisplayLabel()}",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Txt(
                        value = if (zh)
                            "上轮输入: ${ModelCap.formatTok(sess.stats.promptTokens)} · 上轮输出: ${ModelCap.formatTok(lastOut)} tok"
                        else
                            "Last Prompt: ${ModelCap.formatTok(sess.stats.promptTokens)} · Output: ${ModelCap.formatTok(lastOut)} tok",
                        style = T.cap,
                        color = skin.sub
                    )
                    Txt(
                        value = if (zh)
                            "本会话累计: ${ModelCap.formatTok(sess.stats.totalTokens)} tok · 缓存命中: $cachePct% (${ModelCap.formatTok(cacheHits)})"
                        else
                            "Session Total: ${ModelCap.formatTok(sess.stats.totalTokens)} tok · Cache hit: $cachePct% (${ModelCap.formatTok(cacheHits)})",
                        style = T.cap,
                        color = skin.sub
                    )
                    Txt(
                        value = if (zh)
                            "${tr("ctx_window")}: $ctxDisplay · ${sess.stats.turnsCount} 轮 · ${sess.steps.size} 步"
                        else
                            "${tr("ctx_window")}: $ctxDisplay · Turns: ${sess.stats.turnsCount} · Steps: ${sess.steps.size}",
                        style = T.cap,
                        color = skin.sub
                    )
                    if (speedDenomMs > 0L || sess.stats.ttftMs > 0L) {
                        val speedStr = if (pureTps > 0.0) "%.1f tok/s".format(pureTps) else "--"
                        val ttftStr = if (sess.stats.ttftMs > 0L) "${sess.stats.ttftMs}ms" else "--"
                        val genTag = if (sess.stats.lastGenMs > 0L) (if (zh) "纯生成速度" else "Gen speed") else (if (zh) "平均速度" else "Speed")
                        Txt(
                            value = "TTFT: $ttftStr · $genTag: $speedStr",
                            style = T.cap,
                            color = skin.sub
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    SevenDayUsageTrendCard(
                        bars = st.dailyUsageBars,
                        loading = st.usageTrendLoading,
                        zh = zh
                    )
                }
            },
            confirmButton = { OutlineBtn(tr("confirm")) { showUsageSheet = false } }
        )
    }
}

@Composable
private fun SevenDayUsageTrendCard(
    bars: List<com.dra.app.harness.DailyUsageBar>,
    loading: Boolean,
    zh: Boolean
) {
    val skin = LocalSkin.current
    val totalTurns = bars.sumOf { it.turns }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(skin.card2)
            .border(0.75.dp, skin.hair, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Txt(
                value = if (zh) "近 7 天活跃趋势" else "7-Day Activity Trend",
                style = T.microBold,
                color = skin.ink,
                modifier = Modifier.weight(1f)
            )
            Txt(
                value = if (loading) (if (zh) "同步中…" else "Syncing…")
                else if (zh) "共 $totalTurns 轮" else "$totalTurns turns",
                style = T.micro,
                color = skin.sub
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            val displayBars = if (bars.size == 7) bars else bars.takeLast(7)
            displayBars.forEachIndexed { idx, day ->
                val isToday = idx == displayBars.lastIndex
                val frac = (day.activityPct / 100f).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    if (day.turns > 0) {
                        Txt(
                            value = "${day.turns}",
                            style = T.micro.copy(fontSize = 9.sp),
                            color = if (isToday) skin.accent else skin.faint,
                            maxLines = 1
                        )
                    } else {
                        Spacer(Modifier.height(12.dp))
                    }
                    Spacer(Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(skin.card.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (frac > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(frac.coerceAtLeast(0.12f))
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isToday) skin.accent else skin.accent.copy(alpha = 0.42f))
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Txt(
                        value = if (isToday && zh) "今天" else day.label.takeLast(5),
                        style = T.micro.copy(fontSize = 9.sp, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal),
                        color = if (isToday) skin.ink else skin.faint,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageBarStrip(
    st: AppState,
    live: com.dra.app.vm.SessionLiveState,
    sessSteps: Int,
    stats: com.dra.app.data.local.SessionStats,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val effCtx = st.effectiveContextWindow()
    val viewUsageText = tr("view_usage")
    var liveNowMs by remember(live.running, live.streamFirstTokAt) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(live.running, live.streamFirstTokAt) {
        if (live.running && live.streamFirstTokAt > 0L) {
            while (live.running) {
                liveNowMs = System.currentTimeMillis()
                delay(400)
            }
        }
    }
    val liveTps = if (live.running && live.streamFirstTokAt > 0L && live.streamEstTokens > 0) {
        val elapsed = (liveNowMs - live.streamFirstTokAt).coerceAtLeast(180L)
        (live.streamEstTokens * 1000.0 / elapsed).toInt().coerceIn(1, 999)
    } else 0
    val lastOut = if (stats.lastCompletionTokens > 0) stats.lastCompletionTokens else stats.completionTokens
    val lastTps = when {
        stats.lastGenMs > 0L && lastOut > 0 -> (lastOut * 1000.0 / stats.lastGenMs).toInt()
        stats.elapsedMs > 0L && lastOut > 0 -> (lastOut * 1000.0 / stats.elapsedMs).toInt()
        else -> 0
    }
    val summary = buildString {
        if (sessSteps > 0) append(if (zh) "$sessSteps 步 · " else "$sessSteps steps · ")
        if (liveTps > 0) {
            append("$liveTps tok/s · ")
        } else if (lastTps > 0) {
            append("$lastTps tok/s · ")
        }
        val tot = stats.totalTokens + if (live.running) live.streamEstTokens else 0
        append(if (tot > 0) "${ModelCap.formatTok(tot)} tok" else "0 tok")
        if (effCtx > 0 && stats.promptTokens > 0) {
            val pct = ((stats.promptTokens * 100.0) / effCtx).toInt().coerceIn(1, 100)
            append(" · $pct%/${ModelCap.capPretty(effCtx)}")
        } else if (effCtx > 0) {
            append(" · ${ModelCap.capPretty(effCtx)}")
        }
        append(" · $viewUsageText")
    }
    val ctxRatio = if (effCtx > 0 && stats.promptTokens > 0) {
        (stats.promptTokens.toFloat() / effCtx.toFloat()).coerceIn(0.04f, 1f)
    } else null
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 2.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(if (liveTps > 0) skin.accentSoft.copy(alpha = 0.72f) else skin.card2)
                .border(0.7.dp, if (liveTps > 0) skin.accent.copy(alpha = 0.35f) else skin.hair, RoundedCornerShape(99.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (liveTps > 0) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(skin.accent)
                )
            } else if (ctxRatio != null) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(skin.hair2)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(ctxRatio)
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (ctxRatio > 0.8f) skin.warn else skin.accent)
                    )
                }
            }
            Txt(
                value = summary,
                style = T.micro,
                color = if (liveTps > 0) skin.accent else skin.sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Lu.ChevronRight,
                contentDescription = null,
                tint = if (liveTps > 0) skin.accent else skin.faint,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

/**
 * 04 Approval — High-emphasis confirmation screen matching `mockups/v5` Screen 04 1:1.
 */
@Composable
fun ApprovalScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val req = st.pendingApproval

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("pending_approval"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = if (req != null) "1" else "0"
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (req == null) {
                WarmCard {
                    Txt(
                        value = if (zh) "当前没有待审批操作" else "No pending approvals right now.",
                        style = T.body,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlineBtn(tr("perm_tier")) { st.navigate(Route.Tier) }
                }
            } else {
                QuoteCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lu.ShieldAlert, contentDescription = null, tint = skin.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Txt(value = "${req.tool} · ${req.act}", style = T.capBold, color = skin.accent)
                    }
                    Spacer(Modifier.height(4.dp))
                    Txt(value = tr("tier_guarded_desc"), style = T.cap, color = skin.sub)
                }

                WarmCard(accentBorder = true) {
                    Txt(value = req.title, style = T.h2, color = skin.ink)
                    if (req.paths.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        req.paths.forEach { p ->
                            Pill(text = p, bg = skin.card2, fg = skin.ink)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(skin.card2)
                            .padding(10.dp)
                    ) {
                        Txt(
                            value = req.previewDiff.ifBlank { req.detail },
                            style = T.mono,
                            color = skin.ink2
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineBtn(tr("deny"), Modifier.weight(1f), fg = skin.bad) {
                            st.resolveApproval(ApprovalOutcome.DENY)
                        }
                        SolidBtn(tr("allow_once"), Modifier.weight(1.2f)) {
                            st.resolveApproval(ApprovalOutcome.ALLOW_ONCE)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlineBtn(tr("allow_session"), Modifier.fillMaxWidth()) {
                        st.resolveApproval(ApprovalOutcome.ALLOW_TOOL_SESSION)
                    }
                }
            }
        }
    }
}

/**
 * 05 Process — Per-turn grouped execution timeline (each turn isolated instead of piled together).
 */
@Composable
fun ProcessScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val sess = st.currentSession()
    val live = st.liveOf(sess.id)
    val sessRunning = st.isSessionRunning(sess.id)

    data class TurnGroup(val label: String, val liveNow: Boolean, val steps: List<com.dra.app.harness.ProcessStep>)

    val turnGroups = remember(sess.messages, sess.steps, live.running, live.currentTurnSteps, zh) {
        val out = ArrayList<TurnGroup>()
        if (live.running && live.currentTurnSteps.isNotEmpty()) {
            out.add(TurnGroup(if (zh) "当前进行中的轮次" else "Active Turn", true, live.currentTurnSteps))
        }
        val msgTurns = sess.messages.filter { it.role == "assistant" && it.steps.isNotEmpty() }
        if (msgTurns.isNotEmpty()) {
            msgTurns.reversed().forEachIndexed { idx, msg ->
                val turnNum = msgTurns.size - idx
                val titleHint = msg.content.lineSequence().firstOrNull { it.isNotBlank() }?.take(26).orEmpty()
                val label = if (zh) "第 $turnNum 轮" + (if (titleHint.isNotBlank()) " · $titleHint" else "")
                else "Turn #$turnNum" + (if (titleHint.isNotBlank()) " · $titleHint" else "")
                out.add(TurnGroup(label, false, msg.steps))
            }
        } else if (sess.steps.isNotEmpty()) {
            // Legacy fallback: group by turnId if present
            val grouped = sess.steps.groupBy { it.turnId.ifBlank { "legacy" } }.entries.toList().reversed()
            grouped.forEachIndexed { i, (_, list) ->
                val n = grouped.size - i
                out.add(TurnGroup(if (zh) "第 $n 轮 (${list.size} 步)" else "Turn #$n (${list.size})", false, list))
            }
        }
        out
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "按轮执行过程" else tr("working"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = if (sessRunning) "LIVE" else "${turnGroups.size}"
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (turnGroups.isEmpty()) {
                item {
                    WarmCard {
                        Txt(
                            value = if (zh) "当前会话暂无工具执行过程。" else "No tool executions recorded in this session yet.",
                            style = T.body,
                            color = skin.sub
                        )
                    }
                }
            }
            itemsIndexed(turnGroups, key = { i, g -> "tg_${i}_${g.label}" }) { gIdx, group ->
                var groupOpen by remember(group.label) { mutableStateOf(gIdx == 0) }
                WarmCard(accentBorder = group.liveNow) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { groupOpen = !groupOpen },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (group.liveNow) {
                            DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                        } else {
                            DraPulseDot(
                                color = if (group.steps.any { it.done && !it.ok }) skin.warn else skin.ok,
                                size = 7.dp,
                                active = false
                            )
                        }
                        Txt(
                            value = group.label,
                            style = T.capBold,
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Pill(
                            text = if (zh) "${group.steps.size} 步" else "${group.steps.size}",
                            bg = if (group.liveNow) skin.accentSoft else skin.card2,
                            fg = if (group.liveNow) skin.accent else skin.sub
                        )
                        Icon(
                            imageVector = if (groupOpen) Lu.ChevronDown else Lu.ChevronRight,
                            contentDescription = null,
                            tint = skin.faint,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    AnimatedVisibility(visible = groupOpen) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            group.steps.forEach { step ->
                                var detailOpen by remember(step.id) { mutableStateOf(false) }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(skin.card2)
                                        .clickable { detailOpen = !detailOpen }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        !step.done -> skin.accent
                                                        step.ok -> skin.ok
                                                        else -> skin.bad
                                                    }
                                                )
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Txt(
                                            value = step.title,
                                            style = T.microBold,
                                            color = skin.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (step.toolName.isNotBlank()) {
                                            Txt(
                                                value = step.toolName.substringAfterLast("__"),
                                                style = T.micro.copy(fontSize = 10.sp),
                                                color = skin.faint
                                            )
                                        }
                                    }
                                    if (detailOpen && step.detail.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(skin.paper)
                                                .padding(8.dp)
                                        ) {
                                            Txt(value = step.detail, style = T.mono, color = skin.sub)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtleTurnAction(label: String, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Txt(
        value = label,
        style = T.microBold,
        color = skin.faint,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp)
    )
}

private val URL_EXTRACT_REGEX = Regex("""https?://[^\s\)\]>\"'<>`]+""")

private fun extractMessageUrls(text: String): List<String> =
    URL_EXTRACT_REGEX.findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':', '!') }
        .distinct()
        .take(3)
        .toList()

private fun classifyOutputFileKind(path: String): String {
    val ext = path.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "png", "jpg", "jpeg", "webp", "gif" -> "image"
        "mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi" -> "video"
        "html", "htm", "svg" -> "web"
        "csv", "tsv", "xlsx", "xls" -> "table"
        "md", "pdf", "docx", "doc", "txt" -> "doc"
        else -> "code"
    }
}

@Composable
private fun TurnFileChangesCard(
    st: AppState,
    changes: List<TurnFileChange>,
    zh: Boolean,
    defaultExpanded: Boolean,
    canRollback: Boolean = false,
    rolledBack: Boolean = false,
    onRollback: (() -> Unit)? = null,
    onPreview: (TurnFileChange) -> Unit,
    onOpenAppFolder: (TurnFileChange) -> Unit,
    onOpenSystemFolder: (TurnFileChange) -> Unit
) {
    val skin = LocalSkin.current
    var expanded by remember(changes) { mutableStateOf(defaultExpanded) }
    var expandedDiffPath by remember(changes) { mutableStateOf<String?>(null) }
    var confirmRollback by remember(changes) { mutableStateOf(false) }

    val imageFiles = remember(changes) { changes.filter { it.op != "delete" && classifyOutputFileKind(it.path) == "image" } }
    val otherFiles = remember(changes) { changes.filter { it.op == "delete" || classifyOutputFileKind(it.path) != "image" } }

    val creates = changes.count { it.op == "create" }
    val edits = changes.count { it.op == "modify" }
    val deletes = changes.count { it.op == "delete" }
    val summaryParts = buildList {
        if (creates > 0) add(if (zh) "+$creates 新增" else "+$creates added")
        if (edits > 0) add(if (zh) "~$edits 修改" else "~$edits modified")
        if (deletes > 0) add(if (zh) "-$deletes 删除" else "-$deletes deleted")
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(skin.card)
            .border(0.8.dp, skin.hair, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Lu.FileCode, contentDescription = null, tint = skin.accent, modifier = Modifier.size(16.dp))
            Txt(
                value = if (zh) "本轮产出文件 (${changes.size})" else "Turn outputs (${changes.size})",
                style = T.capBold,
                color = skin.ink,
                modifier = Modifier.weight(1f)
            )
            if (rolledBack) {
                Pill(
                    text = if (zh) "已回滚" else "Reverted",
                    bg = skin.card2,
                    fg = skin.faint
                )
            } else if (canRollback && onRollback != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(skin.bad.copy(alpha = 0.10f))
                        .border(0.7.dp, skin.bad.copy(alpha = 0.28f), RoundedCornerShape(99.dp))
                        .clickable { confirmRollback = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Lu.RotateCcw, contentDescription = "Rollback", tint = skin.bad, modifier = Modifier.size(11.dp))
                    Txt(
                        value = if (zh) "回滚本轮" else "Rollback",
                        style = T.microBold,
                        color = skin.bad
                    )
                }
            } else if (summaryParts.isNotBlank()) {
                Txt(value = summaryParts, style = T.micro, color = skin.sub)
            }
            Icon(
                imageVector = if (expanded) Lu.ChevronDown else Lu.ChevronRight,
                contentDescription = null,
                tint = skin.faint,
                modifier = Modifier.size(14.dp)
            )
        }

        if (confirmRollback && onRollback != null) {
            AlertDialog(
                onDismissRequest = { confirmRollback = false },
                containerColor = skin.card,
                title = { Txt(value = if (zh) "回滚本轮文件改动？" else "Rollback Turn File Changes?", style = T.h3, color = skin.ink) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Txt(
                            value = if (zh) "以下 ${changes.size} 个文件将恢复为本轮执行前的状态（本轮新建的文件将被移除）："
                            else "${changes.size} file(s) will be restored to their pre-turn state:",
                            style = T.cap,
                            color = skin.sub
                        )
                        changes.take(8).forEach { fc ->
                            val tag = when (fc.op) {
                                "create" -> if (zh) "删除新建" else "Delete"
                                "delete" -> if (zh) "恢复已删" else "Restore"
                                else -> if (zh) "还原内容" else "Revert"
                            }
                            Txt(value = "• [$tag] ${fc.path}", style = T.mono, color = skin.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                confirmButton = {
                    SolidBtn(if (zh) "确认回滚" else "Rollback") {
                        confirmRollback = false
                        onRollback()
                    }
                },
                dismissButton = {
                    OutlineBtn(if (zh) "取消" else "Cancel") { confirmRollback = false }
                }
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 1. Visual Image Gallery for produced images
                if (imageFiles.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        imageFiles.forEach { img ->
                            Column(
                                modifier = Modifier
                                    .width(126.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(skin.card2)
                                    .border(0.7.dp, skin.hair, RoundedCornerShape(12.dp))
                                    .clickable { st.imagePreviewPath = img.path },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                WorkspaceImageThumbnail(
                                    st = st,
                                    relPath = img.path,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(88.dp)
                                        .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                ) { st.imagePreviewPath = img.path }
                                Txt(
                                    value = img.path.substringAfterLast('/'),
                                    style = T.micro,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // 2. Differentiated cards for Web / Video / Table / Doc / Code files
                otherFiles.forEach { fc ->
                    val kind = classifyOutputFileKind(fc.path)
                    val ext = fc.path.substringAfterLast('.', "FILE").uppercase().take(4)
                    val (typeLabel, typeColor) = when (kind) {
                        "web" -> (if (zh) "网页" else "WEB") to skin.accent
                        "video" -> (if (zh) "视频" else "VID") to (if (skin.dark) Color(0xFFA78BFA) else Color(0xFF8B5CF6))
                        "table" -> (if (zh) "表格" else "TBL") to skin.ok
                        "doc" -> (if (zh) "文档" else "DOC") to (if (skin.dark) Color(0xFF60A5FA) else Color(0xFF2563EB))
                        else -> ext to skin.sub
                    }
                    val showDiff = expandedDiffPath == fc.path

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(skin.paper)
                            .border(0.75.dp, skin.hair, RoundedCornerShape(11.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(typeColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Txt(
                                    value = typeLabel,
                                    style = T.microBold.copy(fontSize = 10.sp),
                                    color = typeColor
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = fc.path.substringAfterLast('/'),
                                    style = T.capBold,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (fc.path.contains('/')) {
                                        Txt(
                                            value = fc.path.substringBeforeLast('/'),
                                            style = T.micro,
                                            color = skin.faint,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (fc.adds > 0) {
                                        Txt(value = "+${fc.adds}", style = T.mono, color = skin.ok)
                                    }
                                    if (fc.dels > 0) {
                                        Txt(value = "-${fc.dels}", style = T.mono, color = skin.bad)
                                    }
                                }
                            }
                            if (fc.op != "delete") {
                                Surface(
                                    onClick = { onPreview(fc) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (kind == "web") skin.accent else skin.btn
                                ) {
                                    Txt(
                                        value = when (kind) {
                                            "web" -> if (zh) "小窗/选改" else "Live Edit"
                                            else -> if (zh) "预览" else "Preview"
                                        },
                                        style = T.microBold,
                                        color = skin.on,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                        // Native first-frame preview strip for Video files
                        if (kind == "video" && fc.op != "delete") {
                            val vidPreview by produceState<Pair<androidx.compose.ui.graphics.ImageBitmap?, com.dra.app.harness.VideoMetaInfo?>>(
                                initialValue = null to null,
                                fc.path
                            ) {
                                value = withContext(Dispatchers.IO) {
                                    val bmp = st.app.videoFrames.extractThumbnailBitmap(fc.path, 360)?.asImageBitmap()
                                    val meta = st.app.videoFrames.probeLocalVideoMeta(fc.path)
                                    bmp to meta
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(skin.card2)
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val bmp = vidPreview.first
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "Video thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .width(84.dp)
                                            .height(54.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val m = vidPreview.second
                                    val durStr = if (m != null && m.durationMs > 0) st.app.videoFrames.formatTimeLabel(m.durationMs / 1000.0) else ""
                                    val dimStr = if (m != null && m.width > 0) "${m.width}×${m.height}" else ""
                                    Txt(
                                        value = listOf(durStr, dimStr).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { if (zh) "本地视频文件" else "Local video" },
                                        style = T.microBold,
                                        color = skin.ink
                                    )
                                    Txt(
                                        value = if (zh) "支持原生抽帧与多模态画面拆解" else "Supports native keyframe analysis",
                                        style = T.micro,
                                        color = skin.sub
                                    )
                                }
                            }
                        }

                        // Lightweight table / markdown snippet preview for Table & Doc files
                        if ((kind == "table" || kind == "doc") && fc.op != "delete" && !showDiff) {
                            var previewLines by remember(fc.path) { mutableStateOf<String?>(null) }
                            LaunchedEffect(fc.path) {
                                previewLines = withContext(Dispatchers.IO) {
                                    val txt = st.app.workspaces.nodeFor(fc.path)?.text()?.trim().orEmpty()
                                    if (txt.isBlank()) null
                                    else txt.lines().filter { it.isNotBlank() }.take(3).joinToString("\n").take(200)
                                }
                            }
                            previewLines?.let { snip ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(skin.card2)
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                ) {
                                    Txt(
                                        value = snip,
                                        style = if (kind == "table") T.mono else T.micro,
                                        color = skin.sub,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Compact secondary action strip (Diff / Workspace / System)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                value = if (showDiff) (if (zh) "收起 Diff" else "Hide Diff") else (if (zh) "查看 Diff" else "Diff"),
                                style = T.microBold,
                                color = if (showDiff) skin.accent else skin.sub,
                                modifier = Modifier.clickable { expandedDiffPath = if (showDiff) null else fc.path }
                            )
                            Txt(
                                value = if (zh) "工作区目录" else "Workspace",
                                style = T.micro,
                                color = skin.faint,
                                modifier = Modifier.clickable { onOpenAppFolder(fc) }
                            )
                            Txt(
                                value = if (zh) "外部打开" else "Open With",
                                style = T.micro,
                                color = skin.faint,
                                modifier = Modifier.clickable { onOpenSystemFolder(fc) }
                            )
                        }

                        if (showDiff) {
                            var resolvedDiff by remember(fc.path, fc.diffText) {
                                mutableStateOf(
                                    fc.diffText.ifBlank {
                                        st.fileChanges.firstOrNull {
                                            it.path == fc.path || it.path.endsWith("/" + fc.path) || fc.path.endsWith("/" + it.path)
                                        }?.diffText.orEmpty()
                                    }
                                )
                            }
                            LaunchedEffect(showDiff, fc.path, fc.diffText) {
                                if (resolvedDiff.isBlank()) {
                                    val fallback = withContext(Dispatchers.IO) {
                                        if (fc.op == "delete") {
                                            "--- a/${fc.path}\n+++ /dev/null\n" + (if (zh) "-（文件已删除）" else "-(file deleted)")
                                        } else {
                                            val txt = st.app.workspaces.nodeFor(fc.path)?.text()
                                            if (txt != null && txt.isNotEmpty()) {
                                                WorkspaceManager.computeUnifiedDiff(
                                                    fc.path.substringAfterLast('/'),
                                                    "",
                                                    txt.take(16_000)
                                                ).third
                                            } else if (txt != null) {
                                                "--- a/${fc.path}\n+++ b/${fc.path}\n" + (if (zh) "（空文件 / 无文本差异）" else "(empty file / no text diff)")
                                            } else {
                                                "--- a/${fc.path}\n+++ b/${fc.path}\n" + (if (zh) "（暂无历史 Diff 记录，文件当前未在工作区中）" else "(no diff snapshot recorded)")
                                            }
                                        }
                                    }
                                    resolvedDiff = fallback
                                }
                            }
                            val diffTextToShow = resolvedDiff.ifBlank {
                                if (zh) "正在生成 Diff…" else "Loading diff..."
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(skin.card2)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                                    .padding(6.dp)
                            ) {
                                DiffLinesViewer(diffText = diffTextToShow, maxLines = 180, maxHeight = 260.dp, zh = zh)
                            }
                        }
                    }
                }
            }
        }
    }
}
