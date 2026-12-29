title: Words typed while a language loads are corrected too
issue: 641
---
In the first seconds the dictionary is still loading. Every word typed then is now checked, and learned,
once it is there, not only the last two, and learned also when it was sent before that. Nothing changes
under an open Fix & style, Translate or Draw me panel, and a word before a mark or an emoji stays as typed.

Test:
- Clear the app from memory, open a chat and type a phrase with a typo in its first word right away: it is corrected a few seconds later.
- The same, but open Translate right after the phrase: the text stays as it is until the panel closes.

Watch for:
- A word far back in the text changed long after the keyboard came up.
