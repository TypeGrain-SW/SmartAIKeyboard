package com.github.dm17ryk.smartaikeyboard.ui

import android.graphics.Rect
import android.graphics.Region
import android.graphics.RegionIterator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log2

/**
 * Key legends and the system font size (#266). The keys are sized in dp from the screen and the Key
 * height setting, not from the font size, so labels that grew with the font without a limit ran into
 * the hints in the keys' corners. These rules keep them apart:
 *
 * - The keys' labels follow the system font size up to [MAX_FONT_SCALE] ([fontScale]). The hints in
 *   the corners and the space bar's arrows, small marks beside the label, do not grow with it
 *   ([hintScale]): grown, they took the room the label needs. The Letter size setting scales both.
 * - The labels then grow only as far as every key's label stays clear of its hint ([KeyFit.labelShare]):
 *   one size for the whole page, so every key's letter is the same size. They never get smaller than
 *   with the normal font size ([labelFloor]), unless even the hints shrunk to half leave too little room.
 * - A hint whose label still reaches it at that size gets smaller, into its corner ([KeyFit.hintShare]):
 *   a wide hint on a narrow, short key, such as "@" over "ф" or "ש" in split screen.
 */
object LegendFit {
    /** The largest system font scale the labels follow: the largest common accessibility font size. */
    const val MAX_FONT_SCALE = 1.3f

    /** A hint never shrinks below this share of its size: smaller, it could not be read. */
    const val MIN_HINT_SHARE = 0.5f

    /** The font scale the keys' labels are drawn at for the system's [system] font scale. */
    fun fontScale(system: Float): Float = system.coerceAtMost(MAX_FONT_SCALE)

    /** The font scale of the hints and arrows: smaller with a small font, never larger than at 100%. */
    fun hintScale(system: Float): Float = system.coerceAtMost(1f)

    /**
     * The smallest share of their size the labels are drawn at for the system's [system] font scale:
     * their size with the normal font size, never smaller.
     */
    fun labelFloor(system: Float): Float = 1f / fontScale(system).coerceAtLeast(1f)

    /**
     * The share of their size the labels of a page are drawn at: the most every key in [keys] allows
     * beside its hint, but at least [floor], where the hints shrink instead. Only when even a hint shrunk
     * to its [KeyFit.minHintShare] leaves too little room do the labels get smaller than [floor]. With
     * [shifted], the labels are the capitals Shift shows ([KeyFit.shiftedBoxShare]).
     */
    fun pageShare(keys: List<KeyFit>, floor: Float, shifted: Boolean = false): Float {
        var share = 1f
        for (key in keys) share = minOf(share, keyShare(key, floor, shifted))
        return share
    }

    /**
     * The share of their size [key] alone lets the page's labels be drawn at ([pageShare] is the least of its keys'):
     * as much as its label grows beside its hint, at least [floor], no more than its hint shrunk to its least leaves,
     * and no more than its key holds. Allocates nothing: the large keys' fit asks it many times (#768).
     */
    fun keyShare(key: KeyFit, floor: Float, shifted: Boolean = false): Float {
        val grown = key.labelShare().coerceIn(floor.coerceAtMost(1f), 1f)
        val room = key.labelRoom()
        // Whatever the floor, no label grows out of its key (#386): a big keyboard's large letters stop there.
        val box = if (shifted) key.shiftedBoxShare else key.boxShare
        return minOf(grown, room, box)
    }
}

/**
 * Where a key's legends are, in px, y down, for [LegendFit]. The label is centred on ([centerX],
 * [centerY]); [letters] are the right and top edges of its letters at full size, from that centre, in
 * each form it may be shown in (small, capital). Both edges scale with the label's size.
 *
 * The hint's letters have their left edge at [anchorX] - [hintLeft] and their bottom edge at [anchorY]
 * + [hintBottom], at full size; both distances scale with the hint's size, which shrinks into the
 * corner the hint is anchored to. A key without a hint has a null [anchorX].
 *
 * [gap] is the room left between the two, so rounding when the views are laid out never makes them touch.
 *
 * [boxShare] is the largest share of its size the label fits its key at, as wide and as tall as its line
 * is (#386); larger than 1 when it has room to spare.
 */
