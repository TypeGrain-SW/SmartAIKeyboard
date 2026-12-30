package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.SharedLetters
import com.github.dm17ryk.smartaikeyboard.engine.SpellingSlips
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.random.Random

/**
 * Two languages with the same letters (#980), measured on language packs that are not in the repository. Opt in:
 * `TYPEGRAIN_PACKS`, a folder with `lang-es-1.zip` and `lang-uk-1.zip`; `TYPEGRAIN_TEXTS`, a folder with
 * `<language>/tatoeba.<part>.txt`, sentences the packs were not made from. `SAME_RULES` tries other [SharedLetters.Rules]:
 * `margin=1 rarer=4;margin=0`.
 *
 * Each text is typed three ways: `alone`, in its own language with no other on; `before`, on the page of the pair with the
 * page's corrector only; `now`, with both languages of the pair.
 */
class SameLettersEvalTest {

    private class Word(val text: String, val lang: String, /** As the user types it. */ val typed: String = text)

    private val packs = System.getenv("TYPEGRAIN_PACKS")?.let(::File)
    private val texts = System.getenv("TYPEGRAIN_TEXTS")?.let(::File)
    private val part = System.getenv("TYPEGRAIN_PART") ?: "tune"
    private val sentences = System.getenv("TYPEGRAIN_SENTENCES")?.toInt() ?: 300

    /** `TYPEGRAIN_SET`: only the texts with this in their name. */
    private val only = System.getenv("TYPEGRAIN_SET")

    @Test
    fun `the message files are well formed`() {
        for (pair in MixedPair.SAME_LETTERS) {
            val (tuning, frozen) = MixedMessages.SETS.map { MixedMessages.load(it, pair) }
            for (message in tuning + frozen) {
                val text = MixedMessages.text(message)
                assertEquals("both languages in '$text'", pair.languages.toSet(), message.map { it.lang }.toSet())
            }
            assertEquals(emptySet<String>(), tuning.map(MixedMessages::text).toSet() intersect frozen.map(MixedMessages::text).toSet())
        }
    }

    @Test
    fun `measure two languages with the same letters (opt in)`() {
        assumeTrue("set TYPEGRAIN_PACKS and TYPEGRAIN_TEXTS", packs != null && texts != null)
        load("uk", "jcuken-uk")
        val rules = variants()
        // Spanish is typed on the English page, or English on the Spanish one; Ukrainian and Russian have a page each.
        for ((pair, onePage) in listOf(MixedPair("en", "es") to true, MixedPair("es", "en") to true, MixedPair("ru", "uk") to false)) {
            // Spanish shares the page of English when it is on the same keys; with its own ñ key it has a page.
            if (pair.main == "en") load("es", "qwerty") else if (pair.main == "es") load("es", "qwerty-es")
            val sets = LinkedHashMap<String, List<List<Word>>>()
            for (lang in pair.languages) sets["text $lang"] = heldOut(lang)
            if (pair.id != "es-en") {
                for (set in MixedMessages.SETS) sets["mixed $set"] = MixedMessages.load(set, pair).map { m -> m.map { Word(it.text, it.lang!!) } }
            } else sets["text es, no accents"] = heldOut("es").map { s -> s.map { Word(it.text, it.lang, plain(it.text)) } }
            if (pair.id == "en-es") sets["text es, no accents"] = heldOut("es").map { s -> s.map { Word(it.text, it.lang, plain(it.text)) } }
            // Ukrainian that the Russian page can write, typed there without a switch.
            if (pair.id == "ru-uk") sets[ON_MAIN] = heldOut("uk") { line -> line.none { it.lowercaseChar() in "\u0456\u0457\u0454\u0491'\u2019\u02BC" } }
            for ((name, messages) in sets) if (only == null || only in name) {
                val onMain = onePage || name == ON_MAIN
                val langs = messages.flatten().map { it.lang }.toSet()
                if (langs.size == 1) report(pair, name, "alone", run(messages, pair, onePage = false, languages = false, rules = null))
                report(pair, name, "before", run(messages, pair, onMain, languages = true, rules = null))
                for ((label, rule) in rules) report(pair, name, "now$label", run(messages, pair, onMain, languages = true, rules = rule))
            }
        }
        if (only == null) time()
    }

