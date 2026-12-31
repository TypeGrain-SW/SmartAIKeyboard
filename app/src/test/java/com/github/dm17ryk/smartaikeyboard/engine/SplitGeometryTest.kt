package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry.SplitPlaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the split keyboard's letters are (#1123), and which copy of a doubled one was touched. */
class SplitGeometryTest {

    private fun split(lang: String, doubled: Boolean = true) =
        KeyGeometry.split(TestData.letterRows(lang), TestData.shiftKey(lang), SplitPlaces(0.857, doubled))

    @Test
    fun `a middle letter has a key on each half, the others one`() {
        val en = split("en")
        for (ch in "tygvb") if (ch != 'b') assertNotEquals("$ch", en.center(ch, KeyHalf.LEFT), en.center(ch, KeyHalf.RIGHT))
        for (ch in "qwerasdzxcuiophjklnm") if (ch != 'v') assertEquals("$ch", en.center(ch, KeyHalf.LEFT), en.center(ch, KeyHalf.RIGHT))
        val single = split("en", doubled = false)
        for (ch in 'a'..'z') assertEquals("$ch", single.center(ch, KeyHalf.LEFT), single.center(ch, KeyHalf.RIGHT))
    }

    @Test
    fun `letters across the gap are no neighbours, those beside either copy are`() {
        val single = split("en", doubled = false)
        assertTrue(single.distance('t', 'y')!! > 3)
        val en = split("en")
        assertEquals("y stands beside t on the left", 1.0, en.distance('t', 'y')!!, 1e-9)
        assertEquals("and beside u on the right", 1.0, en.distance('y', 'u')!!, 1e-9)
        assertTrue(en.distance('r', 'u')!! > 3)
    }

    @Test
    fun `every language's letters are all there`() {
        for (lang in listOf("en", "ru", "he")) {
            val g = split(lang)
            for (ch in TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }) assertTrue("$lang $ch", g.contains(ch))
            assertNull(g.center('1'))
        }
    }

    @Test
    fun `the copy near the finger is the one meant`() {
        val en = split("en")
        val (x, y) = en.center('t', KeyHalf.RIGHT)!!
        assertEquals(en.center('y', KeyHalf.RIGHT), en.centerNear('y', x, y))
        assertEquals(en.center('t', KeyHalf.RIGHT), en.centerNear('t', x, y))
    }
}
