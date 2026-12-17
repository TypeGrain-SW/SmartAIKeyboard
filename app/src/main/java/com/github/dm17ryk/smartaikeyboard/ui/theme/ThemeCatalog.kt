package com.github.dm17ryk.smartaikeyboard.ui.theme

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme.Spread
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors.hsl
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors.key
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors.rgb

/**
 * Our theme collections. Each theme is a few anchor colors; sides, legends, hints, the strip and
 * the popup are derived so every text stays readable (KeyboardThemeTest checks all of them).
 * The other side of each theme, for the light or dark mode (#311), is in [ThemeSides].
 */
object ThemeCatalog {

    /**
     * Builds a theme from anchor colors. [letters] are extra letter tops (or palettes) spread by [spread].
     * Light or dark follows the [deck].
     */
    internal fun theme(
        id: String, name: String, collection: String,
        deck: Long, letter: Long, function: Long, accent: Long,
        letterLegend: Long? = null, functionLegend: Long? = null, accentLegend: Long? = null,
        letters: List<KeyPalette> = emptyList(), spread: Spread = Spread.ROWS, morph: Boolean = false,
        metal: Metal = Metal.CHROME, skin: ThemeSkin? = null,
    ): KeyboardTheme {
        val deckColor = rgb(deck)
        val l = key(rgb(letter), letterLegend?.let(::rgb))
        val dark = !ThemeColors.isLight(deckColor)
        val popup = if (dark) ThemeColors.lighten(l.top, 0.12f) else ThemeColors.lighten(l.top, 0.7f)
        return KeyboardTheme(
            id = id, name = name, dark = dark, deck = deckColor,
            letter = l,
            function = key(rgb(function), functionLegend?.let(::rgb)),
            accent = key(rgb(accent), accentLegend?.let(::rgb)),
            hint = ThemeColors.hintOn(l.top, l.legend),
            stripText = ThemeColors.legendOn(deckColor),
            popup = popup, popupText = ThemeColors.legendOn(popup),
            collection = collection, letters = letters, spread = spread, morph = morph,
            metal = metal, skin = skin,
        )
    }

    internal fun tops(vararg c: Long) = c.map { key(rgb(it)) }

    /** A theme of one hue: its id, name, hue (degrees) and saturation. */
    private class Hue(val id: String, val name: String, val hue: Float, val sat: Float = 0.62f)

    /** One hue for the whole keyboard: mid-tone keys on a deep deck, the palest tone on Enter. */
    private fun mono(h: Hue) = KeyboardTheme(
        id = h.id, name = h.name, dark = true,
        deck = hsl(h.hue, h.sat * 0.55f, 0.24f),
        letter = key(hsl(h.hue, h.sat, 0.58f)),
        function = key(hsl(h.hue, h.sat * 0.8f, 0.42f)),
        accent = key(hsl(h.hue, h.sat, 0.82f)),
        hint = 0, stripText = 0, popup = 0, popupText = 0, collection = "Monocolor",
    ).let { finish(it) }

    /**
     * The light side of [mono] (#311): the same hue, still one color everywhere, but light keys on a
     * pale deck, deeper function keys, and the deepest tone on Enter (the dark side's palest).
     */
    private fun monoLight(h: Hue) = KeyboardTheme(
        id = h.id, name = h.name, dark = false,
        deck = hsl(h.hue, h.sat * 0.55f, 0.86f),
        letter = key(hsl(h.hue, h.sat, 0.74f), sideDarken = 0.18f),
        function = key(hsl(h.hue, h.sat * 0.8f, 0.62f), sideDarken = 0.2f),
        accent = key(hsl(h.hue, h.sat, 0.3f)),
        hint = 0, stripText = 0, popup = 0, popupText = 0, collection = "Monocolor",
    ).let { finish(it) }

