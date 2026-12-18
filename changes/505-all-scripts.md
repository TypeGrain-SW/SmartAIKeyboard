title: A space pressed instead of a letter follows the active keyboard layout
issue: 505
events: merge
---
When a space splits a word, the keyboard checks the letters near the space bar on the current layout. It can also tell Korean syllables and other previously indistinguishable characters apart when judging unfamiliar words.

Test:
- In Russian, type `спаси о` and press Space. Check that it becomes `спасибо`.
- Switch to English, type `hel lo` and press Space. Check that it becomes `hello`.

Watch for:
- Two words joined by mistake or a letter inserted from a different layout.
