"""Builds the proper-noun list of one language (#370): app/src/main/assets/names/<lang>.txt.

The keyboard's dictionaries are lower-cased word counts, so they cannot tell "paris" is written
"Paris". Tatoeba's sentences keep their case: this script counts, for every word of the dictionary,
how often the sentences write it with a capital and how often in lower case, and keeps the words
that are (almost) always written with one.

Usage (Python 3, standard library only):
  python tools/make_proper_nouns.py <lang> <sentences.tsv.bz2> <dict.txt> <out.txt>

  <sentences.tsv.bz2>  Tatoeba's per-language export ("id<TAB>lang<TAB>text"), e.g.
                       https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2
                       (rus, deu, ukr for Russian, German, Ukrainian). Not kept in the repository.
  <dict.txt>           the language's dictionary ("word<TAB>count", most frequent first):
                       app/src/main/assets/dict/<lang>.txt, or a test language's sim/lang/<lang>/dict.txt.

How a word is judged:
  - Every 50th sentence by id is skipped: those are the held-out evaluation sentences
    (app/src/test/resources/eval, sim/lang/*/sentences.txt), so the evals never see their own answers.
  - A use counts only right after another word, with nothing but spaces, a comma, a hyphen or an
    apostrophe between them: never at the start of a sentence, nor after a period, a quote, a dash
    or a bracket, where any word may start with a capital.
  - Words split at apostrophes and hyphens, as the keyboard splits them ("Tom's" is "Tom" + "s").
  - A capital use is a word whose first letter, or a later one, is a capital ("Paris", "McDonald",
    "YouTube"); a word all in capitals ("USA") is not counted at all (abbreviations have their own list).
  - A name, put in by itself: written with a capital in at least SHARE of its counted uses, and at
    least MIN_CAPITAL times (MIN_CAPITAL_ONE_LETTER for a one-letter word: English "I").
  - Offered only (" ?"): written with a capital in at least OFFER_SHARE of its uses and at least
    OFFER_MIN_CAPITAL times, and not one of the OFFER_MIN_RANK most frequent words: a word that is
    also an ordinary word ("Turkey" and "turkey") gets its capital form on the strip, one tap away.
  - The written form is the most frequent capital spelling.
  - DENY lists the words checked by hand that pass the counts but are ordinary words too often in
    everyday text (Tatoeba writes far more about "Tom" than about volumes, "тома").

Per-language rules need no code: English capitalises weekdays, months, languages and nationalities,
and Tatoeba's English does too; Russian writes them in lower case, so they never qualify. German
capitalises every noun, and the same counts capitalise its nouns.
"""
import bz2
import re
import sys
from collections import Counter, defaultdict

SHARE = 0.97
MIN_CAPITAL = 5
MIN_CAPITAL_ONE_LETTER = 1000
OFFER_SHARE = 0.6
OFFER_MIN_CAPITAL = 20
OFFER_MIN_RANK = 1000
HELD_OUT_EVERY = 50

# Words checked by hand: Tatoeba writes them as names, but they are common ordinary words too.
DENY = {
    'ru': {
        'бах',   # "бах!" (bang), an interjection far more often than Bach
        'тома',  # genitive of "том" (volume): "второго тома"
    },
}

WORD = re.compile(r"[^\W\d_]+")
# What may stand between two words for the second to count: spaces, a comma, a hyphen, an apostrophe.
JOINER = re.compile(r"^[ ,]*$|^[-'’]$")


def count(path):
    capital, lower, forms = Counter(), Counter(), defaultdict(Counter)
    with bz2.open(path, 'rt', encoding='utf-8') as f:
        for line in f:
            parts = line.rstrip('\n').split('\t')
            if len(parts) < 3 or not parts[0].isdigit() or int(parts[0]) % HELD_OUT_EVERY == 0:
                continue
            text = parts[2]
            end = None
            for m in WORD.finditer(text):
                token, gap = m.group(), (text[end:m.start()] if end is not None else None)
                end = m.end()
                if gap is None or not JOINER.match(gap):
                    continue
                key = token.lower()
                if token == key:
                    lower[key] += 1
                elif len(token) == 1 or not token.isupper():
                    capital[key] += 1
                    forms[key][token] += 1
    return capital, lower, forms


def main(lang, sentences, dictionary, out):
    rank = {}
    with open(dictionary, encoding='utf-8') as f:
        for i, line in enumerate(f):
            rank.setdefault(line.split('\t', 1)[0].strip(), i)
    capital, lower, forms = count(sentences)
    deny = DENY.get(lang, set())
    names, offers = [], []
    for key, caps in capital.items():
        if key not in rank or key in deny:
            continue
        share = caps / (caps + lower[key])
        form = forms[key].most_common(1)[0][0]
        least = MIN_CAPITAL_ONE_LETTER if len(key) == 1 else MIN_CAPITAL
        if share >= SHARE and caps >= least:
            names.append(form)
        elif share >= OFFER_SHARE and caps >= OFFER_MIN_CAPITAL and rank[key] >= OFFER_MIN_RANK and len(key) > 1:
            offers.append(form)
    lines = sorted([n for n in names] + [o + ' ?' for o in offers], key=lambda s: (s.lower(), s))
    with open(out, 'w', encoding='utf-8', newline='\n') as f:
        f.write('# Proper nouns of "%s" and how they are written (#370; see engine/ProperNouns.kt).\n' % lang)
        f.write('# Generated by tools/make_proper_nouns.py from Tatoeba sentences (CC BY 2.0 FR, https://tatoeba.org/).\n')
        f.write('# A form followed by " ?" is also an ordinary word: only offered, never put in by itself.\n')
        for line in lines:
            f.write(line + '\n')
    print('%s: %d names, %d offered only' % (lang, len(names), len(offers)))


if __name__ == '__main__':
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    main(*sys.argv[1:])
