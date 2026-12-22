package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.Metal

/**
 * The steampunk typewriter skins of #522, phase 1: Walnut typewriter, Black lacquer and gold, Rose copper and
 * leather. Every key is a round typewriter cap ([CapEffect.TypeCap]): a metal ring round a paper or glass top on
 * a short stem; 123, the space bar and Enter are plates with the same ring and top. The colors are the mockups'
 * own (their renderer's numbers); every legend passes 4.5:1 on its top as drawn (see Skins522Test).
 */
internal object Skins522 {
    private const val COLLECTION = "Skins"

    /** The wide keys, plates on these skins; every other key is round. */
    val PLATES: Set<KeyRole> = setOf(KeyRole.MODE, KeyRole.SPACE, KeyRole.ENTER)
    private val ROUND: Set<KeyRole> = KeyRole.ALL - PLATES

    /** [cap] on the round keys and as plates on the wide ones. */
    private fun caps(cap: CapEffect.TypeCap) = listOf(cap.copy(roles = ROUND), cap.copy(plate = true, roles = PLATES))

    // ------------------------------------------------------------------ walnut and brass
    const val PAPER = 0xFFF4E8C8.toInt()
    /** The paper's darker grain: the mockup's paper runs between it and [PAPER]. */
    const val PAPER_GRAIN = 0xFFD6C49C.toInt()
    const val WALNUT_INK = 0xFF281A0E.toInt()
    private val PAPER_TOP = KeyPalette(PAPER, 0xFFA8946C.toInt(), WALNUT_INK)

