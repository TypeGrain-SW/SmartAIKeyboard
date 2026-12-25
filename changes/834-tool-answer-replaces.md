title: A tool's answer replaces the text even when the app is late to say where the cursor is
issue: 834
events: quick_fix, tool_style, tool_translate
---
Some apps tell the keyboard late where the cursor is. A tool tapped right after typing, a tap elsewhere or a deletion in such an app put its answer next to the text instead of in its place, or replaced the wrong word, and Fix errors right after typing said the field's text cannot be read. Now on Android 12 and newer the keyboard takes the place of the text from the app's own answer, so the answer replaces the text it was made from.

Test:
- Type a sentence and tap Fix errors at once: the sentence is fixed in place, not written twice.
- Type, tap into the middle of the text, then open Translate & style and Insert: the answer replaces the text.
- Select one word, open Translate, then Use: only that word is replaced.

Watch for:
- A tool's answer written next to the old text, or over a word that was not selected.
- "This field's text cannot be read" right after typing.
