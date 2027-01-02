"""Long speech in one listening (#1221): makes long recordings of short ones, and counts what is lost where it is cut.

  python long_check.py make <list.json> <folder>      long WAV files and lists for OwnSpeechBench.kt
  python long_check.py count <folder>                  after the bench wrote <list>.tsv beside each list (option marks)

The list is the one of air_check.ps1 ({"f", "raw", "dur", "g"}). A long recording joins sentences of women or of men
(the sets used do not say who spoke, so it is not one speaker) up to 30, 60, 120 or 300 s: "pauses" with 1.2 s of
silence between them, "dense" with no silence over 0.4 s anywhere. "single" has the same sentences one by one: what
the model gets wrong anyway.
"""
import array, json, math, os, random, sys, unicodedata, re, wave

RATE = 16000
LENGTHS = {30: 4, 60: 3, 120: 2, 300: 1}


def read(path):
    with wave.open(path) as w:
        return array.array('h', w.readframes(w.getnframes()))


def write(path, samples):
    with wave.open(path, 'wb') as w:
        w.setparams((1, 2, RATE, 0, 'NONE', ''))
        w.writeframes(samples.tobytes())


def level(samples):
    """-18 dBFS on average, peaks bent under -1 dBFS: as air_check.ps1 plays them."""
    rms = math.sqrt(sum(v * v for v in samples) / len(samples) + 1)
    gain = 10 ** (-18 / 20) * 32768 / rms
    knee, top = 10 ** (-3 / 20) * 32768, 10 ** (-1 / 20) * 32768
    def bend(v):
        a = abs(v)
        return v if a <= knee else math.copysign(knee + (top - knee) * math.tanh((a - knee) / (top - knee)), v)
    return array.array('h', (int(bend(v * gain)) for v in samples))


def tighten(samples, most=0.4):
    """No silence longer than [most] seconds, none at the ends: silence is 40 dB under the loudest 10 ms."""
    step = RATE // 100
    power = [sum(v * v for v in samples[i:i + step]) / step for i in range(0, len(samples) - step + 1, step)]
    quiet = max(power) * 1e-4
    keep, run = array.array('h'), []
    for n, p in enumerate(power):
        block = samples[n * step:(n + 1) * step]
        if p < quiet:
            run.append(block)
            continue
        if keep:
            for b in run[:int(most * 100)]:
                keep.extend(b)
        run = []
        keep.extend(block)
    return keep


