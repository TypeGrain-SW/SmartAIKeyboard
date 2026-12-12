package com.github.dm17ryk.smartaikeyboard.ime

import kotlin.math.roundToInt

/** One-handed mode (#30): off, or narrower keys docked to the left or right edge. */
enum class OneHandedMode(val title: String) {
    OFF("Off"),
    LEFT("Left"),
    RIGHT("Right"),
}

/**
 * The decisions behind one-handed mode, kept free of Android types so they can be tested: the saved
 * value, which side comes next, and how the width is shared between the keys and the side strip.
 */
object OneHanded {
    /** The share of the width the keys keep in one-handed mode. */
    const val KEYS_SHARE = 0.8f

    /**
     * The side strip is at least this wide, so its buttons stay easy to hit. Only on a row narrower
     * than twice this does it get less: then it takes half the row (see [split]).
     */
    const val MIN_STRIP_DP = 48

    /**
     * The side strip is at most this wide (#268): its buttons, [MIN_STRIP_DP] wide in its middle, are
     * then at most a button's width from the keys, where the thumb on the keys reaches them. A wider
     * row keeps the rest as [Split.sparePx], past the strip, away from the keys.
     */
    const val MAX_STRIP_DP = 2 * MIN_STRIP_DP

    /**
     * The keys are never wider than this. A phone held upright is narrower, so this only matters on a
     * wide screen (landscape, a tablet), where 80% would still be out of reach of one thumb.
     */
    const val MAX_KEYS_DP = 420

    /**
     * The fixed-width keys of the bottom row (123, emoji, comma, dot, Enter) are sized for a phone this
     * wide; narrower keys shrink them in step, so the space bar keeps its share of the row.
     */
    const val PHONE_WIDTH_DP = 360

    /** The narrowest row that can be split: one px each for the keys and the strip. */
    const val MIN_SPLIT_PX = 2

    /** The side the keyboard docks to when one-handed mode is first turned on. */
    val DEFAULT_SIDE = OneHandedMode.RIGHT

    /** The saved mode ("LEFT"); anything missing or unknown is [OneHandedMode.OFF]. */
    fun parse(saved: String?): OneHandedMode =
        OneHandedMode.entries.firstOrNull { it.name == saved?.trim() } ?: OneHandedMode.OFF

    /** The saved side; anything that is not LEFT or RIGHT is [DEFAULT_SIDE]. */
    fun parseSide(saved: String?): OneHandedMode = parse(saved).takeIf { it != OneHandedMode.OFF } ?: DEFAULT_SIDE

    fun format(mode: OneHandedMode): String = mode.name

    /** The tool's tap: off goes to [lastSide] (the side used last time), on goes off. */
    fun toggle(mode: OneHandedMode, lastSide: OneHandedMode): OneHandedMode = when (mode) {
        OneHandedMode.OFF -> if (lastSide == OneHandedMode.OFF) DEFAULT_SIDE else lastSide
        else -> OneHandedMode.OFF
    }

    /** The strip's "other side" button. Off stays off. */
    fun swap(mode: OneHandedMode): OneHandedMode = when (mode) {
        OneHandedMode.LEFT -> OneHandedMode.RIGHT
        OneHandedMode.RIGHT -> OneHandedMode.LEFT
        OneHandedMode.OFF -> OneHandedMode.OFF
    }

