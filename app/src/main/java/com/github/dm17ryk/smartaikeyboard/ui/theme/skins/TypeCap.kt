package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The metal of a typewriter cap's ring (#522): a blend from its top to its bottom through five colors, at 0,
 * [at1], 0.55, 0.8 and 1 of the ring's height, as the mockups' polished metal: bright on top, dark in the
 * middle, a second light lower down and dark again at the foot.
 */
data class RingMetal(val c0: Int, val c1: Int, val c2: Int, val c3: Int, val c4: Int, val at1: Float = 0.3f) {
    /** The metal [t] (0..1) of the way down the ring. */
    fun at(t: Float): Int {
        val stops = floatArrayOf(0f, at1, MID, LOW_LIGHT, 1f)
        val colors = intArrayOf(c0, c1, c2, c3, c4)
        val k = t.coerceIn(0f, 1f)
        var i = 0
        while (i < stops.size - 2 && k > stops[i + 1]) i++
        return ColorUtils.blendARGB(colors[i], colors[i + 1], (k - stops[i]) / (stops[i + 1] - stops[i]))
    }

    companion object {
        private const val MID = 0.55f
        private const val LOW_LIGHT = 0.8f

        val BRASS = RingMetal(0xFFFAE296.toInt(), 0xFFD4A84C.toInt(), 0xFF966C28.toInt(), 0xFFCCA046.toInt(), 0xFF78541E.toInt(), at1 = 0.35f)
        val GOLD = RingMetal(0xFFFFECA0.toInt(), 0xFFE2B648.toInt(), 0xFFA0741E.toInt(), 0xFFE8BE54.toInt(), 0xFF825C16.toInt())
        val CHROME = RingMetal(0xFFFAFAFC.toInt(), 0xFFC4C6CC.toInt(), 0xFF6E7078.toInt(), 0xFFD2D4DA.toInt(), 0xFF5A5C62.toInt())
        val ROSE = RingMetal(0xFFFFD6BE.toInt(), 0xFFDE9678.toInt(), 0xFF96543E.toInt(), 0xFFE29C7E.toInt(), 0xFF784232.toInt())
    }
}

/**
 * Draws a [CapEffect.TypeCap] (#522) for a key in [palette]: lays the cap out in the key's bounds and paints
 * its shadow, stem, ring and top. [seed] picks the key's own part of the paper's grain. Shaders are made once
 * and follow the cap by their matrices, so a press allocates nothing.
 */
