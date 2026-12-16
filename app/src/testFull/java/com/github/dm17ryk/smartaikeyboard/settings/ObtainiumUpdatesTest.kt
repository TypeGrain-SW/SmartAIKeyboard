package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.about.Installers
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdatePrefs
import com.github.dm17ryk.smartaikeyboard.update.UpdateWork
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * A release build installed by Obtainium (#457): Obtainium updates it from the same releases, so the
 * release updater (#335) stays out of its way, and About says so in one line.
 */
@RunWith(RobolectricTestRunner::class)
class ObtainiumUpdatesTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ReleaseUpdates.enabledForTests = true
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun tearDown() {
        UpdateWork.drain()
        ReleaseUpdates.enabledForTests = null
        InstallSource.forTests = null
    }

    /** Every text on About, as Settings shows it. */
    private fun aboutTexts(): List<String> {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.ABOUT.name)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            shadowOf(Looper.getMainLooper()).idle()
            texts(activity.window.decorView)
        }
    }

    private fun texts(view: View): List<String> = when (view) {
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        is TextView -> listOf(view.text.toString())
        else -> emptyList()
    }

    @Test
    fun `About says an install by Obtainium is updated by Obtainium, with no updater of its own`() {
        InstallSource.forTests = Installers("dev.imranr.obtainium", "dev.imranr.obtainium")
        val texts = aboutTexts()
        assertTrue(texts.contains(app.getString(R.string.updates_by_obtainium)))
        assertFalse(texts.contains(app.getString(R.string.updates_check)))
        assertFalse(texts.contains(app.getString(R.string.updates_betas)))
        assertTrue(texts.any { it.contains("Installed from Obtainium") })
    }

    @Test
    fun `About keeps the updater for an install from an APK file`() {
        InstallSource.forTests = Installers("com.google.android.packageinstaller", "com.android.chrome")
        val texts = aboutTexts()
        assertTrue(texts.contains(app.getString(R.string.updates_check)))
        assertFalse(texts.contains(app.getString(R.string.updates_by_obtainium)))
    }

    @Test
    fun `the daily check leaves an install by Obtainium to Obtainium`() {
        InstallSource.forTests = Installers("com.google.android.packageinstaller", "dev.imranr.obtainium.fdroid")
        ReleaseUpdates.onKeyboardHidden(app)
        assertNull(UpdateWork.running)
        assertEquals(0L, UpdatePrefs(app).lastCheckAt)
    }
}
