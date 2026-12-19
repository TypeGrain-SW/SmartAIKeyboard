package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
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
        File(newer, PackSource.MANIFEST).writeText("""{"format": 5, "minFormat": 4}""")
        assertEquals(ManifestResult.TooNew(4), PackSource.load(newer, "de").result)
        assertNull(PackSource.load(newer, "de").source)
    }
}
