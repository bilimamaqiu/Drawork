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

// ── Market / Skills / MCP / Memory / KB ───────────────────────────────────
fun AppState.importMarketPlugin(source: String, onDone: (ToolOutput) -> Unit) {
    scope.launch {
        showToast(if (isZh()) "正在检索插件清单…" else "Fetching plugin manifest…")
        val out = withContext(Dispatchers.IO) { app.market.importFromUrlOrRepo(source) }
        skills = app.skills.list()
        mcpServers = app.mcp.allStates()
        marketNonce++
        showToast(out.step)
        onDone(out)
    }
}

fun AppState.removeCustomMarketEntry(id: String) {
    app.market.removeCustomEntry(id)
    marketNonce++
    showToast(if (isZh()) "已从市场移除自定义条目" else "Removed custom market entry")
}

fun AppState.installMarketEntry(entry: MarketEntry) {
    if (marketInstalling.containsKey(entry.id)) return
    marketInstalling[entry.id] = MarketInstallState(
        entryId = entry.id,
        title = entry.title,
        phase = "resolve",
        progress = 0.08f,
        note = if (isZh()) "正在准备安装「${entry.title}」…" else "Preparing ${entry.displayTitle(false)}…"
    )
    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    scope.launch {
        val out = withContext(Dispatchers.IO) {
            app.market.installWithProgress(entry) { phase, pct, note ->
                mainHandler.post {
                    marketInstalling[entry.id] = MarketInstallState(
                        entryId = entry.id,
                        title = entry.title,
                        phase = phase,
                        progress = pct,
                        note = note,
                        error = if (phase == "error") note else ""
                    )
                }
            }
        }
        skills = app.skills.list()
        mcpServers = app.mcp.allStates()
        marketNonce++
        marketInstalling[entry.id] = MarketInstallState(
            entryId = entry.id,
            title = entry.title,
            phase = if (out.ok) "done" else "error",
            progress = if (out.ok) 1f else 0f,
            note = out.step,
            error = if (out.ok) "" else out.body
        )
        showToast(out.step)
        delay(if (out.ok) 900L else 4500L)
        marketInstalling.remove(entry.id)
    }
}

fun AppState.uninstallMarketEntry(entry: MarketEntry) {
    if (marketInstalling.containsKey(entry.id)) return
    marketInstalling[entry.id] = MarketInstallState(
        entryId = entry.id,
        title = entry.title,
        phase = "uninstall",
        progress = 0.45f,
        note = if (isZh()) "正在卸载「${entry.title}」…" else "Removing ${entry.displayTitle(false)}…"
    )
    scope.launch {
        val out = withContext(Dispatchers.IO) { app.market.uninstall(entry) }
        skills = app.skills.list()
        mcpServers = app.mcp.allStates()
        marketNonce++
        marketInstalling[entry.id] = MarketInstallState(
            entryId = entry.id,
            title = entry.title,
            phase = if (out.ok) "done" else "error",
            progress = if (out.ok) 1f else 0f,
            note = out.step,
            error = if (out.ok) "" else out.body
        )
        showToast(out.step)
        delay(650L)
        marketInstalling.remove(entry.id)
    }
}

fun AppState.toggleSkill(id: String, enabled: Boolean) {
    app.skills.setEnabled(id, enabled)
    skills = app.skills.list()
}

fun AppState.saveCustomSkill(name: String, desc: String, body: String) {
    app.skills.saveSkill(name, name, desc, body)
    skills = app.skills.list()
}

fun AppState.deleteSkill(id: String) {
    app.skills.deleteSkill(id)
    skills = app.skills.list()
}

fun AppState.addMcpServer(name: String, url: String) {
    app.mcp.addServer(McpServerConfig("", name.trim().ifBlank { url }, "http", url.trim(), enabled = true))
    mcpServers = app.mcp.allStates()
}

fun AppState.connectMcpServer(id: String) {
    scope.launch {
        val res = withContext(Dispatchers.IO) { app.mcp.connectAndDiscover(id) }
        mcpServers = app.mcp.allStates()
        showToast(if (res.status == "ready") "MCP connected (${res.tools.size} tools)" else res.error)
    }
}

