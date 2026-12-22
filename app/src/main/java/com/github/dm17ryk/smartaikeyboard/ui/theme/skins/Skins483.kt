package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle

/**
 * The alien skins of #483: Crystal shards, Alien glyphs and Bio-membrane, after their mockups (sizes in
 * docs/skins.md). Every key but Enter takes the letters' look; Enter has its own color.
 */
internal object Skins483 {
    private const val COLLECTION = "Skins"
    private val REST = KeyRole.ALL - KeyRole.ENTER
    private val ENTER = setOf(KeyRole.ENTER)

    // ------------------------------------------------------------------ Crystal shards ---
    // A shade deeper than the first 3C60A0, so the lightest facet keeps a white legend at 4.5:1 (#598).
    private const val CRYSTAL_BLUE = 0xFF395C9A.toInt()
    private const val CRYSTAL_VIOLET = 0xFF9650D2.toInt()
    private val CRYSTAL_KEY = KeyPalette(CRYSTAL_BLUE, 0xFF1A2A50.toInt(), 0xFFFFFFFF.toInt())
    private val CRYSTAL_ENTER = KeyPalette(CRYSTAL_VIOLET, 0xFF4A2070.toInt(), 0xFFFFFFFF.toInt())

    val ALIEN_CRYSTAL = Skin(
        id = "alien_crystal",
        name = R.string.skin_alien_crystal,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}alien_crystal", name = "Crystal shards", dark = true,
            deck = 0xFF0A0818.toInt(),
            letter = CRYSTAL_KEY,
            function = CRYSTAL_KEY,
            accent = CRYSTAL_ENTER,
            hint = 0xFFE6EBFF.toInt(), stripText = 0xFFDCE1FF.toInt(), stripDivider = 0x46A0B4FF,
            popup = 0xFF283C6E.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.CUT,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.Halo(0x6E78C8FF, spreadDp = 4f, roles = REST, under = true),
                CapEffect.Halo(0x6EC878FF, spreadDp = 4f, roles = ENTER, under = true),
                CapEffect.GlowOutline(0xFF78C8FF.toInt(), widthDp = 0.9f, glowDp = 1.4f, roles = REST),
                CapEffect.GlowOutline(0xFFC878FF.toInt(), widthDp = 0.9f, glowDp = 1.4f, roles = ENTER),
                // Lit from the top left, each facet a shade of the key's own color, with faint edges between them.
                // The facets' shades kept close enough that the lightest stays dark under a white legend (#598).
                Facets(0xF0395C9A.toInt(), span = 30, line = 0x2DC8EBFF, roles = REST),
                Facets(0xF09650D2.toInt(), span = 30, line = 0x2DC8EBFF, roles = ENTER),
                CapEffect.Rim(0xFFD7F0FF.toInt(), 0xFFD7F0FF.toInt(), 0xFFB4D2F0.toInt(), widthDp = 0.75f),
            ),
            // A dark shadow all round the white letters keeps them clear on the light facets (#598).
            legendGlow = LegendGlow(0xFF08081E.toInt(), radiusDp = 2f),
        ),
        deck = DeckLook(
            0xFF0A0818.toInt(), 0xFF060612.toInt(),
            layers = listOf(DeckLayer(DeckTexture.STARS, 0xFFDCD2FF.toInt(), scaleDp = 9f, amount = 0.6f, seed = 483)),
            glow = DeckGlow(0xFF281650.toInt(), x = 0.5f, y = 0.4f, radius = 0.9f),
        ),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.BOLD),
    )

    // ------------------------------------------------------------------ Alien glyphs ---
    private const val AMBER = 0xFFFFC446.toInt()
    private val GLYPH_KEY = KeyPalette(0xFF303426.toInt(), 0xFF181A12.toInt(), AMBER)
    private val GLYPH_ENTER = KeyPalette(0xFF604010.toInt(), 0xFF302008.toInt(), AMBER)

    val ALIEN_GLYPHS = Skin(
        id = "alien_glyphs",
        name = R.string.skin_alien_glyphs,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}alien_glyphs", name = "Alien glyphs", dark = true,
            deck = 0xFF14160F.toInt(),
            letter = GLYPH_KEY,
            function = GLYPH_KEY,
            accent = GLYPH_ENTER,
            hint = 0xFFD7D2BE.toInt(), stripText = 0xFFF0E1BE.toInt(), stripDivider = 0x5AFFC446,
            popup = 0xFF3A3A28.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.NOTCHES,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0, bottom = 0x60000000),
                CapEffect.Halo(0x8CFFC446.toInt(), spreadDp = 5f, under = true),
                CapEffect.GlowOutline(0xC8FFC446.toInt(), widthDp = 0.8f, glowDp = 1.1f),
                CapEffect.Rim(0xFFFFCD64.toInt(), 0xFFFFCD64.toInt(), 0xFFFFC446.toInt(), widthDp = 0.7f),
            ),
            legendGlow = LegendGlow(0xC8FFC446.toInt(), radiusDp = 2.3f),
        ),
        deck = DeckLook(0xFF161812.toInt(), 0xFF0A0B08.toInt(), DeckTexture.DOTS, ink = 0xFFFFC85A.toInt(), scaleDp = 6.8f, amount = 0.06f),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.BOLD),
        // Our own made-up script: each letter a ring of marks, the real letter small in the corner.
        letterStyle = LetterStyle.RINGS,
    )

    // ------------------------------------------------------------------ Bio-membrane ---
    private const val LIME = 0xFF78FFAA.toInt()
    private const val MAGENTA = 0xFFFF50C8.toInt()
    private val MEMBRANE_KEY = KeyPalette(0xFF1E4E42.toInt(), 0xFF0C2420.toInt(), 0xFFE1FFEB.toInt())
    private val MEMBRANE_ENTER = KeyPalette(0xFF5E1854.toInt(), 0xFF2E0A2A.toInt(), 0xFFFFE6F8.toInt())

    val ALIEN_MEMBRANE = Skin(
        id = "alien_membrane",
        name = R.string.skin_alien_membrane,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}alien_membrane", name = "Bio-membrane", dark = true,
            deck = 0xFF0E0918.toInt(),
            letter = MEMBRANE_KEY,
            function = MEMBRANE_KEY,
            accent = MEMBRANE_ENTER,
            hint = 0xFFAAF0C8.toInt(), stripText = 0xFFBEFFD7.toInt(), stripDivider = 0x3C78FFAA,
            popup = 0xFF1E4E42.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.BLOB,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x14FFFFFF, bottom = 0x40000000),
                CapEffect.Halo(0x8C78FFAA.toInt(), spreadDp = 5f, roles = REST, under = true),
                CapEffect.Halo(0x96FF50C8.toInt(), spreadDp = 5f, roles = ENTER, under = true),
                CapEffect.GlowOutline(LIME, widthDp = 1.1f, glowDp = 1.6f, roles = REST),
                CapEffect.GlowOutline(MAGENTA, widthDp = 1.1f, glowDp = 1.6f, roles = ENTER),
                CapEffect.Rim(0xFFAAFFC8.toInt(), 0xFFAAFFC8.toInt(), 0xFF78E6A0.toInt(), widthDp = 0.8f, roles = REST),
                CapEffect.Rim(0xFFFFAAEB.toInt(), 0xFFFFAAEB.toInt(), 0xFFF078D2.toInt(), widthDp = 0.8f, roles = ENTER),
                // The membrane's inner wall.
                CapEffect.InnerLine(0x3C78FFAA, insetDp = 2.4f, widthDp = 0.55f, roles = REST),
                CapEffect.InnerLine(0x3CFF50C8, insetDp = 2.4f, widthDp = 0.55f, roles = ENTER),
            ),
            decor = listOf(
                // A few small bubbles caught near the corners of each key.
                KeyDecor.Marks(REST, listOf(MarkKind.THIN_RING), ink = 0x6E78FFAA, sizeDp = 2.6f, place = MarkPlace.CORNERS),
                KeyDecor.Marks(ENTER, listOf(MarkKind.THIN_RING), ink = 0x6EFF50C8, sizeDp = 2.6f, place = MarkPlace.CORNERS),
            ),
            legendGlow = LegendGlow(0xC878FFAA.toInt(), radiusDp = 1.9f),
        ),
        deck = DeckLook(
            0xFF12061C.toInt(), 0xFF040C12.toInt(), DeckTexture.BUBBLES, ink = 0xFF78FFC8.toInt(), scaleDp = 15f, amount = 0.09f, seed = 483,
        ),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD),
    )

    val ALL: List<Skin> = listOf(ALIEN_CRYSTAL, ALIEN_GLYPHS, ALIEN_MEMBRANE)
}
