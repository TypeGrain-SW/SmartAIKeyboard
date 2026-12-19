package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The Lens tool (#401) switches the lens key where Keys & look > Size keeps it: the tool and the setting
 * always agree, and nothing else in the style changes.
 */
@RunWith(RobolectricTestRunner::class)
class LensToolTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the tool turns the setting on and off`() {
        assertFalse("off on a new install", LensTool.isOn(context))
        assertTrue(LensTool.toggle(context))
        assertTrue("the settings page reads it on", StylePrefs.load(context).lensKey)
        assertFalse(LensTool.toggle(context))
        assertFalse(StylePrefs.load(context).lensKey)
    }

    @Test
    fun `the tool shows what the settings page saved`() {
        // As the Size page's switch saves it: the whole style, with the lens key on.
        StylePrefs.save(context, StylePrefs.load(context).copy(lensKey = true))
        assertTrue(LensTool.isOn(context))
        assertEquals(setOf(Tool.LENS), Tools.switchedOn(incognito = false, lensKey = LensTool.isOn(context)))
        // A tap on the tool then turns it off, for the page too.
        assertFalse(LensTool.toggle(context))
        assertFalse(StylePrefs.load(context).lensKey)
    }

    @Test
    fun `the tool keeps the rest of the style`() {
        StylePrefs.save(context, KeyboardStyle(heightPct = 120, legendPct = 110, gapDp = 6))
        val before = StylePrefs.load(context)
        LensTool.toggle(context)
        assertEquals(before.copy(lensKey = true), StylePrefs.load(context))
    }

    @Test
    fun `a switch tool is read with its state`() {
        assertEquals("Lens key, on", Tool.LENS.switchDescription(context, on = true))
        assertEquals("Lens key, off", Tool.LENS.switchDescription(context, on = false))
        assertEquals("Lens", Tool.LENS.title(context))
    }
}
