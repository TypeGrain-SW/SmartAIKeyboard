package com.github.dm17ryk.smartaikeyboard.ime

/** A field's whole text and its selection, as read at one moment (#367). */
data class FieldState(val text: String, val selStart: Int, val selEnd: Int)

/** The one edit that turns a text into another: [start] to [end] of the old text become [text]. */
data class TextChange(val start: Int, val end: Int, val text: String) {
    companion object {
        /** The smallest change from [from] to [to]; it never cuts an emoji or other surrogate pair in half. */
        fun between(from: String, to: String): TextChange {
            val shorter = minOf(from.length, to.length)
            var prefix = 0
            while (prefix < shorter && from[prefix] == to[prefix]) prefix++
            if (prefix > 0 && prefix < from.length.coerceAtLeast(to.length) && Character.isHighSurrogate(from[prefix - 1])) prefix--
            var suffix = 0
            while (suffix < from.length - prefix && suffix < to.length - prefix &&
                from[from.length - 1 - suffix] == to[to.length - 1 - suffix]
            ) suffix++
            if (suffix > 0 && Character.isLowSurrogate(from[from.length - suffix])) suffix--
            return TextChange(prefix, from.length - suffix, to.substring(prefix, to.length - suffix))
        }
    }
}

/**
 * The keyboard's own undo history of the field (#367), for the toolbar's Undo and Redo. It holds the
 * field's states as the keyboard read them ([observe]), not key events, so it covers every edit the
 * keyboard makes (typing, Delete, corrections, pastes, emoji, tool answers) and works in fields that
 * ignore Ctrl+Z. Kept in memory only, for one field; never logged. Pure, so it can be tested.
 *
 * Steps: the letters of a word, with the corrections and fixes made inside it, are one step, up to and
 * with the space or line break that ends it; a run of Delete is one step; an edit made after [split]
 * (a paste, an emoji, a tool's answer, a picked suggestion) is a step of its own. A step that ends where
 * it began is dropped. At most [maxSteps] are kept.
 */
class EditHistory(private val maxSteps: Int = MAX_STEPS) {
    /** An undo or redo: the [change] that makes [target] of the field's text [from]. */
    class Move(val from: String, val change: TextChange, val target: FieldState)

    /** What the step being made covers in the present text, so the next change can join it. */
    private data class Open(val start: Int, val end: Int, val deleting: Boolean)

    private val past = ArrayDeque<FieldState>()
    private val future = ArrayDeque<FieldState>()
    private var open: Open? = null
    private var splitNext = false
    private var replaceNext = false

    /** The field as last seen; null before the first read, or when it could not be read whole. */
    var present: FieldState? = null
        private set

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()
    val undoSteps: Int get() = past.size
    val redoSteps: Int get() = future.size

    /** A new field, or one that cannot be read whole: nothing to undo or redo. */
    fun clear() {
        past.clear()
        future.clear()
        present = null
        open = null
        splitNext = false
        replaceNext = false
    }

    /**
     * An edit outside the keys is being sent: the change the next [observe] sees is a step of its own,
     * and nothing typed after it joins it. Call it after reading the field as it was before the edit.
     */
    fun split() {
        splitNext = true
    }

    /**
     * The app may put text of its own in the field: the field restarted, or Enter sent the message. A
     * changed text seen next starts the history afresh, so Undo never brings back a sent message; an
     * unchanged one means nothing was replaced, and the history goes on. Read the field right after.
     */
    fun fieldReplaced() {
        replaceNext = true
    }

    /**
     * The step being made ends here: the next change starts a new one, and what follows it can join
     * that (typing over a selection is a step of its own, not more of the word it cuts into).
     */
    fun endStep() {
        open = null
    }

