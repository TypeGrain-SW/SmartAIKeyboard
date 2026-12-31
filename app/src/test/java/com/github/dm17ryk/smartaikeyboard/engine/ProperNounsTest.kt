package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.CommittedWord
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** tools/make_proper_nouns.py COMMON_RANK: the dictionary's most frequent words, the ones people type. */
private const val COMMON_RANK = 20000

/** tools/make_proper_nouns.py WIKIDATA_MARKER: the brand names after it (#678). */
private const val BRAND_MARKER = "#generated brand names"

/** tools/make_proper_nouns.py PLACE_WORDS_START: the ordinary words of places after it (#731), which end the dictionary. */
private const val PLACE_WORDS_MARKER = "#generated words of places"

/**
 * Proper nouns typed in lower case get their capitals (#370): countries, cities, companies, people's
 * names, and in English weekdays, months, languages and nationalities. Words that are also ordinary
 * words are only offered. Real names of countries, cities and companies from the app's lists
 * (assets/names); made-up words for the rules themselves.
 */
class ProperNounsTest {

    private val en = TestData.corrector("en", withNames = true)
    private val ru = TestData.corrector("ru", withNames = true)

    // ------------------------------------------------------------ the lists

    @Test
    fun `english and russian have a list, hebrew has no letter case and none`() {
        assertTrue(TestData.properNouns("en").size >= 1000)
        assertTrue(TestData.properNouns("ru").size >= 500)
        assertFalse(File(TestData.moduleDir, "src/main/assets/names/he.txt").exists())
    }

    @Test
    fun `every listed form is a dictionary word, and every entry has a capital`() {
        for (lang in listOf("en", "ru")) {
            val lexicon = TestData.lexicon(lang)
            val file = File(TestData.moduleDir, "src/main/assets/names/$lang.txt")
            val forms = listedForms(file)
            for (form in forms) {
                assertTrue("$lang: $form", form.any(Char::isUpperCase))
                assertTrue("$lang: $form is not in the dictionary", lexicon.contains(form.lowercase()))
            }
        }
    }

    // ------------------------------------------------------------ real names

    @Test
    fun `english names typed in lower case get their capitals`() {
        for ((typed, name) in listOf(
            "paris" to "Paris", "london" to "London", "germany" to "Germany", "japan" to "Japan",
            "facebook" to "Facebook", "youtube" to "YouTube", "microsoft" to "Microsoft",
        )) {
            val result = en.correct(typed, "in")
            assertEquals(typed, name, result.autoCorrection)
            assertTrue(typed, result.capitalized)
            assertEquals("the strip leads with $name", name, result.suggestions.first().text)
        }
    }

    @Test
    fun `english capitalises weekdays, months, languages, nationalities and I`() {
        for ((typed, name) in listOf(
            "monday" to "Monday", "friday" to "Friday", "april" to "April", "september" to "September",
            "english" to "English", "french" to "French", "russian" to "Russian", "american" to "American",
            "i" to "I",
        )) {
            assertEquals(typed, name, en.correct(typed, "on").autoCorrection)
        }
    }

    @Test
    fun `the english I gets its capital at a sentence start and inside a sentence (#1119)`() {
        for (previous in listOf(null, BigramModel.START, "and", "when")) {
            assertEquals("after $previous", "I", en.correct("i", previous).autoCorrection)
        }
    }

    @Test
    fun `russian names and their forms get their capitals, its weekdays, months and languages do not`() {
        for ((typed, name) in listOf(
            "москва" to "Москва", "москве" to "Москве", "россии" to "России", "париже" to "Париже",
            "германии" to "Германии", "лондоне" to "Лондоне", "европы" to "Европы",
        )) {
            assertEquals(typed, name, ru.correct(typed, "в").autoCorrection)
        }
        for (word in listOf("понедельник", "пятницу", "апреле", "английский", "русский", "французский")) {
            assertNull(word, ru.correct(word, "в").autoCorrection)
        }
    }

    @Test
    fun `a typo of a name is corrected to the name with its capitals`() {
        val result = en.correct("parsi", "in")
        assertEquals("Paris", result.autoCorrection)
        assertTrue(result.capitalized)
        assertEquals("Москве", ru.correct("москвк", "в").autoCorrection)
    }

    /**
     * Wikidata lists other spellings of a brand as aliases (#678): with no Russian label to go by, the
     * misspelt ones ("Фольцваген", "Уайлдберрид") came in as names and dictionary words, so the keyboard
     * kept the typo. Only the spelling to trust goes in (tools/make_proper_nouns.py trusted_spellings).
     */
    @Test
    fun `a misspelt alias of a brand is no word, and the brand is its fix or first on the strip`() {
        val typos = listOf("фольцваген", "уайлдберрид", "микрософт", "люфтганза", "интэл", "тоёта", "хундай", "нвидиа", "ексонмобил")
        for (word in typos) {
            assertFalse(word, ru.isKnown(word))
        }
        for (word in listOf("фольксваген", "вайлдберриз", "майкрософт", "люфтханза", "интел", "тойота", "хендай")) {
            assertTrue(word, ru.isKnown(word))
        }
        // "Фольксваген" is only offered as a name (" ?"), so its case may stay.
        val result = ru.correct("фольцваген", "мой")
        val fixed = result.autoCorrection ?: result.suggestions.first().text
        assertEquals(result.suggestions.toString(), "фольксваген", fixed.lowercase())
    }

