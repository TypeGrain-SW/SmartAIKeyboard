"""Builds the proper-noun list of one language (#370): app/src/main/assets/names/<lang>.txt.

The keyboard's dictionaries are lower-cased word counts, so they cannot tell "paris" is written
"Paris". Tatoeba's sentences keep their case: this script counts, for every word of the dictionary,
how often the sentences write it with a capital and how often in lower case, and keeps the words
that are (almost) always written with one.

Usage (Python 3, standard library only):
  python tools/make_proper_nouns.py <lang> <sentences.tsv.bz2> <dict.txt> <out.txt>

  <sentences.tsv.bz2>  Tatoeba's per-language export ("id<TAB>lang<TAB>text"), e.g.
                       https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2
                       (rus, deu, ukr for Russian, German, Ukrainian). Not kept in the repository.
  <dict.txt>           the language's dictionary ("word<TAB>count", most frequent first):
                       app/src/main/assets/dict/<lang>.txt, or a test language's sim/lang/<lang>/dict.txt.

How a word is judged:
  - Every 50th sentence by id is skipped: those are the held-out evaluation sentences
    (app/src/test/resources/eval, sim/lang/*/sentences.txt), so the evals never see their own answers.
  - A use counts only right after another word, with nothing but spaces, a comma, a hyphen or an
    apostrophe between them: never at the start of a sentence, nor after a period, a quote, a dash
    or a bracket, where any word may start with a capital.
  - Words split at apostrophes and hyphens, as the keyboard splits them ("Tom's" is "Tom" + "s").
  - A capital use is a word whose first letter, or a later one, is a capital ("Paris", "McDonald",
    "YouTube"); a word all in capitals ("USA") is not counted at all (abbreviations have their own list).
  - A name, put in by itself: written with a capital in at least SHARE of its counted uses, and at
    least MIN_CAPITAL times (MIN_CAPITAL_ONE_LETTER for a one-letter word: English "I").
  - Offered only (" ?"): written with a capital in at least OFFER_SHARE of its uses and at least
    OFFER_MIN_CAPITAL times, and not one of the OFFER_MIN_RANK most frequent words: a word that is
    also an ordinary word ("Turkey" and "turkey") gets its capital form on the strip, one tap away.
  - The written form is the most frequent capital spelling.
  - DENY lists the words checked by hand that pass the counts but are ordinary words too often in
    everyday text (Tatoeba writes far more about "Tom" than about volumes, "тома").
  - Adjectives and participles that are part of a name ("Южную Америку", "Северную Корею",
    "Соединённых Штатов", "New York", "Great Britain") are ordinary words on their own ("на южную
    сторону", "соединённых проводов", "a new car"): they are only offered, never put in by
    themselves, whatever the counts. OFFER_ONLY lists them by hand; for Russian, ADJECTIVE_STEMS
    (directions, colours, sizes, age) with any adjective ending, and ADJECTIVE_ENDING (endings only
    adjectives and participles have) catch the other forms, except the names in KEEP_NAME
    (a surname declined like an adjective: "Достоевского").
  - A Russian form declined from a frequent ordinary word is only offered too ("томе", "томом" of
    "том", a volume: "во втором томе"): its stem without a case ending (DECLINED_ENDING) is one of
    the OFFER_MIN_RANK most frequent words of the dictionary and is used in lower case at least
    STEM_MIN_LOWER times, at least STEM_LOWER_SHARE of its uses. Tatoeba writes "Томе" about Tom far
    more often than about volumes, so the form's own counts cannot tell.
  - So is a Russian name that is also a masculine noun ("Боб", "Боба", "Бобом" and "боб", a bean):
    its stem (the name itself, or a listed name it is a case form of) is used in the plural
    (PLURAL_ENDING: "бобы", "бобов") in lower case at least PLURAL_MIN_LOWER times, at least
    PLURAL_LOWER_SHARE of those uses. A first name is almost never put in the plural, an ordinary
    noun often is; the name's own forms cannot tell, as Tatoeba writes far more about Bob than beans.
  - OFFER_ONLY also lists, by hand, names that are everyday words outside Tatoeba's sentences
    ("valentine", "titan", "кубы", "лили", "вене"): Tatoeba writes them almost only as names.
  - EXTRA_NAMES lists, by hand, names Tatoeba's sentences lack: put in by themselves like any name.
    The dictionary has their lower-case spelling only as the name ("зоя": Зоя, #464), so the
    keyboard must know it is a name to judge it (Corrector.nameSlip).
  - UNITS lists the units named after people ("newton", "tesla", "henry", "ньютон"): written in
    lower case as units, so only offered, whatever the counts.
  - An English word whose other number is a frequent ordinary word is only offered too ("dungeons":
    "dungeon" is written in lower case; Tatoeba writes "Dungeons" for the game): see COMMON_RANK.
    Tatoeba has few sentences about it, so the word's own counts cannot tell.

Per-language rules need no code: English capitalises weekdays, months, languages and nationalities,
and Tatoeba's English does too; Russian writes them in lower case, so they never qualify. German
capitalises every noun, and the same counts capitalise its nouns.

More names from a dictionary that marks them (#643): Tatoeba's sentences write about a few hundred
people and places, so most first names, surnames, places and brands never reach the counts above.
  - Russian: OpenCorpora (CC BY-SA 3.0, read with pymorphy3, as tools/dict_paradigms reads it) tags
    every reading of a word; a word all of whose readings are a first name, surname, patronymic, place,
    organisation or trade mark (Name, Surn, Patr, Geox, Orgn, Trad) is a name ("оля", "ксюша").
  - English: the Hunspell dictionary en_US (SCOWL; read with spylls) has a name only with its capital:
    a word it lacks in lower case but has as a capitalised entry is a name ("liam", "kyle").
  A name from these is put in by itself only when the counts agree: Tatoeba writes it in lower case
  after a word at most LEXICON_LOWER_SHARE of the times it writes it at all. It is at least
  LEXICON_MIN_LENGTH letters long, or one letter shorter and written with a capital in Tatoeba at least
  MIN_CAPITAL_SHORT times ("рон", "рик"); a word with a hyphen never is one (the keyboard splits words
  there). LEXICON_DENY lists those checked by hand that are ordinary words all the same ("эмм", "hun").
  For Russian, never an adjective ("чикагский" is written in lower case), never a place,
  organisation or trade mark whose other forms Tatoeba writes in lower case more often than that
  (OpenCorpora tags a few ordinary nouns as places: "минивэн"), and never a surname alone that
  Tatoeba never writes with a capital in any form (OpenCorpora reads "вагине" as the surname Вагин).
  A word the Hunspell ru_RU dictionary has in lower case ("калиф", "кассандра") is only offered:
  ru_RU is a filter only, none of its words are added.
  NAMES_OVER_RARE_WORDS lists frequent first names whose only other reading is a rare word: OpenCorpora
  also reads "юля", "катя" as gerunds of "юлить", "катить".
  - AMBIGUOUS_NAMES lists, by hand, first names that are also ordinary words ("роза", a rose; "bill"):
    only offered (" ?"), as any such word; one of the OFFER_MIN_RANK most frequent words ("mark",
    "любовь") is not even offered (" !"). For Russian, every singular case form OpenCorpora has for the
    name ("розу", "розой"). Each is written with a mark for the context rule (engine/ProperNouns.kt):
    "f" and "m", a woman's and a man's name in the nominative; "d", the dative; "o", another case; "p",
    a person's name in English ("Роза ?f", "Розе ?d", "Розу ?o", "Mark !p").
  - BRANDS lists well-known brands and apps by hand with their written form ("WhatsApp", "ВКонтакте"),
    " ?" on those that are also ordinary words ("Apple", "Озон").
  - CUES lists, by hand, the words after which a name of AMBIGUOUS_NAMES is the person ("Пришла роза" is
    "Пришла Роза"; "подарил розу" stays): written as "@name-after <class> <words>" lines. Class "*"
    (greetings, kinship, address: "привет", "тётя", "hi") goes with every marked form; "f" and "m"
    (past-tense verbs of speech and motion: "пришла", "сказал") with a nominative of the same gender,
    whose subject it is, and with the dative, whom it is said to ("позвонил Розе"); never with another
    case ("спросила розу" may be about a rose). Verbs that take a thing as their object ("написал
    роман", "подарил", "просил") are not cues.

Usage with the second source: python tools/make_proper_nouns.py <lang> <sentences> <dict> <out> [<hunspell>]
  where <hunspell> is the path of en_US or ru_RU without its extension (en_US.dic and en_US.aff,
  ru_RU.dic and ru_RU.aff, from https://github.com/LibreOffice/dictionaries); Russian needs pymorphy3
  and pymorphy3-dicts-ru installed (tools/dict_paradigms/requirements.txt); both need spylls.

Brands and family names from Wikidata (CC0, #678): python tools/make_proper_nouns.py <lang> <sentences>
<dict> <out> <hunspell> tools/wikidata_names. The folder holds a small pinned snapshot (see its fetch.py
and SNAPSHOT.txt); it is read as data only.
  - Brands (brands.tsv): the English label (en) or the Russian label and aliases (ru) of a well-known
    brand, company, product, app or website with at least MIN_SITELINKS sitelinks. Not an item whose
    English or Russian label is in lower case: a kind of thing ("blouse", "блузка"). A spelling is taken
    when it is one word of the language's letters (BRAND_LETTERS), at least LEXICON_MIN_LENGTH long, with
    a capital and not all in capitals (an abbreviation), and not in WIKIDATA_DENY. A Russian one must
    spell the English name in Russian letters (NAME_LIKENESS: "Ватсап" of WhatsApp, not "Яблочники", a
    nickname of Apple), and not be the Latin name in look-alike letters (LOOKALIKE: "Орега" for Opera).
    A Russian spelling that starts with "Е" for an English "E" is a typo ("ЕксонМобил": Russian writes
    "Э"; but "Евро" for "Euro").
    One brand has one spelling: all the items with one English name (english_key) and the hand list
    BRANDS are one brand. Of its spellings that are one word written two ways (one_word: a translit
    likeness of SAME_WORD or more, or two letters swapped: "Авалар" of "Алавар"; not a compound with
    another ending, "УралАЗ" beside "УралЗИС") only one is taken: the hand list's, else a Russian label
    (the one of most sitelinks), else the one the dictionary ranks first, else the one most like the
    English name by VARIANT_TIE or more; with none of these, none is taken (trusted_spellings). A hand
    list spelling also stands against a variant it is like by VARIANT_LIKENESS ("Тоёта" of "Тойота").
    The others are left out everywhere, as misspellings for the keyboard to fix, and printed as notes.
    Of several brands with one spelling, the one with the most sitelinks gives the written form; the
    hand list BRANDS still says how its brands are written.
    A spelling is an ordinary word too when the spelling dictionary has it in lower case, Tatoeba writes
    it in lower case after a word more than LEXICON_LOWER_SHARE of the times, the rules above only
    offer it (a unit: "siemens"), or, for Russian, OpenCorpora has a reading of it that is no name
    ("дзен"; "тойота", a car).
    Wikidata alone never makes a word of the dictionary a name: the dictionary is in lower case, so it
    cannot tell "Оранж" from "оранж". One the dictionary has is only offered (" ?"), and never when it
    is one of the COMMON_RANK most frequent words ("signal"; for no ordinary word, the OFFER_MIN_RANK).
    It is put in by itself only when the counts, a name dictionary (OpenCorpora, en_US) or a sure entry
    of the hand list say so; each such entry and its proof is written to OUT_DIR/proofs_<lang>.txt,
    which ProperNounsTest checks against the lists.
    One the dictionary lacks, and no ordinary word, is a name and is added to the dictionary too, after
    the WIKIDATA_MARKER line at its end (scored as its rarest word, like tools/dict_paradigms' forms), and
    so is a brand of the hand list BRANDS the dictionary lacks ("Авито", "Venmo"); but not one a slip
    from a word people type (one_slip: one of the SLIP_RANK most frequent words, not a name, with a near
    key, a doubled, left-out or swapped letter, or a lost space: "claas" of "class", "hattrick" of "hat
    trick"), which would keep the keyboard from fixing that slip.
    tools/dict_paradigms reads no form from these words and writes them back as they are; run this
    after it all the same, so that a brand that has become one of its forms is listed once.
  - Russian family names (surnames_ru.tsv): a surname alone that Tatoeba never writes with a capital
    (see above) is offered (" ?") when Wikidata has its lemma as a family name (Q101352): the sentences
    cannot tell it from an ordinary word, so it is never put in by itself. The lemmas checked are written
    to OUT_DIR/surname_candidates_ru.txt, which fetch.py copies into the snapshot and sends to Wikidata.
  - Russian first names (given_names_ru.tsv, #725): the given names of the people of Russia, the Soviet
    Union, the Russian Empire, Ukraine, Belarus, Kazakhstan and Israel, with their Russian label in
    Russian letters (RUSSIAN_NAME), that at least GIVEN_MIN_PEOPLE of those people have ("Дмитрий",
    "Юлия"), but not another language's spelling of a Russian name (the hand list GIVEN_DENY: "Алег",
    "Вольга"); and the short and affectionate forms of the hand list HAND_NAMES, which Wikidata has no
    item for ("Дима", "Юля"). Each in every singular case form of its OpenCorpora first-name reading
    (name_forms: not a guess, the vocative "Юль" nor a form that is no standard Russian, "Ольгя"), also
    with "е" for "ё" ("Лёша", "Леша"); a short form of the hand list OpenCorpora lacks declines by the usual
    endings (regular_name_forms: "Ляля"), and the hand list HAND_FORMS gives the forms of a few by hand
    ("Дмитро"). A form is a name, put in by itself, and added to the dictionary when it lacks it. A form
    that is an ordinary word too (ordinary_reading: the hand list GIVEN_OFFER, "соня"; Tatoeba writes it
    in lower case; a rule above only offers it; or OpenCorpora reads it as a word other than a gerund,
    "паши" of "пахать") is decided by its use: a name when Tatoeba writes it with a capital inside
    sentences at least NAME_MIN_USE times and in NAME_SHARE of the times; otherwise, also when the
    sentences have too little of it, only offered (" ?", with the mark of AMBIGUOUS_NAMES), and never
    listed when it is one of the OFFER_MIN_RANK most frequent words ("любой" of "Люба"). The hand list
    GIVEN_SURE overrules the readings, with its reason ("лене": "лён" is hardly written). A form the
    dictionary lacks is left out when a slip of a frequent word types it at least SLIP_CLEAR (twice) as
    often as people mean it (slip_sources, see SLIP_KINDS: "юля" of "для"): known, it would keep the
    keyboard from fixing that slip. It is still listed, with the mark " ^" (slip_names, #743): no word of
    the dictionary, a name only where the user typed its capital by hand inside a sentence; the places
    left out so, with all their forms, are marked the same. Every form is written to OUT_DIR/first_names_ru.txt with its numbers
    and what became of it, and the names that are ordinary words too, and the forms that are words of
    the dictionary, have their proof in OUT_DIR/proofs_ru.txt.
    A form another rule listed keeps its entry. The hand list SURE_NAMES lists places and well-known
    people's surnames that are names in every case form ("Урал", "Лукашенко"), checked against slips as
    the first names are. #731 takes the other places.
  - Israel's towns in English (places.tsv, #748): each word of the English label of a town of Israel of
    ISRAEL_SURE_POP people or more, or of SETTLEMENT_MIN_LINKS sitelinks or more, and the other spellings of
    EN_HAND_PLACES ("Herzlia", "Akko"); each word gets its capital ("Ramat", "Gan"). Not a district or a
    council (EN_NOT_A_PLACE), a particle in lower case ("al"), nor a word of fewer than EN_MIN_LENGTH
    letters; an apostrophe is dropped, as the dictionary has none ("Ra'anana": "Raanana"). A word another
    rule lists keeps its entry. A word of the dictionary that is an ordinary word too (en_US has it in
    lower case, Tatoeba writes it so more than LEXICON_LOWER_SHARE of the times, or OFFER_ONLY) is left
    alone when it is one of the COMMON_RANK most frequent ("Bat", "Beer"), else only offered; one that is
    no ordinary word is a name ("Netanya"), its proof in OUT_DIR/proofs_en.txt. A word the dictionary
    lacks is a name and added to it, unless one slip from a frequent word (one_slip) types it; a town of
    Israel of ISRAEL_SURE_POP people or more whose whole name is that word, and the hand list, are kept
    all the same, as in #731 ("Lod", "pod"). A word of a longer name is not ("Hod" of "Hod HaSharon", a
    slip of "god"): nobody types it alone. Every word is written to OUT_DIR/places_en.txt with what became of it.
  - More of #725: the well-known names the rules above miss, each with a row in OUT_DIR/people_<lang>.txt.
    Russian (known_people): the family names of FAMILY_MIN_PEOPLE people of the countries of the first names, or
    of one person of FAMILY_MIN_TOP sitelinks (family_names_ru.tsv: "Новиков", "Руденко"), for a man and a woman
    in every singular case; the words of the names of characters of CHARACTER_MIN_LINKS sitelinks
    (characters.tsv: "Хагрид", "Уизли"; a woman's name in a consonant does not decline: "Грейнджер"); Israel's
    parliament, services and parties (organisations_il.tsv: "Кнессет"); and the hand lists HAND_CHARACTERS and
    HAND_WRITTEN ("ЦАХАЛа"), only for what the logs showed. Decided as the first names, more carefully.
    English (english_people): the first names of EN_GIVEN_MIN_PEOPLE people (given_names_en.tsv: "Zoe") and
    the characters; one that is an ordinary word too is left as it is.
    Brands of more kinds, and those with no English label of their own, are in brands_more.tsv.
  The snapshot's files must match the SHA-256 in its SNAPSHOT.txt (check_snapshot); this script writes
  nothing into the snapshot folder.

Hebrew places and names (#748): python tools/make_proper_nouns.py he app/src/main/assets/dict/he.txt
tools/wikidata_names. Hebrew has no capitals, so a place is just a word of the dictionary: there is no
names list, and Tatoeba's counts cannot tell a town from a word. The words are the Hebrew labels of the
places of the snapshot (places.tsv), split at spaces, hyphens and the maqaf, a word after the first without
the "ו" (and) it starts with when it is no word of the dictionary ("יהודה ושומרון", he_words), and the hand
lists:
  - every word of a town of Israel of ISRAEL_SURE_POP people or more, the towns of HE_HAND_PLACES and
    every word of a country are sure: changing the town somebody lives in, or a country, typed right, is
    the worse fault;
  - every word of a town of Israel with SETTLEMENT_MIN_LINKS sitelinks or more, and another place with
    WELL_KNOWN_LINKS or more whose name is one word (or names joined by "ו"), are taken unless one slip
    from one of the SLIP_RANK most frequent words (one_slip, with the Hebrew rows of KEY_ROWS; for a place
    outside Israel also one letter more than one of the HE_EXTRA_LETTER_RANK most frequent: one_letter_more);
  - never a district or a council (HE_NOT_A_PLACE), a word of fewer than HE_MIN_LENGTH letters, a word with
    a geresh (the dictionary has none, #761), nor one known already: a word of the dictionary, or one of
    the language's attached prefixes and a word of HE_MIN_STEM letters or more ("השרון"). Only the base
    form is added: the keyboard reads the prefixes ("בחולון");
  - the names of HE_HAND_NAMES are sure, those of HE_NAMES and the first names of HE_GIVEN_MIN_PEOPLE people of
    Israel (given_names_he.tsv, #725) taken unless one slip from a frequent word;
    HE_DENY leaves out words by hand, with the reason.
The words are added after the HE_MARKER line at the end of dict/he.txt with WIKIDATA_COUNT; the pairs of
the words of Israel's towns of several words ("פתח תקווה"), each part known as the keyboard knows it
(also by an attached prefix: "הוד השרון"), that he.bigrams.txt lacks after its
HE_PAIRS_MARKER line with HE_PAIR_COUNT, for the next word. Every word looked at is written to
OUT_DIR/places_he.txt with what became of it.
"""
import bz2
import math
import os
import re
import sys
from collections import Counter, defaultdict
from difflib import SequenceMatcher

SHARE = 0.97
MIN_CAPITAL = 5
MIN_CAPITAL_ONE_LETTER = 1000
OFFER_SHARE = 0.6
OFFER_MIN_CAPITAL = 20
OFFER_MIN_RANK = 1000
STEM_MIN_LOWER = 100
STEM_LOWER_SHARE = 0.05
PLURAL_MIN_LOWER = 10
PLURAL_LOWER_SHARE = 0.9
# Another form of the word ("dungeon" of "Dungeons") that is an ordinary word: one of the COMMON_RANK
# most frequent words of the dictionary (the top 20,000 make 97.8% of all the words counted in the
# English one: the words people actually type), used in lower case at least FORM_MIN_LOWER times and
# at least FORM_LOWER_SHARE of its uses. Not the word's own counts: a name is common in the dictionary
# too ("john", "paris"), whose counts are lower-cased, so they cannot tell a name from a word.
COMMON_RANK = 20000
FORM_MIN_LOWER = 5
FORM_LOWER_SHARE = 0.9
HELD_OUT_EVERY = 50

# Words checked by hand: Tatoeba writes them as names, but they are common ordinary words too.
DENY = {
    'ru': {
        'бах',   # "бах!" (bang), an interjection far more often than Bach
        'тома',  # genitive of "том" (volume): "второго тома"
        'южно',  # an adverb, in the dictionary since #703; the sentences have it in "Южно-Африканская"
    },
}

