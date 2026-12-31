package com.dra.app.vm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.dra.app.data.local.ChatMessage
import com.dra.app.harness.BackendClientState
import com.dra.app.harness.BackendWarmupPhase
import com.dra.app.harness.BackendWarmupState
import com.dra.app.harness.HeadlessAuthSession
import com.dra.app.harness.OfficialBackendId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun AppState.refreshBackendsProbe(force: Boolean = false) {
    val now = System.currentTimeMillis()
    if (!force && (backendsProbeInFlight.get() || (now - lastBackendsProbeAtMs) < 8_000L)) {
        linuxStatus = app.linux.quickStatus(includeDiskUsage = false)
        return
    }
    if (!backendsProbeInFlight.compareAndSet(false, true)) {
        linuxStatus = app.linux.quickStatus(includeDiskUsage = false)
        return
    }
    lastBackendsProbeAtMs = now
    scope.launch(Dispatchers.IO) {
        try {
            val lxStatus = app.linux.quickStatus(includeDiskUsage = true)
            val probe = app.backends.probeEnvironment()
            val adbSt = app.wirelessAdb.status()
            coroutineScope {
                listOf(
                    async { runCatching { app.backends.refreshCodexAccountAndModels() } },
                    async { runCatching { app.backends.refreshDshAccountAndModels() } },
                    async { runCatching { app.backends.refreshAntigravityAccountAndModels() } }
                ).awaitAll()
            }
            val snap = app.backends.snapshotAll()
            withContext(Dispatchers.Main) {
                linuxStatus = lxStatus
                backendProbe = probe
                wirelessAdbStatus = adbSt
                backendStates = snap
            }
        } finally {
            backendsProbeInFlight.set(false)
        }
    }
}

/**
 * Refreshes a single signed-in official backend's live account models (`Codex` / `DSH` / `agy`)
 * on demand from the model picker or after detecting a stale/empty catalog.
 */
fun AppState.refreshBackendAccountModels(id: OfficialBackendId, silent: Boolean = false) {
    if (id == OfficialBackendId.DRAWORK) return
    val busyKey = "models_${id.wireId}"
    if (backendBusyId == busyKey) return
    backendBusyId = busyKey
    scope.launch(Dispatchers.IO) {
        try {
            val updated = runCatching { app.backends.refreshBackendById(id) }.getOrNull()
            val snap = app.backends.snapshotAll()
            withContext(Dispatchers.Main) {
                backendStates = snap
                val st = updated ?: snap[id]
                if (st != null && st.signedIn && st.models.isNotEmpty()) {
                    val sid = currentSessionId
                    if (sid.isNotBlank() && activeBackendForSession(sid) == id) {
                        val curM = activeBackendModelForSession(sid)
                        val foldedOwner = st.models.firstOrNull { curM in it.effortModelIds.values }
                        if (foldedOwner != null) {
                            setSessionBackendAndModel(sid, id, foldedOwner.id)
                        } else if (curM.isBlank() || st.models.none { it.id == curM }) {
                            val nextM = st.selectedModelId.ifBlank { st.models.first().id }
                            setSessionBackendAndModel(sid, id, nextM)
                        }
                    }
                    if (!silent) {
                        showToast(
                            if (isZh()) "已从 ${id.titleZh} 账号同步 ${st.models.size} 个可用模型"
                            else "Synced ${st.models.size} account models for ${id.titleEn}"
                        )
                    }
                } else if (!silent) {
                    val err = st?.lastError.orEmpty()
                    showToast(
                        if (isZh()) "暂未获取到 ${id.titleZh} 账号模型${if (err.isNotBlank()) "：$err" else "，请检查网络或重新登录"}"
                        else "Could not fetch ${id.titleEn} account models${if (err.isNotBlank()) ": $err" else ""}"
                    )
                }
            }
        } finally {
            withContext(Dispatchers.Main) {
                if (backendBusyId == busyKey) backendBusyId = null
            }
        }
    }
}

