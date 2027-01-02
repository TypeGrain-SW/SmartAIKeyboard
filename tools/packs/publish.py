"""Publishes the language packs (#1040). For the owner; tools/packs/README.md says how.

  python tools/packs/publish.py FOLDER                        (dry run: shows what would go up, changes nothing)
  python tools/packs/publish.py FOLDER --key KEY.pem --publish

FOLDER holds every pack the catalogue shall list, as lang-<id>-<version>.zip, and every speech model
(#997), as speech-<id>-<version>.zip (speech_zip.py makes them). The packs go to the
Cloudflare R2 bucket behind MAIN and to a GitHub Release, the spare address: first the zips, which are
then downloaded again and compared, then the catalogue with its signature, GitHub first and R2 last.
Nothing published is overwritten or deleted but catalog.json and catalog.json.sig.

The key file has a password and stays closed on the disk. The password is asked for without showing
it, and goes through a pipe to the one openssl process that signs: never into an argument, a file, the
environment or the output.

Needs python, openssl (the one of Git for Windows is found), and for --publish npx and gh, signed in.
"""
import argparse
import concurrent.futures
import getpass
import hashlib
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import time
import typing
import urllib.error
import urllib.parse
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import catalog  # noqa: E402
from catalog import Refused  # noqa: E402

MAIN = 'https://packs.typegrain-sw.com'
BUCKET = 'typegrain-packs'
REPO = 'TypeGrain-SW/SmartAIKeyboard'
TAG = 'language-packs'
SPARE = f'https://github.com/{REPO}/releases/download/{TAG}'
SPARE_STORAGE = 'release-assets.githubusercontent.com'  # where GitHub keeps the files of its releases

CATALOG, SIGNATURE = 'catalog.json', 'catalog.json.sig'
KEYS_SOURCE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'java',
                           'com', 'github', 'dm17ryk', 'smartaikeyboard', 'engine', 'pack', 'CatalogSignature.kt')

# A zip never changes under its name. No cache may hold the catalogue or its signature: an old one of
# the two beside a new other one is a pair the app refuses.
ZIP_CACHE = 'public, max-age=31536000, immutable'
CATALOG_CACHE = 'no-store'

TRIES, PAUSE = 5, 4  # a file just uploaded may take some seconds to be there
MAX_KEY_BYTES = 64 * 1024
MAX_R2_BYTES = 300 * 1024 * 1024  # the most `wrangler r2 object put` takes


class Unreachable(Refused):
    """An address gave no answer that says whether the file is there."""


def limit_of(name):
    return catalog.MAX_SPEECH_BYTES if catalog.is_speech_zip(name) else catalog.MAX_PACK_BYTES


# --- reading what is published ---

class Answer(typing.NamedTuple):
    data: bytes
    cache_control: str


class AsTheApp(urllib.request.HTTPRedirectHandler):
    """Follows a redirect only where the app does: on https, to the same host or from the release to GitHub's storage."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        old, new = urllib.parse.urlsplit(req.full_url), urllib.parse.urlsplit(newurl)
        stays = new.netloc == old.netloc or new.netloc == SPARE_STORAGE and req.full_url.startswith(SPARE + '/')
        if new.scheme != 'https' or not stays:
            raise Unreachable(f'{req.full_url}: a redirect to {new.scheme}://{new.netloc}, which the app does not follow')
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def download(url, limit):
    """What is at [url], or None when nothing is there."""
    request = urllib.request.Request(url, headers={'User-Agent': 'pack-check/1'})
    try:
        with urllib.request.build_opener(AsTheApp).open(request, timeout=30) as response:
            data = response.read(limit + 1)
            cache_control = response.headers.get('Cache-Control', '')
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise Unreachable(f'{url}: answer {e.code}') from None
    except Unreachable:
        raise
    except (OSError, ValueError) as e:
        raise Unreachable(f'{url}: no answer ({type(e).__name__})') from None
    if len(data) > limit:
        raise Refused(f'{url}: over {limit} bytes')
    return Answer(data, cache_control)


def look(base, name, limit):
    """As [download], past Cloudflare's cache, which would keep a "not there" for the check after the upload."""
    return download(f'{base}/{name}' + (f'?fresh={secrets.token_hex(8)}' if base == MAIN else ''), limit)


