package com.github.dm17ryk.smartaikeyboard.engine.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

/** The catalogue of packs (#936): read only when signed, then strictly, and never half. */
class PackCatalogTest {

    private val keys = listOf(TestCatalog.publicKey)
    private val sha = "0".repeat(64)

    private fun entry(
        id: String = "de",
        version: String = "3",
        minFormat: String = "1",
        name: String = "Deutsch",
        size: String = "10",
        sha256: String = sha,
        urls: String = "\"https://packs.example/v1/lang-de-3.zip\"",
        extra: String = "",
    ) = """{"kind": "language", "id": "$id", "version": $version, "minFormat": $minFormat, "name": "$name", "englishName": "German",
        "size": $size, "sha256": "$sha256", "urls": [$urls]$extra}"""

    private fun catalog(vararg packs: String, serial: String = "7", extra: String = "") =
        """{"format": 1, "serial": $serial, "packs": [${packs.joinToString()}]$extra}"""

    /** Reads [bytes] with a good signature of them. */
    private fun read(bytes: ByteArray, lastSerial: Long = 0) =
        PackCatalog.read(bytes.inputStream(), TestCatalog.sign(bytes).inputStream(), lastSerial, keys)

    private fun read(text: String, lastSerial: Long = 0) = read(text.toByteArray(), lastSerial)

    private fun ok(text: String): PackCatalog = (read(text) as? CatalogResult.Ok ?: throw AssertionError("${read(text)}\n$text")).catalog

    private fun broken(text: String): String = (read(text) as? CatalogResult.Broken ?: throw AssertionError("${read(text)}\n$text")).reason

    @Test
    fun `the fixture made by the tool reads field for field`() {
        val result = PackCatalog.read(TestCatalog.bytes.inputStream(), TestCatalog.signature.inputStream(), 0, keys)
        val catalog = (result as CatalogResult.Ok).catalog
        assertEquals(7, catalog.serial)
        assertEquals(
            CatalogEntry(
                id = "de", version = 3, minFormat = 1, name = "Deutsch", englishName = "German", size = 3_100_000, sha256 = "1".repeat(64),
                urls = listOf("https://packs.example/v1/lang-de-3.zip", "https://mirror.example/lang-de-3.zip"),
            ),
            catalog.languages[0],
        )
        assertEquals("Português (Brasil)", catalog.languages[1].name)
        // A pack for a newer app is listed, and says so.
        assertEquals(listOf(false, true), catalog.languages.map { it.tooNew })
    }

    @Test
    fun `an entry is too new exactly above the format this app reads`() {
        assertFalse(ok(catalog(entry(minFormat = "${LanguageManifest.FORMAT}"))).languages.single().tooNew)
        assertTrue(ok(catalog(entry(minFormat = "${LanguageManifest.FORMAT + 1}"))).languages.single().tooNew)
    }

    @Test
    fun `without a good signature nothing is read, not even what is wrong with it`() {
        val good = TestCatalog.signature
        for (text in listOf("not json", "", """{"format": 99}""", catalog(entry()))) {
            assertEquals(text, CatalogResult.BadSignature, PackCatalog.read(text.byteInputStream(), good.inputStream(), 0, keys))
        }
        assertEquals(CatalogResult.BadSignature, PackCatalog.read(TestCatalog.bytes.inputStream(), ByteArray(0).inputStream(), 0, keys))
        assertEquals(CatalogResult.BadSignature, PackCatalog.read(TestCatalog.bytes.inputStream(), good.inputStream(), 0, emptyList()))
    }