    /** Soft pastel keys on a light deck. */
    private fun pastel(h: Hue) = KeyboardTheme(
        id = h.id, name = h.name, dark = false,
        deck = hsl(h.hue, 0.45f, 0.86f),
        letter = key(hsl(h.hue, 0.6f, 0.95f), sideDarken = 0.12f),
        function = key(hsl(h.hue, 0.42f, 0.8f), sideDarken = 0.15f),
        accent = key(hsl(h.hue, 0.5f, 0.42f)),
        hint = 0, stripText = 0, popup = 0, popupText = 0, collection = "Pastel",
    ).let { finish(it) }

    /**
     * The dark side of [pastel] (#311): the pastel turns into the legends and Enter, on keys of a deep,
     * quiet tone of the same hue.
     */
    private fun pastelDark(h: Hue) = KeyboardTheme(
        id = h.id, name = h.name, dark = true,
        deck = hsl(h.hue, 0.22f, 0.12f),
        letter = key(hsl(h.hue, 0.2f, 0.22f), legend = hsl(h.hue, 0.6f, 0.9f)),
        function = key(hsl(h.hue, 0.18f, 0.17f), legend = hsl(h.hue, 0.45f, 0.8f)),
        accent = key(hsl(h.hue, 0.5f, 0.76f)),
        hint = 0, stripText = 0, popup = 0, popupText = 0, collection = "Pastel",
    ).let { finish(it) }

    /** Derives the text colors of a theme built from palettes. */
    private fun finish(t: KeyboardTheme): KeyboardTheme {
        val popup = if (ThemeColors.isLight(t.deck)) ThemeColors.lighten(t.letter.top, 0.7f) else ThemeColors.lighten(t.letter.top, 0.12f)
        return t.copy(
            dark = !ThemeColors.isLight(t.deck),
            hint = ThemeColors.hintOn(t.letter.top, t.letter.legend),
            stripText = ThemeColors.legendOn(t.deck),
            popup = popup, popupText = ThemeColors.legendOn(popup),
        )
    }

    /** Two tones: a calm key color with a metal or ember accent. */
    private val SIGNATURE = listOf(
        theme("ivory_brass", "Ivory & Brass", "Signature", 0xE9E4DA, 0xF8F5EE, 0xDCD5C8, 0xB8893B),
        theme("slate_bronze", "Slate & Bronze", "Signature", 0x1E2024, 0x34373D, 0x2A2C31, 0xC0763A),
        theme("jet_steel", "Jet & Steel", "Signature", 0x0C0D10, 0x22252B, 0x1A1C21, 0x8FA3B8),
        theme("porcelain_cobalt", "Porcelain & Cobalt", "Signature", 0xE3E6EC, 0xF6F7FA, 0xCDD3DE, 0x3557C4),
        theme("ember", "Ember", "Signature", 0x121112, 0x252326, 0x1C1B1D, 0xF05A1A),
        theme("rosewood", "Rosewood", "Signature", 0xEFE3E5, 0xFBF6F7, 0xE2CDD1, 0xC24D6B),
        theme("moss", "Moss", "Signature", 0xDDE3D4, 0xF1F4EC, 0xB9C6A8, 0x4E6B3A),
        theme("tide", "Tide", "Signature", 0x182430, 0x24384A, 0x1E2E3D, 0xF06FA4),
    )

    private val MONO_HUES = listOf(
        Hue("ruby", "Ruby", 350f), Hue("coral", "Coral", 10f), Hue("tangerine", "Tangerine", 27f),
        Hue("honey", "Honey", 42f), Hue("lime", "Lime", 82f, 0.55f), Hue("fern", "Fern", 132f, 0.45f),
        Hue("jade", "Jade", 162f, 0.5f), Hue("lagoon", "Lagoon", 186f, 0.55f), Hue("azure", "Azure", 204f),
        Hue("cobalt", "Cobalt", 224f), Hue("iris", "Iris", 252f, 0.55f), Hue("grape", "Grape", 280f, 0.5f),
        Hue("orchid", "Orchid", 305f, 0.5f), Hue("flamingo", "Flamingo", 333f),
    )

    private val PASTEL_HUES = listOf(
        Hue("bubblegum", "Bubblegum", 330f), Hue("lavender", "Lavender", 262f), Hue("peach", "Peach", 20f),
        Hue("mint", "Mint", 150f), Hue("sky", "Sky", 200f), Hue("butter", "Butter", 48f),
    )

