"""Self-test of tools/check_speech_library.py (#996): small made-up APKs. Run: python3 tools/test_check_speech_library.py"""
import os
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'check_speech_library.py')
TINY = 'lib/arm64-v8a/libtypegrain_tinyasr.so'
# Once it is there, TinyASR's library must be in every APK: then the made-up ones have it too.
RELEASE = os.path.join(os.path.dirname(SCRIPT), '..', 'native', 'tinyasr', 'release.sha256')
ALL = ('arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64')


def elf(alignment=0x4000, machine=183):
    """A 64-bit ELF header with one LOAD segment."""
    header = b'\x7fELF\x02\x01\x01' + bytes(9) + struct.pack('<HHIQQQIHHHHHH', 3, machine, 1, 0, 64, 0, 0, 64, 56, 1, 0, 0, 0)
    return header + struct.pack('<IIQQQQQQ', 1, 5, 0, 0, 0, 0, 0, alignment)


class CheckSpeechLibraryTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)

    def check(self, files, others=ALL, root='', name='app.apk'):
        path = os.path.join(self.dir.name, name)
        with zipfile.ZipFile(path, 'w') as z:
            for processor in others:
                z.writestr(f'{root}lib/{processor}/libtranslate_jni.so', b'x')
            if os.path.isfile(RELEASE) and TINY not in files:
                z.writestr(root + TINY, elf())
            for file, content in files.items():
                z.writestr(root + file, content)
        return subprocess.run([sys.executable, SCRIPT, path], capture_output=True, text=True)

    def fails(self, result, message):
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn(message, result.stdout)

    def test_an_apk_and_a_bundle_with_the_arm64_library_pass(self):
        for root, name in (('', 'app.apk'), ('base/', 'app.aab')):
            result = self.check({'lib/arm64-v8a/libsherpa-onnx-jni.so': elf()}, root=root, name=name)
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_a_missing_library_fails(self):
        self.fails(self.check({}), 'missing: arm64-v8a/libsherpa-onnx-jni.so')

    def test_the_library_of_another_processor_fails(self):
        files = {'lib/arm64-v8a/libsherpa-onnx-jni.so': elf(), 'lib/x86/libonnxruntime.so': b'x'}
        self.fails(self.check(files), 'does not belong here: lib/x86/libonnxruntime.so')

    def test_small_pages_fail(self):
        self.fails(self.check({'lib/arm64-v8a/libsherpa-onnx-jni.so': elf(alignment=0x1000)}), 'not to 16 KB')

    def test_a_file_for_another_processor_under_the_right_name_fails(self):
        self.fails(self.check({'lib/arm64-v8a/libsherpa-onnx-jni.so': elf(machine=62)}), 'is not an arm64 library')

    def test_tinyasr_is_checked_like_sherpa_onnx(self):
        sherpa, tiny = 'lib/arm64-v8a/libsherpa-onnx-jni.so', 'lib/arm64-v8a/libtypegrain_tinyasr.so'
        result = self.check({sherpa: elf(), tiny: elf()})
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.fails(self.check({sherpa: elf(), tiny: elf(alignment=0x1000)}), 'not to 16 KB')
        self.fails(self.check({sherpa: elf(), tiny: elf(machine=62)}), 'is not an arm64 library')
        other = 'lib/x86_64/libtypegrain_tinyasr.so'
        self.fails(self.check({sherpa: elf(), tiny: elf(), other: elf()}), f'does not belong here: {other}')

    def test_a_processor_that_lost_all_its_libraries_fails(self):
        result = self.check({'lib/arm64-v8a/libsherpa-onnx-jni.so': elf()}, others=('arm64-v8a', 'x86_64'))
        self.fails(result, 'no other native library for armeabi-v7a')


if __name__ == '__main__':
    unittest.main()