# Words checked by hand that are part of names but ordinary words on their own: offered only.
OFFER_ONLY = {
    'en': {
        'north', 'south', 'east', 'west', 'northern', 'southern', 'eastern', 'western', 'central',
        'upper', 'lower', 'middle', 'far', 'near', 'new', 'old', 'great', 'grand', 'big', 'little',
        'red', 'white', 'black', 'green', 'blue', 'golden', 'royal', 'holy', 'united',
        'pacific',   # "a pacific gesture" (peaceful)
        'catholic',  # "catholic tastes" (wide-ranging)
        # Everyday words that Tatoeba writes almost only as names.
        'valentine', 'titan', 'jubilee', 'inquisition', 'pantheon', 'coliseum', 'cupid', 'hadron',
        'westerners', 'orientals', 'republicans', 'ripper', 'amazon', 'martian',
        'chile',   # the pepper
        'franks',  # sausages
        'swede',   # the vegetable
        'afghan',  # a blanket
        'mu',      # the Greek letter
        'ph',      # "pH"
        'dolly',   # a doll; a camera dolly
        'sierra',  # a mountain range; the radio letter
        # Found by checking every name against a cased spelling dictionary (Hunspell en_US, #376):
        # everyday words written in lower case, too rare in Tatoeba for the counts to tell.
        'musk', 'zeppelin', 'regency', 'babel', 'ottomans', 'sanders', 'hanks', 'souk', 'amaryllis',
        'pompadour', 'autobahn', 'gospels', 'neanderthals', 'mammon', 'guarani',
        'xi',      # the Greek letter
    },
    'ru': {
        'берлинская',  # "берлинская лазурь"; Берлинская стена
        'лазурном',    # "в лазурном небе"; на Лазурном берегу
        'нобелевской', 'нобелевскую',  # "нобелевский лауреат" is written in lower case
        'османской', 'саудовской',     # "османский султан", "саудовский принц"
        'парковой',    # "в парковой зоне"
        'аравийском',  # "на аравийском базаре"; на Аравийском полуострове
        'полярную',    # "полярную ночь"; Полярную звезду
        'востоком', 'западом',  # "между востоком и западом"; Ближним Востоком
        'соединённым', 'соединенным',  # "соединённым проводом"
        # Everyday words that Tatoeba writes almost only as names.
        'грека',      # genitive of "грек" (a Greek), written in lower case
        'кубы',       # cubes; Кубы (Cuba's)
        'лили',       # "лили воду" (poured)
        'стрелец',    # an archer; the sign
        'медведицу',  # a she-bear; Большую Медведицу
        # Found by checking every name against a cased spelling dictionary (Hunspell ru_RU, #376).
        'бордо',        # the colour; Бордо (the city)
        'коллегии',     # "коллегия адвокатов"
        'олимпийские',  # "олимпийский чемпион" is written in lower case
        'бора',         # genitive of "бор" (a pine forest); Нильса Бора
        'иуда',         # "иуда" (a traitor)
        'квинта',       # the musical fifth; genitive of Квинт
        # "кровь в вене" (a vein); "в Вене" (Vienna). Every case form of "вена", listed or not yet.
        'вена', 'вены', 'вене', 'вену', 'веной', 'вен', 'венам', 'венами', 'венах',
        'машу',    # "машу рукой" (I wave); Машу (Masha)
        'перу',    # dative of "перо" (a pen, a feather); Перу (Peru)
        'сахары',  # plural of "сахар" ("простые сахары"); Сахары (the Sahara's)
    },
}
# Names checked by hand that Tatoeba's sentences lack (the forms the dictionary has): names, whatever the
# counts. The dictionary has "зоя" only as the name; Tatoeba writes "Зою" once and the others never (#464).
EXTRA_NAMES = {
    'ru': {'Зоя', 'Зои', 'Зое'},
    # Common first names the other rules miss (#725).
    'en': {'Liam', 'Ava', 'Jen', 'Donna'},
}
# Units named after people: written in lower case as units ("a force of one newton", "1 tesla",
# "сила в один ньютон"), so only offered, whatever the counts (Tatoeba writes about Newton and Tesla,
# not units). The SI units and the common older ones (gauss, curie), with their plural forms. Not the
# scales written with a capital ("degrees Celsius", "градусов Цельсия"); German writes every noun,
# unit names too, with a capital, so it has none.
UNITS = {
    'en': {
        'ampere', 'amperes', 'volt', 'volts', 'watt', 'watts', 'joule', 'joules', 'kelvin', 'kelvins',
        'hertz', 'pascal', 'pascals', 'ohm', 'ohms', 'coulomb', 'coulombs', 'henry', 'henries', 'henrys',
        'weber', 'webers', 'siemens', 'tesla', 'teslas', 'newton', 'newtons', 'farad', 'farads',
        'gray', 'grays', 'sievert', 'sieverts', 'becquerel', 'becquerels', 'gauss', 'curie', 'curies',
    },
    'ru': {
        'ампер', 'ампера', 'амперу', 'ампером', 'ампере', 'амперы', 'амперов',
        'вольт', 'вольта', 'вольту', 'вольтом', 'вольте', 'вольты', 'вольтов',
        'ватт', 'ватта', 'ватту', 'ваттом', 'ватте', 'ватты', 'ваттов',
        'джоуль', 'джоуля', 'джоулю', 'джоулем', 'джоуле', 'джоули', 'джоулей',
        'кельвин', 'кельвина', 'кельвину', 'кельвином', 'кельвине', 'кельвины', 'кельвинов',
        'герц', 'герца', 'герцу', 'герцем', 'герце', 'герцы', 'герцев',
        'паскаль', 'паскаля', 'паскалю', 'паскалем', 'паскале', 'паскали', 'паскалей',
        'ом', 'ома', 'ому', 'омом', 'оме', 'омы', 'омов',
        'кулон', 'кулона', 'кулону', 'кулоном', 'кулоне', 'кулоны', 'кулонов',
        'генри', 'сименс', 'сименса', 'сименсу', 'сименсом', 'сименсе', 'кюри',
        'вебер', 'вебера', 'веберу', 'вебером', 'вебере', 'веберы', 'веберов',
        'тесла', 'теслы', 'тесле', 'теслу', 'теслой', 'тесл',
        'ньютон', 'ньютона', 'ньютону', 'ньютоном', 'ньютоне', 'ньютоны', 'ньютонов',
        'фарад', 'фарада', 'фараду', 'фарадом', 'фараде', 'фарады', 'фарадов',
        'грей', 'грея', 'грею', 'греем', 'грее', 'греи', 'греев',
        'зиверт', 'зиверта', 'зиверту', 'зивертом', 'зиверте', 'зиверты', 'зивертов',
        'беккерель', 'беккереля', 'беккерелю', 'беккерелем', 'беккереле', 'беккерели', 'беккерелей',
        'гаусс', 'гаусса', 'гауссу', 'гауссом', 'гауссе', 'гауссы', 'гауссов',
    },
}
# Russian case endings of a noun like "том": a form is the stem plus one of them (see the docstring).
DECLINED_ENDING = {'ru': re.compile(r'(а|у|ом|е|ы|ов|ам|ами|ах)$')}
# A Russian masculine name and its singular case endings ("Боб", "Боба", "Бобу", "Бобом", "Бобе"),
# and the plural endings only masculine nouns have ("бобы", "бобов"; not "-ам", "-ах" of "марками").
MASCULINE_NAME = {'ru': re.compile(r'[бвгджзклмнпрстфхцчшщ](а|у|ом|е)?$')}
SINGULAR_ENDING = {'ru': re.compile(r'(а|у|ом|е)$')}
PLURAL_ENDING = {'ru': ('ы', 'ов')}
# Russian adjective stems of directions, colours, sizes and age: every form is an ordinary word.
ADJECTIVE_STEMS = {
    'ru': re.compile(
        r'^(южн|северн|западн|восточн|центральн|средн|верхн|нижн|ближн|дальн|нов|стар|велик|больш|мал'
        r'|красн|бел|чёрн|черн|зелён|зелен|син|золот|свят)'
        r'(ый|ий|ой|ая|яя|ую|юю|ое|ее|ого|его|ому|ему|ом|ем|ым|им|ых|их|ыми|ими)$'),
}
# Endings only Russian adjectives and participles have ("северную", "соединённых", "млечный").
ADJECTIVE_ENDING = {'ru': re.compile(r'(ого|его|ую|юю|ых|их|ыми|ими|ый|ые)$')}
# Names declined like adjectives, or only ever written as names: kept as names.
KEEP_NAME = {'ru': {'достоевского', 'средиземного', 'средиземное', 'диего', 'фридрих'}}

# The second source (#643): see the docstring.
LEXICON_LOWER_SHARE = 0.2
LEXICON_MIN_LENGTH = 4
# OpenCorpora's kinds of names that are a person's: the others (a place, an organisation, a trade
# mark) are also checked by the Tatoeba counts of their other forms.
PERSON_TAGS = {'Name', 'Surn', 'Patr'}
MIN_CAPITAL_SHORT = 3
# OpenCorpora's kinds of names.
NAME_TAGS = {'Name', 'Surn', 'Patr', 'Geox', 'Orgn', 'Trad'}
# Checked by hand: the dictionary calls them names, but they are ordinary words too.
LEXICON_DENY = {
    'ru': {
        'эмм',     # a hesitation, "эмм..."
        'котора',  # a cut "которая"
        'бнр',
        'мэн',     # slang, "man"
        'мон',     # "мон шер"
        'вагине',  # a form of an ordinary noun: OpenCorpora reads only the surname Вагин
        # A kind of shop, in the dictionary since its paradigms were filled (#703).
        'военторг', 'военторга', 'военторгу', 'военторгом', 'военторге', 'военторги',
    },
    'en': {
        'hun',      # "love you, hun"
        'negroes',
        'como',     # Spanish "como"
        'blondie',  # a blonde person
        'lilly',    # a common spelling of the flower "lily"
    },
}
# Frequent first names whose only other reading is a rare word ("юля", a gerund of "юлить"): names.
NAMES_OVER_RARE_WORDS = {
    'ru': {'Юля', 'Юлю', 'Юле', 'Юлей', 'Катя', 'Маше', 'Вика', 'Вику', 'Вике', 'Викой'},
}
# First names that are also ordinary words, by hand: only offered, and a person after a cue (CUES).
# Russian: the name in the nominative and its gender (every case form is taken from OpenCorpora).
AMBIGUOUS_NAMES = {
    'ru': {
        'роза': 'f', 'вера': 'f', 'надежда': 'f', 'любовь': 'f', 'лилия': 'f', 'лада': 'f', 'майя': 'f',
        'злата': 'f', 'света': 'f', 'ника': 'f', 'мила': 'f',
        'лев': 'm', 'роман': 'm', 'слава': 'm', 'марк': 'm',
    },
    'en': {
        'rose', 'bill', 'mark', 'jack', 'frank', 'grace', 'hope', 'joy', 'faith', 'lily', 'daisy', 'ruby',
        'iris', 'holly', 'ivy', 'violet', 'olive', 'pearl', 'amber', 'crystal', 'heather', 'dawn', 'autumn',
        'summer', 'ray', 'robin', 'carol', 'penny', 'cliff', 'dean', 'drew', 'eve', 'pat', 'rob', 'bob',
        'sue', 'gene', 'guy', 'rich', 'art', 'chase', 'hunter', 'lance', 'wade', 'rusty', 'sandy', 'ginger',
        'mike', 'nick', 'rocky', 'buck', 'sonny', 'teddy', 'kitty', 'sally', 'willy', 'jimmy', 'mickey',
        'randy', 'destiny', 'harmony', 'melody', 'charity', 'grant', 'miles', 'jade', 'angel', 'jay',
        'billy', 'bobby', 'molly',  # a billy goat, a policeman, a fish (#725)
    },
}
# Well-known brands and apps as they are written; " ?" when also an ordinary word.
BRANDS = {
    'ru': [
        'Яндекс', 'ВКонтакте', 'Телеграм', 'Телеграмм ?', 'Ютуб', 'Ютубе', 'Сбербанк', 'Сбербанка', 'Сбер',
        'Тинькофф', 'Авито', 'Вайлдберриз', 'Гугл', 'Гугле', 'Инстаграм', 'Инстаграме', 'Фейсбук', 'Фейсбуке',
        'Майкрософт', 'Самсунг', 'Сяоми', 'Хуавей', 'Билайн', 'Аэрофлот', 'Газпром', 'Лукойл', 'Макдональдс',
        'Икея', 'Ватсап', 'Ватсапе', 'Тикток', 'Тиктоке', 'Нетфликс', 'Скайп', 'Вотсап', 'Вайбер', 'Айфон ?',
        'Озон ?', 'Мегафон ?', 'Магнит ?', 'Лента ?', 'Пятёрочка ?', 'Пятерочка ?',
        # Russian spellings Wikidata gives but the likeness rule misses, or lacks (#678); " ?" where the
        # ordinary-word test of wikidata_brands reads an ordinary word or a unit ("сименс").
        'Найк', 'Фаберже', 'Клабхаус', 'Твикс', 'Эйрбас', 'Пежо', 'Лексус',
        'Хендай', 'Хёндай', 'Опель ?', 'Моторола ?', 'Мицубиси ?', 'Рамблер ?', 'Сименс ?', 'Джакузи ?',
        'Филипс ?', 'Ситроен ?', 'Шкода ?',
        # Written in lower case too: "в дикси", "аякс" (a cleaner), "путинка" (a vodka); "волт" beside "вольт".
        'Дикси ?', 'Аякс ?', 'Путинка ?', 'Волт ?',
        # Spellings checked in use, of a pair Wikidata gives (#678 review): Фудзицу, the maker's own, not
        # "Фуджитсу". Цессна and Сессна are both in use: both known, neither changed (#725).
        'Цессна', 'Сессна', 'Фудзицу', 'Старлинк',
        # One slip from a word people type, so Wikidata alone does not add them (one_slip); checked by
        # hand: names people type every day, only offered (#725).
        'Рутуб ?', 'Аркиа ?', 'Тредс ?', 'Швеппс ?', 'Катерпиллар ?',
    ],
    'en': [
        'iPhone', 'iPad', 'iPod', 'iOS', 'iTunes', 'iCloud', 'YouTube', 'WhatsApp', 'Facebook', 'Instagram',
        'TikTok', 'Google', 'Gmail', 'Netflix', 'Spotify', 'Microsoft', 'PowerPoint', 'Samsung', 'Huawei',
        'Xiaomi', 'Nintendo', 'PlayStation', 'Xbox', 'Twitter', 'LinkedIn', 'PayPal', 'eBay', 'Airbnb',
        'Snapchat', 'Reddit', 'Pinterest', 'Wikipedia', 'Nvidia',
        'Toyota', 'Honda', 'Pepsi', 'Starbucks', 'Disney', 'Sony', 'Linux', 'Firefox', 'Bluetooth',
        'ChatGPT', 'OpenAI', 'GitHub', 'JavaScript', 'McDonald', 'FaceTime', 'WeChat', 'DoorDash', 'Venmo',
        'Telegram ?', 'Apple ?', 'Amazon ?', 'Windows ?', 'Excel ?', 'Zoom ?', 'Chrome ?', 'Safari ?',
        # Ordinary words or verbs as well: "the intel", "an adobe house", "an android", "uber cool",
        # "skype me", "photoshop it".
        'Intel ?', 'Adobe ?', 'Android ?', 'Uber ?', 'Skype ?', 'Photoshop ?',
        'Starlink',
        # One slip from a word people type, so Wikidata alone does not add them (one_slip); checked by
        # hand: names people type every day, only offered (#725).
        'Wolt ?', 'DeepL ?', 'Bluesky ?', 'Wildberries ?', 'Oneworld ?',
    ],
}
# The words after which a name of AMBIGUOUS_NAMES is the person (see the docstring): class -> words.
CUES = {
    'ru': {
        '*': [
            'привет', 'приветик', 'здравствуй', 'здравствуйте', 'спасибо', 'пока', 'дорогая', 'дорогой',
            'милая', 'милый', 'тётя', 'тетя', 'тёти', 'тети', 'тёте', 'тете', 'тётей', 'тетей', 'тётю', 'тетю',
            'дядя', 'дяди', 'дяде', 'дядей', 'дядю', 'бабушка', 'бабуля', 'дедушка', 'сестра', 'сестрёнка',
            'сестренка', 'брат', 'братик', 'подруга', 'подружка', 'друг', 'коллега', 'зовут', 'звали',
            'позвони', 'спроси', 'поздравь', 'поздравляю',
        ],
        'f': [
            'пришла', 'сказала', 'ответила', 'спросила', 'позвонила', 'звонила', 'приехала', 'ушла', 'зашла',
            'вернулась', 'написала', 'писала', 'говорила',
        ],
        'm': [
            'пришёл', 'пришел', 'сказал', 'ответил', 'спросил', 'позвонил', 'звонил', 'приехал', 'ушёл', 'ушел',
            'зашёл', 'зашел', 'вернулся', 'говорил',
        ],
    },
    'en': {
        '*': [
            'hi', 'hello', 'hey', 'dear', 'thanks', 'uncle', 'aunt', 'auntie', 'mr', 'mrs', 'ms', 'dr',
            'grandma', 'grandpa', 'cousin',
        ],
    },
}

# Wikidata (#678): see the docstring.
WIKIDATA_MARKER = ('#generated brand names, first names and places (Wikidata, CC0; OpenCorpora; the hand lists), '
                   'added by tools/make_proper_nouns.py (#678, #725), not counted in the corpus')
# What every marker line of this script starts with, this one and those of older runs: what follows is made anew.
MARKER_START = '#generated brand names'
# The count a word added to the dictionary is given: the keyboard scores it as the dictionary's rarest word.
WIKIDATA_COUNT = 1
BRAND_LETTERS = {'en': re.compile(r'^[A-Za-z]+$'), 'ru': re.compile(r'^[А-Яа-яЁё]+$')}
# The sitelinks an item needs (brands.rq takes 25 and up, brands_ru.rq the Russian ones from 5).
MIN_SITELINKS = {'en': 25, 'ru': 5}
# A Russian spelling of a brand is taken only when it is its English name in Russian letters: their
# likeness (difflib's ratio) to the English label, or its first word, at least this ("Ватсап" of
# WhatsApp, "Яндекс" of Yandex; not "Яблочники", a nickname of Apple).
NAME_LIKENESS = 0.6
# A spelling this like one of the hand list in Latin letters (difflib's ratio of the transliterations),
# of the same English name, is another spelling of it ("Хундай" of "Хендай", 0.83): left out, as the
# keyboard should fix it (trusted_spellings).
VARIANT_LIKENESS = 0.8
# Two Russian spellings of one English name write one word when they are this alike in Latin letters
# (difflib's ratio of their transliterations: "Тоёта" and "Тойота" 0.73; "Авито" and "АвтоВАЗ" 0.67).
SAME_WORD = 0.7
# Of two such spellings that no label, hand list or dictionary tells apart, the one more like the English
# name is taken only when it is at least this much more like it ("Люфтханза" 0.84, "Люфтганза" 0.74);
# else neither is ("Нвидиа" 1.0, "Нвидия" 0.92: trusted_spellings).
VARIANT_TIE = 0.1
# The Russian letters that look like Latin ones: an alias written with them for the Latin name ("Орега"
# for Opera) is no Russian spelling of it (looks_latin).
LOOKALIKE = str.maketrans('авекмнорстухг', 'abekmhopctyxr')
TRANSLIT = dict(zip('абвгдеёжзийклмнопрстуфхцчшщъыьэюя',
                    ['a', 'b', 'v', 'g', 'd', 'e', 'e', 'zh', 'z', 'i', 'y', 'k', 'l', 'm', 'n', 'o', 'p', 'r', 's',
                     't', 'u', 'f', 'h', 'ts', 'ch', 'sh', 'sch', '', 'y', '', 'e', 'yu', 'ya']))
# Checked by hand: labels that pass the rules but are no brand to type, or not one to put in.
WIKIDATA_DENY = {
    'en': {
        'bitchute', 'liveleak',  # video sites for hate and gore: not to be offered
        'nofap',                 # a forum about pornography
    },
    'ru': {
        'скретч',        # a disc jockey's scratch, and a card's, in lower case
        'московия',      # an old name of Muscovy, used as a slur; the airline is gone
        'алькантара',    # a fabric, written in lower case
        'винершницель',  # the dish ("венский шницель"), not the American chain
        'заполярье',     # the polar region, often in lower case ("в заполярье")
        'тасма',         # the Kazan film factory: a generic name, checked by hand (#678 review)
        'секам',         # SECAM, a television standard, not a brand to type
        'аирболтик',     # a typo of airBaltic ("Эйр Балтик"), its only Russian spelling here
        'каматсу',       # a typo of Komatsu ("Комацу"), its only Russian spelling here
        'хундай',        # a typo of Hyundai: Russian writes "Хендай", "Хёндай" (the hand list)
    },
}
# A brand the dictionary lacks is not added when it is one slip from one of the SLIP_RANK most frequent
# words ("cherry" 4,379th, "academic" 8,472nd): it is far more often a typo of that word (one_slip).
SLIP_RANK = 10000
# The keyboard's letter rows: a brand one near key from a frequent word is a typo of it (one_slip).
KEY_ROWS = {'en': ('qwertyuiop', 'asdfghjkl', 'zxcvbnm'), 'ru': ('йцукенгшщзхъ', 'фывапролджэ', 'ячсмитьбю'),
            'he': ('קראטוןםפ', 'שדגכעיחלך', 'זסבהנמצתץ')}
# Rows right under the row above, not half a key right of it (layout_he_hebrew.xml: the first two letter
# rows have ten keys of one width each), and letters that count as one key (a Hebrew final letter and its
# usual form, as Corrector.areNeighbourKeys has them).
ALIGNED_ROWS = {'he': (1,)}
SAME_KEY = {'he': {'ם': 'מ', 'ן': 'נ', 'ץ': 'צ', 'ף': 'פ', 'ך': 'כ'}}

