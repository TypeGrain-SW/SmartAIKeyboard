package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.ln

/**
 * Key vibration that feels like a real switch: a firm click when the key goes down and a lighter
 * tick when it comes back up, both deeper for bigger keys (a space bar thuds, a letter ticks).
 *
 * Keys use the system haptic effects ([View.performHapticFeedback]), the same path the phone's own
 * keyboard uses. Direct [Vibrator] calls from an app were barely felt on some phones (Samsung scales
 * them down), so the strength setting picks between the system effects instead of a motor amplitude.
 */
class KeyHaptics(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }?.takeIf { it.hasVibrator() }

    /** The view that plays the effects; it must be attached to a window. */
    var host: View? = null
    /** 0 turns vibration off, 100 is full strength. */
    var strengthPct: Int = 60
    /** Also vibrate when the key comes back up. */
    var onRelease: Boolean = true
    /** The width of a letter key, so other keys are rated against it. */
    var letterWidthPx: Int = 0

    /** A key of [widthPx] went down ([down]) or came back up; [pct] overrides the strength (the space bar's own). */
    fun key(down: Boolean, widthPx: Int, pct: Int = strengthPct) {
        if (!down && !onRelease) return
        val scale = scale(down, widthPx, letterWidthPx, pct)
        if (scale > 0f) play(feedbackFor(down, scale))
    }

    /** A light tick for repeats and slide steps (Backspace repeat, delete by words). */
    fun tick() {
        val scale = strengthPct.coerceIn(0, 100) / 100f * TICK_FACTOR
        if (scale > 0f) play(feedbackFor(down = false, scale))
    }

    /** A firmer tick than [tick], as a key press: a hold of Delete moved on to words, then sentences (#407). */
    fun stageTick() {
        val scale = strengthPct.coerceIn(0, 100) / 100f
        if (scale > 0f) play(feedbackFor(down = true, scale))
    }

    /** Plays a system effect; the phone's "touch vibration" setting still applies. */
    private fun play(feedback: Int) {
        host?.performHapticFeedback(feedback, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    }

    /** Ways to vibrate, for the test buttons on the Debug page: tells which ones a phone plays well. */
    enum class Sample(val label: String) {
        SYSTEM_TICK("1 System tick"), SYSTEM_LIGHT("2 System light"), SYSTEM_KEY("3 System key"),
        SYSTEM_HEAVY("4 System heavy"), CLICK("5 Click"), HEAVY_CLICK("6 Heavy click"),
        PULSE("7 Pulse 30 ms"), PULSE_TOUCH("8 Pulse as touch");

        /** The system effect of a system sample, or null for a sample that drives the vibrator itself. */
        fun feedback(): Int? = when (this) {
            SYSTEM_TICK -> HapticFeedbackConstants.CLOCK_TICK
            SYSTEM_LIGHT -> KeyHaptics.LIGHT
            SYSTEM_KEY -> HapticFeedbackConstants.KEYBOARD_TAP
            SYSTEM_HEAVY -> HapticFeedbackConstants.LONG_PRESS
            CLICK, HEAVY_CLICK, PULSE, PULSE_TOUCH -> null
        }
    }

    /**
     * Plays [sample] at full strength from [view], an attached view; returns why it could not play,
     * or null. Like typing, the system samples follow the phone's touch vibration setting.
     */
    fun test(view: View, sample: Sample): String? {
        fun system(feedback: Int): String? = when {
            !view.isAttachedToWindow -> "the view is not on screen"
            view.performHapticFeedback(feedback, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING) -> null
            else -> "the system did not play it (touch vibration off, or the effect is not supported)"
        }
        sample.feedback()?.let { return system(it) }
        val v = vibrator ?: return NO_VIBRATOR
        return try {
            when (sample) {
                Sample.SYSTEM_TICK, Sample.SYSTEM_LIGHT, Sample.SYSTEM_KEY, Sample.SYSTEM_HEAVY -> null
                Sample.CLICK -> predefined(v, VibrationEffect.EFFECT_CLICK)
                Sample.HEAVY_CLICK -> predefined(v, VibrationEffect.EFFECT_HEAVY_CLICK)
                Sample.PULSE -> pulse(v, touch = false)
                Sample.PULSE_TOUCH -> pulse(v, touch = true)
            }
        } catch (_: SecurityException) {
            "no permission to vibrate"
        } catch (e: IllegalArgumentException) {
            "not supported: ${e.message}"
        }
    }

    private fun predefined(v: Vibrator, effect: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "needs Android 10"
        v.vibrate(VibrationEffect.createPredefined(effect))
        return null
    }

    private fun pulse(v: Vibrator, touch: Boolean): String? {
        if (touch) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "needs Android 13"
            v.vibrate(
                VibrationEffect.createOneShot(PULSE_MS, VibrationEffect.DEFAULT_AMPLITUDE),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH),
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(PULSE_MS, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(PULSE_MS)
        }
        return null
    }

    /** What the phone reports about its vibrator, shown on the Debug page. */
    fun describe(): String {
        val v = vibrator ?: return "No vibrator"
        val amplitude = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && v.hasAmplitudeControl()
        val primitives = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            v.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
        return "Android ${Build.VERSION.SDK_INT},${Build.MANUFACTURER} ${Build.MODEL}; amplitude control: $amplitude; click primitive: $primitives"
    }

    companion object {
        private const val NO_VIBRATOR = "this phone has no vibrator"
        private const val PULSE_MS = 30L

        /** A light tick: the keyboard release effect where the phone has it (Android 8.1+). */
        val LIGHT: Int
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) HapticFeedbackConstants.KEYBOARD_RELEASE
            else HapticFeedbackConstants.CLOCK_TICK

        /**
         * The system effect for a press or release of [scale] 0..1, from lightest to heaviest:
         * clock tick, keyboard release, keyboard tap, long press.
         */
        fun feedbackFor(down: Boolean, scale: Float): Int = when {
            scale < TICK_BELOW -> HapticFeedbackConstants.CLOCK_TICK
            !down || scale < LIGHT_BELOW -> LIGHT
            scale < HEAVY_FROM -> HapticFeedbackConstants.KEYBOARD_TAP
            else -> HapticFeedbackConstants.LONG_PRESS
        }

        /** Strength steps for [feedbackFor]. */
        const val TICK_BELOW = 0.25f
        const val LIGHT_BELOW = 0.45f
        const val HEAVY_FROM = 0.85f

        /** A release is this much softer than the press, as a switch spring returning. */
        const val RELEASE_FACTOR = 0.6f
        /** Repeat and slide ticks, relative to the strength setting. */
        const val TICK_FACTOR = 0.7f

        /**
         * Strength 0..1 for a key [widthPx] wide. A letter key gets [strengthPct] / 100, so 100% is
         * full strength for every key. Wider keys get up to 1/[BASE] times more, so in the middle of
         * the range the space bar (about [MAX_RATIO] letters wide) thuds deeper than a letter.
         */
        fun scale(down: Boolean, widthPx: Int, letterWidthPx: Int, strengthPct: Int): Float {
            if (strengthPct <= 0) return 0f
            val ratio = if (letterWidthPx > 0 && widthPx > 0) widthPx.toFloat() / letterWidthPx else 1f
            val size = (BASE + (1f - BASE) * (ln(ratio.coerceIn(1f, MAX_RATIO)) / ln(MAX_RATIO))).coerceIn(BASE, 1f)
            val s = (size / BASE * strengthPct.coerceIn(0, 100) / 100f).coerceAtMost(1f)
            return if (down) s else s * RELEASE_FACTOR
        }

        private const val BASE = 0.7f
        private const val MAX_RATIO = 5f
    }
}
