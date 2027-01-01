package com.dra.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.EngineRuntimes
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import kotlinx.coroutines.launch

@Composable
fun DiagScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val clip = LocalClipboardManager.current
    LaunchedEffect(Unit) { if (st.diagReport == null) st.runSelfCheck() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("diagnostics"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.RefreshCw,
            onRight = { st.runSelfCheck() }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val d = st.diagReport
            if (st.diagBusy || d == null) {
                WarmCard { Txt(value = tr("diag_probing"), style = T.body, color = skin.sub) }
            } else {
                d.device?.let { dev ->
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(
                                value = if (zh) "手机硬件与系统画像" else "Device Hardware Profile",
                                style = T.bodyBold,
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                            Pill(
                                text = if (dev.is64Bit) "64-bit" else "32-bit",
                                bg = skin.accent.copy(0.14f),
                                fg = skin.accent
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        val ramStr = if (dev.totalRamMb > 0) {
                            if (zh) "${dev.availRamMb}MB 可用 / ${dev.totalRamMb}MB" else "${dev.availRamMb}MB free / ${dev.totalRamMb}MB"
                        } else {
                            if (zh) "未知" else "Unknown"
                        }
                        Txt(value = if (zh) "机型: ${dev.manufacturer} ${dev.model} (${dev.brand})" else "Device: ${dev.manufacturer} ${dev.model} (${dev.brand})", style = T.micro, color = skin.ink2)
                        Txt(value = if (zh) "系统: Android ${dev.androidRelease} (SDK ${dev.sdkInt}) · ABI ${dev.abi}" else "OS: Android ${dev.androidRelease} (SDK ${dev.sdkInt}) · ABI ${dev.abi}", style = T.micro, color = skin.ink2)
                        Txt(value = if (zh) "算力: ${dev.cpuCores} 核 CPU · 内存 $ramStr" else "Compute: ${dev.cpuCores} CPU cores · RAM $ramStr", style = T.micro, color = skin.ink2)
                        Txt(value = if (zh) "存储: ${dev.storageMode}" else "Storage: ${dev.storageMode}", style = T.micro, color = skin.ink2)
                        val binStr = dev.availableBinaries.entries.joinToString("  ") { (k, v) -> "$k:${if (v) "OK" else "--"}" }
                        Txt(value = if (zh) "系统命令: $binStr" else "Shell bins: $binStr", style = T.mono, color = skin.sub)
                    }
                }

                d.recommendedEnv?.let { rec ->
                    WarmCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = if (zh) "智能环境自适应 (${rec.tier.uppercase()})" else "Adaptive Environment (${rec.tier})",
                                    style = T.bodyBold,
                                    color = skin.ink
                                )
                                Txt(value = rec.summary, style = T.micro, color = skin.sub)
                            }
                            DraSoftSwitch(
                                checked = st.autoAdaptEnv,
                                onCheckedChange = { st.setAutoAdaptEnvEnabled(it) }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Txt(
                            value = if (zh) {
                                "当前生效: 并发=${st.maxConcurrentTurns} · Shell超时=${st.adaptiveShellTimeoutSec}s · 脚本超时=${st.adaptiveScriptTimeoutSec}s"
                            } else {
                                "Active: Concurrency=${st.maxConcurrentTurns} · Shell=${st.adaptiveShellTimeoutSec}s · Script=${st.adaptiveScriptTimeoutSec}s"
                            },
                            style = T.microBold,
                            color = skin.accent
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlineBtn(if (zh) "应用推荐配置" else "Apply Recommended", height = 30.dp) {
                                st.applyAdaptiveRecommendation(rec)
                                st.showToast(if (zh) "已应用推荐运行环境" else "Applied recommended profile")
                            }
                            listOf(15 to 25, 20 to 35, 30 to 45).forEach { (sh, sc) ->
                                val active = st.adaptiveShellTimeoutSec == sh && st.adaptiveScriptTimeoutSec == sc
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) skin.accent else skin.card2)
                                        .border(1.dp, if (active) skin.accent else skin.hair, RoundedCornerShape(8.dp))
                                        .clickable {
                                            st.setAutoAdaptEnvEnabled(false)
                                            st.updateRuntimeTimeouts(sh, sc)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Txt(value = "${sh}s / ${sc}s", style = T.microBold, color = if (active) skin.on else skin.ink)
                                }
                            }
                        }
                    }
                }

                WarmCard {
                    Txt(value = "${tr("diag_env")} (${d.abi})", style = T.bodyBold, color = skin.ink)
                    Spacer(Modifier.height(6.dp))
                    DiagLine(tr("diag_py"), d.pythonReady, d.pythonVersion.ifBlank { d.pythonDetails["error"].orEmpty() }, tr("ready"), tr("fail"))
                    DiagLine(tr("diag_node"), d.nodeReady, d.nodeVersion, tr("ready"), tr("fail"))
                    DiagLine(tr("diag_git"), d.jgitReady, tr("diag_git_desc"), tr("ready"), tr("fail"))
                    DiagLine(tr("diag_shell"), d.shellReady, d.shellOutput.replace('\n', ' '), tr("ready"), tr("fail"))
                }

                WarmCard {
                    val imports = d.pythonDetails.filterKeys { it.startsWith("IMPORT:") }
                    val okCount = imports.count { it.value == "ok" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = tr("diag_modules"), style = T.capBold, color = skin.sub, modifier = Modifier.weight(1f))
                        if (imports.isNotEmpty()) {
                            Pill(
                                text = "$okCount/${imports.size}",
                                bg = if (okCount == imports.size) skin.ok.copy(0.15f) else skin.bad.copy(0.15f),
                                fg = if (okCount == imports.size) skin.ok else skin.bad
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    d.pythonDetails.forEach { (k, v) ->
                        val isImport = k.startsWith("IMPORT:")
                        val col = when {
                            v == "ok" -> skin.ok
                            isImport -> skin.bad
                            else -> skin.ink2
                        }
                        Txt(value = "$k: $v", style = T.mono, color = col)
                    }
                }

                val bRep = st.benchmarksReport
                WarmCard(accentBorder = bRep != null && bRep.failed == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "20 项标准内核基准测试" else "20 Standard Kernel Benchmarks",
                                style = T.bodyBold,
                                color = skin.ink
                            )
                            Txt(
                                value = when {
                                    st.benchmarksBusy -> if (zh) "正在真机执行 20 项标准测试（文件/回滚/DocKit/沙盒/安全/预算）…" else "Running 20 deterministic benchmarks…"
                                    bRep != null -> if (zh) "通过 ${bRep.passed}/${bRep.total} · 总耗时 ${bRep.totalMs}ms" else "Passed ${bRep.passed}/${bRep.total} · ${bRep.totalMs}ms total"
                                    else -> if (zh) "真机一键跑通文件、Diff/回滚、DocKit、安全闸门与预算账本 20 项校验" else "One-tap offline suite across files, rollback, DocKit, security & budget"
                                },
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        if (bRep != null) {
                            Pill(
                                text = "${bRep.passed}/${bRep.total}",
                                bg = if (bRep.failed == 0) skin.ok.copy(0.15f) else skin.bad.copy(0.15f),
                                fg = if (bRep.failed == 0) skin.ok else skin.bad
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(
                            text = if (st.benchmarksBusy) (if (zh) "运行中…" else "Running…") else (if (zh) "运行 20 项基准" else "Run 20 Benchmarks"),
                            modifier = Modifier.weight(1f),
                            height = 38.dp
                        ) { st.runStandardBenchmarks20() }
                        OutlineBtn(
                            text = if (st.connHealthBusy) (if (zh) "体检中…" else "Probing…") else (if (zh) "连接体检" else "Conn Check"),
                            height = 38.dp
                        ) { st.runConnectionHealthCheck() }
                    }
                    st.connHealthReport?.let { ch ->
                        Spacer(Modifier.height(8.dp))
                        Txt(
                            value = if (zh) "连接体检：${ch.okCount}/${ch.items.size} 通过 — " + ch.items.joinToString(" · ") { "${it.titleZh}:${if (it.ok) "OK" else "FAIL"}" }
                            else "Connection: ${ch.okCount}/${ch.items.size} OK — " + ch.items.joinToString(" · ") { "${it.id}:${if (it.ok) "OK" else "FAIL"}" },
                            style = T.micro,
                            color = if (ch.allPassed) skin.ok else skin.warn
                        )
                    }
                    if (bRep != null) {
                        Spacer(Modifier.height(8.dp))
                        bRep.results.forEach { r ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Txt(
                                    value = if (r.passed) "${r.id} · OK" else "${r.id} · FAIL",
                                    style = T.microBold,
                                    color = if (r.passed) skin.ok else skin.bad
                                )
                                Spacer(Modifier.width(6.dp))
                                Txt(
                                    value = if (zh) r.titleZh else r.titleEn,
                                    style = T.micro,
                                    color = skin.ink2,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Txt(value = "${r.elapsedMs}ms", style = T.micro, color = skin.faint)
                            }
                        }
                    }
                }

                // Read-only Isolated Multi-Backend Slot Status & Diagnostics Logs (no terminal UI exposed)
                var selectedLogBackend by remember { mutableStateOf(com.dra.app.harness.OfficialBackendId.CODEX) }
                var logRefreshTick by remember { mutableIntStateOf(0) }
                var showLogsExpanded by remember { mutableStateOf(false) }
                val slots = remember(logRefreshTick, st.linuxStatus, st.backendStates) {
                    st.app.linux.snapshotAllSlotStates()
                }
                val activeLogLines = remember(selectedLogBackend, logRefreshTick, showLogsExpanded) {
                    if (showLogsExpanded) st.app.linux.snapshotBackendLogs(selectedLogBackend) else emptyList()
                }
                WarmCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showLogsExpanded = !showLogsExpanded
                                logRefreshTick++
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "隔离多后端状态 & 只读运行日志" else "Isolated Backends & Read-Only Logs",
                                style = T.bodyBold,
                                color = skin.ink
                            )
                            val activeCnt = slots.count { it.running }
                            Txt(
                                value = if (zh) "4 路独立目录隔离 · 当前后台运行 $activeCnt 个 · 仅排查查看"
                                else "4 isolated slots · $activeCnt active in background · read-only",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Pill(
                            text = if (showLogsExpanded) (if (zh) "收起" else "Hide") else (if (zh) "查看日志" else "Logs"),
                            bg = skin.card2,
                            fg = skin.accent
                        ) {
                            showLogsExpanded = !showLogsExpanded
                            logRefreshTick++
                        }
                    }
                    if (showLogsExpanded) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            slots.forEach { sl ->
                                val isSel = sl.backendId == selectedLogBackend
                                Pill(
                                    text = "${sl.backendId.wireId}${if (sl.running) " ●" else ""}",
                                    bg = if (isSel) skin.accent else skin.card2,
                                    fg = if (isSel) skin.on else if (sl.running) skin.ok else skin.sub
                                ) {
                                    selectedLogBackend = sl.backendId
                                    logRefreshTick++
                                }
                            }
                        }
                        val curSlot = slots.firstOrNull { it.backendId == selectedLogBackend }
                        if (curSlot != null) {
                            Spacer(Modifier.height(6.dp))
                            Txt(
                                value = "${curSlot.guestHome} · ${if (curSlot.running) "RUNNING (${curSlot.kind}${if (curSlot.port > 0) ":${curSlot.port}" else ""})" else "IDLE"}",
                                style = T.mono,
                                color = if (curSlot.running) skin.ok else skin.sub
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 64.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(skin.card2)
                                    .border(0.7.dp, skin.hair, RoundedCornerShape(10.dp))
                                    .padding(8.dp)
                            ) {
                                val shownLines = activeLogLines.takeLast(40)
                                Txt(
                                    value = if (shownLines.isEmpty()) {
                                        if (zh) "暂无后台运行日志（该后端处于静默/未启动状态）" else "No background logs yet."
                                    } else shownLines.joinToString("\n"),
                                    style = T.mono,
                                    color = skin.ink2,
                                    maxLines = 40
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlineBtn(if (zh) "刷新" else "Refresh", height = 30.dp) { logRefreshTick++ }
                                OutlineBtn(if (zh) "复制日志" else "Copy", height = 30.dp) {
                                    clip.setText(AnnotatedString(activeLogLines.joinToString("\n").ifBlank { "(empty)" }))
                                    st.showToast(if (zh) "已复制 ${selectedLogBackend.wireId} 日志" else "Logs copied")
                                }
                                if (curSlot.running) {
                                    OutlineBtn(if (zh) "停止该槽位" else "Stop Slot", height = 30.dp, fg = skin.bad) {
                                        st.app.linux.stopBackgroundSlot(selectedLogBackend)
                                        logRefreshTick++
                                    }
                                }
                            }
                        }
                    }
                }

                val copiedToast = tr("diag_copied")
                SolidBtn(tr("copy_diag"), Modifier.fillMaxWidth()) {
                    val devLine = d.device?.let { "Device=${it.manufacturer} ${it.model} SDK=${it.sdkInt} Cores=${it.cpuCores} RAM=${it.totalRamMb}MB\n" } ?: ""
                    val txt = "${devLine}ABI=${d.abi}\nPy=${d.pythonReady} ${d.pythonVersion}\nNode=${d.nodeReady} ${d.nodeVersion}\nJGit=${d.jgitReady}\nShell=${d.shellOutput}"
                    clip.setText(AnnotatedString(txt))
                    st.showToast(copiedToast)
                }
            }
        }
    }
}

