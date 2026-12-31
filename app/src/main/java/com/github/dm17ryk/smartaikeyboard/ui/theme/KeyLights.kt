package com.github.dm17ryk.smartaikeyboard.ui.theme

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Lighting effects under the keys. [animated] effects need a frame loop; [reactive] ones light up on presses. */
enum class LightEffect(val title: String, val animated: Boolean, val reactive: Boolean = false) {
    NONE("Normal", false),
    STATIC("Static", false),
    WHITE("White", false),
    BREATHING("Breathing", true),
    WAVE("Wave", true),
    WATERFALL("Waterfall", true),
    SPECTRUM("Spectrum cycle", true),
    REACTIVE("Reactive", false, reactive = true),
    RIPPLE("Ripple", false, reactive = true),
    STARLIGHT("Starlight", true),
    SPIRAL("Spiral", true),
    RAIN("Rain", true),
    VISOR("Visor", true),
    FIRE("Fire", true);

    /** The light travels or changes, so it has a speed (#51); a pressed key that only fades does not move. */
    val moves: Boolean get() = animated || this == RIPPLE

    companion object {
        fun byName(name: String?): LightEffect = entries.firstOrNull { it.name == name } ?: NONE
    }
}

/** A key press for reactive effects: where (0..1 over the keyboard) and when. */
data class LightPress(val x: Float, val y: Float, val atMs: Long)

/**
 * Pure light math: the color of the light under a key whose center is at [x], [y] (0..1 from the
 * top-left of the keyboard) at time [t] ms. Returns ARGB; the alpha is the intensity (0 = dark).
 */
object KeyLights {
    /** Reactive lights fade out after this long. */
    const val PRESS_LIFE_MS = 1400L
    /** Width-to-height ratio of a keyboard, so circles look round. */
    private const val ASPECT = 2.4f
    private const val TAU = (2 * PI).toFloat()
    private const val OPAQUE = 0xFF000000.toInt()
    /** One plain backlight color, slightly warm like an incandescent bulb, at full intensity. */
    private const val WARM_WHITE = 0xFFFFF1DC.toInt()
    /** How far a pressed key's face darkens toward its side color (the keycap draws it so). */
    const val PRESS_DARKEN = 0.12f
    /** Where the legend sits on the face: halfway up from the bottom edge. */
    private const val LEGEND_AT = 0.5f

    fun light(effect: LightEffect, x: Float, y: Float, t: Long, presses: List<LightPress> = emptyList(), speedPct: Int = 100): Int =
        // A moving light at another speed (#51) is the same light at another time: as many frames are drawn.
        // A ripple fades in its own time at any speed, so it asks for no more frames either; only its ring is faster or slower.
        lightAt(effect, x, y, if (effect.animated && speedPct != 100) t * speedPct / 100 else t, presses, speedPct)

