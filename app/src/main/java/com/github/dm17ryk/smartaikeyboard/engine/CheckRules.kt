package com.github.dm17ryk.smartaikeyboard.engine

/**
 * The code of each [RuleKind] (#126): every rule runs on one sentence of one line and gives its hits in
 * that sentence. Precision before recall: a rule stays silent wherever the text may be right as it is
 * (a number, an address, an emoticon, an abbreviation, a word doubled on purpose).
 */
object CheckRules {

    /** [start] to [end] of the sentence become [replacement]; [arg] is what the reason names ("," or "что"). */
    data class Hit(val start: Int, val end: Int, val replacement: String, val arg: String? = null)

    /** A word of the sentence: letters, digits and marks, with ' ’ or - inside it. */
    data class Token(val start: Int, val end: Int, val text: String) {
        val lower: String get() = text.lowercase()
    }

    /** Whether the field asks for capitals at the start of sentences, and the user has them on. */
    data class Options(val capitals: Boolean = true)

    fun run(rule: CheckRule, pack: RulePack, s: String, startsSentence: Boolean, options: Options): List<Hit> = when (rule.kind) {
        RuleKind.SPACE_BEFORE -> spaceBefore(s, chars(rule))
        RuleKind.SPACE_AFTER -> spaceAfter(s, chars(rule), capital = false)
        RuleKind.SPACE_AFTER_CAPITAL -> spaceAfter(s, chars(rule), capital = true)
        RuleKind.DOUBLE_SPACE -> doubleSpace(s)
        RuleKind.REPEATED_WORD -> repeatedWord(s, pack.words(rule.options["ok"]))
        RuleKind.SENTENCE_CAPITAL -> if (startsSentence && options.capitals) sentenceCapital(s) else emptyList()
        RuleKind.WORD_FORM -> wordForm(s, rule.args)
        RuleKind.COMMA_BEFORE -> commaBefore(s, rule.args, pack.words(rule.options["after"]), pack.words(rule.options["not_after"]))
        RuleKind.DASH_BETWEEN_WORDS -> dashBetweenWords(s, rule.args.firstOrNull() ?: EM_DASH)
        RuleKind.FINAL_LETTERS -> finalLetters(s, rule.args.getOrNull(0).orEmpty(), rule.args.getOrNull(1).orEmpty(), rule.options["end_skip"].orEmpty())
    }

    private fun chars(rule: CheckRule): Set<Char> = rule.args.flatMap { it.toList() }.toSet()

    // ------------------------------------------------------------------ spaces

    /**
     * "word ," → "word,": the mark follows a letter and spaces, and a space or the end follows it (not
     * ":)", ".5" or "..."). A comma or semicolon moved over the space ("word ,next") goes back after the
     * word, with the space after it, when a plain word follows ([MOVED_MARKS]).
     */
    private fun spaceBefore(s: String, marks: Set<Char>): List<Hit> = buildList {
        for (i in s.indices) {
            if (s[i] !in marks) continue
            var j = i - 1
            while (j >= 0 && s[j] == ' ') j--
            if (j == i - 1 || j < 0 || !s[j].isLetter() && !ArabicLetters.isVowelMark(s[j])) continue
            if (i + 1 >= s.length || s[i + 1].isWhitespace()) {
                add(Hit(j + 1, i + 1, s[i].toString(), s[i].toString()))
            } else if (s[i] in MOVED_MARKS && lettersAfter(s, i + 1) >= MIN_SIDE && plainRun(s, i, inside = "")) {
                add(Hit(j + 1, i + 1, "${s[i]} ", s[i].toString()))
            }
        }
    }

