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

        /**
         * The edit that made [to] of [from], as [between] finds it, but placed by the cursor the edit left:
         * text put in or taken out next to the same characters ("a" typed before an "a") could be any of
         * them (#381). Typed text ends at the cursor; deleted text, by Backspace or forward, was right
         * after where the cursor is now. In a field with styled text, Undo then takes back the typed
         * letter, not the styled one next to it. Only right for [to] read right after the edit: the
         * history keeps the change it found then ([EditHistory]), not the cursor of later.
         */
        fun between(from: FieldState, to: FieldState): TextChange {
            val change = between(from.text, to.text)
            val grows = to.text.length - from.text.length
            // A replacement has one place only; so has a text that did not change length.
            if (grows == 0 || (grows > 0) != (change.start == change.end)) return change
            val longer = if (grows > 0) to.text else from.text
            val shorter = if (grows > 0) from.text else to.text
            val n = kotlin.math.abs(grows)
            val at = if (grows > 0) to.selEnd - n else to.selEnd
            if (at == change.start || !fitsAt(longer, shorter, at, n)) return change
            return if (grows > 0) TextChange(at, at, to.text.substring(at, at + n)) else TextChange(at, at + n, "")
        }

        /**
         * Whether one place only makes [to] of [from] by one smallest change (#381): not text put in or
         * taken out next to the same characters ("1" typed by a "1", one "a" of "aa" taken), which any of
         * them could be. [between] puts such a change as far on as it goes; it could go back one when the
         * character before it is the last one it puts in, or takes out. A replacement has one place only.
         */
        fun onePlace(from: String, to: String): Boolean {
            val change = between(from, to)
            if (change.start == 0) return true
            val before = from[change.start - 1]
            return when {
                change.start == change.end && change.text.isNotEmpty() -> before != change.text.last()
                change.text.isEmpty() && change.end > change.start -> before != from[change.end - 1]
                else -> true
            }
        }

        /** [longer] is [shorter] with [n] characters at [at] put in, and they cut no surrogate pair in half. */
        private fun fitsAt(longer: String, shorter: String, at: Int, n: Int): Boolean {
            if (at < 0 || at + n > longer.length) return false
            if (Character.isLowSurrogate(longer[at]) || at + n < longer.length && Character.isLowSurrogate(longer[at + n])) return false
            return longer.regionMatches(0, shorter, 0, at) && longer.regionMatches(at + n, shorter, at, shorter.length - at)
        }
    }

    /**
     * This change made in [old], without the characters at either end that it puts back as they were
     * (a word's composing text replaced by itself and one more letter is told as the letter). Only for
     * a change that covers just the text the keyboard's edits replaced, at one place
     * ([ExpectedField.change] with [ExpectedField.placementSure]): each character trimmed was replaced
     * by the same one, so which one of a run of them is told as kept does not matter (#381). It never
     * cuts an emoji in half.
     */
    fun trimmedIn(old: String): TextChange {
        var s = start
        var e = end
        var t = text
        while (s < e && t.isNotEmpty() && old[s] == t[0] && !Character.isHighSurrogate(old[s])) { s++; t = t.substring(1) }
        while (s < e && t.isNotEmpty() && old[e - 1] == t[t.length - 1] && !Character.isLowSurrogate(old[e - 1])) { e--; t = t.dropLast(1) }
        return TextChange(s, e, t)
    }

    /** What this change makes of [text]; null when it does not fit there. */
    fun appliedTo(text: String): String? =
        if (start < 0 || end < start || end > text.length) null else text.substring(0, start) + this.text + text.substring(end)

    /** The change that takes this one back: [old] is the text it was made in. */
    fun inverse(old: String): TextChange = TextChange(start, start + text.length, old.substring(start, end))

    /** This change, then [next] made in the text it gave, as one change; [result] is the text they give. */
    fun then(next: TextChange, result: String): TextChange {
        val mine = start + text.length
        val from = minOf(start, next.start)
        val to = maxOf(mine, next.end)
        return TextChange(from, to - (text.length - (end - start)), result.substring(from, to + next.text.length - (next.end - next.start)))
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
    /** An undo (or a redo, [undo] false): the [change] that makes [target] of the field's text [from]. */
    class Move(val from: String, val change: TextChange, val target: FieldState, val undo: Boolean)

    /** What the step being made covers in the present text, so the next change can join it. */
    private data class Open(val start: Int, val end: Int, val deleting: Boolean)

    /**
     * A state Undo or Redo goes to, with the change [up] that leads from the state below it to the one
     * above, as it was found when the edit was read (#381): where the cursor is at Undo time does not
     * tell which of the same letters next to each other was typed.
     */
    private class Entry(val state: FieldState, val up: TextChange)

    /** Each with the change from its state up to the next one (the present, for the last). */
    private val past = ArrayDeque<Entry>()
    /** Each with the change from the state below it (the present, for the last) up to its state. */
    private val future = ArrayDeque<Entry>()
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
     * - Text it does not account for was changed by the app itself: the history starts afresh. Text the
     *   app took away (its own Send button cleared the field) never comes back, and text the app wrote
     *   is never taken away (#381), even what it only put in (an emoji from its own picker: it cannot be
     *   told from a draft the app put back in place of a sent message).
     * - With what the keyboard sent not known, changed text cannot be told from the app's: the history
     *   starts afresh. When unsure, Undo loses its steps, never brings back text the app took away.
     * - A selection not where the keyboard's edits left it was moved by the user: the step ends here.
     * [stepEnds]: the step being made ends here in any case (a word or line ended, a selection).
     * [made]: the change the keyboard's edits made, where they made it ([ExpectedField.change]); it
     * tells a letter typed before the same letter from one typed after it (#381). With [placementSure]
     * false (the cursor was moved while those edits were on their way, or they went to two places),
     * neither [made] nor the cursor read places the change. It is kept only when it was one edit
     * ([madeInOne]) that the text has one place for ([TextChange.onePlace]): two edits can give the
     * text of one elsewhere ("2" typed after "x" and "1" typed before "y" in "x111y" give "21" put in
     * after "x"). Otherwise it is not guessed, and the history starts afresh.
     *
     * False when the history started afresh because the field was changed by the app or what the
     * keyboard's edits did is not known (an undo bound to the field as it was, a correction's, is
     * then void too); true when it went on.
     */
    fun observe(
        state: FieldState,
        expected: FieldState? = state,
        stepEnds: Boolean = false,
        made: TextChange? = null,
        placementSure: Boolean = true,
        madeInOne: Boolean = true,
    ): Boolean {
        val now = present
        if (now == null) {
            startFrom(state)
            return true
        }
        if (replaceNext && state.text != now.text) return restarted(state)
        // Text not checked against what the keyboard sent, or not what that left, is not to be undone:
        // the app may have sent the text and put its own in meanwhile (#381).
        if (expected == null && state.text != now.text || expected != null && state.text != expected.text) return restarted(state)
        val ends = stepEnds || expected != null && (state.selStart != expected.selStart || state.selEnd != expected.selEnd)
        if (state.text == now.text) {
            // A split with no change after it (an action that edited nothing) is over: what is read
            // after an edit was sent always shows it. So is a [fieldReplaced] that replaced nothing
            // (a search that keeps its text): the next edit is an ordinary step.
            present = state
            splitNext = false
            replaceNext = false
            if (ends) open = null
            return true
        }
        // Where the keyboard's own edits made it (#381), not where the cursor read puts it: a tap may
        // have moved the cursor since. Without them, placed by the cursor they left, else the one read.
        // With where they went unsure, by the text alone, when one edit made it and that has one place.
        if (!placementSure && !(madeInOne && made?.appliedTo(now.text) == state.text && TextChange.onePlace(now.text, state.text))) {
            return restarted(state)
        }
        val change = when {
            !placementSure -> TextChange.between(now.text, state.text)
            else -> made?.takeIf { it.appliedTo(now.text) == state.text }?.trimmedIn(now.text)
                ?: TextChange.between(now, expected ?: state)
        }
        val step = open
        future.clear()
        val below = past.lastOrNull()
        if (!splitNext && step != null && below != null && continues(step, change, now.text)) {
            present = state
            open = grown(step, change)
            if (below.state.text == state.text) {
                past.removeLast()
                open = null
            } else {
                past[past.lastIndex] = Entry(below.state, below.up.then(change, state.text))
            }
        } else {
            past.addLast(Entry(now, change))
            while (past.size > maxSteps) past.removeFirst()
            present = state
            open = if (splitNext) null else Open(change.start, change.start + change.text.length, deleting = change.text.isEmpty())
        }
        splitNext = false
        if (ends) open = null
        return true
    }

    /** The history starts afresh from [state], which the keyboard's edits do not account for: false, for [observe]. */
    private fun restarted(state: FieldState): Boolean {
        startFrom(state)
        return false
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

    /**
     * Takes back the last step: the change to send and the state it gives; null with nothing to undo, or
     * when the step's change does not make the state below of the present text exactly (the history
     * then starts afresh, and nothing is written).
     */
    fun undo(): Move? {
        val now = present ?: return null
        val below = past.removeLastOrNull() ?: return null
        future.addLast(Entry(now, below.up))
        return moveTo(now, below.state, below.up.inverse(below.state.text), undo = true)
    }

    /** Puts back the step last undone; null with nothing to redo, or as for [undo] when its change does not fit. */
    fun redo(): Move? {
        val now = present ?: return null
        val above = future.removeLastOrNull() ?: return null
        past.addLast(Entry(now, above.up))
        return moveTo(now, above.state, above.up, undo = false)
    }

    /**
     * [move], just given by [undo] or [redo], was not sent: the field is still [was], and the history goes
     * back to where it was before it, so a tap the editor could not be read for costs only that tap (#782).
     * A [was] that is not what the move started from starts the history afresh from it.
     */
    fun notSent(move: Move, was: FieldState) {
        if (was.text != move.from || present != move.target) return startFrom(was)
        val (from, to) = if (move.undo) future to past else past to future
        val entry = from.removeLastOrNull() ?: return startFrom(was)
        to.addLast(Entry(move.target, entry.up))
        present = was
    }

    /**
     * Something else took back the last edit (Undo of an autocorrection, as Delete does) by [change], made
     * in the present text, giving [state]: Redo puts it back. When that gives the text of the step below,
     * that step is taken back with it, so the next Undo goes further back instead of to the same text;
     * else the step below now leads up to [state], [change] with it, so its Undo takes back exactly what
     * it put in (#381). A [change] that does not give [state] starts the history afresh.
     */
    fun undoneOutside(state: FieldState, change: TextChange) {
        val now = present ?: return startFrom(state)
        if (change.appliedTo(now.text) != state.text) return startFrom(state)
        future.clear()
        future.addLast(Entry(now, change.inverse(now.text)))
        val below = past.lastOrNull()
        when {
            below == null -> Unit
            below.state.text == state.text -> past.removeLast()
            else -> past[past.lastIndex] = Entry(below.state, below.up.then(change, state.text))
        }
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

    /**
     * [change] as kept, when it makes [target] of the present text exactly. Else the history no longer
     * matches the field: it starts afresh from it and nothing is moved (null). A change worked out from the
     * two texts instead could take away a copy of the same word next to it (#381).
     */
    private fun moveTo(now: FieldState, target: FieldState, change: TextChange, undo: Boolean): Move? {
        if (change.appliedTo(now.text) != target.text) {
            startFrom(now)
            return null
        }
        present = target
        open = null
        splitNext = false
        return Move(now.text, change, target, undo)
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
