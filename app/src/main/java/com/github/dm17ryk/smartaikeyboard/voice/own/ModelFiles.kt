package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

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

    /** The lists of the models a catalogue described (#997), in place of those the app came with. */
    private val described = ConcurrentHashMap<String, List<Expected>>()

    /** [list] is what the files of the model [name] must be from now on; null: what the app came with. */
    fun use(name: String, list: List<Expected>?) {
        if (list == null) described.remove(name) else described[name] = list
    }

    private fun listOf(model: OwnModel): List<Expected> = described[model.name] ?: lists[model.name].orEmpty()

    /** Looks at the files of [model]; reads those that are new or changed, so off the main thread. */
    @Synchronized
    fun look(model: OwnModel): Found {
        val list = listOf(model).associateBy { it.name }
        val (there, missing) = model.files.partition { it.isFile }
        return Found(missing.map { it.name }, there.filterNot { isRight(it, list[it.name]) }.map { it.name })
    }

    /** Whether all files of [model] are there in the right size: quick, reads none of them. [asShipped]: as the app came with it, whatever is described now. */
    fun isThere(model: OwnModel, asShipped: Boolean = false): Boolean {
        val sizes = (if (asShipped) lists[model.name].orEmpty() else listOf(model)).associate { it.name to it.size }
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
        const val TINY = "tinyasr-en-ru-uk"
        const val TINY_HEBREW = "tinyasr-he"

        @Suppress("MaxLineLength")
        val KNOWN = mapOf(
            GIGAAM to listOf(
                Expected("encoder.int8.onnx", 240_077_125, "fb46dc31e87e4984dae9a2505dceb2cb9bf7b45dc12992dd09425dc0a773ce9d"),
                Expected("decoder.onnx", 4_600_143, "af4b2b18119edd8886f7f1707e425fdf6d33b04fecee10694946c097b75073d2"),
                Expected("joiner.onnx", 2_712_927, "5dd00da87105cefba92ee239a04d6e1fdb8b22c3e8240223aa435da732828aee"),
                Expected("tokens.txt", 9_982, "4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923"),
                Expected("silero_vad.int8.onnx", 212_860, "c36d490aff5ab924ca6c7aeec4d8f6bd3d22db6fa17611b9c5b17eae58ac3a20"),
            ),
            TINY to listOf(
                Expected("en-ru-uk.tzf", 38_257_705, "78ab8bfdf294829dcc804ec9403283bb9ce4e69483ea59812c49ea5934b7ee69"),
                Expected("silero_vad.onnx", 2_204_103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"),
            ),
            TINY_HEBREW to listOf(
                Expected("he.tzf", 42_249_722, "5e31c234cc34fa53237b0064ddf077f2d82379948b7897390817b63c9e6e02bf"),
                Expected("silero_vad.onnx", 2_204_103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"),
            ),
        )
    }
}
