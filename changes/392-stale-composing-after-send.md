title: A letter typed right after the app's Send doesn't bring the sent word back
issue: 392
events: word_lost
---
When you typed a word with no space after it, tapped the app's Send and typed the next letter very quickly, the sent word could come back into the empty field with the new letter on it ("glorp" sent, then "glorpx" in the field). Now the keyboard checks that the word is still in the field before it types on it. If the word is gone, the new letter starts a new word. This also covers Space and punctuation typed right after Send, and a tap elsewhere in the text followed quickly by a letter: the letter goes where you tapped.

Test:
- In a chat app, type a word with no space after it, tap Send, and type a letter at once. Check that the field holds only the new letter.
- Do the same with Space or a comma right after Send: the sent word doesn't come back.
- Type normally for a while: words, suggestions, corrections and Shift work as before, and typing is as fast.

Watch for:
- A word you are typing that suddenly stops being underlined and is split in two (a `word_lost` event in the log when nothing was sent or tapped).
- Slower typing in chat apps.
