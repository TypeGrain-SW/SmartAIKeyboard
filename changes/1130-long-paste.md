title: Pasting a very long text no longer holds the keyboard
issue: 1130
---
After pasting a very long text the keyboard waited, inside the tap, for the app to finish putting it in. Now it reads nothing until the app says it has done so.

Test:
- Copy a very long text (many screens) and paste it from the clipboard panel: the keyboard answers at once.
- Tap Undo right after such a paste, with a text shorter than 10,000 characters: the field is as it was before.
- Type a word right after the paste: the capital and the correction work as usual.

Watch for:
- Shift or suggestions that stay wrong after a long paste.
