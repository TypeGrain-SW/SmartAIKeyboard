package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import kotlin.random.Random

/**
 * Undo and Redo (#367, #381) against random keys and a random app: seeded, so a failure names the
 * sequence that shows it, and the same run each time. The keyboard types, deletes (by its own edits and
 * by key events the editor handles), pastes, selects, moves the cursor, corrects words and taps Undo and
 * Redo; the app meanwhile sends and clears the message, writes text of its own, puts emoji in, makes
 * its own composing text, and reports its selection late or not at all (a tap's report even after the
 * letter typed at the tap, often the letter already there). Some editors ignore the
 * keyboard's composing calls while saying yes to them, as an editor in another app does.
 *
 * After every Undo and Redo:
 * - (a) no text the app took away (a sent message) comes back: every character the Undo or Redo puts in
 *   is one the keyboard's own actions took away since the app last changed the text (which starts the
 *   history afresh), each character told from every other, each coming back once. A sent "aaaa" typed
 *   again and redone is fine; the sent one put back is not, nor an "a" the keyboard took before the
 *   app's Send that only looks like the one sent;
 * - (b) no character the app wrote (the field's own text, what it put in place of the message, its
 *   own emoji) is taken away or changed: Undo only takes back the keyboard's edits. The app writes the
 *   same letters the keyboard types, each marked as its own, so an Undo that takes away the app's "a"
 *   next to the typed "a" (the wrong one of the two) is caught;
 * - (d) the history is what the field holds, as read back, or it was dropped;
 * - (e) an Undo or Redo that changed the text made the change the history planned: the history still
 *   has it to redo (or undo) after the read-back, so a write that broke the text and then dropped the
 *   history is caught;
 * - (c) nothing throws.
 */
