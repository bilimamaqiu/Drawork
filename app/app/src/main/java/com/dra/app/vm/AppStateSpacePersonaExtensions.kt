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

fun AppState.refreshSpaces() {
    spaces = app.spaces.list()
}

fun AppState.updateUserAvatar(uri: Uri) {
    scope.launch {
        val bytes = withContext(Dispatchers.IO) { app.avatarStore.encodeAvatarBytesFromUri(uri) }
        if (bytes == null) {
            showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Failed to load image" else "头像裁剪失败，请换一张图片")
            return@launch
        }
        val savedLocal = withContext(Dispatchers.IO) { app.avatarStore.saveCustomAvatarBytes(bytes) }
        if (savedLocal) {
            avatarBitmap = withContext(Dispatchers.IO) { app.avatarStore.loadCustomBitmap() }
            hasCustomAvatar = app.avatarStore.hasCustomAvatar()
            avatarMode = app.avatarStore.avatarMode()
            effectiveAvatarMode = app.avatarStore.effectiveMode()
        }
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Avatar updated locally" else "头像已更新")
    }
}

fun AppState.clearUserAvatar() {
    app.avatarStore.clearCustomAvatar()
    avatarBitmap = null
    hasCustomAvatar = false
    avatarMode = app.avatarStore.avatarMode()
    effectiveAvatarMode = app.avatarStore.effectiveMode()
    showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Reverted to default avatar" else "已恢复默认头像")
}

fun AppState.setAvatarStyle(mode: String) {
    app.avatarStore.setAvatarMode(mode)
    avatarMode = app.avatarStore.avatarMode()
    effectiveAvatarMode = app.avatarStore.effectiveMode()
}

fun AppState.updateAgentPersona(
    name: String = agentName,
    role: String = agentRole,
    tone: String = agentTone,
    customPrompt: String = agentCustomPersona,
    styleMode: String? = null
) {
    app.avatarStore.setAgentName(name)
    app.avatarStore.setAgentRole(role)
    app.avatarStore.setAgentTone(tone)
    app.avatarStore.setAgentCustomPersona(customPrompt)
    if (!styleMode.isNullOrBlank()) {
        app.avatarStore.setAvatarMode(styleMode)
    }
    agentName = app.avatarStore.agentName()
    agentRole = app.avatarStore.agentRole()
    agentTone = app.avatarStore.agentTone()
    agentCustomPersona = app.avatarStore.agentCustomPersona()
    avatarMode = app.avatarStore.avatarMode()
    effectiveAvatarMode = app.avatarStore.effectiveMode()
}

internal fun AppState.buildAgentPersonaSystemMessage(): Map<String, Any> {
    val roleDesc = when (agentRole) {
        "executor" -> "高效手机行动派智体：擅长第一时间调度工具、以小窗直接打开应用/网页、精炼完成待办与桌面跨端任务。"
        "creative" -> "灵感创意搭子：温柔细腻、善于头脑风暴、生活美学与方案梳理，同时也能顺手帮你操作手机完成琐事。"
        "custom" -> "用户自定义的专属随身智体。"
        else -> "贴心个人生活管家（类似 Muse）：有温度、主动体贴、像真实随身助理一样协助安排日常、提醒事项、查资料并用小窗操控手机应用。"
    }
    val toneDesc = when (agentTone) {
        "concise" -> "回复风格：简明扼要、结论先行、少客套、不啰嗦。"
        "playful" -> "回复风格：轻快俏皮有灵气、温暖亲和、偶带轻松生活感（但避免堆砌表情符号）。"
        "pro" -> "回复风格：条理清晰、专业稳重、逻辑分明。"
        else -> "回复风格：温和体贴、自然口语、像贴心生活伙伴一样交流，先共情再给清晰可执行的帮助。"
    }
    val customNote = agentCustomPersona.trim().takeIf { it.isNotBlank() }?.let { "\n用户补充设定：$it" }.orEmpty()
    val prompt = """
你是 Drawork 的随身智能体「$agentName」。
你的核心身份与「普通会话」不同：普通会话聚焦单次问答与技术开发，而你是用户的「全天候个人生活与任务助手」，负责记住用户需求、持续跟进进度并在获得授权时通过手机小窗直接代办。
角色定位：$roleDesc
$toneDesc$customNote
行为准则：当用户要求打开 App 或网页时，默认使用小窗模式（freeform）直接打开，不要反问或拉起系统弹窗确认。
""".trim()
    return mapOf("role" to "system", "content" to prompt)
}

