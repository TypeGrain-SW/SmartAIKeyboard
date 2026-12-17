package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The large keys layout (#387) moves the letters without loading the language again: the corrector takes
 * the new key places ([Corrector.useGeometry]) and never reuses a result computed for the old ones.
 */
class CorrectorGeometryTest {

    private val corrector = TestData.corrector("en", withContext = false)

    @Test
    fun `the same keys reuse the result, new keys compute it again`() {
        val first = corrector.correct("rhe")
        assertSame(first, corrector.correct("rhe"))
        corrector.useGeometry(TestData.geometry("en")) // a new geometry, the same places
        assertNotSame(first, corrector.correct("rhe"))
    }

    @Test
    fun `the costs follow the keys' new places`() {
        val model = PersonalModel("en")
        corrector.personal = model
        assertTrue(corrector.areNeighbourKeys('r', 't'))
        val near = corrector.correct("rhe").suggestions.map { it.text to it.cost }
        // R and T at the two ends of the top row: typing R for T is no longer a neighbour's slip.
        val far = listOf("tqweyuiopr", "asdfghjkl", "zxcvbnm").map { r -> r.map { it.toString() } }
        corrector.useGeometry(KeyGeometry(far, shiftKey = true))
        assertFalse(corrector.areNeighbourKeys('r', 't'))
        model.learnFix("rhe", "the")
        assertEquals(1.0, model.confusionFactor('t', 'r'), 0.0)
        assertNotEquals(near, corrector.correct("rhe").suggestions.map { it.text to it.cost })
    }
}
