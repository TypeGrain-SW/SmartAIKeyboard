# Words glued by a lost space (#931)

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

Only English has the two files so far. On 2026-12-29 the rule found 176 candidates in Hebrew and 145 in Russian; nobody has read
them yet. In Hebrew many are words with a prefix, so a list by hand is needed there too.

`GluedWordsTest` checks that `en.txt` agrees with both files.
