"""Builds, signs and checks the catalogue of language packs (#936), which the app reads in engine/pack/PackCatalog.kt.

  python3 tools/packs/catalog.py build --serial 7 --url https://packs.example/v1 --out catalog.json lang-de-3.zip ...
  python3 tools/packs/catalog.py sign catalog.json --key-file key.pem      (writes catalog.json.sig)
  python3 tools/packs/catalog.py check catalog.json --public-key-file key.pub [lang-de-3.zip ...]
  python3 tools/packs/catalog.py public --key-file key.pem                 (the line for CatalogSignature.KEYS)

The private key (P-256, PEM, no passphrase) comes from --key-file, or from the environment variable
TYPEGRAIN_CATALOG_KEY, which holds the PEM text itself. It is never an argument and never printed.
Keep it out of the repository.

The serial goes up with every catalogue: the app refuses an older one than the last it read.
Needs the openssl command (or its path in OPENSSL) and nothing outside the standard library.
"""
import argparse
import contextlib
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.parse
import zipfile

KEY_ENV = 'TYPEGRAIN_CATALOG_KEY'

# The same limits as PackCatalog.kt and LanguageManifest.kt.
CATALOG_FORMAT = 1
MAX_CATALOG_BYTES = 512 * 1024
MAX_PACKS = 1024
MAX_PACK_BYTES = 8 * 1024 * 1024
MAX_MANIFEST_BYTES = 64 * 1024
MAX_FILES = 15
MAX_UNPACKED_BYTES = 64 * 1024 * 1024
MAX_SIGNATURE_BYTES = 72
INT_MAX = 2**31 - 1
LONG_MAX = 2**63 - 1

LANGUAGE_ID = re.compile(r'[a-z]{2,3}(-[A-Z][a-z]{3})?(-([A-Z]{2}|[0-9]{3}))?')
OLD_IDS = {'iw', 'in', 'ji', 'jw', 'mo'}
LAYOUT_FILE = re.compile(r'layouts/([a-z0-9]+(?:-[a-z0-9]+)*)\.xml')
SHA256 = re.compile(r'[0-9a-f]{64}')
P256_HEADER = '3059301306072a8648ce3d020106082a8648ce3d03010703420004'

# What each manifest format brought. LanguageManifestTest and PackSourceTest hold it to the app's own code.
with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'format.json'), encoding='utf-8') as _f:
    FORMATS = json.load(_f)
PACK_FORMAT = FORMATS['format']


class Refused(Exception):
    """Why a pack, a catalogue or a key is not taken."""


def parse_json(data, what):
    def no_twice(pairs):
        out = {}
        for key, value in pairs:
            if key in out:
                raise Refused(f'{what}: the key "{key}" twice')
            out[key] = value
        return out

    def no_constant(text):
        raise Refused(f'{what}: {text} is not JSON')

    try:
        value = json.loads(data.decode('utf-8'), object_pairs_hook=no_twice, parse_constant=no_constant)
    except (UnicodeDecodeError, json.JSONDecodeError, RecursionError) as e:
        raise Refused(f'{what}: not UTF-8 JSON ({type(e).__name__})') from None
    if not isinstance(value, dict):
        raise Refused(f'{what}: not a JSON object')
    return value


def whole(value, low, high):
    return type(value) is int and low <= value <= high


def is_language_id(value):
    return isinstance(value, str) and bool(LANGUAGE_ID.fullmatch(value)) and value.split('-')[0] not in OLD_IDS


def is_name(value):
    return isinstance(value, str) and bool(value.strip()) and len(value.encode('utf-16-le')) <= 128 \
        and not any(c < ' ' or c == '\x7f' for c in value)


def is_https(url):
    if not isinstance(url, str) or len(url) > 512 or not re.fullmatch(r"https://[A-Za-z0-9._~:/?&=%+,;@!$'()*-]+", url):
        return False
    try:
        parts = urllib.parse.urlsplit(url)
        port = parts.port
    except ValueError:
        return False
    host = parts.netloc
    return port is None and bool(re.fullmatch(r'([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\.)+[A-Za-z]([A-Za-z0-9-]*[A-Za-z0-9])?', host)) \
        and not re.search(r'%(?![0-9A-Fa-f]{2})', url)


# --- packs ---

