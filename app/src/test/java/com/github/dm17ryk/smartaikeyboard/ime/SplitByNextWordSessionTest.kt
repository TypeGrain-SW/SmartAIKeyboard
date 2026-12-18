package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dictionary word that should have been two ("атак" for "а так") is split once the next word is
 * finished and shows it (#190), next to the merge of accidental spaces: Backspace puts back what
 * was typed, the debug log says why, and the learner's journal holds the two words as one entry.
 */
class SplitByNextWordSessionTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
    private class Editor : TextTarget {
        private val text = StringBuilder()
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

    private val ru = TestData.corrector("ru")
    private val editor = Editor()
    private val session = AutocorrectSession(editor) { ru }
    private val events = ArrayList<Pair<String, Map<String, Any?>>>()
    private val journal = ArrayList<CommittedWord>()

    init {
        session.trace = { event, fields -> events += event to fields.toMap() }
        // As FinalEditLearner keeps its journal: an entry takes the place of the last [replaces] ones.
        session.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
    }

    private fun type(text: String) {
        for (ch in text) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    @Test
    fun `a known word is split once the next word shows it, and Backspace puts it back (#190)`() {
        type("ну, какты думаешь ")
        assertEquals("ну, как ты думаешь ", editor.toString())
        backspace()
        assertEquals("ну, какты думаешь", editor.toString())
    }

    @Test
    fun `a split at a period is made too, and the next word stays as it is`() {
        type("какты думаешь.")
        assertEquals("как ты думаешь.", editor.toString())
    }

    @Test
    fun `the split is logged with its lead and the learner journals both words as one entry`() {
        type("какты думаешь ")
        assertEquals("как ты думаешь ", editor.toString())
        val split = events.single { it.first == "split_back" }.second
        assertEquals("какты", split["typed"])
        assertEquals("как ты", split["split"])
        assertEquals("думаешь", split["next"])
        assertEquals(true, split["made"])
        assertNull(split["why"])
        assertTrue((split["lead"] as Double) > 0)
        assertEquals(listOf("какты думаешь" to "как ты думаешь"), journal.map { it.typed to it.committed })
        assertTrue(journal.single().corrected)
        assertEquals(1, journal.single().replaces)
        // The split's event names the journal entry's word number.
        assertEquals(split["n"], journal.single().id)
    }

    @Test
    fun `a split that leads but not by the margin is logged as kept, with why`() {
        // Dmitry's recording (#190): "атак" right after a comma, so with no word before to read it by.
        type("ещё раз, атак вообще ")
        assertEquals("ещё раз, атак вообще ", editor.toString())
        val near = events.single { it.first == "split_back" && it.second["typed"] == "атак" }.second
        assertEquals("а так", near["split"])
        assertEquals(false, near["made"])
        assertEquals("margin", near["why"])
        assertNull(near["n"])
    }

    @Test
    fun `words meant as one stay as typed`() {
        for (text in listOf("итак, начнём ", "потом пойдём ", "зато быстро ", "атак было много ", "итак понятно ")) {
            val editor = Editor()
            val s = AutocorrectSession(editor) { ru }
            for (ch in text) when {
                ch == ' ' -> s.onSpace()
                ch.isLetter() -> s.onLetter(ch.toString())
                else -> s.onSeparator(ch.toString())
            }
            assertEquals(text, editor.toString())
        }
    }

    @Test
    fun `a split the user undid in this field is not made again`() {
        session.rejectedHere = { typed, corrected -> typed == "какты думаешь" && corrected == "как ты думаешь" }
        type("какты думаешь ")
        assertEquals("какты думаешь ", editor.toString())
        assertEquals("rejected", events.single { it.first == "split_back" }.second["why"])
    }

    @Test
    fun `nothing is split with autocorrect off, nor after a word that was not followed by one space`() {
        session.autoCorrectEnabled = false
        type("какты думаешь ")
        assertEquals("какты думаешь ", editor.toString())
        session.autoCorrectEnabled = true
        type("какты, думаешь ")
        assertEquals("какты думаешь какты, думаешь ", editor.toString())
        assertNull(events.firstOrNull { it.first == "split_back" && it.second["made"] == true })
    }

    @Test
    fun `the next word going on as a hyphenated word or an identifier splits nothing`() {
        type("какты думаешь-то ")
        assertEquals("какты думаешь-то ", editor.toString())
    }

    @Test
    fun `a word that ends an identifier is not split by the word after it`() {
        for (text in listOf("user_какты думаешь ", "photos/какты думаешь ", "a\\какты думаешь ")) {
            val editor = Editor()
            val s = AutocorrectSession(editor) { ru }
            for (ch in text) when {
                ch == ' ' -> s.onSpace()
                ch.isLetter() -> s.onLetter(ch.toString())
                else -> s.onSeparator(ch.toString())
            }
            assertEquals(text, editor.toString())
        }
    }

    @Test
    fun `splits one after another keep every word in the journal, and Backspace takes back the last`() {
        val en = TestData.corrector("en")
        val editor = Editor()
        val s = AutocorrectSession(editor) { en }
        val journal = ArrayList<CommittedWord>()
        s.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
        for (ch in "itis inthe sea ") if (ch == ' ') s.onSpace() else s.onLetter(ch.toString())
        assertEquals("it is in the sea ", editor.toString())
        // Every word typed and every word put in, in order: the learner learns each word and pair.
        assertEquals("itis inthe sea", journal.joinToString(" ") { it.typed })
        assertEquals("it is in the sea", journal.joinToString(" ") { it.committed })
        s.onBackspace { editor.deleteBefore(1) }
        assertEquals("it is inthe sea", editor.toString())
    }
}
