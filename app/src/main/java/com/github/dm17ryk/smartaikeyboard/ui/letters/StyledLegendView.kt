package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.view.View
import android.widget.TextView
import androidx.core.graphics.withTranslation
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle

/**
 * A key's letter drawn in a [LetterStyle] (#487). It is still a TextView with the letter as its text
 * (for fitting, capitals, TalkBack and the lights), but draws the styled letter instead, in its text
 * color and glow, centred across and on the text's baseline, at the text's size. A letter the style
 * cannot draw (no centre line, more than one letter) is drawn as text.
 *
 * Nothing is made while drawing: the letter's paths are looked up only when its text or size changes.
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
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

    /**
     * How [label] would be drawn at [textPx]: its paths, or null when it is drawn as text. The key's
     * fitting measures these, not the font, as the styled letter keeps its own proportions whatever the
     * legend font is (a wide W stays wide under a condensed font).
     */
    fun pathsAt(label: String, textPx: Float): LetterPaths? = LetterPaths.of(context, label, letterStyle, textPx)

    /**
     * The glow is a shadow on a path, which a hardware canvas draws only from Android 9 (API 28). Below
     * it, a glowing styled letter draws in its own software layer, so it keeps its glow there too; on
     * API 28 and later, and without a glow, nothing changes.
     */
    override fun setShadowLayer(radius: Float, dx: Float, dy: Float, color: Int) {
        super.setShadowLayer(radius, dx, dy, color)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return
        val layer = if (radius > 0f && color != 0) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_NONE
        if (layerType != layer) setLayerType(layer, null)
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
        canvas.withTranslation(x, baseline.toFloat()) {
            drawPath(p.fill, fillPaint)
            p.lines?.let { drawPath(it, linePaint) }
        }
    }
}
