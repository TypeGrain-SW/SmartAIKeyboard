#!/usr/bin/env python3
"""
Which words of real conversation the keyboard does not know, by how many different writers use them (#1132).

    python -I tools/talk/unknown.py --lang he --out unknown_he.tsv <folder>/he/*.tsv

Reads the messages of talk.py and the app's own lists in app/src/main/assets. A word is known as in Corrector.isKnown: it is in
the dictionary, or a dictionary word stands behind an attached Hebrew prefix; also when it is in the lists of names and
abbreviations, or is a form the list of misspellings puts in ("don't"), when it differs only in letters that count as one (Russian ё and е), and when it is a hyphenated word of known
parts. An English word may have 's. A listed misspelling is not known: the keyboard puts it right.

The result has single words with counts, never a sentence: word, writers, uses, kind, near word. The kind is a guess for a
person to go through:
  misspelling   on the app's list, or one slip away from a word that is used far more (in Russian and Hebrew not at the
                first or last letter, where it is mostly another form of the word)
  name          mostly with a capital inside a sentence (not in Hebrew, which has none)
  foreign       written in Latin letters in a Russian or Hebrew text
  slang or gap  the rest
"""
import argparse
import collections
import glob
import json
import os
import re
import sys
import unicodedata

ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets')
LETTERS = {'en': "a-z", 'ru': 'а-яё', 'he': 'א-ת'}
WORD = re.compile(r"[^\W\d_]+(?:['’׳״\"-][^\W\d_]+)*['׳]?")
FAR_MORE = 20  # times a word is used more than the unknown one, to be what was meant


def normal(word):
    """[word] with one apostrophe, one geresh and one gershayim."""
    word = unicodedata.normalize('NFC', word).replace('’', "'")
    if re.search('[א-ת]', word):
        return word.replace('׳', "'").replace('"', '״')
    return word


def lines(path):
    if not os.path.exists(path):
        return
    with open(path, encoding='utf-8') as f:
        for line in f:
            line = line.rstrip('\n')
            if line and line[0] not in '#@':
                yield line


class Known:
    """What the app knows of a language, from the files in [assets]."""

    def __init__(self, lang, assets=ASSETS):
        def path(folder):
            return os.path.join(assets, folder, lang + '.txt')
        self.lang = lang
        fixes = [line.split('\t') for line in lines(path('misspell'))]
        # A third column names the words before which the first is wrong ("its"): by itself it is a word.
        self.misspelt = {normal(f[0]).lower(): f[1] for f in fixes if len(f) == 2}
        self.dictionary = {normal(line.split('\t')[0]).lower() for line in lines(path('dict'))} - set(self.misspelt)
        self.dictionary -= {normal(f[0]).lower() for f in fixes if len(f) == 1}  # no words at all (Misspellings.load)
        self.others = {normal(f[1]).lower() for f in fixes if len(f) > 1 and ' ' not in f[1]}  # "don't"
        for folder in ('names', 'abbrev'):
            for line in lines(path(folder)):
                self.others.add(normal(line.split(' ')[0].split('\t')[0]).lower().rstrip('.'))
        with open(os.path.join(assets, 'langpacks', lang, 'manifest.json'), encoding='utf-8') as f:
            rules = json.load(f).get('rules', {})
        self.prefixes = rules.get('wordPrefixes') or []
        self.same = str.maketrans(rules.get('equivalentLetters') or {})
        self.folded = {w.translate(self.same) for w in self.dictionary | self.others} if self.same else set()

    def listed(self, w):
        return w in self.dictionary or w in self.others or bool(self.same) and w.translate(self.same) in self.folded

    def fix(self, w):
        """The right form of a listed misspelling, also behind a prefix; None for any other word (Corrector.misspellingFix)."""
        if w in self.misspelt:
            return self.misspelt[w]
        if w in self.dictionary:
            return None
        return next((p + self.misspelt[w[len(p):]] for p in self.prefixes if w.startswith(p) and w[len(p):] in self.misspelt), None)

    def knows(self, word):
        w = normal(word).lower()
        if self.fix(w) is not None:
            return False
        if self.listed(w) or self.listed(w.rstrip("'")):
            return True
        if self.lang == 'en' and w.endswith("'s") and self.listed(w[:-2]):
            return True
        if '-' in w:
            parts = w.split('-')
            return all(len(p) == 1 or self.knows(p) for p in parts)
        return any(len(w) - len(p) >= 2 and w.startswith(p) and self.listed(w[len(p):]) for p in self.prefixes)


