package com.github.dm17ryk.smartaikeyboard.voice.own

import org.junit.Assert.assertEquals
import org.junit.Test

/** What Silero's detector is given (#1293): without the end of the window before it hears nothing. */
class SileroDetectorTest {
    private val given = mutableListOf<List<Float>>()
    private var resets = 0
    private val detector = SileroDetector(compute = { given += it.toList(); 0.7f }, forget = { resets++ })

    /** Its samples are numbers from [first] on. */
    private fun window(first: Int) = FloatArray(SpeechDetector.WINDOW) { (first + it).toFloat() }

    @Test
    fun `each window comes with the end of the one before`() {
        assertEquals(0.7f, detector.speech(window(1)), 0f)
        detector.speech(window(513))
        assertEquals(List(64) { 0f } + window(1).toList(), given[0])
        assertEquals((449..1024).map { it.toFloat() }, given[1])
    }

    @Test
    fun `a reset forgets the window before too`() {
        detector.speech(window(1))
        detector.reset()
        detector.speech(window(1))
        assertEquals(1, resets)
        assertEquals(given[0], given[1])
    }
}
