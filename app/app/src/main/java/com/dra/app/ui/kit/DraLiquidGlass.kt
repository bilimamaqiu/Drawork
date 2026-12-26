package com.dra.app.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dra.app.ui.DraRadii
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T

/**
 * Centralized motion tokens.
 */
object DraMotion {
    const val ROUTE_MS = 240
    const val COLD_START_MS = 180
    const val ACCORDION_MS = 200
    const val STAGGER_MS = 45L

    val pressSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 480f)
    val drawerSpring = spring<IntOffset>(dampingRatio = 0.84f, stiffness = 380f)
    val tabSpring = spring<Dp>(dampingRatio = 0.78f, stiffness = 420f)
    val checkSpring = spring<Float>(dampingRatio = 0.70f, stiffness = 460f)
    val routeEasing = FastOutSlowInEasing
}

/**
 * Exact 1:1 3-stop aurora canvas from `drawork_2026_fresh_concepts.html` Tab 4 (`04 · 流光液态玻璃`):
 * - top-left (12%, 10%): sky-blue `rgba(164,196,255,.55)`
 * - top-right (90%, 18%): aqua `rgba(145,232,222,.50)`
 * - bottom-center (60%, 88%): lavender `rgba(211,191,255,.45)`
 */
@Composable
fun DraAtmosphericBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val skin = LocalSkin.current
    Box(modifier = modifier.fillMaxSize().background(skin.paper)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(skin.washBlue, Color.Transparent),
                    center = Offset(w * 0.12f, h * 0.10f),
                    radius = h * 0.45f
                ),
                radius = h * 0.45f,
                center = Offset(w * 0.12f, h * 0.10f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(skin.washAqua, Color.Transparent),
                    center = Offset(w * 0.90f, h * 0.18f),
                    radius = h * 0.42f
                ),
                radius = h * 0.42f,
                center = Offset(w * 0.90f, h * 0.18f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(skin.washLavender, Color.Transparent),
                    center = Offset(w * 0.60f, h * 0.88f),
                    radius = h * 0.48f
                ),
                radius = h * 0.48f,
                center = Offset(w * 0.60f, h * 0.88f)
            )
        }
        content()
    }
}

/**
 * Exact `.island` & `.accent-card` surface from `drawork_2026_fresh_concepts.html` Tab 4.
 * When `heroGradient = true`, renders `linear-gradient(135deg, #0F172A@90%, #2563EB@86%)`.
 */
@Composable
fun DraGlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = DraRadii.card,
    strong: Boolean = false,
    heroGlint: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(radius)
    val rimBrush = if (heroGlint) {
        Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    } else {
        Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    }
    val shadowAmt = when {
        heroGlint -> if (skin.dark) 6.dp else 7.dp
        strong -> if (skin.dark) 5.dp else 6.dp
        else -> if (skin.dark) 3.dp else 4.dp
    }
    val shadowTint = if (heroGlint) {
        if (skin.dark) Color(0x55000000) else Color(0x140F1319)
    } else skin.shadowTint
    val inner: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .let { m ->
                    if (heroGlint) m.background(Brush.linearGradient(listOf(skin.heroStart, skin.heroEnd)))
                    else m
                }
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
    val mod = modifier
        .fillMaxWidth()
        .pressDetent(enabled = onClick != null, targetScale = 0.975f)
        .shadow(shadowAmt, shape, ambientColor = shadowTint, spotColor = shadowTint)
    val fillColor = when {
        heroGlint -> skin.heroStart
        strong -> skin.sheetBg
        else -> skin.surfaceSolid
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = mod,
            shape = shape,
            color = fillColor,
            border = BorderStroke(0.95.dp, rimBrush),
            content = inner
        )
    } else {
        Surface(
            modifier = mod,
            shape = shape,
            color = fillColor,
            border = BorderStroke(0.95.dp, rimBrush),
            content = inner
        )
    }
}

/**
 * Shared spring-gliding segmented pill selector matching Concept 4 tabs.
 */
@Composable
fun DraGlidingSegmentedBar(
    options: List<Pair<String, String>>,
    selectedKey: String,
    modifier: Modifier = Modifier,
    useObsidianActive: Boolean = false,
    onSelect: (String) -> Unit
) {
    if (options.isEmpty()) return
    val skin = LocalSkin.current
    val haptic = LocalHapticFeedback.current
    val selIdx = options.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0)
    val outerShape = RoundedCornerShape(14.dp)
    val innerShape = RoundedCornerShape(10.dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(skin.glassInset)
            .padding(4.dp)
    ) {
        val segW = maxWidth / options.size.toFloat()
        val xOffset by animateDpAsState(
            targetValue = segW * selIdx,
            animationSpec = DraMotion.tabSpring,
            label = "seg_glide_x"
        )
        Box(
            modifier = Modifier
                .offset { IntOffset(xOffset.roundToPx(), 0) }
                .width(segW)
                .height(32.dp)
                .shadow(
                    elevation = if (skin.dark) 2.dp else 3.dp,
                    shape = innerShape,
                    ambientColor = skin.shadowTint,
                    spotColor = skin.shadowTint
                )
                .clip(innerShape)
                .background(if (useObsidianActive) skin.btn else skin.activeRow)
        )
        Row(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { idx, (key, label) ->
                val active = idx == selIdx
                val fg by animateColorAsState(
                    targetValue = when {
                        active && useObsidianActive -> Color.White
                        active -> skin.ink
                        else -> skin.sub
                    },
                    animationSpec = tween(180),
                    label = "seg_fg"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(key)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Txt(
                        value = label,
                        style = T.micro.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Solid obsidian/frost-white circular checkmark badge matching `drawork_liquid_v3_studio.html`
 * (zero green/teal — pure monochrome porcelain & obsidian).
 */
@Composable
fun DraCheckBadge(
    checked: Boolean,
    size: Dp = 20.dp
) {
    val skin = LocalSkin.current
    val scale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.72f,
        animationSpec = DraMotion.checkSpring,
        label = "chk_scale"
    )
    if (checked) {
        Box(
            modifier = Modifier
                .size(size)
                .scale(scale)
                .clip(CircleShape)
                .background(skin.btn),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Lu.Check,
                contentDescription = null,
                tint = skin.on,
                modifier = Modifier.size(size * 0.58f)
            )
        }
    }
}
