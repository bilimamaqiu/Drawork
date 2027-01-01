package com.dra.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.R
import com.dra.app.harness.*
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class ApprovalListRow(
    val id: String,
    val ts: Long,
    val title: String,
    val detail: String,
    val scope: String,         // "once" | "always" | "domain" | "network" | "os" | "tier" | "bridge"
    val decision: String,      // "allowed" | "always" | "denied" | "active" | "inactive"
    val toolName: String = "",
    val targetKey: String = "",
    val revocable: Boolean = false,
    val actionLabel: String = "",
    val actionKind: String = "",
    val iconKind: String = ""
)

/** Renders either the user's custom Drule avatar image or the authentic silk-ribbon D mark. */
@Composable
fun DruleAvatar(
    avatarPath: String,
    size: Dp,
    modifier: Modifier = Modifier,
    ringPulse: Boolean = false
) {
    val skin = LocalSkin.current
    val bmp = remember(avatarPath) {
        if (avatarPath.isNotBlank() && File(avatarPath).isFile) {
            runCatching { BitmapFactory.decodeFile(avatarPath) }.getOrNull()
        } else null
    }
    val inf = rememberInfiniteTransition(label = "drule_av_pulse")
    val pulseAlpha by inf.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "av_a"
    )
    Box(
        modifier = modifier
            .size(size)
            .let {
                if (ringPulse) it.border(2.dp, skin.ink.copy(alpha = pulseAlpha), CircleShape).padding(2.dp) else it
            }
            .clip(CircleShape)
            .background(if (bmp != null) skin.surfaceSolid else Color(0xFF0D1015)),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Image(
                painter = painterResource(R.drawable.brand),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

/**
 * Calm, Muse-simple 5-icon Control Center in Drawork's unified Porcelain & Obsidian style:
 * - Centered always-on HD 3D Avatar + Name + 1-line status
 * - Pure custom SVG 5-icon gliding capsule bar: Activity / Approvals / Compute / Rhythm / Identity & Memory
 * - Every sheet and dialog is spring-animated with drag-to-dismiss handle and last-selected exit preservation
 * - 3 styled clickable Detail Sheets (Activity, Approval, Routine) + Muse-compatible Portability sheet
 */
@Composable
fun DruleControlCenterOverlay(
    visible: Boolean,
    st: AppState,
    zh: Boolean,
    notifGranted: Boolean,
    health: DruleDeliveryHealth,
    onPickAvatar: () -> Unit,
    onAddMemory: () -> Unit,
    onImportMemory: () -> Unit,
    onAddWatcher: () -> Unit,
    onOpenNotifAccess: () -> Unit,
    onDismiss: () -> Unit,
    initialTab: Int = 0,
    subModalOpen: Boolean = false
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val cfg = ds.config
    var tabIdx by remember(initialTab, visible) { mutableIntStateOf(initialTab.coerceIn(0, 4)) }
    var showAddRoutine by remember { mutableStateOf(false) }
    var showSpacesSheet by remember { mutableStateOf(false) }
    var showGuardSettings by remember { mutableStateOf(false) }
    var showRhythmSettings by remember { mutableStateOf(false) }
    var showIdentitySheet by remember { mutableStateOf(false) }
    var showPortabilitySheet by remember { mutableStateOf(false) }
    var showMemoryVaultSheet by remember { mutableStateOf(false) }

    var activeDocEditor by remember { mutableStateOf<String?>(null) }
    var lastActiveDoc by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activeDocEditor) { if (activeDocEditor != null) lastActiveDoc = activeDocEditor }

    var selectedActivity by remember { mutableStateOf<DruleActivityEntry?>(null) }
    var lastSelectedActivity by remember { mutableStateOf<DruleActivityEntry?>(null) }
    LaunchedEffect(selectedActivity) { if (selectedActivity != null) lastSelectedActivity = selectedActivity }

    var selectedApproval by remember { mutableStateOf<ApprovalListRow?>(null) }
    var lastSelectedApproval by remember { mutableStateOf<ApprovalListRow?>(null) }
    LaunchedEffect(selectedApproval) { if (selectedApproval != null) lastSelectedApproval = selectedApproval }

    var selectedRoutine by remember { mutableStateOf<DruleRoutine?>(null) }
    var lastSelectedRoutine by remember { mutableStateOf<DruleRoutine?>(null) }
    LaunchedEffect(selectedRoutine) { if (selectedRoutine != null) lastSelectedRoutine = selectedRoutine }

    var selectedWatcher by remember { mutableStateOf<DruleWatcher?>(null) }
    var lastSelectedWatcher by remember { mutableStateOf<DruleWatcher?>(null) }
    LaunchedEffect(selectedWatcher) { if (selectedWatcher != null) lastSelectedWatcher = selectedWatcher }

    var moodTick by remember { mutableIntStateOf(0) }

    val pendingSentinels = remember(ds.feed) {
        ds.feed.flatMap { it.cards }.filterIsInstance<DruleCard.SentinelGateCard>().filter { it.status == "pending" }
    }
    val effectiveMood = when {
        pendingSentinels.isNotEmpty() -> "alert"
        st.druleRunning && st.druleLiveToolKind.isNotBlank() -> st.druleLiveToolKind
        st.druleRunning -> st.druleCurrentMood.ifBlank { "thinking" }
        else -> {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (h in 0..5 || h >= 23) "sleepy" else st.druleCurrentMood.ifBlank { "idle" }
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            moodTick++
            st.refreshAllBackendQuotas(manual = false)
            var tick = 0
            while (true) {
                delay(7000L)
                moodTick++
                tick++
                if (tick % 8 == 0 && !st.quotaRefreshing) {
                    st.refreshAllBackendQuotas(manual = false)
                }
            }
        }
    }

    BackHandler(enabled = visible && !subModalOpen) {
        when {
            activeDocEditor != null -> activeDocEditor = null
            showPortabilitySheet -> showPortabilitySheet = false
            showMemoryVaultSheet -> showMemoryVaultSheet = false
            showIdentitySheet -> showIdentitySheet = false
            selectedActivity != null -> selectedActivity = null
            selectedApproval != null -> selectedApproval = null
            selectedRoutine != null -> selectedRoutine = null
            selectedWatcher != null -> selectedWatcher = null
            showRhythmSettings -> showRhythmSettings = false
            showGuardSettings -> showGuardSettings = false
            showSpacesSheet -> showSpacesSheet = false
            st.showDruleAvatarStudio -> st.showDruleAvatarStudio = false
            showAddRoutine -> showAddRoutine = false
            else -> onDismiss()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.86f, stiffness = 360f)) { it / 7 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 6 }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(skin.paper)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(Modifier.fillMaxSize()) {
                // Minimal top bar + centered HD 3D Avatar / Name / 1-line Status
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Surface(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.TopStart).size(40.dp).pressDetent(targetScale = 0.92f),
                        shape = CircleShape,
                        color = skin.surfaceSolid,
                        border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Lu.X, contentDescription = if (zh) "关闭" else "Close", tint = skin.ink, modifier = Modifier.size(18.dp))
                        }
                    }

                    Surface(
                        onClick = {
                            st.refreshAllBackendQuotas(manual = true)
                            if (notifGranted && cfg.sourceNotifEnabled) st.pullDruleNotificationsNow(silent = false)
                        },
                        modifier = Modifier.align(Alignment.TopEnd).size(40.dp).pressDetent(targetScale = 0.92f),
                        shape = CircleShape,
                        color = skin.surfaceSolid,
                        border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Lu.RefreshCw, contentDescription = if (zh) "刷新" else "Refresh", tint = skin.ink, modifier = Modifier.size(16.dp))
                        }
                    }

                    Column(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { st.showDruleFullStage = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(78.dp)
                                    .clip(CircleShape)
                                    .background(skin.surfaceSolid)
                                    .border(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                DraBot3DWebStage(
                                    mood = effectiveMood,
                                    size = 76.dp,
                                    mode = "badge",
                                    active = visible && !st.showDruleAvatarStudio && !st.showDruleFullStage,
                                    customMascotDir = cfg.customMascotDir,
                                    customPhotoPath = cfg.avatarPath,
                                    onTap = { st.showDruleFullStage = true }
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(skin.surfaceSolid)
                                    .border(1.dp, skin.hair, CircleShape)
                                    .clickable { st.showDruleAvatarStudio = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.Pencil, contentDescription = if (zh) "更换形象" else "Avatar", tint = skin.ink, modifier = Modifier.size(12.dp))
                            }
                        }
                        Txt(
                            value = cfg.assistantName,
                            style = T.title.copy(fontSize = 21.sp, fontWeight = FontWeight.ExtraBold),
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val simpleStatus = when {
                            pendingSentinels.isNotEmpty() -> if (zh) "${pendingSentinels.size} 项待批准" else "${pendingSentinels.size} pending"
                            st.druleRunning -> if (zh) "思考中" else "Working"
                            else -> if (zh) "在线" else "Online"
                        }
                        Txt(
                            value = simpleStatus,
                            style = T.micro.copy(fontWeight = FontWeight.Normal),
                            color = if (pendingSentinels.isNotEmpty()) skin.warn else skin.sub
                        )
                    }
                }

                // Pure SVG 5-icon gliding capsule bar
                val tabIcons = listOf(
                    Lu.BulletList to (if (zh) "动态" else "Activity"),
                    Lu.ShieldCheck to (if (zh) "批准" else "Approvals"),
                    Lu.Monitor to (if (zh) "算力" else "Compute"),
                    Lu.Clock to (if (zh) "节律" else "Rhythm"),
                    Lu.Fingerprint to (if (zh) "人设与记忆" else "Identity")
                )
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .height(50.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(skin.glassInset)
                        .border(0.7.dp, skin.hair, RoundedCornerShape(99.dp))
                        .padding(4.dp)
                ) {
                    val slotW = maxWidth / tabIcons.size.toFloat()
                    val pillOffset by animateDpAsState(
                        targetValue = slotW * tabIdx,
                        animationSpec = DraMotionSpec.tabSpring,
                        label = "cc_pill"
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = pillOffset)
                            .width(slotW)
                            .fillMaxHeight()
                            .shadow(if (skin.dark) 2.dp else 4.dp, RoundedCornerShape(99.dp), ambientColor = skin.shadowTint, spotColor = skin.shadowTint)
                            .clip(RoundedCornerShape(99.dp))
                            .background(skin.activeRow)
                    )
                    Row(Modifier.fillMaxSize()) {
                        tabIcons.forEachIndexed { idx, (vec, desc) ->
                            val sel = tabIdx == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { tabIdx = idx },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = vec,
                                    contentDescription = desc,
                                    tint = if (sel) skin.ink else skin.faint,
                                    modifier = Modifier.size(20.dp)
                                )
                                if (idx == 1 && pendingSentinels.isNotEmpty()) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 8.dp, end = 14.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(skin.warn)
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = tabIdx,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(180)) + slideInHorizontally(spring(dampingRatio = 0.85f)) { it / 16 * dir }) togetherWith fadeOut(tween(120))
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "cc_body"
                ) { curTab ->
                    when (curTab) {
                        0 -> SimpleActivityTab(
                            st = st,
                            ds = ds,
                            zh = zh,
                            onOpenSpaces = { showSpacesSheet = true },
                            onSelectActivity = { selectedActivity = it }
                        )
                        1 -> SimpleApprovalsTab(
                            st = st,
                            zh = zh,
                            notifGranted = notifGranted,
                            health = health,
                            pendingSentinels = pendingSentinels,
                            onOpenSettings = { showGuardSettings = true },
                            onSelectApproval = { selectedApproval = it }
                        )
                        2 -> SimpleComputeTab(st = st, zh = zh)
                        3 -> SimpleRhythmTab(
                            st = st,
                            zh = zh,
                            onAddRoutine = { showAddRoutine = true },
                            onAddWatcher = onAddWatcher,
                            onOpenSettings = { showRhythmSettings = true },
                            onSelectRoutine = { selectedRoutine = it },
                            onSelectWatcher = { selectedWatcher = it }
                        )
                        else -> SimpleIdentityTab(
                            st = st,
                            zh = zh,
                            onEditIdentity = { showIdentitySheet = true },
                            onOpenSoulDoc = { activeDocEditor = "SOUL.md" },
                            onOpenMemoryVault = { showMemoryVaultSheet = true },
                            onOpenDoc = { activeDocEditor = it },
                            onOpenPortability = { showPortabilitySheet = true },
                            onReplayIntro = { st.resetDruleOnboarding(); onDismiss() }
                        )
                    }
                }
            }

            // All Control Center sheets & dialogs — strictly spring-animated with drag-to-dismiss!
            DraSpringSheet(
                visible = showSpacesSheet,
                onDismiss = { showSpacesSheet = false },
                title = if (zh) "空间与追踪器" else "Spaces & boards"
            ) {
                DruleSpacesAndBoardsSection(st = st, zh = zh)
            }

            GuardSettingsSheet(
                visible = showGuardSettings,
                st = st,
                zh = zh,
                notifGranted = notifGranted,
                health = health,
                onOpenNotifAccess = onOpenNotifAccess,
                onDismiss = { showGuardSettings = false }
            )

            RhythmSettingsSheet(
                visible = showRhythmSettings,
                st = st,
                zh = zh,
                onDismiss = { showRhythmSettings = false }
            )

            val actShown = selectedActivity ?: lastSelectedActivity
            val liveActShown = actShown?.let { snap -> ds.activities.firstOrNull { it.id == snap.id } ?: snap }
            ActivityDetailSheet(
                visible = selectedActivity != null && liveActShown != null,
                act = liveActShown,
                zh = zh,
                onDismiss = { selectedActivity = null }
            )

            val apprShown = selectedApproval ?: lastSelectedApproval
            val ccCtx = LocalContext.current
            ApprovalDetailSheet(
                visible = selectedApproval != null && apprShown != null,
                row = apprShown,
                zh = zh,
                onAction = { row ->
                    selectedApproval = null
                    when (row.actionKind) {
                        "open_guard" -> showGuardSettings = true
                        "open_notif" -> onOpenNotifAccess()
                        "open_calendar" -> st.onRequestCalendarPerm?.invoke()
                        "open_notif_post" -> DruleProactiveScheduler.openNotificationSettings(ccCtx)
                        "open_alarm" -> DruleProactiveScheduler.openExactAlarmSettings(ccCtx)
                        "open_compute" -> tabIdx = 2
                        "revoke_bridge" -> if (row.targetKey.isNotBlank()) {
                            st.setGroupDruleBridgeAuthorized(row.targetKey, false)
                            st.showToast(if (zh) "已撤销群聊桥接授权" else "Revoked group bridge")
                        }
                        else -> if (row.revocable) st.revokeDruleApproval(row.id)
                    }
                },
                onDismiss = { selectedApproval = null }
            )

            val rtShown = (selectedRoutine ?: lastSelectedRoutine)?.let { r -> ds.routines.firstOrNull { it.id == r.id } ?: r }
            RoutineDetailSheet(
                visible = selectedRoutine != null && rtShown != null,
                st = st,
                rt = rtShown,
                zh = zh,
                onOpenPermissions = {
                    selectedRoutine = null
                    showGuardSettings = true
                },
                onEditInChat = { rt ->
                    st.prefillDruleChatEdit(rt)
                    selectedRoutine = null
                    onDismiss()
                },
                onDismiss = { selectedRoutine = null }
            )

            val wShown = (selectedWatcher ?: lastSelectedWatcher)?.let { w -> ds.watchers.firstOrNull { it.id == w.id } ?: w }
            WatcherDetailSheet(
                visible = selectedWatcher != null && wShown != null,
                st = st,
                w = wShown,
                zh = zh,
                onDismiss = { selectedWatcher = null }
            )

            IdentityEditSheet(
                visible = showIdentitySheet,
                st = st,
                zh = zh,
                onOpenAvatarStudio = {
                    showIdentitySheet = false
                    st.showDruleAvatarStudio = true
                },
                onDismiss = { showIdentitySheet = false }
            )

            PortabilitySheet(
                visible = showPortabilitySheet,
                st = st,
                zh = zh,
                onDismiss = { showPortabilitySheet = false }
            )

            MemoryVaultSheet(
                visible = showMemoryVaultSheet,
                st = st,
                zh = zh,
                onAddMemory = onAddMemory,
                onImportMemory = onImportMemory,
                onOpenMemoryDoc = {
                    showMemoryVaultSheet = false
                    activeDocEditor = "MEMORY.md"
                },
                onDismiss = { showMemoryVaultSheet = false }
            )

            val docShown = activeDocEditor ?: lastActiveDoc
            BrainDocEditorModal(
                visible = activeDocEditor != null && docShown != null,
                st = st,
                docName = docShown ?: "SOUL.md",
                zh = zh,
                onDismiss = { activeDocEditor = null }
            )

            DruleAddRoutineSheet(
                visible = showAddRoutine,
                st = st,
                zh = zh,
                onDismiss = { showAddRoutine = false }
            )

            DruleAvatarStudioSheet(
                visible = st.showDruleAvatarStudio,
                st = st,
                zh = zh,
                onPickRefPhoto = onPickAvatar,
                onDismiss = { st.showDruleAvatarStudio = false }
            )
        }
    }
}

