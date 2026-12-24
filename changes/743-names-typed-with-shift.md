title: A Russian name typed with Shift inside a sentence stays
issue: 743
---
Some Russian first names and town names are more often a slip of a common word than meant ("Юля" for "для", "Сеня" for "меня", "Илут" for "идут"), so the keyboard does not know them and fixes them into that word. Now such a name stays where you typed its capital yourself with Shift in the middle of a sentence: 113 forms of 42 names. Typed in lower case, at the start of a sentence, with the capital auto caps put in (after a period, or in a field that capitalises every word) or with Caps Lock, the word is fixed as before. A form that is also a slip of a word people often write with a capital inside a sentence, as the polite "Вами" and "Вашей", is not among them. Typing such a name many times does not teach the keyboard its lower-case form.

Test:
- In Russian, in an empty field, type `и `, press Shift, type `юля` and press Space: `И Юля` stays.
- Type `это юля тебя` and press Space: `Это для тебя`.
- Type `Да. ` and then `юля` with the capital auto caps gives it, and press Space: `Для`.

Watch for:
- A slip of a common word with a capital typed by hand inside a sentence that is no longer fixed.
- One of these names changed after the next word is typed.
