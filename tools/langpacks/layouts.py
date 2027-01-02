#!/usr/bin/env python3
"""The letter layouts of the languages, checked: python -I tools/langpacks/layouts.py [code] (#56, #476)

Reads layouts/<id>.xml (the app's <keyboard> schema) and layouts/languages.tsv (which layouts a language has, and its
long-press letters). Without an argument it checks everything and exits with 1 on a problem; with a language code it
draws that language's layouts.
"""
import csv
import glob
import os
import re
import sys
import unicodedata
import xml.etree.ElementTree as ElementTree

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from make_words import MORE_LETTERS, PLAIN_APOSTROPHE  # noqa: E402

FOLDER = os.path.join(HERE, 'layouts')
LANGUAGES = os.path.join(FOLDER, 'languages.tsv')
SOURCES = os.path.join(HERE, 'sources.tsv')
COLUMNS = ['code', 'name', 'script', 'layouts', 'long_press', 'status', 'basis', 'note']

SCRIPTS = {'Latn', 'Cyrl', 'Grek', 'Geor', 'Armn'}
TIERS = {'correction + suggestions', 'layout only'}
# Arabic script: the languages that have a page (#1291). The others of sources.tsv in this script wait for theirs.
ARABIC = {'ar', 'fa', 'ur'}
# What a long press of these pages may have beside the language's own letters: the forms of alef, hamza on its carriers,
# the letters of the neighbour languages, lam-alef, and the vowel marks with tatweel. For script Arab only.
ARABIC_MORE = set('ٱ آ أ إ ؤ ئ ء ة ى ي ی ك ک ه ہ ھ ۀ ۂ ۃ ۓ ے ں پ چ ژ گ ڤ ڨ ٹ ڈ ڑ لا لأ لإ لآ'.split()) | \
    set('\u064b\u064c\u064d\u064e\u064f\u0650\u0651\u0652\u0670\u0654\u0640')
# The digit row of a layout whose language writes other digits first (the default numbering system of CLDR 42).
DIGITS = {'arabic': '١٢٣٤٥٦٧٨٩٠', 'persian': '۱۲۳۴۵۶۷۸۹۰'}
# Every Latin language may pick one of these, listed in its row or not (section 3 of the design).
GENERIC = ['qwerty', 'qwertz', 'azerty', 'colemak', 'dvorak']
# A second script of a language: a row here that sources.tsv does not have, and the row with its letters.
SECOND_SCRIPT = {'sr-Latn': 'hr'}
MAX_KEYS = 12
LETTER_ROWS = 3
# 38 letters do not fit three rows of 12; AOSP has four rows, too.
MORE_ROWS = {'armenian-phonetic': 4}
# One key is enough where the word list has ' for all of them (PLAIN_APOSTROPHE of make_words.py).
APOSTROPHES = {"'", '\u2019', '\u02bc'}

# The limits of layout/KeyboardLoader.kt (a file read as a stream) and engine/pack/LanguageManifest.kt.
LAYOUT_ID = re.compile(r'[a-z0-9]+(-[a-z0-9]+)*')
LANGUAGE_ID = re.compile(r'[a-z]{2,3}(-[A-Z][a-z]{3})?(-([A-Z]{2}|[0-9]{3}))?')
RESOURCE_REFERENCE = re.compile(r'[@?]\+?([A-Za-z0-9_.]+:)?[A-Za-z0-9_.]+/[A-Za-z0-9_.]+|@null|@empty')
MAX_BYTES = 64 * 1024
ATTRIBUTES = {'keyboard': {'lang', 'label', 'name', 'cased'}, 'row': set(),
              'key': {'l', 'lp', 'hint', 'special', 'currency'}}
MAX_ID = 32
MAX_LONG_PRESS_LETTERS = 128
MAX_LONG_PRESS = 64


class LayoutError(Exception):
    pass


def utf16(text):
    """The length as Kotlin counts it."""
    return len(text.encode('utf-16-le')) // 2


def options(raw):
    """KeySpec.parseOptions: one character each, or separated by spaces."""
    return raw.split() if re.search(r'\s', raw) else list(raw)


def signs(letter):
    """The letter as the signs one types: 'dž' is d and ž, 'ɛ́' is one."""
    return re.findall(r'[^\u0300-\u036f\u1ab0-\u1aff\u1dc0-\u1dff][\u0300-\u036f\u1ab0-\u1aff\u1dc0-\u1dff]*',
                      unicodedata.normalize('NFC', letter))


def is_letter(text):
    return any(unicodedata.category(c) in ('Ll', 'Lu', 'Lt', 'Lo') for c in text)


def _check_value(tag, name, value):
    if RESOURCE_REFERENCE.fullmatch(value):
        raise LayoutError('%s="%s" reads as a resource reference' % (name, value))
    if '\\' in value:
        raise LayoutError('%s="%s": escapes are not used here' % (name, value))
    fine = {
        'lang': lambda: LANGUAGE_ID.fullmatch(value),
        'cased': lambda: value in ('true', 'false'),
        'hint': lambda: value in ('true', 'false'),
        'currency': lambda: value in ('true', 'false'),
        'special': lambda: value in ('delete', 'space', 'enter', 'abc'),
        'l': lambda: utf16(value) <= 16,
        'lp': lambda: 0 < utf16(value) <= 128,
    }.get(name, lambda: utf16(value) <= 64)
    if not fine():
        raise LayoutError('<%s %s="%s"> is not a value it takes' % (tag, name, value))


