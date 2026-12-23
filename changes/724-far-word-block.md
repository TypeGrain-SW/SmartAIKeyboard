title: A typo is fixed when a word too far away is the best match but a near word follows it
issue: 724
---
When the best match for a mistyped word is too far away to be put in on its own, the keyboard no longer stops there. If a word one near-key slip away leads the typed word clearly, it is judged in the usual way: it goes in when it leads the other close words, and the typed word stays as a close call when two near words are equally likely. Words that are only far away still stay as typed.

Test:
- In Russian, type `печеой` where the `к` was hit near the edge of the `е` key and press Space: `печкой`.
- Type `коччит` after `не` and press Space: it stays `коччит`.

Watch for:
- A rare word corrected into a similar common word.
- A typo that stays as typed although only one near word fits.
