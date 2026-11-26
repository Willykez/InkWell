package com.willkez.inkwell.viewer

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Html
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.Toc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.willkez.inkwell.data.DeviceDoc
import com.willkez.inkwell.md.Markdown
import com.willkez.inkwell.md.PdfExporter
import com.willkez.inkwell.md.ReaderTheme
import com.willkez.inkwell.md.dp as viewDp
import com.willkez.inkwell.md.mkVSpace
import com.willkez.inkwell.ui.ThemeGradient
import com.willkez.inkwell.ui.Pal
import com.willkez.inkwell.ui.Backdrop
import com.willkez.inkwell.ui.Ink
import com.willkez.inkwell.ui.typeStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the viewer has made of a file. */
private sealed interface Content {
    data object Loading : Content
    data class Markdown(val text: String) : Content
    data class Plain(val text: String) : Content
    data class Web(val html: String) : Content
    data class Words(val blocks: List<Block>) : Content
    data object Pdf : Content
    data class Failed(val reason: String) : Content
}

private fun decode(bytes: ByteArray): String {
    val skip = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
    return String(bytes, skip, bytes.size - skip, Charsets.UTF_8)
}

private fun htmlToText(html: String): String =
    Html.fromHtml(html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), ""), Html.FROM_HTML_MODE_LEGACY).toString().trim()

private fun load(ctx: android.content.Context, doc: DeviceDoc): Content {
    val ext = doc.extension
    if (ext == "pdf") return Content.Pdf
    val bytes = FileOps.read(ctx, doc.uri) ?: return Content.Failed("This file could not be read, or it is larger than the viewer can hold.")
    return runCatching<Content> {
        when (ext) {
            "md", "markdown" -> Content.Markdown(decode(bytes))
            "html", "htm" -> Content.Web(decode(bytes))
            "docx", "docm", "dotx" -> Content.Words(DocText.docx(bytes)).takeIf { (it.blocks).isNotEmpty() } ?: Content.Failed("There is no readable text in this document.")
            "odt" -> Content.Words(DocText.odt(bytes)).takeIf { it.blocks.isNotEmpty() } ?: Content.Failed("There is no readable text in this document.")
            "rtf" -> Content.Plain(DocText.rtf(String(bytes, Charsets.ISO_8859_1)))
            "doc" -> Content.Failed("The old binary .doc format can't be previewed. Use Edit to open it in the word processor.")
            else -> Content.Plain(decode(bytes))
        }
    }.getOrElse { Content.Failed("This file could not be read: ${it.message}") }
}

/** The words of the file as plain text, for Copy and Share-as-text; null for a PDF. */
private fun textOf(c: Content): String? = when (c) {
    is Content.Markdown -> c.text
    is Content.Plain -> c.text
    is Content.Web -> htmlToText(c.html)
    is Content.Words -> c.blocks.plainText()
    else -> null
}

private val Cream = Color(0xFFFFFFFF)

/**
 * A reader for any document the Device documents list can show: Markdown (the MDEncyclopedia renderer), PDF pages,
 * Word and OpenDocument text, plain text and web pages, each with its own view. Share, rename and copy work on all.
 */
