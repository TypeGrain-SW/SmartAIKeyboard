package com.github.dm17ryk.smartaikeyboard.ui.theme

import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R

/**
 * The metal of a round key's rim and wall (#435, see [KeyShape.rimmed]): the theme's own (see
 * [KeyboardTheme.metal]), or one chosen on Keys & look.
 */
enum class RimColor(val metal: Metal?, @StringRes val label: Int) {
    THEME(null, R.string.rim_theme),
    GOLD(Metal.GOLD, R.string.rim_gold),
    SILVER(Metal.CHROME, R.string.rim_silver),
    COPPER(Metal.COPPER, R.string.rim_copper),
    BRASS(Metal.BRASS, R.string.rim_brass),
    ROSE_GOLD(Metal.ROSE_GOLD, R.string.rim_rose_gold),
    BLACK_CHROME(Metal.BLACK_CHROME, R.string.rim_black_chrome),
    BRONZE(Metal.BRONZE, R.string.rim_bronze),
    PEWTER(Metal.PEWTER, R.string.rim_pewter);

    companion object {
        /** Unknown or missing (saved before #435, or by a newer version): the theme's own. */
        fun byName(name: String?): RimColor = entries.firstOrNull { it.name == name } ?: THEME
    }
}

/** How the metal of a round key's rim and wall is finished (#435); [THEME] is the polish they always had. */
enum class RimFinish(@StringRes val label: Int) {
    THEME(R.string.rim_theme),
    /** Mirror polish: a sharp bright band on the rim and the wall. */
    GLOSSY(R.string.rim_glossy),
    /** Brushed metal: softer, lower-contrast light with fine streaks. */
    MATTE(R.string.rim_matte),
    /** Old metal: tarnished and darker, a dull highlight, patina spots and rubbed lighter edges. */
    WORN(R.string.rim_worn);

    companion object {
        fun byName(name: String?): RimFinish = entries.firstOrNull { it.name == name } ?: THEME
    }
}
