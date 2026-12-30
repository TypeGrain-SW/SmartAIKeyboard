title: A word you took back with Undo is not changed again in that text
issue: 1078
---
After Undo, or Delete right after a correction, the word now stays when you type it again in the same field, also when you deleted it first.
An unknown word that several forms fit equally well is no longer replaced: "technologia" stays, with "technological" and "technologies" on the strip.

Test:
- English: type "technologia": it stays, the longer words are on the strip.
- Type a slip that gets corrected, take it back, delete the word, type the same again: it stays.
- Start in another field: the slip is corrected again.

Watch for:
- A slip that should be corrected and stays, in a field where you never took it back.