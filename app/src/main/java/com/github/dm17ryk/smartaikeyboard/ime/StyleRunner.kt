package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.SystemClock
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.OwnPrompt
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.StylePrompt
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy
import com.github.dm17ryk.smartaikeyboard.llm.ThermalWatch

/** What runs a Fix & style task: [StyleRunner] on the phone, or a stand-in in tests. */
interface StyleEngine {
    /** The model the next run uses: the one chosen on the Models page, or the default (#327). */
    val model: ModelEntry

    /** The model is downloaded and checked. */
    val modelReady: Boolean

    /** Whether [run] (from [start]) is still the latest run: nothing was started or stopped since. */
    fun isCurrent(run: Int): Boolean

    /**
     * Starts [style] on [text], into the language [into] (null: the text's own language). Returns the
     * run's number, or null when the phone is too hot to start (nothing runs and [listener] hears
     * nothing; the caller shows that the phone is hot). [listener] hears only this run, and only
     * while it is [isCurrent]. It may hear the end of the run (onError) before this returns, when the
     * model process cannot be reached: callers set their running state before calling this.
     * [tool] names the one-tap tool that asked, for the log; null for the panel.
     */
    fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String? = null): Int?

    /** Starts the user's own [instruction] (#328) on [text], as [start] does a style ([OwnPrompt]). */
    fun startOwn(instruction: String, into: String?, text: String, listener: LlmClient.Listener): Int?

    /** Stops the running task: its callbacks are not passed on any more. */
    fun stop()

    /** What the model process reports (the device the model loaded on); needs a run first. */
    fun status(callback: (LlmClient.Status) -> Unit)

    /**
     * The keyboard hid: on a hot phone (severe or worse) the model is unloaded now, so it holds no memory
     * or power. A warm one keeps it for the next request; its shorter idle time releases it (#645).
     */
    fun keyboardHidden()

    fun destroy()
}

/**
 * Runs a Fix & style task on the on-device model, one at a time (#127, #133): the heat check (#148),
 * the `llm_run` and `llm_end` events, and the run numbers that drop the callbacks of a stopped run.
 * The Fix & style panel and the one-tap Fix errors and Punctuation tools (#289) both run through it.
 */
class StyleRunner(private val context: Context) : StyleEngine {

    private val registry by lazy { ModelRegistry(context) }
    override val model: ModelEntry get() = registry.active()
    private var client: LlmClient? = null
    private val thermal = ThermalWatch.create(context)
    private var requestId = 0
    /** Bumped for every run and stop, so the callbacks of an older run are not passed on. */
    private var generation = 0

    override val modelReady: Boolean get() = registry.ready(model)

    override fun isCurrent(run: Int) = run == generation

