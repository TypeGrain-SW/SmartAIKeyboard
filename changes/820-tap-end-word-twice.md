title: A tap at the end of the word you are typing no longer doubles the word
issue: 820
---
Some apps end the word being typed when you tap in the text, web pages most likely. If you tapped right at the end of that word and typed the next letter before the app's news of the tap reached the keyboard, the whole word went in a second time ("one twoxtwoxq"). Delete, Space and a suggestion did the same. Now, when a key comes after a pause long enough for a tap (0.4 seconds), the keyboard first looks once where the cursor is and marks the word again only where it finds it. The word stays there once. The same holds for a tap anywhere in the text while the app is still behind with news of the keyboard's own typing, with Delete, Enter or a suggestion next, and with Shift or ?123 pressed between the tap and the key. Quick typing is unchanged: no look and nothing more is sent to the app between quick keys.

Test:
- In a browser's text box and in a chat app, type a word, tap right at its end and type a letter: the letter joins the word, which is there once.
- Do the same with Delete, Space and a suggestion: the word is there once.
- Tap in the middle of the word you are typing and type a letter: no letters are doubled.
- Tap in the middle or at the start of the word you are typing, then press Delete, Enter or a suggestion: the word is there once.
- Tap right at the end of the word, press Shift, then a letter: the capital joins the word, which is there once.
- Type fast in a browser's text box and in a phone number field: nothing changes.

Watch for:
- A word that appears twice after a tap.
- Text that changes or flickers in a web page while you type quickly.
