#!/usr/bin/env python3
"""
Turns one source file into a word list of our format, "word<TAB>count" by count (#926, part of #476).

    python -I tools/langpacks/make_words.py --lang uk --source wikipedia --out <folder> ukwiki-...-multistream.xml.bz2

The source is a parameter, so another one is a switch and not a rewrite:
  wikipedia       a pages-articles dump (.xml or .xml.bz2) of dumps.wikimedia.org
  tatoeba         a sentence file of tatoeba.org ("id<TAB>lang<TAB>text"; .tsv or .tsv.bz2); only the rows of the
                  language are counted, by the "iso639_3" column of sources.tsv
  frequencywords  a list of hermitdave/FrequencyWords ("word count")
  text, counts    any other text, or list of words and counts; --license, --license-url and --credit say whose

A file that is not of the language (a dump of another Wikipedia, no Tatoeba row) is an error, and so is a dump without
its end, unless --partial says that it is only the start.

Written to the folder: <lang>.txt, and <lang>.NOTICE.txt with the credit, the licence, what was changed and the
SHA-256 of the source. A licence that forbids selling (NC) or changing (ND), or that is not known, is refused.

The filters:
  * Unicode NFC, lower case (Turkish and Azerbaijani with their own i), no stress marks in Cyrillic, no vowel points
    in Hebrew and Arabic script, no invisible characters but the joiners of scripts without capitals (Persian);
  * one apostrophe ('). Where the table has U+02BC as a letter (Hausa, Breton, Quechua, Uzbek) or U+02BB (Uzbek,
    Hawaiian, Tongan), that letter stays, and another apostrophe between two letters is read as it. Ukrainian is
    written with ('), as the keyboard's other lists are;
  * the letters of the language, from the "letters" column of sources.tsv (CLDR), and --extra-letters: a word with
    any other letter or a digit is dropped. An apostrophe or a hyphen stands between letters only, but for a few short
    words (Afrikaans 'n, Dutch 't). Known limit: a Hausa word typed with a plain ' first loses it;
  * --min-count (20, as our lists have), --min-pages (a word of one or two articles is mostly a name or a slip;
    Wikipedia only) and --max-words, the most used first.
Not done here, for the pack step: typing slips one letter from a common word, rude words, names, word pairs.
"""
import argparse
import bz2
import collections
import contextlib
import csv
import hashlib
import html
import os
import re
import sys
import unicodedata

TABLE = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'sources.tsv')
SOURCES = {
    'wikipedia': ('Wikipedia contributors', 'CC-BY-SA-4.0', 'https://creativecommons.org/licenses/by-sa/4.0/',
                  'https://dumps.wikimedia.org/'),
    'tatoeba': ('Tatoeba contributors', 'CC-BY-2.0-FR', 'https://creativecommons.org/licenses/by/2.0/fr/',
                'https://tatoeba.org/'),
    'frequencywords': ('Hermit Dave (FrequencyWords), from the OpenSubtitles 2018 corpus, https://www.opensubtitles.org/',
                       'CC-BY-SA-4.0', 'https://creativecommons.org/licenses/by-sa/4.0/',
                       'https://github.com/hermitdave/FrequencyWords'),
}
# What may be shipped in a closed app, free or paid. Anything else needs a person to read it first.
LICENSES = {'CC0-1.0', 'CC-BY-2.0-FR', 'CC-BY-3.0', 'CC-BY-4.0', 'CC-BY-SA-3.0', 'CC-BY-SA-4.0', 'ODC-By-1.0',
            'Unicode-3.0', 'Apache-2.0', 'MIT', 'BSD-3-Clause'}
