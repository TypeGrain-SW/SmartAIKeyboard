package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The atelier skins of #612: Quilted leather, Navy baroque, Ivory on emerald, Mother-of-pearl and Watch dial,
 * after their mockups (sizes in docs/skins.md). Generic crafts only: quilting, gilt scrolls, satin, pearl,
 * a watch's dial; no makers' marks, monograms, chains or brand crowns. All five share one sign: a glowing green
 * glass Enter, each in its own bezel. Legends are serif capitals, deep enough for 4.5:1 on every face (see
 * Skins612Test).
 */
internal object Skins612 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val SPACE = setOf(KeyRole.SPACE)
    private val SERIF = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true)

    // The green glass Enter of all five: light in its middle, deep green at its edge, glowing onto the deck.
    private const val GREEN_INK = 0xFF042E1C.toInt()
    private const val GREEN_EDGE = 0xEB005434.toInt()
    private val GREEN_KEY = KeyPalette(0xFF7ED2A4.toInt(), 0xFF1A965E.toInt(), GREEN_INK)

    /** The glass Enter's own effects, in its metal [bezel], with a green [edge] inside it, glowing [glow] onto the deck. */
    private fun greenGlass(
        bezel: CapEffect.Rim,
        edge: CapEffect.InnerLine,
        glow: Int = 0x8C3CE68C.toInt(),
        spreadDp: Float = 4f,
    ): List<CapEffect> = listOf(
        Dome(0xFFD6FFE4.toInt(), 0xFF1A965E.toInt(), x = 0.5f, y = 0.42f, radius = 0.64f, power = 1.3f, roles = ENTER),
        CapEffect.Gloss(alpha = 0.55f, share = 0.5f, insetDp = 2f, roles = ENTER),
        edge,
        bezel.copy(roles = ENTER),
        CapEffect.Halo(glow, spreadDp = spreadDp, roles = ENTER, under = true),
    )

    private fun greenEdge(insetDp: Float) = CapEffect.InnerLine(GREEN_EDGE, insetDp = insetDp, widthDp = 0.75f, roles = ENTER)

    /**
     * The mockups' framed Enter: a wider metal frame and the green line well inside it, in the glass, so the
     * frame reads as a frame and not as a green rim.
     */
    private const val FRAME_DP = 2.2f
    private const val FRAME_LINE_DP = 4f

    /** The strong, wide green light of the mockups' round and pill Enters, past their bezels. */
    private const val STRONG_GLOW = 0xDC3CF096.toInt()
    private const val STRONG_GLOW_DP = 8f

    // The metals: a light top, a middle and a dark lower band, as the mockups' rims.
    private val CHROME = CapEffect.Rim(0xFFFCFDFF.toInt(), 0xFFA8AEB8.toInt(), 0xFF565C66.toInt(), widthDp = 1.5f)
    private val GOLD = CapEffect.Rim(0xFFFFF2C0.toInt(), 0xFFECC060.toInt(), 0xFFC08A34.toInt(), widthDp = 1.6f)
    private val ROSE_GOLD = CapEffect.Rim(0xFFFFE4D6.toInt(), 0xFFE8A894.toInt(), 0xFF9C5C4E.toInt(), widthDp = 1.5f)

    // ---------------------------------------------------------------- Quilted leather on red silk

    private const val LEATHER_INK = 0xFFEEEEF2.toInt()
    private val LEATHER = KeyPalette(0xFF1C1C20.toInt(), 0xFF0A0A0C.toInt(), LEATHER_INK)

    val QUILTED_RED = Skin(
        id = "quilted_red",
        name = R.string.skin_quilted_red,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}quilted_red", name = "Quilted leather", dark = true,
            deck = 0xFF5A0812.toInt(),
            letter = LEATHER,
            function = LEATHER,
            accent = GREEN_KEY,
            hint = 0xFFB4B4BC.toInt(), stripText = LEATHER_INK, stripDivider = 0x50FFFFFF,
            popup = 0xFF242428.toInt(), popupText = LEATHER_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.167f,
        effects = KeyEffects(
            caps = greenGlass(CHROME.copy(widthDp = FRAME_DP), greenEdge(FRAME_LINE_DP)) + listOf(
                // Black leather pillows: a fine grain, a dark edge and a lit top, stitched round; the space bar and
                // 123 are quilted in diamonds.
                CapEffect.Texture(0xFF3C3C44.toInt(), scaleDp = 1.1f, amount = 0.4f, roles = NOT_ENTER),
                Quilt(crease = 0xE6000000.toInt(), light = 0x1EFFFFFF, stitch = 0xBE808086.toInt(), cellDp = 10f,
                    roles = setOf(KeyRole.SPACE, KeyRole.MODE)),
                CapEffect.FaceShade(0x12FFFFFF, 0x3C000000, roles = NOT_ENTER),
                CapEffect.Bevel(0x24FFFFFF, 0x78000000, widthDp = 1f, roles = NOT_ENTER),
                Stitch(0xE696969C.toInt(), shadow = 0x96000000.toInt(), insetDp = 2.2f, roles = NOT_ENTER),
            ),
        ),
        // Red satin in deep folds, darker at the edges; a dark shadow under each pillow. Its crests are a deep
        // rose, so the light strip and panel text keeps 4.5:1 on the brightest of them (DeckPanelColorsTest).
        deck = DeckLook(0xFF8A0C1C.toInt(), 0xFF500612.toInt(), DeckTexture.SILK, ink = 0xFFC04050.toInt(), scaleDp = 80f, amount = 1f, seed = 612,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.35f)),
            bed = KeyBed(light = 0xC81E0004.toInt(), blurDp = 2f, top = 0.1f, belowDp = 1.7f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Navy baroque

    private const val NAVY_INK = 0xFFF4D694.toInt()
    private val NAVY = KeyPalette(0xFF1E2C6C.toInt(), 0xFF080E32.toInt(), NAVY_INK)

    val NAVY_BAROQUE = Skin(
        id = "navy_baroque",
        name = R.string.skin_navy_baroque,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}navy_baroque", name = "Navy baroque", dark = true,
            deck = 0xFF0A1236.toInt(),
            letter = NAVY,
            function = NAVY,
            accent = GREEN_KEY,
            hint = 0xFFD2B678.toInt(), stripText = 0xFFF0D69C.toInt(), stripDivider = 0x64E2B662,
            popup = 0xFF16205A.toInt(), popupText = NAVY_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.135f,
        effects = KeyEffects(
            caps = greenGlass(GOLD.copy(widthDp = FRAME_DP), greenEdge(FRAME_LINE_DP)) + listOf(
                // Navy lacquer, light at the top and deep at the bottom, a soft gloss, a thin gold rim.
                CapEffect.FaceShade(0x14FFFFFF, 0xA0050A28.toInt(), roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.13f, share = 0.45f, insetDp = 1.5f, roles = NOT_ENTER),
                GOLD.copy(roles = NOT_ENTER),
            ),
            // Gold S-scrolls either side of the space bar's mark.
            decor = listOf(KeyDecor.Marks(SPACE, listOf(MarkKind.SCROLL), ink = 0xFFE2B662.toInt(), sizeDp = 19f, place = MarkPlace.FLANKS)),
        ),
        // Navy velvet: soft lighter blue in its pile, darker at the edges; a faint gold light under each key.
        deck = DeckLook(0xFF0E1842.toInt(), 0xFF040820.toInt(), DeckTexture.NOISE, ink = 0xFF3A52A8.toInt(), scaleDp = 45f, amount = 0.45f, seed = 612,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.4f)),
            glow = DeckGlow(0x3C4660C0, x = 0.5f, y = 0.45f, radius = 0.7f),
            bed = KeyBed(light = 0x36FFC460, blurDp = 3f, top = 0.1f, sideDp = 0.5f, belowDp = 1.5f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Ivory on emerald silk

    private const val IVORY_INK = 0xFF0A402A.toInt()
    private val IVORY = KeyPalette(0xFFFFFBEE.toInt(), 0xFFE6DABE.toInt(), IVORY_INK)

    val IVORY_EMERALD = Skin(
        id = "ivory_emerald",
        name = R.string.skin_ivory_emerald,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}ivory_emerald", name = "Ivory on emerald", dark = true,
            deck = 0xFF033A22.toInt(),
            letter = IVORY,
            function = IVORY,
            accent = GREEN_KEY,
            hint = 0xFF3C5A44.toInt(), stripText = 0xFFF6E6B8.toInt(), stripDivider = 0x64B08438,
            popup = 0xFFFFFBEE.toInt(), popupText = IVORY_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.135f,
        effects = KeyEffects(
            caps = greenGlass(GOLD.copy(widthDp = FRAME_DP), greenEdge(FRAME_LINE_DP)) + listOf(
                // Warm ivory with a faint grain, deeper toward the bottom, glossy, a fine line inside a thin gold rim.
                CapEffect.Texture(0xFF5A4A28.toInt(), scaleDp = 1f, amount = 0.1f, roles = NOT_ENTER),
                CapEffect.FaceShade(0x00FFFFFF, 0x8CE6DABE.toInt(), roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.27f, share = 0.45f, insetDp = 1.5f, roles = NOT_ENTER),
                CapEffect.InnerLine(0x5A785A28, insetDp = 1.6f, widthDp = 0.4f, roles = NOT_ENTER),
                GOLD.copy(roles = NOT_ENTER),
            ),
            // Gold rules with a small diamond either side of the space bar's mark.
            decor = listOf(KeyDecor.Marks(SPACE, listOf(MarkKind.RULE), ink = 0xFFB08438.toInt(), sizeDp = 60f, place = MarkPlace.FLANKS)),
        ),
        // Emerald satin in deep, broad folds, darker at the edges; a dark shadow under each key. Its crests are a
        // deep emerald, so the light strip and panel text and their softer notes keep 4.5:1 on the brightest of them (DeckPanelColorsTest).
        deck = DeckLook(0xFF023220.toInt(), 0xFF011C12.toInt(), DeckTexture.SILK, ink = 0xFF096A45.toInt(), scaleDp = 80f, amount = 1f, seed = 12,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.4f)),
            bed = KeyBed(light = 0xC8001408.toInt(), blurDp = 2f, top = 0.1f, belowDp = 1.7f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Mother-of-pearl and rose gold

    private const val PEARL_INK = 0xFF5C262E.toInt()
    private val PEARL = KeyPalette(0xFFF8F4F4.toInt(), 0xFFD8C6CA.toInt(), PEARL_INK)

    val PEARL_ROSE = Skin(
        id = "pearl_rose",
        name = R.string.skin_pearl_rose,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}pearl_rose", name = "Mother-of-pearl", dark = false,
            deck = 0xFFE2A8A6.toInt(),
            letter = PEARL,
            function = PEARL,
            accent = GREEN_KEY,
            hint = 0xFF7A4048.toInt(), stripText = 0xFF3C141A.toInt(), stripDivider = 0x649C5C4E,
            popup = 0xFFFFF6F4.toInt(), popupText = PEARL_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.CIRCLE,
        effects = KeyEffects(
            caps = listOf(
                // The Enter's halo of small stones, set in its wide rose-gold bezel.
                Pave(0xFFE6EAF2.toInt(), setting = 0xC86E3C32.toInt(), light = 0xE6FFFFFF.toInt(), insetDp = 2f, stepDp = 2.5f, radiusDp = 0.95f, roles = ENTER),
            ) + greenGlass(ROSE_GOLD, CapEffect.InnerLine(0xFFE0A08C.toInt(), insetDp = 2f, widthDp = 3f, roles = ENTER), STRONG_GLOW, STRONG_GLOW_DP) + listOf(
                // Mother-of-pearl: bright, lit from the top left, pastel blotches and a soft play of colors,
                // a highlight on its top, in a rose-gold ring.
                Dome(0xFFFFFFFF.toInt(), 0xFFE4D6DA.toInt(), x = 0.42f, y = 0.36f, radius = 0.75f, roles = NOT_ENTER),
                CapEffect.Texture(0xFFF4C4D6.toInt(), scaleDp = 4f, amount = 0.45f, roles = NOT_ENTER),
                CapEffect.Iridescent(edgeAlpha = 0.12f, midAlpha = 0.09f, perKey = true, edgeDp = 6f, fade = true, roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.47f, share = 0.34f, insetDp = 2.5f, roles = NOT_ENTER),
                CapEffect.InnerLine(0x46000000, insetDp = 0.75f, widthDp = 0.33f, roles = NOT_ENTER),
                // Under a Ц's, Щ's or Д's tail the ring is its light rose gold, so the dark tail reads on it (#598).
                ROSE_GOLD.copy(roles = NOT_ENTER, underTail = 0xFFFFE4D6.toInt()),
            ),
        ),
        // The Enter is a pill among the round keys, as the mockup's gem.
        outlines = mapOf(KeyRole.ENTER to KeyOutline.PILL),
        // Pink satin with soft folds; a rosy shadow under each pearl.
        deck = DeckLook(0xFFC48082.toInt(), 0xFFC48082.toInt(), DeckTexture.SILK, ink = 0xFFFFF2EE.toInt(), scaleDp = 50f, amount = 1f, seed = 21,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.2f)),
            bed = KeyBed(light = 0x966E2832.toInt(),blurDp = 2f, oval = true, top = 0.15f, belowDp = 2f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Watch dial

    private const val DIAL_INK = 0xFFF0F2F7.toInt()
    private val DIAL = KeyPalette(0xFF16286A.toInt(), 0xFF081032.toInt(), DIAL_INK)
    private val KNURL = Knurl(0x96282C36.toInt())

    val WATCH_DIAL = Skin(
        id = "watch_dial",
        name = R.string.skin_watch_dial,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}watch_dial", name = "Watch dial", dark = true,
            deck = 0xFF22262E.toInt(),
            letter = DIAL,
            function = DIAL,
            accent = GREEN_KEY,
            hint = 0xFFB4BED2.toInt(), stripText = DIAL_INK, stripDivider = 0x50D2D6DC,
            popup = 0xFF16286A.toInt(), popupText = DIAL_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.CIRCLE,
        effects = KeyEffects(
            caps = greenGlass(CHROME.copy(widthDp = 1.7f), CapEffect.InnerLine(0xC8003C1E.toInt(), insetDp = 0.85f, widthDp = 0.4f, roles = ENTER),
                STRONG_GLOW, STRONG_GLOW_DP) +
                listOf(
                    BalanceWheel(radius = 0.15f, roles = ENTER),
                    // Navy sunburst dials with hour marks, a dark line inside a knurled steel bezel.
                    Sunburst(0xFF081032.toInt(), 0xFF16286A.toInt(), 0xFF3656AC.toInt(), roles = NOT_ENTER),
                    HourMarks(0xD2D6DCE8.toInt(), insetDp = 1.7f, roles = NOT_ENTER),
                    CapEffect.InnerLine(0xA0000000.toInt(), insetDp = 0.85f, widthDp = 0.4f, roles = NOT_ENTER),
                    // Under a Ц's, Щ's or Д's tail the bezel is dark steel, so the white tail reads on it (#598).
                    CHROME.copy(widthDp = 1.7f, roles = NOT_ENTER, underTail = 0xFF3A404C.toInt()),
                    KNURL,
                ),
        ),
        // The Enter is a pill dial among the round ones.
        outlines = mapOf(KeyRole.ENTER to KeyOutline.PILL),
        // Dark brushed steel, darker at the edges; a deep shadow under each dial.
        deck = DeckLook(0xFF262A34.toInt(), 0xFF1A1E26.toInt(), DeckTexture.BRUSHED, ink = 0xFF4A505E.toInt(), scaleDp = 1.5f, amount = 0.8f, seed = 19,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.4f)),
            bed = KeyBed(light = 0xBE000000.toInt(), blurDp = 2f, oval = true, top = 0.15f, belowDp = 2f)),
        font = SERIF,
    )

    val ALL: List<Skin> = listOf(QUILTED_RED, NAVY_BAROQUE, IVORY_EMERALD, PEARL_ROSE, WATCH_DIAL)
}
