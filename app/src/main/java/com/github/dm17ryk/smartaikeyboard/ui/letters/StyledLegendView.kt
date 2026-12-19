package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.view.View
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import kotlin.math.min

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
        if (letterStyle == LetterStyle.RINGS) { drawRingGlyph(canvas, p); drawCornerLetter(canvas); return }
        val x = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        canvas.withTranslation(x, baseline.toFloat()) {
            drawPath(p.fill, fillPaint)
            p.lines?.let { drawPath(it, linePaint) }
        }
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /**
     * A ring glyph (#483) is laid out by the key, not the text: a faint ring round the marks, centred a
     * little below the key's middle and as large as the key allows, so the corner letter above stays clear.
     */
    private fun drawRingGlyph(canvas: Canvas, p: LetterPaths) {
        val r = min(width * RING_ACROSS, height * RING_DOWN)
        if (r <= 0f) return
        val k = textSize / GlyphSkeletons.PX_PER_EM
        val scale = r / (RingGlyphs.RADIUS * k)
        val cx = width / 2f
        val cy = height * RING_Y
        ringPaint.color = ColorUtils.setAlphaComponent(currentTextColor, RING_ALPHA)
        ringPaint.strokeWidth = r * RING_WIDTH
        canvas.drawCircle(cx, cy, r * RING_OUT, ringPaint)
        canvas.withTranslation(cx, cy) {
            scale(scale, scale)
            translate(0f, -RingGlyphs.CENTRE_Y * k)
            drawPath(p.fill, fillPaint)
            p.lines?.let { drawPath(it, linePaint) }
        }
    }

    /**
     * The ring glyphs (#483) are a made-up script: the real letter stands small in the key's top corner at
     * the start of the line, in the legend's color a little faded and without its glow, so it is read first.
     */
    private fun drawCornerLetter(canvas: Canvas) {
        val shown = text?.toString().orEmpty()
        if (shown.isEmpty()) return
        cornerPaint.typeface = typeface
        cornerPaint.textSize = textSize * CORNER_SIZE
        // Paler than a light legend (darker than a dark one), so it reads as a note beside the glyph.
        val c = currentTextColor
        cornerPaint.color = ColorUtils.blendARGB(c, if (ColorUtils.calculateLuminance(c) > LIGHT) Color.WHITE else Color.BLACK, CORNER_BLEND)
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        cornerPaint.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val x = if (rtl) width * (1f - CORNER_X) else width * CORNER_X
        val y = height * CORNER_Y - cornerPaint.ascent()
        canvas.drawText(shown, x, y, cornerPaint)
    }

    private companion object {
        /**
         * The corner letter's size as a share of the legend's, and where it stands as shares of the key's cell:
         * far enough in that a tall letter (f, b) stays clear of a cut corner's frame (#598).
         */
        const val CORNER_SIZE = 0.42f
        const val CORNER_X = 0.16f
        const val CORNER_Y = 0.09f
        const val CORNER_BLEND = 0.5f
        const val LIGHT = 0.4
        /** The glyph's reach as shares of the key's width and height (the smaller wins), its middle's height, as on the mockup. */
        const val RING_ACROSS = 0.34f
        const val RING_DOWN = 0.235f
        const val RING_Y = 0.53f
        /** The faint ring: just outside the marks, a twentieth of the reach wide, at about a quarter of the legend's alpha. */
        const val RING_OUT = 1.03f
        const val RING_WIDTH = 0.05f
        const val RING_ALPHA = 70
    }
}
