package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.layout.Accents
import com.github.dm17ryk.smartaikeyboard.layout.KeySpec
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import java.text.Normalizer

/** One letter page for several languages of one alphabet (#981): the letters of the others on its long presses. */
internal object SharedPage {

    /** What a language brings to another one's page: its own [page], and its manifest's long-press letters. */
    class Letters(val page: KeyboardSpec, val longPress: Map<String, String>)

    /** Whether [a] and [b] have the same letters on the same keys, so one page can stand for both. */
    fun sameKeys(a: KeyboardSpec, b: KeyboardSpec): Boolean = a.cased == b.cased && labels(a) == labels(b)

    private fun labels(page: KeyboardSpec) = page.letterRows.map { row -> row.keys.map { it.label } }

    /**
     * [page] with the letters of [others] on its long presses, after what is there already, in the order of
     * [others]. A letter that this page has, on a key or a long press, is not added. The first option of a key,
     * which its corner shows, stays.
     */
    fun withLettersOf(page: KeyboardSpec, others: List<Letters>): KeyboardSpec {
        val rows = page.letterRows
        val keys = rows.flatMap { row -> row.keys.map { it.label } }.toSet()
        val here = rows.flatMap { row -> row.keys.flatMap { listOf(it.label) + it.options } }.mapTo(HashSet(), ::composed)
        val more = HashMap<String, MutableList<String>>()
        for (other in others) {
            fun add(key: String, letters: List<String>) {
                val home = home(key, keys, page, other.page) ?: return
                for (letter in letters) if (here.add(composed(letter))) {
                    // The keyboard offers the accents too: the letter goes where they have it, so it is not on two keys.
                    more.getOrPut(Accents.keyOf(composed(letter))?.takeIf { it in keys } ?: home) { ArrayList() } += letter
                }
            }
            fun own(key: String) = KeySpec.parseOptions(other.longPress[key])
            // Those without a mark first: "і" comes before "ї".
            val theirs = other.page.letterRows.flatMap { it.keys }.filter { isLetter(it.label) }.sortedBy { unmarked(it.label) != it.label }
            for (key in theirs) add(key.label, listOf(key.label) + own(key.label) + key.options.filter(::isLetter))
            for (key in other.longPress.keys - theirs.map { it.label }.toSet()) add(key, own(key))
        }
        if (more.isEmpty()) return page
        val first = page.rows.size - rows.size
        return page.copy(rows = page.rows.mapIndexed { r, row ->
            if (r < first) row else row.copy(keys = row.keys.map { key ->
                // The space at the end keeps one option of two characters one option (KeySpec.parseOptions).
                more[key.label]?.let { key.copy(longPress = (key.options + it).joinToString(" ", postfix = " ")) } ?: key
            })
        })
    }

    /**
     * The key of [page] that takes the letters which [key] has on the page [of] another language: the same letter;
     * else the key whose accents have it ("і" on "и"); else that of the letter without its mark; else the letter key
     * at the same place. Null when [key] is on neither page.
     */
    private fun home(key: String, keys: Set<String>, page: KeyboardSpec, of: KeyboardSpec): String? {
        if (key in keys) return key
        Accents.keyOf(composed(key))?.takeIf { it in keys }?.let { return it }
        unmarked(key).takeIf { it != key }?.let { home(it, keys, page, of) }?.let { return it }
        val row = of.letterRows.indexOfFirst { row -> row.keys.any { it.label == key } }
        if (row < 0) return null
        val column = of.letterRows[row].keys.indexOfFirst { it.label == key }
        val there = page.letterRows.let { it.getOrNull(row) ?: it.last() }.keys
        return (there.take(column + 1).lastOrNull { isLetter(it.label) } ?: there.firstOrNull { isLetter(it.label) })?.label
    }

    /** A letter with its marks, however it is written: "ñ", "ɛ̀". */
    private fun isLetter(text: String): Boolean = text.isNotEmpty() && Character.isLetter(text.codePointAt(0)) &&
        text.codePoints().allMatch { Character.isLetter(it) || Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

    /** "ñ" without its mark: "n". */
    private fun unmarked(letter: String): String =
        Normalizer.normalize(letter, Normalizer.Form.NFD).let { it.substring(0, it.offsetByCodePoints(0, 1)) }

    /** "ñ" as one character or as two is one letter. */
    private fun composed(letter: String): String = Normalizer.normalize(letter, Normalizer.Form.NFC)
}
