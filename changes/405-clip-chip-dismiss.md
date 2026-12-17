title: The copy chip goes away after a paste and no longer offers copies too long to keep
issue: 405
events: clip_paste, clip_history_paste
---
After you paste the copy from the toolbar chip, the chip goes away. It stays away when the keyboard restarts. A new copy brings it back, even a copy of the same text.
Pasting the same copy from its card in the clipboard panel also hides the chip. The card stays.
With the clipboard history on, a copy longer than 20,000 characters is no longer offered on the chip, because the panel can't keep it. With the history off, the chip still offers it, and it goes after a paste.

Test:
- Copy a short text, tap the chip: the text is pasted and the chip goes. Close and open the keyboard: the chip stays hidden.
- Copy the same text again: the chip comes back.
- Copy a text, open the clipboard panel and tap its card: the chip is gone when you go back to the keys.
- With the clipboard history on, copy a very long text (a crash report, over 20,000 characters): no chip, and the panel says nothing was copied.
- Turn the clipboard history off, copy a short text and then a very long one: each is offered and goes after one tap.
- Copy a password from a password manager: the chip shows dots, and goes after one tap.

Watch for:
- A chip that stays after its paste, or one that does not come back after a new copy.
