package com.github.dm17ryk.smartaikeyboard.llm

/** The groups of the style menu (#207), in the menu's order. */
enum class StyleGroup { BASIC, TONE, FUN, SLANG }

/**
 * What the panel does to the text (#127, #137): two fixes and plain language, the tones, then the
 * playful styles and the slangs. Each one is a task the model gets in plain English, whatever the
 * text's language. A fix with a target language is a plain, correct translation.
 *
 * The playful styles and the slangs (#150) are marked [forFun]: a small model knows them poorly. A slang
 * has a [base] language (a code: "ru", "en", "he"); its label is in that language, and picking it makes
 * the answer come in that language (#207). A slang the one-line task describes too weakly has a [guide]
 * (#208, [SlangGuides]). A poet's style is [verse] (#282): the answer is a poem, a line of verse per
 * line. Adding a style is one line here: a label, a task, its group, its base.
 */
enum class Style(
    val label: String,
    private val task: String,
    val group: StyleGroup,
    val fixes: Boolean = false,
    val forFun: Boolean = false,
    val base: String? = null,
    /** The features, rules and examples that go with the task, for a slang that needs them (#208). */
    val guide: String? = null,
    /** The answer is a poem (#282): the task asks for one line of verse per line ([VERSE]). */
    val verse: Boolean = false,
) {
    FIX(
        "Fix errors",
        "Correct the spelling, grammar and punctuation of this text. Change nothing else: keep the words, " +
            "the style and the language of the text.",
        StyleGroup.BASIC,
        fixes = true,
    ),
    PUNCTUATION(
        "Punctuation",
        "Correct only the punctuation of this text: commas, periods, question marks, dashes and quotes. " +
            "Keep every word as it is.",
        StyleGroup.BASIC,
        fixes = true,
    ),
    PLAIN("Plain language", "in plain, neutral words, replacing any slang", StyleGroup.BASIC),

    // Tones (#207): how formal, how old, how young.
    FORMAL("Formal", "in a formal style for work and official letters", StyleGroup.TONE),
    CASUAL("Casual", "in a casual style, the way friends write to each other", StyleGroup.TONE),
    MODERN("Modern", "in plain, current everyday language", StyleGroup.TONE),
    CLASSIC("Classic", "in old-fashioned, elegant language, as in a 19th-century letter", StyleGroup.TONE),
    LITERARY("Literary", "in rich, figurative literary language, as in a novel", StyleGroup.TONE),
    SLANG("Slang", "in street slang and informal words", StyleGroup.TONE),
    GEN_Z("Gen Z", "in the slang young people write today (Gen Z), with current words of that language, not English slang translated word by word", StyleGroup.TONE),

    // Playful styles (#150): any language.
    YODA("Inverted word order", "with the word order inverted: the main verb or the object first, then the subject, and the helping verb at the very end", StyleGroup.FUN, forFun = true, guide = SlangGuides.YODA),
    PIRATE("Pirate", "like an old-time pirate, with pirate words and exclamations of that language (arr, matey, ahoy in English)", StyleGroup.FUN, forFun = true),
    SHAKESPEARE("Shakespearean", "in the lofty, theatrical verse of Shakespeare's plays: lines of iambic pentameter (about ten syllables), in rhymed couplets where they come naturally (thou, thee, hath, doth in English; the same old, poetic stage style in other languages)", StyleGroup.FUN, forFun = true, verse = true),

    // Slangs and dialects (#150): the answer is in their base language (#207).
    FENYA("Феня", "in Russian thieves' cant (феня, блатная музыка)", StyleGroup.SLANG, forFun = true, base = "ru", guide = SlangGuides.FENYA),
    ODESSA("Одесский говор", "in Odessa Jewish speech (одесский говор) of the old Odessa streets: lively, ironic and warm, full of turns of phrase", StyleGroup.SLANG, forFun = true, base = "ru", guide = SlangGuides.ODESSA),
    PADONKI("Олбанский", "in the 2000s Russian internet slang олбанский (язык падонков), with deliberate misspellings like «превед», «аффтар жжот», «зачот», «йа креведко»", StyleGroup.SLANG, forFun = true, base = "ru"),
    // Poets and a cartoon (#282).
    PUSHKIN("Пушкин", "in the Russian of Pushkin's time, as verse in his manner: rhymed iambic tetrameter, as in «Евгений Онегин»", StyleGroup.SLANG, forFun = true, base = "ru", guide = SlangGuides.PUSHKIN, verse = true),
    MAYAKOVSKY("Маяковский", "as a poem in the manner of Mayakovsky: loud, declamatory accented verse in his «лесенка» (stepped lines), with bold new words and rhymes at the line ends", StyleGroup.SLANG, forFun = true, base = "ru", guide = SlangGuides.MAYAKOVSKY, verse = true),
    YESENIN("Есенин", "as a lyrical poem in the manner of Yesenin: village Russia, tender images and colour words, accented rhymed quatrains with cross rhyme (ABAB)", StyleGroup.SLANG, forFun = true, base = "ru", guide = SlangGuides.YESENIN, verse = true),
    POOH("Добродушный философ", "the way a kind, slow-thinking dreamer speaks: naive, cheerful and a little philosophical, with step-by-step chains of reasoning and a little made-up ditty", StyleGroup.SLANG, forFun = true, base = "ru", guide = SlangGuides.POOH),
    COCKNEY("Cockney", "in Cockney rhyming slang, replacing words with rhyming phrases like apples and pears (stairs), dog and bone (phone), plates of meat (feet)", StyleGroup.SLANG, forFun = true, base = "en"),
    // English parallels of Феня (#214).
    THIEVES_CANT("Thieves' cant", "in old English thieves' cant, the secret speech of 17th- and 18th-century rogues, beggars and thieves", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.THIEVES_CANT),
    POLARI("Polari", "in Polari, the old British secret slang of actors, circus and fairground people and the mid-20th-century gay scene", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.POLARI),
    SCOTS("Scots", "in Scots, with words like aye, wee, ken, bairn, dinnae, cannae, braw, lassie", StyleGroup.SLANG, forFun = true, base = "en"),
    AUSSIE("Aussie slang", "in Australian slang, with words like arvo, brekkie, mate, reckon, heaps, no worries, fair dinkum", StyleGroup.SLANG, forFun = true, base = "en"),
    JAZZ("1920s jazz", "in 1920s American jazz-age slang, with words like the bee's knees, swell, the cat's pajamas, ritzy, giggle water", StyleGroup.SLANG, forFun = true, base = "en"),
    // A poet and the music (#282).
    ELIZABETHAN("Elizabethan English", "in the English of Shakespeare's time (Elizabethan English), as verse in his manner: thou, thee, thy, thine with their own verb forms, in iambic pentameter", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.ELIZABETHAN, verse = true),
    HIP_HOP("Hip-hop", "as a short rap verse: one bar per line, rhymes at the line ends, a steady flow and hip-hop slang like lit, drip, no cap, bars, fire, homie, flex", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.HIP_HOP, verse = true),
    // Street talk (#325): everyday street speech as prose, next to Hip-hop's verse.
    STREET_TALK("Street talk", "in casual American street talk, as prose: greetings and address words like yo, wassup, bro, homie, dawg, fam, and words like finna, bet, deadass, no cap, lowkey, ain't, gonna, y'all", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.STREET_TALK),
    // Three comedy characters, under our own descriptive names (#575).
    WANNABE_STREET("Wannabe street", "in the manner of a comedy character, a suburban London lad who thinks he is a street gangster: very confident and wrong, with words like innit, wicked, respek, big up, me julie, is it because", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.WANNABE_STREET),
    NAIVE_REPORTER("Naive reporter", "in the manner of a comedy character, an over-eager visitor who reports on everything: very formal, slightly broken English with literal word order, cheerful and proud, with phrases like very nice, great success, I like", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.NAIVE_REPORTER),
    BIRMINGHAM_GANG("1920s Birmingham gang", "in the manner of a 1920s Birmingham street gang: short, cold, menacing politeness, with phrases like by order of, the old man, the lads, I'll have a word, if you please", StyleGroup.SLANG, forFun = true, base = "en", guide = SlangGuides.BIRMINGHAM_GANG),
    ARMY("סלנג צבאי", "in Israeli army slang (סלנג צבאי), with words like ג׳ובניק, חפ״ש, פזצט״א, סגירה, יציאה הביתה", StyleGroup.SLANG, forFun = true, base = "he"),
    YIDDISH("בטעם יידיש", "in Hebrew with a Yiddish flavour, with the Yiddish words Hebrew speakers use, like נו, נודניק, שלומיאל, שמאטע, פרצוף, חוצפה", StyleGroup.SLANG, forFun = true, base = "he");

    /**
     * "Rewrite this text in …", "Translate this text into Russian, writing it in …", or a fix. A
     * translation names the text's language when it is known ([sourceLanguage]: "from French into
     * German"), so a word that is spelled the same in two languages is read in the right one; without
     * it, the model finds the language itself. A [verse] style adds [VERSE].
     */
    fun task(targetLanguage: String?, sourceLanguage: String? = null): String {
        val into = if (sourceLanguage != null) "from $sourceLanguage into $targetLanguage" else "into $targetLanguage"
        val asked = when {
            targetLanguage != null && fixes ->
                "Translate this text $into. Keep the meaning and the tone, and write it correctly."
            targetLanguage != null -> "Translate this text $into, writing it $task. Keep the meaning."
            fixes -> task
            else -> "Rewrite this text $task. Keep the meaning and the language of the text."
        }
        return if (verse) "$asked $VERSE" else asked
    }

    /** The panel's main button: Translate, Fix or Rewrite. */
    fun action(translating: Boolean): Action = when {
        translating -> Action.TRANSLATE
        fixes -> Action.FIX
        else -> Action.REWRITE
    }

    /** What the panel's main button does; the panel words it. */
    enum class Action { TRANSLATE, FIX, REWRITE }

    companion object {
        /** What the panel picks before the user has chosen anything. */
        val DEFAULT = FIX

        /** What a [verse] style's task ends with (#282): a poem, not one paragraph. */
        const val VERSE =
            "Write it as a poem: put every line of verse on its own line, with line breaks between the lines, " +
                "never as one paragraph."
    }
}

