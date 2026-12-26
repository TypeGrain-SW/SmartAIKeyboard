title: Shift + Delete deletes the selection the app reported, also where the app answers wrong
issue: 843
---
Some apps answer the keyboard's question about the text around the cursor from an old copy of the text, or always with no selection. There, Shift + Delete with text selected deleted the letter, word or sentence after the selection instead of the selection itself. Now, when the app has reported a selection and the keyboard has changed nothing since, but that answer shows none, the keyboard asks the app once more for the selected text. If the selection is still there, Shift + Delete deletes it, as Delete does. If a tap has just dropped it, Shift + Delete deletes after the cursor as usual.

Test:
- Type "one two three four", select "wo", press Shift + Delete: "one t three four".
- The same with Shift + a held Delete that speeds up to words and to sentences: only the selection goes.
- Select "two", tap right after it and press Shift + Delete at once: "one twothree four". The same with Shift + a held Delete: the word or sentence after the cursor goes, "two" stays.

Watch for:
- Shift + Delete that deletes text next to a selection rather than the selection.
- Shift + Delete right after a tap that deletes the letter before the cursor, or a selection that is gone.