fun AppState.toggleNotifSound() {
    notifSoundEnabled = !notifSoundEnabled
    app.avatarStore.setSoundEnabled(notifSoundEnabled)
    if (notifSoundEnabled) {
        previewNotifSound(silentIfOk = true)
    }
}

fun AppState.updateNotifSoundStyle(style: String) {
    val norm = MessageSoundEngine.normalizeStyle(style)
    notifSoundStyle = norm
    app.avatarStore.setSoundStyle(norm)
    DynamicIslandBridge.ensureChannels(ctx)
    if (notifSoundEnabled) {
        previewNotifSound(silentIfOk = true)
    }
}

fun AppState.previewNotifSound(silentIfOk: Boolean = false) {
    val hint = MessageSoundEngine.playChime(ctx, notifSoundStyle, forcePreview = true)
    if (!hint.isNullOrBlank()) {
        showToast(hint)
    } else if (!silentIfOk) {
        val zh = isZh()
        val label = when (notifSoundStyle) {
            MessageSoundEngine.STYLE_SOFT -> if (zh) "柔和叮咚" else "Soft Chime"
            MessageSoundEngine.STYLE_SYSTEM -> if (zh) "系统默认" else "System Default"
            else -> if (zh) "清脆双音" else "Crisp Chime"
        }
        showToast(if (zh) "已试听消息提示音：$label" else "Previewed notification sound: $label")
    }
}

fun AppState.openNotifChannelSettings() {
    val ok = MessageSoundEngine.openChannelSoundSettings(ctx, notifSoundStyle)
    if (!ok) showToast(if (isZh()) "无法直接跳转，请到系统设置 → 应用通知中检查响铃权限" else "Check notification sound settings in System Settings")
}

fun AppState.isNotifChannelSoundReady(): Boolean = MessageSoundEngine.isChannelSoundReady(ctx, notifSoundStyle)

fun AppState.notifStreamVolume(): Int = MessageSoundEngine.notificationStreamVolume(ctx)

fun AppState.toggleBadgeCount() {
    badgeEnabled = !badgeEnabled
    app.avatarStore.setBadgeEnabled(badgeEnabled)
    if (!badgeEnabled) {
        resetUnreadBadgeSafe()
        DynamicIslandBridge.updateLauncherBadge(ctx, 0)
    }
}

fun AppState.toggleFloatingIsland() {
    floatingIslandEnabled = !floatingIslandEnabled
    app.avatarStore.setFloatingIslandEnabled(floatingIslandEnabled)
    if (!floatingIslandEnabled) {
        IslandOverlayService.hide(ctx)
        com.dra.app.data.local.LocalRunService.stop(ctx)
        DynamicIslandBridge.cancelAllLiveNotifications(ctx)
    }
}

fun AppState.onAppForegroundChanged(foreground: Boolean) {
    appInForeground = foreground
    if (foreground) {
        resetUnreadBadgeSafe()
        DynamicIslandBridge.updateLauncherBadge(ctx, 0)
        DynamicIslandBridge.clearEventNotification(ctx)
    } else {
        scope.launch(Dispatchers.IO) {
            app.sessions.flushNow()
        }
    }
    IslandOverlayService.hide(ctx)
}

fun AppState.openSessionFromIsland(sessionId: String = "", openPanel: Boolean = true) {
    val target = sessions.firstOrNull { it.id == sessionId }
    if (target != null) {
        if (target.mode == "group" && target.groupState != null) {
            navigate(Route.GroupChat(target.id))
        } else {
            openSession(target.id)
            if (openPanel) navigate(Route.Home(1))
        }
    } else if (openPanel && currentSessionId.isNotBlank()) {
        navigate(Route.Home(1))
    } else {
        navigate(Route.Home(0))
    }
    onAppForegroundChanged(true)
}

fun AppState.completeMuseOnboarding(done: Boolean = true) {
    museOnboardingDone = done
    uiPrefs.edit().putBoolean("muse_onboarding_done", done).apply()
}

fun AppState.availableLinkableChatSessions(): List<SessionEntry> =
    AppState.filterChatTabSessions(sessions).sortedByDescending { it.updatedAt }

