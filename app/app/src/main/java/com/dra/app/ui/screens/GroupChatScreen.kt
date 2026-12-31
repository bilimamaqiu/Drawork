package com.dra.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Multi-Backend Group Chat screen (v1.1.1 full upgrade):
 * - Top right `+` opens Member & Permission Manager (add/remove members incl. Drule, per-member access tier, unified memory)
 * - Group turns render full `MarkdownBody` previews + `TurnFileChangesCard` (direct open, mini-browser, 3rd-party, folder, diff)
 * - Shared `InputDock` (full-width clickable field, `+` attachment picker, generous bottom gesture-bar margin)
 * - Group Permission Shield pill (`只读 / 工作区可修改 / 完全访问`) with per-member overrides & write mutex safety
 * - Drule speaks actively using a real LLM backed by Memory Vault, Notification Inbox, Calendar & shared `#seq` timeline
 */
@Composable
fun GroupChatScreen(st: AppState, sessionId: String, isHomeTab: Boolean = false) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val scope = rememberCoroutineScope()
    val sess = st.sessions.firstOrNull { it.id == sessionId } ?: return
    val gs = sess.groupState ?: return
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var inputCursor by remember { mutableIntStateOf(0) }
    var showAtSheet by remember { mutableStateOf(false) }
    var showMembersSheet by remember { mutableStateOf(false) }
    var showMemorySheet by remember { mutableStateOf(false) }
    var showTierSheet by remember { mutableStateOf(false) }
    var confirmFullAccess by remember { mutableStateOf(false) }
    var relayExpanded by remember { mutableStateOf(true) }
    var seqBump by remember { mutableStateOf(false) }
    var sendTrigger by remember { mutableIntStateOf(0) }

    val runningMembers = st.groupRunningMembers[sessionId].orEmpty()
    val relayActive = st.groupRelayActive[sessionId] == true
    val wakingId = st.groupWakingMember[sessionId].orEmpty()
    val latestSeq = gs.latestCommittedSeq()
    val groupSandbox = remember(gs.sandboxMode) { SandboxMode.fromRaw(gs.sandboxMode) }
    val pendingAttaches = st.pendingAttachmentsFor(sessionId)

    // Close active group overlays/sheets BEFORE Android Back leaves the screen!
    BackHandler(enabled = showAtSheet || showMembersSheet || showMemorySheet || showTierSheet || confirmFullAccess) {
        when {
            confirmFullAccess -> confirmFullAccess = false
            showTierSheet -> showTierSheet = false
            showAtSheet -> showAtSheet = false
            showMemorySheet -> showMemorySheet = false
            showMembersSheet -> showMembersSheet = false
        }
    }

    LaunchedEffect(sessionId) {
        st.prewarmGroupMembers(sessionId)
    }

    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(runningMembers.size, latestSeq) {
        DynamicIslandBridge.updateGroupLiveIsland(
            ctx = ctx,
            sessionId = sessionId,
            groupTitle = sess.title,
            runningCount = runningMembers.size,
            totalMembers = gs.members.size,
            latestSeq = latestSeq
        )
    }

    val totalStreamLen by remember(sessionId) {
        derivedStateOf {
            st.groupStreaming.entries.filter { it.key.startsWith("$sessionId:") }.sumOf { it.value.length } +
                st.groupStreamingReasoning.entries.filter { it.key.startsWith("$sessionId:") }.sumOf { it.value.length }
        }
    }
    val (showScrollToBottom, jumpToBottom) = rememberDraChatFollowState(
        listState = listState,
        sessionKey = sessionId,
        followTrigger = Triple(latestSeq, runningMembers.size, totalStreamLen / 32),
        sendTrigger = sendTrigger
    )
    LaunchedEffect(latestSeq) {
        if (latestSeq > 0) {
            seqBump = true
            kotlinx.coroutines.delay(220)
            seqBump = false
        }
    }

    val seqScale by animateFloatAsState(if (seqBump) 1.18f else 1f, spring(dampingRatio = 0.62f), label = "seq_scale")
    val primaryEntries = remember(gs.ledger) { gs.ledger.filter { it.roundIndex == 0 } }
    val relayEntries = remember(gs.ledger) { gs.ledger.filter { it.roundIndex > 0 } }

    val stateSubLabel = when {
        runningMembers.isNotEmpty() -> if (zh) "${runningMembers.size} 位成员并行回复中…" else "${runningMembers.size} responding…"
        wakingId.isNotBlank() -> if (zh) "正在唤醒 $wakingId…" else "Waking $wakingId…"
        gs.isAllSynced() && latestSeq > 0 -> if (zh) "${gs.members.size} 位成员记忆一致" else "${gs.members.size} synced"
        else -> when (gs.mode) {
            GroupMode.MENTION -> if (zh) "${gs.members.size} 人 · @点名模式" else "${gs.members.size} · @Mention"
            GroupMode.RELAY -> if (zh) "${gs.members.size} 人 · 接力核验" else "${gs.members.size} · Relay"
            GroupMode.PARALLEL -> if (zh) "${gs.members.size} 人 · 并行协同" else "${gs.members.size} · Parallel"
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .let { if (!isHomeTab) it.statusBarsPadding() else it }
            .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
    ) {
        Column(Modifier.fillMaxSize()) {
            // Top bar: Menu | Title+Stack (opens Members/Permissions) | `+` (Member & Permission Manager)
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { if (!isHomeTab && st.backStack.size > 1) st.backStack.removeLastOrNull() else st.drawerOpen = true },
                    modifier = Modifier.size(40.dp).shadow(if (skin.dark) 6.dp else 4.dp, RoundedCornerShape(13.dp), ambientColor = skin.shadowTint),
                    shape = RoundedCornerShape(13.dp),
                    color = skin.surfaceSolid,
                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (!isHomeTab && st.backStack.size > 1) Lu.ArrowLeft else Lu.Menu,
                            contentDescription = if (!isHomeTab && st.backStack.size > 1) (if (zh) "返回" else "Back") else (if (zh) "菜单" else "Menu"),
                            tint = skin.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).clickable { showMembersSheet = true },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Txt(
                            value = sess.title,
                            style = T.h2.copy(fontSize = 15.5.sp),
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        BetaTag()
                    }
                    Spacer(Modifier.height(1.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        GroupAvatarStack(members = gs.members, wakingBackendId = wakingId, size = 18.dp)
                        Txt(stateSubLabel, style = T.nano.copy(fontSize = 10.6.sp, fontWeight = FontWeight.Medium), color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Surface(
                    onClick = { showMembersSheet = true },
                    modifier = Modifier.size(38.dp).shadow(if (skin.dark) 6.dp else 4.dp, RoundedCornerShape(13.dp), ambientColor = skin.shadowTint),
                    shape = RoundedCornerShape(13.dp),
                    color = skin.surfaceSolid,
                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Lu.Plus, contentDescription = "Members & Permissions", tint = skin.ink, modifier = Modifier.size(17.dp))
                    }
                }
            }

            // GroupTimeline #seq ledger + shared memory quick strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(skin.glassInset)
                    .clickable { showMemorySheet = true }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(if (zh) "统一记忆" else "Shared memory", style = T.micro, color = skin.sub)
                    val memLines = gs.groupMemory.lines().count { it.isNotBlank() }
                    Txt(
                        value = if (memLines > 0) (if (zh) "$memLines 条要点" else "$memLines notes") else (if (zh) "暂无摘要" else "Empty"),
                        style = T.microBold,
                        color = skin.ink
                    )
                    if (gs.members.any { it.backendId == "drule" }) {
                        Txt(
                            value = if (gs.druleBridgeAuthorized) {
                                if (zh) "· ${st.druleState.config.assistantName} 已授权" else "· ${st.druleState.config.assistantName} bridged"
                            } else {
                                if (zh) "· ${st.druleState.config.assistantName} 未授权" else "· ${st.druleState.config.assistantName} paused"
                            },
                            style = T.nano,
                            color = if (gs.druleBridgeAuthorized) skin.sub else skin.warn
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (relayActive || runningMembers.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(skin.btn)
                                .clickable { st.pauseGroupRelay(sessionId) }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Txt(if (relayActive) (if (zh) "暂停讨论" else "Pause") else (if (zh) "停止" else "Stop"), style = T.nano, color = skin.on)
                        }
                    }
                    Txt(
                        value = "#$latestSeq",
                        style = T.microBold.copy(fontFeatureSettings = "tnum"),
                        color = skin.ink,
                        modifier = Modifier.scale(seqScale)
                    )
                }
            }

            // Scrollable frameless conversation timeline + floating ScrollToBottomPill
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (gs.ledger.isEmpty() && runningMembers.isEmpty()) {
                    item("grp_empty") {
                        GroupEmptyState(
                            gs = gs,
                            zh = zh,
                            onModeSelect = { m -> st.updateGroupConfig(sessionId, mode = m) },
                            onQuickPrompt = { p -> st.sendGroupMessage(sessionId, p) },
                            onOpenMembers = { showMembersSheet = true }
                        )
                    }
                }

                items(primaryEntries, key = { "ge_${it.id}" }) { entry ->
                    if (entry.speakerId == "user") {
                        Column(Modifier.fillMaxWidth().staggeredEntrance(0).animateContentSize(spring(dampingRatio = 0.85f)), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (entry.attachments.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    entry.attachments.forEach { att ->
                                        Surface(
                                            onClick = { st.openMiniBrowser(att, att.substringAfterLast('/'), workspaceId = sess.workspaceId) },
                                            shape = RoundedCornerShape(10.dp),
                                            color = skin.glassInset
                                        ) {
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
                                Txt(entry.content, style = T.body.copy(fontSize = 13.sp), color = skin.userInk)
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().staggeredEntrance(1).animateContentSize(spring(dampingRatio = 0.85f)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.weight(1f)) {
                                    GroupMemberLogo(entry.speakerId, size = 16.dp)
                                    Txt(entry.speakerLabel, style = T.capBold.copy(fontSize = 12.5.sp), color = skin.ink)
                                    if (entry.modelLabel.isNotBlank()) {
                                        Txt(entry.modelLabel, style = T.nano.copy(fontSize = 11.sp, fontWeight = FontWeight.Normal), color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                val tierUsed = entry.accessTierUsed.ifBlank { gs.sandboxMode }
                                val tierLbl = if (entry.speakerId == "drule") {
                                    if (zh) "个人助理" else "Assistant"
                                } else {
                                    val sm = SandboxMode.fromRaw(tierUsed)
                                    if (zh) sm.labelZh else sm.labelEn
                                }
                                Txt(
                                    value = tierLbl,
                                    style = T.nano.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                    color = if (tierUsed == SandboxMode.FULL_ACCESS.wireId) skin.warn else skin.faint
                                )
                            }

                            if (entry.status == "error") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(skin.bad.copy(alpha = 0.08f))
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Txt(entry.error.ifBlank { entry.content }, style = T.micro, color = skin.bad, modifier = Modifier.weight(1f))
                                    Txt(
                                        value = if (zh) "重试并补齐" else "Retry & sync",
                                        style = T.microBold,
                                        color = skin.ink,
                                        modifier = Modifier.clickable { st.retryGroupMember(sessionId, entry.speakerId) }
                                    )
                                }
                            } else {
                                MarkdownBody(
                                    text = entry.content,
                                    stylePreset = st.replyStylePreset,
                                    onCopied = { st.showToast(if (zh) "已复制" else "Copied") },
                                    onOpenUrl = { url -> st.openMiniBrowser(url, workspaceId = sess.workspaceId) },
                                    onOpenCodePreview = { lang, code ->
                                        val ext = if (lang == "svg") "svg" else "html"
                                        val previewFile = ".dra_preview/grp_${System.currentTimeMillis() % 10000}.$ext"
                                        scope.launch(Dispatchers.IO) {
                                            val content = when (lang) {
                                                "mermaid" -> buildOfflineMermaidPreviewHtml(code, skin.dark)
                                                "chart", "echarts", "plot" -> buildOfflineChartPreviewHtml(code, skin.dark, zh)
                                                else -> code
                                            }
                                            st.app.workspaces.nodeFor(previewFile)?.put(content, append = false)
                                            withContext(Dispatchers.Main) {
                                                st.openMiniBrowser(previewFile, if (zh) "代码预览.$ext" else "Preview.$ext", workspaceId = sess.workspaceId)
                                            }
                                        }
                                    }
                                )
                            }

                            // Compact 1-line summary bar by default (strictly real snapshot diffs only!)
                            if (entry.fileChanges.isNotEmpty()) {
                                TurnFileChangesCard(
                                    st = st,
                                    changes = entry.fileChanges,
                                    zh = zh,
                                    defaultExpanded = false,
                                    canRollback = false,
                                    rolledBack = false,
                                    onRollback = {},
                                    onPreview = { fc -> st.openMiniBrowser(fc.path, fc.path.substringAfterLast('/'), workspaceId = sess.workspaceId) },
                                    onOpenAppFolder = { fc -> st.openFolderInApp(fc.path) },
                                    onOpenSystemFolder = { fc -> st.openFolderInSystem(fc.path) }
                                )
                            }

                            val ttftStr = if (entry.ttftMs > 0L) "TTFT ${entry.ttftMs}ms" else ""
                            val tps = if (entry.completionTokens > 0 && entry.genMs >= 120L) {
                                "${((entry.completionTokens * 1000.0) / entry.genMs).toInt()} tok/s"
                            } else ""
                            val snapNum = if (entry.snapshotSeq > 0) entry.snapshotSeq else entry.seq
                            val meta = listOf(
                                if (zh) "快照 #$snapNum" else "snap #$snapNum",
                                "#${entry.seq}",
                                ttftStr,
                                tps
                            ).filter { it.isNotBlank() }.joinToString(" · ")
                            Txt(meta, style = T.nano.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum"), color = skin.faint)
                            Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))
                        }
                    }
                }

                // Live streaming member placeholders with breathing wave + spring resize
                items(runningMembers.toList(), key = { "live_$it" }) { bid ->
                    val member = gs.member(bid)
                    val streamTxt = st.groupStreaming["$sessionId:$bid"].orEmpty()
                    val streamRsn = st.groupStreamingReasoning["$sessionId:$bid"].orEmpty()
                    Column(Modifier.fillMaxWidth().staggeredEntrance(0).animateContentSize(spring(dampingRatio = 0.85f)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            GroupMemberLogo(bid, size = 16.dp)
                            Txt(if (bid == "drule") st.druleState.config.assistantName else member?.displayName(zh) ?: bid, style = T.capBold, color = skin.ink)
                            DruleBreathingWave(barColor = skin.sub, height = 10.dp, calm = false)
                            Txt(
                                value = if (streamTxt.isNotBlank()) (if (zh) "流式输出中…" else "Streaming…")
                                else if (streamRsn.isNotBlank()) (if (zh) "思考中…" else "Thinking…")
                                else (if (zh) "正在同步完整记忆…" else "Syncing memory…"),
                                style = T.nano,
                                color = skin.sub
                            )
                        }
                        if (streamTxt.isNotBlank()) {
                            MarkdownBody(streamTxt + "▌")
                        } else if (streamRsn.isNotBlank()) {
                            Txt(streamRsn.replace('\n', ' ').trim().takeLast(110), style = T.micro, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } else {
                            Txt(if (zh) "等待首个 Token…" else "Waiting for first token…", style = T.micro, color = skin.faint)
                        }
                        Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))
                    }
                }

                // Collapsible Relay Critique Accordion
                if (relayEntries.isNotEmpty()) {
                    item("relay_fold") {
                        val rot by animateFloatAsState(if (relayExpanded) 180f else 0f, tween(220), label = "chev_rot")
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp).animateContentSize(tween(240))
                        ) {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                Box(Modifier.width(2.dp).fillMaxHeight().background(skin.hair2))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { relayExpanded = !relayExpanded },
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Txt(
                                            value = if (zh) "${relayEntries.map { it.roundIndex }.distinct().size} 轮交叉核验（点击展开或收起）"
                                            else "${relayEntries.size} relay critique entries",
                                            style = T.micro.copy(fontWeight = FontWeight.SemiBold),
                                            color = skin.sub
                                        )
                                        Icon(Lu.ChevronDown, contentDescription = null, tint = skin.sub, modifier = Modifier.size(15.dp).rotate(rot))
                                    }
                                    if (relayExpanded) {
                                        Spacer(Modifier.height(8.dp))
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            relayEntries.forEach { re ->
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                                                        GroupMemberLogo(re.speakerId, size = 15.dp, modifier = Modifier.padding(top = 2.dp))
                                                        Column(Modifier.weight(1f)) {
                                                            Txt(
                                                                value = "#${re.seq} · ${re.speakerLabel} (R${re.roundIndex})${if (re.modelLabel.isNotBlank()) " · ${re.modelLabel}" else ""}",
                                                                style = T.nano,
                                                                color = skin.sub
                                                            )
                                                            if (re.status == "error") {
                                                                Txt(re.error.ifBlank { re.content }, style = T.micro, color = skin.bad)
                                                                Txt(
                                                                    value = if (zh) "重试" else "Retry",
                                                                    style = T.microBold,
                                                                    color = skin.ink,
                                                                    modifier = Modifier.clickable { st.retryGroupMember(sessionId, re.speakerId) }.padding(vertical = 2.dp)
                                                                )
                                                            } else {
                                                                MarkdownBody(re.content)
                                                            }
                                                        }
                                                    }
                                                    if (re.fileChanges.isNotEmpty()) {
                                                        TurnFileChangesCard(
                                                            st = st,
                                                            changes = re.fileChanges,
                                                            zh = zh,
                                                            defaultExpanded = false,
                                                            canRollback = false,
                                                            rolledBack = false,
                                                            onRollback = {},
                                                            onPreview = { fc -> st.openMiniBrowser(fc.path, fc.path.substringAfterLast('/'), workspaceId = sess.workspaceId) },
                                                            onOpenAppFolder = { fc -> st.openFolderInApp(fc.path) },
                                                            onOpenSystemFolder = { fc -> st.openFolderInSystem(fc.path) }
                                                        )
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
                item("grp_bottom_anchor") {
                    Spacer(Modifier.height(2.dp))
                }
            }
            ScrollToBottomPill(
                visible = showScrollToBottom,
                label = if (zh) "回到底部" else "Latest",
                onClick = jumpToBottom,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 10.dp)
            )
            }

            // Bottom pill strip: Permission Shield + @ Mention + Mode + Memory
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val shieldTint = if (groupSandbox == SandboxMode.FULL_ACCESS) skin.warn else skin.ink
                    Surface(
                        onClick = { showTierSheet = true },
                        shape = RoundedCornerShape(99.dp),
                        color = if (groupSandbox == SandboxMode.FULL_ACCESS) skin.warn.copy(0.14f) else skin.surfaceSolid,
                        border = BorderStroke(0.75.dp, if (groupSandbox == SandboxMode.FULL_ACCESS) skin.warn.copy(0.45f) else skin.hair)
                    ) {
                        Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Lu.ShieldCheck, contentDescription = null, tint = shieldTint, modifier = Modifier.size(13.dp))
                            Txt(if (zh) groupSandbox.labelZh else groupSandbox.labelEn, style = T.nano.copy(fontSize = 11.sp), color = shieldTint)
                        }
                    }
                    Surface(onClick = { showMembersSheet = true }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                        Txt(if (zh) "成员 (${gs.members.size})" else "Members (${gs.members.size})", style = T.nano.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), color = skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                    Surface(onClick = { showAtSheet = true }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                        Txt(if (zh) "@ 点名" else "@ Mention", style = T.nano.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), color = skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                    Surface(onClick = { showMemorySheet = true }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                        Txt(if (zh) "群记忆" else "Memory", style = T.nano.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), color = skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }

                // Attachment preview chips strip
                if (pendingAttaches.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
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
                                Icon(Lu.X, contentDescription = "Remove", tint = skin.faint, modifier = Modifier.size(12.dp).clickable { st.removePendingAttachment(att, sessionId) })
                            }
                        }
                    }
                }

                // Full-width InputDock (100% fixes left-edge-only tap bug + adds `+` attachment picker!)
                InputDock(
                    text = input,
                    onTextChange = { next ->
                        val prevLen = input.length
                        val safeCur = inputCursor.coerceIn(0, prevLen)
                        val insertedAt = (safeCur + (next.length - prevLen)).coerceIn(0, next.length)
                        val triggeredAt = next.length > prevLen && insertedAt > 0 && (next[insertedAt - 1] == '@' || next[insertedAt - 1] == '＠')
                        input = next
                        inputCursor = if (next.length > prevLen) insertedAt else safeCur.coerceAtMost(next.length)
                        if (triggeredAt) showAtSheet = true
                    },
                    placeholder = if (zh) "发消息，键入 @ 点名，点 + 传图片/文件" else "Message, @mention, or + attach",
                    running = runningMembers.isNotEmpty() && input.isBlank() && pendingAttaches.isEmpty(),
                    attachCount = pendingAttaches.size,
                    selectionIndex = inputCursor,
                    onCursorChange = { inputCursor = it },
                    onAttach = {
                        st.activeAttachmentTargetId = sessionId
                        st.showAttachmentSheet = true
                    },
                    onSendOrStop = {
                        if (runningMembers.isNotEmpty() && input.isBlank() && pendingAttaches.isEmpty()) {
                            st.pauseGroupRelay(sessionId)
                        } else if (input.isNotBlank() || pendingAttaches.isNotEmpty()) {
                            val txt = input
                            if (st.sendGroupMessage(sessionId, txt)) {
                                input = ""
                                inputCursor = 0
                                sendTrigger++
                            }
                        }
                    }
                )
                Spacer(Modifier.height(18.dp))
            }
        }

        // @ Mention Sheet
        AnimatedVisibility(visible = showAtSheet, enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
            Box(
                Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showAtSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = skin.sheetBg,
                    shadowElevation = 24.dp
                ) {
                    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp).navigationBarsPadding().imePadding()) {
                        Box(Modifier.align(Alignment.CenterHorizontally).width(34.dp).height(4.dp).clip(RoundedCornerShape(99.dp)).background(skin.hair2))
                        Spacer(Modifier.height(12.dp))
                        Txt(if (zh) "点名成员" else "Mention member", style = T.h2, color = skin.ink)
                        Spacer(Modifier.height(8.dp))
                        fun insertMentionAtCursor(tag: String) {
                            val pos = inputCursor.coerceIn(0, input.length)
                            val before = input.substring(0, pos).let { b ->
                                if (b.endsWith("@") || b.endsWith("＠")) b.dropLast(1) else b
                            }
                            val after = input.substring(pos)
                            val ins = "@$tag "
                            input = (before + ins + after).replace(Regex(""" {2,}"""), " ")
                            inputCursor = (before + ins).length.coerceAtMost(input.length)
                            showAtSheet = false
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                insertMentionAtCursor("all")
                            }.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Txt(if (zh) "@全员 同时作答" else "@all Respond together", style = T.capBold, color = skin.ink)
                            Txt("${gs.members.size}", style = T.nano, color = skin.sub)
                        }
                        gs.members.forEach { m ->
                            Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (m.warmState == GroupWarmState.SLEEPING) st.wakeGroupMember(sessionId, m.backendId)
                                    val tag = if (m.backendId == "drule") "Drule" else m.shortTag()
                                    insertMentionAtCursor(tag)
                                }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                GroupMemberLogo(m.backendId, size = 22.dp)
                                Column(Modifier.weight(1f)) {
                                    Txt(if (m.backendId == "drule") st.druleState.config.assistantName else m.displayName(zh), style = T.capBold, color = skin.ink)
                                    Txt(if (zh) "已同步 #${m.lastDeliveredSeq}" else "Synced #${m.lastDeliveredSeq}", style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub)
                                }
                                val sm = SandboxMode.fromRaw(gs.effectiveAccessTier(m))
                                Txt(if (m.backendId == "drule") (if (zh) "助理" else "Assistant") else (if (zh) sm.labelZh else sm.labelEn), style = T.micro, color = skin.sub)
                            }
                        }
                    }
                }
            }
        }

        // Group Permission Shield quick picker (animated slide-up!)
        AnimatedVisibility(
            visible = showTierSheet,
            enter = fadeIn(tween(170)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 360f)) { it / 5 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 5 }
        ) {
            Box(
                Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showTierSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = skin.sheetBg,
                    shadowElevation = 24.dp
                ) {
                    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(18.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Txt(if (zh) "群聊默认权限档位" else "Group default access tier", style = T.h2, color = skin.ink)
                        Txt(if (zh) "所有未单独设置的成员默认跟随此档位；多位可写成员会自动串行防覆盖。" else "Members on 'Follow group' inherit this tier. Writable turns serialize to avoid file conflicts.", style = T.micro, color = skin.sub)
                        SandboxMode.entries.forEach { mode ->
                            val sel = groupSandbox == mode
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
                                    .background(if (sel) skin.activeRow else skin.glassInset)
                                    .clickable {
                                        if (mode == SandboxMode.FULL_ACCESS && groupSandbox != SandboxMode.FULL_ACCESS) {
                                            showTierSheet = false
                                            confirmFullAccess = true
                                        } else {
                                            st.setGroupSandboxMode(sessionId, mode)
                                            showTierSheet = false
                                        }
                                    }.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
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
            FullAccessRiskDialog(
                onDismiss = { confirmFullAccess = false },
                onConfirm = {
                    confirmFullAccess = false
                    st.setGroupSandboxMode(sessionId, SandboxMode.FULL_ACCESS)
                }
            )
        }

        AnimatedVisibility(
            visible = showMembersSheet,
            enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 360f)) { it / 5 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 5 }
        ) {
            GroupMembersPermissionsSheet(st = st, sessionId = sessionId, zh = zh, onOpenMemory = { showMembersSheet = false; showMemorySheet = true }, onDismiss = { showMembersSheet = false })
        }
        AnimatedVisibility(
            visible = showMemorySheet,
            enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 360f)) { it / 5 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 5 }
        ) {
            GroupMemorySheet(st = st, sessionId = sessionId, zh = zh, onDismiss = { showMemorySheet = false })
        }
    }
}

