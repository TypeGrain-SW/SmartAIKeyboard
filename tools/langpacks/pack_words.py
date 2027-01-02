#!/usr/bin/env python3
"""
The words, names and short forms of a language pack, chosen from plain sentences (#989, part of #476). The pack builder runs it.

The mix. Tatoeba is small and close to how people write to each other, Wikipedia is large and formal. A word's
frequency is  weight * (its share of Tatoeba) + (1 - weight) * (its share of Wikipedia);  the weight was chosen on the
tuning part of Tatoeba (README.md). Names count by Wikipedia alone: Tatoeba has a handful of them in every tenth
sentence.

A sentence is left out of the count when MAX_FRAME others have the same FRAME words at its start or behind its first
two: the articles a bot wrote about every village ("Монтеро — муніципалітет у Франції, у регіоні ...").

What is left out, one rule after another (Cleaner.dropped keeps the reason, for a person to read):
  rare     seen too seldom: once in Tatoeba, or below MIN_COUNT or MIN_PAGES in Wikipedia (half of it in a small one)
  letter   a single letter that is no word of its own (a Korean sign is a syllable, not a letter)
  code     written in capitals nearly always: abbreviations, codes and Roman numbers (the common abbreviations go into
           abbrev.tsv, short_forms)
  foreign  a word that another language uses far more often, and Tatoeba does not have in this one
  accent   the same word without its accents, far rarer than with them ("tambien"); only of letters behind a long press,
           since nobody leaves out the dots of one that has its own key (Swedish "för" and "for"). In Turkish many do
           (make_pack.PLAIN_TYPED), and an English "I" for "İ" is such a word, too
  slip     one slip of the finger away from a word that is far more common (SLIP_RATIO), not in Tatoeba
  glued    two common words that follow each other often, without their space ("delos")
  name     a name that few articles have
  cut      a word past the pack's limit (make_pack.py --max-words)
"""
import collections
import hashlib
import glob
import math
import os
import re
import sys
import unicodedata
import zlib
from array import array

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_words  # noqa: E402
from read_text import FOREIGN, PART  # noqa: E402

