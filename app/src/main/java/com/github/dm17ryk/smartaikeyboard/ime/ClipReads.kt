package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.os.Build
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** What one read of the clipboard found. [time] is when the clip was made (Android 8 and later). */
internal class ClipFound(val primary: PrimaryCopy, val time: Long?) {
    companion object {
        /** Nothing copied, or the system did not let the keyboard read it. */
        val NOTHING = ClipFound(PrimaryCopy(null, null, false), null)

        fun of(clip: ClipData?) = ClipFound(
            PrimaryCopy.read(clip),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) clip?.description?.timestamp else null,
        )
    }
}

/**
 * One look at the clipboard, asked for at [askedAt]. [copied] is true when the clipboard had just reported
 * a new copy. Its fields are read on the main thread, once the read is done.
 */
internal class ClipLook(val copied: Boolean, val askedAt: Long, private val askedPrivate: Boolean, private val generation: Int) {
    /** The history was cleared or turned off after this look was asked for: its copy must not come back. */
    val cleared: Boolean get() = generation != ClipStore.generation

    lateinit var found: ClipFound
    /** How long the read took on its own thread. */
    var readMs = 0L
    /** A password or private field was open after this look was asked for. */
    var laterPrivate = false

    /**
     * Whether the copy belongs to a password or private field. A copy made before the look belongs to the
     * field open then; one made while the read waited may come from any field opened since. A copy without
     * a time could be either, so it is taken as private.
     */
    val private: Boolean
        get() = askedPrivate || laterPrivate && found.time.let { it == null || it > askedAt }
}

/**
 * Reads the clipboard off the main thread (#1079): the call into the system can take a third of a second.
 * Each look starts its read at once, also while an older one still waits: the system keeps only the last
 * clip, so a read that queued would miss the copy it was asked for. The looks are delivered in the order
 * they were asked for. Android lets the current keyboard read the clipboard from any thread and also when
 * it is hidden; a read it refuses finds nothing, like an empty clipboard.
 *
 * Used on the main thread; [read] runs on a reading thread, [arrived] on the main one. A look is
 * delivered also after the keyboard is hidden or destroyed: its copy was made while the keyboard was shown.
 */
internal class ClipReads(
    private val post: (() -> Unit) -> Unit,
    private val privateNow: () -> Boolean,
    private val read: () -> ClipFound,
    private val arrived: (ClipLook) -> Unit,
) {
    private class Result(val found: ClipFound, val ms: Long, val takeHistory: (() -> Unit)?)

    private class Pending(val look: ClipLook) {
        val result = CompletableFuture<Result>()
    }

    private val pending = ArrayDeque<Pending>()

    /** [history] reads the saved history on the reading thread too, when it is not in memory yet. */
    fun ask(copied: Boolean, history: (() -> () -> Unit)? = null) {
        val private = privateNow()
        if (private) pending.forEach { it.look.laterPrivate = true }
        val next = Pending(ClipLook(copied, System.currentTimeMillis(), private, ClipStore.generation))
        pending.addLast(next)
        running.incrementAndGet()
        readers.execute {
            try {
                next.result.complete(readNow(history))
            } catch (e: Throwable) {
                next.result.complete(Result(ClipFound.NOTHING, 0, null)) // the looks after it must not wait for it
                throw e
            } finally {
                post(::deliverReady)
                running.decrementAndGet()
            }
        }
    }

    private fun readNow(history: (() -> () -> Unit)?): Result {
        val start = SystemClock.uptimeMillis()
        val found = try {
            read()
        } catch (_: RuntimeException) {
            ClipFound.NOTHING // its message could hold the copy: never logged
        } catch (_: OutOfMemoryError) {
            ClipFound.NOTHING
        }
        return Result(found, SystemClock.uptimeMillis() - start, history?.invoke())
    }

    /**
     * Waits for the looks still on their way and delivers them now, in order: a tap that pastes needs the
     * copy before the next key.
     */
    fun settle() {
        while (pending.isNotEmpty()) deliver(pending.removeFirst())
    }

    /** Delivers what is read, up to the first look still on its way. */
    private fun deliverReady() {
        while (pending.firstOrNull()?.result?.isDone == true) deliver(pending.removeFirst())
    }

    private fun deliver(next: Pending) {
        val result = next.result.get()
        result.takeHistory?.invoke()
        next.look.found = result.found
        next.look.readMs = result.ms
        if (privateNow()) next.look.laterPrivate = true
        arrived(next.look)
    }

    companion object {
        /** One thread nearly always; more only while a read is slow and another copy comes. */
        private val readers = Executors.newCachedThreadPool { r -> Thread(r, "clipboard-read").apply { isDaemon = true } }
        private val running = AtomicInteger()

        /** Waits until the reads asked for so far are done; their results are then posted. For tests. */
        @VisibleForTesting
        internal fun drain() {
            val end = System.currentTimeMillis() + 20_000
            while (running.get() > 0) {
                check(System.currentTimeMillis() < end) { "a clipboard read did not end" }
                Thread.sleep(1)
            }
        }
    }
}
