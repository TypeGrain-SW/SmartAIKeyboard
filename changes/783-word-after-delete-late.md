title: A word typed right after Delete is corrected in a busy app too
issue: 783
events: word, pick_up
---
When an app is busy, it can tell the keyboard where the cursor is only a few keys later. A word typed right after Delete in such an app was often not corrected: "on", Space, Delete, Space, "teh", Space left "teh". The keyboard took the app's late report of the Delete for a tap and ended the word before it could check it. Now the keyboard keeps the places its own Delete and the keys after it left the cursor, so their late reports no longer look like taps, and the word is corrected.

Test:
- In a busy app or a slow web page, type "on ", press Delete, then type " teh " quickly: "on the " is left.
- Type "on.", press Delete, then type " teh " quickly: "on the " is left.
- Type the same with an ordinary app: the result is the same as before.
- Type a word, tap elsewhere in the text, and type: the letters go where you tapped.

Watch for:
- A word typed right after Delete left uncorrected.
- Letters typed after a tap going to the old place.
