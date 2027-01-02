"""Self-test of tools/check_play_build.py (#695): small synthetic .apk and .aab zips, clean and dirty.

The checks of a bundle need no aapt2, so the bundles go through the real command line, and the APKs through
the functions the command line uses. Run: python3 tools/test_check_play_build.py
"""
import os
import subprocess
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_play_build  # noqa: E402

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'check_play_build.py')
OTHER_PACK = 'assets/sound_packs/typewriter/letter_0.wav'
# BundleConfig.pb as the build writes it: the version of bundletool, then the optimizations. The first is the start of
# the one in 0.2.5 (no split is named, so all are on), the second names the languages with "negate".
ALL_SPLITS = bytes.fromhex('0a08' '1206' + b'1.18.3'.hex() + '120a' '0a00' '12021002' '32020801')
NO_LANGUAGE_SPLIT = bytes.fromhex('0a08' '1206' + b'1.18.3'.hex() + '1210' '0a06' '0a04' '08031001' '12021002' '32020801')


class CheckPlayBuildTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)

    def zip(self, name, entries):
        path = os.path.join(self.dir.name, name)
        with zipfile.ZipFile(path, 'w') as z:
            for entry in entries:
                z.writestr(entry, b'x')
        return path

    def bundle(self, name, entries, config=NO_LANGUAGE_SPLIT):
        path = self.zip(name, entries)
        with zipfile.ZipFile(path, 'a') as z:
            z.writestr('BundleConfig.pb', config)
        return path

    def check(self, archive):
        return subprocess.run([sys.executable, SCRIPT, archive], capture_output=True, text=True)

    def test_the_18_plus_pack_is_read_from_the_sources(self):
        self.assertIn('humor', check_play_build.adult_packs())

    def test_a_clean_bundle_passes(self):
        bundle = self.bundle('clean.aab', ['base/manifest/AndroidManifest.xml', 'base/' + OTHER_PACK])
        result = self.check(bundle)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn('OK: a Play bundle', result.stdout)

    def test_a_bundle_with_the_pack_fails(self):
        bundle = self.bundle('dirty.aab', ['base/' + OTHER_PACK, 'base/assets/sound_packs/humor/letter_0.wav'])
        result = self.check(bundle)
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn('sound_packs/humor', result.stdout)
        self.assertNotIn('split by language', result.stdout)

    def test_a_bundle_split_by_language_fails(self):
        bundle = self.bundle('split.aab', ['base/' + OTHER_PACK], config=ALL_SPLITS)
        result = self.check(bundle)
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn('split by language', result.stdout)

    def test_only_the_language_entry_counts(self):
        # The screen density (2) is negated, the language (3) is named but not negated.
        config = bytes.fromhex('120e' '0a0c' '0a04' '08021001' '0a04' '08031000')
        self.assertTrue(check_play_build.splits_languages(self.bundle('density.aab', [], config=config)))

    def test_a_bundle_without_its_configuration_is_no_pass(self):
        self.assertNotEqual(0, self.check(self.zip('odd.aab', ['base/' + OTHER_PACK])).returncode)

    def test_a_bundle_cannot_be_checked_as_full(self):
        bundle = self.bundle('clean.aab', ['base/' + OTHER_PACK])
        result = subprocess.run([sys.executable, SCRIPT, '--expect-full', bundle], capture_output=True, text=True)
        self.assertNotEqual(0, result.returncode)

    def test_an_apk_without_the_pack_has_none(self):
        apk = self.zip('clean.apk', ['classes.dex', OTHER_PACK])
        self.assertEqual(set(), check_play_build.adult_packs() & check_play_build.packs_in(apk))

    def test_an_apk_with_the_pack_has_it(self):
        apk = self.zip('dirty.apk', ['classes.dex', OTHER_PACK, 'assets/sound_packs/humor/space_0.wav'])
        self.assertEqual({'humor'}, check_play_build.adult_packs() & check_play_build.packs_in(apk))

    def test_a_file_that_only_looks_like_a_pack_is_not_one(self):
        apk = self.zip('odd.apk', ['res/raw/humor.wav', 'assets/sound_packs_humor/x.wav', 'assets/dict/humor/x.txt'])
        self.assertEqual(set(), check_play_build.packs_in(apk))

    def test_a_debug_class_must_not_be_published(self):
        name = 'com/github/dm17ryk/smartaikeyboard/voice/own/OwnSpeechReport'
        for text, found in ((f'L{name};', [name]), (f'L{name}$Companion;', [name]),
                            ('Lcom/github/dm17ryk/smartaikeyboard/voice/own/OwnSpeechTry;', [])):
            apk = self.zip('debug.apk', [])
            with zipfile.ZipFile(apk, 'w') as z:
                z.writestr('classes.dex', text)
            self.assertEqual(found, check_play_build.debug_only(apk))

    def test_the_play_builds_permissions_pass(self):
        own = 'com.typegrain.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
        self.assertEqual([], check_play_build.permission_problems(check_play_build.PLAY_PERMISSIONS | {own}))

    def test_a_permission_nobody_explained_fails(self):
        for extra in ('android.permission.READ_CONTACTS', 'android.permission.CAMERA', 'com.example.lib.permission.BIND',
                      'com.example.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'):
            problems = check_play_build.permission_problems(check_play_build.PLAY_PERMISSIONS | {extra})
            self.assertEqual(1, len(problems), problems)
            self.assertIn(extra, problems[0])

    def test_a_permission_that_is_gone_fails(self):
        problems = check_play_build.permission_problems(check_play_build.PLAY_PERMISSIONS - {'android.permission.RECORD_AUDIO'})
        self.assertEqual(1, len(problems), problems)
        self.assertIn('RECORD_AUDIO', problems[0])

    def test_package_permissions_and_the_advertising_id_are_not_allowed(self):
        self.assertFalse(check_play_build.PLAY_PERMISSIONS & set(check_play_build.PACKAGE_PERMISSIONS))
        self.assertNotIn(check_play_build.AD_ID_PERMISSION, check_play_build.PLAY_PERMISSIONS)


if __name__ == '__main__':
    unittest.main()
