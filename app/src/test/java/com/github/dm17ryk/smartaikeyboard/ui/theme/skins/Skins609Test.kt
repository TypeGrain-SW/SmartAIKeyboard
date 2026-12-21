package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The field skins (#609): after the cockpits in the gallery, and every legend reads at 4.5:1 on what its face
 * really shows, at rest and pressed: the palette, the Enter's lit dome (its light middle and half way out), and
 * over them every see-through layer a skin lays on the face, all its lightening ones at once (a gloss, a shade's
 * light top, the sand's haze where a legend's foot is) and all its darkening ones (a shade's deep foot). Water
 * drops are kept off the legend, so they are not under it.
 */
class Skins609Test {

    @Test
    fun `the field skins are together in the gallery, after the cockpits`() {
        val at = Skins.ALL.indexOf(Skins609.ALL.first())
        assertEquals(Skins609.ALL, Skins.ALL.subList(at, at + Skins609.ALL.size))
        assertTrue(at > Skins.ALL.indexOf(Skins607.ALL.last()))
        for (skin in Skins609.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every field legend reads on every face it lies on`() {
        for (skin in Skins609.ALL) {
            val lowest = lowestContrast(skin)
            println("#609 ${skin.id}: lowest legend contrast %.2f".format(lowest))
            assertTrue("${skin.id}: %.2f < 4.5".format(lowest), lowest >= ThemeColors.MIN_CONTRAST)
        }
    }

    @Test
    fun `every field skin has the lit green Enter on sculpted caps`() {
        for (skin in Skins609.ALL) {
            val enter = skin.effects.capsFor(KeyRole.ENTER)
            assertEquals(skin.id, GREEN_INK, skin.theme.accent.legend)
            assertTrue(skin.id, enter.any { it is CapEffect.Halo && it.under })
            assertTrue(skin.id, enter.any { it is Dome })
            // No drops or dust on the lit cap.
            assertTrue(skin.id, enter.none { it is Drops || it is Dust })
            assertEquals(skin.id, KeyShape.CHICLET, skin.shape)
            assertTrue(skin.id, skin.sculpt != null)
        }
    }

    @Test
    fun `the field skins look apart from the hazard lab and industrial skins`() {
        for (skin in Skins609.ALL) for (other in listOf(Skins480.HAZARD_LAB, Skins480.INDUSTRIAL)) {
            assertNotEquals(skin.id, other.theme.letter.top, skin.theme.letter.top)
            assertNotEquals(skin.id, other.theme.accent.top, skin.theme.accent.top)
            assertNotEquals(skin.id, other.font, skin.font)
            assertNotEquals(skin.id, other.sculpt, skin.sculpt)
        }
    }

    @Test
    fun `the sand lies low on the face`() {
        val dust = Skins609.DESERT_CASE.effects.capsFor(KeyRole.LETTER).filterIsInstance<Dust>().single()
        assertEquals(0, dust.hazeAt(0f))
        assertEquals(0, dust.hazeAt(dust.from))
        assertEquals(dust.ink ushr 24, dust.hazeAt(1f))
        var last = 0
        for (i in 0..10) {
            val a = dust.hazeAt(i / 10f)
            assertTrue("at ${i / 10f}", a >= last)
            last = a
        }
        // Thin where a legend's foot is.
        assertTrue(dust.hazeAt(LEGEND_FOOT) < (dust.ink ushr 24) / 3)
    }

    @Test
    fun `the straps run between the rows, over the first and under the last`() {
        // Three rows of two keys, 40 px tall, 4 px apart.
        val where = floatArrayOf(
            0f, 10f, 50f, 50f, 50f, 10f, 100f, 50f,
            0f, 54f, 50f, 94f, 50f, 54f, 100f, 94f,
            0f, 98f, 50f, 138f, 50f, 98f, 100f, 138f,
        )
        assertEquals(listOf(10f, 52f, 96f, 138f), WebbingStraps.rowLines(where, 6, 1f))
        assertEquals(emptyList<Float>(), WebbingStraps.rowLines(where, 0, 1f))
    }

    @Test
    fun `the field decks are their own and the same every time`() {
        for (skin in Skins609.ALL) {
            val deck = skin.deck!!
            val a = DeckTextures.render(deck, W, H, DENSITY)
            assertTrue(skin.id, a.contentEquals(DeckTextures.render(deck, W, H, DENSITY)))
            assertTrue(skin.id, a.toSet().size > SHADES)
        }
    }

    @Test
    fun `the moss grows in the corners, not in the middle`() {
        val deck = Skins609.FIELD_MOSS.deck!!
        val with = DeckTextures.render(deck, W, H, DENSITY)
        val without = DeckTextures.render(deck.copy(layers = deck.layers.filter { it.texture != DeckTexture.MOSS }), W, H, DENSITY)
        // The bottom left corner is moss; the middle is the case.
        val corner = (H - 2) * W + 2
        assertNotEquals(without[corner], with[corner])
        val middle = H / 2 * W + W / 4
        assertEquals(without[middle], with[middle])
    }

    @Test
    fun `the night rain Enter's light spills over its neighbours and leaves its own face clear`() {
        val spill = Skins609.NIGHT_RAIN.deck!!.spill!!
        // Near the Enter, as its deck glow.
        val glow = Skins609.NIGHT_RAIN.deck!!.glow!!
        assertTrue(kotlin.math.abs(spill.x - glow.x) < NEAR && kotlin.math.abs(spill.y - glow.y) < NEAR)
        assertEquals(0f, spill.share(0f))
        assertEquals(0f, spill.share(spill.hole))
        assertEquals(0f, spill.share(1f))
        // Up past the hole to full, then down to nothing at the radius.
        var top = 0f
        var at = 0f
        for (i in 0..100) {
            val s = spill.share(i / 100f)
            assertTrue("at ${i / 100f}", s in 0f..1f)
            if (s > top) { top = s; at = i / 100f }
        }
        assertEquals(1f, top, 0.01f)
        assertTrue(at > spill.hole && at < 0.5f)
        var last = top
        for (i in (at * 100).toInt()..100) {
            val s = spill.share(i / 100f)
            assertTrue("at ${i / 100f}", s <= last)
            last = s
        }
        // Only the night rain has one.
        for (skin in Skins609.ALL - Skins609.NIGHT_RAIN) assertEquals(skin.id, null, skin.deck?.spill)
    }

    /** The lowest contrast of any legend of [skin] on any face it lies on, at rest or pressed, under a spill too. */
    private fun lowestContrast(skin: Skin): Double {
        var lowest = Double.MAX_VALUE
        for (role in KeyRole.entries) {
            val p = skin.theme.paletteFor(role, palette(skin.theme, role))
            val caps = skin.effects.capsFor(role)
            val bases = mutableListOf(p.top)
            caps.filterIsInstance<Dome>().firstOrNull()?.let { d ->
                bases += d.center
                bases += ThemeColors.mix(d.center, d.edge, DOME_LEGEND)
            }
            val lighten = mutableListOf<Int>()
            val darken = mutableListOf<Int>()
            caps.filterIsInstance<CapEffect.Gloss>().firstOrNull()?.let { lighten += alpha(WHITE, it.alpha) }
            caps.filterIsInstance<CapEffect.FaceShade>().firstOrNull()?.let { lighten += it.top; darken += it.bottom }
            caps.filterIsInstance<Dust>().firstOrNull()?.let { lighten += (it.hazeAt(LEGEND_FOOT) shl 24) or (it.ink and 0x00FFFFFF) }
            val faces = bases.flatMap { listOf(it, over(it, lighten), over(it, darken)) }
            for (face in faces.flatMap { listOf(it, ThemeColors.mix(it, p.side, KeyLights.PRESS_DARKEN)) }) {
                // A spill is over the legend and the face both, at its strongest.
                val spills = listOf(p.legend to face) + listOfNotNull(skin.deck?.spill).map { s ->
                    over(p.legend, listOf(s.color)) to over(face, listOf(s.color))
                }
                for ((legend, under) in spills) {
                    val c = ThemeColors.contrast(legend, under)
                    assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, legend, under), c >= ThemeColors.MIN_CONTRAST)
                    lowest = minOf(lowest, c)
                }
            }
        }
        return lowest
    }

    /** [face] with every see-through color of [layers] laid over it in turn. */
    private fun over(face: Int, layers: List<Int>): Int =
        layers.fold(face) { f, c -> ThemeColors.mix(f, c or OPAQUE, (c ushr 24) / 255f) }

    private fun alpha(color: Int, a: Float): Int = ((a * 255).toInt() shl 24) or (color and 0x00FFFFFF)

    /** The palette a key of [role] is drawn in before its skin's own roles, as the keyboard picks it. */
    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette = when (role) {
        KeyRole.ENTER -> t.accent
        KeyRole.LETTER, KeyRole.DIGIT, KeyRole.SPACE, KeyRole.PUNCT -> t.letter
        else -> t.function
    }

    private companion object {
        /** How far out from a dome's light middle a legend reaches, as a share of its blend to the edge. */
        const val DOME_LEGEND = 0.5f
        /** How far down the face a legend's foot reaches: its middle plus a fifth of the face. */
        const val LEGEND_FOOT = 0.7f
        const val GREEN_INK = 0xFF042E1C.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val OPAQUE = 0xFF000000.toInt()
        const val W = 300
        const val H = 200
        const val DENSITY = 3f
        const val SHADES = 50
        /** How close the spill's middle is to the deck glow's, as shares of the deck. */
        const val NEAR = 0.05f
    }
}
