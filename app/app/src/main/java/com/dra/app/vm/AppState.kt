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
import androidx.compose.runtime.mutableFloatStateOf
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

/**
 * Navigation routes for Drawork (pure on-device AI Agent + BYOK models).
 */
sealed class Route {
    data class Home(val tab: Int = 0) : Route() // 0=Main Chat (bottom nav removed; Panel/Caps/Profile merged into Settings)
    object Onboarding : Route()
    object Tasks : Route()
    data class Thread(val sessionId: String) : Route()
    data class GroupChat(val sessionId: String) : Route()
    object Drule : Route()
    object Approval : Route()
    object Process : Route()
    object Files : Route()
    object Preview : Route()
    object Jobs : Route()
    object Agents : Route()
    object ToolList : Route()
    object Market : Route()
    object Skills : Route()
    object Mcp : Route()
    object Memory : Route()
    object Tier : Route()
    object PhoneUse : Route()
    object Backends : Route()
    object Settings : Route()
    object About : Route()
    object Models : Route()
    object Workspaces : Route()
    object Diag : Route()
    data class GitManager(val initialSessionId: String? = null) : Route()
}

data class SessionLiveState(
    val running: Boolean = false,
    val pausedByStop: Boolean = false,
    val runStartedAt: Long = 0L,
    val streamingText: String = "",
    val streamingReasoning: String = "",
    val currentTurnId: String = "",
    val currentTurnSteps: List<ProcessStep> = emptyList(),
    val videoFastLook: VideoAnalysisResult? = null,
    val videoProgress: VideoProgressState? = null,
    val pendingApproval: PendingApproval? = null,
    val pendingQuestion: String? = null,
    val pendingQuestionRequest: UserQuestionRequest? = null,
    val missingPermission: String? = null,
    val pendingSteers: List<String> = emptyList(),
    val streamFirstTokAt: Long = 0L,
    val streamEstTokens: Int = 0,
    val streamGenMs: Long = 0L,
    val turnBackendId: String = "",
    val turnModelLabel: String = ""
)

data class MarketInstallState(
    val entryId: String,
    val title: String,
    val phase: String, // "resolve" | "download" | "extract" | "uninstall" | "done" | "error"
    val progress: Float?,
    val note: String,
    val error: String = ""
)

data class PendingPermRationale(
    val key: String,
    val titleZh: String,
    val titleEn: String,
    val whyZh: String,
    val whyEn: String,
    val missingZh: String,
    val missingEn: String,
    val revocableZh: String = "可在「系统设置 -> 应用权限」随时关闭，不影响其余本地工具。",
    val revocableEn: String = "You can turn this off anytime in System Settings without losing other tools.",
    val sessionId: String = ""
)

data class ComposerChip(
    val kind: String, // "goal" | "plan" | "compact" | "models" | "session" | "turn"
    val label: String,
    val value: String = ""
)

data class QueuedComposerTurn(
    val text: String,
    val goalMode: Boolean = false,
    val multiModels: List<Pair<String, String>> = emptyList(),
    val attachments: List<String> = emptyList()
)

class AppState(context: Context) {
    internal val ctx: Context = context.applicationContext
    val app = DraApp.instance
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val uiPrefs = ctx.getSharedPreferences("dra_app_prefs", Context.MODE_PRIVATE)
    internal val videoUriNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    internal val videoUriSizes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val videoStoryboardCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>() // pathOrUri -> (storyboardRel, metaNote)
    internal val undoLock = Any()

    // Navigation backstack
    val backStack = mutableStateListOf<Route>()
    val currentRoute: Route get() = backStack.lastOrNull() ?: initialRoute()
    var drawerOpen by mutableStateOf(false)
    var toastMessage by mutableStateOf<String?>(null)

