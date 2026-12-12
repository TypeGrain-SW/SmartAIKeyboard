title: A word made of a prefix and a known word is no longer split at the prefix
issue: 369
---
A word the dictionary lacks that is a prefix word and a known word written as one (Russian "над" and a verb, English "over" and a past tense) stays as typed when the two words never follow each other, instead of being split in two. The split is still shown above the keyboard. Glued words that do go together ("незнал" -> "не знал", "upthere" -> "up there") are still split.

Test:
- In Russian, type `надсказал` and press Space: it stays, and `над сказал` is shown above the keyboard.
- In English, type `overwanted` and press Space: it stays, and `over wanted` is shown.
- Type `незнал`, `надморем` and `вдоме` in Russian and `upthere` in English, each followed by Space: each is split in two.

Watch for:
- Two glued words that should have been split staying as one word, especially after "по", "за", "на", "от" or "не".
