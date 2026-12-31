#!/usr/bin/env python3
"""
Brings the names of Tatoeba's stock people down to ordinary text in the app's word pairs (#1119).

    python -I tools/dict_pairs/even_names.py            # what would change
    python -I tools/dict_pairs/even_names.py --write    # writes the <lang>.bigrams.txt

The word pairs (app/src/main/assets/dict/<lang>.bigrams.txt) are counted from Tatoeba, whose example sentences are full
of "Tom" and "Mary": after the start of a sentence "tom" was the second commonest English word. The word lists beside
them (<lang>.txt) are counted from ordinary talk. A name that the pairs have OVER times as often as the word list, or
more, has the count of every pair it ends brought down by that ratio. A pair that comes to nothing is left out, and so
is one with the name less than CALLED times as often as anywhere in ordinary text: "why john" is how Tatoeba's sentences
are made, where "mr john" calls for a name.
What is taken from a word's pairs is kept as two lines for it, counted after the word with no second word
(BigramModel.load): "<s> *<TAB>n" for the counts, "<s> #<TAB>k" for how many different words are left out. So every other
word stays exactly as likely there as it was: without them "Elad" at the start of a sentence became "lead".
The pairs a name starts ("tom is") stay: what follows a name is no reason to offer one.

The names: the first names of tools/wikidata_names that assets/names/<lang>.txt has as a name and nothing else ("Will"
and "Mark" are also words), and STOCK, by hand: forms with an ending or an attached prefix, and Hebrew, which has no
capitals and so no such list. A well-known place that is a first name too (Israel, France) is not one of them: "in israel"
is ordinary text. One of the first names must also make up MANY of all pairs, as John does: a rarer one is offered nowhere
of itself, and is left as it is. Run a second time, it changes nothing.
"""
import argparse
import os

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
ASSETS = os.path.join(ROOT, 'app', 'src', 'main', 'assets')
OVER = 2
CALLED = 10
MANY = 500 / 1e6
KNOWN = 150  # a place with an article in so many Wikipedias or more is well known (Mary in Turkmenistan has 70)
START = '<s>'
OTHERS, KINDS = '*', '#'  # as BigramModel.OTHERS and KINDS
# "Том" is also the volume of a book.
KEPT = {'три тома', 'второй том', 'следующий том'}
# Not "тому": "к тому же" and "тому назад" are ordinary words, and the pairs cannot tell them from the dative of Том.
STOCK = {
    'en': {'tom', 'mary', 'sami', 'yanni', 'layla', 'rima', 'fadil', 'baya', 'ziri', 'skura', 'mennad', 'walid', 'santiago'},
    'ru': {'том', 'тома', 'томом', 'томе', 'мэри'},
    'he': {p + n for n in ('תום', 'טום', 'מרי', 'סמי', 'סאמי') for p in ('', 'ו', 'ל', 'ש', 'ב', 'מ', 'של', 'וש')} - {
        'שמרי'},  # also "keep!", to a woman
}


def read_words(path):
    words = {}
    with open(path, encoding='utf-8') as f:
        for line in f:
            parts = line.split()
            if len(parts) > 1 and parts[1].isdigit():
                words[parts[0]] = int(parts[1])
    return words


def known_places(lang):
    """The places of tools/wikidata_names/places.tsv with an article in KNOWN Wikipedias or more."""
    column = {'ru': 4, 'en': 5, 'he': 6}[lang]
    with open(os.path.join(ROOT, 'tools', 'wikidata_names', 'places.tsv'), encoding='utf-8') as f:
        rows = [line.rstrip('\n').split('\t') for line in f]
    return {row[column].lower() for row in rows if len(row) > column and int(row[3]) >= KNOWN}


def sure_names(lang):
    """The first names that are written with a capital and are no ordinary word and no well-known place."""
    given = os.path.join(ROOT, 'tools', 'wikidata_names', 'given_names_%s.tsv' % lang)
    listed = os.path.join(ASSETS, 'names', '%s.txt' % lang)
    if not (os.path.isfile(given) and os.path.isfile(listed)):
        return set()
    with open(listed, encoding='utf-8') as f:
        sure = {line.strip().lower() for line in f if line[0] not in '#@' and ' ' not in line.strip()}
    with open(given, encoding='utf-8') as f:
        return ({line.split('\t')[0].lower() for line in f} & sure) - known_places(lang)


