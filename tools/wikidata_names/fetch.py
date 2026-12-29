"""Fetches the Wikidata snapshot that tools/make_proper_nouns.py reads (#678, #725, #731): brands, Russian family names, given names and places.

Wikidata's data is CC0 (https://www.wikidata.org/wiki/Wikidata:Licensing). The snapshot is kept small and
pinned in this folder; SNAPSHOT.txt records when it was fetched and the SHA-256 of every query and data
file, so a change shows in review. Re-run only to refresh it on purpose.

Usage (Python 3, standard library only), from the repository root:
  python tools/wikidata_names/fetch.py brands
      Runs brands.rq and brands_ru.rq for each kind of item on their CLASSES line and writes brands.tsv: one item per line,
      "<item>\t<sitelinks>\t<en label>\t<ru label>\t<ru aliases, |-separated>", the items with a label or
      alias that is one word (letters only), by item number.
  python tools/wikidata_names/fetch.py surnames
      Copies tools/make_proper_nouns_out/surname_candidates_ru.txt (written by make_proper_nouns.py) into
      this folder, runs surnames_ru.rq for its words and writes surnames_ru.tsv: the candidates Wikidata
      has as a family name (Q101352), one per line.
  python tools/wikidata_names/fetch.py given
      Runs given_names_ru.rq for each country on its COUNTRIES line, then given_labels_ru.rq for the names
      it found, and writes given_names_ru.tsv (#725):
      "<Russian label>\t<people>", the given names (P735) of the people of those countries with a
      Russian label of one word in Russian letters (not "Јелена", with the Serbian "ј"), and how many
      people of all of them have it (a person of two of them counts twice), most first.

  python tools/wikidata_names/fetch.py places
      Runs places_settlements.rq for each country on its COUNTRIES line (country:least people), places_geo.rq
      for each kind on its CLASSES line (class:least sitelinks) and places_cities.rq for the cities of the
      world (CITY_MIN_POP people or CITY_MIN_LINKS sitelinks), and writes places.tsv (#731): one place per
      line, "<item>\t<kinds, ,-separated>\t<people>\t<sitelinks>\t<ru label>\t<en label>\t<he label>", by
      item number. A kind is "in:<country>" for a town or region of that country, a class or "city".

  python tools/wikidata_names/fetch.py more_brands | family | characters | given_other | organisations
      The names of #725, each query's own comment says what it asks for:
      brands_more.tsv: as brands.tsv, the items that file lacks;
      family_names_ru.tsv: "<Russian label>\\t<people>\\t<most sitelinks of one of them>", most people first;
      characters.tsv: "<item>\\t<sitelinks>\\t<f, m or nothing>\\t<en label>\\t<ru label>", by item number;
      given_names_en.tsv and given_names_he.tsv: as given_names_ru.tsv, in English and Hebrew;
      organisations_il.tsv: as brands.tsv, Israel's organisations with a Russian label or alias of one word.

A failed or cut-off fetch never replaces the snapshot: the run stops, writing nothing, when a class of
brands returns no item or when the new file would keep less than KEEP of the rows the old one had (for
surnames, of the old rows that are still candidates). Each file is written whole to a temporary file
and then renamed over the old one.

The answers are read as data only: every value is checked to be plain text of the expected shape, and
nothing in them is run. The User-Agent names the tool and the public repository, as Wikimedia asks
(https://meta.wikimedia.org/wiki/User-Agent_policy).
"""
import datetime
import hashlib
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
# Where make_proper_nouns.py writes the surname candidates, outside the pinned folder.
CANDIDATES = os.path.join(HERE, os.pardir, 'make_proper_nouns_out', 'surname_candidates_ru.txt')
# The least share of the old file's rows a new fetch must keep: less means a failed or cut-off answer.
KEEP = 0.9
ENDPOINT = 'https://query.wikidata.org/sparql'
USER_AGENT = 'TypegrainNamesTool/1.0 (https://github.com/TypeGrain-SW/SmartAIKeyboard)'
TIMEOUT = 300
RETRIES = 3
# The candidates are sent this many at a time: a query with all of them is too long.
BATCH = 200
ITEM = re.compile(r'^http://www\.wikidata\.org/entity/(Q\d+)$')
ONE_WORD = re.compile(r'^[^\W\d_]+$')
# A given name's Russian label: one word in Russian letters, as make_proper_nouns.py's RUSSIAN_NAME.
RUSSIAN_NAME = re.compile(r'^[А-ЯЁ][а-яё]+$')
# What a label or alias may hold: letters, digits, spaces and common punctuation, no tabs or newlines.
TEXT = re.compile(r'^[^\t\r\n\x00-\x1f]{1,200}$')


