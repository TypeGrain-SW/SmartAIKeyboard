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
        val left = x - hintLeft * hintShare - gap
        val bottom = anchorY + hintBottom * hintShare + gap
        return letters.minOfOrNull { (right, top) ->
            if (centerX + right <= left || centerY + top >= bottom) return@minOfOrNull 1f
            val beside = if (right > 0f) (left - centerX) / right else 0f
            val under = if (top < 0f) (centerY - bottom) / -top else 0f
            maxOf(beside, under).coerceIn(0f, 1f)
        } ?: 1f
    }

    /**
     * How far up, in px, the label drawn at [labelShare] of its size can move and stay [gap] clear of the hint at
     * the size it keeps beside it ([hintShare]): the room between the hint's foot and the tops of the letters
     * under it (#669). 0 when a letter already reaches the hint's foot; [Float.MAX_VALUE] with no hint, or with no
     * letter under it.
     */
    fun liftRoom(labelShare: Float): Float {
        val x = anchorX ?: return Float.MAX_VALUE
        val share = hintShare(labelShare)
        val left = x - hintLeft * share - gap
        val bottom = anchorY + hintBottom * share + gap
        return letters.minOfOrNull { (right, top) ->
            if (centerX + right * labelShare <= left) Float.MAX_VALUE else centerY + top * labelShare - bottom
        }?.coerceAtLeast(0f) ?: Float.MAX_VALUE
    }

    /**
     * The share (between [LegendFit.MIN_HINT_SHARE] and 1) of its size the hint can keep, clear of the
     * label drawn at [labelShare] of its size, beside it or over it.
     */
    fun hintShare(labelShare: Float): Float {
        val x = anchorX ?: return 1f
        return letters.minOfOrNull { (right, top) ->
            val beside = if (hintLeft > 0f) (x - gap - centerX - right * labelShare) / hintLeft else 1f
            val over = if (hintBottom > 0f) (centerY + top * labelShare - gap - anchorY) / hintBottom else 1f
            maxOf(beside, over)
        }?.coerceIn(minHintShare, 1f) ?: 1f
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
) {
    var fit: KeyFit? = null

    /**
     * Draws the label at [labelShare] of its size and the hint at what is left for it. An icon in the corner
     * gets smaller into its corner as a hint does (#598): a label drawn under it, as a comma under the
     * microphone when SHOW_VOICE_MARK is on, rises towards it as the label gets smaller.
     */
    fun apply(labelShare: Float) {
        main.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, fullPx * labelShare)
        val corner = corner ?: return
        val share = fit?.hintShare(labelShare) ?: 1f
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
        isCapital: (String) -> Boolean,
    ) {
        val r = Rect()
        val paint = Paint(main.paint).apply { textSize = fullPx }
        val metrics = paint.fontMetrics
        val drop = capitalDrop(paint, r)
        val lineHeight = metrics.descent - metrics.ascent
        // Gravity CENTER, no font padding: the line (ascent to descent) is centred, so its baseline is here.
        val centredBaseline = -lineHeight / 2 - metrics.ascent
        // A letter drawn in a letter style (#487) keeps the style's proportions whatever the font is: it is
        // measured by its own paths, centred across its view on the text's baseline, not by the font.
        val styled = main as? StyledLegendView
        val inks = forms.map { form -> styled?.pathsAt(form, fullPx)?.bounds }
        val letters = forms.mapIndexed { i, form ->
            val padding = if (isCapital(form)) 2f * drop else 0f
            // The line is centred under the top padding.
            val baseline = padding / 2 + centredBaseline
            val ink = inks[i] ?: run {
                paint.getTextBounds(form, 0, form.length, r)
                return@mapIndexed KeyFit.Letters(right = r.right - paint.measureText(form) / 2, top = baseline + r.top)
            }
            KeyFit.Letters(right = ink.right, top = baseline + ink.top)
        }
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
        // On a round face (#598): a form's letters, from the label's centre, as drawn (a capital lower).
        fun onFace(form: String): Float {
            val f: FaceArea = face ?: skinFace ?: return Float.MAX_VALUE
            // A ring glyph (#483) is laid out by the face, whatever the label's size: only its letter follows that size.
            if (face != null) styled?.ringLetterShare(face, form, fullPx, faceGap)?.let { return it }
            val baseline = (if (isCapital(form)) drop.toFloat() else 0f) + centredBaseline
            val ink = styled?.pathsAt(form, fullPx)?.bounds?.let { KeyFit.Ink(it.left, baseline + it.top, it.right, baseline + it.bottom) }
                ?: run {
                    paint.getTextBounds(form, 0, form.length, r)
                    val half = paint.measureText(form) / 2
                    KeyFit.Ink(r.left - half, baseline + r.top, r.right - half, baseline + r.bottom)
                }
            return KeyFit.faceShare(f, listOf(ink), dx = 0f, dy = labelDrop, gap = faceGap)
        }
        // A pixel of slack, as the views round their sizes: a label that fits as laid out keeps its size.
        // A label drawn lower keeps as much room under it as above it, inside the key.
        val inBox = minOf(
            KeyFit.boxShare(w * (1f - 2f * sideMargin) + BOX_SLACK_PX, h - 2f * labelDrop + BOX_SLACK_PX, lines),
            if (labelDrop > 0f) lineBoxShare(paint, h) else Float.MAX_VALUE,
        )
        val centered = KeyFit(
            centerX = w / 2f, centerY = h / 2f + faceDy + labelDrop, letters = letters, anchorX = null, gap = gap,
            minHintShare = minHintShare,
            boxShare = minOf(inBox, onFace(restForm)),
            shiftedBoxShare = minOf(inBox, onFace(shiftForm)),
        )
        val corner = corner ?: run { fit = centered; return }
        val lp = corner.layoutParams as FrameLayout.LayoutParams
        val middle = lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL
        val anchorX = if (middle) w / 2f else (w - lp.rightMargin).toFloat()
        fit = if (corner is TextView) {
            // The hint's letters at full size, in each of its forms: it is as wide as its text, drawn from its left edge.
            val hint = Paint(corner.paint).apply { textSize = hintFullPx }
            val ascent = hint.fontMetrics.ascent
            val boxes = hintForms.ifEmpty { listOf(corner.text.toString()) }.map { text ->
                hint.getTextBounds(text, 0, text.length, r)
                val width = hint.measureText(text)
                ((if (middle) width / 2 else width) - r.left) to (-ascent + r.bottom)
            }
            centered.copy(
                anchorX = anchorX, hintLeft = boxes.maxOf { it.first },
                anchorY = lp.topMargin.toFloat(), hintBottom = boxes.maxOf { it.second },
            )
        } else {
            // An icon of a fixed size: the whole of it.
            val width = corner.layoutParams.width.toFloat()
            centered.copy(
                anchorX = anchorX, hintLeft = if (middle) width / 2 else width,
                anchorY = lp.topMargin.toFloat(), hintBottom = corner.layoutParams.height.toFloat(),
            )
        }
    }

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
