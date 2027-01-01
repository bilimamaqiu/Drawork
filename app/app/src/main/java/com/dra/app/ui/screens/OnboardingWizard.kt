package com.dra.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.harness.ByokProvider
import com.dra.app.harness.OfficialBackendId
import com.dra.app.harness.PhoneHttp
import com.dra.app.ui.DraRadii
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class OnboardingStep {
    PICK_ENGINE,
    API_KEY,
    OFFICIAL_CLI,
    LOCAL_MODEL
}

/**
 * v3 Porcelain & Obsidian Liquid Glass "Connect AI" wizard:
 * - Zero splash animation, instant entry.
 * - Asymmetric hero card: "配置自己的 API Key" (honest positioning — no fake Drawork model).
 * - 2×2 Bento grid: DeepSeek DSH / OpenAI Codex (new icon) / Antigravity (full name) / Local Model.
 * - Advisory network check for Codex & Antigravity (neutral wording, never locks sign-in).
 */
@Composable
fun OnboardingWizardScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val scope = rememberCoroutineScope()

    var step by remember { mutableStateOf(OnboardingStep.PICK_ENGINE) }
    var selectedBackend by remember { mutableStateOf(OfficialBackendId.DSH) }
    var showProxyDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = step != OnboardingStep.PICK_ENGINE) {
        step = OnboardingStep.PICK_ENGINE
    }

    fun finishToChat() {
        st.setOnboardingSkippedFlag(true)
        st.navigate(Route.Home(0))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step != OnboardingStep.PICK_ENGINE) {
                CircleBtn(
                    icon = Lu.ArrowLeft,
                    contentDescription = if (zh) "返回" else "Back"
                ) { step = OnboardingStep.PICK_ENGINE }
                Spacer(Modifier.width(8.dp))
                Txt(
                    value = when (step) {
                        OnboardingStep.API_KEY -> if (zh) "配置自己的 API Key" else "Configure your API Key"
                        OnboardingStep.OFFICIAL_CLI -> if (zh) selectedBackend.titleZh else selectedBackend.titleEn
                        OnboardingStep.LOCAL_MODEL -> if (zh) "连接本地模型" else "Connect Local Model"
                        else -> ""
                    },
                    style = T.h2,
                    color = skin.ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(36.dp))
            } else {
                Spacer(Modifier.weight(1f))
                val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
                Surface(
                    onClick = { finishToChat() },
                    shape = RoundedCornerShape(DraRadii.pill),
                    color = skin.glass,
                    border = BorderStroke(0.85.dp, rim)
                ) {
                    Txt(
                        value = if (zh) "稍后再说" else "Later",
                        style = T.capBold,
                        color = skin.sub,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                    )
                }
            }
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState != OnboardingStep.PICK_ENGINE
                val dir = if (forward) 1 else -1
                (slideInHorizontally(spring(dampingRatio = 0.84f, stiffness = 380f)) { dir * it / 4 } + fadeIn())
                    .togetherWith(slideOutHorizontally(spring(dampingRatio = 0.84f, stiffness = 380f)) { -dir * it / 5 } + fadeOut())
            },
            modifier = Modifier.weight(1f),
            label = "onboarding_step"
        ) { activeStep ->
            when (activeStep) {
                OnboardingStep.PICK_ENGINE -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = if (zh) "连上你的 AI" else "Connect your AI",
                                    style = T.display,
                                    color = skin.ink
                                )
                                Spacer(Modifier.height(4.dp))
                                Txt(
                                    value = if (zh) "选一种方式即可开始，随时可以在设置里添加或切换。"
                                    else "Choose a connection method to start. Add or switch anytime in Settings.",
                                    style = T.body,
                                    color = skin.sub
                                )
                            }
                            DraworkLanternBot3D(mood = "idle", size = 56.dp, seed = 0)
                        }
                        Spacer(Modifier.height(18.dp))

                        // Asymmetric Hero Card: Own API Key (bare brand.png logo, no fake Drawork model!)
                        DraGlassCard(
                            radius = DraRadii.hero,
                            strong = true,
                            heroGlint = true,
                            onClick = { step = OnboardingStep.API_KEY }
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BackendBrandLogo(id = OfficialBackendId.DRAWORK, size = 42.dp)
                                    Pill(
                                        text = if (zh) "推荐 · 自有密钥" else "Recommended",
                                        bg = skin.foldSoft,
                                        fg = skin.foldInk
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                                Txt(
                                    value = if (zh) "配置自己的 API Key" else "Configure your API Key",
                                    style = T.title.copy(fontSize = 18.sp),
                                    color = skin.ink
                                )
                                Spacer(Modifier.height(4.dp))
                                Txt(
                                    value = if (zh) "填入 DeepSeek、OpenAI、Gemini 或任意兼容接口 Key，本机硬件加密保存。"
                                    else "Use your DeepSeek, OpenAI, Gemini, or compatible key — encrypted on device.",
                                    style = T.cap,
                                    color = skin.sub
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // 2×2 Bento Grid
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            BentoEngineTile(
                                modifier = Modifier.weight(1f),
                                logo = { BackendBrandLogo(id = OfficialBackendId.DSH, size = 36.dp) },
                                badge = if (zh) "账号" else "Account",
                                badgeBg = skin.foldSoft,
                                badgeFg = skin.foldInk,
                                title = "DeepSeek DSH",
                                subtitle = if (zh) "官方账号登录或填 Key" else "Account sign-in or key"
                            ) {
                                selectedBackend = OfficialBackendId.DSH
                                step = OnboardingStep.OFFICIAL_CLI
                            }
                            BentoEngineTile(
                                modifier = Modifier.weight(1f),
                                logo = { BackendBrandLogo(id = OfficialBackendId.CODEX, size = 36.dp) },
                                badge = if (zh) "网络检测" else "Net check",
                                badgeBg = skin.glassInset,
                                badgeFg = skin.ink2,
                                title = "OpenAI Codex",
                                subtitle = if (zh) "登录官方账号，自动同步可用模型" else "Official sign-in, syncs models"
                            ) {
                                selectedBackend = OfficialBackendId.CODEX
                                st.runOverseasNetworkProbe(OfficialBackendId.CODEX)
                                step = OnboardingStep.OFFICIAL_CLI
                            }
                        }

                        Spacer(Modifier.height(11.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            BentoEngineTile(
                                modifier = Modifier.weight(1f),
                                logo = { BackendBrandLogo(id = OfficialBackendId.ANTIGRAVITY, size = 36.dp) },
                                badge = if (zh) "网络检测" else "Net check",
                                badgeBg = skin.glassInset,
                                badgeFg = skin.ink2,
                                title = "Antigravity",
                                subtitle = if (zh) "Google 登录，自动折叠变体" else "Google sign-in, variants folded"
                            ) {
                                selectedBackend = OfficialBackendId.ANTIGRAVITY
                                st.runOverseasNetworkProbe(OfficialBackendId.ANTIGRAVITY)
                                step = OnboardingStep.OFFICIAL_CLI
                            }
                            BentoEngineTile(
                                modifier = Modifier.weight(1f),
                                logo = {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (skin.dark) Color.White.copy(alpha = 0.10f) else Color.White),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Lu.Database, contentDescription = null, tint = skin.ink, modifier = Modifier.size(19.dp))
                                    }
                                },
                                badge = if (zh) "免 Key" else "No Key",
                                badgeBg = skin.glassInset,
                                badgeFg = skin.ink2,
                                title = if (zh) "本地模型" else "Local Model",
                                subtitle = if (zh) "探测 Ollama / LM Studio" else "Scan Ollama / LM Studio"
                            ) { step = OnboardingStep.LOCAL_MODEL }
                        }

                        Spacer(Modifier.height(22.dp))
                        Txt(
                            value = if (zh) "Drawork 不提供自有模型\n所有对话直连你配置的接口或官方账号"
                            else "Drawork does not host its own models\nAll requests go straight to your endpoints or accounts",
                            style = T.micro.copy(textAlign = TextAlign.Center, lineHeight = 16.5.sp),
                            color = skin.faint,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }

                OnboardingStep.API_KEY -> {
                    OnboardingApiKeyStep(
                        st = st,
                        zh = zh,
                        onConnected = { finishToChat() }
                    )
                }

                OnboardingStep.OFFICIAL_CLI -> {
                    OnboardingOfficialCliStep(
                        st = st,
                        backendId = selectedBackend,
                        zh = zh,
                        onOpenProxy = { showProxyDialog = true },
                        onProceed = { finishToChat() }
                    )
                }

                OnboardingStep.LOCAL_MODEL -> {
                    OnboardingLocalModelStep(
                        st = st,
                        zh = zh,
                        onConnected = { finishToChat() }
                    )
                }
            }
        }
    }

    if (showProxyDialog) {
        var mode by remember(st.proxyMode) { mutableStateOf(st.proxyMode) }
        var host by remember(st.proxyHost) { mutableStateOf(st.proxyHost) }
        var port by remember(st.proxyPort) { mutableStateOf(st.proxyPort.toString()) }
        DraAlertDialog(
            onDismissRequest = { showProxyDialog = false },
            containerColor = skin.sheetBg,
            shape = RoundedCornerShape(24.dp),
            title = { Txt(value = if (zh) "网络与代理" else "Network & Proxy", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DraGlidingSegmentedBar(
                        options = listOf(
                            "auto" to (if (zh) "自动" else "Auto"),
                            "manual" to (if (zh) "手动" else "Manual"),
                            "direct" to (if (zh) "直连" else "Direct")
                        ),
                        selectedKey = mode,
                        onSelect = { mode = it }
                    )
                    if (mode == "manual") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(2f)) {
                                WarmInput(value = host, onValueChange = { host = it }, placeholder = "127.0.0.1")
                            }
                            Box(Modifier.weight(1f)) {
                                WarmInput(value = port, onValueChange = { port = it }, placeholder = "7890")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "保存并重测" else "Save & Check") {
                    st.updateProxyConfig(mode, host, port.toIntOrNull() ?: 7890)
                    showProxyDialog = false
                    scope.launch {
                        st.runOverseasNetworkProbe(selectedBackend)
                    }
                }
            },
            dismissButton = {
                OutlineBtn(if (zh) "取消" else "Cancel") { showProxyDialog = false }
            }
        )
    }
}

