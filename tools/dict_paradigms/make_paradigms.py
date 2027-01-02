"""Adds the missing forms of the dictionary's own words to app/src/main/assets/dict/<lang>.txt (#246).

The dictionary is a subtitle frequency list cut at a minimum count (CORPUS_MIN_COUNT), so it keeps the
common forms of a word and drops the rest: it has "моторику" but not "моторики", "обучались" but not
"обучалось", "хрустит" but not "хрустеть". This script reads every word of the list with a morphology
dictionary, finds the lexemes (a word with all its forms) the list has forms of, and adds the forms
it lacks when they are likely enough to be typed, with a count derived from the lexeme's own counts.

Usage (see README.md in this folder for the setup and the pinned versions):
  python -I tools/dict_paradigms/make_paradigms.py <lang> [--dict PATH] [--write] [--report PATH]

  Without --write it only prints what it would add. Run it again on its own output and it gives the
  same file: the lines after the GENERATED_MARKER line are the generated ones and are dropped and made
  again (the corpus lines all have CORPUS_MIN_COUNT or more, see assets/dict/NOTICE.txt), up to the
  brand names of tools/make_proper_nouns.py (OTHER_TOOLS_MARKER), which stay as they are. The keyboard
  knows the generated words like any other, but its letter model learns from the corpus words only
  (Lexicon.countedWords).

How a form's count is worked out:
  - Each corpus word is read with the morphology dictionary (only words it knows; its guesses for
    unknown words are not used). A word that is a form of one lexeme only is that lexeme's own
    evidence. A word that can be forms of several lexemes gives its count to each by the
    morphology's P(tag|word) times the lexeme's own evidence (plus one): "секретарю" goes to the
    noun "секретарь", not to the verb "секретарить" that no word of the list is a form of only.
    Lexemes never inflected here (SKIP_LEXEME: names, places, abbreviations, ...) take their part too.
  - Each form has a slot: its part of speech and inflection (case, number, person, tense, mood,
    voice, and gender where it inflects), without the lexeme's fixed traits. A slot's share is the
    part of a lexeme's uses that falls on it, over the lexemes with SHARE_MIN_LEXEME_COUNT uses or
    more, per kind of lexeme (share_class: a reflexive verb is seldom used in the first person).
  - A lexeme's size is its uses in the list divided by the shares of the slots the list has of it
    (at least MIN_SEEN_SHARE); a missing form is expected EST = size * share of its slots.
  - A form is added when EST >= MIN_EST; its count is EST rounded, capped at CORPUS_MIN_COUNT - 1 (it
    is missing from the list, so its corpus count was below the cut) and raised to GENERATED_MIN_COUNT.
    So every added form ranks below every corpus word, and a rare lexeme adds only its common forms.
  - Groups of forms that many lexemes do not use (RussianMorphology.group: the plural of a noun,
    short forms, comparatives, participles, ...) are added only when the list shows the lexeme in
    that group: GROUP_MIN_USES uses of words that can only be that group, or of words that can be
    read in it when most lexemes of the same ending show the group in forms of its own (GROUP_RATE_*).
  - Never added: forms the morphology marks as archaic, distorted, misspelt or a spelling variant
    (SKIP_FORM), and known misspellings (assets/misspell/<lang>.txt).
  - "ё": a form is added spelt with "е", as the subtitles write it, and with "ё" as well, so that a
    form typed either way is known (the word list itself has the "е" spelling of most words).
  - Derived lexemes (DERIVATIONS, per language): a lexeme the morphology dictionary has, made from
    a lexeme of the list by a regular suffix ("печатать" -> "печатание"), gets the share of its
    source's size that such lexemes have (the median over the pairs the list has both of).
  - seeds/<lang>.txt: lemmas checked by hand that the list has no form of ("стилизация", "линукс"),
    or too few uses for the forms people type, each with a size added to its lexeme's. A third column
    "all" adds every form of the lexeme whatever its expected count (#595); a participle ("обновлённый")
    names its whole paradigm and is sized like a qualitative adjective. A third column "form" adds the
    word as it is (SEED_AS_IS, #703): forms written by hand of a word neither dictionary knows.
  - Whole paradigms (FILL_*, #703): a lexeme the list shows FILL_MIN_USES times or more gets every form
    it still lacks that the second dictionary has too, with GENERATED_MIN_COUNT, but for the rare groups
    (RARE_GROUP, FILL_SKIP_GROUP).
  - seen/<lang>.txt: forms seen in the full corpus list of words the list has, which no step above adds
    (participles, #1263), each added as it is with its uses, capped like every form, in "ё" and "е".
  - drop/<lang>.txt: corpus words that are no word and stand for no one word ("есеис"), left out of the
    list (#703); a word the second dictionary has is never dropped.
  - Real forms one spelling slip from a word of the list (SLIP_TWIN_*, #848): added when a second
    dictionary (SECOND_DICTIONARIES) has them too, with GENERATED_MIN_COUNT.
"""
import hashlib
import argparse
import os
import re
import statistics
import sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))

