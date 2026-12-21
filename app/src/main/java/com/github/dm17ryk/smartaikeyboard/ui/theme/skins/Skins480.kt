package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The skins of #480: Space mission, Hazard lab and Industrial, after their mockups (sizes in docs/skins.md).
 * Colors are the mockups' own, darkened where a legend needed 4.5:1 (see SkinsTest).
 */
internal object Skins480 {
    private const val COLLECTION = "Skins"

    private val SPACE_FUNCTION = KeyPalette(0xFF556178.toInt(), 0xFF333C4E.toInt(), 0xFFE4EAF8.toInt())
    private val SPACE_ENTER = KeyPalette(0xFFFA9E32.toInt(), 0xFFB46418.toInt(), 0xFF191E37.toInt())

    /** The mockup's marks on chosen letters: stars, planets and a moon, by place in the row. */
    private val SPACE_MARKS = mapOf(
        KeySpot(1, 9) to MarkKind.STAR,
        KeySpot(2, 1) to MarkKind.STAR,
        KeySpot(2, 4) to MarkKind.PLANET,
        KeySpot(2, 7) to MarkKind.DOT,
        KeySpot(3, 4) to MarkKind.PLANET,
    )

    val SPACE_MISSION = Skin(
        id = "space_mission",
        name = R.string.skin_space_mission,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}space_mission", name = "Space mission", dark = true,
            deck = 0xFF0E111F.toInt(),
            letter = KeyPalette(0xFF2D385A.toInt(), 0xFF181F35.toInt(), 0xFFE4EAF8.toInt()),
            function = SPACE_FUNCTION,
            accent = SPACE_ENTER,
            hint = 0xFFAFC3F0.toInt(), stripText = 0xFFC8D4F0.toInt(), stripDivider = 0x78505F8C,
            popup = 0xFF2A3454.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DIGIT to SPACE_FUNCTION,
                KeyRole.PUNCT to SPACE_FUNCTION,
                // The mockup's blue (3A80F8) is 3.7:1 under the white legend: a deeper blue of the same hue.
                KeyRole.SPACE to KeyPalette(0xFF245EDC.toInt(), 0xFF1749B4.toInt(), 0xFFE4EAF8.toInt()),
            ),
        ),
        shape = KeyShape.CHICLET,
        corner = 0.115f,
        sculpt = CapSculpt.ROWS,
        effects = KeyEffects(
            caps = listOf(CapEffect.FaceShade(top = 0x0AFFFFFF, bottom = 0x1A000000)),
            decor = listOf(
                // Hatching on Enter's left side, like the warning panel on a launch console.
                KeyDecor.Stripes(setOf(KeyRole.ENTER), DecorArea.LEFT, share = 0.32f, ink = 0xFF181E38.toInt(), widthDp = 3.8f, gapDp = 3.6f),
                // A small planet, star or moon in the corner of five letters.
                KeyDecor.Marks(setOf(KeyRole.LETTER), listOf(MarkKind.STAR), ink = 0xEB82AFFF.toInt(), sizeDp = 4.3f,
                    place = MarkPlace.BOTTOM_END, at = SPACE_MARKS),
                // Four stars round the space bar's label.
                KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.STAR), ink = 0xE6E6F0FF.toInt(), sizeDp = 4f, place = MarkPlace.FLANK_PAIRS),
            ),
        ),
        deck = DeckLook(0xFF121626.toInt(), 0xFF0A0C18.toInt(), DeckTexture.STARS, ink = 0xFFC8D7FF.toInt(), scaleDp = 8f, amount = 0.55f, seed = 480),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD),
    )

    private val HAZARD_FUNCTION = KeyPalette(0xFF56665C.toInt(), 0xFF333E37.toInt(), 0xFFF6F4E2.toInt())

    val HAZARD_LAB = Skin(
        id = "hazard_lab",
        name = R.string.skin_hazard_lab,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}hazard_lab", name = "Hazard lab", dark = true,
            deck = 0xFF1C2018.toInt(),
            letter = KeyPalette(0xFF667045.toInt(), 0xFF3C4329.toInt(), 0xFFF6F4E2.toInt()),
            function = HAZARD_FUNCTION,
            // The mockup's red (D53729) is 4.3:1 under the cream legend: a touch deeper.
            accent = KeyPalette(0xFFCE3226.toInt(), 0xFF912119.toInt(), 0xFFF6F4E2.toInt()),
            hint = 0xFFF2F4E0.toInt(), stripText = 0xFFDCE2BE.toInt(), stripDivider = 0x8C78825A.toInt(),
            popup = 0xFF3A4230.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DIGIT to HAZARD_FUNCTION,
                KeyRole.PUNCT to HAZARD_FUNCTION,
                // A quieter lime than the mockup's, which outshouted the olive keys (#593).
                KeyRole.SPACE to KeyPalette(0xFF98BE3C.toInt(), 0xFF5F8019.toInt(), 0xFF1C220A.toInt()),
            ),
        ),
        shape = KeyShape.CHICLET,
        corner = 0.092f,
        sculpt = CapSculpt.ROWS,
        effects = KeyEffects(
            caps = listOf(CapEffect.FaceShade(top = 0x0AFFFFFF, bottom = 0x1A000000)),
            decor = listOf(
                // Hazard tape at both ends of the space bar.
                KeyDecor.Stripes(setOf(KeyRole.SPACE), DecorArea.ENDS, share = 0.17f, ink = 0xFF191C0E.toInt(), widthDp = 3.8f, gapDp = 2.2f),
                // Drops of something green splashed near the corners of about half the letters.
                KeyDecor.Marks(setOf(KeyRole.LETTER), listOf(MarkKind.DOT), ink = 0x6EAABE6E, sizeDp = 2.7f,
                    place = MarkPlace.CORNERS, chance = 0.55f),
            ),
        ),
        deck = DeckLook(0xFF1C2018.toInt(), texture = DeckTexture.NOISE, ink = 0xFF2C3226.toInt(), scaleDp = 15f, amount = 1f, seed = 481),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.BOLD, uppercase = true),
    )

    /** Every Industrial key's side is a shadow, as the mockup's flat keys cast one on the deck. */
    private const val INDUSTRIAL_SHADOW = 0xFF161617.toInt()
    private val INDUSTRIAL_ORANGE = KeyPalette(0xFFF67D1B.toInt(), INDUSTRIAL_SHADOW, 0xFF121212.toInt())
    private val INDUSTRIAL_LABEL = KeyPalette(0xFFEBEBE5.toInt(), INDUSTRIAL_SHADOW, 0xFF121212.toInt())
    private val INDUSTRIAL_GREY = KeyPalette(0xFF424246.toInt(), INDUSTRIAL_SHADOW, 0xFFFAFAFA.toInt())
    private val INDUSTRIAL_LABELS = setOf(KeyRole.SHIFT, KeyRole.MODE)

    val INDUSTRIAL = Skin(
        id = "industrial",
        name = R.string.skin_industrial,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}industrial", name = "Industrial", dark = true,
            deck = 0xFF28282A.toInt(),
            letter = KeyPalette(0xFF1B1B1D.toInt(), INDUSTRIAL_SHADOW, 0xFFFAFAFA.toInt()),
            function = INDUSTRIAL_GREY,
            accent = INDUSTRIAL_ORANGE,
            hint = 0xFFBDBDBD.toInt(), stripText = 0xFFF0F0F0.toInt(), stripDivider = 0xC8F67A16.toInt(),
            popup = 0xFF3A3A3E.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DIGIT to INDUSTRIAL_ORANGE,
                KeyRole.DELETE to INDUSTRIAL_ORANGE,
                KeyRole.SHIFT to INDUSTRIAL_LABEL,
                KeyRole.MODE to INDUSTRIAL_LABEL,
                KeyRole.PUNCT to INDUSTRIAL_GREY,
                KeyRole.SPACE to KeyPalette(0xFF1B1B1D.toInt(), INDUSTRIAL_SHADOW, 0xFFFAFAFA.toInt()),
            ),
        ),
        shape = KeyShape.CHICLET,
        corner = 0.08f,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x0FFFFFFF, bottom = 0x14000000),
                CapEffect.Bevel(light = 0x28FFFFFF, dark = 0x5A000000, widthDp = 0.7f),
            ),
            decor = listOf(
                // The white label keys carry a yellow and black band along their bottom, and their name over it.
                KeyDecor.Stripes(INDUSTRIAL_LABELS, DecorArea.BOTTOM_BAND, share = 0.16f,
                    ink = 0xFF141414.toInt(), ground = 0xFFFAC814.toInt(), widthDp = 2.8f, gapDp = 1.8f),
                KeyDecor.Caption(setOf(KeyRole.SHIFT), R.string.skin_caption_shift, ink = 0xFF1E1E1E.toInt(), lift = 0.1f),
                KeyDecor.Caption(setOf(KeyRole.MODE), R.string.skin_caption_symbols, ink = 0xFF1E1E1E.toInt(), lift = 0.06f),
                // Orange arrowheads at both ends of the space bar.
                KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.CHEVRON), ink = 0xFFFA8C28.toInt(), sizeDp = 8f, place = MarkPlace.ENDS),
            ),
        ),
        deck = DeckLook(0xFF28282A.toInt(), texture = DeckTexture.NOISE, ink = 0xFF363638.toInt(), scaleDp = 2f, amount = 1f, seed = 482),
        // Uppercase: italic Cyrillic lower case is hard to read on a key.
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, italic = true, uppercase = true),
    )

    val ALL: List<Skin> = listOf(SPACE_MISSION, HAZARD_LAB, INDUSTRIAL)
}
