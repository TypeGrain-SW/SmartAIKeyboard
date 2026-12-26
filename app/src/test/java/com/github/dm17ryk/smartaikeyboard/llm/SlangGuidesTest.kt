package com.github.dm17ryk.smartaikeyboard.llm

import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit
import com.github.dm17ryk.smartaikeyboard.ime.StyleMenu
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * The richer Odessa speech and Феня prompts (#208), the English thieves' cant and Polari (#214), the
 * poets, the cartoon and hip-hop (#282), street talk (#325), and Yoda's word order (#658).
 */
class SlangGuidesTest {
    private val russianGuided = listOf(Style.ODESSA, Style.FENYA, Style.PUSHKIN, Style.MAYAKOVSKY, Style.YESENIN, Style.POOH)
    private val englishGuided = listOf(Style.THIEVES_CANT, Style.POLARI, Style.ELIZABETHAN, Style.HIP_HOP, Style.STREET_TALK,
        Style.WANNABE_STREET, Style.NAIVE_REPORTER, Style.BIRMINGHAM_GANG)
    private val guided = russianGuided + englishGuided + Style.YODA
    private val verse =
        listOf(Style.SHAKESPEARE, Style.PUSHKIN, Style.MAYAKOVSKY, Style.YESENIN, Style.ELIZABETHAN, Style.HIP_HOP)

    private fun user(style: Style, target: String? = null) = StylePrompt.user(style, target, "Я опоздаю на десять минут.")

    @Test
    fun `the guided slangs carry their guide, the other styles none`() {
        assertEquals(SlangGuides.ODESSA, Style.ODESSA.guide)
        assertEquals(SlangGuides.FENYA, Style.FENYA.guide)
        assertEquals(SlangGuides.THIEVES_CANT, Style.THIEVES_CANT.guide)
        assertEquals(SlangGuides.POLARI, Style.POLARI.guide)
        assertEquals(SlangGuides.PUSHKIN, Style.PUSHKIN.guide)
        assertEquals(SlangGuides.MAYAKOVSKY, Style.MAYAKOVSKY.guide)
        assertEquals(SlangGuides.YESENIN, Style.YESENIN.guide)
        assertEquals(SlangGuides.POOH, Style.POOH.guide)
        assertEquals(SlangGuides.ELIZABETHAN, Style.ELIZABETHAN.guide)
        assertEquals(SlangGuides.HIP_HOP, Style.HIP_HOP.guide)
        assertEquals(SlangGuides.STREET_TALK, Style.STREET_TALK.guide)
        assertEquals(SlangGuides.WANNABE_STREET, Style.WANNABE_STREET.guide)
        assertEquals(SlangGuides.NAIVE_REPORTER, Style.NAIVE_REPORTER.guide)
        assertEquals(SlangGuides.BIRMINGHAM_GANG, Style.BIRMINGHAM_GANG.guide)
        assertTrue(Style.entries.filter { it !in guided }.all { it.guide == null })
    }

    @Test
    fun `the Russian prompts keep the same meaning and allow no Ukrainian forms`() {
        for (style in russianGuided) {
            for (prompt in listOf(user(style), user(style, "Russian"))) {
                assertTrue(style.name, prompt.contains("Keep the same meaning"))
                assertTrue(style.name, prompt.contains("no Ukrainian words or forms"))
                assertTrue(style.name, prompt.contains("Keep the length close to the original"))
                assertTrue(style.name, prompt.contains("No rude or obscene words unless the text has them"))
            }
        }
    }

    @Test
    fun `the English prompts keep the same meaning, in English only`() {
        for (style in englishGuided) {
            for (prompt in listOf(user(style), user(style, "English"))) {
                assertTrue(style.name, prompt.contains("Keep the same meaning"))
                assertTrue(style.name, prompt.contains("Write in English only"))
                assertTrue(style.name, prompt.contains("Keep the length close to the original"))
                assertTrue(style.name, prompt.contains("No rude or obscene words unless the text has them"))
                assertTrue(style.name, prompt.contains("Never mock anyone"))
            }
        }
    }

    @Test
    fun `the guide goes between the task and the text, the user's text last`() {
        val prompt = user(Style.ODESSA)
        assertTrue(prompt.startsWith("Task: ${Style.ODESSA.task(null)}\n${SlangGuides.ODESSA}\n\nText: "))
        assertTrue(prompt.endsWith("\nText: Я опоздаю на десять минут."))
        // A style without a guide is unchanged: the task and the text.
        assertEquals("Task: ${Style.FORMAL.task(null)}\nText: hi", StylePrompt.user(Style.FORMAL, null, "hi"))
    }

    @Test
    fun `the Odessa guide names the features of the speech`() {
        val guide = SlangGuides.ODESSA
        for (feature in listOf("шо", "таки", "или", "за for о", "имею сказать", "две большие разницы", "я вас умоляю",
            "не делайте мне нервы", "чтоб я так жил", "азохен вэй", "ой-вэй", "Вы будете смеяться", "irony",
            "question with a question", "цимес", "шлимазл")) {
            assertTrue(feature, guide.contains(feature))
        }
    }

    @Test
    fun `the Феня guide gives cant words with their plain meaning`() {
        val guide = SlangGuides.FENYA
        for (word in listOf("хата (home)", "кореш (friend)", "малява (note, letter)", "ксива (papers, ID)", "шмон (search)")) {
            assertTrue(word, guide.contains(word))
        }
        assertTrue(guide.contains("reads naturally"))
    }

    @Test
    fun `the thieves' cant and Polari guides give their words with the plain meaning`() {
        for (word in listOf("cove (man)", "ken (house)", "prig (steal)", "beak (magistrate, judge)", "lour (money)",
            "darkmans (night)")) {
            assertTrue(word, SlangGuides.THIEVES_CANT.contains(word))
        }
        for (word in listOf("bona (good, lovely)", "vada (look, see)", "omi (man)", "palone (woman)", "riah (hair)",
            "lattie (house, home)", "nanti (no, none)")) {
            assertTrue(word, SlangGuides.POLARI.contains(word))
        }
        assertTrue(listOf(Style.THIEVES_CANT, Style.POLARI).all { it.guide!!.contains("reads naturally") })
    }

    @Test
    fun `the new English slangs are English and say what they are`() {
        assertEquals("en", Style.THIEVES_CANT.base)
        assertEquals("en", Style.POLARI.base)
        assertTrue(Style.THIEVES_CANT.task(null).startsWith("Rewrite this text in old English thieves' cant"))
        assertTrue(Style.POLARI.task("English").startsWith("Translate this text into English, writing it in Polari"))
    }

    // ------------------------------------------------------------------ Yoda's word order (#658)

    @Test
    fun `Yoda ends on the helping verb, not on the subject, in any language`() {
        assertEquals(SlangGuides.YODA, Style.YODA.guide)
        assertNull("any language", Style.YODA.base)
        val guide = SlangGuides.YODA
        assertFalse(Style.YODA.task(null).contains("subject last"))
        assertTrue(Style.YODA.task(null).contains("the helping verb at the very end"))
        for (rule in listOf("The subject is not the last word", "one sentence in three in its usual order",
            "Add no wisdom", "keep the same meaning", "translate first", "in the language the task asks for")) {
            assertTrue(rule, guide.contains(rule))
        }
        // Its examples are in three languages: the answer's language is said again right before the text.
        assertTrue(StylePrompt.user(Style.YODA, "Russian", "Hi.").endsWith("\n\nWrite the answer in Russian.\nText: Hi."))
        assertTrue(StylePrompt.user(Style.YODA, null, "Hi.")
            .endsWith("\n\nWrite the answer in the same language as the text below.\nText: Hi."))
        assertFalse(user(Style.ODESSA).contains("Write the answer in"))
        // The examples do what the rules say: every sentence ends on the helping verb.
        val answers = Regex("(?m)^Answer: (.*)$").findAll(guide).map { it.groupValues[1] }.toList()
        val helping = setOf("have", "cannot", "должен", "могу", "יכול", "צריך")
        assertEquals(3, answers.size)
        for (sentence in answers.flatMap { it.split('.') }.map { it.trim() }.filter { it.isNotEmpty() }) {
            assertTrue(sentence, sentence.substringAfterLast(' ') in helping)
        }
    }

    // ------------------------------------------------------------------ poets, cartoon, hip-hop (#282)

    @Test
    fun `the poets and hip-hop answer in verse, every other style does not`() {
        assertEquals(verse.toSet(), Style.entries.filter { it.verse }.toSet())
        for (style in verse) {
            assertTrue(style.name, style.task(null).endsWith(Style.VERSE))
            assertTrue(style.name, style.task("Russian").endsWith(Style.VERSE))
            assertTrue(style.name, StylePrompt.user(style, null, "hi").contains("every line of verse on its own line"))
        }
        assertTrue(Style.VERSE.contains("never as one paragraph"))
        for (style in Style.entries.filter { it !in verse }) {
            assertFalse(style.name, style.task(null).contains(Style.VERSE))
            assertFalse(style.name, style.task("English").contains(Style.VERSE))
        }
        // Theatrical verse: iambic pentameter, rhymed couplets.
        assertTrue(Style.SHAKESPEARE.task(null).contains("iambic pentameter"))
        assertTrue(Style.SHAKESPEARE.task(null).contains("rhymed couplets"))
    }

    @Test
    fun `the new prompts name their base language and their guide words`() {
        val words = mapOf(
            Style.ELIZABETHAN to listOf("thou art", "thou hast", "he doth", "she hath", "prithee", "forsooth",
                "wherefore", "anon", "ere", "'tis", "marry", "zounds", "methinks", "alack", "iambic pentameter",
                "beef-witted"),
            Style.PUSHKIN to listOf("сударь", "сударыня", "извольте", "покорнейше", "сей", "оный", "ибо", "отнюдь",
                "кабы", "давеча", "нынче", "токмо", "весьма", "iambic tetrameter"),
            Style.MAYAKOVSKY to listOf("Лесенка", "indented with spaces", "Accented verse", "new words", "declamatory"),
            Style.YESENIN to listOf("берёзы", "луна", "рожь", "изба", "мать", "старый клён", "осень", "разлука",
                "синь", "золото", "рябина", "хулиганский", "cross rhyme (ABAB)", "trochee or anapest", "Never obscene"),
            Style.POOH to listOf("это неспроста", "вот какое дело", "made-up ditty", "chains of reasoning"),
            Style.HIP_HOP to listOf("lit", "drip", "no cap", "bars", "fire", "homie", "flex", "One bar per line"),
            Style.STREET_TALK to listOf("yo", "wassup", "bro", "homie", "dawg", "fam", "my G", "my man", "finna",
                "bet", "deadass", "no cap", "lowkey", "ain't", "gonna", "y'all", "Prose, not verse"),
        )
        val language = mapOf("ru" to "Russian", "en" to "English")
        for ((style, list) in words) {
            val into = language.getValue(style.base!!)
            val prompt = StylePrompt.user(style, into, "Hello there.")
            assertTrue(style.name, prompt.startsWith("Task: Translate this text into $into, writing it "))
            for (word in list) assertTrue("${style.name}: $word", prompt.contains(word))
            assertTrue(style.name, style.forFun && style.group == StyleGroup.SLANG)
        }
    }

    @Test
    fun `hip-hop is about the music, with nothing added that the text does not have`() {
        val guide = SlangGuides.HIP_HOP
        assertTrue(guide.contains("It is about the music"))
        assertTrue(guide.contains("never imitate the speech of any ethnic group"))
        assertTrue(guide.contains("No slurs"))
        assertTrue(guide.contains("no swearing the text does not have"))
    }

    // ------------------------------------------------------------------ street talk (#325)

    @Test
    fun `street talk is English prose next to hip-hop, and its task names it`() {
        assertEquals("Street talk", Style.STREET_TALK.label)
        assertEquals("en", Style.STREET_TALK.base)
        assertTrue(Style.STREET_TALK.forFun && Style.STREET_TALK.group == StyleGroup.SLANG)
        assertFalse(Style.STREET_TALK.verse)
        assertEquals(Style.HIP_HOP.ordinal + 1, Style.STREET_TALK.ordinal)
        assertTrue(Style.STREET_TALK.task(null).startsWith("Rewrite this text in casual American street talk, as prose"))
        assertTrue(Style.STREET_TALK.task("English").startsWith("Translate this text into English, writing it in casual American street talk"))
        val prompt = StylePrompt.user(Style.STREET_TALK, null, "See you tomorrow.")
        assertTrue(prompt.startsWith("Task: ${Style.STREET_TALK.task(null)}\n${SlangGuides.STREET_TALK}\n\nText: "))
    }

    @Test
    fun `street talk never writes a racial slur and adds no swearing`() {
        val guide = SlangGuides.STREET_TALK
        assertTrue(guide.contains("Never write a racial slur, including the n-word, not even in its friendly street use"))
        assertTrue(guide.contains("bro, homie, dawg and my G take that role"))
        assertTrue(guide.contains("Mild swearing may stay when the text has it; add no new swearing"))
        assertTrue(guide.contains("No rude or obscene words unless the text has them"))
    }

    // ------------------------------------------------------------------ three comedy styles (#575)

    private val comedy = mapOf(
        Style.WANNABE_STREET to "Wannabe street",
        Style.NAIVE_REPORTER to "Naive reporter",
        Style.BIRMINGHAM_GANG to "1920s Birmingham gang",
    )

    @Test
    fun `the three comedy styles are English fun slangs after street talk, under our own names`() {
        var ordinal = Style.STREET_TALK.ordinal
        for ((style, label) in comedy) {
            assertEquals(label, style.label)
            assertEquals("en", style.base)
            assertTrue(style.name, style.forFun && style.group == StyleGroup.SLANG)
            assertFalse(style.name, style.verse)
            assertEquals(++ordinal, style.ordinal)
            assertEquals("en", StyleMenu.targetAfterStyle(style, "ru"))
            val guide = style.guide!!
            assertTrue(style.name, guide.contains("Use several of these in every answer"))
            assertTrue(style.name, guide.contains(SlangGuides.ENGLISH_RULES))
            // The guide may say "in the manner of", but never names the characters or the show.
            for (name in listOf("Ali G", "Borat", "Baron Cohen", "Peaky", "Shelby")) {
                assertFalse("${style.name}: $name", guide.contains(name, ignoreCase = true))
                assertFalse("${style.name}: $name", style.task(null).contains(name, ignoreCase = true))
            }
            val prompt = StylePrompt.user(style, "English", "See you tomorrow.")
            assertTrue(style.name, prompt.startsWith("Task: Translate this text into English, writing it in the manner of"))
        }
    }

    @Test
    fun `the naive reporter makes no joke about a country, an accent, a nation or a religion`() {
        val guide = SlangGuides.NAIVE_REPORTER
        assertTrue(guide.contains("never a people: mention no country, no accent, nothing about a nation or a religion"))
        for (word in listOf("kazakh", "russia", "foreign", "accent:", "muslim", "jew")) {
            assertFalse(word, guide.lowercase().contains(word))
        }
    }

    @Test
    fun `the Birmingham gang adds no violence the text does not have`() {
        val guide = SlangGuides.BIRMINGHAM_GANG
        assertTrue(guide.contains("Add no violence and no new threat that the text does not have"))
        assertTrue(guide.contains("if you please"))
    }

    @Test
    fun `no style's name, task or guide names a character or an author`() {
        // #892: the answer must not name anyone, so nothing the model reads does. The ids (the enum's names) stay.
        val names = listOf("Yoda", "Йода", "Winnie", "Pooh", "Винни", "Пух ", "Пятачок", "Shakespeare", "Шекспир",
            "Pushkin", "Пушкин", "Онегин", "Mayakovsk", "Маяковск", "Yesenin", "Есенин")
        for (style in Style.entries) {
            val texts = listOfNotNull(style.label, style.task(null), style.task("Russian"), style.guide)
            for (text in texts) for (name in names) assertFalse("${style.name}: $name", text.contains(name, ignoreCase = true))
        }
    }

    @Test
    fun `no guide and no task writes a slur`() {
        // The slur's spellings are kept only as SHA-256 hashes, so this file never writes them out.
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256("abc"))
        // Positive controls: the words are split on anything but letters, and a hashed word is found.
        assertEquals(listOf("hello", "street", "words", "my", "g"), words("Hello, street words: my G!"))
        assertTrue(hasHashed(SlangGuides.STREET_TALK, setOf(sha256("homie"))))
        val texts = Style.entries.flatMap { listOfNotNull(it.guide, it.task(null), it.task("English")) } + StylePrompt.SYSTEM
        for (text in texts) assertFalse(hasHashed(text, SLUR_HASHES))
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }

    private fun hasHashed(text: String, hashes: Set<String>) = words(text).any { sha256(it) in hashes }

    private fun sha256(word: String) =
        MessageDigest.getInstance("SHA-256").digest(word.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test
    fun `the poets' examples are verse, Mayakovsky's in indented steps`() {
        for (style in verse - Style.SHAKESPEARE) {
            val answers = style.guide!!.substringAfter("Examples:").split("\nText: ").drop(1)
            assertTrue(style.name, answers.all { it.substringAfter("Answer: ").lines().size >= 2 })
        }
        assertTrue(SlangGuides.MAYAKOVSKY.contains("\n   Город\n      в огне реклам."))
        // The cheerful thinker: a manner only, nothing quoted.
        assertTrue(SlangGuides.POOH.contains("Quote no song and no book, and name no character"))
    }

    @Test
    fun `each guide has two or three short examples`() {
        for (style in guided) {
            val texts = Regex("(?m)^Text: (.*)\\nAnswer: (.*)$").findAll(style.guide!!).toList()
            assertTrue(style.name, texts.size in 2..3)
            assertTrue(style.name, texts.all { it.groupValues[1].length <= MAX_EXAMPLE && it.groupValues[2].length <= MAX_EXAMPLE })
        }
    }

    @Test
    fun `a guide stays small next to the longest text and its answer`() {
        // Gemma's tokenizer needs a token for about every 3 characters of mixed Russian and English text,
        // at worst; the 2048-token context must still leave the longest text room for its answer.
        for (style in guided) {
            val prompt = StylePrompt.prompt(ChatFormat.GEMMA4, style, "Russian", "я".repeat(RewriteEdit.MAX_CHARS))
            val tokens = prompt.length / CHARS_PER_TOKEN
            assertTrue("${style.name}: $tokens", tokens + StylePanelLogic.maxTokens("я".repeat(RewriteEdit.MAX_CHARS)) / 2 <= CONTEXT)
            assertTrue(style.guide!!.length <= MAX_GUIDE)
        }
    }

    @Test
    fun `the Russian slangs without a guide keep their one-line task`() {
        assertNull(Style.PADONKI.guide)
        assertTrue(user(Style.PADONKI).startsWith("Task: Rewrite this text in the 2000s Russian internet slang"))
    }

    private companion object {
        const val MAX_EXAMPLE = 100
        const val MAX_GUIDE = 2000
        const val CHARS_PER_TOKEN = 3
        const val CONTEXT = 2048

        /** SHA-256 of the n-word's common spellings (singular and plural), lower case. */
        val SLUR_HASHES = setOf(
            "120f6e5b4ea32f65bda68452fcfaaef06b0136e1d0e4a6f60bc3771fa0936dd6",
            "5b3ae48be122f7ed19b4cc587649f41f9d2565df51cfa332f8e7806f4ebb9032",
            "08a841e996781e9e77d30a4e4420a8f501a280b00624e6d1224bf54aaff73eba",
            "341d56384afc0f47b34ca18273e793be555507a49444c30d3d0588688de46cb3",
            "87d1690e74a1d8276d11401dc3da66b774e8f1cade9758b9ddf8737166ca73b7",
        )
    }
}
