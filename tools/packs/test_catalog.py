"""Self-test of tools/packs/catalog.py (#936). Run: python3 tools/packs/test_catalog.py

The packs are small synthetic zips. The key is the throw-away test key of the app's unit tests.
"""
import contextlib
import hashlib
import io
import json
import os
import sys
import tempfile
import unittest
import zipfile
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import catalog  # noqa: E402

FIXTURE = os.path.join(HERE, '..', '..', 'app', 'src', 'test', 'resources', 'catalog')
KEY = os.path.join(FIXTURE, 'test_key.pem')
PUBLIC = os.path.join(FIXTURE, 'test_key.pub')
URL = 'https://packs.example/v1'


def text_of(path):
    with open(path, encoding='ascii') as f:
        return f.read()


class CatalogTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.dir = folder.name
        env = mock.patch.dict(os.environ)
        env.start()
        self.addCleanup(env.stop)
        os.environ.pop(catalog.KEY_ENV, None)

    def pack(self, files=None, name='lang-de-3.zip', extra_files=(), **fields):
        files = {n: t for n, t in {'words.tsv': 'der\t5\n', **(files or {})}.items() if t is not None}
        manifest = {
            'format': 1, 'kind': 'language', 'id': 'de', 'version': 3, 'name': 'Deutsch', 'englishName': 'German',
            'files': {n: {'sha256': hashlib.sha256(t.encode()).hexdigest(), 'bytes': len(t.encode())} for n, t in files.items()},
            **fields,
        }
        path = os.path.join(self.dir, name)
        with zipfile.ZipFile(path, 'w') as z:
            z.writestr('manifest.json', json.dumps(manifest))
            for n, t in [*files.items(), *extra_files]:
                z.writestr(n, t)
        return path

    def run_tool(self, *args):
        """The exit code and all that the command printed."""
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = catalog.main(list(args))
        return code, out.getvalue()

    def refused(self, part, call, *args):
        with self.assertRaises(catalog.Refused) as e:
            call(*args)
        self.assertIn(part, str(e.exception))

    def test_build_sign_and_check(self):
        pack = self.pack()
        out = os.path.join(self.dir, 'catalog.json')
        self.assertEqual(0, self.run_tool('build', '--serial', '7', '--url', URL, '--url', 'https://mirror.example/', '--out', out, pack)[0])
        with open(out, 'rb') as f:
            entry = json.loads(f.read())['packs'][0]
        with open(pack, 'rb') as f:
            zip_bytes = f.read()
        self.assertEqual({
            'kind': 'language', 'id': 'de', 'version': 3, 'minFormat': 1, 'name': 'Deutsch', 'englishName': 'German',
            'size': len(zip_bytes), 'sha256': hashlib.sha256(zip_bytes).hexdigest(),
            'urls': [URL + '/lang-de-3.zip', 'https://mirror.example/lang-de-3.zip'],
        }, entry)
        self.assertEqual(0, self.run_tool('sign', out, '--key-file', KEY)[0])
        self.assertEqual(0, self.run_tool('check', out, '--public-key-file', PUBLIC, pack)[0])

        self.pack(files={'names.tsv': 'Berlin\n'})  # another zip under the same name
        code, text = self.run_tool('check', out, '--public-key-file', PUBLIC, pack)
        self.assertEqual(1, code)
        self.assertIn('not the pack the catalogue lists', text)

        with open(out, 'ab') as f:
            f.write(b' ')
        code, text = self.run_tool('check', out, '--public-key-file', PUBLIC)
        self.assertEqual(1, code)
        self.assertIn('the signature is not', text)

    def test_the_key_comes_from_a_file_or_the_environment_and_is_never_printed(self):
        out = os.path.join(self.dir, 'catalog.json')
        catalog.write_file(out, catalog.build([self.pack()], 1, [URL]))
        secret = text_of(KEY).split('-----')[2].split()
        self.assertTrue(secret)
        printed = [self.run_tool('sign', out, '--key-file', KEY), self.run_tool('public', '--key-file', KEY)]
        os.environ[catalog.KEY_ENV] = text_of(KEY)
        printed += [self.run_tool('sign', out), self.run_tool('public')]
        self.assertEqual([0] * 4, [code for code, _ in printed])
        self.assertEqual(text_of(PUBLIC).strip(), printed[1][1].strip())
        self.assertEqual(printed[1], printed[3])
        printed.append(self.run_tool('sign', out, '--key-file', KEY))
        self.assertEqual(1, printed[-1][0])  # both: which one is meant is not guessed
        os.environ[catalog.KEY_ENV] = text_of(KEY)[:-60]
        printed.append(self.run_tool('sign', out))
        self.assertEqual(1, printed[-1][0])
        del os.environ[catalog.KEY_ENV]
        printed.append(self.run_tool('sign', out))
        self.assertEqual(1, printed[-1][0])
        for _, text in printed:
            for line in secret:
                self.assertNotIn(line, text)

    def test_openssl_never_gets_the_key_in_its_environment_or_arguments(self):
        os.environ[catalog.KEY_ENV] = text_of(KEY)
        with mock.patch.object(catalog.subprocess, 'run', wraps=catalog.subprocess.run) as run:
            catalog.sign(catalog.build([self.pack()], 1, [URL]), None)
        self.assertTrue(run.call_args_list)
        for call in run.call_args_list:
            self.assertNotIn(catalog.KEY_ENV, call.kwargs['env'])
            self.assertNotIn('PRIVATE KEY', ' '.join(call.args[0]))

    def test_only_a_p256_key_signs(self):
        for name, args in (('p384', ('-algorithm', 'EC', '-pkeyopt', 'ec_paramgen_curve:P-384')), ('ed25519', ('-algorithm', 'ED25519'))):
            path = os.path.join(self.dir, name)
            self.assertEqual(0, catalog.openssl('genpkey', *args, '-out', path).returncode)
            self.refused('not a P-256', catalog.sign, catalog.build([self.pack()], 1, [URL]), path)

    def test_the_app_test_fixture_is_good(self):
        code, text = self.run_tool('check', os.path.join(FIXTURE, 'catalog.json'), '--public-key-file', PUBLIC)
        self.assertEqual(0, code, text)

    def test_a_pack_says_the_format_it_needs(self):
        self.refused('needs minFormat 2 and says 1', catalog.read_pack, self.pack(files={'rude.txt': 'x\n'}))
        self.refused('needs minFormat 2 and says 1', catalog.read_pack, self.pack(files={'abbrev.tsv': 'z.B.\n'}, format=2, minFormat=1))
        self.refused('needs minFormat 2 and says 1', catalog.read_pack, self.pack(rules={'rareSpellingSlipLength': 10}))
        self.assertEqual(2, catalog.read_pack(self.pack(files={'rude.txt': 'x\n'}, format=2))['minFormat'])
        self.refused('needs minFormat 3 and says 2', catalog.read_pack, self.pack(rules={'gluedParticles': 'x'}, format=3, minFormat=2))
        self.refused(f'needs minFormat {catalog.PACK_FORMAT + 1}', catalog.read_pack,
                     self.pack(files={'names.tsv': 'Anna %\n'}, format=catalog.PACK_FORMAT))
        for name, line, needed in catalog.FORMATS['lineCases']:
            self.assertEqual(catalog.PACK_FORMAT + 1 if needed == 'newer' else needed, catalog.line_format(name, line), (name, line))

    def test_the_bundled_languages_could_be_packs(self):
        folder = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'langpacks')
        self.assertIn('ru', os.listdir(folder))
        for name in os.listdir(folder):
            with self.subTest(name), open(os.path.join(folder, name, 'manifest.json'), 'rb') as f:
                manifest = catalog.parse_json(f.read(), name)
                catalog.check_manifest({**manifest, 'version': 1})  # the bundled copy is version 0
                self.assertLessEqual(catalog.needed_format(manifest, {}), manifest['minFormat'])

    def test_a_manifest_is_taken_exactly_where_the_app_takes_it(self):
        self.assertEqual(set(catalog.FORMATS['manifestFields']), set(catalog.MANIFEST_CHECKS))
        self.refused('needs minFormat 6', catalog.read_pack, self.pack(rules={'wordMarks': '·', 'letterMarks': '·'}, format=6, minFormat=5))
        self.refused('needs minFormat 7', catalog.read_pack, self.pack(rules={'nounCapitals': True}, format=7, minFormat=6))
        self.refused('needs minFormat 8', catalog.read_pack, self.pack(rules={'elidedParts': ['l']}, format=8, minFormat=7))
        joints = {'compoundJoints': ['s', 'e']}  # without the capitals, formats 7 and 8 call it broken (#1087)
        self.refused('needs minFormat 9', catalog.read_pack, self.pack(rules=joints, format=9, minFormat=8))
        self.assertEqual(catalog.read_pack(self.pack(rules=joints, format=9, minFormat=9))['minFormat'], 9)
        self.assertEqual(catalog.read_pack(self.pack(rules={'nounCapitals': True, **joints}, format=7, minFormat=7))['minFormat'], 7)
        self.assertEqual(set(catalog.FORMATS['ruleFields']), set(catalog.RULE_CHECKS))
        base = {'format': 1, 'kind': 'language', 'id': 'de', 'version': 1, 'name': 'Deutsch', 'englishName': 'German'}
        for extra, taken in catalog.FORMATS['manifestCases']:
            manifest = {**base, **json.loads('{' + extra + '}')}
            with self.subTest(extra):
                if taken:
                    catalog.check_manifest(manifest)
                else:
                    self.refused('manifest', catalog.check_manifest, manifest)
        for key in base:
            self.refused(key, catalog.check_manifest, {k: v for k, v in base.items() if k != key})
        self.refused('manifest.name', catalog.check_manifest, {**base, 'name': '\ud800'})
        self.refused('manifest.rtl', catalog.read_pack, self.pack(rtl='yes'))

    def test_a_broken_pack_is_refused(self):
        self.refused('unknown field "shiny"', catalog.read_pack, self.pack(shiny=True))
        self.refused('unknown field "shiny"', catalog.read_pack, self.pack(rules={'shiny': 1}))
        self.refused('manifest.format', catalog.read_pack, self.pack(format=catalog.PACK_FORMAT + 1))
        self.refused('manifest.version', catalog.read_pack, self.pack(version=0))
        self.refused('manifest.kind', catalog.read_pack, self.pack(kind='font'))
        for bad in ('../he', 'iw', 'DE', '', None):
            self.refused('manifest.id', catalog.read_pack, self.pack(id=bad))
        self.refused('differ: names.tsv', catalog.read_pack, self.pack(extra_files=[('names.tsv', 'Berlin')]))
        self.refused('not a file a pack may hold', catalog.read_pack, self.pack(files={'../x': ''}))
        self.refused('not a file a pack may hold', catalog.read_pack, self.pack(files={'layouts/qwertz.xml': ''}))
        catalog.read_pack(self.pack(files={'layouts/qwertz.xml': ''}, layouts=['qwertz']))
        sha256 = hashlib.sha256(b'der\t5\n').hexdigest()
        for listed in ({'sha256': '0' * 64, 'bytes': 6}, {'sha256': sha256, 'bytes': 6.0}, {'sha256': sha256}, None):
            self.refused('not the size and SHA-256', catalog.read_pack, self.with_listed({'words.tsv': listed}))
        path = os.path.join(self.dir, 'x.zip')
        catalog.write_file(path, b'not a zip')
        self.refused('not a plain zip', catalog.read_pack, path)
        self.refused('must be named lang-de-3.zip', catalog.build, [self.pack(name='de.zip')], 1, [URL])

    def test_a_pack_without_words_says_so(self):
        layout = {'layouts/qwertz.xml': '<x/>'}
        words = {'words.tsv': None}
        self.refused('no words.tsv', catalog.read_pack, self.pack(files={**layout, **words}, layouts=['qwertz']))
        marked = {'layouts': ['qwertz'], 'layoutOnly': True}
        self.assertEqual(5, catalog.read_pack(self.pack(files={**layout, **words}, format=5, **marked))['minFormat'])
        self.refused('needs minFormat 5', catalog.read_pack, self.pack(files={**layout, **words}, format=5, minFormat=4, **marked))
        self.refused('the pack has words.tsv', catalog.read_pack, self.pack(files=layout, format=5, **marked))
        self.refused('the pack has bigrams.tsv', catalog.read_pack, self.pack(files={**layout, **words, 'bigrams.tsv': ''}, format=5, **marked))

    def with_listed(self, listed):
        path = os.path.join(self.dir, 'lang-de-3.zip')
        manifest = {'format': 1, 'kind': 'language', 'id': 'de', 'version': 3, 'name': 'D', 'englishName': 'G', 'files': listed}
        with zipfile.ZipFile(path, 'w') as z:
            z.writestr('manifest.json', json.dumps(manifest))
            z.writestr('words.tsv', 'der\t5\n')
        return path

    def test_a_broken_catalogue_is_neither_built_nor_signed(self):
        pack = self.pack()
        for url in ('http://packs.example', 'https://user@packs.example', 'https://packs.example:8443', 'https://', 'https://a b.example', 'ftp://x.example'):
            self.refused('urls', catalog.build, [pack], 1, [url])
        self.refused('serial', catalog.build, [pack], 0, [URL])
        self.refused('listed twice', catalog.build, [pack, pack], 1, [URL])
        good = json.loads(catalog.build([pack], 1, [URL]))
        for change in ({'format': 2}, {'serial': True}, {'serial': '1'}, {'packs': {}}, {'extra': 1}, {'packs': [{}]}):
            self.refused('catalog', catalog.sign, json.dumps({**good, **change}).encode(), KEY)
        self.refused('twice', catalog.sign, b'{"format": 1, "format": 1, "serial": 1, "packs": []}', KEY)


if __name__ == '__main__':
    unittest.main()
