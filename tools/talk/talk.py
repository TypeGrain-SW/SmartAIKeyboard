#!/usr/bin/env python3
"""
Texts of real conversation for the typing tester (#1132): takes published dumps, cleans them, keeps them on this PC.

    python -I tools/talk/talk.py fetch --out <dumps> --first-mb 700 <url of a dump>
    python -I tools/talk/talk.py wiki  --lang he --out <folder>/he/wiki.tsv  <dump>.xml.bz2
    python -I tools/talk/talk.py stack --lang en --out <folder>/en/pets.tsv  pets.stackexchange.com.7z

Only the sources with a yes in docs/typing-tester/sources.md are taken, and only as the files their owners publish: `fetch`
knows no other address. No text goes into the repository, an issue or a log; the tool prints counts only.

A line of the result is one message: source, topic, writer, text, with tabs between. The writer is a number that is only good
to count different writers: it is a hash with a random key that is thrown away after the run. So give all parts of one dump to
one run, or a writer counts once for each part.

Taken out: names of users, e-mail and network addresses, links, phone and other long numbers, quotes of others, code, wiki
markup, messages of bots, copies. Left as written: slang, slips, missing commas. Not found by this tool: a name in another
case or shortened, a street address, the name of a person who is no user. So the text stays on the PC.

`wiki` reads the talk pages, the user talk pages and the village pumps; only a signed message is taken, since an unsigned one
has no writer. `stack` reads the comments, not the questions and answers, and needs the 7z program.
"""
import argparse
import bz2
import hashlib
import hmac
import html
import os
import re
import secrets
import subprocess
import sys
import unicodedata
import urllib.request

ALLOWED = ('https://dumps.wikimedia.org/', 'https://archive.org/download/stackexchange/')
MAX_WORDS = 600  # a longer message is mostly a pasted article
COPY_LETTERS = 60  # two messages that begin with the same letters are one template
SCRIPTS = {'en': 'a-zA-Z', 'ru': 'а-яА-ЯёЁ', 'he': 'א-ת'}
USER = {
    'en': r'user(?:[ _]talk)?',
    'ru': r'участни(?:к|ца)|обсуждение[ _]участни(?:ка|цы)|оу|у|user(?:[ _]talk)?',
    'he': r'משתמשת?|שיחת[ _]משתמשת?|user(?:[ _]talk)?',
}
CONTRIBUTIONS = r'(?:special|служебная|מיוחד)\s*:\s*(?:contributions|вклад|תרומות)/'
PUMPS = {
    'en': ('Wikipedia:Village pump', 'Wikipedia:Teahouse', 'Wikipedia:Reference desk', 'Wikipedia:Help desk'),
    'ru': ('Википедия:Форум',),
    'he': ('ויקיפדיה:מזנון', 'ויקיפדיה:דלפק ייעוץ', 'ויקיפדיה:הכה את המומחה'),
}
TALK, USER_TALK, PROJECT, PROJECT_TALK = '1', '3', '4', '5'
TIME = re.compile(r'\d{1,2}:\d\d, \d{1,2} \S{3,12} \d{4}(?: ?\([A-Z]{3,5}\))?')
BOT = re.compile(r'bot\b|(?<![^\W_])бот\b|(?<![^\W_])בוט(?![^\W_])|mediawiki message delivery|^community$', re.I)
UNSIGNED = re.compile(r'\{\{\s*(?:subst:)?\s*(?:unsigned|un?signed|неподпис|без подписи|לא חתמ|לא חתם|אלמוני)', re.I)
BREAK = '\x00'
CODE = re.compile(r'<(nowiki|pre|code|syntaxhighlight|source|math|gallery|blockquote|ref|q|cite|score|timeline|s|del|strike)\b'
                  r'[^<>]*(?<!/)>.*?</\1\s*>', re.I | re.S)
# A mark between two letters is no quotation mark but the gershayim of an abbreviation (צה"ל); a Hebrew quote may stand
# behind a prefix (ה"...").
QUOTE = re.compile(r'(?:(?<!\w)|(?<=\b[ולבמשהכ]))"(?:[^"\n]|(?<=\w)"(?=\w)){1,2000}(?<!\s)"(?!\w)|'
                   r'«[^»\n]{1,2000}»|“[^”\n]{1,2000}”|„[^“”\n]{1,2000}[“”]')
