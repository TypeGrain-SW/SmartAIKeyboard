package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The clipboard history (#22) on the phone: one list for the whole app (the keyboard and the settings
 * screen run in the same process), saved in the app's private files and left out of backups.
 * Read and changed on the main thread; saves go to a background thread. The rules live in [ClipBook].
 */
object ClipStore {
    /** The folder under the app's files; excluded from backup and device transfer. */
    const val DIR = "clipboard"
    private const val FILE = "history"
    private const val TAG = "ClipStore"

    private var book: ClipBook? = null
    private val saver = Executors.newSingleThreadExecutor { r -> Thread(r, "clipboard-save").apply { isDaemon = true } }

    private fun book(context: Context): ClipBook = book ?: ClipBook(
        FileStorage(AtomicFile(File(File(context.applicationContext.filesDir, DIR), FILE))),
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

    /** How long a failed read ahead of time waits before it is tried again ([preload]). */
    private const val RETRY_MS = 30_000L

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

    /** See [ClipBook.forget]. */
    fun forget(context: Context) = book(context).forget()

    /** The history file; writes and the delete run in order on one background thread. */
    private class FileStorage(private val file: AtomicFile) : ClipStorage {
        override fun read(): String? = try {
            String(file.readFully(), Charsets.UTF_8)
        } catch (e: FileNotFoundException) {
            null // nothing saved yet
        }

        override fun write(text: String) = saver.execute {
            file.baseFile.parentFile?.mkdirs()
            val out = try {
                file.startWrite()
            } catch (e: IOException) {
                Log.w(TAG, "clipboard history not saved", e)
                return@execute
            }
            try {
                out.write(text.toByteArray(Charsets.UTF_8))
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                Log.w(TAG, "clipboard history not saved", e)
            }
        }

        override fun delete() = saver.execute { file.delete() }
    }
}

/** Where [ClipBook] keeps the history. */
interface ClipStorage {
    /** The saved text, or null when nothing is saved; throws [IOException] when it cannot be read. */
    fun read(): String?
    fun write(text: String)
    fun delete()
}

/**
 * The clipboard history and the last copy seen, read from [storage] on first use and written back on
 * each change. Plain Kotlin, so it can be tested without Android.
 */
class ClipBook(val storage: ClipStorage, private val onReadError: (IOException) -> Unit = {}) {
    private var loaded = false
    private var items = emptyList<ClipItem>()
    /**
     * The last copy the keyboard saw on Android 8 and later, recorded or skipped ([ClipHistory.eventKey]:
     * its time and length, never its text), so the same copy is not taken again each time the keyboard
     * opens: a card the user deleted stays deleted, and a copy skipped as private is not recorded later
     * in an ordinary field. Older phones save no key at all ([ClipHistory.action]).
     */
    private var lastSeen: String? = null
    /**
     * The copy whose card the user deleted or cleared, or that was pasted from the toolbar chip or its
     * card (#405), in the same form as [lastSeen] (its time and length, never its text), so the chip
     * does not offer it again after the keyboard restarts ([ClipChip.offered]). Null when there is none.
     */
    private var dismissed: String? = null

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
            items = next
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
        items = next
        true
    }

    /**
     * Erases everything, pinned items, the last copy seen and the dismissed one too, and deletes the
     * file (the history was turned off).
     */
    fun forget() {
        items = emptyList()
        lastSeen = null
        dismissed = null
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
        items = next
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
        if (saved != null) {
            val lines = saved.split('\n', limit = 3)
            if (lines[0].startsWith(SEEN)) {
                lastSeen = lines[0].drop(1).ifEmpty { null }
                // Files from before the dismissed copy was saved have no such line.
                val second = lines.getOrNull(1)
                if (second != null && second.startsWith(DISMISSED)) dismissed = second.drop(1).ifEmpty { null }
            }
            items = ClipHistory.decode(saved)
        }
        if (unsaved.isEmpty()) return
        val changes = unsaved.toList()
        unsaved.clear()
        changes.forEach { it() }
        save()
    }

    /**
     * Writes the history back, but only once it was read: writing after a failed read would replace
     * the saved history with only the copies made since. Until then changes wait in [unsaved].
     *
     * Two header lines come before the cards: [SEEN] with [lastSeen], then [DISMISSED] with
     * [dismissed], only when there is one. Neither has a tab, so [ClipHistory.decode] skips both, and
     * an older build reading the file still finds [lastSeen] on the first line.
     */
    private fun save() {
        if (!loaded) return
        val header = "$SEEN${lastSeen.orEmpty()}\n" + dismissed?.let { "$DISMISSED$it\n" }.orEmpty()
        storage.write(header + ClipHistory.encode(items))
    }

    private companion object {
        const val SEEN = "@"
        const val DISMISSED = "!"
        /** Changes kept at most while the file cannot be read ([unsaved]). */
        const val MAX_UNSAVED = 100
    }
}
