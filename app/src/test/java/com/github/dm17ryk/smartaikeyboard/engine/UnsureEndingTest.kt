package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An unknown word that several forms of one stem read equally well is offered them, not replaced by the commonest (#1078). */
class UnsureEndingTest {
    private val en = TestData.corrector("en", withNames = true)

    @Test
    fun `an unknown word with several longer forms stays, and they are offered`() {
        for (typed in listOf("technologia", "Technologia", "Yechnologia")) {
            val result = en.correct(typed, BigramModel.START)
            assertNull(typed, result.autoCorrection)
            assertEquals(typed, Corrector.Kept.OFFERED, result.kept)
            assertTrue(typed, result.suggestions.any { it.text.equals("technological", ignoreCase = true) })
        }
    }

    @Test
    fun `an ending that is one or two letters short is still put right`() {
        for ((typed, meant) in listOf("technologicl" to "technological", "technolgical" to "technological", "techology" to "technology",
            // Letters lost inside the word leave its ending clear.
            "particpats" to "participants", "inovaton" to "innovation", "congrs" to "congress")) {
            assertEquals(typed, meant, en.correct(typed, BigramModel.START).autoCorrection)
        }
    }
}