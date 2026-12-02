package com.willkez.inkwell.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.willkez.inkwell.editor.EditorViewModel

/** The app theme: one accent (title bar, buttons, headers) chosen by the user; document colours are separate. */
object AppTheme {
    class Spec(val name: String, val primary: Color, val dark: Color, val gradient: List<Color>)
    val specs = listOf(
        Spec("Ocean", Color(0xFF2B579A), Color(0xFF1E3F73), listOf(Color(0xFF2B579A), Color(0xFF3949AB), Color(0xFF8E24AA), Color(0xFFD81B60))),
        Spec("Forest", Color(0xFF2E7D32), Color(0xFF1B5E20), listOf(Color(0xFF2E7D32), Color(0xFF00897B), Color(0xFF00838F), Color(0xFF2B579A))),
        Spec("Sunset", Color(0xFFE65100), Color(0xFFBF360C), listOf(Color(0xFFEF6C00), Color(0xFFC62828), Color(0xFFD81B60), Color(0xFF8E24AA))),
        Spec("Berry", Color(0xFFAD1457), Color(0xFF880E4F), listOf(Color(0xFFD81B60), Color(0xFF8E24AA), Color(0xFF3949AB), Color(0xFF2B579A))),
        Spec("Lagoon", Color(0xFF00796B), Color(0xFF004D40), listOf(Color(0xFF00897B), Color(0xFF00838F), Color(0xFF2B579A), Color(0xFF3949AB))),
        Spec("Slate", Color(0xFF455A64), Color(0xFF263238), listOf(Color(0xFF455A64), Color(0xFF3949AB), Color(0xFF2B579A), Color(0xFF00897B))),
    )
    var index by mutableIntStateOf(0)
    val current: Spec get() = specs[index.coerceIn(specs.indices)]
}
/** The accent; a little lighter in dark mode so it still reads as text and borders on dark surfaces. */
val WordBlue: Color get() = AppTheme.current.primary.let { if (Pal.dark) lerp(it, Color.White, 0.28f) else it }
val WordBlueDark: Color get() = AppTheme.current.dark.let { if (Pal.dark) lerp(it, Color.White, 0.28f) else it }
/** Flat on purpose: the app's chrome is one calm colour. (Callers still ask for a "gradient" of two equal stops.) */
val ThemeGradient: List<Color> get() = AppTheme.current.primary.let { listOf(it, it) }
val ContextAccent = Color(0xFFC55A11)

// ---- Rich palette: every tab, group, screen and file type gets its own colour ------------------
val PaletteBlue = Color(0xFF2B579A)
val PaletteTeal = Color(0xFF00897B)
val PalettePurple = Color(0xFF8E24AA)
val PalettePink = Color(0xFFD81B60)
val PaletteOrange = Color(0xFFEF6C00)
val PaletteGreen = Color(0xFF2E7D32)
val PaletteIndigo = Color(0xFF3949AB)
val PaletteCrimson = Color(0xFFC62828)
val PaletteCyan = Color(0xFF00838F)
val PaletteAmber = Color(0xFFF9A825)
val Palette = listOf(PaletteBlue, PaletteTeal, PalettePurple, PalettePink, PaletteOrange, PaletteGreen, PaletteIndigo, PaletteCrimson, PaletteCyan, PaletteAmber)

/** The colour a ribbon tab (and everything inside it) is drawn in. */
fun tabColor(tab: String): Color = when (tab) {
    "Home" -> PaletteBlue
    "Insert" -> PaletteTeal
    "Draw" -> PalettePurple
    "Design" -> PalettePink
    "Layout" -> PaletteOrange
    "References" -> PaletteGreen
    "Review" -> PaletteCrimson
    "View" -> PaletteCyan
    "Table Design", "Table Layout", "Picture Format" -> ContextAccent
    else -> Palette[(tab.hashCode() and 0x7fffffff) % Palette.size]
}

/** A pale wash of `c` (0 = white, 1 = full colour), for backgrounds that should still read as that colour. */
fun tint(c: Color, amount: Float = 0.12f): Color =
    if (Pal.dark) lerp(Color(0xFF22262D), c, (amount * 1.8f).coerceAtMost(0.5f)) else lerp(Color.White, c, amount)

/** The accent of the ribbon tab being drawn; group titles, dividers and toggles pick it up. */
val LocalAccent = compositionLocalOf { WordBlue }


/** Colour and short label for a document type (home screen, recent list, explorer). */
fun typeStyle(ext: String): Pair<Color, String> = when (ext.lowercase()) {
    "pdf" -> PaletteCrimson to "PDF"
    "txt" -> Color(0xFF546E7A) to "TXT"
    "md" -> PaletteIndigo to "MD"
    "odt" -> PaletteTeal to "ODT"
    "html", "htm" -> PaletteOrange to "HTM"
    "rtf" -> PalettePurple to "RTF"
    "doc" -> PaletteCyan to "DOC"
    "docm", "dotx" -> PalettePink to "DOC"
    else -> PaletteBlue to "DOCX"
}