def published(base, keys):
    """The catalogue at [base] when it is there and its signature is good, None when there is none, False when it is not good."""
    data = look(base, CATALOG, catalog.MAX_CATALOG_BYTES)
    if data is None:
        return None
    signature = look(base, SIGNATURE, 1024)
    if signature is None or not signed_by(data.data, signature.data, keys):
        return False
    return catalog.validate(data.data)


# --- the key ---

def app_keys(path=None):
    """The keys of CatalogSignature.KEYS, read from the app's source."""
    with open(path or KEYS_SOURCE, encoding='utf-8') as f:
        found = re.search(r'val KEYS: List<String> = listOf\((.*?)\n    \)', f.read(), re.DOTALL)
    text = re.sub(r'//[^\n]*', '', found.group(1)) if found else ''
    keys = [''.join(re.findall(r'"([^"]*)"', part)) for part in text.split(',') if part.strip()]
    if not keys or not all(map(catalog.is_public_hex, keys)):
        raise Refused('the public key could not be read from CatalogSignature.kt')
    return keys


def signed_by(data, signature, keys):
    return any(catalog.verify(data, signature, key) for key in keys)


def check_key_file(path):
    if b'ENCRYPTED' not in catalog.read_file(path, MAX_KEY_BYTES):
        raise Refused('the key file is not a PEM key with a password; an open key is not used')


def ask_password():
    if not sys.stdin or not sys.stdin.isatty():
        raise Refused('the password is only taken from the keyboard, in a terminal')
    return getpass.getpass('Password of the key (not shown): ')


def sign(data, key_file, password, keys):
    """The signature of [data], good for the app. Only the openssl process ever holds the open key."""
    if not password or '\n' in password or '\r' in password:
        raise Refused('no password')
    with tempfile.TemporaryDirectory() as folder:
        path = os.path.join(folder, CATALOG)
        catalog.write_file(path, data)
        result = subprocess.run([openssl_path(), 'dgst', '-sha256', '-sign', os.path.abspath(key_file), '-passin', 'stdin', path],
                                input=password.encode('utf-8') + b'\n', capture_output=True, env=clean_env())
    if result.returncode or not result.stdout:
        raise Refused('openssl could not sign: a wrong password, or not a private key')
    if not signed_by(data, result.stdout, keys):
        raise Refused('the signature does not fit the public key in the app: this is another key')
    return result.stdout


def clean_env():
    return {k: v for k, v in os.environ.items() if k != catalog.KEY_ENV}


def openssl_path():
    found = os.environ.get('OPENSSL') or shutil.which('openssl')
    if not found and (git := shutil.which('git')):  # Git for Windows brings one that is not on the PATH
        root = os.path.dirname(os.path.dirname(os.path.realpath(git)))
        for place in (os.path.join(root, 'usr', 'bin', 'openssl.exe'), os.path.join(root, '..', 'usr', 'bin', 'openssl.exe')):
            if os.path.isfile(place):
                found = os.path.normpath(place)
                break
    if not found:
        raise Refused('the openssl command is missing')
    return found


# --- what goes up ---

def next_serial(found, asked, first, sure):
    """The serial of the new catalogue; [found] is what [published] gave for each address that answered."""
    good = [c['serial'] for c in found if c]
    if first and any(c is not None for c in found):
        raise Refused('--first, but a catalogue is published already')
    if asked is None and not good and sure:
        if any(c is False for c in found):
            raise Refused('no published catalogue has a good signature, so the last serial is not known. '
                          'Find it out and give a higher one with --serial')
        if not first:
            raise Refused('no catalogue is published. If this is really the first one, add --first')
    serial = asked if asked is not None else max(good, default=0) + 1
    if serial <= max(good, default=0):
        raise Refused(f'--serial must be over {max(good)}, the published one')
    return serial


def check_changes(old, new, take_back):
    """Refuses a pack that is gone, older or other than the published one, unless its language is in [take_back]."""
    before = {(p['kind'], p['id']): p for p in old['packs']} if old else {}
    after = {(p['kind'], p['id']): p for p in new['packs']}
    for lang in take_back:  # not refused: a run cut short may have taken it back at one address already
        was = [key for key in before if key[1] == lang]
        if not was or all(key in after and after[key]['version'] >= before[key]['version'] for key in was):
            print(f'note: --take-back {lang} changes nothing in the newest published catalogue')
    for (kind, lang), pack in before.items():
        now = after.get((kind, lang))
        if now and now['version'] == pack['version'] and now['sha256'] != pack['sha256']:
            raise Refused(f'{lang} {pack["version"]} is published with other content: give the pack a higher version')
        if (now is None or now['version'] < pack['version']) and lang not in take_back:
            what = f'only version {now["version"]}' if now else 'no pack'
            raise Refused(f'{lang} {pack["version"]} is published and the folder has {what}. If that is meant: --take-back {lang}')


