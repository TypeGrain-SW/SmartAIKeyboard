package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.min

/**
 * A skin's decorations on a key's face (#494, [KeyDecor]) for the key [look] describes: built into paths
 * once per face size and corner, then drawn moved onto the face and kept inside its [outline].
 */
internal class DecorPainter(look: CapLook, private val outline: KeyOutline, private val density: Float) {
    private val decor: List<KeyDecor> = look.decor
    private val seed = look.seed
    private val spot = look.spot
    private val caption: KeyDecor.Caption? = decor.firstOrNull { it is KeyDecor.Caption } as KeyDecor.Caption?
    private val captionText: String? = look.caption?.takeIf { it.isNotEmpty() && caption != null }

    private class Layer(val paint: Paint) { val path = Path() }

    /** Per decoration: its ground (stripes only) or fill, then its ink or strokes. */
    private val layers: List<Pair<Layer, Layer>> = decor.map { d ->
        when (d) {
            is KeyDecor.Stripes -> Layer(fill(d.ground)) to Layer(fill(d.ink))
            is KeyDecor.Marks -> Layer(fill(d.ink)) to Layer(Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = d.ink; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            })
            // A caption is text, drawn on its own (see draw).
            is KeyDecor.Caption -> Layer(fill(0)) to Layer(fill(0))
            // Its glow (a shader made in build, so an opaque paint) under the bar.
            is KeyDecor.LightBar -> Layer(fill(0xFF000000.toInt())) to Layer(fill(d.ink))
        }
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        caption?.let { color = it.ink }
    }
    private val clip = Path()
    private var builtW = -1f
    private var builtH = -1f
    private var builtR = -1f

    /** How many times the decorations were built (a test counts them: never per frame). */
    var builds = 0
        private set

    /** How far the key's legend moves up for its caption, as a share of the face's height; 0 without one. */
    val lift: Float get() = if (captionText != null) caption?.lift ?: 0f else 0f

    fun reset() { builtW = -1f }

    /**
     * Where the light under a label begins on a face [h] px tall, px from its top (#598): a [KeyDecor.LightBar]'s
     * bar less half its glow, where the glow is still faint. Null without a bar. The space bar's name keeps above it.
     */
    fun barTop(h: Float): Float? = decor.filterIsInstance<KeyDecor.LightBar>()
        .minOfOrNull { h * it.y - (it.heightDp / 2f + it.glowDp / 2f) * density }

    /**
     * Half the width of the label in the face's middle, in px (the space bar's language name, #598); 0 when not
     * known. Marks round it ([MarkPlace.FLANK_PAIRS], [MarkPlace.FLANK_PAIRS_OUT]) keep clear of its ends.
     */
    var labelHalf = 0f
        set(value) {
            if (abs(value - field) < 0.5f) return
            field = value
            reset()
        }

    /** Draws the decorations on [face], whose rounded corners are [radius] px. */
    fun draw(canvas: Canvas, face: RectF, radius: Float) {
        val w = face.width()
        val h = face.height()
        if (w < 1f || h < 1f) return
        if (abs(w - builtW) >= 0.5f || abs(h - builtH) >= 0.5f || abs(radius - builtR) >= 0.5f) build(w, h, radius)
        canvas.save()
        canvas.translate(face.left, face.top)
        canvas.clipPath(clip)
        for ((a, b) in layers) {
            if (!a.path.isEmpty) canvas.drawPath(a.path, a.paint)
            if (!b.path.isEmpty) canvas.drawPath(b.path, b.paint)
        }
        val c = caption
        if (c != null && captionText != null) canvas.drawText(captionText, w / 2f, h * (1f - c.baseline), text)
        canvas.restore()
    }

    private fun build(w: Float, h: Float, radius: Float) {
        builtW = w; builtH = h; builtR = radius
        builds++
        OutlineGeometry.shape(outline, 0f, 0f, w, h, radius / min(w, h), seed).toPath(clip)
        decor.forEachIndexed { i, d ->
            val (a, b) = layers[i]
            a.path.reset(); b.path.reset()
            when (d) {
                is KeyDecor.Stripes -> stripes(d, w, h, a.path, b.path)
                is KeyDecor.Marks -> DecorMarks.add(d, w, h, density, SeededRandom(seed * 31 + i * 7 + 11), spot, a.path, b.path, labelHalf).also {
                    b.paint.strokeWidth = it
                }
                is KeyDecor.Caption -> text.textSize = h * d.size
                is KeyDecor.LightBar -> LightBars.build(d, w, h, density, a.path, a.paint, b.path)
            }
        }
    }

    private fun stripes(d: KeyDecor.Stripes, w: Float, h: Float, ground: Path, ink: Path) {
        val areas = when (d.area) {
            DecorArea.LEFT -> listOf(RectF(0f, 0f, w * d.share, h))
            DecorArea.ENDS -> listOf(RectF(0f, 0f, w * d.share, h), RectF(w - w * d.share, 0f, w, h))
            DecorArea.BOTTOM_BAND -> listOf(RectF(0f, h - h * d.share, w, h))
        }
        val band = d.widthDp * density
        val period = band + d.gapDp * density
        val area = Path()
        val lines = Path()
        for (r in areas) {
            if (d.ground ushr 24 != 0) ground.addRect(r, Path.Direction.CW)
            lines.reset()
            val rise = r.height()
            var x = r.left - rise - band
            while (x < r.right) {
                lines.moveTo(x, r.bottom); lines.lineTo(x + rise, r.top); lines.lineTo(x + rise + band, r.top); lines.lineTo(x + band, r.bottom)
                lines.close()
                x += period
            }
            area.reset(); area.addRect(r, Path.Direction.CW)
            lines.op(area, Path.Op.INTERSECT)
            ink.addPath(lines)
        }
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
}
