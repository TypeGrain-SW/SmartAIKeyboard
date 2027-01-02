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
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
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
 *   history afresh), each character told from every other by where it was taken from, each coming back
 *   once. A sent "aaaa" typed again and redone is fine; the sent one put back is not, nor an "a" the
 *   keyboard took before the app's Send, nor the app's "a" put back where the app took it while the
 *   keyboard took another "a" elsewhere ([checkRestored]);
 * - (b) no character the app wrote (the field's own text, what it put in place of the message, its
 *   own emoji) is taken away or changed: Undo only takes back the keyboard's edits. The app writes the
 *   same letters the keyboard types, each marked as its own, so an Undo that takes away the app's "a"
 *   next to the typed "a" (the wrong one of the two) is caught;
 * - (d) the history is what the field holds, as read back, or it was dropped;
 * - (e) an Undo or Redo that changed the text made the change the history planned: the history still
 *   has it to redo (or undo) after the read-back, so a write that broke the text and then dropped the
 *   history is caught. The one accepted exception: an editor that keeps its composing text against
 *   the keyboard has the write land on exactly that text, and the history starts afresh; then
 *   nothing taken away before may come back ([landsOnComposing]);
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
    /** Counts the removals, so the latest one at a place is told from earlier ones there. */
    private var clock = 0L
    /** An Undo or Redo being checked is under way: what it puts in is fresh, to be checked (a). */
    private var tapping = false

    /**
     * Every character the field held since it opened, in order (a): the ones it holds now ([Occ.gone]
     * null), as the text has them, and the ones taken away, each kept where it was taken from, among
     * them. Each one is itself: a character put back is a new one unless it is taken for one taken away
     * there ([checkRestored]).
     */
    private val shadow = ArrayList<Occ>()

    /** How a character left the field: by the keyboard's own actions, which Undo may put back, or another way, which it may not. */
    private enum class Gone { KEYS, FORBIDDEN }

    /**
     * One character of [shadow]: [gone] null while the field holds it; [fresh] when put in by the Undo or
     * Redo being checked. [madeIn] and [takenIn]: the action of the run ([keysAction]) in which the keyboard
     * put it in or took it away; 0 for the app's doing, or the field's text as it opened.
     */
    private class Occ(
        val c: Char,
        var gone: Gone? = null,
        var at: Long = 0,
        var fresh: Boolean = false,
        val madeIn: Long = 0,
        var takenIn: Long = 0,
    )

    /** Counts the actions of a run: what the keyboard puts in and takes away in one of them is one step of its own. */
    private var action = 0L

    private val sessionField = LlmKeyboardService::class.java.getDeclaredField("session").apply { isAccessible = true }

    /** The action of the late check under way ([keysAction]): numbered apart from [action], below 0. */
    private var lateCount = 0L

    /** Whether the keyboard's last edit was made in a late check. */
    private var lastEditLate = false

    /**
     * The action an edit of the keyboard is made in: [action], or one of its own when the late check of
     * the words typed while the dictionary loaded writes it (#285, [AutocorrectSession.writingLate]).
     * That check runs when the dictionary comes, at the editor's next report, or when the next word is
     * finished, so in whatever action is under way then: never the key's own, which it did not make,
     * nor is the key's letter a part of the correction's step.
     */
    private fun keysAction(): Long {
        val late = (sessionField.get(service) as AutocorrectSession).writingLate
        if (late && !lastEditLate) lateCount--
        lastEditLate = late
        return if (late) lateCount else action
    }

    /** Where the [index]th character the field holds is in [shadow]; its size for the end. */
    private fun shadowIndex(index: Int): Int {
        var held = 0
        for ((i, o) in shadow.withIndex()) {
            if (o.gone != null) continue
            if (held == index) return i
            held++
        }
        return shadow.size
    }

    /** The characters the edit under way replaces, as [shadow] holds them. */
    private var replacing: List<Occ> = emptyList()

    /**
     * Follows each edit in [shadow]: what goes stays there, taken away (by the keys, or else for good);
     * what comes is new, put after what was taken there. The same letters at either end of what is
     * replaced and what replaces it stay ("ap" made "a" takes away the "p"): no text tells the two apart.
     * Also takes the mark off every character an edit replaces or takes away: what is put there is a new
     * character, not the app's (b).
     */
    private val identity = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
            replacing = shadow.filter { it.gone == null }.subList(start, start + count).toList()
            if (count == 0 || s !is Spannable) return
            s.getSpans(start, start + count, Mark::class.java)
                .filter { s.getSpanStart(it) >= start && s.getSpanEnd(it) <= start + count }
                .forEach { s.removeSpan(it) }
        }
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
            val old = replacing
            replacing = emptyList()
            var kept = 0
            while (kept < old.size && kept < count && old[kept].c == s[start + kept]) kept++
            var keptEnd = 0
            while (keptEnd < old.size - kept && keptEnd < count - kept && old[old.size - 1 - keptEnd].c == s[start + count - 1 - keptEnd]) keptEnd++
            clock++
            val keys = if (appActing) 0L else keysAction()
            for (o in old.subList(kept, old.size - keptEnd)) {
                o.gone = if (appActing) Gone.FORBIDDEN else Gone.KEYS
                o.at = clock
                o.takenIn = keys
            }
            // After whatever was taken away there: right before the next character the field holds.
            val at = shadowIndex(start + kept)
            val added = s.subSequence(start + kept, start + count - keptEnd)
            if (!tapping && !appActing && retyped(added, at)) return
            for (k in added.indices) shadow.add(at + k, Occ(added[k], fresh = true, madeIn = keys))
        }
        override fun afterTextChanged(s: Editable) = Unit
    }

    /**
     * [added], put in before [shadow]'s [at] by the keyboard but not by the Undo or Redo being checked, is the very
     * letters taken away right there, in order (an editor that takes a word away and writes it back): they
     * are those again, where they were. Else false, and they are new.
     */
    private fun retyped(added: CharSequence, at: Int): Boolean {
        if (added.isEmpty()) return false
        var from = at
        while (from > 0 && shadow[from - 1].gone != null) from--
        val again = ArrayList<Occ>()
        for (j in from until at) if (again.size < added.length && shadow[j].c == added[again.size]) again.add(shadow[j])
        if (again.size < added.length) return false
        for (o in again) o.gone = null
        return true
    }

    /** The app changed the text: the history starts afresh, so nothing taken away before may come back. */
    private fun appChanged() {
        for (o in shadow) if (o.gone == Gone.KEYS) o.gone = Gone.FORBIDDEN
    }

    /** A character as the app put it in ([AppChar]): Undo must never take it away (b). */
    private open class Mark(val c: Char)
    private class AppChar(c: Char) : Mark(c)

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

    /**
     * As above, the dictionary still loading as the field opens (#285): a word and a space come first,
     * and the dictionary arrives a few actions later, so the words finished meanwhile are corrected late
     * (the word taken away and its correction put in, as two edits), Undo and the app acting around that.
     */
    @Test
    fun `random keys with corrections while the dictionary loads never make undo bring back sent text or take the app's`() {
        start(corrects = true)
        runAll(20_001L..20_000L + LOADING_SEQUENCES, corrects = true, loading = true)
    }

    /**
     * Sequences a wider run found wrong (#381), each on its own: edits next to composing text an editor
     * kept against the keyboard taken as done, so the app's Send passed for the keyboard's Delete (3116)
     * and an Undo wrote over that composing text (10733).
     *
     * Not here, the accepted limits of the same run (the "Watch for" of changes/381): a report the run
     * skips stands for the app's change and the keyboard's next edit landing in one frame, so the editor
     * reports them as one. The app's Send then hides behind the keyboard's composing word typed in again
     * (8984, 13744) or behind a Delete key the editor ignored (11673); the app writes and clears the field
     * unseen before Redo (3436, and 21797 of the run with the dictionary loading); and the app's Send leaves what a word Delete refused by kept composing
     * text would have left (7935).
     */
    @Test
    fun `sequences that once made undo bring back sent text stay right`() {
        start(corrects = false)
        runAll(listOf(3116L), corrects = false)
    }

    @Test
    fun `sequences with corrections that once made undo write text the field never held stay right`() {
        start(corrects = true)
        runAll(listOf(10_733L), corrects = true)
    }

    /** Runs every sequence of [seeds]; the failures, up to [MAX_FAILURES] of them, are told together. */
    private fun runAll(seeds: Iterable<Long>, corrects: Boolean, loading: Boolean = false) {
        val failures = ArrayList<String>()
        for (seed in seeds) {
            try {
                runSequence(Run(seed), corrects, loading)
            } catch (e: AssertionError) {
                failures.add(e.message.orEmpty())
                if (failures.size >= MAX_FAILURES) break
            }
        }
        println("UndoRedoFuzzTest: ${seeds.count()} sequences, ${failures.size} failing, $acceptedOverwrites accepted overwrites of kept composing text")
        if (failures.isNotEmpty()) fail("${failures.size} failing sequences:\n\n" + failures.joinToString("\n\n"))
    }

    // ------------------------------------------------------------------ one sequence

    private fun runSequence(run: Run, corrects: Boolean, loading: Boolean = false) {
        val r = run.random
        val ignoresComposing = r.nextInt(3) == 0
        run.ignoresComposing = ignoresComposing
        val keyEvents = r.nextBoolean()
        val initial = if (r.nextBoolean()) "" else appText(run, 1 + r.nextInt(6))
        val inputType = InputType.TYPE_CLASS_TEXT or (if (corrects) 0 else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        // Drawn only for these runs, so the others stay the sequences they were.
        val loadsAt = if (loading) 1 + r.nextInt(LOADED_BY) else -1
        run.log.add("field ignoresComposing=$ignoresComposing keyEvents=$keyEvents text=\"$initial\"")
        if (loading) {
            run.log.add("the dictionary is loading")
            dictionaryLoading()
        }
        try {
            openField(inputType, initial) { ic ->
                var c: InputConnection = ic
                if (keyEvents) c = KeyEventEditor(c)
                if (ignoresComposing) c = ComposingIgnoringEditor(c)
                c
            }
            repeat(ACTIONS) { i ->
                action++
                if (i == loadsAt) {
                    run.log.add("the dictionary is loaded")
                    dictionaryLoaded()
                }
                if (loading && i == 0) {
                    typeWord(run)
                } else if (r.nextInt(4) == 0) {
                    val before = field.text.toString()
                    val was = shadow.map { Occ(it.c, it.gone, it.at, madeIn = it.madeIn, takenIn = it.takenIn) }
                    appActing = true
                    try { appAction(run) } finally { appActing = false }
                    if (field.text.toString() != before) {
                        appChanged()
                    } else {
                        // The app wrote back what was there: for the keyboard, nothing changed.
                        shadow.clear()
                        shadow.addAll(was)
                    }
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
        } finally {
            if (loading) dictionaryLoaded()
        }
    }

    /** A word of [WORDS], one letter at a time, then a space. */
    private fun typeWord(run: Run) {
        val word = WORDS[run.random.nextInt(WORDS.size)]
        run.log.add("word $word")
        word.forEach { key(DynamicKeyboardView.KeyEvent(text = it.toString())); report() }
        run.log.add("space")
        key(DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))
    }

    private val correctors: CorrectorRepository get() = field("correctors") as CorrectorRepository

    private val loadedLang = CorrectorRepository::class.java.getDeclaredField("loadedLang").apply { isAccessible = true }

    /** The dictionary, loaded once, is taken for still loading: the keyboard types plainly and keeps the words for a late check. */
    private fun dictionaryLoading() {
        loadedLang.set(correctors, null)
    }

    /** The dictionary arrives, as the repository tells the keyboard (#285); nothing when it is there already. */
    private fun dictionaryLoaded() {
        if (loadedLang.get(correctors) == "en") return
        loadedLang.set(correctors, "en")
        correctors.onLoaded("en", correctors.get("en"), 0L)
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
                    typeWord(run)
                } else {
                    run.log.add("space")
                    key(DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))
                }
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

    /**
     * (a): each character the Undo or Redo put in ([Occ.fresh]) is taken for one taken away where it now
     * stands, and must be one the keyboard's actions took. Where it stands, exactly: between the
     * characters still there right before and after it. Each one taken away stays in [shadow] between
     * the ones it stood between, through every later edit, so that gap is its place; one put back
     * anywhere else is a new character, even the same letter next to its place ("aa": the keyboard's
     * Undo puts its "a" where it took it, not by the other one). A character the keyboard put in is no
     * boundary for the ones it took away in that same action ([madeWithTaken]: "fsr " taken away and
     * "far " put in, a late correction; its Undo keeps the "f" there and puts the "s" after it). Of the same letters taken away there, the latest taken is the one put back, as an Undo puts back the
     * latest first; it must not be one taken for good (by the app, or before the app last changed the
     * text). One taken for good at that very place before the keyboard took its own gives the same text
     * either way, so no test can tell them apart; anywhere else it fails. Taken for it, it is that one
     * again, and is not put back twice. Gives what went wrong, or null.
     */
    private fun checkRestored(): String? {
        if (shadow.filter { it.gone == null }.map { it.c }.joinToString("") != field.text.toString()) return "the test lost track of the text"
        // Those already taken for what they were stay fresh: what this tap put in next to them is still near.
        val done = HashSet<Occ>()
        try {
            return restoreEach(done)
        } finally {
            for (o in shadow) o.fresh = false
        }
    }

    /**
     * [taken] is in the field again in place of [put]: as near where it was taken from as the text lets
     * it be, so what was taken on its far side stays there.
     */
    private fun putBack(taken: Occ, put: Occ) {
        val p = shadow.indexOf(put)
        shadow.removeAt(p)
        val t = shadow.indexOf(taken)
        // The characters the field holds between where it was taken and where it is put: it goes past them, and no further.
        val target = if (t < p) {
            (t + 1 until p).lastOrNull { shadow[it].gone == null }
        } else {
            (p until t).firstOrNull { shadow[it].gone == null }
        }
        if (target != null) {
            shadow.removeAt(t)
            shadow.add(target, taken)
        }
        taken.gone = null
        taken.fresh = true
    }

    /** [shadow] as a failure shows it: [x] taken by the keys, {x} taken for good, x* put in by this tap. */
    private fun shadowShown() = shadow.joinToString("", "(the text, with what was taken away: ", ")") {
        when (it.gone) {
            Gone.KEYS -> "[${it.c}]"
            Gone.FORBIDDEN -> "{${it.c}}"
            null -> if (it.fresh) "${it.c}*" else "${it.c}"
        }
    }

    /**
     * Whether [shadow]'s [k], a character the field holds next to the gap [lo]..[hi] on its [side] (-1
     * before it, 1 after), was put in by the keyboard in the action that took away a character in that
     * gap or right beyond [k] (nothing between but characters gone, fresh or put in by that action).
     */
    private fun madeWithTaken(k: Int, lo: Int, hi: Int, side: Int): Boolean {
        val m = shadow[k].madeIn
        if (m == 0L || shadow[k].gone != null) return false
        if ((lo..hi).any { shadow[it].gone != null && shadow[it].takenIn == m }) return true
        var j = k + side
        while (j in shadow.indices) {
            val o = shadow[j]
            if (o.gone != null && o.takenIn == m) return true
            if (o.gone == null && !o.fresh && o.madeIn != m) return false
            j += side
        }
        return false
    }

    private fun restoreEach(done: MutableSet<Occ>): String? {
        while (true) {
            val i = shadow.indexOfFirst { it.gone == null && it.fresh && it !in done }
            if (i < 0) return null
            val put = shadow[i]
            // Its place exactly (#381): between the characters the field held on either side of it, the
            // gap where each one taken away stays, its neighbours when it went kept through every later
            // edit. Nothing beyond a character the field still holds, whatever its letter.
            // A character the keyboard put in is no boundary for those it took away in the same action
            // (a late correction takes the word away and puts its correction in as two edits): an Undo
            // of that action puts them back on its far side as well.
            fun inGap(k: Int) = shadow[k].let { it.gone != null || it.fresh }
            var lo = i
            var hi = i
            while (true) {
                while (lo > 0 && inGap(lo - 1)) lo--
                while (hi < shadow.size - 1 && inGap(hi + 1)) hi++
                when {
                    lo > 0 && madeWithTaken(lo - 1, lo, hi, -1) -> lo--
                    hi < shadow.size - 1 && madeWithTaken(hi + 1, lo, hi, 1) -> hi++
                    else -> break
                }
            }
            val taken = (lo..hi).map { shadow[it] }.filter { it.gone != null && it.c == put.c }.maxByOrNull { it.at }
                ?: return "put in '${put.c}', which was never taken away there ${shadowShown()}"
            if (taken.gone == Gone.FORBIDDEN) return "put back '${put.c}', taken away for good (by the app, or before the app last changed the text) ${shadowShown()}"
            // An emoji's second half comes back with its first: the very one taken with it.
            val putLow = shadow.getOrNull(i + 1)?.takeIf { it.gone == null && it.fresh && it !in done && Character.isLowSurrogate(it.c) }
            val takenLow = shadow.getOrNull(shadow.indexOf(taken) + 1)?.takeIf { it.gone != null && putLow != null && it.c == putLow.c }
            putBack(taken, put)
            done.add(taken)
            if (putLow != null && takenLow != null) {
                if (takenLow.gone == Gone.FORBIDDEN) return "put back '${putLow.c}', taken away for good (by the app, or before the app last changed the text) ${shadowShown()}"
                putBack(takenLow, putLow)
                done.add(takenLow)
            }
        }
    }

    /** An Undo or Redo tap, with the invariants checked around it. */
    private fun checkedTap(run: Run, undo: Boolean) {
        val before = field.text.toString()
        val editable = field.text
        val composingStart = BaseInputConnection.getComposingSpanStart(editable)
        val composingEnd = BaseInputConnection.getComposingSpanEnd(editable)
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
        // What is there now is not this tap's: what it puts in shows as fresh after it.
        for (o in shadow) o.fresh = false
        tapping = true
        try {
            button.performClick()
            idle()
        } finally {
            tapping = false
        }
        val after = field.text.toString()
        run.log.add("  -> \"$after\"")
        val history = field("history") as EditHistory
        val afresh = after != before && !(if (undo) history.canRedo else history.canUndo)
        if (afresh && run.ignoresComposing && landsOnComposing(before, after, composingStart, composingEnd)) {
            // Accepted limit (#381): an editor that says yes to finishComposingText and to
            // setComposingRegion but keeps its composing text has the keyboard's commitText land on that
            // text, exactly there and nowhere else; the read-back sees it and the history starts afresh.
            // What it wrote is new, and nothing taken away before may come back.
            acceptedOverwrites++
            run.log.add("  accepted: the ${if (undo) "undo" else "redo"} landed on the composing text the editor kept, and the history started afresh")
            for (o in shadow) o.fresh = false
            appChanged()
        } else {
            checkRestored()?.let { failWith(run, "(a) the ${if (undo) "undo" else "redo"} $it") }
            if (afresh) failWith(run, "(e) the ${if (undo) "undo" else "redo"} wrote \"$after\", not what the history planned (it started afresh)")
        }
        val now = field.text
        for ((span, at) in app) {
            val start = now.getSpanStart(span)
            val end = now.getSpanEnd(span)
            if (start < 0 || end != start + 1 || now[start] != span.c) failWith(run, "(b) the app's '${span.c}' at $at was taken away or changed")
        }
        val present = history.present
        if (present != null && present.text != after) failWith(run, "(d) the history holds \"${present.text}\", the field \"$after\"")
    }

    /** [after] is [before] with only its composing text, [start] to [end], written over: what a commitText does there. */
    private fun landsOnComposing(before: String, after: String, start: Int, end: Int): Boolean {
        if (start < 0 || end < start) return false
        val head = before.substring(0, start)
        val tail = before.substring(end)
        return after.length >= head.length + tail.length && after.startsWith(head) && after.endsWith(tail)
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
        text.forEachIndexed { i, c -> setSpan(AppChar(c), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    // ------------------------------------------------------------------ the keyboard and the editor

    private fun start(corrects: Boolean) {
        applyScreen(Device.PHONE, Look.LIGHT)
        TypingPrefs(ApplicationProvider.getApplicationContext()).separateRedo = true
        TypingPrefs(ApplicationProvider.getApplicationContext()).micAboveKeys = false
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
        // A new field: the last one's text, taken away, is not the keyboard's to put back.
        shadow.clear()
        text.forEach { shadow.add(Occ(it)) }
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
        const val LOADING_SEQUENCES = 600L
        /** The dictionary arrives within the first this many actions of a sequence that starts with it loading. */
        const val LOADED_BY = 4
        const val ACTIONS = 14
        const val MAX_FAILURES = 8
        const val PAUSE_MS = 400L
        const val SAME = "aш"
        const val MANY = "bcdefghijklmnopqrstuvwxyzбвгджзклмнпрстфхצקרשת"
        const val APP = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val WORDS = listOf("fsr", "teh", "glorp", "snibbet", "a", "thw")
    }
}
