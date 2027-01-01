package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchTable
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Which fields count for My typing (#1179), typed through the keyboard: only those it learns in. */
@RunWith(RobolectricTestRunner::class)
class TypingCountsServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var counts: TypingCounts
    private lateinit var field: EditText
    private var reported = 0

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("ru")
        service = keyboard.service
        counts = TypingCounts.of(service)
    }

    @After
    fun tearDown() = keyboard.close()

    private fun open(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) {
        field = EditText(keyboard.window)
        reported = 0
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { this.inputType = inputType; this.imeOptions = imeOptions }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
        waitForDictionary("ru")
    }

    private fun waitForDictionary(lang: String) = idleUntil("the dictionary of $lang") {
        val f = LlmKeyboardService::class.java.getDeclaredField("correctors").apply { isAccessible = true }
        (f.get(service) as CorrectorRepository).get(lang) != null
    }

    private fun type(text: String) {
        for (c in text) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            val event = if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
            else DynamicKeyboardView.KeyEvent(text = c.toString(), touch = Touch(0.1f, 0f), upAt = SystemClock.uptimeMillis())
            val m = LlmKeyboardService::class.java.declaredMethods.first { it.name == "timedKey" && it.parameterCount == 1 }
            m.isAccessible = true
            m.invoke(service, event)
            report()
        }
    }

    /** What the editor tells the keyboard after a key: the cursor and the composing region. */
    private fun report() {
        val text = field.text
        val at = Selection.getSelectionEnd(text)
        service.onUpdateSelection(reported, reported, at, at, BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text))
        reported = at
        idle()
    }

    private fun tables(): List<TouchTable> {
        var all: Map<String, List<TouchTable>>? = null
        val done = CountDownLatch(1)
        counts.read { all = it; done.countDown() }
        assertTrue(done.await(20, TimeUnit.SECONDS))
        return all!!.values.flatten()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    @Test
    fun `an ordinary field counts its presses, capitals too`() {
        open()
        type("Дом ")
        val t = tables().single()
        assertEquals("ru", t.place.lang)
        assertEquals(setOf('д', 'о', 'м'), t.keys.keys)
        assertEquals(1.0, t.spaces, 0.0)
        assertEquals(false, t.place.sideways)
    }

    @Test
    fun `password, e-mail, web address and private fields count nothing`() {
        val text = InputType.TYPE_CLASS_TEXT
        for (variation in listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
        )) {
            open(text or variation)
            type("дом ")
            assertTrue("variation $variation", tables().isEmpty())
        }
        open(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        type("дом ")
        assertTrue(tables().isEmpty())
    }

    @Test
    fun `incognito counts nothing, also later in the same field`() {
        val prefs = TypingPrefs(service)
        prefs.incognito = true
        open()
        type("дом ")
        prefs.incognito = false
        idle()
        type("дом ")
        assertTrue(tables().isEmpty())
    }

    @Test
    fun `nothing is counted with learning off`() {
        TypingPrefs(service).learnFromTyping = false
        open()
        type("дом ")
        assertTrue(tables().isEmpty())
    }

    @Test
    fun `forget everything learned deletes the counts`() {
        open()
        type("дом ")
        assertTrue(tables().isNotEmpty())
        val done = CountDownLatch(1)
        PersonalData.of(service).forgetAll { done.countDown() }
        assertTrue(done.await(30, TimeUnit.SECONDS))
        assertTrue(tables().isEmpty())
    }

    /** The next language's page, by the key for it, its dictionary loaded. */
    private fun switchLanguage(to: String) {
        val m = LlmKeyboardService::class.java.getDeclaredMethod("switchLang", Int::class.javaPrimitiveType).apply { isAccessible = true }
        val now = LlmKeyboardService::class.java.getDeclaredMethod("currentLangCode").apply { isAccessible = true }
        repeat(6) { if (now.invoke(service) != to) { m.invoke(service, 1); idle() } }
        assertEquals(to, now.invoke(service))
        waitForDictionary(to)
    }

    @Test
    fun `a word open at a language switch counts in the language it was typed in`() {
        open()
        type("пнивет")
        switchLanguage("en")
        type(" ")
        service.onFinishInput() // the message is done
        val all = tables().associateBy { it.place.lang }
        val ru = all.getValue("ru")
        assertEquals(1.0, ru.words, 0.0)
        assertEquals(1.0, ru.putRight, 0.0)
        assertEquals(mapOf('р' to 1.0), ru.keys.getValue('н').meant)
        assertEquals(0.0, all["en"]?.words ?: 0.0, 0.0)
    }

    @Test
    fun `a word begun before incognito and ended after it is not counted`() {
        val prefs = TypingPrefs(service)
        open()
        type("при")
        prefs.incognito = true
        idle()
        type("вет")
        prefs.incognito = false
        idle()
        type(" ")
        open()
        type("дом ")
        service.onFinishInput()
        assertEquals("only the word of the next field", 1.0, tables().sumOf { it.words }, 0.0)
    }

    @Test
    fun `counts that cannot be deleted do not keep the forget all for the next starts (#751)`() {
        // No file, so no file's delete takes it away.
        val stuck = File(File(service.noBackupFilesDir, TypingCounts.DIR), "ru.txt").apply { mkdirs() }
        File(stuck, "x").writeText("")
        var all: Boolean? = null
        val done = CountDownLatch(1)
        PersonalData.of(service).forgetAll { all = it; done.countDown() }
        assertTrue(done.await(30, TimeUnit.SECONDS))
        assertEquals("not all of it could be deleted", false, all)
        assertTrue(stuck.exists())
        assertEquals("made again at each start, it would delete what was learned since", false, PersonalStore.of(service).forgetAllPending())
    }

    private fun backspace(times: Int) = repeat(times) {
        // A plain Delete goes out as a key event, which does not reach this field: the letter is taken here.
        val before = field.text.toString()
        val m = LlmKeyboardService::class.java.declaredMethods.first { it.name == "timedKey" && it.parameterCount == 1 }
        m.isAccessible = true
        m.invoke(service, DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        if (field.text.toString() == before) field.text.delete(before.length - 1, before.length)
        report()
    }

    @Test
    fun `a word deleted letter by letter and typed again is one word`() {
        TypingPrefs(service).autocorrect = AutocorrectStrength.OFF
        open()
        type("превет ")
        backspace(7)
        assertEquals("", field.text.toString())
        type("привет ")
        service.onFinishInput()
        assertEquals("привет ", field.text.toString())
        assertEquals(1.0, tables().sumOf { it.words }, 0.0)
    }

    @Test
    fun `a message sent counts its words, with the field emptied by the app`() {
        open()
        type("дом ")
        field.setText("")
        report()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        type("дома ")
        service.onFinishInput()
        assertEquals(2.0, tables().sumOf { it.words }, 0.0)
    }

    @Test
    fun `a word picked up again is not counted, its letters may be the keyboard's`() {
        open()
        type("дом ")
        backspace(2)
        type("ма ")
        service.onFinishInput()
        assertEquals("дома ", field.text.toString().lowercase())
        assertEquals(0.0, tables().sumOf { it.words }, 0.0)
    }
}
