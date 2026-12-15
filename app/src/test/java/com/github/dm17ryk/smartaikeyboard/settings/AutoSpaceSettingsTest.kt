package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.AutoSpace
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Settings > Typing has an Automatic space section (#40), after the keys beside the space bar: a switch
 * for the space after a comma (with ; ! ?), after a period and after a picked suggestion. They start as
 * the keyboard always typed (comma on, period off, pick on), and each saves only its own space.
 */
@RunWith(RobolectricTestRunner::class)
class AutoSpaceSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the switches start as the keyboard always typed and each saves only its own space`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val switches = descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().toList()
            fun switch(label: Int) = switches.single { it.text == activity.getString(label) }
            val comma = switch(R.string.auto_space_comma)
            val period = switch(R.string.auto_space_period)
            val pick = switch(R.string.auto_space_pick)
            assertEquals("as before: comma on, period off, pick on", listOf(true, false, true), listOf(comma, period, pick).map { it.isChecked })
            assertEquals(AutoSpace(), TypingPrefs(app).autoSpace)

            val periodKey = switch(R.string.period_key_switch)
            assertTrue("after the keys beside the space bar", switches.indexOf(periodKey) < switches.indexOf(comma))
            assertEquals("in this order", listOf(1, 2), listOf(switches.indexOf(period) - switches.indexOf(comma), switches.indexOf(pick) - switches.indexOf(comma)))
            val section = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .any { it.text.toString().equals(activity.getString(R.string.auto_space_section), ignoreCase = true) }
            assertTrue("under its own heading", section)

            period.performClick()
            idle()
            assertEquals(AutoSpace(afterPeriod = true), TypingPrefs(app).autoSpace)
            comma.performClick()
            pick.performClick()
            idle()
            assertEquals(AutoSpace(afterComma = false, afterPeriod = true, afterPick = false), TypingPrefs(app).autoSpace)
            comma.performClick()
            period.performClick()
            pick.performClick()
            idle()
            assertEquals("all back as before", AutoSpace(), TypingPrefs(app).autoSpace)
        }
        idle()
    }
}
