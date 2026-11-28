package com.willkez.inkwell.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.willkez.inkwell.editor.EditorViewModel
import com.willkez.inkwell.editor.PageCanvas
import com.willkez.inkwell.editor.TypingSink

/**
 * Word-style editor: title bar with Quick Access, tabs, a collapsible ribbon, the pages with floating
 * panels over them, a status bar and a bottom quick-action bar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(vm: EditorViewModel, actions: EditorActions) {
    val ui by vm.ui.collectAsState()
    val autoCap by vm.autoCapitalize.collectAsState()
    // On a short screen the keyboard leaves little room for the page: fold the ribbon away while it is open.
    val ribbonShown = ui.ribbonExpanded && !(WindowInsets.isImeVisible && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 720)
    val d = remember(vm, actions) { Dispatcher(vm, actions) }
    val sink = remember { com.willkez.inkwell.editor.SinkController() }
    var keyboardShown by remember { mutableStateOf(false) }
    // Bumped when the caret is moved by touch, so the keyboard's text buffer starts afresh there.
    var typingReset by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val st = ui.state

    val model = ui.ribbon
    val contextTabs = model?.contextTabs?.filter { t -> model.tabCmds(t).any { it.id in ui.enabled } }.orEmpty()
    val tab = if (ui.tab in (model?.tabs.orEmpty() + contextTabs)) ui.tab else "Home"

    // The first-time tour: runs once over the real editor, and again whenever it is asked for from the home menu.
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    val tourPrefs = remember { appCtx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var tourOn by remember { mutableStateOf(false) }
    LaunchedEffect(ui.ribbon != null) {
        if (ui.ribbon != null && !tourPrefs.getBoolean("tour_done", false)) { kotlinx.coroutines.delay(700); tourOn = true }
    }
    LaunchedEffect(ui.message) { ui.message?.let { snackbar.showSnackbar(it); vm.dismissMessage() } }
    BackHandler(enabled = ui.backstage) { vm.showBackstage(false) }
    BackHandler(enabled = ui.drawTool != null && !ui.backstage) { vm.setDrawTool(null) }

    Box(Modifier.fillMaxSize().background(RibbonBg)) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            TitleBar(ui, vm, d, actions)
            RibbonTabs(ui, tab, contextTabs, vm)
            AnimatedVisibility(ribbonShown) { RibbonBody(ui, tab, d) }
            Box(Modifier.weight(1f).fillMaxWidth().coachTarget("page")) {
                PageCanvas(
                    vm = vm, pages = ui.pages, caret = ui.caret, selection = ui.selection,
                    revision = st?.revision ?: 0uL, zoom = ui.zoom, onZoom = vm::setZoom, marks = st?.showMarks == true, obj = ui.obj, tableGeos = ui.tableGeos, ruler = ui.ruler,
                    scrollToPage = ui.scrollToPage, scrollTick = ui.scrollTick,
                    draw = ui.drawTool?.let { com.willkez.inkwell.editor.DrawSettings(it, ui.drawColor, ui.drawWidth, ui.stylusOnly) },
                    onTapped = { typingReset++; sink.show(); keyboardShown = true },
                )
                TypingSink(vm, sink, typingReset, autoCap, st?.hasSelection == true) { s ->
                    when (s) {
                        "copy" -> actions.copy(false); "cut" -> actions.copy(true); "paste" -> actions.paste()
                        "save" -> actions.save(); "find" -> vm.openPanel("find")
                    }
                }
                // Context bars: a picture/shape, text, and the table under the caret each get their own tools.
                Column(
                    Modifier.align(Alignment.TopCenter).padding(top = 8.dp, start = 8.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (ui.drawTool != null) DrawBar(ui, vm)
                    else if (ui.obj != null) ObjectBar(ui, d, vm)
                    else {
                        ProofBar(ui, vm)
                        if (st?.hasSelection == true) MiniToolbar(ui, d)
                        if (st?.inTable == true) TableBar(ui, d)
                    }
                }
                PanelHost(ui, vm, d, Modifier.fillMaxSize())
                SheetHost(ui, vm, d)
                if (vm.ai.state.collectAsState().value.phase == com.willkez.inkwell.ai.AiPhase.Writing) AiGlowEdge(Modifier.align(Alignment.BottomCenter))
                AiLiveBar(vm, Modifier.align(Alignment.BottomCenter))
                // While a header or footer is being edited, Word offers a way back to the body.
                if ("insert.closeHeader" in ui.enabled) {
                    FilledTonalButton(
                        { d.id("insert.closeHeader") }, Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = WordBlue, contentColor = androidx.compose.ui.graphics.Color.White),
                    ) { Text("Close header & footer") }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
            StatusBar(ui, vm)
            QuickBar(ui, d, vm, keyboardShown) {
                if (keyboardShown) { sink.hide(); keyboardShown = false }
                else { sink.show(); keyboardShown = true }
            }
        }

        if (ui.backstage) Backstage(ui, vm, d, actions)
        if (tourOn && !ui.backstage) {
            CoachTour(EDITOR_TOUR, edits = (st?.revision ?: 0uL).toLong()) {
                tourPrefs.edit().putBoolean("tour_done", true).apply(); tourOn = false
            }
        }
    }

    if (ui.closePrompt) {
        AlertDialog(
            onDismissRequest = vm::cancelClose,
            title = { Text("Save changes?") },
            text = { Text("\"${st?.fileName ?: "This document"}\" has changes that aren't saved.") },
            confirmButton = { TextButton({ vm.saveThenClose { actions.saveCopy("docx") } }) { Text("Save") } },
            dismissButton = {
                Row {
                    TextButton(vm::discardAndClose) { Text("Don't save") }
                    TextButton(vm::cancelClose) { Text("Cancel") }
                }
            },
        )
    }
    ui.result?.let { (title, text) -> ResultDialog(title, text, vm::dismissResult) }
}

private val EDITOR_TOUR = listOf(
    CoachStep(null, "Welcome to Inkwell", "A 30-second tour of the editor. Skip it any time; you can replay it from the menu on the home screen."),
    CoachStep("page", "Write something", "Tap the page and type a few words. The tour moves on when you do.", tryIt = true),
    CoachStep("tabs", "Tools live in tabs", "Home, Insert, Layout, References, Review and more. Tap a tab to open its tools, and the arrow at the top right folds the ribbon away."),
    CoachStep("quick", "Quick tools at your thumb", "Bold, lists, undo, pictures and tables are always one tap away down here. Swipe the bar for more."),
    CoachStep("ai", "Ask the AI assistant", "Draft, rewrite or design a whole document. It writes live on the page, and one Undo removes everything it wrote."),
    CoachStep("search", "Can't find a tool?", "Search by name. Type what you want to do, such as \"table of contents\", and jump straight to it."),
    CoachStep("panels", "Panels", "Find, outline, comments and more open as panels over your page."),
    CoachStep(null, "You're ready", "Tap the disk icon to save. For export, sharing and options, open the File tab at the top left."),
)