private fun activityVisual(iconKind: String, zh: Boolean): Pair<ImageVector, String> = when (iconKind.lowercase()) {
    "web" -> Lu.Globe to (if (zh) "网页查询" else "Web")
    "file" -> Lu.FileText to (if (zh) "文件处理" else "Files")
    "routine" -> Lu.Clock to (if (zh) "定时任务" else "Routine")
    "memory", "companion", "heartbeat" -> Lu.CompanionSpark to (if (zh) "陪伴与记忆" else "Companion")
    "notif", "bill", "alert", "payment" -> Lu.BillAlert to (if (zh) "通知与账单" else "Alerts")
    "quota" -> Lu.Gauge to (if (zh) "算力额度" else "Quotas")
    "persona" -> Lu.Pencil to (if (zh) "人设形象" else "Identity")
    "group", "side_chat" -> Lu.SideChat to (if (zh) "协作与支线" else "Threads")
    "sentinel" -> Lu.ShieldCheck to (if (zh) "权限审批" else "Sentinel")
    else -> Lu.GridNodes to (if (zh) "系统任务" else "Task")
}

@Composable
private fun SimpleActivityTab(
    st: AppState,
    ds: DruleState,
    zh: Boolean,
    onOpenSpaces: () -> Unit,
    onSelectActivity: (DruleActivityEntry) -> Unit
) {
    val skin = LocalSkin.current
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val todayKey = remember { DruleBudgetGuard.todayKey() }
    val yestKey = remember {
        Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.let { DruleBudgetGuard.todayKey(it.timeInMillis) }
    }
    val spaceCount = remember(st.sessions) { runCatching { st.app.spaces.list().size }.getOrDefault(0) }
    val grouped = remember(ds.activities, zh) {
        val seenRoutinePerDay = HashSet<String>()
        val clean = ds.activities.filter { act ->
            if (act.iconKind == "routine") {
                val dk = DruleBudgetGuard.todayKey(act.ts)
                seenRoutinePerDay.add("$dk|${act.title}")
            } else true
        }
        clean.groupBy { act ->
            val key = DruleBudgetGuard.todayKey(act.ts)
            when (key) {
                todayKey -> key to (if (zh) "今天" else "Today")
                yestKey -> key to (if (zh) "昨天" else "Yesterday")
                else -> key to key
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (spaceCount > 0 || ds.doodles.isNotEmpty()) {
            item("compact_pills") {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(onClick = onOpenSpaces, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                        Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Lu.Layers, contentDescription = null, tint = skin.sub, modifier = Modifier.size(13.dp))
                            Txt(if (zh) "空间 · $spaceCount" else "Spaces · $spaceCount", style = T.nano, color = skin.sub)
                        }
                    }
                }
            }
        }
        if (grouped.isEmpty()) {
            item("empty_act") {
                Column(
                    Modifier.fillMaxWidth().padding(top = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Lu.GridNodes, contentDescription = null, tint = skin.faint, modifier = Modifier.size(34.dp))
                    Txt(if (zh) "今天很安静" else "Quiet so far", style = T.h2, color = skin.ink)
                    Txt(if (zh) "巡检、账单提醒、记忆与重要动态会安静记在这里。" else "Key actions, alerts, and briefings appear here.", style = T.micro, color = skin.sub)
                }
            }
        }
        grouped.forEach { (dayPair, entries) ->
            item("hdr_${dayPair.first}") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Txt(dayPair.second, style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = skin.ink)
                    if (dayPair.first == todayKey && spaceCount == 0) {
                        Txt(
                            value = if (zh) "空间" else "Spaces",
                            style = T.microBold,
                            color = skin.sub,
                            modifier = Modifier.clickable { onOpenSpaces() }.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            itemsIndexed(entries, key = { _, a -> a.id }) { idx, act ->
                DraAnimatedRowEnter(index = idx.coerceAtMost(8)) {
                    val isRunning = act.status == "running"
                    val (iconVec, _) = activityVisual(act.iconKind, zh)
                    val badgeBg = when (act.iconKind) {
                        "web" -> if (skin.dark) Color(0xFF1A2942) else Color(0xFFE6EEF9)
                        "sentinel", "notif", "bill", "payment" -> if (skin.dark) Color(0xFF33291A) else Color(0xFFF6EFE2)
                        "memory", "companion", "heartbeat" -> if (skin.dark) Color(0xFF1F302D) else Color(0xFFE3F0EC)
                        else -> skin.glassInset
                    }
                    val badgeTint = when {
                        act.status == "error" -> skin.bad
                        act.iconKind == "web" -> if (skin.dark) Color(0xFF7CB2FF) else Color(0xFF2860B8)
                        act.iconKind == "sentinel" || act.iconKind == "notif" || act.iconKind == "bill" -> skin.warn
                        act.iconKind == "memory" || act.iconKind == "companion" -> if (skin.dark) Color(0xFF78C2AF) else Color(0xFF277260)
                        else -> skin.ink.copy(alpha = 0.80f)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectActivity(act) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(CircleShape).background(badgeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isRunning) DraSpinRing(size = 18.dp, color = skin.ink, strokeWidth = 2.dp)
                            else Icon(iconVec, contentDescription = null, tint = badgeTint, modifier = Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Txt(act.title, style = T.h2.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold), color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (act.summary.isNotBlank()) {
                                Txt(act.summary, style = T.cap.copy(fontSize = 13.5.sp), color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Txt(timeFmt.format(Date(act.ts)), style = T.micro.copy(fontFeatureSettings = "tnum"), color = skin.faint)
                        }
                        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.padding(top = 12.dp).size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleApprovalsTab(
    st: AppState,
    zh: Boolean,
    notifGranted: Boolean,
    health: DruleDeliveryHealth,
    pendingSentinels: List<DruleCard.SentinelGateCard>,
    onOpenSettings: () -> Unit,
    onSelectApproval: (ApprovalListRow) -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val dateFmt = remember(zh) { SimpleDateFormat(if (zh) "yyyy年M月d日" else "MMM d, yyyy", if (zh) Locale.SIMPLIFIED_CHINESE else Locale.US) }

    // Strictly AI approval decisions (`ds.approvals` + SentinelGateCards) — OS permissions live inside `权限` sheet, NOT here!
    val decisionRows = remember(ds.approvals, ds.feed, zh) {
        val ledgerRows = ds.approvals.map { rec ->
            ApprovalListRow(
                id = rec.id,
                ts = rec.ts,
                title = rec.title.ifBlank { rec.toolName.ifBlank { if (zh) "审批决定" else "Approval" } },
                detail = rec.detail,
                scope = rec.scope.ifBlank { "once" },
                decision = rec.decision.ifBlank { "allowed" },
                toolName = rec.toolName,
                targetKey = rec.targetKey,
                revocable = rec.decision != "denied",
                actionLabel = if (rec.decision != "denied") (if (zh) "撤销" else "Revoke") else ""
            )
        }
        val ledgerKeys = ledgerRows.map { "${it.toolName}|${it.title}" }.toSet()
        val sentinelRows = ds.feed.flatMap { it.cards }.filterIsInstance<DruleCard.SentinelGateCard>()
            .filter { it.status != "pending" }
            .filterNot { card -> ledgerKeys.contains("${card.toolName}|${card.taskTitle.ifBlank { card.toolName }}") }
            .map { card ->
                ApprovalListRow(
                    id = card.id,
                    ts = card.createdAt,
                    title = card.taskTitle.ifBlank { card.toolName },
                    detail = card.targetSummary.ifBlank { card.resultNote },
                    scope = "once",
                    decision = if (card.status == "allowed_once") "allowed" else "denied",
                    toolName = card.actionTool.ifBlank { card.toolName },
                    targetKey = card.targetSummary,
                    revocable = false
                )
            }
        (ledgerRows + sentinelRows).sortedByDescending { it.ts }.take(60)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item("hdr_guard") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Txt(if (zh) "批准记录" else "Approvals", style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = skin.ink)
                Surface(onClick = onOpenSettings, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Lu.Sliders, contentDescription = null, tint = skin.ink, modifier = Modifier.size(13.dp))
                        Txt(if (zh) "权限" else "Permissions", style = T.nano, color = skin.ink)
                    }
                }
            }
        }
        if (pendingSentinels.isNotEmpty()) {
            itemsIndexed(pendingSentinels, key = { _, c -> "p_${c.id}" }) { _, card ->
                DruleSentinelCard(
                    card = card,
                    zh = zh,
                    onDeny = { st.resolveDruleSentinel(card.id, false) },
                    onAllowOnce = { st.resolveDruleSentinel(card.id, true) }
                )
            }
        }
        item("sec_decisions") {
            if (decisionRows.isEmpty() && pendingSentinels.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 36.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(skin.glassInset)
                        .padding(horizontal = 22.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier.size(48.dp).clip(CircleShape).background(skin.surfaceSolid),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.ApprovalGrant, contentDescription = null, tint = skin.sub, modifier = Modifier.size(22.dp))
                    }
                    Txt(if (zh) "暂无批准记录" else "No approval records", style = T.h2.copy(fontSize = 16.sp), color = skin.ink)
                    Txt(
                        value = if (zh) "发生敏感操作、域名访问、群聊外发或删除确认时，记录会出现在这里；系统权限点右上「权限」管理。" else "Action, domain, forward, and delete approvals appear here. Manage OS permissions under top-right Permissions.",
                        style = T.micro,
                        color = skin.sub
                    )
                }
            } else if (decisionRows.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(skin.glassInset)
                ) {
                    decisionRows.forEachIndexed { idx, row ->
                        if (idx > 0) Box(Modifier.fillMaxWidth().padding(start = 60.dp, end = 14.dp).height(0.5.dp).background(skin.hair))
                        val (iconVec, tint) = approvalVisual(row, skin)
                        val stateLabel = approvalStatusLabel(row, zh)
                        val dateTxt = if (row.ts > 0L) " · ${dateFmt.format(Date(row.ts))}" else ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectApproval(row) }
                                .padding(horizontal = 13.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(skin.surfaceSolid),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(iconVec, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Txt(row.title, style = T.capBold.copy(fontSize = 14.sp), color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Txt(
                                    value = "$stateLabel$dateTxt" + if (row.detail.isNotBlank()) " · ${row.detail.take(34)}" else "",
                                    style = T.nano,
                                    color = skin.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun approvalVisual(row: ApprovalListRow, skin: com.dra.app.ui.Skin): Pair<ImageVector, Color> {
    val okTint = if (skin.dark) Color(0xFF78C2AF) else Color(0xFF1F7A5A)
    return when (row.iconKind) {
        "tier_ro" -> Lu.TierReadOnly to skin.ink
        "tier_ws" -> Lu.TierWorkspace to skin.ink
        "tier_full" -> Lu.TierFullAccess to skin.warn
        "notif" -> Lu.BillAlert to (if (row.decision == "active") okTint else skin.faint)
        "calendar" -> Lu.CalendarClock to (if (row.decision == "active") okTint else skin.faint)
        "spark" -> Lu.CompanionSpark to (if (row.decision == "active") okTint else skin.faint)
        "clock" -> Lu.Clock to (if (row.decision == "active") okTint else skin.faint)
        "network" -> Lu.ApprovalNetwork to okTint
        "side_chat" -> Lu.SideChat to skin.ink
        "domain" -> Lu.ApprovalDomain to skin.ink
        else -> when {
            row.decision == "denied" -> Lu.ApprovalDenied to skin.bad
            row.scope == "domain" -> Lu.ApprovalDomain to skin.ink
            row.scope == "network" -> Lu.ApprovalNetwork to skin.ink
            else -> Lu.ApprovalGrant to okTint
        }
    }
}

private fun approvalStatusLabel(row: ApprovalListRow, zh: Boolean): String = when (row.decision) {
    "denied" -> if (zh) "已拒绝" else "Denied"
    "active" -> if (zh) "已授权" else "Active"
    "inactive" -> if (zh) "未开启" else "Off"
    "always" -> if (zh) "始终允许" else "Always allowed"
    else -> if (row.scope == "always") (if (zh) "始终允许" else "Always allowed") else (if (zh) "已允许此任务" else "Allowed")
}

@Composable
private fun SimpleComputeTab(st: AppState, zh: Boolean) {
    val skin = LocalSkin.current
    val dcfg = st.druleState.config
    val (activeBackend, activeProv, activeModel) = st.resolveDruleBackendTargetTriple()
    val modelChoices = remember(activeBackend, st.backendStates, st.byokProviders) {
        if (activeBackend.isBlank()) emptyList() else st.availableModelsForBackend(activeBackend)
    }
    var showGitHubSheet by remember { mutableStateOf(false) }
    var showConnectorsSheet by remember { mutableStateOf(false) }
    var showFastBrainSheet by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Txt(if (zh) "算力与额度" else "Compute & quotas", style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = skin.ink)

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(skin.surfaceSolid).border(0.7.dp, skin.hair, RoundedCornerShape(20.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val activeLabel = remember(activeBackend, activeModel, modelChoices, zh) {
                val chosenName = modelChoices.firstOrNull { (wireVal, _) ->
                    val m = if (wireVal.contains("::")) wireVal.substringAfter("::") else wireVal
                    m == activeModel
                }?.second ?: activeModel
                if (activeBackend.isBlank()) (if (zh) "未连接" else "Offline")
                else "${GroupMemberSlot(activeBackend).shortTag()}${if (chosenName.isNotBlank()) " · $chosenName" else ""}"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Txt(
                        value = if (zh) "${dcfg.assistantName} 默认模型" else "${dcfg.assistantName} Default Model",
                        style = T.capBold.copy(fontSize = 15.sp),
                        color = skin.ink
                    )
                    Txt(
                        value = if (zh) "对话、主动陪伴、例程、摘要与记忆统一使用" else "Used for chat, proactive, routines, digests & memory",
                        style = T.nano,
                        color = skin.sub
                    )
                }
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(skin.glassInset).padding(horizontal = 9.dp, vertical = 4.dp)) {
                    Txt(activeLabel, style = T.nano.copy(fontWeight = FontWeight.SemiBold), color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("drawork", "codex", "dsh", "agy").forEach { bid ->
                    val sel = activeBackend == bid
                    Surface(
                        onClick = {
                            val opts = st.availableModelsForBackend(bid)
                            st.setDruleAssistantModel(bid, "", opts.firstOrNull()?.first.orEmpty())
                        },
                        shape = RoundedCornerShape(99.dp),
                        color = if (sel) skin.btn else skin.glassInset
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            GroupMemberLogo(bid, size = 13.dp)
                            Txt(GroupMemberSlot(bid).shortTag(), style = T.nano.copy(fontWeight = FontWeight.SemiBold), color = if (sel) skin.on else skin.sub, maxLines = 1)
                        }
                    }
                }
            }
            if (modelChoices.isEmpty()) {
                Txt(if (zh) "当前通道尚未连接，请先在「设置」中登录或填密钥。" else "Not connected yet. Sign in from Settings.", style = T.nano, color = skin.faint)
            } else {
                modelChoices.take(8).forEach { (wireVal, label) ->
                    val (optProv, optModel) = if (wireVal.contains("::")) wireVal.substringBefore("::") to wireVal.substringAfter("::") else "" to wireVal
                    val sel = (optModel == activeModel) && (activeBackend != "drawork" || optProv.isBlank() || optProv == activeProv)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (sel) skin.activeRow else Color.Transparent)
                            .clickable { st.setDruleAssistantModel(activeBackend, optProv, optModel) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Txt(label, style = T.microBold, color = if (sel) skin.ink else skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (sel) Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("codex", "agy", "dsh").forEach { bid ->
                val bs = st.backendStates[OfficialBackendId.fromWireId(bid)]
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.65.dp, skin.hair, RoundedCornerShape(18.dp)).padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupMemberLogo(bid, size = 18.dp)
                        Txt(GroupMemberSlot(bid).displayName(zh), style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        Txt(if (bs?.signedIn == true) (if (zh) "已连接" else "Connected") else (if (zh) "未登录" else "Offline"), style = T.nano, color = if (bs?.signedIn == true) skin.sub else skin.faint)
                    }
                    QuotaWindowsStrip(state = bs, fallbackLabel = st.backendQuotaLabel(bid, zh), zh = zh)
                }
            }
        }

        SimpleNavRow(
            icon = Lu.Globe,
            title = if (zh) "GitHub 连接器" else "GitHub connector",
            sub = if (GitHubConnectorEngine.hasToken(LocalContext.current)) (if (zh) "已配置加密令牌" else "Token configured") else (if (zh) "公开仓库免配置" else "Zero-config public repos"),
            onClick = { showGitHubSheet = true }
        )
        SimpleNavRow(
            icon = Lu.Link,
            title = if (zh) "自定义 HTTPS 连接器" else "Custom HTTPS connectors",
            sub = if (zh) "按需接入私有回调与接口" else "Connect private webhooks or REST APIs",
            onClick = { showConnectorsSheet = true }
        )
        SimpleNavRow(
            icon = Lu.Zap,
            title = if (zh) "后台任务模型（可选覆盖）" else "Background override (optional)",
            sub = if (dcfg.fastBackendId.isBlank()) (if (zh) "跟随默认模型" else "Following default model") else dcfg.fastBackendId.uppercase(Locale.ROOT),
            onClick = { showFastBrainSheet = true }
        )
        Spacer(Modifier.height(20.dp))
    }

    GitHubConnectorSheet(visible = showGitHubSheet, zh = zh, onDismiss = { showGitHubSheet = false })

    DraSpringSheet(
        visible = showConnectorsSheet,
        onDismiss = { showConnectorsSheet = false },
        title = if (zh) "自定义 HTTPS 连接器" else "Custom connectors"
    ) {
        DruleCustomConnectorsCard(st = st, zh = zh)
    }

    DraSpringSheet(
        visible = showFastBrainSheet,
        onDismiss = { showFastBrainSheet = false },
        title = if (zh) "后台任务模型" else "Background model"
    ) {
        Txt(
            if (zh) "默认跟随上方「${dcfg.assistantName} 默认模型」；仅当你想单独省主额度时才切换到其他通道。" else "Follows the Default Model above unless you pick a separate backend for background tasks.",
            style = T.micro,
            color = skin.sub
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("" to (if (zh) "跟随默认" else "Default"), "drawork" to (if (zh) "接口" else "API"), "dsh" to "DSH", "codex" to "Codex", "agy" to "Agy").forEach { (bid, lbl) ->
                val on = dcfg.fastBackendId == bid
                Surface(
                    onClick = { st.updateDruleConfig { it.copy(fastBackendId = bid, fastProviderId = "", fastModelId = "") } },
                    shape = RoundedCornerShape(99.dp),
                    color = if (on) skin.btn else skin.glassInset
                ) {
                    Txt(lbl, style = T.microBold, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp))
                }
            }
        }
    }
}

@Composable
private fun SimpleRhythmTab(
    st: AppState,
    zh: Boolean,
    onAddRoutine: () -> Unit,
    onAddWatcher: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectRoutine: (DruleRoutine) -> Unit,
    onSelectWatcher: (DruleWatcher) -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val hmFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item("hdr_rhythm") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Txt(if (zh) "近期活动" else "Schedule", style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = skin.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Surface(onClick = onOpenSettings, shape = CircleShape, color = skin.glassInset) {
                        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(Lu.Sliders, contentDescription = if (zh) "节律设置" else "Settings", tint = skin.ink, modifier = Modifier.size(15.dp))
                        }
                    }
                    Surface(onClick = onAddRoutine, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Lu.Plus, contentDescription = null, tint = skin.on, modifier = Modifier.size(13.dp))
                            Txt(if (zh) "新建" else "New", style = T.nano, color = skin.on)
                        }
                    }
                }
            }
        }
        if (ds.routines.isEmpty() && ds.watchers.isEmpty()) {
            item("empty_rhythm") {
                Column(
                    Modifier.fillMaxWidth().padding(top = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Lu.Clock, contentDescription = null, tint = skin.faint, modifier = Modifier.size(34.dp))
                    Txt(if (zh) "还没有周期任务" else "No scheduled tasks", style = T.h2, color = skin.ink)
                    Txt(if (zh) "直接跟它说「每天 20:00 汇总通知」，或点右上新建。" else "Ask in chat or tap New to schedule.", style = T.micro, color = skin.sub)
                }
            }
        }
        itemsIndexed(ds.routines, key = { _, r -> "rt_${r.id}" }) { idx, rt ->
            DraAnimatedRowEnter(index = idx.coerceAtMost(8)) {
                val isInterval = rt.intervalMinutes > 0 && !rt.oneShot
                val nextLabel = when {
                    !rt.enabled -> if (zh) "已暂停" else "Paused"
                    rt.triggerAtMs > 0L -> hmFmt.format(Date(rt.triggerAtMs))
                    rt.intervalMinutes > 0 -> {
                        val base = if (rt.lastRunAt > 0L) rt.lastRunAt else System.currentTimeMillis()
                        hmFmt.format(Date(base + rt.intervalMinutes * 60_000L))
                    }
                    else -> DruleSchedulePlanner.formatHm(rt.hour, rt.minute)
                }
                val freqLabel = routineFrequencyLabel(rt, zh)
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onSelectRoutine(rt) }.padding(vertical = 11.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(skin.glassInset),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isInterval) Lu.Clock else Lu.CalendarClock,
                            contentDescription = null,
                            tint = if (rt.enabled) skin.ink else skin.faint,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Txt(rt.title, style = T.h2.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold), color = if (rt.enabled) skin.ink else skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Txt(nextLabel, style = T.micro.copy(fontFeatureSettings = "tnum"), color = skin.sub)
                        Txt(freqLabel, style = T.micro, color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
                }
            }
        }
        itemsIndexed(ds.watchers, key = { _, w -> "w_${w.id}" }) { idx, w ->
            DraAnimatedRowEnter(index = (idx + ds.routines.size).coerceAtMost(8)) {
                val kindLabel = when (w.kind.lowercase()) {
                    "price" -> if (zh) "价格" else "Price"
                    "rss" -> "RSS"
                    "web" -> if (zh) "网页" else "Web"
                    "github" -> "GitHub"
                    else -> if (zh) "盯防" else "Watch"
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onSelectWatcher(w) }.padding(vertical = 11.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(skin.glassInset),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.Globe, contentDescription = null, tint = if (w.enabled) skin.ink else skin.faint, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Txt(w.title, style = T.h2.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold), color = if (w.enabled) skin.ink else skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Txt(if (w.enabled) (if (zh) "$kindLabel · 零消耗预检" else "$kindLabel · 0-token precheck") else (if (zh) "已暂停" else "Paused"), style = T.micro, color = skin.sub)
                        Txt(w.lastSummary.ifBlank { w.url.take(44) }, style = T.micro, color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
                }
            }
        }
        item("add_watcher_link") {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).clickable { onAddWatcher() }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(Lu.Plus, contentDescription = null, tint = skin.sub, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Txt(if (zh) "添加网页 / GitHub / 价格盯防" else "Add web, GitHub or price watcher", style = T.microBold, color = skin.sub)
            }
        }
    }
}

private fun routineFrequencyLabel(rt: DruleRoutine, zh: Boolean): String = when {
    rt.intervalMinutes >= 60 && rt.intervalMinutes % 60 == 0 ->
        if (zh) "每 ${rt.intervalMinutes / 60} 小时 · 静默更新" else "Every ${rt.intervalMinutes / 60}h · quiet"
    rt.intervalMinutes > 0 ->
        if (zh) "每 ${rt.intervalMinutes} 分钟 · 静默更新" else "Every ${rt.intervalMinutes}m · quiet"
    rt.oneShot ->
        if (zh) "仅一次 · ${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}" else "Once · ${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}"
    else ->
        if (zh) "每天 ${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}" else "Daily ${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}"
}

@Composable
private fun SimpleIdentityTab(
    st: AppState,
    zh: Boolean,
    onEditIdentity: () -> Unit,
    onOpenSoulDoc: () -> Unit,
    onOpenMemoryVault: () -> Unit,
    onOpenDoc: (String) -> Unit,
    onOpenPortability: () -> Unit,
    onReplayIntro: () -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val cfg = ds.config
    val dateFmt = remember { SimpleDateFormat("yyyy/M/d", Locale.getDefault()) }
    val docsMeta = remember(cfg.assistantName, ds.memories.size, ds.watchers.size, ds.routines.size) {
        st.ensureDruleBrainDocsSeeded()
        DruleBrainDocs.listDocs(st.druleBrainDir()).associateBy { it.first }
    }
    val soulDate = docsMeta["SOUL.md"]?.third?.takeIf { it > 0L }?.let { dateFmt.format(Date(it)) } ?: dateFmt.format(Date())
    val memDate = docsMeta["MEMORY.md"]?.third?.takeIf { it > 0L }?.let { dateFmt.format(Date(it)) } ?: dateFmt.format(Date())

    val soulGrad = if (skin.dark) {
        Brush.linearGradient(listOf(Color(0xFF4B433B), Color(0xFF23211E)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFEAE3DA), Color(0xFFCFC5B9)))
    }
    val memGrad = if (skin.dark) {
        Brush.linearGradient(listOf(Color(0xFF24433B), Color(0xFF152522)))
    } else {
        Brush.linearGradient(listOf(Color(0xFFD9EAE5), Color(0xFFB7D3CB)))
    }
    val cardTextPrimary = if (skin.dark) Color(0xFFF3F4F6) else Color(0xFF181C22)
    val cardTextMuted = cardTextPrimary.copy(alpha = 0.68f)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        Txt(cfg.assistantName, style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = skin.ink)

        Surface(
            onClick = onEditIdentity,
            modifier = Modifier.fillMaxWidth().height(50.dp).pressDetent(targetScale = 0.98f),
            shape = RoundedCornerShape(99.dp),
            color = skin.surfaceSolid,
            border = BorderStroke(0.75.dp, skin.hair)
        ) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(Lu.Pencil, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Txt(if (zh) "编辑" else "Edit", style = T.capBold, color = skin.ink)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1.0f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(soulGrad)
                    .border(0.8.dp, if (skin.dark) Color.White.copy(0.08f) else Color.White.copy(0.55f), RoundedCornerShape(24.dp))
                    .clickable { onOpenSoulDoc() }
                    .padding(16.dp)
            ) {
                Column(Modifier.align(Alignment.TopStart), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt(if (zh) "人设" else "Persona", style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = cardTextPrimary)
                    Txt(if (zh) "SOUL.md · 跨后端" else "SOUL.md · shared", style = T.nano, color = cardTextMuted)
                }
                Row(
                    Modifier.fillMaxWidth().align(Alignment.BottomStart),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Txt(soulDate, style = T.micro.copy(fontFeatureSettings = "tnum"), color = cardTextMuted)
                    Icon(Lu.Heart, contentDescription = null, tint = cardTextMuted, modifier = Modifier.size(19.dp))
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1.0f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(memGrad)
                    .border(0.8.dp, if (skin.dark) Color.White.copy(0.08f) else Color.White.copy(0.55f), RoundedCornerShape(24.dp))
                    .clickable { onOpenMemoryVault() }
                    .padding(16.dp)
            ) {
                Column(Modifier.align(Alignment.TopStart), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Txt(if (zh) "记忆" else "Memory", style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = cardTextPrimary)
                    Txt(
                        value = if (ds.memoryDrafts.isNotEmpty()) (if (zh) "${ds.memoryDrafts.size} 条待审核" else "${ds.memoryDrafts.size} drafts")
                        else (if (zh) "${ds.memories.size} 条 · MEMORY.md" else "${ds.memories.size} · MEMORY.md"),
                        style = T.nano,
                        color = cardTextMuted
                    )
                }
                Row(
                    Modifier.fillMaxWidth().align(Alignment.BottomStart),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Txt(memDate, style = T.micro.copy(fontFeatureSettings = "tnum"), color = cardTextMuted)
                    Icon(Lu.MemoryCloud, contentDescription = null, tint = cardTextMuted, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Fixed single-row chip strip: all 4 fit cleanly with zero horizontal clipping!
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("USER.md", "GOALS.md", "JOURNAL.md").forEach { docName ->
                Surface(
                    onClick = { onOpenDoc(docName) },
                    shape = RoundedCornerShape(99.dp),
                    color = skin.glassInset
                ) {
                    Txt(
                        docName,
                        style = T.nano.copy(fontSize = 10.5.sp),
                        color = skin.sub,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(
                onClick = onReplayIntro,
                shape = RoundedCornerShape(99.dp),
                color = skin.glassInset
            ) {
                Txt(
                    if (zh) "重看引导" else "Intro",
                    style = T.nano.copy(fontSize = 10.5.sp),
                    color = skin.faint,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                )
            }
        }

        // Muse & third-party assistant portability button
        Surface(
            onClick = onOpenPortability,
            modifier = Modifier.fillMaxWidth().pressDetent(targetScale = 0.98f),
            shape = RoundedCornerShape(18.dp),
            color = skin.surfaceSolid,
            border = BorderStroke(0.75.dp, skin.hair)
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(skin.glassInset)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Lu.ImportBundle, contentDescription = null, tint = skin.ink, modifier = Modifier.size(15.dp))
                    Icon(Lu.ExportBundle, contentDescription = null, tint = skin.sub, modifier = Modifier.size(15.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Txt(
                        value = if (zh) "导入 / 导出（兼容 Muse 等第三方）" else "Import / Export (Muse & more)",
                        style = T.capBold,
                        color = skin.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Txt(
                        value = if (zh) "迁移人设、记忆与例程，导出自动脱敏密钥" else "Transfer persona, memory & routines — secrets redacted",
                        style = T.nano,
                        color = skin.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

/** Muse-grade Activity Detail Sheet (Porcelain & Obsidian glass). */
@Composable
private fun ActivityDetailSheet(
    visible: Boolean,
    act: DruleActivityEntry?,
    zh: Boolean,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val dtFmt = remember(zh) {
        SimpleDateFormat(if (zh) "yyyy年M月d日 HH:mm" else "MMM d, yyyy · HH:mm", if (zh) Locale.SIMPLIFIED_CHINESE else Locale.US)
    }
    DraSpringSheet(visible = visible && act != null, onDismiss = onDismiss, title = null, dragToDismiss = true) {
        if (act != null) {
            val (iconVec, catLabel) = activityVisual(act.iconKind, zh)
            val isRunning = act.status == "running"
            val isError = act.status == "error"
            val pillBg = when {
                isError -> skin.bad.copy(alpha = 0.14f)
                isRunning -> skin.warn.copy(alpha = 0.14f)
                skin.dark -> Color(0xFF1F362E)
                else -> Color(0xFFE3F2EC)
            }
            val pillFg = when {
                isError -> skin.bad
                isRunning -> skin.warn
                skin.dark -> Color(0xFF6DD3AC)
                else -> Color(0xFF1A7452)
            }
            val statusTxt = when {
                isError -> if (zh) "失败" else "Error"
                isRunning -> if (zh) "进行中" else "Running"
                else -> if (zh) "完成" else "Done"
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(pillBg).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Txt(statusTxt, style = T.nano.copy(fontWeight = FontWeight.Bold), color = pillFg)
                }
                Txt(dtFmt.format(Date(act.ts)), style = T.nano.copy(fontFeatureSettings = "tnum"), color = skin.faint)
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Txt(act.title, style = T.title.copy(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold), color = skin.ink)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(iconVec, contentDescription = null, tint = skin.sub, modifier = Modifier.size(14.dp))
                    Txt(catLabel, style = T.micro, color = skin.sub)
                }
            }

            if (act.summary.isNotBlank()) {
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(skin.glassInset)
                        .padding(14.dp)
                ) {
                    Txt(act.summary, style = T.cap.copy(lineHeight = 20.sp), color = skin.ink)
                }
            }

            val stepTimeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(if (zh) "执行步骤" else "STEPS", style = T.nano.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = skin.faint, modifier = Modifier.padding(horizontal = 4.dp))
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(skin.glassInset)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (act.steps.isNotEmpty()) {
                        act.steps.forEachIndexed { idx, step ->
                            if (idx > 0) {
                                Box(Modifier.fillMaxWidth().padding(start = 26.dp, top = 6.dp, bottom = 6.dp).height(0.5.dp).background(skin.hair))
                            }
                            val sRunning = step.status == "running"
                            val sError = step.status == "error"
                            val sTint = when {
                                sError -> skin.bad
                                sRunning -> skin.warn
                                skin.dark -> Color(0xFF6DD3AC)
                                else -> Color(0xFF1A7452)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(Modifier.padding(top = 2.dp).size(16.dp), contentAlignment = Alignment.Center) {
                                    if (sRunning) {
                                        DraSpinRing(size = 14.dp, color = sTint, strokeWidth = 1.9.dp)
                                    } else {
                                        Icon(if (sError) Lu.ApprovalDenied else Lu.Check, contentDescription = null, tint = sTint, modifier = Modifier.size(15.dp))
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Txt(step.label, style = T.capBold.copy(fontSize = 13.5.sp), color = skin.ink, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        Txt(stepTimeFmt.format(Date(step.ts)), style = T.nano.copy(fontFeatureSettings = "tnum"), color = skin.faint)
                                    }
                                    if (step.detail.isNotBlank()) {
                                        Txt(step.detail, style = T.nano, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (isRunning) {
                                DraSpinRing(size = 15.dp, color = pillFg, strokeWidth = 2.dp)
                            } else {
                                Icon(if (isError) Lu.ApprovalDenied else Lu.Check, contentDescription = null, tint = pillFg, modifier = Modifier.size(16.dp))
                            }
                            Txt(
                                value = when {
                                    isError -> if (zh) "$catLabel 执行未完成，可稍后重试" else "$catLabel failed — try again later"
                                    isRunning -> if (zh) "$catLabel 正在处理中…" else "$catLabel is running…"
                                    else -> if (zh) "$catLabel 已顺利执行完毕" else "$catLabel completed cleanly"
                                },
                                style = T.capBold,
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Muse-grade Approval & Live Grant Detail Sheet with contextual Action / Revoke button. */
@Composable
private fun ApprovalDetailSheet(
    visible: Boolean,
    row: ApprovalListRow?,
    zh: Boolean,
    onAction: (ApprovalListRow) -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val dtFmt = remember(zh) {
        SimpleDateFormat(if (zh) "yyyy年M月d日 HH:mm" else "MMM d, yyyy · HH:mm", if (zh) Locale.SIMPLIFIED_CHINESE else Locale.US)
    }
    DraSpringSheet(visible = visible && row != null, onDismiss = onDismiss, title = null, dragToDismiss = true) {
        if (row != null) {
            val (iconVec, tint) = approvalVisual(row, skin)
            val isDenied = row.decision == "denied"
            val isInactive = row.decision == "inactive"
            val statusTxt = approvalStatusLabel(row, zh)
            val pillBg = when {
                isDenied -> skin.bad.copy(alpha = 0.14f)
                isInactive -> skin.glassInset
                skin.dark -> Color(0xFF1F362E)
                else -> Color(0xFFE3F2EC)
            }
            val pillFg = when {
                isDenied -> skin.bad
                isInactive -> skin.sub
                skin.dark -> Color(0xFF6DD3AC)
                else -> Color(0xFF1A7452)
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(pillBg).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Txt(statusTxt, style = T.nano.copy(fontWeight = FontWeight.Bold), color = pillFg)
                }
                if (row.ts > 0L) {
                    Txt(dtFmt.format(Date(row.ts)), style = T.nano.copy(fontFeatureSettings = "tnum"), color = skin.faint)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(skin.glassInset), contentAlignment = Alignment.Center) {
                    Icon(iconVec, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Txt(row.title, style = T.title.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold), color = skin.ink)
                    val scopeLabel = when (row.scope) {
                        "tier" -> if (zh) "全局执行策略" else "Global execution policy"
                        "os" -> if (zh) "系统权限状态" else "OS permission state"
                        "network" -> if (zh) "已连接后端桥接" else "Connected backend bridge"
                        "bridge" -> if (zh) "跨会话隐私桥接" else "Cross-chat privacy bridge"
                        "domain" -> if (zh) "外部域与连接器" else "External domain / connector"
                        "always" -> if (zh) "长期允许规则" else "Persistent allow rule"
                        else -> if (zh) "单次决策记录" else "One-time decision"
                    }
                    Txt(if (row.toolName.isNotBlank()) "$scopeLabel · ${row.toolName}" else scopeLabel, style = T.nano, color = skin.sub)
                }
            }

            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(skin.glassInset)
                    .padding(14.dp)
            ) {
                Txt(
                    value = row.detail.ifBlank {
                        row.targetKey.ifBlank {
                            if (zh) "未记录额外参数详情。" else "No additional parameters recorded."
                        }
                    },
                    style = T.cap.copy(lineHeight = 20.sp),
                    color = skin.ink
                )
            }

            val btnLabel = row.actionLabel.ifBlank {
                if (row.revocable) (if (zh) "撤销授权" else "Revoke") else ""
            }
            if (btnLabel.isNotBlank()) {
                val isDestructive = row.actionKind == "revoke_bridge" || (row.actionKind.isBlank() && row.revocable)
                Surface(
                    onClick = { onAction(row) },
                    modifier = Modifier.fillMaxWidth().height(46.dp).pressDetent(targetScale = 0.97f),
                    shape = RoundedCornerShape(99.dp),
                    color = if (isDestructive) skin.bad.copy(alpha = 0.12f) else skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Txt(btnLabel, style = T.capBold, color = if (isDestructive) skin.bad else skin.on)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun looksLimitedOutcomeNote(note: String): Boolean {
    if (note.isBlank()) return false
    return Regex("""(没法拿到|无法获取|被拦截|拦截|失败|超时|出错|受限|failed|timeout|blocked|error|denied)""", RegexOption.IGNORE_CASE)
        .containsMatchIn(note)
}

/** Muse-grade Routine Detail Sheet with calm grouped sections, honest run history & "Edit in chat". */
@Composable
private fun RoutineDetailSheet(
    visible: Boolean,
    st: AppState,
    rt: DruleRoutine?,
    zh: Boolean,
    onOpenPermissions: () -> Unit,
    onEditInChat: (DruleRoutine) -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    var showAllHistory by remember(rt?.id) { mutableStateOf(false) }
    val dateFmt = remember(zh) { SimpleDateFormat(if (zh) "M月d日" else "MMM d", if (zh) Locale.SIMPLIFIED_CHINESE else Locale.US) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val okDotColor = if (skin.dark) Color(0xFF34D399) else Color(0xFF1F9D68)
    val neutralDotColor = skin.sub

    DraSpringSheet(visible = visible && rt != null, onDismiss = onDismiss, title = null, dragToDismiss = true, spacing = 9.dp, maxHeightFraction = 0.86f) {
        if (rt != null) {
            val isQuiet = rt.intervalMinutes > 0 && !rt.oneShot
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(skin.glassInset).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Txt(if (zh) "任务" else "Task", style = T.nano.copy(fontWeight = FontWeight.Bold), color = skin.ink)
                }
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(skin.glassInset).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Txt(
                        value = when {
                            isQuiet -> if (zh) "静默" else "Quiet"
                            rt.oneShot -> if (zh) "单次" else "Once"
                            else -> if (zh) "每日" else "Daily"
                        },
                        style = T.nano.copy(fontWeight = FontWeight.Medium),
                        color = skin.sub
                    )
                }
                if (!rt.enabled) {
                    Box(Modifier.clip(RoundedCornerShape(99.dp)).background(skin.warn.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Txt(if (zh) "已暂停" else "Paused", style = T.nano, color = skin.warn)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt(rt.title, style = T.title.copy(fontSize = 21.sp, fontWeight = FontWeight.ExtraBold), color = skin.ink)
                Txt(routineFrequencyLabel(rt, zh), style = T.micro, color = skin.sub)
            }

            if (rt.prompt.isNotBlank() && rt.prompt != rt.title) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(skin.glassInset).padding(horizontal = 13.dp, vertical = 10.dp)
                ) {
                    Txt(rt.prompt, style = T.cap, color = skin.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            // Calm grouped card: Enabled Switch + Permissions >
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(skin.glassInset)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Txt(if (zh) "已启用" else "Enabled", style = T.capBold, color = skin.ink)
                    DraSoftSwitch(checked = rt.enabled, onCheckedChange = { st.toggleDruleRoutine(rt.id, it) })
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(0.5.dp).background(skin.hair))
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenPermissions() }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Txt(if (zh) "权限" else "Permissions", style = T.capBold, color = skin.ink)
                    Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
                }
            }

            // Grouped recent execution history card (honest dots when output reports blocked/failed copy!)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(if (zh) "最近运行记录" else "RECENT RUNS", style = T.nano.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = skin.faint, modifier = Modifier.padding(horizontal = 4.dp))
                val history = rt.runHistory.sortedByDescending { it.ts }
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(skin.glassInset)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (history.isEmpty()) {
                        if (rt.lastRunAt > 0L) {
                            val limited = looksLimitedOutcomeNote(rt.lastSummary)
                            val dotC = if (limited) neutralDotColor else okDotColor
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Txt("${dateFmt.format(Date(rt.lastRunAt))}  ${timeFmt.format(Date(rt.lastRunAt))}", style = T.micro.copy(fontFeatureSettings = "tnum"), color = skin.ink)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(dotC))
                                    Txt(if (limited) (if (zh) "受限" else "Limited") else (if (zh) "成功" else "OK"), style = T.nano, color = dotC)
                                }
                            }
                            if (rt.lastSummary.isNotBlank()) {
                                Txt(rt.lastSummary, style = T.nano, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Txt(if (zh) "暂无执行历史" else "No runs recorded yet", style = T.micro, color = skin.faint)
                        }
                    } else {
                        val shown = if (showAllHistory) history else history.take(3)
                        shown.forEachIndexed { idx, run ->
                            if (idx > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
                            val limited = run.ok && looksLimitedOutcomeNote(run.note)
                            val dotC = when {
                                !run.ok -> skin.bad
                                limited -> neutralDotColor
                                else -> okDotColor
                            }
                            val statusLbl = when {
                                !run.ok -> if (zh) "失败" else "Failed"
                                limited -> if (zh) "受限" else "Limited"
                                else -> if (zh) "成功" else "OK"
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Txt(
                                        "${dateFmt.format(Date(run.ts))}  ${timeFmt.format(Date(run.ts))}",
                                        style = T.micro.copy(fontFeatureSettings = "tnum"),
                                        color = skin.ink
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(dotC))
                                        Txt(
                                            value = statusLbl,
                                            style = T.nano.copy(fontWeight = FontWeight.SemiBold),
                                            color = dotC
                                        )
                                    }
                                }
                                if (run.note.isNotBlank()) {
                                    Txt(run.note, style = T.nano, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (history.size > 3) {
                            Txt(
                                value = if (showAllHistory) (if (zh) "收起" else "Show less") else (if (zh) "查看更多（${history.size}）" else "Show more (${history.size})"),
                                style = T.microBold,
                                color = skin.sub,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAllHistory = !showAllHistory }
                                    .padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                    }
                }
            }

            // Actions: Primary Edit in chat / Secondary Run now / Subtle destructive Delete
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = { onEditInChat(rt) },
                    modifier = Modifier.fillMaxWidth().height(44.dp).pressDetent(targetScale = 0.97f),
                    shape = RoundedCornerShape(99.dp),
                    color = skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Txt(if (zh) "在聊天中编辑" else "Edit in chat", style = T.capBold, color = skin.on)
                    }
                }
                Surface(
                    onClick = { st.runDruleRoutineNow(rt.id); onDismiss() },
                    modifier = Modifier.fillMaxWidth().height(44.dp).pressDetent(targetScale = 0.97f),
                    shape = RoundedCornerShape(99.dp),
                    color = skin.glassInset
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Txt(if (zh) "立即运行" else "Run now", style = T.capBold, color = skin.ink)
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clickable { st.deleteDruleRoutine(rt.id); onDismiss() }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Txt(if (zh) "删除" else "Delete", style = T.capBold, color = skin.bad)
                }
            }
        }
    }
}

/** Muse-compatible Import / Export Portability Sheet (Markdown & JSON, live preview & secret redaction). */
@Composable
private fun PortabilitySheet(
    visible: Boolean,
    st: AppState,
    zh: Boolean,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf("import") }
    var rawText by remember { mutableStateOf("") }
    var overwrite by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()?.let { loaded ->
                rawText = loaded.take(200_000)
                st.showToast(if (zh) "已载入文件（${loaded.length} 字符）" else "Loaded file (${loaded.length} chars)")
            } ?: st.showToast(if (zh) "无法读取该文件" else "Could not read file")
        }
    }

    val preview = remember(rawText, st.druleState.memories) {
        if (rawText.isBlank()) null
        else runCatching { DrulePortability.parseExternalAssistantBundle(rawText, st.druleState.memories) }.getOrNull()
    }

    DraSpringSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = if (zh) "导入 / 导出" else "Import / Export"
    ) {
        DraGlidingSegmentedBar(
            options = listOf("import" to (if (zh) "导入" else "Import"), "export" to (if (zh) "导出" else "Export")),
            selectedKey = mode,
            onSelect = { mode = it }
        )

        if (mode == "import") {
            Txt(
                value = if (zh) "支持粘贴 Muse 等第三方导出文本、Markdown 段落或 JSON 备份；导入前会自动检测冲突与脱敏密钥。" else "Paste Muse-style text, Markdown sections, or JSON backups. Conflicts and secrets are detected before import.",
                style = T.micro,
                color = skin.sub
            )
            Surface(
                onClick = { filePicker.launch(arrayOf("text/*", "application/json", "*/*")) },
                shape = RoundedCornerShape(99.dp),
                color = skin.glassInset,
                border = BorderStroke(0.7.dp, skin.hair)
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Lu.ImportBundle, contentDescription = null, tint = skin.ink, modifier = Modifier.size(14.dp))
                    Txt(if (zh) "从文件加载 (.md / .json / .txt)" else "Load from file (.md / .json / .txt)", style = T.microBold, color = skin.ink)
                }
            }
            WarmInput(
                value = rawText,
                onValueChange = { rawText = it },
                placeholder = if (zh) "在此粘贴人设、记忆、例程或 JSON…" else "Paste persona, memories, routines, or JSON…",
                singleLine = false
            )

            preview?.let { pv ->
                val secCount = listOf(pv.soulMarkdown, pv.userMarkdown, pv.goalsMarkdown, pv.journalMarkdown).count { it.isNotBlank() }
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(skin.glassInset)
                        .border(0.75.dp, skin.hair, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Txt(
                        value = if (zh) "识别预览 · ${pv.sourceFormat}" else "Preview · ${pv.sourceFormat}",
                        style = T.microBold,
                        color = skin.ink
                    )
                    val summaryLine = buildList {
                        if (pv.assistantName.isNotBlank()) add(if (zh) "名称：${pv.assistantName}" else "Name: ${pv.assistantName}")
                        add(if (zh) "记忆 ${pv.memories.size} 条" else "${pv.memories.size} memories")
                        add(if (zh) "例程 ${pv.routines.size} 条" else "${pv.routines.size} routines")
                        if (secCount > 0) add(if (zh) "文档 $secCount 份" else "$secCount docs")
                    }.joinToString(" · ")
                    Txt(summaryLine, style = T.nano, color = skin.sub)
                    if (pv.conflictCount > 0) {
                        Txt(
                            value = if (zh) "发现 ${pv.conflictCount} 条可能与现有记忆冲突" else "${pv.conflictCount} potential memory conflicts",
                            style = T.nano,
                            color = skin.warn
                        )
                    }
                    if (pv.redactedSecrets > 0) {
                        Txt(
                            value = if (zh) "已自动脱敏 ${pv.redactedSecrets} 处疑似密钥" else "Redacted ${pv.redactedSecrets} possible secrets",
                            style = T.nano,
                            color = skin.warn
                        )
                    }
                }
            }

            ToggleLine(
                label = if (zh) "覆盖冲突的记忆与文档" else "Overwrite conflicting items",
                checked = overwrite,
                onChange = { overwrite = it }
            )

            Surface(
                onClick = {
                    if (rawText.isBlank()) {
                        st.showToast(if (zh) "请先粘贴文本或加载文件" else "Paste text or load a file first")
                    } else {
                        val msg = st.importExternalAssistantText(rawText, overwrite)
                        st.showToast(msg)
                        rawText = ""
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(99.dp),
                color = if (rawText.isBlank()) skin.glassInset else skin.btn
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Txt(
                        value = if (zh) "确认合并导入" else "Confirm & merge import",
                        style = T.capBold,
                        color = if (rawText.isBlank()) skin.faint else skin.on
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        } else {
            Txt(
                value = if (zh) "导出的内容包含当前人设、用户画像、记忆、目标与例程，并会自动脱敏疑似 API Key 与令牌。" else "Exports persona, profile, memories, goals, and routines. Possible API keys and tokens are automatically redacted.",
                style = T.micro,
                color = skin.sub
            )
            Surface(
                onClick = {
                    st.exportAssistantPortable("markdown")
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(46.dp).pressDetent(targetScale = 0.98f),
                shape = RoundedCornerShape(99.dp),
                color = skin.btn
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Lu.ExportBundle, contentDescription = null, tint = skin.on, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(7.dp))
                    Txt(if (zh) "复制 Markdown（兼容 Muse）" else "Copy Markdown (Muse-ready)", style = T.capBold, color = skin.on)
                }
            }
            Surface(
                onClick = {
                    st.exportAssistantPortable("json")
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(46.dp).pressDetent(targetScale = 0.98f),
                shape = RoundedCornerShape(99.dp),
                color = skin.glassInset
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Lu.FileCode, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(7.dp))
                    Txt(if (zh) "复制 JSON 完整备份" else "Copy JSON backup", style = T.capBold, color = skin.ink)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SimpleNavRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(skin.surfaceSolid)
            .border(0.65.dp, skin.hair, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(skin.glassInset), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Txt(title, style = T.capBold, color = skin.ink)
            Txt(sub, style = T.nano, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun GuardSettingsSheet(
    visible: Boolean,
    st: AppState,
    zh: Boolean,
    notifGranted: Boolean,
    health: DruleDeliveryHealth,
    onOpenNotifAccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val ds = st.druleState
    val cfg = ds.config
    val curTier = remember(cfg.sandboxMode) { SandboxMode.fromRaw(cfg.sandboxMode) }
    var confirmFullAccess by remember { mutableStateOf(false) }
    var confirmClearInbox by remember { mutableStateOf(false) }
    val dangerOnInk = if (skin.dark) skin.paper else Color.White

    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "权限与隐私" else "Permissions & privacy", spacing = 10.dp, maxHeightFraction = 0.86f) {
        // Calm grouped execution tier picker (zero harsh black borders!)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(skin.glassInset)
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            listOf(
                Triple(SandboxMode.READ_ONLY, if (zh) "只读" else "Read-only", if (zh) "读直接放行；写入与删除需确认" else "Reads freely; writes require approval"),
                Triple(SandboxMode.WORKSPACE_WRITE, if (zh) "工作区可写" else "Workspace write", if (zh) "可改工作区；删除仍需确认" else "Edits workspace; deletes require approval"),
                Triple(SandboxMode.FULL_ACCESS, if (zh) "完全访问" else "Full access", if (zh) "授权范围内直接执行（删除仍确认）" else "Full scope (deletes still confirm)")
            ).forEachIndexed { idx, (mode, label, desc) ->
                val sel = curTier == mode
                val tierIcon = when (mode) {
                    SandboxMode.READ_ONLY -> Lu.TierReadOnly
                    SandboxMode.WORKSPACE_WRITE -> Lu.TierWorkspace
                    SandboxMode.FULL_ACCESS -> Lu.TierFullAccess
                }
                if (idx > 0 && !sel) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(0.5.dp).background(skin.hair))
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(if (sel) skin.activeRow else Color.Transparent)
                        .clickable {
                            if (mode == SandboxMode.FULL_ACCESS && curTier != SandboxMode.FULL_ACCESS) confirmFullAccess = true
                            else st.setDruleSandboxMode(mode)
                        }.padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(if (sel) skin.glassInset else skin.surfaceSolid), contentAlignment = Alignment.Center) {
                        Icon(tierIcon, contentDescription = null, tint = if (mode == SandboxMode.FULL_ACCESS) skin.warn else skin.ink, modifier = Modifier.size(16.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Txt(label, style = T.capBold, color = skin.ink)
                        Txt(desc, style = T.nano, color = skin.sub)
                    }
                    if (sel) Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                }
            }
        }
        // Grouped privacy toggles
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.glassInset).padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Txt(if (zh) "允许读取系统通知" else "Notification listener", style = T.microBold, color = skin.ink)
                    Txt(if (zh) "自动忽略验证码与敏感应用" else "Skips OTPs and sensitive apps", style = T.nano, color = skin.sub)
                }
                DraSoftSwitch(checked = cfg.sourceNotifEnabled, onCheckedChange = { en -> st.updateDruleConfig { it.copy(sourceNotifEnabled = en) } })
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Txt(if (zh) "仅本地整理通知" else "Local-only digest", style = T.microBold, color = skin.ink)
                    Txt(if (zh) "禁止把通知正文发给云端模型" else "Never sends notification bodies to cloud", style = T.nano, color = skin.sub)
                }
                DraSoftSwitch(checked = cfg.localOnlyNoCloudNotif, onCheckedChange = { en -> st.updateDruleConfig { it.copy(localOnlyNoCloudNotif = en) } })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { if (notifGranted) st.pullDruleNotificationsNow(silent = false) else onOpenNotifAccess() }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "同步通知" else "Sync", style = T.capBold, color = skin.on) }
            }
            Surface(onClick = { st.summarizeDruleNotificationsNow() }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "分类汇总" else "Classify", style = T.capBold, color = skin.ink) }
            }
            if (ds.inboxNotifications.isNotEmpty()) {
                Surface(onClick = { confirmClearInbox = true }, modifier = Modifier.height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.bad.copy(0.12f)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) { Txt(if (zh) "清空" else "Clear", style = T.capBold, color = skin.bad) }
                }
            }
        }
        // Grouped OS permissions list
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.glassInset).padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            AtelierPermRow(if (zh) "通知读取权限" else "Notification access", notifGranted, if (zh) "已授权" else "OK", if (zh) "去开启" else "Allow", onOpenNotifAccess)
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            AtelierPermRow(if (zh) "实况通知" else "Live notifications", health.notifAllowed, if (zh) "已开启" else "OK", if (zh) "去开启" else "Allow") { DruleProactiveScheduler.openNotificationSettings(ctx) }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            AtelierPermRow(if (zh) "日历冲突检测" else "Calendar read", DruleCalendarReader.hasPermission(ctx), if (zh) "已授权" else "OK", if (zh) "去授权" else "Allow") { st.onRequestCalendarPerm?.invoke() }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            AtelierPermRow(if (zh) "电池无限制" else "Battery unrestricted", health.batteryUnrestricted, if (zh) "无限制" else "OK", if (zh) "去放行" else "Allow") { DruleProactiveScheduler.openBatteryOptimizationSettings(ctx) }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            AtelierPermRow(if (zh) "精确闹钟唤醒" else "Exact alarms", health.exactAlarmAllowed, if (zh) "已允许" else "OK", if (zh) "去开启" else "Allow") { DruleProactiveScheduler.openExactAlarmSettings(ctx) }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            AtelierPermRow(if (zh) "系统自启动" else "ROM autostart", false, "", if (zh) "检查" else "Check") { DruleProactiveScheduler.openMiuiAutostartSettings(ctx) }
        }
    }

    DraSpringDialog(visible = confirmFullAccess, onDismiss = { confirmFullAccess = false }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(skin.warn.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Lu.TierFullAccess, contentDescription = null, tint = skin.warn, modifier = Modifier.size(17.dp))
            }
            Txt(if (zh) "开启完全访问？" else "Enable full access?", style = T.h2, color = skin.ink)
        }
        Txt(if (zh) "删除操作与跨群聊转发仍会强制确认。" else "Irreversible deletes and group forwards still require confirmation.", style = T.micro, color = skin.sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { confirmFullAccess = false }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) }
            }
            Surface(onClick = { confirmFullAccess = false; st.setDruleSandboxMode(SandboxMode.FULL_ACCESS) }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.warn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "确认" else "Enable", style = T.microBold, color = dangerOnInk) }
            }
        }
    }

    DraSpringDialog(visible = confirmClearInbox, onDismiss = { confirmClearInbox = false }) {
        Txt(if (zh) "清空通知收件箱？" else "Clear inbox?", style = T.h2, color = skin.ink)
        Txt(if (zh) "清空后无法恢复已抓取的通知记录。" else "Captured notification items will be cleared.", style = T.micro, color = skin.sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { confirmClearInbox = false }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) }
            }
            Surface(onClick = { confirmClearInbox = false; st.clearDruleInbox() }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.bad) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "清空" else "Clear", style = T.microBold, color = dangerOnInk) }
            }
        }
    }
}

