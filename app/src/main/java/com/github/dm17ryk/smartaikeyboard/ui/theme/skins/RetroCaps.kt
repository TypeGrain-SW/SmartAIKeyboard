package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.min

/**
 * A small oval escutcheon on the face (#610): a plate shaded from [light] at its top to [dark] at its foot with
 * a keyhole of [hole] in it, its middle [x] of the way across the face and [height] of the face tall. It sits
 * beside the legend, not under it.
 */
data class Keyhole(
    val light: Int,
    val dark: Int,
    val hole: Int,
    val x: Float = 0.2f,
    val height: Float = 0.44f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A ribbon bow tied on the face's top edge (#610): two loops, a knot and two tails, shaded from [light] to
 * [dark], [sizeDp] across, its knot [y] of the face down from the top.
 */
data class Bow(
    val light: Int,
    val dark: Int,
    val sizeDp: Float = 12f,
    val y: Float = 0.16f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/** A diagonal glare of [color] across the face's top-left corner (#610), [widthDp] wide: a printed shine. */
data class Streak(
    val color: Int,
    val widthDp: Float = 2.2f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws the cap effects of #610 ([Keyhole], [Bow], [Streak]) over the face for [CapExtras]. Their paths and
 * shaders are made once per face size, so drawing allocates nothing.
 */
internal class RetroCaps(look: CapLook, private val density: Float) {
    private val keyhole = look.cap<Keyhole>()
    private val bow = look.cap<Bow>()
    private val streak = look.cap<Streak>()

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() = keyhole == null && bow == null && streak == null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plate = Path()
    private val hole = Path()
    private val ribbon = Path()
    private val loopsInside = Path()
    private val knot = Path()
    private val glare = Path()
    private val oval = RectF()
    private var builtW = -1f
    private var builtH = -1f

    /** Over the face: the glare (clipped to the face), the escutcheon and the bow. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        if (isEmpty) return
        build(box)
        if (streak != null) {
            canvas.save()
            canvas.clipPath(face)
            canvas.translate(box.left, box.top)
            canvas.drawPath(glare, streakPaint)
            canvas.restore()
        }
        canvas.save()
        canvas.translate(box.left, box.top)
        keyhole?.let { k ->
            canvas.drawPath(plate, platePaint)
            line.color = k.dark
            line.strokeWidth = PLATE_LINE * density
            canvas.drawPath(plate, line)
            fill.color = k.hole
            canvas.drawPath(hole, fill)
        }
        bow?.let { b ->
            canvas.drawPath(ribbon, ribbonPaint)
            fill.color = (b.dark and 0x00FFFFFF) or (LOOP_SHADE shl 24)
            canvas.drawPath(loopsInside, fill)
            canvas.drawPath(knot, ribbonPaint)
            line.color = b.dark
            line.strokeWidth = RIBBON_LINE * density
            canvas.drawPath(ribbon, line)
            canvas.drawPath(knot, line)
        }
        canvas.restore()
    }

    private fun build(box: RectF) {
        val w = box.width()
        val h = box.height()
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f) return
        builtW = w
        builtH = h
        keyhole?.let { buildKeyhole(it, w, h) }
        bow?.let { buildBow(it, w, h) }
        streak?.let { buildStreak(it, w, h) }
    }

    private fun buildKeyhole(k: Keyhole, w: Float, h: Float) {
        val ry = h * k.height / 2f
        val rx = ry * PLATE_ASPECT
        val cx = w * k.x
        val cy = h / 2f
        oval.set(cx - rx, cy - ry, cx + rx, cy + ry)
        plate.reset()
        plate.addOval(oval, Path.Direction.CW)
        platePaint.shader = LinearGradient(0f, cy - ry, 0f, cy + ry, k.light, k.dark, Shader.TileMode.CLAMP)
        hole.reset()
        val headY = cy - ry * HOLE_HEAD_Y
        hole.addCircle(cx, headY, rx * HOLE_HEAD, Path.Direction.CW)
        hole.moveTo(cx - rx * HOLE_NECK, headY)
        hole.lineTo(cx - rx * HOLE_FOOT, cy + ry * HOLE_FOOT_Y)
        hole.lineTo(cx + rx * HOLE_FOOT, cy + ry * HOLE_FOOT_Y)
        hole.lineTo(cx + rx * HOLE_NECK, headY)
        hole.close()
    }

    /** The bow in units of its half-size [s] round its knot: loops out to the sides, tails down and out. */
    private fun buildBow(b: Bow, w: Float, h: Float) {
        val s = min(b.sizeDp * density, w * BOW_MAX) / 2f
        val cx = w / 2f
        val cy = h * b.y
        ribbon.reset()
        loopsInside.reset()
        for (side in SIDES) {
            // A loop: from the knot out and up, round, and back in under it.
            ribbon.moveTo(cx, cy)
            ribbon.cubicTo(cx + side * s * 0.55f, cy - s * 0.95f, cx + side * s * 1.15f, cy - s * 0.55f, cx + side * s * 0.95f, cy + s * 0.05f)
            ribbon.cubicTo(cx + side * s * 0.8f, cy + s * 0.45f, cx + side * s * 0.35f, cy + s * 0.3f, cx, cy)
            ribbon.close()
            loopsInside.addOval(
                min(cx + side * s * 0.3f, cx + side * s * 0.72f), cy - s * 0.32f,
                maxOf(cx + side * s * 0.3f, cx + side * s * 0.72f), cy + s * 0.08f, Path.Direction.CW,
            )
            // A tail: down and out from the knot, its end cut in a notch.
            ribbon.moveTo(cx - side * s * 0.08f, cy + s * 0.1f)
            ribbon.lineTo(cx + side * s * 0.42f, cy + s * 1.05f)
            ribbon.lineTo(cx + side * s * 0.5f, cy + s * 0.82f)
            ribbon.lineTo(cx + side * s * 0.72f, cy + s * 0.92f)
            ribbon.lineTo(cx + side * s * 0.22f, cy + s * 0.05f)
            ribbon.close()
        }
        knot.reset()
        oval.set(cx - s * 0.24f, cy - s * 0.22f, cx + s * 0.24f, cy + s * 0.22f)
        knot.addRoundRect(oval, s * 0.12f, s * 0.12f, Path.Direction.CW)
        ribbonPaint.shader = LinearGradient(0f, cy - s, 0f, cy + s, b.light, b.dark, Shader.TileMode.CLAMP)
    }

    private fun buildStreak(st: Streak, w: Float, h: Float) {
        val inset = STREAK_INSET * density
        val reach = min(w, h) * STREAK_REACH
        val t = st.widthDp * density
        glare.reset()
        glare.moveTo(inset, inset + reach)
        glare.lineTo(inset + reach, inset)
        glare.lineTo(inset + reach + t, inset)
        glare.lineTo(inset, inset + reach + t)
        glare.close()
        streakPaint.shader = LinearGradient(inset, inset, inset + reach, inset + reach,
            st.color, st.color and 0x00FFFFFF, Shader.TileMode.CLAMP)
    }

    private companion object {
        val SIDES = floatArrayOf(-1f, 1f)
        const val PLATE_ASPECT = 0.65f
        const val PLATE_LINE = 0.6f
        const val HOLE_HEAD = 0.3f
        const val HOLE_HEAD_Y = 0.22f
        const val HOLE_NECK = 0.12f
        const val HOLE_FOOT = 0.22f
        const val HOLE_FOOT_Y = 0.5f
        const val RIBBON_LINE = 0.45f
        /** How dark a loop's opening is (0..255). */
        const val LOOP_SHADE = 0x8C
        /** The widest a bow is, as a share of the face's width. */
        const val BOW_MAX = 0.5f
        const val STREAK_INSET = 2f
        const val STREAK_REACH = 0.42f
    }
}
