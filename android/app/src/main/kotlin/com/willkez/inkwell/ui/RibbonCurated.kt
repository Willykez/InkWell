package com.willkez.inkwell.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.willkez.inkwell.editor.EditorUiState

private val SHAPES = listOf(
    "Rectangle" to "rectangle", "Rounded rectangle" to "roundedRectangle", "Oval" to "ellipse", "Triangle" to "triangle", "Diamond" to "diamond",
    "Line" to "line", "Arrow" to "arrow", "Star" to "star", "Heart" to "heart",
    "Straight connector" to "straightConnector", "Elbow connector" to "elbowConnector", "Curved connector" to "curvedConnector",
)
private val SYMBOLS = "© ® ™ § ¶ † ‡ • ° ± × ÷ € £ ¥ ¢ ← → ↑ ↓ ↔ ≤ ≥ ≠ ≈ ∞ π Ω α β µ ½ ¼ ¾ ✓ ✗ ★".split(' ')
private val MARGINS = listOf("Normal" to "normal", "Narrow" to "narrow", "Moderate" to "moderate", "Wide" to "wide", "Mirrored" to "mirrored", "Office 2003 default" to "office2003")
private val SIZES_PAGE = listOf("Letter", "Legal", "A4", "A3", "A5", "Executive")
private val BREAKS = listOf("Page" to "page", "Column" to "column", "Text wrapping" to "textWrapping", "Next page (section)" to "nextPage", "Continuous (section)" to "continuous", "Even page (section)" to "evenPage", "Odd page (section)" to "oddPage")
private val GAPS = listOf(0, 6, 12, 18, 24, 36)

