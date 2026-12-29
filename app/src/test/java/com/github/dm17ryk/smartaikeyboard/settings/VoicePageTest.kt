package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.app.Application
import android.content.DialogInterface
import android.content.Intent
import android.widget.CompoundButton
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.voice.AndroidSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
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
import org.robolectric.shadows.ShadowDialog

/** Settings > Voice typing and the page before the microphone's question (#948). */
@RunWith(RobolectricTestRunner::class)
class VoicePageTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val prefs = VoicePrefs(app)
    private val speech = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)

    @Before
    fun setUp() {
        FirstRunHelp.step(app).markShown()
        voicePageService = { speech }
    }

    @After
    fun tearDown() {
        voicePageService = { AndroidSpeechService(it) }
    }

    private fun open(page: SettingsPage, fromKeyboard: Boolean = false): SettingsActivity {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
            .putExtra(SettingsActivity.EXTRA_BACK_TO_APP, fromKeyboard)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get().also { idle() }
    }

    private fun SettingsActivity.texts() = descendants(window.decorView).filterIsInstance<TextView>()
    private fun SettingsActivity.tap(text: Int) = texts().first { it.text.toString() == getString(text) }.performClick().also { idle() }

    @Test
    fun `Android is asked for the microphone only after Agree`() {
        val page = open(SettingsPage.VOICE_CONSENT, fromKeyboard = true)
        assertNull(shadowOf(page).lastRequestedPermission)
        assertFalse(prefs.disclosureAccepted)
        page.tap(R.string.voice_consent_agree)
        assertTrue(prefs.disclosureAccepted)
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), shadowOf(page).lastRequestedPermission.requestedPermissions.toList())
    }

    @Test
    fun `Not now agrees to nothing and goes back to the app typed in`() {
        val page = open(SettingsPage.VOICE_CONSENT, fromKeyboard = true)
        page.tap(R.string.voice_consent_not_now)
        assertFalse(prefs.disclosureAccepted)
        assertNull(shadowOf(page).lastRequestedPermission)
        assertTrue(page.isFinishing)
    }

    @Test
    fun `going online needs a yes to the warning, and staying on the phone needs none`() {
        val page = open(SettingsPage.VOICE)
        val switch = descendants(page.window.decorView).filterIsInstance<CompoundButton>()
            .first { it.text.toString() == app.getString(R.string.voice_only_phone) }
        assertTrue(switch.isChecked)
        switch.performClick()
        idle()
        assertTrue("on until the answer", switch.isChecked && prefs.onlyOnPhone)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        assertTrue(switch.isChecked && prefs.onlyOnPhone)
        switch.performClick()
        idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertFalse(switch.isChecked || prefs.onlyOnPhone)
        switch.performClick()
        idle()
        assertTrue(switch.isChecked && prefs.onlyOnPhone)
    }

    @Test
    fun `each language says what this phone reports, and no more`() {
        val page = open(SettingsPage.VOICE)
        val asked = speech.questions.takeLast(2)
        asked[0](SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"), downloadable = listOf("ru-RU"))))
        asked[1](SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"))))
        idle()
        val rows = page.texts().map { it.text.toString() }.toList()
        fun row(name: String, state: Int) = app.getString(R.string.voice_lang_row, name, app.getString(state))
        assertTrue(rows.toString(), row("English", R.string.voice_lang_ready) in rows)
        assertTrue(row("Russian", R.string.voice_lang_download) in rows)
        assertTrue(row("Hebrew", R.string.voice_lang_online_maybe) in rows)
    }

    @Test
    fun `Typegrain's own model is shown and cannot be chosen yet`() {
        val engines = descendants(open(SettingsPage.VOICE).window.decorView).filterIsInstance<RadioButton>().toList()
        assertEquals(listOf(true, false), engines.map { it.isChecked })
        assertEquals(listOf(true, false), engines.map { it.isEnabled })
    }
}
