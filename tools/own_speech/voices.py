"""Many voices (#1221): recordings of many speakers from VoxForge, and the wrong words by kind of speaker.

  python voices.py fetch <en|ru> <folder> <speakers>    downloads one recording session a speaker, writes
                                                        <folder>/list.txt for OwnSpeechBench.kt and <folder>/meta.tsv
  python voices.py count <folder> <result.tsv>          the bench's result by gender, age and accent

VoxForge (http://www.voxforge.org, GPL v3) needs no account. Each session says the speaker's gender, age range and,
in English, accent. The archives are read in memory, never unpacked; nothing of them goes into the repository.
"""
import collections, io, os, random, re, subprocess, sys, tarfile, urllib.request, wave
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from long_check import align, words

BASE = 'http://www.repository.voxforge1.org/downloads/'
INDEX = {'en': BASE + 'SpeechCorpus/Trunk/Audio/Main/16kHz_16bit/', 'ru': BASE + 'Russian/Trunk/Audio/Main/16kHz_16bit/'}
EACH = 4  # sentences a speaker


def get(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'typegrain-test-client/1.0'}), timeout=60) as r:
        return r.read()


def sound_of(data):
    """Any audio file as 16 kHz 16-bit mono samples."""
    return subprocess.run(['ffmpeg', '-v', 'error', '-i', 'pipe:0', '-f', 's16le', '-ac', '1', '-ar', '16000', 'pipe:1'],
                          input=data, capture_output=True, check=True).stdout


def session(data):
    """(what is said about the speaker, [(samples, text)]) of one VoxForge archive."""
    files = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode='r:gz') as tar:
        for m in tar.getmembers():
            if m.isfile() and m.size < 20_000_000:
                files[m.name] = tar.extractfile(m).read()

    def text_of(name):
        found = next((v for k, v in files.items() if k.lower().endswith('etc/' + name)), b'')
        return found.decode('utf-8', 'replace')

    readme = text_of('readme')

    def said(field):
        found = re.search(field + r'\s*:[ \t]*([^\r\n]*)', readme, re.I)
        return found.group(1).strip() if found else ''

    # the Russian sessions say it in Russian
    gender = said('Gender').lower()
    about = dict(gender={'\u043c\u0443\u0436\u0447\u0438\u043d\u0430': 'male', '\u0436\u0435\u043d\u0449\u0438\u043d\u0430': 'female'}.get(gender, gender), age=said('Age Range').lower(), dialect=said('Pronunciation dialect').strip('[]'))
    prompts = {}
    for line in (text_of('prompts-original') or text_of('prompts')).splitlines():
        parts = line.split(None, 1)
        if len(parts) == 2:
            prompts[parts[0].split('/')[-1]] = parts[1]
    sentences = []
    for name in sorted(files):
        stem, kind = os.path.splitext(name.split('/')[-1])
        text = prompts.get(stem, '')
        if kind.lower() not in ('.wav', '.flac') or len(text.split()) < 4:
            continue
        samples = sound_of(files[name])
        if 2 * 16000 * 2 <= len(samples) <= 2 * 16000 * 12:
            sentences.append((samples, text))
        if len(sentences) == EACH:
            break
    return about, sentences


def fetch(language, folder, speakers):
    names = sorted(set(re.findall(r'href="([^"/]+\.tgz)"', get(INDEX[language]).decode('utf-8', 'replace'))))
    by_user = collections.defaultdict(list)
    for n in names:
        by_user[n.split('-')[0].lower()].append(n)
    by_user.pop('anonymous', None)  # many people under one name: not one speaker
    users = sorted(by_user)
    random.Random(1221).shuffle(users)
    os.makedirs(folder, exist_ok=True)
    lines, meta, taken = [], [], collections.Counter()
    # No kind of speaker takes more than its share, so that the rarer ones are still found.
    share = {'en': {'male american': 12, 'male british': 8, 'female american': 12, 'female british': 8}, 'ru': {}}[language]
    got = tried = 0
    def one(user):
        try:
            return session(get(INDEX[language] + random.Random(user).choice(by_user[user])))
        except Exception as e:  # a broken archive: the next speaker
            print('skipped', type(e).__name__, file=sys.stderr)
            return None

    # Four at once: the server is slow, and it is a volunteers' one.
    def in_turn(pool, some):
        for i in range(0, len(some), 4):
            yield from pool.map(one, some[i:i + 4])

    for found in in_turn(ThreadPoolExecutor(4), users[:12 * int(speakers)]):
        if got >= int(speakers):
            break
        tried += 1
        if not found:
            continue
        about, sentences = found
        if len(sentences) < 2 or about['gender'] not in ('male', 'female') or 'youth' in about['age']:
            continue
        kind = f"{about['gender']} {about['dialect'].split()[0].lower() if about['dialect'] else ''}"
        if kind in share and about['age'] == 'adult' and taken[kind] >= share[kind]:
            continue
        # and men, of whom there are many more, take no more than two places in three
        if about['gender'] == 'male' and 3 * sum(n for k, n in taken.items() if k.startswith('male')) >= 2 * int(speakers):
            continue
        taken[kind] += 1
        got += 1
        for i, (samples, text) in enumerate(sentences):
            path = os.path.abspath(os.path.join(folder, f'v{got:03}_{i}.wav'))
            with wave.open(path, 'wb') as w:
                w.setparams((1, 2, 16000, 0, 'NONE', ''))
                w.writeframes(samples)
            lines.append(f'{path}\t{" ".join(text.split())}')
            meta.append(f"{os.path.basename(path)}\t{got}\t{about['gender']}\t{about['age']}\t{about['dialect']}")
    open(os.path.join(folder, 'list.txt'), 'w', encoding='utf-8', newline='\n').write('\n'.join(lines) + '\n')
    open(os.path.join(folder, 'meta.tsv'), 'w', encoding='utf-8', newline='\n').write('\n'.join(meta) + '\n')
    print(language, 'speakers', got, 'sentences', len(lines), 'sessions read', tried, dict(taken))


def count(folder, result):
    meta = [l.split('\t') for l in open(os.path.join(folder, 'meta.tsv'), encoding='utf-8').read().splitlines()]
    rows = open(result, encoding='utf-8').read().splitlines()
    assert len(rows) == len(meta), 'the result is not of this list'
    groups, speakers = collections.defaultdict(lambda: [0, 0, set()]), collections.defaultdict(lambda: [0, 0])
    for (_, speaker, gender, age, dialect), row in zip(meta, rows):
        text, written = (row.split('\t') + [''])[:2]
        right = words(text)
        wrong = len(align(right, words(written)))
        for key in ('all', gender, 'age ' + (age or 'not said'), 'accent ' + (dialect or 'not said')):
            groups[key][0] += wrong
            groups[key][1] += len(right)
            groups[key][2].add(speaker)
        speakers[speaker][0] += wrong
        speakers[speaker][1] += len(right)
    for key, (wrong, total, who) in sorted(groups.items()):
        print(f'{key}\tspeakers {len(who)}\twords {total}\twrong {100 * wrong / total:.1f} %')
    rates = sorted(100 * w / t for w, t in speakers.values())
    print(f'a speaker: middle {rates[len(rates) // 2]:.1f} %, worst {rates[-1]:.1f} %, '
          f'over 30 % wrong: {sum(r > 30 for r in rates)} of {len(rates)}')


if __name__ == '__main__':
    {'fetch': fetch, 'count': count}[sys.argv[1]](*sys.argv[2:])
