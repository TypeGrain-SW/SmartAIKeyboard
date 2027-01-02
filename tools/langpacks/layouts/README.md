# The letter layouts of the alphabetic languages (part of #56 and #476)

| File | What it is |
|---|---|
| `<id>.xml` | One layout in the app's `<keyboard>` format: a digit row and the letter rows. 27 Latin, 10 Cyrillic, 3 Arabic, 2 Georgian, 1 Greek and 1 Armenian |
| `languages.tsv` | One row per language: its layouts, long-press letters and where they were checked |
| `../layouts.py` | Checks all of it; `python -I tools/langpacks/layouts.py de` draws the layouts of one language |
| `../test_layouts.py` | Tests: `python3 tools/langpacks/test_layouts.py` |

The app has copies of `qwerty`, `qwertz`, `azerty`, `colemak` and `dvorak` in `app/src/main/assets/layouts/`. After a change here copy the file there: `test_layouts.py` fails while they differ. The app does not read the others yet.

## The table

- **Rows:** every row of `../sources.tsv` in Latin, Cyrillic, Greek, Georgian or Armenian letters that does not need its
  own engine, and `sr-Latn`, Serbian in Latin letters. In Arabic letters only Arabic, Persian and Urdu (`ARABIC` in
  `layouts.py`): the other languages of that script have no page yet.
- **layouts:** the usual one first. Every Latin language can also have `qwerty`, `qwertz`, `azerty`, `colemak` and
  `dvorak`, listed or not; `layouts.py` checks those, too.
- **long_press:** `a=ä à|o=ö`: the letters of the language (from CLDR, see `../CLDR-LICENSE.txt`) under each key. A letter
  that has its own key on a layout is left out there. For some large languages the order was set by hand, for the others
  it is the order of CLDR: **no order is counted from words yet**. Letters of loan words (é in German) are not here.
  Bulgarian `ѝ`, Macedonian `ѐ` and `ѝ` and Dutch `è`, `ê`, `ç` and others are there too: the word lists keep them
  (`MORE_LETTERS` of `make_words.py`).
- **status:** `checked` means that the first layout was found in a table that names the language (**basis**). `unchecked`
  means that no such table was found, or that it says something else; **note** has the reason. It is about the
  places of the keys, not the long presses. No native speaker has looked at any row.

## Where the places of the keys are from

The files are written by us; the places of letters are facts. They were compared with these tables, no file was copied:

- `CLDR 42 android` and `CLDR 42 windows`: `keyboards/` of [unicode-org/cldr](https://github.com/unicode-org/cldr/tree/release-42/keyboards),
  Unicode License. The Android ones are for phones; the Windows ones stand for the national layout. The standards
  themselves were not read.
- `AOSP`: the languages in `method.xml` of the AOSP keyboard, Apache-2.0.
- `FlorisBoard`: its layouts, Apache-2.0.

If a phone table exists, it is the first layout. Where we chose otherwise (Norwegian, Turkish, Ukrainian, Estonian) the note says so.

## Rules that `layouts.py` checks

- Every letter of the language is on a key or a long press, on each of its layouts. All of a to z, too, on Latin ones.
- No letter is on a layout twice, no row has more than 12 keys, and there are three letter rows. Armenian has four, as in
  AOSP: 38 letters do not fit three rows of 12.
- The file is one that the app's strict loader (`KeyboardLoader.load(InputStream)`) takes, and the long presses fit the
  language manifest.
- In Ukrainian the apostrophe letter (ʼ) counts as typed by `'`, because its word list is written so. The other
languages that have it (Hausa, Breton, Quechua, Uzbek and three more) have it under `c`, beside `'`, or on a key.

In `georgian-qwerty` (seven letters) and `armenian-phonetic` (`և`) a letter of the language that has no key of its own stands
first in the long press of its key, so the app shows it in the corner of the key (#1310). Other pages, as `jcuken-ru` with `ъ`
under `ь`, still have such a letter behind a symbol.

Georgian has `cased="false"`: its letters count as small letters in Unicode, but nobody writes with its capitals, so
the page needs no Shift.

## Arabic script (#1291)

- The pages have no Shift (`cased="false"`), so every letter has a key or a long press.
- The digit row has the digits that CLDR 42 gives as the default of the language: Arabic `arab`, Persian `arabext`, Urdu
  `latn`; the other set is on the long press. The app's 123 page takes its digits from this row.
- The long presses may also have the forms of alef, hamza on its carriers, lam-alef, the vowel marks, tatweel and the
  letters of the neighbour languages (`ARABIC_MORE`), though CLDR does not list them for the language.
- The comma, the period and the Persian half-space are beside the space bar: the app has them (`ScriptMarks.kt`), not these files.
- A Persian pack must have U+200C in `wordMarks` and in `letterMarks` of its rules, so that the half-space belongs to the word. `make_pack.py` writes it.