/**
 * Routes a ribbon/menu command. Commands that need the Android side (file pickers, clipboard) or a
 * front-end surface (panes, zoom) are handled here; everything else goes to the engine.
 */
class Dispatcher(val vm: EditorViewModel, private val actions: EditorActions) {
    /** The system clipboard's text, for the Paste Special sheet. */
    fun clipboardText(): String = actions.clipboardText()

    operator fun invoke(cmd: Cmd) {
        if (!special(cmd.id)) vm.exec(cmd)
    }

    /** Run by id with known parameters (never asks for input). */
    fun id(id: String, params: Map<String, Any?> = emptyMap()) {
        if (params.isNotEmpty() || !special(id)) vm.run(id, params)
    }

    private fun pasteFromSystem(id: String) {
        val system = actions.clipboardText()
        vm.clipboardText { own -> vm.run(id, if (system.isEmpty() || system == own) emptyMap() else mapOf("text" to system)) }
    }

    private fun special(id: String): Boolean {
        when (id) {
            "file.save" -> actions.save()
            "file.saveAs" -> actions.saveCopy("docx")
            "file.exportPdf", "file.print", "file.printMarkup" -> actions.saveCopy("pdf")
            "file.open" -> actions.openFile()
            "file.close" -> actions.close()
            "file.new" -> vm.newDocument()
            "edit.undo" -> vm.undo()
            "edit.redo" -> vm.redo()
            "edit.copy" -> actions.copy(false)
            "edit.cut" -> actions.copy(true)
            "edit.paste" -> actions.paste()
            "insert.picture", "insert.pictureFromFile" -> actions.pickPicture()
            "view.zoomIn" -> vm.setZoom(vm.ui.value.zoom * 1.15f)
            "view.zoomOut" -> vm.setZoom(vm.ui.value.zoom / 1.15f)
            "view.zoom100", "view.pageWidth", "view.onePage", "view.multiplePages" -> vm.setZoom(1f)
            "view.zoom" -> vm.openPanel("zoom")
            "view.ruler" -> vm.toggleRuler()
            "view.navigationPane" -> vm.togglePanel("nav")
            "edit.find", "edit.advancedFind", "edit.replace" -> vm.openPanel("find")
            "view.stylesPane", "styles.pane", "styles.inspector" -> vm.togglePanel("styles")
            "view.commentsPane", "review.comments" -> vm.togglePanel("comments")
            "edit.clipboardPane" -> vm.togglePanel("clipboard")
            "file.info", "file.properties" -> vm.openPanel("info")
            "format.fontDialog" -> vm.openPanel("format")
            "review.changes", "review.issues" -> vm.openPanel("review")
            "tools.search" -> vm.openPanel("search")
            "references.toc" -> vm.openPanel("toc")
            "para.borders" -> vm.openPanel("borders")
            "design.pageBorders" -> vm.openPanel("pageBorders")
            "table.borders", "table.shading", "table.borderPainter" -> vm.openPanel("tableFormat")
            // Both commands' params are written with a "?" or a "|" alternative, so the ribbon
            // never treats them as needing input (see Cmd.needsInput) and would otherwise run
            // them with nothing chosen: insert.link with no url/bookmark/heading fails outright,
            // and table.quick with no kind always inserts the same default table. Routing them
            // to their own sheet is what actually lets the user choose.
            "insert.link" -> vm.openPanel("link")
            // Commands that only ask a front end to open a dialog (engine `ui_requests`), which this app never
            // read: from the ribbon they silently did nothing. Each now opens its own sheet.
            "edit.goto" -> vm.openPanel("goto")
            "edit.pasteSpecial" -> vm.openPanel("pasteSpecial")
            "layout.pageSetup" -> vm.openPanel("pageSetup")
            "para.dialog" -> vm.openPanel("paragraph")
            "insert.icon" -> vm.openPanel("icons")
            "insert.chart" -> vm.openPanel("chart")
            "insert.smartArt" -> vm.openPanel("smartArt")
            "references.citation" -> vm.openPanel("citation")
            // The engine's own clipboard is empty after copying in another app; hand it the system clipboard's text,
            // as plain Paste does (the same text as our own copy keeps its formatting).
            "edit.pasteText", "edit.pasteMerge" -> pasteFromSystem(id)
            "table.quick" -> vm.openPanel("quickTables")
            else -> return false
        }
        return true
    }
}
