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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dra.app.R
import com.dra.app.harness.OfficialBackendId
import com.dra.app.ui.LocalSkin

/**
 * Authentic official brand marks matching v3 studio:
 * - Drawork: genuine R.drawable.brand (bare squircle, subtle rim in Night mode)
 * - OpenAI Codex: official 2025/2026 Codex `>_` blossom cloud vector (R.drawable.ic_brand_codex)
 * - DeepSeek DSH: official DeepSeek whale vector (R.drawable.ic_brand_deepseek)
 * - Antigravity: genuine R.drawable.ic_brand_antigravity icon
 */
@Composable
fun BackendBrandLogo(
    id: OfficialBackendId,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val dark = skin.dark
    val shape = RoundedCornerShape(size * 0.28f)

    when (id) {
        OfficialBackendId.DRAWORK -> {
            Box(
                modifier = modifier
                    .size(size)
                    .shadow(if (dark) 0.dp else 4.dp, shape, ambientColor = Color(0x180F1319), spotColor = Color(0x180F1319))
                    .clip(shape)
                    .background(Color(0xFF050608))
                    .let {
                        if (dark) it.border(0.8.dp, Color.White.copy(alpha = 0.14f), shape) else it
                    },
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
                    .shadow(if (dark) 0.dp else 4.dp, shape, ambientColor = Color(0x140F1319), spotColor = Color(0x140F1319))
                    .clip(shape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_codex),
                    contentDescription = "OpenAI Codex",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        OfficialBackendId.DSH -> {
            val bg = if (dark) Color.White.copy(alpha = 0.10f) else Color.White
            Box(
                modifier = modifier
                    .size(size)
                    .shadow(if (dark) 0.dp else 4.dp, shape, ambientColor = Color(0x140F1319), spotColor = Color(0x140F1319))
                    .clip(shape)
                    .background(bg)
                    .let {
                        if (dark) it.border(0.75.dp, Color.White.copy(alpha = 0.14f), shape) else it
                    }
                    .padding(size * 0.18f),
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
            Box(
                modifier = modifier
                    .size(size)
                    .shadow(if (dark) 0.dp else 4.dp, shape, ambientColor = Color(0x140F1319), spotColor = Color(0x140F1319))
                    .clip(shape)
                    .background(Color.White)
                    .padding(size * 0.16f),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_antigravity),
                    contentDescription = "Antigravity",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
