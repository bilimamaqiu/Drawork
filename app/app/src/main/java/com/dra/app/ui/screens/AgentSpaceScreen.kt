package com.dra.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.data.local.SessionEntry
import com.dra.app.harness.ApprovalOutcome
import com.dra.app.harness.EngineRuntimes
import com.dra.app.harness.SubagentRecord
import com.dra.app.harness.TrackedFileChange
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route
import com.dra.app.vm.SessionLiveState
import kotlinx.coroutines.delay

data class TaskBoardSummary(
    val todosDone: Int,
    val todosTotal: Int,
    val currentTurnStepCount: Int,
    val fileChangeCount: Int,
    val activeBgCount: Int,
    val totalBgCount: Int,
    val hasPendingApproval: Boolean
)

fun buildTaskBoardSummary(
    sess: SessionEntry,
    live: SessionLiveState,
    fileChanges: List<TrackedFileChange>,
    subagents: List<SubagentRecord>,
    jobs: List<EngineRuntimes.BgJob>
): TaskBoardSummary {
    val activeBg = subagents.count { it.status == "running" } + jobs.count { it.status == "running" }
    return TaskBoardSummary(
        todosDone = sess.todos.count { it.status == "done" },
        todosTotal = sess.todos.size,
        currentTurnStepCount = live.currentTurnSteps.size,
        fileChangeCount = fileChanges.size,
        activeBgCount = activeBg,
        totalBgCount = subagents.size + jobs.size,
        hasPendingApproval = live.pendingApproval != null
    )
}

/**
 * 05 TaskPanelScreen — Clean, structured 3-section Task Execution Board for the active session:
 * 1. Current Turn Progress, Approval Gate & Interactive Todo Checklist
 * 2. Produced Files & Quick Preview / Diff
 * 3. Background Jobs & Parallel Subagents
 */
