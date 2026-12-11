package com.dra.app.ui.kit

import android.graphics.Bitmap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dra.app.R

/**
 * Renders the DraAgent & profile avatar across 5 unified visual presets:
 * - `"custom"` -> user's uploaded album photo (`customBitmap`)
 * - `"logo"` / `"kawaii"` (default) -> Drawork official circular emblem (`R.drawable.brand`)
 * - `"muse_cream"` -> cozy 3D soft-cream hooded companion sprite (Muse-inspired)
 * - `"orb_obsidian"` / `"orb"` -> sleek obsidian copper-rimmed pulse sphere
 * - `"orb_aurora"` -> mist-jade pearl frosted glass sphere
 */
@Composable
fun AgentAvatarView(
    mode: String,
    customBitmap: Bitmap?,
    running: Boolean = false,
    size: Dp = 26.dp,
    modifier: Modifier = Modifier
) {
    val norm = mode.lowercase()
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when {
            norm == "custom" && customBitmap != null -> {
                val imgBmp = remember(customBitmap) { customBitmap.asImageBitmap() }
                Image(
                    bitmap = imgBmp,
                    contentDescription = "User Avatar",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            norm == "muse_cream" -> {
                MuseCreamCompanion(running = running, modifier = Modifier.fillMaxSize())
            }
            norm == "orb" || norm == "orb_obsidian" -> {
                SleekAgentOrb(running = running, obsidian = true, modifier = Modifier.fillMaxSize())
            }
            norm == "orb_aurora" -> {
                SleekAgentOrb(running = running, obsidian = false, modifier = Modifier.fillMaxSize())
            }
            else -> {
                DraworkKawaiiMascot(running = running, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun SleekAgentOrb(running: Boolean = false, obsidian: Boolean = true, modifier: Modifier = Modifier) {
    val pulse = if (running) {
        val inf = rememberInfiniteTransition(label = "orb")
        inf.animateFloat(
            initialValue = 0.86f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orb_p"
        ).value
    } else 1f
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val highlight = Offset(size.width * 0.34f, size.height * 0.30f)
        if (obsidian) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (running) listOf(Color(0xFFFFD8B0), Color(0xFF9A5D28), Color(0xFF1F1B18))
                    else listOf(Color(0xFF7B766F), Color(0xFF332F2B), Color(0xFF161412)),
                    center = highlight,
                    radius = r * 1.45f * (if (running) pulse else 1f)
                ),
                radius = r,
                center = center
            )
            drawCircle(
                color = if (running) Color(0xFFE5A467).copy(alpha = 0.72f) else Color(0xFFD5CFC4).copy(alpha = 0.36f),
                radius = r * 0.94f,
                center = center,
                style = Stroke(width = (size.minDimension * 0.055f).coerceAtLeast(1.2f))
            )
        } else {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (running) listOf(Color(0xFFFFFFFF), Color(0xFFCFE8DE), Color(0xFF6BA690))
                    else listOf(Color(0xFFFFFFFF), Color(0xFFE7EFEA), Color(0xFF9BB4A9)),
                    center = highlight,
                    radius = r * 1.45f * (if (running) pulse else 1f)
                ),
                radius = r,
                center = center
            )
            drawCircle(
                color = Color(0xFFFFFFFF).copy(alpha = 0.65f),
                radius = r * 0.94f,
                center = center,
                style = Stroke(width = (size.minDimension * 0.055f).coerceAtLeast(1.2f))
            )
        }
        drawCircle(
            color = Color.White.copy(alpha = 0.55f),
            radius = r * 0.16f,
            center = Offset(size.width * 0.34f, size.height * 0.28f)
        )
    }
}

/**
 * Cozy 3D soft-cream hooded companion sprite inspired by warm personal life assistants.
 */
