package com.dra.app.vm

import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import com.dra.app.DraApp
import com.dra.app.data.local.AgentSpace
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.CrashGuard
import com.dra.app.data.local.CrashSnapshot
import com.dra.app.data.local.IslandOverlayService
import com.dra.app.data.local.LocalRunService
import com.dra.app.data.local.SessionEntry
import com.dra.app.data.local.SessionStats
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal fun Route.isPrimarySpace(): Boolean =
    this is Route.Home || this is Route.Drule || this is Route.GroupChat

internal fun AppState.initialRoute(): Route {
    if (app.drule.snapshot().config.launchHome == "drule") return Route.Drule
    val landingId = resolveLandingSessionId()
    val s = sessions.firstOrNull { it.id == landingId }
    return if (s?.mode == "group" && s.groupState != null) Route.GroupChat(landingId) else Route.Home(0)
}

internal fun AppState.resolveLandingSessionId(): String {
    val activeSessions = AppState.filterChatTabSessions(sessions)
    val savedId = uiPrefs.getString("last_session_id", "").orEmpty()
    if (savedId.isNotBlank() && activeSessions.any { it.id == savedId }) return savedId
    return activeSessions.maxByOrNull { it.updatedAt }?.id
        ?: sessions.firstOrNull { it.mode != "muse" }?.id
        ?: "sess_welcome"
}

internal fun AppState.rememberLastSession(id: String, syncWorkspace: Boolean = false) {
    val sess = app.sessions.get(id)
    if (sess?.mode == "muse") {
        activeMuseSessionId = id
        uiPrefs.edit().putString("last_muse_session_id", id).apply()
        return
    }
    currentSessionId = id
    uiPrefs.edit().putString("last_session_id", id).apply()
    if (syncWorkspace) {
        if (sess != null && sess.messages.isNotEmpty() && sess.workspaceId.isNotBlank()) {
            val exists = app.workspaces.listWorkspaces().any { it.id == sess.workspaceId }
            if (exists && sess.workspaceId != activeWorkspace.id) {
                app.workspaces.setActiveWorkspace(sess.workspaceId)
                activeWorkspace = app.workspaces.activeInfo()
                fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            }
        }
    }
}

internal fun AppState.landOnLastSession() {
    val landingId = resolveLandingSessionId()
    rememberLastSession(landingId, syncWorkspace = true)
    val s = sessions.firstOrNull { it.id == landingId }
    drawerOpen = false
    backStack.clear()
    backStack.add(if (s?.mode == "group" && s.groupState != null) Route.GroupChat(landingId) else Route.Home(0))
}

fun AppState.showToast(msg: String) {
    toastMessage = msg
}

/**
 * Single root-stack navigation contract:
 * - Switching between primary spaces (Chat Home / GroupChat / Drule) resets the root stack to `[r]`
 *   so Android Back never ping-pongs into stale prior sessions or random chats.
 * - Secondary screens (Settings, Models, Files, Git, etc.) push cleanly on top of the active
 *   primary space and pop straight back to the exact GroupChat / Drule / Chat they came from.
 */
fun AppState.navigate(r: Route) {
    drawerOpen = false
    if (r is Route.Onboarding) {
        backStack.clear()
        backStack.add(r)
        return
    }
    if (r.isPrimarySpace()) {
        backStack.clear()
        backStack.add(r)
        return
    }
    if (backStack.lastOrNull() != r) {
        backStack.add(r)
    }
}

fun AppState.popBack(): Boolean {
    if (drawerOpen) { drawerOpen = false; return true }
    if (inspectingSubagentId != null || inspectingJobId != null) { closeInspectorDrawers(); return true }
    if (showDruleFullStage) { showDruleFullStage = false; return true }
    if (showDruleControlCenter) { showDruleControlCenter = false; return true }
    if (showNewGroupSheet) { showNewGroupSheet = false; return true }
    if (backStack.size > 1) {
        backStack.removeAt(backStack.lastIndex)
        return true
    }
    return false
}

// ── Local Model Effort & Version Info ─────────────────────────────────────
fun AppState.activeEffortOptionsFor(sessionId: String? = currentSessionId): List<String> {
    val bid = activeBackendForSession(sessionId)
    if (bid != OfficialBackendId.DRAWORK) {
        val st = backendStates[bid] ?: app.backends.stateOf(bid)
        if (!st.signedIn) return emptyList()
        val curM = activeBackendModelForSession(sessionId).ifBlank { st.selectedModelId }
        val bm = st.models.firstOrNull { it.id == curM }
        if (bm != null && !bm.supportsReasoning) return emptyList()
        if (bm != null && bm.supportedEfforts.isNotEmpty()) return bm.supportedEfforts
        return listOf("", "low", "medium", "high")
    }
    val prov = activeByokProvider() ?: return emptyList()
    val mid = activeModelId.trim().lowercase()
    val cfg = prov.configFor(activeModelId)
    if (cfg.reasoningOn && cfg.reasoningEfforts.isNotEmpty()) {
        return ModelCap.BYOK_EFFORT_KEYS.filter { it in cfg.reasoningEfforts.keys }
    }
    if (mid.endsWith("-none") || mid.endsWith("_none")) return emptyList()
    return listOf("", "low", "medium", "high")
}

