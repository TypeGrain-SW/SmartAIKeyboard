package com.github.dm17ryk.smartaikeyboard.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallSourceTest {

    private val own = "com.typegrain.keyboard"

    private fun label(installing: String?, initiating: String? = null) = InstallSource.label(installing, initiating, own)

    @Test
    fun `adb installs come from the shell or name no installer`() {
        assertEquals("adb", label(null))
        assertEquals("adb", label("com.android.shell"))
        assertEquals("adb", label(null, "com.android.shell"))
    }

    @Test
    fun `the Play Store is named`() = assertEquals("Play Store", label("com.android.vending", "com.android.vending"))

    @Test
    fun `the system package installers mean an APK file`() {
        assertEquals("APK file", label("com.google.android.packageinstaller"))
        assertEquals("APK file", label("com.android.packageinstaller", "com.android.packageinstaller"))
        assertEquals("APK file", label("com.samsung.android.packageinstaller"))
    }

    @Test
    fun `an APK file names the app it was opened from`() =
        assertEquals("APK file, opened from com.android.chrome", label("com.google.android.packageinstaller", "com.android.chrome"))

    @Test
    fun `the keyboard's own updater is named`() {
        // Debug mode's dev builds and a release build's own updates (#335) alike.
        assertEquals("Typegrain updater", label(own))
        assertEquals("Typegrain updater", label("com.google.android.packageinstaller", own))
    }

    @Test
    fun `any other installer is shown by its package name`() = assertEquals("org.fdroid.fdroid", label("org.fdroid.fdroid"))

    @Test
    fun `Obtainium's own install is Obtainium, in each of its builds`() {
        for (obtainium in listOf("dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", "dev.imranr.obtainium.debug")) {
            assertTrue(obtainium, InstallSource.byObtainium(obtainium, obtainium))
            assertTrue(obtainium, InstallSource.byObtainium(obtainium, null))
            assertEquals("Obtainium", label(obtainium, obtainium))
        }
    }

    @Test
    fun `an APK Obtainium handed to the system installer is Obtainium`() {
        assertTrue(InstallSource.byObtainium("com.google.android.packageinstaller", "dev.imranr.obtainium"))
        assertEquals("Obtainium", label("com.google.android.packageinstaller", "dev.imranr.obtainium"))
    }

    @Test
    fun `other installers and look-alike ids are not Obtainium`() {
        assertFalse(InstallSource.byObtainium(null, null))
        assertFalse(InstallSource.byObtainium("com.android.vending", "com.android.vending"))
        assertFalse(InstallSource.byObtainium("com.google.android.packageinstaller", "com.android.chrome"))
        assertFalse(InstallSource.byObtainium("org.fdroid.fdroid", null))
        assertFalse(InstallSource.byObtainium("dev.imranr.obtainium.other", null))
        assertFalse(InstallSource.byObtainium("dev.imranr", null))
    }

    @Test
    fun `an update by the keyboard itself is no longer Obtainium's`() =
        // The release updater installed over an Obtainium install: the keyboard is the installer now.
        assertFalse(InstallSource.byObtainium(own, own))
}
