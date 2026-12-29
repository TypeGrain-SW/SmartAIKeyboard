# Words glued by a lost space (#931, #954)

The word lists are counted in subtitles. Where a subtitle lost a space, two words became one entry: "aboutyou", "aboutthe".
`drop_glued.py` finds them and takes them out. How a candidate is found is written at the top of the script.

```
python -I tools/dict_glued/drop_glued.py en            # what it would take out, and the candidates not read yet
python -I tools/dict_glued/drop_glued.py en --write    # write en.txt and en.bigrams.txt
python -I tools/dict_glued/drop_glued.py he --count    # only count the candidates
```

- `drop/<lang>.txt`: the glued words, read by hand. Every one is taken out.
- `keep/<lang>.txt`: candidates that stay, read by hand: words and names ("herewith", "Dowell"), spellings in use as one word,
  pairs the list also has with a dash ("kind-of"), and words the frozen split holds.
- A candidate in neither file is printed, and the script ends with 1: put it in one of the two after the list is rebuilt.

Taken out: 847 words in English, 17 of 145 candidates in Russian, 10 of 176 in Hebrew. Most Russian candidates are real words, or are
put right already by the misspellings and the dash rule; most Hebrew ones are words with a prefix. "כלכך" stays: the prefix rule
reads it as a word with or without the list.

`GluedWordsTest` checks that the three lists agree with both files.