# The corpus lines of the dictionary have this count or more (assets/dict/NOTICE.txt).
CORPUS_MIN_COUNT = 20
# The line after the corpus lines that starts the generated ones (Lexicon.GENERATED_MARKER): the
# keyboard knows those words, but its letter model learns from the corpus words only.
GENERATED_MARKER = '#generated'
MARKER_NOTE = 'word forms added by tools/dict_paradigms (#246), not counted in the corpus'
# The line after the forms that starts the brand names tools/make_proper_nouns.py adds (#678,
# its WIKIDATA_MARKER). They are generated words too, but not this script's: it reads no form from
# them and writes them back as they are, after its own.
OTHER_TOOLS_MARKER = '#generated brand names'
# Least count a form must be expected to have in the corpus to be added.
MIN_EST = 10.0
# Lowest count a generated form is given. The keyboard scores every generated form as the rarest
# corpus word (Lexicon.build keeps the corpus cut the ceiling of every word it lacks), so the counts
# of the forms only rank them among themselves (completions, ties).
GENERATED_MIN_COUNT = 15
# The count of a word pair added for a word of yo/<lang>.txt: the least of the pairs' own.
YO_PAIR_COUNT = 2
# Lexemes this often used (summed over their forms) are the ones the slot shares are counted on.
SHARE_MIN_LEXEME_COUNT = 2000
# Fewest such lexemes a kind of lexeme needs for shares of its own.
SHARE_MIN_LEXEMES = 30
# Uses the list must show of a lexeme in a group of forms (RussianMorphology.group) before the other
# forms of that group are added; a word that can be read in several groups counts by its readings' odds.
GROUP_MIN_USES = 10
# A group shown only by words that can be read otherwise counts when, of the lexemes (with at least
# GROUP_RATE_MIN_LEXEME_COUNT uses) whose lemma ends in the same GROUP_RATE_ENDING letters, at least
# GROUP_RATE_MIN show it in words that can only be that group (or fewer than GROUP_RATE_MIN_LEXEMES
# such lexemes tell).
GROUP_RATE_MIN = 0.5
GROUP_RATE_MIN_LEXEME_COUNT = 200
GROUP_RATE_ENDING = 3
GROUP_RATE_MIN_LEXEMES = 10
# A lexeme whose seen forms hold less than this share of it is sized as if they held this much:
# a lexeme seen only in a rare form would otherwise be estimated huge.
MIN_SEEN_SHARE = 0.05
# A seed line "lemma<TAB>size<TAB>all" adds every form of the lexeme (short forms and comparatives of
# an adjective too, plural of a noun), not only those expected MIN_EST times (#595). The "наи-", "по-"
# and superlative forms ("наифутуристичнейший") are left out: nobody types them.
SEED_ALL_FORMS = 'all'
# A seed line "form<TAB>size<TAB>form" adds that one word as it is, with no paradigm (#703): the forms
# of a word neither the morphology nor the second dictionary knows, written by hand ("докачиваться").
SEED_AS_IS = 'form'
# Whether the "ё" (or "е") spelling of a form the list has in the other spelling is added (#614), for a
# seeded lexeme. For every lexeme it added about a thousand forms and cost the keyboard 1.2 points of
# the "space for letter + one slip" eval (50.9% against 52.2%), so the other lexemes keep what they had.
YO_COMPLETION = True
# A line "lemma<TAB>new" of adjectives/<lang>.txt: an adjective the morphology does not know (#1044).
ADJECTIVE_NEW = 'new'
RARE_GROUP = re.compile('наи|Supr|Cmp2')
# Uses the list must show of a lexeme, over all its forms, before the forms it lacks are filled in from the
# morphology, where the second dictionary has them too (#703): "знахарь" brings "знахари", "санкционировать"
# its participles.
FILL_MIN_USES = 20
# Groups of forms the fill leaves out: active participles and present passive ones ("покрасившими",
# "читаемыми") were 152,000 of the 292,000 forms it found, and are seldom typed; a lexeme that shows them
# gets them from the main step as before.
FILL_SKIP_GROUP = re.compile(r'^PRT[FS],(actv|pssv,pres)')
# Real forms one spelling slip from a word of the dictionary (#848): a form of this many letters or more
# that the morphology dictionary has and the list lacks, which becomes a word of the list with one letter
# written for another as assets/spelling/<lang>.txt has it ("митрополия" and "метрополия", "развевающаяся"
# and "развивающаяся"). Unknown, the keyboard put such a word right as a slip of the other; known, it
# stays as typed. Each is added with GENERATED_MIN_COUNT, when SECOND_DICTIONARIES has it too: like
# every generated form it scores as the rarest corpus word, never above a word the corpus counted.
SLIP_TWIN_MIN_LENGTH = 10
# Only a slip before the last this many letters: the keyboard leaves a slip there as typed anyway (the
# typed word is often another form; Corrector.Config.spellingSlipRareEnding), and the forms one ending
# letter apart ("аборигенам", "аборигеном") would add some four thousand words for nothing.
SLIP_TWIN_ENDING = 4
# The keyboard also puts an unknown word shorter than SLIP_TWIN_MIN_LENGTH right for one vowel written by its
# sound, when no other word is near (#1122, Corrector.isClearSoundAlike: "дезайн"). The real forms of that
# kind ("интраверт", "парезы") are too many to add as words: they are only left as typed, with the words of
# REAL_WORDS_MARKER. These are that rule's letters, length and ending; before a last "ся" the ending is longer.
SOUND_ALIKE_VOWELS = {'е': 'и', 'и': 'е', 'о': 'а', 'а': 'о'}
SOUND_ALIKE_MIN_LENGTH = 6
SOUND_ALIKE_ENDING = 3
SOUND_ALIKE_REFLEXIVE = 'ся'# A second dictionary such a form must be in as well, per language: a Hunspell dictionary (word list and
# affix file), pinned by commit and SHA-256, read with spylls (requirements.txt) and kept in CACHE. The
# morphology dictionary has some misspellings as words ("преумножить", "непреступный", "намериваться"),
# and a misspelling added would stay as typed. Used only to choose forms: no word of it is copied.
SECOND_DICTIONARIES = {
    # LibreOffice's Russian dictionary by Alexander I. Lebedev (BSD-style licence), ru_RU/README_ru_RU.txt.
    'ru': ('https://raw.githubusercontent.com/LibreOffice/dictionaries/30dd499a102c930b6386d9b0b44ed13e9d4cf8d2/ru_RU/ru_RU',
           {'dic': 'f6047416a0204adbecf3a451b874ec8a97ee37e2cbc714466ef04d8dbcc0d6fc',
            'aff': '38ce7d4af78e211e9bafe4bf7e3d6a2c420591136cb738ec6648f8fdf6524cd7'}),
}
CACHE = os.path.join(HERE, '.cache')
# The forms the slip step finds that the second dictionary lacks (#848) may be real words ("перифразировать",
# "интраверт") or misspellings the morphology has as words ("окачуриться"). They are not added; they are
# written, one per line and sorted, after this line of assets/spelling/<lang>.txt (everything after it is
# made again), and the rarer words' slip rule leaves them as typed (SpellingSlips.realWords): a real word
# changed is worse than a slip left as typed.
REAL_WORDS_MARKER = '# Real words the slip rule leaves as typed (tools/dict_paradigms, #848)'
REAL_WORDS_NOTE = [
    '# Written by tools/dict_paradigms/make_paradigms.py; do not edit by hand. Forms of 10 letters or more that',
    '# the OpenCorpora dictionary has (https://opencorpora.org/, CC BY-SA 3.0, revision 417150, read with',
    '# pymorphy3) and the dictionary lacks, one slip of the table above (before the last 4 letters) from a',
    '# dictionary word, and that the second dictionary of the tool lacks: real words or misspellings, so they are',
    '# not added to the dictionary, and the rarer words\' slip rule leaves them as typed (#848). Shared under',
    '# CC BY-SA 4.0 (a later version of the license); see NOTICE.txt.',
    '# Also every form of 6 to 9 letters it has and the dictionary lacks, one vowel (е/и, о/а) before the last',
    '# 3 letters from a dictionary word: the rule for one such vowel leaves them as typed (#1122).',
]
# Heads the words of tools/dict_paradigms/as_typed/<lang>.txt, written after the ones found.
HAND_NOTE = '# Kept by hand in tools/dict_paradigms/as_typed (not OpenCorpora data), copied with its comments:'


