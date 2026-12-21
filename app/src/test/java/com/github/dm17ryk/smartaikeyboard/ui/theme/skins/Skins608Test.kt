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
 * The motorsport skins (#608): last in the gallery, a green Enter each, its button in the middle of the key
 * (where its icon is) and clear of the safety cover, and every legend at 4.5:1 or more on all its face shows,
 * at rest and pressed: a sculpted cap's top from its light top to its foot under its gloss, an Enter's button
 * from its lit middle to its edge, a glass dome's middle and half way out.
 */
class Skins608Test {

    @Test
    fun `the motorsport skins are together in the gallery, just after the retro skins`() {
        val at = Skins.ALL.indexOf(Skins608.ALL.first())
        assertEquals(Skins608.ALL, Skins.ALL.subList(at, at + Skins608.ALL.size))
        assertEquals(Skins610.ALL.last(), Skins.ALL[at - 1])
        for (skin in Skins608.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every motorsport Enter is green and glows green`() {
        for (skin in Skins608.ALL) {
            val enter = skin.effects.capsFor(KeyRole.ENTER)
            val button = enter.filterIsInstance<Bezel>().firstOrNull()?.dark ?: enter.filterIsInstance<Dome>().single().edge
            assertTrue(skin.id, green(button) > red(button) + GREENER && green(button) > blue(button) + GREENER)
            val glow = enter.filterIsInstance<CapEffect.Halo>().single()
            assertTrue(skin.id, glow.under && green(glow.color) > red(glow.color) + GREENER)
            // One of each kind of effect per key: the painter takes the first.
            for (role in KeyRole.entries) {
                val kinds = skin.effects.capsFor(role).map { it::class }
                assertEquals("${skin.id} $role", kinds.toSet().size, kinds.size)
            }
            // Only an Enter has a button or a cover.
            for (role in KeyRole.entries - KeyRole.ENTER) {
                assertTrue("${skin.id} $role", skin.effects.capsFor(role).none { it is Bezel || it is FlipCover })
            }
        }
    }

    @Test
    fun `every motorsport skin writes its letters in capitals, as the mockups`() {
        for (skin in Skins608.ALL) assertTrue(skin.id, skin.font.uppercase)
    }

    @Test
    fun `a bezel fits on the Enter and leaves room for the cover`() {
        for (skin in Skins608.ALL) for (b in skin.effects.capsFor(KeyRole.ENTER).filterIsInstance<Bezel>()) {
            assertTrue(skin.id, b.size in MIN_BEZEL..MAX_BEZEL)
            assertTrue(skin.id, b.button in MIN_BUTTON..1f)
        }
        val red = Skins608.RED_SUPERCAR.effects.capsFor(KeyRole.ENTER)
        assertTrue(red.any { it is FlipCover })
        // The lid runs from the top to just above the ring: it needs a good share of the key's height.
        assertTrue(0.5f - red.filterIsInstance<Bezel>().single().size >= MIN_LID)
        for (skin in Skins608.ALL - Skins608.RED_SUPERCAR) assertTrue(skin.id, skin.effects.caps.none { it is FlipCover })
    }

    @Test
    fun `every motorsport legend reads on every face it lies on`() {
        for (skin in Skins608.ALL) {
            val t = skin.theme
            for (role in KeyRole.entries) {
                val p = palette(t, role)
                for (face in faces(skin.effects.capsFor(role), p)) {
                    val c = ThemeColors.contrast(p.legend, face)
                    assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, p.legend, face), c >= ThemeColors.MIN_CONTRAST)
                }
            }
        }
    }

    @Test
    fun `the motorsport decks are the same every time and show their weave and grain`() {
        for (skin in Skins608.ALL) {
            val deck = skin.deck!!
            assertArrayEquals(skin.id, DeckTextures.render(deck, W, H, 1f), DeckTextures.render(deck, W, H, 1f))
        }
        // Blue carbon: its tows lit blue, the dips between them near black.
        val weave = DeckTextures.render(Skins608.BLUE_CARBON.deck!!, W, H, 1f)
        assertTrue(weave.any { blue(it) > 0x70 })
        assertTrue(weave.any { blue(it) < 0x30 })
        // Leather: creased darker than its grains.
        val leather = DeckTextures.render(Skins608.GRAND_TOURER.deck!!, W, H, 1f)
        assertTrue(leather.maxOf { red(it) } - leather.minOf { red(it) } > LEATHER_SPREAD)
    }

    @Test
    fun `the lattice and the seams run between the rows`() {
        val lattice = Skins608.BLUE_CARBON.deck!!.bed!!.rails!!
        assertTrue(lattice.posts && lattice.stitch == 0)
        val seams = Skins608.GRAND_TOURER.deck!!.bed!!.rails!!
        assertTrue(!seams.posts && seams.stitch ushr 24 == 0xFF)
    }

    /**
     * What a legend of [p] lies on under [caps], each also pressed: an Enter's button, a sculpted cap's top, a
     * glass dome, or the palette's face shaded toward its foot; the gloss over each.
     */
    private fun faces(caps: List<CapEffect>, p: KeyPalette): List<Int> {
        val bezel = caps.filterIsInstance<Bezel>().firstOrNull()
        val facet = caps.filterIsInstance<Facet>().firstOrNull()
        val dome = caps.filterIsInstance<Dome>().firstOrNull()
        val gloss = caps.filterIsInstance<CapEffect.Gloss>().firstOrNull()
        val looks = mutableListOf<Int>()
        val press: Int
        when {
            bezel != null -> {
                // The button's light middle, half way out and its edge, and its shine; a press darkens the cap under it.
                looks += listOf(bezel.light, ThemeColors.mix(bezel.light, bezel.dark, HALF), bezel.dark, ThemeColors.mix(bezel.light, WHITE, SHINE))
                return looks + looks.map { ThemeColors.mix(it, p.side, KeyLights.PRESS_DARKEN) }
            }
            facet != null -> {
                looks += listOf(facet.faceTop, ThemeColors.mix(facet.faceTop, facet.faceBottom, HALF), facet.faceBottom)
                press = facet.skirtBottom
            }
            dome != null -> {
                looks += listOf(dome.center, ThemeColors.mix(dome.center, dome.edge, HALF))
                press = p.side
            }
            else -> {
                looks += p.top
                caps.filterIsInstance<CapEffect.FaceShade>().firstOrNull()?.let { s -> looks += over(p.top, s.bottom) }
                press = p.side
            }
        }
        gloss?.let { g -> looks += ThemeColors.mix(looks.first(), WHITE, g.alpha) }
        return looks + looks.map { ThemeColors.mix(it, press, KeyLights.PRESS_DARKEN) }
    }

    /** [overlay] (ARGB) laid over the opaque [base]. */
    private fun over(base: Int, overlay: Int): Int = ThemeColors.mix(base, overlay or OPAQUE, (overlay ushr 24) / 255f)

    private fun red(c: Int) = c ushr 16 and 0xFF
    private fun green(c: Int) = c ushr 8 and 0xFF
    private fun blue(c: Int) = c and 0xFF

    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette =
        t.roles[role] ?: when (role) {
            KeyRole.ENTER -> t.accent
            KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI -> t.function
            else -> t.letter
        }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val OPAQUE = -0x1000000
        const val HALF = 0.5f
        /** The button's shine (MotorCaps): white at this share. */
        const val SHINE = 0.27f
        /** How much greener than red and blue a green is. */
        const val GREENER = 0x40
        /** A bezel's radius, in the key's height; its button's, in the bezel's; the room a cover's lid needs. */
        const val MIN_BEZEL = 0.25f
        const val MAX_BEZEL = 0.46f
        const val MIN_BUTTON = 0.55f
        const val MIN_LID = 0.18f
        const val LEATHER_SPREAD = 0x20
        const val W = 120
        const val H = 80
    }
}