# First names and the hand list of sure names (#725): see the docstring.
# The people of the snapshot's countries (given_names_ru.tsv) a first name needs.
GIVEN_MIN_PEOPLE = 30
# Short and affectionate forms people call each other by, which Wikidata has no item for, and common
# names it counts too few people for (the last line): the nominative, checked by hand.
HAND_NAMES = {
    'ru': [
        'Аля', 'Аня', 'Ася', 'Аркаша', 'Андрюша', 'Боря', 'Валя', 'Варя', 'Ваня', 'Вася', 'Вика', 'Витя',
        'Вова', 'Галя', 'Гена', 'Гоша', 'Гриша', 'Даша', 'Дима', 'Дуня', 'Дуся', 'Женя', 'Жора', 'Зина',
        'Илюша', 'Ира', 'Катя', 'Кира', 'Коля', 'Костя', 'Ксюша', 'Лена', 'Лёва', 'Лёля', 'Лёня', 'Лёша',
        'Лида', 'Лиза', 'Лиля', 'Люба', 'Люда', 'Макс', 'Маша', 'Миша', 'Мотя', 'Надя', 'Настя', 'Наташа',
        'Нюра', 'Оля', 'Паша', 'Петя', 'Поля', 'Рая', 'Рита', 'Рома', 'Саня', 'Саша', 'Света', 'Серёжа',
        'Сеня', 'Сима', 'Слава', 'Соня', 'Стас', 'Стёпа', 'Таня', 'Тёма', 'Толя', 'Тома', 'Тоня', 'Тося',
        'Уля', 'Федя', 'Шура', 'Юля', 'Юра', 'Яша', 'Яся', 'Ляля',
        'Ульяна', 'Милана', 'Оксана', 'Василиса', 'Зоя',
        'Олена',  # the Ukrainian "Елена", which people write in Russian too (#725 review)
    ],
}
# Names of the hand list whose forms OpenCorpora has wrong or lacks, with their singular forms by hand:
# nominative, genitive (= accusative), dative, instrumental, prepositional.
HAND_FORMS = {
    'ru': {
        'Дмитро': ('Дмитро', 'Дмитра', 'Дмитру', 'Дмитром', 'Дмитре'),  # declines in Russian, not "Fixd"
    },
}
# Names of the snapshot OpenCorpora does not know, which people in Israel and the neighbours write every
# day (#731, from #725's table): how each declines, checked by hand like "Аля": "f" by the usual
# feminine endings ("Ханна": "Ханны"; "Далия": "Далии"), "m" by the usual masculine ones ("Шмуэль":
# "Шмуэля", "Меир": "Меира", "Йехуда": "Йехуды"), "-" not at all ("Ури", "Ноа", and a woman's name in a
# consonant: "Мариам"). Not "Игнацы", "Винценты" nor "Джиа", whose Russian forms are unclear, nor
# "Элеанор", which another rule lists already with its forms.
HAND_DECLINED = {
    'ru': {
        'Ханна': 'f', 'Шира': 'f', 'Далия': 'f', 'Эдна': 'f', 'Мира': 'f',
        'Мариам': '-', 'Нурит': '-', 'Ирис': '-', 'Ноа': '-', 'Тали': '-',
        'Шмуэль': 'm', 'Аарон': 'm', 'Гил': 'm', 'Дов': 'm', 'Уриэль': 'm', 'Яаков': 'm', 'Йехуда': 'm',
        'Менахем': 'm', 'Меир': 'm', 'Мозес': 'm', 'Барух': 'm', 'Боаз': 'm', 'Итамар': 'm', 'Йорам': 'm',
        'Нахум': 'm', 'Пинхас': 'm', 'Эзра': 'm', 'Юваль': 'm', 'Зеэв': 'm', 'Карапет': 'm', 'Мориц': 'm',
        'Юхан': 'm', 'Грант': 'm', 'Рейн': 'm', 'Готтард': 'm', 'Райнхольд': 'm', 'Николаус': 'm',
        'Казимеж': 'm',
        'Ури': '-', 'Рами': '-', 'Элияху': '-', 'Нафтали': '-', 'Цви': '-', 'Бенни': '-', 'Акаки': '-',
    },
}
# Only names in Russian letters (#725 review): not "Јелена", with the Serbian "ј"; fetch.py keeps the
# same ones.
RUSSIAN_NAME = re.compile(r'^[А-ЯЁ][а-яё]+$')
# OpenCorpora's forms that are no standard Russian, as tools/dict_paradigms skips them (SKIP_FORM there):
# "Ольгя" (Dist), "Димою" (V-oy).
NONSTANDARD_FORM = {'Erro', 'Dist', 'Arch', 'Infr', 'V-be', 'V-en', 'V-ie', 'V-bi', 'V-ey', 'V-oy', 'V-ej', 'V-sh',
                    'Fimp', 'Prdx', 'Vpre', 'Coll'}
# Given names of the snapshot that are another language's spelling of a Russian name, which OpenCorpora
# would decline as Russian ("Алег" for "Олег", "Вольга" for "Ольга"): left out, checked by hand (#725
# review). The ones people write in Russian too are in HAND_NAMES or HAND_FORMS instead ("Олена", "Дмитро").
GIVEN_DENY = {
    'ru': {
        # Belarusian
        'Алег', 'Вольга', 'Галына', 'Ирына', 'Алесь', 'Васил',
        # Ukrainian
        'Микола', 'Василь', 'Евген', 'Олександра', 'Кирило', 'Данило', 'Петро', 'Дмитро', 'Олена',
        # Georgian, Romanian and Moldovan
        'Николоз', 'Григол', 'Владимер', 'Иване', 'Александре', 'Александру', 'Петре', 'Георге',
        # Latvian, Lithuanian and Estonian
        'Александрс', 'Александрас', 'Андрейс', 'Андрис', 'Юрис', 'Петерис', 'Юри',
        # other spellings: of "Елена", "Анатолий", "Валерий", "Антон" ("Анатоли" and the like do not decline)
        'Элена', 'Анатоли', 'Валери', 'Антони',
    },
}
# How the use decides a form of a first name that OpenCorpora reads as an ordinary word too, whose lemma
# has another form among the dictionary's counted words (#725 review): it is a name, put in by itself,
# when Tatoeba writes it with a capital inside sentences at least NAME_MIN_USE times, and in at least
# NAME_SHARE of the times it writes it there; otherwise only offered ("?"), also when the sentences have
# too little of it to say. A reading with no other form counted is no word in use ("Иры" of "ир").
NAME_MIN_USE = 3
NAME_SHARE = 0.9
# Forms of first names checked by hand that are ordinary words all the same: only offered.
GIVEN_OFFER = {
    'ru': {
        'соня', 'сони', 'соне', 'соню', 'соней',  # a sleepyhead, a dormouse
        'лева', 'леве', 'леву',                   # "лева" (on the left) beside "Лёва"
        'тема', 'темы', 'теме', 'тему', 'темой',  # a topic, beside "Тёма"
        'сани', 'саней',                          # a sledge
        'ады',                                    # hells, beside "Ада"
        'шоте', 'шоту',                           # a shot (of a drink), beside "Шота"
        'макс',                                   # "at most" in chats ("макс 5 минут"), beside "Макс"
    },
}
# The slip measure (#725 review): a form of a name the dictionary lacks is left out when a slip of a
# frequent word types it at least SLIP_CLEAR times as often as people mean it, by the error model of
# the evals (app/src/test/.../engine/Typos.kt): of the slips, these shares are a near key, a letter left
# out, a near key put in after a letter, two letters swapped and a letter doubled; a near key is the
# more likely the nearer it is (exp(-d^2 / NEAR_SPREAD), up to NEAR_LIMIT key widths, on KEY_ROWS laid
# out as engine/KeyGeometry.kt does). A letter slips SLIP_PER_LETTER of the times: about the NORMAL
# typist of sim/Typist.kt. Both sides are the dictionary's counts: the frequent word's, and the name's
# forms that are no ordinary word, spread over the cases by their shares among all such forms; a name
# with none counted has its Tatoeba capitals (plus SLIP_PRIOR) at the list's scale. A form kept with
# slips of at least SLIP_NAMED times its use is in the table too.
SLIP_KINDS = (('near', 45), ('omit', 15), ('insert', 12), ('swap', 10), ('double', 6))
SLIP_PER_LETTER = 0.01
SLIP_CLEAR = 2.0
# A place none of whose forms is counted (#752 review): its "meant" is a guess, so a form is left out when
# slips of frequent words type it this often at all, however its guess compares.
SLIP_UNCOUNTED = 1.0
# ... unless it is well known (this many people, or this many sitelinks in places.tsv): then the corpus is
# only small there ("Пермь"), and the measure above decides as for a counted place.
WELL_KNOWN_POP = 100000
WELL_KNOWN_LINKS = 80
SLIP_NAMED = 0.5
SLIP_PRIOR = 0.5
NEAR_LIMIT = 1.7
NEAR_SPREAD = 0.8
ROW_HEIGHT = 1.35
EDGE_KEYS = 1.5
# Forms of first names that are two frequent words with the space missed, which the slip measure does not
# see: (the two words, the spaces missed in the pair at 1 in 100, the uses of the form), measured by the
# pair rule of tools/dict_paradigms (#1213). Left out of the dictionary as slips, and marked " ^".
MISSED_SPACES = {
    'ru': {'ане': ('а не', 391.7, 109.0)},
}
# Forms of first names checked by hand that the rules above take for ordinary words wrongly: names, with
# the reason, which their proof gives. The ordinary readings of the second group are hardly ever written,
# the names every day (#725 review); not "рома", "рому" ("стакан рома"), nor "коле", "пашу", "жене".
GIVEN_SURE = {
    'ru': {
        'аля': 'the sentences\' one "аля" is "а-ля" written without its hyphen',
        'васе': '"вас" + "е" to the ending rule, but no form of "вас"',
        'уле': 'no ordinary word ("улей", a beehive, is "улье")',
        'кате': '"кат" (an executioner) is hardly written',
        'тане': '"тан" (a Scottish lord) is hardly written',
        'лене': '"лен" (лён, flax) is hardly written in this form',
        'лену': '"лен" (лён, flax) is hardly written in this form',
        'наде': 'offer_only reads it as "над" + "е", but "наде" is no form of "над"',
        'толя': '"толь" (roofing felt) is hardly written',
        'толю': '"толь" (roofing felt) is hardly written',
        'ноа': 'offer_only reads it as "но" + "а", but "ноа" is no form of "но"',
    },
}
# Places and well-known people's surnames checked by hand that must be known with their capital, in
# every case form, by their OpenCorpora tag (#725): a real name is never changed into another word
# ("урал", not "врал"). The one-slip rule is for brands only.
SURE_NAMES = {
    'ru': {
        'Geox': ['Урал'],
        # Surnames in -енко and others that do not decline, of people in the news.
        'Surn': ['Лукашенко', 'Тимошенко', 'Порошенко', 'Шевченко', 'Кравченко', 'Коваленко', 'Бондаренко',
                 'Ткаченко', 'Литвиненко', 'Кличко'],
    },
}

# Family names, characters and Israel's organisations (#725): see the docstring.
# A family name is well known when this many people of the snapshot's countries have it, or one of them has this
# many sitelinks (family_names_ru.tsv).
FAMILY_MIN_PEOPLE = 30
FAMILY_MIN_TOP = 100
# The sitelinks a character needs (characters.tsv): "Гермиона" 82, "Уизли" 77, "Хагрид" 64.
CHARACTER_MIN_LINKS = 40
# Names of characters the logs showed that the snapshot has in another spelling, checked by hand: none declines.
HAND_CHARACTERS = {
    'ru': ['Визли'],  # "Уизли" in the other translation (a log of 2026-12-26)
}
# Words written with capitals of their own that the logs showed (#661), with every case form by hand.
HAND_WRITTEN = {
    'ru': [['ЦАХАЛ', 'ЦАХАЛа', 'ЦАХАЛу', 'ЦАХАЛом', 'ЦАХАЛе'],  # Israel's army (a log of 2026-12-28)
           # A surname OpenCorpora lacks, in the word list in small letters (#1263, a log of 2027-01-02).
           ['Мандела', 'Манделы', 'Манделе', 'Манделу', 'Манделой']],
}
# Words of the snapshot's characters and organisations checked by hand that are no name to put in.
PEOPLE_DENY = {
    'ru': set(),
    'en': {
        'loch', 'punisher', 'bubba',   # a lake; who punishes; a good old boy
        'masih', 'prester', 'moroz',   # parts of "Masih ad-Dajjal", "Prester John" and "Ded Moroz" nobody types alone
    },
}
# The people of the USA, the United Kingdom, Ireland and Australia an English first name needs (given_names_en.tsv).
EN_GIVEN_MIN_PEOPLE = 40
# A character's English name of this many letters or more is taken.
CHARACTER_WORD = {'ru': re.compile(r'^[А-ЯЁ][а-яё]{3,}$'), 'en': re.compile(r'^[A-Z][a-z]{3,}$')}

# Places (#731): see the docstring.
# A place's Russian label the step takes: one word, or words joined by hyphens ("Тель-Авив", "Ростов-на-Дону").
PLACE_LABEL = re.compile(r'^[А-ЯЁ][а-яё]+(-([а-яё]+|[А-ЯЁ][а-яё]+))*$')
# Places people type that the snapshot has under another label ("Днепр" for "Днепропетровск",
# "Ростов-на-Дону" for "Ростов", "Модиин-Маккабим-Реут" for "Модиин", "Беларусь" for "Белоруссия"), or of
# a kind or size its queries do not take (the Negev, a desert; Zurich, a "city of Switzerland"; Jaffa, a
# part of Tel Aviv): checked by hand, from the issue's list.
HAND_PLACES = {
    'ru': ['Алтай', 'Днепропетровск', 'Белоруссия', 'Молдавия', 'Модиин', 'Негев', 'Пхукет', 'Ростов', 'Яффо',
           'Цюрих', 'Мирный'],
}
# A settlement of a country other than Israel with fewer sitelinks than this is a city's district or a
# town's okrug ("Аэропорт", "Центр", "Гражданка", "Шатура" the okrug): not taken.
SETTLEMENT_MIN_LINKS = 20
# A town of Israel of this many people is known in every form whatever the slip measure says (#731 review):
# Tatoeba has too little of them to go on, and changing the town somebody lives in, typed right, into
# another word is the worse fault. The price: a slip of the other word that types the town stays ("лоде"
# of "лодке"); the table gives its numbers.
ISRAEL_SURE_POP = 20000
# Forms of places checked by hand that the slip measure would leave out wrongly, with the reason: names.
PLACE_SURE = {
    'ru': {
        'курск': 'a regional capital of 440,000 people; no form of it is counted, so the measure has only '
                 'the prior to go on',
    },
}
# Well-known places (WELL_KNOWN_POP, WELL_KNOWN_LINKS) that are an ordinary noun in use as well, checked
# by hand (#752 review), by their nominative, with the word's meaning: sure only by their forms' own
# capitals, as the other places that are ordinary nouns. "surname": OpenCorpora reads the town as a
# surname, whose forms are not the town's ("Гириной").
PLACE_OFFER = {
    'ru': {
        'амур': 'Cupid', 'атлас': 'maps', 'бурса': 'seminary', 'бутан': 'gas', 'галлия': 'metal',
        'гирин': 'surname', 'гурия': 'houri', 'инн': 'tax-number', 'йоркшир': 'dog', 'кали': 'potash',
        'кришна': 'god', 'курган': 'mound', 'одра': 'deathbed', 'остин': 'surname', 'панама': 'hat',
        'телин': 'surname', 'уайт': 'surname', 'фес': 'hat', 'чад': 'fumes', 'шумер': 'people',
        'щербинка': 'chip',
    },
}
# A well-known place whose forms the corpus writes in lower case this many times as often as with a
# capital, and at least NAME_MIN_USE times, is no surer than the ordinary noun it is too.
PLACE_LOWER_CLEAR = 2
# Labels of the snapshot checked by hand that are no place to put in: left out.
PLACE_DENY = {
    'ru': set(),
}
# The adjectives and the words for the people of the common places the dictionary lacked (#731), checked
# by hand: those of Russia's cities of a million, of the neighbours' capitals and cities of a million, of
# Israel's cities of 200,000 and Eilat, and of the issue's regions. They are ordinary words, written in
# lower case: added to the dictionary in every form (place_word_forms) after their own marker, never to
# the names list.
PLACE_WORDS = {
    'ru': [
        # Russia
        'екатеринбургский', 'екатеринбуржец', 'новосибирский', 'новосибирец', 'казанский', 'омский', 'омич',
        'челябинский', 'челябинец', 'уфимский', 'уфимец', 'красноярский', 'красноярец', 'пермский', 'пермяк',
        'воронежский', 'воронежец', 'волгоградский', 'волгоградец', 'краснодарский', 'краснодарец', 'самарский',
        'самарец', 'нижегородский', 'нижегородец', 'ростовский', 'ростовчанин',
        'уральский', 'алтайский', 'байкальский', 'камчатский', 'сибиряк', 'кавказский', 'крымский', 'крымчанин',
        # the neighbours
        'минский', 'минчанин', 'киевский', 'киевлянин', 'харьковский', 'харьковчанин', 'одесский', 'одессит',
        'днепровский', 'днепропетровский', 'ереванский', 'ереванец', 'тбилисский', 'тбилисец', 'бакинский',
        'бакинец', 'кишиневский', 'вильнюсский', 'рижский', 'рижанин', 'таллинский', 'таллинец', 'алматинский',
        'алматинец', 'ташкентский', 'ташкентец', 'бишкекский',
        # Israel
        'хайфский', 'ашдодский', 'нетанийский', 'тель-авивский', 'беэр-шевский', 'эйлатский', 'израильтянка',
    ],
}
# What the dictionary's block of those words starts with; it ends the dictionary, after the block of the
# names (WIKIDATA_MARKER), and is made anew too.
PLACE_WORDS_MARKER = ('#generated words of places (adjectives, people), added by tools/make_proper_nouns.py (#731), '
                      'not counted in the corpus')
PLACE_WORDS_START = '#generated words of places'

# English places (#748): see the docstring.
# Israel's towns in the other spelling people write, from the issue, with the town: the snapshot has one
# English label each ("Herzliya"), and none for Karmiel.
EN_HAND_PLACES = {
    'Herzlia': 'Herzliya', 'Petach': 'Petah Tikva', 'Sheva': 'Beersheba', 'Raanana': "Ra'anana",
    'Rechovot': 'Rehovot', 'Karmiel': 'Karmiel', 'Carmiel': 'Karmiel', 'Tzfat': 'Safed', 'Akko': 'Acre',
}
# English labels of the snapshot that are no town to type: districts, councils, church provinces, a quarter, a region.
EN_NOT_A_PLACE = re.compile(r"\b(District|Subdistrict|sub-district|Council|Archeparchy|Exarchate|Quarter)\b|^Gush ")
# How an English label splits into words: spaces and hyphens ("Modi'in-Maccabim-Re'ut").
EN_WORD_SPLIT = re.compile(r'[ \-]+')
# A word of a town's name: a capital, then letters, an apostrophe or another capital ("Ra'anana", "HaSharon").
EN_PLACE_WORD = re.compile(r"^[A-Z][A-Za-z']*$")
# A word shorter than this is not taken ("Or" of "Or Yehuda").
EN_MIN_LENGTH = 3

WORD = re.compile(r"[^\W\d_]+")
# What may stand between two words for the second to count: spaces, a comma, a hyphen, an apostrophe.
JOINER = re.compile(r"^[ ,]*$|^[-'’]$")


def count(path):
    capital, lower, forms = Counter(), Counter(), defaultdict(Counter)
    with bz2.open(path, 'rt', encoding='utf-8') as f:
        for line in f:
            parts = line.rstrip('\n').split('\t')
            if len(parts) < 3 or not parts[0].isdigit() or int(parts[0]) % HELD_OUT_EVERY == 0:
                continue
            text = parts[2]
            end = None
            for m in WORD.finditer(text):
                token, gap = m.group(), (text[end:m.start()] if end is not None else None)
                end = m.end()
                if gap is None or not JOINER.match(gap):
                    continue
                key = token.lower()
                if token == key:
                    lower[key] += 1
                elif len(token) == 1 or not token.isupper():
                    capital[key] += 1
                    forms[key][token] += 1
    return capital, lower, forms


def declined_ordinary(lang, key, rank, capital, lower):
    """Whether [key] is a case form of a frequent ordinary word ("томе" of "том"): see DECLINED_ENDING."""
    ending = DECLINED_ENDING.get(lang)
    m = ending.search(key) if ending else None
    if not m:
        return False
    stem = key[:m.start()]
    low = lower[stem]
    return (rank.get(stem, OFFER_MIN_RANK) < OFFER_MIN_RANK and low >= STEM_MIN_LOWER
            and low >= STEM_LOWER_SHARE * (low + capital[stem]))


def plural_ordinary(lang, key, capital, lower):
    """Whether [key] is a masculine name that is also an ordinary noun ("боб", "бобом"): see PLURAL_ENDING."""
    shape = MASCULINE_NAME.get(lang)
    if not shape or not shape.search(key):
        return False
    stems = {key}
    m = SINGULAR_ENDING[lang].search(key)
    if m:
        stems.add(key[:m.start()])
    for stem in stems:
        if not shape.search(stem) or SINGULAR_ENDING[lang].search(stem):
            continue  # only a bare stem ending in a consonant: "боб", not "боба"
        low = sum(lower[stem + e] for e in PLURAL_ENDING[lang])
        caps = sum(capital[stem + e] for e in PLURAL_ENDING[lang])
        if low >= PLURAL_MIN_LOWER and low >= PLURAL_LOWER_SHARE * (low + caps):
            return True
    return False


ES_PLURAL = ('s', 'x', 'z', 'ch', 'sh')


def english_number_forms(key):
    """The other number of [key] read as an English noun: "dungeons" -> "dungeon", "dodger" -> "dodgers"."""
    forms = set()
    if key.endswith('ies'):
        forms.add(key[:-3] + 'y')
    elif key.endswith('es') and key[:-2].endswith(ES_PLURAL):
        forms.add(key[:-2])
    elif key.endswith('s') and not key.endswith(('ss', 'us', 'is')):
        forms.add(key[:-1])
    if not key.endswith('s'):
        if key.endswith('y') and key[-2:-1] not in 'aeiou':
            forms.add(key[:-1] + 'ies')
        else:
            forms.add(key + ('es' if key.endswith(ES_PLURAL) else 's'))
    return {f for f in forms if len(f) >= 4}  # not "mar" of "Mars", "le" of "Les"


# A language's other forms of a word, for form_ordinary. Russian has its own rules (DECLINED_*, PLURAL_*).
OTHER_FORMS = {'en': english_number_forms}


def form_ordinary(lang, key, rank, capital, lower):
    """Whether another form of [key] is a frequent ordinary word ("dungeon" of "dungeons"): see COMMON_RANK."""
    other = OTHER_FORMS.get(lang)
    for form in other(key) if other else ():
        low = lower[form]
        if (rank.get(form, COMMON_RANK) < COMMON_RANK and low >= FORM_MIN_LOWER
                and low >= FORM_LOWER_SHARE * (low + capital[form])):
            return True
    return False


def offer_only(lang, key, rank, capital, lower):
    """Whether [key] (lower case) is an ordinary word as well as a name: OFFER_ONLY, UNITS, ADJECTIVE_*, DECLINED_*, PLURAL_*, COMMON_RANK."""
    if key in UNITS.get(lang, set()):
        return True
    if key in KEEP_NAME.get(lang, set()):
        return False
    if key in OFFER_ONLY.get(lang, set()):
        return True
    if declined_ordinary(lang, key, rank, capital, lower) or plural_ordinary(lang, key, capital, lower):
        return True
    if form_ordinary(lang, key, rank, capital, lower):
        return True
    return any(rule.get(lang) is not None and rule[lang].search(key) for rule in (ADJECTIVE_STEMS, ADJECTIVE_ENDING))


