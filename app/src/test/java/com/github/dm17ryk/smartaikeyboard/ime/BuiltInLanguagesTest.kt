package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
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
            for (entry in listOf(LanguageEntry.WORDS, LanguageEntry.PHRASES, LanguageEntry.EMOJI)) {
                val first = source.open(entry)?.use { it.readLine() }
                val folder = if (entry == LanguageEntry.WORDS) "dict" else entry.name.lowercase()
                val expected = File(TestData.assetsDir, "$folder/$lang.txt").bufferedReader(Charsets.UTF_8).use { it.readLine() }
                assertEquals("$lang $entry", expected, first)
            }
        }
        assertNull(BuiltInLanguages.source(assets, "he").open(LanguageEntry.NAMES))
    }

    @Test
    fun `a language the app does not bundle has no words`() {
        assertNull(BuiltInLanguages.source(assets, "xx").open(LanguageEntry.WORDS))
    }
}
