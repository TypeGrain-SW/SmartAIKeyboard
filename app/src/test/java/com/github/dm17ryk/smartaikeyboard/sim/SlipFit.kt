package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.max
import kotlin.math.min

/**
 * Counts typing slips in Debug-mode logs by comparing what was typed with what was kept:
 * - a run of Delete presses and the letters typed after it (the typist fixed a slip by hand);
 * - `word` and `contraction` events that the keyboard corrected and the typist kept;
 * - `pick` (a suggestion tapped instead of the typed word) and `learn_fix` (typed and final word);
 * - `merge` (a word typed in two parts).
 *
 * A correction, pick or merge is only a claim until its log ends (a file and the files that go on
 * with it after a cut at the size limit, see [TypistFitter.readLogs]): an `undo` or `pick_up` soon
 * after it, a `merge` of its word, or a `learn_revert` at any time takes it back, and a `learn_fix` of
 * its word replaces what it became. Each typed word is counted once, against what it finally became.
 *
 * `learn_fix` and `learn_revert` come from the learner's check of the finished text
 * (FinalEditLearner.finish): one event per word occurrence in its journal, all together, after
 * which the journal is empty. Each such event settles a different claim of that word, never one of
 * a message checked before, nor one the journal no longer has (an undo kept, `learn_undo`; a merge
 * or a re-edit of undone text replaced it). It names the word by its number `n`, the one the
 * word's own event (`word`, `contraction`, `merge`, `pick`) logged, so only a claim of that number
 * is named; logs written before the number came (#336) name it by its words, or its typed length. The learner checks the text right after every `text` event (the field hidden, finished or
 * sent), even when it writes nothing, so a `text` event closes the claims before it to every check
 * but the next one.
 *
 * Of the claims a finished-text event may name, one an undo or pick-up took back comes first: the
 * typist went back to that word, so it is the one put back or edited in the end. That also keeps an
 * undo and a `learn_revert` of the same word from taking back two claims. Among equals, the earliest.
 *
 * Events that move away from the word being typed (another field, a paste, the cursor moved) drop
 * it and its Delete run unjudged. [SlipEvents] says what every event of the app does here.
 *
 * Only counts and times leave this class; the words themselves are compared and dropped.
 *
 * Logs without words ("Anonymous typing stats", #336) carry, instead of the words of a correction,
 * pick, merge or finished-text edit, its `slip` kind and `slipAt` position, worked out on the phone
 * (debug.WordFree), and the typed length `len`. Such a claim is counted by its kind; an `undo` takes
 * back the latest correction, and a `learn_revert` or `learn_fix` names the open claim of its number,
 * with words or not, or in an older log the earliest open claim of the same typed length. What such a log cannot give: slips fixed by hand with Delete (the letters
 * are needed to compare), the direction of a substitution, a merge taking back the corrections of
 * its first part, and a pick-up taking a correction back.
 */
internal class SlipFit(private val layouts: Map<String, SimKeyboard>) {

    private val layoutOf: Map<Char, String> = layouts.flatMap { (id, kb) -> kb.letters.map { it to id } }.toMap()

    /** A slip: its kind, where in the typed word, and the letters typed and meant there. */
    data class Edit(val kind: SlipKind, val pos: Int, val typed: Char? = null, val intended: Char? = null)

    class Result(
        val letters: Int,
        val spaces: Int,
        val words: Int,
        val slips: Map<SlipKind, Int>,
        /** Slips that were not one simple edit (two or more changes). */
        val otherChanges: Int,
        val directions: Map<String, Int>,
        /** Times between registered letter presses within words (ms). */
        val intervals: List<Long>,
        /** For each lost press with known times: half the time between the presses around it (ms). */
        val lostAt: List<Long>,
        val gapRatios: List<Double>,
        val letterForSpace: Int,
        val spaceForLetter: Int,
        val missedSpace: Int,
        val places: Places,
        val wrongKeys: WrongKeys,
    )

    /**
     * Where the space slips happened, by the row of a key ([TypistModel.rowName]) or its place
     * ([SpacePlaces.placeName]); only slips whose letters the log has. [letters] and [spaces]: the presses
     * of letters in a row, and the spaces right after one.
     */
    class Places {
        val letters = HashMap<String, Int>()
        val spaces = HashMap<String, Int>()
        val letterForSpace = HashMap<String, Int>()
        val spaceForLetter = HashMap<String, Int>()
        val missedAfter = HashMap<String, Int>()
        val extraAfter = HashMap<String, Int>()
        /** The space bar hit for a letter of the lowest row inside a word, also when the word has other slips. */
        var barForLowest = 0
    }

    private class Key(val ch: Char, val t: Long, val dx: Double? = null, val dy: Double? = null)

