title: The AI model stays loaded between Translate, the fixes and the panel
issue: 645
events: llm_load, tool_translate, tool_fix_errors
---
The on-device AI model now stays loaded for 15 minutes after the last request of any feature (5 on a warm phone), also while the keyboard hides; a warmer or cooler phone no longer loads it again.

Test:
- In a chat, translate a message, send it, then use Fix errors on the next one, then translate again.
- Only the first request shows that the AI model is loading.
- On a cool phone, wait 10 minutes and run one more: it starts without loading.

Watch for:
- The phone staying warm or slow while the keyboard is closed.
- A request 15 minutes or more after the last one (5 on a warm phone) that does not show the loading step, also when the screen was off meanwhile.
- Other apps starting from scratch more often while the AI model is loaded.
