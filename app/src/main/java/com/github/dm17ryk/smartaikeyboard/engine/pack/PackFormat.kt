package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.SpellingSlips

/**
 * The oldest manifest schema ([LanguageManifest.FORMAT]) that reads a pack's data right (#852): what
 * its manifest's minFormat must say, at least. A unit test holds every bundled pack to it, and a pack
 * made for download is held to it too. The rule for later changes is at [LanguageManifest.FORMAT].
 *
 * Format 1 is what the first reader took (#476). Format 2 added:
 * - the files misspell_endings.tsv (#773), rules.txt (#126) and rude.txt (#907);
 * - the rule rareSpellingSlipLength (#803, #848);
 * - in abbrev.tsv, short forms and the marks "^" and "~" (#795, #801);
 * - in names.tsv, every mark but "?", and the "@name-after" lines;
 * - in spelling.tsv, the field "keys", left-out letters ("-") and real words;
 * - in words.tsv, the "#added" section.
 * Format 3 added the rule gluedParticles (#885).
 * Format 4 added, in spelling.tsv, a slip made only after one letter ("ци<TAB>цы", #906).
 * Format 5 added the manifest field layoutOnly (#965).
 * Format 6 added the rule letterMarks (#994).
 * Format 7 added the rules nounCapitals, compoundJoints, digraphs and offeredLetters (#1033).
 * Format 8 added the rule elidedParts (#1051).
 * Format 9 lets compoundJoints stand without nounCapitals (#1087); formats 7 and 8 refuse that as broken.
 * tools/packs/catalog.py asks the same of a pack before it lists it: change its format.json too.
 * A format 1 app refuses the new files and field, and would read the new marks wrong without saying so.
 */
object PackFormat {
    /**
     * What [source] needs: its rules, its files and their marks, and the names in [listed] (the
     * manifest's files). A mark this app does not know gives [LanguageManifest.FORMAT] + 1.
     */
    fun needed(source: LanguageSource, listed: Set<String> = emptySet()): Int {
        var needed = when {
            source.rules.run { compoundJoints != null && !nounCapitals } -> 9
            source.rules.elidedParts.isNotEmpty() -> 8
            source.rules.run { nounCapitals || compoundJoints != null || digraphs.isNotEmpty() || offeredLetters.isNotEmpty() } -> 7
            source.rules.letterMarks.isNotEmpty() -> 6
            (source as? PackSource)?.manifest?.layoutOnly == true -> 5
            source.rules.gluedParticles.isNotEmpty() -> 3
            source.rules.rareSpellingSlipLength != Int.MAX_VALUE -> 2
            else -> 1
        }
        for (entry in LanguageEntry.entries) {
            if (LanguageManifest.fileOf(entry) in listed) needed = maxOf(needed, since(entry))
            source.open(entry)?.use { reader ->
                needed = maxOf(needed, since(entry), reader.lineSequence().maxOfOrNull { since(entry, it) } ?: 1)
            }
        }
        return needed
    }

    /** The schema that brought the file itself. No "else": a new file cannot be added without one. */
    private fun since(entry: LanguageEntry): Int = when (entry) {
        LanguageEntry.WORDS,
        LanguageEntry.BIGRAMS,
        LanguageEntry.MISSPELLINGS,
        LanguageEntry.SPELLING,
        LanguageEntry.ABBREVIATIONS,
        LanguageEntry.NAMES,
        LanguageEntry.PHRASES,
        LanguageEntry.EMOJI -> 1
        LanguageEntry.MISSPELLED_ENDINGS,
        LanguageEntry.CHECK_RULES,
        LanguageEntry.RUDE -> 2
    }

    /** The schema one line of [entry] needs. */
    private fun since(entry: LanguageEntry, line: String): Int {
        if (entry == LanguageEntry.WORDS) return if (line.startsWith(Lexicon.ADDED_MARKER)) 2 else 1
        val text = line.substringBefore('#').trim()
        if (text.isEmpty()) return 1
        val parts = text.split(SPACES)
        return when (entry) {
            LanguageEntry.ABBREVIATIONS -> {
                val marks = parts.drop(1)
                when {
                    marks.any { it !in ABBREVIATION_MARKS } -> LanguageManifest.FORMAT + 1
                    parts[0].endsWith('.') || marks.any { it != "?" } -> 2
                    else -> 1
                }
            }
            LanguageEntry.NAMES -> {
                val mark = parts.getOrNull(1)
                when {
                    parts[0] == "@name-after" -> 2
                    mark == null || mark == "?" -> 1
                    NAME_MARK.matches(mark) -> 2
                    else -> LanguageManifest.FORMAT + 1
                }
            }
            LanguageEntry.SPELLING -> {
                val fields = text.split('\t')
                if (SpellingSlips.isAfterLetter(text)) 4 else if (fields.size != 3 || fields[0].trim() == "-") 2 else 1
            }
            else -> 1
        }
    }

    private val SPACES = Regex("\\s+")
    private val ABBREVIATION_MARKS = setOf("?", "^", "~")
    private val NAME_MARK = Regex("[?!][fmdop*]?|\\^")
}
