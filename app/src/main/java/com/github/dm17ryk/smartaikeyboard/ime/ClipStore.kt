package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap

/**
 * The clipboard history (#22) on the phone: one list for the whole app (the keyboard and the settings
 * screen run in the same process), saved in the app's private files and left out of backups.
 * Read and changed on the main thread; saves, with the making of the saved text, go to a background
 * thread. The rules live in [ClipBook].
 */
object ClipStore {
    /** The folder under the app's files; excluded from backup and device transfer. */
    const val DIR = "clipboard"
    private const val FILE = "history"
    private const val TAG = "ClipStore"

    private var book: ClipBook? = null
    private val saver = Executors.newSingleThreadExecutor { r -> Thread(r, "clipboard-save").apply { isDaemon = true } }
    /** Its own thread: a slow or stuck provider must not hold up history saves, deletes and previews. */
    private val capturer =
        Executors.newSingleThreadExecutor { r -> Thread(r, "clipboard-picture").apply { isDaemon = true } }

    /**
     * Deletes [file] now, or once an app that got it has had [ClipPictures.GRACE_MS] to read it. The
     * check reads the hand-out mark, so it runs on the background thread too.
     */
    private fun deleteWhenFree(file: File, delete: () -> Unit) {
        saver.execute {
            val left = ClipPictures.graceLeft(file)
            if (left == 0L) delete() else main.postDelayed({ deleteWhenFree(file, delete) }, left)
        }
    }

    /** The copies whose failed read was given its one more try ([capture]); main thread only. */
    private val retried = HashSet<Long>()

    private fun book(context: Context): ClipBook = book ?: ClipBook(
        FileStorage(context.applicationContext),
        // Never the clipboard text: only that the file could not be read.
        onReadError = { e -> Log.w(TAG, "clipboard history not read; trying again next time", e) },
    ).also { book = it }

    /**
     * Reads the history file on the background thread, then hands it over on the main thread and runs
     * [then] there, so the keyboard's first look at the history does not wait for the disk. A use
     * before that still reads it at once ([ClipBook.items]); the late result is then ignored. [then]
     * runs only when the history is in memory: after a failed read it would read again at once, on
     * the main thread. Instead the read is tried [retries] more times on the background thread, after
     * [RETRY_MS] each, so expired copies are still pruned soon when the keyboard is not shown.
     */
    fun preload(context: Context, retries: Int = 1, then: () -> Unit) {
        val book = book(context)
        val storage = book.storage
        saver.execute {
            val read = try {
                Result.success(storage.read())
            } catch (e: IOException) {
                Result.failure(e)
            }
            main.post {
                when {
                    book.preloaded(read) -> then()
                    // [then] holds the caller (the keyboard service) until the retry runs: at most RETRY_MS.
                    retries > 0 -> {
                        val app = context.applicationContext
                        main.postDelayed({ preload(app, retries - 1, then) }, RETRY_MS)
                    }
                }
            }
        }
    }

    /**
     * Null when the history is in memory. Else a read of its file for a background thread, which gives what
     * takes the result on the main thread, so a copy that comes first does not wait for the disk there.
     * The file itself is read on the save thread, as in [preload]: another look may have loaded the history
     * and queued saves by then, and a read beside a write can delete the file being written.
     */
    internal fun readAhead(context: Context): (() -> () -> Unit)? {
        val book = book(context)
        if (book.inMemory) return null
        val storage = book.storage
        return {
            val read = saver.submit(Callable {
                try {
                    Result.success(storage.read())
                } catch (e: IOException) {
                    Result.failure(e)
                }
            }).get()
            val take: () -> Unit = { book.preloaded(read) }
            take
        }
    }

    /** How long a failed read ahead of time waits before it is tried again ([preload]). */
    private const val RETRY_MS = 30_000L

    /** File times may be rounded to a few seconds: a sweep leaves alone what is this close to its start. */
    private const val MTIME_SLACK_MS = 3_000L

    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun items(context: Context): List<ClipItem> = book(context).items()

