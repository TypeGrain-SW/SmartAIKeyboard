package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.SharedLetters
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget

/** One key event as the keyboard service hands it to [AutocorrectSession]. */
internal sealed interface Stroke {
    data class Letter(val text: String, val touch: Touch?) : Stroke
    data object Space : Stroke
    data class Mark(val text: String) : Stroke
    /** The page of the language [lang] comes on the screen, as the language key does it (#977). */
    data class Page(val lang: String) : Stroke
}

/**
 * Types sentences the way a person would ([Typist]) and runs the key events through the real typing
 * path ([AutocorrectSession] and [Corrector]) with an editor that behaves like InputConnection.
 */
internal object TypingSimulator {

    /** The key events of typing [sentence]; a final space finishes the last word. */
    fun strokes(sentence: String, keyboard: SimKeyboard, typist: SimTypist): List<Stroke> = type(sentence, keyboard, typist).strokes

    /**
     * What went wrong with one press: [word] is the index of the intended word in the sentence
     * ([words]), [intended] the key aimed at (' ' for the space bar) and [got] what registered
     * ("" when nothing did, " " for a space).
     */
    data class Slip(val word: Int, val kind: Kind, val intended: Char, val got: String) {
        enum class Kind { SUBSTITUTED, LOST, DOUBLED, EXTRA, TRANSPOSED, SPACE_FOR_LETTER, LETTER_FOR_SPACE, MISSED_SPACE, OFF }
    }

    /**
     * [presses]: how many presses the typist aimed (letter keys and the space bar between words),
     * the denominator of its slips. Characters off the layout and the final space that finishes the
     * last word are typed exactly, not by the typist, and are not counted.
     */
    class Typed(val strokes: List<Stroke>, val slips: List<Slip>, val presses: Int)

    /**
     * [strokes], with the slips the typist made on the way. [shown]: the page on the screen, when it is not
     * the [keyboard] the typist types on by place (#977): each touch gives what [shown] has there. The slips
     * are still those against [keyboard].
     */
    fun type(sentence: String, keyboard: SimKeyboard, typist: SimTypist, shown: SimKeyboard = keyboard): Typed {
        val strokes = ArrayList<Stroke>()
        val slips = ArrayList<Slip>()
        val swaps = HashSet<Int>()
        val text = reorder(sentence, keyboard, typist, swaps)
        var word = 0
        var presses = 0
        text.forEachIndexed { i, c ->
            if (i > 0 && c == ' ' && text[i - 1] != ' ') word++
            // A swap changes two places; it is one slip, noted at the first.
            if (i in swaps) slips += Slip(word, Slip.Kind.TRANSPOSED, sentence[i], c.toString())
            when {
                c == ' ' -> { presses++; press(typist.pressSpace(), ' ', word, keyboard, shown, strokes, slips) }
                keyboard.center(c) != null -> { presses++; press(typist.pressKey(c), c, word, keyboard, shown, strokes, slips) }
                // Not on the letter layout (digits, punctuation, long-press letters such as ё): typed exactly.
                isWordPart(c) -> strokes += Stroke.Letter(c.toString(), null)
                else -> strokes += Stroke.Mark(c.toString())
            }
        }
        strokes += Stroke.Space
        return Typed(strokes, slips, presses)
    }

    /**
     * [sentence] in the order the typist presses its letters: [SimTypist.order] on each run of layout
     * letters. The first position of every swap of two neighbouring letters goes to [swaps].
     */
    private fun reorder(sentence: String, keyboard: SimKeyboard, typist: SimTypist, swaps: MutableSet<Int>): String {
        val out = StringBuilder(sentence.length)
        var i = 0
        while (i < sentence.length) {
            if (keyboard.center(sentence[i]) == null) { out.append(sentence[i++]); continue }
            val start = i
            while (i < sentence.length && keyboard.center(sentence[i]) != null) i++
            val run = sentence.substring(start, i)
            val ordered = typist.order(run).takeIf { it.length == run.length } ?: run
            swapStarts(run, ordered).forEach { swaps += start + it }
            out.append(ordered)
        }
        return out.toString()
    }

