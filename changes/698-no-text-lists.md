title: Internal: a smaller app download; dictionaries read into memory when the phone is full
issue: 698
---
An internal change with nothing new to see: the app no longer carries the text of its dictionaries and word pairs, only the prepared files made from them, so the download is about 12 MB smaller. Corrections and suggestions are exactly the same. When the phone has no room to copy a prepared file (it keeps 2 % of its storage free, at least 16 MB and at most 500 MB), the keyboard reads the file into memory instead: the language works as before, and takes less memory than it did when it read the text (the whole Russian corrector about 60 MB instead of about 88). The file is tried again the next time the keyboard starts. If a dictionary in the app itself is damaged, typing still works, without corrections and suggestions for that language, and the keyboard says so once. If memory runs out while a language loads, the keyboard does not show that message: it loads the language again a little later (at a later text field, half a minute, 2 minutes and 10 minutes after each try, then at the next switch to that language).

Test:
- Type in Russian, English and Hebrew as usual, and switch between them. Check that corrections and suggestions behave as before.
- About > Open source still lists the word lists and word pairs with their licenses.

Watch for:
- A language that does not correct at all, with or without the message about its dictionary.
- A language switch that is slow every time on a phone that is nearly full.