def lexicon_names(lang, rank, hunspell, family=None, places=None, surnames=None, lemmas=None):
    """
    {word (lower case): written form} of the words the second source has only as names (see the
    docstring). For Russian, [family] (a dict, when given) gets each word's forms that are names alone,
    [places] (a set) the words none of whose readings is a person's name (OpenCorpora tags a few
    ordinary nouns as places: "минивэн"), [surnames] those whose every reading is a surname (many
    surnames share forms with ordinary nouns OpenCorpora lacks: "Вагине"), and [lemmas] (a dict) the
    lemmas of those surnames ("вагин").
    """
    if lang == 'ru':
        import pymorphy3
        morph = pymorphy3.MorphAnalyzer()
        out = {}
        for w in rank:
            readings = [p for p in morph.parse(w) if p.is_known]
            # Not an adjective: "чикагский" is written in lower case, unless it starts a name.
            if readings and all(NAME_TAGS & set(p.tag.grammemes) for p in readings) and 'Abbr' not in readings[0].tag \
                    and not any(p.tag.POS in ('ADJF', 'ADJS') for p in readings):
                out[w] = w[:1].upper() + w[1:]
                if family is not None:
                    family[w] = {f.word for p in readings for f in p.lexeme}
                if places is not None and not any(PERSON_TAGS & set(p.tag.grammemes) for p in readings):
                    places.add(w)
                if surnames is not None and all('Surn' in p.tag.grammemes for p in readings):
                    surnames.add(w)
                    if lemmas is not None:
                        lemmas[w] = {p.normal_form for p in readings}
        if family is not None:
            # Only the forms that are names alone: "петь" (of "Петя") and "сани" (of "Саня") are other words.
            only_names = {}
            for w, words in family.items():
                kept = set()
                for f in words:
                    if f not in only_names:
                        known = [p for p in morph.parse(f) if p.is_known]
                        only_names[f] = bool(known) and all(NAME_TAGS & set(p.tag.grammemes) for p in known)
                    if only_names[f]:
                        kept.add(f)
                family[w] = kept
        return out
    if lang == 'en' and hunspell:
        from spylls.hunspell import Dictionary
        dic = Dictionary.from_files(hunspell)
        capitalised = {}
        with open(hunspell + '.dic', encoding='utf-8', errors='replace') as f:
            for line in f:
                stem = line.split('/', 1)[0].strip()
                if stem[:1].isupper() and not stem.isupper() and stem.isalpha():
                    capitalised.setdefault(stem.lower(), stem)
        return {w: form for w, form in capitalised.items() if w in rank and not dic.lookup(w)}
    return {}


def ambiguous_names(lang):
    """{written form: mark} of AMBIGUOUS_NAMES: "f", "m" (nominative), "o" (another case), "p" (English)."""
    names = AMBIGUOUS_NAMES.get(lang)
    if not names:
        return {}
    if lang != 'ru':
        return {w[:1].upper() + w[1:]: 'p' for w in names}
    import pymorphy3
    morph = pymorphy3.MorphAnalyzer()
    out = {}
    for lemma, gender in names.items():
        for p in morph.parse(lemma):
            if 'Name' not in p.tag.grammemes or p.normal_form != lemma:
                continue
            for form in p.lexeme:
                if 'plur' in form.tag.grammemes:
                    continue
                grammemes = form.tag.grammemes
                mark = gender if 'nomn' in grammemes else 'd' if 'datv' in grammemes else 'o'
                key = form.word[:1].upper() + form.word[1:]
                # A form of several cases keeps the mark that a cue takes most: "Розе" is dative and locative.
                priority = {gender: 2, 'd': 1, 'o': 0}
                if key not in out or priority[mark] > priority[out[key]]:
                    out[key] = mark
            break
    return out


def read_tsv(folder, name):
    """The lines of [folder]/[name], split at tabs; comment lines (#) and blank lines skipped."""
    path = os.path.join(folder, name)
    if not os.path.isfile(path):
        return []
    with open(path, encoding='utf-8') as f:
        return [l.rstrip('\n').split('\t') for l in f if l.strip() and not l.startswith('#')]


def transliterated(word):
    """[word] (Russian) in Latin letters, lower case, one simple way ("Ватсап" -> "vatsap")."""
    return ''.join(TRANSLIT.get(ch, ch) for ch in word.lower())


def likeness(form, name):
    """How like [name] (Latin) [form] (Russian) is in Latin letters: difflib's ratio to the whole name or its first word."""
    letters = re.sub(r'[^a-z]', '', name.lower())
    first = re.sub(r'[^a-z]', '', name.lower().split()[0]) if name.split() else ''
    t = transliterated(form)
    return max((SequenceMatcher(None, t, n).ratio() for n in (letters, first) if n), default=0.0)


def sounds_like(form, name):
    """Whether [form] (Russian) spells [name] (Latin) in Russian letters: see NAME_LIKENESS."""
    return likeness(form, name) >= NAME_LIKENESS


def looks_latin(form, name):
    """Whether [form] is [name] written with the Russian letters that look like Latin ones ("Орега": Opera)."""
    return form.lower().translate(LOOKALIKE) == re.sub(r'[^a-z]', '', name.lower())


def one_word(a, b):
    """
    Whether [a] and [b], two Russian spellings of one English name, write one word: alike in Latin
    letters (SAME_WORD: "Тоёта" and "Тойота"), or the same letters in another order; not two cases of
    one ("БелАз", "Белаз"), nor a name and one made of it and a part with its own capital ("Пепси",
    "ПепсиКо"; "Кубань", "АвтоКубань"), nor two made of one part and two others ("УралАЗ", "УралЗИС").
    """
    short, long_ = sorted((a, b), key=len)
    if long_.startswith(short) and long_[len(short):][:1].isupper() or len(long_) > len(short) and long_.endswith(short):
        return False  # "ПепсиКо", "АвтоКубань": made of the name and another part with its own capital
    stem = os.path.commonprefix([a, b])
    if len(stem) >= LEXICON_MIN_LENGTH - 1 and a[len(stem):][:1].isupper() and b[len(stem):][:1].isupper():
        return False  # "УралАЗ", "УралЗИС": one name with two other parts
    x, y = a.lower(), b.lower()
    if x != y and sorted(x) == sorted(y):
        return True  # the same letters in another order: two swapped ("Авалар" of "Алавар")
    return x != y and SequenceMatcher(None, transliterated(a), transliterated(b)).ratio() >= SAME_WORD


def trusted_spellings(forms, labels, en, rank, anchors, hand):
    """
    The spellings of one brand to take from [forms] (the Russian ones of every item with that English
    name that passed the other rules: each spells that name, so two of one word are a typo and its fix,
    "Фольцваген" and "Фольксваген", "Тоёта" and "Тойота"), and {form: why} of those left out (#678).
    Of one word only the spelling most to be trusted is taken: one of the hand list BRANDS (all of
    them: "Хендай" and "Хёндай"; and then no other that is no label, is VARIANT_LIKENESS alike and no
    closer to the English name, [anchors] being the hand-list spellings that sound like it); else the
    items' Russian label ([labels], {label: sitelinks}), the one with the most sitelinks
    first; else the one the dictionary ranks first (people type it); else the only one there is, or the
    one clearly most like the English name (VARIANT_TIE). Of two or more that none of these tells apart
    ("Нвидия", "Нвидиа"), none is taken.
    """
    label_links = {l.lower(): n for l, n in labels.items()}
    by_trust = sorted(forms, key=lambda f: (f.lower() not in hand, f.lower() not in label_links,
                                            -label_links.get(f.lower(), 0), rank.get(f.lower(), len(rank)),
                                            -likeness(f, en), f))
    kept, left = [], {}
    for form in by_trust:
        key = form.lower()
        if form in left or any(key == k.lower() for k in kept):
            continue  # the same word in another case: the first one kept says how it is written
        if key in label_links and form not in labels:
            continue  # the label says how the word is written ("КАМАЗ", an abbreviation, not "КамАЗ")
        if key in hand:
            kept.append(form)  # checked by hand
            continue
        # A hand-list spelling of this name outranks one this like it that is no item's label and is no
        # closer to the English name (a label is checked; "Леста" of Lesta, "Рутуб" of Rutube stay beside
        # the hand list's "Лента" and "Ютуб").
        rival = next((a for a in anchors if key not in label_links and one_word(form, a)
                      and SequenceMatcher(None, transliterated(form), transliterated(a)).ratio() >= VARIANT_LIKENESS
                      and likeness(a, en) >= likeness(form, en)), None) \
            or next((a for a in kept if one_word(form, a)), None)
        if rival is not None:
            left[form] = 'another spelling of %s' % rival
            continue
        others = [f for f in by_trust if f != form and f not in left and f not in kept and one_word(form, f)]
        if key not in label_links and key not in rank and \
                any(likeness(form, en) - likeness(f, en) < VARIANT_TIE for f in others):
            for f in [form] + others:
                left[f] = 'no spelling to trust among %s' % ', '.join([form] + others)
            continue
        kept.append(form)
    return kept, left


def english_key(name):
    """[name] (English) in lower-case letters and digits only: items with one key are one brand ("ExxonMobil", "Exxon Mobil")."""
    return ''.join(re.findall(r'[a-z0-9]+', name.lower()))


def near_keys(lang):
    """
    {letter: the letters on the keys next to it} of the language's KEY_ROWS: each row sits half a key
    right of the one above, or right under it (ALIGNED_ROWS); the letters of one key (SAME_KEY) too.
    """
    rows, near = KEY_ROWS.get(lang, ()), defaultdict(set)
    for r, row in enumerate(rows):
        for i, ch in enumerate(row):
            near[ch].update(row[j] for j in (i - 1, i + 1) if 0 <= j < len(row))
            if r:
                for j in ((i - 1, i, i + 1) if r in ALIGNED_ROWS.get(lang, ()) else (i, i + 1)):
                    if 0 <= j < len(rows[r - 1]):
                        near[ch].add(rows[r - 1][j])
                        near[rows[r - 1][j]].add(ch)
    for a, b in SAME_KEY.get(lang, {}).items():
        near[a].add(b)
        near[b].add(a)
    return near


def one_slip(form, lang, common, pairs, near):
    """
    How [form] (a brand) is one slip from a frequent word ([common]: the SLIP_RANK most frequent that
    are no names), or None: a near key ("claas" of "class"), a letter doubled, a letter left out ("chery"
    of "cherry", "academi" of "academic"), two letters swapped, or a lost space ("hattrick", "hat trick",
    a pair of [pairs]: the dictionary's word pairs; not in "BlackRock", written with two capitals). Such
    a brand is a typo of a word people type every day, so the keyboard should fix it, not know it (#678
    review).
    """
    key = form.lower()
    letters = ''.join(KEY_ROWS.get(lang, ()))
    for i, ch in enumerate(key):
        if i and key[i - 1] == ch and key[:i] + key[i + 1:] in common:
            return 'a letter doubled of "%s"' % (key[:i] + key[i + 1:])
        for c in sorted(near.get(ch, ())):
            if key[:i] + c + key[i + 1:] in common:
                return 'a near key of "%s"' % (key[:i] + c + key[i + 1:])
        if i + 1 < len(key) and key[i] != key[i + 1]:
            swapped = key[:i] + key[i + 1] + ch + key[i + 2:]
            if swapped in common:
                return 'two letters swapped of "%s"' % swapped
    for i in range(len(key) + 1):
        for c in letters:
            if key[:i] + c + key[i:] in common:
                return 'one letter less than "%s"' % (key[:i] + c + key[i:])
    if sum(1 for ch in form if ch.isupper()) == 1:  # "BlackRock", with a capital for each word, is a name made so
        for i in range(3, len(key) - 2):  # two words of 3 letters or more: not "she in" of "Shein"
            if key[:i] + ' ' + key[i:] in pairs:
                return 'the pair "%s %s" without its space' % (key[:i], key[i:])
    return None


def read_pairs(dictionary):
    """The word pairs ("hat trick") of [dictionary]'s <lang>.bigrams.txt beside it, if there is one."""
    path = dictionary[:-len('.txt')] + '.bigrams.txt' if dictionary.endswith('.txt') else ''
    if not os.path.isfile(path):
        return set()
    with open(path, encoding='utf-8') as f:
        return {p for p in (line.split('\t', 1)[0] for line in f) if not p.startswith('<')}


def wikidata_brands(lang, folder, rank, entries, capital, lower, spelling, pairs):
    """
    The brands of the Wikidata snapshot (see the docstring): {word (lower case): (written form, mark)}
    of those to list, and the set of those the dictionary lacks, to add to it.
    """
    hand_forms = [b.split(' ', 1)[0] for b in BRANDS.get(lang, ())]
    hand = {f.lower() for f in hand_forms}
    groups = {}  # English name (english_key) -> the items' sitelinks, English name, labels and spellings
    notes = []  # (form, why) of the spellings left out
    for row in read_tsv(folder, 'brands.tsv') + read_tsv(folder, 'brands_more.tsv'):
        links, en, ru, aliases = int(row[1]), row[2], row[3], row[4].split('|') if len(row) > 4 and row[4] else []
        if links < MIN_SITELINKS[lang]:
            continue  # a Russian company few languages write about (brands_ru.rq): for Russian only
        if not en or en == en.lower() or ru == ru.lower() and ru:
            continue  # a kind of thing ("blouse", "блузка"), not a brand
        label = ru if lang == 'ru' and BRAND_LETTERS['ru'].match(ru) else None
        forms = []
        for form in {'en': [en], 'ru': [ru] + aliases}.get(lang, []):
            if not BRAND_LETTERS[lang].match(form) or len(form) < LEXICON_MIN_LENGTH:
                continue
            if form == form.lower() or form.isupper():
                continue  # a thing ("самолёт"), or an abbreviation ("IKEA": they have their own list)
            if lang == 'ru' and not sounds_like(form, en):
                continue  # a nickname or a description ("Яблочники" of Apple), not the name
            if lang == 'ru' and looks_latin(form, en):
                continue  # the Latin name in look-alike letters ("Орега" for Opera)
            key = form.lower()
            if key in WIKIDATA_DENY.get(lang, ()) or key in DENY.get(lang, ()) or key in LEXICON_DENY.get(lang, ()):
                continue
            if lang == 'ru' and form[:1] == 'Е' and en[:1] in 'Ee' and not en.lower().startswith('eu'):
                # Russian writes a foreign word's first "e" with "Э" ("Эксон"; but "Евро" for "Euro"):
                # "ЕксонМобил" is a typo.
                notes.append((form, '"Е" for the English "E", which Russian writes "Э"'))
                continue
            if form not in forms:
                forms.append(form)
        group = groups.setdefault(english_key(en), {'links': {}, 'en': en, 'top': -1, 'labels': {}})
        if links > group['top']:
            group['top'], group['en'] = links, en
        if label:
            group['labels'][label] = max(links, group['labels'].get(label, 0))
        for form in forms:
            group['links'][form] = max(links, group['links'].get(form, 0))
    best = {}  # word -> (sitelinks, written form)
    for group in groups.values():
        forms = sorted(group['links'], key=lambda f: (-group['links'][f], f))
        if lang == 'ru':
            # Other spellings of one word, of all the items with this English name and the hand list
            # ("Тамогочи" of "Тамагочи", "Фольцваген" beside "Фольксваген"): misspellings for the
            # keyboard to fix, not names.
            anchors = [h for h in hand_forms if sounds_like(h, group['en'])]
            forms, left = trusted_spellings(forms, group['labels'], group['en'], rank, anchors, hand)
            notes += sorted(left.items())
        for form in forms:
            key = form.lower()
            if key not in best or group['links'][form] > best[key][0]:
                best[key] = (group['links'][form], form)
    # A spelling one brand left out as a variant is no name, though another may give it ("Вайлдбериз").
    for form, why in notes:
        if form.lower() not in hand:
            best.pop(form.lower(), None)
        print('note: %s: Wikidata spelling "%s" left out: %s' % (lang, form, why), file=sys.stderr)
    # Russian: OpenCorpora reads an ordinary word too ("дзен", "сбербанк"), not only a name.
    morph = None
    if lang == 'ru':
        import pymorphy3
        morph = pymorphy3.MorphAnalyzer()
    common = {w for w, r in rank.items() if r < SLIP_RANK and not (w in entries and not entries[w][1])}
    near = near_keys(lang)
    listed, added = {}, set()
    for key, (_, form) in sorted(best.items()):
        if key in entries or key in hand:
            continue  # the counts or the second source said already, or the hand list says (main)
        caps, low = capital[key], lower[key]
        # Also the words this script only offers whatever the counts: a unit ("siemens"), OFFER_ONLY.
        ordinary = (spelling is not None and spelling.lookup(key)) or low > LEXICON_LOWER_SHARE * (caps + low) \
            or offer_only(lang, key, rank, capital, lower) \
            or (morph is not None and any(p.is_known and not NAME_TAGS & set(p.tag.grammemes) for p in morph.parse(key)))
        if key in rank:
            if rank[key] < (COMMON_RANK if ordinary else OFFER_MIN_RANK):
                continue  # not offered for a word people type every day ("signal", "wise"): the strip keeps its words
            # Wikidata alone never makes a word people type a name ("оранж", "трансформеры"): the word
            # list is in lower case, so it cannot tell; only the counts or the hand list can (#678 review).
            listed[key] = (form, '?')
        elif not ordinary:
            slip = one_slip(form, lang, common, pairs, near)
            if slip:
                print('note: %s: Wikidata spelling "%s" left out: %s' % (lang, form, slip), file=sys.stderr)
                continue
            added.add(key)
            listed[key] = (form, '')
    return listed, added


def name_forms(morph, lemma, tag):
    """
    The singular case forms of [lemma]'s OpenCorpora reading tagged [tag] ("Name", "Geox") whose lemma it
    is ("Арина", not a form of "Арин"), with the grammemes of each: none for no such reading, or only a
    guess ("Вольга": not a word of the dictionary). Not the vocative ("Юль") nor a form that is no
    standard Russian (NONSTANDARD_FORM: "Ольгя", "Димою").
    """
    parse = next((p for p in morph.parse(lemma.lower())
                  if p.is_known and tag in p.tag.grammemes and p.normal_form == lemma.lower()), None)
    if parse is None:
        return []
    out = []
    for form in parse.lexeme:
        grammemes = form.tag.grammemes
        if 'plur' in grammemes or 'voct' in grammemes or NONSTANDARD_FORM & grammemes:
            continue
        out.append((form.word, grammemes))
        if 'ё' in form.word:
            out.append((form.word.replace('ё', 'е'), grammemes))  # people often type "е" for "ё"
    return out


def regular_name_forms(lemma):
    """
    The singular case forms of a first name in -а or -я that OpenCorpora lacks ("Аля", "Ляля"), by the
    usual endings, with the grammemes name_forms gives: [] for any other name.
    """
    word = lemma.lower()
    if len(word) < 3 or word[-1] not in 'ая':
        return []
    stem, soft, ia = word[:-1], word[-1] == 'я', word.endswith('ия')
    hush, velar = stem[-1] in 'жшчщ', stem[-1] in 'гкх'
    endings = [('nomn', word[-1]), ('gent', 'и' if soft or hush or velar else 'ы'), ('datv', 'и' if ia else 'е'),
               ('accs', 'ю' if soft else 'у'), ('ablt', 'ей' if soft or hush else 'ой'), ('loct', 'и' if ia else 'е')]
    return [(stem + ending, frozenset({case, 'femn', 'Name'})) for case, ending in endings]


def declined_by_hand(lang, lemma):
    """The singular case forms of a name of HAND_DECLINED, with the grammemes name_forms gives: [] for another."""
    return declined(lemma, HAND_DECLINED.get(lang, {}).get(lemma))


def declined(lemma, how):
    """The singular case forms of [lemma], declined as [how] says ("f", "m", "-": HAND_DECLINED); [] for None."""
    word = lemma.lower()
    if how == 'f':
        return regular_name_forms(lemma)
    if how == '-':
        return [(word, frozenset(CASES | {'Name'}))]
    if how != 'm':
        return []
    if word[-1] == 'а':  # "Йехуда", "Эзра": the feminine endings, a man's name
        return [(w, (g - {'femn'}) | {'masc'}) for w, g in regular_name_forms(lemma)]
    soft = word[-1] in 'йь'
    stem = word[:-1] if soft else word
    endings = [('nomn', word[len(stem):]), ('gent', 'я' if soft else 'а'), ('datv', 'ю' if soft else 'у'),
               ('accs', 'я' if soft else 'а'), ('ablt', 'ем' if soft or stem[-1] in 'жшчщц' else 'ом'), ('loct', 'е')]
    return [(stem + ending, frozenset({case, 'masc', 'Name'})) for case, ending in endings]


# Forms no slip of a frequent word types, but one near key from a common slip of it, so the slip has two readings
# and stays: {form: the word}. "мегала" of a log is "мешала" (#197), not "Сегала". Left out as the slips are, so
# the form is kept when its capital is typed by hand.
NEAR_SLIPS = {'ru': {'сегала': 'мешала'}}

# Family names of other languages that only look like a Russian one in -ин: "Рабином", not "Рабиным".
NOUN_SURNAMES = {'Берлин', 'Рабин'}


def surname_forms(lemma):
    """
    The singular case forms of a family name OpenCorpora lacks, by the endings of family names, for a man
    and a woman, with the grammemes name_forms gives (#962 review): "Садовский", "Садовского", "Садовской";
    "Багиров", "Багировым", "Багировой"; a woman's own row ("Терешкова") her forms only; a name in -о, -е,
    -и, -у, -э, -ё, -ы not declined ("Руденко", "Депардьё"); any other as a noun ("Кац", "Каца"; a woman's
    is "Кац"). [] for one in -ых, -их, and for a Ukrainian spelling ("Зеленський").
    """
    word = lemma.lower()
    if word.endswith(('ых', 'их', 'ський', 'цький')):
        return []
    man, woman = [], []
    if word.endswith(('ский', 'цкий', 'ый')):
        stem = word[:-2]
        man = [('nomn', word[-2:]), ('gent', 'ого'), ('datv', 'ому'), ('accs', 'ого'),
               ('ablt', word[-2] + 'м'), ('loct', 'ом')]
        woman = [('nomn', 'ая'), ('gent', 'ой'), ('datv', 'ой'), ('accs', 'ую'), ('ablt', 'ой'), ('loct', 'ой')]
    elif re.search('(ов|ев|ёв|ин|ын)а?$', word) and lemma not in NOUN_SURNAMES:
        stem = word[:-1] if word[-1] == 'а' else word
        if stem == word:
            man = [('nomn', ''), ('gent', 'а'), ('datv', 'у'), ('accs', 'а'), ('ablt', 'ым'), ('loct', 'е')]
        woman = [('nomn', 'а'), ('gent', 'ой'), ('datv', 'ой'), ('accs', 'у'), ('ablt', 'ой'), ('loct', 'ой')]
    if man or woman:
        forms = [(stem + ending, frozenset({case, sex, 'Surn'}))
                 for sex, endings in (('masc', man), ('femn', woman)) for case, ending in endings]
    else:
        forms = declined(lemma, '-' if word[-1] in 'оеёиуэюы' else 'f' if word[-1] in 'ая' else 'm')
    return forms + [(form.replace('ё', 'е'), grammemes) for form, grammemes in forms if 'ё' in form]


HAND_CASES = ('nomn', 'gent', 'datv', 'ablt', 'loct')
CASES = {'nomn', 'gent', 'datv', 'accs', 'ablt', 'loct'}
CONSONANTS = 'бвгджзклмнпрстфхцчшщ'


