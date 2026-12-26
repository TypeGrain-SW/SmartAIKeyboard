package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Test

/** Hebrew words with a geresh typed through the session, with the apostrophe, with the geresh and without any (#761). */
class GereshTypingTest {
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1
        override fun setComposing(text: CharSequence) { clear(); composingStart = this.text.length; this.text.append(text); if (text.isEmpty()) composingStart = -1 }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) { composingStart = maxOf(0, this.text.length - count); setComposing(text) }
        private fun clear() { if (composingStart >= 0) text.setLength(composingStart); composingStart = -1 }
        override fun toString() = text.toString()
    }

    private val he = TestData.corrector("he")

    /** "אכלתי [word] " typed key by key; the apostrophe arrives as a separator, the geresh as a letter. */
    private fun typed(word: String): String {
        val editor = Editor()
        val session = AutocorrectSession(editor) { he }
        for (ch in "אכלתי ") if (ch == ' ') session.onSpace() else session.onLetter(ch.toString())
        for (ch in word) if (ch == '\'') session.onSeparator("'") else session.onLetter(ch.toString())
        session.onSpace()
        return editor.toString()
    }

    @Test
    fun `a word with a geresh stays as typed, with either mark`() {
        for (w in listOf("צ'יפס", "ג'ינס", "ג'ירפה", "צ'כיה", "ג'ון")) {
            assertEquals("אכלתי $w ", typed(w))
            val geresh = w.replace('\'', '׳')
            assertEquals("אכלתי $geresh ", typed(geresh))
        }
    }

    @Test
    fun `a word typed without the geresh that is no word gets it, a word is left`() {
        assertEquals("אכלתי ג'ירפה ", typed("גירפה"))
        for (w in listOf("גינס", "ציפס", "גון")) assertEquals("אכלתי $w ", typed(w))
    }
}
