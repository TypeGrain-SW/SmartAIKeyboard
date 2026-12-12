"""Finds holes in the keyboard's word lists (app/src/main/assets/dict/<lang>.txt) and can fill them (#246).

A hole is a word the dictionary lacks although it has the word's other forms: it has
"безнаказанно" and "безнаказанным" but not "безнаказанность", "замерзнуть" but not "замерзни".
The lists are the FrequencyWords counts of the OpenSubtitles 2018 corpus cut at a count of 20,
so a form rarer than its siblings in the subtitles was cut even when it is an ordinary word.

How the check works (nothing here knows a language; it reads the endings off the dictionary):
1. Every dictionary word is split into a stem and an ending of up to MAX_ENDING letters, in every
   way. The reliability of a rule "ending A -> ending B after the letter L" is the share of the
   dictionary's stems ending in L that take A and also take B (counted when enough stems take A).
2. Each present form of a stem votes for an ending the stem lacks, with the reliability of its
   rule. A candidate needs MIN_SUPPORT votes, one of them strong, and a belief of 1 - the product of
   (1 - reliability) over its votes: the chance that not one of the rules holds for this stem.
3. With --full (the uncut FrequencyWords list of the same corpus: the same source and license as
   the dictionary), a candidate is a hole only when the corpus has it often enough. A candidate is
   left out when a dictionary word one edit away, or one that starts with it, is NEIGHBOUR_RATIO
   times more common in the corpus: then it is more likely a typo or a cut word, and as a known
   word it would hide that typo (the dictionary's own cleaning dropped such words). Known
   misspellings (assets/misspell), the evaluation's held-out rare words
   (app/src/test/resources/eval/heldout_<lang>.txt: words the dictionary must not know, so that
   the harm measurement stays comparable; also when spelled with "е" for "ё" or back) and the
   reviewed rejects in dict_holes_rejected.txt are
   never holes. Without --full only the morphology is checked, more strictly; that list is for
   reading and is never written.

The settings are per language (PROFILES): Russian, rich in endings, takes every hole with a
moderate belief; English, Hebrew and any other language only the most certain ones (longer stems,
more common rules, belief 0.9), which were then read through by hand (the rejects file).

A hole is a word the count limit cut, so its corpus count is below the dictionary's lowest count
(the cut, 20); a rarer-than-20 word the corpus has more often was dropped by the list's cleaning on
purpose and is left out. An added word's count is estimated from its related forms, conservatively:
the count of the rarest dictionary form that voted for it, but at most CORPUS_FACTOR times its own
corpus count, and never below the cut. So it is never more common than any form it was found from,
stays among the rarest words (at most 57), and the rarest-word floor the corrector measures unseen
forms against (Inflections) stays the same. A word put at the floor itself would lose to its own
unseen forms (Inflections invents them nearly as likely as the rarest word), and its typos would
not reach it. The words are merged into the list in count order, after the words already there
with the same count.

Run from the repository root:
  python -I tools/dict_holes.py --full <dir>                    # print the holes of en, ru and he
  python -I tools/dict_holes.py --full <dir> --lang ru --write  # add them to assets/dict/ru.txt
  python -I tools/dict_holes.py --lang ru                       # morphology only, no corpus
<dir> holds <lang>_full.txt from https://github.com/hermitdave/FrequencyWords
(content/2018/<lang>/<lang>_full.txt; CC BY-SA 4.0, see app/src/main/assets/dict/NOTICE.txt).
Download it outside the repository; it is only read. --show N prints N holes per language
(default 40, 0 for all); --out <file> writes the whole list ("word<TAB>corpus count<TAB>belief<TAB>
estimated count<TAB>forms it was found from"). Only words with their corpus count are evidence, so the words it added
never vouch for more: run it again after --write and it finds nothing new to add.
"""
import argparse
import bisect
import os
import sys
from collections import defaultdict, namedtuple

DICT_DIR = os.path.join('app', 'src', 'main', 'assets', 'dict')
MISSPELL_DIR = os.path.join('app', 'src', 'main', 'assets', 'misspell')
HELDOUT_DIR = os.path.join('app', 'src', 'test', 'resources', 'eval')
REJECTED = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'dict_holes_rejected.txt')

MAX_ENDING = 4          # longest ending, in letters
MIN_VOTE = 0.1          # least reliability of a rule that votes for a hole
MIN_SUPPORT = 2         # present forms that must vote for a hole
NEIGHBOUR_RATIO = 50    # a one-edit or longer dictionary word this many times more common drops a hole
CORPUS_FACTOR = 3       # an added word's count is at most this many times its corpus count

