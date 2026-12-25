title: Undo and Redo stay quick in a slow app, and say when they did nothing
issue: 808
events: undo_tap, redo_tap, read_cut
---
Undo and Redo read the app's text to check what they change. In an app that answered slowly, one tap could wait for it twelve times, over three seconds with the keyboard frozen. Now a tap reads it at most eight times and waits no longer than 0.4 seconds and one read in all. When that is not enough to check the text, the tap changes nothing, the text, cursor and Undo steps stay as they were, and the toolbar says "The app is answering slowly: nothing changed", once while the app stays slow. An Undo that worked no longer loses the steps before it when the app is slow to show the result.

Test:
- Type a few words, tap Undo, then Redo: they work as before.
- Type a typo and Space, then tap Undo: the typo comes back.
- In an app that is slow to answer (a big web page loading), tap Undo: the keyboard stays responsive, and the text either goes back one step or stays as it was with the notice.

Watch for:
- The notice when the app was not slow.
- An Undo that did nothing although the notice did not show.
