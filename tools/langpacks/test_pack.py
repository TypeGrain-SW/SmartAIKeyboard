#!/usr/bin/env python3
"""Tests of pack_pairs.py and make_pack.py (#989). Run: python3 tools/langpacks/test_pack.py"""
import argparse
import bz2
import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
import unittest.mock
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_pack  # noqa: E402
import pack_pairs  # noqa: E402
import pack_words  # noqa: E402

class Pairs(unittest.TestCase):
    words = ['la', 'casa', 'es', 'tom']

    def count(self, text):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'x.txt')
            with open(path, 'w', encoding='utf-8', newline='\n') as f:
                f.write(text)
            return pack_pairs.count_pairs([path], self.words, pack_words.lowering('es'))

    def mixed(self, talk, wiki, **options):
        return pack_pairs.mix(self.count(talk), self.count(wiki), self.words, options.pop('names', set()), **options)

    def test_pairs_stop_at_signs_and_unknown_words(self):
        got = self.mixed('', 'La casa | es la · casa blanca es\n#\n' * 3)
        self.assertEqual(got, [('la', 'casa', 3), ('es', 'la', 3), ('<s>', 'la', 3)])

    def test_tatoeba_counts_more(self):
        self.assertEqual(self.mixed('la casa\n', 'la casa\n', factor=10), [('la', 'casa', 11), ('<s>', 'la', 11)])

    def test_the_factor_follows_the_size_of_the_two_texts(self):
        self.assertEqual([pack_pairs.factor_of(100, 1000, .7), pack_pairs.factor_of(100, 50, .7), pack_pairs.factor_of(0, 50, .7)], [7, 1, 1])

    def test_a_name_has_no_pairs_from_tatoeba(self):
        self.assertEqual(self.mixed('es tom\n', '', names={'tom'}, factor=10), [('<s>', 'es', 10)])

    def test_an_elided_part_has_a_pair_where_it_would_join(self):
        # "al" and "del" are words, "perl" is none; "d'ell" has no word before it and "d" is not asked for.
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'a.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write("Vaig a l'escola de l'home\nD'ell | l'home\nA L'escola per l'aigua a d'ell\n#\n")
            words = {'vaig', 'a', 'al', 'de', 'del', 'per', 'ad', "l'escola", "l'home"}
            self.assertEqual(pack_pairs.before_parts([path], words, {'l'}, str.lower), {('a', 'l'): 2, ('de', 'l'): 1})

    def test_a_dropped_word_has_no_pairs(self):
        self.assertEqual(self.mixed('la casa\n', '', gone={'casa'}, factor=10), [('<s>', 'la', 10)])

    def test_the_most_frequent_stay(self):
        self.assertEqual(self.mixed('la casa es\nla casa\n', '', most=2, factor=10), [('la', 'casa', 20), ('<s>', 'la', 20)])

    def test_pairs_lower_the_cost_of_a_word(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('la casa\n')
            shares, low = {'la': .5, 'casa': .1, 'es': .4}, pack_words.lowering('es')
            self.assertLess(pack_pairs.bits([('la', 'casa', 20)], shares, [path], low), pack_pairs.bits([], shares, [path], low))


class Pack(unittest.TestCase):
    """The one command, on a made-up Wikipedia and Tatoeba."""

    def downloads(self, folder):
        texts = {'spa': ['la casa es de mi madre', 'el perro no es de la casa', 'también voy a la casa'], 'eng': ['the house is mine']}
        for code, rows in texts.items():
            with bz2.open(os.path.join(folder, code + '_sentences.tsv.bz2'), 'wt', encoding='utf-8') as f:
                for i in range(300):
                    f.write('%d\t%s\t%s %s\n' % (i, code, rows[i % len(rows)], ' '.join(rows[(i // 7) % len(rows)].split()[:i % 5])))
        page = '<page>\n<ns>0</ns>\n<text>La casa %s es de la madre en Madrid. El perro también es de la casa %s.</text>\n</page>\n'
        with bz2.open(os.path.join(folder, 'eswiki-20260101-pages-articles.xml.bz2'), 'wt', encoding='utf-8') as f:
            f.write('<mediawiki>\n<dbname>eswiki</dbname>\n')
            for i in range(60):
                f.write(page % ('a' * (i % 30 + 2), 'e' * (i % 29 + 2)))
            f.write('</mediawiki>\n')
        os.mkdir(os.path.join(folder, 'rude'))
        with open(os.path.join(folder, 'rude', 'ldnoobw_es.txt'), 'w', encoding='utf-8') as f:
            f.write('Perro\ntwo words\n')

    def build(self, root, name):
        out = os.path.join(root, name)
        with contextlib.redirect_stdout(io.StringIO()):
            make_pack.main(['--lang', 'es', '--downloads', os.path.join(root, 'dl'), '--work', out, '--out', out, '--others', 'en'])
        with open(os.path.join(out, 'lang-es-1.zip'), 'rb') as f:
            return f.read()

    def test_the_same_downloads_give_the_same_pack(self):
        with tempfile.TemporaryDirectory() as root:
            os.mkdir(os.path.join(root, 'dl'))
            self.downloads(os.path.join(root, 'dl'))
            first = self.build(root, 'one')
            self.assertEqual(first, self.build(root, 'two'))
            self.assertEqual(first, self.build(root, 'one'))  # with the sentences kept from the first run
            with zipfile.ZipFile(io.BytesIO(first)) as z:
                manifest = json.loads(z.read('manifest.json'))
                words = z.read('words.tsv').decode('utf-8')
                self.assertIn('la casa\t', z.read('bigrams.tsv').decode('utf-8'))
                self.assertEqual(z.read('rude.txt').decode('utf-8'), 'perro\n')
                self.assertEqual(z.read('names.tsv').decode('utf-8'), 'Madrid\n')
                self.assertIn('n\tñ\t0.3\tkeys\n', z.read('spelling.tsv').decode('utf-8'))
                self.assertNotIn(b'\r', z.read('layouts/qwerty-es.xml'))
            self.assertIn('también\t', words)
            self.assertEqual((manifest['id'], manifest['name'], manifest['defaultLayout']), ('es', 'Español', 'qwerty-es'))
            self.assertEqual(manifest['longPress']['n'], 'ñ')
            self.assertEqual({c['name'] for c in manifest['credits']} & {'Wikipedia', 'Tatoeba'}, {'Wikipedia', 'Tatoeba'})

    def test_a_missing_download_is_said(self):
        with tempfile.TemporaryDirectory() as root, self.assertRaises(SystemExit) as stop:
            make_pack.main(['--lang', 'es', '--downloads', root, '--work', root, '--out', root])
        self.assertIn('spa_sentences.tsv.bz2', str(stop.exception))

    def test_a_dump_without_a_sentence_is_refused(self):
        with tempfile.TemporaryDirectory() as root:
            self.downloads(root)
            with bz2.open(os.path.join(root, 'eswiki-20260101-pages-articles.xml.bz2'), 'wt', encoding='utf-8') as f:
                f.write('<dbname>eswiki</dbname>\n</mediawiki>\n')
            with self.assertRaises(SystemExit) as stop, contextlib.redirect_stdout(io.StringIO()):
                make_pack.main(['--lang', 'es', '--downloads', root, '--work', root, '--out', root, '--others', 'en'])
            self.assertIn('no sentence', str(stop.exception))

    def test_a_language_without_a_layout_is_said_at_once(self):
        with tempfile.TemporaryDirectory() as root, self.assertRaises(SystemExit) as stop:
            make_pack.main(['--lang', 'hi', '--downloads', root, '--work', root, '--out', root])
        self.assertIn('no layout', str(stop.exception))

    def test_a_language_of_the_app_keeps_its_rules(self):
        manifest = make_pack.manifest_of('ru', 1, {}, [])
        with open(os.path.join(make_pack.BUNDLED, 'ru', 'manifest.json'), encoding='utf-8') as f:
            self.assertEqual(manifest['rules'], json.load(f)['rules'])
        self.assertEqual(manifest['rules']['equivalentLetters'], {'ё': 'е'})
        self.assertGreaterEqual(manifest['minFormat'], 3)  # what its particles need
        self.assertIn('wordPrefixes', make_pack.rules_of('he'))
        self.assertEqual((make_pack.rules_of('en'), make_pack.rules_of('es')), ({}, {}))
        self.assertEqual(make_pack.manifest_of('el', 1, {}, [])['rules'], {'finalForms': {'ς': 'σ'}})
        self.assertIn('dell', make_pack.manifest_of('it', 1, {}, [])['rules']['elidedParts'])
        self.assertEqual(make_pack.manifest_of('fr', 1, {}, [])['minFormat'], 8)  # an older app would refuse the rule

    def test_the_catalan_pack_names_its_mark_and_its_elided_parts(self):
        catalan = make_pack.manifest_of('ca', 1, {}, [])
        self.assertEqual(catalan['rules'], {'wordMarks': '·', 'letterMarks': '·', 'elidedParts': ['d', 'l', 'm', 'n', 's', 't']})
        self.assertEqual((catalan['minFormat'], catalan['longPress']['l']), (8, '·'))
        rows = make_pack.spelling('ca')
        self.assertIn('c\tç\t0.3\tkeys', rows)
        self.assertFalse([row for row in rows if '·' in row])  # "collegi" is short of a sign, no "l" stands for it

    def test_belarusian_yo_is_behind_a_long_press(self):
        self.assertEqual(make_pack.spelling('be'), ['е\tё\t0.3\tkeys'])  # "сення" is "сёння"

    def test_the_neighbours_are_read_and_have_a_table_row(self):
        for lang, others in make_pack.NEIGHBOURS.items():
            for other in [lang, *others]:
                self.assertTrue(make_pack.make_words.known(make_pack.make_words.table_row(other), 'iso639_3'), other)
            self.assertFalse(set(others) & {lang, *make_pack.OTHERS}, lang)

    def test_the_german_pack_says_how_its_nouns_are_written(self):
        german = make_pack.manifest_of('de', 1, {}, [])
        self.assertEqual(german['rules'], {'nounCapitals': True, 'compoundJoints': ['s', 'n', 'en', 'es'], 'offeredLetters': 'ß',
                                           'digraphs': {'ae': 'ä', 'oe': 'ö', 'ue': 'ü', 'ss': 'ß'}})
        self.assertEqual((german['format'], german['minFormat']), (7, 7))
        self.assertLess(make_pack.manifest_of('es', 1, {}, [])['minFormat'], 7)

    def test_packs_without_noun_capitals_name_their_joints(self):
        dutch = make_pack.manifest_of('nl', 1, {}, [])
        self.assertEqual((dutch['rules'], dutch['format'], dutch['minFormat']), ({'compoundJoints': ['s', 'en', 'e']}, 9, 9))
        self.assertEqual([lang for lang in ('cs', 'da', 'en', 'et', 'fi', 'hu', 'nb', 'ru', 'sv') if 'compoundJoints' in make_pack.rules_of(lang)],
                         ['da', 'et', 'fi', 'hu', 'nb', 'sv'])
        self.assertEqual(make_pack.manifest_of('hu', 1, {}, [])['minFormat'], 9)  # no joint is a rule, too
        self.assertEqual(make_pack.manifest_of('de', 1, {}, [])['minFormat'], 7)  # as before

    def test_the_elided_letter_is_a_word_but_no_name(self):
        with tempfile.TemporaryDirectory() as root:
            talk, wiki = os.path.join(root, 'talk.txt'), os.path.join(root, 'wiki.txt')
            with open(talk, 'w', encoding='utf-8') as f:
                f.write("il voit l'eau et le point L ici\n" * 40)
            with open(wiki, 'w', encoding='utf-8') as f:
                f.write("elle voit l'eau et le point L ici\n#\n" * 40)
            options = argparse.Namespace(weight=.7, max_words=100, max_pairs=100, pair_share=.3)
            files, dropped, words, pairs = make_pack.word_files('fr', talk, [wiki], [], options, say=lambda text: None)
        self.assertEqual(words['l'], words["l'eau"])
        self.assertIn(('voit', "l'eau"), [p[:2] for p in pairs])
        self.assertNotIn('l', [w for p in pairs for w in p[:2]])  # with "voit l" the app reads "leau" as "l eau"
        self.assertNotIn('L', files['names.tsv'].decode('utf-8').split())
        self.assertNotIn('l\t', dropped.decode('utf-8'))

    def test_an_abbreviation_spelled_like_an_elided_word_stays(self):
        with tempfile.TemporaryDirectory() as root:
            talk, wiki = os.path.join(root, 'talk.txt'), os.path.join(root, 'wiki.txt')
            with open(talk, 'w', encoding='utf-8') as f:
                f.write("vedo ch'io sono qui\nvedo la targa CH qui\n" * 40)
            with open(wiki, 'w', encoding='utf-8') as f:
                f.write("vedo ch'io sono qui\nvedo la targa CH qui\n#\n" * 400)
            options = argparse.Namespace(weight=.7, max_words=100, max_pairs=100, pair_share=.3)
            files, _, words, _ = make_pack.word_files('it', talk, [wiki], [], options, say=lambda text: None)
        self.assertIn('ch', words)
        self.assertEqual(files['abbrev.tsv'], b'CH ?\n')  # an offer only: "ch'io" is no "CH'io"

    def test_a_word_pushed_out_by_an_elided_one_leaves_nothing_behind(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write("il voit l'eau ici\n#\n" * 60 + "il voit Zorro ici\n#\n" * 40)
            options = argparse.Namespace(weight=.5, max_words=5, max_pairs=100, pair_share=.5)
            files, dropped, words, pairs = make_pack.word_files('fr', path, [path], [], options, say=lambda text: None)
        self.assertEqual(sorted(words), ['ici', 'il', 'l', "l'eau", 'voit'])
        self.assertEqual(files['names.tsv'], b'')
        self.assertFalse([p for p in pairs if 'zorro' in p])
        self.assertIn('zorro\t80\tcut\n', dropped.decode('utf-8'))

    def test_the_limit_does_not_take_the_elided_part_with_its_word(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('il voit ici demain\n#\n' * 60 + "il voit ici l'eau\n#\n" * 40)
            options = argparse.Namespace(weight=.5, max_words=5, max_pairs=100, pair_share=.5)
            _, dropped, words, _ = make_pack.word_files('fr', path, [path], [], options, say=lambda text: None)
        self.assertEqual(sorted(words), ['demain', 'ici', 'il', 'l', 'voit'])
        self.assertIn("l'eau\t80\tcut\n", dropped.decode('utf-8'))

    def test_a_portuguese_plural_of_a_rude_word(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('limão\n')
            for lang in ('pt-BR', 'pt-PT'):
                self.assertEqual(make_pack.rude_words([path], {'limões': 1, 'limão': 1}, lang), ['limão', 'limões'])

    def test_a_pack_of_a_language_of_the_app_has_the_lists_of_the_app(self):
        own = make_pack.app_files('ru')
        self.assertEqual(sorted(own), ['abbrev.tsv', 'emoji.tsv', 'misspell.tsv', 'misspell_endings.tsv', 'names.tsv', 'phrases.tsv',
                                       'rude.txt', 'rules.txt', 'spelling.tsv'])
        self.assertIn('ь\t'.encode(), own['spelling.tsv'])
        self.assertNotIn(b'\r', b''.join(own.values()))
        self.assertEqual(make_pack.app_files('es'), {})
        # Every list of the app by its folder: a new one must get its place in a pack, too.
        folders = {name.split('/')[0] for name in make_pack.APP_FILES.values()} | {'dict'}
        there = {os.path.basename(root) for root, _, names in os.walk(make_pack.ASSETS) if any(n.startswith('ru.') for n in names)}
        self.assertEqual(there, folders)

    def test_the_russian_pack_has_them(self):
        with tempfile.TemporaryDirectory() as root:
            dl = os.path.join(root, 'dl')
            os.mkdir(dl)
            for code, text in (('rus', 'дом стоит на горе у моря'), ('eng', 'the house is mine')):
                with bz2.open(os.path.join(dl, code + '_sentences.tsv.bz2'), 'wt', encoding='utf-8') as f:
                    f.writelines('%d\t%s\t%s %s\n' % (i, code, text, ' '.join(text.split()[:i % 5])) for i in range(300))
            with bz2.open(os.path.join(dl, 'ruwiki-20260101-pages-articles.xml.bz2'), 'wt', encoding='utf-8') as f:
                f.write('<mediawiki>\n<dbname>ruwiki</dbname>\n')
                f.writelines('<page>\n<ns>0</ns>\n<text>Дом %s стоит на горе у моря.</text>\n</page>\n' % ('а' * (i % 30 + 2)) for i in range(60))
                f.write('</mediawiki>\n')
            with contextlib.redirect_stdout(io.StringIO()):
                make_pack.main(['--lang', 'ru', '--downloads', dl, '--work', root, '--out', root, '--others', 'en'])
            with zipfile.ZipFile(os.path.join(root, 'lang-ru-1.zip')) as z:
                for name, data in make_pack.app_files('ru').items():
                    self.assertEqual(z.read(name), data)
                self.assertIn('дом', z.read('words.tsv').decode('utf-8'))
                manifest = json.loads(z.read('manifest.json'))
        self.assertEqual(manifest['rules']['rareSpellingSlipLength'], 10)
        self.assertEqual(manifest['credits'][-1]['name'], 'TypeGrain')

    def test_a_georgian_name_keeps_its_letters(self):
        self.assertEqual(make_pack.manifest_of('ka', 1, {}, [])['name'], make_pack.make_words.table_row('ka')['own_name'])
        self.assertEqual(make_pack.manifest_of('es', 1, {}, [])['name'], 'Español')

    def test_a_refused_pack_leaves_the_old_one(self):
        with tempfile.TemporaryDirectory() as root:
            os.mkdir(os.path.join(root, 'dl'))
            self.downloads(os.path.join(root, 'dl'))
            good = self.build(root, 'one')
            most, make_pack.catalog.MAX_PACK_BYTES = make_pack.catalog.MAX_PACK_BYTES, 100
            try:
                with self.assertRaises(SystemExit) as stopped:
                    self.build(root, 'one')
            finally:
                make_pack.catalog.MAX_PACK_BYTES = most
            self.assertIn('refused', str(stopped.exception))
            with open(os.path.join(root, 'one', 'lang-es-1.zip'), 'rb') as f:
                self.assertEqual(f.read(), good)
            self.assertEqual([n for n in os.listdir(os.path.join(root, 'one')) if n.endswith('.part')], [])
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                make_pack.main(['--lang', 'es', '--downloads', root, '--work', root, '--out', root, '--version', '0'])

    def test_the_index_of_a_dump_is_not_read(self):
        with tempfile.TemporaryDirectory() as root:
            names = ['eswiki-20260101-pages-articles-multistream-index.txt.bz2', 'eswiki-20260101-pages-articles-multistream.xml.bz2',
                     'eswiki-20260101-pages-articles-multistream-index1.txt-p1p9.bz2', 'eswiki-20260101-pages-articles1.xml-p1p9.bz2']
            for name in names:
                open(os.path.join(root, name), 'w').close()
            self.assertEqual([os.path.basename(p) for p in make_pack.wiki_dumps(root, 'es')], [names[1], names[3]])

    def test_a_letter_with_a_key_of_its_own_is_not_hidden(self):
        self.assertEqual(make_pack.hidden_letters('es'), set('áéíóúü'))  # "ñ" has a key
        self.assertEqual(make_pack.hidden_letters('sv') & set('åäöé'), {'é'})

    def test_turkish_letters_have_keys_but_are_left_out(self):
        self.assertEqual(make_pack.hidden_letters('tr'), set('çğıöşü'))

    def test_a_form_of_a_listed_word_stays_as_the_word_itself_does(self):
        with tempfile.TemporaryDirectory() as root:
            path, listed = os.path.join(root, 'x.txt'), os.path.join(root, 'list.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('bir kapı\n' * 300 + 'bir kapi\nbir kapi\n')
            with open(listed, 'w', encoding='utf-8') as f:
                f.write('kap\n')
            own = make_pack.rude_words([listed], None, 'tr')
            self.assertLessEqual({'kap', 'kapi', 'kapı'}, set(own))
            options = argparse.Namespace(weight=.5, max_words=9, pair_share=.7, max_pairs=9)
            _, _, words, _ = make_pack.word_files('tr', path, [path], [], options, say=lambda text: None, own=own)
        self.assertEqual(sorted(words), ['bir', 'kapi', 'kapı'])
        self.assertEqual(make_pack.rude_words([], {}, 'tr'), [])

    def test_a_word_of_its_own_stays_beside_the_one_with_accents(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('bir saç\n' * 300 + 'bir sac\nbir sac\nbir cok\nbir cok\n' + 'bir çok\n' * 300)
            options = argparse.Namespace(weight=.5, max_words=9, pair_share=.7, max_pairs=9)
            for own, there in (((), ['bir', 'sac', 'saç', 'çok']), (['cok'], ['bir', 'cok', 'sac', 'saç', 'çok'])):
                _, _, words, _ = make_pack.word_files('tr', path, [path], [], options, say=lambda text: None, own=own)
                self.assertEqual(sorted(words), there)

    def test_nothing_held_out_is_no_error(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'tatoeba.test.txt')
            for text in ('', 'nada\n'):
                with open(path, 'w', encoding='utf-8') as f:
                    f.write(text)
                self.assertIsNone(make_pack.held_out('es', {'la': 1}, [], path))

    def test_words_past_the_limit_are_listed(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('la casa\nla casa\nla mesa\nla mesa\nla casa\n')
            options = argparse.Namespace(weight=.5, max_words=2, pair_share=.7, max_pairs=9)
            files, dropped, words, _ = make_pack.word_files('es', path, [path], [], options, say=lambda text: None)
        self.assertEqual(sorted(words), ['casa', 'la'])
        self.assertIn('mesa\t2\tcut\n', dropped.decode('utf-8'))

    def test_a_rude_word_in_the_plural_loses_its_accent_and_no_other_gender_is_made(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('ladrón\nmesa\n')
            words = dict.fromkeys(['ladrones', 'ladrona', 'mesas', 'meso', 'mesos'], 1)
            self.assertEqual(make_pack.rude_words([path], words, 'es'), ['ladrona', 'ladrones', 'ladrón', 'mesa', 'mesas'])

    def test_forms_with_an_umlaut_and_of_a_soft_ending(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            for lang, entry, there in (('de', 'schatz\nloch\nbaum', ['baum', 'bäume', 'loch', 'löcher', 'schatz', 'schätze']),
                                       ('uk', 'тінь\nгай\nвікно', ['вікна', 'вікно', 'гай', 'гаї', 'тінь', 'тіні'])):
                with open(path, 'w', encoding='utf-8') as f:
                    f.write(entry + '\n')
                self.assertEqual(make_pack.rude_words([path], dict.fromkeys(there, 1), lang), there)

    def test_rude_words_the_open_lists_lack(self):
        words = dict.fromkeys(['kurac', 'merda', 'skit', 'skola'], 1)
        for lang, marked in (('hr', 'kurac'), ('bs', 'kurac'), ('ca', 'merda'), ('sv', 'skit')):
            got = make_pack.rude_words([], words, lang)
            self.assertIn(marked, got)
            self.assertNotIn('skola', got)
        self.assertEqual(make_pack.rude_words([], words, 'de'), [])
        for lang, more in make_pack.RUDE_MORE.items():
            self.assertLessEqual(more, set(make_pack.rude_words([], None, lang)))  # none is in not_rude.tsv

    def test_a_form_is_marked_when_the_pack_lacks_the_word_itself(self):
        self.assertEqual(make_pack.rude_words([], {'huorat': 1, 'talo': 1}, 'fi'), ['huorat'])
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('ѣѣѡѯ\n')  # "туся" in a damaged list
            self.assertEqual(make_pack.rude_words([path], {'тусята': 1}, 'bg'), ['тусята'])

    def test_a_rude_word_behind_an_elided_one(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'list.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('arbre\n')
            words = dict.fromkeys(["l'arbre", "d'arbres", 'arbres', "l'arbuste"], 1)
            self.assertEqual(make_pack.rude_words([path], words, 'fr'), ['arbre', 'arbres', "d'arbres", "l'arbre"])
            self.assertEqual(make_pack.rude_words([path], words, 'pt-BR'), ['arbre', 'arbres', "d'arbres"])  # "d'água"
            self.assertEqual(make_pack.rude_words([path], words, 'es'), ['arbre', 'arbres'])

    def test_a_rude_form_that_only_stands_behind_an_elided_word(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'list.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('arbre\n')
            self.assertEqual(make_pack.rude_words([path], {"d'arbres": 1, "d'arbustes": 1}, 'fr'), ['arbre', "d'arbres"])

    def test_both_kinds_of_portuguese_use_the_same_lists(self):
        with tempfile.TemporaryDirectory() as root:
            os.mkdir(os.path.join(root, 'rude'))
            path = os.path.join(root, 'rude', 'ldnoobw_pt.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('gato\naranha\n')
            for lang in ('pt-BR', 'pt-PT'):
                self.assertEqual(make_pack.rude_files(root, lang), {'ldnoobw': path})
                self.assertEqual(make_pack.rude_words([path], {'gatos': 1}, lang), ['gato', 'gatos'])

    def test_a_language_without_a_list_takes_its_neighbours(self):
        with tempfile.TemporaryDirectory() as root:
            os.mkdir(os.path.join(root, 'rude'))
            path = os.path.join(root, 'rude', 'ldnoobw-v2_hr.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('mačka\nabortus\n')
            self.assertEqual(make_pack.rude_files(root, 'bs'), {'ldnoobw-v2': path})
            self.assertEqual(make_pack.rude_words([path], {'mačke': 1, 'mačkama': 1}, 'bs'), ['mačka', 'mačkama', 'mačke'])  # "abortus" is ordinary

    def test_a_welsh_word_changes_its_first_letter(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('cath\n')
            found = make_pack.rude_words([path], dict.fromkeys(['gath', 'chath', 'nghath', 'cathod', 'gathod', 'math']), 'cy')
            self.assertEqual(found, ['cath', 'cathod', 'chath', 'gath', 'gathod', 'nghath'])

    def test_a_pack_without_a_list_of_rude_words_says_so(self):
        self.assertIn('the pack marks none', make_pack.credits_of([], {})[0]['note'])
        self.assertNotIn('the pack marks none', make_pack.credits_of([], {'ldnoobw-v2': 'x'})[0]['note'])
        self.assertNotIn('the pack marks none', make_pack.credits_of([], {}, {'rude.txt': b''})[0]['note'])

    def test_the_persian_pack_keeps_the_half_space_in_the_word(self):
        persian = make_pack.manifest_of('fa', 1, {}, [])
        self.assertEqual(persian['rules'], {'wordMarks': '\u200c', 'letterMarks': '\u200c'})
        self.assertGreaterEqual(persian['minFormat'], 6)  # an older app would refuse the rule

    def test_the_rules_of_the_fifth_wave(self):
        self.assertEqual(make_pack.rules_of('is'), {'compoundJoints': []})
        self.assertEqual(make_pack.rules_of('hy'), {'wordMarks': '՛՜՞'})
        with open(os.path.join(make_pack.layouts.FOLDER, 'armenian-phonetic.xml'), 'rb') as f:
            self.assertEqual(make_pack.layouts.missing(make_pack.layouts.parse(f.read()), list('և՛՜՞։')), [])

    def test_an_azerbaijani_list_in_english_letters(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('qushchu\nqara\n')
            self.assertEqual(set(make_pack.rude_words([path], {'quşçu': 1, 'quşçular': 1, 'qar': 1}, 'az')) & {'quşçu', 'quşçular', 'qar'}, {'quşçu', 'quşçular'})

    def test_the_spare_list_is_for_languages_the_others_lack(self):
        with tempfile.TemporaryDirectory() as root:
            os.mkdir(os.path.join(root, 'rude'))
            for name in ('ldnoobw-v2_ro', 'ldnoobw-v2_nl', 'ldnoobw_nl'):
                with open(os.path.join(root, 'rude', name + '.txt'), 'w', encoding='utf-8') as f:
                    f.write('gato\n')
            self.assertEqual([list(make_pack.rude_files(root, x)) for x in ('ro', 'nl')], [['ldnoobw-v2'], ['ldnoobw']])

    def test_another_row_of_the_table_leaves_the_sentences(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('la casa')
            rows = {'es': {'letters': 'a b'}, 'fr': {'letters': 'a'}}
            with unittest.mock.patch.object(make_pack.make_words, 'table_row', lambda lang: rows[lang]):
                spanish, french = make_pack.state('es', path, None), make_pack.state('fr', path, None)
                rows['es'] = {'letters': 'a b ñ'}
                self.assertNotEqual(make_pack.state('es', path, None), spanish)
                self.assertEqual(make_pack.state('fr', path, None), french)

    def test_a_damaged_entry_is_read_when_the_pack_has_the_word(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('ѣѣѡѯ\nkotka\n')  # "туся", and a word of other letters
            self.assertEqual(make_pack.rude_words([path], {'туся': 1, 'мята': 1}, 'bg'), ['туся'])
            self.assertEqual(make_pack.rude_words([path], {}, 'bg'), [])

    def test_an_ordinary_word_of_a_rude_list_is_offered(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('Martillo\ngato\n')
            self.assertEqual(make_pack.rude_words([path], {'martillos': 1}, 'es'), ['gato'])
            self.assertEqual(make_pack.rude_words([path], {}, 'de'), ['gato', 'martillo'])
            with open(path, 'w', encoding='utf-8') as f:
                f.write('caco\n')
            self.assertEqual(make_pack.rude_words([path], {'caca': 1, 'cacos': 1}, 'es'), ['caco', 'cacos'])  # nor as a form

    def test_forms_of_a_rude_word_only_when_the_pack_has_them(self):
        with tempfile.TemporaryDirectory() as root:
            path = os.path.join(root, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('gato\nun gato\n#\n')
            self.assertEqual(make_pack.rude_words([path], {'gatos': 1, 'gatas': 1, 'gatera': 1}, 'es'), ['gatas', 'gato', 'gatos'])


if __name__ == '__main__':
    unittest.main()
