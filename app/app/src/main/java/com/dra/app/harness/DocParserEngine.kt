package com.dra.app.harness

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/**
 * Pure-Kotlin + Android-native structured document parser for PDF, Word (.docx), and Excel (.xlsx).
 * - DOCX: Extracts heading hierarchy (#..####), paragraphs, and full `<w:tbl>` Markdown tables.
 * - XLSX: Resolves workbook sheet names, shared strings, sparse cell coordinates (`A1`..`Z99`),
 *         and outputs aligned Markdown tables per sheet.
 * - PDF: Inflates FlateDecode streams, decodes `Tj`/`TJ` text operators (ASCII + UTF-16BE hex),
 *        and optionally renders key PDF pages to PNGs via Android `PdfRenderer` for vision LLMs.
 */
object DocParserEngine {

    private fun unzipEntries(bytes: ByteArray, xmlOnly: Boolean = true): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        val maxEntries = 64
        val maxEntryBytes = 8 * 1024 * 1024
        val maxTotalBytes = 16 * 1024 * 1024
        var totalBytes = 0
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                val buf = ByteArray(8192)
                while (entries.size < maxEntries && totalBytes < maxTotalBytes) {
                    val e = zin.nextEntry ?: break
                    val nm = e.name.orEmpty()
                    val want = !e.isDirectory && (!xmlOnly || nm.endsWith(".xml", ignoreCase = true) || nm.endsWith(".rels", ignoreCase = true))
                    if (want) {
                        val bos = java.io.ByteArrayOutputStream()
                        var entryRead = 0
                        while (true) {
                            val n = zin.read(buf)
                            if (n <= 0) break
                            entryRead += n
                            totalBytes += n
                            if (entryRead > maxEntryBytes || totalBytes > maxTotalBytes) break
                            bos.write(buf, 0, n)
                        }
                        if (entryRead <= maxEntryBytes && totalBytes <= maxTotalBytes) {
                            entries[nm] = bos.toByteArray()
                        }
                    }
                    zin.closeEntry()
                }
            }
        } catch (e: Throwable) {
            DraLog.w("DocParserEngine", "Failed unzipping document bytes", e)
        }
        return entries
    }

    private fun unescapeXml(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    private fun stripInlineXml(xml: String): String = unescapeXml(
        xml
            .replace(Regex("<w:tab[^>]*/>"), "\t")
            .replace(Regex("<w:br[^>]*/>|<a:br[^>]*/>"), "\n")
            .replace(Regex("<[^>]+>"), "")
    ).replace(Regex("[ \\t]+"), " ").trim()

    private fun sanitizeCell(raw: String): String =
        raw.replace("\r", "").replace("\n", " ").replace("|", "\\|").trim()

    private fun formatMarkdownTable(rows: List<List<String>>, maxRows: Int = 80): String {
        val nonEmpty = rows.filter { r -> r.any { it.isNotBlank() } }
        if (nonEmpty.isEmpty()) return ""
        val cols = nonEmpty.maxOf { it.size }.coerceIn(1, 20)
        val shown = nonEmpty.take(maxRows)
        val sb = StringBuilder()
        val header = List(cols) { c -> sanitizeCell(shown.first().getOrNull(c).orEmpty()).ifBlank { "Col${c + 1}" } }
        sb.append("| ").append(header.joinToString(" | ")).append(" |\n")
        sb.append("| ").append(List(cols) { "---" }.joinToString(" | ")).append(" |\n")
        for (r in shown.drop(1)) {
            val cells = List(cols) { c -> sanitizeCell(r.getOrNull(c).orEmpty()) }
            sb.append("| ").append(cells.joinToString(" | ")).append(" |\n")
        }
        if (nonEmpty.size > maxRows) {
            sb.append("*(共 ${nonEmpty.size} 行，仅展示前 $maxRows 行)*\n")
        }
        return sb.toString().trimEnd()
    }

    /**
     * Parses `.docx` preserving headings, paragraphs, and Word tables as Markdown.
     */
    fun parseDocxStructured(bytes: ByteArray): String {
        val entries = unzipEntries(bytes)
        val docBytes = entries["word/document.xml"] ?: return "(DOCX missing word/document.xml)"
        val xml = String(docBytes, Charsets.UTF_8)
        val bodyXml = xml.substringAfter("<w:body", "").substringAfter(">", "").substringBeforeLast("</w:body>", "")
        if (bodyXml.isBlank()) return stripInlineXml(xml)

        val out = StringBuilder()
        // Walk top-level <w:tbl> and <w:p> in document order
        val tokenRe = Regex("<w:tbl\\b[^>]*>.*?</w:tbl>|<w:p\\b[^>]*>.*?</w:p>", RegexOption.DOT_MATCHES_ALL)
        val pStyleRe = Regex("""<w:pStyle\b[^>]*w:val="([^"]+)"""")
        val rowRe = Regex("<w:tr\\b[^>]*>.*?</w:tr>", RegexOption.DOT_MATCHES_ALL)
        val cellRe = Regex("<w:tc\\b[^>]*>.*?</w:tc>", RegexOption.DOT_MATCHES_ALL)

        for (m in tokenRe.findAll(bodyXml)) {
            val block = m.value
            if (block.startsWith("<w:tbl")) {
                val rows = ArrayList<List<String>>()
                for (rm in rowRe.findAll(block)) {
                    val cells = cellRe.findAll(rm.value).map { cm ->
                        stripInlineXml(cm.value).replace("\n", " ")
                    }.toList()
                    if (cells.isNotEmpty()) rows.add(cells)
                }
                val mdTable = formatMarkdownTable(rows)
                if (mdTable.isNotBlank()) {
                    if (out.isNotEmpty()) out.append("\n\n")
                    out.append(mdTable)
                }
            } else {
                val text = stripInlineXml(block)
                if (text.isBlank()) continue
                val style = pStyleRe.find(block)?.groupValues?.getOrNull(1).orEmpty().lowercase()
                val headingLevel = when {
                    style.contains("heading1") || style == "1" || style == "title" -> 1
                    style.contains("heading2") || style == "2" || style == "subtitle" -> 2
                    style.contains("heading3") || style == "3" -> 3
                    style.contains("heading4") || style == "4" -> 4
                    else -> 0
                }
                if (out.isNotEmpty()) out.append("\n\n")
                if (headingLevel > 0) {
                    out.append("#".repeat(headingLevel)).append(' ').append(text)
                } else {
                    out.append(text)
                }
            }
        }
        return out.toString().trim().ifBlank { "(DOCX 无可提取文本)" }
    }

    /**
     * Converts Excel column letters (`A`, `B`, ..., `AA`) to 0-based index.
     */
    internal fun excelColToIndex(ref: String): Int {
        var idx = 0
        for (ch in ref.uppercase()) {
            if (ch in 'A'..'Z') {
                idx = idx * 26 + (ch - 'A' + 1)
            } else break
        }
        return (idx - 1).coerceAtLeast(0)
    }

    /**
     * Parses `.xlsx` across all sheets with proper sheet names & sparse column alignment into Markdown.
     */
    fun parseXlsxStructured(bytes: ByteArray, maxSheets: Int = 6, maxRowsPerSheet: Int = 60): String {
        val entries = unzipEntries(bytes)
        if (entries.isEmpty()) return "(XLSX 文件为空或损坏)"

        // 1. Parse sharedStrings.xml
        val shared = ArrayList<String>()
        entries["xl/sharedStrings.xml"]?.let { ss ->
            val raw = String(ss, Charsets.UTF_8)
            val siRe = Regex("<si\\b[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)
            for (m in siRe.findAll(raw)) {
                shared.add(stripInlineXml(m.groupValues[1]))
            }
        }

        // 2. Parse workbook.xml sheet names & resolve targets via xl/_rels/workbook.xml.rels when present
        val relTargets = HashMap<String, String>()
        entries["xl/_rels/workbook.xml.rels"]?.let { rels ->
            val raw = String(rels, Charsets.UTF_8)
            val relRe = Regex("""<Relationship\b([^>]+)/?>""")
            val idRe = Regex("""\bId="([^"]+)"""")
            val targetRe = Regex("""\bTarget="([^"]+)"""")
            for (m in relRe.findAll(raw)) {
                val attrs = m.groupValues[1]
                val rid = idRe.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                val tgt = targetRe.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                if (rid.isNotBlank() && tgt.isNotBlank()) {
                    val norm = if (tgt.startsWith("/")) tgt.removePrefix("/") else "xl/${tgt.removePrefix("./")}"
                    relTargets[rid] = norm
                }
            }
        }

        val orderedSheets = ArrayList<Pair<String, String>>()
        entries["xl/workbook.xml"]?.let { wb ->
            val raw = String(wb, Charsets.UTF_8)
            val shTagRe = Regex("""<sheet\b([^>]+)/?>""")
            val nameRe = Regex("""\bname="([^"]+)"""")
            val rIdRe = Regex("""\br:id="([^"]+)"""")
            for (m in shTagRe.findAll(raw)) {
                val attrs = m.groupValues[1]
                val nm = nameRe.find(attrs)?.groupValues?.getOrNull(1)?.let(::unescapeXml).orEmpty()
                val rid = rIdRe.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                val mappedKey = relTargets[rid]?.takeIf { entries.containsKey(it) }
                if (mappedKey != null) {
                    orderedSheets.add(nm.ifBlank { "Sheet${orderedSheets.size + 1}" } to mappedKey)
                }
            }
        }

        val resolvedSheets: List<Pair<String, String>> = if (orderedSheets.isNotEmpty()) {
            orderedSheets
        } else {
            val fallbackNames = ArrayList<String>()
            entries["xl/workbook.xml"]?.let { wb ->
                val raw = String(wb, Charsets.UTF_8)
                val shRe = Regex("""<sheet\b[^>]*\bname="([^"]+)"""")
                for (m in shRe.findAll(raw)) fallbackNames.add(unescapeXml(m.groupValues[1]))
            }
            entries.keys
                .filter { Regex("^xl/worksheets/sheet\\d+\\.xml$").matches(it) }
                .sortedBy { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: 999 }
                .mapIndexed { idx, key -> (fallbackNames.getOrNull(idx) ?: "Sheet${idx + 1}") to key }
        }
        if (resolvedSheets.isEmpty()) return "(XLSX 中未找到工作表)"

        val rowRe = Regex("<row\\b[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
        val cellRe = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
        val refAttrRe = Regex("""\br="([A-Za-z]+)\d+"""")
        val typeAttrRe = Regex("""\bt="([^"]+)"""")
        val vTagRe = Regex("<v\\b[^>]*>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
        val isTagRe = Regex("<is\\b[^>]*>(.*?)</is>", RegexOption.DOT_MATCHES_ALL)

        val sb = StringBuilder()
        resolvedSheets.take(maxSheets).forEach { (name, key) ->
            val xml = String(entries[key] ?: ByteArray(0), Charsets.UTF_8)
            val rows = ArrayList<List<String>>()
            for (rm in rowRe.findAll(xml)) {
                val sparse = ArrayList<String>()
                var autoCol = 0
                for (cm in cellRe.findAll(rm.groupValues[1])) {
                    val attrs = cm.groupValues[1]
                    val inner = cm.groupValues[2]
                    val colIdx = refAttrRe.find(attrs)?.groupValues?.getOrNull(1)?.let(::excelColToIndex) ?: autoCol
                    val cType = typeAttrRe.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                    val text = when (cType) {
                        "s" -> {
                            val v = vTagRe.find(inner)?.groupValues?.getOrNull(1)?.trim()?.toIntOrNull()
                            if (v != null) shared.getOrNull(v).orEmpty() else ""
                        }
                        "inlineStr" -> isTagRe.find(inner)?.groupValues?.getOrNull(1)?.let(::stripInlineXml).orEmpty()
                        "b" -> if (vTagRe.find(inner)?.groupValues?.getOrNull(1)?.trim() == "1") "TRUE" else "FALSE"
                        else -> unescapeXml(vTagRe.find(inner)?.groupValues?.getOrNull(1)?.trim().orEmpty())
                    }
                    while (sparse.size <= colIdx && sparse.size < 32) sparse.add("")
                    if (colIdx < sparse.size) sparse[colIdx] = text
                    autoCol = colIdx + 1
                }
                if (sparse.any { it.isNotBlank() }) rows.add(sparse)
            }
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("## 工作表：").append(name).append("（").append(rows.size).append(" 行）\n\n")
            val md = formatMarkdownTable(rows, maxRows = maxRowsPerSheet)
            sb.append(md.ifBlank { "*(空工作表)*" })
        }
        if (resolvedSheets.size > maxSheets) {
            sb.append("\n\n*(共 ${resolvedSheets.size} 张工作表，已展示前 $maxSheets 张)*")
        }
        return sb.toString().trim()
    }

    /**
     * Inflates FlateDecode streams inside a PDF and extracts readable `Tj`/`TJ` text operators.
     */
    fun parsePdfTextStructured(bytes: ByteArray): String {
        val textChunks = ArrayList<String>()
        val rawLatin = String(bytes, Charsets.ISO_8859_1)

        // 1. Collect uncompressed content streams + FlateDecode inflated streams
        val contentStreams = ArrayList<String>()
        contentStreams.add(rawLatin)

        var searchPos = 0
        var inflatedStreams = 0
        var totalInflatedBytes = 0
        val maxStreams = 48
        val maxTotalInflatedBytes = 8 * 1024 * 1024
        while (searchPos < bytes.size && inflatedStreams < maxStreams && totalInflatedBytes < maxTotalInflatedBytes) {
            val streamIdx = indexOfAscii(bytes, "stream", searchPos)
            if (streamIdx < 0) break
            var dataStart = streamIdx + 6
            if (dataStart < bytes.size && bytes[dataStart] == '\r'.code.toByte()) dataStart++
            if (dataStart < bytes.size && bytes[dataStart] == '\n'.code.toByte()) dataStart++
            val endIdx = indexOfAscii(bytes, "endstream", dataStart)
            if (endIdx <= dataStart) break
            val headerStart = (streamIdx - 320).coerceAtLeast(0)
            val dictWindow = String(bytes, headerStart, streamIdx - headerStart, Charsets.ISO_8859_1)
            val sliceLen = (endIdx - dataStart).coerceAtMost(2_500_000)
            if (dictWindow.contains("FlateDecode", ignoreCase = true) && sliceLen > 2) {
                val budget = (maxTotalInflatedBytes - totalInflatedBytes).coerceAtMost(2_000_000)
                val inflated = tryInflate(bytes, dataStart, sliceLen, maxOutBytes = budget)
                if (inflated != null && inflated.isNotEmpty()) {
                    inflatedStreams++
                    totalInflatedBytes += inflated.size
                    val s = String(inflated, Charsets.ISO_8859_1)
                    if (s.contains("BT") || s.contains("Tj") || s.contains("TJ")) {
                        contentStreams.add(s)
                    }
                }
            }
            searchPos = endIdx + 9
        }

        val btRe = Regex("BT(.*?)ET", RegexOption.DOT_MATCHES_ALL)
        val combinedTokenRe = Regex(
            """\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*(?:Tj|'|\")|<([0-9A-Fa-f\s]{4,})>\s*Tj|\[(.*?)\]\s*TJ""",
            RegexOption.DOT_MATCHES_ALL
        )
        val partRe = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)|<([0-9A-Fa-f\s]{2,})>""")

        for (stream in contentStreams) {
            for (bt in btRe.findAll(stream)) {
                val body = bt.groupValues[1]
                val lineSb = StringBuilder()
                // Extract Tj literal, Tj hex, and TJ arrays in exact document order
                for (m in combinedTokenRe.findAll(body)) {
                    val lit = m.groupValues[1]
                    val hex = m.groupValues[2]
                    val arr = m.groupValues[3]
                    when {
                        lit.isNotEmpty() -> {
                            val decoded = unescapePdfLiteral(lit)
                            if (decoded.isNotBlank()) lineSb.append(decoded)
                        }
                        hex.isNotEmpty() -> {
                            val decoded = decodePdfHex(hex)
                            if (decoded.isNotBlank()) lineSb.append(decoded)
                        }
                        arr.isNotEmpty() -> {
                            for (pm in partRe.findAll(arr)) {
                                val pLit = pm.groupValues[1]
                                val pHex = pm.groupValues[2]
                                val chunk = if (pLit.isNotEmpty()) unescapePdfLiteral(pLit) else decodePdfHex(pHex)
                                lineSb.append(chunk)
                            }
                        }
                    }
                }
                val cleaned = lineSb.toString().replace(Regex("\\s+"), " ").trim()
                if (cleaned.length >= 2 && cleaned.any { it.isLetterOrDigit() || it.code > 127 }) {
                    textChunks.add(cleaned)
                }
            }
        }

        val dedup = textChunks.distinct().take(600)
        return if (dedup.isNotEmpty()) {
            dedup.joinToString("\n")
        } else {
            "(PDF 文本层采用嵌入字形编码或扫描件图片，共 ${bytes.size / 1024}KB；已自动尝试转为页面图片供多模态识图)"
        }
    }

    /**
     * Renders up to `maxPages` pages of a local PDF file to crisp PNGs in `.drawork/pdf_pages/`
     * using Android's built-in `PdfRenderer`, returning workspace-relative image paths for multimodal LLMs.
     */
    fun renderPdfPagesToWorkspace(
        pdfFile: File,
        wsRootDir: File,
        maxPages: Int = 4,
        targetWidthPx: Int = 1080
    ): Pair<Int, List<String>> {
        if (!pdfFile.isFile) return 0 to emptyList()
        val outRelPaths = ArrayList<String>()
        var totalPages = 0
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    totalPages = renderer.pageCount
                    val count = totalPages.coerceAtMost(maxPages.coerceIn(1, 8))
                    val outDir = File(wsRootDir, ".drawork/pdf_pages").apply { mkdirs() }
                    val prefix = pdfFile.nameWithoutExtension.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "pdf" }
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val scale = (targetWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(1f, 2.5f)
                            val w = (page.width * scale).toInt().coerceIn(320, 1440)
                            val h = (page.height * scale).toInt().coerceIn(320, 2200)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bmp).drawColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val outFile = File(outDir, "${prefix}_p${i + 1}.png")
                                FileOutputStream(outFile).use { fos ->
                                    bmp.compress(Bitmap.CompressFormat.PNG, 90, fos)
                                }
                                outRelPaths.add(".drawork/pdf_pages/${outFile.name}")
                            } finally {
                                runCatching { if (!bmp.isRecycled) bmp.recycle() }
                            }
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            // Safe fallback when running on pure JVM unit tests or corrupted PDF
            DraLog.w("DocParserEngine", "PdfRenderer unavailable or corrupted PDF", e)
        }
        return totalPages to outRelPaths
    }

    private fun indexOfAscii(haystack: ByteArray, needle: String, fromIndex: Int): Int {
        val n = needle.toByteArray(Charsets.ISO_8859_1)
        val max = haystack.size - n.size
        var i = fromIndex.coerceAtLeast(0)
        while (i <= max) {
            var ok = true
            for (j in n.indices) {
                if (haystack[i + j] != n[j]) {
                    ok = false
                    break
                }
            }
            if (ok) return i
            i++
        }
        return -1
    }

    private fun tryInflate(src: ByteArray, offset: Int, length: Int, maxOutBytes: Int = 2_000_000): ByteArray? {
        val inf = Inflater()
        return try {
            inf.setInput(src, offset, length)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (!inf.finished() && total < maxOutBytes) {
                val n = inf.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inf.end()
        }
    }

    private fun unescapePdfLiteral(raw: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    '(', ')', '\\' -> { sb.append(next); i += 2 }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun decodePdfHex(hexRaw: String): String {
        val clean = hexRaw.replace(Regex("\\s+"), "")
        if (clean.length < 2) return ""
        val padded = if (clean.length % 2 == 1) clean + "0" else clean
        val bytes = ByteArray(padded.length / 2)
        for (i in bytes.indices) {
            bytes[i] = padded.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
        return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        } else if (bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] in 32..126) {
            String(bytes, Charsets.UTF_16BE)
        } else {
            val ascii = String(bytes, Charsets.ISO_8859_1)
            if (ascii.all { it.code in 9..126 }) ascii else ""
        }
    }
}