@RunWith(RobolectricTestRunner::class)
class UndoRedoFuzzTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    /** What the editor last reported: selection start and end, composing start and end. */
    private var reported = intArrayOf(0, 0, -1, -1)
    /** Undo or Redo writes that landed on composing text an editor kept against the keyboard's word: the accepted limit of (e). */
    private var acceptedOverwrites = 0

    /** The app is acting: what it takes away is not the keyboard's to put back. */
    private var appActing = false
    /** The identity the next character marked gets: no two characters ever share one. */
    private var nextId = 0L

    /**
     * The very characters the keyboard's own actions (its keys, Undo and Redo) took away since the app
     * last changed the text, and not put back since (a). A change of the app's starts the history
     * afresh, so nothing taken before it may come back: neither what the app took (a sent message) nor
     * an earlier character of the keyboard's that only looks the same.
     */
    private val takenByKeys = ArrayList<Taken>()

    /** A character taken away: what it was, and which one ([Mark.id]). */
    private class Taken(val c: Char, val id: Long)

    /**
     * Takes the mark off every character an edit replaces or takes away: what is put there is a new
     * character, not the app's. What goes outside the app's actions is kept as the keyboard's (a).
     */
    private val identity = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
            if (count == 0 || s !is Spannable) return
            val marks = s.getSpans(start, start + count, Mark::class.java)
                .filter { s.getSpanStart(it) >= start && s.getSpanEnd(it) <= start + count }
            if (!appActing) for (i in start until start + count) {
                takenByKeys.add(Taken(s[i], marks.firstOrNull { s.getSpanStart(it) == i }?.id ?: nextId++))
            }
            marks.forEach { s.removeSpan(it) }
        }
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable) = Unit
    }

    /** One character as it was put in, by the app ([AppChar]) or by the keyboard ([KeyChar]): [id] tells it from every other. */
    private open class Mark(val c: Char, val id: Long)
    /** A character the app wrote: Undo must never take it away (b). */
    private class AppChar(c: Char, id: Long) : Mark(c, id)
    /** A character the keyboard put in, marked before an Undo or Redo so what that puts in shows unmarked. */
    private class KeyChar(c: Char, id: Long) : Mark(c, id)

    private class Run(val seed: Long) {
        val random = Random(seed)
        val log = ArrayList<String>()
        /** The editor says yes to finishComposingText and setComposingRegion but ignores them. */
        var ignoresComposing = false
    }

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) keyboard.close()
    }

    @Test
    fun `random keys and a random app never make undo bring back sent text or take the app's`() {
        start(corrects = false)
        runAll(1L..SEQUENCES, corrects = false)
    }

    @Test
    fun `random keys with corrections and a random app never make undo bring back sent text or take the app's`() {
        start(corrects = true)
        runAll(10_001L..10_000L + CORRECTING_SEQUENCES, corrects = true)
    }

    /** Runs every sequence of [seeds]; the failures, up to [MAX_FAILURES] of them, are told together. */
    private fun runAll(seeds: LongRange, corrects: Boolean) {
        val failures = ArrayList<String>()
        for (seed in seeds) {
            try {
                runSequence(Run(seed), corrects)
            } catch (e: AssertionError) {
                failures.add(e.message.orEmpty())
                if (failures.size >= MAX_FAILURES) break
            }
        }
        println("UndoRedoFuzzTest: ${seeds.count()} sequences, ${failures.size} failing, $acceptedOverwrites accepted overwrites of kept composing text")
        if (failures.isNotEmpty()) fail("${failures.size} failing sequences:\n\n" + failures.joinToString("\n\n"))
    }

    // ------------------------------------------------------------------ one sequence

    private fun runSequence(run: Run, corrects: Boolean) {
        val r = run.random
        val ignoresComposing = r.nextInt(3) == 0
        run.ignoresComposing = ignoresComposing
        val keyEvents = r.nextBoolean()
        val initial = if (r.nextBoolean()) "" else appText(run, 1 + r.nextInt(6))
        val inputType = InputType.TYPE_CLASS_TEXT or (if (corrects) 0 else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        run.log.add("field ignoresComposing=$ignoresComposing keyEvents=$keyEvents text=\"$initial\"")
        try {
            openField(inputType, initial) { ic ->
                var c: InputConnection = ic
                if (keyEvents) c = KeyEventEditor(c)
                if (ignoresComposing) c = ComposingIgnoringEditor(c)
                c
            }
            // The last sequence's text, taken away by the new field, is not the keyboard's to put back.
            takenByKeys.clear()
            repeat(ACTIONS) {
                if (r.nextInt(4) == 0) {
                    val before = field.text.toString()
                    appActing = true
                    try { appAction(run) } finally { appActing = false }
                    // The history starts afresh: nothing the keyboard took away before comes back.
                    if (field.text.toString() != before) takenByKeys.clear()
                } else {
                    keyboardAction(run, corrects)
                }
                // The editor's report comes now, later, or not at all; the keyboard's pause runs or not.
                if (r.nextInt(5) != 0) report()
                if (r.nextBoolean()) idle() else settle()
            }
        } catch (e: Throwable) {
            if (e is AssertionError) throw e
            throw AssertionError("(c) seed ${run.seed} threw ${e}\n${run.log.joinToString("\n")}", e)
        }
    }

    private fun keyboardAction(run: Run, corrects: Boolean) {
        val r = run.random
        when (r.nextInt(20)) {
            in 0..5 -> {
                // Often the letter right after the cursor (a doubled letter): which of the two was typed
                // then matters to Undo when the one there is the app's.
                val c = (if (r.nextInt(3) == 0) nextLetter() else null) ?: letter(run)
                run.log.add("key $c")
                key(DynamicKeyboardView.KeyEvent(text = c))
            }
            6 -> {
                if (corrects) {
                    val word = WORDS[r.nextInt(WORDS.size)]
                    run.log.add("word $word")
                    word.forEach { key(DynamicKeyboardView.KeyEvent(text = it.toString())); report() }
                }
                run.log.add("space")
                key(DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))
            }
            7, 8 -> { run.log.add("delete"); key(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }
            9 -> { run.log.add("delete word"); key(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD)) }
            10 -> { run.log.add("delete forward"); key(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_FORWARD)) }
            11 -> {
                val left = r.nextBoolean()
                run.log.add(if (left) "cursor left" else "cursor right")
                key(DynamicKeyboardView.KeyEvent(special = if (left) SpecialKey.CURSOR_LEFT else SpecialKey.CURSOR_RIGHT))
            }
            12 -> { run.log.add("select all"); call("editAction", EditAction.SELECT_ALL) }
            13 -> {
                val text = keyboardText(run, 1 + r.nextInt(4))
                service.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
                run.log.add("paste \"$text\"")
                call("editAction", EditAction.PASTE)
            }
            14 -> { run.log.add("cut"); call("editAction", EditAction.CUT) }
            15 -> {
                tapAnywhere(run)
                if (r.nextBoolean()) {
                    // A quick fix: a letter typed at the tap (often the one there) before the keyboard
                    // reads the field, the tap's report coming before the key or only after it, and maybe
                    // a tap elsewhere at once.
                    val reportedFirst = r.nextBoolean()
                    if (reportedFirst) { run.log.add("report"); report() }
                    val tapped = Selection.getSelectionStart(field.text) to Selection.getSelectionEnd(field.text)
                    val c = nextLetter() ?: letter(run)
                    run.log.add("key $c")
                    key(DynamicKeyboardView.KeyEvent(text = c))
                    if (!reportedFirst && r.nextBoolean()) {
                        // The tap's own report, sent before the key reached the editor, arriving now.
                        run.log.add("tap's report")
                        reportSelection(tapped.first, tapped.second)
                    }
                    if (r.nextBoolean()) { run.log.add("report"); report() }
                    if (r.nextBoolean()) tapAnywhere(run)
                }
            }
            16, 17 -> checkedTap(run, undo = true)
            else -> checkedTap(run, undo = false)
        }
    }

    private fun appAction(run: Run) {
        val r = run.random
        val editable = field.text
        when (r.nextInt(5)) {
            0 -> {
                run.log.add("app sends")
                appSends()
            }
            1 -> {
                val text = appText(run, 1 + r.nextInt(5))
                run.log.add("app sends and writes \"$text\"")
                appSends()
                field.setText(fixed(text))
                field.setSelection(field.text.length)
            }
            2 -> {
                // Its own emoji picker: put in at the cursor.
                val at = Selection.getSelectionEnd(editable).coerceIn(0, editable.length)
                val text = if (r.nextBoolean()) "🦄" else appText(run, 1)
                run.log.add("app puts in \"$text\" at $at")
                editable.insert(at, fixed(text))
            }
            3 -> {
                if (editable.isEmpty()) return
                val a = whole(r.nextInt(editable.length))
                val end = a + 1 + r.nextInt(editable.length - a)
                val b = if (whole(end) != end) end + 1 else end
                run.log.add("app composing $a..$b")
                field.onCreateInputConnection(EditorInfo()).setComposingRegion(a, b)
            }
            else -> {
                // The app replaces some of its own text (its formatting): never what the keyboard typed.
                val spans = editable.getSpans(0, editable.length, AppChar::class.java).filterNot { Character.isSurrogate(it.c) }
                if (spans.isEmpty()) return
                val span = spans[r.nextInt(spans.size)]
                val at = editable.getSpanStart(span)
                val text = appText(run, 1)
                run.log.add("app rewrites $at to \"$text\"")
                editable.removeSpan(span)
                editable.replace(at, at + 1, fixed(text))
            }
        }
    }

    /** A tap in the text: the editor moves the cursor (or selects) itself, never inside an emoji. */
    private fun tapAnywhere(run: Run) {
        val r = run.random
        val n = field.text.length
        val a = whole(r.nextInt(n + 1))
        val b = if (r.nextInt(3) == 0) whole(r.nextInt(n + 1)) else a
        run.log.add("tap $a..$b")
        field.setSelection(minOf(a, b), maxOf(a, b))
    }

    /** [at] in the field, moved back off the middle of an emoji (a surrogate pair), as a tap lands. */
    private fun whole(at: Int): Int {
        val text = field.text
        return if (at in 1 until text.length && Character.isLowSurrogate(text[at]) && Character.isHighSurrogate(text[at - 1])) at - 1 else at
    }

    /** The app's Send: what the field held is gone for good. */
    private fun appSends() {
        field.setText("")
    }

    /** Marks every character not marked yet as the keyboard's: what an Undo or Redo puts in shows unmarked after it. */
    private fun markKeys() {
        val text = field.text
        for (i in text.indices) {
            if (text.getSpans(i, i + 1, Mark::class.java).none { text.getSpanStart(it) == i && text.getSpanEnd(it) == i + 1 }) {
                text.setSpan(KeyChar(text[i], nextId++), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** Where the characters with no mark are: put in since [markKeys]. */
    private fun unmarked(): List<Int> {
        val text = field.text
        return text.indices.filter { i -> text.getSpans(i, i + 1, Mark::class.java).none { text.getSpanStart(it) == i && text.getSpanEnd(it) == i + 1 } }
    }

    /** An Undo or Redo tap, with the invariants checked around it. */
    private fun checkedTap(run: Run, undo: Boolean) {
        val before = field.text.toString()
        val editable = field.text
        val composing = BaseInputConnection.getComposingSpanStart(editable) >= 0
        // The app's characters still there as it wrote them: a character replaced or taken away by any
        // edit loses its mark ([identity]), so only the very ones the app wrote are checked.
        val app = editable.getSpans(0, editable.length, AppChar::class.java)
            .filter { editable.getSpanEnd(it) == editable.getSpanStart(it) + 1 && editable[editable.getSpanStart(it)] == it.c }
            .associateWith { editable.getSpanStart(it) }
        val button = toolbarButton(if (undo) R.string.toolbar_undo_desc else R.string.toolbar_redo_desc, if (undo) R.string.toolbar_undo_none_desc else R.string.toolbar_redo_none_desc)
        if (!button.isEnabled) {
            run.log.add(if (undo) "undo (greyed out)" else "redo (greyed out)")
            return
        }
        run.log.add(if (undo) "UNDO on \"$before\"" else "REDO on \"$before\"")
        markKeys()
        button.performClick()
        idle()
        val after = field.text.toString()
        run.log.add("  -> \"$after\"")
        // Each character put in is one the keyboard's actions took away (this tap's own included) since
        // the app last changed the text, each only once: it comes back as that very character.
        val now = field.text
        for (i in unmarked()) {
            val c = now[i]
            val taken = takenByKeys.indexOfFirst { it.c == c }
            if (taken < 0) failWith(run, "(a) the ${if (undo) "undo" else "redo"} put in '$c', which the keyboard did not take away since the app last changed the text (a sent message)")
            now.setSpan(KeyChar(c, takenByKeys.removeAt(taken).id), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for ((span, at) in app) {
            val start = now.getSpanStart(span)
            val end = now.getSpanEnd(span)
            if (start < 0 || end != start + 1 || now[start] != span.c) failWith(run, "(b) the app's '${span.c}' at $at was taken away or changed")
        }
        val history = field("history") as EditHistory
        val present = history.present
        if (present != null && present.text != after) failWith(run, "(d) the history holds \"${present.text}\", the field \"$after\"")
        if (after != before && !(if (undo) history.canRedo else history.canUndo)) {
            val what = "(e) the ${if (undo) "undo" else "redo"} wrote \"$after\", not what the history planned (it started afresh)"
            // Accepted limit (#381): an editor that says yes to finishComposingText but keeps its
            // composing text has the write land on that text; the read-back sees it and starts afresh.
            if (!(run.ignoresComposing && composing)) failWith(run, what)
            acceptedOverwrites++
            run.log.add("  accepted: $what")
        }
    }

    private fun failWith(run: Run, what: String): Nothing =
        throw AssertionError("$what (seed ${run.seed})\n${run.log.joinToString("\n")}")

    // ------------------------------------------------------------------ text

    /** A letter the keyboard types: mostly the same few (so the same letters sit side by side), else one of many. */
    private fun letter(run: Run): String {
        val r = run.random
        return if (r.nextBoolean()) SAME[r.nextInt(SAME.length)].toString() else MANY[r.nextInt(MANY.length)].toString()
    }

    /** The letter right after the cursor, when it is one the keyboard types here. */
    private fun nextLetter(): String? {
        val text = field.text
        val at = Selection.getSelectionEnd(text)
        val c = if (at in 0 until text.length) text[at] else return null
        return if (c in SAME || c in MANY) c.toString() else null
    }

    private fun keyboardText(run: Run, n: Int) = (1..n).joinToString("") { letter(run) }

    /** Text the app writes: mostly the letters the keyboard types, so the two sit side by side; else capitals and digits. */
    private fun appText(run: Run, n: Int) = (1..n).joinToString("") {
        if (run.random.nextInt(4) == 0) APP[run.random.nextInt(APP.length)].toString() else letter(run)
    }

    /** [text] with each character marked as the app's. */
    private fun fixed(text: String): SpannableString = SpannableString(text).apply {
        text.forEachIndexed { i, c -> setSpan(AppChar(c, nextId++), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    // ------------------------------------------------------------------ the keyboard and the editor

    private fun start(corrects: Boolean) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        field.addTextChangedListener(identity)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        if (corrects) idleUntil("the en dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        idle()
    }

    private fun openField(inputType: Int, text: String, editor: (InputConnection) -> InputConnection) {
        service.onFinishInput()
        field.setText(fixed(text))
        field.setSelection(text.length)
        reported = intArrayOf(text.length, text.length, -1, -1)
        val info = EditorInfo().apply {
            this.inputType = inputType
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = "org.example.chat"
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        serviceField("mStartedInputConnection", editor(field.onCreateInputConnection(EditorInfo())))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        settle()
    }

    private fun key(event: DynamicKeyboardView.KeyEvent) {
        call("timedKey", event)
    }

    /** The editor's report of its selection and composing text, when either changed since the last. */
    private fun report() {
        val text = field.text
        val now = intArrayOf(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now.contentEquals(reported)) return
        service.onUpdateSelection(reported[0], reported[1], now[0], now[1], now[2], now[3])
        reported = now
    }

    /** A report of [start]..[end], an earlier selection whose report the editor sent before the last edit. */
    private fun reportSelection(start: Int, end: Int) {
        val now = intArrayOf(start, end, -1, -1)
        if (now.contentEquals(reported)) return
        service.onUpdateSelection(reported[0], reported[1], now[0], now[1], now[2], now[3])
        reported = now
    }

    private fun settle() {
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    private fun toolbarButton(desc: Int, noneDesc: Int): ImageView {
        val names = setOf(service.getString(desc), service.getString(noneDesc))
        val bar = keyboard.toolbar
        return (0 until bar.childCount).map { bar.getChildAt(it) }.filterIsInstance<ImageView>()
            .single { it.contentDescription in names }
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

    /** An editor that ignores finishComposingText and setComposingRegion yet says yes to both, as one in another app does. */
    private class ComposingIgnoringEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun finishComposingText(): Boolean = true
        override fun setComposingRegion(start: Int, end: Int): Boolean = true
    }

    /** An editor that handles Delete key events (the test's EditText takes none): the selection goes, or else the character before the cursor. */
    private class KeyEventEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> if (super.getSelectedText(0).isNullOrEmpty()) super.deleteSurroundingTextInCodePoints(1, 0) else super.commitText("", 1)
                    KeyEvent.KEYCODE_FORWARD_DEL -> if (super.getSelectedText(0).isNullOrEmpty()) super.deleteSurroundingTextInCodePoints(0, 1) else super.commitText("", 1)
                    else -> return super.sendKeyEvent(event)
                }
            }
            return true
        }
    }

    private companion object {
        const val SEQUENCES = 3000L
        const val CORRECTING_SEQUENCES = 600L
        const val ACTIONS = 14
        const val MAX_FAILURES = 8
        const val PAUSE_MS = 400L
        const val SAME = "aш"
        const val MANY = "bcdefghijklmnopqrstuvwxyzбвгджзклмнпрстфхצקרשת"
        const val APP = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val WORDS = listOf("fsr", "teh", "glorp", "snibbet", "a", "thw")
    }
}