    /**
     * How a row [widthPx] wide is shared in [mode].
     *
     * @property keysPx the width of the keys (and the toolbar and panels above and in place of them).
     * @property stripPx the width of the side strip with the buttons; 0 when the mode is off.
     * @property stripFirst true when the strip is on the left, that is, the keys dock to the right.
     * @property bottomKeyScale how much the fixed-width bottom-row keys shrink; 1 when off (also with the
     *   keys in the middle of a wide row: they are wider than a phone).
     * @property sparePx the room the keys and the strip leave on a row wider than they need. Off, on a
     *   row wider than the keys may be (#264): the keys sit in the middle with half of it at each side.
     *   One-handed, on a row wider than the keys and the widest strip ([MAX_STRIP_DP], #268): it lies
     *   past the strip, on the side away from the keys, so the strip's buttons stay next to the keys.
     *   0 when the keys (and the strip) fill the row.
     */
    data class Split(
        val keysPx: Int,
        val stripPx: Int,
        val stripFirst: Boolean,
        val bottomKeyScale: Float,
        val sparePx: Int = 0,
    ) {
        /**
         * The row the keyboard view rates its letters against (gaps, vibration): the same [keysPx]
         * the strip leaves the keys when one-handed or a wide row leaves them when off, 0 (the whole
         * screen, as before) when they fill the row.
         */
        val keysWidthPx: Int get() = if (stripPx > 0 || sparePx > 0) keysPx else 0
    }

    /**
     * Shares [widthPx] (a screen [density] px per dp) between the keys and the side strip. A row
     * narrower than [MIN_SPLIT_PX] has no room for both, so it is laid out as if the mode were off,
     * consistently: no strip, full-width keys and their full-width ratings.
     *
     * The keys are never wider than [maxKeysPx] ([com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize.maxKeysWidthPx],
     * #264): when off, a wider row keeps the rest as [Split.sparePx], beside the keys in the middle.
     *
     * One-handed, the keys stay at the screen's edge, where the hand holding it is, and the strip right
     * next to them, at most [MAX_STRIP_DP] wide (#268); what the keys and the strip leave on a wide row
     * (a phone turned sideways, a tablet) is [Split.sparePx], past the strip.
     */
    fun split(mode: OneHandedMode, widthPx: Int, density: Float, maxKeysPx: Int = Int.MAX_VALUE): Split {
        if (mode == OneHandedMode.OFF || widthPx < MIN_SPLIT_PX) return centred(widthPx.coerceAtLeast(0), density, maxKeysPx)
        val minStrip = (MIN_STRIP_DP * density).roundToInt()
        val maxKeys = minOf((MAX_KEYS_DP * density).roundToInt(), maxKeysPx)
        // The keys leave the larger of: what [KEYS_SHARE] leaves, the [MIN_STRIP_DP] minimum, and what
        // the [MAX_KEYS_DP] cap leaves. Only the minimum is limited to half the row, so a tiny row is not
        // all strip; the cap is not, so the keys stay within one thumb's reach on any row.
        val besideKeys = maxOf(
            widthPx - (widthPx * KEYS_SHARE).roundToInt(),
            minOf(minStrip, widthPx / 2),
            widthPx - maxKeys,
        )
        // The strip takes at most [MAX_STRIP_DP] of it, so its buttons stay next to the keys (#268).
        val strip = minOf(besideKeys, (MAX_STRIP_DP * density).roundToInt())
        val keys = widthPx - besideKeys
        return Split(
            keysPx = keys,
            stripPx = strip,
            stripFirst = mode == OneHandedMode.RIGHT,
            bottomKeyScale = bottomKeyScale(keys, density),
            sparePx = besideKeys - strip,
        )
    }

    /** Off: the whole row [widthPx] for the keys, or [maxKeysPx] of it in its middle when it is wider. */
    private fun centred(widthPx: Int, density: Float, maxKeysPx: Int): Split {
        val keys = minOf(widthPx, maxKeysPx.coerceAtLeast(0))
        val spare = widthPx - keys
        return Split(keys, 0, false, if (spare > 0) bottomKeyScale(keys, density) else 1f, sparePx = spare)
    }

    /** How much the bottom row's fixed-width keys shrink in keys [keysPx] wide: not at all from a phone's width up. */
    private fun bottomKeyScale(keysPx: Int, density: Float): Float = (keysPx / density / PHONE_WIDTH_DP).coerceAtMost(1f)
}
