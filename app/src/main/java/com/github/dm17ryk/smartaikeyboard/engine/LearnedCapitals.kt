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
 * own counts. A word that is no ordinary word ("Zorbex") is put in by itself from its second capital
 * use (two messages), with more capital uses than lower-case ones. An ordinary word ("will", "rose",
 * "Вера") counts both its capital and lower-case uses from its first capital use on, and is put in only
 * from [ORDINARY_CAPITAL_USES] capital uses that are at least [ORDINARY_SHARE_PERCENT] percent of all its uses
 * since: "will" never gets there for somebody who writes English, "Вера" does for somebody with a friend of that
 * name. Neither is put in after the user undid a capital of ours, before [USES_AFTER_UNDO] new capital uses.
 *
 * Written by the learner on the main thread, read by the suggestion worker: rows are replaced whole.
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

        /** Whether the corrector writes the word this way by itself; [ordinary]: the dictionary has it as an ordinary word. */
        fun putIn(ordinary: Boolean): Boolean {
            if (undoneAt != 0L && capitalsSinceUndo < USES_AFTER_UNDO) return false
            return if (ordinary) {
                capitalUses >= ORDINARY_CAPITAL_USES && capitalUses * 100 >= ORDINARY_SHARE_PERCENT * (capitalUses + lowerUses)
            } else {
                capitalUses >= MIN_CAPITAL_USES && capitalUses > lowerUses
            }
        }
    }

    /** What the corrector gets for a word: its written [form], and whether it is [putIn] or only offered. */
    data class Entry(val form: String, val putIn: Boolean)

    private val rows = ConcurrentHashMap<String, Row>()

    val size: Int get() = rows.size

    fun row(word: String): Row? = rows[word.lowercase()]

    /** The form of [word] (any case) and how it is used; null when the user never wrote it with a capital. */
    fun entryFor(word: String, ordinary: Boolean): Entry? = rows[word.lowercase()]?.let { Entry(it.form, it.putIn(ordinary)) }

    /** The user wrote [word] (lower case) as [form], with a capital of their own. */
    fun noteCapital(word: String, form: String) {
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
        trim()
    }

    /**
     * The user wrote [word] (lower case) without a capital, in the middle of a sentence. Only a word with a
     * row counts. True when a row changed.
     */
    fun noteLower(word: String): Boolean = rows.computeIfPresent(word) { _, old -> old.copy(lowerUses = old.lowerUses + 1, lastUsed = clock()) } != null

    /** The user undid the capital the keyboard put in [word] (lower case): not put in again before [USES_AFTER_UNDO] new capital uses. True when a row changed. */
    fun noteUndone(word: String): Boolean = rows.computeIfPresent(word) { _, old -> old.copy(undoneAt = clock(), capitalsSinceUndo = 0) } != null

    fun forget(word: String) { rows.remove(word.lowercase()) }

    fun clear() = rows.clear()

    /** Drops the rows not used for [IDLE_MS] with fewer than [IDLE_KEEP_USES] capital uses. */
    fun dropIdle() {
        val before = clock() - IDLE_MS
        rows.entries.removeIf { (_, r) -> r.lastUsed < before && r.capitalUses < IDLE_KEEP_USES }
    }

    private fun trim() {
        if (rows.size <= MAX_ROWS) return
        rows.entries.sortedBy { it.value.lastUsed }.take(rows.size - MAX_ROWS).forEach { rows.remove(it.key) }
    }

    /**
     * [result] with the names the user writes with a capital written so: [Entry.putIn] ones replace the
     * word (the typed one, or the correction) and lead the strip, the others are offered second. The
     * user's form leads the names list's: where the two differ in capitals ("McDonald", "Mcdonald") the
     * user's is written. Only in the middle of a sentence ([previous] is a word, not [BigramModel.START] or
     * null): the capital at a sentence start is the sentence's. A word typed in capitals ("ANNA") or with
     * capitals of its own stays as typed. [ordinary]: the dictionary has the word as an ordinary word.
     */
    fun apply(result: Corrector.Result, maxResults: Int, previous: String?, ordinary: (String) -> Boolean): Corrector.Result {
        if (rows.isEmpty() || previous == null || previous == BigramModel.START) return result
        val typed = result.typed
        if (typed != typed.lowercase() && typed != typed.lowercase().replaceFirstChar(Char::uppercase)) return result
        val auto = result.autoCorrection
        val target = auto ?: typed
        fun entry(word: String): Entry? = entryFor(word, ordinary(word.lowercase()))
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
        /** Capital uses, from as many messages, before a word that is no ordinary word is put in by itself. */
        const val MIN_CAPITAL_USES = 2
        /** Capital uses, and the share of all uses since the first one, before an ordinary word is put in. */
        const val ORDINARY_CAPITAL_USES = 5
        const val ORDINARY_SHARE_PERCENT = 90
        /** New capital uses after an undo before the word is put in again. */
        const val USES_AFTER_UNDO = 3
        /** Rows kept per language, the least recently used out first. */
        const val MAX_ROWS = 1500
        private const val IDLE_MS = 18L * 30 * 24 * 60 * 60 * 1000
        private const val IDLE_KEEP_USES = 5

        /** Languages whose names the keyboard knows and whose nouns take no capital (not Hebrew, not German). */
        fun takesPart(lang: String): Boolean = lang == "ru" || lang == "en"
    }
}
