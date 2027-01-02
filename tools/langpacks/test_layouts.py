#!/usr/bin/env python3
"""Self-test of layouts.py and of the layouts and their table: python3 tools/langpacks/test_layouts.py"""
import contextlib
import io
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import layouts as tool  # noqa: E402

LAYOUTS = tool.load_layouts()
LANGUAGES = tool.load_table(tool.LANGUAGES)
SOURCES = tool.load_table(tool.SOURCES)
# The layouts that are in the app, copied from tool.FOLDER.
ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets', 'layouts')
ROW = {r['code']: r for r in LANGUAGES}
DIGITS = [(d, []) for d in '1234567890']


def xml(body, head='<keyboard>'):
    return ('%s%s</keyboard>' % (head, body)).encode('utf-8')


def layout(*rows):
    return [DIGITS] + [[(k, []) for k in row] for row in rows]


def letter_rows(name):
    return [''.join(k for k, _ in row) for row in LAYOUTS[name][1:]]


class Data(unittest.TestCase):
    def test_everything_is_right(self):
        self.assertEqual([], tool.check_all(LAYOUTS, LANGUAGES, SOURCES))

    def test_every_alphabetic_language_has_a_row(self):
        wanted = tool.wanted_rows(SOURCES)
        self.assertEqual(177, len(wanted))
        self.assertEqual(set(wanted) | set(tool.SECOND_SCRIPT), set(ROW))

    def test_the_columns(self):
        self.assertEqual(tool.COLUMNS, list(LANGUAGES[0]))
        for row in LANGUAGES:
            self.assertNotIn(None, list(row) + list(row.values()), row['code'])

    def test_known_layouts(self):
        self.assertEqual(['qwertzuiop', 'asdfghjkl', 'yxcvbnm'], letter_rows('qwertz'))
        self.assertEqual(['qwfpgjluy', 'arstdhneio', 'zxcvbkm'], letter_rows('colemak'))
        self.assertEqual(['йцукенгшщзхї', 'фівапролджє', 'ячсмитьбю'], letter_rows('jcuken-uk'))
        self.assertEqual('azerty', tool.layouts_of(ROW['fr'])[0])
        self.assertEqual('qwerty-tr', tool.layouts_of(ROW['tr'])[0])

    def test_the_copies_in_the_app_are_the_same(self):
        names = sorted(os.listdir(ASSETS))
        self.assertEqual(sorted(name + '.xml' for name in tool.GENERIC), names)
        for name in names:
            with open(os.path.join(ASSETS, name), encoding='utf-8') as asset, \
                    open(os.path.join(tool.FOLDER, name), encoding='utf-8') as source:
                self.assertEqual(source.read(), asset.read(), name + ': copy it from tools/langpacks/layouts to assets/layouts')

    def test_georgian_has_no_shift(self):
        for name in ('georgian', 'georgian-qwerty'):
            with open(os.path.join(tool.FOLDER, name + '.xml'), encoding='utf-8') as f:
                self.assertIn('cased="false"', f.read())

    def test_a_letter_without_a_key_of_its_own_shows_on_the_key_it_is_under(self):
        """The corner of a key has the first of its long press (#1310). Only a letter with a mark needs no sign: one looks under the plain letter."""
        for name, under in (('georgian-qwerty', 'წჭ რღ ტთ სშ ჯჟ ზძ ცჩ'), ('armenian-phonetic', 'եև')):
            first = {key: own[0] for row in LAYOUTS[name][1:] for key, own in row if own}
            self.assertEqual({key: letter for key, letter in under.split()}, {key: first[key] for key, _ in under.split()}, name)


