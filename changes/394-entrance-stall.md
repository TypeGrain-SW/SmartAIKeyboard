title: Keys appear promptly if the entrance animation stalls
issue: 394
---
If the animation freezes as the keyboard opens, the keys snap into place after about a tenth of a second.

Test:
- Turn on the keyboard's entrance animation and open a chat in Telegram.
- Tap the message field, hide the keyboard and open it again several times.
- Repeat in another app and try typing as soon as the keyboard opens.

Watch for:
- Keys that stay faded or missing, or a first tap that fails to type.
- A busy main thread can occasionally cut a healthy entrance short. The keys should snap into place.
- An entrance_stall event with phase noSecondFrame when the animation stops after one frame.
