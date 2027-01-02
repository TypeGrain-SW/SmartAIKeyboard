"""Makes the zips of the speech models (#997) that publish.py puts into the catalogue. For the owner.

  python tools/packs/speech_zip.py OUT --source D:\\Temp\\asr53

Each file is the one the debug builds use: its size and SHA-256 are checked against voice/own/ModelFiles.kt.
A zip holds model.json (what the catalogue says of the model), the model's files and LICENSE.txt (author,
source, what was changed, and the licence texts). The same input gives the same zip, byte for byte.
"""
import argparse
import hashlib
import json
import os
import re
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import catalog  # noqa: E402
from catalog import Refused  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, '..', '..')
MODEL_FILES = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'com', 'github', 'dm17ryk', 'smartaikeyboard', 'voice', 'own', 'ModelFiles.kt')
TINY_LICENSE = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'libraries', 'tinyasr-licenses.txt')
SILERO_LICENSE = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'libraries', 'silero-vad-license.txt')
SILERO = 'Speech detector: Silero VAD by the Silero Team, MIT License, https://github.com/snakers4/silero-vad'

TINY_ABOUT = ('Author: The TinyASR authors\nSource: https://huggingface.co/TelegramMessenger/TinyASR\n'
              'License: Apache License 2.0\nTrained mainly on YODAS v3 (https://huggingface.co/datasets/espnet/yodas3), CC BY 3.0.\n'
              'Changes: unpacked from its gzip form, otherwise as published.')
GIGAAM_ABOUT = ('Author: SberDevices (GigaAM team), https://github.com/salute-developers/GigaAM\nLicense: MIT License\n'
                'Changes: converted to ONNX and quantized to int8 by the sherpa-onnx project (k2-fsa); '
                'https://github.com/k2-fsa/sherpa-onnx, release asr-models.')


def tiny(constant, model_id, name, languages, memory, sparing):
    return {
        'constant': constant, 'about': TINY_ABOUT,
        'model': {'id': model_id, 'version': 1, 'engine': 'tinyasr', 'languages': languages, 'name': name,
                  'license': 'Apache-2.0', 'author': 'The TinyASR authors', 'memoryMb': memory, 'phoneMb': 1500,
                  'live': True, 'punctuation': False, 'sparing': sparing},
    }


MODELS = [
    {
        'constant': 'GIGAAM', 'about': GIGAAM_ABOUT,
        'model': {'id': 'gigaam-v4', 'version': 1, 'engine': 'nemo-transducer', 'languages': ['ru', 'en'], 'name': 'GigaAM v4',
                  'license': 'MIT', 'author': 'SberDevices', 'memoryMb': 460, 'phoneMb': 3000,
                  'live': False, 'punctuation': True, 'sparing': False},
    },
    tiny('TINY', 'tinyasr-en-ru-uk', 'TinyASR', ['ru', 'en', 'uk'], 90, False),
    tiny('TINY_HEBREW', 'tinyasr-he', 'TinyASR Hebrew', ['he'], 125, True),
]


def expected(constant):
    """The files of the model ModelFiles.kt calls [constant]: name, size, SHA-256."""
    with open(MODEL_FILES, encoding='utf-8') as f:
        block = re.search(rf'\b{constant} to listOf\((.*?)\n            \)', f.read(), re.DOTALL)
    found = re.findall(r'Expected\("([\w.\-]+)", ([\d_]+), "([0-9a-f]{64})"\)', block.group(1)) if block else []
    if not found:
        raise Refused(f'no files for {constant} in ModelFiles.kt: has the list changed its form?')
    return [(name, int(size.replace('_', '')), sha256) for name, size, sha256 in found]


def local(source, constant, name):
    """Where a file is under [source], as tools/own_speech/push_models.ps1 finds it."""
    if name == 'silero_vad.int8.onnx':
        return os.path.join(source, 'vad', name)
    if constant != 'GIGAAM':
        return os.path.join(source, 'tinyasr', 'models', name)
    parent = os.path.join(source, 'ru_giga4', 'x')
    folders = sorted(n for n in os.listdir(parent) if os.path.isdir(os.path.join(parent, n)))
    if not folders:
        raise Refused(f'no GigaAM folder under {parent}')
    return os.path.join(parent, folders[0], name)


def text_of(path):
    with open(path, encoding='utf-8') as f:
        return f.read().strip()


def licence(spec, source):
    parts = [f'{spec["model"]["name"]}\n{spec["about"]}\n{SILERO}']
    if spec['constant'] == 'GIGAAM':
        parts.append(text_of(os.path.join(os.path.dirname(local(source, 'GIGAAM', 'tokens.txt')), 'LICENSE')))
    else:
        parts.append(text_of(TINY_LICENSE))
    parts.append(f'Silero VAD\n\n{text_of(SILERO_LICENSE)}')
    return ('\n\n' + '=' * 70 + '\n\n').join(parts) + '\n'


def add(z, name, content):
    info = zipfile.ZipInfo(name, date_time=(2000, 1, 1, 0, 0, 0))  # the same input gives the same zip
    info.compress_type = zipfile.ZIP_DEFLATED
    z.writestr(info, content)


def make(spec, source, out):
    files = {}
    for name, size, sha256 in expected(spec['constant']):
        with open(local(source, spec['constant'], name), 'rb') as f:
            content = f.read(size + 1)
        if len(content) != size or hashlib.sha256(content).hexdigest() != sha256:
            raise Refused(f'{name}: not the file of ModelFiles.kt')
        files[name] = content
    path = os.path.join(out, f'speech-{spec["model"]["id"]}-{spec["model"]["version"]}.zip')
    with zipfile.ZipFile(path, 'w') as z:
        add(z, 'model.json', json.dumps(spec['model'], indent=1) + '\n')
        add(z, catalog.SPEECH_LICENSE, licence(spec, source))
        for name, content in files.items():
            add(z, name, content)
    entry = catalog.read_speech(path)  # what publish.py will ask of it
    print(f'{path}: {entry["size"]} bytes')
    return path


def main(argv):
    parser = argparse.ArgumentParser(description='Makes the zips of the speech models.', allow_abbrev=False)
    parser.add_argument('out', help='the folder for the zips')
    parser.add_argument('--source', required=True, help='where the models are on this PC')
    args = parser.parse_args(argv)
    try:
        os.makedirs(args.out, exist_ok=True)
        for spec in MODELS:
            make(spec, args.source, args.out)
    except (Refused, OSError) as e:
        print(f'refused: {e}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
