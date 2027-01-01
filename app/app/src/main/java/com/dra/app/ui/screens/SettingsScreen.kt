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
import androidx.compose.material3.Icon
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

@OptIn(ExperimentalLayoutApi::class)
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
    val ctx = LocalContext.current
    val lang = LocalLang.current
    var langMode by remember(lang) { mutableStateOf(S.langMode(ctx)) }
    var showAccessDialog by remember { mutableStateOf(false) }
    var showFullRiskConfirm by remember { mutableStateOf(false) }
    var showExtensionsDialog by remember { mutableStateOf(false) }
    var showTasksHubDialog by remember { mutableStateOf(false) }
    var showStyleDialog by remember { mutableStateOf(false) }
    var showVoiceAndNotifDialog by remember { mutableStateOf(false) }
    var showEffortDialog by remember { mutableStateOf(false) }
    var showContextDialog by remember { mutableStateOf(false) }
    var ctxInputText by remember { mutableStateOf("") }
    var maxTokInputText by remember { mutableStateOf("") }

    val curSandbox = st.sandboxMode
    val accessShort = when (curSandbox) {
        com.dra.app.harness.SandboxMode.READ_ONLY -> tr("access_read_only_short")
        com.dra.app.harness.SandboxMode.WORKSPACE_WRITE -> tr("access_workspace_short")
        com.dra.app.harness.SandboxMode.FULL_ACCESS -> tr("access_full_short")
    }
    val curModelLabel = st.activeComposerBadgeLabel(st.currentSessionId)

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("settings"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Hero active AI summary card (v3 Porcelain Glass with fold-teal corner glint)
            item("hero_ai") {
                DraGlassCard(
                    radius = com.dra.app.ui.DraRadii.hero,
                    strong = true,
                    heroGlint = true,
                    onClick = { st.navigate(Route.Models) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        BackendBrandLogo(
                            id = st.activeBackendForSession(st.currentSessionId),
                            size = 38.dp
                        )
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = curModelLabel.ifBlank { if (zh) "尚未连接 AI" else "No AI connected" },
                                style = T.bodyBold,
                                color = skin.ink,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Txt(
                                value = if (zh) "管理模型、API Key 与账号" else "Manage models, API Keys & accounts",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        OutlineBtn(
                            text = if (zh) "管理" else "Manage",
                            height = 31.dp
                        ) { st.navigate(Route.Models) }
                    }
                }
            }

            // v1.1.0 Launch Home swap & Drule proactive assistant entry
            item("grp_drule_home") {
                val curLaunchHome = st.druleState.config.launchHome
                DraGlassCard(radius = 20.dp) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Txt(if (zh) "启动首屏" else "Launch home screen", style = T.capBold, color = skin.ink)
                                    BetaTag(label = "Drule Beta")
                                }
                                Txt(if (zh) "在普通对话与主动助理间切换，侧栏自动显示另一方" else "Swap launch screen between Chat and assistant", style = T.nano, color = skin.sub)
                            }
                            OutlineBtn(if (zh) "打开" else "Open", height = 30.dp) { st.navigate(Route.Drule) }
                        }
                        DraGlidingSegmentedBar(
                            options = listOf("chat" to (if (zh) "普通对话" else "Chat"), "drule" to st.druleState.config.assistantName.ifBlank { "Drule" }),
                            selectedKey = curLaunchHome,
                            onSelect = { st.setLaunchHome(it) }
                        )
                    }
                }
            }

            // Live Updates / Dynamic Island self-check card (honest API 36+ & OEM whitelist status)
            item("grp_island_check") {
                val islandCtx = androidx.compose.ui.platform.LocalContext.current
                val notifOk = remember(st.devicePerms) { com.dra.app.harness.DynamicIslandBridge.canPostNotifications(islandCtx) }
                val liveChOk = remember(st.devicePerms) { com.dra.app.harness.DynamicIslandBridge.isLiveChannelEnabled(islandCtx) }
                val isApi36 = android.os.Build.VERSION.SDK_INT >= 36
                val promotedOk = remember(st.devicePerms) { com.dra.app.harness.DynamicIslandBridge.canPostPromotedNotifications(islandCtx) }
                val statusDesc = when {
                    !notifOk -> if (zh) "未授予通知权限，无法显示实况进度" else "Notification permission required"
                    !st.floatingIslandEnabled -> if (zh) "已在下方「实况进度开关」中关闭" else "Disabled by Live Updates toggle below"
                    !liveChOk -> if (zh) "实况通知通道被系统关闭或静音拦截" else "Live Updates channel disabled in OS settings"
                    isApi36 && promotedOk -> if (zh) "Android 16+ 原生实况已授权（16 QPR1+ 显示状态栏胶囊）" else "Android 16+ Promoted Ongoing enabled"
                    isApi36 && !promotedOk -> if (zh) "需在系统设置允许「实况/提升持续通知」才会上胶囊" else "Allow Promoted Ongoing in OS settings for status chip"
                    else -> if (zh) "当前系统以标准进度通知展示（国产 ROM 私有岛需厂商白名单）" else "Using standard progress card (OEM islands require whitelist)"
                }
                DraGlassCard(radius = 20.dp) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(skin.glassInset),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.Activity, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Txt(if (zh) "系统实况通知 / 灵动岛" else "Live Updates & Progress", style = T.capBold, color = skin.ink)
                                Txt(
                                    value = statusDesc,
                                    style = T.nano,
                                    color = if (notifOk && liveChOk && (!isApi36 || promotedOk)) skin.sub else skin.warn
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isApi36 && notifOk && !promotedOk) {
                                OutlineBtn(if (zh) "开启实况权限" else "Allow Live", height = 30.dp) {
                                    com.dra.app.harness.DynamicIslandBridge.openPromotionSettings(islandCtx)
                                }
                            }
                            OutlineBtn(if (zh) "发送实况测试" else "Test Live", height = 30.dp) {
                                if (!notifOk || !liveChOk) {
                                    com.dra.app.harness.DruleProactiveScheduler.openNotificationSettings(islandCtx)
                                } else if (!st.floatingIslandEnabled) {
                                    st.showToast(if (zh) "请先开启下方「系统实况进度条」开关" else "Enable Live Updates toggle first")
                                } else {
                                    val (posted, promotable) = com.dra.app.harness.DynamicIslandBridge.sendLiveIslandTest(islandCtx)
                                    st.showToast(
                                        when {
                                            !posted -> if (zh) "系统拒绝发送实况测试通知" else "OS rejected test notification"
                                            isApi36 && promotable -> if (zh) "已发送真实 ongoing 实况测试（12s 自动结束，符合上岛标准）" else "Sent real ongoing Live Update test (promotable)"
                                            else -> if (zh) "已发送持续进度条测试（12s 自动结束）" else "Sent ongoing progress test (12s)"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Group 1: AI & Models
            item("hdr_ai") { SectionHeader(if (zh) "AI 与模型" else "AI & Models") }
            item("grp_ai") {
                val bTick = st.budgetRevision
                val tCap = remember(bTick) { st.app.budget.perTaskLimitUsd() }
                val mCap = remember(bTick) { st.app.budget.monthlyLimitUsd() }
                val proxySubtitle = when {
                    st.proxyMode == "direct" -> if (zh) "当前直连" else "Direct mode"
                    st.activeProxyLabel.isNotBlank() -> if (zh) "已检测代理：${st.activeProxyLabel}" else "Proxy: ${st.activeProxyLabel}"
                    st.proxyMode == "manual" && st.proxyHost.isNotBlank() -> "${st.proxyHost}:${st.proxyPort}"
                    else -> if (zh) "自动探测 · 检测仅作提醒，不锁死登录" else "Auto detect · Advisory only"
                }
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Brain,
                        title = if (zh) "重新运行连接向导" else "Run setup wizard again",
                        subtitle = if (zh) "API Key · DSH · Codex · Antigravity · 本地模型" else "API Key · DSH · Codex · Antigravity · Local"
                    ) { st.navigate(Route.Onboarding) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Globe,
                        title = if (zh) "网络与代理设置" else "Network & Proxy",
                        subtitle = proxySubtitle
                    ) {
                        proxyInputMode = st.proxyMode
                        proxyInputHost = st.proxyHost
                        proxyInputPort = st.proxyPort.toString()
                        proxyTestResult = ""
                        showProxyDialog = true
                    }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Brain,
                        title = if (zh) "默认思考强度" else "Default thinking effort",
                        subtitle = if (zh) "跨模型与对话默认生效，与底部模型菜单实时同步" else "Applies by default and stays synced with composer menu",
                        trailing = {
                            val curEffKey = st.effortLevel.trim().lowercase().let { if (it == "off") "" else it }
                            val effLabel = when (curEffKey) {
                                "minimal" -> if (zh) "极低" else "Minimal"
                                "low" -> if (zh) "低" else "Low"
                                "medium", "med" -> if (zh) "中" else "Medium"
                                "high" -> if (zh) "高" else "High"
                                "xhigh" -> if (zh) "很高" else "XHigh"
                                "max" -> if (zh) "极高" else "Max"
                                else -> if (zh) "自动" else "Auto"
                            }
                            Pill(text = effLabel, bg = skin.accentSoft, fg = skin.ink)
                        }
                    ) { showEffortDialog = true }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Gauge,
                        title = if (zh) "上下文窗口大小" else "Context window size",
                        subtitle = run {
                            val eff = st.effectiveContextWindow()
                            val modelMax = st.knownModelContextWindow()
                            val fmt = com.dra.app.harness.ModelCap.capPretty(eff).ifBlank { "128K" }
                            val clamped = st.maxContextOverride > 0 && modelMax > 0 && st.maxContextOverride > modelMax
                            when {
                                clamped && zh -> "已按模型上限 $fmt 封顶（防后端拒绝）"
                                clamped -> "Clamped to model limit $fmt"
                                st.maxContextOverride > 0 && zh -> "手动指定：$fmt（控制压缩预算）"
                                st.maxContextOverride > 0 -> "Custom: $fmt (compaction budget)"
                                zh -> "自动：$fmt（随当前模型动态匹配）"
                                else -> "Auto: $fmt (follows active model)"
                            }
                        },
                        trailing = {
                            val eff = st.effectiveContextWindow()
                            val fmt = com.dra.app.harness.ModelCap.capPretty(eff).ifBlank { "128K" }
                            Pill(
                                text = if (st.maxContextOverride > 0) fmt else (if (zh) "自动·$fmt" else "Auto·$fmt"),
                                bg = skin.accentSoft,
                                fg = skin.ink
                            )
                        }
                    ) {
                        ctxInputText = if (st.maxContextOverride > 0) st.maxContextOverride.toString() else ""
                        maxTokInputText = if (st.maxTokensOverride > 0) st.maxTokensOverride.toString() else ""
                        showContextDialog = true
                    }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Blocks,
                        title = if (zh) "官方账号与本地运行环境" else "Official Accounts & Runtime",
                        subtitle = if (zh) "管理 Codex / DSH / Antigravity 登录与下载线路" else "Manage Codex / DSH / Antigravity & download line"
                    ) { st.navigate(Route.Backends) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.ShieldCheck,
                        title = if (zh) "费用预算与参考单价" else "Budget & Pricing Caps",
                        subtitle = if (tCap <= 0.0 && mCap <= 0.0) {
                            if (zh) "当前不设上限" else "Uncapped"
                        } else {
                            if (zh) "单任务 / 月度上限已启用" else "Caps enabled"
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

            // Group 2: Access & Appearance
            item("hdr_access") { SectionHeader(if (zh) "权限与外观" else "Access & Appearance") }
            item("grp_access") {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.ShieldCheck,
                        title = if (zh) "默认执行权限" else "Default execution access",
                        subtitle = if (zh) "只读 / 工作区 / 完全" else "Read / Workspace / Full",
                        trailing = { Pill(text = accessShort, bg = skin.accentSoft, fg = skin.ink) }
                    ) { showAccessDialog = true }
                    GroupDivider()
                    GroupedRow(
                        icon = if (skin.dark) Lu.Moon else Lu.Sun,
                        title = if (zh) "主题外观" else "Theme",
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("day" to tr("day"), "night" to tr("night"), "auto" to tr("auto")).forEach { (m, label) ->
                                    Pill(label, if (appear == m) skin.btn else skin.card2, if (appear == m) skin.on else skin.sub) {
                                        onAppearChange(m)
                                    }
                                }
                            }
                        }
                    )
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Globe,
                        title = if (zh) "语言" else "Language",
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(
                                    "auto" to (if (zh) "系统" else "Auto"),
                                    "zh" to "中文",
                                    "en" to "EN"
                                ).forEach { (m, label) ->
                                    Pill(label, if (langMode == m) skin.btn else skin.card2, if (langMode == m) skin.on else skin.sub) {
                                        langMode = m
                                        onLangChange(m)
                                    }
                                }
                            }
                        }
                    )
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.AudioLines,
                        title = if (zh) "字号、语音与通知" else "Text size, Voice & Alerts",
                        subtitle = if (zh) "字号 $scaleKey · 离线语音、提示音与桌面角标" else "Scale $scaleKey · Voice, chime, badge & island"
                    ) { showVoiceAndNotifDialog = true }
                }
            }

            // Group 3: Capabilities & Workspace (merged Caps + Panel secondary features, MCP deduplicated!)
            item("hdr_caps") { SectionHeader(if (zh) "能力与工作区" else "Capabilities & Workspace") }
            item("grp_caps") {
                val readyMcpCount = st.mcpServers.count { it.status == "ready" && it.config.enabled }
                val sess = st.currentSession()
                GroupedCard {
                    GroupedRow(
                        icon = Lu.FolderOpen,
                        title = if (zh) "工作区管理" else "Workspaces",
                        subtitle = st.activeWorkspace.name
                    ) { st.navigate(Route.Workspaces) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Blocks,
                        title = if (zh) "工具、技能与扩展" else "Tools, Skills & Extensions",
                        subtitle = if (zh) "${com.dra.app.harness.ToolsCatalog.ALL.size} 项工具 · ${st.skills.count { it.enabled }} 技能 · $readyMcpCount 个 MCP"
                        else "${com.dra.app.harness.ToolsCatalog.ALL.size} tools · ${st.skills.count { it.enabled }} skills · $readyMcpCount MCP"
                    ) { showExtensionsDialog = true }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.SquareCheck,
                        title = if (zh) "任务、后台与文件" else "Tasks, Jobs & Files",
                        subtitle = if (zh) "${sess.todos.size} 待办 · ${st.jobs.size} 后台 · ${st.subagents.size} 协作代理"
                        else "${sess.todos.size} todos · ${st.jobs.size} jobs · ${st.subagents.size} agents"
                    ) { showTasksHubDialog = true }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Brain,
                        title = tr("memory_kb"),
                        subtitle = "${st.memories.size} ${tr("mem_unit")} · ${st.kbDocs.size} ${tr("kb_unit")}"
                    ) { st.navigate(Route.Memory) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.MousePointerClick,
                        title = if (zh) "手机操控与系统权限" else "Phone control & permissions",
                        subtitle = "${st.devicePerms.grantedCount}/${st.devicePerms.totalCount} " +
                            (if (zh) "项权限已就绪" else "permissions ready")
                    ) { st.navigate(Route.Tier) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Lightbulb,
                        title = if (zh) "回复风格与全局指令" else "Reply Style & Directives",
                        subtitle = if (zh) "排版预设、简洁模式与思考过程默认展开" else "Layout preset, concise mode & defaults"
                    ) { showStyleDialog = true }
                }
            }

            // Group 4: System & About (+ default-OFF Developer details toggle!)
            item("hdr_sys") { SectionHeader(if (zh) "系统与关于" else "System & About") }
            item("grp_sys") {
                val upd = st.updateResult
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Activity,
                        title = tr("dev_details"),
                        subtitle = tr("dev_details_desc"),
                        trailing = {
                            DraSoftSwitch(
                                checked = st.developerDetailsEnabled,
                                onCheckedChange = { st.setDeveloperDetailsFlag(it) }
                            )
                        }
                    )
                    if (st.developerDetailsEnabled) {
                        GroupDivider()
                        GroupedRow(
                            icon = Lu.Activity,
                            title = if (zh) "连接体检（网络 / 代理 / GitHub / API）" else "Connection Health Checkup",
                            subtitle = st.connHealthReport?.let {
                                if (zh) "上次体检：${it.okCount}/${it.items.size} 通过" else "Last: ${it.okCount}/${it.items.size} passed"
                            } ?: (if (zh) "探测 4 项链路（消耗 0 Token）" else "Probe 4 links (0 tokens)")
                        ) {
                            showConnDialog = true
                            st.runConnectionHealthCheck()
                        }
                        GroupDivider()
                        GroupedRow(
                            icon = Lu.Gauge,
                            title = tr("diagnostics"),
                            subtitle = if (zh) "Python / Node / Git / 硬件与沙箱自检" else "Python / Node / Git / hardware self-check"
                        ) { st.navigate(Route.Diag) }
                        GroupDivider()
                        GroupedRow(
                            icon = Lu.ShieldAlert,
                            title = if (zh) "崩溃日志与脱敏诊断包" else "Crash Logs & Diagnostics",
                            subtitle = if (zh) "默认不上传数据，点击复制脱敏诊断" else "Zero telemetry; tap to copy redacted logs"
                        ) { st.copyCrashDiagnostics() }
                    }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Download,
                        title = tr("check_update"),
                        subtitle = when {
                            st.updateChecking -> if (zh) "正在检查更新…" else "Checking…"
                            upd?.hasUpdate == true -> if (zh) "发现新版 ${upd.latestRelease?.tagName.orEmpty()}" else "Update ${upd.latestRelease?.tagName.orEmpty()}"
                            else -> "v$localVer · ${st.localEditionLabel()}"
                        }
                    ) { st.checkForAppUpdates(openDialog = true, manual = true) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.ExternalLink,
                        title = if (zh) "问题反馈 (GitHub Issues)" else "Report Bug / Feedback",
                        subtitle = if (zh) "预填机型与版本，不含密钥或聊天" else "Pre-fills device info; never includes keys/chats"
                    ) { st.openGitHubFeedbackIssue() }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Scale,
                        title = if (zh) "关于与许可协议" else "About & License",
                        subtitle = "Apache-2.0-NC-1.0"
                    ) { showTermsDialog = true }
                }
            }

            item("clear_btn") {
                Spacer(Modifier.height(4.dp))
                OutlineBtn(tr("clear_data"), Modifier.fillMaxWidth(), fg = skin.bad) { showConfirmClear = true }
            }
        }
    }

    if (showEffortDialog) {
        val rawOpts = st.activeEffortOptionsFor(st.currentSessionId)
        val effortOpts = if (rawOpts.size >= 2) rawOpts else listOf("", "low", "medium", "high")
        val curEffKey = st.effortLevel.trim().lowercase().let { if (it == "off") "" else it }
        DraAlertDialog(
            onDismissRequest = { showEffortDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "默认思考强度" else "Default thinking effort", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Txt(
                        value = if (zh) "选择默认推理强度。支持调节的模型（Codex、DeepSeek DSH、Antigravity 与兼容 API Key）会立即生效。"
                        else "Select the default reasoning effort. Applies immediately to supported backends (Codex, DeepSeek DSH, Antigravity & API Key models).",
                        style = T.cap,
                        color = skin.sub
                    )
                    DraGlidingSegmentedBar(
                        options = effortOpts.map { key ->
                            key to when (key) {
                                "off" -> if (zh) "关闭" else "Off"
                                "minimal" -> if (zh) "极低" else "Min"
                                "low" -> if (zh) "低" else "Low"
                                "medium", "med" -> if (zh) "中" else "Med"
                                "high" -> if (zh) "高" else "High"
                                "xhigh" -> if (zh) "很高" else "XHigh"
                                "max" -> if (zh) "极高" else "Max"
                                else -> if (zh) "自动" else "Auto"
                            }
                        },
                        selectedKey = if (curEffKey in effortOpts) curEffKey else effortOpts.first(),
                        useObsidianActive = true,
                        onSelect = { chosen ->
                            st.saveEffort(chosen)
                            st.showToast(if (zh) "已更新默认思考强度" else "Default effort updated")
                        }
                    )
                }
            },
            confirmButton = { SolidBtn(tr("confirm")) { showEffortDialog = false } }
        )
    }

    if (showContextDialog) {
        val presets = listOf(
            0 to (if (zh) "自动" else "Auto"),
            32_000 to "32K",
            64_000 to "64K",
            128_000 to "128K",
            256_000 to "256K",
            512_000 to "512K",
            1_000_000 to "1M"
        )
        fun parseCtxTokens(raw: String): Int? {
            val clean = raw.trim().uppercase()
            if (clean.isEmpty()) return 0
            return when {
                clean.endsWith("M") -> clean.removeSuffix("M").toDoubleOrNull()?.let { (it * 1_000_000).toInt() }
                clean.endsWith("K") -> clean.removeSuffix("K").toDoubleOrNull()?.let { (it * 1_000).toInt() }
                else -> clean.toIntOrNull()
            }?.coerceIn(0, 2_000_000)
        }
        DraAlertDialog(
            onDismissRequest = { showContextDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "上下文窗口大小" else "Context window size", style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Txt(
                        value = if (zh) "设置本地对话压缩预算与用量进度条上限（设为「自动」则随当前模型自动匹配）。"
                        else "Sets the history compaction budget and usage gauge ceiling (Auto follows the active model).",
                        style = T.cap,
                        color = skin.sub
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (tokens, label) ->
                            val curParsed = parseCtxTokens(ctxInputText) ?: -1
                            val sel = curParsed == tokens
                            Pill(
                                text = label,
                                bg = if (sel) skin.btn else skin.card2,
                                fg = if (sel) skin.on else skin.sub
                            ) {
                                ctxInputText = if (tokens == 0) "" else tokens.toString()
                            }
                        }
                    }
                    Txt(
                        value = if (zh) "自定义上下文（如 128K / 1M，留空=自动）"
                        else "Custom context (e.g. 128K / 1M, blank = Auto)",
                        style = T.microBold,
                        color = skin.sub
                    )
                    WarmInput(
                        value = ctxInputText,
                        onValueChange = { ctxInputText = it },
                        placeholder = if (zh) "留空自动匹配模型" else "Blank = Auto"
                    )
                    Txt(
                        value = if (zh) "最大输出 Token 上限（可选，留空=模型默认）"
                        else "Max output tokens (optional, blank = default)",
                        style = T.microBold,
                        color = skin.sub
                    )
                    WarmInput(
                        value = maxTokInputText,
                        onValueChange = { maxTokInputText = it },
                        placeholder = if (zh) "例如 8192 或 16384" else "e.g. 8192 or 16384"
                    )
                }
            },
            confirmButton = {
                SolidBtn(tr("save")) {
                    val nextCtx = parseCtxTokens(ctxInputText) ?: 0
                    val nextMaxTok = parseCtxTokens(maxTokInputText) ?: 0
                    val modelMax = st.knownModelContextWindow()
                    st.saveTokenLimits(nextMaxTok, nextCtx)
                    showContextDialog = false
                    val clamped = nextCtx > 0 && modelMax > 0 && nextCtx > modelMax
                    val effFmt = com.dra.app.harness.ModelCap.capPretty(if (clamped) modelMax else nextCtx)
                    st.showToast(
                        if (zh) {
                            when {
                                nextCtx == 0 -> "上下文窗口已设为自动"
                                clamped -> "已保存，但当前模型真实上限为 $effFmt，运行时已自动封顶"
                                else -> "上下文窗口已设为 $effFmt"
                            }
                        } else {
                            when {
                                nextCtx == 0 -> "Context window set to Auto"
                                clamped -> "Saved; clamped at runtime to active model limit ($effFmt)"
                                else -> "Context window set to $effFmt"
                            }
                        }
                    )
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showContextDialog = false } }
        )
    }

    if (showAccessDialog) {
        DraAlertDialog(
            onDismissRequest = { showAccessDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "默认执行权限" else "Default execution access", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(com.dra.app.harness.SandboxMode.READ_ONLY, tr("access_read_only"), tr("access_read_only_desc")),
                        Triple(com.dra.app.harness.SandboxMode.WORKSPACE_WRITE, tr("access_workspace"), tr("access_workspace_desc")),
                        Triple(com.dra.app.harness.SandboxMode.FULL_ACCESS, tr("access_full"), tr("access_full_desc"))
                    ).forEach { (mode, title, desc) ->
                        val sel = curSandbox == mode
                        WarmCard(accentBorder = sel, onClick = {
                            if (mode == com.dra.app.harness.SandboxMode.FULL_ACCESS && curSandbox != mode) {
                                showAccessDialog = false
                                showFullRiskConfirm = true
                            } else {
                                st.setSandboxMode(mode)
                                showAccessDialog = false
                            }
                        }) {
                            Txt(value = title, style = T.bodyBold, color = skin.ink)
                            Spacer(Modifier.height(2.dp))
                            Txt(value = desc, style = T.micro, color = skin.sub)
                        }
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("close")) { showAccessDialog = false } }
        )
    }

    if (showFullRiskConfirm) {
        FullAccessRiskDialog(
            onDismiss = { showFullRiskConfirm = false },
            onConfirm = {
                st.setSandboxMode(com.dra.app.harness.SandboxMode.FULL_ACCESS)
                showFullRiskConfirm = false
            }
        )
    }

    if (showExtensionsDialog) {
        DraAlertDialog(
            onDismissRequest = { showExtensionsDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "工具、技能与扩展" else "Tools, Skills & Extensions", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn("${tr("all_tools")} (${com.dra.app.harness.ToolsCatalog.ALL.size})", Modifier.fillMaxWidth()) {
                        showExtensionsDialog = false; st.navigate(Route.ToolList)
                    }
                    OutlineBtn("${tr("skills")} (${st.skills.count { it.enabled }}/${st.skills.size})", Modifier.fillMaxWidth()) {
                        showExtensionsDialog = false; st.navigate(Route.Skills)
                    }
                    OutlineBtn("${tr("mcp_servers")} (${st.mcpServers.count { it.status == "ready" }}/${st.mcpServers.size})", Modifier.fillMaxWidth()) {
                        showExtensionsDialog = false; st.navigate(Route.Mcp)
                    }
                    OutlineBtn(tr("market"), Modifier.fillMaxWidth()) {
                        showExtensionsDialog = false; st.navigate(Route.Market)
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("close")) { showExtensionsDialog = false } }
        )
    }

    if (showTasksHubDialog) {
        DraAlertDialog(
            onDismissRequest = { showTasksHubDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "任务、后台与文件" else "Tasks, Jobs & Files", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(tr("todos"), Modifier.fillMaxWidth()) {
                        showTasksHubDialog = false; st.navigate(Route.Tasks)
                    }
                    OutlineBtn(tr("bg_jobs"), Modifier.fillMaxWidth()) {
                        showTasksHubDialog = false; st.navigate(Route.Jobs)
                    }
                    OutlineBtn(tr("agents_wf"), Modifier.fillMaxWidth()) {
                        showTasksHubDialog = false; st.navigate(Route.Agents)
                    }
                    OutlineBtn(tr("changes"), Modifier.fillMaxWidth()) {
                        showTasksHubDialog = false; st.navigate(Route.Files)
                    }
                    OutlineBtn(if (zh) "Git 管理" else "Git Manager", Modifier.fillMaxWidth()) {
                        showTasksHubDialog = false; st.navigate(Route.GitManager(st.currentSessionId))
                    }
                    OutlineBtn(if (zh) "手机操作（虚拟屏）" else "Virtual Screen Control", Modifier.fillMaxWidth()) {
                        showTasksHubDialog = false; st.navigate(Route.PhoneUse)
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("close")) { showTasksHubDialog = false } }
        )
    }

    if (showStyleDialog) {
        DraAlertDialog(
            onDismissRequest = { showStyleDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "回复风格与全局指令" else "Reply Style & Directives", style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val presets = listOf(
                        GlobalKernelSettings.STYLE_MAGAZINE to (if (zh) "极简杂志风" else "Magazine"),
                        GlobalKernelSettings.STYLE_ENGINEERING to (if (zh) "紧凑工程风" else "Engineering"),
                        GlobalKernelSettings.STYLE_REPORT to (if (zh) "清晰报告风" else "Report")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { (key, label) ->
                            val sel = st.replyStylePreset == key
                            Pill(label, if (sel) skin.btn else skin.card2, if (sel) skin.on else skin.sub) {
                                st.updateReplyStylePreset(key)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "行动优先（少废话）" else "Action-first concise", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.conciseActionFirst, onCheckedChange = { st.updateConciseActionFirst(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "默认展开思考过程" else "Expand thinking", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.showThinkingInline, onCheckedChange = { st.toggleThinkingInline() })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Txt(value = if (zh) "并发上限" else "Concurrency", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        listOf(1, 2, 4, 6).forEach { cap ->
                            Pill("$cap", if (st.maxConcurrentTurns == cap) skin.btn else skin.card2, if (st.maxConcurrentTurns == cap) skin.on else skin.sub) {
                                st.setMaxConcurrentTurnsLimit(cap)
                            }
                        }
                    }
                    WarmInput(
                        value = customDirDraft,
                        onValueChange = { customDirDraft = it },
                        placeholder = if (zh) "全局附加指令（跨模型生效）…" else "Global directive across models…",
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                SolidBtn(tr("save")) {
                    st.updateCustomGlobalDirective(customDirDraft)
                    showStyleDialog = false
                    st.showToast(if (zh) "已保存" else "Saved")
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showStyleDialog = false } }
        )
    }

    if (showVoiceAndNotifDialog) {
        val vs = st.voiceState
        DraAlertDialog(
            onDismissRequest = { showVoiceAndNotifDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "字号、语音与通知" else "Text size, Voice & Alerts", style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Txt(value = if (zh) "字号" else "Text size", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        listOf("S", "M", "L").forEach { k ->
                            Pill(k, if (scaleKey == k) skin.btn else skin.card2, if (scaleKey == k) skin.on else skin.sub) { onScaleChange(k) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "消息提示音" else "Notification sound", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.notifSoundEnabled, onCheckedChange = { st.toggleNotifSound() })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "桌面未读角标" else "Launcher badge", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.badgeEnabled, onCheckedChange = { st.toggleBadgeCount() })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "系统实况进度条" else "Live island updates", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.floatingIslandEnabled, onCheckedChange = { st.toggleFloatingIsland() })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "已登录后端后台常驻预热" else "Auto-prewarm signed-in backends", style = T.capBold, color = skin.ink)
                            Txt(value = if (zh) "启动时错峰预热全部已登录官方 CLI；退后台超 15 分钟或低内存时回收" else "Staggers startup pre-warm for signed-in CLIs; reaps after 15m in background", style = T.nano, color = skin.sub)
                        }
                        DraSoftSwitch(checked = st.backgroundPrewarmEnabled, onCheckedChange = { st.setBackgroundPrewarmEnabled(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "会话落盘加密（AES-256-GCM）" else "Encrypt sessions at rest (AES-256-GCM)", style = T.capBold, color = skin.ink)
                            Txt(value = if (zh) "使用 AndroidKeyStore 加密本地 s_*.json 与 .bak；切换时自动无损迁移" else "Encrypts local s_*.json & .bak with AndroidKeyStore; migrates automatically", style = T.nano, color = skin.sub)
                        }
                        DraSoftSwitch(checked = st.sessionEncryptionEnabled, onCheckedChange = { st.setSessionEncryptionEnabled(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "允许局域网 HTTP 模型" else "Allow LAN HTTP models", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.allowLanCleartextModels, onCheckedChange = { st.setAllowLanCleartextModelsEnabled(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "同步导出到下载目录" else "Mirror to Downloads", style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        DraSoftSwitch(checked = st.publicMirrorEnabled, onCheckedChange = { st.updatePublicMirrorEnabled(it) })
                    }
                    OutlineBtn(
                        text = if (st.asrModelReady) (if (zh) "离线语音识别已就绪（点此管理）" else "Offline ASR Ready (Manage)")
                        else (if (zh) "离线语音识别 (SenseVoice ~226MB)" else "Offline ASR (SenseVoice ~226MB)"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        st.refreshOfflineAsrState()
                        st.showAsrDownloadDialog = true
                    }
                    OutlineBtn(
                        text = if (vs.ttsModelReady) (if (zh) "离线朗读已就绪（点此管理）" else "Offline TTS Ready (Manage)")
                        else (if (zh) "离线自然朗读 (MeloTTS ~71MB)" else "Offline TTS (MeloTTS ~71MB)"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        st.refreshOfflineAsrState()
                        vs.showTtsDownloadDialog = true
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("close")) { showVoiceAndNotifDialog = false } }
        )
    }

    if (showProxyDialog) {
        DraAlertDialog(
            onDismissRequest = { showProxyDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "网络与代理设置" else "Network & Proxy", style = T.h2, color = skin.ink) },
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
        DraAlertDialog(
            onDismissRequest = { showBudgetDialog = false },
            containerColor = skin.sheetBg,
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
        DraAlertDialog(
            onDismissRequest = { showConnDialog = false },
            containerColor = skin.sheetBg,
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
        DraAlertDialog(
            onDismissRequest = { showConfirmClear = false },
            containerColor = skin.sheetBg,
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
    DraAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.sheetBg,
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