def line_format(name, line):
    """The manifest format one line of the pack file [name] needs: PackFormat.kt, line by line."""
    if name == 'words.tsv':
        return 2 if line.startswith('#added') else 1
    text = line.split('#', 1)[0].strip()
    if not text:
        return 1
    parts = re.split(r'\s+', text, flags=re.ASCII)
    if name == 'abbrev.tsv':
        marks = parts[1:]
        if any(m not in ('?', '^', '~') for m in marks):
            return PACK_FORMAT + 1
        return 2 if parts[0].endswith('.') or any(m != '?' for m in marks) else 1
    if name == 'names.tsv':
        if parts[0] == '@name-after':
            return 2
        if len(parts) == 1 or parts[1] == '?':
            return 1
        return 2 if re.fullmatch(r'[?!][fmdop*]?|\^', parts[1]) else PACK_FORMAT + 1
    if name == 'spelling.tsv':
        fields = text.split('\t')
        return 2 if len(fields) != 3 or fields[0].strip() == '-' else 1
    return 1


def needed_format(manifest, files):
    """The oldest manifest format that reads this pack right; [files] is each file's bytes by name."""
    needed = 1
    for path, fields, known in (('manifest', manifest, FORMATS['manifestFields']),
                                ('manifest.rules', manifest.get('rules', {}), FORMATS['ruleFields'])):
        if not isinstance(fields, dict):
            raise Refused(f'{path}: not an object')
        for field in fields:
            if field not in known:
                raise Refused(f'{path}: unknown field "{field}"')
            needed = max(needed, known[field])
    for name, data in files.items():
        if LAYOUT_FILE.fullmatch(name):
            continue
        needed = max(needed, FORMATS['files'][name])
        try:
            text = data.decode('utf-8')
        except UnicodeDecodeError:
            raise Refused(f'{name}: not UTF-8') from None
        needed = max([needed] + [line_format(name, line) for line in re.split(r'\r\n|\n|\r', text)])
    return needed


def read_pack(path):
    """The catalogue entry of the zip at [path], without its urls. Refuses a pack the app would refuse to unpack."""
    with open(path, 'rb') as f:
        data = f.read(MAX_PACK_BYTES + 1)
    if len(data) > MAX_PACK_BYTES:
        raise Refused(f'over {MAX_PACK_BYTES} bytes')
    try:
        with zipfile.ZipFile(path) as z:
            infos = z.infolist()
            names = [i.filename for i in infos]
            if len(names) != len(set(names)):
                raise Refused('a file twice')
            if len(names) > MAX_FILES + 1:
                raise Refused(f'more than {MAX_FILES} files')
            if sum(i.file_size for i in infos) > MAX_UNPACKED_BYTES:
                raise Refused(f'more than {MAX_UNPACKED_BYTES} bytes unpacked')
            files = {name: z.read(name) for name in names}
    except (zipfile.BadZipFile, NotImplementedError, RuntimeError, EOFError) as e:
        raise Refused(f'not a plain zip ({type(e).__name__})') from None
    manifest_bytes = files.pop('manifest.json', None)
    if manifest_bytes is None or len(manifest_bytes) > MAX_MANIFEST_BYTES:
        raise Refused('no manifest.json, or one that is too big')
    manifest = parse_json(manifest_bytes, 'manifest')

    if manifest.get('kind') != 'language':
        raise Refused('manifest.kind: not a language pack')
    if not is_language_id(manifest.get('id')):
        raise Refused('manifest.id: not a language id')
    if not whole(manifest.get('version'), 1, INT_MAX):
        raise Refused('manifest.version: not a whole number of 1 or more')
    for key in ('name', 'englishName'):
        if not is_name(manifest.get(key)):
            raise Refused(f'manifest.{key}: missing, empty or too long')
    fmt = manifest.get('format')
    if not whole(fmt, 1, PACK_FORMAT):
        raise Refused(f'manifest.format: not 1 to {PACK_FORMAT}')
    min_format = manifest.get('minFormat', fmt)
    if not whole(min_format, 1, fmt):
        raise Refused(f'manifest.minFormat: not 1 to {fmt}')

    layouts = manifest.get('layouts', [])
    listed = manifest.get('files', {})
    if not isinstance(layouts, list) or not isinstance(listed, dict):
        raise Refused('manifest: layouts or files are not of the right type')
    if set(listed) != set(files):
        raise Refused(f'the zip and manifest.files differ: {", ".join(sorted(set(listed) ^ set(files)))}')
    if 'words.tsv' not in files:
        raise Refused('no words.tsv')
    for name, content in files.items():
        layout = LAYOUT_FILE.fullmatch(name)
        if name not in FORMATS['files'] and not (layout and layout.group(1) in layouts):
            raise Refused(f'{name}: not a file a pack may hold')
        if listed[name] != {'sha256': hashlib.sha256(content).hexdigest(), 'bytes': len(content)}:
            raise Refused(f'{name}: not the size and SHA-256 in the manifest')

    needed = needed_format(manifest, files)
    if min_format < needed:
        raise Refused(f'the pack needs minFormat {needed} and says {min_format}')
    return {
        'kind': 'language', 'id': manifest['id'], 'version': manifest['version'], 'minFormat': min_format,
        'name': manifest['name'], 'englishName': manifest['englishName'],
        'size': len(data), 'sha256': hashlib.sha256(data).hexdigest(),
    }