fun AppState.cycleLinuxMirrorMode() {
    val next = when (linuxMirrorMode) {
        com.dra.app.harness.LinuxContainerEngine.MIRROR_AUTO -> com.dra.app.harness.LinuxContainerEngine.MIRROR_CN
        com.dra.app.harness.LinuxContainerEngine.MIRROR_CN -> com.dra.app.harness.LinuxContainerEngine.MIRROR_GLOBAL
        else -> com.dra.app.harness.LinuxContainerEngine.MIRROR_AUTO
    }
    linuxMirrorMode = next
    uiPrefs.edit().putString("linux_mirror_mode", next).apply()
    app.linux.mirrorMode = next
    scope.launch(Dispatchers.IO) { app.linux.applyMirrorsInsideRootfs() }
    val lbl = when (next) {
        com.dra.app.harness.LinuxContainerEngine.MIRROR_CN -> if (isZh()) "已切换：清华镜像源（TUNA + npmmirror）" else "Mirror: TUNA + npmmirror"
        com.dra.app.harness.LinuxContainerEngine.MIRROR_GLOBAL -> if (isZh()) "已切换：官方默认源（Debian + npmjs）" else "Mirror: Official (Debian + npmjs)"
        else -> if (isZh()) "已切换：自动源（按代理智能优选）" else "Mirror: Auto"
    }
    showToast(lbl)
}

fun AppState.installLinuxContainer(onDone: ((Boolean) -> Unit)? = null) {
    if (linuxInstalling) return
    val startedAt = System.currentTimeMillis()
    val curBid = activeBackendForSession(currentSessionId)
    linuxInstalling = true
    linuxInstallProgress = 0.03f
    linuxInstallStatusText = if (isZh()) "正在准备 Debian 12 ARM64 容器…" else "Preparing Debian 12 ARM64…"
    warmupDismissedStartMs = 0L
    warmupState = BackendWarmupState(
        backendId = curBid,
        phase = BackendWarmupPhase.LINUX_INSTALLING,
        progress = 0.03f,
        messageZh = "正在初始化内置 Debian 12 Linux 运行环境…",
        messageEn = "Initializing built-in Debian 12 Linux runtime…",
        startedAtMs = startedAt
    )
    scope.launch(Dispatchers.IO) {
        val res = app.linux.installDebianLinux { frac, msg ->
            scope.launch(Dispatchers.Main) {
                val clamped = frac.coerceIn(0f, 1f)
                linuxInstallProgress = clamped
                linuxInstallStatusText = msg
                warmupState = warmupState.copy(
                    phase = BackendWarmupPhase.LINUX_INSTALLING,
                    progress = clamped,
                    messageZh = msg,
                    messageEn = msg,
                    elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                )
            }
        }
        val lxSt = app.linux.quickStatus()
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            linuxInstalling = false
            linuxStatus = lxSt
            backendStates = snap
            res.fold(
                onSuccess = {
                    val now = System.currentTimeMillis()
                    linuxInstallProgress = 1f
                    linuxInstallStatusText = ""
                    warmupState = BackendWarmupState(
                        backendId = activeBackendForSession(currentSessionId),
                        phase = BackendWarmupPhase.READY,
                        progress = 1f,
                        messageZh = "Debian ${it.debianVersion} Linux 环境已就绪",
                        messageEn = "Debian ${it.debianVersion} Linux runtime ready",
                        startedAtMs = startedAt,
                        readyAtMs = now,
                        elapsedMs = (now - startedAt).coerceAtLeast(1L)
                    )
                    showToast(if (isZh()) "Debian ${it.debianVersion} 与内置工具已就绪" else "Debian ${it.debianVersion} ready")
                    refreshBackendsProbe(force = true)
                    onDone?.invoke(true)
                    val queued = pendingLinuxBackendLaunch
                    pendingLinuxBackendLaunch = null
                    if (queued != null) {
                        startHeadlessBackendLogin(queued)
                    }
                },
                onFailure = { e ->
                    pendingLinuxBackendLaunch = null
                    val errTxt = e.message ?: "Install failed"
                    linuxInstallStatusText = errTxt
                    warmupState = BackendWarmupState(
                        backendId = activeBackendForSession(currentSessionId),
                        phase = BackendWarmupPhase.FAILED,
                        startedAtMs = startedAt,
                        elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                        error = errTxt
                    )
                    showToast(errTxt)
                    onDone?.invoke(false)
                }
            )
        }
    }
}

fun AppState.triggerBackendPrewarmForSession(sessionId: String?, force: Boolean = false) {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    val bid = activeBackendForSession(sid)
    if (bid == OfficialBackendId.DRAWORK) return
    val st = backendStates[bid] ?: app.backends.stateOf(bid)
    if (!st.signedIn || st.authMode == "desktop_host") return
    if (linuxInstalling) return
    if (!force && app.backends.isBackendWarmReady(bid)) return
    val model = activeBackendModelForSession(sid).ifBlank { st.selectedModelId }
    val wsId = sessions.firstOrNull { it.id == sid }?.workspaceId?.ifBlank { activeWorkspace.id }
        ?: app.sessions.get(sid)?.workspaceId?.ifBlank { activeWorkspace.id }
        ?: activeWorkspace.id
    if (force) {
        warmupDismissedStartMs = 0L
        warmupAutoHiddenReadyAtMs = 0L
    }
    scope.launch(Dispatchers.IO) {
        if (force) app.backends.shutdownWarmBackend(bid)
        app.backends.prewarmBackend(
            backendId = bid,
            modelId = model,
            effortLevel = effortLevel,
            accessTier = tier,
            workspaceId = wsId
        )
    }
}

