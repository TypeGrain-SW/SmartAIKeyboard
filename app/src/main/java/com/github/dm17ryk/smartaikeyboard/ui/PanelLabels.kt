package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextPaint
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil

/**
 * A label of up to two lines whose longest word always stays whole (#185): a word wider than the view, as
 * «Копировать» on a narrow tile, makes the letters as much smaller as it takes, down to [LEAST_SHARE].
 */
@SuppressLint("AppCompatCustomView")
internal class WordFitText(context: Context) : TextView(context) {
    private val probe = TextPaint()
    private var fullPx = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (fullPx == 0f) fullPx = textSize
        val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && room > 0) {
            probe.set(paint)
            probe.textSize = fullPx
            val widest = text.split(' ').maxOf { probe.measureText(it) }
            val px = if (widest <= room) fullPx else fullPx * (room / widest).coerceAtLeast(LEAST_SHARE)
            if (px != textSize) setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        const val LEAST_SHARE = 0.6f
    }
}

/**
 * A panel's bottom bar (#185): its text buttons at their full size when they fit side by side. When a
 * language's longer words do not fit, every button first gives up part of its side padding, then its
 * letters get smaller together, down to [LEAST_SHARE], so no button is pushed off the bar or cut.
 */
internal class ButtonBar(context: Context) : LinearLayout(context) {
    private class Full(val px: Float, val pad: Int)

    private val full = LinkedHashMap<TextView, Full>()
    private val probe = TextPaint()

    /** Adds [button] as one that may shrink. */
    fun addButton(button: TextView, params: LayoutParams) {
        full[button] = Full(button.textSize, button.paddingLeft)
        addView(button, params)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) fit(widthMeasureSpec, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Measured with a paint of its own, so a button changes only when its size does. */
    private fun fit(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val shown = full.filterKeys { it.visibility != GONE }
        var room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        for (i in 0 until childCount) {
            val other = getChildAt(i)
            if (other in full || other.visibility == GONE || other.layoutParams.width == 0) continue
            measureChild(other, widthMeasureSpec, heightMeasureSpec)
            room -= other.measuredWidth
        }
        val words = shown.entries.sumOf { (button, f) -> wordsWidth(button, f.px) }
        val pads = shown.values.sumOf { 2 * it.pad }
        val narrow = words + pads > room
        val left = room - shown.values.sumOf { 2 * (it.pad / 2) }
        val share = if (narrow && words > left) (left / words.toFloat()).coerceIn(LEAST_SHARE, 1f) else 1f
        for ((button, f) in shown) {
            val px = f.px * share
            val pad = if (narrow) f.pad / 2 else f.pad
            if (button.textSize != px) button.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
            if (button.paddingLeft != pad) button.setPadding(pad, 0, pad, 0)
        }
    }

    /** The label's width at [px], rounded up as the view rounds it. */
    private fun wordsWidth(button: TextView, px: Float): Int {
        probe.set(button.paint)
        probe.textSize = px
        return ceil(probe.measureText(button.text.toString())).toInt() + 1
    }

    private companion object {
        const val LEAST_SHARE = 0.6f
    }
}
