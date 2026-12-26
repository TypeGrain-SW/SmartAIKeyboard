title: Shift + Delete, Undo and Delete after a correction take a selection the app reports late
issue: 838
events: pick_up
---
When an app is busy, it tells the keyboard about a new selection late, after the next key. Then Shift + Delete deleted the character or word after the old cursor instead of the selected text ("one t[wo] three four" became "one twothree four"). Undo after a Delete that took such a selection often did not bring the text back. Delete right after a correction, with text selected since, took the correction back instead of deleting the selection. In an app so slow that the keyboard stops waiting for it, Delete could take one letter more than the selection. Now each of these does what it does when the report comes in time. Shift + Delete reads the field no more often than before. In such a very slow app, a Delete at the end of a word sometimes leaves the word closed instead of taking it back up to edit: the letter is still deleted, and the next letter you type takes the word up again.

Test:
- Type "one two three four", select "wo" in "two" and press Shift + Delete: "one t three four" is left. Do the same with Shift + Delete word and sentence.
- Select "ur" in "four", press Delete, then Undo: "one two three four" comes back. Do it with a word still being typed and with none.
- Type "a fsr " so it becomes "a far ", select the next word and press Delete: the selection goes and "far" stays. Do the same with Shift + Delete.
- In a slow app (a big document in a web editor), select the end of a word and press Delete: only the selection goes.

Watch for:
- Shift + Delete deleting after the cursor while text is selected.
- Undo after a Delete of a selection that does nothing, or brings back something else.
- A correction taken back by Delete while text is selected.
- In a slow app, a word at the cursor no longer underlined or corrected after Delete at its end.
