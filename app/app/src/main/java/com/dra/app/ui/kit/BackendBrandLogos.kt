package com.dra.app.ui.kit

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dra.app.R
import com.dra.app.harness.OfficialBackendId
import com.dra.app.ui.LocalSkin

/**
 * Authentic official brand icons for Drawork and all 4 supported official backends:
 * - Drawork: genuine official R.drawable.brand emblem
 * - OpenAI Codex: official OpenAI Blossom vector (R.drawable.ic_brand_openai)
 * - DeepSeek DSH: official DeepSeek whale vector (R.drawable.ic_brand_deepseek)
 * - Google Antigravity (agy): genuine official Antigravity icon (R.drawable.ic_brand_antigravity)
 * - Anthropic Claude Code: official Anthropic Claude starburst vector (R.drawable.ic_brand_claude)
 */
@Composable
fun BackendBrandLogo(
    id: OfficialBackendId,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier
) {
    val dark = LocalSkin.current.dark
    val shape = RoundedCornerShape(size * 0.26f)

    when (id) {
        OfficialBackendId.DRAWORK -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(Color(0xFF0B0B0D))
                    .border(0.6.dp, Color.White.copy(alpha = if (dark) 0.14f else 0.08f), shape),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.brand),
                    contentDescription = "Drawork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        OfficialBackendId.CODEX -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(Color(0xFF10A37F))
                    .padding(size * 0.18f),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_openai),
                    contentDescription = "OpenAI Codex",
                    colorFilter = ColorFilter.tint(Color.White),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        OfficialBackendId.DSH -> {
            val bg = if (dark) Color(0xFF141C34) else Color(0xFFEEF2FF)
            val rim = Color(0xFF4D6BFE).copy(alpha = if (dark) 0.35f else 0.22f)
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(bg)
                    .border(0.7.dp, rim, shape)
                    .padding(size * 0.14f),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_deepseek),
                    contentDescription = "DeepSeek DSH",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        OfficialBackendId.ANTIGRAVITY -> {
            val bg = if (dark) Color(0xFF181A20) else Color(0xFFFFFFFF)
            val rim = if (dark) Color.White.copy(alpha = 0.12f) else Color(0xFFE5E7EB)
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(bg)
                    .border(0.7.dp, rim, shape)
                    .padding(size * 0.15f),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_antigravity),
                    contentDescription = "Google Antigravity",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        OfficialBackendId.CLAUDE_CODE -> {
            val bg = if (dark) Color(0xFF291D18) else Color(0xFFFBF2EC)
            val rim = Color(0xFFD97757).copy(alpha = if (dark) 0.36f else 0.24f)
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(bg)
                    .border(0.7.dp, rim, shape)
                    .padding(size * 0.16f),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_claude),
                    contentDescription = "Claude Code",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
