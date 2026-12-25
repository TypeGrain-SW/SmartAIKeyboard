title: A tool's answer replaces the text even when the app is late to say where the cursor is
issue: 834
events: quick_fix, quick_fix_undo, tool_style, tool_translate, text_check_apply
---
Some apps tell the keyboard late where the cursor is. A tool tapped right after typing, a tap elsewhere or a deletion in such an app put its answer next to the text instead of in its place, or replaced the wrong word, and Fix errors right after typing said the field's text cannot be read. Now the keyboard takes the place of the text from the app's own answer, and before it writes, it selects that place and checks that the app shows the text the answer was made from there. If not, nothing is written, the cursor goes back, and the tool says the text has changed; Translate & style keeps its answer on the panel. After the keyboard's Undo or Redo of a tool's answer, the suggestion bar no longer offers words for the answer's last word.

Test:
- Type a sentence and tap Fix errors at once: the sentence is fixed in place, not written twice.
- Type, tap into the middle of the text, then open Translate & style and Insert: the answer replaces the text.
- Select one word, open Translate, then Use: only that word is replaced.
- After any of these, the keyboard's Undo takes the answer back in one step, and Redo puts it in again; after either, the bar shows no words for the answer's last word.
- While typing a word, tap into another word: its suggestions show and stay.
- In a slow app, Insert from Translate & style: either the answer replaces the text, or "The text has changed" shows, the text and cursor stay as they were, and the answer stays on the panel.

Watch for:
- A tool's answer written next to the old text, or over a word that was not selected.
- "This field's text cannot be read" right after typing.
- The selection flashing, or the app's selection menu opening, when a tool puts its answer in.
- The cursor in another place after "The text has changed".
