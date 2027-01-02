package com.github.dm17ryk.smartaikeyboard.engine.pack

/**
 * One speech model of the signed catalogue (#997): all this app has to know to offer, install and run it, so a new
 * model of a known [Engine] needs no new app. `tools/packs/catalog.py` makes it from the model.json in its zip.
 */
data class SpeechEntry(
    /** Safe in a file name: its folder on the phone. */
    val id: String,
    /** Higher for other files under the same id: the zip's name has it, and a published zip never changes. */
    val version: Int,
    val engine: Engine,
    val languages: List<String>,
    val name: String,
    val license: String,
    val author: String,
    /** What the loaded model takes at its most, and the least memory of a phone that may use it, in MB. */
    val memoryMb: Int,
    val phoneMb: Int,
    /** The text comes while the user speaks. */
    val live: Boolean,
    val punctuation: Boolean,
    /** TinyASR only: live text with less work. */
    val sparing: Boolean,
    /** The zip. */
    val size: Long,
    val sha256: String,
    val urls: List<String>,
    /** The files in the zip, by name, each with its size and SHA-256. */
    val files: Map<String, PackFile>,
    /** The entry as the catalogue has it, to keep beside the installed files. */
    val raw: Map<String, Any?>,
) {
    /** The libraries the app can run a model with, and the files each takes. */
    enum class Engine(val id: String) {
        NEMO_TRANSDUCER("nemo-transducer"),
        TINYASR("tinyasr"),
        ;

        /** Whether [names] are exactly what a model of this kind is made of, the licence text included. */
        fun takes(names: Set<String>): Boolean {
            val rest = names - LICENSE_FILE
            if (LICENSE_FILE !in names) return false
            return when (this) {
                NEMO_TRANSDUCER -> rest == setOf("encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "silero_vad.int8.onnx")
                TINYASR -> rest.size == 2 && "silero_vad.onnx" in rest && rest.count { TINY_FILE.matches(it) } == 1
            }
        }
    }

    /** The unpacked files. */
    val unpacked: Long get() = files.values.sumOf { it.bytes }

    companion object {
        const val KIND = "speech"
        const val LICENSE_FILE = "LICENSE.txt"

        /** The most a model's zip may have, and its files together. GitHub takes at most 2 GB a file. */
        const val MAX_ZIP_BYTES = 1L shl 30
        const val MAX_UNPACKED_BYTES = 2L shl 30

        private val ID = Regex("[a-z0-9]+([.-][a-z0-9]+)*")
        private val LANGUAGE = Regex("[a-z]{2,3}")
        private val TINY_FILE = Regex("[a-z0-9]+(-[a-z0-9]+)*\\.tzf")

        fun isId(value: String): Boolean = value.length <= 40 && ID.matches(value)

        /**
         * The entry in [fields], whose kind was read; null for one this app cannot run (an engine or a set of files
         * it does not know), which is then skipped as an unknown kind is. [isHttps] says which addresses are taken.
         */
        internal fun read(fields: StrictFields, raw: Map<String, Any?>, isHttps: (String) -> Boolean): SpeechEntry? {
            val engineId = fields.string("engine", 32)
            val engine = Engine.entries.firstOrNull { it.id == engineId } ?: return null
            val id = fields.string("id", 40)
            if (!isId(id)) fields.fail("id", "'$id' is not a model id")
            val listed = fields.optObject("files") ?: fields.fail("files", "missing")
            val names = listed.entries()
            if (!engine.takes(names.keys)) return null
            val files = names.keys.associateWith { name ->
                val file = listed.optObject(name) ?: listed.fail(name, "not an object")
                val sha256 = file.string("sha256", 64)
                if (!LanguageManifest.isSha256(sha256)) file.fail("sha256", "not a SHA-256 in lower-case hex")
                PackFile(sha256, file.long("bytes", 1..MAX_UNPACKED_BYTES)).also { file.finish() }
            }
            if (files.values.sumOf { it.bytes } > MAX_UNPACKED_BYTES) fields.fail("files", "too big together")
            val sha256 = fields.string("sha256", 64)
            if (!LanguageManifest.isSha256(sha256)) fields.fail("sha256", "not a SHA-256 in lower-case hex")
            val urls = fields.stringList("urls", 4, 512) { if (isHttps(it)) null else "not a plain https:// address" }
            if (urls.isNullOrEmpty()) fields.fail("urls", "missing")
            val languages = fields.stringList("languages", 16, 3) { if (LANGUAGE.matches(it)) null else "not a language" }
            if (languages.isNullOrEmpty()) fields.fail("languages", "missing")
            fun flag(key: String) = fields.optBoolean(key) ?: fields.fail(key, "missing")
            val entry = SpeechEntry(
                id = id,
                version = fields.int("version", 1..Int.MAX_VALUE),
                engine = engine,
                languages = languages,
                name = fields.string("name", 64),
                license = fields.string("license", 64),
                author = fields.string("author", 128),
                memoryMb = fields.int("memoryMb", 1..100_000),
                phoneMb = fields.int("phoneMb", 1..100_000),
                live = flag("live"),
                punctuation = flag("punctuation"),
                sparing = flag("sparing"),
                size = fields.long("size", 1..MAX_ZIP_BYTES),
                sha256 = sha256,
                urls = urls,
                files = files,
                raw = raw,
            )
            fields.finish()
            return entry
        }
    }
}
