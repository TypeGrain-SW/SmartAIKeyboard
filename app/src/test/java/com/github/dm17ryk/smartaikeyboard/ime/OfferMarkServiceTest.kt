package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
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
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * The word an offered fix would replace is underlined in the message (#564), through the keyboard on a real EditText.
 * The mark is the editor's composing region, so what counts most here is that no edit ever meets it.
 */
@RunWith(RobolectricTestRunner::class)
class OfferMarkServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var edit: EditText
    private lateinit var editor: Editor

    private data class Report(val start: Int, val end: Int, val from: Int, val to: Int)

    /** Reports the editor has yet to hand over, oldest first. */
    private val due = ArrayDeque<Report>()
    private var last = Report(0, 0, -1, -1)
    private var told = 0 to 0
    /** An editor too busy to report anything in a pause. */
    private var busy = false
    /** An editor that never reports its cursor. */
    private var silent = false

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        // Every scene types the same words: none of them may teach the next.
        TypingPrefs(service).learnFromTyping = false
        open()
        letters("en")
    }

    @After
    fun tearDown() = keyboard.close()

    // ------------------------------------------------------------------ it comes with the offer

    @Test
    fun `the word before the last one is underlined while its fix is offered`() {
        type("in th morning ")
        assertEquals("the", offer()?.text)
        pause()
        assertEquals("th", marked())
        assertEquals("in th morning ", text())
        assertEquals("the cursor stays", 14, edit.selectionStart)
    }

    @Test
    fun `it is underlined in Hebrew too`() {
        letters("he")
        type("הי ניסתה ")
        assertEquals("היא", offer()?.text)
        pause()
        assertEquals("הי", marked())
    }

    @Test
    fun `a word typed on the wrong letters is underlined after its Space`() {
        for (lang in listOf("ru", "en")) letters(lang) // makes the lists an offer looks in
        type("so ghbdtn ")
        settle()
        pause()
        assertEquals("привет", offer()?.text)
        assertEquals("ghbdtn", marked())
    }

    @Test
    fun `a mark typed after the last word leaves the earlier word underlined`() {
        type("in th morning")
        type(".")
        pause()
        assertEquals("the", offer()?.text)
        assertEquals("th", marked())
    }

    @Test
    fun `the word being typed keeps its own underline while its correction is offered`() {
        type("a fsr")
        settle()
        pause()
        assertEquals("fsr", marked())
    }

    @Test
    fun `no offer, no underline`() {
        type("in the morning ")
        pause()
        assertNull(offer())
        assertNull(marked())
        assertEquals(0, editor.regions)
    }

    @Test
    fun `quick typing never meets it`() {
        type("in th morning a")
        pause()
        assertEquals("in th morning a", text())
        assertEquals("a", marked())
        assertEquals(0, editor.regions)
    }

    @Test
    fun `the same word elsewhere in the message is not the one underlined`() {
        edit.setText("th, th. ")
        tap(8)
        pause()
        type("in th morning ")
        pause()
        assertEquals("th", marked())
        assertEquals(11, BaseInputConnection.getComposingSpanStart(edit.text))
    }

    // ------------------------------------------------------------------ it goes with the offer

    @Test
    fun `a letter ends it and starts a word of its own`() {
        marking()
        type("c")
        assertEquals("in th morning c", text())
        assertEquals("c", marked())
        type("at ")
        pause()
        assertEquals("in th morning cat ", text())
        assertNull(marked())
    }

    @Test
    fun `Space, a mark, Enter and Delete end it`() {
        for ((key, left) in listOf(" " to "in th morning  ", "," to "in th morning,", "\n" to "in th morning \n", "\b" to "in th morning")) {
            fresh()
            marking()
            type(key)
            assertEquals("after ${key.map { it.code }}", left.trimEnd(' '), text().trimEnd(' '))
            assertEquals("the word is whole", "in th morning", text().take(13))
            if (offer() == null) assertNull("no offer, no mark", marked().takeIf { it == "th" })
        }
    }

    @Test
    fun `holding Delete takes the text from its end`() {
        marking()
        repeat(9) { type("\b") }
        assertEquals("in th", text())
        type("\b")
        assertEquals("in t", text())
    }

    @Test
    fun `the cursor keys end it`() {
        marking()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_LEFT))
        assertNull(marked())
        assertEquals("in th morning ", text())
    }

    @Test
    fun `Shift ends it for the key, and it comes back while the offer stays`() {
        marking()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SHIFT))
        assertNull(marked())
        pause()
        assertEquals("the", offer()?.text)
        assertEquals("th", marked())
    }

    @Test
    fun `a tap elsewhere ends it, and the next letters go where the cursor went`() {
        for (at in listOf(0, 3, 4, 5, 9)) {
            fresh()
            marking()
            tap(at)
            assertNull("tapped at $at", marked().takeIf { it == "th" && offer() != null })
            type("xx")
            reportAll()
            assertEquals("tapped at $at", StringBuilder("in th morning ").insert(at, "xx").toString(), text())
        }
    }

    @Test
    fun `a letter typed before the tap is reported does not replace the word`() {
        for (at in listOf(0, 3, 4, 5, 9)) {
            fresh()
            marking()
            Selection.setSelection(edit.text, at)
            note()
            key("x") // the tap's report is still due
            reportAll()
            assertEquals("tapped at $at", 15, text().length)
            assertEquals("tapped at $at", "in th morning ", text().replaceFirst("x", ""))
        }
    }

    @Test
    fun `a tap on the offer replaces the word and leaves nothing underlined`() {
        marking()
        call("onSuggestionPicked", offer()!!)
        idle(); note(); reportAll()
        assertEquals("in the morning ", text())
        pause()
        assertNull(marked())
        type("a")
        assertEquals("in the morning a", text())
    }

    @Test
    fun `hiding the keyboard, leaving the field and another field end it`() {
        val ends = listOf<Pair<String, () -> Unit>>(
            "window hidden" to { service.onWindowHidden() },
            "view finished" to { service.onFinishInputView(false) },
            "input finished" to { service.onFinishInput() },
            "restarted" to { service.onStartInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }, true) },
        )
        for ((name, end) in ends) {
            fresh()
            marking()
            end()
            assertNull(name, marked())
            assertEquals(name, "in th morning ", text())
        }
    }

    @Test
    fun `text put in by a paste goes to the cursor`() {
        marking()
        val ic = LlmKeyboardService::class.java.getDeclaredMethod("getConnection").apply { isAccessible = true }.invoke(service) as InputConnection
        ic.commitText("tea", 1)
        assertEquals("in th morning tea", text())
        assertNull(marked())
    }

    @Test
    fun `no kind of edit meets the mark, whoever sends it`() {
        val edits = listOf<Pair<String, (InputConnection) -> Unit>>(
            "commit" to { it.commitText("x", 1) },
            "compose" to { it.setComposingText("x", 1) },
            "region" to { it.setComposingRegion(6, 13) },
            "finish" to { it.finishComposingText() },
            "delete" to { it.deleteSurroundingText(1, 0) },
            "delete code points" to { it.deleteSurroundingTextInCodePoints(1, 0) },
            "key" to { it.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)) },
            "select" to { it.setSelection(2, 2) },
            "menu" to { it.performContextMenuAction(android.R.id.selectAll) },
            "action" to { it.performEditorAction(EditorInfo.IME_ACTION_SEND) },
        )
        for ((name, send) in edits) {
            fresh()
            marking()
            editor.met.clear()
            send(LlmKeyboardService::class.java.getDeclaredMethod("getConnection").apply { isAccessible = true }.invoke(service) as InputConnection)
            assertEquals(name, emptyList<String>(), editor.met)
            assertEquals(name, "in th", text().take(5))
        }
    }

    // ------------------------------------------------------------------ late reports

    @Test
    fun `with reports up to six keys late the text is the same, marked or not`() {
        for (lag in 0..6) for (rest in listOf("cat sat ", "\b\bx ", ", so teh ", "\b".repeat(7) + "cat ")) {
            val plain = run { fresh(); late("in th morning ", 0); late(rest, 0); reportAll(); text() }
            fresh()
            marking()
            editor.met.clear()
            late(rest, lag)
            reportAll()
            assertEquals("lag $lag, \"$rest\"", plain, text())
            assertEquals("lag $lag, \"$rest\"", emptyList<String>(), editor.met)
        }
    }

    @Test
    fun `with the offer's own reports late nothing is marked until they are in`() {
        busy = true
        for (lag in 1..5) {
            open()
            late("in th morning ", lag)
            pause()
            assertNull("lag $lag", marked())
            reportAll()
            pause()
            reportAll()
            // A late report may end the offer, as it always did: then there is nothing to mark.
            assertEquals("lag $lag", if (offer() != null) "th" else null, marked())
            assertEquals("in th morning ", text())
        }
    }

    // ------------------------------------------------------------------ where there is none

    @Test
    fun `never in a password or private field or in incognito`() {
        val fields = listOf(
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD },
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING },
        )
        for (info in fields) {
            open(info)
            type("in th morning ")
            pause()
            assertEquals("field ${info.inputType} ${info.imeOptions}", 0, editor.regions)
        }
        TypingPrefs(service).incognito = true
        open()
        type("in th morning ")
        pause()
        assertEquals("incognito", 0, editor.regions)
        TypingPrefs(service).incognito = false
    }

    @Test
    fun `never where the editor gives no cursor reports, no text or no cursor`() {
        silent = true
        open()
        type("in th morning ")
        pause()
        assertEquals("no reports", 0, editor.regions)
        silent = false
        open()
        type("in th morning ")
        editor.noExtracted = true
        pause()
        assertEquals("no cursor", 0, editor.regions)
        open()
        type("in th morning ")
        editor.noText = true
        pause()
        assertEquals("no text", 0, editor.regions)
    }

    @Test
    fun `never where the text before the cursor is not the offer's any more`() {
        type("in th morning ")
        edit.text.replace(3, 5, "at") // by the app, the cursor where it was
        pause()
        assertNull(marked())
        assertEquals("in at morning ", text())
    }

    @Test
    fun `an editor that does not take the region is left alone`() {
        type("in th morning ")
        editor.refusesRegion = true
        pause()
        assertNull(marked())
        editor.refusesRegion = false
        type("cat ")
        assertEquals("in th morning cat ", text())
    }

    @Test
    fun `an editor that refuses to end the mark gets it moved off the word, and no other in this field`() {
        marking()
        editor.refusesEnd = true
        editor.met.clear()
        key("c")
        assertEquals("in th morning c", text())
        assertEquals(emptyList<String>(), editor.met)
        reportAll()
        type("at ")
        assertEquals("in th morning cat ", text())
        assertEquals("marked once", 1, editor.regions)
    }

    @Test
    fun `while the mark cannot be ended at all no letter or delete reaches the word`() {
        for (typed in listOf("cat", "\b\b\b", " ", ",")) {
            fresh()
            marking()
            editor.refusesEnd = true
            editor.refusesRegion = true
            type(typed)
            // A Delete sent as a key goes to the cursor, mark or not.
            assertEquals(typed.map { it.code }.toString(), if (typed[0] == '\b') "in th morning" else "in th morning ", text())
            assertEquals("th", marked())
        }
    }

    @Test
    fun `once the editor ends the mark after all, typing goes on at the cursor`() {
        marking()
        editor.refusesEnd = true
        editor.refusesRegion = true
        type("c") // refused, as by an editor that takes no edit at all
        editor.refusesEnd = false
        editor.refusesRegion = false
        type("at ")
        assertEquals("in th morning at ", text())
        assertNull(marked().takeIf { it == "th" })
    }

    @Test
    fun `a mark that could not be ended does not stop the typing in the next field`() {
        marking()
        editor.refusesEnd = true
        editor.refusesRegion = true
        type("c")
        fresh()
        editor.refusesEnd = true
        type("cat")
        assertEquals("cat", text())
    }

    @Test
    fun `a slow editor is asked once and gets no mark`() {
        type("in th morning ")
        settle()
        assertNotNull(offer())
        val limit = field("readLimit") as ReadLimit
        val cuts = limit.cuts
        editor.slowMs = 1000
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(OfferMark.DELAY_MS + 10))
        assertEquals("the mark's first read", 1, editor.slowReads)
        assertEquals("and no other", 0, editor.readsAfterSlow)
        assertEquals("the read is cut, as a key's is", cuts + 1, limit.cuts)
        assertEquals(0, editor.regions)
    }

    // ------------------------------------------------------------------ cost and log

    @Test
    fun `a key costs no call more, and the key that ends the mark one`() {
        fun calls(typed: String): List<Int> = typed.map { c -> val was = editor.calls; type(c.toString()); editor.calls - was }
        type("in the morning ")
        pause()
        val plain = calls("cat sat ")
        fresh()
        marking()
        val after = calls("cat sat ")
        assertEquals("the first key ends the mark", plain[0] + 1, after[0])
        assertEquals("the others as ever", plain.drop(1), after.drop(1))
    }

    @Test
    fun `the mark is in no log event`() {
        type("in th morning ")
        settle()
        fun events() = FeatureUse.snapshot().mapValues { it.value.count } - "text_check" // it runs in a pause of its own
        val before = events()
        pause()
        assertNotNull(marked())
        assertEquals(before, events())
    }

    // ------------------------------------------------------------------ the editor

    /** The field's connection: counts the calls, notes every edit that meets composing text it is not for. */
    private inner class Editor(target: InputConnection) : InputConnectionWrapper(target, true) {
        var calls = 0
        /** Regions put on a word while none is typed: marks. */
        var regions = 0
        /** Edits sent with a mark on: only its end may be. */
        val met = ArrayList<String>()
        var noText = false
        var noExtracted = false
        var refusesRegion = false
        /** The composing text stays when told to end. */
        var refusesEnd = false
        /** How long the mark's first read takes it, and the reads that came after such a slow one. */
        var slowMs = 0L
        var slowReads = 0
        var readsAfterSlow = 0
        private var markOn = false

        private fun edit(name: String) {
            calls++
            if (markOn) met += name
            markOn = false
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean { edit("commit"); return super.commitText(text, newCursorPosition) }
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean { edit("compose"); return super.setComposingText(text, newCursorPosition) }
        override fun setComposingRegion(start: Int, end: Int): Boolean {
            if (refusesRegion) { calls++; return false }
            if (start == end) markOn = false // an empty region is an end too
            edit("region")
            if (session().currentWord.isEmpty() && end < edit.selectionStart) { regions++; markOn = true }
            return super.setComposingRegion(start, end)
        }
        override fun finishComposingText(): Boolean {
            calls++
            if (refusesEnd) return false
            markOn = false
            return super.finishComposingText()
        }

        private fun read(slow: Boolean = false) {
            calls++
            if (slowReads > 0) readsAfterSlow++
            if (!slow || slowMs == 0L) return
            slowReads++
            ShadowSystemClock.advanceBy(Duration.ofMillis(slowMs))
        }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean { edit("delete"); return super.deleteSurroundingText(beforeLength, afterLength) }
        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            edit("delete code points"); return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
        }
        override fun setSelection(start: Int, end: Int): Boolean { edit("select"); return super.setSelection(start, end) }
        override fun performContextMenuAction(id: Int): Boolean { edit("menu"); return super.performContextMenuAction(id) }
        override fun performEditorAction(editorAction: Int): Boolean { edit("action"); return true }
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            edit("key")
            if (event.action != KeyEvent.ACTION_DOWN) return true
            val text = this@OfferMarkServiceTest.edit.text
            val a = minOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            val b = maxOf(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            when (event.keyCode) {
                KeyEvent.KEYCODE_ENTER -> text.replace(a, b, "\n")
                KeyEvent.KEYCODE_DEL -> if (a != b) text.delete(a, b) else if (a > 0) text.delete(a - 1, a)
                KeyEvent.KEYCODE_DPAD_LEFT -> if (a > 0) Selection.setSelection(text, a - 1)
            }
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? { read(); return if (noText) null else super.getTextBeforeCursor(n, flags) }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? { calls++; return if (noText) null else super.getTextAfterCursor(n, flags) }
        override fun getSelectedText(flags: Int): CharSequence? { calls++; return super.getSelectedText(flags) }
        override fun getCursorCapsMode(reqModes: Int): Int { calls++; return super.getCursorCapsMode(reqModes) }
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            read(slow = request?.hintMaxChars == 1); return if (noExtracted) null else super.getExtractedText(request, flags)
        }
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
            calls++; return if (noText) null else super.getSurroundingText(beforeLength, afterLength, flags)
        }
    }

    // ------------------------------------------------------------------ the keyboard

    private fun open(info: EditorInfo = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }) {
        edit = EditText(keyboard.window)
        keyboard.window.addContentView(edit, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        editor = Editor(edit.onCreateInputConnection(EditorInfo())!!)
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        due.clear()
        last = Report(0, 0, -1, -1)
        told = 0 to 0
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
        if (currentLetters() != "en") letters("en")
        pause()
    }

    /** A new empty field. */
    private fun fresh() = open()

    /** "in th morning ", "the" offered and "th" underlined. */
    private fun marking() {
        type("in th morning ")
        pause()
        assertEquals("th", marked())
    }

    private fun currentLetters() = call("currentLangCode") as String

    private fun letters(lang: String) {
        repeat(3) { if (currentLetters() != lang) call("switchLang", 1) }
        assertEquals(lang, currentLetters())
        idleUntil("the $lang dictionary") { (field("correctors") as CorrectorRepository).get(lang) != null }
        idle()
    }

    /** Keys with every report in time; "\b" is Delete. */
    private fun type(typed: String) = late(typed, 0)

    private fun late(typed: String, lag: Int) {
        for (c in typed) {
            key(c.toString())
            while (due.size > lag) report(due.removeFirst())
        }
    }

    private fun key(c: String) = press(
        when (c) {
            " " -> DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
            "\n" -> DynamicKeyboardView.KeyEvent(special = SpecialKey.ENTER)
            "\b" -> DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)
            else -> DynamicKeyboardView.KeyEvent(text = c)
        },
    )

    private fun press(key: DynamicKeyboardView.KeyEvent) {
        call("timedKey", key)
        idle()
        note()
    }

    private fun tap(at: Int) {
        Selection.setSelection(edit.text, at)
        note()
        reportAll()
    }

    private fun reportAll() {
        while (due.isNotEmpty()) report(due.removeFirst())
    }

    private fun report(r: Report) {
        if (silent) return
        service.onUpdateSelection(told.first, told.second, r.start, r.end, r.from, r.to)
        told = r.start to r.end
        idle()
        note()
    }

    private fun note() {
        val text = edit.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now == last) return
        due.addLast(now)
        last = now
    }

    /** A pause with no key; what the keyboard sends in it is reported, unless the editor is [busy]. */
    private fun pause() {
        repeat(2) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            note()
            if (!busy) reportAll()
        }
    }

    /** The suggestions' thread has nothing left to do. */
    private fun settle() {
        (field("suggestionWorker") as java.util.concurrent.ExecutorService).submit {}.get()
        idle()
    }

    private fun text() = edit.text.toString()

    /** The text the editor underlines as composing; null for none. */
    private fun marked(): String? {
        val from = BaseInputConnection.getComposingSpanStart(edit.text)
        return if (from < 0) null else edit.text.substring(from, BaseInputConnection.getComposingSpanEnd(edit.text))
    }

    /** The fix the strip offers for an earlier word. */
    private fun offer(): SuggestionStripView.Item? {
        val items = SuggestionStripView::class.java.getDeclaredField("lastItems").apply { isAccessible = true }.get(keyboard.strip) as List<*>
        return items.map { it as SuggestionStripView.Item }.firstOrNull { it.fixes != null }
    }

    private fun session() = field("session") as AutocorrectSession

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? =
        LlmKeyboardService::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(service, *args)
}
