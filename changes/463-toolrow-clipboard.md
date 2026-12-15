title: Narrower tool buttons and Clipboard in the tool row
issue: 463
events: tool_clipboard
---
The pinned tools are 40dp wide, and Clipboard is the fifth one by default, so the copied texts are one tap away.
A row you changed yourself stays as it was. On a narrow window, or on the bar when the tools are not grouped, the pinned tools that do not fit are in More.
Pinning one that does not fit says so, and its tile in More has a dashed outline.

Test:
- On a keyboard whose tool row you never changed, tap the grid button: X, AI, Translate, Fix errors, Punctuation, Clipboard, More, Hide, Undo and Redo fit in one row (on a phone about 370dp wide or wider; on a 360dp one, Clipboard is in More).
- Tap Clipboard on the row: the clipboard panel opens.
- In More, touch and hold a tool to take one off the row, then open the row again: your row stays, Clipboard is not added back.
- Use split screen or one-handed mode: the row still fits, and a tool that does not fit is in More, with a dashed outline. Touch and hold it there: the note says the window is too narrow to show it on the bar.
- Tap between two tool buttons: one of them always answers, there is no dead gap.

Watch for:
- Buttons that overlap or run off the row.
- A tool row you changed that suddenly has Clipboard.
- A note that says a tool is on the bar when the bar does not show it.
