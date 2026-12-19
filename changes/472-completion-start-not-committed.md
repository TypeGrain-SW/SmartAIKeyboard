title: A rare word that is only the start of the word you are typing no longer goes in
issue: 472
events: word, undo
---
When the letters typed read best as the start of a longer, far more common word, a rare word that is only that start no longer replaces them on its own: `ьоль`, with ь hit near т, meant `только` but became `толь`. Space now keeps the letters or puts in a word offered above the keyboard, with `только` first there.

Test:
- In Russian, type `ьоль`, hitting ь on its left edge next to т, and press Space. Check that it does not become `толь`: it stays, or becomes a word that was shown above the keyboard.
- Type `детей ьоль` the same way and check the same.
- Type `толь` exactly and press Space: it stays as typed.

Watch for:
- A word one key off that is no longer put right and was before.