fun AppState.toggleMcpServer(id: String, enabled: Boolean) {
    app.mcp.setEnabled(id, enabled)
    mcpServers = app.mcp.allStates()
    if (enabled) connectMcpServer(id)
}

fun AppState.addLocalMcpPreset(presetId: String) {
    scope.launch {
        val res = withContext(Dispatchers.IO) { app.mcp.addPreset(presetId) }
        mcpServers = app.mcp.allStates()
        if (res != null) {
            showToast("MCP ready (${res.tools.size} tools)")
        }
    }
}

fun AppState.removeMcpServer(id: String) {
    app.mcp.removeServer(id)
    mcpServers = app.mcp.allStates()
}

fun AppState.saveMemory(title: String, content: String, pinned: Boolean) {
    app.memory.saveMemory(title, content, pinned = pinned)
    memories = app.memory.all()
}

fun AppState.toggleMemoryPin(id: String) {
    app.memory.togglePin(id)
    memories = app.memory.all()
}

fun AppState.deleteMemory(id: String) {
    app.memory.deleteMemory(id)
    memories = app.memory.all()
}

// ── BYOK & Models ─────────────────────────────────────────────────────────
fun AppState.selectModel(providerId: String, modelId: String) {
    val pid = providerId.trim()
    val mid = modelId.trim()
    activeProviderId = pid
    activeModelId = mid
    app.byok.setActiveSelection(pid, mid)
}

fun AppState.saveEffort(level: String) {
    effortLevel = level
    app.byok.setEffortLevel(level)
}

fun AppState.saveTokenLimits(maxTok: Int, maxCtx: Int) {
    maxTokensOverride = maxTok
    maxContextOverride = maxCtx
    app.byok.setMaxTokensOverride(maxTok)
    app.byok.setMaxContextOverride(maxCtx)
}

fun AppState.upsertByokProvider(p: ByokProvider) {
    app.byok.upsertProvider(p, keepExistingKeyIfBlank = true)
    byokProviders = app.byok.listProviders()
    if (activeProviderId.isBlank() || activeModelId.isBlank()) {
        if ((p.hasKey || p.isLocalNoKey) && p.models.isNotEmpty()) {
            selectByokModel(p.id, p.models.first())
        }
    }
}

fun AppState.deleteByokProvider(id: String) {
    app.byok.deleteProvider(id)
    byokProviders = app.byok.listProviders()
    if (activeProviderId == id) {
        val next = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
        if (next != null) selectByokModel(next.id, next.models.first())
        else selectModel("", "")
    }
}

// ── Jobs / Subagents / Diag ───────────────────────────────────────────────

fun AppState.startQuickJob(cmd: String, sessionId: String = currentSessionId) {
    if (cmd.isBlank()) return
    val s = app.sessions.get(sessionId)
    val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    app.workspaces.withScope(wsId, sessionId) {
        app.runtimes.startJob(mapOf("cmd" to cmd), sessionId)
    }
    jobs = app.runtimes.listJobs()
}

fun AppState.killJob(id: String) {
    app.runtimes.jobKillTool(mapOf("id" to id))
    jobs = app.runtimes.listJobs()
}

fun AppState.refreshBgJobs() {
    jobs = app.runtimes.listJobs()
    subagents = app.harness.allSubagents()
}

