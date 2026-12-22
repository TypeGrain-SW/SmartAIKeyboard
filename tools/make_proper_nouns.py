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
"""
import bz2
import os
import re
import sys
from collections import Counter, defaultdict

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
    'ru': {'Юля', 'Юлю', 'Юле', 'Юлей', 'Катя', 'Вика', 'Вику', 'Вике', 'Викой'},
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


def lexicon_names(lang, rank, hunspell, family=None, places=None, surnames=None):
    """
    {word (lower case): written form} of the words the second source has only as names (see the
    docstring). For Russian, [family] (a dict, when given) gets each word's forms that are names alone,
    [places] (a set) the words none of whose readings is a person's name (OpenCorpora tags a few
    ordinary nouns as places: "минивэн"), and [surnames] those whose every reading is a surname (many
    surnames share forms with ordinary nouns OpenCorpora lacks: "Вагине").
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


def main(lang, sentences, dictionary, out, hunspell=None):
    rank = {}
    with open(dictionary, encoding='utf-8') as f:
        for i, line in enumerate(f):
            rank.setdefault(line.split('\t', 1)[0].strip(), i)
    # The app takes a known misspelling ("ухты", of "ух ты") out of the dictionary: it is no name either.
    misspell = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(dictionary))), 'misspell', os.path.basename(dictionary))
    if os.path.isfile(misspell):
        with open(misspell, encoding='utf-8') as f:
            for line in f:
                wrong = line.split('#', 1)[0].split('\t', 1)[0].strip()
                rank.pop(wrong, None)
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
    for extra in sorted(EXTRA_NAMES.get(lang, ())):
        if extra.lower() not in rank:
            print('warning: %s: EXTRA_NAMES "%s" left out: not in the dictionary' % (lang, extra), file=sys.stderr)
        elif extra.lower() in listed:
            print('note: %s: EXTRA_NAMES "%s" is in the counted list already' % (lang, extra), file=sys.stderr)
        else:
            names.append(extra)
    # The written form and mark of every entry, by its lower case ("" for a name, "?" for an offer).
    entries = {n.lower(): (n, '') for n in names}
    entries.update({o.lower(): (o, '?') for o in offers})
    counted = len(entries)
    deny = LEXICON_DENY.get(lang, set()) | DENY.get(lang, set())
    family, places, surnames = {}, set(), set()
    # Russian: a spelling dictionary that has the word in lower case knows an ordinary word ("калиф").
    spelling = None
    if lang == 'ru' and hunspell:
        from spylls.hunspell import Dictionary
        spelling = Dictionary.from_files(hunspell)
    for key, form in sorted(lexicon_names(lang, rank, hunspell, family, places, surnames).items()):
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
        # surname Вагин for OpenCorpora, which lacks the ordinary noun.
        if key in surnames and not family_caps:
            continue
        mark = '?' if spelling is not None and spelling.lookup(key) else ''
        if mark and rank[key] < OFFER_MIN_RANK:
            continue  # never offered for one of the most frequent words
        entries[key] = (forms[key].most_common(1)[0][0] if caps else form, mark)
    for name in sorted(NAMES_OVER_RARE_WORDS.get(lang, ())):
        if name.lower() in rank:
            entries[name.lower()] = (name, '')  # checked by hand: a name, whatever the dictionaries say
    from_lexicon = len(entries) - counted
    for form, mark in sorted(ambiguous_names(lang).items()):
        key = form.lower()
        if key not in rank or (key in entries and entries[key][1] == ''):
            continue
        # One of the most frequent words ("mark", "любовь") is never offered: put in after a cue only.
        entries[key] = (form, ('?' if rank[key] >= OFFER_MIN_RANK else '!') + mark)
    for brand in BRANDS.get(lang, ()):
        form, _, mark = brand.partition(' ')
        if form.lower() not in rank:
            print('note: %s: BRANDS "%s" left out: not in the dictionary' % (lang, form), file=sys.stderr)
            continue
        if mark and rank[form.lower()] < OFFER_MIN_RANK:
            continue  # never offered for one of the most frequent words ("word" is not "Word")
        # The counts' " ?" stays: Tatoeba writes "google" and "фейсбук" in lower case too ("google it").
        entries[form.lower()] = (form, entries.get(form.lower(), ('', mark))[1] or mark)
    lines = sorted((form + (' ' + mark if mark else '') for form, mark in entries.values()), key=lambda s: (s.lower(), s))
    with open(out, 'w', encoding='utf-8', newline='\n') as f:
        f.write('# Proper nouns of "%s" and how they are written (#370, #643; see engine/ProperNouns.kt).\n' % lang)
        f.write('# Generated by tools/make_proper_nouns.py from Tatoeba sentences (CC BY 2.0 FR, https://tatoeba.org/)')
        f.write({'ru': ' and OpenCorpora (CC BY-SA 3.0, https://opencorpora.org/).\n',
                 'en': ' and the Hunspell dictionary en_US (SCOWL, http://wordlist.aspell.net/).\n'}.get(lang, '.\n'))
        f.write('# A form followed by " ?" is also an ordinary word: only offered, never put in by itself;\n')
        f.write('# "?f", "?m", "?d", "?o", "?p": a person\'s name, put in after a word of the "@name-after" lines;\n')
        f.write('# " !" instead of " ?": a very frequent word, put in after such a word and never offered otherwise.\n')
        for line in lines:
            f.write(line + '\n')
        for cls, words in CUES.get(lang, {}).items():
            f.write('@name-after %s %s\n' % (cls, ' '.join(words)))
    offered = sum(1 for _, mark in entries.values() if mark)
    print('%s: %d names (%d from the second source), %d offered only' % (lang, len(entries) - offered, from_lexicon, offered))


if __name__ == '__main__':
    if len(sys.argv) not in (5, 6):
        sys.exit(__doc__)
    main(*sys.argv[1:])
