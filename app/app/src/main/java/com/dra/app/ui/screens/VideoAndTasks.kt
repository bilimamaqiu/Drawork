package com.dra.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route

/**
 * 10 Tasks Tab — Dynamic HeroBand overview, interactive Todo checklist, plus Jobs & Agents links.
 */
@Composable
fun TasksScreen(st: AppState) {
    val skin = LocalSkin.current
    val sess = st.currentSession()
    val todos = sess.todos
    val doneCount = todos.count { it.status == "done" }
    val activeJobs = st.jobs.count { it.status == "running" }
    var newTodo by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("tasks"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Workflow,
            onRight = { st.navigate(Route.Jobs) }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                HeroBand {
                    Txt(value = tr("overview"), style = T.capBold, color = skin.bandInk.copy(alpha = 0.72f))
                    Spacer(Modifier.height(6.dp))
                    Txt(value = "$doneCount / ${todos.size} ${tr("todos")}", style = T.heroNum, color = skin.bandInk)
                    Spacer(Modifier.height(6.dp))
                    Txt(
                        value = "${st.sessions.size} ${tr("sessions")} · $activeJobs ${tr("bg_jobs")} · ${st.subagents.size} ${tr("agents_wf")}",
                        style = T.cap,
                        color = skin.bandInk.copy(alpha = 0.8f)
                    )
                    Spacer(Modifier.height(10.dp))
                    DraProgressBar(
                        progress = if (todos.isEmpty()) 0f else (doneCount.toFloat() / todos.size.toFloat()),
                        height = 5.dp,
                        accentColor = skin.bandInk,
                        trackColor = skin.bandInk.copy(alpha = 0.22f)
                    )
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WarmCard(modifier = Modifier.weight(1f), onClick = { st.navigate(Route.Jobs) }) {
                        Txt(value = tr("bg_jobs"), style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(4.dp))
                        Txt(value = "${st.jobs.size} ${tr("jobs_total")} · $activeJobs", style = T.cap, color = skin.accent)
                    }
                    WarmCard(modifier = Modifier.weight(1f), onClick = { st.navigate(Route.Agents) }) {
                        Txt(value = tr("agents_wf"), style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(4.dp))
                        Txt(value = "${st.subagents.size} ${tr("workers_unit")}", style = T.cap, color = skin.sub)
                    }
                }
            }

            item {
                SectionHeader(tr("todos"), "${todos.size}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WarmInput(value = newTodo, onValueChange = { newTodo = it }, placeholder = tr("add_todo"), modifier = Modifier.weight(1f))
                    SolidBtn("+", height = 42.dp) {
                        if (newTodo.isNotBlank()) { st.addManualTodo(newTodo); newTodo = "" }
                    }
                }
            }

            if (todos.isEmpty()) {
                item {
                    WarmCard {
                        Txt(value = tr("todos_empty"), style = T.cap, color = skin.sub)
                    }
                }
            }

            itemsIndexed(todos, key = { idx, t -> "${idx}_${t.id}" }) { _, t ->
                val isDone = t.status == "done"
                WarmCard(onClick = { st.cycleTodoStatus(t.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isDone) Lu.CircleCheckBig else Lu.CircleDot,
                            contentDescription = null,
                            tint = when (t.status) {
                                "done" -> skin.ok
                                "doing" -> skin.accent
                                else -> skin.faint
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Txt(
                            value = t.text,
                            style = T.body.copy(textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None),
                            color = if (isDone) skin.faint else skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Pill(
                            text = t.status,
                            bg = if (t.status == "doing") skin.accentSoft else skin.card2,
                            fg = if (t.status == "doing") skin.accent else skin.sub
                        )
                    }
                }
            }
        }
    }
}

/**
 * 11 Jobs — Live background shell jobs list, log inspection, and stop controls.
 */
