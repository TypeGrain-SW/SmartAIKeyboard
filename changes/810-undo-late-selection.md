title: A letter after Undo no longer types over a word when the phone is slow
issue: 810
events: undo_tap, redo_tap
---
Undo and Redo first select the text they change, then put the cursor where the step leaves it. When the phone was busy and the news of that cursor came late, the keyboard took the selection for one you made: after one more letter and another Undo, a word came back selected and the next letter typed over it. Now a selection is taken as yours only when nothing of the keyboard's own is still to be reported and the field was not read since. And when Undo of a correction cannot read the field in time, it does nothing and the correction stays to take back with the next Undo.

Test:
- Type a word in the middle of a text, tap Undo, type a letter, tap Undo again, and type another letter: it goes in at the cursor and no word is replaced.
- Select a word, type over it and tap Undo: the word comes back selected.
- Type a typo and Space, then tap Undo: the typo comes back.

Watch for:
- A letter after Undo that replaces a word you did not select.
