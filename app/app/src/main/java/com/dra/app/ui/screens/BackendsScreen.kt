package com.dra.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.OfficialBackendId
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*

/**
 * Clean zero-prose authentic 4-brand icon strip exposed directly in Profile (Me) and Backends screen.
 */
@Composable
fun BackendBrandStrip(
    st: AppState,
    sessionId: String = st.currentSessionId,
    onOpenBackend: (OfficialBackendId) -> Unit
) {
    val skin = LocalSkin.current
    val activeBackend = st.activeBackendForSession(sessionId)
    val lxTools = st.linuxStatus.installedTools

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OfficialBackendId.entries.forEach { bid ->
            val bState = st.backendStates[bid]
            val isDefault = bid == activeBackend
            val ready = when (bid) {
                OfficialBackendId.DRAWORK -> st.hasReadyByokProvider()
                else -> bState?.signedIn == true
            }
            val installed = when (bid) {
                OfficialBackendId.DRAWORK -> true
                else -> bState?.installed == true || lxTools[bid.wireId] == true
            }
            val dotColor = when {
                ready -> skin.ok
                else -> skin.faint.copy(alpha = 0.45f)
            }
            val shortName = when (bid) {
                OfficialBackendId.DRAWORK -> "API Key"
                OfficialBackendId.CODEX -> "Codex"
                OfficialBackendId.DSH -> "DSH"
                OfficialBackendId.ANTIGRAVITY -> "Antigravity"
            }

            val statusA11y = when {
                isDefault && ready -> "$shortName, active, ready"
                ready -> "$shortName, ready"
                installed -> "$shortName, installed, sign in required"
                else -> "$shortName, not installed"
            }
            Surface(
                onClick = { onOpenBackend(bid) },
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = statusA11y },
                shape = RoundedCornerShape(14.dp),
                color = if (isDefault) skin.accentSoft else skin.card2,
                border = BorderStroke(
                    width = if (isDefault) 1.5.dp else 0.7.dp,
                    color = if (isDefault) skin.accent else skin.hair
                )
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box {
                        BackendBrandLogo(id = bid, size = 38.dp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(skin.card)
                                .padding(1.5.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                    Txt(
                        value = shortName,
                        style = if (isDefault) T.microBold else T.micro,
                        color = if (isDefault) skin.accent else skin.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    if (st.backendProgressText.isNotBlank() && !st.linuxInstalling) {
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { st.backendProgressFraction.coerceIn(0.05f, 1f) },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp)),
            color = skin.accent,
            trackColor = skin.card2
        )
        Spacer(Modifier.height(4.dp))
        Txt(
            value = st.backendProgressText,
            style = T.micro,
            color = skin.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Shared action bottom sheet for any tapped official backend brand icon:
 * - Instant zero-lag active backend switch
 * - Native Linux PRoot launch & official account sign-in for ALL 3 official backends (Codex / DSH / agy)
 * - Direct API Key + Desktop Official Software Bridge + live model switcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackendActionSheet(
    st: AppState,
    backendId: OfficialBackendId,
    sessionId: String = st.currentSessionId,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val bState = st.backendStates[backendId] ?: st.app.backends.stateOf(backendId)
    val activeNow = st.activeBackendForSession(sessionId) == backendId
    val lx = st.linuxStatus
    val toolInLinux = lx.rootfsInstalled && (lx.installedTools[backendId.wireId] == true)

    var apiKeyInput by remember(backendId) { mutableStateOf("") }
    var bridgeUrlInput by remember(backendId, bState.desktopHostUrl) {
        mutableStateOf(bState.desktopHostUrl.ifBlank { "http://192.168.1.100:7391" })
    }
    var bridgeTokenInput by remember(backendId) { mutableStateOf("") }
    var showBridgeBox by remember(backendId) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = skin.surfaceSolid,
        scrimColor = skin.scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(skin.hair2)
            )
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item("hdr") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BackendBrandLogo(id = backendId, size = 40.dp)
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) backendId.titleZh else backendId.titleEn,
                            style = T.h3,
                            color = skin.ink
                        )
                        val tagTxt = when {
                            backendId == OfficialBackendId.DRAWORK -> st.activeModelDisplayLabel()
                            bState.signedIn -> bState.accountLabel.ifBlank { if (zh) "已登录" else "Signed in" }
                            toolInLinux -> if (zh) "Debian Linux 已就绪 · 待登录" else "Ready in Debian Linux"
                            bState.packagedBuiltin -> if (zh) "Full 离线内置 · 待启用 Linux" else "Full Built-in"
                            lx.rootfsInstalled -> if (zh) "Linux 已装 · 点下方安装并登录" else "Linux ready · Tap to install"
                            else -> if (zh) "按需装 Linux 或直接填 Key" else "Install Linux or enter Key"
                        }
                        Txt(value = tagTxt, style = T.micro, color = if (bState.signedIn) skin.ok else skin.sub)
                    }
                    Pill(
                        text = if (activeNow) (if (zh) "使用中" else "Active")
                        else if (backendId == OfficialBackendId.DRAWORK || bState.signedIn) (if (zh) "切换" else "Use")
                        else (if (zh) "需先登录" else "Sign in first"),
                        bg = if (activeNow) skin.ok.copy(0.16f) else if (backendId == OfficialBackendId.DRAWORK || bState.signedIn) skin.btn else skin.card2,
                        fg = if (activeNow) skin.ok else if (backendId == OfficialBackendId.DRAWORK || bState.signedIn) skin.on else skin.sub
                    ) {
                        if (backendId == OfficialBackendId.DRAWORK || bState.signedIn) {
                            st.setSessionBackendAndModel(sessionId, backendId, bState.selectedModelId)
                            st.showToast(if (zh) "当前会话已切至 ${backendId.titleZh}" else "Switched to ${backendId.titleEn}")
                            onDismiss()
                        } else {
                            st.showToast(if (zh) "请先完成下方账号登录或 API Key 连接" else "Sign in or connect an API key below first")
                        }
                    }
                }
            }

            if (backendId == OfficialBackendId.DRAWORK) {
                item("drawork_actions") {
                    SolidBtn(
                        text = if (zh) "配置自定义模型 & API Key" else "Configure Models & API Keys",
                        modifier = Modifier.fillMaxWidth(),
                        height = 42.dp
                    ) {
                        onDismiss()
                        st.navigate(Route.Models)
                    }
                }
                return@LazyColumn
            }

            // Primary action for ALL 3 official backends: Headless isolated OAuth -> Smart Mini-Browser / System Browser!
            item("linux_launch_row") {
                val abiSupported = lx.abiSupported
                val btnLabel = when {
                    !abiSupported -> if (zh) "当前架构 (${lx.abiUnsupportedReason.ifBlank { "非 arm64" }}) 不支持 Linux 后端" else "Linux backends require arm64-v8a"
                    st.backendBusyId == backendId.wireId -> if (zh) "正在准备运行环境…" else "Preparing runtime…"
                    !lx.rootfsInstalled -> if (zh) {
                        if (lx.hasBundledRootfs) "解压离线环境并登录 ${backendId.titleZh}"
                        else "按需安装运行环境并登录 ${backendId.titleZh}"
                    } else "Prepare Runtime & Sign in ${backendId.titleEn}"
                    !toolInLinux -> if (zh) "自动安装并登录 ${backendId.titleZh}" else "Install & Sign in ${backendId.titleEn}"
                    bState.signedIn -> if (zh) "重新授权 / 切换 ${backendId.titleZh} 账号" else "Re-authorize ${backendId.titleEn}"
                    else -> when (backendId) {
                        OfficialBackendId.DSH -> if (zh) "小窗登录官方 DeepSeek 账号 (DSH)" else "Sign in DeepSeek Account (DSH)"
                        OfficialBackendId.CODEX -> if (zh) "浏览器登录官方 OpenAI 账号 (Codex)" else "Sign in OpenAI Account (Codex)"
                        OfficialBackendId.ANTIGRAVITY -> if (zh) "浏览器登录官方 Google 账号" else "Sign in Google Account"
                        else -> "Sign in"
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SolidBtn(
                        text = btnLabel,
                        modifier = Modifier.fillMaxWidth(),
                        height = 44.dp,
                        enabled = abiSupported && st.backendBusyId == null
                    ) {
                        st.startHeadlessBackendLogin(backendId, sessionId, postAuthLinkInChat = true)
                        onDismiss()
                    }
                    Txt(
                        value = if (!abiSupported) {
                            if (zh) "当前安装包/设备为非 arm64 架构，仅支持 Drawork 原生内核与 BYOK 模型；Linux PRoot 官方后端仅支持 arm64-v8a 真机。"
                            else "Linux PRoot official backends require an arm64-v8a device. Drawork Native Kernel & BYOK remain fully available here."
                        } else if (zh) "在免 Root Debian 用户态环境中按独立配置目录运行官方客户端（不弹终端黑框），自动拉起小窗或系统浏览器登录并同步账号模型。注意：PRoot 为目录分离，不提供内核级沙箱隔离。"
                        else "Runs the official client in a rootless userspace Debian PRoot environment with separated config directories (not kernel-level isolation), opens Mini-Browser or System Browser for sign-in, and syncs account models.",
                        style = T.micro,
                        color = skin.sub
                    )
                }
            }

            // Inline API Key login (works immediately even without installing Linux!)
            item("apikey_row") {
                val keyLabel = when (backendId) {
                    OfficialBackendId.CODEX -> "OPENAI_API_KEY"
                    OfficialBackendId.DSH -> "DEEPSEEK_API_KEY"
                    OfficialBackendId.ANTIGRAVITY -> "GEMINI_API_KEY"
                    else -> "API_KEY"
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Txt(value = keyLabel, style = T.micro, color = skin.sub) }
                    )
                    SolidBtn(text = if (zh) "连接" else "Connect", height = 46.dp, enabled = st.backendBusyId == null) {
                        val onResult: (Result<com.dra.app.harness.BackendClientState>) -> Unit = { res ->
                            res.fold(
                                onSuccess = {
                                    st.setSessionBackendAndModel(sessionId, backendId, it.selectedModelId)
                                    st.showToast(if (zh) "已连接并切换 · ${it.models.size} 个模型" else "Connected (${it.models.size})")
                                },
                                onFailure = { st.showToast(it.message ?: (if (zh) "认证失败" else "Auth failed")) }
                            )
                        }
                        when (backendId) {
                            OfficialBackendId.CODEX -> st.loginCodexApiKey(apiKeyInput, onResult)
                            OfficialBackendId.DSH -> st.connectDshApiKey(apiKeyInput, onResult)
                            OfficialBackendId.ANTIGRAVITY -> st.loginAntigravityApiKey(apiKeyInput, onResult)
                            else -> Unit
                        }
                    }
                }
            }

            // Universal Official Desktop Software Bridge (LAN / HTTP companion)
            item("bridge_row") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(skin.card2)
                        .clickable { showBridgeBox = !showBridgeBox }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt(
                        value = if (zh) "电脑端官方软件桥 (${backendId.titleEn})" else "Desktop Official Bridge",
                        style = T.capBold,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    Txt(
                        value = if (showBridgeBox) (if (zh) "收起" else "Hide") else (if (zh) "连接电脑 →" else "Connect PC →"),
                        style = T.microBold,
                        color = skin.accent
                    )
                }
                if (showBridgeBox) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = bridgeUrlInput,
                        onValueChange = { bridgeUrlInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Txt(value = "URL (e.g. http://192.168.x.x:7391)", style = T.micro, color = skin.sub) }
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = bridgeTokenInput,
                        onValueChange = { bridgeTokenInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Txt(value = "Token (optional)", style = T.micro, color = skin.sub) }
                    )
                    Spacer(Modifier.height(6.dp))
                    SolidBtn(text = if (zh) "直连电脑端官方软件" else "Connect Desktop Software", modifier = Modifier.fillMaxWidth(), height = 38.dp) {
                        st.connectBackendDesktopBridge(backendId, bridgeUrlInput, bridgeTokenInput) { res ->
                            res.fold(
                                onSuccess = {
                                    st.setSessionBackendAndModel(sessionId, backendId, it.selectedModelId)
                                    st.showToast(if (zh) "已连接电脑端 ${backendId.titleEn}" else "PC Bridge connected")
                                },
                                onFailure = { st.showToast(it.message ?: "Bridge failed") }
                            )
                        }
                    }
                }
            }

            // Discovered models selector + Sign out
            if (bState.models.isNotEmpty()) {
                item("models_hdr") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Txt(value = if (zh) "可用模型（点选立即对话）" else "Models", style = T.microBold, color = skin.sub)
                        if (bState.quotaSummary.isNotBlank() || bState.quota5hLeftPct >= 0 || bState.quota7dLeftPct >= 0) {
                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(skin.glassInset).padding(horizontal = 11.dp, vertical = 8.dp)) {
                                QuotaWindowsStrip(state = bState, fallbackLabel = bState.quotaSummary, zh = zh)
                            }
                        }
                    }
                }
                items(bState.models.size) { idx ->
                    val bm = bState.models[idx]
                    val sel = activeNow &&
                        st.activeBackendModelForSession(sessionId).ifBlank { bState.selectedModelId } == bm.id
                    Surface(
                        onClick = {
                            st.setSessionBackendAndModel(sessionId, backendId, bm.id)
                            st.showToast(if (zh) "已选 ${backendId.wireId} · ${bm.id}" else "Active: ${bm.id}")
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) skin.ok.copy(0.12f) else skin.card2,
                        border = BorderStroke(0.7.dp, if (sel) skin.ok else skin.hair)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                value = bm.displayName,
                                style = T.capBold,
                                color = if (sel) skin.ok else skin.ink,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Txt(value = bm.id, style = T.micro, color = skin.faint)
                        }
                    }
                }
            }

            if (bState.signedIn) {
                item("signout") {
                    OutlineBtn(
                        text = if (zh) "退出 ${backendId.titleEn} 登录" else "Sign Out",
                        modifier = Modifier.fillMaxWidth(),
                        height = 38.dp
                    ) {
                        st.signOutBackend(backendId)
                    }
                }
            }
        }
    }
}

