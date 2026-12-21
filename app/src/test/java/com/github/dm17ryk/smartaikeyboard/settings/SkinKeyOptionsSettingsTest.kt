package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Keys & look while a skin is worn (#623): the accent Shift and Delete and glowing letters switches keep the
 * saved choice but are greyed out with a note, since the skin draws its own keys. Realistic mechanical keycaps
 * stay on offer: they put the skin's own caps on a 3D body.
 */
@RunWith(RobolectricTestRunner::class)
class SkinKeyOptionsSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val mechanical = "Realistic mechanical keycaps"
    private val labels = listOf("Shift and Delete in the accent color", "Glowing spectrum letters")
    private val options = KeyboardStyle().copy(mechanical = true, glowLegends = true, accentKeys = true)

    @Test
    fun `a worn skin greys out the accent options with a note, keeping them`() {
        openKeys(options.withSkin(Skins.byId("space_mission")!!)) { activity ->
            labels.forEach { label ->
                val s = switch(activity, label)
                assertFalse("$label: no effect under a skin", s.isEnabled)
                assertTrue("$label: the saved choice shows", s.isChecked)
            }
            assertEquals("a note under the accents", 1, notesShown(activity))
            val m = switch(activity, mechanical)
            assertTrue("mechanical keycaps still apply under a skin", m.isEnabled && m.isChecked)
            m.performClick()
            idle()
            assertFalse("the mechanical switch saves under a skin", StylePrefs.load(app).mechanical)
            m.performClick()
            idle()
        }
        val saved = StylePrefs.load(app)
        assertTrue("the options stay saved", saved.mechanical && saved.glowLegends && saved.accentKeys)
    }

    @Test
    fun `with no skin the key options apply`() {
        openKeys(options) { activity ->
            (labels + mechanical).forEach { assertTrue(it, switch(activity, it).isEnabled) }
            assertEquals(0, notesShown(activity))
            switch(activity, labels[0]).performClick()
            idle()
            assertFalse("the switch saves", StylePrefs.load(app).accentKeys)
        }
    }

    @Test
    fun `putting a skin on greys them out at once`() {
        openKeys(options) { activity ->
            click(activity, activity.getString(Skins.byId("space_mission")!!.name))
            labels.forEach { assertFalse(it, switch(activity, it).isEnabled) }
            assertTrue(mechanical, switch(activity, mechanical).isEnabled)
            assertEquals(1, notesShown(activity))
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

    private fun notesShown(activity: SettingsActivity): Int {
        val note = activity.getString(R.string.skin_own_keys_note)
        return descendants(activity.window.decorView).count { it is TextView && it.text.toString() == note && it.visibility == View.VISIBLE }
    }

    /** Taps the card (or button) described or labelled [label]. */
    private fun click(activity: SettingsActivity, label: String) {
        val target = descendants(activity.window.decorView).first { v: View ->
            v.isClickable && (v.contentDescription == label || (v is TextView && v.text.toString() == label))
        }
        target.performClick()
        idle()
    }

    private fun switch(activity: SettingsActivity, label: String) =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().single { it.text == label }
}
