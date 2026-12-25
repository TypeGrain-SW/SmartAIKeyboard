title: Undo and Redo of a correction teach nothing wrong when the phone is slow
issue: 797
events: undo_tap, redo_tap, learn_undo
---
When the phone was busy and the news of the cursor came late, Undo of a correction followed by Redo could teach the keyboard that you rejected the correction, and the next word could be cut into pieces and left uncorrected. Undo puts the cursor where Space had put it, and the keyboard took the late news of that Space for Undo's own, and the selection Undo makes for a place you tapped. Now the keyboard tells its own cursor places apart in the order it made them, so Undo and Redo teach nothing and the next word is corrected as usual. Undo alone, kept by the next Space, still counts as one rejection.

Test:
- Type a word with a typo and Space so it is corrected, tap Undo, then Redo, and type a word with a typo and Space: the correction stays and the new word is corrected too.
- Type a word with a typo and Space, tap Undo, then Space and another word: the typo stays as you typed it, and the next word is corrected.
- Do the same in Russian after a word corrected at its period with a stray letter after it ("щачем.ю ").

Watch for:
- A correction no longer made after Undo and Redo of it.
- A word typed right after Undo or Redo left uncorrected.
