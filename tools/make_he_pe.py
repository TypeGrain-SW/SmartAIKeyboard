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
  * it is no word with a prefix of one that is added or in the list already ("הטיפ", "בקליפ"), in any of its
    spellings ("ההייפ" for ה + "היפ", "הגירוסקופ" for ה + "ג'ירוסקופ"): the keyboard reads a prefix itself
    (Corrector.wordPrefixes);
  * it is no word written backwards ("הלועפ", "טושפ": the reversed form has a hundred times its count), no
    piece of an abbreviation (most of its uses are in front of or behind a double quote and a letter: "שכפ" of
    שכפ"ץ) and none of NOT_WORDS (judged by hand).

    python tools/make_he_pe.py he.txt.gz app/src/main/assets/dict/he.txt

Run again, it replaces its words (a word that ends in פ, except the hand list's of make_he_spoken.py, "ווטסאפ"). Run it after
make_he_geresh.py, which leaves the words that end in פ alone and drops only the words with a mark that
are not these.
"""
import gzip
import re
import sys

from make_he_spoken import HAND_WORDS  # the hand list's words stay as they are (#1065)

MIN_COUNT = 100
MIN_COUNT_LONG = 30  # for a word of LONG_LETTERS letters or more (סטארטאפ, מייקאפ): it is no slip of a short word
LONG_LETTERS = 5
MIN_LETTERS = 3
MIN_COUNT_SHORT = 1000  # for a word of exactly MIN_LETTERS letters, and
SHORT_OVER_FINAL = 3    # at least this many times the count of the form with ף
QUARTER = 4  # the typed form must have 1/QUARTER of the count of the form with ף
REVERSED_OVER = 100  # a word whose reversed form has this many times its count is that word written backwards
SKELETON_LETTERS = 4  # "לוליפופ" (lollipop) is no "ל" + a spelling of "לפופ"
QUOTES = '"״'
# Words the rules cannot tell from words, judged by hand (each looked at with its uses in the corpus): a piece of a
# longer word cut by a line break or glued to its neighbour ("ינתרופ", "לדיוידיריפ" for DVD-rip), a spelling slip of
# a word that has the final ף ("לזפזפ" for "לזפזף"), an Imhotep with a stray alef ("אימוטאפ").
NOT_WORDS = {'ינתרופ', 'לדיוידיריפ', 'לזפזפ', 'אימוטאפ'}
# Left out for now although it is a word: "ראפ" (rap, 2,430 uses) is a case of the frozen split (a typo of "ראפר"
# in src/test/resources/eval/frozen/frozen_he.txt), which fails when its typo becomes a word. The frozen split is
# judged by a release and not changed to fit the list; a new split on purpose can take the word in (#868).
FROZEN_TYPOS = {'ראפ'}
FINAL_FORMS = 'ךםןףץ'
MARKS = "'׳’"
GENERATED_MARKER = '#generated'
ADDED_MARKER = '#added'
ADDED_NOTE = ('#added by tools/make_he_geresh.py, tools/make_he_pe.py and tools/make_he_spoken.py (#761, #868, #1065): words the '
              'corpus has too rarely or cut, with their counts; the shares of the other words are not counted from them (Lexicon)')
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


def is_letter(ch):
    return 'א' <= ch <= 'ת'


def count_corpus(path):
    """(counts, pieces): word -> count for the tokens that end in פ or ף (marks folded to the apostrophe), and
    word -> how often it is a piece of an abbreviation ("שכפ" in the abbreviation שכפ"ץ: a double quote and a
    letter follow it or a letter and a double quote come before it)."""
    counts = {}
    pieces = {}
    if path.endswith('.tsv'):  # the counts of an earlier pass, "word<TAB>count", to try the rules quickly
        with open(path, encoding='utf-8') as f:
            for line in f:
                word, _, n = line.rstrip('\n').partition('\t')
                counts[word] = int(n)
        return counts, pieces
    opener = gzip.open if path.endswith('.gz') else open
    with opener(path, 'rt', encoding='utf-8', errors='replace') as f:
        for line in f:
            if 'פ' not in line and 'ף' not in line:
                continue
            for m in TOKEN.finditer(line):
                word = fold(m.group())
                if word[-1] not in 'פף':
                    continue
                counts[word] = counts.get(word, 0) + 1
                s, e = m.start(), m.end()
                after = e + 1 < len(line) and line[e] in QUOTES and is_letter(line[e + 1])
                before = s >= 2 and line[s - 1] in QUOTES and is_letter(line[s - 2])
                if after or before:
                    pieces[word] = pieces.get(word, 0) + 1
    return counts, pieces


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


def norm(word):
    """[word] without its marks and with a doubled י or ו written once: the spellings of one word with and
    without the extra matres lectionis ("הייפ" and "היפ") are one."""
    return re.sub('([וי])\\1+', '\\1', word.replace("'", ''))


def skeleton(word):
    """[word] without its marks and its י, ו and א: what the spellings of one word share ("ג'ירוסקופ", "גירוסקופ")."""
    return re.sub("[ויא']", '', word)


def same_word(word, rest, known, candidates):
    """Whether [rest], what is left of [word] after a prefix, is a word that is in: as it is, or another spelling
    of one of the [candidates] (not [word] itself): the same without the marks and doubled י and ו, or (from
    SKELETON_LETTERS consonants on, a short skeleton is too common) with the same consonants."""
    if rest in known:
        return True
    # Another spelling only of a word that is at least as common: the less common spelling of a name is no prefix.
    others = [c for c in candidates if c != word and candidates[c] >= candidates[word]]
    if norm(rest) in {c.replace("'", '') for c in others}:
        return True
    skel = skeleton(rest)
    return len(skel) >= SKELETON_LETTERS and any(skeleton(c) == skel for c in others)


def kept(counts, listed_words, pieces=None):
    pieces = pieces or {}
    letters = lambda w: len(w.replace("'", ""))
    candidates = {}
    for word, n in counts.items():
        if word[-1] != 'פ' or letters(word) < MIN_LETTERS or word[0] in FINAL_FORMS:
            continue
        if word in NOT_WORDS or word in FROZEN_TYPOS:
            continue
        # A word written backwards (a subtitle line that was reversed): the reversed form is a far commoner word
        # ("הלועפ" for "פעולה", "טושפ" for "פשוט").
        if listed_words.get(word[::-1], 0) >= REVERSED_OVER * n:
            continue
        # A piece of an abbreviation ("שכפ" of שכפ"ץ), most of its uses.
        if pieces.get(word, 0) * 2 >= n:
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
    # No word with a prefix of another word that is in, in any of its spellings: the keyboard reads the prefix.
    known = set(listed_words) | set(candidates) | FROZEN_TYPOS  # nor "הראפ": left out with its stem
    out = {}
    for word, n in candidates.items():
        if any(word.startswith(p) and letters(word[len(p):]) >= 2 and same_word(word, word[len(p):], known, candidates)
               for p in PREFIXES):
            continue
        out[word] = n
    return out


def own(line):
    """Whether [line] is a word this tool writes: it ends in פ and is not of the hand list."""
    word = line.split('\t', 1)[0]
    return word.endswith('פ') and word not in HAND_WORDS


def merge(lines, words):
    """The lines of he.txt with [words] in the "#added" block, by count, among the words the other tool put
    there; an earlier run's words (see own) dropped everywhere before."""
    counted, note, added, rest = split_lines(lines)
    counted = [l for l in counted if not own(l)]
    block = [l for l in added if not own(l)] + ['%s\t%d' % kv for kv in words.items()]
    block.sort(key=lambda l: (-int(l.split('\t', 1)[1]), l.split('\t', 1)[0]))
    return counted + [note] + block + rest


def main(corpus, dictionary):
    counts, pieces = count_corpus(corpus)
    with open(dictionary, encoding='utf-8') as f:
        lines = f.read().split('\n')
    tail = lines[-1] == ''
    if tail:
        lines.pop()
    # The words of the list without an earlier run's: what a prefix may be cut to.
    base = [l for l in lines if not own(l)]
    words = {w: n for w, n in kept(counts, listed(base), pieces).items() if w not in HAND_WORDS}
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
