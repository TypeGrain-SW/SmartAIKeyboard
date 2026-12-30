title: A copy no longer holds the keyboard for a moment
issue: 1079
---
After you copied something, the keyboard could stand still for about a third of a second.
Now it reads the copy and saves it in the background, and only shows it when that is done.
What is kept has not changed: passwords and private copies stay out.

Test:
- With the keyboard open, copy a long text and type at once: the keys answer without a pause.
- Copy two texts quickly, then open Clipboard: both are there, the last one first.
- Copy a picture: it shows above the keys and in Clipboard.
- Tap the copy above the keys: the newest copy is pasted.

Watch for:
- A copy that does not show above the keys or in Clipboard.
- A copy that shows again after you pasted it.
- A copy from a password field that is kept in Clipboard.