    /**
     * "yes,no" → "yes, no", or with [capital] "end.Next" → "end. Next": two letters at least on each side,
     * and with [capital] a small letter before the mark and a capital and a small letter after it. Not
     * in a run of characters with digits or signs of an address, a file or a code in it.
     */
    private fun spaceAfter(s: String, marks: Set<Char>, capital: Boolean): List<Hit> = buildList {
        for (i in s.indices) {
            if (s[i] !in marks || i == 0 || i + 1 >= s.length) continue
            val left = lettersBefore(s, i)
            val right = lettersAfter(s, i + 1)
            if (left < MIN_SIDE || right < MIN_SIDE) continue
            if (capital && !(s[i - 1].isLowerCase() && s[i + 1].isUpperCase() && s[i + 2].isLowerCase())) continue
            // "yes,no,maybe" is a run of words; "www.Site.com" is an address.
            if (!plainRun(s, i, inside = if (capital) "" else ",;،؛")) continue
            add(Hit(i, i + 1, "${s[i]} ", s[i].toString()))
        }
    }

    /** The letters right before [end]; the vowel marks of Arabic script on them ("شكراً") are passed over, not counted (#1292). */
    private fun lettersBefore(s: String, end: Int): Int {
        var j = end
        var letters = 0
        while (j > 0 && (s[j - 1].isLetter() || ArabicLetters.isVowelMark(s[j - 1]))) if (s[--j].isLetter()) letters++
        return letters
    }

    /** The letters from [start] on, as [lettersBefore] counts them. */
    private fun lettersAfter(s: String, start: Int): Int {
        var j = start
        var letters = 0
        while (j < s.length && (s[j].isLetter() || ArabicLetters.isVowelMark(s[j]))) if (s[j++].isLetter()) letters++
        return letters
    }

    /**
     * The run of characters around [at] up to the spaces has only letters, marks, the characters of
     * [inside], and punctuation at its end: no digit, no address or file sign.
     */
    private fun plainRun(s: String, at: Int, inside: String): Boolean {
        var a = at
        while (a > 0 && !s[a - 1].isWhitespace()) a--
        var b = at + 1
        while (b < s.length && !s[b].isWhitespace()) b++
        // Punctuation may end the run ("yes,no." and "yes,no," are runs of words).
        while (b > at + 1 && (s[b - 1] in END_PUNCTUATION || s[b - 1] in ",;:،؛" || s[b - 1] in CLOSING)) b--
        for (k in a until b) {
            if (k == at) continue
            val c = s[k]
            if (c.isLetter() || isMark(c) || c in WORD_JOINERS || c in inside) continue
            return false
        }
        return true
    }

    /** Two spaces between words, in a sentence with no longer run of them (a table or art lines up with spaces). */
    private fun doubleSpace(s: String): List<Hit> {
        if ("   " in s) return emptyList()
        return buildList {
            var i = 1
            while (i + 2 < s.length) {
                if (s[i] == ' ' && s[i + 1] == ' ' && s[i - 1].isLetterOrDigit() && s[i + 2].isLetterOrDigit()) {
                    add(Hit(i, i + 2, " "))
                    i += 2
                } else {
                    i++
                }
            }
        }
    }

    // ------------------------------------------------------------------ words

    /**
     * "the the" → "the": the same word twice with one space between, not three times ("no no no"), not a
     * number, and not a word of [ok] ("had had", "очень очень", "כן כן").
     */
    private fun repeatedWord(s: String, ok: Set<String>): List<Hit> {
        val words = tokens(s)
        return buildList {
            for (k in 1 until words.size) {
                val a = words[k - 1]
                val b = words[k]
                if (a.lower != b.lower || s.substring(a.end, b.start) != " " || !a.text.any { it.isLetter() }) continue
                if (a.lower in ok) continue
                val before = words.getOrNull(k - 2)
                val after = words.getOrNull(k + 1)
                if (before != null && before.lower == a.lower && s.substring(before.end, a.start) == " ") continue
                if (after != null && after.lower == a.lower && s.substring(b.end, after.start) == " ") continue
                add(Hit(a.end, b.end, "", b.text))
            }
        }
    }

