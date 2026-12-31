package com.dra.app.harness

import android.util.Xml
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ToolOutput(
    val ok: Boolean,
    val step: String,
    val body: String,
    val meta: Map<String, Any?> = emptyMap()
)

/**
 * Single implementation for all local workspace & SAF file, diff, table, and document tools.
 */
class EngineFs(private val ws: WorkspaceManager) {

    fun spillIfHuge(raw: String, tag: String, limitChars: Int = 24_000): String {
        if (raw.length <= limitChars) return raw
        return try {
            val spillDir = File(ws.activeDir(), ".drawork/tool-output").apply { if (!isDirectory) mkdirs() }
            val name = "${tag}_${System.currentTimeMillis()}.txt"
            val f = File(spillDir, name)
            f.writeText(raw, Charsets.UTF_8)
            val head = raw.take(8_000)
            "$head\n\n[Output spilled to ${f.absolutePath} (${raw.length} chars total). Use read_file with offset/limit to inspect further.]"
        } catch (_: Exception) {
            raw.take(limitChars) + "\n...[truncated ${raw.length - limitChars} chars]"
        }
    }

    fun readFile(args: Map<String, Any?>): ToolOutput {
        val path = HarnessCore.mapStr(args, "path")
        if (path.isBlank()) return ToolOutput(false, "read_file: missing path", "Error: 'path' parameter is required.")
        // Allow reading spilled tool outputs even inside .drawork/tool-output
        val spillCheck = File(path)
        var extraMeta: Map<String, Any?> = emptyMap()
        val spillDir = File(ws.activeDir(), ".drawork/tool-output")
        val spillDirCanon = runCatching { spillDir.canonicalPath }.getOrNull().orEmpty()
        val spillCheckCanon = runCatching { spillCheck.canonicalPath }.getOrNull().orEmpty()
        val rawText = if (spillCheck.isAbsolute && spillDirCanon.isNotBlank() && spillCheckCanon.startsWith(spillDirCanon + File.separator) && spillCheck.isFile) {
            spillCheck.readText(Charsets.UTF_8)
        } else {
            val node = ws.nodeFor(path) ?: return ToolOutput(false, "read_file denied", "Error: access denied or invalid path '$path'.")
            if (!node.exists()) return ToolOutput(false, "read_file missing", "Error: file not found: ${node.label}")
            if (node.isDir()) return ToolOutput(false, "read_file is dir", "Error: '${node.label}' is a directory. Use list_dir instead.")
            val fileSize = node.size()
            val maxInlineBytes = 20L * 1024L * 1024L
            if (fileSize > maxInlineBytes) {
                return ToolOutput(false, "read_file too large", "Error: '${node.label}' is ${fileSize / (1024 * 1024)} MB (exceeds 20 MB inline read limit). Use `run_python` or `shell` to inspect slices.")
            }
            val ext = node.nameOf().substringAfterLast('.', "").lowercase()
            if (ext in setOf("docx", "xlsx", "pptx")) {
                val b = node.bytes() ?: return ToolOutput(false, "read_file failed", "Error: unable to read bytes of ${node.label}")
                extractOoxml(ext, b)
            } else if (ext == "pdf") {
                val b = node.bytes() ?: return ToolOutput(false, "read_file failed", "Error: unable to read bytes of ${node.label}")
                val txt = extractPdfText(b)
                var tempPdfToDelete: File? = null
                val rawPdfFile = (node as? FileNode)?.rawFile() ?: run {
                    val tmpPdf = File(ws.activeDir(), ".drawork/tmp_read_${System.currentTimeMillis() % 10000}.pdf")
                    tmpPdf.parentFile?.mkdirs()
                    runCatching { tmpPdf.writeBytes(b); tempPdfToDelete = tmpPdf; tmpPdf }.getOrNull()
                }
                val (totalPages, renderedImgs) = try {
                    if (rawPdfFile != null && rawPdfFile.isFile) {
                        DocParserEngine.renderPdfPagesToWorkspace(rawPdfFile, ws.activeDir(), maxPages = 4)
                    } else 0 to emptyList()
                } finally {
                    runCatching { tempPdfToDelete?.delete() }
                }
                if (renderedImgs.isNotEmpty()) {
                    extraMeta = mapOf("vision_images" to renderedImgs, "pdf_pages" to totalPages)
                }
                buildString {
                    if (totalPages > 0) append("[PDF 共 $totalPages 页；已渲染前 ${renderedImgs.size} 页高清图供视觉理解: ${renderedImgs.joinToString(", ")}]\n\n")
                    append(txt)
                }
            } else {
                node.text() ?: return ToolOutput(false, "read_file failed", "Error: unable to read ${node.label} as UTF-8 text.")
            }
        }
        val offset = HarnessCore.mapInt(args, "offset", 1).coerceAtLeast(1)
        val limit = HarnessCore.mapInt(args, "limit", 0)
        val lines = rawText.lines()
        val sliced = if (offset > 1 || limit > 0) {
            val start = (offset - 1).coerceAtMost(lines.size)
            val end = if (limit > 0) (start + limit).coerceAtMost(lines.size) else lines.size
            lines.subList(start, end).mapIndexed { idx, l -> "${start + idx + 1}: $l" }.joinToString("\n")
        } else {
            rawText
        }
        val finalBody = spillIfHuge(sliced, "read")
        return ToolOutput(true, "read ${path} (${lines.size} lines)", finalBody, meta = extraMeta)
    }

