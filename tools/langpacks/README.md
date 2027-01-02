# Word sources of the languages (#926, part of #476)

| File | What it is |
|---|---|
| `sources.tsv` | One row per language: codes, names, script, speakers, word source, licence, tier, letters |
| `make_sources_table.py` | Builds that table from the downloads listed below |
| `make_words.py` | Turns one source file into `<lang>.txt` (`word<TAB>count`) and its licence note |
| `test_make_words.py` | Tests of the tools and of the table: `python3 tools/langpacks/test_make_words.py` |
| `read_text.py` | Turns a Wikipedia dump or a Tatoeba file into plain sentences, and holds a part of Tatoeba out |
| `pack_words.py` | Chooses the words, names and abbreviations of a language pack from those sentences |
| `test_pack_words.py` | Tests of these two, each rule on a small made-up text |
| `make_pack.py` | **The one command:** builds a language's pack from the downloads |
| `pack_pairs.py` | Its word pairs |
| `test_pack.py` | Tests of these two, with a whole pack built twice from a made-up Wikipedia and Tatoeba |
| `eval/PackEval.kt` | Types held-out sentences on a pack with the app's own engine |

Word lists and downloads are never committed here.

## The table

- **Languages:** Android's own list (`locale_config.xml`) and the AOSP keyboard's (`method.xml`), 227 rows. Portuguese
  and Chinese have two rows each. Being on Android's list is taken as having a written standard; it was not checked
  language by language.
- **speakers:** people who use the language, first or second, from CLDR 49 (population x percent, two digits). They are
  estimates, and higher than counts of native speakers.
- **europe:** the likely country of the language is in the UN region Europe; English and both Portuguese rows too.
  Turkish, Georgian, Armenian and Azerbaijani are outside it by that rule.
- **tier:** `correction + suggestions` has a source; `layout only` has none; `needs its own engine` is #910 to #915,
  with or without a source. A Wikipedia of fewer than 1,000 articles counts as no source.
- **letters:** the main exemplar letters of CLDR. Letters of loan words (German "Café") are not among them:
  `--extra-letters` keeps them.
  U+02BC and U+02BB are letters where the row has them; only Ukrainian is written with the plain apostrophe.
- **iso639_3:** the three-letter codes of the language, from CLDR's aliases: a Tatoeba file is filtered by them.
- **unknown** means that no primary source gave the value.

The names, letters and speakers are from Unicode CLDR, under the Unicode License v3 (`CLDR-LICENSE.txt`).

## The sources, looked at on 2026-12-28

The app is closed or paid, so NC, ND and unclear terms are out.

