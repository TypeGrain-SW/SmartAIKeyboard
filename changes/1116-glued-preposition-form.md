title: Russian: "в", "к" or "с" typed onto a rare word is no longer dropped
issue: 1116
---
A one-letter word typed onto a form the dictionary does not list is now kept: "влинуксах" becomes "в линуксах", not "линуксах". The ending of the word tells whether the letter was meant.

Test:
- Type "влинуксах" and a space: it becomes "в линуксах".
- Type "алучше" and a space at the start of a message: it becomes "а лучше", as before.
- Type "ылучше" and a space: it becomes "лучше", as before.

Watch for:
- A word with one stray letter in front that is now split into two words.