    val WALNUT = Skin(
        id = "steam_walnut",
        name = R.string.skin_steam_walnut,
        descriptionRes = R.string.skin_steam_walnut_description,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}steam_walnut", name = "Walnut typewriter", dark = true,
            deck = 0xFF4A2A16.toInt(),
            letter = PAPER_TOP, function = PAPER_TOP, accent = PAPER_TOP,
            hint = 0xFF5A4630.toInt(), stripText = 0xFFECCE8C.toInt(), stripDivider = 0xFFD4A84C.toInt(),
            popup = 0xFF5A3A22.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION, metal = Metal.BRASS,
        ),
        shape = KeyShape.TYPEWRITER,
        effects = KeyEffects(caps = caps(CapEffect.TypeCap(RingMetal.BRASS, stem = 0xFF2E1A0A.toInt(), grain = PAPER_GRAIN))),
        // Walnut: wavy grain over long streaks, between the mockup's dark and light browns; a brass rail under the strip.
        deck = DeckLook(
            0xFF361E10.toInt(), texture = DeckTexture.WOOD, ink = 0xFF784626.toInt(), scaleDp = 5.3f, amount = 0.5f, seed = 522,
            layers = listOf(DeckLayer(DeckTexture.BRUSHED, 0xFF784626.toInt(), scaleDp = 2f, amount = 0.45f, seed = 523)),
            frame = DeckFrame(FrameStyle.TOP_RAIL, 0xFFD4A84C.toInt(), widthDp = 1.9f, insetDp = 0f),
        ),
        font = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true),
    )

    // ------------------------------------------------------------------ black lacquer and gold
    const val GLASS_TOP = 0xFF28282E.toInt()
    const val GLASS_BOTTOM = 0xFF0A0A0C.toInt()
    const val WHITE_INK = 0xFFF4F2EC.toInt()
    const val GOLD_INK = 0xFFE8C464.toInt()
    private val GLASS = KeyPalette(GLASS_TOP, GLASS_BOTTOM, WHITE_INK)
    private val GLASS_CAP = CapEffect.TypeCap(
        RingMetal.CHROME, stem = 0xFF0E0E10.toInt(), faceBottom = GLASS_BOTTOM, dome = 0x2DFFFFFF, innerLine = 0xA0000000.toInt(),
    )

    val BLACK_GOLD = Skin(
        id = "steam_black_gold",
        name = R.string.skin_steam_black_gold,
        descriptionRes = R.string.skin_steam_black_gold_description,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}steam_black_gold", name = "Black lacquer and gold", dark = true,
            deck = 0xFF141416.toInt(),
            letter = GLASS, function = GLASS, accent = GLASS,
            hint = 0xFFCDCDD2.toInt(), stripText = 0xFFE8C878.toInt(), stripDivider = 0xFFD6AC46.toInt(),
            popup = 0xFF2A2A2E.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION, metal = Metal.CHROME,
            // The space bar's word in gold, as its ring.
            roles = mapOf(KeyRole.SPACE to GLASS.copy(legend = GOLD_INK)),
        ),
        shape = KeyShape.TYPEWRITER,
        effects = KeyEffects(caps = listOf(
            GLASS_CAP.copy(roles = ROUND),
            GLASS_CAP.copy(plate = true, roles = PLATES - KeyRole.SPACE),
            GLASS_CAP.copy(ring = RingMetal.GOLD, plate = true, roles = setOf(KeyRole.SPACE)),
        )),
        // Black lacquer, lighter at the top, in a polished gold frame.
        deck = DeckLook(
            0xFF1E1E22.toInt(), 0xFF08080A.toInt(),
            frame = DeckFrame(FrameStyle.SQUARE, 0xFFE2B648.toInt(), widthDp = 2.3f, insetDp = 0f, marginDp = 2),
        ),
        font = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true),
    )

    // ------------------------------------------------------------------ rose copper and leather
    const val ROSE_TOP = 0xFF222022.toInt()
    const val ROSE_BOTTOM = 0xFF0E0D0E.toInt()
    const val ROSE_INK = 0xFFF6E2D6.toInt()
    const val ROSE_SPACE_INK = 0xFFECB296.toInt()
    private val ROSE_FACE = KeyPalette(ROSE_TOP, ROSE_BOTTOM, ROSE_INK)

    val ROSE_COPPER = Skin(
        id = "steam_rose_copper",
        name = R.string.skin_steam_rose_copper,
        descriptionRes = R.string.skin_steam_rose_copper_description,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}steam_rose_copper", name = "Rose copper and leather", dark = true,
            deck = 0xFF1A1A1C.toInt(),
            letter = ROSE_FACE, function = ROSE_FACE, accent = ROSE_FACE,
            hint = 0xFFD8BCAC.toInt(), stripText = 0xFFECBAA0.toInt(), stripDivider = 0xFFECB49C.toInt(),
            popup = 0xFF2A2628.toInt(), popupText = 0xFFFFFFFF.toInt(),
            collection = COLLECTION, metal = Metal.ROSE_GOLD,
            roles = mapOf(KeyRole.SPACE to ROSE_FACE.copy(legend = ROSE_SPACE_INK)),
        ),
        shape = KeyShape.TYPEWRITER,
        effects = KeyEffects(caps = caps(
            CapEffect.TypeCap(RingMetal.ROSE, stem = 0xFF3C1E16.toInt(), faceBottom = ROSE_BOTTOM, dome = 0x28FFFFFF, pill = true),
        )),
        // Black pebble leather in a rose-copper frame.
        deck = DeckLook(
            0xFF0E0E10.toInt(), texture = DeckTexture.NOISE, ink = 0xFF34343A.toInt(), scaleDp = 0.9f, amount = 1f, seed = 524,
            layers = listOf(DeckLayer(DeckTexture.GRAIN, 0xFF000000.toInt(), amount = 0.35f, seed = 525)),
            frame = DeckFrame(FrameStyle.SQUARE, 0xFFDE9678.toInt(), widthDp = 2.7f, insetDp = 0f, marginDp = 2),
        ),
        font = SkinFont(LegendFont.OSWALD, LegendWeight.MEDIUM, uppercase = true),
    )

    val ALL: List<Skin> = listOf(WALNUT, BLACK_GOLD, ROSE_COPPER)
}