data class KeyFit(
    val centerX: Float,
    val centerY: Float,
    val letters: List<Letters>,
    val anchorX: Float?,
    val hintLeft: Float = 0f,
    val anchorY: Float = 0f,
    val hintBottom: Float = 0f,
    val gap: Float = 0f,
    val boxShare: Float = Float.MAX_VALUE,
    /** The least share of its size the hint shrinks to before the label does ([LegendFit.MIN_HINT_SHARE] by default). */
    val minHintShare: Float = LegendFit.MIN_HINT_SHARE,
    /**
     * [boxShare] while Shift is on (#598): a typewriter key's round face holds its capital at a smaller share
     * than the small letter it shows at rest.
     */
    val shiftedBoxShare: Float = boxShare,
    /**
     * The largest share of its size the hint keeps per share of its label's (#768): a large key's hint never grows
     * past a set part of its letter, so it gives way first, below [minHintShare] too. No limit by default.
     */
    val maxHintPerLabel: Float = Float.MAX_VALUE,
    /** The largest share of its size the hint keeps, whatever room it has (#768): a normal key's hint's size. */
    val hintCeiling: Float = 1f,
    /**
     * The room, px, a glowing label keeps from its hint besides [gap] (#768): a large letter's halo lit a hint beside it
     * or over it. Beside the hint, the label is fitted that far off ([labelShare]); under it, it is lifted no nearer
     * ([liftRoom]) but fitted at [gap]: fitted that far off there too, a large page lost its size.
     */
    val glowGap: Float = 0f,
    /** Whether a hint over the label shrinks to keep [glowGap] from its letters too ([hintShare]), not only [gap]. */
    val hintOverGlow: Boolean = false,
    /**
     * The least share of its size the hint keeps per share of its label's (#768): a large key's hint stays readable
     * beside a large letter. With [hintFloor] it is the hint's least size ([leastHint]); the label gives way to it
     * ([labelRoom]), down to [letterFloor]. None by default.
     */
    val minHintPerLabel: Float = 0f,
    /** The least share of its size the hint keeps whatever the label's size, so it can be read (#768). None by default. */
    val hintFloor: Float = 0f,
    /** The least share of its size the label gives way to its hint's least size down to ([labelRoom], #768). */
    val letterFloor: Float = 0f,
) {
    /** The right and top edges of a label's letters, from its centre, at full size. */
    data class Letters(val right: Float, val top: Float)

    /** Where a label's letters reach, from its centre, at full size, px, y down: the box they fill (#598). */
    data class Ink(val left: Float, val top: Float, val right: Float, val bottom: Float)

    companion object {
        /**
         * The largest share of their size the [lines] (each form's width and height at full size, a
         * capital's drop included) fit a key [w] x [h] px at; [Float.MAX_VALUE] with nothing to fit.
         */
        fun boxShare(w: Float, h: Float, lines: List<Pair<Float, Float>>): Float =
            lines.minOfOrNull { (width, height) ->
                minOf(if (width > 0f) w / width else Float.MAX_VALUE, if (height > 0f) h / height else Float.MAX_VALUE)
            } ?: Float.MAX_VALUE

        /**
         * How far up, px, a label drawn at [ink] can move and stay [gap] clear under its hint drawn at [hint], both in
         * one key's px, y down (#669); negative when it is nearer already. Null when the label stands beside the hint,
         * not under it: going up does not bring it nearer, so the hint does not stop it, even when it stands beside the
         * hint by less than [gap], as the fit and the views measure a label a pixel or so apart.
         */
        fun roomUnderHint(ink: Ink, hint: Ink, gap: Float): Float? =
            if (ink.right > hint.left && ink.left < hint.right) ink.top - hint.bottom - gap else null

        /**
         * The largest share of their size the [inks] (each form's letters at full size, from the label's centre,
         * px) fit inside [face] at, [gap] px clear of its edge, the label's centre [dx], [dy] px from the face's
         * (#598): on a round typewriter key a letter that fits the key's box may still run over the rim, as a
         * capital's foot, a Ц's tail or a Q's do. [Float.MAX_VALUE] with nothing to fit, or with the label's
         * centre off the face. No more than [upTo]: a caller that takes the least of this and another share passes it.
         */
        fun faceShare(face: FaceArea, inks: List<Ink>, dx: Float, dy: Float, gap: Float, upTo: Float = Float.MAX_VALUE): Float {
            if (!face.holds(dx, dy, gap)) return Float.MAX_VALUE
            // Allocates nothing, and searches only for a corner that is off the face at the least share found so far, or
            // at [upTo] when a share above that does not count: a large page measures some thousands of places (#768).
            var share = upTo
            for (ink in inks) {
                share = reach(face, gap, dx, dy, ink.left, ink.top, share)
                share = reach(face, gap, dx, dy, ink.right, ink.top, share)
                share = reach(face, gap, dx, dy, ink.left, ink.bottom, share)
                share = reach(face, gap, dx, dy, ink.right, ink.bottom, share)
            }
            return share
        }

        /**
         * The least of [best] and the largest share up to [MAX_FACE_SHARE] at which the corner [x], [y] (at full size,
         * from the label's centre [dx], [dy]) stays on [face], [gap] in.
         */
        private fun reach(face: FaceArea, gap: Float, dx: Float, dy: Float, x: Float, y: Float, best: Float): Float {
            // The face is convex and holds the label's centre: the point leaves it once, somewhere on the way. Still on
            // it at [best], it leaves past [best].
            val top = minOf(best, MAX_FACE_SHARE)
            if (face.holds(dx + top * x, dy + top * y, gap)) return top
            var inside = 0f
            var outside = top
            repeat(face.searchSteps(top * maxOf(abs(x), abs(y)))) {
                val mid = (inside + outside) / 2f
                if (face.holds(dx + mid * x, dy + mid * y, gap)) inside = mid else outside = mid
            }
            return inside
        }

        /** How far past its full size a label is ever fitted to a face: far more than any key gives it. */
        private const val MAX_FACE_SHARE = 4f

        /** How many halvings [labelRoom] takes to find the label's room beside its hint's least size. */
        private const val ROOM_STEPS = 14
    }

    /**
     * The largest share (at most 1) of its size the label can be drawn at and stay clear of the hint
     * drawn at [hintShare] of its size, left of it or under it; 1 without a hint.
     */
    fun labelShare(hintShare: Float = 1f): Float {
        val x = anchorX ?: return 1f
        val left = x - hintLeft * hintShare - gap - glowGap
        val bottom = anchorY + hintBottom * hintShare + gap
        return letters.minOfOrNull { (right, top) ->
            if (centerX + right <= left || centerY + top >= bottom) return@minOfOrNull 1f
            val beside = if (right > 0f) (left - centerX) / right else 0f
            val under = if (top < 0f) (centerY - bottom) / -top else 0f
            maxOf(beside, under).coerceIn(0f, 1f)
        } ?: 1f
    }

    /**
     * How far up, in px, the label drawn at [labelShare] of its size can move and stay [gap] and its glow ([glowGap])
     * clear of the hint at the size it keeps beside it ([hintShare]): the room between the hint's foot and the tops of
     * the letters under it (#669). 0 when a letter already reaches the hint's foot; [Float.MAX_VALUE] with no hint, or
     * with no letter under it.
     */
    fun liftRoom(labelShare: Float): Float {
        val x = anchorX ?: return Float.MAX_VALUE
        val share = hintShare(labelShare)
        val left = x - hintLeft * share - gap - glowGap
        val bottom = anchorY + hintBottom * share + gap + glowGap
        return letters.minOfOrNull { (right, top) ->
            if (centerX + right * labelShare <= left) Float.MAX_VALUE else centerY + top * labelShare - bottom
        }?.coerceAtLeast(0f) ?: Float.MAX_VALUE
    }

    /**
     * The share (between [LegendFit.MIN_HINT_SHARE] and 1) of its size the hint can keep, clear of the
     * label drawn at [labelShare] of its size, beside it or over it; never more than [maxHintPerLabel] and
     * [hintCeiling] allow.
     */
    fun hintShare(labelShare: Float): Float {
        val x = anchorX ?: return 1f
        var room = Float.MAX_VALUE
        for ((right, top) in letters) {
            val beside = if (hintLeft > 0f) (x - gap - glowGap - centerX - right * labelShare) / hintLeft else 1f
            val overGap = gap + if (hintOverGlow) glowGap else 0f
            val over = if (hintBottom > 0f) (centerY + top * labelShare - overGap - anchorY) / hintBottom else 1f
            room = minOf(room, maxOf(beside, over))
        }
        val clear = if (letters.isEmpty()) 1f else room.coerceIn(minHintShare, 1f)
        val held = minOf(clear, hintCeiling)
        val capped = if (maxHintPerLabel == Float.MAX_VALUE) held else minOf(held, maxHintPerLabel * labelShare)
        // Never under its least size (#768) where it has the room: the label gave way for it ([labelRoom]).
        val least = leastHint(labelShare)
        return if (least <= capped) capped else maxOf(capped, minOf(least, room, 1f))
    }

    /** The least share of its size the hint is drawn at beside the label at [labelShare] of its size (#768); 0: none. */
    fun leastHint(labelShare: Float): Float = maxOf(hintFloor, minHintPerLabel * labelShare).coerceAtMost(1f)

    /**
     * The largest share (at most 1) of its size the label can be drawn at and stay clear of its hint at its least:
     * [minHintShare], or its readable least ([leastHint]) where that is larger (#768). For that the label gives way,
     * but not under [letterFloor]: there the hint takes what room is left ([hintShare]), down to [minHintShare].
     */
    fun labelRoom(): Float {
        val plain = labelShare(minHintShare)
        if (anchorX == null || (hintFloor <= minHintShare && minHintPerLabel <= 0f)) return plain
        fun fits(share: Float) = labelShare(maxOf(minHintShare, leastHint(share))) >= share
        if (fits(plain)) return plain
        // The label never goes under its floor: at or under it, that is its room.
        if (letterFloor >= plain) return plain
        if (letterFloor > 0f && !fits(letterFloor)) return letterFloor
        // The hint's least grows with the label, so a smaller label clears it sooner: the largest share whose label
        // clears it, found by halving between the floor and the plain room.
        var fits = letterFloor.coerceAtLeast(0f)
        var not = plain
        repeat(ROOM_STEPS) {
            val mid = (fits + not) / 2f
            if (fits(mid)) fits = mid else not = mid
        }
        return fits
    }
}

