package com.github.dm17ryk.smartaikeyboard.voice.own

/**
 * Puts the user's own Russian words right after recognition (#998), for GigaAM, which takes no hints: a word
 * that no dictionary knows and that sounds like one of the user's words is that word ("Качама" is "Кочамо").
 *
 * On 150 sentences with 116 names it found 108 instead of 98 and put none where it was not said. Words that
 * only nearly sound alike are left: that found two more and put wrong ones in. Other letters than Russian
 * ones are left too: it was measured for Russian only.
 */
internal class SoundAlikes(private val hints: Hints) {
    private val own = hints.learned.map { it.trim() }.filter { RUSSIAN.matches(it) }.distinctBy(::plain)
    private val ownPlain = own.mapTo(HashSet(), ::plain)

    private val bySound = own.groupBy { sound(plain(it)) }

    fun fix(text: String): String = if (bySound.isEmpty()) text else RUSSIAN.replace(text) { fixWord(it.value) }

    private fun fixWord(word: String): String {
        val plain = plain(word)
        if (plain.length < SHORTEST || plain in ownPlain) return word
        // None for words that sound the same, as nobody can tell which was meant. A blocked one is never put in (#1222).
        val found = bySound[sound(plain)]?.filterNot(hints::isBlocked)?.singleOrNull() ?: return word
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
