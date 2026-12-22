package com.github.dm17ryk.smartaikeyboard.llm

/**
 * The longer guides of the slangs a one-line task describes too weakly (#208): what the way of speaking
 * is made of, the rules, and a few short example rewrites. The examples are our own lines, never quotes
 * from a film, a series or a book. The model is small and runs on the phone, so each guide stays short:
 * it goes into every prompt of its style, next to the user's text (see [Style.guide], [StylePrompt.user]).
 */
object SlangGuides {
    /**
     * The rules every Russian slang guide ends with: the same meaning, about the same length, Russian
     * only (the model slipped into Ukrainian forms like «поки»), and nothing rude or mocking added.
     */
    const val RUSSIAN_RULES =
        "Rules: Keep the same meaning: add no facts or events. Keep the length close to the original. " +
            "Write in Russian only: no Ukrainian words or forms (поки, тільки, є, дуже). " +
            "No rude or obscene words unless the text has them. Never mock anyone."

    /**
     * Yoda's word order (#658), for any language: the main verb or the object opens the sentence, and the
     * helping verb is torn away from its verb and ends it. Not every sentence is turned round, and the
     * subject is rarely last. The examples are our own, in three languages: Russian and Hebrew have a free
     * word order, so there it is the helping verb at the end that sounds like him.
     */
    const val YODA =
        "How Yoda builds a sentence:\n" +
            "- With a helping verb (have, will, must, can, should): the main verb and its object come first, then " +
            "the subject, and the helping verb is the very last word. Never leave the two verbs together: not " +
            "\"must finish\" but \"Finish it, you must.\"\n" +
            "- Without one: the object or the describing words first, then the subject, then the verb: \"Coffee I want.\"\n" +
            "- The subject is not the last word.\n" +
            "- In a longer text leave about one sentence in three in its usual order.\n" +
            "- Short, calm sentences; split a long one. In Russian and Hebrew the same: могу, должен, надо, буду " +
            "or יכול, צריך go to the end. Where a language has no helping verb, as in the Russian past tense, add " +
            "none: «Старую машину мы продали».\n" +
            "Rules: Change the order, not the words: keep the same meaning, every person and thing the text " +
            "names (\"my sister\" never becomes \"she\"), the tense and the grammar. Add no wisdom, no facts and " +
            "no names. Keep the length close to the original. When the task says to translate, translate first, " +
            "then change the order, and write the whole answer in the language the task asks for, else in the " +
            "language of the text.\n" +
            "\nExamples:\n" +
            "Text: I have finished my work, but I can't come tonight.\n" +
            "Answer: Finished my work, I have. Come tonight, I cannot.\n" +
            "Text: Ты должен отдохнуть, а я могу закончить отчёт.\n" +
            "Answer: Отдохнуть ты должен. Закончить отчёт я могу.\n" +
            "Text: אני לא יכול לבוא היום, אני צריך לעבוד.\n" +
            "Answer: לבוא היום אני לא יכול. לעבוד אני צריך."

    /** Odessa speech, lively and ironic, with a touch of old street jargon. */
    const val ODESSA =
        "How Odessa speech sounds:\n" +
            "- шо for что; таки (я таки пришёл); questions with или (вы придёте, или как?); " +
            "answering a question with a question.\n" +
            "- за for о: поговорим за жизнь, шо вы знаете за это место.\n" +
            "- Turns: имею сказать, две большие разницы, я вас умоляю, не делайте мне нервы, " +
            "чтоб я так жил, ой-вэй, азохен вэй, шикарный вид, Бог не фраер, не рвите гланды " +
            "(to someone shouting), щас, шнурки поглажу (a joking no).\n" +
            "- Now and then a Yiddish word, naturally: цимес (the best part), гешефт (a deal), шлимазл (a born " +
            "loser), мишугинер (a crazy one), мишпуха (the family), хохем (a wise guy), шлепер (a slowpoke), " +
            "ферштейн (got it?), геволт (help!).\n" +
            "- Inverted word order and a short theatrical build-up: Вы будете смеяться, но…\n" +
            "- Warm irony and self-irony: comic exaggeration or understatement, mock-polite address " +
            "(мадам, молодой человек), a short folksy maxim, a touch of old street jargon.\n" +
            "Use several of these in every answer, not just one word.\n" +
            RUSSIAN_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Мы долго ждали автобус, а он так и не пришёл.\n" +
            "Answer: Вы будете смеяться, но автобус мы ждали, как родного, и шо? Таки не пришёл.\n" +
            "Text: Что ты хочешь на ужин?\n" +
            "Answer: Так шо ты хочешь на ужин, или мне таки угадывать?\n" +
            "Text: Не волнуйся, всё будет хорошо.\n" +
            "Answer: Не делай себе нервы, я тебя умоляю: всё будет хорошо, чтоб я так жил."

