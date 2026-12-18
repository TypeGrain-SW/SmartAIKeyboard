package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The sound setting (#529): Follow the skin by default, a pack kept once chosen, a profile of #20 kept as its pack. */
@RunWith(RobolectricTestRunner::class)
class SoundPrefsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val file = app.getSharedPreferences(SoundPrefs.FILE, Context.MODE_PRIVATE)

    @Test
    fun `Follow the skin is the default`() {
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
    }

    @Test
    fun `a chosen pack is kept, also by a new reader`() {
        SoundPrefs(app).choice = "typewriter"
        assertEquals("typewriter", SoundPrefs(app).choice)
        assertEquals("typewriter", file.getString(SoundPrefs.KEY_PACK, null))
        SoundPrefs(app).choice = SoundChoice.FOLLOW_SKIN
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
    }

    @Test
    fun `a profile chosen before packs plays as its pack, until another sound is chosen`() {
        file.edit().putString(SoundPrefs.KEY_PROFILE, "THOCK").commit()
        assertEquals("thock", SoundPrefs(app).choice)
        // None, picked on purpose, stays None: the keys do not start sounding with a skin.
        file.edit().putString(SoundPrefs.KEY_PROFILE, "NONE").commit()
        assertEquals("none", SoundPrefs(app).choice)

        SoundPrefs(app).choice = "bubble"
        assertEquals("bubble", SoundPrefs(app).choice)
        assertFalse("the old key goes", file.contains(SoundPrefs.KEY_PROFILE))
    }

    @Test
    fun `an unknown pack follows the skin`() {
        file.edit().putString(SoundPrefs.KEY_PACK, "from_a_newer_version").commit()
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
        SoundPrefs(app).choice = "nonsense"
        assertEquals(SoundChoice.FOLLOW_SKIN, file.getString(SoundPrefs.KEY_PACK, null))
    }

    @Test
    fun `volume and silent mode stay as they were`() {
        val prefs = SoundPrefs(app)
        assertEquals(SoundPrefs.DEFAULT_VOLUME, prefs.volumePct)
        prefs.volumePct = 150
        assertEquals(100, SoundPrefs(app).volumePct)
        prefs.muteWhenSilent = false
        assertFalse(SoundPrefs(app).muteWhenSilent)
    }
}
