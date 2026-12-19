package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader

/** How sure a rule is that what it found is a slip (#126). The text check shows [HIGH] and [MEDIUM] only. */
enum class Confidence {
    HIGH, MEDIUM, LOW;

    companion object {
        /** The least confidence a finding needs to be shown. */
        val SHOWN = MEDIUM
    }
}

/** What a rule looks for; [CheckRules] has the code of each, a pack only picks them and gives their words. */
enum class RuleKind {
    /** A space before one of the characters given: "word ," → "word,". */
    SPACE_BEFORE,
    /** No space after one of the characters given, between two words: "yes,no" → "yes, no". */
    SPACE_AFTER,
    /** No space after one of the characters given, before a capital: "end.Next" → "end. Next". */
    SPACE_AFTER_CAPITAL,
    /** Two spaces between words. */
    DOUBLE_SPACE,
    /** The same word twice: "the the". The list named by `ok=` may be doubled. */
    REPEATED_WORD,
    /** A small letter at the start of a sentence. */
    SENTENCE_CAPITAL,
    /** A word always written one way: `i=I`. */
    WORD_FORM,
    /** A comma before a conjunction: `что`, `потому_что` (words joined by `_`), with `after=` or `not_after=` lists. */
    COMMA_BEFORE,
    /** A hyphen with a space on each side between words: "Москва - столица" → "Москва — столица". */
    DASH_BETWEEN_WORDS,
    /** Hebrew final letters: a final one inside a word, or a regular one at its end. */
    FINAL_LETTERS,
}

/**
 * One rule of a pack: [kind] with the words or characters it needs ([args]) and named [options]
 * (`after=list`, `ok=list`). [id] names it in the debug log and in an ignored suggestion.
 */
data class CheckRule(
    val id: String,
    val kind: RuleKind,
    val confidence: Confidence,
    val args: List<String> = emptyList(),
    val options: Map<String, String> = emptyMap(),
)

/**
 * The text check's rules for one language (#126), as data: `assets/rules/common.txt` holds the rules of
 * every language, `assets/rules/<lang>.txt` the language's own and its word lists. A new language only
 * needs a file. Lines:
 *
 * ```
 * rule <id> <kind> <confidence> [argument ...] [name=value ...]
 * list <name> <word ...>      # more lines of the same name add to it
 * off <id>                    # a common rule this language does without
 * ```
 *
 * `#` starts a comment. Kinds are [RuleKind] in lower case, confidences [Confidence] in lower case.
 */
class RulePack(val rules: List<CheckRule>, val lists: Map<String, Set<String>>) {

    /** The words of the lists named in [names] (comma-separated), together; empty for null. */
    fun words(names: String?): Set<String> =
        names?.split(',')?.filter { it.isNotEmpty() }?.flatMap { lists[it].orEmpty() }?.toSet().orEmpty()

    /** This pack with [other]'s rules and lists added: [other]'s `off` lines take this one's rules away. */
    private fun plus(other: Parsed): RulePack {
        val kept = rules.filter { it.id !in other.off } + other.pack.rules
        val merged = (lists.keys + other.pack.lists.keys).associateWith { lists[it].orEmpty() + other.pack.lists[it].orEmpty() }
        return RulePack(kept, merged)
    }

    private class Parsed(val pack: RulePack, val off: Set<String>)

    companion object {
        val EMPTY = RulePack(emptyList(), emptyMap())

        /** The assets folder of the packs. */
        const val DIR = "rules"
        /** The assets path of the rules of every language. */
        const val COMMON = "$DIR/common.txt"

        /** The pack of [source]'s language: [common] (the reader of [COMMON]) with its own file on top. */
        fun load(common: BufferedReader, source: LanguageSource): RulePack =
            common.use { c -> source.open(LanguageEntry.CHECK_RULES).use { load(c, it) } }

        /** The pack of [common] rules with a language's own [language] file on top (null: none). */
        fun load(common: BufferedReader, language: BufferedReader?): RulePack {
            val base = parseFile(common.readLines())
            val own = language?.let { parseFile(it.readLines()) } ?: return base.pack
            return base.pack.plus(own)
        }

        /** Reads one file's [lines]; a mistake throws, naming its line. */
        fun parse(lines: List<String>): RulePack = parseFile(lines).pack

        private fun parseFile(lines: List<String>): Parsed {
            val rules = ArrayList<CheckRule>()
            val lists = LinkedHashMap<String, MutableSet<String>>()
            val off = HashSet<String>()
            lines.forEachIndexed { i, raw ->
                val parts = raw.substringBefore('#').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (parts.isEmpty()) return@forEachIndexed
                fun fail(why: String): Nothing = throw IllegalArgumentException("line ${i + 1}: $why: $raw")
                when (parts[0]) {
                    "rule" -> rules += rule(parts, ::fail)
                    "list" -> {
                        if (parts.size < 2) fail("a list needs a name")
                        lists.getOrPut(parts[1]) { LinkedHashSet() } += parts.drop(2)
                    }
                    "off" -> off += parts.getOrNull(1) ?: fail("off needs a rule id")
                    else -> fail("unknown line")
                }
            }
            val ids = rules.map { it.id }
            ids.groupBy { it }.filter { it.value.size > 1 }.keys.firstOrNull()?.let {
                throw IllegalArgumentException("rule $it is given twice")
            }
            return Parsed(RulePack(rules, lists), off)
        }

        private fun rule(parts: List<String>, fail: (String) -> Nothing): CheckRule {
            if (parts.size < 4) fail("a rule needs an id, a kind and a confidence")
            val kind = RuleKind.entries.firstOrNull { it.name.lowercase() == parts[2] } ?: fail("unknown kind")
            val confidence = Confidence.entries.firstOrNull { it.name.lowercase() == parts[3] } ?: fail("unknown confidence")
            val rest = parts.drop(4)
            val options = rest.filter { '=' in it && it.indexOf('=') > 0 && kind != RuleKind.WORD_FORM }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            val args = rest.filter { kind == RuleKind.WORD_FORM || '=' !in it || it.indexOf('=') == 0 }
            return CheckRule(parts[1], kind, confidence, args, options)
        }
    }
}
