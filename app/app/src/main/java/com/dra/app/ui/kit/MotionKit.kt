package com.dra.app.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dra.app.R
import com.dra.app.harness.VideoAnalysisResult
import com.dra.app.harness.VideoProgressState
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.Skin
import com.dra.app.ui.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared Warm-Paper motion, tactile press physics, animated progress bars,
 * and Desktop-parity inline Video FastLook & Progress cards.
 */
fun Modifier.pressDetent(enabled: Boolean = true, targetScale: Float = 0.968f, haptic: Boolean = false): Modifier = composed {
    if (!enabled) return@composed this
    val hapticFb = if (haptic) LocalHapticFeedback.current else null
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) targetScale else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "press_scale"
    )
    this
        .scale(scale)
        .pointerInput(enabled) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                hapticFb?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                waitForUpOrCancellation()
                pressed = false
            }
        }
}

/** Smooth pulsing cursor bar rendered next to live streaming text. */
@Composable
fun DraStreamingCursor(modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val inf = rememberInfiniteTransition(label = "stream_cursor")
    val alpha by inf.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cursor_a"
    )
    Box(
        modifier = modifier
            .width(2.5.dp)
            .height(14.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(skin.accent.copy(alpha = alpha))
    )
}

/**
 * Subtle Apple-like staggered vertical entrance animation for list cards.
 */
fun Modifier.staggeredEntrance(index: Int, maxStagger: Int = 6): Modifier = composed {
    val capped = index.coerceIn(0, maxStagger)
    val prog = remember { Animatable(0f) }
    LaunchedEffect(capped) {
        if (capped > 0) delay(capped * 34L)
        prog.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
        )
    }
    this.graphicsLayer {
        alpha = prog.value
        translationY = (1f - prog.value) * 18f
    }
}

@Composable
fun DraSpinRing(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    color: Color = LocalSkin.current.accent,
    strokeWidth: Dp = 2.dp
) {
    val inf = rememberInfiniteTransition(label = "spin_ring")
    val angle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "spin_angle"
    )
    Canvas(modifier = modifier.size(size)) {
        val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = color.copy(alpha = 0.16f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 250f,
            useCenter = false,
            style = stroke
        )
    }
}

@Composable
fun DraPulseDot(
    color: Color,
    size: Dp = 8.dp,
    active: Boolean = true
) {
    if (!active) {
        Box(Modifier.size(size).clip(CircleShape).background(color))
        return
    }
    val inf = rememberInfiniteTransition(label = "pulse_dot")
    val haloScale by inf.animateFloat(
        initialValue = 1f,
        targetValue = 2.1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing)),
        label = "halo_scale"
    )
    val haloAlpha by inf.animateFloat(
        initialValue = 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing)),
        label = "halo_alpha"
    )
    Box(modifier = Modifier.size(size * 2.2f), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(size)
                .scale(haloScale)
                .alpha(haloAlpha)
                .clip(CircleShape)
                .background(color)
        )
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

/**
 * Dual-mode progress bar:
 * - Determinate (`progress` in `0f..1f`): smooth eased fill with subtle active shimmer.
 * - Indeterminate (`progress == null`): sleek flowing light sweep matching Desktop.
 */
@Composable
fun DraProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    accentColor: Color = LocalSkin.current.accent,
    trackColor: Color = LocalSkin.current.card2
) {
    val skin = LocalSkin.current
    val animPct by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "pct_fill"
    )
    val shouldAnimate = progress == null || animPct < 0.99f
    val sweep = if (shouldAnimate) {
        val inf = rememberInfiniteTransition(label = "bar_shimmer")
        inf.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sweep"
        ).value
    } else 0f
    val shimmerColor = if (skin.dark) skin.on.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.36f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height))
            .background(trackColor)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f) return@Canvas
        if (progress != null) {
            val fw = (w * animPct).coerceAtLeast(if (progress > 0f) h * 1.5f else 0f)
            if (fw > 0f) {
                drawRect(color = accentColor, size = androidx.compose.ui.geometry.Size(fw, h))
                if (animPct < 0.99f) {
                    val sx = fw * sweep
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, shimmerColor, Color.Transparent),
                            startX = sx - fw * 0.25f,
                            endX = sx + fw * 0.25f
                        ),
                        size = androidx.compose.ui.geometry.Size(fw, h)
                    )
                }
            }
        } else {
            val segW = w * 0.42f
            val x0 = (w + segW) * sweep - segW
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, accentColor.copy(alpha = 0.9f), accentColor, accentColor.copy(alpha = 0.35f), Color.Transparent),
                    startX = x0,
                    endX = x0 + segW
                ),
                topLeft = Offset(x0.coerceAtLeast(0f), 0f),
                size = androidx.compose.ui.geometry.Size((x0 + segW).coerceAtMost(w) - x0.coerceAtLeast(0f), h)
            )
        }
    }
}

