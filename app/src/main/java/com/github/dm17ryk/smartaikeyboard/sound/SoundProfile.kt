package com.github.dm17ryk.smartaikeyboard.sound

import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.Distribution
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

/** Where a sound stands in the settings' list (#529): under its heading, or at the top for [BASIC]. */
enum class SoundGroup(@StringRes val heading: Int?) {
    /** None and the phone's click, beside Follow the skin. */
    BASIC(null),
    MECHANICAL(R.string.sound_group_mechanical),
    MATERIALS(R.string.sound_group_materials),
    FUN(R.string.sound_group_fun),
    VOICES(R.string.sound_group_voices),
}

/**
 * A built-in set of key sounds (#20, #529): a sound pack ([BuiltInPacks]); [title] and [description] are
 * its name and line in the settings, [group] the heading it is listed under.
 *
 * Most are made by [SoundSynth] from code in this repository. The [recorded] ones are the owner's own
 * recordings (#529, phase 2), shipped as packs in the app's assets. An [adult] pack has rude words: it is
 * only ever played when the user picks it, never by a skin, and its name in the list is marked 18+.
 *
 * The order is kept: the synthesis seeds each take with its profile's ordinal, so a new profile goes last.
 */
enum class SoundProfile(
    @StringRes val title: Int,
    @StringRes val description: Int,
    val group: SoundGroup,
    val recorded: Boolean = false,
    val adult: Boolean = false,
) {
    NONE(R.string.sound_none, R.string.sound_none_desc, SoundGroup.BASIC),
    SYSTEM(R.string.sound_system, R.string.sound_system_desc, SoundGroup.BASIC),
    CLICKY(R.string.sound_clicky, R.string.sound_clicky_desc, SoundGroup.MECHANICAL),
    TACTILE(R.string.sound_tactile, R.string.sound_tactile_desc, SoundGroup.MECHANICAL),
    LINEAR(R.string.sound_linear, R.string.sound_linear_desc, SoundGroup.MECHANICAL),
    THOCK(R.string.sound_thock, R.string.sound_thock_desc, SoundGroup.MECHANICAL),
    TYPEWRITER(R.string.sound_typewriter, R.string.sound_typewriter_desc, SoundGroup.MECHANICAL),
    SOFT_TAP(R.string.sound_soft_tap, R.string.sound_soft_tap_desc, SoundGroup.MATERIALS),
    BUBBLE(R.string.sound_bubble, R.string.sound_bubble_desc, SoundGroup.FUN),
    WOOD(R.string.sound_wood, R.string.sound_wood_desc, SoundGroup.MATERIALS),

    // Synthesized in phase 2 of #529, after the demos the owner approved (MaterialSounds, FunSounds).
    STONE(R.string.sound_stone, R.string.sound_stone_desc, SoundGroup.MATERIALS),
    GOLD(R.string.sound_gold, R.string.sound_gold_desc, SoundGroup.MATERIALS),
    STEEL(R.string.sound_steel, R.string.sound_steel_desc, SoundGroup.MATERIALS),
    CARDS(R.string.sound_cards, R.string.sound_cards_desc, SoundGroup.MATERIALS),
    MAHJONG(R.string.sound_mahjong, R.string.sound_mahjong_desc, SoundGroup.MATERIALS),
    PIXEL(R.string.sound_pixel, R.string.sound_pixel_desc, SoundGroup.FUN),
    TOOTS(R.string.sound_toots, R.string.sound_toots_desc, SoundGroup.FUN),
    BOOPS(R.string.sound_boops, R.string.sound_boops_desc, SoundGroup.FUN),
    STEAM_TYPEWRITER(R.string.sound_steam_typewriter, R.string.sound_steam_typewriter_desc, SoundGroup.MECHANICAL),

    // The owner's recordings (#529, phase 2): packs in assets/sound_packs.
    REAL_KEYBOARD(R.string.sound_real_keyboard, R.string.sound_real_keyboard_desc, SoundGroup.MECHANICAL, recorded = true),
    REAL_TOOTS(R.string.sound_real_toots, R.string.sound_real_toots_desc, SoundGroup.FUN, recorded = true),
    PIGGY(R.string.sound_piggy, R.string.sound_piggy_desc, SoundGroup.FUN, recorded = true),
    COUGH(R.string.sound_cough, R.string.sound_cough_desc, SoundGroup.FUN, recorded = true),
    ALIEN(R.string.sound_alien, R.string.sound_alien_desc, SoundGroup.VOICES, recorded = true),
    SAY_LETTERS(R.string.sound_say_letters, R.string.sound_say_letters_desc, SoundGroup.VOICES, recorded = true),
    HUMOR(R.string.sound_humor, R.string.sound_humor_desc, SoundGroup.VOICES, recorded = true, adult = true);

    /** Made by [SoundSynth] (not None, not the phone's click, not a recording). */
    val synthesized: Boolean get() = this != NONE && this != SYSTEM && !recorded

    /** Played from a pack ([BuiltInPacks]): every profile but None and the phone's click. */
    val packed: Boolean get() = synthesized || recorded

    /** Mechanical switches also sound when the key comes back up; so does the recorded keyboard. */
    val hasRelease: Boolean
        get() = this == CLICKY || this == TACTILE || this == LINEAR || this == THOCK || this == REAL_KEYBOARD

    companion object {
        val DEFAULT = NONE

        /**
         * The profiles this build lists and plays: all of them, but the [adult] ones in a build that leaves
         * them out ([Distribution.ADULT_SOUND_PACKS], #695: the Google Play build, whose recordings are not
         * in its assets). A stored choice of one that is not offered follows the skin ([SoundChoice]).
         */
        val offered: List<SoundProfile> = entries.filter { !it.adult || Distribution.ADULT_SOUND_PACKS }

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

    /**
     * One press of a letter's own sound in a "say the letter" [pack] (#529) at [volume]: its single take, at
     * the pack's pitch and loudness spread and its gain (the letter sound's gain is the click's, not the voice's).
     */
    fun letterPress(random: Random, pack: SoundPack, volume: Float): Press =
        Press(0, rate(random, pack.pitchSpread), volume * pack.gain * gain(random, pack.gainMin))

    /** Which of [count] takes to play: any but the [last] one played, when there is a choice. */
    fun variant(random: Random, count: Int, last: Int): Int {
        if (count <= 1) return 0
        if (last !in 0 until count) return random.nextInt(count)
        val v = random.nextInt(count - 1)
        return if (v >= last) v + 1 else v
    }
}
