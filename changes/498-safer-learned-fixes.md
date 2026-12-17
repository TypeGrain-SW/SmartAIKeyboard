title: Safer corrections for short words and dictionary words
issue: 498
events: word, learn_fix
---
Short words and words already in the dictionary stay suggestions when you change them.
The keyboard still learns repeated typos from separate messages.

Test:
- Change `е` to `не` and `это` to `эту` in several messages. Check that Space keeps `е` and `это`.
- In two messages, correct `прювкт` to `привет`. Check that Space fixes it next time.