fun AppState.effectiveCloudEffortFor(sessionId: String? = currentSessionId): String {
    val opts = activeEffortOptionsFor(sessionId)
    val cur = effortLevel.trim().lowercase().let { if (it == "off") "" else it }
    if (opts.isEmpty()) return ""
    if (cur in opts) return cur
    if (effortLevel.trim().lowercase() in opts) return effortLevel.trim().lowercase()
    return opts.firstOrNull { it == "medium" }
        ?: opts.firstOrNull { it == "high" }
        ?: opts.first()
}

fun AppState.effectiveCloudEffort(): String = effectiveCloudEffortFor(currentSessionId)

fun AppState.activeEffortOptions(): List<String> = activeEffortOptionsFor(currentSessionId)

fun AppState.cycleMobileEffort(): String {
    val opts = activeEffortOptionsFor(currentSessionId).ifEmpty { return "" }
    val cur = effectiveCloudEffortFor(currentSessionId)
    val idx = opts.indexOf(cur)
    val next = opts[(idx + 1) % opts.size]
    saveEffort(next)
    return next
}

fun AppState.localVersionName(): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
        .getOrNull()
        .orEmpty()
        .ifBlank { com.dra.app.BuildConfig.VERSION_NAME }

fun AppState.isFullEdition(): Boolean = runCatching {
    com.dra.app.BuildConfig.IS_FULL_EDITION
}.getOrDefault(false)

fun AppState.localEditionLabel(): String = if (isFullEdition()) {
    if (isZh()) "Full 全内置版" else "Full All-in-One"
} else {
    if (isZh()) "Lite 轻量版" else "Lite"
}

// ── Sessions ──────────────────────────────────────────────────────────────
fun AppState.currentSession(): SessionEntry =
    sessions.firstOrNull { it.id == currentSessionId }
        ?: sessions.firstOrNull()
        ?: createNewSession(openThread = false)

fun AppState.refreshSessions() {
    sessions = app.sessions.all()
}

fun AppState.openSession(id: String) {
    val target = sessions.firstOrNull { it.id == id } ?: app.sessions.get(id)
    rememberLastSession(id, syncWorkspace = true)
    if (target?.mode == "group" && target.groupState != null) {
        navigate(Route.GroupChat(id))
        prewarmGroupMembers(id)
    } else {
        navigate(Route.Home(0))
        triggerBackendPrewarmForSession(id)
    }
}

fun AppState.updateSessionWorkspaceScope(scopeVal: String) {
    sessionWorkspaceScope = if (scopeVal == "current") "current" else "all"
    uiPrefs.edit().putString("sess_ws_scope", sessionWorkspaceScope).apply()
}

fun AppState.updateSessionSortMode(sortVal: String) {
    sessionSortBy = sortVal
    uiPrefs.edit().putString("sess_sort", sortVal).apply()
}

fun AppState.createNewSession(openThread: Boolean = true): SessionEntry {
    val defTitle = if (com.dra.app.ui.S.lang(ctx) == "en") "New Session" else "新会话"
    val curSid = currentSessionId
    val curBid = if (curSid.isNotBlank()) activeBackendForSession(curSid) else OfficialBackendId.DRAWORK
    val curReady = when (curBid) {
        OfficialBackendId.DRAWORK -> hasReadyByokProvider()
        else -> (backendStates[curBid] ?: app.backends.stateOf(curBid)).signedIn
    }
    val (inheritBid, inheritModel) = when {
        curReady && curBid != OfficialBackendId.DRAWORK ->
            curBid to activeBackendModelForSession(curSid).ifBlank {
                (backendStates[curBid] ?: app.backends.stateOf(curBid)).selectedModelId
            }
        curReady && curBid == OfficialBackendId.DRAWORK ->
            OfficialBackendId.DRAWORK to ""
        else -> {
            val signedInAlt = listOf(
                OfficialBackendId.DSH,
                OfficialBackendId.CODEX,
                OfficialBackendId.ANTIGRAVITY
            ).firstOrNull { (backendStates[it] ?: app.backends.stateOf(it)).signedIn }
            if (signedInAlt != null) {
                signedInAlt to (backendStates[signedInAlt] ?: app.backends.stateOf(signedInAlt)).selectedModelId
            } else {
                OfficialBackendId.DRAWORK to ""
            }
        }
    }
    val s = app.sessions.create(
        title = defTitle,
        mode = "local",
        workspaceId = activeWorkspace.id
    )
    if (inheritBid != OfficialBackendId.DRAWORK || inheritModel.isNotBlank()) {
        app.sessions.update(s.id) { it.copy(backendId = inheritBid.wireId, backendModelId = inheritModel) }
        sessionBackendOverrides[s.id] = inheritBid to inheritModel
    }
    refreshSessions()
    val hydrated = sessions.firstOrNull { it.id == s.id } ?: s.copy(backendId = inheritBid.wireId, backendModelId = inheritModel)
    rememberLastSession(hydrated.id)
    if (openThread) navigate(Route.Home(0))
    return hydrated
}

fun AppState.togglePinSession(id: String) {
    app.sessions.update(id) { it.copy(pinned = !it.pinned) }
    refreshSessions()
}

