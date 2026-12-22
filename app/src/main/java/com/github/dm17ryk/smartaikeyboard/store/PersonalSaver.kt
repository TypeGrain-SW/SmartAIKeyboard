package com.github.dm17ryk.smartaikeyboard.store

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * When what the keyboard learned is saved to the personal store (#727): [IDLE_MS] after the last change,
 * at the latest [MAX_WAIT_MS] after the first change not saved, so a kill loses at most that much; at
 * once when the keyboard hides, is destroyed, or the system asks for memory ([saveNow]). Never on a
 * timer while nothing changed. A save that failed is tried again [RETRY_MS] later.
 *
 * [save] runs on [executor], the store's one thread, so saves and deletions never overlap; it returns
 * false when nothing was written (the changes are kept for the next one).
 */
class PersonalSaver(
    private val executor: ScheduledExecutorService,
    private val clock: () -> Long = System::currentTimeMillis,
    private val save: () -> Boolean,
) {
    private val timer = SaveTimer()
    private var scheduled: ScheduledFuture<*>? = null
    private var scheduledAt = Long.MAX_VALUE

    /** Something learned changed: a save is due [IDLE_MS] from now, or sooner. */
    @Synchronized
    fun changed() {
        val due = timer.changed(clock())
        if (due < scheduledAt) schedule(due)
    }

    /** Saves now, whatever changed or not (the keyboard hides, is destroyed, memory is short). */
    @Synchronized
    fun saveNow() = schedule(clock())

    private fun schedule(at: Long) {
        scheduled?.cancel(false)
        scheduledAt = at
        scheduled = executor.schedule(::run, (at - clock()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
    }

    private fun run() {
        val started = clock()
        synchronized(this) {
            scheduled = null
            scheduledAt = Long.MAX_VALUE
        }
        val saved = save()
        synchronized(this) {
            timer.saved(started, saved, clock())
            timer.dueAt()?.let { if (it < scheduledAt) schedule(it) }
        }
    }

    companion object {
        /** A save follows the last change by this much: typing on keeps putting it off. */
        const val IDLE_MS = 30_000L

        /** ...but never longer than this after the first change not saved. */
        const val MAX_WAIT_MS = 120_000L

        /** A save that failed is tried again this much later. */
        const val RETRY_MS = 30_000L
    }
}

/** The times [PersonalSaver] keeps: when the first change not saved and the last change were made. */
internal class SaveTimer {
    private var firstUnsaved: Long? = null
    private var lastChange = 0L
    private var notBefore = 0L

    /** A change at [now]. Returns when a save is due. */
    fun changed(now: Long): Long {
        if (firstUnsaved == null) firstUnsaved = now
        lastChange = now
        return dueAt()!!
    }

    /** When a save is due; null when nothing is waiting to be saved. */
    fun dueAt(): Long? = firstUnsaved?.let { maxOf(minOf(lastChange + PersonalSaver.IDLE_MS, it + PersonalSaver.MAX_WAIT_MS), notBefore) }

    /**
     * A save that started at [started] ended at [now]: [saved] when it wrote what changed before it.
     * A change made while it ran is still waiting, from [started] on; one that failed waits [PersonalSaver.RETRY_MS].
     */
    fun saved(started: Long, saved: Boolean, now: Long) {
        if (!saved) {
            notBefore = now + PersonalSaver.RETRY_MS
            return
        }
        notBefore = 0L
        firstUnsaved = if (lastChange >= started) started else null
    }
}
