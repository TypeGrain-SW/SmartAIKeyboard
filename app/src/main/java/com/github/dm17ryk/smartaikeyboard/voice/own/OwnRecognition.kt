package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.voice.DownloadReport
import com.github.dm17ryk.smartaikeyboard.voice.Recognizer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechErrors
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechRecognition
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer

/**
 * [OwnSpeech] as voice typing's [SpeechRecognition] (#998); on the main thread.
 *
 * Voice typing asks for one utterance after the other. Here they are the pieces of one listening: the
 * microphone and the engine go on between them, so nothing said meanwhile is lost, and what is ready before the
 * next utterance is asked for waits for it.
 *
 * The microphone is free at once with [stop], [cancel] and [close], and when the engine ends.
 */
internal class OwnRecognition(
    private val engine: OwnSpeech,
    private val microphone: Microphone,
    private val modelFor: (language: String) -> OwnModel?,
    private val hints: (language: String) -> Hints,
) : SpeechRecognition {
    /** The utterance asked for; null once it has its answer. */
    private var listener: SpeechRecognition.Listener? = null
    private var listening: Listening? = null

    /** Answers that came before their utterance was asked for. */
    private val waiting = ArrayDeque<(SpeechRecognition.Listener) -> Unit>()

    /** After [stop]: the texts still coming are one answer. */
    private var isStopping = false
    private val last = mutableListOf<String>()

    /** What belongs to an older listening is let go. */
    private var run = 0

    /** A model may have to be loaded first, and of its text the user may have seen nothing yet. */
    override val finalMs: Long get() = FINAL_MS

    override fun start(language: String, listener: SpeechRecognition.Listener) {
        this.listener = listener
        if (listening != null || waiting.isNotEmpty()) {
            if (listening != null) listener.onReady()
            return next()
        }
        val model = modelFor(language) ?: return answer { it.onError(SpeechErrors.LANGUAGE_UNAVAILABLE) }
        val mine = ++run
        isStopping = false
        last.clear()
        val opened = engine.listen(model, hints(language), SpeechModel.code(language)) { if (mine == run) heard(it) }
        listening = opened
        microphone.open(object : Microphone.Events {
            override fun opened() {
                if (mine == run) this@OwnRecognition.listener?.onReady()
            }

            override fun sound(samples: ShortArray, count: Int) = opened.feed(samples, count)

            override fun failed(problem: Microphone.Problem) {
                if (mine != run) return
                end()
                val code = if (problem == Microphone.Problem.NOT_ALLOWED) SpeechErrors.INSUFFICIENT_PERMISSIONS else SpeechErrors.AUDIO
                answer { it.onError(code) }
            }
        })
    }

    private fun heard(event: SpeechEvent) {
        when (event) {
            SpeechEvent.Began -> listener?.onSpeechBegan() ?: Unit
            is SpeechEvent.Live -> if (waiting.isEmpty()) listener?.onPartial((last + event.text).joinToString(" "))
            is SpeechEvent.Final -> when {
                event.text.isBlank() -> Unit // a cough: the user may go on
                isStopping -> last += event.text
                else -> answer { it.onFinal(event.text) }
            }
            // As Android's own recognizer ends when nobody speaks.
            SpeechEvent.Silence -> if (!isStopping) {
                end()
                answer { it.onError(SpeechErrors.SPEECH_TIMEOUT) }
            }
            SpeechEvent.Ended -> {
                val text = last.joinToString(" ")
                end()
                answer { it.onFinal(text) }
            }
            is SpeechEvent.Failed -> {
                val text = last.joinToString(" ")
                end()
                if (text.isNotEmpty()) answer { it.onFinal(text) } else answer { it.onError(code(event.why)) }
            }
        }
    }

    private fun answer(it: (SpeechRecognition.Listener) -> Unit) {
        waiting += it
        next()
    }

    private fun next() {
        val to = listener ?: return
        val answer = waiting.removeFirstOrNull() ?: return
        listener = null
        answer(to)
    }

    override fun stop() {
        val now = listening ?: return
        microphone.close()
        isStopping = true
        now.finish()
    }

    /** The listening is over; its answers may still wait. */
    private fun end() {
        run++
        microphone.close()
        listening?.cancel()
        listening = null
        last.clear()
    }

    override fun cancel() {
        end()
        listener = null
        waiting.clear()
    }

    override fun close() = cancel()

    companion object {
        /** Loading a model and recognizing 20 s of speech, on a slow phone. */
        const val FINAL_MS = 30_000L

        internal fun code(why: Refusal): Int = when (why) {
            Refusal.NO_MODEL, Refusal.WRONG_FILES -> SpeechErrors.LANGUAGE_UNAVAILABLE
            Refusal.NO_LIBRARY, Refusal.SMALL_PHONE, Refusal.NO_MEMORY_NOW, Refusal.BROKEN, Refusal.TOO_SLOW -> SpeechErrors.CLIENT
        }
    }
}