fun AppState.renameSession(id: String, title: String) {
    if (title.isBlank()) return
    app.sessions.update(id) { it.copy(title = title.trim()) }
    refreshSessions()
}

fun AppState.forkSession(id: String) {
    val forked = app.sessions.fork(id) ?: return
    refreshSessions()
    rememberLastSession(forked.id)
    navigate(Route.Home(0))
}

fun AppState.archiveSession(id: String) {
    sessionQueuedTurns.remove(id)
    sessionQueues.remove(id)
    slotWaitQueue.remove(id)
    sessionAttachments.remove(id)
    if (isSessionRunning(id)) stopTurn(id, drainSlot = false)
    app.kernelTasks.listAll().filter { it.sessionId == id && it.state.isActive }.forEach { t ->
        app.kernelTasks.transition(t.id, KernelTaskState.CANCELLED)
    }
    refreshKernelTasks()
    app.sessions.update(id) { it.copy(archived = true) }
    refreshSessions()
    if (sessions.isEmpty()) {
        createNewSession(openThread = false)
    } else if (currentSessionId == id) {
        rememberLastSession(sessions.first().id)
    }
}

fun AppState.deleteSession(id: String) {
    sessionQueuedTurns.remove(id)
    sessionQueues.remove(id)
    slotWaitQueue.remove(id)
    sessionAttachments.remove(id)
    if (isSessionRunning(id)) stopTurn(id, drainSlot = false)
    app.kernelTasks.listAll().filter { it.sessionId == id && it.state.isActive }.forEach { t ->
        app.kernelTasks.transition(t.id, KernelTaskState.CANCELLED)
    }
    refreshKernelTasks()
    app.sessions.deleteIds(setOf(id))
    refreshSessions()
    if (sessions.isEmpty()) {
        createNewSession(openThread = false)
    } else if (currentSessionId == id) {
        rememberLastSession(sessions.first().id)
    }
}

// ── Local Agent Harness Turn Execution (BYOK Only) ───────────────────────
internal fun AppState.resolveEndpointConfig(): Result<LlmEndpointConfig> {
    val pid = activeProviderId.trim()
    val mid = activeModelId.trim()
    val primary = resolveEndpointConfigFor(pid, mid)
    if (primary.isSuccess) return primary
    // Fallback cleanly to first ready BYOK provider if saved provider was removed
    val fallbackProv = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
    if (fallbackProv != null) {
        return resolveEndpointConfigFor(fallbackProv.id, fallbackProv.models.first())
    }
    return primary
}

internal fun AppState.resolveEndpointConfigFor(providerId: String, modelId: String): Result<LlmEndpointConfig> {
    val pid = providerId.trim()
    if (pid.isBlank()) {
        val firstReady = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
            ?: return Result.failure(IllegalStateException(if (isZh()) "请先在「设置 -> 模型与 API 导入」中添加你的 API Key 与模型。" else "Please add a BYOK API Key & model in Settings -> Models first."))
        return resolveEndpointConfigFor(firstReady.id, modelId.ifBlank { firstReady.models.first() })
    }
    val p = byokProviders.firstOrNull { it.id == pid }
        ?: return Result.failure(IllegalStateException(if (isZh()) "未找到已配置的模型提供商 '$pid'，请重新选择或导入 API。" else "Provider '$pid' not configured; select or add one in Models."))
    val model = modelId.ifBlank { p.models.firstOrNull().orEmpty() }
    if (model.isBlank()) return Result.failure(IllegalStateException(if (isZh()) "请为 ${p.displayName} 选择或添加至少一个模型 ID。" else "Select or add at least one model ID for ${p.displayName}."))
    val url = ByokStore.normBase(p.baseUrl) + when (p.apiProtocol) {
        "anthropic-messages" -> ""
        "openai-responses" -> ""
        else -> "/chat/completions"
    }
    val cfg = p.configFor(model)
    val (_, effMaxTok) = p.effectiveLimits(model)
    val finalMaxTok = when {
        maxTokensOverride > 0 -> maxTokensOverride
        effMaxTok < 0 -> 0
        else -> effMaxTok
    }
    return Result.success(LlmEndpointConfig(
        url = url,
        fallbackUrl = "",
        apiKeyOrBearer = p.apiKey,
        protocol = p.apiProtocol,
        modelId = model,
        effort = effectiveCloudEffort(),
        maxTokens = finalMaxTok,
        deviceId = "open",
        reasoningEffortMap = if (cfg.reasoningOn) cfg.reasoningEfforts else emptyMap()
    ))
}

fun AppState.modelDisplayNameFor(providerId: String, modelId: String): String {
    val p = byokProviders.firstOrNull { it.id == providerId }
    val cfg = p?.configFor(modelId)
    return cfg?.name?.takeIf { it.isNotBlank() } ?: modelId.ifBlank { p?.displayName ?: providerId }
}