@Composable
private fun GroupEmptyState(
    gs: GroupChatState,
    zh: Boolean,
    onModeSelect: (GroupMode) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onOpenMembers: () -> Unit
) {
    val skin = LocalSkin.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        GroupAvatarStack(members = gs.members, size = 34.dp)
        Txt(if (zh) "统一记忆，多模型自由协同" else "Unified memory across every member", style = T.h2.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), color = skin.ink)
        Txt(if (zh) "每位成员共享完整 #seq 账本与群记忆，可随时加人、移出或修改权限。" else "Add/remove members anytime, including Drule, with per-member access control.", style = T.micro.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), color = skin.sub)
        DraGlidingSegmentedBar(
            options = listOf(
                GroupMode.PARALLEL.wireId to (if (zh) "并行" else "Parallel"),
                GroupMode.MENTION.wireId to (if (zh) "@点名" else "@Mention"),
                GroupMode.RELAY.wireId to (if (zh) "接力核验" else "Relay")
            ),
            selectedKey = gs.mode.wireId,
            onSelect = { onModeSelect(GroupMode.fromWireId(it)) }
        )
        val starters = if (zh) listOf("对比两个方案并给最终建议", "评审当前工作区改动与潜在风险", "请 Drule 结合我的通知和记忆给建议") else listOf("Compare two approaches", "Review workspace changes", "Ask peers to cross-check")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            starters.forEach { s ->
                DraGlassCard(radius = 16.dp, onClick = { onQuickPrompt(s) }) {
                    Txt(s, style = T.cap, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                }
            }
        }
        Surface(onClick = onOpenMembers, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
            Txt(if (zh) "管理成员 / 权限 / 加入 Drule" else "Manage members / permissions / Drule", style = T.microBold, color = skin.sub, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
}

/** Dedicated scrollable Member Add/Remove + Per-Member Permissions Manager Sheet. */
@Composable
private fun GroupMembersPermissionsSheet(
    st: AppState,
    sessionId: String,
    zh: Boolean,
    onOpenMemory: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val sess = st.sessions.firstOrNull { it.id == sessionId } ?: return
    val gs = sess.groupState ?: return
    var titleDraft by remember(sess.title) { mutableStateOf(sess.title) }
    val allIds = listOf("codex", "dsh", "agy", "drawork", "drule")
    val inGroupIds = gs.members.map { it.backendId }.toSet()
    val notInGroup = allIds.filter { it !in inGroupIds }

    Box(
        Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.86f).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = skin.sheetBg,
            shadowElevation = 24.dp
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(if (zh) "成员与权限管理" else "Members & permissions", style = T.h2, color = skin.ink)
                WarmInput(value = titleDraft, onValueChange = { titleDraft = it }, placeholder = if (zh) "群聊名称" else "Group name")
                DraGlidingSegmentedBar(
                    options = listOf(
                        GroupMode.PARALLEL.wireId to (if (zh) "并行" else "Parallel"),
                        GroupMode.MENTION.wireId to (if (zh) "@点名" else "@Mention"),
                        GroupMode.RELAY.wireId to (if (zh) "接力" else "Relay")
                    ),
                    selectedKey = gs.mode.wireId,
                    onSelect = { st.updateGroupConfig(sessionId, mode = GroupMode.fromWireId(it)) }
                )

                LaunchedEffect(Unit) { st.refreshAllBackendQuotas(manual = false) }
                Txt(if (zh) "当前群成员（${gs.members.size}）" else "In this group (${gs.members.size})", style = T.microBold, color = skin.sub)
                gs.members.forEach { m ->
                    var modelMenuOpen by remember(m.backendId) { mutableStateOf(false) }
                    val models = remember(m.backendId, st.backendStates, st.byokProviders) { st.availableModelsForBackend(m.backendId) }
                    val curModel = m.modelId.ifBlank { st.defaultModelIdForGroupBackend(m.backendId) }.ifBlank { if (zh) "默认模型" else "Default" }
                    val quotaLbl = st.backendQuotaLabel(m.backendId, zh)
                    Column(
                        Modifier.fillMaxWidth().animateContentSize(tween(220)).clip(RoundedCornerShape(14.dp)).background(skin.activeRow).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GroupMemberLogo(m.backendId, size = 22.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Txt(if (m.backendId == "drule") st.druleState.config.assistantName else m.displayName(zh), style = T.capBold, color = skin.ink)
                                Txt(if (zh) "已同步 #${m.lastDeliveredSeq}" else "Synced #${m.lastDeliveredSeq}", style = T.nano.copy(fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum"), color = skin.sub)
                            }
                            Surface(
                                onClick = { st.removeGroupMember(sessionId, m.backendId) },
                                shape = RoundedCornerShape(99.dp),
                                color = if (gs.members.size > 1) skin.bad.copy(alpha = 0.10f) else skin.glassInset
                            ) {
                                Txt(if (zh) "移出" else "Remove", style = T.nano, color = if (gs.members.size > 1) skin.bad else skin.faint, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                            }
                        }
                        if (m.backendId != "drule") {
                            val mBs = if (m.backendId == "drawork") null else st.backendStates[OfficialBackendId.fromWireId(m.backendId)]
                            QuotaWindowsStrip(state = mBs, fallbackLabel = quotaLbl, zh = zh)
                        }
                        // Per-member Model selector chip + expandable list
                        Surface(
                            onClick = { if (models.isNotEmpty()) modelMenuOpen = !modelMenuOpen else st.showToast(if (zh) "该后端暂无已同步模型" else "No models synced yet") },
                            shape = RoundedCornerShape(10.dp),
                            color = skin.glassInset
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Txt("${if (zh) "模型" else "Model"}: $curModel", style = T.microBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Icon(Lu.ChevronDown, contentDescription = null, tint = skin.sub, modifier = Modifier.size(14.dp).rotate(if (modelMenuOpen) 180f else 0f))
                            }
                        }
                        AnimatedVisibility(visible = modelMenuOpen) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                models.forEach { (mid, mLabel) ->
                                    val picked = m.modelId == mid || (m.modelId.isBlank() && curModel == mid)
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if (picked) skin.btn else skin.paper).clickable {
                                            st.setGroupMemberModel(sessionId, m.backendId, mid)
                                            modelMenuOpen = false
                                        }.padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Txt(mLabel, style = T.nano, color = if (picked) skin.on else skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        if (picked) Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                        if (m.backendId != "drule") {
                            var pendingMemberFullAccess by remember(m.backendId) { mutableStateOf(false) }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    "" to (if (zh) "跟随群" else "Inherit"),
                                    SandboxMode.READ_ONLY.wireId to (if (zh) "只读" else "Read-only"),
                                    SandboxMode.WORKSPACE_WRITE.wireId to (if (zh) "工作区可写" else "Workspace"),
                                    SandboxMode.FULL_ACCESS.wireId to (if (zh) "完全访问" else "Full")
                                ).forEach { (key, lbl) ->
                                    val on = m.accessTier == key
                                    Surface(
                                        onClick = {
                                            if (key == SandboxMode.FULL_ACCESS.wireId && m.accessTier != key) {
                                                pendingMemberFullAccess = true
                                            } else {
                                                st.setGroupMemberAccessTier(sessionId, m.backendId, key)
                                            }
                                        },
                                        shape = RoundedCornerShape(99.dp),
                                        color = if (on) skin.btn else skin.glassInset
                                    ) {
                                        Txt(lbl, style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                    }
                                }
                            }
                            if (pendingMemberFullAccess) {
                                FullAccessRiskDialog(
                                    onDismiss = { pendingMemberFullAccess = false },
                                    onConfirm = {
                                        pendingMemberFullAccess = false
                                        st.setGroupMemberAccessTier(sessionId, m.backendId, SandboxMode.FULL_ACCESS.wireId)
                                    }
                                )
                            }
                        } else {
                            Txt(
                                value = if (zh) "可选覆盖本群 Drule 后端（默认跟随主助理「${st.druleState.config.assistantName}」）；官方后端在 PRoot 内实际等价完全访问。" else "Optional per-group Drule backend override (blank = follow main assistant); official CLIs run with full access inside PRoot.",
                                style = T.nano.copy(fontWeight = FontWeight.Normal),
                                color = skin.sub
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                val curOverride = gs.druleBackendId
                                listOf("" to (if (zh) "跟随主助理" else "Follow main"), "drawork" to "BYOK", "codex" to "Codex", "dsh" to "DSH", "agy" to "agy").forEach { (bid, lbl) ->
                                    val on = curOverride == bid
                                    Surface(
                                        onClick = { st.setGroupDruleModelOverride(sessionId, bid, "") },
                                        shape = RoundedCornerShape(99.dp),
                                        color = if (on) skin.btn else skin.glassInset
                                    ) {
                                        Txt(lbl, style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable { st.setGroupDruleBridgeAuthorized(sessionId, !gs.druleBridgeAuthorized) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Txt(
                                    value = if (zh) "授权跨应用隐私桥接（开启后可响应并读摘要）" else "Authorize cross-app context bridge",
                                    style = T.nano.copy(fontWeight = FontWeight.Normal),
                                    color = skin.sub,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = gs.druleBridgeAuthorized,
                                    onCheckedChange = { st.setGroupDruleBridgeAuthorized(sessionId, it) }
                                )
                            }
                        }
                    }
                }

                if (notInGroup.isNotEmpty()) {
                    Txt(if (zh) "可加入群聊" else "Add to group", style = T.microBold, color = skin.sub)
                    notInGroup.forEach { bid ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.glassInset).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GroupMemberLogo(bid, size = 20.dp)
                            Txt(if (bid == "drule") st.druleState.config.assistantName else GroupMemberSlot(bid).displayName(zh), style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                            Surface(onClick = { st.addGroupMember(sessionId, bid) }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                                Txt(if (zh) "+ 加入" else "+ Add", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                            }
                        }
                    }
                }

                Surface(onClick = onOpenMemory, modifier = Modifier.fillMaxWidth().height(38.dp), shape = RoundedCornerShape(13.dp), color = skin.glassInset) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "查看 / 编辑统一共享记忆" else "Inspect / edit shared memory", style = T.microBold, color = skin.ink) }
                }

                Surface(
                    onClick = {
                        if (titleDraft.isNotBlank() && titleDraft != sess.title) {
                            st.updateGroupConfig(sessionId, title = titleDraft)
                        }
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "完成" else "Done", style = T.capBold, color = skin.on) }
                }
            }
        }
    }
}

