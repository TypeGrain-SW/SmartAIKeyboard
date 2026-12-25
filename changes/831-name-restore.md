title: Restore of a deleted name starts it from where it was left
issue: 831
---
When you delete a name on the Learned words page, the keyboard stops counting its capital. If you write the name meanwhile and then restore it from the Removed list, those uses no longer count against it, also after the keyboard was restarted: it is offered again after the same two uses as any new name, and the uses made meanwhile no longer make it a learned word on the spot. The mark of a deleted name that an older version of the app turned into a word of unknown source brings back no word when you restore it.

Test:
- Delete a name on the Learned words page, write it with a capital six times, restart the phone or the app, then restore it from the Removed list and write it twice with a capital: it is offered after the second use.
- Restore it and check that it is not in the list of learned words.

Watch for:
- A restored name that needs many more uses than two to be offered, or that shows up as a learned word without being typed.
