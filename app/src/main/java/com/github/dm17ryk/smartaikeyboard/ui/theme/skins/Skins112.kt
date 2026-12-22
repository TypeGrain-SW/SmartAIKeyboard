package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.Metal

/**
 * The typewriter skins of #112: Mint and chrome, Walnut and brass, Black chrome. Round keys in a metal rim on a
 * metal wall (the typewriter shape), with the mockups' light on the plate round each key (a [CapEffect.Halo]) and,
 * on the chrome ones, pooling under each row (the deck's [KeyBed]).
 * The faces are the mid tones of the mockups' radial blends; every legend passes 4.5:1 as drawn.
 */
internal object Skins112 {
    private const val COLLECTION = "Skins"

    /**
     * The mockups' light pooling on the plate under each key: a wide, soft white oval from the lower face to
     * well below the foot, past the key's sides, so the lights of a row run together into a band.
     */
    val POOL_BED = KeyBed(light = 0xD8FFFFFF.toInt(), blurDp = 4.5f, oval = true, top = 0.85f, sideDp = 5f, belowDp = 9f)

    /**
     * An outline round the legends (#598): they are fitted large, as on a typewriter, their edges onto the rim's
     * inner edge, and the outline keeps them readable there. White legends get a dark one; dark legends get one
     * in their face's color, which carries the face on under the strokes, as a dark outline cannot part a dark
     * letter from the rim's dark edge.
     */
    private val RIM_OUTLINE = LegendGlow(0xFF000000.toInt(), radiusDp = 1f, overRim = true)

    private const val MINT_INK = 0xFF1E2E28.toInt()
    private val MINT_FUNCTION = KeyPalette(0xFFD8DED9.toInt(), 0xFFA9B1AD.toInt(), MINT_INK)

    val MINT_CHROME = Skin(
        id = "tw_mint_chrome",
        name = R.string.skin_tw_mint_chrome,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}tw_mint_chrome", name = "Mint and chrome", dark = true,
            deck = 0xFF2F3134.toInt(),
            letter = KeyPalette(0xFFAAE0CA.toInt(), 0xFF78B49C.toInt(), MINT_INK),
            function = MINT_FUNCTION,
            accent = KeyPalette(0xFF84CDB0.toInt(), 0xFF5AA084.toInt(), MINT_INK),
            hint = 0xFF2E4A40.toInt(), stripText = 0xFFE6E8EA.toInt(), stripDivider = 0xFF6E7074.toInt(),
            popup = 0xFF44474B.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION, metal = Metal.CHROME,
            roles = mapOf(KeyRole.PUNCT to MINT_FUNCTION),
        ),
        shape = KeyShape.TYPEWRITER,
        effects = KeyEffects(caps = listOf(CapEffect.Halo(0x78FFFFFF)), legendGlow = RIM_OUTLINE.copy(color = 0xFFAAE0CA.toInt())),
        // Brushed graphite: the mockup's plate, 15% either side of its grey; a softer light under the keys.
        deck = DeckLook(0xFF2A2C2F.toInt(), texture = DeckTexture.BRUSHED, ink = 0xFF3E4145.toInt(), scaleDp = 5f, amount = 1f, seed = 112,
            bed = POOL_BED.copy(light = 0x78FFFFFF)),
        font = SkinFont(LegendFont.COUSINE, LegendWeight.BOLD, uppercase = true),
    )

    private const val CREAM_INK = 0xFF221A14.toInt()

    val VINTAGE = Skin(
        id = "tw_vintage",
        name = R.string.skin_tw_vintage,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}tw_vintage", name = "Walnut and brass", dark = true,
            deck = 0xFF4A2C18.toInt(),
            letter = KeyPalette(0xFFF2E9D2.toInt(), 0xFFC8BA9C.toInt(), CREAM_INK),
            function = KeyPalette(0xFFF2E9D2.toInt(), 0xFFC8BA9C.toInt(), CREAM_INK),
            accent = KeyPalette(0xFF87211C.toInt(), 0xFF5A1410.toInt(), 0xFFFAECD2.toInt()),
            hint = 0xFF5A4A38.toInt(), stripText = 0xFFFAECD2.toInt(), stripDivider = 0xA0C8A05A.toInt(),
            popup = 0xFF5A3A22.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION, metal = Metal.GOLD,
        ),
        // The glass dome over each cap: the antique typewriter key.
        shape = KeyShape.ANTIQUE,
        effects = KeyEffects(caps = listOf(
            CapEffect.Halo(0x46FFD28C),
            // The bright spot on the dome, up and left.
            CapEffect.Glint(arc = 0, dot = 0xE6FFFFFF.toInt(), dotX = 0.28f, dotY = 0.22f, dotDp = 2.6f),
        ), legendGlow = RIM_OUTLINE.copy(color = 0xFFF2E9D2.toInt())),
        deck = DeckLook(0xFF52321A.toInt(), texture = DeckTexture.WOOD, ink = 0xFF8A6038.toInt(), scaleDp = 3f, amount = 0.6f, seed = 113),
        font = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true),
    )

    private val BLACK_FACE = KeyPalette(0xFF1A1A1D.toInt(), 0xFF08080A.toInt(), 0xFFF5F5F8.toInt())

    val BLACK_CHROME = Skin(
        id = "tw_black_chrome",
        name = R.string.skin_tw_black_chrome,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}tw_black_chrome", name = "Black chrome", dark = true,
            deck = 0xFF121214.toInt(),
            letter = BLACK_FACE,
            function = BLACK_FACE,
            accent = BLACK_FACE,
            hint = 0xFFB4B4B8.toInt(), stripText = 0xFFEBEBEE.toInt(), stripDivider = 0xFF5A5A60.toInt(),
            popup = 0xFF2A2A2E.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION, metal = Metal.CHROME,
        ),
        shape = KeyShape.TYPEWRITER,
        effects = KeyEffects(
            caps = listOf(CapEffect.Halo(0xE6FFFFFF.toInt())),
            // A white light strip under the space bar's label.
            decor = listOf(KeyDecor.LightBar(setOf(KeyRole.SPACE), ink = 0xFFFFFFFF.toInt())),
            legendGlow = RIM_OUTLINE,
        ),
        deck = DeckLook(0xFF18181B.toInt(), 0xFF0C0C0E.toInt(), bed = POOL_BED),
        font = SkinFont(LegendFont.COUSINE, LegendWeight.BOLD, uppercase = true),
    )

    val ALL: List<Skin> = listOf(MINT_CHROME, VINTAGE, BLACK_CHROME)
}
