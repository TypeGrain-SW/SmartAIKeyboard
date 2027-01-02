package com.github.dm17ryk.smartaikeyboard.voice

import android.text.InputType
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.ime.sentenceStartsAfter

/**
 * How a dictated segment is written into the text around the cursor (#947): the spaces around it, its
 * capitals and its final period. Pure. The words themselves are never changed: what the recognizer heard
 * is no key slip (#53), and nothing here asks the corrector for one.
 *
 * What the recognizer did already stays: its marks, its capitals inside a sentence and its names.
 */
object DictatedText {
    /** What the language's dictionary knows of a word; [NONE] while it is not loaded. */
    interface Words {
        /** [word] as the name it is, after the word [previous] ("anna" -> "Anna"); null when it is none, or stays as it is. */
        fun name(word: String, previous: String?): String?

        /** [word] (in lower case) is an ordinary word, not only a name. */
        fun ordinary(word: String): Boolean

        object NONE : Words {
            override fun name(word: String, previous: String?): String? = null
            override fun ordinary(word: String) = false
        }
    }

    /** The field's wishes. */
    data class Field(
        /** The `TYPE_TEXT_FLAG_CAP_*` flags in force; 0: no capitals are put in or taken away. */
        val caps: Int,
        /** An ordinary text field; false for an address, a link or a number: only the spaces between words are seen to. */
        val prose: Boolean = true,
        /** Nouns are written with a capital in the language: a capital inside a sentence is never taken away. */
        val nounCapitals: Boolean = false,
        /** The capitals of the language that was spoken: Turkish "istanbul" is "İstanbul" (#1110). */
        val casing: Casing = Casing.PLAIN,
    )

    /**
     * [segment] as it goes in between [before] and [after], the text around the cursor or the selection it
     * replaces. [whole]: [before] reaches the start of the field. Empty when there is nothing to put in.
     */
    fun fit(segment: String, before: String, whole: Boolean, after: String, field: Field, words: Words = Words.NONE): String {
        var text = segment.trim().replace(SPACES, " ")
        if (text.isEmpty()) return ""
        val lead = if (spaceBetween(before, text)) " " else ""
        if (field.prose) {
            text = withoutPeriod(text, after)
            if (text.isEmpty()) return ""
            if (field.caps and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) text = field.casing.upper(text)
            else {
                text = withNames(text, lastWord(before), field, words)
                text = withCapitals(text, before + lead, whole, field, words)
            }
        }
        val tail = if (spaceBetween(before + lead + text, after)) " " else ""
        return lead + text + tail
    }

    /** A space belongs between [left] and [right], where one of the two is the dictated text. */
    private fun spaceBetween(left: String, right: String): Boolean {
        val l = left.lastOrNull() ?: return false
        val r = right.firstOrNull() ?: return false
        if (l.isWhitespace() || r.isWhitespace()) return false
        if (r in NO_SPACE_BEFORE || l in NO_SPACE_AFTER) return false
        if (l == '"' && opens(left)) return false
        // Right of the cursor a straight quote most likely closes what is open before the text.
        if (r == '"' && left.length > 1 && left.count { it == '"' } % 2 == 1) return false
        return !(joins(l) && joins(r)) && !(joins(l) && !r.isLetterOrDigit()) && !(joins(r) && !l.isLetterOrDigit())
    }

    /** The straight quote at the end of [text] opens a quotation: an odd one in its line. */
    private fun opens(text: String): Boolean = text.substringAfterLast('\n').count { it == '"' } % 2 == 1

    /** Letters of a script that is written without spaces between words. */
    private fun joins(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR -> true
        else -> c in "。、，！？：；「」『』（）"
    }

    /** The period a recognizer ends every utterance with goes when the sentence goes on [after] it, or has its own mark there. */
    private fun withoutPeriod(text: String, after: String): String {
        if (!text.endsWith('.') || text.endsWith("..")) return text
        val next = after.substringBefore('\n').firstOrNull { !it.isWhitespace() } ?: return text
        // "5 p.m." and the like keep the period of the short form.
        if (text.dropLast(1).substringAfterLast(' ').contains('.')) return text
        return if (next.isLowerCase() || next in ".,;:!?…،؛؟۔") text.dropLast(1) else text
    }

    private fun withNames(text: String, wordBefore: String?, field: Field, words: Words): String {
        val out = StringBuilder(text)
        var previous = wordBefore
        for (m in WORD.findAll(text)) {
            val name = words.name(m.value, previous)?.takeIf { field.casing.same(it, m.value) && it.length == m.value.length }
            if (name != null) out.replace(m.range.first, m.range.last + 1, name)
            // After a mark no word is the cue of a name.
            previous = m.value.takeIf { text.getOrNull(m.range.last + 1) == ' ' }
        }
        return out.toString()
    }

    private fun withCapitals(text: String, before: String, whole: Boolean, field: Field, words: Words): String {
        if (field.caps == 0) return text
        if (field.caps and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0) {
            return WORD.replace(text) { it.value.replaceFirstChar(field.casing::title) }
        }
        val first = WORD.find(text) ?: return text
        val lead = text.substring(0, first.range.first)
        if (lead.any(Char::isDigit)) return text // "5 apples": the sentence has begun
        val starts = sentenceStartsAfter(before + lead, whole) ?: return text
        val word = first.value
        val written = when {
            starts -> word.replaceFirstChar(field.casing::title)
            // Every utterance starts with a capital, also one that goes on in the middle of a sentence.
            lowers(word, lastWord(before + lead), field, words) -> word.replaceFirstChar { field.casing.small(it) }
            else -> return text
        }
        return text.replaceRange(first.range, written)
    }

    /** [word], first of its segment and inside a sentence, has a capital only for being first. */
    private fun lowers(word: String, previous: String?, field: Field, words: Words): Boolean {
        if (field.nounCapitals || !word[0].isUpperCase()) return false
        if (word.length == 1 || word.startsWith("I'") || word.startsWith("I’")) return word.lowercase() in SMALL_ONE_LETTER
        val rest = word.drop(1)
        val small = field.casing.lower(word)
        return rest == field.casing.small(rest) && words.name(small, previous) == null && words.ordinary(small)
    }

    private fun lastWord(before: String): String? {
        val text = before.trimEnd(' ')
        val last = WORD.findAll(text.takeLast(LAST_WORD)).lastOrNull() ?: return null
        return last.value.takeIf { text.endsWith(it) }
    }

    private const val LAST_WORD = 60
    private val SPACES = Regex("\\s+")
    private val WORD = Regex("\\p{L}[\\p{L}\\p{M}]*(?:['’\\-]\\p{L}[\\p{L}\\p{M}]*)*")
    private const val NO_SPACE_BEFORE = ".,;:!?…،؛؟۔)]}»”’%"
    private const val NO_SPACE_AFTER = "([{«„“‘¿¡/@#-"

    /** Words of one letter that are written small inside a sentence: "A" in English, and the Russian ones; never "I". */
    private val SMALL_ONE_LETTER = setOf("a", "а", "в", "и", "к", "о", "с", "у", "я")
}