/**
 * Warm paper shimmer skeleton lines shown while awaiting first token or fetching context.
 */
@Composable
fun DraSessionSkeleton(
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val inf = rememberInfiniteTransition(label = "skel_shimmer")
    val phase by inf.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skel_phase"
    )
    val base = skin.card2
    val highlight = if (skin.dark) skin.hair2 else skin.card

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(0.92f, 0.76f, 0.52f).forEach { fraction ->
            Canvas(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(base)
            ) {
                val w = size.width
                if (w <= 0f) return@Canvas
                val band = w * 0.48f
                val cx = w * phase
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, highlight, Color.Transparent),
                        startX = cx - band,
                        endX = cx + band
                    )
                )
            }
        }
    }
}

@Composable
fun SoftIconBadge(
    icon: ImageVector,
    tint: Color,
    bg: Color,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(0.75.dp, tint.copy(alpha = 0.18f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

fun formatHms(sec: Int, zh: Boolean): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val r = s % 60
    return if (zh) {
        when {
            h > 0 -> "${h}小时${m}分${r}秒"
            m > 0 -> "${m}分${r}秒"
            else -> "${r}秒"
        }
    } else {
        when {
            h > 0 -> "${h}h ${m}m ${r}s"
            m > 0 -> "${m}m ${r}s"
            else -> "${r}s"
        }
    }
}

private fun formatCompactCount(n: Long, zh: Boolean = true): String = if (zh) {
    when {
        n >= 100_000_000L -> "%.1f亿".format(java.util.Locale.US, n / 100_000_000.0)
        n >= 10_000L -> "%.1f万".format(java.util.Locale.US, n / 10_000.0)
        else -> n.toString()
    }
} else {
    when {
        n >= 1_000_000L -> "%.1fM".format(java.util.Locale.US, n / 1_000_000.0)
        n >= 1_000L -> "%.1fK".format(java.util.Locale.US, n / 1_000.0)
        else -> n.toString()
    }
}

/**
 * Inline Video Fast-Look Card matching Desktop `Stream.jsx` (`VideoFastLookCard`):
 * Renders immediate metadata (title, author, duration, views, likes) + rule-based Pros/Cons
 * within ~1s while full analysis continues in background.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoFastLookCard(
    res: VideoAnalysisResult,
    zh: Boolean,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    if (!res.ok || res.title.isBlank()) return
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = skin.card,
        shadowElevation = if (skin.dark) 0.dp else 2.dp,
        border = BorderStroke(0.9.dp, skin.accent.copy(alpha = 0.28f))
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SoftIconBadge(
                    icon = Lu.forVideoPlatform(res.platform),
                    tint = skin.accent,
                    bg = skin.accentSoft,
                    size = 30.dp,
                    iconSize = 16.dp
                )
                Spacer(Modifier.width(9.dp))
                Txt(value = if (zh) "快速看" else "Fast Look", style = T.capBold, color = skin.ink)
                Spacer(Modifier.width(6.dp))
                if (res.platform.isNotBlank()) {
                    Pill(res.platform, skin.accentSoft, skin.accent)
                }
                Spacer(Modifier.weight(1f))
                if (res.ms > 0) {
                    Txt(value = "%.1fs".format(res.ms / 1000.0), style = T.mono, color = skin.faint)
                }
            }
            Spacer(Modifier.height(6.dp))
            Txt(
                value = res.title,
                style = T.bodyBold,
                color = skin.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (res.channel.isNotBlank()) {
                    Pill("@${res.channel}", skin.card2, skin.sub)
                }
                if (res.durationText.isNotBlank()) {
                    Pill(res.durationText, skin.card2, skin.sub)
                }
                if (res.views > 0) {
                    Pill("${formatCompactCount(res.views, zh)} ${if (zh) "播放" else "views"}", skin.card2, skin.sub)
                }
                if (res.likes > 0) {
                    Pill("${formatCompactCount(res.likes, zh)} ${if (zh) "赞" else "likes"}", skin.card2, skin.ok)
                }
            }

            if (res.pros.isNotEmpty() || res.cons.isNotEmpty()) {
                Spacer(Modifier.height(9.dp))
                Box(Modifier.fillMaxWidth().height(0.75.dp).background(skin.hair))
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    res.pros.forEach { (k, why) ->
                        Row(verticalAlignment = Alignment.Top) {
                            Txt(value = "＋", style = T.microBold, color = skin.ok)
                            Spacer(Modifier.width(5.dp))
                            Txt(value = if (zh) "$k：$why" else "$k: $why", style = T.micro, color = skin.ink2)
                        }
                    }
                    res.cons.forEach { (k, why) ->
                        Row(verticalAlignment = Alignment.Top) {
                            Txt(value = "－", style = T.microBold, color = skin.warn)
                            Spacer(Modifier.width(5.dp))
                            Txt(value = if (zh) "$k：$why" else "$k: $why", style = T.micro, color = skin.sub)
                        }
                    }
                }
            }

            if (res.missing.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Txt(
                    value = if (zh) "还缺：${res.missing.joinToString("、")}（深度拆解中补齐）"
                    else "Pending: ${res.missing.joinToString(", ")}",
                    style = T.micro,
                    color = skin.faint
                )
            }
        }
    }
}

/**
 * Inline Video Breakdown Progress Card matching Desktop `VideoProgress.jsx`:
 * Shows spinning ring / emerald check, smooth animated percentage, 3dp flush progress track,
 * elapsed timer, and expandable pipeline stages.
 */
@Composable
fun VideoProgressCard(
    progress: VideoProgressState,
    zh: Boolean,
    modifier: Modifier = Modifier,
    onStop: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    var expanded by remember { mutableStateOf(false) }
    var elapsedSec by remember(progress.startedAt) { mutableIntStateOf(0) }
    val running = progress.state == "running"
    val done = progress.state == "done"
    val error = progress.state == "error"

    LaunchedEffect(running, progress.startedAt) {
        if (running) {
            while (true) {
                elapsedSec = ((System.currentTimeMillis() - progress.startedAt).coerceAtLeast(0L) / 1000L).toInt()
                delay(500)
            }
        }
    }

    val statusColor by animateColorAsState(
        targetValue = when {
            error -> skin.bad
            done -> skin.ok
            else -> skin.accent
        },
        label = "vp_color"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (done) 1f else 0.7f,
        animationSpec = spring(stiffness = 480f, dampingRatio = 0.55f),
        label = "check_pop"
    )

    LaunchedEffect(error) {
        if (error) expanded = true
    }

    val hasDetails = progress.stagesDone.isNotEmpty() || progress.detail.isNotBlank()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pressDetent(enabled = hasDetails, targetScale = 0.985f),
        shape = RoundedCornerShape(14.dp),
        color = skin.card,
        shadowElevation = if (skin.dark) 0.dp else 2.dp,
        border = BorderStroke(0.9.dp, if (done) skin.ok.copy(alpha = 0.35f) else if (error) skin.bad.copy(alpha = 0.35f) else skin.hair2)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = hasDetails) { expanded = !expanded }
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    error -> Box(
                        Modifier.size(16.dp).clip(CircleShape).background(skin.bad),
                        contentAlignment = Alignment.Center
                    ) { Txt(value = "!", style = T.microBold, color = skin.on) }
                    done -> Box(
                        Modifier.size(16.dp).scale(checkScale).clip(CircleShape).background(skin.ok),
                        contentAlignment = Alignment.Center
                    ) { Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(10.dp)) }
                    else -> DraSpinRing(size = 15.dp, color = skin.accent, strokeWidth = 2.dp)
                }
                Spacer(Modifier.width(8.dp))
                Txt(
                    value = "${progress.pct.coerceIn(0, 100)}%",
                    style = T.monoBold,
                    color = statusColor
                )
                Spacer(Modifier.width(8.dp))
                Txt(
                    value = progress.stageLabel.ifBlank { if (done) (if (zh) "拆解完成" else "Completed") else (if (zh) "正在拆解视频…" else "Analyzing video…") },
                    style = T.capBold,
                    color = skin.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (running || elapsedSec > 0) {
                    Txt(
                        value = formatHms(elapsedSec, zh),
                        style = T.mono,
                        color = skin.faint
                    )
                }
                if (running && onStop != null) {
                    Spacer(Modifier.width(8.dp))
                    Pill(if (zh) "停止" else "Stop", skin.bad.copy(0.14f), skin.bad) { onStop() }
                }
                if (hasDetails) {
                    Spacer(Modifier.width(6.dp))
                    val chevDeg by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = tween(220),
                        label = "vp_chev"
                    )
                    Icon(
                        imageVector = Lu.ChevronDown,
                        contentDescription = null,
                        tint = skin.faint,
                        modifier = Modifier.size(14.dp).rotate(chevDeg)
                    )
                }
            }

            DraProgressBar(
                progress = if (running && progress.pct <= 15) null else progress.pct / 100f,
                height = 3.dp,
                accentColor = statusColor,
                trackColor = skin.card2
            )

            AnimatedVisibility(
                visible = expanded && hasDetails,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(skin.card2.copy(alpha = 0.55f))
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    progress.stagesDone.forEach { stg ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(6.dp).clip(CircleShape).background(skin.ok)
                            )
                            Spacer(Modifier.width(7.dp))
                            Txt(value = stg, style = T.micro, color = skin.sub)
                        }
                    }
                    if (progress.detail.isNotBlank()) {
                        Txt(value = progress.detail, style = T.micro, color = skin.bad)
                    }
                }
            }
        }
    }
}