    override fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String?): Int? =
        run(style.name, into, text, listener, tool) { format -> StylePrompt.prompt(format, style, into, text) }

    /** Its `llm_run` names the style OWN; the instruction's words are never logged. */
    override fun startOwn(instruction: String, into: String?, text: String, listener: LlmClient.Listener): Int? =
        run(OWN, into, text, listener, null) { format -> OwnPrompt.prompt(format, instruction, into, text) }

    /** [styleName] is for the log; [prompt] is built only when the run may start. */
    private fun run(
        styleName: String, into: String?, text: String, listener: LlmClient.Listener, tool: String?, prompt: (ChatFormat) -> String,
    ): Int? {
        // The model process applies the limits, read again when the model has loaded; checking here too
        // keeps a hot phone from even starting it. The request asks for the full answer, so the service
        // can give it if the phone cooled down meanwhile; these limits are only this check and the log.
        val heat = thermal.status()
        val maxTokens = StylePanelLogic.maxTokens(text)
        val limits = ThermalPolicy.limits(heat, maxTokens)
        // The model is read once per run: a fallback during it changes the next run's, not this one's.
        val m = model
        // Debug mode only (#327): which model ran, so runs of different models can be compared.
        DebugLog.event(
            "llm_run", "tool" to tool, "style" to styleName, "translate" to (into != null), "into" to into,
            "model" to m.id, "sha" to m.shaPrefix, "quant" to m.quantisation,
            "chars" to text.length, "thermal" to ThermalPolicy.name(heat),
            "threads" to limits.threads, "maxTokens" to limits.maxTokens,
        )
        // Also when it does not start: a late status line of the last answer must not replace the warning.
        val run = ++generation
        val timing = RunTiming(SystemClock.elapsedRealtime())
        if (!limits.allowed) {
            logEnd("hot", null, tool, m, timing)
            return null
        }
        val c = client ?: LlmClient(context).also { client = it }
        // The file, chat format and context the On-device AI page's Try it uses too (#341).
        val r = registry.runOf(m)
        requestId = c.generate(
            r.path, NativeLlm.Device.AUTO, prompt(r.format), maxTokens, TEMPERATURE,
            contextTokens = r.contextTokens,
            listener = object : LlmClient.Listener {
                override fun onLoading() {
                    if (isCurrent(run)) listener.onLoading()
                }

                override fun onLoaded(device: String, millis: Long) {
                    if (isCurrent(run)) listener.onLoaded(device, millis)
                }

                override fun onPiece(text: String) {
                    timing.piece(SystemClock.elapsedRealtime())
                    if (isCurrent(run)) listener.onPiece(text)
                }

                /**
                 * [slowed] is what the service applied, not this check before the model loaded; [cutOff]
                 * when the answer stopped at its length limit (it is incomplete).
                 */
                override fun onDone(stats: NativeLlm.Stats?, slowed: Boolean, cutOff: Boolean) {
                    val end = when {
                        !isCurrent(run) -> "stopped"
                        cutOff -> "cut_off"
                        else -> "done"
                    }
                    logEnd(end, stats, tool, m, timing)
                    if (isCurrent(run)) listener.onDone(stats, slowed, cutOff)
                }

                override fun onError(message: String) {
                    logEnd("error", null, tool, m, timing)
                    if (isCurrent(run)) listener.onError(message)
                }

                override fun onError(failure: LlmFailure) = onError(failure.panelText(context))

                /**
                 * The model did not load, or its process went down (#327): a user's model gives way to the
                 * default, and the caller shows why; the keyboard itself never goes down with it.
                 */
                override fun onModelFailed(failure: LlmFailure) {
                    logEnd("model_failed", null, tool, m, timing)
                    val notice = registry.fallBack(m, failure)
                    if (notice != null) DebugLog.event("llm_fallback", "model" to m.id, "sha" to m.shaPrefix)
                    if (isCurrent(run)) listener.onError(if (notice != null) fallbackText(context, m, failure) else failure.panelText(context))
                }

                /** The service flags a heat stop (LlmProtocol.KEY_HOT); the caller chooses the words. */
                override fun onHot() {
                    logEnd("hot", null, tool, m, timing)
                    if (isCurrent(run)) listener.onHot()
                }
            },
        )
        return run
    }

    /** When a run started and its first piece of answer came, for the debug log (#327). */
    private class RunTiming(val start: Long) {
        var firstPiece = -1L
            private set

        fun piece(now: Long) {
            if (firstPiece < 0) firstPiece = now
        }

        fun ttftMs() = if (firstPiece < 0) null else firstPiece - start
    }

    /** Its `llm_end` says "stopped". */
    override fun stop() {
        client?.cancel(requestId)
        generation++
    }

    override fun status(callback: (LlmClient.Status) -> Unit) {
        client?.status(callback)
    }

    override fun keyboardHidden() {
        val c = client ?: return
        val status = thermal.status()
        if (!ThermalPolicy.unloadWhenHidden(status)) return
        DebugLog.event("llm_unload", "thermal" to ThermalPolicy.name(status))
        c.unload(hiddenHot = true)
    }

    override fun destroy() {
        stop()
        client?.close()
        client = null
    }

    /**
     * Debug mode: how a run ended and the thermal status then, so heat can be traced to a run (#148);
     * the model, the time to its first piece of answer and the run's whole time (#327).
     */
    private fun logEnd(outcome: String, stats: NativeLlm.Stats?, tool: String?, m: ModelEntry, timing: RunTiming) {
        DebugLog.event(
            "llm_end", "tool" to tool, "outcome" to outcome, "thermal" to ThermalPolicy.name(thermal.status()),
            "tokens" to stats?.outputTokens, "ms" to stats?.let { it.promptMs + it.outputMs },
            "model" to m.id, "ttftMs" to timing.ttftMs(), "totalMs" to SystemClock.elapsedRealtime() - timing.start,
        )
    }

    private companion object {
        /** Varied enough for styles, steady enough for translation (the bake-off of #127 ran at 0.7). */
        const val TEMPERATURE = 0.7f

        /** The `style` of an own instruction's `llm_run` (#328). */
        const val OWN = "OWN"
    }
}
