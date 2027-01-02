package com.github.dm17ryk.smartaikeyboard.ime

import android.Manifest
import android.app.Application
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.VoicePanelView
import com.github.dm17ryk.smartaikeyboard.voice.FakeRecognition
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.SpeechErrors
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoiceRoute
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping
import com.github.dm17ryk.smartaikeyboard.voice.own.FakeSpeechModels
import com.github.dm17ryk.smartaikeyboard.voice.own.Hints
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * Dictated text in a real field, through the real keyboard (#947): the recognizer is a fake, the editor an
 * EditText whose selection reports the test hands over, in time or late.
 */
@RunWith(RobolectricTestRunner::class)
class DictationServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val speech = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)
    private val phone: FakeRecognition get() = speech.recognition
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText

    private data class Report(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

    private val due = ArrayDeque<Report>()
    private var last = Report(0, 0, -1, -1)
    private var reported = 0 to 0

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        VoicePrefs(app).disclosureAccepted = true
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        service.speechService = { speech }
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        open(TEXT)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        pause(1000)
    }

    @After
    fun tearDown() {
        DebugLog.paused = false
        keyboard.close()
    }

    @Test
    fun `each segment is one step of Undo`() {
        listen()
        say("Hello world.")
        say("this is the second one.")
        assertEquals("Hello world. This is the second one.", text())
        call("undoTap")
        pause(1000)
        assertEquals("Hello world.", text())
        call("undoTap")
        pause(1000)
        assertEquals("", text())
        call("redoTap")
        pause(1000)
        assertEquals("Hello world.", text())
    }

    @Test
    fun `segments whose reports come late stay in order, each a step of its own`() {
        prefill("Well.", 5)
        listen()
        phone.listener.onFinal("One two.") // its report waits
        idle()
        phone.listener.onReady()
        phone.listener.onFinal("Three.")
        idle()
        assertEquals("Well. One two. Three.", text())
        pause(1000)
        call("undoTap")
        pause(1000)
        assertEquals("Well. One two.", text())
    }

    @Test
    fun `the words are not corrected, by a Space after them either`() {
        listen()
        say("Teh recieve wierd")
        assertEquals("Teh recieve wierd", text())
        voice().cancel()
        key(' ')
        pause(1000)
        assertEquals("Teh recieve wierd ", text())
    }

    @Test
    fun `a word being typed stays, the segment comes after it`() {
        type("we")
        listen()
        say("Go home.")
        assertEquals("We go home.", text().replaceFirstChar(Char::titlecase))
    }

    @Test
    fun `in the middle of a text, and in place of a selection`() {
        prefill("I want home", "I want ".length)
        listen()
        say("To go.")
        assertEquals("I want to go home", text())
        select("I want ".length, "I want to go".length)
        say("My")
        assertEquals("I want my home", text())
        call("undoTap")
        pause(1000)
        assertEquals("I want to go home", text())
    }

    @Test
    fun `nothing is learned from it`() {
        listen()
        say("Marvelous weather.")
        voice().cancel()
        val model = (field("correctors") as CorrectorRepository).get("en")!!.personal!!
        service.onFinishInput()
        idle()
        assertEquals(0.0, model.wordCount("weather"), 0.0)
        assertEquals(0.0, model.wordCount("marvelous"), 0.0)
    }

    @Test
    fun `nor from a dictated word edited by hand`() {
        listen()
        say("we saw the cat")
        voice().cancel()
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        pause(1000)
        type("r today ")
        assertEquals("We saw the car today ", text())
        val model = (field("correctors") as CorrectorRepository).get("en")!!.personal!!
        val before = model.wordCount("car") to model.wordCount("today")
        service.onFinishInput()
        idle()
        assertEquals(before.first, model.wordCount("car"), 0.0)
        assertEquals(before.second + 1, model.wordCount("today"), 0.0) // typed
    }

    @Test
    fun `nor when Undo and Redo came between`() {
        listen()
        say("we saw the cat")
        voice().cancel()
        call("undoTap")
        pause(1000)
        assertEquals("", text())
        call("redoTap")
        pause(1000)
        assertEquals("We saw the cat", text())
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        pause(1000)
        type("r today ")
        assertEquals("We saw the car today ", text())
        val model = (field("correctors") as CorrectorRepository).get("en")!!.personal!!
        val before = model.wordCount("car") to model.wordCount("today")
        service.onFinishInput()
        idle()
        assertEquals(before.first, model.wordCount("car"), 0.0)
        assertEquals(before.second + 1, model.wordCount("today"), 0.0) // typed
    }

    @Test
    fun `the same field restarted as a private one ends listening that may go online`() {
        VoicePrefs(app).onlyOnPhone = false
        voice().start()
        speech.questions.toList().forEach { it(SupportAnswer.Languages(SpeechLanguages())) }
        assertEquals(SpeechSource.DEFAULT, phone.source)
        phone.listener.onReady()
        open(TEXT, restarting = true)
        assertTrue(voice().state is VoiceTyping.State.Listening)
        open(TEXT, restarting = true, imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertEquals("close", phone.calls.last())
        assertEquals(VoiceTyping.State.Off, voice().state)
    }

    @Test
    fun `another field ends it, and its words go nowhere`() {
        listen()
        phone.listener.onPartial("for the first field")
        open(TEXT, id = 2)
        assertEquals(VoiceTyping.State.Off, voice().state)
        phone.listener.onFinal("For the first field.")
        pause(5000)
        assertEquals("", text())
        assertEquals("close", phone.calls.last())
    }

    @Test
    fun `the same field restarted goes on listening`() {
        listen()
        say("One.")
        open(TEXT, restarting = true)
        assertTrue(voice().state is VoiceTyping.State.Listening)
        say("Two.")
        assertEquals("One. Two.", text())
    }

    @Test
    fun `the keyboard out of sight never listens`() {
        listen()
        service.onFinishInputView(false)
        assertEquals("close", phone.calls.last())
        listen()
        service.onWindowHidden()
        assertEquals("close", phone.calls.last())
    }

    @Test
    fun `never in a password field`() {
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        voice().start()
        assertFalse(voice().offered)
        assertEquals(VoiceTyping.State.Off, voice().state)
        assertEquals(0, speech.questions.size + speech.opened.size)
        assertEquals(false, call("insertDictated", "secret"))
        assertEquals("", text())
    }

    @Test
    fun `incognito ends listening that may go online`() {
        VoicePrefs(app).onlyOnPhone = false
        voice().start()
        speech.questions.toList().forEach { it(SupportAnswer.Languages(SpeechLanguages())) }
        assertEquals(SpeechSource.DEFAULT, phone.source)
        phone.listener.onReady()
        TypingPrefs(app).incognito = true
        idle()
        assertEquals(VoiceTyping.State.Off, voice().state)
        assertEquals("close", phone.calls.last())
    }

    @Test
    fun `incognito switched on while the phone is asked keeps the audio on the phone`() {
        VoicePrefs(app).onlyOnPhone = false
        voice().start()
        assertEquals(2, speech.questions.size)
        TypingPrefs(app).incognito = true
        idle()
        speech.questions.toList().forEach { it(SupportAnswer.Languages(SpeechLanguages())) }
        pause(60_000)
        assertEquals(0, speech.opened.size)
        assertEquals(VoiceTyping.State.Unavailable(VoiceRoute.NeedsOnline), voice().state)
    }

    @Test
    fun `without the consent the permission for My sounds is not enough`() {
        VoicePrefs(app).disclosureAccepted = false
        voice().start()
        assertEquals(VoiceTyping.State.NeedsPermission, voice().state)
        assertEquals(0, speech.opened.size)
    }

    @Test
    fun `a field with dictated text is logged no more, the next one is`() {
        assertFalse(DebugLog.paused)
        listen()
        say("Quite private.")
        assertTrue(DebugLog.paused)
        open(TEXT, restarting = true)
        assertTrue(DebugLog.paused)
        open(TEXT, id = 3)
        assertFalse(DebugLog.paused)
    }

    // ------------------------------------------------------------------ helpers

    /** As with a paste (#1006): dictated letters are not the ones touched where a word stood before. */
    @Test
    fun `dictated where a deleted word stood it gets no touches of that word`() {
        type("go ") // a field left empty forgets the word by itself
        for (c in "cat") {
            call("timedKey", DynamicKeyboardView.KeyEvent(text = c.toString(), touch = Touch(0.2f, 0f)))
            pause(100)
        }
        key(' ')
        repeat(4) { delete() }
        assertEquals("go ", text().lowercase())
        listen()
        say("cart")
        voice().cancel()
        assertEquals("go cart", text().lowercase())
        key('s')
        val session = field("session") as AutocorrectSession
        assertEquals("carts", session.currentWord.lowercase())
        assertEquals(List<Touch?>(5) { null }, session.currentTouches())
    }

    /**
     * A word typed again in place of its correction stays (#1230); said text in between ends that, also when the app
     * restarted the field while the correction was being deleted.
     */
    @Test
    fun `a word typed after dictated text is not one typed again in place of its correction`() {
        fun typeAgain(restarts: Boolean, says: Boolean): String {
            (field("session") as AutocorrectSession).fieldOf(null) // another app: nothing of the round before holds
            open(TEXT, id = if (says) 5 else 6)
            type("we teh x") // a field left empty is a sent message, and that ends it by itself
            assertEquals("we the x", text().lowercase())
            repeat(5) { delete() }
            assertEquals("we ", text().lowercase())
            if (restarts) open(TEXT, id = if (says) 5 else 6, restarting = true)
            if (says) {
                listen()
                say("go")
                voice().cancel()
                repeat(2) { delete() } // the same place again
                assertEquals("we ", text().lowercase())
            }
            type("teh ")
            return text().lowercase()
        }
        for (restarts in listOf(false, true)) {
            assertEquals("said, restarted: $restarts", "we the ", typeAgain(restarts, says = true))
            assertEquals("not said, restarted: $restarts", "we teh ", typeAgain(restarts, says = false))
        }
    }

    /** What a word would be on another language's keys (#982) is asked only of typed letters. */
    @Test
    fun `a dictated word is not read as typed on the wrong letters`() {
        letters("ru") // its list is used once: an offer looks in it
        letters("en")
        type("ghbdtn")
        assertEquals("typed", "привет", otherLetters()?.lowercase())
        open(TEXT)
        letters("en")
        listen()
        say("ghbdtn")
        voice().cancel()
        delete()
        type("n")
        assertEquals("ghbdtn", (field("session") as AutocorrectSession).currentWord.lowercase())
        assertEquals("dictated", null, otherLetters())
        key(' ')
        assertEquals("dictated, after Space", null, otherLetters())
    }

    private fun delete() {
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        pause(1000)
    }

    private fun letters(lang: String) {
        repeat(3) { if (call("currentLangCode") != lang) call("switchLang", 1) }
        assertEquals(lang, call("currentLangCode"))
        idleUntil("the $lang dictionary") { (field("correctors") as CorrectorRepository).get(lang) != null }
        idle()
    }

    /** The word of another language's letters that the strip offers, once its thread has answered. */
    private fun otherLetters(): String? {
        (field("suggestionWorker") as java.util.concurrent.ExecutorService).submit {}.get()
        idle()
        val items = SuggestionStripView::class.java.getDeclaredField("lastItems").apply { isAccessible = true }.get(keyboard.strip) as List<*>
        return items.map { it as SuggestionStripView.Item }.firstOrNull { it.letters != null }?.text
    }

    // ------------------------------------------------------------------ the panel and the keyboard around a dictation (the third review of #1222)

    /** The panel in place of the keys, listening. */
    private fun dictate() {
        keyboard.useTool(Tool.VOICE)
        if (speech.opened.isEmpty()) speech.questions.last()(SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"))))
        phone.listener.onReady()
        idle()
    }

    /** Typed by voice in an empty field: the button that opened the panel closes it, and the phrase stays (#1281). */
    @Test
    fun `a second tap on the microphone above the keys closes the panel and keeps what was said`() {
        val button = keyboard.toolbar.undoButton
        pause(1000)
        button.performClick()
        speech.questions.last()(SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"))))
        phone.listener.onReady()
        idle()
        say("One two.")
        val said = field.text.toString()
        assertTrue(said, "One two." in said)
        assertEquals(app.getString(R.string.tool_voice), button.contentDescription)
        button.performClick()
        pause(1000)
        assertTrue("the panel", panel() == null)
        assertEquals(said, field.text.toString())
        assertEquals(app.getString(R.string.toolbar_undo_desc), button.contentDescription)
    }

    /** The phone's theme changes during that dictation: the microphone is still the one that closes the panel (#1281). */
    @Test
    fun `in a new input view the microphone above the keys stays, and a tap keeps what was said`() {
        pause(1000)
        bar().undoButton.performClick()
        speech.questions.last()(SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"))))
        phone.listener.onReady()
        idle()
        say("One two.")
        val said = field.text.toString()
        val old = bar()
        val info = service.currentInputEditorInfo
        service.onStartInput(info, true)
        service.setInputView(service.onCreateInputView())
        service.onStartInputView(info, false)
        idle()
        assertTrue("a new bar", bar() !== old)
        assertTrue("the panel", panel() != null)
        assertEquals(app.getString(R.string.tool_voice), bar().undoButton.contentDescription)
        pause(1000)
        bar().undoButton.performClick()
        pause(1000)
        assertTrue("no panel", panel() == null)
        assertEquals(said, field.text.toString())
        assertEquals(app.getString(R.string.toolbar_undo_desc), bar().undoButton.contentDescription)
    }

    /** The bar of the input view shown now. */
    private fun bar() = service.javaClass.getDeclaredField("toolbar").apply { isAccessible = true }.get(service) as ToolbarView

    private fun views(root: View?): List<View> = root?.let { descendants(it).toList() }.orEmpty()

    private fun panel(): VoicePanelView? = views(field("inputRoot") as View?).filterIsInstance<VoicePanelView>().firstOrNull()

    private fun closePanel() {
        views(panel()).first { it.id == R.id.abc }.performClick()
        idle()
    }

    private fun stopAndClose() {
        dictate()
        voice().stop()
        closePanel()
    }

    private fun words(text: String) {
        phone.listener.onFinal(text)
        pause(1000)
    }

    private fun saysMissing() = views(keyboard.toolbar).filterIsInstance<TextView>()
        .any { it.text.toString() == app.getString(R.string.voice_cut_short) }

    private fun assertGoesOn() {
        assertTrue("${voice().state}", voice().state is VoiceTyping.State.Listening)
        assertTrue("the panel", panel() != null)
        assertFalse(phone.calls.toString(), "cancel" in phone.calls || "close" in phone.calls)
    }

    /** As the Next and the Done field of a form, both empty, in an app that draws all its fields in one view (the review of #1242). */
    @Test
    fun `a restart with another action is another field to voice typing, and the keys show the action afterwards`() {
        for (isStopped in listOf(false, true)) {
            val id = if (isStopped) 8 else 9
            open(TEXT, id, imeOptions = EditorInfo.IME_ACTION_NEXT)
            dictate()
            phone.listener.onPartial("two")
            open(TEXT, id, restarting = true, imeOptions = EditorInfo.IME_ACTION_NEXT)
            assertGoesOn()
            if (isStopped) voice().stop()
            val listener = phone.listener
            open(TEXT, id, restarting = true, imeOptions = EditorInfo.IME_ACTION_DONE)
            assertEquals("stopped: $isStopped", VoiceTyping.State.Off, voice().state)
            assertEquals("the last words were to come: $isStopped", isStopped, saysMissing())
            listener.onFinal("Two.")
            pause(5000)
            assertEquals("", text())
            closePanelIfOpen()
            assertEquals(EditorInfo.IME_ACTION_DONE, keyboard.keyboardView.enterAction)
        }
    }

    @Test
    fun `a model that arrives while the phone's recognizer listens does not end it`() {
        val models = FakeSpeechModels()
        OwnVoice.use(models)
        try {
            dictate()
            models.states[SpeechModel.RUSSIAN_ENGLISH] = SpeechModels.State.Installed()
            VoicePrefs(app).ownEngine = true // as the end of the download sets it
            words("One.")
            phone.listener.onReady()
            assertGoesOn()
            open(TEXT, restarting = true)
            assertGoesOn()
            voice().start()
            assertEquals("its own yes is asked for at the next tap", VoiceTyping.State.NeedsPermission, voice().state)
        } finally {
            OwnVoice.use(null)
        }
    }

    @Test
    fun `a field whose text was not read in time is not another one`() {
        prefill("Well.", 5)
        dictate()
        isSilent = true
        open(TEXT, restarting = true)
        assertGoesOn()
        isSilent = false
    }

    @Test
    fun `a new input view, as when the phone is turned, shows the panel again and listens on`() {
        dictate()
        val info = service.currentInputEditorInfo
        service.onStartInput(info, true)
        service.setInputView(service.onCreateInputView())
        service.onStartInputView(info, false)
        idle()
        assertGoesOn()
    }

    @Test
    fun `another field ends the dictation`() {
        dictate()
        open(TEXT, id = 2)
        assertEquals(VoiceTyping.State.Off, voice().state)
        assertTrue("no panel", panel() == null)
    }

    @Test
    fun `closing the panel after Stop still writes the last words`() {
        stopAndClose()
        assertTrue("no panel", panel() == null)
        words("Last words.")
        assertEquals("Last words.", text())
        assertFalse(saysMissing())
    }

    @Test
    fun `a new input view after the panel closed still writes the last words`() {
        stopAndClose()
        val info = service.currentInputEditorInfo
        service.onStartInput(info, true)
        service.setInputView(service.onCreateInputView())
        service.onStartInputView(info, false)
        idle()
        assertTrue("no panel", panel() == null)
        words("Last words.")
        assertEquals("Last words.", text())
    }

    @Test
    fun `hiding the keyboard after Stop still writes the last words into the field`() {
        dictate()
        voice().stop()
        service.onWindowHidden()
        service.onFinishInputView(false)
        words("Last words.")
        assertEquals("Last words.", text())
    }

    @Test
    fun `a key typed before the last words are ready keeps them out, and says so`() {
        stopAndClose()
        type("x")
        words("Last words.")
        assertEquals("x", text())
        assertTrue(saysMissing())
        assertEquals(VoiceTyping.State.Off, voice().state)
    }

    @Test
    fun `a cursor moved before the last words are ready keeps them out, and says so`() {
        prefill("Hello there", 11)
        stopAndClose()
        select(0, 0)
        words("Last words.")
        assertEquals("Hello there", text())
        assertTrue(saysMissing())
    }

    @Test
    fun `another field before the last words are ready gets none of them, and it is said`() {
        stopAndClose()
        open(TEXT, id = 2)
        words("Last words.")
        assertEquals("", text())
        assertTrue(saysMissing())
    }

    @Test
    fun `the microphone tool opened again shows the words still being written`() {
        stopAndClose()
        val opened = speech.opened.size
        keyboard.useTool(Tool.VOICE)
        assertTrue("${voice().state}", voice().state is VoiceTyping.State.Finishing)
        assertTrue("the panel", panel() != null)
        assertEquals(opened, speech.opened.size)
        words("Last words.")
        assertEquals("Last words.", text())
    }

    @Test
    fun `the panel opened again, and closed again, does not let the words in where the cursor went since`() {
        for (closesAgain in listOf(false, true)) {
            prefill("Hello there", 11)
            stopAndClose()
            select(0, 0)
            keyboard.useTool(Tool.VOICE)
            if (closesAgain) closePanel()
            words("Last words.")
            assertEquals("closed again: $closesAgain", "Hello there", text())
            assertTrue("closed again: $closesAgain", saysMissing())
            assertEquals(VoiceTyping.State.Off, voice().state)
            closePanelIfOpen()
            pause(5000)
        }
    }

    @Test
    fun `words that fail after the panel closed are said to be missing`() {
        stopAndClose()
        phone.listener.onError(SpeechErrors.NETWORK)
        pause(100)
        assertTrue(saysMissing())
    }

    // ------------------------------------------------------------------ the review of #1242

    /** The app moves the input to another of its fields, which looks the same: a restart, as Compose does it. */
    private fun moveToAlike(text: String, id: Int) {
        field.setText(text)
        Selection.setSelection(field.text, text.length)
        open(TEXT, id, restarting = true)
    }

    @Test
    fun `another field that looks the same, with other text, ends the dictation`() {
        for (isStopped in listOf(false, true)) {
            val id = if (isStopped) 8 else 9
            open(TEXT, id)
            dictate()
            words("One.")
            phone.listener.onReady()
            phone.listener.onPartial("two")
            if (isStopped) voice().stop()
            val listener = phone.listener
            moveToAlike("Other", id)
            assertEquals("stopped: $isStopped", VoiceTyping.State.Off, voice().state)
            assertEquals("the last words were to come: $isStopped", isStopped, saysMissing())
            listener.onFinal("Two.")
            pause(5000)
            assertEquals("Other", text())
            closePanelIfOpen()
        }
    }

    /** The sentence meant for one field never goes into the next, whose text could not be read at the restart. */
    @Test
    fun `another field whose text comes late ends the dictation at the next report`() {
        dictate()
        words("One.")
        phone.listener.onReady()
        isSilent = true
        moveToAlike("Other", 1)
        assertGoesOn()
        isSilent = false
        val listener = phone.listener
        note()
        pause(1000)
        assertEquals(VoiceTyping.State.Off, voice().state)
        listener.onFinal("Two.")
        pause(1000)
        assertEquals("Other", text())
    }

    @Test
    fun `without a report it ends before the next words, also when the text is not read by then`() {
        for ((id, isRead) in listOf(8 to true, 9 to false)) {
            open(TEXT, id)
            dictate()
            words("One.")
            phone.listener.onReady()
            isSilent = true
            moveToAlike("Other", id)
            assertGoesOn()
            isSilent = !isRead
            phone.listener.onFinal("Two.")
            idle()
            // It waits for the text, but not for ever.
            if (!isRead) pause(VoiceWords.MAX_WAIT_MS)
            isSilent = false
            assertEquals("read: $isRead", "Other", text())
            assertEquals(VoiceTyping.State.Off, voice().state)
            assertTrue("read: $isRead", saysMissing())
            pause(5000)
            closePanelIfOpen()
        }
    }

    /** An app so slow that what was written cannot be read back, nor, in the second case, anything before it. */
    @Test
    fun `words written but not read back are known, and the next ones go into no other field`() {
        for ((id, isBegunUnread) in listOf(8 to false, 9 to true)) for (isOther in listOf(true, false)) {
            open(TEXT, id)
            pauseReads(if (isBegunUnread) 60_000 else 0)
            dictate()
            silentOnceWritten = true
            phone.listener.onFinal("One.")
            pause(100)
            phone.listener.onReady()
            silentOnceWritten = false
            val case = "begun unread: $isBegunUnread, other: $isOther"
            assertEquals(case, "One.", text().trim())
            if (isOther) moveToAlike("Other", id) else open(TEXT, id, restarting = true)
            assertGoesOn()
            isSilent = false
            pauseReads(0)
            phone.listener.onFinal("Two.")
            idle()
            assertEquals(case, if (isOther) "Other" else "One. Two.", text().trim())
            assertEquals(case, isOther, saysMissing())
            if (isOther) assertEquals(case, VoiceTyping.State.Off, voice().state) else voice().cancel()
            pause(5000)
            closePanelIfOpen()
        }
    }

    /** The keyboard's own pause after slow reads, for [ms] from now. */
    private fun pauseReads(ms: Long) {
        ReadLimit::class.java.getDeclaredField("pausedUntil").apply { isAccessible = true }
            .setLong(field("readLimit"), if (ms == 0L) 0L else android.os.SystemClock.uptimeMillis() + ms)
        ReadLimit::class.java.getDeclaredField("pauseLong").apply { isAccessible = true }.setBoolean(field("readLimit"), ms != 0L)
    }

    @Test
    fun `sentences wait for the end of the keyboard's read pause, and go in in order when the field is the same`() {
        for ((id, isStopped) in listOf(8 to false, 9 to true)) for (isOther in listOf(false, true)) {
            open(TEXT, id)
            dictate()
            words("One.")
            phone.listener.onReady()
            pauseReads(4000)
            if (isOther) moveToAlike("Other", id) else open(TEXT, id, restarting = true)
            val case = "stopped: $isStopped, other: $isOther"
            phone.listener.onFinal("Two.")
            idle()
            // An app that reports its cursor often does not make the wait shorter.
            repeat(20) {
                service.onUpdateSelection(reported.first, reported.second, reported.first, reported.second, -1, -1)
                idle()
            }
            phone.listener.onReady()
            if (isStopped) voice().stop() else assertGoesOn()
            phone.listener.onFinal("Three.")
            idle()
            assertEquals(case, if (isOther) "Other" else "One.", text())
            assertFalse(case, saysMissing())
            pause(4600)
            assertEquals(case, if (isOther) "Other" else "One. Two. Three.", text())
            assertEquals(case, isOther, saysMissing())
            assertEquals(case, isOther || isStopped, voice().state == VoiceTyping.State.Off)
            voice().cancel()
            pause(5000)
            closePanelIfOpen()
        }
    }

    /** The phone turned: the input view is built anew in the same field. */
    private fun turn() {
        val info = service.currentInputEditorInfo
        service.onStartInput(info, true)
        service.setInputView(service.onCreateInputView())
        service.onStartInputView(info, false)
        idle()
    }

    private fun hide() {
        service.onFinishInputView(false)
        service.onWindowHidden()
        idle()
    }

    private fun comeBack() {
        service.onStartInputView(service.currentInputEditorInfo, false)
        service.onWindowShown()
        idle()
    }

    @Test
    fun `sentences that wait when the panel closes or the keyboard hides go in just then or never, not into what the user does after`() {
        var id = 10
        for (state in listOf("listening", "stopped", "ended")) for (way in listOf("closed", "hidden", "turned"))
            for (isReadAgain in listOf(false, true)) for (isMoved in listOf(false, true)) {
                if (way == "turned" && state != "ended") continue // the dictation goes on in the new view
                val case = "$state, $way, read again: $isReadAgain, cursor moved: $isMoved"
                open(TEXT, ++id)
                dictate()
                words("One.")
                phone.listener.onReady()
                pauseReads(4000)
                open(TEXT, id, restarting = true)
                phone.listener.onFinal("Two.")
                idle()
                phone.listener.onReady()
                if (state != "listening") voice().stop()
                if (state == "ended") phone.listener.onFinal("Three.")
                idle()
                assertEquals(case, "One.", text())
                if (isReadAgain) pauseReads(0)
                when (way) { "closed" -> closePanel(); "hidden" -> hide(); else -> turn() }
                if (state == "stopped") phone.listener.onFinal("Three.")
                idle()
                val written = if (!isReadAgain) "One." else if (state == "listening") "One. Two." else "One. Two. Three."
                assertEquals(case, written, text())
                assertEquals(case, VoiceTyping.State.Off, voice().state)
                if (isMoved) select(0, 0)
                if (way == "hidden") comeBack()
                assertTrue(case, panel() == null)
                assertEquals(case, !isReadAgain, saysMissing())
                if (!isMoved) type(" hel")
                pause(4600)
                if (!isMoved) type("lo")
                assertEquals(case, if (isMoved) written else "$written hello", text())
                pause(5000)
            }
    }

    @Test
    fun `sentences that waited in vain do not cost the next dictation its first one`() {
        dictate()
        words("One.")
        phone.listener.onReady()
        pauseReads(60_000)
        open(TEXT, restarting = true)
        phone.listener.onFinal("Two.")
        idle()
        phone.listener.onReady()
        voice().stop()
        phone.listener.onFinal("Three.")
        idle()
        assertEquals("nobody listens any more", VoiceTyping.State.Off, voice().state)
        pause(VoiceWords.MAX_WAIT_MS)
        assertTrue(saysMissing())
        assertEquals("One.", text())
        pauseReads(0)
        closePanelIfOpen()
        field.setText("Mine.")
        Selection.setSelection(field.text, 5)
        note()
        pause(1000)
        dictate()
        words("Four.")
        assertEquals("Mine. Four.", text())
    }

    @Test
    fun `waiting sentences do not follow into a field that is known to be another`() {
        dictate()
        words("One.")
        phone.listener.onReady()
        pauseReads(4000)
        open(TEXT, restarting = true)
        phone.listener.onFinal("Two.")
        idle()
        open(TEXT, id = 2)
        assertTrue(saysMissing())
        pause(6000)
        assertEquals("", text())
    }

    @Test
    fun `a far cursor move in a long text after an unread restart does not end the dictation`() {
        fun prose(word: String) = (1..250).joinToString(" ") { "$word$it" }
        prefill(prose("w"), prose("w").length)
        dictate()
        isSilent = true
        open(TEXT, restarting = true)
        isSilent = false
        select(0, 0)
        assertGoesOn()
        isSilent = true
        moveToAlike(prose("v"), 1)
        isSilent = false
        select(1, 1)
        assertEquals("another long text", VoiceTyping.State.Off, voice().state)
    }

    @Test
    fun `closing the panel after Stop does not take the other field for the one dictated into`() {
        dictate()
        words("One.")
        phone.listener.onReady()
        isSilent = true
        moveToAlike("Other", 1)
        isSilent = false
        voice().stop()
        closePanel()
        words("Two.")
        assertEquals("Other", text())
        assertTrue(saysMissing())
    }

    @Test
    fun `the same field whose text comes late goes on, by a report or by the next words`() {
        for ((id, isReported) in listOf(8 to true, 9 to false)) {
            open(TEXT, id)
            dictate()
            words("One.")
            phone.listener.onReady()
            isSilent = true
            open(TEXT, id, restarting = true)
            isSilent = false
            if (isReported) select(0, 0)
            assertGoesOn()
            phone.listener.onFinal("Two.")
            pause(1000)
            assertEquals("reported: $isReported", if (isReported) "Two. One." else "One. Two.", text())
            phone.listener.onReady()
            assertGoesOn()
            voice().cancel()
            closePanelIfOpen()
        }
    }

    @Test
    fun `an app that restarts its field after each text put in does not stop the dictation`() {
        prefill("Well, then", 5)
        dictate()
        for (word in listOf("one", "two", "three")) {
            phone.listener.onFinal(word)
            idle()
            open(TEXT, restarting = true) // before its report
            assertGoesOn()
            phone.listener.onReady()
            pause(1000)
        }
        assertEquals("Well, one two three then", text())
        select(0, 0) // the user moves the cursor, and the app restarts for that as well
        open(TEXT, restarting = true)
        assertGoesOn()
    }

    @Test
    fun `with the screen off the microphone is off, and nobody waits for the screen without it`() {
        fun waits() = shadowOf(app).registeredReceivers.count { it.intentFilter.hasAction(android.content.Intent.ACTION_SCREEN_OFF) }
        val before = waits()
        dictate()
        assertEquals(before + 1, waits())
        app.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
        idle()
        assertEquals(VoiceTyping.State.Off, voice().state)
        assertEquals("close", phone.calls.last())
        assertEquals(before, waits())
        val opened = speech.opened.size
        shadowOf(app.getSystemService(android.os.PowerManager::class.java)).turnScreenOn(false)
        voice().start()
        assertEquals(opened, speech.opened.size)
    }

    @Test
    fun `missing words are said when the keyboard opens again, if that is soon`() {
        for ((away, isSaid) in listOf(10_000L to true, 61_000L to false)) {
            stopAndClose()
            service.onFinishInputView(true)
            service.onFinishInput()
            service.onWindowHidden()
            pause(away)
            open(TEXT)
            service.onWindowShown()
            idle()
            assertEquals("after $away ms", isSaid, saysMissing())
            pause(5000)
            assertFalse(saysMissing())
        }
    }

    /** What the log has of [block], as one text. */
    private fun logOf(block: () -> Unit): String {
        val before = DebugLog.recentEvents().toSet()
        block()
        return DebugLog.recentEvents().filter { it !in before }.joinToString("\n").lowercase()
    }

    @Test
    fun `a draft with dictated words opened again puts none of them into the log, what is typed there is`() {
        if (!Distribution.DEBUG_MODE) return // no log in the Play build
        DebugLog.setEnabled(service, true)
        try {
            assertTrue("a field is logged until something is dictated", "\"text\":\"typed" in logOf {
                type("typed ")
                service.onWindowHidden()
            })
            listen()
            say("quite private zebra")
            voice().cancel()
            val draft = text()
            service.onWindowHidden()
            // Home, and back to the draft.
            val log = logOf {
                open(TEXT)
                field.setText(draft)
                Selection.setSelection(field.text, draft.length)
                open(TEXT, restarting = true)
                note()
                pause(1000)
                type(" hello there ")
                repeat(13) { delete() }
                type("s ") // zebra, changed by hand
                select(3, 3)
                pause(1000)
                service.onWindowHidden()
                service.onFinishInputView(true)
                service.onFinishInput()
                idle()
                open(TEXT)
            }
            for (word in listOf("quite", "private", "zebra")) assertFalse("$word in $log", word in log)
            assertTrue(log, "\"hello\"" in log && "\"there\"" in log)
            val next = logOf {
                type("hello again ")
                service.onWindowHidden()
            }
            assertTrue("a field opened empty is logged as ever: $next", "\"text\":\"hello again" in next)
        } finally {
            DebugLog.setEnabled(service, false)
        }
    }

    /** [type] in a field opened empty on a phone where voice typing was used before; what the log then has, with no word of it hidden. */
    private fun loggedOf(type: () -> Unit): String {
        VoicePrefs(app).hasDictated = true
        DebugLog.setEnabled(service, true)
        try {
            open(TEXT, id = 2)
            return logOf(type).also { assertFalse(it, "**" in it) }
        } finally {
            DebugLog.setEnabled(service, false)
        }
    }

    @Test
    fun `a word typed by hand and ended by the app's Send is in the log`() {
        if (!Distribution.DEBUG_MODE) return // no log in the Play build
        val log = loggedOf {
            type("hello world")
            pause(2000)
            field.setText("")
            note()
            pause(2000)
        }
        assertTrue(log, "\"why\":\"sent\"" in log && "\"text\":\"hello world\"" in log)
    }

    @Test
    fun `a word typed by hand, left and typed on is in the log`() {
        if (!Distribution.DEBUG_MODE) return // no log in the Play build
        val log = loggedOf {
            type("hel")
            select(0, 0)
            select(3, 3)
            type("lo ")
        }
        assertEquals("Hello ", text().replaceFirstChar(Char::titlecase))
        assertTrue(log, "\"word\":\"hel\"" in log && "\"typed\":\"hello\"" in log)
    }

    @Test
    fun `a field whose word was left before it restarted is still logged`() {
        if (!Distribution.DEBUG_MODE) return // no log in the Play build
        val log = loggedOf {
            type("hello")
            select(0, 0)
            open(TEXT, id = 2, restarting = true)
            pause(1000)
            service.onWindowHidden()
        }
        assertTrue(log, "\"text\":\"hello\"" in log)
    }

    /** The app's own Paste menu, which the keyboard does not see. */
    @Test
    fun `dictated words pasted into an empty field by the app are not in the log, what is typed around them is`() {
        if (!Distribution.DEBUG_MODE) return // no log in the Play build
        DebugLog.setEnabled(service, true)
        try {
            listen()
            say("quite private zebra")
            voice().cancel()
            val said = text()
            open(TEXT, id = 2)
            val log = logOf {
                type("look ")
                field.text.insert(5, "$said ")
                select(field.text.length, field.text.length)
                type("there ")
                select(8, 8)
                service.onWindowHidden()
                service.onFinishInputView(true)
                service.onFinishInput()
                idle()
                open(TEXT)
            }
            for (word in listOf("quite", "private", "zebra")) assertFalse("$word in $log", word in log)
            assertTrue(log, Regex("\"text\":\"look \\*{5} \\*{7} \\*{5} there").containsMatchIn(log))
        } finally {
            DebugLog.setEnabled(service, false)
        }
    }

    // ------------------------------------------------------------------ the fourth review of #1222

    /** The one-tap tools with a model that answers [answer] at once. */
    private fun fixAnswers(answer: String) {
        val host = Class.forName("${LlmKeyboardService::class.java.name}\$QuickFixHost").declaredConstructors
            .first { it.parameterCount == 1 }.apply { isAccessible = true }.newInstance(service) as QuickFixController.Host
        LlmKeyboardService::class.java.getDeclaredField("quickFix").apply { isAccessible = true }
            .set(service, QuickFixController(service, host, AiReportButtonTest.FakeEngine(answer)))
    }

    private fun notice(text: Int) = views(keyboard.toolbar).filterIsInstance<TextView>()
        .firstOrNull { it.isShown && it.text.toString() == app.getString(text) }

    @Test
    fun `missing words are said after the notice of a fix, whose Undo stays, and a tap on them undoes nothing`() {
        prefill("Helo there", 10)
        fixAnswers("Hello there")
        dictate()
        voice().stop()
        keyboard.quickFix(Tool.FIX_ERRORS)
        assertEquals("Hello there", text())
        words("Last words.")
        assertEquals("Hello there", text())
        assertTrue("the fix's own notice", notice(R.string.quick_fix_done) != null)
        assertFalse(saysMissing())
        pause(QuickFix.UNDO_MS)
        assertTrue(saysMissing())
        notice(R.string.voice_cut_short)!!.performClick()
        pause(100)
        assertEquals("Hello there", text())
        assertFalse(saysMissing())
    }

    @Test
    fun `the Undo of a fix made while missing words are said stays as long as ever`() {
        fixAnswers("Hello there")
        stopAndClose()
        prefill("Helo there", 10)
        words("Last words.")
        assertTrue(saysMissing())
        keyboard.quickFix(Tool.FIX_ERRORS)
        pause(QuickFix.UNDO_MS - 500)
        notice(R.string.quick_fix_done)!!.performClick()
        pause(100)
        assertEquals("Helo there", text())
    }

    /** Listening by a service that goes online, as the user allowed. */
    private fun dictateOnline() {
        VoicePrefs(app).onlyOnPhone = false
        keyboard.useTool(Tool.VOICE)
        speech.questions.toList().forEachIndexed { i, answer ->
            answer(SupportAnswer.Languages(if (i == 0) SpeechLanguages() else SpeechLanguages(online = listOf("en-US"))))
        }
        phone.listener.onReady()
        idle()
        assertEquals(SpeechSource.DEFAULT, phone.source)
        assertTrue("${voice().state}", voice().state is VoiceTyping.State.Listening)
    }

    @Test
    fun `words that incognito stops are said to be missing, with the panel closed or open`() {
        for (isClosed in listOf(true, false)) {
            dictateOnline()
            voice().stop()
            if (isClosed) closePanel()
            keyboard.useTool(Tool.INCOGNITO)
            assertEquals(VoiceTyping.State.Off, voice().state)
            assertTrue("closed: $isClosed", saysMissing())
            keyboard.useTool(Tool.INCOGNITO)
            pause(5000)
            assertFalse(saysMissing())
            closePanelIfOpen()
            speech.questions.clear()
        }
    }

    private fun closePanelIfOpen() {
        if (panel() != null) closePanel()
    }

    @Test
    fun `own recognition gets no word of the Never suggest list, also one put there while it listens`() {
        val learned = (field("correctors") as CorrectorRepository).learnedWordsOf("en")!!
        learned.add("zorbly", WordSource.NAME, System.currentTimeMillis())
        learned.add("quibbix", WordSource.NAME, System.currentTimeMillis())
        val hints = call("ownSpeechHints", "en") as Hints
        assertEquals(setOf("zorbly", "quibbix"), hints.words.toSet())
        assertTrue(NeverSuggest(app).add("Zorbly"))
        idle()
        assertEquals(listOf("quibbix"), hints.words)
        assertEquals(listOf("quibbix"), (call("ownSpeechHints", "en") as Hints).words)
    }

    private fun voice() = service.voice

    private fun text() = field.text.toString()

    private fun listen() {
        voice().start()
        if (voice().state == VoiceTyping.State.Starting && speech.opened.isEmpty()) {
            speech.questions.last()(SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US"))))
        }
        phone.listener.onReady()
        assertTrue("${voice().state}", voice().state is VoiceTyping.State.Listening)
    }

    /** One segment, its reports in time. */
    private fun say(words: String) {
        phone.listener.onFinal(words)
        pause(1000)
        phone.listener.onReady()
    }

    /** Input starts in the field, a new and empty one unless [restarting]. */
    private fun open(type: Int, id: Int = 1, restarting: Boolean = false, imeOptions: Int = 0) {
        if (!restarting) {
            reportAll()
            service.onFinishInput()
            field.setText("")
            last = Report(0, 0, -1, -1)
            reported = 0 to 0
        }
        val info = EditorInfo().apply {
            inputType = type
            this.imeOptions = imeOptions
            fieldId = id
            packageName = "com.example.notes"
            initialSelStart = Selection.getSelectionStart(field.text)
            initialSelEnd = Selection.getSelectionEnd(field.text)
        }
        serviceField("mStartedInputConnection", Editor(field.onCreateInputConnection(EditorInfo())!!))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, restarting)
        service.onStartInputView(info, restarting)
        idle()
    }

    private fun prefill(text: String, cursor: Int) {
        field.setText(text)
        select(cursor, cursor)
    }

    private fun select(start: Int, end: Int) {
        Selection.setSelection(field.text, start, end)
        note()
        pause(1000)
    }

    private fun type(typed: String) = typed.forEach { key(it); pause(100) }

    private fun key(c: Char) {
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        idle()
    }

    private fun pause(ms: Long) {
        reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        reportAll()
    }

    private fun reportAll() {
        while (due.isNotEmpty()) {
            val r = due.removeFirst()
            service.onUpdateSelection(reported.first, reported.second, r.start, r.end, r.composingStart, r.composingEnd)
            reported = r.start to r.end
            idle()
        }
    }

    private fun note() {
        val text = field.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now != last) due.addLast(now)
        last = now
    }

    /** The editor does not tell its text. */
    private var isSilent = false

    /** It stops telling its text with the next words put in. */
    private var silentOnceWritten = false

    /** Reports an edit outside a batch, and the end of the outermost batch, as TextView does. */
    private inner class Editor(target: InputConnection) : InputConnectionWrapper(target, true) {
        private var depth = 0

        private fun <T> edit(block: () -> T): T = block().also { if (depth == 0) note() }

        override fun beginBatchEdit(): Boolean { depth++; return super.beginBatchEdit() }
        override fun endBatchEdit(): Boolean = super.endBatchEdit().also { if (--depth == 0) note() }
        override fun getTextBeforeCursor(n: Int, flags: Int) = if (isSilent) null else super.getTextBeforeCursor(n, flags)
        override fun commitText(text: CharSequence?, newCursorPosition: Int) = edit { super.commitText(text, newCursorPosition) }.also { if (silentOnceWritten) isSilent = true }
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = edit { super.setComposingText(text, newCursorPosition) }
        override fun setComposingRegion(start: Int, end: Int) = edit { super.setComposingRegion(start, end) }
        override fun finishComposingText() = edit { super.finishComposingText() }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = edit { super.deleteSurroundingText(beforeLength, afterLength) }
        override fun setSelection(start: Int, end: Int) = edit { super.setSelection(start, end) }

        /** Delete outside a word goes in as a key, as an EditText on screen takes it. */
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_DEL) return super.sendKeyEvent(event)
            val end = Selection.getSelectionStart(field.text)
            if (event.action == KeyEvent.ACTION_DOWN && end > 0) edit { field.text.delete(end - 1, end) }
            return true
        }
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    private companion object {
        const val TEXT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}
