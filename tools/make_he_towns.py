#!/usr/bin/env python3
"""
The towns of Israel of 20,000 people or more by their counts, for app/src/main/assets/dict/he.txt (#764).

tools/make_proper_nouns.py (#748) adds the towns the list lacked to the "#generated" block with count 1. This tool
counts them, and their forms with the prefixes ב ל מ ה ו, in the corpus the list is counted in, the OpenSubtitles
2018 Hebrew text of OPUS (https://opus.nlpl.eu/OpenSubtitles-v2018.php, the file mono/he.txt.gz; not kept in the
repository). A word that reaches the list's cut (20) gets its count, the others keep count 1.

  * The words stay in the "#generated" block: the letter model is not made from them (Lexicon.countedWords). In the
    "#added" block they moved it a little, and "עתיידה" was no longer put right to "עתידה" after "את" (ContextEvalTest).

  * The text of OPUS has each word more often than the list (some 2.5 times: it keeps more versions of a film), so a
    count is divided by the median of that ratio over the list's own words of SCALE_COUNT uses or more.

  * The towns are the "israel" rows of tools/make_proper_nouns_out/places_he.txt (with the hand list of towns).
  * A word is a run of Hebrew letters with no letter, geresh or gershayim on either side: as the list's tokenizer
    reads it, but for a piece of a word with a mark inside.
  * Only the towns of the "#generated" block: one the list has counted itself, or that is known by its prefix
    ("השרון"), is left as it is, with its forms. So is a form the list has counted ("בלוד").
  * The subtitles are films from abroad and have most towns below the cut (נתניה 4 times, הרצליה 7), so a town also has a
    count by its people, one use for PEOPLE_PER_USE of them: the median of the towns the list has counted that are no
    other word (אשדוד, חיפה, אילת, טבריה, נצרת, ירושלים). The higher of the two counts is taken.
  * NOT_BY_PEOPLE: a town that by its people would take a fix of an ordinary word (HebrewTownsEvalTest measures them
    all): with 138 "חולון" leaves "חולו" as typed, which is put right to "חוליו" today.
    python tools/make_he_towns.py he.txt.gz app/src/main/assets/dict/he.txt [all_counts.tsv]

Run again, it puts back the same lines. Run it after make_proper_nouns.py, which writes the "#generated" block anew.
The last argument, if given, is a file for the count of every word looked at, also those below the cut.
"""
import gzip
import multiprocessing
import os
import re
import statistics
import sys
from collections import Counter

MIN_COUNT = 20
SCALE_COUNT = 1000
PEOPLE_PER_USE = 1400
NOT_BY_PEOPLE = {'חולון'}
PREFIXES = ['', 'ב', 'ל', 'מ', 'ה', 'ו']
ADDED_MARKER = '#added'  # the list's own words end here
GENERATED_MARKER = '#generated'
TABLE = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'make_proper_nouns_out', 'places_he.txt')
SNAPSHOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'wikidata_names', 'places.tsv')
HEBREW_WORD = re.compile('[א-ת]+')
TOKEN = re.compile('(?<![א-ת\'"׳״’”])[א-ת]+(?![א-ת]|[\'"׳״’”][א-ת])')
BLOCK = 16 << 20  # bytes of text one worker counts at a time
WORKERS = 4


def town_words(table):
    """The words of the towns in the table of make_proper_nouns.py, with the people of the town."""
    with open(table, encoding='utf-8') as f:
        rows = [line.rstrip('\n').split('\t') for line in f if line.strip() and not line.startswith('#')]
    with open(SNAPSHOT, encoding='utf-8') as f:
        places = [line.rstrip('\n').split('\t') for line in f if not line.startswith('#')]
    # The table has the towns of the hand list without their people.
    people = {p[6].strip(): int(p[2]) for p in places if len(p) > 6 and 'in:Q801' in p[1].split(',')}
    return {r[0]: int(r[2]) or people.get(r[0], 0) for r in rows
            if r[1] == 'israel' and len(r[0]) >= 3 and HEBREW_WORD.fullmatch(r[0])}


def count_block(block):
    return Counter(TOKEN.findall(block.decode('utf-8', 'replace')))


def blocks(path):
    """The text in blocks of whole lines."""
    opener = gzip.open if path.endswith('.gz') else open
    with opener(path, 'rb') as f:
        while True:
            block = f.read(BLOCK)
            if not block:
                return
            yield block + f.readline()


def count_corpus(path):
    """Every Hebrew word of the text with its count."""
    counts = Counter()
    with multiprocessing.Pool(WORKERS) as pool:
        for part in pool.imap_unordered(count_block, blocks(path)):
            counts.update(part)
    return counts


def own_counts(lines):
    """The words the list has counted itself: word -> count."""
    first = next(i for i, l in enumerate(lines) if l.startswith(ADDED_MARKER))
    return {w: int(n) for w, _, n in (l.partition('\t') for l in lines[:first]) if n}


def scale(own, counts):
    """How many times a word is in the text for one use in the list."""
    return statistics.median(counts[w] / n for w, n in own.items() if n >= SCALE_COUNT and HEBREW_WORD.fullmatch(w))


def merge(lines, looked_at, counts):
    """The lines of he.txt with the count of each word of [looked_at] that has one in the "#generated" block, and those words."""
    word = lambda l: l.split('\t', 1)[0]
    start = next(i for i, l in enumerate(lines) if l.startswith(GENERATED_MARKER))
    listed = {word(l) for l in lines[:start]}
    put = {w: counts[w] for w in looked_at if w not in listed and counts[w] >= MIN_COUNT}
    block = [l for l in lines[start + 1:] if word(l) not in put and word(l) not in looked_at]
    block += ['%s\t%d' % (w, put.get(w, 1)) for w in {word(l) for l in lines[start + 1:]} & set(looked_at) | set(put)]
    return lines[:start + 1] + sorted(block, key=word), put

def main(corpus, dictionary, report=None):
    with open(dictionary, encoding='utf-8') as f:
        lines = f.read().rstrip('\n').split('\n')
    own = own_counts(lines)
    people = town_words(TABLE)
    block = {l.split('\t', 1)[0] for l in lines[next(i for i, l in enumerate(lines) if l.startswith(GENERATED_MARKER)):]}
    towns = sorted(t for t in people if t in block)
    looked_at = [p + t for t in towns for p in PREFIXES]
    text = count_corpus(corpus)
    per_use = scale(own, text)
    counts = {w: round(text[w] / per_use) for w in looked_at}
    by_people = {t: people[t] // PEOPLE_PER_USE for t in towns if t not in NOT_BY_PEOPLE}
    merged, put = merge(lines, looked_at, {**counts, **{t: max(n, counts[t]) for t, n in by_people.items()}})
    with open(dictionary, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(merged) + '\n')
    if report:
        with open(report, 'w', encoding='utf-8', newline='\n') as f:
            f.writelines('%s\t%d\n' % (w, counts[w]) for w in sorted(set(looked_at)))
    print('the text has a word %.2f times as often as the list; %d words of towns, %d put in by their count: %s'
          % (per_use, len(towns), len(put), ', '.join('%s %d' % kv for kv in sorted(put.items(), key=lambda kv: -kv[1]))))


if __name__ == '__main__':
    if len(sys.argv) not in (3, 4):
        sys.exit(__doc__)
    main(*sys.argv[1:])
