title: Faster delete: slide up on Delete for sentences, and holding Delete speeds up
issue: 406, 407
events: settings_typing
---
Hold Delete and slide up: each key row of travel selects one more sentence back from the cursor, and sliding down again selects fewer; the release deletes them. Left still selects words; from one row up the sentences take over. Holding Delete without sliding now speeds up: letters first, then after about 1.5 s (or 15 letters) whole words, then after 2 s more whole sentences, with a firmer tick at each change. One Undo gives back everything a slide or a hold deleted. Settings > Typing > Faster delete while holding (on by default) keeps the letter-only repeat when off.

Test:
- Type three sentences, hold Delete and slide up one row: the last sentence is selected; two rows: two. Slide down again: fewer. Release: they are deleted.
- Slide up, then back onto Delete, or above the keys: nothing is deleted and the cursor is back where it was.
- Hold Delete on a long text without sliding: letters, then words, then sentences go; let go at any stage and it stops at once.
- After a hold or a slide, tap Undo on the toolbar: all the deleted text comes back in one step.
- Tap Shift, put the cursor at the start of the text and hold Delete: it deletes forward, letters, then words, then sentences.
- Do the same in Russian and Hebrew, and with `т.е.` or `e.g.` in a sentence.
- Turn off Settings > Typing > Faster delete while holding and hold Delete: only letters go, as before.

Watch for:
- A hold that goes too fast to let go in time, or a stage change that comes too early or too late.
- A sentence that ends too soon at an abbreviation (`Mr.`), or a slide up that cancels while the finger is still on the keys.
- Undo that gives back only part of what a hold deleted.
