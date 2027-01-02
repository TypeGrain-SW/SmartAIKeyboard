"""Checks that an APK is the Google Play build (#180): no package permission, no Debug mode, no updater.

The Play build leaves out Debug mode, the dev self-update (#338) and the release updater (#335): their
code is in app/src/full, which only the debug and release builds compile. This script fails when
anything of it reached the APK:

- an install or delete permission (REQUEST_INSTALL_PACKAGES, UPDATE_PACKAGES_WITHOUT_USER_ACTION, and
  REQUEST_DELETE_PACKAGES of the move to the new application id, #456) in the APK's manifest;
- a class of app/src/full in the manifest (the install result receiver) or in the dex files.

It fails, too, when the Play APK asks for any permission that is not in PLAY_PERMISSIONS below (#949), whoever
added it: our manifest, or a library through manifest merging. Each of them is explained in the privacy policy and in
docs/legal/data-inventory.md. A new one has to be explained there first, then added here. One that is gone
fails as well, so that the list and the documents stay true.

It also fails (#695) when the APK or the bundle (.aab) holds a file of an 18+ sound pack: one marked `adult = true`
in app/src/main/java/.../sound/SoundProfile.kt ("Rude jokes", sound_packs/humor), or any folder of
app/src/full/assets/sound_packs, which the Play build does not compile in. The packs are read from the
sources, so a new adult pack is checked without changing this script. With --expect-full they must be there.

A bundle also fails when Google Play would split it by language (#1249): a phone would then get only the texts of
the languages it is set to, and the lens speaks the names of the keys in the keyboard's language.

It also fails when the Play APK requests the advertising ID permission (AD_ID), which a Google library
can add through manifest merging: the Play Console's "Advertising ID" answer is No
(docs/play-listing/console-checklist.md). If one does, remove it in app/src/play/AndroidManifest.xml.

The class list is read from app/src/full, so a file added there is checked without changing this
script. With --expect-full it checks the opposite on a debug or release APK: all three permissions and
every one of those classes are there. CI runs it that way too, so a check that finds nothing because
it looks in the wrong place fails.

With --relay it checks one thing only, in any number of APKs and bundles: that the relay's address
(tools/crash-relay-url.txt) is in their code. Without it the app has no feedback form, so a bad AI result
could not be reported inside the app, which Google Play's AI-Generated Content policy asks for (#676).
The release workflow runs it on everything it publishes. The address itself is never printed.

Usage (needs Python 3 and aapt2 from the Android SDK's build-tools: $AAPT2, $ANDROID_HOME or
local.properties' sdk.dir; a bundle gets only the sound pack and the language check, which need no aapt2):
  python tools/check_play_build.py app/build/outputs/apk/play/app-play-unsigned.apk
  python tools/check_play_build.py app/build/outputs/bundle/play/app-play.aab
  python tools/check_play_build.py --expect-full app/build/outputs/apk/debug/app-debug.apk
  python tools/check_play_build.py --relay app-play.apk app-play.aab
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FULL_SOURCES = os.path.join(ROOT, 'app', 'src', 'full', 'java')
FULL_PACKS = os.path.join(ROOT, 'app', 'src', 'full', 'assets', 'sound_packs')
SOUND_PROFILES = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'com', 'github', 'dm17ryk', 'smartaikeyboard', 'sound', 'SoundProfile.kt')
# A profile line marked adult = true: HUMOR(R.string..., ..., adult = true); its pack id is its name in lower case.
ADULT_PROFILE = re.compile(r'^\s*([A-Z][A-Z0-9_]*)\(.*\badult\s*=\s*true\b', re.MULTILINE)
# A sound pack's folder in an APK (assets/...) or an app bundle (base/assets/...).
PACK_FILE = re.compile(r'^(?:[\w.-]+/)?assets/sound_packs/([^/]+)/')
PACKAGE_PERMISSIONS = [
    'android.permission.REQUEST_INSTALL_PACKAGES',
    'android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION',
    # The new app asks to remove the old one after the move (#456): full builds only.
    'android.permission.REQUEST_DELETE_PACKAGES',
]
# Everything the Play build may ask for (#949), as docs/legal/privacy-policy.md tells its users.
PLAY_PERMISSIONS = {
    'android.permission.VIBRATE',
    'android.permission.INTERNET',
    'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.FOREGROUND_SERVICE',
    'android.permission.FOREGROUND_SERVICE_DATA_SYNC',
    'android.permission.POST_NOTIFICATIONS',
    'android.permission.WAKE_LOCK',
    # My sounds (#542) and voice typing (#53), each after a page of its own that says what for.
    'android.permission.RECORD_AUDIO',
}
# AndroidX's own permission, named after the app: only apps signed with the app's key can hold it.
OWN_PERMISSION = 'com.typegrain.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
# Play Console's "Advertising ID" answer is No: the Play build must not request it.
AD_ID_PERMISSION = 'com.google.android.gms.permission.AD_ID'
# BundleConfig.pb in a bundle (bundletool's config.proto): optimizations > splits_config > split_dimension (one for
# each kind of split that is set), and there the kind and "negate", which switches it off. Without an entry it is on.
OPTIMIZATIONS, SPLITS_CONFIG, SPLIT_DIMENSION = 2, 1, 1
SPLIT_KIND, SPLIT_NEGATE = 1, 2
SPLIT_BY_LANGUAGE = 3
# The facade both builds have, each its own (src/full and src/play).
SHARED = {'Distribution.kt'}
# What only the debug build has (#998): the choice of own speech recognition. src/notDebug has the empty stand-in.
DEBUG_SOURCES = os.path.join(ROOT, 'app', 'src', 'debug', 'java')
DEBUG_SHARED = {'OwnSpeechTry.kt'}
DECLARATION = re.compile(
    r'^(?:(?:internal|private|data|enum|sealed|abstract|open|fun)\s+)*(?:class|object|interface)\s+(\w+)',
    re.MULTILINE,
)


def full_classes(sources=FULL_SOURCES, shared=frozenset(SHARED)):
    """The JVM names (com/x/Y) of the top-level classes of app/src/full, and of each file's FileKt."""
    names = set()
    for path in glob.glob(os.path.join(sources, '**', '*.kt'), recursive=True):
        if os.path.basename(path) in shared:
            continue
        package = os.path.relpath(os.path.dirname(path), sources).replace(os.sep, '/')
        with open(path, encoding='utf-8') as f:
            text = f.read()
        names.update(f'{package}/{name}' for name in DECLARATION.findall(text))
        names.add(f'{package}/{os.path.splitext(os.path.basename(path))[0]}Kt')
    if not names:
        sys.exit(f'no source found in {sources}')
    return names


