package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTextures
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.LegendGlow

/**
 * The look of a panel shown in place of the keys (the emoji and clipboard panels, #593): on the skin's deck,
 * as the letters page has it, and in colors that read on it. [theme]'s hint is made for the key tops, so on a
 * deck it can all but vanish; each color here is the theme's own when it reads on what it lies on, else the
 * nearest one that does ([ThemeColors.readableOn]). [density] (px per dp) is the screen's: a texture's lines are
 * a pixel or two wide whatever the density, so they cover less of a sharper screen's deck.
 */
class DeckPanelColors(theme: KeyboardTheme, keys: KeyboardStyle, density: Float) {

    /**
     * The keys' area draws the skin's deck (textures, frame and all) under the panel, which then leaves its own
     * background clear; with a case or a picture behind the keys the panel keeps the plain deck color.
     */
    val onDeck: Boolean = keys.deck != null && keys.case == KeyboardCase.NONE && keys.backdrop == Backdrop.NONE

    private val grounds: List<Int> = keys.deck?.takeIf { onDeck }?.let { grounds(it, density) } ?: listOf(theme.deck)

    /**
     * A clipboard card: the strip's text color, faint, over the deck. On a textured deck the card is solid in
     * the deck's middle color with that tint, as on a plain deck, so no texture runs through the copied text.
     */
    val card: Int = keys.deck?.takeIf { onDeck }?.let { ThemeColors.mix(it.middle, theme.stripText, CARD_ALPHA / 255f) }
        ?: ((theme.stripText and 0x00FFFFFF) or (CARD_ALPHA shl 24))
    private val cards = if (onDeck) listOf(card) else grounds.map { ThemeColors.mix(it, theme.stripText, CARD_ALPHA / 255f) }

    /**
     * A glow round the text and icons on the deck, where no color alone reads on all of it (blueprint's light
     * circuit traces over its dark blue): the skin's own legend glow when the text reads on its color, as the
     * keys' legends have it, else the deck's darkest color. Null where the text reads without one.
     */
    val glow: LegendGlow? = theme.stripText.let { plain ->
        if (readsOn(ThemeColors.readableOn(grounds, plain), grounds)) return@let null
        keys.effects.legendGlow?.takeIf { ThemeColors.contrast(plain, it.color or OPAQUE) >= ThemeColors.MIN_CONTRAST }
            ?: LegendGlow(grounds.first(), GLOW_RADIUS_DP)
    }

    /** The deck's grounds right beside a letter's stroke: under the [glow]'s edge where there is one. */
    private val textGrounds = glow?.let { g -> grounds.map { underGlow(it, g) } } ?: grounds

    /** Text and icons on the deck: the emoji bar, Clear, text-style symbols. */
    val text: Int = ThemeColors.readableOn(textGrounds, theme.stripText)

    /** The softer notes on the deck: the clipboard's footer line, the empty panels' line. */
    val hint: Int = ThemeColors.readableOn(textGrounds, theme.hint, toward = text)

    /** A card's copied text. */
    val cardText: Int = ThemeColors.readableOn(cards, theme.stripText)

    /** A card's Pin (not pinned) and Delete icons. */
    val cardIcon: Int = ThemeColors.readableOn(cards, theme.hint, toward = cardText)

    /** The Pin icon of a pinned card: the accent, as near as it reads on the card. */
    val pinned: Int = ThemeColors.readableOn(cards, theme.accent.top, toward = cardText)

    /**
     * A pinned card's edge: the accent, as the skin has it, where it shows on the card at 3:1 (WCAG's bar for a
     * shape, not text); else [pinned], so a dark skin's accent does not leave the edge unseen.
     */
    val pinnedEdge: Int = theme.accent.top.takeIf { a -> cards.all { ThemeColors.contrast(a, it) >= EDGE_CONTRAST } } ?: pinned

