package com.willkez.inkwell.viewer

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** One styled piece of a paragraph. */
data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false)

/** What the Word/OpenDocument reader shows: headings, paragraphs, list items and tables, in order. */
sealed interface Block {
    data class Heading(val level: Int, val runs: List<Run>) : Block
    data class Para(val runs: List<Run>) : Block
    data class Item(val runs: List<Run>, val level: Int, val number: Int?) : Block
    data class Table(val rows: List<List<String>>) : Block
}

fun List<Block>.plainText(): String = joinToString("\n") { b ->
    when (b) {
        is Block.Heading -> b.runs.joinToString("") { it.text }
        is Block.Para -> b.runs.joinToString("") { it.text }
        is Block.Item -> "  ".repeat(b.level) + (b.number?.let { "$it. " } ?: "• ") + b.runs.joinToString("") { it.text }
        is Block.Table -> b.rows.joinToString("\n") { it.joinToString("\t") }
    }
}

/** Text-only readers for the formats that are not plain text. No engine involved: this is for previewing. */
object DocText {

    private fun zipEntry(bytes: ByteArray, name: String): ByteArray? {
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: return null
                if (e.name == name) return z.readBytes()
            }
        }
    }

    private fun parser(xml: ByteArray): XmlPullParser =
        Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(xml), "UTF-8")
        }

    // ---- .docx / .docm / .dotx ------------------------------------------------------------------

    fun docx(bytes: ByteArray): List<Block> {
        val xml = zipEntry(bytes, "word/document.xml") ?: return emptyList()
        val p = parser(xml)
        val out = mutableListOf<Block>()

        var runs = mutableListOf<Run>()
        var style = ""
        var inNum = false
        var numLevel = 0
        var numId = ""
        var bold = false; var italic = false; var underline = false
        var inRun = false
        var inText = false
        val sb = StringBuilder()
        val counters = HashMap<String, Int>()

        // Tables: rows of cells of text. Paragraphs inside a cell are flattened into the cell.
        var tableDepth = 0
        var rows = mutableListOf<MutableList<String>>()
        var cellText = StringBuilder()
        var inCell = false

        fun flushRun() {
            if (sb.isNotEmpty()) { runs.add(Run(sb.toString(), bold, italic, underline)); sb.setLength(0) }
        }

        fun endParagraph() {
            flushRun()
            if (inCell) {
                if (cellText.isNotEmpty()) cellText.append('\n')
                cellText.append(runs.joinToString("") { it.text })
            } else {
                val lower = style.lowercase()
                val level = when {
                    lower == "title" -> 1
                    lower == "subtitle" -> 2
                    lower.startsWith("heading") -> lower.removePrefix("heading").trim().toIntOrNull()?.coerceIn(1, 6)
                    else -> null
                }
                when {
                    level != null -> out.add(Block.Heading(level, runs))
                    inNum -> {
                        val n = (counters[numId] ?: 0) + 1
                        counters[numId] = n
                        // Word keeps bullet-vs-number in numbering.xml; without it a list reads fine as bullets.
                        out.add(Block.Item(runs, numLevel, null))
                    }
                    runs.isNotEmpty() -> out.add(Block.Para(runs))
                    else -> out.add(Block.Para(listOf(Run(""))))
                }
            }
            runs = mutableListOf(); style = ""; inNum = false; numLevel = 0
        }

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "w:p" -> { runs = mutableListOf(); style = ""; inNum = false }
                    "w:pStyle" -> style = p.getAttributeValue(null, "w:val").orEmpty()
                    "w:numPr" -> inNum = true
                    "w:ilvl" -> numLevel = p.getAttributeValue(null, "w:val")?.toIntOrNull() ?: 0
                    "w:numId" -> { numId = p.getAttributeValue(null, "w:val").orEmpty(); if (numId == "0") inNum = false }
                    "w:r" -> { flushRun(); inRun = true; bold = false; italic = false; underline = false }
                    "w:b" -> if (inRun) bold = p.getAttributeValue(null, "w:val") !in setOf("0", "false")
                    "w:i" -> if (inRun) italic = p.getAttributeValue(null, "w:val") !in setOf("0", "false")
                    "w:u" -> if (inRun) underline = p.getAttributeValue(null, "w:val") != "none"
                    "w:t" -> inText = true
                    "w:tab" -> if (inRun) sb.append('\t')
                    "w:br", "w:cr" -> if (inRun) sb.append('\n')
                    "w:tbl" -> { tableDepth++; if (tableDepth == 1) rows = mutableListOf() }
                    "w:tr" -> if (tableDepth == 1) rows.add(mutableListOf())
                    "w:tc" -> if (tableDepth == 1) { inCell = true; cellText = StringBuilder() }
                }
                XmlPullParser.TEXT -> if (inText) sb.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "w:t" -> inText = false
                    "w:r" -> { flushRun(); inRun = false }
                    "w:p" -> endParagraph()
                    "w:tc" -> if (tableDepth == 1) { inCell = false; rows.lastOrNull()?.add(cellText.toString()) }
                    "w:tbl" -> { if (tableDepth == 1 && rows.isNotEmpty()) out.add(Block.Table(rows)); tableDepth-- }
                }
            }
            ev = p.next()
        }
        return out.dropWhile { it is Block.Para && (it as Block.Para).runs.all { r -> r.text.isBlank() } }
    }

    // ---- .odt -----------------------------------------------------------------------------------

    fun odt(bytes: ByteArray): List<Block> {
        val xml = zipEntry(bytes, "content.xml") ?: return emptyList()
        val p = parser(xml)
        val out = mutableListOf<Block>()
        val sb = StringBuilder()
        var headingLevel = 0
        var inPara = false
        var listDepth = 0
        var inItem = false
        var tableDepth = 0
        var rows = mutableListOf<MutableList<String>>()
        var cellText = StringBuilder()
        var inCell = false

        fun finish() {
            val text = sb.toString(); sb.setLength(0)
            val runs = listOf(Run(text))
            when {
                inCell -> { if (cellText.isNotEmpty()) cellText.append('\n'); cellText.append(text) }
                headingLevel > 0 -> out.add(Block.Heading(headingLevel.coerceIn(1, 6), runs))
                inItem -> out.add(Block.Item(runs, (listDepth - 1).coerceAtLeast(0), null))
                else -> out.add(Block.Para(runs))
            }
            headingLevel = 0; inPara = false
        }

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "text:h" -> { headingLevel = p.getAttributeValue(null, "text:outline-level")?.toIntOrNull() ?: 1; inPara = true }
                    "text:p" -> inPara = true
                    "text:list" -> listDepth++
                    "text:list-item" -> inItem = true
                    "text:tab" -> if (inPara) sb.append('\t')
                    "text:line-break" -> if (inPara) sb.append('\n')
                    "text:s" -> if (inPara) sb.append(" ".repeat(p.getAttributeValue(null, "text:c")?.toIntOrNull() ?: 1))
                    "table:table" -> { tableDepth++; if (tableDepth == 1) rows = mutableListOf() }
                    "table:table-row" -> if (tableDepth == 1) rows.add(mutableListOf())
                    "table:table-cell" -> if (tableDepth == 1) { inCell = true; cellText = StringBuilder() }
                }
                XmlPullParser.TEXT -> if (inPara) sb.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "text:h", "text:p" -> finish()
                    "text:list" -> listDepth--
                    "text:list-item" -> inItem = listDepth > 1 && inItem
                    "table:table-cell" -> if (tableDepth == 1) { inCell = false; rows.lastOrNull()?.add(cellText.toString()) }
                    "table:table" -> { if (tableDepth == 1 && rows.isNotEmpty()) out.add(Block.Table(rows)); tableDepth-- }
                }
            }
            ev = p.next()
        }
        return out
    }

    // ---- .rtf -----------------------------------------------------------------------------------

    /** Keeps the readable text of an RTF file: groups that hold fonts, colours, pictures and the like are dropped. */
    fun rtf(src: String): String {
        val skip = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "footnote", "listtable", "listoverridetable", "generator", "themedata", "colorschememapping", "datastore", "latentstyles", "rsidtbl")
        val out = StringBuilder()
        // One entry per open group: true when the group's text is being skipped.
        val stack = ArrayDeque<Boolean>()
        var skipping = false
        var i = 0
        var ucSkip = 1
        while (i < src.length) {
            val c = src[i]
            when (c) {
                '{' -> { stack.addLast(skipping); i++ }
                '}' -> { skipping = if (stack.isEmpty()) false else stack.removeLast(); i++ }
                '\\' -> {
                    i++
                    if (i >= src.length) break
                    val n = src[i]
                    when {
                        n == '\\' || n == '{' || n == '}' -> { if (!skipping) out.append(n); i++ }
                        n == '\'' -> {
                            val hex = src.substring(i + 1, minOf(i + 3, src.length))
                            if (!skipping) hex.toIntOrNull(16)?.let { out.append(it.toChar()) }
                            i += 3
                        }
                        n == '*' -> { skipping = true; i++ }
                        n.isLetter() -> {
                            var j = i
                            while (j < src.length && src[j].isLetter()) j++
                            val word = src.substring(i, j)
                            var k = j
                            if (k < src.length && (src[k] == '-' || src[k].isDigit())) { k++; while (k < src.length && src[k].isDigit()) k++ }
                            val arg = src.substring(j, k).toIntOrNull()
                            if (k < src.length && src[k] == ' ') k++
                            when {
                                word in skip -> skipping = true
                                skipping -> {}
                                word == "par" || word == "line" || word == "sect" || word == "page" -> out.append('\n')
                                word == "tab" -> out.append('\t')
                                word == "emdash" -> out.append('—')
                                word == "endash" -> out.append('–')
                                word == "bullet" -> out.append('•')
                                word == "lquote" -> out.append('‘')
                                word == "rquote" -> out.append('’')
                                word == "ldblquote" -> out.append('“')
                                word == "rdblquote" -> out.append('”')
                                word == "uc" -> ucSkip = arg ?: 1
                                word == "u" && arg != null -> {
                                    out.append((if (arg < 0) arg + 65536 else arg).toChar())
                                    // The fallback character that follows \uN is not text.
                                    var skipped = 0
                                    while (skipped < ucSkip && k < src.length && src[k] != '\\' && src[k] != '{' && src[k] != '}') { k++; skipped++ }
                                }
                            }
                            i = k
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                else -> { if (!skipping) out.append(c); i++ }
            }
        }
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
