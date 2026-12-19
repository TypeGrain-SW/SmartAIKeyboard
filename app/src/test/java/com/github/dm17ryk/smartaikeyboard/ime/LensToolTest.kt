package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The Lens tool (#401) switches lens mode on and off, kept with the typing settings; the old lens key's
 * setting is dropped and never read.
 */
@RunWith(RobolectricTestRunner::class)
class LensToolTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the tool turns lens mode on and off`() {
        assertFalse("off on a new install", LensTool.isOn(context))
        assertTrue(LensTool.toggle(context))
        assertTrue("kept", TypingPrefs(context).lensMode)
        assertEquals(setOf(Tool.LENS), Tools.switchedOn(incognito = false, lens = LensTool.isOn(context)))
        assertFalse(LensTool.toggle(context))
        assertFalse(TypingPrefs(context).lensMode)
        assertEquals(emptySet<Tool>(), Tools.switchedOn(incognito = false, lens = LensTool.isOn(context)))
    }

    @Test
    fun `the tool leaves the style alone`() {
        StylePrefs.save(context, KeyboardStyle(heightPct = 120, legendPct = 110, gapDp = 6, lensOffsetDp = 40))
        val before = StylePrefs.load(context)
        LensTool.toggle(context)
        assertEquals(before, StylePrefs.load(context))
    }

    @Test
    fun `the old lens key's setting is dropped, whatever it held, and does not turn lens mode on`() {
        for (old in listOf("true", "false", "garbage", "")) {
            context.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE).edit()
                .putString(KeyboardStyle.LEGACY_LENS_KEY, old).commit()
            val style = StylePrefs.load(context)
            assertEquals(KeyboardStyle().lensOffsetDp, style.lensOffsetDp)
            assertFalse(
                "removed after $old",
                context.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE).contains(KeyboardStyle.LEGACY_LENS_KEY),
            )
            assertFalse(LensTool.isOn(context))
        }
    }

    @Test
    fun `the lens offset is kept as a step of the slider, and broken values fall back`() {
        fun stored(value: String) = KeyboardStyle.fromMap(mapOf(KeyboardStyle.LENS_OFFSET to value)).lensOffsetDp
        assertEquals(KeyboardStyle.DEFAULT_LENS_OFFSET_DP, KeyboardStyle().lensOffsetDp)
        assertEquals(40, stored("40"))
        assertEquals("to the nearest step", 12, stored("13"))
        assertEquals(KeyboardStyle.LENS_OFFSET_RANGE.last, stored("500"))
        assertEquals(0, stored("-8"))
        assertEquals(KeyboardStyle.DEFAULT_LENS_OFFSET_DP, stored("x"))
        assertEquals(36, KeyboardStyle.fromMap(KeyboardStyle(lensOffsetDp = 36).toMap()).lensOffsetDp)
        assertTrue(KeyboardStyle.fromMap(KeyboardStyle(lensSpeech = true).toMap()).lensSpeech)
        assertFalse("speech is off by default", KeyboardStyle().lensSpeech)
    }

    @Test
    fun `a switch tool is read with its state`() {
        assertEquals("Lens mode, on", Tool.LENS.switchDescription(context, on = true))
        assertEquals("Lens mode, off", Tool.LENS.switchDescription(context, on = false))
        assertEquals("Lens", Tool.LENS.title(context))
    }
}
