package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Intent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The line with a link under it (#1304): a real button, high enough, and whole with large letters, also right to left. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinkLineTest {

    private fun onPage(look: Look, check: (SettingsActivity) -> Unit) {
        applyScreen(Device.PHONE, look)
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.ABOUT.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
    }

    /** [line] laid out [widthDp] wide on the page of [activity]. */
    private fun show(activity: SettingsActivity, line: LinkLine, widthDp: Int) {
        activity.setContentView(activity.column { addView(line, LinearLayout.LayoutParams(activity.dp(widthDp), WRAP_CONTENT)) })
        idle()
    }

    @Test
    fun `it is hidden until it says something, and the links go with their message`() = onPage(Look.LIGHT) { activity ->
        val line = LinkLine(activity)
        show(activity, line, 300)
        assertFalse(line.isShown)
        var opened = 0
        line.show("Off", listOf(PageLink("Open Debug") { opened++ }))
        idle()
        assertTrue(line.isShown)
        val link = descendants(line).filterIsInstance<Button>().single()
        assertEquals("android.widget.Button", link.createAccessibilityNodeInfo().className)
        assertTrue(link.createAccessibilityNodeInfo().isClickable)
        link.performClick()
        assertEquals(1, opened)
        line.show("Sent 1 log")
        assertEquals(0, descendants(line).filterIsInstance<Button>().count())
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, descendants(line).filterIsInstance<TextView>().single().accessibilityLiveRegion)
    }

    @Test
    fun `its link is high enough, wraps with the largest font and begins where the message does`() {
        for (look in listOf(Look.LIGHT, Look.LARGEST_FONT, Look.RTL_LARGEST_FONT)) onPage(look) { activity ->
            val line = LinkLine(activity)
            show(activity, line, 220)
            val label = activity.getString(R.string.open_page, activity.getString(R.string.page_dictionary))
            line.show(activity.getString(R.string.logs_send_off), listOf(PageLink(label) {}))
            idle()
            val link = descendants(line).filterIsInstance<Button>().single()
            assertTrue("$look: ${link.height}", link.height >= activity.dp(48))
            assertTrue("$look: as wide as the line at most", link.left >= 0 && link.right <= line.width)
            val text = link.layout
            assertEquals("$look: the whole label", label.length, text.getLineEnd(text.lineCount - 1))
            assertTrue("$look: nothing cut off", text.height <= link.height - link.compoundPaddingTop - link.compoundPaddingBottom)
            assertTrue("$look", (0 until text.lineCount).none { text.getEllipsisCount(it) > 0 })
            if (look.fontScale >= 2f) assertTrue("$look: more than one line", text.lineCount > 1)
            if (look.rtl) assertEquals("$look", line.width, link.right) else assertEquals("$look", 0, link.left)
        }
    }

    @Test
    fun `the default model's card leads to its running download`() = onPage(Look.LIGHT) { activity ->
        val state = ModelStore.State.Downloading(1, LlmModel.GEMMA4_E4B.sizeBytes)
        fun card(downloads: PageLink?) = installedCard(
            activity, ModelRegistry(activity), ModelEntry.DEFAULT, inUse = true, onChange = {}, downloadDefault = {}, defaultState = state, downloads = downloads,
        )
        assertEquals("on Downloads itself no link", 0, descendants(card(null)).filterIsInstance<Button>().count())
        descendants(card(activity.linkTo(SettingsPage.DOWNLOADS))).filterIsInstance<Button>().single().performClick()
        idle()
        assertTrue(descendants(activity.window.decorView).any { it is TextView && it.isShown && it.text.toString() == activity.getString(R.string.page_downloads) })
    }
}
