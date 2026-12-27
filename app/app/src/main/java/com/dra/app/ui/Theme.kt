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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Exact 1:1 token translation of `drawork_liquid_v3_studio.html` (霜白墨玉 Liquid Glass v3)
 * with ALL green/teal tints removed per user request ("但是不要绿色"):
 * - Day: `#F3F4F6` porcelain canvas + subtle silver-mist washes + translucent frosted white islands
 *        + pure Obsidian Ink `#12161C` buttons/bubbles/checks/active dots (0% green, 0% teal, 0% Gemini blue/purple).
 * - Night: `#0C0E12` obsidian canvas + smoked glass islands + Frost White `#F3F5F8` buttons/bubbles/checks.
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
    val on: Color,
    // Liquid Glass v3 extensions (monochrome, zero green)
    val glass: Color,
    val glassStrong: Color,
    val glassInset: Color,
    val glassRimTop: Color,
    val glassRimBottom: Color,
    val sheetBg: Color,
    val surfaceSolid: Color,
    val activeRow: Color,
    val fold: Color,
    val foldInk: Color,
    val foldSoft: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val ctaStart: Color,
    val ctaEnd: Color,
    val sendStart: Color,
    val sendEnd: Color,
    val shadowTint: Color,
    val userBubble: Color,
    val userInk: Color,
    val codeBg: Color,
    val codeInk: Color,
    val scrim: Color,
    val washBlue: Color,
    val washAqua: Color,
    val washLavender: Color
)

/** Exact corner-radius hierarchy matching `drawork_liquid_v3_studio.html`. */
object DraRadii {
    val drawer = 28.dp
    val sheet = 30.dp
    val dock = 26.dp
    val hero = 24.dp
    val card = 22.dp
    val btn = 15.dp
    val item = 14.dp
    val input = 14.dp
    val icon = 12.dp
    val tag = 7.dp
    val pill = 999.dp
}

val DaySkin = Skin(
    dark = false,
    paper = Color(0xFFF3F4F6),
    card = Color(0xBDFFFFFF),       // rgba(255,255,255,0.74)
    card2 = Color(0x0F11151B),      // rgba(17,21,27,0.058) tag-bg
    quote = Color(0x9EFFFFFF),
    ink = Color(0xFF11151B),
    ink2 = Color(0xFF2E343F),
    sub = Color(0xFF626B79),
    faint = Color(0xFF9098A6),
    hair = Color(0x100F1319),
    hair2 = Color(0x1A0F1319),
    accent = Color(0xFF181D26),     // Monochrome obsidian ink (zero green/teal!)
    accentSoft = Color(0x1212161C), // Subtle charcoal glass tint
    ok = Color(0xFF181D26),         // Zero green per user instruction
    bad = Color(0xFFC43131),
    warn = Color(0xFFA85B0A),
    band = Color(0xFF12161C),
    bandInk = Color(0xFFFFFFFF),
    btn = Color(0xFF12161C),
    on = Color(0xFFFFFFFF),
    glass = Color(0xBDFFFFFF),       // rgba(255,255,255,0.74)
    glassStrong = Color(0xE3FFFFFF), // rgba(255,255,255,0.89)
    glassInset = Color(0x0C11151B),  // rgba(17,21,27,0.048)
    glassRimTop = Color(0xFAFFFFFF), // rgba(255,255,255,0.98)
    glassRimBottom = Color(0x0811151B),
    sheetBg = Color(0xFFF4F5F7),     // Solid opaque frosted porcelain (zero text bleed!)
    surfaceSolid = Color(0xFFFCFCFE),// Opaque frost surface for shadow-casting cards/pills (zero shadow bleed!)
    activeRow = Color(0xFFFFFFFF),   // Pure white lifted pill
    fold = Color(0xFF12161C),        // Obsidian ink replacing teal #08C2C7
    foldInk = Color(0xFF11151B),
    foldSoft = Color(0x1212161C),
    heroStart = Color(0xFFFFFFFF),   // Pure opaque porcelain sheen (zero shadow/mint bleed!)
    heroEnd = Color(0xFFECEFF3),
    ctaStart = Color(0xFF12161C),
    ctaEnd = Color(0xFF12161C),
    sendStart = Color(0xFF12161C),
    sendEnd = Color(0xFF12161C),
    shadowTint = Color(0x140F1319),  // Soft neutral porcelain shadow
    userBubble = Color(0xFF14181F),
    userInk = Color(0xFFFFFFFF),
    codeBg = Color(0xFF12151B),
    codeInk = Color(0xFFE6EAF0),
    scrim = Color(0x1F0F1319),
    washBlue = Color(0x66FFFFFF),    // Neutral white studio highlight (top-left)
    washAqua = Color(0x2894A3B8),    // Neutral cool silver mist (top-right, zero green!)
    washLavender = Color(0x3DB0B8C4) // Neutral slate mist (bottom-left)
)