internal class TypeCapPainter(
    private val cap: CapEffect.TypeCap,
    private val palette: KeyPalette,
    private val density: Float,
    seed: Int,
) {
    /** The corner radius of the cap's outside and of its top, as last laid out. */
    var capRadius = 0f
        private set
    var faceRadius = 0f
        private set

    /** The size the ring, stem and shadow are measured against: a round cap's width, a little more than a plate's height. */
    private var unit = 0f
    /** The cap's top at rest, where its shadow stays. */
    private var restTop = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(ringBitmap(cap.ring), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        if (cap.faceBottom != 0) {
            shader = LinearGradient(0f, 0f, 0f, 1f, palette.top, cap.faceBottom, Shader.TileMode.CLAMP)
        } else {
            color = palette.top
        }
    }
    private val grainPaint: Paint? = cap.grain.takeIf { it ushr 24 != 0 }?.let { ink ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = FaceTextures.shader(CapEffect.Texture(ink, GRAIN_DP, 1f), density) }
    }
    /** Where this key's part of the grain starts: its own, from its seed. */
    private val grainAt: Pair<Float, Float> = SeededRandom(seed * 31 + 522).let { r -> r.next() to r.next() }
    private val domePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(cap.dome, cap.dome, clear(cap.dome)), floatArrayOf(0f, DOME_SOFT, 1f), Shader.TileMode.CLAMP)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // A soft disc: full until two blurs inside the edge, half at the edge, gone two blurs past it.
        val inner = (1f - 2f * SHADOW_BLUR / ROUND_HALF) / (1f + 2f * SHADOW_BLUR / ROUND_HALF)
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(cap.shadow, cap.shadow, clear(cap.shadow)), floatArrayOf(0f, inner, 1f), Shader.TileMode.CLAMP)
    }
    private val local = Matrix()
    private val rect = RectF()

    /**
     * Lays the cap out in [b] pressed [press] (0 up, 1 down): [outCap] is the outside of the ring, [outFace]
     * the top inside it. Returns where the stem stands on the deck.
     */
    fun layout(b: Rect, press: Float, outCap: RectF, outFace: RectF): Float {
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val capW: Float
        val capH: Float
        val ring: Float
        if (cap.plate) {
            capH = h * CapEffect.TypeCap.PLATE_SHARE
            capW = (w - 2f * PLATE_SIDE_DP * density).coerceAtLeast(capH * 0.5f)
            unit = capH / PLATE_UNIT
            capRadius = if (cap.pill) capH / 2f else capH * PLATE_CORNER
            ring = capH * PLATE_RING
        } else {
            capH = min(w * ROUND_FILL, h * ROUND_FILL / (1f + STEM))
            capW = capH
            unit = capH
            capRadius = capH / 2f
            ring = capH * ROUND_RING
        }
        val stem = unit * STEM
        // The cap in the middle of its key, as the mockups draw it; moved up when its stem would stick out.
        restTop = min(b.exactCenterY() - capH / 2f, b.bottom - capH - stem).coerceAtLeast(b.top.toFloat())
        val sink = stem * TRAVEL * press.coerceAtLeast(-0.3f)
        val cx = b.exactCenterX()
        outCap.set(cx - capW / 2f, restTop + sink, cx + capW / 2f, restTop + sink + capH)
        outFace.set(outCap)
        outFace.inset(ring, ring)
        faceRadius = max(0f, capRadius - ring)
        return restTop + capH + stem
    }

    /** Paints the cap laid out by [layout] as [capRect], [face] and [foot], pressed [press] (0..1). */
    fun draw(canvas: Canvas, capRect: RectF, face: RectF, foot: Float, press: Float) {
        drawShadow(canvas, capRect, press)
        // The stem: the cap's outline run down to the deck, so only its foot shows under the ring.
        fill.shader = null
        fill.color = cap.stem
        rect.set(capRect.left, capRect.top, capRect.right, max(foot, capRect.bottom))
        canvas.drawRoundRect(rect, capRadius, capRadius, fill)

        local.setScale(1f, capRect.height() / RING_PX)
        local.postTranslate(capRect.left, capRect.top)
        ringPaint.shader.setLocalMatrix(local)
        canvas.drawRoundRect(capRect, capRadius, capRadius, ringPaint)

        drawFace(canvas, face, press)
    }

    private fun drawFace(canvas: Canvas, face: RectF, press: Float) {
        val r = faceRadius
        facePaint.shader?.let { s ->
            local.setScale(1f, face.height())
            local.postTranslate(0f, face.top)
            s.setLocalMatrix(local)
        }
        canvas.drawRoundRect(face, r, r, facePaint)
        grainPaint?.let { p ->
            local.setTranslate(face.left - grainAt.first * FaceTextures.TILE, face.top - grainAt.second * FaceTextures.TILE)
            p.shader.setLocalMatrix(local)
            canvas.drawRoundRect(face, r, r, p)
        }
        if (press > 0f) {
            // Pressed: the top darkens toward the palette's side, as every key's face does.
            fill.shader = null
            fill.color = ColorUtils.setAlphaComponent(palette.side, (KeyLights.PRESS_DARKEN * press * 255).toInt().coerceIn(0, 255))
            canvas.drawRoundRect(face, r, r, fill)
        }
        if (!cap.plate && cap.dome ushr 24 != 0) {
            // The dome's soft light on the upper part of the top.
            val fw = face.width()
            val fh = face.height()
            val left = face.left + fw * DOME_SIDE
            val right = face.right - fw * DOME_SIDE
            val top = face.top + fh * DOME_TOP
            val bottom = face.top + min(fw, fh) * DOME_BOTTOM
            canvas.save()
            canvas.translate((left + right) / 2f, (top + bottom) / 2f)
            canvas.scale((right - left) / 2f, (bottom - top) / 2f)
            canvas.drawCircle(0f, 0f, 1f, domePaint)
            canvas.restore()
        }
        if (cap.innerLine ushr 24 != 0) {
            // A thin dark edge just inside the ring, where the top sinks into it.
            val lw = max(density * 0.5f, unit * INNER_LINE)
            line.strokeWidth = lw
            line.color = cap.innerLine
            rect.set(face)
            rect.inset(lw / 2f, lw / 2f)
            val lr = max(0f, r - lw / 2f)
            canvas.drawRoundRect(rect, lr, lr, line)
        }
    }

    /** The soft shadow the cap throws on the deck below it, from where it stands at rest. */
    private fun drawShadow(canvas: Canvas, capRect: RectF, press: Float) {
        if (cap.shadow ushr 24 == 0) return
        val strength = 1f - press.coerceIn(0f, 1f) * 0.4f
        val dy = unit * SHADOW_DY
        val blur = unit * SHADOW_BLUR
        if (!cap.plate) {
            val reach = capRect.width() / 2f + 2f * blur
            shadowPaint.alpha = (strength * 255).toInt()
            canvas.save()
            canvas.translate(capRect.centerX(), restTop + capRect.height() / 2f + dy)
            canvas.scale(reach, reach)
            canvas.drawCircle(0f, 0f, 1f, shadowPaint)
            canvas.restore()
            return
        }
        // A plate: a few rounded rectangles, each a little smaller and adding to the ones under it.
        val a = (cap.shadow ushr 24) / 255f * strength
        val each = 1f - (1f - a).pow(1f / SHADOW_LAYERS)
        fill.shader = null
        fill.color = ColorUtils.setAlphaComponent(cap.shadow, (each * 255).toInt().coerceIn(0, 255))
        for (i in 0 until SHADOW_LAYERS) {
            val grow = 2f * blur * (1f - 2f * (i + 0.5f) / SHADOW_LAYERS)
            rect.set(capRect.left - grow, restTop + dy - grow, capRect.right + grow, restTop + capRect.height() + dy + grow)
            val rr = max(0f, capRadius + grow)
            canvas.drawRoundRect(rect, rr, rr, fill)
        }
    }

    companion object {
        /** A round cap's width, as a share of its key's (or of its height less the stem, on a short key). */
        const val ROUND_FILL = 0.98f
        /** A round cap's ring, as a share of the cap's width. */
        const val ROUND_RING = 0.11f
        /** A plate's ring and corner radius, as shares of its height. */
        const val PLATE_RING = 0.104f
        const val PLATE_CORNER = 0.117f
        /** A plate is this share of the round caps' width tall, which its ring, stem and shadow are measured against. */
        const val PLATE_UNIT = 0.9f
        /** Room either side of a plate in its key, dp. */
        const val PLATE_SIDE_DP = 0.75f
        /** The stem's height, the shadow's drop and its blur, as shares of the cap's width. */
        const val STEM = 0.07f
        const val SHADOW_DY = 0.13f
        const val SHADOW_BLUR = 0.047f
        /** Share of the stem a pressed cap sinks. */
        const val TRAVEL = 0.7f
        /** The inner line's width, as a share of the cap's width. */
        const val INNER_LINE = 0.013f
        /** The dome's light: in from the sides, from the top and down to, as shares of the top. */
        const val DOME_SIDE = 0.16f
        const val DOME_TOP = 0.06f
        const val DOME_BOTTOM = 0.42f
        /** The dome's light fades over its outer part, from this share of its radius. */
        const val DOME_SOFT = 0.8f
        /** The paper's grain size, dp. */
        const val GRAIN_DP = 0.8f
        private const val SHADOW_LAYERS = 4
        private const val ROUND_HALF = 0.5f
        private const val RING_PX = 64

        private val rings = HashMap<RingMetal, Bitmap>()

        /** A one pixel wide column of [metal], top to bottom: made once per metal and shared by every key. */
        @Synchronized
        fun ringBitmap(metal: RingMetal): Bitmap = rings.getOrPut(metal) {
            val px = IntArray(RING_PX) { y -> metal.at((y + 0.5f) / RING_PX) }
            Bitmap.createBitmap(px, 1, RING_PX, Bitmap.Config.ARGB_8888)
        }

        private fun clear(color: Int) = ColorUtils.setAlphaComponent(color, 0)
    }
}
