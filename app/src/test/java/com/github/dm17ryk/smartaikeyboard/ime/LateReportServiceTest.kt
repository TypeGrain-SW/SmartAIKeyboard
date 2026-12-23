package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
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
 * Selection reports that reach the keyboard late (#763): the phone busy, quick taps in a batch. The
 * editor here reports every change of the selection or the composing text, the keyboard's own edits
 * made while handling a report too, and hands the reports over as each test says: some keys late,
 * several at once, only the last of several, the selection and the composing text in two calls, or
 * never any composing text. A late report of the keyboard's own edit must leave the word being typed
 * alone, so Space still corrects it; a real move of the cursor must still end the word, and the next
 * letter go where the cursor went, never into the old place.
 */
@RunWith(RobolectricTestRunner::class)
class LateReportServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    /** The `word` and `pick_up` events of the autocorrect session, as "word typed>committed" and "pick_up letters". */
    private val events = ArrayList<String>()
    private var reportedStart = 0
    private var reportedEnd = 0

    /** What one report of the editor says: the selection and the composing text (-1: none). */
    private data class Report(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

    /** Reports the editor has yet to hand over, oldest first. */
    private val due = ArrayDeque<Report>()
    private var last = Report(0, 0, -1, -1)
    /** An editor that reports the selection first and the composing text in a second call. */
    private var splitReports = false
    /** An editor that never reports composing text. */
    private var noComposing = false

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        val correctors = field("correctors") as CorrectorRepository
        idleUntil("the English dictionary") { correctors.get("en") != null }
        idle()
        (field("session") as AutocorrectSession).trace = { event, fields ->
            val map = fields.toMap()
            when (event) {
                "word" -> events.add("word ${map["typed"]}>${map["committed"]}")
                "pick_up" -> events.add("pick_up ${map["word"]}")
            }
        }
    }

    @After
    fun tearDown() = keyboard.close()

    // ------------------------------------------------------------------ late reports keep the word

    @Test
    fun `reports one key late keep the word and its correction`() {
        typeLate("a fsr ", lag = 1)
        reportAll()
        assertEquals("a far ", text())
        assertEquals(listOf("word a>a", "word fsr>far"), events)
    }

    @Test
    fun `reports two and three keys late keep the word and its correction`() {
        typeLate("a fsr ", lag = 2)
        reportAll()
        typeLate("teh ", lag = 3)
        reportAll()
        assertEquals("a far the ", text())
        assertEquals(listOf("word a>a", "word fsr>far", "word teh>the"), events)
    }

    @Test
    fun `a long word typed with every report a key late is corrected`() {
        // Before #763 every letter reset the word and picked it up again, and Space found none.
        typeLate("a beautifull day ", lag = 1)
        reportAll()
        assertEquals("a beautiful day ", text())
        assertTrue(events.none { it.startsWith("pick_up") })
    }

    @Test
    fun `several late reports in one batch keep the word`() {
        typeLate("a fsr", lag = 99)
        reportAll() // all of them at once, no key between
        key(' ')
        reportAll()
        assertEquals("a far ", text())
    }

    @Test
    fun `an editor that reports only the last of several edits keeps the word`() {
        typeLate("a fsr", lag = 99)
        val newest = due.last()
        due.clear()
        report(newest)
        typeLate(" ", lag = 0)
        assertEquals("a far ", text())
    }

    @Test
    fun `an editor that reports the composing text in a second call keeps the word`() {
        splitReports = true
        typeLate("a fsr ", lag = 0)
        assertEquals("a far ", text())
        assertEquals(listOf("word a>a", "word fsr>far"), events)
    }

    @Test
    fun `an editor that never reports composing text keeps the word`() {
        noComposing = true
        typeLate("a fsr ", lag = 0)
        typeLate("teh ", lag = 1)
        reportAll()
        assertEquals("a far the ", text())
        assertTrue(events.none { it.startsWith("pick_up") })
    }

    @Test
    fun `a typo typed with late reports is corrected and never learned as a word`() {
        // Before #763 the typo stayed in the text, counted as a word the user kept, and its third message
        // added it to the user's words (DroppedWordLearningTest has the learner's side).
        val learner = field("learner") as FinalEditLearner
        repeat(4) {
            typeLate("a beautifull day ", lag = 1)
            reportAll()
            learner.finish(text()) // sent
            field.setText("")
            note()
            reportAll()
        }
        val en = (field("correctors") as CorrectorRepository).get("en")!!
        assertFalse(en.isKnown("beautifull"))
    }

    // ------------------------------------------------------------------ a word ended without Space still teaches

    @Test
    fun `a word ended by Enter still teaches as before`() {
        assertTrue(learnedAfterThree("flombix") { key('\n') })
    }

    @Test
    fun `a word ended by the app's Send emptying the field still teaches as before`() {
        assertTrue(learnedAfterThree("flombix") { })
    }

    @Test
    fun `a word ended by hiding the keyboard still teaches as before`() {
        assertTrue(learnedAfterThree("flombix") { service.onWindowHidden(); service.onWindowShown() })
    }

    @Test
    fun `a word left by a tap into it teaches nothing, unlike before #763`() {
        // It was never checked: it may be a typo, or the user taps in to change a letter.
        assertFalse(learnedAfterThree("flombix") { tap("a flom".length, dropComposing = true); reportAll() })
    }

    // ------------------------------------------------------------------ a real move still ends the word

    @Test
    fun `a tap elsewhere while reports are late ends the word and the letter goes there`() {
        typeLate("a fsr", lag = 2)
        val moved = movedCount()
        tap(0, dropComposing = true)
        reportAll()
        assertEquals("the move is logged", moved + 1, movedCount())
        typeLate("x", lag = 0)
        assertEquals("xa fsr", text())
        typeLate(" ", lag = 0)
        assertTrue("the word left is not corrected", events.none { it == "word fsr>far" })
    }

    @Test
    fun `a tap inside the word while reports are late ends the word and the letter goes there`() {
        typeLate("a fsr", lag = 3)
        tap("a fs".length, dropComposing = true)
        reportAll()
        typeLate("x", lag = 0)
        assertEquals("a fsxr", text())
    }

    @Test
    fun `a tap right in front of the word with all reports in ends the word`() {
        typeLate("a fsr", lag = 0)
        val moved = movedCount()
        tap("a ".length, dropComposing = true) // the same report as the keyboard's own after "a "
        reportAll()
        assertEquals("the report ended the word", moved + 1, movedCount())
        typeLate("x", lag = 0)
        assertEquals("a xfsr", text())
    }

    @Test
    fun `a tap right in front of the word with one report still missing ends the word`() {
        typeLate("a fsr", lag = 1)
        due.removeLast() // the editor never reports the last letter: it swallowed that report
        tap("a ".length, dropComposing = true)
        reportAll()
        typeLate("x", lag = 0)
        assertEquals("a xfsr", text())
    }

    @Test
    fun `a tap the editor reports just as a late one of the keyboard's is checked before the next letter`() {
        // The editor swallowed every report since "a ", and that one comes only now, with the tap's:
        // the same report, which may be late. The next letter checks the field first and goes where the tap went.
        typeLate("a ", lag = 99)
        val afterSpace = due.last()
        typeLate("fsr", lag = 99)
        due.clear()
        tap("a ".length, dropComposing = true)
        due.clear()
        report(afterSpace)
        val moved = movedCount()
        typeLate("x", lag = 0)
        assertEquals("a xfsr", text())
        assertEquals("the check found the move", moved + 1, movedCount())
    }

    @Test
    fun `a tap reported just as a late one of the keyboard's is found after a pause without a key`() {
        typeLate("a ", lag = 99)
        val afterSpace = due.last()
        typeLate("fsr", lag = 99)
        due.clear()
        tap("a ".length, dropComposing = true)
        due.clear()
        report(afterSpace)
        val moved = movedCount()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals("the pause's check found the move", moved + 1, movedCount())
        reportAll()
        typeLate("x", lag = 0)
        assertEquals("a xfsr", text())
    }

    @Test
    fun `a tap at the end of the word that drops its composing text still types there once`() {
        typeLate("a fs", lag = 1)
        tap("a fs".length, dropComposing = true) // at the cursor: the editor ends the composing text
        reportAll()
        typeLate("r ", lag = 0)
        assertTrue("never the word twice: ${text()}", text() == "a far " || text() == "a fsr ")
    }

    // ------------------------------------------------------------------ an undo in flight

    @Test
    fun `a late report does not end the undo of the correction Space just made`() {
        typeLate("a fsr", lag = 1)
        key(' ') // the report of "r" and Space's are still to come
        assertEquals("a far ", text())
        report(due.removeFirst()) // "r": late
        key(null) // Backspace right after the correction takes it back
        reportAll()
        assertEquals("the correction taken back, as with reports on time (LateCheckServiceTest)", "a fsr", text())
    }

    // ------------------------------------------------------------------ helpers

    private fun text() = field.text.toString()

    private fun movedCount() = FeatureUse.snapshot()["word_moved"]?.count ?: 0

    /**
     * Three messages "a [word]", each ended by [end] without Space and then sent (the app empties the
     * field): whether [word] joined the user's words, as a word typed three times does.
     */
    private fun learnedAfterThree(word: String, end: () -> Unit): Boolean {
        repeat(3) {
            typeLate("a $word", lag = 0)
            pause() // the keyboard reads the field once the keys stop
            end()
            reportAll()
            pause()
            field.setText("") // sent
            note()
            reportAll()
            pause()
        }
        return (field("correctors") as CorrectorRepository).get("en")!!.isKnown(word)
    }

    /** A pause with no key: what the keyboard does after a while runs. */
    private fun pause() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    /** Types [typed]; each key's reports reach the keyboard once [lag] more keys have been handled. */
    private fun typeLate(typed: String, lag: Int) {
        for (c in typed) {
            key(c)
            while (due.size > lag * (if (splitReports) 2 else 1)) report(due.removeFirst())
        }
    }

    /** One key: a character, Space, or with null Backspace. Its reports join [due]. */
    private fun key(c: Char?) {
        val event = when (c) {
            null -> DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)
            ' ' -> DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
            '\n' -> DynamicKeyboardView.KeyEvent(special = SpecialKey.ENTER)
            else -> DynamicKeyboardView.KeyEvent(text = c.toString())
        }
        call("timedKey", event)
        idle()
        note()
    }

    /** The user taps at [at]; some editors end the composing text with it. Its report joins [due]. */
    private fun tap(at: Int, dropComposing: Boolean) {
        if (dropComposing) BaseInputConnection.removeComposingSpans(field.text)
        Selection.setSelection(field.text, at)
        note()
    }

    /** Every report still due, in order. */
    private fun reportAll() {
        while (due.isNotEmpty()) report(due.removeFirst())
    }

    /** The editor hands [r] to the keyboard; what the keyboard does about it is reported in turn. */
    private fun report(r: Report) {
        val composingStart = if (noComposing) -1 else r.composingStart
        val composingEnd = if (noComposing) -1 else r.composingEnd
        service.onUpdateSelection(reportedStart, reportedEnd, r.start, r.end, composingStart, composingEnd)
        reportedStart = r.start
        reportedEnd = r.end
        idle()
        note()
    }

    /** A change of the selection or the composing text since the last one noted is reported, after those due. */
    private fun note() {
        val text = field.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now == last) return
        if (splitReports && now.composingStart >= 0) due.addLast(now.copy(composingStart = -1, composingEnd = -1))
        due.addLast(now)
        last = now
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        method.invoke(service, *args)
    }
}
