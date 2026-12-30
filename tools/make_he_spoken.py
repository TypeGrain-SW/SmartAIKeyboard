#!/usr/bin/env python3
"""
Everyday spoken Hebrew and the names of services people type ("היוש", "חפיף", "ווטסאפ", "טיקטוק") for
app/src/main/assets/dict/he.txt (#1065).

The word list from FrequencyWords (hermitdave, OpenSubtitles 2018) is cut at a count of 20, and the subtitles
are older than most of these names, so it lacks them. They are a hand list: each word with where it is seen.
  * "sub N": N uses in the uncut list of the same corpus (FrequencyWords, content/2018/he/he_full.txt);
  * "wp N" / "wt N": N pages of the Hebrew Wikipedia / Wiktionary with the word, searched in quotes on 2026-12-30;
  * "#1065": written by people in the issue, and found in none of the three.
Each is counted at the list's cut (20), so it is as rare as a counted word can be and takes the least away from
a commoner word. They go to the "#added" block, like the words of tools/make_he_geresh.py: the shares of the
list's own words are not counted from them (engine/Lexicon).

A word with the prefixes ה, ב, ל, ש, ו, מ needs no line: the keyboard reads it from the word (engine/AttachedPrefixes).

    python tools/make_he_spoken.py app/src/main/assets/dict/he.txt

Run again, it puts back the same lines.
"""
import sys

COUNT = 20
ADDED_MARKER = '#added'
ADDED_NOTE = ('#added by tools/make_he_geresh.py, tools/make_he_pe.py and tools/make_he_spoken.py (#761, #868, #1065): words the '
              'corpus has too rarely or cut, with their counts; the shares of the other words are not counted from them (Lexicon)')
GENERATED_MARKER = '#generated'

HAND_WORDS = {
    # greetings
    'היוש': 'sub 2, wp 11',
    'לילטוב': '#1065',
    # spoken words
    'חפיף': 'sub 16, wp 37, wt 7',
    'חפיפניק': 'sub 11, wp 5, wt 1',
    'תכלעס': '#1065',
    'מאמוש': 'sub 4, wp 1',
    'סבבוש': 'sub 6, wp 1',
    'אמלה': 'sub 8, wp 14, wt 2',
    'פאדיחות': 'sub 13, wp 3',
    # short forms, also written with gershayim (abbrev/he.txt)
    'חבלז': 'sub 1, wp 2',
    'סופש': 'sub 2, wp 6',
    # services and apps, in each spelling in use
    'ווטסאפ': 'sub 2, wp 81',
    'וואטסאפ': 'sub 2, wp 212',
    'ווצאפ': 'wp 4',
    'וואצאפ': 'wp 3',
    'טיקטוק': 'sub 6, wp 5367',
    'טלגרם': 'sub 13, wp 1827',
    'ספוטיפיי': 'sub 8, wp 14913',
    'לינקדאין': 'sub 10, wp 115',
    'וייבר': 'sub 4, wp 18',
    'דיסקורד': 'wp 49',
    'סטוריז': 'wp 21',
    'פייבוקס': 'wp 8',
    'פייפאל': 'sub 10, wp 48',
    'מוביט': 'sub 1, wp 15',
    'יאנגו': 'sub 3, wp 8',
    'אליאקספרס': 'wp 1',
    'עליאקספרס': 'wp 4',
    'שופרסל': 'sub 1, wp 236',
}


def merge(lines):
    """The lines of he.txt with HAND_WORDS in the "#added" block, by count."""
    first = next(i for i, l in enumerate(lines) if l.startswith(ADDED_MARKER))
    end = next(i for i in range(first + 1, len(lines)) if lines[i].startswith(GENERATED_MARKER))
    word = lambda l: l.split('\t', 1)[0]
    listed = [word(l) for l in lines[:first] + lines[end:] if word(l) in HAND_WORDS]
    if listed:
        sys.exit('in the list already, take them out of HAND_WORDS: %s' % ', '.join(listed))
    block = [l for l in lines[first + 1:end] if word(l) not in HAND_WORDS]
    block += ['%s\t%d' % (w, COUNT) for w in HAND_WORDS]
    block.sort(key=lambda l: (-int(l.split('\t', 1)[1]), word(l)))
    return lines[:first] + [ADDED_NOTE] + block + lines[end:]


def main(dictionary):
    with open(dictionary, encoding='utf-8', newline='') as f:
        text = f.read()
    newline = '\r\n' if '\r\n' in text else '\n'
    lines = text.split(newline)
    tail = lines[-1] == ''
    if tail:
        lines.pop()
    merged = merge(lines)
    with open(dictionary, 'w', encoding='utf-8', newline='') as f:
        f.write(newline.join(merged) + (newline if tail else ''))
    print('%d words, %d lines in all' % (len(HAND_WORDS), len(merged)))


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
