title: A long word that ends in a short common word is no longer split after a rare word
issue: 503
---
When a word the dictionary does not know reads as a rare word followed by a two-letter word such as `is` or `из`, the keyboard no longer puts a space in on its own. It does so only when the two words are known to go together, or when you have made that split yourself before. The split is still offered first above the keyboard. Missed spaces in common pairs and after one-letter words are put back as before.

Test:
- In English, type `giraudis` and press Space. Check that the word stays as typed, with `giraud is` first above the keyboard.
- Type `нехватало` and `вдоме` in Russian and `ofthe` in English. Press Space after each and check for `не хватало`, `в доме` and `of the`.
