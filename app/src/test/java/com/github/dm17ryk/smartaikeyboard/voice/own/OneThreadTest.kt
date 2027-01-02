package com.github.dm17ryk.smartaikeyboard.voice.own

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneThreadTest {
    @Test
    fun `everything runs in order on one thread that does not keep the process alive`() {
        val worker = OneThread()
        val done = CountDownLatch(1)
        val seen = mutableListOf<Pair<Int, Thread>>()
        repeat(100) { i -> worker.post { seen += i to Thread.currentThread() } }
        val taken = AtomicBoolean()
        worker.after(1) { taken.set(true) }()
        worker.after(50) { done.countDown() }
        assertTrue(done.await(20, TimeUnit.SECONDS))
        assertEquals((0 until 100).toList(), seen.map { it.first })
        assertEquals(1, seen.map { it.second }.distinct().size)
        assertTrue(seen.first().second.isDaemon)
        assertFalse("taken back", taken.get())
    }
}
