title: Picks and undos teach the keyboard more carefully
issue: 502
events: learn_fix, learn_undo, learn_pick_skipped
---
Picking another word follows the same rules as editing it by hand.
Undo also takes back the letter slips learned from that fix.
Only a missed suggestion can make automatic corrections bolder.

Test:
- Pick `не` for `но` while typing and again with the cursor in the word. Check that `но` stays unchanged next time.
- Undo a learned correction and check that it stops coming back.
- Turn auto-correct off, fix a typo and send. Turn it back on and check that it is no bolder.
