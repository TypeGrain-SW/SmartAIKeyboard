package com.github.dm17ryk.smartaikeyboard.voice.own

import android.Manifest
import android.app.Application
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Own recognition in the debug build (#998): the choice, the row on the Debug page, and the real keyboard's panel over it. */
@RunWith(RobolectricTestRunner::class)
class OwnSpeechTryTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val worker = FakeWorker()
    private val loader = FakeLoader()
    private val microphone = FakeMicrophone()
    private val engine = OwnSpeech(loader, worker, answers = { it() }, memory = { OwnSpeech.Memory(6000, 2000) })
    private var keyboard: KeyboardHarness? = null

    @Before
    fun setUp() = applyScreen(Device.PHONE, Look.LIGHT)

    @After
    fun tearDown() {
        keyboard?.close()
        OwnSpeechTry.choose(app, OwnSpeechTry.Choice.OFF)
    }

    @Test
    fun `off by default, and each choice has its languages`() {
        assertEquals(OwnSpeechTry.Choice.OFF, OwnSpeechTry.choice(app))
        assertNull(OwnSpeechTry.modelFor(app, "ru-RU"))
        OwnSpeechTry.choose(app, OwnSpeechTry.Choice.RUSSIAN_ENGLISH)
        assertEquals(ModelFiles.GIGAAM, OwnSpeechTry.modelFor(app, "ru-RU")?.name)
        assertEquals(ModelFiles.GIGAAM, OwnSpeechTry.modelFor(app, "en-GB")?.name)
        assertNull(OwnSpeechTry.modelFor(app, "he-IL"))
        OwnSpeechTry.choose(app, OwnSpeechTry.Choice.RUSSIAN_ENGLISH_LIGHT)
        for (tag in listOf("ru-RU", "en-GB")) assertEquals(ModelFiles.TINY, OwnSpeechTry.modelFor(app, tag)?.name)
        assertNull(OwnSpeechTry.modelFor(app, "he-IL"))
        OwnSpeechTry.choose(app, OwnSpeechTry.Choice.HEBREW)
        for (tag in listOf("he", "he-IL", "iw-IL")) assertEquals(ModelFiles.TINY_HEBREW, OwnSpeechTry.modelFor(app, tag)?.name)
        assertNull(OwnSpeechTry.modelFor(app, "ru-RU"))
        val dir = OwnSpeechTry.modelFor(app, "he")!!.files.first().parentFile!!
        assertTrue("only from the app's private folder", dir.startsWith(app.noBackupFilesDir))
    }

    @Test
    fun `with the choice off the keyboard has the phone's recognizer itself`() {
        val phone = FakeSpeechService(SpeechSource.ON_DEVICE)
        val service = OwnSpeechTry.service(app, phone, { Hints() }, {})
        service.open(SpeechSource.ON_DEVICE)!!
        assertEquals(1, phone.opened.size)
        service.askSupport(SpeechSource.ON_DEVICE, "ru-RU") {}
        assertEquals(1, phone.questions.size)
    }

    @Test
    fun `the row on the Debug page says that the files are missing`() {
        FirstRunHelp.step(app).markShown()
        OwnSpeechTry.choose(app, OwnSpeechTry.Choice.HEBREW)
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.DEBUG.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            fun texts() = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            val end = System.nanoTime() + 30_000_000_000
            while (texts().none { "Files missing" in it } && System.nanoTime() < end) {
                Thread.sleep(5)
                idle()
            }
            assertTrue(OwnSpeechReport.TITLE.uppercase() in texts())
            for (choice in OwnSpeechTry.Choice.entries) assertTrue(choice.label in texts())
            val status = texts().single { "Files missing" in it }
            assertTrue(status, "he.tzf" in status && "It cannot run" in status)
        }
    }

    // ------------------------------------------------------------------ the keyboard

    private fun openKeyboard(): KeyboardHarness {
        OwnSpeechTry.choose(app, OwnSpeechTry.Choice.RUSSIAN_ENGLISH)
        val made = KeyboardHarness(Look.LIGHT)
        keyboard = made
        made.start("en")
        val phone = FakeSpeechService(SpeechSource.ON_DEVICE)
        val modelFor = { _: String -> model(folder.root, OwnModel.Kind.AFTER_PAUSE) }
        made.service.speechService = {
            OwnSpeechService(phone, modelFor, { listOf("ru", "en", "he") }) { OwnRecognition(engine, microphone, modelFor) { Hints() } }
        }
        return made
    }

    private fun allow() {
        VoicePrefs(app).ownDisclosureAccepted = true
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    @Test
    fun `without the consent or the permission the microphone is not touched`() {
        val keyboard = openKeyboard()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        VoicePrefs(app).disclosureAccepted = true // a yes to the phone's recognizer is none to this one
        keyboard.useTool(Tool.VOICE)
        assertEquals(VoiceTyping.State.NeedsPermission, keyboard.service.voice.state)
        keyboard.useTool(Tool.VOICE)
        VoicePrefs(app).ownDisclosureAccepted = true
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        keyboard.useTool(Tool.VOICE)
        assertEquals(VoiceTyping.State.NeedsPermission, keyboard.service.voice.state)
        assertEquals(0, microphone.opens)
    }

    @Test
    fun `it listens only while the panel is open and the keyboard is seen`() {
        val keyboard = openKeyboard()
        allow()
        assertFalse(microphone.isOpen)
        for (leave in listOf<() -> Unit>(
            { keyboard.useTool(Tool.VOICE) },
            { keyboard.useTool(Tool.EDIT) },
            { keyboard.service.onWindowHidden() },
            { keyboard.service.onFinishInputView(false) },
        )) {
            keyboard.useTool(Tool.VOICE)
            if (!microphone.isOpen) keyboard.useTool(Tool.VOICE) // the panel was still there: that closed it
            idle()
            assertTrue(microphone.isOpen)
            microphone.say(Sound.speech(1000), Sound.silence(1000))
            leave()
            assertFalse("closed at once", microphone.isOpen)
            worker.run()
            idle()
            assertEquals(VoiceTyping.State.Off, keyboard.service.voice.state)
        }
    }

    @Test
    fun `the permission taken away between two pieces ends it`() {
        val keyboard = openKeyboard()
        allow()
        keyboard.useTool(Tool.VOICE)
        idle()
        assertTrue(microphone.isOpen)
        microphone.say(Sound.speech(1000), Sound.silence(1000))
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        worker.run()
        idle()
        assertFalse(microphone.isOpen)
        assertNotNull(keyboard.service.voice.state)
    }

    // ------------------------------------------------------------------ the report

    @Test
    fun `the report has numbers and reasons only`() {
        val run = RunNumbers("m", "ended", 5, 900, 4000, 800, 600, 650, 200, 640)
        val text = OwnSpeechReport.text(ModelFiles.Found(emptyList(), emptyList()), null, run, 210)
        for (part in listOf("all there and right", "It can run", "loaded in 900 ms", "4.0 s of sound", "0.20 s of work per second",
            "200 MB before, 640 MB after", "takes 210 MB now", "text after a pause")) assertTrue("$part in $text", part in text)
        for (way in listOf("live", "slow")) assertTrue("live text" in OwnSpeechReport.text(ModelFiles.Found(emptyList(), emptyList()), null, run.copy(way = way), null))
        for (why in Refusal.entries) assertTrue(OwnSpeechReport.reason(why).isNotEmpty())
        val logged = OwnSpeechReport.fields(run)
        assertTrue(logged.all { (_, value) -> value is Number || value in setOf("own_run", "m", "ended", "pause") })
    }
}
