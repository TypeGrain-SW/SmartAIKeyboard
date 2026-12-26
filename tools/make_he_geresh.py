#!/usr/bin/env python3
"""
Hebrew words written with a geresh ("צ'יפס", "ג'ינס", "ג'ירפה", "צ'כיה") for app/src/main/assets/dict/he.txt (#761).

The word list from FrequencyWords (hermitdave, OpenSubtitles 2018) lacks them: its tokenizer cut every word
at the apostrophe ("צ'יפס" -> "צ", "יפס"). This tool counts them in the same corpus, the OpenSubtitles 2018
Hebrew text of OPUS (https://opus.nlpl.eu/OpenSubtitles-v2018.php, the file mono/he.txt.gz), so the counts
are on the scale of the list, and adds each word to the counted part of he.txt at its place by count.

The one written form: the ASCII apostrophe ('). It is what the subtitles use (99.9% of the tokens with a
geresh inside), what Hebrew Wikipedia uses (a sample of 600 articles: 2,378 apostrophes, 3 "׳") and what the
Hebrew keyboards of other apps type. The keyboard reads a geresh typed as U+05F3 as the same mark
(engine/Lexicon: a word is looked up with its geresh folded).

Rules, the list's own where there is one (marks counted together: '  ׳  ’):
  * INSIDE: a Hebrew word with one to three marks inside, a letter on each side of each: the geresh of the
    foreign sounds after ג ז צ ץ ת ד ט ח (ג'ינס, צ'יפס, ז'קט, ת'אנק), and the apostrophe of the spoken word
    and of a name after another letter (חבר'ה, אבא'לה, או'בריאן, מק'גיל), the same mark in the text. The
    second is also a stutter or a cut word ("מ'קמרפי", "ס'תכל"), so it is taken with two letters before the
    first mark and a count of at least 100 (five times the cut);
  * AT THE END: a Hebrew word of at least three letters ending in one of the letters that take a geresh
    (ג ד ז ץ ת ט ח) and a mark (קולג', סנדוויץ', פיץ', סמית', ג'ורג'), not after a mark that opens a quote.
    A quote closing a common word ("בית'") looks the same, so the form is kept only when the list's own
    count of the plain word (which the list's tokenizer made of the same text) is at most five times the
    count of the marked form: if the marked form is a fifth of the plain form or more, the plain word is
    mostly this one; a word of the list that is mostly written plain with a closing quote after it
    (דקות', מאוד', להיות') stays out. A plain word the list does not have at all passes;
  * count >= 20 (the list's cut), no word ending in a non-final letter form (the list's cleaning), except פ
    (ג'יפ, צ'יפ, ג'אמפ are words; the other endings are abbreviations or reversed text);
  * the abbreviation points (גב', מס', דר', רח', מר', פרופ', וכו') are no geresh words: left out.

    python tools/make_he_geresh.py he.txt.gz app/src/main/assets/dict/he.txt

Run again, it replaces the words of an earlier run (the only words of the counted part with a mark).
"""
import gzip
import re
import sys

MIN_COUNT = 20
MIN_COUNT_SPOKEN = 100  # five times the cut, for a mark after a letter that takes no geresh
GERESH_LETTERS = 'גזצץתדטח'
END_LETTERS = 'גדזץתטח'  # ץ, not the non-final צ: the list drops words ending in a non-final form
MIN_END_LETTERS = 3
MAX_PLAIN_PER_MARKED = 5
NON_FINAL = 'כמנצ'  # no פ: a loan word ends in it ("ג'יפ", "צ'יפ"); the others are abbreviations ("אח'כ", "ק'מ") or reversed text
MARKS = "'׳’"
GENERATED_MARKER = '#generated'
MAX_MARKS = 3
# Letters with marks between groups of them and perhaps one at the end, standing alone (no letter before or after).
TOKEN = re.compile("(?<![א-ת])[א-ת]+(?:[%s][א-ת]+)*[%s]?(?![א-ת])" % (MARKS, MARKS))
INSIDE_WORD = re.compile("^[א-ת]+(?:'[א-ת]+)+$")
END_WORD = re.compile("^[א-ת]+(?:'[א-ת]+)*[%s]'$" % END_LETTERS)