fun AppState.dismissWarmupCard() {
    warmupDismissedStartMs = warmupState.startedAtMs.takeIf { it > 0L } ?: -1L
}

fun AppState.uninstallLinuxContainer() {
    if (linuxInstalling) return
    scope.launch(Dispatchers.IO) {
        app.backends.shutdownAllWarmBackends()
        app.linux.uninstallDebianLinux()
        val lxSt = app.linux.quickStatus()
        withContext(Dispatchers.Main) {
            linuxStatus = lxSt
            showToast(if (isZh()) "已卸载内置 Debian Linux 容器" else "Debian Linux removed")
            refreshBackendsProbe(force = true)
        }
    }
}

fun AppState.startHeadlessBackendLogin(
    id: OfficialBackendId,
    sessionId: String? = null,
    postAuthLinkInChat: Boolean = false
) {
    if (id == OfficialBackendId.DRAWORK) return
    val targetSid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    if (linuxInstalling) {
        pendingLinuxBackendLaunch = id
        headlessAuthTargetSessionId = targetSid
        if (postAuthLinkInChat) {
            val waitMsg = ChatMessage(
                id = "auth_wait_${System.currentTimeMillis()}",
                role = "assistant",
                content = if (isZh()) "⏳ 内置隔离环境正在初始化，完成后将自动获取 **${id.titleZh}** 官方登录链接并发送到这里。"
                else "⏳ Isolated runtime is initializing; the official **${id.titleEn}** sign-in link will appear here automatically.",
                backendId = id.wireId
            )
            app.sessions.update(targetSid) { it.copy(messages = it.messages + waitMsg) }
            refreshSessions()
        }
        showToast(if (isZh()) "环境初始化中，完成后将自动拉起 ${id.titleZh} 登录…" else "Initializing Linux; will auto-launch ${id.titleEn} login…")
        return
    }
    // Cancel any previous backend's in-flight login or stale card so switching backends ALWAYS shows the right backend!
    val prevAuth = activeHeadlessAuth
    if (prevAuth != null && prevAuth.backendId != id) {
        headlessAuthPollJob?.cancel()
        activeHeadlessAuth = null
        if (miniBrowserOpen && miniBrowserTarget == prevAuth.authUrl) closeMiniBrowser()
    }
    if (backendBusyId != null && backendBusyId != id.wireId) {
        val prevAuthSid = headlessAuthTargetSessionId
        headlessAuthLaunchJob?.cancel()
        headlessAuthLaunchJob = null
        backendBusyId = null
        backendProgressFraction = 0f
        backendProgressText = ""
        if (prevAuthSid.isNotBlank()) {
            updateLive(prevAuthSid) { if (it.running && it.currentTurnId.isBlank()) it.copy(running = false, streamingText = "") else it }
        }
    }
    if (backendBusyId == id.wireId && headlessAuthLaunchJob?.isActive == true) {
        headlessAuthTargetSessionId = targetSid
        if (postAuthLinkInChat) {
            updateLive(targetSid) {
                it.copy(
                    running = true,
                    runStartedAt = System.currentTimeMillis(),
                    turnBackendId = id.wireId,
                    turnModelLabel = "",
                    streamingText = if (isZh()) "正在独立隔离环境中启动 **${id.titleZh}** 并生成官方登录链接…"
                    else "Starting **${id.titleEn}** in an isolated slot to obtain the official sign-in link…"
                )
            }
        }
        return
    }

    headlessAuthTargetSessionId = targetSid
    backendBusyId = id.wireId
    backendProgressFraction = 0.08f
    backendProgressText = if (isZh()) "正在隔离槽位启动 ${id.titleZh} 登录…" else "Starting isolated ${id.titleEn} login…"
    if (postAuthLinkInChat) {
        updateLive(targetSid) {
            it.copy(
                running = true,
                runStartedAt = System.currentTimeMillis(),
                streamingText = if (isZh()) "正在独立隔离环境中启动 **${id.titleZh}** 并生成官方登录链接…"
                else "Starting **${id.titleEn}** in an isolated slot to obtain the official sign-in link…"
            )
        }
    }

    headlessAuthLaunchJob = scope.launch(Dispatchers.IO) {
        var authFinishedNormally = false
        try {
        val lxReady = app.linux.isRootfsReady()
        val toolReady = lxReady && (app.linux.quickStatus(includeDiskUsage = false).installedTools[id.wireId] == true)
        if (!toolReady) {
            val prepRes = app.linux.installBackendInLinux(id) { frac, msg ->
                scope.launch(Dispatchers.Main) {
                    linuxInstallProgress = frac.coerceIn(0f, 1f)
                    backendProgressFraction = (frac * 0.78f).coerceIn(0.05f, 0.78f)
                    linuxInstallStatusText = msg
                    backendProgressText = "${(frac * 100).toInt()}% · $msg"
                    if (postAuthLinkInChat) {
                        updateLive(targetSid) { it.copy(streamingText = "⏳ ${(frac * 100).toInt()}% · $msg") }
                    }
                }
            }
            if (prepRes.isFailure) {
                val err = prepRes.exceptionOrNull()?.message ?: "Failed to prepare ${id.titleEn}"
                val lxSt = app.linux.quickStatus()
                withContext(Dispatchers.Main) {
                    linuxStatus = lxSt
                    backendBusyId = null
                    backendProgressFraction = 0f
                    backendProgressText = ""
                    if (postAuthLinkInChat) {
                        updateLive(targetSid) { it.copy(running = false, streamingText = "") }
                        val errMsg = ChatMessage(
                            id = "auth_err_${System.currentTimeMillis()}",
                            role = "assistant",
                            content = if (isZh()) "未能拉起 **${id.titleZh}** 登录环境：$err" else "Could not prepare **${id.titleEn}**: $err",
                            backendId = id.wireId
                        )
                        app.sessions.update(targetSid) { it.copy(messages = it.messages + errMsg) }
                        refreshSessions()
                    }
                    showToast(err)
                }
                authFinishedNormally = true
                return@launch
            }
        }

        withContext(Dispatchers.Main) {
            backendProgressFraction = 0.85f
            backendProgressText = if (isZh()) "正在后台获取 ${id.titleZh} 官方登录链接…" else "Fetching ${id.titleEn} official login URL…"
        }

        val authRes = app.backends.startHeadlessAuth(id)
        val lxSt = app.linux.quickStatus()
        val snap = app.backends.snapshotAll()

        withContext(Dispatchers.Main) {
            if (backendBusyId != id.wireId) return@withContext
            authFinishedNormally = true
            linuxStatus = lxSt
            backendStates = snap
            backendBusyId = null
            backendProgressFraction = 0f
            backendProgressText = ""
            if (postAuthLinkInChat) {
                updateLive(targetSid) { it.copy(running = false, streamingText = "") }
            }

            authRes.fold(
                onSuccess = { auth ->
                    if (auth.alreadySignedIn) {
                        val bSt = snap[id]
                        setSessionBackendAndModel(targetSid, id, bSt?.selectedModelId.orEmpty())
                        if (postAuthLinkInChat) {
                            val okMsg = ChatMessage(
                                id = "auth_ok_${System.currentTimeMillis()}",
                                role = "assistant",
                                content = if (isZh()) "✅ **${id.titleZh}** 已登录（已同步 ${bSt?.models?.size ?: 0} 个模型），请重新发送你的消息即可开始对话。"
                                else "✅ **${id.titleEn}** is signed in (${bSt?.models?.size ?: 0} models synced). Send your message to continue.",
                                backendId = id.wireId
                            )
                            app.sessions.update(targetSid) { it.copy(messages = it.messages + okMsg) }
                            refreshSessions()
                        }
                        showToast(
                            if (isZh()) "${id.titleZh} 已登录 · 已同步 ${bSt?.models?.size ?: 0} 个模型"
                            else "${id.titleEn} signed in (${bSt?.models?.size ?: 0} models)"
                        )
                    } else {
                        activeHeadlessAuth = auth
                        if (auth.deviceCode.isNotBlank()) {
                            runCatching {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("dra_device_code", auth.deviceCode))
                            }
                        }
                        if (postAuthLinkInChat) {
                            val md = buildString {
                                if (isZh()) {
                                    append("当前会话使用的是官方 **${id.titleZh}** 后端，尚未登录账号。\n\n")
                                    append("请点击下方官方登录链接完成授权：\n\n")
                                    append("${auth.authUrl}\n\n")
                                    if (auth.deviceCode.isNotBlank()) {
                                        append("- **设备授权码**：`${auth.deviceCode}`（已自动复制到剪贴板）\n")
                                    }
                                    if (auth.acceptsPasteCode) {
                                        append("- 授权后若页面给出授权码或回调链接，粘贴到下方浮动授权卡片提交即可。\n")
                                    }
                                    append("- 登录完成后 Drawork 会**自动识别并同步你账号下的模型列表**，无需手动填写 API Key。")
                                } else {
                                    append("This session is using the official **${id.titleEn}** backend, which is not signed in yet.\n\n")
                                    append("Open the official sign-in link below:\n\n")
                                    append("${auth.authUrl}\n\n")
                                    if (auth.deviceCode.isNotBlank()) {
                                        append("- **Device Code**: `${auth.deviceCode}` (copied to clipboard)\n")
                                    }
                                    if (auth.acceptsPasteCode) {
                                        append("- If the browser displays an authorization code or callback URL, paste it into the floating auth card below.\n")
                                    }
                                    append("- Once signed in, Drawork automatically syncs your account's available models.")
                                }
                            }
                            val linkMsg = ChatMessage(
                                id = "auth_link_${System.currentTimeMillis()}",
                                role = "assistant",
                                content = md,
                                backendId = id.wireId
                            )
                            app.sessions.update(targetSid) { it.copy(messages = it.messages + linkMsg) }
                            refreshSessions()
                        }
                        // When triggered from Chat (postAuthLinkInChat=true), keep the user on the live InlineBackendAuthCard
                        // instead of force-yanking them out to external System Browser; only auto-open Mini-Browser for local DSH.
                        if (auth.preferMiniBrowser) {
                            openMiniBrowser(auth.authUrl, "${id.titleEn} · ${if (isZh()) "官方登录" else "Sign In"}")
                        } else if (!postAuthLinkInChat) {
                            openExternalUrl(auth.authUrl)
                        }
                        showToast(
                            if (auth.deviceCode.isNotBlank()) {
                                if (isZh()) "设备码 ${auth.deviceCode} 已复制，请点击卡片中链接授权"
                                else "Code ${auth.deviceCode} copied — tap link in card to authorize"
                            } else if (auth.preferMiniBrowser) {
                                if (isZh()) "已在小窗打开 ${id.titleZh} 登录页（右上角可切系统浏览器）"
                                else "Opened ${id.titleEn} in Mini-Browser"
                            } else if (postAuthLinkInChat) {
                                if (isZh()) "已生成 ${id.titleZh} 官方登录卡片，点击卡片按钮打开登录"
                                else "${id.titleEn} sign-in card ready — tap button in card"
                            } else {
                                if (isZh()) "已拉起系统浏览器登录 ${id.titleZh}，完成后切回 Drawork 自动识别"
                                else "Opened browser for ${id.titleEn} sign-in"
                            }
                        )
                        startHeadlessAuthPolling(id, targetSid, auth.authUrl)
                    }
                },
                onFailure = { e ->
                    val err = e.message ?: "Failed to start ${id.titleEn} login"
                    if (postAuthLinkInChat) {
                        val errMsg = ChatMessage(
                            id = "auth_err_${System.currentTimeMillis()}",
                            role = "assistant",
                            content = if (isZh()) "未能获取 **${id.titleZh}** 官方登录链接：$err" else "Failed to get **${id.titleEn}** sign-in link: $err",
                            backendId = id.wireId
                        )
                        app.sessions.update(targetSid) { it.copy(messages = it.messages + errMsg) }
                        refreshSessions()
                    }
                    showToast(err)
                }
            )
        }
        } finally {
            if (!authFinishedNormally) {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                    val ownsAuth = backendBusyId == id.wireId || backendBusyId == null
                    if (backendBusyId == id.wireId) {
                        backendBusyId = null
                        backendProgressFraction = 0f
                        backendProgressText = ""
                    }
                    if (postAuthLinkInChat && ownsAuth) {
                        updateLive(targetSid) { if (it.running && it.currentTurnId.isBlank()) it.copy(running = false, streamingText = "") else it }
                    }
                }
            }
        }
    }
}

