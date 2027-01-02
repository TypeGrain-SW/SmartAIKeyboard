package com.github.dm17ryk.smartaikeyboard.sim

import java.io.File
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

/**
 * Where touches land, in key widths from the key centre (x to the right, y down): the mean and the
 * spread of each axis and their correlation, over [n] presses. [sx] and [sy] are the spreads of
 * the whole distribution, also the part that fell on other keys (see [KeyNormal]).
 */
internal data class Offset(val n: Int, val mx: Double, val my: Double, val sx: Double, val sy: Double, val r: Double) {
    fun toJson(): Map<String, Any?> = linkedMapOf("n" to n, "mean" to listOf(mx, my), "sd" to listOf(sx, sy), "r" to r)

    companion object {
        fun fromJson(m: Map<String, Any?>): Offset {
            val mean = m.list("mean")!!.map { (it as Number).toDouble() }
            val sd = m.list("sd")!!.map { (it as Number).toDouble() }
            return Offset(m.num("n")!!.toInt(), mean[0], mean[1], sd[0], sd[1], m.num("r") ?: 0.0)
        }
    }
}

/** A time in ms whose logarithm is normal: mean [mu] and spread [sigma] of ln(ms), plus quantiles. */
internal data class Timing(val n: Int, val mu: Double, val sigma: Double, val p10: Double, val p50: Double, val p90: Double) {
    val median: Double get() = exp(mu)

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "n" to n, "logMean" to mu, "logSd" to sigma, "p10" to p10, "p50" to p50, "p90" to p90,
    )

    companion object {
        fun fromJson(m: Map<String, Any?>) = Timing(
            m.num("n")!!.toInt(), m.num("logMean")!!, m.num("logSd")!!, m.num("p10")!!, m.num("p50")!!, m.num("p90")!!,
        )
    }
}

/**
 * The chance that a press is lost when it comes [fromMs] to [toMs] after the previous one (null:
 * no upper end): [lost] lost presses against [presses] that registered in that time.
 */
internal data class LostBin(val fromMs: Int, val toMs: Int?, val presses: Int, val lost: Int, val p: Double) {
    fun toJson(): Map<String, Any?> = linkedMapOf("fromMs" to fromMs, "toMs" to toMs, "presses" to presses, "lost" to lost, "p" to Json.chance(p))

    companion object {
        fun fromJson(m: Map<String, Any?>) = LostBin(
            m.num("fromMs")!!.toInt(), m.num("toMs")?.toInt(), m.num("presses")!!.toInt(), m.num("lost")!!.toInt(), m.num("p")!!,
        )
    }
}

/**
 * How often something happens: [count] times in [of] chances. [rate] is what the simulator uses:
 * count/of when there is enough data ([fromData]), otherwise a prior from the guessed typist, capped
 * at (count + 1)/of so that a rate the logs rule out (none in thousands of presses) is not used.
 * [few]: it happened, but too rarely to say how often ([PublicFit]); [count] is 0 then and not written.
 */
internal data class Rate(val count: Int, val of: Int, val rate: Double, val fromData: Boolean, val few: Boolean = false) {
    fun toJson(): Map<String, Any?> = linkedMapOf<String, Any?>("count" to count, "of" to of, "rate" to Json.chance(rate), "source" to if (fromData) "data" else "prior")
        .apply { if (few) remove("count") }

    companion object {
        /** At least this many events before a rate is taken from the data rather than the prior. */
        const val MIN_EVENTS = 3

        fun of(count: Int, of: Int, prior: Double) = when {
            count >= MIN_EVENTS && of > 0 -> Rate(count, of, count.toDouble() / of, true)
            of > 0 -> Rate(count, of, minOf(prior, (count + 1.0) / of), false)
            else -> Rate(count, of, prior, false)
        }

        fun fromJson(m: Map<String, Any?>) =
            Rate(m.num("count")?.toInt() ?: 0, m.num("of")!!.toInt(), m.num("rate")!!, m.str("source") == "data", few = m.num("count") == null)
    }
}