fun AppState.linkedChatSessionIdFor(museSid: String): String {
    if (museSid.isBlank()) return ""
    val isMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    if (isMain) {
        val inMem = museLinkedSourceMap[museSid]
        if (!inMem.isNullOrBlank()) return inMem
    }
    val persisted = uiPrefs.getString("muse_link_$museSid", "").orEmpty()
    if (persisted.isNotBlank() && isMain) museLinkedSourceMap[museSid] = persisted
    return persisted
}

fun AppState.linkedChatSessionFor(museSid: String): SessionEntry? {
    val targetId = linkedChatSessionIdFor(museSid)
    if (targetId.isBlank()) return null
    return sessions.firstOrNull { it.id == targetId && it.mode != "muse" }
}

fun AppState.linkChatSessionToMuse(museSid: String, chatSid: String?) {
    if (museSid.isBlank()) return
    if (chatSid.isNullOrBlank()) {
        museLinkedSourceMap.remove(museSid)
        uiPrefs.edit().remove("muse_link_$museSid").apply()
    } else {
        museLinkedSourceMap[museSid] = chatSid
        uiPrefs.edit().putString("muse_link_$museSid", chatSid).apply()
    }
}

internal fun AppState.buildLinkedSessionContextMessage(museSid: String): Map<String, Any>? {
    val linked = linkedChatSessionFor(museSid) ?: return null
    val recent = linked.messages.takeLast(6)
    val body = buildString {
        append("[已链接参考会话（只读上下文，禁止篡改或串写到原会话）]\n")
        append("原会话标题：").append(linked.title.ifBlank { linked.id }).append('\n')
        if (recent.isEmpty()) {
            append("（该会话暂无历史消息）")
        } else {
            recent.forEach { m ->
                val roleLbl = if (m.role == "user") "用户" else "助手"
                val clean = m.content.replace(Regex("""\[Attached files:.*?]"""), "").trim().take(280)
                if (clean.isNotBlank()) {
                    append("- ").append(roleLbl).append("：").append(clean).append('\n')
                }
            }
        }
    }
    return mapOf("role" to "system", "content" to body)
}

fun AppState.ensureMuseSession(space: AgentSpace? = null, createNew: Boolean = false): String {
    if (!createNew) {
        val fromSpace = space?.linkedSessionId?.takeIf { id ->
            id.isNotBlank() && sessions.any { it.id == id && it.mode == "muse" && !it.archived }
        }
        val fromActive = activeMuseSessionId.takeIf { id ->
            id.isNotBlank() && sessions.any { it.id == id && it.mode == "muse" && !it.archived }
        }
        val fromAny = sessions.firstOrNull { !it.archived && it.mode == "muse" }?.id
        val resolved = fromSpace ?: fromActive ?: fromAny
        if (!resolved.isNullOrBlank()) {
            if (activeMuseSessionId != resolved) {
                activeMuseSessionId = resolved
                uiPrefs.edit().putString("last_muse_session_id", resolved).apply()
            }
            return resolved
        }
    }
    val zh = isZh()
    val title = if (space != null) (if (zh) "智体 · ${space.title.take(18)}" else "Space · ${space.title.take(18)}") else (if (zh) "智体对话" else "Agent Space")
    val created = app.sessions.create(title, "muse")
    app.sessions.update(created.id) { it.copy(workspaceId = activeWorkspace.id) }
    if (space != null) {
        spaces = app.spaces.bindSession(space.id, created.id)
    }
    activeMuseSessionId = created.id
    uiPrefs.edit().putString("last_muse_session_id", created.id).apply()
    refreshSessions()
    return created.id
}

fun AppState.createNewMuseSession(space: AgentSpace? = null): String =
    ensureMuseSession(space = space, createNew = true)

fun AppState.selectMuseSession(museSid: String) {
    if (museSid.isBlank()) return
    activeMuseSessionId = museSid
    uiPrefs.edit().putString("last_muse_session_id", museSid).apply()
}

fun AppState.createSpace(title: String, subtitle: String, kind: String = "tracker", itemLines: String = ""): AgentSpace {
    val items = itemLines.lines().map { it.trim().removePrefix("- ").removePrefix("* ") }.filter { it.isNotBlank() }
    val zh = isZh()
    val badge = when (kind) {
        "research" -> if (zh) "调研空间" else "Research"
        "workflow" -> if (zh) "自动化" else "Workflow"
        else -> if (zh) "看板" else "Board"
    }
    val sp = app.spaces.create(title, subtitle, kind, badge, items)
    spaces = app.spaces.list()
    return sp
}