    /** `SAME_ASK=en-es:say hello to|jow,...;en-fr:i|dont`: what each language and both together answer, to see why. */
    @Test
    fun `explain single words (opt in)`() {
        val ask = System.getenv("SAME_ASK")
        assumeTrue("set SAME_ASK, TYPEGRAIN_PACKS and TYPEGRAIN_TEXTS", ask != null && packs != null)
        for (one in ask!!.split(';')) {
            val (languages, before, typed) = Regex("([a-z-]+):([^|]*)\\|(.*)").matchEntire(one)!!.destructured
            println("ASK == $one")
            for (lang in languages.split('-')) if (lang !in TestData.shippedLanguages) load(lang, if (lang == "uk") "jcuken-uk" else "qwerty")
            val parts = languages.split('-').map { SharedLetters.Part(it, SimLanguage.load(it).corrector) }
            val words = before.split(' ').filter { it.isNotEmpty() }.asReversed()
            val previous = words.firstOrNull() ?: BigramModel.START
            fun show(r: com.github.dm17ryk.smartaikeyboard.engine.Corrector.Result) =
                "${r.autoCorrection} kept=${r.kept} known=${r.typedIsKnown} " + r.suggestions.take(4).map { "${it.text} %.1f".format(Locale.ROOT, it.score) }
            for (word in typed.split(',')) {
                println("ASK $word")
                for (p in parts) println("ASK   ${p.lang}: " + show(p.corrector.correct(word, previous)))
                SharedLetters(parts).reading(previous, previous, words, words).correct(word).let { println("ASK   both, ${it.part.lang}: " + show(it.result)) }
            }
        }
    }

    private fun variants(): List<Pair<String, SharedLetters.Rules>> = System.getenv("SAME_RULES").orEmpty().split(';').map { text ->
        val set = text.trim().split(' ').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').toDouble() }
        val d = SharedLetters.Rules()
        (if (set.isEmpty()) "" else " $text") to SharedLetters.Rules(
            set["decay"] ?: d.decay, set["wordCap"] ?: d.wordCap, set["cap"] ?: d.cap, set["order"] ?: d.order,
            set["ownPage"] ?: d.ownPage, set["missing"] ?: d.missing, set["rarer"] ?: d.rarer, set["common"] ?: d.common, set["margin"] ?: d.margin,
        )
    }

    private fun report(pair: MixedPair, name: String, way: String, tallies: Map<String, SimTally>) {
        for ((lang, t) in tallies) if (t.words > 0) {
            println("SAME ${pair.id} | $name | $lang | $way | ${t.words} words, ${t.typos} wrong, fixed %.1f%%, right words changed %.2f%%".format(Locale.ROOT, t.fixedPct, t.brokenPct))
            if (way == "alone") continue
            if ("frozen" in name) continue // to judge with, not to read
            val worse = (t.missedExamples + t.brokenExamples).groupingBy { it }.eachCount()
            val key = pair.id + name + lang
            if (way == "before") {
                worseBefore[key] = worse
                continue
            }
            val lost = worse.mapValues { (k, n) -> n - (worseBefore.getValue(key)[k] ?: 0) }.filterValues { it > 0 }
            // A slip that is itself a word of the other language is left alone by rule; the rest is what can be mended.
            val other = SimLanguage.load(pair.languages.first { it != lang }).corrector
            val (words, rest) = lost.entries.partition { (k, _) -> other.isKnown(k.substringAfter(": ").substringBefore(" -> ").trim('.', ',', '?', '!').lowercase(Locale.ROOT)) }
            for ((title, some) in listOf("a word of the other language" to words, "no word" to rest)) {
                println("   not right any more, $title (${some.sumOf { it.value }}): ${t.top(some.associate { it.key to it.value }, 45)}")
            }
        }
    }

