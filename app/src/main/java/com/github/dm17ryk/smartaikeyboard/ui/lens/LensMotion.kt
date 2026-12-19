package com.github.dm17ryk.smartaikeyboard.ui.lens

import kotlin.math.hypot

/**
 * How the finger steers the lens over the keys (#401). [JoystickMotion] for now; a "direct" mode, where
 * the lens follows the finger's offset scaled up, can be added behind this after tries on the phone.
 * One is made for each hold of the lens key.
 */
fun interface LensMotion {
    /**
     * Where the lens's centre is [dtMs] ms after it was at [focus], with the finger [dx], [dy] px from
     * where it went down on the lens key. The caller keeps the result over the keys.
     */
    fun next(focus: LensPoint, dx: Float, dy: Float, dtMs: Long): LensPoint
}

/**
 * Joystick (#401): the finger's offset from where it went down sets the lens's direction and speed, so the
 * finger stays by the lens key and never hides the key it aims at. Within [deadPx] the lens stands still;
 * past it the speed grows from [minSpeed] with the square of the offset, to [maxSpeed] at [fullPx] and beyond
 * (px per second): small offsets move it slowly enough to stop on a key.
 */
class JoystickMotion(
    private val deadPx: Float,
    private val fullPx: Float,
    private val minSpeed: Float,
    private val maxSpeed: Float,
) : LensMotion {

    override fun next(focus: LensPoint, dx: Float, dy: Float, dtMs: Long): LensPoint {
        val offset = hypot(dx, dy)
        val v = speed(offset)
        if (v <= 0f) return focus
        // A late frame (the phone busy) moves the lens no farther than a short one would.
        val seconds = dtMs.coerceIn(0L, MAX_STEP_MS) / 1000f
        val step = v * seconds / offset
        return LensPoint(focus.x + dx * step, focus.y + dy * step)
    }

    /** The lens's speed in px per second with the finger [offset] px from where it went down. */
    fun speed(offset: Float): Float {
        if (offset <= deadPx) return 0f
        val tilt = ((offset - deadPx) / (fullPx - deadPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return minSpeed + (maxSpeed - minSpeed) * tilt * tilt
    }

    companion object {
        /** The finger's play around where it went down, in dp: a resting finger wobbles that much. */
        const val DEAD_DP = 8f
        /** The offset of full speed, in dp: about one key's width beyond the dead zone. */
        const val FULL_DP = 56f
        /** The slowest and the fastest the lens moves, in keys per second. */
        const val MIN_KEYS_PER_S = 1.5f
        const val MAX_KEYS_PER_S = 8f
        /** The longest frame counted, in ms. */
        const val MAX_STEP_MS = 50L

        /** The joystick for a screen of [density] and keys [keyPitchPx] apart. */
        fun forKeys(density: Float, keyPitchPx: Float): JoystickMotion = JoystickMotion(
            deadPx = DEAD_DP * density,
            fullPx = FULL_DP * density,
            minSpeed = MIN_KEYS_PER_S * keyPitchPx,
            maxSpeed = MAX_KEYS_PER_S * keyPitchPx,
        )
    }
}
