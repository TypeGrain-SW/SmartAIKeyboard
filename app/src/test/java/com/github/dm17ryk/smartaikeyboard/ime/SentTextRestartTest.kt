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
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * A message sent in a field the app restarts (#427). Many apps empty their field after Send and
 * restart its input (InputMethodManager.restartInput; TextView.setText does it): the keyboard gets
 * onStartInput(restarting = true) with the field already empty, and no onFinishInput. The editor's
 * report of the emptied field may come before the restart, after it, or not at all (after a restart
 * the editor reports only a selection other than the one the start gave). In every order the message
 * is logged once as sent (the `text` event) and learned from once; another field never gets its text.
 *
 * The keyboard types into a real EditText through its own InputConnection; the starts and the reports
 * are made here, as Android would make them.
 */
@RunWith(RobolectricTestRunner::class)
class SentTextRestartTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    /** Starts the keyboard on the chat app's field of [info]. */
    private fun start(info: EditorInfo = info()) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = newField()
        startInput(info, restarting = false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        idle()
        DebugLog.setEnabled(service, true)
    }

    @After
    fun tearDown() {
        if (!::keyboard.isInitialized) return
        DebugLog.setEnabled(service, false)
        keyboard.close()
    }

    @Test
    fun `a send that restarts the field, with no report of the emptied field, is logged and learned`() {
        start()
        sendsOnce { appEmpties(); restart(); pause() }
    }

    @Test
    fun `a send whose restart comes before the report of the emptied field is logged and learned`() {
        start()
        sendsOnce {
            val (start, end) = reportedStart to reportedEnd
            appEmpties()
            restart()
            // The editor's report of the emptied field, after the restart.
            service.onUpdateSelection(start, end, 0, 0, -1, -1)
            pause()
        }
    }

    @Test
    fun `a send whose restart comes after the report, before the keyboard read the field, is logged and learned`() {
        start()
        sendsOnce { appEmpties(); report(); restart(); pause() }
    }

    @Test
    fun `a send whose restart comes after the report and the read of the emptied field is logged and learned`() {
        start()
        sendsOnce { appEmpties(); report(); pause(); restart(); pause() }
    }

    @Test
    fun `a send that restarts the field before emptying it is logged and learned`() {
        start()
        sendsOnce { restart(); pause(); appEmpties(); report(); pause() }
    }

    @Test
    fun `messages sent one after another in a restarted field are each logged and learned once`() {
        start()
        sendsOnce { appEmpties(); restart(); pause() }
        sendsOnce(words = "good morning sunshine") { appEmpties(); restart(); pause() }
    }

    @Test
    fun `a restart into another field of the app does not take the last field's text`() {
        start()
        startsClean(info(id = OTHER_ID))
    }

    @Test
    fun `a restart into a field of another kind does not take the last field's text`() {
        start()
        // Compose hosts all the fields of a screen in one view: its id is the same, the kind of text is not.
        startsClean(info(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
    }

    @Test
    fun `another app's field does not take the last field's text`() {
        start()
        startsClean(info(app = OTHER_APP), restarting = false)
    }

    @Test
    fun `a send in incognito is neither logged nor learned`() {
        start()
        type(MESSAGE)
        TypingPrefs(service).incognito = true
        idle()
        sendsNothing { appEmpties(); restart(); pause() }
    }

    @Test
    fun `a send in a field that asks for no learning is neither logged nor learned`() {
        start(info(imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        type(MESSAGE)
        sendsNothing { appEmpties(); restart(info(imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)); pause() }
    }

    // ------------------------------------------------------------------ checks

    /**
     * Types [words], then [send]s them: one `text` event (why `sent`) holds them, in Debug mode, and
     * each word is learned once.
     */
    private fun sendsOnce(words: String = MESSAGE, send: () -> Unit) {
        type(words)
        assertEquals(words, field.text.toString())
        val kept = words.split(' ').dropLast(1) // the last word is still being typed at Send
        val before = counts(kept)
        val sent = sentEvents(eventsDuring(send))
        assertEquals("", field.text.toString())
        if (Distribution.DEBUG_MODE) {
            assertEquals("one sent message: $sent", 1, sent.size)
            assertEquals(words, sent.single().opt("text"))
        }
        assertEquals("each word learned once", kept.associateWith { 1.0 }, delta(before, counts(kept)))
    }

    /** [send] logs no text and learns nothing: the message typed before stays unlearned. */
    private fun sendsNothing(send: () -> Unit) {
        val kept = MESSAGE.split(' ').dropLast(1)
        val before = counts(kept)
        val events = eventsDuring(send)
        assertTrue("text logged: $events", events.none { it.getString("e") == "text" })
        assertEquals("", field.text.toString())
        assertEquals("nothing learned", kept.associateWith { 0.0 }, delta(before, counts(kept)))
    }

    /**
     * The message typed in the chat field stays there; the keyboard moves to [info]'s field, empty:
     * a restart of the same view unless [restarting] is false (another view: the last field finishes
     * first). The new field logs no sent message and does not hold the last one's text; what is typed
     * and sent there is logged and learned alone. The last field's words are learned once, from its own
     * text, as when a field closes.
     */
    private fun startsClean(info: EditorInfo, restarting: Boolean = true) {
        type(MESSAGE)
        val last = MESSAGE.split(' ').dropLast(1)
        val before = counts(last)
        val switched = eventsDuring {
            if (!restarting) { service.onFinishInputView(true); service.onFinishInput() }
            field = newField()
            startInput(info, restarting)
            pause()
        }
        assertTrue("a sent message in a new field: $switched", sentEvents(switched).isEmpty())
        assertEquals("the new field's text is its own", "", (field("fieldWindow") as FieldWindow?)?.text)
        sendsOnce(words = "good morning sunshine") { appEmpties(); restart(info); pause() }
        assertEquals("the last field's words learned once", last.associateWith { 1.0 }, delta(before, counts(last)))
    }

    // ------------------------------------------------------------------ the app and the editor

    /** The chat app's field: plain text, Send as its action. */
    private fun info(
        app: String = CHAT,
        id: Int = FIELD_ID,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        imeOptions: Int = EditorInfo.IME_ACTION_SEND,
    ) = EditorInfo().apply {
        this.inputType = inputType
        this.imeOptions = imeOptions
        packageName = app
        fieldId = id
    }

    /** A new empty EditText in the window, focused, as the app's field. */
    private fun newField(): EditText = EditText(keyboard.window).also {
        keyboard.window.addContentView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        it.setText("")
        it.setSelection(0)
    }

    /**
     * The keyboard starts on [field] as [info]'s field, as InputMethodService.doStartInput starts it: a
     * new InputConnection, the EditorInfo with the field's selection, then onStartInput and onStartInputView.
     */
    private fun startInput(info: EditorInfo, restarting: Boolean) {
        info.initialSelStart = field.selectionStart
        info.initialSelEnd = field.selectionEnd
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, restarting)
        service.onStartInputView(info, restarting)
        // The editor reports a selection only when it differs from the one the start gave.
        reportedStart = info.initialSelStart
        reportedEnd = info.initialSelEnd
    }

    /** The app restarts its field's input: the same field, unless [info] is another one. */
    private fun restart(info: EditorInfo = info()) = startInput(info, restarting = true)

    /** The app's Send: it takes the message and empties the field. Its report is not made here. */
    private fun appEmpties() {
        field.setText("")
        field.setSelection(0)
    }

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        report()
        pause()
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

    /** The keyboard's pause, its read of the field included. */
    private fun pause() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    // ------------------------------------------------------------------ helpers

    /** The debug events logged while [action] runs (none outside Debug mode). */
    private fun eventsDuring(action: () -> Unit): List<JSONObject> {
        val before = DebugLog.recentEvents().toSet()
        action()
        return DebugLog.recentEvents().filter { it !in before }.map(::JSONObject)
    }

    private fun sentEvents(events: List<JSONObject>) = events.filter { it.getString("e") == "text" && it.optString("why") == "sent" }

    /** How often each of [words] was kept, in the English personal model. */
    private fun counts(words: List<String>): Map<String, Double> {
        val model = (field("correctors") as CorrectorRepository).get("en")?.personal ?: error("no English personal model")
        return words.associateWith { model.wordCount(it) }
    }

    private fun delta(before: Map<String, Double>, after: Map<String, Double>) = after.mapValues { (w, n) -> n - before.getValue(w) }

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
        const val CHAT = "org.example.chat"
        const val OTHER_APP = "org.example.notes"
        const val FIELD_ID = 0x7f0a0042
        const val OTHER_ID = 0x7f0a0043
        /** Words the dictionary knows and the corrector leaves alone, all lower case. */
        const val MESSAGE = "hello there friend"
        const val PAUSE_MS = 400L
    }
}
