package com.github.dm17ryk.smartaikeyboard.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * How the user writes names (#679): the words they write with a capital in the middle of a sentence
 * ("Alla", "iPhone"), counted as the user's own capital uses. The corrector only OFFERS such a form,
 * second on the strip, for the word typed in lower case ([apply]); it never writes it by itself: what
 * Space, a late check, a re-check, a merge or a split write is not changed by it. One language, one
 * object; the words are lower-case keys.
 *
 * It changes nothing but the strip: no letter, no spelling fix, no word joins the user's words through it. The
 * counting is [FinalEditLearner]'s, when a message ends (never on the typing thread); only what it counts is
 * kept here, never a sentence.
 *
 * Whether a word is an ordinary word is the dictionary's to say ([apply]'s `ordinary`), not the user's
 * own counts. An ordinary word ("will", "rose", "Вера", "Спасибо") is never offered with a capital, however
 * often the user writes it so. A word that is no ordinary word ("Zorbex", "Линар": one the dictionary does not
 * have, or knows as a name) is offered from its [MIN_CAPITAL_USES]th capital use, with more capital uses than
 * lower-case ones (the user's own uses of the word before its first capital use count as lower-case ones);
 * capital uses with the same word before the last one count once ([noteCapital]), so one phrase ("большое Спс")
 * never makes a name. Not offered after the user undid a capital, before [USES_AFTER_UNDO] new capital uses.
 *
 * Written by the learner on the main thread, read by the suggestion worker: rows are replaced whole.
 * Every change, and [takeChanges], run under one lock: a word noted while the changes are taken is
 * either in them or noted for the next save, never lost. Reads take no lock.
 */
class LearnedCapitals(private val clock: () -> Long = System::currentTimeMillis) {

    /**
     * What is known of one word. [forms]: how often each written form has been used ("Mark" and "MARK"
     * cannot both stand: the one used most is the form). [lowerUses]: uses without a capital since the
     * first capital use. [undoneAt]: when the user undid a capital of ours (0: never), [capitalsSinceUndo]:
     * capital uses after that.
     */
    data class Row(
        val forms: Map<String, Int>,
        val capitalUses: Int,
        val lowerUses: Int,
        val undoneAt: Long,
        val capitalsSinceUndo: Int,
        val lastUsed: Long,
    ) {
        val form: String get() = forms.maxByOrNull { it.value }!!.key

        /** Whether the word is offered in this form on the strip; [ordinary]: the dictionary has it as an ordinary word, which never is. */
        fun offered(ordinary: Boolean): Boolean = !ordinary && !undoPending && usedEnough

        /** Whether only an undo keeps the word from being offered now: it comes back after [USES_AFTER_UNDO] new capital uses (#811). */
        fun stoppedByUndo(ordinary: Boolean): Boolean = !ordinary && undoPending && usedEnough

        private val undoPending: Boolean get() = undoneAt != 0L && capitalsSinceUndo < USES_AFTER_UNDO
        private val usedEnough: Boolean get() = capitalUses >= MIN_CAPITAL_USES && capitalUses > lowerUses
    }

    /** One stored form of a word: a row of the table, or a `k` line (fields as in [save]). */
    class FormRow(val word: String, val form: String, val uses: Int, val lowerUses: Int, val sinceUndo: Int, val undoneAt: Long, val lastUsed: Long)

    private val rows = ConcurrentHashMap<String, Row>()

    /** The words whose row changed since the last [takeChanges] (gone ones too); [changedWhole]: all of them. */
    private val changedWords = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var changedWhole = false

    val size: Int get() = rows.size

    fun row(word: String): Row? = rows[word.lowercase()]

    /** Every row, by word, as it is now: a copy. */
    fun snapshot(): Map<String, Row> = HashMap(rows)

    // ------------------------------------------------------------ what the personal store keeps (#679)

    /** What changed between two saves: the [words] whose row changed or went, or [whole]: everything (then no words are listed). */
    class Changes(val words: Set<String>, val whole: Boolean = false) {
        val isEmpty: Boolean get() = !whole && words.isEmpty()
    }

    /** Whether anything changed since the last [takeChanges]. */
    val hasChanges: Boolean get() = changedWhole || changedWords.isNotEmpty()

    /** What changed since the last call, which starts noting anew. */
    @Synchronized fun takeChanges(): Changes {
        val whole = changedWhole
        changedWhole = false
        val words = changedWords.toHashSet()
        changedWords.clear()
        return Changes(if (whole) emptySet() else words, whole)
    }

    /** [changes] were not written: they are noted again, for the next save. */
    @Synchronized fun giveBack(changes: Changes) {
        if (changes.whole) changedWhole = true else if (!changedWhole) changedWords += changes.words
    }

    /** The rows of [changes] as they are now: a word that is gone has null. */
    fun rowsOf(changes: Changes): Map<String, Row?> = changes.words.associateWith { rows[it] }

    /**
     * Puts the rows the store holds in place of every row here, as read: nothing is noted changed.
     * Only for an object just made; [MAX_ROWS] still holds.
     */
    @Synchronized fun load(stored: Map<String, Row>): LearnedCapitals {
        rows.clear()
        stored.entries.sortedByDescending { it.value.lastUsed }.take(MAX_ROWS).forEach { rows[it.key] = it.value }
        return this
    }

    /**
     * The rows of the words [gone] compares as the same word (any case, "ё" as "е": [ForgottenWord]) are
     * dropped, the user deleted the word. Returns them (word to row), for [restore] when the deletion fails.
     */
    @Synchronized fun forgetWord(gone: ForgottenWord): Map<String, Row> {
        val dropped = HashMap<String, Row>()
        for ((word, row) in rows.entries.toList()) {
            if (gone.isWord(word) || row.forms.keys.any(gone::isWord)) {
                if (rows.remove(word, row)) dropped[word] = row
            }
        }
        changedWords += dropped.keys
        return dropped
    }

    /** Puts back a row [forgetWord] dropped, as it was. */
    @Synchronized fun restore(word: String, row: Row) {
        rows[word] = row
        changedWords += word
    }

    /** One `k` line for each form of each word, in the text of a model ([PersonalModel.save]) of a backup: older apps skip it. */
    fun save(out: Appendable) {
        for ((word, row) in rows.entries.sortedBy { it.key }) {
            for ((form, uses) in row.forms.entries.sortedBy { it.key }) {
                out.append(LINE).append('\t').append(word).append('\t').append(form).append('\t').append(uses.toString())
                    .append('\t').append(row.lowerUses.toString()).append('\t').append(row.capitalsSinceUndo.toString())
                    .append('\t').append(row.undoneAt.toString()).append('\t').append(row.lastUsed.toString()).append('\n')
            }
        }
    }

    /**
     * Uses of a word the keyboard did not count because the user deleted it (#811), in this run: the personal
     * model counted them all the same, and they must not weigh as lower-case uses once the word is restored.
     */
    private val blocked = ConcurrentHashMap<String, Int>()

    /** The user wrote [word] (lower case) while it was blocked: not counted, but not to be held against it later. */
    fun noteBlocked(word: String) {
        blocked.merge(word, 1, Int::plus)
    }

    /** How many uses of [word] were [noteBlocked] since the last call; starts again. */
    fun takeBlocked(word: String): Int = blocked.remove(word) ?: 0

    /** The form [word] (any case) is offered in; null when it is not offered. */
    fun offeredFor(word: String, ordinary: Boolean): String? = rows[word.lowercase()]?.takeIf { it.offered(ordinary) }?.form

    /** For each word, the word before its last counted capital use in this run (not kept: after a restart the next use counts). */
    private val lastBefore = ConcurrentHashMap<String, String>()

    /**
     * The user wrote [word] (lower case) as [form], with a capital of their own, right after [previous] (null:
     * unknown). A use with the same word before as the last counted one counts nothing, so that one phrase
     * written again and again ("большое Спс", "ok Thx") is not a name; true when something was counted.
     * [lowerBefore]: how often the user wrote the word before, which a new row starts its lower-case uses with.
     */
    @Synchronized fun noteCapital(word: String, form: String, previous: String? = null, lowerBefore: Int = 0): Boolean {
        if (previous != null && rows.containsKey(word) && lastBefore[word] == previous) return false
        if (previous != null) lastBefore[word] = previous
        val now = clock()
        rows.compute(word) { _, old ->
            if (old == null) {
                Row(mapOf(form to 1), 1, lowerBefore.coerceAtLeast(0), 0L, 0, now)
            } else {
                old.copy(
                    forms = old.forms + (form to ((old.forms[form] ?: 0) + 1)),
                    capitalUses = old.capitalUses + 1,
                    capitalsSinceUndo = if (old.undoneAt != 0L) old.capitalsSinceUndo + 1 else 0,
                    lastUsed = now,
                )
            }
        }
        changedWords += word
        trim()
        return true
    }

    /**
     * The user wrote [word] (lower case) without a capital, in the middle of a sentence. Only a word with a
     * row counts. True when a row changed.
     */
    @Synchronized fun noteLower(word: String): Boolean =
        (rows.computeIfPresent(word) { _, old -> old.copy(lowerUses = old.lowerUses + 1, lastUsed = clock()) } != null).also { if (it) changedWords += word }

    /** The user undid the capital of [word] (lower case): not offered again before [USES_AFTER_UNDO] new capital uses. True when a row changed. */
    @Synchronized fun noteUndone(word: String): Boolean =
        (rows.computeIfPresent(word) { _, old -> old.copy(undoneAt = clock(), capitalsSinceUndo = 0) } != null).also { if (it) changedWords += word }

    @Synchronized fun forget(word: String) {
        val key = word.lowercase()
        if (rows.remove(key) != null) changedWords += key
    }

    @Synchronized fun clear() {
        rows.clear()
        changedWords.clear()
        changedWhole = true
    }

    /**
     * Drops the rows not used for [IDLE_MS] with fewer than [IDLE_KEEP_USES] capital uses. A row whose
     * last use is before [CLOCK_FLOOR_MS] was written while the phone's date was wrong (1970): when it was
     * used is unknown, so it counts as used now and is kept, not dropped as idle. One dated after now
     * (the date was 2030, then put right) would never be idle and would outlast every other row when the
     * table is trimmed: it counts as used now too.
     */
    @Synchronized fun dropIdle() {
        val now = clock()
        val before = now - IDLE_MS
        for ((word, r) in rows.entries.toList()) {
            if (r.lastUsed < CLOCK_FLOOR_MS || r.lastUsed > now) {
                // Still a wrong date: nothing to set it to yet.
                if (now >= CLOCK_FLOOR_MS && rows.replace(word, r, r.copy(lastUsed = now))) changedWords += word
            } else if (r.lastUsed < before && r.capitalUses < IDLE_KEEP_USES && rows.remove(word, r)) {
                changedWords += word
            }
        }
    }

    private fun trim() {
        if (rows.size <= MAX_ROWS) return
        rows.entries.sortedBy { it.value.lastUsed }.take(rows.size - MAX_ROWS).forEach { if (rows.remove(it.key) != null) changedWords += it.key }
    }

    /**
     * [result] with the form the user writes the typed word in offered second on the strip (never written: the
     * autocorrection, Space and the checks are as without it). Only the word typed in lower case and left as it
     * is: a word the corrector changes (a slip, a correction) is offered no capital. Only in the middle of a
     * sentence ([previous] is a word, not [BigramModel.START] or null): the capital at a sentence start is the
     * sentence's. [ordinary]: the dictionary has the word as an ordinary word. [capitalOnly]: the list keeps the
     * word as a name only where the user typed its capital by hand ("Юля", a slip of "для" when typed in lower
     * case, #785): such a word gets no form, whatever its row says.
     */
    fun apply(
        result: Corrector.Result, previous: String?, ordinary: (String) -> Boolean,
        capitalOnly: (String) -> Boolean = { false },
    ): Corrector.Result {
        if (rows.isEmpty() || previous == null || previous == BigramModel.START || result.autoCorrection != null) return result
        val typed = result.typed
        if (typed != typed.lowercase()) return result
        // The row first: most words have none, and whether the dictionary has a word as an ordinary one is dearer to ask.
        val row = rows[typed] ?: return result
        val form = formFor(typed, row, capitalOnly) ?: return result
        if (!row.offered(ordinary(typed))) return result
        // The list grows by one, none is cut: the strip shows three and the checks read the list as without the offer.
        val shown = second(result.suggestions, form)
        return if (shown == result.suggestions) result else result.copy(suggestions = shown)
    }

    /** The form of [row] the keyboard may put in place of [word] (lower case): one that differs from it by case only, and not a name the list keeps as a slip. */
    private fun formFor(word: String, row: Row, capitalOnly: (String) -> Boolean): String? =
        row.form.takeIf { it != word && it.equals(word, ignoreCase = true) && !capitalOnly(word) }

    /** A name the Learned words page lists (#811): [form] is what the keyboard offers for [word], or would offer once the undo is past. */
    class Listed(val word: String, val form: String, val stoppedByUndo: Boolean)

    /**
     * The names the keyboard offers now and those an undo stops, the most recently used first: the rows [apply]
     * would offer from, by the same rule ([formFor], [Row.offered]); [ordinary] and [capitalOnly] are the dictionary's.
     */
    fun listed(ordinary: (String) -> Boolean, capitalOnly: (String) -> Boolean = { false }): List<Listed> =
        rows.entries.sortedWith(compareByDescending<Map.Entry<String, Row>> { it.value.lastUsed }.thenBy { it.key })
            .mapNotNull { (word, row) ->
                val form = formFor(word, row, capitalOnly) ?: return@mapNotNull null
                val isOrdinary = ordinary(word)
                when {
                    row.offered(isOrdinary) -> Listed(word, form, stoppedByUndo = false)
                    row.stoppedByUndo(isOrdinary) -> Listed(word, form, stoppedByUndo = true)
                    else -> null
                }
            }

    /** [suggestions] with [form] second, the last place the strip always shows, unless it is among the first two. */
    private fun second(suggestions: List<Corrector.Suggestion>, form: String): List<Corrector.Suggestion> {
        if (suggestions.take(2).any { it.text == form }) return suggestions
        val others = suggestions.filter { it.text != form }
        return others.take(1) + Corrector.Suggestion(form, 0.0, 0.0, Corrector.Kind.CORRECTION) + others.drop(1)
    }

    companion object {
        /** Capital uses, after as many different words, before a word that is no ordinary word is offered. */
        const val MIN_CAPITAL_USES = 2
        /** New capital uses after an undo before the word is offered again. */
        const val USES_AFTER_UNDO = 3
        /** Rows kept per language, the least recently used out first. */
        const val MAX_ROWS = 1500
        private const val IDLE_MS = 18L * 30 * 24 * 60 * 60 * 1000
        private const val IDLE_KEEP_USES = 5

        /** A date before this (1 Jan 2024, before the app) is a wrong clock: the use time is unknown. */
        const val CLOCK_FLOOR_MS = 1_704_067_200_000L

        /** Languages whose names the keyboard knows and whose nouns take no capital (not Hebrew, not German). */
        fun takesPart(lang: String): Boolean = lang == "ru" || lang == "en"

        /** The tag of a capitals line in a model text. */
        const val LINE = "k"

        /**
         * The rows [forms] make: one row per word, its forms together, the other counts the largest among them.
         * A form row that cannot be a form of its word, or has a negative count, is dropped (a damaged file), and so is
         * a word with no form left. At most [MAX_ROWS] words, the most recently used.
         */
        fun fromForms(forms: List<FormRow>): Map<String, Row> {
            val byWord = forms.filter { it.word.isNotEmpty() && it.word == it.word.lowercase() && it.form.lowercase() == it.word && it.uses > 0 &&
                it.lowerUses >= 0 && it.sinceUndo >= 0 && it.undoneAt >= 0 && it.lastUsed >= 0 }.groupBy { it.word }
            val rows = byWord.mapValues { (_, list) ->
                val usesByForm = list.groupBy { it.form }.mapValues { (_, same) -> same.sumOf { it.uses } }
                Row(
                    forms = usesByForm,
                    capitalUses = usesByForm.values.sum(),
                    lowerUses = list.maxOf { it.lowerUses },
                    undoneAt = list.maxOf { it.undoneAt },
                    capitalsSinceUndo = list.maxOf { it.sinceUndo },
                    lastUsed = list.maxOf { it.lastUsed },
                )
            }
            return rows.entries.sortedByDescending { it.value.lastUsed }.take(MAX_ROWS).associate { it.key to it.value }
        }

        /** The form rows of [row] ([word] lower case), one per form: what the table keeps. */
        fun formRowsOf(word: String, row: Row): List<FormRow> =
            row.forms.map { (form, uses) -> FormRow(word, form, uses, row.lowerUses, row.capitalsSinceUndo, row.undoneAt, row.lastUsed) }

        /** The rows in the `k` lines of [text] (other lines are skipped); see [save]. */
        fun parse(text: String): Map<String, Row> {
            val forms = ArrayList<FormRow>()
            for (line in text.lineSequence()) {
                if (!line.startsWith("$LINE\t")) continue
                val f = line.split('\t')
                if (f.size != 8) continue
                val uses = f[3].toIntOrNull() ?: continue
                val lower = f[4].toIntOrNull() ?: continue
                val since = f[5].toIntOrNull() ?: continue
                val undoneAt = f[6].toLongOrNull() ?: continue
                val lastUsed = f[7].toLongOrNull() ?: continue
                forms += FormRow(f[1], f[2], uses, lower, since, undoneAt, lastUsed)
            }
            return fromForms(forms)
        }
    }
}
