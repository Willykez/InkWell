package com.willkez.inkwell.ai

import org.json.JSONArray

/**
 * The editor's own command list, as the assistant may use it.
 *
 * The engine describes every command it has (id, label, parameters). Rather than wire a few of them by hand, the
 * assistant is given the safe part of that list and may run any of it with a `::: do` line, so it can use the editor
 * the way a person would: spacing, fonts, indents, page setup, table editing, shapes and more.
 */
object AiTools {

    /** Command families the assistant may use. File, review, mail-merge, developer, view and find/replace commands are left out. */
    private val families = setOf(
        "format.", "para.", "table.", "insert.", "list.", "layout.", "styles.", "design.", "smartArt.", "shape.", "chart.", "fields.", "references.",
    )

    /** Inside those families: commands that need a file, a dialog or a pane, or that have their own safer markup. */
    private val blocked = setOf(
        "insert.picture", "insert.object", "insert.textFromFile", "insert.signatureLine", "insert.icon", "insert.quickParts",
        "insert.header", "insert.footer", "insert.editHeader", "insert.editFooter", "insert.createHeader", "insert.createFooter",
        "insert.closeHeader", "insert.removeHeader", "insert.removeFooter", "insert.removeEmptyHeaders", "insert.link", "insert.spreadsheet",
        "insert.chart", "insert.smartArt", "insert.pageBreak", "insert.table", "insert.coverPage", "insert.blankPage", "insert.autoText",
        "insert.crossReference", "insert.docProperty", "insert.field",
        // Notes and research panes move the caret into another story or open a pane; the table of contents, index and captions are fine.
        "references.footnote", "references.endnote", "references.sources", "references.researcher", "references.notes", "references.nextFootnote",
        "references.noteOptions", "references.convertNotes", "references.markCitation", "references.tableOfAuthorities", "references.updateAuthorities",
    )

    fun allowed(id: String): Boolean =
        families.any { id.startsWith(it) } && id !in blocked &&
            !id.endsWith("Dialog") && !id.endsWith("Pane") && !id.endsWith("Gallery") && !id.contains("Drag") && !id.startsWith("table.draw") &&
            !id.startsWith("table.eraser") && !id.startsWith("table.borderPainter")

    /**
     * One line per allowed command: `id  {params}  (label)`. [describeJson] is the engine's `commandsJson()`.
     * Anything that cannot be read gives an empty list, and the assistant simply has the markup alone.
     */
    fun catalog(describeJson: String, budget: Int = 26_000): String {
        val arr = runCatching { JSONArray(describeJson) }.getOrNull() ?: return ""
        val lines = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty() || !allowed(id)) continue
            val params = o.optString("params").replace(Regex("\\s+"), " ").take(220)
            val label = o.optString("label")
            lines.add(if (params.isBlank()) "$id  ($label)" else "$id  $params")
        }
        val out = StringBuilder()
        for (l in lines.sorted()) {
            if (out.length + l.length + 1 > budget) break
            out.append(l).append('\n')
        }
        return out.toString().trimEnd()
    }
}
