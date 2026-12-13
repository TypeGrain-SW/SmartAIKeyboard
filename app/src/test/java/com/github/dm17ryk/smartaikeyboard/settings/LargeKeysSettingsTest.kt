package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The Size section's "Large keys" button (#386): one tap sets the height, responsive keys, the Letter
 * size and the large keys layout (#387), and the sliders and switches show the new values. It is only
 * those settings, no mode of its own: every other
 * setting stays, and the sliders still move the size on from there.
 */
@RunWith(RobolectricTestRunner::class)
class LargeKeysSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the preset sets the height, responsive keys and the letter size, and moves the sliders`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle(heightPct = 90, responsiveKeys = false, legendPct = 100, gapDp = 7))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val views = descendants(activity.window.decorView).toList()
            views.filterIsInstance<MaterialButton>().single { it.text == activity.getString(R.string.large_keys_button) }.performClick()
            idle()

            val saved = StylePrefs.load(app)
            assertEquals(KeyboardStyle.LARGE_KEYS_HEIGHT_PCT, saved.heightPct)
            assertTrue("responsive keys on", saved.responsiveKeys)
            assertEquals(KeyboardStyle.LARGE_KEYS_LEGEND_PCT, saved.legendPct)
            assertEquals("other settings stay", 7, saved.gapDp)

            // The sliders and the switch show what the button set.
            assertEquals(KeyboardStyle.LARGE_KEYS_HEIGHT_PCT, sliderAfter(views, activity.getString(R.string.resize_height_slider)))
            assertEquals(KeyboardStyle.LARGE_KEYS_LEGEND_PCT, sliderAfter(views, "Letter size"))
            val responsive = views.filterIsInstance<MaterialSwitch>().single { it.text == activity.getString(R.string.responsive_keys_switch) }
            assertTrue("the switch shows responsive keys on", responsive.isChecked)
            // ... and the large keys layout (#387), with its own switch.
            assertTrue("large keys layout on", saved.largeKeysLayout)
            assertTrue("its switch shows it", largeLayoutSwitch(views, activity).isChecked)
        }
        idle()
    }

    @Test
    fun `the large keys layout switch turns the layout on and off by itself`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle(heightPct = 100, legendPct = 100))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val views = descendants(activity.window.decorView).toList()
            val switch = largeLayoutSwitch(views, activity)
            assertEquals(false, switch.isChecked)
            switch.performClick()
            idle()
            val on = StylePrefs.load(app)
            assertTrue(on.largeKeysLayout)
            assertEquals("the height stays", 100, on.heightPct)
            switch.performClick()
            idle()
            assertEquals(false, StylePrefs.load(app).largeKeysLayout)
        }
        idle()
    }

    private fun largeLayoutSwitch(views: List<android.view.View>, activity: android.app.Activity): MaterialSwitch =
        views.filterIsInstance<MaterialSwitch>().single { it.text == activity.getString(R.string.large_keys_layout_switch) }

    /** The value of the slider under the caption that starts with [label]. */
    private fun sliderAfter(views: List<android.view.View>, label: String): Int {
        val caption = views.filterIsInstance<TextView>().first { it.text.startsWith("$label:") }
        val row = caption.parent as android.view.ViewGroup
        return (row.getChildAt(row.indexOfChild(caption) + 1) as Slider).value.toInt()
    }
}