class Arabic(unittest.TestCase):
    def test_the_pages(self):
        self.assertEqual(['ضصثقفغعهخحج', 'شسيبلاتنمكط', 'ذءؤرىةوزظد'], letter_rows('arabic'))
        self.assertEqual(['ضصثقفغعهخحج', 'شسیبلاتنمکگ', 'ظطژزرذدپوچ'], letter_rows('persian'))
        self.assertEqual(['قوعرتےءیہپٹ', 'اسدفگحجکلھخ', 'زشچطبنمںڑ'], letter_rows('urdu'))

    def test_only_these_languages_of_the_script(self):
        wanted = tool.wanted_rows(SOURCES)
        self.assertEqual({'ar', 'fa', 'ur'}, {c for c, r in wanted.items() if r['script'] == 'Arab'})

    def test_no_shift(self):
        for name in ('arabic', 'persian', 'urdu'):
            with open(os.path.join(tool.FOLDER, name + '.xml'), encoding='utf-8') as f:
                self.assertIn('cased="false"', f.read())

    def test_the_other_digits_are_on_the_long_press(self):
        for name, first, second in (('arabic', '١٢٣٤٥٦٧٨٩٠', '1234567890'), ('persian', '۱۲۳۴۵۶۷۸۹۰', '1234567890'),
                                    ('urdu', '1234567890', '۱۲۳۴۵۶۷۸۹۰')):
            row = LAYOUTS[name][0]
            self.assertEqual(list(first), [key for key, _ in row])
            self.assertEqual([[a, b] for a, b in zip(first, second)], [own[:2] for _, own in row])

    def test_every_page_has_all_the_vowel_marks_lam_alef_and_tatweel(self):
        for code in ('ar', 'fa', 'ur'):
            rows = tool.with_long_press(LAYOUTS[tool.layouts_of(ROW[code])[0]], tool.long_press(ROW[code]['long_press']))
            self.assertEqual([], tool.missing(rows, list('\u064b\u064c\u064d\u064e\u064f\u0650\u0651\u0652\u0670\u0640') + list('أإآؤئةى')), code)
            self.assertIn('لا', tool.reachable(rows), code)

    def test_the_rules_of_other_scripts_stay(self):
        foreign = dict(ROW['de'], layouts='qwertz', long_press='a=ä \u0651')
        self.assertIn('is not a letter of the language', ' '.join(tool.check_language(foreign, ['a', 'ä'], LAYOUTS)))
        arabic = [[(d, []) for d in '١٢٣٤٥٦٧٨٩٠']] + layout('ab', 'cd', 'ef')[1:]
        self.assertIn('the first row is not the digits', tool.check_layout('x', arabic))


class Files(unittest.TestCase):
    def refused(self, data, why):
        with self.assertRaisesRegex(tool.LayoutError, why):
            tool.parse(data)

    def test_a_good_file(self):
        rows = tool.parse(xml('<row><key l="a" lp="@áà"/><key l="b" lp="oʻ x"/></row>'))
        self.assertEqual([[('a', ['@', 'á', 'à']), ('b', ['oʻ', 'x'])]], rows)

    def test_what_the_loader_refuses(self):
        self.refused(xml(''), 'no rows')
        self.refused(xml('<row></row>'), 'empty row')
        self.refused(xml('<row><key l=""/></row>'), 'types nothing')
        self.refused(xml('<row><key l="a" x="1"/></row>'), 'unknown attribute')
        self.refused(xml('<row><key l="a" lp=""/></row>'), 'not a value')
        self.refused(xml('<row><key l="a" hint="no"/></row>'), 'not a value')
        self.refused(xml('<row><key l="a" lp="@null"/></row>'), 'resource reference')
        self.refused(xml('<row><key l="a"/>b</row>'), 'text outside')
        self.refused(xml('<key l="a"/>'), 'belongs')
        self.refused(xml('<row><key l="a"/></row>', '<keyboard lang="EN">'), 'not a value')
        self.refused(b'<!DOCTYPE keyboard>' + xml('<row><key l="a"/></row>'), 'DOCTYPE')
        self.refused(b'<keyboard>\xff</keyboard>', 'UTF-8')
        self.refused(b'<keyboard>', 'not XML')


class Layouts(unittest.TestCase):
    def problems(self, *rows):
        return ' / '.join(tool.check_layout('x', layout(*rows)))

    def test_a_good_layout(self):
        self.assertEqual('', self.problems('ab', 'cd', 'ef'))

    def test_a_letter_twice(self):
        self.assertIn('a is there twice', self.problems('ab', 'ca', 'ef'))
        rows = layout('ab', 'cd', 'ef')
        rows[1][1] = ('b', ['e'])
        self.assertIn('e is there twice', ' '.join(tool.check_layout('x', rows)))

    def test_too_many_keys_rows_and_capitals(self):
        self.assertIn('13 keys', self.problems('abcdefghijklm', 'n', 'o'))
        self.assertIn('2 letter rows', self.problems('ab', 'cd'))
        self.assertIn('A is a capital', self.problems('A', 'b', 'c'))
        self.assertIn('not a layout id', ' '.join(tool.check_layout('X_y', layout('a', 'b', 'c'))))


