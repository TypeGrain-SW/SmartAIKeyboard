package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File

/**
 * The phone regression set (#506): one versioned file per language,
 * `src/test/resources/eval/regression/regression_<lang>.txt`, of single words and typo/target pairs
 * (never message text), each with the action the keyboard should take.
 *
 * A line is `id | previous | typed | action | target | status | source`, with an optional eighth field
 * `learned: ...`; `#` starts a comment and a `# version: N` / `# max-wrong: N` comment is a setting of the file.
 *
 * - previous: `-` for no word before, `^` for a sentence start, otherwise the word before. Where the
 *   capital of a sentence start came from is marked (#605): `^auto` when auto caps put it in,
 *   `^shift` when the user typed it with Shift; plain `^` reads as `^shift`.
 * - typed: the word; with a period at its end ("кож.") it is judged as ended by one: a short form or a word cut
 *   short stays ([Corrector.keepsAtPeriod], [Corrector.isCutShort], #1055).
 * - action: [Action.FIX] auto-corrects to the target, [Action.SUGGEST] keeps the word and shows the
 *   target on the strip, [Action.KEEP] leaves the word as typed, [Action.MERGE] joins the two parts
 *   of `left+right` into the target.
 * - status: [Status.PASS] must keep passing, [Status.GAP] is a known failure tracked by the issue in
 *   source (a gap that starts to pass is reported, so it can be promoted).
 * - learned (optional, #615): `learned:` and the fixes the user made by hand before, each once, as
 *   `typed>intended` in lower case, comma-separated (`learned: тв>ты`). The case is run with a
 *   personal model that learned just these, each with the word it put in counted once, as the
 *   keyboard learns a fix (FinalEditLearner, #657). A field without the prefix fails the load, so a `|` in
 *   a source is never read as a fix ([parseLearned]).
 *
 * The files hold words of any language: nothing here depends on one.
 */
object RegressionSet {

    enum class Action(val tag: String) { FIX("fix"), SUGGEST("suggest"), KEEP("keep"), MERGE("merge") }

    enum class Status(val tag: String) { PASS("pass"), GAP("gap") }

    /** What a case came to: the first three are what the case wanted, the others are not. */
    enum class Outcome { FIXED, SUGGESTED, KEPT, WRONG, LEFT }

    data class Case(
        val id: String,
        val previous: String?,
        val typed: String,
        val action: Action,
        val target: String?,
        val status: Status,
        val source: String,
        /** The first capital of [typed] came from auto caps at a sentence start (`^auto`). */
        val autoCapital: Boolean = false,
        /** Fixes the user made by hand before the case, typed to intended (the `learned` field). */
        val learned: List<Pair<String, String>> = emptyList(),
    )

    class Result(val case: Case, val outcome: Outcome, val got: String) {
        val good get() = outcome == Outcome.FIXED || outcome == Outcome.SUGGESTED || outcome == Outcome.KEPT
    }

    class CaseFile(val lang: String, val version: Int, val maxWrong: Int, val cases: List<Case>)

    /**
     * Alternatives the strip shows with no auto-correction: the typed word sits in the middle, and the
     * left and right slots take the first suggestions that differ from it (LlmKeyboardService.renderSuggestions).
     */
    const val STRIP_ALTERNATIVES = 2

    fun file(lang: String): java.io.File = java.io.File(TestData.resourceDir, "eval/regression/regression_$lang.txt")

    /** Every language that has a set. */
    fun languages(): List<String> =
        java.io.File(TestData.resourceDir, "eval/regression").listFiles().orEmpty()
            .mapNotNull { Regex("regression_(.+)\\.txt").matchEntire(it.name)?.groupValues?.get(1) }.sorted()

