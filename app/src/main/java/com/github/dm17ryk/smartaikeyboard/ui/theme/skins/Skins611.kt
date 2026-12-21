package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/**
 * The gem skins of #611: black step-cut crystals set in rose gold, gold or silver, and clear diamonds in
 * platinum, after their mockups. Generic gems only: no maker's cut, mark or setting copied. All four share one
 * sign: a glowing green emerald-cut Enter in the skin's own metal. Legends are serif capitals on the stone's
 * flat table, 4.5:1 or more on all of it, also pressed. A corner hint lies on a small plate of the table's color
 * set in the facets, as no one color reads on both their dark and light faces (see Skins611Test).
 */
internal object Skins611 {
    private const val COLLECTION = "Skins"

    private val ENTER = setOf(KeyRole.ENTER)
    private val NOT_ENTER = KeyRole.ALL - KeyRole.ENTER
    private val SPACE = setOf(KeyRole.SPACE)
    private val SERIF = SkinFont(LegendFont.PT_SERIF, LegendWeight.BOLD, uppercase = true)

    // The metals, light at the top through a dark band to a lighter foot, as the mockups' settings.
    private val ROSE = listOf(0xFFFFE4D6, 0xFFE8A894, 0xFF9C5C4E, 0xFFF4C6B4).map { it.toInt() }
    private val GOLD = listOf(0xFFFFEEB0, 0xFFDEAA4C, 0xFF926020, 0xFFEEC470).map { it.toInt() }
    private val SILVER = listOf(0xFFFCFDFF, 0xFFA8AEB8, 0xFF565C66, 0xFFE2E6EE).map { it.toInt() }
    private val PLATINUM = listOf(0xFFFCFCFE, 0xFFD0D4DC, 0xFF868C96, 0xFFEEF0F5).map { it.toInt() }

    // The black crystal's flat table, deep and nearly black; a faint gloss on its top left.
    private const val ONYX_TOP = 0xFF28282E.toInt()
    private const val ONYX_BOTTOM = 0xFF060608.toInt()

    // The emerald Enter of all four, with its dark green legend.
    private const val ENTER_INK = 0xFF042819.toInt()
    private val EMERALD_KEY = KeyPalette(0xFF88EEBC.toInt(), 0xFF38B878.toInt(), ENTER_INK)
    private const val SPARKLE = 0xEBFFFFFF.toInt()

    /** A black crystal in [metal], its facets lit up to [light], held by claws of [claw] (light, dark). */
    private fun onyx(metal: List<Int>, light: Int, glint: Int, claw: Pair<Long, Long>) = GemCut(
        metal = metal, dark = 0xFF020204.toInt(), light = light, tableTop = ONYX_TOP, tableBottom = ONYX_BOTTOM,
        edge = 0x28FFFFFF, outline = 0xE6000000.toInt(), clawLight = claw.first.toInt(), clawDark = claw.second.toInt(),
        gamma = 1.25f, flash = 0.14f, gloss = 34, inner = 0x18FFFFFF, glint = glint, sparkle = SPARKLE, plate = ONYX_TOP,
        roles = NOT_ENTER,
    )

    /** The emerald Enter in [metal], with claws of [claw], glowing green onto the deck. */
    private fun emerald(metal: List<Int>, claw: Pair<Long, Long>): List<CapEffect> = listOf(
        GemCut(
            metal = metal, dark = 0xFF023822.toInt(), light = 0xFFB0FFDA.toInt(), tableTop = 0xFF88EEBC.toInt(),
            tableBottom = 0xFF38B878.toInt(), edge = 0x5ADCFFEC, outline = 0xF0002E1C.toInt(),
            clawLight = claw.first.toInt(), clawDark = claw.second.toInt(), flash = 0.14f, gloss = 40,
            inner = 0x46E6FFF0, roles = ENTER,
        ),
        CapEffect.Halo(0xC828FF96.toInt(), spreadDp = 7f, roles = ENTER, under = true),
    )

    /** The rules either side of the space bar's mark, in [ink]. */
    private fun rules(ink: Int) = listOf(KeyDecor.Marks(SPACE, listOf(MarkKind.RULE), ink = ink, sizeDp = 60f, place = MarkPlace.FLANKS))

    /** A dark board lit faintly from the top right in [ray], a deep shadow under each stone. */
    private fun board(top: Int, bottom: Int, ray: Int) = DeckLook(top, bottom, DeckTexture.GRADIENT,
        glow = DeckGlow(ray, x = 0.88f, y = 0f, radius = 0.9f),
        bed = KeyBed(light = 0xD2000000.toInt(), blurDp = 3f, top = 0.1f, belowDp = 2.5f))