    /**
     * Where [ordered] swaps two neighbouring letters of [run], each swap once at its first position
     * ("all" -> "lal": 0; "hello" -> "hlelo": 1). Swaps do not overlap ([SimTypist.order]).
     */
    fun swapStarts(run: String, ordered: String): List<Int> {
        val starts = ArrayList<Int>()
        var j = 0
        while (j < run.lastIndex) {
            if (ordered[j] != run[j] && ordered[j] == run[j + 1] && ordered[j + 1] == run[j]) { starts += j; j += 2 } else j++
        }
        return starts
    }

    /**
     * Registers the [touches] of a press aimed at [aimed], in their order, and its slips: the primary
     * touch is judged against [aimed] (lost, or on another key); every extra touch, before or after
     * it, is one slip of its own: doubled when it hits the primary touch's key again, else extra.
     */
    private fun press(
        touches: Touches, aimed: Char, word: Int, keyboard: SimKeyboard, shown: SimKeyboard,
        strokes: MutableList<Stroke>, slips: MutableList<Slip>,
    ) {
        // Both pages fill the same screen: x goes by the share of the width, y by the rows, which are as high on both.
        touches.points.forEach { (x, y) -> stroke(shown.hit(x * (shown.width / keyboard.width), y), aimed.isUpperCase(), shown.casing)?.let(strokes::add) }
        val primary = touches.primary?.let { (x, y) -> keyboard.hit(x, y) }
        if (primary == null) {
            slips += Slip(word, if (aimed == ' ') Slip.Kind.MISSED_SPACE else Slip.Kind.LOST, aimed, "")
        } else {
            slipOf(primary, aimed, word, keyboard.casing)?.let(slips::add)
        }
        for ((x, y) in touches.extras) {
            val got = got(keyboard.hit(x, y))
            val kind = if (primary != null && got == got(primary)) Slip.Kind.DOUBLED else Slip.Kind.EXTRA
            slips += Slip(word, kind, aimed, got)
        }
    }

    private fun slipOf(hit: SimKeyboard.Hit, aimed: Char, word: Int, casing: Casing): Slip? = when (hit) {
        is SimKeyboard.Hit.Key -> when {
            aimed == ' ' -> Slip(word, Slip.Kind.LETTER_FOR_SPACE, aimed, hit.ch.toString())
            hit.ch != casing.lower(aimed) -> Slip(word, Slip.Kind.SUBSTITUTED, aimed, hit.ch.toString())
            else -> null
        }
        SimKeyboard.Hit.Space -> if (aimed == ' ') null else Slip(word, Slip.Kind.SPACE_FOR_LETTER, aimed, " ")
        SimKeyboard.Hit.Off -> Slip(word, Slip.Kind.OFF, aimed, "")
    }

    private fun got(hit: SimKeyboard.Hit) = when (hit) {
        is SimKeyboard.Hit.Key -> hit.ch.toString()
        SimKeyboard.Hit.Space -> " "
        SimKeyboard.Hit.Off -> ""
    }

    private fun stroke(hit: SimKeyboard.Hit, upper: Boolean, casing: Casing): Stroke? = when (hit) {
        is SimKeyboard.Hit.Key -> {
            val text = if (upper) casing.upper(hit.ch.toString()) else hit.ch.toString()
            if (isWordPart(hit.ch)) Stroke.Letter(text, hit.touch) else Stroke.Mark(text)
        }
        SimKeyboard.Hit.Space -> Stroke.Space
        SimKeyboard.Hit.Off -> null
    }

    /** What LlmKeyboardService sends to [AutocorrectSession.onLetter] rather than onSeparator. */
    private fun isWordPart(c: Char) = c.isLetter() || c == '-' || c in AutocorrectSession.WORD_MARKS

    class Outcome(val text: String, val finishNanos: List<Long>)

    /** The text the editor ends up with, and how long each space or punctuation press took. */
    fun replay(strokes: List<Stroke>, corrector: Corrector, correct: Boolean): Outcome = replay(strokes, null, correct) { corrector }