    companion object {
        /** How strongly a card shows over the deck (of 255). */
        const val CARD_ALPHA = 0x1A

        /** The contrast a shape's edge needs to show (WCAG 1.4.11, non-text). */
        const val EDGE_CONTRAST = 3.0

        /** How far a [glow] reaches round a letter when the skin has none of its own: as blueprint's keys. */
        private const val GLOW_RADIUS_DP = 1.6f

        /**
         * How much of a [glow]'s color the colors here count on right beside a stroke. [PanelText]'s solid band
         * puts all of it there; a third leaves room where the band thins, at a stroke's corners and ends, and
         * on the icons' softer glow ([GlowDrawable]).
         */
        const val GLOW_SHARE = 0.3f

        /** [ground] as it shows right beside a stroke with [glow] round it. */
        fun underGlow(ground: Int, glow: LegendGlow): Int =
            ThemeColors.mix(ground, glow.color or OPAQUE, GLOW_SHARE * (glow.color ushr 24) / 255f)

        private fun readsOn(color: Int, grounds: List<Int>) = grounds.all { ThemeColors.contrast(color, it) >= ThemeColors.MIN_CONTRAST }

        /**
         * The deck rendered to find its colors, in pixels: a panel's shape, its gradient and glow whole, its
         * textures at the screen's [density] (they repeat, so a part of the panel shows them all).
         */
        private const val SAMPLE_W = 360
        private const val SAMPLE_H = 220

        /**
         * The share of the deck's pixels, at its darkest and at its lightest, left out: a texture's sparse stars
         * and thin lines, which cross a line of text as they cross the keys' legends.
         */
        private const val SPARSE = 0.1f

        /**
         * The colors [look] paints at [density], rendered: its darkest, middle and lightest, leaving out the
         * [SPARSE] share of pixels at each end (a starry deck's few bright dots, a grid's hairlines). A color
         * readable on all three reads on 80% of the deck and more, textures, glow and frame fill included; on
         * a broad texture ([com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture.broad]) up to its
         * lightest crest.
         * Rendering and sorting the sample is slow for the main thread, and both panels ask again on every
         * restyle, so each [look] and [density] is worked out once and kept ([GROUNDS_KEPT] of them).
         */
        fun grounds(look: DeckLook, density: Float): List<Int> {
            val key = look to density
            synchronized(groundsCache) { groundsCache[key] }?.let { return it }
            val result = sampleGrounds(look, density)
            synchronized(groundsCache) { groundsCache[key] = result }
            return result
        }

        /** How many decks' [grounds] are kept: a skin or two, at a density or two. */
        private const val GROUNDS_KEPT = 8

        /** The last [GROUNDS_KEPT] decks' [grounds], least recently used first. */
        private val groundsCache = object : LinkedHashMap<Pair<DeckLook, Float>, List<Int>>(GROUNDS_KEPT, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<DeckLook, Float>, List<Int>>) = size > GROUNDS_KEPT
        }

        private fun sampleGrounds(look: DeckLook, density: Float): List<Int> {
            val fill = look.frame?.fill?.takeIf { it ushr 24 != 0 }
            // A broad texture (silk's folds, #613) is wider than the sample at the screen's density: drawn
            // coarser, the sample spans a whole panel, and its lightest crest, wide enough to hold a line of
            // text, counts too. It has no fine lines that a coarser sample would thicken.
            val broad = look.texture.broad || look.layers.any { it.texture.broad }
            val px = DeckTextures.render(look, SAMPLE_W, SAMPLE_H, if (broad) SAMPLE_W / PANEL_DP else density)
                .map { p -> fill?.let { ThemeColors.mix(p, it, (it ushr 24) / 255f) } ?: (p or OPAQUE) }
                .map { it to ThemeColors.luminance(it) }
                .sortedBy { it.second }
            fun at(share: Float) = px[((px.size - 1) * share).toInt()].first
            return listOf(at(SPARSE), at(0.5f), at(if (broad) 1f else 1f - SPARSE)).distinct()
        }

        /** A phone's panel width in dp, which a broad texture's sample spans. */
        private const val PANEL_DP = 400f

        private const val OPAQUE = 0xFF000000.toInt()
    }
}
