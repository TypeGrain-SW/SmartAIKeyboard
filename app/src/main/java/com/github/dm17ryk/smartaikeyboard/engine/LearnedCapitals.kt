package com.github.dm17ryk.smartaikeyboard.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * How the user writes names (#679): the words they write with a capital in the middle of a sentence
 * ("Alla", "iPhone"), counted as the user's own capital uses. The corrector then writes such a word
 * that way ([apply]); while it is doubtful, the form is only offered on the strip. One language, one
 * object; the words are lower-case keys.
 *
 * It changes the case of a word the corrector already chose and nothing else: no letter, no spelling
 * fix, no word joins the user's words through it. The counting is [FinalEditLearner]'s, when a message
 * ends (never on the typing thread); only what it counts is kept here, never a sentence.
 *
 * Whether a word is an ordinary word is the dictionary's to say ([apply]'s `ordinary`), not the user's
 * own counts. An ordinary word ("will", "rose", "Вера", "Спасибо") never gets a capital of its own, however
 * often the user writes it so: a new thought with Shift and no period, or a friend of that name, would
 * otherwise put capitals where nobody wants them. A word that is no ordinary word ("Zorbex", "Линар": one the
 * dictionary does not have, or knows as a name) is put in by itself from its [MIN_CAPITAL_USES]th capital use,
 * with more capital uses than lower-case ones; capital uses with the same word before the last one count
 * once ([noteCapital]), so one phrase ("большое Спс") never makes a name. Not put in after the user undid a
 * capital of ours, before [USES_AFTER_UNDO] new capital uses.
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

        /** Whether the corrector writes the word this way by itself; [ordinary]: the dictionary has it as an ordinary word, which never is. */
        fun putIn(ordinary: Boolean): Boolean {
            if (ordinary) return false
            if (undoneAt != 0L && capitalsSinceUndo < USES_AFTER_UNDO) return false
            return capitalUses >= MIN_CAPITAL_USES && capitalUses > lowerUses
        }
    }

    /** One stored form of a word: a row of the table, or a `k` line (fields as in [save]). */
    class FormRow(val word: String, val form: String, val uses: Int, val lowerUses: Int, val sinceUndo: Int, val undoneAt: Long, val lastUsed: Long)

    /** What the corrector gets for a word: its written [form], and whether it is [putIn] or only offered. */
    data class Entry(val form: String, val putIn: Boolean)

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

    /** The form of [word] (any case) and how it is used; null when the user never wrote it with a capital. */
    fun entryFor(word: String, ordinary: Boolean): Entry? = rows[word.lowercase()]?.let { Entry(it.form, it.putIn(ordinary)) }

    /** For each word, the word before its last counted capital use in this run (not kept: after a restart the next use counts). */
    private val lastBefore = ConcurrentHashMap<String, String>()

    /**
     * The user wrote [word] (lower case) as [form], with a capital of their own, right after [previous] (null:
     * unknown). A use with the same word before as the last counted one counts nothing, so that one phrase
     * written again and again ("большое Спс", "ok Thx") is not a name; true when something was counted.
     */
    @Synchronized fun noteCapital(word: String, form: String, previous: String? = null): Boolean {
        if (previous != null && rows.containsKey(word) && lastBefore[word] == previous) return false
        if (previous != null) lastBefore[word] = previous
        val now = clock()
        rows.compute(word) { _, old ->
            if (old == null) {
                Row(mapOf(form to 1), 1, 0, 0L, 0, now)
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

    /** The user undid the capital the keyboard put in [word] (lower case): not put in again before [USES_AFTER_UNDO] new capital uses. True when a row changed. */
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
     * [result] with the names the user writes with a capital written so: [Entry.putIn] ones replace the
     * word (the typed one, or the correction) and lead the strip, the others are offered second. The
     * user's form leads the names list's: where the two differ in capitals ("McDonald", "Mcdonald") the
     * user's is written. Only in the middle of a sentence ([previous] is a word, not [BigramModel.START] or
     * null): the capital at a sentence start is the sentence's. A word typed in capitals ("ANNA") or with
     * capitals of its own stays as typed. [ordinary]: the dictionary has the word as an ordinary word.
     * [capitalOnly]: the list keeps the word as a name only where the user typed its capital by hand ("Юля",
     * a slip of "для" when typed in lower case, #785): such a word gets no learned form, whatever its row says.
     */
    fun apply(
        result: Corrector.Result, maxResults: Int, previous: String?, ordinary: (String) -> Boolean,
        capitalOnly: (String) -> Boolean = { false },
    ): Corrector.Result {
        if (rows.isEmpty() || previous == null || previous == BigramModel.START) return result
        val typed = result.typed
        if (typed != typed.lowercase() && typed != typed.lowercase().replaceFirstChar(Char::uppercase)) return result
        val auto = result.autoCorrection
        val target = auto ?: typed
        // The row first: most words have none, and whether the dictionary has a word as an ordinary one is dearer to ask.
        fun entry(word: String): Entry? = rows[word.lowercase()]?.takeUnless { capitalOnly(word) || ordinary(word.lowercase()) }
            ?.let { Entry(it.form, it.putIn(false)) }
        /** [word] in the user's form, when that is put in and differs from [word] only in its capitals. */
        fun writtenAs(word: String): String? = entry(word)?.takeIf { it.putIn && it.form != word && it.form.equals(word, ignoreCase = true) }?.form
        val sure = writtenAs(target)
        val offered = if (sure == null) entry(target)?.takeIf { !it.putIn && it.form != target && it.form.equals(target, ignoreCase = true) }?.form else null
        val suggestions = result.suggestions.map { s -> writtenAs(s.text)?.let { s.copy(text = it) } ?: s }.distinctBy { it.text }
        val shown = when {
            sure != null && auto == null ->
                listOf(Corrector.Suggestion(sure, 0.0, 0.0, Corrector.Kind.CORRECTION)) + suggestions.filter { it.text != sure }
            offered != null -> second(suggestions, offered)
            else -> suggestions
        }.take(maxResults)
        val replaced = sure ?: auto
        if (replaced == auto && shown == result.suggestions) return result
        return result.copy(
            suggestions = shown,
            autoCorrection = replaced,
            kept = result.kept.takeIf { replaced == null },
            capitalized = result.capitalized || sure != null,
        )
    }

    /** [suggestions] with [form] second, the last place the strip always shows, unless it is among the first two. */
    private fun second(suggestions: List<Corrector.Suggestion>, form: String): List<Corrector.Suggestion> {
        if (suggestions.take(2).any { it.text == form }) return suggestions
        val others = suggestions.filter { it.text != form }
        return others.take(1) + Corrector.Suggestion(form, 0.0, 0.0, Corrector.Kind.CORRECTION) + others.drop(1)
    }

    companion object {
        /** Capital uses, after as many different words, before a word that is no ordinary word is put in by itself. */
        const val MIN_CAPITAL_USES = 3
        /** New capital uses after an undo before the word is put in again. */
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
