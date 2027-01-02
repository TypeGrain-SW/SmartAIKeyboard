package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.WordFitText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * The settings on a small phone, 480x800 at 240 dpi, at text size 100 % and 200 % in English, Russian and Hebrew
 * (#1267): the titles of the pages are whole, and no name in the list "Toolbar buttons" is broken in two.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h533dp-port-hdpi")
class SmallScreenPagesTest {
    private val locale = Locale.getDefault()

    @After
    fun tearDown() {
        RuntimeEnvironment.setFontScale(1f)
        Locale.setDefault(locale)
    }

    private fun onPage(page: SettingsPage, language: String, fontScale: Float, check: (SettingsActivity) -> Unit) {
        RuntimeEnvironment.setQualifiers("+" + language)
        Locale.setDefault(Locale.forLanguageTag(language.replace("-r", "-").replace("iw", "he")))
        RuntimeEnvironment.setFontScale(fontScale)
        val app = ApplicationProvider.getApplicationContext<Context>()
        FirstRunHelp.wizard(app).finish()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().visible().get()
            idle()
            check(activity)
        }
    }

    private fun titleOf(activity: SettingsActivity, page: SettingsPage) =
        labels(activity).single { it.text.toString() == activity.getString(page.titleRes) }

    /** The titles of [pages] that cannot be read in full in the heading of the open page. */
    private fun cutTitles(activity: SettingsActivity, title: TextView, pages: List<SettingsPage>) = pages.mapNotNull { page ->
        title.text = activity.getString(page.titleRes)
        idle()
        problem(title)
    }

    private fun everywhere(page: SettingsPage, check: (SettingsActivity, String) -> Unit) {
        for (language in listOf("en-rUS", "ru-rRU", "iw-rIL")) for (scale in listOf(1f, 2f)) {
            onPage(page, language, scale) { check(it, "$language at $scale") }
        }
    }

    private fun labels(activity: SettingsActivity) =
        descendants(activity.window.decorView).filterIsInstance<WordFitText>().filter { it.isShown }.toList()

    private fun problem(view: TextView): String? {
        val layout = view.layout ?: return "${view.text}: not laid out"
        val text = view.text
        val lines = 0 until layout.lineCount
        return when {
            lines.any { layout.getEllipsisCount(it) > 0 } -> "$text: ellipsis"
            layout.lineCount > view.maxLines -> "$text: a line is lost"
            layout.getLineBottom(layout.lineCount - 1) > view.height -> "$text: taller than its room"
            lines.drop(1).any { text[layout.getLineStart(it) - 1].let { c -> !c.isWhitespace() && c != '-' } } -> "$text: a word broken in two"
            else -> null
        }
    }

    @Test
    fun `every page's title is whole`() = everywhere(SettingsPage.AUTOCORRECT) { activity, at ->
        val title = titleOf(activity, SettingsPage.AUTOCORRECT)
        assertEquals(at, emptyList<String>(), cutTitles(activity, title, SettingsPage.entries))
    }

    /** Models and the two pages of a sound have two buttons in the header, which leave the title less room. */
    @Test
    fun `the title beside two header buttons is whole`() = everywhere(SettingsPage.AUTOCORRECT) { activity, at ->
        val title = titleOf(activity, SettingsPage.AUTOCORRECT)
        val before = title.width
        val header = title.parent as ViewGroup
        val actions = header.getChildAt(header.childCount - 1) as LinearLayout
        // Undo and Redo as the pages of a sound make them: they are wider than the buttons of Models.
        val size = activity.dp(48)
        val tools = PartTools(activity)
        for ((image, name) in listOf(R.drawable.ic_tb_undo to R.string.part_undo, R.drawable.ic_tb_redo to R.string.part_redo)) {
            actions.addView(tools.icon(image, name) {}, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, size))
        }
        idle()
        assertEquals("$at: the room two buttons take", before - 2 * size, title.width)
        val pages = listOf(SettingsPage.MODELS, SettingsPage.SOUND_CUT, SettingsPage.SOUND_PART)
        assertEquals(at, emptyList<String>(), cutTitles(activity, title, pages))
    }

    @Test
    fun `a title that fits one line stays one line at its full size`() = onPage(SettingsPage.ABOUT, "en-rUS", 1f) { activity ->
        val title = titleOf(activity, SettingsPage.ABOUT)
        assertEquals(1, title.lineCount)
        assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f, activity.resources.displayMetrics), title.textSize, 0.01f)
    }

    @Test
    fun `no name in the list of toolbar buttons is broken in two`() = everywhere(SettingsPage.TOOLBAR_BUTTONS) { activity, at ->
        val rows = descendants(activity.window.decorView).filterIsInstance<LabelAndControls>().toList()
        assertEquals(at, Tool.entries.size, rows.size)
        assertEquals(at, emptyList<String>(), rows.mapNotNull { problem(it.getChildAt(0) as TextView) })
        for (row in rows) {
            val label = row.getChildAt(0)
            val controls = row.getChildAt(1)
            val name = "$at, ${(label as TextView).text}"
            assertTrue("$name: the switch is off the row", listOf(label, controls).all { inside(it, row) })
            assertTrue("$name: under the switch", label.bottom <= controls.top || label.right <= controls.left || controls.right <= label.left)
        }
        // One list, one look: all names have the controls beside them, or all have them below.
        rows.groupBy { it.parent.parent }.values.forEach { list -> assertEquals(at, 1, list.map { it.getChildAt(1).top >= it.getChildAt(0).bottom }.distinct().size) }
    }

    private fun inside(view: View, row: ViewGroup) = view.left >= 0 && view.top >= 0 && view.right <= row.width && view.bottom <= row.height
}
