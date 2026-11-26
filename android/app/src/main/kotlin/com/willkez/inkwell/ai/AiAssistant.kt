package com.willkez.inkwell.ai

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Idle; Running/Review are the structured "list of changes" flow (fix the document, format headings) shown in the sheet;
 * Writing/Written are live writing on the page itself.
 */
enum class AiPhase { Idle, Running, Review, Writing, Written }

data class AiState(
    val phase: AiPhase = AiPhase.Idle,
    val streamed: String = "",
    val plan: AiPlan? = null,
    val error: String? = null,
    /** The answer stopped early (token limit or a dropped connection): offer "Continue". */
    val canContinue: Boolean = false,
    val title: String = "",
    /** Characters written to the page so far. */
    val written: Int = 0,
    /** Something the page could not take (a chart the engine refused, say); the rest was written anyway. */
    val warning: String? = null,
)

/** How live writing reaches the document: the view model runs these on the engine thread. */
interface LiveSink {
    /** Remember where the undo history stands, so the whole generation can be one Undo. */
    suspend fun begin(replaceSelection: Boolean, newParagraph: Boolean)
    /** Run engine commands. Returns a note about anything the engine refused (the rest still ran), or null. */
    suspend fun apply(commands: List<JSONObject>): String?
    suspend fun end()
}

