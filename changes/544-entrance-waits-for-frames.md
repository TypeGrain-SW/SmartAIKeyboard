title: The keyboard's entrance plays when it opens, instead of being cut short
issue: 544
---
The entrance animation now waits for the keyboard to appear on screen before it plays. It is no longer ended after a tenth of a second, so the keycaps snap on each time the keyboard opens.

Test:
- Turn on the keyboard's entrance animation and open a chat in Telegram.
- Tap the message field, hide the keyboard and open it again several times.
- Repeat in two or three other apps, and try typing as soon as the keyboard opens.

Watch for:
- An entrance that does not play, or keys that pop in at once with no snap.
- Keys that stay faded or missing, or a first tap that fails to type.
- entrance_stall lines in a debug log: there should be almost none. Each line now says how many frames came while it waited (vsyncs) and how many entrances the keyboard had played (played).