    /**
     * A typed word and what it became ([kept]), at event [at]. [byKeyboard]: an autocorrection, which
     * an undo or pick-up of the text it [shown] can take back. [gone]: taken back, not a slip.
     */
    private class Claim(
        val typed: String, var kept: String, val keys: List<Key>?, val at: Int, val byKeyboard: Boolean,
        val shown: String = kept,
        /** In a log without words: the slip the phone worked out, and the typed length. */
        var slip: Edit? = null,
        var space: String? = null,
        val len: Int? = null,
        /** The word's number (`n`) in its event; null in a log written before it came. */
        val n: Int? = null,
    ) {
        val wordFree: Boolean get() = slip != null || space != null || (typed.isEmpty() && len != null)
        /** What the word became when it was claimed: the finished-text events name it so. */
        val committed = kept
        var gone = false
        /** Named by a finished-text event already: the next one of the same word names another claim. */
        var settled = false
        /** No longer in the learner's journal: no finished-text event names it. */
        var dropped = false
    }

    private val slips = HashMap<SlipKind, Int>()
    private val directions = HashMap<String, Int>()
    private val intervals = ArrayList<Long>()
    private val lostAt = ArrayList<Long>()
    private val gapRatios = ArrayList<Double>()
    private var letters = 0; private var spaces = 0; private var words = 0; private var otherChanges = 0
    private var letterForSpace = 0; private var spaceForLetter = 0; private var missedSpace = 0
    private val places = Places()
    private val wrongSingle = ArrayList<WrongKey>()
    private val wrongSeveral = ArrayList<WrongKey>()
    private var severalRead = 0; private var severalNotRead = 0; private var wrongUnknown = 0

    /** Counts the slips in [logs] ([TypistFitter.readLogs]): one walk per log. */
    fun fit(logs: List<List<Map<String, Any?>>>): Result {
        logs.forEach(::walk)
        return Result(
            letters, spaces, words, slips.toMap(), otherChanges, directions.toMap(), intervals.toList(), lostAt.toList(),
            gapRatios.toList(), letterForSpace, spaceForLetter, missedSpace, places,
            WrongKeys(wrongSingle.toList(), wrongSeveral.toList(), severalRead, severalNotRead, wrongUnknown),
        )
    }

