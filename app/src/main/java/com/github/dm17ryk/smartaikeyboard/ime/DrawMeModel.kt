package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy
import com.github.dm17ryk.smartaikeyboard.llm.ThermalWatch
import com.github.dm17ryk.smartaikeyboard.translate.DrawMe
import com.github.dm17ryk.smartaikeyboard.translate.RunEnds

/** What picks an emoji when the word table and the hints have none: [DrawMeModel]; a test brings its own. */
interface EmojiPicker {
    fun ready(): Boolean
    fun ask(query: String, listener: DrawMeModel.Listener)
    fun cancel()
    fun keyboardHidden()
    fun close()
}

/**
 * "Draw me ..." when the table has no word for it (#217): the on-device model picks one emoji, which is
 * used only when it is exactly one emoji (DrawMe.modelAnswer). The model never draws. Only when the model
 * is downloaded, never in a password field (the caller checks), and with the heat limits of #148, which the
 * model process applies: a hot phone runs nothing. Callbacks come on the main thread.
 */
class DrawMeModel(private val context: Context) : EmojiPicker {

    /** One request's end: [emoji] is the model's pick, or null when its answer was not one emoji. */
    interface Listener {
        fun onStatus(text: String)
        fun onEmoji(emoji: String?)
        fun onError(message: String)
    }

    private val model = LlmModel.GEMMA4_E4B
    private val store by lazy { ModelStore(context) }
    private val thermal by lazy { ThermalWatch.create(context) }
    private var client: LlmClient? = null
    private var requestId = 0
    private var generation = 0
    /** Every llm_run gets one llm_end, as for the style panel and the translator (#200). */
    private val ends = RunEnds()

    /** Whether the model is downloaded and checked. */
    override fun ready() = store.state(model) == ModelStore.State.Ready

    /** Asks the model for one emoji for [query]; an earlier request is cancelled. */
    override fun ask(query: String, listener: Listener) {
        cancel()
        val heat = thermal.status()
        val limits = ThermalPolicy.limits(heat, DrawMe.MODEL_MAX_TOKENS)
        // Not the query: only that a run started, and how hard it may run.
        DebugLog.event(
            "llm_run", "tool" to "draw_me", "thermal" to ThermalPolicy.name(heat),
            "threads" to limits.threads, "maxTokens" to limits.maxTokens,
        )
        if (!limits.allowed) {
            logEnd(RunEnds.HOT)
            listener.onError(context.getString(R.string.ai_error_hot))
            return
        }
        val run = ++generation
        ends.started(run)
        val c = client ?: LlmClient(context).also { client = it }
        var answer = ""
        listener.onStatus(context.getString(R.string.panel_ai_starting))
        requestId = c.generate(
            store.file(model).path, NativeLlm.Device.AUTO, DrawMe.modelPrompt(model.format, query),
            DrawMe.MODEL_MAX_TOKENS, TEMPERATURE,
            object : LlmClient.Listener {
                override fun onLoading() {
                    if (run == generation) listener.onStatus(context.getString(R.string.panel_ai_loading))
                }

                override fun onLoaded(device: String, millis: Long) {
                    if (run == generation) listener.onStatus(context.getString(R.string.panel_ai_picking))
                }

                override fun onPiece(text: String) {
                    if (run == generation) answer += text
                }

                override fun onDone(stats: NativeLlm.Stats?, slowed: Boolean) {
                    if (ends.end(run)) logEnd(RunEnds.onDone(run, generation), stats)
                    if (run == generation) listener.onEmoji(DrawMe.modelAnswer(model.format.clean(answer)))
                }

                override fun onError(message: String) {
                    if (ends.end(run)) logEnd(RunEnds.FAILED)
                    if (run == generation) listener.onError(message)
                }

                override fun onError(failure: LlmFailure) = onError(failure.drawMeText(context))

                override fun onModelFailed(failure: LlmFailure) = onError(failure)

                override fun onHot() {
                    if (ends.end(run)) logEnd(RunEnds.HOT)
                    if (run == generation) listener.onError(context.getString(R.string.ai_error_hot))
                }
            },
        )
    }

    /** Stops the running request; its answer is dropped. */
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

    private fun logEnd(outcome: String, stats: NativeLlm.Stats? = null) {
        DebugLog.event(
            "llm_end", "tool" to "draw_me", "outcome" to outcome, "thermal" to ThermalPolicy.name(thermal.status()),
            "tokens" to stats?.outputTokens, "ms" to stats?.let { it.promptMs + it.outputMs },
        )
    }

    private companion object {
        /** Low: the most likely emoji, not a creative one. */
        const val TEMPERATURE = 0.2f
    }
}
