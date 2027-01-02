#!/usr/bin/env python3
"""Tests of read_text.py and pack_words.py (#989), each rule on a small made-up text. Run: python3 tools/langpacks/test_pack_words.py"""
import collections
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_pack  # noqa: E402
import make_words  # noqa: E402
import pack_words  # noqa: E402
import read_text  # noqa: E402

def letters(lang):
    return make_words.Letters(lang, make_words.table_letters(lang))


def line(text, lang='es'):
    return read_text.sentence(text, letters(lang), {})


def forms(text, lang='es', pages=1):
    """The Forms of [text], one sentence a line; every page is the same text again."""
    counts = pack_words.Counts()
    lowered = pack_words.lowering(lang)
    counts.add([row + '\n' for _ in range(pages) for row in [*text.strip().split('\n'), '#']], lowered)
    return pack_words.Forms(counts, lowered)


def cleaned(talk, wiki, foreign=(), pages=30, lang='es'):
    """(words kept, dropped) for a talk text and a wiki text of [pages] equal articles."""
    cleaner = pack_words.Cleaner(forms(talk, lang), forms(wiki, lang, pages), 0.5, foreign, foreign if lang in pack_words.NOUN_CAPITALS else None)
    return cleaner.clean(), cleaner.dropped


class ReadText(unittest.TestCase):
    def test_a_sentence_keeps_its_capitals_and_marks_foreign_words_and_signs(self):
        self.assertEqual(line('Vivo en Madrid, (creo) con Борис.'), 'Vivo en Madrid | creo | con ·')

    def test_a_lone_hyphen_and_single_quotes_part(self):
        self.assertEqual(line("Vive en casa - Perro dijo 'Hola Ana' y (Gato)"), 'Vive en casa | Perro dijo | Hola Ana | y | Gato')

    def test_an_apostrophe_at_the_end_of_a_word_does_not_part(self):
        self.assertEqual(line("un po' di pane", 'it'), 'un po di pane')

    def test_a_quote_that_closes_after_a_stop_is_closed(self):
        self.assertEqual(line("'Sì.' disse, un po' di pane", 'it'), 'Sì | disse un po di pane')

    def test_a_comma_does_not_part(self):
        self.assertEqual(line('sí, claro'), 'sí claro')

    def test_sentences_end_at_a_sign_before_a_capital_only(self):
        self.assertEqual([s.strip() for s in read_text.sentences('Es p. ej. así. Ya está. ¿Qué?')], ['Es p. ej. así.', 'Ya está.', '¿Qué?'])
        self.assertEqual(len(list(read_text.sentences('Це т. зв. слово. Так.'))), 2)

    def test_sentences_of_other_scripts_end_at_their_own_signs(self):
        for text in ('ᱱᱚᱣᱟ ᱫᱚ ᱚᱲᱟᱜ ᱠᱟᱱᱟ᱾ ᱱᱚᱣᱟ ᱫᱚ ᱚᱲᱟᱜ ᱠᱟᱱᱟ᱾', 'འདི་ནི་ཁང་པ་ཡིན། འདི་ནི་ཁང་པ་ཡིན།', 'यह राम का घर है। वह घर में है।', 'یہ گھر ہے۔ وہ گھر ہے۔', 'Սա տուն է։ Նա տանն է։', 'ეს სახლია. ის სახლშია.'):
            self.assertEqual(len(list(read_text.sentences(text))), 2, text)
        got = read_text.article('यह राम का घर है। वह घर में है अब।', letters('hi'), {'है', 'घर', 'का', 'में'}, {})
        self.assertEqual(len(got), 2)

    def test_a_paragraph_that_starts_with_italics_is_read(self):
        got = read_text.article("''La casa'' es una novela de Ana. La casa es de Ana en Madrid.", letters('es'), {'la', 'es', 'de'}, {})
        self.assertEqual(got, ['es una novela de Ana', 'La casa es de Ana en Madrid'])

    def test_italics_behind_an_apostrophe_and_bold(self):
        for wiki, want in (
                ("l'auteur de l'''Iliade'' et de poèmes. Le film ''Troie'' est", "l'auteur de l' @  et de poèmes. Le film  @  est"),
                ("dell'''Iliade'' e un'''Odissea'' che", "dell' @  e un' @  che"),
                ("'''Ana''' lee ''Troya'' y '''''Ilión'''''.", 'Ana lee  @  y  @ .'),
                ("''Troya'''s fin", " @ s fin"),
                ("lit l''' '' chez. Le film ''Troie'' est", "lit l' @  chez. Le film  @  est"),
                ("lit l'''« Iliade »'' chez", "lit l' @  chez"),
                ("una ''casa abierta", 'una casa abierta')):
            self.assertEqual(read_text.without_italics(wiki), want.replace('@', read_text.IN_ITALICS))
        got = read_text.article("Homère est l'auteur de l'''Iliade'' et de poèmes. Il est né en Grèce.<ref>''Vie</ref> Il est de Paris.",
                                letters('fr'), {'est', 'de', 'il', 'en'}, {})
        self.assertEqual(len(got), 3)

    def test_bold_inside_a_word_is_no_italics(self):
        for wiki, want in (("a H'''2'''O b ''Troya'' c", 'a H2O b  @  c'), ("de w'''oor'''d is", 'de woord is')):
            self.assertEqual(read_text.without_italics(wiki), want.replace('@', read_text.IN_ITALICS))

    def test_a_closing_curly_quote_parts(self):
        self.assertEqual(read_text.sentence('Dijo ‘Hola’ Ana y se fue.', letters('es'), {}), 'Dijo | Hola | Ana y se fue')
        self.assertEqual(read_text.sentence('Hij kijkt ’s avonds foto’s', letters('nl'), {}), "Hij kijkt 's avonds foto's")

    def test_a_template_in_italics_behind_an_apostrophe_loses_no_text(self):
        wiki = "Il lit l'''{{lang|el|Iliade}}'' de son père. Il est à Paris, ''Titre'' est de lui."
        got = read_text.article(wiki, letters('fr'), {'est', 'de', 'il', 'à'}, {})
        self.assertEqual(len(got), 2)
        self.assertIn('Il est à Paris', got[1])

    def test_a_sentence_may_end_with_any_closing_quote(self):
        for text in ('Dijo ‘la casa es de Ana.’', 'Dijo «la casa es de Ana. »', 'Dijo »la casa es de Ana.«', 'Dijo “la casa es de Ana.”'):
            self.assertEqual(len(read_text.article(text, letters('es'), {'la', 'es', 'de'}, {})), 1, text)
        self.assertEqual(len(list(read_text.sentences('« La casa. » Ana es de aquí. «Sí», dijo.'))), 3)

    def test_the_part_does_not_depend_on_signs_or_capitals(self):
        es = letters('es')
        self.assertEqual(read_text.part_of('Hola | Tom', es), read_text.part_of('hola tom', es))

    def test_the_parts_share_no_sentence(self):
        rows = ['%d\tspa\tla casa número %s es mía' % (i, 'a' * (i % 200 + 1)) for i in range(400)]
        parts = collections.defaultdict(set)
        for part, text in read_text.tatoeba(rows, letters('es'), {'spa'}):
            parts[text].add(part)
        self.assertTrue(all(len(p) == 1 for p in parts.values()))
        self.assertEqual({p for s in parts.values() for p in s}, {'train', 'tune', 'test'})

    def test_tatoeba_of_another_language_is_refused(self):
        with self.assertRaises(ValueError):
            list(read_text.tatoeba(['1\tdeu\tJa'], letters('es'), {'spa'}))

    def test_prose_only(self):
        es, common = letters('es'), {'la', 'es', 'de'}
        self.assertTrue(read_text.is_prose('La casa es de Ana', es, common))
        self.assertFalse(read_text.is_prose('La casa es', es, common))  # too short
        self.assertFalse(read_text.is_prose('Pérez Gómez Ruiz Soto Vega', es, common))  # a list
        self.assertFalse(read_text.is_prose('la · · es de', es, common))  # another language
        self.assertFalse(read_text.is_prose('LA CASA ES DE ANA', es, common))
        ten = 'და ' + 'სახლი ' * 9
        self.assertTrue(read_text.is_prose(ten.strip(), letters('ka'), {'და'}))  # one common word in ten is enough there
        self.assertFalse(read_text.is_prose('es ' + 'casa ' * 9, es, {'es'}))

    def test_an_article_gives_sentences_without_titles_in_italics(self):
        wiki = "== La lista ==\n* La casa es de Ana.\nLa casa de ''The Wall'' es de Ana. La casa es de"
        self.assertEqual(read_text.article(wiki, letters('es'), {'la', 'es', 'de'}, {}), ['La casa de | es de Ana'])