class RussianMorphology:
    """Russian lexemes from pymorphy3 and the OpenCorpora dictionary (pinned in requirements.txt)."""

    # Lexemes of these kinds are never inflected here (the keyboard has its own list of names).
    SKIP_LEXEME = {'Name', 'Surn', 'Patr', 'Geox', 'Orgn', 'Trad', 'Abbr', 'Init', 'Erro', 'Dist', 'Arch'}
    # Forms with these marks are never added: archaic, misspelt, distorted, spelling variants.
    SKIP_FORM = {'Erro', 'Dist', 'Arch', 'Infr', 'V-be', 'V-en', 'V-ie', 'V-bi', 'V-ey', 'V-oy', 'V-ej', 'V-sh',
                 'Fimp', 'Prdx', 'Vpre', 'Coll'}
    # The inflection traits of a form that make its slot; the others are the lexeme's own.
    SLOT_TRAITS = ('case', 'number', 'person', 'tense', 'mood', 'voice', 'involvement')
    GENDER_INFLECTS = {'ADJF', 'ADJS', 'PRTF', 'PRTS', 'VERB', 'NUMR', 'NPRO'}

    # Derived lexemes: (source part of speech, source ending, derived ending, derived part of speech).
    DERIVATIONS = [
        ('INFN', 'ать', 'ание', 'NOUN'),
        ('INFN', 'ять', 'яние', 'NOUN'),
        ('INFN', 'еть', 'ение', 'NOUN'),
        ('INFN', 'ить', 'ение', 'NOUN'),
    ]

    def __init__(self):
        import pymorphy3
        self.morph = pymorphy3.MorphAnalyzer(lang='ru')

    @staticmethod
    def fold(word):
        return word.replace('ё', 'е')

    def readings(self, word):
        """[(lexeme key, score, parse, skip, groups)] of the dictionary's readings of [word], one per
        lexeme: score is the morphology's P(tag|word) summed over the lexeme's readings, groups splits
        it by group of forms ([group]); skip marks a lexeme never inflected here (SKIP_LEXEME), which
        still takes its part of the word's count."""
        scores = defaultdict(float)
        groups = defaultdict(Counter)
        parses = {}
        for p in self.morph.parse(word):
            if not p.is_known or type(p.methods_stack[0][0]).__name__ != 'DictionaryAnalyzer':
                continue
            key = self.key(p)
            score = max(p.score, 1e-6)
            scores[key] += score
            groups[key][self.group(p.tag, p.word, p.normal_form)] += score
            parses.setdefault(key, p)
        return [(k, s, parses[k], self.skipped(parses[k]), groups[k]) for k, s in scores.items()]

    def skipped(self, parse):
        return bool(self.SKIP_LEXEME & (set(parse.tag.grammemes) | set(parse.normalized.tag.grammemes)))

    @staticmethod
    def key(p):
        """The lexeme of a reading: its lemma and paradigm; a guessed one by its lemma and tag."""
        if type(p.methods_stack[0][0]).__name__ == 'DictionaryAnalyzer':
            return (p.normal_form, p.methods_stack[0][2])
        return (p.normal_form, str(p.normalized.tag))

    def slot(self, tag):
        traits = [tag.POS or '-']
        traits += [getattr(tag, t) or '-' for t in self.SLOT_TRAITS]
        traits.append((tag.gender or '-') if tag.POS in self.GENDER_INFLECTS else '-')
        for extra in ('Supr', 'Cmp2', 'Qual'):
            if extra in tag:
                traits.append(extra)
        return ','.join(traits)

    # Forms a lexeme does not always have, or that many lexemes never use: they are added only when
    # the list shows the lexeme in that group (GROUP_MIN_USES): the plural of a noun ("скуки" is no
    # reason for "скуках"), short forms and comparatives of an adjective ("международнее"), participles,
    # gerunds and the "let us" imperative of a verb, superlatives ("наивысочайших").
    GATED = {'ADJS', 'COMP', 'PRTF', 'PRTS', 'GRND'}

    def group(self, tag, word, lemma):
        """The group of forms a form ([tag], [word] of the lexeme of [lemma]) is in; None for the forms
        every lexeme of its kind has."""
        pos = tag.POS
        if pos == 'NOUN' and tag.number == 'plur' and 'Pltm' not in tag:
            return 'NOUN,plur'
        if word.startswith('наи') and not lemma.startswith('наи'):
            return f'{pos},наи'
        if pos in self.GATED or 'Supr' in tag or 'Cmp2' in tag or tag.involvement == 'incl':
            return ','.join(str(x) for x in (pos, tag.voice, tag.tense, tag.involvement,
                                              'Supr' if 'Supr' in tag else None, 'Cmp2' if 'Cmp2' in tag else None))
        return None

    def forms(self, parse):
        """[(form, slot, addable, group)] of the whole lexeme of [parse]."""
        out = []
        for f in parse.lexeme:
            grammemes = set(f.tag.grammemes)
            addable = not (self.SKIP_FORM & grammemes) and f.word.isalpha()
            out.append((f.word, self.slot(f.tag), addable, self.group(f.tag, f.word, parse.normal_form)))
        return out

    def lexeme_pos(self, parse):
        return parse.normalized.tag.POS

    def share_class(self, parse):
        """The kind of lexeme whose forms are used alike: a reflexive verb is seldom in the first person,
        an animate noun is more often in the vocative-like nominative than an inanimate one."""
        tag = parse.normalized.tag
        pos = tag.POS
        if pos == 'INFN':
            return f'{pos},{tag.aspect},{tag.transitivity},{"refl" if parse.normal_form.endswith(("ся", "сь")) else "-"}'
        if pos == 'NOUN':
            return f'{pos},{tag.animacy},{tag.gender},{"Pltm" if "Pltm" in tag else "-"}'
        if pos == 'ADJF':
            return f'{pos},{"Qual" if "Qual" in tag else "-"}'
        return pos

    def derived(self, parse):
        """Parses of the lexemes [parse]'s lemma derives by DERIVATIONS, known to the dictionary."""
        lemma = parse.normal_form
        pos = self.lexeme_pos(parse)
        out = []
        for src_pos, src_end, dst_end, dst_pos in self.DERIVATIONS:
            if pos != src_pos or not lemma.endswith(src_end):
                continue
            target = lemma[:-len(src_end)] + dst_end
            for p in self.morph.parse(target):
                if (p.is_known and type(p.methods_stack[0][0]).__name__ == 'DictionaryAnalyzer'
                        and p.normal_form == target and p.tag.POS == dst_pos
                        and not (self.SKIP_LEXEME & set(p.tag.grammemes))):
                    out.append(p)
                    break
        return out

    def seed(self, lemma):
        """A parse of the lemma [lemma] for a hand-checked seed, the dictionary's or a guessed one."""
        for p in self.morph.parse(lemma):
            if p.normal_form == lemma and p.tag == p.normalized.tag:
                return p
        return None

    def adjective(self, lemma, guess):
        """A parse of the adjective [lemma]: the dictionary's or, with [guess], one after the words that end alike."""
        for p in self.morph.parse(lemma):
            if p.normal_form == lemma and p.tag.POS == 'ADJF' and p.tag == p.normalized.tag and (p.is_known or guess):
                return p
        return None

    def participle_forms(self, word):
        """[(form, adjective slot, addable)] of the participle paradigm [word] is the masculine nominative
        of ("обновлённый": all cases, numbers and genders of the same voice and tense), each slot named
        as the slot of the same form of a qualitative adjective, whose shares size it; [] if [word] is no
        such participle. A participle has no lexeme of its own (its lemma is the verb), so a seed cannot
        name it as a lemma."""
        for p in self.morph.parse(word):
            t = p.tag
            if (p.is_known and t.POS == 'PRTF' and t.case == 'nomn' and t.number == 'sing' and t.gender == 'masc'
                    and p.word == word):
                out = []
                for f in p.lexeme:
                    ft = f.tag
                    if ft.POS == 'PRTF' and (ft.voice, ft.tense, ft.aspect) == (t.voice, t.tense, t.aspect):
                        addable = not (self.SKIP_FORM & set(ft.grammemes)) and f.word.isalpha()
                        out.append((f.word, self.adjective_slot(ft), addable))
                return out
        return []

    def all_forms(self):
        """Every form of the morphology dictionary that may be added ([forms]' addable, of a lexeme not
        in SKIP_LEXEME), each once."""
        seen = set()
        for word, tag, _, _, _ in self.morph.dictionary.iter_known_words(''):
            if word in seen or not word.isalpha() or (self.SKIP_FORM | self.SKIP_LEXEME) & set(tag.grammemes):
                continue
            seen.add(word)
            yield word

    def adjective_slot(self, tag):
        """The slot of the qualitative adjective form with the case, number and gender of [tag]."""
        return self.slot(self.morph.TagClass(
            ','.join(['ADJF', 'Qual', tag.case, tag.number] + ([tag.gender] if tag.gender else []))))


