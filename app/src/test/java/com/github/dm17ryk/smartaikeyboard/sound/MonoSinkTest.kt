package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A picked file's samples (#542, #577 review): kept at no more than 48 kHz, so its first minute takes a bounded
 * share of the heap whatever the file's rate.
 */
class MonoSinkTest {

    @Test
    fun `a file at 48 kHz or less keeps its rate and every sample`() {
        val sink = MonoSink(maxSeconds = 1).apply { inputRate(44_100) }
        repeat(1000) { sink.add(it / 1000f) }
        val pcm = sink.pcm()!!
        assertEquals(44_100, pcm.rate)
        assertEquals(1000, pcm.samples.size)
        assertEquals(0.5f, pcm.samples[500], 1e-6f)
    }

    @Test
    fun `a file at a higher rate is taken down by a whole factor, each sample the mean of its own`() {
        for ((input, kept) in listOf(192_000 to 48_000, 96_000 to 48_000, 88_200 to 44_100, 64_000 to 32_000)) {
            val sink = MonoSink(maxSeconds = 1).apply { inputRate(input) }
            val factor = input / kept
            repeat(factor * 10) { sink.add(if (it % factor == 0) 1f else 0f) }
            val pcm = sink.pcm()!!
            assertEquals("$input Hz", kept, pcm.rate)
            assertEquals("$input Hz", 10, pcm.samples.size)
            assertEquals("$input Hz", 1f / factor, pcm.samples[3], 1e-6f)
        }
    }

    @Test
    fun `the first seconds only, at most 48 kHz times the seconds`() {
        val seconds = 2
        val sink = MonoSink(seconds).apply { inputRate(192_000) }
        var fed = 0
        while (!sink.full && fed < 192_000 * 5) { sink.add(0.1f); fed++ }
        val pcm = sink.pcm()!!
        assertEquals(MonoSink.MAX_RATE * seconds, pcm.samples.size)
        assertTrue("stops at the limit: fed $fed", fed <= 192_000 * seconds)
    }

    @Test
    fun `no samples, no sound`() {
        assertNull(MonoSink(1).pcm())
        assertNull(MonoSink(1).apply { add(0.3f) }.pcm())
    }
}