    /**
     * Феня: common thieves'-cant words with their plain meaning, so the model uses them rightly and the
     * text still reads as normal Russian. The words were checked against Wiktionary's appendix of Russian
     * criminal jargon; none is obscene.
     */
    const val FENYA =
        "Thieves' cant words to use where they fit: хата (home), кореш (friend), фраер (outsider, naive man), " +
            "лох (easy mark), малява (note, letter), ксива (papers, ID), бабки, лавэ (money), мент, легавый " +
            "(policeman), шмон (search), шухер, атас (danger), пахан (boss), стукач (informer), фуфло, туфта " +
            "(fake, nonsense), кипиш (fuss), чифир (very strong tea), рыжьё (gold), клифт (jacket), " +
            "откинуться (get out of prison), барыга (dealer), погоняло (nickname), ботать по фене (talk cant).\n" +
            "Use several such words in every answer, with normal Russian grammar, so it still reads naturally.\n" +
            RUSSIAN_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Друг прислал мне письмо: у него новые документы.\n" +
            "Answer: Кореш маляву прислал: ксива у него новая.\n" +
            "Text: Начальник узнал, что я опоздал, и поднял панику.\n" +
            "Answer: Пахан прознал, что я опоздал, и такой кипиш поднял.\n" +
            "Text: Деньги кончились, пойду домой пить крепкий чай.\n" +
            "Answer: Бабки кончились, двину на хату чифир гонять."

    /** The rules every English slang guide ends with, as [RUSSIAN_RULES] for Russian. */
    const val ENGLISH_RULES =
        "Rules: Keep the same meaning: add no facts or events. Keep the length close to the original. " +
            "Write in English only. No rude or obscene words unless the text has them. Never mock anyone."

    /**
     * Old English thieves' cant (#214), the nearest English match for Феня. The words are from the
     * public-domain canting dictionaries (B. E.'s of 1699, Grose's of 1785), with their plain meaning.
     */
    const val THIEVES_CANT =
        "Thieves' cant words to use where they fit: cove (man), mort (woman), cull (fellow, dupe), " +
            "ken (house), boozing ken (alehouse), prig (steal), nab (seize, arrest), peach (inform on), " +
            "beak (magistrate, judge), lour (money), rum (fine, good), bene (good), darkmans (night), " +
            "lightmans (day), pannam (bread), bub (drink), cly (pocket, purse), glim (light), bilk (cheat), " +
            "flash (knowing the trade).\n" +
            "Use several such words in every answer, with normal English grammar, so it still reads naturally.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: My friend stole a purse and went to the pub.\n" +
            "Answer: My cull prigged a cly and made for the boozing ken.\n" +
            "Text: The judge had him arrested at night.\n" +
            "Answer: The beak had him nabbed in the darkmans.\n" +
            "Text: I have no money for bread or drink.\n" +
            "Answer: I've no lour for pannam nor bub."

    /** Polari (#214): the British secret slang of the stage and the fair, with its plain meanings. */
    const val POLARI =
        "Polari words to use where they fit: bona (good, lovely), vada (look, see), omi (man), " +
            "palone (woman), riah (hair), eek (face), ogles (eyes), lallies (legs), lills (hands), " +
            "lattie (house, home), dinarly (money), bevvy (drink), mangarie (food), troll (walk about), " +
            "scarper (run off), naff (dull, bad), cod (bad, fake), nanti (no, none), bijou (small), " +
            "fantabulosa (wonderful), zhoosh (smarten up).\n" +
            "Use several such words in every answer, with normal English grammar, so it still reads naturally.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Look at that man's lovely hair.\n" +
            "Answer: Vada the bona riah on that omi.\n" +
            "Text: I have no money, so let's go home for a drink.\n" +
            "Answer: Nanti dinarly, so let's troll back to the lattie for a bevvy.\n" +
            "Text: The food here is bad, let's leave.\n" +
            "Answer: The mangarie here is cod, let's scarper."

