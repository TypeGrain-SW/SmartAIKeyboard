package com.github.dm17ryk.smartaikeyboard.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** Was there sound (#1222), from the loudness and the begin of speech that a recognizer tells. */
class SoundCheckTest {
    private fun heard(vararg levels: Float, began: Boolean = false) = SoundCheck().apply {
        levels.forEach(::level)
        if (began) speechBegan()
    }.heard

    @Test
    fun `speech rises above the room, in any scale`() {
        assertEquals(true, heard(-2f, -1.5f, 5f, 7f, 8f, 0f))
        assertEquals(true, heard(40f, 41f, 55f, 52f, 60f))
        assertEquals("speech from the first moment", true, heard(8f, 9f, 8f, -2f))
    }

    @Test
    fun `a silent room is no sound, even when speech is said to have begun`() {
        assertEquals(false, heard(-2f, -1.2f, 0.5f, -2f, 1f, -1f))
        assertEquals(false, heard(-2f, -1.2f, 0.5f, -2f, 1f, -1f, began = true))
    }

    @Test
    fun `one knock is no speech`() = assertEquals(false, heard(-2f, 9f, -2f, -1f, -2f, 8f))

    @Test
    fun `without a loudness that changes, the begin of speech tells`() {
        assertEquals(false, heard())
        assertEquals(true, heard(began = true))
        assertEquals(true, heard(0f, 0f, 0f, 0f, began = true))
        assertEquals(false, heard(0f, 0f, 0f, 0f))
        assertEquals(false, heard(Float.NaN, Float.NEGATIVE_INFINITY, 9f, 9f, 9f))
    }
}
