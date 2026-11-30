package com.willkez.inkwell.ui

import org.json.JSONArray

/** One input of a command, read from the registry's free-form `params` text. */
enum class FieldKind { TEXT, NUMBER, BOOL, JSON }

data class ParamField(val name: String, val optional: Boolean, val hint: String, val kind: FieldKind, val options: List<String>)

private val FIELD = Regex("\"([A-Za-z0-9_]+)\"(\\?)?\\s*:\\s*([^,}]*)")
private val QUOTED = Regex("\"([^\"]+)\"")

fun parseParams(p: String): List<ParamField> {
    if (p.isBlank() || p.trimStart().startsWith("{}")) return emptyList()
    val alternatives = Regex("\\}\\s*\\|\\s*\\{").containsMatchIn(p)
    return FIELD.findAll(p).map { m ->
        val hint = m.groupValues[3].trim()
        val h = hint.lowercase()
        val options = if (hint.contains('|')) QUOTED.findAll(hint).flatMap { it.groupValues[1].split('|') }.toList() else emptyList()
        val kind = when {
            h.startsWith("bool") -> FieldKind.BOOL
            h == "n" || h.startsWith("n ") || h.startsWith("number") || h.startsWith("integer") || h.startsWith("non-negative") ||
                h.startsWith("f32") || h.startsWith("u32") || h.startsWith("percent") || h.startsWith("pt") -> FieldKind.NUMBER
            h.startsWith("string") || h.startsWith("\"") -> FieldKind.TEXT
            else -> FieldKind.JSON
        }
        ParamField(m.groupValues[1], m.groupValues[2].isNotEmpty() || alternatives, hint, kind, options)
    }.toList()
}

/** A registry command: `location` is `Tab › Group › Sub-group`, exactly as the engine reports it. */
data class Cmd(val id: String, val label: String, val location: String, val shortcut: String, val params: String, val mutates: Boolean) {
    private val parts: List<String> get() = location.split(" › ")
    val tab: String get() = parts.first()
    val group: String get() = parts.getOrNull(1) ?: tab
    val sub: String get() = parts.drop(2).joinToString(" › ")
    val fields: List<ParamField> by lazy { parseParams(params) }

    /** Commands whose every input is optional run straight away; the rest ask first. */
    val needsInput: Boolean get() = fields.any { !it.optional }
}

data class RibbonGroup(val name: String, val cmds: List<Cmd>)

val RIBBON_TABS = listOf("Home", "Insert", "Draw", "Design", "Layout", "References", "Review", "View")

/**
 * Buttons left off the ribbon: ones with no use on a phone (windows, macros, SharePoint), ones that only duplicate another
 * (Display for Review, Copy Formatting), and ones that never did anything visible. They stay reachable from "Tell me what
 * you want to do". Keyed "Tab:id"; a bare id hides it on every tab.
 */