WEIGHT = 0.7
MAX_WORDS = 150000
SCALE = 10 ** 9  # the counts of words.tsv add up to about this
MIN_COUNT, MIN_PAGES = 12, 5
SMALL_WIKI, SMALL_COUNT, SMALL_PAGES = 25 * 10 ** 6, 6, 3  # below so many words, a rare word is worth its place (README.md)
MIN_TATOEBA = 2
MIN_NAME_PAGES = 25
LETTER_SHARE = 1e-4
CODE_SHARE, CODE_INSIDE = 0.8, 0.4
NAME_SHARE, OFFER_SHARE = 0.97, 0.6
MIN_CAPITALS = 5
FOREIGN_RATIO, FOREIGN_MIN = 10, 20
# A word another language has too stays: (written small so often, beside words of the language so often), one is enough.
AT_HOME = ((0.9, 0.5), (0.5, 0.65), (0.3, 0.9))
ACCENT_RATIO, ACCENT_RATIO_KNOWN, ACCENT_RATIO_FORM = 40, 100, 110
SLIP_RATIO = {'swap': 2000, 'double': 2000, 'left out': 10000, 'extra': 10000, 'other': 50000}
SLIP_MIN_LENGTH = 5
# Words of their own that look like a slip of a much commoner one ("kokken" are cooks, "koken" is to cook), like one
# without its accents ("torok" is a throat, "török" a Turk), a word of another language (Danish "films", "allé") or
# an abbreviation (Bulgarian "нафта" is an oil, НАФТА a treaty).
# Found by reading dropped.tsv.
OWN_WORDS = {
    'az': {'arena', 'ban', 'bas', 'beli', 'cin', 'cinli', 'cip', 'data', 'facebook', 'fut', 'ha', 'hami', 'han', 'lama', 'malta', 'mir', 'mur',
           'nana', 'nur', 'pan', 'port', 'post', 'qus', 'set', 'seul', 'soma', 'sura', 'tala', 'tan', 'ton', 'tor'},
    'be': {'ангел', 'бланк', 'вір', 'горда', 'гром', 'губы', 'дружба', 'жар', 'кіт', 'куры', 'куча', 'лену', 'марта', 'муха', 'пане', 'правда', 'раджу',
           'раза', 'салата', 'тысяча', 'фея'},
    'bg': {'болт', 'господа', 'грани', 'едем', 'койот', 'кота', 'котето', 'кулак', 'курсор', 'луна', 'нафта', 'повлече', 'порой', 'смог',
           'токова', 'тома'},
    'ca': {'angles', 'ant', 'app', 'arena', 'as', 'bangladesh', 'bis', 'bonus', 'box', 'capita', 'cargo', 'comes', 'cover', 'elf', 'equador',
           'giro', 'gras', 'hub', 'islam', 'led', 'malta', 'match', 'metros', 'mono', 'mora', 'pack', 'pin', 'poli', 'post', 'pro', 'reality',
           'salve', 'serves', 'sheriff', 'sos', 'super', 'tendim', 'top', 'tronar', 'twist', 'uganda', 'ver', 'vos', 'western'},
    'cs': {'cela', 'diva', 'hodnoceni', 'narozeni', 'postaveni', 'potvrzeni', 'propojeni', 'rozbit', 'rozhodnuti', 'spojeni', 'statu',
           'tyrani', 'vedeni', 'vesel', 'vesla', 'vola'},
    'da': {'allé', 'aller', 'ask', 'aura', 'auto', 'bit', 'bolle', 'box', 'brandy', 'brude', 'bureau', 'camping', 'chili', 'corps', 'ego',
           'event', 'farm', 'films', 'folden', 'fonds', 'fort', 'franc', 'gamma', 'goal', 'gros', 'lage', 'legal', 'level', 'mag', 'manege',
           'mix', 'monitor', 'ordens', 'pan', 'pars', 'performance', 'pro', 'ranger', 'rare', 'sheriff', 'speed', 'sports', 'ton', 'trip',
           'truck', 'visa', 'web'},
    'cy': {'algeria', 'arena', 'cu', 'doctor', 'euro', 'fai', 'ffon', 'film', 'germania', 'gwbod', 'libia', 'lot', 'malta', 'metro', 'niger', 'po',
           'sais', 'somalia', 'studio', 'tan'},
    'de': {'beat', 'bit', 'client', 'corps', 'cover', 'cup', 'disposition', 'giro', 'holding', 'level', 'performance', 'set', 'soul', 'special',
           'track', 'uganda'},
    'et': {'alas', 'anni', 'ball', 'dollari', 'ella', 'facebook', 'farmer', 'fort', 'gala', 'golf', 'hein', 'homo', 'internet', 'kai', 'karate', 'king',
           'kreis', 'lang', 'liisa', 'link', 'loto', 'mai', 'major', 'mall', 'mono', 'no', 'online', 'paraguay', 'porti', 'post', 'press',
           'roma', 'rosa', 'salve', 'sepa', 'soon', 'super', 'tai', 'talent', 'tint', 'toll', 'tool', 'tuuli', 'uganda', 'uno', 'uruguay',
           'va', 'vint'},
    'eu': {'ai', 'albania', 'arabia', 'bangladesh', 'bar', 'brasil', 'bulgaria', 'egien', 'estonia', 'etiopia', 'facebook', 'instagram',
           'internet', 'irlanda', 'libano', 'libia', 'lituania', 'malta', 'mina', 'nigeria', 'norvegia', 'oi', 'pakistan', 'sala', 'siria',
           'somalia', 'ta', 'uganda', 'vietnam', 'zelanda', 'zifren'},
    'fi': {'armas', 'aura', 'avatar', 'baby', 'basso', 'bonus', 'disco', 'gamma', 'kaski', 'lila', 'madame', 'mela', 'mintun', 'nano', 'oboe',
           'pub', 'romania', 'ska', 'sola', 'soul', 'verso'},
    'ga': {'ait', 'art', 'bheann', 'ceanna', 'chead', 'cheanna', 'choir', 'con', 'fine', 'gcead', 'leamh', 'libia', 'lon', 'mionna', 'oir', 'olann',
           'rithe', 'siria'},
    'gl': {'acabara', 'alo', 'arena', 'bangladesh', 'bolo', 'campa', 'campas', 'caron', 'casal', 'celebre', 'compre', 'conten', 'debera',
           'deposito', 'esquecera', 'fabricas', 'fame', 'grau', 'guarda', 'led', 'libia', 'limite', 'malta', 'mas', 'maza', 'mazas', 'maña',
           'mañas', 'mel', 'mellorara', 'natura', 'padre', 'pe', 'premier', 'quilos', 'resolvera', 'sabias', 'somalia', 'ton', 'tour', 'uganda',
           'usaran', 'vera', 'vian', 'viso', 'viviran', 'xogara'},
    'hr': {'as', 'atelier', 'avatar', 'band', 'bas', 'beg', 'bis', 'bum', 'cargo', 'cest', 'chat', 'cista', 'ciste', 'citati', 'data', 'drum',
           'editor', 'fest', 'grijesi', 'han', 'hektar', 'hindu', 'jam', 'jet', 'joga', 'kazete', 'kokos', 'kolac', 'lanterna', 'limit', 'link',
           'major', 'medium', 'medo', 'mil', 'mirise', 'mladica', 'moneta', 'muza', 'napisi', 'oci', 'ocima', 'odjeci', 'orden', 'ordena',
           'performance', 'pero', 'posto', 'postu', 'pot', 'pro', 'proteze', 'pub', 'rima', 'ring', 'rum', 'salama', 'sef', 'sefa', 'siri',
           'strasno', 'sume', 'sumo', 'sure', 'via', 'viola', 'vir', 'visak', 'vodka', 'zebra', 'zelja', 'znaci', 'zvuci'},
    'hu': {'agyak', 'agyra', 'anyanyelvet', 'aranyban', 'bejelentettek', 'elhalasztottak', 'felni', 'hattal', 'karos', 'kimutattak',
           'mezon', 'omlik', 'peremen', 'rajon', 'termes', 'tettel', 'torok', 'utalja'},
    'hy': {'ապրվում', 'կարմրի', 'կորող', 'սիրվում'},
    'is': {'app', 'ara', 'atti', 'ball', 'banana', 'bati', 'byr', 'fat', 'fell', 'gong', 'goða', 'goðar', 'goðum', 'grand', 'gripa', 'grund', 'hatta',
           'holl', 'internet', 'lek', 'logum', 'mala', 'pall', 'peru', 'port', 'rifa', 'roð', 'sinu', 'siðar', 'skola', 'skornir', 'sport', 'stoð',
           'stoðin', 'þora'},
    'ka': {'კითხვაა', 'მერსი'},
    'lt': {'angelo', 'damos', 'doleriu', 'fraze', 'gyvate', 'gyventoju', 'ilgesnes', 'indo', 'italu', 'kariuomenes', 'karta', 'kinu',
           'kuriu', 'lama', 'lietuviu', 'ligonine', 'manos', 'mergaite', 'metru', 'mina', 'norui', 'pamate', 'paskutine', 'rase',
           'saule', 'savaite', 'seimai', 'seras', 'siamo', 'siek', 'super', 'taisykle', 'take', 'upes', 'virtuves', 'visuomenes',
           'vyresne', 'vyriausybes'},
    'lv': {'amerika', 'apsi', 'atradusi', 'atstatu', 'baka', 'bordo', 'boss', 'cehu', 'euro', 'forti', 'izjuta', 'kapam', 'krusu',
           'lava', 'led', 'malta', 'manta', 'metros', 'novembri', 'oktobri', 'panika', 'sajuta', 'sakas', 'sakta', 'super',
           'trimda', 'valka', 'varna'},
    'mk': {'ага', 'бити', 'вали', 'врач', 'дам', 'диван', 'док', 'евро', 'ели', 'епа', 'каза', 'кота', 'мина', 'наполнил', 'офис', 'пас',
           'пуста', 'рождество', 'сида', 'смс', 'стена', 'ту', 'чак'},
    'nb': {'allé', 'app', 'ask', 'aula', 'baby', 'basket', 'bed', 'chips', 'coach', 'do', 'due', 'ego', 'el', 'event', 'fang', 'faster', 'fe',
           'føret', 'giro', 'hand', 'heler', 'helts', 'hospital', 'hr', 'id', 'label', 'lade', 'li', 'linker', 'mag', 'manen', 'mani',
           'metro', 'museums', 'pan', 'performance', 'pro', 'ride', 'simple', 'skjede', 'software', 'strand', 'support', 'team', 'tiger',
           'undre', 'vreden', 'western'},
    'nl': {'kokken', 'latten', 'schol', 'strek'},
    'ro': {'chelie'},
    'sk': {'asymetricky', 'bar', 'bit', 'boss', 'cela', 'cele', 'chod', 'display', 'diva', 'drsne', 'euro', 'fan', 'gala', 'gang', 'gender',
           'geste', 'golf', 'hole', 'hrach', 'hub', 'image', 'kladu', 'korku', 'kriku', 'label', 'log', 'lord', 'magickou', 'major', 'masa',
           'modernu', 'mys', 'nezmyselne', 'nonstop', 'nota', 'obchodne', 'oliva', 'os', 'party', 'peso', 'polis', 'pot', 'pripadne', 'pro',
           'rad', 'rum', 'set', 'software', 'sud', 'sude', 'sudu', 'tag', 'update', 'vecne', 'via', 'vid', 'viola', 'vola', 'vtipne',
           'zasadne', 'zlu'},
    'sl': {'alt', 'amerika', 'arena', 'argentina', 'as', 'banda', 'bande', 'bar', 'bikini', 'bio', 'bis', 'bruno', 'bum', 'cigar',
           'covid', 'deva', 'dur', 'ego', 'facebook', 'farm', 'firma', 'flash', 'front', 'fuga', 'gabriel', 'gin', 'holding', 'lama',
           'lana', 'lema', 'lila', 'lip', 'lord', 'lune', 'maestro', 'major', 'male', 'malta', 'metro', 'mil', 'mira', 'miss', 'mono',
           'nano', 'nem', 'no', 'ok', 'oktober', 'pakistan', 'panorama', 'pasta', 'povedla', 'pro', 'rana', 'rima', 'rum', 'runde',
           'ruta', 'sad', 'salsa', 'sesti', 'siri', 'sit', 'split', 'start', 'stop', 'studia', 'super', 'tau', 'tis', 'ton', 'top',
           'tuna', 'vice', 'vietnam', 'viola', 'vojen', 'vol', 'zaceli', 'zebra'},
    'sq': {'arabia', 'at', 'australia', 'bank', 'bit', 'estonia', 'etiopia', 'fest', 'gana', 'irlanda', 'islanda', 'libia', 'lila', 'lituania',
           'major', 'mal', 'malta', 'mani', 'mina', 'mir', 'nigeria', 'plus', 'poli', 'portugal', 'posta', 'real', 'sala', 'siria', 'somalia',
           'ton', 'uganda', 'vera', 'via', 'zelanda'},
    'sr': {'баг', 'вон', 'врач', 'дивана', 'жарко', 'жила', 'коридору', 'кота', 'коту', 'литра', 'машу', 'мило', 'паук', 'плавно', 'роза',
           'штука'},
    'sv': {'ide', 'iden', 'matten'},
    'tr': {'acar', 'akil', 'akis', 'ala', 'alanin', 'arena', 'ayinin', 'banda', 'cani', 'cem', 'dahli', 'data', 'dia', 'dondum', 'erden', 'fire',
           'holding', 'ilik', 'im', 'influenza', 'is', 'kani', 'katli', 'kesif', 'mine', 'mono', 'mora', 'nas', 'omur', 'ora', 'peso', 'pet',
           'plaza', 'post', 'pro', 'rey', 'sac', 'saga', 'sair', 'saka', 'sari', 'seda', 'sim', 'sin', 'sok', 'soma', 'sonar', 'stand', 'sucu',
           'sunu', 'sure', 'tas', 'taslar', 'unlu', 'viola'},
}
# Albanian texts often lack the dots of "ë": inside a word it is a slip already where the right word is so many times commoner
# ("eshte", "vetem"). As the last letter it makes another form of a noun ("vajzë", "vajze"), and the last
# two letters go by the usual measure ("nisën", "nisen"). PLAIN_SLIPS are no words at all, wherever the letter is.
PLAIN_INSIDE = {'sq': 10}
PLAIN_SLIPS = {'sq': (5, set('''arrijne asgje asnje atehere barabarte bardhe bashke bej bere besojne blere bute cfare datojne dhame dhane dhjete dike dyte ekzistojne
    fale fillojne filloje fitoje formojne forte fshehte ftohte gjalle gjashte gjate gje gjejne gjere gjete gjithe gjithmone gjithnje hane hyre
    jane jashte jene jetoje jetojne jone kalojne kane kene krijojne kurre larte lashte lehte lire luaje luajne marre mbajne mbare megjithate
    menyre mire mprehte ndare ndihmojne ndikojne ndonje ndryshojne ngushte nje njejte nxehte nxjerre pashe per pese plote poshte prane prape prere prodhojne
    punoje punojne qene qete quajne rralle saje sakte shkaktojne shkojne shpejte shtate shtrire shume sjelle sone tane tashme tete thane
    thelle thene thjeshte thone thote tille tjere tone tregojne trete une vazhdojne veprojne verdhe vijne vrane vrare yne zene zeze'''.split()))}
