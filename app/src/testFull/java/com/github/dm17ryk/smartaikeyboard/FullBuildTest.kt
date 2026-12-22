package com.github.dm17ryk.smartaikeyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The dev and GitHub builds keep Debug mode and its page (#180): the counterpart of the Play build's
 * PlayBuildTest, run in testDebugUnitTest.
 */
@RunWith(RobolectricTestRunner::class)
class FullBuildTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `this build has Debug mode and its pages`() {
        assertTrue(Distribution.DEBUG_MODE)
        assertTrue(SettingsPage.DEBUG in SettingsPage.home)
        assertEquals(SettingsPage.DEBUG, SettingsPage.byName(SettingsPage.DEBUG.name))
        assertEquals(SettingsPage.TOKEN_GUIDE, SettingsPage.byName(SettingsPage.TOKEN_GUIDE.name))
        Class.forName("com.github.dm17ryk.smartaikeyboard.debug.DebugSync")
        Class.forName("com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates")
    }

    @Test
    fun `this build may install and remove apps`() {
        // The updaters install (#335, #338); the new app asks to remove the old one after a move (#456).
        @Suppress("DEPRECATION")
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertTrue(asked.toString(), Manifest.permission.REQUEST_INSTALL_PACKAGES in asked)
        assertTrue(asked.toString(), Manifest.permission.REQUEST_DELETE_PACKAGES in asked)
    }

    @Test
    fun `Debug mode turns on`() {
        DebugPrefs(app).enabled = true
        try {
            assertTrue(DebugPrefs(app).enabled)
        } finally {
            DebugPrefs(app).enabled = false
        }
    }

    @Test
    fun `the home page has the Debug row`() {
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java)).use { controller ->
            val activity = controller.setup().get()
            val texts = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            assertTrue(texts.toString(), app.getString(SettingsPage.DEBUG.descriptionRes) in texts)
        }
    }
}
