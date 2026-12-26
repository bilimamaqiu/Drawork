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


fun AppState.refreshDevicePerms() {
    devicePerms = app.phoneControl.permissionStatus()
    if (devicePerms.accessibilityReady) {
        liveStates.keys.forEach { sid ->
            if (liveOf(sid).missingPermission == "accessibility") {
                updateLive(sid) { it.copy(missingPermission = null) }
            }
        }
    }
    if (devicePerms.locationReady) {
        liveStates.keys.forEach { sid ->
            if (liveOf(sid).missingPermission == "location") {
                updateLive(sid) { it.copy(missingPermission = null) }
            }
        }
    }
    if (devicePerms.allFilesReady) {
        liveStates.keys.forEach { sid ->
            if (liveOf(sid).missingPermission == "storage") {
                updateLive(sid) { it.copy(missingPermission = null) }
            }
        }
    }
    if (app.phoneControl.missingRuntimePermissions().isEmpty()) {
        runtimePermSilentBlocked = false
    }
}

fun AppState.clearMissingPermission(sessionId: String = currentSessionId) {
    updateLive(sessionId) { it.copy(missingPermission = null) }
}

fun AppState.requestBasicPhonePermissions() {
    val missing = app.phoneControl.missingRuntimePermissions()
    when {
        missing.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null ->
            onRequestRuntimePerms?.invoke(missing, "basic")
        !devicePerms.notificationsReady -> {
            showToast(if (isZh()) "正在打开通知设置页，请允许 Drawork 发送实时通知" else "Opening Notification settings; allow Drawork alerts")
            app.phoneControl.openNotificationSettings()
        }
        missing.isNotEmpty() -> {
            showToast(if (isZh()) "系统限制重复弹窗，已打开应用权限页请手动授权" else "Prompt suppressed by OS; opening App Permissions")
            app.phoneControl.openAppDetailsSettings()
        }
        else -> app.phoneControl.openAppDetailsSettings()
    }
}

fun AppState.requestLocationPermission(skipRationale: Boolean = false) {
    if (!skipRationale && !devicePerms.locationReady) {
        promptSensitivePermissionWithRationale("location")
        return
    }
    val locPerms = app.phoneControl.missingLocationPermissions()
    if (locPerms.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
        onRequestRuntimePerms?.invoke(locPerms, "location")
    } else {
        showToast(if (isZh()) "请前往「权限管理 -> 位置信息」开启定位权限" else "Enable Location permission in App Settings")
        app.phoneControl.openAppDetailsSettings()
    }
}

fun AppState.promptNotificationsOnFirstLaunchIfNeeded() {
    if (promptedRuntimePerms || uiPrefs.getBoolean("asked_notif_perm_v3", false)) return
    promptedRuntimePerms = true
    uiPrefs.edit().putBoolean("asked_notif_perm_v3", true).apply()
    val missingNotif = app.phoneControl.missingBasicFirstLaunchPermissions()
    if (missingNotif.isNotEmpty()) {
        onRequestRuntimePerms?.invoke(missingNotif, "init")
    }
}

fun AppState.requestStorageOrAllFilesPermission(skipRationale: Boolean = false) {
    if (!skipRationale && !devicePerms.allFilesReady) {
        promptSensitivePermissionWithRationale("storage")
        return
    }
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        if (!app.phoneControl.openAllFilesAccessSettings()) {
            showToast(if (isZh()) "未能拉起文件授权页，请在应用详情中开启" else "Failed to open All Files Access; enable in App Info")
        }
    } else {
        val missing = app.phoneControl.missingMediaStoragePermissions()
            .filter { it == android.Manifest.permission.READ_EXTERNAL_STORAGE || it == android.Manifest.permission.WRITE_EXTERNAL_STORAGE }
        if (missing.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
            onRequestRuntimePerms?.invoke(missing, "storage")
        } else {
            showToast(if (isZh()) "请前往应用权限页手动开启存储权限" else "Enable Storage permission in App Settings")
            app.phoneControl.openAppDetailsSettings()
        }
    }
}

