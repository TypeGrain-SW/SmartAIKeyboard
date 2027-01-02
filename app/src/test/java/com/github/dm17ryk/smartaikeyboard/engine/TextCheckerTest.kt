package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The text check's rules (#126) on each language: what they find, and that clean sentences stay clean. */
class TextCheckerTest {

    private fun checker(lang: String) = checkers.getOrPut(lang) { TextChecker(pack(lang)) }

    /** [text] with every finding applied, as Apply all does. */
    private fun fixed(lang: String, text: String, options: CheckRules.Options = CheckRules.Options()): String {
        val sb = StringBuilder(text)
        for (f in checker(lang).check(text, fieldStart = true, options).sortedByDescending { it.start }) {
            sb.replace(f.start, f.end, f.replacement)
        }
        return sb.toString()
    }

    private fun rules(lang: String, text: String) = checker(lang).check(text, fieldStart = true).map { it.ruleId }

    // ------------------------------------------------------------------ every language

    @Test
    fun `spaces before and after punctuation`() {
        assertEquals("Hello, world. ", fixed("en", "Hello , world . "))
        assertEquals("Yes, no; maybe.", fixed("en", "Yes,no;maybe."))
        assertEquals("It ended. Then it began.", fixed("en", "It ended.Then it began."))
        assertEquals("Привет, мир!", fixed("ru", "Привет ,мир !"))
        assertEquals("שלום, עולם. ", fixed("he", "שלום ,עולם . "))
        // A lone period at the end may still become ".5": it waits for the next key.
        assertEquals("It costs .", fixed("en", "It costs ."))
    }

    @Test
    fun `the marks of the Arabic script have the rules of the Latin ones (#1291)`() {
        assertEquals("نعم، شكرا. ", fixed("ar", "نعم ،شكرا. "))
        assertEquals("نعم، شكرا؛ نعم.", fixed("ar", "نعم،شكرا؛نعم."))
        assertEquals("هل هذا كتاب؟", fixed("ar", "هل هذا كتاب ؟"))
        assertEquals("یہ کتاب ہے۔ ", fixed("ur", "یہ کتاب ہے ۔ "))
        for (clean in listOf("نعم، شكرا؛ هل هذا كتاب؟", "یہ کتاب ہے۔ وہ گھر ہے۔")) assertEquals(clean, emptyList<String>(), rules("ar", clean))
    }

    @Test
    fun `the rules run after a word that ends in a vowel mark, too (#1292)`() {
        assertEquals("شكراً، نعم.", fixed("ar", "شكراً ، نعم."))
        assertEquals("شكراً، نعم.", fixed("ar", "شكراً ،نعم."))
        assertEquals("شكراً، نُعم.", fixed("ar", "شكراً،نُعم."))
        assertEquals("شكراً؟", fixed("ar", "شكراً ؟"))
        for (clean in listOf("شكراً، نعم.", "شكراً؟")) assertEquals(clean, emptyList<String>(), rules("ar", clean))
    }

    @Test
    fun `the last word before an Arabic question mark or an Urdu full stop is checked at once (#1291)`() {
        for (text in listOf("هل هذا كتاب كتاب؟", "یہ کتاب کتاب۔", "هذا كتابٌ كتابٌ؟")) {
            assertEquals(text, TextChecker.finished(text))
            assertEquals(text, listOf("repeated-word"), rules("ar", TextChecker.finished(text)))
        }
        assertEquals("هل هذا ", TextChecker.finished("هل هذا كتاب"))
    }

    @Test
    fun `numbers, addresses, files and emoticons keep their punctuation`() {
        for (clean in listOf(
            "It costs 1,50 or 2.5 now.", "Write to me@mail.com today.", "Open google.com now.",
            "See file.txt and notes.md please.","Smile :) then go.", "Wait... what?", "Go to www.Site.com now.",
            "I paid $3,000.", "It's 10:30 now.", "U.S.A. is big.", "The ratio is 3:1 here.",
        )) assertEquals(clean, emptyList<String>(), rules("en", clean))
    }

    @Test
    fun `double spaces between words, not in a table`() {
        assertEquals("Two words here.", fixed("en", "Two  words here."))
        assertEquals(emptyList<String>(), rules("en", "Name   Age   City"))
    }