@Composable
private fun RhythmSettingsSheet(visible: Boolean, st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    val cfg = st.druleState.config
    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "节律与主动策略" else "Rhythm settings") {
        Txt(if (zh) "早报时间" else "Morning brief", style = T.microBold, color = skin.sub)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(7 to 0, 8 to 30, 9 to 30, 11 to 0).forEach { (h, m) ->
                val on = cfg.morningBriefHour == h && cfg.morningBriefMinute == m
                Surface(onClick = { st.setDruleSchedule(morningHour = h, morningMinute = m) }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                    Txt(DruleSchedulePlanner.formatHm(h, m), style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                }
            }
        }
        Txt(if (zh) "每日通知整理" else "Daily digest", style = T.microBold, color = skin.sub)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(12 to 0, 18 to 0, 21 to 0, 22 to 30).forEach { (h, m) ->
                val on = cfg.notifSummaryHour == h && cfg.notifSummaryMinute == m
                Surface(onClick = { st.setDruleSchedule(notifSummaryHour = h, notifSummaryMinute = m) }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                    Txt(DruleSchedulePlanner.formatHm(h, m), style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { st.runDrulePatrolNow(forceBrief = true); onDismiss() }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "发送简报" else "Send brief", style = T.capBold, color = skin.on) }
            }
            Surface(onClick = { st.runDrulePatrolNow(forceBrief = false); onDismiss() }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "立即巡检" else "Patrol", style = T.capBold, color = skin.ink) }
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.glassInset).padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            ToggleLine(if (zh) "静音时段（默认 23:00–07:00）" else "Quiet hours (23:00–07:00)", cfg.quietHoursEnabled) { en -> st.updateDruleConfig { it.copy(quietHoursEnabled = en) } }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            ToggleLine(if (zh) "自主主动陪伴" else "Proactive companion", cfg.heartbeatEnabled) { en -> st.updateDruleConfig { it.copy(heartbeatEnabled = en) } }
            if (cfg.heartbeatEnabled) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = if (cfg.heartbeatIntervalMinutes <= 0) 4.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0, 15, 30, 60, 120).forEach { mins ->
                        val on = cfg.heartbeatIntervalMinutes == mins
                        val lbl = if (mins <= 0) (if (zh) "不限" else "Free") else (if (zh) "${mins}分" else "${mins}m")
                        Surface(onClick = { st.updateDruleConfig { it.copy(heartbeatIntervalMinutes = mins) } }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.surfaceSolid) {
                            Txt(lbl, style = T.nano, color = if (on) skin.on else skin.sub, maxLines = 1, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                    }
                }
                if (cfg.heartbeatIntervalMinutes <= 0) {
                    Txt(
                        value = if (zh) "完全随机主动陪伴（随亲密度与心境自然起伏），可能较快消耗模型额度。" else "Unrestricted random initiative (shaped by bond & mood) — may consume quota faster.",
                        style = T.nano,
                        color = skin.warn,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            ToggleLine(if (zh) "事件驱动紧急提醒" else "Event-driven wake", cfg.eventProactiveEnabled) { en -> st.updateDruleConfig { it.copy(eventProactiveEnabled = en) } }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            ToggleLine(if (zh) "对话后自动提炼记忆" else "Auto-extract memories", cfg.autoMemoryEnabled) { en -> st.updateDruleConfig { it.copy(autoMemoryEnabled = en) } }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(skin.hair))
            ToggleLine(if (zh) "盯防变动调用模型摘要" else "LLM watcher summary", cfg.watcherLlmSummaryEnabled) { en -> st.updateDruleConfig { it.copy(watcherLlmSummaryEnabled = en) } }
        }
    }
}

