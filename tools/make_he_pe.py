#!/usr/bin/env python3
"""
Hebrew loan words that end in the letter פ (the sound p) for app/src/main/assets/dict/he.txt (#868).

Hebrew has no final form for the sound p in a foreign word: טיפ (tip), קליפ (clip), פופ (pop), הופ (hop),
סטארטאפ (start-up), קטשופ (ketchup), ג'יפ (jeep), written with the plain פ at the end. The word list from
FrequencyWords (hermitdave, OpenSubtitles 2018) drops every word that ends in a non-final letter form,
which cleans out its typos ("סופ" for "סוף"), and with them these words. This tool counts the words in the
same corpus as make_he_geresh.py (the OpenSubtitles 2018 Hebrew text of OPUS, mono/he.txt.gz), so the
counts are on the scale of the list, and adds the ones that are words to the "#added" block of he.txt
(engine/Lexicon: the shares of the list's own words are not counted from it).

A word ending in פ, with a geresh inside it or without one, is added when:
  * it has at least three letters and does not start with a final-form letter (a reversed word);
  * its count is at least MIN_COUNT (five times the list's cut: the spelling typos of a common word are as
    often as this, a loan word is not), or MIN_COUNT_LONG for a word of five letters or more;
  * a word of three letters takes the prefixes too ("רופ" would make "שרופ", the typo of "שרוף" a word): it needs
    a count of MIN_COUNT_SHORT and three times the count of the form with ף (not a word with a geresh: צ'יפ
    and צ'יף, chip and chief, are both words);
  * it is no typo of the word with the final ף: the typed form has at least a quarter of the count of the
    form with ף ("סופ" 1,469 against "סוף" 150,983 is a typo, "קליפ" 914 against "קליף" 2,521 are both
    words: a clip, and the name Cliff). The count of the ף form is the larger of the corpus and the list;
  * it is no word with a prefix of one that is added or in the list already ("הטיפ", "בקליפ"): the keyboard
    reads a prefix itself (Corrector.wordPrefixes).

    python tools/make_he_pe.py he.txt.gz app/src/main/assets/dict/he.txt

Run again, it replaces its words (a word that ends in פ). Run it after
make_he_geresh.py, which leaves the words that end in פ alone and drops only the words with a mark that
are not these.
"""
import gzip
import re
import sys

MIN_COUNT = 100
MIN_COUNT_LONG = 30  # for a word of LONG_LETTERS letters or more (סטארטאפ, מייקאפ): it is no slip of a short word
LONG_LETTERS = 5
MIN_LETTERS = 3
MIN_COUNT_SHORT = 1000  # for a word of exactly MIN_LETTERS letters, and
SHORT_OVER_FINAL = 3    # at least this many times the count of the form with ף
QUARTER = 4  # the typed form must have 1/QUARTER of the count of the form with ף
FINAL_FORMS = 'ךםןףץ'
MARKS = "'׳’"
GENERATED_MARKER = '#generated'
ADDED_MARKER = '#added'
ADDED_NOTE = ('#added by tools/make_he_geresh.py and tools/make_he_pe.py (#761, #868): words the corpus has and the list lacked, '
              'with their counts; the shares of the other words are not counted from them (Lexicon)')
PREFIXES = [
    'ו', 'ה', 'ב', 'כ', 'ל', 'מ', 'ש',
    'וה', 'וב', 'וכ', 'ול', 'ומ', 'וש', 'שה', 'שב', 'שכ', 'של', 'שמ', 'כש', 'מה',
    'וכש', 'ושה', 'כשה', 'ומה', 'ושב', 'ושל',
]
TOKEN = re.compile("(?<![א-ת])[א-ת]+(?:[%s][א-ת]+)*[%s]?(?![א-ת])" % (MARKS, MARKS))


def fold(token):
    for mark in MARKS[1:]:
        token = token.replace(mark, "'")
    return token


