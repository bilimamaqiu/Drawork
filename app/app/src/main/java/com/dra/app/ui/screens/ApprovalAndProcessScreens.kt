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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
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

/**
 * 04 Approval — High-emphasis confirmation screen matching `mockups/v5` Screen 04 1:1.
 */
@Composable
fun ApprovalScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val req = st.pendingApproval
    val sid = st.pendingApprovalSessionId ?: st.currentSessionId
    var remainingSec by remember(req?.id) { mutableIntStateOf(req?.countdownAutoAllowSec ?: 0) }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(req?.id, req?.countdownAutoAllowSec, st.freeRiskPromptEnabled, lifecycleOwner) {
        if (req != null && req.countdownAutoAllowSec > 0 && st.freeRiskPromptEnabled) {
            var r = req.countdownAutoAllowSec
            remainingSec = r
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (r > 0 && st.freeRiskPromptEnabled && st.pendingApproval?.id == req.id) {
                    delay(1000L)
                    r -= 1
                    remainingSec = r
                }
                if (r <= 0 && st.freeRiskPromptEnabled && st.appInForeground && st.pendingApproval?.id == req.id) {
                    st.resolveApproval(ApprovalOutcome.ALLOW_ONCE, sid)
                }
            }
        } else {
            remainingSec = 0
        }
    }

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
                val isIrrev = req.riskClass == RiskClass.IRREVERSIBLE
                val isTainted = req.taintSource.isNotBlank()
                QuoteCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Lu.ShieldAlert,
                            contentDescription = null,
                            tint = if (isIrrev || isTainted) skin.bad else skin.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Txt(
                            value = "${req.tool} · ${req.act}",
                            style = T.capBold,
                            color = if (isIrrev || isTainted) skin.bad else skin.accent
                        )
                    }
                    if (isIrrev || isTainted) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isIrrev) {
                                Pill(
                                    text = if (zh) "不可逆高危动作" else "Irreversible Action",
                                    bg = skin.bad.copy(0.14f),
                                    fg = skin.bad
                                )
                            }
                            if (isTainted) {
                                Pill(
                                    text = if (zh) "外源输入已标记 (${req.taintSource.take(22)})" else "Untrusted Source (${req.taintSource.take(22)})",
                                    bg = skin.warn.copy(0.16f),
                                    fg = skin.warn
                                )
                            }
                        }
                    }
                    if (req.riskReasons.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Txt(
                            value = req.riskReasons.joinToString(" · "),
                            style = T.microBold,
                            color = skin.ink2
                        )
                    }
                    if (req.countdownAutoAllowSec > 0) {
                        Spacer(Modifier.height(6.dp))
                        Txt(
                            value = if (zh) "自由模式高风险提醒：已自动保存前置快照备份，${remainingSec}s 后自动放行（可随时取消）"
                            else "Full Access warning: Pre-action backup saved. Auto-proceeding in ${remainingSec}s unless stopped.",
                            style = T.microBold,
                            color = skin.warn
                        )
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Txt(value = tr("tier_guarded_desc"), style = T.cap, color = skin.sub)
                    }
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
                            st.resolveApproval(ApprovalOutcome.DENY, sid)
                        }
                        SolidBtn(
                            text = if (req.countdownAutoAllowSec > 0) "${tr("allow_once")} (${remainingSec}s)" else tr("allow_once"),
                            modifier = Modifier.weight(1.2f)
                        ) {
                            st.resolveApproval(ApprovalOutcome.ALLOW_ONCE, sid)
                        }
                    }
                    if (req.allowSessionBypass) {
                        Spacer(Modifier.height(8.dp))
                        OutlineBtn(tr("allow_session"), Modifier.fillMaxWidth()) {
                            st.resolveApproval(ApprovalOutcome.ALLOW_TOOL_SESSION, sid)
                        }
                    }
                    if (req.countdownAutoAllowSec > 0) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Txt(
                                value = if (zh) "自由模式保留高危倒计时提醒" else "Keep high-risk countdown in Free Mode",
                                style = T.micro,
                                color = skin.sub,
                                modifier = Modifier.weight(1f)
                            )
                            DraSoftSwitch(
                                checked = st.freeRiskPromptEnabled,
                                onCheckedChange = {
                                    st.toggleFreeRiskPromptEnabled()
                                    if (!st.freeRiskPromptEnabled) remainingSec = 0
                                }
                            )
                        }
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