HUSHING_VELAR = 'гкхжшчщ'
# A place named by an adjective OpenCorpora does not know ("Кропивницкий", "Лозовая", "Каменск-Уральский"):
# its nominative ending and the endings of the other cases, by gender.
ADJECTIVE_PLACE = re.compile(r'(ский|цкий|ской|цкой|ный|ной|(ск|цк|н|ов|ев)(ая|ое))$')
# A place named by an everyday adjective ("Лозовая", "Мирный", "Видное"): every form of it is the
# adjective's too, so only offered; not one in -ский or -цкий, made from a name ("Кропивницкий"), nor one
# that declines as a noun ("Ханой", "Ханоя").
EVERYDAY_ADJECTIVE_PLACE = re.compile(r'(ов|ев|н)(ая|ое|ый|ой|ий)$')


def adjective_place_forms(word):
    """
    {case: form} of a place named by an adjective ([word], its nominative in lower case) by the usual
    endings: "кропивницкий" -> "кропивницкого", "лозовая" -> "лозовой", "уральский" -> "уральском";
    None for a word without an adjective's ending (ADJECTIVE_PLACE).
    """
    if not ADJECTIVE_PLACE.search(word):
        return None
    stem, end = word[:-2], word[-2:]
    soft = stem[-1] in HUSHING_VELAR
    if end == 'ая':
        oblique = 'ей' if stem[-1] in 'жшчщ' else 'ой'
        return {'nomn': word, 'gent': stem + oblique, 'datv': stem + oblique, 'accs': stem + 'ую',
                'ablt': stem + oblique, 'loct': stem + oblique}
    instrumental = 'им' if soft or end == 'ий' else 'ым'
    return {'nomn': word, 'gent': stem + 'ого', 'datv': stem + 'ому', 'accs': word,
            'ablt': stem + instrumental, 'loct': stem + 'ом'}


def regular_place_forms(word):
    """
    The singular case forms of a place OpenCorpora does not know ([word], lower case), by the usual
    endings, as (form, cases): "хайфа" (-а), "герцлия" (-ия), "анталья" (-я), "ашдод" (a consonant), "семей"
    (-й), "кармиэль" (-ь: a foreign place in -ь is masculine; the feminine ones, "пермь", are Russian and
    OpenCorpora knows them); an adjective's endings for a name in -ский, -ной, -ая and the like
    ("кропивницкий", adjective_place_forms); one form for all cases when it does not decline ("яффо",
    "тбилиси", "баку", and a vowel before a final "а": "бразилиа", "гаруа", "бьенхоа"); [] for a plural in
    -ы, whose singular is unknown.
    """
    if len(word) < 2 or word[-1] == 'ы':
        return []
    adjective = adjective_place_forms(word)
    if adjective is not None:
        forms = defaultdict(set)
        for case, form in adjective.items():
            forms[form].add(case)
        return [(w, frozenset(c)) for w, c in forms.items()]
    if word[-1] in 'оеиуюэ' or word[-1] == 'а' and word[-2] in 'аеиоуэюя':
        return [(word, frozenset(CASES))]
    stem, last = word[:-1], word[-1]
    if word.endswith('ия'):
        endings = {'nomn': 'я', 'gent': 'и', 'datv': 'и', 'accs': 'ю', 'ablt': 'ей', 'loct': 'и'}
    elif last == 'я':
        endings = {'nomn': 'я', 'gent': 'и', 'datv': 'е', 'accs': 'ю', 'ablt': 'ей', 'loct': 'е'}
    elif last == 'а':
        hush, velar = stem[-1] in 'жшчщц', stem[-1] in 'гкх'
        endings = {'nomn': 'а', 'gent': 'и' if hush or velar else 'ы', 'datv': 'е', 'accs': 'у',
                   'ablt': 'ей' if hush else 'ой', 'loct': 'е'}
    elif last in 'йь':
        endings = {'nomn': last, 'gent': 'я', 'datv': 'ю', 'accs': last, 'ablt': 'ем', 'loct': 'е'}
    elif last in CONSONANTS:
        stem = word
        endings = {'nomn': '', 'gent': 'а', 'datv': 'у', 'accs': '', 'ablt': 'ем' if last in 'жшчщц' else 'ом', 'loct': 'е'}
    else:
        return []
    forms = defaultdict(set)
    for case, ending in endings.items():
        forms[stem + ending].add(case)
    return [(w, frozenset(c)) for w, c in forms.items()]


def known_place_forms(morph, word):
    """
    The case forms of [word] (lower case) by OpenCorpora, as (form, cases): of its place reading ("омск"),
    in its own number ("афины" in the plural); else of the ordinary noun or adjective it is in the
    nominative ("тигр", "белая": the river declines as the word does); None when OpenCorpora does not
    know it as a nominative ("хадера", which it reads as a form of "хадер"). Never the vocative nor a
    form that is no standard Russian (NONSTANDARD_FORM), and also with "е" for "ё". With the forms, the
    ordinary word they are read from ("курган (NOUN)"), or "" for a place reading: such a place is the
    ordinary word too, and only the capitals of its forms can make it sure (#752 review).
    """
    parses = [p for p in morph.parse(word) if p.is_known and 'nomn' in p.tag.grammemes]
    parse = next((p for p in parses if 'Geox' in p.tag.grammemes and p.word == word), None)
    ordinary = ''
    if parse is None:
        parse = next((p for p in parses if p.tag.POS in ('NOUN', 'ADJF') and p.word == word), None)
        if parse is None:
            return None
        ordinary = '%s (%s)' % (parse.normal_form, parse.tag.POS)
    number, gender = parse.tag.number, parse.tag.gender
    # A place is no living thing: its accusative is its nominative ("в Тигр", not the animal's "тигра").
    animate = 'anim' in parse.tag.grammemes
    forms = defaultdict(set)
    for form in parse.lexeme:
        g = form.tag.grammemes
        if form.tag.number != number or 'voct' in g or 'Supr' in g or 'Cmpr' in g or NONSTANDARD_FORM & g:
            continue
        if parse.tag.POS == 'ADJF' and (form.tag.POS != 'ADJF' or (gender and form.tag.gender != gender)):
            continue  # an adjective: only its own gender's full forms ("белая": "белой", not "белого")
        cases = g & CASES
        if animate:
            cases = (cases - {'accs'}) | ({'accs'} if 'nomn' in cases else set())
        for w in {form.word, form.word.replace('ё', 'е')}:
            forms[w].update(cases)
    return [(w, frozenset(c)) for w, c in forms.items() if c], ordinary


def place_word_forms(morph, word):
    """
    Every form of an adjective or a word for the people of a place ([word], its lemma): OpenCorpora's
    ("минчанин", "минчане"), else by the usual endings: an adjective in -ский or -цкий ("хайфский") in all
    its genders and both numbers, a word in -анин or -янин ("гомельчанин", "гомельчане"); [] for any other
    word OpenCorpora lacks ("казанец": the stress decides its instrumental).
    """
    parse = next((p for p in morph.parse(word) if p.is_known and p.normal_form == word
                  and p.tag.POS in ('ADJF', 'NOUN')), None)
    if parse is not None:
        out = set()
        for form in parse.lexeme:
            g = form.tag.grammemes
            if form.tag.POS in ('ADJF', 'NOUN') and not ({'voct', 'Supr', 'Cmpr'} & g or NONSTANDARD_FORM & g):
                out.update({form.word, form.word.replace('ё', 'е')})
        return sorted(out)
    if word.endswith(('ский', 'цкий')):
        stem = word[:-2]
        return [stem + e for e in ('ий', 'ого', 'ому', 'им', 'ом', 'ая', 'ой', 'ую', 'ое', 'ие', 'их', 'ими')]
    if word.endswith(('анин', 'янин')):
        stem = word[:-2]
        return [word, word + 'а', word + 'у', word + 'ом', word + 'е',
                stem + 'е', stem, stem + 'ам', stem + 'ами', stem + 'ах']
    return []


def place_forms(morph, label):
    """
    The case forms of the place [label] as (form in lower case, cases): known_place_forms, else
    regular_place_forms. A hyphenated name declines its first part before "-на-" ("Ростове-на-Дону") and
    its last part otherwise ("Тель-Авиве", "Петах-Тиквы"); one of two parts whose last part is an
    adjective declines both, case by case ("Каменске-Уральском", "Петропавловска-Камчатского"), or keeps
    only its nominative when its first part does not decline by case. With the forms, the ordinary word
    known_place_forms read them from ("" for none, and always for a hyphenated name).
    """
    word = label.lower()
    if '-' not in word:
        known = known_place_forms(morph, word)
        return known if known is not None else (regular_place_forms(word), '')
    parts = word.split('-')
    at = 0 if 'на' in parts[1:-1] else len(parts) - 1
    head, tail = '-'.join(parts[:at]), '-'.join(parts[at + 1:])
    if any(p.tag.POS == 'ADJF' for p in morph.parse(parts[at]) if p.is_known and 'nomn' in p.tag.grammemes) \
            or adjective_place_forms(parts[at]) is not None:
        return adjective_compound_forms(morph, parts, word), ''
    # The part's ordinary reading ("авив", a month) is none of the whole name's ("тель-авиве").
    known = known_place_forms(morph, parts[at])
    forms = known[0] if known is not None else regular_place_forms(parts[at])
    return [('-'.join(x for x in (head, form, tail) if x), cases) for form, cases in forms], ''


def adjective_compound_forms(morph, parts, word):
    """
    The case forms of a place of two parts whose second is an adjective ("каменск-уральский"), both
    declined ("каменске-уральском"); only [word] itself (the nominative) when the first part or the
    adjective does not decline by case.
    """
    adjective = adjective_place_forms(parts[-1])
    if len(parts) != 2 or adjective is None:
        return [(word, frozenset({'nomn'}))]
    known = known_place_forms(morph, parts[0])
    noun = known[0] if known is not None else regular_place_forms(parts[0])
    by_case = {c: form for form, cases in noun for c in cases}
    if not CASES <= set(by_case) or len(set(by_case.values())) == 1:
        return [(word, frozenset({'nomn'}))]
    forms = defaultdict(set)
    for case in CASES:
        forms[by_case[case] + '-' + adjective[case]].add(case)
    return [(w, frozenset(c)) for w, c in forms.items()]


def hand_forms(lang, lemma):
    """The forms of [lemma] of HAND_FORMS, with the grammemes name_forms gives ("Дмитра" is also the accusative)."""
    words = HAND_FORMS.get(lang, {}).get(lemma)
    if not words:
        return []
    out = [(w.lower(), frozenset({case, 'masc', 'Name'})) for w, case in zip(words, HAND_CASES)]
    return out + [(words[1].lower(), frozenset({'accs', 'masc', 'Name'}))]


def ordinary_reading(lang, key, rank, capital, lower, morph, name_words, counts, offer=('GIVEN_OFFER', GIVEN_OFFER)):
    """
    What makes [key], a form of a first name or a place whose forms are [name_words], an ordinary word
    too (see the docstring), as (kind, text): ("offer", ...) for the hand list [offer] (its name and
    {lang: words}: GIVEN_OFFER, none for places), Tatoeba's lower case or a rule above that only offers it;
    ("reading", ...) for OpenCorpora's readings of it as a word, not a gerund ("юля" of "юлить" is none),
    whose lemma has another form among the counted words [counts] ("паши" of "пахать"); ("unused", ...)
    when none has ("иры" of "ир"); ("", "") for nothing.
    """
    if key in offer[1].get(lang, ()):
        return 'offer', 'hand list ' + offer[0]
    caps, low = capital[key], lower[key]
    if low > LEXICON_LOWER_SHARE * (caps + low):
        return 'offer', 'Tatoeba in lower case'
    if offer_only(lang, key, rank, capital, lower):
        return 'offer', 'a frequent word\'s form (offer_only)'
    used, unused = {}, set()
    for p in morph.parse(key):
        if not p.is_known or NAME_TAGS & set(p.tag.grammemes) or p.tag.POS == 'GRND':
            continue
        reading = '%s (%s)' % (p.normal_form, p.tag.POS)
        other = sum(counts.get(w, 0) for w in {f.word for f in p.lexeme} | {f.word.replace('ё', 'е') for f in p.lexeme}
                    if w not in name_words)
        if other:
            used[reading] = max(other, used.get(reading, 0))
        else:
            unused.add(reading)
    if used:
        return 'reading', ', '.join('%s %d' % (r, n) for r, n in sorted(used.items()))
    if unused:
        return 'unused', ', '.join(sorted(unused)) + ': no other form counted'
    return '', ''


def key_positions(lang):
    """{letter: (x, y)} of the key centres of the language's KEY_ROWS in key widths, as engine/KeyGeometry.kt
    lays them out (the last row between Shift and Delete, EDGE_KEYS wide each)."""
    rows = KEY_ROWS.get(lang, ())
    widest = max((len(r) for r in rows), default=0)
    out = {}
    for r, row in enumerate(rows):
        last = r == len(rows) - 1 and len(rows) > 1
        left, width = (EDGE_KEYS, (widest - 2 * EDGE_KEYS) / len(row)) if last else (0.0, widest / len(row))
        for i, ch in enumerate(row):
            out[ch] = (left + (i + 0.5) * width, r * ROW_HEIGHT)
    return out


def near_shares(lang):
    """{letter: {near letter: the share of the letter's near-key slips that hit it}}, as Typos.kt picks them."""
    pos, out = key_positions(lang), {}
    for a, (ax, ay) in pos.items():
        weights = {}
        for b, (bx, by) in pos.items():
            d = math.hypot(ax - bx, ay - by)
            if b != a and d <= NEAR_LIMIT:
                weights[b] = math.exp(-d * d / NEAR_SPREAD)
        total = sum(weights.values())
        out[a] = {b: w / total for b, w in weights.items()} if total else {}
    return out


def slip_sources(form, common, near, letters, own=()):
    """
    {word of [common]: how many times a slip types [form] for it}: [common] is {word: Tatoeba's lower-case
    count}; one error of the eval's model (SLIP_KINDS), each letter slipping SLIP_PER_LETTER of the times.
    The words of [own] (the other forms of the same name) are no slip.
    """
    total = sum(w for _, w in SLIP_KINDS)
    share = {kind: w / total for kind, w in SLIP_KINDS}
    out = Counter()

    def add(word, p):
        if word != form and word in common and word not in own and p > 0:
            out[word] += common[word] * SLIP_PER_LETTER * p

    for i, ch in enumerate(form):
        for c in letters:  # a near key: the word had c where the form has ch
            if c != ch:
                add(form[:i] + c + form[i + 1:], share['near'] * near.get(c, {}).get(ch, 0))
        if i and near.get(form[i - 1], {}).get(ch):  # a near key of the letter before, put in after it
            add(form[:i] + form[i + 1:], share['insert'] * near[form[i - 1]][ch])
        if i and form[i - 1] == ch:  # a letter doubled
            add(form[:i] + form[i + 1:], share['double'])
        if i + 1 < len(form) and form[i + 1] != ch:  # two letters swapped
            add(form[:i] + form[i + 1] + ch + form[i + 2:], share['swap'])
    for i in range(len(form) + 1):
        for c in letters:
            # A letter left out, at each place it may have stood: a doubled letter at either of its two
            # places ("ала" of "алла" twice), as the eval's model leaves out any letter of the word.
            add(form[:i] + c + form[i:], share['omit'])
    return out


def case_shares(anchors, counts):
    """{case: its share of the counts of [anchors]}: {word: its cases} of the forms of first names that are
    no ordinary word; a word of several cases ("Маше") shares its count among them."""
    totals = Counter()
    for word, cases in anchors.items():
        for case in cases:
            totals[case] += counts.get(word, 0) / len(cases)
    whole = sum(totals.values())
    return {case: n / whole for case, n in totals.items()} if whole else {}


def slip_measure(word, words, anchors, shares, common, near, letters, counts, capital, scale):
    """
    (the likeliest frequent word, how often slips type [word], how often [word] is meant), or None when no
    slip of a word of [common] types it. [words]: {form: its cases} of the name or place [word] is a form
    of. Meant: the counted forms of it that are no ordinary word ([anchors]), by the share of their cases
    ([shares]); for one with none, its Tatoeba capitals (plus SLIP_PRIOR) at the list's [scale].
    """
    sources = slip_sources(word, common, near, letters, words)
    if not sources:
        return None
    share = sum(shares.get(c, 0) for c in words[word])
    own = {w: c for w, c in words.items() if w in anchors}
    cover = sum(shares.get(c, 0) for cs in own.values() for c in cs)
    if cover:
        meant = sum(counts[w] for w in own) * share / cover
    else:
        meant = (sum(capital[w] for w in words) + SLIP_PRIOR) * scale * share
    return sources.most_common(1)[0][0], sum(sources.values()), meant


def counted_words(dictionary):
    """{word: count} of [dictionary]'s counted words: before the first "#generated" block (forms, names)."""
    counts = {}
    with open(dictionary, encoding='utf-8') as f:
        for line in f:
            if line.startswith('#generated'):
                break
            parts = line.rstrip('\n').split('\t')
            if len(parts) == 2 and parts[1].isdigit():
                counts.setdefault(parts[0], int(parts[1]))
    return counts


def spoken_vocatives(morph, lemma, lower):
    """
    The vocatives of [lemma]'s OpenCorpora first-name reading people use in speech ("Дим" of "Дима",
    "Толь" of "Толя") that Tatoeba never writes in lower case: no ordinary word in use ("ром" of "Рома" is).
    """
    parse = next((p for p in morph.parse(lemma.lower())
                  if p.is_known and 'Name' in p.tag.grammemes and p.normal_form == lemma.lower()), None)
    words = {w for f in parse.lexeme if 'voct' in f.tag.grammemes for w in (f.word, f.word.replace('ё', 'е'))} if parse else set()
    return {w for w in words if not lower[w]}


def given_lemmas(lang, folder):
    """The (lemma, tag) of the first names (see the docstring), each once, and the (name, reason) of those left out."""
    lemmas, left = [], []
    deny = GIVEN_DENY.get(lang, set())
    for row in read_tsv(folder, 'given_names_ru.tsv'):
        if int(row[1]) < GIVEN_MIN_PEOPLE:
            continue
        if not RUSSIAN_NAME.match(row[0]):
            left.append((row[0], 'not in Russian letters'))
        elif row[0] in deny and row[0] not in HAND_NAMES.get(lang, ()) and row[0] not in HAND_FORMS.get(lang, {}):
            left.append((row[0], 'another language\'s spelling (GIVEN_DENY)'))
        elif row[0] in deny:
            continue  # declined by hand instead ("Олена", "Дмитро")
        else:
            lemmas.append((row[0], 'Name'))
    lemmas += [(n, 'Name') for n in list(HAND_NAMES.get(lang, ())) + list(HAND_FORMS.get(lang, {}))]
    lemmas += [(n, tag) for tag, names in SURE_NAMES.get(lang, {}).items() for n in names]
    return list(dict.fromkeys(lemmas)), left


def given_names(lang, folder, rank, entries, capital, lower, counts):
    """
    The forms of the first names of the Wikidata snapshot and the hand lists, and of SURE_NAMES (see the
    docstring): {word (lower case): (written form, mark)} of those to list, the set of those the
    dictionary lacks, to add to it, notes on what is left out, {word: proof} of the names put in by
    themselves, and the rows of the table of the forms that are ordinary words too or slips of one.
    [counts]: the dictionary's counted words (counted_words).
    """
    if lang != 'ru':
        return {}, set(), [], {}, []
    import pymorphy3
    morph = pymorphy3.MorphAnalyzer()
    lemmas, left = given_lemmas(lang, folder)
    hand = set(HAND_NAMES.get(lang, ()))
    forms_of, first = {}, {}  # lemma -> {word: its cases}; word -> (lemma, tag, grammemes of its first form)
    for lemma, tag in lemmas:
        # A short form checked by hand that OpenCorpora lacks declines as usual ("Аля": "Али", "Але").
        # A sure name of the hand list in a vowel that OpenCorpora lacks does not decline ("Кличко").
        forms = hand_forms(lang, lemma) or name_forms(morph, lemma, tag) or declined_by_hand(lang, lemma) \
            or (regular_name_forms(lemma) if lemma in hand else []) \
            or ([(lemma.lower(), frozenset(CASES | {tag}))] if tag != 'Name' and lemma[-1] in 'оеиуэ' else [])
        if not forms:
            left.append((lemma, 'OpenCorpora has no reading of it'))
            continue
        words = forms_of.setdefault(lemma, {})
        for word, grammemes in forms:
            words.setdefault(word, set()).update(grammemes & CASES)
            first.setdefault(word, (lemma, tag, grammemes))
    readings = {}  # word -> (kind, text) of ordinary_reading
    for lemma, tag in lemmas:
        # The name's own words, and the short vocative people call by ("Дим", "Толь"), are no other form of a reading.
        own = set(forms_of.get(lemma, {})) | spoken_vocatives(morph, lemma, lower)
        for word in forms_of.get(lemma, {}):
            if tag != 'Name':
                readings.setdefault(word, ('', ''))
            else:
                readings.setdefault(word, ordinary_reading(lang, word, rank, capital, lower, morph, own, counts))
    # The forms of the names that are no ordinary word ("Илью"): how often each case is meant.
    anchors = {w: c for l, t in lemmas if t == 'Name' for w, c in forms_of.get(l, {}).items()
               if w in counts and readings[w][0] in ('', 'unused')}
    shares = case_shares(anchors, counts)
    scale = sum(counts.values()) / max(1, sum(capital.values()) + sum(lower.values()))
    common = {w: n for w, n in counts.items() if w in rank and not (w in entries and not entries[w][1])}
    near, letters = near_shares(lang), ''.join(KEY_ROWS.get(lang, ()))
    listed, added, proof, table = {}, set(), {}, []
    notes = ['name "%s" left out: %s' % (name, why) for name, why in left]
    # A name not taken has its row too, with the reason ("Петро": another language's spelling); one another
    # rule lists already says only that, and that its forms are that rule's ("Петр", "София").
    table += [(name, capital[name.lower()], lower[name.lower()], '-', '-', '-',
               'listed by another rule, not declined here' if name.lower() in entries else 'not taken: ' + why, name)
              for name, why in left]
    sure = GIVEN_SURE.get(lang, {})
    for word, (lemma, tag, grammemes) in first.items():
        caps, low = capital[word], lower[word]
        written = word[:1].upper() + word[1:]
        kind, reading = readings[word]
        if word in entries:
            # The counts, the other sources or the hand lists said already: their entry stays.
            table.append((written, caps, low, reading or '-', '-', '-', 'listed by another rule', lemma))
            continue
        if word in sure or kind in ('', 'unused') \
                or kind == 'reading' and caps >= NAME_MIN_USE and caps >= NAME_SHARE * (caps + low):
            mark = ''  # by hand, no ordinary word in use, or the name clearly wins in the sentences
        else:
            mark = '?' + (('f' if 'femn' in grammemes else 'm') if 'nomn' in grammemes else 'd' if 'datv' in grammemes else 'o')
        outcome, slip = 'name, by hand' if word in sure else 'name' if not mark else 'offered', ''
        if kind in ('offer', 'reading') and rank.get(word, OFFER_MIN_RANK) < OFFER_MIN_RANK:
            outcome = 'not listed: one of the %d most frequent words' % OFFER_MIN_RANK  # "любой" of "Люба"
        elif word not in rank:
            # Added to the dictionary: only when a slip of a frequent word does not type it clearly more
            # often than people mean it (slip_measure).
            measure = MISSED_SPACES.get(lang, {}).get(word) or slip_measure(
                word, forms_of[lemma], anchors, shares, common, near, letters, counts, capital, scale)
            if measure:
                source, slips, meant = measure
                slip = '%s %.1f / %.1f' % (source, slips, meant)
                if slips >= SLIP_CLEAR * meant:
                    outcome = 'left out: a slip of "%s" more often than meant' % source
                elif slips >= SLIP_NAMED * meant:
                    outcome += ', a slip close'
        kept = outcome.startswith(('name', 'offered'))
        table.append((written, caps, low, reading or '-', slip or '-', (mark or 'sure') if kept else '-', outcome, lemma))
        if not kept:
            continue
        listed[word] = (written, mark)
        if word not in rank:
            added.add(word)
        if mark:
            continue
        numbers = 'counts: %d with a capital, %d in lower case' % (caps, low)
        if word in sure:
            proof[word] = 'hand list GIVEN_SURE (%s), %s' % (sure[word], numbers)
        elif tag != 'Name':
            proof[word] = 'hand list SURE_NAMES, ' + numbers
        elif kind == 'reading':
            proof[word] = '%s; also %s' % (numbers, reading)
        elif kind == 'unused':
            proof[word] = 'OpenCorpora: its other reading %s, %s' % (reading, numbers)
        elif lemma in hand or lemma in HAND_FORMS.get(lang, {}):
            proof[word] = 'hand list HAND_NAMES, ' + numbers
        elif lemma in HAND_DECLINED.get(lang, {}):
            proof[word] = 'hand list HAND_DECLINED, ' + numbers
        else:
            proof[word] = 'OpenCorpora: a name in every reading, ' + numbers
    return listed, added, notes, proof, table


