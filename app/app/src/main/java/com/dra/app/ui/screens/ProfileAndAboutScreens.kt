package com.dra.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.AccessTier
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
    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) st.updateUserAvatar(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
    ) {
        TopBar(
            title = tr("tab_settings"),
            leftIcon = Lu.Menu,
            onLeft = { st.drawerOpen = true },
            rightBadge = "v$localVer"
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                val hasByok = st.hasReadyByokProvider()
                val provCount = st.byokProviders.size
                val modelCount = st.byokProviders.sumOf { it.models.size }
                WarmCard(accentBorder = hasByok, onClick = { st.navigate(Route.Models) }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(modifier = Modifier.clickable { pickAvatar.launch("image/*") }) {
                            AgentAvatarView(
                                mode = st.effectiveAvatarMode,
                                customBitmap = st.avatarBitmap,
                                size = 56.dp
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(
                                    value = "Drawork",
                                    style = T.h3,
                                    color = skin.ink
                                )
                                Pill(
                                    text = "On-Device Agent · Apache-2.0",
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Txt(
                                value = if (hasByok) {
                                    if (zh) "当前模型：${st.activeModelDisplayLabel()}（$provCount 家 / $modelCount 模型）"
                                    else "Active: ${st.activeModelDisplayLabel()} ($provCount providers)"
                                } else {
                                    if (zh) "点击配置或 JSON 导入你的个人 API Key" else "Tap to import your personal API key"
                                },
                                style = T.micro,
                                color = if (hasByok) skin.sub else skin.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
                    }
                }
            }

            item {
                val hasByok = st.hasReadyByokProvider()
                val modelCount = st.byokProviders.sumOf { it.models.size }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Models) }
                        ) {
                            SoftIconBadge(
                                Lu.Brain,
                                tint = if (hasByok) skin.ok else skin.accent,
                                bg = if (hasByok) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                            )
                            Spacer(Modifier.height(10.dp))
                            Txt(value = if (zh) "模型与 API" else "Models & API", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = if (hasByok) (if (zh) "$modelCount 个自备模型" else "$modelCount BYOK models") else (if (zh) "点击导入 Key" else "Add API Key"),
                                style = T.micro,
                                color = if (hasByok) skin.ok else skin.sub,
                                maxLines = 1
                            )
                        }
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Workspaces) }
                        ) {
                            SoftIconBadge(Lu.FolderOpen, tint = skin.accent, bg = skin.accentSoft)
                            Spacer(Modifier.height(10.dp))
                            Txt(value = if (zh) "工作区目录" else "Workspaces", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = st.activeWorkspace.name,
                                style = T.micro,
                                color = skin.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Tier) }
                        ) {
                            val permReady = st.devicePerms.grantedCount == st.devicePerms.totalCount
                            SoftIconBadge(
                                Lu.ShieldCheck,
                                tint = if (permReady) skin.ok else skin.accent,
                                bg = if (permReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                            )
                            Spacer(Modifier.height(10.dp))
                            Txt(value = tr("perm_tier"), style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = "${st.devicePerms.grantedCount}/${st.devicePerms.totalCount} · " +
                                    if (st.tier == AccessTier.FREE) (if (zh) "全权" else "Auto") else (if (zh) "守护" else "Guard"),
                                style = T.micro,
                                color = if (permReady) skin.ok else skin.sub,
                                maxLines = 1
                            )
                        }
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Diag) }
                        ) {
                            SoftIconBadge(Lu.Activity, tint = skin.accent, bg = skin.accentSoft)
                            Spacer(Modifier.height(10.dp))
                            Txt(value = if (zh) "完整环境自检" else "Diagnostics", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = android.os.Build.MODEL.orEmpty().ifBlank { "Android" },
                                style = T.micro,
                                color = skin.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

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

            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Info,
                        title = if (zh) "关于 Drawork" else "About Drawork",
                        subtitle = if (zh) "v$localVer · 端侧 Agent 与本地内核 · arm64 + x86_64" else "v$localVer · On-Device Agent & Kernel",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.About) }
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
                        icon = Lu.Settings,
                        title = tr("settings"),
                        subtitle = if (zh) "内核样式、离线语音、工作区权限、代理与灵动岛" else "Kernel style, offline voice, permissions, proxy & island",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.Settings) }
                }
            }
        }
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
                        AgentAvatarView(
                            mode = "logo",
                            customBitmap = null,
                            size = 64.dp
                        )
                        Txt(value = "Drawork", style = T.h2, color = skin.ink)
                        Pill(text = "v$localVer · Apache-2.0", bg = skin.accentSoft, fg = skin.accent)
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
                        icon = Lu.Brain,
                        title = if (zh) "个人模型与 API 管理" else "BYOK Model Providers",
                        subtitle = if (zh) "支持 OpenAI / Anthropic / DeepSeek / Gemini / Ollama 与多模型并发" else "OpenAI, Anthropic, DeepSeek, Gemini, Ollama & /multi compare",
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
