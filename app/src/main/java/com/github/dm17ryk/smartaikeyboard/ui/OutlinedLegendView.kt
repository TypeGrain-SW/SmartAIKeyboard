package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.TextView

/**
 * A key's label with a crisp outline round its letters (#598): a typewriter skin fits its letters large, their
 * edges onto the metal rim, and the outline keeps them readable there. The outline is drawn first, as a stroke
 * of the text, and the letters over it, so it shows only outside them.
 *
 * Drawing does not invalidate the view: the text's color is swapped for the outline's and back inside [onDraw].
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
class OutlinedLegendView(context: Context) : TextView(context) {
    private var outlineColor = 0
    private var outlineWidth = 0f
    private var outlining = false

    /** Whether the letters are drawn with an outline. */
    val outlined: Boolean get() = outlineWidth > 0f && Color.alpha(outlineColor) != 0

    /** Outlines the letters in [color], [width] px out from their edges; a width of 0 draws none. */
    fun outline(color: Int, width: Float) {
        if (color == outlineColor && 2f * width == outlineWidth) return
        outlineColor = color
        outlineWidth = 2f * width
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!outlined) return super.onDraw(canvas)
        val letters = textColors
        val paint = paint
        outlining = true
        try {
            setTextColor(outlineColor)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = outlineWidth
            paint.strokeJoin = Paint.Join.ROUND
            super.onDraw(canvas)
            // The outline has cast the glow (#623), if any: the letters' own would be painted over the outline.
            paint.style = Paint.Style.FILL
            setTextColor(letters)
            paint.clearShadowLayer()
            super.onDraw(canvas)
        } finally {
            paint.style = Paint.Style.FILL
            setTextColor(letters)
            paint.setShadowLayer(shadowRadius, shadowDx, shadowDy, shadowColor)
            outlining = false
        }
    }

    /** The color swaps in [onDraw] would ask for another draw: they are part of this one. */
    override fun invalidate() {
        if (!outlining) super.invalidate()
    }
}
