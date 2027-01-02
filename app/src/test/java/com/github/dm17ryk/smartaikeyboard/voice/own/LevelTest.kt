package com.github.dm17ryk.smartaikeyboard.voice.own

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelTest {
    @Test
    fun `quiet and loud speech get the same level, silence stays silence`() {
        for (loud in listOf(0.01f, 0.1f, 0.9f)) {
            assertEquals(Level.TARGET, Level.peak(Level.whole(Sound.speech(100, loud))), 0.001f)
        }
        assertEquals(0f, Level.peak(Level.whole(Sound.silence(100))), 0f)
        assertTrue("noise is not made speech", Level.peak(Level.whole(Sound.speech(100, 0.0005f))) < 0.1f)
        assertEquals(0, Level.whole(FloatArray(0)).size)
    }

    @Test
    fun `running sound is never cut off, and comes to the level at once`() {
        val level = RunningLevel()
        assertEquals(Level.TARGET, Level.peak(level.next(Sound.speech(100, 0.02f))), 0.001f)
        level.next(Sound.speech(100, 0.8f))
        assertEquals(Level.TARGET, Level.peak(level.next(Sound.speech(100, 0.8f))), 0.001f)
    }

    @Test
    fun `speech right after silence keeps its shape`() {
        val level = RunningLevel()
        level.next(Sound.silence(100))
        val out = level.next(Sound.speech(100, 0.8f))
        assertTrue(out.all { Math.abs(Math.abs(it) - Level.TARGET) < 0.001f })
    }

    @Test
    fun `a pause between words is not made loud`() {
        val level = RunningLevel()
        level.next(Sound.speech(100, 0.5f))
        var noise = 0f
        repeat(20) { noise = Level.peak(level.next(Sound.speech(100, 0.002f))) }
        assertTrue("$noise", noise < 0.004f)
    }

    @Test
    fun `sound below the quietest is made louder no further`() {
        val level = RunningLevel(quietest = 0.2f)
        assertEquals("2.5 times", 0.01f, Level.peak(level.next(Sound.speech(100, 0.004f))), 0.0005f)
        assertEquals(0.25f, Level.peak(level.next(Sound.speech(100, 0.1f))), 0.001f)
        level.next(Sound.speech(100, 0.8f))
        assertEquals(Level.TARGET, Level.peak(level.next(Sound.speech(100, 0.8f))), 0.001f)
    }

    @Test
    fun `blocks keep every sample in order`() {
        val blocks = Blocks(512)
        val out = mutableListOf<Float>()
        val sound = FloatArray(5000) { it.toFloat() + 1 }
        for (at in sound.indices step 700) blocks.add(sound.copyOfRange(at, minOf(at + 700, sound.size))) { out += it.toList() }
        blocks.rest { out += it.toList() }
        blocks.rest { throw AssertionError("nothing is left") }
        assertEquals(sound.toList(), out.take(5000))
        assertTrue(out.drop(5000).all { it == 0f })
        assertEquals(0, out.size % 512)
    }
}
