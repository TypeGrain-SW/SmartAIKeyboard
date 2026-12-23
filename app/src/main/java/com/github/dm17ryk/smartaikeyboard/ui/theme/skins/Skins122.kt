package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The bubble skins of #122: Pastel bubbles, Soap bubbles and Sculpted rows, after their mockups. Colors are the
 * mockups' own; where a white legend on a light Enter would fall under 4.5:1, the legend is the dark ink of
 * the other keys instead (see SkinsTest).
 */
internal object Skins122 {
    private const val COLLECTION = "Skins"

    /** The pastel bubbles' legend: a deep plum. */
    private const val PLUM = 0xFF4A384E.toInt()

    /** A pastel face whose side (the tinted shadow under the bubble) is the same color a little deeper. */
    private fun pastel(top: Int, side: Int) = KeyPalette(top, side, PLUM)

    /** The mockup's six pastels: mint, peach, lilac, sky, lemon and rose. */
    private val PASTELS = listOf(
        pastel(0xFFAAE2CC.toInt(), 0xFF84B09F.toInt()),
        pastel(0xFFFFCEB2.toInt(), 0xFFC6A08A.toInt()),
        pastel(0xFFD2C0F4.toInt(), 0xFFA395BE.toInt()),
        pastel(0xFFB4D6FA.toInt(), 0xFF8CA6C3.toInt()),
        pastel(0xFFFFECA0.toInt(), 0xFFC6B87C.toInt()),
        pastel(0xFFFFBED2.toInt(), 0xFFC694A3.toInt()),
    )
    private val PASTEL_GREY = pastel(0xFFC4C8D6.toInt(), 0xFF999CA7.toInt())

