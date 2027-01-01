package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.sim.SimKeyboard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A word typed on the wrong letters through the keyboard (#908): offered in the strip, changed only by a tap on it. */
@RunWith(RobolectricTestRunner::class)
class WrongLettersServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var edit: EditText
    private var start = 0
    private var end = 0

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("ru")
        service = keyboard.service
        // Each list is used once, which makes the copy an offer looks in.
        for (lang in listOf("ru", "he", "en")) letters(lang)
        open(InputType.TYPE_CLASS_TEXT)
    }

    @After
    fun tearDown() = keyboard.close()

    @Test
    fun `an English page offers the Russian word, and the tap writes it and changes the letters`() {
        type("ghbdtn")
        val offer = awaitOffer()
        assertEquals("привет", offer.text)
        assertEquals("nothing is changed by the offer", "ghbdtn", edit.text.toString())
        tap(offer)
        assertEquals("привет ", edit.text.toString())
        assertEquals("ru", language())
    }

    @Test
    fun `a Russian page offers the English word with its capital`() {
        letters("ru")
        type("Руддщ")
        val offer = awaitOffer()
        assertEquals("Hello", offer.text)
        tap(offer)
        assertEquals("Hello ", edit.text.toString())
        assertEquals("en", language())
    }

    @Test
    fun `Hebrew typed on English letters and English on Hebrew ones are offered`() {
        type("akuo")
        assertEquals("שלום", awaitOffer().text)
        press(SpecialKey.SPACE)
        letters("he")
        type("יקךךם")
        val offer = awaitOffer()
        assertEquals("hello", offer.text)
        tap(offer)
        assertEquals("en", language())
    }

    @Test
    fun `Space keeps the letters typed and the page`() {
        type("ghbdtn")
        awaitOffer()
        press(SpecialKey.SPACE)
        assertEquals("ghbdtn ", edit.text.toString())
        assertEquals("en", language())
        // Still only an offer (#982): the next key ends it.
        assertEquals("привет", awaitOffer().text)
        press(text = "a")
        settle()
        assertEquals("ghbdtn a", edit.text.toString())
        assertNull(shownOffer())
    }

    @Test
    fun `the offer right after Space writes the word and changes the letters`() {
        type("ghbdtn")
        press(SpecialKey.SPACE) // before the suggestions' thread was waited for
        val offer = awaitOffer()
        assertEquals("ghbdtn ", edit.text.toString())
        tap(offer)
        assertEquals("привет ", edit.text.toString())
        assertEquals("ru", language())
        settle()
        assertNull(shownOffer())
    }

    @Test
    fun `a word typed by the phone's own places is offered from the touches`() {
        // "сегодня" by the places of the Russian page, eleven keys in a row where the English one has ten.
        val ru = SimKeyboard(TestData.letterRows("ru"), TestData.shiftKey("ru"), edgeKeysAsLetters = true)
        val en = SimKeyboard(TestData.letterRows("en"), TestData.shiftKey("en"), edgeKeysAsLetters = true)
        for (c in "сегодня") {
            val (x, y) = ru.center(c)!!
            val key = en.hit(x * en.width / ru.width, y) as SimKeyboard.Hit.Key
            press(text = key.ch.toString(), touch = key.touch)
        }
        val offer = awaitOffer()
        assertEquals("сегодня", offer.text)
        tap(offer)
        assertEquals("сегодня ", edit.text.toString())
        assertEquals("ru", language())
    }

    /** In a Russian message "на" typed before the page is changed back: "yf" is not made an English word (#978). */
    @Test
    fun `a word of the message's other language typed on this page is left alone`() {
        type("ghbdtn")
        settle() // the lists are looked in
        repeat(6) { press(SpecialKey.DELETE) }
        letters("ru")
        type("скинь")
        press(SpecialKey.SPACE)
        type("мне")
        press(SpecialKey.SPACE)
        letters("en")
        type("link")
        press(SpecialKey.SPACE)
        type("yf")
        settle()
        press(SpecialKey.SPACE)
        assertEquals("скинь мне link yf ", edit.text.toString())
        letters("ru")
        type("н")
        assertEquals("мне", (field("session") as AutocorrectSession).wordBefore().said)
    }
    @Test
    fun `a learned word of the other language is offered`() {
        letters("ru")
        correctors().get("ru")!!.addUserWord("квазоид", WordSource.UNKNOWN)
        letters("en")
        type("rdfpjbl")
        assertEquals("квазоид", awaitOffer().text)
    }

    @Test
    fun `an old offer does nothing once another letter is typed`() {
        type("ghbdtn")
        val offer = awaitOffer()
        press(text = "x")
        tap(offer)
        assertEquals("ghbdtnx", edit.text.toString())
        assertEquals("en", language())
    }

    @Test
    fun `no offer in private and address fields`() {
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_NUMBER,
        )) {
            open(type)
            type("ghbdtn")
            settle()
            assertNull("field $type", shownOffer())
        }
    }

    @Test
    fun `no offer inside an address or a name with marks`() {
        for (before in listOf("anna@", "www.", "user_", "https://a.b/")) {
            edit.setText(before)
            edit.setSelection(before.length)
            report()
            type("ghbdtn")
            settle()
            assertNull("after $before", shownOffer())
            open(InputType.TYPE_CLASS_TEXT)
        }
    }

    @Test
    fun `no offer for letters typed before the rest of a word`() {
        edit.setText("x")
        edit.setSelection(0)
        report()
        type("ghbdtn")
        settle()
        assertEquals("ghbdtnx", edit.text.toString())
        assertNull(shownOffer())
    }

    @Test
    fun `a learned word is no wrong letters`() {
        correctors().get("en")!!.addUserWord("ghbdtn", WordSource.UNKNOWN)
        type("ghbdtn")
        settle()
        assertNull(shownOffer())
    }

    @Test
    fun `only a language that is on is offered`() {
        TypingPrefs(service).languages = "en,he"
        open(InputType.TYPE_CLASS_TEXT)
        type("ghbdtn")
        settle()
        assertNull(shownOffer())
    }

    // ------------------------------------------------------------------ the keyboard

    private fun open(inputType: Int) {
        edit = EditText(keyboard.window)
        keyboard.window.addContentView(edit, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { this.inputType = inputType }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", edit.onCreateInputConnection(EditorInfo())!!)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        start = 0
        end = 0
        idle()
        // A field opens in the app's own language (#147): each test starts on the English letters.
        letters("en")
    }

    private fun language() = call("currentLangCode") as String

    private fun letters(lang: String) {
        repeat(3) { if (language() != lang) call("switchLang", 1) }
        assertEquals(lang, language())
        idleUntil("the $lang dictionary") { correctors().get(lang) != null }
        idle()
    }

    private fun type(text: String) = text.forEach { press(text = it.toString()) }

    private fun press(special: SpecialKey? = null, text: String? = null, touch: Touch? = null) {
        call("timedKey", if (special != null) DynamicKeyboardView.KeyEvent(special = special) else DynamicKeyboardView.KeyEvent(text = text!!, touch = touch))
        report()
    }

    private fun report() {
        val s = edit.selectionStart
        val e = edit.selectionEnd
        val from = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(edit.text)
        val to = android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(edit.text)
        service.onUpdateSelection(start, end, s, e, from, to)
        start = s
        end = e
        idle()
    }

    private fun tap(item: SuggestionStripView.Item) {
        call("onSuggestionPicked", item)
        report()
    }

    /** The strip's newest answer is in: the suggestions' thread has nothing left to do. */
    private fun settle() {
        (field("suggestionWorker") as java.util.concurrent.ExecutorService).submit {}.get()
        idle()
    }

    private fun shownOffer(): SuggestionStripView.Item? {
        val items = SuggestionStripView::class.java.getDeclaredField("lastItems").apply { isAccessible = true }.get(keyboard.strip) as List<*>
        return items.map { it as SuggestionStripView.Item }.firstOrNull { it.letters != null }
    }

    private fun awaitOffer(): SuggestionStripView.Item {
        settle()
        return shownOffer().also { assertNotNull("no offer in the strip", it) }!!
    }

    private fun correctors() = field("correctors") as CorrectorRepository

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? =
        LlmKeyboardService::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(service, *args)
}
