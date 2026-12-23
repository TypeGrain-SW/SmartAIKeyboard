package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * Draws a skin's [CapEffect.Glint] on a key's face (#494): the arc of light and the dot, laid on the face's
 * box as it is now (a press moves them with the face). Used by the plain keycap and by round keys; it
 * allocates nothing while drawing.
 */
internal class GlintPainter(private val glint: CapEffect.Glint, private val density: Float) {
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = glint.arc
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = glint.dot }
    private val oval = RectF()

    /**
     * The glints on the face whose box is [face]. The dot is left out where it would come within [DOT_CLEAR_DP] of
     * [label], the key's letters' box from the face's middle as the key reports it: a tail on a white dot (a large
     * key's Щ) is not read (#669), as a dial leaves out its 6 o'clock mark under one. Only a large key passes a
     * [label]: on the others the dot stays where it is.
     */
    fun draw(canvas: Canvas, face: RectF, label: RectF? = null) {
        val w = face.width()
        val h = face.height()
        if (w < 1f || h < 1f) return
        if (glint.arc ushr 24 != 0) {
            oval.set(face.left + w * glint.arcInset, face.top + h * glint.arcInset, face.right - w * glint.arcInset, face.bottom - h * glint.arcInset)
            arc.strokeWidth = glint.arcDp * density
            canvas.drawArc(oval, glint.arcFrom, glint.arcTo - glint.arcFrom, false, arc)
        }
        if (glint.dot ushr 24 != 0) {
            val x = face.left + w * glint.dotX
            val y = face.top + h * glint.dotY
            val r = glint.dotDp * density / 2f
            if (!reaches(label, x - face.centerX(), y - face.centerY(), r + DOT_CLEAR_DP * density)) canvas.drawCircle(x, y, r, dot)
        }
    }

    /** Whether [label] (null or empty: none) comes within [reach] of the point [x], [y], all from the face's middle. */
    private fun reaches(label: RectF?, x: Float, y: Float, reach: Float): Boolean {
        if (label == null || label.isEmpty) return false
        val dx = maxOf(label.left - x, 0f, x - label.right)
        val dy = maxOf(label.top - y, 0f, y - label.bottom)
        return dx * dx + dy * dy < reach * reach
    }

    private companion object {
        /** The face kept between a dot and the letters, dp: as a dial keeps between its marks and a tail. */
        const val DOT_CLEAR_DP = 1.5f
    }
}