APOSTROPHE_LETTER, TURNED_COMMA = 'ʼ', 'ʻ'  # U+02BC, U+02BB
PLAIN_APOSTROPHE = {'uk'}  # CLDR has U+02BC as a letter, people type the apostrophe
JOINERS = '\u200c\u200d'
# Signs typed for an apostrophe between two letters, and the hyphens that are not the plain one.
LIKE_APOSTROPHE = re.compile(r"(?<=\w)[‘`´＇](?=\w)")
HYPHENS = {0x2010: '-', 0x2011: '-'}
# Letters of old code pages and other keyboards: read as the second one where the language has only that.
LOOK_ALIKES = {'\u00b5': '\u03bc', 'ş': 'ș', 'Ş': 'Ș', 'ţ': 'ț', 'Ţ': 'Ț', '\u0643': '\u06a9', '\u064a': '\u06cc'}
# Words that begin with an apostrophe and are too common to lose it.
CLIPPED = {'af': {"'n"}, 'nl': {"'t", "'n", "'s", "'k", "'m"}}
NO_SPACES = re.compile('[\u0e01-\u0eff\u1000-\u109f\u1780-\u17ff]')  # Thai, Lao, Burmese, Khmer# Not letters: invisible characters, the vowel points of Hebrew and Arabic with the tatweel, and the Armenian marks of
# tone, which stand inside the word.
IGNORED = dict.fromkeys([*map(ord, '\u00ad\u200b\u200e\u200f\u2060\ufeff\u05bf\u05c1\u05c2\u05c4\u05c5\u05c7\u0640\u0670'
                                   '\u055b\u055c\u055e'),
                         *range(0x0591, 0x05be), *range(0x064b, 0x0653)])


def mark_ranges():
    """Every combining mark, for a character class: a mark never ends a word, whether the language has it or not."""
    out = []
    for code in range(0x300, 0x10000):
        if unicodedata.category(chr(code))[0] == 'M':
            if out and out[-1][1] == code - 1:
                out[-1][1] = code
            else:
                out.append([code, code])
    return ''.join('%s-%s' % (chr(a), chr(b)) for a, b in out)


MARKS = mark_ranges()
# Stress in Cyrillic: the marks, and the two vowels that a grave makes one letter with. ѓ and ќ are other letters.
STRESS = {'\u0301': '', '\u0300': '', '\u0450': 'е', '\u045d': 'и'}
# Where the grave is spelling, not stress: "ѝ" (her) is another word than "и" (and). CLDR lists them as auxiliary letters.
# Letters a language writes, though its row in sources.tsv lacks them: CLDR has them as those of loan words. Dutch "scène",
# "enquête" and "à" are everyday words, and so are Danish "én" and "idé".
# Armenian writes "and" with one sign, "և", which stands in many words ("նաև"); CLDR takes it for two letters.
MORE_LETTERS = {'hy': ['և'], 'bg': ['\u045d'], 'mk': ['\u0450', '\u045d'], 'nl': list('àâçèêîôû'), 'da': ['é']}
TURKIC_I = {'tr', 'az'}