/**
 * The [phone]'s recognizers, with own recognition in place of the on-device one for the languages [modelFor] has a
 * model for. It is on this phone, so voice typing treats it as such: the same consent and permission, and no
 * going online. A language that own recognition cannot do now is not handed to the phone's in silence: who tries
 * it wants to know.
 */
internal class OwnSpeechService(
    private val phone: SpeechService,
    private val modelFor: (language: String) -> OwnModel?,
    private val own: () -> SpeechRecognition,
) : SpeechService {
    /** The models in use: another choice, or one removed, and the phone is asked again. */
    override val setup: Any get() = LANGUAGES.map { modelFor(it)?.name }

    private fun isOwn(source: SpeechSource, language: String) = source == SpeechSource.ON_DEVICE && modelFor(language) != null

    override fun available(source: SpeechSource) =
        phone.available(source) || source == SpeechSource.ON_DEVICE && LANGUAGES.any { modelFor(it) != null }

    override fun askSupport(source: SpeechSource, language: String, answer: (SupportAnswer) -> Unit): (() -> Unit)? = when {
        isOwn(source, language) -> known(answer, language)
        phone.available(source) -> phone.askSupport(source, language, answer)
        else -> known(answer)
    }

    private fun known(answer: (SupportAnswer) -> Unit, vararg installed: String): () -> Unit {
        answer(SupportAnswer.Languages(SpeechLanguages(installed = installed.toList())))
        return {}
    }

    /** Own models are not downloaded yet (#997). */
    override fun download(source: SpeechSource, language: String, report: (DownloadReport) -> Unit) =
        !isOwn(source, language) && phone.download(source, language, report)

    override fun recognizer(source: SpeechSource, language: String) =
        if (isOwn(source, language)) Recognizer.Own else phone.recognizer(source, language)

    override fun open(source: SpeechSource): SpeechRecognition? = when {
        source != SpeechSource.ON_DEVICE || LANGUAGES.none { modelFor(it) != null } -> phone.open(source)
        else -> ByLanguage()
    }

    /** Which recognizer it is, only the language of [start] tells. */
    private inner class ByLanguage : SpeechRecognition {
        private var chosen: SpeechRecognition? = null

        override val finalMs: Long get() = chosen?.finalMs ?: super.finalMs

        override fun start(language: String, listener: SpeechRecognition.Listener) {
            val to = chosen ?: (if (modelFor(language) != null) own() else phone.open(SpeechSource.ON_DEVICE)).also { chosen = it }
            if (to == null) listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED) else to.start(language, listener)
        }

        override fun stop() = chosen?.stop() ?: Unit
        override fun cancel() = chosen?.cancel() ?: Unit
        override fun close() {
            chosen?.close()
            chosen = null
        }
    }

    companion object {
        /** All the languages there are models for. */
        val LANGUAGES = listOf("ru", "en", "he")
    }
}
