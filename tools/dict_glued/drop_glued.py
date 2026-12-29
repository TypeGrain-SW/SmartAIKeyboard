#!/usr/bin/env python3
"""
Takes the words glued by a lost space ("aboutyou", "aboutthe") out of a word list,
app/src/main/assets/dict/<lang>.txt (#931).

The lists are counted in subtitles, and a subtitle with a lost space makes a word of two. Such an entry was offered
on the strip and made the typed "aboutthe" a known word, so the keyboard did not split it.

A counted word is a candidate when it is two words written together that are
  * both common (a count of MIN_PART or more) and of two letters or more ("alot", "alight" need a hand of their own), and
  * a pair the word pairs (<lang>.bigrams.txt) have seen, which is at least OVER times as common as the glued
    word. The pairs are counted in another, smaller corpus, so a pair's count is brought to the size of the list's first.
Of several ways to cut a word the one with the most common pair counts.

A rule cannot tell "aboutyou" from "herewith", "backdoor" or the name "Dowell", so each candidate is read by hand
and listed in one of two files (one word per line, "#" starts a comment):
  drop/<lang>.txt  glued words: taken out of the list, and out of the word pairs;
  keep/<lang>.txt  words, names and spellings in use: they stay.
A candidate in neither file is printed and the tool ends with 1: put it in one of them after a rebuild of the list.

    python -I tools/dict_glued/drop_glued.py en            # what it would take out, and the candidates not read yet
    python -I tools/dict_glued/drop_glued.py en --write    # write en.txt and en.bigrams.txt
    python -I tools/dict_glued/drop_glued.py he --count    # only count the candidates

Run on its own output it changes nothing. After a rebuild run it before tools/make_proper_nouns.py. The lines
from the first line that starts with "#" on (words that other tools add) are not read and stay as they are.
"""
import argparse
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
DICT = HERE.parent.parent / 'app/src/main/assets/dict'
MIN_PART = 2000
MIN_LETTERS = 2
OVER = 10


def read_lines(path):
    with open(path, encoding='utf-8', newline='') as f:
        return f.read().splitlines(keepends=True)


def read_words(path):
    if not path.exists():
        return set()
    return {w for w in (line.split('#')[0].strip() for line in read_lines(path)) if w}


def counted_lines(lines):
    """How many lines from the top are the corpus' own words."""
    return next((i for i, line in enumerate(lines) if line.startswith('#')), len(lines))


def candidates(words, pairs):
    """glued word -> (its two words, its count, the pair's count at the size of the list)"""
    scale = sum(words.values()) / sum(pairs.values())
    common = {w for w, c in words.items() if c >= MIN_PART and len(w) >= MIN_LETTERS}
    found = {}
    for pair, count in pairs.items():
        first, second = pair.split(' ')
        glued = first + second
        if first in common and second in common and glued in words:
            expected = count * scale
            if expected >= OVER * words[glued] and expected > found.get(glued, ('', 0, 0))[2]:
                found[glued] = (pair, words[glued], expected)
    return found


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('lang')
    parser.add_argument('--write', action='store_true')
    parser.add_argument('--count', action='store_true')
    args = parser.parse_args()
    sys.stdout.reconfigure(encoding='utf-8')

    word_file, pair_file = DICT / f'{args.lang}.txt', DICT / f'{args.lang}.bigrams.txt'
    lines, pair_lines = read_lines(word_file), read_lines(pair_file)
    own = counted_lines(lines)
    words = {w: int(c) for w, c in (line.rstrip('\r\n').split('\t') for line in lines[:own])}
    pairs = {p: int(c) for p, c in (line.rstrip('\r\n').split('\t') for line in pair_lines if not line.startswith('#'))}
    found = candidates(words, pairs)
    if args.count:
        print(f'{args.lang}: {len(found)} candidates')
        return 0

    drop, keep = read_words(HERE / f'drop/{args.lang}.txt'), read_words(HERE / f'keep/{args.lang}.txt')
    if drop & keep:
        sys.exit(f'in both files: {sorted(drop & keep)}')
    unread = sorted(set(found) - drop - keep)
    out = [w for w in words if w in drop]
    print(f'{args.lang}: {len(found)} candidates, {len(out)} words to take out, {len(unread)} not read yet')
    for w in unread:
        print(f'{w}\t{found[w][0]}\t{found[w][1]}')
    if args.write:
        kept = [line for i, line in enumerate(lines) if i >= own or line.split('\t')[0] not in drop]
        kept_pairs = [line for line in pair_lines if line.startswith('#') or not drop & set(line.split('\t')[0].split(' '))]
        for path, text in ((word_file, kept), (pair_file, kept_pairs)):
            with open(path, 'w', encoding='utf-8', newline='') as f:
                f.write(''.join(text))
        print(f'written: {len(lines) - len(kept)} words and {len(pair_lines) - len(kept_pairs)} pairs out')
    return 1 if unread else 0


if __name__ == '__main__':
    sys.exit(main())