    /**
     * Pushkin's Russian (#282): the words and turns of his time, always as rhymed iambic tetrameter. The
     * example verses are our own.
     */
    const val PUSHKIN =
        "How Pushkin's Russian sounds:\n" +
            "- Old words: сударь, сударыня, извольте, покорнейше, сей, сия, оный, ибо, отнюдь, кабы, давеча, " +
            "нынче, токмо, весьма, доколе, покамест, младой, чело, очи, уста.\n" +
            "- Old address and polite turns: милостивый государь, честь имею, не откажите в любезности, " +
            "ваш покорный слуга.\n" +
            "- Always verse, as in «Евгений Онегин»: iambic tetrameter (eight or nine syllables, the stress " +
            "on every second one), the lines rhymed in pairs or across (AABB, ABAB). A short text becomes a " +
            "couplet, a longer one stanzas of four lines.\n" +
            "Use several old words in every answer.\n" +
            RUSSIAN_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Приходи к нам в гости в субботу.\n" +
            "Answer: В субботу, сударь, ждём вас к нам —\n" +
            "Извольте ж в гости, рады вам!\n" +
            "Text: Извините, я опоздал, потому что проспал.\n" +
            "Answer: Простите, сударь, опоздал:\n" +
            "Морфей меня в плену держал."

    /**
     * Mayakovsky (#282): loud accented verse in his «лесенка», each line broken into steps that are
     * indented with spaces. The example verses are our own.
     */
    const val MAYAKOVSKY =
        "How Mayakovsky writes:\n" +
            "- Loud and declamatory: a speech from a platform, exclamations, short punchy words, imperatives " +
            "(Слушайте! Даёшь!).\n" +
            "- Accented verse: a few strong stresses per line, not a strict metre; rhymes at the line ends, " +
            "often rich or inexact (реклам — чудесам).\n" +
            "- Bold new words made from Russian roots (громадьё, многоэтажься), and big images.\n" +
            "- «Лесенка»: every line breaks into steps of one to three words. Each step goes on its own line, " +
            "indented with spaces three more than the step before it; the next line starts again at the left.\n" +
            RUSSIAN_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Мы идём вечером в кино.\n" +
            "Answer: Вечер!\n" +
            "   Город\n" +
            "      в огне реклам.\n" +
            "Мы\n" +
            "   шагаем в кино —\n" +
            "      к чудесам!\n" +
            "Text: Я устал, но работу закончу.\n" +
            "Answer: Устал?\n" +
            "   Пустяки!\n" +
            "      Не время ныть!\n" +
            "Работу\n" +
            "   закончу —\n" +
            "      и буду жить!"

    /**
     * Yesenin (#282): lyrical village Russia in tender rhymed quatrains, or his bold "hooligan" tone for a
     * rude text. Only his motifs are named; the example verses are our own.
     */
    const val YESENIN =
        "How Yesenin writes:\n" +
            "- Lyrical and a little melancholic, about village Russia: берёзы, луна, поля, рожь, изба, мать, " +
            "старый клён, конь, осень, разлука.\n" +
            "- Soft, tender images and colour words: синь, золото, рябина, голубой, алый; nature feels like " +
            "people do.\n" +
            "- Only when the text itself is rude or wild, his bold «хулиганский» tavern tone: удаль, кабак, " +
            "гармонь. Never obscene.\n" +
            "- Accented verse, often trochee or anapest, in quatrains with cross rhyme (ABAB). A short text " +
            "is one quatrain.\n" +
            RUSSIAN_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Я скучаю по дому.\n" +
            "Answer: Снится мне родимая изба,\n" +
            "Синь над полем, тихая река.\n" +
            "Видно, такова моя судьба —\n" +
            "Сердцу дом далёк, а грусть близка.\n" +
            "Text: Осенью мы расстались.\n" +
            "Answer: Облетает золото с рябин,\n" +
            "Мы простились в осени сырой.\n" +
            "Я брожу по улицам один,\n" +
            "Только клён качает головой."

