package com.github.dm17ryk.smartaikeyboard.feedback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What is left of an error nobody caught (#1282): with no handler before ours, its thread and stack are printed. */
@RunWith(RobolectricTestRunner::class)
class CrashCatcherTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val error = IllegalStateException("boom", RuntimeException("the cause"))

    /** What [block] prints to System.err. */
    private fun printed(block: (said: () -> String) -> Unit): String {
        val before = System.err
        val bytes = ByteArrayOutputStream()
        System.setErr(PrintStream(bytes, true))
        try {
            block(bytes::toString)
        } finally {
            System.setErr(before)
        }
        return bytes.toString()
    }

    private fun crash(handler: Thread.UncaughtExceptionHandler) = Thread({ throw error }, "the-culprit").apply {
        uncaughtExceptionHandler = handler
        start()
        join()
    }

    @Test
    fun `with no handler before, the error and its thread are printed, and then the process ends`() {
        val atEnd = mutableListOf<String>()
        printed { said -> crash(CrashCatcher.handler(app, null, end = { atEnd += said() })) }
        val text = atEnd.single()
        assertTrue(text, "\"the-culprit\"" in text)
        assertTrue(text, error.stackTraceToString() in text)
        assertEquals("kept as well", listOf(CrashReport.titleOf(error)), CrashCatcher.store(app).pending().map { it.info.title })
    }

    @Test
    fun `the handler that stood there before ends the process itself, and nothing is printed`() {
        val told = mutableListOf<Pair<String, Throwable>>()
        var ends = 0
        val text = printed { crash(CrashCatcher.handler(app, { thread, e -> told += thread.name to e }, end = { ends++ })) }
        assertEquals(listOf("the-culprit" to error), told)
        assertEquals(0, ends)
        assertTrue(text, "the-culprit" !in text)
    }
}
