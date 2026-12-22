package com.dra.app.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Exact Warm Paper (Day) and Warm Black (Night) color tokens from `mockups/v5/base.css`.
 */
data class Skin(
    val dark: Boolean,
    val paper: Color,
    val card: Color,
    val card2: Color,
    val quote: Color,
    val ink: Color,
    val ink2: Color,
    val sub: Color,
    val faint: Color,
    val hair: Color,
    val hair2: Color,
    val accent: Color,
    val accentSoft: Color,
    val ok: Color,
    val bad: Color,
    val warn: Color,
    val band: Color,
    val bandInk: Color,
    val btn: Color,
    val on: Color
)

val DaySkin = Skin(
    dark = false,
    paper = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    card2 = Color(0xFFF4F5F7),
    quote = Color(0xFFF1F2F5),
    ink = Color(0xFF111111),
    ink2 = Color(0xFF27272A),
    sub = Color(0xFF555D6A),
    faint = Color(0xFF68707D),
    hair = Color(0xFFE5E7EB),
    hair2 = Color(0xFFD1D5DB),
    accent = Color(0xFF111111),
    accentSoft = Color(0xFFF1F2F5),
    ok = Color(0xFF15803D),
    bad = Color(0xFFDC2626),
    warn = Color(0xFFB45309),
    band = Color(0xFF111111),
    bandInk = Color(0xFFFFFFFF),
    btn = Color(0xFF111111),
    on = Color(0xFFFFFFFF)
)

val NightSkin = Skin(
    dark = true,
    paper = Color(0xFF0E0E10),
    card = Color(0xFF18191C),
    card2 = Color(0xFF222429),
    quote = Color(0xFF25272D),
    ink = Color(0xFFF9FAFB),
    ink2 = Color(0xFFD1D5DB),
    sub = Color(0xFFA6AEBA),
    faint = Color(0xFF9199A6),
    hair = Color(0xFF26282E),
    hair2 = Color(0xFF353841),
    accent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFF25272D),
    ok = Color(0xFF4ADE80),
    bad = Color(0xFFF87171),
    warn = Color(0xFFFBBF24),
    band = Color(0xFF1C1D22),
    bandInk = Color(0xFFFFFFFF),
    btn = Color(0xFFFFFFFF),
    on = Color(0xFF111111)
)

@Composable
fun skinOf(appearMode: String): Skin {
    val isDark = when (appearMode) {
        "night" -> true
        "day" -> false
        else -> isSystemInDarkTheme()
    }
    return if (isDark) NightSkin else DaySkin
}

val LocalSkin = staticCompositionLocalOf { DaySkin }
val LocalLang = staticCompositionLocalOf { "zh" }
val LocalTextScale = staticCompositionLocalOf { 1f }

/**
 * Typography scale matching v5 proportions, dynamically multiplied by S / M / L user text scale.
 */
object T {
    private val s: Float @Composable get() = LocalTextScale.current