def debug_only(apk):
    """The classes of app/src/debug that are in the APK: a build that is published has none."""
    classes = full_classes(DEBUG_SOURCES, DEBUG_SHARED)
    return sorted({c.split('$')[0] for c in dex_names(apk)} & classes)


def check_published(apks):
    found = {apk: debug_only(apk) for apk in apks}
    for apk, classes in found.items():
        print(f'{apk}: {"debug classes: " + ", ".join(classes) if classes else "no debug class"}')
    if any(found.values()):
        sys.exit('a published build must not have the classes of app/src/debug (#998)')


def adult_packs():
    """The ids of the 18+ sound packs: profiles marked adult in SoundProfile.kt, and every pack only src/full has."""
    with open(SOUND_PROFILES, encoding='utf-8') as f:
        ids = {name.lower() for name in ADULT_PROFILE.findall(f.read())}
    if not ids:
        sys.exit(f'no adult sound profile found in {SOUND_PROFILES}: has its marking changed?')
    if os.path.isdir(FULL_PACKS):
        ids.update(d for d in os.listdir(FULL_PACKS) if os.path.isdir(os.path.join(FULL_PACKS, d)))
    return ids


def permission_problems(permissions):
    """What is wrong with the Play build's [permissions]: one too many, or one the list has and the build has not."""
    known = {p for p in permissions if p in PLAY_PERMISSIONS or p == OWN_PERMISSION}
    # These two have a message of their own.
    named = set(PACKAGE_PERMISSIONS) | {AD_ID_PERMISSION}
    return ([f'permission not in PLAY_PERMISSIONS: {p}' for p in sorted(permissions - known - named)]
            + [f'permission of PLAY_PERMISSIONS not in the build: {p}' for p in sorted(PLAY_PERMISSIONS - permissions)])


def packs_in(archive):
    """The sound pack ids that have a file in the APK or bundle."""
    with zipfile.ZipFile(archive) as z:
        return {m.group(1) for m in (PACK_FILE.match(n) for n in z.namelist()) if m}


