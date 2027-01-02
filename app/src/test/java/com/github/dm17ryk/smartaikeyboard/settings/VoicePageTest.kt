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
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.voice.AndroidSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.own.FakeSpeechModels
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.github.dm17ryk.smartaikeyboard.voice.own.ModelFiles
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.Problem
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.State
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.Unfit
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** Settings > Voice typing and the page before the microphone's question (#948). */
@RunWith(RobolectricTestRunner::class)
class VoicePageTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val prefs = VoicePrefs(app)
    private val speech = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)

    private val models = FakeSpeechModels()

    @Before
    fun setUp() {
        OwnVoice.use(models)
        FirstRunHelp.step(app).markShown()
        voicePageService = { speech }
    }

    @After
    fun tearDown() {
        voicePageService = { AndroidSpeechService(it) }
        OwnVoice.use(null)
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
    fun `the microphone above the keys is on, and the switch keeps what is chosen`() {
        assertTrue(TypingPrefs(app).micAboveKeys)
        val page = open(SettingsPage.VOICE)
        val switch = descendants(page.window.decorView).filterIsInstance<CompoundButton>()
            .first { it.text.toString() == app.getString(R.string.voice_above_keys) }
        assertTrue(switch.isChecked)
        switch.performClick()
        idle()
        assertFalse(TypingPrefs(app).micAboveKeys)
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
        speech.questions.last()(SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"), downloadable = listOf("ru-RU"))))
        idle()
        assertEquals("the default service may go online: it is not even asked", setOf(SpeechSource.ON_DEVICE), speech.asked.toSet())
        val rows = page.texts().map { it.text.toString() }.toList()
        fun row(name: String, state: Int) = app.getString(R.string.voice_lang_row, name, app.getString(state))
        assertTrue(rows.toString(), row("English", R.string.voice_lang_ready) in rows)
        assertTrue(row("Russian", R.string.voice_lang_download) in rows)
        assertTrue(row("Hebrew", R.string.voice_lang_online_maybe) in rows)
    }

    @Test
    fun `once the user allows going online the default service is asked too`() {
        prefs.onlyOnPhone = false
        val page = open(SettingsPage.VOICE)
        val asked = speech.questions.takeLast(2)
        assertEquals(SpeechSource.entries, speech.asked.takeLast(2))
        asked[0](SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"))))
        asked[1](SupportAnswer.Languages(SpeechLanguages(online = listOf("he-IL"))))
        idle()
        assertTrue(app.getString(R.string.voice_lang_row, "Hebrew", app.getString(R.string.voice_lang_online)) in page.shown())
    }

    @Test
    fun `each engine has its own text and its own yes`() {
        models.states[SpeechModel.RUSSIAN_ENGLISH] = State.Installed()
        for (own in listOf(false, true)) {
            prefs.ownEngine = own
            val page = open(SettingsPage.VOICE_CONSENT)
            val shown = page.shown()
            assertEquals(own, text(R.string.voice_consent_own) in shown)
            assertEquals(!own, text(R.string.voice_consent_phone) in shown)
            assertFalse(prefs.agreed(own))
            page.tap(R.string.voice_consent_agree)
            assertTrue(prefs.agreed(own))
            assertEquals("only to this one", own, prefs.ownDisclosureAccepted)
        }
        open(SettingsPage.VOICE).let { page ->
            shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
            page.engines()[0].performClick()
            page.tap(R.string.voice_microphone_stop)
            assertFalse(prefs.disclosureAccepted || prefs.ownDisclosureAccepted)
        }
    }

    @Test
    fun `with a yes to one engine voice typing can be turned off, and what the other one lacks is said`() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        models.states[SpeechModel.HEBREW] = State.Installed()
        for (own in listOf(true, false)) {
            prefs.ownEngine = own
            prefs.ownDisclosureAccepted = !own
            prefs.disclosureAccepted = own // the phone listens to English all the while
            val lacks = text(R.string.voice_engine_not_set_up, text(if (own) R.string.voice_engine_own else R.string.voice_engine_phone))
            val page = open(SettingsPage.VOICE)
            assertTrue(page.shown().toString(), text(R.string.voice_microphone_on) in page.shown() && lacks in page.shown())
            assertTrue(text(R.string.voice_allow) in page.shown())
            page.tap(R.string.voice_microphone_stop)
            assertFalse(prefs.disclosureAccepted || prefs.ownDisclosureAccepted)
            assertTrue(text(R.string.voice_microphone_off) in page.shown())
            assertFalse(lacks in page.shown())
            prefs.disclosureAccepted = true
            prefs.ownDisclosureAccepted = true
            assertFalse("both agreed to", lacks in open(SettingsPage.VOICE).shown())
        }
    }

    @Test
    fun `the page that the keyboard opens is about the engine that is to listen there`() {
        prefs.ownEngine = true
        models.states[SpeechModel.HEBREW] = State.Installed()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.VOICE_CONSENT.name)
            .putExtra(SettingsActivity.EXTRA_OWN_VOICE, false) // an English keyboard, and the model is for Hebrew
        val page = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get().also { idle() }
        assertTrue(text(R.string.voice_consent_phone) in page.shown())
        assertTrue("Android will not ask again", text(R.string.voice_consent_change) in page.shown())
        assertFalse(text(R.string.voice_consent_after) in page.shown())
    }

    @Test
    fun `an installed model with a newer version offers the update`() {
        models.states[SpeechModel.HEBREW] = State.Installed()
        fun updates(page: SettingsActivity) = page.texts().filter { plain(it.text.toString()) == "Update · 72 MB" }.toList()
        assertTrue(updates(open(SettingsPage.VOICE)).isEmpty())
        models.updates[SpeechModel.HEBREW] = 72_000_000
        val page = open(SettingsPage.VOICE)
        updates(page).single().performClick()
        assertEquals(listOf("download HEBREW"), models.calls)
        prefs.ownEngine = true
        models.set(SpeechModel.HEBREW, State.Downloading(0, 72_000_000, isUpdate = true))
        assertTrue("the version before goes on working", OwnVoice.listensTo(app, "he"))
        models.updates.clear()
        models.set(SpeechModel.HEBREW, State.Installed(Problem.NETWORK))
        assertTrue(text(R.string.language_packs_network) in page.shown())
    }

    private fun SettingsActivity.engines() = descendants(window.decorView).filterIsInstance<RadioButton>().toList()
    private fun SettingsActivity.shown() = texts().map { it.text.toString() }.toList()
    /** [text] without the marks that keep a size in its order. */
    private fun plain(text: String) = text.replace(Regex("[\\u200e\\u200f\\u202a-\\u202e]"), "")
    private fun isDownload(text: String) = text.startsWith("Download (")
    private fun text(id: Int, vararg values: Any) = app.getString(id, *values)

    @Test
    fun `without a catalogue own recognition is shown, cannot be chosen, and has no Download`() {
        val page = open(SettingsPage.VOICE)
        assertEquals(listOf(true, false), page.engines().map { it.isChecked })
        assertEquals(listOf(true, false), page.engines().map { it.isEnabled })
        val shown = page.shown()
        assertTrue(shown.toString(), text(R.string.voice_own_not_yet) in shown)
        for (name in listOf(R.string.voice_model_ru_en, R.string.voice_model_ru_en_light, R.string.voice_model_he)) assertTrue(text(name) in shown)
        assertTrue(text(R.string.voice_model_will_take, app.size(SpeechModel.HEBREW.bytes)) in shown)
        assertFalse(shown.any(::isDownload))
    }

    @Test
    fun `a model that a catalogue has can be downloaded, stopped and tried again`() {
        models.offers[SpeechModel.HEBREW] = 72_000_000
        val page = open(SettingsPage.VOICE)
        assertTrue(page.engines().all { it.isEnabled })
        assertTrue("the others say it themselves", text(R.string.voice_model_not_yet) in page.shown())
        assertTrue("the room, not the download", text(R.string.voice_model_will_take, app.size(SpeechModel.HEBREW.bytes)) in page.shown())
        page.texts().first { it.text.toString() == text(R.string.voice_model_download, app.size(72_000_000)) }.performClick()
        idle()
        models.set(SpeechModel.HEBREW, State.Downloading(0, 72_000_000))
        assertTrue(text(R.string.packs_downloading) in page.shown())
        models.set(SpeechModel.HEBREW, State.Downloading(36_000_000, 72_000_000))
        assertTrue(page.shown().toString(), text(R.string.downloads_figures, app.size(36_000_000), app.size(72_000_000), 50) in page.shown())
        page.tap(R.string.common_cancel)
        models.set(SpeechModel.HEBREW, State.Absent(Problem.NETWORK))
        assertTrue(text(R.string.language_packs_network) in page.shown())
        page.tap(R.string.downloads_retry)
        assertEquals(listOf("download HEBREW", "cancel HEBREW", "download HEBREW"), models.calls)
        // The app was closed in the middle: what is here is said, and the button goes on with it.
        models.set(SpeechModel.HEBREW, State.Absent(partial = 36_000_000))
        assertTrue(page.shown().toString(), text(R.string.downloads_figures, app.size(36_000_000), app.size(72_000_000), 50) in page.shown())
        page.tap(R.string.downloads_resume)
        assertEquals(4, models.calls.size)
    }

    @Test
    fun `too little room says how much is missing, in each language`() {
        models.offers[SpeechModel.HEBREW] = 72_000_000
        models.states[SpeechModel.HEBREW] = State.Absent(Problem.NO_SPACE, missing = 119_100_000)
        for ((locale, says) in listOf("en" to "120 MB more is needed", "ru" to "не хватает 120 МБ", "iw" to "חסרים 120 MB")) {
            RuntimeEnvironment.setQualifiers("+$locale")
            val shown = open(SettingsPage.VOICE).shown().map(::plain)
            assertTrue("$locale: $shown", shown.any { says in it })
        }
        RuntimeEnvironment.setQualifiers("+en")
        assertTrue(app.noRoom(1), "1 MB more" in plain(app.noRoom(1)))
        // Where the room is not known, the file could not be written.
        models.states[SpeechModel.HEBREW] = State.Absent(Problem.NO_SPACE)
        assertTrue(text(R.string.language_packs_space) in open(SettingsPage.VOICE).shown())
    }

    @Test
    fun `a list that does not load says so in plain words, with a button to ask again`() {
        models.canCheck = true
        models.listProblem = Problem.UNAVAILABLE
        val page = open(SettingsPage.VOICE)
        assertTrue(page.shown().toString(), text(R.string.voice_models_unavailable) in page.shown())
        page.tap(R.string.downloads_retry)
        assertEquals(listOf("check"), models.calls)
    }

    @Test
    fun `own recognition is used only once chosen, and only for the languages of its models`() {
        models.states[SpeechModel.RUSSIAN_ENGLISH] = State.Installed()
        val page = open(SettingsPage.VOICE)
        assertFalse("the phone's own is the default", page.engines()[1].isChecked || OwnVoice.listensTo(app, "ru"))
        page.engines()[1].performClick()
        idle()
        assertEquals(listOf(false, true), page.engines().map { it.isChecked })
        assertEquals(listOf(true, true, false), listOf("ru", "en-US", "he").map { OwnVoice.listensTo(app, it) })
        speech.questions.takeLast(2).forEach { it(SupportAnswer.Languages(SpeechLanguages())) }
        idle()
        val own = text(R.string.voice_lang_own)
        assertTrue(page.shown().toString(), text(R.string.voice_lang_row, "Russian", own) in page.shown())
        assertFalse(text(R.string.voice_lang_row, "Hebrew", own) in page.shown())
        assertTrue("it changes nothing about staying on the phone", prefs.onlyOnPhone)
        page.engines()[0].performClick()
        assertFalse(OwnVoice.listensTo(app, "ru"))
    }

    @Test
    fun `of two models for a language the more accurate one is used, else the light one`() {
        prefs.ownEngine = true
        models.offers[SpeechModel.RUSSIAN_ENGLISH] = 248_000_000
        models.offers[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = 40_000_000
        assertEquals(248_000_000L, OwnVoice.offerFor(app, "ru"))
        models.states[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = State.Installed()
        assertEquals(ModelFiles.TINY, OwnVoice.modelFor(app, "ru-RU")?.name)
        assertEquals("one is enough", null, OwnVoice.offerFor(app, "ru"))
        models.states[SpeechModel.RUSSIAN_ENGLISH] = State.Installed()
        assertEquals(ModelFiles.GIGAAM, OwnVoice.modelFor(app, "ru-RU")?.name)
        models.unfits[SpeechModel.RUSSIAN_ENGLISH] = Unfit.MEMORY
        assertEquals(ModelFiles.TINY, OwnVoice.modelFor(app, "en-US")?.name)
        models.states[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = State.Absent()
        assertEquals("the one that fits", 40_000_000L, OwnVoice.offerFor(app, "en"))
    }

    /** The language comes from a pack (#945), its model is the light one (#1001). */
    @Test
    fun `a Ukrainian keyboard has the light model, also beside the more accurate one, and its own row`() {
        prefs.ownEngine = true
        models.offers[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = 40_000_000
        models.states[SpeechModel.RUSSIAN_ENGLISH] = State.Installed()
        for (tag in listOf("uk", "uk-UA")) {
            assertEquals(40_000_000L, OwnVoice.offerFor(app, tag))
            assertFalse("the more accurate one does not know it", OwnVoice.listensTo(app, tag))
        }
        models.states[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = State.Installed()
        for (tag in listOf("uk", "uk-UA")) assertEquals(ModelFiles.TINY, OwnVoice.modelFor(app, tag)?.name)
        assertEquals(ModelFiles.GIGAAM, OwnVoice.modelFor(app, "ru")?.name)
        TestPacks.install(app, "uk")
        try {
            val languages = KeyboardLanguages(app)
            val names = listOf("en" to "Ukrainian", "ru" to "Украинский", "iw" to "אוקראינית")
            assertFalse("only what is on", open(SettingsPage.VOICE).shown().any { "Ukrainian:" in it })
            assertTrue(languages.setOn("uk", true))
            for ((locale, name) in names) {
                RuntimeEnvironment.setQualifiers("+$locale")
                val page = open(SettingsPage.VOICE)
                speech.questions.last()(SupportAnswer.Languages(SpeechLanguages()))
                idle()
                assertTrue("$locale: ${page.shown()}", text(R.string.voice_lang_row, name, text(R.string.voice_lang_own)) in page.shown())
            }
        } finally {
            RuntimeEnvironment.setQualifiers("+en")
            TestPacks.clear(app)
        }
    }

    @Test
    fun `a model is removed after a question, and its languages go back to the phone's recognizer`() {
        prefs.ownEngine = true
        models.states[SpeechModel.HEBREW] = State.Installed()
        val page = open(SettingsPage.VOICE)
        assertTrue(text(R.string.voice_model_takes, app.size(SpeechModel.HEBREW.bytes)) in page.shown())
        page.tap(R.string.language_packs_remove)
        assertEquals(emptyList<String>(), models.calls)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(listOf("remove HEBREW"), models.calls)
        models.set(SpeechModel.HEBREW, State.Removing)
        assertTrue(text(R.string.voice_model_removing) in page.shown())
        models.set(SpeechModel.HEBREW, State.Absent())
        assertEquals(listOf(true, false), page.engines().map { it.isChecked })
        assertFalse(OwnVoice.listensTo(app, "he"))
    }

    @Test
    fun `a phone that cannot run it is told why`() {
        SpeechModel.entries.forEach { models.unfits[it] = Unfit.PROCESSOR; models.offers[it] = it.bytes }
        val processor = open(SettingsPage.VOICE)
        assertEquals(listOf(true, false), processor.engines().map { it.isEnabled })
        assertTrue(text(R.string.voice_own_unfit) in processor.shown())
        assertEquals(3, processor.shown().count { it == text(R.string.voice_model_processor) })
        assertFalse(processor.shown().any(::isDownload))
        SpeechModel.entries.forEach { models.unfits[it] = Unfit.VERSION }
        val version = open(SettingsPage.VOICE)
        assertEquals(3, version.shown().count { it == text(R.string.voice_model_version) })
        assertFalse(text(R.string.voice_model_processor) in version.shown())
        models.unfits.clear()
        models.unfits[SpeechModel.RUSSIAN_ENGLISH] = Unfit.MEMORY
        val memory = open(SettingsPage.VOICE)
        assertEquals("the light ones run on it", listOf(true, true), memory.engines().map { it.isEnabled })
        assertTrue(text(R.string.voice_model_memory, "4 GB") in memory.shown())
        assertEquals(2, memory.shown().count(::isDownload))
    }
}