    private fun crystal(
        id: String, name: Int, title: String, metal: List<Int>, ink: Int, hint: Int, light: Int, glint: Int,
        claw: Pair<Long, Long>, divider: Int, ray: Int,
    ): Skin {
        val stone = KeyPalette(ONYX_TOP, ONYX_BOTTOM, ink)
        return Skin(
            id = id,
            name = name,
            theme = KeyboardTheme(
                id = "${Skins.THEME_PREFIX}$id", name = title, dark = true,
                deck = 0xFF141316.toInt(),
                letter = stone,
                function = stone,
                accent = EMERALD_KEY,
                hint = hint, stripText = ink, stripDivider = divider,
                popup = 0xFF1E1C22.toInt(), popupText = ink,
                collection = COLLECTION,
            ),
            shape = KeyShape.FLAT,
            outline = KeyOutline.NOTCHED,
            effects = KeyEffects(
                caps = emerald(metal, claw) + onyx(metal, light, glint, claw),
                decor = rules(ink),
            ),
            deck = board(0xFF1E1C20.toInt(), 0xFF020203.toInt(), ray),
            font = SERIF,
        )
    }

    val CRYSTAL_ROSE = crystal(
        "crystal_rose", R.string.skin_crystal_rose, "Black crystal, rose gold", ROSE,
        ink = 0xFFF8CEBE.toInt(), hint = 0xFFC8A296.toInt(), light = 0xFFCEA6A0.toInt(), glint = 0xFFEBDBD9.toInt(),
        claw = 0xFFFFE2D4 to 0xFF96584A, divider = 0x64E8A894, ray = 0x1ECEA6A0,
    )

    val CRYSTAL_GOLD = crystal(
        "crystal_gold", R.string.skin_crystal_gold, "Black crystal, gold", GOLD,
        ink = 0xFFF6D898.toInt(), hint = 0xFFC8B07A.toInt(), light = 0xFFD4BC84.toInt(), glint = 0xFFEEE4CE.toInt(),
        claw = 0xFFFFEEB0 to 0xFF8C5C1E, divider = 0x64DEAA4C, ray = 0x1ED4BC84,
    )

    val CRYSTAL_SILVER = crystal(
        "crystal_silver", R.string.skin_crystal_silver, "Black crystal, silver", SILVER,
        ink = 0xFFEAEEF4.toInt(), hint = 0xFFB4BAC4.toInt(), light = 0xFFC4CCDA.toInt(), glint = 0xFFE7EAF0.toInt(),
        claw = 0xFFFCFDFF to 0xFF606670, divider = 0x64A8AEB8, ray = 0x1EC4CCDA,
    )

    // ---------------------------------------------------------------- Clear diamond in platinum

    private const val DIAMOND_INK = 0xFF1E2432.toInt()
    private val DIAMOND = KeyPalette(0xFFFAFBFE.toInt(), 0xFFD4DAE6.toInt(), DIAMOND_INK)
    private val PLATINUM_CLAW = 0xFFFCFCFE to 0xFF787E88

    val DIAMOND_PLATINUM = Skin(
        id = "diamond_platinum",
        name = R.string.skin_diamond_platinum,
        theme = KeyboardTheme(
            id = "${Skins.THEME_PREFIX}diamond_platinum", name = "Clear diamond, platinum", dark = true,
            deck = 0xFF2A2E38.toInt(),
            letter = DIAMOND,
            function = DIAMOND,
            accent = EMERALD_KEY,
            hint = 0xFF4A5468.toInt(), stripText = 0xFFD6DCE8.toInt(), stripDivider = 0x64D0D4DC,
            popup = 0xFFFAFBFE.toInt(), popupText = DIAMOND_INK,
            collection = COLLECTION,
        ),
        shape = KeyShape.FLAT,
        outline = KeyOutline.NOTCHED,
        effects = KeyEffects(
            caps = emerald(PLATINUM, PLATINUM_CLAW) + GemCut(
                // A clear stone: bright facets with a faint pastel fire, a white table, the legend engraved dark.
                metal = PLATINUM, dark = 0xFF545E74.toInt(), light = 0xFFFFFFFF.toInt(), tableTop = 0xFFFAFBFE.toInt(),
                tableBottom = 0xFFD4DAE6.toInt(), edge = 0xAAFFFFFF.toInt(), outline = 0xEB464E60.toInt(),
                clawLight = PLATINUM_CLAW.first.toInt(), clawDark = PLATINUM_CLAW.second.toInt(), gamma = 0.9f, flash = 0.18f,
                fire = listOf(0xFFFFC4DE, 0xFFB8D8FF, 0xFFFFECB0, 0xFFBEF8DE).map { it.toInt() }, fireShare = 0.35f,
                inner = 0x3C78849C, sparkle = SPARKLE, plate = DIAMOND.top, roles = NOT_ENTER,
            ),
            decor = rules(DIAMOND_INK),
        ),
        deck = board(0xFF464C58.toInt(), 0xFF101218.toInt(), 0x28DCE6FF),
        font = SERIF,
    )

    val ALL = listOf(CRYSTAL_ROSE, CRYSTAL_GOLD, CRYSTAL_SILVER, DIAMOND_PLATINUM)
}
