"""Loudness and noise (#1221), from files: the same sentences at several levels and under several noises.

  python noise_check.py <list.json> <folder> <count> noise=<name>:<WAV> ...

writes for each condition a list for OwnSpeechBench.kt (<folder>/<condition>.txt) and its WAV files: "level-40" to
"level-10" (dBFS on average), "clipped" (20 dB too loud, cut off), and "<noise>-snr20" to "-snr0", speech at -18 dBFS
that many dB above the noise. "<name>:other" as a noise is another sentence of the list, a second speaker. The noise is
the same in every run.
"""
import array, json, math, os, random, sys, wave

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from long_check import level, read, write

LEVELS = (-40, -32, -25, -18, -10)
SNRS = (20, 15, 10, 5, 0)


def rms(samples):
    return math.sqrt(sum(v * v for v in samples) / len(samples) + 1e-9)


def scale(samples, to):
    """[samples] at [to] dBFS on average, cut off where it is too much."""
    gain = 10 ** (to / 20) * 32768 / rms(samples)
    return array.array('h', (max(-32768, min(32767, int(v * gain))) for v in samples))


def main(listing, folder, count, *noises):
    entries = [e for e in json.load(open(listing, encoding='utf-8')) if e.get('set', 'main') == 'main' and 3 < e['dur'] < 10]
    step = max(1, len(entries) // int(count))
    chosen = entries[::step][:int(count)]
    rnd = random.Random(1221)
    sounds = [level(read(e['f'])) for e in chosen]
    conditions = {}
    for to in LEVELS:
        conditions[f'level{to}'] = [scale(s, to) for s in sounds]
    conditions['clipped'] = [scale(s, 2) for s in sounds]
    for noise in noises:
        name, path = noise.split('=', 1)[1].split(':', 1)
        long = None if path == 'other' else read(path)
        for snr in SNRS:
            mixed = []
            for i, s in enumerate(sounds):
                half = array.array('h', bytes(16000))
                speech = half + s + half
                if path == 'other':
                    part = sounds[(i + len(sounds) // 2) % len(sounds)]
                    part = (part * (len(speech) // len(part) + 1))[:len(speech)]
                else:
                    at = rnd.randrange(0, len(long) - len(speech))
                    part = long[at:at + len(speech)]
                gain = rms(s) / rms(part) / 10 ** (snr / 20)
                mixed.append(array.array('h', (max(-32768, min(32767, int(a + b * gain))) for a, b in zip(speech, part))))
            conditions[f'{name}-snr{snr}'] = mixed
    os.makedirs(folder, exist_ok=True)
    for condition, made in conditions.items():
        lines = []
        for i, (e, s) in enumerate(zip(chosen, made)):
            path = os.path.abspath(os.path.join(folder, f'{condition}_{i}.wav'))
            write(path, s)
            lines.append(f'{path}\t{e["raw"]}')
        open(os.path.join(folder, condition + '.txt'), 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
    print(len(conditions), 'conditions of', len(chosen), 'sentences')


if __name__ == '__main__':
    main(*sys.argv[1:])