@Composable
private fun ToggleLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Txt(label, style = T.microBold, color = skin.ink, modifier = Modifier.weight(1f).padding(end = 10.dp))
        DraSoftSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun GitHubConnectorSheet(visible: Boolean, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    val ghCtx = LocalContext.current
    val ghScope = rememberCoroutineScope()
    var ghDefaultRepo by remember { mutableStateOf(GitHubConnectorEngine.defaultRepo(ghCtx)) }
    var ghPatInput by remember { mutableStateOf("") }
    var ghHasPat by remember { mutableStateOf(GitHubConnectorEngine.hasToken(ghCtx)) }
    var ghPatHint by remember { mutableStateOf(GitHubConnectorEngine.maskedTokenHint(ghCtx)) }
    var ghTesting by remember { mutableStateOf(false) }
    var ghStatus by remember { mutableStateOf("") }
    var ghStatusOk by remember { mutableStateOf(true) }

    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "GitHub 连接器" else "GitHub connector") {
        Txt(
            if (zh) "公开仓库免配置可直接查询。可选填令牌（密钥库加密）解锁私有仓库与通知。"
            else "Public repos work zero-config via HTML/Atom/Raw fallbacks. Optional encrypted token unlocks private repos.",
            style = T.nano,
            color = skin.sub
        )
        OutlinedTextField(
            value = ghDefaultRepo,
            onValueChange = { ghDefaultRepo = it },
            singleLine = true,
            label = { Txt(if (zh) "默认仓库（owner/repo）" else "Default repo (owner/repo)", style = T.nano, color = skin.sub) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = ghPatInput,
            onValueChange = { ghPatInput = it },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Txt(if (ghHasPat) (if (zh) "更新令牌（已存：$ghPatHint）" else "Replace token ($ghPatHint)") else (if (zh) "可选令牌（ghp_...）" else "Optional token (ghp_...)"), style = T.nano, color = skin.sub) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = {
                GitHubConnectorEngine.saveDefaultRepo(ghCtx, ghDefaultRepo)
                if (ghPatInput.isNotBlank()) {
                    if (!GitHubConnectorEngine.saveToken(ghCtx, ghPatInput)) {
                        ghStatusOk = false; ghStatus = if (zh) "密钥库加密失败" else "Encryption failed"; return@Surface
                    }
                    ghPatInput = ""
                }
                ghHasPat = GitHubConnectorEngine.hasToken(ghCtx)
                ghPatHint = GitHubConnectorEngine.maskedTokenHint(ghCtx)
                ghStatusOk = true; ghStatus = if (zh) "已保存" else "Saved"
            }, modifier = Modifier.weight(1f).height(38.dp), shape = RoundedCornerShape(11.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on) }
            }
            Surface(onClick = {
                if (ghTesting) return@Surface
                ghTesting = true
                ghScope.launch {
                    val (ok, msg) = withContext(Dispatchers.IO) { GitHubConnectorEngine.testConnection(ghCtx) }
                    ghTesting = false; ghStatusOk = ok; ghStatus = msg
                }
            }, modifier = Modifier.weight(1f).height(38.dp), shape = RoundedCornerShape(11.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (ghTesting) (if (zh) "测试中…" else "Testing…") else (if (zh) "测试" else "Test"), style = T.microBold, color = skin.ink) }
            }
            if (ghHasPat) {
                Surface(onClick = { GitHubConnectorEngine.clearToken(ghCtx); ghHasPat = false; ghPatHint = ""; ghStatusOk = true; ghStatus = if (zh) "已清除" else "Cleared" }, modifier = Modifier.height(38.dp), shape = RoundedCornerShape(11.dp), color = skin.bad.copy(0.10f)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) { Txt(if (zh) "清除" else "Clear", style = T.microBold, color = skin.bad) }
                }
            }
        }
        if (ghStatus.isNotBlank()) Txt(ghStatus, style = T.nano, color = if (ghStatusOk) skin.sub else skin.bad)
    }
}

