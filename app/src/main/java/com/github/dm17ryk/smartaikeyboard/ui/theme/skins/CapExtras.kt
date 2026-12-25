package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Sparks scattered along the key's outline (#478): small dots of [color] every [spacingDp], each [sizeDp]
 * across give or take, moved up to [jitterDp] off the line, the same for the key every time: a laser's
 * broken beam.
 */
data class SparkEdge(
    val color: Int,
    val spacingDp: Float = 1.9f,
    val sizeDp: Float = 0.35f,
    val jitterDp: Float = 0.55f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A cut crystal's face (#483): triangles from a point near the middle (each key's own) to every edge of the
 * outline, each [base] made lighter or darker by up to [span] (0..255) as it faces the light from the top
 * left, with [line] (ARGB, 0 for none) from the middle to every corner, [lineDp] wide.
 */
data class Facets(
    val base: Int,
    val span: Int = 48,
    val line: Int = 0,
    val lineDp: Float = 0.45f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/** Thin lines of [color] across the face, [stepDp] apart and [widthDp] thick: a screen's scanlines (#478). */
data class FaceScanlines(
    val color: Int,
    val stepDp: Float = 1.15f,
    val widthDp: Float = 0.4f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A pressed key lights up (#478): its face fills with [ground] under diagonal hatching of [ink], [spacingDp]
 * apart and [widthDp] wide, as much as the key is pressed.
 */
data class PressHatch(
    val ground: Int,
    val ink: Int,
    val spacingDp: Float = 4.5f,
    val widthDp: Float = 0.95f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws the cap effects of #478 and #483 ([SparkEdge], [Facets], [FaceScanlines], [PressHatch]) for
 * [SkinCapPainter]. Their paths are made once per face size, so drawing allocates nothing.
 */
internal class CapExtras(look: CapLook, private val density: Float, legendInk: RectF? = null, tableInk: RectF? = legendInk) {
    private val sparks = look.cap<SparkEdge>()
    private val facets = look.cap<Facets>()
    private val scan = look.cap<FaceScanlines>()
    private val hatch = look.cap<PressHatch>()
    private val outline = look.outline
    private val seed = look.seed
    /** The stitching, quilting, dials, knurling, stones and balance wheel of #612. */
    private val atelier = AtelierCaps(look, density, legendInk).takeUnless { it.isEmpty }

    /** The step-cut stones in their settings of #611, the table built round [tableInk] (#663). */
    private val gems = GemCaps(look, density, tableInk).takeUnless { it.isEmpty }
    /** The keyhole, bow and glare of #610; they follow the face's size, not its corner. */
    private val retro = RetroCaps(look, density).takeUnless { it.isEmpty }
    /** The sports caps, dial buttons and safety cover of #608. */
    private val motor = MotorCaps(look, density).takeUnless { it.isEmpty }
    /** The brushed metal and the compass rose of #607. */
    private val cockpit = CockpitCaps(look, density).takeUnless { it.isEmpty }
    /** The settled sand of #609. */
    private val sand = FieldCaps(look, density).takeUnless { it.isEmpty }

    /** How many times the stone was built ([GemCaps.builds]); 0 with none. */
    val gemBuilds: Int get() = gems?.builds ?: 0

    /**
     * Whether something here follows the key's label, so the key reports where it is drawn: a dial leaves out an hour
     * mark under it (#598), a gem's table grows round it (#663).
     */
    val followsLegend: Boolean get() = atelier?.followsLegend == true || gems?.followsLegend == true

    /** Whether the face keeps clear under a letter's tail: a dial's missing hour mark (#598), not a gem's table, which holds the whole label. */
    val liftsTails: Boolean get() = atelier?.followsLegend == true

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() =
        sparks == null && facets == null && scan == null && hatch == null && atelier == null && gems == null && retro == null &&
            motor == null && cockpit == null && sand == null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val moved = Path()
    private val sparkPath = Path()
    private val scanPath = Path()
    private val hatchPath = Path()
    private val facetLines = Path()
    private var facetPaths: Array<Path> = emptyArray()
    private var facetColors = IntArray(0)
    private var builtW = -1f
    private var builtH = -1f

    /** A new corner at the same size (#434): the paths that follow the face's outline are built again on the next draw. */
    fun reset() {
        builtW = -1f
        atelier?.reset()
        cockpit?.reset()
    }

    /** Whether [hintAt] matters here: only a gem stone sets a plate under the hint (#611). */
    val takesHint: Boolean get() = gems != null

    /** Where the key's corner hint lies, from the face's top left: a gem's plate goes under it (#611); whether that changes the drawing. */
    fun hintAt(left: Float, top: Float, right: Float, bottom: Float): Boolean =
        gems?.hintAt(left, top, right, bottom) == true

    /** How far a gem's plate reaches past its corner hint's line, px (#611); 0 with no plate. */
    val hintPlatePad: Float get() = gems?.platePad ?: 0f

    /**
     * On the face, under the decorations: the dial or quilting of #612, the brushed metal and compass rose of
     * #607, the sand of #609, the crystal's facets, and the hatching of a pressed key.
     */
    fun drawFace(canvas: Canvas, face: Path, box: RectF, press: Float) {
        gems?.drawFace(canvas, face, box, press)
        motor?.drawFace(canvas, face, box, press)
        atelier?.drawFace(canvas, face, box, press)
        cockpit?.drawFace(canvas, face, box)
        sand?.drawFace(canvas, face, box)
        val lit = hatch != null && press > 0f
        if (facets == null && !lit) return
        build(face, box)
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        facets?.let { f ->
            val dark = PRESS_DARKEN * press.coerceIn(0f, 1f)
            for (i in facetPaths.indices) {
                fill.color = if (dark > 0f) ColorUtils.blendARGB(facetColors[i], Color.BLACK, dark) else facetColors[i]
                canvas.drawPath(facetPaths[i], fill)
            }
            if (f.line ushr 24 != 0) {
                stroke.color = f.line
                stroke.strokeWidth = f.lineDp * density
                canvas.drawPath(facetLines, stroke)
            }
        }
        if (lit) hatch?.let { h ->
            val p = press.coerceIn(0f, 1f)
            fill.color = ColorUtils.setAlphaComponent(h.ground, ((h.ground ushr 24) * p).toInt())
            canvas.drawRect(0f, 0f, box.width(), box.height(), fill)
            stroke.color = ColorUtils.setAlphaComponent(h.ink, ((h.ink ushr 24) * p).toInt())
            stroke.strokeWidth = h.widthDp * density
            canvas.drawPath(hatchPath, stroke)
        }
        canvas.restore()
    }

    /** Over everything on the face: the stitching, dials and stones of #612, the scanlines, then the sparks along the outline. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        gems?.drawOver(canvas, face, box)
        atelier?.drawOver(canvas, face, box)
        retro?.drawOver(canvas, face, box)
        motor?.drawOver(canvas, face, box)
        if (sparks == null && scan == null) return
        build(face, box)
        scan?.let { s ->
            canvas.save()
            canvas.clipPath(face)
            canvas.translate(box.left, box.top)
            fill.color = s.color
            canvas.drawPath(scanPath, fill)
            canvas.restore()
        }
        sparks?.let { s ->
            canvas.save()
            canvas.translate(box.left, box.top)
            fill.color = s.color
            canvas.drawPath(sparkPath, fill)
            canvas.restore()
        }
    }

    /** The paths for a face of [box]'s size; nothing when the size is the same. */
    private fun build(face: Path, box: RectF) {
        val w = box.width()
        val h = box.height()
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f) return
        builtW = w
        builtH = h
        moved.set(face)
        moved.offset(-box.left, -box.top)
        sparks?.let { buildSparks(it) }
        scan?.let { s ->
            scanPath.reset()
            val step = (s.stepDp * density).coerceAtLeast(1f)
            val line = (s.widthDp * density).coerceAtLeast(0.5f)
            var y = 0f
            while (y < h) { scanPath.addRect(0f, y, w, y + line, Path.Direction.CW); y += step }
        }
        hatch?.let { hc ->
            hatchPath.reset()
            val step = (hc.spacingDp * density).coerceAtLeast(2f)
            var k = -h
            while (k < w + h) { hatchPath.moveTo(k, h); hatchPath.lineTo(k + h, 0f); k += step }
        }
        facets?.let { buildFacets(it, w, h) }
    }

    private fun buildSparks(s: SparkEdge) {
        sparkPath.reset()
        val rng = SeededRandom(seed * 13 + SPARK_SALT)
        val measure = PathMeasure(moved, true)
        val pos = FloatArray(2)
        val step = (s.spacingDp * density).coerceAtLeast(1f)
        val jitter = s.jitterDp * density
        val size = s.sizeDp * density
        do {
            var d = 0f
            val length = measure.length
            while (d < length) {
                measure.getPosTan(d, pos, null)
                val r = size * (SPARK_MIN + (SPARK_MAX - SPARK_MIN) * rng.next())
                sparkPath.addCircle(pos[0] + (rng.next() * 2f - 1f) * jitter, pos[1] + (rng.next() * 2f - 1f) * jitter, r, Path.Direction.CW)
                d += step
            }
        } while (measure.nextContour())
    }

    private fun buildFacets(f: Facets, w: Float, h: Float) {
        val pts = when (val s = OutlineGeometry.shape(outline, 0f, 0f, w, h, 0f, seed)) {
            is OutlineShape.Polygon -> s.points
            is OutlineShape.RoundBox -> floatArrayOf(s.left, s.top, s.right, s.top, s.right, s.bottom, s.left, s.bottom)
        }
        val n = pts.size / 2
        var cx = 0f
        var cy = 0f
        for (i in 0 until n) { cx += pts[2 * i]; cy += pts[2 * i + 1] }
        val rng = SeededRandom(seed * 17 + FACET_SALT)
        cx = cx / n + (rng.next() * 2f - 1f) * FACET_JITTER_X * w
        cy = cy / n + (rng.next() * 2f - 1f) * FACET_JITTER_Y * h
        facetPaths = Array(n) { Path() }
        facetColors = IntArray(n)
        facetLines.reset()
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = pts[2 * i]; val ay = pts[2 * i + 1]; val bx = pts[2 * j]; val by = pts[2 * j + 1]
            facetPaths[i].apply { moveTo(cx, cy); lineTo(ax, ay); lineTo(bx, by); close() }
            val mx = (ax + bx) / 2f - cx
            val my = (ay + by) / 2f - cy
            val len = hypot(mx, my).coerceAtLeast(1e-3f)
            val shade = (mx * LIGHT_X + my * LIGHT_Y) / len
            facetColors[i] = shaded(f.base, shade * f.span)
            facetLines.moveTo(cx, cy)
            facetLines.lineTo(ax, ay)
        }
    }

    /** [base] with [delta] added to each of its channels, its alpha kept. */
    private fun shaded(base: Int, delta: Float): Int {
        fun ch(c: Int) = (c + delta).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(base), ch(Color.red(base)), ch(Color.green(base)), ch(Color.blue(base)))
    }

    private companion object {
        const val SPARK_SALT = 478
        const val SPARK_MIN = 0.6f
        const val SPARK_MAX = 1.3f
        const val FACET_SALT = 483
        const val FACET_JITTER_X = 0.15f
        const val FACET_JITTER_Y = 0.12f
        /** Where the light comes from: the top left. */
        const val LIGHT_X = -0.6f
        const val LIGHT_Y = -0.8f
        /** How much darker a pressed crystal is, as the plain keycap's face. */
        const val PRESS_DARKEN = 0.3f
    }
}
