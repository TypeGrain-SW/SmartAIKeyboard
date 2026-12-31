package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.ExecutorService

/**
 * The key that ends a word searches nothing on the main thread (#1177): the word's own answer is worked out as it is
 * typed, and the searches for a word cut in two by a space start when the finger goes down on the key.
 */
@RunWith(RobolectricTestRunner::class)
class PreparedAnswerTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) keyboard.close()
    }

    @Test
    fun `Space finds the searches done`() = endedBy(" ") { keysSpace() }

    @Test
    fun `a full stop finds the searches done`() = endedBy(".") { markKey(".") }

    @Test
    fun `a comma finds the searches done`() = endedBy(",") { markKey(",") }

    @Test
    fun `Enter finds the searches done`() = endedBy("") { enterKey() }

    @Test
    fun `the other marks start them too, a letter does not`() {
        start()
        type(TEXT)
        val c = corrector()!!
        for (mark in listOf("?", "!", ":", ";", ")")) {
            c.addUserWord("щщъ" + "щ".repeat(mark[0].code % 40)) // forgets what the mark before found
            val before = c.mergeSearchCount.get()
            keys().onKeyDown!!("а")
            settle()
            assertEquals("a letter", before, c.mergeSearchCount.get())
            keys().onKeyDown!!(mark)
            settle()
            assertTrue("after $mark", c.mergeSearchCount.get() > before)
        }
    }

    @Test
    fun `Space and Enter of the digit pad find them done too`() {
        endedBy(" ") { pad(); descendants(keyboard.keysContainer).first { it.contentDescription == service.getString(R.string.key_name_space) } }
        keyboard.close()
        endedBy("") { pad(); enterKey() }
    }

    /** With two thumbs Space goes down while the last letter is still under the other one: the searches are for the whole word. */
    @Test
    fun `Space pressed before the last letter is lifted finds the searches done`() {
        start()
        type(TEXT.dropLast(1))
        val c = corrector()!!
        val letter = letterKey(TEXT.takeLast(1))
        touch(letter, MotionEvent.ACTION_DOWN)
        touch(keysSpace(), MotionEvent.ACTION_DOWN)
        settle()
        touch(letter, MotionEvent.ACTION_UP)
        settle()
        val words = c.searchCount.get()
        val merges = c.mergeSearchCount.get()
        touch(keysSpace(), MotionEvent.ACTION_UP)
        assertEquals("merge searches of the key", 0, c.mergeSearchCount.get() - merges)
        assertEquals("word searches of the key", 0, c.searchCount.get() - words)
        assertEquals("$MENDED ", field.text.toString())
    }

    /** A short slide on Space types nothing and changes no language: the word goes on, and only its next letter starts the searches. */
    @Test
    fun `after a slide on Space that came to nothing only the next letter starts the searches`() {
        start()
        type(TEXT.dropLast(1))
        val text = field.text.toString()
        touch(keysSpace(), MotionEvent.ACTION_DOWN)
        touch(keysSpace(), MotionEvent.ACTION_MOVE, SLIDE_DP)
        touch(keysSpace(), MotionEvent.ACTION_UP, SLIDE_DP)
        settle()
        assertEquals("the slide types nothing", text, field.text.toString())
        val c = corrector()!!
        val slid = c.mergeSearchCount.get()
        tap(TEXT.takeLast(1)) // no word as it stands: with known words alone no merge is looked for
        settle()
        val once = c.mergeSearchCount.get()
        assertTrue("the next letter starts them", once > slid)
        tap("а")
        settle()
        assertEquals("the letter after it does not", once, c.mergeSearchCount.get())
        assertEquals(text + TEXT.takeLast(1) + "а", field.text.toString())
    }
    private fun pad() {
        LlmKeyboardService::class.java.declaredMethods.first { it.name == "timedKey" && it.parameterCount == 1 }.apply { isAccessible = true }
            .invoke(service, DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_PAD))
        idle()
        settle()
    }

    /** [dp]: how far the finger is from the key's middle, to the right. */
    private fun touch(key: View, action: Int, dp: Int = 0) {
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, action, key.width / 2f + dp * key.resources.displayMetrics.density, key.height / 2f, 0))
        idle()
        report()
    }

    /** [TEXT] ended by a tap on [key], which types [end]: no search between the lifted finger and the text with its word mended. */
    private fun endedBy(end: String, key: () -> View) {
        start()
        type(TEXT)
        val c = corrector()!!
        var words = 0L
        var merges = 0L
        press(key()) { words = c.searchCount.get(); merges = c.mergeSearchCount.get() }
        assertEquals("merge searches of the key", 0, c.mergeSearchCount.get() - merges)
        assertEquals("word searches of the key", 0, c.searchCount.get() - words)
        assertEquals(MENDED + end, field.text.toString())
    }

    private fun type(text: String) = text.forEach { if (it == ' ') press(keysSpace()) else tap(it.toString()) }

    private fun keysSpace() = viewField("spaceBar") as View

    @Suppress("UNCHECKED_CAST")
    private fun enterKey() = (viewField("specialIconButtons") as Map<SpecialKey, View>).getValue(SpecialKey.ENTER)

    // ------------------------------------------------------------------ the keyboard and the field

    /** The keyboard on a field holding [text], its caps asked for by [caps] (an InputType flag). */
    private fun start(caps: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, text: String = "") {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("ru")
        service = keyboard.service
        field = EditText(keyboard.window).also {
            keyboard.window.addContentView(
                it,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT),
            )
            it.setText(text)
            it.setSelection(text.length)
        }
        reportedStart = text.length
        reportedEnd = text.length
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or caps
            packageName = "org.example.chat"
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the Russian dictionary") { corrector() != null }
        idle()
    }

    /** Taps the letter key labelled [label] (in any case) on the keys, as a finger does. */
    private fun tap(label: String) {
        press(letterKey(label))
    }

    /** A tap; the suggestions' thread is done before the finger is lifted ([settle]), as a phone's is in most taps. */
    private fun press(key: View, lifted: () -> Unit = {}) {
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        settle()
        lifted()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at + TAP_MS, MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        idle()
        report()
        pause()
    }

    private fun settle() { (serviceOwn("suggestionWorker") as ExecutorService).submit {}.get() }

    private fun corrector() = (serviceOwn("correctors") as CorrectorRepository).get("ru")

    private fun letterKey(label: String): View = labelled(label).first()

    /** The bottom row's key: "." is also the small hint of a letter key above it. */
    private fun markKey(label: String): View = labelled(label).last()

    private fun labelled(label: String): List<View> = descendants(keyboard.keysContainer).filterIsInstance<TextView>()
        .filter { it.text.toString().equals(label, ignoreCase = true) }.map { (it.parent as FrameLayout).getChildAt(0) }.toList()
    private fun viewField(name: String): Any? = DynamicKeyboardView::class.java.getDeclaredField(name).apply { isAccessible = true }.get(keys())
    private fun report() {
        val text = field.text
        val start = Selection.getSelectionStart(text)
        val end = Selection.getSelectionEnd(text)
        if (start == reportedStart && end == reportedEnd) return
        service.onUpdateSelection(
            reportedStart, reportedEnd, start, end,
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        reportedStart = start
        reportedEnd = end
    }

    private fun pause() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    private fun keys() = serviceOwn("dyn") as DynamicKeyboardView

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun serviceOwn(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private companion object {
        /** A word no list has ("шо"), then one with a slip: the merge looks for one word in both. */
        const val TEXT = "ну шо сказл"
        const val MENDED = "Ну шо сказал"
        /** Over the 6 dp that make a slide, under the 48 dp that change the language. */
        const val SLIDE_DP = 20
        const val PAUSE_MS = 400L
        const val TAP_MS = 60L
    }
}