fun AppState.spawnManualSubagent(
    role: String,
    prompt: String,
    sessionId: String = currentSessionId,
    name: String = ""
) {
    val ep = resolveEndpointConfig().getOrNull() ?: return showToast(
        if (isZh()) "请先在设置中导入个人 API Key" else "Import your personal API key in Models first"
    )
    val s = app.sessions.get(sessionId)
    val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    val subName = name.trim().ifBlank { role.trim().ifBlank { if (isZh()) "子智能体" else "Subagent" } }
    val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "en" else "zh"
    scope.launch {
        showToast(if (isZh()) "子智能体「$subName」已启动…" else "Subagent \"$subName\" started…")
        withContext(Dispatchers.IO) {
            app.workspaces.withScope(wsId, sessionId) {
                app.harness.dispatchTool(
                    "subagent_start",
                    mapOf("name" to subName, "role" to role, "prompt" to prompt),
                    ep,
                    lang,
                    object : HarnessCallbacks {
                        override fun currentTier() = tier
                        override fun isDesktopPaired() = false
                        override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) =
                            ToolOutput(false, "Desktop relay disabled", "On-device execution only.")
                        override fun requestApproval(req: PendingApproval) = requestApprovalSync(sessionId, req)
                        override fun askUserQuestion(question: String) = askUserQuestionSync(sessionId, question)
                        override fun askUserQuestionRequest(req: com.dra.app.harness.UserQuestionRequest) = askUserQuestionRequestSync(sessionId, req)
                        override fun onTodosUpdated(todos: List<SessionTodo>) {}
                        override fun onSubagentUpdated(records: List<SubagentRecord>) {
                            scope.launch {
                                subagents = records
                                persistSubagentsToSessions(records)
                                fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                            }
                        }
                        override fun onProcessStep(step: ProcessStep) {}
                        override fun onStreamDelta(textChunk: String) {}
                        override fun onReasoningDelta(reasonChunk: String) {}
                    },
                    sessionId
                )
            }
        }
        subagents = app.harness.allSubagents()
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    }
}

fun AppState.stopSubagent(subId: String) {
    val targetSid = app.harness.getSubagent(subId)?.sessionId?.takeIf { it.isNotBlank() }
    app.harness.abortSubagent(subId)
    if (targetSid != null) {
        resolveApproval(ApprovalOutcome.DENY, targetSid)
        resolveQuestion("Cancelled", targetSid)
    }
    subagents = app.harness.allSubagents()
    showToast(if (isZh()) "已请求停止子智能体" else "Requested subagent stop")
}

fun AppState.messageSubagent(subId: String, message: String) {
    val clean = message.trim()
    if (clean.isBlank()) return
    val existing = app.harness.getSubagent(subId) ?: return showToast(if (isZh()) "未找到该子智能体" else "Subagent not found")
    val ep = resolveEndpointConfig().getOrNull() ?: return showToast(
        if (isZh()) "请先在设置中导入个人 API Key" else "Import your personal API key in Models first"
    )
    val sid = existing.sessionId.ifBlank { currentSessionId }
    val s = app.sessions.get(sid)
    val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    val lang = if (com.dra.app.ui.S.lang(ctx) == "en") "en" else "zh"
    scope.launch {
        withContext(Dispatchers.IO) {
            app.workspaces.withScope(wsId, sid) {
                app.harness.dispatchTool(
                    "subagent_send",
                    mapOf("id" to subId, "message" to clean),
                    ep,
                    lang,
                    object : HarnessCallbacks {
                        override fun currentTier() = tier
                        override fun isDesktopPaired() = false
                        override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) =
                            ToolOutput(false, "Desktop relay disabled", "On-device execution only.")
                        override fun requestApproval(req: PendingApproval) = requestApprovalSync(sid, req)
                        override fun askUserQuestion(question: String) = askUserQuestionSync(sid, question)
                        override fun askUserQuestionRequest(req: com.dra.app.harness.UserQuestionRequest) = askUserQuestionRequestSync(sid, req)
                        override fun onTodosUpdated(todos: List<SessionTodo>) {}
                        override fun onSubagentUpdated(records: List<SubagentRecord>) {
                            scope.launch {
                                subagents = records
                                persistSubagentsToSessions(records)
                                fileChanges = app.workspaces.getChanges(activeWorkspace.id)
                            }
                        }
                        override fun onProcessStep(step: ProcessStep) {}
                        override fun onStreamDelta(textChunk: String) {}
                        override fun onReasoningDelta(reasonChunk: String) {}
                    },
                    sid
                )
            }
        }
        subagents = app.harness.allSubagents()
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    }
}

