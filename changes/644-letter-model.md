title: Internal: the dictionaries load faster and take less memory
issue: 644
---
An internal change with nothing new to see. How the letters of a language follow one another was counted again from the whole word list each time a dictionary was loaded. It is now in the prepared file of the language. Russian, English and Hebrew loaded together take about 20 MB less memory, and each loads faster. Corrections and suggestions are exactly the same. The app download grows by about 1.5 MB.

Test:
- Type in Russian, English and Hebrew as usual, and switch between them: corrections and suggestions are as before.
- After the update, use a downloaded language: its words are prepared once more by themselves, which takes some seconds, and then it corrects as before.

Watch for:
- A language that does not correct at all after the update.
- A word that is now changed where it was not before.