/**
 * The words around the user's text. [SYSTEM] is the few-shot prompt that gave the best answers in the
 * #127 bake-off (Gemma 4 E4B on the NPU, same speed as the short prompt): the instructions, a few rules
 * and three worked examples in different languages. Kept word for word as measured (#135).
 */
object StylePrompt {
    const val SYSTEM =
        "You are the rewriting engine of a phone keyboard. Do exactly the task for the user's text. " +
            "Reply with the rewritten text only: no quotes, no explanations, no alternatives." +
            "\n\nRules:\n" +
            "- Slang means the words native speakers of that language really use today, never English slang " +
            "translated word by word.\n" +
            "- Keep the meaning, the person (I/you/he) and the tense. Do not add facts, insults or swearing that " +
            "the text does not have.\n" +
            "- When asked to translate, write natively in the target language and register.\n" +
            "\nExamples:\n" +
            "Task: Rewrite this text in the slang young people write today (Gen Z). Keep the language.\n" +
            "Text: The exam was very hard and I think I failed.\n" +
            "Answer: that exam was brutal ngl, pretty sure I flopped\n" +
            "\nTask: Rewrite this text in modern youth slang. Keep the language.\n" +
            "Text: Мне очень понравился этот фильм, советую посмотреть.\n" +
            "Answer: Фильм просто огонь, зацени обязательно\n" +
            "\nTask: Rewrite this text in a formal register. Keep the language.\n" +
            "Text: יאללה בוא נזוז, מאחרים\n" +
            "Answer: בוא נצא לדרך, אנחנו מאחרים."

    /**
     * The task, the style's guide when it has one (#208), and the text. A guide for any language has examples
     * in several, and the model then answered in theirs (#658): the answer's language is said again last.
     */
    fun user(style: Style, targetLanguage: String?, text: String, sourceLanguage: String? = null): String {
        val language = if (style.base == null) "Write the answer in ${targetLanguage ?: "the same language as the text below"}.\n" else ""
        val guide = style.guide?.let { "$it\n\n$language" }.orEmpty()
        return "Task: ${style.task(targetLanguage, sourceLanguage)}\n${guide}Text: ${text.trim()}"
    }

    /** [sourceLanguage]: the text's language for a translation, when known (see [Style.task]). */
    fun prompt(format: ChatFormat, style: Style, targetLanguage: String?, text: String, sourceLanguage: String? = null) =
        format.prompt(SYSTEM, user(style, targetLanguage, text, sourceLanguage))
}