/**
 * Clean Official Multi-Backend & Built-in Debian Linux Hub (reachable via Route.Backends).
 */
@Composable
fun BackendsScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var activeSheetId by remember { mutableStateOf<OfficialBackendId?>(null) }

    LaunchedEffect(Unit) { st.refreshBackendsProbe(force = false) }

    val lx = st.linuxStatus

    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "多后端与内置 Linux" else "Backends & Linux",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = if (st.isFullEdition()) "Full" else "Lite"
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                WarmCard {
                    BackendBrandStrip(st = st, onOpenBackend = { activeSheetId = it })
                }
            }
            item {
                WarmCard(accentBorder = lx.rootfsInstalled) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "用户态多后端运行环境 (PRoot)" else "Userspace Multi-Backend Runtime (PRoot)",
                                style = T.capBold,
                                color = skin.ink
                            )
                            val stLine = when {
                                !lx.abiSupported -> if (zh) "仅支持 arm64-v8a 设备（当前：${lx.abiUnsupportedReason}）" else "Requires arm64-v8a (${lx.abiUnsupportedReason})"
                                st.linuxInstalling -> st.linuxInstallStatusText
                                lx.rootfsInstalled -> if (zh) "Debian ${lx.debianVersion} 已就绪（用户态目录分离 · 占用 ${lx.diskUsageMb} MB）" else "Debian ${lx.debianVersion} ready (userspace separation · ${lx.diskUsageMb} MB)"
                                lx.hasBundledRootfs -> if (zh) "Full 离线内置就绪，点击启用" else "Full offline bundle ready"
                                else -> if (zh) "Lite 版按需安装（不装也可正常用 Drawork BYOK）" else "Optional on-demand install (BYOK works without Linux)"
                            }
                            Txt(value = stLine, style = T.micro, color = if (lx.rootfsInstalled) skin.ok else if (!lx.abiSupported) skin.warn else skin.sub)
                        }
                        val mirrorLbl = when (st.linuxMirrorMode) {
                            com.dra.app.harness.LinuxContainerEngine.MIRROR_CN -> if (zh) "清华源" else "TUNA"
                            com.dra.app.harness.LinuxContainerEngine.MIRROR_GLOBAL -> if (zh) "官方源" else "Official"
                            else -> if (zh) "自动源" else "Auto"
                        }
                        Pill(mirrorLbl, skin.card2, skin.sub) { st.cycleLinuxMirrorMode() }
                        if (!lx.rootfsInstalled && !st.linuxInstalling && lx.abiSupported) {
                            Pill(
                                text = if (lx.hasBundledRootfs) (if (zh) "离线启用" else "Unpack") else (if (zh) "按需安装" else "Install"),
                                bg = skin.btn,
                                fg = skin.on
                            ) { st.installLinuxContainer() }
                        }
                    }
                    if (lx.componentStatuses.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("rootfs", "node", "dsh", "codex", "agy").forEach { key ->
                                val stVal = lx.componentStatuses[key].orEmpty()
                                val ok = stVal == "ready"
                                Pill(
                                    text = key,
                                    bg = if (ok) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                    fg = if (ok) skin.ok else skin.sub
                                )
                            }
                        }
                    }
                    if (lx.lastError.isNotBlank() && !st.linuxInstalling) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(skin.bad.copy(alpha = 0.08f))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Txt(
                                value = (if (zh) "最近错误：" else "Last error: ") + lx.lastError,
                                style = T.micro,
                                color = skin.bad,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (st.linuxInstalling) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { st.linuxInstallProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp))
                        )
                    } else if (lx.rootfsInstalled) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineBtn(if (zh) "刷新状态" else "Refresh", modifier = Modifier.weight(1f), height = 34.dp) {
                                st.refreshBackendsProbe(force = true)
                            }
                            OutlineBtn(if (zh) "卸载释放空间" else "Uninstall", modifier = Modifier.weight(1f), height = 34.dp, fg = skin.bad) {
                                st.uninstallLinuxContainer()
                            }
                        }
                    }
                }
            }
        }
    }

    activeSheetId?.let { bid ->
        BackendActionSheet(st = st, backendId = bid) { activeSheetId = null }
    }
}

