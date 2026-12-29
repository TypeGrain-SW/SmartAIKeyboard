package com.github.dm17ryk.smartaikeyboard.translate

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelLogic
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.fallbackText
import com.github.dm17ryk.smartaikeyboard.ime.panelText
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.StylePrompt
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy
import com.github.dm17ryk.smartaikeyboard.llm.ThermalWatch

/**
 * Translation on the on-device AI model (#149), for languages ML Kit has no pack for, or when the user
 * picks the AI model. It uses the same prompt as a plain translation in the Translate & style panel, and
 * the same heat limits (#148), which the model process applies: a warm phone gets a slower, shorter run,
 * a hot one none.
 */
class LlmTranslator(private val context: Context) : AiTranslator {
    /** The model chosen on the Models page, or the default (#327). */
    private val registry by lazy { ModelRegistry(context) }
    private val thermal = ThermalWatch.create(context)
    private var client: LlmClient? = null
    private var requestId = 0
    private var generation = 0
    /** Every llm_run gets one llm_end: done, cancelled, failed or hot (#200). */
    private val ends = RunEnds()

    /** Whether the model is downloaded and checked. */
    override fun ready() = registry.ready(registry.active())

    override fun translate(from: String?, to: String, text: String, listener: Translator.Listener) {
        cancel()
        // As in the style panel: the model process applies the limits, read again when the model has
        // loaded, and the request asks for the full answer so a phone that cooled down meanwhile gets it.
        // These limits are only the check that keeps a hot phone from starting the model, and the log.
        val heat = thermal.status()
        val maxTokens = StylePanelLogic.maxTokens(text)
        val limits = ThermalPolicy.limits(heat, maxTokens)
        val r = registry.activeRun()
        val model = r.entry
        DebugLog.event(
            "llm_run", "tool" to "translate", "chars" to text.length, "thermal" to ThermalPolicy.name(heat),
            "threads" to limits.threads, "maxTokens" to limits.maxTokens,
            "model" to model.id, "sha" to model.shaPrefix, "quant" to model.quantisation, "from" to from, "into" to to,
        )
        if (!limits.allowed) {
            logEnd(RunEnds.HOT)
            listener.onError(context.getString(R.string.ai_error_hot))
            return
        }
        val run = ++generation
        ends.started(run)
        // The text's language (chosen in From, or found by Detect) goes in the task, so a word spelled the
        // same in two languages is read in the right one; when it is unknown the model finds it itself.
        // A fan language (#150) gets a fuller name, so the model knows which language is meant.
        val prompt = StylePrompt.prompt(
            model.format, Style.FIX, TranslateLogic.promptName(to), text, from?.let { TranslateLogic.englishName(it) },
        )
        val c = client ?: LlmClient(context).also { client = it }
        var answer = ""
        var device = ""
        listener.onStatus(context.getString(R.string.panel_ai_starting))
        requestId = c.generate(
            r.path, NativeLlm.Device.AUTO, prompt, maxTokens, TEMPERATURE,
            contextTokens = r.contextTokens,
            listener = object : LlmClient.Listener {
                override fun onLoading() {
                    if (run == generation) listener.onStatus(context.getString(R.string.panel_ai_loading))
                }

                override fun onLoaded(loaded: String, millis: Long) {
                    device = loaded
                    if (run == generation) listener.onStatus(note(loaded, slowed = false))
                }

                override fun onPiece(text: String) {
                    if (run != generation) return
                    answer += text
                    listener.onPiece(model.format.clean(answer))
                }

                // [slowed] is what the service applied, not the reading above, taken before the model loaded.
                override fun onDone(stats: NativeLlm.Stats?, slowed: Boolean) {
                    if (ends.end(run)) logEnd(RunEnds.onDone(run, generation), stats)
                    if (run == generation) listener.onDone(model.format.clean(answer).trim(), note(device, slowed))
                }

                override fun onError(message: String) {
                    if (ends.end(run)) logEnd(RunEnds.FAILED)
                    if (run == generation) listener.onError(message)
                }

                override fun onError(failure: LlmFailure) = onError(failure.panelText(context))

                /** The model did not load or took its process down: the default is chosen again (#327). */
                override fun onModelFailed(failure: LlmFailure) {
                    if (ends.end(run)) logEnd(RunEnds.FAILED)
                    val notice = registry.fallBack(model, failure)
                    if (run == generation) listener.onError(if (notice != null) fallbackText(context, model, failure) else failure.panelText(context))
                }

                override fun onHot() {
                    if (ends.end(run)) logEnd(RunEnds.HOT)
                    if (run == generation) listener.onError(context.getString(R.string.ai_error_hot))
                }
            },
        )
    }

    override fun cancel() {
        client?.cancel(requestId)
        generation++
    }

    /** The keyboard hid: on a hot phone the model is unloaded now, as the style panel does (#645). */
    override fun keyboardHidden() {
        cancel()
        val c = client ?: return
        val status = thermal.status()
        if (!ThermalPolicy.unloadWhenHidden(status)) return
        DebugLog.event("llm_unload", "thermal" to ThermalPolicy.name(status))
        c.unload(hiddenHot = true)
    }

    override fun close() {
        cancel()
        // A closed client reports nothing more, so the runs still open end here.
        ends.endAll().forEach { _ -> logEnd(RunEnds.CANCELLED) }
        client?.close()
        client = null
    }

    /** Debug mode: how a run ended and the thermal status then, as the style panel logs it (#148, #200). */
    private fun logEnd(outcome: String, stats: NativeLlm.Stats? = null) {
        DebugLog.event(
            "llm_end", "tool" to "translate", "outcome" to outcome, "thermal" to ThermalPolicy.name(thermal.status()),
            "tokens" to stats?.outputTokens, "ms" to stats?.let { it.promptMs + it.outputMs },
        )
    }

    private fun note(device: String, slowed: Boolean): String {
        val engine = StylePanelLogic.engineName(device)
        val here = context.getString(R.string.panel_ai_on_phone)
        val where = if (engine.isEmpty()) here else "$here · $engine"
        return if (slowed) "$where · " + context.getString(R.string.panel_warm) else where
    }

    private companion object {
        /** As the style panel's translations (#127). */
        const val TEMPERATURE = 0.7f
    }
}