@Composable
fun JobsScreen(st: AppState) {
    val skin = LocalSkin.current
    var cmd by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("bg_jobs"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.RefreshCw,
            onRight = { st.jobs = st.app.runtimes.listJobs() }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                WarmCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        WarmInput(value = cmd, onValueChange = { cmd = it }, placeholder = "ls -la && uname -a", modifier = Modifier.weight(1f))
                        SolidBtn("Run", height = 42.dp) {
                            if (cmd.isNotBlank()) { st.startQuickJob(cmd); cmd = "" }
                        }
                    }
                }
            }

            if (st.jobs.isEmpty()) {
                item { WarmCard { Txt(value = "No background jobs launched yet.", style = T.cap, color = skin.sub) } }
            }

            itemsIndexed(st.jobs, key = { idx, j -> "${idx}_${j.id}" }) { _, j ->
                WarmCard(onClick = { st.openBgJobDrawer(j.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = "${j.id} · ${j.cmd}", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = if (LocalLang.current != "en") "点击右侧滑出查看完整实时日志" else "Tap to inspect full live logs",
                                style = T.micro,
                                color = skin.faint
                            )
                        }
                        Pill(
                            text = j.status,
                            bg = when (j.status) {
                                "running" -> skin.accentSoft
                                "done" -> skin.ok.copy(0.15f)
                                else -> skin.bad.copy(0.15f)
                            },
                            fg = when (j.status) {
                                "running" -> skin.accent
                                "done" -> skin.ok
                                else -> skin.bad
                            }
                        )
                        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(14.dp))
                    }
                    val out = synchronized(j.output) { j.output.toString() }
                    if (out.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        QuoteCard { Txt(value = out.takeLast(320), style = T.mono, color = skin.sub, maxLines = 4) }
                    }
                    if (j.status == "running") {
                        Spacer(Modifier.height(8.dp))
                        OutlineBtn(tr("stop"), fg = skin.bad) { st.killJob(j.id) }
                    }
                }
            }
        }
    }
}

/**
 * 12 Agents & Workflows — Spawn parallel subagents & inspect real worker results.
 */
@Composable
fun AgentsScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var showSpawn by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(if (zh) "代码与资料研究员" else "Code Researcher") }
    var prompt by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("agents_wf"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Plus,
            rightSolid = true,
            onRight = { showSpawn = true }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (st.subagents.isEmpty()) {
                item {
                    WarmCard {
                        Txt(value = tr("agents_empty"), style = T.cap, color = skin.sub)
                    }
                }
            }
            items(st.subagents, key = { it.id }) { a ->
                val stColor = when (a.status) {
                    "done" -> skin.ok
                    "running" -> skin.accent
                    "stopped" -> skin.warn
                    else -> skin.bad
                }
                WarmCard(onClick = { st.openSubagentDrawer(a.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraPulseDot(color = stColor, size = 7.dp, active = a.status == "running")
                        Column(Modifier.weight(1f)) {
                            Txt(value = a.displayName, style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = buildString {
                                    if (a.role.isNotBlank() && a.role != a.displayName) append("${a.role} · ")
                                    append("${a.steps.size} ${if (zh) "步" else "steps"}")
                                    append(if (zh) " · 点击右侧滑出查看过程与内容" else " · Tap to inspect")
                                },
                                style = T.micro,
                                color = skin.faint,
                                maxLines = 1
                            )
                        }
                        Pill(
                            text = when (a.status) {
                                "running" -> if (zh) "执行中" else "Running"
                                "done" -> if (zh) "完成" else "Done"
                                "stopped" -> if (zh) "已停" else "Stopped"
                                else -> if (zh) "异常" else "Error"
                            },
                            bg = stColor.copy(0.15f),
                            fg = stColor
                        )
                        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Txt(value = a.prompt, style = T.cap, color = skin.sub, maxLines = 2)
                    if (a.output.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        QuoteCard { Txt(value = a.output.take(260), style = T.cap, color = skin.ink2, maxLines = 4) }
                    }
                }
            }
        }
    }

    if (showSpawn) {
        DraAlertDialog(
            onDismissRequest = { showSpawn = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = tr("spawn_agent"), style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarmInput(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = if (zh) "子智能体命名（如：竞品调研员）" else "Display name (optional)"
                    )
                    WarmInput(value = role, onValueChange = { role = it }, placeholder = if (zh) "角色定位" else "Role")
                    WarmInput(value = prompt, onValueChange = { prompt = it }, placeholder = if (zh) "任务指令" else "Task instructions", singleLine = false)
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "启动" else "Start") {
                    if (prompt.isNotBlank()) {
                        st.spawnManualSubagent(role, prompt, name = name.trim())
                        name = ""
                        prompt = ""
                        showSpawn = false
                    }
                }
            },
            dismissButton = { OutlineBtn(if (zh) "取消" else "Cancel") { showSpawn = false } }
        )
    }
}
