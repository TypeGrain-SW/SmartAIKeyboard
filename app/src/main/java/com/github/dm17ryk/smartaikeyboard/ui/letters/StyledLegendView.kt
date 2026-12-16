package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle

/**
 * A key's letter drawn in a [LetterStyle] (#487). It is still a TextView with the letter as its text
 * (for fitting, capitals, TalkBack and the lights), but draws the styled letter instead, in its text
 * color and glow, centred across and on the text's baseline, at the text's size. A letter the style
 * cannot draw (no centre line, more than one letter) is drawn as text.
 *
 * Nothing is made while drawing: the letter's paths are looked up only when its text or size changes.
 */
@SuppressLint("AppCompatCustomView")
class StyledLegendView(context: Context, private val letterStyle: LetterStyle) : TextView(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.ROUND
    }

    /** What [paths] were looked up for; the text object itself, so an unchanged label is not compared. */
    private var pathsFor: CharSequence? = null
    private var pathsSize = 0f
    private var paths: LetterPaths? = null

    /** The letter as drawn: its paths when the style draws it, else null (drawn as text). */
    internal fun shownPaths(): LetterPaths? {
        val shown = text
        val size = textSize
        if (shown !== pathsFor || size != pathsSize) {
            pathsFor = shown
            pathsSize = size
            paths = LetterPaths.of(context, shown?.toString().orEmpty(), letterStyle, size)
        }
        return paths
    }

    override fun onDraw(canvas: Canvas) {
        val p = shownPaths() ?: return super.onDraw(canvas)
        val color = currentTextColor
        fillPaint.color = color
        linePaint.color = color
        linePaint.strokeWidth = p.lineWidth
        // The glow the keyboard gives the legends (setShadowLayer on the text) on the styled letter too.
        val glow = shadowColor
        if (glow != 0 && shadowRadius > 0f) {
            fillPaint.setShadowLayer(shadowRadius, shadowDx, shadowDy, glow)
            linePaint.setShadowLayer(shadowRadius, shadowDx, shadowDy, glow)
        } else {
            fillPaint.clearShadowLayer()
            linePaint.clearShadowLayer()
        }
        val x = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        val y = baseline.toFloat()
        canvas.save()
        canvas.translate(x, y)
        canvas.drawPath(p.fill, fillPaint)
        p.lines?.let { canvas.drawPath(it, linePaint) }
        canvas.restore()
    }
}
