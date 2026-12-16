package com.dra.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.launch

/**
 * Official Multi-Backend Client Hub:
 * - Zero ban risk: installs & runs official client runtimes (`OpenAI Codex CLI`, `DeepSeek Harness @deepseek-ai/dsh`)
 *   with isolated credentials and official web/device login or API Key auth.
 * - Auto-discovers accessible models + quota for each signed-in account.
 */
@Composable
fun BackendsScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) { st.refreshBackendsProbe() }

    val probe = st.backendProbe
    val codexSt = st.backendStates[OfficialBackendId.CODEX] ?: st.app.backends.stateOf(OfficialBackendId.CODEX)
    val dshSt = st.backendStates[OfficialBackendId.DSH] ?: st.app.backends.stateOf(OfficialBackendId.DSH)

    var codexApiKeyInput by remember { mutableStateOf("") }
    var dshApiKeyInput by remember { mutableStateOf("") }
    var dshHostUrlInput by remember(dshSt.desktopHostUrl) { mutableStateOf(dshSt.desktopHostUrl.ifBlank { "http://127.0.0.1:7391" }) }
    var dshHostTokenInput by remember { mutableStateOf("") }
    var showDshHostBox by remember { mutableStateOf(false) }
    var showCodexKeyBox by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "官方多后端客户端" else "Official Agent Backends",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = if (zh) "零封号直连" else "Official"
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // M0 Hardware / Libc / Sandbox Probe Summary
            item {
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "M0 真机运行环境探测 · 统一 Drawork 沙箱底座" else "M0 Runtime Environment · Unified Drawork Sandbox",
                                style = T.capBold,
                                color = skin.ink
                            )
                            Spacer(Modifier.height(4.dp))
                            val probeLine = if (probe == null) {
                                if (zh) "正在探测真机运行环境…" else "Probing runtime…"
                            } else {
                                "ABI=${probe.abi} · Bionic (No glibc) · Node 26=${if (probe.nodeReady) "OK" else "N/A"} · Shizuku=${if (probe.shizukuAlive && probe.shizukuPerm) "Ready" else "Off"}" +
                                    (if (probe.proxyLabel.isNotBlank()) " · Proxy=${probe.proxyLabel}" else "")
                            }
                            Txt(value = probeLine, style = T.micro, color = skin.sub)
                        }
                        Pill(
                            text = if (zh) "刷新探测" else "Probe",
                            bg = skin.card2,
                            fg = skin.ink
                        ) { st.refreshBackendsProbe() }
                    }
                    if (st.backendProgressText.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Pill(st.backendProgressText, skin.accentSoft, skin.accent)
                    }
                }
            }

            // 1. OpenAI Codex CLI Card
            item {
                WarmCard(accentBorder = codexSt.signedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(value = "OpenAI Codex CLI", style = T.bodyBold, color = skin.ink)
                                Pill(
                                    text = when {
                                        codexSt.signedIn -> (if (zh) "已登录" else "Signed In")
                                        codexSt.installed -> (if (zh) "已安装未登录" else "Installed")
                                        else -> (if (zh) "未安装" else "Not Installed")
                                    },
                                    bg = if (codexSt.signedIn) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                    fg = if (codexSt.signedIn) skin.ok else skin.sub
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Txt(
                                value = if (zh) "运行官方 @openai/codex (musl-arm64 原生静态二进制 · 零反代、零封号风险)。需 Shizuku 就绪。"
                                else "Runs unmodified official @openai/codex static musl arm64 binary via Shizuku. Zero ban risk.",
                                style = T.micro,
                                color = skin.sub
                            )
                            if (codexSt.version.isNotBlank() || codexSt.accountLabel.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Txt(
                                    value = listOf(codexSt.version, codexSt.accountLabel).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = T.micro,
                                    color = skin.accent
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!codexSt.installed) {
                            SolidBtn(
                                text = if (st.backendBusyId == "codex") (if (zh) "安装中…" else "Installing…")
                                else (if (zh) "一键安装官方 Codex" else "Install Official Codex"),
                                enabled = st.backendBusyId == null,
                                modifier = Modifier.weight(1f)
                            ) { st.installCodexBackend() }
                        } else {
                            SolidBtn(
                                text = if (zh) "OpenAI 官方网页授权" else "ChatGPT Device Login",
                                enabled = st.backendBusyId == null,
                                modifier = Modifier.weight(1f)
                            ) {
                                st.startCodexDeviceAuth { res ->
                                    res.fold(
                                        onSuccess = { (url, code) ->
                                            if (code == "ALREADY_LOGGED_IN") {
                                                st.showToast(if (zh) "已检测到官方登录，模型列表已刷新" else "Signed in & models synced")
                                            } else {
                                                clipboard.setText(AnnotatedString(code))
                                                runCatching {
                                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }
                                                st.showToast(if (zh) "已复制授权码 $code，请在浏览器完成登录" else "Copied code $code; complete login in browser")
                                            }
                                        },
                                        onFailure = { e -> st.showToast(e.message ?: "Auth error") }
                                    )
                                }
                            }
                            OutlineBtn(
                                text = if (zh) "Key 登录" else "API Key",
                                modifier = Modifier.weight(0.55f)
                            ) { showCodexKeyBox = !showCodexKeyBox }
                        }
                    }

                    if (codexSt.deviceAuthCode.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(skin.card2)
                                .border(0.8.dp, skin.accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Txt(
                                value = if (zh) "官方设备验证码：${codexSt.deviceAuthCode}" else "Device Code: ${codexSt.deviceAuthCode}",
                                style = T.bodyBold,
                                color = skin.accent
                            )
                            Txt(
                                value = if (zh) "请在浏览器打开 ${codexSt.deviceAuthUrl} 授权后，点击下方检测并自动拉取账号模型："
                                else "Authorize at ${codexSt.deviceAuthUrl} in browser, then tap Check & Sync Models:",
                                style = T.micro,
                                color = skin.sub
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlineBtn(if (zh) "打开授权页" else "Open Auth", Modifier.weight(1f), height = 34.dp) {
                                    clipboard.setText(AnnotatedString(codexSt.deviceAuthCode))
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(codexSt.deviceAuthUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                                SolidBtn(if (zh) "我已授权 · 刷新模型" else "Sync Account Models", Modifier.weight(1f), height = 34.dp) {
                                    st.refreshBackendsProbe()
                                    st.showToast(if (zh) "正在校验登录态并自动拉取可用模型…" else "Checking login & syncing models…")
                                }
                            }
                        }
                    }

                    if (showCodexKeyBox) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = codexApiKeyInput,
                            onValueChange = { codexApiKeyInput = it },
                            label = { Txt(value = "OPENAI_API_KEY (sk-...)", style = T.micro, color = skin.sub) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        SolidBtn(if (zh) "验证并自动拉取账号模型" else "Verify & Fetch Account Models", Modifier.fillMaxWidth(), height = 36.dp) {
                            st.loginCodexApiKey(codexApiKeyInput) { res ->
                                res.fold(
                                    onSuccess = {
                                        codexApiKeyInput = ""
                                        showCodexKeyBox = false
                                        st.showToast(if (zh) "Codex 已接入 (${it.models.size} 个账号模型)" else "Codex ready (${it.models.size} models)")
                                    },
                                    onFailure = { st.showToast(it.message ?: "Key failed") }
                                )
                            }
                        }
                    }

                    if (codexSt.models.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Txt(
                            value = if (zh) "已从账号自动获取 ${codexSt.models.size} 个可用模型（点击设为当前会话使用）："
                            else "${codexSt.models.size} account models discovered:",
                            style = T.microBold,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            codexSt.models.take(8).forEach { m ->
                                val isSel = codexSt.selectedModelId == m.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (isSel) skin.accentSoft else skin.card2)
                                        .clickable {
                                            st.setSessionBackendAndModel(st.currentSessionId, OfficialBackendId.CODEX, m.id)
                                            st.showToast(if (zh) "当前会话已切换到 Codex · ${m.id}" else "Session switched to Codex · ${m.id}")
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Txt(value = m.displayName, style = T.capBold, color = if (isSel) skin.accent else skin.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Txt(value = m.source, style = T.nano, color = skin.faint)
                                }
                            }
                        }
                    }

                    if (codexSt.signedIn) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineBtn(if (zh) "刷新模型列表" else "Refresh Models", Modifier.weight(1f), height = 34.dp) {
                                st.refreshBackendsProbe()
                            }
                            OutlineBtn(if (zh) "退出登录" else "Sign Out", Modifier.weight(0.7f), fg = skin.bad, height = 34.dp) {
                                st.signOutBackend(OfficialBackendId.CODEX)
                            }
                        }
                    }
                }
            }

            // 2. Official DeepSeek Harness (DSH) Card
            item {
                WarmCard(accentBorder = dshSt.signedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(value = "DeepSeek Harness (DSH)", style = T.bodyBold, color = skin.ink)
                                Pill(
                                    text = when {
                                        dshSt.signedIn -> (if (zh) "已连接" else "Connected")
                                        dshSt.installed -> (if (zh) "包已安装" else "SDK Ready")
                                        else -> (if (zh) "待安装" else "Not Installed")
                                    },
                                    bg = if (dshSt.signedIn) skin.ok.copy(alpha = 0.14f) else skin.card2,
                                    fg = if (dshSt.signedIn) skin.ok else skin.sub
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Txt(
                                value = if (zh) "运行官方 @deepseek-ai/dsh-sdk-minimal (内置 Node 26 纯 JS 内核，免 Shizuku 可跑；亦可直连电脑端官方 DSH Host)。"
                                else "Runs official @deepseek-ai/dsh-sdk-minimal inside built-in Node 26 or connects to Official DSH Desktop Host.",
                                style = T.micro,
                                color = skin.sub
                            )
                            if (dshSt.accountLabel.isNotBlank() || dshSt.quotaSummary.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Txt(
                                    value = listOf(dshSt.accountLabel, dshSt.quotaSummary).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = T.micro,
                                    color = skin.accent
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!dshSt.installed) {
                            SolidBtn(
                                text = if (st.backendBusyId == "dsh") (if (zh) "安装中…" else "Installing…")
                                else (if (zh) "安装官方 DSH 核心包" else "Install @deepseek-ai/dsh"),
                                enabled = st.backendBusyId == null,
                                modifier = Modifier.weight(1f)
                            ) { st.installDshBackend() }
                        }
                        OutlineBtn(
                            text = if (zh) "电脑端 DSH Host" else "Desktop Host",
                            modifier = Modifier.weight(0.9f)
                        ) { showDshHostBox = !showDshHostBox }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = dshApiKeyInput,
                        onValueChange = { dshApiKeyInput = it },
                        label = { Txt(value = if (zh) "DeepSeek 官方 Key (DEEPSEEK_API_KEY)" else "DEEPSEEK_API_KEY (sk-...)", style = T.micro, color = skin.sub) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(
                            text = if (zh) "连接并自动拉取 DeepSeek 模型" else "Connect & Fetch Models",
                            enabled = st.backendBusyId == null,
                            modifier = Modifier.weight(1f),
                            height = 36.dp
                        ) {
                            st.connectDshApiKey(dshApiKeyInput) { res ->
                                res.fold(
                                    onSuccess = {
                                        dshApiKeyInput = ""
                                        st.showToast(if (zh) "DSH 已接入，获取到 ${it.models.size} 个模型" else "DSH connected (${it.models.size} models)")
                                    },
                                    onFailure = { st.showToast(it.message ?: "DSH auth failed") }
                                )
                            }
                        }
                        OutlineBtn(if (zh) "官网密钥" else "Platform", modifier = Modifier.weight(0.45f), height = 36.dp) {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.deepseek.com/api_keys")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }

                    if (showDshHostBox) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = dshHostUrlInput,
                            onValueChange = { dshHostUrlInput = it },
                            label = { Txt(value = "DSH Host URL (e.g. http://127.0.0.1:7391)", style = T.micro, color = skin.sub) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = dshHostTokenInput,
                            onValueChange = { dshHostTokenInput = it },
                            label = { Txt(value = "Host Bearer Token (Optional)", style = T.micro, color = skin.sub) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        SolidBtn(if (zh) "绑定官方 DSH Desktop Host" else "Link DSH Host", Modifier.fillMaxWidth(), height = 34.dp) {
                            st.connectDshDesktopHost(dshHostUrlInput, dshHostTokenInput) { res ->
                                res.fold(
                                    onSuccess = {
                                        showDshHostBox = false
                                        st.showToast(if (zh) "已连接桌面官方 DSH Host" else "Connected to DSH Host")
                                    },
                                    onFailure = { st.showToast(it.message ?: "Host failed") }
                                )
                            }
                        }
                    }

                    if (dshSt.models.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Txt(
                            value = if (zh) "账号返回 ${dshSt.models.size} 个可用模型（点击切换当前会话使用 DSH）："
                            else "${dshSt.models.size} DeepSeek models ready:",
                            style = T.microBold,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            dshSt.models.forEach { m ->
                                val isSel = dshSt.selectedModelId == m.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (isSel) skin.accentSoft else skin.card2)
                                        .clickable {
                                            st.setSessionBackendAndModel(st.currentSessionId, OfficialBackendId.DSH, m.id)
                                            st.showToast(if (zh) "当前会话已切换到 DSH · ${m.id}" else "Session switched to DSH · ${m.id}")
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Txt(value = m.displayName, style = T.capBold, color = if (isSel) skin.accent else skin.ink, modifier = Modifier.weight(1f), maxLines = 1)
                                    Txt(value = if (m.supportsReasoning) "R1/Think" else "Chat", style = T.nano, color = skin.faint)
                                }
                            }
                        }
                    }

                    if (dshSt.signedIn) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineBtn(if (zh) "刷新账号模型" else "Refresh Models", Modifier.weight(1f), height = 34.dp) {
                                st.refreshBackendsProbe()
                            }
                            OutlineBtn(if (zh) "断开/登出" else "Sign Out", Modifier.weight(0.7f), fg = skin.bad, height = 34.dp) {
                                st.signOutBackend(OfficialBackendId.DSH)
                            }
                        }
                    }
                }
            }

            // 3. Extensible Official Client Slots (Claude Code & Gemini CLI)
            item {
                WarmCard {
                    Txt(
                        value = if (zh) "后续可扩展官方客户端卡位" else "Extensible Official Client Slots",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(6.dp))
                    listOf(
                        "Claude Code CLI (@anthropic-ai/claude-code)" to (if (zh) "预留卡位 · 将支持 stream-json 与官方账号登录" else "Slot ready · Planned stream-json adapter"),
                        "Gemini CLI (@google/gemini-cli)" to (if (zh) "预留卡位 · 将支持官方 Google OAuth 登录与免费配额" else "Slot ready · Planned Google OAuth adapter")
                    ).forEach { (title, sub) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Txt(value = title, style = T.microBold, color = skin.ink)
                                Txt(value = sub, style = T.micro, color = skin.faint)
                            }
                            Pill(if (zh) "预留" else "Soon", skin.card2, skin.faint)
                        }
                    }
                }
            }
        }
    }
}