fun AppState.promptSensitivePermissionWithRationale(kind: String, sessionId: String = "") {
    pendingPermRationale = when (kind) {
        "accessibility" -> PendingPermRationale(
            key = "accessibility",
            titleZh = "需要开启「无障碍辅助服务」",
            titleEn = "Accessibility Service Required",
            whyZh = "仅在你要求 AI 协助点击/输入第三方 App 界面时，用无障碍桥接替代人工点击（操作前可设硬闸确认）。",
            whyEn = "Needed only when you ask the agent to tap or type inside another app via Accessibility.",
            missingZh = "不开启：无法跨 App 代点屏幕；对话、Python/Node 内核、文件表格与网页检索仍 100% 正常使用。",
            missingEn = "If skipped: cross-app screen taps won't run; chat, Python/Node kernel, spreadsheets & web tools still work.",
            sessionId = sessionId
        )
        "storage", "all_files" -> PendingPermRationale(
            key = "storage",
            titleZh = "需要「所有文件访问权限」",
            titleEn = "All-Files Storage Access",
            whyZh = "用于直接读写你指定手机目录中的表格、代码、音频与下载文档。",
            whyEn = "Lets the agent, Python, Node.js, and Git read/write files inside chosen device folders.",
            missingZh = "不开启：你依然可以使用内置沙盒工作区或「单目录 SAF 授权」（无需全局文件权限）。",
            missingEn = "If skipped: you can still use the sandbox workspace or pick a single SAF folder anytime.",
            sessionId = sessionId
        )
        "overlay" -> PendingPermRationale(
            key = "overlay",
            titleZh = "需要「悬浮窗显示权限」",
            titleEn = "Display Over Other Apps",
            whyZh = "用于显示内置迷你浏览器、执行进度小窗以及一键急停悬浮胶囊。",
            whyEn = "Shows the floating mini-browser and emergency stop pill during on-screen automation.",
            missingZh = "不开启：悬浮小窗与急停胶囊不显示，可在应用内或通知栏停止任务。",
            missingEn = "If skipped: floating overlays stay hidden; you can still stop tasks from notifications.",
            sessionId = sessionId
        )
        "location" -> PendingPermRationale(
            key = "location",
            titleZh = "需要「位置信息权限」",
            titleEn = "Device Location Access",
            whyZh = "仅在你主动询问附近地点、天气或本地导航工具时读取一次经纬度。",
            whyEn = "Read only when you invoke location-aware tools such as local weather or nearby search.",
            missingZh = "不开启：位置相关工具无法读取坐标，不影响其余全部能力。",
            missingEn = "If skipped: GPS/location tools remain inactive; all other features work normally.",
            sessionId = sessionId
        )
        else -> PendingPermRationale(
            key = kind,
            titleZh = "需要系统通知与基础运行时权限",
            titleEn = "Notifications & Runtime Permission",
            whyZh = "用于在后台长任务完成、等待审批确认或定时任务触发时及时通知你。",
            whyEn = "Delivers live progress, approval prompts, and background schedule alerts.",
            missingZh = "不开启：后台完成与审批弹窗无法通过状态栏提醒你。",
            missingEn = "If skipped: background task alerts won't appear in notifications.",
            sessionId = sessionId
        )
    }
}

fun AppState.dismissPendingPermRationale() {
    val cur = pendingPermRationale ?: return
    if (cur.sessionId.isNotBlank()) clearMissingPermission(cur.sessionId)
    pendingPermRationale = null
}

fun AppState.confirmPendingPermRationale() {
    val cur = pendingPermRationale ?: return
    pendingPermRationale = null
    when (cur.key) {
        "accessibility" -> openAccessibilitySettings(skipRationale = true)
        "location" -> requestLocationPermission(skipRationale = true)
        "storage", "all_files" -> requestStorageOrAllFilesPermission(skipRationale = true)
        "overlay" -> openOverlaySettings(skipRationale = true)
        "battery" -> openBatteryOptimizationSettings()
        else -> requestBasicPhonePermissions()
    }
    if (cur.sessionId.isNotBlank()) clearMissingPermission(cur.sessionId)
}

