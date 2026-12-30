package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.*
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*

@Composable
internal fun KernelControlBar(
    st: AppState,
    sessionId: String,
    activeTask: KernelTask?,
    isRunning: Boolean,
    elapsedSec: Int,
    zh: Boolean
) {
    val skin = LocalSkin.current
    val taskState = activeTask?.state ?: if (isRunning) KernelTaskState.RUNNING else null
    val stateTint = when (taskState) {
        KernelTaskState.RUNNING, KernelTaskState.PENDING -> skin.accent
        KernelTaskState.PAUSED, KernelTaskState.WAITING_APPROVAL, KernelTaskState.RETRYING -> skin.warn
        KernelTaskState.INTERRUPTED, KernelTaskState.FAILED -> skin.bad
        KernelTaskState.COMPLETED -> skin.ok
        KernelTaskState.CANCELLED, null -> skin.sub
    }
    val stateLabel = when (taskState) {
        KernelTaskState.PENDING -> if (zh) "待调度" else "PENDING"
        KernelTaskState.RUNNING -> if (zh) "运行中" else "RUNNING"
        KernelTaskState.PAUSED -> if (zh) "已暂停" else "PAUSED"
        KernelTaskState.WAITING_APPROVAL -> if (zh) "待审批" else "APPROVAL"
        KernelTaskState.RETRYING -> if (zh) "重试中" else "RETRYING"
        KernelTaskState.INTERRUPTED -> if (zh) "意外中断" else "INTERRUPTED"
        KernelTaskState.FAILED -> if (zh) "失败" else "FAILED"
        KernelTaskState.COMPLETED -> if (zh) "已完成" else "COMPLETED"
        KernelTaskState.CANCELLED -> if (zh) "已取消" else "CANCELLED"
        null -> if (zh) "内核就绪" else "IDLE"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(skin.card)
            .border(0.75.dp, stateTint.copy(alpha = 0.32f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isRunning) {
                DraSpinRing(size = 14.dp, color = stateTint, strokeWidth = 2.dp)
            } else {
                DraPulseDot(color = stateTint, size = 8.dp, active = taskState == KernelTaskState.PAUSED)
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(
                        value = if (zh) "Kernel 状态：$stateLabel" else "Kernel: $stateLabel",
                        style = T.capBold,
                        color = stateTint
                    )
                    if (activeTask != null && activeTask.currentRound > 0) {
                        Pill(
                            text = "${activeTask.currentRound}/${activeTask.maxRounds}",
                            bg = skin.card2,
                            fg = skin.sub
                        )
                    }
                    if (activeTask != null && activeTask.retryCount > 0) {
                        Pill(
                            text = "Retry #${activeTask.retryCount}",
                            bg = skin.warn.copy(0.14f),
                            fg = skin.warn
                        )
                    }
                    val spentVal = activeTask?.spentUsd ?: 0.0
                    if (spentVal > 0.0) {
                        Pill(
                            text = ModelPricingCatalog.formatUsd(spentVal),
                            bg = skin.card2,
                            fg = skin.ink2
                        )
                    }
                }
                val isBudgetPaused = activeTask?.state == KernelTaskState.PAUSED &&
                    activeTask.lastError.startsWith(BudgetLedgerStore.BUDGET_EXCEEDED_PREFIX)
                val subLine = when {
                    isBudgetPaused ->
                        if (zh) "已触及预算上限并暂停；可加额恢复或停止任务" else "Budget cap reached & paused; add budget or stop"
                    isRunning && elapsedSec > 0 ->
                        (activeTask?.prompt?.take(42).orEmpty().ifBlank { if (zh) "正在执行当前轮次" else "Executing current turn" }) + " · ${elapsedSec}s"
                    activeTask != null && activeTask.lastError.isNotBlank() && !activeTask.state.isTerminal ->
                        activeTask.lastError.take(64)
                    activeTask != null && activeTask.prompt.isNotBlank() ->
                        activeTask.prompt.take(54)
                    else -> if (zh) "Drawork 本地执行内核待命" else "On-device execution kernel ready"
                }
                Txt(value = subLine, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (isRunning) {
                Pill(if (zh) "停止" else "Stop", skin.bad.copy(0.14f), skin.bad) { st.stopTurn(sessionId) }
            } else if (activeTask != null && activeTask.state == KernelTaskState.PAUSED && activeTask.lastError.startsWith(BudgetLedgerStore.BUDGET_EXCEEDED_PREFIX)) {
                Pill(if (zh) "+$0.50 继续" else "+$0.50 Resume", skin.accent, skin.on) { st.raiseTaskBudgetAndResume(activeTask.id, 0.50) }
                Pill(if (zh) "本次不限" else "No Cap", skin.card2, skin.ink) { st.resumeTaskBypassBudgetOnce(activeTask.id) }
                Pill(if (zh) "取消" else "Cancel", skin.bad.copy(0.12f), skin.bad) { st.cancelKernelTask(activeTask.id) }
            } else if (activeTask != null && activeTask.state.isRecoverable) {
                Pill(if (zh) "继续" else "Resume", skin.accent, skin.on) { st.resumeKernelTask(activeTask.id) }
                Pill(if (zh) "重试" else "Retry", skin.card2, skin.ink) { st.retryKernelTask(activeTask.id) }
                Pill(if (zh) "取消" else "Cancel", skin.bad.copy(0.12f), skin.bad) { st.cancelKernelTask(activeTask.id) }
            } else if (activeTask != null && activeTask.state == KernelTaskState.FAILED) {
                Pill(if (zh) "重试" else "Retry", skin.accent, skin.on) { st.retryKernelTask(activeTask.id) }
            }
        }

        // 3-tier quick sandbox selector strip
        val curSandbox = st.sandboxMode
        var confirmFullAccessStrip by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Txt(
                value = if (zh) "沙箱：" else "Sandbox:",
                style = T.microBold,
                color = skin.faint
            )
            SandboxMode.entries.forEach { mode ->
                val selected = mode == curSandbox
                val pillColor = when {
                    !selected -> skin.card2
                    mode == SandboxMode.READ_ONLY -> skin.ok.copy(0.16f)
                    mode == SandboxMode.WORKSPACE_WRITE -> skin.accentSoft
                    else -> skin.warn.copy(0.18f)
                }
                val fgColor = when {
                    !selected -> skin.sub
                    mode == SandboxMode.READ_ONLY -> skin.ok
                    mode == SandboxMode.WORKSPACE_WRITE -> skin.accent
                    else -> skin.warn
                }
                Pill(
                    text = if (zh) mode.labelZh else mode.labelEn,
                    bg = pillColor,
                    fg = fgColor,
                    border = if (selected) fgColor.copy(0.4f) else skin.hair
                ) {
                    if (mode == SandboxMode.FULL_ACCESS && curSandbox != SandboxMode.FULL_ACCESS) {
                        confirmFullAccessStrip = true
                    } else {
                        st.setSandboxMode(mode)
                    }
                }
            }
        }
        if (confirmFullAccessStrip) {
            FullAccessRiskDialog(
                onDismiss = { confirmFullAccessStrip = false },
                onConfirm = {
                    confirmFullAccessStrip = false
                    st.setSandboxMode(SandboxMode.FULL_ACCESS)
                }
            )
        }
    }
}