fun AppState.triggerChatBackendLoginMessage(id: OfficialBackendId, sessionId: String) {
    startHeadlessBackendLogin(id = id, sessionId = sessionId, postAuthLinkInChat = true)
}

internal fun AppState.startHeadlessAuthPolling(id: OfficialBackendId, targetSid: String, authUrl: String) {
    headlessAuthPollJob?.cancel()
    headlessAuthPollJob = scope.launch(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + 5L * 60_000L
        val pollMs = when (id) {
            OfficialBackendId.ANTIGRAVITY -> 10_000L
            OfficialBackendId.CODEX -> 5_000L
            else -> 3_500L
        }
        while (isActive && System.currentTimeMillis() < deadline) {
            delay(pollMs)
            val curAuth = activeHeadlessAuth
            if (curAuth == null || curAuth.backendId != id) break
            val refreshed = runCatching { app.backends.refreshBackendById(id, preferAccount = true) }.getOrNull()
            if (refreshed != null && refreshed.signedIn) {
                app.backends.shutdownWarmBackend(id)
                val snap = app.backends.snapshotAll()
                withContext(Dispatchers.Main) {
                    backendStates = snap
                    activeHeadlessAuth = null
                    if (miniBrowserOpen && miniBrowserTarget == authUrl) closeMiniBrowser()
                    app.sessions.update(targetSid) { cur ->
                        cur.copy(messages = cur.messages.filterNot { isTransientAuthOrNoticeMessage(it) })
                    }
                    refreshSessions()
                    setSessionBackendAndModel(targetSid, id, refreshed.selectedModelId)
                    showToast(
                        if (isZh()) "✓ 已登录 ${id.titleZh} · 已自动拉取 ${refreshed.models.size} 个账号模型"
                        else "✓ Signed in ${id.titleEn} · ${refreshed.models.size} models synced"
                    )
                }
                break
            }
        }
    }
}

