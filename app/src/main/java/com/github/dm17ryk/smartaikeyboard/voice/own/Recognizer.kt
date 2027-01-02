package com.github.dm17ryk.smartaikeyboard.voice.own

/**
 * The models as [OwnSpeech] uses them; [SherpaLoader] and [TinyLoader] have the real ones, the tests have their own.
 * All of it is called on one thread.
 */
internal interface ModelLoader {
    /** Whether the library that runs [model] is there. May take a moment the first time. */
    fun hasLibrary(model: OwnModel): Boolean

    /** Loads [model]; throws when it cannot. */
    fun load(model: OwnModel): LoadedModel
}

/** Each model by the library its files are for. */
internal class EachByItsLibrary(private val sherpa: ModelLoader, private val tiny: ModelLoader) : ModelLoader {
    private fun of(model: OwnModel) = when (model.parts) {
        is OwnModel.Parts.Sherpa -> sherpa
        is OwnModel.Parts.Tiny -> tiny
    }

    override fun hasLibrary(model: OwnModel) = of(model).hasLibrary(model)

    override fun load(model: OwnModel) = of(model).load(model)
}

internal sealed interface LoadedModel {
    fun release()
}

/** A model with live text (#1198). It can work after a pause as well, for a phone that is too slow for live text. */
internal interface LiveModel : PauseModel {
    fun open(language: String, hints: Hints): LiveStream
}

internal interface LiveStream {
    /** Recognizes the next samples and answers the text of the piece so far. */
    fun accept(samples: FloatArray): String

    /** Whether the speaker made a pause after some text. */
    fun isPause(): Boolean

    /** No more sound comes: the whole text of the piece. Only [next] and [release] may follow. */
    fun finish(): String

    /** Forgets the piece; the next one begins. */
    fun next()

    fun release()
}

/** A model that recognizes a whole piece of speech, and the detector that finds the pieces. */
internal interface PauseModel : LoadedModel {
    val detector: SpeechDetector

    /** The text of a piece in [language] ("ru"); the model may prefer the user's words of [hints]. */
    fun recognize(samples: FloatArray, language: String, hints: Hints): String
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
