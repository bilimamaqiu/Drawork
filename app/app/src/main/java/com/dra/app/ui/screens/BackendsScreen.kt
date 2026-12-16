package com.dra.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.OfficialBackendId
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*

/**
 * Clean zero-prose brand icon strip exposed directly in Profile (Me) and Backends screen.
 */
@Composable
fun BackendBrandStrip(
    st: AppState,
    sessionId: String = st.currentSessionId,
    onOpenBackend: (OfficialBackendId) -> Unit
) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val activeBackend = st.activeBackendForSession(sessionId)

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
                else -> bState?.installed == true
            }
            val dotColor = when {
                ready -> skin.ok
                installed -> skin.accent
                else -> skin.faint.copy(alpha = 0.45f)
            }
            val shortName = when (bid) {
                OfficialBackendId.DRAWORK -> "Drawork"
                OfficialBackendId.CODEX -> "Codex"
                OfficialBackendId.DSH -> "DSH"
                OfficialBackendId.ANTIGRAVITY -> "agy"
                OfficialBackendId.CLAUDE_CODE -> "Claude"
            }

            Surface(
                onClick = { onOpenBackend(bid) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = if (isDefault) skin.accentSoft else skin.card2,
                border = BorderStroke(
                    width = if (isDefault) 1.4.dp else 0.7.dp,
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
    if (st.backendProgressText.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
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
 * Shared action bottom sheet for any tapped official backend brand icon.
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
    val isFull = st.isFullEdition()

    var apiKeyInput by remember(backendId) { mutableStateOf("") }
    var bridgeUrlInput by remember(backendId, bState.desktopHostUrl) {
        mutableStateOf(bState.desktopHostUrl.ifBlank { "http://192.168.1.100:7391" })
    }
    var bridgeTokenInput by remember(backendId) { mutableStateOf("") }
    var agyCodeInput by remember(backendId) { mutableStateOf("") }
    var showBridgeBox by remember(backendId) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = skin.card,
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
                            bState.packagedBuiltin || backendId == OfficialBackendId.DSH ->
                                if (zh) "${st.localEditionLabel()} · 已内置" else "Built-in"
                            bState.installed -> if (zh) "已安装 · 待登录" else "Installed"
                            else -> if (zh) "未安装" else "Not installed"
                        }
                        Txt(value = tagTxt, style = T.micro, color = if (bState.signedIn) skin.ok else skin.sub)
                    }
                    Pill(
                        text = if (st.activeBackendForSession(sessionId) == backendId) (if (zh) "使用中" else "Active")
                        else (if (zh) "切换" else "Use"),
                        bg = if (st.activeBackendForSession(sessionId) == backendId) skin.ok.copy(0.16f) else skin.btn,
                        fg = if (st.activeBackendForSession(sessionId) == backendId) skin.ok else skin.on
                    ) {
                        st.setSessionBackendAndModel(sessionId, backendId, bState.selectedModelId)
                        st.showToast(if (zh) "当前会话已切至 ${backendId.wireId}" else "Switched to ${backendId.wireId}")
                        if (backendId == OfficialBackendId.DRAWORK || bState.signedIn) onDismiss()
                    }
                }
            }

            if (backendId == OfficialBackendId.DRAWORK) {
                item("drawork_actions") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(
                            text = if (zh) "配置模型 & Key" else "Models & Keys",
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        ) {
                            onDismiss()
                            st.navigate(Route.Models)
                        }
                        OutlineBtn(
                            text = if (zh) "发一条试试" else "New Chat",
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        ) {
                            onDismiss()
                            st.navigate(Route.Home(0))
                        }
                    }
                }
                return@LazyColumn
            }

            // Runtime installation row for Lite edition when binary not yet installed (DSH is built-in!)
            if (!bState.installed && backendId != OfficialBackendId.DSH) {
                item("install_bin") {
                    SolidBtn(
                        text = when (backendId) {
                            OfficialBackendId.CODEX -> if (zh) "下载官方 Codex CLI (musl-arm64)" else "Install Official Codex CLI"
                            OfficialBackendId.ANTIGRAVITY -> if (zh) "下载官方 Antigravity (android_arm64)" else "Install Antigravity (agy)"
                            OfficialBackendId.CLAUDE_CODE -> if (zh) "下载官方 Claude Code (arm64-musl)" else "Install Claude Code CLI"
                            else -> "Install"
                        },
                        modifier = Modifier.fillMaxWidth(),
                        height = 42.dp,
                        enabled = st.backendBusyId == null
                    ) {
                        when (backendId) {
                            OfficialBackendId.CODEX -> st.installCodexBackend()
                            OfficialBackendId.ANTIGRAVITY -> st.installAntigravityBackend()
                            OfficialBackendId.CLAUDE_CODE -> st.installClaudeBackend()
                            else -> Unit
                        }
                    }
                }
            }

            // Official Web / OAuth login
            if (backendId == OfficialBackendId.CODEX || backendId == OfficialBackendId.ANTIGRAVITY) {
                item("oauth_row") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(
                            text = when (backendId) {
                                OfficialBackendId.CODEX -> if (zh) "OpenAI 官方网页设备码登录" else "OpenAI Device-Code Login"
                                OfficialBackendId.ANTIGRAVITY -> if (zh) "Google Antigravity 官方登录" else "Sign in with Google (agy)"
                                else -> "Sign in"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            height = 42.dp,
                            enabled = bState.installed && st.backendBusyId == null
                        ) {
                            if (backendId == OfficialBackendId.CODEX) {
                                st.startCodexDeviceAuth { res ->
                                    res.fold(
                                        onSuccess = { (url, code) ->
                                            if (code == "ALREADY_LOGGED_IN") {
                                                st.showToast(if (zh) "Codex 已登录" else "Codex already signed in")
                                            } else {
                                                clipboard.setText(AnnotatedString(code))
                                                st.showToast(if (zh) "已复制授权码 $code" else "Copied $code")
                                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            }
                                        },
                                        onFailure = { st.showToast(it.message ?: "Codex auth failed") }
                                    )
                                }
                            } else {
                                st.startAntigravityWebLogin { res ->
                                    res.fold(
                                        onSuccess = { url ->
                                            if (url == "ALREADY_SIGNED_IN") {
                                                st.showToast(if (zh) "Antigravity 已登录" else "Already signed in")
                                            } else {
                                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            }
                                        },
                                        onFailure = { st.showToast(it.message ?: "Antigravity auth failed") }
                                    )
                                }
                            }
                        }

                        if (backendId == OfficialBackendId.CODEX && bState.deviceAuthCode.isNotBlank()) {
                            WarmCard(accentBorder = true) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Txt(value = bState.deviceAuthCode, style = T.h3, color = skin.accent, modifier = Modifier.weight(1f))
                                    Pill(if (zh) "复制" else "Copy", skin.accentSoft, skin.accent) {
                                        clipboard.setText(AnnotatedString(bState.deviceAuthCode))
                                        st.showToast(if (zh) "已复制 ${bState.deviceAuthCode}" else "Copied")
                                    }
                                    Pill(if (zh) "刷新状态" else "Check", skin.btn, skin.on) {
                                        st.refreshBackendsProbe()
                                    }
                                }
                            }
                        }

                        if (backendId == OfficialBackendId.ANTIGRAVITY && bState.deviceAuthUrl.isNotBlank()) {
                            OutlinedTextField(
                                value = agyCodeInput,
                                onValueChange = { agyCodeInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Txt(value = if (zh) "粘贴浏览器授权码后完成" else "Paste OAuth Code", style = T.micro, color = skin.sub) }
                            )
                            SolidBtn(text = if (zh) "提交授权码" else "Submit Code", modifier = Modifier.fillMaxWidth(), height = 38.dp) {
                                st.completeAntigravityWebCode(agyCodeInput) { res ->
                                    res.fold(
                                        onSuccess = { st.showToast(if (zh) "Antigravity 登录成功" else "Signed in") },
                                        onFailure = { st.showToast(it.message ?: "Auth error") }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Inline API Key login
            item("apikey_row") {
                val keyLabel = when (backendId) {
                    OfficialBackendId.CODEX -> "OPENAI_API_KEY"
                    OfficialBackendId.DSH -> "DEEPSEEK_API_KEY"
                    OfficialBackendId.ANTIGRAVITY -> "GEMINI_API_KEY"
                    OfficialBackendId.CLAUDE_CODE -> "ANTHROPIC_API_KEY"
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
                                onSuccess = { st.showToast(if (zh) "已连接 · ${it.models.size} 个模型" else "Connected (${it.models.size})") },
                                onFailure = { st.showToast(it.message ?: "Auth failed") }
                            )
                        }
                        when (backendId) {
                            OfficialBackendId.CODEX -> st.loginCodexApiKey(apiKeyInput, onResult)
                            OfficialBackendId.DSH -> st.connectDshApiKey(apiKeyInput, onResult)
                            OfficialBackendId.ANTIGRAVITY -> st.loginAntigravityApiKey(apiKeyInput, onResult)
                            OfficialBackendId.CLAUDE_CODE -> st.loginClaudeApiKey(apiKeyInput, onResult)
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
                                onSuccess = { st.showToast(if (zh) "已连接电脑端 ${backendId.titleEn}" else "PC Bridge connected") },
                                onFailure = { st.showToast(it.message ?: "Bridge failed") }
                            )
                        }
                    }
                }
            }

            // Discovered models selector + Sign out
            if (bState.models.isNotEmpty()) {
                item("models_hdr") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = if (zh) "可用模型（点选立即对话）" else "Models", style = T.microBold, color = skin.sub, modifier = Modifier.weight(1f))
                        if (bState.quotaSummary.isNotBlank()) {
                            Pill(bState.quotaSummary, skin.accentSoft, skin.accent)
                        }
                    }
                }
                items(bState.models.size) { idx ->
                    val bm = bState.models[idx]
                    val sel = st.activeBackendForSession(sessionId) == backendId &&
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
 * Clean Official Multi-Backend Hub (reachable via Route.Backends).
 * Uses shared BackendBrandStrip + BackendActionSheet without verbose text bloat.
 */
@Composable
fun BackendsScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var activeSheetId by remember { mutableStateOf<OfficialBackendId?>(null) }

    LaunchedEffect(Unit) { st.refreshBackendsProbe() }

    val probe = st.backendProbe
    val adb = st.wirelessAdbStatus

    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "多后端官方客户端" else "Official Agent Backends",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = st.localEditionLabel()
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
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "本机执行通道 (${st.localEditionLabel()})" else "Local Execution (${st.localEditionLabel()})",
                                style = T.capBold,
                                color = skin.ink
                            )
                            val stLine = if (adb.connected) {
                                if (zh) "无线调试已连接 (${adb.deviceBanner})" else "Wireless ADB Ready (${adb.deviceBanner})"
                            } else if (probe?.shizukuAlive == true && probe.shizukuPerm) {
                                "Shizuku Ready"
                            } else if (st.isFullEdition()) {
                                if (zh) "Full 包内置原生 CLI" else "Full APK native binaries bundled"
                            } else {
                                if (zh) "DSH 内置即用 · 原生 CLI 可配无线调试或连电脑桥" else "DSH built-in · Wireless ADB / PC Bridge optional"
                            }
                            Txt(value = stLine, style = T.micro, color = if (adb.connected || st.isFullEdition()) skin.ok else skin.sub)
                        }
                        Pill(
                            text = if (zh) "探测环境" else "Probe",
                            bg = skin.btn,
                            fg = skin.on
                        ) {
                            st.probeWirelessAdbLoopback { st.refreshBackendsProbe() }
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
