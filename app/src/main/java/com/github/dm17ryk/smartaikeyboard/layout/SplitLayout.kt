package com.github.dm17ryk.smartaikeyboard.layout

import kotlin.math.roundToInt

/**
 * The split keyboard's rows (#1123): two halves at the screen's edges with a gap between them. Pure, so the
 * keyboard's view, the settings, the corrector's key places and the tests share one rule.
 */
object SplitLayout {
    /** The split keyboard is offered from this window width; a narrower one shows Standard and keeps the choice. */
    const val MIN_WINDOW_DP = 600

    /** A half is at least this wide, so seven keys across it (a row of 12 with its middle doubled) stay 38 dp wide. */
    const val MIN_HALF_DP = 266

    /** The gap's width in percent of the keys' row, as set; a narrow window makes it narrower ([MIN_HALF_DP]). */
    val GAP_RANGE = 10..50
    const val GAP_STEP = 5
    const val DEFAULT_GAP_PCT = 30

    /** The keys of one row on each half; [doubled] of them, the last of [left] and the first of [right], are the same. */
    data class Halves<T>(val left: List<T>, val right: List<T>, val doubled: Int)

    /** How the user wants it: the gap's width in percent, and whether the middle letters stand on both halves. */
    data class Choice(val gapPct: Int = DEFAULT_GAP_PCT, val doubleMiddle: Boolean = true)

    fun fits(windowDp: Float): Boolean = windowDp >= MIN_WINDOW_DP

    /**
     * How far into a gap of [gap] a half's inner keys still take a press: one key's width ([key]), where the
     * standard keyboard has the next key, and never past the gap's middle. In any one unit.
     */
    fun reach(gap: Double, key: Double): Double = minOf(key, gap / 2).coerceAtLeast(0.0)

    /** [reach] in whole pixels. */
    fun reachPx(gapPx: Int, keyPx: Int): Int = reach(gapPx.toDouble(), keyPx.toDouble()).toInt()

    /**
     * Parts [keys] in the middle. With [doubleMiddle] the middle letter of an odd row, or the two of an even
     * one, stand on both halves, so both have as many keys; without it an odd row's middle key is on the left.
     */
    fun <T> halves(keys: List<T>, doubleMiddle: Boolean): Halves<T> {
        val each = if (doubleMiddle && keys.size > 1) keys.size / 2 + 1 else (keys.size + 1) / 2
        val right = if (doubleMiddle && keys.size > 1) each else keys.size - each
        return Halves(keys.take(each), keys.takeLast(right), each + right - keys.size)
    }

    /** The width of one half of a row [rowPx] wide with a gap of [gapPct] percent of it. */
    fun halfPx(rowPx: Int, density: Float, gapPct: Int): Int {
        val wanted = (rowPx * (100 - gapPct.coerceIn(GAP_RANGE)) / 200f).roundToInt()
        return wanted.coerceAtLeast((MIN_HALF_DP * density).roundToInt()).coerceAtMost(rowPx / 2)
    }
}