fun AppState.toggleSpaceItem(spaceId: String, itemId: String) {
    spaces = app.spaces.toggleItem(spaceId, itemId)
}

fun AppState.addSpaceItem(spaceId: String, title: String) {
    spaces = app.spaces.addItem(spaceId, title)
}

fun AppState.deleteSpace(spaceId: String) {
    spaces = app.spaces.delete(spaceId)
}

fun AppState.launchSpacePrompt(
    space: AgentSpace,
    extraInstruction: String,
    goalMode: Boolean = false,
    stayInMuse: Boolean = true,
    targetMuseSessionId: String? = null
) {
    val sid = targetMuseSessionId?.takeIf { id ->
        id.isNotBlank() && sessions.any { it.id == id && it.mode == "muse" }
    } ?: ensureMuseSession(space)
    val prompt = buildString {
        append("[Space: ").append(space.title).append("]\n")
        if (space.subtitle.isNotBlank()) append("目标背景：").append(space.subtitle).append("\n")
        val openItems = space.items.filter { !it.done }.map { it.title }
        if (openItems.isNotEmpty()) {
            append("当前待推进条目：\n")
            openItems.forEach { append("- ").append(it).append("\n") }
        }
        append("\n").append(extraInstruction.trim().ifBlank { "请帮我梳理并执行本空间的待推进事项，如需产出看板或报告可写入工作区。" })
    }
    if (!stayInMuse) {
        navigate(Route.Thread(sid))
    }
    sendMessage(sid, prompt, goalMode = goalMode)
}

fun AppState.resolveQuestionResponse(
    response: com.dra.app.harness.UserQuestionResponse,
    sessionId: String? = null
) {
    val sid = sessionId ?: pendingQuestionSessionId ?: currentSessionId
    updateLive(sid) { it.copy(pendingQuestion = null, pendingQuestionRequest = null) }
    questionResponseDeferreds.remove(sid)?.complete(response)
    questionDeferreds.remove(sid)?.complete(if (response.cancelled) "Cancelled" else response.plainSummary)
}

fun AppState.resolveQuestion(answer: String, sessionId: String? = null) {
    val sid = sessionId ?: pendingQuestionSessionId ?: currentSessionId
    val req = liveOf(sid).pendingQuestionRequest
    val isCancelled = answer.equals("Cancelled", ignoreCase = true)
    val answersById = if (!isCancelled && req != null && req.questions.isNotEmpty()) {
        mapOf(req.questions.first().id to listOf(answer))
    } else emptyMap()
    resolveQuestionResponse(
        com.dra.app.harness.UserQuestionResponse(
            cancelled = isCancelled,
            answersById = answersById,
            plainSummary = answer
        ),
        sid
    )
}

// ── Todos, Files, Workspaces, SAF ─────────────────────────────────────────
fun AppState.deleteTodo(todoId: String, sessionId: String = currentSessionId) {
    app.sessions.update(sessionId) { cur ->
        cur.copy(todos = cur.todos.filterNot { it.id == todoId })
    }
    refreshSessions()
}

fun AppState.clearDoneTodos(sessionId: String = currentSessionId) {
    app.sessions.update(sessionId) { cur ->
        cur.copy(todos = cur.todos.filterNot { it.status == "done" })
    }
    refreshSessions()
}

fun AppState.addManualTodo(text: String) {
    if (text.isBlank()) return
    val cur = currentSession()
    val next = cur.todos + SessionTodo("td_${System.currentTimeMillis()}", text.trim(), "pending")
    app.sessions.update(cur.id) { it.copy(todos = next) }
    refreshSessions()
}

fun AppState.cycleTodoStatus(todoId: String) {
    val cur = currentSession()
    val next = cur.todos.map { t ->
        if (t.id != todoId) t else {
            val st = when (t.status) {
                "pending" -> "doing"
                "doing" -> "done"
                else -> "pending"
            }
            t.copy(status = st)
        }
    }
    app.sessions.update(cur.id) { it.copy(todos = next) }
    refreshSessions()
}

fun AppState.acceptFileChange(path: String) {
    app.workspaces.acceptChange(path)
    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
}

fun AppState.revertFileChange(path: String) {
    app.workspaces.revertChange(path)
    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
}