# --- the catalogue ---

def build(paths, serial, urls):
    """The bytes of catalog.json for the pack zips at [paths], each found under every address of [urls]."""
    packs = []
    for path in paths:
        try:
            entry = read_pack(path)
        except Refused as e:
            raise Refused(f'{os.path.basename(path)}: {e}') from None
        file_name = f'lang-{entry["id"]}-{entry["version"]}.zip'
        if os.path.basename(path) != file_name:
            raise Refused(f'{os.path.basename(path)}: must be named {file_name}')
        packs.append({**entry, 'urls': [f'{url.rstrip("/")}/{file_name}' for url in urls]})
    packs.sort(key=lambda p: p['id'])
    catalog = {'format': CATALOG_FORMAT, 'serial': serial, 'packs': packs}
    data = (json.dumps(catalog, ensure_ascii=False, indent=1) + '\n').encode('utf-8')
    validate(data)
    return data


def validate(data):
    """Refuses a catalogue the app would refuse; gives it parsed."""
    if len(data) > MAX_CATALOG_BYTES:
        raise Refused(f'the catalogue is over {MAX_CATALOG_BYTES} bytes')
    catalog = parse_json(data, 'catalog')
    if set(catalog) != {'format', 'serial', 'packs'}:
        raise Refused('catalog: not exactly the fields format, serial and packs')
    if not whole(catalog['format'], 1, CATALOG_FORMAT):
        raise Refused(f'catalog.format: not 1 to {CATALOG_FORMAT}')
    if not whole(catalog['serial'], 1, LONG_MAX):
        raise Refused('catalog.serial: not a whole number of 1 or more')
    packs = catalog['packs']
    if not isinstance(packs, list) or len(packs) > MAX_PACKS:
        raise Refused(f'catalog.packs: not a list of at most {MAX_PACKS}')
    checks = {
        'kind': lambda v: v == 'language',  # the app skips other kinds; this tool makes none yet
        'id': is_language_id,
        'version': lambda v: whole(v, 1, INT_MAX),
        'minFormat': lambda v: whole(v, 1, 999),
        'name': is_name,
        'englishName': is_name,
        'size': lambda v: whole(v, 1, MAX_PACK_BYTES),
        'sha256': lambda v: isinstance(v, str) and bool(SHA256.fullmatch(v)),
        'urls': lambda v: isinstance(v, list) and 1 <= len(v) <= 4 and all(map(is_https, v)) and len(v) == len(set(v)),
    }
    ids = set()
    for i, pack in enumerate(packs):
        if not isinstance(pack, dict) or set(pack) != set(checks):
            raise Refused(f'catalog.packs[{i}]: not exactly the fields {", ".join(checks)}')
        for key, good in checks.items():
            if not good(pack[key]):
                raise Refused(f'catalog.packs[{i}].{key}: a bad value')
        if pack['id'] in ids:
            raise Refused(f'catalog.packs[{i}].id: {pack["id"]} is listed twice')
        ids.add(pack['id'])
    return catalog


def check_packs(catalog, paths):
    """Refuses a zip of [paths] that is not the one [catalog] lists."""
    entries = {p['id']: p for p in catalog['packs']}
    for path in paths:
        name = os.path.basename(path)
        try:
            entry = read_pack(path)
        except Refused as e:
            raise Refused(f'{name}: {e}') from None
        listed = {k: v for k, v in entries.get(entry['id'], {}).items() if k != 'urls'}
        if listed != entry:
            raise Refused(f'{name}: not the pack the catalogue lists')


# --- the signature ---

def openssl(*args):
    command = os.environ.get('OPENSSL') or shutil.which('openssl')
    if not command:
        raise Refused('the openssl command is missing')
    env = {k: v for k, v in os.environ.items() if k != KEY_ENV}
    return subprocess.run([command, *args], stdin=subprocess.DEVNULL, capture_output=True, env=env)


@contextlib.contextmanager
def private_key(key_file):
    """The path of the private key's PEM file; one from the environment is in a file of its own only meanwhile."""
    text = os.environ.get(KEY_ENV)
    if key_file and text:
        raise Refused(f'both --key-file and {KEY_ENV} are set')
    if key_file:
        if not os.path.isfile(key_file):
            raise Refused('the key file is missing')
        yield key_file
    elif text:
        with tempfile.TemporaryDirectory() as folder:  # only the user can open it
            path = os.path.join(folder, 'key.pem')
            with open(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'w', encoding='ascii', newline='\n') as f:
                f.write(text.strip() + '\n')
            yield path
    else:
        raise Refused(f'no private key: give --key-file, or the key in {KEY_ENV}')


