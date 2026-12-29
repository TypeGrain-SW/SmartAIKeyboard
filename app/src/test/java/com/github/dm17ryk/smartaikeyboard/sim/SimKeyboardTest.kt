package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The simulator's keys sit where the corrector's [com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry] puts them (#297). */
class SimKeyboardTest {

    private val eps = 1e-9

    @Test
    fun `every key centre is the corrector's, with and without Shift`() {
        for (lang in TestData.shippedLanguages) {
            val sim = SimLanguage.load(lang).keyboard()
            val geometry = TestData.geometry(lang)
            for (ch in sim.letters) {
                val (sx, sy) = sim.center(ch)!!
                val (gx, gy) = geometry.center(ch)!!
                assertEquals("$lang '$ch' x", gx, sx, eps)
                assertEquals("$lang '$ch' y", gy, sy, eps)
            }
        }
    }

    @Test
    fun `hebrew letters start at the left edge and Delete takes the last place`() {
        val he = SimLanguage.load("he").keyboard()
        assertNull(he.shift)
        assertEquals(0.0, he.lastRowStart, eps)
        assertEquals(9.0, he.lastRowEnd, eps)
        assertEquals(9.5, he.delete.first, eps)
        assertEquals(1.0, he.keyWidth('ז')!!, eps)
    }

    @Test
    fun `english and russian have Shift and Delete as wide as a letter`() {
        // Seven letters under a row of ten; nine under eleven.
        for ((lang, key) in mapOf("en" to 10.0 / 9, "ru" to 1.0)) {
            val sim = SimLanguage.load(lang).keyboard()
            assertNotNull(sim.shift)
            assertEquals(lang, key, sim.lastRowStart, eps)
            assertEquals(lang, sim.width - key, sim.lastRowEnd, eps)
            assertEquals(lang, sim.width - key / 2, sim.delete.first, eps)
        }
    }

    @Test
    fun `in the large keys layout every key centre is KeyGeometry large's, today's rows and every arrangement`() {
        for (lang in listOf("en", "ru", "he")) {
            val spec = TestData.spec(lang)
            val today = spec.rows.drop(1).map { row -> row.keys.map { it.label } }
            val across = today.maxOf { row -> row.count { it.length == 1 } }
            val layouts = mapOf("today" to today) + LargeKeysLayout.Arrangement.entries.associate { a ->
                a.name to LargeKeysLayout.reflow(spec, a).rows.map { r -> r.keys.map { it.label } }
            }
            for ((name, rows) in layouts) {
                val sim = SimKeyboard(rows, spec.cased, physicalWidth = across.toDouble())
                val geometry = KeyGeometry.large(rows, spec.cased, standardKeysAcross = across)
                for (ch in sim.letters) {
                    val (sx, sy) = sim.center(ch)!!
                    val (gx, gy) = geometry.center(ch)!!
                    assertEquals("$lang $name '$ch' x", gx, sx, eps)
                    assertEquals("$lang $name '$ch' y", gy, sy, eps)
                }
            }
        }
    }

    @Test
    fun `with Shift and Delete as wide as a letter, they and the last row's letters share the row equally`() {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { r -> r.map { it.toString() } }
        val sim = SimKeyboard(rows, shiftKey = true)
        // Seven letters plus Shift and Delete: the letters start and end one key from the edges.
        assertEquals(10.0 / 9, sim.lastRowStart, eps)
        assertEquals(10.0 * 8 / 9, sim.lastRowEnd, eps)
        assertEquals(10.0 / 9, sim.keyWidth('z')!!, eps)
        // A press on Delete is no letter.
        assertEquals(SimKeyboard.Hit.Off, sim.hit(10.0 * 8.5 / 9, 2 * SimKeyboard.ROW_HEIGHT))
    }
}
