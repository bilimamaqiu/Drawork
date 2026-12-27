package com.dra.app.ui.screens

import androidx.compose.foundation.lazy.LazyListState
import com.dra.app.data.local.SessionEntry
import com.dra.app.harness.ConnectionHealthReport
import kotlinx.coroutines.CoroutineScope

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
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
import androidx.compose.material3.Switch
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

@Composable
internal fun SevenDayUsageTrendCard(
    bars: List<com.dra.app.harness.DailyUsageBar>,
    loading: Boolean,
    zh: Boolean
) {
    val skin = LocalSkin.current
    val totalTurns = bars.sumOf { it.turns }
    val totalTok7d = bars.sumOf { it.tokens }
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
                else if (totalTok7d > 0) (if (zh) "共 $totalTurns 轮 · ${ModelCap.formatTok(totalTok7d)}" else "$totalTurns turns · ${ModelCap.formatTok(totalTok7d)}")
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
internal fun UsageBarStrip(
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
    val liveTps = if (live.running && live.streamEstTokens > 0 && live.streamGenMs >= 120L) {
        ModelCap.computeGenTps(live.streamEstTokens, live.streamGenMs).toInt()
    } else 0
    val lastOut = if (stats.lastCompletionTokens > 0) stats.lastCompletionTokens else stats.completionTokens
    val lastTps = ModelCap.computeGenTps(lastOut, stats.lastGenMs, stats.elapsedMs).toInt()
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
                .background(if (liveTps > 0) skin.accentSoft else skin.card2)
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


@Composable
internal fun ThreadDialogsHost(
    st: AppState,
    sess: SessionEntry,
    userTurns: List<Pair<Int, String>>,
    visibleMessageLimit: Int,
    onUpdateVisibleLimit: (Int) -> Unit,
    onDisableAutoFollow: () -> Unit,
    listState: LazyListState,
    scope: CoroutineScope,
    onSetProgrammaticScrolling: (Boolean) -> Unit,
    showMenu: Boolean,
    onDismissMenu: () -> Unit,
    onOpenRename: (String) -> Unit,
    showRename: Boolean,
    renameText: String,
    onRenameTextChange: (String) -> Unit,
    onDismissRename: () -> Unit,
    showTurnNav: Boolean,
    onDismissTurnNav: () -> Unit,
    showUsageSheet: Boolean,
    onDismissUsageSheet: () -> Unit,
    zh: Boolean
) {
    val skin = LocalSkin.current
    if (showMenu) {
        AlertDialog(
            onDismissRequest = { onDismissMenu() },
            containerColor = skin.sheetBg,
            title = { Txt(value = sess.title, style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(tr("rename"), Modifier.fillMaxWidth()) {
                        onDismissMenu(); onOpenRename(sess.title)
                    }
                    OutlineBtn(if (zh) "待办与任务" else "Tasks & Todos", Modifier.fillMaxWidth()) {
                        onDismissMenu(); st.navigate(Route.Tasks)
                    }
                    OutlineBtn(tr("working"), Modifier.fillMaxWidth()) { onDismissMenu(); st.navigate(Route.Process) }
                    OutlineBtn(tr("changes"), Modifier.fillMaxWidth()) { onDismissMenu(); st.navigate(Route.Files) }
                    OutlineBtn(if (zh) "Git 管理器（本会话）" else "Git Manager (Session)", Modifier.fillMaxWidth()) {
                        onDismissMenu()
                        st.navigate(Route.GitManager(sess.id))
                    }
                    OutlineBtn(if (zh) "内置调试小窗浏览器" else "Floating Mini Browser", Modifier.fillMaxWidth()) {
                        onDismissMenu()
                        val htmlCandidate = st.fileChanges.firstOrNull {
                            it.status != "D" && (it.path.endsWith(".html", true) || it.path.endsWith(".htm", true))
                        }?.path ?: "about:blank"
                        st.openMiniBrowser(htmlCandidate)
                    }
                    OutlineBtn(tr("preview"), Modifier.fillMaxWidth()) { onDismissMenu(); st.navigate(Route.Preview) }
                    OutlineBtn(tr("fork"), Modifier.fillMaxWidth()) { onDismissMenu(); st.forkSession(sess.id) }
                    OutlineBtn(if (zh) "拉人升级为群聊" else "Upgrade to group chat", Modifier.fillMaxWidth()) {
                        onDismissMenu()
                        st.groupUpgradeSourceId = sess.id
                        st.showNewGroupSheet = true
                    }
                    OutlineBtn(tr("perm_tier"), Modifier.fillMaxWidth()) { onDismissMenu(); st.navigate(Route.Tier) }
                }
            },
            confirmButton = { OutlineBtn(tr("cancel")) { onDismissMenu() } }
        )
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { onDismissRename() },
            containerColor = skin.sheetBg,
            title = { Txt(value = tr("rename"), style = T.h2, color = skin.ink) },
            text = { WarmInput(value = renameText, onValueChange = onRenameTextChange, placeholder = sess.title) },
            confirmButton = {
                SolidBtn(tr("save")) {
                    st.renameSession(sess.id, renameText)
                    onDismissRename()
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { onDismissRename() } }
        )
    }

    if (showTurnNav) {
        AlertDialog(
            onDismissRequest = { onDismissTurnNav() },
            containerColor = skin.sheetBg,
            title = { Txt(value = tr("turn_nav"), style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    userTurns.forEachIndexed { turnNo, (msgIdx, preview) ->
                        WarmCard(onClick = {
                            onDismissTurnNav()
                            onDisableAutoFollow()
                            val totalMsgs = sess.messages.size
                            val neededLimit = (totalMsgs - msgIdx + 4).coerceAtLeast(visibleMessageLimit)
                            val expanded = neededLimit > visibleMessageLimit
                            if (expanded) onUpdateVisibleLimit(neededLimit)
                            val newStartIdx = (totalMsgs - neededLimit).coerceAtLeast(0)
                            val headerOffset = if (newStartIdx > 0) 1 else 0
                            val targetListIdx = (msgIdx - newStartIdx + headerOffset).coerceAtLeast(0)
                            scope.launch {
                                if (expanded) delay(36)
                                onSetProgrammaticScrolling(true)
                                try {
                                    runCatching { listState.animateScrollToItem(targetListIdx) }
                                } finally {
                                    onSetProgrammaticScrolling(false)
                                }
                            }
                        }) {
                            Txt(value = "#${turnNo + 1} · $preview", style = T.capBold, color = skin.ink)
                        }
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("cancel")) { onDismissTurnNav() } }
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
        val pureTps = ModelCap.computeGenTps(lastOut, sess.stats.lastGenMs, sess.stats.elapsedMs)
        val speedDenomMs = if (sess.stats.lastGenMs >= 120L) sess.stats.lastGenMs else sess.stats.elapsedMs
        val usageSourceTag = if (sess.stats.lastUsageReported) {
            if (zh) "官方 API 精确统计" else "API Usage Reported"
        } else {
            if (zh) "本地分词估算" else "Local Token Estimate"
        }
        val activeUsageLabel = st.activeSessionModelDisplayLabel(sess.id)
        val activeUsageBackend = st.activeBackendForSession(sess.id)
        val isOfficialAccountBackend = activeUsageBackend == com.dra.app.harness.OfficialBackendId.CODEX ||
            activeUsageBackend == com.dra.app.harness.OfficialBackendId.DSH ||
            activeUsageBackend == com.dra.app.harness.OfficialBackendId.ANTIGRAVITY
        val displayUsageModel = if (sess.stats.lastModelLabel.isNotBlank() && sess.stats.lastBackendId == activeUsageBackend.wireId) {
            activeUsageLabel
        } else {
            activeUsageLabel
        }
        AlertDialog(
            onDismissRequest = { onDismissUsageSheet() },
            containerColor = skin.sheetBg,
            title = { Txt(value = tr("usage_detail"), style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Txt(
                        value = "${tr("model_label")}: $displayUsageModel ($usageSourceTag)",
                        style = T.capBold,
                        color = skin.ink
                    )
                    if (sess.stats.lastModelLabel.isNotBlank() && !displayUsageModel.contains(sess.stats.lastModelLabel, ignoreCase = true)) {
                        Txt(
                            value = if (zh) "上轮实测模型: ${sess.stats.lastModelLabel}" else "Last turn model: ${sess.stats.lastModelLabel}",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Txt(
                        value = if (zh)
                            "当前上下文输入: ${ModelCap.formatTok(sess.stats.promptTokens)} · 上轮输出: ${ModelCap.formatTok(lastOut)} tok"
                        else
                            "Context Prompt: ${ModelCap.formatTok(sess.stats.promptTokens)} · Last Output: ${ModelCap.formatTok(lastOut)} tok",
                        style = T.cap,
                        color = skin.sub
                    )
                    val subNote = if (sess.stats.subagentTokens > 0) {
                        if (zh) " · 含子代理 ${ModelCap.formatTok(sess.stats.subagentTokens)}" else " · incl. subagents ${ModelCap.formatTok(sess.stats.subagentTokens)}"
                    } else ""
                    Txt(
                        value = if (zh)
                            "全会话累计: ${ModelCap.formatTok(sess.stats.totalTokens)} tok (输入 ${ModelCap.formatTok(sess.stats.totalPromptTokens)} + 输出 ${ModelCap.formatTok(sess.stats.completionTokens)}$subNote) · 缓存命中: $cachePct% (${ModelCap.formatTok(cacheHits)})"
                        else
                            "Session Total: ${ModelCap.formatTok(sess.stats.totalTokens)} tok (in ${ModelCap.formatTok(sess.stats.totalPromptTokens)} + out ${ModelCap.formatTok(sess.stats.completionTokens)}$subNote) · Cache hit: $cachePct% (${ModelCap.formatTok(cacheHits)})",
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
                        val estSuffix = if (!sess.stats.lastUsageReported) (if (zh) "（估算）" else " (est.)") else ""
                        Txt(
                            value = "TTFT: $ttftStr · $genTag: $speedStr$estSuffix",
                            style = T.cap,
                            color = skin.sub
                        )
                    }
                    if (sess.stats.modelBuckets.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "按模型分桶明细" else "Per-Model Breakdown",
                            style = T.capBold,
                            color = skin.ink
                        )
                        sess.stats.modelBuckets.forEach { b ->
                            val bTps = ModelCap.computeGenTps(b.lastCompletionTokens, b.lastGenMs, 0L)
                            val bTtft = if (b.lastTtftMs > 0L) "${b.lastTtftMs}ms" else "--"
                            val bSpd = if (bTps > 0.0) "%.1f tok/s".format(bTps) else "--"
                            val src = if (b.usageReported) "" else (if (zh) " · 估" else " · est")
                            Txt(
                                value = "• ${b.modelLabel} (${b.turnsCount}${if (zh) "轮" else "t"}): ${ModelCap.formatTok(b.totalTokens)} tok · TTFT $bTtft · $bSpd$src",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                    }
                    val estSessionCost = com.dra.app.harness.ModelPricingCatalog.estimateUsageCostUsd(
                        displayUsageModel,
                        com.dra.app.harness.LlmUsage(
                            promptTokens = sess.stats.totalPromptTokens,
                            completionTokens = sess.stats.completionTokens,
                            cachedTokens = sess.stats.totalCachedTokens
                        ),
                        st.app.budget.customRatesSnapshot()
                    )
                    val monthSpend = st.app.budget.monthlySpentUsd()
                    val monthCap = st.app.budget.monthlyLimitUsd()
                    val taskCap = st.app.budget.perTaskLimitUsd()
                    val capNote = buildString {
                        if (taskCap > 0.0) append(if (zh) " · 单次上限 ${com.dra.app.harness.ModelPricingCatalog.formatUsd(taskCap)}" else " · Task cap ${com.dra.app.harness.ModelPricingCatalog.formatUsd(taskCap)}")
                        if (monthCap > 0.0) append(if (zh) " · 本月 ${com.dra.app.harness.ModelPricingCatalog.formatUsd(monthSpend)}/${com.dra.app.harness.ModelPricingCatalog.formatUsd(monthCap)}" else " · Month ${com.dra.app.harness.ModelPricingCatalog.formatUsd(monthSpend)}/${com.dra.app.harness.ModelPricingCatalog.formatUsd(monthCap)}")
                        else if (monthSpend > 0.0) append(if (zh) " · 本月 ${com.dra.app.harness.ModelPricingCatalog.formatUsd(monthSpend)}" else " · Month ${com.dra.app.harness.ModelPricingCatalog.formatUsd(monthSpend)}")
                    }
                    Txt(
                        value = if (isOfficialAccountBackend) {
                            if (zh) "计费说明: 官方账号 / 订阅额度（不按 BYOK 单价估算）"
                            else "Billing: Official account / subscription quota"
                        } else if (zh) {
                            "估算本会话费用: ${com.dra.app.harness.ModelPricingCatalog.formatUsd(estSessionCost)}$capNote"
                        } else {
                            "Est. Session Cost: ${com.dra.app.harness.ModelPricingCatalog.formatUsd(estSessionCost)}$capNote"
                        },
                        style = T.cap,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(6.dp))
                    SevenDayUsageTrendCard(
                        bars = st.dailyUsageBars,
                        loading = st.usageTrendLoading,
                        zh = zh
                    )
                }
            },
            confirmButton = { OutlineBtn(tr("confirm")) { onDismissUsageSheet() } }
        )
    }
}


@Composable
private fun GreetingVisualCanvas(variant: Int, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val strokeColor = skin.ink.copy(alpha = 0.72f)
    val v = ((variant % 4) + 4) % 4
    androidx.compose.foundation.Canvas(
        modifier = modifier.size(width = 74.dp, height = 44.dp)
    ) {
        val sx = size.width / 88f
        val sy = size.height / 52f
        val strokeW = 2.2f * ((sx + sy) * 0.5f)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = strokeW,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round
        )
        fun quad(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, alpha: Float = 1f) {
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(x0 * sx, y0 * sy)
                quadraticTo(cx * sx, cy * sy, x1 * sx, y1 * sy)
            }
            drawPath(path = p, color = strokeColor.copy(alpha = strokeColor.alpha * alpha), style = stroke)
        }
        fun line(x0: Float, y0: Float, x1: Float, y1: Float, alpha: Float = 1f) {
            drawLine(
                color = strokeColor.copy(alpha = strokeColor.alpha * alpha),
                start = androidx.compose.ui.geometry.Offset(x0 * sx, y0 * sy),
                end = androidx.compose.ui.geometry.Offset(x1 * sx, y1 * sy),
                strokeWidth = strokeW,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
        when (v) {
            0 -> {
                // 微笑线稿表情（极简双弧眼 + 柔和微笑，同桌面端 Stream.jsx）
                quad(22f, 20f, 27f, 14f, 32f, 20f)
                quad(56f, 20f, 61f, 14f, 66f, 20f)
                quad(35f, 32f, 44f, 40f, 53f, 32f)
            }
            1 -> {
                // 俏皮眨眼线稿表情（左竖眼 + 右弯眉 + 嘴角微扬）
                line(27f, 15f, 27f, 22f)
                quad(55f, 20f, 61f, 14f, 67f, 20f)
                quad(36f, 33f, 45f, 39f, 55f, 31f)
            }
            2 -> {
                // 专注好奇线稿表情（微挑眉 + 平和笑）
                quad(22f, 14f, 27f, 11f, 32f, 14f, alpha = 0.6f)
                line(27f, 19f, 27f, 23f)
                line(61f, 17f, 61f, 23f)
                quad(38f, 34f, 44f, 38f, 50f, 34f)
            }
            else -> {
                // 舒心淡定线稿表情（小圆点眼 + 轻微笑 + 浅腮线）
                drawCircle(
                    color = strokeColor,
                    radius = 1.6f * ((sx + sy) * 0.5f),
                    center = androidx.compose.ui.geometry.Offset(28f * sx, 19f * sy)
                )
                drawCircle(
                    color = strokeColor,
                    radius = 1.6f * ((sx + sy) * 0.5f),
                    center = androidx.compose.ui.geometry.Offset(60f * sx, 19f * sy)
                )
                quad(36f, 31f, 44f, 38f, 52f, 31f)
                line(18f, 26f, 22f, 26f, alpha = 0.35f)
                line(66f, 26f, 70f, 26f, alpha = 0.35f)
            }
        }
    }
}

@Composable
internal fun ThreadWelcomeCard(st: AppState, sessionId: String, zh: Boolean) {
    val skin = LocalSkin.current
    val hasAnyReady = st.hasAnyReadyAi()
    var greetNonce by remember(sessionId) { mutableIntStateOf(0) }
    val baseVariant = remember(sessionId) {
        var h = 0
        for (ch in sessionId) h = (h * 31 + ch.code)
        kotlin.math.abs(h + (System.currentTimeMillis() / 60_000L).toInt()) % 4
    }
    val visualVariant = (baseVariant + greetNonce) % 4
    val greeting = remember(zh, sessionId, greetNonce) {
        DesktopVoice.greetNow(zh = zh, salt = "$sessionId:$greetNonce")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 132.dp, bottom = 28.dp, start = 26.dp, end = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .clickable { greetNonce++ }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            androidx.compose.animation.AnimatedContent(
                targetState = visualVariant,
                transitionSpec = {
                    (fadeIn(androidx.compose.animation.core.tween(180)) +
                        scaleIn(initialScale = 0.90f, animationSpec = androidx.compose.animation.core.tween(180)))
                        .togetherWith(fadeOut(androidx.compose.animation.core.tween(120)))
                },
                label = "greet_visual"
            ) { v ->
                DraworkLanternBot3D(
                    mood = "idle",
                    size = 76.dp,
                    seed = v,
                    customMascotDir = st.druleState.config.customMascotDir,
                    customPhotoPath = st.druleState.config.avatarPath
                )
            }
            androidx.compose.animation.AnimatedContent(
                targetState = greeting,
                transitionSpec = {
                    fadeIn(androidx.compose.animation.core.tween(200))
                        .togetherWith(fadeOut(androidx.compose.animation.core.tween(120)))
                },
                label = "greet_text"
            ) { text ->
                Txt(
                    value = text,
                    style = T.h2.copy(
                        fontSize = 19.sp,
                        lineHeight = 29.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.3).sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    ),
                    color = skin.ink.copy(alpha = 0.90f)
                )
            }
        }
        if (!hasAnyReady) {
            DraGlassCard(
                radius = com.dra.app.ui.DraRadii.card,
                heroGlint = true,
                onClick = { st.navigate(Route.Onboarding) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "还没连上 AI" else "No AI connected yet",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "配置自己的 API Key 或登录官方账号" else "Add your API Key or sign in",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    SolidBtn(
                        text = if (zh) "去连接" else "Connect",
                        height = 34.dp
                    ) { st.navigate(Route.Onboarding) }
                }
            }
        }
    }
}