BACKENDS = {'ru': RussianMorphology}
NOT_NOW = {
    'en': 'English inflects little (plural, -s, -ed, -ing) and the list has nearly all common forms; '
          'see README.md.',
    'he': 'no morphology data with a license that allows shipping the generated words (Hspell is '
          'AGPL, the MILA lexicon is for research only); see README.md.',
}


def read_dict(path):
    """The corpus lines of the dictionary and the generated ones (after GENERATED_MARKER)."""
    corpus, generated = {}, {}
    part = corpus
    with open(path, encoding='utf-8') as f:
        for line in f:
            if line.startswith(OTHER_TOOLS_MARKER):
                break  # another tool's words (kept_tail), no forms of this one
            if line.startswith(GENERATED_MARKER):
                part = generated
                continue
            word, _, count = line.rstrip('\n').partition('\t')
            if not count:
                continue
            if part is corpus and int(count) < CORPUS_MIN_COUNT:
                sys.exit(f'{path}: "{word}" counts {count}, below the corpus cut, before {GENERATED_MARKER}')
            part[word] = int(count)
    return corpus, generated


def kept_tail(path):
    """The lines of [path] from its OTHER_TOOLS_MARKER line on: written back as they are, after the forms."""
    with open(path, encoding='utf-8') as f:
        lines = f.read().split('\n')
    start = next((i for i, l in enumerate(lines) if l.startswith(OTHER_TOOLS_MARKER)), len(lines))
    return [l for l in lines[start:] if l]


def read_pairs(path):
    """Lines "word<TAB>value" of [path]; comment lines (#) and blank lines skipped."""
    out = []
    if not os.path.isfile(path):
        return out
    with open(path, encoding='utf-8') as f:
        for line in f:
            line = line.split('#', 1)[0].strip()
            if line:
                word, _, value = line.partition('\t')
                out.append((word.strip(), value.strip()))
    return out


def read_slips(path):
    """{typed letter: [meant letters]} of the spelling slips of [path] ("typed<TAB>meant<TAB>cost"
    lines, assets/spelling/<lang>.txt) that write one letter for another; a letter left out ("-") is
    no such slip."""
    out = defaultdict(list)
    for typed, value in read_pairs(path):
        meant = value.split('\t', 1)[0].strip()
        if len(typed) == 1 and len(meant) == 1 and typed != '-' and typed != meant:
            out[typed].append(meant)
    return out


