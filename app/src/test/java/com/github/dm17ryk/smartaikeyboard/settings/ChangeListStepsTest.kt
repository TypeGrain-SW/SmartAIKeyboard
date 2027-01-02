package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.ChangeLog
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.DateFormat
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

/**
 * What's new and the test guide put their changes up in steps (#1270): all of them at once froze a slow
 * phone. What was shown stays when the guide builds its list anew.
 */
@RunWith(RobolectricTestRunner::class)
class ChangeListStepsTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val ctx: Context = ContextThemeWrapper(app, com.google.android.material.R.style.Theme_Material3_DayNight)

    @Before
    fun noWizard() {
        FirstRunHelp.step(app).markShown()
    }

    @Test
    fun `a long list comes in steps until nothing is left`() {
        val list = list(60, ChangesShown())
        assertEquals(names(25), rows(list))
        assertEquals(showMore(35), more(list)?.text.toString())

        more(list)!!.performClick()
        assertEquals(names(50), rows(list))
        assertEquals(showMore(10), more(list)?.text.toString())

        more(list)!!.performClick()
        assertEquals(names(60), rows(list))
        assertNull(more(list))
    }

    @Test
    fun `a list built anew shows as many as before`() {
        val shown = ChangesShown()
        more(list(60, shown))!!.performClick()
        val again = list(60, shown)
        assertEquals(names(50), rows(again))
        assertEquals(showMore(10), more(again)?.text.toString())
    }

    /** The rows of What's new only show text. The last step leaves no button under them that could take the focus instead. */
    @Test
    fun `with a keyboard the focus goes on to the first new change of What's new`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        open(SettingsPage.WHATS_NEW) { controller ->
            val activity = controller.get()
            val notes = ChangeLog.load(app)
            val steps = (CHANGES_AT_ONCE until notes.size step CHANGES_AT_ONCE).toList()
            for (shown in steps) {
                val button = more(activity.window.decorView)!!
                if (shown != steps.first() && shown != steps.last()) {
                    button.performClick()
                    continue
                }
                assertTrue(button.requestFocus())
                button.performClick()
                idle()
                val focus = texts(focused(activity)!!)
                val next = notes[shown]
                assertTrue("after $shown: $focus", next.note.title in focus || focus == listOf(dayName(next.mergedAt)))
            }
            assertNull(more(activity.window.decorView))
        }
    }

    @Test
    fun `with a keyboard the focus goes on to the first new card of the guide`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        open(SettingsPage.TEST_GUIDE) { controller ->
            val activity = controller.get()
            val button = more(activity.window.decorView)!!
            assertTrue(button.requestFocus())
            button.performClick()
            idle()
            assertSame(dones(activity)[CHANGES_AT_ONCE], focused(activity))
        }
    }

    @Test
    fun `after a touch no change takes the focus`() {
        val list = ctx.changeList(60, ChangesShown()) { i -> addView(TextView(context).apply { text = "row $i"; isFocusableInTouchMode = true }) }
        more(list)!!.performClick()
        assertNull(list.findFocus())
    }

    @Test
    fun `a short list has no button`() {
        for (size in listOf(0, 1, CHANGES_AT_ONCE)) {
            val list = list(size, ChangesShown())
            assertEquals(names(size), rows(list))
            assertNull("$size changes", more(list))
        }
    }

    @Test
    fun `the test guide opens with the first changes, and keeps what was shown`() = open(SettingsPage.TEST_GUIDE) { controller ->
        val activity = controller.get()
        val (tried, untried) = ChangeLog.guide(app).partition { it.tried }
        assertTrue("the build holds ${untried.size} changes to test", untried.size > 2 * CHANGES_AT_ONCE)
        assertEquals(CHANGES_AT_ONCE + minOf(CHANGES_AT_ONCE, tried.size), dones(activity).size)

        // Done moves the change to the tried ones; the counts follow, the number of cards does not grow.
        dones(activity).first().performClick()
        idle()
        assertEquals(CHANGES_AT_ONCE + minOf(CHANGES_AT_ONCE, tried.size + 1), dones(activity).size)
        assertTrue(app.getString(R.string.about_guide_to_test, untried.size - 1).uppercase() in texts(activity))
        assertTrue(app.getString(R.string.about_guide_tried_section, tried.size + 1).uppercase() in texts(activity))

        // More of them, and back from another app: still there.
        more(activity.window.decorView)!!.performClick()
        idle()
        val shown = 2 * CHANGES_AT_ONCE + minOf(CHANGES_AT_ONCE, tried.size + 1)
        assertEquals(shown, dones(activity).size)
        controller.pause().stop().restart().resume()
        idle()
        assertEquals(shown, dones(activity).size)
    }

    @Test
    fun `What's new opens with the newest changes, each day named once`() = open(SettingsPage.WHATS_NEW) { controller ->
        val activity = controller.get()
        val notes = ChangeLog.load(app)
        assertTrue("the build holds ${notes.size} changes", notes.size > 2 * CHANGES_AT_ONCE)
        val titles = notes.map { it.note.title }.toSet()
        val days = notes.map { dayName(it.mergedAt) }
        fun check(count: Int) {
            val texts = texts(activity)
            assertEquals(notes.take(count).map { it.note.title }, texts.filter { it in titles })
            assertEquals(days.take(count).distinct(), texts.filter { it in days })
        }
        check(CHANGES_AT_ONCE)
        more(activity.window.decorView)!!.performClick()
        idle()
        check(2 * CHANGES_AT_ONCE)
    }

    private fun list(size: Int, shown: ChangesShown): View = ctx.changeList(size, shown) { i -> addView(TextView(context).apply { text = "row $i" }) }

    private fun names(count: Int) = List(count) { "row $it" }

    private fun rows(list: View) = texts(list).filter { it.startsWith("row ") }

    private fun showMore(left: Int) = app.getString(R.string.catalog_show_more, left)

    /** The first Show more button in [view]. */
    private fun more(view: View): Button? {
        val anyNumber = Regex(Regex.escape(showMore(LEFT)).replace("$LEFT", "\\E\\d+\\Q"))
        return descendants(view).filterIsInstance<Button>().firstOrNull { anyNumber.matches(it.text) }
    }

    private fun texts(view: View) = descendants(view).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    /** Not [SettingsActivity.getCurrentFocus]: Robolectric's only knows what a test has set. */
    private fun focused(activity: SettingsActivity): View? = activity.window.decorView.findFocus()

    private fun texts(activity: SettingsActivity) = texts(activity.window.decorView)

    private fun dones(activity: SettingsActivity) =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().filter { it.text.toString() == app.getString(R.string.common_done) }.toList()

    /** As the page writes it: a section's heading. */
    private fun dayName(millis: Long) = DateFormat.getDateInstance(DateFormat.FULL).format(Date(millis)).uppercase()

    private fun open(page: SettingsPage, check: (ActivityController<SettingsActivity>) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            controller.setup()
            idle()
            check(controller)
        }
        idle()
    }

    private companion object {
        /** A number that stands in no translation of the button's text. */
        const val LEFT = 987654
    }
}