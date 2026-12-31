#!/usr/bin/env python3
"""
Puts real words the cleaning took for typos back into a word list, app/src/main/assets/dict/<lang>.txt (#788).

The lists are cut from the full FrequencyWords 2018 lists at a count of 20, and the first cleaning then took out
every rare word one letter away from a far more common one ("halve" next to "have", "прядке" next to "порядке") and
words that look like two common ones written together ("washer", "whatnot"). Most of those are typos, some are words.
<lang>.txt next to this script holds the ones read by hand, "word<TAB>count", each with its own count of the full
list. So after a rebuild or a new cleaning of a list, run this with --write: no rule drops them for good.

    python -I tools/dict_kept/keep_words.py en            # what is missing; ends with 1 when something is
    python -I tools/dict_kept/keep_words.py en --write    # write en.txt

Run on its own output it changes nothing. Run it before tools/dict_paradigms (it makes forms of the words it finds)
and tools/make_proper_nouns.py. Only the counted lines, above the first line that starts with "#", are changed; a
word another tool had added below them is taken out there, as it is counted now.
"""
import argparse
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
DICT = REPO / 'app/src/main/assets/dict'


def read_lines(path):
    with open(path, encoding='utf-8', newline='') as f:
        return f.read().splitlines()


def read_kept(path):
    """{word: count} of the lines "word<TAB>count"; "#" starts a comment."""
    out = {}
    for line in read_lines(path):
        line = line.split('#')[0].strip()
        if line:
            word, count = line.split('\t')
            if word in out:
                raise ValueError(f'{path}: "{word}" twice')
            out[word] = int(count)
    return out


def with_kept(lines, kept):
    """[lines] of a word list with the [kept] words among its counted lines, by count, and the words it lacked."""
    own = next((i for i, line in enumerate(lines) if line.startswith('#')), len(lines))
    counted = [line.split('\t') for line in lines[:own]]
    known = {word for word, _ in counted}
    missing = {w: c for w, c in kept.items() if w not in known}
    merged = sorted([(w, int(c)) for w, c in counted] + list(missing.items()), key=lambda wc: -wc[1])
    rest = [line for line in lines[own:] if line.startswith('#') or line.split('\t')[0] not in missing]
    return [f'{w}\t{c}' for w, c in merged] + rest, missing


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[1])
    parser.add_argument('lang')
    parser.add_argument('--write', action='store_true')
    args = parser.parse_args()
    sys.stdout.reconfigure(encoding='utf-8')
    path = DICT / f'{args.lang}.txt'
    kept = read_kept(HERE / f'{args.lang}.txt')
    misspelt = {line.split('\t')[0] for line in read_lines(REPO / f'app/src/main/assets/misspell/{args.lang}.txt')}
    if misspelt & set(kept):
        sys.exit(f'in the misspellings table too: {sorted(misspelt & set(kept))}')
    lines, missing = with_kept(read_lines(path), kept)
    print(f'{args.lang}: {len(kept)} words kept by hand, {len(missing)} missing from the list')
    if args.write and missing:
        with open(path, 'w', encoding='utf-8', newline='') as f:
            f.write('\n'.join(lines) + '\n')
        return 0
    if missing:
        print(' '.join(missing))
    return 1 if missing else 0


if __name__ == '__main__':
    sys.exit(main())
