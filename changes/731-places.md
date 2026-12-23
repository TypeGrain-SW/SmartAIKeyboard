title: Russian place names are known in every case, with their capitals
issue: 731
---
The keyboard now knows countries, regions, rivers, mountains, big cities and the towns of Israel in Russian, in every case form ("Екатеринбурге", "Хайфе", "Ашдода", "Тель-Авиве"), and writes them with their capital. It no longer corrects them into another word. It also knows the common adjectives and the words for the people of those places ("екатеринбургский", "хайфский", "минчанин"), in lower case. A place that is an ordinary word as well ("орёл", "белая", "мирный") is only offered on the strip. A form that a slip of a very common word types more often than people mean it ("Обь" of "об") is not added yet. A few names people in Israel use every day ("Шмуэль", "Меир", "Ханна", "Ури") are known now as well.

Test:
- In Russian, type `живу в екатеринбурге` and press Space: `Екатеринбурге`.
- Type `я в хайфе` and press Space: `Хайфе`.
- Type `приехал из ашдода` and press Space: `Ашдода`.
- Type `в хацфе` and press Space: `Хайфе`.
- Type `это хайфский` and press Space: `хайфский` stays.
- Type `и орел` and press Space: `орел` stays, and `Орел` is offered on the strip.
- Type `позвони шмуэлю` and press Space: `Шмуэлю`.

Watch for:
- A place put in with a capital where an ordinary word was meant.
- A place corrected into another word, or a typo corrected into a place.
