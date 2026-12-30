package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Where Android's full-screen text box may cover the app (#1118): only on a phone turned sideways. */
@RunWith(RobolectricTestRunner::class)
class FullscreenModeTest {

    @Test
    fun `a tablet never opens the full-screen box`() {
        for (device in listOf(Device.TABLET7, Device.TABLET7_LAND, Device.TABLET10, Device.TABLET10_LAND)) check(device, false)
    }

    @Test
    fun `a phone upright has no full-screen box`() = check(Device.PHONE, false)

    @Test
    fun `a phone turned sideways keeps Android's choice, the box`() = check(Device.PHONE_LAND, true)

    /** Starts the keyboard on [device] and lets the framework decide, as when a field opens. */
    private fun check(device: Device, fullscreen: Boolean) {
        applyScreen(device, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            assertEquals(device.id, fullscreen, keyboard.service.onEvaluateFullscreenMode())
        }
    }
}