#!/usr/bin/env python3
"""Self-test of make_words.py and of the table sources.tsv: python3 tools/langpacks/test_make_words.py"""
import bz2
import contextlib
import csv
import io
import os
import re
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_sources_table as table  # noqa: E402
import make_words as tool  # noqa: E402

UK, DE, ES = (tool.Letters(code, tool.table_letters(code)) for code in ('uk', 'de', 'es'))


def page(text, ns=0, extra=''):
    return '<page>\n<title>T</title>\n<ns>%d</ns>\n%s<revision>\n<text bytes="1">%s</text>\n</revision>\n</page>\n' % (ns, extra, text)


class Words(unittest.TestCase):
    def test_lower_case_and_foreign_letters(self):
        self.assertEqual(['größe', 'straße'], list(DE.words('Größe Straße café naïve слово 3D B2B')))
        self.assertEqual(['niño', 'pingüino'], list(ES.words('Niño, pingüino; garçon')))

    def test_a_foreign_letter_drops_the_whole_word_not_a_part(self):
        self.assertEqual([], list(UK.words('словоword сыр')))

    def test_ukrainian_apostrophes_are_one_and_stress_goes(self):
        self.assertEqual(["об'єкт"] * 3 + ['україна'], list(UK.words("об’єкт обʼєкт об'єкт Украї\u0301на")))

    def test_apostrophe_and_hyphen_only_between_letters(self):
        self.assertEqual(['ost-west', 'nord', 'haus'], list(DE.words("Ost-West Nord- 'Haus' a--b")))

    def test_decomposed_letters_are_composed(self):
        self.assertEqual(['größe'], list(DE.words('gro\u0308ße')))

    def test_turkish_i(self):
        letters = tool.Letters('tr', tool.table_letters('tr'))
        self.assertEqual(['ışık', 'istanbul'], list(letters.words('IŞIK İstanbul')))

    def test_marks_of_an_indic_script_stay_in_the_word(self):
        letters = tool.Letters('hi', tool.table_letters('hi'))
        self.assertEqual(['हिन्दी', 'में'], list(letters.words('हिन्दी में')))

    def test_extra_letters(self):
        self.assertEqual(['café'], list(tool.Letters('de', tool.table_letters('de') + ['é']).words('Café')))


class MarksAndApostropheLetters(unittest.TestCase):
    """The findings of the review of #928, and the same mistake in the other languages of the table."""

    def words(self, lang, text):
        return list(tool.Letters(lang, tool.table_letters(lang)).words(text))

    def test_vowel_points_are_taken_off_and_split_nothing(self):
        self.assertEqual(['שלום'], self.words('he', '\u05e9\u05c1\u05b8\u05dc\u05d5\u05b9\u05dd'))
        self.assertEqual(['كتاب'] * 2, self.words('ar', 'كِتَابٌ كتـاب'))
        self.assertEqual(['کتاب'], self.words('ur', 'کِتاب'))

    def test_no_mark_splits_a_word_in_any_language(self):
        for row in Table.read():
            if row['letters'] == 'unknown':
                continue
            letters = tool.Letters(row['code'], row['letters'].split(' '))
            base = next(ch for ch in sorted(letters.allowed) if ch.isalpha())
            for mark in '\u0301\u0323\u05b8\u064e\u0941\u0e31\u1dc6\u200c\u200d':
                found = list(letters.words(base * 2 + mark + base * 2))
                self.assertLessEqual(len(found), 1, (row['code'], hex(ord(mark))))

    def test_marks_that_compose_with_their_letter(self):
        # A grave makes one letter of е and и: stress in Russian, a letter of its own in Bulgarian and Macedonian.
        self.assertEqual(['привет', 'мир'] * 2, self.words('ru', 'приве\u0300т ми\u0300р прив\u0450т м\u045dр'))
        self.assertEqual(['с\u0450', '\u045d'], self.words('mk', 'с\u0450 и\u0300'))
        self.assertEqual(['\u045d'], self.words('bg', '\u045d'))
        self.assertEqual([], self.words('ru', '\u0453ора'))  # the Macedonian letter is no stressed г
        self.assertEqual(['שלום'], self.words('he', '\ufb2a\u05dc\u05d5\u05dd'))

    def test_hebrew_geresh_and_gershayim(self):
        self.assertEqual(["ג'ירפה"] * 2, self.words('he', "ג׳ירפה ג'ירפה"))
        self.assertEqual(['של'], self.words('he', 'צה״ל צה"ל "של"'))

    def test_armenian_marks_inside_a_word(self):
        self.assertEqual(['ինչպես'], self.words('hy', 'ինչպե՞ս'))

    def test_persian_joiner_stays_in_the_word_and_goes_elsewhere(self):
        self.assertEqual(['می\u200cخواهم', 'ما'], self.words('fa', 'می\u200cخواهم ما\u200c'))
        self.assertEqual(['haus'], self.words('de', 'Ha\u200cus'))

    def test_modifier_apostrophe_is_a_letter_where_the_table_says_so(self):
        self.assertEqual(['ʼyan', 'yan', 'maʼaikata'], self.words('ha', "ʼyan 'yan' ma'aikata"))
        self.assertEqual(['cʼhoar'] * 3, self.words('br', "c'hoar c’hoar cʼhoar"))
        self.assertEqual(['pʼunchay'], self.words('qu', "p'unchay"))

    def test_turned_comma_letter(self):
        self.assertEqual(['oʻzbek'] * 4 + ['bogʻ', 'maʼno'], self.words('uz', "oʻzbek o‘zbek o'zbek o’zbek bog‘ ma'no"))
        self.assertEqual(['ʻokina', 'hawaiʻi', 'hawaiʻi'], self.words('haw', "ʻokina Hawai‘i Hawai'i"))
        self.assertEqual(['toʻu'], self.words('to', 'toʻu'))

    def test_every_letter_of_the_table_is_read_back(self):
        for row in Table.read():
            if row['word_source'] == 'none':
                continue
            letters = tool.Letters(row['code'], row['letters'].split(' '))
            for item in row['letters'].split(' '):
                if item[0].isalpha() and not (row['code'] == 'uk' and item == 'ʼ'):
                    self.assertEqual([letters.normal(item)], list(letters.words(item)), (row['code'], item))


