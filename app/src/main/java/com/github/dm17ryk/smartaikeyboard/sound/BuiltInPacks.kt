package com.github.dm17ryk.smartaikeyboard.sound

import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * The built-in sound packs (#529): each synthesized [SoundProfile] of #20 as a pack. They are not in the
 * APK: at first use [write] renders the profile's sounds with [SoundSynth] into a folder (WAV files, exactly
 * the samples the profile always had) and writes the pack's manifest beside them; the player then loads
 * the folder as it would any pack ([SoundPack.read]).
 */
object BuiltInPacks {

    /** The pack id of [profile]: its name in lower case (clicky, typewriter, ...). */
    fun id(profile: SoundProfile): String = profile.name.lowercase(Locale.ROOT)

    /** The profile whose pack is [id]; null for none (Follow the skin, or a pack that is not built in). */
    fun byId(id: String?): SoundProfile? = SoundProfile.entries.firstOrNull { id(it) == id }

    /** The file of take [take] of [kind], e.g. letter_0.wav (the names the cache had before #529). */
    fun fileName(kind: KeySound, take: Int): String = "${SoundPack.kindName(kind)}_$take.wav"

    /**
     * The manifest of [profile]'s pack: every sound [SoundSynth] makes for it, [SoundRules.VARIANTS] takes
     * each, gains of 1 and the pitch and loudness spread of #20; null for None and the phone's click.
     */
    fun manifest(profile: SoundProfile): SoundPack? {
        if (!profile.synthesized) return null
        val kinds = KeySound.entries.filter { it != KeySound.RELEASE || profile.hasRelease }
        return SoundPack(id(profile), kinds.associateWith { kind -> PackSound((0 until SoundRules.VARIANTS).map { fileName(kind, it) }) })
    }

    /**
     * Puts [profile]'s pack in [dir]: the WAV files not there yet are rendered, then the manifest is written.
     * Returns the pack as written, or null when it has no sounds or could not be written (the files that
     * were written stay for the next try).
     */
    fun write(dir: File, profile: SoundProfile): SoundPack? {
        val full = manifest(profile) ?: return null
        return try {
            dir.mkdirs()
            val sounds = full.sounds.mapNotNull { (kind, sound) ->
                val files = sound.files.filterIndexed { take, name -> ensureFile(File(dir, name), profile, kind, take) }
                if (files.isEmpty()) null else kind to sound.copy(files = files)
            }.toMap()
            if (KeySound.LETTER !in sounds) return null
            val pack = full.copy(sounds = sounds)
            if (writeAtomically(File(dir, SoundPack.MANIFEST), pack.toJson().toByteArray())) pack else null
        } catch (e: IOException) {
            null
        }
    }

    /** Whether [file] holds take [take] of [kind]: rendered and written now if it was not there. */
    private fun ensureFile(file: File, profile: SoundProfile, kind: KeySound, take: Int): Boolean {
        if (file.length() > 0) return true
        val samples = SoundSynth.render(profile, kind, take) ?: return false
        return writeAtomically(file, Wav.encode(samples))
    }

    /** Writes [bytes] to a temporary file and renames it to [file], so a half-written file is never read. */
    private fun writeAtomically(file: File, bytes: ByteArray): Boolean {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (file.exists()) file.delete()
        return tmp.renameTo(file)
    }
}
