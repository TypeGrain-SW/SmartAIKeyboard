package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Russian nouns, verbs and adjectives the list had no form of, chosen by a rule (#788), from
 * tools/dict_paradigms/seeds/ru.txt: known in their usual forms, and the forms that would take a common word's
 * fixes left out.
 */
class RussianRuleWordsTest {
    private val ru = TestData.corrector("ru")

    @Test
    fun `the words of the log are known in their forms and stay as typed`() {
        val forms = listOf(
            "десктоп", "десктопа", "десктопу", "десктопом", "десктопе", "десктопы", "десктопов", "десктопам",
            "десктопами", "десктопах", "продувается", "продуваются", "продувался", "продувалась", "продувались",
            "продуваться", "маршрутка", "маршрутки", "кофемолка", "светодиод", "анализируется", "взвешивается",
        )
        assertEquals(emptyList<String>(), forms.filterNot(ru::isKnown))
        for (previous in listOf(null, "и")) {
            assertEquals("$previous", emptyList<String>(), forms.filter { ru.correct(it, previous).autoCorrection != null })
        }
    }

    @Test
    fun `everyday verbs and adjectives are known in their forms and stay as typed`() {
        val forms = listOf(
            "затупить", "затупил", "затупила", "затупили", "затупит", "затупят", "промокать", "промокает", "зарычал",
            "накидывает", "распиливать", "распиливаю", "перекачивает", "незатейливый", "незатейливая", "докучливые",
            "сердобольная", "рассыпчатый", "рассыпчатые", "зигзагообразный",
        )
        assertEquals(emptyList<String>(), forms.filterNot(ru::isKnown))
        for (previous in listOf(null, "и", "я", "он")) {
            assertEquals("$previous", emptyList<String>(), forms.filter { ru.correct(it, previous).autoCorrection != null })
        }
        for ((typed, meant) in listOf("затупмл" to "затупил", "перекачивпет" to "перекачивает", "рассыпчптый" to "рассыпчатый")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    /** The words of #1263, and seen forms of words the list had: participles, gerunds, superlatives (tools/dict_paradigms/seen). */
    @Test
    fun `the forms found missing in 1263 are known and stay as typed`() {
        val forms = (
            "подкопить подкопил подкопила подкопили подкоплю подкопит подкопим подкопят майнинг майнинга майнингу майнингом майнинге " +
            "смайлик смайликам смайликах согрев согрева согреву согревом согреве углублять углубляю углубляем углубляет углубляют " +
            "замёрзшая замерзшая владеющая принесший запутавшиеся ответившим бросившись отчаявшись мощнейшая"
            ).split(' ')
        assertEquals(emptyList<String>(), forms.filterNot(ru::isKnown))
        for (previous in listOf(null, "и")) {
            assertEquals("$previous", emptyList<String>(), forms.filter { ru.correct(it, previous).autoCorrection != null })
        }
        for ((typed, meant) in listOf("прдкопил" to "подкопил", "майнмнг" to "майнинг", "смайлткам" to "смайликам", "углубляпм" to "углубляем")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `every seen form is in the list, but for the excluded ones`() {
        val seen = words(File(tools, "seen/ru.txt").readLines(Charsets.UTF_8))
        assertTrue("${seen.size}", seen.size > 8000)
        assertEquals("a form twice", seen.size, seen.toSet().size)
        val listed = generated.toHashSet()
        assertEquals("run the generator", emptyList<String>(), seen.filter { it !in listed && it.fold() !in excluded })
        assertEquals("a \"ё\" the word does not have", emptyList<String>(), generated.filter { "ёдш" in it })  // "привёдший" for "приведший"
    }

    @Test
    fun `a slip in such a word is put right`() {
        for ((typed, meant) in listOf("десктрп" to "десктоп", "продувпются" to "продуваются", "кофемрлка" to "кофемолка")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `a common word keeps the fixes a rare form near it would take`() {
        for (form in listOf("двушка", "двушку", "зачес", "обираюсь", "обираемся", "обираетесь", "егоза", "быт") + SEEN_TOO_NEAR.map { it.first }) assertTrue(form, !ru.isKnown(form))
        for ((typed, meant) in listOf("зачес" to "зачем", "обираюсь" to "собираюсь", "обираемся" to "собираемся", "двушка" to "девушка", "двушку" to "девушку")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
        for ((typed, before, meant) in SEEN_TOO_NEAR) assertEquals("$typed after $before", meant, ru.correct(typed, before).autoCorrection)
    }

    @Test
    fun `a missed space or a misspelling near an added word is put right`() {
        // "мы" must not count as a prefix for the forms of "мыслиться" (Corrector.prefixWords).
        for ((typed, meant) in listOf("мызащищали" to "мы защищали", "мыизбавимся" to "мы избавимся", "часработали" to "час работали")) {
            assertEquals(typed, meant, ru.correct(typed, BigramModel.START).autoCorrection)
        }
        assertEquals("ты на", ru.correct("тына", "думал").autoCorrection)
        assertEquals("его за", ru.correct("егоза", "люблю").autoCorrection)
        for ((typed, meant) in listOf("экстроверт" to "экстраверт", "экстроверты" to "экстраверты")) {
            assertEquals(typed, meant, ru.correct(typed).autoCorrection)
        }
    }

    // The lists the generator reads and writes. A change of one without a new run of it fails here.
    private val tools = File(TestData.moduleDir, "../tools/dict_paradigms")
    private fun words(lines: List<String>) = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t').trim() }
    private fun String.fold() = replace('ё', 'е')
    private val seeds = File(tools, "seeds/ru.txt").readLines(Charsets.UTF_8)
    private val ruleSeeds = words(seeds.dropWhile { "chosen by a rule (#788)" !in it })
    private val verbSeeds = words(seeds.dropWhile { !it.startsWith("# Verbs (") }.drop(1).takeWhile { !it.startsWith("# Adjectives:") }).toSet()
    private val adjectiveSeeds = words(seeds.dropWhile { !it.startsWith("# Adjectives:") }).toSet()
    private val excluded = words(File(tools, "exclude/ru.txt").readLines(Charsets.UTF_8)).map { it.fold() }.toSet()
    private val dictionary = File(TestData.assetsDir, "dict/ru.txt").readLines(Charsets.UTF_8)
    private val generated = words(dictionary.dropWhile { !it.startsWith("#generated") }.drop(1).takeWhile { !it.startsWith("#generated") })

    @Test
    fun `every seed of the rule gives its forms`() {
        assertTrue("${ruleSeeds.size}", ruleSeeds.size > 2800)
        val all = words(seeds)
        assertEquals("seeds named twice", emptyList<String>(), all.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
        val listed = generated.toHashSet()
        assertEquals("the seed's own form is missing", emptyList<String>(), ruleSeeds.filter { it !in listed && it.fold() !in excluded })
        // Another form of the same stem; only a few words have none ("контральто") or change their stem ("клубень", "клубня").
        val sorted = generated.map { it.fold() }.distinct().sorted()
        val verbs = verbSeeds.map { it.fold() }.toSet()  // "сгрести", "сгреб"
        val alone = ruleSeeds.map { it.fold() }.filter { seed ->
            val stem = seed.dropLast(if (seed.endsWith("ся") || seed.endsWith("сь")) 5 else if (seed in verbs) 3 else 2).ifEmpty { seed }.let { if (it.length < 3) seed.take(3) else it }
            val from = sorted.binarySearch(stem).let { if (it < 0) -it - 1 else it }
            sorted.subList(from, sorted.size).asSequence().takeWhile { it.startsWith(stem) }.none { it != seed }
        }
        assertTrue("seeds with no other form: $alone", alone.size <= 10)
    }

    @Test
    fun `no excluded form is in the generated words or kept as typed`() {
        assertTrue("${excluded.size}", excluded.size > 700)
        assertEquals("excluded, but generated", emptyList<String>(), generated.filter { it.fold() in excluded })
        val spelling = File(TestData.assetsDir, "spelling/ru.txt").readLines(Charsets.UTF_8)
        val kept = words(spelling.dropWhile { !it.startsWith("# Real words the slip rule leaves as typed") })
        assertTrue("${kept.size}", kept.size > 5000)
        assertEquals("excluded, but kept as typed", emptyList<String>(), kept.filter { it.fold() in excluded })
        // Not the brand names after them, which another tool adds.
        val listed = (words(dictionary.takeWhile { !it.startsWith("#generated") }) + generated).toHashSet()
        assertEquals("kept as typed, but a word of the list: run the generator", emptyList<String>(), kept.filter { it in listed })
    }

    /** One slip of the fingers in each of the 2,000 most frequent words, the same on each run: none may become a word of the rule. */
    @Test
    fun `no everyday word loses to a word of the rule`() {
        val stems = ruleSeeds.map { it.fold() }.map { it.dropLast(if (it.endsWith("ся") || it.endsWith("сь")) 4 else 1) }.filter { it.length >= 4 }.toSet()
        val listed = generated.toHashSet()
        val verbsAndAdjectives = (verbSeeds + adjectiveSeeds).flatMap { ruleForms.getValue(it) }.toSet()
        fun added(word: String) = word in verbsAndAdjectives || (word in listed && word.fold().let { w -> (4..w.length).any { w.take(it) in stems } })
        val top = words(dictionary.takeWhile { !it.startsWith("#generated") }.take(20000)).filter { w -> w.length >= 4 && w.all { it in 'а'..'я' } }.take(2000)
        assertEquals(2000, top.size)
        val geometry = TestData.geometry("ru")
        val letters = TestData.letterRows("ru").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val random = Random(788)
        val lost = top.mapNotNull { word ->
            val typed = Typos.typo(word, Typos.pickOp(random, Typos.IN_WORD_WEIGHTS), geometry, letters, random) ?: word
            val now = if (typed == word) null else ru.correct(typed).autoCorrection
            "$typed ($word) -> $now".takeIf { typed != word && (added(typed) || (now != null && added(now))) }
        }
        assertEquals(emptyList<String>(), lost)
    }

    /** The forms the list got from each rule seed, by its stem and the usual endings. */
    private val ruleForms: Map<String, List<String>> by lazy {
        val byFold = generated.distinct().groupBy { it.fold() }
        ruleSeeds.associateWith { seed ->
            val s = seed.fold()
            val forms = when {
                seed in verbSeeds && !s.endsWith("ся") && !s.endsWith("сь") -> plainVerbForms(s)
                seed in adjectiveSeeds -> ADJECTIVE_ENDINGS.map { s.dropLast(2) + it }
                !s.endsWith("ся") && !s.endsWith("сь") -> (if (s.last() in "аяоеьйыи") s.dropLast(1) else s).let { stem -> NOUN_ENDINGS.map { stem + it } }
                s.endsWith("оваться") && s.length > 10 -> VERB_ENDINGS.map { s.dropLast(7) + "у" + it } + PAST_ENDINGS.map { s.dropLast(4) + it }
                s.length > 7 -> (VERB_ENDINGS + PAST_ENDINGS).map { s.dropLast(4) + it }
                else -> emptyList()
            }
            (forms + s).distinct().flatMap { byFold[it].orEmpty() }
        }
    }

    /** More than the real forms ("затупаю" too): only those of the list count. */
    private fun plainVerbForms(verb: String): List<String> =
        PRESENT_ENDINGS.flatMap { listOf(verb.dropLast(2) + it, verb.dropLast(3) + it) } + "ть л ла ло ли в".split(' ').map { verb.dropLast(2) + it } +
            (if (verb.endsWith("овать") || verb.endsWith("евать")) PRESENT_ENDINGS.flatMap { listOf(verb.dropLast(5) + "у" + it, verb.dropLast(5) + "ю" + it) } else emptyList())

    private val counts = dictionary.takeWhile { !it.startsWith("#generated") }.filter { !it.startsWith("#") }
        .associate { it.substringBefore('\t') to it.substringAfter('\t').trim().toDouble() }

    /** The uses of each recorded pair, by the pair with no space between its words. */
    private val pairs: Map<String, Int> by lazy {
        val uses = HashMap<String, Int>()
        File(TestData.assetsDir, "dict/ru.bigrams.txt").forEachLine(Charsets.UTF_8) { line ->
            if (!line.startsWith("#")) uses.merge(line.substringBefore('\t').replace(" ", ""), line.substringAfter('\t').trim().toInt(), ::maxOf)
        }
        uses
    }

    @Test
    fun `no form of the rule is two words often written together by a missed space`() {
        // The pair data holds 1 in 26 of the corpus: a pair seen 20 times there loses 5 spaces, at 1 in 100.
        assertEquals(emptyList<String>(), (ruleForms.values.flatten().distinct() - PAIRS_THAT_ARE_WORDS).filter { (pairs[it] ?: 0) > 20 })
    }

    /** Forms older than the rule (#1213): "ане" is "а не", and a "не" written together is two words. */
    @Test
    fun `a rare form that hides a missed space is put right`() {
        for ((typed, meant) in listOf(
            "выбудете" to "вы будете", "ненужны" to "не нужны", "ненужна" to "не нужна", "ненужен" to "не нужен",
        )) for (previous in listOf(BigramModel.START, "если", "что")) assertEquals("$previous $typed", meant, ru.correct(typed, previous).autoCorrection)
        for (previous in listOf(BigramModel.START, "ну")) assertEquals("$previous", "а не", ru.correct("ане", previous).autoCorrection)
        for (previous in listOf("и", "вот", "если", null)) {
            val result = ru.correct("ане", previous)
            assertEquals("$previous", "а не", result.autoCorrection ?: result.suggestions.first().text)
        }
    }

    /**
     * The real words among the forms that are a recorded pair stay: "мы согнём" is not "мы с огнём" (#1213). None is split,
     * and none is changed into another word, but for the changes of KNOWN_CHANGES, which are wrong too.
     */
    @Test
    fun `a real form typed right where it belongs is not changed`() {
        val lines = File(TestData.resourceDir, "words/real_forms_ru.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue("${lines.size}", lines.size > 70)
        val named = TestData.corrector("ru", withNames = true)
        val changed = lines.flatMap { line ->
            val (form, before) = line.split('\t')
            before.split(' ').mapNotNull { previous ->
                named.correct(form, previous.takeIf { it != "-" }).autoCorrection?.let { "$previous $form -> $it" }
            }
        }
        assertEquals("changed where typed right", emptyList<String>(), (changed - KNOWN_CHANGES).sorted())
        assertEquals("not changed any more, take it off the list", emptyList<String>(), (KNOWN_CHANGES - changed.toSet()).sorted())
    }

    @Test
    fun `no generated form is two words often written together by a missed space, but for those people write`() {
        val many = generated.distinct().filter { (pairs[it] ?: 0) > 20 }.toSet()
        // New here: a form rarer than its missed spaces goes to exclude/ru.txt (README.md), any other one to the list.
        assertEquals(emptyList<String>(), (many - PAIRS_THAT_ARE_WORDS).sorted())
        assertEquals("not generated any more, take it off the list", emptyList<String>(), (PAIRS_THAT_ARE_WORDS - many).sorted())
    }

    @Test
    fun `no word of the rule takes more from common words than it is used`() {
        val uses = seeds.filter { it.isNotBlank() && !it.startsWith("#") }.associate { l -> l.split('\t').let { it[0] to it[1].toDouble() } }
        val geometry = TestData.geometry("ru")
        val letters = TestData.letterRows("ru").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val forms = ruleForms.values.flatten().toSet()
        // The slips of the common words that land on a form, as often as a typist makes them: 6 words in 100 have one.
        val landing = HashMap<String, MutableMap<String, Double>>()
        for ((word, count) in counts) if (count >= 1000 && word.length > 2) {
            val random = Random(word.hashCode())
            repeat(SLIPS) {
                val typed = Typos.typo(word, Typos.pickOp(random, Typos.IN_WORD_WEIGHTS), geometry, letters, random)
                if (typed != null && typed in forms) landing.getOrPut(typed) { HashMap() }.merge(word, count * 0.06 / SLIPS, Double::plus)
            }
        }
        assertTrue("${landing.size}", landing.size > 50)
        val before = TestData.correctorLeaving("ru", forms)
        val taken = landing.mapValues { (form, from) -> before.correct(form).autoCorrection.let { from[it] ?: 0.0 } }
        val dear = ruleForms.mapNotNull { (seed, own) ->
            val sum = own.distinctBy { it.fold() }.sumOf { taken[it] ?: 0.0 }
            "$seed takes %.1f, used %.0f: %s".format(sum, uses.getValue(seed), own.filter { (taken[it] ?: 0.0) > 0 }).takeIf { sum >= 5 && sum > uses.getValue(seed) }
        }
        assertEquals(emptyList<String>(), dear)
    }

    /** A word that starts 20 words of the list counts as a prefix, and its missed spaces are only offered (#369). */
    @Test
    fun `the common words that count as a prefix are the known ones`() {
        val prefixes = Corrector.prefixWords(TestData.lexicon("ru"), Corrector.Config().prefixWords).filter { (counts[it] ?: 0.0) >= 2000 }
        // New here: take the rarest new forms out (exclude/ru.txt), or add the word if they are worth more than its missed spaces.
        assertEquals(emptyList<String>(), (prefixes - COMMON_PREFIXES).sorted())
        assertEquals("no prefix any more, take it off the list", emptyList<String>(), (COMMON_PREFIXES - prefixes.toSet()).sorted())
    }

    private companion object {
        const val SLIPS = 300
val NOUN_ENDINGS = " а я у ю о е ы и ь й ой ей ом ем ью ов ев ам ям ами ями ах ях".split(' ')
        val VERB_ENDINGS = "юсь ешься ется емся етесь ются йся йтесь ясь".split(' ')
        val PAST_ENDINGS = "ться лся лась лось лись".split(' ')
        val PRESENT_ENDINGS = "ю у ешь ишь ет ит ем им ете ите ют ут ят ат й йте и ь ьте".split(' ')
        val ADJECTIVE_ENDINGS = "ый ий ой ая яя ое ее ые ие ого его ому ему ым им ом ем ей ую юю ых их ыми ими".split(' ')

        /** Real forms typed right that the keyboard changes into another word today: wrong, and not mended yet (the same before the verbs of #788). */
        val KNOWN_CHANGES = (
            "с амой -> мамой; эти амы -> дамы; у амы -> мамы; " +
            "к асам -> часам; по асам -> часам; <s> вводу -> воду; в вводу -> воду; на вводу -> воду; " +
            "за вводу -> воду; к вводу -> выводу; по вводу -> воду; по вторниками -> вторникам; мы выели -> вели; " +
            "все выели -> вели; она делана -> сделана; работа делана -> сделана; " +
            "<s> ивам -> вам; к ивам -> вам; по ивам -> вам; благодаря ивам -> вам; я искажу -> скажу; не искажу -> скажу; " +
            "в кеде -> еде; о кеде -> еде; к кеде -> еде; эти номы -> нормы; " +
            "он пожалело -> пожалел; по средами -> средам; на ужи -> ужин; за ужи -> ужин; он упомянуло -> упомянул; " +
            "по ядам -> рядам"
            ).split("; ").toSet()

        /** Forms of #1263 that took the fix of a far more common word: as typed, the word before, what is meant. */
        val SEEN_TOO_NEAR = listOf(Triple("матерю", null, "матерью"), Triple("материт", null, "матери"), Triple("материла", null, "материал"),
            Triple("поймам", "мы", "поймаем"), Triple("постое", "это", "простое"), Triple("целю", "я", "целую"))

        /** Generated forms that are a recorded pair too, and stay: they are real words (#788, #1213). */
        val PAIRS_THAT_ARE_WORDS = (
            "аза амой амы анам асам былая быстроты вводе вводу веде вменю водно всели выбывали вывернулись выговорили " +
            "выговорите выедете выедите выели выесть выждали вымоете выпросили выпросите выработаете выскажете " +
            "высмеете выспрашиваете выспрашивали высчитаете вычитаете вычитали далей делана детине домене домна " +
            "заправило затри ивам ивы ион кеде кокну летно летя литы мамане меняя моги могучем мысами навесь наеду " +
            "нареку недруг неженаты нежил неидеален неона несилён неуверены неумел неучи нов номы обедая папане поводе " +
            "погод поданным подумало пожалело поняло поря посей почтив рази разно разув разя рассказало рассказывало " +
            "сглазу согнём спалив стечением сходив томатам томили томим томна томно томя туту тычем ужи ужиная ушив " +
            "ядам яза"
            ).split(' ').toSet()

        /** "небо" came with "небожитель" (#788): the word is worth as much as the missed spaces. */
        val COMMON_PREFIXES = (
            "ад ай ак ам бал бар бара без бен би бо бог бой бы вас везде вес вечно видео вино вне во волос вор вот все вы " +
            "выбор выше да двух де ди до добро док долго дон же живо жил за зад зак закон зале зато земле земля зло зуб игр " +
            "из изо им ин ка кан кино ко ком коп кот ла легко лес ли лице лу ма мак мало мам ме мен мер место меч ми мило " +
            "мимо мин много мо на над надо нас не небо ней нем нет ни ниже но ну нью об обе обо ого один одно ок от отце ох " +
            "пап пара перед по под пока пол поле полно полу пор пора порно после пост право при приду приз про прямо псих " +
            "пяти равно рад радио раз разве разу роз роман сам само сан свое се семи си слово со сок спи стал стар сто су " +
            "супер та те теле тело тепло тех ти то том трех три трёх ту ум ума уме ура фото фу ха хи хо цвет цели че чисто " +
            "чудо чё шести эд эл"
            ).split(' ').toSet()
    }
}
