package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** A word picked up again where it was typed gets the touches of its letters back (#971). */
class TouchesBackTest {

    /** A field that says where its cursor is, always at the end of its text. */
    private class Editor(initial: String = "") : TextTarget {
        val text = StringBuilder(initial)
        private var composingStart = -1
        var saysCursor = true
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
        override fun cursorKept(): Int? = text.length
        override fun cursorNow(): Int? = text.length.takeIf { saysCursor }
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val middle = Touch(0f, 0f)
    private val committed = ArrayList<CommittedWord>()
    private val touchesOfLast get() = committed.last().touches

    private fun session(editor: Editor, lang: String): AutocorrectSession {
        val c = TestData.corrector(lang, withNames = true)
        return AutocorrectSession(editor) { c }.also { s -> s.onCommitted = { committed += it } }
    }

    /** [word] typed with [touches]; a report ends the word after each letter but the last when [dropped] (#971), then Space. */
    private fun typed(lang: String, field: String, word: String, touches: List<Touch?>, dropped: Boolean, autoCapital: Boolean = false): String {
        val editor = Editor(field)
        val session = session(editor, lang)
        for ((i, ch) in word.withIndex()) {
            session.onLetter(ch.toString(), touches[i], autoCapital && i == 0)
            if (dropped && i < word.lastIndex) session.reset()
        }
        session.onSpace()
        return editor.toString()
    }

    @Test
    fun `a name the user's Shift typed stays when reports end the word after its letters`() {
        val hits = List(3) { middle }
        assertEquals("и Юля ", typed("ru", "и ", "Юля", hits, dropped = false))
        assertEquals("и Юля ", typed("ru", "и ", "Юля", hits, dropped = true))
        assertEquals(hits, touchesOfLast)
        // Auto caps' capital is still the sentence's.
        assertEquals(typed("ru", "", "Юля", hits, dropped = false, autoCapital = true), typed("ru", "", "Юля", hits, dropped = true, autoCapital = true))
    }

    @Test
    fun `a slip the touch decides is corrected the same when reports end the word after its letters`() {
        // The middle letter hit at one side of its key or at the other: "nit" or "not", "hst" or "hat", "must" or "mst".
        val right = listOf(middle, Touch(0.45f, 0f), middle)
        val left = listOf(middle, Touch(-0.45f, 0f), middle)
        for (slip in listOf("nit", "hst", "mst")) {
            val whole = listOf(right, left).map { typed("en", "it ", slip, it, dropped = false) }
            assertNotEquals("the touch decides $slip", whole[0], whole[1])
            assertEquals(slip, whole, listOf(right, left).map { typed("en", "it ", slip, it, dropped = true) })
        }
    }

    @Test
    fun `the word typed just before gets the touches of its unchanged letters back by Backspace`() {
        val editor = Editor()
        val session = session(editor, "en")
        val hits = listOf(Touch(0.1f, 0f), Touch(0.2f, 0f), Touch(0.3f, 0f), Touch(0.4f, 0f))
        for ((i, ch) in "home".withIndex()) session.onLetter(ch.toString(), hits[i])
        session.onSpace()
        repeat(2) { session.onBackspace { editor.deleteBefore(1) } }
        assertEquals("hom", session.currentWord)
        assertEquals(hits.take(3), session.currentTouches())
    }

    @Test
    fun `a letter the correction changed has no touch`() {
        val editor = Editor("a ")
        val session = session(editor, "en")
        val hits = listOf(Touch(0.1f, 0f), Touch(0.2f, 0f), Touch(0.3f, 0f))
        for ((i, ch) in "fsr".withIndex()) session.onLetter(ch.toString(), hits[i])
        session.onSpace()
        assertEquals("a far ", editor.toString())
        session.onCursorMoved() // nothing for Backspace to take back
        editor.deleteBefore(1)
        session.onLetter("m", middle)
        assertEquals("farm", session.currentWord)
        assertEquals(listOf(hits[0], null, hits[2], middle), session.currentTouches())
    }

    @Test
    fun `the same letters elsewhere, or where the editor does not say, get no touches`() {
        for (change in listOf<(Editor, AutocorrectSession) -> Unit>(
            { e, _ -> e.text.append(" home") },
            { e, _ -> e.saysCursor = false },
            { _, s -> s.fieldStarted() },
        )) {
            val editor = Editor()
            val session = session(editor, "en")
            for (ch in "home") session.onLetter(ch.toString(), middle)
            session.reset()
            change(editor, session)
            session.onLetter("s", middle)
            assertEquals("homes", session.currentWord)
            assertEquals(listOf(null, null, null, null, middle), session.currentTouches())
        }
    }
}
