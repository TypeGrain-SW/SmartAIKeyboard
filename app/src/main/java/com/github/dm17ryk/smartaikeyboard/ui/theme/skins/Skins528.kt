package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont

/** The two animal skins (#528). Plain palettes also work with decorations switched off. */
internal object Skins528 {
    const val BADGE_INK = 0xFF603E4C.toInt()
    // White on the original #E8688A is only 3.0:1. Keep it for the toes and deepen the pad to 4.82:1.
    const val PAD = 0xFFCC396A.toInt()
    const val PIG_INK = 0xFFA23B5C.toInt()
    private val font = SkinFont(LegendFont.NUNITO, uppercase = true)

    private fun face(top: Int) = KeyPalette(top, 0xFFE6C8CE.toInt(), BADGE_INK)

    /**
     * The mockups' caps: a face darkening towards its bottom by [shade], or by [backShade] on the keys that
     * wear a backside when it is given (Piggy's mint keys darken to a deeper mint, not to pink).
     */
    private fun effects(art: AnimalArt, edge: Int, shade: Int, shadow: Int, backShade: Int? = null) = KeyEffects(
        animals = art,
        caps = listOfNotNull(
            CapEffect.FaceShade(top = 0, bottom = shade, roles = if (backShade == null) KeyRole.ALL else KeyRole.LETTERS),
            backShade?.let { CapEffect.FaceShade(top = 0, bottom = it, roles = KeyRole.ALL - KeyRole.LETTERS) },
            CapEffect.Rim(edge, edge, edge, widthDp = 0.5f),
            CapEffect.Halo(shadow, spreadDp = 2.2f, under = true),
        ),
    )

    val PAWS = Skin(
        id = "cute_paws", name = R.string.skin_cute_paws, description = R.string.skin_cute_paws_description,
        theme = KeyboardTheme(
            id = "skin_cute_paws", name = "Paws and backsides", dark = false, collection = "Skins",
            deck = 0xFFFDF4EE.toInt(), letter = face(-1), function = face(0xFFE2DEF8.toInt()),
            accent = face(0xFFFCF2CC.toInt()),
            roles = mapOf(
                KeyRole.SHIFT to face(0xFFD6F0E4.toInt()), KeyRole.DELETE to face(0xFFFCE4D2.toInt()),
                KeyRole.EMOJI to face(0xFFD6EAF8.toInt()),
            ),
            hint = BADGE_INK, stripText = 0xFF865068.toInt(), stripDivider = 0xFFECC8D2.toInt(),
            popup = -1, popupText = BADGE_INK,
        ),
        shape = KeyShape.FLAT, corner = 0.18f, font = font,
        effects = effects(AnimalArt.PAWS, 0xFFECCCD4.toInt(), 0x40E6C8CE, 0x44AA6E78),
        deck = DeckLook(0xFFF0E7E1.toInt(), glow = DeckGlow(0x40FFFFFF, radius = 0.9f), pawPattern = true),
    )

    private val mint = KeyPalette(0xFFDEF4EC.toInt(), 0xFFCCE8DE.toInt(), BADGE_INK)

    val PIGGY = Skin(
        id = "piggy", name = R.string.skin_piggy, description = R.string.skin_piggy_description,
        defaultSound = SoundProfile.PIGGY,
        theme = KeyboardTheme(
            id = "skin_piggy", name = "Piggy", dark = false, collection = "Skins",
            deck = 0xFFFAD2DC.toInt(), letter = KeyPalette(0xFFFFF4F6.toInt(), 0xFFFCDEE6.toInt(), PIG_INK),
            function = mint, accent = mint, hint = PIG_INK,
            stripText = PIG_INK, stripDivider = 0xFFECAABC.toInt(), popup = 0xFFFFF4F6.toInt(), popupText = PIG_INK,
        ),
        shape = KeyShape.FLAT, corner = 0.2f, font = font,
        // #FFF4F6 -> #FCDEE6 on the pink caps and #DEF4EC -> #CCE8DE on the mint ones, as on the mockup.
        effects = effects(AnimalArt.PIGGY, 0xFFE8AABA.toInt(), 0x40F398AF, 0x52BE6478, backShade = 0x4096C4B4),
        deck = DeckLook(0xFFFAD2DC.toInt(), glow = DeckGlow(0xFFFFECF0.toInt(), radius = 0.72f)),
    )

    val ALL = listOf(PAWS, PIGGY)
}