    @Test
    fun `an endless catalogue or signature is refused after its limit`() {
        class Endless : InputStream() {
            var read = 0L
            override fun read(): Int = 0.also { read++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { read += len }
        }
        val catalog = Endless()
        assertTrue(PackCatalog.read(catalog, TestCatalog.signature.inputStream(), 0, keys) is CatalogResult.Broken)
        assertTrue("${catalog.read}", catalog.read < PackCatalog.MAX_BYTES + 100_000)
        val signature = Endless()
        assertEquals(CatalogResult.BadSignature, PackCatalog.read(TestCatalog.bytes.inputStream(), signature, 0, keys))
        assertTrue("${signature.read}", signature.read < 100_000)
    }

    @Test
    fun `an older serial than the last one is refused, the same one is not`() {
        assertEquals(CatalogResult.Old(6, 7), read(catalog(serial = "6"), lastSerial = 7))
        assertTrue(read(catalog(serial = "7"), lastSerial = 7) is CatalogResult.Ok)
        assertTrue(read(catalog(serial = "8"), lastSerial = 7) is CatalogResult.Ok)
        // A broken entry does not hide that it is old, and an old one is not read further.
        assertEquals(CatalogResult.Old(6, 7), read(catalog("{}", serial = "6"), lastSerial = 7))
        for (bad in listOf("0", "-1", "1.5", "\"7\"", "null", "99999999999999999999")) broken(catalog(serial = bad))
    }

    @Test
    fun `a newer catalogue is too new, read no further`() {
        assertEquals(CatalogResult.TooNew(2), read("""{"format": 2, "shiny": true}"""))
        broken("""{"format": 0, "serial": 1, "packs": []}""")
    }

    @Test
    fun `an entry of an unknown kind is skipped, whatever it holds`() {
        val style = """{"kind": "style", "id": "../../x", "shiny": [1, 2]}"""
        assertEquals(listOf("de"), ok(catalog(style, entry(), style)).languages.map { it.id })
        assertEquals(emptyList<CatalogEntry>(), ok(catalog(style)).languages)
        // But it must say its kind.
        for (bad in listOf("""{"id": "de"}""", """{"kind": 1}""", """{"kind": ""}""", "1", "null")) broken(catalog(entry(), bad))
    }

    @Test
    fun `one broken entry refuses the whole catalogue`() {
        val good = entry(id = "fr")
        ok(catalog(good, entry()))
        for (bad in listOf(
            entry(extra = """, "shiny": true"""),
            entry(version = "0"), entry(version = "-1"), entry(version = "\"../3\""), entry(version = "2147483648"),
            entry(minFormat = "0"), entry(name = ""), entry(name = "a\\nb"), entry(name = "x".repeat(65)),
            entry(size = "0"), entry(size = "${PackCatalog.MAX_PACK_BYTES + 1}"),
            entry(sha256 = "abc"), entry(sha256 = "A".repeat(64)),
            entry(urls = ""), """{"kind": "language"}""",
        )) broken(catalog(good, bad))
        assertTrue(broken(catalog(good, entry(), entry(version = "4"))).contains("'de' is listed twice"))
    }

    @Test
    fun `an id is checked as a manifest's is, so it is safe in a file name`() {
        for (id in listOf("de", "pt-BR", "sr-Latn", "es-419")) assertEquals(id, ok(catalog(entry(id = id))).languages.single().id)
        for (id in listOf("../he", "de/x", "..", "", "DE", "iw", "de\\\\x", "de\\u0000", "de.zip")) broken(catalog(entry(id = id)))
    }

    @Test
    fun `only plain https addresses`() {
        ok(catalog(entry(urls = "\"https://a.example/x%20y.zip?v=1\", \"https://b.example/x.zip\"")))
        for (url in listOf(
            "http://a.example/x.zip", "HTTPS://a.example/x.zip", "ftp://a.example/x.zip", "file:///x.zip", "a.example/x.zip", "https://", "https:///x.zip",
            "https://user@a.example/x.zip", "https://a.example@b.example/x.zip", "https://a.example:8443/x.zip", "https://a.example/x.zip#y",
            "https://a.example/x y.zip", "https://a.example\\\\x.zip", "https://\u0430.example/x.zip", "https://a.example/" + "x".repeat(512),
        )) broken(catalog(entry(urls = "\"$url\"")))
        val twice = "\"https://a.example/x.zip\""
        broken(catalog(entry(urls = "$twice, $twice")))
        broken(catalog(entry(urls = (1..5).joinToString { "\"https://a.example/$it.zip\"" })))
    }

    @Test
    fun `the catalogue itself is strict too`() {
        ok(catalog())
        broken(catalog(extra = """, "shiny": true"""))
        broken(catalog(extra = """, "serial": 8"""))
        broken("""{"format": 1, "serial": 1}""")
        broken("""{"format": 1, "serial": 1, "packs": {}}""")
        for (text in listOf("[]", "", "not json", catalog() + "x")) broken(text)
        assertTrue(read(catalog(entry(name = "é")).toByteArray(Charsets.ISO_8859_1)) is CatalogResult.Broken)
        val kinds = Array(PackCatalog.MAX_PACKS + 1) { """{"kind":"style"}""" }
        broken(catalog(*kinds))
        ok(catalog(*kinds.copyOf(PackCatalog.MAX_PACKS).requireNoNulls()))
    }
}