fun AppState.knownModelContextWindow(): Int {
    val bid = activeBackendForSession(currentSessionId)
    if (bid != OfficialBackendId.DRAWORK) {
        val bSt = backendStates[bid] ?: app.backends.stateOf(bid)
        val curM = activeBackendModelForSession(currentSessionId).ifBlank { bSt.selectedModelId }
        val bm = bSt.models.firstOrNull { it.id == curM }
        if (bm != null && bm.contextWindow > 0) return bm.contextWindow
    }
    val p = activeByokProvider()
    if (p != null) {
        val m = activeModelId.ifBlank { p.models.firstOrNull().orEmpty() }
        val (ctxWin, _) = p.effectiveLimits(m)
        if (ctxWin > 0) return ctxWin
    }
    return 0
}

fun AppState.effectiveContextWindow(): Int {
    val modelMax = knownModelContextWindow()
    if (maxContextOverride > 0) {
        return if (modelMax > 0) minOf(maxContextOverride, modelMax) else maxContextOverride
    }
    return if (modelMax > 0) modelMax else 128_000
}

fun AppState.activeModelSupportsVision(): Boolean {
    val p = activeByokProvider()
    val mId = activeModelId.ifBlank { p?.models?.firstOrNull().orEmpty() }
    if (mId.isBlank()) return true
    return p?.supportsVision(mId) ?: ModelCap.inferVisionSupport(mId, explicitVision = null)
}

fun AppState.hasReadyByokProvider(): Boolean =
    byokProviders.any { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }

fun AppState.isUsingPersonalByok(): Boolean =
    activeProviderId.isNotBlank() && byokProviders.any { it.id == activeProviderId }

fun AppState.activeByokProvider(): ByokProvider? =
    byokProviders.firstOrNull { it.id == activeProviderId }
        ?: byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }

fun AppState.selectByokModel(providerId: String, modelId: String) {
    val pid = providerId.trim()
    val mid = modelId.trim()
    if (pid.isBlank() || mid.isBlank()) return
    activeProviderId = pid
    activeModelId = mid
    app.byok.setActiveSelection(pid, mid)
}

fun AppState.importByokProvidersJson(rawJson: String): Result<Int> {
    val parsed = ByokStore.parseProvidersJson(rawJson)
    return parsed.map { list ->
        var count = 0
        for (p in list) {
            app.byok.upsertProvider(p, keepExistingKeyIfBlank = true)
            count++
        }
        byokProviders = app.byok.listProviders()
        if (activeProviderId.isBlank() || activeModelId.isBlank()) {
            val firstReady = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
            if (firstReady != null) selectByokModel(firstReady.id, firstReady.models.first())
        }
        count
    }
}

fun AppState.exportByokProvidersJson(includeKeys: Boolean = false): String =
    ByokStore.exportProvidersJson(byokProviders, includeKeys = includeKeys)

suspend fun AppState.probeByokProviderModels(
    baseUrl: String,
    apiKey: String,
    protocol: String,
    existingProviderId: String = ""
): Result<List<ProbedModel>> = withContext(Dispatchers.IO) {
    val effKey = apiKey.trim().ifBlank {
        if (existingProviderId.isNotBlank()) {
            byokProviders.firstOrNull { it.id == existingProviderId }?.apiKey.orEmpty()
        } else ""
    }
    app.byok.probeModelsRich(baseUrl, effKey, protocol)
}

fun AppState.activeModelDisplayLabel(): String {
    val p = activeByokProvider()
    if (p == null) {
        return if (com.dra.app.ui.S.lang(ctx) == "en") "Add API Key" else "请导入 API"
    }
    val mId = activeModelId.ifBlank { p.models.firstOrNull().orEmpty() }
    return modelDisplayNameFor(p.id, mId)
}

/**
 * Resolves the true active backend + model label for a given session (honoring Codex / DSH /
 * Antigravity selections instead of erroneously reading only BYOK `activeByokProvider()`).
 */
fun AppState.activeSessionModelDisplayLabel(sessionId: String = currentSessionId): String {
    val bid = activeBackendForSession(sessionId)
    if (bid == OfficialBackendId.CODEX || bid == OfficialBackendId.DSH || bid == OfficialBackendId.ANTIGRAVITY) {
        val st = backendStates[bid] ?: app.backends.stateOf(bid)
        val mId = activeBackendModelForSession(sessionId).ifBlank { st.selectedModelId }
        val eng = when (bid) {
            OfficialBackendId.CODEX -> "OpenAI Codex"
            OfficialBackendId.DSH -> "DeepSeek DSH"
            OfficialBackendId.ANTIGRAVITY -> "Antigravity"
            else -> bid.titleEn
        }
        return if (mId.isNotBlank()) "$eng · $mId" else eng
    }
    return activeModelDisplayLabel()
}

fun AppState.composerKey(sessionId: String?): String = sessionId?.takeIf { it.isNotBlank() } ?: "__draft__"

fun AppState.composerChipsFor(sessionId: String?): List<ComposerChip> =
    composerChipsMap[composerKey(sessionId)].orEmpty()

fun AppState.hasComposerChip(sessionId: String?, kind: String): Boolean =
    composerChipsFor(sessionId).any { it.kind == kind }

fun AppState.addComposerChip(sessionId: String?, chip: ComposerChip) {
    val k = composerKey(sessionId)
    val cur = composerChipsMap[k].orEmpty().toMutableList()
    if (chip.kind in setOf("goal", "plan", "compact", "models")) {
        cur.removeAll { it.kind == chip.kind }
        cur.add(chip)
    } else {
        val dup = cur.any { it.kind == chip.kind && it.value == chip.value && it.label == chip.label }
        if (!dup) cur.add(chip)
    }
    composerChipsMap[k] = cur
}

