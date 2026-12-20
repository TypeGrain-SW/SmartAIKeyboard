package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The hexagon skins of #482: Honeycomb light, Honeycomb dark (keys that interlock, see [Honeycomb]) and
 * Blueprint, after their mockups (sizes in docs/skins.md). Colors are the mockups' own, changed where a
 * legend needed 4.5:1 (see SkinsTest).
 */
internal object Skins482 {
    private const val COLLECTION = "Skins"
    private const val ORANGE = 0xFFFF8A24.toInt()

    private val LIGHT_LETTER = KeyPalette(0xFFFCFCFD.toInt(), 0xFFCED0D8.toInt(), 0xFF282A32.toInt())
    private val LIGHT_FUNCTION = KeyPalette(0xFFE6E7EC.toInt(), 0xFFC4C6CE.toInt(), 0xFF282A32.toInt())

    val HONEY_LIGHT = Skin(
        id = "honey_light",
        name = R.string.skin_honey_light,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}honey_light", name = "Honeycomb light", dark = false,
            deck = 0xFFE7E8ED.toInt(),
            letter = LIGHT_LETTER,
            function = LIGHT_FUNCTION,
            // The mockup's white arrow on orange is 2.3:1: the arrow is dark instead, the orange kept.
            accent = KeyPalette(0xFFFA8C30.toInt(), 0xFFC8661A.toInt(), 0xFF301804.toInt()),
            hint = 0xFF6E7078.toInt(), stripText = 0xFF32343C.toInt(), stripDivider = 0xFFC8C8D2.toInt(),
            popup = 0xFFF4F4F7.toInt(), popupText = 0xFF202228.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                // The mockup's orange arrow (FF8A24) is 2.3:1 on white: a deeper orange of the same hue.
                KeyRole.SHIFT to KeyPalette(0xFFFCFCFD.toInt(), 0xFFCED0D8.toInt(), 0xFFB04800.toInt()),
                KeyRole.DIGIT to LIGHT_LETTER,
                KeyRole.PUNCT to LIGHT_FUNCTION,
                KeyRole.SPACE to LIGHT_LETTER,
            ),
        ),
        shape = KeyShape.CHICLET,
        outline = KeyOutline.HEX_KEY,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x00FFFFFF, bottom = 0x0E283050),
                // Shift glows orange round its line, Enter (filled orange) glows strongly: the line on the key,
                // its light under all the keys, over the gaps (#478's halo). The other keys have a thin light edge.
                CapEffect.GlowOutline(ORANGE, widthDp = 1.2f, glowDp = 1.5f, roles = setOf(KeyRole.SHIFT), strength = 1.6f),
                CapEffect.GlowOutline(ORANGE, widthDp = 1f, glowDp = 1.5f, roles = setOf(KeyRole.ENTER), strength = 1.8f),
                CapEffect.Halo(0xC8FF8A24.toInt(), spreadDp = 5f, roles = setOf(KeyRole.SHIFT), under = true),
                CapEffect.Halo(0xF0FF8A24.toInt(), spreadDp = 7f, roles = setOf(KeyRole.ENTER), under = true),
                CapEffect.Rim(0xFFFFFFFF.toInt(), 0xFFF2F3F6.toInt(), 0xFFD4D6DE.toInt(), widthDp = 0.6f,
                    roles = KeyRole.ALL - KeyRole.SHIFT - KeyRole.ENTER),
            ),
        ),
        deck = DeckLook(0xFFEEEEF2.toInt(), 0xFFE0E1E7.toInt(), DeckTexture.GRADIENT),
        font = SkinFont(LegendFont.SANS, LegendWeight.REGULAR),
    )

    private val DARK_LETTER = KeyPalette(0xFF36383F.toInt(), 0xFF1E1F24.toInt(), 0xFFEEEEF2.toInt())
    private val DARK_FUNCTION = KeyPalette(0xFF2A2C31.toInt(), 0xFF18181C.toInt(), 0xFFEEEEF2.toInt())
    private val DARK_ORANGE = KeyPalette(0xFFF48022.toInt(), 0xFFB45A10.toInt(), 0xFF1E1006.toInt())
    private val DARK_HOT = setOf(KeyRole.ENTER, KeyRole.DELETE)

    val HONEY_DARK = Skin(
        id = "honey_dark",
        name = R.string.skin_honey_dark,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}honey_dark", name = "Honeycomb dark", dark = true,
            deck = 0xFF0F0F12.toInt(),
            letter = DARK_LETTER,
            function = DARK_FUNCTION,
            accent = DARK_ORANGE,
            hint = 0xFFAAACB4.toInt(), stripText = 0xFFEBEBF0.toInt(), stripDivider = 0x78FF8C1E,
            popup = 0xFF303238.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(
                KeyRole.DELETE to DARK_ORANGE,
                KeyRole.DIGIT to DARK_LETTER,
                KeyRole.SPACE to DARK_LETTER,
            ),
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.HONEYCOMB,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x14FFFFFF, bottom = 0x1A000000),
                // A thin orange line round every cell, glowing softly; lighter round the orange keys.
                CapEffect.GlowOutline(0xFFE0781E.toInt(), widthDp = 0.5f, glowDp = 3f, roles = KeyRole.ALL - DARK_HOT, strength = 0.8f),
                CapEffect.GlowOutline(0xFFFFB46E.toInt(), widthDp = 0.5f, glowDp = 3.5f, roles = DARK_HOT),
            ),
        ),
        deck = DeckLook(0xFF141417.toInt(), 0xFF0A0A0C.toInt(), DeckTexture.GRADIENT,
            frame = DeckFrame(FrameStyle.CHAMFER, 0xC8FF8C1E.toInt(), widthDp = 0.8f, insetDp = 1.5f, glowDp = 2f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.REGULAR),
    )

    private val PRINT_KEY = KeyPalette(0xFF14468C.toInt(), 0xFF0C2C60.toInt(), 0xFFF0F8FF.toInt())

    val BLUEPRINT = Skin(
        id = "blueprint",
        name = R.string.skin_blueprint,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}blueprint", name = "Blueprint", dark = true,
            deck = 0xFF154A8C.toInt(),
            letter = PRINT_KEY,
            function = PRINT_KEY,
            // The mockup's Enter is white at 16% over the deck: drawn solid in that color.
            accent = KeyPalette(0xFF3E6EB0.toInt(), 0xFF244E8C.toInt(), 0xFFF0F8FF.toInt()),
            hint = 0xFFBED2F0.toInt(), stripText = 0xFFEBF5FF.toInt(), stripDivider = 0x50FFFFFF,
            popup = 0xFF18468C.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.HEX_KEY,
        effects = KeyEffects(
            caps = listOf(
                // Outlines drawn on the paper: the grid shows through the keys.
                // Not so clear that the grid's lines cut through the legends (#593).
                CapEffect.Translucent(alpha = 0.68f, gloss = false, roles = KeyRole.ALL - KeyRole.ENTER),
                CapEffect.Rim(0xFFFFFFFF.toInt(), 0xFFF0F6FF.toInt(), 0xFFE0ECFF.toInt(), widthDp = 0.75f),
            ),
            // The paper's blue round each legend, so no grid line runs along its strokes (#593).
            legendGlow = LegendGlow(0xFF14468C.toInt(), radiusDp = 1.6f),
        ),
        deck = DeckLook(
            0xFF1A54A0.toInt(), 0xFF103A78.toInt(), DeckTexture.GRID, ink = 0xFFFFFFFF.toInt(), scaleDp = 8f, amount = 0.19f,
            layers = listOf(DeckLayer(DeckTexture.CIRCUIT, ink = 0x46DCF0FF, scaleDp = 8f, amount = 1f, seed = 482)),
        ),
        font = SkinFont(LegendFont.MONO, LegendWeight.REGULAR),
    )

    val ALL: List<Skin> = listOf(HONEY_LIGHT, HONEY_DARK, BLUEPRINT)
}
