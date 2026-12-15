package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The pinned tools as the real keyboard loads them (#463): with nothing saved, the tool row has the new
 * default, Clipboard included; a row the user saved keeps its tools, and what is saved is not rewritten.
 */
@RunWith(RobolectricTestRunner::class)
class PinnedToolsServiceTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val prefs = app.getSharedPreferences(LlmKeyboardService.TOOL_PREFS, Context.MODE_PRIVATE)

    @Test
    fun `nothing saved, the tool row shows the new default with Clipboard`() {
        prefs.edit().clear().commit()
        assertEquals(Tools.DEFAULT_PINNED.map { it.label }, rowTools())
        assertNull("the default is not written as a choice", prefs.getString(LlmKeyboardService.KEY_PINNED, null))
    }

    @Test
    fun `a saved row stays as the user left it, without Clipboard`() {
        val four = "STYLE,TRANSLATE,FIX_ERRORS,PUNCTUATION"
        prefs.edit()
            .putString(LlmKeyboardService.KEY_PINNED, four)
            .putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION)
            .commit()
        assertEquals(listOf("Fix & style", "Translate", "Fix errors", "Punctuation"), rowTools())
        assertEquals(four, prefs.getString(LlmKeyboardService.KEY_PINNED, null))
    }

    @Test
    fun `an install still on the oldest default row moves to the new default`() {
        prefs.edit().putString(LlmKeyboardService.KEY_PINNED, Tools.format(Tools.OLD_DEFAULT_PINNED)).commit()
        assertEquals(Tools.DEFAULT_PINNED.map { it.label }, rowTools())
    }

    /** The labels of the pinned tools on the open tool row, in their order (English, untranslated names). */
    private fun rowTools(): List<String> {
        applyScreen(Device.PHONE, Look.LIGHT)
        return KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start(language = "en")
            keyboard.openToolRow()
            val toolbar = keyboard.toolbar as ViewGroup
            val shown = (0 until toolbar.childCount).map { toolbar.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            shown.mapNotNull { v -> Tool.entries.firstOrNull { it.description(app) == v.contentDescription?.toString() }?.label }
        }
    }
}
