package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors

/**
 * The New Year skins of #535, after the mockups the owner approved (2026-12-19): three colour schemes
 * (classic red and gold, silver and blue, night) in two kinds of keys each: glass tree ornaments (round glass
 * keys with gloss, a glint and a metal rim, hung on the garland by a metal cap) and keys with snowy caps. On
 * every one: a garland of small glowing lights along the rows, snowflakes and fir branches on the deck, and
 * the special keys as a star (Shift), a snowman (Delete), a bell (123), a clock at midnight (emoji) and a gift
 * box (Enter), each keeping its function as a corner badge (see [NewYearDecor]). The silver and blue snowy caps
 * have no mockup of their own: the silver and blue ornaments' colors on the snowy keys.
 *
 * Every legend keeps 4.5:1 on its key; the mockups measured it on the drawn image, the pictures and lights
 * included (SkinsTest checks the palettes).
 */
internal object Skins535 {
    private const val COLLECTION = "Skins"
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val FONT = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD)
    /** The contrast the suggestion text keeps on the deck. */
    private const val STRIP_CONTRAST = 4.5

    /** Room round the keys, so the fir branches along the top show. */
    private val ROOM = DeckFrame(FrameStyle.LINE, 0, widthDp = 0f, marginDp = 8)

    private fun theme(
        id: String,
        name: String,
        dark: Boolean,
        deck: Int,
        letter: KeyPalette,
        roles: Map<KeyRole, KeyPalette>,
        letters: List<KeyPalette> = emptyList(),
    ): KeyboardTheme {
        val punct = roles.getValue(KeyRole.PUNCT)
        // Every corner hint is in its key's legend color at full strength (fullHints): a softer, blended one
        // falls under 4.5:1 where the gloss or the face's light top lightens the cap, just where the hint lies
        // (NewYearHintsTest measures it on the drawn keys). The theme's own letter palette is the punctuation
        // keys'; the letters keep theirs by role.
        // The suggestions lie on the deck: the letters' legend where it reads there (white on a dark deck),
        // else the punctuation keys' (navy on the light silver and blue deck).
        val strip = listOf(letter.legend, punct.legend).firstOrNull { ThemeColors.contrast(it, deck) >= STRIP_CONTRAST }
            ?: ThemeColors.legendOn(deck)
        return KeyboardTheme(
            id = "${Skins.THEME_PREFIX}newyear_$id", name = name, dark = dark, deck = deck,
            letter = punct, function = roles.getValue(KeyRole.SHIFT), accent = roles.getValue(KeyRole.ENTER),
            hint = punct.legend, stripText = strip, popup = letter.top, popupText = letter.legend,
            collection = COLLECTION, roles = if (letters.isEmpty()) roles + (KeyRole.LETTER to letter) else roles, letters = letters,
            spread = if (letters.isEmpty()) KeyboardTheme.Spread.ROWS else KeyboardTheme.Spread.SCATTER,
            fullHints = true,
        )
    }

    /** Glass ornaments: gloss on the upper half, a glint, a thin metal rim, the face darker toward its bottom. */
    private fun glass(rimLight: Int, rimMid: Int, rimDark: Int, gloss: Float, decor: NewYearDecor) = KeyEffects(
        caps = listOf(
            CapEffect.FaceShade(top = 0x1EFFFFFF, bottom = 0x40000000),
            CapEffect.Gloss(alpha = gloss, share = 0.44f, insetDp = 3f),
            CapEffect.Rim(rimLight, rimMid, rimDark, widthDp = 1.3f),
            CapEffect.Glint(arcFrom = 200f, arcTo = 248f, arcDp = 1.3f, dotDp = 2.2f),
        ),
        newYear = decor,
    )

    /** Snowy caps: a soft face, lighter at the top, with a moulded edge. */
    private fun soft(decor: NewYearDecor) = KeyEffects(
        caps = listOf(
            CapEffect.FaceShade(top = 0x1AFFFFFF, bottom = 0x30000000),
            CapEffect.Bevel(light = 0x40FFFFFF, dark = 0x40000000, widthDp = 1f),
        ),
        newYear = decor,
    )

    private fun skin(id: String, name: Int, theme: KeyboardTheme, deck: DeckLook, effects: KeyEffects): Skin {
        val ornaments = effects.newYear?.ornaments == true
        return Skin(
            id = "newyear_$id", name = name, theme = theme,
            shape = if (ornaments) KeyShape.FLAT else KeyShape.CHICLET,
            outline = if (ornaments) KeyOutline.BAUBLE else KeyOutline.ROUNDED,
            corner = if (ornaments) null else 0.24f,
            effects = effects, deck = deck.copy(newYear = effects.newYear), font = FONT,
        )
    }

    // ---------- 1. Classic red and gold ----------

    private val RED = KeyPalette(0xFFB0182B.toInt(), 0xFF5E0812.toInt(), WHITE)
    private val GOLD = KeyPalette(0xFFD4A12A.toInt(), 0xFF7A560E.toInt(), 0xFF1E0E00.toInt())
    private val FIR = KeyPalette(0xFF1C6644.toInt(), 0xFF0A3320.toInt(), WHITE)
    private val WINE = KeyPalette(0xFF8C1022.toInt(), 0xFF4E0711.toInt(), 0xFFFFE7A6.toInt())
    private val RED_GOLD_ROLES = mapOf(
        KeyRole.DIGIT to GOLD, KeyRole.PUNCT to GOLD, KeyRole.SPACE to WINE,
        KeyRole.SHIFT to RED, KeyRole.DELETE to FIR, KeyRole.MODE to RED, KeyRole.EMOJI to FIR, KeyRole.ENTER to GOLD,
    )
    private val RED_GOLD_DECK = DeckLook(0xFF0F3D2C.toInt(), 0xFF06231A.toInt(), DeckTexture.NOISE, ink = 0xFF1D6046.toInt(),
        scaleDp = 36f, amount = 0.35f, seed = 535, frame = ROOM)
    private val RED_GOLD_COLORS = NewYearColors(
        flakes = listOf(0xC8FFFFFF.toInt(), 0x96E8F4FF.toInt()),
        twig = 0xFF5A3A1E.toInt(), needleDark = 0xFF1E5E34.toInt(), needleLight = 0xFF3C8A4E.toInt(), needleTip = 0xFF7CC47A.toInt(), tipShare = 0.25f,
        wire = 0xFF2C4A30.toInt(), wireShade = 0x66000000, socket = 0xFF1F3A22.toInt(),
        bulbs = listOf(0xFFFF4636.toInt(), 0xFFFFC93A.toInt(), 0xFF46D46E.toInt(), 0xFFFFF0C0.toInt(), 0xFF4FA8FF.toInt()),
        capLight = 0xFFFFF0B0.toInt(), capMid = 0xFFE0AE40.toInt(), capDark = 0xFF8A5E10.toInt(),
        badgeGround = 0xFFFFF7E2.toInt(), badgeRing = 0xFFD4A12A.toInt(), badgeInk = 0xFF5A0A14.toInt(),
    )

    val RED_GOLD = skin("red_gold", R.string.skin_newyear_red_gold,
        theme("red_gold", "New Year red and gold", true, 0xFF0B3022.toInt(), RED, RED_GOLD_ROLES), RED_GOLD_DECK,
        glass(0xFFFFEDB0.toInt(), 0xFFD9A63A.toInt(), 0xFF7A520C.toInt(), 0.55f, NewYearDecor(RED_GOLD_COLORS, ornaments = true)))

    val RED_GOLD_SNOW = skin("red_gold_snow", R.string.skin_newyear_red_gold_snow,
        theme("red_gold_snow", "New Year red and gold snowy", true, 0xFF0B3022.toInt(), RED, RED_GOLD_ROLES), RED_GOLD_DECK,
        soft(NewYearDecor(RED_GOLD_COLORS, ornaments = false, bulbDp = 6.5f)))

    // ---------- 2. Silver and blue ----------

    private val BLUE = KeyPalette(0xFF1D4E9E.toInt(), 0xFF0C2856.toInt(), WHITE)
    private val SILVER = KeyPalette(0xFFC9D2DE.toInt(), 0xFF7E8A9C.toInt(), 0xFF0A1630.toInt())
    private val NAVY = KeyPalette(0xFF173E7E.toInt(), 0xFF0A2048.toInt(), WHITE)
    private val SILVER_BLUE_ROLES = mapOf(
        KeyRole.DIGIT to SILVER, KeyRole.PUNCT to SILVER, KeyRole.SPACE to NAVY,
        KeyRole.SHIFT to NAVY, KeyRole.DELETE to NAVY, KeyRole.MODE to NAVY, KeyRole.EMOJI to NAVY, KeyRole.ENTER to SILVER,
    )
    private val SILVER_BLUE_DECK = DeckLook(0xFFE6F0FA.toInt(), 0xFFB7D0E8.toInt(), DeckTexture.NOISE, ink = WHITE,
        scaleDp = 40f, amount = 0.55f, seed = 536, frame = ROOM)
    private val SILVER_BLUE_COLORS = NewYearColors(
        flakes = listOf(0xFFFFFFFF.toInt(), 0xB47FA8D4.toInt()),
        twig = 0xFF5E5A56.toInt(), needleDark = 0xFF2C5E5C.toInt(), needleLight = 0xFF47857E.toInt(), needleTip = 0xFFF4FAFF.toInt(), tipShare = 0.5f,
        wire = 0xFF8C98AA.toInt(), wireShade = 0x55304060, socket = 0xFF6F7C90.toInt(),
        bulbs = listOf(0xFFFFFFFF.toInt(), 0xFF8AD6FF.toInt(), 0xFFB7C4FF.toInt(), 0xFF4E9CFF.toInt()),
        bulbOutline = 0x80506A8C.toInt(), glowReach = 1.5f, glowAlpha = 0x60,
        capLight = WHITE, capMid = 0xFFC4CDD9.toInt(), capDark = 0xFF6A7890.toInt(),
        goldLight = WHITE, goldDark = 0xFFA9B6C8.toInt(), goldEdge = 0xFF3E5070.toInt(), scarf = 0xFF2F6FD0.toInt(),
        giftLight = 0xFF3C7BE0.toInt(), giftDark = 0xFF1A4A9E.toInt(), ribbon = 0xFFEFF3F8.toInt(), ribbonEdge = 0xFF7D8BA0.toInt(),
        badgeGround = WHITE, badgeRing = 0xFF8C98AA.toInt(), badgeInk = 0xFF13254A.toInt(),
    )

    val SILVER_BLUE = skin("silver_blue", R.string.skin_newyear_silver_blue,
        theme("silver_blue", "New Year silver and blue", false, 0xFFD2E3F2.toInt(), BLUE, SILVER_BLUE_ROLES), SILVER_BLUE_DECK,
        glass(WHITE, 0xFFC4CDD9.toInt(), 0xFF6F7C90.toInt(), 0.48f, NewYearDecor(SILVER_BLUE_COLORS, ornaments = true, seed = 536)))

    val SILVER_BLUE_SNOW = skin("silver_blue_snow", R.string.skin_newyear_silver_blue_snow,
        theme("silver_blue_snow", "New Year silver and blue snowy", false, 0xFFD2E3F2.toInt(), BLUE, SILVER_BLUE_ROLES), SILVER_BLUE_DECK,
        soft(NewYearDecor(SILVER_BLUE_COLORS, ornaments = false, bulbDp = 6.5f, seed = 536)))

    // ---------- 3. Night ----------

    private const val CREAM = 0xFFFFF6E0.toInt()
    /** Jewel-colored glass in five hues, scattered over the letters. */
    private val JEWELS = listOf(
        KeyPalette(0xFF22307A.toInt(), 0xFF0E1440.toInt(), CREAM),
        KeyPalette(0xFF4E2066.toInt(), 0xFF240C33.toInt(), CREAM),
        KeyPalette(0xFF0F4E58.toInt(), 0xFF06262C.toInt(), CREAM),
        KeyPalette(0xFF661832.toInt(), 0xFF330816.toInt(), CREAM),
        KeyPalette(0xFF165232.toInt(), 0xFF082816.toInt(), CREAM),
    )
    private val MIDNIGHT = KeyPalette(0xFF1C2758.toInt(), 0xFF0A1030.toInt(), WHITE)
    private val NIGHT_ROLES = mapOf(
        KeyRole.PUNCT to MIDNIGHT, KeyRole.SPACE to MIDNIGHT,
        KeyRole.SHIFT to MIDNIGHT, KeyRole.DELETE to MIDNIGHT, KeyRole.MODE to MIDNIGHT, KeyRole.EMOJI to MIDNIGHT, KeyRole.ENTER to JEWELS[3],
    )
    private val NIGHT_DECK = DeckLook(0xFF0E1A3E.toInt(), 0xFF03061A.toInt(), DeckTexture.STARS, ink = 0xDCFFFFFF.toInt(), scaleDp = 9f, amount = 0.9f,
        seed = 537, layers = listOf(DeckLayer(DeckTexture.STARS, 0xB4AFC8FF.toInt(), scaleDp = 9f, amount = 0.8f, seed = 538)), frame = ROOM)
    private val NIGHT_COLORS = NewYearColors(
        flakes = listOf(0xB4D2E2FF.toInt(), 0x78FFFFFF),
        twig = 0xFF3A2A1E.toInt(), needleDark = 0xFF123A28.toInt(), needleLight = 0xFF225E40.toInt(), needleTip = 0xFF8FB8D0.toInt(), tipShare = 0.3f,
        wire = 0xFF2A3350.toInt(), wireShade = 0x80000000.toInt(), socket = 0xFF39425E.toInt(),
        bulbs = listOf(0xFFFF4FA3.toInt(), 0xFFFFB63A.toInt(), 0xFF3FE0FF.toInt(), 0xFF8CFF5A.toInt(), 0xFFB07CFF.toInt()),
        glowReach = 2.6f, glowAlpha = 0x90,
        capLight = 0xFFFFF0B0.toInt(), capMid = 0xFFE0AE40.toInt(), capDark = 0xFF8A5E10.toInt(),
        snowBottom = 0xFFD8E4F6.toInt(),
        badgeGround = 0xFFFFF3D6.toInt(), badgeRing = 0xFFE0AE40.toInt(), badgeInk = 0xFF1A1440.toInt(),
    )

    val NIGHT = skin("night", R.string.skin_newyear_night,
        theme("night", "New Year night", true, 0xFF081030.toInt(), JEWELS[0], NIGHT_ROLES, letters = JEWELS), NIGHT_DECK,
        glass(0xFFFFE6A8.toInt(), 0xFFB08A3A.toInt(), 0xFF5A4012.toInt(), 0.3f, NewYearDecor(NIGHT_COLORS, ornaments = true, flakeCount = 30, seed = 537)))

    val NIGHT_SNOW = skin("night_snow", R.string.skin_newyear_night_snow,
        theme("night_snow", "New Year night snowy", true, 0xFF081030.toInt(), JEWELS[0], NIGHT_ROLES, letters = JEWELS), NIGHT_DECK,
        soft(NewYearDecor(NIGHT_COLORS, ornaments = false, flakeCount = 30, bulbDp = 6.5f, seed = 537)))

    val ALL: List<Skin> = listOf(RED_GOLD, SILVER_BLUE, NIGHT, RED_GOLD_SNOW, SILVER_BLUE_SNOW, NIGHT_SNOW)
}
