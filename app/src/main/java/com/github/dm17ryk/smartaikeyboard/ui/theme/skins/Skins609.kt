package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The field skins of #609: Moss case, Plate carrier, Night rain and Desert case, after their mockups (sizes in
 * docs/skins.md). Rugged kit in generic materials only: black sculpted rubbery keys in a moulded olive, black or
 * sand case, plain woven webbing; no camouflage pattern, insignia, patches, flags, weapons or makers' marks. All
 * four share one sign: a green lit Enter cap. Every legend keeps 4.5:1 on what its face shows, at rest and
 * pressed (see Skins609Test).
 */
internal object Skins609 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val FONT = SkinFont(LegendFont.SANS, LegendWeight.BOLD, uppercase = true)

    /**
     * The mockups' sculpted caps: a skirt round an inset face, the face near the skirt's top (4 of the keys'
     * 128 px) and well above its foot (14 px), 10 px in from its sides; the same on every row.
     */
    private val FIELD_CAP = CapSculpt(side = 0.075f, tops = listOf(0.035f, 0.035f), lips = listOf(0.11f, 0.11f))
    private const val CORNER = 0.115f

    // The green lit Enter cap of all four: a pale green middle, a deep green skirt and edge, a soft glow.
    private const val GREEN_INK = 0xFF042E1C.toInt()
    private val GREEN_KEY = KeyPalette(0xFF8AE8B4.toInt(), 0xFF269B5D.toInt(), GREEN_INK)

    /** The Enter's own effects, glowing [glow] [spreadDp] past its edge onto the case. */
    private fun greenCap(glow: Int = 0xAA28FF8C.toInt(), spreadDp: Float = 5f): List<CapEffect> = listOf(
        Dome(0xFFCEFFE0.toInt(), 0xFF34CC7C.toInt(), x = 0.5f, y = 0.4f, radius = 0.7f, power = 1.2f, roles = ENTER),
        CapEffect.Gloss(alpha = 0.47f, share = 0.45f, insetDp = 1.5f, roles = ENTER),
        CapEffect.Bevel(0x78E6FFF0, 0x28004624, widthDp = 0.6f, roles = ENTER),
        CapEffect.InnerLine(0xE6004624.toInt(), insetDp = 0.4f, widthDp = 0.7f, roles = ENTER),
        CapEffect.Halo(glow, spreadDp = spreadDp, roles = ENTER, under = true),
    )

    /** The black keys' faces: lit at the top, deeper at the foot, a soft band of [gloss] light on top. */
    private fun blackCaps(gloss: Float, light: Int = 0x0EFFFFFF, deep: Int = 0x50000000): List<CapEffect> = listOf(
        CapEffect.FaceShade(light, deep, roles = NOT_ENTER),
        CapEffect.Gloss(alpha = gloss, share = 0.45f, insetDp = 1f, roles = NOT_ENTER),
    )

    /** A key palette of a black face [top], its skirt [side] and [ink], the space bar's legend a quieter [space]. */
    private fun roles(face: KeyPalette, space: Int) = mapOf(KeyRole.SPACE to face.copy(legend = space))

    // ---------------------------------------------------------------- Moss case

    private const val MOSS_INK = 0xFFEAEEE2.toInt()
    private val MOSS_KEY = KeyPalette(0xFF1F2022.toInt(), 0xFF2A2C2E.toInt(), MOSS_INK)

    val FIELD_MOSS = Skin(
        id = "field_moss",
        name = R.string.skin_field_moss,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}field_moss", name = "Moss case", dark = true,
            deck = 0xFF4A5030.toInt(),
            letter = MOSS_KEY,
            function = MOSS_KEY,
            accent = GREEN_KEY,
            hint = 0xFFB4BCA8.toInt(), stripText = 0xFFDCE6C4.toInt(), stripDivider = 0x8C46503A.toInt(),
            popup = 0xFF2A2C2E.toInt(), popupText = MOSS_INK,
            collection = COLLECTION,
            roles = roles(MOSS_KEY, 0xFFD4DACC.toInt()),
        ),
        shape = KeyShape.CHICLET,
        corner = CORNER,
        sculpt = FIELD_CAP,
        effects = KeyEffects(
            caps = greenCap() + blackCaps(gloss = 0.2f) + listOf(
                // Wet keys: beads of water, kept off the legend.
                Drops(count = 3, chance = 0.6f, minDp = 0.8f, maxDp = 2f, roles = NOT_ENTER),
            ),
        ),
        // A moulded olive case, mottled and scuffed, darker at its edges, beaded with water; moss and pine twigs
        // in its corners; a dark shadow under each key; the strip a dark lid panel.
        deck = DeckLook(0xFF383E20.toInt(), texture = DeckTexture.SCUFFS, ink = 0xFF62683A.toInt(), scaleDp = 23f, amount = 1f, seed = 609,
            layers = listOf(
                DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.45f),
                DeckLayer(DeckTexture.DROPS, 0xFFFFFFFF.toInt(), scaleDp = 2f, amount = 0.9f, seed = 6091),
                DeckLayer(DeckTexture.MOSS, 0xFF543C1E.toInt(), scaleDp = 1f, amount = 1f, seed = 6092),
            ),
            bed = KeyBed(light = 0xAA000000.toInt(), blurDp = 1.5f, top = 0.1f, belowDp = 1.5f),
            stripFrame = DeckFrame(FrameStyle.LINE, 0x96000000.toInt(), widthDp = 1.2f, insetDp = 3f, fill = 0xFF1C2016.toInt())),
        font = FONT,
    )

    // ---------------------------------------------------------------- Plate carrier

    private const val CARRIER_INK = 0xFFE8E6D8.toInt()
    private val CARRIER_KEY = KeyPalette(0xFF1E1F1E.toInt(), 0xFF2A2B2A.toInt(), CARRIER_INK)

    val PLATE_CARRIER = Skin(
        id = "plate_carrier",
        name = R.string.skin_plate_carrier,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}plate_carrier", name = "Plate carrier", dark = true,
            deck = 0xFF1E220F.toInt(),
            letter = CARRIER_KEY,
            function = CARRIER_KEY,
            accent = GREEN_KEY,
            hint = 0xFFB4B4A0.toInt(), stripText = 0xFFECE8CE.toInt(), stripDivider = 0x6478825A,
            popup = 0xFF2A2B2A.toInt(), popupText = CARRIER_INK,
            collection = COLLECTION,
            roles = roles(CARRIER_KEY, 0xFFC4C6BA.toInt()),
        ),
        shape = KeyShape.CHICLET,
        corner = CORNER,
        sculpt = FIELD_CAP,
        effects = KeyEffects(caps = greenCap() + blackCaps(gloss = 0.07f, light = 0x08FFFFFF, deep = 0x40000000)),
        // Olive woven nylon, darker at the edges, with plain webbing straps across it between the rows; a deep
        // shadow under each matte key.
        deck = DeckLook(0xFF222614.toInt(), texture = DeckTexture.WEAVE, ink = 0xFF424628.toInt(), scaleDp = 19f, amount = 1f, seed = 609,
            layers = listOf(DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.47f)),
            bed = KeyBed(light = 0xBE000000.toInt(), blurDp = 1.9f, top = 0.1f, belowDp = 1.9f,
                straps = Webbing(light = 0xFF9C9A68.toInt(), dark = 0xFF545632.toInt(), thread = 0xFF3A3A20.toInt()))),
        font = FONT,
    )

    // ---------------------------------------------------------------- Night rain

    private const val NIGHT_INK = 0xFFDCE4E0.toInt()
    private val NIGHT_KEY = KeyPalette(0xFF191B20.toInt(), 0xFF22262C.toInt(), NIGHT_INK)
    /** The strip's night-vision green. */
    private const val NIGHT_GREEN = 0xFF78FF96.toInt()

    val NIGHT_RAIN = Skin(
        id = "night_rain",
        name = R.string.skin_night_rain,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}night_rain", name = "Night rain", dark = true,
            deck = 0xFF060E0A.toInt(),
            letter = NIGHT_KEY,
            function = NIGHT_KEY,
            accent = GREEN_KEY,
            hint = 0xFFAAB4B4.toInt(), stripText = NIGHT_GREEN, stripDivider = 0xC8286E3C.toInt(),
            popup = 0xFF22262C.toInt(), popupText = NIGHT_INK,
            collection = COLLECTION,
            roles = roles(NIGHT_KEY, 0xFFD6DEE0.toInt()),
        ),
        shape = KeyShape.CHICLET,
        corner = CORNER,
        sculpt = FIELD_CAP,
        effects = KeyEffects(
            caps = greenCap(glow = 0xD228FF8C.toInt(), spreadDp = 7f) + blackCaps(gloss = 0.12f, light = 0x12FFFFFF) + listOf(
                // Rain beads on every key, kept off the legend.
                Drops(count = 5, chance = 0.7f, minDp = 0.8f, maxDp = 1.9f, roles = NOT_ENTER),
            ),
        ),
        // A wet black case at night, beaded with rain, the Enter's green light spilling over the keys round it;
        // the strip a dark green display.
        deck = DeckLook(0xFF0A0C0F.toInt(), texture = DeckTexture.NOISE, ink = 0xFF22262C.toInt(), scaleDp = 15f, amount = 1f, seed = 609,
            layers = listOf(
                DeckLayer(DeckTexture.VIGNETTE, 0xFF000000.toInt(), amount = 0.5f),
                DeckLayer(DeckTexture.DROPS, 0xFFDCECFF.toInt(), scaleDp = 1.9f, amount = 0.9f, seed = 6093),
            ),
            glow = DeckGlow(0x6030FF78, x = 0.93f, y = 0.9f, radius = 0.4f),
            bed = KeyBed(light = 0xC8000000.toInt(), blurDp = 1.5f, top = 0.1f, belowDp = 1.5f),
            stripFrame = DeckFrame(FrameStyle.LINE, 0xFF26382C.toInt(), widthDp = 1f, insetDp = 3f),
            // The Enter's light over the keys round it, as the mockup's: a green wash on the period, the space
            // bar's end, M and the delete key, faint enough for their legends; the keys' gloss is soft, so a legend under both still reads.
            spill = DeckSpill(0x2C18B058, x = 0.92f, y = 0.89f, radius = 0.42f)),
        font = FONT,
    )

    // ---------------------------------------------------------------- Desert case

    private const val DESERT_INK = 0xFFF0E6CE.toInt()
    private val DESERT_KEY = KeyPalette(0xFF2C2925.toInt(), 0xFF33302A.toInt(), DESERT_INK)
    /** The sand: its dust's haze and grains. */
    private const val SAND_DUST = 0xA0D2B888.toInt()
    private const val SAND_GRAIN = 0xC8E2CCA0.toInt()

    val DESERT_CASE = Skin(
        id = "desert_case",
        name = R.string.skin_desert_case,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}desert_case", name = "Desert case", dark = false,
            deck = 0xFFA38B61.toInt(),
            letter = DESERT_KEY,
            function = DESERT_KEY,
            accent = GREEN_KEY,
            hint = 0xFFC8BEA8.toInt(), stripText = 0xFF2E200E.toInt(), stripDivider = 0xFF7E6642.toInt(),
            popup = 0xFF2C2925.toInt(), popupText = DESERT_INK,
            collection = COLLECTION,
            roles = roles(DESERT_KEY, 0xFFE2D6BC.toInt()),
        ),
        shape = KeyShape.CHICLET,
        corner = CORNER,
        sculpt = FIELD_CAP,
        effects = KeyEffects(
            caps = greenCap(glow = 0x8C28FF8C.toInt()) + blackCaps(gloss = 0.09f, light = 0x0AFFFFFF, deep = 0x30000000) + listOf(
                // Sand settled low on each key, and a few grains anywhere.
                Dust(SAND_DUST, SAND_GRAIN, from = 0.4f, power = 2.2f, grains = 30, grainDp = 0.7f, roles = NOT_ENTER),
            ),
        ),
        // A sand-coloured moulded case, mottled and scuffed, dusted with sand, darker at its edges; a warm
        // shadow under each key.
        deck = DeckLook(0xFFAA9064.toInt(), texture = DeckTexture.SCUFFS, ink = 0xFFD6C092.toInt(), scaleDp = 19f, amount = 1f, seed = 609,
            layers = listOf(
                DeckLayer(DeckTexture.VIGNETTE, 0xFF5A4020.toInt(), amount = 0.27f),
                DeckLayer(DeckTexture.STARS, 0xFFE2CCA0.toInt(), scaleDp = 4.2f, amount = 0.6f, seed = 6094),
            ),
            bed = KeyBed(light = 0x963C280A.toInt(), blurDp = 1.5f, top = 0.1f, belowDp = 1.5f),
            stripFrame = DeckFrame(FrameStyle.LINE, 0x96462E14.toInt(), widthDp = 1.2f, insetDp = 3f)),
        font = FONT,
    )

    val ALL: List<Skin> = listOf(FIELD_MOSS, PLATE_CARRIER, NIGHT_RAIN, DESERT_CASE)
}
