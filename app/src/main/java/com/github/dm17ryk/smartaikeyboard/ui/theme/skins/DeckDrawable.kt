package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.theme.PicturedGround
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * A skin's deck behind the keys (#494): [DeckLook] rendered once per size into a bitmap, which is kept
 * (see [cache]): a rebuilt keyboard, a settings preview of the same size and every frame draw that bitmap.
 *
 * [inBackground] (the settings preview, #622): a deck not rendered yet for its size is rendered off the main
 * thread, which took a third of a second there at a keyboard's size; its colors, top to bottom, stand in until
 * it is ready. Only the newest request is rendered: a render asked for before it (an older size while the
 * height is dragged, or the deck of a skin picked before) is skipped, and an image for an older size is not shown.
 * The preview draws one such deck at a time.
 */
class DeckDrawable(
    private val look: DeckLook,
    private val density: Float,
    private val inBackground: Boolean = false,
) : Drawable(), PicturedGround {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var image: Bitmap? = null
    /** The render this drawable waits for off the main thread; null when none. Only its image is shown. */
    private var awaited: Request? = null
    /** The colors standing in while the image is rendered; its gradient is made once per size. */
    private val standIn = Paint()

    /** The image drawn now; null while it is being rendered (or before the first draw). */
    @VisibleForTesting
    internal val shown: Bitmap? get() = image

    override fun onBoundsChange(bounds: Rect) {
        image = null
        standIn.shader = null
        // An image on its way for another size must not be shown at this one.
        awaited?.key?.let { if (it.w != bounds.width() || it.h != bounds.height()) awaited = null }
    }

    /** The deck's image, asked for if there is none yet; null for a flat deck and while it is being rendered. */
    override val picture: Bitmap?
        get() = if (bounds.isEmpty || DeckTextures.isFlat(look)) null
        else image ?: imageFor(Key(look, bounds.width(), bounds.height(), density))?.also { image = it }

    override val plainEdge: Int get() = if (DeckTextures.isFlat(look)) look.top else look.bottom

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        if (DeckTextures.isFlat(look)) { canvas.drawColor(look.top); return }
        val bmp = picture
        if (bmp == null) {
            if (standIn.shader == null) {
                standIn.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), look.top, look.bottom, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(b, standIn)
            return
        }
        canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), paint)
    }

    /** The image for [key]: rendered now, or kept; null while it is rendered off the main thread. */
    private fun imageFor(key: Key): Bitmap? {
        if (!inBackground) return bitmapFor(key)
        cached(key)?.let { awaited = null; return it }
        if (awaited?.key != key) {
            val request = Request(key)
            awaited = request
            newest = request
            worker.execute {
                // A newer request came while this one waited: this image would not be shown.
                if (newest !== request) {
                    main.post { dropped(request) }
                    return@execute
                }
                val bmp = bitmapFor(key)
                main.post { arrived(request, bmp) }
            }
            // A worker that ran it at once (the screenshot tests') kept it already.
            cached(key)?.let { awaited = null; return it }
        }
        return null
    }

    /**
     * An image rendered off the main thread: shown if it is still the render awaited. Requests are compared, not
     * sizes: an earlier request for the same size (asked for again after another size) is not the one awaited.
     */
    private fun arrived(request: Request, bmp: Bitmap) {
        if (request !== awaited) return
        awaited = null
        image = bmp
        invalidateSelf()
    }

    /** A render skipped for a newer one: if it was the one awaited, the next draw asks again. */
    private fun dropped(request: Request) {
        if (request === awaited) awaited = null
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; standIn.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; standIn.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private data class Key(val look: DeckLook, val w: Int, val h: Int, val density: Float)

    /** One render asked for off the main thread: told apart from others by identity, not by its [key]. */
    private class Request(val key: Key)

    companion object {
        /** The keyboard, a landscape keyboard and a preview: kept, the rest made again when needed. */
        private const val KEEP = 3

        private val cache = object : LinkedHashMap<Key, Bitmap>(KEEP, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Bitmap>?) = size > KEEP
        }

        /** Renders the decks of [inBackground] drawables, one at a time. */
        @VisibleForTesting
        internal var worker: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "deck").apply { isDaemon = true } }
        private val main by lazy { Handler(Looper.getMainLooper()) }

        /** The latest render asked for: one asked for earlier is skipped when the worker comes to it. */
        @Volatile
        private var newest: Request? = null

        /** How many deck images were rendered and kept: a redraw of the same size must not render again. */
        @VisibleForTesting
        @Volatile
        var renders = 0
            private set

        @Synchronized
        private fun cached(key: Key): Bitmap? = cache[key]

        /** The kept image, or one rendered now; rendered outside the lock, so a render off the main thread blocks no other deck. */
        private fun bitmapFor(key: Key): Bitmap = cached(key) ?: render(key).let { keep(key, it) }

        @Synchronized
        private fun keep(key: Key, bmp: Bitmap): Bitmap {
            cache[key]?.let { return it }
            renders++
            cache[key] = bmp
            return bmp
        }

        private fun render(key: Key): Bitmap = render(key.look, key.w, key.h, key.density)

        /** [look] as a picture of [w] x [h] px, made now on this thread and not kept. */
        internal fun render(look: DeckLook, w: Int, h: Int, density: Float): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.setPixels(DeckTextures.render(look, w, h, density), 0, w, 0, 0, w, h)
            look.frame?.let { DeckFrames.draw(Canvas(bmp), it, w.toFloat(), h.toFloat(), density) }
            look.newYear?.let { newYearPictures(Canvas(bmp), it, w.toFloat(), h.toFloat(), density) }
            return bmp
        }

        /**
         * A New Year skin's pictures on a deck of [w] x [h] px (#535): snowflakes scattered over it, and a fir
         * branch reaching in from each top corner, along the top over the room kept round the keys.
         */
        private fun newYearPictures(c: Canvas, decor: NewYearDecor, w: Float, h: Float, d: Float) {
            val art = NewYearArt(decor.colors, d)
            art.snowflakes(c, w, h, decor.flakeCount, FLAKE_MIN_DP, FLAKE_MAX_DP, decor.seed)
            art.firBranch(c, -6f * d, 4f * d, w * 0.47f, 6f * d, NEEDLE_DP, 0.06f, decor.seed + 1)
            art.firBranch(c, w + 6f * d, 3f * d, w * 0.55f, 7f * d, NEEDLE_DP, -0.07f, decor.seed + 2)
        }

        /** The snowflakes' sizes and the fir branches' needles. */
        private const val FLAKE_MIN_DP = 4f
        private const val FLAKE_MAX_DP = 15f
        private const val NEEDLE_DP = 9f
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
        if (f.style == FrameStyle.BEADED) canvas.drawPath(beads(f, w, h, density), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = f.color })
    }

    /** A [FrameStyle.BEADED] line's height above its middle at [x] px along it. */
    private fun beadWave(x: Float, density: Float): Float = sin(x / (BEAD_WAVE_DP * density) * 2 * PI).toFloat() * BEAD_AMP_DP * density

    /** The beads on a [FrameStyle.BEADED] frame: an oval on every crest and in every trough of its wave. */
    private fun beads(f: DeckFrame, w: Float, h: Float, density: Float): Path {
        val i = f.insetDp * density + BEAD_RY_DP * density + BEAD_AMP_DP * density
        val rx = BEAD_RX_DP * density
        val ry = BEAD_RY_DP * density
        val step = BEAD_WAVE_DP * density / 2f
        val p = Path()
        var k = 0
        var x = step / 2f // the first crest: a quarter of a wave in
        while (x < w) {
            // Up on a crest, down in a trough: each bead sits on the outer side of the line there.
            val dir = if (k % 2 == 0) -1f else 1f
            for (y in floatArrayOf(i, h - i)) {
                val cy = y - beadWave(x, density) + dir * ry
                p.addOval(x - rx, cy - ry, x + rx, cy + ry, Path.Direction.CW)
            }
            x += step
            k++
        }
        return p
    }

    private fun path(f: DeckFrame, w: Float, h: Float, density: Float): Path {
        val i = f.insetDp * density + f.widthDp * density / 2f
        val l = i; val t = i; val r = w - i; val b = h - i
        val c = min(CORNER_DP * density, min(r - l, b - t) / 4f)
        val p = Path()
        when (f.style) {
            FrameStyle.LINE -> p.addRoundRect(l, t, r, b, c / 2f, c / 2f, Path.Direction.CW)
            FrameStyle.TOP_RAIL -> { p.moveTo(0f, t); p.lineTo(w, t) }
            FrameStyle.SQUARE -> p.addRect(l, t, r, b, Path.Direction.CW)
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
            FrameStyle.BEADED -> {
                // As far in as the beads need: the line runs through their middle row.
                val y0 = f.insetDp * density + (BEAD_RY_DP + BEAD_AMP_DP) * density
                val n = (w / density).toInt().coerceAtLeast(2)
                for (y in floatArrayOf(y0, h - y0)) {
                    p.moveTo(0f, y - beadWave(0f, density))
                    for (k in 1..n) { val x = w * k / n; p.lineTo(x, y - beadWave(x, density)) }
                }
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
    /** A beaded line's wavelength and height, and its beads' half width and half height. */
    private const val BEAD_WAVE_DP = 40f
    private const val BEAD_AMP_DP = 1.2f
    private const val BEAD_RX_DP = 1.9f
    private const val BEAD_RY_DP = 1.2f
}
