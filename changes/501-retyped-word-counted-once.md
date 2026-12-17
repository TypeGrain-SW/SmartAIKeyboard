title: Retyping a word counts once per message
issue: 501
events: learn_fix
---
Several attempts to fix the same typo in one message now count as one correction.
Fixing it again in another message still helps the keyboard learn.

Test:
- Type `тв`, erase it and type it again, then replace it with `ты` and send.
- Check that only one correction was learned. Repeat in a new message and check for a second.
