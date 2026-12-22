title: A rare word one key from a common word you type is fixed even after an undo
issue: 647
events: word, undo
---
A very rare word one key from a far more common word you type (`таи` for `там`) is put right again at the start of a message. Before, undoing any correction made the keyboard keep every such word with no word before it, however clearly you meant the common one. Now an undo only asks the common word for a clearer lead. Gentle autocorrect still keeps these words, and so does a word you have typed yourself.

Test:
- In Russian, type `там` a few times, undo a correction of another word, then type `таи` at the start of a new message and press Space: it becomes `там`.
- Add `таи` to your dictionary, then type it at the start of a message: it stays as typed.
- Switch autocorrect to Gentle and type `таи` at the start of a message: it stays as typed.

Watch for:
- A rare word you meant at the start of a message replaced by a more common word one key away.
