title: Russian first names and their short forms are known in every case, with their capitals
issue: 725
---
The keyboard now knows the common Russian first names and the short forms people call each other by ("Юля", "Дима", "Серёжа", "Аркаша"), in every case form ("Юле", "Диме", "Серёжу"), and writes them with their capital. It no longer corrects them into another word. A name that a slip of a very common word types more often than people mean it ("юля" of "для", "сеня" of "меня") is not added yet, so the keyboard treats it as before. A name that is an ordinary word as well ("поля", "соня", "тема") is only offered on the strip, unless the sentences show the name clearly wins. The list also has a few places and well-known people's surnames ("Урал", "Лукашенко") and a few brands ("Старлинк", "Starlink").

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
