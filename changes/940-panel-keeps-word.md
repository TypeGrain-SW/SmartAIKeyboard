title: Opening the emoji panel or another panel no longer leaves a typo uncorrected
issue: 940
---
A word stays open while the emoji, Fix & style, Translate or Draw me panel is open, so the next key corrects it.
An emoji right after a word puts its fix in first. Delete right after takes back the emoji and the fix.

Test:
- Type a word with a typo, open the emoji panel, close it, type a comma: the word is corrected.
- Type a word with a typo, put in an emoji: the word is corrected. Press Delete once: the word is back as typed.
Watch for:
- A word changed by an emoji where Space would not change it.