class Letters:
    """The letters of one language, and the words that are made of them only."""

    def __init__(self, lang, letters):
        self.lang = lang.split('-')[0]
        letters = letters + MORE_LETTERS.get(self.lang, [])
        raw = ''.join(letters)
        self.look_alikes = str.maketrans({old: new for old, new in LOOK_ALIKES.items()
                                          if new.lower() in raw and old.lower() not in raw})
        self.clipped = CLIPPED.get(self.lang, set())
        self.no_spaces = bool(NO_SPACES.search(raw))
        self.turned_comma = TURNED_COMMA in raw
        self.apostrophe_letter = APOSTROPHE_LETTER in raw and self.lang not in PLAIN_APOSTROPHE
        self.joins = not any(ch.lower() != ch.upper() or '\u05d0' <= ch <= '\u05ea' for ch in raw)
        cyrillic = any('CYRILLIC' in unicodedata.name(ch, '') for ch in raw)
        self.stress = {mark: letter for mark, letter in STRESS.items() if cyrillic and mark not in raw}
        self.allowed = {ch for item in letters for ch in self.normal(item)} - set("'-" + JOINERS)
        if not self.allowed:
            raise ValueError('no letters for %s' % lang)
        others = ''.join(re.escape(ch) for ch in sorted(self.allowed) if not re.match(r'\w', ch))
        # A run of everything that belongs to one word, foreign letters, marks and digits too: such a word goes as a whole.
        self.token = re.compile(r"[\w'\-״%s%s%s]+" % (JOINERS, MARKS, others))
        own = '[%s]+' % ''.join(re.escape(ch) for ch in sorted(self.allowed))
        self.word = re.compile(r"%s(?:['\-%s]%s)*%s" % (own, JOINERS if self.joins else '', own,
                                                        '\u200d?' if self.joins else ''))

    def normal(self, text):
        return self.lowered(self.cased(text))

    def cased(self, text):
        """The text with one sign for each letter, its capitals as they are."""
        if self.no_spaces:
            text = text.replace('\u200b', ' ')  # what parts the words there
        # Composed first: that takes the old one-piece Hebrew letters apart, so their points go too.
        text = unicodedata.normalize('NFC', unicodedata.normalize('NFC', text).translate(IGNORED))
        text = text.translate(HYPHENS).translate(self.look_alikes)
        if not self.joins:
            text = text.replace('\u200c', '').replace('\u200d', '')
        if self.turned_comma:
            # After a letter only: before one it may open a quote. In Uzbek it belongs to o and g, any apostrophe there.
            text = re.sub(r"(?<=\w)[‘`]", TURNED_COMMA, text)
            text = re.sub(r"(?<=[OoGg])['’]" if self.lang == 'uz' else r"(?<=\w)['’](?=\w)", TURNED_COMMA, text)
        text = LIKE_APOSTROPHE.sub("'", text)
        if self.apostrophe_letter:
            text = re.sub(r"(?<=\w)['’](?=\w)", APOSTROPHE_LETTER, text)
        else:
            text = text.replace(APOSTROPHE_LETTER, "'")
        text = text.replace('’', "'")
        if self.lang == 'he':
            text = re.sub(r'(?<=[א-ת])"(?=[א-ת])', '״', text.replace('׳', "'"))
        return text

    def composed(self, word):
        """The word without stress marks, its capitals as they are."""
        for mark, letter in self.stress.items():
            word = word.replace(mark, letter).replace(mark.upper(), letter.upper())
        return word

    def lowered(self, text):
        if self.lang in TURKIC_I:
            text = text.replace('I', 'ı').replace('İ', 'i')
        text = unicodedata.normalize('NFC', text.lower())
        for mark, letter in self.stress.items():
            text = text.replace(mark, letter)
        return text

    def words(self, text):
        return [word for word in self.candidates(text) if word]

    def candidates(self, text):
        """Every word of the text as it is counted, None for one that is not of this language."""
        for token in self.token.findall(self.normal(text)):
            token = self.bare(token)
            if token:
                yield token if self.is_word(token) else None

    def bare(self, token):
        """The token without the signs at its ends that are no part of a word."""
        short = token.rstrip("'-_")
        return short if short in self.clipped else token.strip("'-_״·\u200c")

    def is_word(self, token):
        """Whether the token, in lower case, is made of the language's letters only."""
        return token in self.clipped or bool(self.word.fullmatch(token)) and any(ch.isalpha() for ch in token)


def lines_of(path, partial):
    """The lines of the file. A packed file that ends in the middle is an error, unless [partial] says it is meant;
    then the last line, cut anywhere, is left out."""
    with (bz2.open(path) if path.endswith('.bz2') else open(path, 'rb')) as f:
        while True:
            try:
                line = f.readline()
            except EOFError:
                if not partial:
                    raise
                return
            if not line or (partial and not line.endswith(b'\n')):
                return
            yield line.decode('utf-8')

TEMPLATE = re.compile(r'\{\{[^{}]*\}\}')
TABLES = re.compile(r'\{\|(?:(?!\{\||\|\}).)*\|\}', re.S)
DROPPED = re.compile(r'<(ref|math|code|syntaxhighlight|gallery|timeline|score|nowiki|pre)\b(?:[^<>]*/>|.*?</\1\s*>)',
                     re.S | re.I)
INNER_LINK = re.compile(r'\[\[([^\[\]]*)\]\]')
OUTER_LINK = re.compile(r'\[(?:https?:)?//[^\s\]]*([^\]]*)\]')
# What stands inside a word without parting it, and what parts words.
SEAMLESS = re.compile(r"<!--.*?-->|<nowiki\s*/>|</?(?:b|i|u|s|em|strong|small|big|sub|sup|span|font)\b[^<>]*>", re.S | re.I)
PARTING = re.compile(r'</?[a-zA-Z][^<>]*>|https?://\S+|__\w+__')
QUOTES = re.compile("'{2,}")
# "File:", "Category:", "de:": a word and a colon with no space after it. "Alien: Romulus" is a title.
NAMESPACE = re.compile(r'\s*:?[^\s:]+(?: [^\s:]+)?:(?!\s)')


def link_text(match):
    target, _, label = match.group(1).rpartition('|')
    return ' ' if NAMESPACE.match(target or label) else label


