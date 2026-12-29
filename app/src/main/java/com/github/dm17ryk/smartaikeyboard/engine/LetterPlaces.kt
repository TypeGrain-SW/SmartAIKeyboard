package com.github.dm17ryk.smartaikeyboard.engine

/**
 * Where the letters of one language's page lie on a computer keyboard: the row and the key from the left.
 * People who learned to type there by place type "ghbdtn" for "привет" with the wrong page on the screen
 * (#908). Taken from the page itself ([of]), so another layout or a language pack needs no table.
 */
class LetterPlaces private constructor(private val places: Map<Char, Int>) {
    private val letters: Map<Int, Char> = places.entries.associate { (letter, place) -> place to letter }

    /** The lower-case [word] of this page with the letters of [other] at the same places; null when a letter has none there. */
    fun retype(word: String, other: LetterPlaces): String? {
        val out = StringBuilder(word.length)
        for (c in word) out.append(other.letters[places[c] ?: return null] ?: return null)
        return out.toString()
    }

    companion object {
        /** The place of the first letter of the first row, where a computer has marks before it: Hebrew's "/" and "'" on Q and W. */
        private val FIRST_KEY = mapOf("he" to 2)
        private const val ROW = 100
        private const val LATIN_MIDDLE_ROW = 9

        /** The places of language [lang]'s letter page with these key [rows] (labels); a row without letters does not count. */
        fun of(lang: String, rows: List<List<String>>): LetterPlaces {
            val places = HashMap<Char, Int>()
            rows.filter { row -> row.any(::isLetter) }.forEachIndexed { r, row ->
                val first = if (r == 0) FIRST_KEY[lang] ?: 0 else 0
                row.forEachIndexed { i, key -> if (isLetter(key)) places[key[0].lowercaseChar()] = r * ROW + first + i }
                // The apostrophe is two keys after L there, where Russian has "э": "вщтэе" is "don't".
                if (r == 1 && row.size == LATIN_MIDDLE_ROW && row.all { it.length == 1 && it[0].lowercaseChar() in 'a'..'z' }) {
                    places['\''] = r * ROW + LATIN_MIDDLE_ROW + 1
                }
            }
            return LetterPlaces(places)
        }

        private fun isLetter(key: String) = key.length == 1 && key[0].isLetter()
    }
}
