package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The fantasy skins of #484: Calligraphy, Parchment and Carved stone, after their mockups (sizes in
 * docs/skins.md). Colors are the mockups' own, changed where a legend needed 4.5:1 (see SkinsTest). Their
 * fonts (Marck Script, EB Garamond) have no Hebrew: Hebrew letters take the phone's own font.
 */
internal object Skins484 {
    private const val COLLECTION = "Skins"

    private const val GOLD = 0xFFB08840.toInt()
    private val CALLIG_KEY = KeyPalette(0xFFFBF6EB.toInt(), 0xFFE2D4B8.toInt(), 0xFF342216.toInt())

    val CALLIGRAPHY = Skin(
        id = "calligraphy",
        name = R.string.skin_calligraphy,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}calligraphy", name = "Calligraphy", dark = false,
            deck = 0xFFF3EBDA.toInt(),
            letter = CALLIG_KEY,
            function = CALLIG_KEY,
            accent = KeyPalette(0xFF38563A.toInt(), 0xFF22382A.toInt(), 0xFFF0DCA0.toInt()),
            hint = 0xFF786046.toInt(), stripText = 0xFF462E1A.toInt(), stripDivider = 0x96B08840.toInt(),
            popup = 0xFFFFFAEE.toInt(), popupText = 0xFF342216.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.CHICLET,
        corner = 0.185f,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x14FFFFFF, bottom = 0x0F8C6428),
                // A gold edge, and a fine gold line inside it.
                CapEffect.Rim(0xFFC8A460.toInt(), GOLD, 0xFF967030.toInt(), widthDp = 0.55f),
                CapEffect.InnerLine(0x96B08840.toInt(), insetDp = 1.7f, widthDp = 0.4f),
            ),
            decor = listOf(
                // A pen's swash either side of the space bar's label.
                KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.SWASH), ink = 0xC8B08840.toInt(), sizeDp = 27f, place = MarkPlace.FLANKS),
            ),
        ),
        // A beaded gold line along the top and the bottom.
        deck = DeckLook(0xFFFAF5E8.toInt(), 0xFFECE2CC.toInt(), DeckTexture.GRADIENT,
            frame = DeckFrame(FrameStyle.BEADED, 0x96B08840.toInt(), widthDp = 0.6f, insetDp = 1f)),
        font = SkinFont(LegendFont.MARCK_SCRIPT, LegendWeight.REGULAR),
    )

    private const val INK = 0xFF3A200E.toInt()
    private const val PEN = 0xEB462A14.toInt()
    /** The keys are paper drawn on the parchment: a hint of their color over it. */
    private val PAPER_KEY = KeyPalette(0xFFC8AA78.toInt(), 0xFF8C6E46.toInt(), INK)

    val PARCHMENT = Skin(
        id = "parchment",
        name = R.string.skin_parchment,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}parchment", name = "Parchment", dark = false,
            deck = 0xFFE8D6AC.toInt(),
            letter = PAPER_KEY,
            function = PAPER_KEY,
            // Enter's legend sits on its red wax seal, in the seal's cream.
            accent = KeyPalette(0xFF80301E.toInt(), 0xFF5A1E12.toInt(), 0xFFF5E1BE.toInt()),
            hint = 0xFF503418.toInt(), stripText = INK, stripDivider = 0x78462A14,
            popup = 0xFFF0E0BA.toInt(), popupText = INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.ROUGH,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.Translucent(alpha = 0.2f, gloss = false, roles = KeyRole.ALL - KeyRole.ENTER),
                CapEffect.Translucent(alpha = 0.15f, gloss = false, roles = setOf(KeyRole.ENTER)),
                // A frame drawn twice in ink: a firm line and a faint one inside it.
                CapEffect.Rim(PEN, PEN, PEN, widthDp = 0.8f),
                CapEffect.InnerLine(0x78462A14, insetDp = 1.7f, widthDp = 0.5f),
            ),
            decor = listOf(
                KeyDecor.Marks(KeyRole.ALL, listOf(MarkKind.TICK), ink = 0xDC462A14.toInt(), sizeDp = 3.2f, place = MarkPlace.FOUR_CORNERS),
                KeyDecor.Marks(setOf(KeyRole.MODE, KeyRole.SPACE, KeyRole.ENTER), listOf(MarkKind.RUNE), ink = 0xDC462A14.toInt(),
                    sizeDp = 4.5f, place = MarkPlace.ENDS),
                // The red wax seal on Enter, its pressed rim a darker red.
                KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.SEAL), ink = 0xFF961E1A.toInt(), sizeDp = 25f, place = MarkPlace.CENTER),
                KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.RING), ink = 0xFF6E1210.toInt(), sizeDp = 20f, place = MarkPlace.CENTER),
            ),
        ),
        // The burnt border: the texture's own burn, deepened by a dark line on the very edge whose glow fades inward.
        deck = DeckLook(0xFFF0E0BA.toInt(), 0xFFE2CCA0.toInt(), DeckTexture.PARCHMENT, ink = 0xFF5C3414.toInt(), scaleDp = 3f,
            amount = 0.6f, seed = 484,
            frame = DeckFrame(FrameStyle.LINE, 0xE63C1E0A.toInt(), widthDp = 2f, insetDp = 0f, glowDp = 9f)),
        font = SkinFont(LegendFont.EB_GARAMOND, LegendWeight.BOLD),
    )

    // The mockup's legend (2C2A26) is 4.1:1 on the cloudy stone's darker patches: a darker one (#593).
    private val STONE_KEY = KeyPalette(0xFFA6A298.toInt(), 0xFF605E58.toInt(), 0xFF181613.toInt())
    private val MOSS = setOf(KeyRole.ENTER)

    val CARVED_STONE = Skin(
        id = "carved_stone",
        name = R.string.skin_carved_stone,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}carved_stone", name = "Carved stone", dark = true,
            deck = 0xFF222224.toInt(),
            letter = STONE_KEY,
            function = STONE_KEY,
            // The mockup's dark legend on its moss green is 4.2:1: a darker legend.
            accent = KeyPalette(0xFF849A6C.toInt(), 0xFF465A38.toInt(), 0xFF142010.toInt()),
            hint = 0xFF34322E.toInt(), stripText = 0xFFD6D2C8.toInt(), stripDivider = 0xFF5A5A5C.toInt(),
            popup = 0xFF46443F.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.CHICLET,
        outline = KeyOutline.CHIPPED,
        effects = KeyEffects(
            caps = listOf(
                // Cloudy stone, a mossy one on Enter, and a carved edge.
                CapEffect.Texture(0xFF767268.toInt(), scaleDp = 5f, amount = 0.5f, roles = KeyRole.ALL - MOSS),
                CapEffect.Texture(0xFF506846.toInt(), scaleDp = 5f, amount = 0.5f, roles = MOSS),
                CapEffect.Bevel(light = 0x78FFFFFA, dark = 0xAA141210.toInt(), widthDp = 1.3f),
            ),
            decor = listOf(
                // A small crack near a corner of about a third of the keys.
                KeyDecor.Marks(KeyRole.ALL - MOSS, listOf(MarkKind.CRACK), ink = 0xC83C3832.toInt(), sizeDp = 6f,
                    place = MarkPlace.CORNER, chance = 0.3f),
            ),
        ),
        deck = DeckLook(0xFF1E1E20.toInt(), texture = DeckTexture.NOISE, ink = 0xFF343437.toInt(), scaleDp = 12f, amount = 1f, seed = 485),
        font = SkinFont(LegendFont.EB_GARAMOND, LegendWeight.BOLD),
    )

    val ALL: List<Skin> = listOf(CALLIGRAPHY, PARCHMENT, CARVED_STONE)
}
