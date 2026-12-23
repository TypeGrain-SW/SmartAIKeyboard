title: Russian first names and their short forms are known in every case, with their capitals
issue: 725
---
The keyboard now knows the common Russian first names and the short forms people call each other by ("Юля", "Дима", "Серёжа", "Аркаша"), in every case form ("Юле", "Диме", "Серёжу"), and writes them with their capital. It no longer corrects them into another word, except a name one key from a very common word: `юля` typed in lower case, or at the start of a sentence, still becomes `для` for now. A name that is an ordinary word as well ("поля", "соня", "тема") is only offered on the strip. Some sure names ("Урал", "Лукашенко") and a few brands ("Старлинк", "Starlink") are known too.

Test:
- In Russian, type `позвони юле` and press Space: `Юле`.
- Type `скажи диме` and press Space: `Диме`.
- Type `напиши серёже` and press Space: `Серёже`.
- Type `живу на урале` and press Space: `Урале`.
- Type `это длч` and press Space: `для`.
- Type `на поля` and press Space: `поля` stays.

Watch for:
- A name put in with a capital where an ordinary word was meant.
- A name corrected into another word, or a typo corrected into a name.