    fun writeFile(args: Map<String, Any?>): ToolOutput = synchronized(FILE_WRITE_LOCK) {
        val path = HarnessCore.mapStr(args, "path")
        if (path.isBlank()) return@synchronized ToolOutput(false, "write_file: missing path", "Error: 'path' is required.")
        val content = HarnessCore.mapStr(args, "content")
        val append = HarnessCore.mapBool(args, "append", false)
        val node = ws.nodeFor(path) ?: return@synchronized ToolOutput(false, "write_file denied", "Error: access denied or invalid path '$path'.")
        val before = if (node.exists() && !node.isDir()) node.text() else null
        val ok = node.put(content, append = append)
        if (!ok) return@synchronized ToolOutput(false, "write_file failed", "Error: failed to write ${node.label}")
        val after = node.text() ?: ""
        ws.recordChange(node.label, before, after)
        val publicMirror = ws.mirrorNodeToPublicDownloads(path, node)
        val extra = if (publicMirror != null) "\n[公开下载目录已同步: $publicMirror]" else ""
        ToolOutput(true, "wrote ${node.label} (${after.length} chars)", "Successfully wrote ${node.label} (${after.toByteArray().size} bytes).$extra")
    }

    fun editFile(args: Map<String, Any?>): ToolOutput = synchronized(FILE_WRITE_LOCK) {
        val path = HarnessCore.mapStr(args, "path")
        val target = HarnessCore.mapStr(args, "old_str").ifEmpty { HarnessCore.mapStr(args, "target") }
        val replacement = HarnessCore.mapStr(args, "new_str").ifEmpty { HarnessCore.mapStr(args, "replacement") }
        if (path.isBlank() || target.isEmpty()) {
            return@synchronized ToolOutput(false, "edit_file invalid args", "Error: 'path' and 'old_str'/'target' are required.")
        }
        val node = ws.nodeFor(path) ?: return@synchronized ToolOutput(false, "edit_file denied", "Error: access denied '$path'.")
        if (!node.exists() || node.isDir()) return@synchronized ToolOutput(false, "edit_file missing", "Error: file not found: ${node.label}")
        val before = node.text() ?: return@synchronized ToolOutput(false, "edit_file unreadable", "Error: unreadable file: ${node.label}")
        val count = Regex.escape(target).toRegex().findAll(before).count()
        if (count == 0) return@synchronized ToolOutput(false, "edit_file no match", "Error: target text not found verbatim in ${node.label}.")
        val after = before.replace(target, replacement)
        if (!node.put(after, append = false)) return@synchronized ToolOutput(false, "edit_file write failed", "Error: failed saving edits to ${node.label}.")
        ws.recordChange(node.label, before, after)
        val publicMirror = ws.mirrorNodeToPublicDownloads(path, node)
        val extra = if (publicMirror != null) "\n[公开下载目录已同步: $publicMirror]" else ""
        ToolOutput(true, "edited ${node.label} ($count replacements)", "Updated ${node.label} ($count occurrence(s) replaced).$extra")
    }

    fun deleteFile(args: Map<String, Any?>): ToolOutput = synchronized(FILE_WRITE_LOCK) {
        val path = HarnessCore.mapStr(args, "path")
        if (path.isBlank()) return@synchronized ToolOutput(false, "delete_file: missing path", "Error: 'path' is required.")
        val node = ws.nodeFor(path) ?: return@synchronized ToolOutput(false, "delete_file denied", "Error: access denied '$path'.")
        if (!node.exists()) return@synchronized ToolOutput(false, "delete_file missing", "Error: path does not exist: ${node.label}")
        val before = if (!node.isDir()) node.text() else null
        if (!node.delete()) return@synchronized ToolOutput(false, "delete_file failed", "Error: could not delete ${node.label}")
        if (before != null) ws.recordChange(node.label, before, null)
        ToolOutput(true, "deleted ${node.label}", "Deleted ${node.label}.")
    }

