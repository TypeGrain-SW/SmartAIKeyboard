package com.github.dm17ryk.smartaikeyboard.ui

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import kotlin.math.abs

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
        val grown = (keys.minOfOrNull { it.labelShare() } ?: 1f).coerceIn(floor.coerceAtMost(1f), 1f)
        val room = keys.minOfOrNull { it.labelShare(it.minHintShare) } ?: 1f
        // Whatever the floor, no label grows out of its key (#386): a big keyboard's large letters stop there.
        val box = keys.minOfOrNull { if (shifted) it.shiftedBoxShare else it.boxShare } ?: 1f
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
         * centre off the face.
         */
        fun faceShare(face: FaceArea, inks: List<Ink>, dx: Float, dy: Float, gap: Float): Float {
            if (!face.holds(dx, dy, gap)) return Float.MAX_VALUE
            return inks.minOfOrNull { ink ->
                listOf(ink.left to ink.top, ink.right to ink.top, ink.left to ink.bottom, ink.right to ink.bottom)
                    .minOf { (x, y) -> reach(face, gap) { s -> dx + s * x to dy + s * y } }
            } ?: Float.MAX_VALUE
        }

        /** The largest share up to [MAX_FACE_SHARE] at which the point [at] gives stays on [face], [gap] in. */
        private inline fun reach(face: FaceArea, gap: Float, at: (Float) -> Pair<Float, Float>): Float {
            val (fx, fy) = at(MAX_FACE_SHARE)
            if (face.holds(fx, fy, gap)) return MAX_FACE_SHARE
            // The face is convex and holds the label's centre: the point leaves it once, somewhere on the way.
            var inside = 0f
            var outside = MAX_FACE_SHARE
            repeat(FACE_STEPS) {
                val mid = (inside + outside) / 2f
                val (x, y) = at(mid)
                if (face.holds(x, y, gap)) inside = mid else outside = mid
            }
            return inside
        }

        /** How far past its full size a label is ever fitted to a face: far more than any key gives it. */
        private const val MAX_FACE_SHARE = 4f
        private const val FACE_STEPS = 24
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
        val clear = letters.minOfOrNull { (right, top) ->
            val beside = if (hintLeft > 0f) (x - gap - glowGap - centerX - right * labelShare) / hintLeft else 1f
            val overGap = gap + if (hintOverGlow) glowGap else 0f
            val over = if (hintBottom > 0f) (centerY + top * labelShare - overGap - anchorY) / hintBottom else 1f
            maxOf(beside, over)
        }?.coerceIn(minHintShare, 1f) ?: 1f
        val held = minOf(clear, hintCeiling)
        return if (maxHintPerLabel == Float.MAX_VALUE) held else minOf(held, maxHintPerLabel * labelShare)
    }
}

/** A key's face a label is fitted to (#598): [KeyFit.faceShare] keeps its letters on it. */
interface FaceArea {
    /** Whether the point [x], [y] px from the face's centre lies on it, at least [gap] px in from its edge. */
    fun holds(x: Float, y: Float, gap: Float): Boolean
}

/**
 * The face a skin draws in its own outline (#598): a circle, a bubble, a blob. [region] is the face as drawn, in
 * the key's px, its centre at [centerX], [centerY]. A point is on it when it and the points [gap] px round it are.
 */
class OutlineFace(private val region: Region, private val centerX: Float, private val centerY: Float) : FaceArea {
    override fun holds(x: Float, y: Float, gap: Float): Boolean {
        val px = centerX + x
        val py = centerY + y
        if (!region.contains(px.toInt(), py.toInt())) return false
        if (gap <= 0f) return true
        return AROUND.all { (ux, uy) -> region.contains((px + ux * gap).toInt(), (py + uy * gap).toInt()) }
    }

