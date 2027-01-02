package com.github.dm17ryk.smartaikeyboard.layout

import com.github.dm17ryk.smartaikeyboard.engine.ArabicLetters
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * What the pages of Arabic, Persian and Urdu have around the letters (#1291): the comma and the period key, the Persian
 * half-space, and the marks and digits of the 123 page. Every other language has none of it ([of] gives null) and keeps
 * the keys of special_comma.xml, special_dot.xml and digits.xml.
 */
class ScriptMarks private constructor(
    /** The key left of the space bar. */
    val comma: KeySpec,
    /** The key right of it. */
    val period: KeySpec,
    /** Whether the half-space ([HALF_SPACE]) has a key of its own beside the space bar. */
    val halfSpace: Boolean = false,
) {
    companion object {
        /** The zero-width non-joiner: the letters beside it do not join, and the word goes on. */
        const val HALF_SPACE = "\u200C"

        private val COMMA = KeySpec("،", "، ؛ ؟ , ; ? ! : ' \" - / @ # 😊", hint = false)
        private val ARABIC = ScriptMarks(COMMA, KeySpec(".", "؟ ! ، … : ؛ ? ' \" « » - @ # & ٪ ( )"))
        private val PERSIAN = ScriptMarks(COMMA, ARABIC.period, halfSpace = true)
        private val URDU = ScriptMarks(COMMA, KeySpec("۔", "؟ . ! ، … : ؛ ? ' \" « » - @ # & ٪ ( )"))

        /** Those of the language [lang], an id as the packs have it ("fa", "pt-BR"); null for one that has none. */
        fun of(lang: String): ScriptMarks? = when (lang.substringBefore('-')) {
            "ar" -> ARABIC
            "fa" -> PERSIAN
            "ur" -> URDU
            else -> null
        }

        /** The marks of the 123 page that this script writes otherwise. */
        private val MARKS = mapOf("?" to "؟", ";" to "؛", "%" to "٪")

        /**
         * The 123 page [page] as the language of the letter page [letters] has it: its marks, and its digits, which are those
         * of the digit row of [letters], the other set first on the long press. The very same page for a language without [of].
         */
        fun applyTo(page: KeyboardSpec, letters: KeyboardSpec): KeyboardSpec {
            if (of(letters.lang) == null) return page
            val digits = letters.rows.first().keys.mapNotNull { key -> valueOf(key.label)?.let { it to key } }.toMap()
            return page.copy(rows = page.rows.map { row -> row.copy(keys = row.keys.map { key -> localized(key, digits) }) })
        }

        private fun localized(key: KeySpec, digits: Map<Int, KeySpec>): KeySpec {
            val mark = MARKS[key.label]
            val digit = valueOf(key.label)?.let(digits::get)
            val first = when {
                mark != null -> listOf(mark, key.label)
                digit != null -> listOf(digit.label) + digit.options.filter { valueOf(it) != null }
                else -> return key
            }
            return key.copy(label = first.first(), longPress = (first + key.options).distinct().joinToString(" "))
        }

        /**
         * The digit that the phone's own Arabic counts from, when one of its languages ([phoneLocales]) is Arabic of a country:
         * Morocco or the Emirates write 0 to 9, Egypt ٠ to ٩. Null when there is none: the page then stays as its file has it.
         */
        fun phoneZero(phoneLocales: List<Locale>): Char? =
            phoneLocales.firstOrNull { it.language == "ar" && it.country.isNotEmpty() }?.let { DecimalFormatSymbols.getInstance(it).zeroDigit }

        /** The Arabic [page] with the digits from [zero] ([phoneZero]) first, the others on the long press; any other page as it is. */
        fun withDigitsFrom(zero: Char?, page: KeyboardSpec): KeyboardSpec {
            if (zero == null || of(page.lang) !== ARABIC) return page
            val digits = page.rows.first().keys.map { key ->
                val own = valueOf(key.label)?.let { (zero + it).toString() }
                if (own == null || own == key.label || own !in key.options) key
                else key.copy(label = own, longPress = (listOf(own) + key.options).distinct().joinToString(" "))
            }
            return page.copy(rows = listOf(RowSpec(digits)) + page.rows.drop(1))
        }

        /** The value of [text] when it is one digit of any set that counts like 0 to 9; null for "½", "①" and everything else. */
        private fun valueOf(text: String): Int? =
            text.singleOrNull()?.takeIf(Char::isDigit)?.let { Character.digit(it, 10) }?.takeIf { it >= 0 }

        /** How [alt], one option of a long press, is shown: a vowel mark alone stands on a stroke, or it could not be seen. */
        fun shown(alt: String): String =
            if (alt.length == 1 && (ArabicLetters.isVowelMark(alt[0]) || alt[0] == HAMZA_ABOVE)) "${ArabicLetters.TATWEEL}$alt" else alt

        private const val HAMZA_ABOVE = '\u0654'
    }
}
