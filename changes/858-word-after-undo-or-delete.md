title: The word typed right after Undo or Delete is corrected when the app reports late
issue: 858
events: word_moved, learn_fix
---
In a busy app that tells the keyboard where the cursor is a few keys late, a word typed right after Undo of a letter, after Undo of a picked word, or right after Delete without a space could be cut in two. Its first letters counted as a word of their own, so it was not corrected ("гдк" stayed instead of "где"), and the keyboard could learn a correction by hand that you never made. This happened when the field after Undo or Delete looked the same as it did a moment before (one letter typed where another was taken). Now such a late report counts as the older one, and the word is corrected as when the app reports in time.

Test:
- In Russian, type "приввет " (it becomes "привет "), then "г", tap Undo, and type "гдк ": "привет где ".
- Type "прив", pick "привет" on the strip, tap Undo, then type " гдк ": "прив где ".
- Type "привет м", press Delete, and type "гдк " at once: "привет где ".

Watch for:
- A word after Undo or Delete left uncorrected, or split in two.
- A word the keyboard starts suggesting as your own after such typing.
