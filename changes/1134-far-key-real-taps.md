title: "תודח" becomes "תודה" also with taps a little off the middle of the keys
issue: 1134
---
The fix for a short word with one letter far from its key held only when every tap was exactly in the middle of its key. Now it holds with real taps too: at the start of a message "תודח" becomes "תודה", not "תודיע".

Test:
- In Hebrew, at the start of a message, type "תודח" and a space, a few times and not too carefully: it becomes "תודה".

Watch for:
- A word with a letter missing or doubled that now becomes another word of the typed length.
