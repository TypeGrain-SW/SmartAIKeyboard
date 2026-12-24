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
 * review). Added by hand on the dictionary page, it is the user's word as any other. Wired like
 * LearningSourcesTest.
 */
class CapitalOnlyNameLearningTest {

    private val ru: Corrector = TestData.corrector("ru", withNames = true).also { it.personal = PersonalModel("ru") }
    private val learner = FinalEditLearner { ru }
    private val store = LearnedWords()
    private var now = 1_000L

    init {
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
    fun `added by hand it is the user's word`() {
        assertTrue(ru.addUserWord("юля", WordSource.HAND))
        assertNull(ru.correct("юля", "это").autoCorrection)
    }
}
