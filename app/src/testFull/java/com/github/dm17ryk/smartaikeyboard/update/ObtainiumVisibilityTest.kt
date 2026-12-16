package com.github.dm17ryk.smartaikeyboard.update

import com.github.dm17ryk.smartaikeyboard.MergedManifest
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 11+ hides the installer's name from an app that cannot see the installer, which would make
 * an install by Obtainium look like any other (#457): the full build declares each Obtainium build
 * in `<queries>`.
 */
class ObtainiumVisibilityTest {

    @Test
    fun `the full build's manifest can see every Obtainium build`() {
        val queried = MergedManifest.queriedPackages()
        for (obtainium in InstallSource.OBTAINIUM) assertTrue("$obtainium not in <queries>: $queried", obtainium in queried)
    }
}