def place_lemmas(lang, folder):
    """
    The places of the snapshot (places.tsv) and of HAND_PLACES, each label once with its kinds (see
    fetch.py; "hand" for the hand list), and the (label, reason) of those left out: a label of several
    words ("Минеральные Воды"), whose words are typed one by one, and a district (SETTLEMENT_MIN_LINKS).
    """
    kinds, left, district = {}, [], set()
    deny = PLACE_DENY.get(lang, set())
    for row in read_tsv(folder, 'places.tsv'):
        label = row[4] if len(row) > 4 else ''
        if not PLACE_LABEL.match(label):
            if ' ' in label:
                left.append((label, 'several words, each typed as a word of its own'))
            continue
        if label in deny:
            left.append((label, 'checked by hand: no place to put in (PLACE_DENY)'))
            continue
        row_kinds = row[1].split(',')
        if all(k.startswith('in:') and k != 'in:Q801' for k in row_kinds) and int(row[3]) < SETTLEMENT_MIN_LINKS:
            district.add(label)
            continue
        kinds.setdefault(label, set()).update(row_kinds)
    for label in HAND_PLACES.get(lang, ()):
        kinds.setdefault(label, set()).add('hand')
    left += [(label, 'a district or an okrug: fewer than %d sitelinks' % SETTLEMENT_MIN_LINKS)
             for label in district if label not in kinds]
    return [(label, ','.join(sorted(k))) for label, k in kinds.items()], sorted(set(left))


def place_names(lang, folder, rank, entries, capital, lower, counts, misspelt=frozenset()):
    """
    The forms of the places of the snapshot and HAND_PLACES (#731, see the docstring), decided as the
    first names are: {word: (written form, mark)} to list ("" or "?": a place is never put in after a
    person's cue), the words the dictionary lacks, to add to it, notes, {word: proof}, the table's rows,
    and the words of PLACE_WORDS to add (lower case, not names) with their rows. A form that is an
    adjective's too ("омском" of "омский", "слуцком" by its ending) is only offered, however seldom the
    adjective is counted; one the app takes for a misspelling ([misspelt]: "ухты" of "ух ты") is left out.
    A place that is an ordinary word as well ("курган", "чад") is sure only by its form's own capitals (#752
    review), unless it is well known and the word a noun that is no hand list's (PLACE_OFFER) and the
    corpus does not write in lower case clearly more often (PLACE_LOWER_CLEAR): "Волга". A place none of
    whose forms is counted and that is not well known (WELL_KNOWN_POP, WELL_KNOWN_LINKS) gives way to any
    slip of SLIP_UNCOUNTED or more; when a place's nominative is left out, so are its other forms, unless the
    place is well known and no ordinary word: then each form is judged by its own numbers ("оше", though "ош" is left out, #755),
    and left out when slips type it as often as it is meant ("хивы" of "живы").
    """
    if lang != 'ru':
        return {}, set(), [], {}, [], set()
    import pymorphy3
    morph = pymorphy3.MorphAnalyzer()
    places, left = place_lemmas(lang, folder)
    forms_of, first = {}, {}  # label -> {word: its cases}; word -> its first label
    read_as = {}  # label -> the ordinary word OpenCorpora reads it as ("курган (NOUN)"), for no place reading
    for label, _ in places:
        forms, ordinary = place_forms(morph, label)
        if ordinary:
            read_as[label] = ordinary
        if not forms:
            left.append((label, 'no forms: OpenCorpora does not know it, and a plural in -ы does not tell its singular'))
            continue
        words = forms_of.setdefault(label, {})
        for word, cases in forms:
            words.setdefault(word, set()).update(cases)
            first.setdefault(word, label)
    kinds = dict(places)
    israel = {row[4] for row in read_tsv(folder, 'places.tsv')
              if len(row) > 4 and 'in:Q801' in row[1].split(',') and int(row[2]) >= ISRAEL_SURE_POP}
    well_known = {row[4] for row in read_tsv(folder, 'places.tsv')
                  if len(row) > 4 and (int(row[2]) >= WELL_KNOWN_POP or int(row[3]) >= WELL_KNOWN_LINKS)}
    readings = {}
    for label, words in forms_of.items():
        for word in words:
            readings.setdefault(word, ordinary_reading(lang, word, rank, capital, lower, morph, set(words), counts,
                                                       ('', {})))
    # A form that is an adjective's too ("омском" of "омский", "днепропетровском"): an ordinary word, however
    # seldom the corpus has the adjective, so only offered.
    place_word_set = {w for lemma in PLACE_WORDS.get(lang, ()) for w in place_word_forms(morph, lemma)}
    for word, (kind, _) in list(readings.items()):
        if kind not in ('', 'unused'):
            continue
        adjective = next((p.normal_form for p in morph.parse(word) if p.is_known and p.tag.POS == 'ADJF'), None)
        # A town in -ск: its instrumental is its adjective's too, known to OpenCorpora or not ("в слуцком районе").
        if adjective is None and re.search(r'[сц]ком$', word) and re.search(r'[сц]к$', first[word].lower()):
            adjective = word[:-2] + 'ий'
        if adjective or word in place_word_set:
            readings[word] = ('offer', '%s (ADJF): a form of an adjective too' % (adjective or word))
    # A place OpenCorpora reads only as an ordinary word ("курган", "чад", "атлас"): that word is its
    # ordinary reading, whatever the corpus counts of its other forms; sure only by its own capitals.
    nouns = {}  # label -> its forms whose ordinary reading here is a noun's
    for label, ordinary in read_as.items():
        for word in forms_of.get(label, ()):
            if first[word] == label and readings[word][0] != 'offer':
                readings[word] = ('reading', ordinary + ': the place is read as this word')
                if ordinary.endswith('(NOUN)'):
                    nouns.setdefault(label, []).append(word)
    # A place that is an ordinary word as well ("курган", "чад", "панама"): ordinary_reading finds no
    # other form of the word counted, since all its forms are the place's own; that word is still its
    # ordinary reading, and only the form's own capitals can make it sure (#752 review).
    for label, words in forms_of.items():
        nominative = label.lower()
        for word in words:
            if first[word] != label or readings[word][0] != 'unused':
                continue
            own = next(('%s (%s)' % (p.normal_form, p.tag.POS) for p in morph.parse(word)
                        if p.is_known and not NAME_TAGS & set(p.tag.grammemes) and p.tag.POS in ('NOUN', 'ADJF')
                        and nominative in {f.word.replace('ё', 'е') for f in p.lexeme} | {f.word for f in p.lexeme}),
                       None)
            if own:
                readings[word] = ('reading', own + ': the place is this word as well')
                if own.endswith('(NOUN)'):
                    nouns.setdefault(label, []).append(word)
        declines_as_adjective = any('gent' in cases and word.endswith(('ого', 'его', 'ой', 'ей'))
                                    for word, cases in words.items())
        if EVERYDAY_ADJECTIVE_PLACE.search(nominative) and '-' not in nominative and declines_as_adjective:
            for word in words:
                if first[word] == label and readings[word][0] in ('', 'unused'):
                    readings[word] = ('offer', '%s: an everyday adjective\'s form too, by its ending' % nominative)
    # A well-known place that is an ordinary noun as well ("Волга", "Калуга", "Дамаск") is what the word
    # means to most who type it: sure, unless the noun is in use too (PLACE_OFFER) or the corpus writes
    # the place's forms in lower case clearly more often than with a capital (#752 review).
    for label, words in nouns.items():
        if label not in well_known:
            continue
        hand = PLACE_OFFER.get(lang, {}).get(label.lower())
        caps = sum(capital[w] for w in forms_of[label])
        low = sum(lower[w] for w in forms_of[label])
        for word in words:
            reading = readings[word][1]
            if hand:
                readings[word] = ('reading', '%s; hand list PLACE_OFFER (%s)' % (reading, hand))
            elif low < NAME_MIN_USE or low < PLACE_LOWER_CLEAR * caps:
                readings[word] = ('known', reading + '; a well-known place')
    # The forms of the places that are no ordinary word ("Омске"): how often each case is meant.
    anchors = {w: c for words in forms_of.values() for w, c in words.items()
               if w in counts and w not in misspelt and readings[w][0] in ('', 'unused')}
    shares = case_shares(anchors, counts)
    scale = sum(counts.values()) / max(1, sum(capital.values()) + sum(lower.values()))
    common = {w: n for w, n in counts.items() if w in rank and not (w in entries and not entries[w][1])}
    near, letters = near_shares(lang), ''.join(KEY_ROWS.get(lang, ()))
    listed, added, proof, table = {}, set(), {}, []
    notes = ['place "%s" left out: %s' % (label, why) for label, why in left]
    table += [(label, capital[label.lower()], lower[label.lower()], '-', '-', '-', 'not taken: ' + why, label)
              for label, why in left]
    decided = {}  # word -> [written, caps, low, reading, slip, mark, outcome, label]
    for word, label in first.items():
        caps, low = capital[word], lower[word]
        # Each part as the label writes it: "Ростов-на-Дону", "Ришон-ле-Цион".
        parts = label.split('-')
        written = '-'.join(p[:1].upper() + p[1:] if i < len(parts) and parts[i][:1].isupper() else p
                           for i, p in enumerate(word.split('-')))
        kind, reading = readings[word]
        if word in entries:
            table.append((written, caps, low, reading or '-', '-', '-', 'listed by another rule', label))
            continue
        if word in misspelt:
            table.append((written, caps, low, reading or '-', '-', '-', 'not taken: a known misspelling (misspell/)', label))
            continue
        by_hand = word in PLACE_SURE.get(lang, {})
        sure = by_hand or kind in ('', 'unused', 'known') \
            or kind == 'reading' and caps >= NAME_MIN_USE and caps >= NAME_SHARE * (caps + low)
        mark = '' if sure else '?'
        outcome, slip = 'name, by hand' if by_hand else 'name' if sure else 'offered', ''
        if kind in ('offer', 'reading', 'known') and rank.get(word, OFFER_MIN_RANK) < OFFER_MIN_RANK:
            outcome = 'not listed: one of the %d most frequent words' % OFFER_MIN_RANK  # "или", the river Ili
        elif word not in rank and not by_hand:
            measure = slip_measure(word, forms_of[label], anchors, shares, common, near, letters, counts, capital, scale)
            # A place none of whose forms is counted: its "meant" is a guess, not usage, so any slip wins.
            uncounted = label not in well_known and not any(w in anchors or capital[w] or lower[w]
                                                            for w in forms_of[label])
            if measure:
                source, slips, meant = measure
                uncounted = uncounted and slips >= SLIP_UNCOUNTED
                slip = '%s %.1f / %.1f' % (source, slips, meant)
                if (slips >= SLIP_CLEAR * meant or uncounted) and label in israel:
                    outcome += ', a slip of "%s" %s, kept: a town of Israel of %d people or more' % (
                        source, 'more often than meant' if slips >= SLIP_CLEAR * meant else 'and no form counted',
                        ISRAEL_SURE_POP)
                elif slips >= SLIP_CLEAR * meant:
                    outcome = 'left out: a slip of "%s" more often than meant' % source
                elif uncounted:
                    outcome = 'left out: a slip of "%s" types it, and no form of the place is counted' % source
                elif slips >= SLIP_NAMED * meant:
                    outcome += ', a slip close'
        decided[word] = [written, caps, low, reading, slip, mark, outcome, label]
    # All of a place or none (#752 review): when its nominative is left out, so are its other forms
    # ("дили" left out, so "дилям" and "дилях" are too).
    # Not a well-known place's (#755): "в Оше" is no slip of "о", so each of its forms is judged by its own numbers;
    # but one read as an ordinary word has that word's forms, not its own ("дилям" of "диля", not of "Дили").
    left_nominative = {d[7] for w, d in decided.items() if w == d[7].lower() and d[6].startswith('left out')
                       and (d[7] not in well_known or d[7] in read_as)}
    for word, d in decided.items():
        if d[7] in left_nominative and not d[6].startswith('left out'):
            d[6] = 'left out: its nominative "%s" is' % d[7]
    # Such a form of a well-known place is left out too when slips type it at least as often as it is meant, by the table's
    # own numbers: "вы хивы" is "живы" (2.8 / 2.8, #755). In the dictionary, though only offered, it would stay.
    slips_too = {d[7] for w, d in decided.items() if w == d[7].lower() and d[6].startswith('left out')}
    for word, d in decided.items():
        numbers = SLIP_NUMBERS.search(d[4])
        if d[7] in slips_too and d[6].startswith('name') and word not in PLACE_SURE.get(lang, {}) \
                and numbers and float(numbers[1]) >= float(numbers[2]):
            d[6] = 'left out: a slip of "%s" as often as meant' % d[4].split(' ')[0]
    for word, (written, caps, low, reading, slip, mark, outcome, label) in decided.items():
        kind = readings[word][0]
        by_hand = word in PLACE_SURE.get(lang, {})
        kept = outcome.startswith(('name', 'offered'))
        table.append((written, caps, low, reading or '-', slip or '-', (mark or 'sure') if kept else '-', outcome, label))
        if not kept:
            continue
        listed[word] = (written, mark)
        if word not in rank:
            added.add(word)
        if mark:
            continue
        numbers = 'counts: %d with a capital, %d in lower case' % (caps, low)
        geox = any(p.is_known and 'Geox' in p.tag.grammemes for p in morph.parse(word))
        if by_hand:
            proof[word] = 'hand list PLACE_SURE (%s), %s' % (PLACE_SURE[lang][word], numbers)
        elif kind in ('reading', 'known'):
            proof[word] = '%s; also %s' % (numbers, reading)
        elif kind == 'unused':
            proof[word] = 'OpenCorpora: its other reading %s, %s' % (reading, numbers)
        elif 'hand' in kinds.get(label, ''):
            proof[word] = 'hand list HAND_PLACES, ' + numbers
        elif geox:
            proof[word] = 'OpenCorpora: a place in every reading, ' + numbers
        else:
            proof[word] = 'OpenCorpora: no reading of it; Wikidata: a place (%s), %s' % (kinds.get(label, ''), numbers)
    words_added, word_rows = place_words(lang, morph, rank, {**entries, **listed}, lower, counts, common, near, letters,
                                         scale)
    return listed, added, notes, proof, table + word_rows, words_added


def place_words(lang, morph, rank, entries, lower, counts, common, near, letters, scale):
    """
    The forms of PLACE_WORDS the dictionary lacks, to add to it as ordinary words, and their table rows:
    each one left out when a slip of a frequent word types it at least SLIP_CLEAR times as often as it is
    meant (Tatoeba's lower case of all its forms, plus SLIP_PRIOR, at the list's [scale], shared evenly).
    """
    out, rows = set(), []
    for lemma in PLACE_WORDS.get(lang, ()):
        forms = place_word_forms(morph, lemma)
        if not forms:
            rows.append((lemma, 0, 0, '-', '-', '-', 'not taken: OpenCorpora does not know it, nor its ending', lemma))
            continue
        meant = (sum(lower[w] for w in forms) + SLIP_PRIOR) * scale / len(forms)
        for word in forms:
            if word in entries and word not in rank:
                # A place's form too ("днепропетровском"), offered there: the dictionary has it with the places.
                rows.append((word, 0, lower[word], '-', '-', '-', 'listed by another rule', lemma))
                continue
            if word in rank or word in entries or word in out:
                continue
            sources = slip_sources(word, common, near, letters)
            slip, outcome = '-', 'word added'
            if sources:
                source, slips = sources.most_common(1)[0][0], sum(sources.values())
                slip = '%s %.1f / %.1f' % (source, slips, meant)
                if slips >= SLIP_CLEAR * meant:
                    outcome = 'left out: a slip of "%s" more often than meant' % source
            rows.append((word, 0, lower[word], '-', slip, '-', outcome, lemma))
            if outcome == 'word added':
                out.add(word)
    return out, rows


# The mark of a name kept only for a capital the user typed by hand (#743; engine/ProperNouns.kt).
CAPITAL_ONLY_MARK = '^'
# What the tables say of a form left out as a slip of a frequent word, or with its nominative so left out.
SLIP_LEFT_OUT = ('left out: a slip of ', 'left out: its nominative ')


# A form left out is marked only when it is meant at least this many times as often as a slip of a word
# written with a capital inside a sentence types it (#743 review): the polite "Вами" with a slip is "Васи",
# and its capital is the user's own Shift too.
CAPITAL_CLEAR = 10.0
# The "meant" of a table row's slip column ("для 12.3 / 4.5").
SLIP_MEANT = re.compile(r'/ ([\d.]+)$')
# Both numbers of it: how often slips type the form, how often it is meant.
SLIP_NUMBERS = re.compile(r' ([\d.]+) / ([\d.]+)$')
# What the tables add to a form left out but not so marked (FirstNamesTest and PlacesTest read it).
NOT_CAPITAL_ONLY = '; not marked " ^": '


def capital_slips(form, common, near, letters, capital, lower):
    """
    How often a slip of a word of [common] written with a capital inside a sentence types [form]: its
    slip_sources, each by that word's share of capitals inside the sentences ("вами" 11%, "кира" all).
    """
    return sum(n * capital[w] / (capital[w] + lower[w])
               for w, n in slip_sources(form, common, near, letters).items() if capital[w])


def slip_names(lang, table, counts, rank, capital, lower):
    """
    {lower case: written form} of the names and places the [table] rows (first names and places) leave
    out as slips of frequent words (#743): the list gives them the mark CAPITAL_ONLY_MARK, so a capital
    the user typed by hand inside a sentence keeps them. The words of places, in lower case, are no names.
    Not those that slips of words written with a capital inside a sentence type too often (CAPITAL_CLEAR),
    nor the other forms of a name or place whose nominative is so left unmarked ("Дили": "Дилям" neither).
    The second value: {lower case: why} of the forms left unmarked so, for the tables (NOT_CAPITAL_ONLY).
    """
    near, letters = near_shares(lang), ''.join(KEY_ROWS.get(lang, ()))
    common = {w: n for w, n in counts.items() if w in rank}
    out, unmarked = {}, {}
    rows = [row for row in table if row[6].startswith(SLIP_LEFT_OUT) and row[0][:1].isupper()]
    for row in rows:
        key = row[0].lower()
        meant = SLIP_MEANT.search(row[4])
        meant = float(meant.group(1)) if meant else 0.0
        wrong = capital_slips(key, common, near, letters, capital, lower)
        if wrong * CAPITAL_CLEAR > meant:
            unmarked[key] = 'slips of words written with a capital inside a sentence %.2f, meant %.1f' % (wrong, meant)
            continue
        out[key] = row[0]
    # All of a name or place or none, as in place_names (#752 review).
    left = {row[7] for row in rows if row[0].lower() in unmarked and row[0].lower() == row[7].lower()}
    for row in rows:
        key = row[0].lower()
        if row[7] in left and key in out:
            del out[key]
            unmarked[key] = 'its nominative "%s" is not' % row[7]
    for row in rows:
        if row[0].lower() in unmarked:
            print('note: %s: "%s" not marked " %s": %s' % (lang, row[0], CAPITAL_ONLY_MARK, unmarked[row[0].lower()]),
                  file=sys.stderr)
    return out, unmarked


def with_unmarked(table, unmarked):
    """The [table] rows, the outcome of those left out but not marked " ^" ([unmarked]) saying why."""
    return [row[:6] + (row[6] + NOT_CAPITAL_ONLY + unmarked[row[0].lower()],) + row[7:]
            if row[6].startswith(SLIP_LEFT_OUT) and row[0].lower() in unmarked else row for row in table]


