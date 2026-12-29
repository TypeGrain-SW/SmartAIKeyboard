package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.KnownLanguages
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.Phrases
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import java.io.File
import java.lang.Character.UnicodeScript
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The marks inside the words of an installed pack (#994): the "·" of a small Catalan one, written like a letter. */
@RunWith(RobolectricTestRunner::class)
class PackWordMarksTest {

    /** An editor with the cursor at the end of its text. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composing = -1
        override fun setComposing(text: CharSequence) {
            clear()
            if (text.isNotEmpty()) composing = this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composing = -1 }
        override fun deleteBefore(count: Int) = text.setLength(maxOf(0, text.length - count))
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composing = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composing >= 0) text.setLength(composing)
            composing = -1
        }
        override fun toString() = text.toString()
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val repository = CorrectorRepository(ctx, freeHeap = { Long.MAX_VALUE }, packs = { LanguagePacks.store(ctx).installed() })
    private val editor = Editor()
    private var corrector: Corrector? = null
    private val learner = FinalEditLearner { corrector }
    private val committed = ArrayList<CommittedWord>()
    private val session = AutocorrectSession(editor) { corrector }.also { s ->
        s.onCommitted = { committed += it; learner.onCommitted(it) }
        s.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        s.rejectedHere = learner::rejectedHere
    }

    @Before
    fun setUp() = LanguagePacks.reset()

    @After
    fun tearDown() {
        repository.shutdown()
        LanguagePacks.reset()
    }

    /** Puts the pack on the phone, as an install leaves it; [rules] are the rules of its manifest. */
    private fun install(rules: String = """"wordMarks": "·", "letterMarks": "·"""") {
        val dir = File(ctx.noBackupFilesDir, "langpacks/ca/1").apply { mkdirs() }
        val words = listOf("de" to 900, "el" to 800, "al" to 700, "gran" to 350, "escola" to 300, "anem" to 250,
            "cel·la" to 150, "col·legi" to 400, "paral·lel" to 200, "intel·ligent" to 100)
        File(dir, "words.tsv").writeText(words.joinToString("") { (word, count) -> "$word\t$count\n" })
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 6, "minFormat": 6, "kind": "language", "id": "ca", "version": 1, "name": "Català", "englishName": "Catalan",
            "script": "Latn", "layouts": ["qwerty"], "rules": {$rules},
            "files": {"words.tsv": {"sha256": "${"0".repeat(64)}", "bytes": ${File(dir, "words.tsv").length()}}}}""",
        )
        LanguagePacks.reset()
        assertEquals(listOf("ca"), LanguagePacks.store(ctx).installed().map { it.id })
    }

    private fun load(lang: String = "ca"): Corrector {
        repository.request(lang, CorrectorRepository.Keys(TestData.letterRows("en"), shiftKey = true))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        return repository.get(lang)!!
    }

    private fun installed(): Corrector {
        install()
        return load().also { it.personal = PersonalModel("ca"); corrector = it }
    }

    private fun type(text: String) = text.forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }

    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    private fun send() {
        session.reset()
        learner.finish(editor.toString())
        learner.newField()
        editor.text.setLength(0)
    }

    @Test
    fun `a word with the mark is typed as one word`() {
        installed()
        type("col·legi")
        assertEquals("col·legi", session.currentWord)
        type(" ")
        assertEquals("col·legi ", editor.toString())
        assertEquals(listOf("col·legi"), committed.map { it.typed })
    }

    @Test
    fun `a word with the mark is corrected`() {
        val c = installed()
        assertTrue(c.isKnown("col·legi"))
        type("el col·lgei ")
        assertEquals("el col·legi ", editor.toString())
    }

    @Test
    fun `a mark that is not between two letters keeps the word as typed`() {
        installed()
        type("esocla· · ·esocla ")
        assertEquals("esocla· · ·esocla ", editor.toString())
        assertEquals(emptyList<String>(), committed.filter { it.corrected }.map { it.typed })
    }

    @Test
    fun `a corrected word with the mark is undone as one`() {
        installed()
        type("col·lgei ")
        backspace()
        assertEquals("col·lgei", editor.toString())
        type(" ")
        assertEquals("col·lgei ", editor.toString())
    }

    @Test
    fun `a word with the mark is learned as one`() {
        val c = installed()
        type("col·lectiu ")
        send()
        assertEquals(1.0, c.personal!!.wordCount("col·lectiu"), 0.0)
        assertEquals(0.0, c.personal!!.wordCount("col"), 0.0)
        assertEquals(0.0, c.personal!!.wordCount("lectiu"), 0.0)
    }

    @Test
    fun `the word before is read whole, also when a pair of words is learned`() {
        assertEquals("la", AutocorrectSession.previousWordOf("cel·la ", atFieldStart = true))
        val c = installed()
        assertEquals("cel·la", AutocorrectSession.previousWordOf("cel·la ", atFieldStart = true))
        assertEquals("la", AutocorrectSession.previousWordOf("·la ", atFieldStart = true))
        assertEquals("Hebrew as before", "ל", AutocorrectSession.previousWordOf("צה״ל ", atFieldStart = true))
        type("cel·la gran ")
        send()
        assertEquals(1.0, c.personal!!.pairCount("cel·la", "gran"), 0.0)
        assertEquals(0.0, c.personal!!.pairCount("la", "gran"), 0.0)
    }

    @Test
    fun `a phrase with such a word is learned and matched`() {
        assertFalse(Phrases.isWord("col·legi"))
        val c = installed()
        type("anem al col·legi ")
        send()
        assertEquals(1.0, c.personal!!.phraseCount("anem al col·legi"), 0.0)
        assertEquals(listOf("al", "col·legi"), Phrases.wordsBefore("al col·legi ", cutOff = false))
    }

    @Test
    fun `a blocked word is no part of a longer word with the mark`() {
        val blocked = BlockedWords.of(listOf("la"))
        assertTrue(blocked.hits("cel·la"))
        install()
        assertFalse(blocked.hits("cel·la"))
        assertTrue(blocked.hits("a la cel·la"))
        assertTrue(BlockedWords.of(listOf("cel·la")).hits("la cel·la!"))
        assertTrue(LanguagePacks.store(ctx).remove("ca"))
        assertTrue(blocked.hits("cel·la"))
    }

    @Test
    fun `the cursor put into a word with the mark finds all of it`() {
        val c = installed()
        for (cursor in 3..11) {
            val text = "el col·lgei de"
            val found = CursorWord.find(text.take(cursor), true, text.drop(cursor), true, UnicodeScript.LATIN, c.letterMarks)
            assertEquals("cursor at $cursor", "col·lgei", found?.word)
            assertEquals("col·legi", c.correct(found!!.checked).autoCorrection)
        }
    }

    @Test
    fun `the deletion of a word takes the word with its mark`() {
        assertEquals(4, TextUnits.wordBack("el col·legi"))
        install()
        assertEquals(8, TextUnits.wordBack("el col·legi"))
        assertEquals(8, TextUnits.wordForward("col·legi de"))
    }

    @Test
    fun `typed while the dictionary loads it is one word and stays`() {
        install()
        type("col·legi ")
        corrector = load()
        session.onCorrectorReady()
        assertEquals("col·legi ", editor.toString())
        assertEquals(listOf("col·legi"), committed.map { it.typed })
    }

    @Test
    fun `typed while a language loads that does not write the mark it is not learned there`() {
        install()
        type("col·legi teh ")
        corrector = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        session.onCorrectorReady()
        assertEquals("col·legi the ", editor.toString())
        assertEquals(listOf("teh"), committed.map { it.typed })
        send()
        assertEquals(0.0, corrector!!.personal!!.wordCount("col·legi"), 0.0)
    }

    @Test
    fun `an apostrophe among the marks of a pack changes no contraction`() {
        install(""""wordMarks": "'’·", "letterMarks": "'·"""")
        assertEquals(KnownLanguages.wordMarks + "·", WordMarks.all)
        assertEquals("·", WordMarks.letters)
        assertFalse(AutocorrectSession.isWordChar('\''))
        assertFalse(AutocorrectSession.isWordChar('’'))
        assertEquals(listOf("don", "t"), FinalEditLearner.tokens("don't"))
    }

    @Test
    fun `under a language that does not write the mark the word stays as typed`() {
        install()
        corrector = TestData.corrector("en")
        type("col·legi teh ")
        assertEquals("col·legi the ", editor.toString())
        assertNull(CursorWord.find("col·", true, "legi", true, UnicodeScript.LATIN, corrector!!.letterMarks))
    }

    @Test
    fun `a pack that does not say so has its words never checked, as Hebrew has`() {
        install(""""wordMarks": "·"""")
        corrector = load().also { it.personal = PersonalModel("ca") }
        type("col·lgei ")
        assertEquals("col·lgei ", editor.toString())
        assertEquals("", WordMarks.letters)
        assertTrue('·' in WordMarks)
    }

    @Test
    fun `the pack removed in the middle of a word leaves a keyboard that types`() {
        installed()
        type("el col·le")
        LanguagePacks.store(ctx).remove("ca") // its answer is not asked: Windows keeps the file of the mapped words
        assertEquals(emptyList<PackSource>(), LanguagePacks.store(ctx).installed())
        assertFalse('·' in WordMarks)
        type("gi ")
        assertEquals("el col·legi ", editor.toString())
        corrector = TestData.corrector("en")
        type("teh ")
        assertEquals("el col·legi the ", editor.toString())
        send()
        assertEquals(listOf("col", "legi"), FinalEditLearner.tokens("col·legi"))
    }

    @Test
    fun `the marks follow the packs on the phone`() {
        assertEquals(KnownLanguages.wordMarks, WordMarks.all)
        assertEquals("", WordMarks.letters)
        install()
        assertEquals(KnownLanguages.wordMarks + "·", WordMarks.all)
        assertEquals("·", WordMarks.letters)
        assertEquals(listOf("col·legi"), FinalEditLearner.tokens("Col·legi"))
        assertTrue(LanguagePacks.store(ctx).remove("ca"))
        assertEquals(KnownLanguages.wordMarks, WordMarks.all)
        assertEquals("", WordMarks.letters)
    }

    @Test
    fun `Hebrew acronyms stay as typed beside the pack`() {
        install()
        corrector = TestData.corrector("he")
        for (word in listOf("צה״ל", "צ׳רלי")) {
            type(word)
            assertEquals(word, session.currentWord)
            type(" ")
            assertEquals("$word ", editor.toString())
            assertNull(CursorWord.find(word, true, "", true, UnicodeScript.HEBREW, corrector!!.letterMarks))
            session.reset()
            editor.text.setLength(0)
        }
        assertEquals("", corrector!!.letterMarks)
    }
}