class Languages(unittest.TestCase):
    def problems(self, letters='a ä', **change):
        row = dict(ROW['de'], layouts='qwertz', long_press='a=ä')
        row.update(change)
        return ' / '.join(tool.check_language(row, letters.split(), LAYOUTS))

    def test_a_good_row(self):
        self.assertEqual('', self.problems())

    def test_a_letter_that_cannot_be_typed(self):
        self.assertIn('qwertz cannot type ö', self.problems('a ä ö'))
        self.assertIn('dvorak cannot type ä', self.problems(long_press=''))

    def test_long_press_mistakes(self):
        self.assertIn('ä is there twice', self.problems(long_press='a=ä|o=ä'))
        self.assertIn('ö is not a letter', self.problems(long_press='a=ä|o=ö'))
        self.assertIn('long press of ж', self.problems(long_press='ж=ä'))
        self.assertIn('a twice', self.problems(long_press='a=ä|a=ä'))

    def test_status_and_layouts(self):
        self.assertIn('without the reason', self.problems(status='unchecked', note=''))
        self.assertIn('against nothing', self.problems(status='checked', basis=''))
        self.assertIn('no such layout: nope', self.problems(layouts='nope'))

    def test_a_missing_language_is_found(self):
        rest = [r for r in LANGUAGES if r['code'] != 'pl']
        self.assertEqual(['pl: no layout'], tool.check_all(LAYOUTS, rest, SOURCES))

    def test_letters_of_several_signs(self):
        self.assertEqual(['c', 'ʼ', 'h'], tool.signs('cʼh'))
        self.assertEqual(['ɛ\u0301'], tool.signs('ɛ\u0301'))
        rows = layout('dz', 'c', "'")
        self.assertEqual(['ch', 'dž'], tool.missing(rows, ['dz', 'cʼ', 'ch', 'dž']))

    def test_an_apostrophe_letter_is_typed_as_the_word_lists_write_it(self):
        # make_words.py keeps U+02BC where it is a letter; Ukrainian is written with the plain apostrophe.
        self.assertIn('cannot type ʼ', self.problems('a ä ʼ'))
        self.assertIn('cannot type cʼh', self.problems('a ä cʼh'))
        self.assertEqual('', self.problems('a ä ʼ', long_press='a=ä|c=ʼ'))
        self.assertNotIn('cannot type', ' '.join(tool.check_language(ROW['uk'], ["ʼ"], LAYOUTS)))

    def test_the_grave_letters_the_word_lists_keep(self):
        # make_words.py keeps them for these languages, though the letters column does not have them.
        for code, letters in tool.MORE_LETTERS.items():
            for name in tool.layouts_of(ROW[code]):
                rows = tool.with_long_press(LAYOUTS[name], tool.long_press(ROW[code]['long_press']))
                self.assertEqual([], tool.missing(rows, letters), name)
        without = [dict(r, long_press='') if r['code'] == 'mk' else r for r in LANGUAGES]
        self.assertEqual(['mk: macedonian cannot type ѐ ѝ'], tool.check_all(LAYOUTS, without, SOURCES))

    def test_a_letter_with_its_own_key_is_no_long_press(self):
        swedish = dict(tool.with_long_press(LAYOUTS['qwerty-sv'], {'a': ['å', 'à']})[2])
        self.assertEqual(['à', '@'], swedish['a'])

    def test_drawing(self):
        out = io.StringIO()
        out.reconfigure = lambda **_: None
        with contextlib.redirect_stdout(out):
            self.assertEqual(0, tool.main(['de']))
            self.assertEqual(1, tool.main(['nope']))
        self.assertIn('q w e r t z u i o p', out.getvalue())


if __name__ == '__main__':
    unittest.main()