def without_quotes(line):
    """The line without the marks of bold and italics. As MediaWiki reads it: when both are left open, a "'''" after
    a letter was an apostrophe and italics ("l'''amour''")."""
    runs = [len(m) for m in QUOTES.findall(line)]
    if sum(n in (3, 4) or n >= 5 for n in runs) % 2 and sum(n == 2 or n >= 5 for n in runs) % 2:
        line = re.sub(r"(?<=\w)'''(?=\w)", "'", line, count=1)
    return QUOTES.sub('', re.sub(r"(?<=\w)''''(?=\w)", "'", line))


def plain(wikitext, quotes=without_quotes):
    """The running text of an article, without templates, tables, notes and links to files. [quotes] takes the marks of
    bold and italics out of a line."""
    text = DROPPED.sub(' ', SEAMLESS.sub('', wikitext))
    for _ in range(12):  # a table holds templates and a template holds tables
        text, templates = TEMPLATE.subn(' ', text)
        text, tables = TABLES.subn(' ', text)
        if not templates + tables:
            break
    for _ in range(4):
        text, n = INNER_LINK.subn(link_text, text)
        if not n:
            break
    text = PARTING.sub(' ', OUTER_LINK.sub(r'\1', text))
    if "''" in text:
        text = '\n'.join(map(quotes, text.split('\n')))
    return html.unescape(text)

def articles(lines, partial=False, wiki=None):
    """The wikitext of the articles of a dump: namespace 0, no redirects, whole pages only. An error when the dump is
    of another Wikipedia than [wiki], or stops before its end and is not said to be [partial]."""
    article, redirect, text, ended = False, False, None, False
    for line in lines:
        if text is None:
            if '<dbname>' in line and wiki and '<dbname>%s</dbname>' % wiki not in line:
                raise ValueError('not the dump of %s: %s' % (wiki, line.strip()))
            if '</mediawiki>' in line:
                ended = True
            elif '<ns>' in line:
                article, redirect = '<ns>0</ns>' in line, False
            elif '<redirect ' in line:
                redirect = True
            elif article and not redirect and '<text' in line:
                start = line.index('<text')
                close = line.find('>', start)
                if line[close - 1] == '/':
                    continue
                line, text = line[close + 1:], []
        if text is not None:
            end = line.find('</text>')
            text.append(line if end < 0 else line[:end])
            if end >= 0:
                yield html.unescape(''.join(text))
                text = None
    if not ended and not partial:
        raise EOFError('the dump stops before </mediawiki>: load it again, or say --partial')


def count_source(source, lines, letters, codes=(), wiki=None, partial=False):
    """(word -> count, word -> number of articles or None, number of texts read). [codes] are the language's in a
    Tatoeba file, [wiki] is the name of its Wikipedia ("dewiki")."""
    counts, texts = collections.Counter(), 0
    if source in ('frequencywords', 'counts'):
        for number, line in enumerate(lines, 1):
            if not line.strip():
                continue
            word, count = line.rsplit(None, 1) if len(line.split()) > 1 else (line, '')
            if not count.isdigit():
                raise ValueError('line %d is not "word count"' % number)
            texts += 1
            if letters.token.fullmatch(letters.normal(word).strip()):  # one word and nothing else ("3.haus")
                counts.update({found: int(count) for found in letters.words(word)})
        return counts, None, texts
    if source == 'wikipedia':
        pages = collections.Counter()
        for text in articles(lines, partial, wiki):
            texts += 1
            of_page = collections.Counter(letters.words(plain(text)))
            counts.update(of_page)
            pages.update(of_page.keys())
        return counts, pages, texts
    for number, line in enumerate(lines, 1):
        if source == 'tatoeba':
            fields = line.rstrip('\r\n').split('\t')
            if len(fields) < 3:
                raise ValueError('line %d is not "id<TAB>lang<TAB>text"' % number)
            if fields[1] not in codes:
                continue
            line = fields[2]
        texts += 1
        counts.update(letters.words(line))
    if source == 'tatoeba' and not texts:
        raise ValueError('no sentence in the language (%s) in the file' % ', '.join(sorted(codes)))
    return counts, None, texts


def cut(counts, pages, min_count, min_pages, max_words):
    kept = [(w, n) for w, n in counts.items() if n >= min_count and (pages is None or pages[w] >= min_pages)]
    kept.sort(key=lambda item: (-item[1], item[0]))
    return kept[:max_words]