@Composable
internal fun InsertGroups(ui: EditorUiState, d: Dispatcher) {
    fun on(id: String) = ui.isEnabled(id)
    var linkDialog by remember { mutableStateOf(false) }

    GroupBox("Pages") {
        RBtn("Cover page", null, on("insert.coverPage"), cmd = ui.ribbon?.byId?.get("insert.coverPage")) { d.id("insert.coverPage") }
        RBtn("Page break", Icons.Default.InsertPageBreak, on("insert.pageBreak")) { d.id("insert.pageBreak") }
        MoreMenu("Insert", "Pages", setOf("insert.coverPage", "insert.pageBreak"), ui, d)
    }
    GroupBox("Tables") {
        TableGridBtn(on("insert.table")) { r, c -> d.id("insert.table", mapOf("rows" to r, "cols" to c)) }
        // Draw Table needs a pen stroke; Insert Object / Text from File need a file path. None can be driven from a ribbon button.
        MoreMenu("Insert", "Tables", setOf("insert.table"), ui, d, hidden = setOf("table.draw"))
    }
    GroupBox("Illustrations") {
        RBtn("Pictures", Icons.Default.Image, on("insert.picture")) { d.id("insert.picture") }
        RBtn("Icons", Icons.Default.Star, on("insert.icon")) { d.id("insert.icon") }
        MenuBtn("Shapes", null, SHAPES.map { (n, k) -> MenuEntry(n, on("insert.shape")) { d.id("insert.shape", mapOf("kind" to k)) } }, on("insert.shape"), cmd = ui.ribbon?.byId?.get("insert.shape"))
        MenuBtn(
            "Chart", Icons.Default.BarChart,
            CHART_TYPES.map { (n, k, _) -> MenuEntry(n, on("insert.chart")) { d.id("insert.chart", mapOf("type" to k)) } } + MenuEntry("More options…", on("insert.chart")) { d.id("insert.chart") },
            on("insert.chart"),
        )
        MenuBtn(
            "SmartArt", Icons.Default.AccountTree,
            SMART_LAYOUTS.map { (n, k) -> MenuEntry(n, on("insert.smartArt")) { d.id("insert.smartArt", mapOf("layout" to k)) } } + MenuEntry("More options…", on("insert.smartArt")) { d.id("insert.smartArt") },
            on("insert.smartArt"),
        )
        RBtn("Canvas", Icons.Default.Brush, on("insert.canvas")) { d.id("insert.canvas") }
        MoreMenu("Insert", "Illustrations", setOf("insert.picture", "insert.icon", "insert.shape", "insert.chart", "insert.smartArt", "insert.canvas"), ui, d)
    }
    GroupBox("Links") {
        RBtn("Link", Icons.Default.Link, on("insert.link")) { linkDialog = true }
        MoreMenu("Insert", "Links", setOf("insert.link"), ui, d)
    }
    GroupBox("Header & Footer") {
        MenuBtn("Header", null, listOf("Blank" to "blank", "Blank (three columns)" to "blankThree", "Title" to "title").map { (n, k) -> MenuEntry(n) { d.id("insert.header", mapOf("preset" to k)) } }, on("insert.header"), cmd = ui.ribbon?.byId?.get("insert.header"))
        MenuBtn("Footer", null, listOf("Blank" to "blank", "Blank (three columns)" to "blankThree", "Page number" to "pageNumber").map { (n, k) -> MenuEntry(n) { d.id("insert.footer", mapOf("preset" to k)) } }, on("insert.footer"), cmd = ui.ribbon?.byId?.get("insert.footer"))
        MenuBtn(
            "Page number", Icons.Default.Numbers,
            listOf("Top of page" to "top", "Bottom of page" to "bottom", "Current position" to "current").flatMap { (pn, pos) ->
                listOf("left", "center", "right").map { al -> MenuEntry("$pn · $al") { d.id("insert.pageNumber", mapOf("position" to pos, "align" to al)) } }
            },
            on("insert.pageNumber"),
        )
        MoreMenu("Insert", "Header & Footer", setOf("insert.header", "insert.footer", "insert.pageNumber"), ui, d)
    }
    GroupBox("Text") {
        RBtn("Text box", null, on("insert.textBox"), cmd = ui.ribbon?.byId?.get("insert.textBox")) { d.id("insert.textBox") }
        RBtn("Date & time", null, on("insert.dateTime"), cmd = ui.ribbon?.byId?.get("insert.dateTime")) { d.id("insert.dateTime") }
        MoreMenu("Insert", "Text", setOf("insert.textBox", "insert.dateTime"), ui, d, hidden = setOf("insert.object", "insert.textFromFile"))
    }
    GroupBox("Symbols") {
        MenuBtn("Symbol", null, SYMBOLS.map { s -> MenuEntry(s) { d.id("insert.symbol", mapOf("char" to s)) } }, on("insert.symbol"), cmd = ui.ribbon?.byId?.get("insert.symbol"))
        RBtn("Equation", null, on("insert.equation"), cmd = ui.ribbon?.byId?.get("insert.equation")) { d.id("insert.equation") }
        MoreMenu("Insert", "Symbols", setOf("insert.symbol", "insert.equation"), ui, d)
    }

    if (linkDialog) LinkDialog(onDismiss = { linkDialog = false }) { url, text ->
        linkDialog = false
        d.id("insert.link", buildMap { put("url", url); if (text.isNotBlank()) put("text", text) })
    }
}

