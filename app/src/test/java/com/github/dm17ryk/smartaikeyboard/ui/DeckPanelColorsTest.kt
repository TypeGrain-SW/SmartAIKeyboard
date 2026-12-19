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
        for (skin in Skins.ALL) {
            val style = KeyboardStyle().withSkin(skin)
            val c = DeckPanelColors(style.theme, style)
            assertEquals(skin.id, skin.deck != null, c.onDeck)
            val grounds = skin.deck?.let { DeckPanelColors.grounds(it) } ?: listOf(style.theme.deck)
            // On a deck a card is solid; on the plain deck color it is a faint tint over it.
            val cards = if (c.onDeck) listOf(c.card) else grounds.map { ThemeColors.mix(it, style.theme.stripText, DeckPanelColors.CARD_ALPHA / 255f) }
            assertTrue(skin.id, !c.onDeck || c.card ushr 24 == 0xFF)
            for (g in grounds) {
                assertReadable("${skin.id} text", c.text, g)
                assertReadable("${skin.id} hint", c.hint, g)
            }
            for (g in cards) {
                assertReadable("${skin.id} card text", c.cardText, g)
                assertReadable("${skin.id} card icon", c.cardIcon, g)
                assertReadable("${skin.id} pin", c.pinned, g)
            }
        }
    }

    @Test
    fun `a color that reads already stays as it is`() {
        val style = KeyboardStyle()
        val c = DeckPanelColors(style.theme, style)
        val deck = style.theme.deck
        if (ThemeColors.contrast(style.theme.stripText, deck) >= ThemeColors.MIN_CONTRAST) assertEquals(style.theme.stripText, c.text)
        assertFalse("no skin, no deck to show", c.onDeck)
    }

    @Test
    fun `a case keeps the panel on the plain deck color`() {
        val style = KeyboardStyle().withSkin(Skins.ALL.first { it.deck != null }).withCase(KeyboardCase.PLATE)
        assertFalse(DeckPanelColors(style.theme, style).onDeck)
    }

    @Test
    fun `the deck's grounds take in its textures, layers and frame fill`() {
        val look = DeckLook(0xFF101010.toInt(), 0xFF303030.toInt(), DeckTexture.NOISE, ink = 0xFFFFFFFF.toInt(), amount = 0.5f)
        val g = DeckPanelColors.grounds(look)
        assertTrue(0xFF101010.toInt() in g && 0xFF303030.toInt() in g)
        assertTrue("half white over the top", ThemeColors.mix(0xFF101010.toInt(), 0xFFFFFFFF.toInt(), 0.5f) in g)
        // A plain deck is only its colors.
        assertEquals(setOf(0xFF202020.toInt()), DeckPanelColors.grounds(DeckLook(0xFF202020.toInt())).toSet())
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
}
