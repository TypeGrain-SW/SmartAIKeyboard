package com.github.dm17ryk.smartaikeyboard

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.sound.BuiltInPacks
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The GitHub and dev builds keep the 18+ sound pack (#529, #695): its recordings are in the assets, it is
 * listed with an 18+ mark, and it plays when the user picks it, for every skin. PlayAdultPackTest is the
 * Google Play build's side of this.
 */
@RunWith(RobolectricTestRunner::class)
class FullAdultPackTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `the adult pack is offered and is a built-in pack`() {
        assertTrue(Distribution.ADULT_SOUND_PACKS)
        assertEquals(listOf(SoundProfile.HUMOR), SoundProfile.offered.filter { it.adult })
        assertEquals(SoundProfile.HUMOR, BuiltInPacks.byId("humor"))
    }

    @Test
    fun `its recordings are in the assets`() {
        val dir = BuiltInPacks.assetDir(SoundProfile.HUMOR)
        // Robolectric lists the files below a folder (pack/file.wav), a phone its folders.
        assertTrue(app.assets.list(BuiltInPacks.ASSETS_DIR).orEmpty().any { it.substringBefore('/') == "humor" })
        assertTrue(app.assets.list(dir).orEmpty().any { it.endsWith("manifest.json") })
    }

    @Test
    fun `picked on purpose it plays for every skin, and Follow the skin never plays it`() {
        assertEquals("humor", SoundChoice.parse("humor"))
        assertEquals(SoundProfile.HUMOR, SoundChoice.resolve("humor", "piggy"))
        assertEquals(SoundProfile.HUMOR, SoundChoice.resolve("humor", null))
        assertEquals(SoundProfile.PIGGY, SoundChoice.resolve(SoundChoice.FOLLOW_SKIN, "piggy"))
    }

    @Test
    fun `the sound list shows Rude jokes marked 18+`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.VIBRATION.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val texts = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            val adult = app.getString(R.string.sound_adult_title, app.getString(R.string.sound_humor))
            assertTrue("$adult is not listed: $texts", adult in texts)
        }
    }
}