def count_corpus(path):
    """word -> count, for the tokens that end in פ or ף (marks folded to the apostrophe)."""
    counts = {}
    if path.endswith('.tsv'):  # the counts of an earlier pass, "word<TAB>count", to try the rules quickly
        with open(path, encoding='utf-8') as f:
            for line in f:
                word, _, n = line.rstrip('\n').partition('\t')
                counts[word] = int(n)
        return counts
    opener = gzip.open if path.endswith('.gz') else open
    with opener(path, 'rt', encoding='utf-8', errors='replace') as f:
        for line in f:
            if 'פ' not in line and 'ף' not in line:
                continue
            for m in TOKEN.finditer(line):
                word = fold(m.group())
                if word[-1] in 'פף':
                    counts[word] = counts.get(word, 0) + 1
    return counts


def split_lines(lines):
    """The lines of he.txt as (counted, note, added, rest): the list's own words, the "#added" line, its block
    (words a corpus counted that the list lacked, see engine/Lexicon) and everything from "#generated" on."""
    first = next((i for i, l in enumerate(lines) if l.startswith((ADDED_MARKER, GENERATED_MARKER))), len(lines))
    if first < len(lines) and lines[first].startswith(ADDED_MARKER):
        end = next((i for i in range(first + 1, len(lines)) if lines[i].startswith(GENERATED_MARKER)), len(lines))
        return lines[:first], lines[first], lines[first + 1:end], lines[end:]
    return lines[:first], ADDED_NOTE, [], lines[first:]


def listed(lines):
    """The counted words of he.txt, the added block too: word -> count."""
    counted, _, added, _ = split_lines(lines)
    out = {}
    for line in counted + added:
        word, _, count = line.partition('\t')
        if count:
            out[word] = int(count)
    return out


def kept(counts, listed_words):
    letters = lambda w: len(w.replace("'", ""))
    candidates = {}
    for word, n in counts.items():
        if word[-1] != 'פ' or letters(word) < MIN_LETTERS or word[0] in FINAL_FORMS:
            continue
        if n < (MIN_COUNT_LONG if letters(word) >= LONG_LETTERS else MIN_COUNT):
            continue
        if word.endswith("'") or word.startswith("'"):
            continue
        with_final = word[:-1] + 'ף'
        n_final = max(counts.get(with_final, 0), listed_words.get(with_final, 0))
        if n * QUARTER < n_final:
            continue
        # A word of three letters takes the prefixes too ("ש" + "רופ" is "שרופ", the typo of "שרוף"): only the
        # ones that are clearly the loan word, much used and the commoner of the two forms.
        if letters(word) == MIN_LETTERS and "'" not in word and (n < MIN_COUNT_SHORT or n < SHORT_OVER_FINAL * n_final):
            continue
        candidates[word] = n
    # No word with a prefix of another word that is in: the keyboard reads the prefix.
    known = set(listed_words) | set(candidates)
    out = {}
    for word, n in candidates.items():
        if any(word.startswith(p) and letters(word[len(p):]) >= 2 and word[len(p):] in known for p in PREFIXES):
            continue
        out[word] = n
    return out


def merge(lines, words):
    """The lines of he.txt with [words] in the "#added" block, by count, among the words the other tool put
    there; an earlier run's words (the ones that end in פ) dropped everywhere before."""
    counted, note, added, rest = split_lines(lines)
    counted = [l for l in counted if not l.split('\t', 1)[0].endswith('פ')]
    block = [l for l in added if not l.split('\t', 1)[0].endswith('פ')] + ['%s\t%d' % kv for kv in words.items()]
    block.sort(key=lambda l: (-int(l.split('\t', 1)[1]), l.split('\t', 1)[0]))
    return counted + [note] + block + rest


def main(corpus, dictionary):
    counts = count_corpus(corpus)
    with open(dictionary, encoding='utf-8') as f:
        lines = f.read().split('\n')
    tail = lines[-1] == ''
    if tail:
        lines.pop()
    # The words of the list without an earlier run's: what a prefix may be cut to.
    base = [l for l in lines if not l.split('\t', 1)[0].endswith('פ')]
    words = kept(counts, listed(base))
    merged = merge(lines, words)
    with open(dictionary, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(merged) + ('\n' if tail else ''))
    print('%d words that end in פ added (count >= %d), %d words in all' % (len(words), MIN_COUNT, len(merged)))
    for word, n in sorted(words.items(), key=lambda kv: -kv[1]):
        print('%s\t%d' % (word, n))


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
