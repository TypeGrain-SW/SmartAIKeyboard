title: The open keyboard no longer covers the answers of a settings dialog
issue: 1239
events: settings_privacy
---
A settings dialog with a text field now gets smaller when the keyboard opens, on every Android. Before, it only moved up, and the keyboard covered its answers.
Everything above the answers scrolls when there is little room, also at the normal font size.

Test:
- Open Settings, Never suggest, "Add a word" and tap the field: "Add" and "Cancel" are above the keyboard.
- Save a backup to a file and tap the password field: all three answers can be seen or scrolled to. Try it with the phone sideways too.

Watch for:
- A field that is out of sight while typing in a dialog.
- A dialog that looks different with the keyboard closed.