def slip_twins(m, words, known, left_out, slips):
    """The forms of the morphology dictionary ([m].all_forms) of SLIP_TWIN_MIN_LENGTH letters or more,
    not [known] (folded) nor [left_out], that become one of [words] with one slip of [slips] before
    their last SLIP_TWIN_ENDING letters. A form with "ё" counts in its "е" spelling too, the way it is
    mostly typed."""
    out = set()
    for form in m.all_forms():
        if len(form) < SLIP_TWIN_MIN_LENGTH or m.fold(form) in known or m.fold(form) in left_out:
            continue
        for spelling in {form, m.fold(form)}:
            if any(spelling[:i] + meant + spelling[i + 1:] in words
                   for i, ch in enumerate(spelling[:-SLIP_TWIN_ENDING]) for meant in slips.get(ch, ())):
                out.add(spelling)
    return sorted(out)


def sound_alikes(m, words, known, left_out, slips):
    """The forms of the morphology dictionary, spelt as found and with "е" for "ё", not [known] (folded) nor [left_out], that
    become one of [words] with one vowel of SOUND_ALIKE_VOWELS changed where the keyboard's rule changes it
    (#1122). Only the slips the language has in [slips]."""
    folded = {m.fold(w) for w in words}
    out = set()
    for form in m.all_forms():
        spelling, form = form, m.fold(form)
        if not SOUND_ALIKE_MIN_LENGTH <= len(form) < SLIP_TWIN_MIN_LENGTH or form in known or form in left_out:
            continue
        ending = SOUND_ALIKE_ENDING + (len(SOUND_ALIKE_REFLEXIVE) if form.endswith(SOUND_ALIKE_REFLEXIVE) else 0)
        for i, ch in enumerate(form[:-ending]):
            meant = SOUND_ALIKE_VOWELS.get(ch)
            if meant in slips.get(ch, ()) and form[:i] + meant + form[i + 1:] in folded:
                out.update((spelling, form))
                break
    return out


def drop_junk(lang, corpus, second):
    """[corpus] without the words of drop/<lang>.txt (#829, #703): corpus words that are no word, with no
    one word they stand for. A word the second dictionary has, in either case, is never dropped."""
    path = os.path.join(HERE, 'drop', f'{lang}.txt')
    words = {w for w, _ in read_pairs(path)}
    if second:
        for w in sorted(words):
            if second(w) or second(w.capitalize()):
                sys.exit(f'{path}: "{w}" is a word of the second dictionary; it is not dropped')
    return {w: c for w, c in corpus.items() if w not in words}


def misspelt_words(lang):
    """The known misspellings, assets/misspell/<lang>.txt."""
    return {w for w, _ in read_pairs(os.path.join(REPO, 'app/src/main/assets/misspell', f'{lang}.txt'))}


def check_letter_pairs(lang, words):
    """Stops when one of [words] has a letter pair the language's spelling does not have (#1016): the "pair"
    lines of letter_pairs/<lang>.txt, but for the words of its "name" lines and the known misspellings, which the
    build takes out."""
    path = os.path.join(HERE, 'letter_pairs', f'{lang}.txt')
    lines = read_pairs(path)
    pairs = [v for kind, v in lines if kind == 'pair']
    names = {v for kind, v in lines if kind == 'name'} | misspelt_words(lang)
    wrong = sorted(w for w in words if w not in names and any(p in w for p in pairs))
    if wrong:
        sys.exit(f'{path}: words with a letter pair the spelling does not have: {", ".join(wrong)}. '
                 f'Misspelt: a line in drop/{lang}.txt or misspell/{lang}.txt; a real name: a "name" line in {path}')


def yo_words(m, lang, words, left_out):
    """The words of yo/<lang>.txt (#1017): read by hand, each a word of [words] whose right spelling has "ё"
    where the list has only "е". Stops on a line that does not add the "ё" spelling of a word of the list, and
    on one of [left_out] (folded): the exclude file knows it to take fixes from other words."""
    path = os.path.join(HERE, 'yo', f'{lang}.txt')
    out = [w for w, _ in read_pairs(path)]
    wrong = [w for w in out if 'ё' not in w or m.fold(w) not in words or m.fold(w) in left_out]
    if wrong:
        sys.exit(f'{path}: not the "ё" spelling of a word of the list, or in exclude/{lang}.txt: {", ".join(wrong)}')
    return out


def adjective_forms(m, lang):
    """The forms of the adjectives of adjectives/<lang>.txt (#1044), chosen by use and read by hand: the case forms
    every adjective has (group None: no short forms, no comparatives), with "е" and with "ё". Stops on a line that
    is no adjective's lemma, or that the morphology does not know and is not marked ADJECTIVE_NEW."""
    path = os.path.join(HERE, 'adjectives', f'{lang}.txt')
    out, wrong = set(), []
    for lemma, flag in read_pairs(path):
        p = m.adjective(lemma, flag == ADJECTIVE_NEW)
        if p is None:
            wrong.append(lemma)
            continue
        for form, _, addable, group in m.forms(p):
            if addable and group is None:
                out |= {form, m.fold(form)}
    if wrong:
        sys.exit(f'{path}: not the lemma of an adjective the morphology knows: {", ".join(wrong)}')
    return out


def write_yo_pairs(lang, path):
    """Adds to the word pairs [path] those of yo/<lang>.txt they lack (#1017): a word with the words before it named
    after a tab, each with YO_PAIR_COUNT. Without a pair the word is put down as a slip of a more common one there.
    No such file (--dict on a copy of the word list alone): nothing to add to."""
    pairs = [f'{b} {w}' for w, before in read_pairs(os.path.join(HERE, 'yo', f'{lang}.txt')) for b in before.split()]
    if not pairs or not os.path.isfile(path):
        return
    with open(path, encoding='utf-8', newline='') as f:
        text = f.read()
    eol = '\r\n' if '\r\n' in text else '\n'
    have = {line.split('\t', 1)[0] for line in text.splitlines()}
    with open(path, 'w', encoding='utf-8', newline='') as f:
        f.write(text + ''.join(f'{p}\t{YO_PAIR_COUNT}{eol}' for p in pairs if p not in have))


