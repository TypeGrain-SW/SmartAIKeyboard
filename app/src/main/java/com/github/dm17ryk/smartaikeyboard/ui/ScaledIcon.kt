package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import kotlin.math.roundToInt

/**
 * [icon] at [scale] times its own size (#386). A key's image view centres its icon at the icon's own
 * size (ScaleType.CENTER_INSIDE): this one is drawn that much larger on a big keyboard, and is still
 * shrunk into a key too small for it, so it is never cut off. Its tint and state are the icon's.
 */
class ScaledIcon(icon: Drawable, val scale: Float) : DrawableWrapper(icon) {
    override fun getIntrinsicWidth(): Int = scaled(drawable?.intrinsicWidth ?: -1)

    override fun getIntrinsicHeight(): Int = scaled(drawable?.intrinsicHeight ?: -1)

    /** A size the icon has (a vector or a bitmap), scaled; none (-1) stays none. */
    private fun scaled(px: Int): Int = if (px <= 0) px else (px * scale).roundToInt()

    companion object {
        /** Icon [res] at [scale] times its size; at 1 the icon itself, drawn exactly as before. */
        fun of(context: Context, @DrawableRes res: Int, scale: Float): Drawable? {
            val icon = AppCompatResources.getDrawable(context, res) ?: return null
            return if (scale == 1f) icon else ScaledIcon(icon, scale)
        }
    }
}
