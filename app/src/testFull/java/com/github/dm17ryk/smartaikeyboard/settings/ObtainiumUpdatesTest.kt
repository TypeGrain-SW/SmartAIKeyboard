package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.app.Application
import android.app.NotificationManager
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
import com.github.dm17ryk.smartaikeyboard.update.ReleaseAsset
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdateNotice
import com.github.dm17ryk.smartaikeyboard.update.UpdateOffer
import com.github.dm17ryk.smartaikeyboard.update.UpdatePrefs
import com.github.dm17ryk.smartaikeyboard.update.UpdateStatus
import com.github.dm17ryk.smartaikeyboard.update.UpdateWork
import com.github.dm17ryk.smartaikeyboard.update.Version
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
        ReleaseUpdates.installedForTests = Version.parse("1.0.0")
        // No network: GitHub's list holds no release.
        ReleaseUpdates.releasesForTests = { 200 to "[]" }
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun tearDown() {
        UpdateWork.drain()
        ReleaseUpdates.enabledForTests = null
        ReleaseUpdates.installedForTests = null
        ReleaseUpdates.releasesForTests = null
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

    @Test
    fun `the daily check runs for an install from an APK file`() {
        // The positive control of the test above: the same call checks when the keyboard updates itself.
        InstallSource.forTests = Installers("com.google.android.packageinstaller", "com.android.chrome")
        ReleaseUpdates.onKeyboardHidden(app)
        UpdateWork.drain()
        val prefs = UpdatePrefs(app)
        assertTrue(prefs.lastCheckAt > 0)
        assertEquals(UpdateStatus.Kind.UP_TO_DATE, prefs.status?.kind)
    }

    @Test
    fun `Check for updates and Download and install do nothing for an install by Obtainium`() {
        InstallSource.forTests = Installers("dev.imranr.obtainium", "dev.imranr.obtainium")
        assertFalse(ReleaseUpdates.checkNow(app))
        assertFalse(ReleaseUpdates.installNow(app))
        assertNull(UpdateWork.running)
        assertEquals(0L, UpdatePrefs(app).lastCheckAt)
    }

    @Test
    fun `an offer found before Obtainium took over goes, with its found line, its tag and its notification`() {
        // An APK-file install found 9.9.9 and said so; then Obtainium updated the keyboard.
        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val offer = UpdateOffer(
            version = Version.parse("9.9.9")!!,
            tag = "v9.9.9",
            notes = "",
            apk = ReleaseAsset(1, "typegrain-9.9.9.apk", 1),
            checksum = ReleaseAsset(2, "typegrain-9.9.9.apk.sha256sum", 1),
            prerelease = false,
        )
        val prefs = UpdatePrefs(app)
        prefs.offer = offer
        prefs.status = UpdateStatus(UpdateStatus.Kind.FOUND, 1L, "9.9.9")
        prefs.notifiedTag = "v9.9.9"
        UpdateNotice.show(app, offer)
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertEquals(1, notifications.allNotifications.size)

        InstallSource.forTests = Installers("dev.imranr.obtainium", "dev.imranr.obtainium")
        ReleaseUpdates.onKeyboardHidden(app)

        assertNull(prefs.offer)
        assertNull(prefs.status)
        assertEquals("", prefs.notifiedTag)
        assertEquals(0, notifications.allNotifications.size)
        assertNull(UpdateWork.running)
    }

    @Test
    fun `an install by Obtainium keeps a result that is not a found version`() {
        // Only the found line of the dropped offer goes; an older result of another kind stays.
        val prefs = UpdatePrefs(app)
        prefs.offer = UpdateOffer(
            version = Version.parse("9.9.9")!!, tag = "v9.9.9", notes = "",
            apk = ReleaseAsset(1, "typegrain-9.9.9.apk", 1), checksum = ReleaseAsset(2, "typegrain-9.9.9.apk.sha256sum", 1),
        )
        prefs.status = UpdateStatus(UpdateStatus.Kind.DOWNLOAD_FAILED, 1L, "timeout")

        InstallSource.forTests = Installers("dev.imranr.obtainium", "dev.imranr.obtainium")
        ReleaseUpdates.onKeyboardHidden(app)

        assertNull(prefs.offer)
        assertEquals(UpdateStatus.Kind.DOWNLOAD_FAILED, prefs.status?.kind)
    }
}
