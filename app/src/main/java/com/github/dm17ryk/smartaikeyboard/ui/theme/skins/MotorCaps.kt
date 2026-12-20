package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.LinearGradient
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A sculpted sports keycap drawn on a flat face (#608): its skirt from [skirtTop] to [skirtBottom] all round,
 * a top [sideDp] in from the sides, [topDp] from the top and [bottomDp] from the bottom, shaded [faceTop] to
 * [faceBottom], light facet edges at its top corners and dark ones at its bottom corners. [lit] (ARGB, 0 for
 * none) lights the skirt's bottom edge, a lamp under the key. The whole face is the cap's, so its middle (and
 * the legend) stays in the middle of the key.
 */
data class Facet(
    val skirtTop: Int,
    val skirtBottom: Int,
    val faceTop: Int,
    val faceBottom: Int,
    val sideDp: Float = 1.4f,
    val topDp: Float = 1.2f,
    val bottomDp: Float = 4.2f,
    val lit: Int = 0,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/** The ring round a [Bezel]'s button. */
enum class BezelRing {
    /** A plain polished ring. */
    CHROME,
    /** A polished ring round a dark dial of fine ticks, with a second ring at the button: a wheel's dial. */
    TICKS,
    /** A ring knurled in a fine cross-hatch: a machined knob. */
    KNURL,
}

/**
 * A round button in a metal bezel in the middle of the key (#608), under its icon: the ring [size] of the
 * face's height in radius (never wider than the face), its [ring] style ([tick] the dial's ticks), and inside
 * it the button, [button] of the ring's radius, lit from its top left [light] to [dark] at its edge.
 */
data class Bezel(
    val light: Int,
    val dark: Int,
    val ring: BezelRing,
    val tick: Int = 0,
    val size: Float = 0.44f,
    val button: Float = 0.6f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A flipped-up safety cover over the key (#608): a lid from the top of the face down to its hinge just above
 * the [Bezel] (a third of the way down without one), from [light] at its edge to [dark] at the hinge, the hinge
 * and two screws at the bottom corners in [metal].
 */
data class FlipCover(
    val light: Int,
    val dark: Int,
    val metal: Int,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws the cap effects of #608 ([Facet], [Bezel], [FlipCover]) for [CapExtras]: the facet on the face,
 * the bezel and the cover over everything. Paths and shaders are made once per face size, so drawing
 * allocates nothing.
 */
internal class MotorCaps(look: CapLook, private val density: Float) {
    private val facet = look.cap<Facet>()
    private val bezel = look.cap<Bezel>()
    private val cover = look.cap<FlipCover>()

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() = facet == null && bezel == null && cover == null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val skirtPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chromePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val innerChromePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hingePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val top = Path()
    private val litFacets = Path()
    private val darkFacets = Path()
    private val ring = Path()
    private val innerRing = Path()
    private val ticks = Path()
    private val knurl = Path()
    private val button = Path()
    private val shine = Path()
    private val lid = Path()
    private val lidEdge = Path()
    private val hinge = Path()
    private val screws = Path()
    private val slots = Path()
    private val oval = RectF()
    private var cx = 0f
    private var cy = 0f
    private var outer = 0f
    private var inner = 0f
    private var buttonR = 0f
    private var litY = 0f
    private var litFrom = 0f
    private var builtW = -1f
    private var builtH = -1f

    /** On [face] (in [box]), under the gloss and rim: the sculpted cap, darkened by [press] (0..1) as a plain face is. */
    fun drawFace(canvas: Canvas, face: Path, box: RectF, press: Float) {
        val f = facet ?: return
        build(box)
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        canvas.drawRect(0f, 0f, box.width(), box.height(), skirtPaint)
        canvas.drawPath(top, topPaint)
        line.strokeWidth = FACET_LINE_DP * density
        line.color = FACET_LIGHT
        canvas.drawPath(litFacets, line)
        line.color = FACET_DARK
        canvas.drawPath(darkFacets, line)
        if (f.lit ushr 24 != 0) {
            canvas.drawRect(0f, litY - LIT_GLOW_DP * density, box.width(), box.height(), glowPaint)
            line.strokeWidth = LIT_LINE_DP * density
            line.color = f.lit
            canvas.drawLine(litFrom, litY, box.width() - litFrom, litY, line)
        }
        val p = press.coerceIn(0f, 1f)
        if (p > 0f) {
            fill.color = ColorUtils.setAlphaComponent(f.skirtBottom, (OPAQUE * KeyLights.PRESS_DARKEN * p).toInt())
            canvas.drawRect(0f, 0f, box.width(), box.height(), fill)
        }
        canvas.restore()
    }

    /** Over everything on [face] (in [box]): the safety cover and the bezel with its button. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        if (bezel == null && cover == null) return
        build(box)
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        bezel?.let { drawBezel(canvas, it) }
        cover?.let { drawCover(canvas, it) }
        canvas.restore()
    }

    private fun drawBezel(canvas: Canvas, b: Bezel) {
        fill.color = BEZEL_SHADOW
        canvas.drawCircle(cx, cy + SHADOW_DROP_DP * density, outer + SHADOW_SPREAD_DP * density, fill)
        canvas.drawPath(ring, chromePaint)
        when (b.ring) {
            BezelRing.TICKS -> {
                fill.color = DIAL
                canvas.drawCircle(cx, cy, inner, fill)
                line.strokeWidth = TICK_DP * density
                line.color = b.tick
                canvas.drawPath(ticks, line)
                canvas.drawPath(innerRing, innerChromePaint)
            }
            BezelRing.KNURL -> {
                line.strokeWidth = KNURL_DP * density
                line.color = KNURL_DARK
                canvas.save()
                canvas.clipPath(ring)
                canvas.drawPath(knurl, line)
                canvas.restore()
                fill.color = DIAL
                canvas.drawCircle(cx, cy, inner, fill)
            }
            BezelRing.CHROME -> {
                fill.color = DIAL
                canvas.drawCircle(cx, cy, inner, fill)
            }
        }
        line.strokeWidth = EDGE_DP * density
        line.color = EDGE
        canvas.drawCircle(cx, cy, outer, line)
        canvas.drawPath(button, buttonPaint)
        fill.color = SHINE
        canvas.drawPath(shine, fill)
        line.color = ColorUtils.blendARGB(b.dark, BLACK, BUTTON_EDGE_DARK)
        canvas.drawCircle(cx, cy, buttonR, line)
    }

    private fun drawCover(canvas: Canvas, c: FlipCover) {
        canvas.drawPath(lid, lidPaint)
        line.strokeWidth = EDGE_DP * density
        line.color = ColorUtils.blendARGB(c.dark, BLACK, LID_EDGE_DARK)
        canvas.drawPath(lid, line)
        line.color = LID_LIGHT
        canvas.drawPath(lidEdge, line)
        canvas.drawPath(hinge, hingePaint)
        line.color = EDGE
        canvas.drawPath(hinge, line)
        canvas.drawPath(screws, hingePaint)
        canvas.drawPath(screws, line)
        canvas.drawPath(slots, line)
    }

    private fun build(box: RectF) {
        val w = box.width()
        val h = box.height()
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f) return
        builtW = w
        builtH = h
        cx = w / 2f
        cy = h / 2f
        facet?.let { buildFacet(it, w, h) }
        bezel?.let { buildBezel(it, w, h) }
        cover?.let { buildCover(it, w, h) }
    }

    private fun buildFacet(f: Facet, w: Float, h: Float) {
        val l = f.sideDp * density
        val t = f.topDp * density
        val r = w - l
        val b = h - f.bottomDp * density
        val corner = max(density, TOP_CORNER * min(r - l, b - t))
        top.reset()
        top.addRoundRect(l, t, r, b, corner, corner, Path.Direction.CW)
        skirtPaint.shader = LinearGradient(0f, 0f, 0f, h, f.skirtTop, f.skirtBottom, Shader.TileMode.CLAMP)
        topPaint.shader = LinearGradient(0f, t, 0f, b, f.faceTop, f.faceBottom, Shader.TileMode.CLAMP)
        // The facet edges, from where the outline's rounded corner is at 45 degrees to the top's corner.
        val k = OUTER_CORNER * min(w, h) * (1f - SQRT_HALF)
        val kt = corner * (1f - SQRT_HALF)
        litFacets.reset()
        litFacets.moveTo(k, k); litFacets.lineTo(l + kt, t + kt)
        litFacets.moveTo(w - k, k); litFacets.lineTo(r - kt, t + kt)
        darkFacets.reset()
        darkFacets.moveTo(k, h - k); darkFacets.lineTo(l + kt, b - kt)
        darkFacets.moveTo(w - k, h - k); darkFacets.lineTo(r - kt, b - kt)
        litY = h - LIT_INSET_DP * density
        litFrom = OUTER_CORNER * min(w, h)
        if (f.lit ushr 24 != 0) {
            glowPaint.shader = LinearGradient(0f, h, 0f, litY - LIT_GLOW_DP * density,
                ColorUtils.setAlphaComponent(f.lit, LIT_GLOW_ALPHA), f.lit and RGB, Shader.TileMode.CLAMP)
        }
    }

    private fun buildBezel(b: Bezel, w: Float, h: Float) {
        outer = min(h * b.size, w * MAX_WIDTH_SHARE)
        inner = outer * when (b.ring) {
            BezelRing.TICKS -> TICKS_INNER
            BezelRing.KNURL -> KNURL_INNER
            BezelRing.CHROME -> CHROME_INNER
        }
        buttonR = outer * b.button
        ring.reset()
        ring.fillType = Path.FillType.EVEN_ODD
        ring.addCircle(cx, cy, outer, Path.Direction.CW)
        ring.addCircle(cx, cy, inner, Path.Direction.CW)
        chromePaint.shader = chrome(cx - outer, cy - outer, cx + outer, cy + outer)
        ticks.reset()
        innerRing.reset()
        knurl.reset()
        when (b.ring) {
            BezelRing.TICKS -> {
                val step = (2 * PI / TICKS).toFloat()
                for (i in 0 until TICKS) {
                    val a = i * step
                    ticks.moveTo(cx + cos(a) * outer * TICK_FROM, cy + sin(a) * outer * TICK_FROM)
                    ticks.lineTo(cx + cos(a) * outer * TICK_TO, cy + sin(a) * outer * TICK_TO)
                }
                innerRing.fillType = Path.FillType.EVEN_ODD
                innerRing.addCircle(cx, cy, buttonR + outer * INNER_RING, Path.Direction.CW)
                innerRing.addCircle(cx, cy, buttonR, Path.Direction.CW)
                innerChromePaint.shader = chrome(cx - buttonR, cy - buttonR, cx + buttonR, cy + buttonR)
            }
            BezelRing.KNURL -> {
                // Two families of fine diagonal grooves across the ring's box; the ring clips them.
                val step = KNURL_STEP_DP * density
                var d = -2f * outer
                while (d <= 2f * outer) {
                    knurl.moveTo(cx + d - outer, cy - outer); knurl.lineTo(cx + d + outer, cy + outer)
                    knurl.moveTo(cx + d + outer, cy - outer); knurl.lineTo(cx + d - outer, cy + outer)
                    d += step
                }
            }
            BezelRing.CHROME -> Unit
        }
        button.reset()
        button.addCircle(cx, cy, buttonR, Path.Direction.CW)
        buttonPaint.shader = RadialGradient(cx - buttonR * LIGHT_AT, cy - buttonR * LIGHT_AT, buttonR * LIGHT_REACH,
            intArrayOf(b.light, b.light, b.dark), floatArrayOf(0f, LIGHT_CORE, 1f), Shader.TileMode.CLAMP)
        // A soft reflection across the button's top.
        shine.reset()
        oval.set(cx - buttonR * SHINE_W, cy - buttonR * SHINE_TOP, cx + buttonR * SHINE_W, cy - buttonR * SHINE_BOTTOM)
        shine.addOval(oval, Path.Direction.CW)
    }

    private fun buildCover(c: FlipCover, w: Float, h: Float) {
        val short = min(w, h)
        val hingeY = if (bezel != null) cy - outer - HINGE_GAP_DP * density else h * HINGE_SHARE
        val topY = LID_TOP_DP * density
        // Kept in from the corners, which an angled outline cuts away.
        val topIn = max(w * LID_TOP_IN, short * CORNER_KEEP)
        val footIn = max(w * LID_FOOT_IN, topIn + short * LID_TAPER)
        lid.reset()
        lid.moveTo(topIn, topY)
        lid.lineTo(w - topIn, topY)
        lid.lineTo(w - footIn, hingeY)
        lid.lineTo(footIn, hingeY)
        lid.close()
        lidPaint.shader = LinearGradient(0f, topY, 0f, hingeY, c.light, c.dark, Shader.TileMode.CLAMP)
        lidEdge.reset()
        val edgeY = topY + LID_EDGE_DP * density
        lidEdge.moveTo(topIn + LID_EDGE_DP * density, edgeY)
        lidEdge.lineTo(w - topIn - LID_EDGE_DP * density, edgeY)
        hinge.reset()
        val half = HINGE_DP * density / 2f
        hinge.addRoundRect(footIn - half, hingeY - half, w - footIn + half, hingeY + half, half, half, Path.Direction.CW)
        hingePaint.shader = LinearGradient(0f, hingeY - half, 0f, hingeY + half,
            intArrayOf(ColorUtils.blendARGB(c.metal, WHITE, METAL_LIGHT), c.metal, ColorUtils.blendARGB(c.metal, BLACK, METAL_DARK)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        screws.reset()
        slots.reset()
        val inset = short * SCREW_IN
        val r = SCREW_DP * density
        for (x in floatArrayOf(inset, w - inset)) {
            val y = h - inset
            screws.addCircle(x, y, r, Path.Direction.CW)
            slots.moveTo(x - r * SLOT, y + r * SLOT)
            slots.lineTo(x + r * SLOT, y - r * SLOT)
        }
    }

    /** Polished metal across [l], [t] to [r], [b]: light at the top left, dark at the bottom right, a glint between. */
    private fun chrome(l: Float, t: Float, r: Float, b: Float) =
        LinearGradient(l, t, r, b, CHROME, CHROME_STOPS, Shader.TileMode.CLAMP)

    private companion object {
        const val OPAQUE = 0xFF
        const val RGB = 0x00FFFFFF
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val SQRT_HALF = 0.70710677f
        /** The face's corner and the top's, as shares of their shorter sides (the skins' corner). */
        const val OUTER_CORNER = 0.12f
        const val TOP_CORNER = 0.16f
        const val FACET_LINE_DP = 0.6f
        const val FACET_LIGHT = 0x40FFFFFF
        const val FACET_DARK = 0x78000000
        /** The lit edge: how far up from the bottom, how wide, and its glow up the skirt. */
        const val LIT_INSET_DP = 0.9f
        const val LIT_LINE_DP = 1.1f
        const val LIT_GLOW_DP = 3f
        const val LIT_GLOW_ALPHA = 0x70
        /** The bezel's widest share of the face's width, so it stays on a narrow key. */
        const val MAX_WIDTH_SHARE = 0.46f
        /** Where each ring style's inside edge is, in the ring's radius. */
        const val TICKS_INNER = 0.86f
        const val KNURL_INNER = 0.74f
        const val CHROME_INNER = 0.84f
        const val TICKS = 44
        const val TICK_FROM = 0.7f
        const val TICK_TO = 0.82f
        const val TICK_DP = 0.55f
        /** The second ring round a dial's button, in the ring's radius. */
        const val INNER_RING = 0.08f
        const val KNURL_STEP_DP = 1.1f
        const val KNURL_DP = 0.45f
        const val KNURL_DARK = 0x9A202428.toInt()
        const val DIAL = 0xFF101012.toInt()
        const val EDGE = 0xC0202226.toInt()
        const val EDGE_DP = 0.6f
        const val BEZEL_SHADOW = 0x70000000
        const val SHADOW_DROP_DP = 0.8f
        const val SHADOW_SPREAD_DP = 0.8f
        /** The button's light: where it is (in its radius, up and left of the middle), how far it reaches, its core. */
        const val LIGHT_AT = 0.3f
        const val LIGHT_REACH = 1.35f
        const val LIGHT_CORE = 0.25f
        const val BUTTON_EDGE_DARK = 0.35f
        const val SHINE = 0x46FFFFFF
        const val SHINE_W = 0.62f
        const val SHINE_TOP = 0.88f
        const val SHINE_BOTTOM = 0.36f
        /** The cover: the hinge's gap above the bezel, or its place without one; the lid's top and its taper. */
        const val HINGE_GAP_DP = 1.2f
        const val HINGE_SHARE = 0.32f
        const val HINGE_DP = 2.2f
        const val LID_TOP_DP = 0.8f
        const val LID_TOP_IN = 0.1f
        const val LID_FOOT_IN = 0.16f
        const val LID_TAPER = 0.06f
        const val CORNER_KEEP = 0.24f
        const val LID_EDGE_DP = 1.1f
        const val LID_LIGHT = 0x70FFFFFF
        const val LID_EDGE_DARK = 0.4f
        const val METAL_LIGHT = 0.6f
        const val METAL_DARK = 0.4f
        const val SCREW_IN = 0.17f
        const val SCREW_DP = 1.4f
        const val SLOT = 0.6f
        val CHROME = intArrayOf(0xFFF6F8FC.toInt(), 0xFFAEB4BE.toInt(), 0xFF4E545E.toInt(), 0xFFC8CCD4.toInt(), 0xFF6A707A.toInt())
        val CHROME_STOPS = floatArrayOf(0f, 0.3f, 0.55f, 0.75f, 1f)
    }
}
