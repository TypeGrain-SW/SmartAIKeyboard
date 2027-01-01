#!/usr/bin/env python3
"""
The word pairs of a language pack (#989, part of #476). make_pack.py runs it.

A pair is two words of the pack that stand side by side in one sentence; "<s>" is the start of a sentence. No pair goes
across a sign, a foreign word or a word the pack does not have. A pair's count is its count in Wikipedia plus a factor
times its count in Tatoeba. The factor gives the small text a part in the whole: TALK_SHARE times the words of Wikipedia
for each word of Tatoeba (factor_of). A pair with a name counts by Wikipedia alone (Tatoeba's "Tom").
"""
import collections
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from pack_words import forget_rare, lines_of  # noqa: E402
from read_text import FOREIGN, PART  # noqa: E402

START = '<s>'
TALK_SHARE = 0.3  # of all the pairs of Wikipedia, those of Tatoeba together; chosen on the tuning part (README.md)
MAX_PAIRS = 400000
MIN_PAIR = 3
MANY = 2800000  # pairs held at once


class Ids(dict):
    """The number of each written form's word; None for one the pack does not have."""

    def __init__(self, words, lowered):
        super().__init__()
        self.words, self.lowered = {w: i for i, w in enumerate(words)}, lowered

    def __missing__(self, form):
        if len(self) > 2000000:
            self.clear()
        self[form] = out = self.words.get(self.lowered(form))
        return out


def count_pairs(paths, words, lowered, many=MANY):
    """first * (len(words) + 1) + second -> count; the number len(words) is the start of a sentence."""
    ids = Ids(words, lowered)
    ids[PART] = ids[FOREIGN] = None
    start = len(words)
    size = start + 1
    counts = collections.Counter()
    for number, line in enumerate(lines_of(paths)):
        if line == '#\n':
            continue
        before = start
        for form in line.rstrip('\n').split(' '):
            word = ids[form]
            if word is not None and before is not None:
                counts[before * size + word] += 1
            before = word
        if not number % 10000:
            forget_rare(counts, many)
    return counts


def before_parts(paths, words, heads, lowered):
    """(word, elided part) -> count, where the two without their space are a word as well: Catalan "a l'hora" and "al".
    Without such a pair the app takes the space for a slip. All other elided parts stay without pairs (README.md)."""
    counts, forms = collections.Counter(), {}
    for line in lines_of(paths):
        before = None
        for form in line.rstrip('\n').split(' '):
            if form not in forms:
                word = None if form in (PART, FOREIGN, '#') else lowered(form)
                head = word.partition("'")[0] if word and "'" in word else None
                forms[form] = word if word in words else None, head if head in heads else None
            word, head = forms[form]
            if head and before and before + head in words:
                counts[before, head] += 1
            before = word
        if len(forms) > 2000000:
            forms.clear()
    return counts


def by_words(counts, words, rank):
    """(a, b) -> count, of the pairs of two of the first [rank] words."""
    size, rank = len(words) + 1, min(rank, len(words))
    return {(words[k // size], words[k % size]): n for k, n in counts.items() if k // size < rank and k % size < rank}


def factor_of(talk_words, wiki_words, share=TALK_SHARE):
    """How often a pair of Tatoeba counts."""
    return max(1, round(share * wiki_words / talk_words)) if talk_words else 1


def mix(talk, wiki, words, names, gone=(), factor=1, most=MAX_PAIRS):
    """[(first, second, count)], the most frequent first. [names] count by Wikipedia alone, [gone] not at all."""
    size = len(words) + 1
    plain = [w not in names for w in words] + [True]
    there = [w not in gone for w in words] + [True]
    total = collections.Counter(wiki)
    for key, n in talk.items():
        if plain[key // size] and plain[key % size]:
            total[key] += factor * n
    best = sorted(((-n, key) for key, n in total.items() if n >= MIN_PAIR and there[key // size] and there[key % size]))[:most]
    written = list(words) + [START]
    return [(written[key // size], written[key % size], -n) for n, key in best]


def bits(pairs, words, paths, lowered):
    """What a word of the text costs, in bits, by the engine's own formula (BigramModel.kt). Unknown words are left out."""
    counts, totals, kinds = {}, collections.Counter(), collections.Counter()
    for a, b, n in pairs:
        counts[a, b] = n
        totals[a] += n
        kinds[a] += 1
    whole = sum(words.values())
    cost = number = 0
    for path in paths:
        with open(path, encoding='utf-8') as f:
            for line in f:
                before = START
                for form in line.split():
                    word = lowered(form)
                    if word not in words:
                        before = None
                        continue
                    share = words[word] / whole
                    if totals[before]:
                        share = (counts.get((before, word), 0) + kinds[before] * share) / (totals[before] + kinds[before])
                    cost -= math.log2(share)
                    number += 1
                    before = word
    return cost / number
