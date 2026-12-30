package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A long word with two letters written by their sound is offered, though both keys are far from the right ones (#1074). */
class TwoSpellingSlipsTest {
    private val en = TestData.corrector("en", withNames = true)

    @Test
    fun `a long word with two wrong vowels is offered first and never put in`() {
        for ((typed, meant) in listOf("interstaller" to "interstellar", "Interstaller" to "Interstellar", "intalligance" to "intelligence",
            "benefeciel" to "beneficial", "seperetely" to "separately")) {
            val result = en.correct(typed, BigramModel.START)
            assertEquals(typed, meant, result.suggestions.firstOrNull()?.text)
            assertNull(typed, result.autoCorrection)
        }
    }

    @Test
    fun `a short word and a known one get no such offer`() {
        // "letter" is two such slips from "lattar", but so short a word fits too many.
        assertTrue(en.correct("lattar", BigramModel.START).suggestions.none { it.text == "letter" && it.cost < 2.5 })
        assertNull(en.correct("interstellar", BigramModel.START).autoCorrection)
    }

    @Test
    fun `a word never to suggest is not offered so`() {
        val own = TestData.corrector("en", withNames = true).apply { blocked = BlockedWords.of(listOf("interstellar")) }
        assertTrue(own.correct("interstaller", BigramModel.START).suggestions.none { it.text == "interstellar" })
    }
}