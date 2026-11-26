package com.willkez.inkwell.editor

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs

private const val SENTINEL = "​"

/** Zero-width padding either side of the caret: Backspace and the arrow keys have room without the field ever being emptied. */
private const val PAD_LEN = 160
private const val RIGHT_LEN = 60
private const val MAX_LEN = 1600
private val FRESH = SENTINEL.repeat(PAD_LEN + RIGHT_LEN)

/** Longest caret jump the keyboard's cursor pad may ask for in one go. */
private const val MAX_JUMP = 120

/**
 * What was just typed, so the first letter of a sentence can be capitalised. `tail` is null when the text before the
 * caret is unknown (the caret was just moved by touch); then only an empty document counts as a sentence start.
 */
private class TypedContext {
    var tail: String? = null
    private val sentenceEnd = Regex("[.!?…][\"')\\]]*\\s+\$")

    fun atSentenceStart(documentEmpty: Boolean): Boolean {
        val t = tail ?: return documentEmpty
        return t.endsWith("\n") || sentenceEnd.containsMatchIn(t)
    }

    fun typed(text: String) { tail = ((tail ?: "") + text).takeLast(8) }
    fun deleted(count: Int) { tail = tail?.dropLast(count)?.ifEmpty { null } }
}

/** Lets the editor screen raise and lower the keyboard on the hidden typing view. */
class SinkController {
    internal var view: EditText? = null

    fun show() {
        val v = view ?: return
        v.requestFocus()
        (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, 0)
    }

    fun hide() {
        val v = view ?: return
        (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }
}

/**
 * The hidden text view that owns the soft keyboard. The engine, not Android, owns the document, so every change
 * to the view is turned into engine commands by comparing it with its previous text: removed characters are
 * Backspaces, new characters are typing.
 *
 * It is a real EditText (not a Compose text field) because that is what keyboards expect. Gboard's "Text editing"
 * panel sends cursor keys, Home/End, Select all, Copy and Paste either as key events or as editor actions; a
 * Compose field ignores the editor actions, so those buttons did nothing. Here every one of them is routed to
 * the document.
 *
 * The text is deliberately NOT reset after each keystroke: resetting restarts the keyboard's input session, which
 * cancels Caps Lock and the shift state. It is only reset when the caret is moved by touch, or when the padding
 * is nearly used up.
 */
private class SinkHost(val vm: EditorViewModel, val view: SinkEditText) {
    var autoCap = true
    var onShortcut: (String) -> Unit = {}
    private val typed = TypedContext()
    private var prev = FRESH
    private var muting = false
    private var selLenBefore = 0

