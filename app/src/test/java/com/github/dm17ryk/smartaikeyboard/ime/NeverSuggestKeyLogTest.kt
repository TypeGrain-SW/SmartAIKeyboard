package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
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
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * A Never suggest word (#45) typed key by key never reaches the debug log, whatever the path: not its
 * letters one per `key` or `slow_key` event (every letter is a star while the list has words), not a
 * start of it of two letters or more nor a completion of it ("damned") in any event, also in a
 * compound, after a cursor move and in a pick. The crash reports take the same recent events.
 *
 * Runs in the debug unit tests (`:app:testDebugUnitTest`), where Debug mode exists; the Play build has
 * no debug log, and skips it.
 */
@RunWith(RobolectricTestRunner::class)
class NeverSuggestKeyLogTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0
    /** While true, every edit sent to the field takes [SLOW_MS]: each key is a slow key. */
    private var slowEdits = false

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) {
            DebugLog.setEnabled(service, false)
            keyboard.close()
        }
        DebugLog.hidden = BlockedWords.EMPTY
    }

    @Test
    fun `without the number row every key marks stretched geometry even when letters are hidden`() {
        StylePrefs.save(ApplicationProvider.getApplicationContext(), KeyboardStyle(numberRow = false))
        startBlocking()
        val presses = eventsDuring { type("qa ") }.filter { it.getString("e") == "key" }
        assertEquals(listOf("*", "*", "SPACE"), presses.map { it.getString("k") })
        assertTrue(presses.all { it.optBoolean("stretched") && !it.has("large") })
    }

    @Test
    fun `a blocked word typed key by key is in no event, nor any start of it`() {
        startBlocking()
        val events = eventsDuring { type("the $BLOCKED thing ") }
        assertNoLeak(events)
        val keys = keys(events, "key")
        assertEquals("every letter is a star: $keys", "the $BLOCKED thing ".count { it != ' ' }, keys.count { it == LlmKeyboardService.HIDDEN_KEY })
        assertEquals("the keys are still logged, one per press", "the $BLOCKED thing ".length, keys.size)
        assertTrue("Space is logged as before: $keys", keys.contains("SPACE"))
        val classes = events.filter { it.getString("e") == "key" && it.optString("k") == LlmKeyboardService.HIDDEN_KEY }.map { it.optString("kc") }
        assertTrue("each star says it is a letter, for the anonymous stats: $classes", classes.isNotEmpty() && classes.all { it == "letter" })
        assertTrue("the other words are still told: $events", typed(events).containsAll(listOf("the", "thing")))
        assertEquals("the word itself was typed", "the $BLOCKED thing ", field.text.toString())
    }

    @Test
    fun `a blocked word in a compound is in no event`() {
        startBlocking()
        val events = eventsDuring { type("ok-$BLOCKED ") }
        assertNoLeak(events)
        assertEquals("ok-$BLOCKED ", field.text.toString())
    }

    @Test
    fun `a blocked word finished after a cursor move is in no event`() {
        startBlocking()
        val events = eventsDuring {
            type("the ${BLOCKED.dropLast(1)}")
            moveCursor(0)
            moveCursor(field.text.length)
            type("${BLOCKED.last()} ")
        }
        assertTrue("the word was taken up again: $events", events.any { it.getString("e") == "pick_up" })
        assertNoLeak(events)
        assertEquals("the $BLOCKED ", field.text.toString())
    }

    @Test
    fun `a slow key is a star too`() {
        startBlocking()
        slowEdits = true
        val events = eventsDuring { type(BLOCKED) }
        slowEdits = false
        val slow = keys(events, "slow_key")
        assertTrue("the keys were slow: $events", slow.isNotEmpty())
        assertTrue("every slow letter is a star: $slow", slow.all { it == LlmKeyboardService.HIDDEN_KEY })
        assertNoLeak(events)
    }

    @Test
    fun `a pick for a start of a blocked word is in no event`() {
        startBlocking()
        val events = eventsDuring {
            type(BLOCKED.dropLast(1))
            // The suggestions are worked out on a thread of their own, slower on a busy CI runner; a tap
            // before they are shown for the typed word is ignored (onSuggestionPicked), as on a phone.
            idleUntil("the suggestions for the typed word") { serviceOwn("suggestionsWord") == BLOCKED.dropLast(1) }
            call("onSuggestionPicked", SuggestionStripView.Item("dame"))
            pause()
        }
        assertTrue("the pick was logged: $events", events.any { it.getString("e") == "pick" })
        assertNoLeak(events)
    }

    @Test
    fun `with no list the letters are logged as before`() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start()
        val events = eventsDuring { type("$BLOCKED ") }
        val keys = keys(events, "key")
        assertTrue(keys.toString(), keys.containsAll(BLOCKED.map(Char::toString)))
        assertFalse(keys.contains(LlmKeyboardService.HIDDEN_KEY))
        assertTrue(typed(events).contains(BLOCKED))
    }

    // ------------------------------------------------------------------ checks

    /** No text in [events] holds the blocked word, and no word in them is a start of it of 2 letters or more. */
    private fun assertNoLeak(events: List<JSONObject>) {
        assertTrue("events were logged", events.isNotEmpty())
        val starts = (2..BLOCKED.length).map { BLOCKED.substring(0, it) }.toSet()
        // The values of every field (the field names are the app's own).
        val texts = events.flatMap { e -> e.keys().asSequence().toList().flatMap { strings(e.get(it)) } }
        texts.forEach { text ->
            val lower = text.lowercase()
            assertFalse("the word leaked: $text in $events", BLOCKED in lower)
            val leaked = WORD_PART.findAll(lower).map { it.value }.filter { it in starts }.toList()
            assertTrue("a start of the word leaked: $text in $events", leaked.isEmpty())
        }
        val keys = events.filter { it.getString("e") in setOf("key", "slow_key") }.map { it.optString("k") }
        assertFalse("a letter key leaked: $keys", keys.any { it.length == 1 && it[0].isLetter() })
    }

    private fun keys(events: List<JSONObject>, type: String) = events.filter { it.getString("e") == type }.map { it.optString("k") }

    private fun typed(events: List<JSONObject>) = events.filter { it.getString("e") == "word" }.map { it.optString("typed") }

    // ------------------------------------------------------------------ the keyboard and the field

    /** The keyboard on an empty field, Debug mode on, [BLOCKED] on the Never suggest list. */
    private fun startBlocking() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start()
        NeverSuggest(service).add(BLOCKED)
        idle()
        assertTrue("the keyboard follows the list at once", BLOCKED in DebugLog.hidden)
    }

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
        serviceField("mStartedInputConnection", connection(field))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (serviceOwn("correctors") as CorrectorRepository).get("en") != null }
        idle()
        DebugLog.setEnabled(service, true)
    }

    /** [field]'s own connection; with [slowEdits], each edit through it takes [SLOW_MS]. */
    private fun connection(field: EditText): InputConnection = object : InputConnectionWrapper(field.onCreateInputConnection(EditorInfo()), true) {
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            slowDown()
            return super.setComposingText(text, newCursorPosition)
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            slowDown()
            return super.commitText(text, newCursorPosition)
        }
    }

    private fun slowDown() {
        if (slowEdits) ShadowSystemClock.advanceBy(Duration.ofMillis(SLOW_MS))
    }

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        report()
        pause()
    }

    /** The user puts the cursor at [at], as a tap in the field does. */
    private fun moveCursor(at: Int) {
        field.setSelection(at)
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

    private fun pause() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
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
        /** Longer than the keyboard's slow key (LlmKeyboardService.SLOW_KEY_MS). */
        const val SLOW_MS = 200L
        val WORD_PART = Regex("""[\p{L}\p{M}\p{N}]+""")
    }
}