    private val MONOCOLOR = MONO_HUES.map(::mono)

    private val PASTEL = PASTEL_HUES.map(::pastel)

    /** The other sides of the Monocolor and Pastel themes, made by the same rule for every hue (#311). */
    internal val GENERATED_SIDES: List<KeyboardTheme> = MONO_HUES.map(::monoLight) + PASTEL_HUES.map(::pastelDark)

    private val MULTICOLOR = listOf(
        theme("candy", "Candy", "Multicolor", 0xF3EEE6, 0xFBF8F3, 0xE2DCD2, 0x3B6FB6,
            letters = tops(0xF7A8B8, 0xF9D56E, 0x9CC9F0, 0xA8DDB5)),
        theme("fiesta", "Fiesta", "Multicolor", 0x22223B, 0x3A3A55, 0x3A3A55, 0xF4A261,
            letters = tops(0xE63946, 0xF4A261, 0x2A9D8F, 0x457B9D)),
        theme("dusk", "Dusk", "Multicolor", 0x2B1B3D, 0x463458, 0x463458, 0xFFD166,
            letters = tops(0xFFD166, 0xF79D65, 0xEF6F6C, 0xB56576)),
        theme("reef", "Reef", "Multicolor", 0x0B3C49, 0x12505F, 0x12505F, 0xF2C14E,
            letters = tops(0x9AE3D8, 0x5CC8C2, 0x2FA4A9, 0x1B7F8C)),
        theme("grove", "Grove", "Multicolor", 0x1F2A1C, 0x2E3B2A, 0x2E3B2A, 0xD98E3D,
            letters = tops(0xC9D6A3, 0x9DBF7A, 0x6E9B5A, 0x4E7448)),
        theme("neon", "Neon", "Multicolor", 0x0A0A12, 0x151525, 0x101020, 0xFF2BD6,
            letters = listOf(0x39FF14L, 0x00E5FFL, 0xFF2BD6L, 0xFFE600L).map { key(rgb(0x151525), rgb(it)) }),
    )

    private val GRADIENT = listOf(
        theme("daybreak", "Daybreak", "Gradient", 0xF6E7DD, 0xFFC4A8, 0xEADBD0, 0x7B5EA7,
            letters = tops(0xFFC4A8, 0xF7A9C4, 0xC6B6F2), spread = Spread.GRADIENT),
        theme("polar", "Polar lights", "Gradient", 0x0B1320, 0x1FA38A, 0x16233A, 0x33D1A6,
            letters = tops(0x1FA38A, 0x2E6FB5, 0x7A4BC2), spread = Spread.GRADIENT),
        theme("citrus", "Citrus", "Gradient", 0xFFF3D6, 0xFFE066, 0xF2DFB3, 0xC2410C,
            letters = tops(0xFFE066, 0xFFB347, 0xFF7A45), spread = Spread.GRADIENT),
        theme("abyss", "Abyss", "Gradient", 0x06202F, 0x1C7C8C, 0x0D3145, 0x4FD1C5,
            letters = tops(0x1C7C8C, 0x145C8A, 0x1E3A78), spread = Spread.GRADIENT),
        theme("berry", "Berry", "Gradient", 0x2A0F24, 0xE0457B, 0x3C1A35, 0xFF8FB1,
            letters = tops(0xE0457B, 0xB03A8C, 0x6F3BA8), spread = Spread.GRADIENT),
        theme("meadow", "Meadow", "Gradient", 0xEEF5E6, 0xB9E28C, 0xDCE8D1, 0x2F855A,
            letters = tops(0xB9E28C, 0x8FD3A8, 0x7CC4D9), spread = Spread.GRADIENT),
    )

