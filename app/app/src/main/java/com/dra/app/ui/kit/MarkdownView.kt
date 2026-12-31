package com.dra.app.ui.kit

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dra.app.harness.GlobalKernelSettings
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T

private val MD_LINK_STRIP_RE = Regex("\\[([^\\]]+)]\\([^)]+\\)")
private val MD_TABLE_SEP_MULTI_RE = Regex("^\\|?(?:\\s*:?-{2,}:?\\s*\\|)+\\s*:?-{2,}:?\\s*\\|?$")
private val MD_TABLE_SEP_SINGLE_RE = Regex("^\\|\\s*:?-{2,}:?\\s*\\|$")
private val LATEX_FRAC_RE = Regex("""\\frac\{([^{}]+)\}\{([^{}]+)\}""")
private val LATEX_SQRT_RE = Regex("""\\sqrt\{([^{}]+)\}""")
private val LATEX_SUP_RE = Regex("""\^\{([^{}]+)\}|\^([0-9ni+-])""")
private val LATEX_SUB_RE = Regex("""_\{([^{}]+)\}|_([0-9ijnk])""")
private val LATEX_TEXT_RE = Regex("""\\(?:text|mathrm|mathbf)\{([^{}]+)\}""")
private val MULTI_SPACE_RE = Regex("\\s+")
private val MD_DIVIDER_RE = Regex("^([-*_])\\s*\\1\\s*\\1+[\\s\\-*_]*$")
private val MD_HEADING_RE = Regex("^(#{1,6})\\s+(.+)$")
private val MD_TASK_RE = Regex("^[-*+]\\s+\\[([ xX])\\]\\s+(.+)$")
private val MD_UL_RE = Regex("^[-*+]\\s+(.+)$")
private val MD_OL_RE = Regex("^(\\d+[.)])\\s+(.+)$")
private val LATEX_SYMBOLS = listOf(
    "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ", "\\epsilon" to "ε",
    "\\theta" to "θ", "\\lambda" to "λ", "\\mu" to "μ", "\\pi" to "π", "\\sigma" to "σ",
    "\\tau" to "τ", "\\phi" to "φ", "\\omega" to "ω", "\\Delta" to "Δ", "\\Sigma" to "Σ",
    "\\Omega" to "Ω", "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\infty" to "∞",
    "\\partial" to "∂", "\\nabla" to "∇", "\\pm" to "±", "\\mp" to "∓", "\\times" to "×",
    "\\div" to "÷", "\\cdot" to "·", "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥",
    "\\ge" to "≥", "\\neq" to "≠", "\\ne" to "≠", "\\approx" to "≈", "\\equiv" to "≡",
    "\\in" to "∈", "\\notin" to "∉", "\\subset" to "⊂", "\\subseteq" to "⊆",
    "\\cup" to "∪", "\\cap" to "∩", "\\forall" to "∀", "\\exists" to "∃",
    "\\rightarrow" to "→", "\\to" to "→", "\\leftarrow" to "←", "\\Rightarrow" to "⇒",
    "\\Leftrightarrow" to "⇔", "\\ldots" to "…", "\\cdots" to "⋯", "\\left" to "", "\\right" to ""
)
private val LATEX_SUP_MAP = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵',
    '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹', '+' to '⁺', '-' to '⁻', 'n' to 'ⁿ', 'i' to 'ⁱ'
)
private val LATEX_SUB_MAP = mapOf(
    '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅',
    '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉', 'i' to 'ᵢ', 'j' to 'ⱼ', 'n' to 'ₙ', 'k' to 'ₖ'
)

/**
 * Strips inline Markdown markers for accurate visual cell-width measurement.
 */
internal fun stripInlineMarkdownForWidth(raw: String): String {
    var s = raw.trim()
    s = MD_LINK_STRIP_RE.replace(s, "$1")
    s = s.replace("**", "").replace("~~", "").replace("`", "")
    return s.trim()
}

/**
 * Computes exact per-column widths (in dp) across table headers and all body rows
 * so header cells and data cells stay strictly aligned in Compose horizontal-scroll tables.
 */
internal fun computeTableColumnWidthsDp(
    headers: List<String>,
    rows: List<List<String>>,
    colCount: Int,
    compact: Boolean = false
): List<Int> {
    val cols = colCount.coerceAtLeast(1)
    val minDp = if (compact) 68 else 78
    val maxDp = if (compact) 210 else 244
    val charDp = if (compact) 7.2f else 8.0f
    val padDp = if (compact) 22f else 28f

    fun visualUnits(cell: String): Float {
        val clean = stripInlineMarkdownForWidth(cell)
        var units = 0f
        for (ch in clean) {
            units += when {
                ch.code in 0x2E80..0x9FFF || ch.code in 0xF900..0xFAFF || ch.code in 0xFF00..0xFFEF -> 1.85f
                ch.isUpperCase() -> 1.15f
                else -> 1.0f
            }
        }
        return units
    }

    return List(cols) { c ->
        var maxUnits = visualUnits(headers.getOrNull(c).orEmpty()) * 1.08f
        for (row in rows) {
            val u = visualUnits(row.getOrNull(c).orEmpty())
            if (u > maxUnits) maxUnits = u
        }
        (maxUnits * charDp + padDp).toInt().coerceIn(minDp, maxDp)
    }
}

private fun splitMarkdownTableRow(raw: String): List<String> {
    val trimmed = raw.trim().removePrefix("|").removeSuffix("|")
    val out = ArrayList<String>()
    val cur = StringBuilder()
    var i = 0
    while (i < trimmed.length) {
        if (trimmed[i] == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
            cur.append('|')
            i += 2
        } else if (trimmed[i] == '|') {
            out.add(cur.toString().trim())
            cur.clear()
            i++
        } else {
            cur.append(trimmed[i])
            i++
        }
    }
    out.add(cur.toString().trim())
    return out
}

private fun isTableSeparatorLine(line: String): Boolean {
    val t = line.trim()
    if (!t.contains("-")) return false
    return MD_TABLE_SEP_MULTI_RE.matches(t) || MD_TABLE_SEP_SINGLE_RE.matches(t)
}

/**
 * Converts common LaTeX math expressions into clean, crisp Unicode mathematical typography
 * so inline `$...$` and display `$$...$$` formulas render instantaneously at 60fps in Compose.
 */
