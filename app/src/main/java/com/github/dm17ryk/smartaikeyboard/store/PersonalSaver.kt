package com.github.dm17ryk.smartaikeyboard.store

import android.os.SystemClock
import java.util.concurrent.RejectedExecutionException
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
 * false when nothing was written (the changes are kept for the next one), and a save that throws counts
 * as one that failed. [clock] is the time since boot (it never jumps with the wall clock). After [stop]
 * nothing new is scheduled: a change made late is a no-op, never a crash; a [saveNow]
 * asked for before it still runs, also when the executor has not begun it yet.
 */
class PersonalSaver(
    private val executor: ScheduledExecutorService,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val save: () -> Boolean,
) {
    private val timer = SaveTimer()
    private var scheduled: ScheduledFuture<*>? = null
    private var scheduledAt = Long.MAX_VALUE

    /** Whether the run scheduled is a [saveNow]: it saves whatever the timer says. */
    private var onDemand = false

    private var stopped = false

    /**
     * Something learned changed: a save is due [IDLE_MS] from now, or sooner. A run already scheduled
     * earlier stays: it asks the timer again when it comes ([run]), so typing on puts the save off.
     */
    @Synchronized
    fun changed() {
        if (stopped) return
        val due = timer.changed(clock())
        if (due < scheduledAt) schedule(due, demand = false)
    }

    /**
     * Saves now, whatever changed or not (the keyboard hides, is destroyed, memory is short). False when
     * the save was not taken: after [stop], or with the executor shut down.
     */
    @Synchronized
    fun saveNow(): Boolean = !stopped && schedule(clock(), demand = true)

    /**
     * No save is scheduled from now on; [changed] and [saveNow] do nothing. A [saveNow] asked for before
     * it still runs (the final save: call [saveNow], then this); only a save on the timer is dropped.
     * The app never calls it: the owner ([PersonalData]) lives as long as the process, and a keyboard
     * service made again goes on with it. Only tests let an owner go ([PersonalData.resetForTest]).
     */
    @Synchronized
    fun stop() {
        stopped = true
        if (onDemand) return // the final save, not begun yet: it runs, and schedules nothing after it
        scheduled?.cancel(false)
        scheduled = null
        scheduledAt = Long.MAX_VALUE
    }

    /** Schedules [run] at [at]; false when the executor is shut down (nothing can be saved any more). */
    private fun schedule(at: Long, demand: Boolean): Boolean {
        scheduled?.cancel(false)
        scheduledAt = at
        onDemand = demand
        scheduled = try {
            executor.schedule(::run, (at - clock()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        } catch (e: RejectedExecutionException) {
            stopped = true
            scheduledAt = Long.MAX_VALUE
            onDemand = false
            null
        }
        return scheduled != null
    }

    private fun run() {
        val started = clock()
        synchronized(this) {
            scheduled = null
            scheduledAt = Long.MAX_VALUE
            val demanded = onDemand
            onDemand = false
            if (stopped && !demanded) return
            if (!demanded) {
                // Changes since this run was scheduled moved the save later ([changed] keeps the earlier run).
                val due = timer.dueAt() ?: return
                if (due > started) {
                    schedule(due, demand = false)
                    return
                }
            }
        }
        var saved = false
        try {
            saved = save()
        } finally {
            synchronized(this) {
                timer.saved(started, saved, clock())
                if (!stopped) timer.dueAt()?.let { if (it < scheduledAt) schedule(it, demand = false) }
            }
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
