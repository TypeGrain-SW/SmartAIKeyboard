title: A surname after an unknown first name stays as you typed it
issue: 1261
---
When the keyboard does not know a first name and you type another unknown word with a capital after it, that word is taken as the rest of the name. It is no longer changed into a common word that looks like it; the common word is still offered. A name that the keyboard knows is still put right.

Test:
- In Russian type "и Зорблат Привкт " with both capitals: both words stay as typed.
- In Russian type "и Привкт ": it still becomes "Привет".
- In English type "with Zorblat Londom ": the last word still becomes "London".

Watch for:
- A typo in a word with a capital that now stays because the word before it is unknown.
