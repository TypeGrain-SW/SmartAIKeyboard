package com.github.dm17ryk.smartaikeyboard.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Color math for building themes (pure Kotlin, ARGB ints). */
object ThemeColors {
    const val MIN_CONTRAST = 4.5
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun rgb(hex: Long): Int = (hex or 0xFF000000).toInt()

    /** Hue 0..360, saturation and lightness 0..1. */
    fun hsl(h: Float, s: Float, l: Float): Int {
        val c = (1 - abs(2 * l - 1)) * s
        val hp = ((h % 360 + 360) % 360) / 60f
        val x = c * (1 - abs(hp % 2 - 1))
        val (r, g, b) = when (hp.toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        val m = l - c / 2
        fun ch(v: Float) = ((v + m) * 255).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** Linear mix: 0 gives [a], 1 gives [b]. */
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).roundToInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun darken(c: Int, t: Float) = mix(c, BLACK, t)
    fun lighten(c: Int, t: Float) = mix(c, WHITE, t)

    fun luminance(argb: Int): Double {
        fun ch(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    /** WCAG 2 contrast ratio. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    fun isLight(c: Int) = luminance(c) > 0.4

    /**
     * A readable legend for [background]: [preferred] if it has enough contrast, otherwise the
     * preferred color pushed toward black or white until it does.
     */
    fun legendOn(background: Int, preferred: Int? = null): Int {
        val target = if (contrast(BLACK, background) >= contrast(WHITE, background)) BLACK else WHITE
        val start = preferred ?: mix(background, target, 0.85f)
        var t = 0f
        while (t <= 1f) {
            val c = mix(start, target, t)
            if (contrast(c, background) >= MIN_CONTRAST) return c
            t += 0.05f
        }
        return target
    }

    /**
     * A color that keeps [MIN_CONTRAST] on every one of [grounds] (a textured deck's colors, #593): [preferred]
     * when it does, else [preferred] mixed toward [toward] as little as that takes, else [toward] pushed toward
     * black or white, whichever reads better on the worst of them.
     */
    fun readableOn(grounds: List<Int>, preferred: Int, toward: Int = preferred): Int {
        fun worst(c: Int) = grounds.minOfOrNull { contrast(c, it) } ?: Double.MAX_VALUE
        if (worst(preferred) >= MIN_CONTRAST) return preferred
        for (i in 1..READABLE_STEPS) {
            val c = mix(preferred, toward, i.toFloat() / READABLE_STEPS)
            if (worst(c) >= MIN_CONTRAST) return c
        }
        val target = if (worst(BLACK) >= worst(WHITE)) BLACK else WHITE
        for (i in 1..READABLE_STEPS) {
            val c = mix(toward, target, i.toFloat() / READABLE_STEPS)
            if (worst(c) >= MIN_CONTRAST) return c
        }
        return target
    }

    private const val READABLE_STEPS = 20

    /** A softer color for corner symbols: as close to [background] as readability allows, from [legend]. */
    fun hintOn(background: Int, legend: Int): Int {
        var t = 0.45f
        while (t >= 0f) {
            val c = mix(legend, background, t)
            if (contrast(c, background) >= MIN_CONTRAST) return c
            t -= 0.05f
        }
        return legend
    }

    /** A key palette for a top color: a darker side and a readable legend. */
    fun key(top: Int, legend: Int? = null, sideDarken: Float = 0.28f) =
        KeyPalette(top, darken(top, sideDarken), legendOn(top, legend))
}