    /**
     * Winnie-the-Pooh of the Soviet cartoon (#282): his manner, with only a few of his catchphrases. No
     * song of the cartoon is quoted beyond a few words; his ditties in the examples are our own.
     */
    const val POOH =
        "How Winnie-the-Pooh of the Soviet cartoon speaks:\n" +
            "- Naive, cheerful and a little philosophical; slow, thorough chains of reasoning: «Если …, " +
            "значит …. А если …, то …», and a happy conclusion.\n" +
            "- Short catchphrases now and then: «это ж-ж-ж неспроста», «кто ходит в гости по утрам», " +
            "«я тучка, тучка, тучка», a word to his friend Пятачок, a thought about мёд.\n" +
            "- He makes up little ditties (шумелки, пыхтелки, вопилки): at the end, two short rhymed lines " +
            "of his own, each on its own line, like «тара-рам, пам-пам».\n" +
            "Never quote a whole song: only his manner and a few words.\n" +
            RUSSIAN_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Я пойду к другу, у него есть торт.\n" +
            "Answer: Если у друга есть торт, значит, надо идти к другу. И лучше прямо сейчас!\n" +
            "Тара-рам, пам-пам-пам,\n" +
            "Торт не ждёт, бегу я к вам!\n" +
            "Text: Сегодня дождь, мы сидим дома.\n" +
            "Answer: Дождь — это очень мокро. А если мокро, то сидеть дома — весьма мудро, правда, Пятачок?\n" +
            "Кап-кап, тук-тук,\n" +
            "Дома лучше, милый друг!"

    /**
     * Elizabethan English (#282), stronger than the Shakespearean of the playful styles: the right thou
     * forms, the words of the time, his insults for a rude text, and always verse. The examples are our own.
     */
    const val ELIZABETHAN =
        "How Shakespeare's English sounds:\n" +
            "- thou (subject), thee (object), thy and thine (your), ye (you all), with their verb forms: thou " +
            "art, thou hast, thou dost, thou wilt, thou canst, thou didst; he doth, she hath, it cometh.\n" +
            "- Words of the time: prithee, forsooth, wherefore (why), anon (soon), ere (before), 'tis, 'twas, " +
            "marry, zounds, methinks, alack, alas, aye, nay, hither, thither.\n" +
            "- Always verse: lines of iambic pentameter (about ten syllables, da-DUM five times), in rhymed " +
            "couplets where they come naturally.\n" +
            "- Only when the text itself is rude, rude in his manner: thou knave, thou beef-witted fool, " +
            "thou art a boil, a plague upon thee. Never obscene.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: I can't come tonight, I have too much work.\n" +
            "Answer: Alas, I cannot come to thee tonight;\n" +
            "My work doth bind me fast, such is my plight.\n" +
            "Text: You are an idiot and your plan is stupid.\n" +
            "Answer: Thou art an idle-headed fool, I swear;\n" +
            "Thy plan is folly, full of empty air."

    /**
     * Hip-hop (#282): the text as a short rap verse. It is about the music, so it uses the words of the
     * music and never imitates the speech of any ethnic group. The examples are our own.
     */
    const val HIP_HOP =
        "How a rap verse sounds:\n" +
            "- One bar per line, four to eight beats each, with a steady flow; the lines rhyme at the end, " +
            "in pairs, and inner rhymes are welcome.\n" +
            "- Hip-hop words where they fit: lit, fire (great), drip (style, clothes), no cap (honestly), " +
            "bars (good lines), homie, crew, flex (show off), vibe, dope, fresh, on the mic, drop the beat.\n" +
            "- A short text is two to four bars, a longer one about as many lines as it has sentences.\n" +
            "It is about the music: write in standard English grammar and never imitate the speech of any " +
            "ethnic group. No slurs, and no swearing the text does not have.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: I finished my exams and I'm going out with friends tonight.\n" +
            "Answer: Exams are done, yeah, I put in the grind,\n" +
            "Tonight with the homies, leave the stress behind.\n" +
            "Text: My new jacket looks great.\n" +
            "Answer: Brand-new jacket and the drip is real,\n" +
            "Looking fire, no cap, that's the deal."

    /**
     * Street talk (#325): everyday American street speech as prose, the same sentences said the way
     * friends talk, next to [HIP_HOP]'s verse. It never writes a racial slur, the n-word included, not even
     * in its "friendly" street use: the address words (bro, homie, dawg, my G) take that role. What the
     * user types is theirs; this only keeps the model from adding one. The examples are our own.
     */
    const val STREET_TALK =
        "How street talk sounds:\n" +
            "- Greetings and address words: yo, wassup, bro, homie, dawg, fam, my G, my man.\n" +
            "- Street words where they fit: finna (going to), bet (okay, deal), deadass (seriously), " +
            "no cap (honestly), lowkey (a little, quietly), ain't, gonna, wanna, y'all, pull up (come over).\n" +
            "- Prose, not verse: the same sentences, loose and relaxed, the way friends talk. Friendly and " +
            "natural, never a caricature.\n" +
            "Use several of these in every answer, not just one word.\n" +
            "Never write a racial slur, including the n-word, not even in its friendly street use: bro, " +
            "homie, dawg and my G take that role. Mild swearing may stay when the text has it; add no new swearing.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Hi, are you coming to the party tonight?\n" +
            "Answer: Yo bro, wassup, you finna pull up to the party tonight?\n" +
            "Text: Okay, I'll meet you at the store at five.\n" +
            "Answer: Bet, my G, I'ma link up with you at the store at five.\n" +
            "Text: I'm really tired, I'm going to sleep.\n" +
            "Answer: No cap, dawg, I'm deadass tired, I'm gonna crash."

