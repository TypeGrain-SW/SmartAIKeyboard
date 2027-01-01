package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.TouchTable
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.google.android.material.color.MaterialColors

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

    /** What a key of the page "My typing" shows (#1179): how strongly it is filled (0 to 1), where its misses went, whether it is known at all. */
    class Mark(val strength: Float, val towards: TouchTable.Direction?, val pale: Boolean = false)

    private var marked: List<List<String>>? = null
    private var marks: List<List<Mark>> = emptyList()

    /** Shows [rows] with the [marks] on their keys, one for each; a screen reader reads [description]. */
    fun showMarks(rows: List<List<String>>, marks: List<List<Mark>>, description: String) {
        marked = rows
        this.marks = marks
        contentDescription = description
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

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, ink) }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val path = Path()

    private fun rows(): List<List<String>> = marked ?: page?.letterRows.orEmpty().map { row -> row.keys.map { it.label } }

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
                val mark = marks.getOrNull(r)?.getOrNull(i)
                if (mark != null && mark.strength > 0f) {
                    fill.alpha = (FILL_LEAST + (FILL_MOST - FILL_LEAST) * mark.strength).toInt()
                    canvas.drawRoundRect(x + gap, top + gap, x + key - gap, top + key * KEY_HEIGHT - gap, round, round, fill)
                }
                canvas.drawRoundRect(x + gap, top + gap, x + key - gap, top + key * KEY_HEIGHT - gap, round, round, edge)
                mark?.towards?.let { drawArrow(canvas, it, x + key / 2, top + key * KEY_HEIGHT / 2, key) }
                letter.alpha = if (mark?.pale == true) PALE else 255
                canvas.drawText(label, x + key / 2, top + key * KEY_HEIGHT / 2 - baseline, letter)
            }
        }
    }

    /** A small triangle at the key's edge, pointing the way its misses went. */
    private fun drawArrow(canvas: Canvas, to: TouchTable.Direction, x: Float, y: Float, key: Float) {
        val dx = when (to) { TouchTable.Direction.LEFT -> -1; TouchTable.Direction.RIGHT -> 1; else -> 0 }
        val dy = when (to) { TouchTable.Direction.UP -> -1; TouchTable.Direction.DOWN -> 1; else -> 0 }
        val size = key * ARROW
        val tipX = x + dx * (key / 2 - key * GAP * 1.6f)
        val tipY = y + dy * (key * KEY_HEIGHT / 2 - key * GAP * 1.6f)
        path.rewind()
        path.moveTo(tipX, tipY)
        path.lineTo(tipX - dx * size - dy * size, tipY - dy * size - dx * size)
        path.lineTo(tipX - dx * size + dy * size, tipY - dy * size + dx * size)
        path.close()
        canvas.drawPath(path, arrow)
    }

    private companion object {
        const val ARROW = 0.13f
        const val FILL_LEAST = 45
        const val FILL_MOST = 170
        const val PALE = 110
        const val MAX_WIDTH_DP = 360
        /** In key widths. */
        const val KEY_HEIGHT = 1.2f
        const val GAP = 0.06f
        const val CORNER = 0.16f
        const val LETTER = 0.52f
    }
}
