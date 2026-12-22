package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dra.app.harness.AccessTier
import com.dra.app.harness.GlobalKernelSettings
import com.dra.app.ui.L
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.S
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route

@Composable
fun SettingsScreen(
    st: AppState,
    appear: String,
    scaleKey: String,
    onAppearChange: (String) -> Unit,
    onLangChange: (String) -> Unit,
    onScaleChange: (String) -> Unit
) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    LaunchedEffect(Unit) { st.refreshDevicePerms() }
    var showConfirmClear by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showConnDialog by remember { mutableStateOf(false) }
    var budgetTaskInput by remember { mutableStateOf("") }
    var budgetMonthInput by remember { mutableStateOf("") }
    var rateInInput by remember { mutableStateOf("") }
    var rateOutInput by remember { mutableStateOf("") }
    var rateCachedInput by remember { mutableStateOf("") }
    var proxyInputMode by remember(st.proxyMode) { mutableStateOf(st.proxyMode) }
    var proxyInputHost by remember(st.proxyHost) { mutableStateOf(st.proxyHost) }
    var proxyInputPort by remember(st.proxyPort) { mutableStateOf(st.proxyPort.toString()) }
    var proxyTesting by remember { mutableStateOf(false) }
    var proxyTestResult by remember { mutableStateOf("") }
    var customDirDraft by remember(st.customGlobalDirective) { mutableStateOf(st.customGlobalDirective) }

    LaunchedEffect(Unit) { st.refreshProxyStatus() }

    val localVer = remember { st.localVersionName() }
    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("settings"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = "v$localVer"
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { SectionHeader(if (zh) "全局内核与回复样式（切换模型不失效）" else "Global Kernel & Reply Style") }
            item {
                WarmCard {
                    Txt(
                        value = if (zh) "回复排版样式预设" else "Reply Layout Style",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Txt(
                        value = if (zh) "同时作用于系统提示词与端侧排版渲染，自动对齐表格并防止长文挤成一坨。" else "Controls both prompt structure and on-device Markdown layout.",
                        style = T.micro,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(8.dp))
                    val presets = listOf(
                        GlobalKernelSettings.STYLE_MAGAZINE to (if (zh) "极简杂志风" else "Magazine"),
                        GlobalKernelSettings.STYLE_ENGINEERING to (if (zh) "紧凑工程风" else "Engineering"),
                        GlobalKernelSettings.STYLE_REPORT to (if (zh) "清晰报告风" else "Report")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { (key, label) ->
                            val selected = st.replyStylePreset == key
                            Surface(
                                onClick = {
                                    st.updateReplyStylePreset(key)
                                    st.showToast(if (zh) "已切换回复样式：$label" else "Style set: $label")
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) skin.accentSoft else skin.card2,
                                border = BorderStroke(if (selected) 1.dp else 0.6.dp, if (selected) skin.accent else skin.hair)
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Txt(
                                        value = label,
                                        style = T.microBold,
                                        color = if (selected) skin.accent else skin.ink,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(0.7.dp).background(skin.hair))
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { st.updateConciseActionFirst(!st.conciseActionFirst) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "干实事少说废话（行动优先内核）" else "Action-First Concise Mode",
                                style = T.capBold,
                                color = skin.ink
                            )
                            Txt(
                                value = if (zh) "禁寒暄废话、直接调工具拿结果，对全部自备模型与子智能体生效。" else "No fluff; act directly across all BYOK models & Subagents.",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Pill(
                            text = if (st.conciseActionFirst) (if (zh) "已开启" else "ON") else (if (zh) "已关闭" else "OFF"),
                            bg = if (st.conciseActionFirst) skin.ok.copy(0.15f) else skin.card2,
                            fg = if (st.conciseActionFirst) skin.ok else skin.faint
                        ) { st.updateConciseActionFirst(!st.conciseActionFirst) }
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(0.7.dp).background(skin.hair))
                    Spacer(Modifier.height(10.dp))

                    Txt(
                        value = if (zh) "全局附加指令（跨模型持久化注入）" else "Custom Global Directive",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Txt(
                        value = if (zh) "填写你希望模型与子智能体长期遵守的风格或输出约定。" else "Injected into every turn across BYOK models and Subagents.",
                        style = T.micro,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(8.dp))
                    WarmInput(
                        value = customDirDraft,
                        onValueChange = { customDirDraft = it },
                        placeholder = if (zh) "例如：所有方案优先给表格对比；代码改动必须附带验证命令…" else "e.g. Prefer comparison tables and exact verification commands…",
                        singleLine = false
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(
                            text = if (zh) "保存全局指令" else "Save Directive",
                            modifier = Modifier.weight(1f),
                            height = 36.dp
                        ) {
                            st.updateCustomGlobalDirective(customDirDraft)
                            st.showToast(if (zh) "已保存全局内核指令，切换模型也会持续生效" else "Global directive saved")
                        }
                        if (customDirDraft.isNotBlank() || st.customGlobalDirective.isNotBlank()) {
                            OutlineBtn(if (zh) "清空" else "Clear", height = 36.dp) {
                                customDirDraft = ""
                                st.updateCustomGlobalDirective("")
                                st.showToast(if (zh) "已清空自定义指令" else "Cleared")
                            }
                        }
                    }
                }
            }

            item { SectionHeader(if (zh) "模型服务与个人 API（BYOK）" else "Model Providers (BYOK)") }
            item {
                val hasByok = st.hasReadyByokProvider()
                val provCount = st.byokProviders.size
                val modelCount = st.byokProviders.sumOf { it.models.size }
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Brain,
                        title = if (zh) "个人模型列表与 API 导入" else "Personal Model Providers & API Import",
                        subtitle = if (provCount > 0) {
                            if (zh) "已导入 $provCount 家提供商（$modelCount 个模型） · 当前：${st.activeModelDisplayLabel()}"
                            else "$provCount provider(s) ($modelCount models) · Active: ${st.activeModelDisplayLabel()}"
                        } else {
                            if (zh) "接入 DeepSeek / OpenAI / Gemini / Ollama 或 JSON 导入"
                            else "Add DeepSeek, OpenAI, Gemini, Ollama, or import JSON"
                        },
                        iconTint = if (hasByok) skin.ok else skin.accent,
                        iconBg = if (hasByok) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = if (hasByok) (if (zh) "已配置" else "Ready") else if (provCount > 0) (if (zh) "$provCount 家" else "$provCount prov") else (if (zh) "去配置" else "Setup"),
                                bg = if (hasByok) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                                fg = if (hasByok) skin.ok else skin.accent
                            )
                        }
                    ) { st.navigate(Route.Models) }
                    GroupDivider()
                    val bTick = st.budgetRevision
                    val tCap = remember(bTick) { st.app.budget.perTaskLimitUsd() }
                    val mCap = remember(bTick) { st.app.budget.monthlyLimitUsd() }
                    val mSpent = remember(bTick) { st.app.budget.monthlySpentUsd() }
                    val capSummary = if (tCap <= 0.0 && mCap <= 0.0) {
                        if (zh) "未设上限 · 本月估算 ${com.dra.app.harness.ModelPricingCatalog.formatUsd(mSpent)}"
                        else "Uncapped · Month est. ${com.dra.app.harness.ModelPricingCatalog.formatUsd(mSpent)}"
                    } else {
                        if (zh) "单任务 ${if (tCap > 0) com.dra.app.harness.ModelPricingCatalog.formatUsd(tCap) else "不限"} · 月限 ${if (mCap > 0) com.dra.app.harness.ModelPricingCatalog.formatUsd(mCap) else "不限"} · 已用 ${com.dra.app.harness.ModelPricingCatalog.formatUsd(mSpent)}"
                        else "Task ${if (tCap > 0) com.dra.app.harness.ModelPricingCatalog.formatUsd(tCap) else "Off"} · Month ${if (mCap > 0) com.dra.app.harness.ModelPricingCatalog.formatUsd(mCap) else "Off"} · Used ${com.dra.app.harness.ModelPricingCatalog.formatUsd(mSpent)}"
                    }
                    GroupedRow(
                        icon = Lu.ShieldCheck,
                        title = if (zh) "成本预算与模型参考单价" else "Cost Budget & Model Pricing",
                        subtitle = capSummary,
                        iconTint = if (tCap > 0.0 || mCap > 0.0) skin.ok else skin.sub,
                        iconBg = if (tCap > 0.0 || mCap > 0.0) skin.ok.copy(alpha = 0.14f) else skin.card2,
                        trailing = {
                            Pill(
                                text = if (tCap > 0.0 || mCap > 0.0) (if (zh) "已启用" else "Guarded") else (if (zh) "设置" else "Set"),
                                bg = if (tCap > 0.0 || mCap > 0.0) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                fg = if (tCap > 0.0 || mCap > 0.0) skin.ok else skin.sub
                            )
                        }
                    ) {
                        budgetTaskInput = if (tCap > 0.0) String.format(java.util.Locale.US, "%.2f", tCap) else "0"
                        budgetMonthInput = if (mCap > 0.0) String.format(java.util.Locale.US, "%.2f", mCap) else "0"
                        val rate = com.dra.app.harness.ModelPricingCatalog.referenceRateFor(
                            st.activeModelId,
                            st.app.budget.customRatesSnapshot()
                        )
                        rateInInput = String.format(java.util.Locale.US, "%.3f", rate.inputUsdPer1M)
                        rateOutInput = String.format(java.util.Locale.US, "%.3f", rate.outputUsdPer1M)
                        rateCachedInput = String.format(java.util.Locale.US, "%.3f", rate.cachedInputUsdPer1M)
                        showBudgetDialog = true
                    }
                }
            }

            item { SectionHeader(if (zh) "离线语音与网络代理" else "Offline Voice & Network Proxy") }
            item {
                val proxySubtitle = when {
                    st.proxyMode == "direct" -> if (zh) "已设为直连模式" else "Direct mode (proxy disabled)"
                    st.activeProxyLabel.isNotBlank() -> if (zh) "已连代理 ${st.activeProxyLabel}" else "Proxy active ${st.activeProxyLabel}"
                    st.proxyMode == "manual" && st.proxyHost.isNotBlank() -> "${st.proxyHost}:${st.proxyPort}"
                    else -> if (zh) "自动探测本地代理 / 点击设置 IP 与端口" else "Auto local tunnel / Tap to set IP & port"
                }
                val proxyConnected = st.activeProxyLabel.isNotBlank()
                GroupedCard {
                    val vs = st.voiceState
                    GroupedRow(
                        icon = Lu.AudioLines,
                        title = if (zh) "离线语音识别引擎（SenseVoice）" else "Offline Voice ASR (SenseVoice)",
                        subtitle = when {
                            st.asrDownloading -> if (zh) {
                                "正在下载 ${(st.asrDownloadFraction * 100f).toInt()}%（${String.format("%.1f", st.asrDownloadDoneMb)} / ${String.format("%.1f", st.asrDownloadTotalMb)} MB）"
                            } else {
                                "Downloading ${(st.asrDownloadFraction * 100f).toInt()}%"
                            }
                            st.asrModelReady -> if (zh) {
                                "已就绪 · 占用 ${String.format("%.1f", vs.asrInstalledMb.coerceAtLeast(1.0))} MB · 本地离线转文字"
                            } else {
                                "Ready · ${String.format("%.1f", vs.asrInstalledMb.coerceAtLeast(1.0))} MB on disk · 100% offline ASR"
                            }
                            else -> if (zh) "按需下载 ~226 MB 离线模型，支持按住发语音自动转文字" else "Optional ~226 MB download for offline voice messages"
                        },
                        iconTint = if (st.asrModelReady) skin.ok else skin.accent,
                        iconBg = if (st.asrModelReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            if (st.asrModelReady && !st.asrDownloading) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Pill(text = "${String.format("%.0f", vs.asrInstalledMb)}MB", bg = skin.ok.copy(alpha = 0.14f), fg = skin.ok)
                                    Pill(text = if (zh) "删除" else "Del", bg = skin.bad.copy(alpha = 0.12f), fg = skin.bad) {
                                        st.clearOfflineAsrModel()
                                    }
                                }
                            } else {
                                Pill(
                                    text = when {
                                        st.asrDownloading -> "${(st.asrDownloadFraction * 100f).toInt()}%"
                                        else -> if (zh) "下载" else "Get"
                                    },
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                )
                            }
                        }
                    ) {
                        st.refreshOfflineAsrState()
                        st.showAsrDownloadDialog = true
                    }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Volume2,
                        title = if (zh) "离线语音朗读引擎（MeloTTS）" else "Offline Reply Speech (MeloTTS)",
                        subtitle = when {
                            vs.ttsDownloading -> if (zh) {
                                "正在下载 ${(vs.ttsDownloadFraction * 100f).toInt()}%（${String.format("%.1f", vs.ttsDownloadDoneMb)} / ${String.format("%.1f", vs.ttsDownloadTotalMb)} MB）"
                            } else {
                                "Downloading ${(vs.ttsDownloadFraction * 100f).toInt()}%"
                            }
                            vs.ttsModelReady -> if (zh) {
                                "已就绪 · 占用 ${String.format("%.1f", vs.ttsInstalledMb.coerceAtLeast(1.0))} MB · 本地自然朗读回复"
                            } else {
                                "Ready · ${String.format("%.1f", vs.ttsInstalledMb.coerceAtLeast(1.0))} MB on disk · 100% offline TTS"
                            }
                            else -> if (zh) "按需下载 ~71 MB 离线模型，支持任意机型一键朗读回复" else "Optional ~71 MB download to read replies aloud"
                        },
                        iconTint = if (vs.ttsModelReady) skin.ok else skin.accent,
                        iconBg = if (vs.ttsModelReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            if (vs.ttsModelReady && !vs.ttsDownloading) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Pill(text = "${String.format("%.0f", vs.ttsInstalledMb)}MB", bg = skin.ok.copy(alpha = 0.14f), fg = skin.ok)
                                    Pill(text = if (zh) "删除" else "Del", bg = skin.bad.copy(alpha = 0.12f), fg = skin.bad) {
                                        vs.clearTtsModel()
                                    }
                                }
                            } else {
                                Pill(
                                    text = when {
                                        vs.ttsDownloading -> "${(vs.ttsDownloadFraction * 100f).toInt()}%"
                                        else -> if (zh) "下载" else "Get"
                                    },
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                )
                            }
                        }
                    ) {
                        st.refreshOfflineAsrState()
                        vs.showTtsDownloadDialog = true
                    }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.ShieldAlert,
                        title = if (zh) "崩溃日志与脱敏诊断包" else "Crash Logs & Diagnostics",
                        subtitle = if (zh) "默认不上传任何数据；仅保留本地记录，一键复制或分享已自动脱敏的诊断包" else "Zero telemetry; local crash logs with auto key redaction for copy/share",
                        iconTint = skin.sub,
                        iconBg = skin.card2,
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill(text = if (zh) "复制" else "Copy", bg = skin.card2, fg = skin.ink) { st.copyCrashDiagnostics() }
                                Pill(text = if (zh) "分享" else "Share", bg = skin.accentSoft, fg = skin.accent) { st.shareCrashDiagnostics() }
                            }
                        }
                    ) { st.copyCrashDiagnostics() }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Download,
                        title = tr("check_update"),
                        subtitle = st.updateResult?.let { u ->
                            if (u.hasUpdate) {
                                if (zh) "发现新版 ${u.latestRelease?.tagName.orEmpty()} · 点击下载或看更新日志" else "New ${u.latestRelease?.tagName.orEmpty()} available · View changelog"
                            } else if (u.error.isBlank()) {
                                if (zh) "当前已最新 v${st.localVersionName()} · 点击查看更新日志" else "Up to date (v${st.localVersionName()}) · Changelog"
                            } else tr("check_update_desc")
                        } ?: tr("check_update_desc"),
                        iconTint = if (st.updateResult?.hasUpdate == true) skin.ok else skin.accent,
                        iconBg = if (st.updateResult?.hasUpdate == true) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = if (st.updateChecking) (if (zh) "检测中" else "Checking")
                                else if (st.updateResult?.hasUpdate == true) (st.updateResult?.latestRelease?.tagName ?: "New")
                                else (if (zh) "检测" else "Check"),
                                bg = if (st.updateResult?.hasUpdate == true) skin.ok.copy(alpha = 0.16f) else skin.accentSoft,
                                fg = if (st.updateResult?.hasUpdate == true) skin.ok else skin.accent
                            )
                        }
                    ) { st.checkForAppUpdates(openDialog = true, manual = true) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.ExternalLink,
                        title = if (zh) "问题反馈 (GitHub Issues)" else "Report Bug / Feedback (GitHub)",
                        subtitle = if (zh) "自动预填版本号、机型与脱敏信息直达 GitHub Issues（绝不含 API Key 或聊天）" else "Opens GitHub Issues pre-filled with version, ABI & device (no keys/chats)",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft,
                        trailing = {
                            Pill(text = if (zh) "反馈 →" else "Open →", bg = skin.accentSoft, fg = skin.accent)
                        }
                    ) { st.openGitHubFeedbackIssue() }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Globe,
                        title = if (zh) "海外社媒代理 (TikTok / YouTube / IG)" else "Overseas Proxy (TikTok / YT / IG)",
                        subtitle = proxySubtitle,
                        iconTint = if (proxyConnected) skin.ok else skin.accent,
                        iconBg = if (proxyConnected) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = if (proxyConnected) (if (zh) "在线" else "Active") else (if (zh) "配置" else "Setup"),
                                bg = if (proxyConnected) skin.ok.copy(0.14f) else skin.accentSoft,
                                fg = if (proxyConnected) skin.ok else skin.accent
                            )
                        }
                    ) {
                        proxyInputMode = st.proxyMode
                        proxyInputHost = st.proxyHost
                        proxyInputPort = st.proxyPort.toString()
                        proxyTestResult = ""
                        showProxyDialog = true
                    }
                    GroupDivider()
                    val connRep = st.connHealthReport
                    GroupedRow(
                        icon = Lu.Activity,
                        title = if (zh) "连接体检（网络 / 代理 / GitHub / BYOK）" else "Connection Health Checkup",
                        subtitle = when {
                            st.connHealthBusy -> if (zh) "正在探测 4 项链路（0 Token）…" else "Probing 4 endpoints (0 tokens)…"
                            connRep != null -> if (zh) "上次体检：${connRep.okCount}/${connRep.items.size} 项通过" else "Last check: ${connRep.okCount}/${connRep.items.size} passed"
                            else -> if (zh) "一键排查联网、代理端口、GitHub 与个人 API 端点" else "Test phone network, proxy tunnel, GitHub & BYOK /models"
                        },
                        iconTint = when {
                            connRep == null -> skin.accent
                            connRep.allPassed -> skin.ok
                            else -> skin.warn
                        },
                        iconBg = when {
                            connRep == null -> skin.accentSoft
                            connRep.allPassed -> skin.ok.copy(alpha = 0.14f)
                            else -> skin.warn.copy(alpha = 0.14f)
                        },
                        trailing = {
                            Pill(
                                text = if (st.connHealthBusy) (if (zh) "体检中" else "Running") else (if (zh) "体检" else "Check"),
                                bg = skin.accentSoft,
                                fg = skin.accent
                            )
                        }
                    ) {
                        showConnDialog = true
                        st.runConnectionHealthCheck()
                    }
                }
            }

            item { SectionHeader(tr("ws_perm_section")) }
            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.ShieldCheck,
                        title = tr("perm_tier"),
                        subtitle = "${st.devicePerms.grantedCount}/${st.devicePerms.totalCount} " +
                            (if (zh) "项手机权限已就绪" else "phone perms ready") +
                            " · " + (if (st.devicePerms.accessibilityReady) tr("acc_enabled") else tr("acc_disabled")),
                        iconTint = if (st.devicePerms.grantedCount == st.devicePerms.totalCount) skin.ok else skin.accent,
                        iconBg = if (st.devicePerms.grantedCount == st.devicePerms.totalCount) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Txt(
                                value = if (st.tier == AccessTier.FREE) tr("tier_free") else tr("tier_guarded"),
                                style = T.capBold,
                                color = skin.accent
                            )
                        }
                    ) { st.navigate(Route.Tier) }
                    GroupDivider()
                    val puRev = st.phoneUseRevision
                    val puOn = remember(puRev) { st.app.phoneUseConfig.isEnabled() }
                    val puTier = remember(puRev) { st.app.phoneUse.effectiveRuntimeTier() }
                    GroupedRow(
                        icon = Lu.ShieldCheck,
                        title = if (zh) "手机操作（虚拟屏 v2 · 默认关闭）" else "Phone-use (Virtual Screen v2)",
                        subtitle = if (puOn) (if (zh) puTier.labelZh else puTier.labelEn)
                        else (if (zh) "未启用 · 含 Shizuku 后台虚拟屏与五步开通向导" else "Off · Shizuku VirtualDisplay & 5-step safety onboarding"),
                        iconTint = if (puOn) skin.ok else skin.sub,
                        iconBg = if (puOn) skin.ok.copy(alpha = 0.14f) else skin.card2,
                        trailing = {
                            Pill(
                                text = if (puOn) "T${puTier.level}" else (if (zh) "去开通" else "Setup"),
                                bg = if (puOn) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                fg = if (puOn) skin.ok else skin.sub
                            )
                        }
                    ) { st.navigate(Route.PhoneUse) }
                    GroupDivider()
                    val codexOn = (st.backendStates[com.dra.app.harness.OfficialBackendId.CODEX]?.signedIn == true)
                    val dshOn = (st.backendStates[com.dra.app.harness.OfficialBackendId.DSH]?.signedIn == true)
                    val readyBackends = listOfNotNull(
                        if (codexOn) "Codex" else null,
                        if (dshOn) "DSH" else null
                    )
                    GroupedRow(
                        icon = Lu.Blocks,
                        title = if (zh) "多后端官方客户端（Codex · DSH）" else "Official Agent Backends (Codex · DSH)",
                        subtitle = if (readyBackends.isNotEmpty()) {
                            (if (zh) "已连接：${readyBackends.joinToString(" + ")} · 会话可随时切换" else "Connected: ${readyBackends.joinToString(" + ")}")
                        } else {
                            if (zh) "用真实官方 Codex CLI / DeepSeek Harness 账号登录并自动获取模型" else "Sign in with official Codex / DSH accounts & auto-fetch models"
                        },
                        iconTint = if (readyBackends.isNotEmpty()) skin.ok else skin.accent,
                        iconBg = if (readyBackends.isNotEmpty()) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = if (readyBackends.isNotEmpty()) "${readyBackends.size} On" else (if (zh) "去登录" else "Setup"),
                                bg = if (readyBackends.isNotEmpty()) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                fg = if (readyBackends.isNotEmpty()) skin.ok else skin.sub
                            )
                        }
                    ) { st.navigate(Route.Backends) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.FolderOpen,
                        title = tr("workspaces"),
                        subtitle = st.activeWorkspace.name
                    ) { st.navigate(Route.Workspaces) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Workflow,
                        title = if (zh) "Git 管理器（分会话）" else "Git Manager (Per Session)",
                        subtitle = if (zh) "查看各会话所属工作区的分支、改动 Diff 与提交历史" else "Inspect branch, diffs & commits per session workspace",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { st.navigate(Route.GitManager(st.currentSessionId)) }
                }
            }

            item { SectionHeader(tr("appear_section")) }
            item {
                val ctx = LocalContext.current
                val lang = LocalLang.current
                var langMode by remember(lang) { mutableStateOf(S.langMode(ctx)) }
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("day" to tr("day"), "night" to tr("night"), "auto" to tr("auto")).forEach { (m, label) ->
                            Pill(label, if (appear == m) skin.btn else skin.card2, if (appear == m) skin.on else skin.sub) { onAppearChange(m) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "auto" to (if (zh) "跟随系统" else "Auto"),
                            "zh" to "中文",
                            "en" to "English"
                        ).forEach { (m, label) ->
                            Pill(label, if (langMode == m) skin.btn else skin.card2, if (langMode == m) skin.on else skin.sub) {
                                langMode = m
                                onLangChange(m)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        listOf("S", "M", "L").forEach { k ->
                            Pill(k, if (scaleKey == k) skin.accentSoft else skin.card2, if (scaleKey == k) skin.accent else skin.sub) { onScaleChange(k) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(
                            value = if (zh) "最大并发会话" else "Max concurrent turns",
                            style = T.cap,
                            color = skin.sub,
                            modifier = Modifier.weight(1f)
                        )
                        listOf(1, 2, 4, 6).forEach { cap ->
                            Pill(
                                text = "$cap",
                                bg = if (st.maxConcurrentTurns == cap) skin.btn else skin.card2,
                                fg = if (st.maxConcurrentTurns == cap) skin.on else skin.sub
                            ) { st.setMaxConcurrentTurnsLimit(cap) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(
                            value = if (zh) "回复思考过程" else "Thinking process",
                            style = T.capBold,
                            color = skin.sub,
                            modifier = Modifier.weight(1f)
                        )
                        Pill(
                            text = if (st.showThinkingInline) (if (zh) "默认展开" else "Expanded") else (if (zh) "默认隐藏" else "Hidden"),
                            bg = if (st.showThinkingInline) skin.btn else skin.card2,
                            fg = if (st.showThinkingInline) skin.on else skin.sub
                        ) { st.toggleThinkingInline() }
                    }
                }
            }

            item { SectionHeader(if (zh) "灵动岛、通知音与桌面角标" else "Dynamic Island, Sound & Badges") }
            item {
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "消息通知提示音" else "Message Notification Sound", style = T.bodyBold, color = skin.ink)
                            Txt(
                                value = if (zh) "收到新消息、任务完成、定时提醒或需确认时发出提示音（前台与后台均生效）" else "Play chime when new replies, scheduled alerts, or approvals arrive",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Switch(checked = st.notifSoundEnabled, onCheckedChange = { st.toggleNotifSound() })
                    }
                    if (st.notifSoundEnabled) {
                        Spacer(Modifier.height(8.dp))
                        val styleOptions = listOf(
                            com.dra.app.harness.MessageSoundEngine.STYLE_CHIME to (if (zh) "清脆双音" else "Crisp Chime"),
                            com.dra.app.harness.MessageSoundEngine.STYLE_SOFT to (if (zh) "柔和叮咚" else "Soft Bell"),
                            com.dra.app.harness.MessageSoundEngine.STYLE_SYSTEM to (if (zh) "系统默认" else "System Default")
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            styleOptions.forEach { (id, label) ->
                                val sel = st.notifSoundStyle == id
                                Pill(
                                    text = label,
                                    bg = if (sel) skin.btn else skin.card2,
                                    fg = if (sel) skin.on else skin.sub
                                ) { st.updateNotifSoundStyle(id) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(
                                text = if (zh) "试听提示音" else "Test Sound",
                                bg = skin.accentSoft,
                                fg = skin.accent
                            ) { st.previewNotifSound() }
                            Pill(
                                text = if (zh) "系统通道铃声设置 →" else "Channel Sound →",
                                bg = skin.card2,
                                fg = skin.ink
                            ) { st.openNotifChannelSettings() }
                        }
                        val notifVol = st.notifStreamVolume()
                        val chReady = st.isNotifChannelSoundReady()
                        if (notifVol <= 0) {
                            Spacer(Modifier.height(6.dp))
                            Txt(
                                value = if (zh) "⚠ 当前手机「通知音量」为 0，请按音量键调大通知音量以免静音。" else "⚠ System notification volume is 0.",
                                style = T.micro,
                                color = skin.warn
                            )
                        } else if (st.devicePerms.notificationsReady && !chReady) {
                            Spacer(Modifier.height(6.dp))
                            Txt(
                                value = if (zh) "⚠ 系统通知通道当前未开启响铃，点击上方「系统通道铃声设置」开启即可。" else "⚠ OS notification channel sound is muted; tap Channel Sound to enable.",
                                style = T.micro,
                                color = skin.warn
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "桌面图标未读角标" else "Launcher Icon Badge", style = T.bodyBold, color = skin.ink)
                            Txt(value = if (zh) "适配小米/华为/荣耀/OPPO/vivo/三星桌面未读数字" else "Sync unread count badge across Android OEM launchers", style = T.micro, color = skin.sub)
                        }
                        Switch(checked = st.badgeEnabled, onCheckedChange = { st.toggleBadgeCount() })
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "系统实况灵动岛与步骤进度" else "System Live Island & Steps", style = T.bodyBold, color = skin.ink)
                            Txt(
                                value = if (st.devicePerms.notificationsReady) (if (zh) "调用系统灵动岛/流体云/原子岛展示实时步骤，点击即可展开任务面板" else "Uses OS native Live Updates to show live steps")
                                else (if (zh) "需先允许通知权限才能展示系统灵动岛进度" else "Allow notification permission for Live Island"),
                                style = T.micro,
                                color = if (st.devicePerms.notificationsReady) skin.sub else skin.warn
                            )
                        }
                        Switch(checked = st.floatingIslandEnabled, onCheckedChange = { st.toggleFloatingIsland() })
                    }
                    if (!st.devicePerms.notificationsReady) {
                        Spacer(Modifier.height(8.dp))
                        Pill(
                            text = if (zh) "开启系统通知权限 →" else "Grant Notifications →",
                            bg = skin.accentSoft,
                            fg = skin.accent
                        ) { st.requestBasicPhonePermissions() }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "局域网明文 HTTP 模型" else "LAN Cleartext HTTP Models",
                                style = T.bodyBold,
                                color = skin.ink
                            )
                            Txt(
                                value = if (zh) "仅放行私网 IP（192.168.x / 10.x / localhost）连接本地 Ollama/LM Studio，公网始终强制 HTTPS"
                                else "Allows HTTP only for private LAN/localhost (Ollama/LM Studio); public hosts always enforce HTTPS",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Switch(
                            checked = st.allowLanCleartextModels,
                            onCheckedChange = { st.setAllowLanCleartextModelsEnabled(it) }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "同步导出产物到公开下载目录" else "Mirror Deliverables to Downloads",
                                style = T.bodyBold,
                                color = skin.ink
                            )
                            Txt(
                                value = if (zh) "将生成物镜像到 Download/Drawork/（自动拦截含 API Key/私钥的敏感文件）"
                                else "Mirrors deliverables to Download/Drawork/ (auto-blocks files containing API keys or private keys)",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Switch(
                            checked = st.publicMirrorEnabled,
                            onCheckedChange = { st.updatePublicMirrorEnabled(it) }
                        )
                    }
                }
            }

            item { SectionHeader(tr("diag_section")) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GroupedCard {
                        GroupedRow(
                            icon = Lu.Scale,
                            title = tr("terms_privacy"),
                            subtitle = tr("terms_privacy_desc"),
                            iconTint = skin.accent,
                            iconBg = skin.accentSoft
                        ) { showTermsDialog = true }
                        GroupDivider()
                        GroupedRow(
                            icon = Lu.Activity,
                            title = tr("diagnostics"),
                            subtitle = if (zh) "完整工具环境 (arm64 + x86_64) 与硬件自检" else "Full tool runtime & hardware self-check"
                        ) { st.navigate(Route.Diag) }
                    }
                    OutlineBtn(tr("clear_data"), Modifier.fillMaxWidth(), fg = skin.bad) { showConfirmClear = true }
                }
            }
        }
    }

    if (showProxyDialog) {
        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "海外社媒网络代理" else "Overseas Proxy Bridge", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(
                        value = if (zh) "手机无 VPN 时可复用电脑代理：USB 线连电脑用 adb reverse，或填写电脑局域网 IP + 端口（如 7890）。"
                        else "Reuse PC proxy without a phone VPN: USB adb reverse or PC LAN IP + port (e.g. 7890).",
                        style = T.cap,
                        color = skin.sub
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "auto" to (if (zh) "自动探测" else "Auto"),
                            "manual" to (if (zh) "电脑IP" else "Manual"),
                            "direct" to (if (zh) "直连" else "Direct")
                        ).forEach { (k, label) ->
                            Pill(
                                text = label,
                                bg = if (proxyInputMode == k) skin.btn else skin.card2,
                                fg = if (proxyInputMode == k) skin.on else skin.sub
                            ) { proxyInputMode = k }
                        }
                    }
                    if (proxyInputMode == "manual") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(2f)) {
                                WarmInput(value = proxyInputHost, onValueChange = { proxyInputHost = it }, placeholder = "192.168.1.x")
                            }
                            Box(Modifier.weight(1f)) {
                                WarmInput(value = proxyInputPort, onValueChange = { proxyInputPort = it }, placeholder = "7890")
                            }
                        }
                    }
                    OutlineBtn(
                        text = if (proxyTesting) (if (zh) "探测与测试 YouTube / TikTok 中…" else "Testing YouTube / TikTok…")
                        else (if (zh) "一键测试 YouTube / TikTok 连通" else "Test YouTube & TikTok"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!proxyTesting) {
                            st.updateProxyConfig(proxyInputMode, proxyInputHost, proxyInputPort.toIntOrNull() ?: 7890)
                            proxyTesting = true
                            st.testProxyAndOverseas { res ->
                                proxyTestResult = res
                                proxyTesting = false
                            }
                        }
                    }
                    if (proxyTestResult.isNotBlank()) {
                        QuoteCard {
                            Txt(value = proxyTestResult, style = T.micro, color = skin.ink2)
                        }
                    }
                }
            },
            confirmButton = {
                SolidBtn(tr("confirm")) {
                    st.updateProxyConfig(proxyInputMode, proxyInputHost, proxyInputPort.toIntOrNull() ?: 7890)
                    showProxyDialog = false
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showProxyDialog = false } }
        )
    }

    if (showBudgetDialog) {
        val activeMId = st.activeModelId.ifBlank { "default" }
        AlertDialog(
            onDismissRequest = { showBudgetDialog = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "任务成本预算与参考单价" else "Cost Budget & Pricing Guard", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(
                        value = if (zh) "接近或超出单任务/月度预算时，内核将在每轮调用前自动暂停并等待你确认追加或放行（0 = 不限制，本地 Ollama 自动为 $0）。"
                        else "Before exceeding a task or monthly cap, the kernel auto-pauses before calling the model (0 = uncapped, local Ollama = $0).",
                        style = T.micro,
                        color = skin.sub
                    )
                    Txt(value = if (zh) "单任务预算上限 (USD)" else "Per-Task Cap (USD)", style = T.capBold, color = skin.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("0", "0.10", "0.50", "2.00").forEach { p ->
                            Pill(
                                text = if (p == "0") (if (zh) "不限" else "Off") else "\$$p",
                                bg = if (budgetTaskInput == p) skin.btn else skin.card2,
                                fg = if (budgetTaskInput == p) skin.on else skin.sub
                            ) { budgetTaskInput = p }
                        }
                    }
                    WarmInput(value = budgetTaskInput, onValueChange = { budgetTaskInput = it }, placeholder = "0.50")
                    Txt(value = if (zh) "月度总预算上限 (USD)" else "Monthly Cap (USD)", style = T.capBold, color = skin.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("0", "5.00", "20.00", "50.00").forEach { p ->
                            Pill(
                                text = if (p == "0") (if (zh) "不限" else "Off") else "\$$p",
                                bg = if (budgetMonthInput == p) skin.btn else skin.card2,
                                fg = if (budgetMonthInput == p) skin.on else skin.sub
                            ) { budgetMonthInput = p }
                        }
                    }
                    WarmInput(value = budgetMonthInput, onValueChange = { budgetMonthInput = it }, placeholder = "20.00")
                    Txt(
                        value = if (zh) "当前模型参考单价 ($activeMId · 每百万 Token USD)"
                        else "Reference Rate ($activeMId · USD / 1M tokens)",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.weight(1f)) {
                            WarmInput(value = rateInInput, onValueChange = { rateInInput = it }, placeholder = "In")
                        }
                        Box(Modifier.weight(1f)) {
                            WarmInput(value = rateOutInput, onValueChange = { rateOutInput = it }, placeholder = "Out")
                        }
                        Box(Modifier.weight(1f)) {
                            WarmInput(value = rateCachedInput, onValueChange = { rateCachedInput = it }, placeholder = "Cache")
                        }
                    }
                }
            },
            confirmButton = {
                SolidBtn(tr("confirm")) {
                    val tVal = budgetTaskInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val mVal = budgetMonthInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    st.updateBudgetCaps(tVal, mVal)
                    val inRate = rateInInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0)
                    val outRate = rateOutInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0)
                    val cachedRate = rateCachedInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0)
                    if (st.activeModelId.isNotBlank() && inRate != null && outRate != null) {
                        st.updateModelPricingRate(
                            st.activeModelId,
                            com.dra.app.harness.ModelPricingRate(
                                inputUsdPer1M = inRate,
                                outputUsdPer1M = outRate,
                                cachedInputUsdPer1M = cachedRate ?: (inRate * 0.25)
                            )
                        )
                    }
                    showBudgetDialog = false
                    st.showToast(if (zh) "预算与参考单价已保存" else "Budget & pricing saved")
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showBudgetDialog = false } }
        )
    }

    if (showConnDialog) {
        val rep = st.connHealthReport
        AlertDialog(
            onDismissRequest = { showConnDialog = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "4 项无状态连接体检" else "Connection Health Checkup", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (st.connHealthBusy) {
                        Txt(value = if (zh) "正在并发检测联网、本地代理、GitHub Releases 与个人 API /models（消耗 0 Token）…" else "Probing network, proxy, GitHub Releases & BYOK /models (0 tokens spent)…", style = T.cap, color = skin.sub)
                    } else if (rep != null) {
                        rep.items.forEach { item ->
                            QuoteCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Pill(
                                        text = if (item.ok) (if (zh) "正常" else "OK") else (if (zh) "异常" else "FAIL"),
                                        bg = if (item.ok) skin.ok.copy(alpha = 0.14f) else skin.bad.copy(alpha = 0.14f),
                                        fg = if (item.ok) skin.ok else skin.bad
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Txt(
                                        value = if (zh) item.titleZh else item.titleEn,
                                        style = T.capBold,
                                        color = skin.ink,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Txt(value = "${item.latencyMs}ms", style = T.micro, color = skin.faint)
                                }
                                Spacer(Modifier.height(4.dp))
                                Txt(
                                    value = if (zh) item.detailZh else item.detailEn,
                                    style = T.micro,
                                    color = skin.ink2
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "重新检测" else "Re-check") { st.runConnectionHealthCheck() }
            },
            dismissButton = { OutlineBtn(tr("confirm")) { showConnDialog = false } }
        )
    }

    if (showConfirmClear) {
        AlertDialog(
            onDismissRequest = { showConfirmClear = false },
            containerColor = skin.card,
            title = { Txt(value = tr("clear_data"), style = T.h2, color = skin.ink) },
            text = { Txt(value = tr("clear_confirm_msg"), style = T.body, color = skin.sub) },
            confirmButton = {
                SolidBtn(tr("confirm")) { st.clearAllLocalData(); showConfirmClear = false }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showConfirmClear = false } }
        )
    }

    if (showTermsDialog) {
        TermsAndPrivacyDialog(zh = zh) { showTermsDialog = false }
    }
}

@Composable
internal fun TermsAndPrivacyDialog(zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var tab by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.card,
        title = { Txt(value = tr("terms_privacy"), style = T.h2, color = skin.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(
                        text = if (zh) "开源协议 (Apache-2.0)" else "License (Apache-2.0)",
                        bg = if (tab == 0) skin.btn else skin.card2,
                        fg = if (tab == 0) skin.on else skin.sub
                    ) { tab = 0 }
                    Pill(
                        text = if (zh) "本地 / API 边界" else "Data Boundaries",
                        bg = if (tab == 1) skin.btn else skin.card2,
                        fg = if (tab == 1) skin.on else skin.sub
                    ) { tab = 1 }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(14.dp))
                        .background(skin.card2)
                        .padding(12.dp)
                ) {
                    if (tab == 0) {
                        Txt(value = if (zh) L.TERMS_TEXT_ZH else L.TERMS_TEXT_EN, style = T.cap, color = skin.ink)
                    } else {
                        val localList = if (zh) L.PRIVACY_LOCAL_BOUNDARY else L.PRIVACY_LOCAL_BOUNDARY_EN
                        val cloudList = if (zh) L.PRIVACY_CLOUD_BOUNDARY else L.PRIVACY_CLOUD_BOUNDARY_EN
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Txt(
                                value = if (zh) "本机设备端留存（默认不上云）" else "On-Device Local Data",
                                style = T.capBold,
                                color = skin.ok
                            )
                            localList.forEach { line ->
                                Txt(value = "• $line", style = T.cap, color = skin.ink)
                            }
                            Spacer(Modifier.height(4.dp))
                            Txt(
                                value = if (zh) "必要网络交互（经 TLS 传输）" else "Direct Network Calls (TLS)",
                                style = T.capBold,
                                color = skin.accent
                            )
                            cloudList.forEach { line ->
                                Txt(value = "• $line", style = T.cap, color = skin.ink)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { SolidBtn(tr("confirm"), onClick = onDismiss) }
    )
}