def english_places(folder, rank, entries, capital, lower, spelling, pairs, misspelt=frozenset()):
    """
    The words of Israel's towns in English (#748, see the docstring): {word: (written form, mark)} to
    list, the words the dictionary lacks, to add to it, {word: proof} and the table's rows.
    """
    common = {w for w, r in rank.items() if r < SLIP_RANK and not (w in entries and not entries[w][1])}
    near = near_keys('en')
    listed, added, proof, table, seen = {}, set(), {}, [], set()

    def consider(written, group, pop, links, label, sure):
        key = written.lower()
        if key in seen:
            return
        seen.add(key)
        caps, low = capital[key], lower[key]
        ordinary = (spelling is not None and spelling.lookup(key)) or low > LEXICON_LOWER_SHARE * (caps + low) \
            or offer_only('en', key, rank, capital, lower)
        mark, why = None, ''
        if len(key) < EN_MIN_LENGTH:
            outcome = 'not taken: fewer than %d letters' % EN_MIN_LENGTH
        elif key in misspelt:
            outcome = 'not taken: a known misspelling (misspell/)'
        elif key in entries:
            outcome = 'listed by another rule'
        elif key in rank and ordinary and rank[key] < COMMON_RANK:
            outcome = 'not listed: an everyday word, one of the %d most frequent' % COMMON_RANK  # "Bat", "Beer"
        elif key in rank and ordinary:
            mark, outcome = '?', 'offered: an ordinary word too'
        elif key in rank:
            mark, outcome = '', 'name: no lower-case word of en_US, nor of Tatoeba'
            why = 'en_US: no lower-case word; Wikidata: a town of Israel (%s), counts: %d with a capital, %d in ' \
                  'lower case' % (label, caps, low)
        else:
            slip = one_slip(written, 'en', common, pairs, near)
            if slip and not sure:
                outcome = 'not taken: ' + slip
            else:
                mark, outcome = '', 'name, added' + (', kept though %s: %s' % (slip, sure) if slip else '')
        if mark is not None:
            listed[key] = (written, mark)
            if key not in rank:
                added.add(key)
            if why:
                proof[key] = why
        table.append((written, group, pop, links, label, caps, low, outcome))

    for written, town in EN_HAND_PLACES.items():
        consider(written, 'israel', 0, 0, town, 'a spelling of the hand list EN_HAND_PLACES')
    for row in sorted(read_tsv(folder, 'places.tsv'), key=lambda r: (-int(r[3]), r[0])):
        label = row[5].strip() if len(row) > 5 else ''
        kinds = row[1].split(',')
        if not label or 'in:Q801' not in kinds or 'Q6256' in kinds or EN_NOT_A_PLACE.search(label):
            continue
        pop, links = int(row[2]), int(row[3])
        if pop < ISRAEL_SURE_POP and links < SETTLEMENT_MIN_LINKS:
            continue
        group = 'israel' if pop >= ISRAEL_SURE_POP else 'israel-small'
        # Not "al" of "Umm al-Fahm": a particle, written in lower case.
        words = [w for w in EN_WORD_SPLIT.split(label) if EN_PLACE_WORD.match(w)]
        for word in words:
            # The dictionary has no apostrophes ("dont"): "Ra'anana" is "Raanana", the other usual spelling.
            # A slip word is kept for a big town only as its whole name ("Lod"), not as a word of a longer one.
            consider(word.replace("'", ''), group, pop, links, label,
                     group == 'israel' and len(words) == 1 and 'a town of Israel of %d people or more' % ISRAEL_SURE_POP)
    return listed, added, proof, table


def character_words(lang, folder):
    """{word: (sitelinks, sex)} of the names of the characters of CHARACTER_MIN_LINKS sitelinks or more: each word of a label."""
    out = {}
    for row in read_tsv(folder, 'characters.tsv'):
        label = (row + [''] * 5)[{'en': 3, 'ru': 4}[lang]]
        if int(row[1]) < CHARACTER_MIN_LINKS:
            continue
        for word in label.split(' '):
            if CHARACTER_WORD[lang].match(word) and word.lower() not in PEOPLE_DENY[lang]:
                links, sex = out.get(word, (0, row[2]))
                # "Уизли" of a man and of a woman: not told, so only the forms both have.
                out[word] = (max(links, int(row[1])), sex if sex == row[2] else '')
    return out


def known_lemmas(lang, folder, morph):
    """
    [(lemma, source, {form: its cases})] of the well-known family names, the characters and Israel's
    organisations (#725, see the docstring), each lemma once, the family names first.
    """
    out = {}
    for row in read_tsv(folder, 'family_names_ru.tsv'):
        if int(row[1]) < FAMILY_MIN_PEOPLE and int(row[2]) < FAMILY_MIN_TOP or not RUSSIAN_NAME.match(row[0]):
            continue
        forms = name_forms(morph, row[0], 'Surn') or surname_forms(row[0])
        if forms:
            out[row[0]] = ('a family name of %s people, the best known in %s Wikipedias' % (row[1], row[2]), forms)
    for word, (links, sex) in character_words(lang, folder).items():
        how = '-' if word[-1] in 'оеёиуэюы' else 'f' if word[-1] in 'ая' else 'm' if sex == 'm' and word[-1] != 'ы' else None
        forms = name_forms(morph, word, 'Name') or word.endswith(('ов', 'ев')) and surname_forms(word) \
            or declined(word, how) or [(word.lower(), frozenset({'nomn'}))]
        out.setdefault(word, ('a character in %d Wikipedias' % links, forms))
    for word in HAND_CHARACTERS.get(lang, ()):
        out.setdefault(word, ('hand list HAND_CHARACTERS', declined(word, '-')))
    for row in read_tsv(folder, 'organisations_il.tsv'):
        for word in [row[3]]:  # the label only: the aliases have misspellings ("Кнесет", "Шаббак")
            if CHARACTER_WORD['ru'].match(word) and word.lower() not in PEOPLE_DENY[lang]:
                forms = declined(word, 'm') if word[-1] in CONSONANTS else declined(word, '-')
                out.setdefault(word, ('an organisation of Israel in %s Wikipedias' % row[1], forms))
    lemmas = []
    for lemma, (source, forms) in out.items():
        words = {}
        for word, grammemes in forms:
            words.setdefault(word, set()).update(grammemes & CASES)
        lemmas.append((lemma, source, words))
    return lemmas


def known_people(lang, folder, rank, entries, capital, lower, counts, spelling, misspelt=frozenset()):
    """
    The forms of the well-known family names, characters and organisations of Israel (#725, see the
    docstring), as given_names decides the first names: {word: (written form, mark)} to list, the words the
    dictionary lacks, to add to it, {word: proof} and the table's rows. More careful than the first names,
    since a family name is an ordinary word far more often ("Волков", "Белого"):
      - a form with an ordinary reading, in use or not, is sure only by its own capitals (NAME_MIN_USE,
        NAME_SHARE), and never one a rule above only offers ("морозу") or ru_RU has in lower case; else it is
        offered, and not one of the COMMON_RANK most frequent words;
      - a form of the dictionary whose name Tatoeba never writes with a capital is only offered (as "вагине");
      - a character's word with an ordinary reading is not taken at all ("Капитан"), nor any form of it when its
        nominative has one ("Железный"); an organisation's is offered ("Кнессет", which many write in lower case);
      - a name none of whose forms is counted gives way to any slip of SLIP_UNCOUNTED or more, and a name
        whose nominative is left out has no other form either, as the places.
    """
    import pymorphy3
    morph = pymorphy3.MorphAnalyzer()
    lemmas = known_lemmas(lang, folder, morph)
    first, readings = {}, {}
    for lemma, source, words in lemmas:
        for word in words:
            if word not in first:
                first[word] = (lemma, source, words)
                kind, reading = ordinary_reading(lang, word, rank, capital, lower, morph, set(words), counts, ('', {}))
                if not kind and spelling is not None and spelling.lookup(word):
                    kind, reading = 'offer', 'ru_RU has it in lower case'
                readings[word] = (kind, reading)
    anchors = {w: c for _, _, words in lemmas for w, c in words.items() if w in counts and not readings[w][0]}
    shares = case_shares(anchors, counts)
    scale = sum(counts.values()) / max(1, sum(capital.values()) + sum(lower.values()))
    common = {w: n for w, n in counts.items() if w in rank and not (w in entries and not entries[w][1])}
    near, letters = near_shares(lang), ''.join(KEY_ROWS.get(lang, ()))
    decided = {}
    for word, (lemma, source, words) in first.items():
        caps, low = capital[word], lower[word]
        kind, reading = readings[word]
        person = source.startswith('a family name')
        character = source.startswith('a character')
        hand = source.startswith('hand list')
        own = kind != 'offer' and caps >= NAME_MIN_USE and caps >= NAME_SHARE * (caps + low)
        mark, slip = '', ''
        if kind and not own or person and word in rank and not any(capital[w] for w in words):
            mark = '?'
        if word in entries:
            outcome = 'listed by another rule'
        elif word in misspelt:
            outcome = 'not taken: a known misspelling (misspell/)'
        elif word in LEXICON_DENY.get(lang, ()) or word in DENY.get(lang, ()):
            outcome = 'not taken: an ordinary word, checked by hand'
        elif character and (kind or readings[lemma.lower()][0]):
            outcome = 'not taken: an ordinary word too'
        elif mark and rank.get(word, COMMON_RANK) < COMMON_RANK:
            outcome = 'not listed: one of the %d most frequent words' % COMMON_RANK
        else:
            outcome = 'offered' if mark else 'name, by hand' if hand else 'name'
            measure = None if word in rank or hand else \
                slip_measure(word, words, anchors, shares, common, near, letters, counts, capital, scale)
            if word in NEAR_SLIPS.get(lang, ()):
                outcome = 'left out: a slip of "%s" is one near key from it (NEAR_SLIPS)' % NEAR_SLIPS[lang][word]
            elif measure:
                by, slips, meant = measure
                slip = '%s %.1f / %.1f' % (by, slips, meant)
                if slips >= SLIP_CLEAR * meant:
                    outcome = 'left out: a slip of "%s" more often than meant' % by
                elif slips >= SLIP_UNCOUNTED and not any(w in anchors or capital[w] for w in words):
                    outcome = 'left out: a slip of "%s" types it, and no form of the name is counted' % by
                elif slips >= SLIP_NAMED * meant:
                    outcome += ', a slip close'
        decided[word] = [word[:1].upper() + word[1:], caps, low, reading, slip, mark, outcome, lemma]
    left = {d[7] for w, d in decided.items() if w == d[7].lower() and d[6].startswith('left out')}
    listed, added, proof, table = {}, set(), {}, []
    for word, d in decided.items():
        if d[7] in left and d[6].startswith(('name', 'offered')) and word not in rank:
            d[6] = 'left out: its nominative "%s" is' % d[7]
        written, caps, low, reading, slip, mark, outcome, lemma = d
        kept = outcome.startswith(('name', 'offered'))
        table.append((written, caps, low, reading or '-', slip or '-', (mark or 'sure') if kept else '-', outcome, lemma))
        if not kept:
            continue
        listed[word] = (written, mark)
        if word not in rank:
            added.add(word)
        if not mark:
            source, numbers = first[word][1], 'counts: %d with a capital, %d in lower case' % (caps, low)
            proof[word] = '%s; also %s' % (numbers, reading) if reading else \
                source + ', ' + numbers if source.startswith('hand list') else \
                'OpenCorpora: no reading but a name; Wikidata: %s, %s' % (source, numbers)
    for written, lemma in ((w, forms[0]) for forms in HAND_WRITTEN.get(lang, ()) for w in forms):
        key = written.lower()
        listed[key] = (written, '')
        if key not in rank:
            added.add(key)
        proof[key] = 'hand list HAND_WRITTEN'
        table.append((written, capital[key], lower[key], '-', '-', 'sure', 'name, by hand', lemma))
    return listed, added, proof, table


def english_people(folder, rank, entries, capital, lower, spelling, pairs, misspelt=frozenset()):
    """
    The English first names of EN_GIVEN_MIN_PEOPLE people or more and the words of the characters' names
    (#725, see the docstring), as english_places decides the towns, but one that is an ordinary word too
    ("will", "hazel") is left as it is: the names of the hand list AMBIGUOUS_NAMES are the ones offered.
    """
    common = {w for w, r in rank.items() if r < SLIP_RANK and not (w in entries and not entries[w][1])}
    near = near_keys('en')
    listed, added, proof, table = {}, set(), {}, []
    names = [(row[0], 'a first name of %s people' % row[1]) for row in read_tsv(folder, 'given_names_en.tsv')
             if int(row[1]) >= EN_GIVEN_MIN_PEOPLE]
    names += [(w, 'a character in %d Wikipedias' % links) for w, (links, _) in sorted(character_words('en', folder).items())]
    seen = set()
    for written, source in names:
        key = written.lower()
        if key in seen:
            continue
        seen.add(key)
        caps, low = capital[key], lower[key]
        short = len(key) < LEXICON_MIN_LENGTH and (len(key) < LEXICON_MIN_LENGTH - 1 or caps < MIN_CAPITAL_SHORT)
        if key in entries:
            outcome = 'listed by another rule'
        elif key in misspelt or key in LEXICON_DENY['en'] or key in PEOPLE_DENY['en']:
            outcome = 'not taken: checked by hand'
        elif short:
            outcome = 'not taken: short, and too few capitals in the sentences'
        elif (spelling is not None and spelling.lookup(key)) or low > LEXICON_LOWER_SHARE * (caps + low) \
                or offer_only('en', key, rank, capital, lower):
            outcome = 'not listed: an ordinary word too'
        elif key in rank:
            outcome = 'name'
            proof[key] = 'en_US: no lower-case word; Wikidata: %s, counts: %d with a capital, %d in lower case' % (source, caps, low)
        else:
            slip = one_slip(written, 'en', common, pairs, near)
            outcome = 'not taken: ' + slip if slip else 'name, added'
            if not slip:
                added.add(key)
        if outcome.startswith('name'):
            listed[key] = (written, '')
        table.append((written, source, caps, low, outcome))
    return listed, added, proof, table


def write_people(lang, table):
    """Writes OUT_DIR/people_<lang>.txt (#725): every form known_people (ru) or english_people (en) looked at."""
    lines = ['# Every form of the well-known family names, the characters and the other names of #725 looked at, and what',
             '# became of it. Written by tools/make_proper_nouns.py; read by PeopleNamesTest. Columns: '
             + ('form, source, Tatoeba with a capital, in lower case, outcome.' if lang == 'en' else
                'as first_names_ru.txt.')]
    lines += ['\t'.join(str(c) for c in row) for row in sorted(table, key=lambda r: (r[0].lower(), r[0]))]
    os.makedirs(OUT_DIR, exist_ok=True)
    write_lines(os.path.join(OUT_DIR, 'people_%s.txt' % lang), lines)


def write_places(lang, table):
    """
    Writes OUT_DIR/places_<lang>.txt (#731): every form of every place, with the numbers that decide it,
    as first_names_<lang>.txt does, and the words of PLACE_WORDS ("word added").
    """
    lines = ['# Every form of every place, the places not taken and the words of places (#731), with the numbers',
             '# that decide each. Written by tools/make_proper_nouns.py; read by PlacesTest. Columns: form, Tatoeba',
             '# with a capital, in lower case (inside sentences), the ordinary reading, the slip measure ("word',
             '# slips / meant"), the mark ("sure": put in by itself; "?": only offered), what became of it, and the',
             '# place (or word) it is a form of.']
    lines += ['\t'.join(str(c) for c in row) for row in sorted(table, key=lambda r: (r[0].lower(), r[0]))]
    os.makedirs(OUT_DIR, exist_ok=True)
    write_lines(os.path.join(OUT_DIR, 'places_%s.txt' % lang), lines)


def write_english_places(table):
    """Writes OUT_DIR/places_en.txt (#748): every word of Israel's towns looked at, and what became of it."""
    lines = ['# Every English word of the towns of Israel #748 looked at, and what became of it. Written by',
             '# tools/make_proper_nouns.py; read by EnglishPlacesTest. Columns: written form, group (israel: a town',
             '# of Israel of %d people or more, or of the hand list; israel-small), people, sitelinks, the label,'
             % ISRAEL_SURE_POP,
             '# Tatoeba with a capital, in lower case (inside sentences), the outcome.']
    lines += ['\t'.join(str(c) for c in row) for row in sorted(table, key=lambda r: (r[1], r[0].lower()))]
    os.makedirs(OUT_DIR, exist_ok=True)
    write_lines(os.path.join(OUT_DIR, 'places_en.txt'), lines)


def write_dictionary_names(dictionary, added, words=()):
    """
    [dictionary] with [added] after its WIKIDATA_MARKER line, and the ordinary [words] of places after its
    PLACE_WORDS_MARKER line (#731), which end it (made anew).
    """
    with open(dictionary, encoding='utf-8') as f:
        lines = f.read().split('\n')
    start = next((i for i, l in enumerate(lines) if l.startswith((MARKER_START, PLACE_WORDS_START))), None)
    if start is not None:
        lines = lines[:start]
    while lines and not lines[-1]:
        lines.pop()
    if added:
        lines += [WIKIDATA_MARKER] + ['%s\t%d' % (w, WIKIDATA_COUNT) for w in sorted(added)]
    if words:
        lines += [PLACE_WORDS_MARKER] + ['%s\t%d' % (w, WIKIDATA_COUNT) for w in sorted(words)]
    with open(dictionary, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(lines) + '\n')


