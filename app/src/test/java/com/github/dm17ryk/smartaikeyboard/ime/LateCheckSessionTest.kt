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
    private var now = 0L
    private val session = AutocorrectSession(editor) { corrector }.also { it.clock = { now } }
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
            ',', '.', '!', '?', '–' -> session.onSeparator(ch.toString())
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

    private fun deferred() = events.filter { it.first == "word_deferred" }.map { it.second }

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
        now += 1500
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("привкт", editor.toString())
    }

    @Test
    fun `backspace too soon to have seen a late correction only deletes, and nothing is learned (#1056)`() {
        for (after in listOf(300L, AutocorrectSession.UNSEEN_MS - 1)) {
            editor.text.setLength(0)
            session.reset()
            corrector = null
            events.clear()
            val undone = ArrayList<String>()
            session.onUndone = { restored, _, _ -> undone += restored }
            type("привкт ")
            assertTrue(ready())
            now += after
            session.onBackspace { editor.deleteBefore(1) }
            assertEquals("$after ms", "привет", editor.toString())
            now += 1500
            assertNull("the undo is over", session.correctionToTakeBack)
            type(" как ")
            assertEquals("привет как ", editor.toString())
            assertTrue(undone.isEmpty())
            assertTrue(events.none { it.first == "undo" || it.first == "undo_kept" })
        }
    }

    @Test
    fun `the toolbar takes a late correction back at once (#1056)`() {
        type("привкт ")
        ready()
        assertEquals("привет " to "привкт", session.correctionToTakeBack)
        editor.deleteBefore("привет ".length) // the caller selects what the correction put in
        assertTrue(session.undoCorrection())
        assertEquals("привкт", editor.toString())
    }

    @Test
    fun `the user's own correction after a late one is Backspace's at once (#1056)`() {
        type("привкт пожлуйс")
        assertFalse(ready())
        type("та ")
        assertEquals("привет пожалуйста ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("привет пожлуйста", editor.toString())
    }

    @Test
    fun `backspace after two late corrections puts back the last word as typed`() {
        type("привкт пожлуйста ")
        assertTrue(ready())
        assertEquals("привет пожалуйста ", editor.toString())
        now += 1500
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("привет пожлуйста", editor.toString())
    }

    @Test
    fun `every word typed while loading is checked, however many came after it (#641)`() {
        type("привкт как дела сегодня ")
        assertEquals("the same length: the cursor stays", 0, readyMoved())
        assertEquals("привет как дела сегодня ", editor.toString())
        assertEquals(listOf("fixed", "kept", "kept", "kept"), lateEvents().map { it["late"] })
        assertEquals(listOf("привет", "как", "дела", "сегодня"), committed.map { it.committed })
        assertTrue(deferred().isEmpty())
    }

    @Test
    fun `words before a mark, a number and an emoji are checked too (#641)`() {
        type("привкт как дела, ")
        editor.commit("5 ")
        type("пожлуйста да")
        session.onEmoji("🙂")
        assertEquals("привкт как дела, 5 пожлуйста да🙂", editor.toString())
        assertEquals(1, readyMoved())
        assertEquals("привет как дела, 5 пожалуйста да🙂", editor.toString())
        assertEquals(listOf("привет", "как", "дела", "пожалуйста", "да"), committed.map { it.committed })
    }

    @Test
    fun `the toolbar puts back every word the late check changed, and Backspace only deletes (#641)`() {
        type("привкт как пожлуйста да")
        session.onEmoji("🙂")
        ready()
        assertEquals("привет как пожалуйста да🙂", editor.toString())
        assertEquals("привет как пожалуйста да🙂" to "привкт как пожлуйста да🙂", session.correctionToTakeBack)
        session.onBackspace { editor.deleteBefore(2) }
        assertEquals("привет как пожалуйста да", editor.toString())
    }

    @Test
    fun `a corrector that comes while a word is typed checks all before it when a mark ends it (#641)`() {
        type("привкт как дела сего")
        assertFalse(ready())
        type("дня.")
        assertEquals("привет как дела сегодня.", editor.toString())
        assertEquals("привет как дела сегодня." to "привкт как дела сегодня.", session.correctionToTakeBack)
    }

    @Test
    fun `words the text no longer holds are logged as deferred, the ones after them are checked (#641)`() {
        type("привкт как пожлуйста ")
        editor.text.insert(3, "x") // the app changed the first word
        ready()
        assertEquals("приxвкт как пожалуйста ", editor.toString())
        assertEquals(listOf("changed", "kept", "fixed"), lateEvents().map { it["late"] })
        assertEquals(listOf(events.first { it.first == "word" }.second["n"]), deferred().map { it["n"] })
    }

    @Test
    fun `words left behind by a move or another field are deferred, and learned as typed (#641)`() {
        type("привкт как ")
        session.onCursorMoved()
        assertEquals(2, deferred().size)
        assertEquals(listOf("привкт", "как"), committed.map { it.committed })
        type("дела ")
        session.reset()
        assertEquals(3, deferred().size)
        assertEquals(listOf("привкт", "как", "дела"), committed.map { it.committed })
        assertFalse(ready())
        assertEquals(3, committed.size)
    }

    @Test
    fun `a word gone back into while loading is checked once, as retyped (#641)`() {
        type("привкт кот ")
        session.onBackspace { editor.deleteBefore(1) } // the space
        session.onBackspace { editor.deleteBefore(1) } // into the word
        assertEquals("привкт ко", editor.toString())
        type("д ")
        ready()
        assertEquals("привет код ", editor.toString())
        assertEquals(listOf("привет", "код"), committed.map { it.committed })
        assertTrue(deferred().isEmpty())
    }

    @Test
    fun `an emoji of several characters between the words is no end of them (#641)`() {
        for (emoji in listOf("❤️", "1️⃣", "👍🏽", "👩‍👩‍👧", "🇮🇱")) {
            session.reset()
            editor.text.setLength(0)
            corrector = null
            type("привкт как да")
            session.onEmoji(emoji)
            type(" пожлуйста ")
            ready()
            assertEquals("привет как да$emoji пожалуйста ", editor.toString())
        }
        assertTrue(deferred().isEmpty())
    }

    @Test
    fun `words that wait are checked past a picked word, and journaled before it (#641)`() {
        type("привкт как де")
        assertFalse(ready())
        session.pick("дела")
        assertEquals("привкт как дела ", editor.toString())
        type("сегодня ")
        assertEquals("the words before the pick are checked too", "привет как дела сегодня ", editor.toString())
        assertEquals("in the text's order", listOf("привет", "как", "дела", "сегодня"), committed.map { it.committed })
        committed.clear()
        session.reset()
        corrector = null
        type("привкт де")
        assertFalse(ready())
        session.pick("дела")
        session.onCursorMoved()
        assertEquals(listOf("привкт", "дела"), committed.map { it.committed })
    }

    @Test
    fun `words joined over a wrong dash or a space replace no other word's entry (#641)`() {
        for ((typed, joined) in listOf("ага кое–что " to "ага кое-что ", "ага при вет " to "ага привет ")) {
            session.reset()
            editor.text.setLength(0)
            committed.clear()
            corrector = null
            type(typed.dropLast(2))
            assertFalse(ready())
            type(typed.takeLast(2))
            assertEquals(joined, editor.toString())
            assertEquals(typed, 0, committed.last { it.committed == joined.trim().substringAfter(' ') }.replaces)
        }
    }

    @Test
    fun `a word ended by an emoji while loading stays as typed and is learned (#1003)`() {
        type("привкт")
        session.onEmoji("🙂")
        assertFalse(ready())
        assertEquals("привкт🙂", editor.toString())
        assertEquals(listOf("привкт"), committed.map { it.committed })
        assertEquals("kept", lateEvents().single()["late"])
    }

    @Test
    fun `a word ended by punctuation while loading is learned (#1003)`() {
        for (mark in listOf(".", ",", "!", "?")) {
            session.reset()
            committed.clear()
            corrector = null
            type("привкт$mark")
            assertFalse(ready())
            assertEquals(mark, listOf("привкт"), committed.map { it.committed })
        }
    }

    @Test
    fun `the start of a contraction typed while loading is no word to learn (#1003)`() {
        type("дела don")
        session.onSeparator("'")
        type("t ")
        ready()
        assertFalse(committed.any { it.committed == "don" })
        assertTrue(committed.any { it.committed == "дела" })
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
