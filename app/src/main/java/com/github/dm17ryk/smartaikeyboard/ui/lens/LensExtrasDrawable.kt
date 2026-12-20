package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/** The long-press popup's colors and option size (#401), as the keyboard's theme sets them. */
data class LensExtrasLook(val background: Int, val text: Int, val selected: Int, val textPx: Float)

/**
 * A held key's extra characters in lens mode (#401): the long-press popup's grid ([grid]) with its
 * [options], drawn in the keys' container's overlay rather than in a popup window, so the lens over it can
 * enlarge it too. The option in focus ([focused]) takes the popup's selection color.
 */
class LensExtrasDrawable(
    private val grid: LensExtrasGrid,
    private val options: List<String>,
    private val look: LensExtrasLook,
    private val density: Float,
) : Drawable() {
    var focused: Int = -1

    private val rect = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    override fun draw(canvas: Canvas) {
        val b = grid.box
        rect.set(b.left, b.top, b.right, b.bottom)
        fill.color = look.background
        canvas.drawRoundRect(rect, BOX_RADIUS_DP * density, BOX_RADIUS_DP * density, fill)
        text.color = look.text
        grid.cells.forEachIndexed { i, cell ->
            if (i == focused) {
                rect.set(cell.left, cell.top, cell.right, cell.bottom)
                fill.color = look.selected
                canvas.drawRoundRect(rect, CELL_RADIUS_DP * density, CELL_RADIUS_DP * density, fill)
            }
            val option = options.getOrNull(i) ?: return@forEachIndexed
            // As the popup's options: full size, shrunk only when the option is wider or taller than its cell.
            text.textSize = look.textPx
            val inset = 2f * INSET_DP * density
            val wide = text.measureText(option)
            val lineH = text.fontMetrics.let { it.descent - it.ascent }
            val share = minOf(1f, (cell.width - inset) / maxOf(wide, 1f), (cell.height - inset) / maxOf(lineH, 1f))
            text.textSize = look.textPx * share
            val m = text.fontMetrics
            canvas.drawText(option, cell.centre.x, cell.centre.y - (m.ascent + m.descent) / 2f, text)
        }
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        /** The popup's rounding: the grid and the selected option. */
        const val BOX_RADIUS_DP = 14f
        const val CELL_RADIUS_DP = 10f
        /** An option shrunk to fit keeps this much room at each side of its cell, as in the popup. */
        const val INSET_DP = 2f
    }
}
