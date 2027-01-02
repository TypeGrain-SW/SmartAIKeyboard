package com.github.dm17ryk.smartaikeyboard.engine.pack

import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException

/** One language pack that can be downloaded, as the signed catalogue lists it (#936). */
data class CatalogEntry(
    /** The language's id, checked as a manifest's is ([LanguageManifest.isLanguageId]): safe in a file name. */
    val id: String,
    /** The pack's version, 1 or more: the copy bundled with the app is 0. */
    val version: Int,
    /** The oldest manifest schema that reads the pack ([LanguageManifest.minFormat]). */
    val minFormat: Int,
    val name: String,
    val englishName: String,
    /** The size and SHA-256 of the pack's zip ([PackVerifier]). */
    val size: Long,
    val sha256: String,
    /** Where the zip is, tried in this order: https addresses only. */
    val urls: List<String>,
) {
    /** Written for a newer app: shown as "Needs a newer Typegrain", never downloaded. */
    val tooNew: Boolean get() = !LanguageManifest.canRead(minFormat)
}

/**
 * The catalogue of the packs that can be downloaded (#936): catalog.json, believed only with a good
 * signature ([CatalogSignature]). `tools/packs/catalog.py` makes it. Nothing here uses the network.
 *
 * One catalogue lists every kind of pack. An entry of a kind this app does not know is skipped, so a
 * new kind needs no new [FORMAT]; anything else it does not know refuses the whole catalogue. So a
 * new field needs a new FORMAT, and such a catalogue needs an address of its own: at the old one it
 * would take the list away from every older app.
 */