    /**
     * The field read now: a changed text joins the step being made or starts the next one. [expected]
     * is the field as the keyboard's own edits since the last read leave it ([ExpectedField]), null when
     * that is not known; by default the change is all the keyboard's.
     * - Text it does not account for was changed by the app itself. Text the app took away (its own
     *   Send button cleared the field, it cut the text short) never comes back: the history starts
     *   afresh. Text it only put in (an emoji from its own picker) is a step of its own.
     * - With what the keyboard sent not known, a field with text now empty was emptied by the app.
     * - A selection not where the keyboard's edits left it was moved by the user: the step ends here.
     * [stepEnds]: the step being made ends here in any case (a word or line ended, a selection).
     */
    fun observe(state: FieldState, expected: FieldState? = state, stepEnds: Boolean = false) {
        val now = present
        if (now == null || replaceNext && state.text != now.text) return startFrom(state)
        if (expected == null) {
            if (state.text.isEmpty() && now.text.isNotEmpty()) return startFrom(state)
        } else if (state.text != expected.text) {
            val outside = TextChange.between(expected.text, state.text)
            if (outside.start != outside.end) return startFrom(state)
            splitNext = true
        }
        val ends = stepEnds || expected != null && (state.selStart != expected.selStart || state.selEnd != expected.selEnd)
        if (state.text == now.text) {
            // A split with no change after it (an action that edited nothing) is over: what is read
            // after an edit was sent always shows it. So is a [fieldReplaced] that replaced nothing
            // (a search that keeps its text): the next edit is an ordinary step.
            present = state
            splitNext = false
            replaceNext = false
            if (ends) open = null
            return
        }
        val change = TextChange.between(now.text, state.text)
        val step = open
        future.clear()
        if (!splitNext && step != null && continues(step, change, now.text)) {
            present = state
            open = grown(step, change)
            if (past.lastOrNull()?.text == state.text) {
                past.removeLast()
                open = null
            }
        } else {
            past.addLast(now)
            while (past.size > maxSteps) past.removeFirst()
            present = state
            open = if (splitNext) null else Open(change.start, change.start + change.text.length, deleting = change.text.isEmpty())
        }
        splitNext = false
        if (ends) open = null
    }

    /**
     * The editor reported [start] to [end] selected in the text last read, with no edit since: the
     * selection an undo of the next edit gives back (the text typed over comes back selected).
     */
    fun selectionSeen(start: Int, end: Int) {
        val now = present ?: return
        if (start < 0 || end < start || end > now.text.length) return
        present = now.copy(selStart = start, selEnd = end)
    }

    /** Takes back the last step: the change to send and the state it gives; null with nothing to undo. */
    fun undo(): Move? {
        val now = present ?: return null
        val target = past.removeLastOrNull() ?: return null
        future.addLast(now)
        return moveTo(now, target)
    }

    /** Puts back the step last undone; null with nothing to redo. */
    fun redo(): Move? {
        val now = present ?: return null
        val target = future.removeLastOrNull() ?: return null
        past.addLast(now)
        return moveTo(now, target)
    }

    /**
     * Something else took back the last edit (Undo of an autocorrection, as Delete does): Redo puts it
     * back. When that gives the text of the step below, that step is taken back with it, so the next
     * Undo goes further back instead of to the same text.
     */
    fun undoneOutside(state: FieldState) {
        val now = present ?: return startFrom(state)
        future.clear()
        future.addLast(now)
        if (past.lastOrNull()?.text == state.text) past.removeLast()
        present = state
        open = null
        splitNext = false
    }

    /** The field read right after an undo or redo was sent: when it did not come out as planned, start afresh. */
    fun applied(state: FieldState?) {
        when {
            state == null -> clear()
            state.text == present?.text -> present = state
            else -> startFrom(state)
        }
    }

    private fun moveTo(now: FieldState, target: FieldState): Move {
        present = target
        open = null
        splitNext = false
        return Move(now.text, TextChange.between(now.text, target.text), target)
    }

    private fun startFrom(state: FieldState) {
        clear()
        present = state
    }

    /** [change] (in [text], the present text) goes on with [step]: inside the word being typed, or the next Delete of a run. */
    private fun continues(step: Open, change: TextChange, text: String): Boolean {
        if (step.deleting) return change.text.isEmpty() && (change.end == step.start || change.start == step.start)
        val typed = text.substring(step.start, step.end)
        if (typed.isNotEmpty() && typed.last().isWhitespace()) return false
        return change.start >= step.start && change.end <= step.end
    }

    private fun grown(step: Open, change: TextChange): Open =
        if (step.deleting) Open(change.start, change.start, deleting = true)
        else step.copy(end = step.end + change.text.length - (change.end - change.start))

    companion object {
        /** Steps kept to undo. */
        const val MAX_STEPS = 50
        /** The field is read whole up to this many characters on each side of the cursor; a longer one has no history. */
        const val MAX_CHARS = 10_000
    }
}