/** A key's face a label is fitted to (#598): [KeyFit.faceShare] keeps its letters on it. */
interface FaceArea {
    /** Whether the point [x], [y] px from the face's centre lies on it, at least [gap] px in from its edge. */
    fun holds(x: Float, y: Float, gap: Float): Boolean

    /**
     * How many halvings [KeyFit.faceShare] takes to find where a point leaves the face, as it moves at most [span] px
     * along x or y: [FACE_STEPS] for a face drawn by its formula.
     */
    fun searchSteps(span: Float): Int = FACE_STEPS
}

/** How many halvings find where a point leaves a face ([FaceArea.searchSteps]), at most. */
internal const val FACE_STEPS = 24

/**
 * The face a skin draws in its own outline (#598): a circle, a bubble, a blob. [region] is the face as drawn, in
 * the key's px, its centre at [centerX], [centerY]. A point is on it when it and the points [gap] px round it are.
 */
class OutlineFace(region: Region, private val centerX: Float, private val centerY: Float) : FaceArea {
    // The region's pixels, copied once: a large page asks some hundred thousand points (#768), and each Region.contains
    // is a call into native code.
    private val left: Int
    private val top: Int
    private val width: Int
    private val height: Int
    private val inside: BooleanArray

    init {
        val bounds = region.bounds
        left = bounds.left
        top = bounds.top
        width = bounds.width().coerceAtLeast(0)
        height = bounds.height().coerceAtLeast(0)
        inside = BooleanArray(width * height)
        val rect = Rect()
        val rects = RegionIterator(region)
        while (rects.next(rect)) {
            for (y in rect.top until rect.bottom) {
                val row = (y - top) * width - left
                inside.fill(true, row + rect.left, row + rect.right)
            }
        }
    }

