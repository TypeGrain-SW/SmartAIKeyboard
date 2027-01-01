title: A slide on Delete right after a tap deletes before the cursor
issue: 792
---
A slide on Delete right after a tap in the text could take letters after the cursor when the app was slow to tell the keyboard about the tap. It now takes the words before the cursor.

Test:
- Type a few words, tap inside one of them and slide left on Delete at once: the letters before the cursor are selected, then deleted.
- Tap Undo: they come back.

Watch for:
- A slide on Delete that shows nothing selected, or feels slower than before.
