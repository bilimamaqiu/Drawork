package com.dra.app.ui.kit

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.dra.app.harness.GlobalKernelSettings
import java.io.File
import java.io.FileOutputStream

/**
 * Native Android export engine for:
 * - Single Markdown table -> UTF-8 BOM `.csv` file + share sheet
 * - Single Markdown table -> crisp PNG card image saved to Gallery + share sheet
 * - Full assistant reply -> Magazine-style Long Image (PNG) saved to Gallery + share sheet
 * - Full assistant reply -> Multi-page vector PDF (`PdfDocument`) + share sheet
 */
object ShareExportEngine {

    internal fun buildCsvContent(headers: List<String>, rows: List<List<String>>): String {
        val cols = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        fun esc(cell: String): String {
            val clean = stripInlineMarkdownForWidth(cell)
            return if (clean.contains(',') || clean.contains('"') || clean.contains('\n')) {
                "\"" + clean.replace("\"", "\"\"") + "\""
            } else clean
        }
        return buildString {
            append('\uFEFF') // UTF-8 BOM for Excel Chinese compatibility
            append((0 until cols).joinToString(",") { esc(headers.getOrNull(it).orEmpty()) }).append("\r\n")
            for (r in rows) {
                append((0 until cols).joinToString(",") { esc(r.getOrNull(it).orEmpty()) }).append("\r\n")
            }
        }
    }

    fun exportTableCsvAndShare(
        ctx: Context,
        headers: List<String>,
        rows: List<List<String>>,
        prefix: String = "drawork_table"
    ): Result<File> = runCatching {
        val csv = buildCsvContent(headers, rows)
        val outDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(outDir, "${prefix}_${System.currentTimeMillis() % 100000}.csv")
        outFile.writeText(csv, Charsets.UTF_8)
        val zh = com.dra.app.ui.S.lang(ctx) != "en"
        shareFile(ctx, outFile, "text/csv", if (zh) "分享表格 CSV" else "Share CSV Table")
        outFile
    }

