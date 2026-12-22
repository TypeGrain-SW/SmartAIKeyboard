package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The word table at its cap (20,000): what each new word does to it. Shows the halving that drops
 * nothing (#733, to be fixed there; this test then asserts the new behaviour): with every count at 1
 * or more, the first halving keeps every word, so the next new word halves the whole table again.
 */
class PersonalModelCapTest {
    private fun atCap(count: Double): PersonalModel = PersonalModel.fromEntries(
        "ru", (0 until CAP).asSequence().map { PersonalModel.Entry(PersonalModel.WORD, "w$it", doubleArrayOf(count)) },
    )

    /** Learns new words one by one; per word: whether the table was halved, and its size after. */
    private fun newWords(model: PersonalModel, n: Int): List<Pair<Boolean, Int>> = (1..n).map { i ->
        model.takeChanges()
        model.learnWord(null, "new$i")
        val halved = PersonalModel.WORD in model.takeChanges().tables
        halved to model.entries().count { it.tag == PersonalModel.WORD }
    }

    @Test
    fun `at the cap with every count at 1, the first two new words halve the table and the second empties it`() {
        val steps = newWords(atCap(1.0), 3)
        println("cap, counts 1: $steps")
        assertEquals(listOf(true to CAP + 1, true to 1, false to 2), steps)
    }

    @Test
    fun `at the cap with every count at 4, each of the next four new words halves the whole table and the fourth empties it`() {
        val steps = newWords(atCap(4.0), 5)
        println("cap, counts 4: $steps")
        assertEquals(listOf(true to CAP + 1, true to CAP + 1, true to CAP + 1, true to 1, false to 2), steps)
    }

    private companion object {
        const val CAP = 20_000
    }
}
