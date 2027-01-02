package com.github.dm17ryk.smartaikeyboard.engine

/**
 * The spelling and punctuation check (#126, phase 1: our own rules, [RulePack]). It reads text, never
 * changes it: each [Finding] says what to put where and why, and the keyboard offers it. Pure and
 * thread-safe, so it runs off the main thread; a sentence already checked is not checked again
 * ([CACHE_SIZE] kept), so only the sentence that changed costs anything.
 */
class TextChecker(private val pack: RulePack) {

    /**
     * [start] to [end] of the checked text, [original] there, become [replacement]: [ruleId] found it
     * with [confidence]; [arg] is what the reason names. [sentenceStart] and [sentence] are its sentence,
     * so the keyboard can tell it still holds; [key] names it for Ignore (the rule, its sentence and its place).
     */
    data class Finding(
        val ruleId: String,
        val kind: RuleKind,
        val confidence: Confidence,
        val start: Int,
        val end: Int,
        val original: String,
        val replacement: String,
        val arg: String?,
        val sentenceStart: Int,
        val sentence: String,
    ) {
        val key: String get() = "$ruleId|${start - sentenceStart}|$sentence"
    }

    /** A sentence of the text: [text] at [start]; [startsSentence] when a capital is due at its start. */
    data class Sentence(val start: Int, val text: String, val startsSentence: Boolean)

    private data class CacheKey(val text: String, val startsSentence: Boolean, val options: CheckRules.Options)

