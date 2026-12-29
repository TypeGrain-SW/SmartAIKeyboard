package com.github.dm17ryk.smartaikeyboard.voice.own

/**
 * The models as [OwnSpeech] uses them; [SherpaLoader] has the real ones, the tests have their own.
 * All of it is called on one thread.
 */
internal interface ModelLoader {
    /** Whether the library is there. May take a moment the first time. */
    fun hasLibrary(): Boolean

    /** Loads [model]; throws when it cannot. */
    fun load(model: OwnModel): LoadedModel
}

internal sealed interface LoadedModel {
    fun release()
}

/** A model with live text. */
internal interface LiveModel : LoadedModel {
    fun open(hints: Hints): LiveStream
}

internal interface LiveStream {
    /** Recognizes the next samples and answers the text of the piece so far. */
    fun accept(samples: FloatArray): String

    /** Whether the speaker made a pause after some text. */
    fun isPause(): Boolean

    /** Forgets the piece; the next one begins. */
    fun next()

    fun release()
}

/** A model that recognizes a whole piece of speech, and the detector that finds the pieces. */
internal interface PauseModel : LoadedModel {
    val detector: SpeechDetector

    fun recognize(samples: FloatArray): String
}

internal interface SpeechDetector {
    /** How sure it is, 0 to 1, that the next [WINDOW] samples are speech. */
    fun speech(window: FloatArray): Float

    /** Forgets what it has heard. */
    fun reset()

    companion object {
        const val WINDOW = 512
    }
}
