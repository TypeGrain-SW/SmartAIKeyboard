package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.app.Application
import android.content.Intent
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A message that says something is off or must be allowed first leads to the place where that is done (#1304). */
@RunWith(RobolectricTestRunner::class)
class RefusalLinksTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun phone() {
        applyScreen(Device.PHONE, Look.LIGHT)
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun clear() {
        LanguagesUi.open = null
        MySounds.reset()
        TypingPrefs(app).apply { learnFromTyping = true; clipboardHistory = true }
    }

    private fun on(intent: Intent, check: (SettingsActivity) -> Unit) =
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }

    private fun on(page: SettingsPage, check: (SettingsActivity) -> Unit) =
        on(Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name), check)

    private fun SettingsActivity.texts() = descendants(window.decorView).filterIsInstance<TextView>().filter { it.isShown }

    private fun SettingsActivity.tap(label: String) {
        texts().first { it is Button && it.text.toString() == label }.performClick()
        idle()
    }

    private fun SettingsActivity.pointedOut(label: Int): Boolean {
        val name = getString(label)
        return texts().any { it.text.toString().equals(name, ignoreCase = true) && it.foreground != null }
    }

    private fun SettingsActivity.isOn(page: SettingsPage) = texts().any { it.text.toString() == getString(page.titleRes) && !(it is Button) }

    @Test
    fun `My typing leads to the learning switch while it is off, and only then`() {
        on(SettingsPage.MY_TYPING) { page -> assertFalse(page.texts().any { it.text.toString() == "Open Dictionary & learning" }) }
        TypingPrefs(app).learnFromTyping = false
        on(SettingsPage.MY_TYPING) { page ->
            page.tap("Open Dictionary & learning")
            assertTrue(page.pointedOut(R.string.dict_learn_switch))
        }
    }

    @Test
    fun `the clipboard panel with its history off opens the settings at its switch`() {
        TypingPrefs(app).clipboardHistory = false
        val keyboard = KeyboardHarness(Look.LIGHT)
        try {
            keyboard.start("en")
            keyboard.useTool(Tool.CLIPBOARD)
            idle()
            val link = descendants(keyboard.keysContainer).filterIsInstance<TextView>().single { it.isShown && it.text.toString() == "Open Typing" }
            assertEquals("android.widget.Button", link.createAccessibilityNodeInfo().className)
            assertTrue("a finger can hit it", link.height >= 48 * app.resources.displayMetrics.density - 1)
            link.performClick()
            idle()
        } finally {
            keyboard.close()
        }
        on(shadowOf(app).nextStartedActivity) { page -> assertTrue(page.pointedOut(R.string.typing_clipboard_history)) }
    }

    @Test
    fun `with nothing downloading Downloads leads to the models`() = on(SettingsPage.DOWNLOADS) { page ->
        page.tap("Open Models")
        assertTrue(page.isOn(SettingsPage.MODELS))
    }

    @Test
    fun `the page of the only language that is on leads to the others`() {
        val languages = LanguagesUi.languages(app)
        languages.enabled().map { it.id }.filter { it != "en" }.forEach { languages.setOn(it, false) }
        try {
            LanguagesUi.open = "en"
            // A language's page opens from the list only.
            on(SettingsPage.LANGUAGES) { page ->
                page.open(SettingsPage.LANGUAGE)
                idle()
                page.tap("Open Languages")
                assertTrue(page.isOn(SettingsPage.LANGUAGES))
            }
        } finally {
            app.getSharedPreferences(TypingPrefs.FILE, 0).edit().clear().commit()
        }
    }

    @Test
    fun `a recording without the microphone leads to the app's permissions`() = on(SettingsPage.MY_SOUNDS) { page ->
        MySounds.noMicrophone()
        idle()
        page.tap(app.getString(R.string.voice_consent_app_settings))
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(page).nextStartedActivity.action)
    }

    @Test
    fun `the microphone's page leads to where the yes is taken back`() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        on(SettingsPage.VOICE_CONSENT) { page ->
            page.tap("Open Voice typing")
            assertTrue(page.pointedOut(R.string.voice_microphone_section))
        }
    }
}
