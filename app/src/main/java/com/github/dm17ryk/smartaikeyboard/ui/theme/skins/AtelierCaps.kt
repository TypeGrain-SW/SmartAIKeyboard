package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.SweepGradient
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * A stitched seam round the face (#612): a dashed line of [color] [insetDp] inside its edge, [dashDp] long
 * stitches with [gapDp] between them, [widthDp] thick, over its [shadow] (ARGB, 0 for none) a little lower.
 */
data class Stitch(
    val color: Int,
    val shadow: Int = 0,
    val insetDp: Float = 2.2f,
    val dashDp: Float = 1.4f,
    val gapDp: Float = 0.95f,
    val widthDp: Float = 0.55f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Diamond quilting over the face (#612): creases of [crease] running both ways at 45 degrees, [cellDp] apart
 * along the face, each with a [light] lip under it and a dashed [stitch] along it.
 */
data class Quilt(
    val crease: Int,
    val light: Int,
    val stitch: Int,
    val cellDp: Float = 10f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A watch dial's sunburst (#612): the face shaded round its middle from [dark] through [mid] to [light] as two
 * opposite sides catch the light ([lightAngle], in degrees clockwise from the right), with [rays] fine rays
 * round it. Opaque: it is the face.
 */
data class Sunburst(
    val dark: Int,
    val mid: Int,
    val light: Int,
    val rays: Int = 110,
    val lightAngle: Float = -132f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A dial's twelve hour marks in [color] on a round face (#612), the dial [insetDp] inside its edge: longer and
 * [widthDp] wide at 12, 3, 6 and 9, thinner between them. A key wide enough to be drawn as a pill gets none (see
 * [OutlineGeometry.CIRCLE_MAX_ASPECT]); a tall one is still a circle and gets them round its middle.
 */
data class HourMarks(
    val color: Int,
    val insetDp: Float = 1.7f,
    val widthDp: Float = 0.6f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/** A knurled bezel (#612): short ticks of [color] across the face's edge, [stepDp] apart and [lengthDp] long, pointing in. */
data class Knurl(
    val color: Int,
    val stepDp: Float = 1.07f,
    val lengthDp: Float = 1.35f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A halo of small set stones (#612): round [stone]s [radiusDp] in radius, [stepDp] apart along a line [insetDp]
 * inside the face's edge, each in a [setting] ring, every other one with a [light] glint.
 */
data class Pave(
    val stone: Int,
    val setting: Int,
    val light: Int,
    val insetDp: Float = 1.8f,
    val stepDp: Float = 2f,
    val radiusDp: Float = 0.75f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A watch's balance wheel showing in the key (#612): a gold wheel of up to [radius] of the face's height, with
 * three spokes, a hairspring under it and a steel bridge over it held by two blue screws, a red jewel in its
 * middle. It sits in the room between the legend's box and the face's right edge, smaller when that room is
 * short; a key without room for it (round, or tall and narrow) shows none.
 */
data class BalanceWheel(
    val radius: Float = 0.15f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws the cap effects of #612 ([Stitch], [Quilt], [Sunburst], [HourMarks], [Knurl], [Pave], [BalanceWheel])
 * for [CapExtras]: the sunburst and the quilting on the face, the rest over it. Paths and shaders are made once
 * per face size (the sunburst's once), so drawing allocates nothing.
 */
internal class AtelierCaps(look: CapLook, private val density: Float, private val legendInk: RectF? = null) {
    private val stitch = look.cap<Stitch>()
    private val quilt = look.cap<Quilt>()
    private val sun = look.cap<Sunburst>()
    private val hours = look.cap<HourMarks>()
    private val knurl = look.cap<Knurl>()
    private val pave = look.cap<Pave>()
    private val wheel = look.cap<BalanceWheel>()

    /**
     * Whether the key reports its label as drawn ([legendInk], #598): a dial leaves out its 6 o'clock mark
     * where a letter's tail (Ц, Щ, Д) reaches it, so the tail never lies on the light mark.
     */
    val followsLegend: Boolean get() = hours != null && legendInk != null

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() =
        stitch == null && quilt == null && sun == null && hours == null && knurl == null && pave == null && wheel == null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val quiltStitch = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val local = Matrix()

    init {
        stitch?.let { dashed.pathEffect = DashPathEffect(floatArrayOf(it.dashDp * density, it.gapDp * density), 0f) }
        quilt?.let { quiltStitch.pathEffect = DashPathEffect(floatArrayOf(QUILT_DASH * density, QUILT_GAP * density), 0f) }
        sun?.let { sunPaint.shader = SweepGradient(0f, 0f, sunColors(it), null) }
    }

    private val moved = Path()
    private val seam = Path()
    private val creases = Path()
    private val lips = Path()
    private val majorTicks = Path()
    private val minorTicks = Path()
    private val knurls = Path()
    private val settings = Path()
    private val stones = Path()
    private val glints = Path()
    private var builtW = -1f
    private var builtH = -1f
    /** Whether the 6 o'clock mark was left out when the paths were built: the label's tail reached it. */
    private var builtNoSix = false
    /** Where the balance wheel goes on the face: its middle's x and its radius; 0 for no room. */
    private var wheelX = 0f
    private var wheelR = 0f

    /** A new corner (the slider, #434) changes the face's outline at the same size: built again on the next draw. */
    fun reset() {
        builtW = -1f
    }

    /** Whether its drawing follows the press at all. */
    val followsPress: Boolean get() = sun != null

    /** Whether a key pressed [a] and [b] of the way looks the same. */
    fun pressedAlike(a: Float, b: Float): Boolean = sun == null || pressAlpha(a) == pressAlpha(b)

    /** How strong the dark over a key pressed [press] of the way is, 0..255. */
    private fun pressAlpha(press: Float): Int = (OPAQUE * KeyLights.PRESS_DARKEN * press.coerceIn(0f, 1f)).toInt()

    /** On the face (clipped to it): the sunburst, darkened as the key is pressed ([press] 0..1), and the quilting. */
    fun drawFace(canvas: Canvas, face: Path, box: RectF, press: Float) {
        if (sun == null && quilt == null) return
        build(face, box)
        canvas.save()
        canvas.clipPath(face)
        if (sun != null) {
            local.setTranslate(box.centerX(), box.centerY())
            sunPaint.shader?.setLocalMatrix(local)
            canvas.drawPath(face, sunPaint)
            if (press > 0f) {
                fill.color = ColorUtils.setAlphaComponent(sun.dark, pressAlpha(press))
                canvas.drawPath(face, fill)
            }
        }
        quilt?.let { q ->
            canvas.translate(box.left, box.top)
            line.strokeWidth = CREASE_WIDE * density
            line.color = ColorUtils.setAlphaComponent(q.crease, (q.crease ushr 24) / CREASE_SOFT)
            canvas.drawPath(creases, line)
            line.strokeWidth = CREASE_DP * density
            line.color = q.crease
            canvas.drawPath(creases, line)
            line.strokeWidth = LIP_DP * density
            line.color = q.light
            canvas.drawPath(lips, line)
            quiltStitch.strokeWidth = QUILT_STITCH * density
            quiltStitch.color = q.stitch
            canvas.drawPath(creases, quiltStitch)
        }
        canvas.restore()
    }

    /** Over the face and its rim: the stitched seam, the hour marks, the knurling, the stones and the balance wheel. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        if (stitch == null && hours == null && knurl == null && pave == null && wheel == null) return
        build(face, box)
        canvas.save()
        canvas.translate(box.left, box.top)
        stitch?.let { s ->
            dashed.strokeWidth = s.widthDp * density
            if (s.shadow ushr 24 != 0) {
                dashed.color = s.shadow
                canvas.save()
                canvas.translate(0f, SEAM_SHADOW * density)
                canvas.drawPath(seam, dashed)
                canvas.restore()
            }
            dashed.color = s.color
            canvas.drawPath(seam, dashed)
        }
        hours?.let { m ->
            line.color = m.color
            line.strokeWidth = m.widthDp * density
            canvas.drawPath(majorTicks, line)
            line.strokeWidth = m.widthDp * density * MINOR_WIDTH
            canvas.drawPath(minorTicks, line)
        }
        knurl?.let { k ->
            line.color = k.color
            line.strokeWidth = KNURL_WIDTH * density
            canvas.drawPath(knurls, line)
        }
        pave?.let { p ->
            fill.color = p.setting
            canvas.drawPath(settings, fill)
            fill.color = p.stone
            canvas.drawPath(stones, fill)
            fill.color = p.light
            canvas.drawPath(glints, fill)
        }
        canvas.restore()
        if (wheel != null && wheelR > 0f) {
            // Inside the face, so no part of it passes the bezel.
            canvas.save()
            canvas.clipPath(face)
            canvas.translate(box.left, box.top)
            drawWheel(canvas, wheelX, box.height() / 2f, wheelR)
            canvas.restore()
        }
    }

    /** The paths for a face of [box]'s size; nothing when the size is the same. */
    private fun build(face: Path, box: RectF) {
        val w = box.width()
        val h = box.height()
        val noSix = hours?.let { tailOnSix(it, w, h) } == true
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f && noSix == builtNoSix) return
        builtW = w
        builtH = h
        builtNoSix = noSix
        moved.set(face)
        moved.offset(-box.left, -box.top)
        stitch?.let { inset(moved, it.insetDp * density, w, h, seam) }
        quilt?.let { buildQuilt(it, w, h) }
        hours?.let { buildHours(it, w, h, noSix) }
        knurl?.let { buildKnurl(it, w, h) }
        pave?.let { buildPave(it, w, h) }
        wheel?.let { placeWheel(it, w, h) }
    }

    /**
     * The balance wheel's place on a face [w] x [h]: in the middle of the room between the legend's box (the
     * centred icon box, [LEGEND_HALF_DP] each side, growing with taller keys as their legends do) and the bezel,
     * as large as [BalanceWheel.radius] lets it, smaller to fit; none when it would be under [WHEEL_MIN] of that.
     */
    private fun placeWheel(b: BalanceWheel, w: Float, h: Float) {
        wheelR = 0f
        val legend = maxOf(LEGEND_HALF_DP * density, h * LEGEND_HALF_SHARE)
        val from = w / 2f + legend + WHEEL_GAP_DP * density
        val to = w - WHEEL_EDGE_DP * density
        val full = h * b.radius
        // The bridge reaches furthest from the middle: it sets the room the wheel takes.
        val r = min(full, (to - from) / (2f * WHEEL_REACH))
        if (r < full * WHEEL_MIN) return
        wheelR = r
        wheelX = (from + to) / 2f
    }

    /** [path] (a face of [w] x [h] at 0, 0) shrunk [by] px on every side, into [into]. */
    private fun inset(path: Path, by: Float, w: Float, h: Float, into: Path) {
        val m = Matrix()
        m.setScale(((w - 2 * by) / w).coerceAtLeast(0f), ((h - 2 * by) / h).coerceAtLeast(0f), w / 2f, h / 2f)
        path.transform(m, into)
    }

    private fun buildQuilt(q: Quilt, w: Float, h: Float) {
        creases.reset()
        lips.reset()
        val step = (q.cellDp * density).coerceAtLeast(4f)
        val lip = LIP_DROP * density
        var c = -h
        while (c < w + h) {
            creases.moveTo(c, 0f); creases.lineTo(c + h, h)
            creases.moveTo(c, h); creases.lineTo(c + h, 0f)
            lips.moveTo(c, lip); lips.lineTo(c + h, h + lip)
            lips.moveTo(c, h + lip); lips.lineTo(c + h, lip)
            c += step
        }
    }

    /** The hour marks on a face [w] x [h], all twelve, or without the one at 6 o'clock ([noSix]). */
    private fun buildHours(m: HourMarks, w: Float, h: Float, noSix: Boolean) {
        majorTicks.reset()
        minorTicks.reset()
        if (w > h * OutlineGeometry.CIRCLE_MAX_ASPECT) return
        val r = min(w, h) / 2f - m.insetDp * density
        if (r <= 0f) return
        for (i in 0 until HOURS) {
            if (noSix && i == SIX) continue
            val a = i * TAU / HOURS
            val major = i % 3 == 0
            val r0 = r * if (major) MAJOR_FROM else MINOR_FROM
            val into = if (major) majorTicks else minorTicks
            into.moveTo(w / 2f + cos(a) * r0, h / 2f + sin(a) * r0)
            into.lineTo(w / 2f + cos(a) * r * TICK_TO, h / 2f + sin(a) * r * TICK_TO)
        }
    }

    /**
     * Whether the key's label as drawn ([legendInk], from the face's middle) reaches the 6 o'clock mark on a
     * face [w] x [h], with [TAIL_CLEAR_DP] of the dial between them (#598): a Ц's, Щ's or Д's tail on a light
     * mark is not read. The marks stay where the label keeps clear of them.
     */
    private fun tailOnSix(m: HourMarks, w: Float, h: Float): Boolean {
        val ink = legendInk ?: return false
        if (ink.isEmpty || w > h * OutlineGeometry.CIRCLE_MAX_ASPECT) return false
        val r = min(w, h) / 2f - m.insetDp * density
        val clear = TAIL_CLEAR_DP * density + m.widthDp * density / 2f
        return ink.bottom + clear > r * MAJOR_FROM && ink.left - clear < 0f && ink.right + clear > 0f
    }

    private fun buildKnurl(k: Knurl, w: Float, h: Float) {
        knurls.reset()
        val step = (k.stepDp * density).coerceAtLeast(1.5f)
        val len = k.lengthDp * density
        alongOutline(moved, step) { x, y, tx, ty ->
            // The normal that points toward the middle.
            var nx = -ty
            var ny = tx
            if ((w / 2f - x) * nx + (h / 2f - y) * ny < 0f) { nx = -nx; ny = -ny }
            knurls.moveTo(x, y)
            knurls.lineTo(x + nx * len, y + ny * len)
        }
    }

    private fun buildPave(p: Pave, w: Float, h: Float) {
        settings.reset()
        stones.reset()
        glints.reset()
        val ring = Path()
        inset(moved, p.insetDp * density, w, h, ring)
        val r = p.radiusDp * density
        var i = 0
        alongOutline(ring, (p.stepDp * density).coerceAtLeast(2f)) { x, y, _, _ ->
            settings.addCircle(x, y, r + SETTING_DP * density, Path.Direction.CW)
            stones.addCircle(x, y, r, Path.Direction.CW)
            if (i % 2 == 0) glints.addCircle(x - r * GLINT_AT, y - r * GLINT_AT, r * GLINT_SIZE, Path.Direction.CW)
            i++
        }
    }

    /** Calls [at] with a point and its unit tangent every [step] px along every contour of [path]. */
    private inline fun alongOutline(path: Path, step: Float, at: (Float, Float, Float, Float) -> Unit) {
        val measure = PathMeasure(path, true)
        val pos = FloatArray(2)
        val tan = FloatArray(2)
        do {
            val length = measure.length
            val n = (length / step).toInt()
            if (n <= 0) continue
            val d = length / n
            for (k in 0 until n) {
                measure.getPosTan(k * d, pos, tan)
                val t = hypot(tan[0], tan[1]).coerceAtLeast(1e-3f)
                at(pos[0], pos[1], tan[0] / t, tan[1] / t)
            }
        } while (measure.nextContour())
    }

    /** The balance wheel of radius [r] round [cx], [cy]: everything drawn with a few shapes, nothing kept. */
    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val d = density
        fill.color = WHEEL_SHADOW
        canvas.drawCircle(cx + 0.3f * d, cy + 0.6f * d, r * 1.08f, fill)
        // The hairspring: a flat spiral under the wheel.
        line.color = SPRING
        line.strokeWidth = 0.3f * d
        val turns = SPRING_TURNS
        var px = cx + r * SPRING_R
        var py = cy
        for (i in 1..SPRING_STEPS) {
            val t = i / SPRING_STEPS.toFloat()
            val a = t * turns * TAU
            val rr = r * SPRING_R * (1f - 0.78f * t)
            val nx = cx + cos(a) * rr
            val ny = cy + sin(a) * rr
            canvas.drawLine(px, py, nx, ny, line)
            px = nx; py = ny
        }
        // The gold rim, lit at its top, and its three spokes.
        line.strokeWidth = r * RIM_SHARE
        line.color = GOLD_DARK
        canvas.drawCircle(cx, cy, r * (1f - RIM_SHARE / 2f), line)
        line.strokeWidth = r * RIM_SHARE * 0.5f
        line.color = GOLD_LIGHT
        canvas.drawArc(cx - r * 0.95f, cy - r * 0.95f, cx + r * 0.95f, cy + r * 0.95f, 190f, 120f, false, line)
        line.color = GOLD
        line.strokeWidth = 0.7f * d
        for (k in 0 until 3) {
            val a = SPOKE_AT + k * TAU / 3f
            canvas.drawLine(cx, cy, cx + cos(a) * r * 0.82f, cy + sin(a) * r * 0.82f, line)
        }
        fill.color = GOLD_LIGHT
        for (k in 0 until 3) {
            val a = SPOKE_AT + PI.toFloat() / 3f + k * TAU / 3f
            canvas.drawCircle(cx + cos(a) * r * 0.9f, cy + sin(a) * r * 0.9f, 0.5f * d, fill)
        }
        // The steel bridge across it, held by two blue screws, the red jewel in the middle.
        val ux = cos(BRIDGE_AT)
        val uy = sin(BRIDGE_AT)
        val half = r * 1.12f
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = 1.6f * d
        line.color = STEEL_DARK
        canvas.drawLine(cx - ux * half + 0.3f * d, cy - uy * half + 0.6f * d, cx + ux * half + 0.3f * d, cy + uy * half + 0.6f * d, line)
        line.color = STEEL
        canvas.drawLine(cx - ux * half, cy - uy * half, cx + ux * half, cy + uy * half, line)
        line.strokeCap = Paint.Cap.ROUND
        fill.color = SCREW
        for (k in 0..1) {
            val s = if (k == 0) -SCREW_AT else SCREW_AT
            canvas.drawCircle(cx + s * ux * half, cy + s * uy * half, 0.72f * d, fill)
        }
        fill.color = JEWEL
        canvas.drawCircle(cx, cy, 1f * d, fill)
        fill.color = JEWEL_LIGHT
        canvas.drawCircle(cx - 0.3f * d, cy - 0.3f * d, 0.35f * d, fill)
    }

    private companion object {
        const val OPAQUE = 255
        const val TAU = (2 * PI).toFloat()
        const val SEAM_SHADOW = 0.35f
        /** A quilt's crease: a soft wide stroke at a third of its color and a narrow one, then a light lip under it. */
        const val CREASE_WIDE = 2.6f
        const val CREASE_SOFT = 3
        const val CREASE_DP = 0.9f
        const val LIP_DP = 1.6f
        const val LIP_DROP = 1.4f
        const val QUILT_DASH = 1.07f
        const val QUILT_GAP = 0.8f
        const val QUILT_STITCH = 0.37f
        const val HOURS = 12
        /** The 6 o'clock mark's place among the [HOURS] (3 o'clock is the first, the angle going down). */
        const val SIX = 3
        /** How much of the dial a letter keeps between it and the 6 o'clock mark, in dp, or the mark is left out. */
        const val TAIL_CLEAR_DP = 1.5f
        const val MAJOR_FROM = 0.8f
        const val MINOR_FROM = 0.84f
        const val TICK_TO = 0.93f
        const val MINOR_WIDTH = 0.6f
        const val KNURL_WIDTH = 0.33f
        const val SETTING_DP = 0.17f
        const val GLINT_AT = 0.3f
        const val GLINT_SIZE = 0.35f
        /** Half the legend's box: the 24 dp icon box, and its share of a taller key's height (its legend grows too). */
        const val LEGEND_HALF_DP = 12f
        const val LEGEND_HALF_SHARE = 0.24f
        /** The room left between the legend's box and the wheel, and between the wheel and the face's edge. */
        const val WHEEL_GAP_DP = 1f
        const val WHEEL_EDGE_DP = 3f
        /** How far the bridge reaches from the wheel's middle, in radii; the smallest wheel drawn, of its full size. */
        const val WHEEL_REACH = 1.12f
        const val WHEEL_MIN = 0.75f
        const val RIM_SHARE = 0.2f
        const val SPOKE_AT = 0.4f
        const val BRIDGE_AT = -0.49f
        const val SCREW_AT = 0.8f
        const val SPRING_R = 0.62f
        const val SPRING_TURNS = 3f
        const val SPRING_STEPS = 36
        const val WHEEL_SHADOW = 0x5A00281A
        const val SPRING = 0xC8967838.toInt()
        const val GOLD = 0xFFCEA04C.toInt()
        const val GOLD_DARK = 0xFFB88A36.toInt()
        const val GOLD_LIGHT = 0xFFFFECAA.toInt()
        const val STEEL = 0xFFD2D6DE.toInt()
        const val STEEL_DARK = 0x8C00281A.toInt()
        const val SCREW = 0xFF2448BE.toInt()
        const val JEWEL = 0xFFD61E46.toInt()
        const val JEWEL_LIGHT = 0xDCFFAABE.toInt()
        /** How many colors round the sunburst, per ray. */
        const val SUN_STEPS = 8

        /** The sunburst's colors round its middle, from the right clockwise. */
        fun sunColors(s: Sunburst): IntArray {
            val n = s.rays * SUN_STEPS
            val light = s.lightAngle / 180f * PI.toFloat()
            return IntArray(n + 1) { i ->
                val a = (i % n) * TAU / n
                val lit = 0.5f + 0.5f * cos(2f * (a - light))
                val ray = 0.5f + 0.5f * cos(a * s.rays)
                val v = (0.12f + 0.7f * lit.pow(1.5f) + 0.12f * (ray - 0.5f)).coerceIn(0f, 1f)
                if (v < 0.5f) ColorUtils.blendARGB(s.dark, s.mid, v * 2f) else ColorUtils.blendARGB(s.mid, s.light, v * 2f - 1f)
            }
        }
    }
}
