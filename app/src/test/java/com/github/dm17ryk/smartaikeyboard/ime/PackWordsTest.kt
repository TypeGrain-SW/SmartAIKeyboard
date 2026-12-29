package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The words of an installed language pack in the keyboard (#965): loaded, replaced, let go, and never the end of it. */
@RunWith(RobolectricTestRunner::class)
class PackWordsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app: Context = ApplicationProvider.getApplicationContext()
    private var installed: List<PackSource> = emptyList()
    private var heap = Long.MAX_VALUE
    private val repository = CorrectorRepository(app, freeHeap = { heap }, packs = { installed })

    @After
    fun tearDown() = repository.shutdown()

    /** A copy: the keyboard puts the compiled words beside the pack's files. */
    private val german by lazy {
        val dir = File(temp.root, "german").also { File(TestData.resourceDir, "langpacks/de").copyRecursively(it) }
        PackSource.load(dir, "de").source!!
    }

    /** A pack in a folder of its own, as each installed version is; a file of [missing] is listed and not there. */
    private fun pack(id: String, version: Int, files: Map<String, String>, missing: String? = null, fields: String = ""): PackSource {
        val dir = temp.newFolder()
        files.forEach { (name, text) -> if (name != missing) File(dir, name).writeText(text) }
        val listed = files.keys.joinToString { """"$it": {"sha256": "${"0".repeat(64)}", "bytes": 1}""" }
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 5, "kind": "language", "id": "$id", "version": $version, "name": "N", "englishName": "E", "script": "Latn", $fields
            "files": {$listed}}""",
        )
        return PackSource.load(dir, id).source!!
    }

    private val layoutOnly get() = pack("de", 1, emptyMap(), fields = "\"layoutOnly\": true,")

    /** Asks for [lang] and waits until the load ended; null when it gave no corrector. */
    private fun load(lang: String): Corrector? {
        repository.request(lang, CorrectorRepository.Keys(TestData.letterRows("en"), shiftKey = true))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        return repository.get(lang)
    }

    @Test
    fun `a downloaded language corrects and suggests with its pack's words`() {
        installed = listOf(german)
        val c = load("de")!!
        assertTrue(c.hasDictionary)
        assertTrue(c.isKnown("straße"))
        assertFalse(c.isKnown("street"))
        assertEquals("nicht", c.correct("nciht").autoCorrection)
        assertTrue("mädchen" in c.correct("mädc").suggestions.map { it.text })
    }

    @Test
    fun `the other files of a pack are read as well`() {
        val files = mapOf("words.tsv" to "der\t50\nberlin\t9\nblödmann\t5\n", "misspell.tsv" to "dre\tder\n", "names.tsv" to "Berlin\n", "rude.txt" to "blödmann\n")
        installed = listOf(pack("de", 1, files))
        val c = load("de")!!
        assertEquals("der", c.correct("dre").autoCorrection)
        assertEquals("Berlin", c.correct("berlin").autoCorrection)
        assertFalse("blödmann" in c.correct("blödman").suggestions.map { it.text })
    }

    @Test
    fun `a pack with only a layout knows the user's own words and changes none`() {
        installed = listOf(layoutOnly)
        val c = load("de")!!
        assertNull(repository.failure("de"))
        assertFalse(c.hasDictionary)
        assertNull(c.correct("hund").autoCorrection)
        assertTrue(c.addUserWord("hund", WordSource.TYPED))
        assertTrue(c.isKnown("hund"))
        assertTrue("hund" in c.correct("hunf").suggestions.map { it.text })

        val session = AutocorrectSession(object : TextTarget {
            override fun setComposing(text: CharSequence) = Unit
            override fun commit(text: CharSequence) = Unit
            override fun finishComposing() = Unit
            override fun deleteBefore(count: Int) = Unit
            override fun textBefore(count: Int): CharSequence = ""
            override fun composeBefore(count: Int, text: CharSequence) = Unit
        }) { c }
        assertFalse("another new word is no typo of the learned one", session.autoCorrectEnabled)
    }

    @Test
    fun `a missing or broken file leaves the language its layout`() {
        installed = listOf(pack("de", 1, mapOf("words.tsv" to "der\t5\n"), missing = "words.tsv"))
        assertNull(load("de"))
        assertEquals(CorrectorRepository.Failure.UNREADABLE, repository.failure("de"))

        // Nothing in it is a word: as a language without a list.
        installed = listOf(pack("de", 2, mapOf("words.tsv" to "\u0000\u0001 no list\n\t\t\n", "bigrams.tsv" to "?\n", "names.tsv" to "\t\u0000\n")))
        assertTrue(repository.packsChanged())
        assertFalse(load("de")!!.hasDictionary)
        assertNull(repository.failure("de"))
    }

    @Test
    fun `a bundled language whose pack is broken keeps the app's words`() {
        installed = listOf(pack("en", 1, mapOf("words.tsv" to "zorblax\t5\n"), missing = "words.tsv"))
        assertTrue(load("en")!!.isKnown("keyboard"))
        assertNull(repository.failure("en"))

        installed = listOf(pack("en", 2, mapOf("words.tsv" to "no words at all\n")))
        assertTrue(repository.packsChanged())
        assertTrue(load("en")!!.isKnown("keyboard"))
    }

    @Test
    fun `the words of a pack are mapped, not on the heap`() {
        installed = listOf(german)
        load("de")!!
        assertTrue(german.compiled.isFile)
        val before = german.compiled.lastModified()
        load("en")
        repository.dropSpare()
        load("de")!!
        assertEquals("made once", before, german.compiled.lastModified())
    }

    @Test
    fun `without memory to compile the words the language types on its layout and gets them later`() {
        installed = listOf(pack("de", 1, mapOf("words.tsv" to "der\t5\n")), pack("en", 1, mapOf("words.tsv" to "zorblax\t5\n")))
        heap = 1_000_000
        var now = 0L
        repository.clockMs = { now }
        assertNull(load("de"))
        assertEquals(CorrectorRepository.Failure.OUT_OF_MEMORY, repository.failure("de"))
        assertTrue("a bundled language has the app's words", load("en")!!.isKnown("keyboard"))
        assertNull(load("de"))
        heap = Long.MAX_VALUE
        assertNull("not at once", load("de"))
        now = 121_000 // the second failure in a row
        assertTrue(load("de")!!.isKnown("der"))
    }

    @Test
    fun `a switch away and back while a pack's words are compiled ends with the pack's words`() {
        installed = listOf(pack("en", 1, mapOf("words.tsv" to "zorblax\t5\n")))
        val steps = ArrayList<String>()
        lateinit var own: CorrectorRepository
        own = CorrectorRepository(
            app,
            // Asked by the worker as it begins to compile: the user goes to Hebrew.
            freeHeap = {
                if (Thread.currentThread().name == "corrector-loader" && steps.isEmpty()) {
                    steps += "away"
                    own.request("he", keys)
                }
                Long.MAX_VALUE
            },
            // Asked by the next build that has its words: the user is back.
            personalData = {
                if (steps == listOf("away")) {
                    steps += "back"
                    own.request("en", keys)
                }
                PersonalData.of(app)
            },
            packs = { installed },
        )
        try {
            own.request("en", keys)
            repeat(3) { own.awaitWorker() }
            assertEquals(listOf("away", "back"), steps)
            assertTrue(own.get("en")!!.isKnown("zorblax"))
            assertNull(own.failure("en"))
        } finally {
            own.shutdown()
        }
    }

    /** A keyboard with [langs] on, typing in the first; [compiling] gives the free heap, asked as a pack is compiled ahead. */
    private fun ahead(vararg langs: String, compiling: (CorrectorRepository) -> Long, check: (CorrectorRepository, pause: () -> Unit) -> Unit) {
        lateinit var own: CorrectorRepository
        own = CorrectorRepository(
            app,
            freeHeap = {
                val compiles = Thread.currentThread().let { it.name == "corrector-ahead" && it.stackTrace.any { at -> at.className.endsWith(".PackLexicons") } }
                if (compiles) compiling(own) else Long.MAX_VALUE
            },
            packs = { installed },
        )
        try {
            own.request(langs[0], keys)
            own.keepReady(langs.toList()) { keys }
            check(own) {
                own.awaitWorker()
                shadowOf(Looper.getMainLooper()).idleFor(CorrectorRepository.PAUSE_MS, TimeUnit.MILLISECONDS)
                own.awaitBackground()
                shadowOf(Looper.getMainLooper()).idle()
            }
        } finally {
            own.shutdown()
        }
    }

    private val keys = CorrectorRepository.Keys(TestData.letterRows("en"), shiftKey = true)

    @Test
    fun `the words of a pack are compiled ahead while another language is in use`() {
        val pack = pack("de", 1, mapOf("words.tsv" to "der\t5\n"))
        installed = listOf(pack)
        ahead("en", "de", compiling = { Long.MAX_VALUE }) { own, pause ->
            repeat(3) { pause() }
            assertEquals(listOf("en", "de"), own.kept())
            assertTrue(pack.compiled.isFile)
            assertTrue(own.loaded("de")!!.isKnown("der"))
        }
    }

    @Test
    fun `compiling a pack ahead stops when another language is asked for, and is done later`() {
        val pack = pack("de", 1, mapOf("words.tsv" to "der\t5\n"))
        installed = listOf(pack)
        var compiled: Boolean? = null
        ahead("en", "de", "he", compiling = { own ->
            if (compiled == null) {
                compiled = false
                own.request("he", keys)
            }
            Long.MAX_VALUE
        }) { own, pause ->
            repeat(8) {
                pause()
                if (compiled == false && own.get("he") == null) compiled = pack.compiled.isFile
            }
            assertEquals("stopped at once", false, compiled)
            assertNotNull(own.get("he"))
            assertEquals(setOf("en", "de", "he"), own.kept().toSet())
            assertTrue(own.loaded("de")!!.isKnown("der"))
        }
    }

    @Test
    fun `without memory to compile a pack ahead the app's own words are not held in its place`() {
        installed = listOf(pack("he", 1, mapOf("words.tsv" to "zorblax\t5\n")))
        var asked = 0
        ahead("en", "he", compiling = { asked++; 0L }) { own, pause ->
            repeat(3) { pause() }
            assertTrue(asked > 0)
            assertEquals(listOf("en"), own.kept())
        }
    }
    @Test
    fun `a language with only a layout is not counted on for the room of the next one`() {
        installed = listOf(layoutOnly)
        load("de")
        load("en")
        assertEquals(listOf("en", "de"), repository.kept())
        // Too little to build Russian beside English, and letting German go gives nothing back.
        heap = 26L * 1024 * 1024
        assertNotNull(load("ru"))
        assertEquals(listOf("ru"), repository.kept())
    }

    @Test
    fun `an update brings its words, and a removed pack takes them along`() {
        installed = listOf(pack("de", 1, mapOf("words.tsv" to "alt\t5\n")))
        val old = load("de")!!
        old.addUserWord("meins", WordSource.HAND)
        assertFalse("nothing changed", repository.packsChanged())
        assertSame(old, repository.get("de"))

        installed = listOf(pack("de", 2, mapOf("words.tsv" to "neu\t5\n")))
        assertTrue(repository.packsChanged())
        assertNull(repository.get("de"))
        val new = load("de")!!
        assertTrue(new.isKnown("neu"))
        assertFalse(new.isKnown("alt"))
        assertTrue("what the user taught it stays", new.isKnown("meins"))

        // Left for another language and kept for a switch back, then removed.
        load("en")
        assertEquals(listOf("en", "de"), repository.kept())
        installed = emptyList()
        assertFalse("the language in use has the files it had", repository.packsChanged())
        assertEquals(listOf("en"), repository.kept())
    }

    @Test
    fun `the same version downloaded again takes the place of a broken one`() {
        val broken = pack("de", 1, mapOf("words.tsv" to "der\t5\n"), missing = "words.tsv")
        installed = listOf(broken)
        assertNull(load("de"))
        File(broken.dir, "words.tsv").writeText("der\t5\n")
        File(broken.dir, PackSource.MANIFEST).setLastModified(1_000_000L)
        installed = listOf(PackSource.load(broken.dir, "de").source!!)
        assertTrue(repository.packsChanged())
        assertTrue(load("de")!!.isKnown("der"))
    }

    @Test
    fun `a file read while its pack was replaced is read again from the new one`() {
        val old = pack("de", 1, mapOf("words.tsv" to "der\t5\n", "phrases.tsv" to "alt\n"))
        val new = pack("de", 2, mapOf("words.tsv" to "der\t5\n", "phrases.tsv" to "neu\n"))
        installed = listOf(old)
        var reads = 0
        lateinit var cache: LanguageCache<String>
        cache = LanguageCache({ installed }, { error("not bundled") }) { _, source ->
            reads++
            source.open(LanguageEntry.PHRASES)!!.use { it.readLine() }.also {
                // The update comes, and the keyboard forgets what it read, before this read is kept.
                if (source === old) { installed = listOf(new); cache.clear() }
            }
        }
        assertEquals("alt", cache["de"])
        assertEquals("neu", cache["de"])
        assertEquals("neu", cache["de"])
        assertEquals("kept from then on", 2, reads)
    }

    @Test
    fun `the small files come from the pack too`() {
        installed = listOf(pack("de", 1, mapOf("words.tsv" to "der\t5\n", "phrases.tsv" to "guten morgen\n")))
        val phrases = LanguageSources.source(app.assets, installed, "de").open(LanguageEntry.PHRASES)
        assertEquals("guten morgen", phrases?.use { it.readLine() })
        // A pack of a bundled language that has no words leaves it the app's files, all of them.
        val layouts = pack("en", 1, emptyMap())
        assertFalse(LanguageSources.source(app.assets, listOf(layouts), "en") is PackSource)
        // And a language nobody has reads as one without files.
        assertNull(LanguageSources.source(app.assets, emptyList(), "de").open(LanguageEntry.WORDS))
    }
}