fun AppState.startPermissionPipeline() {
    refreshDevicePerms()
    showPermPipelineModal = true
    val missingRuntime = app.phoneControl.missingRuntimePermissions()
    if (missingRuntime.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
        permPipelineActive = true
        permPipelineLastKey = "runtime"
        onRequestRuntimePerms?.invoke(missingRuntime, "pipeline")
    }
}

fun AppState.executePermissionStep(key: String) {
    if (key == "runtime") {
        val missing = app.phoneControl.missingRuntimePermissions()
        if (missing.isNotEmpty() && !runtimePermSilentBlocked && onRequestRuntimePerms != null) {
            permPipelineActive = true
            permPipelineLastKey = "runtime"
            onRequestRuntimePerms?.invoke(missing, "pipeline")
        } else {
            permPipelineLastKey = "runtime"
            app.phoneControl.openAppDetailsSettings()
        }
        return
    }
    permPipelineActive = true
    permPipelineLastKey = key
    if (!app.phoneControl.openPermissionStep(key)) {
        showToast(if (isZh()) "未能拉起对应系统页面，已跳转应用详情手动开启" else "Opening App Info to grant permission manually")
        app.phoneControl.openAppDetailsSettings()
    }
}

fun AppState.advancePermissionPipeline() {
    refreshDevicePerms()
    val steps = app.phoneControl.permissionPipelineSteps()
    val next = steps.firstOrNull { !it.granted }
    if (next == null) {
        permPipelineActive = false
        permPipelineLastKey = ""
        showToast(if (isZh()) "核心手机权限已全部就绪 (${devicePerms.grantedCount}/${devicePerms.totalCount})" else "All core permissions ready (${devicePerms.grantedCount}/${devicePerms.totalCount})")
        return
    }
    executePermissionStep(next.key)
}

fun AppState.onActivityResumed() {
    refreshDevicePerms()
    if (permPipelineActive && permPipelineLastKey.isNotBlank()) {
        val steps = app.phoneControl.permissionPipelineSteps()
        val prevDone = steps.firstOrNull { it.key == permPipelineLastKey }?.granted == true
        if (prevDone) {
            val next = steps.firstOrNull { !it.granted }
            if (next == null) {
                permPipelineActive = false
                permPipelineLastKey = ""
                showToast(if (isZh()) "权限流水线已完成：全部核心权限就绪" else "Permission setup complete")
            } else if (next.key != "accessibility") {
                // Auto-advance for single-tap system APIs (battery/overlay/files) once previous was granted
                executePermissionStep(next.key)
            } else {
                permPipelineLastKey = ""
            }
        }
    }
}

fun AppState.requestAllMissingDevicePermsSmart() {
    startPermissionPipeline()
    val steps = app.phoneControl.permissionPipelineSteps()
    val firstSpecial = steps.firstOrNull { !it.granted && it.key != "runtime" }
    val missingRuntime = app.phoneControl.missingRuntimePermissions()
    if (missingRuntime.isEmpty() && firstSpecial != null) {
        executePermissionStep(firstSpecial.key)
    } else if (missingRuntime.isEmpty() && firstSpecial == null) {
        permPipelineActive = false
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "All key phone permissions granted" else "核心手机权限已全部就绪")
    }
}

