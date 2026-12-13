title: No crash when Android stops the keyboard, and its last learning is saved
issue: 400
---
When Android closed the keyboard while a text field was open, the keyboard could crash, and what it had just learned from the text was lost.

Test:
- Type a few messages in a chat app, then switch to another keyboard and back.
- Type again in the chat app; the words you used before are still suggested.

Watch for:
- A crash report naming CorrectorRepository or RejectedExecutionException.
- Words learned in the last message before the switch that are missing afterwards.
