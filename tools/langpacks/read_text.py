#!/usr/bin/env python3
"""
Reads a Wikipedia dump or a Tatoeba file into plain sentences, for pack_words.py (#989, part of #476).

    python -I tools/langpacks/read_text.py --lang es --source tatoeba  --out <folder> spa_sentences.tsv.bz2
    python -I tools/langpacks/read_text.py --lang es --source wikipedia --out <folder> --common <folder>/tatoeba.train.txt eswiki-...bz2

One line is one sentence: its words with their capitals, one space between them. A word that is not of the language's
letters is "·", and "|" is a sign that parts the sentence (a colon, a bracket, a quote): no word pair goes across them,
and a capital after "|" says nothing about the word. A line "#" ends an article.

Tatoeba is split by a hash of the sentence's words, so the same sentence is always in the same part:
  tatoeba.train.txt (90%)  counted;   tatoeba.tune.txt (5%)  to choose weights;   tatoeba.test.txt (5%)  to report.
Nothing is ever counted from the last two.

Of Wikipedia only running text is taken: a sentence of at least MIN_WORDS words that ends as a sentence does, with
enough of the 200 commonest words of the Tatoeba part (--common): that leaves out lists, captions, titles and quotes in
other languages. Text in italics is mostly a title or a foreign word and is read as "|". The same sentence (the stubs
that a bot wrote) counts once.
"""
import argparse
import collections
import contextlib
import hashlib
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_words  # noqa: E402

FOREIGN, PART = '·', '|'
PARTS = {'test': range(0, 5), 'tune': range(5, 10), 'train': range(10, 100)}
MIN_WORDS = 4
COMMON_WORDS = 200
MIN_COMMON = 0.2  # of the words of a sentence
# Georgian words have so many endings that the 200 commonest are few: 0.2 threw 71% of its words away, nearly all in good
# sentences. Hardly another language has its letters, so little is needed to know it.
MIN_COMMON_OF = {'ka': 0.05}
MAX_FOREIGN = 0.25
# Of every script a language of sources.tsv is written in: Arabic, Armenian, Syriac, N'Ko, Indian, Tibetan, Burmese,
# Ethiopic, Canadian, Khmer, Mongolian, Balinese, Santali, Chinese, Lisu, Vai, Bamum, Javanese and Meitei ones.
END_SIGNS = ('.!?…\u061f\u06d4\u0589\u0700-\u0702\u07f9\u0964\u0965\u0f0d\u0f0e\u104b\u1362\u1367\u1368\u166e\u17d4\u17d5'
             '\u1803\u1809\u1b5e\u1b5f\u1c7e\u1c7f\u3002\uff01\uff1f\ua4ff\ua60e\ua60f\ua6f3\ua6f7\ua9c8\ua9c9\uabeb')
CLOSING = r'(?:\s?["»«”“’‘\'›‹)\]])*'  # French has a space before "»", German closes with "«"
SENTENCE_END = re.compile(r'[%s]%s\s+(?=[^\w\s]*([^\W\d_]))' % (END_SIGNS, CLOSING))
ENDS = re.compile(r'[%s]%s$' % (END_SIGNS, CLOSING))
NO_CAPITALS = re.compile('[\u10d0-\u10ff]')  # Georgian letters are small ones to Unicode, but its sentences start with them
IN_ITALICS = '\ue000'  # stands for a text in italics: a paragraph may start with it, but not with the "|" of a table
PARTING = re.compile(r'[:;()\[\]{}"«»„“”‹›—–|/=<>*•‘%s%s]' % (END_SIGNS, IN_ITALICS))
NOT_PROSE = re.compile(r'[=*#:;|!{]')


def without_italics(line):
    """The line without the marks of bold, and with IN_ITALICS for every text in italics. An apostrophe right before or
    behind italics is told from bold: "l'''Iliade''" is "l'" and a title."""
    out, bold, opened, end = [], False, None, 0
    runs = list(make_words.QUOTES.finditer(line))
    for i, match in enumerate(runs):
        out.append(line[end:match.start()])
        run, before, end = len(match.group()), line[:match.start()][-1:], match.end()
        # "H'''2'''O" is bold inside a word: the next mark is that of bold, too.
        inside = opened is None and i + 1 < len(runs) and len(runs[i + 1].group()) == 3
        if run == 3 and not bold and before.isalpha() and not inside:
            out.append("'")
            run = 2
        elif run == 4 or run > 5:
            out.append("'")
            run = min(run - 1, 5)
        if run != 2:
            bold = not bold
        if run != 3:
            if opened is None:
                opened = len(out)
            else:
                out[opened:] = [' %s ' % IN_ITALICS]
                opened = None
    return ''.join(out) + line[end:]


def sentence(text, letters, cache):
    """The line of one sentence, or an empty one when it has no word."""
    out, end, quoted = [], 0, False
    text = letters.cased(text)
    for match in letters.token.finditer(text):
        gap = text[end:match.start()]
        if out and out[-1] != PART and PARTING.search(gap + ' '):
            out.append(PART)
        end = match.end()
        raw = match.group()
        word = cache.get(raw)
        if word is None:
            word = letters.bare(raw)
            if word:
                word = letters.composed(word) if letters.is_word(letters.lowered(word)) else FOREIGN
            if len(cache) > 1000000:
                cache.clear()
            cache[raw] = word
        # A hyphen that stands alone and single quotes around words part the sentence, as other signs do. A quote sign
        # that none opened is an apostrophe ("un po' di").
        opens = bool(word) and (raw[0] == "'" != word[0] or gap.endswith('‘'))
        closes = bool(word) and (quoted or opens) and raw[-1] == "'" != word[-1]
        if out and out[-1] != PART and (opens or not word):
            out.append(PART)
        if word:
            out.append(word)
        if closes:
            out.append(PART)
        quoted = (quoted or opens) and not closes and (bool(word) or "'" not in raw)
    while out and out[-1] == PART:
        out.pop()
    return ' '.join(out)