# min_stem: shortest stem an ending is changed on; rule_words: fewest stems that take an ending
# before a rule about it counts; top_vote: least reliability of a hole's strongest vote;
# belief: least belief in a hole; corpus: least times the corpus must have it.
Profile = namedtuple('Profile', 'min_stem rule_words top_vote belief corpus')
PROFILES = {
    'ru': Profile(min_stem=3, rule_words=20, top_vote=0.25, belief=0.5, corpus=3),
    'en': Profile(min_stem=5, rule_words=100, top_vote=0.3, belief=0.9, corpus=5),
}
STRICT = Profile(min_stem=4, rule_words=100, top_vote=0.3, belief=0.9, corpus=5)
NO_CORPUS_BELIEF = 0.97  # least belief in a hole without a corpus to confirm it

# Hebrew letters written differently at the end of a word (as Inflections.FINAL_FORMS).
FINAL = {'כ': 'ך', 'מ': 'ם', 'נ': 'ן', 'פ': 'ף', 'צ': 'ץ'}
REGULAR = {v: k for k, v in FINAL.items()}


def regular(word):
    """The word with its final letter forms written as inside a word, so endings compare alike."""
    return ''.join(REGULAR.get(ch, ch) for ch in word)


def final(word):
    """The word with its last letter in its end-of-word form."""
    return word[:-1] + FINAL.get(word[-1], word[-1]) if word else word


def plain(word):
    """The word with "ё" written as "е", as Russian is often typed."""
    return word.replace('ё', 'е')


def read_counts(path, sep):
    counts = {}
    with open(path, encoding='utf-8') as f:
        for line in f:
            parts = line.rstrip('\n').split(sep)
            if len(parts) == 2 and parts[1].strip().isdigit():
                word = parts[0].strip().lower()
                counts[word] = counts.get(word, 0) + int(parts[1])
    return counts


def read_words(path, column=0):
    """The lower-case words in [column] of a file's tab-separated lines; # starts a comment."""
    if not os.path.isfile(path):
        return set()
    with open(path, encoding='utf-8') as f:
        rows = [line.rstrip('\n').split('\t') for line in f if line.strip() and not line.startswith('#')]
    return {row[column].strip().lower() for row in rows if len(row) > column}


def read_rejected(lang):
    if not os.path.isfile(REJECTED):
        return set()
    with open(REJECTED, encoding='utf-8') as f:
        rows = [line.rstrip('\n').split('\t') for line in f if line.strip() and not line.startswith('#')]
    return {row[1].strip() for row in rows if len(row) >= 2 and row[0].strip() == lang}


def stems_of(words, min_stem):
    """{stem: set of endings} of every split of every word."""
    stems = defaultdict(set)
    for w in words:
        for cut in range(max(min_stem, len(w) - MAX_ENDING), len(w) + 1):
            stems[w[:cut]].add(w[cut:])
    return stems


def rules(stems, rule_words):
    """{(last letter, ending A): [(ending B, reliability)]} of every rule A -> B worth a vote."""
    takes = defaultdict(int)
    both = defaultdict(int)
    for stem, endings in stems.items():
        last = stem[-1]
        for a in endings:
            takes[last, a] += 1
        if len(endings) < 2:
            continue
        for a in endings:
            for b in endings:
                if a != b:
                    both[last, a, b] += 1
    out = defaultdict(list)
    for (last, a, b), n in both.items():
        seen = takes[last, a]
        if seen >= rule_words and n / seen >= MIN_VOTE:
            out[last, a].append((b, n / seen))
    return out


def candidates(words, profile, min_belief):
    """{word (regular letters): (belief, [forms it was found from, strongest vote first])}."""
    stems = stems_of(words, profile.min_stem)
    reliable = rules(stems, profile.rule_words)
    found = {}
    for stem, endings in stems.items():
        votes = defaultdict(list)
        for a in endings:
            for b, r in reliable.get((stem[-1], a), ()):
                if b not in endings:
                    votes[b].append((r, stem + a))
        for b, vote in votes.items():
            if len(vote) < MIN_SUPPORT or max(vote)[0] < profile.top_vote:
                continue
            doubt = 1.0
            for r, _ in vote:
                doubt *= 1.0 - r
            belief = 1.0 - doubt
            word = stem + b
            if belief >= min_belief and (word not in found or belief > found[word][0]):
                found[word] = (belief, [form for _, form in sorted(vote, reverse=True)])
    return found


def one_edit(word, alphabet):
    """Every string one deletion, insertion, substitution or swap of neighbours away from [word]."""
    for i in range(len(word) + 1):
        if i < len(word):
            yield word[:i] + word[i + 1:]
            if i + 1 < len(word):
                yield word[:i] + word[i + 1] + word[i] + word[i + 2:]
        for ch in alphabet:
            yield word[:i] + ch + word[i:]
            if i < len(word) and ch != word[i]:
                yield word[:i] + ch + word[i + 1:]


def overshadowed(word, n, known, ordered, alphabet):
    """Whether a dictionary word one edit away from [word], or one that starts with it, is far more common."""
    limit = n * NEIGHBOUR_RATIO
    if any(known.get(e, 0) >= limit for e in one_edit(word, alphabet)):
        return True
    i = bisect.bisect_right(ordered, word)
    while i < len(ordered) and ordered[i].startswith(word):
        if known[ordered[i]] >= limit:
            return True
        i += 1
    return False


