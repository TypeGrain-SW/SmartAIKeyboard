title: A rare word that only barely reads as two words is no longer split
issue: 551
---
When a word the dictionary does not know reads as two words that are never seen together, such as `activewear`, the keyboard puts the space in only when the two words are clearly the better reading. Otherwise the word stays as typed, and the two words are offered first above the keyboard. Missed spaces in common pairs are put back as before.

Test:
- In English, type `ok,` and then `activewear`, and press Space. Check that the word stays as typed, with `active wear` first above the keyboard.
- Type `ofthe` in English, `приветкак` in Russian and `תודהרבה` in Hebrew. Press Space after each and check that the keyboard separates the two words.

Watch for:
- A missed space between two words that is no longer put back on its own.