    /** Whether the pixel [x], [y] is in the region, as [Region.contains] tells. */
    private fun contains(x: Int, y: Int): Boolean {
        val cx = x - left
        val cy = y - top
        return cx in 0 until width && cy in 0 until height && inside[cy * width + cx]
    }

    override fun holds(x: Float, y: Float, gap: Float): Boolean {
        val px = centerX + x
        val py = centerY + y
        if (!contains(px.toInt(), py.toInt())) return false
        if (gap <= 0f) return true
        for (i in AROUND_X.indices) {
            if (!contains((px + AROUND_X[i] * gap).toInt(), (py + AROUND_Y[i] * gap).toInt())) return false
        }
        return true
    }

    /**
     * Its pixels tell a point on it from one off it (#768): a search closer than [PIXEL_PARTS]th of a pixel finds
     * nothing more, and a large page searches its faces some thousands of times as it opens.
     */
    override fun searchSteps(span: Float): Int =
        if (span <= 0f) 1 else ceil(log2(span * PIXEL_PARTS)).toInt().coerceIn(1, FACE_STEPS)

    private companion object {
        /** How finely, in parts of a pixel, [searchSteps] finds where a point leaves the face. */
        private const val PIXEL_PARTS = 32f
        private const val D = 0.70710677f
        /** Eight ways round a point, a unit away, as x and y. */
        val AROUND_X = floatArrayOf(1f, -1f, 0f, 0f, D, D, -D, -D)
        val AROUND_Y = floatArrayOf(0f, 0f, 1f, -1f, D, -D, D, -D)
    }
}

