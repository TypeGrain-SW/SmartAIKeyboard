package com.github.dm17ryk.smartaikeyboard.ui.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The joystick (#401): the finger's offset sets the lens's direction and speed. */
class JoystickMotionTest {

    // Dead zone 10 px, full speed at 60 px; 100 to 600 px per second.
    private val joystick = JoystickMotion(deadPx = 10f, fullPx = 60f, minSpeed = 100f, maxSpeed = 600f)
    private val start = LensPoint(500f, 300f)

    @Test
    fun `a finger resting where it went down leaves the lens still`() {
        assertEquals(start, joystick.next(start, 0f, 0f, 16))
        assertEquals(start, joystick.next(start, 6f, -7f, 16))
        assertEquals(0f, joystick.speed(10f))
    }

    @Test
    fun `the speed grows from the slowest past the dead zone to the fastest at full tilt`() {
        assertEquals(100f, joystick.speed(10.0001f), 0.1f)
        // Half way: a quarter of the range, the square of the tilt.
        assertEquals(100f + 500f * 0.25f, joystick.speed(35f), 0.1f)
        assertEquals(600f, joystick.speed(60f), 0.1f)
        assertEquals(600f, joystick.speed(300f), 0.1f)
    }

    @Test
    fun `the lens goes the finger's way`() {
        val right = joystick.next(start, 60f, 0f, 50)
        assertEquals(530f, right.x, 0.01f)
        assertEquals(300f, right.y, 0.01f)
        val upLeft = joystick.next(start, -30f, -40f, 1000L)
        // 50 px off: (40 / 50)^2 of the range; along (-0.6, -0.8). The step is cut to 50 ms.
        val v = 100f + 500f * 0.64f
        assertEquals(500f - 0.6f * v * 0.05f, upLeft.x, 0.01f)
        assertEquals(300f - 0.8f * v * 0.05f, upLeft.y, 0.01f)
    }

    @Test
    fun `steps add up over frames`() {
        var p = start
        repeat(10) { p = joystick.next(p, 0f, 60f, 16) }
        assertEquals(300f + 600f * 0.16f, p.y, 0.01f)
    }

    @Test
    fun `no time, no move`() {
        assertEquals(start, joystick.next(start, 60f, 0f, 0))
    }

    @Test
    fun `made for the keys, the joystick moves a key and a half to eight keys a second`() {
        val keys = JoystickMotion.forKeys(density = 2f, keyPitchPx = 80f)
        assertEquals(0f, keys.speed(JoystickMotion.DEAD_DP * 2f))
        assertTrue(keys.speed(JoystickMotion.DEAD_DP * 2f + 0.01f) in 119f..121f)
        assertEquals(640f, keys.speed(JoystickMotion.FULL_DP * 2f), 0.01f)
    }
}
