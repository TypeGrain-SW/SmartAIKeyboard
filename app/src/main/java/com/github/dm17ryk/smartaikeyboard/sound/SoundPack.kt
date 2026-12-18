package com.github.dm17ryk.smartaikeyboard.sound

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * A sound pack (#529): which sounds each kind of key plays. A pack is this manifest ([MANIFEST], JSON) plus
 * short 16-bit mono PCM files (WAV) in the same folder, which [sounds] name. The built-in packs are rendered
 * from code at first use ([BuiltInPacks]); the user's own sounds (#542) and downloadable packs (#212) use the
 * same format, so every pack is preloaded and played the same way.
 *
 * Each kind has one or more takes. A press plays one of them (never the same twice in a row; with [inTurn],
 * each in turn) at a pitch up to [pitchSpread] higher or lower, times the sound's own [PackSound.pitch], and
 * a loudness from [gainMin] to 1, times the sound's own [PackSound.gain] and the pack's [gain] (see
 * [SoundRules.press]). [name] is the name the user gave their own pack (#542); built-in packs have none.
 */
data class SoundPack(
    val id: String,
    val sounds: Map<KeySound, PackSound>,
    val gain: Float = 1f,
    val pitchSpread: Float = SoundRules.PITCH_SPREAD,
    val gainMin: Float = SoundRules.GAIN_MIN,
    val name: String? = null,
    val inTurn: Boolean = false,
) {
    /**
     * The sound a [kind] key plays: its own; for Space, Delete, Enter and the function keys, which a pack
     * may leave out, a letter's; null for none (a key-up or a keycap snap the pack has no sound for).
     */
    fun soundFor(kind: KeySound): PackSound? =
        sounds[kind] ?: if (kind in LIKE_LETTER) sounds[KeySound.LETTER] else null

    /** The manifest, as [MANIFEST] holds it. */
    fun toJson(): String {
        val kinds = JSONObject()
        for ((kind, sound) in sounds.entries.sortedBy { it.key.ordinal }) {
            val o = JSONObject().put(FILES, JSONArray(sound.files)).put(GAIN, sound.gain.toDouble())
            // Written only when not the default, so a built-in pack's manifest stays as it was (#529).
            if (sound.pitch != 1f) o.put(SOUND_PITCH, sound.pitch.toDouble())
            kinds.put(kindName(kind), o)
        }
        val o = JSONObject()
            .put(FORMAT_KEY, FORMAT)
            .put(ID, id)
            .put(GAIN, gain.toDouble())
            .put(PITCH, pitchSpread.toDouble())
            .put(GAIN_MIN, gainMin.toDouble())
        name?.let { o.put(NAME, it) }
        if (inTurn) o.put(IN_TURN, true)
        return o.put(SOUNDS, kinds).toString(2)
    }

    companion object {
        /** The manifest's file name in a pack's folder. */
        const val MANIFEST = "manifest.json"
        /** The manifest format this version writes and reads; a newer one is refused. */
        const val FORMAT = 1
        /** At most this many takes of one kind (#542 cuts a recording into up to 24 pieces). */
        const val MAX_TAKES = 24
        /** A pack may vary the pitch by at most this much either way. */
        const val MAX_PITCH_SPREAD = 0.12f
        /** A sound's own pitch ([PackSound.pitch]) stays within what Android's SoundPool plays. */
        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 2f
        /** A pack's name is at most this long. */
        const val MAX_NAME = 40

        /** The keys that play a letter's sound when the pack has none of their own. */
        val LIKE_LETTER = setOf(KeySound.SPACE, KeySound.DELETE, KeySound.ENTER, KeySound.FUNCTION)

        private const val FORMAT_KEY = "format"
        private const val ID = "id"
        private const val GAIN = "gain"
        private const val PITCH = "pitch_spread"
        private const val GAIN_MIN = "gain_min"
        private const val SOUNDS = "sounds"
        private const val FILES = "files"
        private const val NAME = "name"
        private const val IN_TURN = "in_turn"
        private const val SOUND_PITCH = "pitch"

        private val ID_PATTERN = Regex("[a-z0-9][a-z0-9_-]{0,63}")
        /** A file beside the manifest: a plain name, no folder, no way out of the pack's folder. */
        private val FILE_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,63}\\.wav")

        /** A kind's name in the manifest: letter, space, delete, enter, function, release (key-up), snap. */
        fun kindName(kind: KeySound): String = kind.name.lowercase(Locale.ROOT)

        /**
         * The pack a manifest describes. Kinds this version does not know are skipped, gains are kept within
         * 0..1 and the pitch spread within 0..[MAX_PITCH_SPREAD]; a pack must have a letter sound.
         *
         * @throws IllegalArgumentException when [json] is not a manifest this version can play.
         */
        fun fromJson(json: String): SoundPack = try {
            parse(JSONObject(json))
        } catch (e: JSONException) {
            throw IllegalArgumentException("not a sound pack manifest: ${e.message}", e)
        }

        private fun parse(o: JSONObject): SoundPack {
            val format = o.getInt(FORMAT_KEY)
            require(format in 1..FORMAT) { "manifest format $format is not supported" }
            val id = o.getString(ID)
            require(ID_PATTERN.matches(id)) { "bad pack id '$id'" }
            val kinds = o.getJSONObject(SOUNDS)
            val sounds = KeySound.entries.mapNotNull { kind ->
                val k = kinds.optJSONObject(kindName(kind)) ?: return@mapNotNull null
                kind to parseSound(kind, k)
            }.toMap()
            require(KeySound.LETTER in sounds) { "the pack has no letter sound" }
            return SoundPack(
                id = id,
                sounds = sounds,
                gain = unit(o.optDouble(GAIN, 1.0)),
                pitchSpread = o.optDouble(PITCH, SoundRules.PITCH_SPREAD.toDouble()).toFloat().coerceIn(0f, MAX_PITCH_SPREAD),
                gainMin = unit(o.optDouble(GAIN_MIN, SoundRules.GAIN_MIN.toDouble())),
                name = cleanName(o.optString(NAME, "")),
                inTurn = o.optBoolean(IN_TURN, false),
            )
        }

        /** A name as a pack keeps it: one line, trimmed, at most [MAX_NAME] characters; null when blank. */
        fun cleanName(name: String?): String? =
            name?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_NAME)?.trim()?.takeIf { it.isNotEmpty() }

        private fun parseSound(kind: KeySound, o: JSONObject): PackSound {
            val list = o.getJSONArray(FILES)
            require(list.length() in 1..MAX_TAKES) { "${kindName(kind)} has ${list.length()} takes" }
            val files = (0 until list.length()).map { list.getString(it) }
            files.forEach { require(FILE_PATTERN.matches(it)) { "bad file name '$it'" } }
            val pitch = o.optDouble(SOUND_PITCH, 1.0).let { if (it.isNaN()) 1f else it.toFloat().coerceIn(MIN_PITCH, MAX_PITCH) }
            return PackSound(files, unit(o.optDouble(GAIN, 1.0)), pitch)
        }

        /**
         * The pack in the folder [dir], read from its [MANIFEST]; null when there is none, it is broken, or a
         * file it names is missing or empty.
         */
        fun read(dir: File): SoundPack? = try {
            val pack = fromJson(File(dir, MANIFEST).readText())
            pack.takeIf { p -> p.sounds.values.all { s -> s.files.all { File(dir, it).length() > 0 } } }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

        /** A gain within 0..1; a missing or broken one is 1. */
        private fun unit(v: Double): Float = if (v.isNaN()) 1f else v.toFloat().coerceIn(0f, 1f)
    }
}

/**
 * One kind's sound in a [SoundPack]: its takes (WAV files beside the manifest), its own [gain], and its own
 * [pitch], a playback rate (the user's own packs play the letters' takes on the function keys a little
 * lower, #542).
 */
data class PackSound(val files: List<String>, val gain: Float = 1f, val pitch: Float = 1f)