fun AppState.submitHeadlessBackendAuthCode(codeOrUrl: String) {
    val auth = activeHeadlessAuth ?: return
    if (headlessAuthSubmitting) return
    val targetSid = headlessAuthTargetSessionId.ifBlank { currentSessionId }
    headlessAuthSubmitting = true
    scope.launch(Dispatchers.IO) {
        val res = app.backends.submitHeadlessAuthCode(auth.backendId, codeOrUrl)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            headlessAuthSubmitting = false
            backendStates = snap
            res.fold(
                onSuccess = { st ->
                    headlessAuthPollJob?.cancel()
                    activeHeadlessAuth = null
                    app.sessions.update(targetSid) { cur ->
                        cur.copy(messages = cur.messages.filterNot { isTransientAuthOrNoticeMessage(it) })
                    }
                    refreshSessions()
                    setSessionBackendAndModel(targetSid, auth.backendId, st.selectedModelId)
                    showToast(
                        if (isZh()) "✓ 已登录 ${auth.backendId.titleZh} · ${st.models.size} 个模型可用"
                        else "✓ Signed in ${auth.backendId.titleEn} (${st.models.size} models)"
                    )
                },
                onFailure = { e ->
                    showToast(e.message ?: "Authorization failed")
                }
            )
        }
    }
}