def fill_paradigms(m, lexemes, known, left_out, second, min_uses=FILL_MIN_USES):
    """The forms that fill the paradigms of lexemes the list shows (#703): every addable form of a lexeme
    with FILL_MIN_USES uses or more in the list (or seeded), not [known] (folded) nor [left_out], not a
    superlative, "наи-" or "по-" comparative (RARE_GROUP) nor in FILL_SKIP_GROUP, that the second dictionary
    has too, in either spelling. A form
    with "ё" is added in both spellings, as the other steps do."""
    if not second:
        return set()
    out = set()
    for lx in lexemes.values():
        if sum(lx.seen.values()) < min_uses and not lx.seeded:
            continue
        for form, _, addable, group in lx.forms:
            folded = m.fold(form)
            if (not addable or folded in known or folded in left_out
                    or (group and (RARE_GROUP.search(group) or FILL_SKIP_GROUP.search(group)))):
                continue
            if second(form) or second(folded):
                out |= {form, folded}
    return out


def second_dictionary(lang):
    """A test of whether the second dictionary of [lang] (SECOND_DICTIONARIES) has a word, or None for a
    language without one. Its files are downloaded into CACHE once and checked against their hashes."""
    if lang not in SECOND_DICTIONARIES:
        return None
    url, hashes = SECOND_DICTIONARIES[lang]
    base = os.path.join(CACHE, f'{lang}.{hashes["dic"][:12]}')
    for ext, sha in hashes.items():
        path = f'{base}.{ext}'
        if not os.path.isfile(path):
            import urllib.request
            os.makedirs(CACHE, exist_ok=True)
            urllib.request.urlretrieve(f'{url}.{ext}', path + '.part')
            os.replace(path + '.part', path)
        with open(path, 'rb') as f:
            got = hashlib.sha256(f.read()).hexdigest()
        if got != sha:
            sys.exit(f'{path}: SHA-256 {got}, not {sha}; delete it to download it again')
    from spylls.hunspell import Dictionary
    d = Dictionary.from_files(base)
    return lambda word: bool(d.lookup(word))


class Lexeme:
    """A lexeme of the morphology dictionary and what the word list shows of it."""

    def __init__(self, parse, forms, fold):
        self.parse = parse
        self.forms = forms              # [(form, slot, addable, group)]
        self.seen = Counter()           # folded form -> the part of its count given to this lexeme
        self.extra_mass = 0.0           # a size given from outside (a seed or a derivation)
        self.seeded = False             # a hand-checked lemma of seeds/<lang>.txt
        self.all_forms = False          # a seed marked SEED_ALL_FORMS: every form is added, whatever its share
        self.group_uses = Counter()     # group of forms -> the uses the list shows of it
        self.pure_uses = Counter()      # the same, of words that can be read in that group only
        self.slots = defaultdict(set)   # folded form -> its slots
        for form, slot, _, _ in forms:
            self.slots[fold(form)].add(slot)

    def seen_groups(self, trusted):
        """The groups of forms the list shows the lexeme in (GROUP_MIN_USES); the core forms (None)
        always count, and a hand-checked lemma has its plural too. A group shown only by words that
        can be read in another group as well counts when [trusted] says so."""
        groups = {None} | {group for group, uses in self.group_uses.items()
                           if self.pure_uses[group] >= GROUP_MIN_USES or (uses >= GROUP_MIN_USES and trusted(self, group))}
        return groups | {'NOUN,plur'} if self.seeded else groups


