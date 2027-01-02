package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import java.time.Duration
import java.util.concurrent.ExecutorService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Candidates for the word the cursor is put in (#385), on the real keyboard: it types into a real
 * EditText through its own InputConnection, gets the selection reports the editor would send, and the
 * test taps into the text as a finger would (the cursor moves, the editor reports it).
 */
@RunWith(RobolectricTestRunner::class)
class CursorWordServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var editor: KeyEditorReadsTest.CountingConnection? = null
    private var reportedStart = 0
    private var reportedEnd = 0

    /** Starts the keyboard in [language] in a field of [inputType] with [imeOptions], its dictionary loaded when it corrects. */
    private fun start(
        language: String = "en",
        inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        imeOptions: Int = EditorInfo.IME_ACTION_SEND,
    ) {
        applyScreen(Device.PHONE, Look.LIGHT)
        TypingPrefs(ApplicationProvider.getApplicationContext()).separateRedo = true
        TypingPrefs(ApplicationProvider.getApplicationContext()).micAboveKeys = false
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start(language)
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val counting = KeyEditorReadsTest.CountingConnection(field.onCreateInputConnection(EditorInfo()))
        editor = counting
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.imeOptions = imeOptions
            packageName = "org.example.chat"
            initialSelStart = 0
            initialSelEnd = 0
        }
        serviceField("mStartedInputConnection", counting)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        if (inputType and InputType.TYPE_MASK_VARIATION != InputType.TYPE_TEXT_VARIATION_PASSWORD) {
            idleUntil("the $language dictionary") { (field("correctors") as CorrectorRepository).get(language) != null }
        }
        settle()
    }

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) keyboard.close()
    }

    @Test
    fun `the cursor at the start, in the middle or at the end of a word shows its candidates`() {
        start()
        appSets("the quick bronw fox ")
        for (cursor in listOf(10, 12, 15)) {
            tapAt(cursor)
            assertTrue("cursor at $cursor: ${shown()}", "brown" in shown())
            assertTrue("the strip is in view", stripInView())
            tapAt(0) // between the field start and "the": the word "the", then away again
            tapAt(20)
            assertFalse("after the space at the end: ${shown()}", stripInView())
        }
    }

    @Test
    fun `a candidate replaces the whole word, the cursor after it, and is learned as a pick`() {
        start()
        appSets("the quick bronw fox")
        tapAt(12) // "br|onw"
        val learner = field("learner") as FinalEditLearner
        assertEquals(0, learner.pending)
        pick("brown")
        assertEquals("the quick brown fox", text())
        assertEquals(15, field.selectionStart)
        assertEquals(15, field.selectionEnd)
        assertTrue("the pick is learned", personal().fixesOf("bronw").contains("brown"))
        assertEquals("text this message did not type is not journaled", 0, learner.pending)
        assertFalse("nothing is offered after the pick", stripInView())
    }

    @Test
    fun `a pick at the cursor with the rest of a name standing behind the word teaches no fix (#1229)`() {
        start()
        appSets("the quick bronw-7 fox")
        tapAt(12)
        pick("brown")
        assertEquals("the quick brown-7 fox", text())
        assertTrue(personal().fixesOf("bronw").isEmpty())
    }
    @Test
    fun `cursor picks in two pasted messages confirm the same fix twice without a journal (#501)`() {
        start()
        val learner = field("learner") as FinalEditLearner
        val corrector = (field("correctors") as CorrectorRepository).get("en")!!
        repeat(2) { message ->
            appSets("the quick bronw fox")
            tapAt(12)
            pick("brown")
            assertEquals("the quick brown fox", text())
            assertEquals(0, learner.pending)
            assertEquals(message + 1.0, personal().fixCount("bronw", "brown"), 0.0)
            assertEquals(message == 1, corrector.trustedFix("bronw", "brown"))
            appSets("") // the app clears the message after Send, keeping this editor open
        }
    }

    @Test
    fun `a tap after a pick that left the cursor where it was shows the tapped word's candidates`() {
        start()
        appSets("bronw dogg")
        tapAt(5) // "bronw|"
        pick("brown") // as long as the word: the cursor stays at 5, and the editor reports nothing
        assertEquals("brown dogg", text())
        assertEquals(5, field.selectionStart)
        tapAt(8) // "do|gg": the next report is the user's tap, not the pick's
        assertTrue("the tapped word's candidates: ${shown()}", "dog" in shown())
        assertTrue("the strip is in view", stripInView())
    }

    @Test
    fun `a tap into another word while one is typed keeps the tapped word's candidates after the editor's second report`() {
        start()
        appSets("the bronw fox ")
        type("one tw")
        tapAt(6) // "br|onw": the tap ends the word being typed, an edit of the keyboard's own
        assertTrue("the tapped word's candidates: ${shown()}", "brown" in shown())
        // The editor's second report: the same cursor, the composing text the tap ended gone (#842).
        service.onUpdateSelection(6, 6, 6, 6, -1, -1)
        settle()
        assertTrue("still the tapped word's candidates: ${shown()}", "brown" in shown())
        assertTrue("the strip is in view", stripInView())
    }

    @Test
    fun `a pick for a typed word takes that word's place in the journal`() {
        start()
        type("the quick bronw")
        tapAt(0) // away before a space: the word stays as typed
        val learner = field("learner") as FinalEditLearner
        val journaled = learner.pending
        tapAt(12)
        pick("brown")
        assertEquals("the quick brown", text())
        assertEquals("the pick replaced the typed word's entry, nothing was added", journaled, learner.pending)
    }

    @Test
    fun `text selected after the candidates were shown is left alone`() {
        start()
        appSets("bronw xx bronw")
        tapAt(2) // "br|onw"
        assertTrue(shown().toString(), "brown" in shown())
        // The finger selects "onw xx br" and taps a candidate before the editor's report of it arrives.
        field.setSelection(2, 11)
        pick("brown")
        assertEquals("bronw xx bronw", text())
    }

    @Test
    @Config(sdk = [30])
    fun `before Android 12 too, text selected after the candidates were shown is left alone`() {
        start()
        appSets("bronw xx bronw")
        tapAt(2)
        assertTrue(shown().toString(), "brown" in shown())
        field.setSelection(2, 11)
        pick("brown")
        assertEquals("bronw xx bronw", text())
        tapAt(2)
        pick("brown") // with nothing selected the pick works
        assertEquals("brown xx bronw", text())
    }

    @Test
    fun `the word's capital is kept`() {
        start()
        appSets("Bronw fox")
        tapAt(2)
        pick("Brown")
        assertEquals("Brown fox", text())
    }

    @Test
    fun `the word itself keeps it as it is`() {
        start()
        appSets("the quick bronw fox")
        tapAt(13)
        assertTrue(shown().toString(), shown().any { it.contains("bronw") })
        tapSlot(shown().indexOfFirst { it.contains("bronw") })
        assertEquals("the quick bronw fox", text())
        assertFalse(stripInView())
    }

    @Test
    fun `the replacement is one undo step`() {
        start()
        // Typed, so the field's history has it; left as typed by tapping away before a space.
        type("the quick bronw")
        tapAt(0)
        tapAt(12)
        pick("brown")
        assertEquals("the quick brown", text())
        tapUndo()
        assertEquals("the quick bronw", text())
        tapRedo()
        assertEquals("the quick brown", text())
    }

    @Test
    fun `a hebrew word in a right-to-left field gets its candidates`() {
        start(language = "he")
        appSets("אני רוצה אנחמו היום")
        tapAt(12) // "אנח|מו"
        assertTrue(shown().toString(), "אנחנו" in shown())
        pick("אנחנו")
        assertEquals("אני רוצה אנחנו היום", text())
        assertEquals(14, field.selectionStart)
    }

    @Test
    fun `a contraction keeps its ending`() {
        start()
        appSets("I cna't go")
        tapAt(3)
        pick("can't")
        assertEquals("I can't go", text())
        assertEquals("learned as the corrector checks it", setOf("can"), personal().fixesOf("cna"))
        assertTrue(personal().fixesOf("cna't").isEmpty())
    }

    @Test
    fun `a contraction typed in this message and picked at the cursor is not a fix by hand when sent`() {
        start()
        val session = field("session") as AutocorrectSession
        session.autoCorrectEnabled = false // "cna't" stays as typed
        type("I cna't say I can")
        assertEquals("I cna't say I can", text())
        session.autoCorrectEnabled = true
        tapAt(3) // "c|na't"
        pick("can't")
        assertEquals("I can't say I can", text())
        (field("learner") as FinalEditLearner).finish(text()) // sent
        assertEquals("no fix by hand made auto-correction bolder", 0.0, personal().boldness, 0.0)
        assertEquals("learned once, by the pick", 1.0, personal().fixCount("cna", "can"), 0.0)
    }

    @Test
    fun `a pick after a typed contraction is not a fix by hand when sent`() {
        start()
        val session = field("session") as AutocorrectSession
        session.autoCorrectEnabled = false // everything stays as typed
        type("I can't see cta cat ")
        assertEquals("I can't see cta cat ", text())
        val learner = field("learner") as FinalEditLearner
        assertEquals("journaled: \"i\", \"can\", \"see\", \"cta\", \"cat\"; the ending after the apostrophe is not", 5, learner.pending)
        session.autoCorrectEnabled = true
        tapAt(14) // "ct|a"
        pick("cat")
        assertEquals("I can't see cat cat ", text())
        assertEquals("the pick took the word's place", 5, learner.pending)
        learner.finish(text()) // sent
        assertEquals("no fix by hand made auto-correction bolder", 0.0, personal().boldness, 0.0)
        assertEquals("learned once, by the pick", 1.0, personal().fixCount("cta", "cat"), 0.0)
    }

    @Test
    fun `nothing in a password field`() {
        start(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        appSets("the quick bronw fox")
        tapAt(12)
        assertFalse(stripInView())
        assertFalse(shown().toString(), "brown" in shown())
    }

    @Test
    fun `in a field that must not learn, a pick replaces the word and nothing is learned`() {
        start(imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        appSets("the quick bronw fox")
        tapAt(12)
        pick("brown")
        assertEquals("the quick brown fox", text())
        assertEquals(0, (field("learner") as FinalEditLearner).pending)
        assertTrue("nothing is learned", personal().fixesOf("bronw").isEmpty())
    }

    @Test
    fun `typing reads the editor no more often after a tap into a word`() {
        start()
        appSets("the quick bronw fox")
        tapAt(12)
        assertTrue("brown" in shown())
        tapAt(19) // the end of the text: "fox|" offers for "fox"
        val counting = editor!!
        for (c in " jumps over") {
            counting.reads = 0
            call("timedKey", key(c))
            val keyReads = counting.reads
            counting.reads = 0
            report()
            val reportReads = counting.reads
            idle() // the undo history's read of the field after a space (#367) is not the report's
            assertTrue("'$c' read the editor $keyReads times", keyReads <= MAX_READS_PER_KEY)
            assertTrue("the report after '$c' read the editor $reportReads times", reportReads <= 1)
        }
        assertEquals("the quick bronw fox jumps over", text())
    }

    @Test
    fun `a key ends the offer`() {
        start()
        appSets("the quick bronw fox")
        tapAt(12)
        assertTrue(stripInView())
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_NUM))
        settle()
        assertFalse(stripInView())
    }

    // ------------------------------------------------------------------ helpers

    private fun text() = field.text.toString()

    /** What the keyboard learned of the user's English. */
    private fun personal(): PersonalModel = (field("correctors") as CorrectorRepository).get("en")!!.personal!!

    private fun key(c: Char) =
        if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString())

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", key(c))
        settle()
    }

    /** The app puts [text] in the field, the cursor at its end, as a draft would. */
    private fun appSets(text: String) {
        field.setText(text)
        field.setSelection(text.length)
        settle()
    }

    /** A finger puts the cursor at [cursor]. */
    private fun tapAt(cursor: Int) {
        field.setSelection(cursor)
        settle()
    }

    /** The strip's three slots, left to right, as shown. */
    private fun slots(): List<TextView> =
        (keyboard.strip as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt) }.filterIsInstance<TextView>().take(3)

    private fun shown(): List<String> = slots().map { it.text.toString() }

    private fun stripInView(): Boolean = keyboard.strip.isShown

    private fun tapSlot(i: Int) {
        assertTrue("no such slot", i >= 0)
        slots()[i].performClick()
        settle()
    }

    private fun pick(text: String) {
        val i = shown().indexOf(text)
        assertTrue("\"$text\" is not on the strip: ${shown()}", i >= 0)
        tapSlot(i)
    }

    /** The editor's report of what changed, the suggestions worked out, and a pause long enough for the keyboard to read the field. */
    private fun settle() {
        report()
        idle()
        (field("suggestionWorker") as ExecutorService).submit {}.get()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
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

    private fun toolbarButton(desc: Int, noneDesc: Int): ImageView {
        val names = setOf(service.getString(desc), service.getString(noneDesc))
        val bar = keyboard.toolbar
        return (0 until bar.childCount).map { bar.getChildAt(it) }.filterIsInstance<ImageView>()
            .single { it.contentDescription in names }
    }

    private fun tapUndo() = tapButton(toolbarButton(R.string.toolbar_undo_desc, R.string.toolbar_undo_none_desc))
    private fun tapRedo() = tapButton(toolbarButton(R.string.toolbar_redo_desc, R.string.toolbar_redo_none_desc))

    private fun tapButton(button: View) {
        assertTrue("${button.contentDescription} is greyed out", button.isEnabled)
        button.performClick()
        settle()
    }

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
        /** Longer than the keyboard waits after a change before it reads the field. */
        const val PAUSE_MS = 400L
        /** #345: at most this many editor reads for a key on the usual path (KeyEditorReadsTest). */
        const val MAX_READS_PER_KEY = 2
    }
}
