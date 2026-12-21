package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Settings > Typing has "Capitalize names" right after "Capitalize the start of sentences" (#370): on at
 * first; off, the keyboard leaves proper nouns in the case typed.
 */
@RunWith(RobolectricTestRunner::class)
class CapitalizeNamesSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the switch starts on, sits after the sentence capitals and saves the choice`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val switches = descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().toList()
            val names = switches.single { it.text == activity.getString(R.string.capitalize_names) }
            assertTrue("names are capitalised at first", names.isChecked)
            assertTrue(TypingPrefs(app).capitalizeNames)

            val sentences = switches.single { it.text == "Capitalize the start of sentences" }
            assertEquals("right after the sentence capitals", switches.indexOf(sentences) + 1, switches.indexOf(names))

            names.performClick()
            idle()
            assertFalse("off is saved", TypingPrefs(app).capitalizeNames)
            names.performClick()
            idle()
            assertTrue("on again", TypingPrefs(app).capitalizeNames)
        }
        idle()
    }

    @Test
    fun `the keyboard loads the names off the main thread, and the setting off keeps the case typed`() {
        val repository = CorrectorRepository(app) { 0L }
        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = true)
        repository.request("en", CorrectorRepository.Keys(TestData.letterRows("en"), TestData.shiftKey("en")))
        val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
        while (repository.get("en") == null && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val corrector = repository.get("en")
        assertNotNull("en loaded", corrector)
        corrector!!
        assertEquals("Paris", corrector.correct("paris", "in").autoCorrection)

        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = false)
        assertNull(corrector.correct("paris", "in").autoCorrection)
        idle()
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 120_000L
    }
}