    val display: TextStyle @Composable get() = TextStyle(fontSize = (26f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (33f * s).sp, letterSpacing = (-0.7).sp)
    val title: TextStyle @Composable get() = TextStyle(fontSize = (18f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (24f * s).sp, letterSpacing = (-0.3).sp)
    val h2: TextStyle @Composable get() = TextStyle(fontSize = (16f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (22f * s).sp)
    val h3: TextStyle @Composable get() = TextStyle(fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (20f * s).sp)
    val body: TextStyle @Composable get() = TextStyle(fontSize = (14f * s).sp, fontWeight = FontWeight.Normal, lineHeight = (20.5f * s).sp)
    val bodyBold: TextStyle @Composable get() = TextStyle(fontSize = (14f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (20f * s).sp)
    val cap: TextStyle @Composable get() = TextStyle(fontSize = (12.5f * s).sp, fontWeight = FontWeight.Normal, lineHeight = (17.5f * s).sp)
    val capBold: TextStyle @Composable get() = TextStyle(fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (17.5f * s).sp)
    val micro: TextStyle @Composable get() = TextStyle(fontSize = (11f * s).sp, fontWeight = FontWeight.Medium, lineHeight = (15f * s).sp)
    val microBold: TextStyle @Composable get() = TextStyle(fontSize = (11f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (15f * s).sp)
    val nano: TextStyle @Composable get() = TextStyle(fontSize = (9.5f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (13f * s).sp)
    val mono: TextStyle @Composable get() = TextStyle(fontFamily = FontFamily.Monospace, fontSize = (12f * s).sp, lineHeight = (17f * s).sp)
    val monoBold: TextStyle @Composable get() = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = (12f * s).sp, lineHeight = (17f * s).sp)
    val heroNum: TextStyle @Composable get() = TextStyle(fontSize = (28f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (34f * s).sp, letterSpacing = (-0.5).sp)
}

/**
 * Persistent UI preferences (`appear`: day/night/auto, `lang`: zh/en, `textScale`: S/M/L).
 */
object S {
    private const val PREF = "dra_ui_prefs"
    private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    private fun sp(ctx: Context? = appCtx) =
        (ctx ?: appCtx)?.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun appear(ctx: Context? = appCtx): String = sp(ctx)?.getString("appear", "auto") ?: "auto"
    fun setAppear(ctx: Context, mode: String) { sp(ctx)?.edit()?.putString("appear", mode)?.apply() }

    fun systemLang(ctx: Context? = appCtx): String {
        val locale = runCatching {
            val cfg = (ctx ?: appCtx)?.resources?.configuration
            cfg?.locales?.get(0) ?: java.util.Locale.getDefault()
        }.getOrDefault(java.util.Locale.getDefault())
        return if (locale.language.startsWith("zh", ignoreCase = true)) "zh" else "en"
    }

    /** `"auto"` (follow system locale), `"zh"`, or `"en"`. */
    fun langMode(ctx: Context? = appCtx): String {
        val prefs = sp(ctx) ?: return "auto"
        val explicit = prefs.getString("lang_mode", null)
        if (!explicit.isNullOrBlank()) return explicit
        val legacy = prefs.getString("lang", null)
        return when (legacy) {
            "zh", "en", "auto" -> legacy
            else -> "auto"
        }
    }

    fun setLangMode(ctx: Context, mode: String) {
        val norm = when (mode.trim().lowercase()) {
            "zh", "en" -> mode.trim().lowercase()
            else -> "auto"
        }
        sp(ctx)?.edit()?.putString("lang_mode", norm)?.apply()
    }

    fun lang(ctx: Context? = appCtx): String = when (langMode(ctx)) {
        "zh" -> "zh"
        "en" -> "en"
        else -> systemLang(ctx)
    }

    fun isZh(ctx: Context? = appCtx): Boolean = lang(ctx) != "en"

    fun setLang(ctx: Context, lang: String) {
        setLangMode(ctx, lang)
    }

    fun scaleKey(ctx: Context? = appCtx): String = sp(ctx)?.getString("scale", "M") ?: "M"
    fun setScaleKey(ctx: Context, k: String) { sp(ctx)?.edit()?.putString("scale", k)?.apply() }

    fun scaleFactor(k: String): Float = when (k) {
        "S" -> 0.90f
        "L" -> 1.12f
        else -> 1.00f
    }
}

@Composable
fun DraTheme(
    skin: Skin,
    lang: String,
    textScale: Float,
    content: @Composable () -> Unit
) {
    val colorScheme = if (skin.dark) {
        darkColorScheme(
            primary = skin.accent,
            onPrimary = skin.on,
            primaryContainer = skin.accentSoft,
            onPrimaryContainer = skin.ink,
            secondary = skin.ink2,
            onSecondary = skin.paper,
            secondaryContainer = skin.card2,
            onSecondaryContainer = skin.ink,
            background = skin.paper,
            onBackground = skin.ink,
            surface = skin.card,
            onSurface = skin.ink,
            surfaceVariant = skin.card2,
            onSurfaceVariant = skin.sub,
            outline = skin.hair2,
            outlineVariant = skin.hair,
            error = skin.bad,
            onError = Color(0xFF111111)
        )
    } else {
        lightColorScheme(
            primary = skin.accent,
            onPrimary = skin.on,
            primaryContainer = skin.accentSoft,
            onPrimaryContainer = skin.ink,
            secondary = skin.ink2,
            onSecondary = skin.on,
            secondaryContainer = skin.card2,
            onSecondaryContainer = skin.ink,
            background = skin.paper,
            onBackground = skin.ink,
            surface = skin.card,
            onSurface = skin.ink,
            surfaceVariant = skin.card2,
            onSurfaceVariant = skin.sub,
            outline = skin.hair2,
            outlineVariant = skin.hair,
            error = skin.bad,
            onError = Color(0xFFFFFFFF)
        )
    }
    CompositionLocalProvider(
        LocalSkin provides skin,
        LocalLang provides lang,
        LocalTextScale provides textScale
    ) {
        MaterialTheme(colorScheme = colorScheme) {
            content()
        }
    }
}
