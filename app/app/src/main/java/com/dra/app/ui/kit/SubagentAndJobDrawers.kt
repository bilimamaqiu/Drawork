package com.dra.app.ui.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.vm.*
import kotlinx.coroutines.delay

/**
 * Right-side slide-over inspector drawer for any Subagent.
 * Strictly isolated from the left session DrawerPanel and FloatingMiniBrowserOverlay,
 * using a single LazyColumn (zero nested verticalScroll) so scrolling is never locked.
 */
@Composable
fun SubagentSideDrawer(st: AppState) {
    val targetId = st.inspectingSubagentId
    val sub = remember(targetId, st.subagents) {
        if (targetId == null) null else st.subagents.firstOrNull { it.id == targetId } ?: st.app.harness.getSubagent(targetId)
    }
    val visible = targetId != null && sub != null
    BackHandler(enabled = visible) { st.closeInspectorDrawers() }

    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val clip = LocalClipboardManager.current
    var followUp by remember(targetId) { mutableStateOf("") }
    var stepsExpanded by remember(targetId) { mutableStateOf(true) }
    var promptExpanded by remember(targetId) { mutableStateOf(false) }
    var reasoningExpanded by remember(targetId) { mutableStateOf(false) }
    var elapsedSec by remember(targetId) { mutableIntStateOf(0) }

    LaunchedEffect(visible, targetId, sub?.status) {
        while (visible && sub?.status == "running") {
            val start = sub.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            elapsedSec = (((System.currentTimeMillis() - start).coerceAtLeast(0L)) / 1000L).toInt()
            st.refreshBgJobs()
            delay(800)
        }
        if (visible && sub != null && sub.finishedAt > sub.createdAt && sub.createdAt > 0L) {
            elapsedSec = ((sub.finishedAt - sub.createdAt) / 1000L).toInt().coerceAtLeast(1)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutHorizontally(tween(200)) { it / 2 }
    ) {
        val current = sub ?: return@AnimatedVisibility
        val isRunning = current.status == "running"
        val statusColor = when (current.status) {
            "running" -> skin.accent
            "done" -> skin.ok
            "stopped" -> skin.warn
            else -> skin.bad
        }
        val statusLabel = when (current.status) {
            "running" -> if (zh) "执行中" else "Running"
            "done" -> if (zh) "已完成" else "Done"
            "stopped" -> if (zh) "已停止" else "Stopped"
            else -> if (zh) "异常" else "Error"
        }

        Box(Modifier.fillMaxSize()) {
            // Dimmed scrim on left to dismiss cleanly
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (skin.dark) 0.56f else 0.34f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { st.closeInspectorDrawers() }
            )

            // Right-aligned slide-over panel
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.90f)
                    .widthIn(max = 440.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .background(skin.paper)
                    .border(0.8.dp, skin.hair, RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .statusBarsPadding()
                    .imePadding()
                    .navigationBarsPadding()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(skin.card)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRunning) {
                        DraSpinRing(size = 15.dp, color = skin.accent, strokeWidth = 2.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = current.displayName,
                            style = T.h3,
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            if (current.role.isNotBlank() && current.role != current.displayName) {
                                append(current.role).append(" · ")
                            }
                            append(current.id)
                            if (elapsedSec > 0) append(" · ${elapsedSec}s")
                        }
                        Txt(
                            value = meta,
                            style = T.micro,
                            color = skin.faint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Pill(text = statusLabel, bg = statusColor.copy(0.14f), fg = statusColor)
                    if (isRunning) {
                        Pill(
                            text = if (zh) "停止" else "Stop",
                            bg = skin.bad.copy(0.14f),
                            fg = skin.bad
                        ) { st.stopSubagent(current.id) }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(skin.card2)
                            .clickable { st.closeInspectorDrawers() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.X, contentDescription = "Close", tint = skin.sub, modifier = Modifier.size(16.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))

                // Multi-subagent Tab switcher strip (1-tap comparison across parallel workers)
                val peerSubs = remember(st.subagents, current.sessionId) {
                    val sameSess = st.subagents.filter { it.sessionId == current.sessionId }
                    if (sameSess.size >= 2) sameSess else st.subagents
                }
                if (peerSubs.size >= 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(skin.card.copy(alpha = 0.7f))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        peerSubs.take(10).forEach { peer ->
                            val selected = peer.id == current.id
                            val dotColor = when (peer.status) {
                                "running" -> skin.accent
                                "done" -> skin.ok
                                "stopped" -> skin.warn
                                else -> skin.bad
                            }
                            Surface(
                                onClick = { st.openSubagentDrawer(peer.id) },
                                shape = RoundedCornerShape(99.dp),
                                color = if (selected) skin.accentSoft else skin.card2
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    DraPulseDot(color = dotColor, size = 5.5.dp, active = peer.status == "running")
                                    Txt(
                                        value = peer.displayName,
                                        style = T.microBold,
                                        color = if (selected) skin.accent else skin.ink,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(skin.hair))
                }

                // Single scrollable LazyColumn body (never locks vertical scrolling)
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Assigned Task Prompt
                    item("sub_prompt") {
                        WarmCard(onClick = { promptExpanded = !promptExpanded }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Txt(
                                    value = if (zh) "任务指令" else "Assigned Task",
                                    style = T.microBold,
                                    color = skin.sub,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (promptExpanded) Lu.ChevronDown else Lu.ChevronRight,
                                    contentDescription = null,
                                    tint = skin.faint,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            Txt(
                                value = current.prompt.ifBlank { if (zh) "(无任务说明)" else "(no prompt)" },
                                style = T.cap,
                                color = skin.ink2,
                                maxLines = if (promptExpanded) 40 else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 2. Live Execution Process Steps
                    item("sub_steps_card") {
                        WarmCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { stepsExpanded = !stepsExpanded },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Txt(
                                    value = if (zh) "执行过程 (${current.steps.size} 步)" else "Process Steps (${current.steps.size})",
                                    style = T.capBold,
                                    color = skin.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (stepsExpanded) Lu.ChevronDown else Lu.ChevronRight,
                                    contentDescription = null,
                                    tint = skin.faint,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            if (stepsExpanded) {
                                Spacer(Modifier.height(8.dp))
                                if (current.steps.isEmpty()) {
                                    Txt(
                                        value = if (isRunning) (if (zh) "正在分析任务并调用工具…" else "Analyzing and calling tools…")
                                        else (if (zh) "本次执行未调用外部工具（纯推理完成）。" else "Completed without external tool calls."),
                                        style = T.micro,
                                        color = skin.faint
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        current.steps.forEach { step ->
                                            var detailOpen by remember(step.id) { mutableStateOf(false) }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(skin.card2)
                                                    .clickable { if (step.detail.isNotBlank()) detailOpen = !detailOpen }
                                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    DraPulseDot(
                                                        color = if (!step.done) skin.accent else if (step.ok) skin.ok else skin.bad,
                                                        size = 6.dp,
                                                        active = !step.done
                                                    )
                                                    Spacer(Modifier.width(7.dp))
                                                    Txt(
                                                        value = step.title,
                                                        style = T.microBold,
                                                        color = skin.ink,
                                                        maxLines = if (detailOpen) 4 else 1,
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
                                                    Spacer(Modifier.height(5.dp))
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(7.dp))
                                                            .background(skin.paper)
                                                            .padding(7.dp)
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

                    // 3. Optional Reasoning block
                    if (current.reasoning.isNotBlank()) {
                        item("sub_reasoning") {
                            WarmCard(onClick = { reasoningExpanded = !reasoningExpanded }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Txt(
                                        value = if (zh) "思考过程 (${current.reasoning.length} 字)" else "Reasoning (${current.reasoning.length})",
                                        style = T.microBold,
                                        color = skin.sub,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (reasoningExpanded) Lu.ChevronDown else Lu.ChevronRight,
                                        contentDescription = null,
                                        tint = skin.faint,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                if (reasoningExpanded) {
                                    Spacer(Modifier.height(6.dp))
                                    Txt(value = current.reasoning, style = T.micro, color = skin.sub)
                                }
                            }
                        }
                    }

                    // 4. Live/Final Formatted Output
                    item("sub_output") {
                        WarmCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Txt(
                                    value = if (zh) "子智能体输出内容" else "Subagent Output",
                                    style = T.capBold,
                                    color = skin.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                if (current.output.isNotBlank()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Surface(
                                            onClick = { st.adoptSubagentToThread(current.id, continueWithAi = false) },
                                            shape = RoundedCornerShape(7.dp),
                                            color = skin.accentSoft
                                        ) {
                                            Txt(
                                                value = if (zh) "采纳回主对话" else "Adopt",
                                                style = T.microBold,
                                                color = skin.accent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        Surface(
                                            onClick = {
                                                clip.setText(AnnotatedString(current.output))
                                                st.showToast(if (zh) "已复制子智能体输出" else "Copied output")
                                            },
                                            shape = RoundedCornerShape(7.dp),
                                            color = skin.card2
                                        ) {
                                            Txt(
                                                value = if (zh) "复制" else "Copy",
                                                style = T.microBold,
                                                color = skin.sub,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            if (current.output.isBlank()) {
                                if (isRunning) {
                                    DraSessionSkeleton()
                                } else {
                                    Txt(
                                        value = if (zh) "(暂无输出内容)" else "(No output yet)",
                                        style = T.cap,
                                        color = skin.faint
                                    )
                                }
                            } else {
                                MarkdownBody(
                                    text = current.output,
                                    stylePreset = st.replyStylePreset,
                                    selectable = !isRunning,
                                    onCopied = { st.showToast(if (zh) "已复制" else "Copied") },
                                    onOpenUrl = { url -> st.openMiniBrowser(url) }
                                )
                            }
                        }
                    }
                }

                // Bottom Follow-up composer for this Subagent
                Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(skin.card)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WarmInput(
                        value = followUp,
                        onValueChange = { followUp = it },
                        placeholder = if (isRunning) {
                            if (zh) "等待当前子任务完成后可继续追问…" else "Wait for current step to finish…"
                        } else {
                            if (zh) "向「${current.displayName}」追加指令…" else "Send follow-up to ${current.displayName}…"
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SolidBtn(
                        text = if (zh) "追问" else "Send",
                        height = 40.dp,
                        enabled = !isRunning && followUp.isNotBlank()
                    ) {
                        val msg = followUp.trim()
                        if (msg.isNotBlank()) {
                            followUp = ""
                            st.messageSubagent(current.id, msg)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Right-side slide-over inspector drawer for any Background Shell Job.
 * Shows live streaming stdout/stderr, command, exit code, copy & kill actions.
 */
@Composable
fun BgJobSideDrawer(st: AppState) {
    val targetId = st.inspectingJobId
    val job = remember(targetId, st.jobs) {
        if (targetId == null) null else st.jobs.firstOrNull { it.id == targetId }
    }
    val visible = targetId != null && job != null
    BackHandler(enabled = visible) { st.closeInspectorDrawers() }

    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val clip = LocalClipboardManager.current
    var liveLog by remember(targetId) { mutableStateOf("") }
    var elapsedSec by remember(targetId) { mutableIntStateOf(0) }

    LaunchedEffect(visible, targetId, job?.status) {
        if (visible && targetId != null) {
            liveLog = st.readBgJobOutput(targetId)
        }
        while (visible && targetId != null && job?.status == "running") {
            val start = job.startedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            elapsedSec = (((System.currentTimeMillis() - start).coerceAtLeast(0L)) / 1000L).toInt()
            st.refreshBgJobs()
            liveLog = st.readBgJobOutput(targetId)
            delay(900)
        }
        if (visible && targetId != null && job != null) {
            liveLog = st.readBgJobOutput(targetId)
            if (job.finishedAt > job.startedAt && job.startedAt > 0L) {
                elapsedSec = ((job.finishedAt - job.startedAt) / 1000L).toInt().coerceAtLeast(1)
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutHorizontally(tween(200)) { it / 2 }
    ) {
        val current = job ?: return@AnimatedVisibility
        val isRunning = current.status == "running"
        val statusColor = when (current.status) {
            "running" -> skin.accent
            "done" -> skin.ok
            else -> skin.bad
        }

        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (skin.dark) 0.56f else 0.34f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { st.closeInspectorDrawers() }
            )

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.90f)
                    .widthIn(max = 440.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .background(skin.paper)
                    .border(0.8.dp, skin.hair, RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(skin.card)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRunning) {
                        DraSpinRing(size = 15.dp, color = skin.accent, strokeWidth = 2.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "后台任务 · ${current.id}" else "Job · ${current.id}",
                            style = T.h3,
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(current.status)
                            current.exitCode?.let { append(" · exit=$it") }
                            if (elapsedSec > 0) append(" · ${elapsedSec}s")
                        }
                        Txt(value = meta, style = T.micro, color = skin.faint)
                    }
                    if (isRunning) {
                        Pill(
                            text = if (zh) "终止任务" else "Kill",
                            bg = skin.bad.copy(0.14f),
                            fg = skin.bad
                        ) {
                            st.killJob(current.id)
                            liveLog = st.readBgJobOutput(current.id)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(skin.card2)
                            .clickable { st.closeInspectorDrawers() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.X, contentDescription = "Close", tint = skin.sub, modifier = Modifier.size(16.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))

                val logLines = remember(liveLog) {
                    if (liveLog.isBlank()) emptyList() else liveLog.lines()
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item("job_cmd_card") {
                        WarmCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Txt(
                                    value = if (zh) "执行命令" else "Command",
                                    style = T.microBold,
                                    color = skin.sub,
                                    modifier = Modifier.weight(1f)
                                )
                                Txt(
                                    value = if (zh) "复制命令" else "Copy",
                                    style = T.microBold,
                                    color = skin.accent,
                                    modifier = Modifier.clickable {
                                        clip.setText(AnnotatedString(current.cmd))
                                        st.showToast(if (zh) "已复制命令" else "Command copied")
                                    }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(skin.card2)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(9.dp)
                            ) {
                                Txt(value = current.cmd, style = T.mono, color = skin.ink, softWrap = false)
                            }
                        }
                    }

                    item("job_log_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Txt(
                                value = if (zh) "实时输出日志 (${logLines.size} 行)" else "Output Log (${logLines.size} lines)",
                                style = T.capBold,
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = {
                                    st.refreshBgJobs()
                                    liveLog = st.readBgJobOutput(current.id)
                                },
                                shape = RoundedCornerShape(7.dp),
                                color = skin.card2
                            ) {
                                Txt(
                                    value = if (zh) "刷新" else "Refresh",
                                    style = T.microBold,
                                    color = skin.sub,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            if (liveLog.isNotBlank()) {
                                Surface(
                                    onClick = {
                                        clip.setText(AnnotatedString(liveLog))
                                        st.showToast(if (zh) "已复制完整日志" else "Log copied")
                                    },
                                    shape = RoundedCornerShape(7.dp),
                                    color = skin.accentSoft
                                ) {
                                    Txt(
                                        value = if (zh) "复制日志" else "Copy Log",
                                        style = T.microBold,
                                        color = skin.accent,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (logLines.isEmpty()) {
                        item("job_log_empty") {
                            WarmCard {
                                Txt(
                                    value = if (isRunning) {
                                        if (zh) "任务正在后台运行，等待标准输出…" else "Job is running, waiting for output…"
                                    } else {
                                        if (zh) "(该后台任务没有产生标准输出)" else "(No stdout/stderr output)"
                                    },
                                    style = T.cap,
                                    color = skin.faint
                                )
                            }
                        }
                    } else {
                        // Chunk lines in groups of 40 so LazyColumn stays super smooth even for huge logs
                        val chunks = logLines.chunked(40)
                        items(chunks.indices.toList(), key = { "chunk_$it" }) { idx ->
                            val chunkText = chunks[idx].joinToString("\n")
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(skin.card)
                                    .border(0.7.dp, skin.hair, RoundedCornerShape(10.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Txt(
                                    value = chunkText,
                                    style = T.mono.copy(lineHeight = 18.sp),
                                    color = skin.ink2,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
