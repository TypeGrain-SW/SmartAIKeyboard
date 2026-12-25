package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A capital at the start of a sentence is the sentence's, not the user's (#679): every path that hands the
 * learner a word says whether the word began a sentence, or an undone capital there would stop a name.
 */
class SentenceStartSessionTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private class Setup(lang: String, corrector: () -> Corrector? = { TestData.corrector(lang) }) {
        val editor = Editor()
        val loaded: Corrector? = corrector()
        var current: Corrector? = loaded
        val session = AutocorrectSession(editor) { current }
        val committed = ArrayList<CommittedWord>()

        init {
            session.onCommitted = { w -> repeat(minOf(w.replaces, committed.size)) { committed.removeAt(committed.lastIndex) }; committed += w }
        }

        fun type(text: String) {
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
        }
    }

    private val en = Setup("en")

    @Test
    fun `a word picked from the strip at the start of the field says so, in the middle it does not`() {
        en.type("anna")
        en.session.pick("Anna")
        assertEquals("Anna ", en.editor.toString())
        assertTrue(en.committed.last().picked)
        assertTrue("a pick at the field start", en.committed.last().startOfSentence)

        val middle = Setup("en")
        middle.type("we met anna")
        middle.session.pick("Anna")
        assertTrue(middle.committed.last().picked)
        assertEquals("a pick after a word", false, middle.committed.last().startOfSentence)

        val afterPeriod = Setup("en")
        afterPeriod.type("we met. anna")
        afterPeriod.session.pick("Anna")
        assertTrue("a pick after a period", afterPeriod.committed.last().startOfSentence)
    }

    @Test
    fun `a word picked at the cursor says so through its head`() {
        val atStart = CursorWord("don't", 3, com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START, "don", "'t")
        assertTrue(atStart.headPick("don't", 1)!!.startOfSentence)
        val inMiddle = CursorWord("don't", 3, "we", "don", "'t")
        assertEquals(false, inMiddle.headPick("don't", 1)!!.startOfSentence)
    }

    @Test
    fun `a split at the start of the field says so, after a word it does not`() {
        val ru = Setup("ru")
        ru.type("какты думаешь ")
        assertEquals("как ты думаешь ", ru.editor.toString())
        assertTrue(ru.committed.first { it.typed == "какты думаешь" }.startOfSentence)

        val later = Setup("ru")
        later.type("ну какты думаешь ")
        assertEquals("ну как ты думаешь ", later.editor.toString())
        assertEquals(false, later.committed.first { it.typed == "какты думаешь" }.startOfSentence)
    }

    @Test
    fun `the word before the last one read again at the start of the field says so`() {
        en.type("th violin ")
        assertEquals("the violin ", en.editor.toString())
        assertTrue(en.committed.first { it.typed == "th" }.startOfSentence)

        val later = Setup("en")
        later.type("of th violin ")
        assertEquals("of the violin ", later.editor.toString())
        assertEquals(false, later.committed.first { it.typed == "th" }.startOfSentence)
    }

    @Test
    fun `a word checked late at the start of the field says so`() {
        val ru = TestData.corrector("ru")
        val s = Setup("ru") { null }
        s.session.whyNoCorrector = { "loading" }
        s.type("привкт ")
        s.current = ru
        s.session.onCorrectorReady()
        assertEquals("привет ", s.editor.toString())
        assertTrue(s.committed.first { it.typed == "привкт" }.startOfSentence)
    }
}
