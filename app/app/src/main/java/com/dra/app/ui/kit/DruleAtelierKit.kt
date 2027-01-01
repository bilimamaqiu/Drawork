package com.dra.app.ui.kit

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dra.app.R
import com.dra.app.harness.BackendClientState
import com.dra.app.harness.DruleCard
import com.dra.app.harness.DruleDoodleSketch
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import kotlinx.coroutines.delay
import java.io.File
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Playful, time- and state-aware rotating status copy for Drule.
 * Never falls back to robotic "Online" or exposes raw internal thinking tokens.
 */
object DrulePlayfulCopy {
    private val idleMorningZh = listOf("刚泡好茶，等你吩咐", "翻开今日手账中", "伸个小懒腰", "精神满满待命", "擦亮小眼镜看消息")
    private val idleDayZh = listOf("窝在桌角摸鱼中", "安静整理小纸条", "随时准备开干", "喝口水歇一歇", "悄悄盯着待办本", "打理工作区桌面")
    private val idleNightZh = listOf("裹着小毯子值守", "调暗台灯陪着你", "夜里也替你看着", "打着小哈欠待命", "星星亮着我也醒着")
    private val idleEn = listOf("Tending the desk", "Sipping warm tea", "Flipping notebook", "Stretching quietly", "Ready whenever you are", "Watching calmly")

    private val thinkingZh = listOf(
        "转转小脑袋琢磨中…",
        "翻抽屉找灵感…",
        "咬着铅笔想一想…",
        "把零散线索串起来…",
        "轻轻敲两下桌面…",
        "马上就能理清楚啦…",
        "在脑海里画草图…",
        "翻到关键那一页了…"
    )
    private val thinkingEn = listOf(
        "Sketching out ideas…",
        "Shuffling clues together…",
        "Chewing on a pencil…",
        "Connecting the dots…",
        "Checking my notes…",
        "Almost got it…"
    )

    private val toolZh = mapOf(
        "notif" to listOf("悄悄捋一遍通知栏…", "给消息分拣排队中…", "挑出真正重要的事…"),
        "file" to listOf("翻翻文件夹…", "仔细写写改改中…", "整理纸页边角…"),
        "web" to listOf("出门打听一圈…", "扒拉最新动态中…"),
        "quota" to listOf("数数还剩多少算力…", "翻翻余额小账本…"),
        "routine" to listOf("给小闹钟上发条…", "在日程本画个圈…"),
        "sentinel" to listOf("举起小盾牌等你点头", "卡住高危动作啦"),
        "persona" to listOf("换个新打扮中…", "调整小名牌…")
    )

    fun pickIdlePhrase(zh: Boolean, seed: Int): String {
        val pool = if (!zh) idleEn else {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            when (h) {
                in 5..10 -> idleMorningZh
                in 11..21 -> idleDayZh
                else -> idleNightZh
            }
        }
        return pool[kotlin.math.abs(seed) % pool.size]
    }

    fun pickWorkingPhrase(zh: Boolean, moodOrTool: String, tick: Int): String {
        val key = moodOrTool.lowercase()
        val list = if (zh) {
            toolZh[key] ?: when (key) {
                "reading", "inspecting" -> toolZh["notif"]!!
                "coding" -> toolZh["file"]!!
                "alert" -> toolZh["sentinel"]!!
                else -> thinkingZh
            }
        } else thinkingEn
        return list[kotlin.math.abs(tick) % list.size]
    }
}

private val draBotPortraitCache = android.util.LruCache<Int, ImageBitmap>(10)

/**
 * Official Drawork 3D Companion Mascot — "哑光陶瓷小灯灵" (Matte Ceramic Desk Lantern-Bot).
 * - Uses 8 real museum-grade 3D studio renders (`dra_bot_idle`, `thinking`, `sentinel`, `sleepy`,
 *   `notif`, `coding`, `web`, `happy`) with seamless rounded porcelain medallion framing.
 * - Supports user's AI-generated custom 4-pose mascot folder (`customMascotDir`) or uploaded photo (`avatarPath`).
 * - Decodes unscaled studio portraits with [FilterQuality.High] and crisp front-facing framing
 *   (zero perspective distortion or idle wobble on compact message avatars).
 */
