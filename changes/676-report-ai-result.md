title: Report a bad AI result from the keyboard
issue: 676
events: settings_feedback
---
Fix & style, AI translations and Draw me have a small Report next to the status line; after a one-tap fix it is in the menu of a held Undo.
It opens the feedback form with the tool's name: say whether the result is offensive, wrong or something else, and add a comment if you like.
The text of the result goes only if you switch it on and see it first; for incognito and private fields it is not offered. Nothing is sent before Send.

Test:
- Run a style on a text, tap Report: the keyboard closes and the form opens with the style's name. Back returns to the app.
- Turn on "Add the text of the result": exactly the result shows. Turn it off, tap Preview: the text is not in the message.
- Turn on incognito, run a style, tap Report: there is no switch for the text, only a line that says why.
- Tap Fix errors, then hold Undo: "Report this result" is the last row.
- Translate with Fast has no Report; with AI it has.
- Draw a rose with Draw me and tap Report: with the switch on, only the emoji is added.
- Try it in Russian and in Hebrew, and with TalkBack.

Watch for:
- Any of your own text in the preview while the switch is off.
- Report covering the answer or a button.
