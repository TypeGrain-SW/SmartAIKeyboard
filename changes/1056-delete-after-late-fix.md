title: Delete right after a late correction only deletes
issue: 1056
---
A word can be corrected a moment after it was typed, for example while the dictionary was still loading.
Delete pressed in the first 0.7 seconds after that no longer brings the typo back: it only deletes. Later
it takes the correction back as before, and the Undo button does so at once.

Test:
- Clear the app from memory, open a chat and at once type a word with a typo and a space. Press Delete the moment it is corrected: only the space goes.
- The same, but wait two seconds before Delete: the word comes back as you typed it.

Watch for:
- Delete right after the space that corrected a word: it still brings back what you typed, at once.
