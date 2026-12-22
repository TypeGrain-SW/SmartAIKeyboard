package com.github.dm17ryk.smartaikeyboard.engine

/**
 * A word the user deleted, and what of the learned data holds it (Dmitry on #644: a deleted word is
 * deleted everywhere). Words compare as the Never suggest words do ([BlockedWords.key]): in any case,
 * "ё" as "е", one kind of apostrophe, so "Ещё" deletes "ещё" and "еще" alike. A phrase holds the word
 * only as a whole word ([BlockedWords.hits]): deleting "то" leaves "кто-то" and "потом". The personal
 * model ([PersonalModel.forgetWord]) and the personal store (#719) use the same rules, so memory and
 * disk forget the same entries.
 */
class ForgottenWord(word: String) {
    private val key = BlockedWords.key(word)
    private val asList = BlockedWords.of(listOf(word))

    /** Whether [other] is the word. */
    fun isWord(other: String): Boolean = key.isNotEmpty() && BlockedWords.key(other) == key

    /** Whether the key [key] of a pair or a fix ("previous\tword", "typed\tintended") has the word on either side. */
    fun inKey(key: String): Boolean = key.split('\t').any(::isWord)

    /** Whether [phrase] holds the word as a whole word. */
    fun inPhrase(phrase: String): Boolean = asList.hits(phrase)
}
