package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Keys & look has "Responsive keys" right under the height slider (#25): on at first, as the keys
 * always grew with the height, and switching it saves only that choice, the height staying as it was.
 */
@RunWith(RobolectricTestRunner::class)
class ResponsiveKeysSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the switch starts on, sits under the height slider and saves only itself`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle(heightPct = 120))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val views = descendants(activity.window.decorView).toList()
            val responsive = views.filterIsInstance<MaterialSwitch>()
                .single { it.text == activity.getString(R.string.responsive_keys_switch) }
            assertTrue("responsive keys start on", responsive.isChecked)

            // Right under the height slider, in the same section.
            val slider = views.first { it is android.widget.TextView && it.text.startsWith(activity.getString(R.string.resize_height_slider)) }
            val column = responsive.parent as android.view.ViewGroup
            val sliderRow = generateSequence(slider) { it.parent as? android.view.View }.first { it.parent === column }
            assertEquals(column.indexOfChild(sliderRow) + 1, column.indexOfChild(responsive))

            responsive.performClick()
            idle()
            val off = StylePrefs.load(app)
            assertFalse("responsive keys are off", off.responsiveKeys)
            assertEquals("the height stays", 120, off.heightPct)

            responsive.performClick()
            idle()
            assertTrue("responsive keys are on again", StylePrefs.load(app).responsiveKeys)
        }
        idle()
    }
}