    /** The state of one log's walk: the word being typed, a Delete run being watched, the claims. */
    private inner class Walk {
        val word = ArrayList<Key>()
        var lastWord: List<Key>? = null
        var beforeDelete: List<Key>? = null
        var shortest = 0
        var deleting = false
        val claims = ArrayList<Claim>()
        /** The claim the last `undo` took back: a `learn_undo` or a pick-up of its text drops it from the journal. */
        var undone: Claim? = null
        /** Claims before this event were in a journal the learner has checked and emptied. */
        var checkedBefore = 0
        /** The last finished-text event, and whether the events since it belong to the same check. */
        var lastChecked = -1
        var checking = false

        /** The last `text` event: the learner checks the journal right after it. */
        var lastText = 0

        /**
         * A finished-text event (`learn_fix`, `learn_revert`, `learn_word`) at [at]. The first of a check
         * closes the journal of the check before it: claims up to that check's last event.
         */
        fun checked(at: Int) {
            if (!checking) checkedBefore = max(checkedBefore, lastChecked + 1)
            checking = true
            lastChecked = at
        }

        /**
         * A `text` event at [at]: the learner checks and empties its journal right after it, written or
         * silent. Claims before the `text` event before it were checked then.
         */
        fun textRead(at: Int) {
            checkedBefore = max(checkedBefore, lastText)
            lastText = at
        }

        fun key(k: String, mode: String?, t: Long, dx: Double?, dy: Double?) {
            when (SlipEvents.keyUse(k, mode)) {
                // A key logged as its class only (#336) is a letter no one knows.
                SlipEvents.KeyUse.LETTER -> letter(k.singleOrNull()?.lowercaseChar() ?: UNKNOWN, t, dx, dy)
                SlipEvents.KeyUse.DELETE -> delete()
                // "space" is the class a log below Debug mode writes for it (#336).
                SlipEvents.KeyUse.END -> { if (k == "SPACE" || k == "space") { spaces++; places.spaces.add(rowOf(word.lastOrNull()?.ch)) }; boundary() }
                SlipEvents.KeyUse.RESET -> reset()
                SlipEvents.KeyUse.NONE -> Unit
            }
        }

        /** The text moved away from the word being typed: it and its Delete run are dropped unjudged. */
        fun reset() {
            beforeDelete = null
            deleting = false
            word.clear()
            lastWord = null
        }

        private fun letter(c: Char, t: Long, dx: Double?, dy: Double?) {
            letters++
            places.letters.add(rowOf(c))
            val prev = word.lastOrNull()
            if (prev != null && !deleting && t - prev.t in 1..MAX_INTERVAL_MS) intervals += t - prev.t
            deleting = false
            word += Key(c, t, dx, dy)
        }

        private fun delete() {
            if (!deleting) { closeDeletion(wordDone = false); beforeDelete = word.toList(); shortest = word.size; deleting = true }
            if (word.isEmpty()) beforeDelete = null // deleting text typed earlier: no longer followed
            else { word.removeAt(word.lastIndex); shortest = min(shortest, word.size) }
        }

        fun boundary() {
            closeDeletion(wordDone = true)
            lastWord = word.toList()
            word.clear()
            deleting = false
        }

        /**
         * A Delete run and what was typed after it, against the letters before it ([beforeDelete]):
         * - the word goes on with the letters deleted typed again ("ca", Delete, "at"): nothing changed;
         * - when [wordDone], the whole repaired word, if it is one edit away: "ct", Delete, "at" is a
         *   lost "a"; "catt", Delete is a doubled "t", with no letters typed again;
         * - otherwise the repaired word as far as it was typed, the deleted length, one more or one
         *   fewer: the first that is one edit away (the word may go on after the repair).
         */
        fun closeDeletion(wordDone: Boolean) {
            val before = beforeDelete ?: return
            beforeDelete = null
            val deleted = before.size - shortest
            if (deleted !in 1..MAX_DELETED || word.isEmpty()) return
            // Keys logged without their letters (#336): what was fixed cannot be told.
            if (before.any { it.ch == UNKNOWN } || word.any { it.ch == UNKNOWN }) return
            val typed = before.text()
            val now = word.text()
            if (now.startsWith(typed)) return
            if (wordDone) classify(typed, now)?.let { record(it, before); return }
            if (word.size <= shortest) return
            for (m in listOf(before.size, before.size + 1, before.size - 1)) {
                if (m <= shortest || m > word.size) continue
                val edit = classify(typed, now.substring(0, m)) ?: continue
                record(edit, before)
                return
            }
            // The word may go on after the repair: only as much of it as was typed before says what the slips were.
            if (wordDone) several(typed, listOf(before.size, before.size + 1, before.size - 1, now.length).filter { it in shortest + 1..now.length }.distinct().map { now.substring(0, it) }, before)
        }

        /**
         * A claim of a log without words (#336) from [ev]'s `slip`, `slipAt` and `len`; the keys of the
         * word are those of [keys] when there are as many as its length.
         */
        fun wordFreeClaim(ev: Map<String, Any?>, keys: List<Key>?, at: Int, byKeyboard: Boolean): Claim? {
            val kind = ev.str("slip") ?: return null
            val len = ev.num("len")?.toInt()
            val claim = Claim("", "", keys?.takeIf { len != null && it.size == len }, at, byKeyboard, len = len, n = ev.wordId())
            applySlip(claim, kind, ev.num("slipAt")?.toInt())
            return claim
        }

        fun wordEvent(ev: Map<String, Any?>, at: Int) {
            if (ev.containsKey("late")) return lateWord(ev, at)
            // Both words or the word-free way: one of them may be sent as its length (#336).
            val typed = ev.str("typed")?.takeIf { ev["committed"] is String } ?: run {
                if (!ev.containsKey("slip") && !ev.containsKey("len") && !ev.containsKey("corrected")) return
                words++
                val keys = lastWord
                lastWord = null
                if (ev["corrected"] == true) wordFreeClaim(ev, keys, at, byKeyboard = true)?.let { claims += it }
                return
            }
            val committed = ev.str("committed") ?: return
            words++
            val keys = lastWord?.takeIf { typedOn(it, typed) }
            lastWord = null
            if (ev["corrected"] == true && committed.lowercase() != typed.lowercase()) {
                claims += Claim(typed, committed, keys, at, byKeyboard = true, n = ev.wordId())
            }
        }

        /**
         * A word finished while the corrector loaded, checked once it came (#285): its first `word`
         * event counted it, as typed, so only a correction made now is claimed, like a contraction's.
         * Its keys are no longer the last ones typed.
         */
        private fun lateWord(ev: Map<String, Any?>, at: Int) {
            if (ev["corrected"] != true) return
            val typed = ev.str("typed")
            val committed = ev.str("committed")
            val claim = if (typed != null && committed != null) {
                Claim(typed, committed, null, at, byKeyboard = true, n = ev.wordId()).takeIf { typed.lowercase() != committed.lowercase() }
            } else {
                wordFreeClaim(ev, null, at, byKeyboard = true)
            } ?: return
            claims.add(lateIndex(claim.n), claim)
        }

        /**
         * Where the late claim of word [n] goes: before the claims of the words after it. A late check
         * can be logged after the next word's own correction, and an undo without words takes back the
         * last claim, which must stay the last word's: Backspace undoes that word, not the earlier one.
         */
        private fun lateIndex(n: Int?): Int {
            var i = claims.size
            if (n == null) return i
            while (i > 0) {
                val later = claims[i - 1].n ?: break
                if (later <= n) break
                i--
            }
            return i
        }

        /**
         * The keyboard corrected the word before an apostrophe once the ending after it came ("o'm" to
         * "i'm"): the `word` event of that word logged it as typed, so the correction is claimed here.
         * The claim is the word before the apostrophe ("o" to "i"), as the finished-text events name
         * it; an undo names the whole text shown.
         */
        fun contraction(typed: String?, committed: String?, at: Int, n: Int?) {
            if (typed == null || committed == null || typed.lowercase() == committed.lowercase()) return
            // The apostrophe and what follows it, the same in what was typed and what was committed.
            val ending = typed.indexOfFirst { !it.isLetter() }.takeIf { it > 0 }?.let(typed::substring)?.takeIf { committed.endsWith(it) }
            claims += if (ending == null) {
                Claim(typed, committed, null, at, byKeyboard = true, n = n)
            } else {
                Claim(typed.dropLast(ending.length), committed.dropLast(ending.length), null, at, byKeyboard = true, shown = committed, n = n)
            }
        }

        /** A suggestion picked for the word being typed. */
        fun pick(typed: String?, picked: String?, at: Int, n: Int?) {
            if (typed == null || picked == null) return
            claims += Claim(typed, picked, keysOf(typed), at, byKeyboard = false, n = n)
        }

        /**
         * The typist edited [committed] (what [typed] was committed as) into [final] in the finished
         * text: a correction or pick of that word becomes [final]; otherwise [typed] became [final].
         */
        fun learnFix(typed: String?, committed: String?, final: String?, len: Int?, n: Int?, at: Int) {
            if (typed == null || final == null) return
            // A word replaced (corrected or picked) may have a word-free claim: of its typed length then.
            val replaced = committed != null && committed.lowercase() != typed.lowercase()
            val claim = named(n, typed, committed, len = if (replaced) len ?: typed.length else null)
            claim?.settled = true
            if (claim != null && !claim.gone && !claim.wordFree) {
                claim.kept = final
            } else {
                // A word kept as typed, or a correction taken back and then edited: what was typed became
                // final. A word-free claim of the word gives way to this one, which has its words.
                val wordFree = claim?.takeIf { it.wordFree }?.also { it.gone = true }
                claims += Claim(typed, final, wordFree?.keys ?: keysOf(typed), at, byKeyboard = false).also { it.settled = true }
            }
        }

        /**
         * The typist put the typed word back in place of the keyboard's correction, at any time later.
         * When that correction was already taken back (an undo the journal kept), nothing more is.
         */
        fun learnRevert(typed: String?, corrected: String?, len: Int?, n: Int?) {
            if (typed == null || corrected == null) return
            named(n, typed, corrected, len ?: typed.length)?.let { it.settled = true; it.gone = true }
        }

        /**
         * An undo or pick-up soon after the keyboard's correction takes it back. An undo logs the
         * committed text with what followed it ("car ", "car, "), so only its word part is matched;
         * only the latest such correction is taken back.
         */
        fun takeBack(committed: String?, now: Int): Claim? {
            val word = committed?.let(::wordPart) ?: return null
            if (word.isEmpty()) return null
            return claims.lastOrNull { it.byKeyboard && !it.gone && now - it.at <= SETTLE_EVENTS && wordPart(it.shown) == word }
                ?.also { it.gone = true }
        }

        /**
         * An `undo`: [takeBack], remembering the claim for the `learn_undo` that may follow. Without its
         * words (#336), the latest correction soon before it: an undo only ever takes back the last one.
         */
        fun undo(committed: String?, now: Int) {
            undone = if (committed != null) {
                // Its word kept but the correction's claim word-free (its typed word was not common):
                // the latest word-free correction soon before it, as without words.
                takeBack(committed, now)
                    ?: claims.lastOrNull { it.byKeyboard && it.wordFree && !it.gone && now - it.at <= SETTLE_EVENTS }?.also { it.gone = true }
            } else {
                claims.lastOrNull { it.byKeyboard && !it.gone && now - it.at <= SETTLE_EVENTS }?.also { it.gone = true }
            }
        }

        /**
         * An `address_dropped` (#774): the keyboard's correction of number [n], which an `address_kept` took
         * back, is in the text again, so its claim counts again.
         */
        fun claimBack(n: Int?) {
            val claim = claims.lastOrNull { n != null && it.n == n && it.byKeyboard && it.gone } ?: return
            claim.gone = false
            claim.settled = false
        }

        /** A `learn_revert` without its words (#336): the open claim of its number, or of the same typed length. */
        fun learnRevertWordFree(len: Int?, n: Int?) {
            val claim = named(n, null, null, len) ?: return
            claim.settled = true
            claim.gone = true
        }

        /**
         * A `learn_fix` without all its words (#336): the claim it names ([named]: its typed and committed
         * words when they are still there, the final one not common) now shows the slip from the typed
         * word to the final one; with none, a new claim. The final word is not known, so a claim of
         * words found so counts by the slip only.
         */
        fun learnFixWordFree(ev: Map<String, Any?>, at: Int) {
            val words = ev.allText("typed", "committed")
            val claim = named(ev.wordId(), ev.str("typed")?.takeIf { words }, ev.str("committed")?.takeIf { words }, ev.num("len")?.toInt())
            if (claim != null) {
                val textual = !claim.wordFree
                claim.settled = true
                claim.gone = false
                claim.slip = null
                claim.space = null
                // Edited back to the typed word when no slip comes: nothing changed.
                if (textual) claim.kept = claim.typed
                ev.str("slip")?.let { applySlip(claim, it, ev.num("slipAt")?.toInt()) }
            } else {
                wordFreeClaim(ev, null, at, byKeyboard = false)?.let { it.settled = true; claims += it }
            }
        }

        /**
         * The claim a finished-text event names, of those no such event named yet, still in the
         * learner's journal and not checked before; the one lookup of every such event, so a claim's
         * kind (with words or word-free) never hides it from an event of the other kind (#336):
         * - with a word number [n], the claim of that number, whatever its kind: the number is the word;
         * - without one, or when no claim has it, a claim that [names] the same word, by [typed] and
         *   [committed] or by [len], and has no other number ([numbered]).
         * Of those, one taken back first, then the earliest (see [SlipFit]).
         */
        private fun named(n: Int?, typed: String?, committed: String?, len: Int?): Claim? {
            val open = claims.filter { !it.settled && !it.dropped && it.at >= checkedBefore }
            fun first(of: List<Claim>) = of.firstOrNull { it.gone } ?: of.firstOrNull()
            if (n != null) first(open.filter { it.n == n })?.let { return it }
            return first(open.filter { numbered(it, n) && names(it, typed, committed, len) })
        }

        /**
         * Whether an event of [typed] committed as [committed] (when it has them), or of the typed
         * length [len], names [claim]: a claim with words by its words when the event has them (their
         * length would match other words too), otherwise by the typed length; a word-free claim by length.
         */
        private fun names(claim: Claim, typed: String?, committed: String?, len: Int?): Boolean = when {
            !claim.wordFree && typed != null ->
                claim.typed.lowercase() == typed.lowercase() && claim.committed.lowercase() == committed?.lowercase()
            else -> len != null && len == (if (claim.wordFree) claim.len else claim.typed.length)
        }

        /**
         * [claim] may be the word a finished-text event of word number [n] names: the same number, or
         * either one has none (a log written before the numbers came, #336).
         */
        private fun numbered(claim: Claim, n: Int?) = n == null || claim.n == null || claim.n == n

        /** The learner dropped the word the last undo took back (`learn_undo`, or undone text picked up and retyped). */
        fun dropUndone() {
            undone?.dropped = true
            undone = null
        }

        /**
         * Words typed in parts and merged into one: a claim of the parts, joined by their spaces,
         * becoming the merged word (an undo takes it back, as any correction). The keyboard's
         * corrections of the earlier parts ("пр" to "по" before "ивет") are taken back.
         */
        fun merged(ev: Map<String, Any?>, now: Int) {
            val items = ev.list("parts")
            // The merged word replaces the parts in the learner's journal too, with or without their
            // words: without any (level 1), by the parts' lengths.
            (items ?: ev.list("lens"))?.dropLast(1)?.forEach { takeBackPart(it, now) }
            val parts = items?.filterIsInstance<String>()?.takeIf { it.size == items.size }
            val merged = ev.str("merged")
            if (parts == null || merged == null) {
                wordFreeClaim(ev, null, now, byKeyboard = true)?.let { claims += it }
                return
            }
            claims += Claim(parts.joinToString(" "), merged, null, now, byKeyboard = true, n = ev.wordId())
        }

        /**
         * Takes back the latest correction of an earlier part of a merged word: the claim of its word, or
         * a claim of its length when the part or its claim came without words (#336), as [names] says.
         */
        private fun takeBackPart(part: Any?, now: Int) {
            val recent = claims.filter { it.byKeyboard && !it.gone && now - it.at <= SETTLE_EVENTS }
            val claim = when (part) {
                // A part has no committed word of its own: its typed word only.
                is String -> recent.lastOrNull { !it.wordFree && it.typed.lowercase() == part.lowercase() }
                    ?: recent.lastOrNull { it.wordFree && it.len == part.length }
                is Number -> recent.lastOrNull { names(it, null, null, part.toInt()) }
                else -> null
            }
            claim?.let { it.gone = true; it.dropped = true }
        }

        /** Counts what every claim not taken back finally became. */
        fun finish() {
            boundary()
            claims.filter { !it.gone }.forEach { if (it.wordFree) countWordFree(it) else compare(it.typed, it.kept, it.keys) }
            claims.clear()
        }

        /** The keys of [typed], copied: the word being typed is cleared when it ends. */
        private fun keysOf(typed: String) = (word.takeIf { it.isNotEmpty() } ?: lastWord)?.takeIf { typedOn(it, typed) }?.toList()

        /** Whether [keys] typed [typed]: its letters, or as many keys whose letters were not logged (#336). */
        private fun typedOn(keys: List<Key>, typed: String) =
            keys.text() == typed.lowercase() || (keys.size == typed.length && keys.all { it.ch == UNKNOWN })
    }