@Composable
fun MuseCreamCompanion(running: Boolean = false, modifier: Modifier = Modifier) {
    val bob = if (running) {
        val inf = rememberInfiniteTransition(label = "muse_cream_pulse")
        inf.animateFloat(
            initialValue = -0.015f,
            targetValue = 0.018f,
            animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "muse_cream_bob"
        ).value
    } else 0f
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val dy = h * (if (running) bob else bob * 0.45f)

        // Warm soft backdrop
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFFBF4), Color(0xFFF3ECE0)),
                center = Offset(w * 0.5f, h * 0.46f),
                radius = w * 0.62f
            )
        )

        // Cozy round hood + tiny shoulders
        val hoodBrush = Brush.radialGradient(
            colors = listOf(Color(0xFFEDE1CF), Color(0xFFD5C2A8), Color(0xFFBFA88B)),
            center = Offset(w * 0.42f, h * (0.34f + bob)),
            radius = w * 0.48f
        )
        drawOval(
            brush = hoodBrush,
            topLeft = Offset(w * 0.14f, h * 0.14f + dy),
            size = Size(w * 0.72f, h * 0.78f)
        )
        // Side ear folds
        drawCircle(color = Color(0xFFD6C4AB), radius = w * 0.105f, center = Offset(w * 0.23f, h * 0.28f + dy))
        drawCircle(color = Color(0xFFD6C4AB), radius = w * 0.105f, center = Offset(w * 0.77f, h * 0.28f + dy))

        // Inner cream face
        drawOval(
            color = Color(0xFFFFF9F0),
            topLeft = Offset(w * 0.255f, h * 0.28f + dy),
            size = Size(w * 0.49f, h * 0.42f)
        )

        // Soft peach blush
        drawCircle(color = Color(0x4AE69370), radius = w * 0.058f, center = Offset(w * 0.345f, h * 0.535f + dy))
        drawCircle(color = Color(0x4AE69370), radius = w * 0.058f, center = Offset(w * 0.655f, h * 0.535f + dy))

        // Espresso bead eyes + catchlights
        drawCircle(color = Color(0xFF231F1B), radius = w * 0.042f, center = Offset(w * 0.415f, h * 0.47f + dy))
        drawCircle(color = Color(0xFF231F1B), radius = w * 0.042f, center = Offset(w * 0.585f, h * 0.47f + dy))
        drawCircle(color = Color.White, radius = w * 0.014f, center = Offset(w * 0.402f, h * 0.456f + dy))
        drawCircle(color = Color.White, radius = w * 0.014f, center = Offset(w * 0.572f, h * 0.456f + dy))

        // Gentle smile
        drawArc(
            color = Color(0xFF231F1B),
            startAngle = 18f,
            sweepAngle = 144f,
            useCenter = false,
            topLeft = Offset(w * 0.435f, h * 0.50f + dy),
            size = Size(w * 0.13f, h * 0.09f),
            style = Stroke(width = (w * 0.032f).coerceAtLeast(1.2f), cap = StrokeCap.Round)
        )

        // Copper crest pin
        drawCircle(
            color = if (running) Color(0xFFBA6525) else Color(0xFF9A5D28),
            radius = w * 0.036f,
            center = Offset(w * 0.5f, h * 0.21f + dy)
        )
    }
}

/**
 * Drawork signature official logo medallion (`R.drawable.brand`) inside a circular badge.
 * Used as the default DraAgent ("DD") avatar in top capsule, chat messages, and notifications.
 */
@Composable
fun DraworkKawaiiMascot(running: Boolean = false, modifier: Modifier = Modifier) {
    val skin = com.dra.app.ui.LocalSkin.current
    val glowAlpha = if (running) {
        val inf = rememberInfiniteTransition(label = "dra_logo_pulse")
        inf.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(tween(820, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "dra_logo_g"
        ).value
    } else 0.45f
    val ringColor = if (running) Color(0xFF9A5D28).copy(alpha = glowAlpha) else skin.hair
    Box(
        modifier = modifier
            .background(skin.card)
            .border(1.dp, ringColor, CircleShape)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.brand),
            contentDescription = "DraAgent DD",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    }
}