    private fun lightAt(effect: LightEffect, x: Float, y: Float, t: Long, presses: List<LightPress>, speedPct: Int): Int = when (effect) {
        LightEffect.NONE -> 0
        LightEffect.STATIC -> color(360f * x, 1f)
        LightEffect.WHITE -> WARM_WHITE
        LightEffect.BREATHING -> color(cycle(t, 9000) * 360f, 0.2f + 0.8f * wave(cycle(t, 3200)))
        LightEffect.WAVE -> color(360f * (x - cycle(t, 3000)), 1f)
        LightEffect.WATERFALL -> color(360f * (y * 0.6f - cycle(t, 2600)), 1f)
        LightEffect.SPECTRUM -> color(cycle(t, 7000) * 360f, 1f)
        LightEffect.REACTIVE -> {
            var best = 0f
            for (i in presses.indices) { // by index: no iterator on every key of every frame
                val p = presses[i]
                val age = t - p.atMs
                if (age in 0..PRESS_LIFE_MS && dist(x, y, p) <= 0.07f) best = max(best, 1f - age / PRESS_LIFE_MS.toFloat())
            }
            color(200f + 160f * x, best)
        }
        LightEffect.RIPPLE -> {
            var best = 0f
            for (i in presses.indices) {
                val p = presses[i]
                val age = t - p.atMs
                if (age !in 0..PRESS_LIFE_MS) continue
                val radius = age / 1000f * 2.6f * speedPct / 100f
                val ring = max(0f, 1f - abs(dist(x, y, p) - radius) / 0.22f)
                best = max(best, ring * (1f - age / PRESS_LIFE_MS.toFloat()))
            }
            color(170f + 120f * best, best)
        }
        LightEffect.STARLIGHT -> {
            val h = hash(x, y)
            val twinkle = max(0f, sin(2 * PI * (cycle(t, 2800) + h)).toFloat()).pow(8)
            color(h * 360f, twinkle)
        }
        LightEffect.SPIRAL -> {
            val angle = Math.toDegrees(atan2((y - 0.5f).toDouble(), ((x - 0.5f) * ASPECT).toDouble())).toFloat()
            color(angle + hypot((x - 0.5f) * ASPECT, y - 0.5f) * 240f - cycle(t, 2880) * 360f, 1f)
        }
        LightEffect.RAIN -> {
            val column = (x * 10).toInt()
            val head = frac(cycle(t, 1500) + hash(column.toFloat(), 0.37f))
            val trail = head * 1.4f - y
            color(195f + 20f * y, if (trail in 0f..0.45f) 1f - trail / 0.45f else 0f)
        }
        LightEffect.VISOR -> {
            val pos = 1f - abs(cycle(t, 3600) * 2f - 1f)
            color(355f, max(0f, 1f - abs(x - pos) * 6f))
        }
        LightEffect.FIRE -> {
            val flicker = 0.75f + 0.25f * sin(TAU * cycle(t, 565) + hash(x, 0.5f) * 20f) * sin(TAU * cycle(t, 1445) + x * 9f)
            val heat = (0.15f + y * 0.95f) * flicker
            color(4f + 46f * (1f - min(1f, heat)), min(1f, heat))
        }
    }

    /** Fully saturated light at [hue] degrees with [intensity] 0..1 as its alpha; 0 when dark. */
    fun color(hue: Float, intensity: Float): Int {
        val a = (intensity.coerceIn(0f, 1f) * 255).roundToInt()
        if (a == 0) return 0
        return (ThemeColors.hsl(hue, 1f, 0.55f) and 0x00FFFFFF) or (a shl 24)
    }

    /**
     * Where [t] is in a cycle of [periodMs], 0..1. The modulo runs on the Long, so the result stays
     * precise however long the device has been up (a Float of weeks of milliseconds steps in 256 ms).
     */
    fun cycle(t: Long, periodMs: Long): Float = Math.floorMod(t, periodMs).toFloat() / periodMs

    /**
     * How strong the key light is at [t] of the way up the face (0 = bottom edge, 1 = top), 0..1: 75% at
     * the bottom, 25% at 45% of the way up, none at the top. The keycap draws its light with this profile.
     */
    fun glow(t: Float): Float = if (t < 0.45f) 0.75f - 0.5f * t / 0.45f else 0.25f * (1f - (t - 0.45f) / 0.55f)

    /**
     * The face color under the legend when [light] shines on a key whose top is [top], as the keycap draws
     * it: the light at its strength in the middle of the face (see [glow]).
     */
    fun litFace(top: Int, light: Int): Int {
        val a = light ushr 24
        return if (a == 0) top else ThemeColors.mix(top, light or OPAQUE, a / 255f * glow(LEGEND_AT))
    }

    /** The face under the legend of a key drawn with [palette] under [light]; a [down] key is darker, as it is drawn. */
    fun litFace(palette: KeyPalette, light: Int, down: Boolean): Int {
        if (light ushr 24 == 0) return palette.top
        return litFace(if (down) ThemeColors.mix(palette.top, palette.side, PRESS_DARKEN) else palette.top, light)
    }

    /** A legend tinted by [light] that stays readable on the lit face (see [litFace]). */
    fun litLegend(palette: KeyPalette, light: Int): Int = litLegend(litFace(palette.top, light), palette.legend, light)

