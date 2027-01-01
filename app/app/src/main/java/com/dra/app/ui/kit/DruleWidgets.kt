package com.dra.app.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.R
import com.dra.app.harness.DruleCard
import com.dra.app.harness.DruleChoiceOption
import com.dra.app.harness.GroupMemberSlot
import com.dra.app.harness.GroupWarmState
import com.dra.app.harness.OfficialBackendId
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T

/** Subtle 4-bar monochrome living wave presence (Pi-inspired restraint, zero neon). */
@Composable
fun DruleBreathingWave(
    modifier: Modifier = Modifier,
    barColor: Color = LocalSkin.current.ink,
    height: Dp = 14.dp,
    calm: Boolean = false
) {
    val inf = rememberInfiniteTransition(label = "drule_wave")
    val baseDur = if (calm) 2600 else 1900
    val p1 by inf.animateFloat(0.42f, 1.0f, infiniteRepeatable(tween(baseDur, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w1")
    val p2 by inf.animateFloat(0.95f, 0.40f, infiniteRepeatable(tween(baseDur, delayMillis = 180, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w2")
    val p3 by inf.animateFloat(0.48f, 0.96f, infiniteRepeatable(tween(baseDur, delayMillis = 360, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w3")
    val p4 by inf.animateFloat(0.90f, 0.45f, infiniteRepeatable(tween(baseDur, delayMillis = 540, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w4")
    val heights = listOf(0.45f * p1 + 0.15f, 0.85f * p2, 0.62f * p3, 0.95f * p4)

    Row(
        modifier = modifier.height(height),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp)
    ) {
        heights.forEach { frac ->
            Box(
                modifier = Modifier
                    .width(2.4.dp)
                    .height(height * frac.coerceIn(0.28f, 1f))
                    .clip(RoundedCornerShape(99.dp))
                    .background(barColor.copy(alpha = if (calm) 0.58f else 0.92f))
            )
        }
    }
}

/** Pulsing monochrome watcher dot used in Drule's 0-Token patrol strip. */
@Composable
fun DrulePulseDot(modifier: Modifier = Modifier) {
    val ink = LocalSkin.current.ink
    val inf = rememberInfiniteTransition(label = "drule_pulse")
    val prog by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse_ring"
    )
    Box(modifier = modifier.size(16.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.22f + (size.minDimension * 0.30f * prog)
            drawCircle(
                color = ink.copy(alpha = (1f - prog) * 0.55f),
                radius = r,
                style = Stroke(width = 1.4.dp.toPx())
            )
            drawCircle(color = ink, radius = size.minDimension * 0.19f)
        }
    }
}

/** Real brand logo resolver supporting Drawork / Drule / Codex / DSH / Antigravity. */
@Composable
fun GroupMemberLogo(
    backendId: String,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val oid = when (backendId) {
        "codex" -> OfficialBackendId.CODEX
        "dsh" -> OfficialBackendId.DSH
        "agy" -> OfficialBackendId.ANTIGRAVITY
        else -> OfficialBackendId.DRAWORK
    }
    BackendBrandLogo(id = oid, size = size, modifier = modifier)
}

/** Overlapping member brand stack with wake ripple ring & sleeping opacity. */
@Composable
fun GroupAvatarStack(
    members: List<GroupMemberSlot>,
    wakingBackendId: String = "",
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val inf = rememberInfiniteTransition(label = "wake_ring")
    val ringProg by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "ring_p")
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        members.take(4).forEachIndexed { idx, m ->
            val sleeping = m.warmState == GroupWarmState.SLEEPING || m.warmState == GroupWarmState.NOT_SIGNED_IN
            val waking = m.backendId == wakingBackendId || m.warmState == GroupWarmState.WARMING
            val scale by animateFloatAsState(if (sleeping) 0.90f else 1f, spring(dampingRatio = 0.72f), label = "av_sc")
            Box(
                modifier = Modifier
                    .offset(x = (-4 * idx).dp)
                    .size(size + 4.dp),
                contentAlignment = Alignment.Center
            ) {
                if (waking) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(
                            color = skin.ink.copy(alpha = (1f - ringProg) * 0.65f),
                            radius = (size.toPx() * 0.52f) + (ringProg * 5.dp.toPx()),
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(size)
                        .scale(scale)
                        .alpha(if (sleeping) 0.45f else 1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(skin.surfaceSolid)
                        .border(1.4.dp, skin.paper, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    GroupMemberLogo(backendId = m.backendId, size = size - 2.dp)
                }
            }
        }
    }
}

/** Focal Intelligent-UI Sparkline Card (1:1 match to v3 Studio Phone 2). */
@Composable
fun DruleSparklineCard(
    card: DruleCard.SparklineCard,
    onPrimary: () -> Unit,
    onSecondary: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val amber = if (skin.dark) Color(0xFFF59E0B) else Color(0xFFC2590A)
    val amberSoft = if (skin.dark) Color(0x26F59E0B) else Color(0x18C2590A)
    val shape = RoundedCornerShape(24.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))

    var drawStarted by remember(card.id) { mutableStateOf(false) }
    LaunchedEffect(card.id) { drawStarted = true }
    val drawFrac by animateFloatAsState(
        targetValue = if (drawStarted) 1f else 0f,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "spark_draw"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 8.dp else 6.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.95.dp, rim)
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f)) {
                    if (card.kicker.isNotBlank()) {
                        Txt(card.kicker, style = T.micro, color = skin.sub)
                        Spacer(Modifier.height(3.dp))
                    }
                    Txt(
                        value = card.title,
                        style = T.title.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                        color = skin.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Txt(
                        value = card.currentValue,
                        style = T.title.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
                        color = skin.ink
                    )
                    if (card.deltaLabel.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(amberSoft)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Txt(card.deltaLabel, style = T.nano.copy(fontSize = 10.8.sp, fontFeatureSettings = "tnum"), color = amber)
                        }
                    }
                }
            }

            // Smooth monochrome sparkline with area fill
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(skin.glassInset)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                val pts = remember(card.points) { if (card.points.size >= 2) card.points else listOf(1f, 1f) }
                val lineColor = skin.ink
                val faintColor = skin.faint
                Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    val minV = pts.minOrNull() ?: 0f
                    val maxV = pts.maxOrNull() ?: 1f
                    val span = (maxV - minV).takeIf { it > 0.0001f } ?: 1f
                    val padX = 6.dp.toPx()
                    val padY = 8.dp.toPx()
                    val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val usableH = (size.height - padY * 2f).coerceAtLeast(1f)
                    val coords = pts.mapIndexed { i, v ->
                        val x = padX + usableW * (i.toFloat() / (pts.size - 1).toFloat())
                        val norm = (v - minV) / span
                        val y = padY + usableH * (1f - norm)
                        Offset(x, y)
                    }
                    val maxDrawX = padX + usableW * drawFrac
                    val visible = coords.filter { it.x <= maxDrawX + 1f }.ifEmpty { listOf(coords.first()) }
                    val linePath = Path().apply {
                        moveTo(visible.first().x, visible.first().y)
                        for (i in 1 until visible.size) lineTo(visible[i].x, visible[i].y)
                    }
                    val areaPath = Path().apply {
                        addPath(linePath)
                        lineTo(visible.last().x, size.height)
                        lineTo(visible.first().x, size.height)
                        close()
                    }
                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = if (skin.dark) 0.14f else 0.09f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    val peakIdx = pts.indexOfFirst { it == maxV }
                    if (peakIdx in coords.indices && coords[peakIdx].x <= maxDrawX) {
                        drawCircle(faintColor, radius = 2.6.dp.toPx(), center = coords[peakIdx])
                    }
                    drawCircle(lineColor, radius = 4.dp.toPx(), center = visible.last())
                }
                if (card.leftCaption.isNotBlank() || card.rightCaption.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Txt(card.leftCaption, style = T.nano.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = skin.faint)
                        Txt(card.rightCaption, style = T.nano.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = skin.faint)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onPrimary,
                    modifier = Modifier.weight(1f).height(38.dp).pressDetent(targetScale = 0.95f),
                    shape = RoundedCornerShape(13.dp),
                    color = skin.btn
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Txt(card.primaryLabel, style = T.capBold, color = skin.on, maxLines = 1)
                    }
                }
                if (onSecondary != null && card.secondaryLabel.isNotBlank()) {
                    Surface(
                        onClick = onSecondary,
                        modifier = Modifier.weight(1f).height(38.dp).pressDetent(targetScale = 0.95f),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.glassInset
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(card.secondaryLabel, style = T.capBold.copy(fontWeight = FontWeight.SemiBold), color = skin.ink, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** Calendar conflict mini ribbon with crisp thin amber vertical bar. */
@Composable
fun DruleCalendarRibbon(
    card: DruleCard.CalendarRibbonCard,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val amber = if (skin.dark) Color(0xFFF59E0B) else Color(0xFFC2590A)
    val shape = RoundedCornerShape(19.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 6.dp else 4.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.95.dp, rim)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(amber)
            )
            Column(Modifier.weight(1f)) {
                Txt(card.title, style = T.capBold.copy(fontSize = 12.8.sp), color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (card.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Txt(card.subtitle, style = T.micro, color = skin.sub, maxLines = 2)
                }
            }
            Icon(
                Lu.X,
                contentDescription = "Dismiss",
                tint = skin.faint,
                modifier = Modifier.size(16.dp).clickable { onDismiss() }
            )
        }
    }
}

/** Checkable article/task distillation checklist card with spring check fill. */
@Composable
fun DruleTodoChecklistCard(
    card: DruleCard.TodoListCard,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(21.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 6.dp else 4.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.95.dp, rim)
    ) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
            if (card.title.isNotBlank()) {
                Txt(card.title, style = T.capBold, color = skin.ink)
                Spacer(Modifier.height(6.dp))
            }
            card.items.forEachIndexed { idx, item ->
                if (idx > 0) Box(Modifier.fillMaxWidth().height(0.8.dp).background(skin.hair))
                val fill by animateColorAsState(if (item.done) skin.btn else Color.Transparent, tween(180), label = "td_bg")
                val stroke by animateColorAsState(if (item.done) skin.btn else skin.faint, tween(180), label = "td_st")
                val sc by animateFloatAsState(if (item.done) 1.06f else 1f, spring(dampingRatio = 0.65f), label = "td_sc")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggle(item.id) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .scale(sc)
                            .clip(CircleShape)
                            .background(fill)
                            .border(1.5.dp, stroke, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (item.done) {
                            Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(11.dp))
                        }
                    }
                    Txt(
                        value = item.text,
                        style = T.cap.copy(
                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (item.done) skin.faint else skin.ink2,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** Shared-link or web digest card. */
@Composable
fun DruleDigestCard(
    card: DruleCard.DigestCard,
    zh: Boolean,
    onOpenUrl: ((String) -> Unit)? = null,
    onDelegateGroup: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(21.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 6.dp else 4.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.95.dp, rim)
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (card.sourceTitle.isNotBlank()) {
                Txt(card.sourceTitle, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (card.summary.isNotBlank()) {
                Txt(card.summary, style = T.body.copy(fontSize = 12.6.sp), color = skin.ink2)
            }
            card.bullets.forEach { b ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                    Txt("•", style = T.capBold, color = skin.sub)
                    Txt(b, style = T.cap, color = skin.sub, modifier = Modifier.weight(1f))
                }
            }
            if ((card.sourceUrl.isNotBlank() && onOpenUrl != null) || onDelegateGroup != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (card.sourceUrl.isNotBlank() && onOpenUrl != null) {
                        Surface(
                            onClick = { onOpenUrl(card.sourceUrl) },
                            modifier = Modifier.weight(1f).height(34.dp),
                            shape = RoundedCornerShape(11.dp),
                            color = skin.glassInset
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Txt(if (zh) "浏览器打开" else "Open in browser", style = T.microBold, color = skin.ink)
                            }
                        }
                    }
                    if (onDelegateGroup != null) {
                        Surface(
                            onClick = onDelegateGroup,
                            modifier = Modifier.weight(1f).height(34.dp),
                            shape = RoundedCornerShape(11.dp),
                            color = skin.btn
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Txt(if (zh) "交给群聊评审" else "Ask group", style = T.microBold, color = skin.on)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Inline Sentinel Hard-Gate approval card: STRICTLY ONLY Deny / Allow once. */
@Composable
fun DruleSentinelCard(
    card: DruleCard.SentinelGateCard,
    zh: Boolean,
    onDeny: () -> Unit,
    onAllowOnce: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val danger = if (skin.dark) Color(0xFFF97066) else Color(0xFFD92D20)
    val shape = RoundedCornerShape(24.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 12.dp else 8.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = if (skin.dark) Color(0xFF14171F) else Color(0xFF11151B),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(
                    painter = painterResource(R.drawable.brand),
                    contentDescription = "Drule",
                    modifier = Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)),
                    contentScale = ContentScale.Crop
                )
                Txt(if (zh) "Sentinel 守卫 · 后台冻结" else "Sentinel · Action paused", style = T.microBold, color = Color.White.copy(alpha = 0.78f))
                Spacer(Modifier.weight(1f))
                Txt(if (zh) "不可逆动作" else "Irreversible", style = T.nano, color = danger)
            }
            Txt(
                value = if (zh) "后台任务请求执行敏感操作" else "Background action requires approval",
                style = T.h3.copy(fontWeight = FontWeight.Bold),
                color = Color(0xFFF5F7FA)
            )
            val shownTool = card.actionTool.ifBlank { card.toolName }
            val argsPreview = card.actionArgsJson.takeIf { it.isNotBlank() && it != "{}" }?.take(140)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Txt("$shownTool(${card.targetSummary})", style = T.mono.copy(fontSize = 11.sp), color = Color.White)
                if (card.actionTool.isNotBlank() && card.actionTool != card.toolName) {
                    Txt(
                        value = if (zh) "展示名：${card.toolName} · 实际执行：${card.actionTool}" else "Label: ${card.toolName} · Executes: ${card.actionTool}",
                        style = T.nano.copy(fontWeight = FontWeight.Medium),
                        color = danger
                    )
                }
                if (argsPreview != null) {
                    Txt(argsPreview, style = T.mono.copy(fontSize = 10.sp), color = Color.White.copy(alpha = 0.72f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (card.status == "pending") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Surface(
                        onClick = onDeny,
                        modifier = Modifier.weight(1f).height(40.dp).pressDetent(targetScale = 0.95f),
                        shape = RoundedCornerShape(99.dp),
                        color = Color.White.copy(alpha = 0.12f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(if (zh) "拒绝" else "Deny", style = T.capBold, color = Color(0xFFF5F7FA))
                        }
                    }
                    Surface(
                        onClick = onAllowOnce,
                        modifier = Modifier.weight(1f).height(40.dp).pressDetent(targetScale = 0.95f),
                        shape = RoundedCornerShape(99.dp),
                        color = Color(0xFFF5F7FA)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Txt(if (zh) "允许一次" else "Allow once", style = T.capBold, color = Color(0xFF0C0E12))
                        }
                    }
                }
            } else {
                Txt(
                    value = when (card.status) {
                        "allowed_once" -> if (zh) "已允许一次" else "Allowed once"
                        else -> if (zh) "已拒绝，未执行" else "Denied — not executed"
                    },
                    style = T.microBold,
                    color = Color.White.copy(alpha = 0.72f)
                )
                if (card.resultNote.isNotBlank()) {
                    Txt(
                        value = card.resultNote,
                        style = T.nano.copy(fontWeight = FontWeight.Normal),
                        color = Color.White.copy(alpha = 0.56f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Interactive Intelligent-UI Notification Category Summary Card. */
@Composable
fun DruleNotifSummaryCard(
    card: DruleCard.NotifSummaryCard,
    zh: Boolean,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(22.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 7.dp else 5.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.9.dp, rim)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(card.title, style = T.capBold.copy(fontSize = 14.sp), color = skin.ink, modifier = Modifier.weight(1f))
                Box(
                    Modifier.clip(RoundedCornerShape(99.dp)).background(skin.glassInset).padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Txt(if (zh) "${card.totalCount} 条" else "${card.totalCount}", style = T.nano.copy(fontFeatureSettings = "tnum"), color = skin.ink)
                }
            }
            if (card.note.isNotBlank()) {
                Txt(card.note, style = T.micro, color = skin.sub)
            }
            card.categories.forEach { cat ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(skin.glassInset).padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Txt(cat.name, style = T.capBold, color = skin.ink)
                        Txt("${cat.count}", style = T.microBold.copy(fontFeatureSettings = "tnum"), color = skin.sub)
                    }
                    cat.highlights.forEach { h ->
                        Txt("· $h", style = T.micro, color = skin.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Structured Intelligent-UI Table Card generated from one-sentence requests. */
@Composable
fun DruleDataTableCard(
    card: DruleCard.DataTableCard,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(22.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 7.dp else 5.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.9.dp, rim)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (card.title.isNotBlank()) {
                Txt(card.title, style = T.capBold.copy(fontSize = 14.sp), color = skin.ink)
            }
            if (card.headers.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(skin.glassInset).padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    card.headers.forEach { h ->
                        Txt(h, style = T.microBold, color = skin.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            card.rows.forEachIndexed { idx, row ->
                if (idx > 0) Box(Modifier.fillMaxWidth().height(0.6.dp).background(skin.hair))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { cell ->
                        Txt(cell, style = T.micro, color = skin.ink2, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (card.footnote.isNotBlank()) {
                Txt(card.footnote, style = T.nano.copy(fontWeight = FontWeight.Normal), color = skin.faint)
            }
        }
    }
}

/** Floating in-app proactive notification banner positioned cleanly below the status bar. */
@Composable
fun DruleInAppToast(
    payload: Pair<String, String>?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    AnimatedVisibility(
        visible = payload != null,
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 6.dp, start = 12.dp, end = 12.dp)
            .fillMaxWidth(),
        enter = slideInVertically(spring(dampingRatio = 0.72f, stiffness = 360f)) { -it } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(160))
    ) {
        val (title, sub) = payload ?: ("" to "")
        val shape = RoundedCornerShape(22.dp)
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (skin.dark) 12.dp else 8.dp,
                    shape = shape,
                    ambientColor = skin.shadowTint,
                    spotColor = skin.shadowTint
                ),
            shape = shape,
            color = skin.surfaceSolid.copy(alpha = 0.95f),
            border = BorderStroke(0.9.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.brand),
                    contentDescription = "Drule",
                    modifier = Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)),
                    contentScale = ContentScale.Crop
                )
                Column(Modifier.weight(1f)) {
                    Txt(title, style = T.capBold.copy(fontSize = 12.4.sp), color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sub.isNotBlank()) {
                        Spacer(Modifier.height(1.dp))
                        Txt(sub, style = T.micro, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * Muse-style inline dashed-outline decision buttons inside a Drule chat bubble.
 * Lets the user confirm choices (e.g. changing polling interval, keeping/dropping rules) in 1 tap.
 */
@Composable
fun DruleChoiceCard(
    card: DruleCard.ChoiceCard,
    onSelect: (DruleChoiceOption) -> Unit
) {
    val skin = LocalSkin.current
    val decided = card.selectedOptionId.isNotBlank()
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (card.prompt.isNotBlank()) {
            Txt(card.prompt, style = T.microBold, color = skin.sub, modifier = Modifier.padding(horizontal = 2.dp))
        }
        card.options.forEach { opt ->
            val picked = decided && card.selectedOptionId == opt.id
            val faded = decided && !picked
            val strokeColor by animateColorAsState(
                targetValue = when {
                    picked -> skin.ink.copy(alpha = 0.72f)
                    faded -> skin.hair.copy(alpha = 0.45f)
                    else -> skin.hair2.copy(alpha = if (skin.dark) 0.92f else 0.85f)
                },
                animationSpec = tween(180),
                label = "choice_stroke"
            )
            val fillColor by animateColorAsState(
                targetValue = when {
                    picked -> skin.activeRow
                    faded -> Color.Transparent
                    else -> if (skin.dark) skin.surfaceSolid.copy(alpha = 0.45f) else skin.surfaceSolid.copy(alpha = 0.70f)
                },
                animationSpec = tween(180),
                label = "choice_fill"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (faded) 0.50f else 1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(fillColor)
                    .drawBehind {
                        val r = 14.dp.toPx()
                        val dash = if (picked) null else PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f)
                        drawRoundRect(
                            color = strokeColor,
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(width = 1.25.dp.toPx(), pathEffect = dash)
                        )
                    }
                    .clickable(enabled = !decided) { onSelect(opt) }
                    .padding(horizontal = 16.dp, vertical = 13.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Txt(
                        value = opt.label,
                        style = T.capBold.copy(fontSize = 14.5.sp, fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (faded) skin.sub else skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    if (picked) {
                        Icon(Lu.Check, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
