"""Turns a folder of recorded key-sound takes into a built-in sound pack (#529).

Usage:
  py -3.13 tools/import_sound_pack.py <pack id> <takes folder> [<takes folder> ...] [--letter-sound a.wav,b.wav]
      [--alias ё=е] [--gain 1.0]

Each take is a WAV file. Its name says what it is for:
  letter_NN, space_NN, delete_NN, enter_NN: that key kind; down_NN is a letter, up_NN a key coming back up (release);
  a single letter (a.wav, ж.wav): that letter's own take, for a "say the letter" pack.
Takes are made 16-bit mono at 48 kHz (the rate the app plays and synthesizes at), their silence before and
after is trimmed, and each is brought to the peak a synthesized key sound of its kind has. They are written
with the manifest to app/src/main/assets/sound_packs/<pack id>/, replacing what was there.

--letter-sound names the files of the letter sound when the folders have no letter_NN takes (a "say the
letter" pack plays it for keys without a letter of their own); they must already be in the pack's folder.
--alias lets a letter with no take borrow another's (ё=е). Needs numpy only.
"""
import argparse
import json
import os
import re
import sys
import wave

import numpy as np

RATE = 48_000
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'sound_packs')
# The peak of a synthesized sound of each kind (SoundSynth.PEAK), so a recorded pack is as loud.
PEAK = {'letter': 0.70, 'space': 0.78, 'delete': 0.70, 'enter': 0.80, 'release': 0.40}
KIND = {'letter': 'letter', 'down': 'letter', 'space': 'space', 'delete': 'delete', 'enter': 'enter', 'up': 'release'}
ORDER = ['letter', 'space', 'delete', 'enter', 'function', 'release', 'snap']
MAX_TAKES = 24
# Silence is what is this far below the take's peak; a little of it stays before and after the sound.
SILENCE_DB = -40.0
KEEP_BEFORE_S = 0.003
KEEP_AFTER_S = 0.015
FADE_S = 0.006


def read(path):
    with wave.open(path, 'rb') as w:
        if w.getsampwidth() != 2:
            raise SystemExit(f'{path}: not 16-bit')
        x = np.frombuffer(w.readframes(w.getnframes()), '<i2').astype(np.float64) / 32768
        if w.getnchannels() > 1:
            x = x.reshape(-1, w.getnchannels()).mean(axis=1)
        return x, w.getframerate()


def resample(x, rate):
    """To RATE through the spectrum, padded so the ends do not wrap into each other."""
    if rate == RATE:
        return x
    pad = 2048
    y = np.concatenate([np.zeros(pad), x, np.zeros(pad)])
    n = len(y)
    m = int(round(n * RATE / rate))
    spec = np.fft.rfft(y)
    out = np.zeros(m // 2 + 1, complex)
    k = min(len(spec), len(out))
    out[:k] = spec[:k]
    z = np.fft.irfft(out, m) * (m / n)
    p = int(round(pad * RATE / rate))
    return z[p:p + int(round(len(x) * RATE / rate))]


def trim(x):
    peak = np.max(np.abs(x)) or 1.0
    loud = np.nonzero(np.abs(x) > peak * 10 ** (SILENCE_DB / 20))[0]
    if len(loud) == 0:
        return x
    a = max(0, loud[0] - int(KEEP_BEFORE_S * RATE))
    b = min(len(x), loud[-1] + int(KEEP_AFTER_S * RATE))
    y = x[a:b].copy()
    # Fade in over the quiet lead only, so the attack itself is kept; fade out the end.
    lead = min(loud[0] - a, int(FADE_S * RATE))
    if lead > 0:
        y[:lead] *= np.linspace(0, 1, lead)
    f = min(len(y) // 2, int(FADE_S * RATE))
    y[len(y) - f:] *= np.linspace(1, 0, f)
    return y


def write(path, x):
    with wave.open(path, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(np.round(np.clip(x, -1, 1) * 32767).astype('<i2').tobytes())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('id')
    ap.add_argument('folders', nargs='+')
    ap.add_argument('--letter-sound', default='')
    ap.add_argument('--alias', action='append', default=[])
    ap.add_argument('--gain', type=float, default=1.0)
    args = ap.parse_args()

    out = os.path.join(ASSETS, args.id)
    os.makedirs(out, exist_ok=True)
    keep = set(f for f in args.letter_sound.split(',') if f)
    for f in os.listdir(out):
        if f not in keep:
            os.remove(os.path.join(out, f))

    kinds = {}
    letters = {}
    for folder in args.folders:
        for name in sorted(os.listdir(folder)):
            stem, ext = os.path.splitext(name)
            if ext.lower() != '.wav':
                continue
            m = re.fullmatch(r'(letter|down|up|space|delete|enter)_(\d+)', stem)
            if m:
                kind = KIND[m.group(1)]
                peak = PEAK[kind]
            elif len(stem) == 1:
                kind = None
                peak = PEAK['letter']
            else:
                raise SystemExit(f'{name}: not a take name')
            x, rate = read(os.path.join(folder, name))
            x = trim(resample(x, rate))
            x = x / (np.max(np.abs(x)) or 1) * peak
            if kind:
                files = kinds.setdefault(kind, [])
                file = f'{kind}_{len(files)}.wav'
                files.append(file)
            else:
                letter = stem.lower()
                file = f'l_{ord(letter):04x}.wav'
                letters[letter] = file
            write(os.path.join(out, file), x)

    if 'letter' not in kinds:
        if not keep:
            raise SystemExit('no letter takes: give --letter-sound')
        kinds['letter'] = args.letter_sound.split(',')
    for a in args.alias:
        to, frm = a.split('=')
        letters[to] = letters[frm]
    for kind, files in kinds.items():
        if len(files) > MAX_TAKES:
            raise SystemExit(f'{kind}: {len(files)} takes, at most {MAX_TAKES}')

    manifest = {
        'format': 1,
        'id': args.id,
        'gain': args.gain,
        'sounds': {k: {'files': kinds[k], 'gain': 1.0} for k in ORDER if k in kinds},
    }
    if letters:
        manifest['letters'] = dict(sorted(letters.items()))
    with open(os.path.join(out, 'manifest.json'), 'w', encoding='utf-8') as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
        f.write('\n')
    size = sum(os.path.getsize(os.path.join(out, f)) for f in os.listdir(out))
    print(f'{args.id}: ' + ', '.join(f'{k} {len(v)}' for k, v in kinds.items()) +
          (f', letters {len(letters)}' if letters else '') + f'; {size / 1024:.0f} KB')


if __name__ == '__main__':
    sys.exit(main())