def main(lang, sentences, dictionary, out, hunspell=None, wikidata=None):
    if wikidata:
        check_snapshot(wikidata)
    rank = {}
    with open(dictionary, encoding='utf-8') as f:
        for i, line in enumerate(f):
            if line.startswith((MARKER_START, PLACE_WORDS_START)):
                break  # the words this script added before (see the docstring)
            rank.setdefault(line.split('\t', 1)[0].strip(), i)
    # The app takes a known misspelling ("ухты", of "ух ты") out of the dictionary: it is no name either.
    misspell = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(dictionary))), 'misspell', os.path.basename(dictionary))
    misspelt = set()
    if os.path.isfile(misspell):
        with open(misspell, encoding='utf-8') as f:
            for line in f:
                wrong = line.split('#', 1)[0].split('\t', 1)[0].strip()
                rank.pop(wrong, None)
                misspelt.add(wrong)
    capital, lower, forms = count(sentences)
    deny = DENY.get(lang, set())
    names, offers = [], []
    for key, caps in capital.items():
        if key not in rank or key in deny:
            continue
        share = caps / (caps + lower[key])
        form = forms[key].most_common(1)[0][0]
        least = MIN_CAPITAL_ONE_LETTER if len(key) == 1 else MIN_CAPITAL
        if share >= SHARE and caps >= least and not offer_only(lang, key, rank, capital, lower):
            names.append(form)
        elif share >= SHARE and caps >= least and len(key) > 1:
            offers.append(form)  # a name by the counts, but an ordinary word as well
        elif share >= OFFER_SHARE and caps >= OFFER_MIN_CAPITAL and rank[key] >= OFFER_MIN_RANK and len(key) > 1:
            offers.append(form)
    listed = {n.lower() for n in names + offers}
    # Why each name is put in by itself, for the proofs written with the Wikidata brands (#678 review).
    proof = {n.lower(): 'counts: %d with a capital, %d in lower case' % (capital[n.lower()], lower[n.lower()]) for n in names}
    for extra in sorted(EXTRA_NAMES.get(lang, ())):
        if extra.lower() not in rank:
            print('warning: %s: EXTRA_NAMES "%s" left out: not in the dictionary' % (lang, extra), file=sys.stderr)
        elif extra.lower() in listed:
            print('note: %s: EXTRA_NAMES "%s" is in the counted list already' % (lang, extra), file=sys.stderr)
        else:
            names.append(extra)
            proof[extra.lower()] = 'hand list EXTRA_NAMES'
    # The written form and mark of every entry, by its lower case ("" for a name, "?" for an offer).
    entries = {n.lower(): (n, '') for n in names}
    entries.update({o.lower(): (o, '?') for o in offers})
    counted = len(entries)
    deny = LEXICON_DENY.get(lang, set()) | DENY.get(lang, set())
    family, places, surnames, lemmas = {}, set(), set(), {}
    # Russian: a spelling dictionary that has the word in lower case knows an ordinary word ("калиф").
    spelling = None
    if lang == 'ru' and hunspell:
        from spylls.hunspell import Dictionary
        spelling = Dictionary.from_files(hunspell)
    # Wikidata's family names (#678): the lemmas it has, and those this run asks about.
    family_names = {row[0].lower() for row in read_tsv(wikidata, 'surnames_ru.tsv')} if wikidata and lang == 'ru' else set()
    candidates = set()
    for key, form in sorted(lexicon_names(lang, rank, hunspell, family, places, surnames, lemmas).items()):
        caps, low = capital[key], lower[key]
        short = len(key) == LEXICON_MIN_LENGTH - 1 and caps >= MIN_CAPITAL_SHORT
        if key in entries or key in deny or '-' in key or (len(key) < LEXICON_MIN_LENGTH and not short):
            continue
        if low > LEXICON_LOWER_SHARE * (caps + low) or offer_only(lang, key, rank, capital, lower):
            continue
        # A place, an organisation or a trade mark is left out when the sentences write another of its
        # forms in lower case: OpenCorpora tags a few ordinary nouns so ("минивэн" as a place).
        forms_of = family.get(key, (key,))
        family_caps, family_low = sum(capital[f] for f in forms_of), sum(lower[f] for f in forms_of)
        if key in places and family_low > LEXICON_LOWER_SHARE * (family_caps + family_low):
            continue
        # A surname alone needs a capital in the sentences, in some form: "вагине" is a form of the
        # surname Вагин for OpenCorpora, which lacks the ordinary noun (so does ru_RU). When Wikidata
        # has it as a family name (#678) it is only offered: the sentences cannot tell it from a word.
        wikidata_surname = False
        if key in surnames and not family_caps:
            candidates.update(lemmas.get(key, ()))
            if not lemmas.get(key, set()) & family_names:
                continue
            wikidata_surname = True
        mark = '?' if wikidata_surname or (spelling is not None and spelling.lookup(key)) else ''
        if mark and rank[key] < OFFER_MIN_RANK:
            continue  # never offered for one of the most frequent words
        entries[key] = (forms[key].most_common(1)[0][0] if caps else form, mark)
        proof[key] = '%s, counts: %d with a capital, %d in lower case' % (
            'OpenCorpora: a name in every reading' if lang == 'ru' else 'en_US: only with a capital', caps, low)
    for name in sorted(NAMES_OVER_RARE_WORDS.get(lang, ())):
        if name.lower() in rank:
            entries[name.lower()] = (name, '')  # checked by hand: a name, whatever the dictionaries say
            proof[name.lower()] = 'hand list NAMES_OVER_RARE_WORDS'
    from_lexicon = len(entries) - counted
    for form, mark in sorted(ambiguous_names(lang).items()):
        key = form.lower()
        if key not in rank or (key in entries and entries[key][1] == ''):
            continue
        # One of the most frequent words ("mark", "любовь") is never offered: put in after a cue only.
        entries[key] = (form, ('?' if rank[key] >= OFFER_MIN_RANK else '!') + mark)
    added = set()
    capital_only = {}
    if wikidata:
        if lang == 'ru':
            write_candidates(wikidata, sorted(c[:1].upper() + c[1:] for c in candidates))
        if lang == 'en' and hunspell:
            from spylls.hunspell import Dictionary
            spelling = Dictionary.from_files(hunspell)
        listed, added = wikidata_brands(lang, wikidata, rank, entries, capital, lower, spelling, read_pairs(dictionary))
        entries.update(listed)
        # First names and sure places (#725), after the brands: a brand of the same spelling is listed once.
        given, given_added, given_notes, given_proof, table = given_names(
            lang, wikidata, rank, entries, capital, lower, counted_words(dictionary))
        for note in given_notes:
            print('note: %s: %s' % (lang, note), file=sys.stderr)
        entries.update(given)
        added |= given_added
        # The places (#731), after the first names: a place that is a first name too ("Мира") is listed once.
        place, place_added, place_notes, place_proof, place_table, words_added = place_names(
            lang, wikidata, rank, entries, capital, lower, counted_words(dictionary), misspelt)
        for note in place_notes:
            print('note: %s: %s' % (lang, note), file=sys.stderr)
        entries.update(place)
        added |= place_added
        if lang == 'en':
            # Israel's towns in English (#748), after the brands and names: a word listed already keeps its entry.
            towns, towns_added, towns_proof, towns_table = english_places(
                wikidata, rank, entries, capital, lower, spelling, read_pairs(dictionary), misspelt)
            entries.update(towns)
            added |= towns_added
            place_proof.update(towns_proof)
            write_english_places(towns_table)
            print('en: %d words of the towns of Israel listed (%d offered only), %d of them added to the dictionary'
                  % (len(towns), sum(1 for _, m in towns.values() if m), len(towns_added)))
        # The well-known family names, characters and the rest of #725, last: whatever another rule lists keeps its entry.
        people_table = []
        if lang in ('ru', 'en'):
            if lang == 'ru':
                people, people_added, people_proof, people_table = known_people(
                    lang, wikidata, rank, entries, capital, lower, counted_words(dictionary), spelling, misspelt)
            else:
                people, people_added, people_proof, people_table = english_people(
                    wikidata, rank, entries, capital, lower, spelling, read_pairs(dictionary), misspelt)
            entries.update(people)
            added |= people_added
            place_proof.update(people_proof)
            write_people(lang, people_table)
            print('%s: %d forms of family names and characters (%d offered only), %d of them added to the dictionary'
                  % (lang, len(people), sum(1 for _, m in people.values() if m), len(people_added)))
        # The first names and places whose proof is written: the words of the list, and the ordinary words too.
        plain = ('OpenCorpora: a name in every reading', 'hand list HAND_NAMES', 'hand list SURE_NAMES',
                 'hand list HAND_DECLINED', 'OpenCorpora: a place in every reading', 'OpenCorpora: no reading of it',
                 'hand list HAND_PLACES', 'OpenCorpora: no reading but a name')
        given_proof.update(place_proof)
        first_names = {k for k, why in given_proof.items() if k in rank or not why.startswith(plain)}
        proof.update(given_proof)
        capital_only, unmarked = slip_names(
            lang, table + place_table + (people_table if lang == 'ru' else []), counted_words(dictionary), rank, capital, lower)
        if lang == 'ru':
            write_first_names(lang, with_unmarked(table, unmarked))
            write_places(lang, with_unmarked(place_table, unmarked))
        print('%s: %d forms of first names and sure names (%d offered only), %d of them added to the dictionary'
              % (lang, len(given), sum(1 for _, m in given.values() if m), len(given_added)))
        print('%s: %d forms of places (%d offered only), %d of them added to the dictionary; %d words of places added'
              % (lang, len(place), sum(1 for _, m in place.values() if m), len(place_added), len(words_added)))
        print('%s: %d from Wikidata (%d of them surnames), %d added to the dictionary'
              % (lang, len(listed) + sum(1 for k in lemmas if k in entries and lemmas[k] & family_names),
                 sum(1 for k in lemmas if k in entries and lemmas[k] & family_names), len(added)))
    for brand in BRANDS.get(lang, ()):
        form, _, mark = brand.partition(' ')
        if form.lower() not in rank and form.lower() not in added:
            if not wikidata:
                print('note: %s: BRANDS "%s" left out: not in the dictionary' % (lang, form), file=sys.stderr)
                continue
            added.add(form.lower())  # checked by hand: the dictionary gets it with the Wikidata brands (#678)
        if mark and rank.get(form.lower(), OFFER_MIN_RANK) < OFFER_MIN_RANK:
            continue  # never offered for one of the most frequent words ("word" is not "Word")
        # The counts' " ?" stays: Tatoeba writes "google" and "фейсбук" in lower case too ("google it").
        entries[form.lower()] = (form, entries.get(form.lower(), ('', mark))[1] or mark)
        if not entries[form.lower()][1]:
            proof.setdefault(form.lower(), 'hand list BRANDS')  # a sure name of the hand list, not a " ?" one
    if wikidata:
        write_proofs(lang, wikidata, entries, rank, proof, first_names)
    # The names left out as slips (#743): no word of the dictionary or of the list, a name only for a
    # capital typed by hand ("Юля ^").
    capital_only = {k: f for k, f in capital_only.items() if k not in entries and k not in rank and k not in misspelt}
    lines = sorted([form + (' ' + mark if mark else '') for form, mark in entries.values()] +
                   [form + ' ' + CAPITAL_ONLY_MARK for form in capital_only.values()], key=lambda s: (s.lower(), s))
    with open(out, 'w', encoding='utf-8', newline='\n') as f:
        f.write('# Proper nouns of "%s" and how they are written (#370, #643; see engine/ProperNouns.kt).\n' % lang)
        f.write('# Generated by tools/make_proper_nouns.py from Tatoeba sentences (CC BY 2.0 FR, https://tatoeba.org/)')
        f.write({'ru': ' and OpenCorpora (CC BY-SA 3.0, https://opencorpora.org/)',
                 'en': ' and the Hunspell dictionary en_US (SCOWL, http://wordlist.aspell.net/)'}.get(lang, ''))
        f.write(', with brands and family names from Wikidata (CC0, https://www.wikidata.org/).\n' if wikidata else '.\n')
        f.write('# A form followed by " ?" is also an ordinary word: only offered, never put in by itself;\n')
        f.write('# "?f", "?m", "?d", "?o", "?p": a person\'s name, put in after a word of the "@name-after" lines;\n')
        f.write('# " !" instead of " ?": a very frequent word, put in after such a word and never offered otherwise.\n')
        if capital_only:
            f.write('# " ^": a name a slip of a frequent word types more often than it is meant, no word of the\n')
            f.write('# dictionary: kept only where the user typed its capital by hand inside a sentence (#743).\n')
        for line in lines:
            f.write(line + '\n')
        for cls, words in CUES.get(lang, {}).items():
            f.write('@name-after %s %s\n' % (cls, ' '.join(words)))
    if wikidata:
        write_dictionary_names(dictionary, added, words_added)
        print('%s: %d brands added to the dictionary in all (Wikidata and BRANDS)' % (lang, len(added)))
    offered = sum(1 for _, mark in entries.values() if mark)
    print('%s: %d names (%d from the second source), %d offered only' % (lang, len(entries) - offered, from_lexicon, offered))
    print('%s: %d names kept only for a capital typed by hand (" %s")' % (lang, len(capital_only), CAPITAL_ONLY_MARK))


# Hebrew (#748): see the docstring.
HE_MARKER = ('#generated places and names (Wikidata, CC0; the hand lists), added by tools/make_proper_nouns.py (#748), '
             'not counted in the corpus; the counts above 1: tools/make_he_towns.py (#764), run after it')
HE_MARKER_START = '#generated places and names'
HE_PAIRS_MARKER = ('#generated pairs of the words of the names of Israel\'s towns (Wikidata, CC0), added by '
                   'tools/make_proper_nouns.py (#748), not counted in the corpus')
HE_PAIRS_MARKER_START = '#generated pairs'
# The count of a pair added: below every corpus pair (they are kept from two uses on), so it never ties with
# one for a place on the strip ("כפר גדול", "פתח קופסת" and "נס מכאן" have 2; #748 review).
HE_PAIR_COUNT = 1
HE_LETTERS = re.compile(r'^[א-ת]+$')
# How a label splits into words: spaces, hyphens and the maqaf ("מודיעין־מכבים־רעות").
HE_WORD_SPLIT = re.compile(r'[ \-־]+')
# Labels of the snapshot that are no place to type: districts, subdistricts, councils, a church province, a region.
HE_NOT_A_PLACE = re.compile(r'^(נפת|מחוז|מועצה|הארכיאפרכיה|גוש) ')
# A word this long or longer is taken; a shorter one is a slip of too many words.
HE_MIN_LENGTH = 3
# The stem an attached prefix leaves for a word to be known already (AttachedPrefixes.MIN_STEM).
HE_MIN_STEM = 3
# Towns checked by hand, from the issue: sure, whatever the slip rule says.
HE_HAND_PLACES = ['לוד', 'ערד', 'צפת', 'עכו', 'רהט']
# Places outside Israel checked by hand against their frequent neighbours (#764): sure. The snapshot has the first
# seven only as a part of a longer label ("ים טסמן", "הרי זגרוס"); the letter that "אסמרה" and "תמזה" have more than
# "אמרה" and "מזה" is on no key beside the letters around it, so they are no likely slip of them.
HE_HAND_WORLD = ['אבחזיה', 'זגרוס', 'טנגניקה', 'טסמן', 'יקוטיה', 'קנריה', 'קרבאך', 'אסמרה', 'תמזה']
# Names checked by hand, from the issue: sure.
HE_HAND_NAMES = ['אורית', 'רונית', 'אפרת', 'דהן', 'אגבריה', 'סעדה']
# Common names of the issue's check list the dictionary lacks: taken unless one slip from a frequent word.
HE_NAMES = ['ראניה', 'דסטה', 'טדסה', 'ברהנו', 'מלקמו', 'אדיסו', 'וורקו']
# The people of Israel in Wikidata a first name needs (given_names_he.tsv, #725): then as HE_NAMES.
HE_GIVEN_MIN_PEOPLE = 10
# One letter more is a slip only of one of this many most frequent words ("דאקה" of "דקה", a minute): an extra
# letter typed by mistake is much rarer than a wrong key (#748 review).
HE_EXTRA_LETTER_RANK = 1000
# Words left out by hand, with the reason: none so far (the slip rule leaves out the others).
HE_DENY = {}


def he_group(row):
    """The group of a place: Israel's towns by size, the countries, the others."""
    kinds = row[1].split(',')
    if 'in:Q801' in kinds and 'Q6256' not in kinds:
        return 'israel' if int(row[2]) >= ISRAEL_SURE_POP else 'israel-small'
    return 'country' if 'Q6256' in kinds or 'Q3624078' in kinds else 'world'


def he_words(label, rank):
    """
    The words of a Hebrew [label]; a word after the first that starts with "ו" (and) without it, when
    HE_MIN_LENGTH letters or more remain and the word with it is no word of the dictionary [rank]:
    "יהודה ושומרון", "בוסניה והרצגובינה" (#748 review).
    """
    words = HE_WORD_SPLIT.split(label)
    return [w[1:] if i and w.startswith('ו') and len(w) - 1 >= HE_MIN_LENGTH and w not in rank else w
            for i, w in enumerate(words)]


def one_letter_more(word, common):
    """
    How [word] is a frequent word ([common]) with one letter more anywhere ("דאקה" of "דקה", a minute),
    or None: one_slip counts a doubled letter only (#748 review).
    """
    for i in range(len(word)):
        shorter = word[:i] + word[i + 1:]
        if shorter in common:
            return 'one letter more than "%s"' % shorter
    return None


def he_prefixes(dictionary):
    """The attached prefixes of the Hebrew language pack (wordPrefixes of langpacks/he/manifest.json)."""
    import json
    path = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(dictionary))), 'langpacks', 'he', 'manifest.json')
    with open(path, encoding='utf-8') as f:
        return json.load(f)['rules']['wordPrefixes']


def read_block_free(path, start):
    """The lines of [path] before its first line starting with [start] (the block this script writes), blank ends dropped."""
    with open(path, encoding='utf-8') as f:
        lines = f.read().split('\n')
    cut = next((i for i, l in enumerate(lines) if l.startswith(start)), None)
    if cut is not None:
        lines = lines[:cut]
    while lines and not lines[-1]:
        lines.pop()
    return lines


def write_block(path, start, marker, rows):
    """[path] with [rows] after the [marker] line at its end (the block of an earlier run replaced)."""
    lines = read_block_free(path, start)
    if rows:
        lines += [marker] + rows
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(lines) + '\n')


def hebrew_given_names(folder):
    """The first names of HE_GIVEN_MIN_PEOPLE people of Israel or more (given_names_he.tsv, #725), most people first."""
    return [row[0] for row in read_tsv(folder, 'given_names_he.tsv') if int(row[1]) >= HE_GIVEN_MIN_PEOPLE]


def hebrew(dictionary, folder):
    """
    The Hebrew places and names (#748): see the docstring. Writes the block of dict/he.txt, the block of
    he.bigrams.txt and OUT_DIR/places_he.txt.
    """
    check_snapshot(folder)
    rank = {}
    for line in read_block_free(dictionary, HE_MARKER_START):
        if line and not line.startswith('#'):
            rank.setdefault(line.split('\t', 1)[0].strip(), len(rank))
    prefixes = he_prefixes(dictionary)
    common = {w for w, r in rank.items() if r < SLIP_RANK}
    extra_common = {w for w, r in rank.items() if r < HE_EXTRA_LETTER_RANK}
    near = near_keys('he')

    def known(word, added=()):
        return word in rank or word in added or any(
            word.startswith(p) and len(word) - len(p) >= HE_MIN_STEM and (word[len(p):] in rank or word[len(p):] in added)
            for p in prefixes)

    table, taken, seen = [], {}, set()

    def consider(word, group, pop, links, label, sure, why_sure):
        if word in seen:
            return
        seen.add(word)
        if not HE_LETTERS.match(word):
            outcome = 'not taken: a word with a geresh (#761)'
        elif len(word) < HE_MIN_LENGTH:
            outcome = 'not taken: fewer than %d letters' % HE_MIN_LENGTH
        elif known(word):
            outcome = 'not taken: known already'
        elif word in HE_DENY:
            outcome = 'not taken: ' + HE_DENY[word]
        elif sure:
            outcome = 'sure: ' + why_sure
        else:
            slip = one_slip(word, 'he', common, set(), near) or (
                one_letter_more(word, extra_common) if group == 'world' else None)
            outcome = 'not taken: ' + slip if slip else 'taken'
        if outcome.startswith(('sure', 'taken')):
            taken[word] = outcome
        table.append((word, group, pop, links, label, outcome))

    for name in HE_HAND_NAMES:
        consider(name, 'name', 0, 0, name, True, 'the hand list of names')
    for town in HE_HAND_PLACES:
        consider(town, 'israel', 0, 0, town, True, 'the hand list of towns')
    for place in HE_HAND_WORLD:
        consider(place, 'world', 0, 0, place, True, 'the hand list of places')
    pair_labels, parts = [], []
    places = read_tsv(folder, 'places.tsv')
    for row in sorted(places, key=lambda r: (-int(r[3]), r[0])):
        label = row[6].strip() if len(row) > 6 else ''
        if not label or HE_NOT_A_PLACE.match(label):
            continue
        group, pop, links = he_group(row), int(row[2]), int(row[3])
        if group == 'israel-small' and links < SETTLEMENT_MIN_LINKS or group == 'world' and links < WELL_KNOWN_LINKS:
            continue
        words = he_words(label, rank)
        glued = [(g, w) for g, w in zip(HE_WORD_SPLIT.split(label), words) if g != w]
        # A place outside Israel that is no country: names of one word only ("יהודה ושומרון": two, joined
        # by "ו"). A part of a foreign name of several words ("סיודאד", "סנקט") is written by nobody alone
        # (#748 review).
        if group == 'world' and len(words) > 1 + len(glued):
            parts += [(word, group, pop, links, label) for word in words]
            continue
        for g, w in glued:
            print('note: he: "%s" taken as "%s" (%s)' % (g, w, label), file=sys.stderr)
        if group == 'israel' and len(words) > 1:
            pair_labels.append(words)
        for word in words:
            consider(word, group, pop, links, label, group in ('israel', 'country'),
                     'a town of Israel of %d people or more' % ISRAEL_SURE_POP if group == 'israel' else 'a country')
    for name in HE_NAMES + hebrew_given_names(folder):
        consider(name, 'name', 0, 0, name, False, '')
    for word, group, pop, links, label in parts:  # a row for each part that is no name of its own (#764)
        if word not in seen:
            seen.add(word)
            table.append((word, group, pop, links, label, 'not taken: a part of a name of several words'))

    pairs_path = dictionary[:-len('.txt')] + '.bigrams.txt'
    had = {line.split('\t', 1)[0] for line in read_block_free(pairs_path, HE_PAIRS_MARKER_START)}
    pairs = []
    for words in pair_labels:
        for a, b in zip(words, words[1:]):
            pair = '%s %s' % (a, b)
            # Each part known as the keyboard knows it: "השרון" of "הוד השרון" by its prefix (#748 review).
            if known(a, taken) and known(b, taken) and pair not in had and pair not in pairs:
                pairs.append(pair)
    write_block(dictionary, HE_MARKER_START, HE_MARKER, ['%s\t%d' % (w, WIKIDATA_COUNT) for w in sorted(taken)])
    write_block(pairs_path, HE_PAIRS_MARKER_START, HE_PAIRS_MARKER, ['%s\t%d' % (p, HE_PAIR_COUNT) for p in sorted(pairs)])
    lines = ['# Every Hebrew word of the places and names #748 looked at, and what became of it. Written by',
             '# tools/make_proper_nouns.py; read by HebrewPlacesTest. Columns: word, group (israel: a town of Israel of',
             '# %d people or more; israel-small; country; world; name), people, sitelinks, the label, the outcome.'
             % ISRAEL_SURE_POP]
    lines += ['\t'.join(str(c) for c in row) for row in sorted(table, key=lambda r: (r[1], r[0]))]
    os.makedirs(OUT_DIR, exist_ok=True)
    write_lines(os.path.join(OUT_DIR, 'places_he.txt'), lines)
    by = Counter((row[1], row[5].split(':')[0]) for row in table)
    for (group, outcome), n in sorted(by.items()):
        print('he: %s, %s: %d' % (group, outcome, n))
    print('he: %d words added to the dictionary, %d pairs to the word pairs' % (len(taken), len(pairs)))


def write_lines(path, lines):
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        for line in lines:
            f.write(line + '\n')


# What a run writes besides the lists: the surname candidates and the proofs (#678 review).
OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'make_proper_nouns_out')


def lf_bytes(path):
    """The bytes of [path] with LF line ends: a Windows checkout may give it CRLF."""
    with open(path, 'rb') as f:
        return f.read().replace(b'\r\n', b'\n')


def check_snapshot(folder):
    """Stops the run when a file of the pinned snapshot is not the one SNAPSHOT.txt records (see fetch.py)."""
    import hashlib
    for row in read_tsv(folder, 'SNAPSHOT.txt'):
        name, digest = row[0], row[1]
        path = os.path.join(folder, name)
        if not os.path.isfile(path) or hashlib.sha256(lf_bytes(path)).hexdigest() != digest:
            sys.exit('%s does not match SNAPSHOT.txt: check it out again, or refresh the snapshot with fetch.py' % path)


def write_candidates(folder, candidates):
    """
    Writes the surname lemmas this run asks Wikidata about to OUT_DIR, not into the pinned snapshot, and
    says so when they differ from the ones the snapshot asked about (fetch.py surnames asks again).
    """
    os.makedirs(OUT_DIR, exist_ok=True)
    path = os.path.join(OUT_DIR, 'surname_candidates_ru.txt')
    write_lines(path, ['# The lemmas of the surnames make_proper_nouns.py asks Wikidata about (#678); see fetch.py.']
                + candidates)
    pinned = os.path.join(folder, 'surname_candidates_ru.txt')
    if not os.path.isfile(pinned) or lf_bytes(pinned) != lf_bytes(path):
        print('note: ru: the surname candidates differ from the snapshot\'s: run tools/wikidata_names/fetch.py surnames',
              file=sys.stderr)


def write_first_names(lang, table):
    """
    Writes OUT_DIR/first_names_<lang>.txt (#725 review): every form of the first names and SURE_NAMES,
    with the Tatoeba counts inside sentences, the ordinary reading, the slip measure, the mark, what
    became of it ("listed by another rule": the counts or another source have it already) and its name;
    and every name not taken, with the reason ("not taken: ...").
    """
    lines = ['# Every form of the first names and sure names, and the names not taken (#725), with the numbers',
             '# that decide each. Last column: the name it is a form of. Written by',
             '# tools/make_proper_nouns.py; read by FirstNamesTest. Columns: form, Tatoeba with a capital, in',
             '# lower case (inside sentences), the ordinary reading, the slip measure ("word slips / meant":',
             '# how often slips of frequent words, the likeliest first, type it, and how often it is meant), the',
             '# mark ("sure": put in by itself; "?": only offered) and what became of it.']
    lines += ['\t'.join(str(c) for c in row) for row in sorted(table, key=lambda r: (r[0].lower(), r[0]))]
    os.makedirs(OUT_DIR, exist_ok=True)
    write_lines(os.path.join(OUT_DIR, 'first_names_%s.txt' % lang), lines)


def write_proofs(lang, folder, entries, rank, proof, first_names=()):
    """
    Writes OUT_DIR/proofs_<lang>.txt: every name put in by itself that is a word of the list and a
    spelling of the Wikidata snapshot, or a form of a first name [first_names] that is a word of the list
    or an ordinary word too, with what makes it a name (the counts, a name dictionary, or a sure name of
    a hand list). Wikidata alone never does: ProperNounsTest and FirstNamesTest check the list against it.
    """
    spellings = set()
    for row in read_tsv(folder, 'brands.tsv') + read_tsv(folder, 'brands_more.tsv'):
        spellings.update(c.lower() for c in [row[2], row[3]] + (row[4].split('|') if len(row) > 4 else []) if c)
    lines = ['# Names put in by themselves that are words of dict/%s.txt and spellings of the Wikidata' % lang,
             '# snapshot, or forms of first names that are words of it or ordinary words too, and their proof',
             '# (#678, #725). Written by tools/make_proper_nouns.py; read by ProperNounsTest and FirstNamesTest.']
    for key, (form, mark) in sorted(entries.items()):
        if mark:
            continue
        if key not in first_names and (key not in rank or key not in spellings):
            continue
        if key not in proof:
            print('warning: %s: "%s" is a name with no proof' % (lang, form), file=sys.stderr)
            continue
        lines.append('%s\t%s' % (form, proof[key]))
    os.makedirs(OUT_DIR, exist_ok=True)
    write_lines(os.path.join(OUT_DIR, 'proofs_%s.txt' % lang), lines)


if __name__ == '__main__':
    if len(sys.argv) == 4 and sys.argv[1] == 'he':
        sys.exit(hebrew(*sys.argv[2:]))
    if len(sys.argv) not in (5, 6, 7):
        sys.exit(__doc__)
    main(*sys.argv[1:])
