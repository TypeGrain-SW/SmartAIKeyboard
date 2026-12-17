title: A word with fewer slips beats a same-length word that only context favours
issue: 466
events: word, undo
---
A typo could be replaced by a word with two near-key slips (`мощный` for `модныц`) because the word before favoured it, while a word of the same length with one slip (`модный`) was meant. Now the word with more slips must lead clearly, by more for each extra slip; otherwise the word with fewer slips goes in.

Test:
- In Russian, type `самый модныц` and press Space. Check that it becomes `самый модный`, not `самый мощный`.
- In English, type `the alarm swnt` and press Space. Check that it becomes `sent`, not `went`.

Watch for:
- A typo that context used to fix to the right word with two slips, now turned into a word with one slip, or left as typed.
