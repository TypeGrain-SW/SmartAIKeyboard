package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** Typing has a switch for each key beside the space bar (#119): on at first, and each one saves only its key. */
@RunWith(RobolectricTestRunner::class)
class SpaceKeysSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `each switch starts on and turns off only its own key`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            fun switch(label: Int) = descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>()
                .single { it.text == activity.getString(label) }
            val comma = switch(R.string.comma_key_switch)
            val period = switch(R.string.period_key_switch)
            assertTrue("the comma key switch starts on", comma.isChecked)
            assertTrue("the period key switch starts on", period.isChecked)

            comma.performClick()
            idle()
            assertFalse("the comma key is off", StylePrefs.load(app).commaKey)
            assertTrue("the period key stays on", StylePrefs.load(app).periodKey)

            period.performClick()
            comma.performClick()
            idle()
            val saved = StylePrefs.load(app)
            assertEquals("comma back on, period off", true to false, saved.commaKey to saved.periodKey)
        }
        idle()
    }
}