@Composable
private fun GroupMemorySheet(st: AppState, sessionId: String, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    val gs = st.sessions.firstOrNull { it.id == sessionId }?.groupState ?: return
    var draft by remember(sessionId) { mutableStateOf(gs.groupMemory) }

    Box(
        Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = skin.sheetBg,
            shadowElevation = 24.dp
        ) {
            Column(Modifier.padding(18.dp).navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(if (zh) "统一共享群记忆" else "Shared group memory", style = T.h2, color = skin.ink)
                Txt(if (zh) "每轮发言自动沉淀要点，并强制注入所有成员，确保记忆完全一致、不遗漏。" else "Consolidated after every wave and injected verbatim into every member turn.", style = T.micro, color = skin.sub)
                WarmInput(value = draft, onValueChange = { draft = it }, placeholder = if (zh) "暂未沉淀要点，也可手动补充关键约定…" else "No shared memory notes yet…", singleLine = false)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(onClick = { st.clearGroupMemory(sessionId); draft = "" }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(13.dp), color = skin.bad.copy(0.10f)) {
                        Box(contentAlignment = Alignment.Center) { Txt(if (zh) "清空记忆" else "Clear", style = T.capBold, color = skin.bad) }
                    }
                    Surface(onClick = { st.updateGroupMemory(sessionId, draft); onDismiss() }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(13.dp), color = skin.btn) {
                        Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.capBold, color = skin.on) }
                    }
                }
            }
        }
    }
}

