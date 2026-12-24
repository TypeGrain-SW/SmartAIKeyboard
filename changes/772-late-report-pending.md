title: Undo and Backspace still take a correction back when the phone is slow
issue: 772
events: undo_tap
---
When the phone was busy and the app's news about the cursor came two keys or more late, a correction could not always be taken back. Backspace right after Space deleted the space instead of bringing back what you typed, Undo in the toolbar did nothing, and the space after a comma, the joining of a split word and the late check of a word typed before the dictionary was ready could be lost. The keyboard took the late news of its own Space for a tap. Now, while one of these is waiting, it checks where the cursor is; if it is where its own typing left it, nothing is lost. A tap on a place its own typing went through is still a tap: a letter typed there gets no stray space from a comma typed after it. With news on time, one thing changes: after Undo in the toolbar, the word put back counts as a rejected correction only once you keep it, so Undo and then Redo teaches the keyboard nothing.

Test:
- Type quickly «a i» and Space, then press Backspace at once: «i» comes back as typed.
- Type a typo and Space quickly, then tap Undo in the toolbar at once: the typo comes back.
- Type a typo and Space, tap Undo, then Redo, and type on: the same typo is still corrected in that field.
- Type «hello,» and a word quickly: the space after the comma is still added.
- Type «so,» quickly, tap before the comma at once and type a letter: it goes there, with no space before it.

Watch for:
- Backspace that deletes the space after a correction instead of taking the correction back.
- `undo_tap` events with what = composing right after a correction.