class Words(unittest.TestCase):
    def test_a_rare_word_is_left_out(self):
        kept, dropped = cleaned('la casa\nla casa', 'la casa')
        self.assertIn('casa', kept)
        self.assertEqual(cleaned('la casa\nla casa', 'la casa\nuna choza', pages=4)[1]['choza'], 'rare')
        self.assertIn('choza', cleaned('la casa\nla casa', 'la casa\nuna choza')[0])
        self.assertEqual(dropped, {})

    def test_a_small_wikipedia_needs_a_word_less_often(self):
        self.assertEqual((pack_words.limits(29 * 10 ** 6), pack_words.limits(22 * 10 ** 6)), ((12, 5), (6, 3)))
        wiki = forms('sage ' * 2 + '\n#\n' + 'sage ' * 2 + '\n#\n' + 'sage ' * 3 + '\n#\n')
        for least, why in ((None, 'rare'), ((6, 3), None), ((8, 3), 'rare'), ((6, 4), 'rare')):
            self.assertEqual(pack_words.Cleaner(forms(''), wiki, .5, least=least).reason('sage'), why, least)

    def test_a_single_letter_that_is_no_word(self):
        kept, dropped = cleaned('sol y mar\nel plan B', 'sol y mar')
        self.assertIn('y', kept)
        self.assertEqual(dropped['b'], 'letter')

    def test_codes(self):
        kept, dropped = cleaned('la casa', 'la casa XVII\nla casa OTAN')
        self.assertEqual((dropped['xvii'], dropped['otan']), ('code', 'code'))
        self.assertIn('casa', kept)

    def test_a_word_shouted_once_is_no_code(self):
        self.assertIn('traedme', cleaned('Traedme la casa\n' * 50 + 'la casa TRAEDME', 'la casa')[0])

    def test_turkish_abbreviations_keep_their_dotted_i(self):
        cleaner = pack_words.Cleaner(forms('bir ev', 'tr'), forms('bir İTÜ\nbir ev', 'tr', 300), 0.5)
        cleaner.clean()
        self.assertEqual(cleaner.short_forms(), ['İTÜ'])

    def test_an_abbreviation_in_brackets_is_a_code(self):
        cleaner = pack_words.Cleaner(forms('la casa'), forms('la casa | PSOE | es\nla otra casa | PSOE\nla del PSOE es', pages=300), 0.5)
        words = cleaner.clean()
        self.assertEqual((cleaner.dropped['psoe'], cleaner.short_forms()), ('code', ['PSOE']))
        self.assertNotIn('psoe', words)

    def test_common_codes_become_abbreviations_but_roman_numbers_do_not(self):
        cleaner = pack_words.Cleaner(forms('la casa'), forms('la XVII\nla OTAN\nla UE', pages=300), 0.5)
        cleaner.clean()
        self.assertEqual(cleaner.short_forms(), ['OTAN', 'UE ?'])

    def test_a_foreign_word(self):
        english = forms('the music is on', 'en', 30)
        kept, dropped = cleaned('la casa', '\n'.join(['la casa es'] * 40 + ['la music']), [english])
        self.assertEqual(dropped['music'], 'foreign')
        self.assertIn('music', cleaned('la music\nla music', '\n'.join(['la casa es'] * 40 + ['la music']), [english])[0])
        self.assertIn('casa', kept)

    def test_a_word_without_its_accent(self):
        kept, dropped = cleaned('la casa', '\n'.join(['yo también voy'] * 50 + ['yo tambien voy']))
        self.assertEqual(dropped['tambien'], 'accent también')
        self.assertIn('también', kept)

    def test_two_words_that_differ_by_an_accent_both_stay(self):
        kept, _ = cleaned('la casa', '\n'.join(['el centro es'] * 50 + ['ella centró todo', 'el papa es', 'mi papá es']))
        self.assertLessEqual({'centro', 'centró', 'papa', 'papá'}, set(kept))

    def test_only_a_letter_behind_a_long_press_loses_its_accent(self):
        talk, wiki = forms('la casa', 'sv'), forms('\n'.join(['det är för bra'] * 50 + ['han for hem']), 'sv', 30)
        self.assertNotIn('for', pack_words.Cleaner(talk, wiki, 0.5).clean())
        self.assertNotIn('for', pack_words.Cleaner(talk, wiki, 0.5, marked={'ö'}).clean())
        self.assertIn('for', pack_words.Cleaner(talk, wiki, 0.5, marked={'é'}).clean())

    def test_a_swedish_letter_with_a_key_is_no_accent(self):
        words = {'far': 1, 'får': 200, 'ide': 1, 'idé': 200}
        cleaner = pack_words.Cleaner(forms('', 'sv'), forms('', 'sv'), .5, marked=make_pack.hidden_letters('sv'))
        self.assertEqual(cleaner.accents(words), {'ide': 'accent idé'})

    def test_a_belarusian_word_without_the_dots_of_its_letter(self):
        words = {'сення': 1, 'сёння': 200, 'лес': 100, 'лёс': 200, 'мой': 1, 'мои': 200}
        cleaner = pack_words.Cleaner(forms('', 'be'), forms('', 'be'), .5, marked=make_pack.hidden_letters('be'))
        self.assertEqual(cleaner.accents(words), {'сення': 'accent сёння'})
        self.assertEqual(pack_words.plain_letters('ёй', make_pack.hidden_letters('bg')), 'ёй')

    def test_a_turkish_word_without_its_letters_or_with_an_english_capital(self):
        words = {'cok': 1, 'çok': 200, 'aldi': 1, 'aldı': 200, 'ılk': 1, 'ilk': 200, 'ısım': 1, 'isim': 200, 'kışı': 1, 'kişi': 200, 'sac': 1, 'saç': 200}
        cleaner = pack_words.Cleaner(forms('', 'tr'), forms('', 'tr'), .5, marked=make_pack.hidden_letters('tr'), own=pack_words.OWN_WORDS['tr'])
        self.assertEqual(cleaner.accents(words), {'cok': 'accent çok', 'aldi': 'accent aldı', 'ılk': 'accent ilk', 'ısım': 'accent isim'})
        self.assertEqual(pack_words.plain_letters('ışı', {'ş'}), 'ısı')  # only where the language's letters have it

    def test_a_stock_name_without_capitals_counts_by_wikipedia_alone(self):
        talk, wiki = forms('ტომი სახლი', 'ka'), forms('სახლი ' * 9 + 'ტომი', 'ka', 300)
        cleaner = pack_words.Cleaner(talk, wiki, 0.5, lang='ka')
        self.assertTrue(cleaner.is_talked_name('ტომი'))
        self.assertFalse(cleaner.is_talked_name('სახლი'))
        self.assertAlmostEqual(cleaner.frequency('ტომი'), wiki.share('ტომი'))
        self.assertAlmostEqual(cleaner.frequency('სახლი'), (talk.share('სახლი') + wiki.share('სახლი')) / 2)

    def test_a_stock_name_that_only_starts_sentences_counts_by_wikipedia_alone(self):
        talk = forms('Yanni sover\nYanni äter\nhunden sover\n' * 9, 'sv')
        wiki = forms('hunden sover\nhunden äter', 'sv', 30)
        plain, cleaner = pack_words.Cleaner(talk, wiki, .5), pack_words.Cleaner(talk, wiki, .5, lang='sv')
        self.assertGreater(plain.frequency('yanni'), .1)
        self.assertEqual(plain.names(['hunden', 'yanni']), [])
        self.assertAlmostEqual(cleaner.frequency('yanni'), 1 / wiki.total)  # Wikipedia does not have it: it stays, as the last word
        self.assertEqual(cleaner.names(['hunden', 'yanni']), ['Yanni'])
        self.assertIn('yanni', cleaner.clean())
        seen = forms('hunden sover\nser Yanni', 'sv', 30)
        self.assertAlmostEqual(pack_words.Cleaner(talk, seen, .5, lang='sv').frequency('yanni'), seen.share('yanni'))
        # An ordinary word as well ("tom" is "empty"), and a language without capitals.
        talk = forms('Tom sover\nglaset er tom\n' * 9, 'nb')
        self.assertEqual(pack_words.Cleaner(talk, forms('glaset er tom', 'nb'), .5, lang='nb').names(['tom']), [])
        self.assertEqual(pack_words.Cleaner(forms('ტომი სახლი', 'ka'), forms('სახლი', 'ka'), .5, lang='ka').names(['ტომი']), [])

    def test_german_loan_words_stay(self):
        talk, wiki, english = forms('', 'de'), forms('das Level ist gut\n' + 'das ist gut\n' * 40, 'de', 30), forms('level\n' * 2000, 'en')
        own = pack_words.Cleaner(talk, wiki, .5, [english], own=pack_words.OWN_WORDS['de'])
        self.assertIn('level', own.clean())
        other = pack_words.Cleaner(talk, wiki, .5, [english])
        self.assertNotIn('level', other.clean())
        self.assertEqual(other.dropped['level'], 'foreign')

    def test_the_joined_form_of_a_name(self):
        text = '\n'.join(['o Tomun evi'] * 9 + ['o Tom-un evi'] * 2 + ['o Tom gəldi'] * 9 + ['bu bir-biri idi'] * 3 + ['bu birbiri idi'] * 9)
        cleaner = pack_words.Cleaner(forms(text, 'az'), forms('', 'az'), .5, lang='az')
        self.assertEqual(cleaner.joined(['tom', 'tom-un', 'tomun', 'bir-biri', 'birbiri']), {'tom-un': 'joined tomun'})
        # Left out as a name of too few pages, the joined form comes back; one that Tatoeba hardly has does not count.
        kept = cleaner.clean()
        self.assertEqual(('tomun' in kept, 'tom-un' in kept), (True, False))
        text = '\n'.join(['o Tom-un evi'] * 2 + ['o Tom gəldi'] * 9)
        cleaner = pack_words.Cleaner(forms(text, 'az'), forms('\n'.join(['o Tomun evi'] * 100), 'az'), .5, lang='az')
        kept = cleaner.clean()
        self.assertEqual(('tomun' in kept, 'tom-un' in kept), (False, True))

    def test_an_azerbaijani_word_without_its_letters(self):
        words = {'ile': 1, 'ilə': 200, 'artiq': 1, 'artıq': 200, 'cin': 1, 'çin': 200}
        cleaner = pack_words.Cleaner(forms('', 'az'), forms('', 'az'), .5, marked=make_pack.hidden_letters('az'), own=pack_words.OWN_WORDS['az'], lang='az')
        self.assertEqual(cleaner.accents(words), {'ile': 'accent ilə', 'artiq': 'accent artıq'})

    def test_an_albanian_word_without_its_dots(self):
        words = {'eshte': 10, 'është': 200, 'nje': 10, 'një': 200, 'vajze': 1, 'vajzë': 200, 'nisen': 10, 'nisën': 200, 'boten': 1, 'botën': 200, 'te': 10, 'të': 200, 'per': 10, 'për': 200}
        cleaner = pack_words.Cleaner(forms('', 'sq'), forms('', 'sq'), .5, marked=make_pack.hidden_letters('sq'), lang='sq')
        # "vajze" is a form of "vajzë" and "nisen" one of the same verb, "te" is a word; "nje" is none
        self.assertEqual(cleaner.accents(words), {'eshte': 'accent është', 'nje': 'accent një', 'boten': 'accent botën', 'per': 'accent për'})

    def test_a_korean_word_of_one_sign(self):
        self.assertIn('꽃', cleaned('이 집', '이 꽃 좋다', lang='ko')[0])

    def test_a_slip(self):
        wiki = '\n'.join(['yo cuando voy'] * 2100 + ['yo cuadno voy'])
        self.assertEqual(cleaned('la casa', wiki, pages=12)[1]['cuadno'], 'slip swap: cuando')
        self.assertIn('cuadno', cleaned('yo cuadno\nyo cuadno\nyo cuadno', wiki, pages=12)[0])

    def test_what_a_slip_is(self):
        self.assertEqual(pack_words.slip_kind('cuadno', 'cuando'), 'swap')
        self.assertEqual(pack_words.slip_kind('passar', 'pasar'), 'double')
        self.assertEqual(pack_words.slip_kind('progama', 'programa'), 'left out')
        self.assertIsNone(pack_words.slip_kind('casas', 'casa'))  # another form
        self.assertIsNone(pack_words.slip_kind('masa', 'casa'))

    def test_glued_words(self):
        cleaner = pack_words.Cleaner(forms('la casa'), forms('de los delos'), 0.5)
        words = {'de': .1, 'los': .1, 'delos': .001}
        self.assertEqual(cleaner.glued(words, {('de', 'los'): 5000}), {'delos': 'glued de los'})
        self.assertEqual(cleaner.glued(words, {('de', 'los'): 500}), {})

    def test_a_name_few_articles_have(self):
        kept, dropped = cleaned('la casa', 'la casa de Zutano', pages=20)
        self.assertEqual(dropped['zutano'], 'name')
        self.assertIn('zutano', cleaned('la casa', 'la casa de Zutano', pages=30)[0])

    def test_names_keep_their_capitals(self):
        cleaner = pack_words.Cleaner(forms('la casa'), forms('voy a Madrid\nel Sol sale\nel Sol sale\nel sol sale\nla casa', pages=30), 0.5)
        words = cleaner.clean()
        self.assertEqual(cleaner.names(sorted(words)), ['Madrid', 'Sol ?'])

    def test_a_name_counts_by_wikipedia_alone(self):
        cleaner = pack_words.Cleaner(forms('es Tomás\nes Tomás\nes casa'), forms('es Tomás\nes de casa y sol', pages=30), 0.5)
        self.assertAlmostEqual(cleaner.frequency('tomás'), cleaner.wiki.share('tomás'))
        self.assertGreater(cleaner.frequency('casa'), cleaner.wiki.share('casa'))

    def test_a_name_of_tatoeba_that_is_a_word_counts_by_wikipedia_too(self):
        cleaner = pack_words.Cleaner(forms('це Том\n' * 9, 'uk'), forms('це том\nце книга', 'uk', 30), 0.5)
        self.assertFalse(cleaner.is_name('том'))
        self.assertAlmostEqual(cleaner.frequency('том'), cleaner.wiki.share('том'))

    def test_a_pronoun_with_a_capital_is_no_name(self):
        cleaner = pack_words.Cleaner(forms("so I go\nso I'm here\n" * 5, 'en'), forms('so I go\nso we go\nwe go there', 'en', 30), 0.5)
        for word in ('i', "i'm"):
            self.assertGreater(cleaner.frequency(word), cleaner.wiki.share(word))
        cleaner = pack_words.Cleaner(forms('apakah Anda tahu\n' * 5, 'id'), forms('apakah Anda tahu\nini rumah kami', 'id', 30), 0.5)
        self.assertGreater(cleaner.frequency('anda'), cleaner.wiki.share('anda'))

    def test_a_pronoun_few_articles_have_is_not_dropped_as_a_name(self):
        self.assertIn("i'm", cleaned("he says I'm here\n" * 10, 'he is here', lang='en')[0])

    def test_the_pages_of_a_word_with_and_without_a_capital(self):
        counts, lowered = pack_words.Counts(), pack_words.lowering('es')
        counts.add(['Casa grande\n', 'es Casa de casa\n', '#\n', 'la casa\n', '#\n'], lowered)
        self.assertEqual(pack_words.Forms(counts, lowered).pages['casa'], 2)

    def test_a_sentence_of_two_parts_of_a_dump_counts_once(self):
        with tempfile.TemporaryDirectory() as folder:
            paths = [os.path.join(folder, name) for name in ('a.txt', 'b.txt')]
            for path, own in zip(paths, ('una mesa', 'un perro')):
                with open(path, 'w', encoding='utf-8', newline='\n') as f:
                    f.write('La casa es de Ana\n%s\n#\n' % own)
            found = pack_words.forms_of(paths, pack_words.lowering('es'))
        self.assertEqual((found.count['casa'], found.pages['casa'], found.count['mesa'], found.count['perro']), (1, 1, 1, 1))

    def test_a_polish_ending_without_its_hook_is_another_form(self):
        def dropped(plain, accented, lang):
            text = ('to jest %s tutaj\n' % accented * 70 + 'to jest %s tutaj\n#\n' % plain) * 20
            return cleaned('to jest tutaj\n' * 50, text, lang=lang)[1].get(plain)
        self.assertIsNone(dropped('realista', 'realistą', 'pl'))
        self.assertEqual(dropped('wiec', 'więc', 'pl'), 'accent więc')
        self.assertEqual(dropped('citta', 'città', 'it'), 'accent città')

    def test_a_latvian_ending_without_its_macron_is_another_form(self):
        self.assertTrue(pack_words.other_ending('kopuma', 'kopumā'))  # "of the total", "in the total"
        self.assertFalse(pack_words.other_ending('vel', 'vēl'))
        self.assertFalse(pack_words.other_ending('lidz', 'līdz'))

    def test_a_word_that_another_language_has_too_stays_at_home(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'x.txt')
            with open(path, 'w', encoding='utf-8') as f:
                f.write('costa mille lire in tutto\nil film Gone with the wind\ncosta lire | oggi\nLire\n#\n')
            kept = {w: 1 for w in 'costa mille in tutto il film oggi'.split()}
            self.assertEqual(pack_words.at_home([path], {'lire': .5, 'with': .5}, kept, pack_words.lowering('it')), {'lire'})

    def test_a_sentence_of_two_parts_of_a_dump_says_once_where_a_word_is_at_home(self):
        with tempfile.TemporaryDirectory() as folder:
            paths = [os.path.join(folder, name) for name in ('1.txt', '2.txt')]
            good = ['%s with costa\n' % ('il ' * n + 'film') for n in range(1, 13)]
            for path, text in zip(paths, (good + ['%s with · ora\n' % ('il ' * n + 'film') for n in range(1, 14)], good)):
                with open(path, 'w', encoding='utf-8') as f:
                    f.write(''.join(text))
            kept = {w: 1 for w in 'costa il film ora'.split()}
            self.assertEqual(pack_words.at_home(paths, {'with': .5}, kept, pack_words.lowering('it')), set())

    def test_a_loan_word_that_is_a_title_too_needs_more_neighbours(self):
        cleaner = pack_words.Cleaner(forms('', 'ro'), forms('un studio mare\nla Studio mare\nun The mare\nun Premier mare\n' * 3
                                                            + 'un Premier mare\nun premier mare\nun studio mare\n' * 3, 'ro'), .5)
        cleaner.dropped = dict.fromkeys(['studio', 'the', 'premier'], 'foreign')
        self.assertEqual(cleaner.doubtful(), {'studio': .65, 'premier': .9})

    def test_a_word_of_its_own_is_no_slip_and_lacks_no_accent(self):
        words = {'koken': 10 ** 7, 'kokken': 1, 'makken': 1, 'maken': 10 ** 7}
        cleaner = pack_words.Cleaner(forms('', 'nl'), forms('', 'nl'), .5, own=pack_words.OWN_WORDS['nl'])
        self.assertEqual(cleaner.slips(words), {'makken': 'slip double: maken'})
        cleaner = pack_words.Cleaner(forms('', 'hu'), forms('', 'hu'), .5, own=pack_words.OWN_WORDS['hu'])
        self.assertEqual(cleaner.accents({'torok': 1, 'török': 900, 'viz': 1, 'víz': 900}), {'viz': 'accent víz'})
        # Lithuanian "saule" is "with the sun", "saulė" the sun; "galbut" is only "galbūt" without its sign.
        cleaner = pack_words.Cleaner(forms('', 'lt'), forms('', 'lt'), .5, own=pack_words.OWN_WORDS['lt'])
        self.assertEqual(cleaner.accents({'saule': 1, 'saulė': 900, 'galbut': 1, 'galbūt': 900}), {'galbut': 'accent galbūt'})

    def test_a_word_of_its_own_is_not_foreign_and_no_code(self):
        for own in (pack_words.OWN_WORDS['da'], ()):
            why = {'films': 'foreign', 'house': 'foreign', 'ask': 'code', 'ddr': 'code', 'mag': 'rare'}
            cleaner = pack_words.Cleaner(forms('en', 'da'), forms('en ' + ' '.join(why), 'da'), .5, own=own)
            cleaner.reason = why.get
            self.assertEqual(sorted(cleaner.clean()), ['ask', 'en', 'films'] if own else ['en'])
            self.assertEqual(cleaner.dropped, {w: r for w, r in why.items() if not own or w not in ('films', 'ask')})

    def test_estonian_words_that_other_languages_have_too_stay(self):
        # "tool" is a chair, "king" a shoe and "mai" the month; "house" is English only.
        why = dict.fromkeys(['tool', 'king', 'mai', 'house'], 'foreign')
        cleaner = pack_words.Cleaner(forms('ja', 'et'), forms('ja ' + ' '.join(why), 'et'), .5, own=pack_words.OWN_WORDS['et'])
        cleaner.reason = why.get
        self.assertEqual((sorted(cleaner.clean()), cleaner.dropped), (['ja', 'king', 'mai', 'tool'], {'house': 'foreign'}))

    def test_only_a_foreign_word_in_small_letters_is_looked_at_again(self):
        def of(text):
            counts = pack_words.Counts()
            counts.add([line + '\n' for line in text], pack_words.lowering('it'))
            return pack_words.Forms(counts, pack_words.lowering('it'))
        text = ['costa mille lire in tutto', '#', 'la Music costa mille in tutto', '#'] * 30 + ['costa mille in tutto'] * 300
        french = of(['a lire Music'] * 40)
        asked = []

        def at_home(words, kept):
            asked.append(words)
            return words
        cleaner = pack_words.Cleaner(of(['costa mille in tutto la'] * 30), of(text), .7, [french])
        self.assertIn('lire', cleaner.clean(at_home))
        self.assertEqual(asked, [{'lire': .5}])
        self.assertNotIn('lire', cleaner.dropped)
        self.assertEqual(cleaner.dropped['music'], 'foreign')

    def test_the_elided_part_is_a_word_of_its_own_too(self):
        rows = pack_words.with_elided([('il', 9), ("s'est", 5), ("s'agit", 4), ("o'brien", 3), ('eau', 2)], ['s', 'l'])
        self.assertEqual(rows, [('il', 9), ('s', 9), ("s'est", 5), ("s'agit", 4), ("o'brien", 3), ('eau', 2)])
        self.assertEqual(pack_words.with_elided([('a', 1)], ()), [('a', 1)])

    def test_a_name_with_an_apostrophe_is_a_name(self):
        cleaner = pack_words.Cleaner(forms("це В'єтнам\n" * 9, 'uk'), forms("це В'єтнам\nце книга", 'uk', 30), 0.5)
        self.assertAlmostEqual(cleaner.frequency("в'єтнам"), cleaner.wiki.share("в'єтнам"))

    def test_sentences_of_a_bot_count_only_so_often(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, 'x.txt')
            with open(path, 'w', encoding='utf-8', newline='\n') as f:
                f.writelines('%s | es un municipio de ella\n#\nla casa\n' % ('a' * (i % 50 + 1)) for i in range(pack_words.MAX_FRAME + 500))
            counts = pack_words.read_counts([path], pack_words.lowering('es'))
        self.assertEqual(counts.inside['municipio'], pack_words.MAX_FRAME)
        self.assertEqual(counts.inside['casa'], pack_words.MAX_FRAME + 500)

    def test_a_german_noun_is_no_name(self):
        english = forms('we saw Berlin and a house', 'en', 30)
        cleaner = pack_words.Cleaner(forms('das Haus', 'de'), forms('das Haus in Berlin', 'de', 30), 0.5, [english], [english])
        self.assertFalse(cleaner.is_name('haus'))
        self.assertTrue(cleaner.is_name('berlin'))
        self.assertEqual(cleaner.names(['haus', 'berlin']), ['Haus', 'Berlin'])

    def test_a_noun_of_low_german_with_few_articles_stays(self):
        self.assertIn('lepel', cleaned('de Lepel\nde Lepel', 'dat is de Lepel hier', pages=20, lang='nds')[0])

    def test_a_capital_at_the_start_says_nothing(self):
        self.assertEqual(forms('Casa grande').capital['casa'], 0)
        self.assertEqual(forms('es | Casa grande').capital['casa'], 0)

    def test_forgetting_what_is_rare_keeps_the_rest(self):
        counts = collections.Counter({'a': 9, 'b': 5, 'c': 1, 'd': 1})
        self.assertFalse(pack_words.forget_rare(counts, 4))
        self.assertTrue(pack_words.forget_rare(counts, 2))
        self.assertEqual(counts, {'a': 9, 'b': 5})

    def test_ranking_breaks_ties_by_the_word(self):
        self.assertEqual([w for w, _ in pack_words.ranked({'b': .1, 'a': .1, 'c': .2}, 9)], ['c', 'a', 'b'])
        self.assertEqual(len(pack_words.ranked({'b': .1, 'a': .1, 'c': .2}, 2)), 2)


if __name__ == '__main__':
    unittest.main()