def build(lang, dict_path, verbose=True, explain=(), min_est=MIN_EST, fill_min=FILL_MIN_USES):
    if lang in NOT_NOW:
        sys.exit(f'{lang}: not now - {NOT_NOW[lang]}')
    if lang not in BACKENDS:
        sys.exit(f'{lang}: no morphology backend')
    m = BACKENDS[lang]()
    adjectives = adjective_forms(m, lang)
    corpus, _ = read_dict(dict_path)
    second = second_dictionary(lang)
    corpus = drop_junk(lang, corpus, second)
    known = {m.fold(w) for w in corpus}
    exact = set(corpus)
    # Compared by folded spelling: the keyboard treats "е" and "ё" as almost one letter, so the twin of a
    # form left out would block the same fix.
    excluded = {m.fold(w) for w, _ in read_pairs(os.path.join(HERE, 'exclude', f'{lang}.txt'))}
    misspelt = {m.fold(w) for w in misspelt_words(lang)}
    lexemes = {}

    def lexeme(key, parse):
        lx = lexemes.get(key)
        if lx is None:
            lx = lexemes[key] = Lexeme(parse, m.forms(parse), m.fold)
        return lx

    # A word that is a form of one lexeme only is that lexeme's own evidence; a word that can be forms
    # of several gives its count to each by P(tag|word) times the lexeme's own evidence (plus one), so
    # "секретарю" goes to "секретарь" and not to the verb "секретарить", seen in no form of its own.
    readings = {word: m.readings(word) for word in corpus}
    own = Counter()
    for word, rs in readings.items():
        if len(rs) == 1:
            own[rs[0][0]] += corpus[word]
    for word, rs in readings.items():
        weights = [score * (own[key] + 1) for key, score, _, _, _ in rs]
        total = sum(weights)
        for (key, score, parse, skip, groups), weight in zip(rs, weights):
            if skip:
                continue
            lx = lexeme(key, parse)
            uses = corpus[word] * weight / total
            lx.seen[m.fold(word)] += uses
            for group, group_score in groups.items():
                lx.group_uses[group] += uses * group_score / score
                if len(groups) == 1:
                    lx.pure_uses[group] += uses

    # Slot shares per kind of lexeme (and per part of speech, for a kind with too few lexemes),
    # over the well-counted lexemes.
    share_num = defaultdict(Counter)
    share_den = Counter()
    share_lexemes = Counter()
    for lx in lexemes.values():
        total = sum(lx.seen.values())
        if total < SHARE_MIN_LEXEME_COUNT:
            continue
        for kind in (m.lexeme_pos(lx.parse), m.share_class(lx.parse)):
            for form, count in lx.seen.items():
                slots = lx.slots.get(form, ())
                for slot in slots:
                    share_num[kind][slot] += count / len(slots)
            share_den[kind] += total
            share_lexemes[kind] += 1
    share = {kind: {s: c / share_den[kind] for s, c in slots.items()} for kind, slots in share_num.items()}

    # How often lexemes of an ending show a group of forms in words that can only be that group
    # (well-counted lexemes): most nouns in "-ость" are never seen in a form that is only plural, so
    # "выносливости" (which can be plural) is no reason to add "выносливостей".
    group_rate_num, group_rate_den = Counter(), Counter()
    for lx in lexemes.values():
        if sum(lx.seen.values()) < GROUP_RATE_MIN_LEXEME_COUNT:
            continue
        for group in lx.group_uses:
            if group is not None:
                k = (group, lx.parse.normal_form[-GROUP_RATE_ENDING:])
                group_rate_den[k] += 1
                group_rate_num[k] += lx.pure_uses[group] >= GROUP_MIN_USES

    def trusted(lx, group):
        k = (group, lx.parse.normal_form[-GROUP_RATE_ENDING:])
        return group_rate_den[k] < GROUP_RATE_MIN_LEXEMES or group_rate_num[k] >= GROUP_RATE_MIN * group_rate_den[k]

    def shares(lx):
        kind = m.share_class(lx.parse)
        return share[kind] if share_lexemes[kind] >= SHARE_MIN_LEXEMES else share.get(m.lexeme_pos(lx.parse), {})

    def shares_of_kind(kind):
        return share.get(kind, {})

    def mass(lx):
        """The lexeme's expected uses in all its forms, from the forms the list has, and its slot shares."""
        pos_share = shares(lx)
        seen_share = sum(pos_share.get(s, 0.0) for f in lx.seen for s in lx.slots.get(f, ()))
        seen = sum(lx.seen.values())
        return seen / max(seen_share, MIN_SEEN_SHARE) + lx.extra_mass, pos_share

    # Derived lexemes, sized by the median share of its source's size such a lexeme has where the list has both.
    derivations = [(lx, m.key(d), d) for lx in list(lexemes.values()) for d in m.derived(lx.parse)]
    ratios = [mass(lexemes[key])[0] / mass(src)[0] for src, key, _ in derivations if key in lexemes]
    ratio = statistics.median(ratios) if ratios else 0.0
    derived = 0
    for src, key, d in derivations:
        if key not in lexemes or not lexemes[key].seen:
            lexeme(key, d).extra_mass += mass(src)[0] * ratio
            derived += 1

    seeds = read_pairs(os.path.join(HERE, 'seeds', f'{lang}.txt'))
    seed_words = {}
    participle_seeds = {}
    for lemma, value in seeds:
        size, _, flag = value.partition('\t')
        size = float(size)
        if flag.strip() == SEED_AS_IS:
            seed_words[lemma] = size
            continue
        p = m.seed(lemma)
        if p is None:
            forms = m.participle_forms(lemma) if hasattr(m, 'participle_forms') else []
            if forms:
                participle_seeds[lemma] = (forms, size)
            else:
                seed_words[lemma] = size
        else:
            lx = lexeme(m.key(p), p)
            lx.extra_mass += size
            lx.seeded = True
            lx.all_forms = flag.strip() == SEED_ALL_FORMS

    out = {}
    for lx in lexemes.values():
        total, pos_share = mass(lx)
        groups = lx.seen_groups(trusted)
        if lx.all_forms:
            groups |= {g for _, _, _, g in lx.forms if g is None or not RARE_GROUP.search(g)}
        show = explain and any(m.fold(f) in explain for f, _, _, _ in lx.forms)
        if show:
            print(f'EXPLAIN {lx.parse.normal_form} ({m.lexeme_pos(lx.parse)}): seen {dict(lx.seen)}, '
                  f'size {total:.1f}, extra {lx.extra_mass:.1f}, groups {sorted(map(str, groups))}', file=sys.stderr)
        for form, slots in lx.slots.items():
            if form in misspelt or (form in known and not (YO_COMPLETION and lx.seeded)):
                continue
            spellings = {f for f, _, ok, g in lx.forms if ok and g in groups and m.fold(f) == form}
            est = total * sum(pos_share.get(s, 0.0) for s in slots)
            if show and form in explain:
                print(f'EXPLAIN   {form}: slots {sorted(slots)}, expected {est:.1f}, addable {bool(spellings)}', file=sys.stderr)
            if not spellings or (est < min_est and not lx.all_forms):
                continue
            # A form the list has under its "е" spelling is known by that spelling only: the keyboard
            # compares letters as typed, so its "ё" spelling is added too (#614), and the other way
            # round. What the list has exactly is never added.
            spelt = {form} | {s for s in spellings if 'ё' in s}
            if form in known:
                spelt -= exact
            count = max(GENERATED_MIN_COUNT, min(CORPUS_MIN_COUNT - 1, round(est)))
            for w in spelt:
                if m.fold(w) not in excluded:
                    out[w] = max(out.get(w, 0), count)
    # A seeded participle: every form of its paradigm, sized like the forms of a qualitative adjective.
    adjective_shares = shares_of_kind('ADJF,Qual')
    for forms, size in participle_seeds.values():
        for form, slot, addable in forms:
            if not addable or m.fold(form) in misspelt:
                continue
            count = max(GENERATED_MIN_COUNT, min(CORPUS_MIN_COUNT - 1, round(size * adjective_shares.get(slot, 0.0))))
            for w in {m.fold(form), form} - exact:
                if m.fold(w) not in excluded:
                    out[w] = max(out.get(w, 0), count)
    for word, uses in read_pairs(os.path.join(HERE, 'seen', f'{lang}.txt')):
        for spelling in (word, m.fold(word)):
            seed_words.setdefault(spelling, float(uses))
    for word, size in seed_words.items():
        if word not in exact and m.fold(word) not in excluded and m.fold(word) not in known:
            out[word] = max(GENERATED_MIN_COUNT, min(CORPUS_MIN_COUNT - 1, round(size)))
    filled = fill_paradigms(m, lexemes, known | {m.fold(w) for w in out}, excluded | misspelt, second, fill_min)
    for word in filled:
        out[word] = max(out.get(word, 0), GENERATED_MIN_COUNT)
    adjectives = sorted(w for w in adjectives
                        if w not in exact and w not in out and m.fold(w) not in excluded | misspelt)
    for word in adjectives:
        out[word] = GENERATED_MIN_COUNT
    found = slip_twins(m, set(corpus) | set(out), known | {m.fold(w) for w in out}, excluded | misspelt,
                       read_slips(spelling_path(lang)))
    # Only those the second dictionary has too, in either spelling: it writes "е" for "ё".
    twins = [w for w in found if second and (second(w) or second(m.fold(w)))]
    # The rest may be words or misspellings: they stay out of the dictionary, and the rarer words' slip
    # rule leaves them as typed (REAL_WORDS_MARKER), spelt as found and with "е" for "ё".
    real_words = sorted({s for w in set(found) - set(twins) for s in (w, m.fold(w))})
    for word in twins:
        out[word] = max(out.get(word, 0), GENERATED_MIN_COUNT)
    # Last, so that these spellings change nothing the steps above choose.
    yo = [w for w in yo_words(m, lang, exact | set(out), excluded) if w not in exact and w not in out]
    for word in yo:
        out[word] = GENERATED_MIN_COUNT
    alike = sound_alikes(m, set(corpus) | set(out), known | {m.fold(w) for w in out}, excluded | misspelt,
                         read_slips(spelling_path(lang)))
    real_words = sorted(alike | set(real_words))
    if verbose:
        print(f'{lang}: {len(corpus)} corpus words, {len(lexemes)} lexemes, derivation ratio {ratio:.3f} '
              f'({len(ratios)} pairs, {derived} derived lexemes added), {len(seeds)} seeds, '
              f'{len(filled)} forms filling paradigms, {len(adjectives)} forms of adjectives, '
              f'{len(twins)} real forms one spelling slip from a word, {len(real_words)} more left as typed; '
              f'{len(yo)} words with their "ё"; '
              f'{len(out)} forms to add', file=sys.stderr)
    return corpus, out, real_words


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('lang')
    ap.add_argument('--dict', help='default: app/src/main/assets/dict/<lang>.txt')
    ap.add_argument('--write', action='store_true', help='write the dictionary with the added forms')
    ap.add_argument('--report', help='write the added forms ("word<TAB>count") to this file')
    ap.add_argument('--min-est', type=float, default=MIN_EST, help=f'least expected count of a form added (default {MIN_EST})')
    ap.add_argument('--fill-min', type=float, default=FILL_MIN_USES, help=f'least uses of a lexeme whose paradigm is filled (default {FILL_MIN_USES})')
    ap.add_argument('--explain', nargs='*', default=(), help='print how these forms are judged')
    args = ap.parse_args()
    path = args.dict or os.path.join(REPO, 'app/src/main/assets/dict', f'{args.lang}.txt')
    corpus, added, real_words = build(args.lang, path, explain=set(args.explain), min_est=args.min_est, fill_min=args.fill_min)
    tail = kept_tail(path)
    check_letter_pairs(args.lang, [*corpus, *added, *(l.split('\t', 1)[0] for l in tail if not l.startswith('#'))])
    ordered = sorted(added.items(), key=lambda kv: (-kv[1], kv[0]))
    if args.report:
        with open(args.report, 'w', encoding='utf-8', newline='\n') as f:
            f.writelines(f'{w}\t{c}\n' for w, c in ordered)
    if args.write:
        written = set(corpus) | set(added)
        with open(path, 'w', encoding='utf-8', newline='\n') as f:
            f.writelines(f'{w}\t{c}\n' for w, c in corpus.items())
            if ordered:
                f.write(f'{GENERATED_MARKER} {MARKER_NOTE}\n')
            f.writelines(f'{w}\t{c}\n' for w, c in ordered)
            # The brand names stay; one that is now a form of this script is listed once, as the form.
            f.writelines(f'{l}\n' for l in tail if l.startswith('#') or l.split('\t', 1)[0] not in written)
        write_yo_pairs(args.lang, os.path.splitext(path)[0] + '.bigrams.txt')
        write_real_words(spelling_path(args.lang), real_words, as_typed_lines(args.lang, real_words))
    by_count = Counter(c for _, c in ordered)
    print(f'added {len(ordered)} forms; by count: {sorted(by_count.items())}; {len(real_words)} real words left as typed')


