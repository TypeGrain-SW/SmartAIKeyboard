package com.github.dm17ryk.smartaikeyboard.voice

import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLibrary.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowBuild
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** [SpeechLibrary] (#996): every way it can go is an answer, it is loaded once, and never at the start. */
@RunWith(RobolectricTestRunner::class)
class SpeechLibraryTest {
    private val loads = AtomicInteger()

    private fun library(
        processors: Array<String> = arrayOf("arm64-v8a"),
        installed: Boolean = true,
        load: () -> Unit = {},
    ) = SpeechLibrary({ processors }, { installed }, { loads.incrementAndGet(); load() })

    @Test
    fun `an arm64 phone gets the library`() {
        val library = library()
        assertNull("nobody asked yet", library.outcome)
        assertEquals(Outcome.READY, library.load())
        assertEquals(Outcome.READY, library.outcome)
    }

    @Test
    fun `another processor is an answer, and nothing is loaded`() {
        assertEquals(Outcome.WRONG_PROCESSOR, library(processors = arrayOf("x86_64")).load())
        assertEquals("a 32-bit phone has no 64-bit processor type", Outcome.WRONG_PROCESSOR, library(processors = emptyArray()).load())
        assertEquals(0, loads.get())
    }

    @Test
    fun `a missing library is an answer, and nothing is loaded`() {
        assertEquals(Outcome.MISSING, library(installed = false).load())
        assertEquals(0, loads.get())
    }

    @Test
    fun `a library that does not load is an answer, not a crash`() {
        assertEquals(Outcome.FAILED, library { throw UnsatisfiedLinkError("dlopen failed") }.load())
        assertEquals(Outcome.FAILED, library { throw ExceptionInInitializerError("JNI_OnLoad") }.load())
        assertEquals(Outcome.FAILED, library { throw SecurityException("not allowed") }.load())
    }

    @Test
    fun `it is loaded once, and a failure is not tried again`() {
        val good = library()
        repeat(3) { assertEquals(Outcome.READY, good.load()) }
        assertEquals(1, loads.get())

        val bad = library { throw UnsatisfiedLinkError("dlopen failed") }
        repeat(3) { assertEquals(Outcome.FAILED, bad.load()) }
        assertEquals(2, loads.get())
    }

    @Test
    fun `threads that ask at the same time share one load`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        val library = library { inside.countDown(); go.await(10, TimeUnit.SECONDS) }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val answers = List(4) { pool.submit<Outcome> { library.load() } }
            assertEquals(true, inside.await(10, TimeUnit.SECONDS))
            assertNull("not ready before it is loaded", library.outcome)
            go.countDown()
            answers.forEach { assertEquals(Outcome.READY, it.get(10, TimeUnit.SECONDS)) }
            assertEquals(1, loads.get())
        } finally {
            go.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun `the keyboard's start does not load it`() {
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            assertNull(SpeechLibrary.shared.outcome)
        }
    }

    @Test
    fun `on a real phone the processor is asked first, then Android's own load`() {
        ShadowBuild.setSupported64BitAbis(arrayOf("x86_64"))
        assertEquals(Outcome.WRONG_PROCESSOR, SpeechLibrary.ofThisPhone().load())

        // The PC that runs the test has no such library: the real System.loadLibrary fails here.
        ShadowBuild.setSupported64BitAbis(arrayOf("arm64-v8a"))
        assertEquals(Outcome.FAILED, SpeechLibrary.ofThisPhone().load())
    }
}