# Bosnian and Croatian share these, and Bosnian has some more.
OWN_WORDS['bs'] = OWN_WORDS['hr'] | {
    'arena', 'argentina', 'arte', 'autobus', 'bon', 'brze', 'cista', 'era', 'europa', 'gama', 'gana', 'geslo', 'gladna', 'gospel',
    'gota', 'indija', 'islanda', 'jar', 'korist', 'malta', 'mata', 'media', 'mina', 'mog', 'mon', 'obod', 'orden', 'pakistan', 'polo',
    'posti', 'premier', 'rima', 'rum', 'sala', 'soka', 'tel', 'teze', 'tona', 'uganda', 'vis', 'zelanda'}
KNOWN = 3  # as often in Tatoeba: a word of its own
JOINED_RATIO = 3
# The stock names of Tatoeba where its text does not tell that they are names: Georgian has no capitals (#1119), and a name
# that nearly always starts the sentence has its capital there like any word (#1012: Basque "Laylak", Swedish "Yanni").
STOCK_NAMES = {
    'bs': {'millie'},
    'et': {'fadil', 'layla', 'laylat', 'sami', 'skura', 'yanni', 'ziri'},
    'eu': {'layla', 'laylak', 'laylaren', 'samik', 'samiren', 'samiri', 'tomek', 'tomekin', 'tomengan', 'tomeri', 'zirik'},
    'hy': {'զիրին', 'լեյլան', 'յաննին', 'սամին'},
    'ka': {'ტომ', 'ტომა', 'ტომზე', 'ტომთან', 'ტომი', 'ტომის', 'ტომმა', 'ტომს', 'მერი', 'მერიმ', 'მერის', 'მერისთან'},
    'lv': {'fadils', 'janni', 'sami', 'ziri'},
    'nb': {'layla', 'mennad', 'samis', 'skura', 'tom', 'yanni', 'ziri'},
    'sv': {'fadil', 'layla', 'mennad', 'samis', 'skura', 'yanni', 'ziri'},
}
COMMON_RANK = 30000
GLUED_RANK, GLUED_RATIO, GLUED_MIN = 300, 1000, 2
SHORT_FORM, SHORT_FORM_PAGES = range(2, 6), 300
PRONOUN = {'i', "i'm", "i'll", "i've", "i'd", 'anda'}  # English "I", Indonesian "Anda": always a capital, but no name
ROMAN = re.compile('m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})')
NOUN_CAPITALS = {'de', 'gsw', 'ksh', 'lb', 'nds'}  # every noun has a capital, so a capital makes no name
FRAME, MAX_FRAME = 4, 1000
# What a language writes with an apostrophe onto the next word (with_elided). It is a list, since names have one, too: "O'Brien".
ELIDED = {
    'ca': ['d', 'l', 'm', 'n', 's', 't'],
    'nl': ['d', 'm', 'z'],  # "m'n", "z'n", "d'r"; what stands behind the sign ("'s", "'t") the app leaves as it is
    'el': 'μ σ τ θ γι απ παρ μετ κατ αφ εφ υπ κι ν ούτ τίποτ'.split(),  # "σ'αγαπώ", "απ'το"
    'pt': ['d'],  # "copo d'água"
    'fr': 'c d j l m n s t qu jusqu lorsqu puisqu quoiqu quelqu presqu aujourd'.split(),
    'it': 'c d l m n s t v un all dell nell dall sull coll quell quest cos dov com quand anch dev gl gliel qualcos nient bell sant grand '
          'mezz senz quant tutt nessun ch sott trent vent quarant cinquant sessant settant ottant novant cent'.split(),
}
MANY = 1200000  # forms held at once; above it those seen once are forgotten