    /** Sets [claim]'s slip from the phone's [kind] (debug.WordFree) at [pos]. */
    private fun applySlip(claim: Claim, kind: String, pos: Int?) {
        val letterKind = SlipKind.entries.firstOrNull { it.name == kind }
        if (letterKind != null && pos != null) claim.slip = Edit(letterKind, pos) else claim.space = kind
    }

    /** A word-free claim, counted by the kind the phone gave it. */
    private fun countWordFree(claim: Claim) {
        claim.slip?.let { record(it, claim.keys); return }
        when (claim.space) {
            null -> Unit // edited back to what was typed
            "SPACE_FOR_LETTER" -> spaceForLetter++
            "LETTER_FOR_SPACE" -> letterForSpace++
            "MISSED_SPACE" -> missedSpace++
            else -> otherChanges++
        }
    }

    /** Walks one log's events as [SlipEvents] says. */
    private fun walk(events: List<Map<String, Any?>>) {
        val w = Walk()
        events.forEachIndexed { i, ev ->
            val name = ev.str("e") ?: return@forEachIndexed
            // A finished-text check writes its events together; app-health events from other threads may come between.
            if (name in CHECK_EVENTS) w.checked(i) else if (SlipEvents.use(name) != SlipEvents.Use.IGNORED) w.checking = false
            when (name) {
                "key" -> w.key(ev.str("k") ?: "", ev.str("mode"), ev.num("t")?.toLong() ?: 0L, ev.num("dx"), ev.num("dy"))
                "word" -> w.wordEvent(ev, i)
                // The words' way only when every word it needs is there as a word: "Also send corrected
                // words" sends an uncommon one as its length (#336), so the event then goes the word-free way.
                "contraction" -> if (ev.allText("typed", "committed")) w.contraction(ev.str("typed"), ev.str("committed"), i, ev.wordId())
                    else w.wordFreeClaim(ev, null, i, byKeyboard = true)?.let { w.claims += it }
                // A picked suggestion is committed with its own space: no Space key closes the word.
                "pick" -> {
                    if (ev.allText("typed", "picked")) w.pick(ev.str("typed"), ev.str("picked"), i, ev.wordId())
                    else w.wordFreeClaim(ev, w.word.toList(), i, byKeyboard = false)?.let { w.claims += it }
                    w.boundary()
                }
                "learn_fix" -> if (ev.allText("typed", "final") && (ev["committed"] == null || ev["committed"] is String)) {
                    w.learnFix(ev.str("typed"), ev.str("committed"), ev.str("final"), ev.num("len")?.toInt(), ev.wordId(), i)
                } else {
                    w.learnFixWordFree(ev, i)
                }
                "learn_revert" -> if (ev.allText("typed", "corrected")) {
                    w.learnRevert(ev.str("typed"), ev.str("corrected"), ev.num("len")?.toInt(), ev.wordId())
                } else {
                    w.learnRevertWordFree(ev.num("len")?.toInt(), ev.wordId())
                }
                "undo" -> w.undo(ev.str("committed"), i)
                // Undone text picked up: the word committed next replaces the undone one in the journal.
                "pick_up" -> { w.takeBack(ev.str("word"), i); if (ev["undone"] == true) w.dropUndone(); w.reset() }
                "learn_undo" -> w.dropUndone()
                // A correction put back as typed inside an address (#411): the claim of that number is gone.
                "address_kept" -> w.learnRevertWordFree(null, ev.wordId())
                // That correction back after all, the text being no address (#774): the claim counts again.
                "address_dropped" -> w.claimBack(ev.wordId())
                "text" -> { w.reset(); w.textRead(i) }
                "merge" -> w.merged(ev, i)
                else -> when (val use = SlipEvents.use(name)) {
                    SlipEvents.Use.RESET -> w.reset()
                    SlipEvents.Use.IGNORED, null -> Unit
                    else -> error("event '$name' is $use in SlipEvents but SlipFit does not handle it")
                }
            }
        }
        w.finish()
    }

