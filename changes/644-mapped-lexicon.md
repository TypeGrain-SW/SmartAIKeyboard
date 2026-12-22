title: Internal: dictionaries are read from a prepared file and take far less memory
issue: 644
---
An internal change with nothing new to see: each language's word list is now prepared when the app is built and read straight from the app's file, so a loaded Russian dictionary takes about 47 MB less memory and an English one about 25 MB less, and a language loads faster. Corrections and suggestions are exactly the same.

Test:
- Type in Russian, English and Hebrew as usual, and switch between them. Check that corrections and suggestions behave as before.
- Switch to a language you have not used since the update and check that it is ready quickly.

Watch for:
- A word the keyboard knew that is now underlined or changed.
- A language that does not correct at all after a switch.
