package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Test

/** Hyphens put back while typing, and Delete right after taking them out again (#177). */
class HyphenSessionTest {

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
    fun `a word typed without its hyphen gets it back, and Delete restores what was typed`() {
        type("ктото ")
        assertEquals("кто-то ", editor.toString())
        backspace()
        assertEquals("ктото", editor.toString())
    }

    @Test
    fun `two words split by a space become the hyphenated word, and Delete splits them again`() {
        type("кто то ")
        assertEquals("кто-то ", editor.toString())
        // Word number 2: "кто" was the first.
        assertEquals(CommittedWord("кто то", "кто-то", corrected = true, touches = null, replaces = 1, id = 2, startOfSentence = true), committed.last())
        backspace()
        assertEquals("кто то", editor.toString())
        type(" пришёл ")
        assertEquals("кто то пришёл ", editor.toString())
    }

    @Test
    fun `a dash typed for the hyphen is replaced`() {
        for (dash in listOf("–", "—", "−")) {
            editor.text.setLength(0)
            session.reset()
            type("Он кто${dash}то ")
            assertEquals("Он кто-то ", editor.toString())
            backspace()
            assertEquals("Он кто${dash}то", editor.toString())
        }
    }

    @Test
    fun `a dash join of words typed in two alphabets is undone to the very letters typed (#381)`() {
        session.script = Character.UnicodeScript.CYRILLIC
        // "кoе" with a Latin "o" (U+006F): it goes in as Russian "кое" before the dash.
        type("Он кoе–что ")
        assertEquals("Он кое-что ", editor.toString())
        backspace()
        assertEquals("the letters as typed, the Latin \"o\" with them", "Он кoе–что", editor.toString())
        // The word after the dash too: "тo" with a Latin "o".
        editor.text.setLength(0)
        session.reset()
        type("Он кто–тo ")
        assertEquals("Он кто-то ", editor.toString())
        backspace()
        assertEquals("Он кто–тo", editor.toString())
    }

    @Test
    fun `a dash between words that do not make a hyphenated word stays`() {
        type("Москва–Петербург ")
        assertEquals("Москва–Петербург ", editor.toString())
    }

    @Test
    fun `real-word pairs stay as typed`() {
        type("я также думаю, я так же думаю, я тоже, то же самое, чтобы что бы ни было ")
        assertEquals("я также думаю, я так же думаю, я тоже, то же самое, чтобы что бы ни было ", editor.toString())
    }
}
