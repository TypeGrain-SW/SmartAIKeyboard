package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.engine.Touch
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
    private lateinit var editor: DeleteKeys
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
    fun setUp() = open("en")

    /** The keyboard started in [language] on a new field, its dictionary loaded. */
    private fun open(language: String) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start(language)
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        editor = DeleteKeys(field.onCreateInputConnection(EditorInfo())!!)
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        val correctors = field("correctors") as CorrectorRepository
        idleUntil("the $language dictionary") { correctors.get(language) != null }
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

    /** The keyboard closed and started again in [language], on a new field whose reports are all in. */
    private fun reopen(language: String) {
        keyboard.close()
        due.clear()
        last = Report(0, 0, -1, -1)
        reportedStart = 0
        reportedEnd = 0
        open(language)
    }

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
    fun `a word typed right after Delete is corrected with reports up to five keys late`() {
        // The Delete and the Space after it left states the read after the Delete did not keep: a late
        // report of the Delete was taken for a tap and ended "teh" unchecked (#783). After a space taken
        // back and typed again, and after a period taken back.
        val wrong = listOf("on ", "on.").flatMap { typed ->
            (0..5).mapNotNull { lag ->
                reopen("en")
                events.clear()
                typeLate(typed, lag)
                key(null)
                while (due.size > lag) report(due.removeFirst())
                typeLate(" teh ", lag)
                reportAll()
                "\"$typed\", lag $lag: \"${text()}\" $events".takeUnless { text() == "on the " && "word teh>the" in events }
            }
        }
        assertEquals(emptyList<String>(), wrong)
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
    fun `a word left by a tap into it teaches as before`() {
        assertTrue(learnedAfterThree("flombix") { tap("a flom".length, dropComposing = true); reportAll() })
    }

    // The second review's cases (#766), reports on time: what master taught, they teach.

    @Test
    fun `a typo put right by a tap into the word teaches the word and the typo, as on master`() {
        val personal = en().personal!!
        val before = personal.wordCount("window")
        repeat(2) {
            typeLate("a winfow", lag = 0)
            pause()
            tap("a winf".length, dropComposing = false)
            settle()
            key(null)
            settle()
            typeLate("d", lag = 0)
            settle()
            assertEquals("a window", text())
            send()
        }
        assertEquals("counted in both messages", 2, (personal.wordCount("window") - before).toInt())
        assertTrue("the typo remembered", "window" in personal.fixesOf("winfow"))
    }

    @Test
    fun `a word typed again after a tap away and back is learned, as on master`() {
        repeat(3) {
            typeLate("a zimbrolk", lag = 0)
            pause()
            val end = text().length
            tap(0, dropComposing = false)
            settle()
            tap(end, dropComposing = false)
            settle()
            key(null)
            settle()
            typeLate("k ", lag = 0)
            settle()
            send()
        }
        assertEquals(3, en().personal!!.wordCount("zimbrolk").toInt())
        assertTrue(en().isKnown("zimbrolk"))
    }

    @Test
    fun `a whole word followed by a tap elsewhere is counted, as on master`() {
        repeat(3) {
            typeLate("a flombiw", lag = 0)
            pause()
            tap(0, dropComposing = false)
            settle()
            send()
        }
        assertEquals("master: 0, 1, 2", 2, en().personal!!.wordCount("flombiw").toInt())
        assertFalse(en().isKnown("flombiw"))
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

    /** The field's own selection from before the word, told only after its first letters (#971). */
    @Test
    fun `a report from before the word, told after its first letter, does not end it`() {
        for (lag in 1..3) {
            fresh()
            typeLate("a ", lag = 0)
            reportAll()
            val moved = movedCount()
            due.addLast(Report(0, 0, -1, -1))
            typeLate("fsr", lag = lag)
            typeLate(" ", lag = lag)
            settle()
            assertEquals("lag $lag", "a far ", text())
            assertEquals("lag $lag: nothing ended the word", moved, movedCount())
            assertTrue("lag $lag: $events", events.none { it.startsWith("pick_up") })
        }
    }

    /** [word] typed with a touch for each letter, every report in. */
    private fun typeTouched(word: String) {
        for (c in word) press(if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString(), touch = Touch(0.2f, 0f)))
        settle()
    }

    /** Text the user did not type where a word was typed before gets no touches of that word (#1006). */
    @Test
    fun `text pasted where a sent or deleted word stood gets no touches of it`() {
        val pasted = { text: String -> field.append(text); Selection.setSelection(field.text, field.length()); note(); settle() }
        val byKeyboard = { text: String -> call("pasteToolbarText", text, false); note(); settle() }
        val delete = { repeat(4) { press(DELETE) }; settle() }
        for ((name, typed, gone, paste) in listOf(
            Case("sent after a space", "cat ", { send() }, pasted),
            Case("sent with the word open", "cat", { send() }, pasted),
            Case("sent, pasted by the keyboard", "cat ", { send() }, byKeyboard),
            Case("deleted, pasted by the keyboard", "cat ", delete, byKeyboard),
        )) {
            fresh()
            typeTouched(typed)
            gone()
            assertEquals(name, "", text())
            paste("cart")
            press(DynamicKeyboardView.KeyEvent(text = "s"))
            val session = field("session") as AutocorrectSession
            assertEquals(name, "carts", session.currentWord)
            assertEquals(name, List<Touch?>(5) { null }, session.currentTouches())
        }
        // Still there, the word gets them back (#971).
        fresh()
        typeTouched("cat ")
        repeat(2) { press(DELETE) }
        assertEquals(List(2) { Touch(0.2f, 0f) }, (field("session") as AutocorrectSession).currentTouches())
    }

    private data class Case(val name: String, val typed: String, val gone: () -> Unit, val paste: (String) -> Unit)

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

    @Test
    fun `a tap reported while Space's report is awaited ends the undo of its correction`() {
        typeLate("far fsr", lag = 0)
        key(' ')
        assertEquals("far far ", text())
        due.clear() // the editor reports Space's edits only with the tap's
        tap("far ".length, dropComposing = false) // after the same text the correction put in
        reportAll()
        key(null) // Backspace deletes there, it does not take the correction back there
        reportAll()
        assertEquals("farfar ", text())
    }

    // ------------------------------------------------------------------ a tap whose report is still to come

    @Test
    fun `a letter after a tap whose report is behind the keyboard's goes where the cursor went`() {
        typeLate("a fs", lag = 99)
        tap(0, dropComposing = false)
        val moved = movedCount()
        key('x')
        assertEquals("xa fs", text())
        assertEquals("the read found the move", moved + 1, movedCount())
    }

    @Test
    fun `a letter after a tap at the word's end whose report is behind the keyboard's types there once`() {
        typeLate("a fs", lag = 99)
        tap("a fs".length, dropComposing = true) // at the cursor: the editor ends the composing text
        key('r')
        assertEquals("a fsr", text())
    }

    @Test
    fun `a Delete after a tap whose report is behind the keyboard's deletes where the cursor went`() {
        typeLate("a fs", lag = 99)
        tap("a".length, dropComposing = false)
        key(null)
        assertEquals(" fs", text())
    }

    // ------------------------------------------------------------------ a tap merged into late reports (#772)
    // Two late reports of the keyboard's are read and found true; the editor then merges the rest into the
    // tap's. That report must be read again, not taken as late because the earlier ones were.

    @Test
    fun `a slide on Delete after a tap merged into late reports takes the word before the cursor`() {
        tapMergedBeforeComma()
        slide(SpecialKey.SELECT_WORDS)
        slide(SpecialKey.DELETE_WORD)
        assertEquals("a ,", text())
    }

    @Test
    fun `a letter after a tap merged into late reports goes where the cursor went`() {
        tapMergedBeforeComma()
        typeLate("x", lag = 0)
        assertEquals("a sox,", text())
    }

    @Test
    fun `a letter after a tap on a place the keyboard's edits left goes there without the comma's space`() {
        // The tap's report, the others merged into it, is of the cursor after "i": one of the keyboard's
        // own, but the read finds the cursor right there, not after the comma: a tap (#791).
        typeLate("i,", lag = 99)
        assertEquals("I,", text())
        tap(1, dropComposing = true)
        mergeDue()
        typeLate("h", lag = 0)
        assertEquals("Ih,", text())
    }

    @Test
    fun `a Backspace after a tap merged into late reports deletes there and leaves the correction`() {
        typeLate("the the teh ", lag = 99)
        assertEquals("the the the ", text())
        repeat(4) { report(due.removeFirst()) }
        tap("the the ".length, dropComposing = true)
        mergeDue()
        key(null)
        reportAll()
        assertEquals("the thethe ", text())
    }

    // ------------------------------------------------------------------ nothing written where the cursor was (#763 review)

    @Test
    fun `a rewrite after a tap before a comma goes where the text is`() {
        // The comma takes the place of the space before it: the batch ends where it began, so the editor
        // reports nothing, and the states inside it were never to be reported.
        typeLate("hello ,", lag = 0)
        pause() // the keyboard reads the field
        tap(text().indexOf(','), dropComposing = false)
        reportAll()
        rewriteUpper()
        assertEquals("HELLO,", text())
    }

    @Test
    fun `a rewrite after a tap reported just as a late one of the keyboard's goes where the text is`() {
        typeLate("a ", lag = 99)
        val afterSpace = due.last()
        typeLate("fsr", lag = 99)
        due.clear()
        tap("a ".length, dropComposing = true)
        due.clear()
        report(afterSpace) // may be late: the selection is read before anything writes by it
        rewriteUpper()
        assertEquals("A FSR", text())
    }

    @Test
    fun `a slide on Delete after taps around a comma takes the word before the cursor`() {
        prefill("\nthe rest of it")
        typeLate("hello ,", lag = 0)
        assertEquals("hello,\nthe rest of it", text())
        pause()
        tap(12, dropComposing = false)
        reportAll()
        tap(text().indexOf(','), dropComposing = false)
        reportAll()
        slide(SpecialKey.SELECT_WORDS)
        slide(SpecialKey.DELETE_WORD)
        assertEquals(",\nthe rest of it", text())
    }

    @Test
    fun `a slide on Delete after a candidate as long as the word takes the word before the cursor`() {
        prefill("a bronw\nthe rest of it")
        tap("a bronw".length, dropComposing = false)
        reportAll()
        // The candidate in the word's place: the cursor ends where it was, so the editor reports nothing.
        setField("suggestionsWord", "")
        call("onSuggestionPicked", SuggestionStripView.Item("brown", atCursor = true))
        idle()
        note()
        reportAll()
        assertEquals("a brown\nthe rest of it", text())
        pause()
        tap(12, dropComposing = false)
        reportAll()
        tap("a brown".length, dropComposing = false)
        reportAll()
        slide(SpecialKey.SELECT_WORDS)
        slide(SpecialKey.DELETE_WORD)
        assertEquals("a \nthe rest of it", text())
    }

    @Test
    fun `a short form picked for a word that has its period writes no second one (#795)`() {
        // #809 review: a tap into "Jr." and a pick of the offered "Jr." gave "Jr..".
        prefill("John Jr. came")
        tap("John Jr".length, dropComposing = false)
        reportAll()
        setField("suggestionsWord", "")
        call("onSuggestionPicked", SuggestionStripView.Item("Jr.", atCursor = true))
        idle()
        note()
        reportAll()
        assertEquals("John Jr. came", text())
    }

    /** "we met john jr" typed and "jr." picked on the strip: "we met John jr. " (the name is capitalised). */
    private fun pickShortForm() {
        typeLate("we met john jr", lag = 0)
        pause()
        setField("suggestionsWord", "jr")
        call("onSuggestionPicked", SuggestionStripView.Item("jr."))
        idle()
        note()
        settle()
        assertEquals("we met John jr. ", text())
    }

    @Test
    fun `a period typed elsewhere after a short form was picked is typed (#795)`() {
        // #809 review: the period right after the pick is the pick's own, but one typed after a tap,
        // a cursor key, an emoji or in an emptied field was lost too.
        pickShortForm()
        tap("we met".length, dropComposing = false)
        settle()
        key('.')
        settle()
        assertTrue(text(), text().startsWith("we met."))

        send()
        pickShortForm()
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_LEFT))
        idle()
        // The editor moves the cursor for the key event; the harness has no window to send it through.
        if (Selection.getSelectionStart(field.text) == text().length) tap(text().length - 1, dropComposing = false)
        settle()
        key('.')
        settle()
        assertEquals(text(), 2, text().count { it == '.' })

        send()
        pickShortForm()
        send()
        key('.')
        settle()
        assertEquals(".", text().trim())

        send()
        pickShortForm()
        call("openEmoji")
        idle()
        call("commitEmoji", "😀")
        idle()
        note()
        settle()
        call("closeEmoji")
        idle()
        key('.')
        settle()
        assertTrue(text(), text().trimEnd().endsWith("😀."))
    }

    @Test
    fun `the period right after a picked short form is still its own (#795)`() {
        pickShortForm()
        key('.')
        settle()
        assertEquals("we met John jr. ", text())
    }

    @Test
    fun `a letter after taps around a comma goes where the cursor went, without the comma's space`() {
        prefill("\nthe rest of it ")
        typeLate("hello ,", lag = 0)
        pause()
        tap(text().indexOf(','), dropComposing = false)
        reportAll()
        tap(text().length, dropComposing = false)
        reportAll()
        typeLate("x", lag = 0)
        assertEquals("hello,\nthe rest of it x", text())
    }

    @Test
    fun `a phrase from the strip is not put in where the cursor went`() {
        tapJustAsLate()
        setField("suggestionsWord", "fsr")
        call("onSuggestionPicked", SuggestionStripView.Item("far away", phrase = true))
        idle()
        note()
        reportAll()
        assertEquals("a fsr", text())
    }

    @Test
    fun `an emoji from the strip is not put in where the cursor went`() {
        tapJustAsLate()
        setField("suggestionsWord", "fsr")
        call("replaceWordWithEmoji", "🌹")
        idle()
        note()
        reportAll()
        assertEquals("a fsr", text())
    }

    @Test
    fun `a word ended by the app's Send teaches though an older empty field of the keyboard's was never reported`() {
        repeat(3) {
            key('a')
            key(null) // the field empty again, by the keyboard: a report of that would be its own
            due.clear() // the editor swallowed it
            typeLate("a flombix", lag = 99)
            due.clear()
            pause()
            field.setText("") // sent
            note()
            reportAll()
            pause()
        }
        assertTrue((field("correctors") as CorrectorRepository).get("en")!!.isKnown("flombix"))
    }

    // ------------------------------------------------------------------ what is pending outlives late reports (#772)

    @Test
    fun `Backspace takes back a correction after a word with no word open while reports are two keys late`() {
        // The issue's smallest case: the report of the first Space came while "I" waited to be taken back.
        typeLate("a i ", lag = 2)
        assertEquals("a I ", text())
        key(null)
        settle()
        assertEquals("a i", text().trimEnd())
    }

    @Test
    fun `the toolbar's Undo takes back the correction Space just made while reports are one key late`() = toolbarUndo(lag = 1)

    @Test
    fun `the toolbar's Undo takes back the correction Space just made while reports are two keys late`() = toolbarUndo(lag = 2)

    @Test
    fun `the selection read after a late report counts as fresh until the next edit`() {
        tapJustAsLate() // a late report: what writes by the selection reads it first ([LlmKeyboardService.knowSelection])
        val fresh = LlmKeyboardService::class.java.getDeclaredField("selectionFresh").apply { isAccessible = true }
        setField("selectionUnsure", true)
        setField("selectionFresh", false)
        val read = LlmKeyboardService::class.java.getDeclaredMethod("knowSelection", InputConnection::class.java)
            .apply { isAccessible = true }
        assertTrue(read.invoke(service, field.onCreateInputConnection(EditorInfo())) as Boolean)
        assertTrue("read just now", fresh.getBoolean(service))
    }

    @Test
    fun `the toolbar's Undo, then Redo, with reports on time teaches nothing`() {
        // The word Undo puts back is taught as rejected only once it is kept; Redo brings the correction back first.
        val learner = field("learner") as FinalEditLearner
        val taught = ArrayList<String>()
        val logged = learner.trace
        learner.trace = { event, fields -> if (event == "learn_undo") taught += event; logged(event, fields) }
        typeLate("a fsr ", lag = 0)
        assertEquals("a far ", text())
        call("undoTap")
        idle()
        note()
        reportAll()
        assertEquals("a fsr", text().trimEnd())
        call("redoTap")
        idle()
        note()
        reportAll()
        assertEquals("a far", text().trimEnd())
        settle()
        typeLate("x ", lag = 0)
        settle()
        assertEquals("no rejection learned", emptyList<String>(), taught)
        assertFalse("the correction may be made again here", learner.rejectedHere("fsr", "far"))
    }

    // ------------------------------------------------------------------ a selection reported late with a word open (#821)

    @Test
    fun `Delete with a word open takes a selection whose report is late`() {
        assertEquals("one  three four", selectThen(late = true, listOf(DELETE)))
    }

    @Test
    fun `Enter with a word open takes the place of a selection whose report is late`() {
        assertEquals("one \n three four", selectThen(late = true, listOf(ENTER)))
    }

    @Test
    fun `Delete, Enter and both slides on Delete do with a late selection report what they do with one in time`() {
        val keys = mapOf(
            "Delete" to listOf(DELETE),
            "Enter" to listOf(ENTER),
            "slide left" to listOf(slideKey(SpecialKey.SELECT_WORDS), slideKey(SpecialKey.DELETE_WORD)),
            "slide up" to listOf(slideKey(SpecialKey.SELECT_SENTENCES), slideKey(SpecialKey.DELETE_SENTENCE)),
        )
        val differ = ArrayList<String>()
        for ((name, key) in keys) {
            val onTime = selectThen(late = false, key).replace("\n", "\\n")
            val late = selectThen(late = true, key).replace("\n", "\\n")
            println("$name: in time \"$onTime\", late \"$late\"")
            if (late != onTime) differ += "$name: in time \"$onTime\", late \"$late\""
        }
        assertEquals(emptyList<String>(), differ)
    }

    @Test
    fun `a quick Delete and Enter with a word open read the field no more often than before`() {
        // Reads of the keys at the end of the word, the cursor where the keyboard put it: the check that the
        // word is still before the cursor shares the key's read of it (#345).
        for ((name, key) in listOf("Delete" to DELETE, "Enter" to ENTER)) {
            fresh()
            typeLate("one two three four", lag = 0)
            settle()
            val asked = editor.reads
            press(key)
            val reads = editor.reads - asked
            settle()
            println("$name: $reads reads")
            assertTrue("$name: $reads reads", reads <= if (key == DELETE) DELETE_READS else ENTER_READS)
        }
    }

    // ------------------------------------------------------------------ a slide on Delete after a tap whose report is late (#792)

    @Test
    fun `a slide on Delete after a tap still to be reported deletes the word before the tapped cursor`() {
        typeLate("hello ", lag = 0)
        settle()
        tap("hel".length, dropComposing = false)
        press(slideKey(SpecialKey.SELECT_WORDS))
        assertEquals("the slide shows the word before the tapped cursor", 0 to 3, selected())
        press(slideKey(SpecialKey.DELETE_WORD))
        settle()
        assertEquals("lo ", text())
    }

    @Test
    fun `a slide on Delete after a tap does the same with the tap's report late as with it in time`() {
        val slides = mapOf(
            "words" to (SpecialKey.SELECT_WORDS to SpecialKey.DELETE_WORD),
            "sentences" to (SpecialKey.SELECT_SENTENCES to SpecialKey.DELETE_SENTENCE),
        )
        val wrong = ArrayList<String>()
        var cases = 0
        // A word open, none open, the same text again and again, two sentences, two lines.
        for (typed in listOf("one two three", "one two three ", "no no no no ", "I am. You are ", "one two\nthree ")) {
            // Every place in the first text, every other one in the rest.
            for (at in 0..typed.length step (if (typed == "one two three") 1 else 2)) for ((name, keys) in slides) {
                val count = if (name == "words") 2 else 1
                val expected = tapThenSlide(typed, at, keys, count, tapLate = false, typingLate = false)
                for (typingLate in listOf(false, true)) {
                    cases++
                    val late = tapThenSlide(typed, at, keys, count, tapLate = true, typingLate = typingLate)
                    if (late != expected) wrong += "\"$typed\" tapped at $at, $count $name, typing late $typingLate: $late, in time $expected"
                }
            }
        }
        println("slides after a late tap: $cases cases, ${wrong.size} wrong")
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `Undo after a slide on Delete that followed a late tap brings the deleted word back`() {
        typeLate("hello ", lag = 0)
        settle()
        tap("hel".length, dropComposing = false)
        press(slideKey(SpecialKey.SELECT_WORDS))
        press(slideKey(SpecialKey.DELETE_WORD))
        settle()
        call("undoTap")
        idle()
        note()
        settle()
        assertEquals("hello ", text().replaceFirstChar { it.lowercase() })
    }

    @Test
    fun `a slide on Delete with every report in reads the field no more often than before`() {
        for ((typed, most) in listOf("one two three" to SLIDE_READS_WORD, "one two three " to SLIDE_READS)) {
            fresh()
            typeLate(typed, lag = 0)
            settle()
            val asked = editor.reads
            val selections = editor.extracted
            press(slideKey(SpecialKey.SELECT_WORDS))
            val reads = editor.reads - asked
            println("slide after \"$typed\": $reads reads, ${editor.extracted - selections} of the selection")
            assertEquals("\"$typed\": the selection is not asked for", selections, editor.extracted)
            press(slideKey(SpecialKey.DELETE_WORD))
            settle()
            assertTrue("\"$typed\": $reads reads", reads <= most)
        }
    }

    @Test
    fun `a slide on Delete after a late tap in a long text deletes before the tapped cursor`() {
        // Longer than the slide reads: the length of the text before the cursor does not tell where the cursor is.
        prefill((1..900).joinToString(" ") { "word$it" })
        tap(text().length, dropComposing = false)
        settle()
        val at = text().indexOf("word800") + "word800".length
        tap(at, dropComposing = false)
        press(slideKey(SpecialKey.SELECT_WORDS))
        assertEquals(at - "word800".length to at, selected())
        press(slideKey(SpecialKey.DELETE_WORD))
        settle()
        assertTrue("word800 is gone", "word800" !in text())
        assertTrue("the words around it stay", "word799" in text() && "word801" in text() && text().endsWith("word900"))
    }

    @Test
    fun `a slide on Delete asks for the selection once where a report may be late`() {
        for (typingLate in listOf(false, true)) {
            fresh()
            typeLate("one two three ", lag = if (typingLate) 99 else 0)
            if (!typingLate) settle()
            tap("one two".length, dropComposing = false)
            val asked = editor.extracted
            val whole = editor.whole
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_WORDS, count = 1))
            assertEquals("typing late $typingLate", 1, editor.extracted - asked)
            // The text is not where the undo history has it: it reads the field once, so Undo stays right.
            assertTrue("typing late $typingLate: ${editor.whole - whole} whole reads", editor.whole - whole <= 1)
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_WORDS, count = 2))
            assertEquals("the next step asks nothing", 1, editor.extracted - asked)
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD, count = 2))
            settle()
            assertEquals(" three ", text())
        }
    }

    /**
     * [typed] typed, a tap at [at], then a slide on Delete over [count] units: what the slide showed selected
     * is what it deleted, and the text left. The report of the tap is held back until after the slide
     * ([tapLate]), those of the typing too ([typingLate]).
     */
    private fun tapThenSlide(
        typed: String, at: Int, keys: Pair<SpecialKey, SpecialKey>, count: Int, tapLate: Boolean, typingLate: Boolean,
    ): String {
        fresh()
        typeLate(typed, lag = if (typingLate) 99 else 0)
        if (!typingLate) settle()
        tap(at.coerceAtMost(text().length), dropComposing = false)
        if (!tapLate) settle()
        press(DynamicKeyboardView.KeyEvent(special = keys.first, count = count))
        val shown = selected()
        press(DynamicKeyboardView.KeyEvent(special = keys.second, count = count))
        settle()
        return "shown $shown, left \"${text().replace("\n", "\\n")}\""
    }

    private fun selected() = Selection.getSelectionStart(field.text) to Selection.getSelectionEnd(field.text)

    // ------------------------------------------------------------------ Delete with text selected right after a word's letters (#837)

    @Test
    fun `Delete with text selected and no word open deletes the selection only`() {
        assertEquals(emptyList<String>(), wrongDeletes(late = false, cases = mapOf(
            "one t[w]o three four" to "one to three four", // inside a word
            "one t[wo] three four" to "one t three four", // to the end of a word
            "one two three fo[ur]" to "one two three fo", // to the end of the field
            "on[e t]wo three four" to "onwo three four", // over a space
            "one [two] three four" to "one  three four", // a whole word
            "one[ two] three four" to "one three four", // right after a word
            "[on]e two three four" to "e two three four", // at the start of the field
        )))
    }

    @Test
    fun `Delete with text selected and no word open, its report late, deletes the selection only`() {
        // The pick-up's read of the field shows the selection the last report does not (#838).
        assertEquals(emptyList<String>(), wrongDeletes(late = true, cases = mapOf(
            "one t[w]o three four" to "one to three four",
            "one t[wo] three four" to "one t three four",
            "one two three fo[ur]" to "one two three fo",
            "on[e t]wo three four" to "onwo three four",
            "one [two] three four" to "one  three four",
            "one[ two] three four" to "one three four",
            "[on]e two three four" to "e two three four",
        )))
    }

    @Test
    fun `Delete with text selected and no word open deletes the selection only, in Russian and Hebrew`() {
        reopen("ru")
        val wrong = wrongDeletes(late = false, cases = mapOf(
            "один д[ва] три" to "один д три",
            "один[ два] три" to "один три",
        ))
        reopen("he")
        assertEquals(emptyList<String>(), wrong + wrongDeletes(late = false, cases = mapOf(
            "אחד ש[תיים] שלוש" to "אחד ש שלוש",
            "אחד[ שתיים] שלוש" to "אחד שלוש",
        )))
    }

    @Test
    fun `Delete with a word open and text selected right after a word's letters deletes the selection only, its report in time or late`() {
        // The word open is lost when the report is late (#821): the editor is asked whether text is selected.
        val cases = mapOf(
            ("one t".length to "one two".length) to "one t three four",
            ("one".length to "one two".length) to "one three four",
            ("one two three fo".length to "one two three four".length) to "one two three fo",
        )
        val wrong = ArrayList<String>()
        for ((range, expected) in cases) for (late in listOf(false, true)) {
            val got = selectThen(late, listOf(DELETE), range.first, range.second)
            println("$range ${if (late) "late" else "in time"}: \"$got\"")
            if (got != expected) wrong += "$range ${if (late) "late" else "in time"}: \"$got\", expected \"$expected\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `Shift + Delete with text selected right after a word's letters deletes the selection only`() {
        val forward = listOf(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_FORWARD))
        assertEquals("one t three four", deleteMarked("one t[wo] three four", late = false, keys = forward))
        assertEquals("one three four", deleteMarked("one[ two] three four", late = false, keys = forward))
    }

    @Test
    fun `Shift + Delete with text selected, its report late, deletes the selection only`() {
        // The editor's read of the text after the cursor, which the key makes anyway, shows the selection (#838).
        val wrong = ArrayList<String>()
        for ((special, cases) in mapOf(
            SpecialKey.DELETE_FORWARD to mapOf("one t[wo] three four" to "one t three four", "one[ two] three four" to "one three four"),
            SpecialKey.DELETE_WORD_FORWARD to mapOf("one t[wo] three four" to "one t three four", "o[ne] two three four" to "o two three four"),
            SpecialKey.DELETE_SENTENCE_FORWARD to mapOf("one t[wo] three four" to "one t three four"),
        )) for ((marked, expected) in cases) {
            val got = deleteMarked(marked, late = true, keys = listOf(DynamicKeyboardView.KeyEvent(special = special)))
            println("$special $marked, late: \"$got\"")
            if (got != expected) wrong += "$special $marked: \"$got\", expected \"$expected\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `Shift + Delete reads the field no more often than before`() {
        // At the cursor, every report in: the read of the text after the cursor shows the selection too (#838).
        val wrong = ArrayList<String>()
        for ((special, most) in mapOf(
            SpecialKey.DELETE_FORWARD to FORWARD_READS,
            SpecialKey.DELETE_WORD_FORWARD to FORWARD_READS,
            SpecialKey.DELETE_SENTENCE_FORWARD to FORWARD_READS,
        )) {
            fresh()
            field.setText("one two three four")
            Selection.setSelection(field.text, "one ".length)
            note()
            settle()
            val asked = editor.reads
            press(DynamicKeyboardView.KeyEvent(special = special))
            val reads = editor.reads - asked
            settle()
            println("$special: $reads reads, \"${text()}\"")
            if (reads > most) wrong += "$special: $reads reads, at most $most"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `Delete after Copy on the edit panel or in the Undo menu deletes the selection only`() {
        assertEquals("one t three four", selectActThenDelete("one t[wo] three four") { call("editAction", EditAction.COPY) })
        assertEquals("one t three four", selectActThenDelete("one t[wo] three four") { undoMenuPick(R.string.undo_menu_copy) })
    }

    @Test
    fun `Delete after the emoji or Translate panel was opened and left deletes the selection only`() {
        assertEquals("one t three four", selectActThenDelete("one t[wo] three four") { call("openEmoji"); idle(); call("closeEmoji") })
        assertEquals("one t three four", selectActThenDelete("one t[wo] three four") { call("openTranslate"); idle(); call("leavePanels", false) })
    }

    @Test
    fun `Delete after Case in the Undo menu deletes the selection only`() {
        val text = selectActThenDelete("one t[wo] three four") { undoMenuPick(R.string.undo_menu_case) }
        assertEquals("one t three four", text)
    }

    @Test
    fun `Delete after the app ended the word's composing text as text was selected deletes the selection only`() {
        fresh()
        typeLate("one two three four", lag = 0)
        BaseInputConnection.removeComposingSpans(field.text)
        Selection.setSelection(field.text, "one t".length, "one two".length)
        note()
        reportAll()
        press(DELETE)
        settle()
        assertEquals("one t three four", text())
    }

    @Test
    fun `a selection gone from where the keyboard's edits left it does not keep Delete from picking up the word`() {
        // Copied, then a tap at the end of "two": the tap's report moves the field the keyboard knows.
        selectActThenDelete("one t[wo] three four", keys = emptyList()) { call("editAction", EditAction.COPY) }
        Selection.setSelection(field.text, "one two".length)
        note()
        reportAll()
        events.clear()
        press(DELETE)
        settle()
        assertEquals("one tw three four", text())
        assertEquals(listOf("pick_up two"), events)
        // A held Delete: the second step goes out before the first one's report, and takes the letter before.
        assertEquals("one  three four", selectActThenDelete("one t[wo] three four", keys = listOf(DELETE, DELETE)) {})
    }

    @Test
    fun `the letters left before a deleted selection are not taken for a word typed`() {
        for (marked in listOf("one two three fo[ur]", "one t[wo] three four")) {
            val text = deleteMarked(marked, late = false, then = listOf(SPACE))
            println("$marked, Delete, Space: \"$text\", events $events")
            assertEquals(marked.substringBefore('[') + " " + marked.substringAfter(']'), text)
            assertEquals("$marked: $events", emptyList<String>(), events)
        }
    }

    @Test
    fun `Undo after Delete took a selection brings the selected text back`() {
        assertEquals("one t three four", deleteMarked("one t[wo] three four", late = false))
        assertEquals("no word open", "one two three four", undone())
        assertEquals("one t three four", selectThen(late = false, listOf(DELETE), "one t".length, "one two".length))
        assertEquals("a word open", "one two three four", undone())
    }

    @Test
    fun `Undo after Delete took a selection whose report was late brings the selected text back`() {
        // Each case with no word open and with the last word open (Delete then loses it, #821), its report in time and late.
        val marks = listOf(
            "one t[w]o three four", "one t[wo] three four", "one two three fo[ur]", "on[e t]wo three four",
            "one [two] three four", "one[ two] three four", "[on]e two three four",
        )
        val wrong = ArrayList<String>()
        for (late in listOf(false, true)) for (marked in marks) for (open in listOf(false, true)) {
            val start = marked.indexOf('[')
            val end = marked.indexOf(']') - 1
            val text = marked.replace("[", "").replace("]", "")
            val deleted = if (open) selectThen(late, listOf(DELETE), start, end, typed = text) else deleteMarked(marked, late)
            val back = undone()
            val name = "$marked ${if (open) "word open" else "no word"} ${if (late) "late" else "in time"}"
            println("$name: Delete \"$deleted\", Undo \"$back\"")
            if (back != text) wrong += "$name: Delete \"$deleted\", Undo \"$back\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `Delete and Shift + Delete right after a correction with text selected since delete the selection, its report in time or late`() {
        // The correction's undo is not taken for Delete when the text before the cursor read shows a selection (#838),
        // nor for Shift + Delete, which found the selection itself (#859 review).
        val wrong = ArrayList<String>()
        val keys = listOf(DELETE) + listOf(SpecialKey.DELETE_FORWARD, SpecialKey.DELETE_WORD_FORWARD, SpecialKey.DELETE_SENTENCE_FORWARD)
            .map { DynamicKeyboardView.KeyEvent(special = it) }
        for (key in keys) for (late in listOf(false, true)) for ((range, expected) in mapOf(
            ("a far ".length to "a far \nnext".length) to "a far  words",
            ("a far ".length to "a far \nne".length) to "a far xt words",
            ("a far ".length to "a far \nnext words".length) to "a far ",
        )) {
            fresh()
            prefill("\nnext words")
            typeLate("a fsr ", lag = 0)
            reportAll()
            assertEquals("a far \nnext words", text())
            Selection.setSelection(field.text, range.first, range.second)
            note()
            if (!late) reportAll()
            press(key)
            settle()
            val name = "${key.special} $range ${if (late) "late" else "in time"}"
            println("$name: \"${text()}\"")
            if (text() != expected) wrong += "$name: \"${text()}\", expected \"$expected\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a selection its report shows is deleted by Shift + Delete and by Delete after a correction where the editor's read shows none`() {
        // The editor answers from an old copy with no selection (#843): a report in since the last edit is taken first.
        editor.oldSelection = true
        val forward = listOf(SpecialKey.DELETE_FORWARD, SpecialKey.DELETE_WORD_FORWARD, SpecialKey.DELETE_SENTENCE_FORWARD)
            .map { DynamicKeyboardView.KeyEvent(special = it) }
        val wrong = ArrayList<String>()
        for (key in forward) for ((marked, expected) in mapOf(
            "one t[wo] three four" to "one t three four",
            "one[ two] three four" to "one three four",
        )) {
            val got = deleteMarked(marked, late = false, keys = listOf(key))
            println("${key.special} $marked: \"$got\"")
            if (got != expected) wrong += "${key.special} $marked: \"$got\", expected \"$expected\""
        }
        for (key in listOf(DELETE) + forward) {
            fresh()
            prefill("\nnext words")
            typeLate("a fsr ", lag = 0)
            reportAll()
            assertEquals("a far \nnext words", text())
            Selection.setSelection(field.text, "a far ".length, "a far \nnext".length)
            note()
            reportAll()
            press(key)
            settle()
            println("after a correction, ${key.special}: \"${text()}\"")
            if (text() != "a far  words") wrong += "after a correction, ${key.special}: \"${text()}\", expected \"a far  words\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `Shift + Delete right after a tap that dropped a reported selection deletes after the cursor, the tap's report late or not`() {
        // Reviewer on #869: the report of the selection was taken first, so with the tap's report still on its way the
        // selection, gone already, was deleted as Delete deletes it: the letter before the cursor ("one tw three four").
        val wrong = ArrayList<String>()
        for (special in listOf(SpecialKey.DELETE_FORWARD, SpecialKey.DELETE_WORD_FORWARD, SpecialKey.DELETE_SENTENCE_FORWARD)) {
            val key = DynamicKeyboardView.KeyEvent(special = special)
            val onTime = tapAfterSelection(key, late = false)
            val late = tapAfterSelection(key, late = true)
            println("$special: in time \"$onTime\", the tap's report late \"$late\"")
            if (!onTime.startsWith("one two")) wrong += "$special in time: \"$onTime\", \"two\" not kept"
            if (late != onTime) wrong += "$special, the tap's report late: \"$late\", in time \"$onTime\""
        }
        val letter = tapAfterSelection(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_FORWARD), late = true)
        if (letter != "one twothree four") wrong += "by letter: \"$letter\", expected \"one twothree four\""
        assertEquals(emptyList<String>(), wrong)
    }

    /**
     * "one two three four", "two" selected and its report in; then a tap right after "two", its report held back
     * ([late]) or handed over, and [key]. The field once every report is in.
     */
    private fun tapAfterSelection(key: DynamicKeyboardView.KeyEvent, late: Boolean): String {
        val text = "one two three four"
        fresh()
        field.setText(text)
        Selection.setSelection(field.text, text.length)
        note()
        settle()
        Selection.setSelection(field.text, "one ".length, "one two".length)
        note()
        reportAll()
        tap("one two".length, dropComposing = false)
        if (!late) reportAll()
        press(key)
        settle()
        return text()
    }

    @Test
    fun `in a field that changes what is typed Enter ends a word as Space does`() {
        // The word typed is not found before the cursor as typed, so it is lost before Space or Enter (#821).
        val ended = listOf(SPACE to " ", ENTER to "\n").map { (key, mark) ->
            fresh()
            field.filters = arrayOf(InputFilter.AllCaps())
            typeLate("a teh", lag = 0)
            press(key)
            settle()
            val text = text()
            field.filters = arrayOf()
            println("all capitals, ${if (key == ENTER) "Enter" else "Space"}: \"${text.replace("\n", "\\n")}\", events $events")
            text.removeSuffix(mark)
        }
        assertEquals(ended[0], ended[1])
    }

    @Test
    fun `a letter typed over text selected right after a word's letters replaces the selection`() {
        for (late in listOf(false, true)) {
            val text = deleteMarked("one t[wo] three four", late, keys = listOf(DynamicKeyboardView.KeyEvent(text = "x")))
            println("letter, ${if (late) "late" else "in time"}: \"$text\"")
            assertEquals("one tx three four", text)
        }
    }

    @Test
    fun `a held Delete with no word open reads the field no more often than before`() {
        for (late in listOf(false, true)) {
            fresh()
            field.setText("one two three four ")
            Selection.setSelection(field.text, field.text.length)
            note()
            settle()
            val asked = editor.reads
            // Held: the reports of each step reach the keyboard after the next step, or with [late] not at all until the end.
            repeat(HELD_DELETES) {
                call("timedKey", DELETE)
                idle()
                note()
                if (!late) reportAll()
            }
            val reads = editor.reads - asked
            settle()
            println("held Delete, reports ${if (late) "late" else "in time"}: $reads reads, \"${text()}\"")
            assertTrue("$reads reads", reads <= if (late) HELD_READS_LATE else HELD_READS)
        }
    }

    /**
     * [marked] in the field as for [deleteMarked], the text between the brackets selected with its report
     * in, then [act] at once (no pause), its reports in, and [keys]. The field once every report is in.
     */
    private fun selectActThenDelete(marked: String, keys: List<DynamicKeyboardView.KeyEvent> = listOf(DELETE), act: () -> Unit): String {
        val start = marked.indexOf('[')
        val end = marked.indexOf(']') - 1
        val text = marked.replace("[", "").replace("]", "")
        fresh()
        field.setText(text)
        Selection.setSelection(field.text, text.length)
        note()
        settle()
        Selection.setSelection(field.text, start, end)
        note()
        reportAll()
        events.clear()
        act()
        idle()
        note()
        reportAll()
        for (key in keys) press(key)
        if (keys.isNotEmpty()) settle()
        return text()
    }

    /** The row of the Undo menu named [label], chosen, as a hold on Undo opens the menu. */
    private fun undoMenuPick(label: Int) {
        val method = LlmKeyboardService::class.java.declaredMethods.first { it.name == "editingActions" && it.parameterCount == 0 }
        method.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val rows = method.invoke(service) as List<com.github.dm17ryk.smartaikeyboard.ui.HoldPopup.Row>
        rows.first { it.label == service.getString(label) }.pick()
    }

    /** The toolbar's Undo, every report in: the field after it. */
    private fun undone(): String {
        call("undoTap")
        idle()
        note()
        settle()
        return text()
    }

    /** [deleteMarked] of each marked text of [cases]: the fields Delete left that are not what [cases] expects. */
    private fun wrongDeletes(late: Boolean, cases: Map<String, String>): List<String> = cases.mapNotNull { (marked, expected) ->
        val got = deleteMarked(marked, late)
        println("$marked: \"$got\"")
        if (got != expected) "$marked: \"$got\", expected \"$expected\"" else null
    }

    /**
     * [marked] in the field without its brackets, the cursor at its end, no word open and every report in;
     * then the text between the brackets selected, its report held back ([late]) or handed over, and
     * [keys]. The field once every report is in; [events] has what happened after the selection.
     */
    private fun deleteMarked(
        marked: String,
        late: Boolean,
        keys: List<DynamicKeyboardView.KeyEvent> = listOf(DELETE),
        then: List<DynamicKeyboardView.KeyEvent> = emptyList(),
    ): String {
        val start = marked.indexOf('[')
        val end = marked.indexOf(']') - 1
        val text = marked.replace("[", "").replace("]", "")
        fresh()
        field.setText(text)
        Selection.setSelection(field.text, text.length)
        note()
        settle()
        events.clear()
        Selection.setSelection(field.text, start, end)
        note()
        if (!late) reportAll()
        for (key in keys + then) press(key)
        settle()
        return text()
    }

    /**
     * [typed] typed, its last word open, every report in; then [from] to [to] selected ("two"), its report
     * held back ([late]) or handed over, and [keys]. The field once every report is in.
     */
    private fun selectThen(
        late: Boolean,
        keys: List<DynamicKeyboardView.KeyEvent>,
        from: Int = "one ".length,
        to: Int = "one two".length,
        typed: String = "one two three four",
    ): String {
        fresh()
        typeLate(typed, lag = 0)
        assertEquals(typed, text())
        Selection.setSelection(field.text, from, to)
        note()
        if (!late) reportAll()
        for (key in keys) press(key)
        settle()
        return text()
    }

    /** [name] and [args] called as a tap on the toolbar or in a panel does; its reports join [due]. */
    private fun tapPanel(name: String, vararg args: Any) {
        call(name, *args)
        idle()
        note()
    }

    /** The toolbar gives its place to the suggestions of the word being typed. */
    private fun toolbarTyping(): Boolean {
        val toolbar = field("toolbar")!!
        val state = toolbar.javaClass.getDeclaredField("state").apply { isAccessible = true }.get(toolbar)!!
        return state.javaClass.getDeclaredField("typing").apply { isAccessible = true }.get(state) as Boolean
    }

    /** The panels that open over the keys: how each is opened and closed. */
    private val panels = mapOf<String, Pair<() -> Unit, () -> Unit>>(
        "emoji" to ({ tapPanel("openEmoji") } to { tapPanel("closeEmoji") }),
        "clipboard" to ({ tapPanel("openClipboard") } to { tapPanel("closeClipboard") }),
        "tools" to ({ tapPanel("openTools") } to { tapPanel("closeTools") }),
        "editing" to ({ tapPanel("openEdit") } to { tapPanel("closeEdit") }),
        "style" to ({ tapPanel("openStyle") } to { tapPanel("closeStyle") }),
        "translate" to ({ tapPanel("openTranslate") } to { tapPanel("closeTranslate") }),
        "draw me" to ({ tapPanel("drawMe") } to { tapPanel("closeArt") }),
        "numbers" to ({ press(DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_NUM)) } to { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_ALPHA)) }),
        "symbols" to ({ press(DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_SYM)) } to { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_ALPHA)) }),
    )

    @Test
    fun `a panel opened and closed leaves the word open, and the next key corrects it (#940)`() {
        val wrong = ArrayList<String>()
        for ((name, panel) in panels) for (lag in listOf(0, 99)) for (end in listOf(' ', ',', '\n')) {
            fresh()
            typeLate("a fsr", lag)
            panel.first()
            if (lag == 0) settle()
            panel.second()
            if (lag == 0) settle()
            key(end)
            settle()
            if (text() != "a far$end" || events.none { it == "word fsr>far" }) wrong.add("$name, lag $lag, '$end': \"${text()}\", $events")
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `a word goes on after a panel, with its next letter (#940)`() {
        for ((name, panel) in panels) for (lag in listOf(0, 99)) {
            fresh()
            typeLate("a fs", lag)
            panel.first()
            val letters = name == "numbers" || name == "symbols"
            assertEquals("$name: the word's suggestions shown", letters, toolbarTyping())
            panel.second()
            assertTrue("$name closed: the word's suggestions are back", toolbarTyping())
            typeLate("r ", lag)
            settle()
            assertEquals("$name, lag $lag", "a far ", text())
        }
    }

    /** [typed], the emoji panel opened, and an emoji put in from it, the reports [lag] keys late. */
    private fun typeThenEmoji(typed: String, lag: Int) {
        fresh()
        typeLate(typed, lag)
        tapPanel("openEmoji")
        tapPanel("commitEmoji", "😀")
        if (lag == 0) settle()
    }

    // One case a test: a word put back by hand is learned, and would stay as typed in the next case.

    private fun emojiThenDelete(lag: Int) {
        typeThenEmoji("a fsr", lag)
        assertEquals("a far😀", text())
        press(DELETE)
        settle()
        assertEquals("Delete takes the emoji and the fix", "a fsr", text())
        tapPanel("commitEmoji", "🦄")
        settle()
        assertEquals("the word put back stays", "a fsr🦄", text())
    }

    @Test
    fun `an emoji right after a word puts its fix in first, and Delete takes both back (#940)`() = emojiThenDelete(lag = 0)

    @Test
    fun `an emoji right after a word, reports late, puts its fix in first, and Delete takes both back (#940)`() = emojiThenDelete(lag = 99)

    private fun emojiThenUndo(lag: Int) {
        typeThenEmoji("a fsr", lag)
        assertEquals("a far😀", text())
        assertEquals("a fsr", undone())
    }

    @Test
    fun `the toolbar's Undo takes back an emoji and the fix it put in (#940)`() = emojiThenUndo(lag = 0)

    @Test
    fun `the toolbar's Undo, reports late, takes back an emoji and the fix it put in (#940)`() = emojiThenUndo(lag = 99)

    @Test
    fun `an emoji after a right word leaves it as it is (#940)`() {
        for (lag in listOf(0, 99)) {
            typeThenEmoji("a far", lag)
            assertEquals("lag $lag", "a far😀", text())
            assertEquals("Undo takes the emoji only, lag $lag", "a far", undone())
        }
    }

    private fun emojiAfterUndone(lag: Int) {
        typeLate("a fsr ", lag)
        assertEquals("a far ", text())
        press(DELETE)
        tapPanel("openEmoji")
        tapPanel("commitEmoji", "🦄")
        settle()
        assertEquals("a fsr🦄", text())
    }

    @Test
    fun `an emoji after a word the user put back leaves it as it is (#940)`() = emojiAfterUndone(lag = 0)

    @Test
    fun `an emoji after a word the user put back, reports late, leaves it as it is (#940)`() = emojiAfterUndone(lag = 99)
    @Test
    fun `an emoji inside a word changes none of its letters (#940)`() {
        for (typed in listOf("", "q")) {
            fresh()
            field.setText("hello")
            Selection.setSelection(field.text, 2)
            note()
            settle()
            typeLate(typed, 0)
            tapPanel("openEmoji")
            tapPanel("commitEmoji", "😀")
            settle()
            assertEquals("he${typed}😀llo", text())
        }
    }

    @Test
    fun `an emoji after a tap elsewhere goes where the cursor is and leaves the word (#940)`() {
        for (late in listOf(false, true)) for (dropComposing in listOf(false, true)) {
            fresh()
            typeLate("a fsr", if (late) 99 else 0)
            tapPanel("openEmoji")
            tap(1, dropComposing)
            if (!late) settle()
            tapPanel("commitEmoji", "😀")
            settle()
            assertEquals("late $late, composing dropped $dropComposing", "a😀 fsr", text())
        }
    }

    @Test
    fun `a password keeps what was typed before an emoji (#940)`() {
        // A password field pauses the debug log, which every test of the run shares.
        val paused = DebugLog.paused
        try {
            service.currentInputEditorInfo.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            service.onStartInput(service.currentInputEditorInfo, false)
            service.onStartInputView(service.currentInputEditorInfo, false)
            typeThenEmoji("fsr", 0)
            assertEquals("fsr😀", text())
            press(DELETE)
            settle()
            assertTrue(text(), text().startsWith("fsr") && text().length < "fsr😀".length)
        } finally {
            DebugLog.paused = paused
        }
    }

    @Test
    fun `Enter in a search field does not correct a letter typed at the start of a word (#898)`() {
        reopen("ru")
        service.currentInputEditorInfo.imeOptions = EditorInfo.IME_ACTION_SEARCH
        service.onStartInputView(service.currentInputEditorInfo, false)
        field.setText("умба")
        Selection.setSelection(field.text, 0)
        note()
        settle()
        events.clear()
        key('т')
        reportAll()
        press(ENTER)
        settle()
        assertEquals("тумба", text())
        assertEquals(emptyList<String>(), events.filter { it.startsWith("word ") })
    }

    // ------------------------------------------------ a word ended by a language switch or a paste (#964)

    /** The language key until the keyboard is in [language]; its reports join [due]. [loaded]: each one passed gets its dictionary first. */
    private fun switchTo(language: String, loaded: Boolean = false) {
        repeat(4) {
            if (languageNow() == language) return
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.LANG_NEXT))
            if (loaded) idleUntil("the ${languageNow()} dictionary") { (field("correctors") as CorrectorRepository).get(languageNow()) != null }
        }
        assertEquals(language, languageNow())
    }

    private fun languageNow(): String {
        val method = LlmKeyboardService::class.java.getDeclaredMethod("currentLangCode").apply { isAccessible = true }
        return method.invoke(service) as String
    }

    /** The heap the keyboard counts on for a second language ([CorrectorRepository], #625), whatever this process uses. */
    private fun freeHeap(bytes: Long) {
        CorrectorRepository::class.java.getDeclaredField("freeHeap").apply { isAccessible = true }.set(field("correctors"), { bytes })
    }

    /** "a fsr" typed in English, a switch to Russian, then [end]: once before its dictionary is there, once after. */
    private fun switchThenEnd(lag: Int, loaded: Boolean, end: Char) {
        fresh()
        freeHeap(Long.MAX_VALUE)
        switchTo("en")
        val correctors = field("correctors") as CorrectorRepository
        idleUntil("the en dictionary") { correctors.get("en") != null }
        typeLate("a fsr", lag)
        switchTo("ru", loaded)
        key(end)
        settle()
        assertEquals("lag $lag, loaded $loaded", "a far$end", text())
        assertTrue("$events", "word fsr>far" in events)
    }

    @Test
    fun `a word typed before a language switch is checked in its own language when it ends (#964)`() {
        for (lag in listOf(0, 99)) for (loaded in listOf(false, true)) for (end in listOf(' ', ',', '\n')) switchThenEnd(lag, loaded, end)
    }

    @Test
    fun `with no memory for a second language, the word typed before the switch stays as typed (#964)`() {
        fresh()
        freeHeap(0)
        switchTo("en")
        idleUntil("the en dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        typeLate("a fsr", 0)
        switchTo("ru")
        idleUntil("the ru dictionary") { (field("correctors") as CorrectorRepository).get("ru") != null }
        typeLate(" превет ", 0)
        settle()
        assertEquals("a fsr привет ", text())
    }

    @Test
    fun `after a language switch, Delete puts the word back and the next words are checked in the new language (#964)`() {
        switchThenEnd(lag = 0, loaded = true, end = ' ')
        press(DELETE)
        settle()
        assertEquals("a fsr", text())
        typeLate(" превет ", 0)
        settle()
        assertEquals("a fsr привет ", text())
    }

    @Test
    fun `after a language switch, a tap elsewhere leaves nothing of the ended word's language (#964)`() {
        switchThenEnd(lag = 0, loaded = true, end = ' ')
        val session = field("session") as AutocorrectSession
        assertEquals("Backspace may still bring the word back", "en", session.typedInLanguage)
        tap(1, dropComposing = false)
        settle()
        // The learner asks the session: a word picked at the cursor teaches the language on screen.
        assertSame((field("correctors") as CorrectorRepository).get("ru"), session.corrector())
    }

    @Test
    fun `letters typed after a language switch go on with the word, and nothing is changed at the switch (#964)`() {
        for (lag in listOf(0, 99)) {
            fresh()
            switchTo("en")
            typeLate("fsr", lag)
            switchTo("ru")
            assertEquals("fsr", text())
            typeLate("ж ", lag)
            settle()
            assertEquals("lag $lag", "fsrж ", text())
        }
    }

    @Test
    fun `switched away and back, the word goes on (#964)`() {
        for (lag in listOf(0, 99)) {
            fresh()
            switchTo("en")
            typeLate("a fs", lag)
            switchTo("ru")
            switchTo("en")
            idleUntil("the en dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
            typeLate("r ", lag)
            settle()
            assertEquals("lag $lag", "a far ", text())
        }
    }

    private fun pasteAfterTypo(lag: Int, pasted: String): String {
        fresh()
        typeLate("a fsr", lag)
        call("pasteToolbarText", pasted, false)
        idle()
        note()
        settle()
        return text()
    }

    @Test
    fun `a paste that ends the word puts its fix in first (#964)`() {
        for (lag in listOf(0, 99)) for (pasted in listOf(" and more", "\nmore", ", more", "! x", ". More", "."))
            assertEquals("lag $lag", "a far$pasted", pasteAfterTypo(lag, pasted))
    }

    @Test
    fun `the toolbar's Undo takes a paste and the fix it put in back in one step (#964)`() {
        assertEquals("a far and more", pasteAfterTypo(0, " and more"))
        // One tap is one step of the history: the field is as it was before the paste.
        assertEquals("a fsr", undone())
    }

    @Test
    fun `a paste that goes on with the word leaves it as typed (#964)`() {
        // Each case ends in text the user keeps as it is, so only the first may count on a word not yet learned.
        for (pasted in listOf("more", "2", ".com", "@x.com", "-x", "'s", "/a", ":8080", "\u0301"))
            assertEquals("a fsr$pasted", pasteAfterTypo(0, pasted))
    }

    private fun press(key: DynamicKeyboardView.KeyEvent) {
        call("timedKey", key)
        idle()
        note()
    }

    private fun slideKey(special: SpecialKey) = DynamicKeyboardView.KeyEvent(special = special, count = 1)

    /** An empty field with no word open and every report in, for a test that runs several cases. */
    private fun fresh() {
        settle()
        field.setText("")
        note()
        settle()
        events.clear()
    }

    /** "a fsr " typed with every report [lag] keys late, then the toolbar's Undo at once: the correction goes. */
    private fun toolbarUndo(lag: Int) {
        typeLate("a fsr ", lag = lag)
        assertEquals("a far ", text())
        call("undoTap")
        idle()
        note()
        val undone = text()
        settle()
        assertEquals("a fsr", undone.trimEnd())
        assertEquals("nothing after it changes it", undone, text())
    }

    @Test
    fun `the word typed right after Undo of a letter or a pick, or after Delete, is corrected with reports late (#858)`() {
        val scenes = mapOf<String, (Int) -> Unit>(
            "Undo of a letter" to { lag ->
                typeLate("a fsr x", lag)
                call("undoTap")
                idle()
                note()
                reportBehind(lag)
                typeLate("teh ", lag)
            },
            "Undo of a pick" to { lag ->
                typeLate("a fa", lag)
                settle() // the strip is read before the pick
                setField("suggestionsWord", "fa")
                call("onSuggestionPicked", SuggestionStripView.Item("far"))
                idle()
                note()
                reportBehind(lag)
                call("undoTap")
                idle()
                note()
                reportBehind(lag)
                typeLate(" teh ", lag)
            },
            "a stray letter deleted" to { lag ->
                typeLate("a far x", lag)
                key(null)
                reportBehind(lag)
                typeLate("teh ", lag)
            },
        )
        val wrong = ArrayList<String>()
        for ((name, scene) in scenes) {
            var onTime: String? = null
            for (split in listOf(false, true)) for (lag in 0..5) {
                fresh()
                // Nothing a run learned (a word kept as typed) changes the next.
                (field("learner") as FinalEditLearner).newField()
                en().personal = com.github.dm17ryk.smartaikeyboard.engine.PersonalModel("en")
                splitReports = split
                scene(lag)
                settle()
                splitReports = false
                val got = text()
                val reference = onTime ?: got.also { onTime = it }
                println("$name, ${if (split) "split" else "whole"}, $lag keys late: \"$got\"")
                if (!got.endsWith("the ")) wrong += "$name, ${if (split) "split" else "whole"}, $lag keys late: \"$got\", the last word not corrected"
                if (got != reference) wrong += "$name, ${if (split) "split" else "whole"}, $lag keys late: \"$got\", in time \"$reference\""
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    // ------------------------------------------------------------------ helpers

    /** Hands over the reports due but those of the newest [lag] keys. */
    private fun reportBehind(lag: Int) {
        while (due.size > lag * (if (splitReports) 2 else 1)) report(due.removeFirst())
    }

    private fun text() = field.text.toString()

    /** "a fsr" typed, reports swallowed, and a tap in front of the word reported just as a late one of the keyboard's. */
    private fun tapJustAsLate() {
        typeLate("a ", lag = 99)
        val afterSpace = due.last()
        typeLate("fsr", lag = 99)
        due.clear()
        tap("a ".length, dropComposing = true)
        due.clear()
        report(afterSpace)
    }

    /** "a so," typed, two of its reports handed over, a tap before the comma, and the rest merged into the tap's report. */
    private fun tapMergedBeforeComma() {
        typeLate("a so,", lag = 99)
        assertEquals("a so,", text())
        repeat(2) { report(due.removeFirst()) }
        tap("a so".length, dropComposing = true)
        mergeDue()
    }

    /** The editor hands over only the last report due: the earlier ones are merged into it. */
    private fun mergeDue() {
        val lastDue = due.last()
        due.clear()
        report(lastDue)
    }

    /** The field holds [after] already, the cursor at its start. */
    private fun prefill(after: String) {
        field.setText(after)
        Selection.setSelection(field.text, 0)
        note()
        reportAll()
        pause()
    }

    /** A slide on Delete over one word: [special] shows it selected, or deletes it. */
    private fun slide(special: SpecialKey) {
        call("timedKey", DynamicKeyboardView.KeyEvent(special = special, count = 1))
        idle()
        note()
        reportAll()
    }

    /**
     * The whole field rewritten in capitals the way Fix & style and the one-tap fixes write (#289): the
     * text read around the selection the keyboard has, and put back at the offsets that selection gives.
     */
    private fun rewriteUpper() {
        val hostClass = Class.forName(LlmKeyboardService::class.java.name + "\$TextCheckHost")
        val host = hostClass.getDeclaredConstructor(LlmKeyboardService::class.java)
            .apply { isAccessible = true }.newInstance(service) as TextCheckController.Host
        val ic = host.inputConnection!!
        val read = RewriteEdit.read(ic, host.selStart, host.selEnd) ?: error("no field read")
        val scope = (RewriteEdit.pick(read) as RewriteEdit.Pick.Ok).scope
        check(RewriteEdit.write(ic, read, RewriteEdit.Edit(scope.start, scope.end, scope.text.uppercase()))) { "not written" }
        idle()
        note()
        reportAll()
    }

    private fun setField(name: String, value: Any?) {
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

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

    private fun en() = (field("correctors") as CorrectorRepository).get("en")!!

    /** Every report in, a pause, and the reports of what the pause did. */
    private fun settle() {
        reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        reportAll()
    }

    /** The app sends the message: it empties the field. */
    private fun send() {
        field.setText("")
        note()
        settle()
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

    /**
     * The field's connection, with Delete and Enter key events done as the editor does them: the harness
     * has no window to send them through. [reads] counts the reads of the field.
     */
    private inner class DeleteKeys(target: InputConnection) : InputConnectionWrapper(target, true) {
        var reads = 0
        /** The reads of the selection alone (getExtractedText of a few characters), counted in [reads] too. */
        var extracted = 0

        /** The reads of the whole field, the undo history's (getExtractedText of all of it), counted in [reads] too. */
        var whole = 0

        /** getSurroundingText answers from an old copy: the text, with no selection, the cursor at the selection's end. */
        var oldSelection = false

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            val del = event.keyCode == KeyEvent.KEYCODE_DEL
            if (event.action != KeyEvent.ACTION_DOWN || !del && event.keyCode != KeyEvent.KEYCODE_ENTER) return super.sendKeyEvent(event)
            val text = field.text
            val a = minOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            val b = maxOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            when {
                !del -> text.replace(a, b, "\n")
                a != b -> text.delete(a, b)
                a > 0 -> text.delete(a - 1, a)
            }
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = super.getTextBeforeCursor(n, flags).also { reads++ }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = super.getTextAfterCursor(n, flags).also { reads++ }
        override fun getSelectedText(flags: Int): CharSequence? = super.getSelectedText(flags).also { reads++ }
        override fun getCursorCapsMode(reqModes: Int): Int = super.getCursorCapsMode(reqModes).also { reads++ }
        override fun getExtractedText(request: android.view.inputmethod.ExtractedTextRequest?, flags: Int): android.view.inputmethod.ExtractedText? =
            super.getExtractedText(request, flags).also { reads++; if ((request?.hintMaxChars ?: 0) < SELECTION_CHARS) extracted++ else whole++ }
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): android.view.inputmethod.SurroundingText? {
            val read = super.getSurroundingText(beforeLength, afterLength, flags).also { reads++ }
            if (!oldSelection || read == null) return read
            return android.view.inputmethod.SurroundingText(read.text, read.selectionEnd, read.selectionEnd, read.offset)
        }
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

    private companion object {
        val DELETE = DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)
        val ENTER = DynamicKeyboardView.KeyEvent(special = SpecialKey.ENTER)
        /** The reads of a Delete and an Enter at the end of an open word before #821. */
        const val DELETE_READS = 2
        const val ENTER_READS = 8
        val SPACE = DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
        /** Deletes of a held Delete: the space, the word "four" and the space before it. */
        const val HELD_DELETES = 6
        /** The reads of [HELD_DELETES] with no word open before #837, their reports in time and late. */
        const val HELD_READS = 18
        const val HELD_READS_LATE = 12
        /** The reads of a Shift + Delete at the cursor, every report in, before #838. */
        const val FORWARD_READS = 2
        /** The reads of a slide's first step at the end of an open word and after a space, every report in, before #792. */
        const val SLIDE_READS_WORD = 2
        const val SLIDE_READS = 2
        /** A getExtractedText that asks for fewer characters wants the selection, not the text. */
        const val SELECTION_CHARS = 1000
    }
}
