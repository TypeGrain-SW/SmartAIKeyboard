package com.github.dm17ryk.smartaikeyboard.sound

import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import kotlin.random.Random

/** What a sound is for: big keys and the editing keys sound different from letters, like on a real board. */
enum class KeySound {
    LETTER, SPACE, DELETE, ENTER,
    /** Shift, the mode switches and the emoji key. */
    FUNCTION,
    /** A key coming back up: only mechanical switches make it. */
    RELEASE,
    /** A keycap snapping onto its switch (the entrance animation, #49). */
    SNAP,
}

/** Playback profiles. Keep their order stable because synthesis uses the ordinal as a seed. */
enum class SoundProfile(@StringRes val title: Int, @StringRes val description: Int) {
    NONE(R.string.sound_none, R.string.sound_none_description),
    SYSTEM(R.string.sound_system, R.string.sound_system_description),
    CLICKY(R.string.sound_clicky, R.string.sound_clicky_description),
    TACTILE(R.string.sound_tactile, R.string.sound_tactile_description),
    LINEAR(R.string.sound_linear, R.string.sound_linear_description),
    THOCK(R.string.sound_thock, R.string.sound_thock_description),
    TYPEWRITER(R.string.sound_typewriter, R.string.sound_typewriter_description),
    SOFT_TAP(R.string.sound_soft_tap, R.string.sound_soft_tap_description),
    BUBBLE(R.string.sound_bubble, R.string.sound_bubble_description),
    WOOD(R.string.sound_wood, R.string.sound_wood_description),
    PIGGY(R.string.sound_piggy, R.string.sound_piggy_description);

    val synthesized: Boolean get() = this != NONE && this != SYSTEM && this != PIGGY
    val usesPool: Boolean get() = synthesized || this == PIGGY

    /** Mechanical switches also sound when the key comes back up. */
    val hasRelease: Boolean get() = this == CLICKY || this == TACTILE || this == LINEAR || this == THOCK

    companion object {
        val DEFAULT = NONE

        /** Unknown or missing values fall back to [DEFAULT]. */
        fun byName(name: String?): SoundProfile = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** The decisions behind each key sound, apart from Android so they can be tested. */
object SoundRules {
    /** Takes of each sound: a different one plays on each press, so fast typing never sounds like a machine gun. */
    const val VARIANTS = 3
    /** Each press plays up to this much higher or lower (a playback rate of 0.97 to 1.03). */
    const val PITCH_SPREAD = 0.03f
    /** Each press plays at this share of the volume or louder, at random. */
    const val GAIN_MIN = 0.86f
    /** Delete repeating while held is softer than a press. */
    const val REPEAT_GAIN = 0.7f

    /** The sound of a [kind] key going [down] or coming up in [profile], or null for none. */
    fun soundFor(profile: SoundProfile, kind: KeySound, down: Boolean): KeySound? = when {
        profile == SoundProfile.NONE -> null
        down -> kind
        profile.hasRelease && kind != KeySound.SNAP -> KeySound.RELEASE
        else -> null
    }

    /**
     * Whether a key may sound: a profile is chosen, the volume is above 0 and, unless the user turned
     * it off, the phone is not on silent or vibrate ([phoneSilent]).
     */
    fun mayPlay(profile: SoundProfile, volumePct: Int, muteWhenSilent: Boolean, phoneSilent: Boolean): Boolean =
        profile != SoundProfile.NONE && volumePct > 0 && !(muteWhenSilent && phoneSilent)

    /** The playback volume 0..1 for the slider's [pct]: squared, so the slider feels even to the ear. */
    fun volume(pct: Int): Float {
        val v = pct.coerceIn(0, 100) / 100f
        return v * v
    }

    /** A playback rate (pitch) for one press: 1 plus or minus [PITCH_SPREAD]. */
    fun rate(random: Random): Float = 1f + (random.nextFloat() * 2f - 1f) * PITCH_SPREAD

    fun piggyRate(random: Random): Float = 0.92f + 0.18f * random.nextFloat()

    /** A loudness for one press: [GAIN_MIN] to 1. */
    fun gain(random: Random): Float = GAIN_MIN + random.nextFloat() * (1f - GAIN_MIN)

    /** Which of [count] takes to play: any but the [last] one played, when there is a choice. */
    fun variant(random: Random, count: Int, last: Int): Int {
        if (count <= 1) return 0
        if (last !in 0 until count) return random.nextInt(count)
        val v = random.nextInt(count - 1)
        return if (v >= last) v + 1 else v
    }
}
