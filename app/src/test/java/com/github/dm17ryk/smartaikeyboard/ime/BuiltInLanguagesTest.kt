package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.ProperNouns
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The app's own assets, read through the bundled languages' sources (#476). */
@RunWith(RobolectricTestRunner::class)
class BuiltInLanguagesTest {

    private val assets = ApplicationProvider.getApplicationContext<Context>().assets

    @Test
    fun `the app's assets give each language its files and rules`() {
        for (lang in listOf("en", "ru", "he")) {
            val source = BuiltInLanguages.source(assets, lang)
            assertSame(lang, LanguageRules.builtIn(lang), source.rules)
            for (entry in listOf(LanguageEntry.PHRASES, LanguageEntry.EMOJI)) {
                val first = source.open(entry)?.use { it.readLine() }
                val expected = File(TestData.assetsDir, "${entry.name.lowercase()}/$lang.txt").bufferedReader(Charsets.UTF_8).use { it.readLine() }
                assertEquals("$lang $entry", expected, first)
            }
            // The packaged assets carry the compiled word list only (#698): its text stays in the source.
            assertNull("$lang WORDS", source.open(LanguageEntry.WORDS))
            assertNull("$lang BIGRAMS", source.open(LanguageEntry.BIGRAMS))
        }
        assertNull(BuiltInLanguages.source(assets, "he").open(LanguageEntry.NAMES))
    }

    /**
     * The names lists ship with the app (#743): a build reads its own assets/names, " ^" lines and all,
     * and no bundled pack lists a names file, so no build reads a list newer than itself.
     */
    @Test
    fun `the names lists are the app's own, and no bundled pack brings one`() {
        for (lang in listOf("en", "ru")) {
            val read = BuiltInLanguages.source(assets, lang).open(LanguageEntry.NAMES)!!.use { it.readLines() }
            assertEquals(lang, File(TestData.assetsDir, "names/$lang.txt").readLines(Charsets.UTF_8), read)
        }
        val ru = BuiltInLanguages.source(assets, "ru").open(LanguageEntry.NAMES)!!.use { ProperNouns.load(it) }
        assertTrue(ru.isCapitalOnly("Юля"))
        for (lang in listOf("en", "ru", "he")) {
            val manifest = File(TestData.assetsDir, "langpacks/$lang/manifest.json").readText(Charsets.UTF_8)
            assertFalse(lang, LanguageManifest.fileOf(LanguageEntry.NAMES) in manifest)
        }
    }

    @get:Rule
    val temp = TemporaryFolder()

    /** #644: the build bundles each word list compiled; the app maps a copy of it. */
    @Test
    fun `the app's assets give each language its compiled word list, mapped`() {
        val dir = File(temp.root, "lexicons")
        assertEquals(setOf("en.lex", "ru.lex", "he.lex"), BuiltInLanguages.compiledLists(assets).toSet())
        for (lang in listOf("en", "ru", "he")) {
            val misspellings = TestData.misspellings(lang)
            val source = BuiltInLanguages.source(assets, lang, LexiconCopies(dir, "1"))
            val lexicon = Languages.lexicon(source, misspellings) { reason, e -> throw AssertionError(reason, e) }!!
            assertTrue(lang, lexicon.isMapped)
            assertEquals(lang, TestData.lexicon(lang).size, lexicon.size)
            assertTrue(lang, File(dir, "$lang.lex").isFile)
        }
        // Without a folder for the copies, the compiled file is read into the heap (#698): the same words.
        val reasons = ArrayList<String>()
        val read = Languages.lexicon(BuiltInLanguages.source(assets, "en"), TestData.misspellings("en")) { r, _ -> reasons += r }!!
        assertTrue(read.inHeap)
        assertEquals(TestData.lexicon("en").words(), read.words())
        assertEquals(1, reasons.size)
    }

    @Test
    fun `a language the app does not bundle has no words`() {
        assertNull(BuiltInLanguages.source(assets, "xx").open(LanguageEntry.WORDS))
    }
}
