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