    private fun compare(typedRaw: String, keptRaw: String, keys: List<Key>?) {
        val typed = typedRaw.lowercase()
        val kept = keptRaw.lowercase()
        if (' ' in typed && ' ' !in kept) {
            // Two parts typed for one word (a merge): a space inside it, instead of a letter or as an extra.
            val parts = typed.split(' ')
            if (parts.size == 2 && kept.length in parts.sumOf { it.length }..parts.sumOf { it.length } + 1) {
                spaceForLetter++
                spaceInWord(parts[0], parts[1], kept)
            }
            return
        }
        if (' ' in kept && ' ' !in typed) {
            when {
                kept.length == typed.length && kept.indices.count { kept[it] != typed[it] } == 1 -> {
                    letterForSpace++
                    places.letterForSpace.add(placeOf(typed[kept.indexOf(' ')]))
                }
                kept.length == typed.length + 1 && kept.replaceFirst(" ", "") == typed -> {
                    missedSpace++
                    places.missedAfter.add(rowOf(kept.getOrNull(kept.indexOf(' ') - 1)))
                }
                else -> otherChanges++
            }
            return
        }
        val edit = classify(typed, kept)
        if (edit == null) { if (typed != kept) { otherChanges++; several(typed, listOf(kept), keys) }; return }
        record(edit, keys)
    }

