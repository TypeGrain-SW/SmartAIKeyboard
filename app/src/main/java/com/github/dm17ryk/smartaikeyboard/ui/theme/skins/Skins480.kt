package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The skins of #480: Space mission, Hazard lab and Industrial, after their mockups. Colors are our own
 * reading of the mockups, darkened where a legend needed 4.5:1 (see SkinsTest).
 */
internal object Skins480 {
    private const val COLLECTION = "Skins"

    private val SPACE_FUNCTION = KeyPalette(0xFF546078.toInt(), 0xFF3E485C.toInt(), 0xFFE4EAF8.toInt())
    private val SPACE_ENTER = KeyPalette(0xFFFFAA3C.toInt(), 0xFFD2781E.toInt(), 0xFF191E37.toInt())

    val SPACE_MISSION = Skin(
        id = "space_mission",
        name = R.string.skin_space_mission,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}space_mission", name = "Space mission", dark = true,
            deck = 0xFF0E111F.toInt(),
            letter = KeyPalette(0xFF323E62.toInt(), 0xFF1E2640.toInt(), 0xFFE4EAF8.toInt()),
            function = SPACE_FUNCTION,
            accent = SPACE_ENTER,
            hint = 0xFFAFC3F0.toInt(), stripText = 0xFFC8D4F0.toInt(),
            popup = 0xFF2A3454.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DIGIT to SPACE_FUNCTION,
                KeyRole.PUNCT to SPACE_FUNCTION,
                KeyRole.SPACE to KeyPalette(0xFF2864DC.toInt(), 0xFF143CA0.toInt(), 0xFFFFFFFF.toInt()),
            ),
        ),
        shape = KeyShape.SA,
        effects = KeyEffects(
            decor = listOf(
                // Hatching on Enter's left side, like the warning panel on a launch console.
                KeyDecor.Stripes(setOf(KeyRole.ENTER), DecorArea.LEFT, share = 0.32f, ink = 0xFF181E38.toInt(), widthDp = 2.5f, gapDp = 3f),
                // A small planet, star or moon in the corner of some letters.
                KeyDecor.Marks(setOf(KeyRole.LETTER), listOf(MarkKind.PLANET, MarkKind.STAR, MarkKind.MOON),
                    ink = 0xFF82AFFF.toInt(), sizeDp = 9f, place = MarkPlace.BOTTOM_END, chance = 0.18f),
                // Two stars either side of the space bar's label.
                KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.STAR), ink = 0xFFE6F0FF.toInt(), sizeDp = 8f, place = MarkPlace.FLANKS),
            ),
        ),
        deck = DeckLook(0xFF121626.toInt(), 0xFF0A0C18.toInt(), DeckTexture.STARS, ink = 0xFFC8D7FF.toInt(), scaleDp = 6f, amount = 0.55f, seed = 480),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD),
    )

    private val HAZARD_FUNCTION = KeyPalette(0xFF5C6C62.toInt(), 0xFF3C4840.toInt(), 0xFFF6F4E2.toInt())

    val HAZARD_LAB = Skin(
        id = "hazard_lab",
        name = R.string.skin_hazard_lab,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}hazard_lab", name = "Hazard lab", dark = true,
            deck = 0xFF1C2018.toInt(),
            letter = KeyPalette(0xFF5C663E.toInt(), 0xFF3C4428.toInt(), 0xFFF6F4E2.toInt()),
            function = HAZARD_FUNCTION,
            accent = KeyPalette(0xFFBE281E.toInt(), 0xFF8C1A14.toInt(), 0xFFF6F4E2.toInt()),
            hint = 0xFFE2E6C8.toInt(), stripText = 0xFFDCE2BE.toInt(),
            popup = 0xFF3A4230.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DIGIT to HAZARD_FUNCTION,
                KeyRole.PUNCT to HAZARD_FUNCTION,
                KeyRole.SPACE to KeyPalette(0xFFB6E434.toInt(), 0xFF82B01A.toInt(), 0xFF1C220A.toInt()),
            ),
        ),
        shape = KeyShape.CYLINDRICAL,
        effects = KeyEffects(
            decor = listOf(
                // Hazard tape at both ends of the space bar.
                KeyDecor.Stripes(setOf(KeyRole.SPACE), DecorArea.ENDS, share = 0.13f, ink = 0xFF191C0E.toInt(), widthDp = 4f, gapDp = 4f),
                // Splashes of something green near a corner of about half the letters.
                KeyDecor.Marks(setOf(KeyRole.LETTER), listOf(MarkKind.SPLATTER), ink = 0x6EAABE6E, sizeDp = 10f,
                    place = MarkPlace.CORNER, chance = 0.55f),
            ),
        ),
        deck = DeckLook(0xFF1E2219.toInt(), 0xFF1A1E16.toInt(), DeckTexture.GRAIN, ink = 0xFF343A2C.toInt(), amount = 0.9f, seed = 481),
        font = SkinFont(LegendFont.CONDENSED, LegendWeight.BOLD, uppercase = true),
    )

    private val INDUSTRIAL_ORANGE = KeyPalette(0xFFFF8C28.toInt(), 0xFFC85A0A.toInt(), 0xFF121212.toInt())
    private val INDUSTRIAL_LABEL = KeyPalette(0xFFF4F4EE.toInt(), 0xFFC8C8C2.toInt(), 0xFF121212.toInt())
    private val INDUSTRIAL_GREY = KeyPalette(0xFF4A4A4E.toInt(), 0xFF3A3A3E.toInt(), 0xFFFAFAFA.toInt())

    val INDUSTRIAL = Skin(
        id = "industrial",
        name = R.string.skin_industrial,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}industrial", name = "Industrial", dark = true,
            deck = 0xFF2A2A2C.toInt(),
            letter = KeyPalette(0xFF222224.toInt(), 0xFF141416.toInt(), 0xFFFAFAFA.toInt()),
            function = INDUSTRIAL_GREY,
            accent = INDUSTRIAL_ORANGE,
            hint = 0xFFBDBDBD.toInt(), stripText = 0xFFF0F0F0.toInt(),
            popup = 0xFF3A3A3E.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DIGIT to INDUSTRIAL_ORANGE,
                KeyRole.DELETE to INDUSTRIAL_ORANGE,
                KeyRole.SHIFT to INDUSTRIAL_LABEL,
                KeyRole.MODE to INDUSTRIAL_LABEL,
            ),
        ),
        shape = KeyShape.OEM,
        effects = KeyEffects(
            decor = listOf(
                // The white label keys carry a yellow and black band along their bottom.
                KeyDecor.Stripes(setOf(KeyRole.SHIFT, KeyRole.MODE), DecorArea.BOTTOM_BAND, share = 0.22f,
                    ink = 0xFF141414.toInt(), ground = 0xFFFAC814.toInt(), widthDp = 3f, gapDp = 3f),
                // Orange chevrons at both ends of the space bar.
                KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.CHEVRONS), ink = 0xFFFF8C28.toInt(), sizeDp = 12f, place = MarkPlace.ENDS),
            ),
        ),
        deck = DeckLook(0xFF2A2A2C.toInt(), 0xFF2A2A2C.toInt(), DeckTexture.GRAIN, ink = 0xFF3C3C3E.toInt(), amount = 1f, seed = 482),
        // Uppercase: italic Cyrillic lower case is hard to read on a key.
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, italic = true, uppercase = true),
    )

    val ALL: List<Skin> = listOf(SPACE_MISSION, HAZARD_LAB, INDUSTRIAL)
}
