package com.github.dm17ryk.smartaikeyboard.voice.own

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The microphone's thread (#998), with a recorder that gives what the test puts in. Nothing here waits for time to pass. */
class ThreadedMicrophoneTest {
    /** What the main thread has to do; the test is the main thread. */
    private val main = LinkedBlockingQueue<() -> Unit>()

    private class FakeSource(val problem: Microphone.Problem? = null) : ThreadedMicrophone.Source {
        val reads = LinkedBlockingQueue<Int>()
        val starts = AtomicInteger()
        val releases = AtomicInteger()

        @Volatile
        var silenced: Microphone.Problem? = null

        override fun start(): Microphone.Problem? {
            starts.incrementAndGet()
            return problem
        }

        override fun read(into: ShortArray): Int {
            val count = reads.poll(WAIT_S, TimeUnit.SECONDS) ?: -1
            for (i in 0 until maxOf(count, 0)) into[i] = 7
            return count
        }

        override fun problem() = silenced

        val stops = AtomicInteger()

        /** What is recorded and not read yet when it stops. */
        var rest = listOf<Int>()

        override fun stop() {
            stops.incrementAndGet()
            reads += rest + 0
        }

        override fun release() {
            if (releases.getAndIncrement() == 0) reads += -1 // a read that waits returns
        }
    }

    private class Heard : Microphone.Events {
        val told = mutableListOf<String>()
        val sound = LinkedBlockingQueue<Int>()
        override fun opened() { told += "opened" }
        override fun sound(samples: ShortArray, count: Int) { sound += count }
        override fun drained() { sound += DRAINED }
        override fun failed(problem: Microphone.Problem) { told += "failed $problem" }
    }

    private fun runNext() = assertNotNull("the main thread is asked", main.poll(WAIT_S, TimeUnit.SECONDS)?.also { it() })

    private fun microphone(source: () -> ThreadedMicrophone.Source) = ThreadedMicrophone({ main += it }, source)

    @Test
    fun `it opens, gives the sound, and is free when close returns`() {
        val source = FakeSource()
        val microphone = microphone { source }
        val heard = Heard()
        microphone.open(heard)
        runNext()
        source.reads += 1600
        assertEquals(1600, heard.sound.poll(WAIT_S, TimeUnit.SECONDS))
        microphone.close()
        assertEquals("free at once", 1, source.releases.get())
        source.reads += 1600
        assertNull(main.poll())
        assertEquals(listOf("opened"), heard.told)
        assertTrue(heard.sound.isEmpty())
    }

    @Test
    fun `closed before the recorder was made, it never records`() {
        val go = CountDownLatch(1)
        val made = CountDownLatch(1)
        val source = FakeSource()
        val released = CountDownLatch(1)
        val microphone = microphone {
            made.countDown()
            go.await(WAIT_S, TimeUnit.SECONDS)
            object : ThreadedMicrophone.Source by source {
                override fun release() { source.release(); released.countDown() }
            }
        }
        val heard = Heard()
        microphone.open(heard)
        assertTrue(made.await(WAIT_S, TimeUnit.SECONDS))
        microphone.close()
        go.countDown()
        assertTrue(released.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(0, source.starts.get())
        assertTrue(heard.told.isEmpty())
    }

    @Test
    fun `a recorder that does not start is told once and let go`() {
        for (problem in Microphone.Problem.entries) {
            val source = FakeSource(problem)
            val heard = Heard()
            microphone { source }.open(heard)
            runNext()
            assertEquals(listOf("failed $problem"), heard.told)
            assertEquals(1, source.releases.get())
        }
    }

    @Test
    fun `one that ends by itself, or gives silence as another app got the microphone, is told`() {
        for (isSilenced in listOf(false, true)) {
            val source = FakeSource()
            val heard = Heard()
            microphone { source }.open(heard)
            runNext()
            if (isSilenced) {
                source.silenced = Microphone.Problem.BUSY
                repeat(10) { source.reads += 1600 }
            } else {
                source.reads += -1
            }
            runNext()
            assertEquals(listOf("opened", "failed BUSY"), heard.told)
            assertEquals(1, source.releases.get())
        }
    }

    @Test
    fun `an event on its way when it is closed is dropped`() {
        val source = FakeSource()
        val heard = Heard()
        val microphone = microphone { source }
        microphone.open(heard)
        val opened = main.poll(WAIT_S, TimeUnit.SECONDS)!!
        microphone.close()
        opened()
        assertTrue(heard.told.isEmpty())
    }

    @Test
    fun `when the user is done it records no more at once, and hands on all it has`() {
        val source = FakeSource().apply { rest = listOf(1600, 800) }
        val microphone = microphone { source }
        val heard = Heard()
        microphone.open(heard)
        runNext()
        microphone.finish()
        assertEquals("at once", 1, source.stops.get())
        assertEquals("the sound first", listOf(1600, 800, DRAINED), List(3) { heard.sound.poll(WAIT_S, TimeUnit.SECONDS) })
        assertEquals("let go before that is told", 1, source.releases.get())
        assertNull("nothing went wrong", main.poll())
    }

    @Test
    fun `done before the recorder was made, it never records and says that there is no more`() {
        val go = CountDownLatch(1)
        val source = FakeSource()
        val microphone = microphone { go.await(WAIT_S, TimeUnit.SECONDS); source }
        val heard = Heard()
        microphone.open(heard)
        microphone.finish()
        go.countDown()
        assertEquals(DRAINED, heard.sound.poll(WAIT_S, TimeUnit.SECONDS))
        assertEquals(0, source.starts.get())
        assertEquals(1, source.releases.get())
    }

    /** A recorder that Android takes long to open. */
    private class Slow(private val source: FakeSource) : ThreadedMicrophone.Source by source {
        val opening = CountDownLatch(1)
        val go = CountDownLatch(1)
        val released = CountDownLatch(1)

        override fun start(): Microphone.Problem? {
            opening.countDown()
            go.await(WAIT_S, TimeUnit.SECONDS)
            return source.start()
        }

        override fun release() {
            source.release()
            released.countDown()
        }
    }

    @Test
    fun `closing does not wait for a recorder that is being opened, which is let go as soon as it is`() {
        val slow = Slow(FakeSource())
        val microphone = microphone { slow }
        val heard = Heard()
        microphone.open(heard)
        assertTrue(slow.opening.await(WAIT_S, TimeUnit.SECONDS))
        val closing = Thread { microphone.close() }.apply { start(); join(WAIT_S * 100) }
        val waited = closing.isAlive
        slow.go.countDown()
        assertFalse("close() waits for Android", waited)
        assertTrue(slow.released.await(WAIT_S, TimeUnit.SECONDS))
        assertNull(main.poll())
        assertTrue(heard.told.isEmpty() && heard.sound.isEmpty())
    }

    @Test
    fun `done while the recorder is being opened, it stops as soon as it is and hands on what it has`() {
        val source = FakeSource().apply { rest = listOf(800) }
        val slow = Slow(source)
        val microphone = microphone { slow }
        val heard = Heard()
        microphone.open(heard)
        assertTrue(slow.opening.await(WAIT_S, TimeUnit.SECONDS))
        val finishing = Thread { microphone.finish() }.apply { start(); join(WAIT_S * 100) }
        val waited = finishing.isAlive
        slow.go.countDown()
        assertFalse("finish() waits for Android", waited)
        assertEquals(listOf(800, DRAINED), List(2) { heard.sound.poll(WAIT_S, TimeUnit.SECONDS) })
        assertEquals(1, source.releases.get())
    }

    private companion object {
        const val DRAINED = -7
        const val WAIT_S = 30L
    }
}
