title: Faster keys in Telegram: one or two reads of the text per letter instead of 7-10
issue: 345
---
Each key reads the text around the cursor from the app once and shares it, instead of asking the app again for the corrector, the suggestions, emoticons and Shift.
In Telegram with power saving on, a letter waited about 110 ms for these reads; it should now take a fraction of that.

Test:
- Turn on power saving and debug mode, then type a few sentences in a Telegram chat: few keys are logged as slow_key, and a letter's ic_reads is 1 or 2.
- Type "good morning to you. " and check the suggestions, the correction on Space and that Shift turns on after the full stop.
- Type "a fsr " (it becomes "a far "), then press Delete: "a fsr" comes back.

Watch for:
- Suggestions, Shift or a correction that act on text that looks stale after the app changed the text itself (a draft, autofill, formatting, a sent message).
- A word picked up again in the wrong place after tapping into the middle of the text and typing at once.
