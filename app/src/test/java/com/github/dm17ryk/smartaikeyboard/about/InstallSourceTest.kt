package com.github.dm17ryk.smartaikeyboard.about

import org.junit.Assert.assertEquals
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
}