def parse(data):
    """The rows of a layout file, each a list of (label, options); LayoutError for what the app's loader refuses."""
    if len(data) > MAX_BYTES:
        raise LayoutError('over %d bytes' % MAX_BYTES)
    try:
        text = data.decode('utf-8')
    except UnicodeDecodeError:
        raise LayoutError('not UTF-8')
    if re.search('<!DOCTYPE|<!ENTITY', text, re.IGNORECASE):
        raise LayoutError('has a DOCTYPE')
    try:
        root = ElementTree.fromstring(data)
    except ElementTree.ParseError as e:
        raise LayoutError('not XML: %s' % e)

    def check(node, tag):
        if node.tag != tag:
            raise LayoutError('<%s> where <%s> belongs' % (node.tag, tag))
        for name, value in node.attrib.items():
            if name not in ATTRIBUTES[tag]:
                raise LayoutError('unknown attribute %s of <%s>' % (name, tag))
            _check_value(tag, name, value)
        if (node.text or '').strip() or any((child.tail or '').strip() for child in node):
            raise LayoutError('text outside the attributes')

    check(root, 'keyboard')
    rows = []
    for row in root:
        check(row, 'row')
        if not len(row):
            raise LayoutError('an empty row')
        keys = []
        for key in row:
            check(key, 'key')
            if len(key):
                raise LayoutError('<%s> inside <key>' % key[0].tag)
            if not key.get('l'):
                raise LayoutError('a <key> that types nothing')
            keys.append((key.get('l'), options(key.get('lp', ''))))
        rows.append(keys)
    if not rows:
        raise LayoutError('no rows')
    return rows


def load_layouts(folder=FOLDER):
    layouts = {}
    for path in sorted(glob.glob(os.path.join(folder, '*.xml'))):
        name = os.path.basename(path)[:-4]
        with open(path, 'rb') as f:
            try:
                layouts[name] = parse(f.read())
            except LayoutError as e:
                raise LayoutError('%s: %s' % (name, e))
    return layouts


def load_table(path):
    with open(path, encoding='utf-8', newline='') as f:
        return list(csv.DictReader(f, delimiter='\t', quoting=csv.QUOTE_NONE))


def long_press(text):
    """The long_press column, "a=ä à|o=ö", as {'a': ['ä', 'à'], 'o': ['ö']}."""
    result = {}
    for part in filter(None, text.split('|')):
        key, _, letters = part.partition('=')
        if key in result:
            raise ValueError('%s twice' % key)
        result[key] = letters.split()
    return result


def layouts_of(row):
    """The layouts a language can have, its usual one first."""
    own = row['layouts'].split()
    return own + [g for g in GENERIC if row['script'] == 'Latn' and g not in own]


def keys_of(rows):
    return [key for row in rows for key, _ in row]


def with_long_press(rows, extra):
    """The layout with a language's long-press letters first, without those that have a key of their own."""
    keys = set(keys_of(rows))
    result = []
    for row in rows:
        result.append([(key, list(dict.fromkeys([x for x in extra.get(key, []) if x not in keys] + own)))
                       for key, own in row])
    return result


def reachable(rows, plain_apostrophe=True):
    found = set()
    for row in rows:
        for key, own in row:
            found.update(unicodedata.normalize('NFC', x) for x in [key] + own)
    if plain_apostrophe and found & APOSTROPHES:
        found |= APOSTROPHES
    return found


def missing(rows, letters, plain_apostrophe=True):
    """The letters of a language that no key and no long press gives."""
    found = reachable(rows, plain_apostrophe)
    # Capital İ is Shift on i in Turkish and Azerbaijani; CLDR lists it beside the small letters.
    wanted = [x for x in letters if x != 'İ']
    return [x for x in wanted
            if unicodedata.normalize('NFC', x) not in found and not all(s in found for s in signs(x))]


def check_layout(name, rows):
    problems = []
    if not LAYOUT_ID.fullmatch(name) or len(name) > MAX_ID:
        problems.append('not a layout id')
    if keys_of(rows[:1]) != list(DIGITS.get(name, '1234567890')):
        problems.append('the first row is not the digits')
    want = MORE_ROWS.get(name, LETTER_ROWS)
    if len(rows) - 1 != want:
        problems.append('%d letter rows, not %d' % (len(rows) - 1, want))
    for number, row in enumerate(rows):
        if len(row) > MAX_KEYS:
            problems.append('row %d has %d keys, more than %d' % (number, len(row), MAX_KEYS))
    seen = set()
    for row in rows[1:]:
        for key, own in row:
            for text in [key] + own:
                if text != unicodedata.normalize('NFC', text):
                    problems.append('%s is not in the composed form' % text)
                if is_letter(text) or text == key:
                    if text.lower() in seen:
                        problems.append('%s is there twice' % text)
                    seen.add(text.lower())
                if any(unicodedata.category(c) in ('Lu', 'Lt') for c in text):
                    problems.append('%s is a capital' % text)
    return problems


