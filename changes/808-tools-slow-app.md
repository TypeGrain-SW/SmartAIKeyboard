title: Fix errors, Translate & style, Translate and the Undo menu stay quick in a slow app
issue: 808
events: quick_fix, undo_menu, read_cut
---
The tools read the app's text before they work on it. In an app that answered slowly, Fix errors waited for it up to five times, and the panels three times: about 1.5 seconds with the keyboard frozen, and Insert in the Translate & style panel nearly 2 seconds. The Undo menu's choices waited with no limit at all. Now every tap waits no longer than 1.5 seconds and one read in all, as Undo does: every tool works while the app answers in up to 0.2 seconds a read, and a slow tap does not stop the next keys from correcting. On Android 12 and newer the text is read in one go, so the tools get it even from a slow app. When the app is too slow even for that, the tool says that the field's text cannot be read, and nothing changes.

Test:
- Select a sentence and tap Fix errors: it works as before.
- Open Translate & style and Translate on a sentence, then Insert, Undo and Use: they work as before.
- Hold Undo and pick Select all, Copy or Paste: they work as before.
- In an app that is slow to answer (a big web page loading), open the tools: the keyboard stays responsive.

Watch for:
- "This field's text cannot be read" in an app that is not slow.
- A tool that works on less text than the field holds.