    /** A word typed as [first] and [second] and kept as [kept]: the bar hit for a letter, or a space too many. */
    private fun spaceInWord(first: String, second: String, kept: String) {
        val at = first.length
        if (kept.length == at + 1 + second.length && rowOf(kept[at]) == "bottom") places.barForLowest++
        when {
            kept == first + second -> places.extraAfter.add(rowOf(first.lastOrNull()))
            kept.startsWith(first) && kept.drop(at + 1) == second -> places.spaceForLetter.add(placeOf(kept[at]))
        }
    }

    private fun rowOf(ch: Char?): String? = ch?.let { layoutOf[it] }?.let { TypistModel.rowName(layouts.getValue(it).slot(ch)!!) }

    private fun placeOf(ch: Char): String? = layoutOf[ch]?.let { SpacePlaces.placeName(layouts.getValue(it), ch) }

    private fun HashMap<String, Int>.add(name: String?) { if (name != null) merge(name, 1, Int::plus) }

    private fun record(edit: Edit, keys: List<Key>?) {
        slips.merge(edit.kind, 1, Int::plus)
        if (edit.kind == SlipKind.NEIGHBOUR) {
            // A log without letters says that a key was wrong, not which.
            if (edit.typed != null && edit.intended != null) wrongSingle += wrongKey(edit.typed, edit.intended, keys?.getOrNull(edit.pos)) else wrongUnknown++
        }
        if (edit.typed != null && edit.intended != null) direction(edit.intended, edit.typed)?.let { directions.merge(it, 1, Int::plus) }
        if (edit.kind == SlipKind.OMISSION && keys != null && edit.pos in 1 until keys.size) {
            val span = keys[edit.pos].t - keys[edit.pos - 1].t
            if (span in 1..2 * MAX_INTERVAL_MS) {
                lostAt += span / 2
                val others = (1 until keys.size).filter { it != edit.pos }.map { keys[it].t - keys[it - 1].t }.filter { it > 0 }
                if (others.size >= 2) gapRatios += span.toDouble() / others.sorted()[others.size / 2]
            }
        }
    }

