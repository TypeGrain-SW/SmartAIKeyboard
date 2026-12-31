# Real words the cleaning took for typos (#788)

The word lists are the full FrequencyWords 2018 lists cut at a count of 20. Their first cleaning (it ran once, before
the tools here were written) also took out every rare word one letter away from a word thousands of times more common,
because most such entries are typos: "teh" next to "the". That took real words too: "halve" (next to "have"), "doers"
("does"), "прядке" ("порядке"). It also took out words that look like two common ones written together: "washer"
("was her"), "whatnot", "forgoing".

`en.txt` and `ru.txt` hold the ones that are words, read by hand, each with its own count of the full list.
`keep_words.py` puts them back:

```
python -I tools/dict_kept/keep_words.py en            # what is missing; ends with 1 when something is
python -I tools/dict_kept/keep_words.py en --write    # write en.txt
```

**After a rebuild or a new cleaning of a list, run it with `--write`**, before `tools/dict_paradigms` and
`tools/make_proper_nouns.py`. `KeptWordsTest` fails when a word of these files is not in its list with its count.

A word is in only when it gives more than it takes. A rare word that is known stays as typed, also when it was a slip
of the common word next to it. So for each word two numbers were compared: how often it is typed and changed today,
and how often a slip of its neighbours lands on it and is put right today.
