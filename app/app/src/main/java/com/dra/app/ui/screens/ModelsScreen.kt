package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.ByokModelConfig
import com.dra.app.harness.ByokProvider
import com.dra.app.harness.ByokStore
import com.dra.app.harness.ModelCap
import com.dra.app.harness.ProbedModel
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*
import com.dra.app.vm.Route
import kotlinx.coroutines.launch

private val PROVIDER_ID_REGEX = Regex("^[a-z][a-z0-9_-]{0,31}$")

private data class ModelRowDraft(
    val id: String,
    val name: String = "",
    val contextWindowText: String = "",
    val maxTokensText: String = "",
    val inputTypes: List<String> = listOf("text", "image"),
    val reasoningOn: Boolean = false,
    val reasoningEfforts: Map<String, String> = emptyMap()
)

private data class ProviderDraft(
    val id: String = "",
    val displayName: String = "",
    val baseUrl: String = "",
    val apiProtocol: String = "openai-completions",
    val apiKey: String = "",
    val hasExistingKey: Boolean = false,
    val maskedKey: String = "",
    val defaultContextWindowText: String = "",
    val models: List<ModelRowDraft> = emptyList(),
    val isNew: Boolean = true
)

private fun effortLevelLabel(level: String, zh: Boolean): String = when (level) {
    "off" -> if (zh) "关闭" else "Off"
    "minimal" -> if (zh) "极低" else "Minimal"
    "low" -> if (zh) "低" else "Low"
    "medium" -> if (zh) "中" else "Medium"
    "high" -> if (zh) "高" else "High"
    "xhigh" -> if (zh) "很高" else "XHigh"
    "max" -> if (zh) "极高" else "Max"
    else -> level
}

private fun protocolDisplayLabel(proto: String): String = when (proto) {
    "openai-responses" -> "OpenAI Responses"
    "anthropic-messages" -> "Messages API"
    else -> "OpenAI Chat Completions"
}

private fun providerToDraft(p: ByokProvider): ProviderDraft {
    val rows = p.models.map { mid ->
        val cfg = p.configFor(mid)
        ModelRowDraft(
            id = mid,
            name = cfg.name,
            contextWindowText = if (cfg.contextWindow != 0) ModelCap.capPretty(cfg.contextWindow) else "",
            maxTokensText = if (cfg.maxTokens != 0) ModelCap.capPretty(cfg.maxTokens) else "",
            inputTypes = cfg.inputTypes.ifEmpty { listOf("text", "image") },
            reasoningOn = cfg.reasoningOn,
            reasoningEfforts = cfg.reasoningEfforts
        )
    }
    return ProviderDraft(
        id = p.id,
        displayName = p.displayName,
        baseUrl = p.baseUrl,
        apiProtocol = p.apiProtocol,
        apiKey = "",
        hasExistingKey = p.hasKey,
        maskedKey = p.maskedKey,
        defaultContextWindowText = if (p.defaultContextWindow > 0 && p.defaultContextWindow != 128_000) {
            ModelCap.capPretty(p.defaultContextWindow)
        } else "",
        models = rows,
        isNew = false
    )
}

/**
 * Personal Model Providers (BYOK) Management Screen — multi-protocol provider editor,
 * model probing, and JSON import/export.
 */
