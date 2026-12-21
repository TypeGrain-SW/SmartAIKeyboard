package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The cockpit skins of #607: Gunmetal cockpit, Navy and gold, Burl wood, Yacht helm and Space station, after
 * their mockups (sizes in docs/skins.md). Generic instrument panels only: brushed metal, gold-rimmed black and
 * navy keys, burl and teak, white panels with status lights; no makers, insignia, markings or real products.
 * All five share one sign: a glowing green glass Enter in its own bezel. Every legend keeps 4.5:1 on what its
 * face shows, at rest and pressed (see Skins607Test).
 */
internal object Skins607 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val SPACE = setOf(KeyRole.SPACE)
    /** The function keys: Shift, Delete, the page key and the emoji key. */
    private val FUNCTIONS = setOf(KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI)
    private val SERIF = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true)

    // The green glass Enter of all five, as the other families': light in its middle, deep green at its edge.
    private const val GREEN_INK = 0xFF042E1C.toInt()
    private const val GREEN_EDGE = 0xEB005434.toInt()
    private val GREEN_KEY = KeyPalette(0xFF7ED2A4.toInt(), 0xFF1A965E.toInt(), GREEN_INK)
    /** The wood skins' Enter glow: the mockups' green light, strong and wide enough to show past the rim. */
    private const val WOOD_GLOW = 0xDC3CF096.toInt()
    private const val WOOD_GLOW_DP = 8f

    /** The glass Enter's own effects in its [bezel], with an [edge] inside it, glowing [glow] onto the deck. */
    private fun greenGlass(bezel: CapEffect.Rim, edge: CapEffect.InnerLine, glow: Int = 0x8C3CE68C.toInt(), spreadDp: Float = 5f): List<CapEffect> =
        listOf(
            Dome(0xFFD6FFE4.toInt(), 0xFF1A965E.toInt(), x = 0.5f, y = 0.42f, radius = 0.64f, power = 1.3f, roles = ENTER),
            CapEffect.Gloss(alpha = 0.5f, share = 0.5f, insetDp = 2.5f, roles = ENTER),
            edge.copy(roles = ENTER),
            bezel.copy(roles = ENTER),
            CapEffect.Halo(glow, spreadDp = spreadDp, roles = ENTER, under = true),
        )

    // The gold of the two business-cabin skins: a light top, a warm middle and a deep lower band.
    private val GOLD = CapEffect.Rim(0xFFFFF2C0.toInt(), 0xFFECC060.toInt(), 0xFFB07A2C.toInt(), widthDp = 1.7f)
    private const val GOLD_LINE = 0xFFE2B662.toInt()

    /** The gold rules with a small diamond either side of the space bar's mark. */
    private fun rules(ink: Int) = listOf(KeyDecor.Marks(SPACE, listOf(MarkKind.RULE), ink = ink, sizeDp = 60f, place = MarkPlace.FLANKS))

    // ---------------------------------------------------------------- Gunmetal cockpit

    private const val GUN_INK = 0xFFF2F0E8.toInt()
    /** The function keys' legends: the panel's green, light enough for 4.5:1 on the brushed face's light streaks. */
    private const val GUN_GREEN = 0xFF78EEA2.toInt()
    private val GUNMETAL = KeyPalette(0xFF45484E.toInt(), 0xFF2A2C30.toInt(), GUN_INK)

    val GUNMETAL_COCKPIT = Skin(
        id = "gunmetal_cockpit",
        name = R.string.skin_gunmetal_cockpit,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}gunmetal_cockpit", name = "Gunmetal cockpit", dark = true,
            deck = 0xFF1C1E21.toInt(),
            letter = GUNMETAL,
            function = GUNMETAL.copy(legend = GUN_GREEN),
            accent = GREEN_KEY,
            hint = 0xFFC8CCD2.toInt(), stripText = GUN_GREEN, stripDivider = 0x6478EEA2,
            popup = 0xFF2E3034.toInt(), popupText = GUN_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.09f,
        effects = KeyEffects(
            caps = greenGlass(
                CapEffect.Rim(0xFF3A3E44.toInt(), 0xFF22252A.toInt(), 0xFF101214.toInt(), widthDp = 2.4f),
                // A frame line in the glass, well inside the dark bezel, as the mockup's.
                CapEffect.InnerLine(0xC80E5A36.toInt(), insetDp = 4.4f, widthDp = 1f),
                glow = 0xA040E890.toInt(), spreadDp = 6f,
            ) + listOf(
                // Gunmetal brushed across, lit at the top and deeper at the foot, its worn edges bright.
                // The light streaks stay faint: the function keys' green keeps 4.5:1 on them.
                BrushedFace(0x10FFFFFF, 0x38000000, streakDp = 0.5f, roles = NOT_ENTER),
                CapEffect.FaceShade(0x00FFFFFF, 0x36000000, roles = NOT_ENTER),
                CapEffect.Bevel(0x2CFFFFFF, 0x50000000, widthDp = 1f, roles = NOT_ENTER),
                CapEffect.Rim(0xFFB4B8BE.toInt(), 0xFF6C7076.toInt(), 0xFF9CA0A6.toInt(), widthDp = 0.9f, roles = NOT_ENTER),
            ),
            // The Shift's status light.
            decor = listOf(KeyDecor.Marks(setOf(KeyRole.SHIFT), listOf(MarkKind.DOT), ink = 0xFF4CF08A.toInt(), sizeDp = 2.6f, place = MarkPlace.TOP_END)),
        ),
        // Dark brushed steel, darker at the edges; a deep shadow under each key; the strip a green readout.
        deck = DeckLook(0xFF24262A.toInt(), 0xFF16171A.toInt(), DeckTexture.BRUSHED, ink = 0xFF3C3F44.toInt(), scaleDp = 1.5f, amount = 0.8f, seed = 607,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.35f)),
            bed = KeyBed(light = 0xD2000000.toInt(), blurDp = 2f, top = 0.1f, belowDp = 1.8f),
            stripFrame = DeckFrame(FrameStyle.HUD, 0xE678EEA2.toInt(), widthDp = 0.75f, insetDp = 3f, glowDp = 2f)),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.BOLD, uppercase = true),
    )

    // ---------------------------------------------------------------- Navy and gold

    private const val GOLD_INK = 0xFFF2D596.toInt()
    private val ONYX = KeyPalette(0xFF2A2B30.toInt(), 0xFF08080C.toInt(), GOLD_INK)

    val NAVY_GOLD = Skin(
        id = "navy_gold",
        name = R.string.skin_navy_gold,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}navy_gold", name = "Navy and gold", dark = true,
            deck = 0xFF0C1634.toInt(),
            letter = ONYX,
            function = ONYX,
            accent = GREEN_KEY,
            hint = 0xFFD2B678.toInt(), stripText = GOLD_INK, stripDivider = 0x64E2B662,
            popup = 0xFF1C1D22.toInt(), popupText = GOLD_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.14f,
        effects = KeyEffects(
            caps = greenGlass(GOLD, CapEffect.InnerLine(GREEN_EDGE, insetDp = 1.6f, widthDp = 0.75f)) + listOf(
                // Black lacquer: a soft band of light along its top, deep below, a dark line inside a gold rim.
                CapEffect.FaceShade(0x0CFFFFFF, 0xA0000000.toInt(), roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.2f, share = 0.32f, insetDp = 1.8f, roles = NOT_ENTER),
                CapEffect.InnerLine(0xC8000000.toInt(), insetDp = 1.7f, widthDp = 0.7f, roles = NOT_ENTER),
                GOLD.copy(roles = NOT_ENTER),
            ),
            decor = rules(GOLD_LINE),
        ),
        // A navy cabin lit softly from above, darker at the edges; a faint warm light round each key.
        deck = DeckLook(0xFF0F1C40.toInt(), 0xFF050A1C.toInt(), DeckTexture.NOISE, ink = 0xFF22346A.toInt(), scaleDp = 45f, amount = 0.3f, seed = 607,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.35f)),
            glow = DeckGlow(0x302E4A9A, x = 0.5f, y = 0f, radius = 0.8f),
            bed = KeyBed(light = 0x3CFFC460, blurDp = 3f, top = 0.1f, sideDp = 0.5f, belowDp = 1.5f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Burl wood

    private const val CREAM_INK = 0xFFF7EFDD.toInt()
    private val BURL_NAVY = KeyPalette(0xFF314178.toInt(),0xFF0E1839.toInt(), CREAM_INK)

    val BURL_WOOD = Skin(
        id = "burl_wood",
        name = R.string.skin_burl_wood,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}burl_wood", name = "Burl wood", dark = true,
            deck = 0xFF3A1A0A.toInt(),
            letter = BURL_NAVY,
            function = BURL_NAVY,
            accent = GREEN_KEY,
            hint = 0xFFD2CAB8.toInt(), stripText = CREAM_INK, stripDivider = 0x64E2B662,
            popup = 0xFF1E2A56.toInt(), popupText = CREAM_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.14f,
        effects = KeyEffects(
            caps = greenGlass(GOLD, CapEffect.InnerLine(GREEN_EDGE, insetDp = 1.6f, widthDp = 0.75f), WOOD_GLOW, WOOD_GLOW_DP) + listOf(
                // Navy lacquer, lit along its top and deep below, a dark line inside a gold rim.
                CapEffect.FaceShade(0x10FFFFFF, 0x8C061030.toInt(), roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.16f, share = 0.34f, insetDp = 1.8f, roles = NOT_ENTER),
                CapEffect.InnerLine(0x8C000000.toInt(), insetDp = 1.7f, widthDp = 0.6f, roles = NOT_ENTER),
                GOLD.copy(roles = NOT_ENTER),
            ),
            decor = rules(GOLD_LINE),
        ),
        // Burl veneer: a swirling golden figure on deep brown, darker at the edges; a deep shadow under each key.
        deck = DeckLook(0xFF46200C.toInt(), 0xFF2C1206.toInt(), DeckTexture.BURL, ink = 0xFFB0703C.toInt(), scaleDp = 9f, amount = 1f, seed = 607,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.3f)),
            bed = KeyBed(light = 0xB4140600.toInt(), blurDp = 2f, top = 0.1f, belowDp = 1.8f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Yacht helm

    private const val SAIL_INK = 0xFFFFFFFF.toInt()
    private val SEA_NAVY = KeyPalette(0xFF4A5A8E.toInt(), 0xFF121E46.toInt(), SAIL_INK)
    private val CHROME = CapEffect.Rim(0xFFFFFFFF.toInt(), 0xFFD6DAE0.toInt(), 0xFF8C929C.toInt(), widthDp = 1.8f)

    val YACHT_TEAK = Skin(
        id = "yacht_teak",
        name = R.string.skin_yacht_teak,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}yacht_teak", name = "Yacht helm", dark = true,
            deck = 0xFF7A4C2A.toInt(),
            letter = SEA_NAVY,
            function = SEA_NAVY,
            accent = GREEN_KEY,
            hint = 0xFFD2D8EC.toInt(), stripText = 0xFFFFF6E6.toInt(), stripDivider = 0x64FFF6E6,
            popup = 0xFF2A3868.toInt(), popupText = SAIL_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.16f,
        effects = KeyEffects(
            caps = listOf(
                // A compass rose in the Enter's glass, under its arrow.
                CompassRose(light = 0x50FFFFFF, dark = 0x2A1A7048, ring = 0x44106040, roles = ENTER),
            ) + greenGlass(
                CapEffect.Rim(0xFFE6FFF0.toInt(), 0xFFA8E8C8.toInt(), 0xFF5CB88E.toInt(), widthDp = 2f),
                CapEffect.InnerLine(0xFF0A5C38.toInt(), insetDp = 2.4f, widthDp = 1.2f),
                WOOD_GLOW, WOOD_GLOW_DP,
            ) + listOf(
                // Navy lacquer, a soft gloss on its top, a faint line inside a chrome rim.
                CapEffect.FaceShade(0x10FFFFFF, 0x7A0A1236, roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.1f, share = 0.4f, insetDp = 1.8f, roles = NOT_ENTER),
                CapEffect.InnerLine(0x50000000, insetDp = 1.8f, widthDp = 0.5f, roles = NOT_ENTER),
                CHROME.copy(roles = NOT_ENTER),
            ),
            decor = rules(0xFFD2D6DE.toInt()),
        ),
        // A teak deck: planks down the keyboard, caulked dark between them; a soft shadow under each key.
        // Its lightest plank is deep enough for the strip's light text at 4.5:1 (SkinsTest).
        deck = DeckLook(0xFF96603A.toInt(), 0xFF8A5832.toInt(), DeckTexture.TEAK, ink = 0xFF22140A.toInt(), scaleDp = 14.5f, amount = 1f, seed = 607,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.2f)),
            bed = KeyBed(light = 0x96000000.toInt(), blurDp = 2f, top = 0.1f, belowDp = 1.8f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Space station

    private const val PANEL_INK = 0xFF1C222A.toInt()
    private val PANEL_WHITE = KeyPalette(0xFFF8F9FB.toInt(), 0xFFCFD3D9.toInt(), PANEL_INK)
    private val PANEL_STEEL = KeyPalette(0xFFC4C8CE.toInt(), 0xFF969BA2.toInt(), PANEL_INK)
    private const val SCREW = 3f

    val SPACE_STATION = Skin(
        id = "space_station",
        name = R.string.skin_space_station,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}space_station", name = "Space station", dark = false,
            deck = 0xFF9CA1A8.toInt(),
            letter = PANEL_WHITE,
            function = PANEL_STEEL,
            accent = GREEN_KEY,
            hint = 0xFF4A525C.toInt(), stripText = PANEL_INK, stripDivider = 0x641C222A,
            popup = 0xFFF8F9FB.toInt(), popupText = PANEL_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.12f,
        effects = KeyEffects(
            caps = greenGlass(
                CapEffect.Rim(0xFFE6E9EE.toInt(), 0xFFB4B9C0.toInt(), 0xFF7C828A.toInt(), widthDp = 2.4f),
                CapEffect.InnerLine(GREEN_EDGE, insetDp = 2.4f, widthDp = 0.75f),
            ) + listOf(
                // White panels and brushed steel function keys, a light top edge and a thin steel rim.
                BrushedFace(0x46FFFFFF, 0x26000000, streakDp = 0.5f, roles = FUNCTIONS),
                CapEffect.FaceShade(0x00FFFFFF, 0x1E000000, roles = NOT_ENTER),
                CapEffect.Bevel(0x96FFFFFF.toInt(), 0x28000000, widthDp = 1f, roles = NOT_ENTER),
                CapEffect.Rim(0xFFFFFFFF.toInt(), 0xFFC8CCD2.toInt(), 0xFF8A9098.toInt(), widthDp = 0.8f, roles = NOT_ENTER),
            ),
            decor = listOf(
                // A green status light on each function key, and four screws holding the space bar's panel.
                KeyDecor.Marks(FUNCTIONS, listOf(MarkKind.DOT), ink = 0xFF3CF57A.toInt(), sizeDp = 2.2f, place = MarkPlace.TOP_END),
                KeyDecor.Marks(SPACE, listOf(MarkKind.DOT), ink = 0xFFB4B9C0.toInt(), sizeDp = SCREW, place = MarkPlace.FOUR_CORNERS),
                KeyDecor.Marks(SPACE, listOf(MarkKind.PLUS), ink = 0xFF5A6068.toInt(), sizeDp = SCREW, place = MarkPlace.FOUR_CORNERS),
            ),
        ),
        // Light brushed steel, a soft shadow under each key; the strip a white panel.
        deck = DeckLook(0xFFA9AEB5.toInt(), 0xFF90959C.toInt(), DeckTexture.BRUSHED, ink = 0xFFD2D6DC.toInt(), scaleDp = 1.5f, amount = 0.6f, seed = 607,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.15f)),
            bed = KeyBed(light = 0x46000000, blurDp = 1.7f, top = 0.05f, belowDp = 1.4f),
            stripFrame = DeckFrame(FrameStyle.LINE, 0xFFB4B9C0.toInt(), widthDp = 1f, insetDp = 3f, fill = 0xFFF4F5F7.toInt())),
        font = SkinFont(LegendFont.SANS, LegendWeight.MEDIUM, uppercase = true),
    )

    val ALL: List<Skin> = listOf(GUNMETAL_COCKPIT, NAVY_GOLD, BURL_WOOD, YACHT_TEAK, SPACE_STATION)
}