    private val cache = object : LinkedHashMap<CacheKey, List<Pair<CheckRule, CheckRules.Hit>>>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, List<Pair<CheckRule, CheckRules.Hit>>>) = size > CACHE_SIZE
    }

    /** The abbreviations a period does not end a sentence after ("e.g.", "т.е."), from the pack's `abbreviations` list. */
    private val abbreviations = pack.words(ABBREVIATIONS).map { it.lowercase() }.toSet()

    /**
     * What [text] (the field before the cursor) has to offer, in order, without overlaps, at least
     * [Confidence.SHOWN]. [fieldStart]: [text] starts where the field starts; otherwise its first
     * sentence may be cut, and is left alone. The word being typed at the end is left out ([finished]).
     * [cancelled] is asked between sentences: a key typed meanwhile ends the check (an empty result).
     */
    fun check(
        text: String,
        fieldStart: Boolean,
        options: CheckRules.Options = CheckRules.Options(),
        cancelled: () -> Boolean = { false },
    ): List<Finding> {
        val found = ArrayList<Finding>()
        for (sentence in sentences(finished(text), fieldStart)) {
            if (cancelled()) return emptyList()
            for ((rule, hit) in hitsOf(sentence, options)) {
                found += Finding(
                    rule.id, rule.kind, rule.confidence,
                    sentence.start + hit.start, sentence.start + hit.end,
                    sentence.text.substring(hit.start, hit.end), hit.replacement, hit.arg,
                    sentence.start, sentence.text,
                )
            }
        }
        return withoutOverlaps(found.filter { it.confidence <= Confidence.SHOWN })
    }

    private fun hitsOf(sentence: Sentence, options: CheckRules.Options): List<Pair<CheckRule, CheckRules.Hit>> {
        val key = CacheKey(sentence.text, sentence.startsSentence, options)
        synchronized(cache) { cache[key] }?.let { return it }
        val hits = pack.rules.flatMap { rule ->
            CheckRules.run(rule, pack, sentence.text, sentence.startsSentence, options).map { rule to it }
        }
        synchronized(cache) { cache[key] = hits }
        return hits
    }

    /**
     * The sentences of [text], line by line. A sentence ends with . ! ? or … and a space; not after an
     * abbreviation, a single letter ("A. Smith") or a number ("1."). After … or .. none is due to start
     * with a capital, nor at the start of a line whose line before does not end a sentence ("Hi John,").
     */
    fun sentences(text: String, fieldStart: Boolean): List<Sentence> {
        val out = ArrayList<Sentence>()
        var lineStart = 0
        var capitalNext = fieldStart
        var first = true
        while (lineStart <= text.length) {
            val newline = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            val line = text.substring(lineStart, newline)
            val skipFirst = first && !fieldStart
            capitalNext = splitLine(line, lineStart, capitalNext, skipFirst, out)
            first = false
            lineStart = newline + 1
        }
        return out
    }

    /** Adds [line]'s sentences (at [offset]) to [out]; returns whether the next line starts a sentence. */
    private fun splitLine(line: String, offset: Int, startsSentence: Boolean, skipFirst: Boolean, out: MutableList<Sentence>): Boolean {
        var start = line.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return startsSentence
        var capital = startsSentence
        var skip = skipFirst
        var i = start
        var endsSentence = false
        while (i < line.length) {
            if (line[i] !in CheckRules.END_PUNCTUATION) { i++; continue }
            var end = i
            while (end < line.length && line[end] in CheckRules.END_PUNCTUATION) end++
            while (end < line.length && line[end] in CheckRules.CLOSING) end++
            val run = line.substring(i, end)
            val atEnd = end == line.length
            if ((!atEnd && !line[end].isWhitespace()) || !endsHere(line, i, run)) { i = end; continue }
            if (!skip) out += Sentence(offset + start, line.substring(start, end), capital)
            skip = false
            val ellipsis = '…' in run || ".." in run
            // After a quote ("why?" he asked) or before a dash ("Привет! — сказал он") the sentence goes on.
            val quoted = run.any { it in CheckRules.CLOSING }
            endsSentence = !ellipsis && !quoted
            var next = end
            while (next < line.length && line[next].isWhitespace()) next++
            capital = endsSentence && line.getOrNull(next)?.let { it in DASHES } != true
            start = next
            i = next
            endsSentence = endsSentence && next == line.length
        }
        if (start < line.length) {
            if (!skip) out += Sentence(offset + start, line.substring(start).trimEnd(), capital)
            return false
        }
        return endsSentence
    }

    /** Whether the punctuation [run] at [at] ends a sentence: not a period after an abbreviation, a letter or a number. */
    private fun endsHere(line: String, at: Int, run: String): Boolean {
        if (run.trimEnd(*CheckRules.CLOSING.toCharArray()) != ".") return true
        var w = at
        while (w > 0 && !line[w - 1].isWhitespace()) w--
        val word = line.substring(w, at)
        if (word.isEmpty()) return true
        if (word.length == 1 || word.all { it.isDigit() } || '.' in word) return false
        return "${word.lowercase()}." !in abbreviations
    }

    companion object {
        /** Sentences whose findings are kept. */
        const val CACHE_SIZE = 64
        /** The list of a pack with the abbreviations a period does not end a sentence after. */
        const val ABBREVIATIONS = "abbreviations"

        /**
         * [text] without the word being typed at its end: up to its last space, unless the last word is
         * finished by . ! ? or …, or is only ! ? … ("Hello world." and "Hello !" are checked whole;
         * "Hello wor" and "Hello ," without "wor" and ",", which may still become ",5" or ":)").
         */
        fun finished(text: String): String {
            if (text.isEmpty() || text.last().isWhitespace()) return text
            val space = text.indexOfLast { it.isWhitespace() }
            val last = text.substring(space + 1)
            return if (FINISHED_WORD.matches(last)) text else text.substring(0, space + 1)
        }

        private const val DASHES = "—–-"

        /** A word ended by . ! ? … or the Arabic ؟ ۔, or only ! ? … ؟ (a lone period may still become ".5"). */
        private val FINISHED_WORD = Regex("(.*\\p{L}\\p{M}*[.!?…؟۔]+|[!?…؟]+)[\"'»”)]*")

        /** [found] in order, each one that overlaps one before it left out. */
        fun withoutOverlaps(found: List<Finding>): List<Finding> {
            var end = -1
            return found.sortedWith(compareBy({ it.start }, { it.end })).filter { f ->
                (f.start >= end).also { if (it) end = f.end }
            }
        }
    }
}
