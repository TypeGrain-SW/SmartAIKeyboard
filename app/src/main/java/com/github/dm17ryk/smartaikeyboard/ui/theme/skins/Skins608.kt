package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The motorsport skins of #608, after their mockups: sculpted dark keys on carbon fibre lit amber from below,
 * the same on blue carbon in a titanium lattice, glossy black keys on lacquered red lit red, and chrome-rimmed
 * black keys on stitched tan leather. Own designs only: no maker's or team's colors, badge, number, flag or
 * track. The family's mark is a green Enter: a round button in a dial, a knurled ring or under a flip-up
 * safety cover, or a green glass key. Legends are 4.5:1 or more on their faces at rest and pressed (see
 * Skins608Test); an Enter's palette is its button's, as its icon sits on the button, and a dark plate
 * hides it round the button.
 */
internal object Skins608 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val SPACE = setOf(KeyRole.SPACE)

    /** The keys' corner, as the mockups' (10 px on an 86 px wide key). */
    private const val CORNER = 0.12f

    /** The green button every Enter here has, lit [GREEN_LIGHT] to [GREEN], its icon [GREEN_INK]. */
    private const val GREEN_LIGHT = 0xFFC8FFE4.toInt()
    private const val GREEN = 0xFF20C070.toInt()
    private const val GREEN_INK = 0xFF002410.toInt()
    private val GREEN_BUTTON = KeyPalette(0xFF7CF0B0.toInt(), GREEN, GREEN_INK)
    /** The green glow under the Enter. */
    private val GREEN_GLOW = CapEffect.Halo(0x8C3CFFA0.toInt(), spreadDp = 6f, roles = ENTER, under = true)

    /**
     * A sculpted dark cap for [roles]: its top from [key]'s top down to [foot], its skirt from [skirt] down to
     * [key]'s side, its edge [lit] (0 for none), a [gloss] over its top.
     */
    private fun sculpted(key: KeyPalette, foot: Int, skirt: Int, lit: Int, gloss: Float, roles: Set<KeyRole> = KeyRole.ALL): List<CapEffect> = listOf(
        Facet(skirt, key.side, key.top, foot, lit = lit, roles = roles),
        CapEffect.Gloss(alpha = gloss, share = 0.45f, insetDp = 1.5f, roles = roles),
    )

    /**
     * An Enter's dark plate round its button, from [hi] down to [lo], in a frame from [frameTop] down to
     * [frameFoot] [frameDp] wide: it hides the green palette, which is the button's.
     */
    private fun plate(hi: Int, lo: Int, frameTop: Int, frameFoot: Int, frameDp: Float) =
        Facet(frameTop, frameFoot, hi, lo, sideDp = frameDp, topDp = frameDp, bottomDp = frameDp, roles = ENTER)

    /** Carbon fibre in [ink] on [ground], darkened round its edges. */
    private fun carbon(ground: Int, ink: Int, bed: KeyBed?) = DeckLook(ground, ground, DeckTexture.CARBON, ink = ink, scaleDp = 2.2f, amount = 1f,
        layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.55f)), bed = bed)

    // ---------------------------------------------------------------- Carbon wheel

    private const val WHEEL_INK = 0xFFF2F2F4.toInt()
    private val WHEEL_KEY = KeyPalette(0xFF2E3034.toInt(), 0xFF121216.toInt(), WHEEL_INK)
    private const val AMBER = 0xFFFFA834.toInt()

    val CARBON_WHEEL = Skin(
        id = "carbon_wheel",
        name = R.string.skin_carbon_wheel,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}carbon_wheel", name = "Carbon wheel", dark = true,
            deck = 0xFF0A0A0C.toInt(),
            letter = WHEEL_KEY,
            function = WHEEL_KEY,
            accent = GREEN_BUTTON,
            hint = 0xFFB8BCC4.toInt(), stripText = WHEEL_INK, stripDivider = 0x40FFFFFF,
            popup = 0xFF1E2024.toInt(), popupText = WHEEL_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = sculpted(WHEEL_KEY, 0xFF1A1B1E.toInt(), 0xFF484A50.toInt(), 0xFFFFBA50.toInt(), 0.13f) +
                Bezel(GREEN_LIGHT, GREEN, BezelRing.TICKS, tick = AMBER, size = 0.44f, button = 0.58f, roles = ENTER) +
                CapEffect.Halo((AMBER and 0x00FFFFFF) or (0xD2 shl 24), spreadDp = 5f, roles = NOT_ENTER, under = true) +
                GREEN_GLOW,
        ),
        deck = carbon(0xFF0A0A0C.toInt(), 0xFF3E4046.toInt(), null),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, uppercase = true),
        corner = CORNER,
    )

    // ---------------------------------------------------------------- Blue carbon

    private const val BLUE_INK = 0xFFEAF0FA.toInt()
    private val BLUE_KEY = KeyPalette(0xFF262A36.toInt(), 0xFF0A0C14.toInt(), BLUE_INK)
    private val TITANIUM = CapEffect.Rim(0xFFEEF0F4.toInt(), 0xFF9AA2AE.toInt(), 0xFF4A525E.toInt(), widthDp = 1.8f)
    private val GREEN_GLASS = KeyPalette(GREEN_LIGHT, 0xFF1EB46A.toInt(), 0xFF00301A.toInt())

    val BLUE_CARBON = Skin(
        id = "blue_carbon",
        name = R.string.skin_blue_carbon,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}blue_carbon", name = "Blue carbon", dark = true,
            deck = 0xFF0A1430.toInt(),
            letter = BLUE_KEY,
            function = BLUE_KEY,
            accent = GREEN_GLASS,
            hint = 0xFFD0D8E8.toInt(), stripText = BLUE_INK, stripDivider = 0x40EAF0FA,
            popup = 0xFF161A26.toInt(), popupText = BLUE_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = sculpted(BLUE_KEY, 0xFF14161E.toInt(), 0xFF3A4254.toInt(), 0, 0.13f, NOT_ENTER) + listOf(
                // Green glass in a titanium bezel.
                Dome(GREEN_GLASS.top, GREEN_GLASS.side, x = 0.5f, y = 0.42f, radius = 0.7f, power = 1.3f, roles = ENTER),
                CapEffect.Gloss(alpha = 0.5f, share = 0.5f, insetDp = 2.4f, roles = ENTER),
                CapEffect.InnerLine(0xFF0E1016.toInt(), insetDp = 1.8f, widthDp = 0.8f, roles = ENTER),
                TITANIUM.copy(roles = ENTER),
                GREEN_GLOW,
            ),
        ),
        deck = carbon(0xFF040A1E.toInt(), 0xFF2C54B8.toInt(),
            KeyBed(light = 0xAA000000.toInt(), blurDp = 3f, top = 0.1f, belowDp = 2.5f,
                rails = KeyRails(0xFFB4BAC4.toInt(), widthDp = 1.3f, line = 0xFFFFB240.toInt(), glowDp = 2.5f, posts = true))),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, uppercase = true),
        corner = CORNER,
    )

    // ---------------------------------------------------------------- Red supercar

    private const val RED_INK = 0xFFF4F4F6.toInt()
    private val RED_KEY = KeyPalette(0xFF2A2A2E.toInt(), 0xFF0A0A0C.toInt(), RED_INK)
    private val STEEL = CapEffect.Rim(0xFFEEF0F4.toInt(), 0xFFAAAEB4.toInt(), 0xFF686C72.toInt(), widthDp = 1.2f)

    val RED_SUPERCAR = Skin(
        id = "red_supercar",
        name = R.string.skin_red_supercar,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}red_supercar", name = "Red supercar", dark = true,
            deck = 0xFF7A0810.toInt(),
            letter = RED_KEY,
            function = RED_KEY,
            accent = GREEN_BUTTON,
            hint = 0xFFFFE4E6.toInt(), stripText = 0xFFFFFFFF.toInt(), stripDivider = 0x50FFFFFF,
            popup = 0xFF1C1C20.toInt(), popupText = RED_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        // A steel plate with its corners cut, under the cover.
        outlines = mapOf(KeyRole.ENTER to KeyOutline.NOTCHED),
        effects = KeyEffects(
            caps = sculpted(RED_KEY, 0xFF101012.toInt(), 0xFF46464A.toInt(), 0xFFFF464C.toInt(), 0.16f, NOT_ENTER) + listOf(
                plate(0xFF2A2A2E.toInt(), 0xFF141416.toInt(), 0xFFC8CCD2.toInt(), 0xFF787C82.toInt(), frameDp = 2.6f),
                STEEL.copy(roles = ENTER),
                Bezel(GREEN_LIGHT, GREEN, BezelRing.CHROME, size = 0.3f, button = 0.84f, roles = ENTER),
                FlipCover(0xFFE8282E.toInt(), 0xFF96060E.toInt(), 0xFFC8CCD2.toInt(), roles = ENTER),
                CapEffect.Halo(0xDCFF242C.toInt(), spreadDp = 5f, roles = NOT_ENTER, under = true),
                GREEN_GLOW,
            ),
        ),
        deck = DeckLook(0xFFB00C16.toInt(), 0xFF4E0008.toInt(), DeckTexture.GRADIENT,
            layers = listOf(
                DeckLayer(DeckTexture.SHEEN, 0xFFFFFFFF.toInt(), scaleDp = 30f, amount = 0.1f, seed = 608),
                DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.5f),
            )),
        font = SkinFont(LegendFont.SANS, LegendWeight.BOLD, uppercase = true),
        corner = CORNER,
    )

    // ---------------------------------------------------------------- Grand tourer

    private const val TOURER_INK = 0xFFF8F8F8.toInt()
    private val TOURER_KEY = KeyPalette(0xFF323236.toInt(), 0xFF060608.toInt(), TOURER_INK)
    private val CHROME = CapEffect.Rim(0xFFFCFDFF.toInt(), 0xFFA8AEB8.toInt(), 0xFF565C66.toInt(), widthDp = 1.5f)
    private const val CREAM = 0xFFF0DEBC.toInt()

    val GRAND_TOURER = Skin(
        id = "grand_tourer",
        name = R.string.skin_grand_tourer,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}grand_tourer", name = "Grand tourer", dark = true,
            deck = 0xFF7A4020.toInt(),
            letter = TOURER_KEY,
            function = TOURER_KEY,
            accent = GREEN_BUTTON,
            hint = 0xFFE8D8BC.toInt(), stripText = CREAM, stripDivider = 0x50F0DEBC,
            popup = 0xFF1E1A18.toInt(), popupText = TOURER_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.FaceShade(0x00FFFFFF, 0xDC060608.toInt(), roles = NOT_ENTER),
                plate(0xFF323236.toInt(), 0xFF0A0A0C.toInt(), 0xFF3A3A3E.toInt(), 0xFF060608.toInt(), frameDp = 0.8f),
                CapEffect.Gloss(alpha = 0.22f, share = 0.46f, insetDp = 1.5f),
                CHROME,
                Bezel(GREEN_LIGHT, GREEN, BezelRing.KNURL, size = 0.44f, button = 0.72f, roles = ENTER),
                CapEffect.Halo(0x5A3CFFA0, spreadDp = 5f, roles = ENTER, under = true),
            ),
            decor = listOf(KeyDecor.Marks(SPACE, listOf(MarkKind.RULE), ink = 0xFFC8CCD4.toInt(), sizeDp = 60f, place = MarkPlace.FLANKS)),
        ),
        deck = DeckLook(0xFF8A4A22.toInt(), 0xFF6A3414.toInt(), DeckTexture.LEATHER, ink = 0xFF2A1206.toInt(), scaleDp = 2.4f, amount = 0.55f, seed = 608,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF1E0A00.toInt(), amount = 0.5f)),
            bed = KeyBed(light = 0xBE1E0A00.toInt(), blurDp = 3f, top = 0.1f, belowDp = 2.5f,
                rails = KeyRails(0x96200C00.toInt(), widthDp = 2.4f, glowDp = 1.5f, stitch = CREAM))),
        font = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true),
        corner = 0.16f,
    )

    val ALL = listOf(CARBON_WHEEL, BLUE_CARBON, RED_SUPERCAR, GRAND_TOURER)
}
