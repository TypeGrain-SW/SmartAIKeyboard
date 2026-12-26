title: Shift + Delete deletes the selection the app reported, also where the app answers wrong
issue: 843
---
Some apps answer the keyboard's question "what is selected?" from an old copy of the text, or always with no selection. There, Shift + Delete with text selected deleted the letter, word or sentence after the selection instead of the selection itself. Now, when the app has already reported the selection and the keyboard has changed nothing since, Shift + Delete trusts that report and deletes the selection, as Delete does.

Test:
- Type "one two three four", select "wo", press Shift + Delete: "one t three four".
- The same with Shift + a held Delete that speeds up to words and to sentences: only the selection goes.

Watch for:
- Shift + Delete that deletes text next to a selection rather than the selection.
