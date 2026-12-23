package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A best word that costs too much to replace the typed word must not hide the near word right
 * behind it (#724). The lists are the ones the typing log of 2026-12-22 showed (three words each,
 * the scores and costs of `pickFrom`); a fourth word, a second near reading, is reconstructed,
 * not logged: the log kept three candidates only, and with just those three the pick already goes
 * to the near word. The reason it did not in the log is a second near word that makes a close call
 * for "fewerSlipsReading", which then hands the decision to the far top word.
 */
class FarWordBlockTest {

    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 8))

    private fun s(text: String, score: Double, cost: Double) = Corrector.Suggestion(text, score, cost, Corrector.Kind.CORRECTION)

    // Logged: рекой -18.46/3.12, ручкой -19.12/3.22, печкой -19.37/0.16; typed -29.3.
    private fun pechkoi(second: Corrector.Suggestion?) =
        ru.pickForTest(
            "печеой",
            listOfNotNull(s("рекой", -18.46, 3.12), s("ручкой", -19.12, 3.22), s("печкой", -19.37, 0.16), second),
            MAX_COST_6,
            -29.3,
        )

    // Logged: реки -16.78/3.1, мечети -18.67/2.74, печки -19.21/0.11; typed -26.9.
    private fun pechki(second: Corrector.Suggestion?) =
        ru.pickForTest(
            "печкт",
            listOfNotNull(s("реки", -16.78, 3.1), s("мечети", -18.67, 2.74), s("печки", -19.21, 0.11), second),
            MAX_COST_5,
            -26.9,
        )

    @Test
    fun `a near word leading its near rival clearly goes in behind a costly top word`() {
        // Reconstructed: "печной" (one near slip, cost 0.5) three points below "печкой". On master
        // the top word "рекой" (3.12, over the 3.0 limit) hands the decision to Kept.COST.
        assertEquals("печкой" to null, pechkoi(s("печной", -22.4, 0.5)))
    }

    @Test
    fun `two near readings stay a close call, now judged among themselves`() {
        // Reconstructed second words 0.2 and 0.5 below: the typed word stays, as a close call
        // (MARGIN), not as a word too far away (COST).
        for (gap in listOf(0.2, 0.5)) {
            assertEquals(null to "margin", pechkoi(s("печной", -19.37 - gap, 0.5)))
            assertEquals(null to "margin", pechki(s("печет", -19.21 - gap, 0.5)))
        }
    }

    @Test
    fun `without the rule the same lists end as too far`() {
        // The behaviour before #724: the limit is switched off with a negative near cost.
        val off = TestData.corrector("ru", Corrector.Config(maxResults = 8, nearBehindCost = -1.0))
        val list = listOf(s("рекой", -18.46, 3.12), s("ручкой", -19.12, 3.22), s("печкой", -19.37, 0.16), s("печной", -22.4, 0.5))
        assertEquals(null to "cost", off.pickForTest("печеой", list, MAX_COST_6, -29.3))
    }

    @Test
    fun `the logged lists alone already go to the near word`() {
        assertEquals("печкой" to null, pechkoi(null))
        assertEquals("печки" to null, pechki(null))
    }

    @Test
    fun `a word whose only candidates are far stays as typed`() {
        val far = listOf(s("рекой", -18.46, 3.12), s("ручкой", -19.12, 3.22))
        assertEquals(null to "cost", ru.pickForTest("печеой", far, MAX_COST_6, -29.3))
    }

    @Test
    fun `a near word that does not lead the typed word clearly does not unblock the far word`() {
        // 3 points over the typed word, not the 5 that makes it a clear reading.
        val list = listOf(s("рекой", -18.46, 3.12), s("печкой", -26.3, 0.16))
        assertEquals(null to "cost", ru.pickForTest("печеой", list, MAX_COST_6, -29.3))
    }

    @Test
    fun `a near word one slip costlier than the limit does not unblock either`() {
        // "не коччит": "кончит" costs 2.4, "кричит" (top) 3.4; none of them is a cheap near reading.
        val list = listOf(s("кричит", -20.84, 3.4), s("точит", -21.24, 3.5), s("кончит", -24.87, 2.4))
        assertEquals(null to "cost", ru.pickForTest("коччит", list, MAX_COST_6, -25.39))
        assertNull(ru.correct("коччит", "не").autoCorrection)
    }

    @Test
    fun `with touches on the keys the near word goes in, the two near words stay a close call`() {
        // "печеой": к typed as е, the touch towards the left neighbour (к lies left of е).
        val edge = Touch(-0.45f, 0f)
        val middle = Touch(0f, 0f)
        for (previous in listOf(null, "с", "топил", "это")) {
            for (touch in listOf(edge, middle)) {
                val r = ru.correct("печеой", previous, listOf(null, null, null, touch, null, null))
                assertEquals(r.toString(), "печкой", r.autoCorrection)
            }
            // "печкт": и typed as т. At the edge of the key it is clear; in the middle "печет" (one
            // near slip as well) makes a close call, as it should.
            val clear = ru.correct("печкт", previous, listOf(null, null, null, null, edge))
            assertEquals(clear.toString(), "печки", clear.autoCorrection)
        }
    }

    private companion object {
        /** The search limit for a typed word of 6 and of 5 letters (min(2.0 + 0.35 * n, 4.6)). */
        const val MAX_COST_6 = 4.1
        const val MAX_COST_5 = 3.75
    }
}
