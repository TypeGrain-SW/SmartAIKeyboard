package com.github.dm17ryk.smartaikeyboard.packs

import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.ManifestResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackFile
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackVerifier
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpRequest
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipFile
import kotlin.concurrent.withLock

/** Why the catalogue or a pack could not be had. */
enum class PackFailure {
    /** No answer, or the connection was lost. */
    NETWORK,
    /** The server's answer is not the file. */
    SERVER,
    /** The file is not the one the signed catalogue lists. */
    WRONG_FILE,
    /** The right file, but not a pack this app takes. */
    BROKEN,
    /** No room on the phone, or it could not be written. */
    STORAGE,
    CANCELLED,
}

/** What [PackStore.fetchCatalog] gave. */
sealed interface CatalogAnswer {
    data class Ok(val catalog: PackCatalog) : CatalogAnswer

    /** There is no address to ask ([LanguagePacks.CATALOG_ADDRESS]): nothing was requested. */
    data object Off : CatalogAnswer
    data class Failed(val failure: PackFailure) : CatalogAnswer

    /** The files came, but are not believed: [why] is never [CatalogResult.Ok]. */
    data class Refused(val why: CatalogResult) : CatalogAnswer
}

/** What [PackStore.fetchFile] and [PackStore.unpackListed] gave. */
sealed interface FileAnswer {
    data object Done : FileAnswer

    /** The user's network rule says wait; what came is kept. */
    data class Waiting(val decision: NetworkRule.Decision) : FileAnswer

    /** [missing]: how many bytes of room the phone lacks, where that is why; 0 when it is not known. */
    data class Failed(val failure: PackFailure, val missing: Long = 0) : FileAnswer
}

/** What [PackStore.install] gave. */
sealed interface InstallAnswer {
    data class Installed(val pack: PackSource) : InstallAnswer

    /** This version or a later one is on the phone: nothing was requested. */
    data class AlreadyThere(val pack: PackSource) : InstallAnswer

    /** There is no address to ask ([LanguagePacks.CATALOG_ADDRESS]): nothing was requested. */
    data object Off : InstallAnswer

    /** The pack is for a newer app. */
    data object TooNew : InstallAnswer

    /** The user's network rule says wait (Wi-Fi only), before the download or in it; nothing of it is kept. */
    data class Waiting(val decision: NetworkRule.Decision) : InstallAnswer

    /** [missing]: how many bytes of room the phone lacks, where that is why; 0 when it is not known. */
    data class Failed(val failure: PackFailure, val missing: Long = 0) : InstallAnswer
}

/**
 * The language packs of this phone (#945): fetches the signed catalogue, downloads, installs and
 * removes a pack, and finds the installed ones. It does only what it is asked to, never on its own.
 * Every method but [installed] waits for the network or the disk: never call it on the main thread.
 *
 * In [dir]:
 * - `<id>/<version>/` is an installed pack. It gets this name in one rename, once all of it is
 *   written and checked, so a killed process leaves the old pack or the new one, never a half one;
 *   The words compiled on this phone are put there later ([PackLexicons]). Until that is done the version
 *   is marked `unfinished`: a process killed meanwhile may have been told to cancel (#1032), so the next
 *   start deletes it and keeps the version before it;
 * - `.tmp/` is work in progress, emptied before the next work and at the first look after a start;
 * - `serial` is the serial of the last catalogue read ([PackCatalog.serial]).
 *
 * A request is the plain address of a file and nothing else.
 */