fun AppState.recheckHeadlessAuthNow() {
    val auth = activeHeadlessAuth ?: return
    val targetSid = headlessAuthTargetSessionId.ifBlank { currentSessionId }
    scope.launch(Dispatchers.IO) {
        val refreshed = runCatching { app.backends.refreshBackendById(auth.backendId, preferAccount = true) }.getOrNull()
        if (refreshed?.signedIn == true) app.backends.shutdownWarmBackend(auth.backendId)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) {
            backendStates = snap
            if (refreshed?.signedIn == true) {
                headlessAuthPollJob?.cancel()
                activeHeadlessAuth = null
                if (miniBrowserOpen && miniBrowserTarget == auth.authUrl) closeMiniBrowser()
                app.sessions.update(targetSid) { cur ->
                    cur.copy(messages = cur.messages.filterNot { isTransientAuthOrNoticeMessage(it) })
                }
                refreshSessions()
                setSessionBackendAndModel(targetSid, auth.backendId, refreshed.selectedModelId)
                prewarmAllSignedInBackends()
                showToast(
                    if (isZh()) "✓ 已检测到 ${auth.backendId.titleZh} 登录成功 · ${refreshed.models.size} 个模型"
                    else "✓ ${auth.backendId.titleEn} signed in (${refreshed.models.size} models)"
                )
            }
        }
    }
}

fun AppState.cancelHeadlessBackendAuth() {
    val auth = activeHeadlessAuth
    val busyId = backendBusyId
    headlessAuthPollJob?.cancel()
    activeHeadlessAuth = null
    if (auth == null) {
        if (busyId != null && busyId in setOf("codex", "dsh", "agy")) {
            val bid = OfficialBackendId.fromWireId(busyId)
            backendBusyId = null
            backendProgressFraction = 0f
            backendProgressText = ""
            scope.launch(Dispatchers.IO) {
                app.backends.cancelHeadlessAuth(bid)
                val snap = app.backends.snapshotAll()
                withContext(Dispatchers.Main) { backendStates = snap }
            }
        }
        return
    }
    if (miniBrowserOpen && miniBrowserTarget == auth.authUrl) closeMiniBrowser()
    scope.launch(Dispatchers.IO) {
        app.backends.cancelHeadlessAuth(auth.backendId)
        val snap = app.backends.snapshotAll()
        withContext(Dispatchers.Main) { backendStates = snap }
    }
}