LINK = re.compile(r'(?:https?|ftp)://[^\s<>\]|]+|\bwww\.[^\s<>\]|]+|(?<![\w@.])(?:[a-z0-9-]+\.)+(?:com|org|net|ru|il|uk|de|info|io|edu|gov)\b(?:/\S*)?',
                  re.I)
MAIL = re.compile(r'[\w.+-]+@[\w-]+(?:\.[\w-]+)+')
IP = re.compile(r'(?<![\w.])\d{1,3}(?:\.\d{1,3}){3}(?![\w.])|(?<![\w:])(?:[0-9a-f]{1,4}:){4,7}[0-9a-f]{1,4}(?![\w:])|'
                r'(?<![\w:])(?=[0-9a-f:]*::)(?=:*[0-9a-f])[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){2,7}(?![\w:])', re.I)
PHONE = re.compile(r'\+?\(?\d(?:[\s().-]{0,2}\d){6,}')
LONG_NUMBER = re.compile(r'\d{5,}')
REST = re.compile(r'\S*(?:https?:|www\.|\w@\w)\S*', re.I)  # what is left of an odd link or address
WORD = re.compile(r"[^\W\d_]+(?:['’׳״\"-][^\W\d_]+)*")


def remove_nested(text, opening='{{', closing='}}', mark=None):
    """[text] without the pairs [opening]...[closing], also one in another; [mark] says what stands for an outer one."""
    out, depth, start, last = [], 0, 0, 0
    for m in re.finditer(re.escape(opening) + '|' + re.escape(closing), text):
        if m.group() == opening:
            if depth == 0:
                out.append(text[last:m.start()])
                start = m.start()
            depth += 1
        elif depth:
            depth -= 1
            if depth == 0:
                last = m.end()
                out.append(mark(text[start:last]) if mark else ' ')
    return ''.join(out) + (text[last:] if depth == 0 else BREAK)


def without_quotes(text):
    """[text] without what stands in quotation marks, if it is longer than a name or a title (four words)."""
    return QUOTE.sub(lambda m: ' ' if len(m.group().split()) > 4 else m.group(), text)


def without_private(text):
    """[text] without links, addresses and long numbers."""
    for pattern in (MAIL, LINK, REST, IP, PHONE, LONG_NUMBER):
        text = pattern.sub(' ', text)
    return text


def without_names(text, names):
    """[text] without the [names] of users, also behind a Hebrew prefix; a name of one or two letters is left."""
    names = sorted({n.strip() for n in names if len(n.strip()) > 2}, key=len, reverse=True)
    if not names:
        return text
    return re.sub(r'(?<!\w)[ולבמשהכ]?@?(?:%s)(?!\w)' % '|'.join(map(re.escape, names)), ' ', text, flags=re.I)


def tidy(text):
    """[text] on one line, with no holes where something was taken out."""
    text = ''.join(c for c in unicodedata.normalize('NFC', text) if c in '\n\t' or unicodedata.category(c) not in ('Cc', 'Cf'))
    text = re.sub(r'\(\s*[,;:.]*\s*\)|\[\s*\]', ' ', text)
    text = re.sub(r'\s+', ' ', text)
    text = re.sub(r' ([,.;:!?)])(?!\w)', r'\1', text)
    return text.strip(' \t-–—~|*:;,')