    private val worseBefore = HashMap<String, Map<String, Int>>()

    /** [onePage]: everything is typed on the page of the pair's first language; else each word on the page of its own. */
    private fun run(messages: List<List<Word>>, pair: MixedPair, onePage: Boolean, languages: Boolean, rules: SharedLetters.Rules?): Map<String, SimTally> {
        val tallies = pair.languages.associateWith { SimTally(it, FittedTypist.NAME) }
        val correctorOf = { lang: String -> SimLanguage.load(lang).corrector }
        fun shared(page: String): SharedLetters? = rules?.let { r ->
            val own = LetterPlaces.of(page, SimLanguage.load(page).letterRows)
            SharedLetters((listOf(page) + (pair.languages - page)).map { SharedLetters.Part(it, correctorOf(it), ownPage = page != "en" && it != page, own::has) }, r)
        }
        val seen = pair.languages.associateWith { page ->
            fun of(lang: String) = SimLanguage.load(lang).let { l -> WordLanguage.Page(lang, LetterPlaces.of(lang, l.letterRows), null, lexicons[lang] ?: TestData.lexicon(lang)) }
            WordLanguage(of(page), (pair.languages - page).map(::of), correctorOf(page)::logProbOf)
        }
        val sharedOf = pair.languages.associateWith(::shared)
        for (seed in 1..2) {
            val rnd = Random(seed)
            val keyboards = pair.languages.associateWith { SimLanguage.load(it).keyboard() }
            val typists = pair.languages.associateWith { SimTypists.fitted(SimLanguage.load(it))(keyboards.getValue(it), rnd) }
            for (message in messages) {
                val first = if (onePage) pair.main else message[0].lang
                var page = first
                val strokes = ArrayList<Stroke>()
                val lost = HashSet<Int>()
                message.forEachIndexed { i, word ->
                    if (!onePage && word.lang != page) { page = word.lang; strokes += Stroke.Page(page) }
                    val text = if (i < message.lastIndex) word.typed + " " else word.typed
                    val typed = TypingSimulator.type(text, keyboards.getValue(page), typists.getValue(page))
                    if (typed.slips.any { it.kind == TypingSimulator.Slip.Kind.LOST }) lost += i
                    strokes += typed.strokes.dropLast(1)
                }
                strokes += Stroke.Space
                val raw = TypingSimulator.replay(strokes, first, correct = false, correctorOf = correctorOf).text
                val fixed = TypingSimulator.replay(
                    strokes, first, correct = true, { if (languages) seen.getValue(it) else null }, { sharedOf.getValue(it) }, correctorOf,
                ).text
                val intended = message.map { it.text }
                val before = TypingSimulator.align(intended, TypingSimulator.words(raw))
                val after = TypingSimulator.align(intended, TypingSimulator.words(fixed))
                message.forEachIndexed { i, word -> tallies.getValue(word.lang).add(word.text, before[i], after[i], i in lost) }
            }
        }
        return tallies
    }