@Composable
private fun DiagLine(name: String, ok: Boolean, detail: String, readyLabel: String, failLabel: String) {
    val skin = LocalSkin.current
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(text = if (ok) readyLabel else failLabel, bg = if (ok) skin.ok.copy(0.15f) else skin.bad.copy(0.15f), fg = if (ok) skin.ok else skin.bad)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Txt(value = name, style = T.bodyBold, color = skin.ink)
            if (detail.isNotBlank()) Txt(value = detail, style = T.micro, color = skin.faint)
        }
    }
}

@Composable
fun GitManagerScreen(st: AppState, initialSessionId: String? = null) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val scope = rememberCoroutineScope()

    val sessions = st.sessions
    var selectedSessionId by remember(initialSessionId, sessions.size) {
        mutableStateOf(
            initialSessionId?.takeIf { id -> sessions.any { it.id == id } }
                ?: st.currentSessionId.takeIf { id -> sessions.any { it.id == id } }
                ?: sessions.firstOrNull()?.id.orEmpty()
        )
    }
    val selectedSession = sessions.firstOrNull { it.id == selectedSessionId }
    val selectedWs = remember(selectedSessionId, selectedSession?.workspaceId, st.workspaces) {
        if (selectedSessionId.isNotBlank()) st.workspaceInfoForSession(selectedSessionId) else st.activeWorkspace
    }

    var snapshot by remember { mutableStateOf<EngineRuntimes.GitRepoSnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showDiff by remember { mutableStateOf(false) }
    var showCommitDialog by remember { mutableStateOf(false) }
    var commitMsg by remember { mutableStateOf("") }
    var showBranchDialog by remember { mutableStateOf(false) }
    var newBranchName by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("") }
    var reloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun reload() {
        val targetSid = selectedSessionId
        if (targetSid.isBlank()) return
        reloadJob?.cancel()
        loading = true
        reloadJob = scope.launch {
            val res = st.inspectGitForSession(targetSid)
            if (targetSid == selectedSessionId) {
                snapshot = res
                loading = false
            }
        }
    }

    LaunchedEffect(selectedSessionId, selectedSession?.workspaceId) {
        showDiff = false
        statusBanner = ""
        reload()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "Git 管理器（分会话）" else "Git Manager",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.RefreshCw,
            onRight = { reload() }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader(if (zh) "按会话切换（严格区分所属工作区）" else "Select Session Workspace")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sessions.forEach { s ->
                    val wsInfo = st.workspaceInfoForSession(s.id)
                    val active = s.id == selectedSessionId
                    val isCurrent = s.id == st.currentSessionId
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) skin.btn else skin.card)
                            .border(0.8.dp, if (active) skin.btn else skin.hair, RoundedCornerShape(14.dp))
                            .clickable { selectedSessionId = s.id }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (st.isSessionRunning(s.id)) {
                                DraPulseDot(color = if (active) skin.on else skin.accent, size = 6.dp, active = true)
                            }
                            Txt(
                                value = s.title.take(14),
                                style = T.capBold,
                                color = if (active) skin.on else skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Txt(
                            value = "${if (isCurrent) (if (zh) "当前·" else "Cur·") else ""}${wsInfo.name} · #${s.id.takeLast(4)}",
                            style = T.micro,
                            color = if (active) skin.on.copy(0.75f) else skin.sub
                        )
                    }
                }
            }

            WarmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = selectedSession?.title ?: (if (zh) "未选择会话" else "No session"),
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "所属工作区：${selectedWs.name} · 会话 ID：${selectedSessionId}" else "Workspace: ${selectedWs.name} · Session: ${selectedSessionId}",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    if (selectedSession != null) {
                        Pill(
                            text = if (zh) "打开会话" else "Open",
                            bg = skin.accentSoft,
                            fg = skin.accent
                        ) { st.openSession(selectedSession.id) }
                    }
                }
                if (statusBanner.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Txt(value = statusBanner, style = T.microBold, color = skin.accent)
                }
            }

            val snap = snapshot
            when {
                loading || snap == null -> {
                    WarmCard { Txt(value = if (zh) "正在读取该会话工作区 Git 状态…" else "Inspecting Git repository…", style = T.cap, color = skin.sub) }
                }
                !snap.isRepo -> {
                    WarmCard {
                        Txt(
                            value = if (zh) "该会话工作区尚未初始化 Git 仓库" else "Git not initialized in this workspace",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Spacer(Modifier.height(4.dp))
                        Txt(value = snap.repoPath, style = T.mono, color = skin.faint)
                        Spacer(Modifier.height(10.dp))
                        SolidBtn(if (zh) "初始化 Git 仓库" else "Initialize Git Repository", Modifier.fillMaxWidth()) {
                            scope.launch {
                                val res = st.gitInitForSession(selectedSessionId)
                                statusBanner = res.body
                                reload()
                            }
                        }
                    }
                }
                else -> {
                    if (snap.error.isNotBlank()) {
                        WarmCard { Txt(value = "Git error: ${snap.error}", style = T.cap, color = skin.bad) }
                    }

                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = if (zh) "分支：${snap.branch.ifBlank { "HEAD" }}" else "Branch: ${snap.branch.ifBlank { "HEAD" }}",
                                    style = T.h3,
                                    color = skin.ink
                                )
                                Txt(
                                    value = if (snap.dirtyCount == 0) {
                                        if (zh) "工作区干净 · ${snap.commits.size} 条提交" else "Clean working tree · ${snap.commits.size} commits"
                                    } else {
                                        if (zh) "${snap.dirtyCount} 项未提交改动 · ${snap.commits.size} 条提交" else "${snap.dirtyCount} pending changes · ${snap.commits.size} commits"
                                    },
                                    style = T.micro,
                                    color = skin.sub
                                )
                            }
                            Pill(
                                text = if (snap.dirtyCount == 0) (if (zh) "干净" else "Clean") else "${snap.dirtyCount}",
                                bg = if (snap.dirtyCount == 0) skin.ok.copy(0.14f) else skin.accentSoft,
                                fg = if (snap.dirtyCount == 0) skin.ok else skin.accent
                            )
                        }
                        if (snap.branches.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                snap.branches.forEach { br ->
                                    val isCur = br == snap.branch
                                    Pill(
                                        text = if (isCur) "$br (current)" else br,
                                        bg = if (isCur) skin.btn else skin.card2,
                                        fg = if (isCur) skin.on else skin.sub
                                    ) {
                                        if (!isCur) {
                                            scope.launch {
                                                val res = st.gitCheckoutForSession(selectedSessionId, br, create = false)
                                                statusBanner = res.body
                                                reload()
                                            }
                                        }
                                    }
                                }
                                Pill(
                                    text = if (zh) "+ 新分支" else "+ Branch",
                                    bg = skin.card2,
                                    fg = skin.ink
                                ) {
                                    newBranchName = ""
                                    showBranchDialog = true
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SolidBtn(
                                text = if (zh) "提交改动快照" else "Commit Snapshot",
                                modifier = Modifier.weight(1f),
                                height = 38.dp
                            ) {
                                commitMsg = ""
                                showCommitDialog = true
                            }
                            OutlineBtn(
                                text = if (showDiff) (if (zh) "隐藏 Diff" else "Hide Diff") else (if (zh) "查看 Diff" else "View Diff"),
                                modifier = Modifier.weight(1f),
                                height = 38.dp
                            ) { showDiff = !showDiff }
                        }
                    }

                    WarmCard {
                        Txt(
                            value = if (zh) "工作区改动清单" else "Working Tree Changes",
                            style = T.capBold,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(6.dp))
                        if (snap.dirtyCount == 0) {
                            Txt(
                                value = if (zh) "当前无未提交修改。" else "No uncommitted modifications.",
                                style = T.cap,
                                color = skin.faint
                            )
                        } else {
                            @Composable
                            fun changeRow(tag: String, file: String, tint: Color) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Pill(text = tag, bg = tint.copy(0.14f), fg = tint)
                                    Spacer(Modifier.width(8.dp))
                                    Txt(value = file, style = T.mono, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            snap.modified.forEach { changeRow("M", it, skin.accent) }
                            snap.added.forEach { changeRow("A", it, skin.ok) }
                            snap.untracked.forEach { changeRow("?", it, skin.sub) }
                            snap.removed.forEach { changeRow("D", it, skin.bad) }
                        }
                        if (showDiff) {
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(skin.card2)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(10.dp))
                                    .padding(8.dp)
                            ) {
                                val rawDiff = snap.diffText.ifBlank {
                                    if (zh) "（工作区干净且暂无提交 Diff，修改或新建文件后再试）" else "(clean repo / no diff)"
                                }
                                DiffLinesViewer(diffText = rawDiff, maxLines = 240, maxHeight = 280.dp, zh = zh)
                            }
                        }
                    }

                    WarmCard {
                        Txt(
                            value = if (zh) "提交历史 (${snap.commits.size})" else "Commit History (${snap.commits.size})",
                            style = T.capBold,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(6.dp))
                        if (snap.commits.isEmpty()) {
                            Txt(value = if (zh) "尚无提交记录。" else "No commits yet.", style = T.cap, color = skin.faint)
                        } else {
                            val fmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
                            snap.commits.forEachIndexed { idx, c ->
                                if (idx > 0) GroupDivider()
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Pill(text = c.sha, bg = skin.card2, fg = skin.ink)
                                        Spacer(Modifier.width(8.dp))
                                        Txt(
                                            value = c.message,
                                            style = T.capBold,
                                            color = skin.ink,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Txt(
                                        value = "${c.author.ifBlank { "Drawork" }} · ${fmt.format(java.util.Date(c.timeMs))}",
                                        style = T.micro,
                                        color = skin.faint
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCommitDialog) {
        DraAlertDialog(
            onDismissRequest = { showCommitDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "提交当前改动 (${selectedWs.name})" else "Commit Changes", style = T.h2, color = skin.ink) },
            text = {
                WarmInput(
                    value = commitMsg,
                    onValueChange = { commitMsg = it },
                    placeholder = if (zh) "例如：保存会话重构快照" else "Commit message"
                )
            },
            confirmButton = {
                SolidBtn(tr("confirm")) {
                    showCommitDialog = false
                    scope.launch {
                        val res = st.gitCommitForSession(selectedSessionId, commitMsg)
                        statusBanner = res.body
                        reload()
                    }
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showCommitDialog = false } }
        )
    }

    if (showBranchDialog) {
        DraAlertDialog(
            onDismissRequest = { showBranchDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "新建并切换分支" else "Create & Switch Branch", style = T.h2, color = skin.ink) },
            text = {
                WarmInput(
                    value = newBranchName,
                    onValueChange = { newBranchName = it },
                    placeholder = "feat/session-work"
                )
            },
            confirmButton = {
                SolidBtn(tr("confirm"), enabled = newBranchName.isNotBlank()) {
                    val b = newBranchName.trim()
                    showBranchDialog = false
                    scope.launch {
                        val res = st.gitCheckoutForSession(selectedSessionId, b, create = true)
                        statusBanner = res.body
                        reload()
                    }
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showBranchDialog = false } }
        )
    }
}