def query(text):
    """The bindings of one SPARQL query, retried on a server error."""
    body = urllib.parse.urlencode({'query': text, 'format': 'json'}).encode()
    for attempt in range(RETRIES):
        req = urllib.request.Request(ENDPOINT, data=body, headers={
            'User-Agent': USER_AGENT, 'Accept': 'application/sparql-results+json'})
        try:
            with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
                return json.loads(r.read().decode('utf-8'))['results']['bindings']
        except urllib.error.HTTPError as e:
            # A server error or too many requests: wait and try again.
            if (e.code < 500 and e.code != 429) or attempt == RETRIES - 1:
                raise
        except ValueError:
            # An answer cut off at the server's time limit.
            if attempt == RETRIES - 1:
                raise
        time.sleep(30 * (attempt + 1))


def value(binding, name):
    """A text value of [binding], or "" when absent; anything not plain text stops the run."""
    v = binding.get(name, {}).get('value', '')
    if v and not TEXT.match(v):
        sys.exit('unexpected %s value: %r' % (name, v[:80]))
    return v


def read(name):
    with open(os.path.join(HERE, name), encoding='utf-8') as f:
        return f.read()


def sha256(name):
    with open(os.path.join(HERE, name), 'rb') as f:
        return hashlib.sha256(f.read()).hexdigest()


def write(name, lines):
    """Writes [lines] to [name] whole: to a temporary file first, then renamed over the old one."""
    path = os.path.join(HERE, name)
    with open(path + '.tmp', 'w', encoding='utf-8', newline='\n') as f:
        for line in lines:
            f.write(line + '\n')
    os.replace(path + '.tmp', path)


def old_rows(name):
    """The data rows of the pinned [name], or [] when there is none."""
    path = os.path.join(HERE, name)
    if not os.path.isfile(path):
        return []
    with open(path, encoding='utf-8') as f:
        return [l.rstrip('\r\n') for l in f if l.strip() and not l.startswith('#')]


def check_kept(name, new, old):
    """Stops the run when [new] keeps less than KEEP of [old] rows: the answer failed or was cut off."""
    if old and new < KEEP * old:
        sys.exit('%s: %d rows where it had %d; stopping, the snapshot is unchanged' % (name, new, old))


def record(kind, files):
    """Updates SNAPSHOT.txt: the date [kind] was fetched and the hashes of [files]."""
    path = os.path.join(HERE, 'SNAPSHOT.txt')
    kept = []
    if os.path.isfile(path):
        with open(path, encoding='utf-8') as f:
            kept = [l.rstrip('\n') for l in f if l.strip() and not l.startswith('#') and l.split('\t', 1)[0] not in files]
    today = datetime.date.today().isoformat()
    lines = ['# The pinned Wikidata snapshot (#678): file, SHA-256, date fetched. Written by fetch.py.']
    lines += sorted(kept + ['%s\t%s\t%s' % (f, sha256(f), today) for f in files])
    write('SNAPSHOT.txt', lines)


BRAND_QUERIES = ('brands.rq', 'brands_ru.rq')
MORE_BRAND_QUERIES = ('brands_more.rq',)


