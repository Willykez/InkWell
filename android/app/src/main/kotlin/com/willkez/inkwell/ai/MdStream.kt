package com.willkez.inkwell.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns the assistant's text, which arrives in pieces, into engine commands that write it into the page as real formatting.
 *
 * Inline marks: `**bold**`, `*italic*`, `__underline__`, `~~strike~~`, `==highlight==`, `{c:C00000}coloured{/c}`,
 * `{sup}…{/sup}`, `{sub}…{/sub}`, and a link as `{link:https://…|label}`.
 * Line marks: `# ` `## ` `### ` headings, `> ` quote, `- ` bullets, `1. ` numbers, `| a | b |` tables.
 * Blocks: `::: callout [green|red|yellow|gray]` (border and shading), `::: box`, `::: center`, `::: right`, `::: justify`,
 * each closed by `:::`; `::: pagebreak`; `---` a rule; `::: smartart <layout>` with one item per line, closed by `:::`;
 * `::: header text`, `::: footer text`, `::: pagenumber [left|center|right]`; a ```chart fence holding the chart as JSON.
 * Design: `{size:18}…{/size}`, `{font:Georgia}…{/font}`; `::: table key=value …` sets how the next table looks; and
 * `::: do command.id {json}` runs any editor command from [AiTools] (para.* and format.* lines apply to the next paragraph).
 * Stray marks never reach the page.
 *
 * Text is emitted as soon as it is known, so a long paragraph appears word by word. Call [feed] with each piece and
 * [finish] at the end; each returns the commands to run next, in order. [skipped] counts blocks it could not use.
 */
class MdStream(fresh: Boolean = false) {
    private val out = mutableListOf<JSONObject>()
    private val text = StringBuilder()

    private var needBreak = false      // a paragraph has been written, so the next line starts a new one
    private var atLineStart = true
    private val prefix = StringBuilder()

    private var bold = false
    private var italic = false
    private var underline = false
    private var mark = false
    private var strike = false
    private var sup = false
    private var sub = false
    private var lead = false          // just after a list or heading marker: spaces before the first word are dropped
    private var sizePt: Float? = null
    private var fontName: String? = null
    private var design: JSONObject? = null            // the look asked for the next table
    private val deferred = mutableListOf<JSONObject>() // para.* and format.* commands waiting for the next paragraph
    private var colour: String? = null // the colour in force, so it can be put back after a link
    private var colored = false
    private var star = false           // one `*` seen, waiting to learn whether it is `**` or an italic mark
    private var us = false             // one `_` seen
    private var eq = false             // one `=` seen
    private var tilde = false          // one `~` seen
    private var brace: StringBuilder? = null

    private var list = 0               // list the current paragraph belongs to: 0 none, 1 bullets, 2 numbers
    private var styled = false         // the current paragraph carries a heading or quote style
    private var block = ""             // open block: callout, box, center, right, justify
    private var blockColor = ""
    private var resetBlock = false     // a block just closed: the next paragraph must not inherit its look

    private var skipToEol = false
    private var tableLine: StringBuilder? = null
    private val tableRows = mutableListOf<String>()
    private var fence: StringBuilder? = null
    private var art: StringBuilder? = null          // the SmartArt item line being read, while a smartart block is open
    private val artItems = mutableListOf<JSONObject>()
    private var artLayout = "basicList"
    private var artCaption = ""

    var skipped = 0
        private set

    init {
        // Writing at the cursor: the paragraph there may be a heading, centred, boxed or in a list. Start from plain.
        if (fresh) { styled = true; list = UNKNOWN_LIST; resetBlock = true }
    }

    fun feed(piece: String): List<JSONObject> {
        for (c in piece) step(c)
        flushText()
        return take()
    }

    fun finish(): List<JSONObject> {
        if (atLineStart && prefix.isNotEmpty()) {
            val p = prefix.toString()
            prefix.setLength(0)
            if (p.startsWith(":::")) directive(p) else if (p == "---") rule() else { prefix.append(p); resolvePlain() }
        }
        if (!atLineStart) endLine()
        tableLine?.let { addTableRow(it.toString()); tableLine = null }
        art?.let { a ->
            if (a.isNotBlank()) artLine(a.toString())
            if (art != null) closeArt() // the closing `:::` never came
        }
        flushTable()
        fence?.let { f -> closeFence(f.toString()); fence = null }
        flushText()
        deferred.forEach { out.add(it) }
        deferred.clear()
        return take()
    }

    private fun take(): List<JSONObject> = out.toList().also { out.clear() }

    private fun cmd(id: String, params: JSONObject = JSONObject()) { out.add(JSONObject().put("cmd", id).put("params", params)) }

    private fun flushText() {
        if (text.isEmpty()) return
        cmd("text.insert", JSONObject().put("text", text.toString()).put("raw", true))
        text.setLength(0)
    }

    private fun emitPlain(t: String) {
        t.lines().filter { it.isNotBlank() }.forEach { line ->
            startParagraph(0, null)
            text.append(line)
            flushText()
            needBreak = true
        }
    }

    // ---- one character at a time ----------------------------------------------------------------

    private fun step(c: Char) {
        if (skipToEol) { if (c == '\n') skipToEol = false; return }

        fence?.let { f ->
            f.append(c)
            if (f.endsWith("\n```")) {
                fence = null
                closeFence(f.substring(0, f.length - 4))
                skipToEol = true
                atLineStart = true
            }
            return
        }

        art?.let { a ->
            if (c == '\n') { val line = a.toString(); a.setLength(0); artLine(line) } else a.append(c)
            return
        }

        tableLine?.let { tl ->
            if (c == '\n') { addTableRow(tl.toString()); tableLine = null; atLineStart = true } else tl.append(c)
            return
        }

        if (atLineStart) { lineStart(c); return }
        inline(c)
    }

    /** Characters inside a line: the marks that switch character formatting on and off. */
    private fun inline(c: Char) {
        if (lead) { if (c == ' ') return; lead = false }
        brace?.let { b ->
            if (c == '}') { endBrace(b.substring(1)); brace = null; return }
            if (c != '\n' && b.length < (if (b.startsWith("{link:")) 400 else if (b.startsWith("{font:")) 40 else 14)) { b.append(c); return }
            text.append(b) // it was not a tag after all
            brace = null
        }
        if (star) {
            star = false
            if (c == '*') { toggleBold(); return }
            // A single `*` is an italic mark when it opens a word or closes an open italic; otherwise it is dropped.
            if (italic || !c.isWhitespace()) toggleItalic()
        }
        if (us) { us = false; if (c == '_') { toggleUnderline(); return }; text.append('_') }
        if (eq) { eq = false; if (c == '=') { toggleMark(); return }; text.append('=') }
        if (tilde) { tilde = false; if (c == '~') { toggleStrike(); return }; text.append('~') }
        when (c) {
            '*' -> star = true
            '_' -> us = true
            '=' -> eq = true
            '~' -> tilde = true
            '{' -> brace = StringBuilder("{")
            '\n' -> endLine()
            '`' -> {}
            else -> text.append(c)
        }
    }

    private fun toggleBold() { flushText(); bold = !bold; cmd("format.bold", JSONObject().put("value", bold)) }
    private fun toggleItalic() { flushText(); italic = !italic; cmd("format.italic", JSONObject().put("value", italic)) }
    private fun toggleUnderline() { flushText(); underline = !underline; cmd("format.underline", JSONObject().put("value", underline)) }
    private fun toggleStrike() { flushText(); strike = !strike; cmd("format.strikethrough", JSONObject().put("value", strike)) }
    private fun toggleMark() { flushText(); mark = !mark; cmd("format.highlight", JSONObject().put("color", if (mark) "yellow" else "none")) }

    private fun endBrace(tag: String) {
        val colour = tag.removePrefix("c:").takeIf { tag.startsWith("c:") }?.let { COLOURS[it.lowercase()] ?: it.removePrefix("#").takeIf { h -> h.length == 6 && h.all { x -> x.isLetterOrDigit() } } }
        when {
            colour != null -> { flushText(); colored = true; this.colour = colour.uppercase(); cmd("format.color", JSONObject().put("color", colour.uppercase())) }
            tag == "/c" -> { flushText(); colored = false; this.colour = null; cmd("format.color", JSONObject().put("color", "auto")) }
            tag == "sup" || tag == "/sup" -> { flushText(); sup = tag == "sup"; cmd("format.superscript", JSONObject().put("value", sup)) }
            tag == "sub" || tag == "/sub" -> { flushText(); sub = tag == "sub"; cmd("format.subscript", JSONObject().put("value", sub)) }
            tag.startsWith("link:") -> writeLink(tag.removePrefix("link:"))
            tag.startsWith("size:") && tag.removePrefix("size:").toFloatOrNull()?.let { it in 6f..96f } == true -> {
                flushText(); sizePt = tag.removePrefix("size:").toFloat(); cmd("format.size", JSONObject().put("size", sizePt!!.toDouble()))
            }
            tag.startsWith("font:") && tag.removePrefix("font:").trim().let { it.isNotEmpty() && it.length <= 32 } -> {
                flushText(); fontName = tag.removePrefix("font:").trim(); cmd("format.font", JSONObject().put("name", fontName))
            }
            tag == "/size" || tag == "/font" -> {
                flushText()
                if (tag == "/size") sizePt = null else fontName = null
                cmd("format.resetChar")
                reapply()
            }
            else -> text.append('{').append(tag).append('}') // not ours: keep it as written
        }
    }

    /** A link is written as its own run; the engine then clears the typing format, so the marks in force are put back. */
    private fun writeLink(body: String) {
        val url = body.substringBefore('|').trim()
        val label = body.substringAfter('|', url).trim().ifEmpty { url }
        flushText()
        if (!(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:"))) { text.append(label); return }
        cmd("insert.link", JSONObject().put("url", url).put("text", label))
        reapply()
    }

    /** Put back every mark in force, after a command that cleared the typing format. */
    private fun reapply() {
        if (bold) cmd("format.bold", JSONObject().put("value", true))
        if (italic) cmd("format.italic", JSONObject().put("value", true))
        if (underline) cmd("format.underline", JSONObject().put("value", true))
        if (strike) cmd("format.strikethrough", JSONObject().put("value", true))
        if (mark) cmd("format.highlight", JSONObject().put("color", "yellow"))
        if (sup) cmd("format.superscript", JSONObject().put("value", true))
        if (sub) cmd("format.subscript", JSONObject().put("value", true))
        colour?.let { cmd("format.color", JSONObject().put("color", it)) }
        sizePt?.let { cmd("format.size", JSONObject().put("size", it.toDouble())) }
        fontName?.let { cmd("format.font", JSONObject().put("name", it)) }
    }

    /** End of a line: marks never run on into the next paragraph. */
    private fun endLine() {
        if (star && italic) toggleItalic()
        star = false
        if (us) { text.append('_'); us = false }
        if (eq) { text.append('='); eq = false }
        if (tilde) { text.append('~'); tilde = false }
        brace?.let { text.append(it); brace = null }
        flushText()
        if (bold) { bold = false; cmd("format.bold", JSONObject().put("value", false)) }
        if (italic) { italic = false; cmd("format.italic", JSONObject().put("value", false)) }
        if (underline) { underline = false; cmd("format.underline", JSONObject().put("value", false)) }
        if (mark) { mark = false; cmd("format.highlight", JSONObject().put("color", "none")) }
        if (colored) { colored = false; colour = null; cmd("format.color", JSONObject().put("color", "auto")) }
        if (strike) { strike = false; cmd("format.strikethrough", JSONObject().put("value", false)) }
        if (sup) { sup = false; cmd("format.superscript", JSONObject().put("value", false)) }
        if (sub) { sub = false; cmd("format.subscript", JSONObject().put("value", false)) }
        if (sizePt != null || fontName != null) { sizePt = null; fontName = null; cmd("format.resetChar") }
        needBreak = true
        atLineStart = true
    }

    // ---- the first characters of a line decide what kind of line it is ---------------------------

    private fun lineStart(c: Char) {
        if (c == '\n') {
            val p = prefix.toString()
            prefix.setLength(0)
            when {
                p.startsWith(":::") -> directive(p)
                p == "---" -> rule()
                p.isEmpty() -> {} // a blank line: paragraph spacing does that job
                else -> { prefix.append(p); resolvePlain(); endLine() }
            }
            return
        }
        prefix.append(c)
        val p = prefix.toString()
        when {
            p == "|" -> { prefix.setLength(0); flushText(); tableLine = StringBuilder("|") }
            p.all { it == '#' } && p.length <= 6 -> {}
            p.dropLast(1).all { it == '#' } && p.length in 2..7 && c == ' ' -> { prefix.setLength(0); startParagraph(0, "Heading ${(p.length - 1).coerceIn(1, 3)}"); atLineStart = false }
            p.all { it == '`' } && p.length <= 3 -> if (p.length == 3) { prefix.setLength(0); fence = StringBuilder() }
            p == ">" -> {}
            p == "> " -> { prefix.setLength(0); startParagraph(0, "Quote"); atLineStart = false }
            p.startsWith(":::") || p.all { it == ':' } -> {}
            p == "-" || p == "+" || p == "*" -> {}
            p == "--" || p == "---" -> {}
            p == "- " || p == "+ " || p == "* " -> { prefix.setLength(0); startParagraph(1, null); atLineStart = false }
            p.all { it.isDigit() } -> {}
            p.length >= 2 && p.dropLast(1).all { it.isDigit() } && c == '.' -> {}
            p.length >= 3 && p.dropLast(2).all { it.isDigit() } && p[p.length - 2] == '.' && c == ' ' -> { prefix.setLength(0); startParagraph(2, null); atLineStart = false }
            else -> resolvePlain()
        }
    }

    /** A horizontal rule: a line under the paragraph just written. The next paragraph must not inherit it. */
    private fun rule() {
        flushTable(); flushText()
        cmd("insert.horizontalLine")
        resetBlock = true
    }

    /** The prefix turned out to be ordinary text: write it as the start of a normal line. */
    private fun resolvePlain() {
        val p = prefix.toString()
        prefix.setLength(0)
        startParagraph(0, null)
        atLineStart = false
        for (ch in p) inline(ch)
    }

    /** Begin a paragraph: new paragraph if needed, then its style, list and block look. */
    private fun startParagraph(kind: Int, style: String?) {
        flushTable()
        flushText()
        if (needBreak) {
            cmd("text.newParagraph")
            needBreak = false
        }
        // The style first: applying one after the list is on could take the list away again.
        if (style != null) { cmd("para.style", JSONObject().put("style", style)); styled = true }
        else if (styled) { cmd("para.style", JSONObject().put("style", "Normal")); styled = false }
        if (kind != list) {
            // The new paragraph inherited the previous one's list; switch it off before turning the other on.
            if (list == 1 || list == UNKNOWN_LIST) cmd("para.bullets", JSONObject().put("off", true))
            if (list == 2 || list == UNKNOWN_LIST) cmd("para.numbering", JSONObject().put("off", true))
            if (kind == 1) cmd("para.bullets")
            if (kind == 2) cmd("para.numbering")
            list = kind
        }
        applyBlock()
        deferred.forEach { out.add(it) }
        deferred.clear()
        lead = true
    }

    private fun applyBlock() {
        if (resetBlock) {
            resetBlock = false
            cmd("para.borders", JSONObject().put("kind", "none"))
            cmd("para.shading", JSONObject().put("color", JSONObject.NULL))
            cmd("para.align", JSONObject().put("value", "left"))
        }
        when (block) {
            "callout" -> {
                val (line, fill) = CALLOUTS[blockColor] ?: CALLOUTS.getValue("blue")
                cmd("para.borders", JSONObject().put("kind", "all").put("width", 1).put("color", line))
                cmd("para.shading", JSONObject().put("color", fill))
            }
            "box" -> cmd("para.borders", JSONObject().put("kind", "all").put("width", 1).put("color", "404040"))
            "center", "right", "justify" -> cmd("para.align", JSONObject().put("value", block))
        }
    }

    /** A `::: name [colour]` line opens a block; a bare `:::` closes it. */
    private fun directive(line: String) {
        val parts = line.removePrefix(":::").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val name = parts.firstOrNull()?.lowercase().orEmpty()
        when (name) {
            "" -> { if (block.isNotEmpty()) { block = ""; blockColor = ""; resetBlock = true } }
            "callout", "box", "center", "right", "justify" -> {
                if (block.isNotEmpty()) resetBlock = true
                block = name; blockColor = parts.getOrNull(1)?.lowercase().orEmpty()
            }
            "table" -> design = tableDesign(parts.drop(1))
            "do" -> {
                val rest = line.removePrefix(":::").trim().substringAfter(' ', "").trim()
                val id = rest.substringBefore(' ').trim()
                val json = rest.substringAfter(' ', "").trim()
                val params = if (json.isEmpty()) JSONObject() else runCatching { JSONObject(json) }.getOrNull()
                if (params == null || !AiTools.allowed(id)) skipped++
                else {
                    flushTable(); flushText()
                    val c = JSONObject().put("cmd", id).put("params", params)
                    // A `do` line is a line of its own, so paragraph and character commands belong to the paragraph written next.
                    // They wait until it has been started: its style and list commands would otherwise wipe them.
                    if (id.startsWith("para.") || id.startsWith("format.")) deferred.add(c)
                    else {
                        // A table of contents goes where it is written, and writing carries on below it.
                        if (id == "references.toc" && !params.has("after")) params.put("after", true)
                        out.add(c)
                        if (id == "references.toc") needBreak = false
                    }
                }
            }
            "smartart" -> {
                flushTable(); flushText()
                artLayout = LAYOUTS[parts.getOrNull(1)?.lowercase().orEmpty()] ?: "basicList"
                artCaption = line.substringAfter("caption=", "").trim().trim('"')
                artItems.clear()
                art = StringBuilder()
            }
            "header", "footer" -> {
                val arg = line.removePrefix(":::").trim().substringAfter(' ', "").trim()
                if (arg.isNotEmpty()) {
                    flushTable(); flushText()
                    cmd("insert.$name", JSONObject().put("text", arg))
                    cmd("insert.closeHeader") // back to the body, where the caret was
                }
            }
            "pagenumber" -> {
                flushTable(); flushText()
                val align = parts.getOrNull(1)?.lowercase()?.takeIf { it in setOf("left", "center", "right") } ?: "center"
                cmd("insert.pageNumber", JSONObject().put("position", "bottom").put("align", align))
            }
            "pagebreak" -> {
                flushTable(); flushText()
                if (needBreak) { cmd("text.newParagraph"); needBreak = false }
                cmd("text.pageBreak")
            }
        }
    }

    // ---- SmartArt -------------------------------------------------------------------------------

    /** One line of a smartart block: `:::` closes it; anything else is an item, indented two spaces (or a tab) per level. */
    private fun artLine(raw: String) {
        if (raw.trim() == ":::") { closeArt(); return }
        if (raw.isBlank()) return
        var level = 0
        var i = 0
        var spaces = 0
        while (i < raw.length && (raw[i] == ' ' || raw[i] == '\t')) { if (raw[i] == '\t') level++ else if (++spaces % 2 == 0) level++; i++ }
        val item = raw.substring(i).replace(Regex("^([-+*]|\\d+[.)])\\s+"), "").replace("**", "").replace("`", "").trim()
        if (item.isNotEmpty()) artItems.add(JSONObject().put("text", item).put("level", level.coerceIn(0, 7)))
    }

    private fun closeArt() {
        val items = artItems.toList()
        art = null
        artItems.clear()
        atLineStart = true
        if (items.isEmpty()) { skipped++; return }
        leaveParagraphKind()
        cmd("insert.smartArt", JSONObject().put("layout", artLayout).put("items", JSONArray(items)))
        // Like a chart, the new graphic stays selected: a caption (added now) or collapsing it comes before the next paragraph break.
        if (!caption(artCaption)) cmd("caret.right")
        artCaption = ""
        needBreak = true
    }

    // ---- tables and charts ------------------------------------------------------------------------

    private fun addTableRow(line: String) { if (line.isNotBlank()) tableRows.add(line) }

    /** Written out only when the next line is not a table row: until then the table may still grow. */
    private fun flushTable() {
        if (tableRows.isEmpty()) return
        val rows = tableRows.map { r -> r.trim().trim('|').split('|').map { cleanCell(it) } }
            .filterNot { cells -> cells.all { it.matches(Regex(":?-{2,}:?")) } }
        tableRows.clear()
        if (rows.isEmpty()) return
        val width = rows.maxOf { it.size }
        leaveParagraphKind()
        val csv = rows.joinToString("\n") { r ->
            (r + List(width - r.size) { "" }).joinToString(",") { c -> if (c.any { it == ',' || it == '"' }) "\"" + c.replace("\"", "\"\"") + "\"" else c }
        }
        cmd("insert.spreadsheet", JSONObject().put("csv", csv).put("after", true).put("tidy", true).apply { design?.let { put("design", it) } })
        design = null
        // The caret is now in the paragraph below the table, which the next line writes into.
        needBreak = false
    }

    /** `::: table style=green header=1F4E9C band=EEF3FA align=center size=10 borders=inside` -> the engine's `design` object. */
    private fun tableDesign(args: List<String>): JSONObject {
        val d = JSONObject()
        val look = JSONObject()
        val borders = JSONObject()
        fun hex(v: String): String? = (COLOURS[v.lowercase()] ?: v.removePrefix("#")).takeIf { it.length == 6 && it.all { x -> x.isLetterOrDigit() } }?.uppercase()
        for (a in args) {
            val k = a.substringBefore('=').lowercase()
            val v = a.substringAfter('=', "")
            if (v.isEmpty()) continue
            when (k) {
                "style" -> d.put("style", TABLE_STYLES[v.lowercase()] ?: v)
                "header" -> hex(v)?.let { d.put("headerFill", it) }
                "headertext" -> hex(v)?.let { d.put("headerColor", it) }
                "band" -> hex(v)?.let { d.put("bandFill", it) }
                "align" -> if (v in setOf("left", "center", "right")) d.put("align", v)
                "size" -> v.toDoubleOrNull()?.let { d.put("size", it) }
                "firstcol" -> d.put("firstColumnBold", v == "bold")
                "total" -> d.put("totalRow", v == "bold")
                "banded" -> look.put("bandedRows", v != "off")
                "headerrow" -> look.put("headerRow", v != "off")
                "borders" -> borders.put("kind", v)
                "bordercolor" -> hex(v)?.let { borders.put("color", it) }
                "borderwidth" -> v.toDoubleOrNull()?.let { borders.put("width", it) }
            }
        }
        if (look.length() > 0) d.put("look", look)
        if (borders.has("kind")) d.put("borders", borders)
        return d
    }

    /** Table cells are plain text: every inline mark the model might put there is removed, and a link keeps only its label. */
    private fun cleanCell(cell: String): String =
        cell.replace(Regex("\\{link:[^}|]*\\|([^}]*)\\}"), "$1")
            .replace(Regex("\\{/?(c:[^}]*|c|sup|sub)\\}"), "")
            .replace("**", "").replace("__", "").replace("~~", "").replace("==", "").replace("`", "")
            .replace(Regex("(?<!\\w)\\*|\\*(?!\\w)"), "")
            .trim()

    /** Before a table or chart: a fresh paragraph that is not a list item, heading or block member. */
    private fun leaveParagraphKind() {
        if (needBreak) { cmd("text.newParagraph"); needBreak = false }
        if (list != 0) {
            if (list != 2) cmd("para.bullets", JSONObject().put("off", true))
            if (list != 1) cmd("para.numbering", JSONObject().put("off", true))
            list = 0
        }
        if (styled) { cmd("para.style", JSONObject().put("style", "Normal")); styled = false }
        if (block.isEmpty() && resetBlock) applyBlock()
    }

    private fun closeFence(body: String) {
        val lines = body.lines()
        val rest = lines.drop(1).joinToString("\n")
        val chart = runCatching { JSONObject(rest.trim()) }.getOrNull()
        val cats = chart?.optJSONArray("categories")
        val series = chart?.optJSONArray("series")
        if (chart == null || cats == null || series == null || cats.length() == 0 || series.length() == 0) {
            // Not a chart we can draw: say so, and keep any text rather than losing it.
            if (lines.firstOrNull()?.trim()?.lowercase() == "chart") skipped++ else emitPlain(rest)
            return
        }
        leaveParagraphKind()
        val type = chart.optString("type").let { if (it in CHART_TYPES) it else "column" }
        val data = JSONObject().put("categories", cats).put(
            "series",
            JSONArray().apply {
                for (i in 0 until series.length()) {
                    val s = series.optJSONObject(i) ?: continue
                    put(JSONObject().put("name", s.optString("name", "Series ${i + 1}")).put("values", s.optJSONArray("values") ?: JSONArray()))
                }
            },
        )
        cmd(
            "insert.chart",
            JSONObject().put("type", type).put("data", data).put("legend", if (series.length() > 1 || type == "pie" || type == "doughnut") "bottom" else "none")
                .apply { chart.optString("title").takeIf { it.isNotBlank() }?.let { put("title", it) } },
        )
        // The engine leaves the new chart selected; collapse that, or the next paragraph break would replace the chart.
        // A caption is added while it is still selected, so it lands right under the chart and leaves the caret after it.
        if (!caption(chart.optString("caption"))) cmd("caret.right")
        needBreak = true
    }

    /** A numbered caption ("Figure 1: …") under the selected chart or diagram. False when there is none to add. */
    private fun caption(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        cmd("references.caption", JSONObject().put("label", "Figure").put("text", t))
        return true
    }

    private companion object {
        const val UNKNOWN_LIST = 3
        val TABLE_STYLES = mapOf(
            "plain" to "PlainTable1", "light" to "GridTable1Light",
            "blue" to "GridTable4AccentBlue", "orange" to "GridTable4AccentOrange", "green" to "GridTable4AccentGreen", "purple" to "GridTable4AccentPurple",
            "listblue" to "ListTable3AccentBlue", "listorange" to "ListTable3AccentOrange", "listgreen" to "ListTable3AccentGreen", "listpurple" to "ListTable3AccentPurple",
        )
        val LAYOUTS = listOf("basicList", "process", "cycle", "hierarchy", "pyramid", "radial", "matrix", "venn").associateBy { it.lowercase() }
        val CHART_TYPES = setOf("column", "columnStacked", "bar", "barStacked", "line", "area", "pie", "doughnut", "scatter")
        val COLOURS = mapOf(
            "red" to "C00000", "green" to "2E7D32", "blue" to "1F4E9C", "orange" to "E36C0A", "purple" to "7030A0",
            "gray" to "595959", "grey" to "595959", "teal" to "00796B", "black" to "000000",
        )
        /** Callout colours: border, then fill. */
        val CALLOUTS = mapOf(
            "blue" to ("2E75B6" to "DEEAF6"), "green" to ("548235" to "E2EFDA"), "red" to ("C00000" to "FBE4E4"),
            "yellow" to ("BF9000" to "FFF2CC"), "gray" to ("7F7F7F" to "EDEDED"),
        )
    }
}