def public_hex(key_path):
    # An empty passphrase, so that a key with one is an error, not a question.
    result = openssl('pkey', '-in', key_path, '-passin', 'pass:', '-pubout', '-outform', 'DER')
    line = result.stdout.hex()
    if result.returncode or not is_public_hex(line):
        raise Refused('not a P-256 private key in PEM without a passphrase')
    return line


def is_public_hex(line):
    return line.startswith(P256_HEADER) and bool(re.fullmatch('[0-9a-f]{182}', line))


def sign(data, key_file):
    """The signature of the catalogue [data], checked before it is given."""
    validate(data)
    with private_key(key_file) as key, tempfile.TemporaryDirectory() as folder:
        public = public_hex(key)
        path = os.path.join(folder, 'data')
        with open(path, 'wb') as f:
            f.write(data)
        result = openssl('dgst', '-sha256', '-sign', key, '-passin', 'pass:', path)
    if result.returncode or not verify(data, result.stdout, public):
        raise Refused('openssl could not sign with this key')
    return result.stdout


def verify(data, signature, public):
    """Whether [signature] is one of [data] by the key [public] (a line of CatalogSignature.KEYS)."""
    if not is_public_hex(public):
        raise Refused('not a P-256 public key in hex')
    if not 0 < len(signature) <= MAX_SIGNATURE_BYTES:
        return False
    with tempfile.TemporaryDirectory() as folder:
        paths = [os.path.join(folder, name) for name in ('key', 'signature', 'data')]
        for path, content in zip(paths, (bytes.fromhex(public), signature, data)):
            with open(path, 'wb') as f:
                f.write(content)
        result = openssl('dgst', '-sha256', '-verify', paths[0], '-keyform', 'DER', '-signature', paths[1], paths[2])
        return result.returncode == 0


def read_file(path, limit):
    with open(path, 'rb') as f:
        data = f.read(limit + 1)
    if len(data) > limit:
        raise Refused(f'{os.path.basename(path)}: over {limit} bytes')
    return data


def write_file(path, data):
    with open(path, 'wb') as f:
        f.write(data)


def main(argv):
    parser = argparse.ArgumentParser(description='Builds, signs and checks the catalogue of language packs.', allow_abbrev=False)
    commands = parser.add_subparsers(dest='command', required=True)
    p = commands.add_parser('build', help='make catalog.json from pack zips')
    p.add_argument('--serial', type=int, required=True, help='higher than the serial of every catalogue before it')
    p.add_argument('--url', action='append', required=True, help='the https folder of the zips; again for a mirror')
    p.add_argument('--out', required=True)
    p.add_argument('packs', nargs='+')
    p = commands.add_parser('sign', help='write <catalog>.sig')
    p.add_argument('catalog')
    p.add_argument('--key-file', help=f'the private key in PEM; without it, the key is in {KEY_ENV}')
    p = commands.add_parser('check', help='check <catalog>.sig, the catalogue, and the zips given')
    p.add_argument('catalog')
    p.add_argument('--public-key-file', required=True, help='what "public" printed')
    p.add_argument('packs', nargs='*')
    p = commands.add_parser('public', help='print the public key for CatalogSignature.KEYS')
    p.add_argument('--key-file', help=f'as for "sign"; without it, the key is in {KEY_ENV}')
    args = parser.parse_args(argv)
    try:
        if args.command == 'build':
            write_file(args.out, build(args.packs, args.serial, args.url))
            print(f'{args.out}: {len(args.packs)} packs, serial {args.serial}')
        elif args.command == 'sign':
            write_file(args.catalog + '.sig', sign(read_file(args.catalog, MAX_CATALOG_BYTES), args.key_file))
            print(f'{args.catalog}.sig written')
        elif args.command == 'check':
            data = read_file(args.catalog, MAX_CATALOG_BYTES)
            signature = read_file(args.catalog + '.sig', MAX_SIGNATURE_BYTES)
            public = read_file(args.public_key_file, 1024).decode('ascii', 'replace').strip()
            if not verify(data, signature, public):
                raise Refused('the signature is not of this catalogue by this key')
            catalog = validate(data)
            check_packs(catalog, args.packs)
            print(f'good: serial {catalog["serial"]}, {len(catalog["packs"])} packs, {len(args.packs)} zips checked')
        else:
            with private_key(args.key_file) as key:
                print(public_hex(key))
    except (Refused, OSError) as e:
        print(f'refused: {e}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
