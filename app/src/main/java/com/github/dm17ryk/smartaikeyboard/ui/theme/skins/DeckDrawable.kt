package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * A skin's deck behind the keys (#494): [DeckLook] rendered once per size into a bitmap, which is kept
 * (see [cache]): a rebuilt keyboard, a settings preview of the same size and every frame draw that bitmap.
 */
class DeckDrawable(private val look: DeckLook, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var image: Bitmap? = null

    override fun onBoundsChange(bounds: Rect) {
        image = null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        if (DeckTextures.isFlat(look)) { canvas.drawColor(look.top); return }
        val bmp = image ?: bitmapFor(look, b.width(), b.height(), density).also { image = it }
        canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private data class Key(val look: DeckLook, val w: Int, val h: Int, val density: Float)

    companion object {
        /** The keyboard, a landscape keyboard and a preview: kept, the rest made again when needed. */
        private const val KEEP = 3

        private val cache = object : LinkedHashMap<Key, Bitmap>(KEEP, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Bitmap>?) = size > KEEP
        }

        /** How many deck images were rendered: a redraw of the same size must not render again. */
        @VisibleForTesting
        @Volatile
        var renders = 0
            private set

        @Synchronized
        private fun bitmapFor(look: DeckLook, w: Int, h: Int, density: Float): Bitmap =
            cache.getOrPut(Key(look, w, h, density)) {
                renders++
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.setPixels(DeckTextures.render(look, w, h, density), 0, w, 0, 0, w, h)
                look.frame?.let { DeckFrames.draw(Canvas(bmp), it, w.toFloat(), h.toFloat(), density) }
                bmp
            }
    }
}

/** Draws a [DeckFrame] round a deck of [w] x [h] px, once, into the deck's image. */
internal object DeckFrames {
    fun draw(canvas: Canvas, f: DeckFrame, w: Float, h: Float, density: Float) {
        if (f.style == FrameStyle.HUD) { DeckExtras.drawHud(canvas, f, w, h, density); return }
        val path = path(f, w, h, density)
        if (f.fill ushr 24 != 0 && f.style != FrameStyle.BRACKETS) {
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = f.fill })
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        }
        if (f.glowDp > 0f) {
            for (i in GLOW_STEPS downTo 1) {
                stroke.strokeWidth = (f.widthDp + f.glowDp * 2f * i / GLOW_STEPS) * density
                stroke.color = ColorUtils.setAlphaComponent(f.color, ((f.color ushr 24) * GLOW_ALPHA * (GLOW_STEPS + 1 - i) / GLOW_STEPS).toInt())
                canvas.drawPath(path, stroke)
            }
        }
        stroke.strokeWidth = f.widthDp * density
        stroke.color = f.color
        canvas.drawPath(path, stroke)
    }

    private fun path(f: DeckFrame, w: Float, h: Float, density: Float): Path {
        val i = f.insetDp * density + f.widthDp * density / 2f
        val l = i; val t = i; val r = w - i; val b = h - i
        val c = min(CORNER_DP * density, min(r - l, b - t) / 4f)
        val p = Path()
        when (f.style) {
            FrameStyle.LINE -> p.addRoundRect(l, t, r, b, c / 2f, c / 2f, Path.Direction.CW)
            FrameStyle.CHAMFER, FrameStyle.HUD -> {
                p.moveTo(l + c, t); p.lineTo(r - c, t); p.lineTo(r, t + c); p.lineTo(r, b - c)
                p.lineTo(r - c, b); p.lineTo(l + c, b); p.lineTo(l, b - c); p.lineTo(l, t + c); p.close()
            }
            FrameStyle.NOTCHED -> {
                // Chamfered, with a shallow notch in the middle of the top and bottom edges.
                val n = (r - l) * NOTCH_SHARE
                val mid = (l + r) / 2f
                p.moveTo(l + c, t); p.lineTo(mid - n, t); p.lineTo(mid - n + c / 2f, t + c / 2f); p.lineTo(mid + n - c / 2f, t + c / 2f)
                p.lineTo(mid + n, t); p.lineTo(r - c, t); p.lineTo(r, t + c); p.lineTo(r, b - c); p.lineTo(r - c, b)
                p.lineTo(mid + n, b); p.lineTo(mid + n - c / 2f, b - c / 2f); p.lineTo(mid - n + c / 2f, b - c / 2f)
                p.lineTo(mid - n, b); p.lineTo(l + c, b); p.lineTo(l, b - c); p.lineTo(l, t + c); p.close()
            }
            FrameStyle.BRACKETS -> {
                val a = c * BRACKET_ARM
                p.moveTo(l, t + a); p.lineTo(l, t); p.lineTo(l + a, t)
                p.moveTo(r - a, t); p.lineTo(r, t); p.lineTo(r, t + a)
                p.moveTo(r, b - a); p.lineTo(r, b); p.lineTo(r - a, b)
                p.moveTo(l + a, b); p.lineTo(l, b); p.lineTo(l, b - a)
            }
            FrameStyle.WAVY -> {
                val amp = c / 3f
                val steps = WAVE_STEPS
                fun wave(k: Int) = sin(k * WAVE_TURNS * 2 * PI / steps).toFloat() * amp
                p.moveTo(l, t)
                for (k in 1..steps) p.lineTo(l + (r - l) * k / steps, t + wave(k))
                for (k in 1..steps) p.lineTo(r + wave(k), t + (b - t) * k / steps)
                for (k in 1..steps) p.lineTo(r - (r - l) * k / steps, b + wave(k))
                for (k in 1..steps) p.lineTo(l + wave(k), b - (b - t) * k / steps)
                p.close()
            }
        }
        return p
    }

    private const val CORNER_DP = 10f
    private const val NOTCH_SHARE = 0.12f
    private const val BRACKET_ARM = 2.5f
    private const val WAVE_STEPS = 48
    private const val WAVE_TURNS = 6
    private const val GLOW_STEPS = 3
    private const val GLOW_ALPHA = 0.18f
}
