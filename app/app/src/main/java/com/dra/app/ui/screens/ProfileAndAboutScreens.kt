package com.dra.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.AccessTier
import com.dra.app.harness.AppUpdateEngine
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.S
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route

/**
 * 个人中心（Tab 3）：本地头像、自备 API 概览、2×2 快捷矩阵、外观与关于。
 */
@Composable
fun ProfileScreen(
    st: AppState,
    appear: String = S.appear(),
    onAppearChange: ((String) -> Unit)? = null
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val zh = LocalLang.current != "en"
    val localVer = remember { st.localVersionName() }
    var showTerms by remember { mutableStateOf(false) }
    var activeBackendSheet by remember { mutableStateOf<com.dra.app.harness.OfficialBackendId?>(null) }
    var quickPresetId by remember { mutableStateOf<String?>(null) }
    var quickKeyText by remember { mutableStateOf("") }
    var quickBusy by remember { mutableStateOf(false) }

    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) st.updateUserAvatar(uri)
    }

    LaunchedEffect(Unit) { st.refreshBackendsProbe(force = false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
    ) {
        val rightLabel = st.updateResult?.takeIf { it.hasUpdate }?.latestRelease?.tagName?.let {
            if (zh) "新版 $it" else "New $it"
        } ?: "v$localVer · ${if (st.isFullEdition()) "Full" else "Lite"}"

        TopBar(
            title = tr("tab_settings"),
            leftIcon = Lu.Menu,
            onLeft = { st.drawerOpen = true },
            rightBadge = rightLabel,
            onRight = { st.checkForAppUpdates(openDialog = true, manual = true) }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 18.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Direct BYOK Multi-Model & API Key Card (no Settings detour!)
            item {
                val hasByok = st.hasReadyByokProvider()
                val readyProviders = st.byokProviders.filter { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
                val modelCount = readyProviders.sumOf { it.models.size }
                WarmCard(accentBorder = hasByok) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.clickable { pickAvatar.launch("image/*") }) {
                            AgentAvatarView(
                                mode = st.effectiveAvatarMode,
                                customBitmap = st.avatarBitmap,
                                size = 48.dp
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(
                                    value = if (hasByok) st.activeModelDisplayLabel() else (if (zh) "多模型与 API Key" else "Models & API Keys"),
                                    style = T.bodyBold,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Txt(
                                value = if (hasByok) {
                                    if (zh) "${readyProviders.size} 家提供商 · $modelCount 个模型可用" else "${readyProviders.size} providers · $modelCount models"
                                } else {
                                    if (zh) "点下方厂商快配 Key，或导入 JSON" else "Tap a provider below or import JSON"
                                },
                                style = T.micro,
                                color = if (hasByok) skin.ok else skin.sub,
                                maxLines = 1
                            )
                        }
                        Pill(
                            text = if (zh) "全部模型 →" else "All →",
                            bg = skin.btn,
                            fg = skin.on
                        ) { st.navigate(Route.Models) }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Direct inline quick-provider pills (add key / switch model straight from Profile)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "deepseek" to "DeepSeek",
                            "openai" to "OpenAI",
                            "gemini" to "Gemini",
                            "ollama" to "Ollama"
                        ).forEach { (pid, title) ->
                            val ready = st.byokProviders.any { it.id == pid && (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
                            Pill(
                                text = if (ready) title else "+ $title",
                                bg = if (ready) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                fg = if (ready) skin.ok else skin.ink2,
                                border = if (ready) skin.ok.copy(0.3f) else skin.hair
                            ) {
                                quickPresetId = pid
                                quickKeyText = ""
                            }
                        }
                    }

                    // Active BYOK model quick-switch chips directly visible on Profile
                    if (readyProviders.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            readyProviders.flatMap { p -> p.models.take(4).map { m -> p.id to m } }.take(10).forEach { (pid, mid) ->
                                val isSel = st.activeProviderId == pid && st.activeModelId == mid &&
                                    st.activeBackendForSession(st.currentSessionId) == com.dra.app.harness.OfficialBackendId.DRAWORK
                                Pill(
                                    text = mid,
                                    bg = if (isSel) skin.accent else skin.card2,
                                    fg = if (isSel) skin.on else skin.sub,
                                    border = if (isSel) skin.accent else skin.hair
                                ) {
                                    st.setSessionBackendAndModel(st.currentSessionId, com.dra.app.harness.OfficialBackendId.DRAWORK, "")
                                    st.selectByokModel(pid, mid)
                                    st.showToast(if (zh) "已切换模型：$mid" else "Selected: $mid")
                                }
                            }
                        }
                    }
                }
            }

            // 2. Exposed Multi-Backend Brand Matrix + Optional Debian Linux Container + Dual Mirrors
            item {
                val lx = st.linuxStatus
                val isBusy = st.linuxInstalling || st.backendBusyId != null
                val progFrac = if (st.linuxInstalling) st.linuxInstallProgress else st.backendProgressFraction
                val progMsg = if (st.linuxInstalling) st.linuxInstallStatusText else st.backendProgressText
                WarmCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Txt(
                            value = if (zh) "多后端（直连官方）" else "Official Backends",
                            style = T.bodyBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        val mirrorLbl = when (st.linuxMirrorMode) {
                            com.dra.app.harness.LinuxContainerEngine.MIRROR_CN -> if (zh) "清华源" else "TUNA"
                            com.dra.app.harness.LinuxContainerEngine.MIRROR_GLOBAL -> if (zh) "官方源" else "Official"
                            else -> if (zh) "自动源" else "Auto"
                        }
                        Pill(
                            text = mirrorLbl,
                            bg = skin.card2,
                            fg = skin.sub
                        ) { st.cycleLinuxMirrorMode() }
                        val envTag = when {
                            isBusy -> "${(progFrac * 100).toInt()}%"
                            lx.rootfsInstalled -> if (zh) "已隔离就绪" else "Ready"
                            lx.hasBundledRootfs -> if (zh) "待初始化" else "Setup"
                            else -> if (zh) "按需启用" else "Install"
                        }
                        Pill(
                            text = envTag,
                            bg = if (lx.rootfsInstalled) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                            fg = if (lx.rootfsInstalled) skin.ok else skin.accent
                        ) {
                            if (lx.rootfsInstalled) {
                                st.navigate(Route.Backends)
                            } else if (!isBusy) {
                                st.installLinuxContainer()
                            }
                        }
                    }
                    if (isBusy) {
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { progFrac.coerceIn(0.02f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = skin.accent,
                            trackColor = skin.card2
                        )
                        if (progMsg.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Txt(
                                value = progMsg,
                                style = T.micro,
                                color = skin.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    BackendBrandStrip(st = st, onOpenBackend = { activeBackendSheet = it })
                }
            }

            // 3. Compact Workspace & Full Access / Phone-use Quick Row
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WarmCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { st.navigate(Route.Workspaces) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftIconBadge(Lu.FolderOpen, tint = skin.accent, bg = skin.accentSoft)
                            Column(Modifier.weight(1f)) {
                                Txt(value = if (zh) "工作区" else "Workspace", style = T.capBold, color = skin.ink, maxLines = 1)
                                Txt(value = st.activeWorkspace.name, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    WarmCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { st.navigate(Route.Tier) }
                    ) {
                        val isFree = st.tier == AccessTier.FREE
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftIconBadge(
                                Lu.ShieldCheck,
                                tint = if (isFree) skin.ok else skin.accent,
                                bg = if (isFree) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                            )
                            Column(Modifier.weight(1f)) {
                                Txt(value = tr("perm_tier"), style = T.capBold, color = skin.ink, maxLines = 1)
                                Txt(
                                    value = if (isFree) (if (zh) "全权零拦截" else "Full Access") else (if (zh) "守护模式" else "Guarded"),
                                    style = T.micro,
                                    color = if (isFree) skin.ok else skin.sub,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 4. Theme switcher
            item {
                WarmCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (skin.dark) Lu.Moon else Lu.Sun,
                            contentDescription = null,
                            tint = skin.ink,
                            modifier = Modifier.size(16.dp)
                        )
                        Txt(
                            value = if (zh) "界面主题" else "Theme",
                            style = T.bodyBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        listOf("day" to tr("day"), "night" to tr("night"), "auto" to tr("auto")).forEach { (mode, lbl) ->
                            val active = appear == mode
                            Pill(
                                text = lbl,
                                bg = if (active) skin.btn else skin.card2,
                                fg = if (active) skin.on else skin.sub
                            ) {
                                if (onAppearChange != null) onAppearChange(mode)
                                else S.setAppear(ctx, mode)
                            }
                        }
                    }
                }
            }

            // 5. Compact Utility Rows
            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Activity,
                        title = if (zh) "环境自检 & 手机操控双擎" else "Diagnostics & Phone-use",
                        subtitle = "${android.os.Build.MODEL.orEmpty()} · ${st.localEditionLabel()}",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { st.navigate(Route.Diag) }
                    GroupDivider()
                    val upd = st.updateResult
                    GroupedRow(
                        icon = Lu.Download,
                        title = tr("check_update"),
                        subtitle = when {
                            st.updateChecking -> if (zh) "正在连接 GitHub Releases…" else "Checking GitHub…"
                            upd?.hasUpdate == true -> if (zh) "新版 ${upd.latestRelease?.tagName.orEmpty()} (含 Lite / Full 双包)" else "Update ${upd.latestRelease?.tagName.orEmpty()}"
                            else -> if (zh) "v$localVer · ${st.localEditionLabel()} · Lite / Full 双包发布" else "v$localVer · ${st.localEditionLabel()}"
                        },
                        iconTint = if (upd?.hasUpdate == true) skin.ok else skin.accent,
                        iconBg = if (upd?.hasUpdate == true) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            if (upd?.hasUpdate == true) {
                                Pill(
                                    text = upd.latestRelease?.tagName ?: "Update",
                                    bg = skin.ok.copy(alpha = 0.16f),
                                    fg = skin.ok
                                )
                            }
                        }
                    ) { st.checkForAppUpdates(openDialog = true, manual = true) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Settings,
                        title = tr("settings"),
                        subtitle = if (zh) "语音引擎、代理端口、灵动岛与工作区" else "Voice, proxy, dynamic island & workspaces",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.Settings) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Info,
                        title = if (zh) "关于 & 许可协议" else "About & License",
                        subtitle = "Apache-2.0 + NO CLAUDE",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.About) }
                }
            }
        }
    }

    activeBackendSheet?.let { bid ->
        BackendActionSheet(st = st, backendId = bid) { activeBackendSheet = null }
    }

    quickPresetId?.let { pid ->
        val scope = rememberCoroutineScope()
        val (title, url, proto) = when (pid) {
            "deepseek" -> Triple("DeepSeek", "https://api.deepseek.com/v1", "openai-completions")
            "openai" -> Triple("OpenAI", "https://api.openai.com/v1", "openai-completions")
            "gemini" -> Triple("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "openai-completions")
            else -> Triple("Ollama (Local)", "http://127.0.0.1:11434/v1", "openai-completions")
        }
        DraAlertDialog(
            onDismissRequest = { if (!quickBusy) quickPresetId = null },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "快速接入 $title" else "Quick Setup $title", style = T.h3, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(value = url, style = T.micro, color = skin.sub)
                    if (pid != "ollama") {
                        androidx.compose.material3.OutlinedTextField(
                            value = quickKeyText,
                            onValueChange = { quickKeyText = it },
                            singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            label = { Txt(value = "API Key", style = T.micro, color = skin.sub) }
                        )
                    }
                }
            },
            confirmButton = {
                SolidBtn(if (quickBusy) "..." else (if (zh) "拉取并启用" else "Save"), height = 36.dp, enabled = !quickBusy) {
                    val key = quickKeyText.trim()
                    val existing = st.byokProviders.firstOrNull { it.id == pid }
                    if (pid != "ollama" && key.isBlank() && existing?.hasKey != true) {
                        st.showToast(if (zh) "请先输入有效的 API Key" else "Please enter a valid API Key")
                        return@SolidBtn
                    }
                    quickBusy = true
                    scope.launch {
                        try {
                            val probeKey = key.ifBlank { existing?.apiKey.orEmpty() }
                            val targetUrl = existing?.baseUrl?.ifBlank { url } ?: url
                            val targetProto = existing?.apiProtocol?.ifBlank { proto } ?: proto
                            val probeRes = st.probeByokProviderModels(targetUrl, probeKey, targetProto, pid)
                            val probed = probeRes.getOrNull().orEmpty()
                            val modelIds = probed.map { it.id }.ifEmpty { existing?.models.orEmpty() }
                            if (probeRes.isFailure && modelIds.isEmpty()) {
                                val errMsg = probeRes.exceptionOrNull()?.message ?: if (zh) "连接失败" else "Connection failed"
                                st.showToast(if (zh) "验证失败：$errMsg" else "Verification failed: $errMsg")
                                return@launch
                            }
                            if (modelIds.isEmpty()) {
                                st.showToast(if (zh) "未检测到可用模型，请前往「详细编辑」手动添加" else "No models detected — open Full Edit to add manually")
                                return@launch
                            }
                            val prov = com.dra.app.harness.ByokProvider(
                                id = pid,
                                displayName = existing?.displayName?.ifBlank { title } ?: title,
                                baseUrl = targetUrl,
                                apiProtocol = targetProto,
                                apiKey = key,
                                models = modelIds,
                                defaultContextWindow = existing?.defaultContextWindow ?: 128_000,
                                modelConfigs = existing?.modelConfigs ?: emptyMap()
                            )
                            st.app.byok.upsertProvider(prov, keepExistingKeyIfBlank = true)
                            st.byokProviders = st.app.byok.listProviders()
                            st.setSessionBackendAndModel(st.currentSessionId, com.dra.app.harness.OfficialBackendId.DRAWORK, "")
                            st.selectByokModel(pid, modelIds.first())
                            quickPresetId = null
                            st.showToast(if (zh) "$title 已就绪 (${modelIds.size} 模型)" else "$title ready (${modelIds.size})")
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            st.showToast(if (zh) "保存失败：${t.message ?: t.javaClass.simpleName}" else "Save failed: ${t.message ?: t.javaClass.simpleName}")
                        } finally {
                            quickBusy = false
                        }
                    }
                }
            },
            dismissButton = {
                OutlineBtn(if (zh) "详细编辑" else "Full Edit", height = 36.dp) {
                    quickPresetId = null
                    st.navigate(Route.Models)
                }
            }
        )
    }

    if (showTerms) {
        TermsAndPrivacyDialog(zh = zh) { showTerms = false }
    }
}

