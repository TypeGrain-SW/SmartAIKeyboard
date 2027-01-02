package com.github.dm17ryk.smartaikeyboard.voice

/**
 * The phone's speech recognition (#53, #946), as the rest of the app sees it: [AndroidSpeechService] on a
 * phone, a fake in the tests. Everything is called, and answers, on the main thread.
 */
interface SpeechService {
    /**
     * What the answers depend on apart from the phone, like the engine the user chose (#999): with another value than
     * before, what the recognizers said is out of date.
     */
    val setup: Any get() = Unit

    /** This phone has [source] at all; asked each time, since the user can install or switch off a speech service. */
    fun available(source: SpeechSource): Boolean

    /**
     * Asks [source] which languages it has. [answer] may be called more than once, with an error first and
     * the real answer later, or with the same answer twice ([SpeechSupportCheck] sorts that out). Returns
     * what ends the question and lets go of the recognizer, or null when this phone cannot be asked (before
     * Android 13, or no such recognizer).
     */
    fun askSupport(source: SpeechSource, language: String, answer: (SupportAnswer) -> Unit): (() -> Unit)?

    /** Who listens when [source] is opened for [language] (#1222): for the panel and the debug log. */
    fun recognizer(source: SpeechSource, language: String): Recognizer = Recognizer.Phone()

    /** A recognizer of [source], or null when this phone has none. Must be [SpeechRecognition.close]d. */
    fun open(source: SpeechSource): SpeechRecognition?

    /**
     * Asks [source] to download [language] to this phone; false when it cannot be asked to. Android may ask the user
     * first, and wait for a network: only [report] tells that it runs, and an Android before 14 never tells.
     */
    fun download(source: SpeechSource, language: String, report: (DownloadReport) -> Unit): Boolean
}

/** Which of the phone's recognizers. */
enum class SpeechSource(val logName: String) {
    /** The on-device recognizer (Android 12+): the audio does not leave the phone. */
    ON_DEVICE("on_device"),

    /**
     * The speech service set as the phone's default. It may send the audio to its servers without telling,
     * so it counts as online, always: it is used only with the user's consent.
     */
    DEFAULT("default"),
}

/** Who turns the speech into text (#1222). */
sealed interface Recognizer {
    /** Its name in the debug log: a fixed one or an app's package, never anything of the user's. */
    val logName: String

    /** Typegrain's own recognition. */
    data object Own : Recognizer {
        override val logName = "typegrain"
    }

    /** The phone's: the app [app] ("com.google.android.tts"), which Android calls [label] ("Google"); null where Android does not tell. */
    data class Phone(val app: String? = null, val label: String? = null) : Recognizer {
        override val logName get() = app ?: "unknown"
    }
}

/** One answer to [SpeechService.askSupport]. */
sealed interface SupportAnswer {
    data class Languages(val languages: SpeechLanguages) : SupportAnswer

    /** An error, by Android's number; the real answer may still come after it (error 14, #53). */
    data class Failed(val code: Int) : SupportAnswer
}

/** The languages one recognizer reports, as BCP 47 tags ("en-US"). */
data class SpeechLanguages(
    /** Ready to use on this phone, without the internet. */
    val installed: List<String> = emptyList(),
    /** Being downloaded, or about to be. */
    val pending: List<String> = emptyList(),
    /** Can be downloaded to this phone. */
    val downloadable: List<String> = emptyList(),
    /** Recognized online. Empty may also mean that the service does not report them. */
    val online: List<String> = emptyList(),
)

/** One recognizer; it listens to one utterance at a time. */
interface SpeechRecognition {
    /** Starts listening for [language] (a BCP 47 tag); [listener] hears about this utterance only. */
    fun start(language: String, listener: Listener)

    /** Stops listening; what was said so far is still recognized. */
    fun stop()

    /** Drops the utterance: nothing of it should come any more. */
    fun cancel()

    /** Lets go of the recognizer; nothing works after it. */
    fun close()

    /** How long the last text may take after [stop]. */
    val finalMs: Long get() = VoiceSession.FINAL_MS

    /** It always tells when all is written after [stop]: when it does not in time, words are missing. */
    val tellsItsEnd: Boolean get() = false

    /** It waits long enough for the next sentence by itself: when it says that nobody speaks, that is the end. */
    val waitsInSilence: Boolean get() = false

    /** The microphone is off, and only what it heard before is still told. */
    val isOnlyWriting: Boolean get() = false

    /** Something it heard is not told yet: it waits for the next [start], or is being recognized. */
    val hasMore: Boolean get() = false

    interface Listener {
        /** The microphone is open: the user may speak. */
        fun onReady()

        /** How loud it is now, in the recognizer's own scale; some never tell. */
        fun onLevel(db: Float) = Unit

        /** The recognizer says that somebody began to speak. */
        fun onSpeechBegan() = Unit

        /** What was understood so far; it may still change. */
        fun onPartial(text: String)

        /** Something more was done of what is still to be written after the microphone went off. */
        fun onProgress() = Unit

        /** The microphone is gone, for the reason [code] ([SpeechErrors]); what it heard before is still told. */
        fun onMicrophoneLost(code: Int) = Unit

        /** The utterance as understood in the end; blank when nothing was. */
        fun onFinal(text: String)

        /** The utterance ended with an error, by Android's number ([SpeechErrors]). */
        fun onError(code: Int)
    }
}

/** What is heard of a language asked for ([SpeechService.download]). */
enum class DownloadReport {
    /** It is coming in. */
    RUNNING,

    /** It is on the phone. */
    DONE,

    /** It did not come: the user said no, or it went wrong. */
    FAILED,
}