    private fun wrongKey(typed: Char, meant: Char, key: Key?) =
        key?.takeIf { it.ch == typed }.let { WrongKey(meant, typed, it?.dx, it?.dy) }

    /**
     * The wrong keys of a word with two slips or more (#1132), kept apart from the counts of the single slips: the letters
     * lined up with the fewest changes, a key beside the right one before any other wrong letter. With changes to more
     * than half of its letters, or more than [MAX_SEVERAL], it is another word rather than this one mistyped: not read.
     * [meant]: what may have been meant with [typed], the one with the fewest changes counts, the first of equals.
     */
    private fun several(typed: String, meant: List<String>, keys: List<Key>?) {
        val kept = meant.minByOrNull { changes(typed, it).last().last() } ?: return
        val n = typed.length
        val m = kept.length
        val cost = changes(typed, kept)
        val changes = cost[n][m].toInt()
        if (changes > MAX_SEVERAL || changes * 2 > max(n, m)) { severalNotRead++; return }
        severalRead++
        var i = n
        var j = m
        while (i > 0 && j > 0) {
            val c = cost[i][j]
            when {
                swapped(typed, kept, i, j) && c == cost[i - 2][j - 2] + 1 -> { i -= 2; j -= 2 }
                c == cost[i - 1][j - 1] + change(typed[i - 1], kept[j - 1]) -> {
                    i--; j--
                    if (typed[i] != kept[j] && isNeighbour(kept[j], typed[i])) wrongSeveral += wrongKey(typed[i], kept[j], keys?.getOrNull(i))
                }
                c == cost[i - 1][j] + 1 -> i--
                else -> j--
            }
        }
    }

    /** A wrong letter that is no neighbour counts a little more than one that is. */
    private fun change(typed: Char, kept: Char) = if (typed == kept) 0.0 else if (isNeighbour(kept, typed)) 1.0 else 1.01

    private fun swapped(typed: String, kept: String, i: Int, j: Int) =
        i > 1 && j > 1 && typed[i - 1] != typed[i - 2] && typed[i - 1] == kept[j - 2] && typed[i - 2] == kept[j - 1]

    /** The fewest changes that make the first letters of [kept] into the first letters of [typed], by how many of each. */
    private fun changes(typed: String, kept: String): Array<DoubleArray> {
        val n = typed.length
        val m = kept.length
        val cost = Array(n + 1) { i -> DoubleArray(m + 1) { j -> if (i == 0) j.toDouble() else if (j == 0) i.toDouble() else 0.0 } }
        for (i in 1..n) for (j in 1..m) {
            cost[i][j] = minOf(cost[i - 1][j - 1] + change(typed[i - 1], kept[j - 1]), cost[i - 1][j] + 1, cost[i][j - 1] + 1)
            if (swapped(typed, kept, i, j)) cost[i][j] = min(cost[i][j], cost[i - 2][j - 2] + 1)
        }
        return cost
    }