@Composable
private fun WatcherDetailSheet(visible: Boolean, st: AppState, w: DruleWatcher?, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    DraSpringSheet(visible = visible && w != null, onDismiss = onDismiss, title = w?.title) {
        if (w != null) {
            Txt("${w.kind} · ${w.url}", style = T.micro, color = skin.sub)
            if (w.lastSummary.isNotBlank()) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.glassInset).padding(11.dp)) {
                    Txt(w.lastSummary, style = T.micro, color = skin.ink)
                }
            }
            ToggleLine(if (zh) "启用盯防" else "Enabled", w.enabled) { st.toggleDruleWatcher(w.id, it) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(onClick = { st.runDruleWatcherPrecheck(w.id); onDismiss() }, modifier = Modifier.weight(1f).height(42.dp), shape = RoundedCornerShape(99.dp), color = skin.btn) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "立即检查" else "Check now", style = T.microBold, color = skin.on) }
                }
                Surface(onClick = { st.deleteDruleWatcher(w.id); onDismiss() }, modifier = Modifier.height(42.dp), shape = RoundedCornerShape(99.dp), color = skin.bad.copy(0.10f)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 18.dp)) { Txt(if (zh) "删除" else "Delete", style = T.microBold, color = skin.bad) }
                }
            }
        }
    }
}

