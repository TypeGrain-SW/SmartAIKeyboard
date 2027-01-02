package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel

/**
 * Which words of a finished message the user wrote with a capital of their own in the middle of a
 * sentence, and which they kept in lower case (#679). Pure: [FinalEditLearner] feeds it the final text
 * and what it knows of who wrote each word, and counts what it returns ([LearnedCapitals][com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals]).
 *
 * A CAPITAL use is a word with a name's shape ("Anna", "iPhone", "McKay"; ALL CAPS, a single letter, a piece
 * of a user name or an address ([CodeToken]) and one with two capitals in a row, "АЛло" or "hELLO", have none), written by the user ([Source.USER]: a capital the keyboard put in is no
 * evidence), right after a word and separated from it by spaces only. After a period, "!", "?", a
 * newline, a colon, a dash, a quote, a bracket, at the field's start, nothing counts; after a comma
 * nothing counts either unless [scan] is asked to ([afterComma]: the evals measure what that would cost).
 * Nothing counts in a run of [MAX_RUN] or more capitalised words (a headline). A hyphenated or apostrophe word
 * counts as one word when every part of it has a capital ("Anna-Maria", "O'Brien"); any other
 * ("Anna's", "don't", "Jean-claude") counts nothing. A LOWER use is a word in lower case under the same rules.
 */
internal object CapitalUses {

    /** Who wrote a word of the final text. */
    enum class Source {
        /** Not typed in this message (pasted, older text, or a part of an address): never counts. */
        NOT_TYPED,
        /** Typed in lower case, and the keyboard put its capital in (a name from the list, a learned form). */
        KEYBOARD,
        /** Typed in lower case, the keyboard put a capital in and the user undid it: not counted as kept lower. */
        UNDONE,
        /** The user's own letters, capitals or not. */
        USER,
    }

    /** A word of the final text: as [written], where it is in the text, and the word before it as the corrector is asked ([previous]). */
    class Word(val written: String, val range: IntRange, val previous: String?)

    /**
     * One use: of the word at [index] of the words (its first part, for a compound), [key] in lower case, as
     * [form] was written, right after [previous] (as the corrector is asked; null: not known; after a user
     * name or an address [afterName], never its letters).
     */
    data class Use(val index: Int, val key: String, val form: String, val capital: Boolean, val previous: String? = null)

    /** The word has a name's shape: a capital first letter, or capitals inside it, and some lower case. */
    fun nameShaped(word: String): Boolean {
        val letters = word.count(Char::isLetter)
        return letters >= 2 && word != word.lowercase() && word != word.uppercase()
    }

    /**
     * [form] has a name's capitals and letters: one capital at the front, or one inside after a small letter
     * ("Anna", "iPhone", "McKay"), in each part of a compound at most two, never two in a row ("АЛло", "hELLO": a
     * stressed or a slipped word, not a name); and a vowel, which a name has and a chat abbreviation ("Спс",
     * "Tbh", "Thx") has not.
     */
    fun capitalsOfName(form: String): Boolean = form.any { it.lowercaseChar() in VOWELS } && PARTS.split(form).all { part ->
        var run = 0
        var capitals = 0
        for (ch in part) {
            if (ch.isUpperCase()) {
                if (++run > 1) return@all false
                capitals++
            } else {
                run = 0
            }
        }
        capitals <= MAX_CAPITALS
    }

    /**
     * The keyboard put a capital on [w] that the user did not type: a letter of what was committed is a capital
     * where the typed one is not ("iphone" to "iPhone", "Mcdonald" to "McDonald" too, not only a first letter).
     * Picking the form from the strip is not the user's own capital either: only a capital typed by hand counts.
     */
    fun keyboardCapital(w: CommittedWord): Boolean = capitalAdded(w)

    /** What was committed has a capital where what was typed has none. */
    fun capitalAdded(w: CommittedWord): Boolean {
        val typed = w.typed
        val committed = w.committed
        if (typed == committed) return false
        if (typed.length == committed.length) return committed.indices.any { committed[it].isUpperCase() && !typed[it].isUpperCase() }
        // Another spelling too: the capitals typed are gone from the word as committed or it has some more.
        return committed != committed.lowercase() && typed == typed.lowercase()
    }

