package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.BarNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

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
        assertEquals(
            "on a 411dp phone the tool row has room for five pins at ToolbarView.PIN_DP, none under " +
                "ToolbarView.MIN_PIN_DP: if those widths change, fewer may show",
            Tools.DEFAULT_PINNED.map { it.label }, rowTools(),
        )
        assertNull("the default is not written as a choice", prefs.getString(LlmKeyboardService.KEY_PINNED, null))
    }

    @Test
    fun `a saved row stays as the user left it, without Clipboard`() {
        saveFour()
        assertEquals(listOf("Fix & style", "Translate", "Fix errors", "Punctuation"), rowTools())
        assertEquals(FOUR, prefs.getString(LlmKeyboardService.KEY_PINNED, null))
    }

    @Test
    fun `an install still on the oldest default row moves to the new default`() {
        prefs.edit().putString(LlmKeyboardService.KEY_PINNED, Tools.format(Tools.OLD_DEFAULT_PINNED)).commit()
        assertEquals("five pins fit a 411dp phone's tool row (ToolbarView.PIN_DP, MIN_PIN_DP)", Tools.DEFAULT_PINNED.map { it.label }, rowTools())
    }

    @Test
    fun `pinned where the window is too narrow, the note says it stays in the tools panel`() {
        saveFour()
        RuntimeEnvironment.setQualifiers(NARROW)
        val (note, tile) = pinInToolsPanel(Tool.CLIPBOARD)
        assertEquals("Clipboard is pinned; this window is too narrow to show it on the bar, so it is here, in All tools.", note)
        assertEquals(
            "the tile does not say it is left out",
            "${Tool.CLIPBOARD.description(app)}, pinned; the window is too narrow to show it on the bar", tile,
        )
        assertEquals("the pin is saved all the same", "$FOUR,CLIPBOARD", prefs.getString(LlmKeyboardService.KEY_PINNED, null))
    }

    @Test
    fun `the pin notes speak the phone's language`() {
        saveFour()
        RuntimeEnvironment.setQualifiers("ru-$NARROW")
        val (note, tile) = pinInToolsPanel(Tool.CLIPBOARD)
        val title = Tool.CLIPBOARD.title(app)
        assertEquals(
            "Инструмент «$title» закреплён, но в этом окне ему не хватает места на панели инструментов, поэтому он здесь, во «Всех инструментах».",
            note,
        )
        assertEquals(
            "${Tool.CLIPBOARD.description(app)}, закреплён; окно слишком узкое, чтобы показать его на панели инструментов", tile,
        )
    }

    @Test
    fun `pinned where the bar has room, the note says it is on the bar`() {
        saveFour()
        applyScreen(Device.PHONE, Look.LIGHT)
        val (note, tile) = pinInToolsPanel(Tool.CLIPBOARD)
        assertEquals("Clipboard is on the bar.", note)
        assertEquals(Tool.CLIPBOARD.description(app), tile)
    }

    private fun saveFour() {
        prefs.edit()
            .putString(LlmKeyboardService.KEY_PINNED, FOUR)
            .putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION)
            .commit()
    }

    /** Pins [tool] from the tools panel (touch and hold its tile): the note under the tiles, and the tile's description then. */
    private fun pinInToolsPanel(tool: Tool): Pair<String, String> = KeyboardHarness(Look.LIGHT).use { keyboard ->
        keyboard.start(language = "en")
        keyboard.openTools()
        fun tile(): View = descendants(keyboard.keysContainer)
            .single { it.contentDescription?.toString()?.startsWith(tool.description(app)) == true && it is ViewGroup }
        tile().performLongClick()
        idle()
        val note = descendants(keyboard.keysContainer).filterIsInstance<BarNote>().single().text.toString()
        note to tile().contentDescription.toString()
    }

    private fun descendants(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { descendants(v.getChildAt(it)) } else emptyList()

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

    private companion object {
        const val FOUR = "STYLE,TRANSLATE,FIX_ERRORS,PUNCTUATION"
        /** A window narrower than any test device: the tool row has room for three pins. */
        const val NARROW = "w320dp-h640dp-port-xxhdpi"
    }
}
