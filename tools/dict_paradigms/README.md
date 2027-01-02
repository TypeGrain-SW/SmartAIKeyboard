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
- `--fill-min N` changes the least uses of a lexeme whose paradigm is filled (default `FILL_MIN_USES`).

The result depends only on the dictionary file, `seeds/<lang>.txt`, `exclude/<lang>.txt`, `drop/<lang>.txt`, `seen/<lang>.txt`, `yo/<lang>.txt`, `adjectives/<lang>.txt`, `letter_pairs/<lang>.txt`, `as_typed/<lang>.txt`,
`misspell/<lang>.txt`, `spelling/<lang>.txt`, the pinned packages and the second dictionary pinned by
its hash, so a run gives the same file every time. Run it again on its own output and it
makes the same file: the lines after the `#generated` line are the generated ones, dropped and made
again (all corpus lines have 20 or more; keep it so when the lists are rebuilt). The brand names
that `tools/make_proper_nouns.py` adds at the end, after its own `#generated brand names` line (#678),
are not read as forms and are written back as they are.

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
  Run that sweep again after a large addition. It was run again for #703 on the dictionary with its
  paradigms filled, over the added forms, the real forms the list lacks one or two edits from them
  (the morphology's and the second dictionary's) and typos of the corpus words near them; the forms
  that no longer did harm were taken out of the list.
- Whole paradigms (#703): a lexeme the list shows `FILL_MIN_USES` (20) times or more, over all its
  forms, gets every form it still lacks that the second dictionary has too ("знахарь" brings
  "знахари", "санкционировать" its participles), each with `GENERATED_MIN_COUNT`. Left out: the
  superlatives and "наи-" forms, and the active and present passive participles
  (`FILL_SKIP_GROUP`), which were half the forms found and are seldom typed.
- `drop/<lang>.txt`: corpus words that are no word and stand for no one word ("есеис"), one per line
  with the reason, left out of the list. The tool stops on a word the second dictionary has; check
  the morphology and the capitals of the corpus by hand before adding one: a name's form ("мелтона"
  of "Мелтон") is not junk. Some are KOI8 text read as Windows-1251 ("анчяэ" was "боюсь", #1016); the list
  has about 900 more of these. They teach the letter model, so taking many out moves other answers: measure first.
- `letter_pairs/<lang>.txt`: letter pairs the spelling does not have ("жы", "чя"), and the real names that
  have one ("шымкент"). The tool stops when any other word of the list has such a pair (#1016).
- `yo/<lang>.txt`: words the list has only with "е" where "ё" is right ("чёрно", #1017), read by hand, one per
  line. Each is added with "ё" and `GENERATED_MIN_COUNT`; the "е" spelling stays.
  Words after a tab are words before it ("на"): `--write` adds those pairs to `<lang>.bigrams.txt` with the least count.
- `adjectives/<lang>.txt`: families of adjectives the list has no form of, or only some ("заморский", #1044), one
  lemma per line. Each adds the case forms every adjective has, no short forms or comparatives, with
  `GENERATED_MIN_COUNT`, in "е" and "ё". A lemma the morphology does not know ("дубайский") is marked `new` after a
  tab and gets the forms of the adjectives that end alike. The head of the file says how the families were chosen;
  the texts used for that (Wikipedia, Tatoeba) only chose the words. A new family needs the sweep below as well.
- A verbal noun the morphology knows ("печатание", "вырезание") is added for a verb of the list
  ("печатать"), sized by the median share such nouns have of their verb where the list has both.
- `seeds/<lang>.txt`: lemmas checked by hand that the list has no form of ("стилизация",
  "линукс"), or too few uses for the forms people type, each given a size. A third column `all`
  (`стык<TAB>200<TAB>all`) adds every form of the lexeme, however rare (short forms and
  comparatives of an adjective, the plural of a noun; not "наи-" or superlative forms), each with a
  count from 15 to 19. A participle ("обновлённый": its lemma is the verb, so no lemma can name it)
  is seeded by its masculine nominative and adds its whole paradigm, sized like a qualitative
  adjective (#595). A third column `form` (`техпаспортом<TAB>50<TAB>form`) adds that word as it is,
  with no paradigm: forms written by hand of a word neither dictionary has (#703), or forms the
  second dictionary lacks of a word the list has ("печеньке", "бизнесам").
  Since #788 the seeds also hold 1,325 everyday words the list had no form of: base words whose missing forms are seen 30
  times or more together in the full FrequencyWords 2018 list, in both dictionaries, read by hand. Their size is those uses,
  so they get the forms both dictionaries have (as #703 fills a paradigm). Each form was measured before it went in: the times
  it is typed and changed against the slips of common words that land on it; those that cost more are in `exclude`.
  After them come words chosen by a rule, not read one by one: nouns in both dictionaries seen 15 to 29 times over their
  forms, and verbs in -ся in both dictionaries whose plain verb the list has, seen 5 times or more, or unseen when the plain
  verb is imperfective, transitive and has 200 uses or more ("продуваются"). Nouns the hand read had left out stay out.
  Then verbs and adjectives of both dictionaries with no form in the list, seen 20 times or more over all their forms
  ("затупить", "незатейливый"). Out of it: words the morphology marks archaic or colloquial, words of `assets/rude`, and a
  few read out by hand.
  A form is in `exclude` when the sweep found a loss of 0.2 uses or more that is no smaller than its gain.
  A word goes whole when it takes 2 uses or more and as much as it gives, or when its own or most used form is out. The
  sweep does not see missed spaces. Out as well: a form that is a recorded pair ("егоза", "его за") when 1 in 100 of the
  pair's uses are more than its own, and the rarest new forms that make a common word start 20 words of the list
  (`Corrector.prefixWords`), when its lost splits are 2 uses or more and more than the forms give.
  `RussianRuleWordsTest` checks all three over the generated list.
  Of the forms older than that rule, only one that is no word or that #1213 names ("ане", "выбудете", "ненужны",
  "ненужна", "ненужен") is left out for its missed space; every real word stays (`RussianRuleWordsTest`).
- `seen/<lang>.txt`: single forms, each with its uses ("form<TAB>uses"), of words the list has (#1263): the word is seen 200
  times or more over its forms in the full FrequencyWords 2018 list, the form 3 times or more, and no other step adds it.
  Nine in ten are participles ("владеющая"), which the filling of paradigms leaves out. Each is in both dictionaries and
  not archaic, colloquial, a variant spelling or rude. Added as it is, in "ё" and "е"; the sweep's rules above hold here too,
  and a form is out as well when its loss is 0.2 of its own uses or more ("постое" for "простое").
- Real words one spelling slip from a word of the list (#848): a form of 10 letters or more that the
  list lacks and that becomes a word of the list with one letter written for another, as
  `assets/spelling/<lang>.txt` has it, before its last 4 letters ("митрополия" and "метрополия").
  Unknown, the keyboard would put it right as a slip of the other word. It is added only when a second
  dictionary has it too, because the morphology dictionary has some misspellings as words
  ("преумножить", "непреступный"); for ru that is LibreOffice's Hunspell dictionary by Alexander I.
  Lebedev (BSD-style licence), pinned in `SECOND_DICTIONARIES` and downloaded into `.cache` on the
  first run. It only chooses among the morphology's forms; none of its words is copied. Each form gets
  `GENERATED_MIN_COUNT` and, like every generated form, scores as the rarest corpus word.
  The forms the second dictionary lacks, words or misspellings, are not added: `--write` puts them at
  the end of `assets/spelling/<lang>.txt`, after the `REAL_WORDS_MARKER` line, and the keyboard's
  rule for a slip in a rarer word leaves them as typed (`SpellingSlips.realWords`). With them go the real
  forms of 6 to 9 letters one vowel (е/и, о/а) from a word of the list, in either dictionary or not, for
  the keyboard's rule for one such vowel (#1122, `Corrector.isClearSoundAlike`): "интраверт", "парезы".
  After them it copies `as_typed/<lang>.txt`, comments included: real words kept by hand that
  neither dictionary has, so the step cannot find them ("бритонский"). A real word one slip from a
  word that writers almost always mean as that word ("в кротчайшие сроки") goes into
  `exclude/<lang>.txt` with the reason instead, and the keyboard puts the common word in.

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
