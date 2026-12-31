package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TabletKeys

/**
 * The shapes the keyboard has on a screen (#1132), in dp: the width its keys share and the distance of two rows.
 * A finger scatters as far in dp on each as on the phone upright, where the typist was fitted
 * ([TypistKind.TABLET] scatters further). The corrector gets the key places the app gives it there.
 */
internal enum class SimShape(val id: String, private val keysDp: Double, private val rowDp: Double, private val tablet: Boolean) {
    PHONE("phone", PHONE_DP, PHONE_ROW_DP, false),

    /** Rows at their lowest, 43 dp, and letters at most 1.5 times as wide as that (KeyboardSize.MAX_LETTER_ASPECT). */
    PHONE_SIDEWAYS("phone-sideways", 645.0, 43.0, false),

    /** A 10 inch tablet, as in [TabletKeysEvalTest]. */
    TABLET("tablet", 788.0, PHONE_ROW_DP, true),
    TABLET_SIDEWAYS("tablet-sideways", 1088.0, PHONE_ROW_DP, true);

    /** The simulator's units in one dp: rows are [SimKeyboard.ROW_HEIGHT] apart. */
    private val unit = SimKeyboard.ROW_HEIGHT / rowDp

    fun keyboard(lang: SimLanguage): SimKeyboard {
        if (this == PHONE) return lang.keyboard()
        val letters = lang.letterRows.map { it.size }
        val space = if (tablet) TABLET_SPACE else TabletKeys(BEFORE_SPACE_DP / keysDp, 1 - AFTER_SPACE_DP / keysDp)
        return SimKeyboard(
            lang.letterRows, lang.shiftKey,
            physicalWidth = keysDp * unit,
            scatterUnit = PHONE_DP / letters.max() * unit,
            casing = Casing.of(lang.code),
            drawn = DrawnKeys.phoneRows(letters, lang.shiftKey, space.spaceStart, space.spaceEnd),
            scatterRows = PHONE_ROW_DP / rowDp,
        )
    }

    /** The corrector of [lang] for this shape: its own one, as the key places stay in it. */
    fun corrector(lang: SimLanguage): Corrector = when {
        this == PHONE -> lang.corrector
        tablet -> lang.newCorrector().apply { useGeometry(KeyGeometry.tablet(lang.letterRows, lang.shiftKey, TABLET_SPACE)) }
        else -> lang.newCorrector().apply { useGeometry(KeyGeometry.standard(lang.letterRows, lang.shiftKey)) }
    }

    companion object {
        /** The bottom row's keys before and after the space bar, and a tablet's arrow key at each side of it (#1124). */
        private const val BEFORE_SPACE_DP = 132.0
        private const val AFTER_SPACE_DP = 104.0
        private const val ARROW_DP = 32.0
        private const val PHONE_BOTTOM_DP = 399.0
        private val TABLET_SPACE =
            TabletKeys((BEFORE_SPACE_DP + ARROW_DP) / PHONE_BOTTOM_DP, 1 - (AFTER_SPACE_DP + ARROW_DP) / PHONE_BOTTOM_DP)

        /** The shapes of [spec]: names with commas between, or "all". */
        fun parse(spec: String): List<SimShape> = if (spec == "all") entries else spec.split(',').map { it.trim() }.map { name ->
            entries.firstOrNull { it.id == name } ?: error("no shape '$name': ${entries.map { it.id }}")
        }
    }
}

private const val PHONE_DP = 411.0
private const val PHONE_ROW_DP = 54.0
