package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish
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
 * Keys & look with a round shape (Typewriter, Antique): the shape sliders and the realism switch are
 * there as for every shape (#434), and Rim color and Rim finish show only for these shapes (#435).
 */
@RunWith(RobolectricTestRunner::class)
class RoundKeysSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the rim pickers show only while a round shape is chosen`() {
        openKeys(KeyboardStyle(shape = KeyShape.CYLINDRICAL)) { activity ->
            assertFalse("no rim color for a square shape", shown(activity, R.string.rim_color_heading))
            assertFalse(shown(activity, R.string.rim_finish_heading))
            // Picking a round shape brings them.
            click(activity, KeyShape.ANTIQUE.title)
            assertTrue(shown(activity, R.string.rim_color_heading))
            assertTrue(shown(activity, R.string.rim_finish_heading))
            click(activity, KeyShape.SA.title)
            assertFalse("gone again for another shape", shown(activity, R.string.rim_color_heading))
        }
        for (shape in listOf(KeyShape.TYPEWRITER, KeyShape.ANTIQUE)) openKeys(KeyboardStyle(shape = shape)) { activity ->
            assertTrue("$shape", shown(activity, R.string.rim_color_heading))
            assertTrue("$shape", shown(activity, R.string.rim_finish_heading))
        }
    }

    @Test
    fun `picking a rim color and finish saves them`() {
        openKeys(KeyboardStyle(shape = KeyShape.TYPEWRITER)) { activity ->
            click(activity, activity.getString(R.string.rim_gold))
            assertEquals(RimColor.GOLD, StylePrefs.load(app).rimColor)
            click(activity, activity.getString(R.string.rim_worn))
            val saved = StylePrefs.load(app)
            assertEquals(RimColor.GOLD, saved.rimColor)
            assertEquals(RimFinish.WORN, saved.rimFinish)
            assertEquals("the shape stays", KeyShape.TYPEWRITER, saved.shape)
        }
    }

    @Test
    fun `round keys show the shape sliders and the realism switch, and corner symbols once they have corners`() {
        openKeys(KeyboardStyle(shape = KeyShape.ANTIQUE)) { activity ->
            val views = descendants(activity.window.decorView).toList()
            for (label in listOf("Corner rounding", "3D height")) {
                assertTrue(label, views.any { it is TextView && it.text.startsWith("$label:") && it.isShown })
            }
            assertTrue(views.any { it is TextView && it.text == "Reset to the shape's own" && it.isShown })
            assertTrue("mechanical keycaps apply", switch(activity, "Realistic mechanical keycaps").isEnabled)
            assertFalse("a fully round cap has no corner", switch(activity, "Symbols in the corner of keys").isEnabled)
            assertTrue(shown(activity, R.string.round_keys_hints_note))
        }
        openKeys(KeyboardStyle(shape = KeyShape.ANTIQUE, cornerPct = 30)) { activity ->
            assertTrue("a rounded square has corners", switch(activity, "Symbols in the corner of keys").isEnabled)
            assertFalse(shown(activity, R.string.round_keys_hints_note))
        }
    }

    private fun openKeys(style: KeyboardStyle, check: (SettingsActivity) -> Unit) {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, style)
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
        idle()
    }

    private fun shown(activity: SettingsActivity, text: Int): Boolean {
        val s = activity.getString(text)
        return descendants(activity.window.decorView).any { it is TextView && it.text.toString() == s && it.isShown }
    }

    /** Taps the card (or button) described or labelled [label]. */
    private fun click(activity: SettingsActivity, label: String) {
        val target = descendants(activity.window.decorView).first { v: View ->
            v.isShown && v.isClickable && (v.contentDescription == label || (v is TextView && v.text.toString() == label))
        }
        target.performClick()
        idle()
    }

    private fun switch(activity: SettingsActivity, label: String) =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().single { it.text == label }
}
