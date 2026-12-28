# Word sources of the languages (#926, part of #476)

| File | What it is |
|---|---|
| `sources.tsv` | One row per language: codes, names, script, speakers, word source, licence, tier, letters |
| `make_sources_table.py` | Builds that table from the downloads listed below |
| `make_words.py` | Turns one source file into `<lang>.txt` (`word<TAB>count`) and its licence note |
| `test_make_words.py` | Tests of the tools and of the table: `python3 tools/langpacks/test_make_words.py` |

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
out typing slips, rude words or names, and makes no word pairs: those are the next steps of the pipeline.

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