    /** [legend] tinted by [light], kept readable (4.5:1) on [face], the face color under it. */
    private fun litLegend(face: Int, legend: Int, light: Int): Int {
        val a = light ushr 24
        if (a == 0) return legend
        val tinted = ThemeColors.mix(legend, light or OPAQUE, a / 255f * 0.85f)
        return ThemeColors.legendOn(face, tinted)
    }

    /**
     * The legend of a key drawn with [palette] under [light] with the legend backlight at [backlightPct]
     * (#161); [palette] holds the theme's own legend and [down] says the key is pressed (its face darker).
     * The legend is kept readable on the face as drawn under it ([litFace]). Down from [Backlight.NEUTRAL]
     * it is lit first and dimmed last, into the lit face, so a light cannot make a dimmed legend readable
     * again; from NEUTRAL up the backlit legend is lit. A function key's [strengthPct] (#161) is applied
     * last the same way. With no light it is the legend the key is built with.
     */
    fun backlitLegend(palette: KeyPalette, light: Int, backlightPct: Int, down: Boolean = false, strengthPct: Int = 100): Int {
        val top = palette.top
        val face = litFace(palette, light, down)
        val lit = if (backlightPct >= Backlight.NEUTRAL) {
            litLegend(face, Backlight.legend(top, palette.legend, backlightPct), light)
        } else {
            Backlight.legend(face, litLegend(face, palette.legend, light), backlightPct)
        }
        return Backlight.weaken(face, lit, strengthPct)
    }

    /**
     * The corner symbol of a key drawn with [palette] whose theme hint is [hint], under the reflections in
     * [shine] at [offset], each reaching the symbol with its [share] of the edge's strength (see
     * [Reflections.under]): kept readable on the face as drawn there, darker when [down], with the backlight at
     * [backlightPct] applied as [backlitLegend] does it, so a reflection cannot undo a dimmed hint. With nothing
     * reflected there it is the hint the key is built with.
     */
    fun reflectedHint(palette: KeyPalette, hint: Int, backlightPct: Int, down: Boolean, shine: IntArray, offset: Int, share: FloatArray): Int {
        val built = Backlight.legend(palette.top, hint, backlightPct)
        val top = if (down) ThemeColors.mix(palette.top, palette.side, PRESS_DARKEN) else palette.top
        val face = Reflections.under(top, shine, offset, share)
        if (face == top) return built
        return if (backlightPct >= Backlight.NEUTRAL) {
            ThemeColors.legendOn(face, built)
        } else {
            Backlight.legend(face, ThemeColors.legendOn(face, hint), backlightPct)
        }
    }

    /** Whether reactive [presses] still light anything at [t]. */
    fun anyAlive(presses: List<LightPress>, t: Long): Boolean {
        for (i in presses.indices) if (t - presses[i].atMs in 0..PRESS_LIFE_MS) return true
        return false
    }

    /** [light] with its intensity scaled by [k] 0..1. */
    fun scaled(light: Int, k: Float): Int {
        val a = ((light ushr 24) * k.coerceIn(0f, 1f)).roundToInt()
        return if (a == 0) 0 else (light and 0x00FFFFFF) or (a shl 24)
    }

    /**
     * Two lights on one key (an effect and the pressed-key color): as strong as the stronger one, in
     * their colors mixed by strength. 0 is no light.
     */
    fun combine(a: Int, b: Int): Int {
        val aa = a ushr 24
        val ba = b ushr 24
        if (aa == 0) return b
        if (ba == 0) return a
        val rgb = ThemeColors.mix(a, b, ba / (aa + ba).toFloat()) and 0x00FFFFFF
        return rgb or (max(aa, ba) shl 24)
    }

    private fun dist(x: Float, y: Float, p: LightPress) = hypot((x - p.x) * ASPECT, y - p.y)
    private fun wave(phase: Float) = 0.5f + 0.5f * sin(2 * PI * phase).toFloat()
    private fun frac(v: Float) = v - floor(v)

    /** A stable pseudo-random 0..1 per key position. */
    private fun hash(x: Float, y: Float): Float {
        var h = (x * 1000).roundToInt() * 73856093 xor (y * 1000).roundToInt() * 19349663
        h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
        return (h and 0xFFFF) / 65535f
    }
}
