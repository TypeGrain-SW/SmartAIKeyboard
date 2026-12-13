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
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The Size section's "Large keys for low vision" switch (#386, #387): on, it sets the large keys layout,
 * the height, responsive keys and the Letter size, and the sliders and switches show the new values; off,
 * it gives the sizes back as they were. The "Number row" switch beside it keeps one setting per layout.
 */
@RunWith(RobolectricTestRunner::class)
class LargeKeysSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `turned on, it sets the layout and the sizes and moves the sliders, and turned off it gives them back`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle(heightPct = 90, responsiveKeys = false, legendPct = 100, gapDp = 7))
        onKeysPage { views, activity ->
            lowVisionSwitch(views, activity).performClick()
            idle()

            val on = StylePrefs.load(app)
            assertTrue("large keys layout on", on.largeKeysLayout)
            assertEquals(KeyboardStyle.LARGE_KEYS_HEIGHT_PCT, on.heightPct)
            assertTrue("responsive keys on", on.responsiveKeys)
            assertEquals(KeyboardStyle.LARGE_KEYS_LEGEND_PCT, on.legendPct)
            assertEquals("other settings stay", 7, on.gapDp)
            assertEquals(KeyboardStyle.LARGE_KEYS_HEIGHT_PCT, sliderAfter(views, activity.getString(R.string.resize_height_slider)))
            assertEquals(KeyboardStyle.LARGE_KEYS_LEGEND_PCT, sliderAfter(views, "Letter size"))
            assertTrue("the switch shows responsive keys on", switchNamed(views, activity, R.string.responsive_keys_switch).isChecked)

            lowVisionSwitch(views, activity).performClick()
            idle()

            val off = StylePrefs.load(app)
            assertFalse("large keys layout off", off.largeKeysLayout)
            assertEquals(90, off.heightPct)
            assertFalse(off.responsiveKeys)
            assertEquals(100, off.legendPct)
            assertEquals(90, sliderAfter(views, activity.getString(R.string.resize_height_slider)))
            assertEquals(100, sliderAfter(views, "Letter size"))
            assertFalse(switchNamed(views, activity, R.string.responsive_keys_switch).isChecked)
        }
        idle()
    }

    @Test
    fun `turned off, a size the user changed meanwhile stays as they set it`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle(heightPct = 90, responsiveKeys = false, legendPct = 100))
        onKeysPage { views, activity ->
            lowVisionSwitch(views, activity).performClick()
            idle()
            StylePrefs.save(app, StylePrefs.load(app).copy(legendPct = 140))
        }
        idle()
        onKeysPage { views, activity ->
            lowVisionSwitch(views, activity).performClick()
            idle()
            val off = StylePrefs.load(app)
            assertEquals("the height goes back", 90, off.heightPct)
            assertEquals("the changed letter size stays", 140, off.legendPct)
        }
        idle()
    }

    @Test
    fun `the number row switch keeps one setting per layout`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle())
        onKeysPage { views, activity ->
            val numberRow = switchNamed(views, activity, R.string.number_row_switch)
            assertTrue("the usual layout shows its digit row", numberRow.isChecked)
            numberRow.performClick()
            idle()
            assertFalse(StylePrefs.load(app).numberRow)

            lowVisionSwitch(views, activity).performClick()
            idle()
            assertFalse("the large keys layout starts without its digit row", numberRow.isChecked)
            numberRow.performClick()
            idle()
            val large = StylePrefs.load(app)
            assertTrue(large.largeNumberRow)
            assertFalse("the usual layout keeps its own", large.numberRow)

            lowVisionSwitch(views, activity).performClick()
            idle()
            assertFalse("back on the usual layout, its own setting shows", numberRow.isChecked)
        }
        idle()
    }

    private fun onKeysPage(block: (List<android.view.View>, android.app.Activity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            block(descendants(activity.window.decorView).toList(), activity)
        }
    }

    private fun lowVisionSwitch(views: List<android.view.View>, activity: android.app.Activity): MaterialSwitch =
        switchNamed(views, activity, R.string.low_vision_switch)

    private fun switchNamed(views: List<android.view.View>, activity: android.app.Activity, name: Int): MaterialSwitch =
        views.filterIsInstance<MaterialSwitch>().single { it.text == activity.getString(name) }

    /** The value of the slider under the caption that starts with [label]. */
    private fun sliderAfter(views: List<android.view.View>, label: String): Int {
        val caption = views.filterIsInstance<TextView>().first { it.text.startsWith("$label:") }
        val row = caption.parent as android.view.ViewGroup
        return (row.getChildAt(row.indexOfChild(caption) + 1) as Slider).value.toInt()
    }
}