@Composable
private fun LinkDialog(onDismiss: () -> Unit, onOk: (String, String) -> Unit) {
    var url by remember { mutableStateOf("https://") }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Insert link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Address") })
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Text to display (optional)") })
            }
        },
        confirmButton = { TextButton({ onOk(url.trim(), text.trim()) }, enabled = url.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun LayoutGroups(ui: EditorUiState, d: Dispatcher) {
    fun on(id: String) = ui.isEnabled(id)
    GroupBox("Page Setup", onLauncher = { d.vm.openPanel("pageSetup") }) {
        MenuBtn("Margins", null, MARGINS.map { (n, k) -> MenuEntry(n) { d.id("layout.margins", mapOf("preset" to k)) } } + MenuEntry("Custom margins…") { d.vm.openPanel("pageSetup") }, on("layout.margins"), cmd = ui.ribbon?.byId?.get("layout.margins"))
        MenuBtn("Orientation", null, listOf("Portrait" to "portrait", "Landscape" to "landscape").map { (n, k) -> MenuEntry(n) { d.id("layout.orientation", mapOf("value" to k)) } }, on("layout.orientation"), cmd = ui.ribbon?.byId?.get("layout.orientation"))
        MenuBtn("Size", null, SIZES_PAGE.map { n -> MenuEntry(n) { d.id("layout.size", mapOf("name" to n)) } } + MenuEntry("More paper sizes…") { d.vm.openPanel("pageSetup") }, on("layout.size"), cmd = ui.ribbon?.byId?.get("layout.size"))
        MenuBtn(
            "Columns", Icons.Default.ViewColumn,
            listOf(MenuEntry("One") { d.id("layout.columns", mapOf("count" to 1)) }, MenuEntry("Two") { d.id("layout.columns", mapOf("count" to 2)) }, MenuEntry("Three") { d.id("layout.columns", mapOf("count" to 3)) },
                MenuEntry("Left") { d.id("layout.columns", mapOf("count" to 2, "preset" to "left")) }, MenuEntry("Right") { d.id("layout.columns", mapOf("count" to 2, "preset" to "right")) }),
            on("layout.columns"),
        )
        MenuBtn("Breaks", null, BREAKS.map { (n, k) -> MenuEntry(n) { d.id("layout.break", mapOf("kind" to k)) } }, on("layout.break"), cmd = ui.ribbon?.byId?.get("layout.break"))
        MoreMenu("Layout", "Page Setup", setOf("layout.margins", "layout.orientation", "layout.size", "layout.columns", "layout.break", "layout.pageSetup"), ui, d)
    }
    GroupBox("Paragraph", onLauncher = { d.vm.openPanel("paragraph") }) {
        Column {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                MenuBtn("Indent left", Icons.Default.FormatIndentIncrease, INDENTS.map { g -> MenuEntry("$g pt") { d.id("para.indents", mapOf("left" to g)) } }, on("para.indents"))
                MenuBtn("Indent right", Icons.Default.FormatIndentDecrease, INDENTS.map { g -> MenuEntry("$g pt") { d.id("para.indents", mapOf("right" to g)) } }, on("para.indents"))
            }
        }
        MenuBtn("Before", null, GAPS.map { g -> MenuEntry("$g pt") { d.id("para.spacing", mapOf("before" to g)) } }, on("para.spacing"), cmd = ui.ribbon?.byId?.get("para.spacing"))
        MenuBtn("After", null, GAPS.map { g -> MenuEntry("$g pt") { d.id("para.spacing", mapOf("after" to g)) } }, on("para.spacing"), cmd = ui.ribbon?.byId?.get("para.spacing"))
        MenuBtn("Line spacing", Icons.Default.FormatLineSpacing, lineSpacingEntries(d), on("para.lineSpacing"))
        MoreMenu("Layout", "Paragraph", setOf("para.spacing", "para.lineSpacing", "para.indents"), ui, d, hidden = setOf("para.dialog"))
    }
    // Arrange works on the selected picture, shape or text box; the buttons enable themselves when one is selected.
    GroupBox("Arrange") {
        MenuBtn("Position", Icons.Default.PictureInPicture, POSITIONS.map { (n, k) -> MenuEntry(n, on("arrange.position")) { d.id("arrange.position", mapOf("preset" to k)) } }, on("arrange.position"))
        MenuBtn("Wrap text", Icons.Default.WrapText, wrapEntries(d), on("arrange.wrap"))
        MenuBtn("Align", Icons.Default.AlignHorizontalCenter, listOf("Left" to "left", "Center" to "center", "Right" to "right").map { (n, k) -> MenuEntry(n, on("arrange.align")) { d.id("arrange.align", mapOf("value" to k)) } }, on("arrange.align"))
        RBtn("Bring forward", Icons.Default.FlipToFront, on("arrange.bringForward")) { d.id("arrange.bringForward") }
        RBtn("Send backward", Icons.Default.FlipToBack, on("arrange.sendBackward")) { d.id("arrange.sendBackward") }
        MenuBtn("Rotate", Icons.Default.RotateRight, rotateEntries(d), on("arrange.rotate"))
        RBtn("Group", Icons.Default.Link, on("arrange.group")) { d.id("arrange.group") }
        RBtn("Ungroup", Icons.Default.LinkOff, on("arrange.ungroup")) { d.id("arrange.ungroup") }
        MoreMenu(
            "Layout", "Arrange",
            setOf("arrange.position", "arrange.wrap", "arrange.align", "arrange.bringForward", "arrange.sendBackward", "arrange.rotate", "arrange.group", "arrange.ungroup"),
            ui, d,
            // Move/Resize and Copy-to are drag gestures on the page, Nudge is the arrow keys, and Selection Pane
            // lists objects as raw JSON.
            hidden = setOf("arrange.bounds", "arrange.copyTo", "arrange.nudge", "arrange.selectionPane"),
        )
    }
}

private val INDENTS = listOf(0, 18, 36, 54, 72)
private val POSITIONS = listOf(
    "Top left" to "topLeft", "Top center" to "topCenter", "Top right" to "topRight",
    "Middle left" to "middleLeft", "Middle center" to "middleCenter", "Middle right" to "middleRight",
    "Bottom left" to "bottomLeft", "Bottom center" to "bottomCenter", "Bottom right" to "bottomRight",
)

private val DESIGN_THEMES = listOf("Craft", "Studio", "Gallery", "Atelier", "Darkroom", "Sketchbook")
private val STYLE_SETS = listOf("Default" to "default", "Basic" to "basic", "Lines" to "lines", "Shaded" to "shaded", "Casual" to "casual", "Centered" to "centered", "Minimalist" to "minimalist", "Title" to "title")
private val FONT_PAIRS = listOf("Calibri" to "Calibri", "Arial" to "Arial", "Georgia" to "Georgia", "Times New Roman" to "Times New Roman", "Verdana" to "Verdana", "Cambria" to "Calibri", "Trebuchet MS" to "Georgia")
private val SPACINGS = listOf("Default" to "default", "No spacing" to "none", "Compact" to "compact", "Tight" to "tight", "Open" to "open", "Relaxed" to "relaxed", "Double" to "double")

private val WATERMARKS = listOf("CONFIDENTIAL", "DRAFT", "DO NOT COPY", "SAMPLE", "URGENT", "ASAP")

/** Design › Page Background: page colour, page borders and watermark, in the pickers Word uses. */
@Composable
internal fun DesignGroups(ui: EditorUiState, d: Dispatcher) {
    var watermark by remember { mutableStateOf(false) }
    fun on(id: String) = ui.isEnabled(id)
    GroupBox("Document Formatting") {
        MenuBtn("Themes", Icons.Default.Palette, DESIGN_THEMES.map { n -> MenuEntry(n) { d.id("design.theme", mapOf("name" to n)) } }, on("design.theme"))
        MenuBtn("Style set", Icons.Default.Style, STYLE_SETS.map { (n, k) -> MenuEntry(n) { d.id("design.styleSet", mapOf("name" to k)) } }, on("design.styleSet"))
        MenuBtn("Colors", Icons.Default.ColorLens, DESIGN_THEMES.map { n -> MenuEntry(n) { d.id("design.themeColors", mapOf("name" to n)) } }, on("design.themeColors"))
        MenuBtn("Fonts", Icons.Default.TextFields, FONT_PAIRS.map { (h, b) -> MenuEntry(if (h == b) h else "$h / $b") { d.id("design.themeFonts", mapOf("heading" to h, "body" to b)) } }, on("design.themeFonts"))
        MenuBtn("Spacing", Icons.Default.FormatLineSpacing, SPACINGS.map { (n, k) -> MenuEntry(n) { d.id("design.paragraphSpacing", mapOf("value" to k)) } }, on("design.paragraphSpacing"))
        MenuBtn(
            "Font size", Icons.Default.FormatSize,
            listOf("Larger 10%" to 10, "Smaller 10%" to -10).map { (n, pc) -> MenuEntry(n) { d.id("design.scaleFontSizes", mapOf("percent" to pc)) } },
            on("design.scaleFontSizes"),
        )
        // Effects only renamed the theme and Set as Default only showed a status line; neither changes the document.
        MoreMenu("Design", "Document Formatting", setOf("design.theme", "design.styleSet", "design.themeColors", "design.themeFonts", "design.paragraphSpacing", "design.scaleFontSizes"), ui, d, hidden = setOf("design.effects", "design.setDefault", "design.themes"))
    }
    GroupBox("Page Background") {
        MenuBtn(
            "Watermark", null,
            WATERMARKS.map { w -> MenuEntry(w) { d.id("design.watermark", mapOf("text" to w, "diagonal" to true, "color" to "C0C0C0")) } } +
                listOf(MenuEntry("Custom watermark…") { watermark = true }, MenuEntry("Remove watermark") { d.id("design.watermark", mapOf("remove" to true)) }),
            ui.isEnabled("design.watermark"), cmd = ui.ribbon?.byId?.get("design.watermark"),
        )
        ColorMenuBtn("Page Color", ui) { c -> d.id("design.pageColor", mapOf("color" to if (c == "auto") org.json.JSONObject.NULL else c)) }
        RBtn("Page borders", Icons.Default.BorderAll, ui.isEnabled("design.pageBorders")) { d.vm.openPanel("pageBorders") }
    }
    if (watermark) TextPromptDialog("Watermark", "Text", "CONFIDENTIAL", { watermark = false }) {
        watermark = false; d.id("design.watermark", mapOf("text" to it, "diagonal" to true, "color" to "C0C0C0"))
    }
}

private val CITATION_STYLES = listOf("APA", "Chicago", "Harvard (Anglia)", "IEEE", "ISO 690 (author-date)", "ISO 690 (numerical)", "MLA", "Turabian", "GB/T 7714", "GOST (name sort)", "GOST (title sort)", "SIST02")
private val CAPTION_LABELS = listOf("Figure", "Table", "Equation")

/**
 * References: the four groups people use daily are laid out by hand so each command works from its button
 * (the generic buttons asked for typed-in JSON fields or printed raw results); Index, Table of Authorities and
 * Fields stay generic. "Research" is hidden: Researcher is an online service and Inkwell is offline.
 */
@Composable
internal fun ReferencesGroups(ui: EditorUiState, d: Dispatcher) {
    fun on(id: String) = ui.isEnabled(id)
    GroupBox("Table of Contents") {
        RBtn("Table of contents", Icons.Default.Toc, on("references.toc")) { d.id("references.toc") }
        Column {
            MenuBtn(
                "Add text", Icons.Default.PlaylistAdd,
                listOf(MenuEntry("Do not show in table of contents") { d.id("references.addText", mapOf("level" to 0)) }) +
                    (1..3).map { l -> MenuEntry("Level $l") { d.id("references.addText", mapOf("level" to l)) } },
                on("references.addText"),
            )
        }
        RBtn("Update table", Icons.Default.Refresh, on("references.updateToc")) { d.id("references.updateToc") }
        MoreMenu("References", "Table of Contents", setOf("references.toc", "references.addText", "references.updateToc"), ui, d)
    }
    GroupBox("Footnotes") {
        RBtn("Insert footnote", Icons.Default.Notes, on("references.footnote")) { d.id("references.footnote") }
        RBtn("Insert endnote", Icons.Default.Notes, on("references.endnote")) { d.id("references.endnote") }
        RBtn("Next footnote", Icons.Default.ArrowDownward, on("references.nextFootnote")) { d.id("references.nextFootnote") }
        RBtn("Show notes", Icons.Default.Visibility, on("references.notes")) { d.id("references.notes") }
        MoreMenu("References", "Footnotes", setOf("references.footnote", "references.endnote", "references.nextFootnote", "references.notes"), ui, d)
    }
    GroupBox("Citations & Bibliography") {
        RBtn("Insert citation", Icons.Default.FormatQuote, on("references.citation")) { d.id("references.citation") }
        MenuBtn("Style", Icons.Default.Style, CITATION_STYLES.map { n -> MenuEntry(n) { d.id("references.citationStyle", mapOf("style" to n)) } }, on("references.citationStyle"))
        RBtn("Bibliography", Icons.Default.MenuBook, on("references.bibliography")) { d.id("references.bibliography") }
        MoreMenu("References", "Citations", setOf("references.citation", "references.citationStyle", "references.bibliography"), ui, d)
    }
    GroupBox("Captions") {
        SplitBtn(
            "Insert caption", Icons.Default.Image, on("references.caption"),
            CAPTION_LABELS.map { l -> MenuEntry("$l caption", on("references.caption")) { d.id("references.caption", mapOf("label" to l)) } },
        ) { d.id("references.caption", mapOf("label" to "Figure")) }
        RBtn("Table of figures", Icons.Default.Toc, on("references.tableOfFigures")) { d.id("references.tableOfFigures") }
        RBtn("Update table", Icons.Default.Refresh, on("references.updateFigures")) { d.id("references.updateFigures") }
        // Needs a target: go through the form, not a bare run.
        RBtn("Cross-reference", Icons.Default.Link, on("insert.crossReference")) { ui.ribbon?.byId?.get("insert.crossReference")?.let { d(it) } }
        MoreMenu("References", "Captions", setOf("references.caption", "references.tableOfFigures", "references.updateFigures", "insert.crossReference"), ui, d)
    }
}
