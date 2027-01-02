"""Self-test of tools/packs/publish.py (#1040). Run: python3 tools/packs/test_publish.py

Nothing leaves this PC: the two addresses, npx and gh are played by the World below. Only openssl is
real. The key is made here and thrown away.
"""
import contextlib
import hashlib
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
import urllib.error
import zipfile
from email.message import Message
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import catalog  # noqa: E402
import publish  # noqa: E402
import speech_zip  # noqa: E402

PASSWORD = 'throw-away pass wörd'
REAL_RUN = subprocess.run
REAL_ASK = publish.ask_password
OPENSSL = publish.openssl_path()


class World:
    """The bucket, the GitHub Release and the commands that write to them."""

    def __init__(self):
        self.main, self.spare, self.cache = {}, {}, {}
        self.release = False
        self.log, self.calls = [], []
        self.fail_at = None  # the upload with this number (from 0) does not work
        self.spoil = None  # this file arrives broken
        self.down = set()

    def download(self, url, limit):
        base = publish.MAIN if url.startswith(publish.MAIN) else publish.SPARE
        if base in self.down:
            raise publish.Unreachable(f'{url}: no answer')
        name = url[len(base) + 1:].split('?')[0]
        data = (self.main if base == publish.MAIN else self.spare).get(name)
        return None if data is None else publish.Answer(data, self.cache.get(name, ''))

    def store(self, where, path):
        if self.fail_at is not None and len(self.log) >= self.fail_at:
            return False
        name = os.path.basename(path)
        with open(path, 'rb') as f:
            data = f.read()
        (self.main if where == 'r2' else self.spare)[name] = b'broken' if name == self.spoil else data
        self.log.append((where, name))
        return True

    def run(self, args, **kwargs):
        self.calls.append((args, kwargs))
        tool, rest = os.path.basename(args[0]), args[1:]
        if tool not in ('npx', 'gh'):
            return REAL_RUN(args, **kwargs)
        good, out = True, b''
        if tool == 'npx':
            assert rest[:5] == ['--yes', 'wrangler@4', 'r2', 'object', 'put'] and '--remote' in rest, rest
            bucket, name = rest[5].split('/')
            assert bucket == publish.BUCKET
            path = rest[rest.index('--file') + 1]
            assert os.path.basename(path) == name
            self.cache[name] = rest[rest.index('--cache-control') + 1]
            good = self.store('r2', path)
        elif rest[:2] == ['release', 'list']:
            out = json.dumps([{'tagName': 'v1', 'isDraft': False}] + [{'tagName': publish.TAG, 'isDraft': False}] * self.release).encode()
        elif rest[:2] == ['release', 'create']:
            assert '--latest=false' in rest
            self.release = True
        else:
            assert rest[:3] == ['release', 'upload', publish.TAG] and self.release, rest
            for path in rest[3:rest.index('--repo')]:
                if '--clobber' not in rest and os.path.basename(path) in self.spare:
                    good = False
                good = good and self.store('github', path)
        return subprocess.CompletedProcess(args, 0 if good else 1, out, b'' if good else b'the tool says no')


class PublishTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        folder = tempfile.TemporaryDirectory()
        cls.addClassCleanup(folder.cleanup)
        cls.key, cls.public = cls.make_key(folder.name, 'key.pem')
        cls.other_key, _ = cls.make_key(folder.name, 'other.pem')

    @staticmethod
    def make_key(folder, name):
        path = os.path.join(folder, name)
        secret = PASSWORD.encode() + b'\n'
        made = REAL_RUN([OPENSSL, 'genpkey', '-algorithm', 'EC', '-pkeyopt', 'ec_paramgen_curve:P-256',
                         '-aes-256-cbc', '-pass', 'stdin', '-out', path], input=secret, capture_output=True)
        assert made.returncode == 0, made.stderr
        public = REAL_RUN([OPENSSL, 'pkey', '-in', path, '-passin', 'stdin', '-pubout', '-outform', 'DER'],
                          input=secret, capture_output=True)
        return path, public.stdout.hex()

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.dir = folder.name
        self.world = World()
        self.password = mock.Mock(return_value=PASSWORD)
        for patch in (mock.patch.dict(os.environ, OPENSSL=OPENSSL), mock.patch.object(publish, 'app_keys', lambda: [self.public]),
                      mock.patch.object(publish, 'download', self.world.download), mock.patch.object(publish, 'PAUSE', 0),
                      mock.patch.object(publish, 'ask_password', self.password),
                      mock.patch.object(publish.shutil, 'which', lambda name: name), mock.patch.object(subprocess, 'run', self.world.run)):
            patch.start()
            self.addCleanup(patch.stop)

    def pack(self, lang='de', version=1, words='der\t5\n'):
        manifest = {'format': 1, 'kind': 'language', 'id': lang, 'version': version, 'name': lang, 'englishName': lang,
                    'files': {'words.tsv': {'sha256': hashlib.sha256(words.encode()).hexdigest(), 'bytes': len(words.encode())}}}
        path = os.path.join(self.dir, f'lang-{lang}-{version}.zip')
        with zipfile.ZipFile(path, 'w') as z:
            z.writestr('manifest.json', json.dumps(manifest))
            z.writestr('words.tsv', words)
        return path

    def tool(self, *args):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = publish.main([self.dir, *args])
        return code, out.getvalue()

    def publish(self, *args, key=None):
        return self.tool('--key', key or self.key, '--publish', *args)

    def good(self, answer):
        self.assertEqual(0, answer[0], answer[1])
        return answer[1]

    def refused(self, part, answer):
        self.assertEqual(1, answer[0], answer[1])
        self.assertIn(part, answer[1])
        return answer[1]

    def listed(self, files):
        """The packs and serial of a published catalogue whose signature is good."""
        self.assertTrue(catalog.verify(files[publish.CATALOG], files[publish.SIGNATURE], self.public))
        found = catalog.validate(files[publish.CATALOG])
        return found['serial'], {p['id']: p['version'] for p in found['packs']}

    def speech(self, version=1, license_text='Apache License 2.0', **changed):
        model = {'id': 'tinyasr-he', 'version': version, 'engine': 'tinyasr', 'languages': ['he'], 'name': 'TinyASR Hebrew',
                 'license': 'Apache-2.0', 'author': 'The TinyASR authors', 'memoryMb': 125, 'phoneMb': 1500,
                 'live': True, 'punctuation': False, 'sparing': True, **changed}
        path = os.path.join(self.dir, f'speech-tinyasr-he-{version}.zip')
        with zipfile.ZipFile(path, 'w') as z:
            z.writestr('model.json', json.dumps(model))
            z.writestr('he.tzf', 'weights')
            z.writestr('silero_vad.onnx', 'detector')
            if license_text:
                z.writestr('LICENSE.txt', license_text)
        return path

    def test_a_speech_model_goes_to_both_addresses_beside_the_packs(self):
        self.pack('de'), self.speech()
        self.good(self.publish('--first'))
        self.assertEqual(self.world.main, self.world.spare)
        self.assertIn('speech-tinyasr-he-1.zip', self.world.main)
        entry = [p for p in json.loads(self.world.main[publish.CATALOG])['packs'] if p['kind'] == 'speech'][0]
        self.assertEqual([publish.MAIN + '/speech-tinyasr-he-1.zip', publish.SPARE + '/speech-tinyasr-he-1.zip'], entry['urls'])
        self.assertEqual({'LICENSE.txt', 'he.tzf', 'silero_vad.onnx'}, set(entry['files']))
        os.remove(os.path.join(self.dir, 'speech-tinyasr-he-1.zip'))
        self.refused('--take-back tinyasr-he', self.publish())

    def test_a_speech_model_without_its_licence_or_with_other_files_is_refused(self):
        for bad in ({'license_text': None}, {'engine': 'nemo-transducer'}, {'engine': 'zipformer2'}, {'author': ''}):
            self.speech(**bad)
            self.refused('refused', self.publish('--first'))
            self.assertEqual([], self.world.log)

    def test_the_licence_file_of_each_model_names_author_source_licence_and_changes(self):
        gigaam = os.path.join(self.dir, 'ru_giga4', 'x', 'model')
        os.makedirs(gigaam)
        with open(os.path.join(gigaam, 'LICENSE'), 'w', encoding='utf-8') as f:
            f.write('MIT License of GigaAM')
        for spec in speech_zip.MODELS:
            with self.subTest(spec['model']['id']):
                text = speech_zip.licence(spec, self.dir)
                for part in ('Author: ', 'https://', 'License: ', 'Changes: ', 'Copyright (c) 2020-present Silero Team', 'Permission is hereby granted'):
                    self.assertIn(part, text)
                self.assertIn('MIT License of GigaAM' if spec['constant'] == 'GIGAAM' else 'TERMS AND CONDITIONS FOR USE', text)

    def test_the_first_publication_and_the_next(self):
        self.pack('de'), self.pack('es')
        self.refused('--first', self.publish())
        self.assertEqual([], self.world.log)
        self.good(self.publish('--first'))
        zips = ['lang-de-1.zip', 'lang-es-1.zip']
        last = [publish.CATALOG, publish.SIGNATURE]
        self.assertEqual([('r2', n) for n in zips] + [('github', n) for n in zips + last] + [('r2', n) for n in last], self.world.log)
        self.assertEqual(self.world.main, self.world.spare)
        self.assertEqual((1, {'de': 1, 'es': 1}), self.listed(self.world.main))
        entry = json.loads(self.world.main[publish.CATALOG])['packs'][0]
        self.assertEqual([publish.MAIN + '/lang-de-1.zip', publish.SPARE + '/lang-de-1.zip'], entry['urls'])
        self.assertEqual('no-store', self.world.cache[publish.CATALOG])
        self.assertEqual('no-store', self.world.cache[publish.SIGNATURE])
        self.assertIn('immutable', self.world.cache['lang-de-1.zip'])

        self.refused('published already', self.publish('--first'))
        self.world.log.clear()
        os.remove(os.path.join(self.dir, 'lang-de-1.zip'))
        self.pack('de', 2)
        self.good(self.publish())
        self.assertEqual((2, {'de': 2, 'es': 1}), self.listed(self.world.main))
        self.assertNotIn(('r2', 'lang-es-1.zip'), self.world.log)  # it is there
        self.assertIn('lang-de-1.zip', self.world.main)  # an old catalogue still finds it

    def test_a_dry_run_changes_nothing_and_asks_nothing(self):
        self.pack()
        self.refused('--first', self.tool())
        text = self.good(self.tool('--first'))
        self.assertIn('DRY RUN', text)
        self.assertIn(f'to {publish.MAIN}: lang-de-1.zip, catalog.json, catalog.json.sig', text)
        self.world.down = {publish.MAIN}  # before the bucket has its address
        self.assertIn('a guess', self.good(self.tool()))
        self.password.assert_not_called()
        self.assertEqual([], [c for c in self.world.calls if os.path.basename(c[0][0]) in ('npx', 'gh')])

    def test_the_password_and_the_open_key_show_up_nowhere(self):
        self.pack()
        with open(self.key, 'rb') as f:
            closed = f.read()
        opened = REAL_RUN([OPENSSL, 'pkey', '-in', self.key, '-passin', 'stdin'], input=PASSWORD.encode() + b'\n', capture_output=True).stdout
        secrets = [PASSWORD.encode()] + [line for line in opened.splitlines() if line and b'-----' not in line]
        self.assertGreater(len(secrets), 1)
        written, write = [], catalog.write_file
        with mock.patch.object(catalog, 'write_file', lambda path, data: (written.append(data), write(path, data))):
            text = self.good(self.publish('--first'))
        with_password = [args for args, kwargs in self.world.calls if PASSWORD.encode() in (kwargs.get('input') or b'')]
        self.assertEqual(1, len(with_password))
        self.assertIn('-sign', with_password[0])
        seen = [text.encode(), *written, *self.world.main.values(), *self.world.spare.values()]
        for args, kwargs in self.world.calls:
            seen += [' '.join(args).encode(), repr(kwargs.get('env')).encode()]
        for secret in secrets:
            for place in seen:
                self.assertNotIn(secret, place)
        with open(self.key, 'rb') as f:
            self.assertEqual(closed, f.read())

    def test_a_wrong_password_or_key_uploads_nothing(self):
        self.pack()
        self.password.return_value = 'wrong'
        self.assertNotIn('wrong\n', self.refused('could not sign', self.publish('--first')))
        self.password.return_value = PASSWORD
        self.refused('another key', self.publish('--first', key=self.other_key))
        opened = os.path.join(self.dir, 'open.pem')
        catalog.write_file(opened, b'-----BEGIN PRIVATE KEY-----\n')
        self.refused('with a password', self.publish('--first', key=opened))
        self.refused('--publish needs --key', self.tool('--publish', '--first'))
        self.assertEqual([], self.world.log)

    def test_the_password_comes_only_from_a_terminal(self):
        with mock.patch.object(sys, 'stdin', io.StringIO(PASSWORD)), self.assertRaises(catalog.Refused):
            REAL_ASK()

    def test_a_publication_cut_anywhere_is_mended_by_the_next(self):
        self.pack('de')
        self.good(self.publish('--first'))
        os.remove(os.path.join(self.dir, 'lang-de-1.zip'))
        self.pack('de', 2)
        before = dict(self.world.main), dict(self.world.spare)
        for cut in range(6):  # zip R2, zip GitHub, two files GitHub, two files R2
            with self.subTest(cut):
                self.world.main, self.world.spare = map(dict, before)
                self.world.log.clear()
                self.world.fail_at = cut
                text = self.refused('NOT FINISHED', self.publish())
                self.assertIn('the tool says no', text)
                if cut < 5:  # until its last step the main address has its old pair, whole
                    self.assertEqual(before[0][publish.SIGNATURE], self.world.main[publish.SIGNATURE])
                for files in (self.world.main, self.world.spare):  # a catalogue never names a zip that is not there
                    for pack in json.loads(files[publish.CATALOG])['packs']:
                        self.assertIn(f'lang-{pack["id"]}-{pack["version"]}.zip', files)
                self.world.fail_at = None
                self.good(self.publish())
                serial, packs = self.listed(self.world.main)
                self.assertGreater(serial, 1)
                self.assertEqual({'de': 2}, packs)
                self.assertEqual(self.world.main, self.world.spare)

    def test_a_broken_upload_is_noticed_before_the_catalogue_names_it(self):
        self.pack()
        self.world.spoil = 'lang-de-1.zip'
        self.refused('another file than the one uploaded', self.publish('--first'))
        self.assertNotIn(publish.CATALOG, self.world.main)
        self.assertNotIn(publish.CATALOG, self.world.spare)
        self.world.spoil = None
        self.refused('higher version', self.publish('--first'))  # and it is never overwritten

    def test_a_broken_or_cached_catalogue_is_noticed(self):
        self.pack()
        self.world.spoil = publish.SIGNATURE
        self.refused('catalog.json.sig: another file', self.publish('--first'))
        self.world.spoil = None
        self.refused('--serial', self.publish())  # no good signature anywhere: the last serial is not known
        self.good(self.publish('--serial', '5'))
        self.refused('must be over 5', self.publish('--serial', '5'))
        with mock.patch.object(self.world, 'cache', NoCacheControl()):
            self.refused('a cache may keep it', self.publish())

    def test_the_higher_serial_of_the_two_addresses_counts(self):
        self.pack()
        self.good(self.publish('--first'))
        old = dict(self.world.main)
        self.good(self.publish())
        self.world.main.update({n: old[n] for n in (publish.CATALOG, publish.SIGNATURE)})
        self.good(self.publish())
        self.assertEqual(3, self.listed(self.world.main)[0])

    def test_a_pack_goes_only_when_that_is_said(self):
        self.pack('de'), self.pack('es')
        self.good(self.publish('--first'))
        os.remove(os.path.join(self.dir, 'lang-es-1.zip'))
        self.refused('--take-back es', self.publish())
        self.refused('--take-back de', self.publish('--take-back', 'de'))
        self.good(self.publish('--take-back', 'es'))
        self.assertEqual((2, {'de': 1}), self.listed(self.world.main))
        self.assertIn('lang-es-1.zip', self.world.main)
        self.pack('de', words='die\t5\n')
        self.refused('higher version', self.publish())
        os.remove(os.path.join(self.dir, 'lang-de-1.zip'))
        self.refused('no zip', self.publish())
        self.good(self.publish('--take-back', 'de'))
        self.assertEqual((3, {}), self.listed(self.world.main))

    def test_a_take_back_cut_short_is_mended_by_the_same_command(self):
        path = self.pack('de')
        self.good(self.publish('--first'))
        os.remove(path)
        before = dict(self.world.main), dict(self.world.spare)
        for cut in range(4):  # the last pack goes: two files GitHub, two files R2
            with self.subTest(cut):
                self.world.main, self.world.spare = map(dict, before)
                self.world.log.clear()
                self.world.fail_at = cut
                self.refused('NOT FINISHED', self.publish('--take-back', 'de'))
                self.world.fail_at = None
                self.good(self.publish('--take-back', 'de'))
                self.assertEqual({}, self.listed(self.world.main)[1])
                self.assertEqual(self.world.main[publish.CATALOG], self.world.spare[publish.CATALOG])

    def test_nothing_is_published_blindly(self):
        self.pack()
        self.world.down = {publish.SPARE}
        self.refused('no answer', self.publish('--first'))
        self.world.down = set()
        catalog.write_file(os.path.join(self.dir, 'lang-es-1.zip'), b'not a zip')
        self.refused('not a plain zip', self.publish('--first'))
        self.password.assert_not_called()
        self.assertEqual([], self.world.log)


