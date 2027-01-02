"""Builds Typegrain's speech library for light models (#1198): TinyASR at the commit in Cargo.toml, with the JNI part.

Needs Rust with the target aarch64-linux-android, and the Android NDK. Runs on Linux, Windows and macOS. It is
built for arm64 only, like all of own speech recognition.

Output in --out (default native/tinyasr/out):
  typegrain-tinyasr-<version>.zip          the library the app packages (lib/arm64-v8a/*.so)
  typegrain-tinyasr-<version>.zip.sha256

  python native/tinyasr/build.py [--ndk <folder>] [--out <folder>]
  python native/tinyasr/build.py --host    only the library for this PC, for tools/own_speech and the tests
"""
import argparse
import hashlib
import os
import pathlib
import platform
import subprocess
import sys
import zipfile

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / 'tools'))
from check_speech_library import PAGE, segments  # noqa: E402

TARGET = 'aarch64-linux-android'
API = 24  # the app's minSdk
NAME = 'libtypegrain_tinyasr.so'


def find_ndk(given):
    """The NDK asked for, or the newest one of the Android SDK."""
    if given:
        return pathlib.Path(given)
    for name in ('ANDROID_NDK_HOME', 'ANDROID_NDK_ROOT'):
        if os.environ.get(name):
            return pathlib.Path(os.environ[name])
    sdks = [os.environ.get('ANDROID_HOME'), os.environ.get('LOCALAPPDATA', '') + '/Android/Sdk']
    found = [ndk for sdk in sdks if sdk for ndk in pathlib.Path(sdk, 'ndk').glob('*')]
    if not found:
        sys.exit('No Android NDK found: give its folder with --ndk')
    return max(found, key=lambda ndk: [int(part) for part in ndk.name.split('.') if part.isdigit()])


def cargo(env, *arguments):
    command = ['cargo', 'build', '--release', '--locked', '--manifest-path', str(HERE / 'Cargo.toml'), *arguments]
    subprocess.run(command, check=True, env=env)


def target_dir():
    return pathlib.Path(os.environ.get('CARGO_TARGET_DIR', HERE / 'target'))


def build(ndk):
    host = {'Windows': 'windows-x86_64', 'Linux': 'linux-x86_64', 'Darwin': 'darwin-x86_64'}[platform.system()]
    ending = '.cmd' if platform.system() == 'Windows' else ''
    clang = ndk / 'toolchains/llvm/prebuilt' / host / 'bin' / f'{TARGET}{API}-clang{ending}'
    if not clang.is_file():
        sys.exit(f'Not there: {clang}')
    home = pathlib.Path(os.environ.get('CARGO_HOME', pathlib.Path.home() / '.cargo'))
    flags = [
        # Google Play asks for 16 KB pages.
        '-Clink-arg=-Wl,-z,max-page-size=16384',
        # No folder names of the one who builds it.
        f'--remap-path-prefix={home}=cargo', f'--remap-path-prefix={HERE}=tinyasr',
    ]
    # CARGO_ENCODED_RUSTFLAGS, as a folder may have a space in its name.
    env = {**os.environ, 'CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER': str(clang), 'CARGO_ENCODED_RUSTFLAGS': '\x1f'.join(flags)}
    cargo(env, '--target', TARGET)
    return target_dir() / TARGET / 'release' / NAME


def pack(library, out):
    data = library.read_bytes()
    aligned = segments(data)
    if not aligned or min(aligned) < PAGE:
        sys.exit(f'{library} is not an arm64 library for 16 KB pages: {aligned}')
    version = (HERE / 'VERSION').read_text().strip()
    out.mkdir(parents=True, exist_ok=True)
    path = out / f'typegrain-tinyasr-{version}.zip'
    # A fixed time: the same library gives the same zip.
    entry = zipfile.ZipInfo(f'lib/arm64-v8a/{NAME}', (2027, 1, 1, 0, 0, 0))
    entry.compress_type = zipfile.ZIP_DEFLATED
    entry.external_attr = 0o644 << 16
    entry.create_system = 3
    with zipfile.ZipFile(path, 'w') as archive:
        archive.writestr(entry, data)
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    pathlib.Path(f'{path}.sha256').write_text(f'{digest}  {path.name}\n', newline='\n')
    print(f'{path}\n{len(data)} bytes, {path.stat().st_size} packed\nSHA-256 {digest}')


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--ndk')
    parser.add_argument('--out', default=HERE / 'out', type=pathlib.Path)
    parser.add_argument('--host', action='store_true')
    args = parser.parse_args()
    if args.host:
        cargo(dict(os.environ))
        print(target_dir() / 'release')
    else:
        pack(build(find_ndk(args.ndk)), args.out)


if __name__ == '__main__':
    main()
