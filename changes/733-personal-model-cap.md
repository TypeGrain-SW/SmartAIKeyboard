title: A full learning table keeps what it learned instead of emptying itself
issue: 733
pr: 738
---
Once the keyboard has learned its maximum (20,000 words, 30,000 word pairs), a new word now drops only the least used tenth.
Before, at that point a few new words could empty the whole table, so everything learned from your typing was lost.

Test:
- Keep typing as usual: learned words and suggestions from your own typing should work as before.
- The limit itself needs months of typing to reach; the automatic tests check it.

Watch for:
- Suggestions from your own words getting worse after a long time of typing.
