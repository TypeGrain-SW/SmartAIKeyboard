package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The retro skins of #610, after their mockups: glossy black keys lit by a colored rim (red, yellow, orange),
 * a comic print, red velvet, black satin and ice. Own designs only: no maker's mark, animal head, player bar
 * or letter plate, and the comic print is a plain halftone burst, not a copy of any artwork. Each has a glass
 * Enter of its own color; legends are 4.5:1 or more on their faces at rest and pressed (see Skins610Test).
 */
internal object Skins610 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val SPACE = setOf(KeyRole.SPACE)
    /** The glass Enter's inner frame line, as the mockups': about 9 of the Enter's 128 px in, a hairline. */
    private const val FRAME_INSET_DP = 3.6f
    private const val FRAME_WIDTH_DP = 0.8f
    /** How strong the frame line is over the glass. */
    private const val FRAME_ALPHA = 0xB4

    /**
     * The glass Enter of every skin here: a dome from [hi] to [lo] lit by a [gloss], a [plate] ring inside its
     * [bezel], a [glow] under it, and a thin [frame] line further in when the mockup draws one (0 for none).
     */
    private fun glass(hi: Int, lo: Int, plate: Int, bezel: CapEffect.Rim?, glow: Int, gloss: Float = 0.55f, frame: Int = 0): List<CapEffect> = listOfNotNull(
        Dome(hi, lo, x = 0.5f, y = 0.42f, radius = 0.64f, power = 1.3f, roles = ENTER),
        CapEffect.Gloss(alpha = gloss, share = 0.5f, insetDp = 2.2f, roles = ENTER),
        CapEffect.InnerLine(plate, insetDp = 1.4f, widthDp = 1.3f, roles = ENTER),
        CapEffect.InnerLine(frame, insetDp = FRAME_INSET_DP, widthDp = FRAME_WIDTH_DP, roles = ENTER).takeIf { frame != 0 },
        bezel?.copy(roles = ENTER),
        CapEffect.Halo(glow, spreadDp = 6f, roles = ENTER, under = true),
    )

    /** A glossy face from its palette's top down to [foot] at its bottom, a gloss of [gloss], a dark line inside its [rim]. */
    private fun glossy(foot: Int, gloss: Float, rim: CapEffect.Rim, roles: Set<KeyRole> = NOT_ENTER, line: Int = 0x78000000): List<CapEffect> = listOf(
        CapEffect.FaceShade(0x00FFFFFF, foot, roles = roles),
        CapEffect.Gloss(alpha = gloss, share = 0.46f, insetDp = 1.5f, roles = roles),
        CapEffect.InnerLine(line, insetDp = 1.2f, widthDp = 0.4f, roles = roles),
        rim.copy(roles = roles),
    )

    // The metals.
    private val CHROME = CapEffect.Rim(0xFFFCFDFF.toInt(), 0xFFA8AEB8.toInt(), 0xFF565C66.toInt(), widthDp = 1.3f)
    private val GOLD = CapEffect.Rim(0xFFFFF0B8.toInt(), 0xFFE6B85C.toInt(), 0xFF9C6C28.toInt(), widthDp = 1.2f)
    private val ICE_RIM = CapEffect.Rim(0xFFFFFFFF.toInt(), 0xFFC4E2F6.toInt(), 0xFF80B0D6.toInt(), widthDp = 1.2f)

    // ---------------------------------------------------------------- Glow: black glass lit by a colored rim

    private const val GLOW_INK = 0xFFF6F6F8.toInt()
    private val BLACK_GLASS = KeyPalette(0xFF2C2C32.toInt(), 0xFF060608.toInt(), GLOW_INK)

    /** A glow skin in [color]: its rim ([light] to [dark]), its glass Enter ([hi] to [lo], legend [ink]). */
    private fun glow(id: String, name: Int, title: String, color: Int, light: Int, dark: Int, hi: Int, lo: Int, ink: Int): Skin {
        val rim = CapEffect.Rim(light, color, dark, widthDp = 1.2f)
        return Skin(
            id = id,
            name = name,
            theme = KeyboardTheme(
                id = "${Skins.THEME_PREFIX}$id", name = title, dark = true,
                deck = 0xFF0A0A0E.toInt(),
                letter = BLACK_GLASS,
                function = BLACK_GLASS,
                accent = KeyPalette(hi, lo, ink),
                hint = 0xFFA4A4AC.toInt(), stripText = 0xFFEEEEF2.toInt(), stripDivider = 0x40FFFFFF,
                popup = 0xFF1C1C22.toInt(), popupText = GLOW_INK,
                collection = COLLECTION,
            ),
            shape = KeyShape.FLAT,
            effects = KeyEffects(
                caps = glass(hi, lo, 0xFF0A0A0C.toInt(), rim.copy(widthDp = 1.5f), (color and 0x00FFFFFF) or (0xD2 shl 24),
                    frame = (light and 0x00FFFFFF) or (FRAME_ALPHA shl 24)) +
                    glossy(0xD2060608.toInt(), 0.24f, rim) +
                    CapEffect.Halo((color and 0x00FFFFFF) or (0xDC shl 24), spreadDp = 5f, roles = NOT_ENTER, under = true),
            ),
            deck = DeckLook(0xFF0E0E12.toInt(), 0xFF040406.toInt(), DeckTexture.GRADIENT,
                glow = DeckGlow((color and 0x00FFFFFF) or (0x50 shl 24), x = 0.5f, y = 1.05f, radius = 0.75f)),
            font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, uppercase = true),
            corner = CORNER,
        )
    }

    /** The keys' corner, as the mockups' (14 px on a 52 px wide key). */
    private const val CORNER = 0.2f

    val GLOW_RED = glow(
        "glow_red", R.string.skin_glow_red, "Glow, red", 0xFFFF283A.toInt(),
        light = 0xFFFF9EA6.toInt(), dark = 0xFF8C1620.toInt(), hi = 0xFFFFBEC2.toInt(), lo = 0xFFB0081E.toInt(),
        ink = 0xFF3A0008.toInt(),
    )

    val GLOW_YELLOW = glow(
        "glow_yellow", R.string.skin_glow_yellow, "Glow, yellow", 0xFFFFD424.toInt(),
        light = 0xFFFFEC9C.toInt(), dark = 0xFF8C7414.toInt(), hi = 0xFFFFFAC8.toInt(), lo = 0xFFD69600.toInt(),
        ink = 0xFF382600.toInt(),
    )

    val GLOW_ORANGE = glow(
        "glow_orange", R.string.skin_glow_orange, "Glow, orange", 0xFFFF8018.toInt(),
        light = 0xFFFFC697.toInt(), dark = 0xFF8C460D.toInt(), hi = 0xFFFFDEB4.toInt(), lo = 0xFFCE4C00.toInt(),
        ink = 0xFF3C1400.toInt(),
    )

    // ---------------------------------------------------------------- Comic print

    private const val POP_INK = 0xFFFAFAFA.toInt()
    private val POP_KEY = KeyPalette(0xFF3A3A40.toInt(), 0xFF040406.toInt(), POP_INK)

    val POP_ART = Skin(
        id = "pop_art",
        name = R.string.skin_pop_art,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}pop_art", name = "Comic print", dark = false,
            deck = 0xFFF6ECD0.toInt(),
            letter = POP_KEY,
            function = POP_KEY,
            accent = KeyPalette(0xFFFFFCC4.toInt(), 0xFFF6B000.toInt(), 0xFF3E2200.toInt()),
            hint = 0xFFB4B4BC.toInt(), stripText = 0xFF141414.toInt(), stripDivider = 0xFF141414.toInt(),
            popup = 0xFF1A1A1E.toInt(), popupText = POP_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = listOf(
                // Yellow jelly in a black ink line, a bright pool of light low in it.
                Dome(0xFFFFFCC4.toInt(), 0xFFF6B000.toInt(), x = 0.5f, y = 0.42f, radius = 0.7f, power = 1.3f, roles = ENTER),
                CapEffect.Gloss(alpha = 0.55f, share = 0.5f, insetDp = 2.2f, roles = ENTER),
                CapEffect.InnerLine(0xFF101010.toInt(), insetDp = 0.65f, widthDp = 1.3f, roles = ENTER),
                CapEffect.Spot(0x96FFFFE6.toInt(), widthDp = 26f, heightDp = 5f, softDp = 3f, liftDp = 4f, roles = ENTER),
                CapEffect.Halo(0x6EFFD228, spreadDp = 4f, roles = ENTER, under = true),
                Streak(0x5AFFFFFF, roles = NOT_ENTER),
            ) + glossy(0xDC040406.toInt(), 0.2f, CHROME, line = 0xC8000000.toInt()),
        ),
        // The dots a light poster red, so the panels' black text reads on them too (DeckPanelColors).
        deck = DeckLook(0xFFF6ECD0.toInt(), 0xFFF2E6C6.toInt(), DeckTexture.HALFTONE, ink = 0xFFEA4446.toInt(), scaleDp = 3.4f, amount = 1f,
            layers = listOf(DeckLayer(DeckTexture.GRAIN, 0xFF8C7A50.toInt(), scaleDp = 1f, amount = 0.1f, seed = 7)),
            // A hard printed shadow down and to the right of every key.
            bed = KeyBed(light = 0xFF101010.toInt(), blurDp = 0f, top = 0.08f, belowDp = 2.5f, shiftDp = 2.2f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, uppercase = true),
        corner = CORNER,
    )

    // ---------------------------------------------------------------- Red velvet

    private const val VELVET_INK = 0xFFF0CC80.toInt()
    private val VELVET_KEY = KeyPalette(0xFF282224.toInt(), 0xFF060406.toInt(), VELVET_INK)

    val VELVET = Skin(
        id = "velvet",
        name = R.string.skin_velvet,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}velvet", name = "Red velvet", dark = true,
            deck = 0xFF4A0410.toInt(),
            letter = VELVET_KEY,
            function = VELVET_KEY,
            accent = KeyPalette(0xFF9C0824.toInt(), 0xFF40000C.toInt(), 0xFFFFE4B0.toInt()),
            hint = 0xFFB4986A.toInt(), stripText = VELVET_INK, stripDivider = 0x64E2B45C,
            popup = 0xFF1E0A0E.toInt(), popupText = VELVET_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = glass(0xFF9C0824.toInt(), 0xFF40000C.toInt(), 0xFF140004.toInt(), GOLD.copy(widthDp = 1.6f), 0xA0FF1E3C.toInt(), gloss = 0.18f,
                frame = (GOLD.mid and 0x00FFFFFF) or (FRAME_ALPHA shl 24)) +
                Keyhole(0xFFFFE6A0.toInt(), 0xFF9C6C28.toInt(), 0xFF1E0006.toInt(), x = 0.17f, height = 0.38f, roles = ENTER) +
                glossy(0xDC060406.toInt(), 0.21f, GOLD),
            decor = listOf(KeyDecor.Marks(SPACE, listOf(MarkKind.RULE), ink = 0xFFE2B45C.toInt(), sizeDp = 60f, place = MarkPlace.FLANKS)),
        ),
        deck = DeckLook(0xFF280008.toInt(), 0xFF680416.toInt(), DeckTexture.VELVET, ink = 0xFFA8162C.toInt(), scaleDp = 70f, amount = 1f, seed = 610,
            bed = KeyBed(light = 0xC8000000.toInt(), blurDp = 3f, top = 0.1f, belowDp = 2.5f)),
        font = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true),
        corner = CORNER,
    )

    // ---------------------------------------------------------------- Black satin

    private val CREAM = setOf(KeyRole.LETTER, KeyRole.DIGIT)
    private val SATIN_DARK = NOT_ENTER - CREAM
    private val CREAM_KEY = KeyPalette(0xFFFCF7EA.toInt(), 0xFFE2D6BE.toInt(), 0xFF221C1A.toInt())
    private val SATIN_KEY = KeyPalette(0xFF302E32.toInt(), 0xFF08080A.toInt(), 0xFFF6ECD6.toInt())
    private val SATIN_RIM = CapEffect.Rim(0xFF8A8682.toInt(), 0xFF3A3838.toInt(), 0xFF1A1818.toInt(), widthDp = 1f)

    val SATIN = Skin(
        id = "satin",
        name = R.string.skin_satin,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}satin", name = "Black satin", dark = true,
            deck = 0xFF0E0E10.toInt(),
            letter = CREAM_KEY,
            function = SATIN_KEY,
            accent = KeyPalette(0xFFFFB0B4.toInt(), 0xFFBC1428.toInt(), 0xFF2A0004.toInt()),
            hint = 0xFF6A5E50.toInt(), stripText = 0xFFF6ECD6.toInt(), stripDivider = 0x40F6ECD6,
            popup = 0xFFFCF7EA.toInt(), popupText = 0xFF221C1A.toInt(),
            roles = mapOf(KeyRole.SPACE to SATIN_KEY, KeyRole.PUNCT to SATIN_KEY),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = glass(0xFFFFB0B4.toInt(), 0xFFBC1428.toInt(), 0xFF2A0006.toInt(), CHROME.copy(widthDp = 1.5f), 0xB4FF283C.toInt(),
                frame = (0xFFFFE4E8.toInt() and 0x00FFFFFF) or (FRAME_ALPHA shl 24)) +
                Bow(0xFFF03C48.toInt(), 0xFF960012.toInt(), sizeDp = 16f, y = 0.1f, roles = ENTER) +
                glossy(0x50B4A684, 0.235f, SATIN_RIM, CREAM, line = 0x50000000) +
                glossy(0xDC08080A.toInt(), 0.235f, SATIN_RIM, SATIN_DARK, line = 0x50000000),
        ),
        deck = DeckLook(0xFF060608.toInt(), 0xFF1C1C20.toInt(), DeckTexture.SATIN, ink = 0xFF606068.toInt(), scaleDp = 46f, amount = 1f, seed = 61,
            bed = KeyBed(light = 0xC8000000.toInt(), blurDp = 3f, top = 0.1f, belowDp = 2.5f)),
        font = SkinFont(LegendFont.EB_GARAMOND, LegendWeight.BOLD, uppercase = true),
        corner = CORNER,
    )

    // ---------------------------------------------------------------- Ice

    private const val ICE_INK = 0xFF163054.toInt()
    private val ICE_KEY = KeyPalette(0xFFFFFFFF.toInt(), 0xFFD6E6F4.toInt(), ICE_INK)

    val ICE = Skin(
        id = "ice",
        name = R.string.skin_ice,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}ice", name = "Ice", dark = true,
            deck = 0xFF1A3E6A.toInt(),
            letter = ICE_KEY,
            function = ICE_KEY,
            accent = KeyPalette(0xFFE8FAFF.toInt(), 0xFF2892D6.toInt(), 0xFF062642.toInt()),
            hint = 0xFF4A6888.toInt(), stripText = 0xFFFAFCFF.toInt(), stripDivider = 0x50FAFCFF,
            popup = 0xFFF4FAFF.toInt(), popupText = ICE_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = glass(0xFFE8FAFF.toInt(), 0xFF2892D6.toInt(), 0xFFBEDEF4.toInt(), ICE_RIM.copy(widthDp = 1.5f), 0xDC6EC8FF.toInt()) +
                glossy(0xC8D6E6F4.toInt(), 0.27f, ICE_RIM, line = 0x7878A0C8) +
                CapEffect.Halo(0xB46EC8FF.toInt(), spreadDp = 4f, roles = NOT_ENTER, under = true),
        ),
        deck = DeckLook(0xFF285C92.toInt(), 0xFF0A1E3E.toInt(), DeckTexture.FROST, ink = 0x46E6F6FF, scaleDp = 42f, amount = 1f, seed = 610,
            glow = DeckGlow(0x3C96DCFF, x = 0.5f, y = 0.3f, radius = 0.8f)),
        font = SkinFont(LegendFont.SANS, LegendWeight.MEDIUM, uppercase = true),
        corner = CORNER,
    )

    val ALL = listOf(GLOW_RED, GLOW_YELLOW, GLOW_ORANGE, POP_ART, VELVET, SATIN, ICE)
}