    val PASTEL = Skin(
        id = "bubble_pastel",
        name = R.string.skin_bubble_pastel,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}bubble_pastel", name = "Pastel bubbles", dark = false,
            deck = 0xFFF7EFE9.toInt(),
            letter = PASTELS[0],
            function = PASTEL_GREY,
            // The mockup's white arrow is 2.3:1 on its pink: the plum of the other keys instead.
            accent = pastel(0xFFFF8096.toInt(), 0xFFC76475.toInt()).copy(legend = 0xFF341E38.toInt()),
            hint = 0xFF5E4A62.toInt(), stripText = 0xFF5A465A.toInt(), stripDivider = 0xFFDCC8D2.toInt(),
            popup = 0xFFFFFFFF.toInt(), popupText = PLUM,
            collection = COLLECTION,
            letters = PASTELS, spread = KeyboardTheme.Spread.SCATTER,
            roles = mapOf(KeyRole.PUNCT to PASTEL_GREY),
        ),
        shape = KeyShape.PILL,
        corner = 0.354f,
        effects = KeyEffects(caps = listOf(
            // A jelly pill: the bright oval highlight on its top, the face deepening toward its bottom edge,
            // and its soft moulded edge.
            CapEffect.Gloss(alpha = 0.95f, share = 0.42f, insetDp = 5f),
            // On a large key its light reaches a little further down, where the letters' feet (Д) stand (#669).
            CapEffect.FaceShade(top = 0x1EFFFFFF, bottom = 0x2A3C1E46, largeSpan = PASTEL_LARGE_SPAN),
            CapEffect.Bevel(light = 0x5AFFFFFF, dark = 0x28000000, widthDp = 1f),
        )),
        deck = DeckLook(0xFFFCF6F0.toInt(), 0xFFF2E8E2.toInt()),
        font = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD),
    )

    /** How far down a large pastel key's face shade runs, in its face's heights ([CapEffect.FaceShade.largeSpan], #669). */
    private const val PASTEL_LARGE_SPAN = 1.07f

    private val SOAP_FACE =KeyPalette(0xFF32286E.toInt(), 0xFF141032.toInt(), 0xFFFFFFFF.toInt())

    /** The keys that type a character, whose legend the bubble's clearer middle sets off (#598). */
    private val LEGEND_KEYS = setOf(KeyRole.LETTER, KeyRole.DIGIT, KeyRole.PUNCT)

    /**
     * How far a legend's shade reaches round the letters' box when they outgrow it ([CapEffect.Spot.legendReach],
     * #598): the box's corners on the shade's full-strength core, inside its soft edge.
     */
    const val LEGEND_SHADE_REACH = 2.2f

    val SOAP = Skin(
        id = "bubble_soap",
        name = R.string.skin_bubble_soap,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}bubble_soap", name = "Soap bubbles", dark = true,
            deck = 0xFF1B1A48.toInt(),
            letter = SOAP_FACE,
            function = SOAP_FACE,
            accent = SOAP_FACE,
            hint = 0xFFC8C0F0.toInt(), stripText = 0xFFE6E2FF.toInt(), stripDivider = 0x46B4AAFF,
            popup = 0xFF3A3080.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.OVAL_PILL,
        effects = KeyEffects(caps = listOf(
            // A jelly-candy bubble: a translucent body filled by a rainbow film from its rim into the middle, a
            // soft sheen on its top, a thin white rim, a bold highlight arc and a dot, and a soft glow round it.
            CapEffect.Translucent(alpha = 0.5f, gloss = false),
            CapEffect.Iridescent(edgeAlpha = 0.85f, midAlpha = 0.14f, perKey = true, edgeDp = 9f, fade = true),
            CapEffect.Gloss(alpha = 0.22f, share = 0.5f, insetDp = 3f),
            // The bubble clearer in its middle, where the white legend lies: the film there is dimmed (#598). Under a
            // large key's larger, lower letters (a capital lower still) it reaches them all.
            CapEffect.Spot(0x8C141032.toInt(), widthDp = 26f, heightDp = 26f, softDp = 3f, roles = LEGEND_KEYS, middle = true,
                legendReach = LEGEND_SHADE_REACH),
            CapEffect.Spot(0x8C141032.toInt(), widthDp = 37f, heightDp = 22f, softDp = 3f, roles = setOf(KeyRole.MODE), middle = true,
                legendReach = LEGEND_SHADE_REACH),
            CapEffect.Rim(0x8CFFFFFF.toInt(), 0x50FFFFFF, 0x6EFFFFFF, widthDp = 0.6f),
            // The dot low on the right, past a large key's larger letters (#598).
            CapEffect.Glint(arcFrom = 195f, arcTo = 262f, arcDp = 1.6f, dotX = 0.79f, dotY = 0.85f, dotDp = 2.8f),
            CapEffect.Halo(color = 0x5AB4A0FF, spreadDp = 2.5f),
        )),
        // The blue-violet gradient with soft lighter clouds drifting in it.
        deck = DeckLook(0xFF281E5A.toInt(), 0xFF0E1436.toInt(), DeckTexture.NOISE, ink = 0xFF6E5CC8.toInt(), scaleDp = 40f, amount = 0.22f, seed = 122),
        font = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD),
    )

    private const val CREAM_INK = 0xFF3C3630.toInt()
    private val SCULPT_GREY = KeyPalette(0xFF61636D.toInt(), 0xFF393B42.toInt(), 0xFFFAFAFC.toInt())

    /**
     * The mockup's row profile: the room above the face and the cap's front below it, per row from the top (in
     * px of its 128 px tall keys), so the top row's face sits high and the bottom row's low.
     */
    private val TILTED_ROWS = CapSculpt(
        side = 6f / 128f,
        tops = listOf(2f, 4f, 7f, 10f, 12f).map { it / 128f },
        lips = listOf(26f, 19f, 13f, 10f, 8f).map { it / 128f },
    )

    val SCULPTED = Skin(
        id = "bubble_sculpted",
        name = R.string.skin_bubble_sculpted,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}bubble_sculpted", name = "Sculpted rows", dark = true,
            deck = 0xFF3A3D44.toInt(),
            letter = KeyPalette(0xFFF6F0DE.toInt(), 0xFFC9BEA8.toInt(), CREAM_INK),
            function = SCULPT_GREY,
            // The mockup's white arrow is 2.2:1 on its coral: the cream keys' dark ink instead.
            accent = KeyPalette(0xFFF6826B.toInt(), 0xFFC3503F.toInt(), 0xFF302824.toInt()),
            hint = 0xFF6A6052.toInt(), stripText = 0xFFF0ECE4.toInt(), stripDivider = 0xFF6E7078.toInt(),
            popup = 0xFF55575F.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
            roles = mapOf(KeyRole.PUNCT to SCULPT_GREY),
        ),
        shape = KeyShape.CHICLET,
        corner = 0.185f,
        sculpt = TILTED_ROWS,
        effects = KeyEffects(caps = listOf(CapEffect.FaceShade(top = 0x14FFFFFF, bottom = 0x14000000))),
        deck = DeckLook(0xFF464A52.toInt(), 0xFF2E3036.toInt()),
        font = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD),
    )

    val ALL: List<Skin> = listOf(PASTEL, SOAP, SCULPTED)
}
