package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.os.Build

/**
 * Whether a paint's alpha weakens the color of an alpha-only bitmap drawn through a BitmapShader. On a Galaxy
 * Tab A 10.1 (Android 11, Mali-G71) the GPU adds the paint's color at full strength while its alpha only thins
 * out what is under it, so a faint wash glares (#1139); the CPU draws it right, and so does the GPU with an
 * opaque paint. There the alpha goes into the bitmap instead. Canvas.drawBitmap takes the alpha as it should.
 */
internal object PaintAlpha {
    /** Known to hold from Android 15 on; before it nothing is left to the paint, right on every version. */
    val HOLDS: Boolean = Build.VERSION.SDK_INT >= 35

    fun opaque(color: Int): Int = color or (0xFF shl 24)

    /** Alpha [a] weakened by alpha [b], both 0..255, rounded. */
    fun times(a: Int, b: Int): Int = (a * b + 127) / 255
}
