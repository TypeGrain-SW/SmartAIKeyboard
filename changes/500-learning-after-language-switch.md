title: Switching languages keeps word choices separate from typos
issue: 500
events: learn_fix
---
Changing one word to another before switching languages no longer teaches a false correction.

Test:
- Type `но` in Russian, change it to `не`, switch to English and send. Repeat in a new message.
- Switch back to Russian and check that typing `но` and a space keeps `но`.
