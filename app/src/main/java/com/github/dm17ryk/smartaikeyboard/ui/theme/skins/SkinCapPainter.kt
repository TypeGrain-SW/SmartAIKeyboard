package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.min

/** [shape] as an Android path, into [into] (reset first). */
internal fun OutlineShape.toPath(into: Path) {
    into.reset()
    when (this) {
        is OutlineShape.RoundBox -> into.addRoundRect(left, top, right, bottom, rx, ry, Path.Direction.CW)
        is OutlineShape.Polygon -> {
            val p = points
            val n = p.size / 2
            if (n < 3) return
            if (!smooth) {
                into.moveTo(p[0], p[1])
                for (i in 1 until n) into.lineTo(p[2 * i], p[2 * i + 1])
            } else {
                // A curve through the edges' midpoints with the points as control points: it stays inside the polygon.
                into.moveTo((p[2 * n - 2] + p[0]) / 2f, (p[2 * n - 1] + p[1]) / 2f)
                for (i in 0 until n) {
                    val j = (i + 1) % n
                    into.quadTo(p[2 * i], p[2 * i + 1], (p[2 * i] + p[2 * j]) / 2f, (p[2 * i + 1] + p[2 * j + 1]) / 2f)
                }
            }
            into.close()
        }
    }
}

/**
 * The outline of a skin's keycap (#494) for each part of the cap ([SHADOW], [SIDE], [FACE]): built once for
 * the key's size, then moved and stretched onto the rectangle the part is drawn in (a press moves the face
 * and shortens the side), so drawing allocates nothing.
 */
internal class CapOutline(private val outline: KeyOutline, private val seed: Int) {
    private val base = Array(SLOTS) { Path() }
    private val baseW = FloatArray(SLOTS) { -1f }
    private val baseH = FloatArray(SLOTS)
    private val now = Array(SLOTS) { Path() }
    private val last = Array(SLOTS) { RectF() }
    private val lastValid = BooleanArray(SLOTS)
    private val matrix = Matrix()

    /** How many outlines were built (a test counts them: never per frame). */
    var builds = 0
        private set

    /** A new size or corner: built again on the next draw. */
    fun reset() {
        baseW.fill(-1f)
        lastValid.fill(false)
    }

    /** The outline of part [slot] laid on [r]; [cornerRatio] rounds a [KeyOutline.ROUNDED] one as the keycap does. */
    fun at(slot: Int, r: RectF, cornerRatio: Float): Path {
        if (baseW[slot] < 0f) {
            OutlineGeometry.shape(outline, 0f, 0f, r.width(), r.height(), cornerRatio, seed).toPath(base[slot])
            baseW[slot] = r.width().coerceAtLeast(1f)
            baseH[slot] = r.height().coerceAtLeast(1f)
            lastValid[slot] = false
            builds++
        }
        if (lastValid[slot] && last[slot] == r) return now[slot]
        matrix.setScale(r.width() / baseW[slot], r.height() / baseH[slot])
        matrix.postTranslate(r.left, r.top)
        base[slot].transform(matrix, now[slot])
        last[slot].set(r)
        lastValid[slot] = true
        return now[slot]
    }

    companion object {
        const val SHADOW = 0
        const val SIDE = 1
        const val FACE = 2
        private const val SLOTS = 3
    }
}

/**
 * Draws a skin's cap effects (#494, [CapEffect]) over a keycap's face path: a neon glow outline, a clear cap's
 * gloss and the light under it, a metal or pearl rim. Its shaders are made once per face size and placed by a
 * matrix, so drawing allocates nothing.
 */
internal class SkinCapPainter(look: CapLook, private val density: Float) {
    val outline = CapOutline(look.outline, look.seed)
    private val glow = look.cap<CapEffect.GlowOutline>()
    private val clear = look.cap<CapEffect.Translucent>()
    private val rim = look.cap<CapEffect.Rim>()

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val underPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val local = Matrix()
    private var shaderW = -1f
    private var shaderH = -1f

