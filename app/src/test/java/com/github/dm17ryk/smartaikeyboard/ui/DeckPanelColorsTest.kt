package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTextures
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The emoji and clipboard panels on a skin's deck, readable there (#593). */
class DeckPanelColorsTest {

    @Test
    fun `every skin's panels read on its deck, its textures and its cards`() {
        for (density in DENSITIES) for (skin in Skins.ALL) {
            val style = KeyboardStyle().withSkin(skin)
            val c = DeckPanelColors(style.theme, style, density)
            val at = "${skin.id} @$density"
            assertEquals(at, skin.deck != null, c.onDeck)
            val grounds = skin.deck?.let { DeckPanelColors.grounds(it, density) } ?: listOf(style.theme.deck)
            // On a deck a card is solid; on the plain deck color it is a faint tint over it.
            val cards = if (c.onDeck) listOf(c.card) else grounds.map { ThemeColors.mix(it, style.theme.stripText, DeckPanelColors.CARD_ALPHA / 255f) }
            assertTrue(at, !c.onDeck || c.card ushr 24 == 0xFF)
            // With a glow, the ground beside a stroke is the deck under the glow's edge.
            val textGrounds = c.glow?.let { g -> grounds.map { DeckPanelColors.underGlow(it, g) } } ?: grounds
            for (g in textGrounds) {
                assertReadable("$at text", c.text, g)
                assertReadable("$at hint", c.hint, g)
            }
            // A glow only where no color alone reads on the whole deck.
            val alone = ThemeColors.readableOn(grounds, style.theme.stripText)
            assertEquals(at, grounds.any { ThemeColors.contrast(alone, it) < ThemeColors.MIN_CONTRAST }, c.glow != null)
            for (g in cards) {
                assertReadable("$at card text", c.cardText, g)
                assertReadable("$at card icon", c.cardIcon, g)
                assertReadable("$at pin", c.pinned, g)
                assertTrue("$at pinned edge", ThemeColors.contrast(c.pinnedEdge, g) >= DeckPanelColors.EDGE_CONTRAST)
            }
            // The skin's accent stays on the pinned card's edge wherever it shows there.
            if (cards.all { ThemeColors.contrast(style.theme.accent.top, it) >= DeckPanelColors.EDGE_CONTRAST }) {
                assertEquals(at, style.theme.accent.top, c.pinnedEdge)
            }
        }
    }

    @Test
    fun `on silk the panels' text and softer notes read on its brightest crest`() {
        // #613's pearl and caramel: a crest is wide enough to hold the clipboard's whole footer line, so no
        // share of the lightest pixels may be left out there.
        val silky = Skins.ALL.filter { s -> s.deck?.let { d -> d.texture.broad || d.layers.any { it.texture.broad } } == true }
        assertTrue("pearl and caramel's silk is broad", silky.any { it.id == "pearl_caramel" })
        for (skin in silky) for (density in DENSITIES) for ((wDp, hDp) in PANELS) {
            val style = KeyboardStyle().withSkin(skin)
            val c = DeckPanelColors(style.theme, style, density)
            val px = DeckTextures.render(skin.deck!!, (wDp * density).toInt(), (hDp * density).toInt(), density)
            val lightest = px.maxBy { ThemeColors.luminance(it or OPAQUE) } or OPAQUE
            val at = "${skin.id} @$density ${wDp}x$hDp dp"
            assertReadable("$at text on the lightest crest", c.text, lightest)
            assertReadable("$at hint on the lightest crest", c.hint, lightest)
        }
    }

    @Test
    fun `blueprint's panels take its keys' dark blue glow over the circuit traces`() {
        val style = KeyboardStyle().withSkin(Skins.ALL.first { it.id == "blueprint" })
        val c = DeckPanelColors(style.theme, style, 3f)
        assertEquals(style.effects.legendGlow, c.glow)
        assertEquals("the theme's own text color, not pushed to white", style.theme.stripText, c.text)
    }

    @Test
    fun `a color that reads already stays as it is`() {
        val style = KeyboardStyle()
        val c = DeckPanelColors(style.theme, style, 3f)
        val deck = style.theme.deck
        if (ThemeColors.contrast(style.theme.stripText, deck) >= ThemeColors.MIN_CONTRAST) assertEquals(style.theme.stripText, c.text)
        assertFalse("no skin, no deck to show", c.onDeck)
    }

    @Test
    fun `a case keeps the panel on the plain deck color`() {
        val style = KeyboardStyle().withSkin(Skins.ALL.first { it.deck != null }).withCase(KeyboardCase.PLATE)
        assertFalse(DeckPanelColors(style.theme, style, 3f).onDeck)
    }

    @Test
    fun `the deck's grounds are its darkest, middle and lightest colors, textures included`() {
        val look = DeckLook(0xFF101010.toInt(), 0xFF303030.toInt(), DeckTexture.NOISE, ink = 0xFFFFFFFF.toInt(), amount = 0.5f)
        val g = DeckPanelColors.grounds(look, 3f).map { ThemeColors.luminance(it) }
        assertEquals("from dark to light", g.sorted(), g)
        assertTrue("the white noise lightens the deck past its lighter end", g.last() > ThemeColors.luminance(0xFF303030.toInt()))
        // A plain deck is only its color.
        assertEquals(listOf(0xFF202020.toInt()), DeckPanelColors.grounds(DeckLook(0xFF202020.toInt()), 3f))
    }

    @Test
    fun `a deck's grounds are worked out once per look and density`() {
        val look = DeckLook(0xFF101010.toInt(), 0xFF303030.toInt(), DeckTexture.GRID, ink = 0xFFFFFFFF.toInt(), seed = 593)
        val first = DeckPanelColors.grounds(look, 2.5f)
        assertSame("an equal look at the same density reuses the result", first, DeckPanelColors.grounds(look.copy(), 2.5f))
        assertNotSame("another density is sampled anew", first, DeckPanelColors.grounds(look, 4f))
    }

    @Test
    fun `readableOn keeps the preferred color, else moves it only as far as it must`() {
        val black = 0xFF000000.toInt()
        val grey = 0xFF808080.toInt()
        assertEquals(grey, ThemeColors.readableOn(listOf(black), grey))
        val moved = ThemeColors.readableOn(listOf(black, 0xFF404040.toInt()), 0xFF505050.toInt(), toward = 0xFFFFFFFF.toInt())
        assertTrue(ThemeColors.contrast(moved, 0xFF404040.toInt()) >= ThemeColors.MIN_CONTRAST)
        assertTrue("not pushed all the way to white", moved != 0xFFFFFFFF.toInt())
    }

    private fun assertReadable(what: String, fg: Int, bg: Int) {
        val r = ThemeColors.contrast(fg, bg)
        assertTrue("$what %.2f:1 on %08X".format(r, bg), r >= ThemeColors.MIN_CONTRAST)
    }

    private companion object {
        /** Phone screens from xhdpi to between xxhdpi and xxxhdpi (the goldens are xxhdpi). */
        val DENSITIES = listOf(2f, 2.625f, 3f, 3.5f)
        /** The keys' area a panel covers, in dp: a small and a large phone, and a phone held sideways. */
        val PANELS = listOf(360 to 240, 420 to 290, 760 to 200)
        const val OPAQUE = 0xFF000000.toInt()
    }
}
