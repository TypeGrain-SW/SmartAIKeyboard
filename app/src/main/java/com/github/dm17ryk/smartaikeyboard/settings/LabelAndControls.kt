package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import com.github.dm17ryk.smartaikeyboard.ui.WordFitText

/**
 * [label] with [controls] at its end (#1267). Where the widest word of [titles] has not quite the room beside them, the
 * letters get a little smaller, down to [LEAST_SHARE]; where that is not enough, the controls go under the label. By the
 * titles of the whole list, so that all its rows look alike.
 */
@SuppressLint("ViewConstructor")
internal class LabelAndControls(
    context: Context, private val label: WordFitText, private val controls: View, private val titles: List<String>,
) : ViewGroup(context) {
    private var under = false

    /** The label's full size: its own may be smaller once it was measured. */
    private val paint = TextPaint(label.paint)

    init {
        addView(label)
        addView(controls)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        controls.measure(free, free)
        val beside = (width - controls.measuredWidth).coerceAtLeast(0)
        val share = beside / WordFitText.widestWord(titles, paint).coerceAtLeast(1).toFloat()
        under = share < LEAST_SHARE
        label.setFullSizePx(if (under || share >= 1f) paint.textSize else paint.textSize * share)
        label.measure(MeasureSpec.makeMeasureSpec(if (under) width else beside, MeasureSpec.EXACTLY), free)
        val (lh, ch) = label.measuredHeight to controls.measuredHeight
        setMeasuredDimension(width, maxOf(if (under) lh + ch else maxOf(lh, ch), suggestedMinimumHeight))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val height = b - t
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val lh = label.measuredHeight
        val ch = controls.measuredHeight
        val labelTop = (if (under) height - lh - ch else height - lh) / 2
        val labelLeft = if (rtl) width - label.measuredWidth else 0
        label.layout(labelLeft, labelTop, labelLeft + label.measuredWidth, labelTop + lh)
        val controlsTop = if (under) labelTop + lh else (height - ch) / 2
        val controlsLeft = if (rtl) 0 else width - controls.measuredWidth
        controls.layout(controlsLeft, controlsTop, controlsLeft + controls.measuredWidth, controlsTop + ch)
    }

    private companion object {
        const val LEAST_SHARE = 0.8f
    }
}
