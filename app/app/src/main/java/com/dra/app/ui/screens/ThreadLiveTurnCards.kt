package com.dra.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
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
import com.dra.app.harness.BackendWarmupPhase
import com.dra.app.harness.ModelCap
import com.dra.app.harness.OfficialBackendId
import com.dra.app.harness.RiskClass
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
import android.content.Context
import androidx.compose.ui.platform.ClipboardManager
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionEntry
import com.dra.app.harness.EngineRuntimes
import com.dra.app.harness.SubagentRecord
import com.dra.app.vm.SessionLiveState
import kotlinx.coroutines.CoroutineScope

@Composable
internal fun ThreadInlineJobsAgentsCard(
    st: AppState,
    sessionJobs: List<EngineRuntimes.BgJob>,
    sessionSubs: List<SubagentRecord>,
    jobsAgentsExpanded: Boolean,
    onToggleJobsAgentsExpanded: () -> Unit,
    showAllSessionTasks: Boolean,
    onToggleShowAllTasks: () -> Unit,
    zh: Boolean
) {
    val skin = LocalSkin.current
                        val runningCnt = sessionJobs.count { it.status == "running" } + sessionSubs.count { it.status == "running" }
                        val curSessBackend = st.activeBackendForSession(st.currentSessionId)
                        if (curSessBackend == com.dra.app.harness.OfficialBackendId.DRAWORK && !st.hasReadyByokProvider()) {
                            WarmCard(accentBorder = true, onClick = { st.navigate(Route.Models) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SoftIconBadge(Lu.Brain, tint = skin.accent, bg = skin.accentSoft)
                                    Column(Modifier.weight(1f)) {
                                        Txt(
                                            value = if (zh) "欢迎使用 Drawork" else "Welcome to Drawork",
                                            style = T.bodyBold,
                                            color = skin.ink
                                        )
                                        Txt(
                                            value = if (zh) "点击导入个人 API Key（支持 DeepSeek / OpenAI / Gemini / Ollama 等）"
                                            else "Tap to add your own API key (DeepSeek, OpenAI, Gemini, Ollama, etc.)",
                                            style = T.micro,
                                            color = skin.sub
                                        )
                                    }
                                    Pill(if (zh) "去配 Key →" else "Add Key →", skin.accent, skin.on)
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Pill(
                                        text = if (zh) "1.内核✓" else "1.Kernel ✓",
                                        bg = skin.ok.copy(alpha = 0.14f),
                                        fg = skin.ok
                                    ) { st.navigate(Route.Diag) }
                                    val netOk = st.connHealthReport?.allPassed == true
                                    Pill(
                                        text = if (netOk) (if (zh) "2.连接✓" else "2.Net ✓") else (if (zh) "2.连接体检" else "2.Net Check"),
                                        bg = if (netOk) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                        fg = if (netOk) skin.ok else skin.ink2
                                    ) { st.runConnectionHealthCheck() }
                                    Pill(
                                        text = if (zh) "3.填 Key" else "3.Add Key",
                                        bg = skin.accentSoft,
                                        fg = skin.accent
                                    ) { st.navigate(Route.Models) }
                                    Pill(
                                        text = if (zh) "4.首任务" else "4.1st Task",
                                        bg = skin.card2,
                                        fg = skin.ink2
                                    ) {
                                        st.composerDraftOverride =
                                            if (zh) "在工作区生成并校验一份示例分析表 expense_report.xlsx"
                                            else "Create and verify an example expense_report.xlsx in the workspace"
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        WarmCard {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onToggleJobsAgentsExpanded() },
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
                                ) { onToggleShowAllTasks() }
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

@Composable
internal fun ThreadStreamingTurnCard(
    st: AppState,
    sess: SessionEntry,
    live: SessionLiveState,
    videoRunningInThisSession: Boolean,
    liveElapsedSec: Int,
    processExpanded: Boolean,
    onToggleProcessExpanded: () -> Unit,
    zh: Boolean
) {
    val skin = LocalSkin.current
    Column(Modifier.fillMaxWidth()) {
                            val streamBackend = live.turnBackendId.takeIf { it.isNotBlank() }
                                ?.let { com.dra.app.harness.OfficialBackendId.fromWireId(it) }
                                ?: st.activeBackendForSession(sess.id)
                            val streamModel = live.turnModelLabel.ifBlank {
                                if (streamBackend == com.dra.app.harness.OfficialBackendId.DRAWORK) {
                                    st.activeModelDisplayLabel()
                                } else {
                                    st.activeBackendModelForSession(sess.id)
                                        .ifBlank { st.backendStates[streamBackend]?.selectedModelId.orEmpty() }
                                        .ifBlank { streamBackend.titleEn }
                                }
                            }
                            Row(
                                modifier = Modifier.padding(bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BackendBrandLogo(id = streamBackend, size = 18.dp)
                                val titleTxt = if (streamBackend == com.dra.app.harness.OfficialBackendId.DRAWORK) "Drawork" else streamBackend.titleEn
                                Txt(
                                    value = titleTxt,
                                    style = T.microBold,
                                    color = skin.ink
                                )
                                if (streamModel.isNotBlank() && streamModel != titleTxt) {
                                    Txt(
                                        value = "· $streamModel",
                                        style = T.micro,
                                        color = skin.faint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (!videoRunningInThisSession) {
                                val turnSteps = live.currentTurnSteps
                                val activeStepLabel = turnSteps.lastOrNull()?.title.orEmpty()
                                val coldBootingNow = live.streamingText.isBlank() &&
                                    streamBackend != OfficialBackendId.DRAWORK &&
                                    (st.linuxInstalling || (st.warmupState.isActive && st.warmupState.backendId == streamBackend))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(skin.card)
                                        .border(0.75.dp, skin.accent.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                        .clickable {
                                            onToggleProcessExpanded()
                                        }
                                        .padding(horizontal = 11.dp, vertical = 9.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val backendTitle = if (streamBackend == OfficialBackendId.DRAWORK) "Drawork" else streamBackend.titleEn
                                        DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                                        Column(Modifier.weight(1f)) {
                                            Txt(
                                                value = when {
                                                    coldBootingNow -> (if (zh) "正在启动 $backendTitle Linux 运行环境" else "Booting $backendTitle Linux runtime") + " · ${formatHms(liveElapsedSec, zh)}"
                                                    turnSteps.isNotEmpty() -> (if (zh) "本轮执行中 · ${turnSteps.size} 步" else "Turn running · ${turnSteps.size} steps") + " · ${formatHms(liveElapsedSec, zh)}"
                                                    live.streamingText.isBlank() -> (if (zh) "正在思考…" else "Thinking…") + " ${formatHms(liveElapsedSec, zh)}"
                                                    else -> "${tr("working")} · ${formatHms(liveElapsedSec, zh)}"
                                                },
                                                style = T.microBold,
                                                color = skin.accent
                                            )
                                            val subLine = when {
                                                coldBootingNow -> if (zh) {
                                                    st.warmupState.messageZh.ifBlank { "首次加载 Linux 隔离容器与常驻引擎，后续对话将秒级响应" }
                                                } else {
                                                    st.warmupState.messageEn.ifBlank { "Cold-starting Linux PRoot & warm engine; subsequent turns will be much faster" }
                                                }
                                                else -> activeStepLabel
                                            }
                                            if (subLine.isNotBlank()) {
                                                Txt(
                                                    value = subLine,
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
                                                    VerificationBadge(step.verificationStatus, zh)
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

/**
 * Polished gradient-bordered Linux / Official Backend cold-start & warmup status card.
 * Shows live phase progress (Linux runtime -> Engine process -> Protocol ready) with breathing
 * ring motion, elapsed timer, and smooth 2.5s auto-collapse once ready.
 */
@Composable
internal fun ThreadRuntimeWarmupCard(
    st: AppState,
    sessionId: String,
    zh: Boolean
) {
    val skin = LocalSkin.current
    val warmup = st.warmupState
    val curBackend = st.activeBackendForSession(sessionId)
    val isLinuxInstall = st.linuxInstalling || warmup.phase == BackendWarmupPhase.LINUX_INSTALLING
    val matchesBackend = isLinuxInstall ||
        (curBackend != OfficialBackendId.DRAWORK && warmup.backendId == curBackend)

    var autoHiddenReadyAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(warmup.phase, warmup.readyAtMs) {
        if (warmup.phase == BackendWarmupPhase.READY && warmup.readyAtMs > 0L) {
            delay(2_600L)
            autoHiddenReadyAtMs = warmup.readyAtMs
        }
    }

    var liveSec by remember(warmup.startedAtMs) { mutableIntStateOf(0) }
    LaunchedEffect(warmup.phase, warmup.startedAtMs, st.linuxInstalling) {
        if (warmup.isActive || st.linuxInstalling) {
            val baseStart = warmup.startedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            while (warmup.isActive || st.linuxInstalling) {
                liveSec = (((System.currentTimeMillis() - baseStart).coerceAtLeast(0L)) / 1000L).toInt()
                delay(500L)
            }
        }
    }

    val dismissed = warmup.startedAtMs > 0L && st.warmupDismissedStartMs == warmup.startedAtMs && !isLinuxInstall
    val readyCollapsed = warmup.phase == BackendWarmupPhase.READY && warmup.readyAtMs > 0L && autoHiddenReadyAtMs == warmup.readyAtMs
    val visible = matchesBackend &&
        warmup.phase != BackendWarmupPhase.IDLE &&
        !dismissed &&
        !readyCollapsed

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220)),
        exit = shrinkVertically(animationSpec = tween(240)) + fadeOut(tween(180))
    ) {
        val statusColor by animateColorAsState(
            targetValue = when (warmup.phase) {
                BackendWarmupPhase.READY -> skin.ok
                BackendWarmupPhase.FAILED -> skin.bad
                else -> skin.accent
            },
            animationSpec = tween(320),
            label = "warmup_status_color"
        )
        val borderBrush = Brush.linearGradient(
            colors = when (warmup.phase) {
                BackendWarmupPhase.READY -> listOf(skin.ok.copy(alpha = 0.72f), skin.ok.copy(alpha = 0.30f))
                BackendWarmupPhase.FAILED -> listOf(skin.bad.copy(alpha = 0.65f), skin.bad.copy(alpha = 0.25f))
                else -> listOf(skin.accent.copy(alpha = 0.72f), skin.ok.copy(alpha = 0.42f), skin.accent.copy(alpha = 0.30f))
            }
        )
        val surfaceBg = lerp(skin.card, statusColor, if (skin.dark) 0.11f else 0.055f)
        val brandName = when {
            isLinuxInstall -> "Debian Linux"
            warmup.backendId == OfficialBackendId.CODEX -> "Codex"
            warmup.backendId == OfficialBackendId.DSH -> "DeepSeek DSH"
            warmup.backendId == OfficialBackendId.ANTIGRAVITY -> "Antigravity"
            else -> "Linux"
        }
        val titleText = when (warmup.phase) {
            BackendWarmupPhase.LINUX_INSTALLING -> if (zh) "正在初始化 Debian Linux 环境" else "Initializing Debian Linux Runtime"
            BackendWarmupPhase.BOOTING_RUNTIME -> if (zh) "正在启动 $brandName 运行环境" else "Starting $brandName Runtime"
            BackendWarmupPhase.HANDSHAKING -> if (zh) "正在连接 $brandName 常驻引擎" else "Connecting $brandName Engine"
            BackendWarmupPhase.READY -> if (zh) "$brandName 运行环境已就绪" else "$brandName Runtime Ready"
            BackendWarmupPhase.FAILED -> if (zh) "$brandName 环境预热未完成" else "$brandName Warmup Issue"
            BackendWarmupPhase.IDLE -> ""
        }
        val subtitleText = when (warmup.phase) {
            BackendWarmupPhase.LINUX_INSTALLING -> st.linuxInstallStatusText.ifBlank {
                if (zh) warmup.messageZh.ifBlank { "首次解压内置 Linux 与运行时，完成后自动预热后端" }
                else warmup.messageEn.ifBlank { "Extracting built-in Linux runtime; backends prewarm automatically" }
            }
            BackendWarmupPhase.BOOTING_RUNTIME, BackendWarmupPhase.HANDSHAKING -> if (zh) {
                warmup.messageZh.ifBlank { "首次打开需冷启动 Linux 隔离环境，就绪后发消息秒级响应" }
            } else {
                warmup.messageEn.ifBlank { "Cold-starting isolated Linux runtime; subsequent replies respond fast" }
            }
            BackendWarmupPhase.READY -> {
                val secStr = "%.1f".format((warmup.elapsedMs.coerceAtLeast(100L)) / 1000.0)
                if (zh) "常驻热进程已就绪（${secStr}s）· 现在发消息秒级响应"
                else "Warm engine ready (${secStr}s) · Instant responses active"
            }
            BackendWarmupPhase.FAILED -> warmup.error.ifBlank {
                if (zh) "后台预热超时，发消息时仍会自动启动，或点击重试"
                else "Background warmup failed; tap Retry or send a message directly"
            }
            BackendWarmupPhase.IDLE -> ""
        }
        val barProgress: Float? = when (warmup.phase) {
            BackendWarmupPhase.LINUX_INSTALLING -> (if (st.linuxInstalling) st.linuxInstallProgress else warmup.progress)?.coerceIn(0.04f, 0.99f)
            BackendWarmupPhase.BOOTING_RUNTIME -> warmup.progress ?: 0.34f
            BackendWarmupPhase.HANDSHAKING -> warmup.progress ?: 0.72f
            BackendWarmupPhase.READY -> 1f
            BackendWarmupPhase.FAILED -> 0f
            BackendWarmupPhase.IDLE -> null
        }

        val step1Done = warmup.phase != BackendWarmupPhase.LINUX_INSTALLING && warmup.phase != BackendWarmupPhase.FAILED
        val step1Active = warmup.phase == BackendWarmupPhase.LINUX_INSTALLING
        val step2Done = warmup.phase == BackendWarmupPhase.HANDSHAKING || warmup.phase == BackendWarmupPhase.READY
        val step2Active = warmup.phase == BackendWarmupPhase.BOOTING_RUNTIME
        val step3Done = warmup.phase == BackendWarmupPhase.READY
        val step3Active = warmup.phase == BackendWarmupPhase.HANDSHAKING

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 5.dp),
            shape = RoundedCornerShape(16.dp),
            color = surfaceBg,
            border = BorderStroke(1.1.dp, borderBrush),
            shadowElevation = if (skin.dark) 0.dp else 2.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Glowing brand / Linux badge with animated ring
                    Box(
                        modifier = Modifier.size(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(statusColor.copy(alpha = if (skin.dark) 0.16f else 0.10f))
                        )
                        if (warmup.isActive) {
                            DraSpinRing(size = 36.dp, color = statusColor, strokeWidth = 2.dp)
                        }
                        if (isLinuxInstall || warmup.backendId == OfficialBackendId.DRAWORK) {
                            Icon(
                                imageVector = if (warmup.phase == BackendWarmupPhase.READY) Lu.Check else Lu.Zap,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            BackendBrandLogo(id = warmup.backendId, size = 22.dp)
                        }
                        if (warmup.phase == BackendWarmupPhase.READY) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(skin.ok)
                                    .border(1.5.dp, surfaceBg, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(9.dp))
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Txt(
                            value = titleText,
                            style = T.capBold,
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Txt(
                            value = subtitleText,
                            style = T.micro,
                            color = if (warmup.phase == BackendWarmupPhase.FAILED) skin.bad else skin.sub,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when (warmup.phase) {
                            BackendWarmupPhase.READY -> {
                                Pill(
                                    text = if (zh) "已就绪" else "Ready",
                                    bg = skin.ok.copy(alpha = 0.15f),
                                    fg = skin.ok
                                )
                            }
                            BackendWarmupPhase.FAILED -> {
                                Pill(
                                    text = if (zh) "重试" else "Retry",
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                ) {
                                    if (isLinuxInstall || !st.linuxStatus.rootfsInstalled) {
                                        st.installLinuxContainer { ok ->
                                            if (ok) st.triggerBackendPrewarmForSession(sessionId, force = true)
                                        }
                                    } else {
                                        st.triggerBackendPrewarmForSession(sessionId, force = true)
                                    }
                                }
                            }
                            else -> {
                                val badgeTxt = if (warmup.phase == BackendWarmupPhase.LINUX_INSTALLING && barProgress != null) {
                                    "${(barProgress * 100).toInt()}%"
                                } else {
                                    "${liveSec}s"
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(statusColor.copy(alpha = 0.12f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    DraPulseDot(color = statusColor, size = 5.dp, active = true)
                                    Txt(value = badgeTxt, style = T.microBold, color = statusColor)
                                }
                            }
                        }
                        if (!isLinuxInstall) {
                            Icon(
                                imageVector = Lu.X,
                                contentDescription = if (zh) "收起提示" else "Dismiss",
                                tint = skin.faint,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { st.dismissWarmupCard() }
                            )
                        }
                    }
                }

                if (warmup.phase != BackendWarmupPhase.FAILED) {
                    DraProgressBar(
                        progress = barProgress,
                        height = 4.dp,
                        accentColor = statusColor,
                        trackColor = skin.card2
                    )
                }

                // 3-stage compact progress rail: Linux -> Engine -> Ready
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WarmupStageChip(
                        label = if (zh) "1. Linux 环境" else "1. Linux",
                        done = step1Done,
                        active = step1Active,
                        failed = warmup.phase == BackendWarmupPhase.FAILED && isLinuxInstall
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(1.dp)
                            .background(if (step1Done) skin.ok.copy(alpha = 0.45f) else skin.hair)
                    )
                    WarmupStageChip(
                        label = if (zh) "2. 引擎进程" else "2. Engine",
                        done = step2Done,
                        active = step2Active,
                        failed = warmup.phase == BackendWarmupPhase.FAILED && !isLinuxInstall && !step2Done
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(1.dp)
                            .background(if (step2Done) skin.ok.copy(alpha = 0.45f) else skin.hair)
                    )
                    WarmupStageChip(
                        label = if (zh) "3. 协议就绪" else "3. Ready",
                        done = step3Done,
                        active = step3Active,
                        failed = false
                    )
                }
            }
        }
    }
}

@Composable
private fun WarmupStageChip(
    label: String,
    done: Boolean,
    active: Boolean,
    failed: Boolean
) {
    val skin = LocalSkin.current
    val fg = when {
        failed -> skin.bad
        done -> skin.ok
        active -> skin.accent
        else -> skin.faint
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        when {
            done -> Icon(Lu.Check, contentDescription = null, tint = skin.ok, modifier = Modifier.size(11.dp))
            active -> DraPulseDot(color = skin.accent, size = 5.dp, active = true)
            else -> Box(Modifier.size(5.dp).clip(CircleShape).background(fg.copy(alpha = 0.5f)))
        }
        Txt(
            value = label,
            style = T.nano,
            color = fg,
            maxLines = 1
        )
    }
}