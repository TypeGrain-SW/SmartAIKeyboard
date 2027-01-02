package com.github.dm17ryk.smartaikeyboard.packs

import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.engine.pack.SpeechEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.StrictFields
import com.github.dm17ryk.smartaikeyboard.engine.pack.StrictJson
import java.io.File
import java.io.IOException
import org.json.JSONObject

/**
 * The speech models of the signed catalogue on this phone (#997), with the packs' downloader. In [root]:
 * - `<id>/` is an installed model with its [DEFINITION], given this name in one rename once all of it is written
 *   and checked;
 * - `.download/` holds a zip that is not whole yet, for the next try to go on from;
 * - `.tmp/` is work in progress, and for a moment the version an update takes the place of: `<id>.old` ([putBack]).
 *
 * Every method but [partial] waits for the network or the disk. One [install] at a time.
 */
class SpeechStore(private val root: File, private val packs: PackStore) {
    private val tmp = File(root, ".tmp")
    private val downloads = File(root, ".download")

    /** Held while a model's folder changes its place. */
    private val places = Any()

    fun fetchCatalog(): CatalogAnswer = packs.fetchCatalog()

    /** The models of the last catalogue read; none before the user asked for the list. */
    fun offers(): List<SpeechEntry> = packs.keptCatalog()?.speech.orEmpty()

    /** The catalogue entry a model in [root] was installed from; null without one. */
    fun definition(id: String): SpeechEntry? = try {
        val file = File(File(root, id), DEFINITION)
        val map = if (file.isFile && file.length() <= PackCatalog.MAX_BYTES) StrictJson.parse(file.readText()) as? Map<*, *> else null
        map?.let {
            @Suppress("UNCHECKED_CAST")
            val raw = it as Map<String, Any?>
            val fields = StrictFields("model", raw)
            fields.string("kind", 32)
            SpeechEntry.read(fields, raw) { true }?.takeIf { entry -> entry.id == id }
        }
    } catch (e: Exception) { // a damaged file: as if there were none
        null
    }

    /** The folders of the models installed from a catalogue. */
    fun installedIds(): List<String> {
        putBack()
        return root.list().orEmpty().filter { SpeechEntry.isId(it) && File(File(root, it), DEFINITION).isFile }
    }

    /** How much of [id]'s zip is here from a download that did not end, in bytes; 0 for nothing. */
    fun partial(id: String): Long = parts(id).sumOf { it.length() }

    /** Deletes what is here of [id]'s download, also what a killed process left of unpacking it. Not during its install. */
    fun deletePartial(id: String): Boolean {
        File(tmp, id).deleteRecursively()
        return parts(id).map { it.delete() }.all { it }
    }

    /** Deletes the parts of the models that are not in [ids]: one the catalogue took back has no card to remove it on. */
    fun keepPartials(ids: Set<String>) {
        downloads.listFiles().orEmpty().filter { idOf(it) !in ids }.forEach { it.delete() }
        clearWork(except = ids)
    }

    /** Deletes the work in progress, but for the models [except]: never an installed model that could not be put back. */
    private fun clearWork(except: Set<String> = emptySet()) {
        putBack()
        tmp.listFiles().orEmpty().filter { it.name !in except && !it.name.endsWith(OLD) }.forEach { it.deleteRecursively() }
    }

    /**
     * An installed model whose update was killed between its two renames ([putIn]) gets its place back. Where the new version is
     * in, the old one goes: it must not come back when the user removes the model.
     */
    private fun putBack() = synchronized(places) {
        tmp.listFiles().orEmpty().filter { it.name.endsWith(OLD) }.forEach { old ->
            val place = File(root, old.name.removeSuffix(OLD))
            if (place.exists()) old.deleteRecursively() else old.renameTo(place)
        }
    }

    private fun parts(id: String): List<File> = downloads.listFiles().orEmpty().filter { idOf(it) == id }

    private fun idOf(part: File): String = part.name.removeSuffix(PART).substringBeforeLast('_')

    /**
     * Downloads [entry]'s zip, going on where a broken download stopped, checks it and installs it. [progress] gets
     * the bytes done of [SpeechEntry.size]. [whenFree] runs the change of the folders while nobody reads an older version
     * of the model, and returns once it is done.
     */
    fun install(
        entry: SpeechEntry, progress: (Long) -> Unit, cancelled: () -> Boolean, whenFree: (() -> Unit) -> Unit = { it() },
    ): FileAnswer {
        clearWork()
        val part = File(downloads, "${entry.id}_${entry.sha256.take(16)}$PART")
        parts(entry.id).filter { it != part }.forEach { it.delete() } // of another version
        // The zip stays until it is unpacked, so both need room.
        val got = packs.fetchFile(entry.id, entry.urls, entry.size, entry.sha256, part, entry.unpacked, progress, cancelled)
        if (got != FileAnswer.Done) return got
        return try {
            val folder = File(tmp, entry.id)
            val unpacked = packs.unpackListed(entry.id, part, entry.files, folder, cancelled)
            if (unpacked != FileAnswer.Done) {
                // The right zip with other contents never becomes right.
                if (unpacked == FileAnswer.Failed(PackFailure.BROKEN)) part.delete()
                return unpacked
            }
            File(folder, DEFINITION).writeText(JSONObject(entry.raw).toString())
            var isIn = false
            whenFree { isIn = putIn(folder, File(root, entry.id)) }
            if (!isIn) throw IOException("not renamed")
            part.delete()
            FileAnswer.Done
        } catch (e: IOException) {
            FileAnswer.Failed(PackFailure.STORAGE)
        } finally {
            clearWork()
            tmp.delete() // when empty
        }
    }

    /** [folder] takes the [place] of the version there, which stays when that fails. */
    private fun putIn(folder: File, place: File): Boolean = synchronized(places) {
        val old = File(tmp, "${place.name}$OLD")
        if (place.exists() && !place.renameTo(old)) false else folder.renameTo(place).also { if (!it) old.renameTo(place) }
    }

    private companion object {
        const val OLD = ".old"
        const val DEFINITION = "model.json"
        const val PART = ".part"
    }
}