/** Modal creator launched from Drawer "新建群聊" or single-chat upgrade. */
@Composable
fun NewGroupChatSheet(st: AppState) {
    if (!st.showNewGroupSheet) return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val upgradeSrcId = st.groupUpgradeSourceId
    var title by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf(setOf("codex", "dsh")) }
    var mode by rememberSaveable { mutableStateOf(GroupMode.PARALLEL) }
    var authorizeDruleBridge by rememberSaveable { mutableStateOf(false) }

    Box(
        Modifier.fillMaxSize().background(skin.scrim).imePadding().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            st.showNewGroupSheet = false; st.groupUpgradeSourceId = null
        },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.84f).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = skin.sheetBg,
            shadowElevation = 24.dp
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(
                    value = if (upgradeSrcId != null) (if (zh) "拉人升级为群聊" else "Upgrade to group chat")
                    else (if (zh) "新建多后端群聊" else "New group chat"),
                    style = T.h2,
                    color = skin.ink
                )
                if (upgradeSrcId == null) {
                    WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "群名称（如：架构评审群）" else "Group title")
                } else {
                    Txt(if (zh) "最近 40 条文本消息会导入共享账本 #1..#k（不含附件与工具过程）。" else "Recent 40 text messages will be seeded into the shared ledger.", style = T.micro, color = skin.sub)
                }
                DraGlidingSegmentedBar(
                    options = listOf(
                        GroupMode.PARALLEL.wireId to (if (zh) "并行" else "Parallel"),
                        GroupMode.MENTION.wireId to (if (zh) "@点名" else "@Mention"),
                        GroupMode.RELAY.wireId to (if (zh) "接力" else "Relay")
                    ),
                    selectedKey = mode.wireId,
                    onSelect = { mode = GroupMode.fromWireId(it) }
                )
                Txt(if (zh) "选择加入的成员（进群后也可随时增减或改权限）" else "Pick members (editable anytime after creation)", style = T.nano, color = skin.sub)
                listOf("codex", "dsh", "agy", "drawork", "drule").forEach { bid ->
                    val on = bid in picked
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) skin.activeRow else skin.glassInset)
                            .clickable {
                                picked = if (on && picked.size > 1) picked - bid else picked + bid
                            }.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GroupMemberLogo(bid, size = 20.dp)
                        Txt(if (bid == "drule") st.druleState.config.assistantName else GroupMemberSlot(bid).displayName(zh), style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(if (on) Lu.Check else Lu.Plus, contentDescription = null, tint = if (on) skin.ink else skin.sub, modifier = Modifier.size(13.dp))
                            Txt(
                                value = if (on) (if (zh) "已选" else "Added") else (if (zh) "加入" else "Add"),
                                style = T.microBold,
                                color = if (on) skin.ink else skin.sub
                            )
                        }
                    }
                }
                if ("drule" in picked) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(skin.glassInset)
                            .clickable { authorizeDruleBridge = !authorizeDruleBridge }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Txt(
                            value = if (zh) "显式授权 ${st.druleState.config.assistantName} 跨应用隐私桥接（默认关）" else "Authorize ${st.druleState.config.assistantName} privacy bridge (default OFF)",
                            style = T.nano.copy(fontWeight = FontWeight.Normal),
                            color = skin.sub,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = authorizeDruleBridge, onCheckedChange = { authorizeDruleBridge = it })
                    }
                }
                Surface(
                    onClick = {
                        val druleAuth = "drule" in picked && authorizeDruleBridge
                        val writer = picked.firstOrNull { it != "drule" } ?: picked.first()
                        st.showNewGroupSheet = false
                        st.groupUpgradeSourceId = null
                        if (upgradeSrcId != null) {
                            st.upgradeSessionToGroup(upgradeSrcId, picked.toList(), writer, druleAuth, mode = mode)
                        } else {
                            st.createGroupSession(title, picked.toList(), writer, mode, druleAuth, openNow = true)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Txt(
                            value = if (upgradeSrcId != null) (if (zh) "升级并进入群聊" else "Upgrade & open") else (if (zh) "创建并进入群聊" else "Create group chat"),
                            style = T.capBold,
                            color = skin.on
                        )
                    }
                }
            }
        }
    }
}
