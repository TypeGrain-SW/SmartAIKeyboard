#!/usr/bin/env python3
"""
Builds tools/langpacks/sources.tsv: one row per language with its word source and the licence (#926, part of #476).

    python -I tools/langpacks/make_sources_table.py <folder of downloads> <date looked at, YYYY-MM-DD>

The languages: those of Android's own list (frameworks/base locale_config.xml) and of the AOSP keyboard (LatinIME
method.xml). The folder holds, as tools/langpacks/README.md lists them: the two files above (dec_*.xml), the CLDR
JSON files, wikistats.json (CSV of all Wikipedias) and wiki/<id>.html (the dump folder of each Wikipedia).
Nothing is guessed: a value that a file does not give is "unknown".
"""
import csv
import json
import os
import re
import sys

COLUMNS = ['code', 'name', 'own_name', 'script', 'direction', 'europe', 'speakers', 'speakers_source', 'word_source',
           'source_url', 'source_mb', 'source_date', 'articles', 'license', 'license_url', 'looked_at', 'tier',
           'issue', 'letters', 'note', 'iso639_3']
UNKNOWN = 'unknown'
MIN_ARTICLES = 1000  # a Wikipedia smaller than this gives no useful list: layout only
FULL, LAYOUT, ENGINE = 'correction + suggestions', 'layout only', 'needs its own engine'
OLD_CODES = {'iw': 'he', 'in': 'id', 'ji': 'yi', 'tl': 'fil', 'no': 'nb'}
NOT_LANGUAGES = {'zz'}
SPLIT = {'pt': ['pt-BR', 'pt-PT'], 'zh': ['zh-Hans', 'zh-Hant']}
# The Wikipedia of a language whose code there is another one.
WIKI = {'nb': 'no', 'fil': 'tl', 'gsw': 'als', 'yue': 'zh-yue', 'bho': 'bh', 'kok': 'gom',
        'pt-BR': 'pt', 'pt-PT': 'pt', 'zh-Hans': 'zh', 'zh-Hant': 'zh'}
NOTES = {
    'pt-BR': 'one Wikipedia for both Portuguese standards: the list mixes them',
    'pt-PT': 'one Wikipedia for both Portuguese standards: the list mixes them',
    'zh-Hans': 'one Wikipedia for both scripts', 'zh-Hant': 'one Wikipedia for both scripts',
    'sr': 'the Wikipedia is written in Cyrillic and Latin; the letters here are the Cyrillic ones',
    'gsw': 'the Wikipedia (als) is for all Alemannic dialects',
    'bho': 'the Wikipedia (bh) is named after the Bihari languages',
    'kok': 'the Wikipedia (gom) is for Goan Konkani, in more than one script',
}
INDIC = {'Deva', 'Beng', 'Taml', 'Telu', 'Mlym', 'Sinh', 'Knda', 'Gujr', 'Guru', 'Orya', 'Mtei'}
ENGINES = {**{s: '#911' for s in INDIC}, **{s: '#912' for s in ('Thai', 'Laoo', 'Khmr', 'Mymr', 'Tibt')},
           'Kore': '#913', 'Hans': '#914', 'Hant': '#914', 'Jpan': '#915'}
SYLLABIC = {'Ethi', 'Yiii', 'Vaii', 'Cher', 'Cans'}
# The likely region of these is outside Europe, or (world languages) not where the standard comes from.
EUROPE_TOO = {'en', 'pt-BR', 'pt-PT'}


def load(folder, name):
    with open(os.path.join(folder, name), encoding='utf-8') as f:
        return json.load(f)


def language_codes(folder):
    codes = set()
    for name, pattern in (('dec_aosp_locale_config.xml', r'<item>([a-z]+)'),
                          ('dec_aosp_method.xml', r'imeSubtypeLocale="([a-z]+)')):
        with open(os.path.join(folder, name), encoding='utf-8') as f:
            codes.update(re.findall(pattern, f.read()))
    codes = {OLD_CODES.get(c, c) for c in codes} - NOT_LANGUAGES
    return sorted(set().union(*(SPLIT.get(c, [c]) for c in codes)))


def unicode_set(text):
    """The members of a CLDR exemplar set such as "[a-c \\u0301 {ch}]"."""
    out, i = [], 0
    text = text.strip()[1:-1]

    def one(i):
        if text[i] != '\\':
            return text[i], i + 1
        if text[i + 1] == 'u':
            return chr(int(text[i + 2:i + 6], 16)), i + 6
        return text[i + 1], i + 2
    while i < len(text):
        if text[i] == ' ':
            i += 1
        elif text[i] == '{':
            end = text.index('}', i)
            out.append(re.sub(r'\\u([0-9A-Fa-f]{4})', lambda m: chr(int(m.group(1), 16)), text[i + 1:end]))
            i = end + 1
        elif text[i] == '-' and out and i + 1 < len(text):
            last, i = one(i + 1)
            out.extend(chr(c) for c in range(ord(out[-1]) + 1, ord(last) + 1))
        else:
            ch, i = one(i)
            out.append(ch)
    return out


def letters(folder, code):
    base = code.split('-')[0]
    for name in (code, base):
        path = os.path.join('chars', name + '.json')
        if os.path.exists(os.path.join(folder, path)):
            main = load(folder, path)['main'][name]['characters'].get('exemplarCharacters', '[]')
            found = unicode_set(main)
            if found:
                return found
    return []


