@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.willkez.inkwell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.inkwell.editor.EditorViewModel
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

// ---------------------------------------------------------------------------------------------
// Sheets for ribbon commands that the engine only answers with "open a dialog" (Go To, Paste Special,
// Page Setup, Paragraph, Icons, Chart, SmartArt) or that need real input (Insert Citation). The engine's
// `ui_requests` were never read by this app, so these buttons used to do nothing or print raw JSON.
// ---------------------------------------------------------------------------------------------

@Composable
private fun RField(label: String, value: String, onChange: (String) -> Unit, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

/** A tappable row for a choice in a list. */
@Composable
private fun ChoiceRow(title: String, subtitle: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, selected: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) PillOn else PillIdle).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = WordBlue)
        Column(Modifier.weight(1f).padding(start = if (icon != null) 12.dp else 0.dp)) {
            Text(title, fontSize = 15.sp, color = SheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = SheetMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun decimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

private fun numeric(text: String): String = text.filter { it.isDigit() || it == '.' || it == '-' || it == ',' }

// ---------------------------------------------------------------------------------------------
// Home › Editing › Go To
// ---------------------------------------------------------------------------------------------

@Composable
fun GoToSheet(vm: EditorViewModel, d: Dispatcher, onDismiss: () -> Unit) {
    var what by remember { mutableStateOf("page") }
    var number by remember { mutableStateOf("") }
    var bookmarks by remember { mutableStateOf(listOf<String>()) }
    LaunchedEffect(Unit) {
        vm.query("link.targets") { out ->
            runCatching {
                val b = JSONObject(out).optJSONArray("bookmarks")
                bookmarks = (0 until (b?.length() ?: 0)).map { b!!.getString(it) }
            }
        }
    }
    fun go(params: Map<String, Any?>) { d.id("edit.goto", params); onDismiss() }

    AppSheet(onDismiss) {
        SheetTitle("Go to", "Home › Editing")
        PillRow {
            Pill("Page", what == "page") { what = "page"; number = "" }
            Pill("Paragraph", what == "paragraph") { what = "paragraph"; number = "" }
            Pill("Bookmark", what == "bookmark") { what = "bookmark" }
        }
        if (what == "bookmark") {
            SheetScroll(0.5f) {
                if (bookmarks.isEmpty()) Text("This document has no bookmarks yet (Insert › Links › Bookmark).", Modifier.padding(top = 12.dp), fontSize = 13.sp, color = SheetMuted)
                bookmarks.forEach { b -> ChoiceRow(b) { go(mapOf("bookmark" to b)) } }
            }
        } else {
            RField(if (what == "page") "Page number" else "Paragraph number", number, { number = it.filter(Char::isDigit) }, KeyboardType.Number)
            PrimaryButton("Go", number.toIntOrNull() != null) { go(mapOf(what to number.toInt())) }
            if (what == "page") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ go(mapOf("pageBy" to -1)) }, Modifier.weight(1f)) { Text("Previous page") }
                    OutlinedButton({ go(mapOf("pageBy" to 1)) }, Modifier.weight(1f)) { Text("Next page") }
                }
            }
        }
        DoneButton("Cancel", onDismiss)
    }
}

// ---------------------------------------------------------------------------------------------
// Home › Clipboard › Paste Special
// ---------------------------------------------------------------------------------------------

