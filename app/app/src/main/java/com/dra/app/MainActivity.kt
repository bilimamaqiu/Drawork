package com.dra.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.dra.app.ui.DraTheme
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.S
import com.dra.app.ui.T
import com.dra.app.ui.kit.AttachmentPickerModal
import com.dra.app.ui.kit.BgJobSideDrawer
import com.dra.app.ui.kit.CrashRecoveryModal
import com.dra.app.ui.kit.DraAtmosphericBackdrop
import com.dra.app.ui.kit.DraMotion
import com.dra.app.ui.kit.FloatingMiniBrowserOverlay
import com.dra.app.ui.kit.ImageDoodleOverlay
import com.dra.app.ui.kit.ImageLightboxOverlay
import com.dra.app.ui.kit.OfflineAsrDownloadModal
import com.dra.app.ui.kit.OfflineTtsDownloadModal
import com.dra.app.ui.kit.SubagentSideDrawer
import com.dra.app.ui.kit.Txt
import com.dra.app.ui.screens.*
import com.dra.app.ui.skinOf
import com.dra.app.vm.*
import com.dra.app.vm.Route
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var pendingTargetSession by mutableStateOf<String?>(null)
    private var pendingOpenPanel by mutableStateOf(false)
    private var pendingShareText by mutableStateOf<String?>(null)
    private var pendingShareUris by mutableStateOf<List<android.net.Uri>>(emptyList())
    private var pendingShareNonce by mutableIntStateOf(0)

    private val shizukuPermListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        val granted = grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED
        DraApp.instance.appState.let { st ->
            if (granted) st.markPhoneUseWizardStep(2, true)
            st.phoneUseRevision++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuPermListener) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView -> splashView.remove() }
        }
        enableEdgeToEdge()
        S.init(this)
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            DraRoot(
                pendingTargetSession = pendingTargetSession,
                pendingOpenPanel = pendingOpenPanel,
                onConsumeTargetSession = {
                    pendingTargetSession = null
                    pendingOpenPanel = false
                },
                pendingShareNonce = pendingShareNonce,
                pendingShareText = pendingShareText,
                pendingShareUris = pendingShareUris,
                onConsumeShare = {
                    pendingShareText = null
                    pendingShareUris = emptyList()
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        com.dra.app.harness.OfficialBackendWarmPool.backgroundSinceMs = 0L
        DraApp.instance.appState.let { st ->
            if (st.backgroundPrewarmEnabled) {
                st.prewarmAllSignedInBackends()
            }
        }
    }

    override fun onStop() {
        com.dra.app.harness.OfficialBackendWarmPool.backgroundSinceMs = System.currentTimeMillis()
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuPermListener) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val act = intent.action
        if (act == Intent.ACTION_SEND || act == Intent.ACTION_SEND_MULTIPLE) {
            val subj = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
            val txt = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
            val combinedText = listOf(subj, txt).filter { it.isNotBlank() }.distinct().joinToString("\n")
            val rawUris = LinkedHashSet<android.net.Uri>()
            if (act == Intent.ACTION_SEND) {
                @Suppress("DEPRECATION")
                val u = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (u != null) rawUris.add(u)
            } else {
                @Suppress("DEPRECATION")
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (list != null) rawUris.addAll(list)
            }
            // C-20: also inspect ClipData (some Android apps/shares deliver URIs via ClipData only)
            intent.clipData?.let { cd ->
                for (i in 0 until cd.itemCount) {
                    cd.getItemAt(i)?.uri?.let { rawUris.add(it) }
                }
            }
            // F-08 / P1-16: Never copy content:// streams on the main thread (prevents first-frame stall / ANR).
            // Take persistable URI permissions synchronously while Intent flags are active, then stage streams on Dispatchers.IO.
            val uriList = rawUris.toList().take(6)
            val intentFlags = intent.flags
            if (uriList.isEmpty()) {
                if (combinedText.isNotBlank()) {
                    pendingShareText = combinedText
                    pendingShareUris = emptyList()
                    pendingShareNonce++
                    setIntent(Intent(this, MainActivity::class.java))
                    return
                }
            } else {
                setIntent(Intent(this, MainActivity::class.java))
                val preGranted = takePersistableShareGrantsSync(intentFlags, uriList)
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val stagedUris = stageIncomingShareUris(intentFlags, uriList, preGranted)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (combinedText.isNotBlank() || stagedUris.isNotEmpty()) {
                            pendingShareText = combinedText
                            pendingShareUris = stagedUris
                            pendingShareNonce++
                        }
                    }
                }
                return
            }
        }
        val openDrule = intent.getBooleanExtra(com.dra.app.harness.DynamicIslandBridge.EXTRA_OPEN_DRULE, false)
        val tab = intent.getIntExtra(com.dra.app.harness.DynamicIslandBridge.EXTRA_TARGET_TAB, -1)
        val sid = intent.getStringExtra(com.dra.app.harness.DynamicIslandBridge.EXTRA_TARGET_SESSION)
        val expand = intent.getBooleanExtra(com.dra.app.harness.DynamicIslandBridge.EXTRA_EXPAND_PANEL, false)
        if (openDrule) {
            pendingTargetSession = "__OPEN_DRULE__"
        } else if (expand || tab == 1) {
            pendingOpenPanel = true
            if (!sid.isNullOrBlank()) pendingTargetSession = sid
        } else if (!sid.isNullOrBlank()) {
            pendingTargetSession = sid
        }
    }

    private fun takePersistableShareGrantsSync(intentFlags: Int, uris: List<android.net.Uri>): Set<android.net.Uri> {
        val takeFlags = intentFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val persistable = (intentFlags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0
        if (!persistable || takeFlags == 0) return emptySet()
        val granted = HashSet<android.net.Uri>()
        for (uri in uris) {
            if (uri.scheme != "content") continue
            val ok = runCatching {
                contentResolver.takePersistableUriPermission(uri, takeFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            }.getOrDefault(false)
            if (ok) granted.add(uri)
        }
        return granted
    }

    /**
     * C-20 / F-08: Runs strictly on Dispatchers.IO so slow providers or large PDFs never block UI first frame.
     */
    private fun stageIncomingShareUris(
        intentFlags: Int,
        uris: List<android.net.Uri>,
        alreadyPersisted: Set<android.net.Uri>
    ): List<android.net.Uri> {
        if (uris.isEmpty()) return emptyList()
        val stageDir = java.io.File(cacheDir, "share_staging").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 24L * 3600L * 1000L
        runCatching { stageDir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() } }

        val out = ArrayList<android.net.Uri>(uris.size)
        for (uri in uris) {
            if (uri.scheme != "content") {
                // Reject external file:// or arbitrary schemes (prevents confused-deputy access to app-private files)
                continue
            }
            if (uri in alreadyPersisted) {
                out.add(uri)
                continue
            }
            // Check MIME & size; skip eager copy for very large videos (> 25 MB) so UI thread never stalls
            val mime = runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
            val maxEagerBytes = 25L * 1024L * 1024L
            val declaredSize = runCatching {
                contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
            if (mime.startsWith("video/") && (declaredSize < 0L || declaredSize > maxEagerBytes)) {
                out.add(uri)
                continue
            }
            if (declaredSize > maxEagerBytes) {
                out.add(uri)
                continue
            }
            val displayName = runCatching {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "shared_${System.currentTimeMillis()}"
            val safeName = com.dra.app.harness.HarnessCore.safeName(displayName, "shared_${System.currentTimeMillis()}")
            val stagedFile = java.io.File(stageDir, "${System.currentTimeMillis()}_${safeName}")
            val copied = runCatching {
                var total = 0L
                contentResolver.openInputStream(uri)?.use { inp ->
                    java.io.FileOutputStream(stagedFile).use { fos ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxEagerBytes) throw IllegalStateException("exceeds eager staging cap")
                            fos.write(buf, 0, n)
                        }
                    }
                } != null && total > 0L
            }.getOrDefault(false)
            if (copied) {
                out.add(android.net.Uri.fromFile(stagedFile))
            } else {
                runCatching { stagedFile.delete() }
                out.add(uri)
            }
        }
        return out
    }
}

