title: Internal: word pairs are read from the prepared file and take far less memory
issue: 687
---
An internal change with nothing new to see: the word pairs each language uses to judge a word by the one before it are now prepared when the app is built, in the same file as the word list, and read straight from it instead of being kept in the app's memory. A loaded Russian keyboard takes about 37 MB less memory, English about 35 MB less and Hebrew about 15 MB less, and a language switch no longer spends up to half a second reading the pairs. Corrections and suggestions are exactly the same. The app download grows by about 15 MB, and the prepared files the app copies to the phone grow from about 51 MB to about 109 MB for the three languages. A file is copied only when the phone keeps 2 % of its storage free besides (at least 16 MB, at most 500 MB). When the phone has no room for a prepared file, the language works as before and the file is tried again the next time the keyboard starts.

Test:
- Type in Russian, English and Hebrew as usual, and switch between them. Check that corrections, suggestions and fixes of two words typed together behave as before.
- After the update, switch to each language once: the first load of a language copies its larger file and may take a moment longer; later loads should be quicker than before.

Watch for:
- A word the keyboard knew that is now underlined or changed, or a correction that no longer fits the word before it.
- A language that does not correct at all after a switch, above all on a phone that is nearly full.
