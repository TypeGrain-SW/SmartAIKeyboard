package com.github.dm17ryk.smartaikeyboard.voice.own

/** The user's own words as hints for the search of a model that writes words in pieces (#998). */
internal object HintWords {
    /** With more words the search gets slower and finds words nobody said; measured with 212. */
    const val MOST = 200
    private const val LONGEST = 40
    private const val WORD_START = "\u2581"

    /**
     * The words of [words] that can be written with [pieces]. The others must not reach the library: one
     * of them makes it drop all hints, and it writes them into the phone's log.
     */
    fun usable(words: List<String>, pieces: Set<String>): List<String> = words.asSequence()
        .map { it.trim() }
        .filter { word ->
            word.length in 2..LONGEST && word.all { it.isLetter() && it.toString() in pieces } &&
                (WORD_START in pieces || WORD_START + word.first() in pieces)
        }
        .distinct().take(MOST).toList()

    /** The pieces in a model's list: one a line, then a space or a tab and its number. */
    fun pieces(lines: Sequence<String>): Set<String> =
        lines.map { it.substringBefore('\t').substringBefore(' ') }.filter { it.isNotEmpty() }.toSet()
}

/**
 * Puts the user's own Russian words right after recognition (#998), for GigaAM, which takes no hints: a word
 * that no dictionary knows and that sounds like one of the user's words is that word ("Качама" is "Кочамо").
 *
 * On 150 sentences with 116 names it found 108 instead of 98 and put none where it was not said. Words that
 * only nearly sound alike are left: that found two more and put wrong ones in. Other letters than Russian
 * ones are left too: it was measured for Russian only.
 */
internal class SoundAlikes(private val hints: Hints) {
    private val own = hints.words.map { it.trim() }.filter { RUSSIAN.matches(it) }.distinctBy(::plain)
    private val ownPlain = own.mapTo(HashSet(), ::plain)

    /** By sound; words that sound the same are left out, as nobody can tell which was meant. */
    private val bySound = own.groupBy { sound(plain(it)) }.filterValues { it.size == 1 }.mapValues { it.value.first() }

    fun fix(text: String): String = if (bySound.isEmpty()) text else RUSSIAN.replace(text) { fixWord(it.value) }

    private fun fixWord(word: String): String {
        val plain = plain(word)
        if (plain.length < SHORTEST || plain in ownPlain) return word
        val found = bySound[sound(plain)] ?: return word
        if (hints.isWord(word.lowercase()) || hints.isWord(plain)) return word
        return if (word.first().isUpperCase()) found.replaceFirstChar { it.uppercaseChar() } else found
    }

    companion object {
        private val RUSSIAN = Regex("[а-яёА-ЯЁ]+")
        private const val SHORTEST = 4
        private const val VOICED = "бвгджз"
        private const val VOICELESS = "пфктшс"
        private val DOUBLE = Regex("(.)\\1")
        private val ALIKE = listOf(
            "тс" to "ц", "дс" to "ц", "э" to "е", "ы" to "и", "й" to "и", "о" to "а", "я" to "а", "ю" to "у", "ь" to "", "ъ" to "",
        )

        private fun plain(word: String) = word.lowercase().replace('ё', 'е')

        /** One spelling for all that sound alike: unstressed vowels, voiced and voiceless, double letters. */
        internal fun sound(plain: String): String {
            val single = DOUBLE.replace(plain) { it.groupValues[1] }
            val alike = ALIKE.fold(single) { word, (from, to) -> word.replace(from, to) }
            return String(CharArray(alike.length) { i ->
                val at = VOICED.indexOf(alike[i])
                if (at < 0) alike[i] else VOICELESS[at]
            })
        }
    }
}