def holes(lang, full_dir):
    """Holes [(word, corpus count, belief, forms, estimated count)], most common in the corpus first."""
    app = read_counts(os.path.join(DICT_DIR, f'{lang}.txt'), '\t')
    misspelled = read_words(os.path.join(MISSPELL_DIR, f'{lang}.txt'))
    known = {w: c for w, c in app.items() if w not in misspelled}
    alphabet = sorted({ch for w in known for ch in w if ch.isalpha()})
    profile = PROFILES.get(lang, STRICT)
    corpus = read_counts(os.path.join(full_dir, f'{lang}_full.txt'), ' ') if full_dir else None
    if corpus is not None:
        # Only the corpus's own words are evidence: a word added here has an estimated count, not
        # its corpus count, and must not vouch for more words (no holes built on holes).
        known = {w: c for w, c in known.items() if corpus.get(w) == c}
    floor = min(app.values())
    regular_counts = {regular(w): c for w, c in known.items()}
    found = candidates({regular(w) for w in known if w.isalpha()}, profile,
                       profile.belief if corpus is not None else NO_CORPUS_BELIEF)
    heldout = read_words(os.path.join(HELDOUT_DIR, f'heldout_{lang}.txt'))
    excluded = misspelled | heldout | read_rejected(lang)
    # A held-out word spelled with "е" for "ё" (or back) is the same word to the evaluation.
    heldout_plain = {plain(w) for w in heldout}
    ordered = sorted(known)
    out = []
    for reg, (belief, forms) in found.items():
        word = final(reg)
        if word in app or word in excluded or plain(word) in heldout_plain:
            continue
        rarest_form = min(regular_counts[f] for f in forms)
        if corpus is None:
            out.append((word, 0, belief, [final(f) for f in forms], max(floor, rarest_form)))
            continue
        n = corpus.get(word, 0)
        # n >= floor: the count limit did not cut it, the list's cleaning dropped it on purpose.
        if n < profile.corpus or n >= floor or overshadowed(word, n, known, ordered, alphabet):
            continue
        count = max(floor, min(rarest_form, CORPUS_FACTOR * n))
        out.append((word, n, belief, [final(f) for f in forms], count))
    out.sort(key=lambda h: (-h[1], -h[2], h[0]))
    return out


def write(lang, found):
    """Merges the holes into the dictionary by their estimated counts, after the words with the same count."""
    path = os.path.join(DICT_DIR, f'{lang}.txt')
    with open(path, encoding='utf-8') as f:
        lines = [line.rstrip('\r\n') for line in f if line.strip()]
    rows = [(-int(line.rsplit('\t', 1)[1]), 0, i, line) for i, line in enumerate(lines)]
    rows += [(-h[4], 1, i, f'{h[0]}\t{h[4]}') for i, h in enumerate(sorted(found, key=lambda h: (-h[1], h[0])))]
    rows.sort(key=lambda r: r[:3])
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.writelines(r[3] + '\n' for r in rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('--full', help='folder with the FrequencyWords 2018 <lang>_full.txt lists')
    parser.add_argument('--lang', default='en,ru,he', help='comma-separated languages (default en,ru,he)')
    parser.add_argument('--write', action='store_true', help='add the holes to assets/dict/<lang>.txt (needs --full)')
    parser.add_argument('--show', type=int, default=40, help='holes printed per language (0: all)')
    parser.add_argument('--out', help='write the whole list to this file (one language)')
    args = parser.parse_args()
    langs = [l.strip() for l in args.lang.split(',') if l.strip()]
    if args.write and not args.full:
        parser.error('--write needs --full: a hole is added only when the corpus confirms it')
    if args.out and len(langs) != 1:
        parser.error('--out takes one language')
    if not os.path.isdir(DICT_DIR):
        parser.error('run from the repository root')
    sys.stdout.reconfigure(encoding='utf-8')
    for lang in langs:
        found = holes(lang, args.full)
        print(f'===== {lang}: {len(found)} holes' + ('' if args.full else ' (morphology only, not confirmed)'))
        print('word\tcorpus count\tbelief\testimated count\tforms it was found from')
        for word, n, belief, forms, count in found[:args.show or None]:
            print(f'{word}\t{n}\t{belief:.2f}\t{count}\t' + ' '.join(forms[:6]))
        if args.out:
            with open(args.out, 'w', encoding='utf-8', newline='\n') as f:
                f.writelines(f'{w}\t{n}\t{b:.2f}\t{c}\t{" ".join(forms)}\n' for w, n, b, forms, c in found)
        if args.write:
            write(lang, found)
            print(f'added {len(found)} words to {lang}.txt')


if __name__ == '__main__':
    main()
