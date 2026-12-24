title: A long word with a dropped double letter and two near slips is fixed
issue: 704
---
In a word of nine letters or more, a double letter typed only once no longer counts as a slip when the keyboard decides whether a correction is too far away to go in on its own. "заоегистрировпные" now becomes "зарегистрированные" (the "н" lost, and two keys next to the right ones). Shorter words, and words with three real slips, are judged as before.

Test:
- In Russian, type `заоегистрировпные` (two keys next to the right ones and one н of the double left out) and press Space: `зарегистрированные`.
- Type `опогень` and press Space: it stays as typed (eight letters, "оппонент" is not put in).

Watch for:
- A rare long word with a double letter changed into a similar common word.