class Keeper:
    """Takes cleaned messages, leaves out copies and foreign ones, and writes the rest."""

    def __init__(self, lang, out, max_words=0, writer_words=0):
        self.lang, self.out, self.max_words, self.writer_words = lang, out, max_words, writer_words
        self.key = secrets.token_bytes(16)
        self.seen, self.of_writer = set(), {}
        self.letter = re.compile('[%s]' % SCRIPTS[lang])
        self.messages = self.words = self.copies = self.foreign = 0

    def full(self):
        return bool(self.max_words) and self.words >= self.max_words

    def add(self, source, topic, writer, text):
        text = tidy(without_private(text))  # once more: markup taken out may have joined the parts of an address
        words = len(WORD.findall(text))
        letters = [c for c in text if c.isalpha()]
        if words < 2 or words > MAX_WORDS:
            return False
        if sum(1 for c in letters if self.letter.match(c)) < 0.7 * len(letters):
            self.foreign += 1
            return False
        name = hmac.new(self.key, ('%s/%s' % (source, writer)).encode(), hashlib.sha256).hexdigest()[:12]
        if self.writer_words and self.of_writer.get(name, 0) >= self.writer_words:
            return False
        start = ''.join(letters).lower()[:COPY_LETTERS]
        if len(start) > 20:
            if start in self.seen:
                self.copies += 1
                return False
            self.seen.add(start)
        self.of_writer[name] = self.of_writer.get(name, 0) + words
        self.out.write('\t'.join((source, tidy(without_private(topic)), name, text)) + '\n')
        self.messages += 1
        self.words += words
        return True

    def report(self):
        return '%s: %d messages, %d words, %d writers; left out %d copies, %d in another script' % (
            self.lang, self.messages, self.words, len(self.of_writer), self.copies, self.foreign)


class Wiki:
    """The messages of a wiki's talk pages."""

    def __init__(self, lang):
        self.lang = lang
        self.user = re.compile(r'\[\[\s*:?\s*(?:[a-z]{1,3}:)*\s*(?:(?:%s)\s*:\s*|%s)([^\]|/#]+)[^\]|]*(?:\|[^\]]*)?\]\]'
                               % (USER[lang], CONTRIBUTIONS), re.I)

    def wants(self, ns, title):
        if ns == PROJECT:
            return title.startswith(PUMPS[self.lang])
        return ns in (TALK, USER_TALK, PROJECT_TALK)

    @staticmethod
    def topic(ns, title):
        """The page's name; not the name of the user whose page it is."""
        return 'user talk' if ns == USER_TALK else title.split(':', 1)[-1]

    def signature(self, line):
        """Where the signature of [line] starts, and who signed; None without one."""
        time = None
        for time in TIME.finditer(line):
            pass
        if time is None:
            return None
        links = [m for m in self.user.finditer(line, 0, time.start()) if time.start() - m.end() < 400]
        if not links:
            return None
        def name(link):
            return link.group(1).replace('_', ' ').strip()
        start, writer = links[-1].start(), name(links[-1])
        for m in reversed(links[:-1]):
            if name(m).lower() != writer.lower() or len(re.sub(r'<[^>]*>|\W', '', line[m.end():start])) > 20:
                break
            start = m.start()
        return start, writer

    def messages(self, wikitext):
        """Pairs (writer, text) of a page's source."""
        text = re.sub(r'<!--.*?-->', ' ', wikitext, flags=re.S)
        text = CODE.sub(' ', text)
        names = {m.group(1).replace('_', ' ') for m in self.user.finditer(text)}
        text = remove_nested(text, mark=lambda t: BREAK if UNSIGNED.match(t) or TIME.search(t) else ' ')
        text = remove_nested(text, '{|', '|}')
        block = []
        for line in text.split('\n'):
            if BREAK in line or line.startswith('=') or line.startswith('----'):
                block = []
                continue
            if not line.strip():
                continue
            depth = len(line) - len(line.lstrip(':*#; '))
            signed = self.signature(line)
            if signed is None:
                block = [] if TIME.search(line) else block + [(depth, line)]
                continue
            start, writer = signed
            own = [line[:start]]
            for before, other in reversed(block):
                if before != depth:  # another indentation is another message, one without a signature
                    break
                own.append(other)
            block = []
            if not BOT.search(writer):
                yield writer, self.plain('\n'.join(reversed(own)), names)

    def plain(self, text, names):
        """A message without its markup."""
        text = html.unescape(html.unescape(text))
        text = self.user.sub(' ', text)
        text = re.sub(r"(?m)^[:*#; ]*>.*$", ' ', text)
        text = re.sub(r"(?<!')''(?!')([^'\n]{1,2000})(?<!')''(?!')",
                      lambda m: ' ' if len(m.group().split()) > 4 else m.group(1), text)
        text = text.replace("'''''", '').replace("'''", '').replace("''", '')
        text = re.sub(r'\[\[[^\[\]|]{1,40}:[^\[\]]*\|(?:[^\[\]]|\[\[[^\[\]]*\]\])*(?:thumb|px|ממוזער|мини)(?:[^\[\]]|\[\[[^\[\]]*\]\])*\]\]',
                      ' ', text, flags=re.I)
        text = re.sub(r'\[\[\s*(?:file|image|category|файл|изображение|категория|קובץ|תמונה|קטגוריה)\s*:[^\]]*\]\]', ' ', text, flags=re.I)
        text = re.sub(r'\[\[[^\[\]|]*\|([^\[\]]*)\]\]', r'\1', text)
        text = re.sub(r'\[\[:?([^\[\]|]*)\]\]', r'\1', text)
        text = re.sub(r'\[(?:https?:)?//[^\s\]]+\s*([^\]]*)\]', r'\1', text)
        text = re.sub(r'<[^<>]{1,300}>', ' ', text)
        text = re.sub(r'__[A-Z]+__|~{3,5}|[{}\[\]|]+', ' ', text)
        text = re.sub(r'(?m)^[:*#; ]+', '', text)
        text = without_names(without_private(without_quotes(text)), names)
        return re.sub(r'(?<!\w)@\S+', ' ', text)


