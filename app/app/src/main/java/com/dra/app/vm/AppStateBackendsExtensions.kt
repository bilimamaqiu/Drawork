package com.dra.app.vm

import com.dra.app.data.local.ChatMessage
import com.dra.app.harness.BackendClientState
import com.dra.app.harness.OfficialBackendId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun AppState.refreshBackendsProbe() {
    scope.launch(Dispatchers.IO) {
        val probe = app.backends.probeEnvironment()
        val adbSt = app.wirelessAdb.status()
        app.backends.refreshCodexAccountAndModels()
        app.backends.refreshDshAccountAndModels()
        app.backends.refreshAntigravityAccountAndModels()
        app.backends.refreshClaudeAccountAndModels()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendProbe = probe
            wirelessAdbStatus = adbSt
            backendStates = snap
        }
    }
}

fun AppState.probeWirelessAdbLoopback(customPort: Int = 0, onDone: ((com.dra.app.harness.WirelessAdbEngine.WirelessAdbStatus) -> Unit)? = null) {
    scope.launch(Dispatchers.IO) {
        val st = app.wirelessAdb.probeLocalLoopback(customPort)
        val probe = app.backends.probeEnvironment()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            wirelessAdbStatus = st
            backendProbe = probe
            backendStates = snap
            onDone?.invoke(st)
        }
    }
}

fun AppState.activeBackendForSession(sessionId: String?): OfficialBackendId {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    val sess = app.sessions.get(sid) ?: sessions.firstOrNull { it.id == sid }
    return OfficialBackendId.fromWireId(sess?.backendId)
}

fun AppState.activeBackendModelForSession(sessionId: String?): String {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    val sess = app.sessions.get(sid) ?: sessions.firstOrNull { it.id == sid }
    return sess?.backendModelId.orEmpty()
}

fun AppState.setSessionBackendAndModel(
    sessionId: String?,
    backendId: OfficialBackendId,
    modelId: String = ""
) {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    val chosenModel = modelId.trim().ifBlank {
        if (backendId == OfficialBackendId.DRAWORK) ""
        else app.backends.stateOf(backendId).selectedModelId
    }
    if (backendId != OfficialBackendId.DRAWORK && chosenModel.isNotBlank()) {
        app.backends.selectBackendModel(backendId, chosenModel)
        backendStates = app.backends.snapshotAll()
    }
    app.sessions.update(sid) { cur ->
        cur.copy(backendId = backendId.wireId, backendModelId = chosenModel)
    }
    refreshSessions()
}

fun AppState.activeComposerBadgeLabel(sessionId: String?): String {
    val backend = activeBackendForSession(sessionId)
    if (backend == OfficialBackendId.DRAWORK) return activeModelDisplayLabel()
    val st = backendStates[backend] ?: app.backends.stateOf(backend)
    val model = activeBackendModelForSession(sessionId).ifBlank { st.selectedModelId }
    val tag = when (backend) {
        OfficialBackendId.CODEX -> "Codex"
        OfficialBackendId.DSH -> "DSH"
        OfficialBackendId.ANTIGRAVITY -> "agy"
        OfficialBackendId.CLAUDE_CODE -> "Claude"
        else -> backend.wireId
    }
    return if (model.isNotBlank()) "$tag · $model" else tag
}

fun AppState.installCodexBackend() {
    if (backendBusyId != null) return
    backendBusyId = OfficialBackendId.CODEX.wireId
    backendProgressText = if (isZh()) "正在准备 Codex CLI…" else "Preparing Codex CLI…"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.installOfficialCodex { _, frac, msg ->
            scope.launch(Dispatchers.Main) {
                backendProgressText = "${(frac * 100).toInt()}% · $msg"
            }
        }
        val probe = app.backends.probeEnvironment()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendProbe = probe
            backendStates = snap
            backendBusyId = null
            backendProgressText = ""
            res.fold(
                onSuccess = {
                    showToast(if (isZh()) "官方 Codex CLI 安装就绪 (${it.version})" else "Codex ready (${it.version})")
                },
                onFailure = { e ->
                    showToast(e.message ?: "Codex install failed")
                }
            )
        }
    }
}

fun AppState.startCodexDeviceAuth(onResult: (Result<Pair<String, String>>) -> Unit) {
    backendBusyId = "codex_auth"
    backendProgressText = if (isZh()) "正在请求 OpenAI 官方设备登录码…" else "Requesting OpenAI device login code…"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.startCodexDeviceLogin()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            backendProgressText = ""
            onResult(res)
        }
    }
}

fun AppState.loginCodexApiKey(apiKey: String, onDone: (Result<BackendClientState>) -> Unit) {
    backendBusyId = "codex_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.loginCodexWithApiKey(apiKey)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onDone(res)
        }
    }
}

