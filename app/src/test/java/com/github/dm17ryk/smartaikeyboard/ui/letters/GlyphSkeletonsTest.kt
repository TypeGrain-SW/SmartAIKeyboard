package com.github.dm17ryk.smartaikeyboard.ui.letters

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The letters' centre lines (#487): the asset's format, what it holds, and that a broken line only drops its letter. */
class GlyphSkeletonsTest {
    private val asset: Map<String, Skeleton> by lazy {
        GlyphSkeletons.parse(File("src/main/assets/glyphs/skeletons.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `a line is read in glyph pixels, with its strokes, dots and joints`() {
        val m = GlyphSkeletons.parse(
            "# a comment\n" +
                "i\t100\t0\tFF 0,-500 0,0\t0,-700\t\n" +
                "o\t100\t200\tLL 0,-500 100,-250 0,0 -100,-250 0,-500\t\t\n" +
                "x\t100\t0\tFJ -100,0 0,-250;JF 0,-250 100,-500\t\t0,-250\n",
        )
        assertEquals(setOf("i", "o", "x"), m.keys)
        val px = GlyphSkeletons.PX_PER_EM / 1000f
        val i = m.getValue("i")
        assertEquals(100 * px, i.sw, 1e-4f)
        assertEquals(0f, i.counter, 0f)
        assertEquals(StrokeEnd.FREE, i.strokes.single().start)
        assertEquals(-500 * px, i.strokes.single().pts[1], 1e-4f)
        assertEquals(2, i.dots.size)
        val o = m.getValue("o")
        assertTrue(o.strokes.single().closed)
        assertEquals(200 * px, o.counter, 1e-4f)
        val x = m.getValue("x")
        assertEquals(listOf(StrokeEnd.FREE to StrokeEnd.JOINT, StrokeEnd.JOINT to StrokeEnd.FREE), x.strokes.map { it.start to it.end })
        assertEquals(2, x.joints.size)
    }

    @Test
    fun `a broken line drops only its letter`() {
        val m = GlyphSkeletons.parse(
            "a\t100\t0\tFF 0,0 1,1\t\t\n" +
                "b\tbad\t0\tFF 0,0 1,1\t\t\n" +
                "c\t100\t0\tFQ 0,0 1,1\t\t\n" +
                "d\t100\t0\tFL 0,0 1,1\t\t\n" +
                "e\t100\t0\tFF 0,0 1\t\t\n" +
                "f\t100\n",
        )
        assertEquals(setOf("a"), m.keys)
    }

    @Test
    fun `every letter of the shipped keyboards has a centre line, small and capital`() {
        val letters = "abcdefghijklmnopqrstuvwxyz" + "абвгдеёжзийклмнопрстуфхцчшщъыьэюя" + "0123456789"
        // The Hebrew keyboard has no key for final pe (ף).
        val hebrew = "אבגדהוזחטיכלמנסעפצקרשת" + "ךםןץ"
        val missing = (letters + letters.uppercase() + hebrew).map { it.toString() }.distinct().filter { it !in asset }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `every style draws every letter of the asset`() {
        val empty = mutableListOf<String>()
        for ((letter, sk) in asset) {
            // The ring glyphs (#483) are made up for letters only, not drawn from a centre line: see RingGlyphsTest.
            for (style in LetterStyle.entries - LetterStyle.NORMAL - LetterStyle.RINGS) {
                val shape = LetterShapes.of(sk, style, letter)
                assertNotNull("$letter $style", shape)
                if (shape!!.fills.isEmpty() && shape.discs.isEmpty() && shape.lines.isEmpty()) empty += "$letter $style"
            }
        }
        assertEquals(emptyList<String>(), empty)
    }

    @Test
    fun `normal letters are the font, not a shape`() {
        assertNull(LetterShapes.of(asset.getValue("a"), LetterStyle.NORMAL, "a"))
    }

    @Test
    fun `dial gives crowded letters fewer, longer ticks`() {
        for (letter in listOf("Ж", "Ш", "Щ", "W", "ж", "ш", "щ", "w", "M", "ש")) {
            val ticks = LetterShapes.of(asset.getValue(letter), LetterStyle.DIAL, letter)!!.lines.size
            assertTrue("$letter has $ticks ticks", ticks <= LetterShapes.DIAL_MAX_TICKS)
        }
    }

    @Test
    fun `every polygon turns clockwise on screen, so overlapping ones add up`() {
        for (style in listOf(LetterStyle.BLADE, LetterStyle.BLOCK, LetterStyle.DIAL)) {
            for (letter in listOf("a", "Ж", "א", "8", "B")) {
                LetterShapes.of(asset.getValue(letter), style, letter)!!.fills.forEach { assertTrue("$letter $style", area(it) >= 0) }
            }
        }
        val ccw = floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f, 1f, 0f)
        assertTrue(area(ccw) < 0)
        assertTrue(area(LetterShapes.clockwise(ccw)) > 0)
    }

    @Test
    fun `organic letters wave the same way every time, each letter its own way`() {
        // The same centre line, waved by the letter it is drawn for.
        fun discs(letter: String) = LetterShapes.of(asset.getValue("o"), LetterStyle.ORGANIC, letter)!!.discs
        assertTrue(discs("o").contentEquals(discs("o")))
        assertFalse(discs("o").contentEquals(discs("x")))
    }

    @Test
    fun `block keeps a thin counter open and V slanted`() {
        val a = asset.getValue("a")
        val block = LetterShapes.of(a, LetterStyle.BLOCK, "a")!!
        // Each bar is at most the smallest counter's share wide: a bar's quad is 2h across.
        val widest = block.fills.filter { it.size == 8 }.maxOf { quadWidth(it) }
        assertTrue("bars $widest wide for a counter of ${a.counter}", widest <= 2 * 0.38f * (a.counter + a.sw / 2) + 0.01f)
        // V's strokes keep their slant: a bar that is neither upright, level nor at 45 degrees.
        val v = LetterShapes.of(asset.getValue("V"), LetterStyle.BLOCK, "V")!!
        val slanted = v.fills.filter { it.size == 8 }.any { q ->
            val deg = Math.toDegrees(kotlin.math.atan2((q[3] - q[1]).toDouble(), (q[2] - q[0]).toDouble())).let { (it % 45 + 45) % 45 }
            deg > 8 && deg < 37
        }
        assertTrue("V's bars are snapped to 45-degree steps", slanted)
    }

    @Test
    fun `the letter style is kept with the look, and an unknown one is normal`() {
        val s = KeyboardStyle(letterStyle = LetterStyle.CIRCUIT)
        assertEquals(LetterStyle.CIRCUIT, KeyboardStyle.fromMap(s.toMap()).letterStyle)
        assertEquals(LetterStyle.NORMAL, KeyboardStyle.fromMap(emptyMap()).letterStyle)
        assertEquals(LetterStyle.NORMAL, LetterStyle.byName("SPARKLE"))
    }

    private fun area(xy: FloatArray): Double {
        var a = 0.0
        val n = xy.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            a += xy[2 * i].toDouble() * xy[2 * j + 1] - xy[2 * j].toDouble() * xy[2 * i + 1]
        }
        return a / 2
    }

    /** The distance between a bar quad's two long sides: its first corner to the line of its third and fourth. */
    private fun quadWidth(q: FloatArray): Float {
        val dx = q[6] - q[4]
        val dy = q[7] - q[5]
        val len = kotlin.math.hypot(dx, dy)
        return kotlin.math.abs((q[0] - q[4]) * dy - (q[1] - q[5]) * dx) / len
    }
}