def pages(lines):
    """(namespace, title, source) of each page of a dump's XML."""
    ns = title = ''
    text = None
    for line in lines:
        if text is None:
            if '<title>' in line:
                title = html.unescape(re.sub(r'<[^>]*>', '', line).strip())
            elif '<ns>' in line:
                ns = re.sub(r'\D', '', line)
            elif '<text' in line and '/>' not in line[line.index('<text'):].split('>')[0] + '>':
                text = [line[line.index('>', line.index('<text')) + 1:]]
        else:
            text.append(line)
        if text is not None and '</text>' in text[-1]:
            text[-1] = text[-1][:text[-1].index('</text>')]
            yield ns, title, html.unescape(''.join(text))
            text = None


def lines_of(path):
    """The lines of a .xml or .xml.bz2 file; one that was cut off (`fetch --first-mb`) ends where it was cut."""
    opened = bz2.open(path, 'rt', encoding='utf-8', errors='replace') if path.endswith('.bz2') else open(path, encoding='utf-8')
    with opened as f:
        try:
            yield from f
        except EOFError:
            return


def read_wiki(lang, path, keeper):
    wiki = Wiki(lang)
    for ns, title, text in pages(lines_of(path)):
        if wiki.wants(ns, title):
            for writer, message in wiki.messages(text):
                if keeper.full():
                    return
                keeper.add(lang + 'wiki', wiki.topic(ns, title), writer, message)


ATTRIBUTE = re.compile(r'(\w+)="([^"]*)"')


def row(line):
    """The attributes of one <row .../> of a Stack Exchange dump."""
    return {k: html.unescape(v) for k, v in ATTRIBUTE.findall(line)} if '<row ' in line else {}


def comment(text, names):
    """A Stack Exchange comment (a little Markdown) without its markup."""
    text = re.sub(r'`[^`]*`', ' ', text)
    text = re.sub(r'!?\[([^\]]*)\]\([^)]*\)', r'\1', text)
    text = re.sub(r'(?m)^\s*>.*$', ' ', text)
    text = re.sub(r'(?<!\w)@[^\s,:;!?]+', ' ', text)
    text = without_names(without_private(without_quotes(text)), names)
    return re.sub(r'\*{1,3}|(?<!\w)_{1,2}(?=\w)|(?<=\w)_{1,2}(?!\w)|<[^<>]{1,200}>', '', text)