    fun moveFile(args: Map<String, Any?>): ToolOutput = synchronized(FILE_WRITE_LOCK) {
        val src = HarnessCore.mapStr(args, "src").ifEmpty { HarnessCore.mapStr(args, "from") }
        val dst = HarnessCore.mapStr(args, "dst").ifEmpty { HarnessCore.mapStr(args, "to") }
        val overwrite = HarnessCore.mapBool(args, "overwrite", false)
        if (src.isBlank() || dst.isBlank()) return@synchronized ToolOutput(false, "move_file invalid", "Error: 'src' and 'dst' are required.")
        val sNode = ws.nodeFor(src) ?: return@synchronized ToolOutput(false, "move_file src denied", "Error: access denied '$src'.")
        val dNode = ws.nodeFor(dst) ?: return@synchronized ToolOutput(false, "move_file dst denied", "Error: access denied '$dst'.")
        if (!sNode.exists()) return@synchronized ToolOutput(false, "move_file missing", "Error: source not found: ${sNode.label}")
        val oldText = if (!sNode.isDir()) sNode.text() else null
        if (!sNode.moveTo(dNode, overwrite)) return@synchronized ToolOutput(false, "move_file failed", "Error: failed moving ${sNode.label} -> ${dNode.label} (destination may exist).")
        if (oldText != null) {
            ws.recordChange(sNode.label, oldText, null)
            ws.recordChange(dNode.label, null, dNode.text())
        }
        ToolOutput(true, "moved ${sNode.label} -> ${dNode.label}", "Moved ${sNode.label} to ${dNode.label}.")
    }

    fun listDir(args: Map<String, Any?>): ToolOutput {
        val path = HarnessCore.mapStr(args, "path")
        val node = ws.nodeFor(path) ?: return ToolOutput(false, "list_dir denied", "Error: access denied '$path'.")
        if (!node.exists()) return ToolOutput(false, "list_dir missing", "Error: directory not found: ${node.label}")
        if (!node.isDir()) return ToolOutput(false, "list_dir not dir", "Error: '${node.label}' is a file, not a directory.")
        val kids = node.kids()
        if (kids.isEmpty()) return ToolOutput(true, "listed ${node.label} (empty)", "(empty directory: ${node.label})")
        val lines = kids.joinToString("\n") { k ->
            if (k.isDir()) "[DIR]  ${k.nameOf()}/" else "[FILE] ${k.nameOf()} (${k.size()} B)"
        }
        return ToolOutput(true, "listed ${node.label} (${kids.size} items)", "${node.label}:\n$lines")
    }

    fun searchText(args: Map<String, Any?>): ToolOutput {
        val query = HarnessCore.mapStr(args, "query").ifEmpty { HarnessCore.mapStr(args, "pattern") }
        val path = HarnessCore.mapStr(args, "path")
        if (query.isBlank()) return ToolOutput(false, "search_text empty query", "Error: 'query' is required.")
        val root = ws.nodeFor(path) ?: return ToolOutput(false, "search_text denied", "Error: access denied '$path'.")
        if (!root.exists()) return ToolOutput(false, "search_text missing", "Error: not found: ${root.label}")
        val files = if (root.isDir()) root.walkFiles() else listOf(root)
        val regex = try { Regex(query, RegexOption.IGNORE_CASE) } catch (_: Exception) { null }
        val hits = ArrayList<String>()
        for (f in files) {
            if (f.size() > 2_000_000L) continue
            val t = f.text() ?: continue
            t.lines().forEachIndexed { idx, line ->
                val matched = if (regex != null) regex.containsMatchIn(line) else line.contains(query, ignoreCase = true)
                if (matched) {
                    hits.add("${f.label}:${idx + 1}: ${line.trim()}")
                }
            }
        }
        val body = if (hits.isEmpty()) "No matches found for '$query' in ${root.label}."
        else spillIfHuge(hits.joinToString("\n"), "search")
        return ToolOutput(true, "search '$query': ${hits.size} hits", body)
    }

    fun diffChanges(args: Map<String, Any?>): ToolOutput {
        val path = HarnessCore.mapStr(args, "path")
        val list = ws.getChanges().let { all ->
            if (path.isBlank()) all else all.filter { it.path.endsWith(path) || it.path == path }
        }
        if (list.isEmpty()) return ToolOutput(true, "diff (clean)", "No pending file modifications in current session.")
        val combined = list.joinToString("\n\n") { "[${it.status}] ${it.path} (+${it.additions}/-${it.deletions})\n${it.diffText}" }
        return ToolOutput(true, "diff (${list.size} files)", spillIfHuge(combined, "diff"))
    }

