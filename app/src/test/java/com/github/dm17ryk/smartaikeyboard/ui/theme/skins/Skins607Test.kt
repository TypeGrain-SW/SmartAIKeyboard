package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cockpit skins (#607): after the gems in the gallery, and every legend reads at 4.5:1 on what its face
 * really shows, at rest and pressed: the palette, the Enter's glass dome (its light middle and half way out),
 * and over them every see-through layer a skin lays on the face, all its lightening ones at once (a gloss, a
 * shade's light top, brushed metal's light streaks, a compass rose's light points) and all its darkening ones
 * at once (a shade's deep foot, the dark streaks, the rose's dark points and ring).
 */
class Skins607Test {

    @Test
    fun `the cockpit skins are together in the gallery, after the gems`() {
        val at = Skins.ALL.indexOf(Skins607.ALL.first())
        assertEquals(Skins607.ALL, Skins.ALL.subList(at, at + Skins607.ALL.size))
        assertTrue(at > Skins.ALL.indexOf(Skins611.ALL.last()))
        for (skin in Skins607.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every cockpit legend reads on every face it lies on`() {
        for (skin in Skins607.ALL) {
            val lowest = lowestContrast(skin)
            println("#607 ${skin.id}: lowest legend contrast %.2f".format(lowest))
            assertTrue("${skin.id}: %.2f < 4.5".format(lowest), lowest >= ThemeColors.MIN_CONTRAST)
        }
    }

    @Test
    fun `every cockpit skin has the glowing green Enter`() {
        for (skin in Skins607.ALL) {
            val enter = skin.effects.capsFor(KeyRole.ENTER)
            assertEquals(skin.id, GREEN_INK, skin.theme.accent.legend)
            assertTrue(skin.id, enter.any { it is CapEffect.Halo && it.under })
            assertTrue(skin.id, enter.any { it is Dome })
            // Nothing of the other keys' faces on the glass.
            assertTrue(skin.id, enter.none { it is BrushedFace })
        }
    }

    @Test
    fun `the wood skins' Enters glow strong and wide enough to show past their rims, as the mockups`() {
        val navy = Skins607.NAVY_GOLD.effects.capsFor(KeyRole.ENTER).filterIsInstance<CapEffect.Halo>().first { it.under }
        for (skin in listOf(Skins607.BURL_WOOD, Skins607.YACHT_TEAK)) {
            val halo = skin.effects.capsFor(KeyRole.ENTER).filterIsInstance<CapEffect.Halo>().first { it.under }
            assertTrue(skin.id, (halo.color ushr 24) > (navy.color ushr 24))
            assertTrue(skin.id, halo.spreadDp > navy.spreadDp)
        }
    }

    @Test
    fun `the gunmetal Enter's frame line sits in the glass, well inside its bezel`() {
        val enter = Skins607.GUNMETAL_COCKPIT.effects.capsFor(KeyRole.ENTER)
        val rim = enter.filterIsInstance<CapEffect.Rim>().first()
        val line = enter.filterIsInstance<CapEffect.InnerLine>().first()
        assertTrue("${line.insetDp}", line.insetDp > rim.widthDp + MIN_GLASS_DP)
    }

    @Test
    fun `status lights sit on the function keys and screws on the space bar`() {
        val functions = setOf(KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI)
        for (skin in listOf(Skins607.GUNMETAL_COCKPIT, Skins607.SPACE_STATION)) {
            for (d in skin.effects.decor.filterIsInstance<KeyDecor.Marks>()) {
                if (MarkKind.PLUS in d.kinds || d.place == MarkPlace.FOUR_CORNERS) {
                    assertEquals(skin.id, setOf(KeyRole.SPACE), d.roles)
                } else {
                    assertTrue(skin.id, functions.containsAll(d.roles))
                }
            }
        }
    }

    @Test
    fun `a brushed tile never goes past its streaks' own strength`() {
        val light = 0x46FFFFFF
        val dark = 0x26000000
        val px = BrushedTiles.pixels(light, dark, 1.5f)
        var lightest = 0
        var darkest = 0
        for (p in px) {
            val a = p ushr 24
            if (p and 0x00FFFFFF == light and 0x00FFFFFF) lightest = maxOf(lightest, a) else darkest = maxOf(darkest, a)
        }
        assertTrue("light $lightest", lightest <= light ushr 24 && lightest > (light ushr 24) / 2)
        assertTrue("dark $darkest", darkest <= dark ushr 24 && darkest > (dark ushr 24) / 2)
    }

    @Test
    fun `the burl and teak decks are their own and the same every time`() {
        for (skin in listOf(Skins607.BURL_WOOD, Skins607.YACHT_TEAK)) {
            val deck = skin.deck!!
            val a = DeckTextures.render(deck, W, H, DENSITY)
            assertTrue(skin.id, a.contentEquals(DeckTextures.render(deck, W, H, DENSITY)))
            // A figure, not a blend: many shades of wood.
            assertTrue(skin.id, a.toSet().size > SHADES)
        }
        // The teak's caulking is its ink, between every two planks.
        val teak = Skins607.YACHT_TEAK.deck!!.copy(layers = emptyList())
        val px = DeckTextures.render(teak, W, H, DENSITY)
        // Just past the first plank's right edge: the caulking on the second's left.
        val seam = (teak.scaleDp * DENSITY).toInt() + 1
        assertEquals(teak.ink or OPAQUE, px[H / 2 * W + seam] or OPAQUE)
    }

    /** The lowest contrast of any legend of [skin] on any face it lies on, at rest or pressed. */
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
            caps.filterIsInstance<BrushedFace>().firstOrNull()?.let { lighten += it.light; darken += it.dark }
            caps.filterIsInstance<CompassRose>().firstOrNull()?.let { lighten += it.light; darken += it.dark; darken += it.ring }
            val faces = bases.flatMap { listOf(it, over(it, lighten), over(it, darken)) }
            for (face in faces.flatMap { listOf(it, ThemeColors.mix(it, p.side, KeyLights.PRESS_DARKEN)) }) {
                val c = ThemeColors.contrast(p.legend, face)
                assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, p.legend, face), c >= ThemeColors.MIN_CONTRAST)
                lowest = minOf(lowest, c)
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
        const val GREEN_INK = 0xFF042E1C.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val OPAQUE = 0xFF000000.toInt()
        const val W = 300
        const val H = 200
        const val DENSITY = 3f
        const val SHADES = 50
        /** How much glass the gunmetal Enter shows between its bezel and its frame line, at least. */
        const val MIN_GLASS_DP = 1.5f
    }
}