/**
 * Where on the keyboard the slips with the space bar happen: counts and rates by place, never the letters.
 * A place is "left1:bottom": so many key widths beside the middle of the space bar, and the row
 * ([placeName]), so it means the same on any layout. Null in a [TypistModel] from a fit made before it came.
 */
internal data class SpacePlaces(
    /** The letters that came in place of a space, by the place of their key. */
    val letterForSpace: Map<String, Int>,
    /** The letters meant when the space bar was hit in their place, by the place of their key. */
    val spaceForLetter: Map<String, Int>,
    /** A space left out (two words glued), per space due after a letter of the row. */
    val missedAfter: Map<String, Rate>,
    /** A space too many inside a word, no letter missing, per press of a letter of the row before it. */
    val extraAfter: Map<String, Rate>,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "letterForSpace" to letterForSpace.toSortedMap(),
        "spaceForLetter" to spaceForLetter.toSortedMap(),
        "missedAfter" to missedAfter.toSortedMap().mapValues { it.value.toJson() },
        "extraAfter" to extraAfter.toSortedMap().mapValues { it.value.toJson() },
    )

    companion object {
        private val PLACE = Regex("(left|middle|right)(\\d*):([a-z]+)")

        /** The place of the key of [ch] on [keyboard]; null when it has none. */
        fun placeName(keyboard: SimKeyboard, ch: Char): String? {
            val (x, _) = keyboard.center(ch) ?: return null
            val widths = Math.round(x - keyboard.space.first).toInt()
            val side = if (widths < 0) "left${-widths}" else if (widths > 0) "right$widths" else "middle"
            return "$side:${TypistModel.rowName(keyboard.slot(ch)!!)}"
        }

        /** How many key widths right of the space bar's middle [place] is, and its row. */
        fun parse(place: String): Pair<Int, String> {
            val (side, n, row) = requireNotNull(PLACE.matchEntire(place)) { "no place: ${place.length} chars" }.destructured
            return (if (side == "middle") 0 else n.toInt() * if (side == "left") -1 else 1) to row
        }

        @Suppress("UNCHECKED_CAST")
        fun fromJson(m: Map<String, Any?>): SpacePlaces {
            fun counts(key: String) = m.obj(key).orEmpty().mapValues { (it.value as Number).toInt() }
            fun rates(key: String) = m.obj(key).orEmpty().mapValues { Rate.fromJson(it.value as Map<String, Any?>) }
            return SpacePlaces(counts("letterForSpace"), counts("spaceForLetter"), rates("missedAfter"), rates("extraAfter"))
        }
    }
}

/** The kinds of typing slips the fit counts, by comparing what was typed with what was kept. */
internal enum class SlipKind(val json: String) {
    NEIGHBOUR("neighbourSubstitution"),
    OTHER_SUBSTITUTION("otherSubstitution"),
    OMISSION("omission"),
    DOUBLING("doubling"),
    INSERTION("insertion"),
    TRANSPOSITION("transposition"),
}

/**
 * A typist fitted from Debug-mode logs ([TypistFitter]): statistics only, never text. Offsets are in
 * key widths so they carry over to any layout; [keyHeight] is the logged key's height in its widths.
 *
 * Touch offsets fall back from the key ([keys], "layout:letter") to its place on the keyboard
 * ([groups], "row:edge"), to its row ([rows]), to all presses ([global]). [moves] holds how the
 * offset shifts and spreads with the move from the previous key (residuals against those levels).
 */