@Composable
fun ViewerScreen(
    doc: DeviceDoc,
    onBack: () -> Unit,
    onEdit: (() -> Unit)?,
    onChanged: (DeviceDoc) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var current by remember(doc.uri) { mutableStateOf(doc) }
    val content by produceState<Content>(Content.Loading, current.uri) { value = withContext(Dispatchers.IO) { load(ctx, current) } }

    // Reader theme and text size are shared by the Markdown, text and Word views.
    remember { ReaderTheme.init(ctx) }
    // The page follows the app's Light / Dark / System setting; the menu can flip it for this document only.
    var override by remember { mutableStateOf<Boolean?>(null) }
    val dark = override ?: Pal.dark
    ReaderTheme.setDark(dark)
    var level by remember { mutableIntStateOf(ReaderTheme.fontSizeLevel) }

    var menu by remember { mutableStateOf(false) }
    var shareMenu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var contents by remember { mutableStateOf(false) }
    val headings = remember(current.uri) { mutableListOf<Triple<Int, String, View>>() }
    val scrollRef = remember(current.uri) { arrayOfNulls<ScrollView>(1) }

    BackHandler(onBack = onBack)
    fun say(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }

    val text = textOf(content)
    val (typeColor, typeLabel) = typeStyle(current.extension)
    val usesTheme = content is Content.Markdown || content is Content.Plain || content is Content.Words

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        // The bar below draws under the status bar itself; Scaffold adding the inset as well left a gap that the page showed through.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = if (usesTheme) Color(ReaderTheme.bgFor(dark)) else Backdrop,
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // ---- top bar ----------------------------------------------------------------------
            Row(
                Modifier.fillMaxWidth().background(Brush.linearGradient(ThemeGradient)).statusBarsPadding().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(current.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "$typeLabel" + (if (current.size > 0) " · " + Formatter.formatShortFileSize(ctx, current.size) else "") +
                            if (current.modified > 0) " · " + DateUtils.getRelativeTimeSpanString(current.modified, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE) else "",
                        color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1,
                    )
                }
                if (onEdit != null) IconButton(onEdit) { Icon(Icons.Default.Edit, "Edit in Inkwell", tint = Color.White) }
                if (text != null) IconButton({
                    FileOps.copyText(ctx, current.name, text); say("Text copied")
                }) { Icon(Icons.Default.ContentCopy, "Copy text", tint = Color.White) }
                Box {
                    IconButton({ shareMenu = true }) { Icon(Icons.Default.Share, "Share", tint = Color.White) }
                    DropdownMenu(shareMenu, { shareMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Share file") }, leadingIcon = { Icon(Icons.Default.Share, null) },
                            onClick = { shareMenu = false; if (!FileOps.shareFile(ctx, current.uri, current.name)) say("This file couldn't be shared") },
                        )
                        if (text != null) DropdownMenuItem(
                            text = { Text("Share text") }, leadingIcon = { Icon(Icons.Default.TextSnippet, null) },
                            onClick = { shareMenu = false; FileOps.shareText(ctx, current.name, text) },
                        )
                        if (content is Content.Markdown) DropdownMenuItem(
                            text = { Text("Share as PDF") }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                            onClick = {
                                shareMenu = false
                                val md = (content as Content.Markdown).text
                                say("Making the PDF…")
                                scope.launch {
                                    val out = withContext(Dispatchers.IO) {
                                        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                                        val f = File(dir, current.name.substringBeforeLast('.') + ".pdf")
                                        val base = Uri.parse(current.uri).takeIf { it.scheme == "file" }?.path?.let { File(it).parentFile }
                                        if (runCatching { PdfExporter.export(ctx, current.name.substringBeforeLast('.').replace('_', ' '), md, base, f) }.getOrDefault(false)) f else null
                                    }
                                    if (out == null) say("Couldn't make the PDF") else FileOps.shareCacheFile(ctx, out, "application/pdf")
                                }
                            },
                        )
                    }
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                            onClick = { menu = false; renaming = true },
                        )
                        if (content is Content.Markdown) DropdownMenuItem(
                            text = { Text("Contents") }, leadingIcon = { Icon(Icons.Default.Toc, null) },
                            onClick = { menu = false; if (headings.isEmpty()) say("No headings in this document") else contents = true },
                        )
                        if (usesTheme) DropdownMenuItem(
                            text = { Text(if (dark) "Light page" else "Dark page") },
                            leadingIcon = { Icon(if (dark) Icons.Default.LightMode else Icons.Default.DarkMode, null) },
                            onClick = { menu = false; override = !dark },
                        )
                        if (usesTheme || content is Content.Web) DropdownMenuItem(
                            text = { Text("Text size: " + listOf("Small", "Normal", "Large")[level]) }, leadingIcon = { Icon(Icons.Default.FormatSize, null) },
                            onClick = { menu = false; level = ReaderTheme.cycleFontSize() },
                        )
                        DropdownMenuItem(
                            text = { Text("Open in another app") }, leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                            onClick = { menu = false; if (!FileOps.openElsewhere(ctx, current.uri, current.name)) say("No app can open this file") },
                        )
                        DropdownMenuItem(
                            text = { Text("Details") }, leadingIcon = { Icon(Icons.Default.Info, null) },
                            onClick = { menu = false; details = true },
                        )
                    }
                }
            }

            // ---- the file itself --------------------------------------------------------------
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().navigationBarsPadding()) {
                when (val c = content) {
                    Content.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = typeColor)
                    is Content.Failed -> Failure(c.reason, onEdit, { if (!FileOps.openElsewhere(ctx, current.uri, current.name)) say("No app can open this file") })
                    is Content.Markdown -> MarkdownView(current, c.text, dark, level, headings, scrollRef) { say(it) }
                    is Content.Plain -> PlainView(c.text, dark, level)
                    is Content.Words -> WordsView(c.blocks, dark, level)
                    is Content.Web -> WebPage(c.html, level)
                    Content.Pdf -> PdfView(current, ::say, onEdit, { if (!FileOps.openElsewhere(ctx, current.uri, current.name)) say("No app can open this file") })
                }
            }
        }
    }

    if (renaming) {
        val ext = current.extension
        var name by remember { mutableStateOf(current.name.removeSuffix(if (ext.isEmpty()) "" else ".$ext")) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Name") }, suffix = { if (ext.isNotEmpty()) Text(".$ext") },
                )
            },
            confirmButton = {
                TextButton({
                    val target = name.trim().let { if (ext.isEmpty()) it else it.removeSuffix(".$ext") + "." + ext }
                    renaming = false
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { FileOps.rename(ctx, current.uri, target) }
                        if (r == null) say("Couldn't rename. Android only lets Inkwell rename files it can write to; allow \"All files access\" from Device documents.")
                        else {
                            current = current.copy(uri = r.uri, name = r.name)
                            onChanged(current)
                            say("Renamed to ${r.name}")
                        }
                    }
                }, enabled = name.isNotBlank()) { Text("Rename") }
            },
            dismissButton = { TextButton({ renaming = false }) { Text("Cancel") } },
        )
    }

    if (details) AlertDialog(
        onDismissRequest = { details = false }, title = { Text("Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Name: ${current.name}")
                Text("Folder: ${current.folder.ifBlank { "—" }}")
                Text("Size: " + Formatter.formatFileSize(ctx, current.size))
                if (current.modified > 0) Text("Modified: " + DateUtils.formatDateTime(ctx, current.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR))
                text?.let { t -> Text("Words: " + t.trim().split(Regex("\\s+")).count { it.isNotBlank() }) }
            }
        },
        confirmButton = { TextButton({ details = false }) { Text("Close") } },
    )

    if (contents) AlertDialog(
        onDismissRequest = { contents = false }, title = { Text("Contents") },
        text = {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(headings.size) { i ->
                    val (lvl, label, view) = headings[i]
                    Text(
                        label,
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                            .clickable {
                                contents = false
                                scrollRef[0]?.let { sv -> sv.post { sv.smoothScrollTo(0, (offsetIn(view, sv) - 24).coerceAtLeast(0)) } }
                            }
                            .padding(start = ((lvl - 1) * 14).dp, top = 8.dp, bottom = 8.dp),
                        fontSize = if (lvl == 1) 15.sp else 14.sp, fontWeight = if (lvl <= 2) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        },
        confirmButton = { TextButton({ contents = false }) { Text("Close") } },
    )
}

private fun offsetIn(view: View, root: View): Int {
    var v = view
    var y = 0
    while (v !== root) {
        y += v.top
        v = v.parent as? View ?: break
    }
    return y
}

@Composable
private fun Failure(reason: String, onEdit: (() -> Unit)?, onOther: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(reason, fontSize = 15.sp, color = Ink)
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onEdit != null) TextButton(onEdit) { Text("Edit in Inkwell") }
            TextButton(onOther) { Text("Open in another app") }
        }
    }
}

