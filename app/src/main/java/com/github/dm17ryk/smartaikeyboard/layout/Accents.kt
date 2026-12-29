package com.github.dm17ryk.smartaikeyboard.layout

/**
 * Accented and related letters offered on a long press of a letter key, after the symbol shown in
 * its corner:
 * - Latin: the accented letters of the common European languages.
 * - Cyrillic: the vowel with a stress mark, then the letters of other Cyrillic languages
 *   (Ukrainian, Belarusian, Kazakh, Serbian, Macedonian, Tatar, Tajik).
 * - Hebrew: the final form, the letter with geresh (foreign sounds), with dagesh or the dots of
 *   shin, and the Yiddish letters.
 */
object Accents {
    /** Combining acute accent: the stress mark of Russian dictionaries and texts for learners. */
    private const val STRESS = "́"
    private const val GERESH = "׳"
    private const val DAGESH = "ּ"

    private val LATIN: Map<String, String> = mapOf(
        "a" to "à á â ä æ ã å ā ą",
        "c" to "ç ć č ĉ",
        "d" to "ď đ ð",
        "e" to "è é ê ë ē ė ę ě",
        "g" to "ğ ǧ ĝ ġ ǵ",
        "h" to "ĥ ħ",
        "i" to "ì í î ï ī į ı",
        "j" to "ĵ ȷ",
        "k" to "ķ",
        "l" to "ł ľ ļ ĺ",
        "n" to "ñ ń ň ņ",
        "o" to "ò ó ô ö õ ø ō œ ő",
        "r" to "ř ŕ",
        "s" to "ß ś š ş ș",
        "t" to "ť ţ ț þ",
        "u" to "ù ú û ü ū ů ű ų",
        "w" to "ŵ",
        "y" to "ý ÿ ŷ",
        "z" to "ž ź ż",
    )

    /** Letters of other Cyrillic languages, by the Russian key they look or sound like. */
    private val CYRILLIC: Map<String, String> = mapOf(
        "а" to "ә ӑ",
        "г" to "ґ ғ ѓ",
        "д" to "ђ",
        "е" to "ё є ӗ",
        "ж" to "җ",
        "з" to "ѕ ҙ",
        "и" to "і ї ӣ",
        "й" to "ј",
        "к" to "қ ќ ҡ",
        "л" to "љ",
        "н" to "ң њ",
        "о" to "ө",
        "с" to "ҫ",
        "у" to "ў ү ұ ӯ",
        "х" to "һ ҳ",
        "ч" to "ҷ ћ џ",
    )

    private const val STRESSED_VOWELS = "аеиоуыэюя"

    private val HEBREW: Map<String, String> = mapOf(
        "ב" to "ב$DAGESH",
        "ג" to "ג$GERESH",
        "ה" to "ה$DAGESH",
        "ו" to "ו$DAGESH װ ױ",
        "ז" to "ז$GERESH",
        "י" to "ײ ײַ",
        "כ" to "ך כ$DAGESH",
        "מ" to "ם",
        "נ" to "ן",
        "פ" to "ף פ$DAGESH",
        "צ" to "ץ צ$GERESH",
        "ש" to "שׁ שׂ",
        "ת" to "ת$GERESH",
    )

    private val TABLE: Map<String, List<String>> = buildMap {
        for ((k, v) in LATIN + CYRILLIC + HEBREW) put(k, v.split(' '))
        // The stressed vowel comes first: in Russian it is the variant used most.
        for (c in STRESSED_VOWELS) {
            val letter = c.toString()
            put(letter, listOf(letter + STRESS) + get(letter).orEmpty())
        }
    }

    /** The variants of [letter] (any case), or none. */
    fun of(letter: String): List<String> = TABLE[letter.lowercase()].orEmpty()

    private val KEYS: Map<String, String> = buildMap { for ((key, letters) in TABLE) for (letter in letters) put(letter, key) }

    /** The key that has [letter] among its variants ([of]): "і" is on "и"; null for a letter of no key. */
    fun keyOf(letter: String): String? = KEYS[letter]

    /** A mark drawn on the letter before it: the stress mark, dagesh, the dots of shin. */
    fun isCombiningMark(c: Char): Boolean = when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }
}
