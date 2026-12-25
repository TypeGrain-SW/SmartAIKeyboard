title: The keyboard writes a name with a capital the way you do
issue: 679
---
A name the dictionary does not have ("Zorbex", "Линар") that you write with a capital in the middle of a sentence in three messages, after different words, is written with it by the keyboard from then on, also when you type it in lower case. A word the dictionary knows ("will", "Вера", "Спасибо") never gets a capital this way, however often you write it with one. Undo a capital the keyboard put in and it stops doing that for the word. Deleting the word on the Learned words page forgets its capital too.

Test:
- In English, type and send `we met Zorbex today`, then `then we saw Zorbex again`, then `ask Zorbex about it`. Type `we met zorbex` and press Space: `Zorbex` is written.
- Press Backspace right after that and undo the capital: type `zorbex` the same way again and it stays in lower case.
- Type and send `ok Will it rain` a few times with different words before `Will`. Type `it will rain`: `will` stays in lower case.
- In Learned words, a name you write with a capital shows with it. Delete it there: it is gone from the list and goes to Removed.

Watch for:
- A word typed with a slip that turns into a name with a capital nobody wanted.