// ---- Markdown: the MDEncyclopedia renderer, hosted in a view ---------------------------------------------

@Composable
private fun MarkdownView(
    doc: DeviceDoc, md: String, dark: Boolean, level: Int,
    headings: MutableList<Triple<Int, String, View>>, scrollRef: Array<ScrollView?>,
    toast: (String) -> Unit,
) {
    var progress by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize()) {
        LinearProgressIndicator(
            progress = { progress }, Modifier.fillMaxWidth(), color = Color(ReaderTheme.accentFor(dark)), trackColor = Color(ReaderTheme.borderFor(dark)),
        )
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            factory = { ctx ->
                ScrollView(ctx).also { sv ->
                    sv.clipToPadding = true
                    sv.clipChildren = true
                    scrollRef[0] = sv
                    sv.setOnScrollChangeListener { _, _, y, _, _ ->
                        val body = sv.getChildAt(0)
                        val total = (body?.height ?: 0) - sv.height
                        progress = if (total > 0) (y.toFloat() / total).coerceIn(0f, 1f) else 0f
                    }
                }
            },
            update = { sv ->
                val signature = "${md.hashCode()}|$dark|$level"
                if (sv.tag != signature) {
                    sv.tag = signature
                    sv.setBackgroundColor(ReaderTheme.bg)
                    val ctx = sv.context
                    val body = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(ctx.viewDp(16), ctx.viewDp(14), ctx.viewDp(16), ctx.viewDp(40))
                    }
                    headings.clear()
                    val words = md.trim().split(Regex("\\s+")).count { it.isNotBlank() }
                    body.addView(
                        Markdown.buildDocHeaderCard(
                            ctx, doc.name.substringBeforeLast('.').replace('_', ' '), "DOC",
                            doc.folder.ifBlank { doc.name }, "$words words · ${(words / 200).coerceAtLeast(1)} min read",
                        ),
                    )
                    body.addView(ctx.mkVSpace(12))
                    val inner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                    val base = Uri.parse(doc.uri).takeIf { it.scheme == "file" }?.path?.let { File(it).parentFile }
                    Markdown.render(ctx, inner, md, baseDir = base, onCopyToast = toast, onHeading = { l, t, v -> headings.add(Triple(l, t, v)) })
                    body.addView(inner)
                    sv.removeAllViews()
                    sv.addView(body)
                    sv.scrollTo(0, 0)
                }
            },
        )
    }
}