    /** See [ClipBook.record]. */
    fun record(context: Context, text: String, at: Long, key: String?, copied: Boolean): Boolean =
        book(context).record(text, at, key, copied)

    /** See [ClipBook.skip]. */
    fun skip(context: Context, key: String) = book(context).skip(key)

    /** Pins, deletes or clears: [change] gets the history and returns the new one. */
    fun update(context: Context, change: (List<ClipItem>) -> List<ClipItem>) = book(context).update(change)

    /** Drops expired copies so they do not stay on the phone after their time. */
    fun prune(context: Context, now: Long, keepMs: Long) = book(context).prune(now, keepMs)

    /** See [ClipBook.dismissed]. */
    fun dismissed(context: Context): String? = book(context).dismissed()

    /** See [ClipBook.dismiss]. */
    fun dismiss(context: Context, key: String?) = book(context).dismiss(key)

    fun chip(context: Context) = book(context).chip()

    fun saveChip(context: Context, progress: ClipChip.Progress?) = book(context).saveChip(progress)

    /** Goes up when the history is cleared or forgotten: what was on its way then is not kept. */
    internal var generation = 0
        private set

    /** Clear also cancels pictures whose stream was still being copied. */
    fun clear(context: Context) {
        generation++
        book(context).update(ClipHistory::clear)
    }

    fun forgetHistory(context: Context) {
        generation++
        book(context).forgetHistory()
    }

    /** Mark before dispatch so opening the keyboard twice never opens the same stream twice. */
    internal fun capture(context: Context, uri: Uri, at: Long, keepable: Boolean, ready: (ClipImage) -> Unit) {
        val app = context.applicationContext
        val book = book(app)
        if (!book.markPicture(at) || !keepable) return
        val started = generation
        // Until its result is in the history (or dropped), a sweep must not take this capture's files.
        val id = ClipPictures.newId()
        settling.add(id)
        capturer.execute {
            // A read that failed for a passing reason is tried once more, the next time the keyboard opens:
            // a source that stays broken (its grant gone) must not be opened on every open. Not after a
            // Clear or Forget: the picture the user cleared must not come back.
            val image = try {
                ClipPictures.capture(app, uri, at, id, failed = {
                    main.post { if (generation == started && retried.add(at)) book.unmarkPicture(at) }
                })
            } catch (e: Throwable) {
                settling.remove(id) // its copy is deleted already
                throw e
            }
            if (image == null) {
                settling.remove(id)
                return@execute
            }
            main.post {
                try {
                    if (generation == started) book.update { ClipHistory.add(it, image) }
                    if (book.items().any { it.image == image }) ready(image)
                    else saver.execute { ClipPictures.delete(app, image) }
                } finally {
                    // Through the save thread: a sweep queued before this add still sees the picture as
                    // settling; one asked for after it finds the picture in the history it was given.
                    saver.execute { settling.remove(id) }
                }
            }
        }
    }

    /**
     * The pictures whose capture has not settled in the history yet. A sweep leaves their files alone;
     * a stuck provider holds back only its own copy.
     */
    @VisibleForTesting
    internal val settling: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Waits until the save thread has run everything queued so far, twice for work it queues itself. */
    @VisibleForTesting
    internal fun drainSaves() = repeat(2) { saver.submit {}.get() }

    /** Gives [show] the preview of [image], or null when it cannot be read now. */
    internal fun preview(context: Context, image: ClipImage, show: (Bitmap?) -> Unit) {
        val app = context.applicationContext
        val cached = ClipPictures.cached(image)
        if (cached != null) show(cached) else saver.execute {
            val bitmap = ClipPictures.preview(app, image)
            main.post { show(bitmap) }
        }
    }

    /** The history file; writes and the delete run in order on one background thread. */
    private class FileStorage(private val app: Context) : ClipStorage {
        private val file = AtomicFile(File(File(app.filesDir, DIR), FILE))
        private val pictures = File(app.filesDir, ClipPictures.DIR)

        override fun exists(image: ClipImage) = ClipPictures.file(app, image).length() == image.bytes