    /** What one key costs: every start of every word asked for, as the strip asks, after the word before it. */
    private fun time() {
        load("es", "qwerty")
        for ((pair, text) in listOf(MixedPair("en", "es") to "en", MixedPair("en", "es") to "es", MixedPair("ru", "uk") to "ru", MixedPair("uk", "ru") to "uk")) {
            val parts = pair.languages.map { SharedLetters.Part(it, SimLanguage.load(it).corrector, ownPage = pair.main != "en" && it != pair.main) }
            val shared = SharedLetters(parts)
            val page = parts[0].corrector
            val asked = heldOut(text).take(120).flatMap { s ->
                s.flatMapIndexed { i, w -> (1..w.text.length).map { n -> Triple(w.text.take(n), s.take(i).map { it.text.trim('.', ',', '!', '?') }.asReversed(), i) } }
            }
            fun nanos(ask: (Triple<String, List<String>, Int>) -> Unit) = asked.map { a -> val t0 = System.nanoTime(); ask(a); System.nanoTime() - t0 }.sorted()
            for (round in 1..3) {
                val before = nanos { (word, words, _) -> page.correct(word, words.firstOrNull() ?: BigramModel.START) }
                val now = nanos { (word, words, _) ->
                    val previous = words.firstOrNull() ?: BigramModel.START
                    shared.reading(previous, previous, words.take(6), words.take(6)).correct(word)
                }
                fun ms(all: List<Long>, at: Double) = all[(all.size * at).toInt()] / 1e6
                if (round == 3) println("SAME time ${pair.id}, $text text, ${asked.size} keys: before %.2f ms median, %.2f mean, %.2f 95%%; now %.2f median, %.2f mean, %.2f 95%%".format(
                    Locale.ROOT, ms(before, 0.5), before.average() / 1e6, ms(before, 0.95), ms(now, 0.5), now.average() / 1e6, ms(now, 0.95)))
            }
        }
    }

    private fun heldOut(lang: String, wanted: (String) -> Boolean = { true }): List<List<Word>> {
        val all = File(texts, "$lang/tatoeba.$part.txt").readLines().filter { line -> '|' !in line && '·' !in line && line.count { it == ' ' } in 3..13 && wanted(line) }
        return all.filterIndexed { i, _ -> i % maxOf(1, all.size / sentences) == 0 }.take(sentences).map { s -> s.split(' ').filter { it.isNotEmpty() }.map { Word(it, lang) } }
    }

    private companion object {
        const val ON_MAIN = "text uk, on the Russian page"
    }

    private val lexicons = HashMap<String, Lexicon>()

    /** The pack of [lang] on [layout] as a language of the simulator, built as the app builds it. */
    private fun load(lang: String, layout: String) {
        val dir = File(System.getProperty("java.io.tmpdir"), "typegrain-pack-$lang").apply { deleteRecursively(); mkdirs(); deleteOnExit() }
        ZipFile(File(packs, "lang-$lang-1.zip")).use { zip ->
            for (entry in zip.entries()) if (!entry.isDirectory) {
                val to = File(dir, entry.name)
                require(to.canonicalPath.startsWith(dir.canonicalPath)) { entry.name }
                to.parentFile.mkdirs()
                zip.getInputStream(entry).use { from -> to.outputStream().use(from::copyTo) }
            }
        }
        val source = PackSource.load(dir, lang).let { checkNotNull(it.source) { "the app refuses the pack: ${it.result}" } }
        val file = File(TestData.moduleDir.absoluteFile.normalize().parentFile, "tools/langpacks/layouts/$layout.xml")
        val rows = TestData.letterRows(file)
        val shift = TestData.shiftKey(file)
        val misspellings = Languages.misspellings(source)
        val lexicon = checkNotNull(Languages.lexicon(source, misspellings) { _, _ -> }) { "the pack has no words" }
        lexicons[lang] = lexicon
        SimLanguage.add(SimLanguage(lang, rows, shift, emptyList(), null) {
            Languages.buildCorrector(
                source.rules, lexicon, rows, shift,
                bigrams = Languages.bigrams(source, lexicon),
                abbreviations = source.open(LanguageEntry.ABBREVIATIONS)?.use { Abbreviations.load(it) } ?: Abbreviations.EMPTY,
                misspellings = misspellings,
                properNouns = Languages.properNouns(source),
                spellingSlips = source.open(LanguageEntry.SPELLING)?.use { SpellingSlips.load(it) } ?: SpellingSlips.EMPTY,
            )
        })
        dir.deleteRecursively()
    }

    /** [word] as typed by one who never holds a key: "también" -> "tambien"; the ñ has no key on the English page either. */
    private fun plain(word: String) = Normalizer.normalize(word, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "")
}
