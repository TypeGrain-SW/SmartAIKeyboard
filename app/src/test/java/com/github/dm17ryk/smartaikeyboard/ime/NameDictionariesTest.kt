package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The dictionary's say on names for the Learned words page (#811): the keyboard's own copy, mapped, and the same rule as the corrector's. */
@RunWith(RobolectricTestRunner::class)
class NameDictionariesTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val lexicons = File(app.noBackupFilesDir, "lexicons")

    /** What the keyboard does when a language loads: copies the compiled word list and checks it. */
    private fun keyboardLoads(lang: String) {
        val copies = LexiconCopies(lexicons, installStamp(app))
        val misspellings = Languages.misspellings(BuiltInLanguages.source(app.assets, lang))
        Languages.lexicon(BuiltInLanguages.source(app.assets, lang, copies), misspellings) { reason, e -> throw AssertionError(reason, e) }!!
    }

    @Test
    fun `no rules, and nothing copied, while the keyboard has made no checked copy`() {
        assertNull(NameDictionaries.open(app, "en"))
        assertFalse("the page makes no copy of its own", lexicons.exists() && lexicons.listFiles().orEmpty().isNotEmpty())
    }

    @Test
    fun `with the keyboard's checked copy it says what the corrector says, for English and Russian`() {
        for ((lang, words) in mapOf(
            "en" to listOf("will", "rose", "Anna", "the", "zorbex", "McZorbex"),
            "ru" to listOf("Вера", "спасибо", "Юля", "Линар", "зорбекс"),
        )) {
            keyboardLoads(lang)
            val rules = NameDictionaries.open(app, lang)
            assertNotNull(lang, rules)
            val corrector = TestData.corrector(lang, withNames = true)
            for (word in words) {
                assertEquals("$lang $word ordinary", corrector.isOrdinaryWord(word), rules!!.isOrdinaryWord(word))
                assertEquals("$lang $word capital-only", corrector.isCapitalOnly(word), rules.isCapitalOnly(word))
            }
        }
        assertTrue(NameDictionaries.open(app, "en")!!.isOrdinaryWord("will"))
        assertFalse(NameDictionaries.open(app, "en")!!.isOrdinaryWord("zorbex"))
        assertTrue(NameDictionaries.open(app, "ru")!!.isCapitalOnly("Юля"))
    }

    @Test
    fun `a copy this install did not check, or a damaged one, gives no rules`() {
        keyboardLoads("en")
        File(lexicons, "en.lex.checked").writeText("another install")
        assertNull("not checked in this install", NameDictionaries.open(app, "en"))
        File(lexicons, "en.lex.checked").writeText(installStamp(app))
        assertNotNull(NameDictionaries.open(app, "en"))
        // A file that cannot be read, written here and never mapped (Windows keeps a mapped file from being written).
        File(lexicons, "he.lex").writeBytes(ByteArray(10))
        File(lexicons, "he.lex.checked").writeText(installStamp(app))
        assertNull(NameDictionaries.open(app, "he"))
    }

    @Test
    fun `a language the app does not bundle has no rules`() {
        assertNull(NameDictionaries.open(app, "xx"))
    }
}