def sentences(text):
    """The text cut after every end sign that a word with a small first letter does not follow ("z. b." is not cut)."""
    start = 0
    for match in SENTENCE_END.finditer(text):
        if not match.group(1).islower() or NO_CAPITALS.match(match.group(1)):
            yield text[start:match.end()]
            start = match.end()
    yield text[start:]


def words_of(line):
    return [w for w in line.split(' ') if w not in (FOREIGN, PART, '')]


def part_of(line, letters):
    """The part a Tatoeba sentence belongs to, by its words alone: signs and capitals do not matter."""
    key = ' '.join(letters.lowered(w) for w in words_of(line))
    number = int.from_bytes(hashlib.sha256(key.encode('utf-8')).digest()[:8], 'big') % 100
    return next(name for name, numbers in PARTS.items() if number in numbers)


def tatoeba(lines, letters, codes):
    """(part, line) of every sentence of the language."""
    cache, found = {}, False
    for number, row in enumerate(lines, 1):
        fields = row.rstrip('\r\n').split('\t')
        if len(fields) < 3:
            raise ValueError('line %d is not "id<TAB>lang<TAB>text"' % number)
        if fields[1] not in codes:
            continue
        found = True
        for text in sentences(fields[2]):
            line = sentence(text, letters, cache)
            if words_of(line):
                yield part_of(line, letters), line
    if not found:
        raise ValueError('no sentence in the language (%s) in the file' % ', '.join(sorted(codes)))


def common_words(lines, letters):
    counts = collections.Counter(letters.lowered(w) for line in lines for w in words_of(line.rstrip('\n')))
    return {w for w, _ in sorted(counts.items(), key=lambda item: (-item[1], item[0]))[:COMMON_WORDS]}


def is_prose(line, letters, common):
    """Whether the sentence is running text of the language."""
    words = words_of(line)
    foreign = line.split(' ').count(FOREIGN)
    if len(words) < MIN_WORDS or foreign > MAX_FOREIGN * (len(words) + foreign):
        return False
    if sum(w.isupper() and len(w) > 1 for w in words) * 2 > len(words):
        return False
    return sum(letters.lowered(w) in common for w in words) >= MIN_COMMON_OF.get(letters.lang, MIN_COMMON) * len(words)


def article(wikitext, letters, common, cache):
    """The sentences of one article."""
    out = []
    for paragraph in make_words.plain(wikitext, without_italics).split('\n'):
        paragraph = paragraph.strip()
        if not paragraph or NOT_PROSE.match(paragraph):
            continue
        for text in sentences(paragraph):
            if ENDS.search(text.rstrip()):
                line = sentence(text, letters, cache)
                if is_prose(line, letters, common):
                    out.append(line)
    return out


def wikipedia(lines, letters, common, wiki=None, partial=False):
    """The lines of every article, then "#"."""
    cache, seen = {}, set()
    for text in make_words.articles(lines, partial, wiki):
        fresh = []
        for line in article(text, letters, common, cache):
            key = hash_of(line)
            if key not in seen:
                seen.add(key)
                fresh.append(line)
        if fresh:
            yield from fresh
            yield '#'


def hash_of(line):
    return int.from_bytes(hashlib.blake2b(line.encode('utf-8'), digest_size=8).digest(), 'big')


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('file')
    parser.add_argument('--lang', required=True)
    parser.add_argument('--source', required=True, choices=('wikipedia', 'tatoeba'))
    parser.add_argument('--out', required=True, help='a folder')
    parser.add_argument('--common', help='tatoeba.train.txt of the language, for a Wikipedia')
    parser.add_argument('--partial', action='store_true', help='the dump is only a start')
    args = parser.parse_args(argv)
    if args.source == 'wikipedia' and not args.common:
        parser.error('--source wikipedia needs --common')
    row = make_words.table_row(args.lang)
    letters = make_words.Letters(args.lang, make_words.known(row, 'letters'))
    os.makedirs(args.out, exist_ok=True)
    made = []

    def target(name):
        made.append(os.path.join(args.out, name))
        return open(made[-1] + '.part', 'w', encoding='utf-8', newline='\n')
    with contextlib.closing(make_words.lines_of(args.file, args.partial)) as lines:
        if args.source == 'tatoeba':
            with contextlib.ExitStack() as stack:
                files = {name: stack.enter_context(target('tatoeba.%s.txt' % name)) for name in PARTS}
                for part, line in tatoeba(lines, letters, set(make_words.known(row, 'iso639_3'))):
                    files[part].write(line + '\n')
        else:
            with open(args.common, encoding='utf-8') as f:
                common = common_words(f, letters)
            wiki = re.search(r'dumps\.wikimedia\.org/(\w+)/', row['source_url'])
            with target(os.path.basename(args.file).split('.xml')[0] + part_name(args.file) + '.txt') as f:
                for line in wikipedia(lines, letters, common, wiki and wiki.group(1), args.partial):
                    f.write(line + '\n')
    for path in made:  # whole files only: a run that was stopped leaves *.part
        os.replace(path + '.part', path)
        print('%s: %d MB' % (path, os.path.getsize(path) // 1000000))


def part_name(path):
    """The pages of a numbered part ("-p1p159400"), so that two parts of one number are two files."""
    found = re.search(r'-p\d+p\d+', os.path.basename(path))
    return found.group() if found else ''


if __name__ == '__main__':
    main()
