package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #704: in a long word a double letter of the word typed once is not a slip for the far-slips gate
 * ([Corrector.Config.doubleSlipMinLength], #543). A letter typed twice that the word has once still
 * is one ("песпттание", CorrectorTest). "заоегистрировпные" is two near slips (о, п) and the
 * dropped "н" of "зарегистрированные": it was kept as far slips.
 */
class DoubleLetterSlipTest {
    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 8))
    private val ruWithoutRule = TestData.corrector("ru", Corrector.Config(maxResults = 8, doubleSlipMinLength = Int.MAX_VALUE))

    private fun Corrector.run(typed: String, prev: String?, touches: List<Touch?>? = null) =
        if (touches != null) correct(typed, prev, touches) else if (prev == null) correct(typed) else correct(typed, prev)

    @Test
    fun `a long word with a dropped double letter and two near slips is fixed`() {
        val prevs = listOf(null, BigramModel.START, "это")
        for (prev in prevs) {
            assertEquals("after $prev", "зарегистрированные", ru.run("заоегистрировпные", prev).autoCorrection)
            val before = ruWithoutRule.run("заоегистрировпные", prev)
            assertNull("without the rule, after $prev", before.autoCorrection)
            assertEquals(Corrector.Kept.FAR_SLIPS, before.kept)
        }
    }

    @Test
    fun `the same with touches on the edges of the slipped keys`() {
        val left = Touch(-0.45f, 0f)
        val touches = List(17) { if (it == 2 || it == 13) left else null }
        assertEquals("зарегистрированные", ru.run("заоегистрировпные", BigramModel.START, touches).autoCorrection)
        val before = ruWithoutRule.run("заоегистрировпные", BigramModel.START, touches)
        assertNull(before.autoCorrection)
        assertEquals(Corrector.Kept.FAR_SLIPS, before.kept)
    }

    @Test
    fun `a word of seven or eight letters stays as it was`() {
        // "аппетит" (7) and "оппонент" (8), each with the double dropped and two near slips.
        for ((typed, word) in listOf("апнтиь" to "аппетит", "опогень" to "оппонент")) {
            for (prev in listOf<String?>(null)) {
                val result = ru.run(typed, prev)
                assertNull("$typed after $prev", result.autoCorrection)
                assertEquals(Corrector.Kept.FAR_SLIPS, result.kept)
                assertEquals(ruWithoutRule.run(typed, prev).autoCorrection, result.autoCorrection)
            }
            // The same with a lower limit would let it in, so the test shows the limit at work.
            val lower = TestData.corrector("ru", Corrector.Config(maxResults = 8, doubleSlipMinLength = 7))
            assertEquals(word, lower.run(typed, null).autoCorrection)
        }
    }

    @Test
    fun `collapseDoubles cuts each run of one letter to one`() {
        assertEquals("зарегистрированые", Corrector.collapseDoubles("зарегистрированные"))
        assertEquals("abc", Corrector.collapseDoubles("aabbcc"))
        assertEquals("a", Corrector.collapseDoubles("aaa"))
        assertEquals("", Corrector.collapseDoubles(""))
    }
}