@Composable
private fun BentoEngineTile(
    modifier: Modifier = Modifier,
    logo: @Composable () -> Unit,
    badge: String,
    badgeBg: Color,
    badgeFg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    DraGlassCard(
        modifier = modifier,
        radius = DraRadii.card,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 124.dp)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                logo()
                Pill(text = badge, bg = badgeBg, fg = badgeFg)
            }
            Spacer(Modifier.height(14.dp))
            Column {
                Txt(value = title, style = T.bodyBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Txt(
                    value = subtitle,
                    style = T.micro.copy(lineHeight = 15.sp),
                    color = skin.sub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OnboardingApiKeyStep(
    st: AppState,
    zh: Boolean,
    onConnected: () -> Unit
) {
    val skin = LocalSkin.current
    val scope = rememberCoroutineScope()
    var preset by remember { mutableStateOf("deepseek") }
    var apiKey by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DraGlassCard(radius = DraRadii.hero) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Single-row 4 preset chips matching v3 studio
                DraGlidingSegmentedBar(
                    options = listOf(
                        "deepseek" to "DeepSeek",
                        "openai" to "OpenAI",
                        "gemini" to "Gemini",
                        "custom" to (if (zh) "自定义" else "Custom")
                    ),
                    selectedKey = preset,
                    onSelect = { preset = it; errorMsg = "" }
                )

                if (preset == "custom") {
                    WarmInput(
                        value = customUrl,
                        onValueChange = { customUrl = it; errorMsg = "" },
                        placeholder = "https://your-endpoint.com/v1"
                    )
                    WarmInput(
                        value = customModel,
                        onValueChange = { customModel = it },
                        placeholder = if (zh) "模型名称（留空自动探测）" else "Model ID (optional)"
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(
                        value = if (zh) "API Key（硬件加密仅存本机）" else "API Key (encrypted on device)",
                        style = T.microBold,
                        color = skin.sub
                    )
                    WarmInput(
                        value = apiKey,
                        onValueChange = { apiKey = it; errorMsg = "" },
                        placeholder = if (preset == "gemini") "AIza..." else "sk-...",
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailing = {
                            Txt(
                                value = if (showKey) (if (zh) "隐藏" else "Hide") else (if (zh) "显示" else "Show"),
                                style = T.microBold,
                                color = skin.sub,
                                maxLines = 1,
                                modifier = Modifier.clickable { showKey = !showKey }
                            )
                        }
                    )
                }

                if (errorMsg.isNotBlank()) {
                    Txt(value = errorMsg, style = T.cap, color = skin.bad)
                }

                SolidBtn(
                    text = if (busy) (if (zh) "正在验证…" else "Verifying…")
                    else (if (zh) "验证并开始使用" else "Verify & Start"),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    height = 45.dp
                ) {
                    val cleanKey = apiKey.trim()
                    if (cleanKey.isBlank()) {
                        errorMsg = if (zh) "请输入 API Key" else "Please enter an API key"
                        return@SolidBtn
                    }
                    val (pid, title, url) = when (preset) {
                        "deepseek" -> Triple("deepseek", "DeepSeek", "https://api.deepseek.com/v1")
                        "openai" -> Triple("openai", "OpenAI", "https://api.openai.com/v1")
                        "gemini" -> Triple("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai")
                        else -> Triple("custom", if (zh) "自定义" else "Custom", customUrl.trim())
                    }
                    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
                        errorMsg = if (zh) "接口地址需以 http:// 或 https:// 开头" else "Base URL must start with http:// or https://"
                        return@SolidBtn
                    }
                    busy = true
                    errorMsg = ""
                    scope.launch {
                        val res = st.probeByokProviderModels(url, cleanKey, "openai-completions", "")
                        if (res.isFailure) {
                            busy = false
                            errorMsg = res.exceptionOrNull()?.message ?: (if (zh) "连接失败，请检查地址和密钥" else "Connection failed — verify base URL and API key")
                            return@launch
                        }
                        val probedIds = res.getOrNull().orEmpty().map { it.id }
                        val models = when {
                            customModel.isNotBlank() -> (listOf(customModel.trim()) + probedIds).distinct()
                            probedIds.isNotEmpty() -> probedIds
                            else -> emptyList()
                        }
                        if (models.isEmpty()) {
                            busy = false
                            errorMsg = if (zh) "接口已连通但未返回可用模型，请手动填写模型 ID" else "Connected, but no models were returned — enter a model ID manually"
                            return@launch
                        }
                        val prov = ByokProvider(
                            id = pid,
                            displayName = title,
                            baseUrl = url,
                            apiProtocol = "openai-completions",
                            apiKey = cleanKey,
                            models = models,
                            defaultContextWindow = 128_000
                        )
                        st.app.byok.upsertProvider(prov, keepExistingKeyIfBlank = false)
                        st.byokProviders = st.app.byok.listProviders()
                        st.setSessionBackendAndModel(st.currentSessionId, OfficialBackendId.DRAWORK, "")
                        st.selectByokModel(pid, models.first())
                        busy = false
                        st.showToast(if (zh) "已连接 $title" else "Connected $title")
                        onConnected()
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingOfficialCliStep(
    st: AppState,
    backendId: OfficialBackendId,
    zh: Boolean,
    onOpenProxy: () -> Unit,
    onProceed: () -> Unit
) {
    val skin = LocalSkin.current
    val needsProbe = backendId == OfficialBackendId.CODEX || backendId == OfficialBackendId.ANTIGRAVITY
    var showKeyForm by remember(backendId) { mutableStateOf(false) }
    var apiKey by remember(backendId) { mutableStateOf("") }
    var keyBusy by remember(backendId) { mutableStateOf(false) }
    var keyErr by remember(backendId) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DraGlassCard(radius = DraRadii.card) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BackendBrandLogo(id = backendId, size = 36.dp)
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) backendId.titleZh else backendId.titleEn,
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Txt(
                            value = if (needsProbe) {
                                if (zh) "网络检测仅作提醒，不锁死登录" else "Connectivity check is advisory only — sign-in stays unlocked"
                            } else {
                                if (zh) "登录后自动同步可用模型" else "Models sync automatically after sign-in"
                            },
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                }

                if (needsProbe) {
                    val probeOk = st.overseasProbeOk
                    val tint = when {
                        st.overseasProbeBusy -> skin.sub
                        probeOk == true -> skin.ok
                        else -> skin.warn
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(tint.copy(alpha = 0.12f))
                            .padding(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val headline = when {
                                st.overseasProbeBusy -> if (zh) "正在检测服务连通性…" else "Checking service connectivity…"
                                probeOk == true -> if (zh) "服务连通正常" else "Service reachable"
                                else -> if (zh) "暂未连通对应服务" else "Service not reachable yet"
                            }
                            Txt(value = headline, style = T.capBold, color = tint)
                            val detail = if (zh) st.overseasProbeDetailZh else st.overseasProbeDetailEn
                            if (detail.isNotBlank() && !st.overseasProbeBusy) {
                                Txt(value = detail, style = T.micro, color = skin.ink2)
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                OutlineBtn(
                                    text = if (zh) "重新检测" else "Re-check",
                                    height = 31.dp
                                ) { st.runOverseasNetworkProbe(backendId) }
                                OutlineBtn(
                                    text = if (zh) "网络与代理" else "Network & Proxy",
                                    height = 31.dp
                                ) { onOpenProxy() }
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(skin.ok.copy(alpha = 0.11f))
                            .padding(12.dp)
                    ) {
                        Txt(
                            value = if (zh) "支持账号直接登录，或下方填入 API Key" else "Sign in with your account, or use an API key below",
                            style = T.capBold,
                            color = skin.ok
                        )
                    }
                }

                SolidBtn(
                    text = if (zh) "官方账号登录" else "Sign in with Official Account",
                    modifier = Modifier.fillMaxWidth(),
                    height = 44.dp
                ) {
                    val sid = st.currentSessionId
                    st.setSessionBackendAndModel(sid, backendId, "")
                    st.startHeadlessBackendLogin(backendId, sid, postAuthLinkInChat = true)
                    onProceed()
                }
            }
        }

        Txt(
            value = if (zh) (if (showKeyForm) "收起 API Key 登录" else "改用 API Key 连接")
            else (if (showKeyForm) "Hide API Key form" else "Use an API key instead"),
            style = T.capBold,
            color = skin.sub,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clickable { showKeyForm = !showKeyForm }
                .padding(vertical = 4.dp)
        )

        AnimatedVisibility(visible = showKeyForm) {
            DraGlassCard(radius = DraRadii.card) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val keyLabel = when (backendId) {
                        OfficialBackendId.CODEX -> "OPENAI_API_KEY"
                        OfficialBackendId.DSH -> "DEEPSEEK_API_KEY"
                        else -> "GEMINI_API_KEY"
                    }
                    WarmInput(
                        value = apiKey,
                        onValueChange = { apiKey = it; keyErr = "" },
                        placeholder = keyLabel,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (keyErr.isNotBlank()) Txt(value = keyErr, style = T.micro, color = skin.bad)
                    OutlineBtn(
                        text = if (keyBusy) (if (zh) "正在连接…" else "Connecting…")
                        else (if (zh) "验证 API Key 并进入" else "Verify Key & Enter"),
                        modifier = Modifier.fillMaxWidth(),
                        height = 42.dp
                    ) {
                        if (keyBusy || apiKey.isBlank()) return@OutlineBtn
                        keyBusy = true
                        keyErr = ""
                        val done: (Result<com.dra.app.harness.BackendClientState>) -> Unit = { res ->
                            keyBusy = false
                            res.fold(
                                onSuccess = {
                                    st.setSessionBackendAndModel(st.currentSessionId, backendId, it.selectedModelId)
                                    st.showToast(if (zh) "已连接 ${backendId.titleZh}" else "Connected ${backendId.titleEn}")
                                    onProceed()
                                },
                                onFailure = { keyErr = it.message ?: (if (zh) "认证失败" else "Authentication failed") }
                            )
                        }
                        when (backendId) {
                            OfficialBackendId.CODEX -> st.loginCodexApiKey(apiKey.trim(), done)
                            OfficialBackendId.DSH -> st.connectDshApiKey(apiKey.trim(), done)
                            else -> st.loginAntigravityApiKey(apiKey.trim(), done)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingLocalModelStep(
    st: AppState,
    zh: Boolean,
    onConnected: () -> Unit
) {
    val skin = LocalSkin.current
    val scope = rememberCoroutineScope()
    var ollamaFound by remember { mutableStateOf<Boolean?>(null) }
    var lmStudioFound by remember { mutableStateOf<Boolean?>(null) }
    var endpointUrl by remember { mutableStateOf("http://127.0.0.1:11434/v1") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val ollamaOk = runCatching {
                PhoneHttp.call("http://127.0.0.1:11434/v1/models", connectTimeoutMs = 900, readTimeoutMs = 1200, allowPrivateLan = true, allowLoopbackPort = 11434).code > 0
            }.getOrDefault(false)
            val lmOk = runCatching {
                PhoneHttp.call("http://127.0.0.1:1234/v1/models", connectTimeoutMs = 900, readTimeoutMs = 1200, allowPrivateLan = true, allowLoopbackPort = 1234).code > 0
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                ollamaFound = ollamaOk
                lmStudioFound = lmOk
                if (!ollamaOk && lmOk) endpointUrl = "http://127.0.0.1:1234/v1"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        DraGlassCard(radius = DraRadii.hero) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Txt(
                    value = if (zh) "自动探测本机端口，或填入局域网服务地址。"
                    else "Auto-scans local ports, or enter a LAN server address.",
                    style = T.cap,
                    color = skin.sub
                )
                LocalPortRow(name = "Ollama · :11434", found = ollamaFound, zh = zh) {
                    endpointUrl = "http://127.0.0.1:11434/v1"
                }
                LocalPortRow(name = "LM Studio · :1234", found = lmStudioFound, zh = zh) {
                    endpointUrl = "http://127.0.0.1:1234/v1"
                }
                WarmInput(
                    value = endpointUrl,
                    onValueChange = { endpointUrl = it; errorMsg = "" },
                    placeholder = "http://192.168.1.x:11434/v1"
                )
                if (errorMsg.isNotBlank()) Txt(value = errorMsg, style = T.cap, color = skin.bad)
                SolidBtn(
                    text = if (busy) (if (zh) "正在连接…" else "Connecting…")
                    else (if (zh) "连接并开始" else "Connect & Start"),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    height = 45.dp
                ) {
                    val cleanUrl = endpointUrl.trim()
                    if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
                        errorMsg = if (zh) "地址需以 http:// 或 https:// 开头" else "URL must start with http:// or https://"
                        return@SolidBtn
                    }
                    busy = true
                    errorMsg = ""
                    if (cleanUrl.startsWith("http://", ignoreCase = true) && !st.allowLanCleartextModels) {
                        busy = false
                        errorMsg = if (zh) "明文 HTTP 已默认关闭；请改用 HTTPS 或先在「设置」中显式开启局域网 HTTP 模型开关" else "Cleartext HTTP is off by default; use HTTPS or enable LAN HTTP models explicitly in Settings"
                        return@SolidBtn
                    }
                    scope.launch {
                        val res = st.probeByokProviderModels(cleanUrl, "", "openai-completions", "")
                        val models = res.getOrNull().orEmpty().map { it.id }
                        if (models.isEmpty()) {
                            busy = false
                            errorMsg = res.exceptionOrNull()?.message ?: (if (zh) "未检测到可用模型，请确认服务已启动" else "No models detected — confirm server is running")
                            return@launch
                        }
                        val isLm = cleanUrl.contains(":1234")
                        val pid = if (isLm) "lmstudio" else "ollama"
                        val title = if (isLm) "LM Studio" else "Ollama"
                        val prov = ByokProvider(
                            id = pid,
                            displayName = title,
                            baseUrl = cleanUrl,
                            apiProtocol = "openai-completions",
                            apiKey = "",
                            models = models,
                            defaultContextWindow = 128_000
                        )
                        st.app.byok.upsertProvider(prov, keepExistingKeyIfBlank = false)
                        st.byokProviders = st.app.byok.listProviders()
                        st.setSessionBackendAndModel(st.currentSessionId, OfficialBackendId.DRAWORK, "")
                        st.selectByokModel(pid, models.first())
                        busy = false
                        st.showToast(if (zh) "已连接 $title（${models.size} 个模型）" else "Connected $title (${models.size} models)")
                        onConnected()
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalPortRow(
    name: String,
    found: Boolean?,
    zh: Boolean,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    val tag = when (found) {
        null -> if (zh) "扫描中" else "Scanning"
        true -> if (zh) "已发现" else "Found"
        false -> if (zh) "未检测到" else "Not found"
    }
    val fg = if (found == true) skin.ok else skin.sub
    val bg = if (found == true) skin.ok.copy(alpha = 0.12f) else skin.glassInset
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DraRadii.item))
            .background(skin.glassInset)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Txt(value = name, style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
        Pill(text = tag, bg = bg, fg = fg)
    }
}