def brands(queries=BRAND_QUERIES, out='brands.tsv', known=()):
    """Writes [out] from [queries]: the items not in [known], whose classes may have a least of sitelinks ("Q7889:70")."""
    items = {}
    for name in queries:
        template = read(name)
        for cls in re.search(r'^# CLASSES: (.+)$', template, re.M).group(1).split():
            cls, _, least = cls.partition(':')
            if not re.match(r'^Q\d+$', cls) or least and not least.isdigit():
                sys.exit('unexpected class: %r' % cls)
            print('querying %s for %s' % (name, cls), file=sys.stderr)  # progress: one class takes up to a minute
            bindings = query(template.replace('%CLASS%', cls).replace('%MIN_LINKS%', least))
            if not bindings:
                sys.exit('%s returned no item for %s; stopping, the snapshot is unchanged' % (name, cls))
            for b in bindings:
                m = ITEM.match(b['item']['value'])
                if not m:
                    sys.exit('unexpected item: %r' % b['item']['value'][:80])
                links = value(b, 'links')
                if not links.isdigit():
                    sys.exit('unexpected sitelinks: %r' % links)
                item = items.setdefault(m.group(1), {'links': links, 'en': '', 'ru': '', 'aliases': set()})
                item['en'] = item['en'] or value(b, 'en')
                item['ru'] = item['ru'] or value(b, 'ru')
                alias = value(b, 'alias')
                if alias and '|' not in alias:
                    item['aliases'].add(alias)
            time.sleep(2)
    rows = []
    for q in sorted(items, key=lambda q: int(q[1:])):
        it = items[q]
        if q in known:
            continue
        if any(ONE_WORD.match(w) for w in [it['en'], it['ru']] + sorted(it['aliases'])):
            rows.append('\t'.join([q, it['links'], it['en'], it['ru'], '|'.join(sorted(it['aliases']))]))
    check_kept(out, len(rows), len(old_rows(out)))
    write(out, rows)
    record('brands', list(queries) + [out])
    print('%s: %d items of %d' % (out, len(rows), len(items)))


def more_brands():
    brands(MORE_BRAND_QUERIES, 'brands_more.tsv', {row.split('\t', 1)[0] for row in old_rows('brands.tsv')})


GIVEN_QUERIES = ('given_names_ru.rq', 'given_labels_ru.rq')
# The people a given name needs in one country to be counted there; make_proper_nouns.py sets its own,
# higher limit on the sum of the countries (GIVEN_MIN_PEOPLE).
GIVEN_MIN_PEOPLE = 10


def given():
    template = read(GIVEN_QUERIES[0])
    people = {}  # item -> the people of all the countries
    for country in re.search(r'^# COUNTRIES: (.+)$', template, re.M).group(1).split():
        if not re.match(r'^Q\d+$', country):
            sys.exit('unexpected country: %r' % country)
        print('querying %s for %s' % (GIVEN_QUERIES[0], country), file=sys.stderr)  # progress: one country takes up to a minute
        bindings = query(template.replace('%COUNTRY%', country).replace('%MIN_PEOPLE%', str(GIVEN_MIN_PEOPLE)))
        if not bindings:
            sys.exit('%s returned no name for %s; stopping, the snapshot is unchanged' % (GIVEN_QUERIES[0], country))
        for b in bindings:
            m, count = ITEM.match(b['name']['value']), value(b, 'people')
            if not m or not count.isdigit():
                sys.exit('unexpected name or count: %r %r' % (b['name']['value'][:80], count))
            people[m.group(1)] = people.get(m.group(1), 0) + int(count)
        time.sleep(2)
    labels = read(GIVEN_QUERIES[1])
    by_label = {}  # Russian label -> the people of all its items
    items = sorted(people, key=lambda q: int(q[1:]))
    for i in range(0, len(items), BATCH):
        values = ' '.join('wd:%s' % q for q in items[i:i + BATCH])
        for b in query(labels.replace('%VALUES%', values)):
            m, label = ITEM.match(b['name']['value']), value(b, 'label')
            if m and RUSSIAN_NAME.match(label):
                by_label[label] = by_label.get(label, 0) + people.get(m.group(1), 0)
        time.sleep(2)
    rows = ['%s\t%d' % (label, n) for label, n in sorted(by_label.items(), key=lambda x: (-x[1], x[0]))]
    check_kept('given_names_ru.tsv', len(rows), len(old_rows('given_names_ru.tsv')))
    write('given_names_ru.tsv', rows)
    record('given', list(GIVEN_QUERIES) + ['given_names_ru.tsv'])
    print('given_names_ru.tsv: %d names of %d items' % (len(rows), len(items)))