fun AppState.launchBackendInLinuxTerminal(id: OfficialBackendId) {
    // Terminal UI is hidden from normal UX — always delegate to isolated headless browser OAuth!
    startHeadlessBackendLogin(id)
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

/**
 * Reactive Compose-safe session backend lookup:
 * Reads SnapshotStateMap & Compose `sessions` FIRST so switching immediately recomposes UI on frame 1!
 */
fun AppState.activeBackendForSession(sessionId: String?): OfficialBackendId {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    sessionBackendOverrides[sid]?.first?.let { return it }
    val sess = sessions.firstOrNull { it.id == sid } ?: app.sessions.get(sid)
    return OfficialBackendId.fromWireId(sess?.backendId)
}

fun AppState.activeBackendModelForSession(sessionId: String?): String {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    sessionBackendOverrides[sid]?.second?.let { return it }
    val sess = sessions.firstOrNull { it.id == sid } ?: app.sessions.get(sid)
    return sess?.backendModelId.orEmpty()
}

/**
 * Instant non-blocking backend & model switcher:
 * - Updates Compose reactive state synchronously (0ms, zero lock contention)
 * - Persists to SessionStore & OfficialBackendEngine off the Main thread.
 */
fun AppState.setSessionBackendAndModel(
    sessionId: String?,
    backendId: OfficialBackendId,
    modelId: String = ""
) {
    val sid = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId
    val chosenModel = modelId.trim().ifBlank {
        if (backendId == OfficialBackendId.DRAWORK) ""
        else backendStates[backendId]?.selectedModelId.orEmpty()
    }
    val prevBackend = activeBackendForSession(sid)
    if (prevBackend != backendId && isSessionRunning(sid)) {
        stopTurn(sid, drainSlot = false)
    }
    sessionBackendOverrides[sid] = backendId to chosenModel
    if (prevBackend != backendId) {
        val oldAuth = activeHeadlessAuth
        if (oldAuth != null && oldAuth.backendId != backendId) {
            headlessAuthPollJob?.cancel()
            activeHeadlessAuth = null
            if (miniBrowserOpen && miniBrowserTarget == oldAuth.authUrl) closeMiniBrowser()
        }
        if (backendBusyId != null && backendBusyId != backendId.wireId) {
            val prevAuthSid = headlessAuthTargetSessionId
            headlessAuthLaunchJob?.cancel()
            headlessAuthLaunchJob = null
            backendBusyId = null
            backendProgressFraction = 0f
            backendProgressText = ""
            if (prevAuthSid.isNotBlank()) {
                updateLive(prevAuthSid) { if (it.running && it.currentTurnId.isBlank()) it.copy(running = false, streamingText = "") else it }
            }
            updateLive(sid) { if (it.running && it.currentTurnId.isBlank()) it.copy(running = false, streamingText = "") else it }
        }
    }
    // Only update session-level backend/model override — do NOT mutate global default backend selection
    sessions = sessions.map { cur ->
        if (cur.id == sid) cur.copy(backendId = backendId.wireId, backendModelId = chosenModel) else cur
    }
    scope.launch(Dispatchers.IO) {
        app.sessions.update(sid) { cur ->
            cur.copy(backendId = backendId.wireId, backendModelId = chosenModel)
        }
        // Pre-warm the selected official backend in the background while the user types so first token arrives instantly.
        if (backendId != OfficialBackendId.DRAWORK) {
            withContext(Dispatchers.Main) {
                triggerBackendPrewarmForSession(sid)
            }
        }
    }
}

fun AppState.activeComposerBadgeLabel(sessionId: String?): String {
    val backend = activeBackendForSession(sessionId)
    if (backend == OfficialBackendId.DRAWORK) return activeModelDisplayLabel()
    val st = backendStates[backend] ?: app.backends.stateOf(backend)
    val modelId = activeBackendModelForSession(sessionId).ifBlank { st.selectedModelId }
    val modelObj = st.models.firstOrNull { it.id == modelId }
    val modelLabel = modelObj?.displayName?.ifBlank { modelId } ?: modelId
    val tag = when (backend) {
        OfficialBackendId.CODEX -> "Codex"
        OfficialBackendId.DSH -> "DSH"
        OfficialBackendId.ANTIGRAVITY -> "Antigravity"
        else -> backend.wireId
    }
    return if (modelLabel.isNotBlank()) "$tag · $modelLabel" else tag
}

/**
 * Advisory overseas network / proxy probe for Codex and agy.
 * Checks local proxy / VPN state AND performs a quick HTTPS reachability ping so
 * direct overseas networks pass cleanly without requiring a local proxy. Never locks login.
 */
fun AppState.runOverseasNetworkProbe(targetBackend: OfficialBackendId = OfficialBackendId.CODEX) {
    if (overseasProbeBusy) return
    overseasProbeBusy = true
    val isAgy = targetBackend == OfficialBackendId.ANTIGRAVITY
    val targetUrl = if (isAgy) "https://accounts.google.com/generate_204" else "https://api.openai.com/v1/models"
    scope.launch(Dispatchers.IO) {
        val proxyLabel = runCatching { com.dra.app.harness.PhoneHttp.detectedProxyLabel() }.getOrDefault("")
        val vpnOn = runCatching { com.dra.app.harness.PhoneHttp.isVpnActive() }.getOrDefault(false)
        val probeResp = runCatching {
            com.dra.app.harness.PhoneHttp.call(
                rawUrl = targetUrl,
                method = "GET",
                connectTimeoutMs = 3_200,
                readTimeoutMs = 3_500,
                maxBytes = 4_096L
            )
        }.getOrNull()
        val reachable = probeResp != null && probeResp.code > 0
        val ok = reachable || proxyLabel.isNotBlank() || vpnOn
        val detailZh = when {
            reachable && proxyLabel.isNotBlank() -> "已通过代理 ($proxyLabel) 连通服务"
            reachable && vpnOn -> "已通过 VPN 连通服务"
            reachable -> "当前网络可直接连通服务"
            proxyLabel.isNotBlank() -> "检测到代理 $proxyLabel，但探测超时（仍可直接尝试登录）"
            vpnOn -> "检测到 VPN，但探测超时（仍可直接尝试登录）"
            else -> "暂未连通对应服务，如超时可检查网络或代理（仍可直接尝试）"
        }
        val detailEn = when {
            reachable && proxyLabel.isNotBlank() -> "Service reachable via proxy ($proxyLabel)"
            reachable && vpnOn -> "Service reachable via VPN"
            reachable -> "Direct service connection ready"
            proxyLabel.isNotBlank() -> "Proxy $proxyLabel detected, probe timed out (you can still sign in)"
            vpnOn -> "VPN detected, probe timed out (you can still sign in)"
            else -> "Service not reachable yet — check network or proxy if login times out"
        }
        withContext(Dispatchers.Main) {
            overseasProbeOk = ok
            overseasProbeDetailZh = detailZh
            overseasProbeDetailEn = detailEn
            overseasProbeCheckedAtMs = System.currentTimeMillis()
            overseasProbeBusy = false
            activeProxyLabel = proxyLabel
        }
    }
}

fun AppState.hasAnyReadyAi(): Boolean =
    hasReadyByokProvider() || backendStates.values.any { it.signedIn }

fun AppState.installCodexBackend() { startHeadlessBackendLogin(OfficialBackendId.CODEX) }
fun AppState.installDshBackend() { startHeadlessBackendLogin(OfficialBackendId.DSH) }
fun AppState.installAntigravityBackend() { startHeadlessBackendLogin(OfficialBackendId.ANTIGRAVITY) }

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
    // Exclude transient auth cards / error notices (and the orphan user retry right before them) to prevent prompt cross-talk.
    val cleaned = ArrayList<ChatMessage>(messages.size)
    val raw = messages.dropLast(1)
    for (idx in raw.indices) {
        val m = raw[idx]
        if (m.content.isBlank() || isTransientAuthOrNoticeMessage(m)) continue
        val next = raw.getOrNull(idx + 1)
        if (m.role == "user" && next != null && isTransientAuthOrNoticeMessage(next)) continue
        cleaned.add(m)
    }
    val prior = cleaned.takeLast(maxTurns)
    if (prior.isEmpty()) return ""
    return buildString {
        append("[Previous Drawork Session Context — continue seamlessly from here]\n")
        for (m in prior) {
            val tag = if (m.role == "user") "User" else "Assistant"
            append(tag).append(": ").append(m.content.take(360).replace("\n", " ")).append('\n')
        }
    }.trim()
}
