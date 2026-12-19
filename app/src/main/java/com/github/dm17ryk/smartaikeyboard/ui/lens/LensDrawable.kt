package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The lens drawn over the keys (#401), in the keys' container's overlay: a rounded window at [frame] that
 * shows [keys] (a picture of the keys taken when the finger went down) [zoom] times larger, [focus] at its
 * centre ([LensGeometry.source]: the point under the finger, moved in at the keys' edges), with [extras]
 * (the open extra characters, if any) over them and the key or character in focus ([selected]) outlined.
 * While [cancelling] (the finger is off the keys) the picture is dimmed and nothing is outlined. All in the
 * container's px; [density] sets the lines' widths.
 */
class LensDrawable(
    private val keys: Bitmap,
    private val zoom: Float,
    private val density: Float,
    /** The color behind the keys where the picture ends (the keyboard's deck). */
    private val deck: Int,
) : Drawable() {
    var frame: LensRect = LensRect(0f, 0f, 0f, 0f)
    var focus: LensPoint = LensPoint(0f, 0f)
    var selected: LensRect? = null
    var extras: Drawable? = null
    var cancelling: Boolean = false

    private val box = RectF()
    private val keyBox = RectF()
    private val path = Path()
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SHADOW }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun draw(canvas: Canvas) {
        val f = frame
        if (f.width <= 0f || f.height <= 0f) return
        val radius = minOf(f.width, f.height) * CORNER_SHARE
        // A soft shadow below the lens lifts it off the keys.
        val drop = SHADOW_DP * density
        box.set(f.left, f.top + drop, f.right, f.bottom + drop)
        canvas.drawRoundRect(box, radius, radius, shadow)

        box.set(f.left, f.top, f.right, f.bottom)
        path.reset()
        path.addRoundRect(box, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        canvas.drawColor(deck)
        canvas.save()
        canvas.translate(f.centre.x, f.centre.y)
        canvas.scale(zoom, zoom)
        canvas.translate(-focus.x, -focus.y)
        canvas.drawBitmap(keys, 0f, 0f, picture)
        extras?.draw(canvas)
        if (!cancelling) selected?.let { outline(canvas, it) }
        canvas.restore()
        if (cancelling) canvas.drawColor(CANCEL_DIM)
        canvas.restore()

        // The rim: a dark line outside a light one, seen on light and dark keys alike.
        line.strokeWidth = RIM_OUTER_DP * density
        line.color = DARK
        canvas.drawRoundRect(box, radius, radius, line)
        line.strokeWidth = RIM_INNER_DP * density
        line.color = LIGHT
        canvas.drawRoundRect(box, radius, radius, line)
    }

    /** The key in focus outlined, in the zoomed space: its lines keep their width on screen. */
    private fun outline(canvas: Canvas, face: LensRect) {
        val pad = OUTLINE_PAD_DP * density / zoom
        // Its own rectangle: the lens's (box) is drawn again for the rim after this.
        keyBox.set(face.left - pad, face.top - pad, face.right + pad, face.bottom + pad)
        val r = OUTLINE_RADIUS_DP * density / zoom
        line.strokeWidth = OUTLINE_OUTER_DP * density / zoom
        line.color = DARK
        canvas.drawRoundRect(keyBox, r, r, line)
        line.strokeWidth = OUTLINE_INNER_DP * density / zoom
        line.color = HIGHLIGHT
        canvas.drawRoundRect(keyBox, r, r, line)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** How round the lens's corners are, as a share of its shorter side. */
        const val CORNER_SHARE = 0.28f
        const val SHADOW_DP = 3f
        const val RIM_OUTER_DP = 4f
        const val RIM_INNER_DP = 2f
        const val OUTLINE_PAD_DP = 2f
        const val OUTLINE_RADIUS_DP = 8f
        const val OUTLINE_OUTER_DP = 6f
        const val OUTLINE_INNER_DP = 3.5f
        const val SHADOW = 0x55000000
        const val CANCEL_DIM = 0x99000000.toInt()
        const val DARK = 0xE6000000.toInt()
        const val LIGHT = 0xFFFFFFFF.toInt()
        /** The outline of the key in focus: amber, between dark lines, clear on any theme. */
        const val HIGHLIGHT = 0xFFFFC400.toInt()
    }
}
