package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * The user's own sound packs (#542), in the #529 format, so they play like the built-in ones: each in its
 * folder files/[DIR]/<id>/ (a manifest and WAV files), in the app's private storage. The folder is left out
 * of Android backup and device transfer (backup_rules.xml, data_extraction_rules.xml), as the background
 * photo is: these are recordings the user made.
 *
 * A pack plays its letters' takes in turn ([SoundPack.inTurn]); the function keys play the same takes
 * [FUNCTION_PITCH] lower; Space, Enter and Delete play their own when the pack has them, else a letter's.
 */
object UserPacks {
    /** The folder under the app's files that holds the packs. */
    const val DIR = "my_sounds"
    /** Every own pack's id starts with this, then a number: mine_1, mine_2... */
    const val ID_PREFIX = "mine_"
    /** The function keys (Shift, 123...) play the letters' takes at this rate: a little lower (about 2 semitones). */
    const val FUNCTION_PITCH = 0.9f

    fun root(ctx: Context): File = File(ctx.filesDir, DIR)

    /** Whether [id] is the id of an own pack (it may not be on this phone). */
    fun isId(id: String?): Boolean =
        id != null && id.startsWith(ID_PREFIX) && id.length in ID_PREFIX.length + 1..ID_PREFIX.length + 9 &&
            id.substring(ID_PREFIX.length).all { it in '0'..'9' }

    fun dir(root: File, id: String): File = File(root, id)

    fun exists(root: File, id: String): Boolean {
        recoverOnce(root)
        return isId(id) && File(dir(root, id), SoundPack.MANIFEST).isFile
    }

    fun exists(ctx: Context, id: String): Boolean = exists(root(ctx), id)

    /** The own packs in [root] that can be played, oldest first. */
    fun list(root: File): List<SoundPack> {
        recoverOnce(root)
        return root.listFiles().orEmpty().filter { isId(it.name) }.mapNotNull { SoundPack.read(it) }.sortedBy { number(it.id) }
    }

    /** The folders already [recover]ed in this process. */
    private val recovered = HashSet<String>()

    /**
     * [recover]s [root] the first time this process reads or writes its packs, before any save of this process
     * can be under way: one cut off half-way is from an earlier process.
     */
    private fun recoverOnce(root: File) {
        synchronized(recovered) {
            if (recovered.add(root.absolutePath)) recover(root)
        }
    }

    /**
     * Finishes a save the system cut off (#577 review): [write] moves the saved pack aside as <id>.old, puts the
     * new one in its place, then deletes the old one. A pack left only as <id>.old goes back in its place; an
     * <id>.old beside a whole pack, and any half-written <id>.part, are deleted.
     */
    internal fun recover(root: File) {
        for (f in root.listFiles().orEmpty()) {
            val old = f.name.removeSuffix(".old")
            val part = f.name.removeSuffix(".part")
            when {
                old != f.name && isId(old) -> {
                    val target = dir(root, old)
                    if (File(target, SoundPack.MANIFEST).isFile) {
                        f.deleteRecursively()
                    } else {
                        target.deleteRecursively()
                        f.renameTo(target)
                    }
                }
                part != f.name && isId(part) -> f.deleteRecursively()
            }
        }
    }

    /** The id for a new pack in [root]: one more than the highest there. */
    fun newId(root: File): String {
        val highest = root.listFiles().orEmpty().map { it.name.substringBefore('.') }.filter(::isId).maxOfOrNull(::number) ?: 0L
        return "$ID_PREFIX${highest + 1}"
    }

    /**
     * The manifest of a pack [id] named [name] whose sounds are in [groups] (one per sound, in order): the
     * letters' files in turn, and the function keys on them, lower; null without a letter sound.
     */
    fun manifest(id: String, name: String?, groups: List<PieceGroup>): SoundPack? {
        val sounds = PieceGroup.entries.mapNotNull { g ->
            val count = groups.count { it == g }
            if (count == 0) null else g.kind to PackSound(List(count) { BuiltInPacks.fileName(g.kind, it) })
        }.toMap().toMutableMap()
        val letters = sounds[KeySound.LETTER] ?: return null
        sounds[KeySound.FUNCTION] = letters.copy(pitch = FUNCTION_PITCH)
        return SoundPack(id, sounds, name = SoundPack.cleanName(name), inTurn = true)
    }

    /**
     * Saves [pieces] (each sound's samples at [rate], and its group) as the pack [id] named [name], in place
     * of any pack with that id; null when it has no letter sound or could not be written. The new folder is
     * written whole first and then put in place, so the keyboard never reads half a pack.
     */
    fun write(root: File, id: String, name: String?, rate: Int, pieces: List<Pair<FloatArray, PieceGroup>>): SoundPack? {
        require(isId(id)) { "not an own pack id: $id" }
        val pack = manifest(id, name, pieces.map { it.second }) ?: return null
        recoverOnce(root)
        val part = File(root, "$id.part")
        val old = File(root, "$id.old")
        return try {
            part.deleteRecursively()
            if (!part.mkdirs()) return null
            val taken = HashMap<PieceGroup, Int>()
            for ((samples, group) in pieces) {
                val take = taken.getOrDefault(group, 0)
                taken[group] = take + 1
                File(part, BuiltInPacks.fileName(group.kind, take)).writeBytes(Wav.encode(samples, rate))
            }
            File(part, SoundPack.MANIFEST).writeText(pack.toJson())
            val target = dir(root, id)
            old.deleteRecursively()
            if (target.exists() && !target.renameTo(old)) return null
            if (!part.renameTo(target)) {
                old.renameTo(target) // put the old pack back
                return null
            }
            old.deleteRecursively()
            pack
        } catch (e: IOException) {
            null
        } finally {
            part.deleteRecursively()
        }
    }

    /** Gives the pack [id] the name [name]; the renamed pack, or null when it is not there or could not be written. */
    fun rename(root: File, id: String, name: String?): SoundPack? {
        val dir = dir(root, id)
        val pack = SoundPack.read(dir)?.copy(name = SoundPack.cleanName(name)) ?: return null
        return try {
            val tmp = File(dir, SoundPack.MANIFEST + ".tmp")
            val file = File(dir, SoundPack.MANIFEST)
            tmp.writeText(pack.toJson())
            // A rename over a file replaces it on Android; where it does not (a JVM on Windows), delete first.
            if (tmp.renameTo(file) || (file.delete() && tmp.renameTo(file))) pack else null
        } catch (e: IOException) {
            null
        }
    }

    /** Deletes the pack [id], every file of it. */
    fun delete(root: File, id: String): Boolean = isId(id) && dir(root, id).deleteRecursively()

    /**
     * The sounds of the pack [id], to edit: each take of each group (in the order of [PieceGroup]) as samples
     * and its group, and their rate; null when the pack cannot be read.
     */
    fun pieces(root: File, id: String): Pair<Int, List<Pair<FloatArray, PieceGroup>>>? {
        recoverOnce(root)
        val dir = dir(root, id)
        val pack = SoundPack.read(dir) ?: return null
        var rate = 0
        val out = mutableListOf<Pair<FloatArray, PieceGroup>>()
        for (group in PieceGroup.entries) {
            for (file in pack.sounds[group.kind]?.files.orEmpty()) {
                val pcm = try {
                    Wav.decode(File(dir, file).readBytes())
                } catch (e: IOException) {
                    null
                } ?: return null
                if (rate == 0) rate = pcm.rate
                out += pcm.samples to group
            }
        }
        return if (out.isEmpty()) null else rate to out
    }

    private fun number(id: String): Long = id.substring(ID_PREFIX.length).toLongOrNull() ?: 0L
}
