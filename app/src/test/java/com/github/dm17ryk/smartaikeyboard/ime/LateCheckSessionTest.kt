package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Words finished while the corrector loads are checked once it is there (#285). */
class LateCheckSessionTest {

    /** Editor with the cursor at the end of the text and an optional composing region, like InputConnection. */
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
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }

        private fun clearComposing() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val editor = FakeEditor()
    private val ru = TestData.corrector("ru")
    /** Null while the dictionary loads. */
    private var corrector: Corrector? = null
    private val session = AutocorrectSession(editor) { corrector }
    private val events = ArrayList<Pair<String, Map<String, Any?>>>()
    private val committed = ArrayList<CommittedWord>()

    init {
        session.whyNoCorrector = { "loading" }
        session.trace = { event, fields -> events += event to fields.toMap() }
        session.onCommitted = { committed += it }
    }

    private fun type(s: String) {
        for (ch in s) when (ch) {
            ' ' -> session.onSpace()
            ',', '.', '!', '?' -> session.onSeparator(ch.toString())
            else -> session.onLetter(ch.toString())
        }
    }

    /** The dictionary finished loading: what the keyboard does then. True when the text changed. */
    private fun ready(): Boolean = readyMoved() != null

    /** As [ready]: how far the cursor moved, null when the text did not change. */
    private fun readyMoved(): Int? {
        corrector = ru
        return session.onCorrectorReady()
    }

    private fun lateEvents() = events.filter { it.first == "word" && it.second["late"] != null }.map { it.second }

    @Test
    fun `a word typed while loading is corrected once the corrector is there`() {
        type("привкт ")
        assertEquals("привкт ", editor.toString())
        assertEquals(false, events.last { it.first == "word" }.second["checked"])
        assertTrue("the text changed", ready())
        assertEquals("привет ", editor.toString())
        val late = lateEvents().single()
        assertEquals("fixed", late["late"])
        assertEquals(true, late["checked"])
        assertEquals(true, late["corrected"])
        assertEquals("the same word number as its first event", events.first { it.first == "word" }.second["n"], late["n"])
    }

    @Test
    fun `the late check says how far the cursor moved`() {
        type("привкт ")
        assertEquals("the same length: the cursor stays", 0, readyMoved())
        assertEquals("привет ", editor.toString())
    }

    @Test
    fun `a longer late correction moves the cursor by the letters it added`() {
        type("пожлуйста ")
        assertEquals(1, readyMoved())
        assertEquals("пожалуйста ", editor.toString())
    }

    @Test
    fun `the word before the last one is corrected too, and the last stays`() {
        type("привкт как ")
        ready()
        assertEquals("привет как ", editor.toString())
        assertEquals(listOf("fixed", "kept"), lateEvents().map { it["late"] })
    }

    @Test
    fun `a right word is checked and left as it is`() {
        type("привет ")
        assertFalse("nothing to change", ready())
        assertEquals("привет ", editor.toString())
        assertEquals("kept", lateEvents().single()["late"])
    }

    @Test
    fun `backspace right after a late correction puts back what was typed`() {
        type("привкт ")
        ready()
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("привкт", editor.toString())
    }

    @Test
    fun `backspace after two late corrections puts back the last word as typed`() {
        type("привкт пожлуйста ")
        assertTrue(ready())
        assertEquals("привет пожалуйста ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("привет пожлуйста", editor.toString())
    }

    @Test
    fun `a word moved past by more than a few words is left alone`() {
        type("привкт как дела ")
        ready()
        assertEquals("привкт как дела ", editor.toString())
        assertFalse(lateEvents().any { it["corrected"] == true })
    }

    @Test
    fun `a word left behind by a cursor move is left alone`() {
        type("привкт ")
        session.onCursorMoved()
        assertFalse(ready())
        assertEquals("привкт ", editor.toString())
        assertTrue(lateEvents().isEmpty())
    }

    @Test
    fun `a word changed in the field since is left alone`() {
        type("привкт ")
        editor.text.insert(3, "x") // the app changed the text before the cursor
        assertFalse(ready())
        assertEquals("приxвкт ", editor.toString())
        val late = lateEvents().single()
        assertEquals("changed", late["late"])
        assertEquals(false, late["checked"])
        assertEquals("loading", late["why"])
    }

    @Test
    fun `a word ended by punctuation is left alone`() {
        type("привкт.")
        assertFalse(ready())
        assertEquals("привкт.", editor.toString())
    }

    @Test
    fun `while a word is being typed, the late check waits for it to be finished`() {
        type("привкт ка")
        assertFalse("nothing changes under the word being typed", ready())
        assertEquals("привкт ка", editor.toString())
        type("к ")
        assertEquals("привет как ", editor.toString())
        assertEquals(listOf("fixed"), lateEvents().map { it["late"] })
    }

    @Test
    fun `a word is never corrected twice`() {
        type("привкт ")
        ready()
        assertNull("already checked", session.onCorrectorReady())
        type("как ")
        assertEquals("привет как ", editor.toString())
        assertEquals(1, lateEvents().size)
    }

    @Test
    fun `a word checked when it was finished is not checked again`() {
        corrector = ru
        type("привкт ")
        assertEquals("привет ", editor.toString())
        assertNull(session.onCorrectorReady())
        assertTrue(lateEvents().isEmpty())
    }

    @Test
    fun `with autocorrect off the word is checked but never replaced`() {
        session.autoCorrectEnabled = false
        type("привкт ")
        assertFalse(ready())
        assertEquals("привкт ", editor.toString())
        assertEquals("kept", lateEvents().single()["late"])
    }

    @Test
    fun `the late check is journaled for learning, in the field's order`() {
        type("привкт как ")
        ready()
        assertEquals(listOf("привет", "как"), committed.map { it.committed })
        assertTrue(committed[0].corrected)
        assertEquals("the word number of its first event", events.first { it.first == "word" }.second["n"], committed[0].id)
    }
}