    init {
        view.host = this
        view.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (!muting) selLenBefore = abs(view.selectionEnd - view.selectionStart)
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) { if (!muting) changed(s.toString()) }
        })
        reset()
    }

    fun reset() {
        muting = true
        try {
            view.setText(FRESH)
            view.setSelection(PAD_LEN)
            prev = FRESH
            typed.tail = null
        } finally { muting = false }
    }

    /** While the document has a selection, the view shows a one-character selection so the keyboard enables Copy and Cut. */
    fun mirrorSelection(has: Boolean) {
        muting = true
        try {
            val c = view.selectionEnd.coerceIn(1, view.length())
            if (has) view.setSelection(c - 1, c) else view.setSelection(c)
        } finally { muting = false }
    }

    private fun changed(new: String) {
        val old = prev
        prev = new
        // Common prefix and suffix; what lies between them was deleted (old) and inserted (new).
        var p = 0
        val maxP = minOf(old.length, new.length)
        while (p < maxP && old[p] == new[p]) p++
        var q = 0
        val maxQ = minOf(old.length, new.length) - p
        while (q < maxQ && old[old.length - 1 - q] == new[new.length - 1 - q]) q++
        val deleted = old.length - p - q
        val inserted = new.substring(p, new.length - q).replace(SENTINEL, "")

        // Characters that were selected in the view stand for the document's selection: typing replaces it
        // (the engine does that), and deleting them deletes the selection.
        val removed = when {
            selLenBefore > 0 && deleted > 0 -> (deleted - selLenBefore).coerceAtLeast(0) + if (inserted.isEmpty()) 1 else 0
            else -> deleted
        }
        if (removed > 0) { vm.backspace(removed); typed.deleted(removed) }
        if (inserted.isNotEmpty()) {
            // A single lower-case letter at the start of a sentence is capitalised; words from suggestions are left alone.
            val text = if (autoCap && inserted.length == 1 && inserted[0].isLowerCase() && typed.atSentenceStart(vm.ui.value.state?.wordCount == 0uL)) inserted.uppercase() else inserted
            vm.typeText(text)
            typed.typed(text)
        }
        // Start over only when either run of padding has been used up, or the text grew large.
        val padLeft = new.takeWhile { it.toString() == SENTINEL }.length
        val padRight = new.takeLastWhile { it.toString() == SENTINEL }.length
        if (new.length > MAX_LEN || padLeft < 4 || padRight < 4) view.post { reset() }
    }

    /** The keyboard asked to move or select in the text: do it in the document, and leave the view's caret alone. */
    fun explicitSelection(start: Int, end: Int) {
        if (start == end) {
            val delta = start - view.selectionEnd
            if (delta == 0 || abs(delta) > MAX_JUMP) return
            val id = if (delta < 0) "caret.left" else "caret.right"
            repeat(abs(delta)) { vm.moveCaret(id, false) }
            if (delta < 0) typed.tail = null
        } else if (start == 0 && end >= view.length() - 1) {
            vm.run("select.all")
        }
    }

    fun menu(id: Int): Boolean {
        when (id) {
            android.R.id.selectAll -> vm.run("select.all")
            android.R.id.copy -> onShortcut("copy")
            android.R.id.cut -> onShortcut("cut")
            android.R.id.paste, android.R.id.pasteAsPlainText -> onShortcut("paste")
            android.R.id.undo -> vm.undo()
            android.R.id.redo -> vm.redo()
        }
        return true
    }

    /** Hardware-keyboard keys and the cursor keys of the keyboard's editing panel. True when the key was ours. */
    fun key(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (e.action == KeyEvent.ACTION_UP) return code in HANDLED
        if (e.action != KeyEvent.ACTION_DOWN) return false
        val shift = e.isShiftPressed
        if (e.isCtrlPressed) {
            when (code) {
                KeyEvent.KEYCODE_B -> vm.run("format.bold")
                KeyEvent.KEYCODE_I -> vm.run("format.italic")
                KeyEvent.KEYCODE_U -> vm.run("format.underline")
                KeyEvent.KEYCODE_Z -> if (shift) vm.redo() else vm.undo()
                KeyEvent.KEYCODE_Y -> vm.redo()
                KeyEvent.KEYCODE_A -> vm.run("select.all")
                KeyEvent.KEYCODE_C -> onShortcut("copy")
                KeyEvent.KEYCODE_X -> onShortcut("cut")
                KeyEvent.KEYCODE_V -> onShortcut("paste")
                KeyEvent.KEYCODE_S -> onShortcut("save")
                KeyEvent.KEYCODE_F -> onShortcut("find")
                KeyEvent.KEYCODE_DEL -> vm.run("text.deleteWordBack")
                else -> return false
            }
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { vm.run("text.newParagraph"); typed.typed("\n") }
            KeyEvent.KEYCODE_DEL -> { vm.backspace(); typed.deleted(1) }
            KeyEvent.KEYCODE_FORWARD_DEL -> vm.deleteForward()
            KeyEvent.KEYCODE_TAB -> vm.run(if (shift) "text.backTab" else "text.tab")
            KeyEvent.KEYCODE_DPAD_LEFT -> { vm.moveCaret("caret.left", shift); typed.tail = null }
            KeyEvent.KEYCODE_DPAD_RIGHT -> vm.moveCaret("caret.right", shift)
            KeyEvent.KEYCODE_DPAD_UP -> { vm.moveCaret("caret.up", shift); typed.tail = null }
            KeyEvent.KEYCODE_DPAD_DOWN -> { vm.moveCaret("caret.down", shift); typed.tail = null }
            KeyEvent.KEYCODE_MOVE_HOME -> { vm.moveCaret("caret.home", shift); typed.tail = null }
            KeyEvent.KEYCODE_MOVE_END -> vm.moveCaret("caret.end", shift)
            KeyEvent.KEYCODE_PAGE_UP -> { vm.moveCaret("caret.pageUp", shift); typed.tail = null }
            KeyEvent.KEYCODE_PAGE_DOWN -> { vm.moveCaret("caret.pageDown", shift); typed.tail = null }
            else -> return false
        }
        return true
    }

    companion object {
        private val HANDLED = setOf(
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
        )
    }
}

private class SinkEditText(ctx: Context) : EditText(ctx) {
    var host: SinkHost? = null

    override fun onTextContextMenuItem(id: Int): Boolean = host?.menu(id) ?: true

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = host?.key(event) == true || super.dispatchKeyEvent(event)

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return object : InputConnectionWrapper(base, true) {
            // Explicit cursor moves from the keyboard go to the document; typing never calls this.
            override fun setSelection(start: Int, end: Int): Boolean {
                host?.explicitSelection(start, end)
                return true
            }
        }
    }
}

@Composable
fun TypingSink(
    vm: EditorViewModel,
    controller: SinkController,
    resetTick: Int = 0,
    autoCapitalize: Boolean = true,
    hasSelection: Boolean = false,
    onShortcut: (String) -> Unit,
) {
    val host = remember { arrayOfNulls<SinkHost>(1) }
    AndroidView(
        modifier = Modifier,
        factory = { ctx ->
            SinkEditText(ctx).also { v ->
                v.layoutParams = ViewGroup.LayoutParams(1, 1)
                v.alpha = 0f
                v.background = null
                v.setPadding(0, 0, 0, 0)
                v.setTextColor(Color.TRANSPARENT)
                v.isCursorVisible = false
                v.isLongClickable = false
                v.setTextIsSelectable(false)
                // Auto-correct off (the engine does its own); suggestions stay on so the strip and swipe typing work.
                v.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                v.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
                v.customSelectionActionModeCallback = object : ActionMode.Callback {
                    override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
                    override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
                    override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
                    override fun onDestroyActionMode(mode: ActionMode?) {}
                }
                host[0] = SinkHost(vm, v)
                controller.view = v
            }
        },
        update = { _ ->
            host[0]?.let { it.autoCap = autoCapitalize; it.onShortcut = onShortcut }
        },
    )
    LaunchedEffect(resetTick) { host[0]?.reset() }
    LaunchedEffect(hasSelection) { host[0]?.mirrorSelection(hasSelection) }
}