class SourceIsKept(unittest.TestCase):
    def test_an_output_over_the_source_is_refused(self):
        for name in ('de.txt', 'de.NOTICE.txt'):
            with tempfile.TemporaryDirectory() as folder:
                path = os.path.join(folder, name)
                with open(path, 'w', encoding='utf-8') as f:
                    f.write('Haus 30\nHaus 10\n')
                with self.assertRaises(SystemExit), contextlib.redirect_stderr(io.StringIO()):
                    with contextlib.redirect_stdout(io.StringIO()):
                        tool.main([path, '--lang', 'de', '--source', 'frequencywords', '--out', os.path.join(folder, '.')])
                with open(path, encoding='utf-8') as f:
                    self.assertEqual('Haus 30\nHaus 10\n', f.read())
                self.assertEqual([name], os.listdir(folder))


class Wikitext(unittest.TestCase):
    def test_markup_goes_and_text_stays(self):
        text = ("'''Berlin''' ist{{Info|a={{b|c}}}} die [[Stadt|Hauptstadt]] von [[Deutschland]].<ref>weg</ref>"
                '<ref name="x" /> [[Datei:B.jpg|mini|ein [[Bild]]]] [https://a.de Seite] [[Kategorie:Ort]]\n'
                '{| class="x"\n| Zelle\n|}\n&nbsp;Ende')
        self.assertEqual('berlin ist die hauptstadt von deutschland seite ende'.split(), list(DE.words(tool.plain(text))))

    def test_only_articles_are_read(self):
        dump = page('eins\nzwei') + page('nein', ns=1) + page('weiter', extra='<redirect title="X" />\n') + page('drei')
        self.assertEqual(['eins\nzwei', 'drei'], list(tool.articles(io.StringIO(dump))))


class Counting(unittest.TestCase):
    def test_count_lists(self):
        counts, pages, _ = tool.count_source('frequencywords', ['Haus 30\n', 'haus 5\n', 'дом 9\n'], DE)
        self.assertEqual(({'haus': 35}, None), (dict(counts), pages))
        with self.assertRaises(ValueError):
            tool.count_source('counts', ['haus\n'], DE)

    def test_tatoeba_counts_the_sentence_only(self):
        self.assertEqual({'das': 1, 'haus': 1}, dict(tool.count_source('tatoeba', ['1\tdeu\tDas Haus.\n'], DE)[0]))

    def test_cut_by_count_pages_and_number(self):
        counts = {'a': 50, 'b': 20, 'c': 19, 'd': 90, 'e': 20}
        pages = {'a': 3, 'b': 3, 'c': 9, 'd': 2, 'e': 3}
        self.assertEqual([('a', 50), ('b', 20), ('e', 20)], tool.cut(counts, pages, 20, 3, 10))
        self.assertEqual([('d', 90), ('a', 50)], tool.cut(counts, None, 20, 3, 2))


