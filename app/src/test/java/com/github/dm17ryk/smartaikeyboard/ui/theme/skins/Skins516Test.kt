package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt

class Skins516Test {
    @Test
    fun `all finishes have descriptions and repeatable relief on narrow and wide keys`() {
        assertEquals(8, Skins516.ALL.size)
        for (skin in Skins516.ALL) {
            assertTrue(skin.id, skin.descriptionRes != null)
            for (role in listOf(KeyRole.LETTER, KeyRole.ENTER, KeyRole.SPACE)) {
                val m = skin.effects.capsFor(role).filterIsInstance<CapEffect.Material>().single()
                assertEquals(role == KeyRole.ENTER, m.enter)
                val w = if (role == KeyRole.SPACE) 320 else 72
                val a = MaterialTextures.render(m, w, 112, 516)
                assertArrayEquals(skin.id, a, MaterialTextures.render(m, w, 112, 516))
                assertTrue(skin.id, a.any { it != a.first() })
                assertTrue(skin.id, a.all { it ushr 24 == 255 })
            }
        }
    }

    @Test
    fun `every sample keeps contrast across the writing surface including Enter`() {
        for (skin in improved) for (role in listOf(KeyRole.LETTER, KeyRole.ENTER)) {
            val m = skin.effects.capsFor(role).filterIsInstance<CapEffect.Material>().single()
            val ink = if (m.enter) skin.theme.accent.legend else skin.theme.letter.legend
            for (variant in 0 until 16) {
                val face = MaterialTextures.render(m, 96, 128, 516 + variant * 1777)
                var worst = Double.MAX_VALUE
                for (y in 16 until 112) for (x in 12 until 84) {
                    worst = minOf(worst, ThemeColors.contrast(ink, face[y * 96 + x]))
                }
                assertTrue("${skin.id} $role sample $variant contrast $worst", worst >= ThemeColors.MIN_CONTRAST)
            }
        }
    }

    /**
     * Use the recorded pixels, including scaling and filtering. The phone captures start at the
     * digit row. Compare solid glyph interiors (no antialiasing) to the least favourable face
     * pixel in bands immediately above and below the digit, clear of the shadow and bevel.
     */
    @Test
    fun `recorded Russian digit legends clear 4 point 5 on the textured faces`() {
        for (skin in improved) {
            val image = ImageIO.read(File("src/test/screenshots/keyboard/skins/phone_${skin.id}_ru.png"))
            val ink = skin.theme.letter.legend
            val cell = image.width / 10.0
            val w = cell * 0.88
            val h = image.height * 0.165
            val cy = (image.height * 0.085).roundToInt()
            for (digit in 0..9) {
                val cx = ((digit + 0.5) * cell).roundToInt()
                val glyph = mutableListOf<Int>()
                val face = mutableListOf<Int>()
                val rx = (0.36 * w).toInt()
                val ry = (0.30 * h).toInt()
                for (dy in -ry..ry) for (dx in -rx..rx) {
                    val c = image.getRGB(cx + dx, cy + dy)
                    if (abs(dy) >= 0.24 * h) face.add(c)
                    else if (matchesInk(c, ink)) glyph.add(c)
                }
                val label = "${skin.id} digit ${(digit + 1) % 10}"
                assertTrue("$label missing solid strokes", glyph.size >= 4)
                val solid = glyph.sortedBy(ThemeColors::luminance)[glyph.size / 2]
                val worst = face.minOf { ThemeColors.contrast(solid, it) }
                assertTrue("$label contrast $worst", worst >= ThemeColors.MIN_CONTRAST)
            }
        }
    }

    private fun matchesInk(color: Int, ink: Int) = (0..16 step 8).all { shift ->
        abs(((color ushr shift) and 255) - ((ink ushr shift) and 255)) <= 3
    }

    private val improved = Skins516.ALL.filter { it.id in setOf("megalith", "forged_copper", "verdigris", "bronze") }
}