| Source | What is stated, and where | Used |
|---|---|---|
| Wikipedia dumps | Text is GFDL and CC BY-SA 4.0, "including commercial purposes" ([legal](https://dumps.wikimedia.org/legal.html)). New dumps every month | **Yes**, for every row with a source |
| Wiktionary dumps | The same page and licence. A dictionary has no running text to count | Later, for word forms |
| Tatoeba | Sentences CC BY 2.0 FR, some CC0 ([downloads](https://tatoeba.org/en/downloads)) | The tool reads it. Too small for a list of its own in most languages |
| FrequencyWords (OpenSubtitles 2018) | Its [README](https://github.com/hermitdave/FrequencyWords): "CC-by-sa-4.0 for content". The [OPUS page](https://opus.nlpl.eu/legacy/OpenSubtitles-v2018.php) of the text names no licence; it asks for a link to opensubtitles.org and a citation. The disclaimer of opensubtitles.org could not be read (HTTP 401) | The tool reads it. Not chosen for new languages: **the right to the text below it is unclear** |
| wordfreq | Data CC BY-SA 4.0 ([NOTICE](https://github.com/rspeer/wordfreq/blob/master/NOTICE.md)), a snapshot of about 2021. Its [AGENTS.md](https://github.com/rspeer/wordfreq/blob/master/AGENTS.md) forbids any use by AI agents | No. It also holds OpenSubtitles data |
| FineWeb-2 | ODC-By 1.0, "also subject to CommonCrawl's Terms of Use" ([card](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2)). Those [terms](https://commoncrawl.org/terms-of-use) give a "non-sublicensable" licence, leave the rights of third parties to the user and advise a lawyer before commercial use | Not without a decision |
| Leipzig Corpora | The [terms page](https://wortschatz.uni-leipzig.de/en/usage) is behind a bot check and was **not read**. A search engine's text of it says CC BY-NC, private and scientific use | No |
| Hunspell / LibreOffice | A licence per language, see below. No counts | No; perhaps a filter while building |
| Universal Dependencies | A licence per treebank ([list](https://universaldependencies.org/)): most are CC BY-SA 4.0, about 70 are NC. Small, hand-checked texts | No, too small |
| CLDR | Unicode License v3 ([file](https://github.com/unicode-org/cldr/blob/main/LICENSE)) | Yes: letters, names, speakers. No words |

**What CC BY-SA 4.0 asks of us:** name Wikipedia and its contributors, link the licence, say that we changed the list,
and share our changed list under the same licence, so others may copy the list. That is the reading used for the
lists the app has now, too; it covers the list, not the app's code. `make_words.py` writes the note.

**LibreOffice dictionaries**, the licence names found in the files of each folder of
[LibreOffice/dictionaries](https://github.com/LibreOffice/dictionaries). A search by a script, not a legal reading; a folder
often offers a choice, or holds hyphenation and spelling under different ones. Read the folder before using it.

| Names found | Folders |
|---|---|
| MPL | fr_FR, ta_IN |
| MPL, LGPL, GPL | an_ES, ar, bs_BA, da_DK, el_GR, es, hr_HR, hu_HU, kmr_Latn, pt_BR, ro, ru_RU, sk_SK, sr, tr_TR, uk_UA; with more: en, pl_PL, pt_PT |
| LGPL, GPL | cs_CZ, de, eo, et_EE, gd_GB, gl, it_IT, lv_LV, sl_SI; with more: af_ZA, ca, id |
| LGPL | br_FR, lo_LA, ne_NP, sv_SE, sw_TZ, th_TH; with Creative Commons: be_BY |
| GPL | as_IN, bg_BG, bn_BD, gu_IN, gug, he_IL, hi_IN, kn_IN, ko_KR, mr_IN, oc_FR, si_LK, sq_AL, te_IN, vi; with Creative Commons: no |
| Creative Commons | ckb, is; with BSD: nl_NL |
| Apache, MIT or BSD | fa_IR, lij_IT, lt_LT |
| None (unknown) | bo, mn_MN, or_IN, sa_IN, zu_ZA |

## Making a list

    python -I tools/langpacks/make_words.py --lang uk --source wikipedia --out <folder> ukwiki-...-multistream.xml.bz2

One processor core reads about 30 to 40 MB of a packed dump a minute, so the 8 GB of German take hours. Dumps of large
Wikipedias are also offered in numbered parts, and `--partial` accepts the start of a file; without it a
dump that stops before its end is refused, and so is a file of another language. The tool does not take
out typing slips, rude words or names, and makes no word pairs: a language pack is made with the tools below.

## The words of a language pack (#989)

The words come from Wikipedia and Tatoeba together: Wikipedia is large and formal, Tatoeba small and close to how
people write to each other. `read_text.py` turns both into sentences:

    python -I tools/langpacks/read_text.py --lang es --source tatoeba --out <folder> spa_sentences.tsv.bz2
    python -I tools/langpacks/read_text.py --lang es --source wikipedia --out <folder> --common <folder>/tatoeba.train.txt eswiki-...bz2

- **Held out:** a hash of a Tatoeba sentence's words puts it into one of three parts: 90% are counted, 5% choose the
  weights, 5% are only reported on. The same sentence is always in the same part, so none is both counted and measured.
- **Wikipedia:** running text only. Lists, captions, titles in italics and sentences in other languages are left out, the
  same sentence counts once, and of the sentences with the same four words at their start or behind the first two only
  the first 1,000 count (bots wrote an article for every village).

`pack_words.py` mixes and cleans them. It is a module without a command of its own: `make_pack.py`
(below) runs it and writes the files. Its head lists the rules: rare words, single letters, codes, words of other
languages, words without their accents, slips of the finger, glued words and names of few articles. What each rule left
out goes to `dropped.tsv` with the reason. Three rules came with the second wave of languages:

- **Elided words** (`ELIDED`, French, Italian and Portuguese): "s'est" stays one word, and "s" becomes a word, too, but one
  without pairs. The app ends a word at the apostrophe; without "s" it joined "il s'est" to "ils'est". With pairs ("avec l"
  from "avec l'ami") it read a left-out apostrophe as a left-out space: "lami" became "l ami". The numbers are below.
  The French, Italian and Catalan manifests list the parts (rule `elidedParts`, format 8, #1051): the app then corrects what stands behind
  one ("l'hommr").
- **A word another language has as well** ("lire", French "to read" and the money of Italy) is not foreign when it is
  written small and mostly stands between words of the language.
- **Another ending** (Polish "realista", "realistą"): a word that differs only in the hook of its last letter is a form of
  its own, unless it is 110 times rarer.

And these with the third (Romanian, Dutch, Czech, Greek, Hungarian, Swedish):

- **Letters:** the old Romanian "ş" and "ţ" are read as "ș" and "ț", the micro sign as the Greek "μ". Dutch has "è", "ê", "ç"
  and others of its loan words too (`MORE_LETTERS`): "scène", "enquête". The Greek pack says that "ς" is the "σ" at the end
  of a word (`RULES` in `make_pack.py`), so "λογοσ" is one slip less from "λόγος".
- **A word that differs from a commoner one only by an accent** is dropped only when the letter with the accent has no key on
  the usual layout. The Swedish "å", "ä" and "ö" have keys: "far" and "får" are two words, and only four words lost their accent.
- **A loan word that is a title as well** ("studio") stays when it is written small half the time and stands among words of
  the language two times in three, or small in three of ten and among them nine times in ten (`AT_HOME`).
- **Words of their own** (`OWN_WORDS`): some real words look like a slip or like a word without its accents: Dutch "kokken"
  (cooks) beside "koken", Hungarian "torok" (throat) beside "török". Read by hand from the commonest dropped words.
- **The stock names of Tatoeba** (`STOCK_NAMES`): "Yanni" and "Ziri" stand nearly always at the start of a sentence, where a capital
  says nothing, so they were common words in small letters (Basque "laylak" was the 110th). The listed ones count by Wikipedia alone
  and have their capital. Belarusian, Czech, Danish, Finnish, Polish, Romanian, Slovak, Serbian and Ukrainian have a few, too, behind
  the 1,000th word; they can be listed when those packs are built the next time.

And these with the fourth (Catalan, Belarusian, Slovenian, Lithuanian, Latvian, Estonian, Macedonian):

- **A small Wikipedia** (below 25 million words read, `SMALL_WIKI`): a word needs to stand there 6 times on 3 pages, not 12 times on 5. Slips put
  right, before and after: Estonian 83.4% and 84.0%, then 84.9% and 85.2%; Belarusian 83.2% and 83.1%, then 84.1% and 84.3%; Lithuanian 87.2% and 88.3%, then 87.6% and 89.0%.
- **The Latvian macron** at the end of a word makes another form ("kopuma", "kopumā"), like the Polish hook.
- **The Catalan "·"** belongs to the word ("col·legi"), and the parts before an apostrophe are words as in French. Only Catalan also has some pairs
  with these parts (`PARTS_WITH_PAIRS`): "a l'" where "al" is a word, too. Without them "a l'escola" became "al'escola"; with them 1.6% of the right words change, not 2.6%.
- **The Belarusian "ё"** is behind the long press of "е" and always written, so "сення" for "сёння" is dropped like a word without its accent:
  63% of the words typed with "е" come back, 20% without the rule.
- **Turkish, typed without its letters** (`PLAIN_TYPED` in `make_pack.py`): "ç", "ğ", "ı", "ö", "ş" and "ü" have keys, but many write "cok" and "icin" all the same,
  and so do some of the sentences of Tatoeba. Such a word is dropped beside a far commoner one with the letters. Real words among them ("sac", "sure") are in `OWN_WORDS`;
  a rude word stays, so that the app leaves it as typed.
- **The English capital** of the Turkish i: "Ilk" for "İlk" is read as "ılk" and dropped like a word without its accent. Names of other languages keep theirs ("Intel").

And these with the fifth (Azerbaijani, Albanian, Bosnian, Galician, Basque):

- **Azerbaijani and Albanian** are often typed without their letters, too, so they are in `PLAIN_TYPED`. The plain letter of "ə" is "e" (`PLAIN_OF`).
- **Albanian texts** themselves often lack the dots of "ë": the Wikipedia has one "eshte" for 26 "është". Inside a word a tenth as common is enough to drop it (`PLAIN_INSIDE`).
  At the end "e" makes another form of a noun ("vajzë", "vajze"), and the last two letters go by the usual measure, since "nisen" and "nisën" are
  two forms of a verb. Words read by hand that are none ("nje", "shume", `PLAIN_SLIPS`) go wherever the letter is.
- **Galician** has pairs like "acabara" and "acabará", both real: the commonest are in `OWN_WORDS`.
- **Rude words:** the Azerbaijani list is written in English letters ("sh" for "ş", `TRANSCRIBED`), and each reading that is a word of the pack counts. Bosnian has no list and takes the Croatian one (`LIST_OF`).
- **"Tomun" and "Tom-un":** beside the joined form of a name that is 3 times commoner the one with a hyphen goes (`JOINED_RATIO`), in any language; one of the two always stays.

And these with its second half (Irish, Armenian, Icelandic, Welsh, Georgian):

- **Armenian "և"** (and) is one sign, which CLDR does not list as a letter. Without it (`MORE_LETTERS`) the commonest word was in no list, nor "նաև" or "բարև".
- **The Armenian question mark** stands inside the word: "ի՞նչ" (what?). With `wordMarks` such a word is one and stays as typed. In 250 questions of Tatoeba 108 right words
  changed without the rule ("Որտե՞ղ" became "Որտեղ՞ղ"), and 1 with it. The layout has "՞", "՛", "՜" and the full stop "։" behind long presses.
- **Georgian sentences** have few of the 200 commonest words, since a word has so many forms: 0.05 is enough there, not 0.2 (`MIN_COMMON_OF` in `read_text.py`). That reads 23 million
  words, not 8, and 5.7% of the words of the test sentences are unknown, not 7.2%. For Azerbaijani 0.1 read more, too, but the pack was no better (87 right words changed, not 81).
- **Icelandic compounds** are one word ("gluggasæti"), so it has `compoundJoints`: 41 right words changed with the rule, 54 without.
- **Welsh** changes the first letter of a word behind many others ("cath", "gath", "chath"): the rude words are marked in these forms, too (`RUDE_STARTS`).
- **No list of rude words** was found for Irish and Georgian: LDNOOBW and its V2, censor-text, profanity.csv and cuss have none. Their packs mark no word, and their credits say so.
  The Armenian list is a translation by a machine: after a reading only 5 of its words that the pack has are rude, so much is missing there.

Names keep their capitals for `names.tsv`; common abbreviations ("ONU") go into `abbrev.tsv`.

**The weight of Tatoeba is 0.7**, chosen on the tuning part. Share of its words that the list has, and the cost of a word
(bits, the lower the better) with Spanish's 150,000 words at most:

| Weight | 50,000 words | 100,000 words | Bits |
|---|---|---|---|
| 0 (Wikipedia alone) | 93.55% | 96.53% | 12.13 |
| 0.1 | 96.28% | 98.24% | 11.37 |
| 0.3 | 97.11% | 98.48% | 10.98 |
| 0.5 | 97.43% | 98.48% | 10.79 |
| **0.7** | 97.58% | 98.48% | 10.69 |
| 0.85 | 97.60% | 98.48% | 10.65 |
| 1 (Tatoeba alone) | 97.60% | 98.43% | 10.71 |

(Measured before the cleaning rules had their last values.) Above 0.7 little is won, and the tuning part is itself Tatoeba,
so it flatters Tatoeba. Ukrainian gives the same picture: 11.20 bits at 0.5, 11.00 at 0.7, 10.86 at 0.95.

## Building a pack (#989)

    python -I tools/langpacks/make_pack.py --lang es --downloads <folder> --work <folder> --out <folder>

It reads the sources (kept in the work folder for the next run), chooses the words, counts the pairs and writes
`lang-es-1.zip`, checked by `tools/packs/catalog.py`. The same downloads give the same bytes. The work folder also has the
pack unpacked (`pack/es`) and what was left out, with the reason (`pack/es-dropped.tsv`;
the many `rare` words are only counted). **None of it is committed.**

The downloads folder holds, under the names they have at their source:

- `eswiki-<date>-pages-articles-multistream*.bz2` from `https://dumps.wikimedia.org/eswiki/<date>/`: the whole dump or some
  numbered parts. Take one file at a time, with a neutral client name, and compare the SHA-1 with the dump's `dumpstatus.json`.
- `<code>_sentences.tsv.bz2` from `https://downloads.tatoeba.org/exports/per_language/<code>/`: the language's own, and
  eng, fra, ita, spa, deu, por and rus, whose words are looked for among the language's (`--others` changes that). Danish, Finnish,
  Norwegian and Slovak also need their neighbours' (swe, nob, dan, ces), which their Wikipedias quote,
  and so do Belarusian (ukr), Estonian (fin), Macedonian (bul, srp) and Slovenian (hrv) (`NEIGHBOURS`).
- `rude/ldnoobw_<lang>.txt` ([LDNOOBW](https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words), CC BY 4.0)
  and `rude/censor-text_<lang>.txt` ([censor-text](https://github.com/censor-text/profanity-list), Unlicense), one entry a
  line; `pt` for both kinds of Portuguese, and the lists' `no` is saved as `nb`. Single words are taken, with their forms among the pack's words, but not the ordinary words of `not_rude.tsv`:
  look through a new language's `pack/<lang>/rude.txt` and add there what does not belong. Without a list the pack has no `rude.txt`.
  Romanian, Greek, Slovak, Bulgarian, Croatian, Serbian, Catalan, Belarusian, Slovenian, Lithuanian, Latvian, Estonian, Macedonian, Azerbaijani, Albanian, Galician, Basque, Armenian, Icelandic and Welsh are in neither: for them `rude/ldnoobw-v2_<lang>.txt` ([LDNOOBW V2](https://github.com/LDNOOBWV2/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words_V2),
  CC0 1.0). A machine translated much of it, so more than half of its words are in `not_rude.tsv`. It is used only where the other two have no list.
  Common rude words that the lists lack are in `RUDE_MORE` (Croatian "kurac" was the 718th word and offered).

What the pack holds: `words.tsv`, `bigrams.tsv` (400,000 pairs), `names.tsv`,
`abbrev.tsv`, `spelling.tsv` (the plain letter for the one behind its long press: "despues"), `rude.txt`, the layouts and
long-press letters of `layouts/`, and the credits of every source. A pack of a language the app already has (Russian, Hebrew,
English) takes the app's rules and all its lists but the words, since the app reads none of its own beside an installed pack. The lists are shared under CC BY-SA 4.0.

One build takes 5 to 15 minutes once the sources are read, and below 1.5 GB of memory. Reading a dump takes about as many
minutes as it has 30 MB; `--jobs 2` reads two at once. Do not run two builds with one work folder at the same time:
they would write the same sentences.

**The weight of Tatoeba's pairs:** counted together they weigh 0.3 of all Wikipedia pairs, so one of Tatoeba counts as some
7 to 23. On the tuning part, by that share (bits per word; then what `PackEval.kt` measures, with two typists):

| | 0.13 to 0.2 | **0.3** | 0.5 to 0.7 | 1 |
|---|---|---|---|---|
| Bits, Spanish | 9.50 | 9.33 | 9.18 | 9.17 |
| Bits, Ukrainian | 10.17 | 9.80 | 9.79 | 9.85 |
| Slips put right, Ukrainian | 89.0%, 90.1% | 89.2%, 89.9% | 88.0%, 88.8% | |
| Right words changed, Ukrainian | 0.5% | 0.7% | 0.7% | |

More weight makes Tatoeba's own sentences cheaper, but the engine then puts fewer slips right.

### Measuring a pack

`make_pack.py` prints the share of the held-out words the pack knows. `eval/PackEval.kt` types held-out sentences with the
app's own engine and typing path. It is no part of the app or of CI. Compile it together with the app's test sources (it uses
the simulator in `app/src/test/.../sim`), then run it with the working directory `app`:

    java -cp <test classes and libraries> com.github.dm17ryk.smartaikeyboard.sim.PackEvalKt \
        <work>/pack/es tools/langpacks/layouts/qwerty-es.xml <work>/text/es/tatoeba.test.txt 800

It prints how many right words the keyboard changes when every key is hit right, how many words come back when nobody
holds a key for an accent, how many when nobody types the apostrophe inside a word ("lami"), and what the typist fitted to real typing (#250) gets put right.

| | Spanish | German | Ukrainian |
|---|---|---|---|
| Dump read (of all), words in sentences | 0.6 of 5.5 GB, 106 million | 0.9 of 8.3 GB, 137 million | 0.9 of 2.9 GB, 64 million |
| Tatoeba counted, words | 2.9 million | 5.5 million | 0.8 million |
| Words, pairs | 113,807, 400,000 | 149,997, 400,000 | 149,999, 400,000 |
| Pack | 3.0 MB | 3.9 MB | 3.8 MB |
| Held-out words known | 98.8% | 98.8% | 98.0% |
| Bits per word, with the pairs | 10.4, 9.3 | 10.5, 10.0 | 11.0, 9.7 |
| Right words changed | 0.7% | 0.6% | 0.9% |
| Words typed without accents that came back | 55% | 65% | has none |
| Slips put right (two typists) | 91%, 90% | 89%, 90% | 91%, 89% |

| | French | Italian | Portuguese | Polish |
|---|---|---|---|---|
| Dump read (of all), words in sentences | 1.2 of 7.2 GB, 191 million | 1.4 of 4.4 GB, 209 million | 1.1 of 2.9 GB, 168 million | 1.1 of 2.9 GB, 88 million |
| Tatoeba counted, words | 4.8 million | 5.2 million | 3.1 million | 0.6 million |
| Words, pairs | 150,000, 400,000 | 150,000, 400,000 | 138,000, 400,000 | 150,000, 400,000 |
| Pack | 3.5 MB | 3.4 MB | 3.3 MB | 3.4 MB |
| Held-out words known | 99.1% | 99.4% | 99.2% | 96.9% |
| Bits per word, with the pairs | 10.5, 9.0 | 10.6, 9.1 | 10.4, 9.3 | 11.6, 10.9 |
| Right words changed | 0.9% | 0.5% | 0.4% | 0.8% |
| Words typed without accents that came back | 65% | 51% | 71% | 81% |
| Words typed without their apostrophe that came back | 76% | 73% | has few | has none |
| Slips put right (two typists) | 81%, 78% | 88%, 89% | 90%, 91% | 89%, 89% |

The French and Italian numbers are with the rule `elidedParts` (#1051); before it 76% and 74% of the French slips were put right. The French
ones were measured on `azerty.xml`. Polish bends its words so much that 150,000 of them cover less; more text
helps little: half of it (40 million words) knows 96.5%, and has 96% of the 30,000 commonest words in common.

| | Romanian | Dutch | Czech | Greek | Hungarian | Swedish |
|---|---|---|---|---|---|---|
| Dump read (of all), words in sentences | 0.9 of 0.9 GB, 87 million | 0.9 of 2.2 GB, 130 million | 1.0 of 1.4 GB, 83 million | 0.7 of 0.7 GB, 91 million | 0.8 of 1.3 GB, 63 million | 0.7 of 1.8 GB, 82 million |
| Tatoeba counted, words | 0.3 million | 1.2 million | 0.4 million | 0.2 million | 2.2 million | 0.3 million |
| Words, pairs | 114,318, 400,000 | 149,999, 400,000 | 150,000, 400,000 | 129,220, 400,000 | 150,000, 400,000 | 149,999, 400,000 |
| Pack | 3.1 MB | 3.4 MB | 3.4 MB | 3.9 MB | 3.4 MB | 3.3 MB |
| Held-out words known | 98.7% | 99.1% | 97.3% | 97.8% | 95.3% | 98.6% |
| Bits per word, with the pairs | 10.7, 9.6 | 9.9, 9.1 | 11.2, 10.7 | 10.5, 9.2 | 11.5, 11.0 | 9.9, 9.0 |
| Right words changed | 0.7% | 0.4% | 1.2% | 0.6% | 1.2% | 0.6% |
| Words typed without accents that came back | 64% | 82% (of 17) | 81% | 91% | 81% | has few |
| Slips put right (two typists) | 89%, 89% | 88%, 89% | 86%, 87% | 90%, 91% | 84%, 84% | 90%, 89% |

Measured on `qwerty.xml` (Romanian, Dutch), `qwertz.xml` (Czech, Hungarian), `greek.xml` and `qwerty-sv.xml`. Hungarian puts many endings
on a word, so 150,000 words cover less; more text helps little: two of the five parts (24 million words) know 94.8%. In Romanian most of
the words that stay without their accents are words without them, too: "să" and "sa", "că" and "ca". In Czech 14 of the 56
changed words are forms of the name Tom in the Tatoeba sentences: "Toma" becomes "Tom a".

| | Danish | Finnish | Norwegian | Slovak | Bulgarian | Croatian | Serbian |
|---|---|---|---|---|---|---|---|
| Dump read (of all), words in sentences | 0.5 of 0.5 GB, 58 million | 0.8 of 1.0 GB, 31 million | 0.6 of 0.9 GB, 78 million | 0.4 of 0.4 GB, 29 million | 0.5 of 0.5 GB, 61 million | 0.4 of 0.4 GB, 40 million | 0.8 of 1.2 GB, 50 million |
| Tatoeba counted, words | 0.4 million | 0.7 million | 0.1 million | 0.1 million | 0.1 million | 0.03 million | 0.1 million |
| Words, pairs | 107,780, 400,000 | 142,170, 400,000 | 130,940, 400,000 | 107,069, 400,000 | 120,641, 400,000 | 117,636, 400,000 | 132,279, 400,000 |
| Pack | 3.0 MB | 3.3 MB | 3.2 MB | 3.0 MB | 3.5 MB | 2.9 MB | 3.5 MB |
| Held-out words known | 98.3% | 93.7% | 98.3% | 95.5% | 96.9% | 96.5% | 96.2% |
| Bits per word, with the pairs | 10.0, 8.7 | 12.1, 10.6 | 9.8, 9.1 | 11.0, 9.9 | 10.4, 9.6 | 11.0, 11.1 | 10.6, 10.2 |
| Right words changed | 1.1% | 1.3% | 1.0% | 0.9% | 1.6% | 0.8% | 1.8% |
| Words typed without accents that came back | has few | has few | has few | 82% | has few | 75% | has none |
| Slips put right (two typists) | 87%, 87% | 87%, 87% | 86%, 86% | 86%, 86% | 87%, 86% | 84%, 79% | 83%, 83% |

Measured on `qwerty-da.xml`, `qwerty-sv.xml` (Finnish), `qwerty-nb.xml`, `qwerty.xml` (Slovak), `bulgarian-phonetic.xml`, `qwertz.xml` (Croatian) and
`serbian-cyrillic.xml`. Croatian has only 305 held-out sentences (1,265 words), so its numbers can be off by some points.
In Serbian at least 8 of the 89 changed words are one fault of the engine (#1081): "Тому" becomes "То му".

- **Slovak, Bulgarian and Croatian** have small Wikipedias, read whole. Taking words that stand there 6 times and not 12 gives Slovak
  150,000 words and 96.4% known, but as many right words changed (1.1%) and 0.3 points more slips put right on the tuning part: not worth the rare words.
- **Finnish** puts so many endings on a word that no list holds them: the 100,000 commonest words know 93.6% (with words that stand there 3
  times), 150,000 94.3%, 200,000 94.6%, 300,000 95.0% and 400,000 95.2%. A longer list is no answer; a rule for endings would be.
- **Danish and Norwegian** write compounds as one word, and about half of their unknown words of 6 letters or more are such ones: see below.
- **Croatian or Serbian:** the Croatian Wikipedia is Croatian: "vrijeme" 43,540 times and "vreme" 23 times, "također" 33,876 and "takođe" 39 times.
- **Bulgarian** has "ѝ" as a word of its own (79,333 times, with its pairs), behind the long press of "и".
- **Serbian in Latin letters** is not built. `sources.tsv` would need a row `sr-Latn` with the Latin letters, and the reader a step that writes Cyrillic
  sentences in Latin letters (each has one: "љ" is "lj", "њ" "nj", "џ" "dž"), so that both scripts of the Wikipedia and of Tatoeba count. The way back has two readings
  ("injekcija" has "n" and "j"), so the Cyrillic pack cannot use the Latin sentences by itself. A list of rude words can be turned the same way, and the layout is there.

The fourth wave. Turkish has a table of its own below.

| | Catalan | Belarusian | Slovenian | Lithuanian | Latvian | Estonian | Macedonian |
|---|---|---|---|---|---|---|---|
| Dump read (of all), words in sentences | 0.9 of 1.5 GB, 150 million | 0.35 of 0.35 GB, 23 million | 0.4 of 0.4 GB, 48 million | 0.3 of 0.3 GB, 10 million | 0.2 of 0.2 GB, 13 million | 0.3 of 0.3 GB, 16 million | 0.3 of 0.3 GB, 46 million |
| Tatoeba counted, words | 0.07 million | 0.08 million | 0.02 million | 0.7 million | 0.1 million | 0.03 million | 0.4 million |
| Words, pairs | 131,931, 400,000 | 132,826, 400,000 | 124,864, 400,000 | 98,818, 400,000 | 88,900, 400,000 | 130,418, 400,000 | 98,097, 400,000 |
| Pack | 3.2 MB | 3.5 MB | 2.9 MB | 2.7 MB | 2.7 MB | 2.8 MB | 3.2 MB |
| Held-out words known | 97.0% | 93.5% | 97.2% | 96.3% | 93.5% | 96.1% | 97.4% |
| Bits per word, with the pairs | 10.4, 10.0 | 11.3, 11.1 | 11.1, 11.2 | 11.3, 9.5 | 11.0, 10.3 | 10.7, 10.2 | 10.3, 9.5 |
| Sentences measured | 899 | 926 | 211 and 457 | 800 | 800 | 660 | 800 |
| Right words changed | 1.6% | 1.1% | 1.9% and 1.3% | 0.6% | 1.2% | 0.8% | 1.1% |
| Words typed without accents that came back | 42% | 63% | 83% and 80% | 73% | 75% | has few | has few |
| Slips put right (two typists) | 83%, 82% | 84%, 84% | 85%, 82% and 80%, 80% | 88%, 89% | 84%, 83% | 85%, 85% | 87%, 86% |

Measured on `qwerty-cedilla.xml` (Catalan), `jcuken-be.xml`, `qwerty.xml` (Slovenian, Lithuanian, Latvian), `qwerty-et.xml` and `macedonian.xml`.

- **The test sentences:** the 5% of Tatoeba kept for the test are enough for Lithuanian and Macedonian. The others have few, so theirs are the test part and the tuning
  part together; nothing was chosen on the tuning part of this wave. Slovenian has only 211 sentences (1,220 words) even so. Its second numbers are from the test part of
  [UD_Slovenian-SSJ](https://github.com/UniversalDependencies/UD_Slovenian-SSJ) (CC BY-SA 4.0: news, books): 457 sentences, used for this test only, in no pack.
- **The weight of Tatoeba stays 0.7** for a small one, too: with the Tatoeba of Danish and Slovak cut down to 3,200 sentences the best weights are 0.7 and 0.6, and 0.7 costs at most 0.02 bits more.
- **Catalan:** most of the words that stay without their accents are words without them, too: "és" and "es", "més" and "mes". With the apostrophe left out 62% come back.
- **Belarusian** has the same trouble with "ёсць" and "есць", "ўсё" and "ўсе". Of 14 words typed without their apostrophe 11 come back.

**Turkish** (after #1100), measured on `qwerty-tr.xml`, and without the Turkish letters on `qwerty.xml`:

| | First pack | With the rules for its letters | The same, the whole dump read |
|---|---|---|---|
| Dump read (of 1.2 GB), words in sentences | 0.4 GB, 17 million | the same | 1.2 GB, 38 million |
| Tatoeba counted, words | 3.3 million | the same | the same |
| Words, pairs | 143,895, 400,000 | 143,850, 400,000 | 149,569, 400,000 |
| Pack | 3.0 MB | 3.0 MB | 3.3 MB |
| Held-out words known | 96.0% | 96.0% | 96.6% |
| Bits per word, with the pairs | 12.3, 11.4 | 12.3, 11.4 | 12.4, 11.7 |
| Right words changed (800 sentences) | 0.82% | **0.82%** | 1.00% |
| The same on the tuning part | | 0.47% | 0.72% |
| Typed without "ç", "ğ", "ı", "ö", "ş", "ü" (1,705 words): came back | 76.6% | **86.7%** | 85.9% |
| Slips put right (two typists) | 87%, 86% | 87%, 86% | 87%, 86% |

- **The first numbered part of the dump is enough**, by the tuning part: the rest brings names and rare forms, which more often stand in for a right word that the list lacks, and no more slips are put right.
- **Is a list enough for so many endings?** The commonest 10,000 words know 81% of the held-out words, 50,000 93%, and all of them 96%: better than Finnish (94%). Most right words that change
  are a form the list lacks beside one it has ("edemedik", "edemedim"). A rule for endings would help more than a longer list.
- **Names with an ending** ("Tom'a", "Mary'ye") typed without their apostrophe rarely come back (14%): few of these forms are in the list.

The fifth wave, its first five languages:

| | Azerbaijani | Albanian | Bosnian | Galician | Basque |
|---|---|---|---|---|---|
| Dump read (all of it), words in sentences | 0.35 GB, 20 million | 0.17 GB, 30 million | 0.19 GB, 18 million | 0.39 GB, 60 million | 0.42 GB, 33 million |
| Tatoeba counted, words | 0.05 million | 0.01 million | 0.01 million | 0.06 million | 0.03 million |
| Words, pairs | 106,564, 400,000 | 64,668, 400,000 | 109,711, 400,000 | 84,245, 400,000 | 94,324, 400,000 |
| Pack | 2.9 MB | 2.5 MB | 2.7 MB | 2.8 MB | 2.8 MB |
| Held-out words known | **90.3%** | 95.7% | 94.3% | 95.4% | 95.3% |
| Bits per word, with the pairs | 12.1, 11.4 | 10.1, 9.6 | 11.1, 11.7 | 10.6, 10.4 | 11.2, 11.4 |
| Sentences (words) measured | 626 (3,347) | 192 (1,230) | 117 (672) | 705 (4,976) and 235 (2,494) | 421 (2,372) |
| Right words changed | 2.4% | 3.5% | 2.2% | 1.1% and 0.8% | 2.1% |
| Words typed without accents that came back | 81% | 49% | 74% | 48% and 69% | has none |
| Slips put right (two typists) | 82%, 82% | 81%, 79% | 77%, 84% | 85%, 85% and 86%, 86% | 84%, 85% |

Measured on `qwerty-az.xml`, `qwertz-sq.xml`, `qwertz.xml` (Bosnian; on its own `qwertz-hr.xml` 76% and 81% of the slips) and `qwerty-es.xml` (Galician, Basque); Azerbaijani and Albanian without their letters on `qwerty.xml`.

- **The test sentences** are the test part and the tuning part of Tatoeba together; nothing was chosen on the tuning part. They are few: the numbers of Albanian and Bosnian can be off by
  some points. The second numbers of Galician are from [UD_Galician-PUD](https://github.com/UniversalDependencies/UD_Galician-PUD) (CC BY-SA 4.0: news, Wikipedia), used for this test only, in no pack.
- **Azerbaijani is the weakest pack:** one word in ten is unknown. Its Wikipedia is formal and its Tatoeba small, so the forms of everyday talk are missing ("düşünmürdüm"). It needs more
  everyday text before it is published. Most changed words are a form of a verb or noun that the list lacks beside one it has ("istədim", "istərdim"). With its letters left out 68% came back before the rules above, 81% with them.
- **Albanian:** with the rules above 49% of the words typed without "ë" and "ç" come back, before them 9%. The price: 43 right words changed, before them 36. About a third of the 43 lack
  the dots in the test sentences themselves ("Eshte" becomes "Është"), and that counts as a change. Most words that stay as typed are words, too: "te" and "të", "ne" and "në".

The fifth wave, its second half:

| | Irish | Armenian | Icelandic | Welsh | Georgian |
|---|---|---|---|---|---|
| Dump read (all of it), words in sentences | 0.05 GB, 7 million | 0.61 GB, 44 million | 0.07 GB, 9 million | 0.16 GB, 12 million | 0.27 GB, 23 million |
| Tatoeba counted, words | 0.02 million | 0.2 million | 0.08 million | 0.01 million | 0.03 million |
| Words, pairs | 30,484, 226,096 | 108,988, 400,000 | 58,990, 336,364 | 39,633, 379,408 | 149,997, 400,000 |
| Pack | 1.3 MB | 3.4 MB | 2.1 MB | 2.1 MB | 3.9 MB |
| Held-out words known | 96.2% | 97.6% | 96.0% | 96.4% | 92.5% |
| Bits per word, with the pairs | 9.2, 7.8 | 10.3, 9.4 | 9.9, 8.4 | 10.0, 8.8 | 11.1, 12.1 |
| Sentences (words) measured | 223 (1,420) | 800 (4,311) | 800 (5,311) | 139 (860) and 300 (2,452) | 416 (2,102) |
| Right words changed | 0.7% | 0.8% | 0.7% | 1.3% and 0.8% | 2.5% |
| Words typed without accents that came back | 80% | has none | 85% | few (17 and 53): 41% and 28% | has none |
| Slips put right (two typists) | 86%, 85% | 90%, 90% | 87%, 86% | 79%, 82% and 79%, 80% | 86%, 83% |

Measured on `qwerty.xml` (Irish, Welsh), `armenian-phonetic.xml`, `qwerty-is.xml` and `georgian-qwerty.xml`.

- **The test sentences** are those of Tatoeba: the test part for Armenian, the test part and the tuning part together for the others. The second numbers of Welsh are from
  [UD_Welsh-CCG](https://github.com/UniversalDependencies/UD_Welsh-CCG) (CC BY-SA 4.0), used for this test only, in no pack.
- **Welsh** words that stay without their mark are mostly words without it, too: "â" and "a", "tŷ" and "ty".
- **Georgian:** most changed words are a form the list lacks beside one that differs in the letter of a person ("იცოდი", "ვიცოდი"). No one rule mends that; a rule for endings would.

**The first packs, built again** with the reader of the second wave, and German with its rules (format 7: `nounCapitals`, `compoundJoints`, `digraphs`,
`offeredLetters`, #1033), old and new measured with the same engine and the same 800 sentences:

| | Right words changed | Without accents, came back | Slips put right (two typists) |
|---|---|---|---|
| Spanish | 0.69%, now 0.69% | 54.7%, now 54.7% | 90.7% and 90.5%, now the same |
| **German** | 0.69%, now **0.58%** | 60.6%, now **65.0%** | 82.0% and 81.5%, now **89.0% and 89.8%** |
| Ukrainian | 0.90%, now 0.90% | has none | 90.6% and 88.6%, now the same |
| French | 0.87%, now 0.87% | 58.7%, now 58.7% | 75.7% and 73.5%, now the same |
| Italian | 0.46%, now 0.44% | 45.4%, now 45.4% | 86.7% and 88.0%, now the same |
| Polish | 0.81%, now 0.81% | 80.8%, now 80.8% | 89.5% and 89.2%, now the same |
| Portuguese | 0.38%, now 0.38% | 71.4%, now 71.4% | 90.3% and 90.6%, now the same |

**Compounds without noun capitals** (`compoundJoints` without `nounCapitals`, format 9, #1087). An unknown word made of two or three words of the
list counts as known. A part is no name, a part of three letters is among the 5,000 commonest words, the last part is not among the 200 commonest and one before
it not among the 1,000 commonest: these stand beside a lost space. No pair of the list and no word one letter from the 30,000 commonest is a compound. The limits
were chosen on the tuning part for Danish, Norwegian, Swedish and Dutch together. On the other part, before and after:

| | Joints | Sentences | Right words changed | Slips put right (two typists) | Unknown words of 6 letters or more left as typed | Lost spaces put in |
|---|---|---|---|---|---|---|
| Danish | s, e | 800 | 57, now 49 | 86.5%, 86.9%, now 86.5%, 87.0% | 79%, now 89% | 92%, now 87% |
| Norwegian | s, e | 800 | 51, now 41 | 86.4%, 85.9%, now 86.5%, 85.8% | 80%, now 91% | 85%, now 80% |
| Swedish | s | 2,390 | 103, now 88 | 87.6%, 87.3%, now 87.6%, 87.2% | 84%, now 91% | 92%, now 88% |
| Dutch | s, en, e | 3,200 | 97, now 85 | 89.9%, 90.0%, now 89.8%, 89.9% | 80%, now 89% | 92%, now 87% |
| Finnish | n | 800 | 59, now 42 | 87.4%, 86.7%, now 87.2%, 86.6% | 83%, now 87% | 94%, now 80% |
| Hungarian | none | 800 | 57, now 42 | 84.4%, 84.2%, now the same | 83%, now 88% | 90%, now 73% |

Estonian (format 9, no joints) came with the fourth wave: 26 right words changed without the rule, 20 with it (660 sentences), and the same slips put right.

The price is the last column: two ordinary words of three letters or more typed without their space ("rigtigoppe") are more often left alone. A simulated typist loses 0.2% to 1% of the presses,
so the rule still saves several times the words it costs. In Hungarian 80.8% of the words without accents come back, 81.3% before. German is the same line by line.
The check of a word of 20 letters takes 0.004 ms (median; 0.2 ms for 95%, before it none) of the 8 ms of a whole correction, and makes at most 172 KB of short-lived objects.

**The elided parts, by the numbers** (2,400 sentences of the tuning part; "l ami" for "lami" counts as two words):

| | | none | **words** | words, a tenth of the pairs | words and pairs |
|---|---|---|---|---|---|
| French | Right words changed | 2.87% | 0.93% | 0.69% | 0.70% |
| | Without their apostrophe (755): came back | 76.4% | 75.1% | 73.0% | 66.6% |
| | became two words | 0.8% | 0.9% | 6.4% | 11.0% |
| | Slips put right (two typists) | 74.1%, 73.7% | 75.1%, 74.3% | 75.4%, 74.5% | 75.4%, 74.5% |
| Italian | Right words changed | 0.52% | 0.37% | 0.33% | 0.32% |
| | Without their apostrophe (187): came back | 68.4% | 67.4% | 63.1% | 55.1% |
| | became two words | 1.1% | 1.6% | 6.4% | 13.4% |
| | Slips put right (two typists) | 87.4%, 86.9% | 87.3%, 86.9% | 87.3%, 86.9% | 87.3%, 86.9% |

**Portuguese: one pack for Portugal and Brazil.** Its words come from the same Wikipedia and the same Tatoeba, so
`--lang pt-BR` and `--lang pt-PT` differ only in the id. Articles told apart by spellings only one kind has ("económico",
"econômico"; 2,957 of Portugal, 18,547 of Brazil): the pack knows 97.4% of the words of both. On 500 sentences of each, the
app changed 0.8% of the right words of Portugal and 0.6% of Brazil; about three of 5,177 words became the other kind's ("equipa", "equipe").

Dumps of 2026-12-01, 800 sentences each. Some of the right words changed are typing slips in the Tatoeba sentences ("завджи").

**Is it enough text?** Ukrainian with one numbered part (15 million words) and with two (29 million): 96% of the 10,000
commonest words are the same, 95% of the 30,000 commonest and 82% of the 100,000 commonest. The tuning part's words known
go from 96.8% to 97.5%, and with four parts (64 million) to 97.8%. More text only adds rare words.

**Open question for the owner: the packs of Russian, Hebrew and English.** `make_pack.py` can build them with the app's own lists
(typical mistakes, names, phrases, emoji), since the app reads none of its own beside an installed pack. Those lists are under
PolyForm Noncommercial, the words under CC BY-SA 4.0, and one file would hold both. So these three packs are not published.
Either the owner gives those lists a second licence, or the app keeps its own lists beside a pack.

## Building the table again
`python -I tools/langpacks/make_sources_table.py <folder> <date>` reads from the folder:

- `dec_aosp_locale_config.xml`: frameworks/base `core/res/res/values/locale_config.xml`; `dec_aosp_method.xml`:
  LatinIME `java/res/xml/method.xml` (both from android.googlesource.com, branch main)
- from unicode-org/cldr-json, `cldr-core`: `supplemental/territoryInfo.json`, `supplemental/likelySubtags.json` as
  `likely.json`, `supplemental/aliases.json`, `supplemental/territoryContainment.json` as `containment.json`, `scriptMetadata.json`
- `chars/<locale>.json` (`cldr-misc-full/main/<locale>/characters.json`), `names/<locale>.json`
  (`cldr-localenames-full/main/<locale>/languages.json`), and the English one again as `cldr_en_langs.json`
- `wikistats.json`: `https://wikistats.wmcloud.org/api.php?action=dump&table=wikipedias&format=csv`
- `wiki/<id>.html`: `https://dumps.wikimedia.org/<id>/latest/` for each Wikipedia
