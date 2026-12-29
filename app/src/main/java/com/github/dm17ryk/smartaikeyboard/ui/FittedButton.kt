package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable

/**
 * A function key with a text label ("123", "ABC", "{&="), drawn at [fullPx] or as much smaller as it
 * takes to fit the key (#386): on a big keyboard the larger label stops at a narrow key's edges, and is
 * never cut off. On a round typewriter key it sits in the middle of the face and keeps inside it, off the
 * metal rim (#598). A label of several letters keeps [MARGIN_DP] of any key's face on each side (#874): where it
 * would not, it is drawn in the middle of the face and smaller. A label that fits is drawn at exactly [fullPx]. Given its keycap
 * ([followPress]), it sinks with the face while the key is held. The panels' ABC key ([AbcButton], #462) is
 * one too.
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
internal open class FittedButton(context: Context) : Button(context) {
    /** The label's size in px when the key has room for it. */
    var fullPx: Float = textSize
        set(value) {
            field = value
            setTextSize(TypedValue.COMPLEX_UNIT_PX, value)
        }

    /**
     * How far down the label is drawn from where its padding centres it, in px (negative: up): onto the middle
     * of a round typewriter key's face (#598), which is higher than the middle of the key. 0 on the other keys.
     */
    @VisibleForTesting
    internal var onFace = 0f
        private set

    /** How far across the label is drawn from where its padding centres it, in px (#874). */
    @VisibleForTesting
    internal var acrossFace = 0f
        private set

    /** How far the label has sunk with the cap's face below where it rests, in px (0 while the key is up). */
    @VisibleForTesting
    internal var labelTravel = 0f
        private set

    /**
     * Sinks the label with [cap]'s face while the key is held, as the letter keys' labels sink (#598): a round
     * typewriter cap goes down by several dp, and a label left where it rests would stick out over its rim.
     */
    fun followPress(cap: KeycapDrawable) {
        cap.onFaceMoved = { dy -> sinkLabel(dy - cap.restingFaceOffset()) }
    }

    protected fun sinkLabel(travel: Float) {
        if (travel == labelTravel) return
        labelTravel = travel
        invalidate()
    }

    /**
     * How narrow the label's letters may be drawn to keep their height where the key is too narrow for them
     * (#985): 1, not at all.
     */
    var narrowest = 1f

    /** The width of the letters being tried by [onMeasure]. */
    private var across = 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        across = 1f
        var px = sizeFor(widthMeasureSpec, heightMeasureSpec)
        // Too small beside the page's other labels: narrower letters before smaller ones, when that gains height.
        if (narrowest < 1f && px < fullPx * SQUEEZE_BELOW) {
            across = (px / fullPx).coerceAtLeast(narrowest)
            val squeezed = sizeFor(widthMeasureSpec, heightMeasureSpec)
            if (squeezed > px) px = squeezed else { across = 1f; px = sizeFor(widthMeasureSpec, heightMeasureSpec) }
        }
        if (textScaleX != across) textScaleX = across
        if (textSize != px) setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** The label's size in px at the width [across]; also puts it on its face ([onFace], [acrossFace]). */
    private fun sizeFor(widthMeasureSpec: Int, heightMeasureSpec: Int): Float {
        val room = KeyFit.boxShare(
            room(widthMeasureSpec, paddingLeft + paddingRight),
            room(heightMeasureSpec, paddingTop + paddingBottom),
            listOf(lineAt(fullPx)),
        )
        val fits = minOf(room, faceShare(widthMeasureSpec, heightMeasureSpec)).coerceAtMost(1f)
        return fullPx * marginShare(widthMeasureSpec, heightMeasureSpec, fits)
    }

    /** The label's paint at [px], its letters as wide as the ones being tried. */
    private fun trial(px: Float) = Paint(paint).apply { textSize = px; textScaleX = across }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        reportInk()
    }

    /**
     * Tells the keycap where the label's letters are, from its resting face's middle (#598): a skin's shade under
     * the legend ([KeycapDrawable.followsLegend]) reaches a large keyboard's wider label too. It runs on layout only:
     * these keys get their text before they are laid out and keep it, so the box stays the label's; a key that
     * changed its text at a fixed size, with no new layout, would have to report it again.
     */
    private fun reportInk() {
        val line = layout
        if (line == null || width == 0 || height == 0) return
        val capBox = Rect()
        val cap = capUnderLabel(capBox)?.takeIf { it.followsLegend } ?: return
        val shown = text.toString()
        if (shown.isEmpty()) { cap.setLegendInk(0f, 0f, 0f, 0f); return }
        val r = Rect().also { paint.getTextBounds(shown, 0, shown.length, it) }
        val x = compoundPaddingLeft + lineLeft(line) + acrossFace - capBox.exactCenterX()
        val y = baseline + onFace - capBox.exactCenterY() - cap.restingFaceOffset(capBox.width(), capBox.height())
        cap.setLegendInk(x + r.left, y + r.top, x + r.right, y + r.bottom)
    }

    /**
     * Where the label's line starts across the room inside the padding, as it is seen. A one-line label measured
     * with no width limit is laid out on a very wide line and scrolled when drawn (the panels' ABC key, as its bar
     * measures it): centred, it shows in the middle of the room, not where its wide line puts it.
     */
    private fun lineLeft(line: Layout): Float {
        val room = width - compoundPaddingLeft - compoundPaddingRight
        if (line.width <= room) return line.getLineLeft(0)
        return if (gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.CENTER_HORIZONTAL) {
            (room - line.getLineWidth(0)) / 2f
        } else {
            line.getLineLeft(0) - scrollX
        }
    }

    /**
     * The keycap behind the label and, in [box], where it is in this view: the background itself, or the keycap
     * inside an [InsetDrawable] (the panels' ABC key, [AbcButton]), inside its insets. Null without a keycap.
     */
    private fun capUnderLabel(box: Rect): KeycapDrawable? {
        box.set(0, 0, width, height)
        val back = background
        if (back is KeycapDrawable) return back
        val cap = (back as? InsetDrawable)?.drawable as? KeycapDrawable ?: return null
        // The inset's padding is its insets plus the keycap's own padding: what is left is the keycap's room. Read
        // without setting any bounds, so nothing is drawn differently.
        val outer = Rect().also { back.getPadding(it) }
        val own = Rect().also { cap.getPadding(it) }
        box.set(outer.left - own.left, outer.top - own.top, width - (outer.right - own.right), height - (outer.bottom - own.bottom))
        return cap
    }

    /** The label, on the face's middle ([onFace]) and sunk with it ([labelTravel]); the keycap behind it is drawn before. */
    override fun onDraw(canvas: Canvas) {
        val dy = onFace + labelTravel
        if (dy == 0f && acrossFace == 0f) return super.onDraw(canvas)
        val saved = canvas.save()
        canvas.translate(acrossFace, dy)
        super.onDraw(canvas)
        canvas.restoreToCount(saved)
    }

    /** The room a measure spec leaves the label inside [padding]; no limit when the parent sets none. */
    private fun room(spec: Int, padding: Int): Float =
        if (MeasureSpec.getMode(spec) == MeasureSpec.UNSPECIFIED) Float.MAX_VALUE
        else (MeasureSpec.getSize(spec) - padding).coerceAtLeast(0).toFloat()

    /** The label's one line at [px]: its width and its height, as the view lays it out. */
    private fun lineAt(px: Float): Pair<Float, Float> {
        val p = trial(px)
        val m = p.fontMetrics
        val height = if (includeFontPadding) m.bottom - m.top else m.descent - m.ascent
        return p.measureText(text.toString()) to height
    }

    /**
     * On a round typewriter key, the largest share of [fullPx] the label's letters fit its face at, clear of
     * the rim (#598), the label moved ([onFace]) to the middle of the face; no limit on other keys or when the
     * parent sets no size.
     *
     * A key that moves its label itself ([KeycapDrawable.movesLegend]: over a skin's caption) keeps it where
     * its padding puts it, and the label is fitted there.
     */
    private fun faceShare(widthSpec: Int, heightSpec: Int): Float {
        onFace = 0f
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) {
            return Float.MAX_VALUE
        }
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        val cap = background as? KeycapDrawable ?: return Float.MAX_VALUE
        val face = cap.restingRoundFace(w, h) ?: return Float.MAX_VALUE
        val shown = text.toString()
        val p = trial(fullPx)
        val m = p.fontMetrics
        val bounds = Rect().also { p.getTextBounds(shown, 0, shown.length, it) }
        // The line is centred in what the padding leaves, so its baseline is this far below that middle; the
        // text is centred across.
        val baseline = if (includeFontPadding) -(m.top + m.bottom) / 2f else -(m.ascent + m.descent) / 2f
        val half = p.measureText(shown) / 2f
        val ink = KeyFit.Ink(bounds.left - half, baseline + bounds.top, bounds.right - half, baseline + bounds.bottom)
        // Where the padding centres the line, from the face's centre.
        val dx = paddingLeft + (w - paddingLeft - paddingRight) / 2f - w / 2f - face.centerDx
        val dy = paddingTop + (h - paddingTop - paddingBottom) / 2f - h / 2f - face.centerDy
        if (!cap.movesLegend) onFace = -dy
        return KeyFit.faceShare(face, listOf(ink), dx, dy + onFace, RoundFace.GAP_DP * resources.displayMetrics.density)
    }

    /**
     * [share] of [fullPx], or less where a label of several letters would come nearer than [MARGIN_DP] to a side
     * of its face at it (#874): the label is then moved across ([acrossFace]) to the middle of the face. A label
     * that keeps the margin, and one letter, are left where and as large as they were.
     */
    private fun marginShare(widthSpec: Int, heightSpec: Int, share: Float): Float {
        acrossFace = 0f
        val shown = text.toString()
        if (shown.length < 2) return share
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) return share
        val cap = background as? KeycapDrawable ?: return share
        // A skin's picture stands in the label's place (#535).
        if (cap.showsPicture) return share
        val face = cap.restingLabelFace(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec)) ?: return share
        val margin = MARGIN_DP * resources.displayMetrics.density
        val p = trial(fullPx)
        val m = p.fontMetrics
        val bounds = Rect().also { p.getTextBounds(shown, 0, shown.length, it) }
        val baseline = if (includeFontPadding) -(m.top + m.bottom) / 2f else -(m.ascent + m.descent) / 2f
        val half = p.measureText(shown) / 2f
        val ink = KeyFit.Ink(bounds.left - half, baseline + bounds.top, bounds.right - half, baseline + bounds.bottom)
        // Where the line is drawn, from the face's centre. On a honeycomb the padding carries the face's shift.
        val stagger = cap.interlock != null
        val dx = (if (stagger) face.movedX else (paddingLeft - paddingRight) / 2f) - face.centerDx
        val dy = (if (stagger) face.movedY else (paddingTop - paddingBottom) / 2f) + onFace - face.centerDy
        // Narrowed letters are fitted to the edge of the margin: their box, in whole pixels, needs the spare one.
        val spare = if (across < 1f) 2f else 0f
        val sides = object : FaceArea {
            override fun holds(x: Float, y: Float, gap: Float): Boolean =
                face.area.holds(x - gap, y, 0f) && face.area.holds(x + gap, y, 0f)
        }
        val kept = listOf(ink.left to ink.top, ink.right to ink.top, ink.left to ink.bottom, ink.right to ink.bottom)
            .all { (x, y) -> sides.holds(dx + share * x, dy + share * y, margin + spare) }
        if (kept) return share
        // Off the face even in its middle: nothing to fit it to.
        if (!sides.holds(0f, dy, margin)) return share
        acrossFace = -dx
        // A pixel more than the margin: the letters' box is in whole pixels and need not shrink evenly.
        return KeyFit.faceShare(sides, listOf(ink), 0f, dy, margin + 1f + spare, upTo = share).coerceAtMost(share)
    }

    private companion object {
        /** The least of the face left on each side of a label of several letters (#874), dp. */
        const val MARGIN_DP = 2f

        /** A label that may be drawn narrower is, once it would be smaller than this share of its full size. */
        const val SQUEEZE_BELOW = 0.93f
    }
}