    fun load(lang: String): CaseFile {
        var version = 0
        var maxWrong = Int.MAX_VALUE
        val cases = ArrayList<Case>()
        file(lang).readLines(Charsets.UTF_8).forEachIndexed { n, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            if (line.startsWith("#")) {
                Regex("#\\s*version:\\s*(\\d+)").matchEntire(line)?.let { version = it.groupValues[1].toInt() }
                Regex("#\\s*max-wrong:\\s*(\\d+)").matchEntire(line)?.let { maxWrong = it.groupValues[1].toInt() }
                return@forEachIndexed
            }
            val f = line.split('|').map { it.trim() }
            require(f.size == 7 || f.size == 8) { "regression_$lang.txt line ${n + 1}: expected 7 or 8 fields, got ${f.size}" }
            val action = Action.entries.firstOrNull { it.tag == f[3] } ?: error("regression_$lang.txt line ${n + 1}: action '${f[3]}'")
            val status = Status.entries.firstOrNull { it.tag == f[5] } ?: error("regression_$lang.txt line ${n + 1}: status '${f[5]}'")
            val target = f[4].takeUnless { it == "-" }
            require((action == Action.KEEP) == (target == null)) { "regression_$lang.txt line ${n + 1}: a target is for every action but keep" }
            require(action != Action.MERGE || '+' in f[2]) { "regression_$lang.txt line ${n + 1}: merge needs left+right" }
            val previous = when (f[1]) { "-" -> null; "^", "^auto", "^shift" -> BigramModel.START; else -> f[1] }
            val learned = f.getOrNull(7)?.let { parseLearned(it, "regression_$lang.txt line ${n + 1}") }.orEmpty()
            cases += Case(f[0], previous, f[2], action, target, status, f[6], autoCapital = f[1] == "^auto", learned = learned)
        }
        require(version > 0) { "regression_$lang.txt has no '# version: N'" }
        require(maxWrong != Int.MAX_VALUE) { "regression_$lang.txt has no '# max-wrong: N'" }
        return CaseFile(lang, version, maxWrong, cases)
    }

    /** The corrector set up as the app builds it: its context, abbreviations and proper nouns on. */
    fun corrector(lang: String, config: Corrector.Config = Corrector.Config()): Corrector =
        TestData.corrector(lang, config, withContext = true, withAbbreviations = true, withNames = true)

    private const val LEARNED = "learned:"

    /**
     * The fixes of a `learned` field ([field], without the `|`): `learned: тв>ты, un>in`. Fails, naming
     * [where], on a field without the `learned:` prefix (text of a source with a `|` in it), an empty
     * list, or a fix that is not `typed>intended` with two different words in lower case.
     */
    fun parseLearned(field: String, where: String): List<Pair<String, String>> {
        require(field.startsWith(LEARNED)) { "$where: an eighth field must start with '$LEARNED', got '$field'" }
        val fixes = field.removePrefix(LEARNED).split(',').map { it.trim() }
        require(fixes.none { it.isEmpty() }) { "$where: '$field' has an empty fix" }
        return fixes.map { fix ->
            val parts = fix.split('>').map { it.trim() }
            require(parts.size == 2 && parts.all(::isLowerCaseWord) && parts[0] != parts[1]) {
                "$where: learned '$fix' is not typed>intended, two different words in lower case"
            }
            parts[0] to parts[1]
        }
    }

    private fun isLowerCaseWord(s: String): Boolean =
        s.isNotEmpty() && s == s.lowercase() && s.all { it.isLetter() || it == '\'' || it == '-' }

    /** Runs [case] on [corrector]; a case with [Case.learned] fixes runs with a personal model of [lang] that learned them. */
    fun run(case: Case, corrector: Corrector, lang: String): Result {
        if (case.learned.isEmpty()) return judge(case, corrector)
        val before = corrector.personal
        corrector.personal = PersonalModel(lang).apply {
            case.learned.forEach { (typed, intended) ->
                learnWord(null, intended)
                learnFix(typed, intended)
            }
        }
        try {
            return judge(case, corrector)
        } finally {
            corrector.personal = before
        }
    }

