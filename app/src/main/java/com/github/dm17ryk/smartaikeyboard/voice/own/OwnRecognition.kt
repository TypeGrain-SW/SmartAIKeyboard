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
 * What was recorded is recognized to the end also when the microphone is taken away; the reason is told after it.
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

    /** After [stop], or without the microphone: the texts still coming are one answer, shown as it grows. */
    private var isStopping = false
    private val last = mutableListOf<String>()

    /** What the model shows of the piece after [last]. */
    private var live = ""
    private val shown: String get() = (last + live).filter { it.isNotBlank() }.joinToString(" ")

    /** Why the microphone is gone, by Android's number. */
    private var lost: Int? = null

    /** Sound came in, and not only the zeros that Android gives while another app has the microphone; set on the microphone's thread. */
    @Volatile
    private var hasSound = false

    /** What belongs to an older listening is let go. */
    private var run = 0

    /** A model may have to be loaded first, and of its text the user may have seen nothing yet. */
    override val finalMs: Long get() = FINAL_MS
    override val tellsItsEnd: Boolean get() = true
    override val waitsInSilence: Boolean get() = true
    override val isOnlyWriting: Boolean get() = isStopping
    override val hasMore: Boolean get() = listening != null || waiting.isNotEmpty()

    override fun start(language: String, listener: SpeechRecognition.Listener) {
        this.listener = listener
        if (listening != null || waiting.isNotEmpty()) {
            if (listening != null) listener.onReady()
            if (waiting.isEmpty()) tellRest(listener)
            return next()
        }
        val model = modelFor(language) ?: return answer { it.onError(SpeechErrors.LANGUAGE_UNAVAILABLE) }
        val mine = ++run
        isStopping = false
        lost = null
        hasSound = false
        last.clear()
        live = ""
        val opened = engine.listen(model, hints(language), SpeechModel.code(language)) { if (mine == run) heard(it) }
        listening = opened
        microphone.open(object : Microphone.Events {
            override fun opened() {
                if (mine == run) this@OwnRecognition.listener?.onReady()
            }

            override fun sound(samples: ShortArray, count: Int) {
                if (!hasSound) hasSound = (0 until count).any { samples[it] != 0.toShort() }
                opened.feed(samples, count)
            }

            // The engine takes no more after this, so the last sound goes first.
            override fun drained() = opened.finish()

            override fun failed(problem: Microphone.Problem) {
                if (mine != run) return
                if (isStopping) return opened.finish() // the user is done: what it has is all there is
                val code = if (problem == Microphone.Problem.NOT_ALLOWED) SpeechErrors.INSUFFICIENT_PERMISSIONS else SpeechErrors.AUDIO
                if (!hasSound) {
                    end()
                    return answer { it.onError(code) }
                }
                lost = code
                isStopping = true
                opened.finish()
                this@OwnRecognition.listener?.let(::tellRest)
            }
        })
    }

    /** Without the microphone: why, if it was taken away, and what there is of the text so far. */
    private fun tellRest(to: SpeechRecognition.Listener) {
        if (!isStopping) return
        lost?.let(to::onMicrophoneLost)
        if (shown.isNotEmpty()) to.onPartial(shown)
    }

    private fun heard(event: SpeechEvent) {
        when (event) {
            SpeechEvent.Began -> listener?.onSpeechBegan() ?: Unit
            is SpeechEvent.Live -> {
                live = event.text
                progress()
            }
            is SpeechEvent.Final -> {
                live = ""
                when {
                    isStopping -> {
                        last += event.text
                        progress()
                    }
                    event.text.isBlank() -> Unit // a cough: the user may go on
                    else -> answer { it.onFinal(event.text) }
                }
            }
            // As Android's own recognizer ends when nobody speaks.
            SpeechEvent.Silence -> if (!isStopping) {
                end()
                answer { it.onError(SpeechErrors.SPEECH_TIMEOUT) }
            }
            SpeechEvent.Ended -> {
                val text = shown
                val lost = lost
                end()
                answer {
                    if (lost != null) it.onMicrophoneLost(lost)
                    it.onFinal(text)
                }
            }
            is SpeechEvent.Failed -> {
                val text = shown
                val lost = lost
                end()
                answer {
                    if (lost != null) it.onMicrophoneLost(lost)
                    if (text.isNotEmpty()) it.onPartial(text) // the words on the panel are kept
                    it.onError(code(event.why))
                }
            }
        }
    }

    private fun progress() {
        if (waiting.isNotEmpty()) return
        val to = listener ?: return
        if (shown.isNotEmpty()) to.onPartial(shown)
        to.onProgress()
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
        if (listening == null || isStopping) return
        isStopping = true
        microphone.finish() // and then the engine's, in drained()
    }

    /** The listening is over; its answers may still wait. */
    private fun end() {
        run++
        microphone.close()
        listening?.cancel()
        listening = null
        last.clear()
        live = ""
    }

    override fun cancel() {
        end()
        isStopping = false
        lost = null
        listener = null
        waiting.clear()
    }

    override fun close() = cancel()

    companion object {
        /** Loading a model and recognizing 20 s of speech, on a slow phone: one piece. Each one that is ready begins it anew. */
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
    /** All the languages there are models for now: a catalogue may bring more than the app came with (#997). */
    private val languages: () -> Collection<String>,
    private val own: () -> SpeechRecognition,
) : SpeechService {
    /** The models in use: another choice, or one removed, and the phone is asked again. */
    override val setup: Any get() = languages().mapNotNull { language -> modelFor(language)?.let { language to it.name } }

    private fun hasModel() = languages().any { modelFor(it) != null }

    private fun isOwn(source: SpeechSource, language: String) = source == SpeechSource.ON_DEVICE && modelFor(language) != null

    override fun available(source: SpeechSource) =
        phone.available(source) || source == SpeechSource.ON_DEVICE && hasModel()

    override fun askSupport(source: SpeechSource, language: String, answer: (SupportAnswer) -> Unit): (() -> Unit)? = when {
        isOwn(source, language) -> known(answer, language)
        phone.available(source) -> phone.askSupport(source, language, answer)
        else -> known(answer)
    }

    private fun known(answer: (SupportAnswer) -> Unit, vararg installed: String): () -> Unit {
        answer(SupportAnswer.Languages(SpeechLanguages(installed = installed.toList())))
        return {}
    }

    /** Own models are downloaded in the settings only (#997). */
    override fun download(source: SpeechSource, language: String, report: (DownloadReport) -> Unit) =
        !isOwn(source, language) && phone.download(source, language, report)

    override fun recognizer(source: SpeechSource, language: String) =
        if (isOwn(source, language)) Recognizer.Own else phone.recognizer(source, language)

    override fun open(source: SpeechSource): SpeechRecognition? = when {
        source != SpeechSource.ON_DEVICE || !hasModel() -> phone.open(source)
        else -> ByLanguage()
    }

    /** Which recognizer it is, only the language of [start] tells. */
    private inner class ByLanguage : SpeechRecognition {
        private var chosen: SpeechRecognition? = null

        override val finalMs: Long get() = chosen?.finalMs ?: super.finalMs
        override val tellsItsEnd: Boolean get() = chosen?.tellsItsEnd ?: super.tellsItsEnd
        override val waitsInSilence: Boolean get() = chosen?.waitsInSilence ?: super.waitsInSilence
        override val isOnlyWriting: Boolean get() = chosen?.isOnlyWriting ?: super.isOnlyWriting
        override val hasMore: Boolean get() = chosen?.hasMore ?: super.hasMore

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
}
