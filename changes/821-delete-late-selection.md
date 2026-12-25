title: Delete and Enter take the text you selected while a word is still being typed
issue: 821
events: word_lost
---
When you selected text while a word was still being typed, and pressed Delete or Enter before the app told the keyboard about the selection, the keyboard went by where it had left the cursor: Delete took the last letter of the word you were typing and the selection stayed, and Enter went after that word. A slide on Delete took the word you were typing. Letters already went in place of the selection. Now Delete and Enter first check that the word is still right before the cursor, as letters do, so Delete deletes the selection and Enter takes its place; a slide on Delete does what it does once the app has reported the selection. They read the text no more often than before.

Test:
- Type a few words without Space at the end, select a word in the middle quickly, and press Delete: the selected word goes, the word you typed stays.
- Do the same with Enter: a new line takes the place of the selection.
- Type a word and press Delete and Enter as usual: they work as before.

Watch for:
- The last letter of the word you were typing deleted while other text was selected.
- Delete or Enter going somewhere other than the selection or the cursor.