def forget_rare(counts, many=MANY):
    """Holds [counts] below [many]: a word that is seen once in so much text is none for the pack. True when it did."""
    least = 1
    while len(counts) > many:
        for key in [k for k, n in counts.items() if n <= least]:
            del counts[key]
        least += 1
    return least > 1


class Seen:
    """Whether a sentence came before, in 128 MB whatever their number: a Bloom filter, wrong for about one new sentence
    in 50,000 of ten million."""

    def __init__(self, bits=30):
        self.bits, self.mask = bytearray(1 << bits - 3), (1 << bits) - 1

    def add(self, line):
        """True when the line is new."""
        number = int.from_bytes(hashlib.blake2b(line.encode('utf-8'), digest_size=12).digest(), 'big')
        new = False
        for shift in (0, 32, 64):
            place = number >> shift & self.mask
            if not self.bits[place >> 3] & 1 << (place & 7):
                self.bits[place >> 3] |= 1 << (place & 7)
                new = True
        return new


def lines_of(paths):
    """The lines of the texts without the sentences that a bot wrote again and again. The parts of one dump were read one
    by one, so a sentence that two of them have is counted once here."""
    seen = array('H', bytes(2 << 23))
    whole = Seen() if len(paths) > 1 else None
    for path in paths:
        with open(path, encoding='utf-8') as f:
            for line in f:
                if whole and line != '#\n' and not whole.add(line):
                    continue
                start = line.split(' ', FRAME + 2)
                slots = [zlib.crc32(' '.join(start[i:i + FRAME]).encode('utf-8'), i) & 0x7fffff for i in (0, 2) if len(start) > i + FRAME]
                if any(seen[slot] >= MAX_FRAME for slot in slots):
                    continue
                for slot in slots:
                    seen[slot] += 1
                yield line


