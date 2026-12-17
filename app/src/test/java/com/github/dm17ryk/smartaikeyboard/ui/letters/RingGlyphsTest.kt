package com.github.dm17ryk.smartaikeyboard.ui.letters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glyph skin's own script (#483): every letter its own ring, neighbours unlike, digits left as text. */
class RingGlyphsTest {
    private val letters = RingGlyphs.ALPHABETS.flatMap { a -> a.map { it.toString() } }

    @Test
    fun `every letter of the three alphabets has a ring of its own`() {
        val sets = letters.map { RingGlyphs.slots(it)!! }
        assertEquals(sets.size, sets.toSet().size)
        sets.forEach { assertTrue(Integer.bitCount(it) in 2..4) }
    }

    @Test
    fun `letters next to each other in an alphabet differ by at least three marks`() {
        for (a in RingGlyphs.ALPHABETS) {
            a.zipWithNext().forEach { (x, y) ->
                val d = Integer.bitCount(RingGlyphs.slots(x.toString())!! xor RingGlyphs.slots(y.toString())!!)
                assertTrue("$x $y differ by $d", d >= RingGlyphs.MIN_APART)
            }
        }
    }

    @Test
    fun `a capital is its small letter and other letters get their own ring`() {
        assertEquals(RingGlyphs.slots("ж"), RingGlyphs.slots("Ж"))
        assertEquals(RingGlyphs.slots("q"), RingGlyphs.slots("Q"))
        val other = RingGlyphs.slots("é")!!
        assertTrue(letters.none { RingGlyphs.slots(it) == other })
    }

    @Test
    fun `digits, signs and words are drawn as text`() {
        for (s in listOf("1", ".", ",", "?", "", "ab", "123")) assertNull(s, RingGlyphs.slots(s))
    }

    @Test
    fun `a glyph is a dot and its marks, the faint ring is drawn by the legend`() {
        val shape = RingGlyphs.shape("a")
        assertNotNull(shape)
        assertEquals(Integer.bitCount(RingGlyphs.slots("a")!!), shape!!.lines.size)
        assertEquals(0, shape.rings.size)
        assertEquals(3, shape.discs.size)
    }
}