    private val PRIDE = listOf(
        theme("rainbow", "Rainbow", "Pride", 0x1B1B1B, 0x2B2B2B, 0x2B2B2B, 0xFFFFFF,
            letters = tops(0xE40303, 0xFF8C00, 0xFFED00, 0x008026, 0x004DFF, 0x750787), spread = Spread.STRIPES),
        theme("trans", "Trans", "Pride", 0xEDEDED, 0xFFFFFF, 0xD9D9D9, 0x5BCEFA,
            letters = tops(0x5BCEFA, 0xF5A9B8, 0xFFFFFF, 0xF5A9B8, 0x5BCEFA), spread = Spread.STRIPES),
        theme("bi", "Bi", "Pride", 0x1A1033, 0x2A1F45, 0x2A1F45, 0x9B4F96,
            letters = tops(0xD60270, 0xD60270, 0x9B4F96, 0x0038A8, 0x0038A8), spread = Spread.STRIPES),
        theme("pan", "Pan", "Pride", 0x1A1A1A, 0x2A2A2A, 0x2A2A2A, 0xFFD800,
            letters = tops(0xFF218C, 0xFFD800, 0x21B1FF), spread = Spread.STRIPES),
        theme("lesbian", "Lesbian", "Pride", 0x2A1418, 0x3A2228, 0x3A2228, 0xD362A4,
            letters = tops(0xD52D00, 0xFF9A56, 0xFFFFFF, 0xD362A4, 0xA30262), spread = Spread.STRIPES),
    )

    private val MORPH = listOf(
        theme("cloud", "Cloud", "Morph", 0xE4E8EE, 0xE4E8EE, 0xE4E8EE, 0x5B7CFA, morph = true),
        theme("clay", "Clay", "Morph", 0xE9DED3, 0xE9DED3, 0xE9DED3, 0xC8553D, morph = true),
        theme("midnight", "Midnight", "Morph", 0x23262E, 0x23262E, 0x23262E, 0x7AA2F7, morph = true),
        theme("blush", "Blush", "Morph", 0xF2DCDC, 0xF2DCDC, 0xF2DCDC, 0xC44569, morph = true),
    )

    private val CLASSICS = listOf(
        theme("typewriter", "Typewriter", "Classics", 0x2B2622, 0x1C1A18, 0x3A342E, 0xA8323A, letterLegend = 0xF3EBDD),
        theme("terminal", "Terminal", "Classics", 0x050805, 0x0E140E, 0x0A100A, 0x33FF66,
            letterLegend = 0x33FF66, functionLegend = 0x33FF66),
        theme("navy", "Ivory & Navy", "Classics", 0x1F2A44, 0xF4EFE3, 0x2E3D63, 0xC9A227, functionLegend = 0xF4EFE3),
        theme("steel", "Steel", "Classics", 0x8E949C, 0xC9CDD2, 0x6E747C, 0x2F3640),
        theme("bauhaus", "Bauhaus", "Classics", 0xEDE8DC, 0xF7F3EA, 0x1F1F1F, 0xD7263D,
            letters = tops(0xF7F3EA, 0xF7F3EA, 0xF2C230, 0xF7F3EA)),
    )

    private val TYPEWRITER_KEYS = ThemeSkin(KeyShape.TYPEWRITER, LegendFont.SANS, KeyboardCase.NONE)