    /**
     * [replay] with several languages (#977): the page of [first] is on the screen until a [Stroke.Page], and
     * [correctorOf] gives the corrector of a page's language. A null [first]: one language, its page unknown.
     * [languagesOf]: the languages seen from a page, as the keyboard tells the session (#978); [sharedOf]: those with its letters (#980).
     */
    fun replay(
        strokes: List<Stroke>, first: String?, correct: Boolean, languagesOf: (String) -> WordLanguage? = { null },
        sharedOf: (String) -> SharedLetters? = { null }, correctorOf: (String) -> Corrector,
    ): Outcome {
        val editor = SimEditor()
        var page = first
        val session = AutocorrectSession(editor) { correctorOf(page.orEmpty()) }.apply {
            script = first?.let(::scriptOf)
            languages = { page?.let(languagesOf) }
            shared = { page?.let(sharedOf) }
            correctionEnabled = correct
            learningEnabled = false
        }
        val times = ArrayList<Long>()
        fun timed(block: () -> Unit) {
            val t0 = System.nanoTime()
            block()
            times += System.nanoTime() - t0
        }
        for (s in strokes) when (s) {
            is Stroke.Letter -> session.onLetter(s.text, s.touch)
            Stroke.Space -> timed { session.onSpace() }
            is Stroke.Mark -> timed { session.onSeparator(s.text) }
            // As LlmKeyboardService.switchLang does it, every language loaded.
            is Stroke.Page -> {
                session.languageSwitched(page.orEmpty(), s.lang, correctorOf)
                page = s.lang
                session.script = scriptOf(s.lang)
            }
        }
        return Outcome(editor.toString().trim(), times)
    }

    /** The alphabet of a language's page, as the keyboard service tells it to the session (#245). */
    private fun scriptOf(lang: String) = ScriptNormalizer.mainScript(SimLanguage.load(lang).letterRows.flatten())

    /**
     * For each word of [reference], what [output] has in its place in a word-level edit-distance
     * alignment: the word it lines up with, plus any extra output words inserted right after it
     * (or before it, for the first word), joined by spaces. Null when it was dropped and nothing
     * stands in its place.
     *
     * Extra words are kept so that a wrong split ("be" -> "be a") does not count as right.
     */
    fun align(reference: List<String>, output: List<String>): List<String?> {
        val n = reference.size
        val m = output.size
        val d = Array(n + 1) { i -> IntArray(m + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..n) for (j in 1..m) {
            val same = if (reference[i - 1] == output[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j - 1] + same, d[i - 1][j] + 1, d[i][j - 1] + 1)
        }
        val matched = arrayOfNulls<String>(n)
        val extra = Array(n) { ArrayDeque<String>() }
        val leading = ArrayDeque<String>()
        var i = n
        var j = m
        while (j > 0) {
            val same = if (i > 0 && reference[i - 1] == output[j - 1]) 0 else 1
            when {
                i == 0 -> { leading.addFirst(output[j - 1]); j-- }
                d[i][j] == d[i - 1][j - 1] + same -> { matched[i - 1] = output[j - 1]; i--; j-- }
                d[i][j] == d[i - 1][j] + 1 -> i--
                else -> { extra[i - 1].addFirst(output[j - 1]); j-- }
            }
        }
        return List(n) { k ->
            val before = if (k == 0) leading else emptyList()
            (before + listOfNotNull(matched[k]) + extra[k]).joinToString(" ").ifEmpty { null }
        }
    }

    fun words(text: String): List<String> = text.split(' ', '\n').filter { it.isNotEmpty() }

    /**
     * An editor with the cursor at the end and an optional composing region, like InputConnection.
     * [textAfter] keeps the interface default (null), which the session reads as "cursor at the end".
     */
    private class SimEditor : TextTarget {
        private val text = StringBuilder()
        private var composingStart = -1

        override fun setComposing(text: CharSequence) {
            clearComposing()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clearComposing(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))

        private fun clearComposing() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }
}
