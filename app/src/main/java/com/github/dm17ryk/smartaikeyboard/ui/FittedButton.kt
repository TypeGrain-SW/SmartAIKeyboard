package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.util.TypedValue
import android.widget.Button

/**
 * A function key with a text label ("123", "ABC", "{&="), drawn at [fullPx] or as much smaller as it
 * takes to fit the key (#386): on a big keyboard the larger label stops at a narrow key's edges, and is
 * never cut off. A label that fits is drawn at exactly [fullPx], as before. The panels' ABC key
 * ([AbcButton], #462) is one too.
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
        val px = fullPx * room.coerceAtMost(1f)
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
}
