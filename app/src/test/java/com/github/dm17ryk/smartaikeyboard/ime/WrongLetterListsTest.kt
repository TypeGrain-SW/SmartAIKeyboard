package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The words of a downloaded language for the offers of a word typed on the wrong letters (#982). */
@RunWith(RobolectricTestRunner::class)
class WrongLetterListsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val english = KeyboardLanguage.all(app).first { it.id == "en" }
    /** Any language only a pack has; its page is of no matter here. */
    private val bulgarian = KeyboardLanguage.all(app).first { it.id == "ru" }.copy(id = "bg")
    private var installed: List<PackSource> = emptyList()

    /** New each time: one that found no words does not look again at once. */
    private fun lists() = WrongLetterLists(
        app, keysOf = { l -> CorrectorRepository.Keys(l.spec.letterRows.map { row -> row.keys.map { it.label } }, l.spec.cased) },
        learned = { null }, packs = { installed },
    )

    private fun WrongLetterLists.pages() = pages(asked(english, listOf(english, bulgarian))!!)

    private fun pack(version: Int, words: String): PackSource {
        val dir = temp.newFolder()
        File(dir, "words.tsv").writeText(words)
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 1, "kind": "language", "id": "bg", "version": $version, "name": "N", "englishName": "E", "script": "Cyrl",
            "files": {"words.tsv": {"sha256": "${"0".repeat(64)}", "bytes": ${words.toByteArray().size}}}}""",
        )
        return PackSource.load(dir, "bg").source!!
    }

    private fun compile(pack: PackSource) = assertTrue(LanguagePacks.lexicons(app) { Long.MAX_VALUE }.prepare(pack))

    @Test
    fun `a downloaded language takes part once its words are compiled, and nothing is compiled for an offer`() {
        val pack = pack(1, "здравей\t5\n")
        installed = listOf(pack)
        assertTrue(lists().pages().isEmpty())
        assertFalse(pack.compiled.exists())
        compile(pack)
        val page = lists().pages().single()
        assertEquals("bg", page.lang)
        assertTrue(page.lexicon.contains("здравей"))
    }

    @Test
    fun `every language of another page is asked, and none of this one's`() {
        val shared = english.copy(shares = listOf(english.copy(id = "es")))
        fun others(here: KeyboardLanguage) = lists().asked(here, listOf(shared, bulgarian))!!.others.map { it.first }
        assertEquals(listOf("en", "es"), others(bulgarian))
        assertEquals(listOf("bg"), others(shared))
    }

    @Test
    fun `a language that shares the letters is read on the keys of this page`() {
        val rows = english.spec.letterRows.map { row -> row.keys.map { it.label } }
        fun corrector(rows: List<List<String>>) = Languages.buildCorrector(TestData.source("en").rules, Lexicon.build(mapOf("zeit" to 5L)), rows, true)
        val page = corrector(rows)
        val other = corrector(rows.reversed())
        val shared = english.copy(shares = listOf(english.copy(id = "de")))
        assertNotSame(page.keyGeometry, other.keyGeometry)
        assertEquals(null, lists().shared(shared, listOf(shared), page) { null })
        assertEquals("en", lists().shared(shared, listOf(shared), page) { other }!!.reading("", null, emptyList(), emptyList()).lead.lang)
        assertSame(page.keyGeometry, other.keyGeometry)
        assertEquals("other letters", null, lists().shared(english, listOf(english, bulgarian), page) { other })
    }

    @Test
    fun `an update brings its words, and a removed pack takes them along`() {
        val old = pack(1, "старо\t5\n").also(::compile)
        val new = pack(2, "ново\t5\n").also(::compile)
        val lists = lists()
        installed = listOf(old)
        assertTrue(lists.pages().single().lexicon.contains("старо"))
        installed = listOf(new)
        assertTrue(lists.pages().single().lexicon.contains("ново"))
        assertFalse(lists.pages().single().lexicon.contains("старо"))
        installed = emptyList()
        assertTrue(lists.pages().isEmpty())
    }
}