    @Test
    fun `a word typed twice, unless it may be`() {
        assertEquals("I saw the cat.", fixed("en", "I saw the the cat."))
        assertEquals("Я видел кота.", fixed("ru", "Я видел видел кота."))
        assertEquals("אני רואה את הכלב.", fixed("he", "אני רואה רואה את הכלב."))
        for (clean in listOf("He had had enough.", "I knew that that was it.", "No no no, stop.", "Bye bye now.", "It is 2 2 times."))
            assertEquals(clean, emptyList<String>(), rules("en", clean))
        assertEquals(emptyList<String>(), rules("ru", "Это очень очень хорошо."))
        assertEquals(emptyList<String>(), rules("he", "זה טוב מאוד מאוד."))
    }

    @Test
    fun `a capital at the start of a sentence`() {
        assertEquals("Hello. How are you?", fixed("en", "hello. how are you?"))
        assertEquals("Привет. Как дела?", fixed("ru", "привет. как дела?"))
        // Not after an abbreviation, an ellipsis, a quote or a number, nor an address or a brand.
        for (clean in listOf(
            "We met Mr. smith there.", "Wait... and then?", "\"Why?\" he asked.", "Item no. 5 is here.",
            "iPhone is a phone.", "google.com is a site.", "She said \"no!\" and left.",
        )) assertEquals(clean, emptyList<String>(), rules("en", clean))
        assertEquals(emptyList<String>(), rules("ru", "Это было в 1990 г. летом."))
        assertEquals(emptyList<String>(), rules("ru", "Привет! — сказал он."))
    }

    @Test
    fun `every short form the keyboard leaves Shift off after is known to the text check (#801)`() {
        for (lang in listOf("ru", "en")) {
            val forms = TestData.abbreviations(lang).shortForms.filter { it.lowerAfter }.map { it.form }
            assertTrue("$lang has forms marked", forms.isNotEmpty())
            for (form in forms) {
                val text = if (lang == "ru") "Это $form так" else "It is $form so"
                assertEquals(text, emptyList<String>(), rules(lang, text))
            }
        }
    }

    @Test
    fun `no capital when the field or the user does not want one`() {
        assertEquals("hello. how are you?", fixed("en", "hello. how are you?", CheckRules.Options(capitals = false)))
    }

    @Test
    fun `a sentence cut at the start of the text is left alone`() {
        assertEquals(emptyList<String>(), checker("en").check("the the cat. ", fieldStart = false).map { it.ruleId })
        assertEquals(listOf("repeated-word"), checker("en").check("cut here. The the cat. ", fieldStart = false).map { it.ruleId })
    }

    @Test
    fun `the word being typed is not checked yet`() {
        assertEquals(emptyList<String>(), checker("en").check("Hello wor", fieldStart = true))
        assertEquals(emptyList<String>(), checker("en").check("Hello ,", fieldStart = true))
        assertEquals(listOf("space-before"), checker("en").check("Hello , w", fieldStart = true).map { it.ruleId })
        assertEquals("Hello world.", TextChecker.finished("Hello world."))
        assertEquals("Hello ", TextChecker.finished("Hello wor"))
    }

    @Test
    fun `a check asked to stop finds nothing`() {
        assertEquals(emptyList<TextChecker.Finding>(), checker("en").check("the the cat.", fieldStart = true, cancelled = { true }))
    }

    // ------------------------------------------------------------------ English

    @Test
    fun `english i is a capital`() {
        assertEquals("I think I'm right, and I'll go.", fixed("en", "I think i'm right, and i'll go."))
        assertEquals("Then I left.", fixed("en", "Then i left."))
        assertEquals("Then I’m off.", fixed("en", "Then i’m off."))
        for (clean in listOf("That is, i.e. the end.", "Point (i) is first.", "See i) and ii) below.", "Pi is not i-th."))
            assertEquals(clean, emptyList<String>(), rules("en", clean))
    }

    // ------------------------------------------------------------------ Russian

    @Test
    fun `russian commas before conjunctions`() {
        assertEquals("Я знаю, что он придёт.", fixed("ru", "Я знаю что он придёт."))
        assertEquals("Я пришёл, чтобы помочь.", fixed("ru", "Я пришёл чтобы помочь."))
        assertEquals("Это дом, который построил Джек.", fixed("ru", "Это дом который построил Джек."))
        assertEquals("Я хотел, но не смог.", fixed("ru", "Я хотел но не смог."))
        assertEquals("Я ушёл, а он остался.", fixed("ru", "Я ушёл а он остался."))
        assertEquals("Я ушёл, потому что устал.", fixed("ru", "Я ушёл потому что устал."))
        assertEquals("Я приду, если смогу.", fixed("ru", "Я приду если смогу."))
    }

