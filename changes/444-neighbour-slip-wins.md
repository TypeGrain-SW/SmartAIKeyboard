title: A word with only near-key slips beats a frequent word with a letter dropped or added
issue: 444
events: word, undo
---
An unknown word was sometimes replaced by a more frequent word that needs a letter dropped or added, even when a word of the same length needed only slips to neighbouring keys. Now such a longer or shorter word must lead the near-key word clearly, by more for each extra slip; otherwise the near-key word wins.

Test:
- In Russian, at the start of a message type `Жемть` and press Space. Check that it becomes `Жесть`, not `Есть`.
- At the start of a message type `Сесьоам` and press Space. Check that it becomes `Сестрам`, not `Сестра`.
- Type `пожлуйста` and press Space. Check that it still becomes `пожалуйста`.

Watch for:
- A word with a letter left out or typed twice that was fixed before and is now turned into a rarer word of the typed length, or left as typed.