def fields(message):
    """The fields of a protocol buffer message as (number, value): bytes for a nested message, else a number."""
    at = 0

    def varint():
        nonlocal at
        value = shift = 0
        while True:
            byte = message[at]
            at += 1
            value |= (byte & 0x7f) << shift
            shift += 7
            if byte < 0x80:
                return value

    while at < len(message):
        key = varint()
        number, wire = key >> 3, key & 7
        if wire == 0:
            yield number, varint()
            continue
        size = varint() if wire == 2 else {1: 8, 5: 4}[wire]
        value = message[at:at + size]
        at += size
        yield number, value if wire == 2 else int.from_bytes(value, 'little')


def splits_languages(bundle):
    """Whether Google Play sends a phone only the texts of its own languages from [bundle]."""
    with zipfile.ZipFile(bundle) as z:
        if 'BundleConfig.pb' not in z.namelist():
            sys.exit(f'{bundle}: no BundleConfig.pb')
        messages = [z.read('BundleConfig.pb')]
    for wanted in (OPTIMIZATIONS, SPLITS_CONFIG, SPLIT_DIMENSION):
        messages = [value for message in messages for number, value in fields(message) if number == wanted]
    dimensions = [dict(fields(message)) for message in messages]
    return not any(d.get(SPLIT_KIND) == SPLIT_BY_LANGUAGE and d.get(SPLIT_NEGATE) for d in dimensions)


def sdk_dir():
    for key in ('ANDROID_HOME', 'ANDROID_SDK_ROOT'):
        if os.environ.get(key):
            return os.environ[key]
    props = os.path.join(ROOT, 'local.properties')
    if os.path.exists(props):
        with open(props, encoding='utf-8') as f:
            for line in f:
                if line.startswith('sdk.dir='):
                    return line.split('=', 1)[1].strip().replace('\\:', ':').replace('\\\\', '\\')
    return None


def aapt2():
    if os.environ.get('AAPT2'):
        return os.environ['AAPT2']
    sdk = sdk_dir()
    if sdk:
        found = glob.glob(os.path.join(sdk, 'build-tools', '*', 'aapt2*'))
        found = [p for p in found if os.path.basename(p) in ('aapt2', 'aapt2.exe')]
        if found:
            # The newest build-tools: sorted by version, not by name.
            def version(p):
                return [int(x) if x.isdigit() else 0 for x in re.split(r'[.-]', os.path.basename(os.path.dirname(p)))]
            return max(found, key=version)
    sys.exit('aapt2 not found: set AAPT2 or ANDROID_HOME, or sdk.dir in local.properties')


def run(tool, *args):
    return subprocess.run([tool, *args], check=True, capture_output=True, text=True).stdout


def dex_names(apk):
    """Every class descriptor-like string (Lcom/x/Y;) in the APK's dex files, as com/x/Y."""
    found = set()
    with zipfile.ZipFile(apk) as z:
        dexes = [n for n in z.namelist() if re.fullmatch(r'classes\d*\.dex', n)]
        if not dexes:
            sys.exit(f'{apk}: no dex file')
        for name in dexes:
            for m in re.finditer(rb'L(com/github/dm17ryk/smartaikeyboard/[\w/$]+);', z.read(name)):
                found.add(m.group(1).decode())
    return found


def relay_address():
    """The relay's address as the builds get it. Its text goes into no message."""
    path = os.path.join(ROOT, 'tools', 'crash-relay-url.txt')
    try:
        with open(path, encoding='utf-8') as f:
            address = f.read().strip()
    except FileNotFoundError:
        address = ''
    if not re.fullmatch(r'https://[^\s"\\]+/v1/crash', address):
        sys.exit('tools/crash-relay-url.txt is missing or does not hold one https address ending in /v1/crash')
    return address


def has_relay(package, address):
    """Whether [address] is in the dex files of [package]: an APK, or a bundle (its dex are in <module>/dex)."""
    with zipfile.ZipFile(package) as z:
        dexes = [n for n in z.namelist() if re.fullmatch(r'(?:\w+/dex/)?classes\d*\.dex', n)]
        if not dexes:
            sys.exit(f'{package}: no dex file')
        return any(address.encode() in z.read(n) for n in dexes)