// ---- plain text and Word-style text ---------------------------------------------------------------------

@Composable
private fun PlainView(text: String, dark: Boolean, level: Int) {
    val lines = remember(text) { text.replace("\r\n", "\n").split("\n").chunked(40).map { it.joinToString("\n") } }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().background(Color(ReaderTheme.bgFor(dark))), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            items(lines) { chunk ->
                Text(chunk, color = Color(ReaderTheme.textFor(dark)), fontFamily = FontFamily.Monospace, fontSize = (12 + level * 2).sp, lineHeight = (18 + level * 3).sp)
            }
        }
    }
}

@Composable
private fun WordsView(blocks: List<Block>, dark: Boolean, level: Int) {
    val ink = Color(ReaderTheme.textFor(dark))
    val line = Color(ReaderTheme.borderFor(dark))
    val base = 14 + level * 2
    fun styled(runs: List<Run>): AnnotatedString = buildAnnotatedString {
        runs.forEach { r ->
            withStyle(
                SpanStyle(
                    fontWeight = if (r.bold) FontWeight.Bold else null, fontStyle = if (r.italic) FontStyle.Italic else null,
                    textDecoration = if (r.underline) TextDecoration.Underline else null,
                ),
            ) { append(r.text) }
        }
    }
    SelectionContainer {
        LazyColumn(
            Modifier.fillMaxSize().background(Color(ReaderTheme.bgFor(dark))),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(blocks) { b ->
                when (b) {
                    is Block.Heading -> Text(
                        styled(b.runs), color = ink, fontWeight = FontWeight.Bold,
                        fontSize = (base + (7 - b.level.coerceAtMost(5)) * 2).sp, modifier = Modifier.padding(top = 8.dp),
                    )
                    is Block.Para -> Text(styled(b.runs), color = ink, fontSize = base.sp, lineHeight = (base * 1.5f).sp)
                    is Block.Item -> Row(Modifier.padding(start = (b.level * 18).dp)) {
                        Text("•", color = ink, fontSize = base.sp, modifier = Modifier.padding(end = 8.dp))
                        Text(styled(b.runs), color = ink, fontSize = base.sp, lineHeight = (base * 1.5f).sp)
                    }
                    is Block.Table -> Column(Modifier.horizontalScroll(rememberScrollState()).border(1.dp, line)) {
                        b.rows.forEach { row ->
                            Row {
                                row.forEach { cell ->
                                    Text(cell, color = ink, fontSize = (base - 1).sp, modifier = Modifier.width(140.dp).border(0.5.dp, line).padding(6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- web pages -------------------------------------------------------------------------------------------

@Composable
private fun WebPage(html: String, level: Int) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).also { w ->
                w.setBackgroundColor(AColor.WHITE)
                // A local page is shown as a document: no scripts, and no reaching into other files.
                w.settings.javaScriptEnabled = false
                w.settings.allowFileAccess = false
                w.settings.allowContentAccess = false
                w.settings.builtInZoomControls = true
                w.settings.displayZoomControls = false
                w.settings.useWideViewPort = true
                w.settings.loadWithOverviewMode = true
            }
        },
        update = { w ->
            w.settings.textZoom = 85 + level * 15
            if (w.tag != html.hashCode()) {
                w.tag = html.hashCode()
                w.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
    )
}

// ---- PDF -------------------------------------------------------------------------------------------------

/** One open PDF; pages are drawn on demand, one at a time (PdfRenderer allows no more), and kept in a small cache. */
private class PdfDoc(val renderer: PdfRenderer, private val fd: ParcelFileDescriptor) {
    val pages = renderer.pageCount
    private val lock = Any()
    private var closed = false
    private val cache = android.util.LruCache<String, Bitmap>(10)
    val firstRatio: Float = synchronized(lock) { renderer.openPage(0).use { it.height.toFloat() / it.width } }

    fun render(index: Int, widthPx: Int): Bitmap? {
        val key = "$index@$widthPx"
        cache.get(key)?.let { return it }
        synchronized(lock) {
            if (closed) return null
            return runCatching {
                renderer.openPage(index).use { p ->
                    val h = (widthPx.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AColor.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(key, bmp)
                    bmp
                }
            }.getOrNull()
        }
    }

    fun close() = synchronized(lock) {
        if (!closed) { closed = true; runCatching { renderer.close() }; runCatching { fd.close() }; cache.evictAll() }
    }
}

private fun openPdf(ctx: android.content.Context, uri: String): PdfDoc? {
    val parsed = Uri.parse(uri)
    fun from(fd: ParcelFileDescriptor): PdfDoc? = runCatching { PdfDoc(PdfRenderer(fd), fd) }.getOrNull()
    runCatching { ctx.contentResolver.openFileDescriptor(parsed, "r") }.getOrNull()?.let { fd -> from(fd)?.let { return it } }
    // Some providers hand out a descriptor that cannot be searched; a private copy always works.
    val copy = File(ctx.cacheDir, "viewer.pdf")
    runCatching { ctx.contentResolver.openInputStream(parsed)?.use { i -> copy.outputStream().use { o -> i.copyTo(o) } } }.getOrNull() ?: return null
    return from(ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY))
}

@Composable
private fun PdfView(doc: DeviceDoc, say: (String) -> Unit, onEdit: (() -> Unit)?, onOther: () -> Unit) {
    val ctx = LocalContext.current
    val opened by produceState<Any>(Unit, doc.uri) {
        value = withContext(Dispatchers.IO) { openPdf(ctx, doc.uri) ?: "failed" }
    }
    val pdf = opened as? PdfDoc
    DisposableEffect(pdf) { onDispose { pdf?.close() } }
    when {
        opened == Unit -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        pdf == null -> Failure("This PDF can't be shown here. It may be password protected or damaged.", onEdit, onOther)
        else -> PdfPages(pdf)
    }
}

@Composable
private fun PdfPages(pdf: PdfDoc) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    var scale by remember { mutableFloatStateOf(1f) }
    var settled by remember { mutableFloatStateOf(1f) }
    var offX by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(if (Pal.dark) Color(0xFF2A2E34) else Color(0xFFD9DDE3)).clipToBounds().pointerInput(Unit) {
            // Two fingers zoom and pan the pages; one finger is left to the list so it scrolls normally.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.size > 1) {
                        val z = ev.calculateZoom()
                        val pan = ev.calculatePan()
                        val focus = ev.calculateCentroid()
                        val next = (scale * z).coerceIn(1f, 4f)
                        val widthPx = size.width.toFloat()
                        offX = (focus.x - (focus.x - offX) * (next / scale) + pan.x).coerceIn(-(widthPx * (next - 1f)), 0f)
                        scale = next
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
                settled = scale
            }
        },
    ) {
        val viewWidth = maxWidth
        val renderPx = with(density) { (viewWidth * ((settled * 2f).toInt() / 2f).coerceAtLeast(1f)).toPx() }.toInt().coerceIn(400, 2200)
        LazyColumn(
            state = listState,
            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(viewWidth * scale).graphicsLayer {
                translationX = offX
                transformOrigin = TransformOrigin(0f, 0f)
            },
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
        ) {
            items(pdf.pages) { index ->
                val bmp by produceState<Bitmap?>(null, index, renderPx) { value = withContext(Dispatchers.IO) { pdf.render(index, renderPx) } }
                val b = bmp
                Box(
                    Modifier.fillMaxWidth().aspectRatio(if (b != null) b.width.toFloat() / b.height else 1f / pdf.firstRatio).background(Cream),
                    contentAlignment = Alignment.Center,
                ) {
                    if (b != null) Image(b.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    else CircularProgressIndicator(Modifier.padding(24.dp))
                }
            }
        }
        Text(
            "${listState.firstVisibleItemIndex + 1} / ${pdf.pages}",
            Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xCC000000)).padding(horizontal = 12.dp, vertical = 5.dp),
            color = Color.White, fontSize = 12.sp,
        )
    }
}
