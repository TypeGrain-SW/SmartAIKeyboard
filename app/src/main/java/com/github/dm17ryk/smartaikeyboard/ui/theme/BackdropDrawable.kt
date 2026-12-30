package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything a background picture is drawn from: equal specs give equal pictures. */
data class BackdropSpec(
    val backdrop: Backdrop,
    val w: Int,
    val h: Int,
    val zoomPct: Int = 0,
    val xPct: Int = 0,
    val yPct: Int = 0,
    val dimPct: Int = 0,
    val blurPct: Int = 0,
    val photoVersion: Long = 0,
) {
    companion object {
        /** The picture of [style]'s background at [w] x [h]; the photo settings count only for the photo. */
        fun of(style: KeyboardStyle, w: Int, h: Int, photoVersion: Long): BackdropSpec =
            if (style.backdrop != Backdrop.PHOTO) BackdropSpec(style.backdrop, w, h)
            else BackdropSpec(Backdrop.PHOTO, w, h, style.photoZoomPct, style.photoXPct, style.photoYPct,
                style.photoDimPct, style.photoBlurPct, photoVersion)
    }
}

/**
 * Draws background pictures (#163) on one worker thread, so a heavy one never holds up typing, and
 * keeps the recent ones: the keyboard opens many times a day at the same size.
 */
object BackdropRenderer {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "backdrop").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<BackdropSpec, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: BackdropSpec, value: Bitmap) = value.byteCount
    }
    /** Pictures being drawn, with who waits for each (main thread only). */
    private val waiting = HashMap<BackdropSpec, MutableList<(Bitmap?) -> Unit>>()

    fun cached(spec: BackdropSpec): Bitmap? = cache.get(spec)

    /** A drawn picture of the same background in about the same shape, to show while [spec] is drawn. */
    fun similar(spec: BackdropSpec): Bitmap? = cache.snapshot().entries.firstOrNull { (k, _) ->
        k.copy(w = spec.w, h = spec.h) == spec && abs(k.w.toFloat() / k.h - spec.w.toFloat() / spec.h) < 0.15f
    }?.value

    /** Draws [spec] if it is not drawn yet and calls [onReady] on the main thread (null if it cannot be drawn). */
    fun request(ctx: Context, spec: BackdropSpec, onReady: (Bitmap?) -> Unit) {
        cache.get(spec)?.let { onReady(it); return }
        waiting[spec]?.let { it += onReady; return }
        waiting[spec] = mutableListOf(onReady)
        val app = ctx.applicationContext
        work({ draw(app, spec) }) { bitmap ->
            if (bitmap != null) cache.put(spec, bitmap)
            waiting.remove(spec)?.forEach { it(bitmap) }
        }
    }

    /**
     * Runs [task] on the worker thread and hands its result to [done] on the main thread: null when the
     * task ran out of memory or failed, so a bad picture leaves no background instead of an uncaught
     * error on this thread, which would end the app and the keyboard with it.
     */
    fun <T : Any> work(task: () -> T?, done: (T?) -> Unit) {
        worker.execute {
            val result = try {
                task()
            } catch (e: OutOfMemoryError) {
                cache.evictAll()
                DebugLog.event("backdrop_work_failed", "error" to e.javaClass.simpleName); null
            } catch (e: RuntimeException) {
                DebugLog.event("backdrop_work_failed", "error" to e.javaClass.simpleName); null
            }
            main.post { done(result) }
        }
    }

    private fun draw(ctx: Context, spec: BackdropSpec): Bitmap? = try {
        if (spec.backdrop == Backdrop.PHOTO) photo(ctx, spec)
        else if (spec.backdrop.builtIn) {
            Bitmap.createBitmap(spec.backdrop.render(spec.w, spec.h), spec.w, spec.h, Bitmap.Config.ARGB_8888)
        } else null
    } catch (e: OutOfMemoryError) {
        cache.evictAll(); null
    }

    /** The user's photo cut to the keyboard's shape, then softened and dimmed as the sliders say. */
    private fun photo(ctx: Context, spec: BackdropSpec): Bitmap? {
        val zoom = spec.zoomPct.coerceAtLeast(100) / 100f
        val src = BackdropPhoto.load(ctx, (maxOf(spec.w, spec.h) * zoom).roundToInt().coerceAtMost(PHOTO_MAX_SIDE)) ?: return null
        val (left, top, cw, ch) = PhotoEffects.crop(src.width, src.height, spec.w, spec.h, spec.zoomPct, spec.xPct, spec.yPct).toList()
        val piece = Bitmap.createBitmap(src, left, top, cw, ch)
        val out = Bitmap.createScaledBitmap(piece, spec.w, spec.h, true)
        val pixels = IntArray(spec.w * spec.h)
        out.getPixels(pixels, 0, spec.w, 0, 0, spec.w, spec.h)
        PhotoEffects.blur(pixels, spec.w, spec.h, PhotoEffects.blurRadius(spec.blurPct, spec.h))
        PhotoEffects.dim(pixels, spec.dimPct)
        return Bitmap.createBitmap(pixels, spec.w, spec.h, Bitmap.Config.ARGB_8888)
    }

    /** Room for a few keyboards' pictures and the gallery's small ones. */
    private const val CACHE_BYTES = 16 * 1024 * 1024
    private const val PHOTO_MAX_SIDE = 1600
}

/**
 * [style]'s background behind the keys, drawn at no more than [maxSide] pixels and scaled up softly:
 * the keys cover most of it, and a smaller picture is drawn sooner. Until it is ready, the deck color.
 */
class BackdropDrawable(context: Context, private val style: KeyboardStyle, private val maxSide: Int) : Drawable(), PicturedGround {
    private val app = context.applicationContext
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var bitmap: Bitmap? = null
    private var spec: BackdropSpec? = null

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bounds.width(), bounds.height()))
        val w = (bounds.width() * scale).roundToInt().coerceAtLeast(1)
        val h = (bounds.height() * scale).roundToInt().coerceAtLeast(1)
        // The style's photo revision tells photos apart: a new one is never taken from the cache.
        val s = BackdropSpec.of(style, w, h, style.photoRev)
        if (s == spec) return
        spec = s
        bitmap = BackdropRenderer.cached(s) ?: BackdropRenderer.similar(s)
        if (BackdropRenderer.cached(s) == null) {
            BackdropRenderer.request(app, s) { drawn ->
                if (spec == s && drawn != null) { bitmap = drawn; invalidateSelf() }
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bitmap
        if (b == null) canvas.drawColor(style.theme.deck) else canvas.drawBitmap(b, null, bounds, paint)
    }

    override val picture: Bitmap? get() = bitmap
    override val plainEdge: Int get() = style.theme.deck

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        /** Behind the keyboard: sharp enough for wood grain and stars, quick to draw. */
        const val KEYBOARD_SIDE = 720
        /** On a gallery card. */
        const val CARD_SIDE = 320
    }
}