def table_row(lang):
    with open(TABLE, encoding='utf-8', newline='') as f:
        for row in csv.DictReader(f, delimiter='\t', quoting=csv.QUOTE_NONE):
            if row['code'] == lang:
                return row
    raise ValueError('%s is not in sources.tsv' % lang)


def known(row, column):
    """The values of a column that holds a list, none for "unknown"."""
    return [] if row[column] == 'unknown' else row[column].split(' ')


def table_letters(lang):
    return known(table_row(lang), 'letters')

def sha256(path):
    digest = hashlib.sha256()
    with open(path, 'rb') as f:
        for block in iter(lambda: f.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()


def notice(lang, path, credit, terms, options, partial):
    who, license_id, license_url, link = credit
    share = ('This changed list is shared under the same license.' if '-SA-' in license_id
             else 'Credit is due wherever the list is shipped.')
    return ('Name: Word list (%s)\nFiles: %s.txt\nBy: %s\nLicense: %s\nLicense link: %s\nLink: %s\n'
            'Note: Counted from %s%s (SHA-256 %s) and changed: lower case, words with letters of other languages '
            'left out, %s. Only words and their counts are taken, no text. %s\n'
            % (lang, lang, who, license_id, license_url, link, 'the start of ' if partial else '',
               os.path.basename(path), terms, options, share))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('file')
    parser.add_argument('--lang', required=True, help='the code of the language in sources.tsv')
    parser.add_argument('--source', required=True, choices=sorted(SOURCES) + ['counts', 'text'])
    parser.add_argument('--out', required=True)
    parser.add_argument('--min-count', type=int, default=20)
    parser.add_argument('--min-pages', type=int, default=3)
    parser.add_argument('--max-words', type=int, default=200000)
    parser.add_argument('--extra-letters', default='', help='letters of loan words to keep, as "é à"')
    parser.add_argument('--partial', action='store_true', help='the file is only the start of a dump')
    parser.add_argument('--license')
    parser.add_argument('--license-url')
    parser.add_argument('--credit')
    parser.add_argument('--link', default='')
    args = parser.parse_args(argv)
    own = (args.credit, args.license, args.license_url)
    if args.source in SOURCES:
        if any(own):
            parser.error('the licence of %s is known, do not give another' % args.source)
        credit = SOURCES[args.source]
    else:
        if not all(own):
            parser.error('--source %s needs --license, --license-url and --credit' % args.source)
        credit = own + (args.link,)
    if credit[1] not in LICENSES:
        parser.error('licence %s is not one of those a closed app may ship: %s' % (credit[1], ', '.join(sorted(LICENSES))))
    list_path, notice_path = (os.path.join(args.out, args.lang + end) for end in ('.txt', '.NOTICE.txt'))
    for path in (list_path, notice_path):
        if os.path.exists(path) and os.path.exists(args.file) and os.path.samefile(path, args.file):
            parser.error('%s is the source file: it would be written over. Choose another --out' % path)
    row = table_row(args.lang)
    letters = Letters(args.lang, known(row, 'letters') + args.extra_letters.split())
    wiki = re.search(r'dumps\.wikimedia\.org/(\w+)/', row['source_url'])
    digest = sha256(args.file)
    with contextlib.closing(lines_of(args.file, args.partial)) as lines:
        counts, pages, texts = count_source(args.source, lines, letters, set(known(row, 'iso639_3')),
                                            wiki and wiki.group(1), args.partial)
    kept = cut(counts, pages, args.min_count, args.min_pages, args.max_words)
    if not kept:
        sys.exit('no word is left: is %s a file of %s for %s?' % (args.file, args.source, args.lang))
    os.makedirs(args.out, exist_ok=True)
    options = 'count of at least %d%s, at most %d words' % (
        args.min_count, ' in at least %d articles' % args.min_pages if pages is not None else '', args.max_words)
    with open(list_path, 'w', encoding='utf-8', newline='\n') as f:
        f.writelines('%s\t%d\n' % item for item in kept)
    with open(notice_path, 'w', encoding='utf-8', newline='\n') as f:
        f.write(notice(args.lang, args.file, credit, digest, options, args.partial))
    total = sum(counts.values())
    print('%s: %d texts, %d words of running text, %d different, %d kept (%.1f%% of the running text), lowest count %d'
          % (args.lang, texts, total, len(counts), len(kept), 100 * sum(n for _, n in kept) / total, kept[-1][1]))


if __name__ == '__main__':
    main()
