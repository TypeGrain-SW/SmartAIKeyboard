title: Correctly typed words, acronyms and names are kept
issue: 108
---
Autocorrect no longer changes a word you typed right just because another word is more common or fits the words around it better. Words in capitals (acronyms) are never changed, a capitalised word in the middle of a sentence is changed only when the typo is obvious, and in Hebrew a word is not changed by adding or dropping a prefix letter. The corrections are still shown above the keyboard.

Test:
- In the middle of a sentence, type `GOP` and press Space: it stays.
- In Russian, in the middle of a sentence, type `Осакой` and press Space: it stays, and `Собакой` is shown.
- In Hebrew, in the middle of a sentence, type `הישיבה` and press Space: it stays.
- Type `hrllo` and press Space: it still becomes `hello`.

Watch for:
- A clear typo of a common word no longer being fixed, especially in the middle of a sentence.
- A word typed in capitals (Caps Lock on) with a typo staying as typed: this is expected now; pick the fix from the suggestions.