internal fun formatLatexToUnicode(raw: String): String {
    var s = raw.trim()
    // Fractions: \frac{a}{b} -> (a)/(b) or a/b
    repeat(3) {
        s = LATEX_FRAC_RE.replace(s) { m ->
            val a = m.groupValues[1].trim()
            val b = m.groupValues[2].trim()
            val aWrapped = if (a.length > 2 && a.any { it == '+' || it == '-' || it == ' ' }) "($a)" else a
            val bWrapped = if (b.length > 2 && b.any { it == '+' || it == '-' || it == ' ' }) "($b)" else b
            "$aWrapped/$bWrapped"
        }
    }
    s = LATEX_SQRT_RE.replace(s) { "√(${it.groupValues[1].trim()})" }
    for ((k, v) in LATEX_SYMBOLS.sortedByDescending { it.first.length }) {
        val esc = Regex.escape(k)
        s = if (k.startsWith("\\") && k.drop(1).all { it.isLetter() }) {
            Regex("$esc(?![A-Za-z])").replace(s) { v }
        } else {
            s.replace(k, v)
        }
    }
    s = LATEX_SUP_RE.replace(s) { m ->
        val body = m.groupValues[1].ifEmpty { m.groupValues[2] }
        if (body.all { it in LATEX_SUP_MAP }) body.map { LATEX_SUP_MAP[it] ?: it }.joinToString("") else "^$body"
    }
    s = LATEX_SUB_RE.replace(s) { m ->
        val body = m.groupValues[1].ifEmpty { m.groupValues[2] }
        if (body.all { it in LATEX_SUB_MAP }) body.map { LATEX_SUB_MAP[it] ?: it }.joinToString("") else "_$body"
    }
    return LATEX_TEXT_RE.replace(s, "$1")
        .replace("\\,", " ")
        .replace("\\;", " ")
        .replace("\\ ", " ")
        .replace("{", "")
        .replace("}", "")
        .let { MULTI_SPACE_RE.replace(it, " ") }
        .trim()
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class BlockQuote(val text: String) : MdBlock()
    object Divider : MdBlock()
    data class TaskItem(val checked: Boolean, val text: String, val indent: Int = 0) : MdBlock()
    data class ListItem(val bullet: String, val text: String, val indent: Int = 0) : MdBlock()
    data class CodeBlock(val lang: String, val code: String) : MdBlock()
    data class MathBlock(val latex: String) : MdBlock()
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MdBlock()
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val blocks = ArrayList<MdBlock>()
    val lines = raw.replace("\r\n", "\n").split('\n')
    var i = 0
    val paraBuf = StringBuilder()

    fun flushPara() {
        val t = paraBuf.toString().trim()
        if (t.isNotEmpty()) blocks.add(MdBlock.Paragraph(t))
        paraBuf.clear()
    }

    while (i < lines.size) {
        val line = lines[i]
        val trim = line.trim()

        if (trim.startsWith("```") || trim.startsWith("~~~")) {
            flushPara()
            val fenceChar = trim[0]
            var fenceLen = 0
            while (fenceLen < trim.length && trim[fenceLen] == fenceChar) fenceLen++
            if (fenceLen >= 3) {
                val closePrefix = fenceChar.toString().repeat(fenceLen)
                val lang = trim.substring(fenceLen).trim().substringBefore(' ')
                val codeSb = StringBuilder()
                i++
                while (i < lines.size) {
                    val lt = lines[i].trim()
                    if (lt.startsWith(closePrefix) && lt.drop(fenceLen).all { it == fenceChar || it == ' ' || it == '\t' }) break
                    codeSb.append(lines[i]).append('\n')
                    i++
                }
                blocks.add(MdBlock.CodeBlock(lang, codeSb.toString().trimEnd()))
                i++
                continue
            }
        }

        // Display LaTeX math block `$$ ... $$`
        if (trim.startsWith("$$")) {
            flushPara()
            if (trim.length > 4 && trim.endsWith("$$")) {
                blocks.add(MdBlock.MathBlock(trim.removePrefix("$$").removeSuffix("$$").trim()))
                i++
                continue
            }
            val mathSb = StringBuilder()
            val firstRest = trim.removePrefix("$$").trim()
            if (firstRest.isNotEmpty()) mathSb.append(firstRest).append('\n')
            i++
            while (i < lines.size && !lines[i].trim().endsWith("$$")) {
                mathSb.append(lines[i]).append('\n')
                i++
            }
            if (i < lines.size) {
                val endPart = lines[i].trim().removeSuffix("$$").trim()
                if (endPart.isNotEmpty()) mathSb.append(endPart)
                i++
            }
            val body = mathSb.toString().trim()
            if (body.isNotEmpty()) blocks.add(MdBlock.MathBlock(body))
            continue
        }

        // Horizontal rule
        if (trim.length >= 3 && (trim[0] == '-' || trim[0] == '*' || trim[0] == '_') && MD_DIVIDER_RE.matches(trim)) {
            flushPara()
            blocks.add(MdBlock.Divider)
            i++
            continue
        }

        // Blockquote `> ...`
        if (trim.startsWith(">")) {
            flushPara()
            val qBuf = StringBuilder()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                if (qBuf.isNotEmpty()) qBuf.append('\n')
                qBuf.append(lines[i].trim().removePrefix(">").trimStart())
                i++
            }
            val qt = qBuf.toString().trim()
            if (qt.isNotEmpty()) blocks.add(MdBlock.BlockQuote(qt))
            continue
        }

        // Markdown table detection (supports both `| a | b |` and `a | b` pipe tables)
        if (trim.contains("|") && i + 1 < lines.size && isTableSeparatorLine(lines[i + 1])) {
            flushPara()
            val headers = splitMarkdownTableRow(trim)
            i += 2
            val rows = ArrayList<List<String>>()
            while (i < lines.size) {
                val rTrim = lines[i].trim()
                if (rTrim.isEmpty() || !rTrim.contains("|") || rTrim.startsWith("```")) break
                rows.add(splitMarkdownTableRow(rTrim))
                i++
            }
            blocks.add(MdBlock.TableBlock(headers, rows))
            continue
        }

        if (trim.isEmpty()) {
            flushPara()
            i++
            continue
        }

        val hMatch = if (trim[0] == '#') MD_HEADING_RE.matchEntire(trim) else null
        if (hMatch != null) {
            flushPara()
            blocks.add(MdBlock.Heading(hMatch.groupValues[1].length.coerceAtMost(4), hMatch.groupValues[2].trim()))
            i++
            continue
        }

        var leadingSpaces = 0
        for (ch in line) {
            if (ch == ' ') leadingSpaces += 1
            else if (ch == '\t') leadingSpaces += 2
            else break
        }
        val indentLvl = (leadingSpaces / 2).coerceIn(0, 3)

        // Task list item `- [x] ...` or `- [ ] ...`
        val isBulletStart = trim[0] == '-' || trim[0] == '*' || trim[0] == '+'
        val taskMatch = if (isBulletStart) MD_TASK_RE.matchEntire(trim) else null
        if (taskMatch != null) {
            flushPara()
            blocks.add(
                MdBlock.TaskItem(
                    checked = taskMatch.groupValues[1].equals("x", ignoreCase = true),
                    text = taskMatch.groupValues[2].trim(),
                    indent = indentLvl
                )
            )
            i++
            continue
        }

        val ulMatch = if (isBulletStart) MD_UL_RE.matchEntire(trim) else null
        if (ulMatch != null) {
            flushPara()
            blocks.add(MdBlock.ListItem(if (indentLvl == 0) "•" else "◦", ulMatch.groupValues[1].trim(), indentLvl))
            i++
            continue
        }

        val olMatch = if (trim[0].isDigit()) MD_OL_RE.matchEntire(trim) else null
        if (olMatch != null) {
            flushPara()
            blocks.add(MdBlock.ListItem(olMatch.groupValues[1], olMatch.groupValues[2].trim(), indentLvl))
            i++
            continue
        }

        if (paraBuf.isNotEmpty()) paraBuf.append('\n')
        paraBuf.append(line)
        i++
    }
    flushPara()
    return blocks
}

@Composable
private fun annotatedInline(text: String): AnnotatedString {
    val skin = LocalSkin.current
    return remember(text, skin.ink, skin.accent, skin.faint, skin.card2) {
        buildAnnotatedInline(text, skin.ink, skin.accent, skin.faint, skin.card2)
    }
}

