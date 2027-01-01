package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader

/**
 * Common misspellings of one language and their right spelling (#205): "вобщем" is "в общем",
 * "сдесь" is "здесь", "alot" is "a lot". The dictionaries come from subtitles and list such
 * spellings as words; the words of this table are taken out of the dictionary when it is loaded
 * ([Lexicon.load]), so they are never suggested, and the corrector puts in their right form.
 *
 * Read from assets/misspell/<lang>.txt, one "wrong<TAB>right" line per word; the right form may
 * hold a space. "#" starts a comment. Lines that do not parse are skipped. A third field lists the words
 * before that make a word of its own a misspelling ([fixAfter], #921): "were" after "think" is "we're".
 * A line of one word is no word at all and has no right form ([noWords], #1052): it is only taken out.
 *
 * And the endings that a word of the language often loses a letter from ([withEndings], #773, #762):
 * Russian "нарежте" for "нарежьте", "подкидыват" for "подкидывать". Read from assets/misspell/<lang>.endings.
 */
class Misspellings(
    fixes: Map<String, String>,
    /** Wrong endings and their right ones ("жте" to "жьте"). */
    endings: List<Ending> = emptyList(),
    /** Words that end like that but are no slip ("вороват"): [endingFixOf] leaves them alone. */
    private val endingWords: Set<String> = emptySet(),
    /** The endings of one verb's forms after its stem ("ть", "ет", "ют", "л"), for the verb forms of [Corrector] (#805). */
    val verbEndings: List<String> = emptyList(),
    /** The ending of the verb form a word before asks for ("надо": "ть", "он": "ет"), for the verb forms of [Corrector] (#805). */
    val formAfter: Map<String, String> = emptyMap(),
    /**
     * Words that are misspelled only after some words (#921): "were" is a word, but after "think" it is "we're". By the
     * word (lower case): the right form and the words before it that ask for it ([fixAfter]). They stay in the dictionary.
     */
    private val afterWords: Map<String, AfterWord> = emptyMap(),
    /** The right forms with a capital of their own ("I'm"), by the form in lower case ([written]). */
    private val capitals: Map<String, String> = emptyMap(),
    /**
     * Words of the dictionary that are no words and have no right form (#1052): garbled text of the subtitles. They are
     * taken out of it like the misspellings ([leftOut]), so they are never offered; typed, they are unknown words.
     */
    val noWords: Set<String> = emptySet(),
    /** That of the table's language. */
    private val casing: Casing = Casing.PLAIN,
) {

    /** A right form (lower case) and the words before that ask for it, [BigramModel.START] for a sentence start. */
    data class AfterWord(val right: String, val before: Set<String>)

    /**
     * A wrong ending and its right one. Where [putIn], a typed word with it gets the form with the right
     * ending ("нарежте": "нарежьте"); otherwise the typed word is judged as any other, and only no form
     * with the wrong ending is made up from another typed word ("подкибыват" never gives "подкидыват",
     * while "убиват" may be "убивает" as well as "убивать").
     */
    data class Ending(val wrong: String, val right: String, val putIn: Boolean = true)

    /** A word with its ending put right ([form]), and the [Ending.putIn] of that ending. */
    data class EndingFix(val form: String, val putIn: Boolean)

    private val fixes: Map<String, String> = fixes.mapKeys { casing.lower(it.key) }

    /** The longest wrong ending first. */
    private val endings: List<Ending> = endings.sortedByDescending { it.wrong.length }

    /** The misspelled words (lower case), each with a right form ([fixOf]). */
    val words: Set<String> get() = fixes.keys

    /**
     * Every word (lower case) to take out of the dictionary when it is loaded ([Lexicon.load]): [words] and [noWords].
     * The letter model still learns from them ([Languages.charModel]).
     */
    val leftOut: Set<String> by lazy { if (noWords.isEmpty()) this.fixes.keys else this.fixes.keys + noWords }

    val size: Int get() = fixes.size

    /** The right spelling of [word] (lower case, may hold a space); null when it is not in the table. */
    fun fixOf(word: String): String? = fixes[casing.lower(word)]

    /** The right spelling of [word], a word of its own, after the word [previous] ("were" after "think": "we're"), or null. */
    fun fixAfter(word: String, previous: String?): String? {
        val fix = afterWords[casing.lower(word)] ?: return null
        return fix.right.takeIf { previous != null && (if (previous == BigramModel.START) previous else casing.lower(previous)) in fix.before }
    }

    /** [form] with the capital it always has ("i'm": "I'm"); itself when it has none. */
    fun written(form: String): String = capitals[form] ?: form

    /**
     * [word] (lower case) with its wrong ending put right ("нарежте": "нарежьте"), and that ending's kind; null when it has no
     * such ending, is nothing but the ending, or is one of the words the file leaves alone. Whether the
     * result is a word is the dictionary's to say.
     */
    fun endingFixOf(word: String): EndingFix? {
        if (word in endingWords) return null
        val ending = endings.firstOrNull { word.length > it.wrong.length && word.endsWith(it.wrong) } ?: return null
        return EndingFix(word.dropLast(ending.wrong.length) + ending.right, ending.putIn)
    }

    /**
     * This table with the endings and words read from [reader] (the language's .endings file); itself when
     * null. A line is "wrong<TAB>right" (put in), "wrong<TAB>right<TAB>forms" (no made-up forms only, see
     * [Ending.putIn]), or one word that stays. A line with another third field is skipped.
     * For the verb forms of [Corrector] (#805): "verb<TAB>endings" lists the endings of one verb's forms (space-separated),
     * "after<TAB>ending<TAB>words" the words before that ask for the form in that ending.
     */
    fun withEndings(reader: BufferedReader?): Misspellings {
        if (reader == null) return this
        val read = ArrayList<Ending>()
        val alone = HashSet<String>()
        val verb = ArrayList<String>()
        val after = HashMap<String, String>()
        for (raw in reader.lineSequence()) {
            val parts = raw.substringBefore('#').trim().split('\t').map { casing.lower(it.trim()) }.filter { it.isNotEmpty() }
            when {
                parts.size == 2 && parts[0] == VERB -> verb += parts[1].split(' ').filter { it.isNotEmpty() }
                parts.size == 3 && parts[0] == AFTER -> parts[2].split(' ').filter { it.isNotEmpty() }.forEach { after[it] = parts[1] }
                parts.size == 1 -> alone += parts[0]
                parts.size == 2 -> read += Ending(parts[0], parts[1])
                parts.size == 3 && parts[2] == FORMS_ONLY -> read += Ending(parts[0], parts[1], putIn = false)
            }
        }
        return Misspellings(fixes, endings + read, endingWords + alone, verbEndings + verb, formAfter + after, afterWords, capitals, noWords, casing)
    }

    companion object {
        val EMPTY = Misspellings(emptyMap())

        /** The third field of an .endings line whose ending is not put in ([Ending.putIn]). */
        private const val FORMS_ONLY = "forms"

        /** The first field of an .endings line with the endings of a verb's forms ([verbEndings]). */
        private const val VERB = "verb"

        /** The first field of an .endings line with the words before that ask for a form ([formAfter]). */
        private const val AFTER = "after"

        /** A line of three fields, "word<TAB>right<TAB>words before", is a word misspelled only after those ([fixAfter], #921). */
        fun load(reader: BufferedReader, casing: Casing = Casing.PLAIN): Misspellings {
            val fixes = LinkedHashMap<String, String>()
            val after = HashMap<String, AfterWord>()
            val capitals = HashMap<String, String>()
            val noWords = HashSet<String>()
            for (raw in reader.lineSequence()) {
                if (raw.indexOf('\t') < 0) {
                    // One word or nothing: most lines of a table with [noWords], so none of them is split.
                    val word = raw.substringBefore('#').trim()
                    if (word.isNotEmpty() && word.indexOf(' ') < 0) noWords += casing.lower(word)
                    continue
                }
                val parts = raw.substringBefore('#').trim().split('\t').map(String::trim)
                if (parts.size !in 2..3 || parts.any { it.isEmpty() }) continue
                val right = casing.lower(parts[1])
                if (parts.size == 2) fixes[parts[0]] = right
                else after[casing.lower(parts[0])] = AfterWord(right, parts[2].split(' ').filter { it.isNotEmpty() }.toSet())
                if (right != parts[1]) capitals[right] = parts[1]
            }
            return Misspellings(fixes, afterWords = after, capitals = capitals, noWords = noWords, casing = casing)
        }
    }
}