def make(listing, folder):
    entries = [e for e in json.load(open(listing, encoding='utf-8')) if e.get('set', 'main') == 'main' and e['dur'] < 15]
    os.makedirs(folder, exist_ok=True)
    rnd = random.Random(1221)
    lists = {'pauses': [], 'dense': [], 'single': []}
    singles = set()
    # women and men in turn, where the set has enough of both for the longest recording
    seconds_of = {}
    for e in entries:
        seconds_of[e.get('g', '')] = seconds_of.get(e.get('g', ''), 0) + e['dur']
    genders = sorted(g for g, s in seconds_of.items() if s >= max(LENGTHS)) or [max(seconds_of, key=seconds_of.get)]
    for seconds, count in LENGTHS.items():
        for n in range(count):
            pool = [e for e in entries if e.get('g', '') == genders[n % len(genders)]]
            assert sum(e['dur'] for e in pool) >= seconds, 'not enough recordings'
            rnd.shuffle(pool)
            chosen, total = [], 0
            for e in pool:
                if total >= seconds:
                    break
                chosen.append(e)
                total += e['dur']
            text = ' '.join(e['raw'] for e in chosen)
            for kind in ('pauses', 'dense'):
                sound = array.array('h')
                for e in chosen:
                    part = level(read(e['f']))
                    if kind == 'dense':
                        part = tighten(part)
                    sound.extend(part)
                    sound.extend(array.array('h', bytes(2 * int(RATE * (1.2 if kind == 'pauses' else 0.2)))))
                path = os.path.abspath(os.path.join(folder, f'{kind}{seconds}_{n}.wav'))
                write(path, sound)
                lists[kind].append(f'{path}\t{text}')
            for e in chosen:
                if e['f'] not in singles:
                    singles.add(e['f'])
                    path = os.path.abspath(os.path.join(folder, 'single_' + os.path.basename(e['f'])))
                    write(path, level(read(e['f'])))
                    lists['single'].append(f'{path}\t{e["raw"]}')
    for kind, lines in lists.items():
        open(os.path.join(folder, kind + '.txt'), 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
        print(kind, len(lines))


def words(text):
    t = unicodedata.normalize('NFKD', text.lower())
    t = ''.join(c for c in t if unicodedata.category(c) != 'Mn' or c == '\u0306')
    t = unicodedata.normalize('NFC', t)
    t = re.sub(r'(?<=\w)[\'\u2019`\u05f3\u05f4"\u201c\u201d](?=\w)', '', t)
    return [w for w in re.split(r'[^\w]+|_', t) if w]


def align(right, said):
    """The errors as (kind, place in said)."""
    rows = [list(range(len(said) + 1))]
    for i, x in enumerate(right):
        row = [i + 1]
        for j, y in enumerate(said):
            row.append(min(rows[i][j + 1] + 1, row[j] + 1, rows[i][j] + (x != y)))
        rows.append(row)
    i, j, errors = len(right), len(said), []
    while i or j:
        if i and j and rows[i][j] == rows[i - 1][j - 1] + (right[i - 1] != said[j - 1]):
            if right[i - 1] != said[j - 1]:
                errors.append(('changed', j - 1))
            i, j = i - 1, j - 1
        elif i and rows[i][j] == rows[i - 1][j] + 1:
            errors.append(('lost', j))
            i -= 1
        else:
            errors.append(('added', j - 1))
            j -= 1
    return errors


def count(folder):
    for kind in ('single', 'pauses', 'dense'):
        path = os.path.join(folder, kind + '.tsv')
        if not os.path.exists(path):
            continue
        by = {}
        results = open(path, encoding='utf-8').read().splitlines()
        planned = open(os.path.join(folder, kind + '.txt'), encoding='utf-8').read().splitlines()
        if len(results) != len(planned):
            sys.exit(f'{kind}: {len(results)} results for {len(planned)} recordings: the run did not end')
        for line, name in zip(results, planned):
            text, written = (line.rstrip('\n').split('\t') + [''])[:2]
            length = 'single' if kind == 'single' else re.search(r'(\d+)_\d+\.wav', name).group(1)
            said, cuts = [], []
            for n, piece in enumerate(written.split('\u00a6')):
                if n:
                    cuts.append(len(said))
                said += words(piece)
            right = words(text)
            s = by.setdefault(length, dict(words=0, wrong=0, cuts=0, lost=0, doubled=0, changed=0, empty=0))
            s['words'] += len(right)
            s['cuts'] += len(cuts)
            s['empty'] += not said
            for what, at in align(right, said):
                s['wrong'] += 1
                # at a cut: the word before or after it, or a word missing exactly there
                if any(c - 1 <= at <= c for c in cuts):
                    if what == 'added':
                        what = 'doubled' if 0 <= at < len(said) and said[at] in said[max(0, at - 2):at] + said[at + 1:at + 3] else 'changed'
                    s[what if what != 'added' else 'changed'] += 1
        for length, s in by.items():
            print(f"{kind}\t{length}\twords {s['words']}\twrong {100 * s['wrong'] / s['words']:.1f} %\tcuts {s['cuts']}"
                  f"\tat cuts: lost {s['lost']}, doubled {s['doubled']}, changed {s['changed']}\tnothing written {s['empty']}")


if __name__ == '__main__':
    make(*sys.argv[2:4]) if sys.argv[1] == 'make' else count(sys.argv[2])