def read_stack(site, users, posts, comments, keeper):
    """The comments of [site]; [users], [posts] and [comments] are the lines of the dump's files."""
    name_of = {}
    for line in users:
        r = row(line)
        if r:
            name_of[r['Id']] = r.get('DisplayName', '')
    title, owner, parent = {}, {}, {}
    for line in posts:
        r = row(line[:line.find(' Body="')] + line[line.find('"', line.find(' Body="') + 7) + 1:] if ' Body="' in line else line)
        if r:
            title[r['Id']], owner[r['Id']], parent[r['Id']] = r.get('Title', ''), r.get('OwnerUserId'), r.get('ParentId')
    rows = [r for r in map(row, comments) if r]
    there = {}
    for r in rows:
        there.setdefault(r['PostId'], set()).add(r.get('UserId'))
    for r in rows:
        if keeper.full():
            break
        post, writer = r['PostId'], r.get('UserId')
        question = parent.get(post) or post
        if not writer or writer == '-1' or BOT.search(name_of.get(writer, '')):
            continue
        near = there[post] | {owner.get(post), owner.get(question)}
        names = {name_of.get(u, '') for u in near if u}
        keeper.add(site, title.get(question, ''), writer, comment(r['Text'], names))


def member(archive, name):
    """The lines of the file [name] in a .7z, read without unpacking it to the disk."""
    with subprocess.Popen(['7z', 'e', '-so', archive, name], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL) as p:
        for line in p.stdout:
            yield line.decode('utf-8', 'replace')
    if p.returncode:
        raise SystemExit('7z cannot read %s of %s' % (name, archive))


def target_name(url, first_mb):
    """The file name for [url]; a part of a file says so."""
    if not url.startswith(ALLOWED) or '..' in url:
        raise SystemExit('Not a published dump of docs/typing-tester/sources.md: ' + url)
    return ('first%dmb-' % first_mb if first_mb else '') + url.rsplit('/', 1)[-1]


def fetch(url, out, first_mb=0, opener=urllib.request.urlopen):
    """Downloads one dump, or its first [first_mb] megabytes, and prints its SHA-256."""
    path = os.path.join(out, target_name(url, first_mb))
    os.makedirs(out, exist_ok=True)
    request = urllib.request.Request(url, headers={'User-Agent': 'talk-dumps/1.0'})
    limit = first_mb * 1000000
    if limit:
        request.add_header('Range', 'bytes=0-%d' % (limit - 1))
    digest, size = hashlib.sha256(), 0
    with opener(request, timeout=60) as answer, open(path + '.tmp', 'wb') as f:
        while True:
            data = answer.read(min(1 << 20, limit - size) if limit else 1 << 20)
            if not data:
                break
            f.write(data)
            digest.update(data)
            size += len(data)
    os.replace(path + '.tmp', path)
    print('%s: %d bytes, SHA-256 %s' % (os.path.basename(path), size, digest.hexdigest()))
    return path


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split('\n\n')[0])
    commands = parser.add_subparsers(dest='command', required=True)
    p = commands.add_parser('fetch')
    p.add_argument('--out', required=True)
    p.add_argument('--first-mb', type=int, default=0)
    p.add_argument('url')
    for name in ('wiki', 'stack'):
        p = commands.add_parser(name)
        p.add_argument('--lang', required=True, choices=sorted(SCRIPTS))
        p.add_argument('--out', required=True)
        p.add_argument('--max-words', type=int, default=0, help='stop after so many words')
        p.add_argument('--writer-words', type=int, default=0, help='no more than about so many words of one writer')
        p.add_argument('dump', nargs='+', help='one dump, or all its parts')
    args = parser.parse_args(argv)
    if args.command == 'fetch':
        fetch(args.url, args.out, args.first_mb)
        return
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, 'w', encoding='utf-8', newline='\n') as out:
        keeper = Keeper(args.lang, out, args.max_words, args.writer_words)
        for dump in args.dump:
            if args.command == 'wiki':
                read_wiki(args.lang, dump, keeper)
            else:
                site = re.sub(r'\.7z$', '', os.path.basename(dump))
                read_stack(site, *(member(dump, n) for n in ('Users.xml', 'Posts.xml', 'Comments.xml')), keeper)
    print(keeper.report())


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main()
