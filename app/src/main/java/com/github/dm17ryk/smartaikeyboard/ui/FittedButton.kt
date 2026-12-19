package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import android.util.TypedValue
import android.widget.Button
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable

/**
 * A function key with a text label ("123", "ABC", "{&="), drawn at [fullPx] or as much smaller as it
 * takes to fit the key (#386): on a big keyboard the larger label stops at a narrow key's edges, and is
 * never cut off. On a round typewriter key it also keeps inside the face, off the metal rim (#598). A
 * label that fits is drawn at exactly [fullPx], as before. The panels' ABC key ([AbcButton], #462) is one too.
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
internal open class FittedButton(context: Context) : Button(context) {
    /** The label's size in px when the key has room for it. */
    var fullPx: Float = textSize
        set(value) {
            field = value
            setTextSize(TypedValue.COMPLEX_UNIT_PX, value)
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = KeyFit.boxShare(
            room(widthMeasureSpec, paddingLeft + paddingRight),
            room(heightMeasureSpec, paddingTop + paddingBottom),
            listOf(lineAt(fullPx)),
        )
        val px = fullPx * minOf(room, faceShare(widthMeasureSpec, heightMeasureSpec)).coerceAtMost(1f)
        if (textSize != px) setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** The room a measure spec leaves the label inside [padding]; no limit when the parent sets none. */
    private fun room(spec: Int, padding: Int): Float =
        if (MeasureSpec.getMode(spec) == MeasureSpec.UNSPECIFIED) Float.MAX_VALUE
        else (MeasureSpec.getSize(spec) - padding).coerceAtLeast(0).toFloat()

    /** The label's one line at [px]: its width and its height, as the view lays it out. */
    private fun lineAt(px: Float): Pair<Float, Float> {
        val p = Paint(paint).apply { textSize = px }
        val m = p.fontMetrics
        val height = if (includeFontPadding) m.bottom - m.top else m.descent - m.ascent
        return p.measureText(text.toString()) to height
    }

    /**
     * On a round typewriter key, the largest share of [fullPx] the label's letters fit its face at, clear of
     * the rim (#598); no limit on other keys or when the parent sets no size.
     */
    private fun faceShare(widthSpec: Int, heightSpec: Int): Float {
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) {
            return Float.MAX_VALUE
        }
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        val face = (background as? KeycapDrawable)?.restingRoundFace(w, h) ?: return Float.MAX_VALUE
        val shown = text.toString()
        val p = Paint(paint).apply { textSize = fullPx }
        val m = p.fontMetrics
        val bounds = Rect().also { p.getTextBounds(shown, 0, shown.length, it) }
        // The line is centred in the key, so its baseline is this far below the middle; the text is centred across.
        val baseline = if (includeFontPadding) -(m.top + m.bottom) / 2f else -(m.ascent + m.descent) / 2f
        val half = p.measureText(shown) / 2f
        val ink = KeyFit.Ink(bounds.left - half, baseline + bounds.top, bounds.right - half, baseline + bounds.bottom)
        val dx = paddingLeft + (w - paddingLeft - paddingRight) / 2f - w / 2f - face.centerDx
        val dy = paddingTop + (h - paddingTop - paddingBottom) / 2f - h / 2f - face.centerDy
        return KeyFit.faceShare(face, listOf(ink), dx, dy, RoundFace.GAP_DP * resources.displayMetrics.density)
    }
}
