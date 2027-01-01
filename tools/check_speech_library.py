"""Checks where the speech recognition libraries (#996, #1198) are in an APK or an app bundle, and that they fit.

- sherpa-onnx is there for arm64-v8a, and only there: other processors keep the phone's recognizer, and the
  package it comes from holds the library for all four (app/build.gradle.kts leaves the others out);
- TinyASR's library is there for arm64-v8a too, and only there, once it is published (native/tinyasr/release.sha256);
- each is an arm64 library whose segments are aligned to 16 KB, which Google Play asks for;
- the other native libraries are still there for every processor, so the app installs on the same phones.

It prints sherpa-onnx's sizes, for the pull request that brings a new version.

Usage: python3 tools/check_speech_library.py <apk or aab> ...
"""
import pathlib
import re
import struct
import sys
import zipfile

LIBRARY = 'libsherpa-onnx-jni.so'
# Beside it, some packages of the same maker have ONNX Runtime as a file of its own.
PARTS = (LIBRARY, 'libonnxruntime.so', 'libsherpa-onnx-c-api.so', 'libsherpa-onnx-cxx-api.so')
TINY = 'libtypegrain_tinyasr.so'
TINY_RELEASE = pathlib.Path(__file__).resolve().parents[1] / 'native/tinyasr/release.sha256'
WANTED = 'arm64-v8a'
PROCESSORS = {'arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64'}
# lib/<processor>/<file> in an APK, <module>/lib/... in a bundle.
NATIVE = re.compile(r'^(?:[\w.-]+/)?lib/([^/]+)/([^/]+\.so)$')
PAGE = 16 * 1024
ARM64 = 183


def segments(library):
    """The alignments of the LOAD segments of a 64-bit ELF file, or None when it is not one for arm64."""
    if len(library) < 64 or library[:6] != b'\x7fELF\x02\x01' or struct.unpack_from('<H', library, 18)[0] != ARM64:
        return None
    start = struct.unpack_from('<Q', library, 32)[0]
    size, count = struct.unpack_from('<HH', library, 54)
    headers = [start + i * size for i in range(count)]
    return [struct.unpack_from('<Q', library, h + 48)[0] for h in headers if struct.unpack_from('<I', library, h)[0] == 1]


def unfit(archive, entry):
    """What is wrong with the library [entry] itself, as a list."""
    aligned = segments(archive.read(entry))
    if not aligned:
        return [f'{entry.filename} is not an arm64 library']
    if min(aligned) < PAGE:
        return [f'{entry.filename} is aligned to {min(aligned)} bytes, not to 16 KB']
    return []


def problems(archive):
    """What is wrong with the libraries in the open zip [archive], and the entry of sherpa-onnx (or None)."""
    found, right, tiny, processors = [], None, None, set()
    for entry in archive.infolist():
        match = NATIVE.match(entry.filename)
        if not match:
            continue
        processor, name = match.groups()
        if name == TINY and processor == WANTED:
            tiny = entry
        elif name not in (*PARTS, TINY):
            processors.add(processor)
        elif processor == WANTED and name == LIBRARY:
            right = entry
        else:
            found.append(f'does not belong here: {entry.filename}')
    if right is None:
        found.append(f'missing: {WANTED}/{LIBRARY}')
    else:
        found += unfit(archive, right)
    if tiny is not None:
        found += unfit(archive, tiny)
    elif TINY_RELEASE.is_file():
        found.append(f'missing: {WANTED}/{TINY}')
    for processor in sorted(PROCESSORS - processors):
        found.append(f'no other native library for {processor}: the app would no longer install there')
    return found, right


def main(paths):
    if not paths:
        sys.exit(__doc__)
    failed = False
    for path in paths:
        with zipfile.ZipFile(path) as archive:
            found, right = problems(archive)
            total = sum(entry.compress_size for entry in archive.infolist())
        for problem in found:
            print(f'{path}: {problem}')
        failed = failed or bool(found)
        if right is not None:
            print(f'{path}: the speech library takes {right.compress_size / 1e6:.1f} of {total / 1e6:.1f} MB, '
                  f'{right.file_size / 1e6:.1f} MB when installed')
    if failed:
        sys.exit(1)
    print('OK: the speech library is there for arm64 only')


if __name__ == '__main__':
    main(sys.argv[1:])
