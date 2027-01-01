package com.github.dm17ryk.smartaikeyboard.voice

/** Why listening ended without the user ending it, as far as the user can do something about it. */
enum class SpeechError {
    /** Nothing was said, or nothing of it was understood. */
    NOTHING_HEARD,
    /** The phone's recognizer got sound and gave no word back, more than once in a row (#1222). */
    NOT_ANSWERING,
    NO_NETWORK,
    /** The recognizer does not have this language. */
    LANGUAGE_NOT_SUPPORTED,
    /** It has the language, but not on this phone now: to be downloaded first. */
    LANGUAGE_NOT_DOWNLOADED,
    NO_PERMISSION,
    /** The microphone could not be used; another app may hold it. */
    MICROPHONE,
    /** The recognizer is busy, with another app for example, or was asked too often. */
    BUSY,
    /** This phone has no such recognizer. */
    NO_RECOGNIZER,
    /** What was ready is written, but not all that was said (#1222). */
    CUT_SHORT,
    /** Anything else: the speech service failed, or did not answer. */
    SERVICE,
}

/**
 * The numbers of Android's `SpeechRecognizer.ERROR_*`, named here so that the rules around them are plain
 * code. The numbers from 10 on came with Android 12 (15: Android 14); an older phone, whose
 * recognizer is an app of its own, may still send them, so none is tied to a version.
 */
object SpeechErrors {
    const val NETWORK_TIMEOUT = 1
    const val NETWORK = 2
    const val AUDIO = 3
    const val SERVER = 4
    const val CLIENT = 5
    const val SPEECH_TIMEOUT = 6
    const val NO_MATCH = 7
    const val RECOGNIZER_BUSY = 8
    const val INSUFFICIENT_PERMISSIONS = 9
    const val TOO_MANY_REQUESTS = 10
    const val SERVER_DISCONNECTED = 11
    const val LANGUAGE_NOT_SUPPORTED = 12
    const val LANGUAGE_UNAVAILABLE = 13
    const val CANNOT_CHECK_SUPPORT = 14

    fun of(code: Int): SpeechError = when (code) {
        NETWORK_TIMEOUT, NETWORK -> SpeechError.NO_NETWORK
        AUDIO -> SpeechError.MICROPHONE
        SPEECH_TIMEOUT, NO_MATCH -> SpeechError.NOTHING_HEARD
        RECOGNIZER_BUSY, TOO_MANY_REQUESTS -> SpeechError.BUSY
        INSUFFICIENT_PERMISSIONS -> SpeechError.NO_PERMISSION
        LANGUAGE_NOT_SUPPORTED -> SpeechError.LANGUAGE_NOT_SUPPORTED
        LANGUAGE_UNAVAILABLE -> SpeechError.LANGUAGE_NOT_DOWNLOADED
        else -> SpeechError.SERVICE // SERVER, CLIENT, SERVER_DISCONNECTED, CANNOT_CHECK_SUPPORT and new ones
    }
}

/** Runs something later on the main thread; the tests bring their own clock. */
interface VoiceTimer {
    /** Runs [task] after [delayMs]; the result takes it back. */
    fun after(delayMs: Long, task: () -> Unit): () -> Unit

    /** Milliseconds since some moment, for the times in the debug log. */
    fun now(): Long
}