fun AppState.workspaceDirForSession(sessionId: String): java.io.File {
    val s = app.sessions.get(sessionId)
    val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    return app.workspaces.dirForWorkspace(wsId)
}

fun AppState.workspaceInfoForSession(sessionId: String): WorkspaceInfo {
    val s = app.sessions.get(sessionId)
    val wsId = s?.workspaceId?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    return app.workspaces.infoForWorkspace(wsId)
}

suspend fun AppState.inspectGitForSession(sessionId: String): EngineRuntimes.GitRepoSnapshot = withContext(Dispatchers.IO) {
    val dir = workspaceDirForSession(sessionId)
    app.workspaces.withScope(workspaceInfoForSession(sessionId).id, sessionId) {
        app.workspaces.pullSafToMirrorIfNeeded()
    }
    app.runtimes.inspectGitRepo(dir)
}

suspend fun AppState.gitInitForSession(sessionId: String): ToolOutput = withContext(Dispatchers.IO) {
    val wsInfo = workspaceInfoForSession(sessionId)
    val dir = app.workspaces.dirForWorkspace(wsInfo.id)
    app.workspaces.withScope(wsInfo.id, sessionId) {
        val t0 = System.currentTimeMillis()
        app.runtimes.initGitRepo(dir).also { app.workspaces.syncMirrorToSafSince(t0) }
    }
}

suspend fun AppState.gitCommitForSession(sessionId: String, message: String): ToolOutput = withContext(Dispatchers.IO) {
    val wsInfo = workspaceInfoForSession(sessionId)
    val dir = app.workspaces.dirForWorkspace(wsInfo.id)
    app.workspaces.withScope(wsInfo.id, sessionId) {
        val t0 = System.currentTimeMillis()
        app.runtimes.commitGitRepo(dir, message).also { app.workspaces.syncMirrorToSafSince(t0) }
    }
}

suspend fun AppState.gitCheckoutForSession(sessionId: String, branch: String, create: Boolean = false): ToolOutput = withContext(Dispatchers.IO) {
    val wsInfo = workspaceInfoForSession(sessionId)
    val dir = app.workspaces.dirForWorkspace(wsInfo.id)
    app.workspaces.withScope(wsInfo.id, sessionId) {
        val t0 = System.currentTimeMillis()
        app.runtimes.checkoutGitBranch(dir, branch, create).also { app.workspaces.syncMirrorToSafSince(t0) }
    }
}

fun AppState.runSelfCheck() {
    diagBusy = true
    scope.launch {
        val rep = withContext(Dispatchers.IO) { app.runtimes.runLiveSelfCheck() }
        diagReport = rep
        if (autoAdaptEnv) {
            applyAdaptiveRecommendation(rep.recommendedEnv)
        }
        diagBusy = false
    }
}

fun AppState.applyAdaptiveRecommendation(rec: EngineRuntimes.AdaptiveEnvProfile?) {
    if (rec == null) return
    EngineRuntimes.applyAdaptiveEnv(rec)
    maxConcurrentTurns = rec.recommendedConcurrency.coerceIn(1, 6)
    adaptiveShellTimeoutSec = (rec.shellTimeoutMs / 1000L).toInt().coerceIn(5, 120)
    adaptiveScriptTimeoutSec = (rec.scriptTimeoutMs / 1000L).toInt().coerceIn(10, 180)
    uiPrefs.edit()
        .putInt("max_conc_turns", maxConcurrentTurns)
        .putInt("adapt_shell_sec", adaptiveShellTimeoutSec)
        .putInt("adapt_script_sec", adaptiveScriptTimeoutSec)
        .apply()
}

fun AppState.setAutoAdaptEnvEnabled(enabled: Boolean) {
    autoAdaptEnv = enabled
    uiPrefs.edit().putBoolean("auto_adapt_env", enabled).apply()
    if (enabled) {
        diagReport?.recommendedEnv?.let {
            applyAdaptiveRecommendation(it)
            showToast(if (isZh()) "已自动匹配并应用硬件推荐环境" else "Applied adaptive hardware profile")
        } ?: runSelfCheck()
    }
}

