package com.github.dm17ryk.smartaikeyboard.engine

/**
 * What the dictionary says of a word when the names the user writes with a capital are judged (#679): the one
 * rule of the keyboard ([Corrector.isOrdinaryWord]) and of the Learned words page (#811), kept in one place so
 * that the page lists what the keyboard offers and nothing else.
 */
class NameRules(private val lexicon: Lexicon, private val properNouns: ProperNouns, private val casing: Casing = Casing.PLAIN) {

    /**
     * Whether the dictionary has [word] as an ordinary word, not only as a name: "will" and "rose" are, "Anna"
     * is not. The user's own counts say nothing of it.
     */
    fun isOrdinaryWord(word: String): Boolean = lexicon.contains(casing.lower(word)) && !properNouns.isName(word)

    /**
     * Whether [word] (any case) is a name the list keeps only where the user typed its capital by hand
     * ([ProperNouns.isCapitalOnly], #743): never a word learned by use, nor part of a merge then.
     */
    fun isCapitalOnly(word: String): Boolean = properNouns.isCapitalOnly(word)
}