    /**
     * A sentence that starts with a small letter: its first word gets a capital, unless it has another
     * capital ("iPhone") or a digit, or is part of an address or a file name.
     */
    private fun sentenceCapital(s: String): List<Hit> {
        var i = 0
        while (i < s.length && (s[i] in OPENING || s[i].isWhitespace())) i++
        val first = tokens(s).firstOrNull()?.takeIf { it.start == i } ?: return emptyList()
        val c = s[i]
        if (!c.isLowerCase() || c.uppercaseChar() == c) return emptyList()
        if (first.text.any { it.isUpperCase() || it.isDigit() }) return emptyList()
        // "google.com", "name@mail": the word goes on with more letters after a mark.
        val runEnd = (first.end until s.length).firstOrNull { s[it].isWhitespace() } ?: s.length
        if (s.substring(first.end, runEnd).any { it.isLetterOrDigit() || it in "@/\\_" }) return emptyList()
        return listOf(Hit(i, i + 1, c.uppercase()))
    }

    /** `i=I`: the word alone (not "i.e.", "(i)", "i)", "x-i"); ' and ’ both stand for the apostrophe. */
    private fun wordForm(s: String, pairs: List<String>): List<Hit> {
        val forms = pairs.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        return buildList {
            for (t in tokens(s)) {
                val key = t.text.replace('’', '\'')
                val to = forms[key] ?: continue
                val before = s.getOrNull(t.start - 1)
                val after = s.getOrNull(t.end)
                if (before != null && !before.isWhitespace() && before !in QUOTES_OPEN) continue
                if (after != null && !after.isWhitespace() && after !in ",.!?;:،؛؟۔" && after !in QUOTES_CLOSE) continue
                // "i.e.": a period with a letter right after it.
                if (after == '.' && s.getOrNull(t.end + 1)?.isLetter() == true) continue
                val written = if ('’' in t.text) to.replace('\'', '’') else to
                if (written != t.text) add(Hit(t.start, t.end, written, written))
            }
        }
    }

    /**
     * A comma before a conjunction ([phrases]; words of one joined by `_`): only between two words with
     * nothing but spaces before it, after a word of [after] when that is given, never after one of
     * [notAfter], and with a word right after it, so the clause goes on. Not at the start of the
     * sentence, not where a comma or another mark already is, not in a word with a hyphen ("что-то"),
     * not a word with a capital.
     */
    private fun commaBefore(s: String, phrases: List<String>, after: Set<String>, notAfter: Set<String>): List<Hit> {
        val words = tokens(s)
        val wanted = phrases.map { it.lowercase().split('_') }
        return buildList {
            for (k in 1 until words.size) {
                val prev = words[k - 1]
                val gap = s.substring(prev.end, words[k].start)
                if (gap.isEmpty() || gap.any { it != ' ' } || !prev.text.last().isLetter()) continue
                if (prev.lower in notAfter || (after.isNotEmpty() && prev.lower !in after)) continue
                val phrase = wanted.firstOrNull { p -> matches(s, words, k, p) } ?: continue
                // Inside a sentence the conjunction is written small; "витамин А" is a letter, not "а".
                if (words[k].text.any { it.isUpperCase() }) continue
                val next = words.getOrNull(k + phrase.size) ?: continue
                val last = words[k + phrase.size - 1]
                val tail = s.substring(last.end, next.start)
                if (tail.isEmpty() || tail.any { it != ' ' }) continue
                add(Hit(prev.end, words[k].start, ", ", words.subList(k, k + phrase.size).joinToString(" ") { it.text }))
            }
        }
    }

    /** Whether [words] from [k] on are [phrase], one space between each two. */
    private fun matches(s: String, words: List<Token>, k: Int, phrase: List<String>): Boolean {
        if (k + phrase.size > words.size) return false
        for (n in phrase.indices) {
            if (words[k + n].lower != phrase[n]) return false
            if (n > 0 && s.substring(words[k + n - 1].end, words[k + n].start) != " ") return false
        }
        return true
    }

    /** "слово - слово" → "слово — слово": a lone hyphen with one space on each side, letters beyond. */
    private fun dashBetweenWords(s: String, dash: String): List<Hit> = buildList {
        for (i in 2 until s.length - 2) {
            if (s[i] == '-' && s[i - 1] == ' ' && s[i + 1] == ' ' && s[i - 2].isLetter() && s[i + 2].isLetter()) {
                add(Hit(i, i + 1, dash))
            }
        }
    }