    fun readTable(args: Map<String, Any?>): ToolOutput {
        val path = HarnessCore.mapStr(args, "path")
        if (path.isBlank()) return ToolOutput(false, "read_table missing path", "Error: 'path' is required.")
        val node = ws.nodeFor(path) ?: return ToolOutput(false, "read_table denied", "Error: access denied '$path'.")
        if (!node.exists() || node.isDir()) return ToolOutput(false, "read_table missing", "Error: file not found: ${node.label}")
        val tblSize = node.size()
        if (tblSize > 20L * 1024L * 1024L) {
            return ToolOutput(false, "read_table too large", "Error: table '${node.label}' (${tblSize / (1024 * 1024)} MB) exceeds 20 MB inline limit. Use `run_python` to stream rows.")
        }
        val b = node.bytes() ?: return ToolOutput(false, "read_table unreadable", "Error: cannot read ${node.label}")
        val ext = node.nameOf().substringAfterLast('.', "").lowercase()
        val rows: List<List<String>> = when (ext) {
            "xlsx" -> parseXlsxRows(b, HarnessCore.mapStr(args, "sheet"))
            "tsv" -> String(b, Charsets.UTF_8).lines().filter { it.isNotBlank() }.map { it.split('\t') }
            else -> parseCsvRows(String(b, Charsets.UTF_8))
        }
        if (rows.isEmpty()) return ToolOutput(true, "read_table (empty)", "(empty table)")
        val limit = HarnessCore.mapInt(args, "limit", 200).coerceAtLeast(1)
        val preview = rows.take(limit).mapIndexed { i, r -> "[$i] ${r.joinToString(" | ")}" }.joinToString("\n")
        val jsonRows = JsonCodec.write(mapOf("headers" to rows.first(), "totalRows" to rows.size, "rows" to rows.take(limit)))
        return ToolOutput(true, "read_table ${node.label} (${rows.size} rows)", "$preview\n\nJSON:\n${spillIfHuge(jsonRows, "table")}")
    }

