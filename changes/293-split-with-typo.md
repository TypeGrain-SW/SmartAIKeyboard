title: A missed space is put back even when one of the two words has a typo
issue: 293, 384
---
When you miss a space and also mistype a letter in one of the two words, the keyboard now puts back both the space and the letter. It checks how well the two words fit together and with the word before them. Even on the Strong setting, a word the dictionary does not know is replaced only by a suggestion that scores higher than what you typed. This is part of #384: a word that a suggestion beats only narrowly (`виспер` -> `виппер`) is still replaced, and that stays open.

Test:
- Type `ofthw` in English, `Длятелефога` in Russian and `תודנרבה` in Hebrew. Press Space after each and check for `of the`, `Для телефона` and `תודה רבה`.
- Type `поставь сюдабысьрый` in Russian and press Space. Check that it becomes `поставь сюда быстрый`.
