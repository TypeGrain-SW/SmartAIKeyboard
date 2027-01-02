package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** The space bar is measured as if the rows stood as far apart as usual, however far apart the page draws them (#1248). */
class RowGapSpaceTest {

    private val gaps = listOf(1.5, 2.0)

    /** Every kind of letter page the corrector is given, its rows [stretch] times as far apart as usual. */
    private fun pages(lang: String, stretch: Double): Map<String, KeyGeometry> {
        val rows = TestData.letterRows(lang)
        val cased = TestData.shiftKey(lang)
        val across = rows.maxOf { it.size }
        return mapOf(
            "standard" to KeyGeometry.standard(rows, cased, stretch),
            "large" to KeyGeometry.large(rows, cased, standardKeysAcross = across, rowStretch = stretch),
            "tablet" to KeyGeometry.tablet(rows, cased, TabletKeys(0.34, 0.66), stretch),
        )
    }

    private fun letters(lang: String) = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull()?.lowercaseChar() }

    @Test
    fun `the letters near the space bar do not depend on the row gap`() {
        for (lang in listOf("en", "ru", "he")) {
            val usual = pages(lang, 1.0)
            for (gap in gaps) for ((page, geometry) in pages(lang, gap)) {
                val expected = usual.getValue(page).lettersNearSpace(2.0)
                assertEquals("$lang $page $gap", expected, geometry.lettersNearSpace(2.0))
            }
        }
    }

    @Test
    fun `with the usual gap every distance to the space bar is the same number`() {
        for (lang in listOf("en", "ru", "he")) for ((page, geometry) in pages(lang, 1.0)) {
            for (ch in letters(lang)) {
                assertEquals("$lang $page $ch", geometry.spaceDistance(ch)!!, geometry.neighbourSpaceDistance(ch)!!, 0.0)
            }
        }
    }

    @Test
    fun `with a wider gap every distance to the space bar is the usual number`() {
        for (lang in listOf("en", "ru", "he")) {
            val usual = pages(lang, 1.0)
            for (gap in gaps) for ((page, geometry) in pages(lang, gap)) for (ch in letters(lang)) {
                assertEquals("$lang $page $gap $ch", usual.getValue(page).spaceDistance(ch)!!, geometry.neighbourSpaceDistance(ch)!!, 0.0)
            }
        }
    }

    @Test
    fun `words run together through a bottom row letter are split as with the usual gap`() {
        val wrong = ArrayList<String>()
        for ((lang, typed, meant) in listOf(
            Triple("en", "thankbyou", "thank you"), Triple("ru", "какмдела", "как дела"), Triple("he", "תודהנרבה", "תודה רבה"),
        )) {
            val corrector = TestData.corrector(lang, withNames = true)
            fun split(stretch: Double): Pair<String?, Double?> {
                corrector.useGeometry(KeyGeometry.standard(TestData.letterRows(lang), TestData.shiftKey(lang), stretch))
                val result = corrector.correct(typed)
                return result.autoCorrection to result.suggestions.firstOrNull { it.text == meant }?.cost
            }
            val usual = split(1.0)
            assertEquals("$lang $typed, usual gap", meant, usual.first)
            for (gap in gaps) split(gap).let { if (it != usual) wrong += "$lang $typed at $gap: $it, usual $usual" }
        }
        assertEquals("", wrong.joinToString("\n"))
    }
}
