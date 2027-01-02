package com.github.dm17ryk.smartaikeyboard.ui

import android.Manifest
import android.app.Application
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.voice.DownloadReport
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.Recognizer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechErrors
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.own.FakeSpeechModels
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import java.time.Duration

/** The ways into voice typing and its panel in the real keyboard (#948); the recognizer is a fake. */
@RunWith(RobolectricTestRunner::class)
class VoicePanelServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val speech = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)
    private lateinit var keyboard: KeyboardHarness

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        keyboard.service.speechService = { speech }
    }

    @After
    fun tearDown() {
        keyboard.close()
        OwnVoice.use(null)
    }

    private val panel: VoicePanelView? get() = descendants(keyboard.keysContainer).filterIsInstance<VoicePanelView>().firstOrNull()

    private fun shown(): List<String> = descendants(panel!!).filterIsInstance<TextView>()
        .filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }.toList()

    private fun tap(description: Int) = descendants(panel!!).first { it.contentDescription == app.getString(description) }.performClick()

    private fun allow() {
        VoicePrefs(app).disclosureAccepted = true
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private fun answer(languages: SpeechLanguages) {
        speech.questions.last()(SupportAnswer.Languages(languages))
        idle()
    }

    private fun comma(): View = key(",")

    private fun key(label: String): View = descendants(keyboard.keysContainer).filterIsInstance<TextView>().first { it.text.toString().equals(label, ignoreCase = true) }
        .let { text ->
            // The touch is taken by the key's background, next to its text.
            generateSequence(text.parent as? View) { it.parent as? View }
                .firstNotNullOf { cell -> descendants(cell).firstOrNull { shadowOf(it).onTouchListener != null } }
        }

    private fun touch(v: View, action: Int) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, v.width / 2f, v.height / 2f, 0)
        v.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun holdComma() {
        val key = comma()
        touch(key, MotionEvent.ACTION_DOWN)
        ShadowLooper.idleMainLooper(Duration.ofMillis(1500).toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)
        touch(key, MotionEvent.ACTION_UP)
        idle()
    }

    private val barMic get() = keyboard.toolbar.undoButton

    private fun field(type: Int) {
        val info = EditorInfo().apply { inputType = type; packageName = KeyboardHarness.NOTES_APP }
        keyboard.service.onStartInput(info, false)
        keyboard.service.onStartInputView(info, false)
        idle()
    }

    @Test
    fun `the microphone above the keys opens voice typing as the tile does, a second tap closes it`() {
        assertEquals(app.getString(R.string.tool_voice), barMic.contentDescription)
        ShadowLooper.idleMainLooper(1000, java.util.concurrent.TimeUnit.MILLISECONDS)
        barMic.performClick()
        idle()
        // Never used before: it asks for the yes first, and nobody listens.
        assertTrue(app.getString(R.string.voice_allow) in shown())
        assertTrue(speech.questions.isEmpty())
        barMic.performClick()
        idle()
        assertNull(panel)
    }

    @Test
    fun `the microphone above the keys is not in password fields, nor when it is switched off`() {
        val nothing = app.getString(R.string.toolbar_undo_none_desc)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertEquals(nothing, barMic.contentDescription)
        field(InputType.TYPE_CLASS_TEXT)
        assertEquals(app.getString(R.string.tool_voice), barMic.contentDescription)
        TypingPrefs(app).micAboveKeys = false
        field(InputType.TYPE_CLASS_TEXT)
        assertEquals(nothing, barMic.contentDescription)
        allow()
        holdComma()
        assertNotNull("the comma's menu stays", panel)
    }

    @Test
    fun `nothing listens before the finger leaves the comma`() {
        allow()
        val key = comma()
        touch(key, MotionEvent.ACTION_DOWN)
        ShadowLooper.idleMainLooper(3000, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertNull(panel)
        assertTrue(speech.questions.isEmpty())
        touch(key, MotionEvent.ACTION_UP)
        idle()
        assertNotNull(panel)
    }

    @Test
    fun `own recognition without its model offers it, and the phone's recognizer goes on working`() {
        allow()
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        models.offers[SpeechModel.RUSSIAN_ENGLISH] = 248_000_000
        val offer = app.getString(R.string.voice_own_offer, "248 MB")
        keyboard.useTool(Tool.VOICE)
        answer(SpeechLanguages(installed = listOf("en-US")))
        tap(R.string.voice_stop)
        speech.recognition.listener.onFinal("")
        idle()
        assertFalse("only for who chose own recognition", offer in shown())

        VoicePrefs(app).ownEngine = true
        tap(R.string.voice_start)
        speech.recognition.listener.onReady()
        assertFalse("not while listening", offer in shown())
        val looks = models.looks
        speech.recognition.listener.onPartial("hello")
        assertEquals("no file is looked at for each live text", looks, models.looks)
        assertTrue("hello" in shown())
        tap(R.string.voice_stop)
        speech.recognition.listener.onFinal("")
        idle()
        assertTrue(shown().toString(), offer in shown())
        descendants(panel!!).filterIsInstance<TextView>().first { it.text.toString() == offer }.performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(SettingsPage.VOICE.name, opened.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertEquals("no download without a tap on Download", emptyList<String>(), models.calls)
        models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
        assertNull(OwnVoice.offerFor(app, "en"))
    }

    @Test
    fun `holding the comma and letting go on the microphone opens the panel and listens`() {
        allow()
        holdComma()
        assertNotNull(panel)
        answer(SpeechLanguages(installed = listOf("en-US")))
        speech.recognition.listener.onReady()
        assertTrue(shown().toString(), app.getString(R.string.voice_listening, "English") in shown())
        speech.recognition.listener.onPartial("hello wor")
        assertTrue("hello wor" in shown())
    }

    /** The pages of Arabic, Persian and Urdu have a comma key of their own (#1291). */
    @Test
    fun `holding the Arabic comma opens voice typing too, on a phone that reads right to left`() {
        for (language in listOf("ar", "fa", "ur")) {
            keyboard.close()
            applyScreen(Device.PHONE, Look.RTL)
            allow()
            TestPacks.install(app, language)
            check(KeyboardLanguages(app).setOn(language, true))
            keyboard = KeyboardHarness(Look.RTL)
            keyboard.start(language)
            keyboard.service.speechService = { speech }
            assertEquals(language, app.getString(R.string.tool_voice), barMic.contentDescription)
            val key = key("،")
            touch(key, MotionEvent.ACTION_DOWN)
            ShadowLooper.idleMainLooper(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            assertNull("$language: the finger is down", panel)
            touch(key, MotionEvent.ACTION_UP)
            idle()
            assertNotNull(language, panel)
        }
        TestPacks.clear(app)
    }

    @Test
    fun `a password field has no microphone anywhere`() {
        val field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        android.inputmethodservice.InputMethodService::class.java.getDeclaredField("mInputEditorInfo")
            .apply { isAccessible = true }.set(keyboard.service, field)
        keyboard.service.onStartInput(field, false)
        keyboard.service.onStartInputView(field, false)
        idle()
        assertNull(keyboard.keyboardView.onVoice)
        holdComma()
        assertNull(panel)
        keyboard.useTool(Tool.VOICE)
        assertNull(panel)
        assertEquals(0, speech.opened.size)
    }

    @Test
    fun `without the consent nothing listens, and the panel leads to the page that asks`() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO) // for My sounds: not enough
        keyboard.useTool(Tool.VOICE)
        assertTrue(app.getString(R.string.voice_needs_permission) in shown())
        assertEquals(0, speech.opened.size)
        assertEquals(0, speech.questions.size)
        descendants(panel!!).filterIsInstance<TextView>().first { it.text == app.getString(R.string.voice_allow) }.performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(SettingsPage.VOICE_CONSENT.name, opened.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertTrue(opened.getBooleanExtra(SettingsActivity.EXTRA_BACK_TO_APP, false))
    }

    @Test
    fun `leaving the panel in any way turns the microphone off`() {
        allow()
        for (leave in listOf<() -> Unit>(
            { descendants(panel!!).first { it.id == R.id.abc }.performClick() },
            { keyboard.useTool(Tool.VOICE) },
            { keyboard.useTool(Tool.EDIT) },
            { keyboard.service.onWindowHidden() },
        )) {
            keyboard.useTool(Tool.VOICE)
            if (speech.opened.isEmpty()) answer(SpeechLanguages(installed = listOf("en-US")))
            speech.recognition.listener.onReady()
            leave()
            idle()
            assertEquals("close", speech.recognition.calls.last())
            if (panel != null) keyboard.useTool(Tool.VOICE)
        }
    }

    @Test
    fun `the button stops, and starts again`() {
        allow()
        keyboard.useTool(Tool.VOICE)
        answer(SpeechLanguages(installed = listOf("en-US")))
        speech.recognition.listener.onReady()
        tap(R.string.voice_stop)
        assertTrue("stop" in speech.recognition.calls)
        speech.recognition.listener.onFinal("")
        idle()
        assertTrue(app.getString(R.string.voice_tap_to_speak) in shown())
        tap(R.string.voice_start)
        assertEquals(2, speech.opened.size)
    }

    @Test
    fun `a language to download is offered, and downloaded only on the tap`() {
        allow()
        keyboard.useTool(Tool.VOICE)
        answer(SpeechLanguages(downloadable = listOf("en-US")))
        assertTrue(app.getString(R.string.voice_download_offer, "English") in shown())
        assertEquals(emptyList<Any>(), speech.downloads)
        descendants(panel!!).filterIsInstance<TextView>().first { it.text == app.getString(R.string.voice_download) }.performClick()
        assertEquals(listOf(SpeechSource.ON_DEVICE to "en-US"), speech.downloads)
        // Android asks first, and the user may say no: nothing downloads yet, and Download is still there.
        assertFalse(shown().toString(), app.getString(R.string.voice_downloading, "English") in shown())
        assertTrue(shown().toString(), app.getString(R.string.voice_download) in shown())
        assertTrue(shown().toString(), app.getString(R.string.voice_download_asked, "English") in shown())
        speech.downloadReport(DownloadReport.RUNNING)
        assertTrue(shown().toString(), app.getString(R.string.voice_downloading, "English") in shown())
        assertFalse(app.getString(R.string.voice_download) in shown())
        // Cancel: offered again as at first.
        speech.downloadReport(DownloadReport.FAILED)
        assertTrue(app.getString(R.string.voice_download_offer, "English") in shown())
        assertTrue(app.getString(R.string.voice_download) in shown())
        // There: it waits for the tap on the microphone.
        speech.downloadReport(DownloadReport.DONE)
        assertTrue(app.getString(R.string.voice_tap_to_speak) in shown())
        assertEquals(0, speech.opened.size)
    }

    @Test
    fun `what an old download still tells does not touch the panel opened since`() {
        allow()
        keyboard.useTool(Tool.VOICE)
        answer(SpeechLanguages(downloadable = listOf("en-US")))
        keyboard.service.voice.download()
        val old = speech.downloadReport
        keyboard.useTool(Tool.VOICE)
        keyboard.useTool(Tool.VOICE)
        val before = shown()
        old(DownloadReport.RUNNING)
        old(DownloadReport.DONE)
        assertEquals(before, shown())
    }

    @Test
    fun `nobody's toolbar changes`() {
        assertFalse(Tool.VOICE in Tools.DEFAULT_PINNED)
        assertEquals(Tool.VOICE, Tool.entries.last())
    }

    /** Two listenings with sound and without a word, in English (#1222). */
    private fun mute() {
        allow()
        keyboard.useTool(Tool.VOICE)
        answer(SpeechLanguages(installed = listOf("en-US")))
        repeat(2) {
            if (it > 0) tap(R.string.voice_start)
            speech.recognition.listener.onReady()
            speech.recognition.listener.onSpeechBegan()
            speech.recognition.listener.also { pass(15_000) }.onError(SpeechErrors.NO_MATCH)
            idle()
        }
        assertTrue(shown().toString(), app.getString(R.string.voice_not_answering) in shown())
    }

    private fun tapText(text: String) = descendants(panel!!).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == text }.performClick()

    @Test
    fun `the panel names who listens, only while it listens`() {
        allow()
        speech.recognizer = Recognizer.Phone("com.example.speech", "Google")
        val note = app.getString(R.string.voice_on_phone_note, "Google")
        keyboard.useTool(Tool.VOICE)
        assertFalse("nobody yet", note in shown())
        answer(SpeechLanguages(installed = listOf("en-US")))
        speech.recognition.listener.onReady()
        assertTrue(shown().toString(), note in shown())
        speech.recognition.listener.also { pass(15_000) }.onError(SpeechErrors.NO_MATCH)
        idle()
        assertFalse(note in shown())
        speech.recognizer = Recognizer.Own
        VoicePrefs(app).ownDisclosureAccepted = true // it has a yes of its own
        tap(R.string.voice_start)
        speech.recognition.listener.onReady()
        assertTrue(shown().toString(), app.getString(R.string.voice_on_phone_note, app.getString(R.string.app_name)) in shown())
    }

    @Test
    fun `a phone that does not answer hands over to our own recognition at a tap`() {
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
        mute()
        assertFalse("nothing changes by itself", VoicePrefs(app).ownEngine)
        val opened = speech.opened.size
        speech.setup = "own"
        tapText(app.getString(R.string.voice_use_own))
        assertTrue(VoicePrefs(app).ownEngine)
        assertEquals("the own one gets the sound itself: that is said first", opened, speech.opened.size)
        tapText(app.getString(R.string.voice_allow))
        val page = shadowOf(app).nextStartedActivity
        assertEquals(SettingsPage.VOICE_CONSENT.name, page.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertTrue(page.getBooleanExtra(SettingsActivity.EXTRA_OWN_VOICE, false))
        VoicePrefs(app).ownDisclosureAccepted = true
        tap(R.string.voice_start)
        answer(SpeechLanguages(installed = listOf("en-US")))
        assertEquals("it listens at once", opened + 1, speech.opened.size)
    }

    @Test
    fun `when Typegrain's own recognition failed it is not offered again, but the settings are`() {
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
        allow()
        VoicePrefs(app).ownEngine = true
        VoicePrefs(app).ownDisclosureAccepted = true
        speech.recognizer = Recognizer.Own
        keyboard.useTool(Tool.VOICE)
        answer(SpeechLanguages(installed = listOf("en-US")))
        speech.recognition.listener.onError(SpeechErrors.LANGUAGE_UNAVAILABLE) // a damaged file
        idle()
        assertFalse(shown().toString(), app.getString(R.string.voice_use_own) in shown())
        assertTrue(shown().toString(), app.getString(R.string.voice_open_settings) in shown())
    }

    /** Ukrainian comes from a language pack (#945), and only the light model knows it (#1001). */
    @Test
    fun `a Ukrainian keyboard is offered Typegrain's model, and asks for the microphone for it`() {
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
        models.offers[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = 40_000_000
        allow()
        keyboard.close()
        TestPacks.install(app, "uk")
        LanguagePacks.reset() // the keyboard before may have looked for packs meanwhile
        try {
            assertTrue(KeyboardLanguages(app).setOn("uk", true))
            keyboard = KeyboardHarness(Look.LIGHT)
            keyboard.start("uk")
            keyboard.service.speechService = { speech }
            speech.present -= SpeechSource.DEFAULT
            keyboard.useTool(Tool.VOICE)
            answer(SpeechLanguages())
            assertTrue(shown().toString(), app.getString(R.string.voice_no_language, "Ukrainian") in shown())
            assertTrue("not the one that does not know it", app.getString(R.string.voice_own_offer, "40 MB") in shown())
            models.states[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = SpeechModels.State.Installed()
            speech.setup = "own"
            VoicePrefs(app).ownEngine = true
            keyboard.service.voice.start()
            idle()
            tapText(app.getString(R.string.voice_allow))
            val page = shadowOf(app).nextStartedActivity
            assertEquals(SettingsPage.VOICE_CONSENT.name, page.getStringExtra(SettingsActivity.EXTRA_PAGE))
            assertTrue("about Typegrain's own", page.getBooleanExtra(SettingsActivity.EXTRA_OWN_VOICE, false))
        } finally {
            TestPacks.clear(app)
        }
    }

    @Test
    fun `a model removed meanwhile is not switched to`() {
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
        mute()
        val opened = speech.opened.size
        models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Absent()
        tapText(app.getString(R.string.voice_use_own))
        idle()
        assertFalse(VoicePrefs(app).ownEngine)
        assertEquals(opened, speech.opened.size)
        assertFalse(app.getString(R.string.voice_use_own) in shown())
    }

    @Test
    fun `a model that can be downloaded is offered, and without one there is only the sentence`() {
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        mute()
        assertFalse(shown().toString(), app.getString(R.string.voice_use_own) in shown())
        keyboard.useTool(Tool.VOICE)
        models.offers[SpeechModel.RUSSIAN_ENGLISH] = 248_000_000
        keyboard.useTool(Tool.VOICE)
        speech.recognition.listener.onReady()
        speech.recognition.listener.onSpeechBegan()
        speech.recognition.listener.also { pass(15_000) }.onError(SpeechErrors.NO_MATCH)
        idle()
        tapText(app.getString(R.string.voice_own_offer, "248 MB"))
        assertEquals(SettingsPage.VOICE.name, shadowOf(app).nextStartedActivity.getStringExtra(SettingsActivity.EXTRA_PAGE))
        assertEquals(emptyList<String>(), models.calls)
        assertFalse(VoicePrefs(app).ownEngine)
    }

    private fun pass(ms: Long) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)

    /** All keys share one popup: a second finger's key closes the comma's grid, and the microphone in it. */
    @Test
    fun `letting go of the comma after another key closed its grid does nothing`() {
        allow()
        val comma = comma()
        val other = key("g")
        touch(comma, MotionEvent.ACTION_DOWN)
        pass(1500)
        touch(other, MotionEvent.ACTION_DOWN)
        touch(other, MotionEvent.ACTION_UP)
        pass(500)
        touch(comma, MotionEvent.ACTION_UP)
        idle()
        assertNull(panel)
        assertEquals(0, speech.questions.size + speech.opened.size)
    }

    @Test
    fun `letting go of the comma while another key's grid is open does nothing to either`() {
        allow()
        val comma = comma()
        val other = key("e")
        touch(comma, MotionEvent.ACTION_DOWN)
        pass(1500)
        touch(other, MotionEvent.ACTION_DOWN)
        pass(1500)
        touch(comma, MotionEvent.ACTION_UP)
        idle()
        assertNull(panel)
        assertEquals(0, speech.questions.size + speech.opened.size)
        touch(other, MotionEvent.ACTION_UP)
        idle()
        assertNull(panel)
    }
}
