package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A best word that costs too much to replace the typed word must not hide the near word right
 * behind it (#724, #803): the near word leads the strip, one tap away, and the typed word stays.
 * Put in on its own, it was right only 3.6 to 9.7 times for each wrong one (measured on #803), short
 * of ten to one. The lists are the ones the typing log of 2026-12-22 showed (three words each, the
 * scores and costs of `pickFrom`); a fourth word, a second near reading, is reconstructed.
 */
class FarWordBlockTest {

    private val ru = TestData.corrector("ru", Corrector.Config(maxResults = 8))
    private val he = TestData.corrector("he", Corrector.Config(maxResults = 8))

    private fun s(text: String, score: Double, cost: Double) = Corrector.Suggestion(text, score, cost, Corrector.Kind.CORRECTION)

    private val pechkoiList = listOf(s("рекой", -18.46, 3.12), s("ручкой", -19.12, 3.22), s("печкой", -19.37, 0.16))
    private val pechkiList = listOf(s("реки", -16.78, 3.1), s("мечети", -18.67, 2.74), s("печки", -19.21, 0.11))

    @Test
    fun `a near word behind a costly top word leads the strip and is not put in`() {
        // Reconstructed: "печной" (one near slip, cost 0.5) three points below "печкой". The top word
        // "рекой" (3.12, over the 3.0 limit) is too far to go in.
        val list = pechkoiList + s("печной", -22.4, 0.5)
        assertEquals(null to "cost", ru.pickForTest("печеой", list, MAX_COST_6, -29.3))
        assertEquals("печкой", ru.offerForTest("печеой", list, MAX_COST_6, -29.3))
    }

    @Test
    fun `two near readings stay a close call and offer neither`() {
        for (gap in listOf(0.2, 0.5)) {
            val a = pechkoiList + s("печной", -19.37 - gap, 0.5)
            assertEquals(null to "margin", ru.pickForTest("печеой", a, MAX_COST_6, -29.3))
            assertNull(ru.offerForTest("печеой", a, MAX_COST_6, -29.3))
            assertEquals(null to "margin", ru.pickForTest("печкт", pechkiList + s("печет", -19.21 - gap, 0.5), MAX_COST_5, -26.9))
        }
    }

    @Test
    fun `without the rule nothing is offered`() {
        val off = TestData.corrector("ru", Corrector.Config(maxResults = 8, nearBehindCost = -1.0))
        val list = pechkoiList + s("печной", -22.4, 0.5)
        assertEquals(null to "cost", off.pickForTest("печеой", list, MAX_COST_6, -29.3))
        assertNull(off.offerForTest("печеой", list, MAX_COST_6, -29.3))
    }

    @Test
    fun `the logged lists alone already go to the near word`() {
        assertEquals("печкой" to null, ru.pickForTest("печеой", pechkoiList, MAX_COST_6, -29.3))
        assertEquals("печки" to null, ru.pickForTest("печкт", pechkiList, MAX_COST_5, -26.9))
    }

    @Test
    fun `a word whose only candidates are far stays as typed and offers nothing`() {
        val far = listOf(s("рекой", -18.46, 3.12), s("ручкой", -19.12, 3.22))
        assertEquals(null to "cost", ru.pickForTest("печеой", far, MAX_COST_6, -29.3))
        assertNull(ru.offerForTest("печеой", far, MAX_COST_6, -29.3))
    }

    @Test
    fun `a near word below the typed word is not offered`() {
        val list = listOf(s("рекой", -18.46, 3.12), s("печкой", -30.0, 0.16))
        assertEquals(null to "cost", ru.pickForTest("печеой", list, MAX_COST_6, -29.3))
        assertNull(ru.offerForTest("печеой", list, MAX_COST_6, -29.3))
    }

    @Test
    fun `a near word one slip costlier than the limit is not offered either`() {
        // "не коччит": "кончит" costs 2.4, "кричит" (top) 3.4; none of them is a cheap near reading.
        val list = listOf(s("кричит", -20.84, 3.4), s("точит", -21.24, 3.5), s("кончит", -24.87, 2.4))
        assertEquals(null to "cost", ru.pickForTest("коччит", list, MAX_COST_6, -25.39))
        assertNull(ru.offerForTest("коччит", list, MAX_COST_6, -25.39))
        assertNull(ru.correct("коччит", "не").autoCorrection)
    }

    @Test
    fun `the near word past a costly top word leads the strip`() {
        // The top word ("вкусный", "להיות") is too far to go in; the near word, one slip away and close below
        // it, is offered first, and the typed word stays. Hebrew with a random touch scatter (the review of #754).
        val off = TestData.corrector("ru", Corrector.Config(maxResults = 8, nearBehindCost = -1.0))
        val r = ru.correct("гевкусный", "очень")
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(r.toString(), "невкусный", r.suggestions.first().text)
        assertNotEquals("невкусный", off.correct("гевкусный", "очень").suggestions.first().text)

        val offHe = TestData.corrector("he", Corrector.Config(maxResults = 8, nearBehindCost = -1.0))
        val omelettes = listOf(
            Touch(-0.09f, -0.31f), Touch(-0.29f, 0.02f), Touch(0.21f, 0.25f), Touch(0.37f, 0.11f), Touch(0.32f, 0.23f), Touch(-0.20f, -0.54f),
        )
        val h = he.correct("חהיתות", "להכין", omelettes)
        assertNull(h.toString(), h.autoCorrection)
        assertEquals(h.toString(), "חביתות", h.suggestions.first().text)
        assertNotEquals("חביתות", offHe.correct("חהיתות", "להכין", omelettes).suggestions.first().text)
    }

    @Test
    fun `two near readings behind a costly top word stay a close call with touches`() {
        val middle = Touch(0f, 0f)
        val r = ru.correct("печкт", "топил", listOf(null, null, null, null, middle))
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(r.toString(), "margin", r.kept?.tag)
    }

    // #497: a spelling slip still goes in where the keys keep the typed word.
    private fun strong(lang: String) =
        TestData.corrector(lang, Corrector.Config(maxResults = 8)).also { it.strength = AutocorrectStrength.STRONG.boldness }

    @Test
    fun `a spelling slip still goes in - a red apple`() {
        val r = ru.correct("краснои", "яблоко")
        assertEquals(r.toString(), "красное", r.autoCorrection)
    }

    @Test
    fun `a spelling slip still goes in - oxygen`() {
        val r = ru.correct("кислородо", "атома")
        assertEquals(r.toString(), "кислорода", r.autoCorrection)
    }

    @Test
    fun `a spelling slip still goes in - news, strong`() {
        val r = strong("ru").correct("новосте", "плохие")
        assertEquals(r.toString(), "новости", r.autoCorrection)
    }

    @Test
    fun `a spelling slip still goes in - customer, strong`() {
        val r = strong("en").correct("customar", "tough")
        assertEquals(r.toString(), "customer", r.autoCorrection)
    }

    @Test
    fun `a word of middling cost that the retry leaves in the pool is not offered`() {
        // реки costs 3.1 (too much); печать costs 2.8: it stays a rival of "печки", nothing is offered.
        val list = listOf(s("реки", -16.78, 3.1), s("печать", -18.41, 2.8), s("печки", -19.21, 0.11), s("печет", -19.41, 0.5))
        assertEquals(null to "cost", ru.pickForTest("печкт", list, MAX_COST_5, -26.9))
        assertNull(ru.offerForTest("печкт", list, MAX_COST_5, -26.9))
    }

    @Test
    fun `a near word that is a higher word misspelt is not offered`() {
        // A key slip and a spelling slip: "посмотрим" is too far by the keys. The near word "посмотрем" is
        // "посмотрим" misspelt (a form the corrector makes up, #829), so it does not move it down (#803).
        val r = ru.correct("посмотрнм", "ка")
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(r.toString(), "посмотрим", r.suggestions.first().text)
    }

    @Test
    fun `a near word far less likely than the first word is not offered`() {
        // "слёзы" (л for з, far keys) leads "следы" (one near slip) by 6 points after "текут": the strip keeps
        // it first ([Corrector.Config.nearOfferMaxLead]). With no limit "следы" was offered before it.
        val r = ru.correct("слёлы", "текут")
        assertNull(r.toString(), r.autoCorrection)
        assertEquals(r.toString(), "слёзы", r.suggestions.first().text)
        val open = TestData.corrector("ru", Corrector.Config(maxResults = 8, nearOfferMaxLead = Double.POSITIVE_INFINITY))
        assertEquals("следы", open.correct("слёлы", "текут").suggestions.first().text)
        // With the touches of a phone (a random scatter), "сияют" leads "сияли" by 5.6: it stays first.
        val shone = listOf(Touch(-0.11f, 0.07f), Touch(-0.10f, -0.31f), Touch(-0.11f, 0.01f), Touch(0.46f, -0.03f), Touch(0.42f, -0.25f))
        assertEquals("сияют", ru.correct("сиялм", "звезды", shone).suggestions.first().text)
        assertEquals("сияли", open.correct("сиялм", "звезды", shone).suggestions.first().text)
    }
    private companion object {
        /** The search limit for a typed word of 6 and of 5 letters (min(2.0 + 0.35 * n, 4.6)). */
        const val MAX_COST_6 = 4.1
        const val MAX_COST_5 = 3.75
    }
}
