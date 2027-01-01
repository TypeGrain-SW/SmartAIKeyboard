package com.github.dm17ryk.smartaikeyboard.voice.own

/**
 * TinyASR's library (#1198), as [NativeTinyAsr] has it; the tests have their own. What it made has an id above 0; 0 and
 * null mean that it did not work. A wrong or freed id is such a failure too, never a crash.
 */
internal interface TinyAsr {
    /** Loads a model (.tzf) and the speech detector, from their paths. */
    fun load(recognizer: String, detector: String): Long

    /** A whole piece of speech in [language], one that [model] has; the search prefers [words]. */
    fun openRecording(model: Long, language: String, words: List<String>): Long

    /** The text of [samples]; null as well when [recording] was freed meanwhile. */
    fun recognize(recording: Long, samples: FloatArray): String?

    fun openDetector(model: Long): Long

    /** How sure it is, 0 to 1, that the next [SpeechDetector.WINDOW] samples are speech; less than 0: it did not work. */
    fun speech(detector: Long, window: FloatArray): Float

    /** From any thread, at any time: work with it that still runs goes on with no harm, or stops early. */
    fun free(id: Long)
}

/** The light models (#1198), by TinyASR. [library] says whether its native part is loaded: [asr] is made only then. */
internal class TinyLoader(private val library: () -> Boolean, private val asr: () -> TinyAsr = { NativeTinyAsr }) : ModelLoader {
    override fun hasLibrary(model: OwnModel) = library()

    override fun load(model: OwnModel): LoadedModel {
        check(model.kind == OwnModel.Kind.AFTER_PAUSE) { "no live text yet" }
        val parts = model.parts as OwnModel.Parts.Tiny
        val asr = asr()
        return TinyPauseModel(asr, made(asr.load(parts.recognizer.path, parts.detector.path)))
    }
}

/** The id of something that was made; the message names no file and no text. */
private fun made(id: Long): Long = id.also { check(it > 0) { "TinyASR could not do it" } }

private class TinyPauseModel(private val asr: TinyAsr, private val model: Long) : PauseModel {
    override val detector = object : SpeechDetector {
        private var id = 0L

        override fun speech(window: FloatArray): Float {
            if (id == 0L) id = made(asr.openDetector(model))
            return asr.speech(id, window).also { check(it >= 0) { "TinyASR could not listen" } }
        }

        override fun reset() {
            if (id != 0L) asr.free(id)
            id = 0
        }
    }

    override fun recognize(samples: FloatArray, language: String, hints: Hints): String {
        val recording = made(asr.openRecording(model, language, hints.words))
        try {
            return checkNotNull(asr.recognize(recording, samples)) { "TinyASR could not recognize" }
        } finally {
            asr.free(recording)
        }
    }

    override fun release() {
        detector.reset()
        asr.free(model)
    }
}

/**
 * The native part, libtypegrain_tinyasr.so from native/tinyasr. SpeechLibrary.light loads it: use this only after it
 * answered READY. Texts cross as UTF-8 bytes, as JNI's own strings have another encoding.
 */
internal object NativeTinyAsr : TinyAsr {
    override fun load(recognizer: String, detector: String) = load0(recognizer.toByteArray(), detector.toByteArray())

    override fun openRecording(model: Long, language: String, words: List<String>) =
        openRecording0(model, language.toByteArray(), words.joinToString("\n").toByteArray())

    override fun recognize(recording: Long, samples: FloatArray) = recognize0(recording, samples)?.decodeToString()

    override fun openDetector(model: Long) = openDetector0(model)

    override fun speech(detector: Long, window: FloatArray) = speech0(detector, window)

    override fun free(id: Long) = free0(id)

    private external fun load0(recognizer: ByteArray, detector: ByteArray): Long
    private external fun openRecording0(model: Long, language: ByteArray, words: ByteArray): Long
    private external fun recognize0(recording: Long, samples: FloatArray): ByteArray?
    private external fun openDetector0(model: Long): Long
    private external fun speech0(detector: Long, window: FloatArray): Float
    private external fun free0(id: Long)
}