    // Local BYOK model state
    var byokProviders by mutableStateOf(app.byok.listProviders())
    internal val initSel = run {
        val (pid, mid) = app.byok.activeSelection()
        val matched = byokProviders.firstOrNull { it.id == pid }
        when {
            matched != null -> pid to mid.ifBlank { matched.models.firstOrNull().orEmpty() }
            else -> {
                val firstReady = byokProviders.firstOrNull { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
                if (firstReady != null) {
                    firstReady.id to firstReady.models.first()
                } else {
                    "" to ""
                }
            }
        }
    }
    var activeProviderId by mutableStateOf(initSel.first)
    var activeModelId by mutableStateOf(initSel.second)
    var effortLevel by mutableStateOf(app.byok.effortLevel())
    var maxTokensOverride by mutableIntStateOf(app.byok.maxTokensOverride())
    var maxContextOverride by mutableIntStateOf(app.byok.maxContextOverride())

    // Global kernel & reply style (persisted & injected across Cloud, BYOK, Desktop-BYOK, and all Subagents)
    var replyStylePreset by mutableStateOf(app.kernelConfig.current().replyStylePreset)
        internal set
    var conciseActionFirst by mutableStateOf(app.kernelConfig.current().conciseActionFirst)
        internal set
    var customGlobalDirective by mutableStateOf(app.kernelConfig.current().customGlobalDirective)
        internal set

    // Non-colliding right-side inspector drawers (independent of left DrawerPanel & FloatingMiniBrowserOverlay)
    var inspectingSubagentId by mutableStateOf<String?>(null)
    var inspectingJobId by mutableStateOf<String?>(null)

    // Crash recovery, WorkManager scheduled tasks, @Role templates, image doodle & share intake
    var pendingCrash by mutableStateOf<CrashSnapshot?>(CrashGuard.loadPendingCrash(ctx))
    var scheduledTasks by mutableStateOf(app.scheduler.list())
    var subagentTemplates by mutableStateOf(app.subagentTemplates.list())
    var doodleImagePath by mutableStateOf<String?>(null)
    var composerDraftOverride by mutableStateOf<String?>(null)

    // Modular isolated controllers (reduces Compose recomposition fanout & keeps AppState lean)
    val voiceState = VoiceStateController(
        app = app,
        scope = scope,
        isZh = { isZh() },
        onToast = { showToast(it) },
        onModelReadyAutoTranscribe = { autoTranscribePendingVoiceIfAny() }
    )
    val updateQuotaState = UpdateAndQuotaController(ctx = ctx, app = app, scope = scope)

    var asrModelReady: Boolean
        get() = voiceState.asrModelReady
        set(v) { voiceState.asrModelReady = v }
    val asrDownloading: Boolean get() = voiceState.asrDownloading
    val asrDownloadFraction: Float get() = voiceState.asrDownloadFraction
    val asrDownloadDoneMb: Float get() = voiceState.asrDownloadDoneMb
    val asrDownloadTotalMb: Float get() = voiceState.asrDownloadTotalMb
    val asrDownloadPhase: String get() = voiceState.asrDownloadPhase
    val asrDownloadMirror: String get() = voiceState.asrDownloadMirror
    val asrDownloadError: String get() = voiceState.asrDownloadError
    var showAsrDownloadDialog: Boolean
        get() = voiceState.showAsrDownloadDialog
        set(v) { voiceState.showAsrDownloadDialog = v }
    val playingVoiceMsgId: String? get() = voiceState.playingVoiceMsgId
    val playingVoiceProgress: Float get() = voiceState.playingVoiceProgress
    val speakingMsgId: String? get() = voiceState.speakingMsgId
    val dailyUsageBars: List<com.dra.app.harness.DailyUsageBar> get() = updateQuotaState.dailyUsageBars
    val usageTrendLoading: Boolean get() = updateQuotaState.usageTrendLoading
    internal var pendingVoiceAutoTranscribe: Pair<String, String>? = null

    fun dismissPendingCrash() {
        CrashGuard.dismissPendingCrash(ctx)
        pendingCrash = null
    }

    fun copyCrashDiagnostics(snap: CrashSnapshot? = pendingCrash) {
        val text = CrashGuard.buildDiagnosticBundle(ctx, snap)
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("drawork_diag", text))
        }
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Copied sanitized diagnostics" else "已复制脱敏诊断与崩溃堆栈")
    }

    fun shareCrashDiagnostics(snap: CrashSnapshot? = pendingCrash) {
        val text = CrashGuard.buildDiagnosticBundle(ctx, snap)
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Drawork v${localVersionName()} Diagnostics")
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "Share Diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { copyCrashDiagnostics(snap) }
    }

    internal fun isZh(): Boolean = com.dra.app.ui.S.lang(ctx) != "en"

    fun openGitHubFeedbackIssue(snap: CrashSnapshot? = pendingCrash) {
        val url = CrashGuard.buildGitHubIssueUrl(ctx, localVersionName(), snap)
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showToast(if (!isZh()) "Unable to open browser for GitHub Issues" else "未能拉起浏览器打开 GitHub Issues")
        }
    }

    var updateChecking by mutableStateOf(false)
    var kernelTasksList by mutableStateOf(app.kernelTasks.listAll())
    var budgetRevision by mutableIntStateOf(0)
    var updateResult by mutableStateOf<UpdateCheckResult?>(null)
    var showUpdateDialog by mutableStateOf(false)
    var autoCheckUpdates by mutableStateOf(uiPrefs.getBoolean("auto_check_updates", true))
    var allowLanCleartextModels by mutableStateOf(
        uiPrefs.getBoolean("allow_lan_cleartext_models", false).also { PhoneHttp.allowLanCleartextModels = it }
    )
    var publicMirrorEnabled by mutableStateOf(
        uiPrefs.getBoolean("public_mirror_enabled", false).also { app.workspaces.publicMirrorEnabled = it }
    )

    fun setAutoCheckUpdatesEnabled(enabled: Boolean) {
        autoCheckUpdates = enabled
        uiPrefs.edit().putBoolean("auto_check_updates", enabled).apply()
    }

    fun setAllowLanCleartextModelsEnabled(enabled: Boolean) {
        allowLanCleartextModels = enabled
        PhoneHttp.allowLanCleartextModels = enabled
        uiPrefs.edit().putBoolean("allow_lan_cleartext_models", enabled).apply()
    }

    fun updatePublicMirrorEnabled(enabled: Boolean) {
        publicMirrorEnabled = enabled
        app.workspaces.publicMirrorEnabled = enabled
        uiPrefs.edit().putBoolean("public_mirror_enabled", enabled).apply()
    }

    fun checkForAppUpdates(openDialog: Boolean = true, manual: Boolean = true) {
        if (updateChecking) return
        if (openDialog) showUpdateDialog = true
        updateChecking = true
        val ver = localVersionName()
        scope.launch {
            val res = withContext(Dispatchers.IO) { AppUpdateEngine.fetchUpdates(currentVersion = ver) }
            updateChecking = false
            updateResult = res
            uiPrefs.edit().putLong("last_update_check_ms", System.currentTimeMillis()).apply()
            if (manual && res.error.isNotBlank()) {
                showToast(if (isZh()) "检查更新失败：${res.error}" else "Update check failed: ${res.error}")
            } else if (manual && !openDialog) {
                showToast(
                    if (res.hasUpdate) {
                        if (isZh()) "发现新版本 ${res.latestRelease?.tagName.orEmpty()}" else "New release ${res.latestRelease?.tagName.orEmpty()} available"
                    } else {
                        if (isZh()) "当前已是最新版本 v$ver" else "Up to date (v$ver)"
                    }
                )
            }
        }
    }

    fun openExternalUrl(url: String) {
        val target = url.trim()
        if (target.isBlank()) return
        val baseIntent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val directOk = runCatching {
            ctx.startActivity(baseIntent)
            true
        }.getOrDefault(false)
        if (directOk) return
        val chooserOk = runCatching {
            val chooser = Intent.createChooser(baseIntent, if (isZh()) "选择浏览器打开登录" else "Open in browser")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(chooser)
            true
        }.getOrDefault(false)
        if (chooserOk) return
        // Guarantee login always opens somewhere on OEMs with background launch restrictions (e.g. ColorOS)
        openMiniBrowser(target, if (isZh()) "账号登录" else "Sign In")
        showToast(if (isZh()) "系统浏览器未能拉起，已切至内置小窗" else "Browser launch blocked — opened in Mini-Browser")
    }

    fun copyUpdateChecksum(sha256: String) {
        if (sha256.isBlank()) return
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("drawork_sha256", sha256))
            showToast(if (isZh()) "已复制 SHA-256 校验值" else "SHA-256 copied to clipboard")
        }
    }

    // Sessions & per-session concurrent streaming state
    var sessions by mutableStateOf(app.sessions.all())
    var currentSessionId by mutableStateOf(sessions.firstOrNull { it.mode != "muse" }?.id ?: sessions.firstOrNull()?.id ?: "sess_welcome")
    var activeMuseSessionId by mutableStateOf(uiPrefs.getString("last_muse_session_id", "").orEmpty())
    val museLinkedSourceMap = mutableStateMapOf<String, String>()
    var museOnboardingDone by mutableStateOf(uiPrefs.getBoolean("muse_onboarding_done", false))
    var sessionWorkspaceScope by mutableStateOf(uiPrefs.getString("sess_ws_scope", "all") ?: "all") // "current" | "all"
    var sessionSortBy by mutableStateOf(uiPrefs.getString("sess_sort", "smart") ?: "smart") // "smart" | "recent" | "title"
    val liveStates = mutableStateMapOf<String, SessionLiveState>()
    internal val turnGenerations = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    internal val approvalDeferreds = ConcurrentHashMap<String, CompletableDeferred<ApprovalOutcome>>()
    internal val questionDeferreds = ConcurrentHashMap<String, CompletableDeferred<String>>()
    internal val questionResponseDeferreds = ConcurrentHashMap<String, CompletableDeferred<UserQuestionResponse>>()
    internal val unreadBadgeAtomic = java.util.concurrent.atomic.AtomicInteger(0)

    fun incrementUnreadBadgeSafe(): Int {
        val next = unreadBadgeAtomic.incrementAndGet()
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            unreadBadgeCount = next
        } else {
            scope.launch(Dispatchers.Main) { unreadBadgeCount = next }
        }
        return next
    }

    fun resetUnreadBadgeSafe() {
        unreadBadgeAtomic.set(0)
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            unreadBadgeCount = 0
        } else {
            scope.launch(Dispatchers.Main) { unreadBadgeCount = 0 }
        }
    }

    internal fun nextTurnGeneration(sessionId: String): Long =
        turnGenerations.computeIfAbsent(sessionId) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()

    internal fun currentTurnGeneration(sessionId: String): Long =
        turnGenerations[sessionId]?.get() ?: 0L

    fun liveOf(sessionId: String): SessionLiveState = liveStates[sessionId] ?: SessionLiveState()
    fun isSessionRunning(sessionId: String): Boolean = liveStates[sessionId]?.running == true
    val runningSessionIds: Set<String> get() = liveStates.filterValues { it.running }.keys
    val anyRunning: Boolean get() = liveStates.values.any { it.running }

    internal fun updateLive(sessionId: String, fn: (SessionLiveState) -> SessionLiveState) {
        liveStates[sessionId] = fn(liveStates[sessionId] ?: SessionLiveState())
    }

    val running: Boolean get() = isSessionRunning(currentSessionId)
    val pausedByStop: Boolean get() = liveOf(currentSessionId).pausedByStop
    val runStartedAt: Long get() = liveOf(currentSessionId).runStartedAt
    val streamingText: String get() = liveOf(currentSessionId).streamingText
    val streamingReasoning: String get() = liveOf(currentSessionId).streamingReasoning
    var showProcessInline by mutableStateOf(uiPrefs.getBoolean("show_process_inline", true))
    var showThinkingInline by mutableStateOf(uiPrefs.getBoolean("show_thinking_inline", false))
    internal val sessionAttachments = mutableStateMapOf<String, List<String>>()
    var activeAttachmentTargetId by mutableStateOf("")
    val pendingAttachments: List<String>
        get() = sessionAttachments[activeAttachmentTargetId.ifBlank { currentSessionId }].orEmpty()

    fun pendingAttachmentsFor(sessionId: String? = null): List<String> =
        sessionAttachments[sessionId?.takeIf { it.isNotBlank() } ?: activeAttachmentTargetId.ifBlank { currentSessionId }].orEmpty()

    fun addPendingAttachment(path: String, sessionId: String? = null) {
        val clean = path.trim()
        if (clean.isBlank()) return
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: activeAttachmentTargetId.ifBlank { currentSessionId }
        val cur = sessionAttachments[sid].orEmpty()
        if (clean !in cur) sessionAttachments[sid] = cur + clean
    }

    fun removePendingAttachment(path: String, sessionId: String? = null) {
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: activeAttachmentTargetId.ifBlank { currentSessionId }
        val cur = sessionAttachments[sid].orEmpty()
        val next = cur.filterNot { it == path }
        if (next.isEmpty()) sessionAttachments.remove(sid) else sessionAttachments[sid] = next
    }

    fun takePendingAttachments(sessionId: String? = null): List<String> {
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: activeAttachmentTargetId.ifBlank { currentSessionId }
        return sessionAttachments.remove(sid).orEmpty()
    }

    val composerChipsMap = mutableStateMapOf<String, List<ComposerChip>>()
    val sessionQueues = mutableStateMapOf<String, List<String>>()
    internal val sessionQueuedTurns = mutableStateMapOf<String, List<QueuedComposerTurn>>()
    internal val slotWaitQueue = ArrayDeque<String>()
    var maxConcurrentTurns by mutableIntStateOf(uiPrefs.getInt("max_conc_turns", 4).coerceIn(1, 6))

    fun queuedFor(sessionId: String = currentSessionId): List<String> = sessionQueues[sessionId].orEmpty()

    fun setMaxConcurrentTurnsLimit(limit: Int) {
        val clamped = limit.coerceIn(1, 6)
        maxConcurrentTurns = clamped
        uiPrefs.edit().putInt("max_conc_turns", clamped).apply()
    }
    var devicePerms by mutableStateOf(app.phoneControl.permissionStatus())
    val activeVideoFastLook: VideoAnalysisResult? get() = liveOf(currentSessionId).videoFastLook
    val activeVideoProgress: VideoProgressState? get() = liveOf(currentSessionId).videoProgress
    val pendingApproval: PendingApproval?
        get() = liveOf(currentSessionId).pendingApproval ?: liveStates.values.firstNotNullOfOrNull { it.pendingApproval }
    val pendingApprovalSessionId: String?
        get() = if (liveOf(currentSessionId).pendingApproval != null) currentSessionId
        else liveStates.entries.firstOrNull { it.value.pendingApproval != null }?.key
    val pendingQuestion: String?
        get() = liveOf(currentSessionId).pendingQuestion ?: liveStates.values.firstNotNullOfOrNull { it.pendingQuestion }
    val pendingQuestionRequest: UserQuestionRequest?
        get() = liveOf(currentSessionId).pendingQuestionRequest ?: liveStates.values.firstNotNullOfOrNull { it.pendingQuestionRequest }
    val pendingQuestionSessionId: String?
        get() = if (liveOf(currentSessionId).let { it.pendingQuestionRequest != null || it.pendingQuestion != null }) currentSessionId
        else liveStates.entries.firstOrNull { it.value.pendingQuestionRequest != null || it.value.pendingQuestion != null }?.key

    // Local Harness live states
    var tier by mutableStateOf(AccessTier.normalize(uiPrefs.getString("tier", AccessTier.GUARDED)))
    var freeRiskPromptEnabled by mutableStateOf(uiPrefs.getBoolean("free_risk_prompt_enabled", false))
    var pendingPermRationale by mutableStateOf<PendingPermRationale?>(null)
    var workspaces by mutableStateOf(app.workspaces.listWorkspaces())
    var activeWorkspace by mutableStateOf(app.workspaces.activeInfo())
    var fileChanges by mutableStateOf(app.workspaces.getChanges(activeWorkspace.id))
    var workspaceArtifacts by mutableStateOf(app.artifacts.listArtifacts(activeWorkspace.id))
    var jobs by mutableStateOf(app.runtimes.listJobs())
    var subagents by mutableStateOf(app.harness.allSubagents())
    var skills by mutableStateOf(app.skills.list())
    var sdkSkills by mutableStateOf(app.skillSdk.listPackages())
    var mcpServers by mutableStateOf(app.mcp.allStates())
    var memories by mutableStateOf(app.memory.all())
    var kbDocs by mutableStateOf(app.memory.allKbDocs())
    var spaces by mutableStateOf(app.spaces.list())
    var gateAudits by mutableStateOf(TurnsLedger.recentGates(12))
    var sandboxAudits by mutableStateOf(SandboxPolicy.recentAudits(40))
    var avatarMode by mutableStateOf(app.avatarStore.avatarMode())
    var effectiveAvatarMode by mutableStateOf(app.avatarStore.effectiveMode())
    var avatarBitmap by mutableStateOf<Bitmap?>(app.avatarStore.loadCustomBitmap())
    var hasCustomAvatar by mutableStateOf(app.avatarStore.hasCustomAvatar())
    var notifSoundEnabled by mutableStateOf(app.avatarStore.soundEnabled())
    var notifSoundStyle by mutableStateOf(app.avatarStore.soundStyle())
    var badgeEnabled by mutableStateOf(app.avatarStore.badgeEnabled())
    var floatingIslandEnabled by mutableStateOf(app.avatarStore.floatingIslandEnabled())
    var agentName by mutableStateOf(app.avatarStore.agentName())
    var agentRole by mutableStateOf(app.avatarStore.agentRole())
    var agentTone by mutableStateOf(app.avatarStore.agentTone())
    var agentCustomPersona by mutableStateOf(app.avatarStore.agentCustomPersona())
    var unreadBadgeCount by mutableIntStateOf(0)
    var appInForeground by mutableStateOf(false)
    var diagReport by mutableStateOf<EngineRuntimes.DiagReport?>(null)
    var connHealthReport by mutableStateOf<ConnectionHealthReport?>(null)
    var connHealthBusy by mutableStateOf(false)
    var benchmarksReport by mutableStateOf<BenchmarkSuiteReport?>(null)
    var benchmarksBusy by mutableStateOf(false)
    var goalRevision by mutableIntStateOf(0)
    var phoneUseRevision by mutableIntStateOf(0)
    var backendStates by mutableStateOf(app.backends.snapshotAll())
    var backendProbe by mutableStateOf<BackendRuntimeProbe?>(null)
    var wirelessAdbStatus by mutableStateOf(app.wirelessAdb.status())
    var linuxStatus by mutableStateOf(app.linux.quickStatus(includeDiskUsage = false))
    var linuxInstalling by mutableStateOf(false)
    var linuxInstallProgress by mutableFloatStateOf(0f)
    var linuxInstallStatusText by mutableStateOf("")
    var linuxMirrorMode by mutableStateOf(uiPrefs.getString("linux_mirror_mode", LinuxContainerEngine.MIRROR_AUTO) ?: LinuxContainerEngine.MIRROR_AUTO)
    internal var pendingLinuxBackendLaunch: OfficialBackendId? = null
    var activeHeadlessAuth by mutableStateOf<HeadlessAuthSession?>(null)
    var headlessAuthSubmitting by mutableStateOf(false)
    internal var headlessAuthLaunchJob: kotlinx.coroutines.Job? = null
    internal var headlessAuthPollJob: kotlinx.coroutines.Job? = null
    var headlessAuthTargetSessionId by mutableStateOf("")
    val sessionBackendOverrides = mutableStateMapOf<String, Pair<OfficialBackendId, String>>()
    internal var lastBackendsProbeAtMs: Long = 0L
    internal val backendsProbeInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    var backendBusyId by mutableStateOf<String?>(null)
    var backendProgressFraction by mutableFloatStateOf(0f)
    var backendProgressText by mutableStateOf("")
    var warmupState by mutableStateOf(BackendWarmupState())
    var warmupDismissedStartMs by mutableLongStateOf(0L)
    var warmupAutoHiddenReadyAtMs by mutableLongStateOf(0L)
    var phoneUseSelfCheckReport by mutableStateOf<VirtualSelfCheckReport?>(null)
    var phoneUseSelfCheckBusy by mutableStateOf(false)
    var phoneUseBenchReport by mutableStateOf<PhoneUseBenchReport?>(null)
    var phoneUseBenchBusy by mutableStateOf(false)
    internal val proxyPrefs = app.getSharedPreferences("dra_net_proxy", Context.MODE_PRIVATE)
    var proxyMode by mutableStateOf(proxyPrefs.getString("mode", "auto").orEmpty().ifBlank { "auto" })
    var proxyHost by mutableStateOf(proxyPrefs.getString("host", "").orEmpty())
    var proxyPort by mutableIntStateOf(proxyPrefs.getInt("port", 7890))
    var activeProxyLabel by mutableStateOf("")
    var diagBusy by mutableStateOf(false)

    // Preview WebView target
    var previewTarget by mutableStateOf("")
    var previewPickedElement by mutableStateOf("")
    var filesInitialTab by mutableStateOf("changes")
    var filesInitialRelPath by mutableStateOf("")
    var miniBrowserOpen by mutableStateOf(false)
    var miniBrowserMinimized by mutableStateOf(false)
    var miniBrowserTarget by mutableStateOf("")
    var miniBrowserTitle by mutableStateOf("")
    var miniBrowserWorkspaceId by mutableStateOf("")
    var miniBrowserNonce by mutableIntStateOf(0)
    var miniBrowserWidthFrac by mutableStateOf(uiPrefs.getFloat("mini_w_frac", 0.94f).coerceIn(0.55f, 1.0f))
    var miniBrowserHeightDp by mutableStateOf(uiPrefs.getFloat("mini_h_dp", 440f).coerceIn(240f, 820f))
    var miniBrowserPreset by mutableStateOf(uiPrefs.getString("mini_preset", "medium").orEmpty().ifBlank { "medium" })
    var miniBrowserInspectMode by mutableStateOf(false)
    var miniBrowserLiveSessionId by mutableStateOf("")
    var miniBrowserLiveEditActive by mutableStateOf(false)
    var miniBrowserHotReloadNonce by mutableIntStateOf(0)
    var miniBrowserHighlightSelector by mutableStateOf("")
    var miniBrowserUndoVersion by mutableIntStateOf(0)
    internal val miniBrowserUndoStacks = LinkedHashMap<String, ArrayDeque<String>>()

    var autoAdaptEnv by mutableStateOf(uiPrefs.getBoolean("auto_adapt_env", true))
    var adaptiveShellTimeoutSec by mutableIntStateOf(uiPrefs.getInt("adapt_shell_sec", 20).coerceIn(5, 120))
    var adaptiveScriptTimeoutSec by mutableIntStateOf(uiPrefs.getInt("adapt_script_sec", 35).coerceIn(10, 180))
    var showPermPipelineModal by mutableStateOf(false)
    var permPipelineActive by mutableStateOf(false)
    internal var permPipelineLastKey: String = ""
    var marketNonce by mutableIntStateOf(0)
    val marketInstalling = mutableStateMapOf<String, MarketInstallState>()
    var showAttachmentSheet by mutableStateOf(false)
    var imagePreviewPath by mutableStateOf<String?>(null)
    var onboardingSkipped by mutableStateOf(uiPrefs.getBoolean("onboarding_skipped", false))
    var developerDetailsEnabled by mutableStateOf(uiPrefs.getBoolean("developer_details_enabled", false))
    var overseasProbeOk by mutableStateOf<Boolean?>(null)
    var overseasProbeDetailZh by mutableStateOf("")
    var overseasProbeDetailEn by mutableStateOf("")
    var overseasProbeBusy by mutableStateOf(false)
    var overseasProbeCheckedAtMs by mutableLongStateOf(0L)

    fun setOnboardingSkippedFlag(skipped: Boolean) {
        onboardingSkipped = skipped
        uiPrefs.edit().putBoolean("onboarding_skipped", skipped).apply()
    }

    fun setDeveloperDetailsFlag(enabled: Boolean) {
        developerDetailsEnabled = enabled
        uiPrefs.edit().putBoolean("developer_details_enabled", enabled).apply()
    }

    internal fun initialRoute(): Route {
        if (!hasAnyReadyAi() && !onboardingSkipped) return Route.Onboarding
        if (app.drule.snapshot().config.launchHome == "drule") return Route.Drule
        val landingId = resolveLandingSessionId()
        val s = sessions.firstOrNull { it.id == landingId }
        return if (s?.mode == "group" && s.groupState != null) Route.GroupChat(landingId) else Route.Home(0)
    }

    init {
        val landingId = resolveLandingSessionId()
        rememberLastSession(landingId, syncWorkspace = true)
        backStack.add(initialRoute())
        app.linux.mirrorMode = linuxMirrorMode
        app.backends.setWarmupStateListener { next ->
            scope.launch(Dispatchers.Main) {
                val activeBid = activeBackendForSession(currentSessionId)
                val isLinuxLevel = next.phase == BackendWarmupPhase.LINUX_INSTALLING ||
                    next.backendId == OfficialBackendId.DRAWORK
                if (!isLinuxLevel && next.backendId != activeBid) {
                    return@launch
                }
                val prevStart = warmupState.startedAtMs
                warmupState = next
                if (next.startedAtMs != prevStart && next.isActive) {
                    warmupDismissedStartMs = 0L
                    warmupAutoHiddenReadyAtMs = 0L
                }
            }
        }
        app.phoneUse.onConfirmMutatingBatch = { targetSid, pkg, reason ->
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                false
            } else {
                val sid = targetSid.ifBlank { currentSessionId }
                val req = PendingApproval(
                    id = "pu_${System.currentTimeMillis()}",
                    tool = "phone_use",
                    act = AccessTier.ACT_SYSTEM,
                    title = if (isZh()) "确认操作外部应用 ($pkg)" else "Confirm action on $pkg",
                    detail = reason,
                    riskClass = RiskClass.IRREVERSIBLE,
                    allowSessionBypass = false
                )
                requestApprovalSync(sid, req) != ApprovalOutcome.DENY
            }
        }
        if (isFullEdition() && !app.linux.isRootfsReady() && app.linux.hasBundledAsset(LinuxContainerEngine.ASSET_FULL_DEBIAN)) {
            installLinuxContainer { ok ->
                if (ok) triggerBackendPrewarmForSession(currentSessionId)
            }
        } else if (app.linux.isRootfsReady()) {
            triggerBackendPrewarmForSession(landingId)
        }
        scope.launch(Dispatchers.IO) {
            while (true) {
                delay(60_000L)
                runCatching { app.linux.sweepIdleBackgroundSlots() }
                runCatching { app.backends.reapIdleWarmBackends() }
            }
        }
        DraAccessibilityService.onConnectionChanged = {
            scope.launch { refreshDevicePerms() }
        }
        DynamicIslandBridge.onStopCallback = {
            scope.launch {
                runningSessionIds.toList().forEach { stopTurn(it, drainSlot = false) }
                IslandOverlayService.hide(ctx)
            }
        }
        EmergencyStopOverlay.onEmergencyStop = {
            scope.launch { emergencyStopAllAutomation() }
        }
        app.phoneControl.onOpenFloatingBrowser = { url, title ->
            scope.launch(Dispatchers.Main) {
                openMiniBrowser(url, title)
            }
        }
        scope.launch {
            delay(650L)
            val recOut = withContext(Dispatchers.IO) {
                EngineRuntimes.activeShellTimeoutMs = adaptiveShellTimeoutSec * 1000L
                EngineRuntimes.activeScriptTimeoutMs = adaptiveScriptTimeoutSec * 1000L
                val dev = app.runtimes.probeDeviceProfile()
                val rec = EngineRuntimes.computeAdaptiveEnvProfile(dev)
                if (autoAdaptEnv) {
                    EngineRuntimes.applyAdaptiveEnv(rec)
                }
                app.mcp.connectEnabledServers()
                rec
            }
            if (autoAdaptEnv) {
                maxConcurrentTurns = recOut.recommendedConcurrency.coerceIn(1, 6)
                adaptiveShellTimeoutSec = (recOut.shellTimeoutMs / 1000L).toInt()
                adaptiveScriptTimeoutSec = (recOut.scriptTimeoutMs / 1000L).toInt()
            }
            mcpServers = app.mcp.allStates()
            if (autoCheckUpdates) {
                val lastCheck = uiPrefs.getLong("last_update_check_ms", 0L)
                if (System.currentTimeMillis() - lastCheck > 12L * 3600_000L) {
                    checkForAppUpdates(openDialog = false, manual = false)
                }
            }
        }
    }

    var onRequestRuntimePerms: ((List<String>, String) -> Unit)? = null
    var onOpenSafPicker: (() -> Unit)? = null
    var onRequestCalendarPerm: (() -> Unit)? = null

    // v1.1.0 Group Chat & Drule reactive state
    var druleState by mutableStateOf(app.drule.snapshot())
    var druleToast by mutableStateOf<Pair<String, String>?>(null)
    var druleRunning by mutableStateOf(false)
    var druleStreamingText by mutableStateOf("")
    var druleStreamingReasoning by mutableStateOf("")
    var druleCurrentMood by mutableStateOf("idle")
    var druleLiveToolKind by mutableStateOf("")
    var druleLiveStepLabel by mutableStateOf("")
    var activeDruleSideChatId by mutableStateOf<String?>(null)
    var druleSideRunningIds by mutableStateOf<Set<String>>(emptySet())
    var druleSideStreamingText by mutableStateOf<Map<String, String>>(emptyMap())
    var druleSideLiveStepLabel by mutableStateOf<Map<String, String>>(emptyMap())
    var druleSideLiveToolKind by mutableStateOf<Map<String, String>>(emptyMap())
    internal val druleSideCancelFlags = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicBoolean>()
    internal val druleSideRunGens = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    var druleAvatarGenerating by mutableStateOf(false)
    var showDruleAvatarStudio by mutableStateOf(false)
    var druleMascotRefUri by mutableStateOf<android.net.Uri?>(null)
    internal var druleCancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    internal val druleRunGen = java.util.concurrent.atomic.AtomicLong(0L)
    var backgroundPrewarmEnabled by mutableStateOf(uiPrefs.getBoolean("background_prewarm_enabled", true))
    var sessionEncryptionEnabled by mutableStateOf(uiPrefs.getBoolean("session_enc_enabled", false))
    val groupStreaming = mutableStateMapOf<String, String>() // "${groupSid}:${backendId}" -> live text
    val groupStreamingReasoning = mutableStateMapOf<String, String>() // "${groupSid}:${backendId}" -> live reasoning
    val groupRunningMembers = mutableStateMapOf<String, Set<String>>() // groupSid -> running backendIds
    val groupRelayActive = mutableStateMapOf<String, Boolean>()
    val groupWaveActive = mutableStateMapOf<String, Boolean>()
    val groupWakingMember = mutableStateMapOf<String, String>() // groupSid -> backendId animating wake ripple
    var showNewGroupSheet by mutableStateOf(false)
    var groupUpgradeSourceId by mutableStateOf<String?>(null)
    internal val groupRelayCancelFlags = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicBoolean>()
    internal val groupRunGens = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    internal val groupMemoryLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    internal val groupWriteLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    val byokQuotaMap = mutableStateMapOf<String, String>()
    var quotaRefreshing by mutableStateOf(false)
    var showDruleControlCenter by mutableStateOf(false)
    var showDruleFullStage by mutableStateOf(false)
    internal var promptedRuntimePerms = false
    internal var runtimePermSilentBlocked = false

    companion object {
        @JvmStatic
        fun parseMultiModelPairs(raw: String): List<Pair<String, String>> =
            raw.split(",")
                .mapNotNull { token ->
                    val parts = token.trim().split("|", limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        parts[0].trim() to parts[1].trim()
                    } else null
                }
                .distinct()

        @JvmStatic
        fun filterChatTabSessions(list: List<SessionEntry>): List<SessionEntry> =
            list.filter { !it.archived && it.mode != "muse" }

        @JvmStatic
        fun buildFinalReplyText(
            content: String,
            reasoning: String,
            error: String,
            wasPaused: Boolean,
            steps: List<ProcessStep>,
            zh: Boolean = true
        ): String {
            if (error == AgentHarness.TURN_PAUSED_SENTINEL) {
                return content.ifBlank {
                    if (zh) "任务已暂停，进度已保存。" else "Task paused with checkpoint saved."
                }
            }
            val isUserStop = wasPaused || error.equals("Stopped by user", ignoreCase = true)
            val isNetErr = LlmGateway.isTransientStreamError(error)
            return when {
                content.isNotBlank() && error.isNotBlank() && !isUserStop -> if (zh) {
                    val cause = if (isNetErr) "输出因网络波动中断" else "执行中断"
                    "${content.trimEnd()}\n\n> ⚠️ $cause（${error.take(120)}），以上已生成内容已保留，可点下方「继续执行」或「重试」续写。"
                } else {
                    "${content.trimEnd()}\n\n> ⚠️ Stream interrupted (${error.take(120)}). Generated text preserved—tap Continue or Retry below."
                }
                content.isNotBlank() -> content
                isUserStop -> if (zh) "已停止当前任务生成。" else "Stopped current task generation."
                error.isNotBlank() -> {
                    val doneSteps = steps.filter { it.done && it.ok }
                    if (doneSteps.isNotEmpty()) {
                        val doneSummary = doneSteps.takeLast(5).joinToString("\n") { "- ✓ ${it.title}" }
                        if (zh) {
                            val cause = if (isNetErr) "后续执行因网络波动中断" else "后续执行中断"
                            "已完成前序 ${doneSteps.size} 个步骤：\n$doneSummary\n\n> ⚠️ $cause（${error.take(120)}），点击下方「继续执行」可接着完成剩余步骤。"
                        } else {
                            "Completed ${doneSteps.size} steps:\n$doneSummary\n\n> ⚠️ Interrupted (${error.take(120)}). Tap Continue below to resume."
                        }
                    } else {
                        if (zh) "⚠️ 任务中断（${error.take(140)}），请点击下方「继续执行」或「重试」。"
                        else "⚠️ Task interrupted (${error.take(140)}). Tap Continue or Retry below."
                    }
                }
                else -> {
                    val doneSteps = steps.filter { it.done && it.ok }
                    when {
                        doneSteps.isNotEmpty() -> {
                            val list = doneSteps.takeLast(6).joinToString("\n") { "- ✓ ${it.title}" }
                            if (zh) {
                                "已完成 ${doneSteps.size} 个执行步骤：\n$list\n\n> 模型未补充最终文字总结，可点击下方「继续执行」让模型输出完整结论。"
                            } else {
                                "Completed ${doneSteps.size} steps:\n$list\n\n> Tap Continue if you want a detailed summary."
                            }
                        }
                        reasoning.isNotBlank() -> if (zh) {
                            "> ⚠️ 模型仅返回了思考过程而未输出正文，可展开上方思考过程或点击下方「继续执行」补全最终回答。"
                        } else {
                            "> ⚠️ Model returned reasoning without a final answer—expand Reasoning above or tap Continue."
                        }
                        else -> if (zh) {
                            "> ⚠️ 模型本次未返回有效正文，请点击下方「继续执行」或「重试」。"
                        } else {
                            "> ⚠️ Model returned an empty reply. Tap Continue or Retry below."
                        }
                    }
                }
            }
        }
    }
}
