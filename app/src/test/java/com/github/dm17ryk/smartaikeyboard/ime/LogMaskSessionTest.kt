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
import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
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
 * End to end (#662): an address and a number typed on the real keyboard are in none of the lines that
 * Debug mode's log writes, from the key, word, suggest, cursor_word and text events alike. The lines are
 * the ones the log keeps ([DebugLog.recentEvents], before the writer's mask) put through [LogMask] in
 * order, as the writer thread does. Test texts are made up.
 *
 * Runs in the debug unit tests; the Play build has no debug log.
 */
@RunWith(RobolectricTestRunner::class)
class LogMaskSessionTest {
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
    }

    @Test
    fun `an address and a number typed in a real session are in no written line`() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start()
        val before = DebugLog.recentEvents().toSet()
        type("mail anna@site.com ok 4827 fine ")
        moveCursor(2) // into "mail": the cursor_word event
        idleUntil("the cursor word") { DebugLog.recentEvents().any { it !in before && "\"e\":\"cursor_word\"" in it } }
        service.onFinishInputView(true) // the text event
        pause()
        val mask = LogMask()
        val written = DebugLog.recentEvents().filter { it !in before }.map { mask.maskLine(it) }
        val names = written.map { JSONObject(it).getString("e") }.toSet()
        assertTrue("the events of a session were logged: $names", names.containsAll(listOf("key", "word", "suggest", "cursor_word", "text")))
        for (line in written) {
            val json = JSONObject(line)
            val texts = json.keys().asSequence().filter { it != "app" }.flatMap { strings(json.get(it)) + it }.toList()
            texts.forEach { text ->
                assertFalse("a digit is left in $text of $line", DIGIT.containsMatchIn(text))
                assertFalse("the domain is left in $text of $line", "site" in text)
            }
            assertFalse("the address is left in $line", "anna@" in line || "@site" in line || "site.com" in line)
            assertFalse("the number is left in $line", "4827" in line)
        }
        assertEquals("the app's own name stays whole", "org.example.chat", JSONObject(written.first { "\"e\":\"text\"" in it }).getString("app"))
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
        pause()
    }

    private fun moveCursor(at: Int) {
        field.setSelection(at)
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
        const val PAUSE_MS = 400L
        val DIGIT = Regex("""[\p{N}]""")
    }
}