@Composable
fun DraworkLanternBot3D(
    mood: String = "idle",
    size: Dp = 64.dp,
    seed: Int = 0,
    customMascotDir: String = "",
    customPhotoPath: String = "",
    showShadow: Boolean = true,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val density = LocalDensity.current.density

    // Resolve canonical 3D pose: exact task pose when active, rotating charmingly across poses when idle!
    val resolvedPose = remember(mood, seed) {
        when (mood.lowercase()) {
            "sentinel", "alert" -> "sentinel"
            "coding", "file" -> "coding"
            "notif", "reading", "inspecting" -> "notif"
            "web" -> "web"
            "thinking", "busy", "quota", "routine", "persona" -> "thinking"
            "sleepy" -> "sleepy"
            "happy" -> "happy"
            else -> {
                val idlePool = listOf("idle", "idle", "happy", "notif", "thinking", "web")
                idlePool[kotlin.math.abs(seed) % idlePool.size]
            }
        }
    }

    val customFile = remember(customMascotDir, resolvedPose) {
        if (customMascotDir.isBlank()) null
        else {
            val mapped = when (resolvedPose) {
                "sentinel" -> "sentinel.webp"
                "sleepy" -> "sleepy.webp"
                "coding", "notif", "web", "thinking" -> "thinking.webp"
                else -> "idle.webp"
            }
            File(customMascotDir, mapped).takeIf { it.isFile } ?: File(customMascotDir, "idle.webp").takeIf { it.isFile }
        }
    }
    val customImg = remember(customFile?.absolutePath, customPhotoPath) {
        val target = customFile ?: customPhotoPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
        target?.let {
            runCatching {
                BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val resId = remember(resolvedPose) {
        when (resolvedPose) {
            "thinking" -> R.drawable.dra_bot_thinking
            "sentinel" -> R.drawable.dra_bot_sentinel
            "sleepy" -> R.drawable.dra_bot_sleepy
            "notif" -> R.drawable.dra_bot_notif
            "coding" -> R.drawable.dra_bot_coding
            "web" -> R.drawable.dra_bot_web
            "happy" -> R.drawable.dra_bot_happy
            else -> R.drawable.dra_bot_idle
        }
    }
    val portraitImg = remember(resId, ctx) {
        draBotPortraitCache.get(resId) ?: runCatching {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            BitmapFactory.decodeResource(ctx.resources, resId, opts)?.asImageBitmap()?.also {
                draBotPortraitCache.put(resId, it)
            }
        }.getOrNull()
    }

    // Only animate gentle upright breathing float when shadow/hero card mode is enabled;
    // keep left-side message avatars strictly static, pixel-crisp, and front-facing.
    val bobOffsetPx = if (showShadow) {
        val inf = rememberInfiniteTransition(label = "bot3d_motion")
        val bob by inf.animateFloat(
            initialValue = -1.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bob"
        )
        bob * density * 0.45f
    } else {
        0f
    }

    val corner = RoundedCornerShape(size * 0.28f)
    Box(
        modifier = modifier
            .size(size)
            .let { base ->
                if (showShadow) {
                    base.graphicsLayer {
                        translationY = bobOffsetPx
                    }.shadow(
                        elevation = if (skin.dark) 6.dp else 4.dp,
                        shape = corner,
                        ambientColor = skin.shadowTint,
                        spotColor = skin.shadowTint
                    )
                } else {
                    base
                }
            }
            .clip(corner)
            .background(Color(0xFFF3F4F6))
            .border(0.6.dp, skin.hair, corner),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = Pair(customImg, portraitImg ?: resId),
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(tween(240), initialScale = 0.96f)) togetherWith fadeOut(tween(150))
            },
            label = "bot3d_pose_swap"
        ) { (cImg, fallback) ->
            when {
                cImg != null -> Image(
                    bitmap = cImg,
                    contentDescription = "Drawork companion",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    filterQuality = FilterQuality.High
                )
                fallback is ImageBitmap -> Image(
                    bitmap = fallback,
                    contentDescription = "Drawork Lantern-Bot",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    filterQuality = FilterQuality.High
                )
                else -> Image(
                    painter = painterResource(resId),
                    contentDescription = "Drawork Lantern-Bot",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center
                )
            }
        }
    }
}

/** Compatibility entry point routed cleanly to our official 3D Matte Ceramic Lantern-Bot. */
@Composable
fun DruleHandDrawnMascot(
    mood: String = "idle",
    size: Dp = 56.dp,
    seed: Int = 7,
    modifier: Modifier = Modifier
) {
    DraworkLanternBot3D(mood = mood, size = size, seed = seed, modifier = modifier)
}

/**
 * Displays the living 3D Lantern-Bot (8 states), user's AI-generated 4-pose custom mascot,
 * uploaded photo medallion, or occasional AI-authored SVG doodle from the sketchbook!
 */
