title: A stray letter before a word no longer makes a hyphenated word: ahere is not a-here
issue: 586
---
When the letters you typed are a common word with one extra letter in front or behind (`ahere`, `ican`, `witha`), the keyboard no longer puts in a rare hyphenated word made of them (`a-here`, `i-can`, `with-a`). That word now has to win like any other reading, so you get a real word such as `here`, or your letters stay as typed. Hyphenated words that really are meant still come back: `tshirt` becomes `t-shirt`, `втретьих` becomes `в-третьих`.

Test:
- In English, type `ahere` at the start of a sentence and press Space. Check that it is not `a-here`.
- Type `he wore a tshirt` and press Space. Check for `t-shirt`.
- In Russian, type `ктото` and `втретьих` and press Space. Check for `кто-то` and `в-третьих`.

Watch for:
- A hyphenated word with a one-letter part (`x-ray`, `u-turn`) you meant that now stays joined.
