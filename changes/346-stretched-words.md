title: Drawn-out words like "nooo" and "Даняяя" stay as typed
issue: 346
---
A word drawn out on purpose by repeating its last letter ("nooo", "yesss", "дааа", "Даняяя", "כןןן") is no longer replaced with a different word, and it is never learned as a new word: it counts as the word it draws out ("no", "да", "Даня"), which the suggestions still offer first.
Three or more of the same letter at the end always count as drawn out. A doubled last letter counts only on a word of one or two letters ("Баа", "noo"), unless the doubled spelling is a common word of its own ("too", "see"). A run inside a word ("helllo") and a doubled last letter on a longer word ("ссылкаа") are still corrected as typos.

Test:
- In a Russian chat, type `Даняяя` and press Space: it stays `Даняяя`, and `Даня` is offered first in the suggestions.
- Type `ну дааа`, `Баа`, and in English `nooo`, `yesss`, `sooo`, and in Hebrew `כןןן`: each stays as typed.
- Type `helllo` and press Space: it becomes `hello`. Type `ссылкаа`: it becomes `ссылка`.
- Type `too`, `see`, `книжка`, `ссора`: they stay as typed.

Watch for:
- A word ending in a doubled or tripled letter by accident that is now left as typed.
- Drawn-out spellings showing up on the dictionary page.
