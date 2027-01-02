package com.github.dm17ryk.smartaikeyboard.ime

/**
 * The field as the keyboard's own edits since it was last read whole leave it (#367): its text, the
 * selection and the composing text, worked out from what the keyboard sent the way the editor does it
 * (BaseInputConnection), not read. Not known ([state] null) after an edit whose result the keyboard
 * cannot tell: a key event the editor handles its own way (Enter, Delete of a character, a cursor key),
 * an editor action, a paste, a refused edit, an insert in place of composing text it lost track of.
 *
 * The history compares each read with it ([EditHistory.observe]): text these edits do not account for
 * was changed by the app, and a field found empty that they did not empty was cleared by the app (its
 * own Send button), so Undo never brings that text back. Each read starts it again. Main thread only.
 *
 * [clock]: milliseconds, for how long a state of the keyboard's edits waits for its report ([OPEN_MS]).
 */
class ExpectedField(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var text: String? = null
    private var selStart = 0
    private var selEnd = 0
    /** The composing text, [composingStart] to [composingEnd]; -1 for none. */
    private var composingStart = -1
    private var composingEnd = -1
    /** False when which text is composing is not known: an insert that replaces it cannot be worked out. */
    private var composingKnown = true
    /**
     * The field as last known, before Delete key events whose result the editor tells ([deleteKey]);
     * null when the text is known, or not known for another reason. [deletedTo]: where in its text the
     * text before the cursor ends now: where it was found right before the last Delete key event
     * ([beforeDelete]), less exactly the one character that Delete took (#381). [deletedLowest]: the
     * cursor the editor last reported in the run; one reported further on ends it ([deleteRunReported]).
     */
    private var deletedFrom: FieldState? = null
    private var deletedTo = 0
    private var deletedLowest = 0

    /**
     * The text before the cursor was just read and found to be what the field as the keyboard knows it
     * holds there ([beforeDelete]): the next Delete key event takes a character the keyboard knows. A
     * Delete key event without it takes one it does not know, which no read is explained by (#381).
     */
    private var deleteChecked = false

    /**
     * The keyboard's edits since the field was last read, as one change of the text read: where they
     * put text in and took it away, as they did it (#381). Typed "a" before an "a" is told from one
     * after it here, which the text alone does not tell. Null with no change, or when not known.
     */
    var change: TextChange? = null
        private set

    /** The keyboard's edits [change] is made of, since the field was last read. */
    private var edits = 0

    /** Whether [change] is one edit of the keyboard's: with where it went unsure, more than one may give the text of one elsewhere. */
    val madeInOne: Boolean get() = edits == 1

    /**
     * One state the keyboard's edits left, as the editor reports it: the selection, and the composing
     * text with it (null for none). Two edits that leave the same selection, one with composing text and
     * one without (a word finished where it was typed), are two states with a report each (#763).
     */
    private data class Sent(val selection: Pair<Int, Int>, val composing: Pair<Int, Int>?) {
        /** When the edit that left it was sent ([clock]); a report is matched without it. */
        var at = 0L

        /**
         * Where it is in the order the keyboard sent its edits ([sendCount]): [sentSelections] and [unreadStates] are kept
         * apart, and the editor reports their states in this order (#858).
         */
        var order = 0L
    }

    /** How many states the keyboard's edits have left so far: the next one's [Sent.order]. */
    private var sendCount = 0L

    /** Batches of the keyboard's edits open ([batchStarted]): the editor reports only the state the outermost one leaves. */
    private var batchDepth = 0

    /** The state the keyboard's edits left when the outermost open batch began; null when the text was not known. */
    private var beforeBatch: Sent? = null

    /** The state the edits of the open batch leave so far, recorded when it ends ([batchEnded]); null for none. */
    private var batchState: Sent? = null

    /**
     * Where the keyboard's edits put the selection, oldest first, for the editor's reports still to
     * come ([selectionReported]): a report of one of them is the keyboard's own; any other selection
     * was moved by the user (a tap, a drag of the handles, a word selected) or the app.
     */
    private val sentSelections = ArrayDeque<Sent>()

    /**
     * Selections of [sentSelections] still to be reported when the field was last read, oldest first.
     * The read told where the selection is since; a late report of one of them cannot be told from a
     * tap there, so it is not taken for the keyboard's own ([selectionReported]).
     */
    private val readPast = ArrayDeque<Sent>()

    /**
     * The states a run of Delete key events left with the text not known ([deleteKey]), oldest first: each
     * Delete's cursor, nothing selected or composing. The next read keeps them in [readPast], with the state
     * it finds after them, so their reports, late, are told as the keyboard's own (#783).
     */
    private val unreadStates = ArrayList<Sent>()

    /**
     * An edit of the keyboard's was sent after the last Delete key event of [unreadStates], its result not
     * known with the text (the word before the cursor picked up and typed on, #858): that Delete's report,
     * when it comes, is not the newest.
     */
    private var sentAfterUnread = false

    /** The selection the editor last reported; null before its first report in the field. */
    private var lastReported: Pair<Int, Int>? = null

    /**
     * A selection the last read found that no report showed yet and no edit of the keyboard's made: the
     * user's (a word selected, the app busy), its report still on its way (#838). The keyboard's edits since
     * went where the read found it, so that report, when it comes after them, is late, never a move: no
     * tap makes the selection the read just found. Null for none, once reported, after a move, or once
     * [OPEN_MS] passed.
     */
    private var foundUnreported: Sent? = null

    /**
     * Where in [states] a report of [selection] with [composing] is: the state it is exactly; else, as a
     * report tells only the selection for sure, the last of the states in a row with that selection
     * (the composing text of one ended where it was). -1 for none.
     */
    private fun indexOfReport(states: ArrayDeque<Sent>, selection: Pair<Int, Int>, composing: Pair<Int, Int>?): Int {
        val exact = states.indexOf(Sent(selection, composing))
        if (exact >= 0) return exact
        var i = states.indexOfFirst { it.selection == selection }
        if (i < 0) return -1
        while (i + 1 < states.size && states[i + 1].selection == selection) i++
        return i
    }

    /**
     * Which state of [readPast] a report of [selection] with [composing] is, in the order the editor
     * reports them (#858): the first state with that selection, its selection alone reported first when it
     * has composing text, which a second call tells ([selectionAlone]); else of the states in a row with it,
     * the one exactly as reported; else, their reports merged away, a later state exactly as reported. -1
     * for none. The Delete or Undo since may have left a state that looks the same: it is reported after.
     */
    private fun indexOfLate(selection: Pair<Int, Int>, composing: Pair<Int, Int>?): Int {
        val first = readPast.indexOfFirst { it.selection == selection }
        if (first < 0) return -1
        if (composing == null && readPast[first].composing != null) return first
        var last = first
        while (last + 1 < readPast.size && readPast[last + 1].selection == selection) last++
        for (k in first..last) if (readPast[k].composing == composing) return k
        return readPast.indexOf(Sent(selection, composing))
    }

    /**
     * False when the selection was moved by the user or the app while edits of the keyboard were on
     * their way to the editor: they may have gone where the cursor went instead of where [change] has
     * them, and the text may not tell (a "1" typed before or after a "1"). False too when the edits
     * went to two places, which one [change] cannot tell. Each read starts it again.
     */
    var placementSure = true
        private set

    /**
     * The editor reported a selection past the end of the text the keyboard's edits leave, not one they
     * made: the text was changed by the app (it wrote text and put the cursor after it), and the read due
     * may not show it, the app having put the same text back since (#381). Each read starts it again.
     */
    var changedElsewhere = false
        private set

    /**
     * The editor holds composing text the keyboard's edits did not leave: the app made its own, or the
     * editor kept the keyboard's after saying yes to finishComposingText. Such an editor may keep it again,
     * so finishComposingText and setComposingRegion are not taken as done, and what an edit does next to
     * it stays unknown ([composingKnown]) until a report shows no composing text (#381).
     */
    private var composingKept = false

    /**
     * With the text not known: the most characters the keyboard's edits since it was last known can have
     * left in it (a cursor key or a delete adds none, an insert its own length); -1 when any number (an
     * editor action, a key the editor may type with, a paste of unknown text). A selection reported past
     * it was put there by the app ([changedElsewhere]), the text not known or not (#381).
     */
    private var lengthLimit = -1

    /**
     * The most characters the field can have held at any moment since it was last read, the keyboard's
     * edits on their way included; -1 when any number. A selection or composing text reported past it,
     * whatever else the report tells, was put there by the app ([changedElsewhere]) (#381).
     */
    private var reach = -1

    /** What the editor's last report was to the keyboard's own edits ([selectionReported], #763). */
    enum class Report {
        /** The selection the keyboard's edits leave now: all of them have arrived (the composing text the report shows may still differ). */
        NEWEST,
        /** One the keyboard's edits left before, with newer ones of theirs still to be reported: the report is late. */
        LATE,
        /** Neither: the user or the app put the selection there, or the field is not known well enough to tell. */
        OTHER,
    }

    /** What the last report was ([selectionReported]). */
    var lastReport = Report.OTHER
        private set

    /**
     * The last report was [Report.LATE] and its composing span is the one the keyboard itself had set in that
     * older state: the field's composing text is still the keyboard's own, only told late (#772). The service
     * must not take such a span for the app's own composing text. Never in an editor seen keeping composing
     * text ([composingKept], #381): the keyboard's edits there leave no state with composing text known.
     */
    var lateComposingOurs = false
        private set

    /** How many selections of the keyboard's edits are still to be reported, from before the last read or since (#763). */
    val openStates: Int get() {
        val now = clock()
        return sentSelections.count { now - it.at <= OPEN_MS } + readPast.count { now - it.at <= OPEN_MS }
    }

    /**
     * Whether the keyboard's last edit took text away, or may have (false: it put text in, or changed none). Told by every edit,
     * the text known or not. A new field keeps it: a read still due may be of the one before.
     */
    private var tookAway = false

    /** How long the composing text is the keyboard last set, the text known or not: a shorter one in its place takes letters away. */
    private var composedLength = 0

    /**
     * A field found empty now may have been emptied by the keyboard itself, not by the app (its Send): the text is what the
     * keyboard's edits left, where that is known; else by the last of them ([tookAway]). For a read, asked before [read] (#1179).
     */
    val mayHaveEmptied: Boolean get() = text?.isBlank() ?: tookAway

    /** The field as the keyboard's edits leave it; null when not known. */
    val state: FieldState? get() = text?.let { FieldState(it, selStart, selEnd) }

    /**
     * Where the keyboard's edits leave the cursor, nothing selected; null when that is not known or text is
     * selected. Also with the text not known, from where it was read since ([cursorRead], #858).
     */
    val cursor: Int? get() = if ((text != null || cursorKnown) && selStart == selEnd) selEnd else null

    /**
     * The composing text as the keyboard's edits leave it, start to end; null for none, or when that is not
     * known ([composingKnownNow]). With the text not known, composing text of the keyboard's is told only to
     * the reports ([cursorKnown]): to the keyboard it is not known, as an edit at a cursor not known leaves it.
     */
    val composing: Pair<Int, Int>? get() = if (composingKnownNow && composingStart >= 0) composingStart to composingEnd else null

    /** Whether [composing] is known. */
    val composingKnownNow: Boolean get() = composingKnown && (text != null || composingStart < 0)

    /**
     * With the text not known ([text] null): the cursor is known all the same, read from the editor
     * ([cursorRead]), and the keyboard's edits since are worked out from it as [selStart], [selEnd] and the
     * composing text, so their reports are told as theirs (#858): the word before the cursor picked up and
     * typed on right after a Delete key event. The text itself stays not known: the undo history learns it
     * from the next read.
     */
    private var cursorKnown = false

    /**
     * The editor said just now where its cursor is, [at], nothing selected ([cursor] read). With the text not
     * known and nothing composing, the keyboard's edits from here on are told by where they put the cursor
     * ([cursorKnown]). Nothing changes with the text known: the keyboard's edits tell the cursor already.
     */
    fun cursorRead(at: Int) {
        if (text != null || at < 0 || !composingKnown || composingStart >= 0 || composingKept) return
        if (lengthLimit >= 0 && at > lengthLimit) return
        selStart = at
        selEnd = at
        cursorKnown = true
    }

    /** A new field: its text not read yet, nothing of it composing (the system finishes that with the old connection). */
    fun fieldStarted() {
        text = null
        deletedFrom = null
        deleteChecked = false
        deleteRunEnded = false
        change = null
        edits = 0
        sentSelections.clear()
        readPast.clear()
        unreadStates.clear()
        sentAfterUnread = false
        cursorKnown = false
        lastReported = null
        foundUnreported = null
        batchDepth = 0
        beforeBatch = null
        batchState = null
        lastReport = Report.OTHER
        placementSure = true
        changedElsewhere = false
        composingKept = false
        lengthLimit = -1
        reach = -1
        noComposing()
        composingKnown = true
    }

    /**
     * The editor reported [start] to [end] selected. Where one of the keyboard's own edits put it, that
     * edit and those before it have arrived. Anywhere else, the user or the app moved it (a tap, the
     * handles, a word selected, the app's own setSelection): the keyboard's next edit goes there, so it
     * is modelled there at once, before the read due (#381). Edits still on their way then may have
     * gone there too ([placementSure]). True when it moved the selection of a known field so: the
     * step being made ends there, and the next key reads the field first.
     *
     * A selection the keyboard's edits made before the field was last read ([readPast]) is not taken
     * for theirs: the read already told where the selection went since, so the report is late or a tap
     * that landed there. Neither can be told, so it is taken as a move, and where edits on their way
     * went is unsure. While newer selections of the keyboard's are still to be reported, though, it may
     * well be late (#763): the selection as the keyboard's edits leave it stays, and so do the newer
     * ones, for their reports still to come; only the history takes it as a move. [lastReport] tells
     * the keyboard which it was. Late only while a word is being typed ([wordOpen]): the word is let
     * pass, and checks the field itself before it types on ([LlmKeyboardService]). With no word, a
     * report is told late only when it shows composing text the keyboard's edits had then and have no
     * more, which no tap makes (the last letter of a word reported after its Space): otherwise there
     * is no word to keep, and the keyboard takes it as a move, as a tap there would be. A selection
     * reported, and every one before it, leaves the lists at once (one whose composing text may come in
     * a second call stays for that call: [selectionAlone]): once the
     * newest one is reported, none can be late any more; one reported as a move ends them all. A state
     * not reported within [OPEN_MS] of its edit will not be any more (the editor reports a change only,
     * and a batch may end where it began), so it is not matched.
     *
     * With no word but an edit of the keyboard's waiting for its report (a correction Backspace may take
     * back, the space after a comma, a word to join), a report of one of the keyboard's older selections
     * is late too when [confirmLate] says so: the keyboard reads where the editor's cursor is now, and
     * finds it where its own edits left it (#772). Asked only for such a report, never otherwise. When
     * the read finds the cursor elsewhere, the report is not late, but a selection of the keyboard's
     * still to be reported is still taken for its own (NEWEST), as before; the keyboard, which knows
     * what it read, takes it for a tap when the cursor was found right there (#791).
     *
     * With a word open and the newest of the keyboard's edits still to be reported, a report none of them explains is
     * late as well when [confirmLate] finds the cursor where they left it (#971): a selection from before the word (the
     * field just started or cleared by the app), told after its first letter. Taken as a move, it would end the word and
     * the wait for every report still to come, so each of those would end the word again.
     *
     * [composingStart] to [composingEnd]: the composing text reported (-1 for none). Reported once all
     * the keyboard's edits arrived (the selection moved or not), composing text where they left none
     * means the editor kept it (one that says yes to finishComposingText and ignores it) or the app made
     * its own: which text is composing is not known any more, and an edit that depends on it is not
     * either; none reported makes it known again.
     *
     * Whatever the report is taken for, what it proves is settled first, the text known or not (#381): a
     * selection or composing text past all the keyboard's edits can have held ([reach]; with the text not
     * known and none of the keyboard's edits on their way, [lengthLimit]) was put there by the app, and so
     * was composing text where they left none ([composingSeen]); both mark [changedElsewhere].
     */
    fun selectionReported(
        start: Int, end: Int, composingStart: Int = -1, composingEnd: Int = -1, wordOpen: Boolean = false,
        confirmLate: () -> Boolean = { false },
    ): Boolean {
        val reported = minOf(start, end) to maxOf(start, end)
        val composingReported = if (composingStart >= 0 && composingEnd >= 0 && composingStart != composingEnd) {
            minOf(composingStart, composingEnd) to maxOf(composingStart, composingEnd)
        } else {
            null
        }
        expire()
        lastReported = reported
        val now = text
        // The selection the keyboard's edits leave, but the composing text of an older state from before
        // the read (a word corrected to one letter less, the space after it making up for it): late (#763).
        val past = readPast.indexOf(Sent(reported, composingReported))
        // A state from before the read, though one since looks the same (a letter typed again where Delete or
        // Undo took one, #858): reports come in order, so it is the older one.
        val inOrder = indexOfLate(reported, composingReported)
        val own = if (inOrder >= 0) -1 else indexOfReport(sentSelections, reported, composingReported)
        // A Delete key event's state exactly as reported, sent before the state of the keyboard's that only its selection
        // matches (the letter typed where the Delete left the cursor, its composing text with it): reports come in order,
        // so it is the Delete's (#877).
        val deleteFirst = own >= 0 && sentSelections[own] != Sent(reported, composingReported) && unreadStates.any {
            it == Sent(reported, composingReported) && it.order < sentSelections[own].order && clock() - it.at <= OPEN_MS
        }
        val i = if (deleteFirst) -1 else own
        // The state the keyboard's edits leave now, but also an older one of theirs from before the read with
        // newer ones after it, all still to be reported (a space typed again after Delete took one, #783):
        // reports come in order, so it is the older one.
        val olderTwin = Sent(reported, composingReported) == currentState() && past >= 0 &&
            (past < readPast.lastIndex || sentSelections.isNotEmpty())
        // In the order of reports, an older state than the field's now: not the last state from before the read with nothing
        // sent since, whose selection reported alone (its composing text in a second call) is the field as it is, neither
        // late nor a move.
        val olderInOrder = inOrder >= 0 && (inOrder < readPast.lastIndex || sentSelections.isNotEmpty())
        // Where the keyboard's edits leave the selection is known: with the text, or read since ([cursorKnown]).
        val placed = now != null || cursorKnown
        val olderState = i < 0 && placed &&
            (Sent(reported, composingReported) != currentState() && (past >= 0 || olderInOrder) || olderTwin)
        val ours = i >= 0 || !deleteFirst && !olderState && placed && reported.first == selStart && reported.second == selEnd
        // The user's selection the last read found before its report, the keyboard's edits since gone there (#838):
        // late, and nothing moves. A report of an older edit of the keyboard's may still come before it.
        val found = foundUnreported
        if (!ours && found != null && found.selection == reported) {
            foundUnreported = null
            lastReport = Report.LATE
            lateComposingOurs = false
            return false
        }
        // A late report of a selection from before the read: what the field held then is not bounded here.
        val late = if (ours) -1 else if (inOrder >= 0) inOrder else indexOfReport(readPast, reported, composingReported)
        // A Delete key event's of a run with the text not known (#783), newer edits of the keyboard's sent after it:
        // its report is one of theirs, late too (#858), as the letters typed right after it on the word picked up.
        val deleteAt = if (ours || late >= 0) -1 else unreadStates.indexOf(Sent(reported, composingReported))
        val unreadLate = deleteAt >= 0 && (deleteAt < unreadStates.lastIndex || sentAfterUnread || deleteFirst) &&
            clock() - unreadStates[deleteAt].at <= OPEN_MS
        // Newer selections of the keyboard's still to be reported: the one from before the read may be late (#763).
        val lateOwn = late >= 0 && (late < readPast.lastIndex || sentSelections.isNotEmpty()) ||
            unreadLate
        val farthest = maxOf(reported.second, composingReported?.second ?: 0)
        // From before the word being typed: the editor is further on, where the keyboard's edits left it (#971).
        if (wordOpen && !ours && late < 0 && deleteAt < 0 && sentSelections.isNotEmpty() && (reach < 0 || farthest <= reach) && confirmLate()) {
            lastReport = Report.LATE
            lateComposingOurs = false
            return false
        }
        // Composing text the keyboard's edits had then and have no more, or a selection past the end of the text
        // they leave now (Undo took a letter, #858): no tap makes it, so the report is late.
        val surelyLate = lateOwn && (
            late >= 0 && composingReported != null && composingReported != currentComposing() && readPast[late] == Sent(reported, composingReported) ||
                now != null && farthest > now.length
            )
        // One of the keyboard's older selections, newer ones of its still to come: late, or a tap that landed there.
        val older = i >= 0 && i < sentSelections.lastIndex || lateOwn
        lastReport = when {
            wordOpen && older || surelyLate || !wordOpen && older && confirmLate() -> Report.LATE
            ours -> Report.NEWEST
            else -> Report.OTHER
        }
        // Only a late report of an older edit of the keyboard's comes before the one the read found.
        if (lastReport != Report.LATE) foundUnreported = null
        val matched = if (i >= 0) sentSelections[i] else readPast.getOrNull(late)
        lateComposingOurs = lastReport == Report.LATE && composingReported != null && matched?.composing == composingReported
        // The keyboard's edits all arrived: the report is of the field as they leave it. Not a late one,
        // whose composing text is of an older edit (#763).
        val allArrived = if (i >= 0) i == sentSelections.lastIndex else ours || !lateOwn && sentSelections.isEmpty()
        if (late < 0 && reach >= 0 && farthest > reach) changedElsewhere = true
        if (late < 0 && !ours && now == null && sentSelections.isEmpty() && lengthLimit >= 0 && farthest > lengthLimit) changedElsewhere = true
        if (allArrived) composingSeen(composingReported)
        if (i >= 0) {
            // Reports come in order: those of selections from before the read will not come any more, nor those of
            // the Delete key events sent before this state (#858).
            readPast.clear()
            val order = sentSelections[i].order
            unreadStates.removeAll { it.order < order }
            repeat(if (selectionAlone(sentSelections[i], composingReported) && i < sentSelections.lastIndex) i else i + 1) {
                sentSelections.removeFirst()
            }
            return false
        }
        if (ours) {
            // Where the keyboard's edits left it (a report of composing text ended, say): all arrived, the Delete key
            // events' before them too (#858).
            sentSelections.clear()
            readPast.clear()
            unreadStates.clear()
            return false
        }
        if (late >= 0) {
            placementSure = false
            repeat(if (selectionAlone(readPast[late], composingReported)) late else late + 1) { readPast.removeFirst() }
        }
        if (unreadLate) {
            // Reports come in order: those of the states sent before it will not come any more, the keyboard's
            // other edits' among them (#858).
            val order = unreadStates[deleteAt].order
            readPast.clear()
            unreadStates.subList(0, deleteAt + 1).clear()
            sentSelections.removeAll { it.order < order }
        }
        if (lateOwn) {
            // Maybe late: the newer selections and the field as the keyboard's edits leave it stay (#763).
            if (now == null) deleteRunReported(reported, composingReported)
            return now != null
        }
        // A move: no state of the keyboard's from before it is to be taken for a late report any more (#763).
        readPast.clear()
        // With the text not known: a report of a Delete of the run settles it and those before it (#783).
        val unread = unreadStates.indexOf(Sent(reported, composingReported))
        if (unread >= 0) unreadStates.subList(0, unread + 1).clear()
        if (sentSelections.isNotEmpty()) {
            placementSure = false
            sentSelections.clear()
        }
        if (now == null) {
            // Moved: where the keyboard's next edit goes is not known (#858).
            cursorKnown = false
            deleteRunReported(reported, composingReported)
            // Neither a late one from before the read nor one the run explains: the run's states are not the
            // keyboard's to match any more.
            if (unread < 0 && late < 0 && deletedFrom == null) unreadStates.clear()
            return false
        }
        if (reported.first < 0 || farthest > now.length) {
            // Past the end of the text, and no late report of the keyboard's: the text is not what it was.
            if (late < 0 && farthest > now.length) changedElsewhere = true
            unknown()
            return true
        }
        selStart = reported.first
        selEnd = reported.second
        return true
    }

    /**
     * A report of [state]'s selection without its composing text: an editor that reports the composing
     * text in a second call reports it next, so [state] stays to be matched by that one and only those
     * before it leave (#763). Not the newest of [sentSelections]: a report of that one settles them all.
     */
    private fun selectionAlone(state: Sent, composingReported: Pair<Int, Int>?) =
        composingReported == null && state.composing != null

    /**
     * A report the keyboard's edits before the Delete key events of a run did not make, with the text not
     * known (#381). The editor reports in order, each Delete's cursor one character back: a report is of
     * one of them only with nothing selected or composing, the cursor no further back than the last can
     * have left it ([deletedTo]) and never past an earlier report of the run ([deletedLowest]). Any other
     * (the cursor grew back: the app put its draft in after its Send) ends the run: no Delete after it
     * is credited, and the read restarts the history at what the app put in.
     */
    private fun deleteRunReported(reported: Pair<Int, Int>, composing: Pair<Int, Int>?) {
        val base = deletedFrom ?: return
        val at = reported.first
        if (composing == null && at == reported.second && at >= deletedTo && at <= deletedLowest && at <= base.selEnd) {
            deletedLowest = at
        } else {
            deletedFrom = null
            deleteChecked = false
            deleteRunEnded = true
        }
    }

    /**
     * A report ended a run of Delete key events ([deleteRunReported]): the next Delete reads the field
     * first ([deleteNeedsCheck]), so what the app put in is known and that Delete is credited against it.
     */
    private var deleteRunEnded = false

    /**
     * Whether [read] is what the Delete key events sent since the field was last known leave (#381):
     * each checked right before it was sent ([beforeDelete]), the text before the cursor found exactly
     * as the ones before it left it, so the last took exactly one character (as the eye sees it: an
     * emoji, a letter with its accent) right before the cursor, and nothing else changed. A field the
     * app changed meanwhile (its Send button cleared it and it put text of its own, a new draft) is not,
     * nor one where a Delete took nothing or more than its character, nor a field found empty: the app's
     * Send may have emptied it as well as the keys.
     */
    fun explains(read: FieldState): Boolean {
        val base = deletedFrom ?: return false
        if (read.text.isEmpty() && base.text.isNotEmpty()) return false
        if (read.selStart != read.selEnd) return false
        val after = base.text.substring(base.selEnd)
        val at = deletedTo
        return read.selStart == at && read.text.length == at + after.length &&
            base.text.regionMatches(0, read.text, 0, at) && read.text.endsWith(after)
    }

    /**
     * Whether a Delete key event sent now could be taken as the keyboard's by a read after it
     * ([explains]): the cursor is known after the start of the text with nothing selected or composing,
     * or Delete key events since the field was last known may still explain the read, or a report just
     * ended their run ([deleteRunEnded]). It is then to be checked right before it is sent
     * ([beforeDelete]), the field read first when that fails; otherwise what it takes is not credited.
     */
    val deleteNeedsCheck: Boolean
        get() = text?.let { selStart == selEnd && selStart > 0 && composingKnown && composingStart < 0 } ?: (deletedFrom != null || deleteRunEnded)

    /**
     * [before], read right before the cursor just now (all the text there when [whole]), right before a
     * Delete key event is sent: whether it is what the field as the keyboard knows it holds there (#381).
     * With the text known, the text before its cursor. After Delete key events not read since, the text
     * before the cursor as the last one leaves it ([deletedTo]): the text found right before it less
     * exactly the one character it took. Never more, never less, never text grown back in (a new draft
     * the app put in after its Send), and never an older state of the run. Then the character that
     * Delete takes is the keyboard's to put back, and the read after it can be explained ([explains]);
     * else it is not, and the read restarts the history when it shows any change. Only the next Delete
     * key event is checked so.
     */
    fun beforeDelete(before: CharSequence, whole: Boolean): Boolean {
        val now = text
        val base = deletedFrom
        deleteChecked = when {
            now != null -> deleteNeedsCheck && endsWith(now, selStart, before, whole)
            base != null -> endsWith(base.text, deletedTo, before, whole)
            else -> false
        }
        return deleteChecked
    }

    /** Whether [s] up to [at] ends with [read] (is it, when [whole]). */
    private fun endsWith(s: String, at: Int, read: CharSequence, whole: Boolean): Boolean =
        (if (whole) at == read.length else at >= read.length) && s.regionMatches(at - read.length, read.toString(), 0, read.length)

    /** Where in [s] the character as the eye sees it right before [at] starts: where a Delete there leaves the cursor; 0 at the start. */
    private fun characterBefore(s: String, at: Int): Int {
        if (at <= 0) return 0
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(s.substring(0, at))
        return it.preceding(at)
    }

    /**
     * The field was read whole as [read]; null when it could not be. Composing text stays known only
     * when the text read is what was expected: the editor did what the keyboard sent (a selection the
     * user moved leaves the composing text where it was). None stays none, as for [unknown]: composing
     * text the app made of its own is not the keyboard's to model, and an edit that went into it shows
     * at the next read, which then restarts the history.
     */
    fun read(read: FieldState?) {
        val expected = state
        if (expected != null && read?.text != expected.text && composingStart >= 0) composingKnown = false
        // A selection no report showed and no edit of the keyboard's made: the user's, its report still to come (#838).
        val selection = read?.let { it.selStart to it.selEnd }
        foundUnreported = selection?.takeIf { s ->
            s.first != s.second && s != lastReported && (sentSelections + unreadStates).none { it.selection == s }
        }?.let { Sent(it, null).also { found -> found.at = clock() } }
        text = read?.text
        cursorKnown = false
        deletedFrom = null
        deleteRunEnded = false
        change = null
        edits = 0
        placementSure = true
        changedElsewhere = false
        lengthLimit = -1
        reach = read?.text?.length ?: -1
        // What the edits before the read left is told by it: a report of their selections, still to come, is no longer theirs.
        // A run of Delete key events, and the edits after it, made the text not known: their states are the keyboard's too,
        // in the order they were sent (#858), the one the read finds last (#783).
        val delete = read != null && unreadStates.isNotEmpty()
        readPast.addAll(if (delete) (sentSelections + unreadStates).sortedBy { it.order } else sentSelections)
        sentSelections.clear()
        if (read != null) {
            selStart = read.selStart
            selEnd = read.selEnd
            if (composingEnd > read.text.length) composingKnown = false
        }
        if (delete) {
            val found = currentState()
            if (readPast.last() != found) readPast.addLast(found.also { it.at = clock(); it.order = ++sendCount })
        }
        unreadStates.clear()
        sentAfterUnread = false
        while (readPast.size > MAX_SENT_SELECTIONS) readPast.removeFirst()
    }

    /** commitText([inserted], [newCursorPosition]): in place of the composing text, or else of the selection. */
    fun committed(inserted: CharSequence?, newCursorPosition: Int) = replace(inserted, newCursorPosition, composing = false)

    /** setComposingText([inserted], [newCursorPosition]): in place of the composing text, or else of the selection, and composing. */
    fun composed(inserted: CharSequence?, newCursorPosition: Int) = replace(inserted, newCursorPosition, composing = true)

    private fun replace(inserted: CharSequence?, newCursorPosition: Int, composing: Boolean) {
        val length = inserted?.length ?: 0
        tookAway = if (composing) length < composedLength else length == 0
        composedLength = if (composing) length else 0
        deletedFrom = null
        deleteChecked = false
        val old = text
        if (old == null && cursorKnown && composingKnown && newCursorPosition == 1) return placedOnly(inserted, composing)
        if (old == null || !composingKnown || newCursorPosition != 1) {
            cursorKnown = false
            // Where it went is not known; any composing text before it is gone, and new composing text is somewhere.
            limitTo(limitAfter(inserted?.length ?: 0))
            text = null
            change = null
            noComposing()
            composingKnown = (!composing || inserted.isNullOrEmpty()) && !composingKept
            sentUnknown()
            return
        }
        val start = if (composingStart >= 0) composingStart else selStart
        val end = if (composingStart >= 0) composingEnd else selEnd
        val new = inserted?.toString().orEmpty()
        edited(old, TextChange(start, end, new))
        selStart = start + new.length
        selEnd = selStart
        if (composing && new.isNotEmpty()) {
            composingStart = start
            composingEnd = start + new.length
        } else {
            noComposing()
        }
        selectionSent()
    }

    /**
     * An insert of [inserted] at the cursor read ([cursorKnown]) with the text not known: in place of the
     * composing text, or else at the cursor; only where it leaves the cursor and the composing text is
     * worked out, for the reports (#858).
     */
    private fun placedOnly(inserted: CharSequence?, composing: Boolean) {
        val new = inserted?.toString().orEmpty()
        limitTo(limitAfter(new.length))
        val start = if (composingStart >= 0) composingStart else selStart
        selStart = start + new.length
        selEnd = selStart
        if (composing && new.isNotEmpty()) {
            composingStart = start
            composingEnd = selStart
        } else {
            noComposing()
        }
        sentUnknown()
        selectionSent()
    }

    /** setComposingRegion([start], [end]): that text, as it is, is composing; clamped to the text as the editor does. */
    fun regionSet(start: Int, end: Int) {
        composedLength = kotlin.math.abs(end - start)
        val now = text
        if (now == null) {
            sentUnknown()
            val a = minOf(start, end)
            val b = maxOf(start, end)
            // Only text before the cursor read is known to be there (#858).
            if (!cursorKnown || composingKept || a < 0 || a == b || b > selStart) {
                cursorKnown = false
                composingKnown = false
                return
            }
            composingStart = a
            composingEnd = b
            composingKnown = true
            selectionSent()
            return
        }
        val a = minOf(start, end).coerceIn(0, now.length)
        val b = maxOf(start, end).coerceIn(0, now.length)
        if (a == b) {
            noComposing()
        } else {
            composingStart = a
            composingEnd = b
        }
        // An editor that kept composing text against the keyboard may ignore this as well.
        composingKnown = !composingKept
        // The editor reports the composing text it marked, and the report is the keyboard's (#763).
        if (composingKnown) selectionSent()
    }

    /** finishComposingText(): the text stays, none of it composing; not taken as done by an editor that kept it before ([composingKept]). */
    fun finishedComposing() {
        composedLength = 0
        val ended = (text != null || cursorKnown) && composingKnown && composingStart >= 0
        noComposing()
        composingKnown = !composingKept
        // Composing text ended where the selection is: the editor reports that too, and the report is the keyboard's (#763).
        if (ended) selectionSent()
        if (text == null) sentUnknown()
    }

    /** deleteSurroundingText([before], [after]): text before and after the selection goes; the composing text stays whole. */
    fun deleted(before: Int, after: Int) {
        tookAway = true
        val old = text ?: return if (cursorKnown && composingKnown && composingStart < 0 && before >= 0 && after >= 0) {
            // At the cursor read (#858): the text before it is that long, so the cursor goes back as much as is taken.
            selStart -= minOf(before, selStart)
            selEnd = selStart
            sentUnknown()
            selectionSent()
        } else {
            lost(0)
        }
        if (before < 0 || after < 0 || !composingKnown) return lost(0)
        val (a, b) = keptRange()
        remove(old, (a - before).coerceAtLeast(0), a, b, (b + after).coerceAtMost(old.length))
    }

    /** deleteSurroundingTextInCodePoints([before], [after]): as [deleted], counted in code points. */
    fun deletedCodePoints(before: Int, after: Int) {
        tookAway = true
        val old = text ?: return lost(0)
        if (before < 0 || after < 0 || !composingKnown) return lost(0)
        val (a, b) = keptRange()
        val from = codePointsBack(old, a, before) ?: return lost(0)
        val to = codePointsOn(old, b, after) ?: return lost(0)
        remove(old, from, a, b, to)
    }

    /** The text a delete around the cursor keeps: the selection with the composing text, as the editor takes it. */
    private fun keptRange(): Pair<Int, Int> =
        if (composingStart < 0) selStart to selEnd else minOf(selStart, composingStart) to maxOf(selEnd, composingEnd)

    /**
     * [from] to [a] and [b] to [to] of [old] go; what is between, the selection and composing text with
     * it, moves back. Each side is told as the text it took (#381): told with the kept text between, a
     * letter taken before a selected same letter ("a" before a selected "a") could be either of them.
     */
    private fun remove(old: String, from: Int, a: Int, b: Int, to: Int) {
        val shift = a - from
        if (to > b) edited(old, TextChange(b, to, ""))
        if (a > from) edited(text ?: old, TextChange(from, a, ""))
        selStart -= shift
        selEnd -= shift
        if (composingStart >= 0) {
            composingStart -= shift
            composingEnd -= shift
        }
        selectionSent()
    }

    /**
     * The editor reported composing text [reported] (null: none) after all the keyboard's edits arrived:
     * see [selectionReported]. Some where they left none the keyboard did not make: the app made its own
     * (it may have put that text in too, with the cursor where it was), or the editor kept the keyboard's.
     * Either way what edits do next to it is not known, and the field is taken as changed by the app.
     */
    private fun composingSeen(reported: Pair<Int, Int>?) {
        val own = if (composingStart >= 0) composingStart to composingEnd else null
        if (reported != null && composingKnown && reported != own) {
            composingKnown = false
            composingKept = true
            changedElsewhere = true
        } else if (reported == null && composingKept) {
            // None in the editor now: the keyboard's edits are known again.
            composingKept = false
            noComposing()
            composingKnown = true
        }
    }

    /**
     * [edit] was made in [old]: the text now, and [change] with it. An edit away from the ones before
     * it, with text neither touched between them, makes one change that covers that text too: where
     * the edits went is then not told by it ([placementSure]).
     */
    private fun edited(old: String, edit: TextChange) {
        val now = old.substring(0, edit.start) + edit.text + old.substring(edit.end)
        text = now
        if (reach >= 0) reach = maxOf(reach, now.length)
        val before = change
        if (before != null && (edit.start > before.start + before.text.length || edit.end < before.start)) placementSure = false
        change = before?.then(edit, now) ?: edit
        edits++
    }

    /** The selection the keyboard's last edit left: the editor's report of it will be the keyboard's own. */
    private fun selectionSent() = sent(selStart to selEnd)

    /** The state the keyboard's edits leave now, as the editor would report it. */
    private fun currentState() = Sent(selStart to selEnd, currentComposing())

    private fun currentComposing() = if (composingKnown && composingStart >= 0) composingStart to composingEnd else null

    /**
     * [selection] is where one of the keyboard's edits puts the selection, the composing text as it is
     * now: see [selectionSent]. In a batch only the state it ends in is reported, so only that one is
     * kept ([batchEnded]): a step of it would wait for a report that never comes (#763).
     */
    private fun sent(selection: Pair<Int, Int>) {
        val state = Sent(selection, currentComposing())
        if (batchDepth > 0) {
            batchState = state
            return
        }
        record(state)
    }

    /**
     * When the last selection of the keyboard's edits was sent ([clock]; the time [Sent.at] takes, no
     * read more), whether reported since or not (#820).
     */
    var lastSentAt = Long.MIN_VALUE / 2
        private set

    private fun record(state: Sent) {
        val last = sentSelections.lastOrNull()
        // The same state again, no Delete key event's between them: one report.
        if (last != null && last == state && unreadStates.none { it.order > last.order }) {
            last.at = clock()
            last.order = ++sendCount
            lastSentAt = last.at
            return
        }
        state.at = clock()
        state.order = ++sendCount
        lastSentAt = state.at
        sentSelections.addLast(state)
        if (sentSelections.size > MAX_SENT_SELECTIONS) sentSelections.removeFirst()
    }

    /** beginBatchEdit(): the editor reports nothing until the outermost batch ends ([batchEnded]). */
    fun batchStarted() {
        if (batchDepth++ > 0) return
        beforeBatch = if (text != null || cursorKnown) currentState() else null
        batchState = null
    }

    /**
     * endBatchEdit(): the editor reports the state the batch leaves, once, unless it is the one the
     * batch began in (a comma that took the place of the space before it): it reports a change only.
     */
    fun batchEnded() {
        if (batchDepth == 0 || --batchDepth > 0) return
        val state = batchState ?: return
        batchState = null
        if (state != beforeBatch) record(state)
    }

    /**
     * States not reported within [OPEN_MS] of their edits will not be (#763): the editor reports a change
     * only. The newest one stays: its report is the keyboard's own whenever it comes.
     */
    private fun expire() {
        val now = clock()
        while (readPast.isNotEmpty() && now - readPast.first().at > OPEN_MS) readPast.removeFirst()
        while (sentSelections.size > 1 && now - sentSelections.first().at > OPEN_MS) sentSelections.removeFirst()
        if (foundUnreported?.let { now - it.at > OPEN_MS } == true) foundUnreported = null
    }

    /**
     * Delete sent as a key event, which the editor handles its own way. Known only for a selection with
     * nothing composing (the selection goes) and for the start of the field with nothing selected
     * (nothing goes): otherwise how much goes (an accent, a letter, an emoji, a whole mention in a chat
     * app) is the editor's to tell. The read after it is checked against the field before ([explains]),
     * only when the text the Delete takes was checked right before it ([beforeDelete]): else that text
     * is not known, and a read that shows any change restarts the history (#381).
     */
    fun deleteKey() {
        tookAway = true
        val checked = deleteChecked
        deleteChecked = false
        cursorKnown = false
        val old = text
        if (!composingKnown || composingStart >= 0) return lost(0)
        if (old == null) {
            // Checked: the text before the cursor was found right before it where the last one left it.
            val base = deletedFrom
            if (base == null || !checked) return lost(0)
            deletedTo = characterBefore(base.text, deletedTo)
            unread(deletedTo)
            return
        }
        when {
            selStart != selEnd -> {
                edited(old, TextChange(selStart, selEnd, ""))
                selEnd = selStart
                selectionSent()
            }
            selStart == 0 -> Unit
            else -> {
                val before = state
                lost(0)
                if (checked && before != null) {
                    deletedFrom = before
                    deletedTo = characterBefore(before.text, before.selEnd)
                    deletedLowest = before.selEnd
                    unread(deletedTo)
                }
            }
        }
    }

    /** A Delete key event of a run left the cursor at [at], nothing selected or composing: see [unreadStates]. */
    private fun unread(at: Int) {
        sentAfterUnread = false
        unreadStates.add(Sent(at to at, null).also { it.at = clock(); it.order = ++sendCount })
        if (unreadStates.size > MAX_SENT_SELECTIONS) unreadStates.removeAt(0)
    }

    /**
     * setSelection([start], [end]); one outside the text the editor ignores. With the text not known, the
     * editor's report of that very selection is still the keyboard's own (#381).
     */
    fun selectionSet(start: Int, end: Int) {
        val now = text ?: run {
            deletedFrom = null
            cursorKnown = false
            sentUnknown()
            if (start >= 0 && end >= 0 && (lengthLimit < 0 || maxOf(start, end) <= lengthLimit)) sent(minOf(start, end) to maxOf(start, end))
            return
        }
        if (start < 0 || end < 0 || start > now.length || end > now.length) return lost(0)
        selStart = minOf(start, end)
        selEnd = maxOf(start, end)
        selectionSent()
    }

    /**
     * performContextMenuAction([id]): Select all, Copy and Cut are known; Paste too when the text on the
     * clipboard is known ([pasted]): it goes in place of the selection, the cursor after it, as the
     * editor pastes it. Anything else is not known. Cut with nothing selected cuts nothing (#381): the
     * editor cuts the empty selection, never the character before it as Delete takes it. Where the
     * selection may have been moved meanwhile ([placementSure]), what it cut is not known.
     */
    fun contextMenuAction(id: Int, pasted: String? = null) {
        if (id == android.R.id.cut) tookAway = true
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) tookAway = pasted?.isEmpty() == true
        val now = text ?: return when (id) {
            android.R.id.copy -> Unit
            android.R.id.selectAll, android.R.id.cut -> lost(0)
            android.R.id.paste, android.R.id.pasteAsPlainText -> lost(pasted?.length)
            else -> unknown()
        }
        when (id) {
            android.R.id.selectAll -> {
                selStart = 0
                selEnd = now.length
                selectionSent()
            }
            android.R.id.copy -> Unit
            android.R.id.cut -> when {
                selStart != selEnd -> deleteKey()
                !placementSure -> lost(0)
                else -> Unit
            }
            android.R.id.paste, android.R.id.pasteAsPlainText -> {
                if (pasted == null || !composingKnown || composingStart >= 0) return lost(pasted?.length)
                edited(now, TextChange(selStart, selEnd, pasted))
                selStart += pasted.length
                selEnd = selStart
                selectionSent()
            }
            else -> unknown()
        }
    }

    /**
     * A key event that moves the cursor or the selection, or takes text away, and never puts any in
     * (an arrow, Home, End, a modifier, Delete): what it did is not known, but the text grew none. [deletes]: it is a Delete.
     */
    fun moveOrDeleteKey(deletes: Boolean) {
        if (deletes) tookAway = true
        lost(0)
    }

    /**
     * Enter or the editor's action (Send): a field empty after it was emptied by the app. Not by Enter over selected text,
     * which goes as by any key.
     */
    fun handedOver() {
        tookAway = selStart != selEnd && text != null
        lost(null)
    }

    /** An edit whose result is not known here, which may have put in any text. Composing text the editor had stays unknown; none stays none. */
    fun unknown() {
        tookAway = true // or not: it cannot be told
        lost(null)
    }

    /**
     * An edit whose result is not known here, which put in at most [grows] characters (null: any number):
     * the text is not known, nor what changed; [lengthLimit] still bounds it.
     */
    private fun lost(grows: Int?) {
        limitTo(limitAfter(grows))
        text = null
        deletedFrom = null
        deleteChecked = false
        deleteRunEnded = false
        change = null
        cursorKnown = false
        if (composingStart >= 0) composingKnown = false
        sentUnknown()
    }

    /** An edit of the keyboard's was sent with the text not known: after the Delete key events of [unreadStates], if any. */
    private fun sentUnknown() {
        if (unreadStates.isNotEmpty()) sentAfterUnread = true
    }

    /** The text not known, at most [limit] characters long (-1: any): [lengthLimit], and [reach] with it. */
    private fun limitTo(limit: Int) {
        lengthLimit = limit
        reach = if (limit < 0 || reach < 0) -1 else maxOf(reach, limit)
    }

    /** [lengthLimit] once an edit that put in at most [grows] characters (null: any number) leaves the text not known. */
    private fun limitAfter(grows: Int?): Int {
        val before = text?.length ?: lengthLimit
        return if (grows == null || before < 0) -1 else before + grows
    }

    private fun noComposing() {
        composingStart = -1
        composingEnd = -1
    }

    private companion object {
        /** The keyboard's selections kept for the editor's reports still to come ([selectionReported]). */
        const val MAX_SENT_SELECTIONS = 16

        /** How long a state of the keyboard's edits waits for its report, in milliseconds (#763). */
        const val OPEN_MS = 2_000L

        /** How many characters as the eye sees them [s] holds (an emoji, a letter with its accent are one each). */
        fun characters(s: String): Int {
            if (s.isEmpty()) return 0
            val it = java.text.BreakIterator.getCharacterInstance()
            it.setText(s)
            var count = 0
            while (it.next() != java.text.BreakIterator.DONE) count++
            return count
        }

        /** Where the [count] code points before [at] start in [s]; null at a lone surrogate, which the editor will not delete. */
        fun codePointsBack(s: String, at: Int, count: Int): Int? {
            var i = at
            repeat(count) {
                if (i == 0) return 0
                i--
                if (Character.isLowSurrogate(s[i])) {
                    if (i == 0 || !Character.isHighSurrogate(s[i - 1])) return null
                    i--
                } else if (Character.isHighSurrogate(s[i])) {
                    return null
                }
            }
            return i
        }

        /** Where the [count] code points after [at] end in [s]; null at a lone surrogate. */
        fun codePointsOn(s: String, at: Int, count: Int): Int? {
            var i = at
            repeat(count) {
                if (i == s.length) return i
                if (Character.isHighSurrogate(s[i])) {
                    if (i + 1 == s.length || !Character.isLowSurrogate(s[i + 1])) return null
                    i += 2
                } else if (Character.isLowSurrogate(s[i])) {
                    return null
                } else {
                    i++
                }
            }
            return i
        }
    }
}
