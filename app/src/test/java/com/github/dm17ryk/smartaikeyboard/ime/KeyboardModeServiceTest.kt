package com.github.dm17ryk.smartaikeyboard.ime

import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.ToolsPanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/** The choice of modes on the keyboard (#1123): the tiles, what a tap does, and where it is kept. */
@RunWith(RobolectricTestRunner::class)
class KeyboardModeServiceTest {

    private val prefs get() = TypingPrefs(ApplicationProvider.getApplicationContext())

    private fun modeTile(keyboard: KeyboardHarness, description: String): View =
        descendants(keyboard.keysContainer).single { it.contentDescription?.toString() == description }

    private fun stripShown(keyboard: KeyboardHarness) =
        descendants(keyboard.input).filterIsInstance<OneHandedStrip>().any { it.visibility == View.VISIBLE }

    @Test
    fun `a mode picked upright is laid out at once and kept for upright only`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            assertFalse(stripShown(keyboard))
            keyboard.useTool(Tool.KEYBOARD_MODE)
            val standard = keyboard.service.getString(R.string.tool_switched_on_desc, keyboard.service.getString(R.string.label_keyboardmode_standard))
            assertTrue("the mode in use is marked", modeTile(keyboard, standard).isSelected)
            modeTile(keyboard, keyboard.service.getString(R.string.label_keyboardmode_left)).performClick()
            ShadowLooper.idleMainLooper()
            assertTrue("the strip is beside the keys", stripShown(keyboard))
            assertTrue("back to the keys", descendants(keyboard.keysContainer).none { it is ToolsPanelView })
        }
        assertEquals(KeyboardMode.ONE_HANDED_LEFT, prefs.keyboardMode(ScreenTurn.UPRIGHT))
        assertEquals(KeyboardMode.STANDARD, prefs.keyboardMode(ScreenTurn.SIDEWAYS))
    }

    @Test
    fun `sideways has a choice of its own`() {
        applyScreen(Device.PHONE_LAND, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            keyboard.useTool(Tool.ONE_HANDED)
            assertTrue(stripShown(keyboard))
        }
        assertEquals(KeyboardMode.STANDARD, prefs.keyboardMode(ScreenTurn.UPRIGHT))
        assertEquals(KeyboardMode.ONE_HANDED_RIGHT, prefs.keyboardMode(ScreenTurn.SIDEWAYS))
    }

    @Test
    fun `the tool closes the modes again, and the grid button opens the tools, not the modes`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            keyboard.useTool(Tool.KEYBOARD_MODE)
            keyboard.useTool(Tool.KEYBOARD_MODE)
            assertTrue(descendants(keyboard.keysContainer).none { it is ToolsPanelView })
            keyboard.openTools()
            assertFalse(descendants(keyboard.keysContainer).filterIsInstance<ToolsPanelView>().single().showsModes)
        }
    }

    @Test
    fun `the one-handed setting of before holds for both turns until a mode is chosen`() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        app.getSharedPreferences(TypingPrefs.FILE, android.content.Context.MODE_PRIVATE).edit()
            .putString(TypingPrefs.KEY_ONE_HANDED, "LEFT").commit()
        for (turn in ScreenTurn.entries) assertEquals(KeyboardMode.ONE_HANDED_LEFT, prefs.keyboardMode(turn))
        prefs.setKeyboardMode(ScreenTurn.SIDEWAYS, KeyboardMode.STANDARD)
        assertEquals(KeyboardMode.ONE_HANDED_LEFT, prefs.keyboardMode(ScreenTurn.UPRIGHT))
        assertEquals(KeyboardMode.STANDARD, prefs.keyboardMode(ScreenTurn.SIDEWAYS))
    }
}