private fun buildAnnotatedInline(
    text: String,
    inkColor: Color,
    accentColor: Color,
    faintColor: Color,
    card2Color: Color
): AnnotatedString = buildAnnotatedString {
        val skinInk = inkColor
        val skinAccent = accentColor
        val skinFaint = faintColor
        val skinCard2 = card2Color
        var i = 0
        while (i < text.length) {
            when {
                // Bare file:/// URL auto-link (e.g. file:///workspace/report.html)
                text.startsWith("file://", i, ignoreCase = true) -> {
                    var end = i + 7
                    while (end < text.length && !text[end].isWhitespace() && text[end] !in charArrayOf(')', ']', '>', ',', ';', '。', '，', '；', '）', '`', '"', '\'')) {
                        end++
                    }
                    val url = text.substring(i, end)
                    if (url.length > 8) {
                        pushStringAnnotation(tag = "URL", annotation = url)
                        withStyle(
                            SpanStyle(
                                color = skinAccent,
                                fontWeight = FontWeight.Medium,
                                textDecoration = TextDecoration.Underline
                            )
                        ) {
                            append(url)
                        }
                        pop()
                        i = end
                        continue
                    }
                    append("file://")
                    i += 7
                }
                // Markdown link [label](https://...)
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    if (closeBracket > i + 1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen > closeBracket + 2) {
                            val label = text.substring(i + 1, closeBracket)
                            val url = text.substring(closeBracket + 2, closeParen).trim()
                            pushStringAnnotation(tag = "URL", annotation = url)
                            withStyle(
                                SpanStyle(
                                    color = skinAccent,
                                    fontWeight = FontWeight.Medium,
                                    textDecoration = TextDecoration.Underline
                                )
                            ) {
                                append(label)
                            }
                            pop()
                            i = closeParen + 1
                            continue
                        }
                    }
                    append('[')
                    i++
                }
                // Strikethrough ~~text~~
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(color = skinFaint, textDecoration = TextDecoration.LineThrough)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("~~")
                        i += 2
                    }
                }
                // Bold **text** (recursively parses nested `code`, *italic*, ~~strike~~ inside!)
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        val inner = text.substring(i + 2, end)
                        pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = skinInk))
                        append(buildAnnotatedInline(inner, skinInk, skinAccent, skinFaint, skinCard2))
                        pop()
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                // Escaped dollar `\$` renders as literal `$` instead of opening math
                text[i] == '\\' && i + 1 < text.length && text[i + 1] == '$' -> {
                    append('$')
                    i += 2
                }
                // Inline LaTeX math `$...$` (ignore currency like `$100` or `$5 - $10`)
                text[i] == '$' && !text.startsWith("$$", i) && (i == 0 || text[i - 1] != '\\') -> {
                    val end = text.indexOf('$', i + 1)
                    val inner = if (end > i + 1) text.substring(i + 1, end) else ""
                    val looksCurrencyRange = Regex("""^\d+(?:[.,]\d+)?\s*[-–—~to]+\s*$""").matches(inner)
                    val looksLikeMath = inner.isNotBlank() &&
                        !looksCurrencyRange &&
                        !inner.startsWith(' ') && !inner.endsWith(' ') &&
                        !inner.all { it.isDigit() || it == '.' || it == ',' }
                    if (end > i + 1 && looksLikeMath) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Serif,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Medium,
                                color = skinAccent,
                                background = skinCard2.copy(alpha = 0.6f)
                            )
                        ) {
                            append(" ${formatLatexToUnicode(inner)} ")
                        }
                        i = end + 1
                    } else {
                        append('$')
                        i++
                    }
                }
                // Inline code (supports single and multi-backtick spans like `` `code` ``)
                text[i] == '`' -> {
                    var tickCount = 0
                    while (i + tickCount < text.length && text[i + tickCount] == '`') tickCount++
                    val fence = "`".repeat(tickCount)
                    val end = text.indexOf(fence, i + tickCount)
                    if (end > i + tickCount) {
                        var inner = text.substring(i + tickCount, end)
                        if (inner.length >= 2 && inner.startsWith(' ') && inner.endsWith(' ') && inner.any { it != ' ' }) {
                            inner = inner.substring(1, inner.length - 1)
                        }
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                background = skinCard2,
                                color = skinAccent
                            )
                        ) {
                            append(" $inner ")
                        }
                        i = end + tickCount
                    } else {
                        append(fence)
                        i += tickCount
                    }
                }
                // Italic *text*
                text[i] == '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1 && !text.startsWith("**", i)) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('*')
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }

private val CODE_KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "data", "sealed", "return", "if", "else", "when", "for", "while",
    "try", "catch", "finally", "import", "package", "private", "public", "internal", "override", "suspend", "true", "false", "null",
    "def", "lambda", "from", "as", "with", "yield", "async", "await", "elif", "None", "True", "False", "pass", "break", "continue",
    "function", "const", "let", "export", "default", "new", "this", "typeof", "undefined", "switch", "case",
    "SELECT", "FROM", "WHERE", "JOIN", "INSERT", "UPDATE", "DELETE", "CREATE", "TABLE", "ORDER", "GROUP", "BY"
)

private fun highlightCodeAnnotated(code: String, dark: Boolean, baseColor: Color): AnnotatedString {
    val kwColor = if (dark) Color(0xFFC084FC) else Color(0xFF7C3AED)
    val strColor = if (dark) Color(0xFF86EFAC) else Color(0xFF15803D)
    val numColor = if (dark) Color(0xFFFDBA74) else Color(0xFFC2410C)
    val comColor = if (dark) Color(0xFF71717A) else Color(0xFF9CA3AF)
    val tagColor = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)

    return buildAnnotatedString {
        val lines = code.lines()
        lines.forEachIndexed { lineIdx, line ->
            if (lineIdx > 0) append('\n')
            val trimmed = line.trimStart()
            if (trimmed.startsWith("//") || trimmed.startsWith("#") || trimmed.startsWith("-- ")) {
                withStyle(SpanStyle(color = comColor, fontStyle = FontStyle.Italic)) {
                    append(line)
                }
                return@forEachIndexed
            }
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '/' && i + 1 < line.length && line[i + 1] == '/' -> {
                        withStyle(SpanStyle(color = comColor, fontStyle = FontStyle.Italic)) {
                            append(line.substring(i))
                        }
                        i = line.length
                    }
                    ch == '"' || ch == '\'' || ch == '`' -> {
                        var j = i + 1
                        while (j < line.length) {
                            if (line[j] == '\\' && j + 1 < line.length) { j += 2; continue }
                            if (line[j] == ch) { j++; break }
                            j++
                        }
                        withStyle(SpanStyle(color = strColor)) { append(line.substring(i, j)) }
                        i = j
                    }
                    ch == '<' && i + 1 < line.length && (line[i + 1].isLetter() || line[i + 1] == '/') -> {
                        var j = i + 1
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '/' || line[j] == '-')) j++
                        withStyle(SpanStyle(color = tagColor)) { append(line.substring(i, j)) }
                        i = j
                    }
                    ch.isDigit() -> {
                        var j = i + 1
                        while (j < line.length && (line[j].isDigit() || line[j] == '.' || line[j] == 'x' || line[j] in 'a'..'f' || line[j] in 'A'..'F')) j++
                        withStyle(SpanStyle(color = numColor)) { append(line.substring(i, j)) }
                        i = j
                    }
                    ch.isLetter() || ch == '_' || ch == '@' -> {
                        var j = i + 1
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                        val word = line.substring(i, j)
                        if (word in CODE_KEYWORDS || word.startsWith("@")) {
                            withStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.Medium)) { append(word) }
                        } else {
                            withStyle(SpanStyle(color = baseColor)) { append(word) }
                        }
                        i = j
                    }
                    else -> {
                        withStyle(SpanStyle(color = baseColor)) { append(ch) }
                        i++
                    }
                }
            }
        }
    }
}

