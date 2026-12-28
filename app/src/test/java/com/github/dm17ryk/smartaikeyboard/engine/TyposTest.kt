package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The synthetic typing errors of the evaluations ([Typos]). */
class TyposTest {

    private val geometry = TestData.geometry("ru")
    private val letters = TestData.letterRows("ru").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)

    @Test
    fun `an empty word has no typo and leaves the random stream as it was`() {
        for (op in Typos.Op.entries) {
            val rnd = Random(7)
            assertNull(op.name, Typos.typo("", op, geometry, letters, rnd))
            assertEquals(op.name, Random(7).nextInt(), rnd.nextInt())
        }
    }

    @Test
    fun `slips over a two-letter word that take all its letters end in null, not a crash (#703)`() {
        // "юд" of the held-out list: two omissions leave nothing for the third slip.
        for (seed in 0 until 2000) Typos.slipsWithTouches("юд", 3, geometry, letters, Random(seed))
    }
}
