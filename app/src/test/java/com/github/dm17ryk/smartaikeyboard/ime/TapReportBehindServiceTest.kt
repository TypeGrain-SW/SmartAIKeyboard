package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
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
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * A tap in the word being typed whose report is still to come when the next key is handled (#820).
 * Every report of the keyboard's own edits has arrived, so nothing tells the keyboard of the tap; the
 * editor here, like some do (web views, likely), ends its composing text on a tap. The next key's edit
 * of the word replaces the composing text, and with none it went in at the cursor: the whole word
 * typed again ("one twoxtwoxq"). A finger needs well over 200 ms to leave the keys, tap and come back:
 * a key after such a pause checks the field once; quick keys send and read nothing more. Editors that
 * answer the check their own way (a report of their own, a refusal, text the app changed meanwhile)
 * never get the word laid over other text.
 */
@RunWith(RobolectricTestRunner::class)
class TapReportBehindServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var editor: Editor
    private var reportedStart = 0
    private var reportedEnd = 0

    /** What one report of the editor says: the selection and the composing text (-1: none). */
    private data class Report(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

    /** Reports the editor has yet to hand over, oldest first. */
    private val due = ArrayDeque<Report>()
    private var last = Report(0, 0, -1, -1)

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        editor = Editor(field.onCreateInputConnection(EditorInfo())!!)
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        val correctors = field("correctors") as CorrectorRepository
        idleUntil("the English dictionary") { correctors.get("en") != null }
        idle()
        // The clock moves only when a test lets time pass. Unpaused, Robolectric moves it a frame (15 ms) each
        // time a view asks for one, even within a key or a pause: a key meant 399 ms after the last came 414 ms
        // after it, over the tap gap. Paused, a frame runs when a pause reaches its time. Reset after each test.
        ShadowChoreographer.setPaused(true)
    }

    @After
    fun tearDown() = keyboard.close()

    // ------------------------------------------------------------------ a tap, its report still to come

    @Test
    fun `a letter after a tap at the open word's end whose report is still to come types the word once`() {
        tapBehind("one twox".length)
        key('q')
        assertEquals("one twoxq", text())
        settle()
        assertEquals("one twoxq", text())
    }

    @Test
    fun `Delete after a tap at the open word's end whose report is still to come takes one letter`() {
        tapBehind("one twox".length)
        key(null)
        assertEquals("one two", text())
        settle()
        assertEquals("one two", text())
    }

    @Test
    fun `Space after a tap at the open word's end whose report is still to come ends the word once`() {
        tapBehind("one twox".length)
        key(' ')
        settle()
        assertTrue("the word twice: ${text()}", text() == "one twox " || text() == "one two ")
    }

    @Test
    fun `a pick after a tap at the open word's end whose report is still to come replaces the word`() {
        tapBehind("one twox".length)
        setField("suggestionsWord", "twox")
        call("onSuggestionPicked", SuggestionStripView.Item("twos"))
        idle()
        note()
        settle()
        assertEquals("one twos ", text())
    }

    @Test
    fun `a letter after a tap in the middle of the open word whose report is still to come goes where the cursor went`() {
        tapBehind("one tw".length)
        key('q')
        settle()
        assertEquals("one twqox", text())
    }

    @Test
    fun `a letter after a tap at the start of the open word whose report is still to come goes where the cursor went`() {
        tapBehind("one ".length)
        key('q')
        settle()
        assertEquals("one qtwox", text())
    }

    @Test
    fun `a letter after a tap in the middle of the open word goes where the cursor went with correction off`() {
        (field("session") as AutocorrectSession).correctionEnabled = false
        tapBehind("one tw".length)
        key('q')
        settle()
        assertEquals("one twqox", text())
    }

    @Test
    fun `typing on after a tap at the open word's end with every report in still types once`() {
        typeLate("one twox", lag = 0)
        tap("one twox".length)
        reportAll()
        pauseToGap(TAP_PAUSE_MS)
        key('q')
        settle()
        assertEquals("one twoxq", text())
    }

    // ------------------------------------------------------------------ the keyboard's own reports late too

    // A read in the pause (the history's) finds the cursor at the tap: the expected state moves there, so
    // the cursor read before the key matched it. Where the keyboard's edits left the word composing counts.

    @Test
    fun `Delete after a tap in the middle of the open word, every report late, takes the letter before the cursor`() {
        tapBehindLate("one tw".length)
        key(null)
        settle()
        assertEquals("one tox", text())
    }

    @Test
    fun `Delete after a tap at the start of the open word, every report late, takes the space before it`() {
        tapBehindLate("one ".length)
        key(null)
        settle()
        assertEquals("onetwox", text())
    }

    @Test
    fun `Delete after a tap in the word before, every report late, takes the letter there`() {
        tapBehindLate("on".length)
        key(null)
        settle()
        assertEquals("oe twox", text())
    }

    @Test
    fun `Enter after a tap in the middle of the open word, every report late, breaks the line there`() {
        tapBehindLate("one tw".length)
        key('\n')
        settle()
        assertWordOnce()
    }

    @Test
    fun `Enter after a tap at the start of the open word, every report late, breaks the line there`() {
        tapBehindLate("one ".length)
        key('\n')
        settle()
        assertWordOnce()
    }

    @Test
    fun `Enter after a tap in the word before, every report late, breaks the line there`() {
        tapBehindLate("on".length)
        key('\n')
        settle()
        assertWordOnce()
    }

    @Test
    fun `a pick after a tap in the middle of the open word, every report late, never types the word twice`() {
        tapBehindLate("one tw".length)
        pick("twos")
        assertWordOnce()
    }

    @Test
    fun `a pick after a tap at the start of the open word, every report late, never types the word twice`() {
        tapBehindLate("one ".length)
        pick("twos")
        assertWordOnce()
    }

    @Test
    fun `a pick after a tap in the word before, every report late, never types the word twice`() {
        tapBehindLate("on".length)
        pick("twos")
        assertWordOnce()
    }

    // ------------------------------------------------------------------ keys that edit nothing

    @Test
    fun `Shift between the tap and the letter leaves the pause as it was`() {
        tapBehind("one twox".length)
        special(SpecialKey.SHIFT)
        pause(TAP_GAP_MS / 4)
        key('q') // the key's text as sent, Shift or not
        settle()
        assertEquals("one twoxq", text())
    }

    @Test
    fun `the digits key between the tap and the next key leaves the pause as it was`() {
        tapBehind("one twox".length)
        special(SpecialKey.MODE_NUM)
        pause(TAP_GAP_MS / 4)
        key('7')
        settle()
        // The digit may end the word, corrected ("one two7"); the word is there once all the same.
        assertWordOnce()
        assertTrue("the digit after the word: ${text()}", text().endsWith("7"))
    }

    // ------------------------------------------------------------------ what it costs

    @Test
    fun `quick keys on an open word read and mark nothing more`() {
        typeLate("one twox", lag = 0)
        val calls = editor.calls()
        typeLate("qzw", lag = 0)
        assertEquals("one twoxqzw", text())
        assertEquals("no cursor read, no region marked: $calls then ${editor.calls()}", calls, editor.calls())
    }

    @Test
    fun `a key just under the tap gap reads and marks nothing more`() {
        typeLate("one twox", lag = 0)
        pauseToGap(TAP_GAP_MS - 1)
        val before = editor.calls()
        key('q')
        assertEquals("a calm typist's key, ${TAP_GAP_MS - 1} ms after the last", before, editor.calls())
        settle()
        assertEquals("one twoxq", text())
    }

    @Test
    fun `a key after a pause reads the cursor once and marks the word, the quick keys after it nothing`() {
        typeLate("one twox", lag = 0)
        pauseToGap(TAP_PAUSE_MS)
        val before = editor.calls()
        key('q')
        assertEquals(before.copy(extracted = before.extracted + 1, regions = before.regions + 1), editor.calls())
        reportAll()
        val after = editor.calls()
        typeLate("zw", lag = 0)
        assertEquals(after, editor.calls())
        assertEquals("one twoxqzw", text())
    }

    // ------------------------------------------------------------------ editors that answer otherwise

    @Test
    fun `an editor that reports the marked word although nothing changed keeps the word being typed`() {
        editor.reportsRegion = true
        typeLate("a fs", lag = 0)
        val moved = movedCount()
        pauseToGap(TAP_PAUSE_MS)
        key('r') // the editor reports the region it marked, then the letter
        assertEquals("the region's own report", 2, due.size)
        reportAll()
        typeLate(" ", lag = 0)
        settle()
        assertEquals("the word kept to Space, and corrected", "a far ", text())
        assertEquals("no move seen", moved, movedCount())
    }

    @Test
    fun `an editor that refuses to mark the word still gets each letter once`() {
        editor.region = Region.REFUSES
        typeLate("a fs", lag = 0)
        pauseToGap(TAP_PAUSE_MS)
        typeLate("r ", lag = 0)
        settle()
        assertEquals("a far ", text())
    }

    @Test
    fun `an editor that says yes and marks nothing still gets each letter once`() {
        editor.region = Region.IGNORES
        typeLate("a fs", lag = 0)
        pauseToGap(TAP_PAUSE_MS)
        typeLate("r ", lag = 0)
        settle()
        assertEquals("a far ", text())
    }

    @Test
    fun `text the app put before the word meanwhile is never typed over, its report still to come`() {
        typeLate("one twox", lag = 0)
        appInsert(0, "A ")
        pauseToGap(TAP_PAUSE_MS)
        key('q')
        assertTrue("the app's text and the word whole: ${text()}", text().startsWith("A one twox"))
        settle()
        assertEquals("A one twoxq", text())
    }

    @Test
    fun `text the app put before the word between quick keys is left to the editor's composing text`() {
        typeLate("one twox", lag = 0)
        appInsert(0, "A ")
        key('q')
        settle()
        assertEquals("A one twoxq", text())
    }

    @Test
    fun `a field that changes what is typed never gets the word laid over other text`() {
        field.filters = arrayOf(InputFilter.AllCaps())
        typeLate("one twox", lag = 0)
        pauseToGap(TAP_PAUSE_MS)
        key('q')
        settle()
        assertEquals("ONE TWOXQ", text())
    }

    /**
     * "one two" typed with every report in, then "x" with its report held back; a tap at [at] ends the
     * editor's composing text. The report of "x" is handed over, the tap's is still to come, and the
     * finger comes back to the keys ([TAP_PAUSE_MS]).
     */
    private fun tapBehind(at: Int) {
        typeLate("one two", lag = 0)
        key('x')
        tap(at)
        report(due.removeFirst())
        pauseToGap(TAP_PAUSE_MS)
        assertEquals("the tap's report is still to come", 1, due.size)
    }

    /**
     * As [tapBehind], but the report of "x" is held back too: every report is still to come when the
     * finger comes back to the keys.
     */
    private fun tapBehindLate(at: Int) {
        typeLate("one two", lag = 0)
        key('x')
        tap(at)
        pauseToGap(TAP_PAUSE_MS)
        assertEquals("the reports of \"x\" and the tap are still to come", 2, due.size)
    }

    /** The word typed ("twox", or a pick for it) is in the field once, not again at the tap. */
    private fun assertWordOnce() {
        val t = text()
        assertEquals("the word twice: ${t.replace("\n", "\\n")}", 1, Regex("tw").findAll(t).count())
        assertTrue("the text before the word kept: ${t.replace("\n", "\\n")}", t.replace("\n", "").startsWith("on"))
    }

    /** The strip's [word] picked for the word "twox". */
    private fun pick(word: String) {
        setField("suggestionsWord", "twox")
        call("onSuggestionPicked", SuggestionStripView.Item(word))
        idle()
        note()
        settle()
    }

    /** A key that types nothing (Shift, a layout switch). Its reports, if any, join [due]. */
    private fun special(k: SpecialKey) {
        call("timedKey", DynamicKeyboardView.KeyEvent(special = k))
        idle()
        note()
    }

    /** The app writes [text] at [at] on its own; the editor's composing text moves with its text. Its report joins [due]. */
    private fun appInsert(at: Int, text: String) {
        field.text.insert(at, text)
        note()
    }

    private fun movedCount() = FeatureUse.snapshot()["word_moved"]?.count ?: 0

    /** Every report in, a pause, and the reports of what the pause did. */
    private fun settle() {
        reportAll()
        pause(800)
        reportAll()
    }

    /** Time passes with no key; what the keyboard does after a while runs. */
    private fun pause(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /**
     * Time passes until exactly [ms] after the moment the keyboard measures its tap gap from (the last
     * key's end, the last selection it sent, its last check): a key typed next starts [ms] after it,
     * measured on the clock the keyboard reads, not from when the test's last step returned.
     */
    private fun pauseToGap(ms: Long) {
        val since = SystemClock.uptimeMillis() - tapGapFrom()
        assertTrue("$since ms already passed since the keyboard's last key or edit, more than the gap of $ms", since <= ms)
        pause(ms - since)
        assertEquals(ms, SystemClock.uptimeMillis() - tapGapFrom())
    }

    /** What the keyboard's tap gap is measured from (LlmKeyboardService.tapCouldHappen). */
    private fun tapGapFrom(): Long {
        val expected = field("expected") as ExpectedField
        return maxOf(field("lastKeyEndedAt") as Long, expected.lastSentAt, field("tapCheckedAt") as Long)
    }

    private fun text() = field.text.toString()

    /** Types [typed]; each key's reports reach the keyboard once [lag] more keys have been handled. */
    private fun typeLate(typed: String, lag: Int) {
        for (c in typed) {
            key(c)
            while (due.size > lag) report(due.removeFirst())
        }
    }

    /** One key: a character, Space, Enter ('\n'), or with null Backspace. Its reports join [due]. */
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

    /** The user taps at [at]; the editor ends its composing text with it. Its report joins [due]. */
    private fun tap(at: Int) {
        BaseInputConnection.removeComposingSpans(field.text)
        Selection.setSelection(field.text, at)
        note(changed = true)
    }

    /** Every report still due, in order. */
    private fun reportAll() {
        while (due.isNotEmpty()) report(due.removeFirst())
    }

    /** The editor hands [r] to the keyboard; what the keyboard does about it is reported in turn. */
    private fun report(r: Report) {
        service.onUpdateSelection(reportedStart, reportedEnd, r.start, r.end, r.composingStart, r.composingEnd)
        reportedStart = r.start
        reportedEnd = r.end
        idle()
        note()
    }

    /** A change of the selection or the composing text since the last one noted is reported, after those due; [changed]: reported even when the same. */
    private fun note(changed: Boolean = false) {
        val text = field.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now == last && !changed) return
        due.addLast(now)
        last = now
    }

    /** How an editor takes setComposingRegion. */
    private enum class Region { MARKS, REFUSES, IGNORES }

    /** Calls of the keyboard counted by the editor: cursor reads (getExtractedText) and regions marked. */
    private data class Calls(val extracted: Int, val regions: Int)

    /**
     * The field's connection: Delete key events done as the editor does them (the harness has no window
     * to send them through), setComposingRegion taken as [region] says, with [reportsRegion] reported at
     * once even when nothing changed, and the calls counted.
     */
    private inner class Editor(target: InputConnection) : InputConnectionWrapper(target, true) {
        var region = Region.MARKS
        var reportsRegion = false
        private var extracted = 0
        private var regions = 0

        fun calls() = Calls(extracted, regions)

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            extracted++
            return super.getExtractedText(request, flags)
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean {
            regions++
            val done = when (region) {
                Region.MARKS -> super.setComposingRegion(start, end)
                Region.REFUSES -> false
                Region.IGNORES -> true
            }
            if (reportsRegion) note(changed = true)
            return done
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            val enter = event.keyCode == KeyEvent.KEYCODE_ENTER
            if (event.action != KeyEvent.ACTION_DOWN || (event.keyCode != KeyEvent.KEYCODE_DEL && !enter)) return super.sendKeyEvent(event)
            val text = field.text
            val a = Selection.getSelectionStart(text)
            val b = Selection.getSelectionEnd(text)
            when {
                enter -> text.replace(minOf(a, b), maxOf(a, b), "\n")
                a != b -> text.delete(minOf(a, b), maxOf(a, b))
                a > 0 -> text.delete(a - 1, a)
            }
            return true
        }
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun setField(name: String, value: Any?) {
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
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

    private companion object {
        /** The keyboard's least gap between two keys with a tap between them (LlmKeyboardService.TAP_GAP_MS). */
        const val TAP_GAP_MS = 400L
        /** A finger that leaves the keys, taps the text and comes back: just at the keyboard's limit. */
        const val TAP_PAUSE_MS = TAP_GAP_MS
    }
}