    @Test
    fun `russian commas only where they are surely due`() {
        for (clean in listOf(
            "Я знаю, что он придёт.", "Что ты делаешь?", "Он сказал что-то.", "Я пришёл для того чтобы помочь.",
            "Чтобы понять, надо знать.", "Я жду уже который день.", "Это витамин А и железо.",
            "Я ушёл именно потому что устал.", "Я приду, даже если устану.", "Я приду даже если устану.",
            "Я делаю что хочу.", "Он и я.", "Но я не мог.", "А он остался.", "В доме, в котором я жил.",
            "Я ушёл потому, что устал.", "Мне нужно то, что есть.",
        )) assertEquals(clean, emptyList<String>(), rules("ru", clean))
    }

    @Test
    fun `russian dash between words`() {
        assertEquals("Москва — столица России.", fixed("ru", "Москва - столица России."))
        for (clean in listOf("Счёт 2 - 1 в нашу пользу.", "Кто-то пришёл.", "Москва — столица."))
            assertEquals(clean, emptyList<String>(), rules("ru", clean))
    }

    // ------------------------------------------------------------------ Hebrew

    @Test
    fun `hebrew final letters`() {
        assertEquals("שלום לכם.", fixed("he", "שלומ לכמ."))
        assertEquals("מנכלים טובים.", fixed("he", "מנכלימ טובימ."))
        assertEquals("אני מכיר אותך.", fixed("he", "אני מכיר אותכ."))
        assertEquals("נפל טוב.", fixed("he", "ןפל טוב."))
        assertEquals("כמה זה?", fixed("he", "ךמה זה?"))
    }

    @Test
    fun `hebrew words that may end with a regular letter`() {
        for (clean in listOf(
            "פיליפ בא.", "צ'יפס טעים.", "הרמטכ\"ל אמר.", "וכו' וכו'.", "המנכ״ל הגיע.", "ב-2020 היה טוב.",
            "שלום עולם.", "מ' היה שם.",
        )) assertEquals(clean, emptyList<String>(), rules("he", clean))
    }

    // ------------------------------------------------------------------ clean text

    /**
     * Correct sentences (eval/sentences_<lang>.txt and heldout_<lang>.txt, from Tatoeba) are suggestions
     * found where there is nothing to fix: the false alarms. Kept under [MAX_FALSE_ALARM_RATE].
     * The Russian sentences often write a hyphen for a dash ("Москва - столица"): those [CORPUS_SLIPS]
     * are real slips, counted apart.
     */
    @Test
    fun `clean sentences raise almost no false alarms`() {
        val report = StringBuilder()
        val rates = LinkedHashMap<String, Double>()
        for (lang in listOf("en", "ru", "he")) {
            val lines = evalLines(lang)
            var alarms = 0
            var slips = 0
            val examples = ArrayList<String>()
            for (line in lines) {
                val all = checker(lang).check(line, fieldStart = true)
                val (corpus, found) = all.partition { it.ruleId in CORPUS_SLIPS }
                corpus.forEach { assertEquals(line, " - ", line.substring(it.start - 1, it.end + 1)) }
                if (corpus.isNotEmpty()) slips++
                if (found.isEmpty()) continue
                alarms++
                if (examples.size < 60) examples += "  ${found.joinToString { it.ruleId }}: $line"
            }
            val rate = alarms.toDouble() / lines.size
            report.appendLine(
                "$lang: $alarms false alarms in ${lines.size} clean sentences (%.2f%%); %d with a hyphen for a dash".format(rate * 100, slips),
            )
            examples.forEach { report.appendLine(it) }
            rates[lang] = rate
        }
        println(report)
        for ((lang, rate) in rates) assertTrue("$lang: the false-alarm rate is over ${MAX_FALSE_ALARM_RATE * 100}%\n$report", rate <= MAX_FALSE_ALARM_RATE)
    }

