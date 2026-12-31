package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A typist fitted to real typing ([TypistModel], #250), on any layout. Each press:
 * - comes some time after the previous one (the fitted timing for the distance moved), and is lost
 *   with the fitted chance for that time;
 * - lands at the fitted offset of its key (or of the key's place on the keyboard, for a layout the
 *   logs do not cover), shifted and spread by the move from the previous key;
 * - may register twice, or bring an extra press of a neighbouring key;
 * and letters next to each other may come out swapped. Offsets are in key widths, so they are scaled
 * to this layout's key widths, and their height to its rows.
 *
 * A [kind] of person with more than one finger has each on its own side: a move starts where that finger was.
 *
 * [layoutId] is the phone layout [keyboard] shows ("en", "ru", "he"), for the per-key offsets; null
 * for any other layout. All chances come from [model]; [rnd] makes a run reproducible.
 */
internal class FittedTypist(
    private val keyboard: SimKeyboard,
    fitted: TypistModel,
    private val rnd: Random,
    private val layoutId: String?,
    private val kind: TypistKind = TypistKind.OWNER,
) : SimTypist {

    override val name: String get() = kind.id

    private val model = kind.of(fitted)

    /** Where each finger pressed last; one finger does all when the [kind] has one. */
    private val previous = arrayOfNulls<Pair<Double, Double>>(kind.fingers)
    private var finger = 0
    /** The row of the letter pressed last ([TypistModel.rowName]). */
    private var previousRow: String? = null
    private var previousWasSpace = false

    private val yScale = SimKeyboard.ROW_HEIGHT / model.keyHeight * keyboard.scatterRows
    private val lastRowY = keyboard.space.second - SimKeyboard.SPACE_ROW_EXTRA - SimKeyboard.ROW_HEIGHT

    private fun rate(kind: SlipKind) = model.slips.getValue(kind).rate

    override fun order(run: String): String {
        if (run.length < 2) return run
        val chars = run.toCharArray()
        var i = 0
        while (i < chars.lastIndex) {
            if (chars[i] != chars[i + 1] && rnd.nextDouble() < rate(SlipKind.TRANSPOSITION)) {
                chars[i] = chars[i + 1].also { chars[i + 1] = chars[i] }
                i += 2
            } else {
                i++
            }
        }
        return String(chars)
    }

    override fun pressKey(ch: Char): Touches {
        val target = keyboard.center(ch) ?: error("'$ch' is not on the layout")
        finger = (target.first / keyboard.width * kind.fingers).toInt().coerceIn(0, kind.fingers - 1)
        val move = previous[finger]?.let { target.first - it.first to target.second - it.second }
        val fromSpace = previousWasSpace
        previous[finger] = target
        previousWasSpace = false
        previousRow = TypistModel.rowName(keyboard.slot(ch)!!)
        if (rnd.nextDouble() < lostChance(interval(move, fromSpace))) return Touches.LOST
        val point = touch(ch, target, move)
        val before = ArrayList<Pair<Double, Double>>()
        val after = ArrayList<Pair<Double, Double>>()
        if (rnd.nextDouble() < rate(SlipKind.DOUBLING)) after += point
        if (rnd.nextDouble() < rate(SlipKind.INSERTION)) {
            keyboard.neighbours(ch).takeIf { it.isNotEmpty() }?.let { near ->
                val other = near[rnd.nextInt(near.size)]
                val extra = touch(other, keyboard.center(other)!!, null)
                if (rnd.nextBoolean()) before += extra else after += extra
            }
        }
        val extraSpace = model.spacePlaces?.extraAfter?.get(previousRow)?.rate ?: 0.0
        if (extraSpace > 0 && rnd.nextDouble() < extraSpace) after += keyboard.space
        return Touches(point, before, after)
    }

    /**
     * A space press lands anywhere near the middle of the bar, as the guessed typist's does (the logs
     * hold no touch points for it); with the fitted chances it is lost, more often after some rows than after others,
     * or hits a letter: one at the places the fit has them ([SpacePlaces]), else one above the middle of the bar.
     */
    override fun pressSpace(): Touches {
        // With two, the finger that did not press the letter before presses the space bar.
        finger = (finger + 1) % kind.fingers
        previous[finger] = keyboard.space
        previousWasSpace = true
        val places = model.spacePlaces
        if (rnd.nextDouble() < (places?.missedAfter?.get(previousRow) ?: model.missedSpace).rate) return Touches.LOST
        val x = keyboard.space.first + (rnd.nextDouble() * 2 - 1) * SPACE_AIM * keyboard.reach
        if (rnd.nextDouble() < model.letterForSpace.rate) {
            places?.letterForSpace?.let(::letterPlace)?.let { return Touches(it) }
            // On the letters of the last row, not on Shift or Delete beside them.
            val low = keyboard.lastRowStart + EDGE_MARGIN
            return Touches(x.coerceIn(low, keyboard.lastRowEnd - EDGE_MARGIN) to lastRowY + LETTER_FOR_SPACE_DY)
        }
        return Touches(x to keyboard.space.second)
    }

    /**
     * A touch on a letter at one of the logged [places], as often as each came; null now and then, as if
     * [PLAIN_SLIPS] more had come anywhere above the bar's middle: a few slips do not say where all fall.
     */
    private fun letterPlace(places: Map<String, Int>): Pair<Double, Double>? {
        var left = rnd.nextInt(places.values.sum() + PLAIN_SLIPS)
        val place = places.entries.sortedBy { it.key }.firstOrNull { left -= it.value; left < 0 }?.key ?: return null
        val (widths, row) = SpacePlaces.parse(place)
        val x = keyboard.space.first + (widths + rnd.nextDouble() - 0.5) * keyboard.reach
        return when (row) {
            "bottom" -> x.coerceIn(keyboard.lastRowStart + EDGE_MARGIN, keyboard.lastRowEnd - EDGE_MARGIN) to lastRowY + LETTER_FOR_SPACE_DY
            "top" -> x.coerceIn(EDGE_MARGIN, keyboard.width - EDGE_MARGIN) to 0.0
            else -> x.coerceIn(EDGE_MARGIN, keyboard.width - EDGE_MARGIN) to lastRowY - SimKeyboard.ROW_HEIGHT
        }
    }

    /** Where a press aimed at [ch] (centre [target]) lands after [move]. */
    private fun touch(ch: Char, target: Pair<Double, Double>, move: Pair<Double, Double>?): Pair<Double, Double> {
        val off = model.offsetFor(layoutId, ch, keyboard.slot(ch)!!)
        val shift = model.moves[Moves.name(move)]
        val (shiftX, shiftY) = shift?.let { it.mx to it.my } ?: overshoot(move)
        val scaleX = shift?.let { it.sx / model.residual.sx } ?: 1.0
        val scaleY = shift?.let { it.sy / model.residual.sy } ?: 1.0
        val z1 = gauss()
        val z2 = gauss()
        val r = off.r.coerceIn(-MAX_CORRELATION, MAX_CORRELATION)
        val dx = off.mx + shiftX + off.sx * scaleX * z1
        val dy = off.my + shiftY + off.sy * scaleY * (r * z1 + sqrt(1 - r * r) * z2)
        val x = target.first + dx * keyboard.scatterWidth(ch)!!
        // A finger cannot land beyond the edges of the screen: it lands on the edge key.
        return x.coerceIn(EDGE_MARGIN, keyboard.width - EDGE_MARGIN) to target.second + dy * yScale
    }

    /** The fitted shift along the direction of travel, for a move with too few presses of its own. */
    private fun overshoot(move: Pair<Double, Double>?): Pair<Double, Double> {
        val (mx, my) = move ?: return 0.0 to 0.0
        val d = hypot(mx, my)
        if (d < SAME_KEY) return 0.0 to 0.0
        val k = model.overshoot * min(d, TypistModel.MAX_TRAVEL) / d
        return mx * k to my * k
    }

    /** Time since the previous press (ms), from the fitted timing for this move; null for the first press. */
    private fun interval(move: Pair<Double, Double>?, fromSpace: Boolean): Double? {
        if (move == null) return null
        val name = if (fromSpace) TypistFitter.FROM_SPACE else Moves.distance(hypot(move.first, move.second))
        val t = model.interval[name] ?: model.interval["all"] ?: return null
        return exp(t.mu + t.sigma * gauss())
    }

    private fun lostChance(ms: Double?): Double {
        val bins = model.lost
        if (bins.isEmpty()) return 0.0
        if (ms == null) return bins.last().p
        return bins.lastOrNull { ms >= it.fromMs }?.p ?: bins.first().p
    }

    /** Standard normal sample (Box-Muller). */
    private fun gauss(): Double {
        val u = 1.0 - rnd.nextDouble()
        val v = rnd.nextDouble()
        return sqrt(-2.0 * ln(u)) * cos(2 * Math.PI * v)
    }

    companion object {
        const val NAME = "fitted"
        /** Space presses land anywhere within this many key widths of the bar's middle (as the guessed typist's). */
        private const val SPACE_AIM = 1.2
        /** A letter hit instead of the space bar is hit near its bottom edge. */
        private const val LETTER_FOR_SPACE_DY = 0.5
        /** So many slips on a letter for the space count as coming anywhere above the bar's middle ([letterPlace]). */
        private const val PLAIN_SLIPS = 5
        private const val EDGE_MARGIN = 0.01
        private const val SAME_KEY = 0.01
        private const val MAX_CORRELATION = 0.95
    }
}
