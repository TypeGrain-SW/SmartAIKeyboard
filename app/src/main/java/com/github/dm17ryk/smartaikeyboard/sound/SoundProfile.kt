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

/**
 * A set of key sounds (#20). Every sound but the phone's own click is made by [SoundSynth] from code
 * in this repository: nothing is recorded or copied. Each synthesized profile is a built-in sound pack
 * (#529, [BuiltInPacks]); [title] and [description] are its name and line in the settings.
 */
enum class SoundProfile(@StringRes val title: Int, @StringRes val description: Int) {
    NONE(R.string.sound_none, R.string.sound_none_desc),
    SYSTEM(R.string.sound_system, R.string.sound_system_desc),
    CLICKY(R.string.sound_clicky, R.string.sound_clicky_desc),
    TACTILE(R.string.sound_tactile, R.string.sound_tactile_desc),
    LINEAR(R.string.sound_linear, R.string.sound_linear_desc),
    THOCK(R.string.sound_thock, R.string.sound_thock_desc),
    TYPEWRITER(R.string.sound_typewriter, R.string.sound_typewriter_desc),
    SOFT_TAP(R.string.sound_soft_tap, R.string.sound_soft_tap_desc),
    BUBBLE(R.string.sound_bubble, R.string.sound_bubble_desc),
    WOOD(R.string.sound_wood, R.string.sound_wood_desc);

    /** Made by [SoundSynth] (not None, not the phone's click). */
    val synthesized: Boolean get() = this != NONE && this != SYSTEM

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
        mayPlay(profile != SoundProfile.NONE, volumePct, muteWhenSilent, phoneSilent)

    /** As above, for a sound that [chosen] or not: a profile, or the user's own pack (#542). */
    fun mayPlay(chosen: Boolean, volumePct: Int, muteWhenSilent: Boolean, phoneSilent: Boolean): Boolean =
        chosen && volumePct > 0 && !(muteWhenSilent && phoneSilent)

    /** The playback volume 0..1 for the slider's [pct]: squared, so the slider feels even to the ear. */
    fun volume(pct: Int): Float {
        val v = pct.coerceIn(0, 100) / 100f
        return v * v
    }

    /** A playback rate (pitch) for one press: 1 plus or minus [spread]. */
    fun rate(random: Random, spread: Float = PITCH_SPREAD): Float = 1f + (random.nextFloat() * 2f - 1f) * spread

    /** A loudness for one press: [min] to 1. */
    fun gain(random: Random, min: Float = GAIN_MIN): Float = min + random.nextFloat() * (1f - min)

    /** How one press plays: take [take] of the sound, at playback [rate] and [volume] (0..1). */
    data class Press(val take: Int, val rate: Float, val volume: Float)

    /**
     * One press of [sound] from [pack] at [volume] (the slider's, times any gain of the moment): a take other
     * than the [last] one (the next one, for a pack that plays its takes [SoundPack.inTurn], #542), at the
     * pack's pitch and loudness spread around the sound's own pitch, times the sound's and the pack's gain.
     * For a built-in pack (gains and pitches 1, today's spreads) this is exactly how a profile's key played
     * before #529.
     */
    fun press(random: Random, pack: SoundPack, sound: PackSound, last: Int, volume: Float): Press {
        val count = sound.files.size
        val take = if (pack.inTurn) next(count, last) else variant(random, count, last)
        val v = volume * pack.gain * sound.gain * gain(random, pack.gainMin)
        return Press(take, rate(random, pack.pitchSpread) * sound.pitch, v)
    }

    /** The take after [last] of [count], round and round; the first when none was played yet. */
    fun next(count: Int, last: Int): Int = if (count <= 1 || last !in 0 until count) 0 else (last + 1) % count

    /** Which of [count] takes to play: any but the [last] one played, when there is a choice. */
    fun variant(random: Random, count: Int, last: Int): Int {
        if (count <= 1) return 0
        if (last !in 0 until count) return random.nextInt(count)
        val v = random.nextInt(count - 1)
        return if (v >= last) v + 1 else v
    }
}
