title: Russian: no made-up word form that is a common word misspelt
issue: 829
---
For a Russian word typed with a few slips, the keyboard sometimes put in or offered first a form it made up for a known word, such as `несколька` or `английскам`, which is just `несколько` or `английском` misspelt. Such a made-up form is now left out when it is a common word with one spelling slip (`о` for `а`, `е` for `и`, ...), so the right word goes in. `говоритс`, which the dictionary held as a word, now becomes `говорите`. A real form the dictionary lacks (`перемешана`) is still offered, and a word typed just as it is stays as before.

Test:
- In Russian, type `нужно еесколька` and press Space: `несколько`.
- Type `на английчкам` and press Space: `английском`.
- Type `ласка пкремешана` and press Space: `перемешана`.
- Type `вы говоритс` and press Space: `говорите` (the dictionary held `говоритс` as a word).

Watch for:
- A word form you meant, one vowel from a common word, that is no longer offered.
- A made-up misspelt form still put in or first on the strip.