def labels_of(items, lang):
    """[(item, its label in [lang])] of [items] (given_labels_ru.rq, asked for that language)."""
    template = read('given_labels_ru.rq').replace('"ru"', '"%s"' % lang)
    out, items = [], sorted(items, key=lambda q: int(q[1:]))
    for i in range(0, len(items), BATCH):
        for b in query(template.replace('%VALUES%', ' '.join('wd:%s' % q for q in items[i:i + BATCH]))):
            m = ITEM.match(b['name']['value'])
            if m:
                out.append((m.group(1), value(b, 'label')))
        time.sleep(1)
    return out


# A family name is written down when this many people of all the countries have it, or one of them has this many
# sitelinks; make_proper_nouns.py sets its own limits (FAMILY_MIN_PEOPLE, FAMILY_MIN_TOP).
FAMILY_MIN_PEOPLE = 20
FAMILY_MIN_TOP = 100


def family():
    template = read('family_names_ru.rq').replace('%MIN_PEOPLE%', '5').replace('%MIN_TOP%', str(FAMILY_MIN_TOP))
    people, top = {}, {}
    for country in re.search(r'^# COUNTRIES: (.+)$', template, re.M).group(1).split():
        if not re.match(r'^Q\d+$', country):
            sys.exit('unexpected country: %r' % country)
        print('querying family_names_ru.rq for %s' % country, file=sys.stderr)
        bindings = query(template.replace('%COUNTRY%', country))
        if not bindings:
            sys.exit('family_names_ru.rq returned no name for %s; stopping, the snapshot is unchanged' % country)
        for b in bindings:
            m, count, links = ITEM.match(b['name']['value']), value(b, 'people'), value(b, 'top')
            if not m or not count.isdigit() or not links.isdigit():
                sys.exit('unexpected name or count: %r %r' % (b['name']['value'][:80], count))
            people[m.group(1)] = people.get(m.group(1), 0) + int(count)
            top[m.group(1)] = max(top.get(m.group(1), 0), int(links))
        time.sleep(2)
    by_label = {}
    for q, label in labels_of([q for q in people if people[q] >= FAMILY_MIN_PEOPLE or top[q] >= FAMILY_MIN_TOP], 'ru'):
        if RUSSIAN_NAME.match(label):
            n, t = by_label.get(label, (0, 0))
            by_label[label] = (n + people[q], max(t, top[q]))
    rows = ['%s\t%d\t%d' % (label, n, t) for label, (n, t) in sorted(by_label.items(), key=lambda x: (-x[1][0], x[0]))]
    check_kept('family_names_ru.tsv', len(rows), len(old_rows('family_names_ru.tsv')))
    write('family_names_ru.tsv', rows)
    record('family', ['family_names_ru.rq', 'family_names_ru.tsv'])
    print('family_names_ru.tsv: %d names' % len(rows))


# The label of a given name in a language of given_names_other.rq: one word in its letters.
OTHER_NAME = {'en': re.compile(r'^[A-Z][a-z]+$'), 'he': re.compile(r'^[\u05d0-\u05ea]+$')}


def given_other():
    template = read('given_names_other.rq')
    people = {}  # language -> {item: people}
    for entry in re.search(r'^# COUNTRIES: (.+)$', template, re.M).group(1).split():
        lang, country, least = entry.split(':')
        if lang not in OTHER_NAME or not re.match(r'^Q\d+$', country) or not least.isdigit():
            sys.exit('unexpected country: %r' % entry)
        print('querying given_names_other.rq for %s' % entry, file=sys.stderr)  # the USA take about two minutes
        bindings = query(template.replace('%COUNTRY%', country).replace('%MIN_PEOPLE%', least))
        if not bindings:
            sys.exit('given_names_other.rq returned no name for %s; stopping, the snapshot is unchanged' % entry)
        for b in bindings:
            m, count = ITEM.match(b['name']['value']), value(b, 'people')
            if not m or not count.isdigit():
                sys.exit('unexpected name or count: %r %r' % (b['name']['value'][:80], count))
            counts = people.setdefault(lang, {})
            counts[m.group(1)] = counts.get(m.group(1), 0) + int(count)
        time.sleep(2)
    files = ['given_names_other.rq']
    for lang, counts in people.items():
        by_label = {}
        for q, label in labels_of(counts, lang):
            if OTHER_NAME[lang].match(label):
                by_label[label] = by_label.get(label, 0) + counts[q]
        out = 'given_names_%s.tsv' % lang
        rows = ['%s\t%d' % (label, n) for label, n in sorted(by_label.items(), key=lambda x: (-x[1], x[0]))]
        check_kept(out, len(rows), len(old_rows(out)))
        write(out, rows)
        files.append(out)
        print('%s: %d names' % (out, len(rows)))
    record('given_other', files)


