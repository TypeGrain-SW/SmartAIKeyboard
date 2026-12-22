package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.text.TextUtils
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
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
 * How often a key reads the editor (#345): each read is a call into the app, about 15 ms in Telegram
 * with power saving on, and a letter key used to make 7 to 10 of them. The keyboard types here into a
 * real EditText through its own InputConnection, counted, and gets the selection reports the editor
 * would send after each key.
 *
 * The other tests pin what the keys do (Shift at a sentence start, the corrector's context word,
 * punctuation, Delete, text the app changed itself), so fewer reads change nothing the user sees.
 */
@RunWith(RobolectricTestRunner::class)
class KeyEditorReadsTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var editor: CountingConnection
    /** The `word` events of the autocorrect session: one per finished word. */
    private val words = ArrayList<Map<String, Any?>>()
    private var reportedStart = 0
    private var reportedEnd = 0

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        editor = CountingConnection(field.onCreateInputConnection(EditorInfo()))
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = TELEGRAM
        }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        // The dictionary's arrival refreshed the strip; the field's own start is not counted.
        idle()
        val session = field("session") as AutocorrectSession
        session.trace = { event, fields -> if (event == "word") words.add(fields.toMap()) }
        editor.reads = 0
    }

    @After
    fun tearDown() = keyboard.close()

    @Test
    fun `a letter key reads the editor at most twice`() {
        val reads = type("Hello there, my frien")
        val letters = reads.filter { (key, _) -> key.single().isLetter() }
        assertTrue("no letters typed", letters.size > 10)
        val over = letters.filter { (_, n) -> n > MAX_READS_PER_KEY }
        assertTrue("letter keys with more than $MAX_READS_PER_KEY editor reads: $over", over.isEmpty())
        assertEquals("Hello there, my frien", field.text.toString())
    }

    @Test
    fun `space and punctuation read the editor at most twice`() {
        val reads = type("Hello there, my friend. ")
        val others = reads.filter { (key, _) -> !key.single().isLetter() }
        val over = others.filter { (_, n) -> n > MAX_READS_PER_KEY }
        assertTrue("space or punctuation keys with more than $MAX_READS_PER_KEY editor reads: $over", over.isEmpty())
    }

    @Test
    fun `a letter right after a space, before the space is reported or read, reads the editor at most twice`() {
        type("Hello there")
        val counted = ArrayList<Pair<String, Int>>()
        for (c in " my") {
            // Back to back: no report and no pause between the keys, so the read due after the space is still to run.
            editor.reads = 0
            call("timedKey", keyFor(c))
            counted.add(c.toString() to editor.reads)
        }
        assertTrue("keys with more than $MAX_READS_PER_KEY editor reads: $counted", counted.all { (_, n) -> n <= MAX_READS_PER_KEY })
        idle()
        assertEquals("Hello there my", field.text.toString())
    }

    @Test
    fun `a digit right after a space, before the space is reported or read, reads the editor at most twice`() {
        type("Hello there")
        val counted = ArrayList<Pair<String, Int>>()
        for (c in " 1") {
            editor.reads = 0
            call("timedKey", keyFor(c))
            counted.add(c.toString() to editor.reads)
        }
        assertTrue("keys with more than $MAX_READS_PER_KEY editor reads: $counted", counted.all { (_, n) -> n <= MAX_READS_PER_KEY })
        idle()
        assertEquals("Hello there 1", field.text.toString())
    }

    @Test
    fun `a letter typed over a selection reads the editor at most twice`() {
        type("Hello there")
        field.setSelection(6, 11)
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)) // the keyboard has read the selection
        idle()
        editor.reads = 0
        call("timedKey", keyFor('w'))
        val reads = editor.reads
        idle()
        assertEquals("Hello w", field.text.toString())
        assertTrue("$reads editor reads", reads <= MAX_READS_PER_KEY)
    }

    @Test
    fun `a digit typed over a selection reads the editor once`() {
        type("Hello there")
        field.setSelection(6, 11)
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)) // the keyboard has read the selection
        idle()
        editor.reads = 0
        call("timedKey", keyFor('1'))
        val reads = editor.reads
        idle()
        assertEquals("Hello 1", field.text.toString())
        assertEquals("one read takes the selected text and both sides of it", 1, reads)
    }

    @Test
    fun `a digit typed over a selection in an editor that gives no surrounding text reads the editor at most twice`() {
        editor.surrounding = false
        // A field of another app: what the last one gave is not taken for this one's.
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            packageName = "org.example.notes"
        }
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
        type("Hello there")
        field.setSelection(6, 11)
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)) // the keyboard has read the selection
        idle()
        editor.reads = 0
        call("timedKey", keyFor('1'))
        val reads = editor.reads
        val kinds = editor.kinds.toList()
        idle()
        assertEquals("Hello 1", field.text.toString())
        assertTrue("reads: $kinds", reads <= MAX_READS_PER_KEY)
    }

    @Test
    fun `a selection report reads the editor at most once`() {
        type("Hello there")
        val counted = ArrayList<Int>()
        for (c in " my friend") {
            pressQuietly(c)
            editor.reads = 0
            report()
            counted.add(editor.reads)
        }
        assertTrue("selection reports with more than one read: $counted", counted.all { it <= 1 })
    }

    @Test
    fun `shift follows the start of a sentence`() {
        assertTrue("no capital at the start of the field", shiftOn())
        type("Hi")
        assertFalse("a capital in the middle of a word", shiftOn())
        type(", ")
        assertFalse("a capital after a comma", shiftOn())
        type("you. ")
        assertTrue("no capital after a full stop", shiftOn())
        type("Ok")
        assertFalse(shiftOn())
        assertEquals("Hi, you. Ok", field.text.toString())
    }

    @Test
    fun `the corrector gets the word before as context`() {
        type("good morning to you ")
        assertEquals(listOf("good", "morning", "to", "you"), words.map { it["typed"] })
        assertEquals(listOf(BigramModel.START, "good", "morning", "to"), words.map { it["context"] })
    }

    @Test
    fun `a typo is corrected by space and put back by delete`() {
        type("a fsr ")
        assertEquals("a far ", field.text.toString())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("a fsr", field.text.toString())
    }

    @Test
    fun `punctuation sticks to the word and a comma gets its space`() {
        type("hello ,")
        assertEquals("hello,", field.text.toString())
        type("world")
        assertEquals("hello, world", field.text.toString())
    }

    @Test
    fun `delete takes letters off the word being typed`() {
        type("helo")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        type("llo ")
        assertEquals("hello ", field.text.toString())
        assertEquals(listOf("hello"), words.map { it["typed"] })
    }

    @Test
    fun `a letter right after a word in the field picks it up again`() {
        appSets("good morn")
        type("ing ")
        assertEquals("good morning ", field.text.toString())
        assertEquals("morning", words.last()["typed"])
        assertEquals("good", words.last()["context"])
    }

    @Test
    fun `text the app changed is read again, reported or not`() {
        type("hello ")
        // The app puts its own text in (a draft, a formatting rule) and reports the new cursor.
        appSets("Sure thing ")
        assertFalse("a capital after a plain word", shiftOn())
        type("pal ")
        assertEquals("thing", words.last()["context"])
        assertEquals("Sure thing pal ", field.text.toString())

        // Again, with the report still on its way when the next key comes.
        appSets("We met. ", report = false)
        type("then ")
        assertEquals(BigramModel.START, words.last()["context"])
        assertEquals("We met. then ", field.text.toString())
    }

    @Test
    fun `a cursor the app moved is where the next word goes`() {
        type("one three ")
        field.setSelection(4) // after "one ": the user taps there
        report()
        type("two ")
        assertEquals("one two three ", field.text.toString())
        assertEquals("one", words.last()["context"])
    }

    @Test
    fun `a letter on a word being typed reads the editor once`() {
        val text = "Hello there my friend"
        val reads = type(text)
        // Every letter but the first of a word: the check that the word is still there (#392) is that read.
        val onWord = reads.filterIndexed { i, (key, _) -> key.single().isLetter() && i > 0 && text[i - 1].isLetter() }
        assertTrue("no letters typed on a word", onWord.size > 10)
        val over = onWord.filter { (_, n) -> n > 1 }
        assertTrue("letters typed on a word with more than one editor read: $over", over.isEmpty())
    }

    @Test
    fun `a letter right after the app's send, before its report, does not bring the sent word back`() {
        type("glorp")
        // The app's Send: it sends the message and empties the field; its report has not come yet (#392).
        appSets("", report = false)
        press(keyFor('x'))
        assertEquals("x", field.text.toString())
        assertEquals("x", session().currentWord)
    }

    @Test
    fun `a letter right after the app's send, reported, does not bring the sent word back`() {
        type("glorp")
        appSets("")
        type("x")
        assertEquals("x", field.text.toString())
    }

    @Test
    fun `a space or a comma right after the app's send, before its report, does not bring the sent word back`() {
        type("glorp")
        appSets("", report = false)
        press(keyFor(' '))
        assertFalse("the sent word came back: \"${field.text}\"", field.text.contains("glorp"))

        type("Hello glorp")
        appSets("", report = false)
        press(keyFor(','))
        assertFalse("the sent word came back: \"${field.text}\"", field.text.contains("glorp"))
    }

    @Test
    fun `late reports of the keyboard's own edits keep the word being typed`() {
        type("say ")
        // Each key's report comes only after the next key: the editor is behind, not changed by the app.
        val sent = ArrayList<IntArray>()
        for (c in "glorp") {
            call("timedKey", keyFor(c))
            idle()
            sent.add(fieldReport())
            if (sent.size >= 2) report(sent[sent.size - 2])
            assertEquals("the word was dropped at \"$c\"", "glorp".substring(0, sent.size), session().currentWord)
        }
        report(sent.last())
        assertEquals("say glorp", field.text.toString())
        type(" ")
        assertEquals("glorp", words.last()["typed"])
    }

    @Test
    fun `a letter after a tap still to be reported goes where the cursor went`() {
        type("one two")
        field.setSelection(3) // after "one": the user taps there; the report has not come yet
        press(keyFor('s'))
        assertEquals("ones two", field.text.toString())
    }

    @Test
    fun `caps mode read from the text matches the editor's`() {
        val modes = listOf(
            TextUtils.CAP_MODE_SENTENCES,
            TextUtils.CAP_MODE_WORDS,
            TextUtils.CAP_MODE_CHARACTERS,
            TextUtils.CAP_MODE_SENTENCES or TextUtils.CAP_MODE_WORDS,
        )
        for (text in CAPS_TEXTS) for (mode in modes) {
            val expected = TextUtils.getCapsMode(text, text.length, mode)
            assertEquals("\"$text\" mode $mode", expected, capsModeBefore(text, whole = true, reqModes = mode))
            // With the start of the text cut off, the answer is the same or "cannot tell".
            for (cut in 1..text.length) {
                val part = text.substring(cut)
                val partial = capsModeBefore(part, whole = false, reqModes = mode)
                if (partial != null) assertEquals("\"$text\" from $cut, mode $mode", expected, partial)
            }
        }
    }

    @Test
    fun `caps mode read from text with emoji is the same or cannot tell with the start cut off`() {
        fun s(vararg cps: Int) = buildString { cps.forEach { appendCodePoint(it) } }
        val grin = s(0x1F600)
        val texts = mapOf(
            "abc. $grin " to true,
            "abc!$grin$grin " to true,
            "Привет. " + s(0x1F44D, 0x1F3FD) + " " to true,
            "abc. " + s(0x1F468, 0x200D, 0x1F469, 0x200D, 0x1F467) + " " to true,
            "abc. " + s(0x2764, 0xFE0F) + " " to true,
            "abc. " + s('1'.code, 0xFE0F, 0x20E3) + " " to true,
            "(Ура! $grin) " to true,
            "abc.\n$grin " to true,
            "abc $grin " to false,
            "abc. 5 $grin " to false,
            "e.g. $grin " to false,
        )
        for ((text, starts) in texts) {
            val whole = capsModeBefore(text, whole = true, reqModes = TextUtils.CAP_MODE_SENTENCES)!!
            assertEquals("\"$text\"", starts, whole != 0)
            for (cut in 1..text.length) {
                val partial = capsModeBefore(text.substring(cut), whole = false, reqModes = TextUtils.CAP_MODE_SENTENCES)
                if (partial != null) assertEquals("\"$text\" from $cut", whole, partial)
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Types [text] key by key (a space is the space bar); returns each key with its editor reads. */
    private fun type(text: String): List<Pair<String, Int>> = text.map { c -> c.toString() to press(keyFor(c)) }

    private fun keyFor(c: Char) =
        if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString())

    /** One key, as the keys view sends it, then the editor's selection report; returns the key's reads. */
    private fun press(event: DynamicKeyboardView.KeyEvent): Int {
        editor.reads = 0
        call("timedKey", event)
        val reads = editor.reads
        report()
        idle()
        return reads
    }

    /** A key with no selection report after it yet. */
    private fun pressQuietly(c: Char) {
        call("timedKey", keyFor(c))
        idle()
    }

    /** The app replaces the whole text with [text], the cursor at its end. */
    private fun appSets(text: String, report: Boolean = true) {
        field.setText(text)
        field.setSelection(text.length)
        if (report) report()
    }

    /** What the editor tells the keyboard after a change: the selection and the composing region. */
    private fun report() = report(fieldReport())

    /** The field's selection and composing region now, as [report] tells them. */
    private fun fieldReport(): IntArray {
        val text = field.text
        return intArrayOf(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
    }

    /** A report of [state] ([fieldReport]), maybe one taken earlier: a report that comes late. */
    private fun report(state: IntArray) {
        val (start, end, composingStart, composingEnd) = state
        service.onUpdateSelection(reportedStart, reportedEnd, start, end, composingStart, composingEnd)
        reportedStart = start
        reportedEnd = end
    }

    private fun session() = field("session") as AutocorrectSession

    private fun shiftOn(): Boolean {
        val keys = field("dyn") as DynamicKeyboardView
        val method = DynamicKeyboardView::class.java.getDeclaredMethod("isShiftActive").apply { isAccessible = true }
        return method.invoke(keys) as Boolean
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

    /** The editor's InputConnection, with every read counted. */
    class CountingConnection(target: InputConnection) : InputConnectionWrapper(target, true) {
        var reads = 0
            set(value) {
                field = value
                if (value == 0) kinds.clear()
            }
        /** What was read, in order, since [reads] was last set to 0. */
        val kinds = ArrayList<String>()

        private fun count(kind: String) {
            reads++
            kinds.add(kind)
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? { count("before"); return super.getTextBeforeCursor(n, flags) }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? { count("after"); return super.getTextAfterCursor(n, flags) }
        override fun getSelectedText(flags: Int): CharSequence? { count("selected"); return super.getSelectedText(flags) }
        override fun getCursorCapsMode(reqModes: Int): Int { count("caps"); return super.getCursorCapsMode(reqModes) }
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? { count("extracted"); return super.getExtractedText(request, flags) }
        /** False for an editor that gives no getSurroundingText (it answers null). */
        var surrounding = true

        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
            count("surrounding")
            return if (surrounding) super.getSurroundingText(beforeLength, afterLength, flags) else null
        }
    }

    private companion object {
        const val TELEGRAM = "org.telegram.messenger"
        /** #345: at most this many editor reads for a key on the usual path. */
        const val MAX_READS_PER_KEY = 2

        /** Text before the cursor for the caps-mode check: sentence ends, quotes, brackets, abbreviations. */
        val CAPS_TEXTS = listOf(
            "", " ", "  ", "\n", "a\n", "a\n  ", "word", "word ", "word  ", "word.", "word. ", "word.  ", "word? ",
            "word! ", "word, ", "e.g. ", "i.e. x", "Mr. ", "U.S. ", "a. \"", "a. (", "a. \"(", "end.\" ", "end.) ",
            "end.\") ", "(end.) ", "\"", "'", "(", "word '", "ok.\t", "3.5 ", "ok... ", "ok.. ", "а. ", "конец. ",
            "x «", "end.» ", "...", ". ", ".", "abc.def. ", "abcdef. ", "a.b ", "\" ", "\") ",
        )
    }
}