class Counts:
    """The words of one source: by the form they are written in inside a sentence, and at its start in lower case; one
    that is all capitals counts by its form there, too."""

    def __init__(self):
        self.inside = collections.Counter()
        self.first = collections.Counter()
        self.pages = collections.Counter()
        self.total = 0

    def add(self, lines, lowered):
        page = set()
        inside, first = self.inside, self.first
        for line in lines:
            if line == '#\n':
                self.pages.update({lowered(word) for word in page})  # "Casa" and "casa" of one article are one page
                page = set()
                forget_rare(inside)
                forget_rare(first)
                forget_rare(self.pages)
                continue
            start = True
            words = line.rstrip('\n').split(' ')
            for word in words:
                if word == PART:
                    start = True
                elif word == FOREIGN:
                    start = False
                else:
                    if start and not (len(word) > 1 and word.isupper()):  # "| PSOE |" is as telling as inside
                        first[lowered(word)] += 1
                        start = False
                    else:
                        start = False
                        inside[word] += 1
                    page.add(word)
                    self.total += 1
        self.pages.update({lowered(word) for word in page})


class Forms:
    """What the counts say of each word in lower case."""

    def __init__(self, counts, lowered, least=1):
        """[least]: a word seen less often is not kept, which saves most of the memory."""
        self.total = counts.total
        self.count = collections.Counter(counts.first)
        for form, n in counts.inside.items():
            self.count[lowered(form)] += n
        for word in [w for w, n in self.count.items() if n < least]:
            del self.count[word]
        self.lower, self.capital, self.upper = collections.Counter(), collections.Counter(), collections.Counter()
        self.pages, self.best = collections.Counter({w: n for w, n in counts.pages.items() if w in self.count}), {}
        for form, n in counts.inside.items():
            word = lowered(form)
            if word not in self.count:
                continue
            if form == word:
                self.lower[word] += n
            else:
                self.capital[word] += n
                if len(form) > 1 and form.isupper():
                    self.upper[word] += n
                old = self.best.get(word)
                if old is None or (n, form) > old:
                    self.best[word] = (n, form)

    def share(self, word):
        return self.count[word] / self.total if self.total else 0.0


PLAIN_OF = {'ı': 'i', 'ə': 'e'}  # the key they are behind; Unicode has no plain letter for them