/**
 * Refined rich Markdown renderer for assistant turns:
 * - Supports injectable style presets (`magazine` / `engineering` / `report`)
 * - Exact column-aligned tables with CJK+ASCII width measurement & vertical column dividers
 * - Anti-clump vertical rhythm, collapsible long code blocks, and non-blocking scroll inside LazyColumn
 */
@Composable
fun MarkdownBody(
    text: String,
    stylePreset: String = GlobalKernelSettings.STYLE_MAGAZINE,
    selectable: Boolean = true,
    onCopied: () -> Unit = {},
    onOpenUrl: ((String) -> Unit)? = null,
    onOpenCodePreview: ((lang: String, code: String) -> Unit)? = null
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val zh = LocalLang.current != "en"
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val preset = GlobalKernelSettings.normalizeStyle(stylePreset)
    val isEngineering = preset == GlobalKernelSettings.STYLE_ENGINEERING
    val isReport = preset == GlobalKernelSettings.STYLE_REPORT
    val blockGap = when (preset) {
        GlobalKernelSettings.STYLE_ENGINEERING -> 7.dp
        GlobalKernelSettings.STYLE_REPORT -> 12.dp
        else -> 11.dp
    }
    val bodyLineHeight = when (preset) {
        GlobalKernelSettings.STYLE_ENGINEERING -> 21.sp
        else -> 24.sp
    }
    val foldThreshold = if (isEngineering) 20 else 14

    val renderContent: @Composable () -> Unit = {
    Column(verticalArrangement = Arrangement.spacedBy(blockGap)) {
        blocks.forEachIndexed { idx, b ->
            when (b) {
                is MdBlock.Heading -> {
                    val topPad = when {
                        idx == 0 -> 0.dp
                        b.level <= 2 -> if (isEngineering) 8.dp else 14.dp
                        else -> if (isEngineering) 4.dp else 7.dp
                    }
                    val style = when (b.level) {
                        1 -> T.h2
                        2 -> T.h3
                        else -> T.bodyBold
                    }
                    if (isReport && b.level <= 2) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = topPad)
                                .clip(RoundedCornerShape(8.dp))
                                .background(skin.card2)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .height(if (b.level == 1) 18.dp else 15.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(skin.accent)
                            )
                            Txt(
                                value = annotatedInline(b.text).text,
                                style = style,
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxWidth().padding(top = topPad)) {
                            Txt(
                                value = annotatedInline(b.text).text,
                                style = style,
                                color = skin.ink
                            )
                            if (!isEngineering && b.level <= 2) {
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(0.7.dp)
                                        .background(skin.hair)
                                )
                            }
                        }
                    }
                }
                is MdBlock.Divider -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = if (isEngineering) 3.dp else 6.dp)
                            .height(0.8.dp)
                            .background(skin.hair2)
                    )
                }
                is MdBlock.BlockQuote -> {
                    val styled = annotatedInline(b.text)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(skin.quote)
                            .border(0.6.dp, skin.hair, RoundedCornerShape(10.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.5.dp)
                                .heightIn(min = 30.dp)
                                .background(skin.accent)
                        )
                        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp).weight(1f)) {
                            MarkdownClickableText(
                                styled = styled,
                                style = T.cap.copy(lineHeight = if (isEngineering) 19.sp else 21.sp, color = skin.sub),
                                onOpenUrl = onOpenUrl
                            )
                        }
                    }
                }
                is MdBlock.Paragraph -> {
                    val styled = annotatedInline(b.text)
                    MarkdownClickableText(
                        styled = styled,
                        style = T.body.copy(lineHeight = bodyLineHeight, color = skin.ink),
                        onOpenUrl = onOpenUrl
                    )
                }
                is MdBlock.TaskItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (b.indent * 14).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .size(15.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (b.checked) skin.ok else skin.card2)
                                .border(1.dp, if (b.checked) skin.ok else skin.hair2, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (b.checked) {
                                Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(10.dp))
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        val styled = annotatedInline(b.text)
                        MarkdownClickableText(
                            styled = styled,
                            style = T.body.copy(
                                lineHeight = bodyLineHeight,
                                color = if (b.checked) skin.faint else skin.ink,
                                textDecoration = if (b.checked) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            modifier = Modifier.weight(1f),
                            onOpenUrl = onOpenUrl
                        )
                    }
                }
                is MdBlock.ListItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (b.indent * 14).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Txt(
                            value = b.bullet,
                            style = T.bodyBold,
                            color = skin.accent,
                            modifier = Modifier.widthIn(min = 20.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        val styled = annotatedInline(b.text)
                        MarkdownClickableText(
                            styled = styled,
                            style = T.body.copy(lineHeight = bodyLineHeight, color = skin.ink),
                            modifier = Modifier.weight(1f),
                            onOpenUrl = onOpenUrl
                        )
                    }
                }
                is MdBlock.MathBlock -> {
                    val pretty = remember(b.latex) { formatLatexToUnicode(b.latex) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.card)
                            .border(0.75.dp, skin.accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.card2)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                value = if (zh) "LaTeX 公式" else "LaTeX Formula",
                                style = T.microBold,
                                color = skin.accent,
                                modifier = Modifier.weight(1f)
                            )
                            Txt(
                                value = if (zh) "复制源码" else "Copy LaTeX",
                                style = T.micro,
                                color = skin.sub,
                                modifier = Modifier.clickable {
                                    clip.setText(AnnotatedString(b.latex))
                                    onCopied()
                                }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.Text(
                                text = pretty,
                                style = T.h3.copy(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
                                color = skin.ink
                            )
                        }
                    }
                }
                is MdBlock.CodeBlock -> {
                    val langLower = b.lang.lowercase()
                    val isDiff = langLower == "diff" || langLower == "patch" || looksLikeUnifiedDiff(b.code)
                    val isInlineVisual = langLower in setOf("mermaid", "svg", "html", "htm", "chart", "echarts", "plot") && b.code.length >= 12
                    val allowVisual = isInlineVisual && selectable
                    val lineCount = remember(b.code) { b.code.lines().size }
                    var showVisual by remember(idx, allowVisual) { mutableStateOf(allowVisual) }
                    var expanded by remember(idx, foldThreshold) { mutableStateOf(lineCount <= foldThreshold) }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.card)
                            .border(0.75.dp, skin.hair, RoundedCornerShape(12.dp))
                    ) {
                        // Code block header bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.card2)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isInlineVisual) skin.accentSoft else skin.paper)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Txt(
                                    value = b.lang.ifBlank { "code" }.uppercase(),
                                    style = T.microBold.copy(fontSize = 10.sp),
                                    color = if (isInlineVisual) skin.accent else skin.sub
                                )
                            }
                            Txt(
                                value = if (zh) "$lineCount 行" else "$lineCount lines",
                                style = T.micro,
                                color = skin.faint,
                                modifier = Modifier.weight(1f)
                            )
                            if (allowVisual) {
                                Surface(
                                    onClick = { showVisual = !showVisual },
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (showVisual) skin.accentSoft else skin.paper
                                ) {
                                    Txt(
                                        value = if (showVisual) (if (zh) "源码" else "Code") else (if (zh) "预览" else "Preview"),
                                        style = T.microBold,
                                        color = if (showVisual) skin.accent else skin.ink,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                                if (onOpenCodePreview != null) {
                                    Surface(
                                        onClick = { onOpenCodePreview(langLower, b.code) },
                                        shape = RoundedCornerShape(6.dp),
                                        color = skin.btn
                                    ) {
                                        Txt(
                                            value = if (zh) "小窗打开" else "Popout",
                                            style = T.microBold,
                                            color = skin.on,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            } else if (lineCount > foldThreshold) {
                                Txt(
                                    value = if (expanded) (if (zh) "收起" else "Fold") else (if (zh) "展开 ($lineCount 行)" else "Expand ($lineCount)"),
                                    style = T.microBold,
                                    color = skin.accent,
                                    modifier = Modifier.clickable { expanded = !expanded }
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        clip.setText(AnnotatedString(b.code))
                                        onCopied()
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Lu.Copy, contentDescription = "Copy", tint = skin.sub, modifier = Modifier.size(13.dp))
                                Txt(value = if (zh) "复制" else "Copy", style = T.micro, color = skin.sub)
                            }
                        }

                        if (allowVisual && showVisual) {
                            InlineRichVisualPreview(lang = langLower, code = b.code, dark = skin.dark, zh = zh)
                        } else if (isDiff) {
                            Box(Modifier.padding(8.dp)) {
                                DiffLinesViewer(diffText = b.code, maxLines = 160, zh = zh)
                            }
                        } else {
                            val shownCode = remember(b.code, expanded, foldThreshold) {
                                if (expanded || lineCount <= foldThreshold) b.code
                                else b.code.lines().take(10).joinToString("\n")
                            }
                            val highlighted = remember(shownCode, skin.dark) {
                                highlightCodeAnnotated(shownCode, skin.dark, skin.ink2)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 11.dp, vertical = 9.dp)
                            ) {
                                androidx.compose.material3.Text(
                                    text = highlighted,
                                    style = T.mono.copy(lineHeight = 18.sp)
                                )
                            }
                            if (!expanded && lineCount > foldThreshold) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(skin.card2)
                                        .clickable { expanded = true }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Txt(
                                        value = if (zh) "点击展开剩余 ${lineCount - 10} 行" else "Show ${lineCount - 10} more lines",
                                        style = T.microBold,
                                        color = skin.accent
                                    )
                                }
                            }
                        }
                    }
                }
                is MdBlock.TableBlock -> {
                    val cols = maxOf(b.headers.size, b.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
                    val colWidths = remember(b.headers, b.rows, cols, isEngineering) {
                        computeTableColumnWidthsDp(b.headers, b.rows, cols, compact = isEngineering)
                    }
                    val totalWidthDp = remember(colWidths) { colWidths.sum() + (colWidths.size - 1).coerceAtLeast(0) }
                    val cellPadV = if (isEngineering) 6.dp else 8.dp
                    val cellPadH = if (isEngineering) 8.dp else 10.dp

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.card)
                            .border(0.8.dp, skin.hair, RoundedCornerShape(12.dp))
                    ) {
                        // Mini export toolbar for single table (CSV / PNG Image)
                        val tblScroll = rememberScrollState()
                        val showRightFade by remember { derivedStateOf { tblScroll.canScrollForward } }
                        val showLeftFade by remember { derivedStateOf { tblScroll.canScrollBackward } }
                        DisableSelection {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(skin.glassInset)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Txt(
                                value = if (zh) "表格 · ${b.rows.size} 行 × $cols 列" else "Table · ${b.rows.size}×$cols",
                                style = T.nano.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                                color = skin.sub,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        val res = ShareExportEngine.exportTableCsvAndShare(ctx, b.headers, b.rows)
                                        if (res.isFailure) withContext(Dispatchers.Main) {
                                            Toast.makeText(ctx, if (zh) "导出 CSV 失败" else "CSV export failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(99.dp),
                                color = skin.surfaceSolid
                            ) {
                                Txt(
                                    value = if (zh) "导出 CSV" else "CSV",
                                    style = T.nano.copy(fontSize = 10.5.sp),
                                    color = skin.ink,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Surface(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        val res = ShareExportEngine.exportTableImageAndShare(ctx, b.headers, b.rows, dark = skin.dark)
                                        if (res.isFailure) withContext(Dispatchers.Main) {
                                            Toast.makeText(ctx, if (zh) "导出表格图失败" else "Table image export failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(99.dp),
                                color = skin.surfaceSolid
                            ) {
                                Txt(
                                    value = if (zh) "存表格图" else "PNG",
                                    style = T.nano.copy(fontSize = 10.5.sp),
                                    color = skin.sub,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        }
                        Box(Modifier.fillMaxWidth().height(0.7.dp).background(skin.hair))
                        Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(tblScroll)
                        ) {
                            Column(modifier = Modifier.width(totalWidthDp.dp)) {
                                // Header row with exact per-column widths
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(skin.card2)
                                        .height(IntrinsicSize.Min)
                                ) {
                                    for (c in 0 until cols) {
                                        if (c > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .width(0.6.dp)
                                                    .background(skin.hair)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .width(colWidths[c].dp)
                                                .padding(horizontal = cellPadH, vertical = cellPadV),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            androidx.compose.material3.Text(
                                                text = annotatedInline(b.headers.getOrNull(c).orEmpty()),
                                                style = T.capBold.copy(lineHeight = 18.sp),
                                                color = skin.ink
                                            )
                                        }
                                    }
                                }
                                Box(Modifier.fillMaxWidth().height(1.dp).background(skin.hair2))
                                // Data rows with matching exact per-column widths
                                b.rows.forEachIndexed { rIdx, row ->
                                    if (rIdx > 0) {
                                        Box(Modifier.fillMaxWidth().height(0.6.dp).background(skin.hair))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(if (rIdx % 2 == 1) skin.paper.copy(alpha = 0.62f) else skin.card)
                                            .height(IntrinsicSize.Min)
                                    ) {
                                        for (c in 0 until cols) {
                                            if (c > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxHeight()
                                                        .width(0.6.dp)
                                                        .background(skin.hair)
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .width(colWidths[c].dp)
                                                    .padding(horizontal = cellPadH, vertical = cellPadV),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                androidx.compose.material3.Text(
                                                    text = annotatedInline(row.getOrNull(c).orEmpty()),
                                                    style = T.cap.copy(lineHeight = 19.sp),
                                                    color = skin.ink2
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (showLeftFade) {
                            Box(
                                Modifier
                                    .align(Alignment.CenterStart)
                                    .width(18.dp)
                                    .fillMaxHeight()
                                    .background(Brush.horizontalGradient(listOf(skin.surfaceSolid.copy(alpha = 0.92f), Color.Transparent)))
                            )
                        }
                        if (showRightFade) {
                            Box(
                                Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(22.dp)
                                    .fillMaxHeight()
                                    .background(Brush.horizontalGradient(listOf(Color.Transparent, skin.surfaceSolid.copy(alpha = 0.92f))))
                            )
                        }
                        }
                    }
                }
            }
        }
    }
    }
    if (selectable) {
        SelectionContainer { renderContent() }
    } else {
        renderContent()
    }
}

@Composable
private fun MarkdownClickableText(
    styled: AnnotatedString,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    onOpenUrl: ((String) -> Unit)? = null
) {
    val hasUrl = remember(styled) { styled.getStringAnnotations("URL", 0, styled.length).isNotEmpty() }
    if (hasUrl && onOpenUrl != null) {
        @Suppress("DEPRECATION")
        ClickableText(
            text = styled,
            style = style,
            modifier = modifier,
            onClick = { offset ->
                styled.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { ann ->
                    onOpenUrl(ann.item)
                }
            }
        )
    } else {
        androidx.compose.material3.Text(
            text = styled,
            style = style,
            modifier = modifier
        )
    }
}

private fun quoteScriptSafe(raw: String): String =
    org.json.JSONObject.quote(raw).replace("</", "<\\/")

private fun wrapHtmlWithOfflineCsp(rawHtml: String, allowJs: Boolean): String {
    val scriptSrc = if (allowJs) "'unsafe-inline'" else "'none'"
    val cspMeta = """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src $scriptSrc; style-src 'unsafe-inline'; img-src data:; font-src data:; connect-src 'none'; frame-src 'none'; form-action 'none'; base-uri 'none';">"""
    return if (rawHtml.contains("<head", ignoreCase = true)) {
        rawHtml.replaceFirst(Regex("""<head[^>]*>""", RegexOption.IGNORE_CASE), "$0$cspMeta")
    } else {
        "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">$cspMeta</head><body>$rawHtml</body></html>"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InlineRichVisualPreview(lang: String, code: String, dark: Boolean, zh: Boolean = true) {
    val isRawHtml = lang != "svg" && lang != "mermaid" && lang != "chart" && lang != "echarts" && lang != "plot"
    var allowInteractiveHtmlJs by remember(lang, code) { mutableStateOf(false) }
    val jsEnabled = when (lang) {
        "svg" -> false
        "mermaid", "chart", "echarts", "plot" -> true
        else -> allowInteractiveHtmlJs
    }
    val bgHex = if (dark) "#141417" else "#FFFFFF"
    val htmlPayload = remember(lang, code, dark, zh, allowInteractiveHtmlJs) {
        when (lang) {
            "svg" -> wrapHtmlWithOfflineCsp(
                """
                <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body{margin:0;padding:10px;background:$bgHex;display:flex;align-items:center;justify-content:center;min-height:140px;}svg{max-width:100%;height:auto;}</style>
                </head><body>$code</body></html>
                """.trimIndent(),
                allowJs = false
            )
            "mermaid" -> wrapHtmlWithOfflineCsp(buildOfflineMermaidPreviewHtml(code, dark), allowJs = true)
            "chart", "echarts", "plot" -> wrapHtmlWithOfflineCsp(buildOfflineChartPreviewHtml(code, dark, zh), allowJs = true)
            else -> wrapHtmlWithOfflineCsp(code, allowJs = allowInteractiveHtmlJs)
        }
    }
    val heightDp = if (lang == "svg") 180.dp else 220.dp
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isRawHtml) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (dark) Color(0xFF1C1F26) else Color(0xFFF1F3F5))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt(
                    if (allowInteractiveHtmlJs) {
                        if (zh) "离线交互 JS 已开启（已拦截外网）" else "Offline JS enabled (network blocked)"
                    } else {
                        if (zh) "静态离线预览（JS 与外网已禁用）" else "Static offline preview (JS & network off)"
                    },
                    style = T.nano,
                    color = if (dark) Color(0xFFC5CCD6) else Color(0xFF47505E)
                )
                Txt(
                    if (allowInteractiveHtmlJs) (if (zh) "关闭交互" else "Disable JS")
                    else (if (zh) "允许本地交互 JS" else "Enable local JS"),
                    style = T.nano.copy(fontWeight = FontWeight.SemiBold),
                    color = if (dark) Color(0xFFF3F5F8) else Color(0xFF11151B),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (dark) Color(0xFF2B303A) else Color(0xFFE3E7EC))
                        .clickable { allowInteractiveHtmlJs = !allowInteractiveHtmlJs }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp)
                .background(if (dark) Color(0xFF141417) else Color.White),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = jsEnabled
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.allowFileAccessFromFileURLs = false
                    settings.allowUniversalAccessFromFileURLs = false
                    isVerticalScrollBarEnabled = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString().orEmpty()
                            return !u.startsWith("https://local.preview/")
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): android.webkit.WebResourceResponse? {
                            val u = request?.url?.toString().orEmpty()
                            if (u.startsWith("https://local.preview/") || u.startsWith("data:")) return null
                            return android.webkit.WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                403,
                                "Blocked Offline",
                                mapOf("Content-Type" to "text/plain; charset=utf-8"),
                                java.io.ByteArrayInputStream(ByteArray(0))
                            )
                        }
                    }
                    // Release vertical touch drag to parent LazyColumn so inline previews never lock scrolling
                    setOnTouchListener { v, _ ->
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        false
                    }
                    tag = htmlPayload to jsEnabled
                    loadDataWithBaseURL("https://local.preview/", htmlPayload, "text/html", "utf-8", null)
                }
            },
            update = { wv ->
                wv.settings.javaScriptEnabled = jsEnabled
                val key = htmlPayload to jsEnabled
                if (wv.tag != key) {
                    wv.tag = key
                    wv.loadDataWithBaseURL("https://local.preview/", htmlPayload, "text/html", "utf-8", null)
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
}

/**
 * Interactive offline SVG chart renderer for `chart` / `echarts` / `plot` Markdown code blocks
 * supporting bar, line, and pie charts with tap-to-inspect values.
 */
internal fun buildOfflineChartPreviewHtml(src: String, dark: Boolean, zh: Boolean = true): String {
    val bg = if (dark) "#141417" else "#FAF9F7"
    val fg = if (dark) "#F4F4F5" else "#18181B"
    val sub = if (dark) "#A1A1AA" else "#71717A"
    val grid = if (dark) "#2E2E36" else "#E4E4E7"
    val tipHint = if (zh) "点击数据点查看数值" else "Tap a data point to inspect"
    val escaped = quoteScriptSafe(src)
    return """
        <!doctype html>
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
          body{margin:0;padding:10px 12px;background:$bg;color:$fg;font-family:-apple-system,BlinkMacSystemFont,sans-serif;}
          #tip{font-size:11px;color:$sub;min-height:16px;margin-bottom:4px;text-align:right;}
          svg{width:100%;height:auto;display:block;}
        </style></head><body>
        <div id="tip">$tipHint</div>
        <div id="chart"></div>
        <script>
        (function(){
          function esc(v){ return String(v == null ? '' : v).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;'); }
          var raw = $escaped;
          var root = document.getElementById('chart');
          var tip = document.getElementById('tip');
          var palette = ['#E05A47','#3B82F6','#10B981','#F59E0B','#8B5CF6','#EC4899'];
          var spec = null;
          try { spec = JSON.parse(raw); } catch(e) {}
          var type = 'bar', title = '', labels = [], values = [];
          if (spec && typeof spec === 'object') {
            type = String(spec.type || 'bar').toLowerCase();
            title = String(spec.title || '');
            labels = Array.isArray(spec.labels) ? spec.labels : (spec.xAxis && spec.xAxis.data) || [];
            if (Array.isArray(spec.values)) values = spec.values.map(Number);
            else if (Array.isArray(spec.data)) values = spec.data.map(Number);
            else if (Array.isArray(spec.series) && spec.series[0] && Array.isArray(spec.series[0].data)) {
              type = String(spec.series[0].type || type).toLowerCase();
              values = spec.series[0].data.map(function(v){ return typeof v==='object' ? Number(v.value||0) : Number(v||0); });
              if (!labels.length) labels = spec.series[0].data.map(function(v,i){ return (v&&v.name)||('#'+(i+1)); });
            }
          } else {
            raw.split('\n').forEach(function(line){
              var m = line.match(/^\s*([^:：,]+)[:：,]\s*(-?\d+(?:\.\d+)?)/);
              if(m){ labels.push(m[1].trim()); values.push(Number(m[2])); }
            });
          }
          if (!values.length) {
            root.innerHTML = '<pre style="font-size:11px;white-space:pre-wrap;">' + raw.replace(/</g,'&lt;') + '</pre>';
            return;
          }
          if (title) tip.textContent = title;
          var w = 340, h = 185, padL = 34, padR = 14, padT = 14, padB = 30;
          var maxV = Math.max.apply(null, values.concat([1]));
          var svg = '';
          if (type === 'pie') {
            var sum = values.reduce(function(a,b){return a+Math.max(0,b);}, 0) || 1;
            var cx = 92, cy = 92, r = 68, ang = -Math.PI/2;
            svg = '<svg viewBox="0 0 '+w+' '+h+'">';
            values.forEach(function(v, i){
              var frac = Math.max(0, v)/sum, a2 = ang + frac*Math.PI*2;
              var x1 = cx+r*Math.cos(ang), y1 = cy+r*Math.sin(ang);
              var x2 = cx+r*Math.cos(a2), y2 = cy+r*Math.sin(a2);
              var lg = frac > 0.5 ? 1 : 0;
              var col = palette[i % palette.length];
              var lbl = esc(labels[i] != null ? labels[i] : i);
              var lblShort = esc(String(labels[i] != null ? labels[i] : i).slice(0,10));
              svg += '<path d="M'+cx+','+cy+' L'+x1+','+y1+' A'+r+','+r+' 0 '+lg+',1 '+x2+','+y2+' Z" fill="'+col+'" data-l="'+lbl+'" data-v="'+v+'"/>';
              svg += '<rect x="180" y="'+(20+i*22)+'" width="10" height="10" rx="2" fill="'+col+'"/>';
              svg += '<text x="196" y="'+(29+i*22)+'" fill="$fg" font-size="11">'+lblShort+' ('+Math.round(frac*100)+'%)</text>';
              ang = a2;
            });
            svg += '</svg>';
          } else {
            var plotW = w - padL - padR, plotH = h - padT - padB;
            svg = '<svg viewBox="0 0 '+w+' '+h+'">';
            for (var g=0; g<=3; g++) {
              var gy = padT + plotH * g / 3;
              svg += '<line x1="'+padL+'" y1="'+gy+'" x2="'+(w-padR)+'" y2="'+gy+'" stroke="$grid" stroke-width="1"/>';
              svg += '<text x="'+(padL-4)+'" y="'+(gy+4)+'" text-anchor="end" fill="$sub" font-size="9">'+Math.round(maxV*(1-g/3))+'</text>';
            }
            var step = plotW / Math.max(1, values.length);
            if (type === 'line') {
              var pts = values.map(function(v,i){
                var x = padL + step*(i+0.5);
                var y = padT + plotH*(1 - Math.max(0,v)/maxV);
                return [x,y];
              });
              svg += '<polyline fill="none" stroke="#E05A47" stroke-width="2.4" points="'+pts.map(function(p){return p[0]+','+p[1];}).join(' ')+'"/>';
              pts.forEach(function(p,i){
                var lbl = esc(labels[i] != null ? labels[i] : i);
                var lblShort = esc(String(labels[i] != null ? labels[i] : i).slice(0,6));
                svg += '<circle cx="'+p[0]+'" cy="'+p[1]+'" r="4.5" fill="#E05A47" data-l="'+lbl+'" data-v="'+values[i]+'"/>';
                svg += '<text x="'+p[0]+'" y="'+(h-10)+'" text-anchor="middle" fill="$sub" font-size="9">'+lblShort+'</text>';
              });
            } else {
              var bw = Math.min(34, step * 0.62);
              values.forEach(function(v,i){
                var bh = plotH * Math.max(0,v)/maxV;
                var bx = padL + step*i + (step - bw)/2;
                var by = padT + plotH - bh;
                var col = palette[i % palette.length];
                var lbl = esc(labels[i] != null ? labels[i] : i);
                var lblShort = esc(String(labels[i] != null ? labels[i] : i).slice(0,6));
                svg += '<rect x="'+bx+'" y="'+by+'" width="'+bw+'" height="'+bh+'" rx="4" fill="'+col+'" data-l="'+lbl+'" data-v="'+v+'"/>';
                svg += '<text x="'+(bx+bw/2)+'" y="'+(h-10)+'" text-anchor="middle" fill="$sub" font-size="9">'+lblShort+'</text>';
              });
            }
            svg += '</svg>';
          }
          root.innerHTML = svg;
          root.addEventListener('click', function(ev){
            var el = ev.target;
            if (el && el.getAttribute && el.getAttribute('data-v') !== null) {
              tip.textContent = el.getAttribute('data-l') + ': ' + el.getAttribute('data-v');
            }
          });
        })();
        </script></body></html>
    """.trimIndent()
}

/**
 * Renders Mermaid diagrams inline with an instant offline SVG graph layout fallback so diagrams
 * render crisply even without CDN access (and upgrades if Mermaid CDN loads cleanly).
 */
internal fun buildOfflineMermaidPreviewHtml(mermaidSrc: String, dark: Boolean): String {
    val bg = if (dark) "#141417" else "#FAF9F7"
    val card = if (dark) "#222228" else "#FFFFFF"
    val stroke = if (dark) "#3F3F46" else "#D4D4D8"
    val fg = if (dark) "#F4F4F5" else "#18181B"
    val accent = "#E05A47"
    val escaped = quoteScriptSafe(mermaidSrc)
    return """
        <!doctype html>
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
          body{margin:0;padding:12px;background:$bg;color:$fg;font-family:-apple-system,BlinkMacSystemFont,sans-serif;}
          #root{display:flex;justify-content:center;align-items:center;min-height:180px;}
          svg{max-width:100%;height:auto;}
        </style></head><body>
        <div id="root"></div>
        <script>
        (function(){
          var src = $escaped;
          var root = document.getElementById('root');
          function renderFallback(){
            var lines = src.split('\n').map(function(l){return l.trim();}).filter(Boolean);
            var nodes = [], nodeMap = {}, edges = [];
            function ensureNode(id, label){
              if(!nodeMap[id]){ nodeMap[id]={id:id,label:label||id}; nodes.push(nodeMap[id]); }
              else if(label && nodeMap[id].label===id){ nodeMap[id].label=label; }
            }
            function parseTok(tok){
              var m = tok.match(/^([A-Za-z0-9_]+)\s*[\[\(\{"]+([^\]\)\}"]+)[\]\)\}"]/);
              if(m) return {id:m[1], label:m[2].trim()};
              var clean = tok.replace(/[^A-Za-z0-9_\u4e00-\u9fa5 -]/g,'').trim();
              return {id:clean||'N', label:clean||'Node'};
            }
            lines.forEach(function(l){
              if(/^(graph|flowchart|sequenceDiagram|stateDiagram|classDiagram)/i.test(l)) return;
              var em = l.match(/^(.+?)\s*(?:-->|==>|-.->|--|->)\s*(?:\|([^|]+)\|)?\s*(.+)$/);
              if(em){
                var a = parseTok(em[1].trim()), b = parseTok(em[3].trim());
                ensureNode(a.id, a.label); ensureNode(b.id, b.label);
                edges.push({from:a.id, to:b.id, label:(em[2]||'').trim()});
              }
            });
            if(!nodes.length){
              root.innerHTML = '<pre style="font-size:12px;white-space:pre-wrap;margin:0;">'+src.replace(/</g,'&lt;')+'</pre>';
              return;
            }
            var w = 340, nodeW = 190, nodeH = 38, gapY = 56;
            var h = Math.max(160, nodes.length * gapY + 24);
            var pos = {};
            nodes.forEach(function(n, idx){ pos[n.id] = {x:(w-nodeW)/2, y:16 + idx*gapY}; });
            var svg = '<svg viewBox="0 0 '+w+' '+h+'" xmlns="http://www.w3.org/2000/svg">';
            svg += '<defs><marker id="arr" markerWidth="8" markerHeight="8" refX="7" refY="4" orient="auto"><path d="M0,1 L7,4 L0,7 Z" fill="$accent"/></marker></defs>';
            edges.forEach(function(e){
              var p1 = pos[e.from], p2 = pos[e.to];
              if(!p1||!p2) return;
              var x1 = p1.x + nodeW/2, y1 = p1.y + nodeH;
              var x2 = p2.x + nodeW/2, y2 = p2.y;
              svg += '<path d="M'+x1+','+y1+' L'+x2+','+(y2-2)+'" stroke="$accent" stroke-width="1.6" fill="none" marker-end="url(#arr)"/>';
              if(e.label){
                svg += '<text x="'+(x1+8)+'" y="'+((y1+y2)/2)+'" fill="$fg" opacity="0.7" font-size="10">'+e.label.replace(/</g,'&lt;')+'</text>';
              }
            });
            nodes.forEach(function(n){
              var p = pos[n.id];
              svg += '<rect x="'+p.x+'" y="'+p.y+'" width="'+nodeW+'" height="'+nodeH+'" rx="10" fill="$card" stroke="$stroke" stroke-width="1.2"/>';
              svg += '<text x="'+(p.x+nodeW/2)+'" y="'+(p.y+23)+'" text-anchor="middle" fill="$fg" font-size="12" font-weight="600">'+n.label.slice(0,22).replace(/</g,'&lt;')+'</text>';
            });
            svg += '</svg>';
            root.innerHTML = svg;
          }
          renderFallback();
        })();
        </script></body></html>
    """.trimIndent()
}

/**
 * Extracts 2-5 concise selectable choice chips when an assistant prompt or `ask_user`
 * offers clear numbered/lettered options (matching Desktop's `extractOptions`).
 */
fun extractQuickOptions(text: String): List<String> =
    com.dra.app.harness.HarnessCore.extractQuickOptions(text)

fun looksLikeUnifiedDiff(code: String): Boolean {
    val lines = code.lines()
    if (lines.any { it.startsWith("--- ") || it.startsWith("+++ ") || it.startsWith("@@ ") || it.startsWith("diff --git ") }) {
        return true
    }
    var plus = 0
    var minus = 0
    for (l in lines) {
        if (l.startsWith("+") && !l.startsWith("+++ ")) plus++
        else if (l.startsWith("-") && !l.startsWith("--- ")) minus++
    }
    return plus > 0 && minus > 0
}

/**
 * Unified colored Diff viewer used across chat turns, Markdown diff blocks,
 * Workspace Changes / File Viewer, and the Git panel.
 *
 * NOTE: Nested `.verticalScroll()` inside a parent `LazyColumn` locks vertical scrolling on Android.
 * By default `enableVerticalScroll = false` (uses clean line folding instead) so parent lists always
 * scroll smoothly.
 */
@Composable
fun DiffLinesViewer(
    diffText: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 200,
    maxHeight: androidx.compose.ui.unit.Dp = 260.dp,
    zh: Boolean = true,
    enableVerticalScroll: Boolean = false
) {
    val skin = LocalSkin.current
    val lines = androidx.compose.runtime.remember(diffText) { diffText.lines() }
    val collapseLimit = if (enableVerticalScroll) maxLines else 36
    var expanded by androidx.compose.runtime.remember(diffText) { mutableStateOf(lines.size <= collapseLimit) }
    val limit = if (expanded) maxLines else collapseLimit
    val shown = lines.take(limit)

    Column(modifier = modifier.fillMaxWidth()) {
        val scrollMod = if (enableVerticalScroll) {
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .horizontalScroll(rememberScrollState())
                .verticalScroll(rememberScrollState())
        } else {
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        }
        Box(modifier = scrollMod) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                shown.forEach { line ->
                    val isAdd = line.startsWith("+") && !line.startsWith("+++ ") && line != "+++"
                    val isDel = line.startsWith("-") && !line.startsWith("--- ") && line != "---"
                    val isHunk = line.startsWith("@@")
                    val isHdr = line.startsWith("+++ ") || line.startsWith("--- ") || line.startsWith("diff ") || line.startsWith("# ===")
                    val fg = when {
                        isAdd -> skin.ok
                        isDel -> skin.bad
                        isHunk -> skin.accent
                        isHdr -> skin.ink
                        else -> skin.sub
                    }
                    val bg = when {
                        isAdd -> skin.ok.copy(alpha = if (skin.dark) 0.17f else 0.12f)
                        isDel -> skin.bad.copy(alpha = if (skin.dark) 0.17f else 0.11f)
                        isHunk -> skin.accent.copy(alpha = 0.08f)
                        else -> Color.Transparent
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(bg)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Txt(
                            value = if (line.isEmpty()) " " else line,
                            style = T.mono,
                            color = fg,
                            softWrap = false
                        )
                    }
                }
            }
        }
        if (!enableVerticalScroll && lines.size > collapseLimit) {
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(skin.card2)
                    .clickable { expanded = !expanded }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Txt(
                    value = if (expanded) {
                        if (zh) "收起 Diff（共 ${lines.size} 行）" else "Collapse diff (${lines.size} lines)"
                    } else {
                        if (zh) "展开更多（共 ${lines.size} 行）" else "Expand diff (${lines.size} lines)"
                    },
                    style = T.microBold,
                    color = skin.accent
                )
            }
        } else if (lines.size > maxLines) {
            Spacer(Modifier.height(4.dp))
            Txt(
                value = if (zh) "… 共 ${lines.size} 行，仅展示前 $maxLines 行" else "... ${lines.size} lines total",
                style = T.micro,
                color = skin.faint
            )
        }
    }
}