@Composable
private fun IdentityEditSheet(visible: Boolean, st: AppState, zh: Boolean, onOpenAvatarStudio: () -> Unit, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    val cfg = st.druleState.config
    var nameDraft by remember(cfg.assistantName, visible) { mutableStateOf(cfg.assistantName) }
    var callDraft by remember(cfg.userCallName, visible) { mutableStateOf(cfg.userCallName) }

    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "编辑身份" else "Edit identity") {
        WarmInput(value = nameDraft, onValueChange = { nameDraft = it }, placeholder = if (zh) "助理名字" else "Assistant name")
        WarmInput(value = callDraft, onValueChange = { callDraft = it }, placeholder = if (zh) "希望怎么称呼你" else "How to call you")
        DraGlidingSegmentedBar(
            options = listOf("calm" to (if (zh) "沉稳" else "Calm"), "crisp" to (if (zh) "干练" else "Crisp"), "warm" to (if (zh) "温暖" else "Warm")),
            selectedKey = cfg.toneStyle,
            onSelect = { st.updateDruleIdentity(toneStyle = it) }
        )
        // Always-on HD 3D: 2D/3D toggle removed per v1.6 design!
        DraGlidingSegmentedBar(options = listOf("chat" to (if (zh) "首屏：对话" else "Home: Chat"), "drule" to cfg.assistantName), selectedKey = cfg.launchHome, onSelect = { st.setLaunchHome(it) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = onOpenAvatarStudio, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "形象工坊" else "3D Studio", style = T.capBold, color = skin.ink) }
            }
            Surface(onClick = {
                val clean = nameDraft.trim()
                if (clean.isBlank()) {
                    st.showToast(if (zh) "助理名字不能为空" else "Name cannot be empty")
                } else {
                    st.updateDruleIdentity(assistantName = clean, userCallName = callDraft)
                    st.showToast(if (zh) "已保存：$clean" else "Saved: $clean")
                    onDismiss()
                }
            }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.capBold, color = skin.on) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun MemoryVaultSheet(
    visible: Boolean,
    st: AppState,
    zh: Boolean,
    onAddMemory: () -> Unit,
    onImportMemory: () -> Unit,
    onOpenMemoryDoc: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    var editingMemory by remember { mutableStateOf<DruleMemoryItem?>(null) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }
    var lastDeleteId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingDeleteId) { if (pendingDeleteId != null) lastDeleteId = pendingDeleteId }
    var showPurge by remember { mutableStateOf(false) }
    val dangerOnInk = if (skin.dark) skin.paper else Color.White

    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "记忆（${ds.memories.size}）" else "Memory (${ds.memories.size})") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Surface(onClick = onOpenMemoryDoc, modifier = Modifier.weight(1.2f).height(36.dp), shape = RoundedCornerShape(10.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt("MEMORY.md", style = T.nano, color = skin.on) }
            }
            Surface(onClick = onAddMemory, modifier = Modifier.weight(0.9f).height(36.dp), shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "新增" else "Add", style = T.nano, color = skin.ink) }
            }
            Surface(onClick = onImportMemory, modifier = Modifier.weight(0.9f).height(36.dp), shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "导入" else "Import", style = T.nano, color = skin.ink) }
            }
            Surface(onClick = { st.exportDruleMemoriesOnlyToClipboard(redactSensitive = true) }, modifier = Modifier.weight(0.9f).height(36.dp), shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "导出" else "Export", style = T.nano, color = skin.ink) }
            }
        }
        if (ds.memoryDrafts.isNotEmpty()) {
            ds.memoryDrafts.forEach { d ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(skin.glassInset).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(d.title, style = T.microBold, color = skin.ink)
                    Txt(d.detail, style = T.nano, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(onClick = { st.confirmDruleMemoryDraft(d.id, false) }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                            Txt(if (zh) "保留" else "Keep", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                        if (d.conflictId.isNotBlank()) {
                            Surface(onClick = { st.confirmDruleMemoryDraft(d.id, true) }, shape = RoundedCornerShape(99.dp), color = skin.surfaceSolid) {
                                Txt(if (zh) "覆盖" else "Replace", style = T.nano, color = skin.ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                        Surface(onClick = { st.dismissDruleMemoryDraft(d.id) }, shape = RoundedCornerShape(99.dp), color = skin.bad.copy(0.10f)) {
                            Txt(if (zh) "忽略" else "Skip", style = T.nano, color = skin.bad, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                    }
                }
            }
        }
        if (ds.memories.isEmpty()) {
            Txt(if (zh) "暂无长期记忆。" else "No memories saved yet.", style = T.micro, color = skin.faint)
        }
        ds.memories.forEach { m ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(skin.glassInset).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(m.title, style = T.microBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Txt(m.detail, style = T.nano, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Lu.Pencil, contentDescription = if (zh) "编辑" else "Edit", tint = skin.sub, modifier = Modifier.size(16.dp).clickable { editingMemory = m }.padding(2.dp))
                Spacer(Modifier.width(10.dp))
                Icon(Lu.Trash2, contentDescription = if (zh) "删除" else "Delete", tint = skin.faint, modifier = Modifier.size(16.dp).clickable { pendingDeleteId = m.id }.padding(2.dp))
            }
        }
        if (ds.memories.isNotEmpty()) {
            Txt(if (zh) "清空全部记忆" else "Purge all memories", style = T.nano, color = skin.bad, modifier = Modifier.clickable { showPurge = true }.padding(vertical = 4.dp))
        }
        Spacer(Modifier.height(12.dp))
    }

    DruleEditMemoryDialog(st = st, mem = editingMemory, zh = zh, onDismiss = { editingMemory = null })

    DraSpringDialog(visible = pendingDeleteId != null, onDismiss = { pendingDeleteId = null }) {
        Txt(if (zh) "删除这条记忆？" else "Delete memory?", style = T.h2, color = skin.ink)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { pendingDeleteId = null }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) }
            }
            Surface(onClick = {
                val id = pendingDeleteId ?: lastDeleteId
                pendingDeleteId = null
                if (!id.isNullOrBlank()) st.deleteDruleMemory(id)
            }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.bad) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "删除" else "Delete", style = T.microBold, color = dangerOnInk) }
            }
        }
    }

    DraSpringDialog(visible = showPurge, onDismiss = { showPurge = false }) {
        Txt(if (zh) "清空全部本地记忆？" else "Purge all memories?", style = T.h2, color = skin.ink)
        Txt(if (zh) "此操作会移除所有已保存记忆条目。" else "All saved local memory entries will be removed.", style = T.micro, color = skin.sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { showPurge = false }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) }
            }
            Surface(onClick = { showPurge = false; st.clearAllDruleMemories() }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.bad) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "清空" else "Purge", style = T.microBold, color = dangerOnInk) }
            }
        }
    }
}