fun AppState.updateRuntimeTimeouts(shellSec: Int, scriptSec: Int) {
    val sh = shellSec.coerceIn(5, 120)
    val sc = scriptSec.coerceIn(10, 180)
    adaptiveShellTimeoutSec = sh
    adaptiveScriptTimeoutSec = sc
    EngineRuntimes.activeShellTimeoutMs = sh * 1000L
    EngineRuntimes.activeScriptTimeoutMs = sc * 1000L
    uiPrefs.edit()
        .putInt("adapt_shell_sec", sh)
        .putInt("adapt_script_sec", sc)
        .apply()
}

fun AppState.refreshProxyStatus() {
    scope.launch {
        val label = withContext(Dispatchers.IO) {
            PhoneHttp.resolveProxyConfig()
            PhoneHttp.detectedProxyLabel()
        }
        activeProxyLabel = label
    }
}

fun AppState.updateProxyConfig(mode: String, host: String, port: Int) {
    val m = mode.trim().lowercase().ifBlank { "auto" }
    val h = host.trim()
    val p = port.coerceIn(1, 65535)
    proxyPrefs.edit()
        .putString("mode", m)
        .putString("host", h)
        .putInt("port", p)
        .apply()
    proxyMode = m
    proxyHost = h
    proxyPort = p
    PhoneHttp.invalidateProxyCache()
    refreshProxyStatus()
}

