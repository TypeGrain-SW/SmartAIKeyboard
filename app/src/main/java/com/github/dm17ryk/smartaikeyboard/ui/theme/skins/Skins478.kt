package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The glowing sci-fi skins of #478: Hologram HUD, Laser and Phosphor terminal, after their mockups (sizes in
 * docs/skins.md). Every key but Enter takes the letters' look; Enter has its own where the mockup gives it one.
 */
internal object Skins478 {
    private const val COLLECTION = "Skins"
    private val REST = KeyRole.ALL - KeyRole.ENTER
    private val ENTER = setOf(KeyRole.ENTER)

    // ------------------------------------------------------------------ Hologram HUD ---
    private const val HUD_CYAN = 0xFF3CE1FF.toInt()
    private const val HUD_ORANGE = 0xFFFF9628.toInt()
    private val HUD_KEY = KeyPalette(0xFF061A24.toInt(), 0xFF01070B.toInt(), 0xFFDCFAFF.toInt())
    private val HUD_ENTER = KeyPalette(0xFF1E1810.toInt(), 0xFF0A0805.toInt(), 0xFFFFD7AA.toInt())

    val HOLO_HUD = Skin(
        id = "holo_hud",
        name = R.string.skin_holo_hud,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}holo_hud", name = "Hologram HUD", dark = true,
            deck = 0xFF03080D.toInt(),
            letter = HUD_KEY,
            function = HUD_KEY,
            accent = HUD_ENTER,
            hint = 0xFF8CD2E6.toInt(), stripText = 0xFFAAF0FF.toInt(), stripDivider = 0x503CE1FF,
            popup = 0xFF0A2430.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.104f,
        effects = KeyEffects(
            caps = listOf(
                // A wide soft halo round every key, as the mockup's blurred outline light: drawn under all the
                // keys, so it spreads over the gaps.
                CapEffect.Halo(0xA03CE1FF.toInt(), spreadDp = 5f, roles = REST, under = true),
                CapEffect.Halo(0xA0FF9628.toInt(), spreadDp = 5f, roles = ENTER, under = true),
                CapEffect.GlowOutline(HUD_CYAN, widthDp = 1.2f, glowDp = 2.6f, roles = REST),
                CapEffect.GlowOutline(HUD_ORANGE, widthDp = 1.2f, glowDp = 2.6f, roles = ENTER),
                CapEffect.Rim(0xFFAFF5FF.toInt(), 0xFF8CEBFF.toInt(), 0xFF5ADCFF.toInt(), widthDp = 0.8f, roles = REST),
                CapEffect.Rim(0xFFFFCD96.toInt(), 0xFFFFB46E.toInt(), 0xFFFF9628.toInt(), widthDp = 0.8f, roles = ENTER),
                // The glow seeping in from the edge, as the mockup's faces light up toward their outline.
                CapEffect.InnerLine(0x403CE1FF, insetDp = 1.6f, widthDp = 2.2f, roles = REST),
                CapEffect.InnerLine(0x40FF9628, insetDp = 1.6f, widthDp = 2.2f, roles = ENTER),
            ),
            legendGlow = LegendGlow(0xB43CE1FF.toInt(), radiusDp = 2.6f),
        ),
        deck = DeckLook(
            0xFF03070C.toInt(), 0xFF020C14.toInt(), DeckTexture.SCANLINES, ink = 0xFF78DCFF.toInt(), scaleDp = 1.5f, amount = 0.07f,
            glow = DeckGlow(0x5000AAFF, x = 0.5f, y = 1.08f, radius = 0.75f),
            // The housing: a notched, chamfered frame round the keys with a lighter plate inside it.
            frame = DeckFrame(
                FrameStyle.NOTCHED, 0xC83CE1FF.toInt(), widthDp = 0.9f, insetDp = 1.9f, glowDp = 2.4f,
                fill = 0x2A1EA0D2, marginDp = 5,
            ),
            // The suggestion strip is a readout of its own: a chamfered frame with ticks and corner brackets.
            stripFrame = DeckFrame(FrameStyle.HUD, 0xE63CE1FF.toInt(), widthDp = 0.75f, insetDp = 3f, glowDp = 2f),
        ),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.BOLD),
    )

    // ------------------------------------------------------------------ Laser ---
    private const val LASER_RED = 0xFFFF2E24.toInt()
    private val LASER_KEY = KeyPalette(0xFF2A0709.toInt(), 0xFF100204.toInt(), 0xFFFF7869.toInt())

    val LASER = Skin(
        id = "laser",
        name = R.string.skin_laser,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}laser", name = "Laser", dark = true,
            deck = 0xFF080305.toInt(),
            letter = LASER_KEY,
            function = LASER_KEY,
            accent = LASER_KEY,
            hint = 0xFFFF9A8C.toInt(), stripText = 0xFFFF7864.toInt(), stripDivider = 0x5AFF3C28,
            popup = 0xFF3A0C0E.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.ORB,
        effects = KeyEffects(
            caps = listOf(
                // Projected light: the deck's red glow shows through the faint disc of each key.
                CapEffect.Translucent(alpha = 0.4f, gloss = false),
                // A wide red halo under the keys (the discs keep their full size) and a sparkling, uneven beam
                // along the outline.
                CapEffect.Halo(0xFFFF2E24.toInt(), spreadDp = 8f, under = true),
                CapEffect.GlowOutline(LASER_RED, widthDp = 1.3f, glowDp = 3f),
                CapEffect.Rim(0xFFFF6E5A.toInt(), 0xFFFF6E5A.toInt(), 0xFFFF6E5A.toInt(), widthDp = 0.75f),
                SparkEdge(0xE6FFBEAA.toInt(), spacingDp = 1.2f, sizeDp = 0.5f, jitterDp = 0.9f),
            ),
            legendGlow = LegendGlow(0xFFFF2E24.toInt(), radiusDp = 2.3f),
        ),
        deck = DeckLook(0xFF080305.toInt(), glow = DeckGlow(0xFF56090C.toInt(), x = 0.5f, y = 0.6f, radius = 0.95f)),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.BOLD),
    )

    // ------------------------------------------------------------------ Phosphor terminal ---
    private const val PHOSPHOR_GREEN = 0xFF46FF82.toInt()
    private val PHOSPHOR_KEY = KeyPalette(0xFF020C06.toInt(), 0xFF010402.toInt(), 0xFF96FFAF.toInt())

    val PHOSPHOR = Skin(
        id = "phosphor",
        name = R.string.skin_phosphor,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}phosphor", name = "Phosphor terminal", dark = true,
            deck = 0xFF020905.toInt(),
            letter = PHOSPHOR_KEY,
            function = PHOSPHOR_KEY,
            accent = PHOSPHOR_KEY,
            hint = 0xFF78D296.toInt(), stripText = 0xFF96FFAF.toInt(), stripDivider = 0x5046FF82,
            popup = 0xFF0A2814.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        corner = 0.035f,
        effects = KeyEffects(
            caps = listOf(
                CapEffect.Halo(0x6E46FF82, spreadDp = 4f, under = true),
                CapEffect.GlowOutline(PHOSPHOR_GREEN, widthDp = 1.1f, glowDp = 1.3f),
                CapEffect.Rim(0xFF5AF08C.toInt(), 0xFF5AF08C.toInt(), 0xFF5AF08C.toInt(), widthDp = 0.75f),
                // A pressed key lights up green under hatching; the legend stays readable on it.
                PressHatch(ground = 0xFF14643A.toInt(), ink = 0xC846FF82.toInt()),
                // The screen's scanlines run over the keys too.
                FaceScanlines(0x46000000),
            ),
            legendGlow = LegendGlow(0xFF46FF82.toInt(), radiusDp = 2.2f),
        ),
        deck = DeckLook(
            0xFF020905.toInt(), texture = DeckTexture.CIRCUIT, ink = 0xFF28BE5A.toInt(), scaleDp = 9f, amount = 0.25f, seed = 478,
            layers = listOf(DeckLayer(DeckTexture.SCANLINES, 0xFF000000.toInt(), scaleDp = 1.15f, amount = 0.27f)),
            glow = DeckGlow(0x780A3C1E, x = 0.5f, y = 0.55f, radius = 0.8f),
            // Room round the keys, so the viewfinder's corner brackets show.
            frame = DeckFrame(FrameStyle.BRACKETS, PHOSPHOR_GREEN, widthDp = 1.5f, insetDp = 1.5f, glowDp = 2.3f, marginDp = 5),
        ),
        // A thin terminal monospace, as on the mockup (a pixel font is too heavy at key size).
        font = SkinFont(LegendFont.COUSINE, LegendWeight.REGULAR, uppercase = true),
    )

    val ALL: List<Skin> = listOf(HOLO_HUD, LASER, PHOSPHOR)
}