fun AppState.removeComposerChip(sessionId: String?, chip: ComposerChip) {
    val k = composerKey(sessionId)
    val next = composerChipsMap[k].orEmpty().filterNot { it == chip }
    if (next.isEmpty()) composerChipsMap.remove(k) else composerChipsMap[k] = next
}

fun AppState.toggleComposerChip(sessionId: String?, chip: ComposerChip): Boolean {
    val exists = hasComposerChip(sessionId, chip.kind)
    if (exists) {
        val k = composerKey(sessionId)
        val next = composerChipsMap[k].orEmpty().filterNot { it.kind == chip.kind }
        if (next.isEmpty()) composerChipsMap.remove(k) else composerChipsMap[k] = next
    } else {
        addComposerChip(sessionId, chip)
    }
    return !exists
}

fun AppState.clearComposerChips(sessionId: String?) {
    composerChipsMap.remove(composerKey(sessionId))
}

internal fun AppState.consumeComposerTurnSpec(sessionId: String?, rawPrompt: String): Triple<String, Boolean, List<Pair<String, String>>> {
    val k = composerKey(sessionId)
    val chips = composerChipsMap.remove(k).orEmpty()
    val goalMode = chips.any { it.kind == "goal" }
    val modelsChip = chips.firstOrNull { it.kind == "models" }
    val multiModels = AppState.parseMultiModelPairs(modelsChip?.value.orEmpty())

    val zh = isZh()
    val prefixes = ArrayList<String>()
    chips.forEach { chip ->
        when (chip.kind) {
            "file" -> if (chip.value.isNotBlank()) {
                addPendingAttachment(chip.value, sessionId ?: currentSessionId)
                prefixes.add(if (zh) "【引用工作区文件：${chip.value}】" else "[Workspace File: ${chip.value}]")
            }
            "session" -> if (chip.value.isNotBlank()) prefixes.add(if (zh) "【引用了会话：${chip.value}】" else "[Referenced Session: ${chip.value}]")
            "turn" -> if (chip.value.isNotBlank()) prefixes.add(if (zh) "【引用了某一轮：${chip.value}】" else "[Referenced Turn: ${chip.value}]")
            "plan" -> prefixes.add(if (zh) "先列一份计划，等我确认再动手。" else "Draft a concise execution plan and wait for confirmation before mutating files.")
            "compact" -> prefixes.add(
                chip.value.ifBlank { if (zh) "压缩一下当前上下文，把较早的内容收拢成摘要，保留结论与关键事实。" else "Compact the conversation context into a concise summary preserving key decisions & facts." }
            )
        }
    }
    val cleanBody = rawPrompt.trim().removePrefix("/").trimStart()
        .takeIf { rawPrompt.trim().startsWith("/") } ?: rawPrompt.trim()
    val merged = (prefixes + listOfNotNull(cleanBody.takeIf { it.isNotBlank() })).joinToString("\n")
    return Triple(merged, goalMode, multiModels)
}

fun AppState.createWorktreeBranchForComposer(sessionId: String?) {
    val sid = sessionId ?: currentSessionId
    scope.launch {
        val wsInfo = workspaceInfoForSession(sid)
        val dir = app.workspaces.dirForWorkspace(wsInfo.id)
        val snap = withContext(Dispatchers.IO) {
            app.workspaces.withScope(wsInfo.id, sid) { app.workspaces.pullSafToMirrorIfNeeded() }
            app.runtimes.inspectGitRepo(dir)
        }
        if (!snap.isRepo) {
            val initOut = gitInitForSession(sid)
            if (!initOut.ok) {
                showToast(if (isZh()) "没能建隔离副本：${initOut.body.take(80)}" else "Failed to initialize branch: ${initOut.body.take(80)}")
                return@launch
            }
        }
        val branchName = "wt-${(System.currentTimeMillis() / 1000).toString(36)}"
        val out = gitCheckoutForSession(sid, branchName, create = true)
        if (out.ok) {
            showToast(if (isZh()) "已建好隔离副本分支：$branchName" else "Created isolated branch: $branchName")
        } else {
            showToast(if (isZh()) "没能建隔离副本：${out.body.take(80)}" else "Branch creation failed: ${out.body.take(80)}")
        }
    }
}