    fun exportTableImageAndShare(
        ctx: Context,
        headers: List<String>,
        rows: List<List<String>>,
        dark: Boolean = false
    ): Result<File> = runCatching {
        val cols = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        val colWidthsDp = computeTableColumnWidthsDp(headers, rows, cols, compact = false)
        val scale = 2.6f
        val rawColWidthsPx = colWidthsDp.map { (it * scale).toInt().coerceAtLeast(160) }
        val rawTableWidth = rawColWidthsPx.sum()
        val pad = 42
        val maxTableW = 2600 - pad * 2
        val colWidthsPx = if (rawTableWidth > maxTableW) {
            val ratio = maxTableW.toFloat() / rawTableWidth.toFloat()
            rawColWidthsPx.map { (it * ratio).toInt().coerceAtLeast(100) }
        } else rawColWidthsPx
        val tableWidth = colWidthsPx.sum()
        val bmpW = (tableWidth + pad * 2).coerceIn(720, 2600)

        val hdrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            color = if (dark) Color.parseColor("#F4F4F5") else Color.parseColor("#18181B")
        }
        val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 28f
            color = if (dark) Color.parseColor("#D4D4D8") else Color.parseColor("#27272A")
        }

        val allRows = listOf(headers) + rows.take(80)
        val rowHeights = allRows.mapIndexed { rIdx, r ->
            val p = if (rIdx == 0) hdrPaint else cellPaint
            var maxH = 68
            for (c in 0 until cols) {
                val txt = stripInlineMarkdownForWidth(r.getOrNull(c).orEmpty())
                val sl = makeStaticLayout(txt, p, (colWidthsPx[c] - 28).coerceAtLeast(80))
                maxH = maxOf(maxH, sl.height + 28)
            }
            maxH
        }
        val headerBannerH = 74
        val totalH = (pad * 2 + headerBannerH + rowHeights.sum() + 40).coerceAtMost(5600)

        val bmp = Bitmap.createBitmap(bmpW, totalH, Bitmap.Config.RGB_565)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(if (dark) Color.parseColor("#111114") else Color.parseColor("#FAF9F7"))

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 30f
                typeface = Typeface.DEFAULT_BOLD
                color = if (dark) Color.parseColor("#E4E4E7") else Color.parseColor("#18181B")
            }
            val zh = com.dra.app.ui.S.lang(ctx) != "en"
            canvas.drawText(if (zh) "Drawork · 数据表格" else "Drawork · Data Table", pad.toFloat(), (pad + 36).toFloat(), titlePaint)

            val bgCard = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.parseColor("#1A1A1F") else Color.WHITE
            }
            val bgHdr = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.parseColor("#24242B") else Color.parseColor("#F4F3F0")
            }
            val bgStripe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.parseColor("#1E1E24") else Color.parseColor("#FAF9F6")
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.parseColor("#32323A") else Color.parseColor("#E4E2DD")
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }

            val tableTop = pad + headerBannerH
            val tableRect = RectF(pad.toFloat(), tableTop.toFloat(), (pad + tableWidth).toFloat(), (tableTop + rowHeights.sum()).toFloat())
            canvas.drawRoundRect(tableRect, 20f, 20f, bgCard)

            var y = tableTop
            allRows.forEachIndexed { rIdx, r ->
                val h = rowHeights[rIdx]
                if (y + h > totalH - 20) return@forEachIndexed
                if (rIdx == 0) {
                    canvas.drawRect(pad.toFloat(), y.toFloat(), (pad + tableWidth).toFloat(), (y + h).toFloat(), bgHdr)
                } else if (rIdx % 2 == 0) {
                    canvas.drawRect(pad.toFloat(), y.toFloat(), (pad + tableWidth).toFloat(), (y + h).toFloat(), bgStripe)
                }
                var x = pad
                val p = if (rIdx == 0) hdrPaint else cellPaint
                for (c in 0 until cols) {
                    val w = colWidthsPx[c]
                    if (c > 0) {
                        canvas.drawLine(x.toFloat(), y.toFloat(), x.toFloat(), (y + h).toFloat(), borderPaint)
                    }
                    val txt = stripInlineMarkdownForWidth(r.getOrNull(c).orEmpty())
                    val sl = makeStaticLayout(txt, p, (w - 28).coerceAtLeast(80))
                    canvas.save()
                    canvas.translate((x + 14).toFloat(), (y + 14).toFloat())
                    sl.draw(canvas)
                    canvas.restore()
                    x += w
                }
                if (rIdx > 0) {
                    canvas.drawLine(pad.toFloat(), y.toFloat(), (pad + tableWidth).toFloat(), y.toFloat(), borderPaint)
                }
                y += h
            }
            canvas.drawRoundRect(tableRect, 20f, 20f, borderPaint)

            val zhImg = com.dra.app.ui.S.lang(ctx) != "en"
            saveBitmapAndShare(ctx, bmp, "Drawork_Table_${System.currentTimeMillis() % 100000}.png", if (zhImg) "分享表格图片" else "Share Table Image")
        } finally {
            runCatching { if (!bmp.isRecycled) bmp.recycle() }
        }
    }

    fun exportReplyLongImageAndShare(
        ctx: Context,
        title: String,
        markdownText: String,
        stylePreset: String = GlobalKernelSettings.STYLE_MAGAZINE,
        dark: Boolean = false
    ): Result<File> = runCatching {
        val width = 1080
        val pad = 64
        val contentW = width - pad * 2

        val bgColor = if (dark) Color.parseColor("#121216") else Color.parseColor("#FAF9F7")
        val cardColor = if (dark) Color.parseColor("#1B1B20") else Color.WHITE
        val inkColor = if (dark) Color.parseColor("#F4F4F5") else Color.parseColor("#18181B")
        val subColor = if (dark) Color.parseColor("#A1A1AA") else Color.parseColor("#52525B")
        val accentColor = Color.parseColor("#E05A47")

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 44f
            typeface = Typeface.DEFAULT_BOLD
            color = inkColor
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = if (stylePreset == GlobalKernelSettings.STYLE_ENGINEERING) 30f else 33f
            color = inkColor
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 24f
            color = subColor
        }

        val zh = com.dra.app.ui.S.lang(ctx) != "en"
        val cleanText = markdownText
            .replace(Regex("```[a-zA-Z0-9_-]*\\n"), if (zh) "\n[代码片段]\n" else "\n[Code]\n")
            .replace("```", "\n")
            .replace("**", "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .trim()
            .take(8000)

        val titleLayout = makeStaticLayout(title.ifBlank { if (zh) "Drawork 回复卡片" else "Drawork Reply Card" }, titlePaint, contentW - 40)
        val bodyLayout = makeStaticLayout(cleanText, bodyPaint, contentW - 48)
        val totalH = (pad * 2 + 90 + titleLayout.height + 44 + bodyLayout.height + 110).coerceIn(520, 6400)

        val bmp = Bitmap.createBitmap(width, totalH, Bitmap.Config.RGB_565)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(bgColor)

            val cardRect = RectF(pad.toFloat(), pad.toFloat(), (width - pad).toFloat(), (totalH - pad).toFloat())
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.parseColor("#2E2E36") else Color.parseColor("#E5E2DC")
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            canvas.drawRoundRect(cardRect, 28f, 28f, cardPaint)
            canvas.drawRoundRect(cardRect, 28f, 28f, borderPaint)

            // Top accent bar
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            canvas.drawRoundRect(
                RectF((pad + 36).toFloat(), (pad + 36).toFloat(), (pad + 128).toFloat(), (pad + 46).toFloat()),
                5f, 5f, accentPaint
            )
            canvas.drawText("DRAWORK", (pad + 144).toFloat(), (pad + 48).toFloat(), metaPaint)

            var y = pad + 82
            canvas.save()
            canvas.translate((pad + 32).toFloat(), y.toFloat())
            titleLayout.draw(canvas)
            canvas.restore()
            y += titleLayout.height + 24

            canvas.drawLine((pad + 32).toFloat(), y.toFloat(), (width - pad - 32).toFloat(), y.toFloat(), borderPaint)
            y += 28

            canvas.save()
            canvas.translate((pad + 32).toFloat(), y.toFloat())
            bodyLayout.draw(canvas)
            canvas.restore()

            canvas.drawText(
                "Generated by Drawork Mobile",
                (pad + 32).toFloat(),
                (totalH - pad - 28).toFloat(),
                metaPaint
            )

            saveBitmapAndShare(ctx, bmp, "Drawork_Reply_${System.currentTimeMillis() % 100000}.png", if (zh) "分享精美长图" else "Share Reply Image")
        } finally {
            runCatching { if (!bmp.isRecycled) bmp.recycle() }
        }
    }

    fun exportReplyPdfAndShare(
        ctx: Context,
        title: String,
        markdownText: String
    ): Result<File> = runCatching {
        val pageW = 595
        val pageH = 842
        val margin = 44
        val contentW = pageW - margin * 2

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            color = Color.parseColor("#18181B")
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.5f
            color = Color.parseColor("#27272A")
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9f
            color = Color.parseColor("#71717A")
        }

        val cleanText = markdownText
            .replace("**", "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .trim()
        val fullLayout = makeStaticLayout(cleanText, bodyPaint, contentW)

        val pdf = PdfDocument()
        try {
            var lineIdx = 0
            var pageNum = 1
            while (lineIdx < fullLayout.lineCount || pageNum == 1) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create()
                val page = pdf.startPage(pageInfo)
                val c = page.canvas
                c.drawColor(Color.WHITE)

                var y = margin.toFloat()
                if (pageNum == 1) {
                    val tl = makeStaticLayout(title.ifBlank { "Drawork Export" }, titlePaint, contentW)
                    c.save()
                    c.translate(margin.toFloat(), y)
                    tl.draw(c)
                    c.restore()
                    y += tl.height + 16f
                    c.drawLine(margin.toFloat(), y, (pageW - margin).toFloat(), y, footerPaint)
                    y += 14f
                }

                val maxY = pageH - margin - 24f
                while (lineIdx < fullLayout.lineCount) {
                    val lh = (fullLayout.getLineBottom(lineIdx) - fullLayout.getLineTop(lineIdx)).toFloat().coerceAtLeast(15f)
                    if (y + lh > maxY) break
                    val start = fullLayout.getLineStart(lineIdx)
                    val end = fullLayout.getLineEnd(lineIdx)
                    val lineStr = cleanText.substring(start, end).trimEnd('\n', '\r')
                    c.drawText(lineStr, margin.toFloat(), y - bodyPaint.ascent(), bodyPaint)
                    y += lh
                    lineIdx++
                }

                val zhPdf = com.dra.app.ui.S.lang(ctx) != "en"
                c.drawText(if (zhPdf) "Drawork · 第 $pageNum 页" else "Drawork · Page $pageNum", margin.toFloat(), (pageH - 22).toFloat(), footerPaint)
                pdf.finishPage(page)
                pageNum++
                if (pageNum > 20) break
            }
            val outDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(outDir, "Drawork_Export_${System.currentTimeMillis() % 100000}.pdf")
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
            shareFile(ctx, outFile, "application/pdf", if (com.dra.app.ui.S.lang(ctx) != "en") "分享 PDF 文档" else "Share PDF")
            outFile
        } finally {
            pdf.close()
        }
    }

    private fun makeStaticLayout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(40))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f, 1.25f)
            .setIncludePad(false)
            .build()

    private fun saveBitmapAndShare(ctx: Context, bmp: Bitmap, fileName: String, chooserTitle: String): File {
        // 1. Save to cache for FileProvider sharing
        val outDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(outDir, fileName)
        FileOutputStream(outFile).use { fos -> bmp.compress(Bitmap.CompressFormat.PNG, 95, fos) }

        // 2. Also insert into system Gallery (Pictures/Drawork)
        runCatching {
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Drawork")
                }
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
            if (uri != null) {
                ctx.contentResolver.openOutputStream(uri)?.use { os ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, os)
                }
            }
        }
        shareFile(ctx, outFile, "image/png", chooserTitle)
        return outFile
    }

    private fun shareFile(ctx: Context, file: File, mime: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { ctx.startActivity(chooser) }
        }
    }
}