def near(word, letters, ends=True):
    """The words one slip from [word]: a letter lost, added, changed, or two swapped; without [ends] only inside it."""
    cuts = [(word[:i], word[i:]) for i in (range(len(word) + 1) if ends else range(1, len(word) - 1))]
    for a, b in cuts:
        if b:
            yield a + b[1:]
        if len(b) > 1:
            yield a + b[1] + b[0] + b[2:]
        for c in letters:
            yield a + c + b
            if b:
                yield a + c + b[1:]


def every_letter(lang):
    ranges = {'en': 'az', 'ru': 'ая', 'he': 'את'}[lang]
    return [chr(c) for c in range(ord(ranges[0]), ord(ranges[1]) + 1)] + (['ё'] if lang == 'ru' else [])


class Count:
    """Uses and writers of every word."""

    def __init__(self, lang, known):
        self.lang, self.known = lang, known
        self.native = re.compile('[%s]' % LETTERS[lang], re.I)
        self.uses, self.writers = collections.Counter(), collections.defaultdict(set)
        self.inside, self.capital = collections.Counter(), collections.Counter()
        self.words = self.other_script = 0

    def add(self, writer, text):
        for m in WORD.finditer(text):
            word = normal(m.group())
            w = word.lower()
            if len(word) < 2:  # a word of the text ("I", "в"), but no candidate
                self.words += bool(self.native.search(w))
                continue
            if self.native.search(w):
                self.words += 1
            else:
                self.other_script += 1
            self.uses[w] += 1
            self.writers[w].add(writer)
            if re.search(r'[\w,)] $', text[max(0, m.start() - 2):m.start()]):
                self.inside[w] += 1
                self.capital[w] += word[0].isupper()

    def unknown(self):
        """The unknown words, first those of most writers."""
        words = [w for w in self.uses if not self.known.knows(w)]
        return sorted(words, key=lambda w: (-len(self.writers[w]), -self.uses[w], w))

    def kind(self, word):
        """(kind, near word) of an unknown word."""
        if not self.native.search(word):
            return 'foreign', ''
        if self.known.fix(word) is not None:
            return 'misspelling', self.known.fix(word)
        if self.lang != 'he' and self.inside[word] and self.capital[word] >= 0.7 * self.inside[word]:
            return 'name', ''
        if len(word) > 3:
            found = max(set(near(word, every_letter(self.lang), self.lang == 'en')), key=lambda w: (self.uses[w] if self.known.listed(w) else 0, w))
            if self.known.listed(found) and self.uses[found] >= FAR_MORE * self.uses[word]:
                return 'misspelling', found
        return 'slang or gap', ''


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split('\n\n')[0])
    parser.add_argument('--lang', required=True, choices=sorted(LETTERS))
    parser.add_argument('--out', required=True)
    parser.add_argument('--top', type=int, default=300)
    parser.add_argument('files', nargs='+')
    args = parser.parse_args(argv)
    known = Known(args.lang)
    count, messages = Count(args.lang, known), 0
    for path in sorted(p for pattern in args.files for p in glob.glob(pattern)):
        with open(path, encoding='utf-8') as f:
            for line in f:
                _, _, writer, text = line.rstrip('\n').split('\t')
                count.add(writer, text)
                messages += 1
    unknown = count.unknown()
    native = [w for w in unknown if count.native.search(w)]
    kinds = collections.Counter()
    with open(args.out, 'w', encoding='utf-8', newline='\n') as out:
        out.write('word\twriters\tuses\tkind\tnear\n')
        for w in unknown[:args.top]:
            kind, meant = count.kind(w)
            kinds[kind] += 1
            out.write('\t'.join((w, str(len(count.writers[w])), str(count.uses[w]), kind, meant)) + '\n')
    uses = sum(count.uses[w] for w in native)
    listed = sum(count.uses[w] for w in native if known.fix(w) is not None)
    several = [w for w in native if len(count.writers[w]) >= 5]
    print('%s: %d messages, %d writers, %d words, and %d in another script' % (
        args.lang, messages, len(set().union(*count.writers.values())), count.words, count.other_script))
    print('unknown: %d uses (%.2f %%), %d different; of them listed misspellings: %d uses; words of 5 writers or more: %d (%.2f %%)' % (
        uses, 100.0 * uses / max(1, count.words), len(native), listed, len(several),
        100.0 * sum(count.uses[w] for w in several) / max(1, count.words)))
    print('kinds of the first %d: %s' % (args.top, ', '.join('%s %d' % k for k in kinds.most_common())))


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main()
