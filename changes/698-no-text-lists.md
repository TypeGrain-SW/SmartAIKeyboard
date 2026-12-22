title: Internal: a smaller app download; dictionaries read into memory when the phone is full
issue: 698
---
An internal change with nothing new to see: the app no longer carries the text of its dictionaries and word pairs, only the prepared files made from them, so the download is about 12 MB smaller. Corrections and suggestions are exactly the same. When the phone has no room to copy a prepared file, the keyboard reads it into memory instead: as before, the language works, using more memory until the next start. If a dictionary in the app itself is damaged, typing still works, without corrections and suggestions for that language, and the keyboard says so once.

Test:
- Type in Russian, English and Hebrew as usual, and switch between them. Check that corrections and suggestions behave as before.
- About > Open source still lists the word lists and word pairs with their licenses.

Watch for:
- A language that does not correct at all, with or without the message about its dictionary.
- A language switch that is slow every time on a phone that is nearly full.
