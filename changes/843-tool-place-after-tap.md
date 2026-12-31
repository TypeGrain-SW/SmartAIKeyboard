title: Tools rewrite the text where it is right after a tap, in more apps
issue: 843
---
In apps that do not say where their text starts (and on Android 11 and older), a tool used right after a tap or a deletion could do nothing and move the cursor back. The keyboard now asks such an app where the cursor is, only when it cannot tell by itself.

Test:
- In such an app (many newer apps, or any app on Android 11), type a sentence with a mistake, tap inside it and use Fix errors at once: the text is corrected.
- Select a word far down in a long text and use Fix errors: only that word changes.

Watch for:
- A tool that says the text has changed though it has not, or writes in the wrong place.