@Composable
private fun BrainDocEditorModal(visible: Boolean, st: AppState, docName: String, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var docText by remember(docName, visible) {
        st.ensureDruleBrainDocsSeeded()
        mutableStateOf(DruleBrainDocs.readDoc(st.druleBrainDir(), docName).second)
    }
    DraSpringDialog(visible = visible, onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(
                value = when {
                    docName == "SOUL.md" && zh -> "人设 (SOUL.md)"
                    docName == "SOUL.md" -> "Persona (SOUL.md)"
                    docName == "MEMORY.md" && zh -> "记忆 (MEMORY.md)"
                    docName == "MEMORY.md" -> "Memory (MEMORY.md)"
                    else -> docName
                },
                style = T.h2,
                color = skin.ink
            )
            Icon(Lu.X, contentDescription = if (zh) "关闭" else "Close", tint = skin.sub, modifier = Modifier.size(20.dp).clickable { onDismiss() })
        }
        BasicTextField(
            value = docText,
            onValueChange = { docText = it },
            textStyle = T.micro.copy(color = skin.ink, lineHeight = 20.sp),
            cursorBrush = SolidColor(skin.ink),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 220.dp, max = 380.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(skin.glassInset)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = onDismiss, modifier = Modifier.weight(1f).height(44.dp), shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.capBold, color = skin.sub) }
            }
            Surface(onClick = {
                val (ok, msg) = DruleBrainDocs.writeDoc(st.druleBrainDir(), docName, docText)
                if (ok && docName == "SOUL.md") {
                    Regex("""^- (?:名字|Name)[：:]\s*(.+)$""", RegexOption.MULTILINE).find(docText)?.groupValues?.getOrNull(1)?.trim()
                        ?.takeIf { it.isNotBlank() }?.let { nm ->
                            val clean = nm.take(24)
                            val persona = when {
                                docText.contains("## 个性化补充") -> docText.substringAfter("## 个性化补充", "").trim()
                                docText.contains("## Custom") -> docText.substringAfter("## Custom", "").substringAfter("\n", "").trim()
                                else -> ""
                            }
                            st.updateDruleConfig { it.copy(assistantName = clean, customPersona = persona.ifBlank { it.customPersona }) }
                        }
                }
                st.showToast(if (ok) (if (zh) "已保存 $docName" else "Saved $docName") else msg)
                if (ok) onDismiss()
            }, modifier = Modifier.weight(1f).height(44.dp), shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.capBold, color = skin.on) }
            }
        }
    }
}