fun AppState.onRuntimePermsSilentOrDenied(mode: String, denied: List<String>) {
    refreshDevicePerms()
    if (mode == "pipeline") {
        runtimePermSilentBlocked = denied.isNotEmpty()
        val next = app.phoneControl.permissionPipelineSteps().firstOrNull { !it.granted && it.key != "runtime" }
        if (next != null) {
            executePermissionStep(next.key)
        }
        return
    }
    if (denied.isEmpty() || mode == "init") return
    runtimePermSilentBlocked = true
    when (mode) {
        "smart" -> {
            val zh = isZh()
            when {
                !devicePerms.notificationsReady -> {
                    showToast(if (zh) "系统已拦截通知弹窗，正在前往通知设置页" else "Opening Notification settings")
                    app.phoneControl.openNotificationSettings()
                }
                !devicePerms.allFilesReady -> {
                    showToast(if (zh) "正在前往「所有文件访问权限」" else "Opening All-Files access settings")
                    requestStorageOrAllFilesPermission()
                }
                !devicePerms.accessibilityReady -> {
                    showToast(if (zh) "正在前往无障碍设置" else "Opening Accessibility settings")
                    app.phoneControl.openAccessibilitySettings()
                }
                !devicePerms.batteryUnrestrictedReady -> {
                    showToast(if (zh) "正在前往电池无限制设置" else "Opening Battery settings")
                    app.phoneControl.openBatteryOptimizationSettings()
                }
                !devicePerms.overlayReady -> {
                    showToast(if (zh) "正在前往悬浮窗权限设置" else "Opening Overlay permission settings")
                    app.phoneControl.openOverlaySettings()
                }
                else -> {
                    showToast(if (zh) "部分权限曾被拒绝，已打开应用权限页手动开启" else "Opening App Settings to grant denied permissions")
                    app.phoneControl.openAppDetailsSettings()
                }
            }
        }
        "basic" -> {
            val zh = isZh()
            if (android.Manifest.permission.POST_NOTIFICATIONS in denied) {
                showToast(if (zh) "系统未弹出授权框，已打开系统通知设置" else "Opening Notification settings")
                app.phoneControl.openNotificationSettings()
            } else {
                showToast(if (zh) "系统未弹出授权框，已跳转应用权限页" else "Opening App Permissions page")
                app.phoneControl.openAppDetailsSettings()
            }
        }
        else -> {
            showToast(if (isZh()) "系统未弹出授权框，已跳转应用权限页手动开启" else "Opening App Permissions page")
            app.phoneControl.openAppDetailsSettings()
        }
    }
}

fun AppState.onMissingPermissionAction(kind: String, sessionId: String = currentSessionId) {
    when (kind) {
        "accessibility", "location", "storage", "all_files", "overlay" -> promptSensitivePermissionWithRationale(kind, sessionId)
        "battery" -> {
            openBatteryOptimizationSettings()
            clearMissingPermission(sessionId)
        }
        else -> {
            requestBasicPhonePermissions()
            clearMissingPermission(sessionId)
        }
    }
}

fun AppState.openSafPicker() {
    onOpenSafPicker?.invoke()
}

fun AppState.openAccessibilitySettings(skipRationale: Boolean = false) {
    if (!skipRationale && !devicePerms.accessibilityReady) {
        promptSensitivePermissionWithRationale("accessibility")
        return
    }
    val zh = isZh()
    showToast(if (zh) "请在无障碍列表中开启 Drawork；若开关灰显，点「应用详情」右上角⋮允许受限制的设置" else "Enable Drawork in Accessibility; if greyed out, allow Restricted Settings in App Info")
    if (!app.phoneControl.openAccessibilitySettings()) {
        showToast(if (zh) "未能直接拉起无障碍页，请前往系统设置 -> 辅助功能" else "Open System Settings -> Accessibility manually")
    }
}

fun AppState.openOverlaySettings(skipRationale: Boolean = false) {
    if (!skipRationale && !devicePerms.overlayReady) {
        promptSensitivePermissionWithRationale("overlay")
        return
    }
    if (!app.phoneControl.openOverlaySettings()) {
        showToast(if (isZh()) "未能打开悬浮窗设置，请在应用详情中授权" else "Open App Info to enable Display Over Other Apps")
    }
}

fun AppState.openBatteryOptimizationSettings() {
    if (!app.phoneControl.openBatteryOptimizationSettings()) {
        showToast(if (isZh()) "未能打开电池策略页面，请在系统设置中设为无限制" else "Set Battery usage to Unrestricted in System Settings")
    }
}