@Composable
internal fun ControlCenterSegmentBar(
    selectedTab: String,
    onSelect: (String) -> Unit,
    auditCount: Int,
    workerCount: Int,
    zh: Boolean
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val tabs = listOf(
            "tasks" to (if (zh) "任务与时间线" else "Tasks & Timeline"),
            "runtimes" to (if (zh) "引擎与并发 ($workerCount)" else "Runtimes ($workerCount)"),
            "sandbox" to (if (zh) "沙箱与权限 ($auditCount)" else "Sandbox & Audit ($auditCount)")
        )
        tabs.forEach { (id, label) ->
            val sel = selectedTab == id
            Surface(
                onClick = { onSelect(id) },
                shape = RoundedCornerShape(99.dp),
                color = if (sel) skin.btn else skin.card,
                border = if (sel) null else BorderStroke(0.75.dp, skin.hair)
            ) {
                Txt(
                    value = label,
                    style = T.microBold,
                    color = if (sel) skin.on else skin.sub,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
internal fun VerificationBadge(status: String, zh: Boolean) {
    if (status.isBlank()) return
    val skin = LocalSkin.current
    val ok = status == "verified"
    Pill(
        text = if (ok) (if (zh) "已校验" else "Verified") else (if (zh) "校验未通过" else "Verify Failed"),
        bg = (if (ok) skin.ok else skin.bad).copy(alpha = 0.13f),
        fg = if (ok) skin.ok else skin.bad
    )
}

@Composable
internal fun ControlCenterRuntimesColumn(
    st: AppState,
    scopedSubs: List<SubagentRecord>,
    scopedJobs: List<EngineRuntimes.BgJob>,
    onSpawnSubagent: () -> Unit,
    zh: Boolean
) {
    val skin = LocalSkin.current
    val diag = st.diagReport
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WarmCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(
                    value = if (zh) "本地多语言运行时 & 硬件自检" else "Local Runtimes & Hardware Profile",
                    style = T.capBold,
                    color = skin.ink,
                    modifier = Modifier.weight(1f)
                )
                Pill(
                    text = if (st.diagBusy) (if (zh) "自检中…" else "Probing…") else (if (zh) "运行自检" else "Self-Check"),
                    bg = skin.accentSoft,
                    fg = skin.accent
                ) { if (!st.diagBusy) st.runSelfCheck() }
            }
            Spacer(Modifier.height(8.dp))
            val runtimeRows = listOf(
                Triple("CPython 3.13.9", st.app.runtimes.pythonAvailableShallow(), if (zh) "JNI 原生解释器" else "JNI Embedded"),
                Triple("Node.js 26 (V8)", st.app.runtimes.nodeAvailableShallow(), if (zh) "Javet 隔离运行时" else "Javet V8 Isolate"),
                Triple("Eclipse JGit", remember { runCatching { Class.forName("org.eclipse.jgit.api.Git"); true }.getOrDefault(false) }, if (zh) "本地版本控制" else "Pure JVM Git"),
                Triple("Accessibility UI", DraAccessibilityService.isRunning(), if (zh) "跨应用控件操控" else "OS Node Automation"),
                Triple("Mini-Browser", st.miniBrowserOpen, if (zh) "DOM 悬浮小窗" else "Floating WebView")
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                runtimeRows.forEach { (name, ready, desc) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(skin.card2)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DraPulseDot(color = if (ready) skin.ok else skin.sub, size = 7.dp, active = ready)
                        Spacer(Modifier.width(8.dp))
                        Txt(value = name, style = T.microBold, color = skin.ink, modifier = Modifier.weight(1f))
                        Txt(value = desc, style = T.nano, color = skin.sub)
                        Spacer(Modifier.width(6.dp))
                        Pill(
                            text = if (ready) (if (zh) "就绪" else "READY") else (if (zh) "待命" else "OFF"),
                            bg = (if (ready) skin.ok else skin.sub).copy(0.14f),
                            fg = if (ready) skin.ok else skin.sub
                        )
                    }
                }
            }
            val envProfile = diag?.recommendedEnv
            if (envProfile != null) {
                Spacer(Modifier.height(8.dp))
                Txt(
                    value = (if (zh) "自适应档位：" else "Adaptive Profile: ") +
                        "${envProfile.tier.uppercase()} · max_concurrency=${st.maxConcurrentTurns} · shell=${st.adaptiveShellTimeoutSec}s",
                    style = T.micro,
                    color = skin.accent
                )
            }
        }

        WarmCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(
                    value = if (zh) "并发子代理与后台 Shell (${scopedSubs.size + scopedJobs.size})" else "Workers & Bg Jobs (${scopedSubs.size + scopedJobs.size})",
                    style = T.capBold,
                    color = skin.ink,
                    modifier = Modifier.weight(1f)
                )
                Pill(if (zh) "+ 派发子代理" else "+ Subagent", skin.accentSoft, skin.accent) { onSpawnSubagent() }
            }
            Spacer(Modifier.height(6.dp))
            if (scopedSubs.isEmpty() && scopedJobs.isEmpty()) {
                Txt(
                    value = if (zh) "当前暂无运行中的子代理或后台命令。" else "No active subagents or background jobs.",
                    style = T.micro,
                    color = skin.faint
                )
            } else {
                scopedSubs.take(6).forEach { sub ->
                    val tint = when (sub.status) {
                        "done" -> skin.ok
                        "error" -> skin.bad
                        else -> skin.accent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(skin.card2)
                            .clickable { st.openSubagentDrawer(sub.id) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Txt(value = "@${sub.displayName}", style = T.microBold, color = skin.ink, modifier = Modifier.weight(1f), maxLines = 1)
                        Pill(sub.status.uppercase(), tint.copy(0.14f), tint)
                        if (sub.status == "running") {
                            Pill(if (zh) "停止" else "Stop", skin.bad.copy(0.12f), skin.bad) { st.stopSubagent(sub.id) }
                        }
                    }
                }
                scopedJobs.take(6).forEach { job ->
                    val tint = if (job.status == "running") skin.accent else if (job.exitCode == 0) skin.ok else skin.bad
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(skin.card2)
                            .clickable { st.openBgJobDrawer(job.id) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Txt(value = job.cmd.take(36), style = T.mono, color = skin.ink, modifier = Modifier.weight(1f), maxLines = 1)
                        Pill(job.status, tint.copy(0.14f), tint)
                        if (job.status == "running") {
                            Pill(if (zh) "终止" else "Kill", skin.bad.copy(0.12f), skin.bad) { st.killJob(job.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ControlCenterSandboxColumn(
    st: AppState,
    zh: Boolean
) {
    val skin = LocalSkin.current
    var confirmFullAccessTab by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WarmCard {
            Txt(
                value = if (zh) "三级执行沙箱策略" else "3-Tier Execution Sandbox Policy",
                style = T.capBold,
                color = skin.ink
            )
            Spacer(Modifier.height(6.dp))
            SandboxMode.entries.forEach { mode ->
                val active = st.sandboxMode == mode
                val desc = when (mode) {
                    SandboxMode.READ_ONLY -> if (zh) "仅允许读取工作区与检索，拦截一切写入、Shell、脚本修改与界面点击" else "Reads & search allowed; blocks all file writes, shell, scripts & UI mutations"
                    SandboxMode.WORKSPACE_WRITE -> if (zh) "默认安全挡位：文件与脚本严格限定于工作区内，剥离环境变量密钥，UI/系统动作仍需弹窗审批" else "Default: file ops & runtimes confined inside workspace; secrets stripped from env; UI gated"
                    SandboxMode.FULL_ACCESS -> if (zh) "开放跨目录/SAF 与无障碍自动化，高危不可逆动作保留硬闸倒计时与前置自动快照备份" else "Cross-folder & Accessibility control unlocked with snapshot backups & irreversible hard-gates"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) skin.accentSoft else skin.card2)
                        .border(0.75.dp, if (active) skin.accent.copy(0.45f) else skin.hair, RoundedCornerShape(10.dp))
                        .clickable {
                            if (mode == SandboxMode.FULL_ACCESS && st.sandboxMode != SandboxMode.FULL_ACCESS) {
                                confirmFullAccessTab = true
                            } else {
                                st.setSandboxMode(mode)
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(value = if (zh) mode.labelZh else mode.labelEn, style = T.microBold, color = if (active) skin.accent else skin.ink)
                        Txt(value = desc, style = T.nano, color = skin.sub)
                    }
                    if (active) {
                        Pill(if (zh) "生效中" else "ACTIVE", skin.accent, skin.on)
                    }
                }
            }
        }
        if (confirmFullAccessTab) {
            FullAccessRiskDialog(
                onDismiss = { confirmFullAccessTab = false },
                onConfirm = {
                    confirmFullAccessTab = false
                    st.setSandboxMode(SandboxMode.FULL_ACCESS)
                }
            )
        }

        WarmCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(
                    value = if (zh) "沙箱拦截与执行审计流 (${st.sandboxAudits.size})" else "Sandbox Audit Ledger (${st.sandboxAudits.size})",
                    style = T.capBold,
                    color = skin.ink,
                    modifier = Modifier.weight(1f)
                )
                if (st.sandboxAudits.isNotEmpty()) {
                    Pill(if (zh) "刷新" else "Refresh", skin.card2, skin.sub) { st.refreshSandboxAudits() }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (st.sandboxAudits.isEmpty()) {
                Txt(
                    value = if (zh) "本轮尚无工具沙箱拦截或授权记录。" else "No sandbox enforcement records in this session yet.",
                    style = T.micro,
                    color = skin.faint
                )
            } else {
                st.sandboxAudits.take(16).forEach { item ->
                    val tint = if (item.allowed) skin.ok else skin.bad
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(skin.card2)
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DraPulseDot(color = tint, size = 6.dp, active = false)
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = "${item.toolName} · ${if (zh) item.mode.labelZh else item.mode.labelEn}",
                                style = T.microBold,
                                color = skin.ink,
                                maxLines = 1
                            )
                            Txt(
                                value = item.reason.ifBlank { item.target },
                                style = T.nano,
                                color = skin.sub,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Pill(if (item.allowed) "ALLOW" else "BLOCK", tint.copy(0.14f), tint)
                    }
                }
            }
        }
    }
}
