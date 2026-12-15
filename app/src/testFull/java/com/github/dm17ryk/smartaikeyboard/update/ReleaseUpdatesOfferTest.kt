package com.github.dm17ryk.smartaikeyboard.update

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The kept offer follows the Beta versions switch (#335, Codex on #340): About and the install see
 * only an offer the current choice allows, and turning Beta versions off drops a kept beta at once,
 * without waiting for a check that may fail offline.
 */
@RunWith(RobolectricTestRunner::class)
class ReleaseUpdatesOfferTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val prefs = UpdatePrefs(app)

    private val beta = offer("v0.3.0-beta.1", prerelease = true)
    private val stable = offer("v0.2.1", prerelease = false)

    private fun offer(tag: String, prerelease: Boolean) = UpdateOffer(
        version = Version.parse(tag)!!, tag = tag, notes = "notes", prerelease = prerelease,
        apk = ReleaseAsset(1, "Typegrain-$tag.apk", 10), checksum = ReleaseAsset(2, "Typegrain-$tag.apk.sha256sum", 90),
    )

    @Before
    fun setUp() {
        // Test builds are 0.1.0-dev, a pre-release; these cases are about a stable release build.
        ReleaseUpdates.installedForTests = Version.parse("0.2.0")
    }

    @After
    fun tearDown() {
        ReleaseUpdates.installedForTests = null
        app.getSharedPreferences(UpdatePrefs.FILE, 0).edit().clear().commit()
    }

    @Test
    fun `a kept beta is not offered while Beta versions is off`() {
        prefs.betas = true
        prefs.offer = beta
        assertEquals(beta, ReleaseUpdates.pendingOffer(app))
        prefs.betas = false // changed while offline: no check cleared the offer
        assertNull(ReleaseUpdates.pendingOffer(app))
    }

    @Test
    fun `turning Beta versions off drops a kept beta at once`() {
        prefs.betas = true
        prefs.offer = beta
        prefs.status = UpdateStatus(UpdateStatus.Kind.FOUND, 1L, beta.version.toString())
        ReleaseUpdates.setBetas(app, false)
        assertEquals(false, prefs.betas)
        assertNull(prefs.offer)
        // "Version 0.3.0-beta.1 found" would be about an offer no longer shown.
        assertNull(prefs.status)
    }

    @Test
    fun `turning Beta versions off keeps a kept stable offer`() {
        prefs.betas = true
        prefs.offer = stable
        val found = UpdateStatus(UpdateStatus.Kind.FOUND, 1L, stable.version.toString())
        prefs.status = found
        ReleaseUpdates.setBetas(app, false)
        assertEquals(stable, prefs.offer)
        assertEquals(found, prefs.status)
        assertEquals(stable, ReleaseUpdates.pendingOffer(app))
    }

    @Test
    fun `the pre-release mark is kept with the offer`() {
        val marked = offer("v0.3.0", prerelease = true) // GitHub's mark, no version suffix
        prefs.offer = marked
        assertEquals(true, prefs.offer!!.prerelease)
        prefs.betas = false
        assertNull(ReleaseUpdates.pendingOffer(app))
    }
}