def plain_letters(word, marked=None):
    """The word without its accents: "también" -> "tambien"; with [marked], only without those of these letters. The breve
    of й and the dots of ї stay (Cyrillic); the dots of ё go only where [marked] has it: Belarusian always writes them.
    A letter that is no plain one with a mark (PLAIN_OF) goes there, too: the Turkish ı is an i."""
    if any('\u0400' <= c <= '\u052f' for c in word):
        return word.replace('ё', 'е') if marked and 'ё' in marked else word
    for letter in PLAIN_OF.keys() & set(marked or ()):
        word = word.replace(letter, PLAIN_OF[letter])
    return ''.join(c if marked is not None and c not in marked
                   else ''.join(x for x in unicodedata.normalize('NFD', c) if not unicodedata.combining(x)) for c in word)


def other_ending(word, accented):
    """Whether only the hook or the macron of the last letter differs: "realista" and "realistą" are two forms of the Polish
    word, as a rule, "kopuma" and "kopumā" of the Latvian one, while "wiec" is "więc" without its hook. The last letter
    of Italian "citta" is no other form."""
    return word[:-1] == accented[:-1] and unicodedata.normalize('NFD', accented[-1:]) in (word[-1:] + '\u0328', word[-1:] + '\u0304')


def english_capital(word, meant):
    """Whether [word] is [meant] with the English capital of its first i: "Ilk" for "İlk" is read as "ılk"."""
    return word[:1] == 'ı' and meant[:1] == 'i' and word.replace('ı', 'i') == meant.replace('ı', 'i')


def deletions(word):
    return {word[:i] + word[i + 1:] for i in range(len(word))}


def slip_kind(typed, meant):
    """How [typed] is [meant] with one slip of the finger inside, or None. A different ending is another form of the
    word, not a slip, and neither is another first letter."""
    if typed == meant or typed[0] != meant[0]:
        return None
    a, b = len(typed), len(meant)
    i = 0
    while i < min(a, b) and typed[i] == meant[i]:
        i += 1
    if a == b:
        if typed[i:i + 2] == meant[i:i + 2][::-1] and typed[i + 2:] == meant[i + 2:]:
            return 'swap'
        return 'other' if typed[i + 1:] == meant[i + 1:] and i < a - 2 else None
    if a == b + 1 and typed[i + 1:] == meant[i:]:
        if typed[i] == typed[i - 1]:
            return 'double'
        return 'extra' if i < b - 1 else None
    if a + 1 == b and typed[i:] == meant[i + 1:]:
        if meant[i] == meant[i - 1]:
            return 'double'
        return 'left out' if i < b - 2 else None
    return None