/**
 * The face of a rimmed (typewriter) key, inside its metal rim, for fitting its label (#598): [halfW] and
 * [halfH] px from its centre to its sides, its corners rounded [radius] px (round when that is half its
 * height and it is as wide as tall), its centre [centerDx], [centerDy] px from the key's.
 */
data class RoundFace(val halfW: Float, val halfH: Float, val radius: Float, val centerDx: Float = 0f, val centerDy: Float = 0f) : FaceArea {
    /** Whether the point [x], [y] px from the face's centre lies on it, at least [gap] px in from its edge. */
    override fun holds(x: Float, y: Float, gap: Float): Boolean {
        val a = halfW - gap
        val b = halfH - gap
        val ax = abs(x)
        val ay = abs(y)
        if (ax > a || ay > b) return false
        val r = (radius - gap).coerceIn(0f, minOf(a, b))
        val ox = (ax - (a - r)).coerceAtLeast(0f)
        val oy = (ay - (b - r)).coerceAtLeast(0f)
        return ox * ox + oy * oy <= r * r
    }

    companion object {
        /**
         * How far inside the face a label's letters stay, in dp: past the face's dark edge line, with a hair of
         * the face round them, so they never touch the metal.
         */
        const val GAP_DP = 2f

        /**
         * How far past the face a label outlined for the rim (a skin's legend glow with overRim) may reach, in dp: the
         * corners of its letters' box onto the rim's inner edge, the letters' body on the face (#598).
         */
        const val RIM_REACH_DP = 1f
    }
}
