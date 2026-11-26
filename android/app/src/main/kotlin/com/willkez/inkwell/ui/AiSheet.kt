package com.willkez.inkwell.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.inkwell.ai.AiAssistant
import kotlinx.coroutines.launch
import com.willkez.inkwell.ai.AiConfig
import com.willkez.inkwell.ai.Providers
import com.willkez.inkwell.ai.AiPhase
import com.willkez.inkwell.ai.AiPlans
import com.willkez.inkwell.ai.AiState
import com.willkez.inkwell.ai.TextTask
import com.willkez.inkwell.editor.EditorViewModel

/** Home › AI Assistant: write onto the page, rewrite, fix, tables, charts, diagrams and page design. Everything is one Undo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSheet(vm: EditorViewModel, onDismiss: () -> Unit) {
    val ai = vm.ai
    val st by ai.state.collectAsState()
    val cfg by ai.config.collectAsState()
    val recent by ai.recent.collectAsState()
    var setup by remember { mutableStateOf(!cfg.ready) }
    var prompt by remember { mutableStateOf("") }
    var applyError by remember { mutableStateOf<String?>(null) }

    // Closing the sheet while a list of changes is being prepared ends that request, as Stop does.
    DisposableEffect(Unit) { onDispose { if (ai.state.value.phase == AiPhase.Running) ai.stop() } }

    // Live writing happens on the page itself, so the sheet gets out of the way as soon as it starts.
    fun write(start: () -> Unit) { applyError = null; start(); onDismiss() }

    AppSheet(onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { SheetTitle("AI Assistant", "Home › AI") }
            IconButton({ setup = !setup }) { Icon(Icons.Default.Settings, "AI settings", tint = SheetMuted) }
        }

        when {
            setup -> SetupPane(ai, onDone = { setup = false })
            st.phase == AiPhase.Running -> RunningPane(st.title, st.streamed, onStop = ai::stop)
            st.phase == AiPhase.Review -> ReviewPane(vm, st, applyError, onApplyError = { applyError = it }, onDone = { ai.reset(); onDismiss() })
            st.phase == AiPhase.Writing -> RunningPane(st.title, "${st.written} characters written to the page", onStop = ai::stop)
            st.phase == AiPhase.Written -> WrittenPane(vm, st, onDone = { ai.reset(); onDismiss() })
            else -> MainPane(vm, cfg, st, recent, prompt, { prompt = it }, onSettings = { setup = true }, onWrite = ::write, onReview = { applyError = null })
        }
        DoneButton("Close", onDismiss)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainPane(
    vm: EditorViewModel, cfg: AiConfig, st: AiState, recent: List<String>,
    prompt: String, onPrompt: (String) -> Unit, onSettings: () -> Unit,
    onWrite: (() -> Unit) -> Unit, onReview: () -> Unit,
) {
    val ai = vm.ai
    // Who is answering, and a quick way to switch between the providers that are already set up.
    val ready = remember(cfg) { Providers.all.filter { ai.configOf(it.id).ready } }
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onSettings), shape = RoundedCornerShape(12.dp), color = Surf, border = BorderStroke(1.dp, SheetMuted.copy(alpha = 0.25f)),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = WordBlue)
            Text("${cfg.provider.label} · ${cfg.model}", Modifier.padding(start = 8.dp).weight(1f), fontSize = 13.sp, color = SheetInk, maxLines = 1)
            Text("Change", fontSize = 12.sp, color = WordBlue)
        }
    }
    if (ready.size > 1) {
        PillRow { ready.forEach { p -> Pill(p.label.substringBefore(" ("), p.id == cfg.provider.id) { ai.select(p.id) } } }
    }

    OutlinedTextField(
        prompt, onPrompt, Modifier.fillMaxWidth().padding(top = 10.dp), minLines = 3, maxLines = 6,
        label = { Text("Ask for anything") },
        placeholder = { Text("e.g. Write a one-page report on network topologies with a comparison table, a chart and a footer with page numbers") },
    )
    PrimaryButton("Write on the page", prompt.isNotBlank()) { onWrite { vm.aiAsk(prompt) } }
    Text(
        "It writes at the cursor, or replaces the selected text, using the editor's own tools: styles, tables, charts, diagrams, page setup and more.",
        Modifier.padding(top = 6.dp), fontSize = 12.sp, color = SheetMuted,
    )

    if (recent.isNotEmpty()) {
        SectionLabel("Recent")
        PillRow { recent.forEach { r -> Pill(if (r.length > 34) r.take(33) + "…" else r, false) { onPrompt(r) } } }
    }

    SectionLabel("Selected text")
    PillRow {
        listOf(TextTask.Rewrite, TextTask.Fix, TextTask.Shorten, TextTask.Expand, TextTask.Formal, TextTask.Summarize).forEach { t ->
            Pill(t.label, false) { onWrite { vm.aiText(t) } }
        }
    }

    SectionLabel("Add to the document")
    PillRow {
        Pill(TextTask.Continue.label, false) { onWrite { vm.aiText(TextTask.Continue) } }
        Pill("Table…", false) { onPrompt("Add a table of ") }
        Pill("Chart…", false) { onPrompt("Add a chart of ") }
        Pill("Diagram…", false) { onPrompt("Add a diagram showing ") }
        Pill("Contents page", false) { onPrompt("Add a table of contents after the title, and update it once the headings are written.") }
        Pill("Header & page numbers", false) { onPrompt("Add a header with the document title and centred page numbers at the bottom.") }
    }

    SectionLabel("Whole document")
    PillRow {
        Pill("Fix spelling & grammar", false) { onReview(); vm.aiFixDocument() }
        Pill("Format headings", false) {
            onReview()
            vm.aiReview("Apply Title and Heading styles to the paragraphs that are really titles or section headings. Change nothing else.")
        }
        Pill("Make it look professional", false) {
            onPrompt("Look at the document and design it like a professional would: consistent heading styles, sensible spacing, tables with different fitting designs, and a header and page numbers. Do not change the wording.")
        }
    }

    st.error?.let { Text(it, Modifier.padding(top = 12.dp), fontSize = 13.sp, color = Danger) }
    Text(
        "One Undo reverts everything the assistant writes. Your text is sent to ${cfg.provider.label}.",
        Modifier.padding(top = 14.dp), fontSize = 12.sp, color = SheetMuted,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupPane(ai: AiAssistant, onDone: () -> Unit) {
    val active by ai.config.collectAsState()
    var pid by remember { mutableStateOf(active.provider.id) }
    val saved = remember(pid) { ai.configOf(pid) }
    var k by remember(pid) { mutableStateOf(saved.key) }
    var m by remember(pid) { mutableStateOf(saved.model) }
    var base by remember(pid) { mutableStateOf(saved.baseUrl) }
    val p = Providers.byId(pid)

    Text("Choose your AI", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = SheetInk)
    PillRow { Providers.all.forEach { q -> Pill(q.label, q.id == pid) { pid = q.id } } }

    Text(
        if (p.custom) "Any server that speaks the OpenAI chat format (https). Give its address and model name."
        else "Get a key at ${p.keyUrl.removePrefix("https://")} and paste it here. It stays on this device and is sent only to ${p.label}.",
        Modifier.padding(top = 10.dp, bottom = 8.dp), fontSize = 13.sp, color = SheetMuted,
    )
    if (p.custom) {
        OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp), singleLine = true, label = { Text("Address, e.g. https://host/v1") })
    }
    OutlinedTextField(
        k, { k = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(if (p.custom) "API key (if the server needs one)" else "API key") },
        visualTransformation = PasswordVisualTransformation(),
    )
    if (p.models.isNotEmpty()) {
        SectionLabel("Model")
        PillRow { p.models.forEach { name -> Pill(name, m == name) { m = name } } }
    }
    OutlinedTextField(m, { m = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("Model name (any the provider accepts)") })
    val ok = m.isNotBlank() && if (p.custom) base.isNotBlank() else k.isNotBlank()
    val scope = rememberCoroutineScope()
    var testing by remember(pid) { mutableStateOf(false) }
    var result by remember(pid) { mutableStateOf<String?>(null) }
    var good by remember(pid) { mutableStateOf(false) }
    OutlinedButton(
        onClick = {
            testing = true; result = null
            scope.launch {
                val err = ai.test(pid, k, m, base)
                good = err == null
                result = err ?: "Connected. ${p.label.substringBefore(" (")} accepted the key and model."
                testing = false
            }
        },
        enabled = ok && !testing,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) { Text(if (testing) "Testing…" else "Test connection") }
    result?.let { Text(it, Modifier.padding(vertical = 6.dp), fontSize = 13.sp, color = if (good) SheetInk else MaterialTheme.colorScheme.error) }
    PrimaryButton("Save and use ${p.label.substringBefore(" (")}", ok) { ai.save(pid, k, m, base); onDone() }
}

@Composable
private fun RunningPane(title: String, detail: String, onStop: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AiWaveDots(Modifier.width(30.dp))
        Text(title.ifBlank { "Working…" }, Modifier.padding(start = 10.dp), fontSize = 14.sp, color = SheetInk)
    }
    if (detail.isNotBlank()) Text(detail, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = SheetMuted)
    PrimaryButton("Stop", true, onStop)
}

@Composable
private fun WrittenPane(vm: EditorViewModel, st: AiState, onDone: () -> Unit) {
    Text("Written to the page.", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = SheetInk)
    st.error?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Danger) }
    st.warning?.let { Text("Some steps were skipped: $it", Modifier.padding(top = 6.dp), fontSize = 13.sp, color = SheetMuted) }
    if (st.canContinue) OutlinedButton({ vm.aiContinue(); onDone() }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Continue writing") }
    PrimaryButton("Keep", true, onDone)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ vm.aiUndoWrite(); onDone() }, Modifier.weight(1f)) { Text("Undo") }
        if (vm.canAiRedo) OutlinedButton({ vm.aiRedo(); onDone() }, Modifier.weight(1f)) { Text("Redo") }
    }
}

@Composable
private fun ReviewPane(vm: EditorViewModel, st: AiState, applyError: String?, onApplyError: (String?) -> Unit, onDone: () -> Unit) {
    val ai = vm.ai
    val plan = st.plan
    var picked by remember(plan) { mutableStateOf(plan?.ops?.indices?.toSet() ?: emptySet()) }

    if (plan != null) {
        Text(plan.summary.ifBlank { "Proposed changes" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = SheetInk)
        if (plan.ops.isEmpty()) {
            Text("Nothing to change.", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = SheetMuted)
        } else {
            SheetScroll(0.7f) {
                plan.ops.forEachIndexed { i, op ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                        Checkbox(i in picked, { on -> picked = if (on) picked + i else picked - i })
                        Text(AiPlans.describe(op), Modifier.padding(top = 12.dp), fontSize = 13.sp, color = SheetInk)
                    }
                }
            }
            if (plan.skipped > 0) Text("${plan.skipped} suggestion(s) could not be used and were left out.", Modifier.padding(top = 6.dp), fontSize = 12.sp, color = SheetMuted)
            PrimaryButton(if (picked.size == plan.ops.size) "Accept all" else "Accept ${picked.size}", picked.isNotEmpty()) {
                val chosen = plan.ops.filterIndexed { i, _ -> i in picked }
                vm.aiApply(AiPlans.commands(chosen).toString()) { err -> if (err == null) onDone() else onApplyError(err) }
            }
        }
    }
    applyError?.let { Text(it, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = Danger) }
    OutlinedButton({ onApplyError(null); ai.reset() }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Reject") }
}

/**
 * Over the page while the assistant writes: a Stop button, and afterwards Keep, Undo and Redo (run the same request
 * again). While it writes, touches on the page are ignored, so nothing the user types or taps can land in the text.
 */