@Composable
private fun AtelierPermRow(label: String, ok: Boolean, okText: String, fixText: String, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Txt(label, style = T.cap, color = skin.ink, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(if (ok) okText else fixText, style = T.microBold, color = if (ok) skin.sub else skin.warn)
            Icon(if (ok) Lu.Check else Lu.ChevronRight, contentDescription = null, tint = if (ok) skin.sub else skin.warn, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun DruleAddRoutineSheet(visible: Boolean, st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var hour by remember { mutableStateOf("23") }
    var min by remember { mutableStateOf("0") }
    DraSpringSheet(visible = visible, onDismiss = onDismiss, title = if (zh) "新建定时例程" else "New routine") {
        WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "标题（如：检查项目状态）" else "Title (e.g. Check repo status)")
        WarmInput(value = prompt, onValueChange = { prompt = it }, placeholder = if (zh) "到点执行的指令" else "Instruction to run", singleLine = false)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { WarmInput(value = hour, onValueChange = { hour = it.filter(Char::isDigit).take(2) }, placeholder = if (zh) "时 (0-23)" else "Hour (0-23)") }
            Box(Modifier.weight(1f)) { WarmInput(value = min, onValueChange = { min = it.filter(Char::isDigit).take(2) }, placeholder = if (zh) "分 (0-59)" else "Min (0-59)") }
        }
        Surface(
            onClick = {
                if (title.isNotBlank()) {
                    st.addDruleRoutine(title, prompt.ifBlank { title }, hour.toIntOrNull() ?: 9, min.toIntOrNull() ?: 0)
                    title = ""; prompt = ""
                    onDismiss()
                }
            },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(99.dp),
            color = skin.btn
        ) {
            Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存例程" else "Save routine", style = T.capBold, color = skin.on) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DruleAvatarStudioSheet(
    visible: Boolean,
    st: AppState,
    zh: Boolean,
    onPickRefPhoto: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val cfg = st.druleState.config
    var prompt by remember { mutableStateOf("") }
    val hasCustom = cfg.customMascotDir.isNotBlank() || cfg.avatarPath.isNotBlank()

    DraSpringSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = if (zh) "3D 形象工坊" else "3D Avatar Studio",
        headerEnd = if (hasCustom) {
            {
                Txt(
                    value = if (zh) "切回小灯灵" else "Use Lantern-Bot",
                    style = T.microBold,
                    color = skin.sub,
                    modifier = Modifier.clickable { st.resetOfficialLanternBot(); onDismiss() }.padding(4.dp)
                )
            }
        } else null
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DraworkLanternBot3D(
                mood = "idle",
                size = 76.dp,
                seed = 0,
                customMascotDir = cfg.customMascotDir,
                customPhotoPath = cfg.avatarPath
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt(
                    value = if (hasCustom) (if (zh) "当前：自定义形象" else "Custom companion")
                    else (if (zh) "官方形象：哑光陶瓷小灯灵" else "Official: Lantern-Bot 3D"),
                    style = T.capBold,
                    color = skin.ink
                )
                Txt(
                    value = if (zh) "支持一句话生成专属 3D 形象，或上传参考图二创。"
                    else "Generate a custom 3D companion with AI, or remix a photo.",
                    style = T.nano.copy(fontWeight = FontWeight.Normal),
                    color = skin.sub
                )
            }
        }
        WarmInput(
            value = prompt,
            onValueChange = { prompt = it },
            placeholder = if (zh) "描述想要的 3D 形象…" else "Describe your 3D companion…",
            singleLine = false
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = onPickRefPhoto,
                modifier = Modifier.weight(1f).height(46.dp),
                shape = RoundedCornerShape(99.dp),
                color = skin.glassInset
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Lu.Image, contentDescription = null, tint = skin.ink, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Txt(
                        value = if (st.druleMascotRefUri != null) (if (zh) "已选参考图" else "Photo ready") else (if (zh) "上传参考图" else "Upload photo"),
                        style = T.microBold,
                        color = skin.ink
                    )
                }
            }
            Surface(
                onClick = {
                    if (!st.druleAvatarGenerating) st.generateCustomDruleMascot(prompt, st.druleMascotRefUri)
                },
                modifier = Modifier.weight(1.3f).height(46.dp),
                shape = RoundedCornerShape(99.dp),
                color = skin.btn
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    if (st.druleAvatarGenerating) {
                        DraSpinRing(size = 14.dp, color = skin.on, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Txt(if (zh) "生成中…" else "Creating…", style = T.microBold, color = skin.on)
                    } else {
                        Icon(Lu.Sparkles, contentDescription = null, tint = skin.on, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Txt(
                            value = if (st.druleMascotRefUri != null) (if (zh) "AI 二创 / 应用" else "Remix / Apply") else (if (zh) "AI 生成 3D 形象" else "Generate 3D"),
                            style = T.microBold,
                            color = skin.on
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