@Composable
fun PasteSpecialSheet(vm: EditorViewModel, d: Dispatcher, onDismiss: () -> Unit) {
    val clip = remember { d.clipboardText() }
    var formats by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(Unit) {
        vm.query("edit.pasteSpecial", if (clip.isEmpty()) "" else JSONObject(mapOf("text" to clip)).toString()) { out ->
            formats = runCatching {
                val a = JSONObject(out).getJSONArray("formats")
                (0 until a.length()).map { i -> a.getJSONObject(i).let { it.getString("id") to it.getString("label") } }
            }.getOrDefault(emptyList())
        }
    }
    AppSheet(onDismiss) {
        SheetTitle("Paste special", "Home › Clipboard")
        if (clip.isNotEmpty()) Text(clip.take(160), Modifier.padding(bottom = 8.dp), fontSize = 12.sp, color = SheetMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val list = formats
        when {
            list == null -> Text("Checking the clipboard…", fontSize = 13.sp, color = SheetMuted)
            list.isEmpty() -> Text("The clipboard is empty. Copy something first.", fontSize = 13.sp, color = SheetMuted)
            else -> list.forEach { (id, label) ->
                ChoiceRow(label) {
                    d.id("edit.pasteSpecial", buildMap { put("as", id); if (clip.isNotEmpty()) put("text", clip) })
                    onDismiss()
                }
            }
        }
        DoneButton("Cancel", onDismiss)
    }
}

// ---------------------------------------------------------------------------------------------
// Layout › Page Setup
// ---------------------------------------------------------------------------------------------

private val PS_MARGINS = listOf("Normal" to "normal", "Narrow" to "narrow", "Moderate" to "moderate", "Wide" to "wide", "Mirrored" to "mirrored", "Office 2003" to "office2003")
private val PS_SIZES = listOf("Letter", "Legal", "A4", "A3", "A5", "Executive")
private val PS_COLUMNS = listOf("One" to mapOf("count" to 1), "Two" to mapOf("count" to 2), "Three" to mapOf("count" to 3), "Left" to mapOf("count" to 2, "preset" to "left"), "Right" to mapOf("count" to 2, "preset" to "right"))
private val PS_VALIGN = listOf("Top" to "top", "Center" to "center", "Justified" to "justify", "Bottom" to "bottom")

@Composable
fun PageSetupSheet(d: Dispatcher, onDismiss: () -> Unit) {
    var top by remember { mutableStateOf("") }
    var bottom by remember { mutableStateOf("") }
    var left by remember { mutableStateOf("") }
    var right by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(setOf<String>()) }
    fun choose(key: String, id: String, params: Map<String, Any?>) { picked = picked.filterNot { it.startsWith("$key:") }.toSet() + "$key:$id"; d.id(id, params) }
    fun on(key: String, value: String) = "$key:$value" in picked

    AppSheet(onDismiss) {
        SheetTitle("Page setup", "Layout › Page Setup")
        SheetScroll(1.1f) {
            SectionLabel("Margins")
            PillRow { PS_MARGINS.forEach { (n, k) -> Pill(n, on("m", k)) { choose("m", "layout.margins", mapOf("preset" to k)); picked = picked + "m:$k" } } }
            Text("Custom margins (inches)", Modifier.padding(top = 10.dp), fontSize = 12.sp, color = SheetMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RField("Top", top, { top = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
                RField("Bottom", bottom, { bottom = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RField("Left", left, { left = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
                RField("Right", right, { right = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
            }
            val custom = buildMap<String, Any?> {
                decimal(top)?.let { put("top", it * 72) }; decimal(bottom)?.let { put("bottom", it * 72) }
                decimal(left)?.let { put("left", it * 72) }; decimal(right)?.let { put("right", it * 72) }
            }
            PrimaryButton("Apply margins", custom.isNotEmpty()) { d.id("layout.margins", custom) }

            SectionLabel("Orientation")
            PillRow {
                Pill("Portrait", on("o", "portrait")) { choose("o", "layout.orientation", mapOf("value" to "portrait")); picked = picked + "o:portrait" }
                Pill("Landscape", on("o", "landscape")) { choose("o", "layout.orientation", mapOf("value" to "landscape")); picked = picked + "o:landscape" }
            }
            SectionLabel("Paper size")
            PillRow { PS_SIZES.forEach { n -> Pill(n, on("s", n)) { choose("s", "layout.size", mapOf("name" to n)); picked = picked + "s:$n" } } }
            SectionLabel("Columns")
            PillRow { PS_COLUMNS.forEach { (n, p) -> Pill(n, on("c", n)) { choose("c", "layout.columns", p); picked = picked + "c:$n" } } }
            SectionLabel("Vertical alignment")
            PillRow { PS_VALIGN.forEach { (n, k) -> Pill(n, on("v", k)) { choose("v", "layout.verticalAlign", mapOf("value" to k)); picked = picked + "v:$k" } } }
        }
        DoneButton("Done", onDismiss)
    }
}

// ---------------------------------------------------------------------------------------------
// Home › Paragraph dialog
// ---------------------------------------------------------------------------------------------

private val PG_ALIGN = listOf("Left" to "para.alignLeft", "Center" to "para.alignCenter", "Right" to "para.alignRight", "Justify" to "para.justify")
private val PG_LINE = listOf("Single" to 1.0, "1.15" to 1.15, "1.5" to 1.5, "Double" to 2.0)

@Composable
fun ParagraphSheet(d: Dispatcher, onDismiss: () -> Unit) {
    var align by remember { mutableStateOf<String?>(null) }
    var left by remember { mutableStateOf("") }
    var right by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var before by remember { mutableStateOf("") }
    var after by remember { mutableStateOf("") }
    var line by remember { mutableStateOf<Double?>(null) }
    var exact by remember { mutableStateOf("") }

    AppSheet(onDismiss) {
        SheetTitle("Paragraph", "Home › Paragraph")
        SheetScroll(1.1f) {
            SectionLabel("Alignment")
            PillRow { PG_ALIGN.forEach { (n, id) -> Pill(n, align == id) { align = id } } }
            SectionLabel("Indentation (points)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RField("Left", left, { left = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
                RField("Right", right, { right = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
            }
            RField("First line (negative = hanging)", first, { first = numeric(it) }, KeyboardType.Decimal)
            SectionLabel("Spacing (points)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RField("Before", before, { before = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
                RField("After", after, { after = numeric(it) }, KeyboardType.Decimal, modifier = Modifier.weight(1f))
            }
            SectionLabel("Line spacing")
            PillRow { PG_LINE.forEach { (n, v) -> Pill(n, line == v && exact.isBlank()) { line = v; exact = "" } } }
            RField("Exactly (points)", exact, { exact = numeric(it); if (exact.isNotBlank()) line = null }, KeyboardType.Decimal)
        }
        val canApply = align != null || listOf(left, right, first, before, after, exact).any { decimal(it) != null } || line != null
        PrimaryButton("Apply", canApply) {
            align?.let { d.id(it) }
            val indents = buildMap<String, Any?> {
                decimal(left)?.let { put("left", it) }; decimal(right)?.let { put("right", it) }; decimal(first)?.let { put("firstLine", it) }
            }
            if (indents.isNotEmpty()) d.id("para.indents", indents)
            val spacing = buildMap<String, Any?> { decimal(before)?.let { put("before", it) }; decimal(after)?.let { put("after", it) } }
            if (spacing.isNotEmpty()) d.id("para.spacing", spacing)
            val ex = decimal(exact)
            when {
                ex != null -> d.id("para.lineSpacing", mapOf("exactly" to ex))
                line != null -> d.id("para.lineSpacing", mapOf("value" to line))
            }
            onDismiss()
        }
        DoneButton("Cancel", onDismiss)
    }
}

// ---------------------------------------------------------------------------------------------
// Insert › Illustrations › Icons
// ---------------------------------------------------------------------------------------------

private class IconEntry(val id: String, val name: String, val category: String)

private val ICON_SIZES = listOf("Small" to 36, "Medium" to 72, "Large" to 108, "Extra large" to 144)

/** The engine's own icon library: search it, narrow by category, pick a colour and a size, tap one to insert. */
@Composable
fun IconsSheet(vm: EditorViewModel, d: Dispatcher, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var colour by remember { mutableStateOf("000000") }
    var size by remember { mutableIntStateOf(72) }
    var icons by remember { mutableStateOf(listOf<IconEntry>()) }
    var categories by remember { mutableStateOf(listOf<String>()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(query, category) {
        if (query.isNotEmpty()) delay(250) // while typing, wait for a pause
        val params = JSONObject().apply { if (query.isNotBlank()) put("query", query.trim()); category?.let { put("category", it) } }.toString()
        vm.query("insert.icon", params) { out ->
            runCatching {
                val a = JSONObject(out).getJSONArray("icons")
                val list = (0 until a.length()).map { i -> a.getJSONObject(i).let { IconEntry(it.getString("id"), it.optString("name", it.getString("id")), it.optString("category")) } }
                icons = list
                if (categories.isEmpty()) categories = list.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
            }
            loaded = true
        }
    }

    AppSheet(onDismiss) {
        SheetTitle("Icons", "Insert › Illustrations")
        RField("Search icons", query, { query = it })
        if (categories.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            PillRow {
                Pill("All", category == null) { category = null }
                categories.forEach { c -> Pill(c, category == c) { category = if (category == c) null else c } }
            }
        }
        SectionLabel("Colour")
        SwatchRow(colour, LINE_COLORS) { colour = it }
        SectionLabel("Size")
        PillRow { ICON_SIZES.forEach { (n, v) -> Pill(n, size == v) { size = v } } }
        SectionLabel(if (loaded) "${icons.size} icon${if (icons.size == 1) "" else "s"} — tap one to insert" else "Loading…")
        SheetScroll(0.7f) {
            PillRow {
                icons.take(160).forEach { ic ->
                    Pill(ic.name, false) { d.id("insert.icon", mapOf("id" to ic.id, "color" to colour, "size" to size)); onDismiss() }
                }
            }
            if (loaded && icons.isEmpty()) Text("No icons match. Try another word or category.", fontSize = 13.sp, color = SheetMuted)
        }
        DoneButton("Cancel", onDismiss)
    }
}

// ---------------------------------------------------------------------------------------------
// Insert › Illustrations › Chart and SmartArt
// ---------------------------------------------------------------------------------------------

internal val CHART_TYPES = listOf(
    Triple("Column", "column", Icons.Default.BarChart), Triple("Stacked column", "columnStacked", Icons.Default.StackedBarChart),
    Triple("Bar", "bar", Icons.Default.Equalizer), Triple("Stacked bar", "barStacked", Icons.Default.StackedBarChart),
    Triple("Line", "line", Icons.Default.ShowChart), Triple("Area", "area", Icons.Default.StackedLineChart),
    Triple("Pie", "pie", Icons.Default.PieChart), Triple("Doughnut", "doughnut", Icons.Default.DonutLarge),
    Triple("Scatter", "scatter", Icons.Default.ScatterPlot),
)

private val LEGENDS = listOf("Right" to "right", "Bottom" to "bottom", "Top" to "top", "Left" to "left", "None" to "none")

@Composable
fun ChartSheet(d: Dispatcher, onDismiss: () -> Unit) {
    var type by remember { mutableStateOf("column") }
    var title by remember { mutableStateOf("") }
    var legend by remember { mutableStateOf("right") }
    var labels by remember { mutableStateOf(false) }
    AppSheet(onDismiss) {
        SheetTitle("Insert chart", "Insert › Illustrations")
        SheetScroll(1f) {
            CHART_TYPES.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (name, id, icon) -> Box(Modifier.weight(1f)) { ChoiceRow(name, icon = icon, selected = type == id) { type = id } } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            RField("Chart title (optional)", title, { title = it })
            SectionLabel("Legend")
            PillRow { LEGENDS.forEach { (n, k) -> Pill(n, legend == k) { legend = k } } }
            SwitchRow("Data labels", labels) { labels = it }
            Text("The chart starts with sample data; use the Chart Design tab to change its type or data.", Modifier.padding(top = 6.dp), fontSize = 12.sp, color = SheetMuted)
        }
        PrimaryButton("Insert chart") {
            d.id("insert.chart", buildMap<String, Any?> { put("type", type); if (title.isNotBlank()) put("title", title.trim()); put("legend", legend); put("dataLabels", labels) })
            onDismiss()
        }
        DoneButton("Cancel", onDismiss)
    }
}

internal val SMART_LAYOUTS = listOf(
    "Basic list" to "basicList", "Process" to "process", "Cycle" to "cycle", "Hierarchy" to "hierarchy",
    "Pyramid" to "pyramid", "Radial" to "radial", "Matrix" to "matrix", "Venn" to "venn",
)
private val SMART_COLORS = listOf("Accent 1" to "accent1", "Accent 2" to "accent2", "Accent 3" to "accent3", "Accent 4" to "accent4", "Accent 5" to "accent5", "Accent 6" to "accent6", "Colorful" to "colorful")

@Composable
fun SmartArtSheet(d: Dispatcher, onDismiss: () -> Unit) {
    var layout by remember { mutableStateOf("basicList") }
    var colours by remember { mutableStateOf("accent1") }
    var text by remember { mutableStateOf("") }
    AppSheet(onDismiss) {
        SheetTitle("Insert SmartArt", "Insert › Illustrations")
        SheetScroll(1f) {
            SectionLabel("Layout")
            PillRow { SMART_LAYOUTS.forEach { (n, k) -> Pill(n, layout == k) { layout = k } } }
            SectionLabel("Colours")
            PillRow { SMART_COLORS.forEach { (n, k) -> Pill(n, colours == k) { colours = k } } }
            RField("Items — one per line (empty = sample text)", text, { text = it }, singleLine = false, modifier = Modifier.heightIn(min = 110.dp))
        }
        PrimaryButton("Insert SmartArt") {
            val items = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            d.id("insert.smartArt", buildMap<String, Any?> { put("layout", layout); put("colors", colours); if (items.isNotEmpty()) put("items", items) })
            onDismiss()
        }
        DoneButton("Cancel", onDismiss)
    }
}

// ---------------------------------------------------------------------------------------------
// References › Citations › Insert Citation
// ---------------------------------------------------------------------------------------------

private class SourceRow(val tag: String, val title: String, val author: String, val year: String)

private val SOURCE_KINDS = listOf("Book" to "book", "Journal article" to "article", "Website" to "website", "Report" to "report", "Conference" to "conference", "Other" to "other")

/** Cite a source already in the document, or add a new one (author, title, year…) and cite it in one go. */
@Composable
fun CitationSheet(vm: EditorViewModel, d: Dispatcher, onDismiss: () -> Unit) {
    var sources by remember { mutableStateOf(listOf<SourceRow>()) }
    var adding by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf("book") }
    var author by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var publisher by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.query("references.sources") { out ->
            runCatching {
                val a = JSONArray(out)
                sources = (0 until a.length()).map { i -> a.getJSONObject(i).let { SourceRow(it.optString("tag"), it.optString("title"), it.optString("author"), it.optString("year")) } }
            }
            adding = sources.isEmpty()
        }
    }

    AppSheet(onDismiss) {
        SheetTitle("Insert citation", "References › Citations & Bibliography")
        SheetScroll(1f) {
            if (!adding) {
                RField("Page(s) to cite (optional)", pages, { pages = it })
                SectionLabel("Sources in this document")
                sources.forEach { s ->
                    ChoiceRow(s.title.ifBlank { s.tag }, listOf(s.author, s.year).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }) {
                        d.id("references.citation", buildMap { put("tag", s.tag); if (pages.isNotBlank()) put("pages", pages.trim()) })
                        onDismiss()
                    }
                }
                QuietButton("Add a new source") { adding = true }
            } else {
                SectionLabel("Type of source")
                PillRow { SOURCE_KINDS.forEach { (n, k) -> Pill(n, kind == k) { kind = k } } }
                RField("Author (Last, First; Last, First)", author, { author = it })
                RField("Title", title, { title = it })
                RField("Year", year, { year = it.filter(Char::isDigit).take(4) }, KeyboardType.Number)
                if (kind != "website") RField("Publisher or journal", publisher, { publisher = it })
                if (kind == "website") RField("Web address", url, { url = it }, KeyboardType.Uri)
                RField("Page(s) to cite (optional)", pages, { pages = it })
            }
        }
        if (adding) {
            PrimaryButton("Add source and cite", title.isNotBlank()) {
                val source = buildMap<String, Any?> {
                    put("kind", kind); put("title", title.trim())
                    if (author.isNotBlank()) put("author", author.trim())
                    if (year.isNotBlank()) put("year", year)
                    if (publisher.isNotBlank()) put(if (kind == "article") "journal" else "publisher", publisher.trim())
                    if (url.isNotBlank()) put("url", url.trim())
                }
                d.id("references.citation", buildMap<String, Any?> { put("source", source); if (pages.isNotBlank()) put("pages", pages.trim()) })
                onDismiss()
            }
        }
        DoneButton("Cancel", onDismiss)
    }
}