@Composable
private fun DraRoot(
    pendingTargetSession: String? = null,
    pendingOpenPanel: Boolean = false,
    onConsumeTargetSession: () -> Unit = {},
    pendingShareNonce: Int = 0,
    pendingShareText: String? = null,
    pendingShareUris: List<android.net.Uri> = emptyList(),
    onConsumeShare: () -> Unit = {}
) {
    val ctx = LocalContext.current
    var appear by remember { mutableStateOf(S.appear(ctx)) }
    var lang by remember { mutableStateOf(S.lang(ctx)) }
    var scaleKey by remember { mutableStateOf(S.scaleKey(ctx)) }
    val skin = skinOf(appear)
    val st = remember { DraApp.instance.appState }

    LaunchedEffect(pendingTargetSession, pendingOpenPanel) {
        val target = pendingTargetSession?.trim().orEmpty()
        if (target == "__OPEN_DRULE__") {
            st.navigate(Route.Drule)
            st.onAppForegroundChanged(true)
            onConsumeTargetSession()
        } else if (pendingOpenPanel || target.isNotBlank()) {
            st.openSessionFromIsland(sessionId = target, openPanel = pendingOpenPanel)
            onConsumeTargetSession()
        }
    }

    LaunchedEffect(pendingShareNonce) {
        if (pendingShareNonce > 0 && (!pendingShareText.isNullOrBlank() || pendingShareUris.isNotEmpty())) {
            val routeToDrule = st.currentRoute is Route.Drule &&
                st.app.drule.snapshot().config.sourceShareEnabled &&
                !pendingShareText.isNullOrBlank() &&
                pendingShareUris.isEmpty()
            if (routeToDrule) {
                st.ingestSharedTextToDrule(pendingShareText)
            } else {
                st.handleIncomingShare(pendingShareText, pendingShareUris)
            }
            onConsumeShare()
        }
    }

    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    lang = S.lang(ctx)
                    appear = S.appear(ctx)
                    scaleKey = S.scaleKey(ctx)
                    st.onActivityResumed()
                    st.onAppForegroundChanged(true)
                    st.recheckHeadlessAuthNow()
                }
                Lifecycle.Event.ON_START -> {
                    st.refreshDevicePerms()
                    st.onAppForegroundChanged(true)
                }
                Lifecycle.Event.ON_STOP -> {
                    st.onAppForegroundChanged(false)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(skin.dark) {
        val window = (ctx as? ComponentActivity)?.window ?: return@LaunchedEffect
        val ctrl = WindowInsetsControllerCompat(window, view)
        ctrl.isAppearanceLightStatusBars = !skin.dark
        ctrl.isAppearanceLightNavigationBars = !skin.dark
    }

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) st.onSafTreeSelected(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { st.importFileToWorkspaceAndKb(it, attachToComposer = true) }
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { st.importFileToWorkspaceAndKb(it, attachToComposer = true) }
    }
    val videoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { st.attachLocalVideoUri(it) }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) st.attachCapturedBitmap(bmp)
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) cameraLauncher.launch(null)
        else st.showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Camera permission not granted" else "未授权相机权限")
    }
    val calendarPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            st.checkDruleCalendarConflicts()
        } else {
            st.showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Calendar permission not granted" else "未授权日历权限")
        }
    }
    val druleAvatarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            st.druleMascotRefUri = uri
            if (!st.showDruleAvatarStudio) st.setDruleAvatarFromUri(uri)
        }
    }
    val launchCameraSafe = {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) cameraLauncher.launch(null)
        else cameraPermLauncher.launch(Manifest.permission.CAMERA)
    }
    var lastPermReqAt by remember { mutableLongStateOf(0L) }
    var lastPermReqMode by remember { mutableStateOf("init") }
    var lastPermReqList by remember { mutableStateOf<List<String>>(emptyList()) }
    val runtimePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val elapsed = System.currentTimeMillis() - lastPermReqAt
        st.refreshDevicePerms()
        val denied = results.entries.filter { !it.value }.map { it.key }
            .ifEmpty {
                lastPermReqList.filter { p ->
                    ContextCompat.checkSelfPermission(ctx, p) != PackageManager.PERMISSION_GRANTED
                }
            }
        if (denied.isNotEmpty() && lastPermReqMode != "init") {
            val activity = ctx as? ComponentActivity
            val cantAskAgain = activity == null || denied.all { p ->
                !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, p)
            }
            if (elapsed < 700L || cantAskAgain) {
                st.onRuntimePermsSilentOrDenied(lastPermReqMode, denied)
            }
        }
    }

    DisposableEffect(st) {
        st.onRequestRuntimePerms = { perms, mode ->
            if (perms.isNotEmpty()) {
                lastPermReqAt = System.currentTimeMillis()
                lastPermReqMode = mode
                lastPermReqList = perms
                runtimePermLauncher.launch(perms.toTypedArray())
            }
        }
        st.onOpenSafPicker = { safLauncher.launch(null) }
        st.onRequestCalendarPerm = { calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR) }
        onDispose {
            st.onRequestRuntimePerms = null
            st.onOpenSafPicker = null
            st.onRequestCalendarPerm = null
        }
    }

    LaunchedEffect(st.currentRoute) {
        st.promptNotificationsOnFirstLaunchIfNeeded()
    }

    BackHandler(enabled = st.backStack.size > 1) {
        st.popBack()
    }

    LaunchedEffect(st.toastMessage) {
        if (st.toastMessage != null) {
            delay(2800)
            st.toastMessage = null
        }
    }

    DraTheme(skin = skin, lang = lang, textScale = S.scaleFactor(scaleKey)) {
        DraAtmosphericBackdrop {
            val route = st.currentRoute
            val isHome = route is Route.Home
            val drawerBlur by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (st.drawerOpen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 14.dp else 0.dp,
                animationSpec = tween(220),
                label = "drawer_blur"
            )

            Column(Modifier.fillMaxSize().blur(drawerBlur).imePadding()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .let { if (isHome) it.statusBarsPadding() else it }
                ) {
                    AnimatedContent(
                        targetState = route,
                        contentKey = { r ->
                            when (r) {
                                is Route.Home -> "primary_home"
                                is Route.Drule -> "primary_drule"
                                is Route.GroupChat -> "primary_group_${r.sessionId}"
                                else -> r
                            }
                        },
                        transitionSpec = {
                            val toSub = !targetState.isPrimarySpace()
                            val fromSub = !initialState.isPrimarySpace()
                            when {
                                toSub && !fromSub ->
                                    (slideInHorizontally(tween(DraMotion.ROUTE_MS, easing = DraMotion.routeEasing)) { it / 5 } + fadeIn(tween(210)))
                                        .togetherWith(slideOutHorizontally(tween(DraMotion.ROUTE_MS)) { -it / 7 } + fadeOut(tween(150)))
                                !toSub && fromSub ->
                                    (slideInHorizontally(tween(DraMotion.ROUTE_MS, easing = DraMotion.routeEasing)) { -it / 7 } + fadeIn(tween(210)))
                                        .togetherWith(slideOutHorizontally(tween(DraMotion.ROUTE_MS)) { it / 5 } + fadeOut(tween(150)))
                                !toSub && !fromSub ->
                                    (fadeIn(tween(220, easing = DraMotion.routeEasing)) + androidx.compose.animation.scaleIn(tween(240, easing = DraMotion.routeEasing), initialScale = 0.985f))
                                        .togetherWith(fadeOut(tween(140)))
                                else ->
                                    (slideInHorizontally(tween(DraMotion.ROUTE_MS, easing = DraMotion.routeEasing)) { it / 6 } + fadeIn(tween(180)))
                                        .togetherWith(fadeOut(tween(130)))
                            }
                        },
                        label = "route"
                    ) { r ->
                        when (r) {
                            is Route.Onboarding -> OnboardingWizardScreen(st)
                            is Route.Home -> {
                                val homeSess = st.currentSession()
                                key(homeSess.id, homeSess.mode) {
                                    if (homeSess.mode == "group" && homeSess.groupState != null) {
                                        GroupChatScreen(st = st, sessionId = homeSess.id, isHomeTab = true)
                                    } else {
                                        ThreadScreen(st = st, sessionId = homeSess.id, isHomeTab = true) {
                                            st.activeAttachmentTargetId = ""
                                            st.showAttachmentSheet = true
                                        }
                                    }
                                }
                            }
                            is Route.Settings -> SettingsScreen(
                                st = st,
                                appear = appear,
                                scaleKey = scaleKey,
                                onAppearChange = { appear = it; S.setAppear(ctx, it) },
                                onLangChange = { mode ->
                                    S.setLangMode(ctx, mode)
                                    lang = S.lang(ctx)
                                },
                                onScaleChange = { scaleKey = it; S.setScaleKey(ctx, it) }
                            )
                            is Route.About -> AboutScreen(st)
                            is Route.Thread -> ThreadScreen(st = st, sessionId = r.sessionId, isHomeTab = false) {
                                st.activeAttachmentTargetId = r.sessionId
                                st.showAttachmentSheet = true
                            }
                            is Route.GroupChat -> GroupChatScreen(st = st, sessionId = r.sessionId)
                            is Route.Drule -> DruleScreen(st = st, onPickAvatar = { druleAvatarLauncher.launch("image/*") })
                            is Route.Approval -> ApprovalScreen(st)
                            is Route.Process -> ProcessScreen(st)
                            is Route.Files -> FilesScreen(st) { importLauncher.launch(arrayOf("*/*")) }
                            is Route.Preview -> PreviewScreen(st)
                            is Route.Jobs -> JobsScreen(st)
                            is Route.Tasks -> TasksScreen(st)
                            is Route.Agents -> AgentsScreen(st)
                            is Route.ToolList -> ToolListScreen(st)
                            is Route.Market -> MarketScreen(st)
                            is Route.Skills -> SkillsScreen(st)
                            is Route.Mcp -> McpScreen(st)
                            is Route.Memory -> MemoryScreen(st) { importLauncher.launch(arrayOf("*/*")) }
                            is Route.Tier -> TierScreen(st) { safLauncher.launch(null) }
                            is Route.PhoneUse -> PhoneUseScreen(st)
                            is Route.Backends -> BackendsScreen(st)
                            is Route.Models -> ModelsScreen(st)
                            is Route.Workspaces -> WorkspacesScreen(st) { safLauncher.launch(null) }
                            is Route.Diag -> DiagScreen(st)
                            is Route.GitManager -> GitManagerScreen(st, r.initialSessionId)
                        }
                    }
                }
            }

            if ((route is Route.Home || route is Route.Drule || route is Route.GroupChat) && !st.drawerOpen) {
                var edgeDragSum = 0f
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(22.dp)
                        .align(Alignment.CenterStart)
                        .pointerInput(route, st.drawerOpen) {
                            detectHorizontalDragGestures(
                                onDragStart = { edgeDragSum = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    edgeDragSum += dragAmount
                                    if (edgeDragSum > 30f && !st.drawerOpen) {
                                        st.drawerOpen = true
                                    }
                                }
                            )
                        }
                )
            }

            // Bottom navigation bar removed: single clean chat home with Settings in TopBar & Drawer.

            AnimatedVisibility(
                visible = st.drawerOpen,
                enter = fadeIn(tween(200)) + slideInHorizontally(DraMotion.drawerSpring) { -it },
                exit = fadeOut(tween(170)) + slideOutHorizontally(tween(200)) { -it }
            ) {
                DrawerPanel(st)
            }

            // Right-side slide-over inspector drawers (isolated from left DrawerPanel & FloatingMiniBrowserOverlay)
            SubagentSideDrawer(st)
            BgJobSideDrawer(st)

            BackHandler(
                enabled = st.inspectingSubagentId != null ||
                    st.inspectingJobId != null ||
                    st.drawerOpen ||
                    st.showNewGroupSheet ||
                    st.showDruleAvatarStudio ||
                    st.showDruleFullStage
            ) {
                when {
                    st.inspectingSubagentId != null || st.inspectingJobId != null -> st.closeInspectorDrawers()
                    st.showNewGroupSheet -> st.showNewGroupSheet = false
                    st.showDruleAvatarStudio -> if (!st.druleAvatarGenerating) st.showDruleAvatarStudio = false
                    st.showDruleFullStage -> st.showDruleFullStage = false
                    st.drawerOpen -> st.drawerOpen = false
                }
            }

            FloatingMiniBrowserOverlay(st)

            NewGroupChatSheet(st)

            com.dra.app.ui.kit.DraBotFullScreenStage(
                visible = st.showDruleFullStage,
                assistantName = st.druleState.config.assistantName,
                initialMood = st.druleLiveToolKind.ifBlank { st.druleCurrentMood.ifBlank { "idle" } },
                zh = com.dra.app.ui.LocalLang.current != "en",
                customMascotDir = st.druleState.config.customMascotDir,
                customPhotoPath = st.druleState.config.avatarPath,
                onOpenStudio = {
                    st.navigate(Route.Drule)
                    st.showDruleControlCenter = true
                    st.showDruleAvatarStudio = true
                },
                onDismiss = { st.showDruleFullStage = false }
            )

            com.dra.app.ui.kit.DruleInAppToast(
                payload = st.druleToast,
                onClick = {
                    st.druleToast = null
                    st.navigate(Route.Drule)
                },
                modifier = Modifier.align(Alignment.TopCenter)
            )

            HeadlessBackendAuthOverlay(st)

            AttachmentPickerModal(
                st = st,
                onPickPhotos = { photoPickerLauncher.launch(arrayOf("image/*")) },
                onPickVideos = { videoPickerLauncher.launch(arrayOf("video/*")) },
                onTakePhoto = { launchCameraSafe() },
                onPickFiles = { importLauncher.launch(arrayOf("*/*")) }
            )

            ImageLightboxOverlay(st)

            ImageDoodleOverlay(st)

            CrashRecoveryModal(st)

            OfflineAsrDownloadModal(st)

            OfflineTtsDownloadModal(st)

            PermissionPipelineModal(st)

            PermissionRationaleModal(st)

            if (st.showUpdateDialog) {
                AppUpdateDialog(st)
            }

            var lastToastMsg by remember { mutableStateOf("") }
            LaunchedEffect(st.toastMessage) {
                val cur = st.toastMessage
                if (!cur.isNullOrBlank()) lastToastMsg = cur
            }
            AnimatedVisibility(
                visible = st.toastMessage != null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp, start = 24.dp, end = 24.dp),
                enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(180)) { it / 2 } + fadeOut(tween(150))
            ) {
                val msg = st.toastMessage ?: lastToastMsg
                val sk = LocalSkin.current
                val pillShape = RoundedCornerShape(99.dp)
                Surface(
                    modifier = Modifier.shadow(
                        elevation = if (sk.dark) 10.dp else 7.dp,
                        shape = pillShape,
                        ambientColor = sk.shadowTint,
                        spotColor = sk.shadowTint
                    ),
                    shape = pillShape,
                    color = sk.surfaceSolid.copy(alpha = 0.96f),
                    border = BorderStroke(
                        0.9.dp,
                        Brush.verticalGradient(listOf(sk.glassRimTop, sk.glassRimBottom))
                    )
                ) {
                    Txt(
                        value = msg,
                        style = T.capBold,
                        color = sk.ink,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
