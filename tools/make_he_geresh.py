#!/usr/bin/env python3
"""
Hebrew words written with a geresh ("צ'יפס", "ג'ינס", "ג'ירפה", "צ'כיה") for app/src/main/assets/dict/he.txt (#761).

The word list from FrequencyWords (hermitdave, OpenSubtitles 2018) lacks them: its tokenizer cut every word
at the apostrophe ("צ'יפס" -> "צ", "יפס"). This tool counts them in the same corpus, the OpenSubtitles 2018
Hebrew text of OPUS (https://opus.nlpl.eu/OpenSubtitles-v2018.php, the file mono/he.txt.gz), so the counts
are on the scale of the list, and writes them to the "#added" block of he.txt, between the list's own counted words
and the "#generated" block, by count: the shares of the own words are not counted from them (engine/Lexicon).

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
  * count >= 20 (the list's cut), no word ending in the non-final forms כ מ נ צ (the list's cleaning); a word
    ending in פ ("ג'יפ", "צ'יפ") is tools/make_he_pe.py's (#868);
  * the mark is in one place of a skeleton (the letters without it): a variant of less than a fifth of the
    commonest one is a mistyped or cut word ("ח'ברה", "חב'רה" for "חבר'ה"); a final-form letter is only the last
    letter of the word ("צי'ף", "גו'ן", "ןו'ג" are not words);
  * the second kind of mark (after a letter that takes no geresh) only on a word the list has plain ("חבר'ה" for
    "חברה"): "אנ'לא", "יוד'ע" are a word and a slip; after ת ד ט ח at least two letters follow, and the plain word is
    not commoner ("חת'כת", "סת'כל"); a single letter before the mark needs a count of 100 ("ת'צמו");
  * a mark at the end needs a count of 100 (500 when the list has the plain word, and then the plain word at most
    five times its count): "ספירות'", "דולות'", "הבלוטות'" are quotes; a short word (four letters or less) is not
    taken when the plain word is ten times as common;
  * the abbreviation points (גב', מס', דר', רח', מר', פרופ', וכו', ד'ר, ד'ש, ט'ש) and the words a prefix makes of
    them ("לד'ר", "מרח'") are no geresh words: left out;
  * HAND_WORDS: words the subtitles have too rarely at the cut and people write ("צ'ולנט", "סח'נין", "מע'אר", "בז'",
    "ברוגז'", "ג'מוס"), at the cut count.

  * FILM_NAMES: the heroes of films. The subtitles have Jack and John seven times as often as דוד, the commonest first name
    of the list's own Hebrew ones, and typing "ג" offered them right after "גם" (#1119): none counts for more than דוד does.

    python tools/make_he_geresh.py he.txt.gz app/src/main/assets/dict/he.txt

Run again, it replaces the words of an earlier run (the words of the block with a mark that do not end in פ).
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
MAX_PLAIN_SHORT = 10  # a word of four letters or less: the plain word may be at most this many times its count
MAX_VARIANT_RATIO = 5  # a word with the mark in another place than the commonest is kept to a fifth of its count
MIN_COUNT_END = 100  # a mark at the end: the count it needs
MIN_COUNT_PIECE = 300  # a single letter after a ת ד ט ח mark ("הת'ר"): the count it needs
# The second kind of mark on a word the list lacks plain: Mc and Mac names ("מק'קיי"), and the affectionate -לה ("סבא'לה").
SPOKEN_NAME = re.compile("^[והבכלמש]{0,2}(?:מק|מאק)'|[א-ת]{3,}'לה$")
# Everyday words with a cut or stuttered ת: the corpus has them 270 times, the plain word 500 ("חתכת", "סתכל").
NOT_WORDS = {"חת'כת", "סת'כל"}
FINAL_FORMS = 'ךםןףץ'
NON_FINAL = 'כמנפצ'  # as LanguageRules.isPlausibleSpelling: a word ending so is no word; the ones that end in פ are tools/make_he_pe.py's (#868)
PREFIXES = ['ו', 'ה', 'ב', 'כ', 'ל', 'מ', 'ש', 'וה', 'וב', 'וכ', 'ול', 'ומ', 'וש', 'שה', 'שב', 'שכ', 'של', 'שמ', 'כש', 'מה']
# The abbreviation points and the pieces of them, with the quote or the apostrophe written for the gershayim.
ABBREVIATIONS = {"ד'ר", "ד'ש", "ט'ש", "רח'", "מח'", "גב'", "מס'", "דר'", "מר'", "פרופ'", "וכו'", "עמ'", "כ'"}
# Words the subtitles lack at the corpus's cut and people write: foods, places of Israel. Counted as the cut.
HAND_WORDS = {"צ'ולנט": 20, "סח'נין": 20, "מע'אר": 20, "בז'": 20, "ברוגז'": 20, "ג'מוס": 20}
FILM_NAMES = {"ג'ק", "ג'ון", "ג'ו", "ג'יי", "ג'יימס", "ג'ימי", "ג'ים", "ג'יין", "צ'ארלי"}
HEBREW_NAME = 'דוד'
ADDED_MARKER = '#added'
ADDED_NOTE = ('#added by tools/make_he_geresh.py, tools/make_he_pe.py and tools/make_he_spoken.py (#761, #868, #1065): words the '
              'corpus has too rarely or cut, with their counts; the shares of the other words are not counted from them (Lexicon)')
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


def split_lines(lines):
    """The lines of he.txt as (counted, added, rest): the corpus's words, the block that starts with the
    ADDED_MARKER line (without it), and everything from the GENERATED_MARKER line on."""
    first = next((i for i, l in enumerate(lines) if l.startswith((ADDED_MARKER, GENERATED_MARKER))), len(lines))
    counted = lines[:first]
    if first < len(lines) and lines[first].startswith(ADDED_MARKER):
        end = next((i for i in range(first + 1, len(lines)) if lines[i].startswith(GENERATED_MARKER)), len(lines))
        return counted, lines[first + 1:end], lines[end:]
    return counted, [], lines[first:]


def plain_counts(lines):
    """The counted part of he.txt without marks: word -> count."""
    plain = {}
    for line in split_lines(lines)[0]:
        word, _, count = line.partition('\t')
        if count and "'" not in word:
            plain[word] = int(count)
    return plain


def after_geresh_letters(word):
    """True when every mark inside [word] follows a letter that takes a geresh."""
    return all(part[-1] in GERESH_LETTERS for part in word.split("'")[:-1])


def skeleton(word):
    return word.replace("'", '')


def final_misplaced(word):
    """A final-form letter anywhere but the last letter of the word (a reversed word: "ןו'ג"), or alone after a mark
    that follows a letter taking no geresh: the mark in the wrong place ("צי'ף", "גו'ן", "גי'ם", "רי'ץ" for
    "צ'יף", "ג'ון", "ג'ים", "ר'יץ"). After a letter that takes one it is a word ("ג'ף", "ג'ן", "קיטצ'ן")."""
    core = word[:-1] if word.endswith("'") else word
    parts = core.split("'")
    return any(ch in FINAL_FORMS and i != len(core) - 1 for i, ch in enumerate(core)) or \
        any(len(parts[i]) == 1 and parts[i] in FINAL_FORMS and parts[i - 1][-1] not in GERESH_LETTERS for i in range(1, len(parts)))


def bases(word):
    """[word] with each run of prefix letters taken off its start ("ולד'ר" -> "לד'ר", "ד'ר")."""
    out = []
    while True:
        p = next((p for p in sorted(PREFIXES, key=len, reverse=True) if word.startswith(p) and len(word) - len(p) >= 3), None)
        if p is None:
            return out
        word = word[len(p):]
        out.append(word)


def kept(counts, plain):
    # A skeleton (the letters without the marks) with the mark in more than one place is one word with the mark in
    # one of them: "חבר'ה" 103,000, "ח'ברה" 960 and "חב'רה" 115 are the first; the marks of the rest are cut words.
    top = {}
    for word, n in counts.items():
        top[skeleton(word)] = max(top.get(skeleton(word), 0), n)
    out = {}
    for word, n in counts.items():
        if n < MIN_COUNT or word[-1] in NON_FINAL or final_misplaced(word):
            continue
        if n * MAX_VARIANT_RATIO < top[skeleton(word)]:
            continue
        stem = skeleton(word)
        listed = plain.get(stem, 0)
        # The apostrophe of the spoken word ("חבר'ה") and of a name ("מק'גיל", "או'בריאן"), after another letter,
        # is also a stutter or a cut word ("מ'קמרפי", "ס'תכל"): taken with two letters before it, and often, and
        # only for a word the list has (the spoken form of it): "אנ'לא" is no word.
        inner = word[:-1] if word.endswith("'") else word
        if not after_geresh_letters(inner) and (n < MIN_COUNT_SPOKEN or len(inner.split("'")[0]) < 2
                                                or (listed == 0 and not SPOKEN_NAME.search(word))):
            continue
        if word in NOT_WORDS:
            continue
        if word.endswith("'"):
            # A closing quote after a common word looks the same ("ספירות'", "דולות'"): taken with MIN_COUNT_END,
            # and when the list has the plain word, only if it is at most five times as common ("דקות'", "מאוד'").
            if n < MIN_COUNT_END or (listed and listed > MAX_PLAIN_PER_MARKED * n):
                continue
        else:
            # ת ד ט ח are the th, dh and kh of names ("ת'ומס", "הת'ר"): not with one letter after the mark unless the
            # word is much used ("ת'ן", "ט'ש", "יוד'ע" are pieces and abbreviations), and a single letter before it
            # ("ת'צמו") is a stutter unless it is a name of the subtitles: much used.
            parts = word.split("'")
            if any(parts[i][-1] in 'תדטח' and ((len(parts[i + 1]) < 2 and n < MIN_COUNT_PIECE)
                                                or (i == 0 and len(parts[0]) == 1 and n < MIN_COUNT_SPOKEN))
                   for i in range(len(parts) - 1)):
                continue
            # A short word with a mark is mostly a plain short word cut ("ג'ם" for "גם").
            if len(stem) <= 4 and listed > MAX_PLAIN_SHORT * n:
                continue
        if word in ABBREVIATIONS or any(b in ABBREVIATIONS for b in bases(word)):
            continue
        out[word] = n
    out.update({w: n for w, n in HAND_WORDS.items() if w not in out})
    return out


def cap_names(words, plain):
    """[words] with none of FILM_NAMES commoner than HEBREW_NAME."""
    return {w: min(n, plain[HEBREW_NAME]) if w in FILM_NAMES else n for w, n in words.items()}


def merge(lines, words):
    """The lines of he.txt with [words] in the ADDED block, by count, and no word of an earlier run (a word with a
    mark that does not end in פ: tools/make_he_pe.py has those) in the counted part or the block."""
    counted, added, rest = split_lines(lines)
    own = lambda l: "'" in l.split('\t', 1)[0] and not l.split('\t', 1)[0].endswith('פ')
    counted = [l for l in counted if not own(l)]
    block = [l for l in added if not own(l)] + ['%s\t%d' % kv for kv in words.items()]
    block.sort(key=lambda l: (-int(l.split('\t', 1)[1]), l.split('\t', 1)[0]))
    return counted + [ADDED_NOTE] + block + rest


def main(corpus, dictionary):
    counts = count_corpus(corpus)
    with open(dictionary, encoding='utf-8') as f:
        lines = f.read().split('\n')
    tail = lines[-1] == ''
    if tail:
        lines.pop()
    plain = plain_counts(lines)
    words = cap_names(kept(counts, plain), plain)
    merged = merge(lines, words)
    with open(dictionary, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(merged) + ('\n' if tail else ''))
    print('%d words with a geresh added (count >= %d), %d words in all' % (len(words), MIN_COUNT, len(merged)))


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