    /**
     * A brand one slip from a frequent word is no word (#678 review): "claas" stays a typo of "class",
     * "chery" of "cherry", "academi" of "academic", "hattrick" of "hat trick".
     */
    @Test
    fun `a brand one slip from a frequent word is not added to the dictionary`() {
        for (word in listOf("claas", "chery", "academi", "hattrick")) {
            assertFalse(word, en.isKnown(word))
        }
    }

    /**
     * The four lists tools/make_proper_nouns.py writes with the Wikidata snapshot (#678): names/en.txt,
     * names/ru.txt and the brand blocks of dict/en.txt and dict/ru.txt. Wikidata alone never makes a
     * word of the dictionary a name put in by itself ("оранж", "трансформеры"): the dictionary is in lower
     * case, so it cannot tell. Every such name has a proof the tool wrote (tools/make_proper_nouns_out):
     * the Tatoeba counts, a name dictionary, or a sure name of the hand list.
     */
    @Test
    fun `a brand of the snapshot that is a word of the dictionary is a name only with a proof`() {
        val root = TestData.moduleDir.canonicalFile.parentFile
        val spellings = listOf("brands.tsv", "brands_more.tsv").flatMap { File(root, "tools/wikidata_names/$it").readLines(Charsets.UTF_8) }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .flatMap { line ->
                val cells = line.split('\t')
                listOf(cells.getOrElse(2) { "" }, cells.getOrElse(3) { "" }) + cells.getOrElse(4) { "" }.split('|')
            }
            .filter { it.isNotEmpty() }.map { it.lowercase() }.toHashSet()
        val proofKinds = listOf("counts:", "OpenCorpora:", "en_US:", "hand list ")
        for (lang in listOf("en", "ru")) {
            val words = HashSet<String>()
            val block = HashSet<String>()
            val placeWords = HashSet<String>()
            var inBlock = false
            var inPlaceWords = false
            File(TestData.moduleDir, "src/main/assets/dict/$lang.txt").forEachLine(Charsets.UTF_8) { line ->
                when {
                    line.startsWith(BRAND_MARKER) -> inBlock = true
                    line.startsWith(PLACE_WORDS_MARKER) -> inPlaceWords = true
                    line.startsWith("#") || line.isBlank() -> Unit
                    inPlaceWords -> placeWords += line.substringBefore('\t')
                    inBlock -> block += line.substringBefore('\t')
                    else -> words += line.substringBefore('\t')
                }
            }
            val entries = File(TestData.moduleDir, "src/main/assets/names/$lang.txt").readLines(Charsets.UTF_8)
                .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() && !it.startsWith("@") }
                .map { it.split(Regex("\\s+")) }
                .associate { it[0].lowercase() to (it[0] to it.getOrElse(1) { "" }) }
            val proofs = File(root, "tools/make_proper_nouns_out/proofs_$lang.txt").readLines(Charsets.UTF_8)
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .associate { it.substringBefore('\t') to it.substringAfter('\t', "") }
            val unproved = entries.values.filter { (form, mark) ->
                mark.isEmpty() && form.lowercase() in words && form.lowercase() in spellings && form !in proofs
            }.map { it.first }
            assertTrue("$lang: names with no proof: $unproved", unproved.isEmpty())
            for ((form, why) in proofs) {
                assertEquals("$lang: $form is proved, so it is a name", form to "", entries[form.lowercase()])
                assertTrue("$lang: $form: $why", proofKinds.any { why.startsWith(it) })
            }
            assertTrue(lang, block.isNotEmpty())
            for (word in block) {
                assertFalse("$lang: $word of the brand block is a word of the list", word in words)
                assertTrue("$lang: $word of the brand block is listed", word in entries)
            }
            // The words of places (#731) are ordinary words: in lower case, new, and on no list.
            for (word in placeWords) {
                assertEquals("$lang: $word", word.lowercase(), word)
                assertFalse("$lang: $word of the places' words is a word of the dictionary", word in words || word in block)
                assertFalse("$lang: $word of the places' words is listed", word in entries)
            }
        }
    }

    @Test
    fun `words that are also ordinary words are never capitalised by themselves`() {
        for (word in listOf("turkey", "apple", "bill", "may", "will", "march", "mark", "rose", "hope", "china", "polish")) {
            val auto = en.correct(word, "the").autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
        for (word in listOf("надежда", "роза", "вера", "любовь", "том", "тому", "мир", "слава", "лев")) {
            val auto = ru.correct(word, "и").autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
    }

    @Test
    fun `no form of the noun том (volume) is put in as the name Tom`() {
        // "во втором томе", "с первым томом": Tatoeba writes them far more often about Tom.
        val list = TestData.properNouns("ru")
        for (form in listOf("том", "тома", "тому", "томом", "томе", "томов", "томам", "томами", "томах")) {
            val entry = list.lookup(form)
            assertTrue("$form is put in by itself", entry == null || entry.ambiguous)
        }
        assertNull(ru.correct("томе", "втором").autoCorrection)
        assertNull(ru.correct("томом", "первым").autoCorrection)
    }

    @Test
    fun `names that are also everyday words are only offered`() {
        // Listed by the counts, but ordinary words outside Tatoeba's sentences (tools/make_proper_nouns.py).
        val ruList = TestData.properNouns("ru")
        for (word in listOf("грека", "кубы", "лили", "стрелец", "медведицу", "соединённые", "боб", "боба", "бобом")) {
            val entry = ruList.lookup(word)
            assertTrue("$word is put in by itself", entry == null || entry.ambiguous)
            assertNull(word, ru.correct(word, "и").autoCorrection)
        }
        val enList = TestData.properNouns("en")
        for (word in listOf(
            "valentine", "titan", "jubilee", "inquisition", "pantheon", "coliseum", "cupid", "hadron",
            "westerners", "orientals", "republicans", "chile", "franks", "swede", "afghan", "ripper", "amazon",
            "martian", "mu", "ph", "dolly", "sierra",
        )) {
            val entry = enList.lookup(word)
            assertTrue("$word is put in by itself", entry == null || entry.ambiguous)
            val auto = en.correct(word, "the").autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
        // «боб», a bean: "один боб", "с бобом".
        assertNull(ru.correct("боб", "один").autoCorrection)
        assertNull(ru.correct("бобом", "с").autoCorrection)
        assertTrue("Бобом" in shownOnStrip(ru.correct("бобом", "с")))
        // Real names stay names.
        assertEquals("Томасом", ru.correct("томасом", "с").autoCorrection)
        assertEquals("Марком", ru.correct("марком", "с").autoCorrection)
        assertEquals("Китае", ru.correct("китае", "в").autoCorrection)
        assertEquals("Victoria", en.correct("victoria", "and").autoCorrection)
    }

    @Test
    fun `вене (in a vein) is never put in as Вене (in Vienna), only offered`() {
        // «кровь в вене»: the dative and prepositional of «вена» (a vein), written in lower case.
        val list = TestData.properNouns("ru")
        for (form in listOf("вена", "вены", "вене", "вену", "веной", "вен", "венам", "венами", "венах")) {
            val entry = list.lookup(form)
            assertTrue("$form is put in by itself", entry == null || entry.ambiguous)
        }
        assertTrue("вене is listed", list.lookup("вене") != null)
        val c = TestData.corrector("ru", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        "кровь в вене ".forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }
        assertEquals("кровь в вене ", editor.toString())
        // Still one tap away for the city.
        val result = ru.correct("вене", "в")
        assertNull(result.autoCorrection)
        assertTrue("Вене" in shownOnStrip(result))
    }

    @Test
    fun `машу, перу and сахары are everyday words, only offered as names`() {
        // «машу рукой» (I wave), «к перу» (a pen), «простые сахары» (sugars); Машу, Перу, Сахары.
        val list = TestData.properNouns("ru")
        for (form in listOf("машу", "перу", "сахары")) {
            val entry = list.lookup(form)
            assertTrue("$form is listed", entry != null)
            assertTrue("$form is put in by itself", entry!!.ambiguous)
        }
        val c = TestData.corrector("ru", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        "я машу рукой ".forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }
        assertEquals("я машу рукой ", editor.toString())
        // Still one tap away for Masha.
        val result = ru.correct("машу", "я")
        assertNull(result.autoCorrection)
        assertTrue("Машу" in shownOnStrip(result))
    }

    @Test
    fun `unit names that are also people's names are only offered`() {
        // "a force of one newton", "a field of one tesla": unit names are written in lower case.
        val units = mapOf(
            "en" to listOf(
                "ampere", "amperes", "volt", "volts", "watt", "watts", "joule", "joules", "kelvin", "kelvins",
                "hertz", "pascal", "pascals", "ohm", "ohms", "coulomb", "coulombs", "henry", "henries", "henrys",
                "weber", "webers", "siemens", "tesla", "teslas", "newton", "newtons", "farad", "farads",
                "gray", "grays", "sievert", "sieverts", "becquerel", "becquerels", "gauss", "curie", "curies",
            ),
            "ru" to listOf(
                "ампер", "ампера", "амперов", "вольт", "вольта", "ватт", "ватта", "джоуль", "джоуля", "джоулей",
                "кельвин", "кельвина", "герц", "герца", "паскаль", "паскаля", "ом", "ома", "кулон", "кулона",
                "генри", "вебер", "вебера", "сименс", "тесла", "теслы", "ньютон", "ньютона", "ньютонов",
                "фарад", "фарада", "грей", "грея", "зиверт", "зиверта", "беккерель", "беккереля", "гаусс",
                "гаусса", "кюри",
            ),
        )
        for ((lang, words) in units) {
            val list = TestData.properNouns(lang)
            for (word in words) {
                val entry = list.lookup(word)
                assertTrue("$lang: $word is put in by itself", entry == null || entry.ambiguous)
            }
        }
        for ((lang, word, before) in listOf(
            Triple("en", "newton", "one"), Triple("en", "tesla", "one"), Triple("en", "henry", "one"), Triple("en", "curie", "one"),
            Triple("ru", "ньютон", "один"), Triple("ru", "ньютона", "два"), Triple("ru", "генри", "один"), Triple("ru", "кюри", "один"),
        )) {
            assertTrue("$word is listed", TestData.properNouns(lang).lookup(word) != null)
            val auto = (if (lang == "en") en else ru).correct(word, before).autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
        // Still one tap away for the people: Newton's laws, Nikola Tesla.
        assertTrue("Newton" in shownOnStrip(en.correct("newton", "isaac")))
        // Names that are no unit stay names; so do the scales written with a capital.
        assertEquals("Celsius", en.correct("celsius", "degrees").autoCorrection)
        assertEquals("Einstein", en.correct("einstein", "albert").autoCorrection)
    }

    @Test
    fun `frequent words that are also names are never put in as names by themselves`() {
        // Words of the dictionary's top 20,000 that are names too (tools/make_proper_nouns.py: COMMON_RANK,
        // OFFER_ONLY, the counts): "explore the dungeons", "tax dodgers", "the scent of musk".
        val enList = TestData.properNouns("en")
        for (word in listOf(
            "dungeons", "dodgers", "bill", "mark", "rose", "grace", "hope", "may", "will", "china", "turkey",
            "musk", "zeppelin", "regency", "babel", "ottomans", "sanders", "hanks", "gospels", "xi", "souk",
        )) {
            val entry = enList.lookup(word)
            assertTrue("$word is put in by itself", entry == null || entry.ambiguous)
            val auto = en.correct(word, "the").autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
        assertTrue("Dungeons" in shownOnStrip(en.correct("dungeons", "the")))
        val ruList = TestData.properNouns("ru")
        for (word in listOf("бордо", "коллегии", "олимпийские", "бора", "иуда", "квинта")) {
            val entry = ruList.lookup(word)
            assertTrue("$word is put in by itself", entry == null || entry.ambiguous)
        }
    }

    @Test
    fun `no name put in by itself is a frequent word written in lower case in the held-out sentences`() {
        // The held-out sentences (every 50th of Tatoeba's) were never counted by tools/make_proper_nouns.py:
        // a frequent word of the dictionary (its top 20,000) that a name in the list stands for, or (in
        // English) the name's other number ("dungeon" of "Dungeons"), is not written there in lower case
        // as often as with a capital.
        val joiner = Regex("^[ ,]*$|^[-'’]$")
        for (lang in listOf("en", "ru")) {
            val lower = HashMap<String, Int>()
            val capital = HashMap<String, Int>()
            File(TestData.resourceDir, "eval/sentences_$lang.txt").forEachLine(Charsets.UTF_8) { text ->
                var end = -1
                for (m in Regex("\\p{L}+").findAll(text)) {
                    val gap = if (end < 0) null else text.substring(end, m.range.first)
                    end = m.range.last + 1
                    if (gap == null || !joiner.matches(gap)) continue
                    val token = m.value
                    val key = token.lowercase()
                    if (token == key) lower.merge(key, 1, Int::plus)
                    else if (token.length == 1 || token != token.uppercase()) capital.merge(key, 1, Int::plus)
                }
            }
            val frequent = File(TestData.moduleDir, "src/main/assets/dict/$lang.txt").useLines(Charsets.UTF_8) { lines ->
                lines.take(COMMON_RANK).map { it.substringBefore('\t') }.toHashSet()
            }
            val list = TestData.properNouns(lang)
            val names = listedForms(File(TestData.moduleDir, "src/main/assets/names/$lang.txt"))
                .filter { !list.lookup(it)!!.ambiguous }
            assertTrue(lang, names.size >= 1000)
            for (name in names) {
                val key = name.lowercase()
                for (form in setOf(key) + (if (lang == "en") englishNumberForms(key) else emptySet())) {
                    if (form !in frequent) continue
                    val low = lower[form] ?: 0
                    assertTrue("$lang: $name ($form) is a word in lower case $low times", low == 0 || low < (capital[form] ?: 0))
                }
            }
        }
    }

    /**
     * The written forms a names file lists: every line but comments, the "@name-after" cue lines (#643)
     * and the names kept only for a capital typed by hand (" ^", #743), which are no entries.
     */
    private fun listedForms(file: File): List<String> =
        file.readLines(Charsets.UTF_8).map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() && !it.startsWith("@") }.map { it.split(Regex("\\s+")) }
            .filter { it.getOrNull(1) != "^" }.map { it[0] }

    /** tools/make_proper_nouns.py english_number_forms: "dungeons" -> "dungeon", "dodger" -> "dodgers". */
    private fun englishNumberForms(key: String): Set<String> {
        val es = listOf("s", "x", "z", "ch", "sh")
        val forms = HashSet<String>()
        when {
            key.endsWith("ies") -> forms += key.dropLast(3) + "y"
            key.endsWith("es") && es.any { key.dropLast(2).endsWith(it) } -> forms += key.dropLast(2)
            key.endsWith("s") && listOf("ss", "us", "is").none { key.endsWith(it) } -> forms += key.dropLast(1)
        }
        if (!key.endsWith("s")) {
            forms += when {
                key.endsWith("y") && key.length > 1 && key[key.length - 2] !in "aeiou" -> key.dropLast(1) + "ies"
                es.any { key.endsWith(it) } -> key + "es"
                else -> key + "s"
            }
        }
        return forms.filter { it.length >= 4 }.toSet()
    }

    @Test
    fun `adjectives that are part of names are ordinary words on their own, only offered`() {
        for (word in listOf("южную", "северную", "соединённых", "объединенных", "млечный", "полярную", "нобелевской")) {
            val result = ru.correct(word, "на")
            assertNull(word, result.autoCorrection)
        }
        for (word in listOf("new", "north", "western", "great", "pacific")) {
            val auto = en.correct(word, "a").autoCorrection
            assertTrue("$word -> $auto", auto == null || auto.first().isLowerCase())
        }
        assertTrue("Южную" in shownOnStrip(ru.correct("южную", "в")))
        // Every form of these adjectives in the list is offered only (tools/make_proper_nouns.py, ADJECTIVE_STEMS).
        val stems = Regex("^(южн|северн|западн|восточн|центральн|средн|верхн|нижн|ближн|дальн|нов|стар|велик|больш|мал|красн|бел|чёрн|черн|зелён|зелен|син|золот|свят)(ый|ий|ой|ая|яя|ую|юю|ое|ее|ого|его|ому|ему|ом|ем|ым|им|ых|их|ыми|ими)$")
        val list = TestData.properNouns("ru")
        val forms = listedForms(File(TestData.moduleDir, "src/main/assets/names/ru.txt"))
        for (form in forms.filter { stems.matches(it.lowercase()) }) {
            assertTrue("$form is put in by itself", list.lookup(form)!!.ambiguous)
        }
    }

    @Test
    fun `a name that is also an ordinary word is offered on the strip`() {
        assertTrue("Turkey" in shownOnStrip(en.correct("turkey", "to")))
        assertTrue("Чили" in shownOnStrip(ru.correct("чили", "в")))
    }

    @Test
    fun `a name typed with its capital, or all in capitals, stays as typed`() {
        assertNull(en.correct("Paris", "in").autoCorrection)
        assertNull(en.correct("PARIS", "in").autoCorrection)
        assertNull(ru.correct("Москве", "в").autoCorrection)
    }

    @Test
    fun `at the start of a sentence the written form wins over the shifted letter`() {
        assertEquals("YouTube", en.correct("Youtube", BigramModel.START).autoCorrection)
    }

    @Test
    fun `a capitalised word inside a sentence, kept as a likely name (#108), still gets its inner capitals`() {
        assertEquals("YouTube", en.correct("Youtube", "on").autoCorrection)
        assertNull(en.correct("Paris", "to").autoCorrection)
    }

    @Test
    fun `hebrew, which has no capitals, is unaffected`() {
        val plain = TestData.corrector("he")
        val named = TestData.corrector("he", withNames = true)
        for (word in listOf("שלום", "ישראל", "תל", "אביב")) assertEquals(word, plain.correct(word), named.correct(word))
    }

    @Test
    fun `without a list nothing changes`() {
        assertNull(TestData.corrector("en").correct("paris", "in").autoCorrection)
    }

    // ------------------------------------------------------------ the user's choices

    @Test
    fun `the setting off leaves every word in the case typed`() {
        val c = TestData.corrector("en", withNames = true)
        c.capitalizeNames = false
        assertNull(c.correct("paris", "in").autoCorrection)
        assertTrue(c.correct("paris", "in").suggestions.none { it.text == "Paris" })
        c.capitalizeNames = true
        assertEquals("Paris", c.correct("paris", "in").autoCorrection)
    }

    @Test
    fun `a name kept in lower case is only offered from then on`() {
        val c = TestData.corrector("en", withNames = true)
        c.addUserWord("paris", WordSource.UNDO)
        val result = c.correct("paris", "in")
        assertNull(result.autoCorrection)
        assertTrue("Paris" in shownOnStrip(result))
    }

    @Test
    fun `a typo of a name kept in lower case is corrected without the capitals`() {
        val c = TestData.corrector("en", withNames = true)
        c.addUserWord("paris", WordSource.UNDO)
        val result = c.correct("parsi", "in")
        assertEquals("the spelling fix stays", "paris", result.autoCorrection)
        assertFalse(result.capitalized)
        assertTrue("the name is still offered", "Paris" in shownOnStrip(result))
    }

    @Test
    fun `undoing a capitalisation keeps the word in lower case from then on`() {
        val c = TestData.corrector("en", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        fun type(s: String) = s.forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }

        type("in paris ")
        assertEquals("in Paris ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("in paris", editor.toString())
        type(" and paris ")
        assertEquals("in paris and paris ", editor.toString())
        // A typo of it later is corrected, still without the capitals taken back.
        type("or parsi ")
        assertEquals("in paris and paris or paris ", editor.toString())
        // Still offered on the strip, so it is one tap away.
        assertTrue("Paris" in shownOnStrip(c.correct("paris", "and")))
    }

    @Test
    fun `the debug log says a word was written as a name, and nothing more`() {
        val c = TestData.corrector("en", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        val words = ArrayList<Map<String, Any?>>()
        session.trace = { event, fields -> if (event == "word") words += fields.toMap() }
        "in paris today ".forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }
        assertEquals("in Paris today ", editor.toString())
        assertEquals(listOf(false, true, false), words.map { it["capitalized"] })
    }

    /** Types [text] into a fresh session with names on; returns the editor's text and the session's events. */
    private fun typeEnglish(text: String, withNames: Boolean = true): Pair<String, List<Pair<String, Map<String, Any?>>>> {
        val c = TestData.corrector("en", withNames = withNames)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        session.trace = { event, fields -> events += event to fields.toMap() }
        text.forEach {
            when {
                it == ' ' -> session.onSpace()
                it.isLetter() -> session.onLetter(it.toString())
                else -> session.onSeparator(it.toString())
            }
        }
        return editor.toString() to events
    }

    @Test
    fun `letters separated by periods are an abbreviation, never a name`() {
        for (text in listOf("i.e. ", "so i.e. this ", "e.g. ", "see paris.com ", "watch youtube.com ")) {
            assertEquals(text, typeEnglish(text).first)
        }
        // One-letter parts the corrector itself may change ("m" -> "mm"): the names add nothing.
        for (text in listOf("a.m. ", "u.s. ", "i.b.m. ")) {
            assertEquals(text, typeEnglish(text, withNames = false).first, typeEnglish(text).first)
        }
        // The capital first put in is taken back, logged without the word.
        val (_, events) = typeEnglish("i.e. ")
        assertEquals(listOf(true), events.filter { it.first == "word" }.take(1).map { it.second["capitalized"] })
        assertEquals(1, events.count { it.first == "name_lowered" })
    }

    @Test
    fun `a word glued to the period after a word is part of an address, never a name`() {
        for (text in listOf("visit.london ", "www.paris.com ", "go to www.youtube.com now ")) {
            assertEquals(text, typeEnglish(text).first)
        }
        val (_, events) = typeEnglish("visit.london ")
        assertTrue(events.filter { it.first == "word" }.none { it.second["capitalized"] == true })
    }

    @Test
    fun `a word that is part of an identifier, user name, address or path is never a name`() {
        for (text in listOf(
            "i18n ", "my username is paris123 ", "123paris ", "paris_london ", "user_paris ",
            "mail paris@example.com ", "follow @paris ", "cd photos/paris ", "i5 ",
        )) {
            assertEquals(text, typeEnglish(text).first)
        }
        // A digit or identifier character right after the period takes the name's capitals back,
        // as a letter there does ("youtube.com").
        for (text in listOf("youtube.7z ", "paris.2024 ", "see paris._x ", "paris.@home ")) {
            assertEquals(text, typeEnglish(text).first)
        }
        // "txt" may get the corrector's own spelling fix: the names add nothing.
        assertEquals(typeEnglish("london_1.txt ", withNames = false).first, typeEnglish("london_1.txt ").first)
        assertTrue(typeEnglish("london_1.txt ").first.startsWith("london_1."))
        // A space between them keeps the name.
        assertEquals("Paris 2024 ", typeEnglish("paris 2024 ").first)
        assertEquals("It was Paris. 2024 was ", typeEnglish("It was paris. 2024 was ").first)
        assertEquals("in 2024 Paris ", typeEnglish("in 2024 paris ").first)
    }

    @Test
    fun `the strip's middle word for a word in an identifier is what Space commits`() {
        // LlmKeyboardService.renderSuggestions shows session.correctionOnSpace in the middle slot. A word
        // inside an address is never corrected at all (#411): "visit.londno" stays.
        val c = TestData.corrector("en", withNames = true)
        for ((text, expected) in listOf(
            "user_paris" to null, "visit.paris" to null, "user_pariss" to "paris", "visit.londno" to null,
            "in paris" to "Paris", "in parsi" to "Paris",
        )) {
            val editor = Editor()
            val session = AutocorrectSession(editor) { c }
            text.forEach {
                when {
                    it == ' ' -> session.onSpace()
                    it.isLetter() -> session.onLetter(it.toString())
                    else -> session.onSeparator(it.toString())
                }
            }
            val typed = session.unmixed(session.currentWord)
            val onStrip = session.correctionOnSpace(c.correct(typed, session.contextWord(), session.currentTouches()))
            assertEquals(text, expected, onStrip)
            session.onSpace()
            assertEquals(text, text.substringBeforeLast(typed) + (onStrip ?: typed) + " ", editor.toString())
        }
    }

    @Test
    fun `a word checked once the corrector has loaded gets the same capitals as one typed after (#285)`() {
        val c = TestData.corrector("en", withNames = true)
        for (text in listOf("in paris ", "user_paris ", "so i18n ", "mail paris@example.com ")) {
            var current: Corrector? = null
            val editor = Editor()
            val session = AutocorrectSession(editor) { current }
            val words = ArrayList<Map<String, Any?>>()
            session.trace = { event, fields -> if (event == "word" && fields.toMap()["late"] != null) words += fields.toMap() }
            text.forEach {
                when {
                    it == ' ' -> session.onSpace()
                    it.isLetter() -> session.onLetter(it.toString())
                    else -> session.onSeparator(it.toString())
                }
            }
            current = c
            session.onCorrectorReady()
            assertEquals(text, typeEnglish(text).first, editor.toString())
            if (text == "in paris ") {
                assertEquals(listOf(false, true), words.map { it["capitalized"] })
            } else {
                assertTrue(text, words.none { it["capitalized"] == true })
            }
        }
    }

    @Test
    fun `a name at a period is left alone once the cursor has moved`() {
        val c = TestData.corrector("en", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        val events = ArrayList<String>()
        session.trace = { event, _ -> events += event }
        "so do i.".forEach { if (it == '.') session.onSeparator(".") else if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }
        assertEquals("so do I.", editor.toString())
        val committed = ArrayList<CommittedWord>()
        session.onCommitted = { committed += it }
        // The cursor goes elsewhere, here after another "I." the fake editor cannot tell apart.
        session.onCursorMoved()
        session.onLetter("e")
        assertEquals("so do I.e", editor.toString())
        assertTrue(events.none { it == "name_lowered" })
        assertTrue(committed.none { it.replaces > 0 })
    }

    /**
     * Backspace at the end of [field] (the cursor put there, nothing typed yet), then Space: the word
     * picked up from the field is finished again. Returns the editor's text.
     */
    private fun backspaceThenSpace(field: String): String {
        val c = TestData.corrector("en", withNames = true)
        val editor = Editor(field)
        val session = AutocorrectSession(editor) { c }
        session.onBackspace { editor.deleteBefore(1) }
        session.onSpace()
        return editor.toString()
    }

    @Test
    fun `a word picked up by Backspace after a glued period is still part of an address`() {
        assertEquals("visit.london ", backspaceThenSpace("visit.londons"))
        assertEquals("www.paris ", backspaceThenSpace("www.pariss"))
        // After a period and a space it is a name again.
        assertEquals("it was paris. London ", backspaceThenSpace("it was paris. londons"))
        assertEquals("we saw London ", backspaceThenSpace("we saw londons"))
    }

    @Test
    fun `a name after a period and a space is a name again`() {
        assertEquals("it was Paris. London is ", typeEnglish("it was paris. london is ").first)
    }

    @Test
    fun `I before a period that ends the sentence keeps its capital`() {
        assertEquals("so do I. ", typeEnglish("so do i. ").first)
        assertEquals("so do I.", typeEnglish("so do i.").first)
        assertEquals("it was Paris. ", typeEnglish("it was paris. ").first)
        assertEquals("I am ", typeEnglish("i am ").first)
    }

    @Test
    fun `a word with a period in it is never written as a name`() {
        assertNull(madeUp.apply(result("zorvania.x"), 3) { false }.autoCorrection)
        val auto = en.correct("i.e.", "so").autoCorrection
        assertTrue("i.e. -> $auto", auto == null || auto.first().isLowerCase())
    }

    @Test
    fun `a contraction of I gets its capital`() {
        val c = TestData.corrector("en", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        "i'm here ".forEach {
            when (it) {
                ' ' -> session.onSpace()
                '\'' -> session.onSeparator("'")
                else -> session.onLetter(it.toString())
            }
        }
        assertEquals("I'm here ", editor.toString())
    }

    // ------------------------------------------------------------ the rules, with made-up words

    private val madeUp = ProperNouns.load(
        """
        # made-up names
        Zorvania
        McQuibble
        Florpa ?
        """.trimIndent().reader().buffered(),
    )

    private fun result(typed: String, auto: String? = null, vararg suggestions: String) = Corrector.Result(
        typed, suggestions.map { Corrector.Suggestion(it, 0.0, 1.0, Corrector.Kind.CORRECTION) }, auto, true, 0.0,
        kept = if (auto == null) Corrector.Kept.KNOWN else null,
    )

    @Test
    fun `a made-up name gets its written form, inner capitals included`() {
        val r = madeUp.apply(result("zorvania", null, "zorvanian"), 3) { false }
        assertEquals("Zorvania", r.autoCorrection)
        assertNull(r.kept)
        assertTrue(r.capitalized)
        assertEquals(listOf("Zorvania", "zorvanian"), r.suggestions.map { it.text })
        assertEquals("McQuibble", madeUp.apply(result("mcquibble"), 3) { false }.autoCorrection)
        assertEquals("McQuibble", madeUp.apply(result("Mcquibble"), 3) { false }.autoCorrection)
    }

    @Test
    fun `a correction to a made-up name and the strip's names get their capitals`() {
        val r = madeUp.apply(result("zorvanai", "zorvania", "zorvania", "zorvanian"), 3) { false }
        assertEquals("Zorvania", r.autoCorrection)
        assertEquals(listOf("Zorvania", "zorvanian"), r.suggestions.map { it.text })
    }

    @Test
    fun `only a listed name that is no ordinary word is a name only, in any case (#464)`() {
        for (word in listOf("zorvania", "Zorvania", "ZORVANIA", "mcquibble", "McQuibble")) assertTrue(word, madeUp.isName(word))
        // Also an ordinary word ("Florpa ?"), or not listed at all.
        for (word in listOf("florpa", "Florpa", "FLORPA", "zorvan", "")) assertFalse(word, madeUp.isName(word))
        // The shipped lists: "Jim" and "Зоя" are names only, "Rex" ("rex") and "Иуда" ("иуда") also words.
        val enNames = TestData.properNouns("en")
        val ruNames = TestData.properNouns("ru")
        assertTrue(enNames.isName("jim"))
        assertTrue(ruNames.isName("ЗОЯ"))
        assertFalse(enNames.isName("rex"))
        assertFalse(ruNames.isName("иуда"))
        assertFalse(ProperNouns.EMPTY.isName("jim"))
    }

    @Test
    fun `capitals of the user's own stay`() {
        for (typed in listOf("ZORVANIA", "ZorVania", "Zorvania")) {
            val r = result(typed)
            assertEquals(typed, r, madeUp.apply(r, 3) { false })
        }
    }

    @Test
    fun `a made-up name that is also a word, or one the user kept, is only offered second`() {
        val ambiguous = madeUp.apply(result("florpa", null, "flora", "floppy", "flop"), 3) { false }
        assertNull(ambiguous.autoCorrection)
        assertFalse(ambiguous.capitalized)
        assertEquals(listOf("flora", "Florpa", "floppy"), ambiguous.suggestions.map { it.text })
        val kept = madeUp.apply(result("zorvania", null, "zorvanian"), 3) { it == "zorvania" }
        assertNull(kept.autoCorrection)
        assertEquals(Corrector.Kept.KNOWN, kept.kept)
        assertEquals(listOf("zorvanian", "Zorvania"), kept.suggestions.map { it.text })
    }

    @Test
    fun `a correction to a made-up name the user kept in lower case keeps the fix, not the capitals`() {
        val r = madeUp.apply(result("zorvanai", "zorvania", "zorvania", "zorvanian"), 3) { it == "zorvania" }
        assertEquals("zorvania", r.autoCorrection)
        assertFalse(r.capitalized)
        assertEquals(listOf("zorvania", "Zorvania", "zorvanian"), r.suggestions.map { it.text })
    }

    @Test
    fun `a word that is no name is left as it was`() {
        val r = result("blimp", "blip", "blip")
        assertEquals(r, madeUp.apply(r, 3) { false })
        assertEquals(r, ProperNouns.EMPTY.apply(r, 3) { false })
    }

    @Test
    fun `an abbreviation put in stays as it is`() {
        val r = result("zorvania", "ZORVANIA", "ZORVANIA")
        assertNotEquals("Zorvania", madeUp.apply(r, 3) { false }.autoCorrection)
    }

    /**
     * What the suggestion strip shows besides the typed word (LlmKeyboardService.renderSuggestions):
     * with an auto-correction, it and the first other suggestion; otherwise the first two suggestions.
     */
    private fun shownOnStrip(result: Corrector.Result): List<String> {
        val auto = result.autoCorrection
        val others = result.suggestions.map { it.text }.filter { it != auto && it != result.typed }
        return listOfNotNull(auto) + others.take(if (auto != null) 1 else 2)
    }

    /** Editor with the cursor at the end of the text, [initial] already in the field. */
    private class Editor(initial: String = "") : TextTarget {
        private val text = StringBuilder(initial)
        override fun textAfter(count: Int): CharSequence = ""
        private var composingStart = -1
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = this.text.length
            this.text.append(text)
            if (text.isEmpty()) composingStart = -1
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }
}
