# Missing word forms (#246)

`make_paradigms.py` adds to a dictionary (`app/src/main/assets/dict/<lang>.txt`) the forms of its
own words that it lacks: "моторики" when the list has "моторику", "обучалось" next to "обучались",
"хрустеть" next to "хрустит", "замерзни" next to "замерзнуть". It runs offline, when the
dictionary is rebuilt; the app only reads the result.

The word lists are subtitle frequency lists cut at a count of 20, so a word keeps its common forms
and loses the rest. A morphology dictionary knows every form of a word; the script adds the missing
ones that are likely enough to be typed, each with a count below every corpus word. How a form is
judged and counted is written at the top of the script.

## Run it

```
python -m venv .venv
.venv/Scripts/python -m pip install -r tools/dict_paradigms/requirements.txt
.venv/Scripts/python -I tools/dict_paradigms/make_paradigms.py ru            # what it would add
.venv/Scripts/python -I tools/dict_paradigms/make_paradigms.py ru --write    # write ru.txt
```

- `--report FILE` writes the added forms ("word<TAB>count") to a file to review.
- `--explain WORD...` prints, for the lexemes with these forms, what the list shows of them and the
  count expected for each form.
- `--min-est N` changes the least expected count of an added form (default `MIN_EST`).

The result depends only on the dictionary file, `seeds/<lang>.txt`, `misspell/<lang>.txt` and the
pinned packages, so a run gives the same file every time. Run it again on its own output and it
makes the same file: the lines after the `#generated` line are the generated ones, dropped and made
again (all corpus lines have 20 or more; keep it so when the lists are rebuilt).

The app reads the `#generated` line too (`Lexicon.GENERATED_MARKER`). The words after it are known
like any other, but:

- they take no share from the corpus words: a word's probability is its count over the corpus words'
  total, so every word the list had keeps the score it had;
- each scores as the rarest corpus word, its count only ranking it among the generated forms: the
  rarest word is the ceiling the corrector puts on every word it lacks, and lowered to the forms'
  counts it let more rare words the script left out be changed;
- the letter model, which judges a word the dictionary lacks, learns from the corpus words only
  (`Lexicon.countedWords`). It learns each word once, so the many forms of one stem would weigh
  that stem's letters many times over; trained on them, it judged unknown words about one log unit
  less likely, and the evals changed more rare words.

After a change, run the evals (`CorrectorEvalTest`, `ContextEvalTest`, `TypingSimulatorTest`) and
`MisspellingsTest`, and compare with the dictionary before.

## Words dropped

Corpus words that are no words (`JUNK` in the script) are dropped from the list when it is written:
in Russian, a word with "ъ" not before "е", "ё", "ю" or "я" ("объ", "дкъ", and text in the wrong code
page such as "онмърмн" for "понятно"). With "ь" typed for "ъ" a cheap slip (#705), they took real
words such as "Обь". The letter "ъ" alone stays.

## The forms added

- A form is counted from its lexeme's own counts: the lexeme's size is worked out from the forms
  the list has, and the form gets the share of it that forms like it have in well-counted words of
  the same kind (an imperfective reflexive verb, an animate masculine noun, ...).
- It is added when it is expected at least `MIN_EST` times (10 in the subtitle corpus, against the
  cut of 20), with that count, capped at 19 and raised to `GENERATED_MIN_COUNT` (15): added forms
  rank below every corpus word, and a rarely used word adds only its common forms.
- Forms many words do not use are added only when the list shows the word in such a form: the
  plural of a noun, short forms and comparatives of an adjective, participles, gerunds, the "let us"
  imperative. A form shared by two groups ("клавиатуры", singular or plural) counts for a group only
  when most well-counted words of the same ending show that group in forms of its own.
- Never added: forms marked archaic, misspelt, distorted or a spelling variant; forms of names,
  surnames, place names and abbreviations (`assets/names` has its own list); a known misspelling
  of `assets/misspell/<lang>.txt`.
- "ё": a form is written with "е", as the subtitles write it, and with "ё" as well ("замерзни"
  and "замёрзни"), so that it is known however it is typed. The keyboard compares letters as typed,
  so this holds for a form the list has under the other spelling too: "гололёд" is added next to the
  corpus's "гололед" (#614). Only a spelling the list lacks exactly is added.
- `exclude/<lang>.txt`: forms never added, one per line. They are the forms that made the corrector
  worse when added (#614): a rare word that took away a fix to a much more common word one or two
  edits away ("фалы" for "файлы"), or took a valid word the list lacks ("плантаторов" became
  "плагиаторов"). They are found by running the corrector (TestData.correctorWithout) on the
  dictionary with and without the generated forms, over every added form (the fix it used to make)
  and over the valid words near them; a form of a lexeme the list shows 2000 times or more stays.
  Run that sweep again after a large addition.
- A verbal noun the morphology knows ("печатание", "вырезание") is added for a verb of the list
  ("печатать"), sized by the median share such nouns have of their verb where the list has both.
- `seeds/<lang>.txt`: lemmas checked by hand that the list has no form of ("стилизация",
  "линукс"), or too few uses for the forms people type, each given a size. A third column `all`
  (`стык<TAB>200<TAB>all`) adds every form of the lexeme, however rare (short forms and
  comparatives of an adjective, the plural of a noun; not "наи-" or superlative forms), each with a
  count from 15 to 19. A participle ("обновлённый": its lemma is the verb, so no lemma can name it)
  is seeded by its masculine nominative and adds its whole paradigm, sized like a qualitative
  adjective (#595).

## Languages

| Language | Source | State |
|---|---|---|
| ru | [pymorphy3](https://github.com/no-plagiarism/pymorphy3) 2.0.6 (MIT) with the [OpenCorpora](https://opencorpora.org/) dictionary 0.92, revision 417150 (`pymorphy3-dicts-ru`; data CC BY-SA 3.0) | done |
| en | - | not now: English has few forms per word (plural, -s, -ed, -ing) and the list has almost all common ones. A source for later: the AGID inflection lists of SCOWL (permissive license). |
| he | - | not now: no morphology data whose license allows shipping the generated words. Hspell is AGPL; the MILA lexicon is for research only. |

A new language needs a backend class with the same methods as `RussianMorphology` (readings,
forms, slot, group, share class, derivations, seed) and a source whose license allows the words it
generates to be shipped under the dictionary's license (CC BY-SA 4.0).

## Licenses

The forms come from the OpenCorpora dictionary, licensed CC BY-SA 3.0; an adaptation of it may be
shared under a later version of the license, so `ru.txt` with the added forms stays under CC BY-SA
4.0. The credit is in `app/src/main/assets/dict/NOTICE.txt` (shown on the app's Open source page)
and in the repository's `NOTICE`. pymorphy3 itself runs only here, not in the app.