internal data class TypistModel(
    val source: Map<String, Any?>,
    val keyHeight: Double,
    val global: Offset,
    val rows: Map<String, Offset>,
    val groups: Map<String, Offset>,
    val keys: Map<String, Offset>,
    /** Residual offset by move ("E/near", "same", "start", ...): its mean is the shift. */
    val moves: Map<String, Offset>,
    /** Residual of all presses, the scale [moves] spreads are taken against. */
    val residual: Offset,
    /** Shift along the direction of travel, in key widths per key width travelled (up to [MAX_TRAVEL]). */
    val overshoot: Double,
    /** Hold times by move ("same", "near", ...; "all"). */
    val hold: Map<String, Timing>,
    /** Time from the previous key by move distance ("same", "near", "mid", "far"; "toSpace", "fromSpace", "all"). */
    val interval: Map<String, Timing>,
    val lost: List<LostBin>,
    /** How much longer the time around a lost press is than the word's other times (median ratio). */
    val lostGapRatio: Double?,
    /** Per letter press. */
    val slips: Map<SlipKind, Rate>,
    /** Substitutions by the direction from the intended key to the one hit ("E", "SW", ...). */
    val substitutionDirections: Map<String, Int>,
    /** Per space press: a letter typed instead of a space. */
    val letterForSpace: Rate,
    /**
     * Per space press: a space inside a word (the bar hit for a letter above it, or an extra space).
     * The simulator gets these from where bottom-row presses land; this is the logged rate.
     */
    val spaceForLetter: Rate,
    /** Per space press: a space left out (two words typed together). */
    val missedSpace: Rate,
    /** Per letter press: touches in the gap between keys that went to the nearest key. */
    val gapPresses: Rate,
    /** Where the slips with the space bar happen; null in a fit made before it was counted. */
    val spacePlaces: SpacePlaces? = null,
    /** Where the presses and the wrong keys landed; null in a fit made before it was counted (#1132). */
    val touchCounts: TouchCounts? = null,
    /** The measured shape of the touch; null: too few presses, or an older fit. The touch is a bell curve then. */
    val touchShape: TouchShape? = null,
) {
    /** What the move from the key before does to a touch: a shift, and a factor on its spread. */
    class MoveEffect(val shiftX: Double, val shiftY: Double, val scaleX: Double, val scaleY: Double)

    fun effectOf(move: Pair<Double, Double>?): MoveEffect {
        val shift = moves[Moves.name(move)]
        val (shiftX, shiftY) = shift?.let { it.mx to it.my } ?: overshootOf(move)
        return MoveEffect(shiftX, shiftY, shift?.let { it.sx / residual.sx } ?: 1.0, shift?.let { it.sy / residual.sy } ?: 1.0)
    }

    /** The fitted shift along the direction of travel, for a move with too few presses of its own. */
    private fun overshootOf(move: Pair<Double, Double>?): Pair<Double, Double> {
        val (mx, my) = move ?: return 0.0 to 0.0
        val d = hypot(mx, my)
        if (d < SAME_KEY) return 0.0 to 0.0
        val k = overshoot * min(d, MAX_TRAVEL) / d
        return mx * k to my * k
    }

    /** The offset of [ch] at [slot] of a layout with id [layoutId] (null: a layout without key data). */
    fun offsetFor(layoutId: String?, ch: Char, slot: SimKeyboard.Slot): Offset =
        layoutId?.let { keys["$it:${ch.lowercaseChar()}"] }
            ?: groups[groupName(slot)]
            ?: rows[rowName(slot)]
            ?: global

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "format" to FORMAT,
        "note" to "Statistics only, fitted from Debug-mode logs by TypistFitter (#250). Offsets in key widths from the key centre, x right, y down.",
        "source" to source,
        "keyHeight" to keyHeight,
        "touch" to linkedMapOf(
            "global" to global.toJson(),
            "rows" to rows.mapValues { it.value.toJson() },
            "groups" to groups.mapValues { it.value.toJson() },
            "keys" to keys.toSortedMap().mapValues { it.value.toJson() },
            "residual" to residual.toJson(),
            "overshoot" to overshoot,
            "moves" to moves.toSortedMap().mapValues { it.value.toJson() },
        ),
        "timing" to linkedMapOf(
            "hold" to hold.mapValues { it.value.toJson() },
            "interval" to interval.mapValues { it.value.toJson() },
        ),
        "lostPresses" to linkedMapOf("gapRatio" to lostGapRatio, "bins" to lost.map { it.toJson() }),
        "slips" to slips.entries.associate { it.key.json to it.value.toJson() },
        "substitutionDirections" to substitutionDirections.toSortedMap(),
        "space" to linkedMapOf(
            "letterForSpace" to letterForSpace.toJson(),
            "spaceForLetter" to spaceForLetter.toJson(),
            "missedSpace" to missedSpace.toJson(),
        ).apply { spacePlaces?.let { put("places", it.toJson()) } },
        "gapPresses" to gapPresses.toJson(),
    ).apply {
        touchCounts?.let { put("landed", it.toJson()) }
        touchShape?.let { put("touchShape", it.toJson()) }
    }

    companion object {
        const val FORMAT = 1
        const val MAX_TRAVEL = 4.0
        private const val SAME_KEY = 0.01

        /** The fit committed with the tests (app/src/test/resources/sim/typist_fitted.json). */
        const val RESOURCE = "sim/typist_fitted.json"

        fun rowName(slot: SimKeyboard.Slot) = when (slot.row) {
            0 -> "top"
            slot.rows - 1 -> "bottom"
            else -> "middle"
        }

        fun edgeName(slot: SimKeyboard.Slot) = when (slot.col) {
            0 -> "left"
            slot.cols - 1 -> "right"
            else -> "middle"
        }

        fun groupName(slot: SimKeyboard.Slot) = "${rowName(slot)}:${edgeName(slot)}"

        fun read(file: File): TypistModel = fromJson(Json.parse(file.readText(Charsets.UTF_8)) as Map<String, Any?>)

        @Suppress("UNCHECKED_CAST")
        fun fromJson(m: Map<String, Any?>): TypistModel {
            val touch = m.obj("touch")!!
            val timing = m.obj("timing")!!
            val lost = m.obj("lostPresses")!!
            val space = m.obj("space")!!
            fun offsets(key: String) = touch.obj(key)!!.mapValues { Offset.fromJson(it.value as Map<String, Any?>) }
            fun timings(key: String) = timing.obj(key)!!.mapValues { Timing.fromJson(it.value as Map<String, Any?>) }
            val slips = m.obj("slips")!!
            return TypistModel(
                source = m.obj("source") ?: emptyMap(),
                keyHeight = m.num("keyHeight")!!,
                global = Offset.fromJson(touch.obj("global")!!),
                rows = offsets("rows"),
                groups = offsets("groups"),
                keys = offsets("keys"),
                moves = offsets("moves"),
                residual = Offset.fromJson(touch.obj("residual")!!),
                overshoot = touch.num("overshoot")!!,
                hold = timings("hold"),
                interval = timings("interval"),
                lost = lost.list("bins")!!.map { LostBin.fromJson(it as Map<String, Any?>) },
                lostGapRatio = lost.num("gapRatio"),
                slips = SlipKind.entries.associateWith { Rate.fromJson(slips.obj(it.json)!!) },
                substitutionDirections = m.obj("substitutionDirections")!!.mapValues { (it.value as Number).toInt() },
                letterForSpace = Rate.fromJson(space.obj("letterForSpace")!!),
                spaceForLetter = Rate.fromJson(space.obj("spaceForLetter")!!),
                missedSpace = Rate.fromJson(space.obj("missedSpace")!!),
                gapPresses = Rate.fromJson(m.obj("gapPresses")!!),
                spacePlaces = space.obj("places")?.let(SpacePlaces::fromJson),
                touchCounts = m.obj("landed")?.let(TouchCounts::fromJson),
                touchShape = m.obj("touchShape")?.let(TouchShape::fromJson),
            )
        }
    }
}
