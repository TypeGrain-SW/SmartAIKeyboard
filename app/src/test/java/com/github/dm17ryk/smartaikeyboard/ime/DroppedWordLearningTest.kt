package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A word the keyboard dropped unchecked (`word_moved`, #763) teaches nothing. Before #763 a late report on
 * a busy phone dropped the word at every letter: the typo stayed in the text uncorrected ("краснодвр",
 * "спосибо"), was counted as a word the user kept, and after a few messages joined the user's words, so it
 * was never corrected again. Each test has its control: the same entry, checked, does learn.
 * Wired like CorrectorRepository wires the app's store.
 */
class DroppedWordLearningTest {

    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val learner = FinalEditLearner { ru }
    private val store = LearnedWords()
    private var now = 1_000L

    init {
        ru.onWordLearned = { w, source, inUse ->
            store.add(w, source, now++, count = ru.personal!!.wordCount(w).toInt() + if (inUse) 1 else 0)
        }
        ru.onWordUsed = { w -> store.bump(w, now++) }
        ru.mayLearn = { w -> !store.isRemoved(w) }
    }

    private fun commit(typed: String, dropped: Boolean) =
        learner.onCommitted(CommittedWord(typed, typed, corrected = false, touches = null, dropped = dropped))

    @Test
    fun `a typo dropped unchecked is not learned as a word, however often it is sent`() {
        repeat(4) {
            commit("он", dropped = false)
            commit("в", dropped = false)
            commit("краснодвр", dropped = true)
            learner.finish("он в краснодвр")
        }
        assertNull(store.get("краснодвр"))
        assertFalse(ru.isKnown("краснодвр"))
        assertEquals("not even counted towards learning", 0.0, ru.personal!!.wordCount("краснодвр"), 0.0)
    }

    @Test
    fun `the control - the same word typed and checked each time is learned`() {
        repeat(4) {
            commit("краснодвр", dropped = false)
            learner.finish("он в краснодвр")
        }
        assertEquals(WordSource.TYPED, store.get("краснодвр")?.source)
    }

    @Test
    fun `the start of a word dropped and then typed on is no typo fixed and adds no word`() {
        commit("спосибо", dropped = false) // kept in an earlier message: that confirms it for an edit (#89)
        learner.finish("спосибо")
        commit("спосиб", dropped = true) // dropped a letter before the end, the last letter typed after it
        learner.finish("спосибо")
        assertNull(store.get("спосибо"))
        assertFalse(ru.isKnown("спосибо"))
        assertTrue(ru.personal!!.fixesOf("спосиб").isEmpty())
    }

    @Test
    fun `the control - the same edit of a checked word adds it as edited`() {
        commit("спосибо", dropped = false)
        learner.finish("спосибо")
        commit("спосиб", dropped = false)
        learner.finish("спосибо")
        assertEquals(WordSource.EDITED, store.get("спосибо")?.source)
    }

    @Test
    fun `a learned word dropped unchecked still counts as a use`() {
        ru.addUserWord("зюзяка", WordSource.HAND)
        val before = store.get("зюзяка")!!.count
        commit("зюзяка", dropped = true)
        learner.finish("Вот зюзяка!")
        assertEquals(before + 1, store.get("зюзяка")!!.count)
    }
}