fun AppState.exportTurnMarkdownForComposer(sessionId: String?) {
    val sid = sessionId ?: currentSessionId
    val sess = app.sessions.get(sid)
    val zh = isZh()
    if (sess == null || sess.messages.isEmpty()) {
        showToast(if (zh) "当前会话还没有可导出的对话" else "Nothing to export in this session")
        return
    }
    val lastAssistantIdx = sess.messages.indexOfLast { it.role == "assistant" }
    val userBefore = if (lastAssistantIdx > 0) {
        sess.messages.subList(0, lastAssistantIdx).lastOrNull { it.role == "user" }
    } else null
    val lastAssistant = if (lastAssistantIdx >= 0) sess.messages[lastAssistantIdx] else null
    val md = buildString {
        append("# ").append(sess.title.ifBlank { if (zh) "Drawork 对话导出" else "Drawork Session Export" }).append("\n\n")
        if (userBefore != null && lastAssistant != null) {
            append(if (zh) "## 提问\n\n" else "## Prompt\n\n").append(userBefore.content).append("\n\n")
            append(if (zh) "## 回答\n\n" else "## Reply\n\n").append(lastAssistant.content).append("\n")
        } else {
            sess.messages.forEach { m ->
                val roleLabel = if (m.role == "user") (if (zh) "用户" else "User") else (if (zh) "助手" else "Assistant")
                append("## ").append(roleLabel).append("\n\n").append(m.content).append("\n\n")
            }
        }
    }
    scope.launch {
        val relPath = withContext(Dispatchers.IO) {
            val wsId = sess.workspaceId.ifBlank { activeWorkspace.id }
            val slug = HarnessCore.safeName(sess.title, "session")
            val rel = "exports/${slug}_${System.currentTimeMillis() / 1000}.md"
            app.workspaces.withScope(wsId, sid) {
                app.workspaces.pullSafToMirrorIfNeeded()
                val f = java.io.File(app.workspaces.dirForWorkspace(wsId), rel)
                f.parentFile?.mkdirs()
                f.writeText(md, Charsets.UTF_8)
                app.workspaces.syncMirrorToSafSince(System.currentTimeMillis() - 2000)
            }
            rel
        }
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Drawork Markdown", md))
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        showToast(if (zh) "已导出到工作区 $relPath 并复制到剪贴板" else "Exported $relPath & copied to clipboard")
    }
}

fun AppState.sendPromptFromSessions(rawPrompt: String) {
    val (merged, goalMode, multiModels) = consumeComposerTurnSpec(null, rawPrompt)
    val capturedAttaches = takePendingAttachments(currentSessionId)
    if (merged.isBlank() && capturedAttaches.isEmpty()) return
    val s = createNewSession(openThread = true)
    sendMessage(s.id, merged, goalMode = goalMode, multiModels = multiModels, explicitAttachments = capturedAttaches)
}

fun AppState.queueOrSendMessage(sessionId: String, rawText: String) {
    val (merged, goalMode, multiModels) = consumeComposerTurnSpec(sessionId, rawText)
    val capturedAttaches = pendingAttachmentsFor(sessionId)
    if (merged.isBlank() && capturedAttaches.isEmpty()) return
    if (isSessionRunning(sessionId)) {
        val steerBody = buildString {
            append(merged)
            if (capturedAttaches.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append("[Attached files: ").append(capturedAttaches.joinToString(", ")).append("]")
            }
        }
        if (steerBody.isNotBlank() && steerActiveTurn(sessionId, steerBody)) {
            takePendingAttachments(sessionId)
            return
        }
        val taken = takePendingAttachments(sessionId)
        val curTurns = sessionQueuedTurns[sessionId].orEmpty() + QueuedComposerTurn(merged, goalMode, multiModels, taken)
        sessionQueuedTurns[sessionId] = curTurns
        sessionQueues[sessionId] = curTurns.map { it.text.ifBlank { "[${it.attachments.size} attachment(s)]" } }
        showToast("Queued (${curTurns.size})")
    } else if (runningSessionIds.size >= maxConcurrentTurns) {
        val taken = takePendingAttachments(sessionId)
        val curTurns = sessionQueuedTurns[sessionId].orEmpty() + QueuedComposerTurn(merged, goalMode, multiModels, taken)
        sessionQueuedTurns[sessionId] = curTurns
        sessionQueues[sessionId] = curTurns.map { it.text.ifBlank { "[${it.attachments.size} attachment(s)]" } }
        if (!slotWaitQueue.contains(sessionId)) slotWaitQueue.addLast(sessionId)
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Concurrency limit (${runningSessionIds.size}/$maxConcurrentTurns) — queued" else "当前并发已满 (${runningSessionIds.size}/$maxConcurrentTurns)，已自动排队")
    } else {
        sendMessage(sessionId, merged, goalMode = goalMode, multiModels = multiModels)
    }
}

fun AppState.removeQueuedPrompt(sessionId: String, idx: Int) {
    val curTurns = sessionQueuedTurns[sessionId].orEmpty().toMutableList()
    if (idx in curTurns.indices) {
        curTurns.removeAt(idx)
        if (curTurns.isEmpty()) {
            sessionQueuedTurns.remove(sessionId)
            sessionQueues.remove(sessionId)
            slotWaitQueue.remove(sessionId)
        } else {
            sessionQueuedTurns[sessionId] = curTurns
            sessionQueues[sessionId] = curTurns.map { it.text.ifBlank { "[${it.attachments.size} attachment(s)]" } }
        }
    }
}


