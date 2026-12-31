package com.github.dm17ryk.smartaikeyboard.ime

import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * The keyboard waits for a slow editor no longer than [ReadLimit] lets it (#782). The editor here is a
 * real EditText whose reads take as long as the test says (the clock moves by that much), as an app that
 * is busy answers them; Android itself waits up to 2 s for each. Keys must stay short, and the text
 * must be what was typed, whatever the reads give.
 */
@RunWith(RobolectricTestRunner::class)
class ReadLimitServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var editor: SlowConnection
    /** The session's `word` events: what was typed, what went in. */
    private val words = ArrayList<Map<String, Any?>>()
    private var reportedStart = 0
    private var reportedEnd = 0
    /** Reports are handed to the keyboard after each key; false: the app is too busy to send them. */
    private var reporting = true

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        editor = SlowConnection(field.onCreateInputConnection(EditorInfo())!!)
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE
        }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        idle()
        session().trace = { event, fields -> if (event == "word") words.add(fields.toMap()) }
    }

    @After
    fun tearDown() = keyboard.close()

    // ------------------------------------------------------------------ an editor that stays slow

    @Test
    fun `with reads of two seconds no key waits longer than the limit and one read, and the text is as typed`() {
        val typed = "Hi there, the wrold"
        val keys = keysOf(typed) + listOf(DEL, DEL, ENTER) + keysOf("ok") + listOf(SPACE)
        editor.slowMs = SLOW_MS
        reporting = false // a busy app sends its reports when it is free again
        val times = keys.map { pressTimed(it) }
        reportAll()
        println("key times: $times")
        assertTrue("a key took ${times.max()} ms", times.all { it <= ReadLimit.LIMIT_MS + SLOW_MS })
        assertEquals("Hi there, the wro\nok ", field.text.toString())
        assertTrue("nothing corrected: $words", words.none { it["corrected"] == true })
    }

    @Test
    fun `with reads of two seconds at most one of ten quick keys waits for the editor`() {
        editor.slowMs = SLOW_MS
        for (reports in listOf(false, true)) {
            fresh()
            editor.slowMs = SLOW_MS
            reporting = reports
            val times = keysOf("abcdefghij").map { pressTimed(it) }
            println("reports $reports: $times")
            val slow = times.count { it > ReadLimit.LIMIT_MS }
            // With reports on time, the report after the first cut ends its pause: the next key may wait
            // once more, then the pauses only time ends (2 s, 4 s) hold.
            assertTrue("reports $reports: $slow slow keys of ten: $times", slow <= if (reports) 2 else 1)
            reportAll()
            assertEquals("abcdefghij", field.text.toString())
        }
    }

    @Test
    fun `a pick, an emoji and a slide with reads of two seconds wait no longer than the limit and one read`() {
        // A pick from the strip, shown while the editor was quick.
        type("helo")
        settle()
        suggestionsFor("helo")
        editor.slowMs = SLOW_MS
        val pick = timed { call("onSuggestionPicked", SuggestionStripView.Item("hello")) }
        reportAll()
        println("pick: $pick ms, \"${field.text}\"")
        assertTrue("$pick ms", pick <= ReadLimit.LIMIT_MS + SLOW_MS)
        // The pick's one slow read is let through, so the pick is made.
        assertEquals("hello ", field.text.toString())

        // An emoji from the panel goes in where the cursor is.
        fresh()
        type("ok ")
        settle()
        editor.slowMs = SLOW_MS
        val emoji = timed { call("commitEmoji", "😀") }
        reportAll()
        assertTrue("$emoji ms", emoji <= ReadLimit.LIMIT_MS + SLOW_MS)
        assertEquals("ok 😀", field.text.toString())

        // A slide from Delete: the first takes its word with one slow read; the second
        // comes in the pause, reads nothing and so deletes nothing.
        fresh()
        type("one two")
        settle()
        editor.slowMs = SLOW_MS
        val slide = pressTimed(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD, count = 1))
        val again = pressTimed(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD, count = 1))
        reportAll()
        println("slide: $slide, $again ms, \"${field.text}\"")
        assertTrue("$slide, $again ms", slide <= ReadLimit.LIMIT_MS + SLOW_MS && again <= ReadLimit.LIMIT_MS + SLOW_MS)
        assertEquals("one ", field.text.toString())
    }

    // ------------------------------------------------------------------ an editor slow once

    @Test
    fun `an editor slow once corrects again within the next word`() {
        type("I think ")
        editor.slowReads = 1 // one read, then quick again
        editor.slowMs = SLOW_MS
        type("the wrold is ")
        settle()
        println("slow once: \"${field.text}\", ${words.map { it["typed"] to it["committed"] }}")
        assertEquals("I think the world is ", field.text.toString())
    }

    // ------------------------------------------------------------------ editors that are not slow

    @Test
    fun `an editor that answers null at once is never cut`() {
        editor.nothing = true
        type("Hi there wrold ")
        assertEquals(0, limit().cuts)
        assertTrue("\"${field.text}\"", field.text.toString().startsWith("Hi there"))
    }

    @Test
    fun `reads of up to 180 ms a key change nothing`() {
        val text = "Hi there, the wrold is a big place. Thsi is it"
        type(text)
        settle()
        val quick = field.text.toString()
        val quickWords = words.map { listOf(it["typed"], it["committed"], it["corrected"]) }
        fresh()
        words.clear()
        editor.slowMs = 45 // a key makes up to four reads: 180 ms
        type(text)
        settle()
        assertEquals(0, limit().cuts)
        assertEquals(quick, field.text.toString())
        assertEquals(quickWords, words.map { listOf(it["typed"], it["committed"], it["corrected"]) })
    }

    // ------------------------------------------------------------------ #838: a Delete whose read was cut

    @Test
    fun `a Delete whose read is cut, with text selected and its report late, deletes the selection only`() {
        val wrong = ArrayList<String>()
        for (quick in 0..6) {
            fresh()
            field.setText("one two three four")
            Selection.setSelection(field.text, field.text.length)
            note()
            settle()
            reporting = false
            Selection.setSelection(field.text, "one two three fo".length, field.text.length)
            note() // the user's selection; its report is late
            editor.quickReads = quick
            editor.slowMs = SLOW_MS
            pressTimed(DEL)
            editor.slowMs = 0
            reporting = true
            settle()
            println("$quick reads in time: \"${field.text}\"")
            if (field.text.toString() != "one two three fo") wrong += "$quick reads in time: \"${field.text}\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a Delete at a word end takes one letter whatever the reads, and picks the word up with reads of up to 130 ms`() {
        // A cut read is taken as text maybe selected (#838): the word is left closed then, its letter still deleted.
        // Measured: of these 48 Deletes, 8 picked up nothing before #838 and 11 after (steady 200 and 250 ms after a pause, 400 ms every third read).
        val wrong = ArrayList<String>()
        var all = 0
        var lostAll = 0
        for (every in listOf(0, 2, 3)) for (slow in listOf(50L, 80L, 100L, 130L, 150L, 200L, 250L, 400L)) {
            val got = ArrayList<String>()
            for (typing in listOf(false, true)) {
                fresh()
                if (typing) {
                    editor.slowMs = slow
                    editor.slowEvery = every
                    type("one two three ")
                    pressTimed(DEL)
                } else {
                    field.setText("one two three")
                    Selection.setSelection(field.text, field.text.length)
                    note()
                    settle()
                    editor.slowMs = slow
                    editor.slowEvery = every
                }
                val cutsBefore = limit().cuts
                pressTimed(DEL)
                val picked = session().currentWord
                val text = field.text.toString()
                editor.slowMs = 0
                settle()
                all++
                if (picked.isEmpty()) lostAll++
                val scene = "every ${if (every == 0) 1 else every} read of $slow ms, ${if (typing) "typing" else "after a pause"}"
                got += "$scene: picked \"$picked\", text \"$text\", cut ${limit().cuts - cutsBefore}"
                if (text != "one two thre") wrong += "$scene: \"$text\""
                if (slow <= 130 && picked != "thre") wrong += "$scene: picked \"$picked\""
            }
            println(got.joinToString("; "))
        }
        println("no pick-up in $lostAll of $all")
        assertEquals(emptyList<String>(), wrong)
    }

    // ------------------------------------------------------------------ a tap still to be reported

    @Test
    fun `a key after a tap still to be reported goes where the cursor went, however the reads are cut`() {
        val scenes = mapOf<String, List<DynamicKeyboardView.KeyEvent>>(
            "letter" to keysOf("s"),
            "space" to listOf(SPACE),
            "comma" to keysOf(","),
            "delete" to listOf(DEL),
            "letters" to keysOf("st"),
        )
        for ((name, keys) in scenes) {
            val want = tapThen(keys, quickReads = -1)
            for (quick in 0..4) {
                val got = tapThen(keys, quickReads = quick)
                assertEquals("$name, $quick reads in time", want, got)
            }
        }
    }

    /** "one two" typed, a tap after "one" still to be reported, then [keys]; reads slow after the first [quickReads] (-1: never). */
    private fun tapThen(keys: List<DynamicKeyboardView.KeyEvent>, quickReads: Int): String {
        fresh()
        type("one two")
        settle()
        field.setSelection(3) // the tap; its report has not come yet
        if (quickReads >= 0) {
            editor.quickReads = quickReads
            editor.slowMs = SLOW_MS
        }
        reporting = false
        keys.forEach { pressTimed(it) }
        editor.slowMs = 0
        reportAll()
        return field.text.toString()
    }

    // ------------------------------------------------------------------ found in the review of #804

    @Test
    fun `Undo with one slow read anywhere leaves nothing selected, and the next letter types after the text`() {
        for (before in listOf("one two teh ", "one two three ")) {
            val want = undoThenX(before, quickReads = -1)
            for (quick in 0..14) {
                val got = undoThenX(before, quick)
                // Undone as with a quick editor, or not undone at all: "x" after the text as it was.
                assertTrue("\"$before\", read ${quick + 1} slow: \"$got\", quick \"$want\"", got == want || got == shown + "x")
            }
        }
    }

    /** The field before the last Undo of [undoThenX]. */
    private var shown = ""

    /** [before] typed, Undo with one read of [TAP_CUT_MS] after the first [quickReads] (-1: none slow), then "x". */
    private fun undoThenX(before: String, quickReads: Int): String {
        fresh()
        type(before)
        settle()
        shown = field.text.toString()
        if (quickReads >= 0) {
            editor.quickReads = quickReads
            editor.slowReads = 1
            editor.slowMs = TAP_CUT_MS
        }
        call("undoTap")
        note()
        reportAll()
        val text = field.text
        assertEquals("nothing selected after Undo of \"$before\"", Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
        editor.slowMs = 0
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
        type("x")
        settle()
        return field.text.toString()
    }

    @Test
    fun `an Undo or Redo given up with reports late leaves the cursor where it was, and the history as it was`() {
        val scenes = mapOf<String, () -> String>(
            // The last reported cursor is before "three ": Undo must not put the next letter there.
            "undo, a step unreported" to { type("one two "); settle(); reporting = false; type("three "); "undoTap" },
            // "teh " corrected to "the ", the space's report still to come.
            "undo, a correction one report late" to { type("one two teh"); settle(); reporting = false; type(" "); "undoTap" },
            "redo, reports held" to {
                type("one two "); settle(); reporting = false; type("three ")
                call("undoTap"); note()
                "redoTap"
            },
        )
        for ((name, scene) in scenes) {
            // What a quick editor makes of each field the tap starts from. That can change on the way: an
            // Undo of a correction kept in two messages teaches the word, which is then not corrected.
            val wants = HashMap<String, String>()
            lateThenX(scene, quickReads = -1)
            wants[start] = lateResult
            for (quick in 0..10) {
                val got = lateThenX(scene, quick)
                val notDone = shown
                val from = start
                val want = wants.getOrPut(from) {
                    lateThenX(scene, quickReads = -1)
                    assertEquals("$name: the field the quick tap starts from", from, start)
                    lateResult
                }
                assertTrue("$name, read ${quick + 1} slow: \"$got\", quick \"$want\", not done \"$notDone\"", got == want || got == notDone)
            }
        }
    }

    /** The field [lateThenX] tapped in, and what it gave. */
    private var start = ""
    private var lateResult = ""

    /**
     * [scene] (which holds the reports back and names the tap), the tap with one read of [TAP_CUT_MS] after the
     * first [quickReads] (-1: none slow), then "x" with the reports still held. [shown] is the field
     * before the tap with "x" at its cursor. A tap that changed nothing must not clear the history.
     */
    private fun lateThenX(scene: () -> String, quickReads: Int): String {
        fresh()
        val tap = scene()
        val text = field.text.toString()
        start = text
        val at = Selection.getSelectionEnd(field.text)
        shown = text.substring(0, at) + "x" + text.substring(at)
        val had = history().canUndo || history().canRedo
        if (quickReads >= 0) {
            editor.quickReads = quickReads
            editor.slowReads = 1
            editor.slowMs = TAP_CUT_MS
        }
        call(tap)
        note()
        val after = field.text
        assertEquals("nothing selected after $tap", Selection.getSelectionStart(after), Selection.getSelectionEnd(after))
        if (had && after.toString() == text) assertTrue("the history cleared by $tap that did nothing", history().canUndo || history().canRedo)
        editor.slowMs = 0
        pressTimed(keysOf("x").single())
        reporting = true
        settle()
        lateResult = field.text.toString()
        return lateResult
    }

    @Test
    fun `an Undo of a correction whose read of the field is cut keeps the correction for the next Undo`() {
        // Found in the review of #804 (#810): the tap's own read went through, the read of the field as the
        // correction left it was cut. Nothing is written, and the correction is still there to take back.
        type("one two teh")
        settle()
        type(" ")
        assertEquals("one two the ", field.text.toString())
        editor.slowMs = TAP_CUT_MS
        editor.slowAfterExtracted = true
        call("undoTap")
        note()
        reportAll()
        assertEquals("nothing written", "one two the ", field.text.toString())
        editor.slowMs = 0
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
        call("undoTap")
        note()
        reportAll()
        assertEquals("one two teh", field.text.toString().trimEnd())
    }

    @Test
    fun `the tools read an editor that answers null at once for nothing after the cursor`() {
        type("one two")
        settle()
        val nothingAfter = object : InputConnectionWrapper(connection(), false) {
            override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = null
            override fun getSelectedText(flags: Int): CharSequence? = null
        }
        val read = RewriteEdit.read(nothingAfter, 7, 7)
        assertEquals("one two", read?.before)
        assertEquals("", read?.after)
        assertEquals("", read?.selected)
        // The keyboard's own connection, its reads not cut: the same.
        editor.nothingAfter = true
        val own = RewriteEdit.read(connection(), 7, 7)
        editor.nothingAfter = false
        assertEquals("one two", own?.before)
        assertEquals("", own?.after)
    }

    @Test
    fun `the tools read the field right from an editor that answers the text around the selection its own way`() {
        val text = "one two three four "
        type(text)
        settle()
        field.setSelection(4, 7)
        note()
        settle()
        // What the three reads give; an answer in one read that does not agree with the selection is not taken.
        val threeReads = object : InputConnectionWrapper(connection(), false) {
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? = null
        }
        val want = RewriteEdit.read(threeReads, 4, 7)
        assertEquals(RewriteEdit.Field("one ", "two", " three four ", 4, 7), want)
        val styled = SpannableString(text).apply {
            setSpan(StyleSpan(Typeface.BOLD), 4, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            BaseInputConnection.setComposingSpans(this)
        }
        val answers = mapOf(
            "cut short before the selection" to SurroundingText(text.substring(2), 2, 5, -1),
            "its selection one further on" to SurroundingText(text, 5, 8, -1),
            "a selection of another length" to SurroundingText(text, 4, 6, -1),
            "a wrong offset in the field" to SurroundingText(text, 4, 7, 3),
            "a selection outside its text" to SurroundingText("one", 4, 7, -1),
            "styled text" to SurroundingText(styled, 4, 7, 0),
            "the selection backwards" to SurroundingText(text, 7, 4, 0),
        )
        for ((name, answer) in answers) {
            var aside = 0
            val own = object : InputConnectionWrapper(connection(), false) {
                override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText = answer
                override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = super.getTextBeforeCursor(n, flags).also { aside++ }
            }
            assertEquals(name, want, RewriteEdit.read(own, 4, 7))
            println("$name: ${if (aside == 0) "taken in one read" else "read in three"}")
        }
        // With its offset, the answer tells where the editor has the selection now, newer than the report (#834);
        // with no selection known (-1) such an answer is taken, and so are three reads whose text before the
        // cursor reaches the field's start: its length is where the selection is (#842).
        val newer = object : InputConnectionWrapper(connection(), false) {
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText = SurroundingText(text, 8, 13, 0)
        }
        assertEquals(RewriteEdit.Field("one two ", "three", " four ", 8, 13), RewriteEdit.read(newer, 4, 7))
        assertEquals(RewriteEdit.Field("one two ", "three", " four ", 8, 13), RewriteEdit.read(newer, -1, -1))
        assertEquals(want, RewriteEdit.read(threeReads, -1, -1))
        assertEquals(want, RewriteEdit.read(threeReads, 2, 5))
        // A report that can be right for an editor that caps its text: the editor is asked, and says 4 (#843).
        assertEquals(want, RewriteEdit.read(threeReads, 9, 12))
        assertEquals(null, RewriteEdit.read(threeReads, -1, -1, window = 3))
        // More than asked for: left out as the three reads leave it.
        val whole = object : InputConnectionWrapper(connection(), false) {
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText = SurroundingText(text, 4, 7, 0)
        }
        assertEquals(RewriteEdit.Field("ne ", "two", " th", 4, 7), RewriteEdit.read(whole, 4, 7, window = 3))
        assertEquals(RewriteEdit.read(threeReads, 4, 7, window = 3), RewriteEdit.read(whole, 4, 7, window = 3))
        // An editor that answers right is read once.
        val asked = editor.answered
        assertEquals(want, RewriteEdit.read(connection(), 4, 7))
        assertEquals("reads of an editor that answers right", 1, editor.answered - asked)
    }

    @Test
    fun `after a tap at the word's end still to be reported and a slow cursor read, the next key does not put the word in again`() {
        for ((key, want) in listOf(DEL to "ok hel", keysOf("x").single() to "ok helox", SPACE to "ok helo ")) {
            fresh()
            type("ok hel")
            settle()
            reporting = false // the report of "o" is still to come
            pressTimed(keysOf("o").single())
            // A tap right at the word's end: the editor drops the composing text and keeps the cursor.
            BaseInputConnection.removeComposingSpans(field.text)
            editor.slowReads = 1 // the key's first read, the cursor's, is slow; the rest are cut
            editor.slowMs = SLOW_MS
            pressTimed(key)
            editor.slowMs = 0
            reporting = true
            settle()
            assertEquals(want, field.text.toString())
        }
        // A pick from the strip for that word is not made: the word is no longer known to be there.
        fresh()
        type("ok hel")
        settle()
        reporting = false
        pressTimed(keysOf("o").single())
        suggestionsFor("helo")
        BaseInputConnection.removeComposingSpans(field.text)
        editor.slowReads = 1
        editor.slowMs = SLOW_MS
        call("onSuggestionPicked", SuggestionStripView.Item("hello"))
        editor.slowMs = 0
        reporting = true
        note()
        settle()
        assertTrue("\"${field.text}\"", field.text.toString() in setOf("ok helo", "ok hello "))
    }

    @Test
    fun `the tools read nothing when one of their reads goes unanswered`() {
        type("one two three four ")
        settle()
        field.setSelection(4, 7)
        note()
        settle()
        // In one read (Android 12 and up), and in three where the editor does not give the text around the cursor.
        for (noSurrounding in listOf(false, true)) {
            for (slow in 0..2) {
                editor.noSurrounding = noSurrounding
                editor.quickReads = slow
                editor.slowReads = 1
                editor.slowMs = SLOW_MS
                val read = RewriteEdit.read(connection(), 4, 7)
                editor.slowMs = 0
                editor.noSurrounding = false
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
                val case = "read ${slow + 1} slow${if (noSurrounding) ", three reads" else ""}: $read"
                assertTrue(case, read == null || read.selected == "two" && read.before == "one " && read.after.startsWith(" three"))
            }
        }
    }

    @Test
    fun `a word begun while the reads were cut is not corrected inside an address`() {
        val want = addressThenTypo(quickReads = -1)
        for (quick in 0..4) assertEquals("read ${quick + 1} slow", want, addressThenTypo(quick))
    }

    /** "see visit. now", the cursor put after "visit.", "teh " typed with one read of 2 s after the first [quickReads]. */
    private fun addressThenTypo(quickReads: Int): String {
        fresh()
        type("see visit. now")
        settle()
        field.setSelection(10)
        note()
        settle()
        if (quickReads >= 0) {
            editor.quickReads = quickReads
            editor.slowReads = 1
            editor.slowMs = SLOW_MS
        }
        type("teh ")
        editor.slowMs = 0
        settle()
        return field.text.toString()
    }

    @Test
    fun `a read put off is not tried again while nothing happens`() {
        editor.slowMs = SLOW_MS
        type("the wrold is ")
        settle()
        val asked = editor.answered
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        assertEquals("reads in an idle minute", asked, editor.answered)
    }

    @Test
    fun `with every second read slow, a quick read between does not cut the pauses short`() {
        editor.slowEvery = 2
        editor.slowMs = SLOW_MS
        val times = keysOf("the quick brown fox jumps over it").map { pressTimed(it) }
        println("every second read slow: $times")
        val slow = times.count { it > ReadLimit.LIMIT_MS }
        assertTrue("$slow slow keys of ${times.size}: $times", slow <= 4)
    }

    // ------------------------------------------------------------------ Undo and Redo (#808)

    @Test
    fun `Undo and Redo with reads of 300 to 1100 ms wait no longer than the tap limit and one read, and do the step or nothing`() {
        for (tap in listOf("undoTap", "redoTap")) {
            historyScene(tap)
            call(tap)
            note()
            settle()
            val want = field.text.toString()
            for (slow in listOf(300L, 450L, 750L, 1100L)) {
                historyScene(tap)
                val text = field.text.toString()
                val sel = selection()
                val steps = history().undoSteps to history().redoSteps
                editor.slowMs = slow
                val took = timed { call(tap) }
                note()
                editor.slowMs = 0
                reportAll()
                val got = field.text.toString()
                println("$tap, reads of $slow ms: $took ms, \"$got\"")
                assertTrue("$tap, reads of $slow ms: $took ms", took <= ReadLimit.TAP_LIMIT_MS + slow)
                // Two reads that use up the tap's time cut it long before its edits: it does nothing.
                if (got == want && slow * 2 < ReadLimit.TAP_LIMIT_MS) continue
                assertEquals("$tap, reads of $slow ms", text, got)
                assertEquals("$tap, reads of $slow ms", sel, selection())
                assertEquals("$tap, reads of $slow ms", steps, history().undoSteps to history().redoSteps)
                // The app quick again: the tap does what it does in a quick editor.
                call(tap)
                note()
                settle()
                assertEquals("$tap after reads of $slow ms", want, field.text.toString())
            }
        }
    }

    @Test
    fun `with steady reads of 80, 130 and 200 ms an Undo, a Redo and an Undo of a correction work on the first tap`() {
        // Found in the review of #827: with a key's limit for the tap, reads of 70 to 130 ms, at which typing
        // and corrections still work, left every Undo doing nothing.
        for (tap in listOf("undoTap", "redoTap")) {
            historyScene(tap)
            call(tap)
            note()
            settle()
            val want = field.text.toString()
            for (slow in listOf(80L, 130L, 200L)) {
                historyScene(tap)
                editor.slowMs = slow
                val took = timed { call(tap) }
                note()
                editor.slowMs = 0
                settle()
                println("$tap, reads of $slow ms: $took ms")
                assertEquals("$tap, reads of $slow ms ($took ms)", want, field.text.toString())
            }
        }
        // An Undo of a correction teaches the word typed, which is then not corrected again: each run has a
        // typo of its own, the first with a quick editor.
        val typos = listOf("teh", "wrold", "becuase", "recieve")
        for ((i, slow) in listOf(0L, 80L, 130L, 200L).withIndex()) {
            val typo = typos[i]
            fresh()
            type("one two $typo")
            settle()
            type(" ")
            settle()
            assertTrue("\"$typo\" corrected: \"${field.text}\"", session().correctionToTakeBack != null)
            editor.slowMs = slow
            val took = timed { call("undoTap") }
            note()
            editor.slowMs = 0
            settle()
            println("Undo of a correction, reads of $slow ms: $took ms")
            assertEquals("Undo of a correction, reads of $slow ms ($took ms)", "one two $typo", field.text.toString())
        }
    }

    @Test
    fun `an Undo the read limit cut starts no pause, so the next key reads the editor`() {
        type("one two three ")
        settle()
        reporting = false // no report to end a pause
        // A key cut, for comparison: the next key, in its pause, reads nothing.
        editor.slowMs = SLOW_MS
        pressTimed(keysOf("x").single())
        editor.slowMs = 0
        var asked = editor.answered
        pressTimed(keysOf("y").single())
        assertEquals("reads of a key in a key's pause", asked, editor.answered)
        // An Undo cut: no pause.
        fresh()
        type("one two three ")
        settle()
        reporting = false
        val cuts = limit().cuts
        editor.slowMs = TAP_CUT_MS
        call("undoTap")
        note()
        editor.slowMs = 0
        assertEquals("the Undo was cut", cuts + 1, limit().cuts)
        assertEquals("one two three ", field.text.toString())
        assertFalse("reads refused after the Undo", limit().refusing)
        asked = editor.answered
        pressTimed(keysOf("x").single())
        assertTrue("the key after the Undo read nothing", editor.answered > asked)
        reporting = true
        settle()
        assertEquals("one two three x", field.text.toString())
    }

    @Test
    fun `with a quick editor an Undo, a Redo and an Undo of a correction read the editor eight times at most`() {
        val scenes = mapOf(
            "undoTap" to { historyScene("undoTap") },
            "redoTap" to { historyScene("redoTap") },
            "undoTap of a correction" to { fresh(); type("one two teh"); settle(); type(" "); settle() },
        )
        for ((name, scene) in scenes) {
            scene()
            val text = field.text.toString()
            val asked = editor.answered
            call(name.substringBefore(' '))
            val reads = editor.answered - asked
            note()
            settle()
            println("$name: $reads reads")
            assertTrue("$name: \"${field.text}\"", field.text.toString() != text)
            // Twelve before #808: the field was read whole three times, three reads each.
            assertTrue("$name: $reads reads", reads <= 8)
        }
    }

    @Test
    fun `an Undo with one slow read anywhere keeps the history, so Redo puts the step back`() {
        var owed = 0
        for (nullBack in listOf(0, 3)) {
            for (quick in 0..10) {
                fresh()
                type("one two three ")
                settle()
                val text = field.text.toString()
                // [nullBack]: the read-back's one read of the editor's text gives nothing, so the field is read whole.
                editor.nullExtracted = nullBack
                editor.quickReads = quick
                editor.slowReads = 1
                editor.slowMs = TAP_CUT_MS
                call("undoTap")
                if (field("readOwed") == true) owed++
                note()
                reportAll()
                val undone = field.text.toString()
                editor.slowMs = 0
                editor.nullExtracted = 0
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
                val case = "read ${quick + 1} slow, the read-back's text read ${if (nullBack > 0) "empty" else "given"}"
                if (undone == text) {
                    assertTrue("$case: the history lost by an Undo that did nothing", history().canUndo)
                    continue
                }
                call("redoTap")
                note()
                settle()
                assertEquals(case, text, field.text.toString())
            }
        }
        assertTrue("no read-back was cut", owed > 0)
    }

    @Test
    fun `an Undo whose read-back was cut does not claim a step the app took away`() {
        var owed = 0
        for (quick in 0..10) {
            fresh()
            type("one two three ")
            settle()
            // The read-back's one read of the editor's text (the third getExtractedText) gives nothing, and
            // one read after it is slow: the field is not read back whole.
            editor.nullExtracted = 3
            editor.quickReads = quick
            editor.slowReads = 1
            editor.slowMs = TAP_CUT_MS
            call("undoTap")
            editor.slowMs = 0
            editor.nullExtracted = 0
            if (field("readOwed") != true) continue
            owed++
            val undone = field.text.toString()
            // The app puts text of its own in before the keyboard reads the field again.
            field.text.append("!")
            note()
            reportAll()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
            call("redoTap")
            note()
            settle()
            assertEquals("read ${quick + 1} slow", "$undone!", field.text.toString())
        }
        assertTrue("no read-back was cut", owed > 0)
    }

    @Test
    fun `a letter typed right after an Undo given up is undone`() {
        for (quick in 0..8) {
            fresh()
            type("one two")
            settle()
            reporting = false // the app is busy: its reports come after the next letter
            editor.quickReads = quick
            editor.slowReads = 1
            editor.slowMs = TAP_CUT_MS
            call("undoTap")
            note()
            editor.slowMs = 0
            if (field.text.toString() != "one two") continue // the Undo worked: another story
            // The Undo selected the text to take back before it gave up: the reports of that are still to come.
            val tapReported = due.isNotEmpty()
            pressTimed(keysOf("x").single())
            reporting = true
            settle()
            assertEquals("one twox", field.text.toString())
            // The letter came before them, so one of them may as well be the user's tap: the history starts
            // afresh from the field, and Undo shows there is nothing to take back.
            if (tapReported && !history().canUndo) continue
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
            call("undoTap")
            note()
            settle()
            assertTrue("read ${quick + 1} slow: \"${field.text}\"", field.text.toString() in setOf("one two", "one "))
        }
    }

    @Test
    fun `an Undo that did nothing for a slow app says so, once a slow spell`() {
        val slow = service.getString(com.github.dm17ryk.smartaikeyboard.R.string.editor_slow)
        type("one two three ")
        settle()
        editor.slowMs = TAP_CUT_MS
        call("undoTap")
        note()
        assertEquals(slow, noticeText())
        // It goes after a while; the app still slow, the next tap says nothing again.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(QuickFix.NOTE_MS))
        assertEquals("", noticeText())
        call("redoTap")
        call("undoTap")
        assertEquals("", noticeText())
        // The app well again for a while, then slow: a new spell, said again.
        editor.slowMs = 0
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.RECOVER_MS))
        editor.slowMs = TAP_CUT_MS
        call("undoTap")
        assertEquals(slow, noticeText())
    }

    @Test
    fun `an Undo that did nothing for a slow app leaves a fix's Undo chip as it is`() {
        type("one two three ")
        settle()
        val fix = LlmKeyboardService::class.java.getDeclaredMethod("quickFixController").apply { isAccessible = true }.invoke(service)
        QuickFixController::class.java.declaredMethods.first { it.name == "show" && it.parameterCount == 3 }
            .apply { isAccessible = true }.invoke(fix, null, QuickFix.Outcome.FIXED, null)
        val chip = noticeText()
        assertEquals(service.getString(com.github.dm17ryk.smartaikeyboard.R.string.quick_fix_done), chip)
        editor.slowMs = TAP_CUT_MS
        call("undoTap")
        note()
        assertEquals("one two three ", field.text.toString())
        assertEquals(chip, noticeText())
    }

    // ------------------------------------------------------------------ the tools (#808)

    @Test
    fun `the tools with reads of 300 to 1100 ms wait no longer than the tap limit and one read, and change nothing`() {
        val tooSlow = ArrayList<String>()
        val unread = ArrayList<String>()
        // In one read (Android 12 and up), and in three where the editor does not give the text around the cursor.
        for (threeReads in listOf(false, true)) {
            for ((name, tap) in toolTaps()) {
                for (slow in listOf(300L, 450L, 750L, 1100L)) {
                    toolScene()
                    editor.noSurrounding = threeReads
                    val text = field.text.toString()
                    val sel = selection()
                    editor.slowMs = slow
                    val took = timed { tap() }
                    editor.slowMs = 0
                    note()
                    val case = "$name, reads of $slow ms${if (threeReads) ", three reads" else ""}"
                    println("$case: $took ms, the text ${if (toolReadText(name)) "read" else "not read"}")
                    if (took > ReadLimit.TAP_LIMIT_MS + slow) tooSlow += "$case: $took ms"
                    // Read in one, the text is had whatever the editor's pace.
                    if (!threeReads && !toolReadText(name)) unread += case
                    assertEquals(case, text, field.text.toString())
                    assertEquals(case, sel, selection())
                    call("leavePanels", false)
                }
            }
        }
        assertEquals("taps that waited longer than the limit and one read", emptyList<String>(), tooSlow)
        assertEquals("taps that did not get the text", emptyList<String>(), unread)
    }

    @Test
    fun `with a quick editor the tools read the field's text once`() {
        for ((name, tap) in toolTaps()) {
            toolScene()
            val asked = editor.answered
            tap()
            val reads = editor.answered - asked
            println("$name: $reads reads")
            assertTrue("$name: the text not read", toolReadText(name))
            // Five for Fix errors before #808 (the field read in three, the strip refreshed in two), three for the panels.
            assertTrue("$name: $reads reads", reads <= if (name == FIX_ERRORS) 3 else 1)
            call("leavePanels", false)
        }
    }

    @Test
    fun `Insert, its Undo and Use with reads of 300 and 450 ms wait no longer than the tap limit and one read`() {
        val tooSlow = ArrayList<String>()
        val answer = "One two three."
        for (name in listOf(STYLE, TRANSLATE)) {
            for (slow in listOf(300L, 450L)) {
                toolScene()
                toolTaps().getValue(name)()
                val panel = field(if (name == STYLE) "stylePanel" else "translatePanel")!!
                setPrivate(panel, "answer", answer)
                setPrivate(panel, "running", false)
                val tap = if (name == STYLE) "Insert" else "Use"
                editor.slowMs = slow
                val took = timed { tapPanel(panel, if (name == STYLE) "getOnInsert" else "getOnUse") }
                editor.slowMs = 0
                note()
                reportAll()
                val case = "$name, $tap, reads of $slow ms"
                println("$case: $took ms")
                if (took > ReadLimit.TAP_LIMIT_MS + slow) tooSlow += "$case: $took ms"
                assertEquals(case, answer, field.text.toString())
                if (name == STYLE) {
                    // The panel's Undo puts the text back.
                    editor.slowMs = slow
                    val undoTook = timed { tapPanel(panel, "getOnUndo") }
                    editor.slowMs = 0
                    note()
                    reportAll()
                    println("$name, Undo, reads of $slow ms: $undoTook ms")
                    if (undoTook > ReadLimit.TAP_LIMIT_MS + slow) tooSlow += "$name, Undo, reads of $slow ms: $undoTook ms"
                    assertEquals("$name, Undo, reads of $slow ms", "one two three", field.text.toString())
                }
                call("leavePanels", false)
            }
        }
        assertEquals("taps that waited longer than the limit and one read", emptyList<String>(), tooSlow)
    }

    @Test
    fun `the Undo menu and its choice with reads of 300 to 1100 ms wait no longer than the tap limit and one read`() {
        val selectAll = service.getString(com.github.dm17ryk.smartaikeyboard.R.string.undo_menu_select_all)
        val tooSlow = ArrayList<String>()
        for (slow in listOf(300L, 450L, 750L, 1100L)) {
            fresh()
            type("one two three ")
            settle()
            editor.slowMs = slow
            val openTook = timed { undoMenu() }
            editor.slowMs = 0
            println("Undo menu, reads of $slow ms: $openTook ms")
            if (openTook > ReadLimit.TAP_LIMIT_MS + slow) tooSlow += "the menu, reads of $slow ms: $openTook ms"
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
            // Opened with a quick editor, chosen with a slow one: made, or dropped when not checked in time.
            val rows = undoMenu()
            val sel = selection()
            editor.slowMs = slow
            val pickTook = timed { rows.first { it.label == selectAll }.pick() }
            editor.slowMs = 0
            note()
            reportAll()
            println("Select all, reads of $slow ms: $pickTook ms")
            if (pickTook > ReadLimit.TAP_LIMIT_MS + slow) tooSlow += "Select all, reads of $slow ms: $pickTook ms"
            assertTrue("Select all, reads of $slow ms: ${selection()}", selection() == sel || selection() == 0 to field.text.length)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ReadLimit.MAX_PAUSE_MS))
        }
        assertEquals("taps that waited longer than the limit and one read", emptyList<String>(), tooSlow)
        // A quick editor: the choice checks the field in one read and is made.
        fresh()
        type("one two three ")
        settle()
        val rows = undoMenu()
        val asked = editor.answered
        rows.first { it.label == selectAll }.pick()
        note()
        println("Select all: ${editor.answered - asked} reads")
        assertEquals(0 to field.text.length, selection())
        reportAll()
        // The text changed since the menu opened: the choice is dropped.
        field.setSelection(field.text.length)
        note()
        settle()
        val stale = undoMenu()
        field.text.append("!")
        note()
        reportAll()
        val before = selection()
        stale.first { it.label == selectAll }.pick()
        note()
        assertEquals("one two three !", field.text.toString())
        assertEquals(before, selection())
    }

    @Test
    fun `with steady reads of 80, 130 and 200 ms every tool, Insert, its Undo, Use and the Undo menu work on the first tap`() {
        // As for Undo (the review of #827): a user who tapped a tool waits a second gladly, a dead tool is worse.
        val selectAll = service.getString(com.github.dm17ryk.smartaikeyboard.R.string.undo_menu_select_all)
        val answer = "One two three."
        val failed = ArrayList<String>()
        for (slow in listOf(80L, 130L, 200L)) {
            // Each tool gets the text, in one read and in three.
            for (threeReads in listOf(false, true)) {
                for ((name, tap) in toolTaps()) {
                    toolScene()
                    editor.noSurrounding = threeReads
                    editor.slowMs = slow
                    val took = timed { tap() }
                    editor.slowMs = 0
                    note()
                    val case = "$name, reads of $slow ms${if (threeReads) ", three reads" else ""}"
                    println("$case: $took ms")
                    if (!toolReadText(name)) failed += "$case: the text not read ($took ms)"
                    call("leavePanels", false)
                }
            }
            // Insert and its Undo, Use.
            for (name in listOf(STYLE, TRANSLATE)) {
                toolScene()
                toolTaps().getValue(name)()
                val panel = field(if (name == STYLE) "stylePanel" else "translatePanel")!!
                setPrivate(panel, "answer", answer)
                setPrivate(panel, "running", false)
                editor.slowMs = slow
                tapPanel(panel, if (name == STYLE) "getOnInsert" else "getOnUse")
                editor.slowMs = 0
                note()
                reportAll()
                if (field.text.toString() != answer) failed += "$name, reads of $slow ms: \"${field.text}\""
                if (name == STYLE) {
                    editor.slowMs = slow
                    tapPanel(panel, "getOnUndo")
                    editor.slowMs = 0
                    note()
                    reportAll()
                    if (field.text.toString() != "one two three") failed += "$name, Undo, reads of $slow ms: \"${field.text}\""
                }
                call("leavePanels", false)
            }
            // The Undo menu opened and Select all chosen.
            fresh()
            type("one two three ")
            settle()
            editor.slowMs = slow
            val rows = undoMenu()
            rows.first { it.label == selectAll }.pick()
            editor.slowMs = 0
            note()
            reportAll()
            if (selection() != 0 to field.text.length) failed += "Select all, reads of $slow ms: ${selection()}"
        }
        assertEquals(emptyList<String>(), failed)
    }

    // ------------------------------------------------------------------ a tool tapped while reports are late (#834)

    @Test
    fun `a tool tapped while the app's reports are late rewrites the text where it is`() {
        assertEquals(emptyList<String>(), wrongTools(late = true))
    }

    @Test
    fun `a tool tapped with the reports in rewrites the text as before`() {
        assertEquals(emptyList<String>(), wrongTools(late = false))
    }

    @Test
    fun `a tool tapped while reports are late reads the field's text in one read`() {
        // Its own read: the word it ends and the strip may read more while reports are late, as they do for a key.
        for ((name, _) in toolTaps()) {
            fresh()
            reporting = false
            type("one two three")
            val asked = editor.answered
            val textAsked = editor.textReads
            toolTaps().getValue(name)()
            val reads = editor.textReads - textAsked
            println("$name, reports late: $reads reads of the text, ${editor.answered - asked} in all")
            assertTrue("$name: the text not read", toolReadText(name))
            assertEquals(name, 1, reads)
            call("leavePanels", false)
        }
    }

    @Test
    fun `a tool tapped with the reports in rewrites the text as before in an editor that gives no offset`() {
        assertEquals(emptyList<String>(), wrongTools(late = false, noOffset = true))
    }

    // ------------------------------------------------------------------ the write checks the place first (#842)

    @Test
    fun `a tool tapped after a tap elsewhere whose report is late, the typing's in, rewrites the text where it is`() {
        val runs = toolRuns(late = false, sceneLate = true)
        // The report of the typing is fresh as far as the keyboard knows, though the user has moved the cursor
        // (a deletion is the keyboard's own edit: not fresh).
        assertEquals(emptyList<String>(), runs.filter { !it.fresh && !it.case.startsWith("after a deletion") }.map { it.toString() })
        assertEquals(emptyList<String>(), runs.wrong())
    }

    @Test
    fun `a tool writes nothing where an editor's offset is not where its text is`() {
        // With the reports in, the report shows the answer wrong, and the three reads go by it.
        assertEquals(emptyList<String>(), toolRuns(late = false, knobs = { partFrom = 2 }).wrong())
        // With them late nothing tells, and the write's own check finds other text there: nothing written.
        val late = toolRuns(late = true, knobs = { partFrom = 2 })
        assertEquals(emptyList<String>(), late.filter { it.text != it.before }.map { it.toString() })
    }

    @Test
    fun `a write refused for an editor's wrong offset puts the cursor back where the report says`() {
        val text = "one two three four five six"
        fresh()
        type(text)
        settle()
        assertEquals(text.length..text.length, reportedSelection())
        // More than the 16 characters read back before the cursor: the answer passes as the selection's text.
        editor.partFrom = 2
        upperQuickFix()
        fixErrors()
        assertEquals(text, field.text.toString())
        assertEquals(text.length to text.length, selection())
        assertEquals(service.getString(com.github.dm17ryk.smartaikeyboard.R.string.quick_fix_changed), noticeText())
    }

    @Test
    fun `a tool does not take an editor's selection that is always at the start over a fresh report`() {
        assertEquals(emptyList<String>(), toolRuns(late = false, knobs = { selectionAtStart = true }).wrong())
        // With the reports late nothing tells the answer's selection wrong: with a word selected the whole
        // text is rewritten (#843); the rest is right, and nothing else is written.
        val late = toolRuns(late = true, knobs = { selectionAtStart = true })
        val known = late.filter { it.text != it.expected && it.text == it.before.uppercase() }
        assertTrue(known.joinToString("\n"), known.all { it.case.startsWith("with \"two\" selected") })
        assertEquals(emptyList<String>(), (late - known.toSet()).wrong())
    }

    @Test
    fun `a tool in an editor that gives no offset rewrites the text where it is, its reports late`() {
        lateWithoutOffset(toolRuns(late = true, noOffset = true), toolRuns(late = false, noOffset = true, sceneLate = true))
    }

    @Test
    fun `a tool in an editor that gives no text around the cursor in one read rewrites the text where it is, its reports late`() {
        // Before Android 12, or an editor that gives none: the three reads.
        lateWithoutOffset(
            toolRuns(late = true, knobs = { noSurrounding = true }),
            toolRuns(late = false, sceneLate = true, knobs = { noSurrounding = true }),
        )
    }

    /**
     * Without an offset: with the typing's reports late the keyboard's report is older than the text before
     * the cursor allows, and that text, reaching the field's start, tells the place: all right ([late]). A
     * tap elsewhere or a deletion whose report is late, the typing's in ([sceneLate]), leaves a report that
     * can be right though the cursor is further left: the editor is asked for its selection there, and the text
     * is rewritten where it is (#843).
     */
    private fun lateWithoutOffset(late: List<ToolRun>, sceneLate: List<ToolRun>) {
        assertEquals(emptyList<String>(), late.wrong())
        assertEquals(emptyList<String>(), sceneLate.wrong())
    }

    @Test
    fun `a tool asks an editor that gives no offset for its selection only where its place is not known (#843)`() {
        val editors = mapOf<String, SlowConnection.() -> Unit>("no offset" to { noOffset = true }, "no text in one read" to { noSurrounding = true })
        for ((editorName, knob) in editors) for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) for ((scene, expected) in lateScenes()) {
            var textAfter = ""
            fun asked(late: Boolean, sceneLate: Boolean): Int {
                val before = editor.placeReads
                textAfter = toolOn(name, late, noOffset = editorName == "no offset", scene.second, sceneLate, knobs = knob)
                return editor.placeReads - before
            }
            val case = "${scene.first}, $name, $editorName"
            assertEquals("$case, reports in", 0, asked(late = false, sceneLate = false))
            val unknown = asked(late = false, sceneLate = true)
            println("$case, the scene's reports late: asked $unknown times")
            // The user moved the cursor: Fix errors asks as it is tapped, a panel as it opens and again as it writes.
            // Typing and a deletion are the keyboard's own edits: it knows where they left the cursor.
            val moved = scene.first == "after a tap elsewhere" || scene.first == "with \"two\" selected"
            assertEquals(case, if (!moved) 0 else if (name == FIX_ERRORS) 1 else 2, unknown)
            assertEquals(case, expected, textAfter)
        }
    }

    @Test
    fun `a tool rewrites a word selected far into a long text whose report is late, in an editor that gives no offset (#843)`() {
        // More text before the cursor than the tools read: its length does not tell the place.
        for (knob in listOf<SlowConnection.() -> Unit>({ noOffset = true }, { noSurrounding = true })) {
            fresh()
            editor.knob()
            val text = (1..600).joinToString(" ") { "word$it" }
            field.setText(text)
            field.setSelection(text.length)
            note()
            settle()
            val at = text.indexOf("word500")
            reporting = false
            field.setSelection(at, at + "word500".length)
            note()
            upperQuickFix()
            fixErrors()
            reporting = true
            settle()
            assertEquals(text.replace("word500", "WORD500"), field.text.toString())
        }
    }

    @Test
    fun `a tool whose read back is cut writes nothing at an old report's place (#843)`() {
        // The report of the typing looks fresh, the tap's is still on its way. The editor is asked for its selection
        // and takes the tap's whole time for it, so the read back of the write is the one cut.
        val moved = listOf("after a tap elsewhere", "with \"two\" selected")
        for ((scene, _) in lateScenes().filter { it.first.first in moved }) for (name in listOf(STYLE, TRANSLATE)) for (oneRead in listOf(true, false)) {
            val case = "${scene.first}, $name, one read $oneRead"
            val text = toolOn(name, late = false, noOffset = oneRead, scene.second, sceneLate = true,
                knobs = { noSurrounding = !oneRead }, atTap = { slowExtractedAt = 1; refusedAtSlow = limit().cuts })
            assertEquals("$case: the slow read was made", 0, editor.slowExtractedAt)
            assertTrue("$case: the read after it was cut", limit().cuts > editor.refusedAtSlow)
            assertEquals(case, beforeTool, text)
            assertEquals("$case: the cursor stays", selBeforeTool, selAfterTool)
        }
    }

    /** The editors that do not say where their text is. */
    private val withoutOffset = listOf<SlowConnection.() -> Unit>({ noOffset = true }, { noSurrounding = true })

    /** [text] put in by the app with [start] to [end] selected, in an editor as [knob] makes it, every report in. */
    private fun longField(text: String, start: Int, end: Int, knob: SlowConnection.() -> Unit) {
        fresh()
        editor.knob()
        field.setText(text)
        field.setSelection(start, end)
        note()
        settle()
        assertEquals(start..end, reportedSelection())
    }

    @Test
    fun `a tool never writes on the same text elsewhere when a selection's report is late (#843)`() {
        // The two places have the same text before them, further than the tools read.
        val text = ("x".repeat(100) + "bad ").repeat(40)
        for (knob in withoutOffset) for (reportInRun in listOf(false, true)) {
            longField(text, 2_180, 2_183, knob)
            reporting = false
            field.setSelection(2_284, 2_287)
            note()
            upperQuickFix()
            call("quickFix", Tool.FIX_ERRORS)
            if (reportInRun) {
                reporting = true
                note()
                reportAll()
            }
            idle()
            reporting = true
            settle()
            val right = text.replaceRange(2_284, 2_287, "BAD")
            assertTrue("report during the run $reportInRun: ${changedAt(text)}", field.text.toString() in listOf(text, right))
        }
    }

    @Test
    fun `a tool still rewrites one of many like it with the reports in (#843)`() {
        val text = ("x".repeat(100) + "bad ").repeat(40)
        for (knob in withoutOffset) {
            longField(text, 2_284, 2_287, knob)
            upperQuickFix()
            fixErrors()
            settle()
            assertEquals(text.replaceRange(2_284, 2_287, "BAD"), field.text.toString())
        }
    }

    @Test
    fun `a tool does not take an editor's old selection over the report (#843)`() {
        // Longer than the undo history reads: the keyboard does not know the text.
        val text = "x".repeat(10_001) + "bad " + "y".repeat(1_501) + "bad"
        for (knob in withoutOffset) for (withText in listOf(true, false)) {
            longField(text, text.length - 3, text.length, knob)
            editor.oldExtracted = 10_001 to 10_004
            editor.extractedText = withText
            upperQuickFix()
            fixErrors()
            settle()
            assertTrue("with its text $withText: ${changedAt(text)}", field.text.toString() in listOf(text, text.dropLast(3) + "BAD"))
        }
    }

    @Test
    fun `Add whose read back is cut does not write over a selection the editor kept (#843)`() {
        val text = "x".repeat(10_001) + "bad"
        for (knob in withoutOffset) {
            longField(text, 10_001, 10_004, knob)
            toolTaps().getValue(STYLE)()
            note()
            reportAll()
            val panel = field("stylePanel")!!
            setPrivate(panel, "answer", "GOOD")
            setPrivate(panel, "running", false)
            editor.keepsSelection = true
            editor.slowExtractedAt = 1
            tapPanel(panel, "getOnAdd")
            editor.keepsSelection = false
            settle()
            call("leavePanels", false)
            settle()
            assertTrue(changedAt(text), field.text.toString().startsWith(text))
        }
    }

    @Test
    fun `Use of a typed text's translation goes after the selection or nowhere when its report is late (#843)`() {
        val text = ("x".repeat(100) + "bad ").repeat(40)
        for (knob in withoutOffset) {
            longField(text, 2_180, 2_183, knob)
            call("openTranslate")
            note()
            reportAll()
            val panel = field("translatePanel")!!
            setPrivate(panel, "source", TranslateLogic.Source.Typed("hello"))
            setPrivate(panel, "answer", "HELLO")
            setPrivate(panel, "running", false)
            reporting = false
            field.setSelection(2_284, 2_287)
            note()
            tapPanel(panel, "getOnUse")
            reporting = true
            settle()
            call("leavePanels", false)
            settle()
            assertTrue(changedAt(text), field.text.toString() in listOf(text, text.replaceRange(2_287, 2_287, "HELLO")))
        }
    }

    /** Where the field differs from [text], for a message: the field is long. */
    private fun changedAt(text: String): String {
        val now = field.text.toString()
        val at = now.commonPrefixWith(text).length
        return if (now == text) "unchanged" else "changed at $at: \"${now.drop(at).take(12)}\", length ${text.length} -> ${now.length}"
    }

    @Test
    fun `a tool's write whose read back is cut goes in where a fresh report says, else nothing and the cursor stays`() {
        val fresh = toolRuns(late = false, atTap = cut)
        assertEquals(emptyList<String>(), fresh.wrong())
        val late = toolRuns(late = true, atTap = cut)
        assertEquals(emptyList<String>(), late.filter { it.text != it.before || it.selAfter != it.selBefore }.map { it.toString() })
    }

    @Test
    fun `a refused write says so, keeps a panel's answer, and the next key goes in at the cursor`() {
        val scene = lateScenes()[1].first
        for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) {
            val text = toolOn(name, late = true, noOffset = false, scene = scene.second, atTap = cut)
            assertEquals(name, "one two three", text)
            assertEquals(name, selBeforeTool, selection())
            if (name == FIX_ERRORS) {
                assertEquals(service.getString(com.github.dm17ryk.smartaikeyboard.R.string.quick_fix_changed), noticeAfterTool)
            } else {
                assertEquals(name, "ONE TWO THREE", answerAfterTool)
            }
            // The keyboard's own idea of the field followed the selection there and back.
            type("x")
            settle()
            assertEquals(name, "onex two three", field.text.toString())
        }
    }

    @Test
    fun `the keyboard's Undo takes a tool's answer back in one step`() {
        for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) {
            assertEquals(name, "ONE TWO THREE", toolOn(name, late = false, noOffset = false, scene = {}))
            call("undoTap")
            note()
            settle()
            assertEquals(name, "one two three", field.text.toString())
            call("redoTap")
            note()
            settle()
            assertEquals(name, "ONE TWO THREE", field.text.toString())
        }
    }

    // ------------------------------------------------------------------ the two reports of a write (#842)

    @Test
    fun `a tool's write, reported as its range and then its cursor, picks up no word at the cursor`() {
        // The answer ends in a word with the cursor right after it: the cursor's report is the write's, not a
        // tap there, and the strip keeps the bar's buttons, no words for "THREE". Fix errors only: while a
        // panel covers the keys no word at the cursor is looked for.
        val text = toolOn(FIX_ERRORS, late = false, noOffset = false, scene = {}, knobs = { reportsEachSelection = true })
        assertEquals("ONE TWO THREE", text)
        assertEquals(null, cursorWordAfterTool)
    }

    @Test
    fun `Shift + Delete between the reports of a tool's write deletes nothing before the cursor`() {
        // The range reported is not where the selection stays: the key is no Delete of a selection.
        for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) {
            val text = toolOn(name, late = false, noOffset = false, scene = {}, knobs = { reportsEachSelection = true }, inGap = { pressTimed(FORWARD_DEL) })
            assertEquals(name, "ONE TWO THREE", text)
        }
    }

    @Test
    fun `a tap after a tool's write is the user's, with the write's cursor reported or never`() {
        // Fix errors only, as above: the word at the tap is looked for where no panel covers the keys.
        for (cursorReported in listOf(true, false)) {
            // The tap at the end of "ONE": its report comes after the write's cursor, or the editor never reports that.
            toolOn(FIX_ERRORS, late = false, noOffset = false, scene = {}, knobs = { reportsEachSelection = true }, inGap = {
                if (!cursorReported) due.clear()
                field.setSelection(3)
                note()
            })
            assertEquals("the write's cursor ${if (cursorReported) "reported" else "never reported"}", "ONE", (cursorWordAfterTool as CursorWord?)?.word)
        }
    }

    @Test
    fun `a write of a selected text the field has twice goes nowhere else where an editor's offset is not where its text is`() {
        // The editor's offset is four short: the second "two" selected reads as the first, which has the same text.
        for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) {
            val text = toolOn(name, late = true, noOffset = false, knobs = { partFrom = 4 }, scene = {
                field.setText("abc two two")
                field.setSelection(8, 11)
                note()
            })
            assertTrue("$name: \"$text\"", text in setOf("abc two two", "abc two TWO"))
        }
    }

    @Test
    fun `a tool writes its answer in an editor that never gives its selected text`() {
        // With nothing selected the place shows in the text before it; the scene with "two" selected
        // has its own limits (the selected text is never read) and is left out.
        val runs = toolRuns(late = false, knobs = { noSelectedText = true }).filter { !it.case.startsWith("with \"two\" selected") }
        assertEquals(emptyList<String>(), runs.wrong())
    }

    @Test
    fun `a write whose range the editor ignored goes nowhere where only the text before the cursor matches`() {
        // A tap at the start whose report was late, then "q" typed there, in an editor with no offset: read
        // by the old report, the field's text starts 17 too far on, the range lies past the editor's end, and
        // the editor, ignoring that selection, gives no selected text. The text before its cursor ("q")
        // matches all the same; the text after it does not (#842).
        fresh()
        field.setText("qone two three four")
        field.setSelection(1)
        val ic = field.onCreateInputConnection(EditorInfo())!!
        val read = RewriteEdit.Field("q", "", "one two three four", 18, 18)
        assertFalse(RewriteEdit.write(ic, read, RewriteEdit.Edit(18, 36, "NEW")))
        assertEquals("qone two three four", field.text.toString())
        // Where the place is right the same answer goes in.
        val right = RewriteEdit.Field("q", "", "one two three four", 1, 1)
        assertTrue(RewriteEdit.write(ic, right, RewriteEdit.Edit(1, 19, "NEW")))
        assertEquals("qNEW", field.text.toString())
    }

    @Test
    fun `a tool in an editor with no offset writes nothing into text put in at a late tap's place`() {
        // The whole tools in the scene of the write above: a tap at the start, its report late, and a letter
        // typed there, or put in by the app while the tool runs. Nothing goes in after the letter (#842). The
        // typing's own reports come in time, so the keyboard has an old report of the cursor after it.
        val wrong = ArrayList<String>()
        for (typed in listOf(true, false)) for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) {
            val text = toolOn(name, late = false, sceneLate = true, noOffset = true, scene = {
                field.setSelection(0)
                note()
                if (typed) type("q")
            }, atTap = {
                if (!typed) {
                    field.text.insert(0, "q")
                    note()
                }
            })
            if (text.lowercase() != "qone two three") wrong += "${if (typed) "typed" else "put in"}, $name: \"$text\""
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `Use of a typed text's translation writes nothing where neither a read nor a fresh report tells the cursor`() {
        for (reportIn in listOf(true, false)) {
            fresh()
            type("one two three")
            settle()
            if (!reportIn) {
                reporting = false
                type(" four") // its reports still to come: no report is fresh
            }
            val before = field.text.toString()
            call("openTranslate")
            note()
            if (reporting) reportAll()
            val panel = field("translatePanel")!!
            setPrivate(panel, "source", TranslateLogic.Source.Typed("hello"))
            setPrivate(panel, "answer", "HELLO")
            setPrivate(panel, "running", false)
            editor.nothing = true // the field cannot be read
            // Use tapped, its status read at once: the language found for the field's text, still on its way, shows its own.
            val view = privateOf(panel, "view")!!
            @Suppress("UNCHECKED_CAST")
            (view.javaClass.getMethod("getOnUse").invoke(view) as () -> Unit)()
            editor.nothing = false
            val status = (privateOf(view, "status") as android.widget.TextView).text.toString()
            note()
            reporting = true
            settle()
            call("leavePanels", false)
            settle()
            if (reportIn) {
                assertEquals("Put in at the cursor", status)
                assertEquals("${before}HELLO", field.text.toString())
            } else {
                assertEquals("The text in the field has changed, so nothing was put in. Copy the translation instead.", status)
                assertEquals(before, field.text.toString())
            }
        }
    }

    private fun List<ToolRun>.wrong() = filter { it.text != it.expected }.map { it.toString() }

    /**
     * The read of the field that the write goes by uses up the tap's time, so the write's read back is cut:
     * Fix errors reads twice in one tap here (its model answers at once), Insert and Use once.
     */
    private val cut: SlowConnection.(String) -> Unit = { name -> slowSurroundingAt = if (name == FIX_ERRORS) 2 else 1 }

    /**
     * Each tool in each of [lateScenes], with the reports held back ([late]) or in, in an editor that gives
     * the text around the selection with its offset or without ([noOffset]): what it left that is not what was meant.
     */
    private fun wrongTools(late: Boolean, noOffset: Boolean = false): List<String> =
        toolRuns(late, noOffset).filter { it.text != it.expected }.map { "${it.case}: \"${it.text}\", expected \"${it.expected}\"" }

    /** What a tool left: the field [text] and what was meant ([expected]); the field and its selection before the tap and right after it. */
    private class ToolRun(
        val case: String, val text: String, val expected: String,
        val before: String, val selBefore: Pair<Int, Int>, val selAfter: Pair<Int, Int>, val fresh: Boolean,
    ) {
        override fun toString() = "$case: \"$text\" (before \"$before\"), selection $selBefore -> $selAfter${if (fresh) ", report fresh" else ""}"
    }

    /**
     * [wrongTools]' runs: each tool in each of [lateScenes]; [sceneLate] holds back only the scene's
     * reports, the typing's are in; [knobs] set the editor up before the typing, [atTap] right before the
     * tap that writes (Fix errors, Insert, Use).
     */
    private fun toolRuns(
        late: Boolean, noOffset: Boolean = false, sceneLate: Boolean = false,
        knobs: SlowConnection.() -> Unit = {}, atTap: SlowConnection.(String) -> Unit = {},
    ): List<ToolRun> {
        val runs = ArrayList<ToolRun>()
        for ((scene, expected) in lateScenes()) for (name in listOf(FIX_ERRORS, STYLE, TRANSLATE)) {
            val text = toolOn(name, late, noOffset, scene.second, sceneLate, knobs, atTap)
            val reports = if (sceneLate) "the scene's reports late" else "reports ${if (late) "late" else "in"}"
            val case = "${scene.first}, $name, $reports${if (noOffset) ", no offset" else ""}"
            runs += ToolRun(case, text, expected, beforeTool, selBeforeTool, selAfterTool, freshAtTool).also { println(it) }
        }
        return runs
    }

    /** The field and its selection right before the tool's tap that writes, and its selection right after that tap ([toolOn]). */
    private var beforeTool = ""
    private var selBeforeTool = 0 to 0
    private var selAfterTool = 0 to 0
    /** The panel's answer right after Insert or Use, null for Fix errors; the toolbar's notice right after the tap ([toolOn]). */
    private var answerAfterTool: String? = null
    private var noticeAfterTool = ""
    /** Whether the keyboard took the selection as reported with no edit since right before the tool was tapped or opened ([LlmKeyboardService.reportedSelection]). */
    private var freshAtTool = false
    /** The word the keyboard found at the cursor once the reports of the tool's write were in, before the panel was left ([toolOn]). */
    private var cursorWordAfterTool: Any? = null

    /**
     * The scenes a tool is tapped in, by name, each with the field after the tool rewrote its text in
     * capitals: "one two three" typed, then nothing more, a tap elsewhere, a deletion, or a selection.
     */
    private fun lateScenes(): List<Pair<Pair<String, () -> Unit>, String>> = listOf(
        ("right after typing" to {}) to "ONE TWO THREE",
        ("after a tap elsewhere" to { field.setSelection(3); note() }) to "ONE TWO THREE",
        ("after a deletion" to { repeat(2) { pressTimed(DEL) } }) to "ONE TWO THR",
        ("with \"two\" selected" to { field.setSelection(4, 7); note() }) to "one TWO three",
    )

    /**
     * "one two three" typed and [scene] done, their reports held back when [late] (only the scene's when
     * [sceneLate]); then the tool [name] tapped, its answer the text it read in capitals, and Insert or Use
     * for a panel. [knobs] set the editor up after [fresh], [atTap] right before the tap that writes (given
     * [name]); [inGap], when given, runs once only the first report due after the write is handed over (with
     * [SlowConnection.reportsEachSelection], that of the write's range). The field once every report is in.
     */
    private fun toolOn(
        name: String, late: Boolean, noOffset: Boolean, scene: () -> Unit, sceneLate: Boolean = false,
        knobs: SlowConnection.() -> Unit = {}, atTap: SlowConnection.(String) -> Unit = {}, inGap: (() -> Unit)? = null,
    ): String {
        fresh()
        editor.noOffset = noOffset
        editor.knobs()
        reporting = !late
        type("one two three")
        if (sceneLate) {
            settle()
            reporting = false
        }
        scene()
        if (!late && !sceneLate) reportAll()
        if (name == FIX_ERRORS) upperQuickFix()
        freshAtTool = reportedSelection() != null
        val writeTap: () -> Unit
        if (name == FIX_ERRORS) {
            writeTap = { fixErrors() }
        } else {
            toolTaps().getValue(name)()
            // The report of what opening the panel sent (the word ended) comes before Insert or Use is tapped.
            note()
            if (reporting) reportAll()
            val panel = field(if (name == STYLE) "stylePanel" else "translatePanel")!!
            val read = if (name == STYLE) (privateOf(panel, "scope") as RewriteEdit.Scope?)?.text
            else (privateOf(panel, "source") as? TranslateLogic.Source.FromField)?.scope?.text
            setPrivate(panel, "answer", read.orEmpty().uppercase())
            setPrivate(panel, "running", false)
            writeTap = { tapPanel(panel, if (name == STYLE) "getOnInsert" else "getOnUse") }
        }
        beforeTool = field.text.toString()
        selBeforeTool = selection()
        editor.atTap(name)
        writeTap()
        selAfterTool = selection()
        noticeAfterTool = noticeText()
        answerAfterTool = if (name == FIX_ERRORS) null
        else privateOf(field(if (name == STYLE) "stylePanel" else "translatePanel"), "answer") as String?
        note()
        if (inGap != null) {
            reportFirst()
            inGap()
        }
        reporting = true
        settle()
        cursorWordAfterTool = field("cursorWord")
        call("leavePanels", false)
        settle()
        return field.text.toString()
    }

    /**
     * The Fix errors tap, with [UpperEngine] ([upperQuickFix]): the editor's report of the tap's own edits
     * (the word ended) comes while the model runs, when [reporting]; then the answer.
     */
    private fun fixErrors() {
        call("quickFix", Tool.FIX_ERRORS)
        note()
        if (reporting) reportAll()
        idle()
    }

    /** Fix errors with [UpperEngine] as its model. */
    private fun upperQuickFix() {
        val hostClass = Class.forName(LlmKeyboardService::class.java.name + "\$QuickFixHost")
        val host = hostClass.getDeclaredConstructor(LlmKeyboardService::class.java)
            .apply { isAccessible = true }.newInstance(service) as QuickFixController.Host
        setServiceField("quickFix", QuickFixController(service, host, UpperEngine()))
    }

    /** The selection as the keyboard takes it reported with no edit since, null when not so. */
    private fun reportedSelection(): IntRange? {
        val getter = LlmKeyboardService::class.java.declaredMethods.first { it.name == "getReportedSelection" }
        getter.isAccessible = true
        return getter.invoke(service) as IntRange?
    }

    /**
     * A model that answers with the text it is given in capitals, as soon as the main thread is idle: after
     * the tap, as a model's answer comes ([fixErrors]).
     */
    private class UpperEngine : StyleEngine {
        override val model = ModelEntry.DEFAULT
        override val modelReady = true
        override fun isCurrent(run: Int) = true
        override fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String?): Int {
            android.os.Handler(Looper.getMainLooper()).post {
                listener.onPiece(text.uppercase())
                listener.onDone(null, false, false)
            }
            return 1
        }
        override fun startOwn(instruction: String, into: String?, text: String, listener: LlmClient.Listener): Int =
            start(Style.DEFAULT, into, text, listener, null)
        override fun stop() = Unit
        override fun status(callback: (LlmClient.Status) -> Unit) = Unit
        override fun keyboardHidden() = Unit
        override fun destroy() = Unit
    }

    private fun setServiceField(name: String, value: Any?) {
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    /** The Undo menu's rows, as a hold on Undo opens it. */
    @Suppress("UNCHECKED_CAST")
    private fun undoMenu(): List<com.github.dm17ryk.smartaikeyboard.ui.HoldPopup.Row> {
        val method = LlmKeyboardService::class.java.declaredMethods.first { it.name == "editingActions" && it.parameterCount == 0 }
        method.isAccessible = true
        return method.invoke(service) as List<com.github.dm17ryk.smartaikeyboard.ui.HoldPopup.Row>
    }

    /** Taps the button of [panel]'s view whose handler [getter] gives (onInsert, onUse, onUndo). */
    @Suppress("UNCHECKED_CAST")
    private fun tapPanel(panel: Any, getter: String) {
        val view = privateOf(panel, "view")!!
        (view.javaClass.getMethod(getter).invoke(view) as () -> Unit)()
        idle()
    }

    private fun setPrivate(owner: Any, name: String, value: Any?) {
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)
    }

    /** "one two three" typed, the word still open, every report in. */
    private fun toolScene() {
        fresh()
        type("one two three")
        settle()
    }

    /** What opens each tool on the text: the Fix errors tap, the Translate & style panel, the Translate panel. */
    private fun toolTaps(): Map<String, () -> Unit> = mapOf(
        FIX_ERRORS to { call("quickFix", Tool.FIX_ERRORS) },
        STYLE to { call("openStyle") },
        TRANSLATE to { call("openTranslate") },
    )

    /** Whether the tool [name] just opened got the field's text: no "cannot be read" notice, or a panel's text to work on. */
    private fun toolReadText(name: String): Boolean = when (name) {
        FIX_ERRORS -> noticeText() != service.getString(com.github.dm17ryk.smartaikeyboard.R.string.quick_fix_unreadable)
        STYLE -> privateOf(field("stylePanel"), "scope") != null
        else -> privateOf(field("translatePanel"), "source") != null
    }

    private fun privateOf(owner: Any?, name: String): Any? =
        owner!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)

    /** An empty field, "one two three " typed; for [tap] Redo, undone once. */
    private fun historyScene(tap: String) {
        fresh()
        type("one two three ")
        settle()
        if (tap != "redoTap") return
        call("undoTap")
        note()
        settle()
    }

    private fun selection() = Selection.getSelectionStart(field.text) to Selection.getSelectionEnd(field.text)

    /** The toolbar's notice as shown, "" for none. */
    private fun noticeText(): String {
        val toolbar = field("toolbar") ?: error("no toolbar")
        val notice = toolbar.javaClass.getDeclaredField("notice").apply { isAccessible = true }.get(toolbar) as android.widget.TextView
        return notice.text.toString()
    }

    // ------------------------------------------------------------------ helpers

    /** The keyboard's own connection to the field, its reads limited. */
    private fun connection(): InputConnection {
        val getter = LlmKeyboardService::class.java.declaredMethods.first { it.name == "getConnection" }
        getter.isAccessible = true
        return getter.invoke(service) as InputConnection
    }

    private fun keysOf(text: String) = text.map { c ->
        when (c) {
            ' ' -> SPACE
            '\n' -> ENTER
            else -> DynamicKeyboardView.KeyEvent(text = c.toString())
        }
    }

    /** Types [text] at a quick typist's pace, each key's report after it. */
    private fun type(text: String) = keysOf(text).forEach { pressTimed(it) }

    /** One key, the editor's report of it when [reporting], and the pause to the next key; returns how long the key took. */
    private fun pressTimed(ev: DynamicKeyboardView.KeyEvent): Long {
        val took = timed { call("timedKey", ev) }
        note()
        if (reporting) reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(KEY_GAP_MS))
        return took
    }

    private fun timed(block: () -> Unit): Long {
        val start = SystemClock.uptimeMillis()
        block()
        return SystemClock.uptimeMillis() - start
    }

    /** An empty field, a quick editor, every report in, and the pauses of the last run over. */
    private fun fresh() {
        editor.slowMs = 0
        editor.slowReads = Int.MAX_VALUE
        editor.quickReads = 0
        editor.slowEvery = 0
        editor.nullExtracted = 0
        editor.noSurrounding = false
        editor.noOffset = false
        editor.partFrom = -1
        editor.selectionAtStart = false
        editor.slowSurroundingAt = 0
        editor.slowExtractedAt = 0
        editor.oldExtracted = null
        editor.extractedText = true
        editor.keepsSelection = false
        editor.nothing = false
        reporting = true
        reportAll()
        field.setText("")
        note()
        reportAll()
        settle()
        limit().fieldStarted()
        // Another field, for the learner too: a word undone in the last one is corrected again (#1078).
        (field("learner") as FinalEditLearner).newField()
        words.clear()
    }

    /** Every report in, then a pause long enough for every timer and pause of the keyboard. */
    private fun settle() {
        reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5000))
        reportAll()
    }

    /** What one report of the editor says: the selection and the composing text (-1: none). */
    private data class Report(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

    private val due = ArrayDeque<Report>()
    private var last = Report(0, 0, -1, -1)

    private fun reportAll() {
        while (due.isNotEmpty()) reportFirst()
    }

    /** The oldest report due, handed over; what the keyboard does about it is due in turn. */
    private fun reportFirst() {
        val r = due.removeFirstOrNull() ?: return
        service.onUpdateSelection(reportedStart, reportedEnd, r.start, r.end, r.composingStart, r.composingEnd)
        reportedStart = r.start
        reportedEnd = r.end
        idle()
        note()
    }

    /** A change of the selection or the composing text since the last one noted is due to be reported. */
    private fun note() {
        val text = field.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now == last) return
        due.addLast(now)
        last = now
    }

    private fun session() = field("session") as AutocorrectSession

    private fun limit() = field("readLimit") as ReadLimit

    /**
     * Waits for the strip's suggestions for [word]. They are worked out on a thread of their own, in real
     * time, whatever the test's clock says: a pick made before they came is dropped, as one for an older
     * word (#814).
     */
    private fun suggestionsFor(word: String) = idleUntil("the suggestions for \"$word\"") { field("suggestionsWord") == word }

    private fun history() = field("history") as EditHistory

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

    /**
     * The field's connection, whose reads take [slowMs] each (the clock moves by that much) after the
     * first [quickReads], [slowReads] of them; with [nothing], every read answers null at once. Delete and
     * Enter key events are done as the editor does them: the harness has no window to send them through.
     */
    private inner class SlowConnection(target: InputConnection) : InputConnectionWrapper(target, true) {
        var slowMs = 0L
        var slowReads = Int.MAX_VALUE
        var quickReads = 0
        var nothing = false
        /** The text after the cursor and the selected text are null at once, as some editors answer at the end. */
        var nothingAfter = false
        /** When over 0, only every [slowEvery]-th read is slow. */
        var slowEvery = 0
        /** Only the read right after the next getExtractedText is slow, once: the first read a tap makes after its own read of the field. */
        var slowAfterExtracted = false
        /**
         * When over 0, the getExtractedText that many from now gives null at once, as an editor that has
         * not caught up with the edits yet; it is no slow read.
         */
        var nullExtracted = 0
        /** The editor does not give the text around the cursor in one read (before Android 12, some apps): null at once, no slow read. */
        var noSurrounding = false
        /** The editor gives the text around the cursor without its offset in the field (-1), as it may. */
        var noOffset = false
        /**
         * When 0 or more, the editor gives the text around the cursor as from a part of the document that
         * starts at that place, with that part's offset 0 (#842): its offset is not where its text is.
         */
        var partFrom = -1
        /** The editor gives the text around the cursor with its offset, but its selection always at 0,0 (#842). */
        var selectionAtStart = false
        /** When over 0, the getSurroundingText that many from now alone uses up a tap's time: the reads after it in the tap are cut. */
        var slowSurroundingAt = 0
        /** As [slowSurroundingAt], the getExtractedText that many from now. */
        var slowExtractedAt = 0
        /** The cuts of the read limit before [slowExtractedAt] was set. */
        var refusedAtSlow = 0
        /** When set, getExtractedText still gives this older selection (#843), with the text ([extractedText]) or none. */
        var oldExtracted: Pair<Int, Int>? = null
        var extractedText = true
        /** The editor says yes to a selection of no text and leaves the text selected (#843). */
        var keepsSelection = false
        /**
         * The editor reports each selection set outside a batch on its own, as editors do: a tool's write
         * then brings two reports, its range and then its cursor (#842). Otherwise only what [note] sees.
         */
        var reportsEachSelection = false
        /** The editor never gives its selected text: null, as for nothing selected (#842). */
        var noSelectedText = false
        private var batches = 0
        /** The reads that reached the editor. */
        var answered = 0
        private var count = 0
        private var extractedRead = false

        /** The reads made for a tool's text ([RewriteEdit.read]), of [answered]. */
        var textReads = 0
        /** Of [textReads], those of the selection alone, made where its place is not known (#843). */
        var placeReads = 0
        private fun <T> read(extracted: Boolean = false, answer: () -> T): T? {
            answered++
            if (Throwable().stackTrace.any { it.className == RewriteEdit::class.java.name }) {
                textReads++
                if (extracted) placeReads++
            }
            if (slowAfterExtracted) {
                if (extractedRead) {
                    slowAfterExtracted = false
                    extractedRead = false
                    ShadowSystemClock.advanceBy(Duration.ofMillis(slowMs))
                } else if (extracted) {
                    extractedRead = true
                }
                return if (nothing) null else answer()
            }
            val due = slowEvery <= 0 || ++count % slowEvery == 0
            if (quickReads > 0) quickReads-- else if (slowMs > 0 && slowReads > 0 && due) {
                slowReads--
                ShadowSystemClock.advanceBy(Duration.ofMillis(slowMs))
            }
            return if (nothing) null else answer()
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = read { super.getTextBeforeCursor(n, flags) }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = read { super.getTextAfterCursor(n, flags) }?.takeUnless { nothingAfter }
        override fun getSelectedText(flags: Int): CharSequence? = read { super.getSelectedText(flags) }?.takeUnless { nothingAfter || noSelectedText }
        override fun beginBatchEdit(): Boolean = super.beginBatchEdit().also { batches++ }
        override fun endBatchEdit(): Boolean = super.endBatchEdit().also {
            batches = maxOf(0, batches - 1)
            if (reportsEachSelection && batches == 0) note()
        }
        override fun setSelection(start: Int, end: Int): Boolean = (keepsSelection && start == end || super.setSelection(start, end)).also {
            if (reportsEachSelection && batches == 0) note()
        }
        override fun getCursorCapsMode(reqModes: Int): Int = read { super.getCursorCapsMode(reqModes) } ?: 0
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            if (nullExtracted > 0 && --nullExtracted == 0) {
                answered++
                return null
            }
            return read(extracted = true) {
                if (slowExtractedAt > 0 && --slowExtractedAt == 0) ShadowSystemClock.advanceBy(Duration.ofMillis(TAP_CUT_MS))
                super.getExtractedText(request, flags)?.also { answer ->
                    oldExtracted?.let { (a, b) ->
                        answer.selectionStart = a
                        answer.selectionEnd = b
                    }
                    if (!extractedText) answer.text = null
                }
            }
        }
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
            if (noSurrounding) {
                answered++
                return null
            }
            val around = read {
                if (slowSurroundingAt > 0 && --slowSurroundingAt == 0) ShadowSystemClock.advanceBy(Duration.ofMillis(TAP_CUT_MS))
                super.getSurroundingText(beforeLength, afterLength, flags)
            } ?: return null
            val cut = partFrom - around.offset
            return when {
                noOffset -> SurroundingText(around.text, around.selectionStart, around.selectionEnd, -1)
                selectionAtStart -> SurroundingText(around.text, 0, 0, around.offset)
                partFrom >= 0 && cut in 0..minOf(around.selectionStart, around.selectionEnd) -> SurroundingText(
                    around.text.subSequence(cut, around.text.length), around.selectionStart - cut, around.selectionEnd - cut, 0,
                )
                else -> around
            }
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action != KeyEvent.ACTION_DOWN) return true
            val text = field.text
            val a = minOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            val b = maxOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            when (event.keyCode) {
                KeyEvent.KEYCODE_DEL -> if (a != b) text.delete(a, b) else if (a > 0) text.delete(a - 1, a)
                KeyEvent.KEYCODE_ENTER -> text.replace(a, b, "\n")
                else -> return super.sendKeyEvent(event)
            }
            return true
        }
    }

    private companion object {
        /** How long each read of the slow editor takes: what Android waits at most. */
        const val SLOW_MS = 2000L
        /** One read that alone uses up a tap's time ([ReadLimit.TAP_LIMIT_MS]): the tap is cut right there. */
        const val TAP_CUT_MS = ReadLimit.TAP_LIMIT_MS
        /** The pause between two keys of a quick typist. */
        const val KEY_GAP_MS = 80L
        const val FIX_ERRORS = "Fix errors"
        const val STYLE = "Translate & style"
        const val TRANSLATE = "Translate"
        val SPACE = DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
        val DEL = DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)
        val FORWARD_DEL = DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_FORWARD)
        val ENTER = DynamicKeyboardView.KeyEvent(special = SpecialKey.ENTER)
    }
}
