title: A real word that should be two is split once the next word shows it
issue: 190
events: split_back
---
When a word typed as one is in the dictionary but two words were meant, such as `какты` for `как ты`, the keyboard looks at it again once the next word is finished. It splits the word only when the two words fit the words on both sides far better than the word itself: `какты думаешь` becomes `как ты думаешь`. Backspace right after it puts back what was typed. Words that are often meant as one, such as `итак`, `потом`, `зато` or `into`, stay as typed.

Test:
- In Russian, type `ну, какты думаешь` and press Space. Check that it becomes `ну, как ты думаешь`, and that Backspace puts back `какты думаешь`.
- In English, type `creatures inthe sea` and press Space. Check that it becomes `creatures in the sea`.
- Type `итак, начнём`, `потом пойдём`, `зато быстро` and `атак было много`. Check that each stays as typed.
- In English, type `maybe we` and `went into the`. Check that they stay as typed.
- Type `user_какты думаешь` and press Space. Check that it stays as typed: a word glued to an identifier is never split.
- In English, type `itis inthe sea` and press Space. Check that it becomes `it is in the sea`, and that Backspace puts back `it is inthe sea`.

Watch for:
- A real word typed on purpose that is split in two.
- `атак вообще` still stays as typed: the debug log shows it as `split_back` with `why` `margin`.