class Cleaner:
    """The rules above. [talk] and [wiki] are the Forms of the two sources, [weight] of the first."""

    def __init__(self, talk, wiki, weight, foreign=(), name_witnesses=None, marked=None, own=(), least=None, lang=None):
        self.talk, self.wiki, self.weight, self.foreign = talk, wiki, weight, foreign
        self.stock_names = STOCK_NAMES.get(lang, ())
        self.name_witnesses = name_witnesses  # for a language of NOUN_CAPITALS: the Forms of others that are none
        self.marked = marked  # the letters whose accents people leave out; None for all
        self.own = own  # OWN_WORDS
        self.min_count, self.min_pages = least or (MIN_COUNT, MIN_PAGES)
        self.inside, (self.sure, self.sure_slips) = PLAIN_INSIDE.get(lang), PLAIN_SLIPS.get(lang, (None, ()))
        self.dropped = {}

    def capital_share(self, word, sources=None):
        """Of the times the word stands inside a sentence, how often it has a capital."""
        lower = sum(s.lower[word] for s in sources or (self.talk, self.wiki))
        capital = sum(s.capital[word] for s in sources or (self.talk, self.wiki))
        return capital / (lower + capital) if capital >= MIN_CAPITALS else 0.0

    def is_name(self, word, sources=None):
        """Where nouns have capitals, a name is a word that has one in another language, too."""
        return self.capital_share(word, sources) >= NAME_SHARE and (self.name_witnesses is None or any(
            o.capital[word] >= MIN_CAPITALS and o.capital[word] >= NAME_SHARE * (o.capital[word] + o.lower[word]) for o in self.name_witnesses))

    def is_talked_name(self, word):
        """Whether Tatoeba has the word as a name, whatever else it is: its "Том" is nearly never the volume of a book."""
        return word in self.stock_names or word not in PRONOUN and (self.is_name(word) or self.is_name(word, (self.talk,)))

    def frequency(self, word):
        wiki = self.wiki.share(word)
        if word in self.stock_names and not wiki and self.wiki.total:
            return 1 / self.wiki.total  # it stays a word, behind all others
        return wiki if wiki and self.is_talked_name(word) else self.weight * self.talk.share(word) + (1 - self.weight) * wiki

    def reason(self, word):
        """Why the word is left out by itself, without a look at the others."""
        talk, wiki = self.talk, self.wiki
        inside = sum(s.lower[word] + s.capital[word] for s in (talk, wiki))
        if len(word) == 1 and not '\uac00' <= word <= '\ud7a3':
            # "y", "o" are words; "b", "c" are names of things.
            return None if talk.count[word] - talk.capital[word] >= LETTER_SHARE * talk.total else 'letter'
        upper = talk.upper[word] + wiki.upper[word]
        # How a word is written at the start of a sentence is not counted: one that mostly stands there is no code.
        if inside and talk.lower[word] < KNOWN and upper >= max(CODE_SHARE * inside, CODE_INSIDE * (talk.count[word] + wiki.count[word])):
            return 'code'
        if talk.count[word] < MIN_TATOEBA and (wiki.count[word] < self.min_count or wiki.pages[word] < self.min_pages):
            return 'rare'
        if self.is_name(word) and word not in PRONOUN and wiki.pages[word] < MIN_NAME_PAGES and talk.lower[word] < MIN_TATOEBA:
            return 'name'
        if talk.count[word] < MIN_TATOEBA and self.is_foreign(word):
            return 'foreign'
        return None

    def is_foreign(self, word):
        own = self.frequency(word)
        return any(o.count[word] >= FOREIGN_MIN and o.share(word) >= FOREIGN_RATIO * own for o in self.foreign)

    def doubtful(self):
        """The words left out as foreign that are often written small, and how often each must stand among words of the
        language: "lire" is French, but also the money of Italy, and Romanian has "studio" and "premier"."""
        out = {}
        for word, why in self.dropped.items():
            small = self.wiki.lower[word]
            need = [share for least, share in AT_HOME if small and small >= least * (small + self.wiki.capital[word])]
            if why == 'foreign' and need:
                out[word] = min(need)
        return out

    def clean(self, at_home=None):
        """word -> frequency of the words that stay; [glued] comes after it, when the pairs are counted.
        [at_home](words, kept): those of the words that stand among the kept ones (at_home below)."""
        kept = {}
        for word in sorted(set(self.talk.count) | set(self.wiki.count)):
            why = self.reason(word)
            if why:
                self.dropped[word] = why
            else:
                kept[word] = self.frequency(word)
        back = {w for w in self.own if self.dropped.get(w) in ('foreign', 'code')}
        for word in sorted(back.union(at_home(self.doubtful(), kept) if at_home else ())):
            kept[word] = self.frequency(word)
            del self.dropped[word]
        joined = self.joined(kept)
        for word in sorted({why.split(' ')[1] for why in joined.values()} - set(kept)):
            kept[word] = self.frequency(word)
            del self.dropped[word]
        self.drop(kept, joined)
        for rule in (self.accents, self.slips):
            self.drop(kept, rule(kept))
        return kept

    def drop(self, words, reasons):
        for word, why in reasons.items():
            self.dropped[word] = why
            del words[word]

    def joined(self, words):
        """Tatoeba writes "Tomun" and sometimes "Tom-un": beside the commoner joined form of a name the other goes. A name of
        Tatoeba counts by its share in Wikipedia, and one that is not there would keep a far too high count. The joined form
        must be one of the [words] or KNOWN in Tatoeba: [clean] then takes it back, so that one of the two always stays."""
        def count(word):
            return self.talk.count[word] + self.wiki.count[word]
        return {word: 'joined ' + word.replace('-', '') for word in words
                if '-' in word and (word.replace('-', '') in words or self.talk.count[word.replace('-', '')] >= KNOWN)
                and self.is_talked_name(word.split('-')[0]) and count(word.replace('-', '')) >= JOINED_RATIO * count(word)}

    def accents(self, words):
        groups = collections.defaultdict(list)
        for word in words:
            groups[plain_letters(word, self.marked)].append(word)
        out = {}
        for plain, same in groups.items():
            if len(same) > 1:
                best = max(same, key=lambda w: (words[w], w))
                for word in same:
                    # Only the word without: nobody writes "centró" by leaving something out of "centro".
                    ratio = ACCENT_RATIO if self.talk.count[word] < KNOWN else ACCENT_RATIO_KNOWN
                    if other_ending(word, best) and self.wiki.count[word] >= KNOWN:
                        ratio = ACCENT_RATIO_FORM
                    if self.inside and word == plain != best:
                        if word in self.sure_slips:
                            ratio = self.sure
                        elif word[:-1] == best[:-1] and best[-1] == 'ë':
                            ratio = math.inf
                        elif plain_letters(best[:-2], self.marked) != best[:-2]:
                            ratio = self.inside
                    if (word == plain or english_capital(word, best)) and words[word] * ratio <= words[best] and word not in self.own:
                        out[word] = 'accent ' + best
        return out

    def slips(self, words):
        order = sorted(words, key=lambda w: (-words[w], w))
        near = collections.defaultdict(list)
        for word in order[:COMMON_RANK]:
            if len(word) >= SLIP_MIN_LENGTH:
                for key in deletions(word) | {word}:
                    near[key].append(word)
        out = {}
        least = min(SLIP_RATIO.values())
        for word in order:
            if len(word) < SLIP_MIN_LENGTH or self.talk.count[word] >= KNOWN or word in self.own:
                continue
            for meant in dict.fromkeys(m for key in sorted(deletions(word) | {word}) for m in near.get(key, ())):
                if words[meant] < least * words[word]:
                    continue
                kind = slip_kind(word, meant)
                if kind and words[meant] >= SLIP_RATIO[kind] * words[word]:
                    out[word] = 'slip %s: %s' % (kind, meant)
                    break
        return out

    def glued(self, words, pairs):
        """[pairs]: how often two of the commonest words follow each other, (a, b) -> count."""
        out = {}
        for (a, b), n in sorted(pairs.items()):
            word = a + b
            if len(a) >= GLUED_MIN and len(b) >= GLUED_MIN and word in words and self.talk.count[word] < KNOWN \
                    and n >= GLUED_RATIO * (self.wiki.count[word] + self.talk.count[word]):
                out[word] = 'glued %s %s' % (a, b)
        return out

    def names(self, words):
        """The written form of every name in [words], " ?" behind one that is an ordinary word as well."""
        out = []
        for word in words:
            share = self.capital_share(word)
            if word in self.stock_names and share < OFFER_SHARE and not self.talk.lower[word]:
                form = word.capitalize()  # Georgian has none
                if form != word:
                    out.append(form + (' ?' if self.wiki.lower[word] else ''))
                continue
            if share < OFFER_SHARE:
                continue
            forms = [s.best[word] for s in (self.wiki, self.talk) if word in s.best]
            form = max(forms)[1]
            if len(form) > 1 and form.isupper():
                form = form[0] + word[1:]
            out.append(form if share >= NAME_SHARE else form + ' ?')
        return out

    def short_forms(self, words=()):
        """The common abbreviations as written ("ONU"), " ?" behind one that is also typed as a word, is one of the pack's
        [words] ("CH" beside "ch'io") or is very short."""
        out = []
        for word, why in self.dropped.items():
            talk, wiki = self.talk.upper[word], self.wiki.upper[word]
            if why != 'code' or not word.isalpha() or len(word) not in SHORT_FORM:
                continue
            if talk < KNOWN and (self.wiki.pages[word] < SHORT_FORM_PAGES or ROMAN.fullmatch(word)):
                continue
            inside = sum(s.lower[word] + s.capital[word] for s in (self.talk, self.wiki))
            sure = talk + wiki >= NAME_SHARE * inside and (talk >= KNOWN or len(word) > 2) and word not in words
            form = max(s.best[word] for s in (self.talk, self.wiki) if word in s.best)[1]  # as written: "İTÜ"
            if form.isupper():
                out.append(form + ('' if sure else ' ?'))
        return sorted(out)


