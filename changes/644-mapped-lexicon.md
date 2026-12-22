title: Internal: dictionaries are read from a prepared file and take far less memory
issue: 644
---
An internal change with nothing new to see: each language's word list is prepared when the app is built and read straight from a file instead of being kept in the app's memory, so a loaded Russian dictionary takes about 38 MB less memory, English about 23 MB less and Hebrew about 18 MB less. Corrections and suggestions are exactly the same. The app download grows by about 15 MB, the prepared files of the three languages.

Test:
- Type in Russian, English and Hebrew as usual, and switch between them. Check that corrections and suggestions behave as before.
- After the update, switch to each language once: the first load of a language copies its file and may take a moment longer; later loads should be as quick as before or quicker.

Watch for:
- A word the keyboard knew that is now underlined or changed.
- A language that does not correct at all after a switch.
