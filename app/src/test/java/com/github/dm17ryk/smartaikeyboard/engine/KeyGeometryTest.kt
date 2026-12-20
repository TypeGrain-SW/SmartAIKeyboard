package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The corrector's key positions follow the keys as the keyboard draws them (#297). */
class KeyGeometryTest {

    private val eps = 1e-9

    private fun x(g: KeyGeometry, ch: Char) = g.center(ch)!!.first
    private fun y(g: KeyGeometry, ch: Char) = g.center(ch)!!.second

    @Test
    fun `hebrew has no Shift, so its last row lines up with the rows above`() {
        assertFalse(TestData.shiftKey("he"))
        val he = TestData.geometry("he")
        // The view: nine letters and Delete, ten equal keys across the row, as in the rows above.
        assertEquals(x(he, 'ק'), x(he, 'ז'), eps) // first key under the first key
        assertEquals(x(he, 'ש'), x(he, 'ז'), eps)
        assertEquals(x(he, 'ך'), x(he, 'ץ'), eps) // ninth under ninth: Delete takes the tenth place
        assertEquals(0.5, x(he, 'ז'), eps)
        assertEquals(8.5, x(he, 'ץ'), eps)
        assertTrue(y(he, 'ז') > y(he, 'ש'))
        // Neighbours across rows are as close as on the screen: ז sits right below ש.
        assertEquals(y(he, 'ז') - y(he, 'ש'), he.distance('ז', 'ש')!!, eps)
    }

    @Test
    fun `the same hebrew rows with Shift keep the old positions`() {
        val withShift = KeyGeometry(TestData.letterRows("he"), shiftKey = true)
        // Between Shift and Delete of 1.5 keys each: (10 - 3) / 9 keys.
        assertEquals(1.5 + 0.5 * 7.0 / 9, x(withShift, 'ז'), eps)
        assertTrue(x(withShift, 'ז') > x(TestData.geometry("he"), 'ז'))
    }

    /** The positions as they were before #297: every last row between Shift and Delete of 1.5 keys. */
    private fun oldCentres(rows: List<List<String>>): Map<Char, Pair<Double, Double>> {
        val letters = rows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }.filter { it.isNotEmpty() }
        val widest = letters.maxOf { it.size }.toDouble()
        return buildMap {
            letters.forEachIndexed { r, row ->
                val left = if (r == letters.lastIndex) 1.5 else 0.0
                val keyWidth = (widest - 2 * left) / row.size
                row.forEachIndexed { i, ch -> put(ch, left + (i + 0.5) * keyWidth to r * 1.35) }
            }
        }
    }

    @Test
    fun `the large keys layout has equal keys with Shift and Delete as wide, measured in today's key widths`() {
        // English C (#387): 7/7/7/5 with Shift and Delete, every key a seventh of the width: 10/7 of today's keys.
        val rows = listOf("qwertyu", "iopasdf", "ghjklzx", "cvbnm").map { r -> r.map { it.toString() } }
        val g = KeyGeometry.large(rows, shiftKey = true, standardKeysAcross = 10)
        val key = 10.0 / 7
        assertEquals(key, g.keyWidth, eps)
        assertEquals(0.5 * key, x(g, 'q'), eps)
        assertEquals(1.5 * key, x(g, 'c'), eps) // after Shift, one key wide
        assertEquals(x(g, 'w'), x(g, 'c'), eps)
        assertEquals(key, g.distance('q', 'w')!!, eps)
        // A keyboard as tall as today's: rows as far apart as today's.
        assertEquals(1.35, g.distance('q', 'i')!!, eps)
        // Today's keyboard is measured in its own key widths.
        assertEquals(1.0, TestData.geometry("en").keyWidth, eps)
        // Rows drawn taller (a page with fewer rows, #387) are farther apart.
        assertEquals(1.35 * 1.25, KeyGeometry.large(rows, shiftKey = true, standardKeysAcross = 10, rowStretch = 1.25).distance('q', 'i')!!, eps)
    }

    @Test
    fun `the usual layout without its number row keeps its keys, the rows farther apart`() {
        val rows = TestData.letterRows("en")
        val usual = KeyGeometry.standard(rows, shiftKey = true)
        val taller = KeyGeometry.standard(rows, shiftKey = true, rowStretch = 1.3)
        assertEquals(x(usual, 'q'), x(taller, 'q'), eps)
        assertEquals(usual.distance('q', 'w')!!, taller.distance('q', 'w')!!, eps)
        assertEquals(1.3 * (y(usual, 'a') - y(usual, 'q')), y(taller, 'a') - y(taller, 'q'), eps)
        assertEquals(1.0, taller.keyWidth, eps)
    }

    @Test
    fun `english and russian keep their Shift and their key positions`() {
        for (lang in listOf("en", "ru")) {
            assertTrue(lang, TestData.shiftKey(lang))
            val g = TestData.geometry(lang)
            for ((ch, centre) in oldCentres(TestData.letterRows(lang))) {
                assertEquals("$lang '$ch' x", centre.first, x(g, ch), eps)
                assertEquals("$lang '$ch' y", centre.second, y(g, ch), eps)
            }
        }
    }
}