class NoCacheControl(dict):
    """Cloudflare with a rule that takes the header away."""

    def get(self, *_):
        return ''


class ToolTest(unittest.TestCase):
    def test_the_key_of_the_app_is_read_from_its_source(self):
        self.assertEqual(1, len(publish.app_keys()))
        key = catalog.P256_HEADER + '0' * 128
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'k.kt')
            source = '    val KEYS: List<String> = listOf(\n%s\n    )\n    const val X = "y"\n'
            catalog.write_file(path, (source % f'        "{key[:50]}" + // one, "half"\n "{key[50:]}",\n "{key}",').encode())
            self.assertEqual([key, key], publish.app_keys(path))
            for bad in ('', '"abc",'):
                catalog.write_file(path, (source % bad).encode())
                with self.assertRaises(catalog.Refused):
                    publish.app_keys(path)

    def test_only_a_404_means_not_there(self):
        for code in (404, 403, 500):
            error = urllib.error.HTTPError('https://x.example/a', code, '', Message(), None)
            with self.subTest(code), mock.patch.object(publish.urllib.request.OpenerDirector, 'open', side_effect=error):
                if code == 404:
                    self.assertIsNone(publish.download('https://x.example/a', 9))
                else:
                    with self.assertRaises(publish.Unreachable):
                        publish.download('https://x.example/a', 9)

    def test_a_redirect_goes_only_where_the_app_follows_it(self):
        def follow(start, to):
            request = publish.urllib.request.Request(start)
            return publish.AsTheApp().redirect_request(request, None, 302, '', Message(), to)
        storage = 'https://release-assets.githubusercontent.com/x?y=z'
        self.assertIsNotNone(follow(publish.SPARE + '/catalog.json', storage))
        self.assertIsNotNone(follow(publish.MAIN + '/a', publish.MAIN + '/b'))
        for start, to in ((publish.MAIN + '/a', storage), (publish.MAIN + '/a', 'http://packs.typegrain-sw.com/a'),
                          (publish.SPARE + '/a', storage.replace('https', 'http')), (publish.SPARE + '/a', 'https://x.example/a'),
                          ('https://github.com/other/repo/releases/download/x/a', storage)):
            with self.subTest(start + ' ' + to), self.assertRaises(publish.Unreachable):
                follow(start, to)


if __name__ == '__main__':
    unittest.main()
