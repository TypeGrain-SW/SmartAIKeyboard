package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the keyboard learns from a finished message never includes a Never suggest word (#45). */
class NeverSuggestLearningTest {

    private val en: Corrector = TestData.corrector("en").also {
        it.personal = PersonalModel("en")
        it.blocked = BlockedWords.of(listOf("damn", "zorbly"))
    }
    private val model get() = en.personal!!
    private val learner = FinalEditLearner { en }

    private fun send(text: String) {
        text.split(' ').forEach { learner.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
        learner.finish(text)
        learner.newField()
    }

    @Test
    fun `a blocked word in a sent message is not learned, the words around it are`() {
        send("the damn thing")
        assertEquals(0.0, model.wordCount("damn"), 0.0)
        assertEquals(1.0, model.wordCount("thing"), 0.0)
        assertEquals(0.0, model.pairBonus("damn", "thing"), 0.0)
    }

    @Test
    fun `a new blocked word typed again and again never becomes a learned word`() {
        repeat(FinalEditLearner.AUTO_LEARN_COUNT.toInt() + 1) {
            send("zorbly")
            send("quixly")
        }
        assertTrue("an unblocked new word is learned", en.isKnown("quixly"))
        assertFalse(en.isKnown("zorbly"))
        assertEquals(0.0, model.wordCount("zorbly"), 0.0)
    }

    @Test
    fun `a typo fixed by hand into a blocked word teaches no fix`() {
        // Without the list the same edit teaches the fix: so the zero below is the list's doing.
        val plain = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        val plainLearner = FinalEditLearner { plain }
        plainLearner.onCommitted(CommittedWord("dmn", "dmn", corrected = false, touches = null))
        plainLearner.finish("damn")
        assertTrue("the baseline learns the fix", plain.personal!!.fixCount("dmn", "damn") > 0.0)

        learner.onCommitted(CommittedWord("dmn", "dmn", corrected = false, touches = null))
        learner.finish("damn")
        assertEquals(0.0, model.fixCount("dmn", "damn"), 0.0)
        assertEquals(0.0, model.wordCount("damn"), 0.0)
    }
}