@Composable
fun ModelsScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current

    var draft by remember { mutableStateOf<ProviderDraft?>(null) }
    var showAddModeChooser by remember { mutableStateOf(false) }
    var showPresetPicker by remember { mutableStateOf(false) }
    var showJsonDialog by remember { mutableStateOf(false) }
    var statusErr by remember { mutableStateOf("") }
    var statusOk by remember { mutableStateOf("") }

    // Editor state
    var showKeyPlain by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testOkCount by remember { mutableStateOf<Int?>(null) }
    var testErrDetail by remember { mutableStateOf("") }
    var probedList by remember { mutableStateOf<List<ProbedModel>?>(null) }
    var probeSearch by remember { mutableStateOf("") }
    var probeSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedModelIdx by remember { mutableStateOf<Int?>(null) }
    var manualModelId by remember { mutableStateOf("") }
    var confirmDeleteId by remember { mutableStateOf("") }
    var listQuery by remember { mutableStateOf("") }
    var listFilterTab by remember { mutableStateOf("all") } // "all" | "agy" | "codex" | "dsh" | "byok"

    fun resetEditorTransient() {
        showKeyPlain = false
        testing = false
        testOkCount = null
        testErrDetail = ""
        probedList = null
        probeSearch = ""
        probeSelected = emptySet()
        expandedModelIdx = null
        manualModelId = ""
        confirmDeleteId = ""
        statusErr = ""
        statusOk = ""
    }

    androidx.activity.compose.BackHandler(enabled = draft != null) {
        draft = null
        resetEditorTransient()
    }

    fun startAddCustom() {
        resetEditorTransient()
        showAddModeChooser = false
        showPresetPicker = false
        draft = ProviderDraft(isNew = true)
    }

    fun startAddFromPreset(preset: ByokProvider) {
        resetEditorTransient()
        showAddModeChooser = false
        showPresetPicker = false
        val existing = st.byokProviders.firstOrNull { it.id == preset.id }
        draft = if (existing != null) {
            providerToDraft(existing)
        } else {
            providerToDraft(preset).copy(isNew = true)
        }
    }

    fun startEdit(p: ByokProvider) {
        resetEditorTransient()
        showAddModeChooser = false
        showPresetPicker = false
        draft = providerToDraft(p)
    }

    fun runProbe(openPicker: Boolean) {
        val cur = draft ?: return
        if (cur.baseUrl.trim().isBlank()) {
            statusErr = if (zh) "请先填写 API 地址（以 http:// 或 https:// 开头）" else "Enter API Base URL first"
            return
        }
        testing = true
        testOkCount = null
        testErrDetail = ""
        statusErr = ""
        scope.launch {
            val res = st.probeByokProviderModels(
                baseUrl = cur.baseUrl.trim(),
                apiKey = cur.apiKey.trim(),
                protocol = cur.apiProtocol,
                existingProviderId = if (!cur.isNew) cur.id else ""
            )
            testing = false
            res.onSuccess { list ->
                testOkCount = list.size
                if (openPicker) {
                    if (list.isEmpty()) {
                        statusErr = if (zh) "端点返回 0 个模型，请手动填写模型 ID。" else "Endpoint returned 0 models."
                    } else {
                        probedList = list
                        probeSearch = ""
                        probeSelected = emptySet()
                    }
                }
            }
            res.onFailure { e ->
                testErrDetail = e.message ?: if (zh) "未能连上该端点" else "Connection failed"
            }
        }
    }

    fun saveDraft() {
        val cur = draft ?: return
        val pid = cur.id.trim().lowercase()
        if (!PROVIDER_ID_REGEX.matches(pid)) {
            statusErr = if (zh) "标识须以小写字母开头，仅含小写字母/数字/下划线/短横线（1~32位）" else "Invalid provider ID"
            return
        }
        val base = cur.baseUrl.trim()
        if (!base.startsWith("http://", true) && !base.startsWith("https://", true)) {
            statusErr = if (zh) "API 地址必须以 http:// 或 https:// 开头" else "Base URL must start with http:// or https://"
            return
        }
        val defCtx = if (cur.defaultContextWindowText.trim().isEmpty()) {
            128_000
        } else {
            val parsed = ModelCap.parseCapacity(cur.defaultContextWindowText)
            if (parsed == 0) {
                statusErr = if (zh) "提供商默认上下文窗口格式无效（例如 128K、256K、1M）" else "Invalid default context window"
                return
            }
            parsed
        }

        val outIds = ArrayList<String>()
        val outCfgs = LinkedHashMap<String, ByokModelConfig>()
        val seenLower = HashSet<String>()
        for ((idx, m) in cur.models.withIndex()) {
            val mid = m.id.trim()
            if (mid.isBlank()) {
                statusErr = if (zh) "第 ${idx + 1} 个模型的 ID 不能为空" else "Model #${idx + 1} ID is blank"
                return
            }
            if (!seenLower.add(mid.lowercase())) {
                statusErr = if (zh) "模型 ID 不能重复：$mid" else "Duplicate model ID: $mid"
                return
            }
            val cw = if (m.contextWindowText.trim().isEmpty()) 0 else {
                val v = ModelCap.parseCapacity(m.contextWindowText)
                if (v == 0) {
                    statusErr = if (zh) "$mid 的上下文窗口格式无效（支持数字 + K/M 或 -1 不限制）" else "Invalid context window for $mid"
                    return
                }
                v
            }
            val mt = if (m.maxTokensText.trim().isEmpty()) 0 else {
                val v = ModelCap.parseCapacity(m.maxTokensText)
                if (v == 0) {
                    statusErr = if (zh) "$mid 的最大输出 token 数格式无效（支持数字 + K/M 或 -1 不限制）" else "Invalid max tokens for $mid"
                    return
                }
                v
            }
            val cleanEff = LinkedHashMap<String, String>()
            if (m.reasoningOn) {
                val nonOffKeys = m.reasoningEfforts.keys.filter { it != "off" }
                if (nonOffKeys.isEmpty()) {
                    statusErr = if (zh) "$mid 开启了推理等级，请至少添加一个「关闭」以外的档位" else "$mid needs at least one non-off effort level"
                    return
                }
                for ((ek, ev) in m.reasoningEfforts) {
                    val v = ev.trim()
                    if (ek != "off" && v.isBlank()) {
                        statusErr = if (zh) "$mid 的「${effortLevelLabel(ek, zh)}」档位未填写 API 参数值" else "$mid effort '$ek' requires API value"
                        return
                    }
                    cleanEff[ek] = if (ek == "off") "" else v
                }
            }
            outIds.add(mid)
            outCfgs[mid] = ByokModelConfig(
                id = mid,
                name = m.name.trim(),
                contextWindow = cw,
                maxTokens = mt,
                inputTypes = m.inputTypes.ifEmpty { listOf("text") },
                reasoningOn = m.reasoningOn,
                reasoningEfforts = cleanEff
            )
        }

        val provider = ByokProvider(
            id = pid,
            displayName = cur.displayName.trim().ifBlank { pid },
            baseUrl = ByokStore.normBase(base),
            apiProtocol = cur.apiProtocol,
            apiKey = cur.apiKey.trim(),
            models = outIds,
            defaultContextWindow = defCtx,
            defaultMaxTokens = st.app.byok.listProviders().firstOrNull { it.id == pid }?.defaultMaxTokens?.takeIf { it > 0 } ?: 8192,
            modelConfigs = outCfgs
        )
        st.upsertByokProvider(provider)
        val savedName = provider.displayName
        draft = null
        resetEditorTransient()
        statusOk = if (zh) "已保存 $savedName（${outIds.size} 个模型）" else "Saved $savedName"
        st.showToast(statusOk)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val editing = draft
        TopBar(
            title = when {
                editing != null && editing.isNew -> if (zh) "添加模型提供商" else "Add Model Provider"
                editing != null -> if (zh) "编辑 ${editing.displayName.ifBlank { editing.id }}" else "Edit ${editing.displayName.ifBlank { editing.id }}"
                else -> if (zh) "模型与引擎" else "Models & Engines"
            },
            leftIcon = Lu.ArrowLeft,
            onLeft = {
                if (draft != null) {
                    draft = null
                    resetEditorTransient()
                } else {
                    st.popBack()
                }
            },
            rightIcon = if (draft == null) Lu.RefreshCw else null,
            rightSolid = false,
            onRight = if (draft == null) ({
                st.refreshBackendsProbe(force = true)
                st.showToast(if (zh) "正在同步已连接账号的模型…" else "Syncing connected accounts…")
            }) else null
        )

        if (editing == null) {
            // ── Unified Scheme B Model & Engine List ──────────────────────────
            val q = listQuery.trim().lowercase()
            val activeBackendNow = st.activeBackendForSession(st.currentSessionId)
            val activeExtModelNow = st.activeBackendModelForSession(st.currentSessionId)

            Column(Modifier.weight(1f)) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    WarmInput(
                        value = listQuery,
                        onValueChange = { listQuery = it },
                        placeholder = if (zh) "搜索模型名称或厂商…" else "Search models or providers…"
                    )
                }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    DraGlidingSegmentedBar(
                        options = listOf(
                            "all" to (if (zh) "全部" else "All"),
                            "agy" to "Antigravity",
                            "codex" to "Codex",
                            "dsh" to "DSH",
                            "byok" to "API"
                        ),
                        selectedKey = listFilterTab,
                        onSelect = { listFilterTab = it }
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (statusOk.isNotBlank()) {
                        item("ok_banner") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(com.dra.app.ui.DraRadii.item))
                                    .background(skin.ok.copy(alpha = 0.12f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Txt(value = statusOk, style = T.microBold, color = skin.ok)
                            }
                        }
                    }
                    if (statusErr.isNotBlank()) {
                        item("err_banner") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(com.dra.app.ui.DraRadii.item))
                                    .background(skin.bad.copy(alpha = 0.10f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Txt(value = statusErr, style = T.microBold, color = skin.bad)
                            }
                        }
                    }

                    // Official CLI backends: agy / Codex / DSH (merged variants + dynamic efforts!)
                    val officialOrder = listOf(
                        com.dra.app.harness.OfficialBackendId.ANTIGRAVITY to "agy",
                        com.dra.app.harness.OfficialBackendId.CODEX to "codex",
                        com.dra.app.harness.OfficialBackendId.DSH to "dsh"
                    )
                    officialOrder.forEach { (bid, tabKey) ->
                        if (listFilterTab != "all" && listFilterTab != tabKey) return@forEach
                        val bState = st.backendStates[bid] ?: st.app.backends.stateOf(bid)
                        val matchingModels = bState.models.filter { m ->
                            q.isBlank() || m.displayName.lowercase().contains(q) || m.id.lowercase().contains(q) ||
                                bid.titleZh.lowercase().contains(q) || bid.titleEn.lowercase().contains(q)
                        }
                        if (q.isNotBlank() && matchingModels.isEmpty()) return@forEach
                        item("official_${bid.wireId}") {
                            DraGlassCard(radius = com.dra.app.ui.DraRadii.card) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        BackendBrandLogo(id = bid, size = 32.dp)
                                        Column(Modifier.weight(1f)) {
                                            Txt(value = if (zh) bid.titleZh else bid.titleEn, style = T.capBold, color = skin.ink)
                                            val subLine = when {
                                                bState.signedIn && bid == com.dra.app.harness.OfficialBackendId.ANTIGRAVITY &&
                                                    bState.models.any { it.effortModelIds.isNotEmpty() } ->
                                                    if (zh) "已登录 · 同模型变体已自动归并" else "Signed in · Variants merged"
                                                bState.signedIn ->
                                                    bState.accountLabel.ifBlank { if (zh) "已登录 · ${bState.models.size} 个模型" else "Signed in · ${bState.models.size} models" }
                                                else ->
                                                    if (zh) "官方账号 · 未登录" else "Official account · Not signed in"
                                            }
                                            Txt(value = subLine, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (bState.signedIn) {
                                            DraPulseDot(color = skin.ok, size = 7.dp, active = false)
                                        } else {
                                            Pill(
                                                text = if (zh) "登录" else "Sign in",
                                                bg = skin.glassInset,
                                                fg = skin.ink2
                                            ) {
                                                st.startHeadlessBackendLogin(bid, st.currentSessionId, postAuthLinkInChat = true)
                                                st.navigate(Route.Home(0))
                                            }
                                        }
                                    }

                                    if (bState.signedIn && matchingModels.isNotEmpty()) {
                                        matchingModels.forEach { bm ->
                                            val selected = activeBackendNow == bid &&
                                                activeExtModelNow.ifBlank { bState.selectedModelId } == bm.id
                                            val rowShape = RoundedCornerShape(com.dra.app.ui.DraRadii.item)
                                            Surface(
                                                onClick = {
                                                    st.setSessionBackendAndModel(st.currentSessionId, bid, bm.id)
                                                    st.showToast(if (zh) "已切换：${bm.displayName}" else "Active: ${bm.displayName}")
                                                },
                                                shape = rowShape,
                                                color = if (selected) skin.activeRow else Color.Transparent,
                                                shadowElevation = if (selected) (if (skin.dark) 6.dp else 5.dp) else 0.dp,
                                                modifier = Modifier.fillMaxWidth().pressDetent(targetScale = 0.985f)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            Txt(
                                                                value = bm.displayName,
                                                                style = T.capBold,
                                                                color = skin.ink,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            if (bm.effortModelIds.isNotEmpty()) {
                                                                Pill(
                                                                    text = if (zh) "已折叠 ${bm.effortModelIds.size} 项" else "${bm.effortModelIds.size}→1",
                                                                    bg = skin.foldSoft,
                                                                    fg = skin.foldInk
                                                                )
                                                            }
                                                        }
                                                        val effTags = when {
                                                            bm.supportedEfforts.isNotEmpty() -> bm.supportedEfforts
                                                            bm.supportsReasoning -> listOf("", "low", "medium", "high")
                                                            else -> emptyList()
                                                        }
                                                        if (effTags.isNotEmpty()) {
                                                            val curEffKey = st.effortLevel.trim().lowercase().let { if (it == "off") "" else it }
                                                            val activeEff = if (curEffKey in effTags) curEffKey else effTags.first()
                                                            Spacer(Modifier.height(5.dp))
                                                            Row(
                                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                            ) {
                                                                effTags.forEach { ef ->
                                                                    val efSel = selected && ef == activeEff
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .clip(RoundedCornerShape(com.dra.app.ui.DraRadii.tag))
                                                                            .background(if (efSel) skin.btn else skin.glassInset)
                                                                            .clickable {
                                                                                st.setSessionBackendAndModel(st.currentSessionId, bid, bm.id)
                                                                                st.saveEffort(ef)
                                                                                st.showToast(
                                                                                    if (zh) "${bm.displayName} · 思考强度：${com.dra.app.ui.kit.effortDisplayLabel(ef, zh)}"
                                                                                    else "${bm.displayName} · Effort: ${com.dra.app.ui.kit.effortDisplayLabel(ef, zh)}"
                                                                                )
                                                                            }
                                                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                                                    ) {
                                                                        Txt(
                                                                            value = com.dra.app.ui.kit.effortDisplayLabel(ef, zh),
                                                                            style = if (efSel) T.nano.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else T.nano,
                                                                            color = if (efSel) skin.on else skin.ink2
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        if (st.developerDetailsEnabled) {
                                                            Spacer(Modifier.height(3.dp))
                                                            val devLine = buildString {
                                                                append("id: ").append(bm.id)
                                                                append(" · ctx: ").append(ModelCap.capPretty(bm.contextWindow))
                                                                if (bm.effortModelIds.isNotEmpty()) {
                                                                    append(" · ").append(bm.effortModelIds.entries.joinToString(", ") { "${it.key}→${it.value}" })
                                                                }
                                                            }
                                                            Txt(value = devLine, style = T.nano, color = skin.faint)
                                                        }
                                                    }
                                                    if (selected) {
                                                        DraCheckBadge(checked = true, size = 22.dp)
                                                    } else {
                                                        Txt(value = if (zh) "切换" else "Use", style = T.microBold, color = skin.sub)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // BYOK / Local Providers
                    if (listFilterTab == "all" || listFilterTab == "byok") {
                        if (st.byokProviders.isEmpty() && listFilterTab == "byok") {
                            item("empty_byok") {
                                WarmCard {
                                    Txt(
                                        value = if (zh) "还没添加 API 或本地模型，点下方按钮快速接入。"
                                        else "No API or local providers yet. Tap below to add one.",
                                        style = T.cap,
                                        color = skin.sub
                                    )
                                }
                            }
                        }
                        items(st.byokProviders, key = { "byok_${it.id}" }) { p ->
                            val ready = p.hasKey || p.isLocalNoKey
                            val matchingIds = p.models.filter { mid ->
                                val cfg = p.configFor(mid)
                                q.isBlank() || mid.lowercase().contains(q) || cfg.name.lowercase().contains(q) ||
                                    p.displayName.lowercase().contains(q)
                            }
                            if (q.isNotBlank() && matchingIds.isEmpty()) return@items
                            DraGlassCard(radius = com.dra.app.ui.DraRadii.card) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        BackendBrandLogo(id = com.dra.app.harness.OfficialBackendId.DRAWORK, size = 32.dp)
                                        Column(Modifier.weight(1f)) {
                                            Txt(value = p.displayName, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val pSub = when {
                                                p.isLocalNoKey -> if (zh) "本地免密钥 · ${p.models.size} 个模型" else "Local · ${p.models.size} models"
                                                p.hasKey -> if (zh) "自有密钥 · ${p.models.size} 个模型" else "Own key · ${p.models.size} models"
                                                else -> if (zh) "未填密钥" else "No API key"
                                            }
                                            Txt(value = pSub, style = T.micro, color = skin.sub)
                                        }
                                        Txt(
                                            value = if (zh) "编辑" else "Edit",
                                            style = T.microBold,
                                            color = skin.ink,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { startEdit(p) }
                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                    matchingIds.forEach { mid ->
                                        val cfg = p.configFor(mid)
                                        val dispName = cfg.name.ifBlank { mid }
                                        val selected = activeBackendNow == com.dra.app.harness.OfficialBackendId.DRAWORK &&
                                            st.activeProviderId == p.id && st.activeModelId == mid
                                        val effTags = if (cfg.reasoningOn && cfg.reasoningEfforts.isNotEmpty()) {
                                            ModelCap.BYOK_EFFORT_KEYS.filter { it in cfg.reasoningEfforts.keys }
                                        } else {
                                            listOf("", "low", "medium", "high")
                                        }
                                        val rowShape = RoundedCornerShape(com.dra.app.ui.DraRadii.item)
                                        Surface(
                                            onClick = {
                                                if (ready) {
                                                    st.setSessionBackendAndModel(st.currentSessionId, com.dra.app.harness.OfficialBackendId.DRAWORK, "")
                                                    st.selectByokModel(p.id, mid)
                                                    st.showToast(if (zh) "已切换模型：$dispName" else "Active: $dispName")
                                                } else {
                                                    st.showToast(if (zh) "请先点右上「编辑」填入 API 密钥" else "Tap Edit to add API key first")
                                                }
                                            },
                                            shape = rowShape,
                                            color = if (selected) skin.activeRow else Color.Transparent,
                                            shadowElevation = if (selected) (if (skin.dark) 6.dp else 5.dp) else 0.dp,
                                            modifier = Modifier.fillMaxWidth().pressDetent(targetScale = 0.985f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Txt(value = dispName, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    val curEffKey = st.effortLevel.trim().lowercase().let { if (it == "off") "" else it }
                                                    val activeEff = if (curEffKey in effTags) curEffKey else effTags.firstOrNull().orEmpty()
                                                    Spacer(Modifier.height(5.dp))
                                                    Row(
                                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        effTags.forEach { ef ->
                                                            val efSel = selected && ef == activeEff
                                                            Box(
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(com.dra.app.ui.DraRadii.tag))
                                                                    .background(if (efSel) skin.btn else skin.glassInset)
                                                                    .clickable(enabled = ready) {
                                                                        st.setSessionBackendAndModel(st.currentSessionId, com.dra.app.harness.OfficialBackendId.DRAWORK, "")
                                                                        st.selectByokModel(p.id, mid)
                                                                        st.saveEffort(ef)
                                                                        st.showToast(
                                                                            if (zh) "$dispName · 思考强度：${com.dra.app.ui.kit.effortDisplayLabel(ef, zh)}"
                                                                            else "$dispName · Effort: ${com.dra.app.ui.kit.effortDisplayLabel(ef, zh)}"
                                                                        )
                                                                    }
                                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                                            ) {
                                                                Txt(
                                                                    value = com.dra.app.ui.kit.effortDisplayLabel(ef, zh),
                                                                    style = if (efSel) T.nano.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else T.nano,
                                                                    color = if (efSel) skin.on else skin.ink2
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (st.developerDetailsEnabled) {
                                                        Spacer(Modifier.height(3.dp))
                                                        Txt(
                                                            value = "protocol: ${p.apiProtocol} · ctx: ${ModelCap.capPretty(p.defaultContextWindow)} · ${p.maskedKey.ifBlank { p.baseUrl }}",
                                                            style = T.nano,
                                                            color = skin.faint
                                                        )
                                                    }
                                                }
                                                if (selected) {
                                                    DraCheckBadge(checked = true, size = 22.dp)
                                                } else {
                                                    Txt(value = if (zh) "切换" else "Use", style = T.microBold, color = skin.sub)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SolidBtn(
                        text = if (zh) "+ 添加 API Key 或本地模型" else "+ Add API Key or Local Model",
                        modifier = Modifier.weight(1f),
                        height = 45.dp
                    ) { showAddModeChooser = true }
                    if (st.developerDetailsEnabled) {
                        OutlineBtn(
                            text = "JSON",
                            height = 45.dp
                        ) { showJsonDialog = true }
                    }
                }
            }
        } else {
            // ── Provider Editor View (Desktop ModelProviders.jsx parity) ───────
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WarmCard {
                    Txt(value = if (zh) "基本信息与协议" else "Provider & Protocol", style = T.capBold, color = skin.ink)
                    Spacer(Modifier.height(8.dp))
                    WarmInput(
                        value = editing.displayName,
                        onValueChange = { draft = editing.copy(displayName = it) },
                        placeholder = if (zh) "显示名称（如 DeepSeek 官方 / 我的中转站）" else "Display Name"
                    )
                    Spacer(Modifier.height(8.dp))
                    WarmInput(
                        value = editing.id,
                        onValueChange = { v ->
                            if (editing.isNew) {
                                draft = editing.copy(id = v.lowercase().replace(Regex("[^a-z0-9_-]"), ""))
                            }
                        },
                        placeholder = if (zh) "提供商标识 ID（小写字母开头，建后不可改，如 deepseek）" else "Provider ID (e.g. deepseek)"
                    )
                    Spacer(Modifier.height(10.dp))
                    Txt(value = if (zh) "API 协议" else "API Protocol", style = T.microBold, color = skin.sub)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("openai-completions", "openai-responses", "anthropic-messages").forEach { proto ->
                            val on = editing.apiProtocol == proto
                            Pill(
                                text = protocolDisplayLabel(proto),
                                bg = if (on) skin.btn else skin.card2,
                                fg = if (on) skin.on else skin.sub
                            ) { draft = editing.copy(apiProtocol = proto) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Txt(value = if (zh) "API 地址（写到 /v1 层，中转站按文档填）" else "API Base URL", style = T.microBold, color = skin.sub)
                    Spacer(Modifier.height(4.dp))
                    WarmInput(
                        value = editing.baseUrl,
                        onValueChange = { draft = editing.copy(baseUrl = it) },
                        placeholder = "https://api.openai.com/v1"
                    )
                    Spacer(Modifier.height(10.dp))
                    Txt(value = if (zh) "API 密钥（仅本机加密存储）" else "API Key (encrypted locally)", style = T.microBold, color = skin.sub)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.weight(1f)) {
                            WarmInput(
                                value = editing.apiKey,
                                onValueChange = { draft = editing.copy(apiKey = it) },
                                placeholder = if (editing.hasExistingKey) {
                                    if (zh) "留空 = 保持已存密钥 (${editing.maskedKey})" else "Blank keeps saved key"
                                } else {
                                    if (zh) "粘贴 API Key（本地 Ollama 可留空）" else "Paste API Key"
                                },
                                visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation()
                            )
                        }
                        OutlineBtn(if (showKeyPlain) (if (zh) "隐藏" else "Hide") else (if (zh) "显示" else "Show"), height = 42.dp) {
                            showKeyPlain = !showKeyPlain
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineBtn(
                            text = if (testing) (if (zh) "检测中…" else "Testing…") else (if (zh) "测试连接" else "Test Connection"),
                            modifier = Modifier.weight(1f),
                            height = 36.dp
                        ) { if (!testing) runProbe(openPicker = false) }
                        SolidBtn(
                            text = if (testing) (if (zh) "拉取中…" else "Fetching…") else (if (zh) "获取可用模型" else "Fetch Models"),
                            modifier = Modifier.weight(1.2f),
                            height = 36.dp,
                            enabled = !testing
                        ) { runProbe(openPicker = true) }
                    }
                    if (testOkCount != null) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(skin.ok.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Txt(
                                value = if (zh) "连通正常 · 端点报了 $testOkCount 个模型" else "Connected · $testOkCount models found",
                                style = T.microBold,
                                color = skin.ok
                            )
                        }
                    }
                    if (testErrDetail.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(skin.bad.copy(alpha = 0.10f))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Txt(value = testErrDetail, style = T.micro, color = skin.bad)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Txt(value = if (zh) "提供商默认上下文窗口（留空默认 128K，支持 256K / 1M）" else "Default Context Window", style = T.microBold, color = skin.sub)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.weight(1f)) {
                            WarmInput(
                                value = editing.defaultContextWindowText,
                                onValueChange = { draft = editing.copy(defaultContextWindowText = it) },
                                placeholder = "256K"
                            )
                        }
                        listOf("128K", "256K", "1M").forEach { presetCap ->
                            Pill(
                                text = presetCap,
                                bg = if (editing.defaultContextWindowText.equals(presetCap, true)) skin.btn else skin.card2,
                                fg = if (editing.defaultContextWindowText.equals(presetCap, true)) skin.on else skin.sub
                            ) { draft = editing.copy(defaultContextWindowText = presetCap) }
                        }
                    }
                }

                // ── Probed Models Multi-Select Picker (matching Desktop) ──────
                val probed = probedList
                if (probed != null) {
                    val existingIds = remember(editing.models) { editing.models.map { it.id.lowercase() }.toSet() }
                    val filtered = remember(probed, probeSearch) {
                        val q = probeSearch.trim().lowercase()
                        if (q.isBlank()) probed
                        else probed.filter { it.id.lowercase().contains(q) || it.name.lowercase().contains(q) }
                    }
                    WarmCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(
                                value = if (zh) "选择要添加的模型 (${filtered.size}/${probed.size})" else "Select Models (${filtered.size})",
                                style = T.capBold,
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                            Pill(if (zh) "关闭" else "Close", skin.card2, skin.sub) {
                                probedList = null
                                probeSelected = emptySet()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        WarmInput(
                            value = probeSearch,
                            onValueChange = { probeSearch = it },
                            placeholder = if (zh) "搜索模型 ID 或名称…" else "Search models…"
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlineBtn(if (zh) "全选当前" else "Select All", height = 30.dp) {
                                probeSelected = probeSelected + filtered.map { it.id }.filter { it.lowercase() !in existingIds }
                            }
                            OutlineBtn(if (zh) "取消全选" else "Clear", height = 30.dp) {
                                probeSelected = emptySet()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (filtered.isEmpty()) {
                                Txt(value = if (zh) "没有匹配的模型" else "No matching models", style = T.micro, color = skin.sub)
                            }
                            filtered.forEach { pm ->
                                val alreadyIn = pm.id.lowercase() in existingIds
                                val checked = pm.id in probeSelected
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (checked) skin.accentSoft else skin.card2)
                                        .clickable(enabled = !alreadyIn) {
                                            probeSelected = if (checked) probeSelected - pm.id else probeSelected + pm.id
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(when {
                                                alreadyIn -> skin.glassInset
                                                checked -> skin.btn
                                                else -> Color.Transparent
                                            })
                                            .border(1.dp, if (checked) skin.btn else skin.faint, RoundedCornerShape(4.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (checked || alreadyIn) {
                                            Icon(Lu.Check, contentDescription = null, tint = if (alreadyIn) skin.sub else skin.on, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Txt(
                                            value = pm.id,
                                            style = T.mono,
                                            color = if (alreadyIn) skin.faint else skin.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (pm.name.isNotBlank() && pm.name != pm.id) {
                                            Txt(value = pm.name, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (alreadyIn) {
                                        Txt(value = if (zh) "已添加" else "Added", style = T.micro, color = skin.faint)
                                    } else if (pm.contextWindow > 0) {
                                        Txt(value = ModelCap.capPretty(pm.contextWindow), style = T.micro, color = skin.sub)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        SolidBtn(
                            text = if (zh) "添加所选 (${probeSelected.size})" else "Add Selected (${probeSelected.size})",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = probeSelected.isNotEmpty(),
                            height = 38.dp
                        ) {
                            val addRows = probed.filter { it.id in probeSelected && it.id.lowercase() !in existingIds }.map { pm ->
                                ModelRowDraft(
                                    id = pm.id,
                                    name = if (pm.name == pm.id) "" else pm.name,
                                    contextWindowText = if (pm.contextWindow > 0) ModelCap.capPretty(pm.contextWindow) else "",
                                    maxTokensText = if (pm.maxTokens > 0) ModelCap.capPretty(pm.maxTokens) else "",
                                    inputTypes = listOf("text", "image")
                                )
                            }
                            draft = editing.copy(models = editing.models + addRows)
                            statusOk = if (zh) "已添加 ${addRows.size} 个模型，记得点底部保存" else "Added ${addRows.size} models"
                            probedList = null
                            probeSelected = emptySet()
                        }
                    }
                }

                // ── Model Directory (with expandable Desktop-parity model options) ──
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(
                            value = if (zh) "模型目录 (${editing.models.size})" else "Models (${editing.models.size})",
                            style = T.capBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        if (editing.models.isNotEmpty()) {
                            Txt(
                                value = if (zh) "恢复默认选项" else "Reset Options",
                                style = T.microBold,
                                color = skin.accent,
                                modifier = Modifier.clickable {
                                    draft = editing.copy(
                                        models = editing.models.map { ModelRowDraft(id = it.id, name = it.name) }
                                    )
                                    st.showToast(if (zh) "已重置所有模型容量与推理参数为默认" else "Reset model options")
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.weight(1f)) {
                            WarmInput(
                                value = manualModelId,
                                onValueChange = { manualModelId = it },
                                placeholder = if (zh) "手动输入模型 ID（如 gpt-5.4 / deepseek-chat）" else "Add model ID manually"
                            )
                        }
                        SolidBtn(if (zh) "添加" else "Add", height = 42.dp) {
                            val mid = manualModelId.trim()
                            if (mid.isNotBlank()) {
                                if (editing.models.any { it.id.equals(mid, true) }) {
                                    statusErr = if (zh) "模型 $mid 已在列表中" else "$mid already exists"
                                } else {
                                    draft = editing.copy(models = editing.models + ModelRowDraft(id = mid))
                                    manualModelId = ""
                                    statusErr = ""
                                }
                            }
                        }
                    }

                    if (editing.models.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Txt(
                            value = if (zh) "还没有模型。可点上方「获取可用模型」一键拉取勾选，或直接手动输入模型 ID。"
                            else "No models yet. Fetch available models or add manually.",
                            style = T.micro,
                            color = skin.sub
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            editing.models.forEachIndexed { idx, row ->
                                val expanded = expandedModelIdx == idx
                                fun updateRow(transform: (ModelRowDraft) -> ModelRowDraft) {
                                    val next = editing.models.toMutableList()
                                    if (idx in next.indices) {
                                        next[idx] = transform(next[idx])
                                        draft = editing.copy(models = next)
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(skin.card2)
                                        .border(0.75.dp, if (expanded) skin.accent.copy(0.45f) else skin.hair, RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(
                                            imageVector = if (expanded) Lu.ChevronDown else Lu.ChevronRight,
                                            contentDescription = null,
                                            tint = skin.sub,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable { expandedModelIdx = if (expanded) null else idx }
                                        )
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { expandedModelIdx = if (expanded) null else idx }
                                        ) {
                                            Txt(value = row.id, style = T.mono, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val meta = buildList {
                                                if (row.name.isNotBlank()) add(row.name)
                                                if (row.contextWindowText.isNotBlank()) add("ctx ${row.contextWindowText}")
                                                if ("image" in row.inputTypes) add(if (zh) "识图" else "Vision")
                                                if (row.reasoningOn) add(if (zh) "推理档位" else "Reasoning")
                                            }.joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Txt(value = meta, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Icon(
                                            imageVector = Lu.X,
                                            contentDescription = "Remove",
                                            tint = skin.bad,
                                            modifier = Modifier.size(16.dp).clickable {
                                                draft = editing.copy(models = editing.models.filterIndexed { j, _ -> j != idx })
                                                expandedModelIdx = when {
                                                    expandedModelIdx == idx -> null
                                                    expandedModelIdx != null && expandedModelIdx!! > idx -> expandedModelIdx!! - 1
                                                    else -> expandedModelIdx
                                                }
                                            }
                                        )
                                    }

                                    if (expanded) {
                                        Box(Modifier.fillMaxWidth().height(0.6.dp).background(skin.hair))
                                        WarmInput(
                                            value = row.id,
                                            onValueChange = { v -> updateRow { it.copy(id = v) } },
                                            placeholder = if (zh) "模型 ID" else "Model ID"
                                        )
                                        WarmInput(
                                            value = row.name,
                                            onValueChange = { v -> updateRow { it.copy(name = v) } },
                                            placeholder = if (zh) "显示名称（可留空）" else "Display name (optional)"
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(Modifier.weight(1f)) {
                                                Txt(value = if (zh) "上下文窗口" else "Context Window", style = T.micro, color = skin.sub)
                                                Spacer(Modifier.height(3.dp))
                                                WarmInput(
                                                    value = row.contextWindowText,
                                                    onValueChange = { v -> updateRow { it.copy(contextWindowText = v) } },
                                                    placeholder = editing.defaultContextWindowText.ifBlank { "256K" }
                                                )
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Txt(value = if (zh) "最大输出 token" else "Max Output Tokens", style = T.micro, color = skin.sub)
                                                Spacer(Modifier.height(3.dp))
                                                WarmInput(
                                                    value = row.maxTokensText,
                                                    onValueChange = { v -> updateRow { it.copy(maxTokensText = v) } },
                                                    placeholder = "32K"
                                                )
                                            }
                                        }
                                        // Input Types (Text + Image)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Txt(value = if (zh) "输入能力：" else "Inputs:", style = T.microBold, color = skin.sub)
                                            val hasText = "text" in row.inputTypes
                                            val hasImage = "image" in row.inputTypes
                                            Pill(
                                                text = if (zh) "文本" else "Text",
                                                bg = if (hasText) skin.accentSoft else skin.card,
                                                fg = if (hasText) skin.accent else skin.sub
                                            ) {
                                                val next = if (hasText && hasImage) row.inputTypes - "text" else (row.inputTypes + "text").distinct()
                                                updateRow { it.copy(inputTypes = next) }
                                            }
                                            Pill(
                                                text = if (zh) "图片识图" else "Vision",
                                                bg = if (hasImage) skin.accentSoft else skin.card,
                                                fg = if (hasImage) skin.accent else skin.sub
                                            ) {
                                                val next = if (hasImage) (row.inputTypes - "image").ifEmpty { listOf("text") } else (row.inputTypes + "image").distinct()
                                                updateRow { it.copy(inputTypes = next) }
                                            }
                                        }
                                        // Reasoning Effort Toggle & Level Mapping
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Txt(value = if (zh) "自定义推理强度档位" else "Custom Reasoning Efforts", style = T.microBold, color = skin.ink)
                                                Txt(value = if (zh) "开启后可逐档配置发给接口的 reasoning_effort 参数值" else "Map UI levels to API parameter values", style = T.nano, color = skin.faint)
                                            }
                                            DraSoftSwitch(
                                                checked = row.reasoningOn,
                                                onCheckedChange = { on ->
                                                    val seeded = if (on && row.reasoningEfforts.isEmpty()) {
                                                        linkedMapOf("low" to "low", "medium" to "medium", "high" to "high")
                                                    } else row.reasoningEfforts
                                                    updateRow { it.copy(reasoningOn = on, reasoningEfforts = seeded) }
                                                }
                                            )
                                        }
                                        if (row.reasoningOn) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                ModelCap.BYOK_EFFORT_KEYS.forEach { lvl ->
                                                    val active = lvl in row.reasoningEfforts
                                                    Pill(
                                                        text = (if (active) "" else "+ ") + effortLevelLabel(lvl, zh),
                                                        bg = if (active) skin.accentSoft else skin.card,
                                                        fg = if (active) skin.accent else skin.sub
                                                    ) {
                                                        val nextMap = LinkedHashMap(row.reasoningEfforts)
                                                        if (active) nextMap.remove(lvl) else nextMap[lvl] = if (lvl == "off") "" else lvl
                                                        updateRow { it.copy(reasoningEfforts = nextMap) }
                                                    }
                                                }
                                            }
                                            ModelCap.BYOK_EFFORT_KEYS.filter { it in row.reasoningEfforts }.forEach { lvl ->
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Txt(
                                                        value = effortLevelLabel(lvl, zh),
                                                        style = T.microBold,
                                                        color = skin.ink,
                                                        modifier = Modifier.width(44.dp)
                                                    )
                                                    if (lvl == "off") {
                                                        Txt(value = if (zh) "关闭思考（不传参数）" else "Disable reasoning", style = T.micro, color = skin.faint)
                                                    } else {
                                                        Box(Modifier.weight(1f)) {
                                                            WarmInput(
                                                                value = row.reasoningEfforts[lvl].orEmpty(),
                                                                onValueChange = { v ->
                                                                    val nextMap = LinkedHashMap(row.reasoningEfforts)
                                                                    nextMap[lvl] = v
                                                                    updateRow { it.copy(reasoningEfforts = nextMap) }
                                                                },
                                                                placeholder = lvl
                                                            )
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

                if (statusErr.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.bad.copy(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Txt(value = statusErr, style = T.microBold, color = skin.bad)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn(if (zh) "保存提供商" else "Save Provider", Modifier.weight(1.3f), height = 42.dp) {
                        saveDraft()
                    }
                    OutlineBtn(if (zh) "取消" else "Cancel", Modifier.weight(0.7f), height = 42.dp) {
                        draft = null
                        resetEditorTransient()
                    }
                }
                if (!editing.isNew) {
                    if (confirmDeleteId == editing.id) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineBtn(if (zh) "确认删除这家提供商" else "Confirm Delete", Modifier.weight(1f), fg = skin.bad, height = 38.dp) {
                                st.deleteByokProvider(editing.id)
                                draft = null
                                resetEditorTransient()
                                st.showToast(if (zh) "已删除提供商" else "Provider deleted")
                            }
                            OutlineBtn(if (zh) "保留" else "Keep", height = 38.dp) { confirmDeleteId = "" }
                        }
                    } else {
                        OutlineBtn(if (zh) "删除这家提供商" else "Delete Provider", Modifier.fillMaxWidth(), fg = skin.bad, height = 38.dp) {
                            confirmDeleteId = editing.id
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // ── Add Mode Chooser (2-step like Desktop) ────────────────────────────────
    if (showAddModeChooser) {
        DraAlertDialog(
            onDismissRequest = { showAddModeChooser = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "添加模型提供商" else "Add Model Provider", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WarmCard(onClick = {
                        showAddModeChooser = false
                        showPresetPicker = true
                    }) {
                        Txt(value = if (zh) "第三方模型提供商（内置目录）" else "Preset Provider Directory", style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(3.dp))
                        Txt(
                            value = if (zh) "从 DeepSeek、OpenAI、Gemini、Moonshot、智谱、百炼、豆包、硅基流动、OpenRouter、Ollama 等预设中选择，只需填密钥。"
                            else "Pick DeepSeek, OpenAI, Gemini, OpenRouter, Ollama, etc. with prefilled endpoints.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    WarmCard(onClick = { startAddCustom() }) {
                        Txt(value = if (zh) "自定义模型 API（中转站 / 自部署）" else "Custom API Gateway", style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(3.dp))
                        Txt(
                            value = if (zh) "连接任意兼容 OpenAI Chat / Responses 或 Messages API 协议的中转站与私有模型接口。"
                            else "Connect any OpenAI Chat / Responses or Messages-API compatible gateway or self-hosted endpoint.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    if (st.developerDetailsEnabled) {
                        WarmCard(onClick = {
                            showAddModeChooser = false
                            showJsonDialog = true
                        }) {
                            Txt(value = if (zh) "从 JSON 批量导入（标准格式）" else "Import from JSON", style = T.bodyBold, color = skin.ink)
                            Spacer(Modifier.height(3.dp))
                            Txt(
                                value = if (zh) "直接粘贴或导入模型提供商 JSON 配置，一次导入多家提供商与完整模型清单。"
                                else "Paste exported provider JSON to bulk-import providers and model lists.",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                    }
                }
            },
            confirmButton = { OutlineBtn(if (zh) "关闭" else "Close") { showAddModeChooser = false } }
        )
    }

    // ── Built-in Preset Directory Picker ──────────────────────────────────────
    if (showPresetPicker) {
        val existingIds = remember(st.byokProviders) { st.byokProviders.map { it.id }.toSet() }
        DraAlertDialog(
            onDismissRequest = { showPresetPicker = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "选择内置模型提供商" else "Choose Preset Provider", style = T.h2, color = skin.ink) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    st.app.byok.presetProviders.forEach { preset ->
                        val configured = preset.id in existingIds
                        WarmCard(onClick = { startAddFromPreset(preset) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Txt(value = preset.displayName, style = T.capBold, color = skin.ink)
                                    Txt(value = preset.baseUrl, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (preset.hint.isNotBlank()) {
                                        Txt(value = preset.hint, style = T.nano, color = skin.faint)
                                    }
                                }
                                if (configured) {
                                    Pill(if (zh) "已配·编辑" else "Edit", skin.ok.copy(0.14f), skin.ok)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { OutlineBtn(if (zh) "返回" else "Back") { showPresetPicker = false } }
        )
    }

    // ── JSON Import / Export Dialog ───────────────────────────────────────────
    if (showJsonDialog) {
        var jsonTab by remember { mutableIntStateOf(0) } // 0 = import, 1 = export
        var importText by remember { mutableStateOf("") }
        var importErr by remember { mutableStateOf("") }
        var exportIncludeKeys by remember { mutableStateOf(false) }
        val exportedJson = remember(st.byokProviders, exportIncludeKeys) {
            st.exportByokProvidersJson(includeKeys = exportIncludeKeys)
        }
        DraAlertDialog(
            onDismissRequest = { showJsonDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(value = if (zh) "模型配置 JSON 导入 / 导出" else "JSON Import / Export", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(
                            text = if (zh) "导入 JSON" else "Import",
                            bg = if (jsonTab == 0) skin.btn else skin.card2,
                            fg = if (jsonTab == 0) skin.on else skin.sub
                        ) { jsonTab = 0; importErr = "" }
                        Pill(
                            text = if (zh) "导出当前配置" else "Export",
                            bg = if (jsonTab == 1) skin.btn else skin.card2,
                            fg = if (jsonTab == 1) skin.on else skin.sub
                        ) { jsonTab = 1 }
                    }
                    if (jsonTab == 0) {
                        Txt(
                            value = if (zh) "支持粘贴单家提供商 JSON 或 {\"providers\":[...]} 批量配置（支持 baseURL / api / models 对象格式）。"
                            else "Paste a single provider or {\"providers\":[...]} JSON.",
                            style = T.micro,
                            color = skin.sub
                        )
                        OutlineBtn(if (zh) "从剪贴板粘贴" else "Paste from Clipboard", Modifier.fillMaxWidth(), height = 34.dp) {
                            val clip = clipboard.getText()?.text.orEmpty()
                            if (clip.isNotBlank()) {
                                importText = clip
                                importErr = ""
                            } else {
                                st.showToast(if (zh) "剪贴板为空" else "Clipboard is empty")
                            }
                        }
                        Box(Modifier.heightIn(min = 120.dp, max = 220.dp)) {
                            WarmInput(
                                value = importText,
                                onValueChange = { importText = it; importErr = "" },
                                placeholder = "{\"providers\":[{\"id\":\"deepseek\",\"displayName\":\"DeepSeek\",\"baseURL\":\"https://api.deepseek.com/v1\",\"apiKey\":\"sk-...\",\"models\":[\"deepseek-chat\"]}]}",
                                singleLine = false
                            )
                        }
                        if (importErr.isNotBlank()) {
                            Txt(value = importErr, style = T.micro, color = skin.bad)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(
                                value = if (zh) "导出包含明文 API 密钥（仅用于跨设备迁移）" else "Include plaintext API keys",
                                style = T.micro,
                                color = skin.sub,
                                modifier = Modifier.weight(1f)
                            )
                            DraSoftSwitch(checked = exportIncludeKeys, onCheckedChange = { exportIncludeKeys = it })
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(10.dp))
                                .background(skin.card2)
                                .padding(10.dp)
                        ) {
                            Txt(value = exportedJson, style = T.mono, color = skin.ink2)
                        }
                    }
                }
            },
            confirmButton = {
                if (jsonTab == 0) {
                    SolidBtn(if (zh) "立即导入" else "Import Now") {
                        val res = st.importByokProvidersJson(importText)
                        res.onSuccess { cnt ->
                            showJsonDialog = false
                            statusOk = if (zh) "已成功导入 $cnt 家模型提供商" else "Imported $cnt provider(s)"
                            st.showToast(statusOk)
                        }
                        res.onFailure { e ->
                            importErr = e.message ?: if (zh) "导入失败" else "Import failed"
                        }
                    }
                } else {
                    SolidBtn(if (zh) "复制全部 JSON" else "Copy JSON") {
                        runCatching {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            val clip = android.content.ClipData.newPlainText("drawork_models_json", exportedJson)
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                                clip.description.extras = android.os.PersistableBundle().apply {
                                    putBoolean(
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                            android.content.ClipDescription.EXTRA_IS_SENSITIVE
                                        } else "android.content.extra.IS_SENSITIVE",
                                        true
                                    )
                                }
                            }
                            cm?.setPrimaryClip(clip)
                        }.onFailure {
                            clipboard.setText(AnnotatedString(exportedJson))
                        }
                        st.showToast(if (zh) "已复制脱敏敏感标记配置到剪贴板" else "Copied JSON to clipboard")
                        showJsonDialog = false
                    }
                }
            },
            dismissButton = { OutlineBtn(if (zh) "取消" else "Cancel") { showJsonDialog = false } }
        )
    }
}