class PackStore(
    private val dir: File,
    /** Must take https only, and no redirect to another host but that of the spare address. */
    private val client: HttpClient,
    /** The catalogue's address; its signature is at the same one with [SIGNATURE_SUFFIX]. Empty: off. */
    private val catalogAddress: String,
    private val network: () -> NetworkRule.Decision,
    private val freeBytes: () -> Long,
    /** What is wrong with a pack, for the debug log. */
    private val report: (String) -> Unit = {},
    /** Told of the packs that can be used when they are first read and each time they change, under this store's lock. */
    private val changed: (List<PackSource>) -> Unit = {},
    private val readCatalog: (InputStream, InputStream, Long) -> CatalogResult = PackCatalog::read,
    /** Whether the keyboard has keys for the language of a pack. One without them never takes the place of a version that has. */
    private val canType: (PackSource) -> Boolean = { true },
    /**
     * Compiles the words of a pack that has its place ([PackLexicons.prepare]), and gives up when the second one says
     * that the install is cancelled. The pack is installed whether the words could be compiled or not.
     */
    private val prepare: (PackSource, cancelled: () -> Boolean) -> Unit = { _, _ -> },
    /** Another address of the catalogue, asked only when [catalogAddress] does not answer (#1040). Empty: none. */
    private val spareAddress: String = "",
) {
    /**
     * Ends the work in progress with [failure]; [noAnswer]: the server could not be reached, or said that it cannot answer now;
     * [missing]: the bytes of room that lack.
     */
    private class Stop(
        val failure: PackFailure, val noAnswer: Boolean = failure == PackFailure.NETWORK, val missing: Long = 0,
    ) : Exception()

    /** Ends a download because the network rule now says wait. */
    private class Wait(val decision: NetworkRule.Decision) : Exception()

    /** Held by the one piece of work that writes in [dir]. */
    private val work = ReentrantLock()
    private val tmp = File(dir, ".tmp")
    private val serialFile = File(dir, "serial")

    @Volatile private var packs: List<PackSource>? = null

    /**
     * The packs that can be used, by id: of each language the latest version this app reads. A broken
     * pack, and one for a newer app (this one was downgraded), is left out and stays where it is.
     * Kept after the first call, which reads the manifests; it never waits for a download.
     */
    fun installed(): List<PackSource> = packs ?: synchronized(this) {
        packs ?: find().also { found ->
            packs = found
            changed(found)
            // Nothing of an older version is in use yet. Not while another thread installs: it cleans up itself.
            if (work.tryLock()) try { tidy(found) } finally { work.unlock() }
        }
    }

    /**
     * Fetches the catalogue, checks its signature and serial, and keeps the serial. The spare address is asked for both
     * files when the main one does not answer for one of them; what is refused from the main one is not asked for again.
     */
    fun fetchCatalog(): CatalogAnswer {
        if (catalogAddress.isEmpty()) return CatalogAnswer.Off
        return try {
            val (signature, catalog) = try {
                fetchPair(catalogAddress)
            } catch (e: Stop) {
                if (!e.noAnswer || spareAddress.isEmpty()) throw e
                fetchPair(spareAddress)
            }
            work.withLock {
                val last = lastSerial()
                val result = readCatalog(catalog.inputStream(), signature.inputStream(), last)
                if (result !is CatalogResult.Ok) return CatalogAnswer.Refused(result)
                keepCatalog(catalog, signature)
                if (result.catalog.serial != last) saveSerial(result.catalog.serial)
                CatalogAnswer.Ok(result.catalog)
            }
        } catch (e: Stop) {
            CatalogAnswer.Failed(e.failure)
        }
    }

    /**
     * The catalogue of the last good [fetchCatalog], its signature checked again; null when there is none. The speech
     * models (#997) are offered from it after a restart, without a request.
     */
    fun keptCatalog(): PackCatalog? = try {
        val catalog = File(dir, KEPT)
        val signature = File(dir, KEPT + SIGNATURE_SUFFIX)
        if (!catalog.isFile || !signature.isFile) null
        else catalog.inputStream().use { c -> signature.inputStream().use { s -> readCatalog(c, s, 0) } }
            .let { (it as? CatalogResult.Ok)?.catalog }
    } catch (e: IOException) {
        null
    }

    /** Only for offers after a restart, so a phone that cannot keep it is none the worse now. */
    private fun keepCatalog(catalog: ByteArray, signature: ByteArray) {
        try {
            dir.mkdirs()
            File(dir, KEPT).writeBytes(catalog)
            File(dir, KEPT + SIGNATURE_SUFFIX).writeBytes(signature)
        } catch (e: IOException) {
            report("the catalogue was not kept: ${e.message}")
        }
    }

    /**
     * Downloads a big file (#997) to [part], going on from what is there, from the first of [urls] that gives the
     * file of [size] bytes and [sha256]. [part] stays after a lost connection, a wait or a cancel; a wrong file is
     * deleted. [after]: the room needed once it is here. Not under the packs' lock: it takes minutes.
     */
    fun fetchFile(
        what: String,
        urls: List<String>,
        size: Long,
        sha256: String,
        part: File,
        after: Long,
        progress: (Long) -> Unit,
        cancelled: () -> Boolean,
    ): FileAnswer = answering {
        storing { if (!part.parentFile!!.isDirectory && !part.parentFile!!.mkdirs()) throw IOException("no folder") }
        if (part.length() > size) part.delete()
        room(size - part.length() + after)
        var failure = PackFailure.NETWORK
        for (address in urls) {
            try {
                if (part.length() < size) resume(address, part, size, progress, cancelled)
                if (storing { sha256Of(part) } == sha256) return@answering
                part.delete()
                report("$what: wrong file")
                failure = PackFailure.WRONG_FILE
            } catch (e: IOException) {
                failure = PackFailure.NETWORK // closing the connection failed
            } catch (e: Stop) {
                if (e.failure == PackFailure.STORAGE || e.failure == PackFailure.CANCELLED) throw e
                failure = e.failure
            }
        }
        throw Stop(failure)
    }

    /** Unpacks exactly [files] of [zip] into [folder], each checked; other entries of the zip are left where they are. */
    fun unpackListed(what: String, zip: File, files: Map<String, PackFile>, folder: File, cancelled: () -> Boolean): FileAnswer = answering {
        val pack = try {
            ZipFile(zip)
        } catch (e: IOException) {
            throw broken(what, "not a zip: ${e.message}")
        }
        pack.use {
            storing { if (!folder.isDirectory && !folder.mkdirs()) throw IOException("no folder") }
            for ((name, file) in files) {
                if (cancelled()) throw Stop(PackFailure.CANCELLED)
                val zipped = pack.getEntry(name) ?: throw broken(what, "$name is missing")
                reading(what) { pack.getInputStream(zipped) }.use { copy(it, File(folder, name), file, what) }
            }
        }
    }

    private inline fun answering(work: () -> Unit): FileAnswer = try {
        work()
        FileAnswer.Done
    } catch (e: Stop) {
        FileAnswer.Failed(e.failure, e.missing)
    } catch (e: Wait) {
        FileAnswer.Waiting(e.decision)
    }

    /** One request for the rest of [part]: a server that takes no range sends the whole file, which then starts again. */
    private fun resume(address: String, part: File, size: Long, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        askNetwork()
        val have = part.length()
        // No gzip: the ranges and the sizes are the file's own.
        val headers = buildMap {
            put("Accept-Encoding", "identity")
            if (have > 0) put("Range", "bytes=$have-")
        }
        val response = online { client.open(HttpRequest(address, headers)) }
        response.use {
            val goesOn = have > 0 && it.code == HTTP_PARTIAL && it.header("content-range")?.startsWith("bytes $have-") == true
            if (!goesOn && it.code != HTTP_OK) {
                // Only a range the file does not have says that what is here is wrong: a busy server keeps it.
                if (have > 0 && (it.code == HTTP_PARTIAL || it.code == HTTP_NO_RANGE)) part.delete()
                throw Stop(PackFailure.SERVER)
            }
            write(part, append = goesOn) { out ->
                val buffer = ByteArray(BLOCK)
                var done = if (goesOn) have else 0L
                var ask = done + ASK_EACH
                progress(done)
                while (done <= size) {
                    if (cancelled()) throw Stop(PackFailure.CANCELLED)
                    // A connection gives some KB at a time, and asking Android takes longer than reading them.
                    if (done >= ask) {
                        askNetwork()
                        ask = done + ASK_EACH
                    }
                    val n = online { it.body.read(buffer, 0, minOf(buffer.size.toLong(), size + 1 - done).toInt()) }
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    progress(minOf(done, size))
                }
                if (done < size) throw Stop(PackFailure.NETWORK)
            }
        }
        if (part.length() > size) {
            part.delete()
            throw Stop(PackFailure.WRONG_FILE)
        }
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val buffer = ByteArray(BLOCK)
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Downloads the pack [entry] of the catalogue and installs it. [progress] gets the bytes done of
     * [CatalogEntry.size]; [cancelled] is asked between blocks and while the words are compiled (#1022), and
     * nothing of the pack is kept then. An older version stays on the disk until the next start of the app: the
     * keyboard may be reading it. It is the one [installed] gives until the words of the new one are compiled.
     */
    fun install(entry: CatalogEntry, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }): InstallAnswer {
        if (catalogAddress.isEmpty()) return InstallAnswer.Off
        if (entry.tooNew) return InstallAnswer.TooNew
        return work.withLock {
            installed().firstOrNull { it.id == entry.id && it.manifest.version >= entry.version }
                ?.let { return InstallAnswer.AlreadyThere(it) }
            try {
                askNetwork()
                emptyTmp()
                val zip = File(tmp, "pack.zip")
                download(entry, zip, progress, cancelled)
                val folder = File(tmp, "pack")
                unpack(zip, entry, folder)
                if (PackSource.load(folder, entry.id).source?.let(canType) != true) throw broken(entry, NO_KEYS)
                if (cancelled()) throw Stop(PackFailure.CANCELLED)
                write(File(folder, UNFINISHED)) {}
                put(folder, entry)
                val pack = usable(File(dir, entry.id), entry.version) ?: throw Stop(PackFailure.STORAGE)
                prepare(pack, cancelled)
                if (cancelled()) {
                    discard(pack)
                    throw Stop(PackFailure.CANCELLED)
                }
                if (!File(pack.dir, UNFINISHED).delete()) {
                    discard(pack)
                    throw Stop(PackFailure.STORAGE)
                }
                rescan()
                InstallAnswer.Installed(pack)
            } catch (e: Stop) {
                InstallAnswer.Failed(e.failure, e.missing)
            } catch (e: Wait) {
                InstallAnswer.Waiting(e.decision)
            } finally {
                tmp.deleteRecursively()
            }
        }
    }

    /** Removes every version of the language [id]'s pack. False when something of it could not be deleted. */
    fun remove(id: String): Boolean {
        if (!LanguageManifest.isLanguageId(id)) return false
        return work.withLock { delete(File(dir, id)) }
    }

    /**
     * Takes back the install of [pack], cancelled when it had just ended (#1022): the version before it is in use
     * again, when there was one. False when something of [pack] could not be deleted.
     */
    fun undo(pack: PackSource): Boolean = work.withLock { discard(pack) }

    /** Deletes [pack] and no other version of its language. */
    private fun discard(pack: PackSource): Boolean = delete(pack.dir).also {
        File(dir, pack.id).delete() // only when it is empty
    }

    private fun delete(folder: File): Boolean {
        tmp.deleteRecursively()
        // Out of the way in one step: a killed process does not leave half a pack.
        if (folder.exists() && !(tmp.mkdirs() && folder.renameTo(File(tmp, folder.name)))) folder.deleteRecursively()
        tmp.deleteRecursively()
        rescan()
        return !folder.exists()
    }

    // --- what is on the phone ---

    private fun rescan(): List<PackSource> = synchronized(this) { find().also { packs = it; changed(it) } }

    private fun find(): List<PackSource> = dir.listFiles().orEmpty()
        .filter { it.isDirectory && LanguageManifest.isLanguageId(it.name) }.sortedBy { it.name }
        .mapNotNull { folder -> versions(folder).filterNot { unfinished(folder, it) }.sortedDescending().firstNotNullOfOrNull { usable(folder, it) } }

    private fun unfinished(folder: File, version: Int) = File(folder, "$version/$UNFINISHED").exists()

    private fun versions(folder: File): List<Int> =
        folder.list().orEmpty().filter(VERSION::matches).mapNotNull(String::toIntOrNull)

    /** The pack in [folder]/[version], or null, reported, when this app cannot use it. */
    private fun usable(folder: File, version: Int): PackSource? {
        val place = File(folder, "$version")
        val loaded = PackSource.load(place, folder.name)
        val source = loaded.source
        val problem = when {
            source == null -> when (val result = loaded.result) {
                is ManifestResult.TooNew -> "needs format ${result.minFormat}"
                is ManifestResult.Broken -> result.reason
                is ManifestResult.Ok -> "no source"
            }
            source.manifest.version != version -> "is version ${source.manifest.version}"
            // Each file's SHA-256 was checked when it was installed; a size shows a file lost or cut since.
            else -> source.manifest.files.entries.firstOrNull { (name, file) -> File(place, name).length() != file.bytes || !File(place, name).isFile }
                ?.let { "${it.key} is not whole" } ?: NO_KEYS.takeIf { !canType(source) }
        }
        if (problem == null) return source
        report("${folder.name} $version: $problem")
        return null
    }

    /** Deletes what a killed process left, and the versions older than the ones in use. */
    private fun tidy(used: List<PackSource>) {
        tmp.deleteRecursively()
        for (folder in dir.listFiles().orEmpty().filter { LanguageManifest.isLanguageId(it.name) }) {
            val left = versions(folder).filter { unfinished(folder, it) }
            if (left.isEmpty()) continue
            left.forEach { File(folder, "$it").deleteRecursively() }
            folder.delete() // only when it is empty
        }
        for (pack in used) {
            val folder = File(dir, pack.id)
            versions(folder).filter { it < pack.manifest.version }.forEach { File(folder, "$it").deleteRecursively() }
        }
    }

    // --- the catalogue's serial ---

    /** 0 when there is none, or it is damaged: a phone that could never read a catalogue again would be worse. */
    private fun lastSerial(): Long = storing {
        if (serialFile.isFile) serialFile.readText().trim().toLongOrNull()?.takeIf { it > 0 } ?: 0 else 0
    }

    private fun saveSerial(serial: Long) = storing {
        emptyTmp()
        val next = File(tmp, "serial")
        write(next) { it.write("$serial\n".toByteArray()) }
        if (!next.renameTo(serialFile) && !(serialFile.delete() && next.renameTo(serialFile))) throw IOException("not renamed")
        tmp.deleteRecursively()
        Unit
    }

    // --- download ---

    private fun askNetwork() {
        network().takeIf { it != NetworkRule.Decision.GO }?.let { throw Wait(it) }
    }

    /** The signature and the catalogue at [address], always both from one place. */
    private fun fetchPair(address: String): Pair<ByteArray, ByteArray> =
        fetch(address + SIGNATURE_SUFFIX, MAX_SIGNATURE_BYTES) to fetch(address, PackCatalog.MAX_BYTES)

    private fun fetch(address: String, limit: Int): ByteArray = online {
        open(address).use { LanguageManifest.readAtMost(it.body, limit) }
    } ?: throw Stop(PackFailure.SERVER)

    private fun open(address: String): HttpResponse {
        val response = online { client.open(HttpRequest(address)) }
        if (response.code == HTTP_OK) return response
        response.close()
        throw Stop(PackFailure.SERVER, noAnswer = response.code >= HTTP_SERVER_ERROR)
    }

    /** Downloads [entry]'s zip to [zip] from the first of its addresses that gives the right file. */
    private fun download(entry: CatalogEntry, zip: File, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        room(entry.size)
        var failure = PackFailure.NETWORK
        for (address in entry.urls) {
            askNetwork() // Wi-Fi may have gone with the connection that failed
            try {
                open(address).use { save(it, entry, zip, progress, cancelled) }
                val result = storing { zip.inputStream().use { PackVerifier.check(it, entry) } }
                if (result == PackVerifier.Result.OK) return
                report("${entry.id} ${entry.version}: $result")
                failure = PackFailure.WRONG_FILE
            } catch (e: IOException) {
                failure = PackFailure.NETWORK // closing the connection failed
            } catch (e: Stop) {
                if (e.failure == PackFailure.STORAGE || e.failure == PackFailure.CANCELLED) throw e
                failure = e.failure
            }
        }
        throw Stop(failure)
    }

    /** Writes at most one byte more than [entry]'s size: [PackVerifier] then refuses the file. */
    private fun save(response: HttpResponse, entry: CatalogEntry, zip: File, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        write(zip) { out ->
            val buffer = ByteArray(BLOCK)
            var done = 0L
            while (done <= entry.size) {
                if (cancelled()) throw Stop(PackFailure.CANCELLED)
                askNetwork()
                val n = online { response.body.read(buffer, 0, minOf(buffer.size.toLong(), entry.size + 1 - done).toInt()) }
                if (n < 0) break
                out.write(buffer, 0, n)
                done += n
                progress(minOf(done, entry.size))
            }
            // A connection that ends early is not a wrong file: the same address may give it whole next time.
            if (done < entry.size) throw Stop(PackFailure.NETWORK)
        }
    }

    // --- install ---

    /**
     * Unpacks [zip], already checked against [entry], into [folder]: the manifest and exactly the files
     * it lists. Their names are only those the manifest reader takes, so none leads out of [folder],
     * and none is code.
     */
    private fun unpack(zip: File, entry: CatalogEntry, folder: File) {
        val pack = try {
            ZipFile(zip)
        } catch (e: IOException) {
            throw broken(entry, "not a zip: ${e.message}")
        }
        pack.use {
            val manifestEntry = pack.getEntry(PackSource.MANIFEST) ?: throw broken(entry, "no manifest")
            val bytes = reading(entry) { pack.getInputStream(manifestEntry).use { LanguageManifest.readAtMost(it, LanguageManifest.MAX_BYTES) } }
                ?: throw broken(entry, "the manifest is too big")
            val manifest = when (val result = LanguageManifest.read(bytes, entry.id)) {
                is ManifestResult.Ok -> result.manifest
                else -> throw broken(entry, "$result")
            }
            if (manifest.version != entry.version) throw broken(entry, "it is version ${manifest.version}")
            if (pack.size() != manifest.files.size + 1) throw broken(entry, "it holds other files than it lists")
            room(manifest.files.values.sumOf { it.bytes } + PackLexicons.diskRoom(manifest.files.filterKeys { it in COMPILED }.values.sumOf { it.bytes }))
            for ((name, file) in manifest.files) {
                val zipped = pack.getEntry(name) ?: throw broken(entry, "$name is missing")
                val target = File(folder, name)
                storing { if (!target.parentFile!!.isDirectory && !target.parentFile!!.mkdirs()) throw IOException("no folder") }
                reading(entry) { pack.getInputStream(zipped) }.use { copy(it, target, file, "${entry.id} ${entry.version}") }
            }
            storing { folder.mkdirs() }
            write(File(folder, PackSource.MANIFEST)) { it.write(bytes) }
        }
    }

    private fun copy(from: InputStream, target: File, file: PackFile, what: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        var left = file.bytes
        write(target) { out ->
            val buffer = ByteArray(BLOCK)
            while (true) {
                val n = reading(what) { from.read(buffer) }
                if (n < 0) break
                left -= n
                if (left < 0) throw broken(what, "${target.name} is longer than listed")
                digest.update(buffer, 0, n)
                out.write(buffer, 0, n)
            }
        }
        if (left != 0L || digest.digest().joinToString("") { "%02x".format(it) } != file.sha256) {
            throw broken(what, "${target.name} is not the file listed")
        }
    }

    /** Gives the finished [folder] its place. What is there already is no usable pack ([install] asked). */
    private fun put(folder: File, entry: CatalogEntry) = storing {
        val place = File(dir, "${entry.id}/${entry.version}")
        if (place.exists() && !place.renameTo(File(tmp, "old"))) place.deleteRecursively()
        place.parentFile!!.mkdirs()
        if (!folder.renameTo(place)) throw IOException("not renamed")
    }

    // --- failures ---

    private fun broken(entry: CatalogEntry, problem: String): Stop = broken("${entry.id} ${entry.version}", problem)

    private fun broken(what: String, problem: String): Stop {
        report("$what: $problem")
        return Stop(PackFailure.BROKEN)
    }

    private fun room(bytes: Long) {
        val missing = bytes + SPARE_BYTES - freeBytes()
        if (missing > 0) throw Stop(PackFailure.STORAGE, missing = missing)
    }

    private fun emptyTmp() = storing {
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) throw IOException("no folder")
    }

    /** Writes [file] whole, onto the disk itself: a rename that follows never names a file still on its way. */
    private fun write(file: File, append: Boolean = false, content: (OutputStream) -> Unit) = storing {
        FileOutputStream(file, append).use {
            content(it)
            it.fd.sync()
        }
    }

    private inline fun <T> storing(block: () -> T): T = failing(PackFailure.STORAGE, block)

    private inline fun <T> online(block: () -> T): T = failing(PackFailure.NETWORK, block)

    private inline fun <T> reading(entry: CatalogEntry, block: () -> T): T = reading("${entry.id} ${entry.version}", block)

    private inline fun <T> reading(what: String, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw broken(what, "unreadable: ${e.message}")
    }

    private inline fun <T> failing(failure: PackFailure, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw Stop(failure)
    }

    companion object {
        const val SIGNATURE_SUFFIX = ".sig"

        /** The room that stays free on the phone after a download or an install. */
        const val SPARE_BYTES = 100L * 1024 * 1024

        /** More than any signature: [PackCatalog.read] has the exact limit. */
        private const val MAX_SIGNATURE_BYTES = 1024
        /** The files [prepare] compiles. */
        private val COMPILED = listOf(LanguageEntry.WORDS, LanguageEntry.BIGRAMS).map(LanguageManifest::fileOf)
        /** In a version's folder from before it has that name until its install is through. */
        private const val UNFINISHED = "unfinished"
        private const val NO_KEYS = "no layout that can be read"
        private const val BLOCK = 64 * 1024

        /** So many bytes of a big file come between two looks at the network rule. */
        private const val ASK_EACH = 256 * 1024
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL = 206
        private const val HTTP_NO_RANGE = 416
        private const val KEPT = "catalog.json"
        private const val HTTP_SERVER_ERROR = 500
        private val VERSION = Regex("[1-9][0-9]{0,9}")
    }
}