    @Suppress("UNCHECKED_CAST")
    fun exportFile(args: Map<String, Any?>): ToolOutput {
        val path = HarnessCore.mapStr(args, "path")
        if (path.isBlank()) return ToolOutput(false, "export_file missing path", "Error: 'path' is required.")
        val format = HarnessCore.mapStr(args, "format").lowercase().ifBlank { path.substringAfterLast('.', "txt").lowercase() }
        val node = ws.nodeFor(path) ?: return ToolOutput(false, "export_file denied", "Error: access denied '$path'.")
        val content = HarnessCore.mapStr(args, "content")
        val rows = (args["rows"] as? List<*>)?.map { r -> (r as? List<*>)?.map { it?.toString().orEmpty() } ?: listOf(r?.toString().orEmpty()) }
        val beforeText = if (node.exists() && node.size() <= 512_000L && format in setOf("csv", "txt", "md", "json", "html", "xml")) {
            runCatching { node.text() }.getOrNull()
        } else null
        val ok = when (format) {
            "xlsx" -> {
                val r = rows ?: content.lines().filter { it.isNotBlank() }.map { it.split('\t', ',') }
                node.putBytes(writeXlsxBytes(r), append = false)
            }
            "docx" -> node.putBytes(writeDocxBytes(content.ifBlank { rows?.joinToString("\n") { it.joinToString("  ") }.orEmpty() }), append = false)
            "pdf" -> node.putBytes(writeSimplePdfBytes(content.ifBlank { rows?.joinToString("\n") { it.joinToString("  ") }.orEmpty() }), append = false)
            "csv" -> {
                val csv = rows?.joinToString("\n") { row -> row.joinToString(",") { cell -> if (',' in cell || '"' in cell || '\n' in cell) "\"${cell.replace("\"", "\"\"")}\"" else cell } } ?: content
                node.put(csv, append = false)
            }
            else -> node.put(content, append = false)
        }
        if (!ok) return ToolOutput(false, "export_file failed", "Error: could not export ${node.label} ($format).")
        val afterText = if (node.size() <= 512_000L && format in setOf("csv", "txt", "md", "json", "html", "xml")) {
            runCatching { node.text() }.getOrNull()
        } else null
        ws.recordChange(node.label, beforeText, afterText)
        val publicMirror = ws.mirrorNodeToPublicDownloads(path, node)
        val extra = if (publicMirror != null) "\n[公开下载目录已同步: $publicMirror]" else ""
        return ToolOutput(true, "exported ${node.label} ($format)", "Exported $format file to ${node.label} (${node.size()} bytes).$extra")
    }

    companion object {
        private val FILE_WRITE_LOCK = Any()

        fun parseCsvRows(text: String): List<List<String>> {
            val rows = ArrayList<List<String>>()
            var row = ArrayList<String>()
            val cell = StringBuilder()
            var inQ = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (inQ) {
                    if (c == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ }
                        else inQ = false
                    } else cell.append(c)
                } else {
                    when (c) {
                        '"' -> inQ = true
                        ',' -> { row.add(cell.toString()); cell.clear() }
                        '\r' -> Unit
                        '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = ArrayList() }
                        else -> cell.append(c)
                    }
                }
                i++
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
            return rows.filter { it.any { c -> c.isNotBlank() } }
        }

        fun extractOoxml(ext: String, bytes: ByteArray): String {
            val entries = HashMap<String, ByteArray>()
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
                        if (!e.isDirectory && nm.endsWith(".xml", ignoreCase = true)) {
                            val bos = ByteArrayOutputStream()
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
            } catch (e: Exception) {
                return "Error reading $ext archive: ${e.message}"
            }
            val sb = StringBuilder()
            when (ext) {
                "docx" -> {
                    sb.append(DocParserEngine.parseDocxStructured(bytes)).append('\n')
                    entries.filterKeys { Regex("^word/(header|footer|footnotes|endnotes)\\d*\\.xml$").matches(it) }
                        .toSortedMap().values.forEach {
                            val extra = stripXmlTags(String(it, Charsets.UTF_8))
                            if (extra.isNotBlank()) sb.append('\n').append(extra)
                        }
                }
                "pptx" -> {
                    entries.keys.filter { Regex("^ppt/slides/slide\\d+\\.xml$").matches(it) }
                        .sortedBy { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: 0 }
                        .forEach { s ->
                            sb.append("--- $s ---\n")
                            entries[s]?.let { sb.append(stripXmlTags(String(it, Charsets.UTF_8))).append('\n') }
                        }
                }
                "xlsx" -> {
                    sb.append(DocParserEngine.parseXlsxStructured(bytes)).append('\n')
                }
            }
            return sb.toString().trim().ifBlank { "(no text extracted from $ext)" }
        }

        private fun stripXmlTags(xml: String): String = xml
            .replace(Regex("<w:tab[^>]*/>"), "\t")
            .replace(Regex("<w:br[^>]*/>|<a:br[^>]*/>"), "\n")
            .replace(Regex("</w:p>|</a:p>|</text:p>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")
            .trim()

        fun parseXlsxRows(bytes: ByteArray, sheetFilter: String): List<List<String>> {
            val entries = HashMap<String, ByteArray>()
            val maxEntries = 64
            val maxEntryBytes = 8 * 1024 * 1024
            val maxTotalBytes = 16 * 1024 * 1024
            val maxRows = 10_000
            val maxCols = 512
            var totalBytes = 0
            try {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                    val buf = ByteArray(8192)
                    while (entries.size < maxEntries && totalBytes < maxTotalBytes) {
                        val e = zin.nextEntry ?: break
                        val nm = e.name.orEmpty().replace('\\', '/')
                        if (!e.isDirectory && !nm.contains("..") && (nm.endsWith(".xml", ignoreCase = true) || nm.endsWith(".rels", ignoreCase = true))) {
                            val bos = ByteArrayOutputStream()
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
            } catch (_: Exception) { return emptyList() }
            val shared = ArrayList<String>()
            entries["xl/sharedStrings.xml"]?.let { ss ->
                val raw = String(ss, Charsets.UTF_8)
                raw.split("<si>").drop(1).forEach { blk ->
                    shared.add(stripXmlTags(blk.substringBefore("</si>")))
                }
            }
            val sheetKeys = entries.keys.filter { Regex("^xl/worksheets/sheet\\d+\\.xml$").matches(it) }.sortedBy {
                Regex("\\d+").find(it)?.value?.toIntOrNull() ?: 0
            }
            val namedSheetKey = if (sheetFilter.isNotBlank()) {
                val wbBytes = entries["xl/workbook.xml"]
                val wbRelsBytes = entries["xl/_rels/workbook.xml.rels"]
                if (wbBytes != null && wbRelsBytes != null) {
                    val wbStr = String(wbBytes, Charsets.UTF_8)
                    val relsStr = String(wbRelsBytes, Charsets.UTF_8)
                    val sheetMatch = Regex("""<sheet\b[^>]*\bname="([^"]*)"[^>]*\br:id="([^"]*)"[^>]*/>""", RegexOption.IGNORE_CASE)
                        .findAll(wbStr)
                        .firstOrNull { it.groupValues[1].contains(sheetFilter, ignoreCase = true) }
                    val rId = sheetMatch?.groupValues?.get(2).orEmpty()
                    if (rId.isNotBlank()) {
                        val target = Regex("""<Relationship\b[^>]*\bId="${Regex.escape(rId)}"[^>]*\bTarget="([^"]*)"[^>]*/>""", RegexOption.IGNORE_CASE)
                            .find(relsStr)?.groupValues?.get(1).orEmpty().trimStart('/')
                        if (target.isNotBlank()) {
                            val normalized = if (target.startsWith("xl/")) target else "xl/$target"
                            if (entries.containsKey(normalized)) normalized else null
                        } else null
                    } else null
                } else null
            } else null
            val targetKey = namedSheetKey
                ?: if (sheetFilter.isNotBlank()) sheetKeys.firstOrNull { it.contains(sheetFilter, true) } ?: sheetKeys.firstOrNull() else sheetKeys.firstOrNull()
            val sheetBytes = targetKey?.let { entries[it] } ?: return emptyList()
            val out = ArrayList<List<String>>()
            fun excelColToIndex(ref: String?): Int? {
                if (ref.isNullOrBlank()) return null
                var col = 0
                var sawLetter = false
                for (ch in ref) {
                    if (ch in 'A'..'Z') {
                        col = col * 26 + (ch - 'A' + 1)
                        sawLetter = true
                    } else if (ch in 'a'..'z') {
                        col = col * 26 + (ch - 'a' + 1)
                        sawLetter = true
                    } else break
                }
                return if (sawLetter) (col - 1).coerceAtLeast(0) else null
            }
            fun putCellValue(rowBuf: ArrayList<String>, colIdx: Int?, text: String) {
                val targetCol = colIdx ?: rowBuf.size
                if (targetCol >= maxCols) return
                while (rowBuf.size < targetCol) rowBuf.add("")
                if (targetCol < rowBuf.size) rowBuf[targetCol] = text else rowBuf.add(text)
            }
            try {
                val dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = false
                    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                }
                val doc = dbf.newDocumentBuilder().parse(ByteArrayInputStream(sheetBytes))
                val rowNodes = doc.getElementsByTagName("row")
                for (rIdx in 0 until minOf(rowNodes.length, maxRows)) {
                    val rowEl = rowNodes.item(rIdx) as? org.w3c.dom.Element ?: continue
                    val curRow = ArrayList<String>()
                    val cellNodes = rowEl.getElementsByTagName("c")
                    for (cIdx in 0 until cellNodes.length) {
                        val cEl = cellNodes.item(cIdx) as? org.w3c.dom.Element ?: continue
                        val cellType = cEl.getAttribute("t") ?: ""
                        val cellColIdx = excelColToIndex(cEl.getAttribute("r"))
                        if (cellType == "inlineStr") {
                            val tNodes = cEl.getElementsByTagName("t")
                            val sb = StringBuilder()
                            for (ti in 0 until tNodes.length) sb.append(tNodes.item(ti).textContent.orEmpty())
                            putCellValue(curRow, cellColIdx, sb.toString())
                        } else {
                            val vNodes = cEl.getElementsByTagName("v")
                            if (vNodes.length > 0) {
                                val rawV = vNodes.item(0).textContent.orEmpty()
                                val text = if (cellType == "s") {
                                    rawV.toIntOrNull()?.let { idx -> shared.getOrNull(idx) } ?: rawV
                                } else rawV
                                putCellValue(curRow, cellColIdx, text)
                            }
                        }
                    }
                    if (curRow.isNotEmpty()) out.add(curRow)
                }
            } catch (e: Exception) {
                DraLog.w("EngineFs", "Failed parsing XLSX sheet XML", e)
            }
            return out
        }

        fun extractPdfText(bytes: ByteArray): String =
            DocParserEngine.parsePdfTextStructured(bytes)

        private fun stripIllegalXmlControlChars(raw: String): String {
            val sb = StringBuilder(raw.length)
            for (ch in raw) {
                val code = ch.code
                if (code == 0x09 || code == 0x0A || code == 0x0D || (code >= 0x20 && code != 0xFFFE && code != 0xFFFF)) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun xmlSafeEscape(raw: String): String =
            stripIllegalXmlControlChars(raw)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")

        internal fun excelColName(zeroBasedIndex: Int): String {
            var n = zeroBasedIndex.coerceAtLeast(0)
            val sb = StringBuilder()
            while (true) {
                sb.append(('A'.code + (n % 26)).toChar())
                n = (n / 26) - 1
                if (n < 0) break
            }
            return sb.reverse().toString()
        }

        fun writeDocxBytes(text: String): ByteArray {
            val out = ByteArrayOutputStream()
            val paras = text.lines().joinToString("") { line -> "<w:p><w:r><w:t>${xmlSafeEscape(line)}</w:t></w:r></w:p>" }
            val docXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paras<w:sectPr/></w:body></w:document>"""
            val typesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""
            val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""
            ZipOutputStream(out).use { z ->
                for ((n, c) in listOf("[Content_Types].xml" to typesXml, "_rels/.rels" to relsXml, "word/document.xml" to docXml)) {
                    z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray(Charsets.UTF_8)); z.closeEntry()
                }
            }
            return out.toByteArray()
        }

        fun writeXlsxBytes(rows: List<List<String>>): ByteArray {
            val out = ByteArrayOutputStream()
            val rowsXml = rows.mapIndexed { rIdx, r ->
                val rowNum = rIdx + 1
                val cells = r.mapIndexed { cIdx, c ->
                    val ref = "${excelColName(cIdx)}$rowNum"
                    val trimmed = c.trim()
                    val n = trimmed.toDoubleOrNull()
                    val isLeadingZeroCode = trimmed.length > 1 && trimmed.startsWith("0") && !trimmed.startsWith("0.")
                    if (n != null && n.isFinite() && trimmed.isNotBlank() && !isLeadingZeroCode) {
                        "<c r=\"$ref\"><v>$trimmed</v></c>"
                    } else {
                        "<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xmlSafeEscape(c)}</t></is></c>"
                    }
                }.joinToString("")
                "<row r=\"$rowNum\">$cells</row>"
            }.joinToString("")
            val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$rowsXml</sheetData></worksheet>"""
            val wbXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>"""
            val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>"""
            val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
            val types = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>"""
            ZipOutputStream(out).use { z ->
                for ((n, c) in listOf(
                    "[Content_Types].xml" to types,
                    "_rels/.rels" to rootRels,
                    "xl/workbook.xml" to wbXml,
                    "xl/_rels/workbook.xml.rels" to wbRels,
                    "xl/worksheets/sheet1.xml" to sheetXml
                )) {
                    z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray(Charsets.UTF_8)); z.closeEntry()
                }
            }
            return out.toByteArray()
        }

        fun writeSimplePdfBytes(text: String): ByteArray {
            // 在 Android 真机上优先用原生 PdfDocument（完整支持中文与多页排版），单测 JVM 环境下自动回退纯 ASCII PDF
            runCatching {
                val doc = android.graphics.pdf.PdfDocument()
                try {
                    val pageW = 595
                    val pageH = 842
                    val marginX = 44f
                    val marginTop = 52f
                    val lineH = 18f
                    val maxLinesPerPage = 40
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.BLACK
                        textSize = 11.5f
                    }
                    val wrapped = ArrayList<String>()
                    for (rawLine in text.lines()) {
                        if (rawLine.isEmpty()) { wrapped.add(""); continue }
                        var start = 0
                        while (start < rawLine.length) {
                            val count = paint.breakText(rawLine, start, rawLine.length, true, pageW - marginX * 2, null).coerceAtLeast(1)
                            wrapped.add(rawLine.substring(start, start + count))
                            start += count
                        }
                    }
                    if (wrapped.isEmpty()) wrapped.add("")
                    val totalPages = ((wrapped.size + maxLinesPerPage - 1) / maxLinesPerPage).coerceAtLeast(1)
                    for (p in 0 until totalPages) {
                        val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, p + 1).create()
                        val page = doc.startPage(pageInfo)
                        var y = marginTop
                        val slice = wrapped.subList(p * maxLinesPerPage, minOf(wrapped.size, (p + 1) * maxLinesPerPage))
                        for (line in slice) {
                            page.canvas.drawText(line, marginX, y, paint)
                            y += lineH
                        }
                        doc.finishPage(page)
                    }
                    val bos = ByteArrayOutputStream()
                    doc.writeTo(bos)
                    val out = bos.toByteArray()
                    if (out.isNotEmpty()) return out
                } finally {
                    runCatching { doc.close() }
                }
            }
            val safeLines = text.lines().take(55).map { l ->
                l.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)").take(95)
            }
            val streamText = buildString {
                append("BT\n/F1 11 Tf\n50 760 Td\n14 TL\n")
                for (l in safeLines) {
                    append("(").append(l).append(") Tj T*\n")
                }
                append("ET\n")
            }
            val objs = listOf(
                "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n",
                "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n",
                "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj\n",
                "4 0 obj << /Length ${streamText.toByteArray(Charsets.ISO_8859_1).size} >> stream\n${streamText}endstream endobj\n",
                "5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n"
            )
            val sb = StringBuilder("%PDF-1.4\n")
            val offsets = ArrayList<Int>()
            for (o in objs) { offsets.add(sb.length); sb.append(o) }
            val xrefStart = sb.length
            sb.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
            for (off in offsets) sb.append("%010d 00000 n \n".format(off))
            sb.append("trailer << /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
            return sb.toString().toByteArray(Charsets.ISO_8859_1)
        }

        private fun htmlEscapeText(raw: String): String =
            raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        private fun mergeInlineStyle(existingAttrs: String, stylePatch: Map<String, String>): String {
            if (stylePatch.isEmpty()) return existingAttrs
            val styleRegex = Regex("""\bstyle\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
            val styleMap = LinkedHashMap<String, String>()
            val oldMatch = styleRegex.find(existingAttrs)
            if (oldMatch != null) {
                val rawStyle = oldMatch.groupValues[1].ifEmpty { oldMatch.groupValues[2] }
                for (decl in rawStyle.split(';')) {
                    val idx = decl.indexOf(':')
                    if (idx > 0) {
                        val k = decl.substring(0, idx).trim().lowercase()
                        val v = decl.substring(idx + 1).trim()
                        if (k.isNotEmpty() && v.isNotEmpty() && k != "outline" && k != "outline-offset") {
                            styleMap[k] = v
                        }
                    }
                }
            }
            for ((k, v) in stylePatch) {
                val key = k.trim().lowercase()
                val value = v.trim()
                if (key.isEmpty()) continue
                if (value.isEmpty()) styleMap.remove(key) else styleMap[key] = value
            }
            val newStyleStr = styleMap.entries.joinToString("; ") { "${it.key}: ${it.value}" }
            val stripped = styleRegex.replace(existingAttrs, "").trim()
            if (newStyleStr.isEmpty()) return if (stripped.isEmpty()) "" else " $stripped"
            return if (stripped.isEmpty()) " style=\"$newStyleStr\"" else " $stripped style=\"$newStyleStr\""
        }

        /**
         * Updates the matching HTML tag's inner text and/or inline styles directly in local source HTML.
         * Returns updated HTML if a deterministic match was found, or `null` if no safe match existed.
         */
        fun patchHtmlElementSource(
            html: String,
            tag: String,
            oldText: String,
            newText: String,
            stylePatch: Map<String, String> = emptyMap()
        ): String? {
            val cleanTag = tag.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
            val trimmedOld = oldText.trim()
            if (cleanTag.isBlank() || trimmedOld.isBlank()) return null

            val escOld = Regex.escape(trimmedOld)
            val tagPattern = Regex(
                """<($cleanTag)(\b[^>]*)>(\s*)$escOld(\s*)</$cleanTag>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val match = tagPattern.find(html)
            if (match != null) {
                val attrs = match.groupValues[2]
                val leadWs = match.groupValues[3]
                val trailWs = match.groupValues[4]
                val mergedAttrs = mergeInlineStyle(attrs, stylePatch)
                val bodyText = if (newText != trimmedOld) htmlEscapeText(newText) else trimmedOld
                val replacement = "<${match.groupValues[1]}$mergedAttrs>$leadWs$bodyText$trailWs</${match.groupValues[1]}>"
                return html.replaceRange(match.range, replacement)
            }

            // Fallback when oldText inside tag had HTML whitespace collapsing (escape each token separately, not around \Q..\E)
            val flexOld = trimmedOld.split(Regex("""\s+""")).filter { it.isNotEmpty() }.joinToString("""\s+""") { Regex.escape(it) }
            val flexPattern = Regex(
                """<($cleanTag)(\b[^>]*)>(\s*)$flexOld(\s*)</$cleanTag>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val flexMatch = flexPattern.find(html)
            if (flexMatch != null) {
                val attrs = flexMatch.groupValues[2]
                val mergedAttrs = mergeInlineStyle(attrs, stylePatch)
                val bodyText = htmlEscapeText(newText)
                val replacement = "<${flexMatch.groupValues[1]}$mergedAttrs>${flexMatch.groupValues[3]}$bodyText${flexMatch.groupValues[4]}</${flexMatch.groupValues[1]}>"
                return html.replaceRange(flexMatch.range, replacement)
            }

            // Last-resort literal text node replacement between tags (>...<)
            if (stylePatch.isEmpty() && trimmedOld.length >= 2 && newText != trimmedOld) {
                val textNode = Regex(""">(\s*)$escOld(\s*)<""", RegexOption.DOT_MATCHES_ALL).find(html)
                if (textNode != null) {
                    val rep = ">${textNode.groupValues[1]}${htmlEscapeText(newText)}${textNode.groupValues[2]}<"
                    return html.replaceRange(textNode.range, rep)
                }
            }
            return null
        }
    }
}