/**
 * Live visual real-time backend login & isolation progress card rendered inline inside Chat (`ThreadScreen`):
 * Shows live 3-step visual rail (Isolated Slot -> Official Auth Link -> Browser Sign-In & Model Sync),
 * live progress bar, official brand logo, copyable device code, 1-tap Mini-Browser / System Browser buttons,
 * and inline PKCE code submission — zero terminal screen, zero BYOK API key nagging.
 */
@Composable
fun InlineBackendAuthCard(
    st: AppState,
    sessionId: String
) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val clipboard = LocalClipboardManager.current

    val activeAuth = st.activeHeadlessAuth?.takeIf {
        st.headlessAuthTargetSessionId.isBlank() || st.headlessAuthTargetSessionId == sessionId
    }
    val busyBackend = listOf(
        OfficialBackendId.CODEX,
        OfficialBackendId.DSH,
        OfficialBackendId.ANTIGRAVITY
    ).firstOrNull { it.wireId == st.backendBusyId }
        ?: st.pendingLinuxBackendLaunch?.takeIf { st.linuxInstalling }
    val targetBackend = activeAuth?.backendId
        ?: busyBackend?.takeIf { st.headlessAuthTargetSessionId == sessionId }
        ?: return

    val bState = st.backendStates[targetBackend] ?: st.app.backends.stateOf(targetBackend)
    val lxReady = st.linuxStatus.rootfsInstalled && (st.linuxStatus.installedTools[targetBackend.wireId] == true)
    val hasUrl = !activeAuth?.authUrl.isNullOrBlank()
    val signedIn = bState.signedIn
    val isPreparing = !hasUrl && !signedIn
    val progFrac = when {
        signedIn -> 1f
        hasUrl -> 0.92f
        st.linuxInstalling -> st.linuxInstallProgress.coerceIn(0.05f, 0.78f)
        else -> st.backendProgressFraction.coerceIn(0.08f, 0.88f)
    }
    val progMsg = when {
        signedIn -> if (zh) "已同步 ${bState.models.size} 个账号模型" else "${bState.models.size} models synced"
        hasUrl -> activeAuth?.statusText.orEmpty()
        st.linuxInstalling -> st.linuxInstallStatusText
        else -> st.backendProgressText
    }
    var pasteCode by remember(targetBackend, activeAuth?.authUrl) { mutableStateOf("") }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = skin.surfaceSolid,
        border = BorderStroke(
            width = 1.1.dp,
            color = if (signedIn) skin.ok.copy(alpha = 0.55f) else skin.hair2
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Card Header: Authentic Brand Logo + Title + Live Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BackendBrandLogo(id = targetBackend, size = 36.dp)
                Column(Modifier.weight(1f)) {
                    Txt(
                        value = if (zh) "${targetBackend.titleZh} · 官方账号登录" else "${targetBackend.titleEn} · Official Sign-In",
                        style = T.bodyBold,
                        color = skin.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Txt(
                        value = "/var/drawork/backends/${targetBackend.wireId}",
                        style = T.mono,
                        color = skin.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val badgeText = when {
                    signedIn -> if (zh) "已登录" else "Signed in"
                    hasUrl -> if (zh) "未登录 · 待授权" else "Not signed in"
                    else -> "${(progFrac * 100).toInt()}%"
                }
                Pill(
                    text = badgeText,
                    bg = if (signedIn) skin.ok.copy(alpha = 0.16f) else if (hasUrl) skin.warn.copy(alpha = 0.14f) else skin.accentSoft,
                    fg = if (signedIn) skin.ok else if (hasUrl) skin.warn else skin.accent
                )
            }

            // Live 3-step visual timeline
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                AuthStepRow(
                    stepNum = "1",
                    label = if (zh) "独立隔离环境与官方客户端就绪" else "Isolated runtime slot & official CLI ready",
                    done = lxReady || hasUrl || signedIn,
                    active = !lxReady && isPreparing
                )
                AuthStepRow(
                    stepNum = "2",
                    label = if (zh) "后台拉起官方授权并捕获登录链接" else "Start background auth & capture login URL",
                    done = hasUrl || signedIn,
                    active = lxReady && isPreparing
                )
                AuthStepRow(
                    stepNum = "3",
                    label = if (zh) "网页完成授权，自动同步账号模型" else "Complete browser sign-in & auto-sync models",
                    done = signedIn,
                    active = hasUrl && !signedIn
                )
            }

            if (isPreparing) {
                LinearProgressIndicator(
                    progress = { progFrac },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                    color = skin.accent,
                    trackColor = skin.card2
                )
                if (progMsg.isNotBlank()) {
                    Txt(
                        value = progMsg,
                        style = T.micro,
                        color = skin.accent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (activeAuth != null && activeAuth.authUrl.isNotBlank() && !signedIn) {
                // Device code copy box (Codex)
                if (activeAuth.deviceCode.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.accentSoft)
                            .clickable {
                                clipboard.setText(AnnotatedString(activeAuth.deviceCode))
                                st.showToast(if (zh) "已复制设备码 ${activeAuth.deviceCode}" else "Copied ${activeAuth.deviceCode}")
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(
                            value = if (zh) "设备授权码：${activeAuth.deviceCode}" else "Device Code: ${activeAuth.deviceCode}",
                            style = T.bodyBold,
                            color = skin.accent,
                            modifier = Modifier.weight(1f)
                        )
                        Txt(value = if (zh) "点此复制" else "Copy", style = T.microBold, color = skin.accent)
                    }
                }

                // Compact clickable official URL summary (U-04: never dump raw 400-char PKCE query strings)
                val compactHostLabel = remember(activeAuth.authUrl) {
                    runCatching {
                        val u = java.net.URI(activeAuth.authUrl)
                        val host = u.host.orEmpty().ifBlank { activeAuth.authUrl.take(36) }
                        val path = u.path.orEmpty().take(28)
                        "$host$path"
                    }.getOrDefault(activeAuth.authUrl.take(48))
                }
                Surface(
                    onClick = {
                        if (activeAuth.preferMiniBrowser) {
                            st.openMiniBrowser(activeAuth.authUrl, "${targetBackend.titleEn} Login")
                        } else {
                            st.openExternalUrl(activeAuth.authUrl)
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = skin.card2,
                    border = BorderStroke(0.7.dp, skin.hair)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Txt(
                            value = compactHostLabel,
                            style = T.mono,
                            color = skin.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Pill(
                            text = if (zh) "复制链接" else "Copy URL",
                            bg = skin.card,
                            fg = skin.ink
                        ) {
                            clipboard.setText(AnnotatedString(activeAuth.authUrl))
                            st.showToast(if (zh) "已复制完整授权链接" else "Copied full auth URL")
                        }
                    }
                }

                // Side-by-side Smart Browser Launch buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeAuth.preferMiniBrowser) {
                        SolidBtn(
                            text = if (zh) "小窗打开登录" else "Mini-Browser",
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        ) { st.openMiniBrowser(activeAuth.authUrl, "${targetBackend.titleEn} Login") }
                        OutlineBtn(
                            text = if (zh) "系统浏览器" else "Browser",
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        ) { st.openExternalUrl(activeAuth.authUrl) }
                    } else {
                        SolidBtn(
                            text = if (zh) "系统浏览器登录" else "Open Browser",
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        ) { st.openExternalUrl(activeAuth.authUrl) }
                        OutlineBtn(
                            text = if (zh) "小窗打开" else "Mini-Browser",
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        ) { st.openMiniBrowser(activeAuth.authUrl, "${targetBackend.titleEn} Login") }
                    }
                }

                // Inline PKCE code paste box (Antigravity)
                if (activeAuth.acceptsPasteCode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = pasteCode,
                            onValueChange = { pasteCode = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = {
                                Txt(
                                    value = if (zh) "粘贴网页返回的授权码 / 回调链接" else "Paste auth code or callback URL",
                                    style = T.micro,
                                    color = skin.sub
                                )
                            }
                        )
                        SolidBtn(
                            text = if (st.headlessAuthSubmitting) "…" else (if (zh) "提交" else "Submit"),
                            height = 46.dp,
                            enabled = !st.headlessAuthSubmitting && pasteCode.isNotBlank()
                        ) { st.submitHeadlessBackendAuthCode(pasteCode) }
                    }
                }

                // Check now + Cancel footer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Pill(
                        text = if (zh) "我已授权 · 刷新同步模型" else "Refresh & Sync Models",
                        bg = skin.card2,
                        fg = skin.ink,
                        border = skin.hair
                    ) { st.recheckHeadlessAuthNow() }
                    Pill(
                        text = if (zh) "取消" else "Cancel",
                        bg = skin.card2,
                        fg = skin.sub
                    ) { st.cancelHeadlessBackendAuth() }
                }
            }
        }
    }
}

