package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The see-through skins of #479: Smoked glass, Pink crystal and Teal jelly, after their mockups (sizes in
 * docs/skins.md). Their caps are clear: a palette's side is the cap's rim and its top the thicker face, both
 * drawn see-through over the deck, which shows the switches and the light under the keys. Each top is the
 * color the mockup's face shows over the deck, deepened where a legend needed 4.5:1 (see SkinsTest).
 */
internal object Skins479 {
    private const val COLLECTION = "Skins"
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** A clear cap's face inset in its rim, as the mockups draw them: the same on every row. */
    private val CLEAR_CAP = CapSculpt(side = 0.055f, tops = listOf(0.031f, 0.031f), lips = listOf(0.109f, 0.109f))

    private val SMOKED_KEY = KeyPalette(0xFF362F2C.toInt(), 0xFF1F1A19.toInt(), 0xFFFFF0DE.toInt())

    val SMOKED_AMBER = Skin(
        id = "smoked_amber",
        name = R.string.skin_smoked_amber,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}smoked_amber", name = "Smoked glass", dark = true,
            deck = 0xFF1A1616.toInt(),
            letter = SMOKED_KEY,
            function = SMOKED_KEY,
            accent = KeyPalette(0xFF423226.toInt(), 0xFF6A3D15.toInt(), 0xFFFFF0DE.toInt()),
            hint = 0xFFDCC8B4.toInt(), stripText = 0xFFFFE2C4.toInt(), stripDivider = 0x46FFAA5A,
            popup = 0xFF3C3430.toInt(), popupText = WHITE,
            collection = COLLECTION,
        ),
        shape = KeyShape.CHICLET,
        corner = 0.136f,
        sculpt = CLEAR_CAP,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.Translucent(alpha = 0.45f, gloss = false),
                CapEffect.Gloss(alpha = 0.18f, share = 0.42f, insetDp = 1.3f),
                CapEffect.InnerLine(0x46FFDCB4, insetDp = 0.3f, widthDp = 0.55f),
            ),
            // Smoke round each legend, so the lamp's light under the cap does not wash it out (#593).
            legendGlow = LegendGlow(0xE6140E0C.toInt(), radiusDp = 1.6f),
        ),
        // Dark smoke with faint amber traces; under every key its switch and a warm amber lamp whose light
        // rises through the cap and spills onto the deck and the next row.
        deck = DeckLook(0xFF1A1616.toInt(), 0xFF0A090A.toInt(), DeckTexture.CIRCUIT, ink = 0x1EFFAA5A, scaleDp = 11f, amount = 0.7f, seed = 9,
            bed = KeyBed(light = 0xFFFF8C1E.toInt(), blurDp = 4f, oval = true, top = 0.655f, sideDp = 1f, belowDp = 8f,
                core = 0xFFFFDC96.toInt(), coreDp = 5.3f, switchInk = 0x28FFBE78, switchDp = 7.3f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.REGULAR),
    )

    // A white legend on the mockup's light pink is under 2:1: a deep berry legend; Enter (E6549C) a deeper pink.
    private const val PINK_LEGEND = 0xFF7A164A.toInt()
    private val PINK_KEY = KeyPalette(0xFFFAAACD.toInt(), 0xFFEC78AC.toInt(), PINK_LEGEND)

    val PINK_CRYSTAL = Skin(
        id = "pink_crystal",
        name = R.string.skin_pink_crystal,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}pink_crystal", name = "Pink crystal", dark = false,
            deck = 0xFFFFF0F6.toInt(),
            letter = PINK_KEY,
            function = PINK_KEY,
            accent = KeyPalette(0xFFD23080.toInt(), 0xFFBE2873.toInt(), WHITE),
            hint = PINK_LEGEND, stripText = 0xFF963264.toInt(), stripDivider = 0x78DC78AA,
            popup = 0xFFD23080.toInt(), popupText = WHITE,
            collection = COLLECTION,
        ),
        shape = KeyShape.CHICLET,
        corner = 0.18f,
        sculpt = CLEAR_CAP,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.Translucent(alpha = 0.69f, gloss = false),
                CapEffect.Gloss(alpha = 0.47f, share = 0.42f, insetDp = 1.3f),
                // A bright light low in every cap.
                CapEffect.Spot(0xEBFFFFFF.toInt(), widthDp = 12f, heightDp = 8.7f, softDp = 2f, liftDp = 4f),
            ),
        ),
        // Clear pink glass with a wavy white edge, the switches showing through.
        deck = DeckLook(0xFFFFD2E5.toInt(), 0xFFFBC2DB.toInt(),
            frame = DeckFrame(FrameStyle.WAVY, 0xC8FFFFFF.toInt(), widthDp = 1.3f, insetDp = 2.7f),
            bed = KeyBed(switchInk = 0x46FFFFFF, switchDp = 7.3f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.REGULAR),
    )

    private val TEAL_FUNCTION = KeyPalette(0xFF21707A.toInt(), 0xFF105058.toInt(), WHITE)

    val TEAL_JELLY = Skin(
        id = "teal_jelly",
        name = R.string.skin_teal_jelly,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}teal_jelly", name = "Teal jelly", dark = true,
            deck = 0xFF10464E.toInt(),
            letter = KeyPalette(0xFF2D7D81.toInt(), 0xFF105058.toInt(), WHITE),
            function = TEAL_FUNCTION,
            // The mockup's white legend on its mint Enter is under 2:1: a deep teal legend.
            accent = KeyPalette(0xFF5FDABA.toInt(), 0xFF228F7B.toInt(), 0xFF083438.toInt()),
            hint = WHITE, stripText = 0xFFDCFAF8.toInt(), stripDivider = 0x5096E6E1,
            popup = 0xFF145A60.toInt(), popupText = WHITE,
            collection = COLLECTION,
            roles = mapOf(KeyRole.PUNCT to TEAL_FUNCTION),
        ),
        shape = KeyShape.CHICLET,
        corner = 0.16f,
        sculpt = CLEAR_CAP,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.Translucent(alpha = 0.75f, gloss = false),
                CapEffect.Gloss(alpha = 0.33f, share = 0.42f, insetDp = 1.3f),
                CapEffect.InnerLine(0x6EFFFFFF, insetDp = 0.3f, widthDp = 0.55f),
            ),
            decor = listOf(
                // Sparkles on two letters and Enter, a plus on 0.
                KeyDecor.Marks(setOf(KeyRole.LETTER, KeyRole.DIGIT), listOf(MarkKind.SPARKLE), ink = 0xEBFFFFFF.toInt(), sizeDp = 6f,
                    place = MarkPlace.TOP_END, at = mapOf(
                        KeySpot(0, 9) to MarkKind.PLUS,
                        KeySpot(1, 0) to MarkKind.SPARKLE,
                        KeySpot(2, 9) to MarkKind.SPARKLE,
                    )),
                KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.SPARKLE), ink = 0xEBFFFFFF.toInt(), sizeDp = 6f, place = MarkPlace.TOP_END),
            ),
            // A thin deep teal shadow round the white legends keeps a tall letter's top clear of the gloss (#598).
            legendGlow = LegendGlow(0xFF0A3A40.toInt(), radiusDp = 1.6f),
        ),
        // Deep teal with a soft light at the top left and faint circuit traces; the switches show through the caps.
        deck = DeckLook(0xFF10464E.toInt(), 0xFF061628.toInt(), DeckTexture.CIRCUIT, ink = 0x326EDCD7, scaleDp = 11f, amount = 0.8f, seed = 5,
            glow = DeckGlow(0x4650DCD2, x = 0.3f, y = 0.3f, radius = 0.8f),
            bed = KeyBed(switchInk = 0x78AAFFF5, switchDp = 8.7f, switchDropDp = 4.7f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.REGULAR),
    )

    val ALL: List<Skin> = listOf(SMOKED_AMBER, PINK_CRYSTAL, TEAL_JELLY)
}