        override fun remove(image: ClipImage) =
            deleteWhenFree(ClipPictures.file(app, image)) { ClipPictures.delete(app, image) }

        // Run once after loading, before the first import, to clean up an interrupted copy or save.
        // Also run after the history is turned off; a picture just handed to an app is then kept a while.
        // Only files from before the sweep was asked for are left over: a picture being copied now, or
        // copied but not yet in the history, is newer, and its capture keeps or deletes it itself.
        override fun sweep(images: List<ClipImage>) {
            val asked = System.currentTimeMillis() - MTIME_SLACK_MS
            saver.execute {
                val kept = images.map { it.filename }.toSet()
                pictures.listFiles()?.forEach { file ->
                    val picture = file.name.removeSuffix(ClipPictures.HANDED_OUT)
                    if (picture in kept || file.lastModified() >= asked) return@forEach
                    // A capture started before a late sweep (its first load failed) may still be copying:
                    // its files can be older than [asked].
                    if (ClipPictures.idOf(file) in settling) return@forEach
                    if (picture != file.name) {
                        // A hand-out mark: it goes by itself once its grace is over.
                        ClipPictures.graceLeft(File(pictures, picture))
                        return@forEach
                    }
                    deleteWhenFree(file) { file.delete() }
                }
            }
        }

        override fun read(): String? = try {
            String(file.readFully(), Charsets.UTF_8)
        } catch (e: FileNotFoundException) {
            null // nothing saved yet
        }

        override fun write(text: String) = save { text }

        override fun save(text: () -> String) = saver.execute {
            val start = SystemClock.uptimeMillis()
            writeNow(text())
            // Only how long it took (#1079), never what was saved.
            DebugLog.event("clip_saved", "ms" to SystemClock.uptimeMillis() - start)
        }

        private fun writeNow(text: String) {
            file.baseFile.parentFile?.mkdirs()
            val out = try {
                file.startWrite()
            } catch (e: IOException) {
                Log.w(TAG, "clipboard history not saved", e)
                return
            }
            try {
                out.write(text.toByteArray(Charsets.UTF_8))
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                Log.w(TAG, "clipboard history not saved", e)
            }
        }

        override fun delete() {
            saver.execute { file.delete() }
            sweep(emptyList())
        }
    }
}

/** Where [ClipBook] keeps the history. */
interface ClipStorage {
    /** The saved text, or null when nothing is saved; throws [IOException] when it cannot be read. */
    fun read(): String?
    fun write(text: String)
    /** Writes what [text] gives. The phone calls it on the save thread, so it must read nothing that changes. */
    fun save(text: () -> String) = write(text())
    fun delete()
    fun exists(image: ClipImage): Boolean = true
    fun remove(image: ClipImage) {}
    fun sweep(images: List<ClipImage>) {}
}

/**
 * The clipboard history and the last copy seen, read from [storage] on first use and written back on
 * each change. Plain Kotlin, so it can be tested without Android.
 */
class ClipBook(val storage: ClipStorage, private val onReadError: (IOException) -> Unit = {}) {
    private var loaded = false
    /** Whether the saved history was read, or needs no read any more. */
    val inMemory: Boolean get() = loaded
    private var items = emptyList<ClipItem>()
    /**
     * The last copy the keyboard saw on Android 8 and later, recorded or skipped ([ClipHistory.eventKey]:
     * its time and length, never its text), so the same copy is not taken again each time the keyboard
     * opens: a card the user deleted stays deleted, and a copy skipped as private is not recorded later
     * in an ordinary field. Older phones save no key at all ([ClipHistory.action]).
     */
    private var lastSeen: String? = null
    private var pictureSeen: Long? = null

    /** Independent of the text key because one primary clip can carry both. */
    fun markPicture(at: Long): Boolean {
        var fresh = false
        edit {
            fresh = pictureSeen != at
            pictureSeen = at
            fresh
        }
        return fresh
    }

    /** Forgets the picture copied at [at] after its read failed, so it can be tried again ([markPicture]). */
    fun unmarkPicture(at: Long) = edit {
        if (pictureSeen != at) return@edit false
        pictureSeen = null
        true
    }