fun AppState.testProxyAndOverseas(onDone: (String) -> Unit) {
    scope.launch {
        val msg = withContext(Dispatchers.IO) {
            PhoneHttp.invalidateProxyCache()
            val cfg = PhoneHttp.resolveProxyConfig()
            val label = PhoneHttp.detectedProxyLabel()
            val yt = app.net.fastLookVideo("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
            val tk = app.net.fastLookVideo("https://www.tiktok.com/@tiktok/video/7106594312292453675")
            val zh = isZh()
            buildString {
                append(if (zh) "代理路径: " else "Proxy route: ").append(
                    when {
                        label.isNotBlank() -> label
                        cfg != null -> cfg.second
                        else -> if (zh) "直连 (未探测到系统或本地代理)" else "Direct (no system/local proxy detected)"
                    }
                )
                append("\nYouTube: ").append(if (yt.ok) "✅ ${yt.title.take(36)} (${yt.source}, ${yt.ms}ms)" else "❌ ${yt.error.take(64)}")
                append("\nTikTok: ").append(if (tk.ok) "✅ ${tk.title.take(36)} (${tk.source}, ${tk.ms}ms)" else "❌ ${tk.error.take(64)}")
            }
        }
        activeProxyLabel = PhoneHttp.detectedProxyLabel()
        onDone(msg)
    }
}

fun AppState.clearAllLocalData() {
    app.sessions.wipeAll()
    app.workspaces.clearAll()
    app.memory.clearAll()
    TurnsLedger.wipe()
    CustomConnectorEngine.wipeAll(ctx)
    // Wipe Drule state/backups, spaces, checkpoints, voice temp audio, and crash logs thoroughly.
    app.drule.update { DruleState() }
    runCatching {
        listOf("drule", "checkpoints", "voice", "crash_logs", "spaces", "agent_spaces").forEach { dirName ->
            val d = java.io.File(ctx.filesDir, dirName)
            if (d.isDirectory) d.listFiles()?.forEach { f -> runCatching { f.deleteRecursively() } }
        }
        ctx.cacheDir?.listFiles()?.forEach { f -> runCatching { f.deleteRecursively() } }
        uiPrefs.edit().clear().apply()
    }
    refreshSessions()
    refreshDrule()
    fileChanges = emptyList()
    memories = emptyList()
    kbDocs = emptyList()
    showToast(if (isZh()) "已彻底清空本地会话、工作区、记忆、Drule、快照与缓存" else "Cleared all local sessions, files, memories, Drule & caches")
}

// ── Skill SDK Ecosystem ───────────────────────────────────────────────────
fun AppState.refreshSdkSkills() {
    sdkSkills = app.skillSdk.listPackages()
}

fun AppState.installSampleSdkSkill() {
    scope.launch {
        val res = withContext(Dispatchers.IO) {
            val zip = app.skillSdk.buildSampleSdkZip()
            app.skillSdk.installFromZipBytes(zip, requireReviewPrompt = true)
        }
        refreshSdkSkills()
        res.onSuccess {
            showToast(if (isZh()) "已导入 Skill SDK 包：${it.displayName(true)}，请确认权限后启用" else "Imported Skill SDK: ${it.displayName(false)}. Review permissions to enable.")
        }.onFailure { e ->
            showToast(e.message ?: if (isZh()) "导入失败" else "Import failed")
        }
    }
}

fun AppState.exportSampleSdkToWorkspace() {
    scope.launch {
        val outPath = withContext(Dispatchers.IO) {
            val zip = app.skillSdk.buildSampleSdkZip()
            val rel = "drawork-skill-template.zip"
            val ok = app.workspaces.nodeFor(rel)?.putBytes(zip, append = false) == true
            if (ok) rel else ""
        }
        if (outPath.isNotBlank()) {
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            showToast(if (isZh()) "已导出 SDK 模板包至工作区：$outPath" else "Exported SDK template to workspace: $outPath")
        } else {
            showToast(if (isZh()) "导出 SDK 模板失败" else "Failed exporting SDK template")
        }
    }
}

fun AppState.importSdkPackageFromManifestOrUri(inputRaw: String) {
    val clean = inputRaw.trim()
    if (clean.isBlank()) return
    scope.launch {
        val res = withContext(Dispatchers.IO) {
            when {
                clean.startsWith("{") -> app.skillSdk.installFromManifestJson(clean, requireReviewPrompt = true)
                clean.startsWith("http://", true) || clean.startsWith("https://", true) -> {
                    val dl = PhoneHttp.call(clean, readTimeoutMs = 15_000)
                    if (!dl.ok || dl.bytes.isEmpty()) Result.failure(IllegalStateException(dl.err.ifBlank { "HTTP ${dl.code}" }))
                    else if (clean.lowercase().endsWith(".zip")) app.skillSdk.installFromZipBytes(dl.bytes, requireReviewPrompt = true)
                    else app.skillSdk.installFromManifestJson(String(dl.bytes, Charsets.UTF_8), requireReviewPrompt = true)
                }
                else -> {
                    val node = app.workspaces.nodeFor(clean)
                    val b = node?.bytes()
                    if (b == null || b.isEmpty()) Result.failure(IllegalStateException("File not found: $clean"))
                    else if (clean.lowercase().endsWith(".zip")) app.skillSdk.installFromZipBytes(b, requireReviewPrompt = true)
                    else app.skillSdk.installFromManifestJson(String(b, Charsets.UTF_8), requireReviewPrompt = true)
                }
            }
        }
        refreshSdkSkills()
        res.onSuccess {
            showToast(if (isZh()) "已导入 Skill SDK：${it.displayName(true)}" else "Imported Skill SDK: ${it.displayName(false)}")
        }.onFailure { e ->
            showToast(e.message ?: "Skill SDK import failed")
        }
    }
}

fun AppState.toggleSdkSkill(skillId: String, enabled: Boolean, markReviewed: Boolean = false) {
    app.skillSdk.setPackageEnabled(skillId, enabled, reviewed = if (markReviewed) true else null)
    refreshSdkSkills()
    if (markReviewed) {
        showToast(if (isZh()) "权限已确认并启用该 Skill SDK 包" else "Permissions approved & Skill SDK enabled")
    }
}

fun AppState.deleteSdkSkill(skillId: String) {
    app.skillSdk.deletePackage(skillId)
    refreshSdkSkills()
    showToast(if (isZh()) "已移除 Skill SDK 包" else "Removed Skill SDK package")
}

