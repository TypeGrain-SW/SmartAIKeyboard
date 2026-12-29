package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.HyphenParticles
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** One file of a pack as its manifest lists it: checked against these once, on install (#476). */
data class PackFile(val sha256: String, val bytes: Long)

/** A source a pack's data comes from, for About > Open source (#115). */
data class PackCredit(
    val name: String,
    val by: String,
    val license: String,
    val link: String? = null,
    val note: String? = null,
)

/**
 * The manifest of a language pack (#476): manifest.json, the same for a language bundled with the app
 * (assets/langpacks/<id>/manifest.json, [BundledPacks]) and for one downloaded later ([PackSource]).
 * [read] takes it only whole and well formed: an unknown field or a broken value refuses the pack.
 */
data class LanguageManifest(
    /** The schema the manifest is written in. */
    val format: Int,
    /** The oldest schema ([FORMAT]) that can read it: an app older than that never reads it ([ManifestResult.TooNew]). */
    val minFormat: Int,
    /** BCP 47 ("en", "pt-BR", "sr-Latn"): the language's id ([KnownLanguage.id]). */
    val id: String,
    /** Goes up with every release of the pack; the copy bundled with the app is 0. */
    val version: Int,
    /** The language's name in itself ("Deutsch"). */
    val name: String,
    /** Its name in English ("German"). */
    val englishName: String,
    /** ISO 15924 ("Latn", "Cyrl", "Hebr"); null when not given. */
    val script: String? = null,
    val rtl: Boolean = false,
    /** The layouts the language can be typed on ("qwertz"), the first the usual one. */
    val layouts: List<String> = emptyList(),
    val defaultLayout: String? = null,
    /** The long-press letters of a key's letter ("a" -> "ä à á â"), in [KeySpec.longPress] form. */
    val longPress: Map<String, String> = emptyMap(),
    /** The language's rules; [LanguageRules.DEFAULT] when the manifest gives none. */
    val rules: LanguageRules = LanguageRules.DEFAULT,
    /** The pack's files by name ([fileOf], layouts/<layout>.xml), each with its SHA-256 and size. */
    val files: Map<String, PackFile> = emptyMap(),
    val credits: List<PackCredit> = emptyList(),
    /** The licence of the pack's data ("CC BY-SA 4.0"). */
    val license: String? = null,
) {
    companion object {
        /**
         * The newest manifest schema this app reads.
         *
         * The rule (#852): the reader is strict, so every new manifest field, pack file, mark or line
         * form raises FORMAT, or has a test that gates it (the pack is offered only to builds that read
         * it). A pack that uses one says so in "minFormat" ([PackFormat.needed]): an older app then
         * answers [ManifestResult.TooNew] before it reads further. Add it to [PackFormat] with the same
         * change; LanguageManifestTest fails for a new field, PackSourceTest for a pack that says less.
         */
        const val FORMAT = 4

        /** The only kind of pack this reader takes (#212 names others for later). */
        const val KIND = "language"

        /** A manifest is small: a bigger one is refused unread. */
        const val MAX_BYTES = 64 * 1024

        /** At most this many files besides the manifest, and this much in all (the design's unzip limits). */
        const val MAX_FILES = 15
        const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

        /** Whether this app reads a pack that needs schema [minFormat] (a catalogue entry's, #476 step 3). */
        fun canRead(minFormat: Int): Boolean = minFormat in 1..FORMAT

        /** A pack's file for [entry]: the same format as the bundled asset ([AssetSource.path]). */
        fun fileOf(entry: LanguageEntry): String = when (entry) {
            LanguageEntry.WORDS -> "words.tsv"
            LanguageEntry.BIGRAMS -> "bigrams.tsv"
            LanguageEntry.MISSPELLINGS -> "misspell.tsv"
            LanguageEntry.MISSPELLED_ENDINGS -> "misspell_endings.tsv" // #773, format 2
            LanguageEntry.SPELLING -> "spelling.tsv"
            LanguageEntry.ABBREVIATIONS -> "abbrev.tsv"
            LanguageEntry.NAMES -> "names.tsv"
            LanguageEntry.PHRASES -> "phrases.tsv"
            LanguageEntry.EMOJI -> "emoji.tsv"
            LanguageEntry.CHECK_RULES -> "rules.txt" // the check's rules, as in assets/rules/<lang>.txt; format 2
            LanguageEntry.RUDE -> "rude.txt" // #907, format 2
        }

        /** The file of a layout the pack brings itself. */
        fun layoutFile(layout: String): String = "layouts/$layout.xml"

        private val ENTRY_FILES: Set<String> = LanguageEntry.entries.map(::fileOf).toSet()

        private val LANGUAGE_ID = Regex("[a-z]{2,3}(-[A-Z][a-z]{3})?(-([A-Z]{2}|[0-9]{3}))?")
        private val SCRIPT = Regex("[A-Z][a-z]{3}")
        private val LAYOUT_ID = Regex("[a-z0-9]+(-[a-z0-9]+)*")
        private val SHA256 = Regex("[0-9a-f]{64}")

        /** Old ISO 639 codes and the ids that replaced them ("iw" is Hebrew's old code). */
        private val OLD_IDS = mapOf("iw" to "he", "in" to "id", "ji" to "yi", "jw" to "jv", "mo" to "ro")

        /**
         * Whether [id] is a language id as packs write it: a BCP 47 language, with a script and a region
         * when needed ("en", "pt-BR", "sr-Latn"), and never an old code that has a new one ("iw").
         */
        fun isLanguageId(id: String): Boolean = LANGUAGE_ID.matches(id) && id.substringBefore('-') !in OLD_IDS

        /** Reads a manifest.json of at most [MAX_BYTES] from [input] ([read]); the caller closes it. */
        fun read(input: InputStream, expectedId: String? = null): ManifestResult {
            val bytes = readAtMost(input, MAX_BYTES) ?: return ManifestResult.Broken("manifest.json is over $MAX_BYTES bytes")
            return read(bytes, expectedId)
        }

        /** Reads manifest.json as UTF-8 ([read]). */
        fun read(bytes: ByteArray, expectedId: String? = null): ManifestResult {
            if (bytes.size > MAX_BYTES) return ManifestResult.Broken("manifest.json is over $MAX_BYTES bytes")
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return ManifestResult.Broken("manifest.json starts with a byte order mark")
            }
            val text = decodeUtf8(bytes) ?: return ManifestResult.Broken("manifest.json is not UTF-8")
            return read(text, expectedId)
        }

        /** [bytes] as UTF-8; null when they are not, never with replacement characters put in. */
        internal fun decodeUtf8(bytes: ByteArray): String? = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            null
        }

        /**
         * Reads a manifest of schema [FORMAT]. [ManifestResult.TooNew] when it needs a newer app (its
         * minFormat); [ManifestResult.Broken] when it is not JSON, lacks a required field, has a field
         * this schema does not know or a value out of bounds, or names another language than
         * [expectedId] (the folder or asset it came from).
         */
        fun read(text: String, expectedId: String? = null): ManifestResult {
            val root = try {
                StrictJson.parse(text)
            } catch (e: JsonException) {
                return ManifestResult.Broken("manifest.json is not JSON: ${e.message}")
            }
            if (root !is Map<*, *>) return ManifestResult.Broken("manifest.json is not a JSON object")
            return try {
                @Suppress("UNCHECKED_CAST")
                ManifestReader(Fields("manifest", root as Map<String, Any?>), expectedId).read()
            } catch (e: Refused) {
                ManifestResult.Broken(e.message.orEmpty())
            }
        }

        /** All of [input] when it is at most [limit] bytes; null when it is longer. */
        internal fun readAtMost(input: InputStream, limit: Int): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > limit) return null
                out.write(buffer, 0, n)
            }
        }
    }

    /** Why a manifest is refused; [ManifestReader] throws it, [read] turns it into [ManifestResult.Broken]. */
    private class Refused(message: String) : Exception(message)

    /**
     * The fields of one JSON object, read one by one: [finish] then refuses every field no one read,
     * so a field this schema does not know is an error, never ignored. [path] names the object in errors.
     */
    private class Fields(val path: String, private val map: Map<String, Any?>) {
        private val read = HashSet<String>()

        fun fail(key: String, problem: String): Nothing = throw Refused("$path.$key: $problem")

        fun has(key: String): Boolean = key in map

        /** The raw value of [key] (null for JSON null), marking it read. */
        fun raw(key: String): Any? {
            read += key
            return map[key]
        }

        fun string(key: String, maxLength: Int): String =
            optString(key, maxLength) ?: fail(key, "missing")

        /** A non-blank string of at most [maxLength] chars with no control characters; null when absent. */
        fun optString(key: String, maxLength: Int): String? {
            if (!has(key)) return null
            val value = raw(key) as? String ?: fail(key, "not a string")
            if (value.isBlank()) fail(key, "empty")
            if (value.length > maxLength) fail(key, "longer than $maxLength")
            if (value.any { it < ' ' || it == '\u007F' }) fail(key, "has a control character")
            return value
        }

        fun int(key: String, range: IntRange): Int = optInt(key, range) ?: fail(key, "missing")

        fun optInt(key: String, range: IntRange): Int? {
            if (!has(key)) return null
            val value = raw(key) as? Long ?: fail(key, "not a whole number")
            if (value !in range.first.toLong()..range.last.toLong()) fail(key, "$value is not in $range")
            return value.toInt()
        }

        fun long(key: String, range: LongRange): Long {
            if (!has(key)) fail(key, "missing")
            val value = raw(key) as? Long ?: fail(key, "not a whole number")
            if (value !in range) fail(key, "$value is not in $range")
            return value
        }

        fun optBoolean(key: String): Boolean? {
            if (!has(key)) return null
            return raw(key) as? Boolean ?: fail(key, "not true or false")
        }

        /** A list of at most [maxSize] strings, each as [optString] and passing [check] (null: fine, else the problem). */
        fun stringList(key: String, maxSize: Int, maxLength: Int, check: (String) -> String? = { null }): List<String>? {
            if (!has(key)) return null
            val list = raw(key) as? List<*> ?: fail(key, "not a list")
            if (list.size > maxSize) fail(key, "more than $maxSize entries")
            if (list.size != list.toSet().size) fail(key, "has an entry twice")
            return list.mapIndexed { i, item ->
                val s = item as? String ?: fail("$key[$i]", "not a string")
                if (s.isBlank()) fail("$key[$i]", "empty")
                if (s.length > maxLength) fail("$key[$i]", "longer than $maxLength")
                if (s.any { it.isWhitespace() || it < ' ' }) fail("$key[$i]", "has a space or a control character")
                check(s)?.let { fail("$key[$i]", it) }
                s
            }
        }

        /** The object at [key] as [Fields]; null when absent. */
        fun optObject(key: String): Fields? {
            if (!has(key)) return null
            val value = raw(key) as? Map<*, *> ?: fail(key, "not an object")
            @Suppress("UNCHECKED_CAST")
            return Fields("$path.$key", value as Map<String, Any?>)
        }

        /** The keys of this object, for objects that are maps (files, longPress); all count as read. */
        fun entries(): Map<String, Any?> {
            read += map.keys
            return map
        }

        fun finish() {
            val unknown = map.keys - read
            if (unknown.isNotEmpty()) throw Refused("$path: unknown field '${unknown.first()}'")
        }
    }

    private class ManifestReader(private val root: Fields, private val expectedId: String?) {

        fun read(): ManifestResult {
            val format = root.int("format", 1..999)
            val minFormat = root.optInt("minFormat", 1..999) ?: format
            if (minFormat > format) root.fail("minFormat", "$minFormat is above format $format")
            if (!canRead(minFormat)) return ManifestResult.TooNew(minFormat)

            val kind = root.string("kind", 32)
            if (kind != KIND) root.fail("kind", "'$kind' is not a $KIND pack")
            val id = root.string("id", 16)
            if (!isLanguageId(id)) root.fail("id", "'$id' is not a language id (BCP 47, such as en, pt-BR, sr-Latn)")
            if (expectedId != null && id != expectedId) root.fail("id", "'$id' where '$expectedId' was expected")
            val layouts = root.stringList("layouts", 16, 32) { if (LAYOUT_ID.matches(it)) null else "not a layout id" }.orEmpty()
            val defaultLayout = root.optString("defaultLayout", 32)
            if (defaultLayout != null && defaultLayout !in layouts) root.fail("defaultLayout", "'$defaultLayout' is not in layouts")
            val script = root.optString("script", 4)
            if (script != null && !SCRIPT.matches(script)) root.fail("script", "'$script' is not an ISO 15924 script")

            val manifest = LanguageManifest(
                format = format,
                minFormat = minFormat,
                id = id,
                version = root.int("version", 0..Int.MAX_VALUE),
                name = root.string("name", 64),
                englishName = root.string("englishName", 64),
                script = script,
                rtl = root.optBoolean("rtl") ?: false,
                layouts = layouts,
                defaultLayout = defaultLayout,
                longPress = longPress(),
                rules = root.optObject("rules")?.let(::rules) ?: LanguageRules.DEFAULT,
                files = files(layouts),
                credits = credits(),
                license = root.optString("license", 64),
            )
            root.finish()
            return ManifestResult.Ok(manifest)
        }

        /** A letter's long-press letters: one letter to a [KeySpec.longPress] string. */
        private fun longPress(): Map<String, String> {
            val obj = root.optObject("longPress") ?: return emptyMap()
            val entries = obj.entries()
            if (entries.size > 128) root.fail("longPress", "more than 128 letters")
            return entries.mapValues { (letter, options) ->
                if (letter.codePointCount(0, letter.length) != 1) obj.fail(letter, "'$letter' is not one letter")
                val s = options as? String ?: obj.fail(letter, "not a string")
                if (s.isBlank() || s.length > 64) obj.fail(letter, "empty or longer than 64")
                if (s.any { it < ' ' }) obj.fail(letter, "has a control character")
                s
            }
        }

        private fun rules(obj: Fields): LanguageRules {
            val nonFinal = letters(obj, "nonFinalLetters", 64)
            val rules = LanguageRules(
                wordPrefixes = obj.stringList("wordPrefixes", 256, 16).orEmpty(),
                nonFinalLetters = nonFinal,
                hyphenParticles = hyphenParticles(obj),
                equivalentLetters = letterMap(obj, "equivalentLetters"),
                finalForms = letterMap(obj, "finalForms"),
                wordMarks = letters(obj, "wordMarks", 16),
                rareSpellingSlipLength = obj.optInt("rareSpellingSlipLength", 1..64) ?: Int.MAX_VALUE,
                gluedParticles = letters(obj, "gluedParticles", 16),
            )
            obj.finish()
            // A manifest with no special rules gets the shared DEFAULT, as code did before.
            return if (rules == LanguageRules.DEFAULT) LanguageRules.DEFAULT else rules
        }

        /** A string of single letters or marks, none twice and none a space or a control character; "" when absent. */
        private fun letters(obj: Fields, key: String, maxLength: Int): String {
            if (!obj.has(key)) return ""
            val s = obj.raw(key) as? String ?: obj.fail(key, "not a string")
            if (s.length > maxLength) obj.fail(key, "longer than $maxLength")
            if (s.any { it.isWhitespace() || it < ' ' }) obj.fail(key, "has a space or a control character")
            if (s.toSet().size != s.length) obj.fail(key, "has a letter twice")
            return s
        }

        /** null in the manifest: hyphens are not put back; absent: [HyphenParticles.NONE]. */
        private fun hyphenParticles(obj: Fields): HyphenParticles? {
            if (!obj.has("hyphenParticles")) return HyphenParticles.NONE
            if (obj.raw("hyphenParticles") == null) return null
            val particles = obj.optObject("hyphenParticles")!!
            val result = HyphenParticles(
                suffixes = particles.stringList("suffixes", 32, 16).orEmpty(),
                prefixes = particles.stringList("prefixes", 32, 16).orEmpty(),
            )
            particles.finish()
            return result
        }

        /** One letter to another ("ё": "е"), in the manifest's order; empty when absent. */
        private fun letterMap(obj: Fields, key: String): Map<Char, Char> {
            val map = obj.optObject(key) ?: return emptyMap()
            val entries = map.entries()
            if (entries.size > 128) obj.fail(key, "more than 128 letters")
            val out = LinkedHashMap<Char, Char>()
            for ((from, to) in entries) {
                val target = to as? String ?: map.fail(from, "not a string")
                if (from.length != 1 || from[0].isWhitespace()) map.fail(from, "'$from' is not one letter")
                if (target.length != 1 || target[0].isWhitespace()) map.fail(from, "'$target' is not one letter")
                if (from == target) map.fail(from, "a letter for itself")
                out[from[0]] = target[0]
            }
            return out
        }

        /** The pack's files: only the names a pack may hold, each with a SHA-256 and a size, within the limits. */
        private fun files(layouts: List<String>): Map<String, PackFile> {
            val obj = root.optObject("files") ?: return emptyMap()
            val entries = obj.entries()
            if (entries.size > MAX_FILES) root.fail("files", "more than $MAX_FILES files")
            val layoutFiles = layouts.map(::layoutFile).toSet()
            val out = LinkedHashMap<String, PackFile>()
            for ((name, value) in entries) {
                if (name !in ENTRY_FILES && name !in layoutFiles) obj.fail(name, "not a file a pack may hold")
                val fileMap = value as? Map<*, *> ?: obj.fail(name, "not an object")
                @Suppress("UNCHECKED_CAST")
                val file = Fields("${obj.path}.$name", fileMap as Map<String, Any?>)
                val sha256 = file.string("sha256", 64)
                if (!SHA256.matches(sha256)) file.fail("sha256", "not a SHA-256 in lower-case hex")
                out[name] = PackFile(sha256, file.long("bytes", 0..MAX_TOTAL_BYTES))
                file.finish()
            }
            if (out.values.sumOf { it.bytes } > MAX_TOTAL_BYTES) root.fail("files", "more than $MAX_TOTAL_BYTES bytes in all")
            return out
        }

        private fun credits(): List<PackCredit> {
            if (!root.has("credits")) return emptyList()
            val list = root.raw("credits") as? List<*> ?: root.fail("credits", "not a list")
            if (list.size > 32) root.fail("credits", "more than 32 entries")
            return list.mapIndexed { i, item ->
                val map = item as? Map<*, *> ?: root.fail("credits[$i]", "not an object")
                @Suppress("UNCHECKED_CAST")
                val credit = Fields("manifest.credits[$i]", map as Map<String, Any?>)
                val link = credit.optString("link", 256)
                if (link != null && !link.startsWith("https://")) credit.fail("link", "not an https:// address")
                PackCredit(
                    name = credit.string("name", 128),
                    by = credit.string("by", 256),
                    license = credit.string("license", 64),
                    link = link,
                    note = credit.optString("note", 1024),
                ).also { credit.finish() }
            }
        }
    }
}

/** What reading a manifest gave ([LanguageManifest.read]). */
sealed interface ManifestResult {
    data class Ok(val manifest: LanguageManifest) : ManifestResult

    /** Written for a newer app (its minFormat is above [LanguageManifest.FORMAT]): "Needs a newer Typegrain". Not read further. */
    data class TooNew(val minFormat: Int) : ManifestResult

    /** Not a manifest this app takes; [reason] says why, for the debug log. */
    data class Broken(val reason: String) : ManifestResult
}