val NightSkin = Skin(
    dark = true,
    paper = Color(0xFF0C0E12),
    card = Color(0xB8181B21),        // rgba(24,27,33,0.72)
    card2 = Color(0x14FFFFFF),       // rgba(255,255,255,0.08)
    quote = Color(0xFF181C23),
    ink = Color(0xFFF3F5F8),
    ink2 = Color(0xFFD2D7E0),
    sub = Color(0xFF8E97A6),
    faint = Color(0xFF616B79),
    hair = Color(0x14FFFFFF),
    hair2 = Color(0x24FFFFFF),
    accent = Color(0xFFE5E9F0),      // Monochrome frost-silver (zero green/teal!)
    accentSoft = Color(0x1EFFFFFF),
    ok = Color(0xFFF3F5F8),          // Zero green per user instruction
    bad = Color(0xFFF27878),
    warn = Color(0xFFF0B660),
    band = Color(0xFFF3F5F8),
    bandInk = Color(0xFF0D1015),
    btn = Color(0xFFF3F5F8),
    on = Color(0xFF0D1015),
    glass = Color(0xB8181B21),       // rgba(24,27,33,0.72)
    glassStrong = Color(0xE01E222A), // rgba(30,34,42,0.88)
    glassInset = Color(0x10FFFFFF),  // rgba(255,255,255,0.062)
    glassRimTop = Color(0x1CFFFFFF), // rgba(255,255,255,0.11)
    glassRimBottom = Color(0x06FFFFFF),
    sheetBg = Color(0xFF161920),     // Solid opaque smoked obsidian (zero text bleed!)
    surfaceSolid = Color(0xFF181C23),// Opaque smoked surface for shadow-casting cards/pills (zero shadow bleed!)
    activeRow = Color(0xFF242934),   // Solid lifted smoked pill (zero shadow bleed!)
    fold = Color(0xFFF3F5F8),        // Frost white replacing teal #12D2D8
    foldInk = Color(0xFFF3F5F8),
    foldSoft = Color(0x1AFFFFFF),
    heroStart = Color(0xFF232730),   // Opaque smoked obsidian hero (zero shadow/green bleed!)
    heroEnd = Color(0xFF181C22),
    ctaStart = Color(0xFFF3F5F8),
    ctaEnd = Color(0xFFF3F5F8),
    sendStart = Color(0xFFF3F5F8),
    sendEnd = Color(0xFFF3F5F8),
    shadowTint = Color(0x66000000),
    userBubble = Color(0xFFF1F3F6),
    userInk = Color(0xFF0F1218),
    codeBg = Color(0xFF07090C),
    codeInk = Color(0xFFE2E7EE),
    scrim = Color(0x7A040609),
    washBlue = Color(0x0DFFFFFF),    // Faint neutral highlight (top-left)
    washAqua = Color(0x14CBD5E1),    // Faint silver mist (top-right, zero green!)
    washLavender = Color(0x0CFFFFFF) // Faint bottom mist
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

object T {
    private val s: Float @Composable get() = LocalTextScale.current

    val display: TextStyle @Composable get() = TextStyle(fontSize = (29f * s).sp, fontWeight = FontWeight.ExtraBold, lineHeight = (34f * s).sp, letterSpacing = (-1.1).sp)
    val title: TextStyle @Composable get() = TextStyle(fontSize = (18.5f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (24f * s).sp, letterSpacing = (-0.35).sp)
    val h2: TextStyle @Composable get() = TextStyle(fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (21f * s).sp, letterSpacing = (-0.25).sp)
    val h3: TextStyle @Composable get() = TextStyle(fontSize = (14.2f * s).sp, fontWeight = FontWeight.SemiBold, lineHeight = (20f * s).sp)
    val body: TextStyle @Composable get() = TextStyle(fontSize = (13.5f * s).sp, fontWeight = FontWeight.Normal, lineHeight = (20.5f * s).sp)
    val bodyBold: TextStyle @Composable get() = TextStyle(fontSize = (13.5f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (20f * s).sp)
    val cap: TextStyle @Composable get() = TextStyle(fontSize = (12.2f * s).sp, fontWeight = FontWeight.Normal, lineHeight = (17f * s).sp)
    val capBold: TextStyle @Composable get() = TextStyle(fontSize = (12.2f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (17f * s).sp)
    val micro: TextStyle @Composable get() = TextStyle(fontSize = (11f * s).sp, fontWeight = FontWeight.Medium, lineHeight = (15f * s).sp)
    val microBold: TextStyle @Composable get() = TextStyle(fontSize = (11f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (15f * s).sp)
    val nano: TextStyle @Composable get() = TextStyle(fontSize = (9.6f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (13f * s).sp)
    val mono: TextStyle @Composable get() = TextStyle(fontFamily = FontFamily.Monospace, fontSize = (11.5f * s).sp, lineHeight = (17f * s).sp)
    val monoBold: TextStyle @Composable get() = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = (11.5f * s).sp, lineHeight = (17f * s).sp)
    val heroNum: TextStyle @Composable get() = TextStyle(fontSize = (28f * s).sp, fontWeight = FontWeight.Bold, lineHeight = (34f * s).sp, letterSpacing = (-0.5).sp)
}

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
            android.content.res.Resources.getSystem().configuration.locales.get(0)
        }.getOrNull() ?: runCatching {
            val cfg = (ctx ?: appCtx)?.resources?.configuration
            cfg?.locales?.get(0)
        }.getOrNull() ?: java.util.Locale.getDefault()
        return if (locale.language.startsWith("zh", ignoreCase = true)) "zh" else "en"
    }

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
            primary = skin.fold,
            onPrimary = Color.White,
            primaryContainer = skin.foldSoft,
            onPrimaryContainer = skin.ink,
            secondary = skin.ink2,
            onSecondary = skin.paper,
            secondaryContainer = skin.card2,
            onSecondaryContainer = skin.ink,
            background = skin.paper,
            onBackground = skin.ink,
            surface = skin.sheetBg,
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
            onPrimary = Color.White,
            primaryContainer = skin.accentSoft,
            onPrimaryContainer = skin.ink,
            secondary = skin.ink2,
            onSecondary = Color.White,
            secondaryContainer = skin.card2,
            onSecondaryContainer = skin.ink,
            background = skin.paper,
            onBackground = skin.ink,
            surface = skin.sheetBg,
            onSurface = skin.ink,
            surfaceVariant = skin.card2,
            onSurfaceVariant = skin.sub,
            outline = skin.hair2,
            outlineVariant = skin.hair,
            error = skin.bad,
            onError = Color.White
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
