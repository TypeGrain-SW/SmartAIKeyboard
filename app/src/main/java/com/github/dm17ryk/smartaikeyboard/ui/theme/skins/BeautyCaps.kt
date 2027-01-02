package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pressed powder's shell emboss (#613): [ridges] narrow wedges fanning up from a point just under the middle
 * of the face's bottom edge, in turn [light] and [dark] (both ARGB), strongest at the bottom and gone by the
 * top.
 */
data class ShellFan(
    val light: Int,
    val dark: Int,
    val ridges: Int = 36,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/** Specks of [ink], [count] on a key, each about [sizeDp] across, the key's own: the shimmer in powder (#613). */
data class Shimmer(
    val ink: Int,
    val count: Int = 22,
    val sizeDp: Float = 0.5f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * The face shaded round a light (#613): [center] at [x], [y] (shares of the face) to [edge] at [radius] of
 * the face's width and height (an oval on a wide key), [power] bending the blend (more than 1: the light
 * spreads further). Both ARGB, over the face: opaque, they are the face, as on a pearl or a glass Enter.
 */
data class Dome(
    val center: Int,
    val edge: Int,
    val x: Float = 0.5f,
    val y: Float = 0.42f,
    val radius: Float = 0.64f,
    val power: Float = 1f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A faceted glass block holding a liquid (#613): four bevelled facets [bevelDp] wide round a flat top, each
 * its own shade ([top], [left], [right], [bottom]); on the top, clear glass ([clearTop] to [clearBottom])
 * above a meniscus [meniscus] of the way down, the liquid ([liquidTop] to [liquidBottom]) under it with
 * light pooling low in it ([caustic]) and a reflection across it, the liquid's line [line], the block edged
 * in [edge].
 */
data class GlassBlock(
    val top: Int,
    val left: Int,
    val right: Int,
    val bottom: Int,
    val clearTop: Int,
    val clearBottom: Int,
    val liquidTop: Int,
    val liquidBottom: Int,
    val edge: Int,
    val line: Int,
    val caustic: Int,
    val bevelDp: Float = 3.7f,
    val meniscus: Float = 0.12f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Beads of water on the face (#613): up to [count] drops, each there by [chance], [minDp] to [maxDp] in
 * radius, kept off the middle where the legend is and, with [clearCorner], off the top right corner where a
 * long-press symbol is. Each is a clear [body] with a [rim], a [shadow] below and to the right, a lit lower
 * arc and a [light] dot at its top left; the key's own, by its seed. With [x] and [y] (shares of the face,
 * 0..1) one drop of [maxDp] sits just there instead: a drop of caramel. Drops stay inside the face's outline.
 */
data class Drops(
    val count: Int = 2,
    val chance: Float = 0.5f,
    val minDp: Float = 1f,
    val maxDp: Float = 2.5f,
    val body: Int = 0x22FFFFFF,
    val rim: Int = 0x50000000,
    val shadow: Int = 0x30000000,
    val light: Int = 0xF0FFFFFF.toInt(),
    val x: Float = -1f,
    val y: Float = -1f,
    val clearCorner: Boolean = true,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws the cap effects of #613 ([Dome], [GlassBlock], [ShellFan], [Shimmer], [Drops]) for [SkinCapPainter]:
 * the face's own before its other effects, the drops over them all. Paths and shaders are made once per face
 * size and moved onto the face, so drawing allocates nothing.
 */
internal class BeautyCaps(look: CapLook, private val density: Float) {
    private val dome = look.cap<Dome>()
    private val glass = look.cap<GlassBlock>()
    private val fan = look.cap<ShellFan>()
    private val shimmer = look.cap<Shimmer>()
    private val drops = look.cap<Drops>()
    private val seed = look.seed

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() = dome == null && glass == null && fan == null && shimmer == null && drops == null

    /** Whether it draws its own edge (a glass block's outline), so the keycap's light lip would be in the way. */
    val ownEdge: Boolean get() = glass != null

    /** Whether it paints over the whole face, so a press must darken it again. */
    private val covers = glass != null || (dome != null && dome.center ushr 24 == OPAQUE && dome.edge ushr 24 == OPAQUE)

    private val domePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domeOval = Matrix()
    private val fanLight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fanDark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val speckPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightRidges = Path()
    private val darkRidges = Path()
    private val specks = Path()
    private val local = Matrix()
    private val block = GlassPaths()
    private var builtW = -1f
    private var builtH = -1f

    /**
     * On [face] (in [box]): the dome or the glass block, the ridges and the shimmer, then, over a face they
     * cover, the press ([press] 0..1) darkening it toward [side] as the keycap darkens a plain face.
     */
    fun drawFace(canvas: Canvas, face: Path, box: RectF, press: Float, side: Int) {
        if (dome == null && glass == null && fan == null && shimmer == null) return
        build(box.width(), box.height())
        canvas.save()
        canvas.clipPath(face)
        if (dome != null) {
            local.set(domeOval)
            local.postTranslate(box.left, box.top)
            domePaint.shader?.setLocalMatrix(local)
            canvas.drawPath(face, domePaint)
        }
        canvas.translate(box.left, box.top)
        if (glass != null) block.draw(canvas)
        if (fan != null) {
            canvas.drawPath(lightRidges, fanLight)
            canvas.drawPath(darkRidges, fanDark)
        }
        if (shimmer != null) canvas.drawPath(specks, speckPaint)
        canvas.restore()
        if (covers && press > 0f) {
            pressPaint.color = ColorUtils.setAlphaComponent(side, pressAlpha(press))
            canvas.drawPath(face, pressPaint)
        }
    }

    /** Whether its drawing follows the press at all. */
    val followsPress: Boolean get() = covers

    /** Whether a key pressed [a] and [b] of the way looks the same. */
    fun pressedAlike(a: Float, b: Float): Boolean = !covers || pressAlpha(a) == pressAlpha(b)

    /** How strong the dark over a key pressed [press] of the way is, 0..255. */
    private fun pressAlpha(press: Float): Int = (OPAQUE * KeyLights.PRESS_DARKEN * press.coerceIn(0f, 1f)).toInt()

    /** Over everything on [face] (in [box]): the drops, inside its outline, so none spills past a rounded corner. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        val d = drops ?: return
        build(box.width(), box.height())
        if (dropCount == 0) return
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        dropFill.color = d.shadow
        canvas.drawPath(dropShadow, dropFill)
        dropFill.color = d.body
        canvas.drawPath(dropBody, dropFill)
        dropStroke.color = d.rim
        dropStroke.strokeWidth = dropRim
        canvas.drawPath(dropBody, dropStroke)
        dropStroke.color = DROP_ARC
        dropStroke.strokeWidth = dropArcWidth
        canvas.drawPath(dropArc, dropStroke)
        dropFill.color = d.light
        canvas.drawPath(dropLight, dropFill)
        canvas.restore()
    }

    private fun build(w: Float, h: Float) {
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f) return
        builtW = w
        builtH = h
        dome?.let { buildDome(it, w, h) }
        fan?.let { buildFan(it, w, h) }
        shimmer?.let { buildSpecks(it, w, h) }
        glass?.let { block.build(it, w, h, density) }
        drops?.let { buildDrops(it, w, h) }
    }

    private val dropFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dropStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dropShadow = Path()
    private val dropBody = Path()
    private val dropArc = Path()
    private val dropLight = Path()
    private val oval = RectF()
    private var dropCount = 0
    private var dropRim = 0f
    private var dropArcWidth = 0f

    private fun buildDrops(d: Drops, w: Float, h: Float) {
        dropShadow.reset(); dropBody.reset(); dropArc.reset(); dropLight.reset()
        dropCount = 0
        val rng = SeededRandom(seed * 31 + DROP_SALT)
        val lo = d.minDp * density
        val hi = d.maxDp.coerceAtLeast(d.minDp) * density
        var radii = 0f
        if (d.x >= 0f && d.y >= 0f) {
            addDrop(d.x * w, d.y * h, hi, hi)
            radii = hi
        } else {
            // The legend's room in the middle: a wide key's label is short, so a share of its width is enough.
            val keepX = w * if (w > 2f * h) WIDE_KEEP else KEEP_X
            val keepY = h * KEEP_Y
            // The long-press symbol's corner: a drop, its shadow or its rim there would cross the symbol.
            val cornerX = w - min(w * CORNER_SHARE, density * CORNER_DP)
            val cornerY = min(h * CORNER_SHARE, density * CORNER_DP)
            repeat(d.count) {
                if (rng.next() >= d.chance) return@repeat
                val r = lo + (hi - lo) * rng.next()
                val ry = r * (OVAL_MIN + (OVAL_MAX - OVAL_MIN) * rng.next())
                for (t in 0 until DROP_TRIES) {
                    val x = r + rng.next() * (w - 2f * r)
                    val y = ry + rng.next() * (h - 2f * ry)
                    if (abs(x - w / 2f) < keepX && abs(y - h / 2f) < keepY) continue
                    // Its shadow reaches a little right of and below the drop.
                    if (d.clearCorner && x + r * (1f + SHADOW_DX) > cornerX && y - ry < cornerY) continue
                    addDrop(x, y, r, ry)
                    radii += r
                    break
                }
            }
        }
        if (dropCount == 0) return
        val mean = radii / dropCount
        dropRim = (mean * RIM_SHARE).coerceAtLeast(density * MIN_LINE_DP)
        dropArcWidth = (mean * ARC_SHARE).coerceAtLeast(density * MIN_LINE_DP)
    }

    private fun addDrop(x: Float, y: Float, r: Float, ry: Float) {
        dropCount++
        dropShadow.addOval(x - r + r * SHADOW_DX, y - ry + r * SHADOW_DY, x + r + r * SHADOW_DX, y + ry + r * SHADOW_DY, Path.Direction.CW)
        dropBody.addOval(x - r, y - ry, x + r, y + ry, Path.Direction.CW)
        oval.set(x - r * ARC_IN, y - ry * ARC_IN, x + r * ARC_IN, y + ry * ARC_IN)
        dropArc.addArc(oval, ARC_FROM, ARC_SWEEP)
        val hr = (r * LIGHT_SHARE).coerceAtLeast(density * MIN_LIGHT_DP)
        dropLight.addCircle(x - r * LIGHT_X, y - ry * LIGHT_Y, hr, Path.Direction.CW)
    }

    private fun buildDome(d: Dome, w: Float, h: Float) {
        val bend = d.power.coerceAtLeast(MIN_POWER)
        val colors = IntArray(DOME_STOPS) { i -> ColorUtils.blendARGB(d.center, d.edge, (i / (DOME_STOPS - 1f)).pow(bend)) }
        val stops = FloatArray(DOME_STOPS) { i -> i / (DOME_STOPS - 1f) }
        // A circle of radius 1, stretched to an oval of the face's proportions and placed per draw.
        domePaint.shader = RadialGradient(0f, 0f, 1f, colors, stops, Shader.TileMode.CLAMP)
        domeOval.setScale(w * d.radius, h * d.radius)
        domeOval.postTranslate(w * d.x, h * d.y)
    }

    private fun buildFan(f: ShellFan, w: Float, h: Float) {
        lightRidges.reset()
        darkRidges.reset()
        val cx = w / 2f
        val cy = h * FAN_ORIGIN
        val reach = h * 2f + w
        val n = f.ridges.coerceAtLeast(MIN_RIDGES)
        for (i in 0 until n) {
            val a0 = PI.toFloat() * (1f + i.toFloat() / n)
            val a1 = PI.toFloat() * (1f + (i + 1f) / n)
            val into = if (i % 2 == 0) lightRidges else darkRidges
            into.moveTo(cx, cy)
            into.lineTo(cx + cos(a0) * reach, cy + sin(a0) * reach)
            into.lineTo(cx + cos(a1) * reach, cy + sin(a1) * reach)
            into.close()
        }
        fanLight.shader = fading(f.light, h)
        fanDark.shader = fading(f.dark, h)
    }

    /** [color] at the bottom of a face [h] tall, gone by its top. */
    private fun fading(color: Int, h: Float) = LinearGradient(0f, h, 0f, 0f,
        intArrayOf(color, ColorUtils.setAlphaComponent(color, (color ushr 24) / 3), color and 0x00FFFFFF),
        floatArrayOf(0f, FAN_MID, 1f), Shader.TileMode.CLAMP)

    private fun buildSpecks(s: Shimmer, w: Float, h: Float) {
        specks.reset()
        speckPaint.color = s.ink
        val rng = SeededRandom(seed * 29 + SPECK_SALT)
        val r = s.sizeDp * density / 2f
        repeat(s.count) {
            val x = rng.next() * w
            val y = rng.next() * h
            specks.addCircle(x, y, r * (SPECK_MIN + (1f - SPECK_MIN) * rng.next()), Path.Direction.CW)
        }
    }

    private companion object {
        const val OPAQUE = 0xFF
        const val DOME_STOPS = 6
        const val MIN_POWER = 0.1f
        const val MIN_RIDGES = 4
        /** Where the ridges fan out from, as a share of the face's height: a little under its bottom. */
        const val FAN_ORIGIN = 1.08f
        /** Where the ridges have faded to a third, as a share of the face's height from the bottom. */
        const val FAN_MID = 0.55f
        const val SPECK_SALT = 613
        const val SPECK_MIN = 0.5f
        const val DROP_SALT = 6131
        const val DROP_TRIES = 12
        /** The legend's room in the middle of the face, half its width and height as shares of the face's. */
        const val KEEP_X = 0.38f
        const val KEEP_Y = 0.34f
        const val WIDE_KEEP = 0.25f
        /**
         * The long-press symbol's corner, from the face's top right: a 10 sp symbol 2 dp in, so about this
         * many dp each way, at most this share of the face's width or height on a small key.
         */
        const val CORNER_DP = 16f
        const val CORNER_SHARE = 0.45f
        /** A drop's height to its width. */
        const val OVAL_MIN = 0.82f
        const val OVAL_MAX = 1.12f
        /** A drop's shadow, moved right and down by these shares of its radius. */
        const val SHADOW_DX = 0.25f
        const val SHADOW_DY = 0.4f
        /** Its rim and lit arc, as shares of its radius; the arc's span, clockwise from the right. */
        const val RIM_SHARE = 0.16f
        const val ARC_SHARE = 0.22f
        const val ARC_IN = 0.78f
        const val ARC_FROM = 25f
        const val ARC_SWEEP = 130f
        const val DROP_ARC = 0x50FFFFFF
        const val MIN_LINE_DP = 0.25f
        /** Its light dot: size and place as shares of its radius. */
        const val LIGHT_SHARE = 0.28f
        const val MIN_LIGHT_DP = 0.23f
        const val LIGHT_X = 0.36f
        const val LIGHT_Y = 0.38f
    }
}

/** A [GlassBlock]'s paths and shaders for one face size, at 0, 0. */
private class GlassPaths {
    private val facets = Array(4) { Path() }
    private val facetPaint = Array(4) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val table = Path()
    private val clear = Path()
    private val liquid = Path()
    private val reflection = Path()
    private val corners = Path()
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val liquidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val poolPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reflectionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private var g: GlassBlock? = null
    private var w = 0f
    private var h = 0f
    private var b = 0f
    private var my = 0f
    private var density = 1f

    fun build(gb: GlassBlock, w: Float, h: Float, density: Float) {
        g = gb
        this.w = w
        this.h = h
        this.density = density
        b = min(gb.bevelDp * density, min(w, h) * MAX_BEVEL)
        facets.forEach { it.reset() }
        facets[0].apply { moveTo(0f, 0f); lineTo(w, 0f); lineTo(w - b, b); lineTo(b, b); close() }
        facets[1].apply { moveTo(0f, 0f); lineTo(b, b); lineTo(b, h - b); lineTo(0f, h); close() }
        facets[2].apply { moveTo(w, 0f); lineTo(w, h); lineTo(w - b, h - b); lineTo(w - b, b); close() }
        facets[3].apply { moveTo(0f, h); lineTo(b, h - b); lineTo(w - b, h - b); lineTo(w, h); close() }
        val shades = intArrayOf(gb.top, gb.left, gb.right, gb.bottom)
        for (i in 0 until 4) facetPaint[i].color = shades[i]
        val r = TABLE_RADIUS_DP * density
        val tl = b
        val tt = b
        val tr = w - b
        val tb = h - b
        val tw = tr - tl
        val th = tb - tt
        table.reset()
        table.addRoundRect(tl, tt, tr, tb, r, r, Path.Direction.CW)
        my = tt + th * gb.meniscus
        clear.reset()
        clear.addRect(tl, tt, tr, my, Path.Direction.CW)
        clear.op(table, Path.Op.INTERSECT)
        liquid.reset()
        liquid.addRect(tl, my, tr, tb, Path.Direction.CW)
        liquid.op(table, Path.Op.INTERSECT)
        clearPaint.shader = LinearGradient(0f, tt, 0f, my, gb.clearTop, gb.clearBottom, Shader.TileMode.CLAMP)
        liquidPaint.shader = LinearGradient(0f, my, 0f, tb, gb.liquidTop, gb.liquidBottom, Shader.TileMode.CLAMP)
        // Light through the liquid pools low in it: a soft oval on the bottom edge.
        poolPaint.shader = RadialGradient(0f, 0f, 1f,
            intArrayOf(ColorUtils.setAlphaComponent(gb.caustic, POOL_ALPHA), gb.caustic and 0x00FFFFFF),
            floatArrayOf(POOL_CORE, 1f), Shader.TileMode.CLAMP).also {
            val m = Matrix()
            m.setScale(tw * POOL_W, th * POOL_H)
            m.postTranslate(tl + tw / 2f, tb)
            it.setLocalMatrix(m)
        }
        // A reflection slanting across the upper left of the top.
        reflection.reset()
        reflection.moveTo(tl + tw * 0.1f, tt + th * 0.18f)
        reflection.lineTo(tl + tw * 0.36f, tt + th * 0.18f)
        reflection.lineTo(tl + tw * 0.18f, tt + th * 0.72f)
        reflection.lineTo(tl, tt + th * 0.72f)
        reflection.close()
        reflection.op(table, Path.Op.INTERSECT)
        reflectionPaint.shader = LinearGradient(0f, tt + th * 0.18f, 0f, tt + th * 0.72f, REFLECTION, REFLECTION and 0x00FFFFFF, Shader.TileMode.CLAMP)
        corners.reset()
        corners.moveTo(0f, 0f); corners.lineTo(b, b)
        corners.moveTo(w, 0f); corners.lineTo(w - b, b)
        corners.moveTo(0f, h); corners.lineTo(b, h - b)
    }

    fun draw(canvas: Canvas) {
        val gb = g ?: return
        for (i in 0 until 4) canvas.drawPath(facets[i], facetPaint[i])
        canvas.drawPath(clear, clearPaint)
        canvas.drawPath(liquid, liquidPaint)
        canvas.drawPath(liquid, poolPaint)
        canvas.drawPath(reflection, reflectionPaint)
        val d = density
        // The meniscus: the liquid's line, with a bright line just above it.
        stroke.strokeWidth = MENISCUS_DP * d
        stroke.color = gb.line
        canvas.drawLine(b, my, w - b, my, stroke)
        stroke.color = MENISCUS_LIGHT
        canvas.drawLine(b, my - MENISCUS_GAP_DP * d, w - b, my - MENISCUS_GAP_DP * d, stroke)
        // The facets' edges, the top's outline, a glint along the top facet and the block's outline.
        stroke.strokeWidth = EDGE_DP * d
        stroke.color = CORNER_LIGHT
        canvas.drawPath(corners, stroke)
        stroke.color = ColorUtils.setAlphaComponent(gb.edge, EDGE_CORNER_ALPHA)
        canvas.drawLine(w, h, w - b, h - b, stroke)
        stroke.color = TABLE_LINE
        canvas.drawPath(table, stroke)
        stroke.strokeWidth = GLINT_DP * d
        stroke.color = GLINT
        canvas.drawLine(w * 0.18f, b * 0.5f, w * 0.5f, b * 0.5f, stroke)
        stroke.strokeWidth = OUTLINE_DP * d
        stroke.color = gb.edge
        canvas.drawRect(0f, 0f, w, h, stroke)
    }

    private companion object {
        /** The most of the face's shorter side a bevel may take, so a small key keeps its top. */
        const val MAX_BEVEL = 0.3f
        const val TABLE_RADIUS_DP = 2f
        const val POOL_ALPHA = 0x8C
        const val POOL_CORE = 0.2f
        const val POOL_W = 0.55f
        const val POOL_H = 0.4f
        const val REFLECTION = 0x30FFFFFF
        const val MENISCUS_DP = 0.45f
        const val MENISCUS_GAP_DP = 0.55f
        const val MENISCUS_LIGHT = 0xC8FFFFFF.toInt()
        const val EDGE_DP = 0.35f
        const val CORNER_LIGHT = 0x8CFFFFFF.toInt()
        const val EDGE_CORNER_ALPHA = 0x5A
        const val TABLE_LINE = 0xAAFFFFFF.toInt()
        const val GLINT_DP = 0.5f
        const val GLINT = 0xC8FFFFFF.toInt()
        const val OUTLINE_DP = 0.9f
    }
}