def limits(wiki_words):
    """(count, pages) a word needs in a Wikipedia of so many words."""
    return (SMALL_COUNT, SMALL_PAGES) if wiki_words < SMALL_WIKI else (MIN_COUNT, MIN_PAGES)


def at_home(paths, words, kept, lowered):
    """Those of [words] (word: share) that stand between words of the language that often: a foreign one stands in a title
    or a quotation, beside others of its kind ("with", "und")."""
    seen, home = collections.Counter(), collections.Counter()
    for line in lines_of(paths):  # the same sentences the words were counted from
        line = line.split()
        if words.keys().isdisjoint(line):
            continue
        for i, word in enumerate(line):
            if word in words:
                beside = [w for w in line[max(0, i - 1):i] + line[i + 1:i + 2] if w != PART]
                seen[word] += 1
                home[word] += bool(beside) and all(lowered(w) in kept for w in beside)
    return {w for w, n in home.items() if n >= words[w] * seen[w]}


def ranked(words, limit):
    """[(word, count)], the most used first; every count is 1 or more."""
    total = sum(words.values())
    order = sorted(words, key=lambda w: (-words[w], w))[:limit]
    return [(w, max(1, round(words[w] / total * SCALE))) for w in order]


def with_elided(rows, heads):
    """The rows with the [heads] as words of their own, too: "l" of "l'eau", "s" of "s'est". The app takes a word as
    finished at its apostrophe, and a part that is no word is glued to the word before it ("il s'est" -> "ils'est").
    They get no pairs: with "avec l" from "avec l'ami" the app reads "lami" as "l ami" (README.md has the numbers)."""
    heads = set(heads)
    counts = collections.Counter()
    for word, n in rows:
        head, sign, _ = word.partition("'")
        if sign and head in heads:
            counts[head] += n
    if not counts:
        return rows
    counts.update(dict(rows))
    return sorted(counts.items(), key=lambda x: (-x[1], x[0]))


def read_counts(paths, lowered):
    counts = Counts()
    counts.add(lines_of(paths), lowered)
    return counts


def wiki_files(folder):
    return sorted(p for p in glob.glob(os.path.join(folder, '*.txt')) if not os.path.basename(p).startswith('tatoeba.'))


class Lowered(dict):
    """lowered() of make_words.Letters, remembered."""

    def __init__(self, letters):
        super().__init__()
        self.letters = letters

    def __missing__(self, word):
        if len(self) > MANY:
            self.clear()
        self[word] = out = self.letters.lowered(word)
        return out


def lowering(lang):
    return Lowered(make_words.Letters(lang, make_words.table_letters(lang))).__getitem__


def forms_of(paths, lowered, least=1):
    return Forms(read_counts(paths, lowered), lowered, least)


def cover(words, text):
    """(share of the running words of [text] that [words] has, bits a word costs by the frequencies of [words])."""
    total = sum(text.values())
    floor = min(words.values()) / 10
    whole = sum(words.values())
    known = sum(n for w, n in text.items() if w in words)
    bits = -sum(n * math.log2(words.get(w, floor) / whole) for w, n in text.items())
    return known / total, bits / total
