package com.github.dm17ryk.smartaikeyboard.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * How the user writes names (#679): the words they write with a capital in the middle of a sentence
 * ("Alla", "iPhone"), counted as the user's own capital uses. Once a word has two of them, from two
 * messages, the corrector writes it that way ([apply]); before, and while it is doubtful, the form is
 * only offered on the strip. One language, one object; the words are lower-case keys.
 *
 * It changes the case of a word the corrector already chose and nothing else: no letter, no spelling
 * fix, no word joins the user's words through it. The counting is [FinalEditLearner]'s, when a message
 * ends (never on the typing thread); only what it counts is kept here, never a sentence.
 *
 * A word is put in by itself when all hold: [MIN_CAPITAL_USES] capital uses, more of them than lower-case
 * uses (a word that is also an ordinary word, "rose", needs the user to write it with a capital more
 * often than without), and it was not undone, or has had [USES_AFTER_UNDO] new capital uses since the
 * undo. Anything else with a capital use is only offered.
 *
 * Written by the learner on the main thread, read by the suggestion worker: rows are replaced whole.
 */
class LearnedCapitals(private val clock: () -> Long = System::currentTimeMillis) {

    /**
     * What is known of one word. [forms]: how often each written form has been used ("Mark" and "MARK"
     * cannot both stand: the one used most is the form). [lowerUses]: uses without a capital, those of
     * before the first capital use included. [undoneAt]: when the user undid a capital of ours (0: never),
     * [capitalsSinceUndo]: capital uses after that.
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

        /** Whether the corrector writes the word this way by itself. */
        val putIn: Boolean
            get() = capitalUses >= MIN_CAPITAL_USES && capitalUses > lowerUses &&
                (undoneAt == 0L || capitalsSinceUndo >= USES_AFTER_UNDO)
    }

    /** What the corrector gets for a word: its written [form], and whether it is [putIn] or only offered. */
    data class Entry(val form: String, val putIn: Boolean)

    private val rows = ConcurrentHashMap<String, Row>()

    val size: Int get() = rows.size

    fun row(word: String): Row? = rows[word.lowercase()]

    /** The form of [word] (any case) and how it is used; null when the user never wrote it with a capital. */
    fun entryFor(word: String): Entry? = rows[word.lowercase()]?.let { Entry(it.form, it.putIn) }

    /**
     * The user wrote [word] (lower case) as [form], with a capital of their own. [priorUses]: how often the
     * word was used before, all in lower case as far as is known: they are its first lower-case uses.
     */
    fun noteCapital(word: String, form: String, priorUses: Int = 0) {
        val now = clock()
        rows.compute(word) { _, old ->
            if (old == null) {
                Row(mapOf(form to 1), 1, priorUses.coerceAtLeast(0), 0L, 0, now)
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

    /** The user wrote [word] (lower case) without a capital, in the middle of a sentence. Only a word with a row counts. */
    fun noteLower(word: String) {
        rows.computeIfPresent(word) { _, old -> old.copy(lowerUses = old.lowerUses + 1, lastUsed = clock()) }
    }

    /** The user undid the capital the keyboard put in [word] (lower case): not put in again before [USES_AFTER_UNDO] new capital uses. */
    fun noteUndone(word: String) {
        rows.computeIfPresent(word) { _, old -> old.copy(undoneAt = clock(), capitalsSinceUndo = 0) }
    }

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
     * [result] with the names the user writes with a capital written so: [Row.putIn] ones replace the
     * word (the typed one, or the correction) and lead the strip, the others are offered second.
     * Only in the middle of a sentence ([previous] is a word, not [BigramModel.START] or null): the
     * capital at a sentence start is the sentence's. [kept]: the user keeps the word (lower case) as typed,
     * so it is only offered. A word typed in capitals ("ANNA") or with capitals of its own stays as typed.
     */
    fun apply(result: Corrector.Result, maxResults: Int, previous: String?, kept: (String) -> Boolean): Corrector.Result {
        if (rows.isEmpty() || previous == null || previous == BigramModel.START) return result
        val auto = result.autoCorrection
        val target = auto ?: result.typed
        val own = entryFor(target)
        fun writtenAs(word: String): String? =
            entryFor(word)?.takeIf { it.putIn && !kept(word.lowercase()) }?.let { ProperNouns.written(word, ProperNouns.Entry(it.form, false)) }
        val sure = writtenAs(target)
        val offered = if (sure == null && own != null) ProperNouns.written(target, ProperNouns.Entry(own.form, false)) else null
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
        /** Capital uses, from as many messages, before a word is put in by itself. */
        const val MIN_CAPITAL_USES = 2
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