@Composable
fun AboutScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val localVer = remember { st.localVersionName() }
    var showTerms by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "关于 Drawork" else "About Drawork",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = "v$localVer"
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                WarmCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DraBot3DWebStage(
                            mood = "idle",
                            size = 116.dp,
                            mode = "hero",
                            autoSpin = true,
                            active = !st.showDruleFullStage,
                            onTap = { st.showDruleFullStage = true }
                        )
                        Txt(value = "Drawork", style = T.h2, color = skin.ink)
                        Pill(text = "v$localVer · Apache-2.0 + NO CLAUDE", bg = skin.accentSoft, fg = skin.accent)
                        Txt(
                            value = if (zh) "端侧原生 Android AI 智能体与本地执行内核 —— 支持自备多模型并发对比、CPython 3.13 + Node.js v26 + JGit 工具链、离线语音与无障碍自动化。"
                            else "On-device Android AI Agent & Execution Kernel with multi-model concurrency, CPython 3.13 + Node.js v26 + JGit runtimes, offline voice & Accessibility automation.",
                            style = T.cap,
                            color = skin.sub
                        )
                    }
                }
            }

            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Download,
                        title = tr("check_update"),
                        subtitle = st.updateResult?.let { u ->
                            if (u.hasUpdate) {
                                if (zh) "发现新版 ${u.latestRelease?.tagName.orEmpty()} · 点击下载并查看完整更新日志" else "New ${u.latestRelease?.tagName.orEmpty()} available · View changelog"
                            } else if (u.error.isBlank()) {
                                if (zh) "当前已是最新版本 v$localVer · 点击查看历史发行日志" else "Up to date (v$localVer) · View changelog"
                            } else tr("check_update_desc")
                        } ?: tr("check_update_desc"),
                        iconTint = if (st.updateResult?.hasUpdate == true) skin.ok else skin.accent,
                        iconBg = if (st.updateResult?.hasUpdate == true) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                    ) { st.checkForAppUpdates(openDialog = true, manual = true) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Brain,
                        title = if (zh) "个人模型与 API 管理" else "BYOK Model Providers",
                        subtitle = if (zh) "支持 OpenAI / DeepSeek / Gemini / Ollama 与多模型并发" else "OpenAI, DeepSeek, Gemini, Ollama & /multi compare",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { st.navigate(Route.Models) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Scale,
                        title = tr("terms_privacy"),
                        subtitle = tr("terms_privacy_desc"),
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { showTerms = true }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Activity,
                        title = tr("diagnostics"),
                        subtitle = if (zh) "查看 arm64/x86_64 完整运行时、Python/Node/JGit 自检" else "Hardware & full runtime diagnostics",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.Diag) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.ExternalLink,
                        title = if (zh) "提交问题反馈 (GitHub Issues)" else "Report Issue / Feedback (GitHub)",
                        subtitle = if (zh) "自动预填版本与机型脱敏信息，不含 API Key 或聊天" else "Pre-fills version, ABI & device (zero keys or chats)",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { st.openGitHubFeedbackIssue() }
                }
            }
        }
    }

    if (showTerms) {
        TermsAndPrivacyDialog(zh = zh) { showTerms = false }
    }
}