def check_relay(packages):
    address = relay_address()
    found = {package: has_relay(package, address) for package in packages}
    for package, present in found.items():
        print(f'{package}: relay address {"present" if present else "MISSING"}')
    if not all(found.values()):
        sys.exit('a build without the relay address must not be published: pass -PcrashRelayUrl (#676)')


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('apk', nargs='+', help='one APK; with --relay any number of APKs and bundles')
    parser.add_argument('--expect-full', action='store_true',
                        help='check a debug or release APK: everything the Play build leaves out is there')
    parser.add_argument('--relay', action='store_true', help="check only that the relay's address is in each file")
    parser.add_argument('--published', action='store_true',
                        help='check only that no class of app/src/debug is in each APK (release or Play)')
    args = parser.parse_args()
    if args.published:
        if args.expect_full or args.relay:
            parser.error('run --published on its own')
        return check_published(args.apk)
    if args.relay:
        if args.expect_full:
            parser.error('--relay checks only the address: run --expect-full on its own')
        return check_relay(args.apk)
    if len(args.apk) != 1:
        parser.error('give one APK')
    args.apk = args.apk[0]

    adult = adult_packs()
    present = adult & packs_in(args.apk)
    if args.apk.endswith('.aab'):
        # A bundle: aapt2 cannot read it; the 18+ pack check and the one of the texts are the parts that apply.
        if args.expect_full:
            sys.exit('--expect-full needs an APK')
        print(f'{args.apk}: {len(adult)} 18+ sound pack(s) checked: {", ".join(sorted(adult))}')
        problems = [f'18+ sound pack in the bundle: sound_packs/{p}' for p in sorted(present)]
        if splits_languages(args.apk):
            problems.append('split by language: a phone would lack the texts of other languages (bundle { language } in app/build.gradle.kts)')
        if problems:
            print('NOT a Play build:')
            for p in problems:
                print(f'  {p}')
            sys.exit(1)
        print('OK: a Play bundle')
        return

    tool = aapt2()
    # uses-permission-sdk-23 asks for a permission too (on Android 6 and later), so it counts the same.
    permissions = set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", run(tool, 'dump', 'permissions', args.apk)))
    manifest = run(tool, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', args.apk)
    classes = full_classes()
    base = 'com/github/dm17ryk/smartaikeyboard/'
    in_dex = {c for c in dex_names(args.apk) if c.split('$')[0] in classes}
    in_manifest = {c for c in classes if '"' + c.replace('/', '.') + '"' in manifest}

    problems = []
    if args.expect_full:
        problems += [f'permission missing: {p}' for p in PACKAGE_PERMISSIONS if p not in permissions]
        problems += [f'18+ sound pack missing: sound_packs/{p}' for p in sorted(adult - present)]
        missing = sorted(c[len(base):] for c in classes if c not in {d.split('$')[0] for d in in_dex}
                         and not c.endswith('Kt'))
        problems += [f'class missing from the dex: {c}' for c in missing]
        if not in_manifest:
            problems.append('no src/full component in the manifest (the install result receiver)')
    else:
        problems += [f'package permission in the Play build: {p}' for p in PACKAGE_PERMISSIONS if p in permissions]
        problems += [f'18+ sound pack in the Play build: sound_packs/{p}' for p in sorted(present)]
        if AD_ID_PERMISSION in permissions:
            problems.append(f'advertising ID permission in the Play build: {AD_ID_PERMISSION}')
        problems += permission_problems(permissions)
        problems += [f'src/full class in the manifest: {c[len(base):]}' for c in sorted(in_manifest)]
        # One line per source class: its nested and synthetic classes ($...) say nothing more.
        problems += [f'src/full class in the dex: {c[len(base):]}' for c in sorted({d.split('$')[0] for d in in_dex})]
        problems += [f'src/debug class in the dex: {c[len(base):]}' for c in debug_only(args.apk)]

    kind = 'full (debug/release)' if args.expect_full else 'Play'
    print(f'{args.apk}: {len(permissions)} permissions, {len(classes)} src/full classes checked')
    for p in sorted(permissions):
        print(f'  {p}')
    if problems:
        print(f'NOT a {kind} build:')
        for p in problems:
            print(f'  {p}')
        sys.exit(1)
    print(f'OK: a {kind} build')


if __name__ == '__main__':
    main()
