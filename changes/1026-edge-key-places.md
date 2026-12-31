title: The keyboard knows better where the keys of the last letter row are
issue: 1026
---
Autocorrect counted Shift and Delete as wider keys than the keyboard draws, so it had the letters between them in slightly wrong places. Now it has them where you see them, and slips on that row are read by the right neighbours.

Test:
- Type a few sentences fast in English and in Russian, with words that use the last letter row ("maximum", "zebra", "часто", "мысль"). Slips on these letters are put right as before or better.
- Turn on Large keys for low vision and turn the Number row off: corrections work as before.
- Type in Hebrew: nothing changes there.

Watch for:
- A letter of the last row changed to a neighbour you did not mean.
