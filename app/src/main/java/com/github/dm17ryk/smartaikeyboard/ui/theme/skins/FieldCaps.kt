package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.pow

/**
 * Sand settled on the face (#609): a haze of [ink] (ARGB, its alpha the haze at the face's foot) rising from the
 * bottom to [from] of the way down the face, thinning as [power] bends it (more than 1: it hugs the foot), and
 * [grains] specks of [grain], [grainDp] across give or take, most of them low on the face where the dust lies.
 * The key's own, by its seed.
 */
data class Dust(
    val ink: Int,
    val grain: Int,
    val from: Float = 0.5f,
    val power: Float = 2f,
    val grains: Int = 40,
    val grainDp: Float = 0.6f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect {
    /** The haze's alpha (0..255) at [y] of the way down the face (0 its top, 1 its foot). */
    fun hazeAt(y: Float): Int {
        val t = ((y - from) / (1f - from).coerceAtLeast(MIN_SPAN)).coerceIn(0f, 1f)
        return ((ink ushr 24) * t.pow(power.coerceAtLeast(MIN_POWER))).toInt()
    }

    private companion object {
        const val MIN_SPAN = 0.01f
        const val MIN_POWER = 0.1f
    }
}

/**
 * Draws the cap effects of #609 ([Dust]) on the face, under the legend, for [CapExtras]. The haze's shader and
 * the grains' path are made once per face size, so drawing allocates nothing.
 */
internal class FieldCaps(look: CapLook, private val density: Float) {
    private val dust = look.cap<Dust>()
    private val seed = look.seed

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() = dust == null

    private val haze = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grains = Path()
    private var builtW = -1f
    private var builtH = -1f

    /** On the face: the haze rising from its foot and the grains over it. */
    fun drawFace(canvas: Canvas, face: Path, box: RectF) {
        val d = dust ?: return
        build(d, box.width(), box.height())
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        canvas.drawRect(0f, d.from * box.height(), box.width(), box.height(), haze)
        canvas.drawPath(grains, grainPaint)
        canvas.restore()
    }

    private fun build(d: Dust, w: Float, h: Float) {
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f) return
        builtW = w
        builtH = h
        val colors = IntArray(HAZE_STOPS) { i ->
            val y = d.from + (1f - d.from) * i / (HAZE_STOPS - 1f)
            ColorUtils.setAlphaComponent(d.ink, d.hazeAt(y))
        }
        haze.shader = LinearGradient(0f, d.from * h, 0f, h, colors, null, Shader.TileMode.CLAMP)
        grainPaint.color = d.grain
        grains.reset()
        val rng = SeededRandom(seed * 37 + SALT)
        val r = d.grainDp * density / 2f
        repeat(d.grains) {
            val x = rng.next() * w
            // Most grains lie low, where the dust is; a few anywhere on the face.
            val y = if (rng.next() < LOOSE) rng.next() * h else h - (1f - d.from) * h * rng.next().pow(LOW)
            grains.addCircle(x, y, r * (GRAIN_MIN + (1f - GRAIN_MIN) * rng.next()), Path.Direction.CW)
        }
    }

    private companion object {
        const val SALT = 609
        const val HAZE_STOPS = 8
        /** The share of the grains anywhere on the face, and how hard the rest hug its foot. */
        const val LOOSE = 0.25f
        const val LOW = 2f
        const val GRAIN_MIN = 0.4f
    }
}