@Composable
fun DruleLivingAvatarBadge(
    mood: String,
    doodles: List<DruleDoodleSketch>,
    seed: Int,
    size: Dp = 56.dp,
    customMascotDir: String = "",
    customPhotoPath: String = "",
    modifier: Modifier = Modifier
) {
    val matching = remember(doodles, mood, seed, customMascotDir, customPhotoPath) {
        if (customMascotDir.isNotBlank() || customPhotoPath.isNotBlank()) null
        else {
            val pool = doodles.filter { it.mood == mood }.ifEmpty { doodles }
            if (pool.isNotEmpty()) pool[kotlin.math.abs(seed) % pool.size] else null
        }
    }
    if (matching != null && matching.svgMarkup.contains("<svg", ignoreCase = true)) {
        val skin = LocalSkin.current
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.28f))
                .background(skin.surfaceSolid)
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            DruleInlineSvgBox(svg = matching.svgMarkup, dark = skin.dark, modifier = Modifier.fillMaxSize())
        }
    } else {
        DraworkLanternBot3D(
            mood = mood,
            size = size,
            seed = seed,
            customMascotDir = customMascotDir,
            customPhotoPath = customPhotoPath,
            modifier = modifier
        )
    }
}

@Composable
private fun DruleInlineSvgBox(svg: String, dark: Boolean, modifier: Modifier = Modifier) {
    val fg = if (dark) "#F3F5F8" else "#11151B"
    val safeSvg = remember(svg) {
        svg.replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\bon\w+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""", RegexOption.IGNORE_CASE), "")
    }
    val html = remember(safeSvg, dark) {
        """<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:;"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;padding:0;background:transparent;display:flex;align-items:center;justify-content:center;width:100%;height:100%;color:$fg;overflow:hidden;}svg{max-width:100%;max-height:100%;}</style>
</head><body>$safeSvg</body></html>"""
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.allowFileAccessFromFileURLs = false
                settings.allowUniversalAccessFromFileURLs = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean = true
                    override fun shouldInterceptRequest(view: WebView?, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? =
                        android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
                }
            }
        },
        update = { wv ->
            if (wv.tag != html) {
                wv.tag = html
                wv.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { wv ->
            runCatching {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.destroy()
            }
        }
    )
}

/** Playful animated thinking card replacing raw `druleStreamingReasoning` inside Drule feed. */
@Composable
fun DrulePlayfulThinkingBubble(
    mood: String,
    seed: Int,
    zh: Boolean,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(mood) {
        while (true) {
            delay(2600L)
            tick++
        }
    }
    val phrase = remember(mood, tick, zh) { DrulePlayfulCopy.pickWorkingPhrase(zh, mood, tick) }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(skin.glassInset)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        DruleHandDrawnMascot(mood = if (mood == "idle") "thinking" else mood, size = 34.dp, seed = seed + tick)
        AnimatedContent(
            targetState = phrase,
            transitionSpec = {
                (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 2 })
                    .togetherWith(fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 })
            },
            label = "playful_status"
        ) { p ->
            Txt(p, style = T.microBold, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Sandboxed inline renderer for free-form assistant-authored ` ```drule-view ` SVG/HTML cards.
 * - Seamlessly integrates into Drawork Porcelain/Obsidian Liquid Glass v3 (overrides raw green accents,
 *   eliminates clunky double-box seams).
 * - Dynamically auto-fits WebView `contentHeight` (clamped `120..620dp` with smooth spring growth)
 *   so cards never get clipped awkwardly mid-sentence.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DruleCustomViewCard(
    card: DruleCard.CustomViewCard,
    zh: Boolean,
    onOpenFull: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val density = LocalDensity.current.density
    val shape = RoundedCornerShape(22.dp)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    val bgHex = if (skin.dark) "#141820" else "#FFFFFF"
    val fgHex = if (skin.dark) "#EEF2F7" else "#11151B"
    val subHex = if (skin.dark) "#94A3B8" else "#64748B"
    val lineHex = if (skin.dark) "rgba(255,255,255,0.08)" else "rgba(15,23,42,0.08)"
    val insetHex = if (skin.dark) "rgba(255,255,255,0.04)" else "rgba(241,245,249,0.72)"
    val accentHex = if (skin.dark) "#CBD5E1" else "#1E293B"
    val cspMeta = if (card.kind == "svg") {
        """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:;">"""
    } else {
        """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:;">"""
    }

    val glassCss = remember(skin.dark) {
        """
:root{color-scheme:${if (skin.dark) "dark" else "light"};--bg:$bgHex;--fg:$fgHex;--sub:$subHex;--line:$lineHex;--inset:$insetHex;--accent:$accentHex;}
*{box-sizing:border-box;}
html,body{margin:0;padding:12px 14px 14px;background:$bgHex !important;color:$fgHex !important;font-family:-apple-system,BlinkMacSystemFont,'PingFang SC','Segoe UI',sans-serif;line-height:1.48;-webkit-font-smoothing:antialiased;overflow-x:hidden;}
svg{max-width:100%;height:auto;display:block;margin:0 auto;}
[style*="#16a34a"],[style*="#15803d"],[style*="#22c55e"],[style*="#00a86b"],[style*="rgb(22, 163, 74)"],[style*="rgb(34, 197, 94)"]{color:$accentHex !important;border-color:$accentHex !important;}
[style*="background:#16a34a"],[style*="background: #16a34a"],[style*="background:#22c55e"],[style*="background-color:#16a34a"],[style*="background-color:#22c55e"]{background:$accentHex !important;color:#FFFFFF !important;}
[style*="border-left"][style*="green"],[style*="border-left"][style*="#16a34a"],[style*="border-left"][style*="#22c55e"]{border-left-color:$accentHex !important;}
""".trimIndent()
    }

    val htmlDoc = remember(card.code, card.kind, glassCss, cspMeta) {
        val baseCode = if (card.kind == "svg") {
            card.code.replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\bon\w+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""", RegexOption.IGNORE_CASE), "")
        } else card.code
        if (card.kind == "html" && baseCode.contains("<html", ignoreCase = true)) {
            val injected = "$cspMeta<style id=\"dra-glass\">$glassCss</style>"
            if (baseCode.contains("</head>", ignoreCase = true)) {
                baseCode.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$injected</head>")
            } else injected + baseCode
        } else {
            """<!doctype html><html><head><meta charset="utf-8">$cspMeta<meta name="viewport" content="width=device-width,initial-scale=1"><style>$glassCss</style></head><body>$baseCode</body></html>"""
        }
    }

    val maxCardHeightDp = 520
    var measuredDp by remember(card.id, htmlDoc) {
        mutableIntStateOf(card.heightDp.coerceIn(140, maxCardHeightDp))
    }
    var overflows by remember(card.id, htmlDoc) { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 8.dp else 5.dp, shape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.85.dp, rim)
    ) {
        Column(modifier = Modifier.animateContentSize(spring(dampingRatio = 0.88f, stiffness = 320f))) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(skin.glassInset)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Lu.Sparkles, contentDescription = null, tint = skin.sub, modifier = Modifier.size(13.dp))
                Txt(
                    value = card.title.ifBlank { if (zh) "可视化摘要" else "Summary view" },
                    style = T.microBold,
                    color = skin.ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    onClick = onOpenFull,
                    shape = RoundedCornerShape(99.dp),
                    color = skin.surfaceSolid.copy(alpha = if (skin.dark) 0.85f else 0.92f),
                    border = BorderStroke(0.65.dp, skin.hair)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Lu.Maximize2, contentDescription = null, tint = skin.sub, modifier = Modifier.size(11.dp))
                        Txt(if (zh) "放大" else "Expand", style = T.nano.copy(fontWeight = FontWeight.Medium), color = skin.sub)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(measuredDp.dp)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        // Inline preview card passes ALL touches straight through to Compose `LazyColumn`
                        // so vertical scrolling inside Drule is NEVER blocked by a tall WebView!
                        object : WebView(ctx) {
                            override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean = false
                        }.apply {
                            setBackgroundColor(if (skin.dark) AndroidColor.parseColor("#141820") else AndroidColor.WHITE)
                            settings.javaScriptEnabled = card.kind != "svg"
                            settings.domStorageEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.allowFileAccessFromFileURLs = false
                            settings.allowUniversalAccessFromFileURLs = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                            isVerticalScrollBarEnabled = false
                            isHorizontalScrollBarEnabled = false
                            overScrollMode = android.view.View.OVER_SCROLL_NEVER
                            webViewClient = object : android.webkit.WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: android.webkit.WebResourceRequest?
                                ): Boolean = true

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: android.webkit.WebResourceRequest?
                                ): android.webkit.WebResourceResponse? =
                                    android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: android.webkit.RenderProcessGoneDetail?
                                ): Boolean = true

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    val wv = view ?: return
                                    val syncHeight = {
                                        val hPx = wv.contentHeight * (if (wv.scale > 0f) wv.scale else density)
                                        val rawDp = (hPx / density).toInt()
                                        if (rawDp in 60..2800) {
                                            overflows = rawDp > maxCardHeightDp
                                            measuredDp = rawDp.coerceIn(120, maxCardHeightDp)
                                        }
                                    }
                                    wv.postDelayed({ syncHeight() }, 120L)
                                    wv.postDelayed({ syncHeight() }, 420L)
                                }
                            }
                        }
                    },
                    update = { wv ->
                        if (wv.tag != htmlDoc) {
                            wv.tag = htmlDoc
                            wv.loadDataWithBaseURL(null, htmlDoc, "text/html", "utf-8", null)
                        }
                    },
                    onRelease = { wv ->
                        runCatching {
                            wv.stopLoading()
                            wv.loadUrl("about:blank")
                            wv.destroy()
                        }
                    }
                )
                // Transparent tap overlay: drags flow directly to LazyColumn; taps open full scrollable view!
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = onOpenFull
                        )
                )
                if (overflows) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(54.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, skin.surfaceSolid.copy(alpha = 0.94f), skin.surfaceSolid)
                                )
                            )
                            .clickable { onOpenFull() },
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Txt(
                            value = if (zh) "点此放大查看完整内容" else "Tap to expand full card",
                            style = T.nano.copy(fontWeight = FontWeight.SemiBold),
                            color = skin.sub,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Compact monochrome Liquid Glass Beta tag used consistently on Drule & Group Chat surfaces. */
@Composable
fun BetaTag(modifier: Modifier = Modifier, label: String = "Beta") {
    val skin = LocalSkin.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(99.dp),
        color = skin.glassInset,
        border = BorderStroke(0.65.dp, skin.hair)
    ) {
        Txt(
            value = label,
            style = T.nano.copy(
                fontSize = 8.4.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.35.sp
            ),
            color = skin.sub,
            modifier = Modifier.padding(horizontal = 5.5.dp, vertical = 1.5.dp),
            maxLines = 1
        )
    }
}

/**
 * Reusable compact 5-hour + weekly quota dual-window progress bar component
 * shared across Model Picker, BackendsScreen, Group Chat member cards, and Drule Compute tab.
 */
@Composable
fun QuotaWindowsStrip(
    state: BackendClientState?,
    fallbackLabel: String,
    zh: Boolean,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val has5h = (state?.quota5hLeftPct ?: -1) >= 0
    val has7d = (state?.quota7dLeftPct ?: -1) >= 0
    if (state?.signedIn == true && (has5h || has7d)) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (state.quotaPlan.isNotBlank()) {
                Txt(state.quotaPlan, style = T.nano.copy(fontSize = 10.sp), color = skin.faint)
            }
            if (has5h) {
                QuotaSingleMeter(
                    label = if (zh) "5 小时额度" else "5h window",
                    leftPct = state.quota5hLeftPct,
                    resetText = state.quota5hReset,
                    zh = zh
                )
            }
            if (has7d) {
                val resetDays = Regex("""^(\d+)d""").find(state.quota7dReset)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val isMonthly = resetDays > 7
                QuotaSingleMeter(
                    label = when {
                        isMonthly && zh -> "月额度"
                        isMonthly -> "Monthly window"
                        zh -> "周额度"
                        else -> "Weekly window"
                    },
                    leftPct = state.quota7dLeftPct,
                    resetText = state.quota7dReset,
                    zh = zh
                )
            }
        }
    } else {
        Txt(
            value = fallbackLabel,
            style = T.microBold.copy(fontFeatureSettings = "tnum"),
            color = skin.sub,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    }
}

@Composable
private fun QuotaSingleMeter(
    label: String,
    leftPct: Int,
    resetText: String,
    zh: Boolean
) {
    val skin = LocalSkin.current
    val clamped = leftPct.coerceIn(0, 100)
    val frac by animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "quota_bar"
    )
    val barColor = if (clamped <= 15) skin.warn else skin.ink
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Txt(label, style = T.nano.copy(fontSize = 10.2.sp, fontWeight = FontWeight.Medium), color = skin.sub)
            val tail = if (resetText.isNotBlank()) (if (zh) " · ${resetText}后重置" else " · resets $resetText") else ""
            Txt("$clamped%$tail", style = T.nano.copy(fontSize = 10.4.sp, fontFeatureSettings = "tnum"), color = if (clamped <= 15) skin.warn else skin.ink)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(skin.glassInset)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(frac.coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(99.dp))
                    .background(barColor)
            )
        }
    }
}
