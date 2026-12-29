package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec

/**
 * The letter keys of a layout, drawn small (#476): where each letter is, not how the keys look. Always
 * from left to right, as the keyboard is, on a right-to-left screen too. A screen reader reads the rows.
 */
internal class LayoutPreview(context: Context) : View(context) {
    var page: KeyboardSpec? = null
        set(value) {
            field = value
            contentDescription = context.getString(R.string.language_preview_desc, rows().joinToString(", ") { it.joinToString(" ") })
            requestLayout()
            invalidate()
        }

    private val ink = TextView(context).currentTextColor
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
        color = ink
        alpha = 90
    }
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = ink
    }

    private fun rows(): List<List<String>> = page?.letterRows.orEmpty().map { row -> row.keys.map { it.label } }

    private fun keyWidth(): Float = (minOf(width, context.dp(MAX_WIDTH_DP))).toFloat() / (rows().maxOfOrNull { it.size } ?: 1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val key = minOf(width, context.dp(MAX_WIDTH_DP)).toFloat() / (rows().maxOfOrNull { it.size } ?: 1)
        setMeasuredDimension(width, (key * KEY_HEIGHT * rows().size).toInt() + 1)
    }

    override fun onDraw(canvas: Canvas) {
        val key = keyWidth()
        val gap = key * GAP
        val round = key * CORNER
        letter.textSize = key * LETTER
        val baseline = (letter.ascent() + letter.descent()) / 2
        rows().forEachIndexed { r, row ->
            val left = (width - row.size * key) / 2
            val top = r * key * KEY_HEIGHT
            row.forEachIndexed { i, label ->
                val x = left + i * key
                canvas.drawRoundRect(x + gap, top + gap, x + key - gap, top + key * KEY_HEIGHT - gap, round, round, edge)
                canvas.drawText(label, x + key / 2, top + key * KEY_HEIGHT / 2 - baseline, letter)
            }
        }
    }

    private companion object {
        const val MAX_WIDTH_DP = 360
        /** In key widths. */
        const val KEY_HEIGHT = 1.2f
        const val GAP = 0.06f
        const val CORNER = 0.16f
        const val LETTER = 0.52f
    }
}
