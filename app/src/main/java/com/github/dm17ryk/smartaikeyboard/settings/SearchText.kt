package com.github.dm17ryk.smartaikeyboard.settings

import java.text.Normalizer
import java.util.Locale

// How the settings search (#60) compares words: no dictionary, only the letters themselves.

/** [text] as it is compared: small letters, no accents or vowel points (`ё` is `е`), a Hebrew final letter as its usual form. */
internal fun foldForSearch(text: String): String = buildString {
    for (c in Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)) {
        if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) append(HEBREW_FINALS[c] ?: c)
    }
}

/** The words of [text], folded. A word of parts ("one-handed", "Wi-Fi") gives its parts and all of them in one ("wifi"). */
internal fun searchWords(text: String): List<String> = WORD.findAll(foldForSearch(text)).flatMap { m ->
    val parts = m.value.split(*JOINERS)
    if (parts.size > 1) parts + parts.joinToString("") else parts
}.toList()

/** The words typed that a setting must have: a short one ("in", "на") does not count beside a longer one. */
internal fun typedWords(typed: String): List<String> {
    val words = WORD.findAll(foldForSearch(typed)).flatMap { it.value.split(*JOINERS) }.filter { it.isNotEmpty() }.toList()
    return words.filter { it.length > 2 }.ifEmpty { words }
}

/** How well the typed word [typed] finds [word], both folded: 0 not at all. [slips]: one wrong, missing, extra or swapped letter is let pass. */
internal fun wordFit(typed: String, word: String, slips: Boolean = false): Int = when {
    word == typed -> 4
    word.startsWith(typed) -> 3
    sameStem(typed, word) || withoutHebrewPrefix(word).let { it != word && it.startsWith(typed) } ||
        withoutHebrewPrefix(typed).let { it != typed && word.startsWith(it) } -> 2
    slips && typed.length >= SLIP_FROM && (typed.length - 1..typed.length + 1).any { it <= word.length && oneSlip(typed, word.substring(0, it)) } -> 1
    else -> 0
}

/** Two forms of one word ("вибрацию" and "вибрация", "keys" and "key"): they part only at their ends. */
private fun sameStem(typed: String, word: String): Boolean {
    val ending = when {
        typed.length < 4 -> return false
        typed.length < 6 -> 1
        typed.length < 7 -> 2
        else -> 3
    }
    val common = typed.commonPrefixWith(word).length
    return common >= typed.length - ending && word.length - common <= ending
}

/** [word] without the letter Hebrew writes joined to its front ("the", "and", "in", "to"...). */
private fun withoutHebrewPrefix(word: String): String = if (word.length >= 4 && word[0] in HEBREW_PREFIXES) word.substring(1) else word

/** Whether [a] becomes [b] with one letter changed, added, left out or swapped with the next. */
private fun oneSlip(a: String, b: String): Boolean {
    val start = a.commonPrefixWith(b).length
    val restA = a.substring(start)
    val restB = b.substring(start)
    return when {
        a.length == b.length -> restA.drop(1) == restB.drop(1) ||
            (restA.length > 1 && restA[0] == restB[1] && restA[1] == restB[0] && restA.drop(2) == restB.drop(2))
        a.length > b.length -> restA.drop(1) == restB
        else -> restA == restB.drop(1)
    }
}

private const val SLIP_FROM = 5
private const val HEBREW_PREFIXES = "הובלמשכ"
private val HEBREW_FINALS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')
private val JOINERS = charArrayOf('-', '\'', '’', '־')
private val WORD = Regex("""[\p{L}\p{N}]+(?:[-'’־][\p{L}\p{N}]+)*""")
