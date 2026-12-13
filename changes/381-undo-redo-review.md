title: Undo and Redo: sent messages stay gone, selections and quick typing undo right
issue: 381
events: undo_tap, redo_tap
---
A message sent with the app's own Send button, or by Enter in an app that sends on it, never comes back with Undo, even when the next letter comes right after; select all, then Undo, no longer counts as an empty field.
Typing over a selection or where the cursor was moved is a step of its own, and a word, paste or emoji stays its own step even when the next key comes fast; Undo replaces only its own text, also in editors that keep the word underlined.
Undo of a correction is greyed out in fields where it could not work, instead of doing nothing.

Test:
- In a chat app, type a message and send it with the app's Send button, then tap Undo: the sent text does not come back. Do it again with a Backspace right before Send.
- Type two words, select all the text, then tap Undo: only the last word goes, and the rest stays.
- Type a word, select a few letters in the middle of it, type a letter over them, then tap Undo: the letters come back selected; a second Undo takes the word away.
- Type a word, a space and the next word quickly: Undo takes back one word at a time.
- Paste with the clipboard chip and type a letter right after: the first Undo takes back only the letter.
- Put the cursor at the start of a message and type a letter: Undo takes back only that letter. Do the same at the start of the word just typed.
- In an app that sends on Enter, type a message and press Enter, then tap Undo: the sent text does not come back.
- Select all the text and press Delete (or Cut in the editing panel), then tap Undo: the text comes back. Delete a word letter by letter, or with the word Delete, then Undo: it comes back too. Holding Delete across spaces down to an empty field may leave nothing to undo: that is expected.

Watch for:
- A sent message coming back after Undo.
- An Undo that takes back more than one word or the selected text and the word around it.
- Text or the cursor jumping after Undo or Redo.
- A slow key right after a space or a paste in a big text field.
- Undo greyed out after typing in an app that changes text by itself (its own emoji, formatting).