def spelling_path(lang):
    return os.path.join(REPO, 'app/src/main/assets/spelling', f'{lang}.txt')


def as_typed_lines(lang, found):
    """The lines of as_typed/<lang>.txt, comments included: real words kept by hand that the slip step cannot
    find, as none of its dictionaries has them (#848). A word the step found already is left out."""
    path = os.path.join(HERE, 'as_typed', f'{lang}.txt')
    if not os.path.isfile(path):
        return []
    with open(path, encoding='utf-8') as f:
        lines = [l.rstrip() for l in f if l.strip()]
    return [l for l in lines if l.startswith('#') or l.lower() not in set(found)]


def write_real_words(path, words, hand=()):
    """Replaces the lines from REAL_WORDS_MARKER on in the spelling slips file [path] with [words] and then
    the [hand] kept lines (#848); the slips above it stay as they are. No words and no marker: the file is
    left alone."""
    if not os.path.isfile(path):
        return
    with open(path, encoding='utf-8') as f:
        lines = f.read().splitlines()
    head = lines[:lines.index(REAL_WORDS_MARKER)] if REAL_WORDS_MARKER in lines else lines
    if not words and not hand and len(head) == len(lines):
        return
    while head and not head[-1].strip():
        head.pop()
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.writelines(f'{l}\n' for l in head)
        if words or hand:
            f.write('\n' + '\n'.join([REAL_WORDS_MARKER] + REAL_WORDS_NOTE + list(words)) + '\n')
        if hand:
            f.write('\n' + '\n'.join([HAND_NOTE] + list(hand)) + '\n')


if __name__ == '__main__':
    main()
