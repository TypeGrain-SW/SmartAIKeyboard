package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.AssetSource
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.KnownLanguages
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/**
 * A language read from an unpacked pack (#476), with the test fixture pack (src/test/resources/langpacks/de):
 * a language with no code, whose rules, files and layout all come from the pack.
 */
class PackSourceTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val fixture = File(TestData.resourceDir, "langpacks/de")

    private fun loadFixture(): PackSource {
        val loaded = PackSource.load(fixture, "de")
        assertTrue("${loaded.result}", loaded.result is ManifestResult.Ok)
        return loaded.source!!
    }

    @Test
    fun `the fixture pack reads with its manifest's metadata`() {
        val pack = loadFixture()
        assertEquals("de", pack.id)
        assertSame(LanguageRules.DEFAULT, pack.rules)
        val m = pack.manifest
        assertEquals(3, m.version)
        assertEquals(listOf("qwertz", "qwerty"), m.layouts)
        assertEquals("qwertz", m.defaultLayout)
        assertEquals("ä à á â", m.longPress["a"])
        assertEquals("Latn", m.script)
        assertEquals("CC0 1.0", m.license)
        assertEquals(1, m.credits.size)
    }

    @Test
    fun `the fixture's listed hashes and sizes are its files'`() {
        val pack = loadFixture()
        for ((name, file) in pack.manifest.files) {
            val bytes = File(fixture, name).readBytes()
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(name, file.sha256, sha)
            assertEquals(name, file.bytes, bytes.size.toLong())
        }
    }

    @Test
    fun `it opens exactly the files its manifest lists`() {
        val pack = loadFixture()
        assertEquals("der\t52000", pack.open(LanguageEntry.WORDS)?.use { it.readLine() })
        assertEquals("und die\t300", pack.open(LanguageEntry.BIGRAMS)?.use { it.readLine() })
        for (entry in LanguageEntry.entries - setOf(LanguageEntry.WORDS, LanguageEntry.BIGRAMS)) assertNull("$entry", pack.open(entry))
        assertNotNull(pack.openLayout("qwertz")?.use { it.read() })
        assertNull(pack.openLayout("qwerty")) // a generic layout: the app's, not the pack's
        assertNull(pack.openLayout("../manifest"))
    }

    @Test
    fun `a file in the folder that the manifest does not list is never opened`() {
        val dir = temp.newFolder("de")
        fixture.copyRecursively(dir)
        File(dir, "names.tsv").writeText("Berlin\n")
        val pack = PackSource.load(dir, "de").source!!
        assertNull(pack.open(LanguageEntry.NAMES))
        // A listed file that is gone reads as none, never as an error.
        File(dir, "bigrams.tsv").delete()
        assertNull(pack.open(LanguageEntry.BIGRAMS))
    }

    private fun source(
        files: Map<LanguageEntry, String>,
        ownRules: LanguageRules = LanguageRules.DEFAULT,
    ) = object : LanguageSource {
        override val id = "de"
        override val rules = ownRules
        override fun open(entry: LanguageEntry) = files[entry]?.reader()?.buffered()
    }

    private fun needed(entry: LanguageEntry, text: String) = PackFormat.needed(source(mapOf(entry to text)))

    @Test
    fun `no pack uses a newer field, file or mark without saying so`() {
        val bundled = KnownLanguages.ids.map { id ->
            val manifest = BundledPacks.manifest(id)
            manifest to AssetSource(
                id,
                list = { File(TestData.assetsDir, it).list() },
                openAsset = { File(TestData.assetsDir, it).inputStream() },
                rules = manifest.rules,
            )
        }
        for ((manifest, pack) in bundled + loadFixture().let { it.manifest to it }) {
            val needed = PackFormat.needed(pack, manifest.files.keys)
            assertTrue("${manifest.id} needs minFormat $needed, says ${manifest.minFormat}", needed <= manifest.minFormat)
        }
        // The check sees the bundled packs' files: without them it would pass for every pack.
        for ((manifest, pack) in bundled) assertEquals(manifest.id, if (manifest.id == "ru") 4 else 2, PackFormat.needed(pack))
    }

    @Test
    fun `what format 1 had needs format 1`() {
        assertEquals(1, PackFormat.needed(source(emptyMap())))
        assertEquals(1, needed(LanguageEntry.WORDS, "der\t5\n#generated forms\ndes\t1\n"))
        assertEquals(1, needed(LanguageEntry.ABBREVIATIONS, "# a comment ^ ~.\nUSA\nUS ? # also \"us\".\n"))
        assertEquals(1, needed(LanguageEntry.NAMES, "Berlin\nMark ?\n"))
        assertEquals(1, needed(LanguageEntry.SPELLING, "# typed\tmeant\tcost\na\tb\t1.0\n"))
        assertEquals(1, PackFormat.needed(source(emptyMap()), setOf("words.tsv", "emoji.tsv", "layouts/qwertz.xml")))
    }

    @Test
    fun `each newer file, rule, mark and line needs format 2`() {
        for (entry in listOf(LanguageEntry.MISSPELLED_ENDINGS, LanguageEntry.CHECK_RULES, LanguageEntry.RUDE)) {
            assertEquals("$entry", 2, needed(entry, ""))
            // Listed in the manifest is enough, there or not.
            assertEquals("$entry", 2, PackFormat.needed(source(emptyMap()), setOf(LanguageManifest.fileOf(entry))))
        }
        assertEquals(2, PackFormat.needed(source(emptyMap(), LanguageRules(rareSpellingSlipLength = 10))))
        assertEquals(2, needed(LanguageEntry.WORDS, "der\t5\n#added by a tool\ndes\t1\n"))
        for (line in listOf("z.B.", "Dr ^", "usw ~", "St. ?")) assertEquals(line, 2, needed(LanguageEntry.ABBREVIATIONS, line))
        for (line in listOf("Anna ?f", "Will !", "Will !m", "Berlin ^", "@name-after f Frau")) {
            assertEquals(line, 2, needed(LanguageEntry.NAMES, line))
        }
        for (line in listOf("a\tb\t1.0\tkeys", "-\tb\t1.0", "word")) assertEquals(line, 2, needed(LanguageEntry.SPELLING, line))
    }

    @Test
    fun `glued particles need format 3 (#885)`() {
        assertEquals(3, PackFormat.needed(source(emptyMap(), LanguageRules(gluedParticles = "жб"))))
        // A file of format 2 beside them does not lower it.
        assertEquals(3, PackFormat.needed(source(mapOf(LanguageEntry.RUDE to ""), LanguageRules(gluedParticles = "жб"))))
    }

    @Test
    fun `a pack without words on purpose needs format 5 (#965)`() {
        val dir = temp.newFolder("uk")
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 5, "kind": "language", "id": "uk", "version": 1, "name": "N", "englishName": "E", "layoutOnly": true}""",
        )
        assertEquals(5, PackFormat.needed(PackSource.load(dir, "uk").source!!))
    }

    @Test
    fun `a mark written like a letter needs format 6 (#994)`() {
        assertEquals(6, PackFormat.needed(source(emptyMap(), LanguageRules(wordMarks = "·", letterMarks = "·"))))
        assertEquals(1, PackFormat.needed(source(emptyMap(), LanguageRules(wordMarks = "·"))))
    }

    @Test
    fun `the rules for nouns need format 7 (#1033)`() {
        for (rules in listOf(LanguageRules(nounCapitals = true), LanguageRules(digraphs = mapOf("ae" to "ä")))) {
            assertEquals(7, PackFormat.needed(source(emptyMap(), rules)))
        }
    }

    @Test
    fun `compounds without capitals need format 9, with them 7 (#1087)`() {
        assertEquals(9, PackFormat.needed(source(emptyMap(), LanguageRules(compoundJoints = listOf("s")))))
        assertEquals(7, PackFormat.needed(source(emptyMap(), LanguageRules(nounCapitals = true, compoundJoints = listOf("s")))))
    }

    @Test
    fun `parts written onto the next word need format 8 (#1051)`() {
        assertEquals(8, PackFormat.needed(source(emptyMap(), LanguageRules(elidedParts = listOf("l")))))
    }

    @Test
    fun `a slip after one letter needs format 4 (#906)`() {
        for (line in listOf("ци\tцы\t0.3", "ци\tцы\t0.3\tkeys")) assertEquals(line, 4, needed(LanguageEntry.SPELLING, line))
    }

    @Test
    fun `a mark no format has yet asks for more than this app reads`() {
        assertEquals(LanguageManifest.FORMAT + 1, needed(LanguageEntry.ABBREVIATIONS, "USA %"))
        assertEquals(LanguageManifest.FORMAT + 1, needed(LanguageEntry.NAMES, "Anna %"))
    }

    /** The tool that makes the catalogue (#936) asks each pack the same as [PackFormat]: its table is held to the code. */
    @Test
    fun `the catalogue tool knows the same formats of files and lines`() {
        val table = StrictJson.parse(File(TestData.moduleDir, "../tools/packs/format.json").readText()) as Map<*, *>
        assertEquals(LanguageManifest.FORMAT.toLong(), table["format"])
        assertEquals(LanguageEntry.entries.associate { LanguageManifest.fileOf(it) to needed(it, "").toLong() }, table["files"])
        val cases = table["lineCases"] as List<*>
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val (file, line, expected) = case as List<*>
            val entry = LanguageEntry.entries.single { LanguageManifest.fileOf(it) == file }
            val format = if (expected == "newer") LanguageManifest.FORMAT + 1L else expected
            assertEquals("$case", format, needed(entry, line as String).toLong())
        }
    }

    @Test
    fun `a corrector is built from the pack alone`() {
        val pack = loadFixture()
        val lexicon = pack.open(LanguageEntry.WORDS)!!.use { Lexicon.load(it) }
        val bigrams = pack.open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) }
        val layout = TestData.letterRows(File(fixture, LanguageManifest.layoutFile("qwertz")))
        val corrector = Languages.buildCorrector(pack.rules, lexicon, layout, TestData.shiftKey(File(fixture, "layouts/qwertz.xml")), bigrams = bigrams)
        assertEquals(10, lexicon.size)
        assertTrue(corrector.correct("straße").typedIsKnown)
        assertTrue(corrector.correct("mädchem").suggestions.any { it.text == "mädchen" })
    }

    @Test
    fun `a pack that is missing, broken, another language's or too new gives no source and says why`() {
        assertNull(PackSource.load(temp.newFolder("empty"), "de").source)
        assertTrue(PackSource.load(temp.newFolder("empty2"), "de").result is ManifestResult.Broken)

        val other = PackSource.load(fixture, "nl")
        assertNull(other.source)
        assertTrue("${other.result}", (other.result as ManifestResult.Broken).reason.contains("'de' where 'nl' was expected"))

        val broken = temp.newFolder("broken")
        File(broken, PackSource.MANIFEST).writeText("""{"format": 1, "kind": "language", "id": "de"""")
        assertTrue(PackSource.load(broken, "de").result is ManifestResult.Broken)

        val newer = temp.newFolder("newer")
        File(newer, PackSource.MANIFEST).writeText("""{"format": 11, "minFormat": 10}""")
        assertEquals(ManifestResult.TooNew(10), PackSource.load(newer, "de").result)
        assertNull(PackSource.load(newer, "de").source)
    }
}
