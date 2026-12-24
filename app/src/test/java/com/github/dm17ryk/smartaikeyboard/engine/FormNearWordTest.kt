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
    fun `a form spelt with yo for a word the dictionary has with ye is put in`() {
        // The dictionary has "шелковое" but not "шёлковое": the right form is not held back for its own spelling.
        assertEquals("шёлковое", ru.correct("шёлеовое", "они").autoCorrection)
        assertEquals("платёжной", ru.correct("платёжеой", "они").autoCorrection)
        assertEquals("разъярённой", ru.correct("разъярёеной", "они").autoCorrection)
    }

    @Test
    fun `the held form leads the strip`() {
        assertEquals("отсылае", ru.correct("отсылаед", "они").suggestions.first().text)
        assertEquals("украинскии", ru.correct("ккраигски", "они").suggestions.first().text)
    }

    @Test
    fun `a fix the user has taught is put in`() {
        val taught = TestData.corrector("ru", Corrector.Config(maxResults = 8))
        val model = PersonalModel("ru")
        repeat(6) { model.learnFix("отсылаед", "отсылае") }
        taught.personal = model
        assertEquals("отсылае", taught.correct("отсылаед", "они").autoCorrection)
    }

    @Test
    fun `a form a dictionary word 1_25 to 2_0 dearer is put in, a wider band holds it back`() {
        // The band's upper side: with 2.0 these two are held back, with 1.25 they go in.
        val wide = TestData.corrector("ru", Corrector.Config(maxResults = 8, formNearWordBand = 2.0))
        for (typed in listOf("аботаемм", "некотрыхх")) {
            assertEquals(typed, typed.dropLast(1), ru.correct(typed, "они").autoCorrection)
            assertNull(typed, wide.correct(typed, "они").autoCorrection)
        }
    }

    /**
     * A band so wide that the rule acts on every form that has a near word. Words with their last letter
     * changed, so that the generator makes a form of the dictionary word ([Corrector.Config.formNearWordBand]).
     */
    private fun lastLetterSlips(lang: String, letters: String): List<String> {
        val lex = TestData.lexicon(lang)
        return lex.words().take(1500).filter { it.length >= 4 }.flatMap { w -> letters.map { w.dropLast(1) + it } }.filter { !lex.contains(it) }
    }

    @Test
    fun `Hebrew is left as it was where the rule would act`() {
        val wide = TestData.corrector("he", Corrector.Config(maxResults = 8, formNearWordBand = 1e9))
        val off = TestData.corrector("he", Corrector.Config(maxResults = 8, formNearWordBand = Double.NEGATIVE_INFINITY))
        val lex = TestData.lexicon("he")
        var forms = 0
        for (typed in lastLetterSlips("he", "תםיוהן")) {
            val without = off.correct(typed).autoCorrection
            if (without != null && !lex.contains(without)) forms++
            assertEquals(typed, without, wide.correct(typed).autoCorrection)
        }
        assertTrue("the sample has forms the rule would act on ($forms)", forms > 0)
    }

    /** Two typos whose form the rule would hold back, were it on for Hebrew: both stay as typed then. */
    @Test
    fun `Hebrew forms beside a near word are put in`() {
        val he = TestData.corrector("he", Corrector.Config(maxResults = 8))
        val lex = TestData.lexicon("he")
        for ((typed, form) in listOf("אגודךי" to "אגודלי", "העבריעני" to "העברייני")) {
            assertTrue(form, !lex.contains(form))
            assertEquals(typed, form, he.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `the same wide band does hold forms back in Russian`() {
        val wide = TestData.corrector("ru", Corrector.Config(maxResults = 8, formNearWordBand = 1e9))
        val lex = TestData.lexicon("ru")
        val held = lastLetterSlips("ru", "тмиуеь").count { typed ->
            val without = ruWithoutRule.correct(typed).autoCorrection
            without != null && !lex.contains(without) && wide.correct(typed).autoCorrection == null
        }
        assertTrue("held $held", held > 0)
    }

    @Test
    fun `a typed form of a rare word is still kept as typed`() {
        for (prev in listOf(BigramModel.START, "они", "это")) {
            assertNull("after $prev", ru.correct("хризантема", prev).autoCorrection)
        }
    }
}
