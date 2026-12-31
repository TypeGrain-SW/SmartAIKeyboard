#!/usr/bin/env python3
"""Self-test of talk.py and unknown.py, on made-up messages: python3 tools/talk/test_talk.py"""
import bz2
import contextlib
import io
import json
import os
import re
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import talk  # noqa: E402
import unknown  # noqa: E402

SIGNED = '[[User:Zorgon|Zorgon]] ([[User talk:Zorgon|talk]]) 12:34, 5 May 2020 (UTC)'


def messages(text, lang='en'):
    return [(writer, talk.tidy(message)) for writer, message in talk.Wiki(lang).messages(text)]


def page(text, ns=1, title='Talk:Bread'):
    return ('<page>\n<title>%s</title>\n<ns>%d</ns>\n<revision>\n<text bytes="1" xml:space="preserve">%s</text>\n</revision>\n</page>\n'
            % (title, ns, text.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')))


class WikiMessages(unittest.TestCase):
    def test_keeps_slips_and_takes_the_signature_out(self):
        self.assertEqual([('Zorgon', 'i dont think so, its teh same thing')], messages('i dont think so, its teh same thing ' + SIGNED))

    def test_russian_and_hebrew_signatures(self):
        self.assertEqual([('Зоргон', 'ну щас посмотрим чё там')],
                         messages('ну щас посмотрим чё там [[Участник:Зоргон|Зоргон]] ([[Обсуждение участника:Зоргон|обс.]]) 12:34, 5 мая 2020 (UTC)', 'ru'))
        self.assertEqual([('זורגון', 'סבבה אחי נראה לי טוב')],
                         messages('סבבה אחי נראה לי טוב [[משתמש:זורגון|זורגון]] • [[שיחת משתמש:זורגון|שיחה]] 12:34, 5 במאי 2020 (IDT)', 'he'))

    def test_unsigned_text_goes_to_nobody(self):
        self.assertEqual([('Zorgon', 'my own words')],
                         messages('words of somebody else\n:: another one\n: my own words ' + SIGNED + '\nan unsigned end'))
        self.assertEqual([('Zorgon', 'my own words')],
                         messages('not mine {{unsigned|Blip|1 May 2020}}\nmy own words ' + SIGNED))

    def test_two_paragraphs_of_one_writer(self):
        self.assertEqual([('Zorgon', 'first part second part')], messages('== Title ==\nfirst part\n\nsecond part ' + SIGNED))

    def test_another_user_named_before_the_signature(self):
        self.assertEqual([('Zorgon', 'Thanks, that solves it!')], messages('Thanks [[User:Blip|Blip]], that solves it! ' + SIGNED))

    def test_word_limit_inside_a_page(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'x.xml')
            with open(path, 'w', encoding='utf-8') as f:
                f.write(page('\n'.join('%s %s %s' % (w, w, SIGNED) for w in ('one', 'two', 'three'))))
            keeper = talk.Keeper('en', io.StringIO(), max_words=2)
            talk.read_wiki('en', path, keeper)
            self.assertEqual(2, keeper.words)

    def test_names_quotes_code_and_markup(self):
        text = ("[[User:Blip|Blip]] and blip said \"one two three four five six\" but '''no''', see [[Bread|the bread]] "
                "<code>x = 1</code> {{ping|Blip}}[https://a.example/b the page] https://a.example/c <small>ok</small> " + SIGNED)
        self.assertEqual([('Zorgon', 'and said but no, see the bread the page ok')], messages(text))

    def test_bots(self):
        self.assertEqual([], messages('your picture is gone ' + SIGNED.replace('Zorgon', 'ZorgonBot')))
        self.assertEqual([], messages('הודעה אוטומטית [[משתמש:זורגון בוט|x]] 12:34, 5 במאי 2020 (IST)', 'he'))

    def test_pages(self):
        lines = (page('one two ' + SIGNED) + page('an article', 0, 'Bread')).splitlines(True)
        self.assertEqual([('1', 'Talk:Bread'), ('0', 'Bread')], [(ns, title) for ns, title, _ in talk.pages(lines)])
        wiki = talk.Wiki('en')
        self.assertTrue(wiki.wants('4', 'Wikipedia:Village pump (technical)'))
        self.assertFalse(wiki.wants('4', 'Wikipedia:Bots'))
        self.assertFalse(wiki.wants('0', 'Bread'))
        self.assertEqual('user talk', wiki.topic('3', 'User talk:Zorgon'))

    def test_a_dump_that_was_cut_off(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'x.xml.bz2')
            data = bz2.compress(page('one two ' + SIGNED).encode()) + bz2.compress(os.urandom(5000))[:900]
            with open(path, 'wb') as f:
                f.write(data)
            self.assertEqual(1, len(list(talk.pages(talk.lines_of(path)))))


class Parts(unittest.TestCase):
    def test_a_writer_in_two_parts_of_a_dump_is_one(self):
        with tempfile.TemporaryDirectory() as folder, contextlib.redirect_stdout(io.StringIO()):
            parts = [os.path.join(folder, n) for n in ('a.xml', 'b.xml')]
            for path, words in zip(parts, ('one two', 'three four')):
                with open(path, 'w', encoding='utf-8') as f:
                    f.write(page(words + ' ' + SIGNED))
            out = os.path.join(folder, 'out.tsv')
            talk.main(['wiki', '--lang', 'en', '--out', out] + parts)
            with open(out, encoding='utf-8') as f:
                rows = [line.split('\t') for line in f]
        self.assertEqual(2, len(rows))
        self.assertEqual(1, len({r[2] for r in rows}))


class Private(unittest.TestCase):
    def test_addresses_links_and_numbers(self):
        for secret in ('a.b@mail.example.org', 'https://a.example/b?c=d', 'www.a.example', 'a-site.co.il/x', '10.20.30.40',
                       '+972 (50) 123-45-67', '050-1234567', 'xhttps://', 'me@home', '2001:db8:0:0:0:0:0:1', '2001:db8::1',
                       'fe80::abcd:1234', '::1'):
            self.assertEqual('call me ok', talk.tidy(talk.without_private('call me %s ok' % secret)), secret)
        self.assertEqual('in 2020 we had 15 of 300', talk.tidy(talk.without_private('in 2020 we had 15 of 300')))

    def test_quotes(self):
        for text, left in (('אמר "אחת שתיים שלוש ארבע חמש" וזהו', 'אמר וזהו'), ('ה"אחת שתיים צה"ל ארבע חמש" וזהו', 'ה וזהו'),
                           ('התנ"ך הוא ספר ישן מאוד של הרמב"ם', None), ('a "short one" stays', None),
                           ('он «раз два три четыре пять» да', 'он да')):
            self.assertEqual(left or text, talk.tidy(talk.without_quotes(text)))

    def test_names_of_users(self):
        self.assertEqual('שלום מה נשמע', talk.tidy(talk.without_names('שלום לזורגון מה נשמע', ['זורגון'])))
        self.assertEqual('a zorgonian ab', talk.tidy(talk.without_names('a zorgonian ab', ['Zorgon', 'ab'])))


class Stack(unittest.TestCase):
    def run_stack(self, comments):
        out = io.StringIO()
        keeper = talk.Keeper('en', out)
        talk.read_stack('pets', ['<row Id="1" DisplayName="Zorgon" />', '<row Id="2" DisplayName="Blip" />', '<row Id="3" DisplayName="TidyBot" />'],
                        ['<row Id="7" PostTypeId="1" Body="&lt;p&gt;a&lt;/p&gt;" OwnerUserId="2" Title="My cat" />',
                         '<row Id="8" PostTypeId="2" ParentId="7" Body="b" OwnerUserId="1" />'], comments, keeper)
        return [line.split('\t') for line in out.getvalue().splitlines()]

    def test_comments(self):
        rows = self.run_stack(['<row Id="1" PostId="8" Text="@Blip thats `x` not what Blip said, [see](http://a.example) &amp;amp; **think**" UserId="1" />',
                               '<row Id="2" PostId="8" Text="a comment of nobody" />',
                               '<row Id="3" PostId="8" Text="a comment of a robot" UserId="3" />'])
        self.assertEqual(1, len(rows))
        self.assertEqual(['pets', 'My cat'], rows[0][:2])
        self.assertRegex(rows[0][2], '^[0-9a-f]{12}$')
        self.assertNotIn('Blip', rows[0][3])
        self.assertTrue(rows[0][3].startswith('thats not what said, see'), rows[0][3])


class Keeping(unittest.TestCase):
    def test_copies_other_scripts_and_limits(self):
        keeper = talk.Keeper('ru', io.StringIO(), writer_words=5)
        self.assertTrue(keeper.add('s', 't', 'a', 'добро пожаловать в наш большой проект'))
        self.assertFalse(keeper.add('s', 't', 'b', 'Добро пожаловать, в наш большой проект!'))
        self.assertFalse(keeper.add('s', 't', 'b', 'only english words here'))
        self.assertFalse(keeper.add('s', 't', 'a', 'ещё одно сообщение'))
        self.assertTrue(keeper.add('s', 't', 'b', 'спасибо большое'))
        self.assertTrue(keeper.add('s', 't', 'c', 'спасибо большое'))
        self.assertEqual((1, 1), (keeper.copies, keeper.foreign))
        text = 'длинное сообщение, которое пишут два человека'
        self.assertFalse(keeper.add('s', 't', 'a', text))  # over the limit of the writer, so no copy of it was kept
        self.assertTrue(keeper.add('s', 't', 'd', text))

    def test_an_address_in_the_topic_or_joined_by_markup(self):
        out = io.StringIO()
        talk.Keeper('en', out).add('s', 'about me@mail.example', 'a', talk.comment('write to **me**@mail.example or not', []))
        self.assertNotIn('@', out.getvalue())


class Fetching(unittest.TestCase):
    def test_only_published_dumps(self):
        for url in ('https://www.reddit.com/r/all.json', 'http://dumps.wikimedia.org/x', 'https://dumps.wikimedia.org/../x'):
            with self.assertRaises(SystemExit):
                talk.target_name(url, 0)

    def test_first_megabytes(self):
        asked = []

        def opener(request, timeout):
            asked.append(request.get_header('Range'))
            return io.BytesIO(b'x' * 1500000)
        with tempfile.TemporaryDirectory() as folder, contextlib.redirect_stdout(io.StringIO()):
            path = talk.fetch('https://dumps.wikimedia.org/a/b.bz2', folder, 1, opener)
            self.assertEqual('first1mb-b.bz2', os.path.basename(path))
            self.assertEqual(1000000, os.path.getsize(path))
        self.assertEqual(['bytes=0-999999'], asked)


class Unknown(unittest.TestCase):
    def assets(self, folder, lang, rules, **files):
        for name, text in files.items():
            os.makedirs(os.path.join(folder, name), exist_ok=True)
            with open(os.path.join(folder, name, lang + '.txt'), 'w', encoding='utf-8') as f:
                f.write(text)
        os.makedirs(os.path.join(folder, 'langpacks', lang))
        with open(os.path.join(folder, 'langpacks', lang, 'manifest.json'), 'w', encoding='utf-8') as f:
            json.dump({'rules': rules}, f)
        return unknown.Known(lang, folder)

    def test_russian(self):
        with tempfile.TemporaryDirectory() as folder:
            known = self.assets(folder, 'ru', {'equivalentLetters': {'ё': 'е'}}, dict='ещё\t9\nкто\t9\nто\t5\nвобщем\t1\nаецх\t1\n',
                                misspell='# x\nаецх\nвобщем\tв общем\n', names='Айса ?\n')
            self.assertTrue(all(map(known.knows, ('еще', 'Ещё', 'кто-то', 'айса'))))
            self.assertFalse(any(map(known.knows, ('вобщем', 'чё', 'аецх'))))

    def test_hebrew_prefix_and_marks(self):
        with tempfile.TemporaryDirectory() as folder:
            known = self.assets(folder, 'he', {'wordPrefixes': ['ו', 'וה']}, dict="בית\t9\nצ'יפס\t5\n", abbrev='צה״ל\n')
            self.assertTrue(all(map(known.knows, ('והבית', 'צ׳יפס', 'צה"ל', 'וצה״ל'))))
            self.assertFalse(known.knows('סבבה'))

    def test_a_hebrew_misspelling_behind_a_prefix(self):
        with tempfile.TemporaryDirectory() as folder:
            known = self.assets(folder, 'he', {'wordPrefixes': ['ו', 'וכ']}, dict='לכך\t9\n', misspell='כלכך\tכל כך\n')
            self.assertFalse(known.knows('וכלכך'))
            self.assertEqual('וכל כך', known.fix('וכלכך'))
            self.assertTrue(known.knows('ולכך'))

    def test_english_contractions(self):
        with tempfile.TemporaryDirectory() as folder:
            known = self.assets(folder, 'en', {}, dict='dont\t9\nits\t9\nbread\t9\n', misspell="dont\tdon't\nits\tit's\tthink if\n")
            self.assertTrue(all(map(known.knows, ('don’t', 'its', "it's", "bread's"))))
            self.assertFalse(known.knows('dont'))

    def test_count_and_kinds(self):
        with tempfile.TemporaryDirectory() as folder:
            known = self.assets(folder, 'en', {}, dict='think\t9\nwe\t9\nin\t5\nand\t4\n')
            count = unknown.Count('en', known)
            for writer in 'abc':
                count.add(writer, 'we think ' * 20 + 'thnik')
            count.add('a', 'we think in Zorgville, and in Zorgville lol lol lol lol')
            self.assertEqual(['thnik', 'lol', 'zorgville'], count.unknown())
            before = count.words
            count.add('a', 'I think a')
            self.assertEqual(before + 3, count.words)
            self.assertEqual(('misspelling', 'think'), count.kind('thnik'))
            self.assertEqual('name', count.kind('zorgville')[0])
            self.assertEqual('slang or gap', count.kind('lol')[0])


if __name__ == '__main__':
    unittest.main()