internal fun triNodeQuadBezier(
    t: Float,
    start: Offset,
    control: Offset,
    end: Offset = Offset.Zero
): Offset {
    val u = (1f - t).coerceIn(0f, 1f)
    val c = t.coerceIn(0f, 1f)
    val x = u * u * start.x + 2f * u * c * control.x + c * c * end.x
    val y = u * u * start.y + 2f * u * c * control.y + c * c * end.y
    return Offset(x, y)
}

/**
 * Option C launch choreography: three orbital nodes converge along curved arcs
 * to spark the brand emblem with a spring bloom and gradient energy filament.
 */
@Composable
fun TriNodeSplashOverlay(
    skin: Skin,
    onFinished: () -> Unit
) {
    val orbitProg = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.32f) }
    val logoAlpha = remember { Animatable(0f) }
    val barProg = remember { Animatable(0f) }
    val barAlpha = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        val orbitJob = launch {
            orbitProg.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
        delay(270L)
        launch {
            logoAlpha.animateTo(1f, tween(durationMillis = 160))
        }
        val logoJob = launch {
            logoScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.58f, stiffness = 420f)
            )
        }
        delay(60L)
        launch {
            barAlpha.animateTo(1f, tween(durationMillis = 150))
        }
        val barJob = launch {
            barProg.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
        orbitJob.join()
        logoJob.join()
        barJob.join()
        delay(70L)
        launch {
            exitScale.animateTo(0.96f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
        }
        exitAlpha.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
        onFinished()
    }

    val coral = Color(0xFFE05A47)
    val cobalt = Color(0xFF3B82F6)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .background(skin.paper),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.size(156.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val t = orbitProg.value
                    if (t < 0.99f) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val nodeAlpha = if (t > 0.78f) {
                            ((1f - t) / 0.22f).coerceIn(0f, 1f)
                        } else {
                            0.96f
                        }
                        val nodes = listOf(
                            Triple(
                                Offset(-size.width * 0.42f, -size.height * 0.34f),
                                Offset(-size.width * 0.08f, -size.height * 0.44f),
                                skin.ink
                            ),
                            Triple(
                                Offset(size.width * 0.44f, -size.height * 0.18f),
                                Offset(size.width * 0.36f, size.height * 0.24f),
                                coral
                            ),
                            Triple(
                                Offset(0f, size.height * 0.46f),
                                Offset(-size.width * 0.32f, size.height * 0.22f),
                                cobalt
                            )
                        )
                        nodes.forEach { (start, ctrl, color) ->
                            val relPos = triNodeQuadBezier(t, start, ctrl)
                            val prevRelPos = triNodeQuadBezier((t - 0.16f).coerceAtLeast(0f), start, ctrl)
                            val p = center + relPos
                            val prevP = center + prevRelPos
                            drawLine(
                                brush = Brush.linearGradient(
                                    colors = listOf(Color.Transparent, color.copy(alpha = 0.45f * nodeAlpha)),
                                    start = prevP,
                                    end = p
                                ),
                                start = prevP,
                                end = p,
                                strokeWidth = 5f,
                                cap = StrokeCap.Round
                            )
                            val radius = (6.5.dp.toPx() * (1f - t * 0.45f)).coerceAtLeast(2.5f)
                            drawCircle(
                                color = color.copy(alpha = 0.22f * nodeAlpha),
                                radius = radius * 1.9f,
                                center = p
                            )
                            drawCircle(
                                color = color.copy(alpha = nodeAlpha),
                                radius = radius,
                                center = p
                            )
                        }
                    }
                }

                Image(
                    painter = painterResource(id = R.drawable.brand),
                    contentDescription = "Drawork",
                    modifier = Modifier
                        .size(68.dp)
                        .graphicsLayer {
                            alpha = logoAlpha.value
                            scaleX = logoScale.value
                            scaleY = logoScale.value
                        }
                        .shadow(14.dp, RoundedCornerShape(18.dp), clip = false)
                        .clip(RoundedCornerShape(18.dp))
                )
            }

            Spacer(Modifier.height(6.dp))

            Canvas(
                modifier = Modifier
                    .width(96.dp)
                    .height(3.dp)
                    .alpha(barAlpha.value)
            ) {
                val trackRadius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = skin.hair,
                    size = size,
                    cornerRadius = trackRadius
                )
                val fillW = (size.width * barProg.value).coerceIn(0f, size.width)
                if (fillW > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(skin.ink, coral)),
                        size = Size(fillW, size.height),
                        cornerRadius = trackRadius
                    )
                }
            }
        }
    }
}