class Command(unittest.TestCase):
    def run_tool(self, name, data, *args):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        path = os.path.join(folder.name, name)
        with open(path, 'wb') as f:
            f.write(data)
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            tool.main([path, '--lang', 'de', '--out', folder.name, '--min-count', '1', '--min-pages', '1', *args])
        out = []
        for suffix in ('.txt', '.NOTICE.txt'):
            with open(os.path.join(folder.name, 'de' + suffix), encoding='utf-8', newline='') as f:
                out.append(f.read())
        return out

    def test_list_and_notice(self):
        words, note = self.run_tool('d.xml.bz2', bz2.compress(page('Haus und Haus').encode()), '--source', 'wikipedia')
        self.assertEqual('haus\t2\nund\t1\n', words)
        for part in ('License: CC-BY-SA-4.0', 'same license', 'Wikipedia contributors', 'd.xml.bz2 (SHA-256 '):
            self.assertIn(part, note)

    def test_a_cut_dump_is_an_error_unless_said(self):
        data = bz2.compress(page('Haus').encode()) + bz2.compress(page('Baum').encode())[:-20]
        with self.assertRaises(EOFError):
            self.run_tool('d.bz2', data, '--source', 'wikipedia')
        words, note = self.run_tool('d.bz2', data, '--source', 'wikipedia', '--partial')
        self.assertEqual('haus\t1\n', words)
        self.assertIn('the start of d.bz2', note)

    def test_licences_that_do_not_allow_it_are_refused(self):
        own = ['--source', 'text', '--credit', 'X', '--license-url', 'https://example.org/']
        for bad in ('CC-BY-NC-4.0', 'CC-BY-ND-4.0', 'unknown'):
            with self.assertRaises(SystemExit):
                self.run_tool('d.txt', b'Haus', *own, '--license', bad)
        with self.assertRaises(SystemExit):
            self.run_tool('d.txt', b'Haus', '--source', 'text')
        self.assertEqual('haus\t1\n', self.run_tool('d.txt', b'Haus', *own, '--license', 'CC-BY-4.0')[0])


class Table(unittest.TestCase):
    @staticmethod
    def read():
        with open(tool.TABLE, encoding='utf-8', newline='') as f:
            return list(csv.DictReader(f, delimiter='\t', quoting=csv.QUOTE_NONE))

    @classmethod
    def setUpClass(cls):
        cls.rows = cls.read()

    def test_columns_and_codes(self):
        self.assertEqual(table.COLUMNS, list(self.rows[0]))
        codes = [row['code'] for row in self.rows]
        self.assertEqual(len(codes), len(set(codes)))
        for row in self.rows:
            self.assertNotIn(None, row.values(), row['code'])
            self.assertRegex(row['code'], r'^[a-z]{2,3}(-[A-Z]{2}|-[A-Z][a-z]{3})?$')
            for column in ('name', 'own_name', 'script', 'direction', 'speakers', 'speakers_source', 'letters', 'looked_at'):
                self.assertTrue(row[column], (row['code'], column))

    def test_a_source_has_its_licence_and_the_tier_follows(self):
        for row in self.rows:
            has = row['word_source'] != 'none'
            self.assertEqual(has, row['license'] in tool.LICENSES, row['code'])
            self.assertEqual(has, row['license_url'].startswith('https://'), row['code'])
            self.assertIn(row['tier'], (table.FULL, table.LAYOUT, table.ENGINE))
            if row['tier'] == table.ENGINE:
                self.assertTrue(re.fullmatch('#91[0-5]', row['issue']), row['code'])
            else:
                self.assertEqual(has, row['tier'] == table.FULL, row['code'])

    def test_every_language_with_a_source_has_letters_the_tool_reads(self):
        for row in self.rows:
            if row['word_source'] != 'none':
                tool.Letters(row['code'], tool.table_letters(row['code']))

    def test_exemplar_sets(self):
        self.assertEqual(['a', 'b', 'c', 'ch', '-', '\u0301'], table.unicode_set(r'[a-c {ch} \- \u0301]'))


if __name__ == '__main__':
    unittest.main()
