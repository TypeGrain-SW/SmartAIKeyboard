package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.Intent
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.voicePageService
import com.github.dm17ryk.smartaikeyboard.settings.voiceSize
import com.github.dm17ryk.smartaikeyboard.ui.VoicePanelView
import com.github.dm17ryk.smartaikeyboard.voice.AndroidSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.Recognizer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechError
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer
import com.github.dm17ryk.smartaikeyboard.voice.VoiceRoute
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping.State
import com.github.dm17ryk.smartaikeyboard.voice.own.FakeSpeechModels
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels
import org.junit.Before
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** The listening panel in its states, the page before the microphone's question, and Settings > Voice typing (#948). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    private val models = FakeSpeechModels()

    @Before
    fun setUp() = OwnVoice.use(models)

    @After
    fun tearDown() {
        OwnVoice.use(null)
        voicePageService = { AndroidSpeechService(it) }
    }

    @Test fun listeningEnglish() = panel("listening", "en", Look.LIGHT, State.Listening("I will be there at seven, save me a"), who = google)
    @Test fun listeningRussian() = panel("listening", "ru", Look.DARK, State.Listening("буду в семь, займи мне"), who = Recognizer.Own)
    @Test fun listeningHebrew() = panel("listening", "he", Look.RTL, State.Listening("אני אגיע בשבע, תשמרו לי"), who = google)

    // Who listens (#1222): the phone's app, one that Android does not name, one that may go online, with the largest font too.
    private val google = Recognizer.Phone("com.google.android.tts", "Google")
    private val longName = Recognizer.Phone("com.google.android.tts", "Speech Recognition & Synthesis")
    @Test fun whoDark() = panel("who_dark", "en", Look.DARK, State.Listening("see you"), who = Recognizer.Own)
    @Test fun whoRussian() = panel("who_light", "ru", Look.LIGHT, State.Listening("до встречи"), who = google)
    @Test fun whoHebrewDark() = panel("who_dark", "he", Look.RTL_DARK, State.Listening("להתראות"), who = Recognizer.Own)
    @Test fun whoUnnamed() = panel("who_unnamed", "ru", Look.LIGHT, State.Listening(""), who = Recognizer.Phone())
    @Test fun whoOnline() = panel("who_online", "en", Look.LIGHT, State.Listening(""), who = longName, online = true)
    @Test fun whoLargest() = panel("who_largest", "en", Look.LARGEST_FONT, State.Listening("see you"), who = google)
    @Test fun whoLargestRussian() = panel("who_largest", "ru", Look.LARGEST_FONT, State.Listening("до встречи"), who = google, online = true)
    @Test fun whoLargestHebrew() = panel("who_largest", "he", Look.RTL_LARGEST_FONT, State.Listening("להתראות"), who = google, online = true)
    @Test fun whoSmallPhone() = panel("who_small", "ru", Look.LIGHT, State.Listening("до встречи"), who = longName, online = true, small = true)

    // The phone's recognizer does not answer (#1222).
    private val mute = State.Failed(SpeechError.NOT_ANSWERING)
    @Test fun muteEnglish() = panel("mute", "en", Look.LIGHT, mute, ownReady = true)
    @Test fun muteRussian() = panel("mute", "ru", Look.DARK, mute, ownReady = true)
    @Test fun muteHebrew() = panel("mute", "he", Look.RTL, mute, ownReady = true)
    @Test fun muteEnglishDark() = panel("mute_dark", "en", Look.DARK, mute, ownReady = true)
    @Test fun muteRussianLight() = panel("mute_light", "ru", Look.LIGHT, mute, ownReady = true)
    @Test fun muteHebrewDark() = panel("mute_dark", "he", Look.RTL_DARK, mute, ownReady = true)
    @Test fun muteOnly() = panel("mute_only", "ru", Look.LIGHT, mute)
    @Test fun muteOffer() = panel("mute_offer", "en", Look.LIGHT, mute, offer = SpeechModel.RUSSIAN_ENGLISH_LIGHT)
    @Test fun muteLargest() = panel("mute_largest", "en", Look.LARGEST_FONT, mute, ownReady = true)
    @Test fun muteLargestRussian() = panel("mute_largest", "ru", Look.LARGEST_FONT, mute, ownReady = true)
    @Test fun muteLargestHebrew() = panel("mute_largest", "he", Look.RTL_LARGEST_FONT, mute, ownReady = true)
    @Test fun muteSmallPhone() = panel("mute_small", "ru", Look.LIGHT, mute, ownReady = true, small = true)

    // Not all that was said could be written (#1222).
    private val cut = State.Failed(SpeechError.CUT_SHORT)
    @Test fun cutEnglish() = panel("cut_short", "en", Look.LIGHT, cut)
    @Test fun cutRussian() = panel("cut_short", "ru", Look.DARK, cut)
    @Test fun cutHebrew() = panel("cut_short", "he", Look.RTL, cut)
    @Test fun cutEnglishDark() = panel("cut_short_dark", "en", Look.DARK, cut)
    @Test fun cutRussianLight() = panel("cut_short_light", "ru", Look.LIGHT, cut)
    @Test fun cutHebrewDark() = panel("cut_short_dark", "he", Look.RTL_DARK, cut)
    @Test fun cutLargest() = panel("cut_short_largest", "en", Look.LARGEST_FONT, cut)
    @Test fun cutLargestRussian() = panel("cut_short_largest", "ru", Look.LARGEST_FONT, cut)
    @Test fun cutLargestHebrew() = panel("cut_short_largest", "he", Look.RTL_LARGEST_FONT, cut)
    @Test fun writingRussian() = panel("writing", "ru", Look.LIGHT, State.Finishing("буду в семь, займи мне"), who = Recognizer.Own)

    @Test fun permission() = panel("permission", "en", Look.LIGHT, State.NeedsPermission)
    @Test fun permissionHebrew() = panel("permission", "he", Look.RTL, State.NeedsPermission)
    @Test fun nothingHeard() = panel("nothing_heard", "en", Look.LIGHT, State.Failed(SpeechError.NOTHING_HEARD))
    @Test fun noNetwork() = panel("no_network", "en", Look.DARK, State.Failed(SpeechError.NO_NETWORK))
    @Test fun noLanguage() = panel("no_language", "ru", Look.LIGHT, State.Unavailable(VoiceRoute.NoLanguage))
    @Test fun needsOnlineHebrew() = panel("needs_online", "he", Look.RTL, State.Unavailable(VoiceRoute.NeedsOnline))
    @Test fun needsOnlineLargest() = panel("needs_online_largest", "en", Look.LARGEST_FONT, State.Unavailable(VoiceRoute.NeedsOnline))
    @Test fun download() =
        panel("download", "ru", Look.LIGHT, State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "ru-RU", running = false)))
    @Test fun downloadLargest() = panel("download_largest", "ru", Look.LARGEST_FONT, language())
    @Test fun downloadAskedLargest() = panel("download_asked_largest", "en", Look.LARGEST_FONT, language(asked = true))
    @Test fun downloadAskedLargestRussian() = panel("download_asked_largest", "ru", Look.LARGEST_FONT, language(asked = true))
    @Test fun downloadingLargest() = panel("downloading_largest", "en", Look.LARGEST_FONT, language(running = true))
    @Test fun downloadingLargestRussian() = panel("downloading_largest", "ru", Look.LARGEST_FONT, language(running = true))
    @Test fun downloadAskedRussian() =
        panel("download_asked", "ru", Look.LIGHT, State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "ru-RU", running = false, asked = true)))
    @Test fun downloadAskedHebrew() =
        panel("download_asked", "he", Look.RTL, State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "he-IL", running = false, asked = true)))

    @Test fun consentEnglish() = page("consent", SettingsPage.VOICE_CONSENT, "en", Look.LIGHT)
    @Test fun consentRussian() = page("consent", SettingsPage.VOICE_CONSENT, "ru", Look.DARK)
    @Test fun consentHebrew() = page("consent", SettingsPage.VOICE_CONSENT, "he", Look.RTL)
    @Test fun settingsEnglish() = page("page", SettingsPage.VOICE, "en", Look.LIGHT)
    @Test fun settingsRussian() = page("page", SettingsPage.VOICE, "ru", Look.LIGHT)
    @Test fun settingsHebrew() = page("page", SettingsPage.VOICE, "he", Look.RTL)

    // Typegrain's own models (#999), with a catalogue as #997 will bring it.
    @Test fun ownEnglish() = ownPage("en", Look.LIGHT) {
        states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
    }
    @Test fun ownRussian() = ownPage("ru", Look.DARK) {
        states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Downloading(64_400_000, DOWNLOADS.getValue(SpeechModel.RUSSIAN_ENGLISH))
    }
    @Test fun ownHebrew() = ownPage("he", Look.RTL) { states[SpeechModel.HEBREW] = SpeechModels.State.Installed() }
    @Test fun ownLargest() = ownPage("ru", Look.LARGEST_FONT, "own_largest") {
        states[SpeechModel.HEBREW] = SpeechModels.State.Absent(SpeechModels.Problem.NO_SPACE)
    }
    @Test fun unfitEnglish() = ownPage("en", Look.LIGHT, "own_unfit") { SpeechModel.entries.forEach { unfits[it] = SpeechModels.Unfit.PROCESSOR } }
    @Test fun unfitRussian() = ownPage("ru", Look.LIGHT, "own_unfit") { unfits[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.Unfit.MEMORY }
    @Test fun unfitHebrew() = ownPage("he", Look.RTL, "own_unfit") { SpeechModel.entries.forEach { unfits[it] = SpeechModels.Unfit.MEMORY } }
    @Test fun ownLightRussian() = ownPage("ru", Look.LIGHT, "own_light") { states[SpeechModel.RUSSIAN_ENGLISH_LIGHT] = SpeechModels.State.Installed() }
    // The download itself (#997): the list not asked for yet, what it offers, and a download that broke.
    @Test fun ownListRussian() = ownPage("ru", Look.LIGHT, "own_list") {
        offers.clear()
        canCheck = true
    }
    @Test fun ownDownloadRussian() = ownPage("ru", Look.LIGHT, "own_download") { canCheck = true }
    @Test fun ownRetryRussian() = ownPage("ru", Look.LIGHT, "own_retry") {
        canCheck = true
        states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Absent(SpeechModels.Problem.NETWORK, partial = 64_400_000)
        states[SpeechModel.HEBREW] = SpeechModels.State.Absent(SpeechModels.Problem.WIFI)
    }
    @Test fun ownDownloadHebrew() = ownPage("he", Look.RTL, "own_download") { canCheck = true }
    @Test fun ownOffer() = panel("own_offer", "en", Look.LIGHT, State.Off, offer = SpeechModel.RUSSIAN_ENGLISH)
    @Test fun ownOfferHebrew() = panel("own_offer", "he", Look.RTL, State.Unavailable(VoiceRoute.NoLanguage), offer = SpeechModel.HEBREW)
    @Test fun ownOfferLargest() = panel("own_offer_largest", "ru", Look.LARGEST_FONT, State.Failed(SpeechError.NOTHING_HEARD), offer = SpeechModel.RUSSIAN_ENGLISH)

    private fun ownPage(language: String, look: Look, name: String = "own", prepare: FakeSpeechModels.() -> Unit) {
        VoicePrefs(ApplicationProvider.getApplicationContext()).ownEngine = true
        models.offers += DOWNLOADS
        models.prepare()
        page(name, SettingsPage.VOICE, language, look)
    }

    private fun language(running: Boolean = false, asked: Boolean = false) =
        State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "xx", running, asked))

    private fun screen(language: String, look: Look) {
        applyScreen(Device.PHONE, look)
        if (language == "ru") {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
    }

    private fun panel(
        name: String, language: String, look: Look, state: State, offer: SpeechModel? = null,
        who: Recognizer? = null, online: Boolean = false, ownReady: Boolean = false, small: Boolean = false,
    ) {
        screen(language, look)
        if (small) RuntimeEnvironment.setQualifiers("+w320dp-h568dp")
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            keyboard.service.speechService = { FakeSpeechService() }
            keyboard.useTool(Tool.VOICE)
            val panel = descendants(keyboard.keysContainer).filterIsInstance<VoicePanelView>().single()
            panel.show(
                state, mapOf("en" to "English", "ru" to "русский", "he" to "עברית").getValue(language), onlyHere = false, online,
                offer?.let { keyboard.service.voiceSize(it.bytes) }, who, ownReady,
            )
            idle()
            val problems = LayoutChecks.fitsWindow(keyboard.input) + LayoutChecks.clipped(keyboard.keysContainer) +
                LayoutChecks.texts(keyboard.keysContainer)
            capture(keyboard.window, "keyboard/voice/${name}_$language")
            assertEquals(emptyList<String>(), problems)
        }
    }

    private fun page(name: String, page: SettingsPage, language: String, look: Look) {
        screen(language, look)
        val app: Context = ApplicationProvider.getApplicationContext()
        FirstRunHelp.step(app).markShown()
        val speech = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)
        voicePageService = { speech }
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            speech.questions.takeLast(2).forEach {
                it(SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"), downloadable = listOf("ru-RU"))))
            }
            idle()
            capture(activity, "settings/voice/${name}_$language")
            val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
            assertEquals(emptyList<String>(), LayoutChecks.rightToLeft(scroll) + LayoutChecks.page(scroll, activity.resources.displayMetrics.density))
        }
    }

    private companion object {
        /** What the zips of tools/packs/speech_zip.py have. */
        val DOWNLOADS = mapOf(
            SpeechModel.RUSSIAN_ENGLISH to 161_000_632L,
            SpeechModel.RUSSIAN_ENGLISH_LIGHT to 35_272_195L,
            SpeechModel.HEBREW to 39_646_832L,
        )
    }
}
