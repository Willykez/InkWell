package com.willkez.inkwell.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.willkez.inkwell.InkwellApp
import com.willkez.inkwell.data.DeviceDoc
import com.willkez.inkwell.data.DeviceDocs
import com.willkez.inkwell.data.DocumentStore
import com.willkez.inkwell.data.RecentDoc
import com.willkez.inkwell.data.Recovery
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.willkez.inkwell.ui.Cmd
import com.willkez.inkwell.bridge.HeadingItem
import com.willkez.inkwell.bridge.ObjRect
import com.willkez.inkwell.bridge.SearchHit
import com.willkez.inkwell.bridge.RulerInfo
import com.willkez.inkwell.bridge.TableGeo
import com.willkez.inkwell.ui.RibbonModel
import com.willkez.inkwell.bridge.CaretRect
import com.willkez.inkwell.bridge.EditorState
import com.willkez.inkwell.bridge.MobileSession
import com.willkez.inkwell.bridge.PageInfo
import com.willkez.inkwell.bridge.SelRect
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** Everything the editor UI draws. The Rust engine owns the document; this is only a view of it. */
data class EditorUiState(
    val open: Boolean = false,
    val pages: List<PageInfo> = emptyList(),
    val state: EditorState? = null,
    val caret: CaretRect? = null,
    val selection: List<SelRect> = emptyList(),
    val tab: String = "Home",
    val ribbonExpanded: Boolean = true,
    val zoom: Float = 1f,
    val message: String? = null,
    val needsPassword: Boolean = false,
    /** Every engine command, grouped like the Word ribbon. */
    val ribbon: RibbonModel? = null,
    /** Commands (among those the ribbon is showing) that can run at the caret right now. */
    val enabled: Set<String> = emptySet(),
    /** The commands `enabled` was computed for; anything else is assumed available. */
    val watched: Set<String> = emptySet(),
    /** Names of the quick styles in the gallery. */
    val styles: List<String> = emptyList(),
    /** Table styles available for Format as Table. */
    val tableStyles: List<String> = emptyList(),
    /** Open floating panels, back to front. */
    val panels: List<String> = emptyList(),
    val backstage: Boolean = false,
    /** A command waiting for its inputs. */
    val dialogCmd: Cmd? = null,
    /** Title and text of a command result worth showing. */
    val result: Pair<String, String>? = null,
    /** Closing a document with unsaved changes asks Save / Don't save / Cancel. */
    val closePrompt: Boolean = false,
    /** The selected picture or shape, for resize handles and the picture toolbar. */
    val obj: ObjRect? = null,
    /** A misspelling or grammar issue under the caret, with suggested fixes. */
    val issue: JSONObject? = null,
    /** Grid of the table under the caret, for the column/row drag handles. */
    /** The grid of the table under the caret on every page it is drawn on (a long table runs over several). */
    val tableGeos: List<TableGeo> = emptyList(),
    /** Indents and tab stops of the caret's paragraph. */
    val ruler: RulerInfo? = null,
    val showRuler: Boolean = true,
    /** Active Draw tool: `pen`, `pencil`, `highlighter`, `eraser` or `lasso`; null = typing. */
    val drawTool: String? = null,
    val drawColor: String = "000000",
    val drawWidth: Float = 2.5f,
    /** Only a stylus draws; fingers keep scrolling. */
    val stylusOnly: Boolean = false,
    /** Ink strokes inside the current lasso. */
    val lassoCount: Int = 0,
    /** Ask the canvas to scroll to this page (Navigation › Pages); `scrollTick` makes repeats count. */
    val scrollToPage: Int? = null,
    val scrollTick: Int = 0,
) {
    fun isEnabled(id: String) = id !in watched || id in enabled
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val store = DocumentStore(app)
    val ai = com.willkez.inkwell.ai.AiAssistant(app, viewModelScope)
    private val _recents = MutableStateFlow(store.recents())
    val recents: StateFlow<List<RecentDoc>> = _recents
    private fun reloadRecents() { _recents.value = store.recents() }
    fun pinRecent(uri: String) { store.togglePin(uri); reloadRecents() }
    fun forgetRecent(uri: String) { store.forget(uri); reloadRecents() }
    fun clearRecents() { store.clear(); reloadRecents() }

    // ---- save folder ----------------------------------------------------------------------------
    private val _saveFolder = MutableStateFlow(store.saveTreeName())
    /** Readable name of the permanent save folder, or null when none is chosen. */
    val saveFolder: StateFlow<String?> = _saveFolder
    private val _askEveryTime = MutableStateFlow(store.askEveryTime)
    val askEveryTime: StateFlow<Boolean> = _askEveryTime
    private val _autoCap = MutableStateFlow(store.autoCapitalize)
    val autoCapitalize: StateFlow<Boolean> = _autoCap
    fun setAutoCapitalize(on: Boolean) { store.autoCapitalize = on; _autoCap.value = on }
    fun saveTree(): Uri? = store.saveTree()
    fun setSaveTree(uri: Uri?) { store.setSaveTree(uri); _saveFolder.value = store.saveTreeName() }
    fun setAskEveryTime(on: Boolean) { store.askEveryTime = on; _askEveryTime.value = on }

    // ---- documents found on the device ----------------------------------------------------------
    private val _device = MutableStateFlow<List<DeviceDoc>>(emptyList())
    val device: StateFlow<List<DeviceDoc>> = _device
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning
    fun scanDevice() {
        if (_scanning.value) return
        _scanning.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try { _device.value = DeviceDocs.scan(getApplication(), store.saveTree()) }
            catch (e: Exception) { say("Could not list documents: ${e.message}") }
            finally { _scanning.value = false }
        }
    }

    /** All engine calls that change state run on one thread, so typed characters keep their order. */
    private val engineThread: CoroutineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "engine") }.asCoroutineDispatcher()

    private var session: MobileSession? = null
    private var sourceUri: Uri? = null
    private var sourceName: String = "Untitled.docx"
    private var ribbon: RibbonModel? = null
    private var watched: List<String> = emptyList()
    private var autosaveJob: Job? = null
    private var closeAfterSave = false
    /** A recovered document stays "unsaved" until the user saves it, even though the engine sees it as clean. */
    private var unsavedRecovered = false

    private val _recovery = MutableStateFlow(store.recovery())
    val recovery: StateFlow<Recovery?> = _recovery

    private val _ui = MutableStateFlow(EditorUiState())
    val ui: StateFlow<EditorUiState> = _ui

    private val pageCache = object : LruCache<String, Bitmap>(6) {}

    // ---- documents ---------------------------------------------------------------------------

    fun newDocument(template: String = "blank") = launchEngine {
        InkwellApp.fontsReady?.join()
        val title = mapOf(
            "pitch" to "Startup pitch", "proposal" to "Proposal", "invoice" to "Invoice", "meeting" to "Meeting notes", "plan" to "Project plan",
            "report" to "Report", "press" to "Press release", "memo" to "Memo", "letter" to "Letter", "cover" to "Cover letter",
            "resume" to "Resume", "planner" to "Weekly planner", "sample" to "Sample",
        )[template] ?: "Untitled"
        install(if (template == "blank") MobileSession.newBlank() else MobileSession.fromTemplate(template), null, "$title.docx")
    }

    private var pendingOpen: Pair<Uri, ByteArray>? = null
    val pendingPasswordUri: Uri? get() = pendingOpen?.first

    fun openDocument(uri: Uri, password: String? = null) = launchEngine {
        try {
            InkwellApp.fontsReady?.join()
            val name = store.displayName(uri)
            val bytes = pendingOpen?.takeIf { it.first == uri }?.second ?: store.read(uri)
            val s = MobileSession.open(name, bytes, password)
            pendingOpen = null
            store.remember(uri, name, "Opened"); reloadRecents()
            install(s, uri, name)
        } catch (e: com.willkez.inkwell.bridge.BridgeException.PasswordRequired) {
            pendingOpen = uri to store.read(uri)
            _ui.update { it.copy(needsPassword = true) }
        } catch (e: Exception) {
            say("Could not open: ${e.message}")
        }
    }

    /** Close button / back: ask first when there is anything unsaved. */
    fun requestClose() {
        val dirty = _ui.value.state?.dirty == true || unsavedRecovered
        if (dirty) _ui.update { it.copy(closePrompt = true) } else closeDocument(save = false)
    }

    fun cancelClose() { closeAfterSave = false; _ui.update { it.copy(closePrompt = false) } }

    fun discardAndClose() = closeDocument(save = false)

    /** Save, then close. A document without a file asks for a location first (`pickLocation`). */
    fun saveThenClose(pickLocation: () -> Unit) {
        _ui.update { it.copy(closePrompt = false) }
        if (sourceUri != null) {
            launchEngine {
                val s = session ?: return@launchEngine
                val uri = sourceUri ?: return@launchEngine
                store.write(uri, s.save(sourceName))
                withContext(Dispatchers.Main) { closeDocument(save = false) }
            }
        } else { closeAfterSave = true; pickLocation() }
    }

    fun closeDocument(save: Boolean = true) {
        if (save) saveIfDirty()
        autosaveJob?.cancel(); store.clearRecovery(); _recovery.value = null
        unsavedRecovered = false; closeAfterSave = false
        session = null; sourceUri = null; pageCache.evictAll()
        _ui.value = EditorUiState()
    }

    // ---- autosave / recovery ------------------------------------------------------------------

    /** Debounced: a few seconds after the last edit the document is copied to private storage. */
    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch(engineThread) { delay(2500); autosaveNow() }
    }

    /** `export` leaves the document's saved/clean state alone, so this never hides a pending change. */
    fun autosaveNow() {
        val s = session ?: return
        if (_ui.value.state?.dirty != true && !unsavedRecovered) return
        runCatching {
            store.writeRecovery(s.export(sourceName.substringBeforeLast('.', sourceName) + ".docx"), sourceName, sourceUri?.toString())
            _recovery.value = store.recovery()
        }
    }

    fun recoverDocument() = launchEngine {
        val r = store.recovery() ?: return@launchEngine
        val bytes = store.recoveryBytes() ?: return@launchEngine
        InkwellApp.fontsReady?.join()
        val s = MobileSession.open(r.name.substringBeforeLast('.', r.name) + ".docx", bytes, null)
        withContext(Dispatchers.Main) {
            install(s, r.sourceUri?.let(Uri::parse), r.name)
            unsavedRecovered = true
            say("Recovered your unsaved work")
        }
    }

    fun discardRecovery() { store.clearRecovery(); _recovery.value = null }

    private fun install(s: MobileSession, uri: Uri?, name: String) {
        session = s; sourceUri = uri; sourceName = name; pageCache.evictAll(); unsavedRecovered = false; closeAfterSave = false
        _ui.update { EditorUiState(open = true, tab = it.tab, ribbonExpanded = it.ribbonExpanded, showRuler = it.showRuler, zoom = 1f) }
        if (ribbon == null) ribbon = runCatching { RibbonModel.parse(s.commandsJson(), runCatching { s.ribbonCatalog() }.getOrDefault(emptyList())) }.getOrNull()
        watched = ribbon?.watchedIds(_ui.value.tab).orEmpty()
        refresh()
        loadStyles()
        launchEngine { saveThumbnail() }
    }

    /** Save in place when the file came from a writable URI; otherwise the UI asks for a location. */
    fun save(onNeedsLocation: () -> Unit) {
        val uri = sourceUri ?: return onNeedsLocation()
        launchEngine {
            try {
                store.write(uri, session!!.save(sourceName)); refresh()
                markSaved()
                store.remember(uri, sourceName, "Saved"); reloadRecents()
                say("Saved")
            } catch (e: Exception) {
                // The original could not be rewritten in place (a read-only or provider-owned file): keep the work in the save folder.
                val tree = store.saveTree()
                if (tree != null) {
                    val ext = sourceName.substringAfterLast('.', "docx").lowercase().let { if (it in setOf("docx", "odt")) it else "docx" }
                    saveToFolder(tree, ext, copyOnly = false)
                    say("Could not write the original file; saved a copy in your save folder")
                } else say("Save failed: ${e.message}")
            }
        }
    }

    /** New file in the permanent folder: `name.ext`, or `name(1).ext` when that exists. */
    fun saveToFolder(tree: Uri, format: String, copyOnly: Boolean) = launchEngine {
        val wanted = suggestedName(format)
        val uri = try { store.createUnique(tree, wanted, DocumentStore.mimeFor(format)) }
        catch (e: Exception) { say("Cannot write to the save folder: ${e.message}"); return@launchEngine }
        saveAs(uri, format, copyOnly)
    }

    /** Called when the activity stops, so leaving the app never loses typing. */
    fun saveIfDirty() {
        val s = session ?: return
        val uri = sourceUri ?: return
        runCatching { if (s.state().dirty) { store.write(uri, s.save(sourceName)); saveThumbnail() } }
    }

    fun saveAs(uri: Uri, asFormat: String? = null, copyOnly: Boolean = false) = launchEngine {
        try {
            val name = store.displayName(uri).let { n -> if (asFormat != null && !n.endsWith(".$asFormat", true)) "$n.$asFormat" else n }
            val s = session ?: return@launchEngine
            val bytes = if (copyOnly) s.export(name) else s.save(name)
            store.write(uri, bytes)
            if (!copyOnly) { sourceUri = uri.also { sourceName = name }; markSaved() }
            store.remember(uri, name, if (copyOnly) "Exported" else "Saved"); reloadRecents()
            refresh(); say(if (copyOnly) "Exported $name" else "Saved $name")
        } catch (e: Exception) { say("Save failed: ${e.message}") }
    }

    /** A small picture of page 1 for the home screen's recent list. */
    private fun saveThumbnail() {
        val s = session ?: return
        val key = sourceUri?.toString() ?: return
        runCatching {
            val img = s.renderPage(0u, 0.3f)
            val bmp = Bitmap.createBitmap(img.width.toInt(), img.height.toInt(), Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(img.rgba))
            store.writeThumbnail(key, bmp)
        }
    }

    fun thumbnail(uri: String): Bitmap? = store.thumbnail(uri)

    private fun markSaved() {
        saveThumbnail()
        unsavedRecovered = false; store.clearRecovery(); _recovery.value = null
        if (closeAfterSave) { closeAfterSave = false; viewModelScope.launch(Dispatchers.Main) { closeDocument(save = false) } }
    }

    fun suggestedName(ext: String) = sourceName.substringBeforeLast('.') + "." + ext

    /** Tapping the title: a new name for this document, keeping its extension. The file on storage is renamed too when Android allows it. */
    fun renameDocument(base: String) = launchEngine {
        val ext = sourceName.substringAfterLast('.', "")
        val clean = base.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").removeSuffix(".$ext")
        if (clean.isBlank()) { say("A name can't be empty"); return@launchEngine }
        val newName = if (ext.isEmpty()) clean else "$clean.$ext"
        if (newName == sourceName) return@launchEngine
        val s = session ?: return@launchEngine
        val old = sourceUri
        var onDisk = false
        if (old != null) {
            val moved = runCatching { com.willkez.inkwell.viewer.FileOps.rename(getApplication(), old.toString(), newName) }.getOrNull()
            if (moved != null) {
                val nu = Uri.parse(moved.uri)
                store.forget(old.toString())
                sourceUri = nu
                store.remember(nu, moved.name, "Renamed"); reloadRecents()
                onDisk = true
            }
        }
        sourceName = newName
        s.setFileName(newName)
        refresh()
        say(if (old == null || onDisk) "Renamed to $newName" else "Renamed to $newName. The file on storage keeps its old name until you use Save as")
    }

    // ---- commands ----------------------------------------------------------------------------

    /** Run an engine command; a disabled command or bad parameter becomes a short message, never a crash. */
    fun run(command: String, params: Map<String, Any?> = emptyMap(), then: ((String) -> Unit)? = null) =
        runJson(command, if (params.isEmpty()) "" else JSONObject(params).toString(), then = then)

    fun runJson(command: String, json: String, refreshAfter: Boolean = true, then: ((String) -> Unit)? = null) = launchEngine {
        val s = session ?: return@launchEngine
        try {
            val out = s.execute(command, json)
            if (refreshAfter) refresh()
            if (command.startsWith("styles.")) loadStyles()
            then?.let { withContext(Dispatchers.Main) { it(out) } }
        } catch (e: Exception) { refresh(); say(e.message ?: "Command failed") }
    }

    /** Read-only call for a panel: no refresh, result delivered on the main thread. */
    fun query(command: String, json: String = "", onResult: (String) -> Unit) = runJson(command, json, refreshAfter = false, then = onResult)

    fun clipboardText(onResult: (String) -> Unit) = launchEngine {
        val t = session?.clipboardText().orEmpty()
        withContext(Dispatchers.Main) { onResult(t) }
    }

    /** A ribbon command: ask for its inputs first when it has required ones. */
    fun exec(cmd: Cmd) {
        if (cmd.needsInput) { _ui.update { it.copy(dialogCmd = cmd, panels = it.panels.filter { p -> p != "form" } + "form") }; return }
        runJson(cmd.id, "") { out -> showResult(cmd, out) }
    }

    fun submit(cmd: Cmd, json: String) {
        dismissDialog()
        runJson(cmd.id, json) { out -> showResult(cmd, out) }
    }

    /**
     * Most commands answer with plain bookkeeping ({"done":true}, a caret position, a switch's new value). That is never
     * shown: the page itself already changed. Only the two that report something worth reading get a dialog, in words.
     */
    private fun showResult(cmd: Cmd, out: String) {
        val o = runCatching { JSONObject(out) }.getOrNull() ?: return
        val text = when (cmd.id) {
            "review.wordCount" -> listOf(
                "Words" to o.optInt("words"), "Characters" to o.optInt("characters"), "Characters with spaces" to o.optInt("charactersWithSpaces"),
                "Paragraphs" to o.optInt("paragraphs"), "Lines" to o.optInt("lines"), "Pages" to o.optInt("pages"),
            ).joinToString("\n") { (k, v) -> "$k: $v" }
            "file.accessibility" -> {
                val issues = o.optJSONArray("issues")
                if (issues == null || issues.length() == 0) "No problems found."
                else (0 until issues.length()).joinToString("\n\n") { i ->
                    val x = issues.getJSONObject(i)
                    "• ${x.optString("issue")}" + x.optString("fix").takeIf { it.isNotBlank() }?.let { "\n  Fix: $it" }.orEmpty()
                }
            }
            else -> return
        }
        _ui.update { it.copy(result = cmd.label to text) }
    }

    private fun loadStyles() = launchEngine {
        val out = runCatching { session?.execute("styles.list", "") }.getOrNull() ?: return@launchEngine
        runCatching {
            val a = JSONArray(out)
            val all = (0 until a.length()).map { a.getJSONObject(it) }
            val quick = all.filter { it.optBoolean("quick") }.map { it.getString("name") }
            val tables = all.filter { it.optString("kind").equals("table", ignoreCase = true) && !it.optBoolean("hidden") }.map { it.getString("name") }
            _ui.update { it.copy(styles = quick, tableStyles = tables) }
        }
    }

    // ---- typing and deleting ---------------------------------------------------------------------
    // Keystrokes (and a held Backspace) can arrive faster than the engine lays pages out. They are queued,
    // and everything waiting is applied in one go with a single refresh, so the caret keeps up with the keyboard.
    // Any other command bumps `commandEpoch`; edits made before it still run before it, and edits made after it run after.

    private sealed interface Edit {
        class Insert(val text: String) : Edit
        data object Back : Edit
        data object Forward : Edit
        /** A caret move; a run of identical moves (a held arrow key) is done together and drawn once. */
        class Move(val id: String, val extend: Boolean) : Edit
    }
    private class Queued(val edit: Edit, val epoch: Int)
    private val pendingEdits = java.util.concurrent.ConcurrentLinkedQueue<Queued>()
    private val draining = java.util.concurrent.atomic.AtomicBoolean(false)
    private val commandEpoch = java.util.concurrent.atomic.AtomicInteger(0)

    private fun enqueue(e: Edit) {
        pendingEdits.add(Queued(e, commandEpoch.get()))
        drainEdits()
    }

    private fun drainEdits() {
        if (!draining.compareAndSet(false, true)) return // a drain is already scheduled; it will see this edit
        launchEngine(bumpEpoch = false) {
            try {
                val s = session
                val epoch = pendingEdits.peek()?.epoch
                if (s == null || epoch == null) { pendingEdits.clear(); return@launchEngine }
                val batch = ArrayList<Edit>()
                while (pendingEdits.peek()?.epoch == epoch) batch.add(pendingEdits.poll()!!.edit)
                var i = 0
                try {
                    while (i < batch.size) {
                        when (val e = batch[i]) {
                            is Edit.Insert -> {
                                val sb = StringBuilder()
                                while (i < batch.size && batch[i] is Edit.Insert) { sb.append((batch[i] as Edit.Insert).text); i++ }
                                insertRaw(s, sb.toString())
                            }
                            Edit.Back -> { var n = 0; while (i < batch.size && batch[i] === Edit.Back) { n++; i++ }; repeat(n) { s.execute("text.backspace", "") } }
                            Edit.Forward -> { var n = 0; while (i < batch.size && batch[i] === Edit.Forward) { n++; i++ }; repeat(n) { s.execute("text.delete", "") } }
                            is Edit.Move -> {
                                var n = 0
                                while (i < batch.size) { val m = batch[i]; if (m is Edit.Move && m.id == e.id && m.extend == e.extend) { n++; i++ } else break }
                                val json = if (e.extend) "{\"extend\":true}" else ""
                                repeat(n) { s.execute(e.id, json) }
                            }
                        }
                    }
                } catch (e: Exception) { say(e.message ?: "Edit failed") }
                refresh()
            } finally {
                draining.set(false)
            }
            // Edits that arrived after the last look at the queue (or after another command) get their own pass.
            if (pendingEdits.isNotEmpty()) drainEdits()
        }
    }

    /** Line breaks are real paragraph breaks (Enter); the rest is plain typing. */
    private fun insertRaw(s: MobileSession, text: String) {
        text.split('\n').forEachIndexed { i, part ->
            if (i > 0) s.execute("text.newParagraph", "")
            if (part.isNotEmpty()) s.execute("text.insert", JSONObject(mapOf("text" to part)).toString())
        }
    }

    fun typeText(text: String) {
        if (_ui.value.issue != null) dismissIssue()
        enqueue(Edit.Insert(text))
    }

    fun backspace(count: Int = 1) = repeat(count) { enqueue(Edit.Back) }
    fun deleteForward(count: Int = 1) = repeat(count) { enqueue(Edit.Forward) }
    fun moveCaret(id: String, extend: Boolean = false) = enqueue(Edit.Move(id, extend))
    // ---- AI assistant: it reads the selection and text, and writes only through one grouped (single-Undo) command ----

    private fun withAiContext(block: (com.willkez.inkwell.ai.AiContext) -> Unit) = launchEngine(bumpEpoch = false) {
        val s = session ?: return@launchEngine
        val ctx = com.willkez.inkwell.ai.AiContext(s.selectedText(), s.documentText(), com.willkez.inkwell.ai.AiTools.catalog(s.commandsJson()))
        withContext(Dispatchers.Main) { block(ctx) }
    }

    /** Live writing: the assistant's commands run on the engine thread, and the whole generation is one Undo step. */
    private fun liveSink(ctx: com.willkez.inkwell.ai.AiContext) = object : com.willkez.inkwell.ai.LiveSink {
        private var mark = 0UL
        private var deleteFirst = false
        private var breakFirst = false

        override suspend fun begin(replaceSelection: Boolean, newParagraph: Boolean) = withContext(engineThread) {
            commandEpoch.incrementAndGet()
            val s = session
            mark = s?.undoMark() ?: 0UL
            deleteFirst = replaceSelection
            // Writing where there is already text: start a paragraph of its own rather than glueing onto it.
            breakFirst = newParagraph && !replaceSelection && s != null && !s.caretParagraphEmpty()
        }

        override suspend fun apply(commands: List<org.json.JSONObject>): String? = withContext(engineThread) {
            val s = session ?: return@withContext "No document is open."
            var list = commands
            if (breakFirst) {
                breakFirst = false
                list = listOf(org.json.JSONObject().put("cmd", "text.newParagraph").put("params", org.json.JSONObject())) + list
            }
            if (deleteFirst) {
                deleteFirst = false
                list = listOf(org.json.JSONObject().put("cmd", "text.delete").put("params", org.json.JSONObject())) + list
            }
            val notes = LinkedHashSet<String>()
            try {
                s.runGroup(org.json.JSONArray(list).toString())
            } catch (e: Exception) {
                // One command the engine refused (an unknown style, say) must not lose the text: run the rest one by one.
                list.forEach { c ->
                    try { s.execute(c.getString("cmd"), c.optJSONObject("params")?.toString().orEmpty()) }
                    catch (x: Exception) { if (notes.size < 3) notes.add("${c.getString("cmd")}: ${x.message}") }
                }
            }
            refresh()
            notes.takeIf { it.isNotEmpty() }?.joinToString("; ")
        }

        override suspend fun end() = withContext(engineThread) {
            session?.mergeUndoSince(mark)
            refresh()
        }
    }

    /** The last live request, kept so Redo can run it again. */
    private var lastAi: ((com.willkez.inkwell.ai.AiContext) -> Unit)? = null

    private fun aiTracked(request: (com.willkez.inkwell.ai.AiContext) -> Unit) {
        lastAi = request
        withAiContext(request)
    }

    fun aiText(task: com.willkez.inkwell.ai.TextTask) = aiTracked { ctx ->
        if (task.needsSelection && ctx.selection.isEmpty()) say("Select some text first.") else ai.runTask(task, ctx, liveSink(ctx))
    }

    /** A free request, written straight onto the page. */
    fun aiAsk(instruction: String) = aiTracked { ctx -> ai.runAsk(instruction, ctx, liveSink(ctx)) }

    /** Whether there is a request to run again. */
    val canAiRedo: Boolean get() = lastAi != null

    /** Take back what the assistant wrote (when it wrote anything) and run the same request again, as a fresh try. */
    fun aiRedo() {
        val again = lastAi ?: return
        val undoFirst = ai.state.value.written > 0
        ai.reset()
        launchEngine {
            val s = session ?: return@launchEngine
            if (undoFirst) s.undo()
            val ctx = com.willkez.inkwell.ai.AiContext(s.selectedText(), s.documentText(), com.willkez.inkwell.ai.AiTools.catalog(s.commandsJson()))
            refresh()
            withContext(Dispatchers.Main) { again(ctx) }
        }
    }

    fun aiContinue() = withAiContext { ctx -> ai.continueLive(ctx, liveSink(ctx)) }

    /** Undo everything the assistant just wrote, in one step. */
    fun aiUndoWrite() { ai.reset(); undo() }

    /** The review flow: a list of proposed changes. */
    fun aiReview(instruction: String) = withAiContext { ctx -> ai.runStructured(instruction, ctx) }

    /** Fix grammar with nothing selected: the whole document, as small find-and-replace changes that keep tables and formatting. */
    fun aiFixDocument() = withAiContext { ctx ->
        ai.runStructured("Fix spelling, grammar and punctuation across the whole document using replace operations only. Do not change wording or style.", ctx)
    }

    /** Apply operations as one Undo step. [onDone] gets an error message, or null on success. */
    fun aiApply(commandsJson: String, onDone: (String?) -> Unit) = launchEngine {
        val s = session ?: return@launchEngine
        try {
            s.runGroup(commandsJson)
            refresh()
            withContext(Dispatchers.Main) { onDone(null) }
        } catch (e: Exception) {
            refresh()
            withContext(Dispatchers.Main) { onDone(e.message ?: "The change could not be applied.") }
        }
    }

    fun undo() = launchEngine { session?.undo(); refresh() }
    fun redo() = launchEngine { session?.redo(); refresh() }

    fun copy(cut: Boolean, toClipboard: (String) -> Unit) =
        run(if (cut) "edit.cut" else "edit.copy") { _ -> launchEngine { session?.clipboardText()?.let { t -> withContext(Dispatchers.Main) { toClipboard(t) } } } }

    fun paste(systemText: String) = launchEngine {
        try { session?.paste(systemText); refresh() } catch (e: Exception) { say(e.message ?: "Paste failed") }
    }

    fun insertPicture(bytes: ByteArray) = launchEngine {
        try {
            // 4.5 inches wide is a comfortable default on A4/Letter with normal margins.
            session?.insertPicture(bytes, 324f, null); refresh()
        } catch (e: Exception) { say("Could not insert picture: ${e.message}") }
    }

    // ---- pointer input (page points) ---------------------------------------------------------

    /** Commit a drag on the selection handles: size always, position too for floating objects. */
    fun resizeObject(page: Int, x: Float, y: Float, w: Float, h: Float, move: Boolean) =
        run("arrange.bounds", buildMap<String, Any> { put("width", w); put("height", h); if (move) { put("x", x); put("y", y); put("page", page) } })

    /** Ruler drags: any of the three indents (points), or a tab stop moved / added / cleared. */
    fun setIndents(left: Float?, right: Float?, first: Float?) =
        run("para.indents", buildMap<String, Any> { left?.let { put("left", it) }; right?.let { put("right", it) }; first?.let { put("firstLine", it) } })

    fun setTabStop(clear: Float?, pos: Float?, kind: String) = run("para.tabs", buildMap<String, Any> {
        clear?.let { put("clear", listOf(it)) }
        pos?.let { put("set", listOf(mapOf("pos" to it, "align" to kind))) }
    })

    /** One finished drag of a table border (page points): a column or row border, or the corner handle. */
    fun dragTableBorder(page: Int, x: Float, y: Float, toX: Float, toY: Float) =
        run("table.resizeDrag", mapOf("page" to page, "x" to x, "y" to y, "toX" to toX, "toY" to toY))

    /** Select a column, a row or the whole table by tapping its strip or handle (engine: `table.selectAt`). */
    fun selectTableAt(page: Int, x: Float, y: Float) = run("table.selectAt", mapOf("page" to page, "x" to x, "y" to y))

    fun tap(page: Int, x: Float, y: Float) = launchEngine {
        val s = session ?: return@launchEngine
        s.tap(page.toUInt(), x, y, false)
        refresh()
        // Tapping a squiggled word offers its fixes; pictures and plain text don't.
        val issue = if (s.selectedObject() == null) runCatching { JSONObject(s.execute("review.suggestions", "")) }.getOrNull() else null
        if (issue != null) { runCatching { s.execute("select.word", "") }; refresh() }
        _ui.update { it.copy(issue = issue) }
    }

    fun dismissIssue() = _ui.update { it.copy(issue = null) }

    /** Replace the selected issue with a suggestion, or ignore / learn the word. */
    fun fixIssue(command: String, params: Map<String, Any?> = emptyMap()) {
        dismissIssue()
        run(command, params)
    }

    fun selectWord(page: Int, x: Float, y: Float) = launchEngine { session?.selectWordAt(page.toUInt(), x, y); refresh() }
    fun selectParagraph(page: Int, x: Float, y: Float) = launchEngine { session?.selectParagraphAt(page.toUInt(), x, y); refresh() }
    fun selectBetween(ap: Int, ax: Float, ay: Float, bp: Int, bx: Float, by: Float) = launchEngine {
        runCatching { session?.selectBetween(ap.toUInt(), ax, ay, bp.toUInt(), bx, by) }
        refresh()
    }

    // ---- UI state ----------------------------------------------------------------------------

    /** Tapping the open tab again collapses the ribbon, as in Word. */
    fun setTab(t: String) {
        _ui.update { it.copy(tab = t, ribbonExpanded = if (it.tab == t) !it.ribbonExpanded else true) }
        watched = ribbon?.watchedIds(t).orEmpty()
        launchEngine { refresh() }
    }
    fun toggleRuler() { _ui.update { it.copy(showRuler = !it.showRuler) }; launchEngine { refresh() } }
    fun setDrawTool(t: String?) {
        _ui.update { it.copy(drawTool = t, lassoCount = 0) }
        if (t != "lasso") tryRun("draw.lasso", mapOf("clear" to true))
    }
    fun setDrawColor(hex: String) = _ui.update { it.copy(drawColor = hex) }
    fun setDrawWidth(w: Float) = _ui.update { it.copy(drawWidth = w) }
    fun toggleStylusOnly() = _ui.update { it.copy(stylusOnly = !it.stylusOnly) }

    /** A command whose failure doesn't matter to the user (erasing where there is no ink). */
    fun tryRun(command: String, params: Map<String, Any?>) = launchEngine {
        runCatching { session?.execute(command, JSONObject(params).toString()); refresh() }
    }

    /** One finished ink stroke, in page points. */
    fun drawStroke(page: Int, points: List<Pair<Float, Float>>, tool: String, colorHex: String, widthPt: Float) =
        run("draw.stroke", mapOf("page" to page, "points" to points.map { listOf(it.first, it.second) }, "tool" to tool, "color" to colorHex, "width" to widthPt))

    fun eraseInk(page: Int, x: Float, y: Float) = tryRun("draw.erase", mapOf("page" to page, "x" to x, "y" to y))

    fun lassoInk(page: Int, points: List<Pair<Float, Float>>) =
        runJson("draw.lasso", JSONObject(mapOf("page" to page, "points" to points.map { listOf(it.first, it.second) })).toString()) { out ->
            val n = runCatching { JSONObject(out).optJSONArray("selected")?.length() ?: JSONObject(out).optInt("count") }.getOrDefault(0)
            _ui.update { it.copy(lassoCount = n) }
        }

    fun lassoDelete() { run("draw.lassoDelete"); _ui.update { it.copy(lassoCount = 0) } }
    fun lassoClear() { tryRun("draw.lasso", mapOf("clear" to true)); _ui.update { it.copy(lassoCount = 0) } }

    // ---- Navigation pane data -------------------------------------------------------------------

    fun loadHeadings(onResult: (List<HeadingItem>) -> Unit) = launchEngine {
        val h = runCatching { session?.headings() }.getOrNull().orEmpty()
        withContext(Dispatchers.Main) { onResult(h) }
    }

    fun searchText(query: String, matchCase: Boolean, wholeWord: Boolean, onResult: (List<SearchHit>) -> Unit) = launchEngine {
        val hits = runCatching { session?.searchText(query, matchCase, wholeWord, 300u) }.getOrNull().orEmpty()
        withContext(Dispatchers.Main) { onResult(hits) }
    }

    /** Select from `start` to `end` (both `Pos` JSON); the page scrolls to the caret by itself. */
    fun jumpTo(start: String, end: String = start) =
        runJson("select.range", JSONObject().put("anchor", JSONObject(start)).put("focus", JSONObject(end)).toString())

    fun goToPage(i: Int) = _ui.update { it.copy(scrollToPage = i, scrollTick = it.scrollTick + 1) }

    fun toggleRibbon() = _ui.update { it.copy(ribbonExpanded = !it.ribbonExpanded) }
    fun setZoom(z: Float) = _ui.update { it.copy(zoom = z.coerceIn(0.5f, 4f)) }
    fun openPanel(id: String) = _ui.update { it.copy(panels = it.panels.filter { p -> p != id } + id) }
    fun closePanel(id: String) = _ui.update { it.copy(panels = it.panels.filter { p -> p != id }, dialogCmd = if (id == "form") null else it.dialogCmd) }
    fun togglePanel(id: String) = if (id in _ui.value.panels) closePanel(id) else openPanel(id)
    fun showBackstage(show: Boolean) = _ui.update { it.copy(backstage = show) }
    fun dismissDialog() = _ui.update { it.copy(dialogCmd = null, panels = it.panels.filter { p -> p != "form" }) }
    fun dismissResult() = _ui.update { it.copy(result = null) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }
    fun dismissPassword() = _ui.update { it.copy(needsPassword = false) }
    fun say(msg: String) = _ui.update { it.copy(message = msg) }

    // ---- rendering ---------------------------------------------------------------------------

    /** Rasterise a page off the UI thread; results are cached per (revision, page, scale). */
    suspend fun render(page: Int, scale: Float): Bitmap? = withContext(Dispatchers.Default) {
        val s = session ?: return@withContext null
        val rev = _ui.value.state?.revision ?: 0uL
        val key = "$rev:${_ui.value.state?.showMarks}:$page:${(scale * 100).toInt()}"
        pageCache.get(key)?.let { return@withContext it }
        runCatching {
            val img = s.renderPage(page.toUInt(), scale)
            val bmp = Bitmap.createBitmap(img.width.toInt(), img.height.toInt(), Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(img.rgba))
            pageCache.put(key, bmp); bmp
        }.getOrNull()
    }

    // ---- internals ---------------------------------------------------------------------------

    /** Every engine call goes through here: a failure becomes a message, never a crash. */
    private fun launchEngine(bumpEpoch: Boolean = true, block: suspend () -> Unit) {
        if (bumpEpoch) commandEpoch.incrementAndGet()
        viewModelScope.launch(engineThread) {
            try {
                block()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Throwable) {
                runCatching { refresh() }
                say(e.message ?: "Something went wrong")
            }
        }
    }

    private fun refresh() {
        val s = session ?: return
        val st = s.state()
        if (st.dirty) scheduleAutosave()
        val en = if (watched.isEmpty()) emptySet() else s.enabledAmong(watched).toSet()
        // Read everything first, then reuse the old object wherever nothing changed: the screen only redraws what really did,
        // which keeps typing and selecting smooth on long documents.
        val pages = s.pages(); val caret = s.caret(); val selection = s.selectionRects(); val obj = s.selectedObject()
        val geos = if (st.inTable) s.tableGeometry() else emptyList()
        _ui.update {
            it.copy(
                pages = if (pages == it.pages) it.pages else pages, state = st,
                caret = if (caret == it.caret) it.caret else caret,
                selection = if (selection == it.selection) it.selection else selection,
                obj = if (obj == it.obj) it.obj else obj,
                tableGeos = if (geos == it.tableGeos) it.tableGeos else geos,
                ruler = if (it.showRuler) s.rulerInfo() else null, ribbon = ribbon,
                enabled = if (en == it.enabled) it.enabled else en, watched = watched.toSet(),
            )
        }
    }
}
