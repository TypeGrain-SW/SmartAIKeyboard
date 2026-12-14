package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
import com.github.dm17ryk.smartaikeyboard.ime.FinalEditLearner
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.time.Duration

/**
 * Done and Send logs under the home page's "Try typing here" field (#85), in Debug mode only. Done
 * runs on the real keyboard, typing into the page's own field through its InputConnection: the field
 * empties, the keyboard logs its last text as sent and the learner learns from it, as after an app's
 * Send button. Debug mode is in the full build only (#180), so these tests are too.
 */
@RunWith(RobolectricTestRunner::class)
class TryFieldButtonsTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private var settings: ActivityController<SettingsActivity>? = null
    private var keyboard: KeyboardHarness? = null
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    @After
    fun tearDown() {
        keyboard?.close()
        settings?.close()
        DebugLog.setEnabled(app, false)
        TypingPrefs(app).incognito = false
        CrashRelay.urlForTests = null
        idle()
    }

    @Test
    fun `without Debug mode the try field has neither button`() {
        val home = openHome()
        assertFalse("Done", home.has(DONE))
        assertFalse("Send logs", home.has(SEND_LOGS))
        assertTrue("the field itself stays", descendants(home.window.decorView).any { it is EditText && it.hint == "Try typing here" })
    }

    @Test
    fun `with Debug mode the try field has Done and Send logs`() {
        DebugLog.setEnabled(app, true)
        val home = openHome()
        assertTrue("Done", home.has(DONE))
        assertTrue("Send logs", home.has(SEND_LOGS))
    }

    @Test
    fun `Done logs the text as sent, learns from it and empties the field`() {
        DebugLog.setEnabled(app, true)
        val home = openHome()
        startKeyboard()
        type("hello there ")
        val typed = field.text.toString()
        val learner = keyboardField("learner") as FinalEditLearner
        assertTrue("the typed words wait for the end of the message", learner.pending > 0)
        val usesBefore = uses("there")

        val events = eventsDuring { tap(home, DONE) }

        assertEquals("the field empties", "", field.text.toString())
        val sent = events.filter { it.getString("e") == "text" && it.optString("why") == "sent" }
        assertEquals("one final text, logged as sent: $events", 1, sent.size)
        assertEquals(typed, sent.single().getString("text"))
        assertEquals("the learner ran on it", 0, learner.pending)
        assertTrue("a kept word is counted once more", uses("there") > usesBefore)
    }

    @Test
    fun `in incognito Done empties the field but logs and learns nothing`() {
        DebugLog.setEnabled(app, true)
        TypingPrefs(app).incognito = true
        val home = openHome()
        startKeyboard()
        type("hello there ")
        val usesBefore = uses("there")

        val events = eventsDuring { tap(home, DONE) }

        assertEquals("", field.text.toString())
        assertFalse("no text event in incognito: $events", events.any { it.getString("e") == "text" })
        assertEquals("nothing learned in incognito", usesBefore, uses("there"), 0.0)
    }

    @Test
    fun `Send logs answers under the buttons`() {
        DebugLog.setEnabled(app, true)
        // A build without a crash relay, whatever local.properties says: the run answers at once.
        CrashRelay.urlForTests = ""
        val home = openHome()
        tap(home, SEND_LOGS)
        val answer = app.getString(R.string.logs_send_no_relay)
        idleUntil("the send's answer") { home.textShown(answer) }
        assertTrue("kept for the Debug page too", DebugPrefs(app).logStatus.endsWith(answer))
    }

    // ------------------------------------------------------------------ the page

    private fun openHome(): SettingsActivity {
        // A phone in English, set before the page and the keyboard are built.
        applyScreen(Device.PHONE, Look.LIGHT)
        FirstRunHelp.step(app).markShown()
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java))
        settings = controller
        val activity = controller.setup().get()
        idle()
        field = descendants(activity.window.decorView).filterIsInstance<EditText>().first { it.hint == "Try typing here" }
        return activity
    }

    private fun SettingsActivity.has(label: String) =
        descendants(window.decorView).any { it is TextView && it.text.toString() == label && it.isShown }

    private fun SettingsActivity.textShown(text: String) =
        descendants(window.decorView).any { it is TextView && it.text.toString() == text && it.isShown }

    /** A tap on the page's button [label]; the field reports what changed, and the keyboard takes its pause. */
    private fun tap(home: SettingsActivity, label: String) {
        descendants(home.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == label }.performClick()
        if (keyboard != null) settle()
    }

    // ------------------------------------------------------------------ the keyboard in the page's field

    /** The real keyboard, in English with its dictionary loaded, in the page's try field. */
    private fun startKeyboard() {
        val harness = KeyboardHarness(Look.LIGHT)
        keyboard = harness
        harness.start("en")
        service = harness.service
        // The field's own EditorInfo, as it describes itself to a keyboard.
        val info = EditorInfo()
        val ic = field.onCreateInputConnection(info)
        info.packageName = app.packageName
        field.requestFocus()
        reportedStart = field.selectionStart
        reportedEnd = field.selectionEnd
        serviceField("mStartedInputConnection", ic)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the en dictionary") { (keyboardField("correctors") as CorrectorRepository).get("en") != null }
        settle()
    }

    /** How often the user's words count [word] in English. */
    private fun uses(word: String): Double =
        (keyboardField("correctors") as CorrectorRepository).get("en")?.personal?.wordCount(word) ?: 0.0

    private fun type(text: String) = text.forEach { c ->
        val key = if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString())
        call("timedKey", key)
        settle()
    }

    private fun eventsDuring(action: () -> Unit): List<JSONObject> {
        val before = DebugLog.recentEvents().toSet()
        action()
        return DebugLog.recentEvents().filter { it !in before }.map(::JSONObject)
    }

    /** The editor's report of what changed (Robolectric sends none to the keyboard), then the keyboard's pause and read. */
    private fun settle() {
        val text = field.text
        val start = Selection.getSelectionStart(text)
        val end = Selection.getSelectionEnd(text)
        if (start != reportedStart || end != reportedEnd) {
            service.onUpdateSelection(
                reportedStart, reportedEnd, start, end,
                BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
            )
            reportedStart = start
            reportedEnd = end
        }
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun keyboardField(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    private companion object {
        const val DONE = "Done"
        const val SEND_LOGS = "Send logs"
        /** Longer than the keyboard waits after a change before it reads the field. */
        const val PAUSE_MS = 400L
    }
}
