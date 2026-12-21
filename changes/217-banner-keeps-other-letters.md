title: ASCII art keeps Hebrew words and emoji as they are instead of leaving them out
issue: 217
---
A word the banner font cannot draw, even in Latin letters (Hebrew, an emoji), now stays as plain text on its own line between the banners.
Russian is still drawn in Latin letters.

Test:
- Type "hello שלום עולם", open Translate and pick ASCII art: Standard in the To menu.
- Check for a "hello" banner, then the line "שלום עולם".
- Type only Hebrew and pick ASCII art: Big. Check that the text comes back as it is.

Watch for:
- Hebrew or emoji that disappear from the answer.
- A Latin word drawn as plain text.
