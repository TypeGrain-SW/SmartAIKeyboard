package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle

/** A skin's legends: the [font] in [weight], slanted when [italic], in capitals when [uppercase]. */
data class SkinFont(
    val font: LegendFont,
    val weight: LegendWeight = font.defaultWeight,
    val italic: Boolean = false,
    val uppercase: Boolean = false,
)

/**
 * A whole look in one pick (#494): the [theme] (its colors, with a palette per [KeyRole] where the skin
 * wants one), the key [shape] and [outline], the [effects] on the keys, the [deck] behind them, the legend
 * [font] and the [letterStyle]. Choosing it sets all of them (see
 * [com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle.withSkin]); the user may change any one
 * afterwards. Stored by [id]: never change one.
 *
 * [corner] is the keys' corner as a share of their shorter side (null keeps the [shape]'s own); [sculpt]
 * gives each row its own cap (see [CapSculpt]) while the shape and its height are the skin's own.
 *
 * Adding a skin is data only: a [Skin] in a list in [Skins.ALL], a theme whose id starts with
 * [Skins.THEME_PREFIX], a name in the strings (en, ru, he), a screenshot test case and its sound pack in
 * [com.github.dm17ryk.smartaikeyboard.sound.SoundChoice.SKIN_PACKS] (see docs/skins.md).
 */
data class Skin(
    val id: String,
    @StringRes val name: Int,
    val theme: KeyboardTheme,
    val shape: KeyShape,
    val outline: KeyOutline = KeyOutline.ROUNDED,
    /**
     * A kind of key's own outline instead of [outline] (#612): a pill Enter among round keys. Part of the outline,
     * not of the [effects]: it stays when the decorations are off, and goes with the outline when the shape changes.
     */
    val outlines: Map<KeyRole, KeyOutline> = emptyMap(),
    val effects: KeyEffects = KeyEffects.NONE,
    val deck: DeckLook? = null,
    val font: SkinFont = SkinFont(LegendFont.SANS),
    val letterStyle: LetterStyle = LetterStyle.NORMAL,
    val corner: Float? = null,
    val sculpt: CapSculpt? = null,
    /** A line the gallery shows under the skin's name, and reads out after it (null for none). */
    @StringRes val descriptionRes: Int? = null,
)

/** Every skin, as the Skins gallery lists them. */
object Skins {
    /** Every skin's theme id starts with it: such a theme is not in the theme gallery and has no other side. */
    const val THEME_PREFIX = "skin_"

    val ALL: List<Skin> = Skins480.ALL + Skins479.ALL + Skins124.ALL + Skins112.ALL + Skins122.ALL + Skins478.ALL + Skins483.ALL +
        Skins482.ALL + Skins484.ALL + Skins535.ALL + Skins516.ALL + Skins522.ALL + Skins613.ALL + Skins612.ALL + Skins611.ALL + Skins610.ALL + Skins608.ALL +
        Skins607.ALL + Skins609.ALL

    /** The skin [id]; null when there is none (none chosen, or saved by a newer version). */
    fun byId(id: String?): Skin? = if (id.isNullOrEmpty()) null else ALL.firstOrNull { it.id == id }

    /** The theme [id] of a skin; null when no skin has it. */
    fun themeById(id: String?): KeyboardTheme? =
        if (id == null || !id.startsWith(THEME_PREFIX)) null else ALL.firstOrNull { it.theme.id == id }?.theme
}
