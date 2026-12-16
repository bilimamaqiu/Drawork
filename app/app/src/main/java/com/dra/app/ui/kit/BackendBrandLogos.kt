package com.dra.app.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dra.app.harness.OfficialBackendId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Distinct vector brand badges for each official multi-backend client:
 * - Drawork: dark obsidian squircle with twin orbital feather/D stroke
 * - OpenAI Codex: deep slate-emerald rounded badge with OpenAI 6-petal rosette knot
 * - DeepSeek DSH: DeepSeek Cobalt Blue (#4D6BFE) badge with geometric whale silhouette
 * - Antigravity (agy): crisp dark/prism badge with Google four-hue orbital A-delta prism
 * - Claude Code: warm Anthropic terracotta (#D97757) badge with 12-ray starburst
 */
@Composable
fun BackendBrandLogo(
    id: OfficialBackendId,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier
) {
    val bgBrush = when (id) {
        OfficialBackendId.DRAWORK -> Brush.linearGradient(listOf(Color(0xFF141519), Color(0xFF262A34)))
        OfficialBackendId.CODEX -> Brush.linearGradient(listOf(Color(0xFF0E1F1B), Color(0xFF10A37F)))
        OfficialBackendId.DSH -> Brush.linearGradient(listOf(Color(0xFF3454EE), Color(0xFF5A78FF)))
        OfficialBackendId.ANTIGRAVITY -> Brush.linearGradient(listOf(Color(0xFF111827), Color(0xFF1E293B)))
        OfficialBackendId.CLAUDE_CODE -> Brush.linearGradient(listOf(Color(0xFFC96442), Color(0xFFE08565)))
    }
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgBrush)
            .padding(size * 0.19f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) * 0.46f

            when (id) {
                OfficialBackendId.DRAWORK -> {
                    val stroke = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val p = Path().apply {
                        moveTo(cx - r * 0.48f, cy - r * 0.72f)
                        lineTo(cx - r * 0.48f, cy + r * 0.72f)
                        moveTo(cx - r * 0.48f, cy - r * 0.72f)
                        cubicTo(cx + r * 0.78f, cy - r * 0.70f, cx + r * 0.78f, cy + r * 0.70f, cx - r * 0.48f, cy + r * 0.72f)
                    }
                    drawPath(p, Color.White, style = stroke)
                    drawCircle(Color(0xFF34D399), radius = w * 0.11f, center = Offset(cx + r * 0.65f, cy - r * 0.65f))
                }

                OfficialBackendId.CODEX -> {
                    val sw = w * 0.085f
                    val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val loopR = r * 0.56f
                    val offsetR = r * 0.42f
                    for (i in 0 until 6) {
                        val a = (i * 60.0 - 90.0) * PI / 180.0
                        val lx = cx + (offsetR * cos(a)).toFloat()
                        val ly = cy + (offsetR * sin(a)).toFloat()
                        drawCircle(
                            color = Color.White.copy(alpha = 0.94f),
                            radius = loopR,
                            center = Offset(lx, ly),
                            style = st
                        )
                    }
                    drawCircle(Color(0xFF0E1F1B), radius = r * 0.24f, center = Offset(cx, cy))
                }

                OfficialBackendId.DSH -> {
                    // Geometric DeepSeek whale + fin curve
                    val whale = Path().apply {
                        moveTo(cx - r * 0.85f, cy + r * 0.12f)
                        cubicTo(cx - r * 0.72f, cy - r * 0.62f, cx + r * 0.15f, cy - r * 0.72f, cx + r * 0.62f, cy - r * 0.18f)
                        lineTo(cx + r * 0.92f, cy - r * 0.48f)
                        lineTo(cx + r * 0.76f, cy + r * 0.16f)
                        cubicTo(cx + r * 0.88f, cy + r * 0.62f, cx - r * 0.22f, cy + r * 0.82f, cx - r * 0.78f, cy + r * 0.42f)
                        close()
                    }
                    drawPath(whale, Color.White)
                    drawCircle(Color(0xFF3454EE), radius = w * 0.075f, center = Offset(cx - r * 0.32f, cy + r * 0.02f))
                }

                OfficialBackendId.ANTIGRAVITY -> {
                    // Orbital Delta / Antigravity prism (Google Blue/Green/Amber/Coral sweep)
                    val sw = w * 0.145f
                    val leftWing = Path().apply {
                        moveTo(cx, cy - r * 0.86f)
                        lineTo(cx - r * 0.78f, cy + r * 0.78f)
                    }
                    val rightWing = Path().apply {
                        moveTo(cx, cy - r * 0.86f)
                        lineTo(cx + r * 0.78f, cy + r * 0.78f)
                    }
                    val arcBridge = Path().apply {
                        moveTo(cx - r * 0.48f, cy + r * 0.26f)
                        quadraticTo(cx, cy - r * 0.06f, cx + r * 0.48f, cy + r * 0.26f)
                    }
                    drawPath(leftWing, Color(0xFF4285F4), style = Stroke(sw, cap = StrokeCap.Round))
                    drawPath(rightWing, Color(0xFF34A853), style = Stroke(sw, cap = StrokeCap.Round))
                    drawPath(arcBridge, Color(0xFFFBBC05), style = Stroke(sw * 0.88f, cap = StrokeCap.Round))
                    drawCircle(Color(0xFFEA4335), radius = w * 0.095f, center = Offset(cx, cy - r * 0.86f))
                }

                OfficialBackendId.CLAUDE_CODE -> {
                    val sw = w * 0.115f
                    for (i in 0 until 8) {
                        val a = (i * 45.0) * PI / 180.0
                        val rInner = r * 0.18f
                        val rOuter = if (i % 2 == 0) r * 0.92f else r * 0.72f
                        drawLine(
                            color = Color.White,
                            start = Offset(cx + (rInner * cos(a)).toFloat(), cy + (rInner * sin(a)).toFloat()),
                            end = Offset(cx + (rOuter * cos(a)).toFloat(), cy + (rOuter * sin(a)).toFloat()),
                            strokeWidth = sw,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
    }
}
