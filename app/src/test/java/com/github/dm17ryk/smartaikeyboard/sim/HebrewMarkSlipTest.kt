package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.FinalEditLearner
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A mark hit for the letter beside it ("של״" for "שלך") is offered in the strip, and Space leaves the word (#1187). */
class HebrewMarkSlipTest {

    private val corrector = TestData.corrector("he", withNames = true).also { it.personal = PersonalModel("he") }

    /** An editor with the cursor at the end. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composing = -1
        private fun clear() { if (composing >= 0) text.setLength(composing); composing = -1 }
        override fun setComposing(text: CharSequence) { clear(); composing = if (text.isEmpty()) -1 else this.text.length; this.text.append(text) }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composing = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
    }

    private val editor = Editor()
    private val session = AutocorrectSession(editor) { corrector }
    private val learner = FinalEditLearner { corrector }
    private val told = ArrayList<String>()

    init {
        session.onCommitted = { told += it.typed; learner.onCommitted(it) }
    }

    private fun type(word: String) = word.forEach { session.onLetter(it.toString(), Touch(0f, 0f)) }

    private fun result(word: String) = corrector.correct(word, session.contextWord(), session.currentTouches())

    @Test
    fun `the word is offered, not shown as what Space does, and Space and punctuation leave it`() {
        for ((typed, meant) in listOf("של״" to "שלך", "לך״" to "לך", "עלי״" to "עליך")) {
            for (end in listOf(" ", ".")) {
                editor.text.setLength(0)
                type(typed)
                val result = result(typed)
                assertTrue("${result.suggestions}", result.suggestions.any { it.text == meant })
                assertNull(typed, session.correctionOnSpace(result))
                if (end == " ") session.onSpace() else session.onSeparator(end)
                assertEquals(typed + end, editor.text.toString().trimEnd(' ') + if (end == " ") " " else "")
            }
        }
    }

    @Test
    fun `a word on Never suggest is not offered`() {
        corrector.blocked = BlockedWords.of(listOf("שלך"))
        assertTrue(result("של״").suggestions.none { it.text == "שלך" })
    }

    @Test
    fun `left alone in three messages, it is not learned`() {
        for (strength in listOf(-1.5, 0.0)) {
            corrector.strength = strength
            repeat(3) {
                type("של״")
                session.onSpace()
                learner.finish(editor.text.toString())
                editor.text.setLength(0)
                session.reset()
                learner.newField()
            }
        }
        assertEquals(emptyList<String>(), told)
        assertEquals(0.0, corrector.personal!!.wordCount("של״"), 0.0)
    }
}
