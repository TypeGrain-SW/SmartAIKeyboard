package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.ClipPastes
import com.github.dm17ryk.smartaikeyboard.ime.ClipTime
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.button.MaterialButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClipChipSettingsTest {
    @Test
    fun `the chip has its own switch and keeps both choices with history off`() {
        val app: Context = ApplicationProvider.getApplicationContext()
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            // Only the settings page. The keyboard preview below it has number keys, too.
            val page = descendants(activity.window.decorView).filterIsInstance<android.widget.ScrollView>().first()
            fun row(id: Int) = descendants(page).filterIsInstance<TextView>().single { it.text == activity.getString(id) }
            assertTrue(TypingPrefs(app).clipChip)
            assertTrue((row(R.string.clip_pastes_one) as MaterialButton).isChecked)
            assertTrue((row(R.string.clip_time_min_1) as MaterialButton).isChecked)
            row(R.string.typing_clipboard_history).performClick()
            assertTrue(row(R.string.clip_chip_no_history).isShown)
            row(R.string.clip_pastes_three).performClick()
            row(R.string.clip_time_min_5).performClick()
            row(R.string.clip_chip_switch).performClick()
            assertFalse(row(R.string.clip_time_min_5).isShown)
            assertFalse(TypingPrefs(app).clipChip)
            row(R.string.clip_chip_switch).performClick()
            val prefs = TypingPrefs(app)
            assertFalse(prefs.clipboardHistory)
            assertTrue(prefs.clipChip)
            assertEquals(ClipPastes.THREE, prefs.clipPastes)
            assertEquals(ClipTime.MIN_5, prefs.clipTime)
        }
    }
}