fun AppState.openAutoStartSettings() {
    if (!app.phoneControl.openAutoStartSettings()) {
        showToast(if (isZh()) "未能定位自启动页，请在系统管家允许自启动" else "Enable Auto-Start in System Manager if applicable")
    }
}

fun AppState.openAppDetailsSettings() {
    if (!app.phoneControl.openAppDetailsSettings()) {
        showToast(if (isZh()) "无法打开应用详情页" else "Cannot open App Info")
    }
}

fun AppState.openAllFilesAccessSettings() {
    if (!app.phoneControl.openAllFilesAccessSettings()) {
        showToast(if (isZh()) "无法打开所有文件权限页" else "Cannot open All Files Access settings")
    }
}

fun AppState.resolveApproval(outcome: ApprovalOutcome, sessionId: String? = null) {
    val sid = sessionId ?: pendingApprovalSessionId ?: currentSessionId
    updateLive(sid) { it.copy(pendingApproval = null) }
    approvalDeferreds.remove(sid)?.complete(outcome)
    gateAudits = TurnsLedger.recentGates(12)
    if (currentRoute is Route.Approval && pendingApproval == null) popBack()
}
val AppState.sandboxMode: SandboxMode get() = SandboxMode.fromRaw(tier)

fun AppState.setSandboxMode(mode: SandboxMode) {
    val mapped = when (mode) {
        SandboxMode.READ_ONLY -> AccessTier.READ_ONLY
        SandboxMode.WORKSPACE_WRITE -> AccessTier.GUARDED
        SandboxMode.FULL_ACCESS -> AccessTier.FREE
    }
    setAccessTier(mapped)
}

fun AppState.refreshSandboxAudits() {
    sandboxAudits = SandboxPolicy.recentAudits(40)
}

fun AppState.setAccessTier(newTier: String) {
    val n = AccessTier.normalize(newTier)
    tier = n
    uiPrefs.edit().putString("tier", n).apply()
    val en = com.dra.app.ui.S.lang(ctx) == "en"
    when (n) {
        AccessTier.READ_ONLY -> showToast(
            if (en) "Sandbox set to Read-Only (writes, shell & UI actions blocked)"
            else "沙箱已切换为「只读」（仅允许读取，禁止修改文件与执行脚本）"
        )
        AccessTier.FREE -> showToast(
            if (en) "Sandbox set to Full Access (cross-folder & UI control unlocked with risk backups)"
            else "沙箱已切换为「完全访问」（已启用自动快照备份与高危硬闸倒计时）"
        )
        else -> showToast(
            if (en) "Sandbox set to Workspace Write (mutations confined to workspace)"
            else "沙箱已切换为「工作区内可修改」（所有修改与脚本严格限定于当前工作区）"
        )
    }
}

fun AppState.toggleFreeRiskPromptEnabled() {
    freeRiskPromptEnabled = !freeRiskPromptEnabled
    uiPrefs.edit().putBoolean("free_risk_prompt_enabled", freeRiskPromptEnabled).apply()
}