    private fun direction(from: Char, to: Char): String? {
        val layout = layoutOf[from] ?: return null
        if (layoutOf[to] != layout) return null
        val kb = layouts.getValue(layout)
        val (x0, y0) = kb.center(from)!!
        val (x1, y1) = kb.center(to)!!
        return Moves.sector(x1 - x0, y1 - y0)
    }

    /** One simple edit that turns [intended] into [typed], or null (no change, or more than one). */
    fun classify(typed: String, intended: String): Edit? {
        if (typed == intended) return null
        val i = typed.indices.firstOrNull { it >= intended.length || typed[it] != intended[it] } ?: typed.length
        return when (typed.length - intended.length) {
            0 -> sameLength(typed, intended, i)
            -1 -> if (typed == intended.removeRange(i, i + 1)) Edit(SlipKind.OMISSION, i, intended = intended[i]) else null
            1 -> if (typed.removeRange(i, i + 1) == intended) {
                val doubled = typed[i] == typed.getOrNull(i - 1) || typed[i] == typed.getOrNull(i + 1)
                Edit(if (doubled) SlipKind.DOUBLING else SlipKind.INSERTION, i)
            } else {
                null
            }
            else -> null
        }
    }

    private fun sameLength(typed: String, intended: String, i: Int): Edit? {
        val diffs = typed.indices.filter { typed[it] != intended[it] }
        return when {
            diffs.size == 1 -> {
                val neighbour = isNeighbour(intended[i], typed[i])
                Edit(if (neighbour) SlipKind.NEIGHBOUR else SlipKind.OTHER_SUBSTITUTION, i, typed[i], intended[i])
            }
            diffs.size == 2 && diffs[1] == i + 1 && typed[i] == intended[i + 1] && typed[i + 1] == intended[i] ->
                Edit(SlipKind.TRANSPOSITION, i)
            else -> null
        }
    }

    private fun isNeighbour(a: Char, b: Char): Boolean {
        val layout = layoutOf[a] ?: return false
        return layoutOf[b] == layout && b in layouts.getValue(layout).neighbours(a)
    }

    private fun List<Key>.text() = joinToString("") { it.ch.toString() }

    /** The word number `n` of an event (AutocorrectSession.takeWordId), null when it has none. */
    private fun Map<String, Any?>.wordId(): Int? = num("n")?.toInt()

    /** [text] without the space or punctuation after it, lower case. */
    private fun wordPart(text: String) = text.trimEnd { !it.isLetterOrDigit() }.lowercase()

    companion object {
        /** A letter of a log without letters (#336). */
        const val UNKNOWN = '\u0000'
        /** Letters further apart than this are not one burst of typing. */
        const val MAX_INTERVAL_MS = 1500L
        /** Longer Delete runs rewrite rather than fix one slip. */
        const val MAX_DELETED = 3
        /** More changes than this in one word are not read letter by letter. */
        const val MAX_SEVERAL = 4
        /** Events after a correction within which an undo or pick-up takes it back. */
        const val SETTLE_EVENTS = 30
        /** The events of the learner's check of the finished text (FinalEditLearner.finish). */
        private val CHECK_EVENTS = setOf("learn_fix", "learn_revert", "learn_word")

        /** Lost-press table edges (ms since the previous press). */
        val LOST_EDGES = listOf(0, 80, 120, 180, 300)
        /** Pseudo-presses that pull a thin bin towards the overall rate. */
        const val LOST_SMOOTHING = 200.0

        /**
         * The lost-press table: the shape of the chance over time from the omissions with times, and
         * its level from all omissions ([omissionRate], per letter press).
         */
        fun lostBins(result: Result, omissionRate: Double): List<LostBin> {
            fun bin(ms: Long) = LOST_EDGES.indexOfLast { ms >= it }
            val presses = IntArray(LOST_EDGES.size).also { a -> result.intervals.forEach { a[bin(it)]++ } }
            val lost = IntArray(LOST_EDGES.size).also { a -> result.lostAt.forEach { a[bin(it)]++ } }
            val p = lostChances(presses.toList(), lost.toList(), omissionRate)
            return LOST_EDGES.indices.map { LostBin(LOST_EDGES[it], LOST_EDGES.getOrNull(it + 1), presses[it], lost[it], p[it]) }
        }

        /** The chance of a lost press by bin, from [lost] against [presses] there, at the level [omissionRate]. */
        fun lostChances(presses: List<Int>, lost: List<Int>, omissionRate: Double): List<Double> {
            val total = presses.sum() + lost.sum()
            val overall = if (total == 0) 0.0 else lost.sum().toDouble() / total
            val raw = presses.indices.map { (lost[it] + LOST_SMOOTHING * overall) / (presses[it] + lost[it] + LOST_SMOOTHING) }
            val mean = if (total == 0) 0.0 else raw.indices.sumOf { raw[it] * (presses[it] + lost[it]) } / total
            return raw.map { max(0.0, if (mean > 0) min(MAX_LOST, it * omissionRate / mean) else omissionRate) }
        }

        private const val MAX_LOST = 0.5
    }
}
