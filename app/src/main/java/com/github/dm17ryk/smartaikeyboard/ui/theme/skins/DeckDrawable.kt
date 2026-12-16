package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.annotation.VisibleForTesting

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
                Bitmap.createBitmap(DeckTextures.render(look, w, h, density), w, h, Bitmap.Config.ARGB_8888)
            }
    }
}
