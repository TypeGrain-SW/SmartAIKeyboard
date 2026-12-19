package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.InputConnection
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.CheckRules
import com.github.dm17ryk.smartaikeyboard.engine.RuleKind
import com.github.dm17ryk.smartaikeyboard.engine.RulePack
import com.github.dm17ryk.smartaikeyboard.engine.TextChecker
import com.github.dm17ryk.smartaikeyboard.ui.HoldPopup
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The spelling and punctuation check (#126, phase 1). It never changes the text by itself: after a
 * sentence ends, after a few words, or after a pause in typing, it checks the text before the cursor
 * on its own thread ([TextChecker]), and the bar shows a chip ("2 suggestions") when it found something.
 * A tap on the chip lists each finding, before → after with its reason; a row applies that one, Apply
 * all applies them all as one edit (the toolbar's Undo takes it back, #367), Ignore hides them until
 * their sentence changes. Each key only moves the check later ([keyHandled]): nothing is read or
 * checked on the main thread while typing goes on, and a key typed while it runs ends it.
 */
internal class TextCheckController(
    context: Context,
    private val host: Host,
    /** The rule pack of a language, loaded on the check's thread; [RulePack.EMPTY] when it has none. */
    private val packs: (String) -> RulePack,
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "text-check") },
    private val main: Handler = Handler(Looper.getMainLooper()),
) {

    /** What the check needs from the keyboard service. */
    interface Host {
        val inputConnection: InputConnection?
        /** The selection as the editor last reported it (absolute; -1 when unknown). */
        val selStart: Int
        val selEnd: Int
        /** Whether the check runs in this field now: the setting is on and the field is one corrected as typed. */
        fun checkAllowed(): Boolean
        /** The keyboard's language ("en"). */
        fun language(): String
        /** Whether sentences start with a capital here (the field asks for it and the user has it on). */
        fun capitals(): Boolean
        /** Whether the editor reported composing text that is not the keyboard's: an edit would replace it, not the selection. */
        fun composingNotOurs(): Boolean
        /** Ends the word being typed, so the field holds plain text. */
        fun finishWord()
        /** Shows the chip with [text], read as [description]; null takes it away. */
        fun showChip(text: String?, description: String?)
        /** Opens the list above the chip; false when there is no room for it. */
        fun openList(rows: List<HoldPopup.Row>): Boolean
        fun dismissList()
    }

    /** What a key did, for when the check runs after it. */
    enum class Key {
        /** Typed or deleted text inside a word: the check waits for a pause. */
        TYPED,
        /** Ended a word (Space): after a few of them the check runs soon. */
        WORD_END,
        /** Ended a sentence (. ! ? or Enter): the check runs soon. */
        SENTENCE_END,
    }

    private val context = context.applicationContext
    /** Bumped by every key and change: a check of an older one is dropped, and a running one stops. */
    private val generation = AtomicInteger()
    /** Words ended since the last check. */
    private var words = 0
    /** The findings the chip offers, placed in the field; empty when it is not shown. */
    private var shown: List<TextChecker.Finding> = emptyList()
    /** Keys of the findings Ignore hid ([TextChecker.Finding.key]), the oldest first; kept while the keyboard lives. */
    private val ignored = LinkedHashSet<String>()
    /** Only on [worker]: a checker per language. */
    private val checkers = HashMap<String, TextChecker>()
    private var checking = false

    private val run = Runnable { check() }
    private val showRunning = Runnable { if (checking) host.showChip(text(R.string.text_check_running), text(R.string.text_check_running_desc)) }

    /** A key was handled: the check runs after it, soon or after a pause. Only schedules: no read, no work. */
    fun keyHandled(key: Key) {
        stopRunning()
        main.removeCallbacks(run)
        if (key == Key.WORD_END) words++
        val soon = key == Key.SENTENCE_END || words >= WORDS_SOON
        main.postDelayed(run, if (soon) SOON_MS else PAUSE_MS)
    }

    /** Another field, the field's text replaced, or the setting changed: what was found goes. */
    fun fieldChanged() {
        stopRunning()
        main.removeCallbacks(run)
        words = 0
        clear()
    }

    /**
     * The cursor went to the start of the field (the editor's report): if the field is empty now, the app
     * cleared it (its own Send button) and what was found, or is being checked, was of the text that went.
     * Reads only when something is shown or running.
     */
    fun cursorAtStart() {
        if (shown.isEmpty() && !checking) return
        val ic = host.inputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)
        val after = ic.getTextAfterCursor(1, 0)
        if (before.isNullOrEmpty() && after != null && after.isEmpty()) fieldChanged()
    }

    /** The keyboard hid. */
    fun keyboardHidden() = fieldChanged()

    fun destroy() {
        fieldChanged()
        worker.shutdownNow()
    }

    /** The chip was tapped: the list of what was found opens above it. */
    fun tapChip() {
        val found = shown.takeIf { it.isNotEmpty() } ?: return
        val rows = rows(found)
        val opened = host.openList(rows)
        DebugLog.event("text_check_list", "shown" to minOf(found.size, MAX_ROWS), "found" to found.size, "opened" to opened)
    }

    /** The rows of the list: each finding (up to [MAX_ROWS]), Apply all when there are two or more, and Ignore. */
    internal fun rows(found: List<TextChecker.Finding>): List<HoldPopup.Row> = buildList {
        for (f in found.take(MAX_ROWS)) {
            val view = TextCheckList.shown(f)
            val why = reason(f)
            add(HoldPopup.Row(
                label = "${TextCheckList.arrow(view)} · $why",
                description = context.getString(R.string.text_check_row_desc, view.before, view.after, why),
            ) { apply(listOf(f), f.ruleId) })
        }
        if (found.size > 1) add(HoldPopup.Row(text(R.string.text_check_apply_all), highlighted = true) { apply(found, ALL) })
        add(HoldPopup.Row(text(R.string.text_check_ignore)) { ignore() })
    }

    /** Why [f] is offered, in the user's language. */
    private fun reason(f: TextChecker.Finding): String = when (f.kind) {
        RuleKind.SPACE_BEFORE -> context.getString(R.string.text_check_reason_space_before, f.arg.orEmpty())
        RuleKind.SPACE_AFTER, RuleKind.SPACE_AFTER_CAPITAL -> context.getString(R.string.text_check_reason_space_after, f.arg.orEmpty())
        RuleKind.DOUBLE_SPACE -> text(R.string.text_check_reason_double_space)
        RuleKind.REPEATED_WORD -> text(R.string.text_check_reason_repeated_word)
        RuleKind.SENTENCE_CAPITAL -> text(R.string.text_check_reason_sentence_capital)
        RuleKind.WORD_FORM -> context.getString(R.string.text_check_reason_word_form, f.replacement)
        RuleKind.COMMA_BEFORE -> context.getString(R.string.text_check_reason_comma_before, f.arg.orEmpty())
        RuleKind.DASH_BETWEEN_WORDS -> text(R.string.text_check_reason_dash)
        RuleKind.FINAL_LETTERS -> text(
            if (f.arg == CheckRules.FINAL_INSIDE) R.string.text_check_reason_final_letter_inside else R.string.text_check_reason_final_letter_end,
        )
    }

    /** Shows [found] (placed in the field) as if a check had just found them; for tests and screenshots. */
    internal fun show(found: List<TextChecker.Finding>) {
        shown = found.filter { it.key !in ignored }
        if (shown.isEmpty()) {
            host.showChip(null, null)
        } else {
            host.showChip(
                context.resources.getQuantityString(R.plurals.text_check_found, shown.size, shown.size),
                context.resources.getQuantityString(R.plurals.text_check_found_desc, shown.size, shown.size),
            )
        }
    }

    /** The check runs now: the text before the cursor is read here, and checked on [worker]. */
    private fun check() {
        words = 0
        if (!host.checkAllowed()) {
            clear()
            return
        }
        val field = RewriteEdit.read(host.inputConnection, host.selStart, host.selEnd, WINDOW) ?: return
        // With text selected the user is doing something else.
        if (field.selected.isNotEmpty()) return
        val text = field.before
        val base = field.offset
        // The field's start is where the text read starts at 0, not a short read: an editor may return
        // fewer characters than asked, and a cut inside a word is no sentence start.
        val fieldStart = base == 0
        val lang = host.language()
        val options = CheckRules.Options(capitals = host.capitals())
        val gen = generation.incrementAndGet()
        checking = true
        main.postDelayed(showRunning, RUNNING_SIGN_MS)
        val started = SystemClock.elapsedRealtime()
        try {
            worker.execute {
                val checker = checkers.getOrPut(lang) { TextChecker(loadPack(lang)) }
                val found = checker.check(text, fieldStart, options) { generation.get() != gen }
                    .map { it.copy(start = it.start + base, end = it.end + base, sentenceStart = it.sentenceStart + base) }
                main.post { delivered(gen, found, lang, SystemClock.elapsedRealtime() - started) }
            }
        } catch (e: RejectedExecutionException) {
            checking = false // the keyboard is going away
        }
    }

    private fun loadPack(lang: String): RulePack = try {
        packs(lang)
    } catch (e: Exception) {
        // A broken pack checks nothing; its language and the error's kind go to the log, never text.
        DebugLog.event("text_check_pack", "lang" to lang, "error" to e.javaClass.simpleName)
        RulePack.EMPTY
    }

    private fun delivered(gen: Int, found: List<TextChecker.Finding>, lang: String, ms: Long) {
        if (gen != generation.get()) return
        checking = false
        main.removeCallbacks(showRunning)
        show(found)
        if (found.isNotEmpty()) {
            DebugLog.event("text_check", "found" to shown.size, "rules" to shown.map { it.ruleId }.distinct(), "lang" to lang, "ms" to ms)
        }
    }

    /**
     * Applies [found] as one edit, if the field still holds their sentences where they were; the cursor
     * stays where it was in the text. Then the check runs again on what the field holds now.
     */
    private fun apply(found: List<TextChecker.Finding>, what: String) {
        // An editor that keeps composing text of its own would have commitText replace that, not the
        // selection set here: nothing is written (as the undo's "composing" refusal does).
        if (host.composingNotOurs()) {
            DebugLog.event("text_check_apply", "rule" to what, "count" to found.size, "outcome" to "composing")
            clear()
            return
        }
        val ic = host.inputConnection
        val field = RewriteEdit.read(ic, host.selStart, host.selEnd, RewriteEdit.windowFor(WINDOW))
        val edit = field?.takeIf { TextCheckList.holds(it, found) }?.let { TextCheckList.edit(it, found) }
        if (ic == null || field == null || edit == null) {
            DebugLog.event("text_check_apply", "rule" to what, "count" to found.size, "outcome" to "changed")
        } else {
            host.finishWord()
            val outcome = write(ic, field, edit, found)
            DebugLog.event("text_check_apply", "rule" to what, "count" to found.size, "outcome" to outcome)
        }
        clear()
        main.removeCallbacks(run)
        main.postDelayed(run, SOON_MS)
    }

    /**
     * Writes [edit] over its range and puts the cursor back; "applied", or "refused" when the editor does not
     * show the range selected (it refused setSelection): commitText would then land at the old cursor, so
     * nothing is written (as the undo's stepTo does).
     */
    private fun write(ic: InputConnection, field: RewriteEdit.Field, edit: RewriteEdit.Edit, found: List<TextChecker.Finding>): String {
        ic.beginBatchEdit()
        try {
            ic.setSelection(edit.start, edit.end)
            if (!rangeSelected(ic, field, edit)) {
                ic.setSelection(field.selStart, field.selEnd)
                return "refused"
            }
            ic.commitText(edit.replacement, 1)
            ic.setSelection(TextCheckList.cursorAfter(found, field.selStart), TextCheckList.cursorAfter(found, field.selEnd))
            return "applied"
        } finally {
            ic.endBatchEdit()
        }
    }

    /** Whether the editor now has [edit]'s range selected: its text selected, and the text before it where [field] had it. */
    private fun rangeSelected(ic: InputConnection, field: RewriteEdit.Field, edit: RewriteEdit.Edit): Boolean {
        val text = field.text
        val from = edit.start - field.offset
        val to = edit.end - field.offset
        if (from < 0 || to > text.length) return false
        if (ic.getSelectedText(0)?.toString().orEmpty() != text.substring(from, to)) return false
        val before = ic.getTextBeforeCursor(VERIFY_CHARS, 0)?.toString() ?: return false
        val wanted = text.substring(maxOf(0, from - VERIFY_CHARS), from)
        return if (field.offset == 0 && from < VERIFY_CHARS) before == wanted else before.endsWith(wanted)
    }

    /** Ignore: what is shown is not shown again while its sentence stays as it is. */
    private fun ignore() {
        DebugLog.event("text_check_ignore", "count" to shown.size)
        for (f in shown) {
            ignored.remove(f.key)
            ignored += f.key
        }
        while (ignored.size > MAX_IGNORED) ignored.remove(ignored.first())
        clear()
    }

    private fun stopRunning() {
        generation.incrementAndGet()
        main.removeCallbacks(showRunning)
        if (checking) {
            checking = false
            // The "Checking…" sign goes; what was found before stays offered.
            show(shown)
        }
    }

    private fun clear() {
        host.dismissList()
        if (shown.isEmpty() && !checking) {
            host.showChip(null, null)
            return
        }
        shown = emptyList()
        checking = false
        main.removeCallbacks(showRunning)
        host.showChip(null, null)
    }

    private fun text(id: Int) = context.getString(id)

    companion object {
        /** How much text before the cursor is checked. */
        const val WINDOW = 1000
        /** After a sentence ends, or [WORDS_SOON] words: the check runs once no key comes for this long. */
        const val SOON_MS = 200L
        /** Otherwise it waits for a pause in typing. */
        const val PAUSE_MS = 1000L
        const val WORDS_SOON = 3
        /** "Checking…" shows only when the check takes longer than this. */
        const val RUNNING_SIGN_MS = 150L
        /** The most findings the list shows; Apply all applies them all. */
        const val MAX_ROWS = 5
        const val MAX_IGNORED = 500
        /** How many characters before the range are read back to see the editor selected it. */
        private const val VERIFY_CHARS = 16
        /** The `rule` of the log's apply event for Apply all. */
        private const val ALL = "all"
    }
}