fun AppState.stopTurn(sessionId: String = currentSessionId, drainSlot: Boolean = true) {
    val zh = com.dra.app.ui.S.lang(ctx) != "en"
    val snapLive = liveOf(sessionId)
    val sessSnap = app.sessions.get(sessionId)
    val targetWsId = sessSnap?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    val stoppedTurnId = snapLive.currentTurnId
    val stoppedBackendId = snapLive.turnBackendId.ifBlank { activeBackendForSession(sessionId).wireId }
    val stoppedModelLabel = snapLive.turnModelLabel
    val streamedContent = snapLive.streamingText
    val streamedReasoning = snapLive.streamingReasoning
    val streamedSteps = sessSnap?.steps.orEmpty()
        .filter { stoppedTurnId.isNotBlank() && it.turnId == stoppedTurnId }
        .ifEmpty { snapLive.currentTurnSteps }
    val hadActiveTurn = snapLive.running || stoppedTurnId.isNotBlank()

    // C-14 / P0-1: bump generation before aborting so late callbacks from the cancelled turn cannot mutate state.
    val stoppedGen = nextTurnGeneration(sessionId)

    app.harness.abort(sessionId)
    app.backends.abortTurn(sessionId)
    app.gateway.cancelSession(sessionId)
    app.gateway.cancelPrefix("${sessionId}::")
    PhoneHttp.cancelTag(sessionId)
    PhoneHttp.cancelTagPrefix("${sessionId}::")

    // Transition active KernelTask for this session to PAUSED so one-tap Continue can resume cleanly.
    app.kernelTasks.listAll()
        .filter { it.sessionId == sessionId && it.state == KernelTaskState.RUNNING }
        .forEach { t ->
            app.kernelTasks.transition(t.id, KernelTaskState.PAUSED)
        }
    refreshKernelTasks()

    val rawTurnChanges = if (hadActiveTurn) app.workspaces.takeTurnChanges(sessionId) else emptyList()
    val hasPartialToPersist = hadActiveTurn && (
        streamedContent.isNotBlank() ||
            streamedReasoning.isNotBlank() ||
            streamedSteps.isNotEmpty() ||
            rawTurnChanges.isNotEmpty()
        )

    // Persist partial assistant message synchronously in memory BEFORE flipping running=false so an immediate
    // follow-up sendMessage()/continuePausedTurn() sees exact chronological history [U1, A1_stopped, U2, A2].
    if (hasPartialToPersist) {
        val effTurnId = stoppedTurnId.ifBlank { "stopped_${System.currentTimeMillis()}" }
        val changedFiles = rawTurnChanges.map { tc ->
            TurnFileChange(
                path = tc.path,
                op = when (tc.status) {
                    "A" -> "create"
                    "D" -> "delete"
                    else -> "modify"
                },
                adds = tc.additions,
                dels = tc.deletions,
                diffText = tc.diffText
            )
        }
        val stoppedBody = AppState.buildFinalReplyText(
            content = streamedContent,
            reasoning = streamedReasoning,
            error = "",
            wasPaused = true,
            steps = streamedSteps,
            zh = zh
        )
        val stoppedMsgId = "a_stop_${System.currentTimeMillis()}"
        val stoppedMsg = ChatMessage(
            id = stoppedMsgId,
            role = "assistant",
            content = stoppedBody,
            reasoning = streamedReasoning,
            fileChanges = changedFiles,
            steps = streamedSteps,
            checkpointId = "",
            backendId = stoppedBackendId,
            modelLabel = stoppedModelLabel
        )
        app.sessions.update(sessionId) { cur ->
            cur.copy(messages = cur.messages + stoppedMsg)
        }
        refreshSessions()
        scope.launch {
            val savedCp = if (rawTurnChanges.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    app.checkpoints.saveFromTrackedChanges(effTurnId, sessionId, targetWsId, rawTurnChanges)
                }
            } else null
            withContext(Dispatchers.IO) {
                if (savedCp != null) {
                    app.sessions.update(sessionId) { cur ->
                        cur.copy(messages = cur.messages.map { m -> if (m.id == stoppedMsgId) m.copy(checkpointId = savedCp.id) else m })
                    }
                }
                app.sessions.flushNow()
            }
            refreshSessions()
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        }
    }

    updateLive(sessionId) { cur ->
        val vp = cur.videoProgress
        val nextVp = if (vp?.state == "running") {
            vp.copy(state = "error", stageLabel = if (zh) "已停止" else "Stopped")
        } else vp
        cur.copy(
            pausedByStop = true,
            running = false,
            videoProgress = nextVp,
            pendingSteers = emptyList(),
            streamingText = "",
            streamingReasoning = "",
            currentTurnId = "",
            currentTurnSteps = emptyList(),
            streamFirstTokAt = 0L,
            streamEstTokens = 0,
            streamGenMs = 0L,
            turnBackendId = "",
            turnModelLabel = ""
        )
    }

    if (!anyRunning) {
        LocalRunService.stop(ctx)
        IslandOverlayService.hide(ctx)
    } else {
        LocalRunService.stopSession(ctx, sessionId)
    }
    resolveApproval(ApprovalOutcome.DENY, sessionId)
    resolveQuestion("Cancelled", sessionId)
    if (drainSlot) {
        drainNextQueuedSlot(sessionId, drainSameSession = false, drainWaitQueue = true)
    }
}

fun AppState.continuePausedTurn(sessionId: String) {
    updateLive(sessionId) { it.copy(pausedByStop = false) }
    val resumable = recoverableKernelTaskFor(sessionId)
    if (resumable != null) {
        resumeKernelTask(resumable.id)
        return
    }
    val prompt = if (com.dra.app.ui.S.lang(ctx) == "en") "Please continue from where you stopped." else "请继续完成刚才中断的任务。"
    sendMessage(sessionId, prompt)
}

