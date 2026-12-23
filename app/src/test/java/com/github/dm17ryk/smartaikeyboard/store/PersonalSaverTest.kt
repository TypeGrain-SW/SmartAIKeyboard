package com.github.dm17ryk.smartaikeyboard.store

import com.github.dm17ryk.smartaikeyboard.store.PersonalSaver.Companion.IDLE_MS
import com.github.dm17ryk.smartaikeyboard.store.PersonalSaver.Companion.MAX_WAIT_MS
import com.github.dm17ryk.smartaikeyboard.store.PersonalSaver.Companion.RETRY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Delayed
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** When the personal store saves (#727): after a pause in typing, never later than the cap, never idle. */
class PersonalSaverTest {
    @Test
    fun `nothing changed, nothing is due`() {
        assertNull(SaveTimer().dueAt())
    }

    @Test
    fun `a save follows the last change by the pause`() {
        val t = SaveTimer()
        assertEquals(IDLE_MS, t.changed(0L))
        assertEquals(10_000L + IDLE_MS, t.changed(10_000L))
    }

    @Test
    fun `typing on never puts a save off past the cap after the first change`() {
        val t = SaveTimer()
        var now = 0L
        t.changed(now)
        while (now < 5 * MAX_WAIT_MS) {
            now += 5_000L
            assertTrue("${t.dueAt()} at $now", t.changed(now) <= MAX_WAIT_MS)
        }
    }

    @Test
    fun `a change made while a save ran waits from the start of that save`() {
        val t = SaveTimer()
        t.changed(0L)
        t.changed(40_000L) // while the save that started at 35 s runs
        t.saved(started = 35_000L, saved = true, now = 41_000L)
        assertEquals(40_000L + IDLE_MS, t.dueAt())
        t.saved(started = 70_000L, saved = true, now = 71_000L)
        assertNull(t.dueAt())
    }

    @Test
    fun `a save that failed is tried again later, not at once`() {
        val t = SaveTimer()
        t.changed(0L)
        t.saved(started = IDLE_MS, saved = false, now = IDLE_MS + 5L)
        assertEquals(IDLE_MS + 5L + RETRY_MS, t.dueAt())
    }

    @Test
    fun `saveNow saves at once, on the store's thread`() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val done = CountDownLatch(1)
            var thread: Thread? = null
            val saver = PersonalSaver(executor, clock = { System.nanoTime() / 1_000_000 }) {
                thread = Thread.currentThread()
                done.countDown()
                true
            }
            saver.changed()
            saver.saveNow()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertTrue(thread !== Thread.currentThread())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `saveNow then stop still makes the final save while the executor is busy`() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val busy = CountDownLatch(1)
            executor.execute { busy.await(5, TimeUnit.SECONDS) } // a deletion still running, say
            val saves = AtomicInteger()
            val saver = PersonalSaver(executor, clock = { System.nanoTime() / 1_000_000 }) {
                saves.incrementAndGet()
                true
            }
            saver.changed()
            assertTrue(saver.saveNow())
            saver.stop() // before the executor has begun the save
            saver.changed() // late: nothing new is asked for
            saver.saveNow()
            busy.countDown()
            executor.shutdown()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals("the final save ran, once, and nothing after it", 1, saves.get())
        } finally {
            executor.shutdownNow()
        }
    }

    // ------------------------------------------------------------ PersonalSaver on a fake clock

    /** A saver on a clock the test moves and an executor that runs what is due when told ([at]). */
    private class Rig(results: List<Boolean> = emptyList(), private val fail: Int = 0) {
        var now = 0L
        val scheduler = ManualScheduler { now }
        val saves = ArrayList<Long>()
        private val answers = ArrayDeque(results)
        private var failures = 0
        val saver = PersonalSaver(scheduler, clock = { now }) {
            saves += now
            if (failures++ < fail) throw IllegalStateException("injected")
            answers.removeFirstOrNull() ?: true
        }

        /** Moves the clock to [ms], running everything due on the way, in time order. */
        fun at(ms: Long) {
            while (true) {
                val next = scheduler.nextDue() ?: break
                if (next > ms) break
                now = maxOf(now, next)
                scheduler.runDue()
            }
            now = ms
            scheduler.runDue()
        }
    }

    @Test
    fun `typing on puts the save off to the pause after the last change`() {
        val r = Rig()
        r.saver.changed()
        r.at(10_000L)
        r.saver.changed()
        r.at(20_000L)
        r.saver.changed()
        r.at(IDLE_MS + 5_000L)
        assertEquals("not at 30 s: the user typed until 20 s", emptyList<Long>(), r.saves)
        r.at(20_000L + IDLE_MS)
        assertEquals(listOf(20_000L + IDLE_MS), r.saves)
        r.at(10 * MAX_WAIT_MS)
        assertEquals("nothing changed since: no more saves", 1, r.saves.size)
    }

    @Test
    fun `typing that never pauses is saved at the cap after the first change`() {
        val r = Rig()
        var t = 0L
        while (t <= MAX_WAIT_MS + 10_000L) {
            r.at(t)
            r.saver.changed()
            t += 10_000L
        }
        assertEquals(listOf(MAX_WAIT_MS), r.saves)
    }

    @Test
    fun `a save that failed or threw is tried again after the retry wait`() {
        val failed = Rig(results = listOf(false))
        failed.saver.changed()
        failed.at(IDLE_MS + RETRY_MS + 1_000L)
        assertEquals(listOf(IDLE_MS, IDLE_MS + RETRY_MS), failed.saves)

        val threw = Rig(fail = 1)
        threw.saver.changed()
        threw.at(IDLE_MS + RETRY_MS + 1_000L)
        assertEquals("a throw leaves a next run", listOf(IDLE_MS, IDLE_MS + RETRY_MS), threw.saves)
    }

    @Test
    fun `saveNow saves at once, before the pause is over`() {
        val r = Rig()
        r.saver.changed()
        r.at(5_000L)
        r.saver.saveNow()
        r.at(5_000L)
        assertEquals(listOf(5_000L), r.saves)
        r.at(10 * MAX_WAIT_MS)
        assertEquals("the change was saved: nothing is due", 1, r.saves.size)
    }

    @Test
    fun `after stop, or with the executor shut down, a change is a no-op`() {
        val r = Rig()
        r.saver.changed()
        r.saver.saveNow()
        r.at(0L)
        r.saver.stop()
        r.saver.changed()
        assertFalse("not taken after stop", r.saver.saveNow())
        r.at(10 * MAX_WAIT_MS)
        assertEquals(listOf(0L), r.saves)

        // A change on the timer is dropped by stop; a saveNow asked for before it is not.
        val timed = Rig()
        timed.saver.changed()
        timed.saver.stop()
        timed.at(10 * MAX_WAIT_MS)
        assertEquals(emptyList<Long>(), timed.saves)
        val demanded = Rig()
        demanded.saver.changed()
        demanded.saver.saveNow()
        demanded.saver.stop()
        demanded.at(10 * MAX_WAIT_MS)
        assertEquals(listOf(0L), demanded.saves)

        val shut = Rig()
        shut.scheduler.shutdown()
        shut.saver.changed() // no RejectedExecutionException
        assertFalse("not taken by a shut executor", shut.saver.saveNow())
        assertNull(shut.scheduler.nextDue())
    }

    /** Runs what is due by its [clock] only when told ([runDue]). */
    private class ManualScheduler(private val clock: () -> Long) : AbstractExecutorService(), ScheduledExecutorService {
        private inner class Task(val at: Long, val r: Runnable) : ScheduledFuture<Any?> {
            var cancelled = false
            var ran = false

            override fun getDelay(unit: TimeUnit): Long = unit.convert(at - clock(), TimeUnit.MILLISECONDS)
            override fun compareTo(other: Delayed): Int = getDelay(TimeUnit.MILLISECONDS).compareTo(other.getDelay(TimeUnit.MILLISECONDS))
            override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
                cancelled = true
                return !ran
            }

            override fun isCancelled(): Boolean = cancelled
            override fun isDone(): Boolean = ran || cancelled
            override fun get(): Any? = null
            override fun get(timeout: Long, unit: TimeUnit): Any? = null
        }

        private val tasks = ArrayList<Task>()
        private var shut = false

        fun nextDue(): Long? = tasks.filter { !it.isDone }.minOfOrNull { it.at }

        fun runDue() {
            while (true) {
                val task = tasks.filter { !it.isDone && it.at <= clock() }.minByOrNull { it.at } ?: return
                task.ran = true
                // As a real executor does, a task that throws ends there; the next ones still run.
                runCatching { task.r.run() }
            }
        }

        override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> {
            if (shut) throw RejectedExecutionException("shut down")
            return Task(clock() + unit.toMillis(delay), command).also { tasks += it }
        }

        override fun <V : Any?> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V> =
            throw UnsupportedOperationException()

        override fun scheduleAtFixedRate(command: Runnable, initialDelay: Long, period: Long, unit: TimeUnit): ScheduledFuture<*> =
            throw UnsupportedOperationException()

        override fun scheduleWithFixedDelay(command: Runnable, initialDelay: Long, delay: Long, unit: TimeUnit): ScheduledFuture<*> =
            throw UnsupportedOperationException()

        override fun execute(command: Runnable) {
            schedule(command, 0L, TimeUnit.MILLISECONDS)
        }

        override fun shutdown() {
            shut = true
        }

        override fun shutdownNow(): MutableList<Runnable> {
            shut = true
            return ArrayList()
        }

        override fun isShutdown(): Boolean = shut
        override fun isTerminated(): Boolean = shut
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
    }
}