private val HIDDEN: Set<String> = setOf(
    // Home: clipboard, font, paragraph, styles, editing
    "Home:edit.pasteMerge", "Home:edit.copyFormat", "Home:edit.pasteFormat", "Home:edit.clipboardPane",
    "Home:format.doubleUnderline", "Home:format.underlineColor", "Home:format.outline", "Home:format.shadow", "Home:format.textEffects", "Home:format.shading",
    "Home:format.doubleStrikethrough", "Home:format.emphasisMark", "Home:format.hidden", "Home:format.emboss", "Home:format.engrave",
    "Home:format.scale", "Home:format.position", "Home:format.border", "Home:format.phonetic", "Home:format.enclose",
    "Home:list.define", "Home:list.multilevelPreset", "Home:para.defineBullet", "Home:para.defineNumber", "Home:para.setNumberingValue",
    "Home:para.distribute", "Home:para.asianTypography", "Home:para.outlineLevel", "Home:para.hangingIndent",
    "Home:styles.updateToMatch", "Home:styles.delete", "Home:styles.inspector", "Home:styles.manage", "Home:styles.apply", "Home:styles.pane",
    "Home:edit.findNext", "Home:edit.findPrevious", "Home:edit.advancedFind", "Home:edit.replaceAll", "Home:select.objects", "Home:select.similar",
    "Home:tools.dictate", "Home:review.editor",
    // Insert
    "Insert:insert.onlinePicture", "Insert:insert.model3d", "Insert:insert.screenshot", "Insert:addins.get", "Insert:insert.video", "Insert:insert.canvas",
    "Insert:insert.quickParts", "Insert:insert.autoText", "Insert:insert.docProperty", "Insert:insert.signatureLine", "Insert:insert.object",
    "Insert:insert.textFromFile", "Insert:insert.inkEquation", "Insert:insert.wordArt", "Insert:insert.icon", "Insert:insert.editHeader", "Insert:insert.editFooter",
    // Draw
    "Draw:draw.inkToShape", "Draw:draw.inkToMath", "Draw:draw.replay", "Draw:draw.addPen", "Draw:insert.canvas", "Draw:draw.lasso",
    // Layout
    "Layout:layout.lineNumbers", "Layout:layout.hyphenation", "Layout:layout.documentGrid", "Layout:layout.sectionRtl", "Layout:layout.textDirection", "Layout:layout.verticalAlign",
    // References
    "References:references.researcher", "References:references.nextFootnote", "References:references.notes", "References:references.noteOptions",
    "References:references.markCitation", "References:references.tableOfAuthorities", "References:references.updateAuthorities", "References:insert.crossReference",
    // Review
    "Review:review.spelling", "Review:review.thesaurus", "Review:review.readAloud", "Review:view.altTextPane", "Review:review.markup", "Review:review.trackingOptions",
    "Review:review.blockAuthors", "Review:review.restrict", "Review:review.hideInk", "Review:review.language",
    // View
    "View:view.webLayout", "View:view.draft", "View:view.focus", "View:view.immersive", "View:view.vertical", "View:view.sideToSide",
    "View:view.darkMode", "View:view.newWindow", "View:view.arrangeAll", "View:view.split", "View:view.sideBySide", "View:view.syncScroll", "View:view.switchWindows",
    "View:tools.macros", "View:tools.recordMacro", "View:file.properties", "View:view.multiplePages",
)
private fun hidden(c: Cmd) = c.id in HIDDEN || "${c.tab}:${c.id}" in HIDDEN

/** Tabs that appear only while they apply (a table, a picture, a header, …). */
val CONTEXT_TABS = listOf("Table Design", "Table Layout", "Picture Format", "Shape Format", "Equation", "Chart Design", "SmartArt Design", "Outlining", "Header & Footer")

class RibbonModel(val all: List<Cmd>, catalog: List<Cmd> = emptyList()) {
    val byId: Map<String, Cmd> = all.associateBy { it.id }

    /** What the ribbon shows: Word's own tabs, groups and wording when the engine provides them. */
    private val shown: List<Cmd> = catalog.ifEmpty { all }.filterNot(::hidden)
    private val byTab: Map<String, List<Cmd>> = shown.groupBy { it.tab }

    val tabs: List<String> = RIBBON_TABS.filter { byTab.containsKey(it) || it == "Home" }
    val contextTabs: List<String> = CONTEXT_TABS.filter { byTab.containsKey(it) }

    fun tabCmds(tab: String): List<Cmd> = byTab[tab].orEmpty()
    fun groups(tab: String): List<RibbonGroup> = tabCmds(tab).groupBy { it.group }.map { (g, c) -> RibbonGroup(g, c) }

    /** Every id whose enabled state the ribbon needs for `tab`, plus the contextual tabs' (to know which to show). */
    fun watchedIds(tab: String): List<String> =
        (tabCmds(tab) + contextTabs.flatMap { tabCmds(it) }).map { it.id }.plus("insert.closeHeader").distinct()

    companion object {
        fun parse(json: String, catalog: List<com.willkez.inkwell.bridge.CatalogItem> = emptyList()): RibbonModel {
            val arr = JSONArray(json)
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Cmd(o.getString("id"), o.optString("label"), o.optString("location"), o.optString("shortcut"), o.optString("params"), o.optBoolean("mutates", true))
            }
            val byId = list.associateBy { it.id }
            // Word's catalogue entries become ribbon buttons: its label and its tab › group.
            val cat = catalog.mapNotNull { c -> byId[c.id]?.copy(label = c.label, location = "${c.tab} › ${c.group}") }
            return RibbonModel(list, cat)
        }
    }
}
