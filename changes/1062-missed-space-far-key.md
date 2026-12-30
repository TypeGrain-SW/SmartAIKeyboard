title: A missed space wins over a word with a far key
issue: 1062
---
Two words that often go together, typed without the space, now get the space even when a common word is close.
"теже" becomes "те же", no longer "тебе": every key was right, only the space was missing.
"теде" still becomes "тебе", with "те же" next to it on the strip.

Test:
- Russian: type "теже" at the start of a message and after "говорит": "те же" goes in.
- Type "таже": "та же". Type "тоже" and "туже": they stay.
- Type "теде": "тебе" goes in, and "те же" is on the strip.
- English: type "is samething": "same thing" goes in.

Watch for:
- A single word with one wrong key that now becomes two words. Undo brings it back.
