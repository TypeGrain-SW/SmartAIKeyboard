package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture

/**
 * The look of a panel shown in place of the keys (the emoji and clipboard panels, #593): on the skin's deck,
 * as the letters page has it, and in colors that read on it. [theme]'s hint is made for the key tops, so on a
 * deck it can all but vanish; each color here is the theme's own when it reads on what it lies on, else the
 * nearest one that does ([ThemeColors.readableOn]).
 */
class DeckPanelColors(theme: KeyboardTheme, keys: KeyboardStyle) {

    /**
     * The keys' area draws the skin's deck (textures, frame and all) under the panel, which then leaves its own
     * background clear; with a case or a picture behind the keys the panel keeps the plain deck color.
     */
    val onDeck: Boolean = keys.deck != null && keys.case == KeyboardCase.NONE && keys.backdrop == Backdrop.NONE

    private val grounds: List<Int> = keys.deck?.takeIf { onDeck }?.let { grounds(it) } ?: listOf(theme.deck)

    /**
     * A clipboard card: the strip's text color, faint, over the deck. On a textured deck the card is solid in
     * the deck's middle color with that tint, as on a plain deck, so no texture runs through the copied text.
     */
    val card: Int = keys.deck?.takeIf { onDeck }?.let { ThemeColors.mix(it.middle, theme.stripText, CARD_ALPHA / 255f) }
        ?: ((theme.stripText and 0x00FFFFFF) or (CARD_ALPHA shl 24))
    private val cards = if (onDeck) listOf(card) else grounds.map { ThemeColors.mix(it, theme.stripText, CARD_ALPHA / 255f) }

    /** Text and icons on the deck: the emoji bar, Clear, text-style symbols. */
    val text: Int = ThemeColors.readableOn(grounds, theme.stripText)

    /** The softer notes on the deck: the clipboard's footer line, the empty panels' line. */
    val hint: Int = ThemeColors.readableOn(grounds, theme.hint, toward = text)

    /** A card's copied text. */
    val cardText: Int = ThemeColors.readableOn(cards, theme.stripText)

    /** A card's Pin (not pinned) and Delete icons. */
    val cardIcon: Int = ThemeColors.readableOn(cards, theme.hint, toward = cardText)

    /** The Pin icon of a pinned card: the accent, as near as it reads on the card. */
    val pinned: Int = ThemeColors.readableOn(cards, theme.accent.top, toward = cardText)

    companion object {
        /** How strongly a card shows over the deck (of 255). */
        const val CARD_ALPHA = 0x1A

        /**
         * The colors [look] paints: its ends, middle and glow, each also under its textures' ink at their full
         * strength and under its frame's fill. A color readable on all of them reads anywhere on the deck.
         */
        fun grounds(look: DeckLook): List<Int> {
            val bases = buildList {
                add(look.top); add(look.bottom); add(look.middle)
                look.glow?.let { add(over(look.middle, it.color, 1f)) }
            }
            val inks = buildList {
                if (look.texture != DeckTexture.SOLID && look.texture != DeckTexture.GRADIENT) add(look.ink to look.amount)
                look.layers.forEach { add(it.ink to it.amount) }
                look.frame?.takeIf { it.fill ushr 24 != 0 }?.let { add(it.fill to 1f) }
            }
            return (bases + bases.flatMap { b -> inks.map { (ink, share) -> over(b, ink, share) } }).distinct()
        }

        /** [ink] blended over [base] by [share] of its alpha, as the deck paints it. */
        private fun over(base: Int, ink: Int, share: Float): Int =
            ThemeColors.mix(base, ink, (ink ushr 24) / 255f * share.coerceIn(0f, 1f))
    }
}
