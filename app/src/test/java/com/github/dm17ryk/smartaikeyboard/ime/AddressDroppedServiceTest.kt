package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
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
import java.time.Duration

/**
 * The correction that comes back after a stray letter behind its period (#774), typed through the
 * keyboard with the editor's selection reports on time and up to four reports late (#763). The text must
 * be right at every delay: the correction back, or the word as typed, never anything mixed. The toolbar's
 * Undo and Redo with their reports late teach nothing they should not (#797).
 */
@RunWith(RobolectricTestRunner::class)
class AddressDroppedServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    /** What one report of the editor says: the selection and the composing text (-1: none). */
    private data class Report(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

    /** Reports the editor has yet to hand over, oldest first. */
    private val due = ArrayDeque<Report>()

    /** One report for each key or tool, of the field as it leaves it, as an editor busy enough to merge them; false: each edit's own, as TextView. */
    private var merged = false
    private var last = Report(0, 0, -1, -1)

    /**
     * While true, each report with composing text that the keyboard takes for a move ([ExpectedField.Report.OTHER])
     * is noted in [moves]: no tap makes composing text, so it is a report of the keyboard's own word, and the move
     * resets the word.
     */
    private var watchMoves = false
    private val moves = ArrayList<String>()

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("ru")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", DeleteKeys(field.onCreateInputConnection(EditorInfo())!!))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        val correctors = field("correctors") as CorrectorRepository
        idleUntil("the Russian dictionary") { correctors.get("ru") != null }
        idle()
    }

    @After
    fun tearDown() = keyboard.close()

    @Test
    fun `the stray letter deleted again leaves the text right at every delay`() {
        val got = (0..MAX_LAG).associateWith { lag -> afresh { typeLate("щачем.ю", lag); key(null); settle() } }
        println("deleted: $got")
        assertEquals("on time the correction comes back", "зачем.", got[0])
        for ((lag, text) in got) assertTrue("$lag reports late: $text", text in setOf("зачем.", "щачем."))
    }

    @Test
    fun `one stray letter ended by Space leaves the text right at every delay`() {
        val got = (0..MAX_LAG).associateWith { lag -> afresh { typeLate("щачем.ю ", lag); settle() } }
        println("single: $got")
        assertEquals("on time the correction comes back", "зачем.ю ", got[0])
        for ((lag, text) in got) assertTrue("$lag reports late: $text", text in setOf("зачем.ю ", "щачем.ю "))
    }

    @Test
    fun `typing goes on right after the correction came back at every delay`() {
        val got = (0..MAX_LAG).associateWith { lag -> afresh { typeLate("щачем.ю где ", lag); settle() } }
        println("then a word: $got")
        assertEquals("зачем.ю где ", got[0])
        for ((lag, text) in got) assertTrue("$lag reports late: $text", text in setOf("зачем.ю где ", "щачем.ю где "))
        val deleted = (0..MAX_LAG).associateWith { lag -> afresh { typeLate("щачем.ю", lag); key(null); typeLate(" где ", lag); settle() } }
        println("deleted, then a word: $deleted")
        assertEquals("зачем. где ", deleted[0])
        for ((lag, text) in deleted) assertTrue("$lag reports late: $text", text in setOf("зачем. где ", "щачем. где "))
    }

    @Test
    fun `the word typed again after the toolbar's Undo stays as typed at every delay`() {
        val learner = field("learner") as FinalEditLearner
        val got = (0..MAX_LAG).associateWith { lag ->
            unlearned()
            afresh {
                typeLate("щачем.ю ", lag)
                if (field.text.toString() == "зачем.ю ") {
                    toolbar("undoTap", lag)
                    assertEquals("$lag reports late", "щачем.ю ", field.text.toString())
                    typeLate("щачем ", lag)
                    settle()
                    assertTrue("$lag reports late: the undo counts as a rejection", learner.rejectedHere("щачем", "зачем"))
                }
            }
        }
        println("undone, then the word again: $got")
        for ((lag, text) in got) assertEquals("$lag reports late", "щачем.ю щачем ", text)
    }

    @Test
    fun `the toolbar's Undo, then Redo, teaches nothing at every delay`() = undoThenRedo("щачем.ю ", "зачем.ю ", "щачем" to "зачем")

    @Test
    fun `the toolbar's Undo, then Redo, of a plain correction teaches nothing at every delay`() =
        undoThenRedo("приввет ", "привет ", "приввет" to "привет")

    /**
     * [typed], which the keyboard writes as [written], the toolbar's Undo and Redo, then a word with a slip,
     * every report up to [MAX_LAG] reports late (#797): the Undo's own selection, reported before it writes,
     * is no tap, so nothing is taught, the correction ([fix]) is no rejection, the next word is corrected,
     * and only whole words are journaled.
     */
    private fun undoThenRedo(typed: String, written: String, fix: Pair<String, String>) {
        val learner = field("learner") as FinalEditLearner
        val logged = learner.trace
        val taught = ArrayList<String>()
        learner.trace = { event, fields -> if (event in TAUGHT) taught += event; logged(event, fields) }
        // Every delay is run, and what went wrong at each is told together.
        val wrong = ArrayList<String>()
        for (lag in 0..MAX_LAG) {
            unlearned()
            taught.clear()
            afresh {
                typeLate(typed, lag)
                assertEquals("$lag reports late", written, field.text.toString())
                toolbar("undoTap", lag)
                toolbar("redoTap", lag)
                assertEquals("$lag reports late", written, field.text.toString())
                typeLate("$NEXT_SLIP ", lag)
                settle()
                if (field.text.toString() != "$written$NEXT_FIXED ") wrong += "$lag reports late: the next word not corrected"
                if (learner.rejectedHere(fix.first, fix.second)) wrong += "$lag reports late: the correction taken for rejected"
                val pieces = journaledTyped(learner).filter { it.length in 1 until NEXT_SLIP.length && NEXT_SLIP.startsWith(it) }
                if (pieces.isNotEmpty()) wrong += "$lag reports late: ${pieces.size} pieces of the next word journaled"
                learner.finish(field.text.toString())
                if (taught.isNotEmpty()) wrong += "$lag reports late: taught $taught"
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `the toolbar's Undo of a plain correction, then a word, is one rejection at every delay`() {
        val learner = field("learner") as FinalEditLearner
        val logged = learner.trace
        val taught = ArrayList<String>()
        learner.trace = { event, fields -> if (event in TAUGHT) taught += event; logged(event, fields) }
        val wrong = ArrayList<String>()
        for (lag in 0..MAX_LAG) {
            unlearned()
            taught.clear()
            afresh {
                typeLate("приввет ", lag)
                toolbar("undoTap", lag) // "приввет", Space and all: the next Space keeps it
                typeLate(" $NEXT_SLIP ", lag)
                settle()
                if (field.text.toString() != "приввет $NEXT_FIXED ") wrong += "$lag reports late: the next word not corrected"
                if (!learner.rejectedHere("приввет", "привет")) wrong += "$lag reports late: the undo not taken for a rejection"
                val pieces = journaledTyped(learner).filter { it.length in 1 until NEXT_SLIP.length && NEXT_SLIP.startsWith(it) }
                if (pieces.isNotEmpty()) wrong += "$lag reports late: ${pieces.size} pieces of the next word journaled"
                learner.finish(field.text.toString())
                if (taught != listOf("learn_undo")) wrong += "$lag reports late: taught $taught"
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a letter after Undo and Redo, taken back with Undo, leaves the text as Redo did at every delay`() {
        // With the reports of Undo and Redo taken for taps, from two reports late, the letter's Undo left it ("привет бз").
        val wrong = ArrayList<String>()
        for (lag in 0..MAX_LAG) {
            unlearned()
            afresh {
                typeLate("приввет ", lag)
                toolbar("undoTap", lag)
                toolbar("redoTap", lag)
                typeLate("б", lag)
                settle()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000))
                toolbar("undoTap", lag)
                typeLate("з", lag)
                settle()
                if (field.text.toString() != "привет з") wrong += "$lag reports late: ${field.text.length} characters"
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    // ------------------------------------------------------------------ #858: the word right after Undo or Delete

    @Test
    fun `a word typed right after Undo of a letter is corrected and teaches nothing at every delay`() =
        assertEquals(emptyList<String>(), asOnTime("Undo of a letter") { lag ->
            typeLate("приввет ", lag)
            typeLate("г", lag)
            toolbar("undoTap", lag)
            typeLate("$NEXT_SLIP ", lag)
        })

    @Test
    fun `a word typed right after Undo of a pick and Space is corrected and teaches nothing at every delay`() =
        assertEquals(emptyList<String>(), asOnTime("Undo of a pick") { lag ->
            typeLate("прив", lag)
            settle() // the strip is read before the pick
            setField("suggestionsWord", "прив")
            call("onSuggestionPicked", SuggestionStripView.Item("привет"))
            idle()
            note()
            reportBehind(lag)
            toolbar("undoTap", lag)
            typeLate(" $NEXT_SLIP ", lag)
        })

    @Test
    fun `letters typed right after Delete are corrected and teach nothing at every delay`() {
        val wrong = asOnTime("a letter deleted in the word") { lag ->
            typeLate("привет гдм", lag)
            deleteLate(lag)
            typeLate("к ", lag)
        } + asOnTime("two letters deleted in the word") { lag ->
            typeLate("привет гдмм", lag)
            deleteLate(lag)
            deleteLate(lag)
            typeLate("к ", lag)
        } + asOnTime("a stray letter deleted") { lag ->
            typeLate("привет м", lag)
            deleteLate(lag)
            typeLate("$NEXT_SLIP ", lag)
        } + asOnTime("a word's last letter deleted") { lag ->
            typeLate("привет $NEXT_SLIP", lag)
            deleteLate(lag)
            typeLate("${NEXT_SLIP.last()} ", lag)
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `letters typed right after Delete of the space after a word are as with the reports in time at every delay`() =
        assertEquals(emptyList<String>(), asOnTime("the space after a word deleted") { lag ->
            typeLate("привет ", lag)
            deleteLate(lag)
            typeLate("$NEXT_SLIP ", lag)
        })

    @Test
    fun `Backspace right after the word typed after Delete of the space takes its correction back at every delay`() =
        // The late reports of the word's letters come after its Space, no word open: they are not taken for a tap,
        // which would leave the correction for Backspace to keep (#858).
        assertEquals(emptyList<String>(), asOnTime("the correction taken back", end = NEXT_SLIP) { lag ->
            typeLate("привет ", lag)
            deleteLate(lag)
            typeLate("$NEXT_SLIP ", lag)
            deleteLate(lag)
        })

    @Test
    fun `a history snapshot after Delete of the space and letters keeps their reports in order at every delay`() {
        // Codex on #869: the snapshot read put the Delete's state after the letters' and the report of the
        // selection alone of a letter was taken for a tap, and the reports of the word after it too, which reset the word.
        // No tap here: no report of the word is a move.
        val scenes = listOf<Pair<String, (Int) -> Unit>>(
            "a snapshot after the letters" to { lag ->
                typeLate("привет ", lag)
                deleteLate(lag)
                typeLate(NEXT_SLIP.take(2), lag)
                call("takeFieldSnapshot")
                typeLate("${NEXT_SLIP.drop(2)} ", lag)
            },
            "a snapshot between the Delete and the letters" to { lag ->
                typeLate("привет ", lag)
                deleteLate(lag)
                call("takeFieldSnapshot")
                typeLate("$NEXT_SLIP ", lag)
            },
            "two Deletes with letters between them, then a snapshot" to { lag ->
                typeLate("привет ", lag)
                deleteLate(lag)
                typeLate("гдм", lag)
                deleteLate(lag)
                call("takeFieldSnapshot")
                typeLate("к ", lag)
            },
        )
        val wrong = ArrayList<String>()
        for ((name, scene) in scenes) {
            wrong += asOnTime(name) { lag ->
                moves.clear()
                watchMoves = true
                scene(lag)
                settle()
                if (moves.isNotEmpty()) wrong += "$name, ${if (merged) "merged" else "each edit"}, $lag reports late: taken for a move $moves"
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `two Deletes, a letter and a tap where the cursor is leave the word as with the reports in time at every delay`() =
        // The first Delete's report, late, has the selection of the letter typed where the second Delete left the cursor:
        // it is the Delete's, sent first, so the second Delete's report after it is no move (#877).
        assertEquals(emptyList<String>(), asOnTime("two Deletes, a letter, a tap in place") { lag ->
            typeLate("привет. ", lag)
            deleteLate(lag)
            deleteLate(lag)
            typeLate(NEXT_SLIP.take(1), lag)
            tapInPlace(lag)
            typeLate("${NEXT_SLIP.drop(1)} ", lag)
        })

    /**
     * [scene] in an empty field with its reports up to [LATE_858] reports behind, each edit's own and merged
     * into one a key (#858): the text, what is taught and the words journaled are as with the reports in
     * time, where the text ends with [end] (the word typed last corrected to [NEXT_FIXED]). Returns what differs.
     */
    private fun asOnTime(name: String, end: String = "$NEXT_FIXED ", scene: (lag: Int) -> Unit): List<String> {
        val learner = field("learner") as FinalEditLearner
        val logged = learner.trace
        val taught = ArrayList<String>()
        learner.trace = { event, fields -> if (event in TAUGHT) taught += event; logged(event, fields) }
        val wrong = ArrayList<String>()
        var onTime: List<Any>? = null
        try {
            for (merge in listOf(false, true)) for (lag in 0..LATE_858) {
                merged = merge
                unlearned()
                taught.clear()
                val text = afresh {
                    scene(lag)
                    settle()
                }
                val pieces = journaledTyped(learner).filter { it.length in 1 until NEXT_SLIP.length && NEXT_SLIP.startsWith(it) }
                learner.finish(text)
                val got = listOf(text, taught.toList(), pieces)
                val reference = onTime ?: got.also {
                    onTime = it
                    if (!text.endsWith(end)) wrong += "$name in time: \"$text\", not ending with \"$end\""
                }
                println("$name, ${if (merge) "merged" else "each edit"}, $lag reports late: $got")
                if (got != reference) wrong += "$name, ${if (merge) "merged" else "each edit"}, $lag reports late: $got, in time $reference"
            }
        } finally {
            learner.trace = logged
            merged = false
        }
        return wrong
    }

    /** Backspace, its reports [lag] behind. */
    private fun deleteLate(lag: Int) {
        key(null)
        reportBehind(lag)
    }

    private fun setField(name: String, value: Any?) {
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    /** The words the learner has journaled, as typed. */
    private fun journaledTyped(learner: FinalEditLearner): List<String> {
        val journal = FinalEditLearner::class.java.getDeclaredField("journal").apply { isAccessible = true }.get(learner) as List<*>
        return journal.map { entry ->
            val word = entry!!.javaClass.getDeclaredField("word").apply { isAccessible = true }.get(entry) as CommittedWord
            word.typed
        }
    }

    /** As in a new field, with nothing learned yet: what one run teaches does not change the next. */
    private fun unlearned() {
        (field("learner") as FinalEditLearner).newField()
        (field("correctors") as CorrectorRepository).get("ru")!!.personal = PersonalModel("ru")
    }

    /**
     * The toolbar's [button] ("undoTap" or "redoTap"); its reports reach the keyboard [lag] reports late, as
     * the keys'. The selection it makes before it writes is one of them (#797).
     */
    private fun toolbar(button: String, lag: Int) {
        call(button)
        idle()
        note()
        reportBehind(lag)
    }

    /** Runs [typing] in an empty field, every report in before it; returns the field's text after it. */
    private fun afresh(typing: () -> Unit): String {
        watchMoves = false
        field.setText("")
        note()
        settle()
        typing()
        return field.text.toString()
    }

    /** Every report in, a pause, and the reports of what the pause did. */
    private fun settle() {
        reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        reportAll()
    }

    /** Types [typed]; a report reaches the keyboard once [lag] newer reports are due after it. */
    private fun typeLate(typed: String, lag: Int) {
        for (c in typed) {
            key(c)
            reportBehind(lag)
        }
    }

    /** A tap where the cursor already is: the editor reports the field as it is once more, [lag] reports behind. */
    private fun tapInPlace(lag: Int) {
        val text = field.text
        due.addLast(
            Report(
                Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
                BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
            ),
        )
        reportBehind(lag)
    }

    /** Hands over the reports due but the newest [lag]. */
    private fun reportBehind(lag: Int) {
        while (due.size > lag) report(due.removeFirst())
    }

    /** One key: a character, Space, or with null Backspace. Its reports join [due]. */
    private fun key(c: Char?) {
        val event = when (c) {
            null -> DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)
            ' ' -> DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
            else -> DynamicKeyboardView.KeyEvent(text = c.toString())
        }
        call("timedKey", event)
        idle()
        note()
    }

    /** Every report still due, in order. */
    private fun reportAll() {
        while (due.isNotEmpty()) report(due.removeFirst())
    }

    /** The editor hands [r] to the keyboard; what the keyboard does about it is reported in turn. */
    private fun report(r: Report) {
        service.onUpdateSelection(reportedStart, reportedEnd, r.start, r.end, r.composingStart, r.composingEnd)
        if (watchMoves && r.composingStart >= 0 && (field("expected") as ExpectedField).lastReport == ExpectedField.Report.OTHER) moves += "$r"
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
        due.addLast(now)
        last = now
    }

    /**
     * The field's connection, with Delete key events done as the editor does them: the harness has no
     * window to send them through. An edit outside a batch, or the end of the outermost batch, is
     * reported, as TextView does: the selection Undo makes before it writes is a report of its own (#797).
     */
    private inner class DeleteKeys(target: InputConnection) : InputConnectionWrapper(target, true) {
        private var depth = 0

        private fun <T> edit(block: () -> T): T {
            val done = block()
            if (depth == 0 && !merged) note()
            return done
        }

        override fun beginBatchEdit(): Boolean {
            depth++
            return super.beginBatchEdit()
        }

        override fun endBatchEdit(): Boolean {
            val done = super.endBatchEdit()
            if (--depth == 0 && !merged) note()
            return done
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int) = edit { super.commitText(text, newCursorPosition) }
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = edit { super.setComposingText(text, newCursorPosition) }
        override fun setComposingRegion(start: Int, end: Int) = edit { super.setComposingRegion(start, end) }
        override fun finishComposingText() = edit { super.finishComposingText() }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = edit { super.deleteSurroundingText(beforeLength, afterLength) }
        override fun setSelection(start: Int, end: Int) = edit { super.setSelection(start, end) }

        override fun sendKeyEvent(event: KeyEvent): Boolean = edit {
            if (event.action != KeyEvent.ACTION_DOWN || event.keyCode != KeyEvent.KEYCODE_DEL) return@edit super.sendKeyEvent(event)
            val text = field.text
            val a = Selection.getSelectionStart(text)
            val b = Selection.getSelectionEnd(text)
            if (a != b) text.delete(minOf(a, b), maxOf(a, b)) else if (a > 0) text.delete(a - 1, a)
            true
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
        /** The most reports a report comes behind here: one key or tool may make several. */
        const val MAX_LAG = 4

        /** The most reports behind for the scenes of #858. */
        const val LATE_858 = 5

        /** What the learner teaches from a fix, a revert or an undo kept. */
        val TAUGHT = setOf("learn_fix", "learn_revert", "learn_undo")

        /** The word typed after Undo and Redo, with a slip the keyboard corrects to [NEXT_FIXED]. */
        const val NEXT_SLIP = "гдк"
        const val NEXT_FIXED = "где"
    }
}
