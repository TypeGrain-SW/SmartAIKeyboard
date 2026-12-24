package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #762: a form the dictionary lacks ([Corrector.Config.formNearWordBand], #284) is not put in where a
 * dictionary word reads the typed keys nearly as well; it stays on the strip, one tap away.
 * "ккраигски" after "они" became "украинскии" (no word) beside "украинский", "отсылаед" became
 * "отсылае" beside "отсылает".
 */
class FormNearWordTest {
    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 8))
    private val ruWithoutRule = TestData.corrector("ru", Corrector.Config(maxResults = 8, formNearWordBand = Double.NEGATIVE_INFINITY))

    @Test
    fun `a made-up form beside a near dictionary word is only offered, first on the strip`() {
        val result = ru.correct("ккраигски", "они")
        assertNull(result.autoCorrection)
        assertEquals(Corrector.Kept.OFFERED, result.kept)
        assertEquals("украинскии", result.suggestions.first().text)
        assertTrue(result.suggestions.any { it.text == "украинский" })
    }

    @Test
    fun `the same typing without the rule puts the form in`() {
        assertEquals("украинскии", ruWithoutRule.correct("ккраигски", "они").autoCorrection)
        assertEquals("отсылае", ruWithoutRule.correct("отсылаед", "они").autoCorrection)
    }

    @Test
    fun `a form of the word is still on the strip when it is not put in`() {
        val result = ru.correct("отсылаед", "они")
        assertNull(result.autoCorrection)
        assertEquals(Corrector.Kept.OFFERED, result.kept)
        assertTrue(result.suggestions.any { it.text == "отсылае" })
        assertTrue(result.suggestions.any { it.text == "отсылает" })
    }

    @Test
    fun `a dictionary word is put in as before`() {
        // "ккраигски" after "это" is "украинский" (a dictionary word): the rule is about forms only.
        assertEquals("украинский", ru.correct("ккраигски", "это").autoCorrection)
        assertEquals("украинский", ruWithoutRule.correct("ккраигски", "это").autoCorrection)
    }

    @Test
    fun `a typed form of a rare word is still kept as typed`() {
        for (prev in listOf(BigramModel.START, "они", "это")) {
            assertNull("after $prev", ru.correct("хризантема", prev).autoCorrection)
        }
    }
}
