package com.dra.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
            .background(if (bmp != null) skin.surfaceSolid else Color(0xFF050608)),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Avatar",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Image(
                painter = painterResource(R.drawable.brand),
                contentDescription = "Avatar",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

/**
 * Drawork's original "手账式工作台" (Atelier Notebook Workbench) for Drule:
 * - Completely redesigned away from Muse's centered photo + 5-icon capsule bar.
 * - Top Atelier hero card: living animated hand-drawn mascot (rotates AI doodles automatically, zero "重画" button)
 *   + Assistant Name + playful live status + avatar badge + pending Sentinel count pill.
 * - Crisp labeled horizontal segmented bar: `手账 / 守卫 / 算力 / 节律 / 记忆`.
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
            while (true) {
                delay(6500L)
                moodTick++
            }
        }
    }

    BackHandler(enabled = visible && !subModalOpen) {
        when {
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
                // Top navigation row
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = onDismiss,
                        modifier = Modifier.size(38.dp).pressDetent(targetScale = 0.92f),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.surfaceSolid,
                        border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Lu.X, contentDescription = "Close", tint = skin.ink, modifier = Modifier.size(17.dp))
                        }
                    }
                    Txt(
                        value = if (zh) "手账工作台" else "Atelier Workbench",
                        style = T.microBold,
                        color = skin.sub
                    )
                    Surface(
                        onClick = {
                            st.refreshAllBackendQuotas(manual = true)
                            st.pullDruleNotificationsNow(silent = false)
                        },
                        modifier = Modifier.size(38.dp).pressDetent(targetScale = 0.92f),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.surfaceSolid,
                        border = BorderStroke(0.85.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Lu.RefreshCw, contentDescription = "Refresh", tint = skin.ink, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Original Atelier Hero Card (living hand-drawn mascot + status + avatar edit)
                val heroShape = RoundedCornerShape(24.dp)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .shadow(if (skin.dark) 8.dp else 5.dp, heroShape, ambientColor = skin.shadowTint),
                    shape = heroShape,
                    color = skin.surfaceSolid,
                    border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DraBot3DWebStage(
                            mood = effectiveMood,
                            size = 86.dp,
                            mode = "badge",
                            active = visible && !st.showDruleAvatarStudio && !st.showDruleFullStage,
                            customMascotDir = cfg.customMascotDir,
                            customPhotoPath = cfg.avatarPath,
                            onTap = { st.showDruleFullStage = true }
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(cfg.assistantName, style = T.title.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold), color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                BetaTag()
                                if (pendingSentinels.isNotEmpty()) {
                                    Box(
                                        Modifier.clip(RoundedCornerShape(99.dp)).background(skin.warn.copy(0.16f)).padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Txt(if (zh) "${pendingSentinels.size} 待批" else "${pendingSentinels.size} pending", style = T.nano, color = skin.warn)
                                    }
                                }
                            }
                            val livePhrase = when {
                                pendingSentinels.isNotEmpty() -> DrulePlayfulCopy.pickWorkingPhrase(zh, "sentinel", moodTick)
                                st.druleRunning -> DrulePlayfulCopy.pickWorkingPhrase(zh, effectiveMood, moodTick)
                                else -> DrulePlayfulCopy.pickIdlePhrase(zh, moodTick)
                            }
                            AnimatedContent(
                                targetState = livePhrase,
                                transitionSpec = { (fadeIn(tween(220)) + slideInVertically { it / 2 }) togetherWith fadeOut(tween(150)) },
                                label = "cc_live_phrase"
                            ) { ph ->
                                Txt(ph, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                                val tier = SandboxMode.fromRaw(cfg.sandboxMode)
                                Txt(if (zh) "权限 · ${tier.labelZh}" else tier.labelEn, style = T.nano.copy(fontWeight = FontWeight.Medium), color = skin.faint)
                                Txt(if (zh) "手账 · ${ds.activities.size}" else "${ds.activities.size} logs", style = T.nano.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = skin.faint)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clickable { st.showDruleAvatarStudio = true }
                                .pressDetent(targetScale = 0.92f),
                            contentAlignment = Alignment.Center
                        ) {
                            DruleAvatar(avatarPath = cfg.avatarPath, size = 34.dp, ringPulse = st.druleRunning)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(skin.btn)
                                    .border(1.dp, skin.surfaceSolid, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.Pencil, contentDescription = "Avatar", tint = skin.on, modifier = Modifier.size(8.dp))
                            }
                        }
                    }
                }

                // Original labeled 5-tab Atelier strip (short Chinese labels + spring pill!)
                val tabs = if (zh) {
                    listOf("手账", "守卫", "算力", "节律", "记忆")
                } else {
                    listOf("Journal", "Guard", "Compute", "Rhythm", "Memory")
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(skin.glassInset)
                        .padding(3.dp)
                ) {
                    val slotW = maxWidth / tabs.size.toFloat()
                    val pillOffset by animateDpAsState(
                        targetValue = slotW * tabIdx,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                        label = "atelier_tab_pill"
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = pillOffset)
                            .width(slotW)
                            .fillMaxHeight()
                            .shadow(if (skin.dark) 2.dp else 3.dp, RoundedCornerShape(11.dp), ambientColor = skin.shadowTint, spotColor = skin.shadowTint)
                            .clip(RoundedCornerShape(11.dp))
                            .background(skin.activeRow)
                    )
                    Row(Modifier.fillMaxSize()) {
                        tabs.forEachIndexed { idx, label ->
                            val sel = tabIdx == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(11.dp))
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { tabIdx = idx },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Txt(
                                        value = label,
                                        style = T.microBold.copy(fontSize = 12.2.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium),
                                        color = if (sel) skin.ink else skin.sub,
                                        maxLines = 1
                                    )
                                    if (idx == 1 && pendingSentinels.isNotEmpty()) {
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(skin.warn))
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = tabIdx,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(190)) + slideInHorizontally(spring(dampingRatio = 0.85f)) { it / 14 * dir }) togetherWith fadeOut(tween(130))
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "atelier_tab_body"
                ) { curTab ->
                    when (curTab) {
                        0 -> AtelierJournalTab(st = st, ds = ds, zh = zh)
                        1 -> AtelierGuardTab(st = st, zh = zh, pendingSentinels = pendingSentinels, notifGranted = notifGranted, health = health, onOpenNotifAccess = onOpenNotifAccess)
                        2 -> AtelierComputeTab(st = st, zh = zh, notifGranted = notifGranted, onOpenNotifAccess = onOpenNotifAccess)
                        3 -> AtelierRhythmTab(st = st, zh = zh, onAddRoutine = { showAddRoutine = true }, onAddWatcher = onAddWatcher)
                        else -> AtelierMemoryTab(st = st, zh = zh, onPickAvatar = onPickAvatar, onAddMemory = onAddMemory, onImportMemory = onImportMemory, onClose = onDismiss)
                    }
                }
            }

            if (showAddRoutine) {
                DruleAddRoutineSheet(st = st, zh = zh, onDismiss = { showAddRoutine = false })
            }
            if (st.showDruleAvatarStudio) {
                DruleAvatarStudioSheet(
                    st = st,
                    zh = zh,
                    onPickRefPhoto = onPickAvatar,
                    onDismiss = { st.showDruleAvatarStudio = false }
                )
            }
        }
    }
}

@Composable
private fun AtelierJournalTab(st: AppState, ds: DruleState, zh: Boolean) {
    val skin = LocalSkin.current
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val todayKey = remember { DruleBudgetGuard.todayKey() }
    val yestKey = remember {
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        DruleBudgetGuard.todayKey(c.timeInMillis)
    }
    val grouped = remember(ds.activities, zh) {
        ds.activities.groupBy { act ->
            val key = DruleBudgetGuard.todayKey(act.ts)
            when (key) {
                todayKey -> key to (if (zh) "今天" else "Today")
                yestKey -> key to (if (zh) "昨天" else "Yesterday")
                else -> key to key
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item("spaces_boards_v140") {
            DruleSpacesAndBoardsSection(st = st, zh = zh)
        }
        if (ds.doodles.isNotEmpty()) {
            item("doodle_shelf") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Txt(if (zh) "随手涂鸦（${ds.doodles.size}）" else "Sketchbook (${ds.doodles.size})", style = T.microBold, color = skin.sub)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ds.doodles.takeLast(8).reversed().forEachIndexed { i, sk ->
                            Column(
                                modifier = Modifier
                                    .width(86.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(skin.surfaceSolid)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(16.dp))
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                DruleLivingAvatarBadge(mood = sk.mood, doodles = listOf(sk), seed = i * 3, size = 44.dp)
                                Txt(sk.caption.ifBlank { sk.mood }, style = T.nano.copy(fontSize = 9.8.sp), color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (ds.activities.isEmpty()) {
            item("empty_act") {
                Column(Modifier.fillMaxWidth().padding(top = 46.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DruleHandDrawnMascot(mood = "idle", size = 76.dp, seed = 11)
                    Txt(if (zh) "手账还是空白的" else "Journal is blank", style = T.h2, color = skin.ink)
                    Txt(if (zh) "静默收到的通知、文件修改、额度巡检和定时例程都会记在这里。" else "Every real action, routine, and quiet sync lands here.", style = T.micro, color = skin.sub)
                }
            }
        }
        grouped.forEach { (dayPair, entries) ->
            item("hdr_${dayPair.first}") {
                Txt(dayPair.second, style = T.microBold, color = skin.sub, modifier = Modifier.padding(top = 6.dp))
            }
            itemsIndexed(entries, key = { _, a -> a.id }) { idx, act ->
                val isRunning = act.status == "running"
                val iconVec: ImageVector = when (act.iconKind) {
                    "notif" -> Lu.Activity
                    "file" -> Lu.FileText
                    "web" -> Lu.Globe
                    "routine" -> Lu.Clock
                    "memory" -> Lu.Sparkles
                    "quota" -> Lu.Gauge
                    "persona" -> Lu.Pencil
                    "group" -> Lu.Layers
                    "sentinel" -> Lu.ShieldCheck
                    else -> Lu.Zap
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .staggeredEntrance(idx, maxStagger = 6)
                        .clip(RoundedCornerShape(16.dp))
                        .background(skin.surfaceSolid)
                        .border(0.7.dp, skin.hair, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .animateContentSize(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(skin.glassInset),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isRunning) {
                            DraSpinRing(size = 16.dp, color = skin.ink, strokeWidth = 2.dp)
                        } else {
                            Icon(iconVec, contentDescription = null, tint = if (act.status == "error") skin.bad else skin.ink, modifier = Modifier.size(16.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Txt(act.title, style = T.capBold.copy(fontSize = 13.5.sp), color = skin.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Txt(timeFmt.format(Date(act.ts)), style = T.nano.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Normal), color = skin.faint)
                        }
                        if (act.summary.isNotBlank()) {
                            Txt(act.summary, style = T.micro, color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AtelierGuardTab(
    st: AppState,
    zh: Boolean,
    pendingSentinels: List<DruleCard.SentinelGateCard>,
    notifGranted: Boolean,
    health: DruleDeliveryHealth,
    onOpenNotifAccess: () -> Unit
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val ds = st.druleState
    val cfg = ds.config
    val curTier = remember(cfg.sandboxMode) { SandboxMode.fromRaw(cfg.sandboxMode) }
    var confirmFullAccess by remember { mutableStateOf(false) }
    var confirmClearInbox by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (pendingSentinels.isNotEmpty()) {
            Txt(if (zh) "待审批敏感操作（${pendingSentinels.size}）" else "Pending Sentinel (${pendingSentinels.size})", style = T.h2, color = skin.warn)
            pendingSentinels.forEach { card ->
                DruleSentinelCard(
                    card = card,
                    zh = zh,
                    onDeny = { st.resolveDruleSentinel(card.id, false) },
                    onAllowOnce = { st.resolveDruleSentinel(card.id, true) }
                )
            }
        }

        Txt(if (zh) "三档执行权限（严格联动所有工具）" else "Execution access tiers", style = T.h2, color = skin.ink)
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            val tierSpecs = listOf(
                Triple(SandboxMode.READ_ONLY, if (zh) "只读" else "Read-only", if (zh) "读文件/通知/网页/额度直接放行；任何写入、编辑、删除或改例程都会弹出 Sentinel 单次审批。" else "Reads freely; any mutation pauses for Sentinel approval."),
                Triple(SandboxMode.WORKSPACE_WRITE, if (zh) "工作区可写" else "Workspace write", if (zh) "可读写改工作区文件与例程记忆；删除操作和越界请求必须经你「允许一次」。" else "Reads & edits inside workspace; deletes pause for approval."),
                Triple(SandboxMode.FULL_ACCESS, if (zh) "完全访问" else "Full access", if (zh) "在用户已授权范围内直接执行全部工作区操作（不可逆删除仍需 Sentinel 确认）。" else "Full execution inside granted scope (deletes still require Sentinel).")
            )
            tierSpecs.forEach { (mode, title, desc) ->
                val sel = curTier == mode
                Surface(
                    onClick = {
                        if (mode == SandboxMode.FULL_ACCESS && curTier != SandboxMode.FULL_ACCESS) confirmFullAccess = true
                        else st.setDruleSandboxMode(mode)
                    },
                    modifier = Modifier.fillMaxWidth().pressDetent(targetScale = 0.98f),
                    shape = RoundedCornerShape(16.dp),
                    color = if (sel) skin.surfaceSolid else skin.glassInset,
                    border = BorderStroke(if (sel) 1.2.dp else 0.7.dp, if (sel) skin.ink else skin.hair)
                ) {
                    Row(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Lu.ShieldCheck, contentDescription = null, tint = if (sel) skin.ink else skin.faint, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Txt(title, style = T.capBold, color = skin.ink)
                            Txt(desc, style = T.nano.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp), color = skin.sub)
                        }
                        if (sel) Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Opt-in notification inbox (moved cleanly out of Compute tab!)
        Txt(if (zh) "通知收件箱（${ds.inboxNotifications.size} 条）" else "Notification inbox (${ds.inboxNotifications.size})", style = T.h2, color = skin.ink)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Txt(if (zh) "允许读取系统通知（默认关闭）" else "Capture notifications (opt-in)", style = T.capBold, color = skin.ink)
                    Txt(if (zh) "自动忽略验证码、私密通知、银行与认证应用；可配包名白名单。" else "Skips OTPs, private/secret notices, banks & authenticators.", style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub)
                }
                Switch(
                    checked = cfg.sourceNotifEnabled,
                    onCheckedChange = { en ->
                        st.updateDruleConfig { it.copy(sourceNotifEnabled = en) }
                    }
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Txt(if (zh) "仅本地整理（禁发通知到云端模型）" else "Local-only digest (never send to cloud)", style = T.microBold, color = skin.ink)
                    Txt(if (zh) "开启后通知汇总与上下文均不发送通知正文给云端 API。" else "Keeps notification bodies strictly on device.", style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub)
                }
                Switch(
                    checked = cfg.localOnlyNoCloudNotif,
                    onCheckedChange = { en -> st.updateDruleConfig { it.copy(localOnlyNoCloudNotif = en) } }
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(onClick = { if (notifGranted) st.pullDruleNotificationsNow(silent = false) else onOpenNotifAccess() }, modifier = Modifier.weight(1f).height(38.dp), shape = RoundedCornerShape(12.dp), color = skin.btn) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "同步通知" else "Sync shade", style = T.microBold, color = skin.on) }
                }
                Surface(onClick = { st.summarizeDruleNotificationsNow() }, modifier = Modifier.weight(1f).height(38.dp), shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "分类汇总" else "Classify", style = T.microBold, color = skin.ink) }
                }
            }
            if (ds.inboxNotifications.isNotEmpty()) {
                ds.inboxNotifications.takeLast(5).reversed().forEach { n ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.glassInset).padding(10.dp)) {
                        Txt("[${n.appLabel}] ${n.title}", style = T.microBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (n.text.isNotBlank()) Txt(n.text, style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Txt(if (zh) "清空收件箱" else "Clear inbox", style = T.nano, color = skin.faint, modifier = Modifier.clickable { confirmClearInbox = true }.padding(4.dp))
            }
        }

        Txt(if (zh) "系统权限体检（默认隐私关闭）" else "OS permissions (live probe)", style = T.h2, color = skin.ink)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AtelierPermRow(if (zh) "通知读取（可选收件箱）" else "Notification listener", notifGranted, if (zh) "已授权" else "OK", if (zh) "去开启" else "Allow", onOpenNotifAccess)
            AtelierPermRow(if (zh) "实况与灵动岛通知" else "Live notifications", health.notifAllowed, if (zh) "已开启" else "OK", if (zh) "去开启" else "Allow") { DruleProactiveScheduler.openNotificationSettings(ctx) }
            AtelierPermRow(if (zh) "日历冲突检测" else "Calendar read", DruleCalendarReader.hasPermission(ctx), if (zh) "已授权" else "OK", if (zh) "去授权" else "Allow") { st.onRequestCalendarPerm?.invoke() }
            AtelierPermRow(if (zh) "电池无限制（防杀后台）" else "Battery unrestricted", health.batteryUnrestricted, if (zh) "无限制" else "OK", if (zh) "去放行" else "Allow") { DruleProactiveScheduler.openBatteryOptimizationSettings(ctx) }
            AtelierPermRow(if (zh) "精确闹钟唤醒" else "Exact alarms", health.exactAlarmAllowed, if (zh) "已允许" else "OK", if (zh) "去开启" else "Allow") { DruleProactiveScheduler.openExactAlarmSettings(ctx) }
            Row(Modifier.fillMaxWidth().clickable { DruleProactiveScheduler.openMiuiAutostartSettings(ctx) }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Txt(if (zh) "系统自启动（ColorOS / MIUI）" else "ROM autostart", style = T.cap, color = skin.ink)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Txt(if (zh) "检查" else "Check", style = T.microBold, color = skin.sub)
                    Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }

    if (confirmFullAccess) {
        FullAccessRiskDialog(onDismiss = { confirmFullAccess = false }, onConfirm = { confirmFullAccess = false; st.setDruleSandboxMode(SandboxMode.FULL_ACCESS) })
    }
    if (confirmClearInbox) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClearInbox = false },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "清空通知收件箱？" else "Clear notification inbox?", style = T.h2, color = skin.ink) },
            text = { Txt(if (zh) "将删除本地已抓取的 ${ds.inboxNotifications.size} 条通知记录。" else "Delete ${ds.inboxNotifications.size} captured local notifications.", style = T.cap, color = skin.sub) },
            confirmButton = { Surface(onClick = { confirmClearInbox = false; st.clearDruleInbox() }, shape = RoundedCornerShape(10.dp), color = skin.bad) { Txt(if (zh) "清空" else "Clear", style = T.microBold, color = if (skin.dark) Color(0xFF14181F) else Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) } },
            dismissButton = { Surface(onClick = { confirmClearInbox = false }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) } }
        )
    }
}

@Composable
private fun AtelierComputeTab(
    st: AppState,
    zh: Boolean,
    notifGranted: Boolean,
    onOpenNotifAccess: () -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val dcfg = ds.config
    val groupCount = st.sessions.count { it.mode == "group" && !it.archived }
    val chatCount = st.sessions.count { it.mode != "group" && !it.archived }
    val (activeBackend, activeProv, activeModel) = st.resolveDruleBackendTargetTriple()
    val modelChoices = remember(activeBackend, st.backendStates, st.byokProviders) {
        if (activeBackend.isBlank()) emptyList() else st.availableModelsForBackend(activeBackend)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Dedicated Drule model switcher (strictly housed inside Atelier -> Compute per user preference!)
        Txt(if (zh) "${dcfg.assistantName} 专属模型" else "${dcfg.assistantName} model", style = T.h2, color = skin.ink)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Txt(
                value = if (zh) "独立绑定 ${dcfg.assistantName} 与定时例程使用的后端和模型，不会修改单聊全局默认。" else "Dedicated backend & model for ${dcfg.assistantName} and routines (never changes chat defaults).",
                style = T.nano.copy(fontWeight = FontWeight.Normal),
                color = skin.sub
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("drawork", "codex", "dsh", "agy").forEach { bid ->
                    val sel = activeBackend == bid
                    Surface(
                        onClick = {
                            val opts = st.availableModelsForBackend(bid)
                            val first = opts.firstOrNull()?.first.orEmpty()
                            st.setDruleAssistantModel(bid, "", first)
                        },
                        shape = RoundedCornerShape(99.dp),
                        color = if (sel) skin.btn else skin.glassInset
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            GroupMemberLogo(bid, size = 13.dp)
                            Txt(GroupMemberSlot(bid).shortTag(), style = T.nano.copy(fontWeight = FontWeight.SemiBold), color = if (sel) skin.on else skin.sub, maxLines = 1)
                        }
                    }
                }
            }
            if (modelChoices.isEmpty()) {
                Txt(
                    value = if (zh) "当前后端尚未配置 Key 或未登录，请前往「设置」连接后在此选择。" else "No models available on this backend yet. Connect in Settings first.",
                    style = T.nano,
                    color = skin.faint
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    modelChoices.take(12).forEach { (wireVal, label) ->
                        val (optProv, optModel) = if (wireVal.contains("::")) wireVal.substringBefore("::") to wireVal.substringAfter("::") else "" to wireVal
                        val sel = (optModel == activeModel) && (activeBackend != "drawork" || optProv.isBlank() || optProv == activeProv)
                        Surface(
                            onClick = { st.setDruleAssistantModel(activeBackend, optProv, optModel) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (sel) skin.activeRow else skin.glassInset,
                            border = BorderStroke(if (sel) 1.dp else 0.5.dp, if (sel) skin.ink else skin.hair),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Txt(label, style = T.microBold, color = if (sel) skin.ink else skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (sel) Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(if (zh) "额度与配额窗口" else "Quota windows", style = T.h2, color = skin.ink)
            Row(
                modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(skin.glassInset).clickable { st.refreshAllBackendQuotas(manual = true) }.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (st.quotaRefreshing) DraSpinRing(size = 11.dp, color = skin.ink, strokeWidth = 1.6.dp)
                else Icon(Lu.RefreshCw, contentDescription = null, tint = skin.sub, modifier = Modifier.size(11.dp))
                Txt(if (st.quotaRefreshing) (if (zh) "探测中" else "Probing") else (if (zh) "刷新" else "Refresh"), style = T.nano, color = skin.sub)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            listOf("codex", "agy", "dsh", "drawork").forEach { bid ->
                val oid = OfficialBackendId.fromWireId(bid)
                val bs = if (bid == "drawork") null else st.backendStates[oid]
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        GroupMemberLogo(bid, size = 20.dp)
                        Txt(GroupMemberSlot(bid).displayName(zh), style = T.capBold, color = skin.ink, modifier = Modifier.weight(1f))
                        if (bs != null) {
                            Txt(if (bs.signedIn) (if (zh) "已连接" else "Signed in") else (if (zh) "未登录" else "Signed out"), style = T.nano, color = if (bs.signedIn) skin.ink else skin.faint)
                        }
                    }
                    QuotaWindowsStrip(state = bs, fallbackLabel = st.backendQuotaLabel(bid, zh), zh = zh)
                }
            }
        }

        val ghCtx = LocalContext.current
        val ghScope = rememberCoroutineScope()
        var ghDefaultRepo by remember { mutableStateOf(GitHubConnectorEngine.defaultRepo(ghCtx)) }
        var ghPatInput by remember { mutableStateOf("") }
        var ghHasPat by remember { mutableStateOf(GitHubConnectorEngine.hasToken(ghCtx)) }
        var ghPatHint by remember { mutableStateOf(GitHubConnectorEngine.maskedTokenHint(ghCtx)) }
        var ghTesting by remember { mutableStateOf(false) }
        var ghStatus by remember { mutableStateOf("") }
        var ghStatusOk by remember { mutableStateOf(true) }

        Txt(if (zh) "GitHub 连接器（${dcfg.assistantName} & 盯防）" else "GitHub connector (${dcfg.assistantName} & Watchers)", style = T.h2, color = skin.ink)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Txt(
                value = if (zh) "公开仓库免配置可直接查 Star / Issue / PR / Release / Actions。可选填 PAT（KeyStore 加密）解锁私有仓库、代码搜索、未读通知与 5,000 次/小时额度。" else "Public repos work zero-config (stars, issues, PRs, releases, CI). Optional encrypted PAT unlocks private repos, code search, notifications & 5,000 req/hr.",
                style = T.nano.copy(fontWeight = FontWeight.Normal),
                color = skin.sub
            )
            OutlinedTextField(
                value = ghDefaultRepo,
                onValueChange = { ghDefaultRepo = it },
                singleLine = true,
                label = { Txt(if (zh) "默认仓库（如 owner/repo）" else "Default repo (owner/repo)", style = T.nano, color = skin.sub) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = ghPatInput,
                onValueChange = { ghPatInput = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = {
                    Txt(
                        value = if (ghHasPat) (if (zh) "更新 PAT（已存：$ghPatHint）" else "Replace PAT (saved: $ghPatHint)") else (if (zh) "可选 GitHub PAT（ghp_...）" else "Optional GitHub PAT (ghp_...)"),
                        style = T.nano,
                        color = skin.sub
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = {
                        GitHubConnectorEngine.saveDefaultRepo(ghCtx, ghDefaultRepo)
                        if (ghPatInput.isNotBlank()) {
                            val ok = GitHubConnectorEngine.saveToken(ghCtx, ghPatInput)
                            if (!ok) {
                                ghStatusOk = false
                                ghStatus = if (zh) "KeyStore 加密失败，未保存 Token" else "KeyStore encryption failed"
                                return@Surface
                            }
                            ghPatInput = ""
                        }
                        ghHasPat = GitHubConnectorEngine.hasToken(ghCtx)
                        ghPatHint = GitHubConnectorEngine.maskedTokenHint(ghCtx)
                        ghStatusOk = true
                        ghStatus = if (zh) "已加密保存" else "Saved securely"
                    },
                    modifier = Modifier.weight(1f).height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on) }
                }
                Surface(
                    onClick = {
                        if (ghTesting) return@Surface
                        ghTesting = true
                        ghScope.launch {
                            val (ok, msg) = withContext(Dispatchers.IO) { GitHubConnectorEngine.testConnection(ghCtx) }
                            ghTesting = false
                            ghStatusOk = ok
                            ghStatus = msg
                        }
                    },
                    modifier = Modifier.weight(1f).height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = skin.glassInset
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Txt(if (ghTesting) (if (zh) "探测中…" else "Testing…") else (if (zh) "测试连接" else "Test"), style = T.microBold, color = skin.ink)
                    }
                }
                if (ghHasPat) {
                    Surface(
                        onClick = {
                            GitHubConnectorEngine.clearToken(ghCtx)
                            ghHasPat = false
                            ghPatHint = ""
                            ghStatusOk = true
                            ghStatus = if (zh) "已清除 PAT" else "PAT cleared"
                        },
                        modifier = Modifier.height(34.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = skin.bad.copy(0.10f)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Txt(if (zh) "清除" else "Clear", style = T.microBold, color = skin.bad)
                        }
                    }
                }
            }
            if (ghStatus.isNotBlank()) {
                Txt(ghStatus, style = T.nano, color = if (ghStatusOk) skin.sub else skin.bad)
            }
        }

        DruleCustomConnectorsCard(st = st, zh = zh)

        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(if (zh) "普通会话 / 群聊" else "Chats / Groups", style = T.cap, color = skin.ink)
                Txt("$chatCount / $groupCount", style = T.microBold.copy(fontFeatureSettings = "tnum"), color = skin.sub)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(if (zh) "当前工作区" else "Workspace", style = T.cap, color = skin.ink)
                Txt(st.activeWorkspace.name, style = T.microBold, color = skin.sub)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun AtelierRhythmTab(
    st: AppState,
    zh: Boolean,
    onAddRoutine: () -> Unit,
    onAddWatcher: () -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val cfg = ds.config

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt(if (zh) "主动节律（无次数限制）" else "Proactive rhythm (unlimited)", style = T.h2, color = skin.ink)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(if (zh) "早报时间" else "Morning brief", style = T.microBold, color = skin.sub)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(7 to 0, 8 to 30, 9 to 30, 11 to 0).forEach { (h, m) ->
                    val on = cfg.morningBriefHour == h && cfg.morningBriefMinute == m
                    Surface(onClick = { st.setDruleSchedule(morningHour = h, morningMinute = m) }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                        Txt(DruleSchedulePlanner.formatHm(h, m), style = T.nano.copy(fontFeatureSettings = "tnum"), color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }
            }
            Txt(if (zh) "每日通知整理" else "Daily digest", style = T.microBold, color = skin.sub)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(12 to 0, 18 to 0, 21 to 0, 22 to 30).forEach { (h, m) ->
                    val on = cfg.notifSummaryHour == h && cfg.notifSummaryMinute == m
                    Surface(onClick = { st.setDruleSchedule(notifSummaryHour = h, notifSummaryMinute = m) }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                        Txt(DruleSchedulePlanner.formatHm(h, m), style = T.nano.copy(fontFeatureSettings = "tnum"), color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(onClick = { st.runDrulePatrolNow(forceBrief = true) }, modifier = Modifier.weight(1f).height(36.dp), shape = RoundedCornerShape(11.dp), color = skin.btn) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "发送简报" else "Send brief", style = T.microBold, color = skin.on) }
                }
                Surface(onClick = { st.runDrulePatrolNow(forceBrief = false) }, modifier = Modifier.weight(1f).height(36.dp), shape = RoundedCornerShape(11.dp), color = skin.glassInset) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "立即巡检" else "Patrol", style = T.microBold, color = skin.ink) }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Txt(if (zh) "静音时段（免打扰）" else "Quiet hours", style = T.microBold, color = skin.ink)
                    Txt(if (zh) "时段内仍记手账，不弹系统主动通知（默认 23:00–07:00）" else "Logs quietly without OS alerts (default 23:00–07:00)", style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub)
                }
                Switch(checked = cfg.quietHoursEnabled, onCheckedChange = { on -> st.updateDruleConfig { it.copy(quietHoursEnabled = on) } })
            }
            if (cfg.quietHoursEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(22 to 7, 23 to 7, 23 to 8, 0 to 8).forEach { (sh, eh) ->
                        val on = cfg.quietStartHour == sh && cfg.quietEndHour == eh
                        Surface(onClick = { st.updateDruleConfig { it.copy(quietStartHour = sh, quietEndHour = eh) } }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                            Txt("%02d–%02d".format(sh, eh), style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Txt(if (zh) "每日主动通知上限（今日 ${cfg.proactiveNotifsSentToday}/${if (cfg.maxProactiveNotifsPerDay > 0) cfg.maxProactiveNotifsPerDay else "∞"}）" else "Daily proactive cap (${cfg.proactiveNotifsSentToday}/${if (cfg.maxProactiveNotifsPerDay > 0) cfg.maxProactiveNotifsPerDay else "∞"})", style = T.microBold, color = skin.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        listOf(6, 12, 24, 0).forEach { cap ->
                            val on = cfg.maxProactiveNotifsPerDay == cap
                            Surface(onClick = { st.updateDruleConfig { it.copy(maxProactiveNotifsPerDay = cap) } }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                                Txt(if (cap == 0) (if (zh) "不限" else "∞") else "$cap", style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Txt(if (zh) "盯防变动时调用模型摘要" else "LLM summary on watcher diff", style = T.microBold, color = skin.ink)
                    Txt(if (zh) "默认关闭（0 Token 本地 diff）；开启后脱敏摘要" else "Off by default (local diff); redacts text before summary", style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub)
                }
                Switch(checked = cfg.watcherLlmSummaryEnabled, onCheckedChange = { on -> st.updateDruleConfig { it.copy(watcherLlmSummaryEnabled = on) } })
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(if (zh) "自定义任务（${ds.routines.size}）" else "Routines (${ds.routines.size})", style = T.h2, color = skin.ink)
            Surface(onClick = onAddRoutine, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Lu.Plus, contentDescription = null, tint = skin.on, modifier = Modifier.size(12.dp))
                    Txt(if (zh) "新建" else "New", style = T.nano, color = skin.on)
                }
            }
        }
        if (ds.routines.isEmpty()) {
            Txt(if (zh) "直接在聊天里说「每天 23:00 查项目状态」，或点右上新建。" else "Just ask in chat or tap New.", style = T.micro, color = skin.sub)
        } else {
            ds.routines.forEach { rt ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(16.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(rt.title, style = T.capBold, color = skin.ink)
                            Txt(
                                value = if (rt.intervalMinutes > 0) {
                                    if (zh) "每 ${rt.intervalMinutes} 分钟 · ${rt.prompt.take(40)}" else "Every ${rt.intervalMinutes}m · ${rt.prompt.take(40)}"
                                } else {
                                    "${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}${if (rt.oneShot) (if (zh) " 仅一次" else " once") else ""} · ${rt.prompt.take(40)}"
                                },
                                style = T.nano.copy(fontWeight = FontWeight.Normal),
                                color = skin.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(checked = rt.enabled, onCheckedChange = { st.toggleDruleRoutine(rt.id, it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(onClick = { st.runDruleRoutineNow(rt.id) }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                            Txt(if (zh) "立即运行" else "Run", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                        }
                        Surface(onClick = { st.deleteDruleRoutine(rt.id) }, shape = RoundedCornerShape(99.dp), color = skin.bad.copy(0.10f)) {
                            Txt(if (zh) "删除" else "Delete", style = T.nano, color = skin.bad, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(if (zh) "GitHub、网页与价格盯防（${ds.watchers.size}）" else "GitHub, Web & Price Watchers (${ds.watchers.size})", style = T.h2, color = skin.ink)
            Surface(onClick = onAddWatcher, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Lu.Plus, contentDescription = null, tint = skin.ink, modifier = Modifier.size(12.dp))
                    Txt(if (zh) "添加盯防" else "Add", style = T.nano, color = skin.ink)
                }
            }
        }
        if (ds.watchers.isEmpty()) {
            Txt(if (zh) "添加网页/RSS/价格监控，内容无变化时 0 Token 静默跳过。" else "Add web/RSS/price rules (0 tokens when unchanged).", style = T.micro, color = skin.sub)
        } else {
            ds.watchers.forEach { w ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(16.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(w.title, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Txt("${w.kind} · ${w.url.take(48)}", style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (w.lastSummary.isNotBlank()) Txt(w.lastSummary, style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(checked = w.enabled, onCheckedChange = { st.toggleDruleWatcher(w.id, it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(onClick = { st.runDruleWatcherPrecheck(w.id) }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                            Txt(if (zh) "立即检查" else "Check now", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                        }
                        Surface(onClick = { st.deleteDruleWatcher(w.id) }, shape = RoundedCornerShape(99.dp), color = skin.bad.copy(0.10f)) {
                            Txt(if (zh) "删除" else "Delete", style = T.nano, color = skin.bad, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun AtelierMemoryTab(
    st: AppState,
    zh: Boolean,
    onPickAvatar: () -> Unit,
    onAddMemory: () -> Unit,
    onImportMemory: () -> Unit,
    onClose: () -> Unit
) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val cfg = ds.config
    var nameDraft by remember(cfg.assistantName) { mutableStateOf(cfg.assistantName) }
    var callDraft by remember(cfg.userCallName) { mutableStateOf(cfg.userCallName) }
    var personaDraft by remember(cfg.customPersona) { mutableStateOf(cfg.customPersona) }
    var confirmPurgeMemories by remember { mutableStateOf(false) }
    var pendingDeleteMemId by remember { mutableStateOf<String?>(null) }
    var editingMemory by remember { mutableStateOf<DruleMemoryItem?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt(if (zh) "身份与性格" else "Identity & persona", style = T.h2, color = skin.ink)
        WarmInput(value = nameDraft, onValueChange = { nameDraft = it }, placeholder = if (zh) "助理名字" else "Assistant name")
        WarmInput(value = callDraft, onValueChange = { callDraft = it }, placeholder = if (zh) "希望怎么称呼你" else "How to call you")
        WarmInput(value = personaDraft, onValueChange = { personaDraft = it }, placeholder = if (zh) "自定义人设/规则（完全听你的）" else "Custom persona instructions", singleLine = false)
        DraGlidingSegmentedBar(
            options = listOf("calm" to (if (zh) "克制沉稳" else "Calm"), "crisp" to (if (zh) "干练直接" else "Crisp"), "warm" to (if (zh) "温暖贴心" else "Warm")),
            selectedKey = cfg.toneStyle,
            onSelect = { st.updateDruleIdentity(toneStyle = it) }
        )
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.glassInset)
                .clickable { st.updateDruleConfig { it.copy(live3dEnabled = !it.live3dEnabled) } }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Txt(if (zh) "首页实时 3D 角色" else "Live 3D hero on home", style = T.microBold, color = skin.ink)
                Txt(if (zh) "默认使用高清静帧 WebP（更省电），点角色可随时进 3D 舞台" else "Uses crisp static WebP by default; tap avatar anytime for 3D stage", style = T.nano, color = skin.sub)
            }
            Switch(checked = cfg.live3dEnabled, onCheckedChange = { on -> st.updateDruleConfig { it.copy(live3dEnabled = on) } })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { st.showDruleAvatarStudio = true }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.glassInset) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "形象工坊" else "Avatar studio", style = T.microBold, color = skin.ink) }
            }
            Surface(onClick = {
                val clean = nameDraft.trim()
                if (clean.isBlank()) {
                    st.showToast(if (zh) "助理名字不能为空" else "Assistant name cannot be empty")
                } else {
                    st.updateDruleIdentity(assistantName = clean, userCallName = callDraft, customPersona = personaDraft)
                    val savedName = st.app.drule.snapshot().config.assistantName
                    st.showToast(
                        if (savedName == clean) (if (zh) "已保存身份：$savedName" else "Saved: $savedName")
                        else (if (zh) "保存失败，当前仍为：$savedName" else "Save failed (still $savedName)")
                    )
                }
            }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(12.dp), color = skin.btn) {
                Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存设定" else "Save", style = T.microBold, color = skin.on) }
            }
        }

        Txt(if (zh) "启动首屏" else "Launch home", style = T.microBold, color = skin.sub)
        DraGlidingSegmentedBar(options = listOf("chat" to (if (zh) "普通对话" else "Chat"), "drule" to cfg.assistantName), selectedKey = cfg.launchHome, onSelect = { st.setLaunchHome(it) })

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(if (zh) "记忆库（${ds.memories.size} 条）" else "Memories (${ds.memories.size})", style = T.h2, color = skin.ink)
            Txt(if (zh) "重看引导" else "Replay intro", style = T.nano, color = skin.sub, modifier = Modifier.clickable { st.resetDruleOnboarding(); onClose() }.padding(6.dp))
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.glassInset)
                .clickable { st.updateDruleConfig { it.copy(memoryDraftReviewEnabled = !it.memoryDraftReviewEnabled) } }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Txt(if (zh) "AI 写入记忆前先审核草稿" else "Review AI memory drafts", style = T.microBold, color = skin.ink)
                Txt(if (zh) "遇到相似记忆冲突时自动进入待审核队列" else "Conflicts always queue for review before overwriting", style = T.nano, color = skin.sub)
            }
            Switch(checked = cfg.memoryDraftReviewEnabled, onCheckedChange = { on -> st.updateDruleConfig { it.copy(memoryDraftReviewEnabled = on) } })
        }
        if (ds.memoryDrafts.isNotEmpty()) {
            Txt(if (zh) "待审核草稿（${ds.memoryDrafts.size}）" else "Pending drafts (${ds.memoryDrafts.size})", style = T.microBold, color = skin.warn)
            ds.memoryDrafts.forEach { d ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.surfaceSolid).border(0.9.dp, skin.warn.copy(0.45f), RoundedCornerShape(13.dp)).padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(d.title, style = T.microBold, color = skin.ink)
                    Txt(d.detail, style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (d.conflictTitle.isNotBlank()) {
                        Txt(if (zh) "⚠ 与已有记忆「${d.conflictTitle}」相似" else "⚠ Similar to '${d.conflictTitle}'", style = T.nano, color = skin.warn)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Surface(onClick = { st.confirmDruleMemoryDraft(d.id, overwriteConflict = false) }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                            Txt(if (zh) "新增保留" else "Add", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                        if (d.conflictId.isNotBlank()) {
                            Surface(onClick = { st.confirmDruleMemoryDraft(d.id, overwriteConflict = true) }, shape = RoundedCornerShape(99.dp), color = skin.glassInset) {
                                Txt(if (zh) "覆盖旧记忆" else "Overwrite", style = T.nano, color = skin.ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                            }
                        }
                        Surface(onClick = { st.dismissDruleMemoryDraft(d.id) }, shape = RoundedCornerShape(99.dp), color = skin.bad.copy(0.10f)) {
                            Txt(if (zh) "忽略" else "Dismiss", style = T.nano, color = skin.bad, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Surface(onClick = onAddMemory, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(11.dp), color = skin.btn) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "新增" else "Add", style = T.nano, color = skin.on) } }
            Surface(onClick = onImportMemory, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(11.dp), color = skin.glassInset) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "导入" else "Import", style = T.nano, color = skin.ink) } }
            Surface(onClick = { showExportDialog = true }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(11.dp), color = skin.glassInset) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "导出" else "Export", style = T.nano, color = skin.ink) } }
            Surface(onClick = { if (ds.memories.isNotEmpty()) confirmPurgeMemories = true }, modifier = Modifier.weight(1f).height(40.dp), shape = RoundedCornerShape(11.dp), color = skin.bad.copy(0.10f)) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "清空" else "Purge", style = T.nano, color = skin.bad) } }
        }
        ds.memories.forEach { m ->
            val kindLabel = when (m.kind) {
                "goal" -> if (zh) "目标" else "Goal"
                "preference" -> if (zh) "偏好" else "Pref"
                "profile" -> if (zh) "画像" else "Profile"
                "relationship" -> if (zh) "关系" else "Rel"
                "routine" -> if (zh) "习惯" else "Routine"
                else -> if (zh) "事实" else "Fact"
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.surfaceSolid).border(0.65.dp, if (m.pinned) skin.ink.copy(0.4f) else skin.hair, RoundedCornerShape(13.dp)).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("${if (m.pinned) "📌 " else ""}[$kindLabel] ${m.title}", style = T.microBold, color = skin.ink)
                    Txt(m.detail, style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (m.tags.isNotEmpty() || m.source != "manual") {
                        Txt(
                            value = buildString {
                                append(m.source)
                                if (m.tags.isNotEmpty()) append(" · #").append(m.tags.take(3).joinToString(" #"))
                            },
                            style = T.nano.copy(fontWeight = FontWeight.Normal),
                            color = skin.faint
                        )
                    }
                }
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { editingMemory = m },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Lu.Pencil, contentDescription = if (zh) "编辑记忆" else "Edit memory", tint = skin.sub, modifier = Modifier.size(15.dp))
                }
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { pendingDeleteMemId = m.id },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Lu.Trash2, contentDescription = if (zh) "删除记忆" else "Delete memory", tint = skin.faint, modifier = Modifier.size(15.dp))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }

    editingMemory?.let { em ->
        DruleEditMemoryDialog(st = st, mem = em, zh = zh, onDismiss = { editingMemory = null })
    }
    if (showExportDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "选择导出范围" else "Export scope", style = T.h2, color = skin.ink) },
            text = { Txt(if (zh) "所有默认导出均自动脱敏密钥、验证码与通知正文。" else "Default exports redact secrets, OTPs, and notification bodies.", style = T.cap, color = skin.sub) },
            confirmButton = {
                Surface(onClick = { showExportDialog = false; st.exportDruleMemoriesOnlyToClipboard(redactSensitive = true) }, shape = RoundedCornerShape(10.dp), color = skin.btn) {
                    Txt(if (zh) "仅记忆（脱敏）" else "Memories only", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            },
            dismissButton = {
                Surface(onClick = { showExportDialog = false; st.exportDruleFullBackupToClipboard() }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                    Txt(if (zh) "完整备份（脱敏）" else "Full backup", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        )
    }

    if (confirmPurgeMemories) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmPurgeMemories = false },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "清空全部本地记忆？" else "Purge all local memories?", style = T.h2, color = skin.ink) },
            text = { Txt(if (zh) "将删除 ${ds.memories.size} 条本地记忆且不可恢复。" else "Delete ${ds.memories.size} memories permanently.", style = T.cap, color = skin.sub) },
            confirmButton = { Surface(onClick = { confirmPurgeMemories = false; st.clearAllDruleMemories() }, shape = RoundedCornerShape(10.dp), color = skin.bad) { Txt(if (zh) "确认清空" else "Purge", style = T.microBold, color = if (skin.dark) Color(0xFF14181F) else Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) } },
            dismissButton = { Surface(onClick = { confirmPurgeMemories = false }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) } }
        )
    }
    pendingDeleteMemId?.let { delId ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDeleteMemId = null },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "删除这条记忆？" else "Delete memory?", style = T.h2, color = skin.ink) },
            confirmButton = { Surface(onClick = { pendingDeleteMemId = null; st.deleteDruleMemory(delId) }, shape = RoundedCornerShape(10.dp), color = skin.bad) { Txt(if (zh) "删除" else "Delete", style = T.microBold, color = if (skin.dark) Color(0xFF14181F) else Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) } },
            dismissButton = { Surface(onClick = { pendingDeleteMemId = null }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) } }
        )
    }
}

@Composable
private fun AtelierPermRow(label: String, ok: Boolean, okText: String, fixText: String, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Txt(label, style = T.cap, color = skin.ink, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(if (ok) okText else fixText, style = T.microBold, color = if (ok) skin.sub else skin.warn)
            Icon(if (ok) Lu.Check else Lu.ChevronRight, contentDescription = null, tint = if (ok) skin.sub else skin.warn, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun DruleAddRoutineSheet(st: AppState, zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var hour by remember { mutableStateOf("23") }
    var min by remember { mutableStateOf("0") }
    Box(Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }, contentAlignment = Alignment.BottomCenter) {
        Surface(modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = skin.sheetBg) {
            Column(Modifier.padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(if (zh) "新建定时例程" else "New routine", style = T.h2, color = skin.ink)
                WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "标题（如：检查项目状态）" else "Title")
                WarmInput(value = prompt, onValueChange = { prompt = it }, placeholder = if (zh) "到点执行的指令" else "Prompt", singleLine = false)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { WarmInput(value = hour, onValueChange = { hour = it.filter(Char::isDigit).take(2) }, placeholder = if (zh) "时 (0-23)" else "Hour") }
                    Box(Modifier.weight(1f)) { WarmInput(value = min, onValueChange = { min = it.filter(Char::isDigit).take(2) }, placeholder = if (zh) "分 (0-59)" else "Min") }
                }
                Surface(onClick = {
                    if (title.isNotBlank()) {
                        st.addDruleRoutine(title, prompt.ifBlank { title }, hour.toIntOrNull() ?: 9, min.toIntOrNull() ?: 0)
                        onDismiss()
                    }
                }, modifier = Modifier.fillMaxWidth().height(42.dp), shape = RoundedCornerShape(14.dp), color = skin.btn) {
                    Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存例程" else "Save routine", style = T.capBold, color = skin.on) }
                }
            }
        }
    }
}

@Composable
private fun DruleAvatarStudioSheet(
    st: AppState,
    zh: Boolean,
    onPickRefPhoto: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val cfg = st.druleState.config
    var prompt by remember { mutableStateOf("") }
    val hasCustom = cfg.customMascotDir.isNotBlank() || cfg.avatarPath.isNotBlank()

    Box(
        Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            onDismiss()
        },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = skin.sheetBg,
            shadowElevation = 24.dp
        ) {
            Column(Modifier.padding(18.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(if (zh) "3D 形象工坊" else "3D Avatar Studio", style = T.h2, color = skin.ink)
                    if (hasCustom) {
                        Txt(
                            value = if (zh) "切回小灯灵" else "Use Lantern-Bot",
                            style = T.microBold,
                            color = skin.sub,
                            modifier = Modifier.clickable { st.resetOfficialLanternBot(); onDismiss() }.padding(4.dp)
                        )
                    }
                }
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
                            value = if (zh) "支持一句话让 AI 生成专属 3D 四态形象，或上传参考图让 AI 二创（未填生图 Key 时自动应用 3D 动态瓷框头像）。"
                            else "Generate a custom 3D 4-pose companion with AI, or upload a photo to remix.",
                            style = T.nano.copy(fontWeight = FontWeight.Normal),
                            color = skin.sub
                        )
                    }
                }
                WarmInput(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = if (zh) "描述想要的 3D 形象（如：戴墨镜的瓷白小柴犬、银色宇航小猫…）" else "Describe your 3D companion…",
                    singleLine = false
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = onPickRefPhoto,
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = RoundedCornerShape(13.dp),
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
                            if (!st.druleAvatarGenerating) {
                                st.generateCustomDruleMascot(prompt, st.druleMascotRefUri)
                            }
                        },
                        modifier = Modifier.weight(1.3f).height(40.dp),
                        shape = RoundedCornerShape(13.dp),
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
            }
        }
    }
}
