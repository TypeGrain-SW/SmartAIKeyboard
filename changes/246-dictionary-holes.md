title: Missing forms of known words are added, so their typos get a correction
issue: 246
---
The word lists gain the forms they lacked while keeping their other forms: about 63,000 Russian words, plus a few hundred English and Hebrew ones.
Each one counts as one of the rarest words, never more common than the forms it was found from, so common typos still go to common words.

Test:
- Type `безнаказанось` and press Space: it becomes `безнаказанность`.
- Type `безнаказаностси` and press Space: it becomes `безнаказанности`, the closer form of the same word.
- Type `не замерзни` and press Space: `замерзни` stays as typed.

Watch for:
- A typo of an everyday word that now stays as typed or turns into a rare word.
- A word in the strip that is not a real word.