CHARACTER_MIN_LINKS = 30


def characters():
    template = read('characters.rq').replace('%MIN_LINKS%', str(CHARACTER_MIN_LINKS))
    items = {}
    for cls in re.search(r'^# CLASSES: (.+)$', template, re.M).group(1).split():
        if not re.match(r'^Q\d+$', cls):
            sys.exit('unexpected class: %r' % cls)
        print('querying characters.rq for %s' % cls, file=sys.stderr)
        bindings = query(template.replace('%CLASS%', cls))
        if not bindings:
            sys.exit('characters.rq returned no item for %s; stopping, the snapshot is unchanged' % cls)
        for b in bindings:
            m, links, sex = ITEM.match(b['item']['value']), value(b, 'links'), value(b, 'sex')
            if not m or not links.isdigit() or sex not in ('f', 'm', ''):
                sys.exit('unexpected item, sitelinks or sex: %r' % b['item']['value'][:80])
            old = items.setdefault(m.group(1), [links, sex, value(b, 'en'), value(b, 'ru')])
            if old[1] != sex:
                old[1] = ''  # two of them: not told
        time.sleep(2)
    rows = ['\t'.join([q] + it) for q, it in sorted(items.items(), key=lambda x: int(x[0][1:])) if it[2] or it[3]]
    check_kept('characters.tsv', len(rows), len(old_rows('characters.tsv')))
    write('characters.tsv', rows)
    record('characters', ['characters.rq', 'characters.tsv'])
    print('characters.tsv: %d characters' % len(rows))


def organisations():
    items = {}
    for b in query(read('organisations_il.rq')):
        m, links = ITEM.match(b['item']['value']), value(b, 'links')
        if not m or not links.isdigit():
            sys.exit('unexpected item or sitelinks: %r' % b['item']['value'][:80])
        item = items.setdefault(m.group(1), [links, value(b, 'en'), value(b, 'ru'), set()])
        alias = value(b, 'alias')
        if alias and '|' not in alias:
            item[3].add(alias)
    rows = ['\t'.join([q, it[0], it[1], it[2], '|'.join(sorted(it[3]))]) for q, it in sorted(items.items(), key=lambda x: int(x[0][1:]))
            if any(ONE_WORD.match(w) for w in [it[2]] + sorted(it[3]))]
    if not rows:
        sys.exit('organisations_il.rq returned nothing; stopping, the snapshot is unchanged')
    check_kept('organisations_il.tsv', len(rows), len(old_rows('organisations_il.tsv')))
    write('organisations_il.tsv', rows)
    record('organisations', ['organisations_il.rq', 'organisations_il.tsv'])
    print('organisations_il.tsv: %d organisations' % len(rows))


PLACE_QUERIES = ('places_settlements.rq', 'places_geo.rq', 'places_cities.rq')
# The cities of the world places_cities.rq takes: this many people, or this many Wikipedia articles.
CITY_MIN_POP = 1000000
CITY_MIN_LINKS = 150
NUMBER = re.compile(r'^\d+(\.\d+)?$')