@Composable
fun TaskPanelScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val sess = st.currentSession()
    val live = st.liveOf(sess.id)

    var tick by remember { mutableIntStateOf(0) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var activeSegment by remember { mutableStateOf("tasks") }
    var newTodoText by remember { mutableStateOf("") }
    var expandedDiffPath by remember { mutableStateOf<String?>(null) }
    var expandedBgId by remember { mutableStateOf<String?>(null) }
    var showSpawnSub by remember { mutableStateOf(false) }
    var subName by remember { mutableStateOf("") }
    var subRole by remember { mutableStateOf(if (zh) "专项分析助手" else "Research Worker") }
    var subPrompt by remember { mutableStateOf("") }
    var showAddSchedule by remember { mutableStateOf(false) }
    var schedTitle by remember { mutableStateOf("") }
    var schedKind by remember { mutableStateOf("daily_briefing") }
    var schedPrompt by remember { mutableStateOf("") }
    var schedInterval by remember { mutableStateOf("720") }
    var schedNotifyAlways by remember { mutableStateOf(false) }

    val scopedSubs = remember(st.subagents, sess.id, st.currentSessionId, tick) {
        st.subagents.filter {
            it.sessionId == sess.id || it.sessionId.isBlank() ||
                (sess.id == st.currentSessionId && it.sessionId == "main")
        }.ifEmpty { st.subagents }
    }
    val scopedJobs = remember(st.jobs, sess.id, st.currentSessionId, tick) {
        st.jobs.filter {
            it.sessionId == sess.id || it.sessionId.isBlank() ||
                (sess.id == st.currentSessionId && it.sessionId == "main")
        }.ifEmpty { st.jobs }
    }
    val scopedChanges = remember(st.fileChanges, sess.workspaceId, st.activeWorkspace.id) {
        if (sess.workspaceId == st.activeWorkspace.id) st.fileChanges else emptyList()
    }
    val summary = remember(sess, live, scopedChanges, scopedSubs, scopedJobs) {
        buildTaskBoardSummary(sess, live, scopedChanges, scopedSubs, scopedJobs)
    }

    LaunchedEffect(live.running, live.runStartedAt) {
        if (!live.running) {
            elapsedSec = 0
        } else {
            while (live.running) {
                elapsedSec = (((System.currentTimeMillis() - live.runStartedAt).coerceAtLeast(0L)) / 1000L).toInt()
                delay(500)
            }
        }
    }

    LaunchedEffect(summary.activeBgCount) {
        while (summary.activeBgCount > 0) {
            delay(1000)
            st.refreshBgJobs()
            tick++
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
    ) {
        // Clean header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircleBtn(icon = Lu.Menu, size = 34.dp) { st.drawerOpen = true }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(
                        value = if (zh) "实时控制中心" else "Execution Control Center",
                        style = T.h2,
                        color = skin.ink
                    )
                    if (live.running) {
                        Pill(text = if (zh) "执行中" else "LIVE", bg = skin.accentSoft, fg = skin.accent)
                    }
                }
                Txt(
                    value = sess.title.ifBlank { if (zh) "当前会话" else "Active Session" },
                    style = T.micro,
                    color = skin.sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = {
                    val htmlCandidate = scopedChanges.firstOrNull {
                        it.status != "D" && (it.path.endsWith(".html", true) || it.path.endsWith(".htm", true))
                    }?.path ?: st.miniBrowserTarget.ifBlank { "about:blank" }
                    st.openMiniBrowser(htmlCandidate)
                },
                shape = RoundedCornerShape(99.dp),
                color = skin.accentSoft,
                border = BorderStroke(0.75.dp, skin.accent.copy(alpha = 0.32f))
            ) {
                Txt(
                    value = if (zh) "小窗" else "Browser",
                    style = T.microBold,
                    color = skin.accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Surface(
                onClick = { st.navigate(Route.Home(0)) },
                shape = RoundedCornerShape(99.dp),
                color = skin.card2,
                border = BorderStroke(0.75.dp, skin.hair)
            ) {
                Txt(
                    value = if (zh) "回对话" else "Chat",
                    style = T.microBold,
                    color = skin.ink,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }

        val sessionTask = remember(st.kernelTasksList, sess.id) {
            st.kernelTasksList.firstOrNull { it.sessionId == sess.id }
        }
        KernelControlBar(
            st = st,
            sessionId = sess.id,
            activeTask = sessionTask,
            isRunning = live.running,
            elapsedSec = elapsedSec,
            zh = zh
        )
        Spacer(Modifier.height(8.dp))
        ControlCenterSegmentBar(
            selectedTab = activeSegment,
            onSelect = { activeSegment = it },
            auditCount = st.sandboxAudits.size,
            workerCount = scopedSubs.size + scopedJobs.size,
            zh = zh
        )
        Spacer(Modifier.height(8.dp))

        val activeSpaceQuestion = live.pendingQuestionRequest ?: live.pendingQuestion?.let { q ->
            remember(q, sess.id, st.activeBackendForSession(sess.id)) {
                com.dra.app.harness.UserQuestionCodec.fromLegacyString(
                    q,
                    sourceBackend = st.activeBackendForSession(sess.id).wireId
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (activeSegment == "runtimes") {
                item("cc_runtimes") {
                    ControlCenterRuntimesColumn(
                        st = st,
                        scopedSubs = scopedSubs,
                        scopedJobs = scopedJobs,
                        onSpawnSubagent = { showSpawnSub = true },
                        zh = zh
                    )
                }
            } else if (activeSegment == "sandbox") {
                item("cc_sandbox") {
                    ControlCenterSandboxColumn(st = st, zh = zh)
                }
            } else {
            // Compact 3-metric overview strip
            item("metrics_strip") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BoardMetricTile(
                        label = if (zh) "待办进度" else "Todos",
                        value = if (summary.todosTotal > 0) "${summary.todosDone}/${summary.todosTotal}" else "0",
                        accent = summary.todosTotal > 0 && summary.todosDone < summary.todosTotal,
                        modifier = Modifier.weight(1f)
                    )
                    BoardMetricTile(
                        label = if (zh) "产出文件" else "Outputs",
                        value = "${summary.fileChangeCount}",
                        accent = summary.fileChangeCount > 0,
                        modifier = Modifier.weight(1f)
                    )
                    BoardMetricTile(
                        label = if (zh) "后台协同" else "Workers",
                        value = if (summary.activeBgCount > 0) {
                            if (zh) "${summary.activeBgCount} 运行" else "${summary.activeBgCount} active"
                        } else "${summary.totalBgCount}",
                        accent = summary.activeBgCount > 0,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Interactive AI Question Card if paused waiting on user answers
            if (activeSpaceQuestion != null) {
                item("ask_user_question_gate") {
                    AskUserQuestionCard(
                        request = activeSpaceQuestion,
                        zh = zh,
                        onSubmit = { resp -> st.resolveQuestionResponse(resp, sess.id) },
                        onCancel = {
                            st.resolveQuestionResponse(
                                com.dra.app.harness.UserQuestionResponse(cancelled = true),
                                sess.id
                            )
                        }
                    )
                }
            }

            // Priority Approval Gate Card if paused waiting on user confirmation
            live.pendingApproval?.let { req ->
                item("approval_gate") {
                    WarmCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lu.ShieldAlert, contentDescription = null, tint = skin.accent, modifier = Modifier.size(16.dp))
                            Txt(
                                value = if (zh) "待确认权限操作 · ${req.title}" else "Approval Needed · ${req.title}",
                                style = T.capBold,
                                color = skin.accent,
                                modifier = Modifier.weight(1f)
                            )
                            Pill(text = req.tool, bg = skin.accentSoft, fg = skin.accent)
                        }
                        Spacer(Modifier.height(6.dp))
                        Txt(
                            value = req.detail.take(180),
                            style = T.mono,
                            color = skin.sub,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineBtn(if (zh) "拒绝" else "Deny", Modifier.weight(0.8f), height = 34.dp, fg = skin.bad) {
                                st.resolveApproval(ApprovalOutcome.DENY, sess.id)
                            }
                            SolidBtn(if (zh) "允许本次" else "Allow Once", Modifier.weight(1f), height = 34.dp) {
                                st.resolveApproval(ApprovalOutcome.ALLOW_ONCE, sess.id)
                            }
                            if (req.allowSessionBypass) {
                                OutlineBtn(if (zh) "本会话放行" else "Session", Modifier.weight(1f), height = 34.dp) {
                                    st.resolveApproval(ApprovalOutcome.ALLOW_TOOL_SESSION, sess.id)
                                }
                            }
                        }
                    }
                }
            }

            // ── SECTION 1: Current Turn Progress & Session Todo Checklist ──
            item("sec_1_header") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Txt(
                        value = if (zh) "1. 本轮进度与待办" else "1. Progress & Checklist",
                        style = T.capBold,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    if (sess.steps.isNotEmpty() || live.currentTurnSteps.isNotEmpty()) {
                        Txt(
                            value = if (zh) "按轮过程记录 >" else "Turn logs >",
                            style = T.microBold,
                            color = skin.accent,
                            modifier = Modifier.clickable { st.navigate(Route.Process) }
                        )
                    }
                }
            }

            if (live.running) {
                item("live_turn_card") {
                    WarmCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DraSpinRing(size = 14.dp, color = skin.accent, strokeWidth = 1.8.dp)
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = if (zh) "本轮正在执行 · ${elapsedSec}s" else "Running current turn · ${elapsedSec}s",
                                    style = T.capBold,
                                    color = skin.ink
                                )
                                val curStepTitle = live.currentTurnSteps.lastOrNull()?.title
                                    ?: if (zh) "正在思考并规划步骤…" else "Thinking…"
                                Txt(
                                    value = curStepTitle,
                                    style = T.micro,
                                    color = skin.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Pill(text = if (zh) "停止" else "Stop", bg = skin.bad.copy(0.14f), fg = skin.bad) {
                                st.stopTurn(sess.id)
                            }
                        }
                        if (live.currentTurnSteps.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                live.currentTurnSteps.takeLast(4).forEach { step ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        DraPulseDot(
                                            color = if (!step.done) skin.accent else if (step.ok) skin.ok else skin.bad,
                                            size = 6.dp,
                                            active = !step.done
                                        )
                                        Txt(
                                            value = step.title,
                                            style = T.micro,
                                            color = skin.ink2,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        VerificationBadge(step.verificationStatus, zh)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item("todo_board_card") {
                WarmCard {
                    if (sess.todos.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(
                                value = if (zh) "任务清单" else "Session Todos",
                                style = T.microBold,
                                color = skin.sub,
                                modifier = Modifier.weight(1f)
                            )
                            Txt(
                                value = "${summary.todosDone} / ${summary.todosTotal}",
                                style = T.microBold,
                                color = skin.accent
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        DraProgressBar(
                            progress = if (summary.todosTotal == 0) 0f else summary.todosDone.toFloat() / summary.todosTotal.toFloat(),
                            height = 4.dp
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sess.todos.forEach { td ->
                                val isDone = td.status == "done"
                                val isDoing = td.status == "doing"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(skin.card2)
                                        .clickable { st.cycleTodoStatus(td.id) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isDone) Lu.CircleCheckBig else Lu.CircleDot,
                                        contentDescription = null,
                                        tint = when {
                                            isDone -> skin.ok
                                            isDoing -> skin.accent
                                            else -> skin.faint
                                        },
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Txt(
                                        value = td.text,
                                        style = T.cap.copy(textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None),
                                        color = if (isDone) skin.faint else skin.ink,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Pill(
                                        text = when (td.status) {
                                            "done" -> if (zh) "完成" else "Done"
                                            "doing" -> if (zh) "进行中" else "Doing"
                                            else -> if (zh) "待办" else "Todo"
                                        },
                                        bg = if (isDoing) skin.accentSoft else skin.paper,
                                        fg = if (isDoing) skin.accent else if (isDone) skin.ok else skin.sub
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    } else {
                        Txt(
                            value = if (zh) "暂无待办步骤。AI 处理复杂任务时会自动拆分清单，你也可以手动添加。" else "No todos yet. AI will populate steps automatically, or add one below.",
                            style = T.micro,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        WarmInput(
                            value = newTodoText,
                            onValueChange = { newTodoText = it },
                            placeholder = if (zh) "添加本会话待办项…" else "Add a checklist item…",
                            modifier = Modifier.weight(1f)
                        )
                        SolidBtn("+", height = 40.dp) {
                            if (newTodoText.isNotBlank()) {
                                st.addManualTodo(newTodoText.trim())
                                newTodoText = ""
                            }
                        }
                    }
                }
            }

            // ── SECTION 2: Produced Files & Quick Preview ──
            item("sec_2_header") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Txt(
                        value = if (zh) "2. 产出文件与快速预览 (${scopedChanges.size})" else "2. Outputs & Preview (${scopedChanges.size})",
                        style = T.capBold,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Txt(
                            value = if (zh) "工作区 >" else "Files >",
                            style = T.microBold,
                            color = skin.accent,
                            modifier = Modifier.clickable { st.navigate(Route.Files) }
                        )
                        Txt(
                            value = "Git >",
                            style = T.microBold,
                            color = skin.sub,
                            modifier = Modifier.clickable { st.navigate(Route.GitManager(sess.id)) }
                        )
                    }
                }
            }

            if (scopedChanges.isEmpty()) {
                item("outputs_empty") {
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lu.FileCode, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
                            Txt(
                                value = if (zh) "本会话暂未生成或修改文件，写出的网页、文档、代码或图表会汇总在这里。" else "No files produced yet in this workspace.",
                                style = T.micro,
                                color = skin.sub,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            } else {
                items(scopedChanges.take(12), key = { "fc_${it.path}" }) { fc ->
                    val ext = fc.path.substringAfterLast('.', "FILE").uppercase().take(4)
                    val isHtmlOrWeb = ext in setOf("HTML", "HTM", "SVG")
                    val showDiff = expandedDiffPath == fc.path
                    val (badgeTxt, badgeFg) = when (fc.status) {
                        "A" -> (if (zh) "新增" else "NEW") to skin.ok
                        "D" -> (if (zh) "删除" else "DEL") to skin.bad
                        else -> (if (zh) "修改" else "MOD") to skin.warn
                    }
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isHtmlOrWeb) skin.accentSoft else skin.card2)
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Txt(
                                    value = ext,
                                    style = T.microBold.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = if (isHtmlOrWeb) skin.accent else skin.sub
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
                                Txt(
                                    value = "$badgeTxt · +${fc.additions} -${fc.deletions}",
                                    style = T.micro,
                                    color = badgeFg
                                )
                            }
                            if (fc.status != "D") {
                                Surface(
                                    onClick = { st.openMiniBrowser(fc.path, fc.path.substringAfterLast('/')) },
                                    shape = RoundedCornerShape(9.dp),
                                    color = skin.btn
                                ) {
                                    Txt(
                                        value = if (isHtmlOrWeb) (if (zh) "小窗/选改" else "Preview") else (if (zh) "预览" else "Open"),
                                        style = T.microBold,
                                        color = skin.on,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            Surface(
                                onClick = { expandedDiffPath = if (showDiff) null else fc.path },
                                shape = RoundedCornerShape(9.dp),
                                color = if (showDiff) skin.accentSoft else skin.card2
                            ) {
                                Txt(
                                    value = if (showDiff) (if (zh) "收起" else "Hide") else "Diff",
                                    style = T.microBold,
                                    color = if (showDiff) skin.accent else skin.sub,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                        AnimatedVisibility(visible = showDiff) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(skin.card2)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                                    .padding(6.dp)
                            ) {
                                DiffLinesViewer(
                                    diffText = fc.diffText.ifBlank {
                                        "--- a/${fc.path}\n+++ b/${fc.path}\n${if (zh) "(无文本差异)" else "(no textual diff)"}"
                                    },
                                    maxLines = 140,
                                    maxHeight = 220.dp,
                                    zh = zh
                                )
                            }
                        }
                    }
                }
            }

            // ── SECTION 3: Background Jobs & Subagents ──
            item("sec_3_header") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Txt(
                        value = if (zh) "3. 后台任务与子代理 (${summary.totalBgCount})" else "3. Background Jobs & Subagents (${summary.totalBgCount})",
                        style = T.capBold,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = { showSpawnSub = true },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.accentSoft
                    ) {
                        Txt(
                            value = if (zh) "+ 派子代理" else "+ Subagent",
                            style = T.microBold,
                            color = skin.accent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (scopedSubs.isEmpty() && scopedJobs.isEmpty()) {
                item("bg_empty") {
                    WarmCard {
                        Txt(
                            value = if (zh) "当前无运行中的后台命令或子代理。可点击右上角「+ 派子代理」并行处理调研或代码任务。" else "No background jobs or subagents active.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                }
            } else {
                items(scopedSubs, key = { "sub_${it.id}" }) { sub ->
                    val stColor = when (sub.status) {
                        "running" -> skin.accent
                        "done" -> skin.ok
                        "stopped" -> skin.warn
                        else -> skin.bad
                    }
                    WarmCard(onClick = { st.openSubagentDrawer(sub.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DraPulseDot(color = stColor, size = 7.dp, active = sub.status == "running")
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = sub.displayName,
                                    style = T.capBold,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Txt(
                                    value = buildString {
                                        if (sub.steps.isNotEmpty()) append(if (zh) "${sub.steps.size} 步 · " else "${sub.steps.size} steps · ")
                                        append(sub.prompt)
                                    },
                                    style = T.micro,
                                    color = skin.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Pill(
                                text = when (sub.status) {
                                    "running" -> if (zh) "运行中" else "Running"
                                    "done" -> if (zh) "完成" else "Done"
                                    "stopped" -> if (zh) "已停" else "Stopped"
                                    else -> if (zh) "异常" else "Error"
                                },
                                bg = stColor.copy(0.14f),
                                fg = stColor
                            )
                            Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(14.dp))
                        }
                    }
                }

                items(scopedJobs, key = { "job_${it.id}" }) { job ->
                    val stColor = when (job.status) {
                        "running" -> skin.accent
                        "done" -> skin.ok
                        else -> skin.bad
                    }
                    WarmCard(onClick = { st.openBgJobDrawer(job.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DraPulseDot(color = stColor, size = 7.dp, active = job.status == "running")
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = job.cmd,
                                    style = T.capBold,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Txt(
                                    value = if (zh) "${job.id} · 点击查看实时日志" else "${job.id} · Tap for live logs",
                                    style = T.micro,
                                    color = skin.sub,
                                    maxLines = 1
                                )
                            }
                            if (job.status == "running") {
                                Pill(text = if (zh) "终止" else "Kill", bg = skin.bad.copy(0.14f), fg = skin.bad) {
                                    st.killJob(job.id)
                                }
                            }
                            Pill(text = job.status, bg = stColor.copy(0.14f), fg = stColor)
                            Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            // ── SECTION 4: Scheduled Automation Tasks (AlarmManager + WorkManager) ──
            item("sec_4_header") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Txt(
                        value = if (zh) "4. 定时任务与自动化 (${st.scheduledTasks.size})" else "4. Scheduled Automations (${st.scheduledTasks.size})",
                        style = T.capBold,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = { showAddSchedule = true },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.accentSoft
                    ) {
                        Txt(
                            value = if (zh) "+ 定时任务" else "+ Schedule",
                            style = T.microBold,
                            color = skin.accent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            item("sched_bg_readiness") {
                val perms = st.devicePerms
                val exactAlarmOk = st.canScheduleExactAlarms()
                if (!perms.notificationsReady || !perms.batteryUnrestrictedReady || !exactAlarmOk) {
                    WarmCard(accentBorder = true) {
                        Txt(
                            value = if (zh) "后台准时提醒保活检查（建议全开，防止退后台被系统拦截）" else "Background Wake Readiness",
                            style = T.microBold,
                            color = skin.warn
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (!perms.notificationsReady) {
                                Pill(if (zh) "开启通知权限 →" else "Enable Notif →", skin.bad.copy(0.14f), skin.bad) {
                                    st.requestBasicPhonePermissions()
                                }
                            }
                            if (!perms.batteryUnrestrictedReady) {
                                Pill(if (zh) "电池无限制 →" else "Battery OK →", skin.warn.copy(0.16f), skin.warn) {
                                    st.openBatteryOptimizationSettings()
                                }
                            }
                            if (!exactAlarmOk) {
                                Pill(if (zh) "允许精确定时 →" else "Exact Alarm →", skin.accentSoft, skin.accent) {
                                    st.openExactAlarmSettings()
                                }
                            }
                            Pill(if (zh) "自启动" else "AutoStart", skin.card2, skin.sub) {
                                st.openAutoStartSettings()
                            }
                        }
                    }
                }
            }

            if (st.scheduledTasks.isEmpty()) {
                item("sched_empty") {
                    WarmCard {
                        Txt(
                            value = if (zh) "暂无后台定时任务。可设置「每日行业简报」或「网页变动监控」，退出后台后仍通过 AlarmManager + WorkManager 双通道准时唤醒 AI 执行、自动写入对话并弹出提醒。" else "No scheduled tasks yet. Add a daily briefing or webpage watcher.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                }
            } else {
                items(st.scheduledTasks, key = { "sched_${it.id}" }) { task ->
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DraPulseDot(color = if (task.enabled) skin.ok else skin.faint, size = 7.dp, active = false)
                            Column(Modifier.weight(1f)) {
                                Txt(value = task.title, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val kindLbl = when (task.kind) {
                                    "web_watch" -> if (zh) "网页监控" else "Web Watch"
                                    "daily_briefing" -> if (zh) "定时简报" else "Briefing"
                                    else -> if (zh) "自定义" else "Custom"
                                }
                                Txt(
                                    value = if (zh) {
                                        "$kindLbl · 每 ${task.intervalMinutes} 分钟 · ${task.watchUrl.ifBlank { task.prompt }.take(32)}"
                                    } else {
                                        "$kindLbl · every ${task.intervalMinutes}m · ${task.watchUrl.ifBlank { task.prompt }.take(32)}"
                                    },
                                    style = T.micro,
                                    color = skin.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Pill(
                                text = if (task.enabled) (if (zh) "已启用" else "ON") else (if (zh) "暂停" else "OFF"),
                                bg = if (task.enabled) skin.ok.copy(0.14f) else skin.card2,
                                fg = if (task.enabled) skin.ok else skin.faint
                            ) { st.toggleScheduledTask(task.id, !task.enabled) }
                        }
                        if (task.lastSummary.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Txt(value = task.lastSummary, style = T.micro, color = skin.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(7.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(text = if (zh) "立即跑一次" else "Run Now", bg = skin.accentSoft, fg = skin.accent) {
                                st.runScheduledTaskNow(task.id)
                            }
                            if (st.sessions.any { it.id == task.effectiveSessionId() }) {
                                Pill(text = if (zh) "查看消息" else "Messages", bg = skin.ok.copy(0.14f), fg = skin.ok) {
                                    st.openSession(task.effectiveSessionId())
                                }
                            }
                            Pill(text = if (zh) "删除" else "Delete", bg = skin.bad.copy(0.12f), fg = skin.bad) {
                                st.deleteScheduledTask(task.id)
                            }
                        }
                    }
                }
            }
            } // end tasks segment
        }
    }

    if (showAddSchedule) {
        AlertDialog(
            onDismissRequest = { showAddSchedule = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "新建定时自动化任务" else "New Scheduled Task", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "daily_briefing" to (if (zh) "定时简报" else "Briefing"),
                            "web_watch" to (if (zh) "网页监控" else "Web Watch"),
                            "custom" to (if (zh) "自定义AI任务" else "Custom AI")
                        ).forEach { (k, lbl) ->
                            Pill(
                                text = lbl,
                                bg = if (schedKind == k) skin.accentSoft else skin.card2,
                                fg = if (schedKind == k) skin.accent else skin.sub
                            ) { schedKind = k }
                        }
                    }
                    WarmInput(value = schedTitle, onValueChange = { schedTitle = it }, placeholder = if (zh) "任务名称（如：AI 每日早报）" else "Task title")
                    WarmInput(
                        value = schedPrompt,
                        onValueChange = { schedPrompt = it },
                        placeholder = if (schedKind == "web_watch") {
                            if (zh) "https://...（监控目标网址）" else "https://... (target URL)"
                        } else {
                            if (zh) "抓取关键词或简报/AI执行要求" else "Search topic / AI prompt"
                        },
                        singleLine = false
                    )
                    WarmInput(value = schedInterval, onValueChange = { schedInterval = it.filter { c -> c.isDigit() } }, placeholder = if (zh) "间隔分钟数（最短 15，默认 720=12小时）" else "Interval mins (min 15)")
                    if (schedKind == "web_watch") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Txt(value = if (zh) "每次巡检都发提醒" else "Notify on every check", style = T.microBold, color = skin.ink)
                                Txt(value = if (zh) "关闭时仅在网页有变动或抓取出错时发通知" else "When off, alerts only on change or error", style = T.nano, color = skin.faint)
                            }
                            Switch(checked = schedNotifyAlways, onCheckedChange = { schedNotifyAlways = it })
                        }
                    }
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "保存并启用" else "Save") {
                    if (schedTitle.isNotBlank() && schedPrompt.isNotBlank()) {
                        st.addScheduledTask(
                            title = schedTitle.trim(),
                            kind = schedKind,
                            prompt = schedPrompt.trim(),
                            watchUrl = if (schedKind == "web_watch") schedPrompt.trim() else "",
                            intervalMinutes = (schedInterval.toIntOrNull() ?: 720).coerceIn(15, 10080),
                            notifyAlways = schedNotifyAlways
                        )
                        schedTitle = ""
                        schedPrompt = ""
                        schedNotifyAlways = false
                        showAddSchedule = false
                    }
                }
            },
            dismissButton = { OutlineBtn(if (zh) "取消" else "Cancel") { showAddSchedule = false } }
        )
    }

    if (showSpawnSub) {
        AlertDialog(
            onDismissRequest = { showSpawnSub = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "派发并行子代理" else "Spawn Subagent", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        st.subagentTemplates.forEach { tpl ->
                            Pill(text = "@${tpl.displayName(zh)}", bg = skin.accentSoft, fg = skin.accent) {
                                subName = tpl.displayName(zh)
                                subRole = tpl.displayRole(zh)
                                if (subPrompt.isBlank()) subPrompt = tpl.displayPrompt(zh)
                            }
                        }
                    }
                    WarmInput(
                        value = subName,
                        onValueChange = { subName = it },
                        placeholder = if (zh) "子代理命名（如：竞品调研员 / 代码审校员）" else "Display name (optional)"
                    )
                    WarmInput(
                        value = subRole,
                        onValueChange = { subRole = it },
                        placeholder = if (zh) "职责定位（如：信息检索 / 代码审查）" else "Role"
                    )
                    WarmInput(
                        value = subPrompt,
                        onValueChange = { subPrompt = it },
                        placeholder = if (zh) "输入希望子代理独立完成的任务…" else "Task instructions",
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "开始执行" else "Start") {
                    if (subPrompt.isNotBlank()) {
                        st.spawnManualSubagent(
                            role = subRole.ifBlank { "Worker" },
                            prompt = subPrompt.trim(),
                            sessionId = sess.id,
                            name = subName.trim()
                        )
                        subName = ""
                        subPrompt = ""
                        showSpawnSub = false
                    }
                }
            },
            dismissButton = {
                OutlineBtn(if (zh) "取消" else "Cancel") { showSpawnSub = false }
            }
        )
    }
}

@Composable
private fun BoardMetricTile(
    label: String,
    value: String,
    accent: Boolean,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(skin.card)
            .border(0.75.dp, if (accent) skin.accent.copy(alpha = 0.35f) else skin.hair, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Txt(value = label, style = T.micro, color = skin.sub, maxLines = 1)
        Txt(
            value = value,
            style = T.h3,
            color = if (accent) skin.accent else skin.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
