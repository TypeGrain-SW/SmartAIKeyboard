title: A stray letter after a period no longer takes the correction back for good
issue: 774
events: address_dropped
---
A word corrected at its period goes back to what you typed when a letter follows the period, since the text may be an address or a file name. Now the correction comes back when the text turns out to be none: when you delete the letters after the period again, or when what follows ends as one Russian or Hebrew letter, with Space, Enter, a comma, `!` or `?` (that letter was a slip next to the period, so it stays).
Real addresses (`site.ru`, `name.p`), abbreviations (`т.е.`, `и.о.`) and two or more letters after the period stay as typed. The toolbar's Undo takes the correction back again in one step.

Test:
- With the Russian keyboard, type `щачем.` and check that it shows `зачем.`. Type `ю`: the word goes back to `щачем.ю`. Delete the `ю` and check that `зачем.` is back.
- Type `щачем.ю` and Space. Check that the text is `зачем.ю `. Tap the toolbar's Undo and check that it is `щачем.ю ` again.
- Type `т.е `, `и.о.` and `щачем.рф ` and check that they stay as typed.
- With the English keyboard, type `teh.ru ` and check that it stays as typed.

Watch for:
- A word after a period that changes where you meant an address, or a correction that does not come back after a stray letter.