    private fun replace(next: List<ClipItem>) {
        val kept = next.mapNotNull { it.image }.toSet()
        items.mapNotNull { it.image }.filterNot { it in kept }.forEach(storage::remove)
        items = next
    }
    /**
     * The copy whose card the user deleted or cleared, or whose preview reached a limit, in the
     * same form as [lastSeen] (its time and length, never its text), so the chip
     * does not offer it again after the keyboard restarts ([ClipChip.offered]). Null when there is none.
     */
    private var dismissed: String? = null
    private var progress: ClipChip.Progress? = null

    fun chip(): ClipChip.Progress? {
        load()
        return progress
    }

    /** Only a system event key can reach disk, even with history off. No text or URI. */
    fun saveChip(value: ClipChip.Progress?) = edit {
        if (value == progress) return@edit false
        progress = value
        true
    }

    private fun readChip(line: String): ClipChip.Progress? {
        val fields = line.drop(1).split(' ')
        if (fields.size !in 3..4 || !EVENT_KEY.matches(fields[0])) return null
        val first = fields[1].takeUnless { it == "-" }?.let { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: return null }
        val count = fields[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return ClipChip.Progress(fields[0], first, count, fields.getOrNull(3)?.toLongOrNull())
    }

    fun items(): List<ClipItem> {
        load()
        return items
    }

    /** See [dismissed]. */
    fun dismissed(): String? {
        load()
        return dismissed
    }

    /** Sets the [dismissed] copy's [key] ([ClipHistory.eventKey]); null clears it (a new copy was made). */
    fun dismiss(key: String?) = edit {
        if (key == dismissed) return@edit false
        dismissed = key
        true
    }

    /**
     * Adds [text], copied at [at], unless the copy [key] was seen already: the keyboard sees the same
     * copy each time it opens. [copied] is true when the clipboard just reported a new copy; that is
     * always recorded, even of the same text. A null [key] (phones without clip times) saves nothing
     * about the copy but the card itself. Returns whether the history changed.
     */
    fun record(text: String, at: Long, key: String?, copied: Boolean): Boolean {
        var added = false
        edit {
            if (!copied && key != null && key == lastSeen) return@edit false
            lastSeen = key // null drops a key an earlier build saved; those phones never read it
            val next = ClipHistory.add(items, text, at)
            added = next != items
            replace(next)
            true
        }
        return added
    }

    /** Marks the copy [key] as seen without keeping it (a private or too long copy); see [record]. */
    fun skip(key: String) = edit {
        if (key == lastSeen) return@edit false
        lastSeen = key
        true
    }

    /** Pins, deletes or clears: [change] gets the history and returns the new one. */
    fun update(change: (List<ClipItem>) -> List<ClipItem>) = edit {
        val next = change(items)
        if (next == items) return@edit false
        replace(next)
        true
    }

    /**
     * Turning history off erases every card, including pins. Keep the independent preview limits
     * so a copy already dismissed does not reappear when the keyboard restarts.
     */
    fun forgetHistory() {
        val active = chip()
        val hidden = dismissed()
        forget()
        progress = active
        dismissed = hidden
        if (active != null || hidden != null) save()
    }

    fun forget() {
        replace(emptyList())
        pictureSeen = null
        lastSeen = null
        dismissed = null
        progress = null
        unsaved.clear()
        loaded = true // nothing is left to read
        storage.delete()
    }

    /**
     * Drops the unpinned copies older than [keepMs] at [now]. Not kept in [unsaved] while the file
     * cannot be read: pruning runs again on every look at the clipboard and after the read.
     */
    fun prune(now: Long, keepMs: Long) {
        load()
        val next = ClipHistory.prune(items, now, keepMs)
        if (next == items) return
        replace(next)
        save()
    }

    /** How many changes wait in [unsaved]; for tests. */
    internal val unsavedCount: Int get() = unsaved.size

    /**
     * Changes made while the saved history could not be read: they show at once, and are made again
     * on the history once it is read ([apply]), so that read neither loses them nor is overwritten.
     * Only real changes wait here (a copy seen again changes nothing), and at most [MAX_UNSAVED]: if
     * the file stays unreadable that long, the oldest go first.
     */
    private val unsaved = ArrayDeque<() -> Boolean>()

    /** Runs [change], which returns whether it changed anything, and saves; see [unsaved]. */
    private fun edit(change: () -> Boolean) {
        load()
        if (!change()) return
        if (loaded) {
            save()
            return
        }
        unsaved.addLast(change)
        while (unsaved.size > MAX_UNSAVED) unsaved.removeFirst()
    }

    /**
     * Takes a read made ahead of time on another thread ([ClipStore.preload]). Ignored once the history
     * is loaded: it was then read again here, or changed since. A failed read is reported and the
     * next use tries again. Returns whether the history is now in memory.
     */
    fun preloaded(read: Result<String?>): Boolean {
        if (loaded) return true
        read.fold(onSuccess = { apply(it) }, onFailure = { e -> if (e is IOException) onReadError(e) else throw e })
        return loaded
    }

    /** Reads the saved history once; after a read error it tries again on the next use. */
    private fun load() {
        if (loaded) return
        val saved = try {
            storage.read()
        } catch (e: IOException) {
            onReadError(e)
            return
        }
        apply(saved)
    }

    /** Takes the saved history, then makes the [unsaved] changes on it again and saves the result. */
    private fun apply(saved: String?) {
        loaded = true
        // What is in memory now is only the unsaved changes made on nothing: start from the file.
        items = emptyList()
        lastSeen = null
        dismissed = null
        progress = null
        var missingPicture = false
        if (saved != null) {
            val lines = saved.split('\n', limit = 3)
            if (lines[0].startsWith(SEEN)) {
                lastSeen = lines[0].drop(1).ifEmpty { null }
                // Files from before the dismissed copy was saved have no such line.
                val second = lines.getOrNull(1)
                if (second != null && second.startsWith(DISMISSED)) dismissed = second.drop(1).ifEmpty { null }
            }
            pictureSeen = saved.lineSequence().firstOrNull { it.startsWith(PICTURE) }?.drop(1)?.toLongOrNull()
            progress = saved.lineSequence().firstOrNull { it.startsWith(CHIP) }?.let(::readChip)
            val decoded = ClipHistory.decode(saved)
            items = decoded.filter { it.image == null || storage.exists(it.image) }
            missingPicture = items.size != decoded.size
        }
        val changes = unsaved.toList()
        unsaved.clear()
        changes.forEach { it() }
        storage.sweep(items.mapNotNull { it.image })
        if (changes.isNotEmpty() || missingPicture) save()
    }

    /**
     * Writes the history back, but only once it was read: writing after a failed read would replace
     * the saved history with only the copies made since. Until then changes wait in [unsaved].
     *
     * Keep [SEEN] first and [DISMISSED] second when present, followed by optional picture and
     * chip markers. No header contains tabs, so older readers skip them when decoding cards.
     */
    private fun save() {
        if (!loaded) return
        val header = "$SEEN${lastSeen.orEmpty()}\n" + dismissed?.let { "$DISMISSED$it\n" }.orEmpty()
        val picture = pictureSeen?.let { "$PICTURE$it\n" }.orEmpty()
        val chip = progress?.takeIf { EVENT_KEY.matches(it.key) }?.let {
            val unpinned = it.unpinnedAt?.let { at -> " $at" }.orEmpty()
            "$CHIP${it.key} ${it.firstShown ?: "-"} ${it.pastes}$unpinned\n"
        }.orEmpty()
        val cards = items // the list itself never changes: a later change makes a new one
        storage.save { header + picture + chip + ClipHistory.encode(cards) }
    }

    private companion object {
        const val SEEN = "@"
        const val DISMISSED = "!"
        const val PICTURE = "%"
        const val CHIP = "+"
        val EVENT_KEY = Regex("[0-9]+:(-1|[0-9]+)")
        /** Changes kept at most while the file cannot be read ([unsaved]). */
        const val MAX_UNSAVED = 100
    }
}
