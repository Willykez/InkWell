package com.willkez.inkwell.md

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream

/**
 * Renders a markdown document to a paginated PDF. Reuses [Markdown.renderInline]
 * for inline styling (bold/italic/links/local images) and [SyntaxHighlighter]
 * for code blocks, so the PDF broadly matches what the in-app reader shows.
 *
 * This is a plain-text/Canvas layout, not a screenshot of the rendered
 * Views — it works headlessly on any thread and produces a real,
 * selectable-text PDF rather than a rasterized image.
 */
object PdfExporter {

    // A4 at 72pt/inch.
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 48

    fun export(context: Context, title: String, md: String, baseDir: File?, outFile: File): Boolean {
        var doc: PdfDocument? = null
        return try {
            doc = PdfDocument()
            val document = doc
            val contentWidth = PAGE_W - 2 * MARGIN
            var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, document.pages.size + 1).create())
            var canvas = page.canvas
            var y = MARGIN

            fun newPage() {
                document.finishPage(page)
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, document.pages.size + 1).create())
                canvas = page.canvas
                y = MARGIN
            }

            fun ensureRoom(neededHeight: Int) {
                if (y + neededHeight > PAGE_H - MARGIN) newPage()
            }

            fun drawLayout(text: CharSequence, paint: TextPaint, width: Int, topGap: Int, bottomGap: Int, indent: Int = 0) {
                val safeWidth = width.coerceAtLeast(40)
                val layout = StaticLayout.Builder
                    .obtain(text, 0, text.length, paint, safeWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(2f, 1.05f)
                    .build()
                ensureRoom(topGap + layout.height + bottomGap)
                y += topGap
                canvas.save()
                canvas.translate((MARGIN + indent).toFloat(), y.toFloat())
                layout.draw(canvas)
                canvas.restore()
                y += layout.height + bottomGap
            }

            // ── Title block ──────────────────────────────────────────
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 20f; color = Color.BLACK; isFakeBoldText = true
            }
            drawLayout(title, titlePaint, contentWidth, 0, 4)
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 9f; color = Color.GRAY; typeface = Typeface.MONOSPACE
            }
            drawLayout(outFile.nameWithoutExtension, subPaint, contentWidth, 0, 4)
            ensureRoom(1)
            canvas.drawLine(MARGIN.toFloat(), y.toFloat(), (PAGE_W - MARGIN).toFloat(), y.toFloat(),
                Paint().apply { color = Color.LTGRAY; strokeWidth = 1f })
            y += 14

            // ── Body ─────────────────────────────────────────────────
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; color = Color.rgb(30, 30, 30) }
            val lines = md.replace("\r\n", "\n").split("\n")
            var i = 0
            val imageLineRegex = Regex("^!\\[([^\\]]*)]\\(([^)]+)\\)\\s*$")

            while (i < lines.size) {
                val line = lines[i]
                val hashCount = line.takeWhile { it == '#' }.length
                val isHeading = hashCount in 1..4 && line.length > hashCount && line[hashCount] == ' '

                when {
                    line.startsWith("```") -> {
                        val lang = line.removePrefix("```").trim()
                        val code = StringBuilder()
                        i++
                        while (i < lines.size && !lines[i].startsWith("```")) { code.append(lines[i]).append('\n'); i++ }
                        val codeText = code.toString().trimEnd('\n')
                        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = 9f; typeface = Typeface.MONOSPACE; color = Color.rgb(20, 30, 60)
                        }
                        val highlighted = SyntaxHighlighter.highlight(codeText, lang)
                        val layout = StaticLayout.Builder
                            .obtain(highlighted, 0, highlighted.length, codePaint, (contentWidth - 16).coerceAtLeast(40))
                            .setLineSpacing(1f, 1.05f).build()
                        ensureRoom(layout.height + 16 + 10)
                        y += 6
                        canvas.drawRect(
                            MARGIN.toFloat(), y.toFloat(),
                            (PAGE_W - MARGIN).toFloat(), (y + layout.height + 16).toFloat(),
                            Paint().apply { color = Color.rgb(240, 244, 255) }
                        )
                        canvas.save()
                        canvas.translate((MARGIN + 8).toFloat(), (y + 8).toFloat())
                        layout.draw(canvas)
                        canvas.restore()
                        y += layout.height + 16 + 8
                    }
                    imageLineRegex.matches(line.trim()) -> {
                        val m = imageLineRegex.find(line.trim())!!
                        val path = m.groupValues[2]
                        val bmp: Bitmap? = if (path.startsWith("http")) Markdown.cachedRemoteBitmap(path)
                        else Markdown.loadLocalBitmapForExport(path, baseDir)
                        if (bmp != null) {
                            val scale = (contentWidth.toFloat() / bmp.width).coerceAtMost(1f)
                            val w = (bmp.width * scale).toInt().coerceAtLeast(1)
                            val h = (bmp.height * scale).toInt().coerceAtLeast(1)
                            ensureRoom(h + 10)
                            y += 4
                            canvas.drawBitmap(bmp, null, android.graphics.Rect(MARGIN, y, MARGIN + w, y + h), null)
                            y += h + 8
                        } else {
                            val altPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.GRAY; textSkewX = -0.25f }
                            drawLayout("[image: ${m.groupValues[1]}]", altPaint, contentWidth, 2, 6)
                        }
                    }
                    isHeading -> {
                        val raw = line.substring(hashCount + 1).trimEnd().trimEnd('#').trim()
                        val sizes = floatArrayOf(17f, 14.5f, 12.5f, 11f)
                        val hp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = sizes[hashCount - 1]; color = Color.BLACK; isFakeBoldText = true
                        }
                        drawLayout(Markdown.renderInline(context, raw, baseDir), hp, contentWidth, 12, 6)
                    }
                    isHrLine(line) -> {
                        ensureRoom(14)
                        y += 6
                        canvas.drawLine(MARGIN.toFloat(), y.toFloat(), (PAGE_W - MARGIN).toFloat(), y.toFloat(),
                            Paint().apply { color = Color.LTGRAY; strokeWidth = 1f })
                        y += 8
                    }
                    line.startsWith("> ") -> {
                        val bq = StringBuilder(line.removePrefix("> "))
                        while (i + 1 < lines.size && lines[i + 1].startsWith("> ")) { i++; bq.append('\n').append(lines[i].removePrefix("> ")) }
                        val qPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.DKGRAY; textSkewX = -0.25f }
                        drawLayout(Markdown.renderInline(context, bq.toString(), baseDir), qPaint, contentWidth - 20, 4, 8, 16)
                    }
                    isBulletLine(line) -> {
                        val level = indentOf(line)
                        val content = line.trimStart().removePrefix("- ").removePrefix("* ").removePrefix("+ ")
                        val indent = level * 14 + 14
                        drawLayout(Markdown.renderInline(context, content, baseDir), bodyPaint, contentWidth - indent, 2, 4, indent)
                    }
                    line.trimStart().matches(Regex("^\\d+\\.\\s.*")) -> {
                        val level = indentOf(line)
                        val content = line.trimStart().replaceFirst(Regex("^\\d+\\.\\s"), "")
                        val indent = level * 14 + 18
                        drawLayout(Markdown.renderInline(context, content, baseDir), bodyPaint, contentWidth - indent, 2, 4, indent)
                    }
                    line.contains("|") && i + 1 < lines.size && lines[i + 1].contains("---") -> {
                        val rows = mutableListOf(parseRow(line))
                        i++
                        while (i + 1 < lines.size && lines[i + 1].contains("|")) { i++; rows.add(parseRow(lines[i])) }
                        y = drawTableAndAdvance({ canvas }, rows, contentWidth, y) { needed -> ensureRoom(needed) }
                    }
                    line.isBlank() -> y += 6
                    else -> drawLayout(Markdown.renderInline(context, line, baseDir), bodyPaint, contentWidth, 2, 6)
                }
                i++
            }

            document.finishPage(page)
            FileOutputStream(outFile).use { document.writeTo(it) }
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { doc?.close() }
        }
    }

    private fun isHrLine(line: String): Boolean {
        val t = line.trim().replace(" ", "")
        return t.length >= 3 && (t.all { it == '-' } || t.all { it == '=' } || t.all { it == '*' } || t.all { it == '_' })
    }

    private fun isBulletLine(line: String): Boolean {
        val t = line.trimStart()
        return t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ")
    }

    private fun indentOf(line: String): Int {
        var spaces = 0
        for (c in line) { if (c == ' ') spaces++ else break }
        return (spaces / 2).coerceAtMost(4)
    }

    private fun parseRow(line: String): List<String> = line.split("|").map { it.trim() }.filter { it.isNotEmpty() }

    /** Draws a simple bordered table, paginating row-by-row, and returns the new y offset.
     *  Takes a canvas *supplier* rather than a Canvas value, so a page break mid-table
     *  (triggered by [ensureRoom]) is picked up for the remaining rows instead of drawing
     *  onto an already-finished page. */
    private fun drawTableAndAdvance(
        getCanvas: () -> Canvas, rows: List<List<String>>, contentWidth: Int, startY: Int,
        ensureRoom: (Int) -> Unit
    ): Int {
        var y = startY
        val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
        val colWidth = (contentWidth / colCount).coerceAtLeast(30)
        val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.BLACK }
        val borderPaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f; style = Paint.Style.STROKE }
        y += 4
        for ((r, cells) in rows.withIndex()) {
            val layouts = (0 until colCount).map { c ->
                val text = cells.getOrElse(c) { "" }
                val p = TextPaint(cellPaint).apply { if (r == 0) isFakeBoldText = true }
                StaticLayout.Builder.obtain(text, 0, text.length, p, (colWidth - 12).coerceAtLeast(20)).build()
            }
            val rowHeight = (layouts.maxOfOrNull { it.height } ?: 0) + 12
            ensureRoom(rowHeight)
            val canvas = getCanvas()
            if (r == 0) {
                canvas.drawRect(MARGIN.toFloat(), y.toFloat(), (MARGIN + contentWidth).toFloat(), (y + rowHeight).toFloat(),
                    Paint().apply { color = Color.rgb(238, 238, 238) })
            }
            for (c in 0 until colCount) {
                val x = MARGIN + c * colWidth
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + colWidth).toFloat(), (y + rowHeight).toFloat(), borderPaint)
                canvas.save()
                canvas.translate((x + 6).toFloat(), (y + 6).toFloat())
                layouts[c].draw(canvas)
                canvas.restore()
            }
            y += rowHeight
        }
        return y + 8
    }
}