@Composable
fun AiLiveBar(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val st by vm.ai.state.collectAsState()
    if (st.phase != AiPhase.Writing && st.phase != AiPhase.Written) return

    if (st.phase == AiPhase.Writing) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } })
    }
    val tight = PaddingValues(horizontal = 8.dp)
    Surface(modifier.padding(12.dp), shape = RoundedCornerShape(28.dp), color = Surf, contentColor = Ink, shadowElevation = 8.dp, tonalElevation = 0.dp) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (st.phase == AiPhase.Writing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiWaveDots(Modifier.width(30.dp))
                    Text("Writing… ${st.written}", fontSize = 13.sp)
                    TextButton({ vm.ai.stop() }) { Text("Stop") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = WordBlue)
                    Text(
                        st.error ?: st.warning?.let { "Written, but: $it" } ?: "Written", Modifier.padding(start = 8.dp).widthIn(max = 260.dp),
                        fontSize = 12.sp, maxLines = 3, color = if (st.error != null) Danger else Ink,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (st.canContinue) TextButton({ vm.aiContinue() }, contentPadding = tight) { Text("Continue") }
                    TextButton({ vm.ai.reset() }, contentPadding = tight) { Text("Keep") }
                    if (st.written > 0) TextButton({ vm.aiUndoWrite() }, contentPadding = tight) { Text("Undo") }
                    if (vm.canAiRedo) TextButton({ vm.aiRedo() }, contentPadding = tight) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                        Text("Redo", Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
    }
}