    // ------------------------------------------------------------------ Hebrew final letters

    /**
     * [finals] are the final letters, [regular] their regular forms in the same order. In a word of two
     * letters or more, a final letter before another letter becomes regular, and a regular one at the
     * end becomes final, except those of [endSkip] (פ at the end is the sound p in a borrowed word:
     * "פיליפ"). A word that goes on after a geresh (צ׳, "וכו'") or a gershayim with a letter after it (an
     * abbreviation, "מנכ״ל") is left alone at that end, and so is a word joined to Latin letters or digits.
     */
    private fun finalLetters(s: String, finals: String, regular: String, endSkip: String): List<Hit> {
        if (finals.length != regular.length || finals.isEmpty()) return emptyList()
        return buildList {
            var i = 0
            while (i < s.length) {
                if (!isHebrewLetter(s[i])) { i++; continue }
                val start = i
                while (i < s.length && (isHebrewLetter(s[i]) || isMark(s[i]))) i++
                val end = i
                val mixed = (start > 0 && s[start - 1].isLetterOrDigit()) || (end < s.length && s[end].isLetterOrDigit())
                val letters = (start until end).filter { isHebrewLetter(s[it]) }
                if (mixed || letters.size < 2) continue
                for (at in letters.dropLast(1)) {
                    val f = finals.indexOf(s[at])
                    if (f >= 0) add(Hit(at, at + 1, regular[f].toString(), FINAL_INSIDE))
                }
                val last = letters.last()
                val r = regular.indexOf(s[last])
                if (r < 0 || s[last] in endSkip || wordGoesOn(s, end)) continue
                add(Hit(last, last + 1, finals[r].toString(), FINAL_AT_END))
            }
        }
    }

    /** A geresh, or a gershayim or quote with a letter right after it, at [end]: the word goes on there. */
    private fun wordGoesOn(s: String, end: Int): Boolean {
        val c = s.getOrNull(end) ?: return false
        if (c == '\'' || c == GERESH) return true
        return (c == '"' || c == GERSHAYIM) && s.getOrNull(end + 1)?.let(::isHebrewLetter) == true
    }

    private fun isHebrewLetter(c: Char) = c in 'א'..'ת'

    // ------------------------------------------------------------------ words of a sentence

    fun isMark(c: Char): Boolean {
        val type = Character.getType(c)
        return type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || isMark(c)

    /** The words of [s]: runs of letters, digits and marks, with ' ’ or - between two of them inside. */
    fun tokens(s: String): List<Token> = buildList {
        var i = 0
        while (i < s.length) {
            if (!isWordChar(s[i])) { i++; continue }
            var j = i
            while (j < s.length) {
                when {
                    isWordChar(s[j]) -> j++
                    s[j] in WORD_JOINERS && j + 1 < s.length && isWordChar(s[j + 1]) -> j++
                    else -> break
                }
            }
            add(Token(i, j, s.substring(i, j)))
            i = j
        }
    }

    /** The [Hit.arg] of a final letter inside a word, and of a regular one at its end. */
    const val FINAL_INSIDE = "inside"
    const val FINAL_AT_END = "end"
    private const val MIN_SIDE = 2
    /** Marks that go back after the word when typed after the space ("word ,next"); not "." (".com", ".5"). */
    private const val MOVED_MARKS = ",;،؛"
    const val EM_DASH = "—"
    private const val GERESH = '׳'
    private const val GERSHAYIM = '״'
    /** Between two word characters, a word goes on over these: the geresh too, "צ׳יפס" is one word as "צ'יפס" is (#761). */
    private const val WORD_JOINERS = "'’-$GERESH"
    const val END_PUNCTUATION = ".!?…؟۔"
    /** Quotes and brackets that may open a sentence. */
    const val OPENING = "\"'«„“‘([¿¡—-"
    const val CLOSING = "\"'»”’)]"
    private const val QUOTES_OPEN = "\"«„“"
    private const val QUOTES_CLOSE = "\"»”"
}
