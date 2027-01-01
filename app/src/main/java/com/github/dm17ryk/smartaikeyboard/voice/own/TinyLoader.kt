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

    /** Live text of speech in [language]; [isSparing] as in [OwnModel.Parts.Tiny]. */
    fun openLive(model: Long, language: String, words: List<String>, isSparing: Boolean): Long

    /** What the next [samples] change; null when it did not work. */
    fun push(live: Long, samples: FloatArray): LiveChange?

    /** No more sound comes: what is left becomes final. */
    fun finish(live: Long): LiveChange?

    fun openDetector(model: Long): Long

    /** How sure it is, 0 to 1, that the next [SpeechDetector.WINDOW] samples are speech; less than 0: it did not work. */
    fun speech(detector: Long, window: FloatArray): Float

    /** From any thread, at any time: work with it that still runs goes on with no harm, or stops early. */
    fun free(id: Long)
}

/** What more sound changed in the live text. No data class: its text would be in toString. */
internal class LiveChange(
    /** Words that are final now, to be put after the earlier ones, with the spaces before them. */
    val fixed: String,
    /** All words that may still change, in place of the earlier ones; null when they are the same. */
    val open: String?,
)

/** The light models (#1198), by TinyASR. [library] says whether its native part is loaded: [asr] is made only then. */
internal class TinyLoader(private val library: () -> Boolean, private val asr: () -> TinyAsr = { NativeTinyAsr }) : ModelLoader {
    override fun hasLibrary(model: OwnModel) = library()

    override fun load(model: OwnModel): LoadedModel {
        val parts = model.parts as OwnModel.Parts.Tiny
        val asr = asr()
        return TinyModel(asr, made(asr.load(parts.recognizer.path, parts.detector.path)), parts.isSparing)
    }
}

/** The id of something that was made; the message names no file and no text. */
private fun made(id: Long): Long = id.also { check(it > 0) { "TinyASR could not do it" } }

/** One model in memory for both ways: live text, and whole pieces. */
private class TinyModel(private val asr: TinyAsr, private val model: Long, private val isSparing: Boolean) : LiveModel {
    override fun open(language: String, hints: Hints): LiveStream =
        TinyLiveStream(asr, made(asr.openLive(model, language, hints.words, isSparing)))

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
 * TinyASR fixes a sentence when a pause ends it, or when the next one follows it; the words after it stay open. So a
 * piece is over when it has fixed words and no open ones.
 */
private class TinyLiveStream(private val asr: TinyAsr, private val live: Long) : LiveStream {
    private var fixed = ""
    private var open = ""

    /** Samples since all the words were taken back; null while there are some, or were none. */
    private var without: Int? = null

    override fun accept(samples: FloatArray): String {
        val before = open
        take(asr.push(live, samples))
        when {
            open.isNotBlank() || fixed.isNotBlank() -> without = null
            before.isNotBlank() -> without = 0
            else -> without = without?.plus(samples.size)
        }
        return (fixed + open).trim()
    }

    private fun take(change: LiveChange?) {
        checkNotNull(change) { "TinyASR could not go on" }
        fixed += change.fixed
        change.open?.let { open = it }
    }

    /** Words taken back for long will not come again: without this the piece would have no end. */
    override fun isPause() = open.isBlank() && (fixed.isNotBlank() || (without ?: 0) >= SAMPLE_RATE)

    override fun finish(): String {
        take(asr.finish(live))
        open = ""
        return fixed.trim()
    }

    override fun next() {
        fixed = ""
        open = ""
        without = null
    }

    override fun release() = asr.free(live)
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

    override fun openLive(model: Long, language: String, words: List<String>, isSparing: Boolean) =
        openLive0(model, language.toByteArray(), words.joinToString("\n").toByteArray(), isSparing)

    override fun push(live: Long, samples: FloatArray) = push0(live, samples)?.let(::change)

    override fun finish(live: Long) = finish0(live)?.let(::change)

    /** The fixed words; then, only if the open ones are others now, a zero byte and those. */
    internal fun change(bytes: ByteArray): LiveChange {
        val end = bytes.indexOf(0)
        if (end < 0) return LiveChange(bytes.decodeToString(), null)
        return LiveChange(bytes.decodeToString(0, end), bytes.decodeToString(end + 1))
    }

    override fun openDetector(model: Long) = openDetector0(model)

    override fun speech(detector: Long, window: FloatArray) = speech0(detector, window)

    override fun free(id: Long) = free0(id)

    private external fun load0(recognizer: ByteArray, detector: ByteArray): Long
    private external fun openRecording0(model: Long, language: ByteArray, words: ByteArray): Long
    private external fun recognize0(recording: Long, samples: FloatArray): ByteArray?
    private external fun openLive0(model: Long, language: ByteArray, words: ByteArray, lowCpu: Boolean): Long
    private external fun push0(live: Long, samples: FloatArray): ByteArray?
    private external fun finish0(live: Long): ByteArray?
    private external fun openDetector0(model: Long): Long
    private external fun speech0(detector: Long, window: FloatArray): Float
    private external fun free0(id: Long)
}
