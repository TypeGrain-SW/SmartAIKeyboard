package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.os.Build

/**
 * Whether a paint's alpha weakens an alpha-only bitmap drawn through a BitmapShader (#1139).
 */
internal object PaintAlpha {
    val HOLDS: Boolean = Build.VERSION.SDK_INT >= 35

    fun opaque(color: Int): Int = color or (0xFF shl 24)

    /** Alpha [a] weakened by alpha [b], both 0..255, rounded. */
    fun times(a: Int, b: Int): Int = (a * b + 127) / 255
}
