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

    /** The glints on the face whose box is [face]. */
    fun draw(canvas: Canvas, face: RectF) {
        val w = face.width()
        val h = face.height()
        if (w < 1f || h < 1f) return
        if (glint.arc ushr 24 != 0) {
            oval.set(face.left + w * glint.arcInset, face.top + h * glint.arcInset, face.right - w * glint.arcInset, face.bottom - h * glint.arcInset)
            arc.strokeWidth = glint.arcDp * density
            canvas.drawArc(oval, glint.arcFrom, glint.arcTo - glint.arcFrom, false, arc)
        }
        if (glint.dot ushr 24 != 0) {
            canvas.drawCircle(face.left + w * glint.dotX, face.top + h * glint.dotY, glint.dotDp * density / 2f, dot)
        }
    }
}
