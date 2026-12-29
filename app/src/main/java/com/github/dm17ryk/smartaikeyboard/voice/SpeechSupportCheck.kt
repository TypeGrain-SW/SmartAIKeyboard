package com.github.dm17ryk.smartaikeyboard.voice

/** What is known of the languages of one recognizer of this phone. */
sealed interface SpeechSupport {
    /** The phone has no such recognizer. */
    data object None : SpeechSupport

    /** There is one, but it does not say what it has (before Android 13, an error, no answer): only trying tells. */
    data object Unknown : SpeechSupport

    data class Known(val languages: SpeechLanguages) : SpeechSupport
}

/**
 * Asks a recognizer of this phone for its languages (#946). A service may answer with an error first and
 * with its languages a moment later, and may answer twice (seen on a Samsung phone with Android 17, #53), so:
 * an error alone says nothing until [WAIT_MS] are up, and after the languages the question stays open for
 * [SECOND_ANSWER_MS], in case the next answer has more to say.
 */
class SpeechSupportCheck(private val service: SpeechService, private val timer: VoiceTimer) {
    /**
     * Calls [onSupport] with what [source] has, for [language] (a BCP 47 tag) and all others: once, or again
     * when a later answer differs. The result ends the question: [onSupport] is not called after it.
     */
    fun ask(source: SpeechSource, language: String, onSupport: (SpeechSupport) -> Unit): () -> Unit {
        if (!service.available(source)) {
            onSupport(SpeechSupport.None)
            return {}
        }
        val question = Question(onSupport)
        question.begin(source, language)
        return question::end
    }

    private inner class Question(private val onSupport: (SpeechSupport) -> Unit) {
        private var told: SpeechSupport? = null
        private var ended = false
        private var release: (() -> Unit)? = null
        private var stopTimer: () -> Unit = {}

        fun begin(source: SpeechSource, language: String) {
            // The timer first: an answer may come before askSupport returns.
            stopTimer = timer.after(WAIT_MS) {
                end()
                tell(SpeechSupport.Unknown)
            }
            val asked = service.askSupport(source, language, ::answered)
            release = asked
            when {
                ended -> letGo() // ended by its own answer's receiver meanwhile
                asked == null && told == null -> {
                    end()
                    tell(SpeechSupport.Unknown)
                }
            }
        }

        private fun answered(answer: SupportAnswer) {
            if (ended || answer !is SupportAnswer.Languages) return // an error: the languages may still come
            if (told == null) {
                stopTimer()
                stopTimer = timer.after(SECOND_ANSWER_MS, ::end)
            }
            tell(SpeechSupport.Known(answer.languages))
        }

        private fun tell(support: SpeechSupport) {
            if (support == told) return
            told = support
            onSupport(support)
        }

        fun end() {
            if (ended) return
            ended = true
            stopTimer()
            letGo()
        }

        private fun letGo() {
            release?.invoke()
            release = null
        }
    }

    companion object {
        /** How long the languages are waited for, an error in between or not. */
        const val WAIT_MS = 5_000L

        /** How long a second answer is waited for after the first. */
        const val SECOND_ANSWER_MS = 1_500L
    }
}