    /** Round typewriter keys in metal rims; picking one also picks its key shape, font and case. */
    private val VINTAGE = listOf(
        theme("mint_rose_gold", "Mint & Rose Gold", "Vintage", 0xCFE5D8, 0xE6F4EB, 0xBCDCC9, 0xCF9580,
            metal = Metal.ROSE_GOLD, skin = TYPEWRITER_KEYS),
        theme("blush_silver", "Blush & Silver", "Vintage", 0xF0D2D6, 0xFBE8EA, 0xE9C0C6, 0x8E959E,
            metal = Metal.CHROME, skin = TYPEWRITER_KEYS),
        theme("lavender_copper", "Lavender & Copper", "Vintage", 0xD8CEEA, 0xEEE8F7, 0xCABDE3, 0xB5683A,
            metal = Metal.COPPER, skin = TYPEWRITER_KEYS),
        theme("peach_gold", "Peach & Gold", "Vintage", 0xF5D8C3, 0xFCEDE1, 0xF0C8AC, 0xB08A2E,
            metal = Metal.GOLD, skin = TYPEWRITER_KEYS),
        theme("olive_copper", "Olive & Copper", "Vintage", 0x4C5634, 0x76834F, 0x5C683F, 0xB5683A,
            metal = Metal.COPPER, skin = TYPEWRITER_KEYS),
        theme("noir_chrome", "Noir & Chrome", "Vintage", 0x0B0B0D, 0x18181C, 0x121215, 0xB4BAC1,
            metal = Metal.CHROME, skin = TYPEWRITER_KEYS),
        theme("walnut_brass", "Walnut & Brass", "Vintage", 0x4B2C18, 0xF1E8D4, 0xE3D6BB, 0x8E2B22,
            letterLegend = 0x1F1A14, functionLegend = 0x1F1A14,
            metal = Metal.BRASS, skin = ThemeSkin(KeyShape.ANTIQUE, LegendFont.TYPEWRITER, KeyboardCase.WOOD)),
        theme("ink_nickel", "Ink & Nickel", "Vintage", 0x151515, 0x0E0E0E, 0x0E0E0E, 0xA8323A,
            letterLegend = 0xF3EBDD, functionLegend = 0xF3EBDD,
            metal = Metal.CHROME, skin = ThemeSkin(KeyShape.ANTIQUE, LegendFont.SERIF, KeyboardCase.NONE)),
    )

    private val MINIMAL = listOf(
        theme("snow", "Snow", "Minimalist", 0xFFFFFF, 0xFFFFFF, 0xF1F1F1, 0x111111),
        theme("ink", "Ink", "Minimalist", 0x000000, 0x0D0D0D, 0x000000, 0xFFFFFF),
        theme("fog", "Fog", "Minimalist", 0xD9DCDF, 0xE9EBED, 0xC9CDD1, 0x4A5560),
        theme("stone", "Stone", "Minimalist", 0x3B3936, 0x4A4744, 0x33312E, 0xB9A88F),
    )

    private val NATURE = listOf(
        theme("desert", "Desert", "Nature", 0xE8D2B0, 0xF3E3C8, 0xC9A97C, 0xB5562E),
        theme("autumn", "Autumn", "Nature", 0x3A2418, 0xE9A15B, 0x8C4A2F, 0x5E7D3A),
        theme("tundra", "Tundra", "Nature", 0xCFD8DC, 0xECEFF1, 0x90A4AE, 0x37474F),
    )

    private val FRUITS = listOf(
        theme("avocado", "Avocado", "Fruits", 0x3E5622, 0xDDE8B9, 0x95B46A, 0x6B4226, letterLegend = 0x3E2B1E),
        theme("watermelon", "Watermelon", "Fruits", 0x2F6B3A, 0xF26B7A, 0x9BD08A, 0x1E1E1E),
        theme("lemon", "Lemon", "Fruits", 0xFFF2A8, 0xFFFBE0, 0xFFE14D, 0x4F7A28),
        theme("blueberry", "Blueberry", "Fruits", 0x2C2F5E, 0x5B5FA8, 0x3E4280, 0xA9C7FF),
    )

    private val GAMER = listOf(
        theme("rgb", "RGB", "Gamer", 0x07070C, 0x141420, 0x0E0E18, 0x00B3FF,
            letters = listOf(0xFF0055L, 0xFFB800L, 0x00FF9CL, 0x00B3FFL, 0xB400FFL).map { key(rgb(0x141420), rgb(it)) },
            spread = Spread.GRADIENT),
        theme("stealth", "Stealth", "Gamer", 0x101214, 0x1A1D21, 0x14171A, 0xE03131, letterLegend = 0x9AA4B1),
    )

    val ALL: List<KeyboardTheme> =
        SIGNATURE + MONOCOLOR + MULTICOLOR + GRADIENT + PASTEL + MORPH + CLASSICS + VINTAGE + MINIMAL + NATURE + FRUITS + GAMER + PRIDE
}