/** Talks to the chosen AI provider for the AI features. Live writing goes straight onto the page; everything is one Undo. */
class AiAssistant(app: Application, private val scope: CoroutineScope) {
    private val prefs = app.getSharedPreferences("ai", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(AiState())
    val state: StateFlow<AiState> = _state

    private val _config = MutableStateFlow(load(prefs.getString("provider", "gemini").orEmpty()))
    /** The provider, key and model in use. */
    val config: StateFlow<AiConfig> = _config

    private val _recent = MutableStateFlow(prefs.getString("recent", "").orEmpty().split('\u001F').filter { it.isNotBlank() })
    /** The last few requests typed, newest first. */
    val recent: StateFlow<List<String>> = _recent

    private fun rememberPrompt(prompt: String) {
        val p = prompt.trim()
        if (p.isEmpty()) return
        val list = (listOf(p) + _recent.value.filter { it != p }).take(6)
        _recent.value = list
        prefs.edit().putString("recent", list.joinToString("\u001F")).apply()
    }

    private var job: Job? = null
    private var stopped = false
    private var produced = StringBuilder()
    private var resumeSystem = ""
    private var resumeUser: ((String) -> String)? = null

    /** What is saved for one provider; each keeps its own key and model, so switching never loses a key. */
    fun configOf(providerId: String): AiConfig = load(providerId)

    private fun load(providerId: String): AiConfig {
        val p = Providers.byId(providerId)
        // The first version kept a single Gemini key.
        val oldKey = if (p.id == "gemini") prefs.getString("key", "").orEmpty() else ""
        val key = prefs.getString("key_${p.id}", null) ?: oldKey
        val model = prefs.getString("model_${p.id}", "").orEmpty().ifBlank { p.models.firstOrNull().orEmpty() }
        return AiConfig(p, key, model, prefs.getString("base_${p.id}", "").orEmpty())
    }

    /** Save one provider's settings and make it the one in use. */
    fun save(providerId: String, key: String, model: String, baseUrl: String) {
        prefs.edit()
            .putString("provider", providerId)
            .putString("key_$providerId", key.trim())
            .putString("model_$providerId", model.trim())
            .putString("base_$providerId", baseUrl.trim())
            .apply()
        _config.value = load(providerId)
    }

    /**
     * Try the settings with a tiny request, before saving them. Returns null when the provider answered, otherwise a plain
     * message saying what to fix. Nothing is stored and nothing is written to the document.
     */
    suspend fun test(providerId: String, key: String, model: String, baseUrl: String): String? {
        val cfg = AiConfig(Providers.byId(providerId), key.trim(), model.trim(), baseUrl.trim())
        cfg.problem()?.let { return it }
        return try {
            withTimeout(25_000) {
                cfg.client().stream("Reply with the single word OK.", "Say OK.", json = false, maxOutputTokens = 32, temperature = 0.0).first()
            }
            null
        } catch (e: TimeoutCancellationException) {
            "No answer within 25 seconds. Check the connection, or try another model."
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoSuchElementException) {
            null // the server answered with an empty stream: the key and model were accepted
        } catch (e: Exception) {
            e.message ?: "The request failed."
        }
    }

    /** Switch to a provider that is already set up. */
    fun select(providerId: String) {
        prefs.edit().putString("provider", providerId).apply()
        _config.value = load(providerId)
    }

    fun reset() { stop(); _state.value = AiState() }

    /** Stop button: ends the connection. Whatever was written stays on the page (Undo removes it). */
    fun stop() {
        stopped = true
        job?.cancel()
        job = null
        _state.update { if (it.phase == AiPhase.Running) AiState() else it }
    }

    private fun client(): AiClient? {
        val cfg = _config.value
        if (!cfg.ready) {
            _state.value = AiState(error = if (cfg.provider.custom) "Add the address and model for ${cfg.provider.label} first." else "Add your ${cfg.provider.label} API key first.")
            return null
        }
        return cfg.client()
    }

    /** A quick action on the selection (or the end of the document for Continue writing). */
    fun runTask(task: TextTask, ctx: AiContext, sink: LiveSink) =
        live(task.label, AiPrompts.textSystem, { written -> if (written.isEmpty()) AiPrompts.textUser(task, "", ctx) else AiPrompts.resume(task, "", ctx, written) }, ctx, sink, replace = task.needsSelection && ctx.selection.isNotEmpty(), fresh = false)

    /** A free request. The answer may be text, lists, tables and charts, all written onto the page. */
    fun runAsk(instruction: String, ctx: AiContext, sink: LiveSink) {
        rememberPrompt(instruction)
        live("Writing…", AiPrompts.liveSystem, { written ->
            AiPrompts.liveUser(instruction, ctx) + if (written.isEmpty()) "" else "\n\n<already_written>\n$written\n</already_written>\nContinue exactly where <already_written> stops, without repeating anything."
        }, ctx, sink, replace = ctx.selection.isNotEmpty(), fresh = ctx.selection.isEmpty())
    }

    /** Carry on after the answer stopped early. */
    fun continueLive(ctx: AiContext, sink: LiveSink) {
        val user = resumeUser ?: return
        start(_state.value.title, resumeSystem, user, ctx, sink, replaceSelection = false, fresh = false)
    }

    private fun live(title: String, system: String, user: (String) -> String, ctx: AiContext, sink: LiveSink, replace: Boolean, fresh: Boolean) {
        produced = StringBuilder()
        resumeSystem = system
        resumeUser = user
        start(title, system, user, ctx, sink, replaceSelection = replace, fresh = fresh)
    }

    private fun start(title: String, system: String, user: (String) -> String, ctx: AiContext, sink: LiveSink, replaceSelection: Boolean, fresh: Boolean) {
        val c = client() ?: return
        val prompt = user(produced.toString())
        stopped = false
        _state.value = AiState(phase = AiPhase.Writing, title = title, written = _state.value.written.takeIf { produced.isNotEmpty() } ?: 0)
        job?.cancel()
        job = scope.launch {
            val md = MdStream(fresh = fresh && produced.isEmpty())
            val buf = StringBuilder()
            var truncated = false
            var error: String? = null
            var last = System.currentTimeMillis()

            suspend fun push(commands: List<JSONObject>) {
                if (commands.isEmpty()) return
                sink.apply(commands)?.let { w -> _state.update { it.copy(warning = it.warning ?: w) } }
            }
            suspend fun flush() { if (buf.isNotEmpty()) { val t = buf.toString(); buf.setLength(0); push(md.feed(t)) }; last = System.currentTimeMillis() }

            try {
                sink.begin(replaceSelection, newParagraph = fresh && produced.isEmpty())
                c.stream(system, prompt, json = false).collect { chunk ->
                    produced.append(chunk.text)
                    buf.append(chunk.text)
                    _state.update { it.copy(written = it.written + chunk.text.length) }
                    if (chunk.finish != null && chunk.finish != "STOP") truncated = true
                    // A short pause between bursts keeps the page smooth: many tiny edits cost more than a few small ones.
                    if (System.currentTimeMillis() - last >= BURST_MS) flush()
                }
            } catch (e: CancellationException) {
                // Stop pressed: fall through to the clean-up below.
            } catch (e: Exception) {
                if (!stopped) error = e.message ?: "The request failed."
            } finally {
                withContext(NonCancellable) {
                    flush()
                    push(md.finish())
                    if (md.skipped > 0) _state.update { it.copy(warning = it.warning ?: "${md.skipped} part(s) could not be added (a chart, diagram or command the editor did not accept).") }
                    sink.end()
                    val wrote = _state.value.written > 0
                    _state.update {
                        it.copy(
                            phase = if (wrote || error == null) AiPhase.Written else AiPhase.Idle,
                            error = error,
                            canContinue = wrote && (truncated || (error != null && !stopped)),
                        )
                    }
                }
            }
        }
    }

    // ---- the structured flow: a list of changes to review (fix the document, format headings) ----------------

    fun runStructured(instruction: String, ctx: AiContext) {
        val c = client() ?: return
        stopped = false
        _state.value = AiState(phase = AiPhase.Running, title = "Working…")
        job?.cancel()
        job = scope.launch {
            val raw = StringBuilder()
            try {
                c.stream(AiPrompts.structuredSystem, AiPrompts.structuredUser(instruction, ctx), json = true, maxOutputTokens = 16384, temperature = 0.3).collect { chunk ->
                    raw.append(chunk.text)
                    _state.update { it.copy(streamed = "${raw.length} characters received") }
                }
                val plan = AiPlans.parse(raw.toString(), ctx)
                _state.update { it.copy(phase = AiPhase.Review, plan = plan, streamed = "", title = plan.summary) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (stopped) return@launch
                _state.value = AiState(error = e.message ?: "The request failed.")
            }
        }
    }

    companion object {
        private const val BURST_MS = 90L
    }
}