def even(lines, words, names, stock=None):
    """(the lines of a pair list with the counts of [names] brought down, the ratio of each name that was). One that is not
    of [stock] (None: all are) must make up MANY of the pairs."""
    rows = []
    for line in lines:
        pair, tab, count = line.rpartition('\t')
        rows.append((pair, int(count)) if tab else (line, None))
    counted = {}
    after = {}  # how often each first word stands before a word that is no name
    total = 0
    for pair, n in rows:
        if n is None:
            continue
        first, _, second = pair.rpartition(' ')
        if second in (OTHERS, KINDS):
            continue
        if second in names and pair not in KEPT:
            counted[second] = counted.get(second, 0) + n
        else:
            total += n
            after[first] = after.get(first, 0) + n
    # Both shares are of the words that are no names, which a first run leaves as they are: a second one finds the same.
    everything = sum(n for word, n in words.items() if word not in names)
    ratios = {}
    for name, n in counted.items():
        if name in words:
            ratio = n / total / (words[name] / everything)
            if ratio >= OVER and (stock is None or name in stock or n >= MANY * total):
                ratios[name] = ratio
    if not ratios:
        return list(lines), ratios
    out = []
    taken, left_out = {}, {}
    for pair, n in rows:
        first, _, second = pair.rpartition(' ')
        if n is None or second not in ratios or pair in KEPT:
            out.append((pair, n))
            continue
        less = round(n / ratios[second])
        if less > CALLED * after.get(first, 0) * words[second] / everything:
            out.append((pair, less))
        else:
            less = 0
            left_out[first] = left_out.get(first, 0) + 1
        taken[first] = taken.get(first, 0) + n - less
    # Before the generated pairs of he.bigrams.txt, which the tool that makes them finds by their line.
    return in_order([(first + ' ' + mark, n) for mark, of in ((OTHERS, taken), (KINDS, left_out)) for first, n in of.items() if n]
                    + out), ratios


def in_order(rows):
    """The lines of [rows], by count between two lines without one ("#generated pairs"), which stay where they are."""
    lines, block = [], []
    for row in rows + [(None, None)]:
        if row[1] is not None:
            block.append(row)
            continue
        block.sort(key=lambda r: -r[1])  # keeps the order of equal ones
        lines += ['%s\t%d' % r for r in block]
        block = []
        if row[0] is not None:
            lines.append(row[0])
    return lines


def pairs_of(lines):
    """The lines that are a pair of two words."""
    return [line for line in lines if line.partition('\t')[0].rpartition(' ')[2] not in (OTHERS, KINDS)]


def main():
    parser = argparse.ArgumentParser(description='Brings stock names down in the word pairs (#1119).')
    parser.add_argument('--write', action='store_true')
    args = parser.parse_args()
    for lang, stock in STOCK.items():
        path = os.path.join(ASSETS, 'dict', '%s.bigrams.txt' % lang)
        with open(path, encoding='utf-8', newline='') as f:
            text = f.read()
        end = '\r\n' if '\r\n' in text else '\n'
        lines = text.split(end)
        last = lines.pop() if lines and not lines[-1] else None
        new, ratios = even(lines, read_words(os.path.join(ASSETS, 'dict', '%s.txt' % lang)), stock | sure_names(lang), stock)
        top = sorted(ratios, key=lambda name: -ratios[name])[:8]
        print('%s: %d names, %d of %d pairs left out; %s' % (
            lang, len(ratios), len(pairs_of(lines)) - len(pairs_of(new)), len(lines), ', '.join('%s /%.0f' % (n, ratios[n]) for n in top)))
        if args.write and ratios:
            with open(path, 'w', encoding='utf-8', newline='') as f:
                f.write(end.join(new) + (end if last is not None else ''))


if __name__ == '__main__':
    main()
