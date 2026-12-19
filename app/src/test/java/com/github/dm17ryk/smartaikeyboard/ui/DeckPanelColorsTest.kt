package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The emoji and clipboard panels on a skin's deck, readable there (#593). */
class DeckPanelColorsTest {

    @Test
    fun `every skin's panels read on its deck, its textures and its cards`() {
        val atTheLimit = mutableSetOf<String>()
        for (density in DENSITIES) for (skin in Skins.ALL) {
            val style = KeyboardStyle().withSkin(skin)
            val c = DeckPanelColors(style.theme, style, density)
            val at = "${skin.id} @$density"
            assertEquals(at, skin.deck != null, c.onDeck)
            val grounds = skin.deck?.let { DeckPanelColors.grounds(it, density) } ?: listOf(style.theme.deck)
            // On a deck a card is solid; on the plain deck color it is a faint tint over it.
            val cards = if (c.onDeck) listOf(c.card) else grounds.map { ThemeColors.mix(it, style.theme.stripText, DeckPanelColors.CARD_ALPHA / 255f) }
            assertTrue(at, !c.onDeck || c.card ushr 24 == 0xFF)
            for (color in listOf(c.text, c.hint)) {
                if (grounds.all { ThemeColors.contrast(color, it) >= ThemeColors.MIN_CONTRAST }) continue
                // No color reads at 4.5:1 on all of this deck: then it is the one that reads best.
                assertTrue("$at %08X reads %.2f:1".format(color, worst(color, grounds)), color in BEST && worst(color, grounds) >= worst(BEST.first { it != color }, grounds))
                atTheLimit += skin.id
            }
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
        // Blueprint's circuit traces, light lines over a dark blue, leave white on them at 4.36:1 to 4.50:1.
        assertEquals(setOf("blueprint"), atTheLimit)
    }

    private fun worst(color: Int, grounds: List<Int>) = grounds.minOf { ThemeColors.contrast(color, it) }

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

        /** The colors that read best on any ground. */
        val BEST = listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt())
    }
}