    /** How much of the face and side is drawn (a clear cap shows the deck through it). */
    val alpha: Float get() = clear?.alpha?.coerceIn(0.15f, 1f) ?: 1f

    /** Whether it draws its own edge, so the keycap's light lip would be in the way. */
    val ownEdge: Boolean get() = glow != null || rim != null

    /** [color] at this cap's [alpha]. */
    fun faded(color: Int): Int = if (clear == null) color else ColorUtils.setAlphaComponent(color, ((color ushr 24) * alpha).toInt())

    /** Under the face: the glow spreading out round the outline. */
    fun drawUnder(canvas: Canvas, face: Path) {
        val g = glow ?: return
        for (i in GLOW_STEPS downTo 1) {
            stroke.strokeWidth = (g.widthDp + g.glowDp * 2f * i / GLOW_STEPS) * density
            stroke.color = ColorUtils.setAlphaComponent(g.color, ((g.color ushr 24) * GLOW_ALPHA * (GLOW_STEPS + 1 - i) / GLOW_STEPS).toInt())
            canvas.drawPath(face, stroke)
        }
    }

    /** Over the face, after its shading: the clear cap's gloss and under-light, the glowing line, the rim. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        shaders(box)
        local.setTranslate(box.left, box.top)
        clear?.let { c ->
            if (c.gloss) { glossPaint.shader?.setLocalMatrix(local); canvas.drawPath(face, glossPaint) }
            if (c.underLight ushr 24 != 0) { underPaint.shader?.setLocalMatrix(local); canvas.drawPath(face, underPaint) }
        }
        glow?.let { g ->
            stroke.strokeWidth = g.widthDp * density
            stroke.color = g.color
            canvas.drawPath(face, stroke)
        }
        rim?.let { r ->
            rimPaint.shader?.setLocalMatrix(local)
            rimPaint.strokeWidth = r.widthDp * density
            canvas.drawPath(face, rimPaint)
        }
    }

    private fun shaders(box: RectF) {
        val w = box.width()
        val h = box.height()
        if (abs(w - shaderW) < 0.5f && abs(h - shaderH) < 0.5f) return
        shaderW = w
        shaderH = h
        clear?.let { c ->
            glossPaint.shader = LinearGradient(0f, 0f, 0f, h * GLOSS_SHARE, GLOSS, 0x00FFFFFF, Shader.TileMode.CLAMP)
            val u = c.underLight
            underPaint.shader = LinearGradient(0f, h, 0f, h * (1f - UNDER_SHARE), u, u and 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        rim?.let { r ->
            rimPaint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(r.light, r.mid, r.dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
    }

    private companion object {
        const val GLOW_STEPS = 3
        const val GLOW_ALPHA = 0.16f
        const val GLOSS = 0x5CFFFFFF
        const val GLOSS_SHARE = 0.5f
        const val UNDER_SHARE = 0.6f
    }
}

/**
 * A skin's decorations on a key's face (#494, [KeyDecor]): built into paths once per face size and corner,
 * then drawn moved onto the face and kept inside its outline.
 */
internal class DecorPainter(
    private val decor: List<KeyDecor>,
    private val outline: KeyOutline,
    private val seed: Int,
    private val density: Float,
) {
    private class Layer(val paint: Paint) { val path = Path() }

    /** Per decoration: its ground (stripes only) or fill, then its ink or strokes. */
    private val layers: List<Pair<Layer, Layer>> = decor.map { d ->
        when (d) {
            is KeyDecor.Stripes -> Layer(fill(d.ground)) to Layer(fill(d.ink))
            is KeyDecor.Marks -> Layer(fill(d.ink)) to Layer(Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = d.ink; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            })
        }
    }
    private val clip = Path()
    private var builtW = -1f
    private var builtH = -1f
    private var builtR = -1f

    /** How many times the decorations were built (a test counts them: never per frame). */
    var builds = 0
        private set

    fun reset() { builtW = -1f }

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
                is KeyDecor.Marks -> DecorMarks.add(d, w, h, density, SeededRandom(seed * 31 + i * 7 + 11), a.path, b.path).also {
                    b.paint.strokeWidth = it
                }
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