@Composable
internal fun AppUpdateDialog(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val localVer = remember { st.localVersionName() }
    val res = st.updateResult
    val latest = res?.latestRelease
    val prefAsset = res?.preferredAsset
    val sha = res?.preferredSha256.orEmpty()

    DraAlertDialog(
        onDismissRequest = { st.showUpdateDialog = false },
        containerColor = skin.sheetBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Lu.Download, contentDescription = null, tint = skin.accent, modifier = Modifier.size(18.dp))
                Txt(
                    value = if (zh) "版本检测与更新日志" else "App Updates & Changelog",
                    style = T.h2,
                    color = skin.ink
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Pill(text = if (zh) "当前 v$localVer" else "Installed v$localVer", bg = skin.card2, fg = skin.ink2)
                    if (latest != null) {
                        Pill(
                            text = if (res.hasUpdate) {
                                if (zh) "最新 ${latest.tagName}（可更新）" else "Latest ${latest.tagName}"
                            } else {
                                if (zh) "已是最新 ${latest.tagName}" else "Up to date"
                            },
                            bg = if (res.hasUpdate) skin.ok.copy(alpha = 0.16f) else skin.accentSoft,
                            fg = if (res.hasUpdate) skin.ok else skin.accent
                        )
                    }
                }

                val releasesToShow = (res?.recentReleases ?: emptyList())
                    .ifEmpty { AppUpdateEngine.bundledFallbackReleases() }
                    .take(3)
                if (st.updateChecking) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = skin.accent)
                        Txt(
                            value = if (zh) "正在从 GitHub 获取最新 Release 与日志…" else "Fetching GitHub Releases & changelog…",
                            style = T.cap,
                            color = skin.sub
                        )
                    }
                } else {
                    if (res != null && res.error.isNotBlank()) {
                        QuoteCard {
                            Txt(
                                value = if (zh) "检测失败：${res.error}\n已展示本地内置最近发行日志；可在设置中开启代理或点击下方打开网页。"
                                else "Check failed: ${res.error}\nShowing bundled changelog history; verify proxy or open GitHub Releases.",
                                style = T.cap,
                                color = skin.bad
                            )
                        }
                    }
                    if (res != null && latest != null && res.error.isBlank() && prefAsset != null) {
                        val sizeMb = String.format("%.1f MB", prefAsset.sizeBytes / (1024.0 * 1024.0))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(skin.card2)
                                .padding(10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Txt(
                                    value = if (zh) "适配本机安装包 (${AppUpdateEngine.primaryAbi()})" else "Matched APK (${AppUpdateEngine.primaryAbi()})",
                                    style = T.microBold,
                                    color = skin.accent
                                )
                                Txt(value = "${prefAsset.name} · $sizeMb", style = T.capBold, color = skin.ink)
                                if (sha.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Txt(
                                            value = "SHA-256: ${sha.take(16)}…${sha.takeLast(8)}",
                                            style = T.mono,
                                            color = skin.sub,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Pill(text = if (zh) "复制" else "Copy", bg = skin.card, fg = skin.ink) {
                                            st.copyUpdateChecksum(sha)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Txt(
                        value = if (zh) "发行日志（最近 ${releasesToShow.size} 个版本）" else "Release Notes (Latest ${releasesToShow.size})",
                        style = T.capBold,
                        color = skin.ink
                    )
                    releasesToShow.forEach { rel ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(skin.card2)
                                .padding(10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Txt(value = rel.name.ifBlank { rel.tagName }, style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                                    if (rel.publishedAt.isNotBlank()) {
                                        Txt(value = rel.publishedAt, style = T.micro, color = skin.sub)
                                    }
                                }
                                val cleanBody = AppUpdateEngine.extractLocalizedNotes(rel.body, zh)
                                Txt(
                                    value = cleanBody.ifBlank { if (zh) "无详细变更说明" else "No changelog provided." },
                                    style = T.micro,
                                    color = skin.ink2
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineBtn(if (zh) "重新检测" else "Refresh", height = 36.dp) {
                    st.checkForAppUpdates(openDialog = true, manual = true)
                }
                val dlUrl = if (res?.hasUpdate == true) {
                    prefAsset?.downloadUrl ?: latest?.htmlUrl ?: AppUpdateEngine.RELEASES_WEB_URL
                } else {
                    latest?.htmlUrl ?: AppUpdateEngine.RELEASES_WEB_URL
                }
                SolidBtn(
                    text = if (res?.hasUpdate == true) {
                        if (zh) "下载新版 APK" else "Download APK"
                    } else {
                        if (zh) "打开 Release 页" else "Open Releases"
                    },
                    height = 36.dp
                ) {
                    st.openExternalUrl(dlUrl)
                }
            }
        },
        dismissButton = {
            OutlineBtn(tr("close"), height = 36.dp) { st.showUpdateDialog = false }
        }
    )
}
