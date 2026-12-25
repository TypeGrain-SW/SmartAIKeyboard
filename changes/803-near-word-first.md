title: The near word behind a far best match leads the strip
issue: 803, 724
---
When the best match for a mistyped word is too far away to be put in, the keyboard keeps the word as typed, as before, but a word one near-key slip away that would win among the close words now comes first on the suggestion strip, one tap away. It is not put in on its own: put in, it was wrong too often. Words that are only far away still stay as typed with the strip as before, two equally near words stay a close call, a near word that is a misspelling of a likelier word ("посмотрем" for "посмотрим") is not moved up, and neither is one far less likely than the first word ("текут слёлы" keeps "слёзы" first, not "следы").

Test:
- In Russian, type `звезды сиялм`, pressing the last key `м` at its right edge, next to `и`: `сияли` is the first word on the strip. Press Space: `сиялм` stays. It depends on where the key is touched.
- Type `не коччит` and press Space: it stays `коччит`, and the strip is as before.
- Type `текут слёлы`: `слёзы` is the first word on the strip.

Watch for:
- A first word on the strip that is not the word you meant, where the strip used to show it.
- A near typo that is now put in on its own (it should only be offered).