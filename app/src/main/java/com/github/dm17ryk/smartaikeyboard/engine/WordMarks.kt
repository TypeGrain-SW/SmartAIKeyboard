package com.github.dm17ryk.smartaikeyboard.engine

/**
 * The marks written inside a word (#994), in the one place that whatever splits text into words asks: those of
 * the bundled languages ([KnownLanguages.wordMarks]) and those of the installed packs, which [use] replaces when
 * the packs change. Text in a field may be in any of the languages whatever layout is on, so all of them count.
 *
 * Asked for each typed letter: a read is one volatile field, without a lock or an allocation.
 */
object WordMarks {
    private class Marks(val all: String, val letters: String)

    @Volatile private var now = Marks(KnownLanguages.wordMarks, "")

    /** Every mark that belongs to a word ([LanguageRules.wordMarks]). */
    val all: String get() = now.all

    /** Those that some installed language writes like a letter ([LanguageRules.letterMarks]). */
    val letters: String get() = now.letters

    operator fun contains(c: Char): Boolean = now.all.indexOf(c) >= 0

    /** The packs on the phone have these [rules] now. */
    fun use(rules: List<LanguageRules>) {
        fun distinct(marks: String) = marks.toSet().joinToString("")
        now = Marks(
            distinct(KnownLanguages.wordMarks + rules.joinToString("") { it.wordMarks }),
            distinct(rules.joinToString("") { it.letterMarks }),
        )
    }
}
