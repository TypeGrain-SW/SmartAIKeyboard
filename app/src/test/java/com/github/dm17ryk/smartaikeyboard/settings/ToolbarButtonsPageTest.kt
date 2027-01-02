package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.ime.PinnedTools
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Settings > Typing > Toolbar buttons (#24): every tool with its switch and its place on the bar. It
 * reads and writes the pins the tools panel's touch and hold uses, so the page, the panel and the bar
 * above the keys always agree.
 */
@RunWith(RobolectricTestRunner::class)
class ToolbarButtonsPageTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val prefs = PinnedTools.prefs(app)

    @Before
    fun phone() {
        applyScreen(Device.PHONE, Look.LIGHT)
        FirstRunHelp.step(app).markShown()
    }

    /** The Hebrew case changes the JVM's default locale: the next test class starts in English again. */
    @After
    fun english() {
        applyScreen(Device.PHONE, Look.LIGHT)
    }

    @Test
    fun `every tool is listed once, the pinned ones first in the bar's order, each read out with its state`() {
        withPage { activity ->
            val shown = rows(activity)
            assertEquals("every tool, once", Tool.entries.toSet(), shown.keys)
            assertEquals(Tool.entries.size, shown.size)
            val onBar = Tools.DEFAULT_PINNED
            assertEquals("the pinned tools first, in their order", onBar + Tools.unpinned(onBar), shown.keys.toList())
            onBar.forEachIndexed { i, tool ->
                val row = shown.getValue(tool)
                assertEquals(tool.title(activity), row.contentDescription)
                assertEquals("On the bar, ${i + 1} of ${onBar.size}", ViewCompat.getStateDescription(row))
                assertTrue("${tool.name} reads as a switch that is on", node(row).checked == AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE)
            }
            Tools.unpinned(onBar).forEach { tool ->
                assertEquals("Not on the bar", ViewCompat.getStateDescription(shown.getValue(tool)))
                assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE, node(shown.getValue(tool)).checked)
            }
            assertTrue(texts(activity).contains("ON THE BAR: 5 OF ${Tools.MAX_PINNED}"))
        }
    }

    @Test
    fun `a tool turned off and on is saved and shows on the bar above the keys`() {
        withPage { activity ->
            row(activity, Tool.TRANSLATE).performClick()
            idle()
            val without = Tools.DEFAULT_PINNED - Tool.TRANSLATE
            assertEquals(without, PinnedTools.load(app))
            assertEquals("Not on the bar", ViewCompat.getStateDescription(row(activity, Tool.TRANSLATE)))

            row(activity, Tool.EDIT).performClick()
            idle()
            assertEquals("a tool turned on goes to the bar's end", without + Tool.EDIT, PinnedTools.load(app))
            assertEquals("On the bar, 5 of 5", ViewCompat.getStateDescription(row(activity, Tool.EDIT)))
        }
        assertEquals(Tools.format(Tools.DEFAULT_PINNED - Tool.TRANSLATE + Tool.EDIT), prefs.getString(LlmKeyboardService.KEY_PINNED, null))
        assertEquals((Tools.DEFAULT_PINNED - Tool.TRANSLATE + Tool.EDIT).map { it.description(app) }, toolRow())
    }

    @Test
    fun `the order changes with the arrows and with a screen reader's Move up and Move down, and the bar follows`() {
        withPage { activity ->
            val clipboard = row(activity, Tool.CLIPBOARD)
            val actions = node(clipboard).actionList.mapNotNull { it.label?.toString() }
            assertTrue("the last can move up", "Move up" in actions)
            assertFalse("the last cannot move down", "Move down" in actions)
            assertFalse("the first cannot move up", "Move up" in node(row(activity, Tool.STYLE)).actionList.mapNotNull { it.label?.toString() })
            assertTrue("a tool not on the bar has no place to move", node(row(activity, Tool.EDIT)).actionList.none { it.label != null })

            screenReaderAction(clipboard, "Move up")
            idle()
            val once = listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.CLIPBOARD, Tool.PUNCTUATION)
            assertEquals(once, PinnedTools.load(app))
            assertEquals("On the bar, 4 of 5", ViewCompat.getStateDescription(row(activity, Tool.CLIPBOARD)))

            // The arrows: ↑ moves it up once more, then ↓ moves Style down one place.
            arrow(row(activity, Tool.CLIPBOARD), "↑").performClick()
            idle()
            arrow(row(activity, Tool.STYLE), "↓").performClick()
            idle()
            val moved = listOf(Tool.TRANSLATE, Tool.STYLE, Tool.CLIPBOARD, Tool.FIX_ERRORS, Tool.PUNCTUATION)
            assertEquals(moved, PinnedTools.load(app))

            // An arrow at the end does nothing, and its tap does not turn the tool off.
            val stuck = arrow(row(activity, Tool.TRANSLATE), "↑")
            assertFalse(stuck.isEnabled)
            stuck.performClick()
            idle()
            assertEquals(moved, PinnedTools.load(app))
        }
        assertEquals(
            listOf(Tool.TRANSLATE, Tool.STYLE, Tool.CLIPBOARD, Tool.FIX_ERRORS, Tool.PUNCTUATION).map { it.description(app) },
            toolRow(),
        )
    }

    @Test
    fun `a full bar takes no sixth tool and says so, naming it`() {
        withPage { activity ->
            assertEquals(Tools.MAX_PINNED, Tools.DEFAULT_PINNED.size)
            val full = activity.getString(R.string.toolbar_buttons_full, Tools.MAX_PINNED)
            assertTrue("a full bar says it is full", texts(activity).contains(full))

            row(activity, Tool.EDIT).performClick()
            idle()
            assertEquals("nothing is dropped or added", Tools.DEFAULT_PINNED, PinnedTools.load(app))
            assertNull("the default is still not written as a choice", prefs.getString(LlmKeyboardService.KEY_PINNED, null))
            assertEquals("Not on the bar", ViewCompat.getStateDescription(row(activity, Tool.EDIT)))
            val tried = activity.getString(R.string.toolbar_buttons_full_tried, Tool.EDIT.title(activity))
            val line = textView(activity, tried)
            assertEquals("the line is read out when it changes", View.ACCESSIBILITY_LIVE_REGION_POLITE, line.accessibilityLiveRegion)

            // One off: room again, and the full line goes.
            row(activity, Tool.PUNCTUATION).performClick()
            idle()
            assertFalse(texts(activity).any { it == full || it == tried })
            row(activity, Tool.EDIT).performClick()
            idle()
            assertEquals(Tools.DEFAULT_PINNED - Tool.PUNCTUATION + Tool.EDIT, PinnedTools.load(app))
        }
    }

    @Test
    fun `Reset to default brings back the default bar and saves no choice`() {
        PinnedTools.save(app, listOf(Tool.INCOGNITO, Tool.EMOJI))
        prefs.edit().putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION).commit()
        withPage { activity ->
            assertEquals("On the bar, 1 of 2", ViewCompat.getStateDescription(row(activity, Tool.INCOGNITO)))
            textView(activity, activity.getString(R.string.toolbar_buttons_reset)).performClick()
            idle()
            assertFalse(prefs.contains(LlmKeyboardService.KEY_PINNED))
            assertEquals(Tools.PINS_VERSION, prefs.getInt(LlmKeyboardService.KEY_PINS_VERSION, 0))
            assertEquals(Tools.DEFAULT_PINNED, PinnedTools.load(app))
            assertEquals(Tools.DEFAULT_PINNED + Tools.unpinned(Tools.DEFAULT_PINNED), rows(activity).keys.toList())
            assertTrue(texts(activity).contains(activity.getString(R.string.toolbar_buttons_reset_done)))
        }
        assertEquals(Tools.DEFAULT_PINNED.map { it.description(app) }, toolRow())
    }

    @Test
    fun `a tool pinned in the tools panel shows on the page, and one taken off there too`() {
        PinnedTools.save(app, listOf(Tool.STYLE, Tool.TRANSLATE))
        prefs.edit().putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION).commit()
        holdInToolsPanel(Tool.DRAW_ME)
        holdInToolsPanel(Tool.STYLE)
        withPage { activity ->
            assertEquals(listOf(Tool.TRANSLATE, Tool.DRAW_ME), rows(activity).keys.take(2))
            assertEquals("On the bar, 2 of 2", ViewCompat.getStateDescription(row(activity, Tool.DRAW_ME)))
            assertEquals("Not on the bar", ViewCompat.getStateDescription(row(activity, Tool.STYLE)))
        }
    }

    @Test
    fun `a tool turned on on the page is marked pinned in the tools panel`() {
        PinnedTools.save(app, listOf(Tool.STYLE))
        prefs.edit().putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION).commit()
        withPage { activity ->
            row(activity, Tool.CLIPBOARD).performClick()
            idle()
        }
        // Touch and hold in the panel now takes it off (it was pinned), as the note under the tiles says.
        assertEquals("Clipboard is off the bar.", holdInToolsPanel(Tool.CLIPBOARD))
        assertEquals(listOf(Tool.STYLE), PinnedTools.load(app))
    }

    @Test
    fun `Typing's Toolbar section leads to the page and lists the tools on the bar`() {
        PinnedTools.save(app, listOf(Tool.TRANSLATE, Tool.CLIPBOARD))
        prefs.edit().putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION).commit()
        withPage(SettingsPage.TYPING) { activity ->
            val title = activity.getString(R.string.toolbar_buttons_title)
            val link = descendants(activity.window.decorView).single { it.contentDescription == "$title. Translate, Clipboard" }
            link.performClick()
            idle()
            assertEquals(Tool.entries.size, rows(activity).size)
        }
        assertEquals(SettingsPage.TYPING, SettingsPage.TOOLBAR_BUTTONS.parent)
        assertFalse(SettingsPage.TOOLBAR_BUTTONS in SettingsPage.home)
    }

    @Test
    fun `the page speaks Russian and Hebrew`() {
        RuntimeEnvironment.setQualifiers("+ru")
        withPage { activity ->
            assertEquals("На панели, 1 из 5", ViewCompat.getStateDescription(row(activity, Tool.STYLE)))
            assertEquals("Не на панели", ViewCompat.getStateDescription(row(activity, Tool.EDIT)))
            val clipboard = row(activity, Tool.CLIPBOARD)
            assertTrue("Переместить выше" in node(clipboard).actionList.mapNotNull { it.label?.toString() })
        }
        applyScreen(Device.PHONE, Look.RTL)
        withPage { activity ->
            assertEquals("בסרגל, 1 מתוך 5", ViewCompat.getStateDescription(row(activity, Tool.STYLE)))
            assertTrue("הזזה למטה" in node(row(activity, Tool.STYLE)).actionList.mapNotNull { it.label?.toString() })
        }
    }

    // ------------------------------------------------------------ helpers

    private fun withPage(page: SettingsPage = SettingsPage.TOOLBAR_BUTTONS, check: (Activity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
        idle()
    }

    /** The tools' rows as shown, from the top: each row stands for its tool's switch. */
    private fun rows(activity: Activity): Map<Tool, ViewGroup> {
        val byTitle = Tool.entries.associateBy { it.title(activity) }
        return descendants(activity.window.decorView)
            .filterIsInstance<ViewGroup>()
            .filter { it.isShown && it.hasOnClickListeners() }
            .mapNotNull { v -> byTitle[v.contentDescription?.toString()]?.let { it to v } }
            .toMap(LinkedHashMap())
    }

    private fun row(activity: Activity, tool: Tool): ViewGroup = rows(activity).getValue(tool)

    private fun arrow(row: ViewGroup, glyph: String): TextView =
        descendants(row).filterIsInstance<TextView>().single { it.text == glyph }

    private fun node(view: View): AccessibilityNodeInfoCompat = AccessibilityNodeInfoCompat.wrap(view.createAccessibilityNodeInfo())

    private fun screenReaderAction(view: View, label: String) {
        val action = node(view).actionList.single { it.label?.toString() == label }
        assertTrue(view.performAccessibilityAction(action.id, null))
    }

    private fun texts(activity: Activity) =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun textView(activity: Activity, text: String): TextView =
        descendants(activity.window.decorView).filterIsInstance<TextView>().single { it.isShown && it.text.toString() == text }

    /** The tools on the keyboard's open tool row, in their order, as read out. */
    private fun toolRow(): List<String> = KeyboardHarness(Look.LIGHT).use { keyboard ->
        keyboard.start(language = "en")
        keyboard.openToolRow()
        val toolbar = keyboard.toolbar as ViewGroup
        val descriptions = Tool.entries.map { it.description(app) }.toSet()
        (0 until toolbar.childCount).map { toolbar.getChildAt(it) }
            .filter { it !== keyboard.toolbar.undoButton } // the microphone in Undo's place is no pinned tool (#1281)
            .filter { it.visibility == View.VISIBLE }
            .mapNotNull { it.contentDescription?.toString() }
            .filter { it in descriptions }
    }

    /** Touches and holds [tool]'s tile in the keyboard's tools panel; the note under the tiles then. */
    private fun holdInToolsPanel(tool: Tool): String = KeyboardHarness(Look.LIGHT).use { keyboard ->
        keyboard.start(language = "en")
        keyboard.openTools()
        val tile = descendants(keyboard.keysContainer)
            .single { it is ViewGroup && it.contentDescription?.toString()?.startsWith(tool.description(app)) == true }
        tile.performLongClick()
        idle()
        descendants(keyboard.keysContainer).filterIsInstance<com.github.dm17ryk.smartaikeyboard.ui.BarNote>().single().text.toString()
    }
}
