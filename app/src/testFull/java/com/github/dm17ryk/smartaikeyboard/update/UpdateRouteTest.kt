package com.github.dm17ryk.smartaikeyboard.update

import com.github.dm17ryk.smartaikeyboard.about.Installers
import org.junit.Assert.assertEquals
import org.junit.Test

/** Who updates an install (#457): the release updater, or Obtainium when it installed the keyboard. */
class UpdateRouteTest {
    private val own = "com.typegrain.keyboard"

    @Test
    fun `an install by Obtainium is left to Obtainium`() {
        assertEquals(UpdateRoute.OBTAINIUM, UpdateRoute.of(true, Installers("dev.imranr.obtainium", "dev.imranr.obtainium")))
        assertEquals(UpdateRoute.OBTAINIUM, UpdateRoute.of(true, Installers("dev.imranr.obtainium.fdroid", null)))
    }

    @Test
    fun `an APK Obtainium handed to the system installer is left to Obtainium too`() =
        assertEquals(UpdateRoute.OBTAINIUM, UpdateRoute.of(true, Installers("com.google.android.packageinstaller", "dev.imranr.obtainium")))

    @Test
    fun `every other install keeps the release updater`() {
        for (installers in listOf(
            Installers("com.google.android.packageinstaller", "com.android.chrome"), // an APK file
            Installers("com.google.android.packageinstaller", null),
            Installers(null, null), // adb
            Installers(own, own), // its own update
            Installers("org.fdroid.fdroid", null),
            null, // Android did not tell
        )) {
            assertEquals("$installers", UpdateRoute.SELF, UpdateRoute.of(true, installers))
        }
    }

    @Test
    fun `a build without the updater has none, whoever installed it`() {
        assertEquals(UpdateRoute.NONE, UpdateRoute.of(false, Installers("dev.imranr.obtainium", null)))
        assertEquals(UpdateRoute.NONE, UpdateRoute.of(false, Installers(null, null)))
        assertEquals(UpdateRoute.NONE, UpdateRoute.of(false, null))
    }
}
