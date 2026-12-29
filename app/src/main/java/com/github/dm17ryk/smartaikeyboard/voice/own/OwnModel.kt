package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File

/**
 * A speech model of Typegrain's own recognition (#998), as files on the phone. Who puts them there checks
 * them (#999): the library ends the whole process on some broken files, so only whole ones may come here.
 */
data class OwnModel(
    /** Two models with one name are the same model: it is not loaded again. */
    val name: String,
    val kind: Kind,
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File,
    /** The speech detector (Silero), for [Kind.AFTER_PAUSE] only. */
    val detector: File? = null,
    /** The pieces of words with their scores, for hints in the search; null when the model takes none. */
    val pieces: File? = null,
    /** What the loaded model takes at its most, in MB, as measured on a PC. */
    val memoryMb: Int,
    /** The least memory of a phone that may use it, in MB, as Android reports it. */
    val phoneMb: Int,
) {
    enum class Kind {
        /** Tells the text while the user speaks. */
        LIVE,

        /** Recognizes a whole piece of speech, when a pause ends it. */
        AFTER_PAUSE,
    }

    val files: List<File> get() = listOfNotNull(encoder, decoder, joiner, tokens, detector, pieces)

    companion object {
        /** GigaAM v4 for Russian and English, with the files of its package and the detector in [dir]. */
        fun gigaAm(dir: File, detector: File = File(dir, "silero_vad.int8.onnx")) = OwnModel(
            name = "gigaam-v4", kind = Kind.AFTER_PAUSE,
            encoder = File(dir, "encoder.int8.onnx"), decoder = File(dir, "decoder.onnx"),
            joiner = File(dir, "joiner.onnx"), tokens = File(dir, "tokens.txt"), detector = detector,
            memoryMb = 460, phoneMb = 3_000,
        )

        /** The Hebrew Zipformer2, with the files of its package and [pieces] in [dir]. */
        fun hebrew(dir: File, pieces: File = File(dir, "bpe.vocab")) = OwnModel(
            name = "zipformer2-he", kind = Kind.LIVE,
            encoder = File(dir, "encoder.int8.onnx"), decoder = File(dir, "decoder.int8.onnx"),
            joiner = File(dir, "joiner.int8.onnx"), tokens = File(dir, "tokens.txt"), pieces = pieces,
            memoryMb = 210, phoneMb = 2_000,
        )
    }
}
