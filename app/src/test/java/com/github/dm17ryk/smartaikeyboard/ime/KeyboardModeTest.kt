package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardModeTest {

    @Test
    fun `nothing saved takes over the one-handed setting of before`() {
        assertEquals(KeyboardMode.STANDARD, KeyboardModes.parse(null, null))
        assertEquals(KeyboardMode.STANDARD, KeyboardModes.parse(null, "OFF"))
        assertEquals(KeyboardMode.ONE_HANDED_LEFT, KeyboardModes.parse(null, "LEFT"))
        assertEquals(KeyboardMode.ONE_HANDED_RIGHT, KeyboardModes.parse(null, "RIGHT"))
    }

    @Test
    fun `a chosen mode goes before the old setting`() {
        assertEquals(KeyboardMode.STANDARD, KeyboardModes.parse("STANDARD", "LEFT"))
        assertEquals("an unknown name is as nothing saved", KeyboardMode.ONE_HANDED_LEFT, KeyboardModes.parse("CIRCLE", "LEFT"))
        for (mode in KeyboardMode.entries) assertEquals(mode, KeyboardModes.parse(KeyboardModes.format(mode), "LEFT"))
    }

    @Test
    fun `a mode that is not built shows as Standard`() {
        for (mode in KeyboardMode.entries) {
            assertEquals(if (mode in KeyboardModes.BUILT) mode else KeyboardMode.STANDARD, KeyboardModes.shown(mode))
        }
    }

    @Test
    fun `every side has its mode`() {
        for (side in OneHandedMode.entries) assertEquals(side, KeyboardModes.of(side).side)
    }

    @Test
    fun `the One-handed tool goes to the last side and back to Standard`() {
        assertEquals(KeyboardMode.ONE_HANDED_LEFT, KeyboardModes.toggleOneHanded(KeyboardMode.STANDARD, OneHandedMode.LEFT))
        assertEquals(KeyboardMode.ONE_HANDED_RIGHT, KeyboardModes.toggleOneHanded(KeyboardMode.SPLIT, OneHandedMode.RIGHT))
        assertEquals(KeyboardMode.STANDARD, KeyboardModes.toggleOneHanded(KeyboardMode.ONE_HANDED_LEFT, OneHandedMode.RIGHT))
    }

    @Test
    fun `a wider than tall screen is sideways, a square one upright`() {
        assertEquals(ScreenTurn.UPRIGHT, ScreenTurn.of(800, 1340))
        assertEquals(ScreenTurn.SIDEWAYS, ScreenTurn.of(1340, 800))
        assertEquals(ScreenTurn.UPRIGHT, ScreenTurn.of(800, 800))
    }
}
