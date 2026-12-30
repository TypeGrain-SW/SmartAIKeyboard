package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The files each model must have (#998), by size and SHA-256: the library ends the whole process on some broken
 * files, so nothing else is ever given to it. tools/own_speech/push_models.ps1 reads this list too: keep each
 * file on one line.
 */
internal class ModelFiles(private val lists: Map<String, List<Expected>> = KNOWN) {
    data class Expected(val name: String, val size: Long, val sha256: String)

    /** What is wrong with a model's files; both empty when they are right. */
    data class Found(val missing: List<String>, val wrong: List<String>) {
        val refusal: Refusal?
            get() = when {
                missing.isNotEmpty() -> Refusal.NO_MODEL
                wrong.isNotEmpty() -> Refusal.WRONG_FILES
                else -> null
            }
    }

    /** Files read before and found right, with their size and time then: 240 MB are not read again for each use. */
    private val right = HashMap<File, Pair<Long, Long>>()

    /** Looks at the files of [model]; reads those that are new or changed, so off the main thread. */
    @Synchronized
    fun look(model: OwnModel): Found {
        val list = lists[model.name].orEmpty().associateBy { it.name }
        val (there, missing) = model.files.partition { it.isFile }
        return Found(missing.map { it.name }, there.filterNot { isRight(it, list[it.name]) }.map { it.name })
    }

    /** Whether all files of [model] are there in the right size: quick, reads none of them. */
    fun isThere(model: OwnModel): Boolean {
        val sizes = lists[model.name].orEmpty().associate { it.name to it.size }
        return model.files.all { it.isFile && it.length() == sizes[it.name] }
    }

    private fun isRight(file: File, expected: Expected?): Boolean {
        if (expected == null || file.length() != expected.size) return false
        val now = file.length() to file.lastModified()
        if (right[file] == now) return true
        if (sha256(file) != expected.sha256) return false
        right[file] = now
        return true
    }

    private fun sha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val count = from.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: IOException) {
        null
    }

    companion object {
        /** The folder of the models, in the app's private folder that no backup takes, next to the language packs. */
        const val DIR = "own_speech"

        const val GIGAAM = "gigaam-v4"
        const val HEBREW = "zipformer2-he"

        @Suppress("MaxLineLength")
        val KNOWN = mapOf(
            GIGAAM to listOf(
                Expected("encoder.int8.onnx", 240_077_125, "fb46dc31e87e4984dae9a2505dceb2cb9bf7b45dc12992dd09425dc0a773ce9d"),
                Expected("decoder.onnx", 4_600_143, "af4b2b18119edd8886f7f1707e425fdf6d33b04fecee10694946c097b75073d2"),
                Expected("joiner.onnx", 2_712_927, "5dd00da87105cefba92ee239a04d6e1fdb8b22c3e8240223aa435da732828aee"),
                Expected("tokens.txt", 9_982, "4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923"),
                Expected("silero_vad.int8.onnx", 212_860, "c36d490aff5ab924ca6c7aeec4d8f6bd3d22db6fa17611b9c5b17eae58ac3a20"),
            ),
            HEBREW to listOf(
                Expected("encoder.int8.onnx", 70_478_964, "6c6febcb74a09435315a1d872a6539f6e7fc2c333533f14c74edc0e85c49ffcd"),
                Expected("decoder.int8.onnx", 1_049_105, "feb03e7c8aa761593a9284a6fa1e91259be3702de75f630062256c1a59c5a906"),
                Expected("joiner.int8.onnx", 771_805, "1d2c6d8e6dabc5eb52de52e95718e9bdfbffbfe7ead3808fb5ffd74e83bd9cae"),
                Expected("tokens.txt", 17_086, "e4ebb5e72a6aeef47437a55fa2308ebbedb7c51c557de7a89bf965c23ea9af4a"),
                Expected("bpe.vocab", 39_121, "9e6534080d66310a383c77dde1fa26e04c1c53162a7de734b559181a1d4a422e"),
            ),
        )
    }
}