internal fun AppState.requestApprovalSync(sid: String, req: PendingApproval): ApprovalOutcome {
    if (app.harness.isAborted(sid)) return ApprovalOutcome.DENY
    val def = CompletableDeferred<ApprovalOutcome>()
    approvalDeferreds.put(sid, def)?.complete(ApprovalOutcome.DENY)
    scope.launch {
        if (app.harness.isAborted(sid) || approvalDeferreds[sid] !== def) return@launch
        updateLive(sid) { it.copy(pendingApproval = req) }
        val notHere = !appInForeground || currentRoute !is Route.Approval
        if (!appInForeground && badgeEnabled) {
            val b = incrementUnreadBadgeSafe()
            DynamicIslandBridge.updateLauncherBadge(ctx, b)
        }
        if (notHere) {
            DynamicIslandBridge.notifyEventWithSound(
                ctx = ctx,
                title = if (isZh()) "Drawork 需要确认操作" else "Drawork Action Approval",
                body = "${req.tool}: ${req.detail.ifBlank { req.title }.take(60)}",
                sessionId = sid,
                badgeCount = unreadBadgeCount,
                withSound = notifSoundEnabled,
                withBadge = badgeEnabled,
                openTaskPanel = true,
                notificationKey = "appr_${req.id}",
                soundStyle = notifSoundStyle
            )
        } else if (notifSoundEnabled) {
            MessageSoundEngine.playChime(ctx, notifSoundStyle)
        }
        if (currentRoute !is Route.Approval) {
            navigate(Route.Approval)
        }
    }
    return try {
        if (app.harness.isAborted(sid)) {
            ApprovalOutcome.DENY
        } else {
            runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(300_000L) { def.await() } ?: ApprovalOutcome.DENY
            }
        }
    } finally {
        approvalDeferreds.remove(sid, def)
        scope.launch {
            updateLive(sid) { if (it.pendingApproval?.id == req.id) it.copy(pendingApproval = null) else it }
        }
    }
}

internal fun AppState.askUserQuestionRequestSync(
    sid: String,
    req: com.dra.app.harness.UserQuestionRequest
): com.dra.app.harness.UserQuestionResponse {
    if (app.harness.isAborted(sid)) return com.dra.app.harness.UserQuestionResponse(cancelled = true, plainSummary = "Cancelled")
    val def = CompletableDeferred<com.dra.app.harness.UserQuestionResponse>()
    questionResponseDeferreds.put(sid, def)?.complete(com.dra.app.harness.UserQuestionResponse(cancelled = true, plainSummary = "Cancelled"))
    scope.launch {
        if (app.harness.isAborted(sid) || questionResponseDeferreds[sid] !== def) return@launch
        updateLive(sid) { it.copy(pendingQuestion = req.summaryText, pendingQuestionRequest = req) }
        val inCurrentChat = (currentRoute is Route.Home && (currentRoute as Route.Home).tab == 0 && currentSessionId == sid) ||
            (currentRoute as? Route.Thread)?.sessionId == sid
        if (!appInForeground || !inCurrentChat) {
            if (!appInForeground && badgeEnabled) {
                val b = incrementUnreadBadgeSafe()
                DynamicIslandBridge.updateLauncherBadge(ctx, b)
            }
            DynamicIslandBridge.notifyEventWithSound(
                ctx = ctx,
                title = if (isZh()) "Drawork 等待你的回复" else "Drawork Awaits Reply",
                body = req.summaryText.replace('\n', ' ').take(96),
                sessionId = sid,
                badgeCount = unreadBadgeCount,
                withSound = notifSoundEnabled,
                withBadge = badgeEnabled,
                openTaskPanel = false,
                notificationKey = "ask_$sid",
                soundStyle = notifSoundStyle
            )
        } else if (notifSoundEnabled) {
            MessageSoundEngine.playChime(ctx, notifSoundStyle)
        }
    }
    return try {
        if (app.harness.isAborted(sid)) {
            com.dra.app.harness.UserQuestionResponse(cancelled = true, plainSummary = "Cancelled")
        } else {
            runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(300_000L) { def.await() }
                    ?: com.dra.app.harness.UserQuestionResponse(
                        cancelled = true,
                        plainSummary = "Timed out after 5 minutes"
                    )
            }
        }
    } finally {
        questionResponseDeferreds.remove(sid, def)
        scope.launch {
            updateLive(sid) {
                if (it.pendingQuestionRequest?.id == req.id) it.copy(pendingQuestion = null, pendingQuestionRequest = null) else it
            }
        }
    }
}

internal fun AppState.askUserQuestionSync(sid: String, question: String): String {
    val req = com.dra.app.harness.UserQuestionCodec.fromLegacyString(question)
    val resp = askUserQuestionRequestSync(sid, req)
    return if (resp.cancelled) "Cancelled" else resp.plainSummary.ifBlank { "OK" }
}