    private fun judge(case: Case, corrector: Corrector): Result {
        if (case.action == Action.MERGE) {
            val (left, right) = case.typed.split('+', limit = 2)
            val merged = corrector.tryMerge(left, right, case.previous)
            return when {
                merged.equals(case.target, ignoreCase = true) -> Result(case, Outcome.FIXED, merged!!)
                merged != null -> Result(case, Outcome.WRONG, merged)
                else -> Result(case, Outcome.LEFT, "-")
            }
        }
        val word = case.typed.removeSuffix(".")
        val r = corrector.correct(word, case.previous, autoCapital = case.autoCapital)
        val held = word != case.typed && (corrector.keepsAtPeriod(word, ownCapital = false) || corrector.isCutShort(r))
        val auto = r.autoCorrection.takeUnless { held }
        val got = auto ?: "-"
        return when (case.action) {
            Action.FIX -> when {
                auto.equals(case.target, ignoreCase = true) -> Result(case, Outcome.FIXED, got)
                auto != null -> Result(case, Outcome.WRONG, got)
                else -> Result(case, Outcome.LEFT, "-")
            }
            Action.SUGGEST -> judgeSuggest(case, auto, r.suggestions.map { it.text }, r.typed)
            Action.KEEP -> if (auto == null) Result(case, Outcome.KEPT, "-") else Result(case, Outcome.WRONG, got)
            Action.MERGE -> error("handled above")
        }
    }

    /**
     * The suggestions the strip really shows: as it fills its side slots, the first [STRIP_ALTERNATIVES]
     * suggestions other than what Space commits ([correctorTyped]) and the typed word ([typed]).
     */
    fun stripShown(suggestions: List<String>, correctorTyped: String, typed: String): List<String> =
        suggestions.filter { it != correctorTyped && it != typed }.take(STRIP_ALTERNATIVES)

    /**
     * The outcome of a `suggest` case: SUGGESTED only when the target is among [stripShown]. A target
     * that sits third in [suggestions] while the strip shows two is LEFT, though a top-3 count has it (#550).
     */
    fun judgeSuggest(case: Case, auto: String?, suggestions: List<String>, correctorTyped: String): Result {
        val shown = stripShown(suggestions, correctorTyped, case.typed)
        return when {
            auto != null -> Result(case, Outcome.WRONG, auto)
            shown.any { it.equals(case.target, ignoreCase = true) } -> Result(case, Outcome.SUGGESTED, "-")
            else -> Result(case, Outcome.LEFT, "-")
        }
    }

    fun run(file: CaseFile, corrector: Corrector = corrector(file.lang)): List<Result> = file.cases.map { run(it, corrector, file.lang) }

    /** One line per case, sorted by id, with nothing that changes between runs: a plain `diff` of two reports shows what moved. */
    fun report(file: CaseFile, results: List<Result>): String = buildString {
        appendLine("regression ${file.lang} v${file.version}")
        for (r in results.sortedBy { it.case.id }) {
            val c = r.case
            appendLine("%-14s %-4s %-9s %-7s %s -> %s".format(
                c.id, c.status.tag, r.outcome, c.action.tag, c.typed, if (r.outcome == Outcome.WRONG) r.got else (c.target ?: "-")))
        }
        appendLine(summary(file, results))
    }

    fun summary(file: CaseFile, results: List<Result>): String {
        val n = Outcome.entries.associateWith { o -> results.count { it.outcome == o } }
        val gaps = results.filter { it.case.status == Status.GAP }
        return "SUMMARY ${file.lang} v${file.version}: ${results.size} cases, fixed ${n[Outcome.FIXED]}, suggested ${n[Outcome.SUGGESTED]}, " +
            "kept ${n[Outcome.KEPT]}, wrong ${n[Outcome.WRONG]} (max ${file.maxWrong}), left ${n[Outcome.LEFT]}; " +
            "gaps ${gaps.size}, of them passing ${gaps.count { it.good }}"
    }
}
