package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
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

    private fun largeKeys(rowStretch: Double = 1.0): KeyGeometry {
        val large = LargeKeysLayout.reflow(TestData.spec("en"), LargeKeysLayout.Arrangement.EVEN_WIDTH)
        val rows = large.rows.map { row -> row.keys.map { it.label } }
        return KeyGeometry.large(rows, large.cased, standardKeysAcross = 10, rowStretch = rowStretch)
    }

    @Test
    fun `the same keys reuse the result, new keys compute it again`() {
        val first = corrector.correct("rhe")
        assertSame(first, corrector.correct("rhe"))
        corrector.useGeometry(TestData.geometry("en")) // a new geometry, the same places
        assertNotSame(first, corrector.correct("rhe"))
    }

    @Test
    fun `a confusion survives hiding the number row and saving on a layout where the keys are far apart`() {
        val model = PersonalModel("en")
        corrector.personal = model
        model.learnFix("cqt", "cat")
        val learned = model.confusionFactor('a', 'q')
        assertTrue(learned < 1.0)

        corrector.useGeometry(KeyGeometry.standard(TestData.letterRows("en"), shiftKey = true, rowStretch = 1.25))
        assertEquals(learned, model.confusionFactor('a', 'q'), 0.0)

        corrector.useGeometry(largeKeys())
        assertFalse(corrector.areNeighbourKeys('q', 'a'))
        assertEquals(1.0, model.confusionFactor('a', 'q'), 0.0)
        model.learnFix("cqt", "cat") // must not add to the count here
        val loaded = PersonalModel.load("en", buildString { model.save(this) }.reader().buffered())
        corrector.personal = loaded
        assertEquals(1.0, loaded.confusionFactor('a', 'q'), 0.0)
        corrector.useGeometry(TestData.geometry("en"))
        assertEquals(learned, loaded.confusionFactor('a', 'q'), 0.0)
    }

    @Test
    fun `a confusion learned on large keys is hidden on standard keys and returns on large keys`() {
        val model = PersonalModel("en")
        corrector.personal = model
        corrector.useGeometry(largeKeys())
        model.learnFix("sqt", "sit") // I sits below Q only on large keys.
        val learned = model.confusionFactor('i', 'q')
        assertTrue(learned < 1.0)
        corrector.useGeometry(TestData.geometry("en"))
        assertEquals(1.0, model.confusionFactor('i', 'q'), 0.0)
        corrector.useGeometry(largeKeys())
        assertEquals(learned, model.confusionFactor('i', 'q'), 0.0)
        corrector.useGeometry(largeKeys(rowStretch = 1.25))
        assertTrue(corrector.areNeighbourKeys('q', 'i'))
        assertEquals(learned, model.confusionFactor('i', 'q'), 0.0)
    }

    @Test
    fun `stretched rows still learn vertical slips and ignore distant keys`() {
        val model = PersonalModel("en")
        corrector.personal = model
        val taller = KeyGeometry.standard(TestData.letterRows("en"), shiftKey = true, rowStretch = 1.25)
        corrector.useGeometry(taller)
        assertTrue(taller.distance('q', 'a')!! > Corrector.NEIGHBOUR_KEY_DISTANCE)
        assertTrue(corrector.areNeighbourKeys('q', 'a'))
        assertFalse(corrector.areNeighbourKeys('q', 'z'))
        model.learnFix("cqt", "cat")
        assertTrue(model.confusionFactor('a', 'q') < 1.0)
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