    /** [Source] of a word typed as [w]; [w] null: not typed in this message. */
    fun sourceOf(w: CommittedWord?): Source = when {
        w == null || w.address || ' ' in w.typed || ' ' in w.committed -> Source.NOT_TYPED
        w.capitalUndone -> Source.UNDONE
        keyboardCapital(w) -> Source.KEYBOARD
        else -> Source.USER
    }

    fun scan(text: String, words: List<Word>, source: (Int) -> Source, afterComma: Boolean = false): List<Use> {
        val uses = ArrayList<Use>()
        val covered = BooleanArray(words.size)
        val startAt = words.withIndex().associate { it.value.range.first to it.index }
        // A compound's first word -> the compound and the index of its last part.
        val compound = HashMap<Int, Pair<String, Int>>()
        for (m in COMPOUND.findAll(text)) {
            val first = startAt[m.range.first] ?: continue
            var last = first
            while (last + 1 < words.size && words[last + 1].range.last <= m.range.last) last++
            for (j in first..last) covered[j] = true
            if (PARTS.split(m.value).all { it.firstOrNull()?.isUpperCase() == true } && capitalsOfName(m.value)) compound[first] = m.value to last
        }
        val code = words.map { CodeToken.holds(text, it.range) }
        val shaped = words.mapIndexed { i, w -> nameShaped(w.written) && !code[i] }
        val inRun = headlines(text, words, shaped)
        for ((i, w) in words.withIndex()) {
            if (code[i] || !placeCounts(text, w, afterComma)) continue
            val previous = if (code.getOrNull(i - 1) == true) afterName(text, words[i - 1].range) else w.previous
            val whole = compound[i]
            if (whole != null) {
                val (form, last) = whole
                if ((i..last).all { source(it) == Source.USER && !code[it] }) {
                    uses += Use(i, form.lowercase(), form, capital = true, previous = previous)
                }
                continue
            }
            if (covered[i]) continue
            val src = source(i)
            if (src != Source.USER) continue
            if (shaped[i]) {
                if (!inRun[i] && capitalsOfName(w.written)) uses += Use(i, w.written.lowercase(), w.written, capital = true, previous = previous)
            } else if (w.written == w.written.lowercase() && w.written.count(Char::isLetter) >= 2) {
                uses += Use(i, w.written, w.written, capital = false, previous = previous)
            }
        }
        return uses
    }

    /** The word is in the middle of a sentence: right after a word, spaces only between them (or after a comma, when [afterComma]). */
    private fun placeCounts(text: String, w: Word, afterComma: Boolean): Boolean {
        val previous = w.previous
        if (previous != null) return previous != BigramModel.START
        if (!afterComma) return false
        val before = text.substring(0, w.range.first).trimEnd(' ')
        return before.endsWith(',') && before.dropLast(1).lastOrNull()?.isLetter() == true
    }

    /** Which words are in a run of [MAX_RUN] or more name-shaped words with only spaces between them: a headline. */
    private fun headlines(text: String, words: List<Word>, shaped: List<Boolean>): BooleanArray {
        val inRun = BooleanArray(words.size)
        var i = 0
        while (i < words.size) {
            if (!shaped[i]) { i++; continue }
            var j = i
            while (j + 1 < words.size && shaped[j + 1] && spacesBetween(text, words[j], words[j + 1])) j++
            if (j - i + 1 >= MAX_RUN) for (k in i..j) inRun[k] = true
            i = j + 1
        }
        return inRun
    }

    private fun spacesBetween(text: String, a: Word, b: Word): Boolean =
        a.range.last + 1 <= b.range.first && text.substring(a.range.last + 1, b.range.first).all { it == ' ' }

    /**
     * [Use.previous] after a piece of a name, at [range] ([CodeToken]): a short hash of the whole name, which is no word. A phrase
     * sent again has the same one and counts once, another name another one (#1264).
     */
    private fun afterName(text: String, range: IntRange): String =
        "@" + text.substring(CodeToken.around(text, range)).lowercase().hashCode().toString(16)

    /** Capitalised words in a row from here on count nothing. */
    const val MAX_RUN = 4

    /** Capitals in one part of a name ("McKay" has two). */
    private const val MAX_CAPITALS = 2

    private const val VOWELS = "aeiouyаеёиоуыэюяіїє"

    private val PARTS = Regex("[-'’]")
    private val COMPOUND = Regex("\\p{L}[\\p{L}\\p{M}]*(?:[-'’]\\p{L}[\\p{L}\\p{M}]*)+")
}
