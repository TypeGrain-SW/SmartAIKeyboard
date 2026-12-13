title: Undo and Redo at the right end of the toolbar
issue: 367
events: undo_tap, redo_tap
---
Two new buttons end the toolbar in every app: Undo takes back the last edit in the field, Redo puts it back, several steps each way.
They cover typed words, deletes, pastes, emoji, corrections and tool answers, also in apps whose fields have no undo of their own.

Test:
- Type three words, then tap Undo three times: the words go one at a time; Redo brings them back.
- Type a word with a typo and a space so it gets corrected, then tap Undo: only the correction goes, as Delete would.
- Delete a word with Delete, then tap Undo: it comes back.
- Paste the last copy (the clipboard chip) or add an emoji after typing: one Undo takes back only the paste or the emoji.
- Run Fix errors on a sentence, then tap Undo: the text before the fix comes back.
- Open another field: Undo and Redo are greyed out until you type.
- Send a message in a chat app, then look at Undo: the sent text does not come back.
- With TalkBack, touch a greyed-out Undo: it says there is nothing to undo.
- Switch the phone to Hebrew: Undo and Redo sit at the left end, their arrows mirrored.

Watch for:
- An Undo that takes back too much (several words) or too little (one letter).
- A pinned tool squeezed off the toolbar on a small phone.
- Text jumping or the cursor landing in the wrong place after Undo or Redo.
- A slow key in a big text field.
