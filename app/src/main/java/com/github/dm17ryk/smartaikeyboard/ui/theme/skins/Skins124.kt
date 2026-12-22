package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.Metal

/**
 * The sweet pink skins of #124: Candy pink, Bubblegum mix and Pink glow night, after their mockups (sizes in
 * docs/skins.md). Colors are the mockups' own, deepened where a white legend needed 4.5:1 (see SkinsTest).
 */
internal object Skins124 {
    private const val COLLECTION = "Skins"
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** The keys that type a character, whose legend a shade on the face's middle sets off (#598). */
    private val LEGEND_KEYS = setOf(KeyRole.LETTER, KeyRole.DIGIT, KeyRole.PUNCT)

    /** The mockups' sparkles: in the top corner of the first letter of the second row, the eighth of the third, and 9. */
    private val SPARKLE_SPOTS = mapOf(
        KeySpot(0, 8) to MarkKind.SPARKLE,
        KeySpot(1, 0) to MarkKind.SPARKLE,
        KeySpot(2, 7) to MarkKind.SPARKLE,
    )

    /** Hearts round the space bar's label and in Enter's corner, a sparkle low on Enter and on three chosen keys. */
    private fun hearts(heart: Int, sparkle: Int) = listOf(
        KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.HEART), ink = heart, sizeDp = 6f, place = MarkPlace.FLANK_PAIRS_OUT),
        KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.HEART), ink = heart, sizeDp = 6f, place = MarkPlace.TOP_END),
        KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.SPARKLE), ink = sparkle, sizeDp = 5.3f, place = MarkPlace.BOTTOM_START),
        KeyDecor.Marks(setOf(KeyRole.LETTER, KeyRole.DIGIT), listOf(MarkKind.SPARKLE), ink = sparkle, sizeDp = 5.3f,
            place = MarkPlace.TOP_END, at = SPARKLE_SPOTS),
    )

    // The mockup's pinks (E84E96, D64088) are 3.5:1 under the white legend: deeper pinks of the same hue.
    private val CANDY_LETTER = KeyPalette(0xFFD23080.toInt(), 0xFFAA286E.toInt(), WHITE)
    private val CANDY_FUNCTION = KeyPalette(0xFFC9367C.toInt(), 0xFFA0285F.toInt(), WHITE)

    val SWEET_CANDY = Skin(
        id = "sweet_candy",
        name = R.string.skin_sweet_candy,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}sweet_candy", name = "Candy pink", dark = false,
            deck = 0xFFFFD6E8.toInt(),
            letter = CANDY_LETTER,
            function = CANDY_FUNCTION,
            accent = KeyPalette(0xFF9B32B9.toInt(), 0xFF6E1E8C.toInt(), WHITE),
            hint = WHITE, stripText = 0xFF961E5A.toInt(), stripDivider = 0xFFE678AA.toInt(),
            popup = 0xFFD23080.toInt(), popupText = WHITE,
            collection = COLLECTION,
            roles = mapOf(KeyRole.PUNCT to CANDY_FUNCTION),
        ),
        shape = KeyShape.CHICLET,
        corner = 0.28f,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x26FFFFFF, bottom = 0x1A000000),
                CapEffect.Gloss(alpha = 0.59f, share = 0.42f, insetDp = 2.7f),
                // The gloss and the lighter top fade into the white legend's top: a berry shade dims them under it (#598),
                // under a large key's larger, lower letters too (a capital lower still).
                CapEffect.Spot(0x66780A40, widthDp = 27f, heightDp = 25f, softDp = 3f, roles = LEGEND_KEYS, middle = true,
                    legendReach = Skins122.LEGEND_SHADE_REACH),
                CapEffect.Spot(0x66780A40, widthDp = 32f, heightDp = 19f, softDp = 3f, roles = setOf(KeyRole.MODE), middle = true),
                // And under the space bar's language name, between its hearts, as wide as the name: a long one lies on
                // its dark middle end to end, the tops and bottoms of its letters too (#598).
                CapEffect.Spot(0x66780A40, widthDp = 40f, heightDp = 19f, softDp = 3f, roles = setOf(KeyRole.SPACE), middle = true,
                    labelReach = 2.1f),
                // A white rim round every cap.
                CapEffect.Rim(0xFFFFF6FA.toInt(), 0xFFFFF6FA.toInt(), 0xFFFFF6FA.toInt(), widthDp = 1.2f),
            ),
            decor = hearts(0xFFFFECF6.toInt(), 0xEBFFFFFF.toInt()),
        ),
        // A pink case with glitter in white, pink and gold.
        deck = DeckLook(0xFFFFD6E8.toInt(), 0xFFFAB0D2.toInt(), DeckTexture.STARS, ink = 0xC8FFFFFF.toInt(), scaleDp = 7f, amount = 1f,
            seed = 124, layers = listOf(
                DeckLayer(DeckTexture.STARS, 0xDCFF96C8.toInt(), scaleDp = 7f, amount = 1f, seed = 125),
                DeckLayer(DeckTexture.STARS, 0xB4FFE678.toInt(), scaleDp = 7f, amount = 1f, seed = 126),
            )),
        font = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD),
    )

    private const val MIX_LEGEND = 0xFF6E2850.toInt()
    // The mockup's hot pink (F370A0) is 3:1 under the white legend: a deeper pink of the same hue, deep enough
    // that the light on the round cap's dome keeps the legend at 4.5:1 too (#598), the 123 label in the
    // middle of the face included.
    private val MIX_HOT = KeyPalette(0xFFC02A72.toInt(), 0xFF962A5A.toInt(), WHITE)
    private val MIX_PINK = KeyPalette(0xFFFFBAD0.toInt(), 0xFFE69AB2.toInt(), MIX_LEGEND)
    private val MIX_PEACH = KeyPalette(0xFFFFD4B6.toInt(), 0xFFE6B496.toInt(), MIX_LEGEND)
    private val MIX_LILAC = KeyPalette(0xFFDCC6F4.toInt(), 0xFFBEA6DC.toInt(), MIX_LEGEND)
    private val MIX_CREAM = KeyPalette(0xFFFFEEDE.toInt(), 0xFFE6D0BE.toInt(), MIX_LEGEND)

    val SWEET_MIX = Skin(
        id = "sweet_mix",
        name = R.string.skin_sweet_mix,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}sweet_mix", name = "Bubblegum mix", dark = false,
            deck = 0xFFFFF6F6.toInt(),
            letter = MIX_PINK,
            function = MIX_HOT,
            accent = MIX_HOT,
            hint = MIX_LEGEND, stripText = 0xFF8C3264.toInt(), stripDivider = 0xFFF0AAC8.toInt(),
            popup = 0xFFD43280.toInt(), popupText = WHITE,
            collection = COLLECTION,
            // Letters and digits in bubblegum, peach, lilac and cream, scattered. Seven picks, not four: with
            // four the scatter gives all ten digits one color; with seven they mix too.
            letters = listOf(MIX_PINK, MIX_PEACH, MIX_LILAC, MIX_CREAM, MIX_PINK, MIX_PEACH, MIX_LILAC),
            spread = KeyboardTheme.Spread.SCATTER,
            metal = Metal.ROSE_GOLD,
            roles = mapOf(KeyRole.SPACE to MIX_PINK, KeyRole.PUNCT to MIX_HOT),
        ),
        // Round keys in rose-gold rims, on their walls.
        shape = KeyShape.TYPEWRITER,
        effects = KeyEffects(decor = hearts(0xFFF0508C.toInt(), 0xEBFFFFFF.toInt())),
        // A blush deck of little hearts, a pink light under each key.
        deck = DeckLook(0xFFFFF6F6.toInt(), 0xFFFCE6EC.toInt(), DeckTexture.HEART_GRID, ink = 0x3CF0A0BE, scaleDp = 11.3f, amount = 1f,
            bed = KeyBed(light = 0x80FF78AA.toInt(), blurDp = 3.3f, oval = true, top = 1.12f, sideDp = 4.5f, belowDp = 13.8f)),
        font = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD),
    )

    private val GLOW_KEY = KeyPalette(0xFF4C1C45.toInt(), 0xFF280C26.toInt(), 0xFFFFE8F4.toInt())

    val SWEET_GLOW = Skin(
        id = "sweet_glow",
        name = R.string.skin_sweet_glow,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}sweet_glow", name = "Pink glow night", dark = true,
            deck = 0xFF2C0E2A.toInt(),
            letter = GLOW_KEY,
            function = GLOW_KEY,
            // The mockup's Enter (DC3791) is 3.6:1 under its legend: a deeper pink, with a white legend.
            accent = KeyPalette(0xFFD43284.toInt(), 0xFF962A5A.toInt(), WHITE),
            hint = 0xFFFFC8E6.toInt(), stripText = 0xFFFFC8E6.toInt(), stripDivider = 0x78FF50AA,
            popup = 0xFF5C2452.toInt(), popupText = WHITE,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.23f,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(top = 0x17FFFFFF, bottom = 0x36000000),
                CapEffect.Bevel(light = 0x5AFFB4E6, dark = 0x50000000, widthDp = 0.7f),
                CapEffect.Rim(0xFFFF8CCD.toInt(), 0xFFFF8CCD.toInt(), 0xFFFF8CCD.toInt(), widthDp = 0.55f),
            ),
            decor = hearts(0xFFFF78BE.toInt(), 0xEBFFFFFF.toInt()),
        ),
        // A plum night with glitter in pink, white and violet, and a pink light glowing out from under every key.
        deck = DeckLook(0xFF2C0E2A.toInt(), 0xFF140616.toInt(), DeckTexture.STARS, ink = 0x96FF8CD2.toInt(), scaleDp = 7.5f, amount = 1f,
            seed = 1240, layers = listOf(
                DeckLayer(DeckTexture.STARS, 0x78FFFFFF, scaleDp = 7.5f, amount = 1f, seed = 1241),
                DeckLayer(DeckTexture.STARS, 0x82C878FF.toInt(), scaleDp = 7.5f, amount = 1f, seed = 1242),
            ),
            bed = KeyBed(light = 0xE6FF50AA.toInt(), blurDp = 4.5f, top = -0.03f, sideDp = 1.5f, belowDp = 2f)),
        font = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD),
    )

    val ALL: List<Skin> = listOf(SWEET_CANDY, SWEET_MIX, SWEET_GLOW)
}