def check_language(row, letters, layouts):
    problems = []
    own = row['layouts'].split()
    if not LANGUAGE_ID.fullmatch(row['code']):
        problems.append('not a language id')
    if not own or len(set(own)) != len(own):
        problems.append('no layout, or one twice')
    unknown = [x for x in layouts_of(row) if x not in layouts]
    if unknown:
        return problems + ['no such layout: %s' % ' '.join(unknown)]
    if row['status'] not in ('checked', 'unchecked'):
        problems.append('status "%s"' % row['status'])
    if row['status'] == 'checked' and not row['basis']:
        problems.append('checked, but against nothing')
    if row['status'] == 'unchecked' and not row['note']:
        problems.append('unchecked without the reason')
    try:
        extra = long_press(row['long_press'])
    except ValueError as e:
        return problems + ['long press: %s' % e]
    if len(extra) > MAX_LONG_PRESS_LETTERS:
        problems.append('long press of too many letters')
    known = {s for x in letters for s in signs(x)} | set(letters)
    if row['script'] == 'Arab':
        known |= ARABIC_MORE
    given = [x for values in extra.values() for x in values]
    for x in sorted({x for x in given if given.count(x) > 1}):
        problems.append('long press: %s is there twice' % x)
    for x in given:
        if x not in known:
            problems.append('long press: %s is not a letter of the language' % x)
    for key, values in extra.items():
        if len(key) != 1 or not values or utf16(' '.join(values)) > MAX_LONG_PRESS:
            problems.append('long press of "%s" is empty or too long, or not of one letter' % key)
        if not any(key in keys_of(layouts[name]) for name in layouts_of(row)):
            problems.append('long press of %s, which is no key of its layouts' % key)
    for name in layouts_of(row):
        rows = with_long_press(layouts[name], extra)
        lost = missing(rows, letters, row['code'] in PLAIN_APOSTROPHE)
        if lost:
            problems.append('%s cannot type %s' % (name, ' '.join(lost)))
        problems += ['%s: %s' % (name, p) for p in check_layout(name, rows) if p.endswith('twice')]
        if row['script'] == 'Latn':
            # Names and foreign words need all 26, also where the language has no q or w.
            lost = missing(rows, 'abcdefghijklmnopqrstuvwxyz')
            if lost:
                problems.append('%s cannot type %s' % (name, ' '.join(lost)))
    return problems


def wanted_rows(sources):
    return {r['code']: r for r in sources
            if (r['script'] in SCRIPTS or r['script'] == 'Arab' and r['code'] in ARABIC) and r['tier'] in TIERS}


def check_all(layouts, languages, sources):
    problems = ['%s: %s' % (name, p) for name, rows in layouts.items() for p in check_layout(name, rows)]
    wanted = wanted_rows(sources)
    codes = [r['code'] for r in languages]
    problems += ['%s: two rows' % c for c in sorted({c for c in codes if codes.count(c) > 1})]
    problems += ['%s: no layout' % c for c in wanted if c not in codes]
    for row in languages:
        source = wanted.get(SECOND_SCRIPT.get(row['code'], row['code']))
        if source is None or source['script'] != row['script']:
            problems.append('%s: not a row of sources.tsv with this script' % row['code'])
            continue
        letters = source['letters'].split() + MORE_LETTERS.get(row['code'], [])
        problems += ['%s: %s' % (row['code'], p) for p in check_language(row, letters, layouts)]
    used = {name for row in languages for name in layouts_of(row)}
    problems += ['%s: no language has this layout' % name for name in layouts if name not in used]
    return problems



def draw(row, layouts):
    print('%s %s: %s%s' % (row['code'], row['name'], row['status'], ', ' + row['note'] if row['note'] else ''))
    for name in layouts_of(row):
        print('\n' + name)
        for keys in with_long_press(layouts[name], long_press(row['long_press']))[1:]:
            print('  ' + ' '.join(key for key, _ in keys))
            print('      ' + '  '.join('%s: %s' % (key, ' '.join(own)) for key, own in keys if any(map(is_letter, own))))


def main(argv):
    sys.stdout.reconfigure(encoding='utf-8')
    try:
        layouts = load_layouts()
    except LayoutError as e:
        print(e)
        return 1
    languages = load_table(LANGUAGES)
    if argv:
        row = next((r for r in languages if r['code'] == argv[0]), None)
        if row is None:
            print('no row for %s' % argv[0])
            return 1
        draw(row, layouts)
        return 0
    problems = check_all(layouts, languages, load_table(SOURCES))
    for p in problems:
        print(p)
    unchecked = sum(r['status'] == 'unchecked' for r in languages)
    print('%d layouts, %d rows of languages (%d unchecked), %d problems'
          % (len(layouts), len(languages), unchecked, len(problems)))
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))