@Composable
private fun AuthStepRow(
    stepNum: String,
    label: String,
    done: Boolean,
    active: Boolean
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(
                    when {
                        done -> skin.ok.copy(alpha = 0.18f)
                        active -> skin.accentSoft
                        else -> skin.card2
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(Lu.Check, contentDescription = null, tint = skin.ok, modifier = Modifier.size(11.dp))
            } else {
                Txt(
                    value = stepNum,
                    style = T.microBold,
                    color = if (active) skin.accent else skin.faint
                )
            }
        }
        Txt(
            value = label,
            style = if (active) T.microBold else T.micro,
            color = when {
                done -> skin.ink
                active -> skin.accent
                else -> skin.sub
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Sleek floating Drawork-styled OAuth login status card (NO terminal screen!):
 * - Hidden when the user is already viewing the live InlineBackendAuthCard inside Chat (unless Mini-Browser is open).
 */
@Composable
fun HeadlessBackendAuthOverlay(st: AppState) {
    val auth = st.activeHeadlessAuth
    val busyId = st.backendBusyId
    val busyBackend = if (auth == null && busyId != null && busyId in setOf("codex", "dsh", "agy")) {
        OfficialBackendId.fromWireId(busyId)
    } else null
    if (auth == null && busyBackend == null) return

    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"

    // Immediate opaque feedback while preparing PRoot / fetching the official OAuth URL (never silent blank wait!)
    if (auth == null && busyBackend != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.24f))
                .navigationBarsPadding()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp)
        ) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = skin.surfaceSolid,
                border = BorderStroke(1.dp, skin.hair2),
                shadowElevation = 20.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BackendBrandLogo(id = busyBackend, size = 34.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Txt(
                            value = if (zh) "正在拉起 ${busyBackend.titleZh} 登录…" else "Starting ${busyBackend.titleEn} sign-in…",
                            style = T.capBold,
                            color = skin.ink
                        )
                        Txt(
                            value = st.backendProgressText.ifBlank {
                                if (zh) "正在准备运行环境并获取官方授权链接，请稍候" else "Preparing runtime & fetching official OAuth URL…"
                            },
                            style = T.micro,
                            color = skin.sub,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DraSpinRing(size = 18.dp, color = skin.ink, strokeWidth = 2.dp)
                    Surface(
                        onClick = { st.cancelHeadlessBackendAuth() },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.bad.copy(alpha = 0.10f)
                    ) {
                        Txt(if (zh) "取消" else "Cancel", style = T.nano, color = skin.bad, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
        }
        return
    }
    if (auth == null) return

    val inActiveChat = st.currentRoute is Route.Home || st.currentRoute is Route.Thread
    val miniBrowserVisible = st.miniBrowserOpen && !st.miniBrowserMinimized
    if (inActiveChat && !miniBrowserVisible &&
        (st.headlessAuthTargetSessionId.isBlank() || st.headlessAuthTargetSessionId == st.currentSessionId)
    ) {
        return
    }
    val clipboard = LocalClipboardManager.current
    var pasteCode by remember(auth.backendId, auth.authUrl) { mutableStateOf("") }
    var collapsedPill by remember(auth.backendId, auth.authUrl) { mutableStateOf(miniBrowserVisible) }
    LaunchedEffect(miniBrowserVisible) {
        if (miniBrowserVisible) collapsedPill = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (!collapsedPill) Color.Black.copy(alpha = 0.28f) else Color.Transparent)
            .navigationBarsPadding()
            .statusBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        if (collapsedPill) {
            Surface(
                onClick = { collapsedPill = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 44.dp),
                shape = RoundedCornerShape(99.dp),
                color = skin.surfaceSolid,
                border = BorderStroke(1.dp, skin.hair2),
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DraSpinRing(size = 12.dp, color = skin.ink, strokeWidth = 1.6.dp)
                    Txt(
                        value = if (zh) "${auth.backendId.titleZh} 登录中" else "${auth.backendId.titleEn} Login",
                        style = T.microBold,
                        color = skin.ink
                    )
                }
            }
            return
        }
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (miniBrowserVisible) 6.dp else 12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = skin.surfaceSolid,
            border = BorderStroke(1.dp, skin.hair2),
            shadowElevation = 22.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BackendBrandLogo(id = auth.backendId, size = 34.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Txt(
                            value = if (zh) "登录 ${auth.backendId.titleZh}" else "Sign in to ${auth.backendId.titleEn}",
                            style = T.capBold,
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Txt(
                            value = auth.statusText.ifBlank {
                                if (zh) "完成网页授权后自动同步账号模型" else "Models sync automatically after sign-in"
                            },
                            style = T.nano.copy(fontWeight = FontWeight.Normal),
                            color = skin.sub,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        onClick = { collapsedPill = true },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.glassInset
                    ) {
                        Txt(if (zh) "收起" else "Hide", style = T.nano, color = skin.sub, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                    Surface(
                        onClick = { st.cancelHeadlessBackendAuth() },
                        shape = RoundedCornerShape(99.dp),
                        color = skin.bad.copy(alpha = 0.10f)
                    ) {
                        Txt(if (zh) "取消" else "Cancel", style = T.nano, color = skin.bad, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }

                if (auth.deviceCode.isNotBlank()) {
                    Surface(
                        onClick = {
                            clipboard.setText(AnnotatedString(auth.deviceCode))
                            st.showToast(if (zh) "已复制设备码 ${auth.deviceCode}" else "Copied ${auth.deviceCode}")
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = skin.glassInset,
                        border = BorderStroke(0.75.dp, skin.hair),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                value = if (zh) "设备码：${auth.deviceCode}" else "Device Code: ${auth.deviceCode}",
                                style = T.bodyBold.copy(fontFeatureSettings = "tnum"),
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                            Txt(value = if (zh) "复制" else "Copy", style = T.microBold, color = skin.sub)
                        }
                    }
                }

                // Primary + secondary action row (clean, balanced, zero clutter!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val openPrimary: () -> Unit = {
                        if (auth.preferMiniBrowser) st.openMiniBrowser(auth.authUrl, "${auth.backendId.titleEn} Login")
                        else st.openExternalUrl(auth.authUrl)
                    }
                    Surface(
                        onClick = openPrimary,
                        modifier = Modifier.weight(1.3f).height(42.dp),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.btn
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(
                                value = if (auth.preferMiniBrowser) (if (zh) "小窗打开登录" else "Open Mini-Browser") else (if (zh) "在浏览器打开登录" else "Open Browser"),
                                style = T.microBold,
                                color = skin.on
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            if (auth.preferMiniBrowser) st.openExternalUrl(auth.authUrl)
                            else st.openMiniBrowser(auth.authUrl, "${auth.backendId.titleEn} Login")
                        },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.glassInset,
                        border = BorderStroke(0.75.dp, skin.hair)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(
                                value = if (auth.preferMiniBrowser) (if (zh) "系统浏览器" else "Browser") else (if (zh) "内置小窗" else "Mini-Browser"),
                                style = T.microBold,
                                color = skin.ink
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = {
                            clipboard.setText(AnnotatedString(auth.authUrl))
                            st.showToast(if (zh) "已复制登录链接" else "Login URL copied")
                        },
                        modifier = Modifier.weight(1f).height(34.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = skin.glassInset
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(if (zh) "复制登录链接" else "Copy URL", style = T.nano, color = skin.sub)
                        }
                    }
                    Surface(
                        onClick = { st.recheckHeadlessAuthNow() },
                        modifier = Modifier.weight(1f).height(34.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = skin.ok.copy(alpha = 0.14f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(if (zh) "我已完成，刷新状态" else "Check Status", style = T.nano, color = skin.ok)
                        }
                    }
                }

                if (auth.acceptsPasteCode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = pasteCode,
                            onValueChange = { pasteCode = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            label = {
                                Txt(
                                    value = if (zh) "粘贴授权码或回调链接" else "Paste auth code or callback URL",
                                    style = T.nano,
                                    color = skin.sub
                                )
                            }
                        )
                        Surface(
                            onClick = {
                                if (!st.headlessAuthSubmitting && pasteCode.isNotBlank()) {
                                    st.submitHeadlessBackendAuthCode(pasteCode)
                                }
                            },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = if (!st.headlessAuthSubmitting && pasteCode.isNotBlank()) skin.btn else skin.glassInset
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Txt(
                                    value = if (st.headlessAuthSubmitting) "…" else (if (zh) "提交" else "Submit"),
                                    style = T.microBold,
                                    color = if (!st.headlessAuthSubmitting && pasteCode.isNotBlank()) skin.on else skin.faint
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
