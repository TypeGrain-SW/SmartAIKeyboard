title: Words misspelled by their sound are put right
issue: 497
---
A word written the way it sounds, one vowel off (`дезайнер`, `спосибо`, `seperate`), is now put right even when the two letters' keys are far apart. Russian and English for now; a word the dictionary has stays as typed.

Test:
- Type `дезайнер` and press Space: it becomes `дизайнер`.
- Type `спосибо` and press Space: it becomes `спасибо`.
- Type `independant` and press Space: it becomes `independent`.
- Type `мера` and press Space: it stays.

Watch for:
- A correctly typed rare word or name being changed to a common word one vowel away.
- A word you meant being replaced at the start of a message where it was kept before.
