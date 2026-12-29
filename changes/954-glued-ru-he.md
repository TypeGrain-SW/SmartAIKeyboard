title: Russian and Hebrew words typed without the space are put apart again
issue: 954
---
The Russian and Hebrew dictionaries held some "words" that were two words with a lost space, like "воттак" and "אנילא".
They are gone: the keyboard no longer suggests them, and typing one puts the space back.

Test:
- Type "воттак" in Russian and a space: it becomes "вот так". The same with "вотты", "почемуты" and "какдела".
- Type "אנילא" in Hebrew and a space: it becomes "אני לא". The same with "אבלאני" and "אחרכך".
- Type "туже", "задень" and "הואשם" and a space after each: they stay as typed.

Watch for:
- A real Russian or Hebrew word that is now split in two or changed.
