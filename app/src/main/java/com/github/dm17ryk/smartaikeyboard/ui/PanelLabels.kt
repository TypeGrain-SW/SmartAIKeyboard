package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil

/**
 * A label of up to two lines whose longest word always stays whole (#185): a word wider than the view, as
 * «Копировать» on a narrow tile, makes the letters as much smaller as it takes, down to [LEAST_SHARE]. With [lines],
 * so does a text that takes more lines than that (#1267).
 */
@SuppressLint("AppCompatCustomView")
internal class WordFitText(context: Context, private val lines: Int = Int.MAX_VALUE) : TextView(context) {
    private val probe = TextPaint()
    private var fullPx = 0f

    /** Another text is fitted anew, also where it takes as many lines as the last one: the view would keep that one's size. */
    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        requestLayout()
    }

    /** Another size for the text where it has the room. */
    fun setFullSize(sp: Float) {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        fullPx = textSize
    }

    /** [setFullSize] in px. */
    fun setFullSizePx(px: Float) {
        fullPx = px
        if (textSize != px) setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (fullPx == 0f) fullPx = textSize
        val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && room > 0) {
            probe.set(paint)
            probe.textSize = fullPx
            val widest = text.split(' ').maxOf { probe.measureText(it) }
            var px = if (widest <= room) fullPx else fullPx * (room / widest).coerceAtLeast(LEAST_SHARE)
            while (px > fullPx * LEAST_SHARE && linesAt(px, room) > lines) px = (px - 1f).coerceAtLeast(fullPx * LEAST_SHARE)
            if (px != textSize) setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun linesAt(px: Float, room: Int): Int {
        if (lines == Int.MAX_VALUE) return 1
        probe.textSize = px
        return StaticLayout.Builder.obtain(text, 0, text.length, probe, room)
            .setBreakStrategy(breakStrategy).setHyphenationFrequency(hyphenationFrequency).build().lineCount
    }

    companion object {
        private const val LEAST_SHARE = 0.6f

        /** The widest word of [texts] as [paint] draws it, px. */
        fun widestWord(texts: List<String>, paint: TextPaint): Int =
            texts.flatMap { it.split(' ') }.maxOfOrNull { ceil(paint.measureText(it)).toInt() } ?: 0
    }
}

/**
 * A panel's bottom bar (#185): its text buttons at their full size when they fit side by side. When a
 * language's longer words do not fit, every button first gives up part of its side padding, then its
 * letters get smaller together, down to [LEAST_SHARE], so no button is pushed off the bar or cut.
 */
internal class ButtonBar(context: Context) : LinearLayout(context) {
    /** A button's full size, and the side padding this bar gave it last ([given]): another one is new, from its theme. */
    private class Full(val px: Float, var pad: Int, var given: Int = pad)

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
        // The filled button gets its face, with wider sides, when the theme is applied: after it was added.
        for ((button, f) in shown) if (button.paddingLeft != f.given) { f.pad = button.paddingLeft; f.given = f.pad }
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
        val left = room - shown.values.sumOf { 2 * narrowPad(it.pad) }
        val share = if (narrow && words > left) (left / words.toFloat()).coerceIn(LEAST_SHARE, 1f) else 1f
        for ((button, f) in shown) {
            val px = f.px * share
            val pad = if (narrow) narrowPad(f.pad) else f.pad
            f.given = pad
            if (button.textSize != px) button.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
            if (button.paddingLeft != pad) button.setPadding(pad, 0, pad, 0)
        }
    }

    /** Half the space of a plain button (12dp); a filled one gives up as much, so its label keeps clear of its round ends. */
    private fun narrowPad(pad: Int) = (pad - (resources.displayMetrics.density * GIVEN_UP_DP).toInt()).coerceAtLeast(0)

    /** The label's width at [px], rounded up as the view rounds it. */
    private fun wordsWidth(button: TextView, px: Float): Int {
        probe.set(button.paint)
        probe.textSize = px
        return ceil(probe.measureText(button.text.toString())).toInt() + 1
    }

    private companion object {
        const val GIVEN_UP_DP = 6
        const val LEAST_SHARE = 0.6f
    }
}