def missing_zips(base, zips):
    """The names of [zips] that are not at [base] yet. Refuses when another file has one of the names."""
    def there(name):
        answer = look(base, name, limit_of(name))
        if answer and answer.data != zips[name]:
            raise Refused(f'{base}/{name} is another file already: give the pack a higher version')
        return answer is not None
    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        return [name for name, is_there in zip(zips, pool.map(there, zips)) if not is_there]


# --- the upload ---

def command(what, *args, cwd):
    """Runs npx or gh and gives what it printed."""
    path = shutil.which(args[0])  # npx is npx.cmd on Windows
    if not path:
        raise Refused(f'the {args[0]} command is missing')
    result = subprocess.run([path, *args[1:]], stdin=subprocess.DEVNULL, capture_output=True, env=clean_env(), cwd=cwd)
    if result.returncode:
        said = (result.stderr or result.stdout).decode('utf-8', 'replace').strip()
        raise Refused(f'{what} did not work: {said[-1500:]}')
    return result.stdout.decode('utf-8', 'replace')


def put_r2(stage, name):
    is_zip = name.endswith('.zip')
    kind = 'application/zip' if is_zip else 'application/json' if name == CATALOG else 'application/octet-stream'
    # --remote: without it Wrangler 4 writes into a folder on this PC.
    command(f'{name} to R2', 'npx', '--yes', 'wrangler@4', 'r2', 'object', 'put', f'{BUCKET}/{name}',
            '--file', os.path.join(stage, name), '--content-type', kind,
            '--cache-control', ZIP_CACHE if is_zip else CATALOG_CACHE, '--remote', cwd=stage)
    print(f'  up: {MAIN}/{name}')


def has_release(stage):
    releases = json.loads(command('the list of releases', 'gh', 'release', 'list', '--repo', REPO, '--limit', '1000',
                                  '--json', 'tagName,isDraft', cwd=stage))
    mine = [r for r in releases if r['tagName'] == TAG]
    if any(r['isDraft'] for r in mine):
        raise Refused(f'the GitHub Release {TAG} is a draft: publish it or delete it first')
    return bool(mine)


def create_release(stage):
    # Never the "latest" one: that is the app's.
    command('the GitHub Release', 'gh', 'release', 'create', TAG, '--repo', REPO, '--title', 'Language packs and speech models',
            '--notes', 'The language packs of Typegrain. The app downloads them by itself; there is nothing to install here.',
            '--prerelease', '--latest=false', cwd=stage)
    print(f'  made: the GitHub Release {TAG}')


def put_github(stage, names, replace):
    # gh deletes the old file before it uploads the new one, so only the catalogue is ever replaced.
    command('the upload to GitHub', 'gh', 'release', 'upload', TAG, *(os.path.join(stage, n) for n in names), '--repo', REPO,
            *(['--clobber'] if replace else []), cwd=stage)
    for name in names:
        print(f'  up: {SPARE}/{name}')


def compare(files):
    """Downloads each of [files] from both addresses, as the app does, and refuses one that is not the same."""
    def problem(place):
        base, name = place
        for attempt in range(TRIES):
            if attempt:
                time.sleep(PAUSE)
            try:
                answer = download(f'{base}/{name}', limit_of(name))
            except Unreachable as e:
                wrong = str(e)
                continue
            if answer is None:
                wrong = f'{base}/{name}: not there'
            elif hashlib.sha256(answer.data).digest() != hashlib.sha256(files[name]).digest():
                wrong = f'{base}/{name}: another file than the one uploaded'
            elif base == MAIN and not name.endswith('.zip') and CATALOG_CACHE not in answer.cache_control:
                wrong = f'{base}/{name}: a cache may keep it (Cache-Control is "{answer.cache_control}"); look at the rules in Cloudflare'
            else:
                return None
        return wrong
    places = [(base, name) for base in (MAIN, SPARE) for name in files]
    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        problems = [p for p in pool.map(problem, places) if p]
    if problems:
        raise Refused('\n  '.join(['the check after the upload failed:', *problems]))
    print(f'  the same at both addresses: {", ".join(files)}')


