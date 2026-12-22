title: Internal: a little less memory per language, and safer prepared dictionary files
issue: 667
---
An internal change with nothing new to see. A loaded language takes another 1.5 to 2.5 MB less memory: the helpers that read the whole dictionary (hyphenated words, two words typed without a space) now remember dictionary positions instead of copies of the words. Corrections and suggestions are exactly the same.

The prepared dictionary files are also handled more carefully: a file spoiled by the phone's storage is copied again instead of being given up until the next update, and a damaged file can no longer make the keyboard fail while typing.

Test:
- Type in Russian, English and Hebrew as usual, including hyphenated words typed without the hyphen ("ктото") and two words typed without a space ("тоесть"). Check that they are put right as before.

Watch for:
- A hyphenated word or a glued pair that is no longer put right.
