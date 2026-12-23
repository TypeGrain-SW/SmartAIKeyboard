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
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import com.github.dm17ryk.smartaikeyboard.sound.BuiltInPacks
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The Google Play build has no 18+ sound pack (#695): "Rude jokes" does not fit the target age of 13+. Not
 * hidden but left out: its recordings are not in the build's assets and its entry is not in the sound list.
 * Whoever's settings name it (a restored backup, a move from the GitHub build) hears Follow the skin. Runs
 * in testPlayUnitTest, against the play build type's own code and assets.
 */
@RunWith(RobolectricTestRunner::class)
class PlayAdultPackTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `no adult pack is offered, and none is a built-in pack`() {
        assertFalse(Distribution.ADULT_SOUND_PACKS)
        assertEquals(emptyList<SoundProfile>(), SoundProfile.offered.filter { it.adult })
        assertFalse(SoundProfile.HUMOR in SoundProfile.offered)
        assertNull(BuiltInPacks.byId("humor"))
    }

    @Test
    fun `the build holds no recording of an adult pack`() {
        // Robolectric lists the files below a folder (pack/file.wav), a phone its folders: the pack is the first part.
        val packs = app.assets.list(BuiltInPacks.ASSETS_DIR).orEmpty().map { it.substringBefore('/') }.toSet()
        assertTrue("the other recorded packs are there: $packs", "piggy" in packs && "say_letters" in packs)
        for (p in SoundProfile.entries.filter { it.adult }) {
            assertFalse("${BuiltInPacks.id(p)} is in the assets", BuiltInPacks.id(p) in packs)
            assertTrue(app.assets.list(BuiltInPacks.assetDir(p)).orEmpty().isEmpty())
        }
    }

    @Test
    fun `a style that names the pack follows the skin, and keeps its choice for the GitHub build`() {
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundChoice.parse("humor"))
        assertEquals(SoundProfile.PIGGY, SoundChoice.resolve("humor", "piggy"))
        assertEquals(SoundProfile.NONE, SoundChoice.resolve("humor", null))
        assertEquals(SoundChoice.forSkin("hazard_lab"), SoundChoice.resolve("humor", "hazard_lab"))

        val file = app.getSharedPreferences(SoundPrefs.FILE, Context.MODE_PRIVATE)
        file.edit().putString(SoundPrefs.KEY_PACK, "humor").commit()
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
        // Reading changes nothing: back in a GitHub build the same file plays the pack again.
        assertEquals("humor", file.getString(SoundPrefs.KEY_PACK, null))
    }

    @Test
    fun `the sound list has no Rude jokes, in any language, and no 18+ mark`() {
        FirstRunHelp.step(app).markShown()
        app.getSharedPreferences(SoundPrefs.FILE, Context.MODE_PRIVATE).edit().putString(SoundPrefs.KEY_PACK, "humor").commit()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.VIBRATION.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val texts = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue("the sound page did not open: $texts", app.getString(R.string.sound_follow_skin) in texts)
            // The texts are not in the Play APK at all (src/full/res); only empty stand-ins let the code compile.
            assertEquals("", app.getString(R.string.sound_humor))
            assertEquals("", app.getString(R.string.sound_humor_desc))
            listOf("Rude jokes", "Грубые шутки", "בדיחות גסות").forEach { name -> assertFalse(name, texts.any { name in it }) }
            assertFalse(texts.any { it.endsWith("(18+)") })
            // The pack of a stored choice that is gone shows no empty entry: Follow the skin is the one chosen.
            assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
        }
    }
}
