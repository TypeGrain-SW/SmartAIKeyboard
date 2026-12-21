package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The retro skins (#610): together in the gallery, a glass Enter each, the keyhole and the bow clear of the
 * Enter's arrow, and every legend at 4.5:1 or more on all its face shows, at rest and pressed: the palette,
 * the shade toward its foot, the gloss over its top and a glass dome's light middle and half way out.
 */
class Skins610Test {

    @Test
    fun `the retro skins are together in the gallery before the motorsport ones`() {
        val group = Skins610.ALL + Skins608.ALL
        val at = Skins.ALL.indexOf(Skins610.ALL.first())
        assertEquals(group, Skins.ALL.subList(at, at + group.size))
        for (skin in Skins610.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every retro Enter is glass and no other key is`() {
        for (skin in Skins610.ALL) {
            assertEquals(skin.id, 1, skin.effects.capsFor(KeyRole.ENTER).filterIsInstance<Dome>().size)
            for (role in KeyRole.entries - KeyRole.ENTER) {
                assertTrue("${skin.id} $role", skin.effects.capsFor(role).filterIsInstance<Dome>().isEmpty())
            }
            // One of each kind of effect per key: the painter takes the first. Inner lines are the one
            // exception: it draws them all (a dark ring and a light frame line inside it).
            for (role in KeyRole.entries) {
                val kinds = skin.effects.capsFor(role).map { it::class }.filter { it != CapEffect.InnerLine::class }
                assertEquals("${skin.id} $role", kinds.toSet().size, kinds.size)
            }
        }
    }

    @Test
    fun `the glow, velvet and satin Enters have a light frame line inside their dark ring`() {
        val framed = listOf(Skins610.GLOW_RED, Skins610.GLOW_YELLOW, Skins610.GLOW_ORANGE, Skins610.VELVET, Skins610.SATIN)
        for (skin in Skins610.ALL) {
            val lines = skin.effects.capsFor(KeyRole.ENTER).filterIsInstance<CapEffect.InnerLine>()
            if (skin !in framed) {
                assertTrue(skin.id, lines.size <= 1)
                continue
            }
            assertEquals(skin.id, 2, lines.size)
            val (ring, frame) = lines
            // The frame lies further in than the ring, thinner, and lighter: a light line on the glass.
            assertTrue(skin.id, frame.insetDp > ring.insetDp + ring.widthDp)
            assertTrue(skin.id, frame.widthDp < ring.widthDp)
            assertTrue(skin.id, ThemeColors.luminance(frame.color or OPAQUE) > ThemeColors.luminance(ring.color or OPAQUE))
        }
    }

    @Test
    fun `every retro skin writes its letters in capitals, as the mockups`() {
        for (skin in Skins610.ALL) assertTrue(skin.id, skin.font.uppercase)
    }

    @Test
    fun `the keyhole and the bow keep clear of the Enter's arrow`() {
        val hole = Skins610.VELVET.effects.capsFor(KeyRole.ENTER).filterIsInstance<Keyhole>().single()
        // The plate's right edge: its middle plus half its width (its height times the aspect, on a key twice as wide as tall).
        assertTrue(hole.x + hole.height * PLATE_ASPECT / 2f / ENTER_ASPECT < ARROW_LEFT)
        val bow = Skins610.SATIN.effects.capsFor(KeyRole.ENTER).filterIsInstance<Bow>().single()
        assertTrue(bow.y < BOW_HIGHEST)
        for (skin in Skins610.ALL - Skins610.VELVET) assertTrue(skin.id, skin.effects.caps.none { it is Keyhole })
        for (skin in Skins610.ALL - Skins610.SATIN) assertTrue(skin.id, skin.effects.caps.none { it is Bow })
    }

    @Test
    fun `every retro legend reads on every face it lies on`() {
        for (skin in Skins610.ALL) {
            val t = skin.theme
            for (role in KeyRole.entries) {
                val p = palette(t, role)
                val caps = skin.effects.capsFor(role)
                val looks = mutableListOf(p.top)
                caps.filterIsInstance<CapEffect.FaceShade>().firstOrNull()?.let { s -> looks += over(p.top, s.bottom) }
                caps.filterIsInstance<Dome>().firstOrNull()?.let { d ->
                    looks.clear()
                    looks += d.center
                    looks += ThemeColors.mix(d.center, d.edge, DOME_LEGEND)
                }
                caps.filterIsInstance<CapEffect.Gloss>().firstOrNull()?.let { g -> looks += ThemeColors.mix(looks.first(), WHITE, g.alpha) }
                for (face in looks.flatMap { listOf(it, ThemeColors.mix(it, p.side, KeyLights.PRESS_DARKEN)) }) {
                    val c = ThemeColors.contrast(p.legend, face)
                    assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, p.legend, face), c >= ThemeColors.MIN_CONTRAST)
                }
            }
        }
    }

    @Test
    fun `the retro decks are the same every time and show their print`() {
        for (skin in Skins610.ALL) {
            val deck = skin.deck!!
            assertArrayEquals(skin.id, DeckTextures.render(deck, W, H, 1f), DeckTextures.render(deck, W, H, 1f))
        }
        // The comic print: red dots on cream, both there.
        val print = DeckTextures.render(Skins610.POP_ART.deck!!, W, H, 1f)
        assertTrue(print.any { red(it) > 0xC0 && green(it) < 0x60 })
        assertTrue(print.any { red(it) > 0xE0 && green(it) > 0xD0 })
    }

    /** [overlay] (ARGB) laid over the opaque [base]. */
    private fun over(base: Int, overlay: Int): Int = ThemeColors.mix(base, overlay or OPAQUE, (overlay ushr 24) / 255f)

    private fun red(c: Int) = c ushr 16 and 0xFF
    private fun green(c: Int) = c ushr 8 and 0xFF

    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette =
        t.roles[role] ?: when (role) {
            KeyRole.ENTER -> t.accent
            KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI -> t.function
            else -> t.letter
        }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val OPAQUE = -0x1000000
        /** How far out from a dome's light middle a legend reaches, as a share of its blend to the edge. */
        const val DOME_LEGEND = 0.5f
        /** An escutcheon's width to its height (RetroCaps), and the Enter's at its narrowest. */
        const val PLATE_ASPECT = 0.65f
        const val ENTER_ASPECT = 1.4f
        /** Where the Enter's arrow starts, as a share of the key's width, and how low a bow's knot may sit. */
        const val ARROW_LEFT = 0.33f
        const val BOW_HIGHEST = 0.2f
        const val W = 120
        const val H = 80
    }
}
