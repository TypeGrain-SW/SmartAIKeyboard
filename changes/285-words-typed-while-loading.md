title: Words typed while the dictionary loads are checked once it is there
issue: 285
---
A word finished while the language's dictionary was still loading is now checked as soon as it loads, and a typo in it is corrected in place if it is still one of the last two words before the cursor, exactly as typed.
Backspace right after such a correction puts back what you typed. The debug log says how long the dictionary took to load.

Test:
- Switch to another language and back to Russian, and at once type `привкт ` while the strip still says the dictionary is loading: once it loads, the word becomes `привет`.
- Do the same, then press Backspace right after the word changes: `привкт` comes back.
- Do the same, but type two more words before the dictionary loads: the first word stays as typed.

Watch for:
- A word changing that you had already moved past or edited.
- The cursor jumping, or text other than the word changing, when the dictionary finishes loading.