def fold(token):
    for mark in MARKS[1:]:
        token = token.replace(mark, "'")
    return token


def is_geresh_word(word, opening_mark_before):
    if word.count("'") > MAX_MARKS:
        return False
    if INSIDE_WORD.match(word):
        return True
    # A mark at the end after one that opens a quote ("'קולג'") is a pair of quotes.
    return (not opening_mark_before and END_WORD.match(word) is not None
            and len(word.replace("'", "")) >= MIN_END_LETTERS)


def count_corpus(path):
    counts = {}
    opener = gzip.open if path.endswith('.gz') else open
    with opener(path, 'rt', encoding='utf-8', errors='replace') as f:
        for line in f:
            if "'" not in line and '׳' not in line and '’' not in line:
                continue
            for m in TOKEN.finditer(line):
                word = fold(m.group())
                if "'" not in word:
                    continue
                before = m.start() > 0 and line[m.start() - 1] in MARKS
                if is_geresh_word(word, before):
                    counts[word] = counts.get(word, 0) + 1
    return counts


def plain_counts(lines):
    """The counted part of he.txt without marks: word -> count."""
    cut = next((i for i, l in enumerate(lines) if l.startswith(GENERATED_MARKER)), len(lines))
    plain = {}
    for line in lines[:cut]:
        word, _, count = line.partition('\t')
        if count and "'" not in word:
            plain[word] = int(count)
    return plain


def after_geresh_letters(word):
    """True when every mark inside [word] follows a letter that takes a geresh."""
    return all(part[-1] in GERESH_LETTERS for part in word.split("'")[:-1])


def kept(counts, plain):
    out = {}
    for word, n in counts.items():
        if n < MIN_COUNT or word[-1] in NON_FINAL:
            continue
        # The apostrophe of the spoken word ("חבר'ה") and of a name ("מק'גיל", "או'בריאן"), after another letter,
        # is also a stutter or a cut word ("מ'קמרפי", "ס'תכל"): taken with two letters before it, and often.
        inner = word[:-1] if word.endswith("'") else word
        if not after_geresh_letters(inner) and (n < MIN_COUNT_SPOKEN or len(inner.split("'")[0]) < 2):
            continue
        if word.endswith("'") and plain.get(word[:-1].replace("'", ""), 0) > MAX_PLAIN_PER_MARKED * n:
            continue
        out[word] = n
    return out


def merge(lines, words):
    """The lines of he.txt with [words] added to the counted part, by count; an earlier run's words dropped."""
    cut = next((i for i, l in enumerate(lines) if l.startswith(GENERATED_MARKER)), len(lines))
    counted = [l for l in lines[:cut] if "'" not in l.split('\t', 1)[0]]
    new = sorted(words.items(), key=lambda kv: (-kv[1], kv[0]))
    out = []
    i = 0
    for line in counted:
        count = int(line.split('\t', 1)[1])
        while i < len(new) and new[i][1] > count:
            out.append('%s\t%d' % new[i])
            i += 1
        out.append(line)
    out += ['%s\t%d' % kv for kv in new[i:]]
    return out + lines[cut:]


def main(corpus, dictionary):
    counts = count_corpus(corpus)
    with open(dictionary, encoding='utf-8') as f:
        lines = f.read().split('\n')
    tail = lines[-1] == ''
    if tail:
        lines.pop()
    words = kept(counts, plain_counts(lines))
    merged = merge(lines, words)
    with open(dictionary, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(merged) + ('\n' if tail else ''))
    print('%d words with a geresh added (count >= %d), %d words in all' % (len(words), MIN_COUNT, len(merged)))


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
