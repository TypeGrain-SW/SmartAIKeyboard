title: Undo and Redo: sent messages stay gone, selections and quick typing undo right
issue: 381
events: undo_tap, redo_tap
---
Undo and Redo on the toolbar now get it right in the cases a review found:
- A message sent with the app's own Send button never comes back with Undo, even when Backspace was the last key before Send.
- Select all, then Undo: the field is no longer taken for an empty one, so nothing is lost and no words are forgotten for learning.
- Typing over a selection is an Undo step of its own: Undo brings back the text that was selected, selected again, and nothing more.
- A word ended with a space, a paste or an emoji stays its own step even when the next key comes very fast.
- A key right after moving the cursor to the start of the field keeps the earlier steps.
- In apps whose editor keeps the word underlined, Undo replaces only its own step's text.
- Undo of a correction is greyed out in fields where it could not work, instead of doing nothing.

Test:
- In a chat app, type a message and send it with the app's Send button, then tap Undo: the sent text does not come back. Do it again with a Backspace right before Send.
- Type two words, select all the text, then tap Undo: only the last word goes, and the rest stays.
- Type a word, select a few letters in the middle of it, type a letter over them, then tap Undo: the letters come back selected; a second Undo takes the word away.
- Type a word, a space and the next word quickly: Undo takes back one word at a time.
- Paste with the clipboard chip and type a letter right after: the first Undo takes back only the letter.
- Put the cursor at the start of a message and type a letter: Undo takes back only that letter.

Watch for:
- A sent message coming back after Undo.
- An Undo that takes back more than one word or the selected text and the word around it.
- Text or the cursor jumping after Undo or Redo.
- A slow key right after a space or a paste in a big text field.
