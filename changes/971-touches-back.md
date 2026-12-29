title: A word interrupted by a slow app keeps its touches
issue: 971
---
On a slow phone the app may tell the keyboard about the cursor late. The word being typed then goes on as one word.
A word picked up again where it was typed keeps where its keys were hit, so a sure name such as "Юля" stays.

Test:
- Type a name such as "Юля" with Shift inside a sentence, on a slow phone or in a slow app: it stays on Space.
- Type a word, tap elsewhere, tap back at its end, type on: the word is corrected as before.
Watch for:
- A letter typed right after a tap that goes to the wrong place.