    private companion object {
        private const val D = 0.70710677f
        /** Eight ways round a point, a unit away. */
        val AROUND = listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f, D to D, D to -D, -D to D, -D to -D)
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

/**
 * A key's legends as built, for [LegendFit] (#266): the [main] label, [fullPx] before it is fitted, the
 * hint or icon in its [corner] ([hintFullPx] before it is fitted, for a hint), and the [forms] the label
 * and [hintForms] the hint may be shown in (as written, capital with Shift). [fit] is where they are,
 * once the key is laid out.
 */
internal class KeyLegend(
    val main: TextView,
    val corner: View?,
    val forms: List<String>,
    val hintForms: List<String>,
    val fullPx: Float,
    val hintFullPx: Float,
    /** The share of the key's width the label keeps clear at each side (#387); 0 = up to its edges. */
    val sideMargin: Float = 0f,
    /** The least share of its size the hint shrinks to ([KeyFit.minHintShare]). */
    val minHintShare: Float = LegendFit.MIN_HINT_SHARE,
    /** How far below the face's centre the label is drawn (#387), leaving the hint more room above it. */
    val labelDrop: Float = 0f,
    /**
     * The narrowest the label is drawn, as a share of its width (#768): a large key's wide letter (Щ, Ж, Ю, M, W) that
     * does not fit its key at the page's size is drawn narrower ([squeeze]), down to this, not the page smaller. 1: never.
     */
    val minScaleX: Float = 1f,
    /**
     * The largest size of the hint, px, per px of the label's (#768): a large key's hint stays well under its letter.
     * Set before [measure], once the page's letters and hints are known.
     */
    var maxHintPerLabelPx: Float = Float.MAX_VALUE,
) {
    var fit: KeyFit? = null

    /**
     * Where [measure] fitted the label on a skin's face (#768): the middle of its page's letters, px below the label's
     * centre at full size, put on the face's centre. Null when the label is fitted where it is laid out.
     */
    var centredOn: Float? = null
        private set

    /**
     * Draws the label at [labelShare] of its size and the hint at what is left for it. An icon in the corner
     * gets smaller into its corner as a hint does (#598): a label drawn under it, as a comma under the
     * microphone when SHOW_VOICE_MARK is on, rises towards it as the label gets smaller.
     * The hint takes its size from the label at [hintFor] of its size: the page's share with Shift off, so a Shift
     * press that makes the capitals smaller leaves the hints as they are (#768). The label is drawn [scaleX] times as wide,
     * and [ownShare] times the page's size, Shift [shifted] or not.
     */
    fun apply(labelShare: Float, hintFor: Float = labelShare, shifted: Boolean = false) {
        main.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, fullPx * labelShare * ownShare(shifted))
        if (main.textScaleX != scaleX) main.textScaleX = scaleX
        val corner = corner ?: return
        val share = fit?.hintShare(hintFor) ?: 1f
        if (corner is TextView) {
            corner.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, hintFullPx * share)
            return
        }
        val lp = corner.layoutParams as? FrameLayout.LayoutParams ?: return
        val middle = lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL
        corner.pivotX = if (middle) lp.width / 2f else lp.width.toFloat()
        corner.pivotY = 0f
        corner.scaleX = share
        corner.scaleY = share
    }

    /**
     * Measures [fit] for a key [w] x [h] px whose face's centre is [faceDy] px below the key's centre,
     * the label centred on the face, leaving [gap] px between label and hint. A form [isCapital] is
     * drawn lower by twice the height capitals have over small letters (the label is centred, so it
     * moves by half of its top padding; a label drawn lower ([labelDrop]) is moved down by as much). The corner is where its layout params put it: its own layout
     * may not have caught up with them yet.
     *
     * A rimmed key's round [face] (#598) keeps the label's letters [faceGap] px inside it too: the form the
     * key shows at rest ([restForm]) in [KeyFit.boxShare], the one Shift shows ([shiftForm]) in
     * [KeyFit.shiftedBoxShare]. A capital takes more of a round face than its small letter, so the small
     * letters keep their size at rest and the page's labels get smaller only while Shift is on.
     * A face a skin draws in its own outline ([skinFace]: a circle, a bubble, a blob) does the same for a
     * large key's label (#598), whose letters would otherwise reach past the face onto its edge.
     *
     * On such a face the label is fitted with [pageMiddle] (the middle of its page's letters, px below the label's
     * centre at full size) on the face's centre (#768), or some px lower under a corner hint ([places]), each keeping
     * [footRoom] (px at full size) under its tails, not [labelDrop] lower, where it is laid out: the page takes the place its letters are
     * largest at ([choose]), and its letters are moved there once their size is known ([centredOn]). Fitted where
     * they were laid out, a circle's narrowing foot held every letter of the page to the size its tails (q, y, р, ק)
     * fitted there, hardly larger than a normal key's.
     *
     * Under a hint set on a plate ([hintPlate], px the plate reaches past the hint's line: a gem skin's, #611) the label
     * keeps clear of the plate, the hint's whole line and that much round it, not only of the hint's letters (#768).
     * A glowing label keeps its glow, [glowGap] px, off its hint too ([KeyFit.glowGap]).
     *
     * A label that may be drawn narrower ([minScaleX] under 1, #768) is measured that narrow too ([squeezed]); [squeeze]
     * measures it again between the two as the page needs.
     */
    fun measure(
        w: Int,
        h: Int,
        faceDy: Float,
        gap: Float,
        face: RoundFace? = null,
        faceGap: Float = 0f,
        skinFace: FaceArea? = null,
        restForm: String = forms.first(),
        shiftForm: String = restForm,
        pageMiddle: Float? = null,
        footRoom: Float = 0f,
        hintPlate: Float = 0f,
        glowGap: Float = 0f,
        isCapital: (String) -> Boolean,
    ) {
        val at = { scaleX: Float, only: Int? ->
            measureAt(scaleX, only, w, h, faceDy, gap, face, faceGap, skinFace, restForm, shiftForm, pageMiddle, footRoom, hintPlate, glowGap, isCapital)
        }
        remeasure = at
        narrower.clear()
        places = at(1f, null)
        squeezed = if (minScaleX < 1f) at(minScaleX, null) else places
        choose(0)
    }

    /** The places [measure] finds for the label drawn [scaleX] times as wide; only the [only]th of them, when set. */
    private fun measureAt(
        scaleX: Float,
        only: Int?,
        w: Int,
        h: Int,
        faceDy: Float,
        gap: Float,
        face: RoundFace?,
        faceGap: Float,
        skinFace: FaceArea?,
        restForm: String,
        shiftForm: String,
        pageMiddle: Float?,
        footRoom: Float,
        hintPlate: Float,
        glowGap: Float,
        isCapital: (String) -> Boolean,
    ): List<Place> {
        val r = Rect()
        // The label's own paint may be drawing it narrower already: measured as wide as asked.
        val paint = Paint(main.paint).apply { textSize = fullPx; textScaleX = scaleX }
        val metrics = paint.fontMetrics
        val drop = capitalDrop(paint, r)
        val lineHeight = metrics.descent - metrics.ascent
        // Gravity CENTER, no font padding: the line (ascent to descent) is centred, so its baseline is here.
        val centredBaseline = -lineHeight / 2 - metrics.ascent
        // A letter drawn in a letter style (#487) keeps the style's proportions whatever the font is: it is
        // measured by its own paths, centred across its view on the text's baseline, not by the font.
        val styled = main as? StyledLegendView
        val inks = forms.map { form -> styled?.pathsAt(form, fullPx, scaleX)?.bounds }
        // Each form's line, as the label's view lays it out: its width and its height. A capital's padding
        // is left out: it only moves the capital down into the line's descent, which a capital leaves empty.
        val lines = forms.mapIndexed { i, form ->
            // Lowered labels have less room below the centre. Include the capital's shift in their ink bounds.
            val lower = if (labelDrop > 0f && isCapital(form)) drop.toFloat() else 0f
            val ink = inks[i] ?: run {
                val height = if (labelDrop > 0f) glyphHeight(paint, form, metrics, r, lower) else lineHeight
                return@mapIndexed paint.measureText(form) to height
            }
            val baseline = centredBaseline + lower
            val inkHeight = 2f * maxOf(-(baseline + ink.top), baseline + ink.bottom)
            val height = if (labelDrop > 0f) inkHeight else maxOf(lineHeight, inkHeight)
            2f * maxOf(ink.right, -ink.left) to height
        }
        // A form's letters from the label's centre at full size, as drawn (a capital lower).
        fun inkOf(form: String): KeyFit.Ink {
            val baseline = (if (isCapital(form)) drop.toFloat() else 0f) + centredBaseline
            return styled?.pathsAt(form, fullPx, scaleX)?.bounds?.let { KeyFit.Ink(it.left, baseline + it.top, it.right, baseline + it.bottom) }
                ?: run {
                    paint.getTextBounds(form, 0, form.length, r)
                    val half = paint.measureText(form) / 2
                    KeyFit.Ink(r.left - half, baseline + r.top, r.right - half, baseline + r.bottom)
                }
        }
        val restInk = inkOf(restForm)
        val shiftInk = inkOf(shiftForm)
        // On a round face (#598): a form's letters [up] px (at full size) higher than drawn on the line, [dy] px below its
        // centre, with [foot] px (at full size) kept under them.
        fun onFace(form: String, ink: KeyFit.Ink, up: Float, dy: Float, foot: Float): Float {
            val f: FaceArea = face ?: skinFace ?: return Float.MAX_VALUE
            // A ring glyph (#483) is laid out by the face, whatever the label's size: only its letter follows that size.
            if (face != null) styled?.ringLetterShare(face, form, fullPx, faceGap)?.let { return it }
            return KeyFit.faceShare(f, listOf(KeyFit.Ink(ink.left, ink.top - up, ink.right, ink.bottom - up + foot)), dx = 0f, dy = dy, gap = faceGap)
        }
        // A pixel of slack, as the views round their sizes: a label that fits as laid out keeps its size.
        // A label drawn lower keeps as much room under it as above it, inside the key.
        val inBox = minOf(
            KeyFit.boxShare(w * (1f - 2f * sideMargin) + BOX_SLACK_PX, h - 2f * labelDrop + BOX_SLACK_PX, lines),
            if (labelDrop > 0f) lineBoxShare(paint, h) else Float.MAX_VALUE,
        )
        // Where the hint's letters are, at full size, in each of its forms: it is as wide as its text, drawn from its
        // left edge; an icon of a fixed size, the whole of it.
        val lp = corner?.layoutParams as? FrameLayout.LayoutParams
        val middle = lp != null && lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL
        val hintBox: Pair<Float, Float>? = when {
            corner == null || lp == null -> null
            corner is TextView -> {
                val hint = Paint(corner.paint).apply { textSize = hintFullPx }
                val ascent = hint.fontMetrics.ascent
                val descent = hint.fontMetrics.descent
                val boxes = hintForms.ifEmpty { listOf(corner.text.toString()) }.map { text ->
                    hint.getTextBounds(text, 0, text.length, r)
                    val width = hint.measureText(text)
                    // A plate lies under the hint's whole line, a little wider ([hintPlate]): the label keeps clear of it.
                    if (hintPlate > 0f) return@map (if (middle) width / 2 else width) to (descent - ascent)
                    ((if (middle) width / 2 else width) - r.left) to (-ascent + r.bottom)
                }
                boxes.maxOf { it.first } to boxes.maxOf { it.second }
            }
            else -> corner.layoutParams.width.toFloat().let { if (middle) it / 2 else it } to corner.layoutParams.height.toFloat()
        }
        val hintCap = if (corner is TextView && hintFullPx > 0f && maxHintPerLabelPx < Float.MAX_VALUE) maxHintPerLabelPx * fullPx / hintFullPx else Float.MAX_VALUE

        // The fit with the label's letters [up] px (at full size) higher than on their line, [dy] px below the face's
        // centre, and [foot] px (at full size) kept under them on the face.
        fun fitAt(up: Float, dy: Float, foot: Float = 0f): KeyFit {
            val letters = forms.mapIndexed { i, form ->
                val padding = if (isCapital(form)) 2f * drop else 0f
                // The line is centred under the top padding.
                val baseline = padding / 2 + centredBaseline - up
                val ink = inks[i] ?: run {
                    paint.getTextBounds(form, 0, form.length, r)
                    return@mapIndexed KeyFit.Letters(right = r.right - paint.measureText(form) / 2, top = baseline + r.top)
                }
                KeyFit.Letters(right = ink.right, top = baseline + ink.top)
            }
            val placed = KeyFit(
                centerX = w / 2f, centerY = h / 2f + faceDy + dy, letters = letters, anchorX = null, gap = gap,
                minHintShare = minHintShare,
                boxShare = minOf(inBox, onFace(restForm, restInk, up, dy, foot)),
                shiftedBoxShare = minOf(inBox, onFace(shiftForm, shiftInk, up, dy, foot)),
            )
            if (hintBox == null || lp == null) return placed
            return placed.copy(
                anchorX = if (middle) w / 2f else (w - lp.rightMargin).toFloat(), hintLeft = hintBox.first,
                anchorY = lp.topMargin.toFloat(), hintBottom = hintBox.second, maxHintPerLabel = hintCap,
                gap = gap + hintPlate, glowGap = glowGap,
            )
        }
        // The same fit held only by the key and the hint, not by a skin's face: as a normal key's label is held. A
        // typewriter's round face (#598) still holds it: its letters would run onto the metal rim.
        fun free(fit: KeyFit) = if (face != null) fit else fit.copy(boxShare = inBox, shiftedBoxShare = inBox)

        // On a skin's face, the places the page's letters may take (#768): the middle of the page's letters on the face's
        // centre, or lower, under a corner hint, each keeping [footRoom] under its tails. The page takes the one its
        // letters are largest at ([choose]).
        // The lower places are px lower, whatever the label's size: a hint over it keeps its own size (#768).
        val centre = pageMiddle?.takeIf { face == null && skinFace != null }
            ?: return listOf(fitAt(0f, labelDrop).let { Place(null, 0f, it, free(it)) })
        val steps = only?.let { listOf(PLACE_STEPS[it.coerceIn(PLACE_STEPS.indices)]) } ?: PLACE_STEPS
        return steps.map { step -> (step * h).let { dy -> fitAt(centre, dy, footRoom).let { Place(centre, dy, it, free(it)) } } }
    }

    /**
     * A place [measure] found for the label on a skin's face (#768): the middle of its page's letters, [on] px below
     * the label's centre at full size, put [dy] px below the face's centre; [fit] is the label's fit there, and [free]
     * the same held only by its key and its hint, as on a normal key, which a face does not hold its label to.
     */
    data class Place(val on: Float?, val dy: Float, val fit: KeyFit, val free: KeyFit = fit)

    /**
     * Fits the label in its [i]th place free of its face ([choose]), its hint no larger than [hintShare] of its size
     * and shrinking as a normal key's does ([LegendFit.MIN_HINT_SHARE] of that): a large key's letters at a normal
     * key's size, its hint as a normal key's hint (#768).
     */
    fun chooseFree(i: Int, hintShare: Float) {
        choose(i, free = true)
        freeHint = hintShare.coerceIn(0f, 1f)
        fit = fit?.let { freed(it, freeHint) }
    }

    /**
     * [fit] with its hint held as [chooseFree] holds it, no larger than [hintShare] of its size. A hint over the label
     * also gives way to its glow ([KeyFit.hintOverGlow]): a normal key's hint over a letter of a normal key's size, set
     * where a large key's letters go, sat in a Щ's halo.
     */
    private fun freed(fit: KeyFit, hintShare: Float): KeyFit = fit.copy(
        minHintShare = hintShare * LegendFit.MIN_HINT_SHARE, maxHintPerLabel = Float.MAX_VALUE, hintCeiling = hintShare,
        hintOverGlow = true,
    )

    /** The hint's share [chooseFree] last held the label's hint to. */
    private var freeHint = 1f

    /**
     * Draws a label freed of its face ([chooseFree]) at [share] of its size as wide as it stays on its face there
     * (#768): the widest step from its full width down to [minScaleX] whose fit on the face holds it at [share], with
     * Shift off and on; when none does, the one that keeps most of it on the face. A wide letter that reaches past a
     * circle's edge (Щ) is drawn narrower, off the edge's light, as on a face that holds it.
     */
    fun squeezeOnFace(share: Float) {
        val steps = if (minScaleX >= 1f) 0 else scaleSteps()
        fun onFace(step: Int): Float? = placeAt(step, steps)?.fit?.let { minOf(it.boxShare, it.shiftedBoxShare) }
        var best = 0
        var bestShare = onFace(0) ?: return
        var step = 0
        while (bestShare < share - SCALE_X_SLACK && step < steps) {
            step++
            val at = onFace(step) ?: continue
            if (at > bestShare + SCALE_X_SLACK) {
                best = step
                bestShare = at
            }
        }
        val place = placeAt(best, steps) ?: return
        fit = freed(place.free, freeHint)
        scaleX = widthAt(best, steps)
        faceFit = place.fit
    }

    /** The label's fit on its face as [squeezeOnFace] drew it, for [onFace]; null before. */
    private var faceFit: KeyFit? = null

    /** How much of the page's [share] of its size, Shift [shifted] or not, its face holds the label at, at most all. */
    fun onFace(share: Float, shifted: Boolean): Float =
        faceFit?.let { (if (shifted) it.shiftedBoxShare else it.boxShare) / share }?.coerceAtMost(1f) ?: 1f

    /**
     * Draws the label smaller than its page ([ownShare]) by as much as its face holds it ([onFace]) under the page's
     * typical letter, [restTypical] and [shiftTypical] with Shift off and on, the page's labels at [rest] and [shift]
     * of their size, never under [MIN_OWN_SHARE] of it (#768). Only a letter its face cannot hold as it holds the rest
     * gets smaller (a circle's Щ, whose halo reached the glowing ring): a page whose faces all hold their letters
     * smaller keeps its size, as one letter a little smaller is not seen and a whole page smaller is.
     */
    fun keepOwn(rest: Float, shift: Float, restTypical: Float, shiftTypical: Float) {
        restOwn = (onFace(rest, shifted = false) / restTypical).coerceIn(MIN_OWN_SHARE, 1f)
        shiftOwn = (onFace(shift, shifted = true) / shiftTypical).coerceIn(MIN_OWN_SHARE, 1f)
    }

    /** The label's place at the [step]th of [steps] widths ([widthAt]), in the place it was put in, measured once. */
    private fun placeAt(step: Int, steps: Int): Place? = when {
        step <= 0 -> places.getOrNull(placeIndex)
        step >= steps -> squeezed.getOrNull(placeIndex)
        else -> narrower.getOrPut(step to placeIndex) {
            remeasure?.invoke(widthAt(step, steps), placeIndex)?.firstOrNull() ?: return null
        }
    }

    /** How many [SCALE_X_STEP] steps lead from the full width down to [minScaleX]. */
    private fun scaleSteps(): Int = kotlin.math.ceil((1f - minScaleX) / SCALE_X_STEP - SCALE_X_SLACK).toInt().coerceAtLeast(1)

    /** The places [measure] found for the label, the face's centre first, each lower than the one before. */
    var places: List<Place> = emptyList()
        private set

    /** The same [places] with the label drawn as narrow as it may be ([minScaleX], #768); [places] when it may not. */
    var squeezed: List<Place> = emptyList()
        private set

    /** How far below the face's centre, px, the label's [centredOn] is put in the place chosen ([choose]). */
    var placedDy: Float = 0f
        private set

    /** How wide the label is drawn, as a share of its width (#768): 1, or less when [squeeze] made it narrower. */
    var scaleX: Float = 1f
        private set

    /** Which of its [places] the label was put in ([choose]). */
    private var placeIndex = 0

    /** Measures the label's places again at another width ([measure]'s own), only the one asked for. */
    private var remeasure: ((Float, Int?) -> List<Place>)? = null

    /** The places measured at the widths between [minScaleX] and 1 ([squeeze]), by width step and place. */
    private val narrower = HashMap<Pair<Int, Int>, Place>()

    /**
     * Fits the label in its [i]th place ([places]), or its last when it has fewer; [free] of its face ([Place.free]):
     * where a face would hold a large key's letters under a normal key's, they take the normal size instead (#768).
     * [narrowest]: as narrow as it may be drawn ([squeezed]), which [squeeze] then widens as far as the page allows.
     */
    fun choose(i: Int, free: Boolean = false, narrowest: Boolean = false) {
        val list = if (narrowest) squeezed else places
        val place = list.getOrNull(i) ?: list.lastOrNull() ?: return
        placeIndex = minOf(i, list.size - 1)
        centredOn = place.on
        placedDy = place.dy
        fit = if (free) place.free else place.fit
        scaleX = if (narrowest) minScaleX else 1f
        restOwn = 1f
        shiftOwn = 1f
        faceFit = null
    }

    /**
     * The share of the page's size this label is drawn at, Shift [shifted] or not (#768): 1, or less for a freed letter
     * its face does not hold as it holds the page's others, even drawn narrowest ([keepOwn]).
     */
    fun ownShare(shifted: Boolean): Float = if (shifted) shiftOwn else restOwn

    private var restOwn = 1f
    private var shiftOwn = 1f

    /**
     * Draws the label, put as narrow as it may be ([choose] narrowest), as wide as the page's size allows (#768): the
     * widest of the steps from [minScaleX] to its full width whose fit the page [holds]. A label as wide as its key
     * allows at the page's size keeps its width; only a wider letter (Щ, Ж, Ю, M, W) is drawn narrower, as tall as
     * the others. [holds] is asked with the label's [fit] set to the fit at that width.
     */
    fun squeeze(holds: () -> Boolean) {
        if (scaleX >= 1f) return
        val narrowest = fit
        val steps = scaleSteps()
        // Step 0 is the full width, the last the narrowest, which the page holds: it was fitted so.
        fun fitAt(step: Int): KeyFit? = if (step >= steps) narrowest else placeAt(step, steps)?.fit
        fun tries(step: Int): Boolean = fitAt(step)?.let { fit = it; holds() } == true
        // The widest step the page holds: the full width, or between the widest it does not and the narrowest.
        var tooWide = 0
        var held = steps
        if (tries(0)) held = 0
        while (held - tooWide > 1) {
            val mid = (tooWide + held) / 2
            if (tries(mid)) held = mid else tooWide = mid
        }
        fit = fitAt(held) ?: narrowest
        scaleX = widthAt(held, steps)
    }

    /** The width of the [step]th of [steps] steps from the full width down to [minScaleX]. */
    private fun widthAt(step: Int, steps: Int): Float = if (step >= steps) minScaleX else 1f - step * SCALE_X_STEP

    /**
     * The largest share of their size the forms' lines fit the label's view [h] px high at, laid out as
     * the view lays them out: a fallback font's taller line counts (#387, Hebrew). A line taller than its
     * view is no longer centred in it, so a label held only to its letters' height would be drawn higher.
     * Such a label's capital is moved down, not padded, so it has the view's whole height too.
     */
    private fun lineBoxShare(paint: Paint, h: Int): Float {
        val text = TextPaint(paint)
        return forms.minOfOrNull { form ->
            val width = kotlin.math.ceil(text.measureText(form)).toInt().coerceAtLeast(1)
            val builder = StaticLayout.Builder.obtain(form, 0, form.length, text, width).setIncludePad(main.includeFontPadding)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setUseLineSpacingFromFallbacks(main.isFallbackLineSpacing)
            val needed = builder.build().height.toFloat()
            if (needed > 0f) (h + BOX_SLACK_PX) / needed else Float.MAX_VALUE
        } ?: Float.MAX_VALUE
    }

    /**
     * Twice the farthest [form]'s letters, drawn [lower] px below their line's place, reach above or below
     * the centre of its line in [paint]: the height it needs, centred, to stay inside a key.
     */
    private fun glyphHeight(paint: Paint, form: String, metrics: Paint.FontMetrics, r: Rect, lower: Float): Float {
        paint.getTextBounds(form, 0, form.length, r)
        val baseline = lower - (metrics.descent - metrics.ascent) / 2 - metrics.ascent
        return 2f * maxOf(-(baseline + r.top), baseline + r.bottom)
    }

    companion object {
        /**
         * How far below a skin face's centre the middle of a large page's letters may be fitted, in shares of the key's
         * height (#768): on the centre, or lower under a corner hint, as far as their tails then leave room.
         */
        private val PLACE_STEPS = List(8) { it * 0.025f }

        /**
         * The steps a wide letter is drawn narrower by ([squeeze], #768), as a share of its width: fine enough that it
         * is hardly narrower than it needs, few enough that it is measured only a few times.
         */
        private const val SCALE_X_STEP = 0.02f

        /** Rounding taken off when the steps to [minScaleX] are counted: 0.2 / 0.02 is 10 steps, not 11. */
        private const val SCALE_X_SLACK = 0.001f

        /**
         * The smallest share of the page's size a freed letter is drawn at when its face does not hold it ([ownShare],
         * #768): one letter a little smaller is hardly seen, a whole page smaller is.
         */
        private const val MIN_OWN_SHARE = 0.9f

        /** The rounding a label's view may take beyond its key's edges when laid out (#386). */
        private const val BOX_SLACK_PX = 1f

        /** How much taller a capital is than a small letter in [paint]: how much lower it is drawn. */
        fun capitalDrop(paint: Paint, scratch: Rect = Rect()): Int {
            paint.getTextBounds("H", 0, 1, scratch)
            val cap = scratch.height()
            paint.getTextBounds("x", 0, 1, scratch)
            return (cap - scratch.height()).coerceAtLeast(0)
        }
    }
}