fun AppState.installDshBackend() {
    if (backendBusyId != null) return
    backendBusyId = OfficialBackendId.DSH.wireId
    backendProgressText = if (isZh()) "正在安装 @deepseek-ai/dsh 官方包…" else "Installing @deepseek-ai/dsh…"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.installOfficialDsh { _, frac, msg ->
            scope.launch(Dispatchers.Main) {
                backendProgressText = "${(frac * 100).toInt()}% · $msg"
            }
        }
        val probe = app.backends.probeEnvironment()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendProbe = probe
            backendStates = snap
            backendBusyId = null
            backendProgressText = ""
            res.fold(
                onSuccess = {
                    showToast(if (isZh()) "官方 DSH (${it.version}) 已安装就绪" else "Official DSH (${it.version}) ready")
                },
                onFailure = { e ->
                    showToast(e.message ?: "DSH install failed")
                }
            )
        }
    }
}

fun AppState.connectDshApiKey(apiKey: String, onDone: (Result<BackendClientState>) -> Unit) {
    backendBusyId = "dsh_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.connectDshWithApiKey(apiKey)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onDone(res)
        }
    }
}

fun AppState.connectDshDesktopHost(hostUrl: String, token: String, onDone: (Result<BackendClientState>) -> Unit) {
    connectBackendDesktopBridge(OfficialBackendId.DSH, hostUrl, token, onDone)
}

fun AppState.connectBackendDesktopBridge(
    id: OfficialBackendId,
    hostUrl: String,
    token: String,
    onDone: (Result<BackendClientState>) -> Unit
) {
    backendBusyId = "${id.wireId}_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.connectBackendDesktopBridge(id, hostUrl, token)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onDone(res)
        }
    }
}

fun AppState.installAntigravityBackend() {
    if (backendBusyId != null) return
    backendBusyId = OfficialBackendId.ANTIGRAVITY.wireId
    backendProgressText = if (isZh()) "正在下载 Antigravity (android_arm64)…" else "Downloading Antigravity…"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.installOfficialAntigravity { _, frac, msg ->
            scope.launch(Dispatchers.Main) { backendProgressText = "${(frac * 100).toInt()}% · $msg" }
        }
        val probe = app.backends.probeEnvironment()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendProbe = probe
            backendStates = snap
            backendBusyId = null
            backendProgressText = ""
            res.fold(
                onSuccess = { showToast(if (isZh()) "Antigravity (${it.version}) 已就绪" else "Antigravity ready") },
                onFailure = { e -> showToast(e.message ?: "Antigravity install failed") }
            )
        }
    }
}

fun AppState.startAntigravityWebLogin(onUrl: (Result<String>) -> Unit) {
    backendBusyId = "agy_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.startAntigravityWebLogin()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onUrl(res)
        }
    }
}

fun AppState.completeAntigravityWebCode(codeOrUrl: String, onDone: (Result<BackendClientState>) -> Unit) {
    backendBusyId = "agy_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.completeAntigravityWebCode(codeOrUrl)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onDone(res)
        }
    }
}

fun AppState.loginAntigravityApiKey(apiKey: String, onDone: (Result<BackendClientState>) -> Unit) {
    backendBusyId = "agy_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.loginAntigravityWithApiKey(apiKey)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onDone(res)
        }
    }
}

fun AppState.installClaudeBackend() {
    if (backendBusyId != null) return
    backendBusyId = OfficialBackendId.CLAUDE_CODE.wireId
    backendProgressText = if (isZh()) "正在下载 Claude Code (arm64-musl)…" else "Downloading Claude Code…"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.installOfficialClaude { _, frac, msg ->
            scope.launch(Dispatchers.Main) { backendProgressText = "${(frac * 100).toInt()}% · $msg" }
        }
        val probe = app.backends.probeEnvironment()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendProbe = probe
            backendStates = snap
            backendBusyId = null
            backendProgressText = ""
            res.fold(
                onSuccess = { showToast(if (isZh()) "Claude Code (${it.version}) 已就绪" else "Claude Code ready") },
                onFailure = { e -> showToast(e.message ?: "Claude install failed") }
            )
        }
    }
}

fun AppState.loginClaudeApiKey(apiKey: String, onDone: (Result<BackendClientState>) -> Unit) {
    backendBusyId = "claude_auth"
    scope.launch(Dispatchers.IO) {
        val res = app.backends.loginClaudeWithApiKey(apiKey)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            backendBusyId = null
            onDone(res)
        }
    }
}

fun AppState.signOutBackend(id: OfficialBackendId) {
    scope.launch(Dispatchers.IO) {
        app.backends.signOut(id)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            showToast(if (isZh()) "已退出 ${id.titleZh} 登录并清理凭证" else "Signed out ${id.titleEn}")
        }
    }
}

internal fun buildBackendConversationBridge(messages: List<ChatMessage>, maxTurns: Int = 6): String {
    val prior = messages.dropLast(1).filter { it.content.isNotBlank() }.takeLast(maxTurns)
    if (prior.isEmpty()) return ""
    return buildString {
        append("[Previous Drawork Session Context — continue seamlessly from here]\n")
        for (m in prior) {
            val tag = if (m.role == "user") "User" else "Assistant"
            append(tag).append(": ").append(m.content.take(360).replace("\n", " ")).append('\n')
        }
    }.trim()
}