    /**
     * A slip put into each clean sentence that has room for it is found and fixed exactly: the
     * sentence with every suggestion applied is the clean one (with its own fixes applied too).
     * Only finished lines: the eval files also hold single words and phrases with no end, whose last
     * word counts as still being typed and is not checked yet.
     */
    @Test
    fun `slips put into clean sentences are fixed`() {
        val report = StringBuilder()
        val low = ArrayList<String>()
        fun measure(lang: String, kind: String, least: Double, slip: (String) -> String?) {
            var made = 0
            var back = 0
            val missed = ArrayList<String>()
            for (line in evalLines(lang)) {
                if (TextChecker.finished(line) != line) continue
                val slipped = slip(line)?.takeIf { it != line } ?: continue
                made++
                if (fixed(lang, slipped) == fixed(lang, line)) back++ else if (missed.size < 3) missed += "    $slipped"
            }
            val share = back.toDouble() / made.coerceAtLeast(1)
            report.appendLine("$lang $kind: $back of $made fixed (%.1f%%)".format(share * 100))
            missed.forEach { report.appendLine(it) }
            if (made == 0 || share < least) low += "$lang $kind"
        }
        for (lang in listOf("en", "ru", "he")) {
            measure(lang, "space before a comma", 0.95) { it.replaceFirst(", ", " , ") }
            measure(lang, "no space after a comma", 0.9) { Regex(", (?=\\p{L}{2})").find(it)?.let { m -> it.replaceRange(m.range, ",") } }
            measure(lang, "two spaces", 0.95) { Regex("(?<=\\p{L}) (?=\\p{L})").find(it)?.let { m -> it.replaceRange(m.range, "  ") } }
            measure(lang, "a word twice", 0.8) { line ->
                CheckRules.tokens(line).getOrNull(1)?.takeIf { t -> t.text.length >= 3 && t.text.all { it.isLetter() } }
                    ?.let { t -> line.replaceRange(t.start, t.end, "${t.text} ${t.text}") }
            }
        }
        for (lang in listOf("en", "ru")) {
            measure(lang, "a small letter at the start", 0.95) { line ->
                line.takeIf { it.first().isUpperCase() && it.length > 1 && it[1].isLowerCase() }?.let { it.replaceFirstChar { c -> c.lowercaseChar() } }
            }
        }
        measure("en", "i for I", 0.95) { it.replaceFirst(" I ", " i ") }
        measure("ru", "no comma before a conjunction", 0.2) { line ->
            Regex(", (?=(что|чтобы|который|которая|которое|которые|но|а|потому что|если) )").find(line)?.let { m -> line.replaceRange(m.range, " ") }
        }
        measure("he", "a regular letter at the end", 0.95) { line ->
            Regex("(?<=[א-ת])[ךםןףץ](?=[ .,?!])").find(line)?.let { m -> line.replaceRange(m.range, "כמנפצ"["ךםןףץ".indexOf(m.value)].toString()) }
        }
        measure("he", "a final letter inside a word", 0.95) { line ->
            Regex("(?<=[א-ת])[כמנפצ](?=[א-ת])").find(line)?.let { m -> line.replaceRange(m.range, "ךםןףץ"["כמנפצ".indexOf(m.value)].toString()) }
        }
        println(report)
        assertTrue("too few slips fixed: $low\n$report", low.isEmpty())
    }

    private fun evalLines(lang: String): List<String> = listOf("sentences", "heldout").flatMap { name ->
        File(TestData.resourceDir, "eval/${name}_$lang.txt").readLines(Charsets.UTF_8).filter { it.isNotBlank() }
    }

    @Test
    fun `the packs parse and every language has its own`() {
        for (lang in listOf("en", "ru", "he")) {
            val pack = pack(lang)
            assertTrue(lang, pack.rules.any { it.id == "space-before" })
            assertTrue(lang, pack.lists.getValue("repeat-ok").isNotEmpty())
        }
        assertTrue(pack("en").rules.any { it.id == "i-capital" })
        assertTrue(pack("ru").rules.count { it.kind == RuleKind.COMMA_BEFORE } == 7)
        assertTrue(pack("he").rules.any { it.kind == RuleKind.FINAL_LETTERS })
        // A language without its own file has the common rules.
        assertEquals(pack("en").rules.size - 1, pack("xx").rules.size)
    }

    companion object {
        /** Clean sentences a suggestion may be found in, at most. */
        const val MAX_FALSE_ALARM_RATE = 0.002

        /** Rules whose findings in the eval sentences are slips of the sentences themselves. */
        private val CORPUS_SLIPS = setOf("dash")

        private val checkers = HashMap<String, TextChecker>()

        fun pack(lang: String): RulePack =
            File(TestData.assetsDir, RulePack.COMMON).bufferedReader(Charsets.UTF_8).let { RulePack.load(it, TestData.source(lang)) }
    }
}