fun AppState.retryFromMessage(sessionId: String, msgIdx: Int) {
    if (isSessionRunning(sessionId)) return
    val s = app.sessions.get(sessionId) ?: return
    if (msgIdx !in s.messages.indices) return
    var targetUserIdx = msgIdx
    while (targetUserIdx >= 0 && s.messages[targetUserIdx].role != "user") targetUserIdx--
    if (targetUserIdx < 0) return
    val promptText = s.messages[targetUserIdx].content
    app.sessions.update(sessionId) { cur ->
        cur.copy(messages = cur.messages.take(targetUserIdx))
    }
    refreshSessions()
    sendMessage(sessionId, promptText)
}

fun AppState.forkAtMessage(sessionId: String, msgIdx: Int) {
    val s = app.sessions.get(sessionId) ?: return
    val sliced = s.messages.take((msgIdx + 1).coerceAtMost(s.messages.size))
    val forked = app.sessions.create("${s.title.take(28)} (Fork)", s.mode, workspaceId = s.workspaceId.ifBlank { activeWorkspace.id })
    app.sessions.update(forked.id) {
        it.copy(
            messages = sliced,
            reserves = s.reserves,
            workspaceId = s.workspaceId.ifBlank { activeWorkspace.id },
            backendId = s.backendId,
            backendModelId = s.backendModelId
        )
    }
    if (s.backendId.isNotBlank()) {
        sessionBackendOverrides[forked.id] = OfficialBackendId.fromWireId(s.backendId) to s.backendModelId
    }
    refreshSessions()
    currentSessionId = forked.id
    navigate(Route.Thread(forked.id))
}

fun AppState.toggleProcessInline() {
    showProcessInline = !showProcessInline
    uiPrefs.edit().putBoolean("show_process_inline", showProcessInline).apply()
}

fun AppState.toggleThinkingInline() {
    showThinkingInline = !showThinkingInline
    uiPrefs.edit().putBoolean("show_thinking_inline", showThinkingInline).apply()
}

fun AppState.addReserveFile(sessionId: String, name: String) {
    app.sessions.update(sessionId) { cur ->
        if (name in cur.reserves) cur else cur.copy(reserves = cur.reserves + name)
    }
    refreshSessions()
}

fun AppState.removeReserveFile(sessionId: String, name: String) {
    app.sessions.update(sessionId) { cur -> cur.copy(reserves = cur.reserves - name) }
    refreshSessions()
}

internal fun AppState.cleanImmediateTitle(raw: String): String {
    val vids = HarnessCore.extractVideoUrls(raw)
    val withoutUrls = raw.replace(Regex("""https?://\S+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (withoutUrls.length >= 4) return withoutUrls.take(26)
    if (vids.isNotEmpty()) {
        val plat = HarnessCore.detectVideoPlatform(vids.first()).ifBlank { "视频" }
        return if (com.dra.app.ui.S.lang(ctx) == "en") "Analyze $plat video" else "拆解 · $plat"
    }
    return raw.trim().take(26).ifBlank { if (com.dra.app.ui.S.lang(ctx) == "en") "New Session" else "新会话" }
}

internal fun AppState.upgradeTitleWithLlmIfNeeded(
    sid: String,
    endpoint: LlmEndpointConfig,
    userText: String,
    assistantText: String
) {
    val cur = app.sessions.get(sid) ?: return
    val userTurns = cur.messages.count { it.role == "user" }
    if (userTurns != 1 || assistantText.startsWith("Error:")) return
    val genericPrefix = cur.title.startsWith("拆解 ·") || cur.title.startsWith("Analyze ") ||
        cur.title == "新会话" || cur.title == "New Session" || cur.title == cleanImmediateTitle(userText)
    if (!genericPrefix) return
    val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "English" else "简体中文"
    scope.launch(Dispatchers.IO) {
        val promptMsgs = listOf(
            mapOf("role" to "system", "content" to "Generate a concise 6-14 character conversation title in $lang summarizing the user's intent. Output ONLY the title, no quotes, no punctuation."),
            mapOf("role" to "user", "content" to "User: ${userText.take(220)}\nAssistant: ${assistantText.take(220)}")
        )
        val titleResp = app.gateway.streamChat(
            endpointUrl = endpoint.url,
            bearerOrKey = endpoint.apiKeyOrBearer,
            protocol = endpoint.protocol,
            modelId = endpoint.modelId,
            messages = promptMsgs,
            tools = emptyList(),
            maxTokens = 32,
            deviceId = endpoint.deviceId,
            onTextDelta = {},
            onReasoningDelta = {},
            fallbackUrl = endpoint.fallbackUrl,
            cancelKey = "title_$sid"
        )
        val cleaned = titleResp.content.trim()
            .replace(Regex("""["'“”《》【】「」`#\n\r]"""), "")
            .trim()
            .take(24)
        if (cleaned.length >= 2) {
            app.sessions.update(sid) { s ->
                val stillGeneric = s.title == cur.title
                if (stillGeneric) s.copy(title = cleaned) else s
            }
            scope.launch { refreshSessions() }
        }
    }
}