def speakers(territories, code, script):
    """The people who use the language, from CLDR: population x percent, over all territories."""
    base, _, sub = code.partition('-')
    keys = {base, '%s_%s' % (base, script)} if sub not in ('Hans', 'Hant') else {'zh_Hant' if sub == 'Hant' else 'zh'}
    if code == 'sr':
        keys.add('sr_Latn')
    total = 0
    for region, info in territories.items():
        if (code == 'pt-BR' and region != 'BR') or (code == 'pt-PT' and region == 'BR'):
            continue
        for key, use in info.get('languagePopulation', {}).items():
            if key in keys:
                total += int(info['_population']) * float(use['_populationPercent']) / 100
    return total


def rounded(number):
    """Two significant digits: the percentages of CLDR are not finer."""
    if number < 1:
        return UNKNOWN
    digits = len(str(int(number))) - 2
    return str(int(round(number / 10 ** digits) * 10 ** digits)) if digits > 0 else str(int(number))


def three_letter_codes(aliases, base):
    """The ISO 639-3 codes that CLDR reads as the language, its macrolanguage's and its main member's: "fas pes"."""
    return sorted({code for code, alias in aliases.items() if re.fullmatch('[a-z]{3}', code)
                   and alias['_replacement'] == base} | ({base} if len(base) == 3 else set()))


def dump(folder, wiki):
    path = os.path.join(folder, 'wiki', wiki + '.html')
    if not os.path.exists(path):
        return UNKNOWN, UNKNOWN
    with open(path, encoding='utf-8') as f:
        m = re.search(r'-latest-pages-articles-multistream\.xml\.bz2">[^<]*</a>\s+(\S+) \S+\s+(\d+)', f.read())
    if not m:
        return UNKNOWN, UNKNOWN
    day, month, year = m.group(1).split('-')
    months = 'Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec'.split()
    return '%.1f' % (int(m.group(2)) / 1e6), '%s-%02d-%s' % (year, months.index(month) + 1, day)


def european_regions(containment):
    out, todo = set(), ['150']
    while todo:
        for region in containment.get(todo.pop(), {}).get('_contains', []):
            (todo if region.isdigit() else out.add(region) or []).append(region)
    return out


def main(folder, looked_at):
    territories = load(folder, 'territoryInfo.json')['supplemental']['territoryInfo']
    aliases = load(folder, 'aliases.json')['supplemental']['metadata']['alias']['languageAlias']
    likely = load(folder, 'likely.json')['supplemental']['likelySubtags']
    scripts = load(folder, 'scriptMetadata.json')['scriptMetadata']
    english = load(folder, 'cldr_en_langs.json')['main']['en']['localeDisplayNames']['languages']
    europe = european_regions(load(folder, 'containment.json')['supplemental']['territoryContainment'])
    with open(os.path.join(folder, 'wikistats.json'), encoding='utf-8', newline='') as f:
        wikis = {row['prefix']: row for row in csv.DictReader(f)}
    rows = []
    for code in language_codes(folder):
        base = code.split('-')[0]
        full = (likely.get(code) or likely.get(base) or '').split('-')
        script = code.split('-')[1] if code.startswith('zh-') else full[1] if len(full) == 3 else UNKNOWN
        own = UNKNOWN
        names = os.path.join('names', '%s.json' % (code if code.startswith('zh') else base))
        if not os.path.exists(os.path.join(folder, names)):
            names = os.path.join('names', '%s.json' % base)
        if os.path.exists(os.path.join(folder, names)):
            table = next(iter(load(folder, names)['main'].values()))['localeDisplayNames']['languages']
            own = table.get(code) or table.get(base) or UNKNOWN
        rtl = scripts.get(script, {}).get('rtl')
        wiki = wikis.get(WIKI.get(code, code))
        articles = int(wiki['good'] or 0) if wiki else 0
        count = rounded(speakers(territories, code, script))
        row = dict.fromkeys(COLUMNS, '')
        row.update(code=code, name=english.get(code) or english.get(base) or UNKNOWN, own_name=own, script=script,
                   direction={'YES': 'rtl', 'NO': 'ltr'}.get(rtl, UNKNOWN),
                   europe='yes' if code in EUROPE_TOO or full[-1] in europe else 'no',
                   speakers=count, speakers_source='CLDR 49 territoryInfo' if count != UNKNOWN else UNKNOWN,
                   word_source='none', looked_at=looked_at, letters=' '.join(letters(folder, code)) or UNKNOWN)
        notes = [NOTES[code]] if code in NOTES else []
        if wiki and articles:
            size, date = dump(folder, wiki['si_wikiid'])
            row.update(source_url='https://dumps.wikimedia.org/%s/latest/' % wiki['si_wikiid'], source_mb=size,
                       source_date=date, articles=str(articles))
            if articles >= MIN_ARTICLES and size != UNKNOWN:
                row.update(word_source='wikipedia', license='CC-BY-SA-4.0',
                           license_url='https://dumps.wikimedia.org/legal.html')
            else:
                notes.append('its Wikipedia is too small for a word list')
        engine = '#910' if code == 'vi' else ENGINES.get(script)
        row['tier'] = ENGINE if engine else FULL if row['word_source'] != 'none' else LAYOUT
        row['issue'] = engine or ('#909' if scripts.get(script, {}).get('rtl') == 'YES' and code != 'he' else '')
        if script in SYLLABIC:
            notes.append('syllabic script: no issue yet for how its signs are typed')
        row['note'] = '; '.join(notes)
        row['iso639_3'] = ' '.join(three_letter_codes(aliases, base)) or UNKNOWN
        rows.append(row)
    target = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'sources.tsv')
    with open(target, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\t'.join(COLUMNS) + '\n')
        for row in rows:
            f.write('\t'.join(row[c] for c in COLUMNS) + '\n')
    print('%d languages written to %s' % (len(rows), target))


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
