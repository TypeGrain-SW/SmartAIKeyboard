package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The beauty skins of #613: Eyeshadow palette, Aqua gel, Pearl and caramel and Perfume glass, after their
 * mockups (sizes in docs/skins.md). Generic materials only: powder pans, gel, pearls, faceted glass, no
 * brands or real products. All four share one sign: a glowing green glass Enter. The flat keys stand on a
 * soft shadow the deck draws under them; the legends are capitals, deep enough for 4.5:1 on every face
 * (see SkinsTest).
 */
internal object Skins613 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val LETTERS = setOf(KeyRole.LETTER, KeyRole.DIGIT)
    /** The keys the pearl skin draws in its warmer pearl: function keys and punctuation. */
    private val MODS = setOf(KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI, KeyRole.PUNCT)
    private val SERIF = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true)

    // The green glass Enter of all four: light in its middle, deep green at its edge, glowing onto the deck.
    // Its palette's top is the glass halfway out, so its dark green legend keeps 4.5:1 there too.
    private const val GREEN_INK = 0xFF042E1C.toInt()
    private const val GREEN_EDGE = 0xEB005434.toInt()
    private val GREEN_KEY = KeyPalette(0xFF7ED2A4.toInt(), 0xFF1A965E.toInt(), GREEN_INK)

    /** The glass Enter's own effects, with [rim] round it (its bezel, or its own green edge). */
    private fun greenGlass(rim: CapEffect.Rim, inner: CapEffect.InnerLine): List<CapEffect> = listOf(
        Dome(0xFFD6FFE4.toInt(), 0xFF1A965E.toInt(), x = 0.5f, y = 0.42f, radius = 0.64f, power = 1.3f, roles = ENTER),
        CapEffect.Gloss(alpha = 0.55f, share = 0.5f, insetDp = 2f, roles = ENTER),
        inner,
        rim,
        ENTER_GLOW,
    )

    /** The green Enter's light, strong and wide as the mockups': it shows past the rim, on the deck round the key. */
    private val ENTER_GLOW = CapEffect.Halo(0xD23CF096.toInt(), spreadDp = 7f, roles = ENTER, under = true)

    /** The mockups' framed Enter: a dark green line in the glass, well inside the metal rim. */
    private val GREEN_FRAME_LINE = CapEffect.InnerLine(GREEN_EDGE, insetDp = 3.5f, widthDp = 0.75f, roles = ENTER)

    private val GREEN_EDGE_RIM = CapEffect.Rim(GREEN_EDGE, GREEN_EDGE, GREEN_EDGE, widthDp = 0.75f, roles = ENTER)
    private val GREEN_LIGHT_LINE = CapEffect.InnerLine(0x6EEBFFF1, insetDp = 1.3f, widthDp = 0.5f, roles = ENTER)

    // ---------------------------------------------------------------- Eyeshadow palette

    private const val PALETTE_INK = 0xFF3E1426.toInt()
    /** The pans: rose, peach, champagne, mauve and nude powders, scattered over the letters. */
    private val PANS = listOf(
        0xFFEEBAB4 to 0xFFCA9E99, 0xFFF2CAAC to 0xFFCEAC92, 0xFFEAD6C0 to 0xFFC7B6A3, 0xFFD8A4AE to 0xFFB88B94,
        0xFFE0BCA4 to 0xFFBEA08B, 0xFFF2D8D0 to 0xFFCEB8B1, 0xFFD2AA9C to 0xFFB39185, 0xFFE8B29A to 0xFFC59783,
    ).map { (top, side) -> KeyPalette(top.toInt(), side.toInt(), PALETTE_INK) }
    private val PALETTE_MOD = KeyPalette(0xFFF6E6E2.toInt(), 0xFFD1C3C0.toInt(), PALETTE_INK)
    private val ROSE_GOLD = CapEffect.Rim(0xFFFFE4D6.toInt(), 0xFFE09882.toInt(), 0xFF9E5A4C.toInt(), widthDp = 2f)

    val EYESHADOW_PALETTE = Skin(
        id = "eyeshadow_palette",
        name = R.string.skin_eyeshadow_palette,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}eyeshadow_palette", name = "Eyeshadow palette", dark = false,
            deck = 0xFFECCAC6.toInt(),
            letter = PANS[0],
            function = PALETTE_MOD,
            accent = GREEN_KEY,
            hint = 0xFF5A2A3A.toInt(), stripText = 0xFF683446.toInt(), stripDivider = 0x5A9E5A4C,
            popup = 0xFFF6E6E2.toInt(), popupText = PALETTE_INK,
            collection = COLLECTION,
            letters = PANS,
            spread = KeyboardTheme.Spread.SCATTER,
            roles = mapOf(
                KeyRole.PUNCT to PALETTE_MOD,
                KeyRole.SPACE to KeyPalette(0xFFF0D2D0.toInt(), 0xFFCCB3B1.toInt(), PALETTE_INK),
            ),
        ),
        shape = KeyShape.FLAT,
        corner = 0.185f,
        effects = KeyEffects(
            caps = greenGlass(ROSE_GOLD.copy(roles = ENTER), GREEN_FRAME_LINE) +
                listOf(
                    // Pressed powder: a shell's ridges fanning up from the bottom, a shimmer, a soft top light.
                    ShellFan(0x28FFFFFF, 0x0A501E1E, roles = LETTERS),
                    Shimmer(0x96FFFFFF.toInt(), count = 18, sizeDp = 0.5f, roles = LETTERS),
                    CapEffect.FaceShade(0x1EFFFFFF, 0x08000000, roles = NOT_ENTER),
                    CapEffect.Gloss(alpha = 0.07f, share = 0.46f, insetDp = 2.3f, roles = NOT_ENTER),
                    CapEffect.InnerLine(0x6E6E3232, insetDp = 1.3f, widthDp = 0.4f, roles = NOT_ENTER),
                    ROSE_GOLD.copy(roles = NOT_ENTER),
                ),
        ),
        // A blush deck with soft lacquer sheens, darker at its edges; every pan casts a soft rosy shadow.
        deck = DeckLook(0xFFF6DAD6.toInt(), 0xFFE2B8B4.toInt(), DeckTexture.GRADIENT,
            layers = listOf(
                DeckLayer(DeckTexture.SHEEN, 0xFFFFFFFF.toInt(), scaleDp = 12f, amount = 0.16f, seed = 613),
                DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.2f),
            ),
            bed = KeyBed(light = 0x6E783232, blurDp = 1.7f, top = 0.05f, belowDp = 1.3f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Aqua gel

    private const val AQUA_INK = 0xFF083E4C.toInt()
    private val AQUA_KEY = KeyPalette(0xFFD6F4FA.toInt(), 0xFF96D6E2.toInt(), AQUA_INK)

    val AQUA_GEL = Skin(
        id = "aqua_gel",
        name = R.string.skin_aqua_gel,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}aqua_gel", name = "Aqua gel", dark = false,
            deck = 0xFFAADCE6.toInt(),
            letter = AQUA_KEY,
            function = AQUA_KEY,
            accent = GREEN_KEY,
            // Deep enough to read through the gel over the deck's darkest drop and the key's shadow (SkinsTest).
            hint = 0xFF0A4C5C.toInt(), stripText = AQUA_INK, stripDivider = 0x6428828C,
            popup = 0xFFE6F8FC.toInt(), popupText = AQUA_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.185f,
        effects = KeyEffects(
            caps = listOf(
                // The Enter's drops first: [CapLook.cap] takes the first of a kind for a key. It has no
                // long-press symbol, so its drops may sit in its top right corner too.
                Drops(count = 7, chance = 1f, minDp = 1f, maxDp = 2.2f, body = 0x28FFFFFF, shadow = 0x3C000000, clearCorner = false, roles = ENTER),
            ) + greenGlass(GREEN_EDGE_RIM, GREEN_LIGHT_LINE) + listOf(
                // Frosted gel: see-through, thick at the edge (a bright lip above, a deeper band below), glossy.
                CapEffect.Translucent(alpha = 0.6f, gloss = false, roles = NOT_ENTER),
                CapEffect.FaceShade(0x28FFFFFF, 0x0A146E82, roles = NOT_ENTER),
                CapEffect.Bevel(0x8CFFFFFF.toInt(), 0x6428A0B0, widthDp = 1.4f, roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.43f, share = 0.42f, insetDp = 1.7f, roles = NOT_ENTER),
                CapEffect.Rim(0xDCFFFFFF.toInt(), 0xC8FFFFFF.toInt(), 0x96FFFFFF.toInt(), widthDp = 0.55f, roles = NOT_ENTER),
                Drops(count = 2, chance = 0.35f, minDp = 1f, maxDp = 2.5f, body = 0x22FFFFFF, shadow = 0x37000000, roles = NOT_ENTER),
            ),
        ),
        // Light water: a bright patch at the top left, rippling caustics and a few drops; a soft teal shadow under each key.
        deck = DeckLook(0xFFD4F0F6.toInt(), 0xFF80C6D6.toInt(), DeckTexture.CAUSTICS, ink = 0xFFFFFFFF.toInt(), scaleDp = 23f, amount = 0.47f, seed = 31,
            layers = listOf(DeckLayer(DeckTexture.DROPS, 0xFFFFFFFF.toInt(), scaleDp = 2.5f, amount = 1f, seed = 17)),
            glow = DeckGlow(0x5AFFFFFF, x = 0.3f, y = 0.15f, radius = 0.7f),
            bed = KeyBed(light = 0x50146E82, blurDp = 2.3f, top = 0.1f, belowDp = 2f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.MEDIUM, uppercase = true),
    )

    // ---------------------------------------------------------------- Pearl and caramel

    private const val PEARL_INK = 0xFF422210.toInt()
    // The tops are the pearls halfway out, where the legends sit; their domes draw the light pearl over them.
    private val PEARL_KEY = KeyPalette(0xFFF0E9E0.toInt(), 0xFFE0D4C6.toInt(), PEARL_INK)
    private val PEARL_MOD = KeyPalette(0xFFE9DAC4.toInt(), 0xFFD6C2A6.toInt(), PEARL_INK)
    private val GOLD_RIM = CapEffect.Rim(0xFFFFEEB0.toInt(), 0xFFDEAA4C.toInt(), 0xFF926020.toInt(), widthDp = 1.8f)

    val PEARL_CARAMEL = Skin(
        id = "pearl_caramel",
        name = R.string.skin_pearl_caramel,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}pearl_caramel", name = "Pearl and caramel", dark = true,
            deck = 0xFF56280E.toInt(),
            letter = PEARL_KEY,
            function = PEARL_MOD,
            accent = GREEN_KEY,
            hint = 0xFF5A3418.toInt(), stripText = 0xFFFAE8C8.toInt(), stripDivider = 0x64DEAA4C,
            popup = 0xFF3C2210.toInt(), popupText = 0xFFFAE8C8.toInt(),
            collection = COLLECTION,
            roles = mapOf(KeyRole.PUNCT to PEARL_MOD),
        ),
        shape = KeyShape.FLAT,
        corner = 0.23f,
        effects = KeyEffects(
            caps = listOf(
                // A drop of caramel on the Enter's lower left.
                Drops(x = 0.18f, y = 0.6f, minDp = 5f, maxDp = 5f, body = 0xF0C8862A.toInt(), rim = 0x8C643200.toInt(),
                    shadow = 0x6E281400, light = 0xF0FFF4D2.toInt(), roles = ENTER),
            ) + greenGlass(GOLD_RIM.copy(widthDp = 2.2f, roles = ENTER), GREEN_FRAME_LINE) + listOf(
                // Glossy pearls, lit from the top left, a faint rainbow round the edge and warm light below.
                Dome(0xFFFCF2E2.toInt(), 0xFFD6C2A6.toInt(), x = 0.36f, y = 0.26f, radius = 0.9f, power = 1.1f, roles = MODS),
                Dome(0xFFFFFEFA.toInt(), 0xFFE0D4C6.toInt(), x = 0.36f, y = 0.26f, radius = 0.9f, power = 1.1f, roles = NOT_ENTER),
                CapEffect.Iridescent(edgeAlpha = 0.3f, midAlpha = 0f, turn = 0.15f, edgeDp = 6f, fade = true, roles = NOT_ENTER),
                CapEffect.Spot(0x6EFFD6B0, widthDp = 20f, heightDp = 22f, softDp = 10f, liftDp = 0f, roles = NOT_ENTER),
                CapEffect.Gloss(alpha = 0.37f, share = 0.46f, insetDp = 2f, roles = NOT_ENTER),
                CapEffect.InnerLine(0x78966E3C, insetDp = 1f, widthDp = 0.4f, roles = NOT_ENTER),
                GOLD_RIM.copy(roles = NOT_ENTER),
            ),
        ),
        // Caramel silk in flowing folds, darker at the edges; a deep shadow under each pearl. Its crests are
        // soft caramel, as the mockup's folds, so the panels' light text reads on the brightest of them.
        deck = DeckLook(0xFF200E06.toInt(), 0xFF200E06.toInt(), DeckTexture.SILK, ink = 0xFF865E38.toInt(), scaleDp = 100f, amount = 1f, seed = 61,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.47f)),
            bed = KeyBed(light = 0xBE140800.toInt(), blurDp = 2.3f, top = 0.1f, belowDp = 2f)),
        font = SERIF,
    )

    // ---------------------------------------------------------------- Perfume glass

    private const val PERFUME_INK = 0xFF462606.toInt()
    // The top is the golden liquid the legend sits on.
    private val PERFUME_KEY = KeyPalette(0xFFEBC77E.toInt(), 0xFFD6B880.toInt(), PERFUME_INK)
    private val AMBER_GLASS = GlassBlock(
        top = 0xFFFFFEF8.toInt(), left = 0xFFFAF4E2.toInt(), right = 0xFFE8D6B0.toInt(), bottom = 0xFFD6B880.toInt(),
        clearTop = 0xFFFDF8EA.toInt(), clearBottom = 0xFFFAF0D6.toInt(), liquidTop = 0xFFF6DEA0.toInt(), liquidBottom = 0xFFE0B05C.toInt(),
        edge = 0xFFAA7832.toInt(), line = 0xFFD6A856.toInt(), caustic = 0xFFFFECAA.toInt(), roles = NOT_ENTER,
    )
    private val GREEN_GLASS = GlassBlock(
        top = 0xFFECFFF4.toInt(), left = 0xFFC4F4D8.toInt(), right = 0xFF6EC896.toInt(), bottom = 0xFF329664.toInt(),
        clearTop = 0xFFE2FFEE.toInt(), clearBottom = 0xFFCEF8E0.toInt(), liquidTop = 0xFFA0ECC0.toInt(), liquidBottom = 0xFF54C68C.toInt(),
        edge = 0xFF00603A.toInt(), line = 0xFF3CAA6E.toInt(), caustic = 0xFFD2FFE2.toInt(), roles = ENTER,
    )

    val PERFUME_GLASS = Skin(
        id = "perfume_glass",
        name = R.string.skin_perfume_glass,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}perfume_glass", name = "Perfume glass", dark = false,
            deck = 0xFFF1DCB7.toInt(),
            letter = PERFUME_KEY,
            function = PERFUME_KEY,
            accent = GREEN_KEY,
            hint = 0xFF5A3410.toInt(), stripText = 0xFF54320E.toInt(), stripDivider = 0x64AA7832,
            popup = 0xFFFFF6E6.toInt(), popupText = PERFUME_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.14f,
        effects = KeyEffects(
            caps = listOf(
                // Faceted glass blocks of golden liquid; the Enter's is green, glowing onto the deck.
                GREEN_GLASS,
                ENTER_GLOW,
                AMBER_GLASS,
            ),
        ),
        // Warm sunlight: brightest at the top right, with soft sheens and flecks of light; each block stands
        // on a short gold stem and casts a faint shadow.
        deck = DeckLook(0xFFFCF0D8.toInt(), 0xFFE6C898.toInt(), DeckTexture.GRADIENT,
            layers = listOf(
                DeckLayer(DeckTexture.SHEEN, 0xFFFFFFFF.toInt(), scaleDp = 10f, amount = 0.14f, seed = 83),
                DeckLayer(DeckTexture.CAUSTICS, 0xFFFFF4C8.toInt(), scaleDp = 15f, amount = 0.59f, seed = 83),
            ),
            glow = DeckGlow(0x96FFFAE2.toInt(), x = 0.85f, y = 0f, radius = 0.9f),
            bed = KeyBed(light = 0x3C784C14, blurDp = 2f, top = 0.1f, belowDp = 4f, stem = 0xFFE6B456.toInt(), stemDp = 8.7f, stemBelowDp = 2f)),
        font = SERIF,
    )

    val ALL: List<Skin> = listOf(EYESHADOW_PALETTE, AQUA_GEL, PEARL_CARAMEL, PERFUME_GLASS)
}
