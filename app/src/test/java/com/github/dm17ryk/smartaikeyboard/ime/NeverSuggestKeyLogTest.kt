package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * A Never suggest word (#45) typed key by key never reaches the debug log: not its letters one per
 * `key` event, not the start of it in the strip's `suggest` event, not the word in any other event,
 * nor inside a completion offered for it ("damned").
 * The crash reports take the same recent events, so this is what they would hold too.
 */
@RunWith(RobolectricTestRunner::class)
class NeverSuggestKeyLogTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) {
            DebugLog.setEnabled(service, false)
            keyboard.close()
        }
        DebugLog.hidden = BlockedWords.EMPTY
    }

    @Test
    fun `a blocked word typed key by key is in no event, nor any start of it`() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start()
        NeverSuggest(service).add(BLOCKED)
        idle()
        assertTrue("the keyboard follows the list at once", BLOCKED in DebugLog.hidden)

        val events = eventsDuring { type("the $BLOCKED thing ") }
        assertTrue("events were logged", events.isNotEmpty())
        // The values of every field (the field names are the app's own).
        val texts = events.flatMap { e -> e.keys().asSequence().toList().flatMap { strings(e.get(it)) } }
        val starts = (1..BLOCKED.length).map { BLOCKED.substring(0, it) }
        texts.forEach { text ->
            val lower = text.lowercase()
            assertFalse("the word leaked: $text in $events", BLOCKED in lower)
            assertFalse("a start of the word leaked: $text in $events", lower in starts)
        }
        val keys = events.filter { it.getString("e") == "key" }.map { it.optString("k") }
        assertEquals("one star per letter of the word", BLOCKED.length, keys.count { it == LlmKeyboardService.HIDDEN_KEY })
        assertTrue("the other letters are logged as before: $keys", keys.containsAll(listOf("t", "h", "e", "i", "n", "g")))
        assertEquals("the word itself was typed", "the $BLOCKED thing ", field.text.toString())
    }

    @Test
    fun `with no list the letters are logged as before`() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start()
        val events = eventsDuring { type("$BLOCKED ") }
        val keys = events.filter { it.getString("e") == "key" }.map { it.optString("k") }
        assertTrue(keys.toString(), keys.containsAll(BLOCKED.map(Char::toString)))
        assertFalse(keys.contains(LlmKeyboardService.HIDDEN_KEY))
    }

    // ------------------------------------------------------------------ the keyboard and the field

    private fun start() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window).also {
            keyboard.window.addContentView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            it.setText("")
            it.setSelection(0)
        }
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            packageName = "org.example.chat"
            fieldId = 0x7f0a0042
            initialSelStart = 0
            initialSelEnd = 0
        }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (serviceOwn("correctors") as CorrectorRepository).get("en") != null }
        idle()
        DebugLog.setEnabled(service, true)
    }

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    /** The editor's report of the selection, when it changed since the last one. */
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

    // ------------------------------------------------------------------ helpers

    private fun eventsDuring(action: () -> Unit): List<JSONObject> {
        val before = DebugLog.recentEvents().toSet()
        action()
        return DebugLog.recentEvents().filter { it !in before }.map(::JSONObject)
    }

    /** Every text in [v]: the values, the keys of maps, the items of lists. */
    private fun strings(v: Any?): List<String> = when (v) {
        is JSONObject -> v.keys().asSequence().toList().flatMap { listOf(it) + strings(v.get(it)) }
        is JSONArray -> (0 until v.length()).flatMap { strings(v.get(it)) }
        is String -> listOf(v)
        else -> emptyList()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun serviceOwn(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    private companion object {
        /** A word the English dictionary knows, so typing it in full keeps it as typed. */
        const val BLOCKED = "damn"
        const val PAUSE_MS = 400L
    }
}
