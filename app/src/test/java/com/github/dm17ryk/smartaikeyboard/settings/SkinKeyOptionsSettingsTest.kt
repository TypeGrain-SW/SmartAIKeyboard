package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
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
 * Keys & look while a skin is worn (#623): the accent Shift and Delete and glowing letters switches are on offer
 * and save as with no skin, and the keyboard draws them in the skin's own colours (SkinOwnKeysTest). Realistic
 * mechanical keycaps stay on offer too: they scale the skin's own caps onto a 3D body.
 */
@RunWith(RobolectricTestRunner::class)
class SkinKeyOptionsSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val mechanical = "Realistic mechanical keycaps"
    private val labels = listOf("Shift and Delete in the accent color", "Glowing spectrum letters")
    private val options = KeyboardStyle().copy(mechanical = true, glowLegends = true, accentKeys = true)

    @Test
    fun `under a worn skin the key options are on offer and save`() {
        openKeys(options.withSkin(Skins.byId("space_mission")!!)) { activity ->
            (labels + mechanical).forEach { label ->
                val s = switch(activity, label)
                assertTrue("$label: on offer under a skin", s.isEnabled)
                assertTrue("$label: the saved choice shows", s.isChecked)
            }
            assertEquals("no note under the accents", 0, accentNotes(activity))
            switch(activity, labels[0]).performClick()
            idle()
            switch(activity, labels[1]).performClick()
            idle()
            val off = StylePrefs.load(app)
            assertFalse("the accent switch saves under a skin", off.accentKeys)
            assertFalse("the glow switch saves under a skin", off.glowLegends)
            assertTrue("the skin stays on", off.skinWorn)
            switch(activity, labels[0]).performClick()
            idle()
            switch(activity, labels[1]).performClick()
            idle()
        }
        val saved = StylePrefs.load(app)
        assertTrue("the options are on again under the skin", saved.mechanical && saved.glowLegends && saved.accentKeys)
        assertTrue("and they reach the keyboard as saved", saved.keysDrawn().glowLegends && saved.keysDrawn().accentKeys)
    }

    @Test
    fun `with no skin the key options apply`() {
        openKeys(options) { activity ->
            (labels + mechanical).forEach { assertTrue(it, switch(activity, it).isEnabled) }
            switch(activity, labels[0]).performClick()
            idle()
            assertFalse("the switch saves", StylePrefs.load(app).accentKeys)
        }
    }

    @Test
    fun `putting a skin on keeps the key options on offer`() {
        openKeys(options) { activity ->
            click(activity, activity.getString(Skins.byId("space_mission")!!.name))
            assertTrue("the skin is on", StylePrefs.load(app).skinWorn)
            (labels + mechanical).forEach {
                assertTrue(it, switch(activity, it).isEnabled)
                assertTrue(it, switch(activity, it).isChecked)
            }
            assertEquals(0, accentNotes(activity))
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

    /** Notes that would tell the user the accent switches do nothing under a skin (#623 dropped them). */
    private fun accentNotes(activity: SettingsActivity): Int =
        descendants(activity.window.decorView).count {
            it is TextView && it.visibility == View.VISIBLE && it.text.toString().contains("skin", ignoreCase = true) &&
                (it.text.contains("No effect") || it.text.contains("own keys"))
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
