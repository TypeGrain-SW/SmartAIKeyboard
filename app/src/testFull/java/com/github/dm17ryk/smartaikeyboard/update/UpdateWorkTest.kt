package com.github.dm17ryk.smartaikeyboard.update

import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch

/**
 * The check or download running now is kept for the process, not for one screen (#335, Codex on #340):
 * a Settings screen rebuilt by a rotation sees it running and hears when it ends.
 */
@RunWith(RobolectricTestRunner::class)
class UpdateWorkTest {
    private val gate = CountDownLatch(1)
    private val heard = mutableListOf<UpdateWork.Kind?>()
    private val watcher = { heard += UpdateWork.running }

    @After
    fun tearDown() {
        gate.countDown()
        UpdateWork.drain()
        UpdateWork.unwatch(watcher)
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `the work is known while it runs and gone after`() {
        assertTrue(UpdateWork.start(UpdateWork.Kind.CHECK) { gate.await() })
        assertEquals(UpdateWork.Kind.CHECK, UpdateWork.running)
        gate.countDown()
        UpdateWork.drain()
        assertNull(UpdateWork.running)
    }

    @Test
    fun `a second start while one runs is refused`() {
        assertTrue(UpdateWork.start(UpdateWork.Kind.CHECK) { gate.await() })
        var ran = false
        assertFalse(UpdateWork.start(UpdateWork.Kind.DOWNLOAD) { ran = true })
        gate.countDown()
        UpdateWork.drain()
        assertFalse(ran)
    }

    @Test
    fun `a watcher added after the start hears the end`() {
        // The rotation: the old screen started it, the new one watches it.
        UpdateWork.start(UpdateWork.Kind.DOWNLOAD) { gate.await() }
        idleMain()
        UpdateWork.watch(watcher)
        gate.countDown()
        UpdateWork.drain()
        idleMain()
        assertEquals(listOf<UpdateWork.Kind?>(null), heard)
    }

    @Test
    fun `watchers hear the start and the end, on the main thread`() {
        val threads = mutableListOf<Thread>()
        val onMain = { threads += Thread.currentThread() }
        UpdateWork.watch(watcher)
        UpdateWork.watch(onMain)
        try {
            UpdateWork.start(UpdateWork.Kind.CHECK) { gate.await() }
            idleMain()
            gate.countDown()
            UpdateWork.drain()
            idleMain()
        } finally {
            UpdateWork.unwatch(onMain)
        }
        assertEquals(listOf(UpdateWork.Kind.CHECK, null), heard)
        assertTrue(threads.all { it == Looper.getMainLooper().thread })
    }

    @Test
    fun `a watcher removed hears nothing more`() {
        UpdateWork.watch(watcher)
        UpdateWork.unwatch(watcher)
        UpdateWork.start(UpdateWork.Kind.CHECK) {}
        UpdateWork.drain()
        idleMain()
        assertEquals(emptyList<UpdateWork.Kind?>(), heard)
    }

    @Test
    fun `a change from outside the work is heard too`() {
        // Android's installer answers after the work ended (InstallResultReceiver).
        UpdateWork.watch(watcher)
        UpdateWork.changed()
        idleMain()
        assertEquals(listOf<UpdateWork.Kind?>(null), heard)
    }

    @Test
    fun `work that throws still ends`() {
        UpdateWork.start(UpdateWork.Kind.CHECK) { throw IllegalStateException("boom") }
        UpdateWork.drain()
        assertNull(UpdateWork.running)
    }
}