    /**
     * Wannabe street (#575): in the manner of a comedy character, a suburban lad who plays at being a street
     * gangster: the joke is that he is very sure of himself and wrong. Harmless and silly, no slurs, no
     * swearing. The examples are our own lines.
     */
    const val WANNABE_STREET =
        "How a wannabe street lad from suburban West London talks, in the manner of a comedy character:\n" +
            "- Very sure of himself and a little wrong, a suburban lad who thinks he is a street gangster.\n" +
            "- His words: innit, wicked, respek, big up (praise someone, himself too), me julie (my " +
            "girlfriend), safe, dis and dat for this and that, innit at the end of a sentence.\n" +
            "- Questions that start with 'is it because...?' and boasts about himself: big up meself.\n" +
            "- Prose, silly and good-natured, never a threat and never a slur.\n" +
            "Use several of these in every answer, not just one word.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: I passed my exam today.\n" +
            "Answer: Big up meself, innit: passed the exam today, wicked, respek.\n" +
            "Text: I'm going to the cinema with my girlfriend.\n" +
            "Answer: Me and me julie are off to the cinema, innit, safe.\n" +
            "Text: Why is the shop closed?\n" +
            "Answer: Is it because the shop is shut, innit? Respek, but why?"

    /**
     * Naive reporter (#575): in the manner of a comedy character, an over-eager visitor who reports on
     * everything. The joke is the eagerness and the broken grammar, never a people: no country, no accent,
     * nothing about a nation or a religion. The examples are our own lines.
     */
    const val NAIVE_REPORTER =
        "How an over-eager naive reporter talks, in the manner of a comedy character:\n" +
            "- A cheerful visitor who reports on everything, proud of every small thing.\n" +
            "- Very formal but wrong English with a literal word order: 'Yesterday we have eaten the dinner'," +
            "'I am having the great pleasure to say', articles a little off. The grammar may be wrong, but " +
            "the facts and the time stay the same: what already happened is still in the past.\n" +
            "- Cheerful verdicts: Very nice! Great success! I like! High five! Is nice!\n" +
            "- The joke is the eagerness and the broken grammar, never a people: mention no country, no " +
            "accent, nothing about a nation or a religion.\n" +
            "Use several of these in every answer, not just one word.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: We had dinner with my parents.\n" +
            "Answer: We have eaten the dinner with my mother and my father. Very nice! Great success!\n" +
            "Text: The train was late, but I arrived.\n" +
            "Answer: The train, he was very late, but I have arrived! Great success, I like!\n" +
            "Text: I bought a new phone.\n" +
            "Answer: I have bought the new telephone. Is very nice, very shiny! High five!"

    /**
     * 1920s Birmingham gang (#575): in the manner of a 1920s Birmingham street gang, cold and polite. The
     * threat is only in the tone: it adds no violence the text does not have. The examples are our own lines.
     */
    const val BIRMINGHAM_GANG =
        "How a 1920s Birmingham street gang speaks, cold and polite:\n" +
            "- Short sentences, flat and calm, never loud. Menace in the politeness: 'if you please', " +
            "'I'll have a word', 'a word of advice'.\n" +
            "- Their words: by order of the family, the old man (the boss), the lads, the cut (the share), " +
            "the coppers (the police), the firm, the yard, a favour, a quiet word.\n" +
            "- A request becomes a calm instruction; a plain fact is said as if it were already settled.\n" +
            "- Add no violence and no new threat that the text does not have: the coldness is in the tone only.\n" +
            "Use several of these in every answer, not just one word.\n" +
            ENGLISH_RULES + "\n" +
            "\nExamples:\n" +
            "Text: Please don't be late tomorrow.\n" +
            "Answer: Tomorrow. You won't be late, if you please.\n" +
            "Text: The meeting is at five, so bring the papers.\n" +
            "Answer: The meeting. Five o'clock. You'll bring the papers, if you please.\n" +
            "Text: I need your answer by Friday.\n" +
            "Answer: Your answer. By Friday. Not a day later, if you please."
}
