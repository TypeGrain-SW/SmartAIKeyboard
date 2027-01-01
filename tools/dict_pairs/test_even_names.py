#!/usr/bin/env python3
"""Tests of even_names.py (#1119): python3 tools/dict_pairs/test_even_names.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import even_names  # noqa: E402

WORDS = {'he': 500, 'is': 400, 'said': 80, 'tom': 20}
PAIRS = ['<s> tom\t572', '<s> he\t500', 'he is\t400', 'tom said\t80', 'mr tom\t40', 'mr is\t2']


class EvenNamesTest(unittest.TestCase):
    def test_a_name_comes_down_to_its_share_of_ordinary_text(self):
        lines, ratios = even_names.even(PAIRS, WORDS, {'tom'})
        # 612 pairs end in it and 982 do not, 20 words are it and 980 are not. After "mr" it is far oftener than elsewhere.
        self.assertAlmostEqual(612 / 982 * 980 / 20, ratios['tom'])
        self.assertEqual(['<s> *\t572', '<s> he\t500', 'he is\t400', 'tom said\t80', 'mr *\t39', 'mr is\t2', '<s> #\t1', 'mr tom\t1'], lines)

    def test_every_word_before_keeps_its_count_and_its_kinds(self):
        def after(lines):
            sums, kinds = {}, {}
            for line in lines:
                pair, _, n = line.rpartition('\t')
                first, _, second = pair.partition(' ')
                if second != '#':
                    sums[first] = sums.get(first, 0) + int(n)
                if second != '*':
                    kinds[first] = kinds.get(first, 0) + (int(n) if second == '#' else 1)
            return sums, kinds
        self.assertEqual(after(PAIRS), after(even_names.even(PAIRS, WORDS, {'tom'})[0]))

    def test_the_volume_of_a_book_stays(self):
        words = {'это': 400, 'том': 1, 'второй': 20}
        lines, ratios = even_names.even(['<s> это\t400', '<s> том\t90', 'второй том\t9'], words, {'том'})
        self.assertIn('том', ratios)
        self.assertIn('второй том\t9', lines)

    def test_a_rare_name_is_left_as_it_is(self):
        pairs = ['<s> he\t100000', '<s> elias\t40', '<s> john\t90']
        _, ratios = even_names.even(pairs, {'he': 10**7, 'elias': 1, 'john': 1}, {'elias', 'john'}, stock=set())
        self.assertEqual({'john'}, set(ratios))

    def test_a_second_run_changes_nothing(self):
        lines, _ = even_names.even(PAIRS, WORDS, {'tom'})
        self.assertEqual((lines, {}), even_names.even(lines, WORDS, {'tom'}))

    def test_a_name_no_commoner_than_in_ordinary_text_stays(self):
        self.assertEqual((PAIRS, {}), even_names.even(PAIRS, {**WORDS, 'tom': 400}, {'tom'}))

    def test_a_pair_that_says_nothing_for_the_name_is_left_out(self):
        # Brought down to 19 after 500 others, where chance is 10.
        lines, _ = even_names.even(PAIRS, WORDS, {'tom'})
        self.assertNotIn('<s> tom', [line.partition('\t')[0] for line in lines])

    def test_a_marker_line_stays_where_it_is(self):
        lines, _ = even_names.even(PAIRS + ['#generated pairs', 'tel aviv\t9'], WORDS, {'tom'})
        self.assertEqual(['#generated pairs', 'tel aviv\t9'], lines[-2:])

    def test_a_well_known_place_is_no_name(self):
        # France and Israel are first names too, and so is the Rhine in Russian (Рейн).
        self.assertEqual(set(), {'france', 'israel'} - even_names.known_places('en'))
        self.assertFalse({'france', 'israel'} & even_names.sure_names('en'))
        self.assertNotIn('рейн', even_names.sure_names('ru'))
        self.assertEqual(set(), {'tobias', 'vladimir', 'linda'} - even_names.sure_names('en'))

    def test_the_bundled_pairs_keep_the_well_known_places(self):
        with open(os.path.join(even_names.ASSETS, 'dict', 'en.bigrams.txt'), encoding='utf-8') as f:
            pairs = {line.partition('\t')[0] for line in f}
        self.assertEqual(set(), {'in israel', 'to israel', 'to france', 'of france', 'across france'} - pairs)

    def test_the_bundled_pairs_are_even(self):
        for lang, stock in even_names.STOCK.items():
            with open(os.path.join(even_names.ASSETS, 'dict', lang + '.bigrams.txt'), encoding='utf-8') as f:
                lines = f.read().splitlines()
            words = even_names.read_words(os.path.join(even_names.ASSETS, 'dict', lang + '.txt'))
            _, ratios = even_names.even(lines, words, stock | even_names.sure_names(lang), stock)
            self.assertEqual({}, ratios, lang)


if __name__ == '__main__':
    unittest.main()
