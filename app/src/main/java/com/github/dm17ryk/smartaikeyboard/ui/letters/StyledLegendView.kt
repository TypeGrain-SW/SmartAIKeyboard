package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import com.github.dm17ryk.smartaikeyboard.ui.KeyFit
import com.github.dm17ryk.smartaikeyboard.ui.RoundFace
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
class StyledLegendView(context: Context, internal val letterStyle: LetterStyle) : TextView(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.ROUND
    }

    /** What [paths] were looked up for; the text object itself, so an unchanged label is not compared. */
    private var pathsFor: CharSequence? = null
    private var pathsSize = 0f
    private var pathsScaleX = 1f
    private var paths: LetterPaths? = null

    /**
     * Drawn as plain text, in the legend font (#598): a round key too small for a ring glyph (#483) and its
     * letter ([ringFits]) shows the letter itself. It is fitted as text too ([pathsAt]).
     */
    var plainText = false
        set(value) {
            if (field == value) return
            field = value
            pathsFor = null
            invalidate()
        }

    /**
     * The letter as drawn: its paths when the style draws it, else null (drawn as text). As narrow as the text's
     * scale ([getTextScaleX]) makes it (#768), as the font's letters would be; a ring glyph keeps its shape.
     */
    internal fun shownPaths(): LetterPaths? {
        if (plainText) return null
        val shown = text
        val size = textSize
        val scaleX = shownScaleX()
        if (shown !== pathsFor || size != pathsSize || scaleX != pathsScaleX) {
            pathsFor = shown
            pathsSize = size
            pathsScaleX = scaleX
            paths = LetterPaths.of(context, shown?.toString().orEmpty(), letterStyle, size, scaleX)
        }
        return paths
    }

    /** The text's scale across the letter is drawn at (#768): a ring glyph is laid out by its key, never narrower. */
    private fun shownScaleX(): Float = if (letterStyle == LetterStyle.RINGS) 1f else textScaleX

    /**
     * How [label] would be drawn at [textPx], [scaleX] times as wide (#768): its paths, or null when it is drawn as
     * text. The key's fitting measures these, not the font, as the styled letter keeps its own proportions whatever
     * the legend font is (a wide W stays wide under a condensed font).
     */
    fun pathsAt(label: String, textPx: Float, scaleX: Float = 1f): LetterPaths? =
        if (plainText) null else LetterPaths.of(context, label, letterStyle, textPx, if (letterStyle == LetterStyle.RINGS) 1f else scaleX)

    /**
     * Where [label]'s ink would be at [textPx], [scaleX] times as wide ([pathsAt]'s bounds), worked out from its paths
     * at its full width (#768): a large page measures its letters at several widths, and only one is ever drawn.
     */
    fun inkAt(label: String, textPx: Float, scaleX: Float = 1f): RectF? =
        pathsAt(label, textPx)?.let { if (letterStyle == LetterStyle.RINGS || scaleX == 1f) it.bounds else it.boundsAt(scaleX) }

    /**
     * A rimmed key's round face (#598), its centre [RoundFace.centerDx], [RoundFace.centerDy] px from this
     * view's: a ring glyph (#483) and its letter are laid out on it, not on the key's cell, whose corners are
     * on the metal rim. Null on the other shapes.
     */
    var roundFace: RoundFace? = null
        set(value) {
            if (field == value) return
            field = value
            ringOnRoundFace = value?.let { RingOnFace(it) }
            invalidate()
        }

    /** The ring glyph's layout on [roundFace], worked out once when the face is set, not on every frame; null without a face. */
    private var ringOnRoundFace: RingOnFace? = null

    /**
     * On a rimmed key's [face] (#598), the largest share of [textPx] at which [label]'s ring glyph letter fits:
     * on the face, [gap] px in from its edge, and above the ring. The ring is as large as the face makes it,
     * whatever the text size: only the letter follows it. Null when [label] is not drawn as a ring glyph.
     */
    fun ringLetterShare(face: RoundFace, label: String, textPx: Float, gap: Float): Float? =
        if (plainText) null else ringShare(face, label, textPx, gap)

    /**
     * Whether a ring glyph and its letter have room on [face] (#598): each of [labels] the style draws as a ring
     * glyph keeps its letter, at the share of [textPx] it fits at ([ringLetterShare]), at least [MIN_RING_LETTER_DP]
     * tall. A narrow key may leave the letter no room at all above the ring; it shows the plain letter instead
     * ([plainText]), so that one key never takes every label of the page down with it. True for the other styles.
     */
    fun ringFits(face: RoundFace, labels: List<String>, textPx: Float, gap: Float): Boolean {
        val least = MIN_RING_LETTER_DP * resources.displayMetrics.density
        return labels.all { label -> ringShare(face, label, textPx, gap)?.let { it * textPx * CORNER_SIZE >= least } ?: true }
    }

    /** Whether a ring glyph is drawn on a round key's [roundFace] (#598), where the face places it, not the text's baseline. */
    val ringOnFace: Boolean get() = roundFace != null && letterStyle == LetterStyle.RINGS && shownPaths() != null

    private fun ringShare(face: RoundFace, label: String, textPx: Float, gap: Float): Float? {
        if (letterStyle != LetterStyle.RINGS || LetterPaths.of(context, label, letterStyle, textPx) == null) return null
        val ring = RingOnFace(face)
        val p = Paint(cornerPaint).apply { typeface = this@StyledLegendView.typeface; textSize = textPx * CORNER_SIZE }
        val r = Rect().also { p.getTextBounds(label, 0, label.length, it) }
        // Centred across, its top (the font's ascent) at the ring letter's place.
        val half = p.measureText(label) / 2f
        val baseline = -p.ascent()
        val ink = KeyFit.Ink(r.left - half, baseline + r.top, r.right - half, baseline + r.bottom)
        val onFace = KeyFit.faceShare(face, listOf(ink), dx = 0f, dy = ring.letterTop, gap = gap)
        val aboveRing = if (ink.bottom > 0f) (ring.top - gap - ring.letterTop) / ink.bottom else Float.MAX_VALUE
        return minOf(onFace, aboveRing).coerceAtLeast(0f)
    }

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
        // A label resized while its key is laid out (#598) has no text layout until the next pass, and no baseline
        // without one: the letter would be drawn above the key. A plain text makes its layout when it draws.
        if (layout == null) onPreDraw()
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
     * On a rimmed key's [roundFace] (#598), by the face: see [RingOnFace].
     */
    private fun drawRingGlyph(canvas: Canvas, p: LetterPaths) {
        val face = roundFace
        val onFace = ringOnRoundFace
        val r = onFace?.radius ?: min(width * RING_ACROSS, height * RING_DOWN)
        if (r <= 0f) return
        val k = textSize / GlyphSkeletons.PX_PER_EM
        val scale = r / (RingGlyphs.RADIUS * k)
        val cx = width / 2f + (face?.centerDx ?: 0f)
        val cy = if (face != null && onFace != null) height / 2f + face.centerDy + onFace.centreY else height * RING_Y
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
     * A rimmed key's round face (#598) has no free corner: there it stands at the top of the face, in the
     * middle, above the ring, as a round key's hint does.
     */
    private fun drawCornerLetter(canvas: Canvas) {
        val shown = text?.toString().orEmpty()
        if (shown.isEmpty()) return
        cornerPaint.typeface = typeface
        cornerPaint.textSize = textSize * CORNER_SIZE
        // Paler than a light legend (darker than a dark one), so it reads as a note beside the glyph.
        val c = currentTextColor
        cornerPaint.color = ColorUtils.blendARGB(c, if (ColorUtils.calculateLuminance(c) > LIGHT) Color.WHITE else Color.BLACK, CORNER_BLEND)
        val face = roundFace
        val onFace = ringOnRoundFace
        if (face != null && onFace != null) {
            cornerPaint.textAlign = Paint.Align.CENTER
            val y = height / 2f + face.centerDy + onFace.letterTop - cornerPaint.ascent()
            canvas.drawText(shown, width / 2f + face.centerDx, y, cornerPaint)
            return
        }
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        cornerPaint.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val x = if (rtl) width * (1f - CORNER_X) else width * CORNER_X
        val y = height * CORNER_Y - cornerPaint.ascent()
        canvas.drawText(shown, x, y, cornerPaint)
    }

    /**
     * A ring glyph (#483) on a rimmed key's round [face] (#598), px from the face's centre, y down: its marks
     * reach [radius] round a point [centreY] below the centre, its faint ring a little further ([top] is the
     * ring's top edge), and its letter's top (the font's ascent) is at [letterTop]. Ring and letter stay on
     * the face, the letter between the ring and the face's top.
     */
    internal class RingOnFace(face: RoundFace) {
        private val reach = min(face.halfW, face.halfH)
        val radius = reach * FACE_RING
        val centreY = reach * FACE_RING_Y
        val top = centreY - radius * (RING_OUT + RING_WIDTH / 2f)
        val letterTop = -reach * FACE_LETTER_TOP
    }

    internal companion object {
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
        /**
         * On a round face (#598), as shares of the face's radius: the marks' reach, how far below the centre
         * they are centred, and how far above it the letter's top is. The ring's bottom and the letter's top
         * stay about a fifth of the radius in from the face's edge.
         */
        const val FACE_RING = 0.5f
        const val FACE_RING_Y = 0.25f
        const val FACE_LETTER_TOP = 0.82f
        /**
         * The smallest a ring glyph's letter is drawn on a round face, in dp of text size (about 8 dp on a phone's
         * keys, as on the large keys layout's); a key with less room shows the plain letter.
         */
        const val MIN_RING_LETTER_DP = 6f
    }
}