data class PackCatalog(
    /** Goes up with every catalogue: an older one than the last one read is refused. */
    val serial: Long,
    val languages: List<CatalogEntry>,
    /** The speech models (#997) that this app can run. */
    val speech: List<SpeechEntry> = emptyList(),
) {
    companion object {
        /** The newest catalogue schema this app reads. */
        const val FORMAT = 1

        /** A bigger catalogue is refused unread. */
        const val MAX_BYTES = 512 * 1024
        const val MAX_PACKS = 1024

        /** The most a pack's zip may have (the design's limit). */
        const val MAX_PACK_BYTES = 8L * 1024 * 1024

        private const val MAX_URLS = 4
        private const val MAX_URL_LENGTH = 512

        /**
         * Reads catalog.json from [catalog] and its signature from [signature]; the caller closes both.
         * [lastSerial] is the serial of the last catalogue this app took, 0 for none: the caller keeps
         * [serial] after an [CatalogResult.Ok], and only then.
         */
        fun read(catalog: InputStream, signature: InputStream, lastSerial: Long): CatalogResult =
            read(catalog, signature, lastSerial, CatalogSignature.KEYS)

        /** [read] with other [keys] than the app's, for tests. */
        internal fun read(catalog: InputStream, signature: InputStream, lastSerial: Long, keys: List<String>): CatalogResult {
            val sig = LanguageManifest.readAtMost(signature, CatalogSignature.MAX_BYTES) ?: return CatalogResult.BadSignature
            val bytes = LanguageManifest.readAtMost(catalog, MAX_BYTES)
                ?: return CatalogResult.Broken("the catalogue is over $MAX_BYTES bytes")
            if (!CatalogSignature.verify(bytes, sig, keys)) return CatalogResult.BadSignature
            val text = LanguageManifest.decodeUtf8(bytes) ?: return CatalogResult.Broken("the catalogue is not UTF-8")
            val root = try {
                StrictJson.parse(text)
            } catch (e: JsonException) {
                return CatalogResult.Broken("the catalogue is not JSON: ${e.message}")
            }
            if (root !is Map<*, *>) return CatalogResult.Broken("the catalogue is not a JSON object")
            return try {
                @Suppress("UNCHECKED_CAST")
                parse(StrictFields("catalog", root as Map<String, Any?>), lastSerial)
            } catch (e: Refused) {
                CatalogResult.Broken(e.message.orEmpty())
            }
        }

        private fun parse(root: StrictFields, lastSerial: Long): CatalogResult {
            val format = root.int("format", 1..999)
            if (format > FORMAT) return CatalogResult.TooNew(format)
            val serial = root.long("serial", 1..Long.MAX_VALUE)
            if (serial < lastSerial) return CatalogResult.Old(serial, lastSerial)
            if (!root.has("packs")) root.fail("packs", "missing")
            val packs = root.raw("packs") as? List<*> ?: root.fail("packs", "not a list")
            root.finish()
            if (packs.size > MAX_PACKS) root.fail("packs", "more than $MAX_PACKS entries")
            val languages = ArrayList<CatalogEntry>()
            val speech = ArrayList<SpeechEntry>()
            packs.forEachIndexed { i, item ->
                val map = item as? Map<*, *> ?: root.fail("packs[$i]", "not an object")
                @Suppress("UNCHECKED_CAST")
                val fields = StrictFields("catalog.packs[$i]", map as Map<String, Any?>)
                val kind = fields.string("kind", 32)
                if (kind == SpeechEntry.KIND) {
                    val model = SpeechEntry.read(fields, map, ::isHttps) ?: return@forEachIndexed
                    if (speech.any { it.id == model.id }) fields.fail("id", "'${model.id}' is listed twice")
                    speech += model
                }
                if (kind != LanguageManifest.KIND) return@forEachIndexed
                val entry = language(fields)
                if (languages.any { it.id == entry.id }) fields.fail("id", "'${entry.id}' is listed twice")
                languages += entry
            }
            return CatalogResult.Ok(PackCatalog(serial, languages, speech))
        }

        private fun language(fields: StrictFields): CatalogEntry {
            val id = fields.string("id", 16)
            if (!LanguageManifest.isLanguageId(id)) fields.fail("id", "'$id' is not a language id")
            val sha256 = fields.string("sha256", 64)
            if (!LanguageManifest.isSha256(sha256)) fields.fail("sha256", "not a SHA-256 in lower-case hex")
            val urls = fields.stringList("urls", MAX_URLS, MAX_URL_LENGTH) { if (isHttps(it)) null else "not a plain https:// address" }
            if (urls.isNullOrEmpty()) fields.fail("urls", "missing")
            val entry = CatalogEntry(
                id = id,
                version = fields.int("version", 1..Int.MAX_VALUE),
                minFormat = fields.int("minFormat", 1..999),
                name = fields.string("name", 64),
                englishName = fields.string("englishName", 64),
                size = fields.long("size", 1..MAX_PACK_BYTES),
                sha256 = sha256,
                urls = urls,
            )
            fields.finish()
            return entry
        }

        /** An https address with a host, and no user name, port or fragment. */
        private fun isHttps(url: String): Boolean {
            if (!url.startsWith("https://") || url.any { it !in '!'..'~' }) return false
            val uri = try {
                URI(url)
            } catch (e: URISyntaxException) {
                return false
            }
            return !uri.host.isNullOrEmpty() && uri.rawUserInfo == null && uri.port == -1 && uri.rawFragment == null
        }
    }
}

/** What reading a catalogue gave ([PackCatalog.read]). */
sealed interface CatalogResult {
    data class Ok(val catalog: PackCatalog) : CatalogResult

    /** Not signed by a key of the app: nothing in it was read. */
    data object BadSignature : CatalogResult

    /** Signed, but written for a newer app ([PackCatalog.FORMAT]). Not read further. */
    data class TooNew(val format: Int) : CatalogResult

    /** Signed, but older than the last one read: an old catalogue sent again. */
    data class Old(val serial: Long, val lastSerial: Long) : CatalogResult

    /** Not a catalogue this app takes; [reason] says why, for the debug log. */
    data class Broken(val reason: String) : CatalogResult
}