def upload(stage, zips, missing, data, signature):
    if not has_release(stage):
        create_release(stage)
    for name in missing[MAIN]:
        put_r2(stage, name)
    if missing[SPARE]:
        put_github(stage, missing[SPARE], replace=False)
    if zips:
        compare(zips)  # no catalogue names a zip that is not there
    put_github(stage, [CATALOG, SIGNATURE], replace=True)
    put_r2(stage, CATALOG)
    put_r2(stage, SIGNATURE)
    compare({CATALOG: data, SIGNATURE: signature})


# --- the command ---

def run(args):
    keys = app_keys()
    if args.publish:
        if not args.key:
            raise Refused('--publish needs --key')
        check_key_file(args.key)
    names = sorted(n for n in os.listdir(args.folder) if n.endswith('.zip'))
    if not names and not args.take_back:
        raise Refused('no zip in the folder')
    with tempfile.TemporaryDirectory() as stage:
        for name in names:  # what is checked here is what goes up, whatever happens to the folder meanwhile
            shutil.copyfile(os.path.join(args.folder, name), os.path.join(stage, name))
        paths = [os.path.join(stage, name) for name in names]
        catalog.build(paths, 1, [MAIN, SPARE])  # a bad pack is refused before anything is asked of the network
        zips = {name: catalog.read_file(path, limit_of(name)) for name, path in zip(names, paths)}
        for name, content in zips.items():
            if len(content) > MAX_R2_BYTES:
                raise Refused(f'{name}: over {MAX_R2_BYTES} bytes, more than wrangler can put into R2')

        found, missing, sure = [], {}, True
        for base in (MAIN, SPARE):
            try:
                there = published(base, keys)
                missing[base] = missing_zips(base, zips)
            except Unreachable as e:
                if args.publish:
                    raise
                print(f'NOT SEEN: {e}')
                missing[base], sure = names, False
                continue
            found.append(there)
            state = 'none' if there is None else 'its signature is not good' if there is False else f'serial {there["serial"]}'
            print(f'published at {base}: {state}')
        serial = next_serial(found, args.serial, args.first, sure)
        data = catalog.build(paths, serial, [MAIN, SPARE])
        new = catalog.validate(data)
        check_changes(max((c for c in found if c), key=lambda c: c['serial'], default=None), new, args.take_back)

        print(f'the new catalogue: serial {serial}{"" if sure else " (a guess: not every address answered)"}, {len(new["packs"])} packs')
        for pack in new['packs']:
            print(f'  {pack["id"]} {pack["version"]}  {pack.get("englishName", pack["name"])}, {pack["size"]} bytes, sha256 {pack["sha256"]}')
        for base in (MAIN, SPARE):
            print(f'to {base}: {", ".join([*missing[base], CATALOG, SIGNATURE])}')
        if not args.publish:
            print('DRY RUN: nothing was signed or uploaded. To publish, add --key KEY.pem --publish')
            return

        signature = sign(data, args.key, ask_password(), keys)
        print('signed; the signature fits the key in the app')
        catalog.write_file(os.path.join(stage, CATALOG), data)
        catalog.write_file(os.path.join(stage, SIGNATURE), signature)
        try:
            upload(stage, zips, missing, data, signature)
        except BaseException:
            print('NOT FINISHED. What is listed as "up" is up. Mend the cause and run the same command again '
                  '(without --first when a catalogue is up).', file=sys.stderr)
            raise
        print(f'PUBLISHED: serial {serial}')


def main(argv):
    parser = argparse.ArgumentParser(description='Publishes the language packs. Without --publish it only shows what it would do.', allow_abbrev=False)
    parser.add_argument('folder', help='every pack and model the catalogue shall list, as lang-<id>-<version>.zip and speech-<id>-<version>.zip')
    parser.add_argument('--key', help='the private key, a PEM file with a password')
    parser.add_argument('--publish', action='store_true', help='really sign and upload')
    parser.add_argument('--first', action='store_true', help='no catalogue was ever published')
    parser.add_argument('--take-back', action='append', default=[], metavar='ID', help='the published pack of this language may go, or go back to an older version')
    parser.add_argument('--serial', type=int, help='only when the script asks for it')
    args = parser.parse_args(argv)
    try:
        os.environ['OPENSSL'] = openssl_path()  # catalog.py asks there
        run(args)
    except (Refused, OSError) as e:
        print(f'refused: {e}', file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print('stopped', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
