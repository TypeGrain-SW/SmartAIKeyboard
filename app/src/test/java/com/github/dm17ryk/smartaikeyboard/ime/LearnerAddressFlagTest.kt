package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The learner's events come when the field ends, long after the log left the address (#662): an entry that was
 * journaled as a part of an address makes every event about it carry the address flag. Words are made up.
 */
class LearnerAddressFlagTest {
    private val corrector = TestData.corrector("en").also { it.personal = PersonalModel("en") }
    private val events = ArrayList<Pair<String, Map<String, Any?>>>()
    private val learner = FinalEditLearner { corrector }.also { l -> l.trace = { e, f -> events += e to f.toMap() } }

    private fun commit(typed: String, committed: String = typed, corrected: Boolean = false, address: Boolean = false) =
        learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null, address = address))

    private fun flagged(event: String): List<Boolean> = events.filter { it.first == event }.map { it.second[LogMask.AD_FIELD] == true }

    @Test
    fun `the same address in three messages gives learn_word with the flag, a plain word without it`() {
        repeat(3) {
            commit("zorbex", address = true)
            commit("plainwordx")
            learner.finish("see zorbex plainwordx")
        }
        val words = events.filter { it.first == "learn_word" }
        assertTrue("learn_word came: $events", words.isNotEmpty())
        for ((_, f) in words) {
            assertEquals("the flag is on exactly the address word's event: $f", f["word"] == "zorbex", f[LogMask.AD_FIELD] == true)
        }
        assertTrue(words.any { it.second["word"] == "zorbex" })
    }

    @Test
    fun `an address corrected later gives learn_fix with the flag`() {
        commit("qrnt", address = true)
        learner.finish("qrnx")
        assertEquals(listOf(true), flagged("learn_fix"))
    }

    @Test
    fun `a reverted correction of an address word gives learn_revert with the flag`() {
        commit("qrnt", "qrn", corrected = true, address = true)
        learner.finish("qrnt")
        assertEquals(listOf(true), flagged("learn_revert"))
    }

    @Test
    fun `an undone correction of an address word gives learn_undo with the flag, and the word put back keeps the mark`() {
        commit("qrnt", "qrn", corrected = true, address = true)
        learner.onUndone("qrnt")
        assertEquals(listOf(true), flagged("learn_undo"))
        events.clear()
        learner.finish("qrnx") // the word put back is an entry of the address too
        assertEquals(listOf(true), flagged("learn_fix"))
    }

    @Test
    fun `an event about a word that is no part of an address has no flag`() {
        commit("qrnt")
        learner.finish("qrnx")
        assertEquals(listOf(false), flagged("learn_fix"))
        assertNull(events.first { it.first == "learn_fix" }.second[LogMask.AD_FIELD])
        assertFalse(LogMask.flagged(listOf("a" to 1), address = false).any { it.first == LogMask.AD_FIELD })
    }
}
