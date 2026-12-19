package com.github.dm17ryk.smartaikeyboard.about

import android.app.Application
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GetInstallerPackageNameMode

/** How [InstallSource.query] asks Android (#457): InstallSourceInfo on 11+, the installer's name before. */
@RunWith(RobolectricTestRunner::class)
class InstallSourceQueryTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    @Config(sdk = [30])
    fun `Android 11 and later give the installer and the app that started the install`() {
        shadowOf(app.packageManager).setInstallSourceInfo(app.packageName, "dev.imranr.obtainium", "com.google.android.packageinstaller")

        val installers = InstallSource.query(app)

        assertEquals(Installers("com.google.android.packageinstaller", "dev.imranr.obtainium"), installers)
        assertEquals(true, installers?.let { InstallSource.byObtainium(it.installing, it.initiating) })
    }

    @Test
    @Config(sdk = [35])
    fun `Obtainium's own session install names it as the installer`() {
        shadowOf(app.packageManager).setInstallSourceInfo(app.packageName, "dev.imranr.obtainium.fdroid", "dev.imranr.obtainium.fdroid")

        assertEquals(Installers("dev.imranr.obtainium.fdroid", "dev.imranr.obtainium.fdroid"), InstallSource.query(app))
    }

    @Test
    @Config(sdk = [30])
    fun `Android 11 and later give null when they do not know the install`() =
        // No InstallSourceInfo recorded: getInstallSourceInfo throws NameNotFoundException.
        assertNull(InstallSource.query(app))

    @Test
    @Config(sdk = [29])
    @Suppress("DEPRECATION")
    fun `Android 10 and earlier give the installer only`() {
        app.packageManager.setInstallerPackageName(app.packageName, "dev.imranr.obtainium")

        assertEquals(Installers("dev.imranr.obtainium", null), InstallSource.query(app))
    }

    @Test
    @Config(sdk = [29])
    fun `Android 10 and earlier give no installer for adb`() =
        // Nothing recorded: the installer's name is null, which About shows as adb.
        assertEquals(Installers(null, null), InstallSource.query(app))

    @Test
    @Config(sdk = [29])
    @GetInstallerPackageNameMode(GetInstallerPackageNameMode.Mode.REALISTIC)
    fun `Android 10 and earlier give null for a package they do not know`() {
        // getInstallerPackageName throws IllegalArgumentException for it, as Android does.
        val unknown = object : ContextWrapper(app) {
            override fun getPackageName() = "com.example.not.installed"
        }

        assertNull(InstallSource.query(unknown))
    }
}