def places():
    items = {}  # item -> {'kinds', 'pop', 'links', 'ru', 'en', 'he'}

    def take(bindings, kind):
        for b in bindings:
            m = ITEM.match(b['item']['value'])
            links, pop = value(b, 'links'), value(b, 'pop') or '0'
            if not m or not links.isdigit() or not NUMBER.match(pop):
                sys.exit('unexpected item, sitelinks or population: %r %r %r' % (b['item']['value'][:80], links, pop))
            item = items.setdefault(m.group(1), {'kinds': set(), 'pop': 0, 'links': 0, 'ru': '', 'en': '', 'he': ''})
            item['kinds'].add(kind)
            item['pop'] = max(item['pop'], int(float(pop)))
            item['links'] = max(item['links'], int(links))
            for lang in ('ru', 'en', 'he'):
                item[lang] = item[lang] or value(b, lang)

    def run(name, kind, text):
        print('querying %s for %s' % (name, kind), file=sys.stderr)  # progress: one query takes up to a few minutes
        bindings = query(text)
        if not bindings:
            sys.exit('%s returned no place for %s; stopping, the snapshot is unchanged' % (name, kind))
        take(bindings, kind)
        time.sleep(2)

    template = read(PLACE_QUERIES[0])
    for pair in re.search(r'^# COUNTRIES: (.+)$', template, re.M).group(1).split():
        country, _, least = pair.partition(':')
        if not re.match(r'^Q\d+$', country) or not least.isdigit():
            sys.exit('unexpected country: %r' % pair)
        run(PLACE_QUERIES[0], 'in:' + country, template.replace('%COUNTRY%', country).replace('%MIN_POP%', least))
    template = read(PLACE_QUERIES[1])
    for pair in re.search(r'^# CLASSES: (.+)$', template, re.M).group(1).split():
        cls, _, least = pair.partition(':')
        if not re.match(r'^Q\d+$', cls) or not least.isdigit():
            sys.exit('unexpected class: %r' % pair)
        run(PLACE_QUERIES[1], cls, template.replace('%CLASS%', cls).replace('%MIN_LINKS%', least))
    run(PLACE_QUERIES[2], 'city', read(PLACE_QUERIES[2]).replace('%MIN_POP%', str(CITY_MIN_POP))
        .replace('%MIN_LINKS%', str(CITY_MIN_LINKS)))
    rows = ['\t'.join([q, ','.join(sorted(it['kinds'])), str(it['pop']), str(it['links']), it['ru'], it['en'], it['he']])
            for q, it in sorted(items.items(), key=lambda x: int(x[0][1:]))]
    check_kept('places.tsv', len(rows), len(old_rows('places.tsv')))
    write('places.tsv', rows)
    record('places', list(PLACE_QUERIES) + ['places.tsv'])
    print('places.tsv: %d places' % len(rows))


def surnames():
    if not os.path.isfile(CANDIDATES):
        sys.exit('%s is missing: run tools/make_proper_nouns.py ru first' % os.path.normpath(CANDIDATES))
    with open(CANDIDATES, encoding='utf-8') as f:
        text = f.read().replace('\r\n', '\n')
    candidates = [w for w in text.split('\n') if w and not w.startswith('#')]
    template = read('surnames_ru.rq')
    found = set()
    for i in range(0, len(candidates), BATCH):
        values = ' '.join('"%s"@ru' % w for w in candidates[i:i + BATCH] if ONE_WORD.match(w))
        for b in query(template.replace('%VALUES%', values)):
            label = value(b, 'label')
            if ONE_WORD.match(label):
                found.add(label)
        time.sleep(2)
    still = set(candidates)
    check_kept('surnames_ru.tsv', len(found), len([w for w in old_rows('surnames_ru.tsv') if w in still]))
    write('surname_candidates_ru.txt', text.rstrip('\n').split('\n'))
    write('surnames_ru.tsv', sorted(found))
    record('surnames', ['surnames_ru.rq', 'surname_candidates_ru.txt', 'surnames_ru.tsv'])
    print('surnames_ru.tsv: %d of %d candidates' % (len(found), len(candidates)))


COMMANDS = {'brands': brands, 'more_brands': more_brands, 'surnames': surnames, 'given': given, 'given_other': given_other,
            'family': family, 'characters': characters, 'organisations': organisations, 'places': places}

if __name__ == '__main__':
    if len(sys.argv) != 2 or sys.argv[1] not in COMMANDS:
        sys.exit(__doc__)
    COMMANDS[sys.argv[1]]()
