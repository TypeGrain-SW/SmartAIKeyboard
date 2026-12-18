package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.PiggyPack
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.sound.SoundRules
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins528
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SoundPrefsTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val prefs = SoundPrefs(app)
    private val piggy = KeyboardStyle().withSkin(Skins528.PIGGY)

    @Test
    fun `fresh install follows skin and an open player tracks changes`() {
        assertNull(prefs.profile)
        val player = KeySoundPlayer.detached(app)
        assertEquals(SoundProfile.DEFAULT, player.profile)
        StylePrefs.save(app, piggy)
        assertEquals(SoundProfile.PIGGY, player.profile)
        StylePrefs.save(app, piggy.withSkin(Skins528.PAWS))
        assertEquals(SoundProfile.DEFAULT, player.profile)
    }

    @Test
    fun `explicit profiles including silence and Piggy override every skin until follow is selected`() {
        for (profile in SoundProfile.entries) {
            prefs.profile = profile
            for (skin in Skins528.ALL) {
                StylePrefs.save(app, KeyboardStyle().withSkin(skin))
                assertEquals(profile, prefs.effectiveProfile())
            }
        }
        prefs.profile = null
        assertEquals(SoundProfile.PIGGY, prefs.effectiveProfile())
    }

    @Test
    fun `a saved skin under a different theme no longer controls sound`() {
        StylePrefs.save(app, piggy.withTheme(Themes.PAPER))
        assertEquals(SoundProfile.DEFAULT, prefs.effectiveProfile())
    }

    @Test
    fun `old profile names remain explicit across upgrade`() {
        val file = app.getSharedPreferences(SoundPrefs.FILE, Context.MODE_PRIVATE)
        StylePrefs.save(app, piggy)
        for (name in listOf("NONE", "SYSTEM", "THOCK", "TYPEWRITER")) {
            file.edit().putString("profile", name).apply()
            val upgraded = SoundPrefs(app)
            assertEquals(name, upgraded.profile?.name)
            assertEquals(name, upgraded.effectiveProfile().name)
        }
    }

    @Test
    fun `each recorded key loads its own complete pack`() {
        val expected = mapOf(KeySound.LETTER to 9, KeySound.SPACE to 3, KeySound.DELETE to 3, KeySound.ENTER to 1)
        assertEquals(expected, PiggyPack.takes.mapValues { it.value.size })
        var bytes = 0
        for ((kind, ids) in PiggyPack.takes) {
            assertEquals(kind, PiggyPack.sample(kind))
            ids.forEachIndexed { i, id ->
                assertEquals("piggy_${kind.name.lowercase()}_0${i + 1}", app.resources.getResourceEntryName(id))
                app.resources.openRawResource(id).use {
                    val ogg = it.readBytes()
                    assertEquals("OggS", String(ogg, 0, 4, Charsets.US_ASCII))
                    bytes += ogg.size
                }
            }
        }
        assertTrue(bytes < 150_000)
        assertEquals(KeySound.LETTER, PiggyPack.sample(KeySound.FUNCTION))
        assertNull(PiggyPack.sample(KeySound.SNAP))
        assertNull(PiggyPack.sample(KeySound.RELEASE))
    }

    @Test
    fun `recorded pitch varies within the pack limits`() {
        val random = Random(529)
        val rates = List(500) { SoundRules.piggyRate(random) }
        assertTrue(rates.all { it in 0.92f..1.10f })
        assertTrue(rates.min() < 0.94f && rates.max() > 1.08f)
    }
}
