package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * The keyboard follows the automatic space switches of Settings > Typing (#40), read when it shows: by
 * default it types as before; each switch changes only its own space. Shift comes on for the sentence
 * after a period whose space is still to come.
 */
@RunWith(RobolectricTestRunner::class)
class AutoSpaceKeyboardTest {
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
    fun `by default a comma gets its space, a period none, a pick its space`() {
        start()
        type("Hi,there.now")
        assertEquals("Hi, there.now", field.text.toString())
        type(" hel")
        pick("hello")
        assertEquals("Hi, there.now hello ", field.text.toString())
    }

    @Test
    fun `the full list and a strip tap commit and report the same completion once`() {
        start()
        val committed = mutableListOf<CommittedWord>()
        val learner = session().onCommitted
        session().onCommitted = { committed += it; learner(it) }
        if (Distribution.DEBUG_MODE) DebugLog.setEnabled(service, true)
        try {
            fun pickHello(fromList: Boolean): List<String> {
                type("hel")
                idleUntil("hel suggestions") { serviceOwn("suggestionsWord") == "hel" }
                val before = DebugLog.recentEvents().toSet()
                val alternatives = listOf("hello", "help", "helping", "helmet", "held", "helper")
                val result = Corrector.Result("hel", alternatives.map {
                    Corrector.Suggestion(it, 0.0, 0.0, Corrector.Kind.COMPLETION)
                }, autoCorrection = null, typedIsKnown = false, typedScore = 0.0)
                call("renderSuggestions", "hel", result, null, null, null)
                val strip = keyboard.strip
                idle()
                if (fromList) {
                    assertTrue(strip.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                    idle()
                    val popup = shadowOf(keyboard.window.application).latestPopupWindow!!
                    val rows = descendants(popup.contentView).filterIsInstance<TextView>().toList()
                    assertEquals(listOf("hel") + alternatives.take(5), rows.map { it.text.toString() })
                    rows[1].performClick()
                    assertFalse(popup.isShowing)
                } else {
                    descendants(strip).filterIsInstance<TextView>().single { it.text.toString() == "hello" }.performClick()
                }
                report()
                pause()
                return DebugLog.recentEvents().filter { it !in before }.map(::JSONObject)
                    .filter { it.getString("e") in setOf("pick", "suggest") }
                    .map { listOf("e", "typed", "picked", "skipped", "word", "shown", "lang").joinToString { key -> it.optString(key) } }
            }
            val tapped = pickHello(false)
            assertEquals("hello ", field.text.toString())
            val listed = pickHello(true)
            assertEquals("hello hello ", field.text.toString())
            assertEquals(2, committed.size)
            assertTrue(committed.first().picked)
            // The first pick is at the start of the field, the second after a word: only that differs (#679).
            assertTrue(committed.first().startOfSentence)
            assertFalse(committed.last().startOfSentence)
            assertEquals(committed.first().copy(id = 0, startOfSentence = false), committed.last().copy(id = 0))
            if (Distribution.DEBUG_MODE) {
                assertEquals(1, tapped.count { it.startsWith("pick, hel, hello, completion") })
                assertEquals(tapped, listed)
            }
        } finally {
            if (Distribution.DEBUG_MODE) DebugLog.setEnabled(service, false)
        }
    }

    @Test
    fun `Back closes only the full suggestions`() {
        start()
        type("hel")
        idleUntil("hel suggestions") { serviceOwn("suggestionsWord") == "hel" }
        val strip = keyboard.strip as SuggestionStripView
        assertTrue(strip.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        val back = KeyEvent.KEYCODE_BACK
        assertTrue(service.onKeyDown(back, KeyEvent(KeyEvent.ACTION_DOWN, back)))
        assertTrue(service.onKeyUp(back, KeyEvent(KeyEvent.ACTION_UP, back)))
        assertFalse(strip.listShowing)
        assertEquals("hel", field.text.toString())
        assertEquals("hel", session().currentWord)
    }

    @Test
    fun `each switch changes only its own space`() {
        start { prefs ->
            prefs.spaceAfterComma = false
            prefs.spaceAfterPeriod = true
            prefs.spaceAfterPick = false
        }
        assertEquals(AutoSpace(afterComma = false, afterPeriod = true, afterPick = false), session().autoSpace)
        type("Hi,there.now")
        assertEquals("Hi,there. now", field.text.toString())
        type(" hel")
        pick("hello")
        assertEquals("Hi,there. now hello", field.text.toString())
    }

    @Test
    fun `shift comes on after a period whose space is still to come`() {
        start { it.spaceAfterPeriod = true }
        type("Hi.")
        assertTrue("a capital starts the next sentence", shiftOn())
        type("Ok,")
        assertFalse("no capital after a comma", shiftOn())
        assertEquals("Hi. Ok,", field.text.toString())
    }

    @Test
    fun `by default shift stays off right after a period, as before`() {
        start()
        type("Hi.")
        assertFalse(shiftOn())
    }

    // ------------------------------------------------------------------ the keyboard and the field

    /** The keyboard on an empty field, the typing settings set by [prefs] first. */
    private fun start(prefs: (TypingPrefs) -> Unit = {}) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        prefs(TypingPrefs(service))
        field = EditText(keyboard.window).also {
            keyboard.window.addContentView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            packageName = "org.example.chat"
        }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (serviceOwn("correctors") as CorrectorRepository).get("en") != null }
        idle()
    }

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        report()
        pause()
    }

    /** Taps [word] in the suggestions, once they are shown for the word being typed. */
    private fun pick(word: String) {
        val typed = session().currentWord
        idleUntil("the suggestions for the typed word") { serviceOwn("suggestionsWord") == typed }
        call("onSuggestionPicked", SuggestionStripView.Item(word))
        report()
        pause()
    }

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

    private fun session() = serviceOwn("session") as AutocorrectSession

    private fun shiftOn(): Boolean {
        val keys = serviceOwn("dyn") as DynamicKeyboardView
        val method = DynamicKeyboardView::class.java.getDeclaredMethod("isShiftActive").apply { isAccessible = true }
        return method.invoke(keys) as Boolean
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun serviceOwn(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any?): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    private companion object {
        const val PAUSE_MS = 400L
    }
}
