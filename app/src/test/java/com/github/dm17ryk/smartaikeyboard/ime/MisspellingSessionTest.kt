package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Known misspellings put right while typing, with a space where the right form has one (#205). */
class MisspellingSessionTest {

    /** Editor with the cursor at the end and an optional composing region, like InputConnection. */
    private class FakeEditor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1

        override fun setComposing(text: CharSequence) {
            clearComposing()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clearComposing(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))

        private fun clearComposing() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val editor = FakeEditor()
    private val ru = TestData.corrector("ru")
    private val session = AutocorrectSession(editor) { ru }
    private val committed = ArrayList<CommittedWord>()

    init {
        session.onCommitted = { committed += it }
    }

    private fun type(s: String) {
        for (ch in s) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() || ch == '-' -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    @Test
    fun `a glued misspelling is put in as two words`() {
        type("вобщем ")
        assertEquals("в общем ", editor.toString())
        assertEquals(CommittedWord("вобщем", "в общем", corrected = true, touches = committed.last().touches, id = 1, startOfSentence = true), committed.last())
    }

    @Test
    fun `a misspelling is put right with the case typed`() {
        type("Вобщем, сдесь хорошо. Сдесь ")
        assertEquals("В общем, здесь хорошо. Здесь ", editor.toString())
    }

    @Test
    fun `a hyphenated misspelling keeps its particle`() {
        type("вобщем-то да ")
        assertEquals("в общем-то да ", editor.toString())
    }

    @Test
    fun `the right words typed apart stay as typed`() {
        type("в общем, потому что так ")
        assertEquals("в общем, потому что так ", editor.toString())
    }

    @Test
    fun `the next word after the correction is typed as usual`() {
        type("вобщем всё ")
        assertEquals("в общем всё ", editor.toString())
    }

    /** "be live" are two words: they never join into "belive" put right as "believe" (#209 review). */
    @Test
    fun `two words that spell a misspelling together stay apart`() {
        val enEditor = FakeEditor()
        val en = TestData.corrector("en")
        val enSession = AutocorrectSession(enEditor) { en }
        for (ch in "the show will be live tonight ") if (ch == ' ') enSession.onSpace() else enSession.onLetter(ch.toString())
        assertEquals("the show will be live tonight ", enEditor.toString())
    }

    @Test
    fun `Delete restores the misspelling, and keeping it teaches it once an earlier message kept it too`() {
        type("вобщем ")
        backspace()
        assertEquals("вобщем", editor.toString())
        type(" ")
        assertEquals("вобщем ", editor.toString())
        assertFalse(ru.isKnown("вобщем")) // one undo is not enough (#89)
        ru.personal = PersonalModel("ru").also { it.learnWord(null, "вобщем") } // kept in an earlier message
        type("вобщем ")
        backspace()
        type(" вобщем ")
        assertEquals("вобщем вобщем вобщем ", editor.toString())
    }
}
