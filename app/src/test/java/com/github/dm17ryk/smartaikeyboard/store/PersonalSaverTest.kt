package com.github.dm17ryk.smartaikeyboard.store

import com.github.dm17ryk.smartaikeyboard.store.PersonalSaver.Companion.IDLE_MS
import com.github.dm17ryk.smartaikeyboard.store.PersonalSaver.Companion.MAX_WAIT_MS
import com.github.dm17ryk.smartaikeyboard.store.PersonalSaver.Companion.RETRY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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
            val saver = PersonalSaver(executor) {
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
}
