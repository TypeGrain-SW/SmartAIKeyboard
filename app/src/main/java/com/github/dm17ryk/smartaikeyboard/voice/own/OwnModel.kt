package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File

/**
 * A speech model of Typegrain's own recognition (#998), as files on the phone; [ModelFiles] checks them.
 */
data class OwnModel(
    /** Two models with one name are the same model: it is not loaded again. */
    val name: String,
    val kind: Kind,
    val parts: Parts,
    /** What the loaded model takes at its most, in MB, as measured on a PC. */
    val memoryMb: Int,
    /** The least memory of a phone that may use it, in MB, as Android reports it. */
    val phoneMb: Int,
    /**
     * Also for the phones that Android counts among those with little memory (ActivityManager.isLowRamDevice). Phones
     * sold with 2 GB are among them, so for a model made for these phones only [phoneMb] counts.
     */
    val isLight: Boolean = false,
) {
    enum class Kind {
        /** Tells the text while the user speaks. */
        LIVE,

        /** Recognizes a whole piece of speech, when a pause ends it. */
        AFTER_PAUSE,
    }

    /** The files of a model; they say which library runs it. */
    sealed interface Parts {
        val files: List<File>

        /** For sherpa-onnx ([SherpaLoader]), with the speech detector (Silero). */
        data class Sherpa(val encoder: File, val decoder: File, val joiner: File, val tokens: File, val detector: File) : Parts {
            override val files get() = listOf(encoder, decoder, joiner, tokens, detector)
        }

        /** For TinyASR ([TinyLoader]), with the speech detector (Silero); both unpacked. */
        data class Tiny(
            val recognizer: File,
            val detector: File,
            /** Live text with less work: the newest sentence is recognized again less often. */
            val isSparing: Boolean = false,
        ) : Parts {
            override val files get() = listOf(recognizer, detector)
        }
    }

    val files: List<File> get() = parts.files

    companion object {
        /** GigaAM v4 for Russian and English, with the files of its package and the detector in [dir]. */
        fun gigaAm(
            dir: File,
            detector: File = File(dir, "silero_vad.int8.onnx"),
            name: String = ModelFiles.GIGAAM,
            memoryMb: Int = GIGAAM_MEMORY_MB,
            phoneMb: Int = GIGAAM_PHONE_MB,
        ) = OwnModel(
            name = name, kind = Kind.AFTER_PAUSE,
            parts = Parts.Sherpa(
                encoder = File(dir, "encoder.int8.onnx"), decoder = File(dir, "decoder.onnx"),
                joiner = File(dir, "joiner.onnx"), tokens = File(dir, "tokens.txt"), detector = detector,
            ),
            memoryMb = memoryMb, phoneMb = phoneMb,
        )

        /** TinyASR's model for English, Russian and Ukrainian (#1198), in [dir]. */
        fun tiny(dir: File) = tiny(ModelFiles.TINY, dir, "en-ru-uk.tzf", memoryMb = TINY_MEMORY_MB)

        /**
         * TinyASR's model for Hebrew (#1198), in [dir]. It is twice as large as the other: on a fast phone live text took
         * 0.60 to 0.76 s of work per second of speech, and 0.44 to 0.57 s in the sparing way.
         */
        fun tinyHebrew(dir: File) =
            tiny(ModelFiles.TINY_HEBREW, dir, "he.tzf", memoryMb = TINY_HEBREW_MEMORY_MB, isSparing = true)

        /** A TinyASR model in [dir] with its file [recognizer]. */
        fun tiny(
            name: String,
            dir: File,
            recognizer: String,
            memoryMb: Int,
            isSparing: Boolean = false,
            phoneMb: Int = TINY_PHONE_MB,
        ) = OwnModel(
            name = name, kind = Kind.LIVE,
            parts = Parts.Tiny(File(dir, recognizer), File(dir, "silero_vad.onnx"), isSparing),
            memoryMb = memoryMb,
            // A phone sold with 2 GB reports about 1,800 MB. On a phone the whole process took 80 to 110 MB with one
            // of these models, a fifth of GigaAM, so such a phone can hold it beside the app the user writes in.
            phoneMb = phoneMb, isLight = true,
        )

        const val GIGAAM_MEMORY_MB = 460
        const val GIGAAM_PHONE_MB = 3_000
        const val TINY_MEMORY_MB = 90
        const val TINY_HEBREW_MEMORY_MB = 125
        const val TINY_PHONE_MB = 1_500
    }
}
