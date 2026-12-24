package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A name the list keeps only for the user's own Shift ("Юля ^", #743) is learned by no use: "Юля" kept
 * in message after message never makes "юля" a word, which would leave it for "для" ever after (#743
 * review), nor does a slip in it put right. Added by hand on the dictionary page, it is the user's word
 * as any other. Wired like LearningSourcesTest.
 */
class CapitalOnlyNameLearningTest {

    private val ru: Corrector = TestData.corrector("ru", withNames = true).also { it.personal = PersonalModel("ru") }
    private val learner = FinalEditLearner { ru }
    private val store = LearnedWords()
    private var now = 1_000L
    /** The learner's "learn_fix" events. */
    private val fixes = ArrayList<Map<String, Any?>>()

    init {
        learner.trace = { event, fields -> if (event == "learn_fix") fixes += fields.toMap() }
        ru.onWordLearned = { w, source, inUse ->
            store.add(w, source, now++, count = ru.personal!!.wordCount(w).toInt() + if (inUse) 1 else 0)
        }
        ru.onWordUsed = { w -> store.bump(w, now++) }
        ru.onWordForgotten = { w -> store.remove(w, RemovedReason.FIXED, now++) }
        ru.mayLearn = { w -> !store.isRemoved(w) }
        ru.mayForget = { w -> store.get(w)?.kept != true }
    }

    @Test
    fun `a name kept for its capital is learned by no use, and lower case is put right as before`() {
        repeat(4) {
            learner.onCommitted(CommittedWord("Юля", "Юля", corrected = false, touches = null))
            learner.finish("мы и Юля тут")
        }
        assertNull(store.get("юля"))
        assertEquals("для", ru.correct("юля", "это").autoCorrection)
        // Any other word the dictionary lacks is learned at its third use, as before.
        repeat(3) {
            learner.onCommitted(CommittedWord("зюзяка", "зюзяка", corrected = false, touches = null))
            learner.finish("вот зюзяка")
        }
        assertEquals(WordSource.TYPED, store.get("зюзяка")!!.source)
    }

    @Test
    fun `a slip in the name put right, by Backspace or later in the text, teaches no lower case either`() {
        message("мы и Юля тут ")
        // "Юлч", two Backspaces, "я": the word picked up again and finished as "Юля".
        message("мы и Юлч <<я тут ")
        assertTrue("read as a fix", fixes.any { it["final"] == "юля" })
        assertNull(store.get("юля"))
        assertEquals("для", ru.correct("юля", "это").autoCorrection)
        // Put right in the text before it is sent.
        fixes.clear()
        message("мы и Юлч тут ", sent = "мы и Юля тут ")
        assertTrue("read as a fix", fixes.any { it["final"] == "юля" })
        assertNull(store.get("юля"))
        assertEquals("для", ru.correct("юля", "это").autoCorrection)
    }

    /**
     * [text] typed in a session of its own, "<" a Backspace, its capitals with the user's own Shift, and
     * sent as [sent] (as typed when null): one message to the learner.
     */
    private fun message(text: String, sent: String? = null) {
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        session.onCommitted = { learner.onCommitted(it) }
        for (ch in text) when (ch) {
            ' ' -> session.onSpace()
            '<' -> session.onBackspace { editor.deleteBefore(1) }
            else -> session.onLetter(ch.toString())
        }
        learner.finish(sent ?: editor.toString())
    }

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

    @Test
    fun `added by hand it is the user's word`() {
        assertTrue(ru.addUserWord("юля", WordSource.HAND))
        assertNull(ru.correct("юля", "это").autoCorrection)
    }
}
