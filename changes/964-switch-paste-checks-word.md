title: A typo before a language switch or a paste is corrected
issue: 964
---
A word typed before a language switch is checked in its own language when a space, a mark or Enter ends it.
A paste that starts with a space or punctuation puts the fix of the word before it in first.

Test:
- Type a Russian word with a typo, switch to English, press Space: the word is corrected.
- Type a word with a typo, paste text that starts with a space: the word is corrected, the paste is unchanged.
Watch for:
- A word changed after a switch although letters of the new language were typed onto it.
